#include <jni.h>
#include <atomic>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <memory>
#include <mutex>
#include <stdexcept>
#include <thread>
#include "llama.h"
#include "inference-support.h"

namespace {
struct State {
    llama_model * model = nullptr;
    llama_context * context = nullptr;
    std::mutex mutex;
    std::atomic<int64_t> epoch{0};
    std::vector<llama_token> cached;
    std::string scope;
    std::vector<std::string> specialTokens;
    // Reused input tokens, evaluated input tokens, generated tokens, stop reason.
    jlong stats[4] = {0, 0, 0, 0};
} state;

void fail(JNIEnv * env, const char * message) {
    if (!env->ExceptionCheck()) {
        auto type = env->FindClass("java/lang/IllegalStateException");
        if (type) { env->ThrowNew(type, message); env->DeleteLocalRef(type); }
    }
}

std::string fromJava(JNIEnv * env, jstring input) {
    if (!input) throw std::invalid_argument("Missing text");
    const jsize n = env->GetStringLength(input);
    if (n > 4 * 1024 * 1024) throw std::invalid_argument("Text is too large");
    const jchar * chars = env->GetStringChars(input, nullptr);
    if (!chars) throw std::runtime_error("Cannot read text");
    std::u16string value(reinterpret_cast<const char16_t *>(chars), static_cast<size_t>(n));
    env->ReleaseStringChars(input, chars);
    return localslm::utf8(value);
}

jstring toJava(JNIEnv * env, const std::u16string & input) {
    return env->NewString(reinterpret_cast<const jchar *>(input.data()), static_cast<jsize>(input.size()));
}

void clearCache() {
    if (state.context) llama_memory_clear(llama_get_memory(state.context), true);
    state.cached.clear();
    state.scope.clear();
}

void releaseModel() {
    clearCache();
    if (state.context) { llama_free(state.context); state.context = nullptr; }
    if (state.model) { llama_model_free(state.model); state.model = nullptr; }
    state.specialTokens.clear();
    llama_backend_free();
}

void requireModel() {
    if (!state.context || !state.model) throw std::runtime_error("No model is loaded");
}

std::vector<llama_token> tokenize(const std::string & text) {
    const auto * vocab = llama_model_get_vocab(state.model);
    bool addSpecial = true;
    const llama_token bos = llama_vocab_bos(vocab);
    if (bos != LLAMA_TOKEN_NULL) {
        const char * bosText = llama_vocab_get_text(vocab, bos);
        if (bosText && *bosText && text.rfind(bosText, 0) == 0) addSpecial = false;
    }
    const int required = llama_tokenize(vocab, text.data(), static_cast<int>(text.size()), nullptr, 0, addSpecial, true);
    if (required == 0) throw std::runtime_error("Empty prompt");
    std::vector<llama_token> result(static_cast<size_t>(required < 0 ? -required : required));
    const int n = llama_tokenize(vocab, text.data(), static_cast<int>(text.size()), result.data(),
                                 static_cast<int>(result.size()), addSpecial, true);
    if (n < 0) throw std::runtime_error("Cannot tokenize prompt");
    result.resize(n);
    return result;
}

std::string escapeSpecial(std::string text) {
    if (text.find('\0') != std::string::npos) throw std::invalid_argument("NUL is not allowed in messages");
    for (const auto & marker : state.specialTokens) {
        size_t at = 0;
        while ((at = text.find(marker, at)) != std::string::npos) {
            // Break control-token recognition, preserving readable user content.
            size_t first = 1;
            while (first < marker.size() && (static_cast<uint8_t>(marker[first]) & 0xc0) == 0x80) ++first;
            text.insert(at + first, "\xe2\x80\x8b");
            at += marker.size() + 3;
        }
    }
    return text;
}

struct Batch {
    llama_batch value = llama_batch_init(512, 0, 1);
    ~Batch() { llama_batch_free(value); }
};
struct AbortControl {
    int64_t epoch;
    std::chrono::steady_clock::time_point deadline;
    bool stopped() const { return state.epoch.load() != epoch || std::chrono::steady_clock::now() >= deadline; }
};
struct AbortRegistration {
    AbortRegistration(AbortControl * control) {
        llama_set_abort_callback(state.context, [](void * value) {
            return static_cast<AbortControl *>(value)->stopped();
        }, control);
    }
    ~AbortRegistration() { llama_set_abort_callback(state.context, nullptr, nullptr); }
};
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_localslm_JniBackend_nativeLoadModel(JNIEnv * env, jobject, jstring path, jint contextLength) {
    std::lock_guard<std::mutex> lock(state.mutex);
    if (state.model) { fail(env, "Unload the current model first"); return JNI_FALSE; }
    try {
        if (contextLength < 512 || contextLength > 8192) throw std::invalid_argument("Invalid context capacity");
        const std::string modelPath = fromJava(env, path);
        if (modelPath.find('\0') != std::string::npos) throw std::invalid_argument("Invalid model path");
        llama_backend_init();
        // Do not forward llama.cpp diagnostics: they can contain model paths or prompt content.
        llama_log_set([](ggml_log_level, const char *, void *) {}, nullptr);
        auto modelParams = llama_model_default_params();
        modelParams.n_gpu_layers = 0;
        modelParams.load_mode = LLAMA_LOAD_MODE_MMAP;
        state.model = llama_model_load_from_file(modelPath.c_str(), modelParams);
        if (!state.model) throw std::runtime_error("Cannot load this GGUF model");
        auto contextParams = llama_context_default_params();
        contextParams.n_ctx = contextLength;
        contextParams.n_batch = 512;
        const unsigned hardware = std::thread::hardware_concurrency();
        contextParams.n_threads = contextParams.n_threads_batch = static_cast<int>(std::min(hardware ? hardware : 4u, 4u));
        contextParams.flash_attn_type = LLAMA_FLASH_ATTN_TYPE_DISABLED;
        state.context = llama_init_from_model(state.model, contextParams);
        if (!state.context) throw std::runtime_error("Cannot allocate model context; use a smaller model or context");
        const auto * vocab = llama_model_get_vocab(state.model);
        for (llama_token token = 0; token < llama_vocab_n_tokens(vocab); ++token) {
            if (llama_vocab_get_attr(vocab, token) & (LLAMA_TOKEN_ATTR_CONTROL | LLAMA_TOKEN_ATTR_USER_DEFINED)) {
                const char * marker = llama_vocab_get_text(vocab, token);
                if (marker && *marker) state.specialTokens.emplace_back(marker);
            }
        }
        return JNI_TRUE;
    } catch (const std::exception &) {
        releaseModel();
        fail(env, "Model loading failed. Verify the GGUF file, available RAM, and context capacity.");
        return JNI_FALSE;
    }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_localslm_JniBackend_nativeUnloadModel(JNIEnv *, jobject) {
    std::lock_guard<std::mutex> lock(state.mutex);
    releaseModel();
    return JNI_TRUE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_localslm_JniBackend_nativeClearCache(JNIEnv *, jobject) {
    std::lock_guard<std::mutex> lock(state.mutex);
    clearCache();
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_localslm_JniBackend_nativeEpoch(JNIEnv *, jobject) { return state.epoch.load(); }

extern "C" JNIEXPORT void JNICALL
Java_com_localslm_JniBackend_nativeStop(JNIEnv *, jobject) { state.epoch.fetch_add(1); }

extern "C" JNIEXPORT jstring JNICALL
Java_com_localslm_JniBackend_nativePreparePrompt(JNIEnv * env, jobject, jobjectArray roles,
                                                jobjectArray contents, jstring system, jint budget) {
    std::lock_guard<std::mutex> lock(state.mutex);
    try {
        requireModel();
        const jsize count = env->GetArrayLength(contents);
        if (count < 1 || count > 256 || env->GetArrayLength(roles) != count || budget < 1 ||
            budget >= static_cast<int>(llama_n_ctx(state.context))) throw std::invalid_argument("Invalid prompt budget");
        const char * chatTemplate = llama_model_chat_template(state.model, nullptr);
        if (!chatTemplate) throw std::runtime_error("This model has no chat template. Import an instruction-tuned GGUF with a supported template.");
        std::vector<std::string> roleStrings, texts;
        roleStrings.reserve(count); texts.reserve(count);
        size_t bytes = 0;
        for (jsize i = 0; i < count; ++i) {
            auto role = static_cast<jstring>(env->GetObjectArrayElement(roles, i));
            auto content = static_cast<jstring>(env->GetObjectArrayElement(contents, i));
            roleStrings.push_back(fromJava(env, role));
            texts.push_back(escapeSpecial(fromJava(env, content)));
            env->DeleteLocalRef(role); env->DeleteLocalRef(content);
            bytes += texts.back().size();
            if (bytes > 4 * 1024 * 1024 || (roleStrings.back() != "user" && roleStrings.back() != "assistant"))
                throw std::invalid_argument("Conversation input exceeds its limits");
        }
        if (roleStrings.back() != "user") throw std::invalid_argument("A question is required");
        const std::string systemText = escapeSpecial(fromJava(env, system));
        size_t first = 0;
        while (first + 1 < texts.size() && roleStrings[first] != "user") ++first;
        while (true) {
            std::vector<llama_chat_message> messages;
            if (!systemText.empty()) messages.push_back({"system", systemText.c_str()});
            for (size_t i = first; i < texts.size(); ++i) messages.push_back({roleStrings[i].c_str(), texts[i].c_str()});
            int size = llama_chat_apply_template(chatTemplate, messages.data(), messages.size(), true, nullptr, 0);
            if (size < 0 || size > 8 * 1024 * 1024) throw std::runtime_error("Unsupported model chat template");
            std::string prompt(static_cast<size_t>(size), '\0');
            const int written = llama_chat_apply_template(chatTemplate, messages.data(), messages.size(), true, prompt.data(), size);
            if (written != size) throw std::runtime_error("Cannot format model prompt");
            if (static_cast<int>(tokenize(prompt).size()) <= budget) {
                localslm::Utf8Stream decoder;
                return toJava(env, decoder.append(prompt, true));
            }
            if (first + 1 >= texts.size()) throw std::runtime_error("Question and system instruction exceed the input budget. Shorten them or increase the memory window.");
            ++first;
            while (first + 1 < texts.size() && roleStrings[first] != "user") ++first;
        }
    } catch (const std::exception & error) { fail(env, error.what()); return nullptr; }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_localslm_JniBackend_nativeGenerate(JNIEnv * env, jobject, jstring prompt, jint maxTokens,
        jfloat temperature, jfloat topP, jfloat penalty, jstring scope, jboolean reuseCache,
        jint timeoutMs, jboolean stopRepetition, jlong epoch, jobject callback) {
    std::lock_guard<std::mutex> lock(state.mutex);
    std::fill(std::begin(state.stats), std::end(state.stats), 0);
    try {
        requireModel();
        if (maxTokens < 1 || maxTokens > 4096 || timeoutMs < 1 || timeoutMs > 180000 ||
            !std::isfinite(temperature) || temperature < 0 || temperature > 2 ||
            !std::isfinite(topP) || topP <= 0 || topP > 1 ||
            !std::isfinite(penalty) || penalty < 1 || penalty > 2)
            throw std::invalid_argument("Invalid generation settings");
        const auto tokens = tokenize(fromJava(env, prompt));
        if (tokens.empty() || tokens.size() + maxTokens > llama_n_ctx(state.context))
            throw std::runtime_error("Prompt and output exceed the loaded context capacity");
        const std::string requestedScope = fromJava(env, scope);
        const auto deadline = std::chrono::steady_clock::now() + std::chrono::milliseconds(timeoutMs);
        AbortControl abortControl{epoch, deadline};
        AbortRegistration registration(&abortControl);
        auto stopped = [&]() {
            if (state.epoch.load() != epoch) { state.stats[3] = 2; return true; }
            if (std::chrono::steady_clock::now() >= deadline) { state.stats[3] = 3; return true; }
            return false;
        };
        if (stopped()) { clearCache(); return JNI_TRUE; }
        size_t reused = localslm::reusablePrefix(state.cached, tokens, reuseCache && state.scope == requestedScope);
        if (!reused || !llama_memory_seq_rm(llama_get_memory(state.context), 0, static_cast<llama_pos>(reused), -1)) {
            clearCache(); reused = 0;
        }
        state.cached.resize(reused);
        state.scope = requestedScope;
        state.stats[0] = static_cast<jlong>(reused);
        Batch batch;
        for (size_t offset = reused; offset < tokens.size();) {
            if (stopped()) { clearCache(); return JNI_TRUE; }
            const size_t count = std::min<size_t>(512, tokens.size() - offset);
            batch.value.n_tokens = static_cast<int>(count);
            for (size_t i = 0; i < count; ++i) {
                batch.value.token[i] = tokens[offset + i];
                batch.value.pos[i] = static_cast<llama_pos>(offset + i);
                batch.value.n_seq_id[i] = 1; batch.value.seq_id[i][0] = 0;
                batch.value.logits[i] = offset + i + 1 == tokens.size();
            }
            if (llama_decode(state.context, batch.value)) {
                if (stopped()) { clearCache(); return JNI_TRUE; }
                throw std::runtime_error("Prompt evaluation failed");
            }
            state.cached.insert(state.cached.end(), tokens.begin() + offset, tokens.begin() + offset + count);
            state.stats[1] += static_cast<jlong>(count);
            offset += count;
        }
        std::unique_ptr<llama_sampler, decltype(&llama_sampler_free)> sampler(
            llama_sampler_chain_init(llama_sampler_chain_default_params()), llama_sampler_free);
        if (!sampler) throw std::runtime_error("Cannot allocate sampler");
        if (penalty > 1) llama_sampler_chain_add(sampler.get(), llama_sampler_init_penalties(
            llama_vocab_n_tokens(llama_model_get_vocab(state.model)), 64, penalty, 0, 0));
        if (temperature == 0) llama_sampler_chain_add(sampler.get(), llama_sampler_init_greedy());
        else {
            llama_sampler_chain_add(sampler.get(), llama_sampler_init_top_k(40));
            llama_sampler_chain_add(sampler.get(), llama_sampler_init_top_p(topP, 1));
            llama_sampler_chain_add(sampler.get(), llama_sampler_init_temp(temperature));
            llama_sampler_chain_add(sampler.get(), llama_sampler_init_dist(LLAMA_DEFAULT_SEED));
        }
        // Rebuild penalty history even when prompt evaluation used cached KV entries.
        for (auto token : tokens) llama_sampler_accept(sampler.get(), token);
        auto callbackClass = env->GetObjectClass(callback);
        const auto invoke = env->GetMethodID(callbackClass, "invoke", "(Ljava/lang/Object;)Ljava/lang/Object;");
        env->DeleteLocalRef(callbackClass);
        if (!invoke) throw std::runtime_error("Invalid token callback");
        const auto * vocab = llama_model_get_vocab(state.model);
        localslm::Utf8Stream decoder;
        auto emit = [&](const std::u16string & text) {
            if (text.empty()) return;
            auto value = toJava(env, text);
            if (!value) throw std::runtime_error("Cannot allocate token text");
            auto result = env->CallObjectMethod(callback, invoke, value);
            env->DeleteLocalRef(value);
            if (result) env->DeleteLocalRef(result);
            if (env->ExceptionCheck()) throw std::runtime_error("Token delivery failed");
        };
        std::vector<llama_token> generated;
        state.stats[3] = 1; // Token limit; 0=end, 2=cancel, 3=deadline, 4=repetition.
        for (int i = 0; i < maxTokens; ++i) {
            if (stopped()) break;
            const auto token = llama_sampler_sample(sampler.get(), state.context, -1);
            if (llama_vocab_is_eog(vocab, token)) { state.stats[3] = 0; break; }
            std::vector<char> piece(256);
            int n = llama_token_to_piece(vocab, token, piece.data(), static_cast<int>(piece.size()), 0, false);
            if (n < 0) { piece.resize(static_cast<size_t>(-n)); n = llama_token_to_piece(vocab, token, piece.data(), static_cast<int>(piece.size()), 0, false); }
            if (n < 0) throw std::runtime_error("Cannot decode token text");
            // Decode before publishing so a failed inference step cannot commit untracked output.
            batch.value.n_tokens = 1; batch.value.token[0] = token;
            batch.value.pos[0] = static_cast<llama_pos>(state.cached.size());
            batch.value.n_seq_id[0] = 1; batch.value.seq_id[0][0] = 0; batch.value.logits[0] = 1;
            if (llama_decode(state.context, batch.value)) {
                if (stopped()) break;
                throw std::runtime_error("Token evaluation failed");
            }
            state.cached.push_back(token); generated.push_back(token); ++state.stats[2];
            emit(decoder.append(std::string(piece.data(), static_cast<size_t>(n))));
            if (stopRepetition && localslm::repeatedSuffix(generated)) { state.stats[3] = 4; break; }
        }
        emit(decoder.append("", true));
        if (!reuseCache || state.stats[3] >= 2) clearCache();
        return JNI_TRUE;
    } catch (const std::exception &) {
        clearCache();
        fail(env, "Inference failed. Check the model, input budget, and generation settings.");
        return JNI_FALSE;
    }
}

extern "C" JNIEXPORT jlongArray JNICALL
Java_com_localslm_JniBackend_nativeStats(JNIEnv * env, jobject) {
    std::lock_guard<std::mutex> lock(state.mutex);
    auto result = env->NewLongArray(4);
    if (result) env->SetLongArrayRegion(result, 0, 4, state.stats);
    return result;
}

extern "C" JNIEXPORT jlongArray JNICALL
Java_com_localslm_JniBackend_nativeMemory(JNIEnv * env, jobject) {
    jlong total = 0, available = 0;
    if (FILE * file = fopen("/proc/meminfo", "r")) {
        char line[256]; long value;
        while (fgets(line, sizeof(line), file)) {
            if (sscanf(line, "MemTotal: %ld kB", &value) == 1) total = value / 1024;
            else if (sscanf(line, "MemAvailable: %ld kB", &value) == 1) available = value / 1024;
        }
        fclose(file);
    }
    jlong values[3] = {total - available, available, total};
    auto result = env->NewLongArray(3);
    if (result) env->SetLongArrayRegion(result, 0, 3, values);
    return result;
}
