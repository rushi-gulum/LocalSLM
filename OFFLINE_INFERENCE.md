**Offline inference and efficiency**

LocalSLM supports two provisioning paths: importing a local GGUF with its trusted publisher SHA-256, or explicitly downloading a catalog model. Neither chat, rules, tokenization nor inference uses network access. Model downloads are optional. Airplane mode works after local import, including on a first installation.

Catalog names match the actual artifacts: Qwen2.5-3B-Instruct, Phi-3.5-Mini, DeepSeek-R1-Distill-Qwen-1.5B and Llama-3.2-3B-Instruct. Each catalog entry pins an immutable Hugging Face revision, SHA-256 and byte size. The source of the pins is the publisher repository's LFS metadata, checked on 2026-12-17. Custom imports need a checksum obtained separately from a trusted publisher. A matching hash establishes artifact identity, not the safety or factual accuracy of an unknown model.

**Security and reliability changes.** Native inference does not log prompt text, system instructions or token IDs. Plain HTTP and HTTP redirects are rejected. Downloads have size limits, strict resume ranges, cancellation checks, final byte-count checks and whole-file SHA-256 verification. Files are finalized only after verification. Path traversal, encoded path separators and unsafe filenames are rejected. Trust receipts stay in internal app storage. Models are rehashed against catalog pins or an import receipt before loading. Existing uncatalogued files must be reimported with a trusted hash.

Backups and device transfer exclude app data. General external-storage permissions and model sharing through FileProvider are removed. Chat exports still deliberately grant access to the selected receiving app. Unsupported database migrations fail rather than silently deleting chats. Chat storage relies on Android's application sandbox and device encryption; application-level database encryption, biometric locking and a separately sandboxed native inference service are not implemented. This is not a security certification.

The engine uses the GGUF's supported chat template and exact tokenizer. It removes oldest whole turns until the full formatted input fits the budget, preserves the latest question and system instruction, and rejects oversized latest inputs. Recognized vocabulary control tokens in message content are escaped to prevent literal role-token injection. This does not claim to solve all natural-language prompt injection. UTF-8 token fragments are buffered across callbacks and converted to UTF-16 correctly; accents, emoji and code indentation are preserved.

Model and context changes cancel active generation, unload the old context, validate the new model and reload the engine. New conversations and switches stop previous work, wait for it to finish and invalidate caches. Failed or cancelled requests cannot continue updating another conversation. Streaming can be disabled; the final text is still saved.

**Rules and budgets.** Commands are explicit, so ordinary messages retain their model and system-instruction behavior. Rules can run without any model loaded, and can be disabled in Settings.

| Input | Implementation |
|---|---|
| `/help`, `/about` | Built-in text, no model inference |
| `/calc (12 + 3) * 4` | Bounded decimal expression parser; returns `60` |
| `/convert 2 km to m` | Deterministic conversion; returns `2000 m` |
| Other text | Selected local model |

The calculator supports decimal numbers, parentheses, unary signs and `+ - * /`. It uses DECIMAL64 arithmetic, not an exact symbolic solver, and never evaluates source code. Input length, numeric length, operation count and nesting are bounded. Conversion supports mm/cm/m/km, mg/g/kg and s/min/h within the same dimension.

New installations default to 128 output tokens. Saved settings are normalized atomically: at least 64 input tokens and one safety token remain after the output reservation. Input budget includes the system instruction and template overhead and is capped to the remaining context. The native engine verifies the exact combined token count again before inference. See `SETTINGS_AUDIT.md` for the verified controls and their dependencies.

Inference time defaults to 60 seconds and is configurable from 5 to 180 seconds. Native abort callbacks check cancellation and deadlines during CPU evaluation, as well as between batches/tokens. Repeated-token or repeated-phrase loops stop early when enabled. Stopped responses are identified in the UI. There are no automatic retries of expensive generation.

**Cache behavior.** Only one conversation's KV cache is held in RAM. The engine records exactly the tokens that successfully reached `llama_decode`. It compares the next prompt token-by-token and removes the nonmatching tail. Only matching tokens in the same conversation can be reused. The final prompt token is always evaluated again to restore logits, including for identical requests. If suffix removal is unsupported, it falls back to a full clear. Sampler history is rebuilt from the full prompt so cached evaluation does not omit repeat penalties.

Switching conversations, clearing the cache, unloading/reloading, disabling KV reuse or chat memory, cancellation, deadline/repetition stops and inference errors invalidate reuse. Changed system instructions or history are safe because only the exact matching token prefix survives. No KV state is written to disk. The UI reports reused input-token counts; these are actual native counters, not estimates.

The answer cache holds at most 16 answers and 256 KiB of response text in RAM. Only temperature-0 requests ending at an end-of-generation token can populate it; limited, interrupted or repeated responses are excluded. Keys hash length-prefixed conversation identity, loaded-model identity, the complete formatted prompt, output budget and sampling/stop settings. Conversation changes and model/context reloads clear it. This cache can be disabled independently. Stochastic answers are never cached.

**Runtime and quantization.** GGUF quantization is already supported through llama.cpp. Import/download prequantized artifacts; quantizing multi-gigabyte models on the phone is not implemented. Lower precision can change quality and is not universally faster on every CPU. The build uses baseline ARMv8 instructions for compatibility and llama.cpp's own CPU thread pool, without a separate OpenMP runtime. Both native libraries support 16 KiB page alignment. Actual throughput and energy must be measured on target ARM phones.

Rewriting the application wrapper in Rust does not change the transformer's per-token work. The `EngineBackend` interface isolates native inference so another runtime can be evaluated without rewriting chat/storage. MLX targets Apple silicon; ONNX needs its own compatible models and runtime. Neither additional runtime is implemented or needed for the current GGUF optimizations.

**Tests.** With JDK 17, Android SDK 34, NDK 27.0.12077973 and CMake 3.22.1 installed:

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug assembleRelease lintDebug --max-workers=2
```

JVM tests cover rules, numeric limits, budgets, checksum tampering, filenames/URLs, resume validation, import trust, engine failure/cancellation/backpressure, answer-cache identity, ViewModel routing, memory windows and model/context reloads. JNI is injected in these tests, so they are not a claim of real-model performance.

Portable native helper tests exercise every split of multilingual UTF-8 sequences, malformed/incomplete sequences, exact-prefix reuse, scope changes and repetition stopping. Keep assertions enabled:

```sh
cmake -S tests/native -B build/native-tests
cmake --build build/native-tests
ctest --test-dir build/native-tests --output-on-failure
```

For production JNI integration, use `tests/native/com/localslm/JniBackend.java` with an Android emulator/device or a host JNI build. Fixture setup is separate from inference. `prepare-fixture.py` validates the pinned 1.2 MB tiny model and creates a test-only copy with chat metadata. Python dependencies are numpy and tqdm from the existing GGUF tooling. Supplying `--download` explicitly allows the one-time download; omit it when supplying the pinned file offline.

```sh
python tests/native/prepare-fixture.py --directory build/native-fixtures --download
```

Once dependencies and the fixture are present, run the Android harness offline on an isolated test device/emulator (set airplane mode before the test if verifying network independence):
The Windows helper uses Android Build Tools 35.0.0 for DEX compilation and an installed JDK 17.

```powershell
.\tests\native\run-android-tests.ps1 -Serial emulator-5580 -Abi x86_64 -JavaHome $env:JAVA_HOME
```

The standalone Java harness tests warm versus cold greedy output, reduced evaluated input tokens, scope isolation, clear/disable/error/cancellation invalidation, deadlines, template trimming, oversized inputs and Unicode/control-token handling. The tiny model is a mechanical test fixture, not evidence of useful chat quality. Optional host JNI build: add `-DJNI_HEADER_DIR=<directory containing portable jni.h>` when configuring `tests/native`; provide the resulting native library and both fixture paths to the Java harness. Android tests use the production library built with `-PtestAbi=x86_64`, then run the compiled/dexed harness through `app_process` with all packaged dependent libraries available.

Validated on 2026-12-17: Android x86_64 emulator with 16 KiB pages, airplane mode enabled, Wi-Fi and mobile data disabled. The real JNI tiny-model test evaluated 3 input tokens with 24 reused, versus 27 input tokens from a cold cache, and produced identical greedy output. This measures saved input evaluation, not phone energy or end-to-end speed. ARM64 debug and unsigned release APKs were built; actual ARM phone throughput, battery use and larger-model quality remain unmeasured.
