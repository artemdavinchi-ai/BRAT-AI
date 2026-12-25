# Checkpoint — corrected BRAT Voice baseline and SnakeBeta A/B

**Date:** 2026-12-26  
**Decision:** use historical best stack H-6d, not the newly defined strict A-F32 control, for the immediate SnakeBeta ON/OFF experiment.

## Evidence

- Raw session: 6d9ef5ac-feea-4459-8c8e-ba9bf23bd19d, start 2026-12-20T17:31:24Z.
- Runtime markers: BRAT_CPU_CAPS arm_dotprod=1; BRAT_ARM_F16F32_HIT path=ggml_vec_dot_f16_f32; BRAT_SNAKE_NEON_HIT path=F32_polynomial_sin2; CPU backend; 4 requested threads; no Talker/Codec split.
- Strongest source/build association: commit d5822c2cdd9e1267f3c24feff758f1aa654f528c; Voice CI #283 / run 50656592613 succeeded.
- Artifact 17377958167 (brat-voice-release-apk) has SHA-256 74a814866a7bba3331f84568dcd24e3f48cf7680d04eed674630573f6367ba33, created 17:29:24Z, two minutes before the session. Strong association, not cryptographic proof because the JSONL does not embed the APK SHA.
- Actual session RTF: native 2.481, app 2.532 for 3.76 s output. The 1.96–1.98 value was chunk cadence relative to 640 ms chunks, not end-to-end RTF.
- d5822c2 includes F16F32 and custom F32 NEON SnakeBeta. It removes the custom runtime K-quant SDOT wrapper; arm_dotprod=1 is only the capability marker here.

## Implementation choice

- New code branch: experiment/snakebeta-runtime-switch-2026-12-26, based exactly on d5822c2.
- Added runtime snakeNeonEnabled control; default ON preserves the historical path. OFF selects scalar sinf reference.
- F16F32, CPU backend, 4 shared threads, model and streaming pipeline remain unchanged.
- CI and phone-side functional verification are pending. No performance conclusion yet.
- The earlier clean A-F32 control plan is superseded for the immediate SnakeBeta test. A-F32 remains a separate strict-F32 definition, not the historical 6d configuration.