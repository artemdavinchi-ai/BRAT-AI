# BRAT Voice — assistant operating memo

**Purpose:** durable working contract for any assistant or contributor continuing BRAT Voice optimization. This file exists to prevent loss of the project's objective, category boundaries, experimental discipline and known decisions.

**Current checkpoint:** `checkpoint/voice-f32-baseline-2026-12-23`  
**Canonical live state:** [`state.md`](../../state.md)  
**Optimization catalogue:** [Voice optimization inventory](../audits/2026-12-22-voice-optimization-inventory.md)  
**Golden DAC F32 baseline:** [baseline passport](../baselines/2026-12-23-legacy-dac-f32-golden-baseline.md)

## 1. The actual objective

The current performance objective is to **accelerate PCM production by reducing the cost of the mathematical computations that generate PCM**.

PCM queue starvation and AudioTrack underruns are symptoms that can occur when PCM is not produced quickly enough. They are not, by themselves, proof that AudioTrack, buffers, handoff or playback is the primary bottleneck.

**Do not redirect the main optimization effort to AUDIO or PIPE merely because underruns are present.** Playback continuity is a separately measurable concern. It must not replace the compute objective without evidence or an explicit change of task by the user.

## 2. Category boundaries — keep them distinct

The inventory is a catalogue of 55 mechanisms/variants, not a mandatory linear execution order.

| Category | Scope | Current rule |
|---|---|---|
| MATH-01–11 | Mathematical kernels and compute: NEON, SDOT/KleidiAI, SnakeBeta, DAC, GEMM, matrix operations | **Primary next-work category** |
| CPU-01–07 | Thread count, affinity, worker pools and partitioning | Separate category; consider only when relevant to the selected candidate |
| PIPE-01–10 | Synthesis parallelism, Talker/Codec overlap, queues and PCM handoff | Do not select based on underruns alone |
| MODEL-01–08 | Model, precision, quantization and alternative runtimes | Separate model/runtime experiments |
| GPU-01–03 | GPU/backend paths | No assumed advantage |
| AUDIO-01–10 | PCM transfer, AudioTrack, buffers, polling, startup and playback continuity | Separate playback workstream |
| DIAG | Profiling and diagnostics | Measurement support, not the optimization objective |
| IDEA | Discussed/planned candidates | Not evidence of implementation or performance |

Never collapse these categories into a generic “audio optimization” task. A symptom, diagnostic mechanism, mathematical kernel and playback mechanism are not interchangeable.

## 3. Mandatory preflight before proposing work

Before proposing a next step or touching code:

1. Read the current `state.md` on the active checkpoint/work branch.
2. Read this memo.
3. Read the relevant part of the optimization inventory, including the candidate's ID and status.
4. Check the current source implementation and branch/commit provenance. Do not infer implementation state from an inventory label alone.
5. Check the latest checkpoint and test evidence.
6. State the exact candidate ID and category, what it changes, why it addresses the current objective, and which measurements should move.
7. If evidence is insufficient to choose a candidate, say what exact code or measurement must be checked first. Do not invent a confident next step.

## 4. Rules for selecting and testing a candidate

- The next practical candidate must be selected from **MATH**, after checking current source and implementation status. MATH-10 (GEMM/Mul-Mat), MATH-02/03 (SDOT/KleidiAI), MATH-04 (NEON SnakeBeta) and MATH-11 (new NEON F32 4×4 microkernel proposal) are possible candidates, not pre-approved choices.
- Do not select a candidate solely because its name sounds promising. Establish that the relevant workload reaches it and that its code path is active.
- One technology/change per experiment. Do not mix MATH, CPU, PIPE, MODEL or AUDIO changes in one run unless a controlled combined experiment is explicitly planned.
- Use repeated, matched tests against the known-good baseline. Keep device, model, app version, source context, input text, seed, diagnostics mode and other relevant settings controlled.
- Preserve the DAC F32 baseline unchanged. Do not alter DAC math to rescue the rejected F16/tunnel experiment.
- Four CPU threads remain the default. Eight threads are not a universal sweep; compare thread counts only when the chosen implementation is meaningfully CPU/math-bound and thread count is a relevant variable.
- Separate a kernel-level improvement from end-to-end improvement. A dispatch marker proves execution, not acceleration.
- Never claim causality from comparisons across materially different commits. If commits differ, label the result as a configuration-level observation and list the confounders.
- Distinguish implemented, compiled, CI-passed, installed, device-tested and performance-proven. These are different evidence levels.

## 5. Required measurements

For compute-focused MATH work, prioritize:
- Per-kernel and per-stage profiler time.
- Native and app-level RTF (lower is better).
- Synthesis duration and first-chunk/TTFA latency.
- Repeated-run mean, median, spread and outliers.
- PCM output correctness/quality and runtime stability.

Record PCM starvation, queue wait and AudioTrack underruns separately as playback/continuity metrics. They matter, but do not use them as a substitute for compute timing or as automatic evidence that AUDIO is the root bottleneck.

## 6. Protected reference configuration

The active known-good mathematical reference is **legacy DAC F32**:
- Source commit: `83933af97dfc08cbf531f17e2226d507cbb2df2f`.
- CI #429 / run ID `51177239524`.
- Mean app RTF: **2.699** over 10 syntheses.
- Mean total DAC Conv2D profiler time: **about 5,283 ms** per synthesis.
- Device: POCO X7 Pro / rodin, MT6899, Android 17/API 37.
- Qwen3-TTS 0.6B, 4 CPU threads, fixed text, seed 42.
- APK SHA-256: `4df7434a81638ca62f362d67708269632eba52dade65338c87d2e72fa35988ac`.
- Golden baseline branch: `baseline/dac-f32-known-good-2026-12-23`.

The DAC F16/tunnel experiment at `a3556d5ef58c4d16784ab067fec7a86496a3f3d8` was slower in the recorded comparison and was not promoted. SnakeBeta F16 was also slower than SnakeBeta F32 within that experimental build. Keep SnakeBeta F32 as the reference setting. The comparison spans commits 69 commits apart, so it is not a clean causal estimate of the tunnel alone. Do not reopen DAC F16/C as the next task without an explicit new reason and isolated test plan.

## 7. Documentation and continuity contract

- `state.md` is the canonical current state and next-action source. Keep it accurate; remove superseded next-step instructions rather than leaving contradictory directions.
- This memo is the durable operating contract for the assistant/contributors.
- The optimization inventory is the catalogue and status ledger; do not turn it into an assumed execution order.
- Checkpoint docs preserve dated evidence and decisions. Never overwrite historical results to make them appear current.
- Every meaningful experiment must record candidate ID/category, hypothesis, exact change, source commit, APK/CI identity, device, model, text/seed, thread count, diagnostics mode, repeated-run metrics, quality/stability, limitations and decision.
- After meaningful work and at sensible intervals, update the checkpoint and `state.md`; link relevant evidence instead of relying on chat memory.
- When a new result supersedes an old direction, explicitly mark the old direction as superseded in the state document and relevant inventory entry.
- If repository documents disagree, stop and resolve the contradiction against the latest verified evidence. Do not silently choose whichever instruction is more convenient.

## 8. Short version — do not lose the plot

**We are trying to make PCM generation faster by making the math cheaper.** Underruns are a symptom to track separately, not permission to switch the main objective to playback. Read state + inventory + source, choose one justified MATH candidate, preserve DAC F32, run a controlled A/B, measure compute and playback separately, and document the evidence.
