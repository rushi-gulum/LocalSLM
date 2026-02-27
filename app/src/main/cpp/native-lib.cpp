#include <jni.h>
#include <string>
#include <atomic>
#include <mutex>
#include <vector>
#include <thread>
#include <chrono>
#include <android/log.h>
#include "llama.h"

#define LOG_TAG "LocalSLM-Native"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

#ifdef LOCAL_SLM_DEBUG
#define LOGD(...) __android_log_print(ANDROID_LOG_DEBUG, LOG_TAG, __VA_ARGS__)
#else
#define LOGD(...) ((void)0)
#endif

struct LlamaContext {
    llama_model* model = nullptr;
    llama_context* ctx = nullptr;
    std::atomic<bool> should_stop{false};
    std::mutex generation_mutex;
};

static LlamaContext g_llama_ctx;

static void throwJavaException(JNIEnv* env, const char* message) {
    jclass exceptionClass = env->FindClass("java/lang/RuntimeException");
    if (exceptionClass != nullptr) {
        env->ThrowNew(exceptionClass, message);
    }
}

/**
 * Validate that a byte sequence is valid UTF-8.
 * Returns the number of valid UTF-8 bytes from the start.
 */
static int validateUtf8(const char* str, int len) {
    int i = 0;
    while (i < len) {
        unsigned char c = (unsigned char)str[i];
        int charLen;
        if (c < 0x80) charLen = 1;
        else if ((c & 0xE0) == 0xC0) charLen = 2;
        else if ((c & 0xF0) == 0xE0) charLen = 3;
        else if ((c & 0xF8) == 0xF0) charLen = 4;
        else return i;

        if (i + charLen > len) return i;

        for (int j = 1; j < charLen; j++) {
            if (((unsigned char)str[i + j] & 0xC0) != 0x80) return i;
        }
        i += charLen;
    }
    return i;
}

/**
 * Check if token text looks like a special token that slipped through.
 * Filters patterns like <|...|>, <s>, </s>, [INST], [/INST].
 */
static bool isSpecialTokenText(const char* text, int len) {
    if (len < 3) return false;
    if (text[0] == '<' && text[len-1] == '>') {
        if (len >= 5 && text[1] == '|' && text[len-2] == '|') return true;
        if (len <= 5) return true;
    }
    if (text[0] == '[' && text[len-1] == ']') {
        return true;
    }
    return false;
}

/**
 * Check if token text is an end-of-turn/end-of-generation marker.
 * Different model families use different EOT tokens:
 *   ChatML (Qwen/DeepSeek): <|im_end|>, <|endoftext|>
 *   Llama:                  <|eot_id|>, <|end_of_text|>
 *   Phi:                    <|end|>, <|endoftext|>
 *   Generic:                </s>, <|eos|>
 */
static bool isEndOfTurnToken(const char* text, int len) {
    if (len < 3) return false;
    // Quick prefix check
    if (text[0] != '<') return false;

    // Compare against known EOT markers
    static const char* eot_markers[] = {
        "<|im_end|>",
        "<|eot_id|>",
        "<|end|>",
        "<|endoftext|>",
        "<|end_of_text|>",
        "</s>",
        "<|eos|>",
        nullptr
    };
    for (int i = 0; eot_markers[i] != nullptr; i++) {
        if (strncmp(text, eot_markers[i], len) == 0 &&
            (int)strlen(eot_markers[i]) == len) {
            return true;
        }
    }
    return false;
}

/**
 * Get optimal thread count for mobile big.LITTLE CPUs.
 * Using all cores (including efficiency cores) hurts performance because
 * fast cores wait for slow ones. Use only the performance cores.
 * Typical mobile SoCs: 2 big + 6 little, or 4 big + 4 little.
 * Best results: 4 threads (covers big cores without overloading).
 */
static int getOptimalThreadCount() {
    unsigned int hw = std::thread::hardware_concurrency();
    if (hw == 0) return 4;
    // On mobile big.LITTLE: use at most 4 threads to target performance cores
    // Using all 8 cores mixes fast+slow and reduces overall throughput
    return std::min(static_cast<int>(hw), 4);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_localslm_LLMEngine_nativeLoadModel(
        JNIEnv* env,
        jobject,
        jstring path,
        jint context_length) {

    std::lock_guard<std::mutex> lock(g_llama_ctx.generation_mutex);

    if (g_llama_ctx.model != nullptr) {
        LOGE("Model already loaded");
        throwJavaException(env, "Model is already loaded. Unload it first.");
        return JNI_FALSE;
    }

    const char* model_path = env->GetStringUTFChars(path, nullptr);
    if (model_path == nullptr) {
        LOGE("Failed to get model path string");
        return JNI_FALSE;
    }

    std::string path_copy(model_path);
    env->ReleaseStringUTFChars(path, model_path);

    LOGD("Loading model from: %s", path_copy.c_str());
    auto load_start_time = std::chrono::steady_clock::now();

    try {
        llama_backend_init();

        llama_model_params model_params = llama_model_default_params();
        model_params.n_gpu_layers = 0;
        model_params.use_mmap = true;

        g_llama_ctx.model = llama_model_load_from_file(path_copy.c_str(), model_params);

        if (g_llama_ctx.model == nullptr) {
            LOGE("Failed to load model");
            llama_backend_free();
            throwJavaException(env, "Failed to load model. Check file path and GGUF format.");
            return JNI_FALSE;
        }

        int n_threads = getOptimalThreadCount();
        int ctx_size = (context_length > 0) ? context_length : 2048;

        llama_context_params ctx_params = llama_context_default_params();
        ctx_params.n_ctx = ctx_size;
        ctx_params.n_batch = 512;
        ctx_params.n_threads = n_threads;
        ctx_params.n_threads_batch = n_threads;
        // Flash attention disabled — causes slowdown on ARM Cortex-A55/A76 CPUs
        ctx_params.flash_attn_type = LLAMA_FLASH_ATTN_TYPE_DISABLED;

        g_llama_ctx.ctx = llama_init_from_model(g_llama_ctx.model, ctx_params);

        if (g_llama_ctx.ctx == nullptr) {
            LOGE("Failed to create context");
            llama_model_free(g_llama_ctx.model);
            g_llama_ctx.model = nullptr;
            llama_backend_free();
            throwJavaException(env, "Failed to create inference context. Insufficient memory.");
            return JNI_FALSE;
        }

        auto load_end_time = std::chrono::steady_clock::now();
        auto load_ms = std::chrono::duration_cast<std::chrono::milliseconds>(
            load_end_time - load_start_time).count();
        LOGE("PERF: Model loaded (ctx=%d, threads=%d) in %lld ms",
            ctx_size, n_threads, (long long)load_ms);
        return JNI_TRUE;

    } catch (const std::exception& e) {
        LOGE("Exception during model loading: %s", e.what());
        if (g_llama_ctx.ctx) { llama_free(g_llama_ctx.ctx); g_llama_ctx.ctx = nullptr; }
        if (g_llama_ctx.model) { llama_model_free(g_llama_ctx.model); g_llama_ctx.model = nullptr; }
        llama_backend_free();
        throwJavaException(env, e.what());
        return JNI_FALSE;
    }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_localslm_LLMEngine_nativeUnloadModel(
        JNIEnv* env,
        jobject) {

    std::lock_guard<std::mutex> lock(g_llama_ctx.generation_mutex);

    if (g_llama_ctx.model == nullptr) {
        LOGE("No model is loaded");
        throwJavaException(env, "No model is currently loaded.");
        return JNI_FALSE;
    }

    LOGD("Unloading model");

    try {
        if (g_llama_ctx.ctx != nullptr) {
            llama_free(g_llama_ctx.ctx);
            g_llama_ctx.ctx = nullptr;
        }
        if (g_llama_ctx.model != nullptr) {
            llama_model_free(g_llama_ctx.model);
            g_llama_ctx.model = nullptr;
        }
        llama_backend_free();
        g_llama_ctx.should_stop.store(false);

        LOGD("Model unloaded");
        return JNI_TRUE;

    } catch (const std::exception& e) {
        LOGE("Exception during unload: %s", e.what());
        throwJavaException(env, e.what());
        return JNI_FALSE;
    }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_localslm_LLMEngine_nativeGenerate(
        JNIEnv* env,
        jobject,
        jstring prompt,
        jint max_tokens,
        jfloat temperature,
        jfloat top_p,
        jfloat repeat_penalty,
        jobject callback) {

    std::lock_guard<std::mutex> lock(g_llama_ctx.generation_mutex);

    if (g_llama_ctx.model == nullptr || g_llama_ctx.ctx == nullptr) {
        LOGE("Model not loaded");
        throwJavaException(env, "No model is loaded.");
        return JNI_FALSE;
    }

    g_llama_ctx.should_stop.store(false);

    const char* prompt_cstr = env->GetStringUTFChars(prompt, nullptr);
    if (prompt_cstr == nullptr) {
        LOGE("Failed to get prompt string");
        return JNI_FALSE;
    }

    std::string prompt_text(prompt_cstr);
    env->ReleaseStringUTFChars(prompt, prompt_cstr);

    LOGD("Starting generation (maxTokens=%d, temp=%.2f)", max_tokens, temperature);
    auto gen_start_time = std::chrono::steady_clock::now();

    try {
        // Get vocab handle for tokenization and token operations
        const llama_vocab* vocab = llama_model_get_vocab(g_llama_ctx.model);

        // Clear KV cache for fresh generation
        llama_memory_clear(llama_get_memory(g_llama_ctx.ctx), true);

        std::vector<llama_token> tokens(prompt_text.size() + 1024);
        int n_tokens = llama_tokenize(
            vocab,
            prompt_text.c_str(),
            prompt_text.size(),
            tokens.data(),
            tokens.size(),
            true,   // add_special: ON — tokenizer adds BOS for each model family
            true    // parse_special: recognize special tokens if vocab supports them
        );

        if (n_tokens < 0) {
            LOGE("Failed to tokenize prompt");
            throwJavaException(env, "Failed to tokenize prompt.");
            return JNI_FALSE;
        }
        tokens.resize(n_tokens);
        // Log prompt and first tokens for debugging tokenization
        LOGE("DIAG: prompt_len=%d, n_tokens=%d", (int)prompt_text.size(), n_tokens);
        LOGE("DIAG: prompt_start='%.120s'", prompt_text.c_str());
        // Log first 10 token IDs to verify special token parsing
        {
            std::string tok_ids;
            for (int i = 0; i < std::min(n_tokens, 10); i++) {
                tok_ids += std::to_string(tokens[i]) + " ";
            }
            LOGE("DIAG: first_tokens=[%s]", tok_ids.c_str());
        }

        const int n_batch = 512;
        llama_batch batch = llama_batch_init(n_batch, 0, 1);

        // Process prompt in n_batch-sized chunks for better performance
        for (int start = 0; start < n_tokens; start += n_batch) {
            int end = std::min(start + n_batch, n_tokens);
            int chunk_size = end - start;

            batch.n_tokens = chunk_size;
            for (int i = 0; i < chunk_size; i++) {
                batch.token[i] = tokens[start + i];
                batch.pos[i] = start + i;
                batch.n_seq_id[i] = 1;
                batch.seq_id[i][0] = 0;
                // Only compute logits for the very last token of the entire prompt
                batch.logits[i] = (start + i == n_tokens - 1) ? 1 : 0;
            }

            if (llama_decode(g_llama_ctx.ctx, batch) != 0) {
                LOGE("Failed to decode prompt chunk at offset %d", start);
                llama_batch_free(batch);
                throwJavaException(env, "Failed to process prompt.");
                return JNI_FALSE;
            }

            // Check for stop request during long prompt processing
            if (g_llama_ctx.should_stop.load()) {
                LOGD("Stop requested during prompt processing");
                llama_batch_free(batch);
                return JNI_TRUE;
            }
        }

        auto prefill_end_time = std::chrono::steady_clock::now();
        auto prefill_ms = std::chrono::duration_cast<std::chrono::milliseconds>(
            prefill_end_time - gen_start_time).count();
        LOGE("PERF: Prefill %d tokens in %lld ms (%.1f tok/s)",
            n_tokens, (long long)prefill_ms,
            prefill_ms > 0 ? (n_tokens * 1000.0 / prefill_ms) : 0.0);

        jclass callbackClass = env->GetObjectClass(callback);
        jmethodID invokeMethod = env->GetMethodID(
            callbackClass, "invoke", "(Ljava/lang/Object;)Ljava/lang/Object;");

        if (invokeMethod == nullptr) {
            LOGE("Failed to find callback invoke method");
            llama_batch_free(batch);
            throwJavaException(env, "Invalid callback object.");
            return JNI_FALSE;
        }

        llama_sampler_chain_params sampler_params = llama_sampler_chain_default_params();
        llama_sampler* sampler = llama_sampler_chain_init(sampler_params);

        // Sampler order: penalties → top_k → top_p → temp → dist
        // (per llama.h recommended usage)

        // 1. Repeat penalty (if enabled)
        if (repeat_penalty > 1.0f) {
            llama_sampler_chain_add(sampler, llama_sampler_init_penalties(
                64,              // penalty_last_n: look back 64 tokens
                repeat_penalty,  // penalty_repeat
                0.0f,            // penalty_freq
                0.0f             // penalty_present
            ));
        }

        // 2. Top-K filtering (reduce to top 40 candidates)
        llama_sampler_chain_add(sampler, llama_sampler_init_top_k(40));

        // 3. Top-P (nucleus) filtering
        llama_sampler_chain_add(sampler, llama_sampler_init_top_p(top_p, 1));

        // 4. Temperature scaling
        llama_sampler_chain_add(sampler, llama_sampler_init_temp(temperature));

        // 5. Distribution sampler — REQUIRED to actually select a token
        llama_sampler_chain_add(sampler, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));

        int n_generated = 0;
        int current_pos = n_tokens;

        while (n_generated < max_tokens && !g_llama_ctx.should_stop.load()) {
            llama_token new_token = llama_sampler_sample(sampler, g_llama_ctx.ctx, -1);

            // Primary EOG check via vocab metadata
            if (llama_vocab_is_eog(vocab, new_token)) {
                LOGD("EOG token (vocab), stopping");
                break;
            }

            // Get token text WITH special rendering to detect EOT markers
            char special_text[512];
            int special_len = llama_token_to_piece(
                vocab, new_token, special_text, sizeof(special_text) - 1,
                0, true  // special=true: render special tokens as text
            );
            if (special_len > 0 && special_len < (int)sizeof(special_text)) {
                special_text[special_len] = '\0';
                // Secondary EOG check: explicit end-of-turn patterns
                if (isEndOfTurnToken(special_text, special_len)) {
                    LOGD("EOT token detected: %s, stopping", special_text);
                    break;
                }
            }

            // Get token text WITHOUT special rendering for output
            char token_text[512];
            int n_chars = llama_token_to_piece(
                vocab, new_token, token_text, sizeof(token_text) - 1,
                0, false  // special=false: don't render special tokens
            );

            if (n_chars > 0 && n_chars < (int)sizeof(token_text)) {
                token_text[n_chars] = '\0';

                // Filter any remaining special tokens that slipped through
                if (!isSpecialTokenText(token_text, n_chars)) {
                    // Validate UTF-8 and only send valid prefix
                    int validLen = validateUtf8(token_text, n_chars);
                    if (validLen > 0) {
                        token_text[validLen] = '\0';
                        jstring token_str = env->NewStringUTF(token_text);
                        if (token_str != nullptr) {
                            env->CallObjectMethod(callback, invokeMethod, token_str);
                            env->DeleteLocalRef(token_str);
                        }
                    }
                }

                if (env->ExceptionCheck()) {
                    LOGE("Exception in callback");
                    llama_sampler_free(sampler);
                    llama_batch_free(batch);
                    return JNI_FALSE;
                }
            }

            batch.n_tokens = 1;
            batch.token[0] = new_token;
            batch.pos[0] = current_pos;
            batch.n_seq_id[0] = 1;
            batch.seq_id[0][0] = 0;
            batch.logits[0] = 1;

            if (llama_decode(g_llama_ctx.ctx, batch) != 0) {
                LOGE("Failed to decode token");
                llama_sampler_free(sampler);
                llama_batch_free(batch);
                throwJavaException(env, "Failed to generate token.");
                return JNI_FALSE;
            }

            n_generated++;
            current_pos++;
        }

        llama_sampler_free(sampler);
        llama_batch_free(batch);

        auto gen_end_time = std::chrono::steady_clock::now();
        auto gen_ms = std::chrono::duration_cast<std::chrono::milliseconds>(
            gen_end_time - prefill_end_time).count();
        auto total_ms = std::chrono::duration_cast<std::chrono::milliseconds>(
            gen_end_time - gen_start_time).count();
        LOGE("PERF: Generated %d tokens in %lld ms (%.1f tok/s), total=%lld ms",
            n_generated, (long long)gen_ms,
            gen_ms > 0 ? (n_generated * 1000.0 / gen_ms) : 0.0,
            (long long)total_ms);

        return JNI_TRUE;

    } catch (const std::exception& e) {
        LOGE("Exception during generation: %s", e.what());
        throwJavaException(env, e.what());
        return JNI_FALSE;
    }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_localslm_LLMEngine_nativeStopGeneration(
        JNIEnv*,
        jobject) {
    LOGD("Stop generation requested");
    g_llama_ctx.should_stop.store(true);
    return JNI_TRUE;
}

extern "C" JNIEXPORT jlongArray JNICALL
Java_com_localslm_LLMEngine_nativeGetMemoryUsage(
        JNIEnv* env,
        jobject) {

    jlongArray result = env->NewLongArray(3);
    if (result == nullptr) return nullptr;

    long total_mem = 0, free_mem = 0, available_mem = 0;

    FILE* meminfo = fopen("/proc/meminfo", "r");
    if (meminfo != nullptr) {
        char line[256];
        while (fgets(line, sizeof(line), meminfo)) {
            if (sscanf(line, "MemTotal: %ld kB", &total_mem) == 1)
                total_mem /= 1024;
            else if (sscanf(line, "MemFree: %ld kB", &free_mem) == 1)
                free_mem /= 1024;
            else if (sscanf(line, "MemAvailable: %ld kB", &available_mem) == 1)
                available_mem /= 1024;
        }
        fclose(meminfo);
    }

    long used_mem = total_mem - available_mem;
    jlong values[3] = { used_mem, available_mem, total_mem };
    env->SetLongArrayRegion(result, 0, 3, values);

    return result;
}
