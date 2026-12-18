# Android installer and device compatibility

Use **LocalSLM-Android-universal.apk** from `build/outputs/installers`. It is a signed, optimized application named **LocalSLM**, with a persistent distribution signing identity. It is not a Preview build.

The supported operating system is **Android 10 or newer**. One APK includes ARM64 (`arm64-v8a`), 32-bit ARM with NEON (`armeabi-v7a`), Intel/AMD 64-bit (`x86_64`) and 32-bit x86 (`x86`). Android selects the matching library. No particular phone brand, GPU, NPU, account or cloud inference service is required. This is an Android application; iPhones need a separate iOS application.

RAM and storage requirements depend on the chosen model. The Models screen shows total/available device RAM, free model storage, app bitness, and a context-dependent estimate for each catalog model. Estimates include weights, FP16 KV cache, runtime buffers and RAM headroom. They are admission estimates, not measured peak-memory guarantees. Unknown/custom architectures use a conservative cache estimate and can still need more memory than expected.

The smallest catalog choice is **Qwen2.5-0.5B-Instruct Q4_K_M**, a 491,400,032-byte file. At the default 2,048-token context, its policy estimate is about **0.92 GiB free RAM** and **0.52 GiB free model storage**, in addition to the installed app. Available RAM is different from the device's advertised total RAM. Larger models need correspondingly more resources; Phi's KV cache is much larger than Qwen's for the same context. Reducing context length lowers cache memory.

32-bit processes have a limited virtual address space regardless of physical RAM. The app restricts estimated model working sets to 1.5 GiB there. Model downloads that cannot fit this address-space limit or current storage are disabled with an explanation. Temporary RAM pressure produces a warning, since other apps or a loaded model may later be closed. Model loading rechecks actual free RAM after unloading the previous model and fails with a useful message when the estimate is too large. Native allocation failures are reported without claiming every device/model combination is guaranteed to work.

Catalog files use fixed Hugging Face revisions, sizes and SHA-256 hashes. Importing a trusted local GGUF provides a completely offline setup path. Downloading is optional; model inference and commands remain local. The smallest model is intended for lightweight tasks; it does not have the accuracy or reasoning capacity of larger models.

## Signing and updates

The distribution package is `com.localslm.offline`. This avoids the legacy `com.localslm` signing conflict without uninstalling or modifying that older app. Distribution installs on a fresh phone as **LocalSLM** and subsequent distribution builds use the same signing key. Old app chats/settings/models remain in the old app's separate storage; they do not migrate automatically.

Build on Windows with JDK 17 and the Android toolchain:

```powershell
.\scripts\build-universal.ps1 -JavaHome '<JDK 17 path>' -Offline
```

Remove `-Offline` only when build dependencies need to be downloaded. This build flag concerns Gradle dependencies, not inference behavior. The build creates/reuses a dedicated 3,072-bit RSA signing key under the current user's `.android/localslm` folder. Its password is protected with Windows DPAPI for that Windows account, outside the repository. Keep the signing identity and credentials safely backed up; a replacement key cannot update an existing installation. To move the signing identity to another account/machine, recover its password securely on the original account and configure the `LOCALSLM_KEYSTORE` and `LOCALSLM_KEY_PASSWORD` environment variables when building `:app:assembleUniversal`. Never commit signing keys or passwords.

The script runs the JVM regression suite and universal lint checks, and emits one signed installer. All four ABIs must build; no unsupported CPU slice is silently omitted. Debug/Preview are developer variants and are not the distribution installer.
