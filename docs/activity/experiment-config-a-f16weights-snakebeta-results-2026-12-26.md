# Experiment report: Config A + SnakeBeta ON/OFF (2026-12-26)

## Decision summary

- **Config A is rejected for the speed-focused branch.** It stores DAC convolution weights as F16 but converts them to F32 for the F32 compute path. The smaller weights reduce memory use, but the conversion overhead costs execution time. The memory saving is not worth the performance trade-off for BRAT Voice's primary objective.
- The attempted fully-F16 DAC tunnel was not achieved: GGML matrix multiplication remained on the F32 path. Do not describe Config A as an all-F16 compute pipeline.
- SnakeBeta (SB) results are **small and variable, approximately 1–3%**, with no stable, repeatable benefit established. Compatibility/quality implications are not conclusively established by this performance experiment.
- Keep the experiment and raw logs as historical evidence. Do not use Config A as the performance baseline.

## Config A definition

- DAC convolution weights: F16.
- DAC activations, intermediates, accumulation and compute path: F32.
- F16 weights are converted to F32 for the F32 calculation path.
- This is a mixed-storage/F32-compute configuration, not a fully-F16 tunnel.
- Memory usage improved relative to F32 weights; conversion overhead degraded synthesis performance. The user decision is to reject this trade-off for the speed-focused path and return to an F32-weight path.

## SnakeBeta experiment on Config A

- Device: POCO X7 Pro / 2412DPC0AG / rodin / MT6899.
- Model: Qwen3-TTS 0.6B CustomVoice Q4_K_M.
- Speaker: Ryan; fixed seed 42; same Russian test phrase; 4 CPU threads; streaming AudioTrack; 3.76 s generated audio.
- Diagnostic mode: FULL.
- Runtime SnakeBeta selection was captured per synthesis. The log records both `snakeNeonEnabled` and native profiler data.
- Raw log: [`scrin/ConfA v16s32 sbOnOff.jsonl`](../../scrin/ConfA%20v16s32%20sbOnOff.jsonl).

### Interpretation

The broader Config A SB comparison showed only a small, variable difference, approximately 1–3%. This is not sufficient to claim a reliable end-to-end speedup. The current additional log is also thermally confounded and must not be used to attribute its RTF changes to SB:

- The user reports that the earlier tests were performed at approximately **26 °C**.
- The phone cooler was disconnected for charging; the user reports approximately **42 °C** during the final test in the newly supplied series.
- In the visible run data, native total RTF rose as high as approximately 3.4 in the hot portion of the series. CodecDecode time also increased materially (for example, 6.95 s in an earlier run versus 8.63 s in the final hot run shown in the log).
- The temperature rise is a plausible source of thermal throttling. Therefore the hot-series slowdown is recorded as an observed performance regression under thermally degraded conditions, **not** as proof that SB itself caused the regression or as a clean measurement of Config A's steady-state RTF.

### Result

- SB performance effect: variable, approximately 1–3%; no stable advantage demonstrated.
- SB compatibility/audio-quality impact: not conclusively established by this experiment.
- Config A performance: observed regression, but the latest hot run is thermally confounded (approximately 42 °C). Do not use it as an apples-to-apples comparison against 26 °C runs.
- No conclusion about a universal SB compatibility issue should be inferred from these data.

## Final disposition

1. Reject F16 DAC weights for the speed-focused configuration because F16-to-F32 conversion overhead outweighs the memory benefit.
2. Keep the F16 work and Config A results in the experiment archive; do not erase or silently relabel them.
3. Treat the SB result as inconclusive/variable (roughly 1–3%), not as a proven optimization.
4. Any future SB evaluation must use the chosen F32-weight configuration, matched thermal conditions, and interleaved or randomized ON/OFF runs. Keep the diagnostic journal capability and FULL/SUMMARY selection intact.
