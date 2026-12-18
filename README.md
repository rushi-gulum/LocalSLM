# LocalSLM

**On-device LLM inference for Android** — Run Small Language Models locally on your phone using [llama.cpp](https://github.com/ggml-org/llama.cpp) via JNI. No internet required for inference.

## Download & Use

**[Download LocalSLM for Android (APK)](https://github.com/rushigulumkar/LocalSLM/releases/latest/download/LocalSLM-Android-universal.apk)** · [Release notes](https://github.com/rushigulumkar/LocalSLM/releases/latest)

1. Download the APK on your Android 10+ phone, open it, and allow installation from your browser or Files app if prompted. One APK supports ARM64, ARMv7 with NEON, x86_64 and x86.
2. Open **LocalSLM → Models** and choose a model that fits the displayed available RAM and storage. Start with **Qwen2.5-0.5B-Instruct** on phones with limited resources, or import a trusted local GGUF with its publisher's SHA-256.
3. Select the model and chat. After setup, inference works offline. Try `/help`, `/calc 12+3`, or `/convert 2 km to m` without loading a model.

**Updating:** Install this APK over an earlier universal build to retain chats and downloaded models. Do not uninstall or clear app data. Legacy debug/Preview apps remain separate; their chats and models do not transfer automatically. See [compatibility and updates](ANDROID_COMPATIBILITY.md).

## Screenshots

<p align="center">
  <img src="screenshots/screen_chat.png" width="200" />
  <img src="screenshots/screen_settings.png" width="200" />
  <img src="screenshots/screen_rome.png" width="200" />
</p>

## Features

- **Offline Inference** — Run language models entirely on-device, no cloud needed
- **Universal Android APK** — One signed installer for ARM64, ARMv7, x86_64 and x86 on Android 10+
- **Device Compatibility** — Live RAM/storage information and context-aware model memory estimates
- **Real-time Streaming** — Token-by-token response streaming with callback-based JNI
- **Model Management** — Download and manage GGUF models from HuggingFace
- **Verified Offline Import** — Import a local GGUF using a trusted SHA-256; catalog downloads use pinned revisions and hashes
- **Offline Rules** — `/help`, `/about`, `/calc` and `/convert` bypass model inference
- **Compute Budgets** — Exact token budgeting, output limits, deadlines, repetition stopping, and conversation-scoped KV reuse
- **Chat Interface** — Material 3 chat UI with Markdown rendering, conversation history
- **Conversation Management** — Multiple conversations with sidebar navigation
- **Configurable Parameters** — Temperature, Top-P, repeat penalty, context length, max tokens
- **System Instructions** — Custom system prompts per session
- **Export** — Save conversations as TXT, JSON, or PDF
- **Copy Replies** — A top-right copy button on every assistant reply, including streamed text
- **Answer Cache** — Bounded RAM-only reuse of identical, completed greedy requests (temperature 0)

## Supported Models

| Model | Size | Family |
|---|---|---|
| Qwen2.5-0.5B-Instruct | ~491 MB | ChatML |
| Qwen2.5-3B-Instruct | ~2.1 GB | ChatML |
| Phi-3.5-Mini | ~2.3 GB | Phi |
| DeepSeek-R1-1.5B | ~1.0 GB | ChatML |
| Llama 3.2-3B | ~1.9 GB | Llama |

Import other compatible instruction-tuned GGUF models with a publisher-provided SHA-256. Chat formatting uses model metadata; unsupported or missing templates are rejected. GGUF is the implemented backend; MLX and ONNX are not interchangeable GGUF files.

## Requirements

- Android 10+ (API 29)
- ARM64, ARMv7 with NEON, x86_64 or x86 Android device
- RAM depends on model architecture and context; 4 GB does not guarantee that a 3B model will fit
- ~1–3 GB free storage per model

## Build Instructions

### Prerequisites

- Android Studio Hedgehog or later
- JDK 17 (`JAVA_HOME` must point to a JDK 17 installation)
- NDK 27.0.12077973
- CMake 3.22.1

### Clone & Build

```bash
# Clone with submodule (llama.cpp)
git clone --recursive https://github.com/rushi-gulum/LocalSLM.git
cd LocalSLM

# Build debug APK
./gradlew assembleDebug

# Build release APK
./gradlew assembleRelease

# Install beside an older build signed with a different key
./gradlew assemblePreview
```

The Preview APK uses `com.localslm.preview` and the launcher name **LocalSLM Preview**. It can coexist with an older LocalSLM installation signed with another key. Its chats, settings and model storage are separate. Updating the original `com.localslm` package while retaining its data requires the original signing key; changing the version number alone cannot resolve a signing-key mismatch.

For distribution, build the signed **LocalSLM** universal installer using `scripts/build-universal.ps1`. See [ANDROID_COMPATIBILITY.md](ANDROID_COMPATIBILITY.md) for device requirements, model estimates and persistent signing. The distribution package is `com.localslm.offline`, so it can be installed without removing an older differently signed LocalSLM.

> If you cloned without `--recursive`, run:
> ```bash
> git submodule update --init --recursive
> ```

## Architecture

```
Kotlin (Jetpack Compose + MVVM)
  ↓ JNI via LLMEngine.kt
C++ (native-lib.cpp)
  ↓ links against
llama.cpp (CPU-only inference, ARM NEON)
```

The native engine sits behind an injectable `EngineBackend` interface. This lets tests run without loading an Android library and leaves room to evaluate another runtime later. Inference and rules have no network calls. Internet is used only for explicitly requested model downloads; a local import supports setup entirely offline.

See [OFFLINE_INFERENCE.md](OFFLINE_INFERENCE.md) for security boundaries, cache behavior, budgets and reproducible tests.

## Project Structure

```
app/src/main/
├── cpp/
│   ├── native-lib.cpp              # JNI bridge (load/generate/stop/memory)
│   ├── CMakeLists.txt              # CPU-only llama.cpp build
│   └── llama.cpp/                  # [git submodule] llama.cpp engine
├── java/com/localslm/
│   ├── MainActivity.kt             # Entry point
│   ├── LocalSLMApplication.kt      # App init (Room, DataStore, WorkManager)
│   ├── LLMEngine.kt                # JNI singleton, streaming via callbackFlow
│   ├── data/
│   │   ├── ChatDatabase.kt         # Room DB v4; preserves chats while removing feedback
│   │   ├── ChatMessage.kt          # Message entity
│   │   ├── Conversation.kt         # Conversation entity
│   │   ├── ChatRepository.kt       # Repository layer
│   │   ├── SettingsDataStore.kt     # Preferences persistence
│   │   ├── PredefinedModels.kt      # Curated model catalog
│   │   ├── PromptTemplate.kt        # Model-family prompt formatting
│   │   ├── ModelManager.kt          # Download + model scanning
│   │   ├── ModelDownloadWorker.kt   # Background download with WorkManager
│   │   ├── FileManager.kt           # GGUF validation, storage
│   │   ├── ResponseQualityChecker.kt# Repetition + coherence checks
│   │   └── ChatExporter.kt          # Export to TXT/JSON/PDF
│   └── ui/
│       ├── ChatScreen.kt            # Main chat UI
│       ├── ChatViewModel.kt         # Chat state + generation
│       ├── ModelDownloadScreen.kt    # Model browser + downloads
│       ├── ModelDownloadViewModel.kt # Download state
│       ├── SettingsScreen.kt         # Inference parameter sliders
│       ├── SettingsViewModel.kt      # Settings persistence
│       ├── MarkdownRenderer.kt       # Markdown → AnnotatedString
│       ├── navigation/AppNavigation.kt
│       └── theme/
└── res/
    └── AndroidManifest.xml
```

## Tech Stack

| Layer | Technology |
|---|---|
| UI | Jetpack Compose + Material 3 |
| Architecture | MVVM + StateFlow |
| Database | Room v2.6.1 |
| Preferences | DataStore |
| Background | WorkManager |
| Native | llama.cpp via JNI (C++17) |
| Build | AGP 8.13.2, Kotlin 1.9.20, NDK 27 |

## License

This project uses [llama.cpp](https://github.com/ggml-org/llama.cpp) which is licensed under the MIT License.
