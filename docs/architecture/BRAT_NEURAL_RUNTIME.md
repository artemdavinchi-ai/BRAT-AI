# BRAT Neural Runtime
## Architecture charter — v0.1

Status: active implementation. Initial workload: integrated CPU-first Qwen3-TTS runtime.
Target branch: feature/brat-resource-orchestrator.
Initial workload: Qwen3-TTS 0.6B CustomVoice.
Primary target: Android ARM64, with portable contracts for desktop and other mobile platforms.

## 1. Mission

BRAT Neural Runtime is the device-local compute layer for BRAT. It executes model workloads across available hardware and runtime backends, measures the real cost of each execution path, and selects a safe, evidence-based plan.

It is not a Qwen-specific wrapper and not a promise that every device can use every accelerator. Compatibility is capability-driven; performance choices are measurement-driven.

## 2. Non-negotiable principles

1. Workload code does not directly choose CPU/GPU/NPU APIs.
2. Backends are replaceable implementations behind stable contracts.
3. Capability detection describes what is available; it does not claim that an accelerator is fast.
4. The planner uses measured latency, memory, precision, transfer and thermal constraints—not vendor names or theoretical TOPS alone.
5. Every optimized path has a correctness reference and a fallback.
6. No silent precision changes. Numerical mode is explicit and observable.
7. Streaming production, buffering and playback are independent stages with explicit backpressure policy.
8. Instrumentation is part of the runtime contract, not temporary log spam.
9. Qwen is the first workload, not the owner of the architecture.
10. Unsupported backends are absent capabilities, not fatal errors.

## 3. Layer model

### A. Workload API
A workload declares:
- model and artifact requirements;
- input/output tensor contracts;
- graph or stage boundaries;
- quality/precision constraints;
- streaming capability and latency objectives;
- memory budget and cancellation behavior.

Initial adapter: Qwen3-TTS, with separate Talker, Code Predictor, codec decoder and audio output stages where the upstream implementation permits those boundaries.

### B. Runtime Coordinator
Owns model sessions, lifecycle, cancellation, concurrency limits, memory reservations and execution-plan selection. It does not contain model math or platform-specific kernels.

### C. Capability & Device Profile
Reports:
- ABI and OS/API level;
- CPU architecture and runtime ISA features;
- core topology and usable worker limits;
- RAM / memory pressure;
- GPU APIs and device/driver identity;
- NPU/DSP interfaces only when actually exposed and usable;
- thermal/power state where observable;
- backend and model-format compatibility.

Capabilities must distinguish detected, usable, tested and benchmarked. A detected Vulkan device is not proof that a useful Vulkan inference backend exists.

### D. Backend Contract
A backend advertises supported operations, tensor types/layouts, quantization formats, memory domains, synchronization model, streaming support and limitations. The current Qwen3-TTS implementation uses GGML CPU as its integrated execution backend. This is a workload decision for the current milestone, not a claim that GGML must own every future BRAT workload. Alternative runtimes must be tested against the same workload and model semantics before they can replace or supplement this path. Later candidates are separate adapters, not conditional branches spread through workload code.

Potential backends are evaluated independently:
- GGML CPU (including runtime-dispatched KleidiAI kernels);
- LiteRT / LiteRT-LM;
- ONNX Runtime / XNNPACK;
- Android NNAPI or vendor NPU interfaces where supported;
- platform-native backends on desktop or iOS in future.

No backend is added merely to make the architecture diagram look impressive.

### E. Execution Planner
Selects an execution plan at graph/stage granularity using:
- operator and tensor compatibility;
- precision and numerical tolerance;
- model and activation memory;
- measured latency and throughput;
- CPU↔GPU/NPU transfer and synchronization cost;
- launch overhead and graph shape;
- thermal stability and power policy;
- startup/warm-up cost.

The planner must support deterministic policies for debugging and benchmark comparison. Automatic selection can only use a plan with a known-good correctness result and valid benchmark evidence for the current device profile.

### F. Memory & Data Plane
Owns model artifact loading, tensor lifetime, allocation strategy, buffer reuse, memory-domain transitions and bounded streaming queues. Zero-copy is a capability to prove, not an assumption.

### G. Telemetry & Benchmarking
Every run can report:
- selected plan and rejected alternatives with reasons;
- model/artifact/runtime/backend versions;
- device profile and thermal snapshot;
- stage latency, first-token/first-chunk latency, total latency and RTF;
- peak resident/working memory where measurable;
- CPU/GPU/NPU utilization where available;
- transfers, synchronization, queue starvation and backpressure;
- output correctness/quality checks.

Benchmark suites include cold start, warm run, repeated run, sustained run and thermal-soak run. Compare medians and distributions, not a single lucky execution.

## 4. Voice System boundary

BRAT Voice System remains a product-level subsystem:
- accepts final text and selected voice profile;
- requests speech synthesis from Neural Runtime;
- receives PCM chunks;
- owns voice-profile semantics and audio-session lifecycle;
- submits PCM to Android AudioTrack.

Neural Runtime owns inference and chunk production. AudioTrack and Android routing remain outside Neural Runtime. The existing Accumulator / Safety Sensor / Consumer design remains an audio transport concern, not a neural execution concern.

The producer must not synchronously wait for audible playback. Any bounded queue must expose backpressure explicitly and measure it.

## 5. Portability strategy

Use a small platform-neutral core for workload, plan, tensor metadata, capability and telemetry contracts. Put JNI, Android lifecycle, AudioTrack, Vulkan Android integration and vendor APIs in platform adapters.

Do not force a single native binary or backend across all operating systems. Share contracts and workload definitions; allow platform-specific implementations where they produce measurable value.

## 6. Initial implementation sequence

### Current Android milestone: CPU-only integrated runtime

The current Android build is CPU-only. GGML CPU runtime-scored variants are packaged
inside the same APK and loaded from the app's native library directory. The Talker,
CodePredictor and Stateful Codec use the same integrated runtime; there are no
Vulkan targets, Vulkan experiment APKs, or parallel backend builds in this milestone.

DAC compute precision is fixed to F32. SDOT remains an operation-specific CPU
optimization where the selected GGML kernel and model tensor types actually use it;
it is not a global DAC precision or quantization mode. Runtime capability markers
must distinguish hardware support from an observed kernel hit.

The current streaming milestone uses a bounded stateful Codec worker and overlaps
steady-state Codec decode with Talker/CodePredictor work where dependencies allow.
AudioTrack and Android routing remain outside Neural Runtime.

### Phase 0 — Backend viability gate (must pass before architecture adoption)
- Treat the current Qwen+GGML path as a candidate, not as the trusted foundation.
- Verify model loading, output correctness and numerical stability independently of performance.
- Establish whether the observed latency and streaming failures originate in Qwen orchestration, GGML kernels, JNI/PCM transfer, or audio consumption.
- Record exact source revisions, model hashes, build flags and runtime settings.
- Inventory actual GGML/KleidiAI kernel dispatch; an enabled CMake option is not evidence that optimized kernels execute.
- Run the same workload and quality checks through at least one genuinely independent execution path where model compatibility permits. Do not compare different model variants or different synthesis settings as if they were backend-only changes.
- Define repeatable benchmark corpus and output validation.
- Establish POCO X7 Pro cold/warm latency, RTF, TTFA/first chunk, memory, thermal behavior and audio starvation.
- Decision gate: keep GGML, replace it, or retain it only as a compatibility fallback based on correctness and repeated measurements.

### Phase 1 — Minimal runtime contracts
After Phase 0 selects a viable execution path, introduce only the contracts required to host it:
- DeviceProfile / Capability;
- ModelDescriptor / WorkloadDescriptor;
- BackendDescriptor;
- ExecutionPlan;
- RuntimeSession;
- StageMetrics / RunReport.

The selected backend is not predetermined. The first migration must preserve verified numerical behavior and audio output.

### Phase 2 — Qwen workload adapter
Move Qwen-specific orchestration behind a workload adapter. Preserve the existing model files and inference path initially. Add stage-level timing and explicit model/runtime version reporting.

### Phase 3 — Evidence-based backend experiments
After the integrated CPU runtime is stable, compare alternative CPU execution strategies such as LiteRT/LiteRT-LM and XNNPACK under identical model semantics. Port optimizations only when numerical quality, memory footprint and sustained device performance are demonstrated. Vulkan is not part of the current Android configuration or build.

### Phase 4 — Planner
Add deterministic plan selection first, then optional automatic selection from validated device benchmarks. Keep a manual override for diagnostics and regression testing.

### Phase 5 — Additional workloads and platforms
Only after the Qwen path is stable: expand to other BRAT inference workloads and desktop/mobile platform adapters.

## 7. Acceptance gates

A change is not accepted because it compiles or produces one faster run.

Each backend or optimization must pass:
1. Build and ABI compatibility.
2. Model-load and full inference correctness.
3. Output quality / numerical comparison against reference.
4. Repeated latency benchmark with distributions.
5. Memory and sustained thermal tests.
6. Cancellation, concurrency and failure fallback tests.
7. Streaming behavior: first output latency, queue starvation, backpressure and complete playback.
8. No regression in the existing stable Voice System path unless explicitly approved.

## 8. Explicit non-goals for the first milestone

- Rewriting all inference engines.
- Implementing every backend at once.
- Building a universal graph compiler.
- Replacing the current Qwen implementation before a verified alternative exists.
- Changing Android audio routing or MainActivity integration.
- Claiming NPU/GPU acceleration without a working backend and measurements.

## 9. First concrete milestone

Deliver one integrated CPU-first Qwen runtime: activate the selected GGML CPU variants, preserve Stateful Codec, connect bounded stage scheduling, and integrate the verified CodePredictor/Talker optimizations. Use one consolidated APK and one Event Journal scenario to attribute performance and streaming behavior. Alternative runtime comparisons and quantization experiments follow only after this path is correct and measured.
