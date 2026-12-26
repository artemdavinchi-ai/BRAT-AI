# BRAT Voice System — Candidate Technical Architecture Audit

**Status:** Source-based feasibility assessment; no production engine selected  
**Branch:** `feature/brat-voice-system`  
**Date:** 2026-12-18  
**Scope:** Technical architecture, Android integration path, reusable implementation, licensing constraints, and fit with the existing BRAT Voice System specification.

## 1. Executive conclusion

The candidates are not all competing TTS engines. They belong to different layers:

- **sherpa-onnx** is the actual cross-family on-device inference runtime and the strongest TTS integration candidate.
- **HayaiTTS** and **VoxSherpa TTS** are complete Android applications built on sherpa-onnx. They are implementation references for model catalogues, downloads, voice selection, and playback—not alternative inference engines.
- **piper-kotlin** is a separate Android wrapper around the Piper C++ synthesis stack. It overlaps with sherpa-onnx's Piper support and introduces a GPL native dependency chain.
- **Jarvis** is an end-to-end assistant reference showing wake-word → ASR → agent → TTS orchestration, not a standalone TTS engine.
- **Vosk** is speech recognition (ASR), not speech synthesis.
- **Silero VAD** detects speech activity; it does not recognize words or synthesize speech.
- **openWakeWord** detects wake phrases; it is not an ASR or TTS engine.
- **Android AudioTrack / Media3** are playback infrastructure, not synthesis engines.
- **Spokestack Android** is a legacy integrated voice framework and should not be treated as a current first-choice dependency without a fresh maintenance and compatibility audit.

**Provisional direction:** integrate the official sherpa-onnx Android runtime behind a BRAT-owned adapter; use HayaiTTS, VoxSherpa, and Jarvis as source-level architectural references; do not copy their application code wholesale before a deliberate license decision. Keep Piper Kotlin as a comparison/reference, not the default path. Defer Vosk, VAD, and wake-word components because the current approved task is voice output and the existing BRAT input path is explicitly out of scope.

No production approval is granted by this report. Technical feasibility, performance on the POCO, and redistribution rights remain separate acceptance gates.

## 2. Existing BRAT constraints discovered in source

The current branch's `app/build.gradle.kts` shows:

- `compileSdk = 36`
- `minSdk = 26`
- `targetSdk = 36`
- Java source/target compatibility 17
- Android application plugin only; no Kotlin Gradle plugin currently configured
- The only declared dependency is JUnit for tests.

The current `MainActivity.kt` is Java, and the existing Android `TextToSpeech` object is initialized there. The previously approved integration boundary remains unchanged: preserve `MainActivity.speak(text, remember)` and its memory behavior; redirect only the final speech output through a narrow BRAT facade. Do not alter SpeechRecognizer, response generation, command dispatch, memory, or the BRAT intelligence core.

**Implication:** Kotlin examples do not mean BRAT must be rewritten in Kotlin. Sherpa exposes Java/Kotlin APIs. The least disruptive first experiment is to determine whether the official Java API/AAR can be consumed from the existing Java app. Adding Kotlin support is an option only if the actual integration benefit justifies the Gradle/plugin/build changes.

## 3. Candidate-by-candidate assessment

### A. sherpa-onnx — primary inference runtime candidate

**What it is:** a reusable native inference runtime supporting multiple offline speech tasks and model families. The project documents Android/Wear OS support, ARM64, Java/Kotlin APIs, TTS, streaming and non-streaming ASR, VAD integrations, keyword spotting, speaker functions, and other audio tasks.

**Observed architecture:**
- Android-facing Java/Kotlin API.
- JNI bridge into native sherpa-onnx / ONNX Runtime implementation.
- Model-specific configuration objects rather than one hard-coded voice.
- `OfflineTts` can load from an app asset manager or file paths.
- Synthesis can return a complete generated-audio object or deliver PCM samples through callbacks.
- Explicit `free()/release()` lifecycle methods are exposed.

**Fit with BRAT:**
- Very strong fit for the TTS Runtime adapter.
- Concrete model files remain separate from profile identity and can be stored in app-managed storage.
- The Model Registry can resolve a profile to a model manifest; the Sherpa adapter translates that manifest into the correct model-family configuration.
- A single runtime integration can potentially serve multiple model families, avoiding a different native engine for every voice.
- PCM output fits a BRAT Playback Controller using Android AudioTrack or another chosen Android playback component.

**What BRAT still has to own:**
- Profile resolution and per-mechanism assignment.
- Authoritative model catalogue and model-to-profile mapping.
- Download, checksum verification, atomic installation, removal, and update.
- Runtime/model cache policy and memory budget.
- Serialized access where required, cancellation semantics, and lifecycle state.
- Playback focus/routing and interruption handling.
- Model-family-specific manifest validation. A generic model registry must not pretend every TTS family has the same file layout.

**Risks / proof required:**
- Confirm the official Android artifact/version and whether Java-only integration is practical in this project.
- Confirm arm64-v8a native packaging and final APK size; do not package x86 or unused ABIs in release.
- Test model initialization, repeated synthesis, concurrent calls, callback behavior, cancellation, and explicit release.
- The public Kotlin API demonstrates callback-based sample delivery, but callback return semantics and whether it reliably interrupts native inference must be verified against the exact runtime version. Do not promise immediate cancellation until tested.
- Confirm whether the selected model family supports Russian and the desired speaker/style controls.
- Measure cold-start, warm synthesis speed, peak memory, CPU load, thermal behavior, and audio quality on the actual POCO. Do not infer NPU/GPU acceleration from the phone's GPU name.
- Review transitive native dependency notices and model licenses independently.

**Assessment:** strongest candidate to integrate as a dependency. Do not fork or reimplement its inference engine. Keep it behind a BRAT-owned `TtsEngineAdapter` so another runtime can be added later.

Sources:
- https://github.com/k2-fsa/sherpa-onnx
- https://github.com/k2-fsa/sherpa-onnx/blob/master/sherpa-onnx/kotlin-api/Tts.kt
- https://k2-fsa.github.io/sherpa/onnx/tts/

### B. HayaiTTS — strongest model-management architecture reference

**What it is:** a complete Android system TTS application using sherpa-onnx as its inference runtime. It is not a competing neural engine.

**Observed architecture:**
- Kotlin + Jetpack Compose application.
- UI → UseCase → Repository → data source → sherpa-onnx JNI.
- Room for installed voice state; DataStore for settings.
- WorkManager for downloads and resumable work.
- OkHttp for catalog refresh.
- An upstream sherpa-onnx AAR vendored in the app.
- A catalog pipeline reads upstream model indexes and release assets.
- Download flow includes SHA-256 verification, resume/backoff, storage selection, and custom model import.
- The project documents pure-Kotlin domain boundaries, injected dispatchers, typed outcomes, and architecture tests.
- A runtime interface/registry is documented for alternative runtime support.

**Fit with BRAT:**
- Excellent reference for the BRAT Model Registry and Voice Resource Manager.
- Its separation between installed-model persistence, remote catalogue, settings, use cases, and runtime is directly relevant.
- The checksum/resume/install workflow is useful.
- The runtime abstraction and family-aware catalogue are useful patterns.
- Its UI and app-level service registration are not required for BRAT's first milestone.

**What can be reused:**
- Architecture patterns and data-flow design can be independently implemented against the BRAT contracts.
- If BRAT deliberately accepts GPL-3.0 obligations, source reuse may be considered after a file-by-file dependency and notice audit.
- It is not a license-neutral drop-in module.

**What should not be copied blindly:**
- Compose UI and app navigation.
- Its system-wide `TextToSpeechService` implementation, unless BRAT explicitly decides to expose itself as an Android system TTS provider.
- Its entire Room/DI/WorkManager stack; BRAT should adopt only dependencies justified by its own needs.
- Its model catalogue data without independently validating the source and license metadata.

**License:** repository states GPL-3.0. Voice models in its catalogue have individual licenses. GPL compatibility and model redistribution must be reviewed separately.

**Assessment:** use as the main reference for model catalogue, download, install, integrity verification, and runtime abstraction. Do not make HayaiTTS itself a BRAT dependency by default.

Sources:
- https://github.com/HayaiApp/HayaiTTS
- https://github.com/HayaiApp/HayaiTTS/blob/main/docs/ARCHITECTURE.md
- https://github.com/HayaiApp/HayaiTTS/blob/main/ONBOARDING.md

### C. VoxSherpa TTS — compact Android implementation reference

**What it is:** an offline Android TTS application using sherpa-onnx for Kokoro and Piper/VITS model families.

**Observed architecture:**
- Separate Kokoro and Piper/VITS engine entry points.
- Sherpa-ONNX JNI → ONNX Runtime → CPU/NNAPI path described in the project.
- Android AudioTrack used for PCM playback.
- Custom model import from local storage.
- Per-model speaker selection, speed/pitch settings, WAV export, playback notification, and a speech library.
- The project documents emotion tags such as `[whisper]`, `[angry]`, and `[happy]`; these must be inspected in source before treating them as actual neural prosody control. A text tag may be preprocessing/UI behavior rather than a model capability.

**Fit with BRAT:**
- Useful for seeing a smaller Java-oriented app using sherpa-onnx.
- Useful reference for model import, per-model configuration, PCM playback, and Android notification controls.
- The separate engine classes illustrate a family adapter pattern, but BRAT should avoid scattering model-family conditionals across mechanisms.
- Its published performance table is a developer-reported estimate, not an independent benchmark and not a substitute for testing on BRAT's POCO.

**Reuse / license:**
- Repository is GPL-3.0.
- Treat it as a source-reading reference unless BRAT deliberately accepts GPL obligations.
- Do not copy model files from the app without checking the exact model and its separate license.

**Assessment:** high-value source-level reference for Android wiring and playback. Lower architectural depth than HayaiTTS for registry/download lifecycle; not a new inference runtime.

Sources:
- https://github.com/CodeBySonu95/VoxSherpa-TTS
- https://github.com/k2-fsa/sherpa-onnx/discussions/3383

### D. piper-kotlin — alternative Piper-specific native stack

**What it is:** Android Kotlin modules wrapping the Piper C++ synthesizer, espeak-ng phonemizer, and ONNX Runtime. It consumes standard Piper `.onnx` / `.onnx.json` voice pairs.

**Observed architecture:**
- `:piper-engine`: Kotlin API and JNI bridge over native libpiper.
- `:piper-utils`: pure JVM sentence splitter, SSML parser, alignment parser, speed curve.
- `:piper-player`: AudioTrack streaming player.
- Native calls are serialized through a dedicated single-thread executor because the native library is documented as not thread-safe.
- PCM chunks are passed to playback while synthesis proceeds.
- Cancellation is documented as stopping synthesis between sentences; close queues native destruction behind active work.
- Native C/C++ toolchain requires Android NDK and CMake; espeak-ng data is a separate runtime resource.

**Fit with BRAT:**
- Technically useful if BRAT specifically chooses Piper as its only synthesis family.
- Its sentence splitting, chunk streaming, serialized native access, and player separation are useful patterns.
- It is redundant if BRAT adopts sherpa-onnx as a multi-family runtime and uses Sherpa's Piper model support.
- Adding this stack means another native library, phonemizer data, NDK/CMake build path, and separate lifecycle/cancellation semantics.

**License:** piper-kotlin states GPL-3.0-or-later; its third-party native components retain their own licenses. Piper and espeak-ng are GPL-3.0 in the repository's stated dependency set. ONNX Runtime and other notices must also be retained.

**Assessment:** do not choose it as the first BRAT runtime. Use it as a reference for chunk streaming and native-thread safety. Reconsider only if Sherpa cannot meet a specific Piper requirement.

Sources:
- https://github.com/piper-tts-apps/piper-kotlin
- https://github.com/OHF-Voice/piper1-gpl

### E. Jarvis Android — end-to-end voice pipeline reference

**What it is:** a complete Android assistant. It is not a TTS engine and should not be evaluated as a direct voice-output dependency.

**Observed voice pipeline:**
- AudioRecord microphone stream at 16 kHz.
- sherpa-onnx keyword spotter for wake word.
- sherpa streaming ASR.
- Agent/action routing.
- Kokoro local TTS, with optional cloud/system voice alternatives.
- It documents keeping a rolling audio buffer so speech immediately before wake-word confirmation is not lost.
- It documents barge-in: speaking over the assistant or saying stop; wake word during a task can stop or redirect.
- Its reply streamer chunks generated text into sentences and prepares the next sentence while the current one is playing, reducing gaps.
- Chunk size is adjusted according to measured synthesis speed on the device; shorter chunks reduce waiting when synthesis is slower than playback.

**Fit with BRAT:**
- Strong reference for later streaming speech, sentence chunking, wake-word/ASR coordination, interruption, and latency measurement.
- Its TTS chunking pattern is worth a separate controlled experiment after basic one-shot TTS works.
- Its input pipeline must not be transplanted into the current task: BRAT's existing SpeechRecognizer path is explicitly protected.
- The architecture includes agent/accessibility behavior unrelated to BRAT Voice System and should not be copied.

**License caveat:** current repository is GPL-3.0-only. Its README says versions through commit `746f3a4` (2026-12-08) were MIT; any historical code reuse requires pinning that exact commit, checking each file and its notices, and verifying no later GPL code was included. Current main is not a license-neutral donor.

**Assessment:** study the streaming and interruption design; no wholesale source reuse. Keep this as a future voice-session reference, not the first implementation dependency.

Sources:
- https://github.com/judejulius/jarvis
- https://github.com/judejulius/jarvis/blob/master/docs/ARCHITECTURE.md

### F. Vosk — optional ASR engine, not TTS

**What it is:** offline speech-to-text toolkit with Android Java/Kotlin wrappers and streaming recognition.

**Observed architecture:**
- Recognizer consumes audio frames from a stream or supplied AudioRecord.
- Android SpeechService/SpeechStreamService wraps capture and recognition.
- Listener callbacks expose partial, final, timeout, and error results.
- Models are separate from the API and have their own sizes/licenses.

**Fit with BRAT:**
- Not relevant to the current TTS output replacement.
- Could be evaluated later as an alternative to Android SpeechRecognizer if BRAT separately approves replacing its input pipeline.
- The current BRAT input recognizer is out of scope and must remain unchanged.
- Do not add Vosk merely because it is available; it would add another model/runtime and microphone lifecycle.

**License:** API/library Apache-2.0; check the exact recognition model license independently.

**Assessment:** defer. No implementation work in the current Voice System milestone.

Sources:
- https://github.com/alphacep/vosk-api
- https://github.com/alphacep/vosk-android-service
- https://alphacephei.com/vosk/models

### G. Silero VAD — optional speech activity detector

**What it is:** a voice activity detector that classifies audio regions as speech/non-speech. It does not transcribe words and does not synthesize speech.

**Observed integration shape:**
- The project provides PyTorch and ONNX model paths.
- Its README says ONNX Runtime-only deployments must implement their own audio I/O and adapt wrappers/post-processing.
- sherpa-onnx already supports VAD integration paths, including Silero VAD.

**Fit with BRAT:**
- Potentially useful later for deciding when a user starts/stops speaking in a future live voice-session subsystem.
- It does not solve synthesis or playback.
- It is not needed to replace the current Android TTS output.
- If later adopted, prefer evaluating it through the already-selected audio runtime ecosystem rather than adding an independent parallel inference stack.

**License:** project states MIT. Preserve notices and verify the exact model artifact/revision before redistribution.

**Assessment:** defer until a separately approved input/turn-detection milestone.

Sources:
- https://github.com/snakers4/silero-vad

### H. openWakeWord — wake phrase detector, with model-license restriction

**What it is:** wake-word/phrase detection framework, not TTS or general speech recognition.

**Observed architecture:**
- Audio preprocessing computes a mel spectrogram.
- A shared speech feature-extraction backbone creates embeddings.
- A phrase-specific classifier detects the target wake word.
- An Android community example demonstrates AudioRecord → feature extraction → ONNX Runtime inference with threshold, patience, and debounce controls.

**Fit with BRAT:**
- Technically possible to build an Android integration, but not a drop-in Android SDK based on the upstream Python-first project.
- Requires a correctly ported preprocessing pipeline and model-input contract.
- It belongs to future wake-word work, not the current TTS subsystem.
- A custom-trained model may be a route to more permissive distribution, but its training data and model license still need review.

**License:** upstream code Apache-2.0; included pretrained models CC BY-NC-SA 4.0. Do not bundle the stock pretrained models in BRAT if the distribution/commercial plan is incompatible with the non-commercial/share-alike terms.

**Assessment:** defer; do not use stock models. Consider only after a model-specific licensing and Android-validation plan exists.

Sources:
- https://github.com/dscripka/openWakeWord
- https://github.com/yimi74097/openwakeword_android

### I. Spokestack Android — legacy integrated framework

**What it is:** an older integrated voice framework covering wake word, speech recognition, NLU, and TTS.

**Fit with BRAT:**
- The broad component breakdown may be useful as historical architecture reference.
- It is not a focused neural TTS runtime comparable to sherpa-onnx.
- Its age and current maintenance/Android compatibility need verification before any dependency decision.
- It would duplicate several BRAT responsibilities and the existing input path.

**Assessment:** exclude from the first implementation shortlist unless a specific still-maintained component is identified and independently validated.

Source:
- https://github.com/spokestack/spokestack-android

## 4. Comparison matrix

| Candidate | Actual role | Android path | Source reuse | BRAT decision |
|---|---|---|---|---|
| sherpa-onnx | Multi-family TTS/ASR/audio inference runtime | Native Android + Java/Kotlin API/JNI | Prefer dependency integration | **Prototype first** |
| HayaiTTS | Full TTS app / model manager | Kotlin app + sherpa AAR | GPL-3.0 source | **Study architecture** |
| VoxSherpa | Full TTS app / Android playback | Java app + sherpa JNI + AudioTrack | GPL-3.0 source | **Study implementation** |
| piper-kotlin | Piper-specific TTS wrapper/player | Kotlin + JNI + NDK/CMake | GPL-3.0-or-later | **Reference only** |
| Jarvis | Full assistant voice pipeline | Android + sherpa + Kokoro | Current GPL-3.0-only; old MIT snapshot limited | **Study future streaming** |
| Vosk | ASR | Android Java/Kotlin | Apache-2.0 API; model-specific | **Defer** |
| Silero VAD | Speech/non-speech detection | ONNX / sherpa integration | MIT stated; verify artifact | **Defer** |
| openWakeWord | Wake-word detection | Ported preprocessing + ONNX | Code Apache; stock models CC BY-NC-SA | **Defer / no stock models** |
| Spokestack | Legacy voice framework | Android library | Apache-2.0 historically; maintenance gate | **Exclude for now** |

## 5. Proposed BRAT integration architecture

The following is a proposed mapping, not implemented code:

```
Existing BRAT mechanism (e.g. Speaker)
             |
             | SpeechRequest(text, requesterMechanismId)
             v
       BRAT VoiceController
             |
       Profile Manager
             |
       Model Registry <---- Voice Resource Manager
             |
       TtsEngineAdapter
             |
       SherpaOnnxAdapter  ----> sherpa-onnx JNI / ONNX Runtime
             |
        PCM stream/chunks
             v
       BRAT PlaybackController
             |
       Android AudioTrack (or Media3 if requirements justify it)
             |
        Android audio output
```

Important boundaries:
- BRAT owns the stable public interfaces and state machine.
- Sherpa owns neural inference.
- Model-family adapters translate a registry manifest into Sherpa's model-family-specific configuration.
- The model registry stores metadata and readiness, not engine object instances.
- Runtime instances are owned by a runtime manager/cache with an explicit memory policy.
- Playback is independently stoppable.
- A request cancellation token must propagate to synthesis where the engine supports it and always stop queued/active playback.
- Do not assume one model can be unloaded instantly or safely while inference is active; serialize lifecycle operations and test them.

## 6. Important discovery: runtime capability is not voice capability

Sherpa can load many model families, but this does not mean every family supports Russian, expressive tags, voice cloning, or equivalent speaker controls.

A profile such as Leon or Amelia is a BRAT identity. It must map to a tested model configuration that actually delivers the intended voice characteristics. A model's gender label or filename is not enough.

The registry should record capabilities at the model level, for example:
- supported languages;
- speaker IDs and speaker count;
- speed control;
- pitch control, if genuinely supported;
- style/emotion control, if genuinely supported by that model;
- streaming/chunk callback support;
- cloning/reference-audio capability;
- model family and runtime requirements.

Do not expose a UI toggle for a capability that the selected model does not implement.

## 7. Recommended implementation sequence

### Gate 0 — dependency/build compatibility (no source integration yet)
- Confirm current BRAT Gradle/JDK/AGP versions and ABI filters.
- Confirm official sherpa-onnx Android artifact distribution and exact version.
- Check whether its Java API is enough; avoid introducing Kotlin plugin unless required.
- Confirm app minSdk 26 compatibility and arm64 native library availability.
- Record all transitive dependency licenses/notices.

### Gate 1 — isolated runtime proof of concept
- Add the runtime only on the feature branch.
- Do not change MainActivity or existing TTS call path.
- Load one known, legally usable test model from app-managed storage.
- Synthesize a fixed Russian corpus to PCM.
- Play it through a minimal Android test harness.
- Test repeated requests, model reuse, explicit release, cancellation, app lifecycle, and failure recovery.
- Record cold start, warm latency, real-time factor, peak RAM, CPU, and thermal results.

### Gate 2 — compare model families and voices
- Compare at least two Russian-capable model families if available.
- Use identical text and listening conditions.
- Separate quality selection from redistribution approval.
- Do not assign production profile names until audition and legal gates pass.

### Gate 3 — implement BRAT-owned management
- Profile Manager and Model Registry contracts already exist in the architecture specification.
- Implement manifest/catalogue parsing, resource lifecycle, integrity checks, installation state, and runtime adapter.
- Add JVM tests before Android integration tests.
- Only after the subsystem is stable, redirect the narrow existing speech-output call.

### Gate 4 — later voice-session features
- Streaming sentence/chunk output, VAD, wake-word, ASR alternatives, and full-duplex interruption belong to later separately scoped milestones.
- Do not mix them into the first TTS replacement.
- Do not modify the existing SpeechRecognizer or BRAT intelligence core under this audit.

## 8. Immediate decision

Proceed with an isolated **sherpa-onnx Android Java/Kotlin API proof of concept** as the first technical experiment.

Use:
- **HayaiTTS** for model catalogue/download/integrity architecture;
- **VoxSherpa** for Android model-family wiring and AudioTrack examples;
- **piper-kotlin** for native serialization, sentence chunking, and PCM streaming patterns;
- **Jarvis** for future response streaming and barge-in design.

Do not yet:
- select production voice models;
- bundle Russian model weights;
- copy GPL application code;
- add Vosk, VAD, or wake-word modules;
- alter MainActivity, SpeechRecognizer, memory, response generation, or BRAT core.

## 9. License and provenance checklist

For every artifact that might ship with BRAT, record:
1. upstream repository and immutable commit/tag;
2. exact library/AAR/native binary/model files;
3. SHA-256 of every shipped artifact;
4. license of each individual component;
5. copyright and NOTICE text;
6. transitive dependency licenses;
7. model card, training-data provenance, and redistribution/commercial-use rights;
8. attribution and source-distribution obligations;
9. whether the resource is bundled, downloaded, or user-imported;
10. whether removal/update leaves the profile identity intact.

This is a technical due-diligence checklist, not a legal opinion. Any copyleft or unclear model-rights decision must be resolved before release distribution.

## 10. Primary source index

- sherpa-onnx: https://github.com/k2-fsa/sherpa-onnx
- sherpa Kotlin TTS API: https://github.com/k2-fsa/sherpa-onnx/blob/master/sherpa-onnx/kotlin-api/Tts.kt
- HayaiTTS README: https://github.com/HayaiApp/HayaiTTS
- HayaiTTS architecture: https://github.com/HayaiApp/HayaiTTS/blob/main/docs/ARCHITECTURE.md
- HayaiTTS onboarding: https://github.com/HayaiApp/HayaiTTS/blob/main/ONBOARDING.md
- VoxSherpa TTS: https://github.com/CodeBySonu95/VoxSherpa-TTS
- piper-kotlin: https://github.com/piper-tts-apps/piper-kotlin
- Piper engine: https://github.com/OHF-Voice/piper1-gpl
- Jarvis Android: https://github.com/judejulius/jarvis
- Vosk API: https://github.com/alphacep/vosk-api
- Vosk Android service: https://github.com/alphacep/vosk-android-service
- Silero VAD: https://github.com/snakers4/silero-vad
- openWakeWord: https://github.com/dscripka/openWakeWord
- Android openWakeWord example: https://github.com/yimi74097/openwakeword_android
- Spokestack Android: https://github.com/spokestack/spokestack-android

---

## Follow-up: official Android AAR and TTS callback path (2026-12-18)

A fresh inspection of the official `k2-fsa/sherpa-onnx` v2.0.4 release and Android TTS sample found a direct Android integration route:

- Official release asset: `sherpa-onnx-2.0.4.aar`
- Published asset size: 55.4 MB
- Published SHA-256: `1a0408dd0b315e20c2f7a340476c56e5581e923f44e0dc38e9f7750640905efc`
- Release page: https://github.com/k2-fsa/sherpa-onnx/releases/tag/v2.0.4
- Official Android TTS sample: https://github.com/k2-fsa/sherpa-onnx/tree/master/android/SherpaOnnxTts
- Official Android wrapper source: https://github.com/k2-fsa/sherpa-onnx/blob/master/android/SherpaOnnxTts/app/src/main/java/com/k2fsa/sherpa/onnx/Tts.kt

The official sample exposes `OfflineTts`, `OfflineTtsConfig`, `GenerationConfig`, `generateWithConfigAndCallback()`, and explicit `release()`. Its callback receives generated PCM chunks and returns an integer; returning zero stops generation. This provides a concrete cancellation hook for the BRAT runtime.

For Piper models that require eSpeak phonemization, the official Android sample also declares:

`com.github.csukuangfj.piper-phonemize:piper-phonemize:v1.6.1`

The current BRAT repository does not yet include JitPack in dependency repositories. Do not add the dependency or AAR until the Android artifact's ABI contents, 16 KB page alignment, packaging impact, and checksum have been checked against the exact release asset. The 55.4 MB AAR is not the 28.9 MB RKNN-specific AAR; do not substitute the RKNN build for the ordinary Android AAR.

Implementation implication: the current controller's full-buffer `VoiceAudio` contract is sufficient for the first isolated smoke test. The official callback also makes lower-latency chunked playback possible later, but streaming must be introduced deliberately with cancellation and playback lifecycle tests rather than silently changing the first implementation.

## Russian Piper model candidates: licensing and sample availability

The current Piper voice catalogue exposes Russian medium models including Denis, Dmitri, Irina, and Ruslan. The following are the most promising initial male-voice *candidates* for a local technical test, not approved profile assignments:

| Candidate | ONNX size | Model-card dataset license | Notes |
|---|---:|---|---|
| `ru_RU-denis-medium` | about 63.2 MB | CC0 | Current model card says it is fine-tuned from the `rdh` base; model catalogue repository is MIT. |
| `ru_RU-dmitri-medium` | about 63.2 MB | CC0 | Current model card says it is fine-tuned from the Hi-Fi TTS reader 92 base; model catalogue repository is MIT. |
| `ru_RU-ruslan-medium` | about 63.2 MB | CC BY-NC-SA 4.0 dataset | Do not choose as the default redistributable model without resolving the non-commercial/share-alike obligations. |

Sources:
- Catalogue and Denis model card: https://huggingface.co/rhasspy/piper-voices/tree/main/ru/ru_RU/denis/medium
- Dmitri model card and sample: https://huggingface.co/rhasspy/piper-voices/tree/main/ru/ru_RU/dmitri/medium
- Ruslan model card: https://huggingface.co/rhasspy/piper-voices/blob/main/ru/ru_RU/ruslan/medium/MODEL_CARD

Do not assign Denis or Dmitri to Leon until the actual Russian audio sample has been auditioned for timbre, pronunciation, stress, naturalness, and match to the intended baritone. A dataset license and the model repository license are separate facts; preserve both in the model's provenance record.

---

## Sherpa runtime implementation checkpoint (2026-12-18)

### Verified Android integration API

The exact v2.0.4 tag was inspected rather than relying on current `master`. The official Android Java demo declares the JitPack dependency:

`com.github.k2-fsa.sherpa-onnx:sherpa-onnx:v2.0.4`

The official Android TTS sample uses `OfflineTts`, `OfflineTtsConfig`, `OfflineTtsModelConfig`, `OfflineTtsSupertonicModelConfig`, `GenerationConfig`, and `generateWithConfigAndCallback()`. The callback returns 1 to continue and 0 to stop generation. Supertonic receives its language through `GenerationConfig.extra["lang"]`. Sources:
- https://github.com/k2-fsa/sherpa-onnx/blob/v2.0.4/android/SherpaOnnxJavaDemo/app/build.gradle
- https://github.com/k2-fsa/sherpa-onnx/blob/v2.0.4/android/SherpaOnnxTts/app/src/main/java/com/k2fsa/sherpa/onnx/MainActivity.kt
- https://github.com/k2-fsa/sherpa-onnx/blob/v2.0.4/sherpa-onnx/kotlin-api/Tts.kt

### Model-family and license decision

Piper's Russian medium models use `phoneme_type: espeak`. Sherpa's v2.0.4 Android sample uses the separate `piper-phonemize` dependency for that frontend. The piper-phonemize project declares GPL-3.0-or-later. Do not add it to BRAT until the project's distribution/licensing position has been explicitly reviewed:
- https://github.com/csukuangfj/piper-phonemize/blob/v1.6.1/LICENSE.md
- https://huggingface.co/rhasspy/piper-voices/blob/main/ru/ru_RU/denis/medium/ru_RU-denis-medium.onnx.json

Supertonic 3 is an alternative with a built-in text frontend, 31 languages including Russian, and 10 speaker IDs. Its official Sherpa model archive is 128,774,318 bytes with SHA-256:
`82fa96f91c4ef8abaae3a14a3f4153facf88bed821d1f7331cec2700f432c427`

Archive:
https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/sherpa-onnx-supertonic-3-tts-int8-2026-05-11.tar.bz2

The model weights are under OpenRAIL-M, not MIT. Distribution requires passing on the license and making its use restrictions enforceable for downstream users. This is a candidate for an optional technical test only; no final profile assignment has been made. Speaker ID 5 in the code is a provisional runtime default, not an approved Leon voice:
- https://huggingface.co/Supertone/supertonic-3/blob/main/LICENSE
- https://k2-fsa.github.io/sherpa/onnx/tts/all/Russian/supertonic-3-ru.html

### Implemented on the BRAT branch

- Added the exact Sherpa v2.0.4 JitPack dependency and repository.
- Added model-owned `SherpaSupertonicRuntimeConfiguration`; runtime details are carried by a concrete model descriptor, not selected by profile-specific branches.
- Extended `VoiceModelDescriptor` with optional runtime configuration.
- Added `SherpaOnnxRuntime`: validates model paths, initializes/reuses the selected Supertonic model, synthesizes PCM, uses Sherpa's callback for cancellation, and explicitly releases native resources.
- Added `AndroidAudioTrackPlayback`: streams Float32 mono PCM, tracks completion, and stops/releases playback independently of synthesis.
- Added JVM tests for runtime-configuration defaults, invalid speaker IDs, invalid tuning, and path traversal.

The runtime and playback adapters are not connected to `MainActivity`. No model archive has been downloaded or bundled. No APK has been built or sent to a device. CI still needs a runner-backed build to validate the Android dependency and native packaging.

### Follow-up implementation detail

The native `OfflineTts` object is now behind an injectable `SherpaTtsFactory` / `SherpaTtsEngine` boundary. This keeps JVM tests independent of loading Sherpa's JNI library and allows the runtime's model-file validation, initialization/reuse, generation configuration, cancellation callback, and release lifecycle to be tested with a fake engine.

Added three `SherpaOnnxRuntimeTest` cases:
- prepare once and reuse the same selected model;
- stop generation through the Sherpa callback when the cancellation signal is set;
- refuse initialization if any required model file is missing.

Added four `VoiceRuntimeConfigurationTest` cases covering defaults, speaker range, tuning validation, and path traversal. These tests are committed but remain unverified by GitHub Actions until a runner is allocated.

### Local verification note

The standalone `VoiceRuntimeConfiguration.kt` was compiled with the installed Kotlin compiler, and a small local harness passed five assertions for its defaults and rejection of invalid speaker IDs and unsafe paths. This does not substitute for the Android Gradle build or the committed JUnit suite.


## 2026-12-18 — Model archive extraction decision

### Selected adapter for the current Supertonic TAR.BZ2 package

Apache Commons Compress 1.28.0 is integrated as a replaceable implementation of
the BRAT `VoiceModelArchiveExtractor` port.

Reasons:
- official TAR and BZip2 stream APIs;
- direct stream composition (`BZip2CompressorInputStream` →
  `TarArchiveInputStream`);
- Java 8+ baseline, compatible with the project's Java 17 compile target;
- Apache-2.0 license;
- required compile dependencies reported as Commons Codec, Commons IO and
  Commons Lang, each Apache-2.0;
- no new native archive library or ABI is required.

The extractor applies strict path checks, rejects links and special TAR entry
types, limits entry count and expanded bytes, checks cancellation and verifies
actual file lengths. Model package metadata supports a nested model-root
directory because the official Supertonic archive sample uses
`sherpa-onnx-supertonic-3-tts-int8-2026-05-11/` as its top-level directory.

### Alternatives considered

- ArchiveKodec 0.2.0: Apache-2.0 and pure Kotlin, but the public API is not yet
  frozen. Its whole-array APIs are unsuitable for large model payloads; its
  newer streaming adapters warrant a later benchmark rather than being added
  alongside the selected implementation.
- libarchive-android 1.1.7: Apache-2.0 Android wrapper with streaming native
  archive support, but adds native binaries and bundled native dependency
  notices/ABI considerations. Retain as an alternative if the pure-Java
  extractor proves too slow.
- 7-Zip Android bindings: not selected; licensing and native packaging require
  a separate audit.

### Current gate

The Apache adapter is integrated with bounded streaming extraction and JVM
tests. Do not mark the archive pipeline production-ready until CI compiles and
runs the tests, the real official Supertonic archive is extracted in a
controlled test, and the download transport enforces HTTPS redirects, byte
limits, timeouts and cancellation.


### HTTPS download transport implementation

The resource manager now has a concrete `HttpURLConnection` adapter. It manually
handles a bounded redirect chain, rejects HTTPS-to-HTTP downgrades, applies
connect/read timeouts, disables transparent content encoding, enforces a maximum
byte count even without Content-Length, reports progress, supports cancellation
and removes partial downloads on failure.

The unit tests cover protocol downgrade rejection and invalid limits. Real
network redirect, timeout and server behavior still require integration testing.
