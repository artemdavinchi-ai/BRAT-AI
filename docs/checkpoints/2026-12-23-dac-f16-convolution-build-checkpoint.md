# Checkpoint — DAC F16 convolution path build

**Date:** 2026-12-23  
**Repository:** `artemdavinchi-ai/BRAT-AI`  
**Implementation branch:** `optimization/dac-f16-implementation-2026-12-23`  
**Base experiment branch:** `optimization/dac-f16-full-v2-2026-12-23`  
**Built source commit:** `96c1ee597a5970106601824a91e1bcf50e2474eb`

## 1. User-approved precision contract

- DAC convolution path uses F16 activation, convolution weights, biases, residual/skip tensors, Conv2D im2col scratch, outputs and streaming convolution state.
- Regular Conv2D uses F16 operands and F16 im2col, with an F32 internal contraction/accumulator; results are stored back to F16. Do not claim F16 accumulation.
- `GGML_OP_MUL_MAT` remains unchanged and F32. ConvTranspose widens F16 activations at the matmul boundary, runs F32 matmul and F32 col2im accumulation, then narrows to F16 before convolution-side bias/carry/residual work.
- DAC entry is F32→F16; final waveform output is F16→F32.
- Streaming DAC contexts/carries are F16. Reset zeroing uses the tensor's actual byte size, not `sizeof(float)`.
- No general matmul-kernel rewrite was made.

## 2. SnakeBeta switch

- Added a simple F32/F16 selector to the Qwen runtime smoke-test panel.
- The selected mode is passed through runtime configuration and JNI to `BRAT_DAC_SNAKEBETA`.
- Mode is recorded in `SYNTHESIS_STARTED` diagnostics and native DAC precision logging.
- F32 is the reference mode. It widens/narrows the F16 activation around each of the 29 SnakeBeta sites: 58 explicit casts per complete graph.
- F16 mode stores SnakeBeta parameters as F16 and keeps its tensor I/O F16. The generic CPU primitives still use F32 internal intermediates and round back to F16 per operation; this is not native hardware-F16 arithmetic.
- The selector is frozen while the model is loaded; release and reload to change modes. This comparison remains inside the DAC convolution experiment, not a separate workstream.

## 3. CI build and artifact

- **Workflow:** BRAT Voice System CI
- **Run:** #456
- **Run ID:** `51196711020`
- **Result:** SUCCESS — JVM unit-test gate, native build, signed Release assembly and artifact upload all passed.
- **Run URL:** https://github.com/artemdavinchi-ai/BRAT-AI/actions/runs/51196711020
- **Version:** `0.3.5.10.0`
- **versionCode:** `1142`
- **Artifact:** `brat-voice-release-apk`
- **Artifact ID:** `17606366270`
- **Artifact ZIP:** 2,948,513 bytes
- **Artifact ZIP SHA-256:** `20ea8c4506fb3538f5284f6408421aa77fa906b12229bf3f3bdddfbb2a84ea95`
- **APK:** `app-release.apk`, 4,791,107 bytes
- **APK SHA-256:** `38cf1c966ccb1a6b8144d07b70fdd38227b4a0f8adb7a6503bd3e7b5b29a8d70`
- APK `version-control-info.textproto` records the exact built revision `96c1ee597a5970106601824a91e1bcf50e2474eb`; the APK contains `lib/arm64-v8a/libbrat_qwen.so` and an Android APK signing block.
- Artifact page: https://github.com/artemdavinchi-ai/BRAT-AI/actions/runs/51196711020/artifacts/17606366270

## 4. What this build proves — and what it does not

**Proven:** the selected source commit compiles, JVM unit tests pass, Release APK assembly succeeds, and the artifact is uploaded with matching source revision.

**Not yet proven:** no on-device POCO install/synthesis has been performed for this APK. No runtime log has yet confirmed every expected F16/F32 tensor boundary on the device. No matched SnakeBeta F32/F16 performance or audio-quality numbers exist yet.

## 5. Next validation

1. Install APK 1142 on POCO and load the same model.
2. Confirm `[BRAT_DAC_PRECISION]` and per-synthesis `snakeBetaPrecision` records.
3. Run matched F32 and F16 SnakeBeta cases at 4 CPU threads with identical text, voice, seed, sampling, diagnostics and playback settings.
4. Record RTF, first chunk, DAC/Codec timing, conversion counts, NaN/Inf/clipping, playback integrity and audio-quality observations.
5. Preserve the F32 reference and update this checkpoint with actual device evidence before deciding whether to keep the optimization.

The accepted B checkpoint branch remains untouched.
