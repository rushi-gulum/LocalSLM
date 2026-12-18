# Model provisioning

LocalSLM can be set up completely offline. Open **Models**, enter a safe GGUF filename and its publisher's SHA-256 checksum, then choose the local file. The app verifies it before installation and rechecks it before loading. Keep the checksum from a trusted independent source. Use a compatible instruction-tuned model with supported chat metadata.

Alternatively, press Download on a catalog model. Network access is used only for this explicit action. Catalog revisions, sizes and SHA-256 hashes are pinned in `PredefinedModels.kt`; HTTPS is required on every redirect. Interrupted downloads resume only from matching byte ranges and must pass full verification before installation.

The catalog contains Qwen2.5-3B-Instruct, Phi-3.5-Mini, DeepSeek-R1-Distill-Qwen-1.5B and Llama-3.2-3B-Instruct. The first two names correct earlier labels that referred to different models. Approximate file sizes are 2.1, 2.4, 1.1 and 2.0 GB respectively; runtime memory is larger and depends on context and model architecture.

Select a verified model after importing/downloading. Switching selections or changing context capacity reloads the engine automatically. Once provisioned, chat, rules and caches work in airplane mode. For an independent question, disabling Chat Memory reduces input processing. Settings exposes output limits, Memory Window, deadlines, repetition stopping and cache controls.

Existing catalog downloads are checked against their pinned hashes. Existing custom files without a trust receipt need to be reimported with a trusted checksum. SHA-256 identifies a file; it does not make an untrusted publisher safe.

See [OFFLINE_INFERENCE.md](OFFLINE_INFERENCE.md) for implementation details and tests.
