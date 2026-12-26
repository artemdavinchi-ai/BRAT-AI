# GEMM / EMLL — BRAT workload mapping checkpoint

Дата: 2026-12-26  
Статус: pinned graph mapped at source level; actual GGUF per-tensor dtypes and on-device timings still required. Runtime code unchanged.

## Pinned source and model configuration

BRAT's current Qwen source pin:
- qwentts.cpp: `f7e9ad57e01b2fb6a3f55785d683e09a19cc0153`
- GGML submodule: `9b044a1dabb929ba14444fab3fdff5ddebe067ee`
- BRAT build: `GGML_CPU=ON`, `GGML_OPENMP=OFF`, `GGML_CPU_KLEIDIAI=ON`.

The Qwen3-TTS 0.6B CustomVoice configuration gives:
- Talker: hidden 1024, FFN 3072, 28 layers, 16 Q heads / 8 KV heads, head dim 128, code vocab 3072.
- Code Predictor: hidden 1024, FFN 3072, 5 layers, 16 Q heads / 8 KV heads, head dim 128.
- 16 code groups total: one Talker-produced code plus 15 Code Predictor passes.

Sources:
- Qwen official model config: https://huggingface.co/Qwen/Qwen3-TTS-12Hz-0.6B-CustomVoice/blob/84120d3482174bce7756cd4bed7a78a57286cbc6/config.json
- qwentts.cpp pinned Talker weights/graph: https://github.com/ServeurpersoCom/qwentts.cpp/blob/f7e9ad57e01b2fb6a3f55785d683e09a19cc0153/src/talker-weights.h
- pinned Code Predictor graph: https://github.com/ServeurpersoCom/qwentts.cpp/blob/f7e9ad57e01b2fb6a3f55785d683e09a19cc0153/src/code-predictor-forward.h
- pinned Talker graph: https://github.com/ServeurpersoCom/qwentts.cpp/blob/f7e9ad57e01b2fb6a3f55785d683e09a19cc0153/src/talker-forward.h

## Actual GEMM workload classes from the pinned graph

All dimensions below are GGML logical dimensions; input column count varies with context length or active batch width.

### Talker, per layer (28 layers)

- Q/K/V projection: fused `[1024, 4096] × [1024, T]` when Q/K/V types match; otherwise separate Q `[1024, 2048]`, K `[1024, 1024]`, V `[1024, 1024]` projections. The fused projection is conditional on matching source types.
- Attention output projection: `[1024, 1024] × [1024, T]`.
- Gate projection: `[1024, 3072] × [1024, T]`.
- Up projection: `[1024, 3072] × [1024, T]`.
- Down projection: `[3072, 1024] × [3072, T]`.

Talker prefill uses variable prompt length `T_ctx`. Autoregressive decode uses one token per active slot, batched over `N_dec` slots. Therefore the hot decode projections use `T=1, N=N_dec` in the graph's batched representation.

Talker codec head: `[1024, 3072] × [1024, T]` for prefill, and `[1024, 3072] × [1024, N_dec]` for batched decode.

### Code Predictor, per layer (5 layers × 15 passes per generated frame)

The graph unrolls 15 passes per audio frame:
- first pass: `T=2` (Talker hidden + codebook-0 embedding);
- next 14 passes: `T=1`;
- all passes are batched over active width `N`, so the projection input column count is `T*N`.

Projection shapes match the 1024/3072 hidden/FFN dimensions:
- Q/K/V: fused `[1024, 4096] × [1024, T*N]` when source types match, otherwise separate Q/K/V projections;
- O: `[1024, 1024] × [1024, T*N]`;
- Gate and Up: each `[1024, 3072] × [1024, T*N]`;
- Down: `[3072, 1024] × [3072, T*N]`.

Each pass ends with a codebook-specific LM head `[1024, 2048] × [1024, N]`. A small-to-MTP projection may exist in other model sizes; for the 0.6B CustomVoice config the Talker and predictor hidden sizes match, so the pinned code comments describe this as the Identity case.

### Attention matmuls are a separate workload class

When the manual F32 attention path is selected, the graph also uses attention score and value matmuls with sequence-length-dependent, multi-head/batched shapes. These are not the same workload as the large linear projections. The CPU path can use the manual F32 chain; do not assume the flash-attention branch is active on the POCO CPU backend. Any EMLL adapter must either support the actual batched/strided attention shapes or leave them on GGML.

## Critical dtype compatibility gate

EMLL upstream advertises ARM64 GEMM for FP32, FP16, and int8; its int8 path is integer accumulation. It does not advertise GGML Q4_K/Q5_K/Q6_K block-quantized GEMM.

Source: https://github.com/netease-youdao/EMLL

The pinned qwentts.cpp loader creates each loaded weight tensor using the original GGUF tensor type (`ggml_new_tensor(..., src->type, ...)`); it does not globally convert linear weights to F32. BRAT's installed voice model is Q4_K_M. Therefore **we must not assume EMLL can directly replace the dominant projection matmuls**. The actual GGUF type of every projection tensor must be dumped from the exact installed model before implementation.

Possible paths, to evaluate only after the dtype inventory:
1. If meaningful hot projection weights are already F16/F32, benchmark only those supported tensors with EMLL and leave quantized tensors on GGML.
2. If the hot weights are Q4_K/Q5_K/Q6_K, test whether a one-time dequantized shadow copy to FP16/F32 could ever pay for itself. Include model-load time and memory footprint; do not silently dequantize per inference call.
3. Do not treat EMLL int8 as a drop-in for Q4_K_M. Any conversion/quantization route needs a separate accuracy and voice-quality gate.

## Layout bridge

The transpose identity discussed in chat remains only a layout/addressing hypothesis: use the original buffers with swapped operand interpretation and dimensions, without physically transposing them, if EMLL's input-order flags and leading dimensions allow it. Validate against a scalar/reference implementation for non-square M/N/K, tails, beta=0/1, and actual strides. This is not a speedup by itself.

## Next actions — no runtime patch yet

1. Add an opt-in diagnostic that prints the exact GGUF type and dimensions for Talker and Code Predictor projection tensors from the exact installed Q4_K_M model. Do not dump weights.
2. Use that inventory to select only EMLL-compatible hot shapes. If the main projection weights are quantized, quantify the one-time shadow-copy RAM/load cost before writing an adapter.
3. Build an isolated Android ARM64 benchmark comparing pinned GGML F32/compatible path and EMLL serial-only mode on the exact selected shapes. No OpenMP pool nested inside the existing four-thread GGML runtime.
4. Verify numerical error and output layout first; then benchmark repeated runs and full-session app RTF. Reject any path that regresses overall RTF.
5. Keep MUL_MAT as a separate later workstream; this checkpoint is GEMM/EMLL only.

## Current conclusion

The graph shape map is now concrete enough to design the workload harness, but the dtype gate is unresolved. EMLL is a plausible FP32/FP16/int8 GEMM candidate, **not yet a viable direct replacement for the Q4_K_M projection path**. No BRAT runtime source or CMake was changed in this checkpoint.
