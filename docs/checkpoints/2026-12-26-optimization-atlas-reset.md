# Checkpoint — BRAT Voice optimization plan reset

**Date:** 2026-12-26  
**Branch:** `docs/voice-optimization-atlas-2026-12-26`  
**Purpose:** synchronize project direction after correcting technology statuses and baseline classification.

## Control configuration

Configuration A remains the comparison control: original DAC F32 weights + F32 calculations. Candidate source association: `78fd4dbc32362285a06e9f43ac4b229369c0423e`; historical best session `6d9ef5ac-feea-4459-8c8e-ba9bf23bd19d`, approximately RTF 1.96–1.98. The JSONL does not embed build SHA, so exact binary provenance remains unproven.

Commit `83933af97dfc08cbf531f17e2226d507cbb2df2f` is configuration B (F16 DAC weights/F32 activations), not A. Commit `a3556d5ef58c4d16784ab067fec7a86496a3f3d8` is configuration C (F16 tunnel). Neither replaces A.

## Corrections to the optimization map

- ARM NEON FP16×F32 vector dot was tested on-device. ON did not show a consistent end-to-end advantage; keep stock GGML dispatch. The app switch is removed.
- SnakeBeta is unresolved: previous SBON/SBOFF test attempt did not yield valid paired results. C's F16-vs-F32 SnakeBeta numbers do not answer custom NEON ON vs stock OFF on A.
- Q8_0 SDOT has not had a dedicated isolated test.
- DAC Q8 ConvTranspose needs a clean A-based retest; historical data is not accepted as final.
- DAC Q8 Conv2D was not performance-tested: loader loaded 0 of 26 expected weights.
- Q8 pointwise matrices were not independently tested.
- F32 GEMM and F32 MatMul are separate, both untested as clean A-based experiments. Test separately before testing their combination.
- F16 MatMul attempt hit GGML conversion/fallback to F32, adding conversion cost; park until a native F16 dispatch path is proven.
- Talker math remains untouched.
- CPU affinity/cluster work needs a clean repeat because prior records are insufficient.
- PIPE chunk ordering and first-output sensor work were bundled/poorly preserved; recover history before isolated retests.
- Pure C Engine, Piper and Supertonic are removed from the active catalogue.
- Vulkan's previous Mali-G720 integration regressed badly (reported full RTF around 23); do not infer Vulkan is inherently unusable. Re-test later from clean A with per-node backend and fallback proof.
- AUDIO is deferred; AudioTrack remains at 400 ms.
- FULL/SUMMARY journaling showed no stable meaningful performance effect. Instrumentation overhead reductions remain untested.
- Ideas remain parked until they fit a measured bottleneck.

## Immediate next work

1. Verify/freeze A and establish the exact benchmark protocol.
2. Run isolated SnakeBeta OFF/ON series on A, 4 threads, with runtime markers and enough repetitions.
3. Map DAC operation timings and dispatch.
4. Proceed with isolated Q8 and F32 matrix candidates as listed in the Atlas.
5. Keep CPU, PIPE, Vulkan, AUDIO and DIAG as separate workstreams.

## Documentation contract

The authoritative map is `docs/optimization/BRAT-Voice-Optimization-Atlas.md`. The current state file is retained as historical source until its update can be applied safely; this checkpoint is the dated operating decision. Every meaningful experiment must update its experiment report, state, dated checkpoint and Atlas. Never promote an invalid setup to a performance result, or confuse dispatch proof with acceleration.

This is a documentation-only branch based on the corrected checkpoint lineage. It contains no runtime source changes and is not an A build branch.
