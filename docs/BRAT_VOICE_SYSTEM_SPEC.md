# BRAT Voice System — Architecture Specification

**Status:** Architecture baseline / pre-implementation  
**Branch:** `feature/brat-voice-system`  
**Base:** `fa64583b74839ba4aabe642c18e2781c60c841d6`  
**Scope:** Local voice synthesis subsystem and its narrow integration boundary with BRAT.

## 1. Purpose

BRAT Voice System is an independent subsystem responsible for turning already-prepared text into speech and routing the resulting audio to Android audio output.

This is not merely a replacement for Android `TextToSpeech`. It owns voice identity resolution, model discovery and lifecycle, synthesis runtime, and playback control.

The BRAT intelligence/core remains responsible for producing the text. Voice System must not generate, rewrite, reinterpret, or otherwise alter the semantic content of responses.

## 2. Non-negotiable integration boundary

The existing response-generation and command logic must remain untouched.

The current central `MainActivity.speak(text, remember)` path has two responsibilities:
1. optionally append the assistant text to `ConversationMemory`;
2. send the already-prepared text to speech output.

The memory operation must remain intact and in the same logical place. Only the final speech-output call is redirected through a small adapter/facade to BRAT Voice System.

Do not modify:
- conversation generation and response selection;
- command parsing, dispatch, and execution semantics;
- memory extraction, storage, retrieval, or conversation history;
- incoming speech recognition;
- music and other command behavior;
- the text content or timing decisions made by existing producers, except where a later, separately approved feature explicitly requires it.

The subsystem must also be independently testable without launching `MainActivity`.

## 3. Core architectural principle: profiles are identities; models are implementations

A **voice profile** is a stable logical identity, such as Leon or Amelia. A **voice model** is a concrete installed resource used to synthesize that identity. These are not interchangeable.

A profile remains registered even when its model is not installed. Model installation state must never determine whether the profile identity exists.

The initial profile catalogue is:

| Profile ID | Display name | Initial delivery |
|---|---|---|
| `leon` | Леон | Bundled / available immediately |
| `amelia` | Амелия | Bundled / available immediately |
| `yana` | Яна | Optional download |
| `tessa` | Тесса | Optional download |

The catalogue must be extensible. Do not hard-code an architectural limit of four profiles or four models.

## 4. Components and responsibilities

### 4.1 Voice Profile Manager

Single authority for profile identity and profile selection.

Responsibilities:
- maintain/register the known profile definitions;
- expose stable profile IDs and display names;
- store the global default profile;
- store optional per-mechanism profile assignments;
- resolve the effective profile for a requesting mechanism;
- validate that a requested profile is known;
- distinguish profile selection from model installation/readiness;
- publish a consistent configuration snapshot when assignments change.

Resolution rule:
1. use an explicit per-mechanism assignment, if one exists;
2. otherwise use the configured global default;
3. if neither is valid, return a defined configuration error; do not silently select an arbitrary voice.

The Profile Manager does not download models and does not synthesize audio.

### 4.2 Model Registry

A shared, authoritative catalogue of concrete voice models known to this app installation.

Each mechanism must be able to work with the same current catalogue through the Voice System API. Mechanisms must not maintain separate hard-coded copies of the model list.

Each model entry should expose, as applicable:
- stable model ID;
- associated profile ID;
- model/runtime format and required runtime version;
- model version;
- delivery type (bundled or downloadable);
- installed resource location managed internally;
- installation and validation state;
- integrity metadata (e.g. checksum);
- compatibility and readiness information.

The registry represents actual installed/available resources. It is not the source of profile identity or user selection.

### 4.3 Voice Resource Manager

Owns model resource lifecycle:
- discover bundled resources;
- download optional resources;
- verify size, checksum, manifest and compatibility;
- install atomically into app-managed storage;
- register/unregister installed model entries;
- update models safely;
- remove optional models without deleting their profile definitions;
- recover from interrupted or failed downloads/installations.

Initial delivery policy:
- Leon and Amelia must be available immediately after app installation.
- Yana and Tessa are optional downloads.
- The exact packaging/delivery mechanism is not yet selected and must be researched before implementation.

A failed or incomplete installation must never be reported as ready.

### 4.4 Voice Controller / Facade

Entry point used by the rest of BRAT.

Responsibilities:
- accept a speech request from a mechanism;
- identify the requesting mechanism;
- ask Profile Manager for that mechanism's effective profile;
- ask the Model Registry to resolve the installed model for that profile;
- validate readiness and compatibility;
- coordinate synthesis and playback;
- return observable success/failure/state information.

The calling mechanism should not select a model by implementation-specific filename or know TTS engine internals.

### 4.5 TTS Runtime

Executes synthesis using the selected installed model.

Responsibilities:
- initialize/reuse the appropriate runtime/model;
- synthesize text into audio data;
- expose progress/state and meaningful errors;
- support cancellation of in-progress synthesis;
- release model/runtime resources safely;
- remain independent of profile display names and BRAT conversation semantics.

Runtime model selection is data-driven from the registry. No profile-specific branches such as `if (profile == LEON)` scattered through runtime code.

### 4.6 Playback Controller

Owns audio playback after synthesis.

Responsibilities:
- accept generated audio;
- route it to Android's audio output APIs;
- manage playback lifecycle and audio focus as required;
- stop active playback;
- report playback state and failures;
- release audio resources.

Android remains the final audio-output layer. Playback Controller is not a second synthesis engine.

## 5. Request flow

Example: the Speaker mechanism needs to speak a prepared response.

1. Speaker submits a request containing the prepared text and its stable mechanism ID (for example, `speaker`).
2. Voice Controller asks Profile Manager to resolve the effective profile for `speaker`.
3. Profile Manager returns a stable profile ID (for example, `amelia`).
4. Voice Controller / TTS Runtime resolves that profile ID against the shared Model Registry.
5. The registry returns the matching installed model entry, if present.
6. The system verifies that the model is installed, valid, compatible, and ready.
7. TTS Runtime synthesizes the text with that model.
8. Playback Controller sends the resulting audio to Android audio output.
9. Completion, cancellation, or failure is reported through the subsystem's state/result contract.

The caller identifies itself; it does not independently guess which voice model should be used. Profile Manager determines the effective profile. Runtime resolves that profile to a concrete installed model.

If the selected profile exists but its model is not installed, return a specific `MODEL_NOT_INSTALLED`-style result and expose the option to install it. Do not silently fall back to another profile.

## 6. Per-mechanism profile assignments

The system must support:
- one global default profile;
- optional profile assignment per mechanism;
- resolving the effective profile for each request;
- changing assignments at runtime;
- future mechanisms without modifying the TTS Runtime or adding profile-specific code.

Illustrative assignments only:

| Mechanism ID | Assigned profile |
|---|---|
| `speaker` | `leon` |
| `notifications` | `amelia` |
| `background_communication` | `yana` |

These are examples, not product defaults.

Mechanisms access the shared profile/model information through stable APIs. They must not embed their own divergent profile catalogues. Profile assignment and model availability are separate concerns.

## 7. State and error model

At minimum, distinguish:
- profile unknown / invalid assignment;
- model not installed;
- model downloading;
- model verifying / installing;
- model installed but incompatible;
- model ready;
- synthesis in progress;
- playback in progress;
- cancellation requested / cancelled;
- synthesis or playback failure.

Suggested speech lifecycle:
`IDLE → RESOLVING_PROFILE → RESOLVING_MODEL → SYNTHESIZING → PLAYING → COMPLETED`

Failure and cancellation paths must be explicit. `stop()` must cancel synthesis when possible and stop active playback; stopping playback alone is insufficient if synthesis continues consuming resources.

Concurrent requests and queue policy must be defined before implementation. Preserve the current observable behavior unless a change is explicitly approved.

## 8. Proposed public contracts (conceptual, not final code)

A request should carry at least:
- `text`;
- `requesterMechanismId`;
- optional request/priority/queue metadata, if required.

Profile resolution should accept a mechanism ID and return:
- effective `profileId`;
- profile metadata needed by the caller;
- assignment source (mechanism-specific or global default);
- configuration revision/snapshot identifier if needed for consistency.

Model resolution should accept a profile ID and return:
- matching model metadata;
- installation/readiness/compatibility state;
- a typed error if no usable model exists.

The facade should expose operations conceptually equivalent to:
- `speak(request)`;
- `stop(requestId?)` or a clearly defined global stop;
- `getState()`;
- `release()`.

Exact Kotlin interfaces, threading model, callbacks/flows, and dependency-injection approach are intentionally deferred until the engine/runtime choice and lifecycle requirements are researched.

## 9. Testing strategy: minimize physical-device iterations

### Level 1 — JVM/unit tests and CI
Test without Android hardware:
- profile registration and lookup;
- global default and per-mechanism assignment resolution;
- profile changes and configuration consistency;
- registry lookup and dynamic catalogue updates;
- installed/not-installed/incompatible states;
- no silent profile fallback;
- resource-manager state transitions using fakes;
- request routing and error mapping;
- cancellation/state-machine behavior using fake runtime and playback;
- extensibility beyond the initial four profiles.

### Level 2 — emulator/instrumentation
Test:
- Android runtime initialization;
- model loading and storage access;
- synthesis-to-audio handoff;
- playback lifecycle and stop behavior;
- app lifecycle, interruption and recovery;
- resource installation/update/removal.

Use lightweight test models or deterministic audio fixtures where possible.

### Level 3 — physical POCO validation
Reserve for checks that require real hardware:
- actual voice quality and intelligibility;
- synthesis latency and playback latency;
- RAM/CPU/thermal impact;
- Android audio routing and interruptions;
- stability on the target Android/HyperOS build.

Do not send every intermediate architecture change to the phone. Physical-device testing is a late validation gate, not the primary debugging loop.

## 10. Delivery and build variants

Keep model payloads out of routine development builds where possible.

Target build/resource strategy:
- Development: subsystem code with fake runtime and no production model payloads;
- Integration: runtime integration with small test fixtures/models;
- Release: Leon and Amelia resources included or delivered through a verified install-time mechanism;
- Optional resources: Yana and Tessa downloaded on demand.

The exact Android packaging mechanism (APK assets, Play Asset Delivery, another install-time bundle mechanism, or app-managed first-run download) must be chosen only after checking distribution constraints, offline-first expectations, app size, licensing, and installation reliability.

## 11. Engine and model selection — open research gate

No synthesis engine or model is selected by this specification.

Before choosing, evaluate:
- Android support and maintenance status;
- offline operation and on-device inference;
- Russian pronunciation and naturalness;
- voice identity quality and ability to support distinct profiles;
- CPU/GPU/NNAPI support and compatibility with target devices;
- cold-start and warm synthesis latency;
- peak RAM, model size, storage footprint and thermal behavior;
- streaming/partial output support, if needed;
- synthesis cancellation;
- licensing for app redistribution and bundled/downloaded models;
- runtime and model versioning/update strategy.

A profile is not defined by a specific engine. The profile identity must survive a future engine/model migration.

## 12. Explicit non-goals for the first implementation

- Rewriting BRAT's intelligence, response generation, memory, or command systems.
- Replacing incoming speech recognition.
- Cloud-dependent synthesis.
- Requiring a separate third-party TTS application.
- Hard-coding exactly four profiles.
- Silently substituting another voice when the selected model is unavailable.
- Building a full voice-profile editor/UI before the subsystem contracts and runtime are validated.

## 13. Implementation gates

1. **Architecture and contracts:** approve component boundaries, request flow, state/error model, and assignment semantics.
2. **Engine/model research:** select a viable runtime and concrete Russian models based on measured constraints and redistribution licenses.
3. **Isolated subsystem skeleton:** implement registry/profile manager/facade with fake runtime and unit tests.
4. **Runtime integration:** load and execute a test model outside MainActivity.
5. **Resource lifecycle:** bundled and optional model installation/verification/update/removal.
6. **Playback integration:** Android audio output, state, cancellation and stop.
7. **Narrow BRAT integration:** redirect only the existing final speech-output call while preserving conversation-memory behavior.
8. **Release validation:** two bundled profiles, optional downloadable profiles, regression suite and targeted POCO checks.

---

**Change-control rule:** Any change that crosses the integration boundary into BRAT core, changes response semantics, or alters existing command/memory behavior requires explicit review and approval before implementation.

---

## Source audit: existing BRAT input path (2026-12-18)

The current Android source already routes recognized speech into the existing BRAT memory and intent/command path. Do not add a parallel voice intent parser or a second conversational gate.

Observed path in `MainActivity.onResults()`:

1. `SpeechRecognizer` provides the recognized phrase.
2. The phrase is added to the existing `ConversationMemory`.
3. An active clarification is handled by `ConversationManager.handleReply()`.
4. Otherwise, `MemoryFactExtractor` checks whether the phrase contains a fact to remember.
5. `MemoryQueryResolver` and the existing memory lookup handle memory questions.
6. Remaining phrases go to `CommandDispatcher.dispatch()`.
7. `CommandDispatcher` first uses `CommandParser`, then delegates unresolved phrases to `IntentResolver`.
8. Existing `executeCommand()` performs the action and returns its response through `MainActivity.speak()`.

Consequences for Voice System integration:

- The incoming SpeechRecognizer path is already connected to the existing command/intent mechanism. Preserve it; do not replace the recognizer.
- Voice output is a separate boundary: `MainActivity.speak(text, remember)` should keep its existing conversation-memory responsibility and delegate only audio generation/playback to Voice System.
- If a later refactor introduces an explicit input adapter, it must forward the original utterance and relevant conversation metadata into this same existing route. It must not duplicate parsing, intent scoring, memory, or command execution.
- In the currently inspected source tree, `IntentResolver` and `CommandParser` are rule-based. Memory fact extraction and memory retrieval exist, but a separate general-purpose conversational response generator was not found. Natural free-form conversation must not be falsely treated as an already implemented capability.


## 14. Resource manager implementation checkpoint (2026-12-18)

The first platform-independent resource lifecycle coordinator is implemented on
`feature/brat-voice-system`.

Current responsibilities:
- validate downloadable package declarations (HTTPS source, SHA-256, optional exact archive size, expected relative file paths);
- publish explicit DOWNLOADING, VERIFYING, INSTALLING, READY, FAILED and CANCELLED states;
- delegate network transfer and archive-format handling through injected interfaces;
- verify the downloaded archive checksum before extraction;
- verify required model files after extraction;
- require archive extractors to reject path traversal;
- promote the staged directory with an atomic filesystem move;
- clean temporary resources after success, failure or cancellation;
- attach per-model license metadata to the registered model descriptor.

The license metadata is descriptive and supports notices/auditing. It is not a substitute
for the actual license text or for any obligations imposed by that license.

Intentional limitations at this checkpoint:
- the HTTPS downloader and TAR.BZ2 extractor now have concrete implementations;
- no model URL or license acceptance policy is hard-coded;
- model registry persistence across process restarts is not implemented;
- model replacement/update and removal are not yet implemented;
- real-network redirect/timeout behavior and extraction of the official model archive have not yet been exercised in CI;
- the resource manager uses injected transport/extractor ports so JVM tests do not need
  Android networking or native model dependencies.

These are deliberate seams, not claims that model installation is already production-ready.
Before connecting the Supertonic archive, select and test a compatible downloader and a
TAR.BZ2 extractor, audit their licenses, and add archive-entry path/size limits.


## 15. TAR.BZ2 extraction adapter checkpoint (2026-12-18)

Apache Commons Compress 1.28.0 is now used behind the
`VoiceModelArchiveExtractor` port. The selected API supports streaming BZip2
decompression and TAR entry iteration, avoiding a full archive or expanded
model copy in heap memory.

The concrete adapter:
- accepts regular files and directories only;
- rejects links, devices and sparse-file entry types;
- rejects absolute paths, drive-prefixed paths, dot segments and duplicate paths;
- validates canonical output paths before writing;
- enforces entry-count, per-file and total expanded-size limits;
- checks cancellation during extraction;
- verifies each extracted file against the size declared in the TAR entry.

The Supertonic 3 archive uses a top-level directory named
`sherpa-onnx-supertonic-3-tts-int8-2026-05-11`. The package declaration therefore
supports `modelRootPath`, allowing the registry's `modelLocation` to point to
that nested model directory while the resource manager retains the full package
directory for cleanup and future updates.

Dependency note:
- Apache Commons Compress 1.28.0 is Apache-2.0 and requires Java 8 or newer.
- Its listed required compile dependencies are Commons Codec, Commons IO and
  Commons Lang; those are also Apache-2.0.
- No native archive ABI is introduced by this adapter.

This adapter and its tests are implemented, but the complete Android Gradle test
suite has not yet been confirmed green. The production downloader, persistent
registry, update/removal workflow and model-specific manifest remain separate work.


## 16. Download transport implementation checkpoint (2026-12-18)

A production-shaped `HttpUrlConnectionVoiceModelDownloadTransport` adapter is
implemented behind the download port. It:
- requires HTTPS for the initial URL and every redirect;
- follows redirects manually with a bounded redirect count;
- applies connection and read timeouts;
- disables transparent content encoding so the received byte count remains auditable;
- enforces a configurable maximum download size, including when Content-Length is absent;
- checks cancellation while reading and reports byte progress;
- verifies Content-Length when the server provides it;
- removes partial output on failure.

The implementation has unit coverage for rejecting plain HTTP and invalid limits.
A real HTTPS transfer, redirect chain and timeout behavior still require CI/integration
verification. The package checksum remains the final integrity authority.
