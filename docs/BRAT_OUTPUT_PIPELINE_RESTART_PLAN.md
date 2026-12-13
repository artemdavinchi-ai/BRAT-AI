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

## 4. Unified implementation cycle

The first architecture cycle is accepted as one result, even though its implementation remains split into reviewable modules and commits.

### Cycle A — Vulkan backend + GPU geometry + GPU matter

#### A1. Vulkan graphics shell
- Create a persistent Vulkan graphics backend on one VkDevice, not a second isolated compute-only device.
- Own Android Surface/ANativeWindow, surface/swapchain lifecycle, graphics+compute queue selection, image views, render pass/pipeline, command resources, synchronization, and recovery.
- First prove a minimal render-only surface path on the POCO: create, present, resize, pause/resume, destroy/recreate.
- Keep Vulkan types and handles inside the backend adapter; preserve the backend-neutral GraphicsRenderer and RendererSurfaceHandle contracts.

#### A2. GPU-resident geometry proof
- Create persistent GPU vertex/state buffers and immutable index/topology buffers.
- Add a compute pass that updates a known test surface and writes to a buffer consumed directly by the graphics pipeline on the same VkDevice.
- Add a precise compute-write to vertex-input dependency; do not use a device-wide idle or per-dispatch CPU fence wait in the steady-state frame loop.
- Demonstrate that steady-state frames require neither full vertex readback nor full CPU vertex re-upload.
- Compare a bounded diagnostic sample against the CPU reference and verify positions, normals, bounds, and finite values.
- Preserve the backend-neutral Surface Data Contract; GPU handles never leak into Logic Layer or public surface data.

#### A3. GPU matter engine
- Port the existing matter model incrementally: rest state, edge coupling, shape memory, volume/gradient, contacts, integration, and recovery.
- Keep persistent positions, velocities, forces, topology, and mutable fields on GPU.
- Preserve the current CPU solver as a golden reference until representative cases pass numerical and behavioral comparisons.
- Validate volume behavior, contact response, recovery, bounded motion, numerical stability, and sustained frame pacing.
- Do not replace the accepted physical model with a simpler solver merely to make the port easier.

**Cycle A acceptance:** the Vulkan graphics shell and compute-to-render geometry proof build successfully; the matter stages are integrated and pass automated parity/stability tests. This is a build-and-engine validation milestone, not yet proof of sustained phone performance.

## 5. Device integration and optimization cycle

### Cycle B — BRAT Runtime integration + rendering optimization
- Integrate the completed Vulkan backend behind existing BRAT GraphicsRenderer and lifecycle contracts.
- Preserve GraphicsRuntime, GraphicsDataHub, Logic/Visual separation, input/contact events, and Graphics Lab.
- Keep Filament available as a comparison/reference backend; do not assume direct Filament/Vulkan buffer interop.
- Compare complete paths, not isolated compute microbenchmarks.
- Profile CPU submission, GPU stages, synchronization waits, presentation cadence, geometry age, allocations, memory, power, and thermals on POCO X7 Pro.
- Optimize resource layout, dispatch sizes, frames in flight, synchronization scope, and workload distribution only from measured traces.
- Retain a low-rate/small CPU interaction proxy if hit-testing requires it; do not read back the full render mesh every frame.

**Cycle B acceptance:** the integrated engine runs on the phone through rest, deformation, and recovery, with measured end-to-end frame pacing, no unbounded resource growth, correct surface recreation, and validated thermal behavior.

## 6. Separate global ORB development roadmap

The following work is deliberately outside the current engine-construction cycle and must not block it:
- further development of organic geometry and the primary mesh;
- new matter behavior and higher-level physical phenomena beyond porting the accepted reference model;
- inner structures, membranes, outer optical skin, reflections, volumetric glow, and atmospheric depth;
- richer autonomous organic behavior and visual reactions;
- Graphics Lab authoring improvements and the future user-facing Orb Studio.

These belong to the global ORB construction roadmap, at the same conceptual level as the original primary mesh and first matter mathematics. They resume after the graphics engine and rendering pipeline are stable.

## 7. Acceptance metrics

Do not accept a backend based on a compute microbenchmark alone.

Required: end-to-end frame time and pacing; GPU frame/stage timing; CPU submission and synchronization wait; compute duration and geometry age; upload/readback bytes per frame (target steady-state full-mesh CPU upload/readback: zero); dropped updates and presentation misses; memory footprint and allocation rate; sustained power/thermal behavior; numerical/visual parity against CPU reference; touch-to-visible-response latency.

No FPS target is declared until the baseline and sustained device profile are captured.

## 8. External references

- Android GPU Inspector frame profiling: https://developer.android.com/agi/frame-trace/frame-profiler
- Android GPU Inspector quickstart: https://developer.android.com/agi/start
- Android Performance Analyzer announcement: https://developer.android.com/blog/posts/introducing-android-performance-analyzer-the-next-evolution-for-android
- Filament VertexBuffer API: https://github.com/google/filament/blob/main/android/filament-android/src/main/java/com/google/android/filament/VertexBuffer.java
- Vulkan synchronization and memory dependencies: https://github.khronos.org/Vulkan-Site/tutorial/latest/Synchronization/Anatomy_of_a_Dependency/02_execution_vs_memory.html

## 9. Safeguards

- No changes to the primary production branch as part of this audit or spike.
- No replacement of the accepted organic matter model for convenience.
- No claim that Filament and the benchmark Vulkan device share GPU memory.
- No full-resolution GPU-to-CPU readback in the target steady-state path.
- No assumption that fewer draw calls, lower vertex count, or more complex shaders are automatically faster.
- No final optical stack before the base compute-to-render pipeline is stable.
- Voice and graphics are separate concerns; voice work is not part of this graphics restart.
