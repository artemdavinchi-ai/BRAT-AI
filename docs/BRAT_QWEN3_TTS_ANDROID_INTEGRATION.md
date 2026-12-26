# BRAT Voice — Qwen3-TTS Android Integration Spike

**Status:** implementation research / isolated prototype  
**Branch:** `feature/brat-qwen3-tts-prototype`  
**Parent:** `feature/brat-voice-system`  
**Date:** 2026-12-18

## 1. Decision and scope

The selected audition candidate is **Qwen3-TTS-12Hz-0.6B-CustomVoice**, not a generic Qwen TTS model and not the 0.6B Base checkpoint.

The first objective is a local, on-device Android proof of concept that can load the exact CustomVoice model, synthesize a short Russian utterance, and return 24 kHz mono Float32 PCM to BRAT's existing playback boundary.

This spike must not change BRAT's response generation, command dispatch, speech recognition, conversation memory, or the existing `MainActivity.speak(text, remember)` memory behavior.

Do not remove Piper or Android TTS during this experiment. Do not merge this branch into `main`.

## 2. Confirmed model facts

The official Qwen3-TTS model family documents:
- Russian among its supported languages.
- A 0.6B CustomVoice checkpoint.
- Built-in speaker timbres and instruction-based style/emotion control for CustomVoice.
- Apache-2.0 licensing for the upstream model.

Official sources:
- https://github.com/QwenLM/Qwen3-TTS
- https://huggingface.co/Qwen/Qwen3-TTS-12Hz-0.6B-CustomVoice
- https://huggingface.co/Qwen/Qwen3-TTS-Tokenizer-12Hz

The official Python path uses PyTorch/Transformers and is not itself a native Android deployment recipe. Do not embed Python/PyTorch into BRAT as the first approach.

## 3. Native Android route discovered

A community C++/GGML port exists:
- Runtime: https://github.com/ServeurpersoCom/qwentts.cpp
- Android integration reference: https://github.com/Danmoreng/qwen3-tts-android
- GGUF model package: https://huggingface.co/Serveurperso/Qwen3-TTS-GGUF

The C++ port exposes a C API for model loading, synthesis, model capabilities, named speakers, style instructions, and streaming audio chunks. It supports CPU and other GGML backends. Its README describes 0.6B and 1.7B talkers and Q4_K_M / Q8_0 quantization.

The Android reference app proves that a JNI + CMake + Android NDK integration path exists for arm64 Android. However, that app currently documents a **0.6B Base** model package and a CPU-first path. It is an implementation reference only; do not copy its Base model or assume it proves the selected CustomVoice checkpoint works.

## 4. Model-format caution

Qwen3-TTS needs both:
1. a talker GGUF;
2. a 12 Hz tokenizer/codec GGUF.

For this spike, investigate the matching 0.6B CustomVoice Q4_K_M talker and the compatible tokenizer from the same GGUF release. The published Q4_K_M sizes are approximately 629 MB + 255 MB (about 884 MB total) for the corresponding model package; confirm exact filenames, checksums, and compatibility before registering a downloadable package.

Important terminology warning: upstream Qwen's official model card describes CustomVoice as preset speaker timbres with style instructions. Some third-party GGUF model-card tables use inconsistent wording for `base` and `customvoice`. Treat the actual GGUF metadata and runtime-reported capabilities/speaker list as authoritative. Do not silently substitute Base for CustomVoice.

## 5. BRAT integration boundary

Existing BRAT contracts already provide:
- `VoiceSynthesisRuntime` with `prepare`, `synthesize`, `cancelCurrent`, and `release`;
- `VoiceAudio` as Float32 samples plus sample rate;
- `VoiceController` for profile/model resolution, cancellation, and playback;
- `AndroidAudioTrackPlayback` for mono Float32 PCM;
- `VoiceModelRegistry` and `VoiceModelResourceManager` for model lifecycle.

Implement a separate `Qwen3TtsRuntime` adapter. It must not be mixed into `SherpaPiperOnnxRuntime` or introduce Qwen-specific conditionals into `VoiceController`.

The adapter should:
- validate a Qwen-specific runtime configuration and the exact expected model files;
- load the model once and reuse it while the same model/version remains selected;
- pass explicit Russian language ID, selected named speaker, and optional style instruction;
- translate native failures into meaningful Kotlin exceptions/state details;
- convert the native 24 kHz mono output to `VoiceAudio`;
- serialize native access if required by the C++ runtime;
- signal cancellation through the native streaming callback where supported;
- release native memory deterministically.

Do not change `MainActivity.speak(text, remember)` until the isolated runtime test succeeds.

## 6. Important current architectural limitation

The current `VoiceSynthesisRuntime.synthesize()` contract returns a complete in-memory `VoiceAudio`, and `VoiceController` starts playback only after synthesis completes. Qwen's native API can emit audio chunks while generation is running, but the current BRAT contract cannot yet forward those chunks to playback.

Therefore the first milestone may use buffered synthesis to prove model loading, correctness, and sound quality. A second milestone should add an explicit streaming runtime/playback contract if measurements show that chunked playback materially improves time-to-first-audio. Do not claim end-to-end streaming before that boundary exists.

## 7. Android build strategy

- Target `arm64-v8a` only for the initial device proof.
- Start with CPU backend; do not enable Vulkan/OpenCL until CPU correctness and memory behavior are measured.
- Use Android NDK + CMake + JNI with the Qwen C API.
- Keep GGUF weights outside the APK in app-private storage.
- The existing resource manager currently centers on verified archive installation. Decide whether to distribute a verified two-file archive or extend the resource package format to support multiple independently downloaded files. Do not download large model files without checksum verification and atomic installation.
- Confirm minimum Android API compatibility rather than copying the reference app's minSdk blindly.
- Measure cold model load, warm synthesis, first-audio latency, total generation time, peak RSS, CPU use, temperature, and repeated-request stability on the POCO X7 Pro.

The POCO's GPU branding does not establish that the GGML Vulkan backend is compatible or faster. CPU is the correctness baseline.

## 8. Required gates

### Gate A — exact model/package
- Confirm the exact 0.6B CustomVoice GGUF filenames and tokenizer pairing.
- Inspect GGUF metadata and runtime-reported model kind.
- Enumerate built-in speakers and verify that the intended speaker is available.
- Verify language ID mapping for Russian and the instruction field.

### Gate B — native Android smoke test
- Build the C++ runtime for arm64 Android.
- Load the exact CustomVoice model.
- Generate a short Russian phrase and play it.
- Confirm that it is the intended CustomVoice preset model, not Base or a voice-cloning-only substitute.
- Capture load/synthesis timings and peak memory.

### Gate C — BRAT adapter
- Implement `Qwen3TtsRuntime` behind `VoiceSynthesisRuntime`.
- Add Qwen model configuration and registry metadata.
- Add JVM tests for model-path validation, configuration validation, and runtime state/error mapping using a fake native bridge.
- Keep existing Piper tests and code intact.

### Gate D — narrow app integration
Only after Gates A–C pass:
- route the existing voice facade to the Qwen runtime for the selected Qwen model;
- preserve the existing `ConversationMemory` write in `MainActivity.speak`;
- leave input recognition, command logic, and memory semantics untouched;
- build and test before installing on the POCO.

### Gate E — performance and acceptance
The model is not accepted as BRAT's production voice until real-device measurements and user listening confirm acceptable quality, latency, RAM, thermal behavior, cancellation, and repeatability.

## 9. Explicit non-goals

- No cloud TTS/API dependency.
- No change to incoming SpeechRecognizer.
- No LLM or response-generation changes.
- No voice cloning from a third party's voice as part of this task.
- No removal of Piper or Android TTS.
- No direct edits to `main`.
- No claim that Qwen is production-ready before physical-device validation.


## 10. Implementation checkpoint — native runtime and verified model pair

The first implementation layer is now present on this branch:

- `Qwen3TtsRuntimeConfiguration` pins the talker to the 0.6B CustomVoice family and describes the matching 12 Hz tokenizer.
- `QwenNativeApi` separates the Kotlin runtime from JNI and permits JVM tests with a fake bridge.
- `Qwen3TtsRuntime` implements the existing `VoiceSynthesisRuntime` contract. It validates the actual loaded model type, Russian language metadata and configured speaker before accepting the handle.
- `qwen_jni.cpp` wraps the upstream `qt_*` C ABI, including model metadata, buffered synthesis, cancellation and release.
- `app/src/main/cpp/CMakeLists.txt` fetches a pinned qwentts.cpp commit and its pinned GGML submodule. The initial Android target is CPU-only and arm64-v8a.
- `VoiceModelFilesInstaller` downloads multiple files independently, verifies each SHA-256, stages both files together and atomically promotes the completed model directory.
- `Qwen3TtsModelCatalog` defines the exact GGUF pair and immutable download/checksum metadata.

Pinned runtime source:
- Repository: https://github.com/ServeurpersoCom/qwentts.cpp
- Commit: `f7e9ad57e01b2fb6a3f55785d683e09a19cc0153`
- Runtime license: MIT
- GGML submodule commit: `9b044a1dabb929ba14444fab3fdff5ddebe067ee`

Pinned model files:
- `qwen-talker-0.6b-customvoice-Q4_K_M.gguf` — approximately 605 MB; SHA-256 `b3a7e6613d80f8a703c06267fc1e94d48ce91932ab82ab6e31c50f4ca4868e1e`.
- `qwen-tokenizer-12hz-Q4_K_M.gguf` — approximately 255 MB; SHA-256 `cf3788b4d50aaa665fb6e57c170396aae03a3555fea52d2b5d0cda902d658039`.
- Combined download is approximately 860 MB, before temporary staging and runtime memory.
- Model source: https://huggingface.co/Serveurperso/Qwen3-TTS-GGUF
- The file SHA-256 values were checked against Hugging Face Xet pointer metadata on exact duplicate files attributed to the same upstream model repository. The installer verifies the downloaded bytes, not just HTTP metadata.

The JNI bridge requests the CPU backend explicitly. It returns buffered mono Float32 PCM at 24 kHz. The current BRAT playback contract remains buffered; native streaming is not yet wired to `VoiceAudioPlayback`.

**Not yet complete:** no Qwen runtime is selected by `MainActivity`; the app still uses the existing Piper runtime. No production model download has been performed, no GGUF has been loaded on the POCO, and no Android performance or thermal measurements exist. The new native build and JVM tests must pass before narrow app wiring is considered.

## 11. Next validation gates

1. Confirm GitHub Actions passes JVM tests and assembles the arm64 APK with the pinned native library.
2. Install the prototype APK and the verified GGUF pair on the POCO X7 Pro.
3. Confirm runtime metadata reports `custom_voice`, `russian`, and the selected built-in speaker.
4. Synthesize a short Russian smoke-test phrase and listen for the same voice identity as the auditioned demo.
5. Measure model load time, first synthesis latency, total generation time, peak memory, CPU load, temperature and repeat-request stability.
6. Only after these checks, add Qwen to the app's model registry and route the existing speech-output facade to it behind a narrow model selection.
