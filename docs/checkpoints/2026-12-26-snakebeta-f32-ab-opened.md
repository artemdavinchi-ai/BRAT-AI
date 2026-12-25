# Checkpoint — SnakeBeta F32 A/B formally opened (2026-12-26)

## Decision

The active MATH experiment is now the isolated SnakeBeta ON/OFF comparison on control configuration A.

- A remains the immutable control: original DAC F32 weights and F32 calculations.
- F32 remains the active arithmetic control. F16 work is parked; no speculative hidden-F16 hunt is authorized by the current evidence.
- Four CPU threads remain fixed.
- Only the SnakeBeta implementation toggle may differ between arms.
- Use the phone cooler and stabilize thermals before measured runs.
- Alternate/randomize OFF and ON blocks; collect at least 10 valid syntheses per arm, aiming for 15–20 if variance remains high.
- Every run needs a runtime marker proving which implementation executed.
- Capture RTF, total time, DAC/Codec timing, SnakeBeta kernel time/call count, first-chunk latency, output quality/stability and thermal/clock state.
- A crash, fallback, missing marker or mismatch invalidates that run; it is not a negative performance result.

## Why now

Previous SnakeBeta work was bundled with other changes. The prior planned attempt failed during synthesis around `ggml_compute_forward_mul_mat` / `ggml_compute_forward_conv_2d`, so it yielded no valid ON/OFF comparison. The F16 tunnel result is not evidence about the isolated SnakeBeta implementation on A.

## Scope protection

No changes to GEMM, MatMul, Q8, CPU affinity, pipeline, GPU, AudioTrack or unrelated diagnostics during this experiment. AudioTrack remains at 400 ms. No runtime source was changed by this documentation checkpoint.

## Updated documents

- `docs/optimization/BRAT-Voice-Optimization-Atlas.md`
- `docs/optimization/BRAT-Voice-Current-Operating-State.md`
- `docs/optimization/experiments/SB-ON-OFF-F32-Control-2026-12-26.md`

The detailed passport defines the run protocol and decision rules. No performance conclusion exists yet.
