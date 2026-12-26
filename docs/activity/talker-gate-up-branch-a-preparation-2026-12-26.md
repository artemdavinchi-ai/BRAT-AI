# Talker Gate-Up — Branch A preparation passport

**Date:** 2026-12-26  
**Branch:** `optimization/talker-gate-up-a-2026-12-26`  
**Base:** frozen legacy DAC F32 source commit `83933af97dfc08cbf531f17e2226d507cbb2df2f`  
**Pinned upstream:** `ServeurpersoCom/qwentts.cpp@f7e9ad57e01b2fb6a3f55785d683e09a19cc0153`  
**Status:** preparation only; no source implementation or benchmark change has been made.

## 1. Branch A definition

Branch A is the packed Gate-Up projection approach:

1. Load Gate and Up projection weights into one packed tensor, preserving their original row order and bytes.
2. Replace the two Talker projection `MUL_MAT` nodes with one combined `MUL_MAT`.
3. Split the combined projection output into Gate and Up views.
4. Keep the existing `ggml_swiglu_split` operation unchanged.
5. Keep all other model, runtime, CPU-thread, sampling and playback behavior unchanged.

This is not Branch B's fused Gate-Up-plus-SwiGLU computation and is not a custom CPU kernel.

## 2. Verified upstream architecture at the exact pinned revision

Source files inspected at the pinned upstream commit:

- `src/talker-weights.h`
- `src/talker-forward.h`
- `src/gguf-weights.h`
- `src/pipeline-tts.cpp`

The Talker MLP weight structure currently stores three independent pointers: `gate_proj_w`, `up_proj_w`, and `down_proj_w`. The loader reads the per-layer GGUF tensors:

- `talker.blk.{layer}.ffn_gate.weight`
- `talker.blk.{layer}.ffn_up.weight`
- `talker.blk.{layer}.ffn_down.weight`

The documented GGML matrix layout is `ne[0]=input/hidden`, `ne[1]=output/intermediate`. The Gate and Up weights are therefore expected to share the input dimension and have the same output/intermediate dimension. Actual tensor types and dimensions must still be read from the exact runtime GGUF; do not assume every layer has the same quantization type merely from the model label Q4_K_M.

The current graph has two corresponding MLP call sites:

- prefill path: separate Gate `ggml_mul_mat`, separate Up `ggml_mul_mat`, then `ggml_swiglu_split`;
- batched decode path: the same three-operation sequence.

Both call sites must be changed consistently. The following down projection consumes the SwiGLU result and remains unchanged.

The upstream source comments that CUDA can fuse the adjacent Gate/Up/GLU sequence through `ggml_cuda_should_fuse_mul_mat`. BRAT's Android CMake configuration selects GGML CPU, enables KleidiAI, and disables CUDA/Vulkan. The CUDA comment is therefore not evidence that the current POCO CPU path already receives that fusion.

## 3. Existing loader pattern available for reuse

The pinned `src/gguf-weights.h` already contains `gf_load_qkv_fused`, which provides a local precedent for packing compatible projection matrices:

- verifies that source tensors exist;
- requires equal `ne[0]` and matching tensor types;
- creates a larger tensor with the same inner dimension and summed output rows;
- computes byte ranges using `ggml_row_size`;
- queues each original GGUF data range into the correct offset in the packed destination through `WeightCtx.pending`.

Gate-Up can follow this pattern, but it must have its own validation and logging. In particular, verify source byte sizes, row alignment, packed offsets, output-row ordering, tensor ownership/lifetime and fallback behavior. If Gate and Up types or dimensions are incompatible, preserve the original separate-load path rather than forcing an invalid pack.

## 4. Graph transformation to validate

For a combined weight tensor with shape `[hidden, 2 * intermediate]`, the combined projection should produce the same two logical blocks as the original Gate and Up projections. The output must then be split into two views of shape `[intermediate, T]` (or the corresponding batched decode shape), with the Up view offset by exactly `intermediate * sizeof(output element)` bytes along the output dimension.

Do not hardcode a token/batch width. Derive the view dimensions from the actual graph input (including prefill and batched decode) and verify GGML strides/offsets against the pinned API. The previous Gate-Up attempt was disabled after Talker decode failures in long synthesis; that history is a stability warning, not proof of the root cause. No old failure archaeology is required for this preparation pass.

## 5. Diagnostic gap to close before performance testing

The current BRAT diagnostic CMake patch instruments codec/DAC stage 4 operations; it does not yet provide a complete Talker MLP operation breakdown. Before interpreting Branch A performance, extend the existing journal with low-overhead Talker coverage:

- Gate and Up separate/combined projection operation counts, shapes, tensor types and selected backend/kernel route;
- projection timing and SwiGLU timing, plus Talker layer/stage totals;
- loader packing success/fallback reason and per-layer type/shape compatibility;
- a marker proving the packed projection actually executed in both prefill and decode paths;
- downstream Talker total, CodePredictor/codec timing, PCM counters and end-to-end RTF.

Keep numeric counters/timers cheap during computation and defer formatting/serialization to the final-only dump. FULL and SUMMARY must observe the same compute path. Any expensive tensor-value/error scan belongs in a dedicated correctness-validation run, not the performance hot path.

## 6. Validation gates before any speed claim

1. **Loader:** all layers report valid source and packed dimensions/types; no truncated rows, overlap, misalignment or silent fallback.
2. **Graph:** both prefill and decode use one combined projection; output views have correct shape, stride and byte offset; down projection and residual path remain unchanged.
3. **Numerics:** compare baseline and packed-path Gate, Up and post-SwiGLU tensors for deterministic identical inputs. Record max/mean absolute error, relative error, NaN/Inf counts and shape/layout. Test more than one token position and the batched decode shape.
4. **Speech:** fixed-seed synthesis completes; PCM has no NaN/Inf or missing chunks; listen for intelligibility, phoneme/articulation changes, distortion and unnatural pauses.
5. **Stability:** normal and long synthesis complete repeatedly without Talker decode failure, crash, hang or corrupted output.
6. **Performance:** only after gates 1–5 pass, compare repeated on-device runs against the frozen clean F32 baseline at 4 threads, with matched FULL/SUMMARY mode, input, seed, speaker and thermal conditions. Compare local projection timings and the complete end-to-end result.

## 7. First implementation sequence

1. Confirm this branch remains based on the frozen F32 source commit; do not branch from the Config A/F16 experiment.
2. Add a dedicated, idempotent CMake source transformation for the pinned Talker loader and graph. Keep it separate from the codec/DAC diagnostic patch.
3. Add a Gate-Up loader helper modeled on `gf_load_qkv_fused`, with strict shape/type/byte validation and a safe separate-weight fallback.
4. Add packed-weight storage to `TalkerMLP`; preserve original pointers only if required for a controlled fallback/debug comparison.
5. Replace the Gate/Up graph pair in both prefill and batched decode with one combined projection and two output views; retain `ggml_swiglu_split`.
6. Add graph and loader proof markers plus the minimal Talker journal coverage.
7. Add loader/shape tests where feasible, build and inspect the generated pinned source before issuing an APK.
8. Run correctness and audio validation first; only then run the controlled phone performance series.

## 8. Source references

- Pinned Talker weights loader: https://github.com/ServeurpersoCom/qwentts.cpp/blob/f7e9ad57e01b2fb6a3f55785d683e09a19cc0153/src/talker-weights.h
- Pinned Talker graph: https://github.com/ServeurpersoCom/qwentts.cpp/blob/f7e9ad57e01b2fb6a3f55785d683e09a19cc0153/src/talker-forward.h
- Pinned GGUF loader and QKV packing precedent: https://github.com/ServeurpersoCom/qwentts.cpp/blob/f7e9ad57e01b2fb6a3f55785d683e09a19cc0153/src/gguf-weights.h
- Pinned pipeline/load lifecycle: https://github.com/ServeurpersoCom/qwentts.cpp/blob/f7e9ad57e01b2fb6a3f55785d683e09a19cc0153/src/pipeline-tts.cpp
- Upstream architecture and GGML tensor-layout notes: https://github.com/ServeurpersoCom/qwentts.cpp/blob/master/docs/ARCHITECTURE.md

## 9. Current status

- Branch A preparation branch created from the frozen F32 source commit.
- Pinned upstream loader and both Talker graph call sites inspected.
- Existing QKV packing helper identified as the implementation pattern to adapt.
- Diagnostic coverage gap identified: current operation profiler is codec/DAC-scoped.
- No implementation, APK build, on-device validation or performance result exists yet.
