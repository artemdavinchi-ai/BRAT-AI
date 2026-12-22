# Checkpoint — DAC B accepted baseline — 2026-12-23

- Repository: `artemdavinchi-ai/BRAT-AI`
- Checkpoint branch: `checkpoint/dac-f16-weights-2026-12-23`
- Exact checkpoint commit: `83933af97dfc08cbf531f17e2226d507cbb2df2f`
- Working branch at checkpoint: `diagnostics/qwen-current-max-journal-1140`
- Voice CI #429: success; run ID `51177239524`
- Signed APK artifact ID: `17598201029`; size 2,945,044 bytes; SHA-256 `53022cd37e8a4049a732138f75ec5b92ff631a58ce6bfaf7b5aabd4ef023430d`
- Configuration: DAC convolution weights F16; activations/intermediates F32; 4 CPU threads baseline.
- Controlled result: 10 runs at 4T (mean RTF 2.699, mean duration 10.150 s); 10 runs at 8T (mean RTF 3.111, mean duration 11.697 s). 4T is retained.
- Runtime gate evidence confirms F16×F32×F32 for the logged DAC convolution operations, but the logs contain no `BRAT_DAC_WEIGHT` markers; 30/30 weight-loader confirmation remains outstanding.
- Experiment record: `experiments/DAC-F16-weights-F32-activations-2026-12-23.md`
- Next work is isolated on `experiment/dac-f16-activations-2026-12-23`. Do not modify this checkpoint.
