# BRAT Voice System — Voice Ecosystem Research

**Status:** Research synthesis; architecture recommendations are provisional  
**Branch:** `feature/brat-voice-system`  
**Updated:** 2026-12-18  
**Scope:** Publicly documented capabilities and implementation patterns in real voice products, Android audio APIs, and reusable voice runtimes.

> Research boundary: commercial apps do not publish their complete internal source architecture. This document distinguishes publicly observable product behavior and documented API behavior from assumptions. It does not claim to reverse-engineer proprietary internals.

## Executive summary

The strongest systems treat voice as a managed interaction lifecycle, not as a call to a TTS function.

The most reusable ideas for BRAT are:

1. Separate the conversation/intelligence layer from speech input, speech synthesis, playback and session orchestration.
2. Stream speech when the upstream response is produced incrementally; do not require the entire answer before audio can begin.
3. Treat interruption as cancellation of work, not merely muting the speaker.
4. Distinguish voice activity detection (VAD), end-of-turn detection and semantic turn completion. They solve related but different problems.
5. Give every utterance/request an identity and explicit lifecycle state so stale audio cannot continue after a newer request.
6. Make playback obey Android audio focus, routing and foreground/background lifecycle rules.
7. Keep voice profiles independent from concrete model files and runtime engines.
8. Keep local/offline synthesis possible and avoid making the core assistant dependent on a cloud voice provider.

## Product and platform survey

### 1. ChatGPT Voice

**Publicly documented product behavior**
- Voice is integrated into the same conversation as text, rather than being an isolated transcript-only mode.
- The user can listen while following the text response, switch to typing, and review earlier messages.
- Live voice supports simultaneous listening and speaking, more natural turn-taking and interruptions.
- Voice can coexist with tools and other supported modalities/features.

**Architectural lessons for BRAT**
- Voice output should be another presentation of the same assistant response, not a separate conversation store.
- Text and audio should share a response/request identity and remain synchronized.
- The user should be able to move between voice and text without losing the conversation context.
- A live interaction mode is meaningfully different from one-shot “read this text aloud”.

**What is not public:** the mobile app's complete internal audio pipeline, model hosting topology and exact client-side queue implementation.

Sources:
- https://help.openai.com/en/articles/20001274-chatgpt-voice
- https://chatgpt.com/features/voice/
- https://developers.openai.com/api/docs/guides/realtime-conversations

### 2. Google Gemini Live

**Publicly documented product behavior**
- Continuous, free-flowing voice conversation with the ability to interrupt and redirect the assistant.
- Android sessions can continue while the app is backgrounded; lock-screen continuation depends on settings and device state.
- A persistent Live session is distinct from a single TTS utterance.
- Current product updates describe handing off work while the conversation continues, and continuing some work after the voice session ends.

**Documented API behavior**
- Gemini Live API uses a persistent bidirectional session.
- Its activity-detection configuration exposes speech-start and speech-end sensitivity, prefix padding and silence duration.
- When an interruption is detected, ongoing generation is cancelled/discarded and pending function calls may be cancelled.

**Architectural lessons for BRAT**
- Session lifecycle must be explicit: create, active, backgrounded/paused, resumed, ended, failed.
- Interruption handling must propagate upstream to generation/commands when applicable.
- Background voice requires a deliberate Android service/notification/lifecycle design; it must not be an accidental side effect of an Activity remaining alive.
- Separate a “voice session” from individual “speech jobs” within that session.

**What is not public:** Gemini mobile's full internal component graph and all proprietary model/runtime decisions.

Sources:
- https://support.google.com/gemini/answer/15274899
- https://developer.android.com/ai/gemini/live
- https://docs.cloud.google.com/gemini/platform/models/live-api/configure-language-voice
- https://blog.google/innovation-and-ai/products/gemini-app/new-gemini-live-agent/

### 3. ElevenLabs Speech Engine and ElevenAgents

**Publicly documented architecture**
- Speech Engine can add speech input/output to an externally supplied LLM.
- A documented flow uses a WebSocket connection per conversation: capture/transcribe user speech, send transcript and context to the developer's server, receive streamed LLM text, then synthesize/play audio.
- Its SDK manages connection lifecycle, turn-taking and interruption detection.
- Streaming supports sending text incrementally so synthesis can begin before the complete response is available.
- ElevenLabs describes both cascaded systems (separate ASR, LLM/orchestration and TTS stages) and fused speech-to-speech models.

**Architectural lessons for BRAT**
- A cascaded architecture is modular: each stage can be replaced or tuned independently.
- A single orchestration/session layer is still needed to make separate stages behave as one assistant.
- Streaming reduces perceived latency, but introduces chunk-boundary/prosody concerns.
- A robust interruption signal must cancel the in-flight LLM/task and stop the speech output, not merely stop the audio device.
- “Eager / normal / patient” turn-taking is a useful product-level control, but should be implemented only when BRAT has a real conversational session manager.

**Caution:** ElevenLabs' hosted service is not a suitable default for BRAT's offline-first goal. Its design patterns are useful; its hosted dependencies and pricing are not automatically appropriate.

Sources:
- https://elevenlabs.io/docs/overview/capabilities/speech-engine
- https://elevenlabs.io/docs/overview/capabilities/eleven-realtime
- https://elevenlabs.io/docs/overview/capabilities/audio-streaming
- https://elevenlabs.io/docs/eleven-agents/customization/conversation-flow
- https://elevenlabs.io/blog/interaction-models

### 4. Amazon Alexa

**Publicly documented engineering**
- Amazon describes shared language-level ASR models adapted at runtime using speaker and device context.
- Wake-word processing and contextual recognition can use acoustic/device context to reduce interference and improve recognition.

**Architectural lessons for BRAT**
- Input recognition can benefit from context supplied by the device and active task.
- Wake-word detection, speech capture, transcription and intent interpretation should remain distinct stages.
- Device context can bias recognition without coupling the recognizer to the assistant's entire business logic.

**Limitations of available evidence:** public material reviewed here does not establish Alexa's complete current client/server architecture, TTS internals or precise barge-in implementation. Do not copy undocumented assumptions.

Source:
- https://www.amazon.science/latest-news/the-engineering-behind-alexas-contextual-speech-recognition

### 5. Android platform voice and audio APIs

Android provides useful primitives, but not a complete BRAT voice system.

**VoiceInteractionService**
- The selected global voice interaction service can remain running to support hotwording and voice interaction.
- Android explicitly says this always-running service should stay lightweight; heavyweight work and UI belong in the associated session service and a separate process.
- This is relevant if BRAT later becomes the selected system assistant. It is not required merely to implement in-app TTS.

**TextToSpeech / UtteranceProgressListener**
- The platform TTS API exposes utterance lifecycle callbacks, including start, completion, error, stop and audio chunks.
- Callbacks may arrive on multiple threads.
- This is useful as a reference for lifecycle semantics even if BRAT replaces the platform synthesizer.

**AudioTrack**
- Supports streaming PCM output by writing buffers to an audio sink.
- This is a lower-level option when a synthesis runtime returns PCM rather than a ready-made media file.

**Audio focus**
- Speech playback should declare speech audio attributes and request/manage audio focus appropriately.
- Android 12+ enforces additional focus behavior; apps targeting Android 15+ need to be topmost or use a foreground service to request focus.
- Audio focus loss, calls, navigation prompts and music playback must be tested deliberately.

**Media3 / ExoPlayer**
- Recommended by Android for many playback cases and abstracts device/OS fragmentation.
- Its audio-focus handling can be delegated to the player.
- For true background media playback, Android recommends a foreground service with MediaSession; a short TTS response may need a lighter, purpose-built path rather than automatically adopting a full media-player service.

Sources:
- https://developer.android.com/reference/android/service/voice/VoiceInteractionService
- https://developer.android.com/reference/android/speech/tts/UtteranceProgressListener
- https://developer.android.com/reference/android/media/AudioTrack
- https://developer.android.com/media/optimize/audio-focus
- https://developer.android.com/media/implement/playback-app

### 6. RHVoice Android

**Publicly documented behavior**
- RHVoice is an installable Android TTS engine compatible with Android's standard text-to-speech interface.
- It supports Russian and multiple other languages.
- It uses statistical parametric synthesis and compact statistical voice models.
- The project itself notes that its voices are intelligible but do not have the naturalness of some newer segment-concatenation/neural systems.

**Architectural lessons for BRAT**
- Android's TTS engine interface is a useful integration pattern for system-wide accessibility, but BRAT does not need to expose itself as a system TTS provider in its first iteration.
- Separate downloadable voice data from the engine is a proven packaging pattern.
- RHVoice can serve as a baseline/reference for Russian intelligibility and compact model storage, not necessarily as the final expressive voice engine.

Sources:
- https://github.com/RHVoice/RHVoice
- https://f-droid.org/en/packages/com.github.olga_yakovleva.rhvoice.android/

### 7. Google AI Edge Gallery

**Publicly documented product behavior**
- Google's AI Edge Gallery provides on-device ASR and TTS examples on Android.
- Google's announcement describes compact speech models running locally, with low latency and offline operation, alongside on-device small language models.
- This is a technical showcase/reference app rather than a complete personal assistant product, so it is most useful for studying local model deployment and the practical UX of on-device speech features.

**Architectural lessons for BRAT**
- On-device ASR and TTS are now practical enough to evaluate as real product components, not merely research curiosities.
- A local pipeline can combine streaming transcription, local language models and local speech synthesis without making the cloud the mandatory execution path.
- Benchmark claims from a vendor announcement must still be verified on BRAT's target hardware and with the exact selected models.

Source:
- https://developers.googleblog.com/on-device-speech-recognition-and-text-to-speech-in-google-ai-edge-gallery/

## Runtime candidate: sherpa-onnx

sherpa-onnx is a strong candidate for BRAT's local runtime layer because it supports offline TTS and ASR, Android/Wear OS, ARM64 and Kotlin/Java APIs. Its Kotlin TTS API includes configuration types for several model families. The project also publishes Android TTS samples and model-specific packages.

Russian model examples in its catalogue include:
- `vits-piper-ru_RU-irina-medium`
- `vits-piper-ru_RU-ruslan-medium`
- `vits-piper-ru_RU-denis-medium`
- `vits-piper-ru_RU-dmitri-medium`

The model catalogue provides separate packages and Android ARM64 artifacts. This supports the proposed separation between runtime binaries and independently managed voice resources.

Important distinction: sherpa-onnx being able to load a model does not establish the model's quality, redistribution rights, dataset license or suitability for BRAT's voice identities. Each exact model requires audition, technical validation and legal review.

Sources:
- https://github.com/k2-fsa/sherpa-onnx
- https://k2-fsa.github.io/sherpa/onnx/tts/all/
- https://k2-fsa.github.io/sherpa/onnx/tts/all/Russian/vits-piper-ru_RU-irina-medium.html
- https://k2-fsa.github.io/sherpa/onnx/tts/all/Russian/vits-piper-ru_RU-ruslan-medium.html
- https://github.com/k2-fsa/sherpa-onnx/blob/master/sherpa-onnx/kotlin-api/Tts.kt

## Feature inventory: what a mature voice subsystem may need

This is a research inventory, not a commitment to implement every feature in the first release.

### Speech generation
- Multiple named voice profiles.
- Multiple concrete model implementations per profile, with explicit compatibility and selection rules.
- Local/offline synthesis.
- Streaming/chunked synthesis where supported.
- Pronunciation dictionaries and text normalization.
- Speed/rate controls, pauses and punctuation handling.
- Per-request voice/style parameters only where the model supports them.
- Model warm-up and reuse to avoid repeated cold-start costs.
- Model versioning, integrity checks and rollback-safe updates.

### Playback
- Start, pause where meaningful, stop and immediate cancellation.
- Queue policies: replace current, enqueue, or reject; policy must be explicit per requester.
- Audio focus and interruption handling.
- Correct output routing to speaker, wired headset, Bluetooth and car audio.
- Volume/ducking behavior that respects other apps.
- Lifecycle-safe playback and cleanup.
- Text/audio progress mapping if synchronized highlighting is later required.

### Conversation/session behavior
- Session identity separate from individual utterance identity.
- Speech-start detection and end-of-turn detection.
- Barge-in: user starts speaking while assistant is speaking.
- Cancellation propagation to synthesis, playback and any upstream generation/task.
- Prevention of stale queued audio after a newer turn.
- Optional backchannel/acknowledgment handling only after reliable input turn management exists.
- Resume/recovery rules for backgrounding, route changes and process recreation.

### Voice identity and resources
- Stable profile identity independent of model file.
- Global default profile plus optional mechanism-specific assignment.
- Shared authoritative model catalogue.
- Model readiness states: absent, downloading, verifying, installed, loading, ready, failed, incompatible.
- Download verification, atomic install and safe removal.
- Explicit license/provenance record per model.
- No silent voice substitution when a selected profile is unavailable.

### Diagnostics and quality
- Cold-start and warm-start latency.
- Time to first audio and real-time factor (RTF).
- Peak memory, CPU utilization, thermal impact and battery cost.
- Synthesis failures, playback failures and cancellation latency.
- Device/OS/runtime/model compatibility.
- Repeatable Russian audition corpus and human quality scoring.

## Recommended BRAT architecture

Keep the existing BRAT Voice System contract and implement a modular orchestration layer around replaceable engines.

Suggested boundaries:

1. **Voice Facade / Controller** — accepts text, requester mechanism ID and request metadata; owns the public entry point.
2. **Profile Manager** — resolves the effective profile for the requester.
3. **Model Registry** — authoritative catalogue of model implementations and readiness/compatibility metadata.
4. **Resource Manager** — downloads, verifies, installs, updates and removes model resources.
5. **Runtime Adapter** — stable BRAT interface over sherpa-onnx or another engine. Engine-specific classes must not leak into callers.
6. **Playback Controller** — owns audio output, focus, routing, stop and playback lifecycle.
7. **Session / Request Coordinator** — tracks sessions and utterance IDs, queue policy, cancellation propagation and state transitions.
8. **Diagnostics** — structured events and measurable performance counters.

Do not force all eight responsibilities into one class. The boundaries may be implemented as a small number of modules initially, but their contracts should remain clear.

### Key distinction: one-shot TTS vs live voice conversation

BRAT currently needs a dependable one-shot response-speaking path first. A full-duplex live conversation layer is a later capability.

**Phase 1 — dependable speech output**
- Profile resolution and model registry.
- Local model loading and reuse.
- Synthesis and playback.
- Stop/cancel and error reporting.
- Android audio focus and output routing.
- No changes to the intelligence core or input recognition path.

**Phase 2 — responsive speech output**
- Streaming/chunked output if the selected runtime/model supports it.
- First-audio latency optimization.
- Request replacement/queue policy.
- Robust cancellation and stale-output protection.
- Text/audio synchronization if required.

**Phase 3 — live conversational voice**
- Session coordinator.
- VAD and end-of-turn logic.
- Barge-in and upstream cancellation.
- Background/lock-screen session behavior.
- Backchannels and more advanced turn-taking.

This order prevents the first release from becoming a speculative real-time framework before basic synthesis is reliable.

## Decisions and non-decisions

### Provisional recommendations
- Use sherpa-onnx as the first runtime candidate for an isolated Kotlin proof of concept.
- Keep the runtime behind a BRAT-owned adapter.
- Use Android's audio stack rather than implementing a custom audio engine.
- Build one-shot local TTS first; treat full-duplex live conversation as a later phase.
- Preserve profile identity independently of installed models.
- Make cancellation and audio focus first-class requirements.

### Not yet decided
- Production runtime and version.
- Final voice models for Leon, Amelia, Yana and Tessa.
- Whether the first two voices ship bundled or download on first launch.
- Streaming strategy and chunk size.
- Exact playback implementation (AudioTrack vs Media3 or another appropriate Android primitive).
- Whether BRAT should eventually implement Android's system VoiceInteractionService.
- Full-duplex ASR/VAD implementation and model selection.
- Commercial redistribution and licensing approval for each voice model.

## Directly reusable components and repositories

This section answers a stricter question than the product survey: what can actually be integrated into BRAT as a dependency, adapted from source, or used as an implementation reference.

### Candidate matrix

| Component | What it provides | Android integration path | License / redistribution status | BRAT assessment |
|---|---|---|---|---|
| [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) | Offline TTS, streaming/non-streaming ASR, VAD integrations, keyword spotting, speaker tools | Native Android libraries + Kotlin/Java APIs | Apache-2.0 runtime; every model has its own license | **Primary runtime candidate.** Integrate as a dependency behind BRAT adapters; do not copy the whole repository. |
| [VoxSherpa TTS](https://github.com/CodeBySonu95/VoxSherpa-TTS) | Complete Android TTS app using sherpa-onnx; model catalogue/downloads/settings/playback UX | Android application source | Verify repository license and all bundled assets before reuse | **Implementation reference.** Inspect model management and UI patterns; not yet approved as code to transplant. |
| [HayaiTTS](https://github.com/HayaiApp/HayaiTTS) | Android system TTS engine using sherpa-onnx; extensive model catalogue, model downloads, voice audition | Kotlin Android project; system TTS service | GPL-3.0 app; voice licenses vary | **High-value reference, not a drop-in BRAT dependency.** Its GPL-3.0 terms are a major constraint for copying code into a differently licensed app. Study architecture and catalogue metadata; do not transplant code without a deliberate GPL decision. |
| [piper-kotlin](https://github.com/piper-tts-apps/piper-kotlin) | Kotlin API over Piper C++ core; sentence splitting, SSML helpers, PCM callbacks, AudioTrack player | Android/Kotlin library modules + JNI | Bundles Piper GPL-3.0-or-later core; review espeak-ng and ONNX Runtime notices too | **Technically useful but licensing-heavy.** Do not adopt blindly; compare its streaming/player implementation with direct sherpa-onnx integration. |
| [Vosk API](https://github.com/alphacep/vosk-api) | Offline streaming ASR, Android SpeechService/SpeechStreamService, recognition callbacks | Android library and Java API | Apache-2.0 API; model license must be checked separately | **ASR fallback candidate only.** BRAT already has an input-recognition path; do not replace it in this voice-output task. |
| [Silero VAD](https://github.com/snakers4/silero-vad) | Voice activity detection | ONNX/runtime integration; sherpa-onnx can host VAD models | MIT stated for project/model; preserve notices and verify exact model revision | **Good later candidate** for local speech-start/silence detection, not needed for first TTS milestone. |
| [openWakeWord](https://github.com/dscripka/openWakeWord) | Wake-word/phrase detection framework | Primarily Python today; Android/native integration needs engineering | Code Apache-2.0, included pretrained models CC BY-NC-SA 4.0 | **Do not bundle its stock pretrained models** in a commercial/distributable BRAT build. Framework portability and custom-model route require separate validation. |
| [Spokestack Android](https://github.com/spokestack/spokestack-android) | Older integrated wake word, ASR, NLU and TTS framework | Android library | Apache-2.0 | **Historical reference only.** Last meaningful repository activity is old; not a leading production candidate without maintenance/compatibility verification. |
| Android AudioTrack / Audio Focus / Media3 | PCM output, focus handling, media playback lifecycle | Native Android SDK / AndroidX | Android SDK / AndroidX terms | **Use platform primitives.** No custom audio engine needed. |

### What can be adopted immediately in principle

1. **sherpa-onnx runtime** as the first TTS engine candidate, subject to ABI/build/thermal proof-of-concept and dependency notice review.
2. **Android AudioTrack or Media3** for playback, chosen after confirming the runtime's PCM output and BRAT's playback lifecycle requirements.
3. **A model catalogue/resource pattern** inspired by HayaiTTS and VoxSherpa, but implemented against BRAT's existing Model Registry and Resource Manager contracts.
4. **VAD later**, potentially Silero through sherpa-onnx, after the current input-recognition behavior is separately reviewed and approved.

### What should not be copied wholesale

- **HayaiTTS source:** GPL-3.0. It can be studied, but copying its code into BRAT may impose source-distribution obligations on the combined derivative work.
- **piper-kotlin:** its own Kotlin wrapper includes the GPL Piper core; it is not a license-neutral shortcut.
- **Jarvis Android assistant:** current repository is GPL-3.0; it is a useful end-to-end reference for sherpa-onnx wake word/ASR/TTS integration, but not a safe code donor for a differently licensed BRAT without accepting GPL obligations. The repository notes older commits through 2026-12-08 were MIT; any use of those historical snapshots requires verifying the exact commit and its files/notices.
- **openWakeWord pretrained models:** the code is Apache-2.0, but its included models are CC BY-NC-SA 4.0. Do not treat the framework license as the model license.
- **Any voice weights:** do not redistribute based only on the engine or app license. Check exact model card, source, dataset provenance, license and hashes.

### Reference app: Jarvis for Android

[https://github.com/judejulius/jarvis](https://github.com/judejulius/jarvis)

This is a particularly relevant end-to-end reference because it documents an Android assistant with local sherpa-onnx wake-word detection, streaming offline recognition, interruption/stop behavior and selectable local/cloud TTS. Its component list explicitly records separate licenses for the runtime, models and app. It is not a component BRAT should copy wholesale under the current license assumptions: current repository licensing is GPL-3.0-only, with an older MIT history limited to commits up to a stated cutoff. Treat it as a behavioral/architecture reference unless BRAT deliberately chooses a compatible licensing strategy.

### License gate before integration

For every copied source file, library, native binary, model and voice resource, record:
- exact upstream project and immutable version/commit;
- exact artifact/model file and SHA-256;
- license applying to that artifact (not just repository root);
- required copyright/NOTICE/attribution text;
- source-offer or copyleft obligations triggered by static/dynamic linking or code copying;
- model/dataset/voice rights and commercial-use permission;
- whether the component can be shipped in APK, downloaded separately, or only used locally by the developer.

No component is marked production-approved by this research document. "Technically integrable" and "legally redistributable" are separate gates.

## Sources and reference index

- ChatGPT Voice: https://help.openai.com/en/articles/20001274-chatgpt-voice
- OpenAI Realtime conversations: https://developers.openai.com/api/docs/guides/realtime-conversations
- OpenAI VAD: https://developers.openai.com/api/docs/guides/realtime-vad
- Gemini Live product: https://support.google.com/gemini/answer/15274899
- Gemini Live Android/API: https://developer.android.com/ai/gemini/live
- Gemini Live activity detection: https://docs.cloud.google.com/gemini/platform/models/live-api/configure-language-voice
- ElevenLabs Speech Engine: https://elevenlabs.io/docs/overview/capabilities/speech-engine
- ElevenLabs streaming: https://elevenlabs.io/docs/eleven-api/concepts/audio-streaming
- ElevenLabs turn-taking: https://elevenlabs.io/docs/eleven-agents/customization/conversation-flow
- Alexa contextual ASR: https://www.amazon.science/latest-news/the-engineering-behind-alexas-contextual-speech-recognition
- Android VoiceInteractionService: https://developer.android.com/reference/android/service/voice/VoiceInteractionService
- Android TTS progress callbacks: https://developer.android.com/reference/android/speech/tts/UtteranceProgressListener
- Android AudioTrack: https://developer.android.com/reference/android/media/AudioTrack
- Android audio focus: https://developer.android.com/media/optimize/audio-focus
- Android Media3 playback: https://developer.android.com/media/implement/playback-app
- RHVoice: https://github.com/RHVoice/RHVoice
- sherpa-onnx: https://github.com/k2-fsa/sherpa-onnx
