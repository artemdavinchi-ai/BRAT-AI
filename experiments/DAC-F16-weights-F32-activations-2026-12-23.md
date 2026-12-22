# DAC B — F16 weights / F32 activations — 2026-12-23

## Decision
**Accepted as the current experimental baseline.** DAC convolution weights use F16; DAC activations and intermediate data remain F32. Keep CPU thread count at **4** by default. The 8-thread variant was slower and substantially less stable in this 10+10 run comparison.

## Build and test identity
- Repository: `artemdavinchi-ai/BRAT-AI`
- Working branch: `diagnostics/qwen-current-max-journal-1140`
- Implementation commit: `83933af97dfc08cbf531f17e2226d507cbb2df2f`
- App: `0.3.5.10.0`, versionCode `1142`
- Device: Xiaomi `2412DPC0AG` / `rodin`, MT6899, Android 17 / SDK 37, arm64-v8a
- Model: `qwen3-tts-0.6b-customvoice-q4-k-m`
- Voice CI #429, run ID `51177239524`: completed / success
- Signed APK artifact: `brat-voice-release-apk`, artifact ID `17598201029`, 2,945,044 bytes, SHA-256 `53022cd37e8a4049a732138f75ec5b92ff631a58ce6bfaf7b5aabd4ef023430d`
- CI run: https://github.com/artemdavinchi-ai/BRAT-AI/actions/runs/51177239524
- Artifact: https://github.com/artemdavinchi-ai/BRAT-AI/actions/runs/51177239524/artifacts/17598201029

## Controlled comparison
Both logs contain 10 completed syntheses, with the same model, Russian test text, speaker `ryan`, seed 42, sampling parameters, streaming mode and full diagnostics. No dropped events.

| Metric | 4 threads | 8 threads |
|---|---:|---:|
| Mean app RTF (lower is better) | **2.699** | 3.111 |
| Median app RTF | **2.695** | 3.029 |
| Mean synthesis duration | **10.150 s** | 11.697 s |
| Median synthesis duration | 10.134 s | 11.388 s |
| Mean first chunk | 546 ms | 837 ms |
| RTF range | 2.603–2.788 | 2.532–3.937 |

The 8-thread series took about **15.2% longer** on mean synthesis duration than the 4-thread series. Four threads are therefore retained as the baseline. This comparison is within configuration B; it is **not** an A/B comparison against the original F32-weights baseline.

## Runtime precision evidence
- The logs contain 1,600 `BRAT_CONV_GATE` records per series.
- 1,200 records per series report DAC `src0=f16 / src1=f32 / dst=f32`; another 160 report `src0=f32 / src1=none / dst=f32` and represent other DAC operations, not proof that every convolution weight tensor was covered.
- `BRAT_CONV_PROFILE` records show the F16 convolution kernel path.
- **No `BRAT_DAC_WEIGHT` records are present** in these two logs. Consequently, these logs do not independently verify all 30 expected DAC convolution weight tensors as runtime F16. Do not claim 30/30 load-marker confirmation from this dataset.
- Convolution-profile aggregate timings are noisy and not a clean paired comparison; do not use their raw means to claim a kernel-level 8T advantage.

## Playback observations
- All 10 syntheses in each series completed playback.
- Both series recorded 50 PCM queue-starvation / AudioTrack-underrun events (5 per synthesis).
- Treat this as a playback-pipeline issue, separate from the DAC arithmetic comparison. It is not proof of kernel speed or slowdown.

## Scope and limits
- Confirmed target of B: F16 DAC convolution weights; F32 activations/intermediates and F32 outputs/accumulation where required by the current GGML/Qwen contract.
- This is not full-DAC F16 and not an F16-activation result.
- Audio quality has not been formally compared against the original F32-weight baseline.
- ARM F16×F32 custom path remains rejected/removed and is not part of this experiment.

## Source logs
- 4T: https://github.com/artemdavinchi-ai/BRAT-AI/blob/main/scrin/DAC%2016%20in%2032%204%C3%978.jsonl
- 8T: https://github.com/artemdavinchi-ai/BRAT-AI/blob/main/scrin/DAC%2016%20in%2032%208%C3%978.jsonl

## Next experiment — C: F16 activations/intermediates
Start from checkpoint `checkpoint/dac-f16-weights-2026-12-23` (code commit `83933af97dfc08cbf531f17e2226d507cbb2df2f`) on isolated branch `experiment/dac-f16-activations-2026-12-23`.

Requirements:
1. Preserve the accepted B implementation as the control; do not edit the checkpoint branch.
2. Trace the full DAC graph and enumerate every activation/intermediate edge, input/output type, bias type, accumulation type, kernel/backend dispatch, conversion and tensor lifetime.
3. Convert eligible DAC activation/intermediate buffers to F16 without blindly changing biases, graph outputs or accumulators.
4. Avoid repeated F16↔F32 conversions; any conversion must be visible and profiled.
5. Instrument each DAC op so runtime evidence proves actual input, weight, bias, output and accumulation types plus the dispatched kernel/backend.
6. Keep model, text, voice, seed, sampling, journal mode, affinity and 4-thread policy unchanged.
7. Build and verify the exact APK, then run the same 10-run controlled series. Check RTF, first chunk, DAC/Codec timing, memory/traffic where measurable, playback integrity and audio quality.
8. Compare C against this B record. Reject the transition if hidden F32 fallbacks or conversion overhead erase the intended benefit, or if voice quality regresses.
