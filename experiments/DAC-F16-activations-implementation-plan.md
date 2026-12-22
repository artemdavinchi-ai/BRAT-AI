# DAC C — Full F16 DAC precision

Status: implementation contract updated to the user's explicit requirement. No code change committed yet.

## Goal: no F32 tensors/configuration inside DAC

The entire DAC convolution pipeline must use F16 storage and F16 tensor interfaces:
- DAC input activation at the DAC boundary;
- all regular and transposed convolution weights;
- all activation tensors and intermediate feature maps;
- all convolution biases;
- SnakeBeta alpha/beta parameters and their activation-side arithmetic inputs;
- residual/skip tensors and add results;
- ConvTranspose columns and col2im buffers;
- all DAC streaming carry/context tensors;
- temporary convolution/im2col buffers where they represent activation data.

There must be no F32 bias/config tensor, F32 activation fallback, F32 intermediate feature map, or F32 state tensor inside the DAC graph. Convert the final waveform to F32 only once at the DAC output boundary because the existing codec/PCM interface outside DAC consumes float.

## Arithmetic precision is a separate axis

Do not silently conflate storage/interface precision with accumulator precision.
- All persistent and transient DAC tensors/buffers listed above must be F16.
- First inspect whether the pinned GGML CPU backend supports genuine F16 accumulation for each relevant operation and whether that is numerically safe.
- If the backend necessarily accumulates in F32, document it as an internal arithmetic implementation detail, not as an F32 DAC tensor/configuration. Do not claim "all arithmetic is F16" unless the kernel really accumulates in F16.
- The user explicitly requests no compromises in DAC tensor/configuration precision. If F16 accumulation is not supported or is unsafe, stop and report the exact limitation rather than silently retaining F32 biases or activations.

## Required implementation work

1. **Regular CONV_2D:** implement F16 activation input, F16 weights, F16 bias, F16 im2col scratch and F16 output. Inspect and expose the actual GEMM accumulator type. Existing pinned CPU path hardcodes F32 activation reads and F32 im2col, so graph casts alone are insufficient.
2. **ConvTranspose1d:** F16 activation, F16 weights, F16 bias, F16 column/col2im storage and F16 output. Inspect the matmul accumulator independently; avoid hidden F32 tensor materialization.
3. **SnakeBeta:** convert alpha/beta parameter tensors and all activation-side tensors to F16. Verify operation kernels accept these types without converting parameters or full activation maps to F32 tensors.
4. **Residual path:** F16 skip, F16 conv outputs, F16 add outputs; no F32 residual buffers.
5. **Graph boundaries:** cast F32 upsample output to F16 once on DAC entry; convert final DAC waveform to F32 once on exit.
6. **Streaming:** update both one-shot and streaming graphs. All DAC stream carries and state tensors F16. Fix reset/zeroing byte counts to use each tensor's real byte size/type; verify snapshot/restore handles F16 state correctly.
7. **Scratch/workspace:** audit all per-thread and temporary buffers. Activation/im2col/columns must be F16. Only an internal accumulator register/workspace may remain F32 if the exact kernel requires it; no hidden F32 activation workspace.
8. **Instrumentation:** report for every DAC op: input, weights, bias, parameters, output, scratch and state types; actual kernel/backend; accumulator precision separately; conversion count and bytes. Assert that no F32 DAC tensor/configuration appears except the single external waveform boundary.
9. **Quality and correctness:** run load, streaming and non-streaming synthesis tests; compare waveform/audio quality, NaNs/Infs, clipping and deterministic repeatability.

## Acceptance criteria

- No F32 bias, parameter, activation, intermediate, scratch activation buffer or streaming-state tensor inside DAC.
- Exactly one F32 input conversion at DAC entry and one F32 output conversion at DAC exit.
- All DAC tensor/configuration storage is F16, including biases and SnakeBeta parameters.
- Actual accumulator behavior is measured and reported honestly. If true F16 accumulation is unavailable, the result must be labelled "F16 DAC storage/interfaces with F32 internal accumulation", not "all arithmetic F16".
- Build and runtime instrumentation prove the above; no success inferred from source casts alone.
- Controlled performance comparison against accepted B checkpoint: 10 runs at 4 CPU threads with identical model, text, voice, seed, sampling, diagnostics and playback settings. Evaluate RTF, first chunk, DAC/Codec timing, memory/traffic, playback and audio quality.

## Scope
Only DAC is changed. Pre-DAC quantizer, pre-conv, transformer and upsample stages remain as-is. The output F32 conversion is outside DAC. Do not change CPU thread policy or revive the removed ARM custom path/UI toggle.
