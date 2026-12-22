# DAC C — strict full-F16 arithmetic and storage

Status: source audit completed; implementation not started. This contract reflects the user's explicit requirement: the DAC must perform its operations and accumulations in F16, not merely store tensors in F16.

## Immutable base and pinned sources
- BRAT base: `83933af97dfc08cbf531f17e2226d507cbb2df2f` (accepted B, after the old-symbol CI fix).
- Isolated branch: `optimization/dac-f16-full-v2-2026-12-23`.
- Qwen: `ServeurpersoCom/qwentts.cpp@f7e9ad57e01b2fb6a3f55785d683e09a19cc0153`.
- GGML gitlink: `ServeurpersoCom/ggml@9b044a1dabb929ba14444fab3fdff5ddebe067ee`.

## Hard precision contract
Inside DAC, all tensor storage, inputs, outputs, scratch, parameters, state, and arithmetic accumulation must be F16. No internal F32 tensor, F32 accumulator, F32 scratch, F32 bias, F32 SnakeBeta parameter, or F32 streaming state is acceptable.

Only two explicit boundary conversions are permitted:
1. F32 upsample output → F16 once as DAC input.
2. F16 DAC waveform → F32 once after DAC output, for the existing external codec/PCM API.

Do not label an implementation "full F16" if any DAC op accumulates in F32, even when its output is stored as F16. If a required F16 arithmetic kernel cannot be implemented and validated, stop and report the exact blocker; do not silently fall back.

## Pinned-source audit: confirmed blockers

### Regular convolution
- Qwen uses `qwen_causal_conv1d` → `ggml_conv_2d_direct`.
- GGML CPU `ggml_compute_forward_conv_2d_impl` currently hardcodes F32 source activation reads, F32 im2col scratch, F32 GEMM output, and F32 destination writes.
- Its GEMM calls `ggml_call_mul_mat(kernel_type, GGML_TYPE_F32, ...)`; the destination graph constructor currently produces F32.
- Required: true F16 activation im2col, F16 scratch and output, plus a genuine F16-accumulating matrix kernel. Bias add must remain F16 arithmetic and F16 output.

### ConvTranspose1d
- Qwen `qwen_causal_trans_conv1d` uses `ggml_mul_mat` → `ggml_col2im_1d` → trim → bias add.
- CPU F16 `mul_mat` type traits set `vec_dot_type=GGML_TYPE_F32` and use `ggml_vec_dot_f16_f32`; the graph output is F32. This is not acceptable.
- Existing `col2im_1d` has an explicit F32 accumulator even when input/output element type is F16.
- Required: a dedicated true F16-accumulating ConvTranspose contraction and F16 col2im accumulation/output; no F32 intermediate matrix or carry.

### SnakeBeta and elementwise ops
- Current DAC SnakeBeta stores folded `exp(alpha)` and `1/(exp(beta)+eps)` as F32 tensors.
- Fused Snake reads F32 parameters and converts F16 activation values to float, computes `sinf`/products in float, then casts output back.
- Generic CPU unary/binary F16 templates use float conversion for operation evaluation, then cast back to F16. F16 storage does not prove F16 arithmetic.
- Required: F16 alpha/beta-derived parameters, dedicated F16 arithmetic implementation for SnakeBeta and any required add/mul/sin/square operations. Explicitly define F16 rounding points and verify compiler does not promote accumulation to F32.

### Graph and streaming
- `dac_decoder_forward` and `dac_decoder_forward_stream` must both be converted.
- Convert DAC entry/exit boundaries exactly once.
- Convert all convolution weights and biases; all SnakeBeta parameter tensors; all activation/intermediate/residual tensors; ConvTranspose columns and col2im buffers; all DAC streaming carries/context tensors.
- DAC stream state includes `pre`, four transposed-convolution carries, twelve residual-unit conv1 contexts, and `post`.
- Reset/zeroing must use actual tensor byte size/type, not `sizeof(float)`. Snapshot/restore and per-set views must preserve F16 bytes and layout.
- Pre-DAC quantizer, pre_conv, transformer and upsample stages remain unchanged.

## Instrumentation and acceptance
For every DAC op, report and assert:
- op and tensor shapes;
- all source, weight, bias, parameter, output, scratch and state types;
- actual backend/kernel route;
- accumulator precision (must be F16);
- conversion count and converted bytes.

Hard assertions:
- zero internal F32 DAC tensors/configuration/scratch/state;
- zero F32 DAC accumulators;
- exactly one F32→F16 conversion at DAC entry and one F16→F32 conversion at DAC exit;
- no hidden F32 GEMM or col2im intermediate;
- both offline and streaming paths pass the same assertions.

Then run native unit/smoke tests, streaming and non-streaming synthesis, NaN/Inf/clipping checks, deterministic repeatability and audio-quality comparison. Only after a successful local/CI compile and static/runtime proof, launch Voice CI for this branch. Performance comparison against accepted B: 10 runs, 4 CPU threads, identical model/text/voice/seed/sampling/diagnostics/playback settings; record RTF, first chunk, DAC/Codec timing, memory/traffic, playback integrity and quality.

## Prohibited shortcuts
- F16 storage with F32 accumulation.
- F16 graph casts around F32 kernels.
- F32 bias/parameters/activation/scratch/state hidden behind F16 output tensors.
- claiming success based on source declarations without runtime proof.
- modifying the accepted B checkpoint branch.
