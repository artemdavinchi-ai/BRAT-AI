# BRAT Output Pipeline Restart — Architecture Decision

Date: 2026-12-14
Target branch: spike/brat-rendering-benchmark
Status: architecture plan only. No production renderer or physics code changed by this document.

## 1. Decision

Restart the outgoing ORB pipeline as a GPU-resident compute-to-render path.

The target is not to make CPU mesh upload marginally faster. The target is to remove the full per-frame CPU geometry hand-off from the steady-state path:

CPU input/events -> GPU matter and surface compute -> GPU render -> presentation

The CPU remains responsible for orchestration, user input, contact/event collection, lifecycle, configuration, diagnostics, and any low-rate CPU interaction proxy. The GPU owns bulk per-vertex, per-edge, and per-triangle work plus renderable geometry.

Preserve BRAT Runtime, Logic/Visual separation, the backend-neutral Surface Data Contract, current organic geometry and matter behavior as the reference model, Graphics Lab, and existing benchmark paths. Keep the primary branch unchanged until a candidate passes device validation.

Do not claim Vulkan compute is integrated into ORB until a full compute-to-render implementation runs on the POCO.

## 2. Source audit

Audited branch: spike/brat-rendering-benchmark.

### Current ORB path remains CPU-driven

OrganicOrbGeometryRuntime schedules rest-mesh generation and PrimaryShapeDynamics on the BRAT-Organic-Geometry worker.

Rest mesh generation calls OrganicOrbMeshGenerator and rebuilds normals.

PrimaryShapeDynamics creates per-vertex MatterVector3 lists, rebases state, builds contacts, calls SurfaceFieldMatterSolver for positive delta time (including empty-contact ticks), applies the result by copying vertex/index data, and rebuilds normals.

SurfaceFieldMatterSolver performs edge coupling, shape-memory forces, signed-volume and volume-gradient passes, contact forces, and integration on CPU.

The Vulkan benchmark is a separate JNI/native microbenchmark. It does not replace these calls and does not share a GPU buffer with Filament.

### Current Filament hand-off

FilamentOrbSceneBinding.uploadGeometry currently:
1. copies the interleaved mesh to a FloatArray;
2. writes that array into a direct ByteBuffer;
3. calls VertexBuffer.setBufferAt;
4. builds and publishes a CPU SurfaceGeometrySnapshot.

The mesh has 24,513 vertices and 8 floats per vertex (position, normal, UV): 784,416 bytes per full vertex payload. At 24 geometry updates/second this is about 18.8 MB/s before intermediate copies, CPU preparation, native/driver work, or surface snapshots.

Filament documents setBufferAt as copy-initializing input data. The measured Java call duration is not GPU transfer completion time.

The current Filament material is an UNLIT baseline with simple UV sine fields and contact coloration. It is not the intended final optical stack. The current source therefore does not establish that fragment shading or final optical effects dominate the cost.

FilamentGraphicsRenderer.lastCpuSubmissionNanos measures a CPU-side envelope around beginFrame, binding synchronization, render submission, and endFrame. It is not a GPU execution timer.

### Diagnostic gap

The current benchmark has CPU/GLES/Vulkan microbenchmarks and upload-call timings, but no authoritative GPU stage timing for the full ORB frame. The next baseline must separately measure CPU preparation, buffer hand-off, GPU compute, GPU vertex/fragment/render work, queue/fence waits, presentation latency, and thermal behavior.

## 3. Backend architecture decision

### Preferred target: native Vulkan graphics backend for ORB

Implement a BRAT GraphicsRenderer backend whose persistent Vulkan device owns both compute and graphics resources.

A standalone Vulkan compute device cannot be assumed to share buffers directly with the existing Filament engine. No unverified external-memory import or Filament interop assumption is allowed.

The Vulkan backend owns persistent VkInstance, VkPhysicalDevice, VkDevice, queue selection, Android Surface/ANativeWindow swapchain lifecycle, descriptors, pipelines, command resources, synchronization, static topology/index resources, ring-buffered frame resources, presentation, and device-loss/recreation behavior.

Filament remains a comparison/reference backend and may continue serving other content. It is not the target consumer of Vulkan compute buffers unless a separately validated interop design proves safe and worthwhile.

### GPU-resident frame path

1. CPU submits compact frame parameters, contact samples, and control events.
2. GPU compute updates persistent matter state and current surface positions/normals as required.
3. A precise Vulkan memory dependency makes compute writes visible to graphics.
4. Vertex/graphics stages consume the same GPU-resident surface buffer.
5. The frame is presented without full vertex readback to CPU.
6. CPU readback is reserved for diagnostics or a deliberately low-rate/small interaction proxy.

Use device-local memory where appropriate and profile actual bandwidth/cache behavior. Do not assume unified memory makes synchronization free.

Avoid a fence wait after every dispatch. Use per-frame resources and fences/semaphores to prevent overwrite hazards while allowing CPU/GPU overlap. Use narrow stage/access dependencies rather than broad pipeline drains.

### Geometry and matter data

- Upload immutable topology, adjacency/edge lists, masses, and material constants once per topology revision.
- Keep positions, velocities, forces, volume state, and mutable fields resident on GPU.
- Avoid per-frame CPU MatterVector3 lists, FloatArray copies, and copied index arrays in the steady-state GPU path.
- Preserve the current physical model as the reference during porting. Validate forces, volume preservation, contact response, recovery, bounds, and stability against CPU golden cases.
- Start with the existing 24,513-vertex render topology to preserve visual behavior. Test reduced simulation resolution or a derived render surface only as a measured follow-up.
- Keep Surface Data backend-neutral. If CPU hit-testing needs geometry, evaluate a small low-rate collision proxy or a separately validated GPU picking path. Do not read back the full render mesh every frame.

## 4. Staged implementation

### Stage 0 — freeze and instrument current baseline
- Save current CPU/Filament baseline and device report.
- Add explicit CPU stage timings and allocation/byte counters.
- Add Filament upload completion callback timing where supported, distinguishing API-call time from completion.
- Capture actual GPU frame traces on POCO with Android Performance Analyzer / Android GPU Inspector as available.
- Record display refresh, presented frame cadence, geometry update cadence, dropped/busy updates, mesh age, power and thermal state.
- Capture rest, active deformation, recovery, and idle cases separately.

### Stage 1 — Vulkan graphics shell
- Implement Android Surface + Vulkan swapchain lifecycle and a minimal render-only sphere.
- Validate presentation, resize, pause/resume, surface destruction/recreation, alpha behavior if required, and device-loss handling.
- No matter solver port in this stage.

### Stage 2 — GPU-resident geometry proof
- Create persistent GPU vertex/state buffers and static index buffers.
- Add a compute shader that updates a known test surface and writes directly into a render-consumed buffer on the same VkDevice.
- Add precise compute-write to vertex-input/shader-read dependency.
- Demonstrate no full per-frame CPU vertex readback or re-upload.
- Compare output against CPU reference positions and normals.

### Stage 3 — matter solver port
- Port solver stages incrementally: rest field, edge forces, shape memory, volume/gradient, contacts, integration, constraints.
- Preserve deterministic CPU reference tests for representative cases.
- Validate each stage and numerical stability; avoid a monolithic shader rewrite.
- Keep state persistent between frames.

### Stage 4 — production ORB integration
- Integrate behind BRAT graphics contracts without exposing Vulkan types to Logic Layer or public Surface Data.
- Keep Graphics Lab diagnostics and backend selection.
- Compare CPU/Filament, CPU/Vulkan-render, and GPU-compute/Vulkan-render full pipelines.
- Promote only after POCO validation and regression checks.

### Stage 5 — visual quality stack
- Add optical layers only after the base compute-to-render pipeline is stable.
- Profile each layer separately: main body, inner structures, outer optical skin, reflections, glow/volume, and post-processing.
- Drive quality tiers from measured GPU time, memory, thermals, and sustained frame pacing.

## 5. Acceptance metrics

Do not accept a backend based on a compute microbenchmark alone.

Required: end-to-end frame time and pacing; GPU frame/stage timing; CPU submission and synchronization wait; compute duration and geometry age; upload/readback bytes per frame (target steady-state full-mesh CPU upload/readback: zero); dropped updates and presentation misses; memory footprint and allocation rate; sustained power/thermal behavior; numerical/visual parity against CPU reference; touch-to-visible-response latency.

No FPS target is declared until the baseline and sustained device profile are captured.

## 6. Voice audit — separate repair track

MainActivity still uses platform SpeechRecognizer and TextToSpeech; it is not yet a unified BRAT voice runtime.

The current manifest declares RECORD_AUDIO and package visibility for selected apps, but omits the service visibility queries documented for android.speech.RecognitionService and android.intent.action.TTS_SERVICE. This is a concrete compatibility defect candidate on modern Android and must be fixed and device-tested.

Additional weaknesses:
- SpeechRecognizer.onError discards the numeric error code and always shows one generic message.
- TextToSpeech.onInit handles missing/unsupported Russian only after successful initialization, but does not report initialization failure.
- speak() can be called before TTS initialization finishes and ignores the return status.
- There is no UtteranceProgressListener to distinguish synthesis failure from audio-output failure.
- Recognition busy, network, language, and permission errors are not distinguished.
- SpeechRecognizer is destroyed in onDestroy, which is correct; all SpeechRecognizer operations must remain on the main thread.

Voice repair should add the two service queries, expose initialization/recognition/synthesis/playback states, map recognition errors, queue speech until TTS initialization completes, verify language support, add utterance progress callbacks, and test microphone capture and TTS output independently on POCO, including Bluetooth routing and system TTS engine/language availability.

Do not treat the manifest query omission as the proven sole cause until device testing confirms it.

## 7. External references

- Android GPU Inspector frame profiling: https://developer.android.com/agi/frame-trace/frame-profiler
- Android GPU Inspector quickstart: https://developer.android.com/agi/start
- Android Performance Analyzer announcement: https://developer.android.com/blog/posts/introducing-android-performance-analyzer-the-next-evolution-for-android
- Filament VertexBuffer API: https://github.com/google/filament/blob/main/android/filament-android/src/main/java/com/google/android/filament/VertexBuffer.java
- Vulkan synchronization and memory dependencies: https://github.khronos.org/Vulkan-Site/tutorial/latest/Synchronization/Anatomy_of_a_Dependency/02_execution_vs_memory.html
- Android SpeechRecognizer API: https://developer.android.com/reference/android/speech/SpeechRecognizer
- Android TextToSpeech API: https://developer.android.com/reference/android/speech/tts/TextToSpeech

## 8. Safeguards

- No changes to the primary production branch as part of this audit.
- No replacement of the accepted organic matter model for convenience.
- No claim that Filament and the benchmark Vulkan device share GPU memory.
- No full-resolution GPU-to-CPU readback in the target steady-state path.
- No assumption that fewer draw calls, lower vertex count, or more complex shaders are automatically faster.
- No final optical stack before profiling the base pipeline.
- Voice and graphics remain independently testable.
