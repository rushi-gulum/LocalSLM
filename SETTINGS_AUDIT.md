# Settings and chat interaction audit

All settings are stored through DataStore and normalized together. Changes apply to the next request; changing context capacity reloads the model and stops an active request. Slider drags save when released, avoiding repeated model reloads while dragging. Settings navigation waits for pending saves. Related limits are updated atomically.

| Control | Verified behavior |
|---|---|
| Streaming replies | Controls intermediate text visibility; the complete reply is saved either way |
| Chat memory | Includes earlier turns when enabled; otherwise sends only the latest question |
| Reply length | Passed to native generation; limited to context capacity minus at least 64 input tokens and one safety token |
| Time limit | Passed as milliseconds to native deadline/abort checks |
| System instruction | Included in the model chat template; preserves Unicode and complete surrogate pairs within the 2,000-unit limit |
| Offline commands | `/help`, `/calc`, `/convert`, `/about` bypass model inference only when enabled |
| Temperature | Passed to native sampling; zero chooses greedy selection |
| Top-P | Passed to native sampling within 0.01–1; visibly disabled when greedy selection makes it irrelevant |
| Repeat penalty | Passed to the native sampler with prompt history included |
| Context capacity | Reloads the native context; values use supported 512-token increments |
| Input budget | Controls the exact tokenizer-based prompt budget, including question, system instruction and history |
| Reuse prompt computation | Passed to native KV reuse; visibly disabled when Chat memory is off |
| Cache completed answers | Reuses only completed identical greedy requests; visibly disabled above temperature zero |
| Stop repeated output | Passed to native repeated-token/phrase stopping |

The audit corrected inconsistent Top-P and memory-window ranges, reserved-input edge cases, invalid floating-point preferences, and commands separated by tabs/newlines. Rejected chat input remains in the composer so it can be corrected. Busy replies show a local-generation indicator even when streaming is off.

Like/dislike controls and their write APIs are removed. Room migration 3→4 copies existing messages with their IDs and content intact, then removes the feedback column. Historical migration/schema files retain the old column definition solely to upgrade existing installations safely. No model training depended on feedback.

Every assistant reply has a 48 dp copy target in its upper-right corner. Copy preserves raw reply text, Unicode, Markdown and code indentation. Streamed partial replies can also be copied. A temporary checkmark confirms the action. Message text remains selectable. Chat cards use wider layouts, more line spacing and padding; settings use grouped cards and a collapsed advanced section; local model import is collapsed until needed.

Validation includes JVM settings/command tests and ViewModel checks for all generation arguments, memory selection, cache dependencies and streaming behavior. Android tests cover actual preference persistence, valid related limits, copy placement/actions, visible dependencies, and an actual Room 3→4 upgrade preserving chat history. Native KV/deadline/Unicode checks and the catalog-model offline smoke test are described in `OFFLINE_INFERENCE.md` and `ANDROID_COMPATIBILITY.md`.

Final validation for version 2.1.1 (code 4): 76 JVM tests and 5 Android instrumentation tests passed; universal lint reported zero errors. The signed universal APK updated version 2.1.0 in place on the isolated Android emulator, preserved its calculator conversation, and displayed the new copy control without feedback buttons. Chat and settings screenshots were visually reviewed. APK signature and 16 KiB ZIP alignment checks passed; the artifact contains all four supported Android ABIs.
