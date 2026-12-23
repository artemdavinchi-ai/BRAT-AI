# DAC C — F16 convolution path, F32 matrix multiplication

Status: implementation built and CI-verified on 2026-12-23. On-device runtime/performance validation is still pending. This supersedes any earlier wording that required all DAC arithmetic or all accumulators to be F16.

## Immutable base and pinned sources
- BRAT base: `83933af97dfc08cbf531f17e2226d507cbb2df2f` (accepted B, after old-symbol CI fix).
- Contract/planning branch: `optimization/dac-f16-full-v2-2026-12-23`.
- Implementation branch: `optimization/dac-f16-implementation-2026-12-23`.
- Qwen: `ServeurpersoCom/qwentts.cpp@f7e9ad57e01b2fb6a3f55785d683e09a19cc0153`.
- GGML gitlink: `ServeurpersoCom/ggml@9b044a1dabb929ba14444fab3fdff5ddebe067ee`.

## Corrected precision contract

### F16 — convolution path
All convolution-related tensor storage and convolution inputs/outputs must be F16:
- regular Conv1D/Conv2D activations, weights, biases and outputs;
- convolution activation/intermediate tensors at the convolution interfaces;
- F16 convolution scratch/im2col buffers where they are genuinely convolution workspace;
- SnakeBeta activation-side inputs/outputs follow the surrounding F16 convolution path. SnakeBeta precision is a switchable F32/F16 comparison folded into this same DAC convolution experiment; parameter storage and internal arithmetic precision must be independently identified and logged;
- residual/skip tensors and residual add outputs around convolution blocks should remain F16 unless an explicit matmul boundary requires conversion;
- DAC streaming convolution carries/contexts must be F16;
- offline and streaming DAC paths must follow the same contract.

### F32 — matrix multiplication path (intentionally unchanged for now)
- `GGML_OP_MUL_MAT` remains F32, including its F32 operands as required by the existing implementation, F32 accumulation, and F32 result.
- This includes the matrix multiplication stage used by ConvTranspose.
- Do not rewrite or replace GGML matmul kernels in this phase.
- At a ConvTranspose boundary, convert F16 convolution-side input to the existing F32 matmul interface. Keep the existing F32 col2im accumulation/output after matmul, then explicitly convert its result to F16 before convolution-side bias, carry and subsequent residual processing.
- The F32 matmul region is an explicit, permitted exception—not a hidden F16 claim.

### Explicit outer boundaries
- One F32→F16 conversion at the DAC entry, from pre-DAC upsample output.
- One F16→F32 conversion at the DAC waveform exit, for the existing external codec/PCM interface.
- Additional F16↔F32 conversions are permitted only at documented F32 matmul boundaries, plus the deliberately selected F32 SnakeBeta reference mode. Count and report every such conversion; no accidental mixed-type promotion. The implemented ConvTranspose path has four matmul islands (eight boundary casts per full graph). The F32 SnakeBeta reference mode adds 58 explicit casts per full graph (29 SnakeBeta sites × two); F16 SnakeBeta mode adds no such local widening/narrowing casts.

## Pinned-source audit: required changes

### Regular convolution
- Qwen uses `qwen_causal_conv1d` → `ggml_conv_2d_direct`.
- Pinned GGML CPU `ggml_compute_forward_conv_2d_impl` currently hardcodes F32 source activation reads, F32 im2col scratch, F32 GEMM output, and F32 destination writes.
- Implement/enable an actual F16 convolution path: F16 activation reads, F16 im2col workspace, F16 convolution output storage and correct F16 bias handling.
- The implemented DAC path packs F16 activations into F16 im2col scratch and calls the internal contraction with F16 activation and F16 kernel operands. The contraction accumulator/output workspace remains F32; the Conv2D destination is written back as F16. Report this as F16×F16 with F32 accumulation, never as F16 accumulation.
- Do not silently leave the entire convolution graph F32 simply because the current implementation uses an F32 accumulator. The implemented CPU path has F16 convolution inputs, weights, im2col and outputs, with F32 accumulation.

### ConvTranspose1d
- Qwen `qwen_causal_trans_conv1d` uses `ggml_mul_mat` → `ggml_col2im_1d` → trim → bias add.
- Keep `ggml_mul_mat` unchanged in F32.
- Keep matmul and col2im accumulation/output F32. Explicitly convert the col2im result to F16 after col2im and before convolution-side bias/carry/residual operations. Streaming carries and the exposed convolution-side result are F16. Do not silently change matmul.
- Bias add after col2im must use F16 bias and F16 output.

### SnakeBeta and elementwise ops
- The F32 reference mode preserves the current folded `exp(alpha)` and `1/(exp(beta)+eps)` parameters as F32; the F16 mode stores those parameters as F16.
- Store these parameter tensors as F16. Keep activation inputs and outputs F16.
- Implemented F32 reference mode keeps F32 parameters and F32 SnakeBeta computation, widening/narrowing the surrounding F16 activation at each of the 29 sites. F16 mode stores parameters as F16 and keeps SnakeBeta tensor I/O F16. The generic CPU primitives still use F32 internal intermediates and round back to F16 per operation; this is not native hardware-F16 arithmetic. Do not conflate this with the separately permitted F32 matmul.
- Generic CPU unary/binary F16 templates promote values to float internally and cast each primitive's output back to F16. This is the current F16 SnakeBeta comparison semantics. Do not claim hardware/native F16 arithmetic without proof.
- Residual/skip add must consume F16 tensors and write F16 output, with any accumulator/promotion behavior documented.

### Graph and streaming
- Adapt both `dac_decoder_forward` and `dac_decoder_forward_stream`.
- Convert DAC entry exactly once to F16; keep convolution graph interfaces F16.
- Convert all DAC convolution weights and biases; SnakeBeta parameters; activation/intermediate/residual tensors; convolution scratch; streaming carries/context tensors.
- Keep matmul-specific tensors/results F32 within the explicit matmul region only.
- DAC stream state includes `pre`, four transposed-convolution carries, twelve residual-unit conv1 contexts, and `post`.
- Reset/zeroing must use actual tensor byte size/type, not `sizeof(float)`. Snapshot/restore and views must preserve F16/F32 types as appropriate.
- Pre-DAC quantizer, pre_conv, transformer and upsample stages remain unchanged.

## Instrumentation and acceptance
For every DAC op, report and assert:
- op and tensor shapes;
- source, weight, bias, SnakeBeta parameter, output, scratch and state types;
- actual backend/kernel route;
- accumulator precision separately from storage precision;
- all F16↔F32 conversions, their locations and byte counts.

Hard assertions:
- all convolution interfaces, weights, biases, activation tensors, convolution outputs and streaming convolution state are F16;
- all matmul operands/accumulation/results remain F32 in explicitly identified matmul regions;
- no unplanned F32 convolution activation/bias/parameter/scratch/state tensor; the selected F32 SnakeBeta reference parameters and the explicit F32 ConvTranspose matmul/col2im region are documented exceptions;
- exactly one DAC-entry F32→F16 conversion and one DAC-exit F16→F32 conversion, plus explicitly documented ConvTranspose matmul-boundary conversions and the 58 local casts used only by the F32 SnakeBeta reference mode;
- both offline and streaming paths pass the same assertions.

CI build and JVM unit-test gate have passed (run #456, source commit `96c1ee597a5970106601824a91e1bcf50e2474eb`). Next run native runtime tests on POCO: streaming and non-streaming synthesis, NaN/Inf/clipping checks, deterministic repeatability and audio-quality comparison. Performance comparison against accepted B: 10 runs per SnakeBeta mode, 4 CPU threads, identical model/text/voice/seed/sampling/diagnostics/playback settings; record RTF, first chunk, DAC/Codec timing, conversion counts/bytes, memory/traffic, playback integrity and quality.

## Prohibited shortcuts
- Leaving convolution activation/weight/bias/output storage F32 just because its implementation currently routes through F32 GEMM.
- Calling the whole DAC "F16" while hiding F32 convolution interfaces.
- Claiming F16 accumulation where actual kernel accumulates in F32.
- Unplanned F32 tensors outside explicit matmul regions and outer boundaries.
- Modifying accepted B checkpoint branch.



## SnakeBeta comparison included in the convolution experiment

SnakeBeta is not a separate implementation track, branch, or standalone optimization project. Include a small runtime switch in the DAC convolution experiment so the same build and test setup can compare its F32 and F16 modes while the convolution-path work is being evaluated.

- **F32 mode:** preserve the existing F32 SnakeBeta parameter/computation behavior as the reference. Its surrounding DAC activation input/output interfaces remain F16; log any conversion required at the SnakeBeta boundary.
- **F16 mode:** use the F16 SnakeBeta variant, including F16 parameter storage where implemented, with F16 activation input/output interfaces. Log the actual internal arithmetic and transcendental precision; do not infer F16 arithmetic from F16 storage.
- Expose the selected mode through a simple runtime/test switch and include it in each synthesis diagnostic record.
- During the same DAC convolution test campaign, run matched F32 and F16 SnakeBeta cases with identical model, text, voice, seed, sampling, CPU-thread and playback settings.
- Add a compact numerical comparison to the convolution experiment report: RTF, first-chunk latency, SnakeBeta/DAC timing, conversion count/bytes, NaN/Inf/clipping, repeatability and audio-quality observations. Show the measured F32-versus-F16 difference in numbers.
- Keep the F32 reference option available for the duration of the experiment. This is a comparison note and switch within the convolution work, not a separate roadmap or independent delivery gate.


## Implementation status — build verified 2026-12-23

- Implementation branch: `optimization/dac-f16-implementation-2026-12-23`.
- Built commit: `96c1ee597a5970106601824a91e1bcf50e2474eb`.
- Runtime smoke panel exposes the SnakeBeta F32/F16 selector. The selected mode is passed through `Qwen3TtsRuntimeConfiguration`, JNI and `BRAT_DAC_SNAKEBETA`; `SYNTHESIS_STARTED` records `snakeBetaPrecision`.
- Native precision marker reports F16 convolution input/weights/output and im2col, F32 accumulator, F32 matmul, four ConvTranspose matmul islands, DAC entry/exit casts, and selected SnakeBeta mode.
- CI run #456 / ID `51196711020`: SUCCESS. Version `0.3.5.10.0`, versionCode `1142`. Artifact ID `17606366270`; APK SHA-256 `38cf1c966ccb1a6b8144d07b70fdd38227b4a0f8adb7a6503bd3e7b5b29a8d70`.
- Full build evidence and next device validation steps: `docs/checkpoints/2026-12-23-dac-f16-convolution-build-checkpoint.md`.
- Build success does not prove on-device tensor types, performance or audio quality. Those remain explicit gates for the next validation pass.
