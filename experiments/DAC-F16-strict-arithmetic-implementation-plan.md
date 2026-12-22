# DAC C — F16 convolution path, F32 matrix multiplication

Status: implementation contract corrected on 2026-12-23 per user's clarification. This supersedes any earlier wording that required all DAC arithmetic or all accumulators to be F16.

## Immutable base and pinned sources
- BRAT base: `83933af97dfc08cbf531f17e2226d507cbb2df2f` (accepted B, after old-symbol CI fix).
- Isolated branch: `optimization/dac-f16-full-v2-2026-12-23`.
- Qwen: `ServeurpersoCom/qwentts.cpp@f7e9ad57e01b2fb6a3f55785d683e09a19cc0153`.
- GGML gitlink: `ServeurpersoCom/ggml@9b044a1dabb929ba14444fab3fdff5ddebe067ee`.

## Corrected precision contract

### F16 — convolution path
All convolution-related tensor storage and convolution inputs/outputs must be F16:
- regular Conv1D/Conv2D activations, weights, biases and outputs;
- convolution activation/intermediate tensors at the convolution interfaces;
- F16 convolution scratch/im2col buffers where they are genuinely convolution workspace;
- SnakeBeta activation-side inputs/outputs follow the surrounding F16 convolution path. SnakeBeta precision itself is a separate, switchable experiment: retain an F32 reference mode and add an F16 variant; parameter storage and internal arithmetic precision must be independently identified and logged;
- residual/skip tensors and residual add outputs around convolution blocks should remain F16 unless an explicit matmul boundary requires conversion;
- DAC streaming convolution carries/contexts must be F16;
- offline and streaming DAC paths must follow the same contract.

### F32 — matrix multiplication path (intentionally unchanged for now)
- `GGML_OP_MUL_MAT` remains F32, including its F32 operands as required by the existing implementation, F32 accumulation, and F32 result.
- This includes the matrix multiplication stage used by ConvTranspose.
- Do not rewrite or replace GGML matmul kernels in this phase.
- At a ConvTranspose boundary, convert F16 convolution-side input to the existing F32 matmul interface; after matmul, explicitly convert its F32 result to F16 before F16 col2im / subsequent convolution-side processing, unless source layout requires a documented equivalent boundary.
- The F32 matmul region is an explicit, permitted exception—not a hidden F16 claim.

### Explicit outer boundaries
- One F32→F16 conversion at the DAC entry, from pre-DAC upsample output.
- One F16→F32 conversion at the DAC waveform exit, for the existing external codec/PCM interface.
- Additional F16↔F32 conversions are permitted only at documented F32 matmul boundaries. Count and report every such conversion; no accidental mixed-type promotion.

## Pinned-source audit: required changes

### Regular convolution
- Qwen uses `qwen_causal_conv1d` → `ggml_conv_2d_direct`.
- Pinned GGML CPU `ggml_compute_forward_conv_2d_impl` currently hardcodes F32 source activation reads, F32 im2col scratch, F32 GEMM output, and F32 destination writes.
- Implement/enable an actual F16 convolution path: F16 activation reads, F16 im2col workspace, F16 convolution output storage and correct F16 bias handling.
- Its internal contraction currently calls `ggml_call_mul_mat(kernel_type, GGML_TYPE_F32, ...)`. The contraction/accumulator may remain F32 as a matmul implementation detail for this phase, but the convolution tensor interfaces and storage must be F16. Report the actual accumulator precision honestly; do not claim F16 accumulation for Conv2D if the contraction is F32.
- Do not silently leave the entire convolution graph F32 simply because the current implementation uses an F32 contraction. Adapt the convolution kernel/interface so its inputs and outputs are F16 and make the F32 contraction boundary explicit.

### ConvTranspose1d
- Qwen `qwen_causal_trans_conv1d` uses `ggml_mul_mat` → `ggml_col2im_1d` → trim → bias add.
- Keep `ggml_mul_mat` unchanged in F32.
- Explicitly convert its result to F16 before F16 col2im and subsequent convolution-side tensors; make col2im output and carry/state F16. Its current F32 accumulator must be treated as part of the existing F32 matmul/col2im contraction only if the implementation genuinely requires it; report this clearly and keep the exposed col2im output/storage F16. Do not silently change matmul.
- Bias add after col2im must use F16 bias and F16 output.

### SnakeBeta and elementwise ops
- Current DAC SnakeBeta stores folded `exp(alpha)` and `1/(exp(beta)+eps)` parameters as F32.
- Store these parameter tensors as F16. Keep activation inputs and outputs F16.
- Implement explicit F16-facing SnakeBeta behavior. If the existing fused implementation internally evaluates transcendental/intermediate arithmetic in F32, document that exact internal behavior; do not conflate this with the separately permitted F32 matmul. Avoid F32 parameter tensors or F32 activation/output buffers.
- Generic CPU unary/binary F16 templates may promote values to float internally. Verify and report; where required for the intended convolution-path F16 semantics, add a dedicated implementation or explicit rounding behavior. Do not claim hardware/native F16 arithmetic without proof.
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
- no unplanned F32 convolution activation/bias/parameter/scratch/state tensor;
- exactly one DAC-entry F32→F16 conversion and one DAC-exit F16→F32 conversion, plus only explicitly documented matmul-boundary conversions;
- both offline and streaming paths pass the same assertions.

Then run native tests, streaming and non-streaming synthesis, NaN/Inf/clipping checks, deterministic repeatability and audio-quality comparison. Only after successful compile and static/runtime proof, launch Voice CI for this branch. Performance comparison against accepted B: 10 runs, 4 CPU threads, identical model/text/voice/seed/sampling/diagnostics/playback settings; record RTF, first chunk, DAC/Codec timing, memory/traffic, playback integrity and quality.

## Prohibited shortcuts
- Leaving convolution activation/weight/bias/output storage F32 just because its implementation currently routes through F32 GEMM.
- Calling the whole DAC "F16" while hiding F32 convolution interfaces.
- Claiming F16 accumulation where actual kernel accumulates in F32.
- Unplanned F32 tensors outside explicit matmul regions and outer boundaries.
- Modifying accepted B checkpoint branch.


## Separate experiment proposal — SnakeBeta precision modes

SnakeBeta must not be forced into one precision choice as part of the initial F16 convolution-path conversion. Keep it independently switchable so its numerical and performance effects can be measured without conflating them with convolution changes.

### Modes
- **F32 Reference:** preserve the existing F32 SnakeBeta parameter representation and F32 reference computation behavior. Explicitly document any F16 input/output boundary imposed by the surrounding convolution path.
- **F16 Variant:** use F16 SnakeBeta parameter storage and F16 activation/output storage. Record the actual internal arithmetic and transcendental implementation; do not assume that F16 storage means F16 arithmetic.

### Required comparison
- Make the selected SnakeBeta mode visible in runtime diagnostics and include it in each synthesis/run record.
- Log parameter type, input type, output type, internal compute/intermediate precision, kernel/backend route and any conversions.
- Compare F32 Reference and F16 Variant using identical model, text, voice, seed, sampling, CPU-thread and playback settings.
- Measure synthesis RTF, first-chunk latency, SnakeBeta/DAC timing, memory/traffic, NaN/Inf/clipping, deterministic repeatability and audio quality.
- Keep both modes available until results establish whether the F16 variant is acceptable. Do not silently replace the F32 reference or declare F16 preferable without measurements.

This SnakeBeta comparison is a separate experimental axis from the staged matmul work. It must be possible to compare:
1. F16 convolution storage/interfaces with the existing F32 matmul path and F32 SnakeBeta reference;
2. the same path with the F16 SnakeBeta variant;
3. later matmul-path changes independently, without losing either SnakeBeta reference result.
