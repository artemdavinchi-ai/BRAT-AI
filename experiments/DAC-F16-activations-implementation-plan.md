# DAC C — F16 activations/intermediates: implementation map

Status: **implementation branch opened; source mapping completed; no F16-activation code change has been committed yet.**

Base checkpoint: `83933af97dfc08cbf531f17e2226d507cbb2df2f`
Control: DAC B = F16 convolution weights, F32 activations, F32 accumulation/output where required, 4 CPU threads.

## Runtime graph boundary

The codec pipeline before DAC remains F32:
`quantizer → pre_conv → transformer → upsample → DAC`.

The input to DAC is `[T, 1024]` F32 from the upsample stage. DAC C should cast at DAC entry to F16, keep eligible internal activation/intermediate tensors F16, and cast the final waveform tensor back to F32 before the codec orchestration layer reads it into `std::vector<float>` / PCM output.

Do not convert the preceding quantizer, pre-convolution, transformer or ConvNeXt upsample stage as part of this DAC-only experiment.

## DAC operation map

- Entry `conv_pre`: F16 activation × F16 weights; F32 bias; F16 result.
- Each of 4 blocks: SnakeBeta in F16; ConvTranspose1d input F16 and F16 permuted weights; F32 matmul accumulation/result followed by an explicit cast to F16 before F16 `col2im_1d); F32 bias added into F16 result.
- Each of 12 residual units: F16 skip; SnakeBeta F16; `conv1` and `conv2` F16 activation × F16 weights with F32 accumulation and F16 outputs; residual add remains F16.
- Post SnakeBeta remains F16.
- Final `conv_post`: F16 activation × F16 weights, F32 accumulation, F16 internal result; explicit cast to F32 at DAC output boundary.

Bias tensors and SnakeBeta parameter tensors remain stored as F32. Their arithmetic may read F32 parameters and write F16 activation results. Accumulation must remain F32; do not convert accumulators to F16.

## Required native changes

### 1. GGML CPU CONV_2D path
The pinned CPU `ggml_compute_forward_conv_2d_impl` currently reads the activation source as `float*`, builds F32 im2col patches, calls matmul with F32 patch input, and writes F32 output. `ggml_conv_2d_direct` creates output with the activation input's type, so merely passing F16 activation tensors is unsafe with the current CPU implementation.

Add an explicit F16-activation path:
- Read F16 source elements and gather F16 im2col patches.
- Call the matmul kernel with F16 weights and F16 im2col input.
- Keep GEMM output/accumulation F32.
- Convert/store each completed output element to F16.
- Calculate scratch offsets and per-patch sizes using `ggml_type_size(src->type)`; retain F32 space for GEMM output.
- Keep the existing F32 activation path unchanged.
- Add assertions and a runtime marker for the actual F16×F16→F32-accumulate route.

### 2. ConvTranspose1d path
`ggml_mul_mat` returns F32 output. Explicitly cast the column matrix to F16 before `ggml_col2im_1d`, which has an F16 input path. Keep the matmul accumulation F32. Apply this to both one-shot and streaming helpers in `causal-trans-conv.h`.

### 3. DAC graph
In both `dac_decoder_forward` and `dac_decoder_forward_stream`:
- Cast the incoming upsample output from F32 to F16 at the DAC boundary.
- Keep all eligible internal activations/results F16.
- Cast the final DAC output back to F32 before returning it to `pipeline-codec.cpp`.

Binary ops support mixed F16 activation + F32 parameter/bias inputs with F16 output in the inspected GGML CPU implementation; unary ops also have F16 paths. Verify this against the exact nested GGML submodule revision used by the pinned qwentts commit before relying on it.

### 4. Streaming state and reset
Only DAC streaming contexts become F16:
- `stream_dac.pre`
- 4 transposed-convolution carries
- 12 residual-unit conv1 contexts
- `stream_dac.post`

Keep `stream_pre_conv`, upsample contexts, transformer KV and other non-DAC state F32.

The current stream reset routine uploads `n * sizeof(float)` zero bytes to every state tensor. Once DAC state tensors are F16, replace this with byte-count/type-safe zeroing using each tensor's actual `ggml_nbytes`/type size. Snapshot tensors are duplicated from source tensor types and copied device-to-device, so confirm shape/type pairing remains correct after the mixed state change.

### 5. Runtime proof
Extend the DAC trace so it reports every relevant op's name, shape, input/weight/bias types, output type, actual backend/kernel route, and accumulation type. Do not infer the accumulator type from the output type. Specifically verify:
- all 26 regular DAC convolutions use F16 activation and F16 weights;
- all 4 ConvTranspose1d matmul/col2im paths receive F16 activations/weights/columns as intended;
- F32 accumulation is retained;
- no hidden F32 activation fallback remains inside DAC;
- output boundary is F32;
- streaming state tensors and reset/snapshot paths use the correct F16 byte widths.

## Test sequence
1. Add native implementation and instrumentation on this branch only.
2. Build the exact commit in Voice CI; do not install an unverified artifact.
3. Smoke-test model load and one synthesis; check all F16/F32 assertions.
4. Run 10 controlled syntheses at 4 threads, preserving model, text, voice, seed, sampling, diagnostics mode, affinity and playback settings from B.
5. Check RTF, first chunk, DAC/Codec timing, memory/scratch traffic where measurable, playback integrity, and output waveform quality.
6. Compare directly against the B experiment record. Reject or revise C if conversion overhead cancels the memory/compute benefit, any F32 activation fallback remains, or audio quality regresses.

## Important boundaries
- This is DAC activation/intermediate precision only. Do not change the pre-DAC upsample stage or LLM/Talker path.
- Do not change CPU affinity or thread policy.
- Do not reintroduce the rejected ARM F16×F32 custom path or UI toggle.
- Do not change the B checkpoint.
