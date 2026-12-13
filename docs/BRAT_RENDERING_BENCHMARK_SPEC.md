# BRAT Rendering Benchmark — Technical Specification

**Status:** Architecture specification; implementation not started  
**Target device:** POCO X7 Pro / Mali-G720 MC7 (initial validation target)  
**Repository branch:** `spike/brat-rendering-benchmark`  
**Baseline source commit:** `4472c6fe1a3d4421d9cb8d4dbb1ac4af9caa12da`  
**Scope:** Isolated Graphics Lab engineering tool. No production ORB or BRAT Runtime changes are authorized by this document.

## 1. Purpose

Build a repeatable, renderer-independent benchmark that measures the actual cost and quality of BRAT graphics workloads on target Android devices. It replaces guesswork and isolated timing counters with controlled experiments.

The benchmark must answer:

1. Where is time spent: CPU preparation, simulation, resource upload, GPU execution, synchronization, or presentation?
2. Which workload scales poorly as geometry, shader complexity, or render resolution increases?
3. Which backend gives the best end-to-end result at equivalent visual and geometric quality?
4. Are improvements repeatable, or are they caused by thermal state, background load, stale frames, or measurement overhead?

This is not a new renderer, not a replacement for Graphics Runtime, and not a redesign of the matter model.

## 2. Design principles

- **Isolated first:** benchmark code and dependencies live behind a separate experimental entry point/module. Do not modify the production ORB pipeline to make the benchmark work.
- **Backend-neutral:** scenarios and result format must not depend on Filament, GLES, or Vulkan.
- **Equivalent workloads:** backends receive the same input data, geometry, material intent, camera, resolution, and run duration.
- **Measure, do not infer:** CPU submission time is not GPU execution time; upload time is not render time; a capability probe is not proof that a path is active.
- **No quality shortcuts:** do not lower mesh resolution, remove simulation substeps, or simplify materials in a comparison unless that change is itself the explicit test variable.
- **Low observer effect:** instrumentation must be optional, and overhead must be measured.
- **Reproducible:** every result records device, OS/build, driver/API, renderer, configuration, workload, thermal context where available, and benchmark version.
- **No automatic production adoption:** a winning experiment remains experimental until separately reviewed and approved.

## 3. Borrowed foundations and their boundaries

### 3.1 Khronos Vulkan-Samples — benchmark scenario patterns

Reuse ideas, not the complete application framework:

- isolated performance samples with one controlled variable;
- interactive toggles for comparing resource/data strategies;
- explicit buffer/descriptor lifetime management;
- synchronization/barrier experiments;
- real-time profiling overlays;
- repeatable workload configuration.

Do not import the whole Vulkan-Samples framework into the Android app. It is a C++/Vulkan sample suite, not a drop-in Android benchmark library. Any code reuse requires a separate license and dependency review.

Reference: https://github.com/KhronosGroup/Vulkan-Samples

### 3.2 Android GPU Inspector (AGI) — external frame investigation

AGI is an external engineering tool, not an in-app runtime dependency. Use it to inspect selected representative frames, draw/dispatch activity, resources, and pipeline behavior where supported.

Important caveat: AGI's OpenGL ES frame profiling path uses ANGLE translation. Treat such traces as diagnostic captures, not automatically identical timings for the device's normal native GLES/Filament execution. Cross-check conclusions with uninstrumented runs and device-native measurements.

Reference: https://developer.android.com/agi

### 3.3 ARM libGPUCounters (formerly HWCPipe) — optional Mali counters

Evaluate the current 2.x libGPUCounters API, not old HWCPipe examples. It is a native CMake-integrated library intended to sample public performance counters on supported Arm Mali/Immortalis GPUs and requires the Arm commercial driver.

Do not assume counters are accessible on every retail device/firmware. First perform a capability and permission probe on the POCO X7 Pro. If unavailable, the benchmark remains functional with counters marked unsupported. Counter names and availability must be discovered from the runtime specification rather than hardcoded as universal.

Reference: https://github.com/ARM-software/libGPUCounters

## 4. Proposed module boundaries

Initial package proposal (names are provisional until checked against the current source tree):

```
graphics/benchmark/
  api/
    BenchmarkBackend
    BenchmarkScenario
    BenchmarkConfig
    BenchmarkResult
    BenchmarkMetric
  controller/
    BenchmarkController
    BenchmarkRunner
    WarmupPolicy
    RunCoordinator
  scenarios/
    GeometryWorkload
    MaterialWorkload
    UploadWorkload
    ComputeWorkload
    FullFrameWorkload
  backends/
    filament/
    gles/
    vulkan/
  metrics/
    CpuTimer
    FramePacingCollector
    GpuTimingProvider
    MemoryTransferCollector
    ThermalContextProvider
    ArmCounterProvider (optional)
  report/
    ResultStore
    ResultSerializer
    ComparisonEngine
```

This is a logical decomposition, not an instruction to create all classes immediately. Keep native code and dependencies out of the first skeleton until the device/API feasibility probes pass.

### 4.1 Backend contract

Each backend must expose:

- capability discovery (API version, extensions/features, formats, limits);
- deterministic initialization and teardown;
- workload preparation;
- execution of a named scenario;
- synchronization policy explicitly declared by the backend;
- timing/counter availability metadata;
- output validation hooks where practical.

A backend must never silently report a CPU submission duration as GPU execution duration. Unsupported metrics are represented as unavailable with a reason.

### 4.2 Scenario contract

A scenario declares:

- stable scenario ID and version;
- input asset/data seed;
- geometry dimensions and topology;
- material/shader configuration;
- render resolution and target format;
- camera and interaction sequence;
- warm-up duration and measured duration;
- repetitions and acceptance tolerances;
- the one variable being tested.

The same scenario definition must be executable by multiple backends where their capabilities overlap.

## 5. Benchmark suites

### Suite A — geometry and CPU preparation

Measure separately:

- rest geometry generation;
- topology and adjacency preparation;
- matter solver;
- surface reconstruction/application;
- normal/tangent generation;
- CPU allocations and garbage collection pressure;
- CPU-to-renderer upload preparation.

Use fixed meshes at multiple declared sizes. Include the current ORB mesh configuration as a named real workload, but verify its actual runtime dimensions from source before recording the baseline.

### Suite B — upload and resource management

Measure:

- bytes uploaded per update;
- CPU time spent preparing upload buffers;
- API submission time;
- synchronization/wait time;
- buffer reuse versus allocation;
- single/double/triple buffering strategies;
- full vertex update versus partial update where the backend supports both.

Do not equate upload API call duration with completed transfer duration.

### Suite C — GPU compute

Use controlled kernels independent of the ORB solver initially:

- vector transform/update;
- neighborhood gather;
- triangle/face normal accumulation or an equivalent race-free strategy;
- reduction workload;
- bandwidth-oriented read/write workload.

Vary element count and workgroup size while holding other parameters constant. Validate output against a CPU reference within explicit tolerances.

### Suite D — rendering and materials

Use a controlled scene with fixed camera and geometry. Measure separately where available:

- vertex workload;
- fragment workload and overdraw;
- transparent layers;
- reflections/refraction approximations;
- normal mapping and procedural material work;
- volumetric/glow passes;
- render resolution and render-target format.

The purpose is to identify cost curves, not to prematurely reproduce the final ORB look.

### Suite E — full pipeline

Only after A–D are reliable, run the same interactive organic workload through complete backends:

- matter state update;
- geometry generation/reconstruction;
- upload or GPU-resident handoff;
- material/render passes;
- presentation.

Track geometry age and skipped updates in addition to displayed FPS. A smooth camera over stale geometry must not be reported as a successful geometry benchmark.

## 6. Metrics and definitions

Every metric includes a source, unit, scope, validity flag, and collection overhead where measurable.

| Metric | Definition | Source |
|---|---|---|
| CPU phase time | Wall-clock duration of a named CPU phase | monotonic CPU clock |
| CPU frame time | CPU work attributable to a frame, split by phase | CPU instrumentation |
| GPU execution time | GPU elapsed time for a known pass/command range | supported GPU timestamp/query or external profiler |
| Submission time | CPU duration of API command recording/submission | CPU instrumentation |
| Wait/sync time | CPU time blocked waiting for GPU/resource completion | explicit wait/fence instrumentation |
| Upload bytes | Bytes supplied to renderer/GPU per update | upload provider |
| Upload call time | CPU duration of upload API call | CPU instrumentation |
| End-to-end frame interval | Time between presented frames, where observable | frame pacing/presentation source |
| Geometry age | Age of latest completed geometry when displayed | benchmark pipeline timestamps |
| Dropped/skipped updates | Requested updates not completed or superseded | workload controller |
| Memory | Allocated/retained/native/GPU memory where exposed | platform/backend tools |
| Thermal context | Device thermal status and battery/power context where exposed | Android APIs / external tools |
| GPU counters | Device-specific hardware counters | libGPUCounters, if available |

### Timing rules

1. Use a monotonic clock for CPU timings.
2. GPU time is valid only when obtained from a GPU timing mechanism or explicitly identified external profiler. Never infer it from CPU call duration.
3. Keep CPU and GPU timelines distinct; account for asynchronous execution and overlap.
4. Record synchronization explicitly. A forced wait can make a measurement easier to interpret but changes the workload; use separate asynchronous and synchronized modes.
5. Record whether a measurement is instrumented, traced, or uninstrumented.
6. Report median, p90, p95, p99, minimum, maximum, and sample count. Mean may be included but must not be the only summary.
7. Keep warm-up samples separate from measured samples.
8. Mark runs invalid or thermally constrained when device thermal state changes materially during the run.

## 7. Standard run protocol

Initial default protocol (tunable and recorded per run):

1. Record device/build/driver/API and benchmark configuration.
2. Check thermal status and battery/power context.
3. Initialize backend and allocate persistent resources.
4. Run warm-up for at least 5 seconds or until shader/pipeline compilation and resource initialization settle.
5. Execute a 20-second measured interval.
6. Repeat at least 3 times; alternate backend order where comparing two backends to reduce order/thermal bias.
7. Run an uninstrumented frame-pacing pass in addition to detailed instrumented passes.
8. Save raw samples, aggregate statistics, capability report, and any profiler capture reference.
9. Reject comparisons where scenario inputs or quality settings differ.

These are starting defaults, not immutable guarantees. Device thermal behavior may require longer cooldown or shorter runs.

## 8. Backend strategy

### Baseline: existing Filament/OpenGL path

Keep the existing renderer as the reference path. Capture its current behavior without altering production ORB implementation. Distinguish CPU upload/submission from actual GPU work.

### Experimental GLES path

Use only after checking required GLES version/extensions and resource-sharing constraints on the device. It can provide a low-friction compute experiment, but it must not be assumed to share buffers with Filament.

### Experimental Vulkan path

Use as a separate backend with its own device, queue, buffers, synchronization, and presentation/render path. Initially keep it isolated from Filament. Do not assume arbitrary Vulkan buffers can be consumed by Filament.

### Interop decision gate

Before attempting shared GPU-resident geometry between a compute backend and Filament, prove a minimal end-to-end resource-sharing path on the actual device and driver. If no supported path exists, compare independent complete backends rather than introducing an unverified interop bridge.

## 9. Result format

Store a versioned JSON result record containing:

- benchmark schema/version;
- run ID and timestamp;
- device model, SoC/GPU, Android build, driver and API versions;
- backend and backend version;
- scenario ID/version and full configuration;
- warm-up/repetition/sample counts;
- raw timing samples or a durable sample artifact reference;
- aggregate statistics;
- capability and unsupported-metric report;
- thermal/power context;
- validation results and visual/geometry quality checks;
- profiler capture references and notes.

Never store only a single FPS number.

## 10. Correctness and quality validation

Performance comparisons are valid only when the output is equivalent enough for the tested question.

For geometry/compute:
- finite positions and velocities;
- stable topology;
- no unexpected inverted elements or self-intersections where applicable;
- volume error and shape recovery metrics;
- deterministic input sequence;
- CPU-reference comparison within declared tolerances.

For rendering:
- same scene, camera, resolution, output format, and visual settings;
- image comparison metrics and reference captures;
- no missing passes or silently disabled material features.

A faster result that changes the tested quality is a different configuration, not a direct win.

## 11. Implementation phases and gates

### Phase 0 — source and device feasibility audit

- Verify current repository source paths and existing Graphics Lab entry point.
- Verify Android NDK/CMake configuration and supported ABIs.
- Probe POCO GLES/Vulkan capabilities from the running app.
- Probe libGPUCounters availability on the actual firmware/driver.
- Verify which GPU timing mechanisms are available for each backend.
- Record Filament version and current upload API path.

**Exit:** a capability matrix with confirmed, unsupported, and unverified items.

### Phase 1 — benchmark core skeleton

- Add isolated controller, scenario/config/result contracts, CPU timer, and JSON export.
- Add a minimal CPU-only deterministic benchmark and frame pacing collection.
- Do not add a new renderer or native library yet.

**Exit:** repeatable runs and stable result files.

### Phase 2 — Filament baseline

- Add controlled geometry and material scenes.
- Measure CPU preparation, upload API duration, frame pacing, geometry age, and skipped updates.
- Capture representative frames externally with AGI where useful.

**Exit:** baseline dataset with clear distinction between measured and unavailable GPU timings.

### Phase 3 — GPU measurement and compute prototypes

- Add only the timing/counter providers proven available on the target device.
- Add isolated GLES/Vulkan compute microbenchmarks.
- Validate outputs against CPU references.

**Exit:** reliable compute cost curves and capability report.

### Phase 4 — comparative renderer experiments

- Compare separate backends on equivalent scenes.
- Test resource and synchronization strategies.
- Evaluate full pipeline cost, not isolated kernel speed alone.

**Exit:** evidence-based backend recommendation.

### Phase 5 — ORB-specific workload

- Integrate benchmark adapters for the existing matter and surface workload without changing production behavior.
- Compare CPU and GPU implementations on the same recorded contact sequences and quality checks.

**Exit:** a documented recommendation for the next ORB graphics architecture step.

## 12. Explicit non-goals

- Replacing BRAT Graphics Runtime.
- Rewriting the matter solver as part of benchmark scaffolding.
- Changing ORB geometry, material, or interaction behavior.
- Automatically importing the full Vulkan-Samples framework.
- Assuming AGI, GPU timestamps, or Arm hardware counters are available on every device.
- Assuming Filament can consume arbitrary external GLES/Vulkan compute buffers.
- Using lower mesh density, fewer simulation steps, or reduced material quality to claim a performance improvement.
- Modifying the production branch without a separate explicit decision.

## 13. Immediate next engineering tasks

1. Inspect the complete current repository tree and locate Graphics Lab entry points, renderer classes, mesh upload path, and NDK/CMake setup.
2. Produce a source-to-benchmark integration map with exact file paths.
3. Check current Android build and device API/driver capabilities.
4. Implement Phase 0 only after the source map is reviewed; no production branch changes.

## 14. External references

- Khronos Vulkan-Samples: https://github.com/KhronosGroup/Vulkan-Samples
- Vulkan performance samples: https://github.com/KhronosGroup/Vulkan-Samples/tree/main/samples/performance
- Android GPU Inspector: https://developer.android.com/agi
- Android GPU Inspector Frame Profiler: https://developer.android.com/agi/frame-trace/frame-profiler
- ARM libGPUCounters (HWCPipe successor): https://github.com/ARM-software/libGPUCounters
