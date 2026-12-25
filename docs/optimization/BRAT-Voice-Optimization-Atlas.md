# BRAT Voice — Optimization Atlas & Execution Passport

**Date:** 2026-12-26  
**Status:** authoritative working map; supersedes the preliminary classification where it conflicts with this document.  
**Control configuration:** A — original DAC F32 weights + F32 calculations.  
**Documentation branch:** `docs/voice-optimization-atlas-2026-12-26`  
**Code is not changed by this documentation branch.** It is based on the corrected checkpoint lineage for documentation only; do not build runtime binaries from this branch.

## 0. Ground rules

1. Keep A-F32 (strict all-F32 DAC) distinct from H-6d (the historical best-performing stack). Do not use the labels interchangeably.
2. The immediate SnakeBeta experiment uses H-6d, not A-F32: preserve the F16F32 native dot path, NEON SnakeBeta baseline, 4 shared threads, CPU backend and all other recorded settings; change only the SnakeBeta ON/OFF selector.
3. One technology per experiment build. A combination is a later, separate experiment.
4. Default CPU count: 4 threads. Change only when the tested hypothesis requires it.
5. Every result needs exact source SHA, CI run/artifact, APK identity, device, model, text/seed, thread count, diagnostics mode, repeated runs, mean/median/spread, TTFA, native/app RTF, relevant stage/kernel timings, audio quality and stability.
6. Distinguish not tested, test failed to execute, tested/no gain, tested/regression, noisy/inconclusive, parked, and removed. A failed setup is not a negative performance result.
7. PCM starvation and AudioTrack underruns are continuity symptoms. They do not automatically move the primary objective away from mathematical PCM production.
8. Do not build runtime binaries from the documentation branch.

## 1. Historical best stack H-6d and separate A-F32 control

### H-6d — selected base for the SnakeBeta ON/OFF experiment

- Session: 6d9ef5ac-feea-4459-8c8e-ba9bf23bd19d, started 2026-12-20T17:31:24Z.
- Runtime markers prove the run used arm_dotprod=1 capability, BRAT_ARM_F16F32_HIT (ggml_vec_dot_f16_f32), BRAT_SNAKE_NEON_HIT (F32_polynomial_sin2), CPU backend and 4 requested GGML threads with no Talker/Codec split.
- Best-supported source: d5822c2cdd9e1267f3c24feff758f1aa654f528c on feature/brat-resource-orchestrator.
- CI: Voice System CI #283, run 50656592613, successful. APK artifact 17377958167, SHA-256 74a814866a7bba3331f84568dcd24e3f48cf7680d04eed674630573f6367ba33, created two minutes before the session began. Strong source/build association; not cryptographic proof because the JSONL does not embed the APK SHA.
- Actual end-to-end result: 3.76 s audio, native duration 9,327 ms, native RTF 2.481 and app RTF 2.532. The 1.96–1.98 figure describes chunk cadence relative to 640 ms audio chunks, not total-session RTF.
- d5822c2 retains F16F32 and custom F32 NEON SnakeBeta. It removes the custom runtime K-quant SDOT wrapper; arm_dotprod=1 is a capability marker, not proof of a separate Q8 SDOT experiment.
- This is the chosen baseline for isolating SnakeBeta. Do not rebuild it as pure F32 or remove F16F32.

### A-F32 — separate strict arithmetic control

- Definition: DAC weights, activations, intermediates, outputs and calculations all F32.
- A-F32 was not used by session 6d9 and is not the immediate baseline for the SnakeBeta test.
- Keep it available as a separate future control if a question specifically requires strict all-F32 DAC arithmetic.

### Earlier precision branches — keep separate

**B — F16 DAC weights / F32 activations:** source 83933af97dfc08cbf531f17e2226d507cbb2df2f, CI #429 / run 51177239524; 4T mean app RTF 2.699 (10 syntheses), 8T 3.111 (10). Runtime logs lacked all expected 30 weight markers. Do not promote.

**C — F16 activation/intermediate tunnel:** source a3556d5ef58c4d16784ab067fec7a86496a3f3d8, CI #463 / run 51211801883. SnakeBeta F32 mean RTF 3.072; SnakeBeta F16 3.380. F16 SnakeBeta was ~10% worse within C. This does not answer the isolated SnakeBeta question on H-6d. Full F16 tunnel remains parked/rejected.

## 2. MATH — compute kernels and numeric operations

The following are separate experiment units. Similar names do not imply shared implementation or shared evidence.

| ID | Technology / target | Process / scope | Current evidence and status | Decision / next action |
|---|---|---|---|---|
| MATH-01 | ARM NEON FP16×F32 vector dot | GGML vector-dot dispatch, not a DAC-only kernel | Tested on POCO with APK 1142. 4T means: FULL OFF 2.228 / ON 2.218; SUMMARY OFF 2.131 / ON 2.327. 8T means: FULL OFF 2.7586 / ON 2.8268; SUMMARY OFF 2.704 / ON 2.731. Actual custom and stock path markers both recorded. No consistent end-to-end gain; journal-mode direction varied. | **Rejected for active config.** Keep stock GGML. ARM 16/32 switch removed from app. Do not repeat without a materially different kernel hypothesis. |
| MATH-02 | KleidiAI / ARM DotProd / SDOT general dispatch | Quantized GGML dot-product backend | Routing/feature checks existed historically; no isolated repeatable end-to-end benefit established. | Historical/infrastructure status only. Do not confuse this with the untested Q8 SDOT kernel experiment below. |
| MATH-03 | Q8_0 SDOT dot kernel | Q8_0 block dot-product arithmetic using ARM SDOT | **Not tested as an isolated Q8_0 SDOT experiment.** | New isolated test candidate. Verify exact Q8_0 block/layout handling and actual dispatch markers before measuring. |
| MATH-04 | SnakeBeta NEON polynomial ON/OFF | DAC F32 SnakeBeta math on historical best stack H-6d | Session 6d9 proves F16F32 and NEON SnakeBeta were both active; selected source base d5822c2; end-to-end app RTF 2.532. | **ACTIVE — 2026-12-26.** Runtime switch added on branch experiment/snakebeta-runtime-switch-2026-12-26. Preserve F16F32, 4 threads and CPU path; compare NEON polynomial ON against scalar sinf OFF only. |
| MATH-05 | DAC Q8_0 ConvTranspose | Four transposed-convolution blocks | Earlier attempt recorded ~234.9 ms vs ~231–232 ms in CodecStreamPerf, but this was not accepted as a clean, fully controlled test on A. Treat as historical signal, not final verdict. | **Re-test required** on A with exact tensor conversion, padding, dispatch and timings verified. |
| MATH-06 | DAC Q8_0 ordinary Conv2D | 26 regular DAC convolutions | Prior full conversion test did not execute: loader expected 26 weights but loaded 0. This is a setup/loader failure, not evidence Q8 is slow. | **Not tested.** Fix loader and prove 26/26 runtime Q8 weights before performance test. |
| MATH-07 | Q8_0 pointwise matrices | DAC pointwise/matrix operations | Experimental implementation existed; independent runtime coverage and benefit were not established. | **Not tested.** Identify exact pointwise ops and verify dispatch separately. |
| MATH-08 | DAC F32/F32 arithmetic | Baseline/control, not an optimization | This is configuration A. | Preserve unchanged as control. |
| MATH-09 | Talker packed Gate-Up / SwiGLU or other Talker math | Talker projections / Talker graph | User decision: Talker has not been modified in the current optimization sequence. Old inventory's implementation notes are not a reason to include it in the active plan. | **Untouched / out of current scope.** No Talker changes until DAC track is understood. |
| MATH-10 | GEMM F32 | General matrix-multiplication kernels / GEMM path | Not isolated and benchmarked in F32 on A. Prior GEMM/MatMul discussions were entangled with precision and dispatch issues. | **Not tested.** Define exact GEMM operation, shape, kernel, baseline and independent test. |
| MATH-11 | MatMul F32 | GGML `mul_mat` operator and selected backend kernel | Not cleanly isolated in F32 on A. Must not be merged conceptually with GEMM before exact implementation is identified. | **Not tested.** Audit GGML dispatch and run independent F32 MatMul test. |
| MATH-12 | MatMul F16 | Attempted F16 MatMul route | Prior attempt encountered GGML conversion/fallback behavior: F16 values were converted/widened to F32 for the relevant math path, adding conversion overhead and defeating the intended F16 route. Exact operator/path evidence must be preserved from source/logs before any future revisit. | **Attempted; invalid as a clean native-F16 speed test. Parked.** Do not rerun without a verified F16-native dispatch path and conversion accounting. |
| MATH-13 | GEMM + MatMul combined | Combined matrix-operation schedule | No paired test. | Only after MATH-10 and MATH-11 have independent results. Measure interaction; never infer combined gain by adding separate gains. |
| MATH-14 | NEON F32 4×4 multi-output GEMM microkernel | Proposed custom F32 kernel | Proposal only; no verified implementation/performance result. | Park as IDEA until profiling shows relevant GEMM time and source audit confirms feasibility. |

### MATH execution order

1. **ACTIVE:** establish a fresh clean-A RTF control with SnakeBeta explicitly F32, 4 threads and 10 repeat syntheses; archive source/build identity and raw logs.
2. Only if a concrete unresolved question remains, separately reconsider a clean SBON/SBOFF test; do not conflate it with this control measurement.
3. Audit exact DAC operation graph and timing: 26 Conv2D, 4 ConvTranspose, SnakeBeta, pointwise/matrix ops.
4. Test Q8_0 SDOT independently.
5. Test Q8 ConvTranspose independently.
6. Fix Q8 Conv2D loader, prove 26/26 runtime coverage, then test.
7. Test Q8 pointwise matrices separately.
8. Test F32 GEMM independently; test F32 MatMul independently.
9. Only then test GEMM+MatMul combination.
10. Talker remains untouched during this track.

Do not force this order if source-level profiling shows another operation is the dominant cost; record the reason for reprioritization.

## 3. SnakeBeta — isolated H-6d ON/OFF experiment

**Current status (2026-12-26): ACTIVE.** The selected control is H-6d from d5822c2, not strict A-F32. Preserve F16F32, CPU backend, 4 shared threads and the same streaming pipeline. Change only SnakeBeta. Detailed run sheet: docs/optimization/experiments/SB-ON-OFF-H6d-2026-12-26.md.

**Question:** what is the isolated effect of the F32 NEON polynomial SnakeBeta path versus the scalar sinf reference on H-6d?

**Historical proof:** session 6d9 logged BRAT_ARM_F16F32_HIT and BRAT_SNAKE_NEON_HIT, plus 4 threads and CPU backend. Its actual app RTF was 2.532; the 1.96–1.98 figure was chunk cadence, not end-to-end RTF. Source d5822c2 has the closest build association: CI #283 succeeded and its APK artifact was created two minutes before the session.

**Arms:**
- SBON: snakeNeonEnabled=true, F32 NEON polynomial.
- SBOFF: snakeNeonEnabled=false, scalar sinf reference.
- Both arms retain the same batched fused graph shape and all other H-6d settings.

**Implementation:** branch experiment/snakebeta-runtime-switch-2026-12-26. Runtime selector and Kotlin/JNI forwarding are added. JVM tests and native build are running in Voice CI #464; device functional checks and performance series are pending.

**Run requirements after CI:**
- Verify APK identity and requested/actual path markers for each mode.
- Check non-empty finite PCM, expected sample rate/chunks, no crashes/fallback and acceptable audio quality.
- Fixed 4 threads, same model, speaker, text, seed, sampling, logging and pipeline.
- Cooler and stable thermals; record temperature/clock state.
- Alternate/randomize blocks; minimum 10 valid syntheses per arm, target 15–20 if variance remains high.
- Capture native/app RTF, total time, output duration, first chunk, DAC/Codec timing, SnakeBeta time/call count, quality, stability and thermal state.
- Reject missing/wrong markers, crashes, invalid PCM, mismatched conditions or thermal instability. Report every run, mean, median and spread; do not cherry-pick.

No performance conclusion exists yet.

## 4. CPU — scheduling and affinity

| ID | Technology | Status | Decision |
|---|---|---|---|
| CPU-01 | Thread-count tuning | 4T is current standard; 8T was slower in matched tests. | Keep 4T. Revisit only when the tested kernel makes thread count a meaningful variable. |
| CPU-02 | Global CPU affinity | Historical experiments/implementation, not a clean retained result. | Re-test from A only if needed; avoid global pinning as default. |
| CPU-03 | Per-pool / cluster affinity | User recalls a possible cluster-pinning effect, but prior work was not cleanly recorded. | **Re-run and document from A.** |
| CPU-04 | TALKER/CODEC pool roles | Existing execution architecture, not itself proof of speedup. | Audit as runtime structure; don't claim optimization. |
| CPU-05 | Separate Codec/Talker backend contexts | Historical architecture work; independent benefit unclear. | Revalidate only if it becomes a specific hypothesis. |
| CPU-06 | Dedicated Codec worker | Historical implementations varied; no clean current result. | Re-audit source before testing. |
| CPU-07 | Worker-count partitioning | Prior proposed partitions not proven optimal. | **Re-run if profiling supports it**, with 4 total threads held constant for partition tests. |

CPU is a separate workstream from MATH. Do not blend affinity/thread changes into SB, Q8, GEMM or MatMul tests.

## 5. PIPE — pipeline, chunk ordering and first-output sensor

| ID | Technology | Status | Decision |
|---|---|---|---|
| PIPE-01 | Bounded async Codec worker | Historical implementation; current exact effect needs source audit. | Audit; later controlled test if still active. |
| PIPE-02 | Codec/Talker overlap | Previously explored; no clean retained result. | Revisit after MATH baseline and CPU policy. |
| PIPE-03 | Separate GGML backend contexts | Architectural mechanism; effect not isolated. | Keep separate from performance claims. |
| PIPE-04 | Bounded worker queues | Implemented in some lines; queue capacities/behavior need current-source audit. | Verify current source before test. |
| PIPE-05 | Stateful Codec ownership | Architecture/safety property, not proven speedup. | Preserve correctness; don't call it optimization without measurements. |
| PIPE-06 | First T=1 synchronous flush | Historical first-output mechanism. | Revalidate only in PIPE workstream. |
| PIPE-07 | Incremental PCM handoff | Existing streaming mechanism. | Not current focus. |
| PIPE-08 | Dedicated PCM producer | Previously implemented; separate from math. | Audit later. |
| PIPE-09 | PCM accumulator | Existing transport structure; not a compute speedup. | Audit later. |
| PIPE-10 | Streaming AudioTrack | Existing streaming output. | Leave untouched for now. |
| PIPE-11 | Audio-chunk queue reordering | User recalls a prior experiment changing chunk order; exact result/provenance unclear. | **Historical / result lost or unverified.** Recover logs/source before repeating. |
| PIPE-12 | First-output / PCM safety sensor | User recalls a sensor for permitting initial playback; earlier work may have been mixed with queue changes. | **Historical / bundled.** Reconstruct and test separately if still relevant. |

## 6. MODEL — model and precision

| ID | Technology | Status | Decision |
|---|---|---|---|
| MODEL-01 | Qwen3-TTS 0.6B CustomVoice Q4_K_M | Active target model. | Keep fixed for optimization comparisons. |
| MODEL-02 | Qwen3-TTS Q8 variants | Not a proven performance candidate. | Park; only test with an explicit quality/performance hypothesis. |
| MODEL-03 | DAC F16/BF16 weights/operations | B and C were slower/invalid for promotion; BF16 is separate and untested. | Keep A F32/F32. No further F16 tunnel work now. |
| MODEL-04 | Q8_0 repack/quantization | Partial infrastructure; tied to Q8 MATH tests. | Track under each specific Q8 operation, not as a blanket win. |
| MODEL-05 | Pure C Engine | User decision: remove from project optimization catalogue. | **Removed / not planned.** |
| MODEL-06 | Piper | User decision: remove from project optimization catalogue. | **Removed / not planned.** |
| MODEL-07 | Sherpa-ONNX | Not part of the target Qwen path. | Exclude from active optimization plan unless a future explicit integration requirement appears. |
| MODEL-08 | Supertonic | User decision: remove from project optimization catalogue. | **Removed / not planned.** |

## 7. GPU / hardware backend adaptation

| ID | Technology | Status | Decision |
|---|---|---|---|
| GPU-01 | Android Vulkan backend on Mali-G720 | Earlier implementation showed severe regression: chunk interval roughly 4,085–4,604 ms on Talker batch=1; later recalled full RTF degradation to ~23. | This is evidence against the old implementation, not a fair verdict on Vulkan as a whole. Re-test from clean A with a correct backend integration. |
| GPU-02 | CPU vs Vulkan | Previous comparison was contaminated by implementation/integration problems and possible fallback/dispatch issues. | **Separate future workstream.** Start from clean A, verify actual GPU node placement and CPU fallback; record per-op timings and full RTF. |
| GPU-03 | GGML Android CPU variants / runtime dispatch | Infrastructure, not a GPU result. | Audit separately; don't conflate CPU variant loading with Vulkan. |

**Vulkan test gate:** establish clean A source and APK; verify Mali-G720 device/backend initialization; log each relevant graph node's assigned backend; prove DAC/Talker nodes really execute on Vulkan rather than silently falling back; measure warmup and steady-state separately; capture full RTF, first chunk, per-node times, thermal state, stability and output quality. Do not change AudioTrack or math during this test.

## 8. AUDIO — transport and playback

The audio path is explicitly deferred. Keep AudioTrack start threshold at **400 ms** and do not tune it during the current MATH or Vulkan experiments.

| ID | Technology | Status | Decision |
|---|---|---|---|
| AUDIO-01 | Native→Java PCM overhead reduction | Not cleanly measured. | Revisit later. |
| AUDIO-02 | PCM queue / producer overhead | Some mechanisms implemented; isolated benefit unclear. | Revisit later. |
| AUDIO-03 | PCM accumulator overhead | Not isolated. | Revisit later. |
| AUDIO-04 | First-chunk startup | Related to PIPE and playback start; not current objective. | Defer. |
| AUDIO-05 | Chunk size tuning | Not cleanly isolated. | Defer. |
| AUDIO-06 | AudioTrack buffer tuning | Do not change now. | Keep current 400 ms threshold. |
| AUDIO-07 | Playback polling | Not cleanly isolated. | Defer. |
| AUDIO-08 | Playback start sensor | Historical mechanism; separate from PCM compute. | Defer. |
| AUDIO-09 | Starvation/underrun handling | Symptoms recorded; not proof of math/playback root cause. | Log separately; do not redirect MATH plan. |
| AUDIO-10 | AudioTrack start threshold | Current value 400 ms. | Freeze at 400 ms during current work. |

## 9. DIAG — measurement and observability

| ID | Technology | Status | Decision |
|---|---|---|---|
| DIAG-01 | FULL vs SUMMARY journaling | Existing matched comparisons show no stable meaningful RTF effect. | No more optimization priority; keep one consistent mode per experiment. |
| DIAG-02 | Per-chunk allocation reduction | Not cleanly measured. | Re-test later as one isolated change. |
| DIAG-03 | RMS/Peak/PCM scan overhead reduction | Not cleanly measured. | Re-test later, preferably outside audio hot path. |
| DIAG-04 | Native profiling | Required for kernel-level attribution; overhead must be controlled. | Keep narrow final-dump strategy; do not profile every run heavily. |
| DIAG-05 | GEMM worker tracing | Instrumentation only. | Use only to prove dispatch/worker behavior. |
| DIAG-06 | Codec phase profiling | Required for DAC attribution. | Keep minimal and consistent. |
| DIAG-07 | PCM handoff profiling | Transport diagnostic. | Defer to PIPE/AUDIO stage. |
| DIAG-08 | Post-synthesis dump / reduced instrumentation | User decision: logging modes did not produce meaningful difference; overhead reduction still needs testing. | Test instrumentation overhead separately; do not confuse it with FULL/SUMMARY journal result. |

## 10. IDEA — parked hypotheses

Ideas are not active tasks. Keep them parked until source profiling makes them directly relevant and a safe isolated experiment can be designed:
- Stateful/incremental decoding.
- Speculative CodePredictor.
- Custom NEON F32 multi-output GEMM.
- Q8 Talker sweep.
- BF16 DAC/MatMul.
- Full thread-count sweep 1–8.
- New Vulkan/CPU hybrid scheduling or per-node offload strategies.

The attempted F16 MatMul route belongs in MATH-12 as an unsuccessful/invalid attempt, not as a proven optimization. Revisit only after a source-level GGML dispatch audit shows a genuine native-F16 path without hidden F32 conversion overhead.

## 11. Project-wide next-action sequence

1. **Freeze A:** verify exact clean A source/build, model, device and benchmark protocol. Preserve its F32 DAC path.
2. **ACTIVE:** measure clean A with SnakeBeta explicitly F32, 4 threads and 10 repeated syntheses; save raw logs in the user's existing archive.
3. **DAC map:** profile 26 Conv2D, 4 ConvTranspose, SnakeBeta and matrix/pointwise operations on A.
4. **Q8 arithmetic:** Q8_0 SDOT, Q8 ConvTranspose, Q8 26×Conv2D, Q8 pointwise — each separate.
5. **Matrix arithmetic:** F32 GEMM, F32 MatMul — separate; then combined GEMM+MatMul.
6. **CPU:** redo affinity/cluster/worker partition experiments from A, separate from math.
7. **PIPE:** recover chunk queue ordering and first-output sensor history; then isolated tests if still relevant.
8. **GPU:** clean A-based Vulkan integration and node-placement proof; separate build and test.
9. **AUDIO:** deferred; AudioTrack remains 400 ms.
10. **DIAG:** redo selected overhead reductions and diagnostics only after primary math protocol is stable.

## 12. Required documentation synchronization

This Atlas is the authoritative classification/status map. Every meaningful experiment must update:
- `state.md`: current decision, active task, control SHA, latest result and next step.
- The relevant experiment report: full conditions, raw log/artifact references, calculations and validity assessment.
- A dated checkpoint: what changed, what did not, decisions, risks and next actions.
- The inventory/Atlas: status field for the corresponding ID, with a link to the report.
- Baseline passport: only when baseline identity/provenance changes; never overwrite A with an experimental branch.

Never silently mark an item "tested" when only code was written, CI passed, dispatch was observed, or a setup failed. State exactly which of those occurred.
