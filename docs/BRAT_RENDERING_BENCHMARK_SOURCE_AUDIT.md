# BRAT Rendering Benchmark — Source Integration Audit

**Branch:** `spike/brat-rendering-benchmark`  
**Audited source baseline:** `4472c6fe1a3d4421d9cb8d4dbb1ac4af9caa12da`  
**Audit commit:** specification branch only; no application source changed.

## 1. Executive finding

BRAT already has a useful separation between graphics orchestration and renderer implementation. We should build the benchmark around those existing boundaries rather than invent a parallel scene/runtime architecture.

The current Graphics Lab host is `FilamentOrbPreviewActivity`. The current renderer contract is `GraphicsRenderer`; its concrete implementation is `FilamentGraphicsRenderer`. Geometry is prepared independently by `GraphicsRuntime` and `OrganicOrbGeometryRuntime`, then handed to the renderer through `GraphicsFramePacket`.

The most important measurement gap is confirmed in source: `RendererFrameResult.cpuSubmissionNanos` measures CPU wall time around Filament frame submission and synchronization work in the host call. It is not a GPU execution timestamp. The benchmark must preserve this distinction.

## 2. Verified source map

| Responsibility | Existing source | Benchmark use |
|---|---|---|
| Graphics Lab host / lifecycle / Choreographer loop | `app/src/main/java/com/bratai/assistant/FilamentOrbPreviewActivity.kt` | Host for benchmark mode or sibling benchmark Activity |
| Renderer-neutral interface | `graphics/core/GraphicsRenderer.kt` | Existing backend seam; extend only if necessary |
| Current Filament renderer | `graphics/render/filament/FilamentGraphicsRenderer.kt` | Baseline backend |
| Android Surface wrapper | `graphics/render/filament/AndroidFilamentSurface.kt` | Platform surface adapter |
| Filament scene and mesh binding | `graphics/render/filament/FilamentOrbSceneBinding.kt` | Upload and scene synchronization measurement |
| Frame orchestration | `graphics/core/GraphicsRuntime.kt` | Existing scene/frame preparation |
| Geometry worker and cadence | `graphics/core/OrganicOrbGeometryRuntime.kt` | Geometry age, worker busy, queue/skip measurements |
| Mesh storage and normal reconstruction | `graphics/core/OrganicOrbMesh.kt` | CPU geometry and normal benchmark |
| Matter state and solver | `graphics/matter/MatterModel.kt`, `graphics/matter/SurfaceFieldMatterSolver.kt` | Matter workload adapter after benchmark core |
| Existing tests | `app/src/test/java/com/bratai/assistant/graphics/` | Regression and deterministic workload fixtures |
| App dependencies/build | `app/build.gradle.kts`, `build.gradle.kts`, `settings.gradle.kts` | Native/Java dependency feasibility |

The recursive repository tree at the audited commit contains no C/C++ source files, no `CMakeLists.txt`, and no `externalNativeBuild` configuration. The app currently includes only the Filament Android and Filamat Android 1.75.1 dependencies plus JUnit in `app/build.gradle.kts`. Therefore libGPUCounters would introduce the project's first native CMake integration; this is a real integration cost, not a drop-in Kotlin dependency.

## 3. Current execution path (verified)

1. `FilamentOrbPreviewActivity.doFrame()` receives a Choreographer callback.
2. It calls `GraphicsRuntime.submitOrganicOrbFrame()`.
3. `OrganicOrbGeometryRuntime.submitFrame()` queues contact samples, enforces its update cadence, and skips scheduling when its single worker is already busy.
4. The worker generates a rest mesh, advances `PrimaryShapeDynamics`, and publishes the completed mesh atomically.
5. The host consumes the latest completed mesh and constructs a `GraphicsFramePacket`.
6. `FilamentGraphicsRenderer.render()` begins the Filament frame, synchronizes the scene binding, calls Filament render, and ends the frame.
7. `FilamentOrbSceneBinding` uploads changed geometry to the existing Filament vertex buffer.

### Geometry workload details

- `GraphicsRuntime.initializeOrganicOrb()` defaults to 128 latitude segments and 192 longitude segments.
- `OrganicOrbGeometryRuntime` defaults to a 1/24-second update interval and a single-thread executor named `BRAT-Organic-Geometry`.
- At most one geometry job runs at a time. If the worker is busy, the new geometry job is not queued; the latest completed mesh remains visible.
- `generateRestMesh()` calls the mesh generator with `calculateNormals = false`, then calls `withRecomputedNormals()`.
- This makes geometry age and skipped/busy updates first-class benchmark metrics, not optional diagnostics.

## 4. Current Filament upload and timing boundaries

### Upload path

In `FilamentOrbSceneBinding.uploadGeometry()`:

1. `mesh.copyInterleavedVertices()` creates a defensive FloatArray copy.
2. A reusable direct ByteBuffer is allocated on first use and then cleared/reused.
3. Every float is copied into that ByteBuffer.
4. `VertexBuffer.setBufferAt(engine, 0, bytes)` submits the new vertex data.
5. The new surface snapshot is published.

This is a concrete benchmark target. Measure the FloatArray copy, ByteBuffer population, API call duration, bytes submitted, and any observable completion/wait separately. Do not call the API call duration “GPU upload completion time”.

The current vertex buffer declares POSITION and UV0 attributes. The custom material is unlit and reads UV/time/contact parameters. The current binding does not declare a normal vertex attribute for this material path. A future benchmark must not assume that the current Filament material is already a physically lit/reflection-heavy material benchmark.

### Renderer timing

In `FilamentGraphicsRenderer.render()`, `System.nanoTime()` is captured before camera application and `beginFrame()`. The returned `cpuSubmissionNanos` includes the CPU-side camera update when needed, Filament beginFrame, `orbSceneBinding.synchronize()`, `filamentRenderer.render()`, and endFrame. It is a useful CPU-side frame-submission envelope, but not a GPU execution time.

The first benchmark pass should split this envelope into named CPU phases without inserting a blocking GPU wait into the normal frame loop. GPU execution timing must be provided separately by a verified backend timer or external profiler.

### Capability reporting caveat

`FilamentGraphicsRenderer.initialize()` currently reports conservative/hardcoded capability values (including max texture size 2048 and max frames in flight 1). Do not use these as measured device limits in the benchmark. The benchmark needs a separate actual device/backend capability probe and must label declared, queried, and inferred values distinctly.

## 5. Graphics Lab entry point

`FilamentOrbPreviewActivity` is declared in `AndroidManifest.xml` as a non-exported Activity labelled “BRAT Graphics Lab”. It owns a SurfaceView, Choreographer loop, GraphicsRuntime, and Filament renderer. It is an evaluation host, not a production home-screen renderer.

Recommended initial integration: preserve this activity unchanged and add a separate benchmark host/activity or a clearly isolated benchmark mode. Avoid coupling the benchmark controller to the existing touch/geometry behavior until the core CPU-only runner is validated.

## 6. Native integration assessment

Current project configuration:
- Android Gradle Plugin: 9.5.0.
- compileSdk 36, minSdk 26, targetSdk 36.
- Java source/target compatibility: 17.
- One Android app module (`:app`).
- No existing NDK/CMake integration in the audited tree.
- Filament Android/Filamat Android 1.75.1 are current renderer dependencies.

Implications:
- A Kotlin/JVM-only benchmark core can be added without introducing NDK.
- AGI remains an external tool and requires no app dependency.
- libGPUCounters requires a deliberate NDK/CMake + ABI integration and device/driver access probe. Do not add it until Phase 0 confirms the POCO's driver supports sampling.
- A Vulkan backend is a separate native/API implementation decision; it must not be added merely to obtain timing numbers for the existing Filament renderer.

## 7. Recommended first implementation slice

The first code slice should be small and low-risk:

1. Add a benchmark result/config model and monotonic CPU phase timer in an isolated package.
2. Add a deterministic CPU-only runner with warm-up, measured interval, repetitions, and JSON export.
3. Add a separate benchmark host that can execute a no-render CPU baseline without touching ORB production state.
4. Add frame pacing and thermal context collection using Android public APIs, with unavailable values represented explicitly.
5. Only then add the Filament baseline scenario and named phase timers around the current renderer/upload path.

Do not yet add Vulkan, GLES compute, libGPUCounters, a new rendering engine, or a production ORB adapter.

## 8. Open questions for Phase 0

- Which Activity/navigation path currently opens Graphics Lab on the device, and should the benchmark be a sibling Activity or a tab/mode?
- Does the POCO X7 Pro retail driver expose usable Arm performance counters to an app linked with libGPUCounters 2.x?
- Which GPU timestamp/query extensions are exposed by the native GLES context and by the candidate Vulkan device?
- Can the current Filament API provide a trustworthy GPU pass duration for this baseline, or will AGI/external traces be the first GPU-side diagnostic?
- What is the exact current APK/build variant used for device validation and how will benchmark result files be exported from the device?

These questions must be answered with source/device evidence. Do not fill them with assumptions.
