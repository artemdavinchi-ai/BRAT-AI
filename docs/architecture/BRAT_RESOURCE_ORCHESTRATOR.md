# BRAT Resource Orchestrator

Status: design baseline; implementation must follow measured device behavior.
Branch: `feature/brat-resource-orchestrator`
Baseline commit: `1c6040d7f112f41016d7f50b25aa85eeb5bd54e6`

## Product and engineering priority

BRAT is **Local-first, Cloud-optional**. Its core functions must remain useful without network access. Remote execution may extend capability later, but must not be required to compensate for inefficient local architecture.

The primary development device is the current POCO X7 Pro. It is a measurement platform, not permission to consume all resources it happens to expose. The architecture must degrade gracefully on weaker Android devices.

A subsystem is not accepted merely because it works in isolation. Acceptance is based on end-to-end quality, latency, stability, and resource cost while the relevant subsystems run together.

## Non-negotiable engineering principles

1. Correctness and user-visible quality are mandatory.
2. Performance and resource efficiency are designed in, then verified on-device.
3. No unbounded queues, unbounded intermediate buffers, or accidental parallel model executions.
4. Work is admitted according to priority, estimated cost, current headroom, and cancellation state.
5. The system must be able to shed or defer secondary work before degrading critical interaction.
6. Measurements must distinguish app/process memory from system-wide available memory.
7. No hard-coded device assumptions until measurements justify thresholds.
8. No cloud dependency for core local operation.
9. Do not optimize a metric in isolation if doing so damages perceived quality or end-to-end behavior.

## Current codebase audit (baseline)

### Existing components and their actual responsibilities

- `VoiceController`: serializes voice requests on a single-thread executor, replaces/cancels the active request, resolves profile/model, prepares the selected runtime, synthesizes a complete `VoiceAudio`, then starts playback. It is voice orchestration, not a system-wide resource manager.
- `VoiceSynthesisRuntime`: currently exposes whole-response synthesis as `VoiceAudio`; there is no incremental PCM sink in this contract.
- `VoiceAudioPlayback`: currently accepts a complete `VoiceAudio`; no bounded streaming queue contract exists here.
- `Qwen3TtsRuntime`: local Qwen runtime; currently buffers the complete generated `FloatArray`. The diagnostic path has token/time bounds, but production synthesis uses its existing default path.
- `VoiceModelRegistry`: metadata and installed-model resolution.
- `VoiceModelResourceManager`: downloads, verifies, extracts and installs model packages. It is not a CPU/RAM/task resource coordinator and must not be repurposed as one.
- `MainActivity`: wires the current production voice path and diagnostic panel. The current Qwen smoke-test path is not the production voice path.

### Immediate technical observations

- The current voice path can retain a full response as a `FloatArray` before playback. Long responses therefore create material memory pressure.
- Voice synthesis and playback are currently sequential at the controller contract level; streaming requires an explicit contract and runtime support, not just changing the queue.
- Existing cancellation exists at the voice request/runtime boundary, but timeout behavior in the native diagnostic path needs a separate verification. Recent device logs showed synthesis durations exceeding configured diagnostic deadlines without a timeout event. Do not treat the timeout guard as proven until native cancellation callback behavior is verified.
- Qwen measurements showed approximately 2.0 GB process PSS after model load on the test device and a large additional allocation during the first long synthesis. These are observations from specific test runs, not universal constants or safe budgets.
- The model installer and registry solve model lifecycle/catalogue problems, not runtime compute admission.

## Target responsibility

Introduce a small, platform-independent resource coordination layer that can answer:

- What resources are currently available to this process/device?
- What work is already active, and what resource reservations does it hold?
- Is a new task admissible now, should it wait, be downgraded, or be rejected?
- Which active task may be cancelled or deprioritized when headroom becomes constrained?
- What telemetry explains the decision?

The orchestrator must coordinate BRAT-owned work. It cannot promise control over Android's global scheduler, CPU frequencies, GPU allocation, or memory reclamation.

## Initial architecture (deliberately minimal)

### 1. Resource snapshot provider

Platform adapter supplies timestamped observations, where available:

- app/process PSS and Java/native heap;
- system available memory and total memory;
- Android thermal status;
- battery/power state when useful;
- CPU load only if a reliable, low-overhead source is available.

Every metric carries availability/validity metadata. Missing data is not silently treated as zero.

### 2. Resource policy (pure Kotlin)

Consumes a snapshot plus active reservations and produces a state/decision:

- `NORMAL`
- `CONSTRAINED`
- `CRITICAL`

Thresholds are configuration, initially conservative and provisional. They must be calibrated using device traces and stress tests. The pure policy layer must have deterministic JVM tests and no Android dependencies.

### 3. Admission control and bounded task reservations

A task request declares:

- task category and priority;
- estimated resource class / memory reservation;
- whether it is interruptible;
- deadline or latency class, if applicable;
- cancellation callback / token.

Admission result is explicit: `ADMITTED`, `DEFERRED`, or `REJECTED`, with a reason. Reservations are released deterministically on completion, failure, or cancellation. No unbounded waiting queue.

Initial priorities should distinguish user-interaction-critical work (command response/audio), foreground interaction, background maintenance, and optional visual effects. Exact ordering and preemption rules require tests; never preempt active audio playback in a way that causes a broken user experience.

### 4. Telemetry and decision trace

Record low-overhead events for snapshot, reservation, admission decision, pressure transition, cancellation/deferment, and release. Avoid high-frequency polling and large log payloads. Diagnostics must make it possible to explain why work was delayed or shed.

## Explicit non-goals for the first implementation

- No cloud scheduler or remote execution.
- No automatic model switching or model downloading.
- No global CPU/GPU frequency control.
- No invasive changes to Android system behavior.
- No premature adaptive algorithm or machine learning.
- No rewrite of `VoiceController`, `VoiceModelResourceManager`, or Qwen runtime.
- No production switch from Piper/Sherpa to Qwen.
- No streaming implementation until the native Qwen API and playback contract are audited.

## Delivery sequence

### Phase 0 — baseline and evidence
- Preserve the exact feature-branch baseline.
- Map current runtime ownership, threading, memory lifetimes, cancellation, and playback.
- Capture device traces for idle, model-loaded, short synthesis, long synthesis, playback, and combined foreground load.
- Verify the native timeout/cancellation callback separately.

### Phase 1 — minimal resource model
- Add immutable resource snapshot and task/reservation data types.
- Add a pure Kotlin policy evaluator with injectable thresholds.
- Add deterministic tests for state transitions, missing metrics, reservations, and admission outcomes.
- Do not connect policy to production voice behavior yet.

### Phase 2 — Android telemetry adapter
- Collect supported metrics at task boundaries and on meaningful system callbacks; avoid tight polling.
- Validate measurement overhead and compare logged memory values with Android tooling.
- Add a diagnostic-only view of resource state and decisions.

### Phase 3 — controlled integration
- Integrate one non-production task path first.
- Add bounded admission and deterministic reservation release.
- Test cancellation, concurrent requests, pressure transitions, and process lifecycle.
- Only then consider voice-path integration behind an isolated feature flag.

### Phase 4 — speech pipeline
- Audit Qwen native streaming capabilities and cancellation semantics.
- Design incremental PCM output and bounded buffering.
- Measure time-to-first-audio, real-time factor, inter-chunk gaps, peak memory, cancellation latency, and intelligibility.
- Compare full-response and streaming modes on identical phrases and device conditions.

### Phase 5 — system-level acceptance
- Test voice + core + UI/ORB under realistic concurrent load.
- Test thermal and low-memory conditions.
- Confirm that secondary work degrades before interactive voice quality.
- Run longer soak tests and verify no unbounded growth.

## Required measurements

For voice:
- command-to-synthesis-start latency;
- synthesis-start-to-first-audio latency;
- time-to-first-audio from user command;
- total audio duration and synthesis duration;
- real-time factor;
- inter-chunk gap / underrun count (once streaming exists);
- cancellation request-to-stop latency;
- peak and steady-state process PSS/native heap;
- failure, timeout, and retry rates.

For system behavior:
- process PSS and Java/native heap;
- system available memory;
- thermal state;
- active task count and reservations;
- queue depth and oldest wait time;
- dropped/deferred work count;
- telemetry overhead;
- behavior during concurrent core, voice, and graphics workloads.

## Acceptance rule

No subsystem is declared ready based only on compilation, unit tests, or an isolated successful demo. It must pass:
1. correctness tests;
2. measured resource and latency targets agreed before the test;
3. realistic end-to-end device tests;
4. stability/soak tests;
5. regression checks showing that quality has not been traded away silently.

Targets are to be established from measured baselines and product expectations, not invented in this document.

## Branch safety

All work starts from the verified Qwen prototype baseline above and stays on `feature/brat-resource-orchestrator`. Do not modify `main`, `spike/musia`, or the existing Qwen prototype branch. No PR or merge is part of this phase.

## Implementation status (2026-12-19)

### Phase 1 — minimal resource model

Implemented on `feature/brat-resource-orchestrator`:

- Immutable snapshot, task request, reservation, pressure, priority and admission result types.
- Pure Kotlin policy with injected thresholds and no Android dependencies.
- Deterministic JVM tests for pressure classification, missing metrics, thermal constraints, headroom, optional-work deferral, concurrency limits and duplicate reservations.
- Overflow-safe reservation arithmetic: impossible projected memory totals defer instead of wrapping to a negative number.

### Phase 2 — initial Android telemetry adapter

Added `BratAndroidResourceMonitor` as an on-demand snapshot provider:

- process PSS, Java heap, native heap;
- system available/total memory;
- Android thermal status where the API supports it;
- unknown thermal status on older Android versions or when the service is unavailable.

The adapter does not poll, schedule, allocate reservations, or make policy decisions. Sampling is intended for task boundaries. Its overhead and reported values still require on-device validation.

A dedicated `BRAT Resource Orchestrator CI` workflow now runs for pushes to this feature branch and can be dispatched manually. It executes JVM unit tests and compiles the debug app. A queued/in-progress CI run is not evidence of a passing build; acceptance remains pending until the run completes successfully.


### Phase 3 — reservation lifecycle hardening (implementation candidate)

The resource coordinator now provides an idempotent Closeable reservation lease:

- Synchronous callers can use lease.use { ... }, which releases the exact reservation in a finally path, including exceptions.
- Asynchronous callers can retain the lease and close it from their completion, failure, or cancellation callback.
- A late close from an old lease cannot release a newer reservation that reused the same task ID.
- The legacy explicit reserve / release(taskId) API remains available for compatibility.

Admission also rejects snapshots older than the configured freshness window (2 seconds by default, provisional) and snapshots timestamped in the future. Unknown/stale measurements fail closed as DEFERRED; they are not treated as healthy device state.

This is lifecycle infrastructure only. It does not yet connect reservations to VoiceController, execute/preempt tasks, or change the production voice route. Critical-pressure admission remains fail-closed until an emergency budget and preemption behavior can be justified by device measurements.
