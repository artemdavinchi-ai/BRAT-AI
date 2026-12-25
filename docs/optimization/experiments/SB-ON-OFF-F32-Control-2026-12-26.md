# SnakeBeta NEON ON/OFF — isolated H-6d control experiment

**Date opened:** 2026-12-26  
**Status:** ACTIVE — implementation branch created; CI and device functional verification pending  
**Workstream:** MATH / DAC  
**Selected base:** H-6d, source d5822c2cdd9e1267f3c24feff758f1aa654f528c  
**Threads:** fixed at 4  
**AudioTrack:** frozen at 400 ms; not part of this experiment.

## Correction to the previous passport

The earlier passport incorrectly treated the historical best session as a strict all-F32 DAC run with SnakeBeta off. The raw session JSONL proves otherwise: session 6d9ef5ac-feea-4459-8c8e-ba9bf23bd19d logged both BRAT_ARM_F16F32_HIT (ggml_vec_dot_f16_f32) and BRAT_SNAKE_NEON_HIT (F32_polynomial_sin2). The immediate experiment must preserve that working math configuration and isolate only the SnakeBeta implementation.

The session's end-to-end RTF was 2.481 native / 2.532 app for 3.76 s audio. The older 1.96–1.98 figure was a chunk-cadence ratio, not whole-session RTF.

## Provenance and chosen source

- Source base: d5822c2cdd9e1267f3c24feff758f1aa654f528c on feature/brat-resource-orchestrator.
- Voice System CI #283 / run 50656592613: successful.
- Artifact: brat-voice-release-apk, artifact ID 17377958167, SHA-256 74a814866a7bba3331f84568dcd24e3f48cf7680d04eed674630573f6367ba33, created 17:29:24Z.
- Session 6d9ef5ac started 17:31:24Z. Strongest available build association, although the log does not itself contain the APK SHA.
- Source d5822c2 includes F16F32 and NEON SnakeBeta. It also removes the custom runtime K-quant SDOT wrapper. Preserve that exact state; do not introduce new SDOT, Q8, affinity, GEMM, MatMul, PIPE, GPU or AUDIO changes.

## Experiment question

Does the custom F32 NEON polynomial SnakeBeta path improve, regress, or leave unchanged DAC PCM production compared with the scalar sinf reference, when all other parts of H-6d are frozen?

## Arms

- **SBON:** snakeNeonEnabled=true; executes the F32 NEON polynomial (F32_polynomial_sin2).
- **SBOFF:** snakeNeonEnabled=false; executes the scalar sinf reference inside the same fused streaming graph.
- Batch-fusion structure remains identical in both arms. OFF disables only the polynomial NEON math path; it does not change graph shape or dispatch structure.
- Default remains ON to preserve historical H-6d behavior.

## Frozen conditions

- Base source is H-6d / d5822c2.
- Keep F16F32 enabled exactly as in the historical run.
- Keep the existing CPU backend, 4 shared threads, no Talker/Codec split.
- Keep model Q4_K_M, speaker, text, seed, sampling settings, PCM pipeline, AudioTrack threshold and diagnostics identical.
- The only variable is the SnakeBeta selector.
- Use the phone cooler and stabilize thermals before measured runs; record temperature and available thermal/clock state.
- Do not change GEMM, MatMul, Q8, CPU affinity, PIPE, GPU, AudioTrack or unrelated diagnostics.

## Implementation branch

- Branch: experiment/snakebeta-runtime-switch-2026-12-26.
- Adds snakeNeonEnabled to runtime configuration, defaults to true, and passes it per synthesis through JNI.
- Native selector is an atomic GGML control scoped to the synthesis call.
- ON logs BRAT_SNAKE_NEON_HIT; OFF logs BRAT_SNAKE_NEON_OFF; JNI records the requested mode.
- F16F32 remains unchanged.
- JVM tests cover default ON, OFF forwarding, streaming forwarding, and switching the mode without reloading model weights.
- CI and phone-side functional verification are pending; no device-side performance result exists.

## Run protocol after CI/build validation

1. Verify source SHA, APK build identity and selected mode marker before testing.
2. Verify both modes produce non-empty PCM, expected sample rate/chunks, finite samples, no crash, no fallback and acceptable sound.
3. Alternate or randomize OFF/ON blocks to reduce thermal/time-order bias.
4. Collect at least 10 valid syntheses per arm; target 15–20 per arm if variance remains material.
5. Keep all generation and device conditions identical.
6. Invalidate runs with missing/wrong mode marker, crashes, empty/invalid PCM, mismatched frozen conditions or thermal instability.
7. Preserve every raw log in the user's existing archive structure; do not create or rename archive folders.

## Required metrics

For every synthesis: source SHA, CI run/artifact, APK identity, device/model/speaker/text/seed/settings, mode marker, native/app RTF, total time, audio duration, first-chunk latency, DAC/Codec timing, SnakeBeta kernel time/call count, thermal/clock state, output quality and stability notes.

Report count, mean, median, spread and paired ON/OFF delta. Dispatch markers prove which path ran; they do not prove speedup.

## Decision rules

- **SBON wins:** repeatable end-to-end improvement with no quality/stability regression.
- **SBOFF wins:** repeatable regression from SBON or stock scalar path is materially better.
- **No meaningful difference:** effect is within observed variability; retain the simpler/safer path.
- **Inconclusive:** missing markers, crashes, thermal drift, mismatched conditions or excessive variance.

No performance conclusion is recorded until functional checks and the repeated device series are complete.