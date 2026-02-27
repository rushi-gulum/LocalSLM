# LocalSLM

**On-device LLM inference for Android** — Run Small Language Models locally on your phone using [llama.cpp](https://github.com/ggml-org/llama.cpp) via JNI. No internet required for inference.

## Screenshots

<p align="center">
  <img src="screenshots/screen_chat.png" width="200" />
  <img src="screenshots/screen_model.png" width="200" />
  <img src="screenshots/screen_settings.png" width="200" />
  <img src="screenshots/screen_rome.png" width="200" />
</p>

## Features

- **Offline Inference** — Run language models entirely on-device, no cloud needed
- **Real-time Streaming** — Token-by-token response streaming with callback-based JNI
- **Model Management** — Download and manage GGUF models from HuggingFace
- **Chat Interface** — Material 3 chat UI with Markdown rendering, conversation history
- **Conversation Management** — Multiple conversations with sidebar navigation
- **Configurable Parameters** — Temperature, Top-P, repeat penalty, context length, max tokens
- **System Instructions** — Custom system prompts per session
- **Export** — Save conversations as TXT, JSON, or PDF
- **Feedback** — Thumbs up/down per assistant message
- **Response Quality** — Automatic repetition detection and coherence scoring
- **Memory Monitor** — Real-time device memory usage via `/proc/meminfo`

## Supported Models

| Model | Size | Family |
|---|---|---|
| Qwen3-4B-Thinking | ~2.1 GB | ChatML |
| Phi-4-Mini | ~2.3 GB | Phi |
| DeepSeek-R1-1.5B | ~1.0 GB | ChatML |
| Llama 3.2-3B | ~1.9 GB | Llama |

You can also load any custom GGUF model via URL.

## Requirements

- Android 10+ (API 29)
- ARM64-v8a device
- 4GB+ RAM recommended
- ~1–3 GB free storage per model

## Build Instructions

### Prerequisites

- Android Studio Hedgehog or later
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
```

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
│   │   ├── ChatDatabase.kt         # Room DB v3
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
