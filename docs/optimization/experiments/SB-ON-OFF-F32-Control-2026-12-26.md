# SnakeBeta ON/OFF — isolated F32 control experiment

**Date opened:** 2026-12-26  
**Status:** ACTIVE — preparation and execution  
**Workstream:** MATH / DAC  
**Control:** configuration A (original DAC F32 weights + F32 calculations)  
**Threads:** fixed at 4  
**AudioTrack:** frozen at 400 ms; not part of this experiment.

## Question

Does the custom SnakeBeta implementation (SBON) improve, regress, or leave unchanged DAC PCM production compared with the stock implementation (SBOFF), when every other part of configuration A is held constant?

## Why this test is required

Earlier SnakeBeta work was bundled with other changes and cannot isolate its effect. The previous planned SBON/SBOFF attempt (Actions #456, version 0.3.5.10.0, code 1142) failed during synthesis around `ggml_compute_forward_mul_mat` / `ggml_compute_forward_conv_2d`. It produced no valid A/B result. Results from F16 tunnel configuration C are unrelated and must not be used as the answer to this question.

## Frozen conditions

- Start from the verified configuration A source/runtime. Do not use B or C.
- The only implementation difference between arms is SnakeBeta ON versus OFF.
- Keep DAC weights, activations, intermediates, outputs and calculations F32.
- Keep 4 threads fixed.
- Keep model, speaker, text, seed, generation settings, app/runtime settings and logging mode identical.
- Do not change GEMM, MatMul, Q8, CPU affinity, pipeline, GPU, AudioTrack or unrelated diagnostics.
- Use the phone cooler and allow temperature to stabilize before measured runs.
- Record device temperature and thermal/clock state for each run/block.

## Run protocol

1. Confirm the A source SHA and build identity before producing the test APK. The historical A session-to-binary mapping has a provenance caveat; do not silently claim exact identity without evidence.
2. Build the two arms from the same source revision, changing only the SB implementation toggle.
3. Alternate or randomize OFF/ON blocks to reduce thermal and time-order bias.
4. Collect at least 10 valid syntheses per arm; target 15–20 per arm if variance remains material.
5. Keep the same fixed input and generation conditions for every synthesis.
6. A run is invalid if it crashes, falls back to the other implementation, lacks the expected runtime marker, or differs in a frozen condition.
7. Do not cherry-pick the fastest run. Report all valid and invalid runs with reasons.

## Required evidence and metrics

For every synthesis, preserve:
- source SHA, CI run/artifact, APK/version/code identity;
- device, model, speaker, fixed text/seed/settings, thread count and logging mode;
- selected SB implementation runtime marker;
- RTF (native and app, where available), total synthesis time and output duration;
- SnakeBeta kernel time and call count;
- DAC/Codec timing and first-chunk latency;
- device temperature and available thermal/clock state;
- output quality and stability/failure notes.

For each arm, report count, mean, median and spread (standard deviation or robust equivalent). Report paired/delta effect and whether the difference exceeds run-to-run variability. Dispatch confirmation proves which path ran; it does not prove acceleration.

## Decision rules

- **SBON wins:** repeatable improvement in the primary end-to-end metric, with no unacceptable quality/stability regression.
- **SBOFF wins:** repeatable regression from SBON or stock path is materially better.
- **No meaningful difference:** effect is within observed variability; retain the simpler/safer path.
- **Inconclusive:** thermal drift, missing markers, crashes, mismatched conditions or excessive variance prevent a fair comparison.

No performance conclusion is recorded until the series is complete and validated.

## Current state

Experiment is formally opened. No new runtime code has been changed by this documentation update. The next implementation step is to verify the exact A source and add/use a clean SB-only switch without touching other math or runtime settings.
