# Model Download Guide

## Predefined Models

The LocalSLM app now includes 4 recommended models optimized for mobile devices with Q4 quantization:

### 1. Qwen3-4B-Thinking
- **Model Size**: 4B parameters
- **RAM Used (Q4)**: ~2.8 GB
- **Primary Strength**: Best all-around logic & math
- **Download Size**: ~2.1 GB
- **URL**: https://huggingface.co/Qwen/Qwen2.5-3B-Instruct-GGUF/resolve/main/qwen2.5-3b-instruct-q4_k_m.gguf

### 2. Phi-4-Mini
- **Model Size**: 3.8B parameters
- **RAM Used (Q4)**: ~2.5 GB
- **Primary Strength**: Scientific accuracy & coding
- **Download Size**: ~2.3 GB
- **URL**: https://huggingface.co/microsoft/Phi-3.5-mini-instruct-gguf/resolve/main/Phi-3.5-mini-instruct-q4.gguf

### 3. DeepSeek-R1-1.5B
- **Model Size**: 1.5B parameters
- **RAM Used (Q4)**: ~1.2 GB
- **Primary Strength**: Deep "Reasoning" / Logic puzzles
- **Download Size**: ~1.0 GB
- **URL**: https://huggingface.co/deepseek-ai/DeepSeek-R1-Distill-Qwen-1.5B-GGUF/resolve/main/DeepSeek-R1-Distill-Qwen-1.5B-Q4_K_M.gguf

### 4. Llama 3.2-3B
- **Model Size**: 3B parameters
- **RAM Used (Q4)**: ~2.1 GB
- **Primary Strength**: Natural, chatty personality
- **Download Size**: ~1.9 GB
- **URL**: https://huggingface.co/bartowski/Llama-3.2-3B-Instruct-GGUF/resolve/main/Llama-3.2-3B-Instruct-Q4_K_M.gguf

## How to Use

### One-Click Download

1. Open the LocalSLM app
2. Navigate to the "Download Models" screen
3. Browse the "Recommended Models" section
4. Click the "Download" button on any model card
5. Monitor the download progress with the progress bar
6. Once downloaded, the model will appear in the "Downloaded Models" section

### Features

- **Progress Tracking**: Real-time download progress with percentage and MB downloaded
- **Resume Support**: Downloads can be resumed if interrupted
- **Disk Space Check**: Automatically verifies sufficient storage before downloading
- **Model Management**: View, select, and delete downloaded models
- **Validation**: GGUF file format validation to detect corrupted downloads

### Storage Location

Models are stored in:
```
/Android/data/com.localslm/models/
```

### Implementation Details

The model download system uses:
- **WorkManager**: For reliable background downloads
- **Jetpack Compose**: For modern UI with Material 3 design
- **Room Database**: For conversation persistence
- **DataStore**: For settings persistence
- **llama.cpp**: For native model inference via JNI

### Code Structure

```
app/src/main/java/com/localslm/
├── data/
│   ├── PredefinedModels.kt          # Model definitions and URLs
│   ├── ModelManager.kt               # Download and management logic
│   ├── ModelDownloadWorker.kt        # Background download worker
│   └── FileManager.kt                # File validation and storage
└── ui/
    ├── ModelDownloadScreen.kt        # UI for model downloads
    └── ModelDownloadViewModel.kt     # ViewModel for download screen
```

## Adding Custom Models

To add more predefined models, edit `PredefinedModels.kt`:

```kotlin
PredefinedModel(
    id = "your-model-id",
    name = "Your Model Name",
    description = "Brief description",
    modelSize = "XB",
    ramUsedQ4 = "~X.X GB",
    primaryStrength = "What it's good at",
    downloadUrl = "https://huggingface.co/path/to/model.gguf",
    quantization = "Q4_K_M",
    estimatedSizeMB = 1000
)
```

## Requirements

- Android 10+ (API level 29)
- ARM64-v8a architecture
- Minimum 4GB RAM recommended
- Sufficient storage space for models
- Internet connection for downloads
