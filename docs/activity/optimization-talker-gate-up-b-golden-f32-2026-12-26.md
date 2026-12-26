# Development activity: Talker Group B — Gate-Up + SwiGLU backend fusion

Status: paired ARM Q4_K implementation committed; compile, numerical, device activation, audio quality and performance validation pending. No performance claim is made.

## Branch and baseline

- Branch: `optimization/talker-gate-up-b-golden-f32-2026-12-26`
- Clean golden F32 base: `78fd4dbc32362285a06e9f43ac4b229369c0423e`
- Pinned Qwen source: `ServeurpersoCom/qwentts.cpp@f7e9ad57e01b2fb6a3f55785d683e09a19cc0153`
- Pinned GGML submodule: `ServeurpersoCom/ggml@9b044a1dabb929ba14444fab3fdff5ddebe067ee`
- Group A's packed Gate-Up patch is deliberately absent from this branch.
- The permanent FULL/SUMMARY diagnostic journal and final synthesis dump were ported from the Group A golden-F32 branch as infrastructure only. The obsolete ARM F16xF32 runtime switch/patch was not carried forward.
- App version metadata: versionCode 1152, versionName 0.3.5.11.2.

## Group B objective

Move Gate-Up + `SiLU(Gate) × Up` fusion deeper into the GGML CPU backend, avoiding full intermediate Gate and Up result tensors while preserving the existing optimized matrix-multiplication implementation. This is a backend/epilogue integration experiment, not permission to replace the general matmul path with a bespoke dot-product kernel (reserved Group C).

## Source audit

At the pinned Qwen revision, both prefill and decode in `src/talker-forward.h` build the same logical sequence:

1. `ggml_mul_mat(gate_proj_w, h2)`
2. `ggml_mul_mat(up_proj_w, h2)`
3. `ggml_swiglu_split(gate, up)`

The two projections use separate weight tensors. Group A's packed weight/projection path is not part of this branch.

At the pinned GGML revision:

- CPU matmul dispatch in `src/ggml-cpu/ggml-cpu.c` enters `ggml_compute_forward_mul_mat`, with tiled dispatch first and the existing `type_traits_cpu[src0->type].vec_dot` / `vec_dot_type` path for the generic implementation.
- The GLU op is separately dispatched from `ggml-cpu.c` to `ggml_compute_forward_glu` in `src/ggml-cpu/ops.cpp`.
- The current SwiGLU CPU implementation reads both complete source tensors and writes the result tensor. Merely changing the graph label or replacing the final GLU node cannot remove the two matmul output allocations.

## Implementation constraints / design gate

A valid Group B implementation must:

- Keep the existing optimized matmul dot-product/type-trait path; do not introduce a separate handwritten matrix multiply.
- Fuse the SwiGLU epilogue into the backend's matmul execution/scheduling so Gate and Up are consumed tilewise and only the final SwiGLU result is retained.
- Avoid allocating complete Gate and Up activation tensors.
- Preserve the original separate Gate and Up weights and exact model precision/quantization.
- Cover both prefill and batched decode graphs.
- Emit explicit activation markers for the fused backend path and explicit reasons for any fallback. A fallback must never be reported as a successful fused run.
- Keep a correctness/reference path for numerical comparison against the unfused graph.
- Preserve FULL/SUMMARY journal selection and the final dump at the end of synthesis.

If the backend cannot expose a safe epilogue hook without replacing the optimized matmul executor with a new specialized kernel, stop and document the blocker rather than silently crossing into Group C.

## Validation gates

1. Configure-time patch anchors must fail closed if pinned upstream source changes.
2. CI must compile native code and run JVM tests.
3. Compare fused output numerically against the unfused reference for representative prefill and decode shapes; reject NaN/Inf and shape/stride mismatches.
4. Verify explicit fused-path markers in both prefill and batched decode.
5. Installable signed APK, then 10 repeated on-device runs with identical text, voice, seed, sampling, thread count and diagnostic mode.
6. Compare TalkerDecode, per-frame time, CodePredictor, TTFA and total RTF against the clean F32 baseline. No performance claim until the repeated phone measurements support it.

## Scope exclusions

- No Group A packed Gate-Up loader/projection.
- No DAC, PCM, AudioTrack, SnakeBeta, precision, quantization or thread-count changes.
- No unrelated ARM experimental precision/kernel path; Group B's paired Q4_K extension is in scope.
- No Group C custom specialized kernel.
- No changes to model weights, sampling parameters, voice or playback behavior.


## 2026-12-26T05:27:48+03:00

- **Branch:** `optimization/talker-gate-up-b-golden-f32-2026-12-26`
- **Commit:** [`f493524`](https://github.com/artemdavinchi-ai/BRAT-AI/commit/f49352468857955dcd635c5c9cff8fc7db377506)
- **Author:** artemdavinchi-ai
- **Change:**

> ci(voice): enable Group B branch

- **Repository:** https://github.com/artemdavinchi-ai/BRAT-AI

## 2026-12-26T05:34:14+03:00

- **Branch:** `optimization/talker-gate-up-b-golden-f32-2026-12-26`
- **Commit:** [`cc392b9`](https://github.com/artemdavinchi-ai/BRAT-AI/commit/cc392b910b9cdf339e212a9a4da7fe51e2d3b4ca)
- **Author:** artemdavinchi-ai
- **Change:**

> Enable Talker Group B CPU SwiGLU fusion patch

- **Repository:** https://github.com/artemdavinchi-ai/BRAT-AI


## Group B implementation candidate — 2026-12-26

- Added `app/src/main/cpp/apply_qwen_talker_swiglu_fusion.cmake` and included it from the Android CMake entry point.
- The configure-time patch inserts a CPU graph-scheduler fusion for the consecutive `MUL_MAT(Gate)`, `MUL_MAT(Up)`, `GLU(SWIGLU)` subgraph.
- It validates graph use-count closure with `ggml_can_fuse_subgraph_ext`, shared input identity, F32 contiguous activation/output tensors, matching projection weight types/shapes, and the expected SwiGLU mode. Unsupported shapes fall back to the original graph.
- It reuses `type_traits_cpu[weight_type].vec_dot` and the matching `vec_dot_type` conversion. The shared input is quantized once, both projection dots are evaluated per output element, and SwiGLU writes directly to the final GLU tensor. Gate and Up result tensors are not written.
- The same graph sequence is used by Qwen Talker prefill and batched decode, so the scheduler hook covers both.
- Activation marker: `[BRAT_TALKER_GLU_FUSED]`.
- **Important implementation limitation:** this scheduler-level fused route calls the existing type-trait `vec_dot` kernels directly. It does not go through the ordinary `ggml_compute_forward_mul_mat_tiled` fast path or KleidiAI extra-backend dispatch. This is a deliberate first candidate to validate the fused epilogue and must be measured against the clean F32 base; it is not yet a performance win or proof that the 100–200 ms target is reachable.
- Numerical equivalence and on-device performance are not yet validated. CI compilation is the next gate; only the phone logs can establish activation and speed.

## 2026-12-26T05:35:42+03:00

- **Branch:** `optimization/talker-gate-up-b-golden-f32-2026-12-26`
- **Commit:** [`16dc3ba`](https://github.com/artemdavinchi-ai/BRAT-AI/commit/16dc3bab5091281d5fd4af891869955fbc4e8ed5)
- **Author:** artemdavinchi-ai
- **Change:**

> Harden Group B fusion scheduler patch

- **Repository:** https://github.com/artemdavinchi-ai/BRAT-AI

## 2026-12-26T05:36:32+03:00

- **Branch:** `optimization/talker-gate-up-b-golden-f32-2026-12-26`
- **Commit:** [`03422f4`](https://github.com/artemdavinchi-ai/BRAT-AI/commit/03422f496fd38ea61b8d3971c1b6259498885e46)
- **Author:** artemdavinchi-ai
- **Change:**

> Guard in-place aliasing in Group B fusion

- **Repository:** https://github.com/artemdavinchi-ai/BRAT-AI


## 2026-12-26 — candidate rejected before device testing

The first scheduler-level fusion candidate compiled in CI, but it is **not approved for device testing** and is not accepted as the Group B implementation.

Reason: it calculates each Gate/Up output row by directly calling the type-trait `vec_dot` in a scalar row loop. This bypasses the normal tiled MUL_MAT executor (and any extra backend dispatch), so it may discard the optimized matrix-multiplication path. It demonstrates an activation-fusion concept but does not meet the agreed Group B requirement to preserve the fast matmul implementation and fuse the epilogue into its block/tile execution.

The candidate is now disabled from the Android CMake build. Its source file is retained as historical experiment material only. The green CI run for commit `03422f496fd38ea61b8d3971c1b6259498885e46` proves that this candidate compiles and the configured JVM/build steps pass; it does not prove numerical equivalence, correct runtime activation, or a performance gain.

Next implementation gate: identify and integrate a backend-supported tile/epilogue mechanism that keeps the existing MUL_MAT executor, emits only the final SwiGLU output, and is shared by prefill and batched decode. If the pinned GGML backend exposes no suitable hook, document the blocker rather than silently replacing the matmul executor with a bespoke kernel. No phone APK test until this gate and numerical-equivalence checks pass.

## 2026-12-26T05:42:17+03:00

- **Branch:** `optimization/talker-gate-up-b-golden-f32-2026-12-26`
- **Commit:** [`140d3ef`](https://github.com/artemdavinchi-ai/BRAT-AI/commit/140d3ef5f24d8df3ae4900c1aa4b078101b52e5a)
- **Author:** artemdavinchi-ai
- **Change:**

> chore(voice): disable unvalidated Group B dot-loop candidate

- **Repository:** https://github.com/artemdavinchi-ai/BRAT-AI


## Pinned GGML backend finding — Group B integration point

The exact pinned GGML source was inspected at `ServeurpersoCom/ggml@9b044a1dabb929ba14444fab3fdff5ddebe067ee`:

- `ggml_cpu_try_fuse_ops()` is called by every graph worker before the normal node executor. Existing built-in patterns include RMS_NORM+MUL and the Snake activation chain; there is no existing MUL_MAT+MUL_MAT+SWIGLU epilogue pattern to simply enable.
- `ggml_compute_forward_mul_mat()` first delegates to `ggml_compute_forward_mul_mat_tiled()`; if that backend handles the node, it returns immediately. Otherwise it falls back to the generic vec_dot implementation.
- The tiled implementation is in `src/ggml-cpu/tiled/tiled.cpp`; its public interface accepts one MUL_MAT destination and owns the tile compute/write path. The current interface has no paired Gate/Up output or SwiGLU epilogue callback.
- The normal SwiGLU implementation in `ops.cpp` reads completed Gate and Up rows and writes the GLU output in a separate graph node.

Therefore, the scheduler-only hook cannot remove Gate/Up materialization while preserving the existing tiled matmul executor: it runs before the MUL_MAT node and does not have access to the tiled executor's internal accumulator/tile results. A true tilewise epilogue requires an explicit extension to the tiled backend (or another upstream backend hook that exposes the same capability). That integration point must be evaluated against the agreed Group B / Group C boundary before implementation; do not relabel a handwritten dot loop as Group B.

CI run `51885542779` is rebuilding the branch after the unvalidated candidate was disabled. This run is an infrastructure/build check only.


## 2026-12-26T05:49:00+03:00 — paired accumulator / single receiver contract

The implementation must fuse the complete Gate + Up + SwiGLU sequence into one CPU execution unit. It is not sufficient to run two independent matmul nodes and then call the old activation receiver twice or serially.

Required execution contract:

- Gate and Up have distinct accumulator storage with no aliasing or shared write locations.
- A single shared K traversal advances both projections together. The same activation tile is prepared once and consumed by both projection lanes.
- Each lane accumulates its complete dot product across all K blocks. SwiGLU is nonlinear, so it must not be applied to partial K accumulations.
- For each output tile, the receiver accepts the completed Gate and Up accumulator tiles as one pair. It has no "Gate received; wait for Up" state and no two-call sequential API.
- The receiver applies SiLU(Gate) × Up once and writes only the final output tile. Full Gate and Up result tensors are not materialized.
- The paired executor must own the output tile until both accumulators are complete; no worker may consume or overwrite the other lane's accumulator. Per-thread workspaces remain isolated, and tile ownership must be identical for both lanes.
- Unsupported types/shapes must fall back to the original graph explicitly; a fallback must not emit the fused-active marker.

### Existing implementation precedent

Pinned Qwen source `src/talker-forward.h` explicitly notes that the CUDA backend fuses the adjacent Gate `MUL_MAT`, Up `MUL_MAT`, and `SWIGLU` sequence into one kernel (via `ggml_cuda_should_fuse_mul_mat`). This is a real upstream precedent for the single-receiver graph contract. It is not a CPU implementation and must not be misrepresented as one. Group B's CPU work is to bring the same paired-output semantics into the existing CPU tiled execution path while preserving its tile kernels.

### CPU tiled source facts verified at the pinned GGML revision

- The tiled driver currently has one `tiled_tile_src0`, one shared `tiled_tile_src1`, and one `acc[256*256]` per worker.
- The current tiled microkernel adds partial dot products into the supplied accumulator; the store routine runs only after the K traversal.
- The tiled workspace is one 512 KiB slot per worker, sized by `ggml_tiled_ws_size()`; `ggml_tiled_wdata_size()` reserves one slot per task.
- The current generic tiled matmul driver owns chunk scheduling and writes a single completed matrix output. A paired implementation must extend that ownership/scheduling rather than invoke the driver twice.
- The graph executor's fusion contract returns the number of skipped graph nodes. The fused Gate/Up/SwiGLU path must consume all three nodes and expose only the SwiGLU output as the graph result.

No paired CPU implementation, numerical validation, CI result, or phone performance result is claimed by this note.


## 2026-12-26 — target-device backend correction

A source audit of the pinned GGML revision found that `ggml_tiled_supported()` is compiled to an unconditional `false` when none of `__AVX512VNNI__`, `__AVX2__`, or `__AVX__` is defined. The POCO X7 Pro target is ARM/NEON, so the x86 tiled executor audited above is not the Talker execution path on the target phone.

Therefore the paired implementation must NOT be added only to `src/ggml-cpu/tiled/tiled.cpp`. That would produce a build that can pass CI while leaving the phone's Talker path unchanged.

The actual target is the ARM CPU execution route selected for Talker's Gate/Up weight type, including any CPU extra-backend interception. Before enabling fusion, the implementation must preserve the target route's optimized dot-product kernel (or provide an explicitly measured replacement), share activation preparation, own two independent accumulators, and deliver both completed values to one SwiGLU epilogue. The previous scalar-row candidate that directly called `vec_dot` is not accepted as proof of this requirement.

Status remains **not implemented / no APK / no phone test**. This is a target-backend correction, not a performance result.


## 2026-12-26 — ARM execution-path correction and Group B activation

The previous rejection of the scheduler candidate was based on preserving the x86 tiled executor. That constraint does not apply to the target phone:

- In the pinned GGML revision, `ggml_tiled_supported()` unconditionally returns false without AVX/AVX2/AVX512. The ARM tiled microkernel fallback is scalar reference code and is explicitly documented as slower than the normal `vec_dot` route. Simply removing the AVX gate would not be a valid ARM optimization.
- The pinned ARM CPU type table maps `GGML_TYPE_Q4_K` to `ggml_vec_dot_q4_K_q8_K`, with `GGML_TYPE_Q8_K` activation packing. This is the existing ARM CPU math path.
- The pinned KleidiAI Q4_K selector contains only an SME2 Q4_K GEMM/GEMV kernel. It does not provide a DotProd/I8MM Q4_K fallback in this revision. The KleidiAI extra-buffer path is therefore only available when a compatible Q4_K kernel is selected and the weights are owned by that backend.
- The Group B fused path is now restricted to AArch64, plain Q4_K weights, and the absence of a KleidiAI-owned weight buffer. It reuses the existing Q4_K-to-Q8_K type-trait dot kernel, quantizes the shared activation once, computes both Gate and Up values within the same graph-scheduler work unit, and applies one SwiGLU epilogue directly to the final output. It does not implement a handwritten dot product and does not attempt to enable the scalar x86 tiled reference path.
- Unsupported types, non-AArch64 builds, and backend-owned weights fall back to the original graph. The active marker identifies `backend=arm_vec_dot`.

Implementation was re-enabled for the target ARM route and versioned as app build 1151 / 0.3.5.11.1. This is an implementation candidate only: CI compilation, numerical equivalence, runtime activation on the POCO, audio quality, and performance remain to be verified. No speedup is claimed.

## 2026-12-26T06:01:52+03:00

- **Branch:** `optimization/talker-gate-up-b-golden-f32-2026-12-26`
- **Commit:** [`f704b25`](https://github.com/artemdavinchi-ai/BRAT-AI/commit/f704b25d571fe2f0be399d691f258890d426fc79)
- **Author:** artemdavinchi-ai
- **Change:**

> fix(voice): target Group B fusion at ARM Q4_K vec_dot

- **Repository:** https://github.com/artemdavinchi-ai/BRAT-AI

## 2026-12-26T06:01:56+03:00

- **Branch:** `optimization/talker-gate-up-b-golden-f32-2026-12-26`
- **Commit:** [`139e234`](https://github.com/artemdavinchi-ai/BRAT-AI/commit/139e2344e106654e83b4238300eb65d66a6600e5)
- **Author:** artemdavinchi-ai
- **Change:**

> chore(voice): bump Group B test build to 1151

- **Repository:** https://github.com/artemdavinchi-ai/BRAT-AI


## 2026-12-26 — paired ARM Q4_K executor implementation

- Replaced the earlier sequential Gate/Up vec_dot calls with a paired ARM Q4_K/Q8_K routine injected into the pinned src/ggml-cpu/arch/arm/quants.c.
- The paired routine accepts two independent Q4_K weight-row pointers and one shared Q8_K activation row. Its single K-block loop loads each activation block once, updates separate Gate and Up accumulators, and returns both completed dot products together.
- The scheduler fusion now calls that paired routine once per output element and immediately applies one SiLU(Gate) × Up epilogue into the final GLU output. Gate/Up full result tensors are not written.
- The existing upstream Q4_K NEON/DotProd arithmetic and Q4_K scale/min correction are mirrored for both lanes. The ordinary upstream single-projection path is untouched. The paired route is restricted to plain Q4_K weights with no extra-backend ownership and Q8_K activation packing; unsupported cases fall back.
- Both prefill and batched decode use the same graph sequence and are covered by the scheduler hook.
- App version metadata: versionCode 1152, versionName 0.3.5.11.2.
- Validation status: source patch committed; compilation, numerical equivalence, runtime activation on POCO, audio quality and performance remain unverified. This is the first implementation of the agreed shared-K paired receiver, not yet a validated optimization. One CI build is being used as a compile gate; after it passes, the next meaningful test is the planned 10 phone runs against the clean F32 baseline.
- Technical boundary: the paired implementation is a dedicated two-output extension of the pinned ARM Q4_K dot arithmetic, not the x86-only tiled executor and not the unsupported SME2 KleidiAI Q4_K path. It does not change the generic single-MUL_MAT implementation.

## 2026-12-26T06:06:32+03:00

- **Branch:** `optimization/talker-gate-up-b-golden-f32-2026-12-26`
- **Commit:** [`84f98ce`](https://github.com/artemdavinchi-ai/BRAT-AI/commit/84f98ce49cd9c821a498bc894334e6233478f1d6)
- **Author:** artemdavinchi-ai
- **Change:**

> Harden paired Gate-Up backend eligibility checks

- **Repository:** https://github.com/artemdavinchi-ai/BRAT-AI

## 2026-12-26T06:06:34+03:00

- **Branch:** `optimization/talker-gate-up-b-golden-f32-2026-12-26`
- **Commit:** [`73d9c11`](https://github.com/artemdavinchi-ai/BRAT-AI/commit/73d9c113c212a84591d0ee2f1aadb76a5a981dd3)
- **Author:** artemdavinchi-ai
- **Change:**

> Bump app version for paired Gate-Up Group B

- **Repository:** https://github.com/artemdavinchi-ai/BRAT-AI


## 2026-12-26 — checkpoint: first POCO run, Group B observability and Ryan voice shift

**Checkpoint purpose:** freeze the exact state reached before pausing at approximately 06:30 local project time. Resume from the dedicated checkpoint branch below. No source implementation was changed as part of this checkpoint.

### Build and device run

- Installed and tested app build **1152 / 0.3.5.11.2**.
- Source branch: \`optimization/talker-gate-up-b-golden-f32-2026-12-26\`.
- Source commit before this checkpoint: \`999ccf880646d3cea5dae91b38310026375cde51\`.
- CI run #538 succeeded, including JVM tests, signed Release APK assembly and artifact upload.
- Device log: [Gate и Up group B to TLK.jsonl](https://github.com/artemdavinchi-ai/BRAT-AI/blob/main/scrin/Gate%20%D0%B8%20Up%20group%20B%20to%20TLK.jsonl).
- The submitted session contains 16 syntheses (FULL/SUMMARY diagnostic modes). The first review found no visible \`[BRAT_TALKER_GLU_FUSED]\` activation record. Therefore **runtime activation of Group B is not yet confirmed**.
- The previous quick performance comparison against the clean F32 SUMMARY baseline was only provisional: five SUMMARY samples in this session, with TalkerDecode around 1.22 s and RTF around 2.10 versus the prior baseline means around 1.195 s and RTF 2.00. Do not treat this as a final performance verdict until execution path and test conditions are established.
- The log also contains playback starvation/underrun observations. Keep playback symptoms separate from model-compute timings.

### Correction: model quantization

The installed Talker model is the Q4_K_M model package. This is relevant evidence about the model's quantization family; however, Q4_K_M is a mixed per-tensor quantization scheme, not a guarantee that every tensor in the file is Q4_K. The paired executor's eligibility must be verified against the actual loaded Gate and Up tensor types, rather than inferred solely from the package label. The next journal must print the actual Gate/Up types and all eligibility values.

### Group B observability defect and next instrumentation task

The JNI profiler allow-list in \`app/src/main/cpp/qwen_jni.cpp\` includes Group A markers \`[BRAT_TALKER_GATE_UP_LOAD]\` and \`[BRAT_TALKER_GATE_UP_GRAPH]\`, but does not include Group B's \`[BRAT_TALKER_GLU_FUSED]\` marker. This means the marker can be emitted natively yet omitted from the app's collected profiler journal. Fix this allow-list before using the absence of the marker as evidence of fallback.

Extend diagnostics so every attempted Gate-Up-SwiGLU fusion has a deterministic outcome record, including:
- fusion candidate detected / graph pattern matched / fusion attempted / fusion active;
- explicit fallback reason enum for every rejected candidate;
- Gate and Up tensor type, dimensions, strides, row sizes, quantization type and backend ownership (\`extra\` presence);
- activation tensor type, dimensions, strides, contiguity and selected Q8_K conversion path;
- workspace allocation/size/alignment/success for Q8_K activation packing;
- graph node op types, shared-input identity, use counts and shape compatibility;
- architecture/backend eligibility and the exact selected dot implementation;
- prefill versus decode context;
- one final per-synthesis summary with attempted/active/fallback counts and reason counts.

Required fallback reasons should distinguish at least: graph pattern not found, wrong node/op sequence, non-shared activation, unsupported Gate type, unsupported Up type, Gate/Up type mismatch, shape mismatch, stride/layout mismatch, unsupported activation type, Q8_K conversion unavailable, workspace allocation failure, backend-owned weights, architecture mismatch, graph use-count/aliasing constraint, and any unexpected internal error. Do not silently return from an eligibility check without recording its reason. Active marker must only be emitted after the paired executor actually completes work.

### Ryan voice observation and investigation plan

User noticed that **Ryan sounds subjectively about ten years younger** in the new build. This is an observation, not yet an established change in voice identity or a proven effect of Group B.

The currently exposed log fields show the familiar sampler values (seed 42, temperature 0.9, topK 50, topP 1.0, repetition penalty 1.05, subtalker temperature 0.9, subtalker topK 50, subtalker topP 1.0) and the Ryan speaker selection. These fields alone do not represent the complete voice-generation configuration. Do not conclude that the configuration is unchanged based only on this subset.

Next voice-diagnostics pass must capture and compare the complete effective configuration at the native synthesis boundary, not just UI/default settings:
- model and tokenizer file identity/version/checksum and runtime/library revision;
- speaker/profile ID and resolved speaker name/index/conditioning data;
- language ID and resolved language token;
- instruct text, style/emotion/prosody controls, reference-audio or speaker-prompt inputs if present;
- all Talker sampling controls, seed actually passed to the sampler and RNG reset/state behavior;
- all subtalker/audio-token sampling controls, sampler order and effective defaults;
- repetition/frequency/presence penalties, token limits, CFG/guidance values, speed/duration controls and any other native parameters;
- text normalization, segmentation, phonemization/tokenizer output and exact token IDs;
- any defaults or config fields that differ between app/UI and native Qwen runtime.

For voice comparison, preserve identical text and conditions, capture raw PCM, and compare duration, pitch/F0 distribution, spectral envelope/formants, energy/prosody and token sequence where available. First establish whether the same effective config and token sequence were used. A small numerical change in the paired math could alter autoregressive token selection, but that is only one hypothesis and must not be assumed before Group B activation and numerical correctness are verified. Also rule out configuration/default changes elsewhere in the runtime and audio pipeline.

### Resume plan — evening 2026-12-26

1. Resume from the checkpoint branch; do not rebuild or alter the current installed APK until the journal patch is ready.
2. Fix JNI marker filtering and add structured Group B activation/fallback diagnostics.
3. Audit every fusion eligibility return path and ensure it emits a reason code.
4. Add a complete effective voice-configuration snapshot at synthesis start, including values actually passed into native Qwen.
5. Compare the new snapshot with the prior clean F32 logs/build configuration; identify missing historical fields rather than guessing.
6. Only after observability is trustworthy, determine whether Group B ran on the POCO. Then perform numerical/audio checks and interpret performance.
7. Keep Ryan voice investigation separate from performance conclusions; do not change voice settings during the controlled comparison.

**Frozen decision:** pause here. No DAC work, no Group C kernel, no speculative tuning, and no claim that Group B is active or that the voice change is caused by it. This checkpoint is the authoritative restart point for the next session.
