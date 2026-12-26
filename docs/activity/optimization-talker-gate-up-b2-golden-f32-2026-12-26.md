# Talker Gate-Up Group B2 — checkpoint and implementation plan

**Date:** 2026-12-26  
**Branch:** `optimization/talker-gate-up-b2-golden-f32-2026-12-26`  
**Branch base:** Group B checkpoint commit `4f238a48391a24fdbf02d226727c25fe03aed677`  
**Golden F32 source reference:** `78fd4dbc32362285a06e9f43ac4b229369c0423e`  
**Status:** first B2 implementation committed; compile, runtime activation, numerical/audio equivalence and performance validation pending.

## Purpose

Create a separate Group B2 path to test a conservative hybrid:

1. Combine Gate and Up weights into one packed weight tensor.
2. Execute one combined `ggml_mul_mat`.
3. Create Gate and Up as zero-copy views over the combined projection output.
4. Pass those views into the stock GGML `ggml_swiglu_split` operation.
5. Do not use the Group B paired ARM Q4_K receiver or its custom SwiGLU epilogue.

This is deliberately close to the already-tested Group A architecture. B2 is not claimed to be a new mathematical method. It is a controlled candidate within the Group B investigation: retain the combined projection/zero-copy idea that behaved acoustically like the baseline in Group A, while rejecting the custom paired receiver and direct epilogue introduced in Group B. The point is to establish what the combination can deliver across the measured configurations, not to assume a speedup.

## Why B2 exists — evidence from Group A and Group B

### Group A — combined projection + zero-copy views + stock SwiGLU

Implementation already tested on-device:

- Loader packs Gate and Up weights into one tensor.
- One combined `MUL_MAT` produces the concatenated projection output.
- Two zero-copy `ggml_view_2d` views expose Gate and Up.
- Stock `ggml_swiglu_split` computes `SiLU(Gate) × Up`.
- Both prefill and batched decode graph paths were observed active.

Comparable SUMMARY measurements from the recorded Group A analysis:

- Clean F32 baseline: n=10; TalkerDecode mean 1195.02 ms, median 1192.2 ms; 25.43 ms/frame.
- Group A: n=5; TalkerDecode mean 1197.68 ms, median 1180.95 ms; 25.45 ms/frame.
- Mean delta: +2.66 ms (+0.22%), effectively neutral within observed run-to-run spread.
- Same test text, 47 Talker frames and 3760 ms audio duration.
- Not a thermal-controlled benchmark; no standalone performance gain demonstrated.

Group A is therefore a useful architectural and acoustic reference, not a proven speedup.

### Group B — paired ARM Q4_K receiver + direct SwiGLU epilogue

Group B was implemented from the clean golden F32 source and tested in build 1152 / 0.3.5.11.2.

- It attempted to calculate Gate and Up together in one shared K-block loop.
- The paired receiver returned both dot products and immediately applied the SwiGLU epilogue into the final output.
- It bypassed the ordinary separate Gate/Up result tensors and stock `ggml_swiglu_split` boundary.
- The paired implementation's numerical equivalence was not established.

The user's independent analysis of the 16-session Group B log found:

- All 16 syntheses produced exactly 88320 PCM samples and 10 chunks.
- Group A and clean/F16 comparison logs produced 90240 PCM samples and 8 chunks.
- Difference: 1920 samples, exactly 80 ms / one Talker frame; Group B yielded 46 frames instead of 47.
- Ryan's voice was audibly different/subjectively younger, while remaining intelligible and smooth.
- This is strong evidence of a systematic output difference in the Group B build. It is indirect evidence of the custom path's activation, not proof by itself that the paired receiver executed; JNI filtering of `[BRAT_TALKER_GLU_FUSED]` was independently found to omit that marker.
- The observed PCM structure was valid; acoustic/output equivalence was not.
- Preliminary Group B performance values are not a controlled final verdict. User's audit reported TalkerDecode median around 1221 ms, with a mean skewed by an outlier near 2996 ms; CodecDecode around 4045 ms and RTF around 2.10. Preserve the raw log and do not overstate comparisons across differing FULL/SUMMARY subsets or thermal conditions.

### Working interpretation

Group B changed two things at once relative to the safe graph boundary:

1. How Gate and Up dot products were calculated.
2. How the results crossed into SwiGLU: custom direct epilogue instead of the stock GGML `ggml_swiglu_split` operation.

The precise source of the output divergence is not yet isolated. B2 intentionally removes both uncertainties from the custom paired receiver/epilogue and returns to the Group A-style graph boundary.

## B2 proposed graph

```text
Gate weights + Up weights
          |
          v
   packed combined weights
          |
          v
      one MUL_MAT
          |
          v
   combined projection output
          |
          +----------------------+
          |                      |
          v                      v
    Gate zero-copy view     Up zero-copy view
          |                      |
          +-----------+----------+
                      |
                      v
             stock ggml_swiglu_split
                      |
                      v
                Talker MLP output
```

Important: zero-copy views are metadata/alias views; they do not themselves copy or fuse the projection arithmetic. The potential gain comes from the combined projection path and any reduction in graph/backend overhead or activation reuse. The actual performance effect is unknown and must be measured.

## Scope and invariants

- Keep the golden F32 reference intact: `78fd4dbc32362285a06e9f43ac4b229369c0423e`.
- Preserve Group A and Group B branches and their historical logs. Do not overwrite or rewrite either experiment.
- Keep B2 as a separate branch.
- Do not carry the Group B custom paired ARM Q4_K receiver, custom pair-dot implementation, or direct SwiGLU epilogue into B2.
- Use the stock `ggml_swiglu_split` operation after Gate/Up zero-copy views.
- Preserve the permanent FULL/SUMMARY diagnostic journal and final dump-at-end capability.
- Do not re-enable the removed experimental ARM F16xF32 path.
- Do not change speaker, model, sampling, voice, tokenization, or audio settings during controlled comparisons.
- One implementation change per build; do not combine B2 with DAC, Group C, or unrelated optimizations.
- Keep build metadata distinct from Group A and B; only bump the app version when source implementation is ready to build.
- CI is a compile/test gate, not proof of numerical equivalence, runtime activation, audio quality or speedup.

## Comparison plan — use A and B as measured configurations

B2 must be interpreted against the actual recorded configurations, not a guessed single baseline.

Preserve these comparison anchors:

1. Clean golden F32 baseline — reference for RTF, TalkerDecode, frame count, PCM duration and acoustic identity.
2. Group A — combined packed projection + zero-copy views + stock SwiGLU; acoustically/structurally the safe reference, performance effectively neutral in current samples.
3. Group B — paired ARM receiver + direct epilogue; systematic 80 ms/one-frame output difference observed; numerical equivalence unresolved.
4. Group B2 — combined packed projection + zero-copy views + stock SwiGLU on a separate branch, with explicit provenance and fresh repeated device measurements.

The first B2 phone comparison should use the same fixed text, speaker Ryan, seed and effective generation configuration as the prior logs. Capture the complete effective native configuration, not just the visible sampler subset. Record exact app version, source SHA, model/tokenizer identity, FULL/SUMMARY mode, thermal/clock context, PCM sample count, chunk count, Talker frame count, TTFA, TalkerDecode, CodePredictor, CodecDecode, native/app RTF and raw JSONL.

Use repeated runs under the same test conditions (target n=10, as already planned for phone testing). Compare medians, means and spread; do not combine FULL and SUMMARY samples unless separately stratified. Compare both performance and output equivalence. The Group B result must remain a separate reference, not be treated as an acceptable voice-quality trade-off.

## Acceptance gates

B2 is not a successful optimization unless all of these are met:

1. Build compiles and permanent diagnostics remain intact.
2. Packed loader is active with explicit fallback reasons; both prefill and decode use the intended combined projection.
3. The graph contains one combined `MUL_MAT`, two correct zero-copy views, and stock `ggml_swiglu_split`.
4. Gate/Up view dimensions, offsets, strides, and output shape are correct for the pinned GGML/Qwen revision.
5. Output is equivalent to the clean F32/Group A reference within an explicitly defined numerical/audio tolerance; at minimum frame count, PCM duration and chunking match under the fixed deterministic test.
6. Ryan's acoustic identity is not systematically altered.
7. Repeated phone measurements show a real improvement beyond noise before claiming performance benefit. If neutral, record it as neutral and retain only if it is useful groundwork.

## Immediate implementation tasks

1. Inspect the B2 branch's CMake integration and ensure the Group B custom fusion patch is not applied.
2. Port/reuse the known Group A packed-loader + combined projection + zero-copy-view patch, keeping the stock `ggml_swiglu_split` call.
3. Verify both prefill and batched decode call sites are patched exactly once.
4. Keep explicit load/graph markers and fallback reasons; verify the JNI profiler forwards all B2 markers.
5. Add graph-level assertions/logging for packed tensor shape, Gate/Up offsets and strides, and the final stock GLU op.
6. Build once after the complete implementation is in place; then test on the phone against the fixed comparison configurations.

## Current checkpoint

- B2 branch created from the Group B checkpoint commit `4f238a48391a24fdbf02d226727c25fe03aed677`.
- No application source files have been modified on B2 yet.
- No app version bump has been made.
- No CI run has been triggered.
- This document is the current B2 restart point. Next action is implementation inspection/port, not more speculative redesign.

## Source records

- Group A activity and interim measurement record: `docs/activity/optimization-talker-gate-up-a-golden-f32-2026-12-26.md`.
- Group B activity, paired receiver implementation and checkpoint: `docs/activity/optimization-talker-gate-up-b-golden-f32-2026-12-26.md`.
- Group A tested device log: `scrin/In base Gate и Up to TLK.jsonl`.
- Clean F32 SUMMARY baseline: `scrin/Clear bild rtf2.0 sbOnOff nfj.jsonl`.
- Group B device log: `scrin/Gate и Up group B to TLK.jsonl`.

## 2026-12-26T20:59:36+03:00

- **Branch:** `optimization/talker-gate-up-b2-golden-f32-2026-12-26`
- **Commit:** [`61e0469`](https://github.com/artemdavinchi-ai/BRAT-AI/commit/61e0469c2ed9006a88faf7e68ecfa8b7d90d2b21)
- **Author:** artemdavinchi-ai
- **Change:**

> feat(voice): add Group B2 packed Gate-Up graph patch

- **Repository:** https://github.com/artemdavinchi-ai/BRAT-AI

## 2026-12-26T20:59:50+03:00

- **Branch:** `optimization/talker-gate-up-b2-golden-f32-2026-12-26`
- **Commit:** [`a386dc4`](https://github.com/artemdavinchi-ai/BRAT-AI/commit/a386dc47893a89eec69f2bcdb8d466b22bdb155b)
- **Author:** artemdavinchi-ai
- **Change:**

> build(voice): select Group B2 graph path

- **Repository:** https://github.com/artemdavinchi-ai/BRAT-AI


## 2026-12-26 — first B2 implementation pass

**App version:** 1153 / 0.3.5.11.3  
**Implementation file:** `app/src/main/cpp/apply_qwen_talker_gate_up_b2.cmake`

The B2 branch now selects a dedicated Group B2 configure-time patch. It reuses the already device-tested Group A architecture:

- packed Gate+Up weight loading;
- one combined `ggml_mul_mat`;
- two zero-copy `ggml_view_2d` outputs;
- stock `ggml_swiglu_split` after the views.

The B2 CMake integration no longer includes `apply_qwen_talker_swiglu_fusion.cmake`. The Group B paired ARM Q4_K receiver and its direct custom SwiGLU epilogue are therefore not selected by this branch. The old Group B source file remains in the repository for historical comparison, but is not included in the B2 build.

The graph marker is explicitly `[BRAT_TALKER_GATE_UP_GRAPH]` and reports `glu=ggml_swiglu_split`. The existing JNI profiler allow-list already forwards both Group A load and graph markers.

**Implementation status:** source patch and app metadata committed. This is not yet a build or correctness claim. The voice-CI workflow now includes this branch. No matching CI run was visible at checkpoint verification time; no phone validation has occurred. The next step is one CI compile/test gate, followed by the planned controlled phone comparison. Check both prefill and batched decode markers, confirm no Group B fused marker/path is present, and verify 47 Talker frames / 90240 PCM samples / expected chunking against the clean F32 and Group A references before drawing acoustic or performance conclusions.


## Follow-up checkpoint — implementation and CI branch wiring

- **B2 implementation branch head:** `e913faf51ab83052cfd8681780494201cf1df25e`.
- **App build metadata:** versionCode 1153 / versionName 0.3.5.11.3.
- **New configure-time patch:** `app/src/main/cpp/apply_qwen_talker_gate_up_b2.cmake`.
- **Build integration:** `app/src/main/cpp/CMakeLists.txt` includes the B2 patch and does not include the Group B paired-receiver patch.
- **CI:** `.github/workflows/voice-ci.yml` now lists the B2 branch under push triggers.
- The JNI allow-list already includes `[BRAT_TALKER_GATE_UP_LOAD]` and `[BRAT_TALKER_GATE_UP_GRAPH]`, so the B2 path's loader/graph markers are collected.
- The B2 graph log names the stock operation `ggml_swiglu_split` and uses a distinct output tensor name `brat_talker_stock_swiglu_split`.

The implementation deliberately reuses the known Group A packed projection and zero-copy-view design, while keeping the stock SwiGLU operation. The Group B paired ARM Q4_K implementation file remains present for historical comparison but is not included in the B2 CMake path.

**Validation remains pending:** no compile result, no signed APK confirmation, no device run, no numerical equivalence result and no performance claim. The first next step is to confirm the branch's voice-CI run and fix any compile/configure issue before installing build 1153.

## 2026-12-26T21:12:50+03:00

- **Branch:** `optimization/talker-gate-up-b2-golden-f32-2026-12-26`
- **Commit:** [`2edef41`](https://github.com/artemdavinchi-ai/BRAT-AI/commit/2edef41e740d2bdf541b465760ff56f2fa04736a)
- **Author:** artemdavinchi-ai
- **Change:**

> Fix CI metadata environment interpolation

- **Repository:** https://github.com/artemdavinchi-ai/BRAT-AI


## 2026-12-26 — B2 device validation and Group C decision

**Device log:** `scrin/Group B2.jsonl`  
**App:** 1153 / 0.3.5.11.3  
**Source SHA recorded by app:** `2edef41e740d2bdf541b465760ff56f2fa04736a`  
**Device:** POCO X7 Pro Global, MT6899, Android 17  
**Model:** Qwen3-TTS 0.6B CustomVoice Q4_K_M  
**Runs:** 10 completed syntheses, all marked `fullDiagnostics=true`  
**Test text:** «Привет! Это проверка локального голоса БРАТ.»  
**Speaker/seed:** Ryan / fixed seed 42  
**Visible generation metadata:** maxNewTokens=88; the log records the visible sampler subset, not every effective native voice/configuration field.

### B2 measured results

| Metric | B2, n=10 |
|---|---:|
| Native RTF mean | 2.0348 |
| Native RTF median | 2.0245 |
| RTF min–max | 1.989–2.169 |
| Native duration mean | 7620.1 ms |
| First chunk mean / median | 464.8 / 442.5 ms |
| Prefill mean / median | 329.99 / 310.75 ms |
| TTFA mean / median | 381.35 / 360.90 ms |
| TalkerDecode mean / median | 1184.08 / 1176.35 ms |
| CodePredictor mean / median | 2033.71 / 2025.55 ms |
| CodecDecode mean / median | 4060.32 / 4047.90 ms |
| Total mean / median | 7620.11 / 7580.85 ms |

All ten completions report **90,240 PCM samples**, **24 kHz**, **3,760 ms audio**, **8 chunks**. The user confirmed that Ryan's original/correct voice identity has returned and sounds right. This is the key acoustic acceptance result for B2.

### Comparison with clean F32 and Group A

The clean F32 SUMMARY log has n=10, mean RTF 2.0214, median 2.005, min 1.923, max 2.191; TalkerDecode mean 1195.02 ms / median 1192.2 ms; CodePredictor mean 2033.5 ms; CodecDecode mean 3981.51 ms. It also reports 90,240 samples and 8 chunks.

B2 appears to reduce TalkerDecode by about 10.94 ms on the recorded means (about 0.9%), with CodePredictor effectively unchanged and CodecDecode about 78.81 ms slower. Its mean RTF is about 0.0134 higher than the clean F32 log. These are **directional observations, not a clean benchmark verdict**: the F32 comparison log has `fullDiagnostics=false`, while all B2 runs have `fullDiagnostics=true`. The diagnostic-mode mismatch can affect timing. The runs were not a matched, thermally controlled A/B sequence. Do not claim a proven speedup or regression from this comparison.

Group A's earlier comparable SUMMARY subset was effectively neutral in TalkerDecode: baseline mean 1195.02 ms (n=10), Group A mean 1197.68 ms (n=5), +2.66 ms / +0.22%, with 47 Talker frames and 3,760 ms audio. Group A was not a demonstrated performance win either.

### Group results and interpretation

| Candidate | Graph / math path | Acoustic/output result | Performance conclusion |
|---|---|---|---|
| Clean F32 | Original separate Gate/Up projections and stock GLU | Golden reference | Reference |
| Group A | Packed Gate+Up, one combined MUL_MAT, zero-copy Gate/Up views, stock `ggml_swiglu_split` | Matched reference structure/voice | No demonstrated speedup; effectively neutral |
| Group B | Paired custom ARM Q4_K receiver + direct custom SwiGLU epilogue | 80 ms / one Talker-frame output difference in the recorded comparison; Ryan sounded different | Reject as the continuation base; equivalence not established |
| Group B2 | Group A-style packed projection/views + stock `ggml_swiglu_split`; excludes Group B custom receiver/epilogue | Correct Ryan voice restored; 90,240 samples / 8 chunks | No proven overall speedup; possible small Talker-only improvement, needs matched-mode confirmation |

### Decision: how to enter Group C

**Use the safe B2/A graph boundary as the architectural reference, but start the Group C implementation branch from the clean golden F32 commit `78fd4dbc32362285a06e9f43ac4b229369c0423e`.**

This separates two ideas:

- B2/A is the accepted semantic/voice reference for Gate-Up → stock SwiGLU. It preserves the original GLU boundary and returned the correct Ryan voice.
- The clean F32 commit is the controlled source base for Group C, avoiding accumulated changes and ensuring that the custom-kernel experiment is measured as one isolated change.

Group C should be a separate experimental path, not a replacement of the safe path:
1. Keep the clean F32 + stock GLU path as the always-available fallback.
2. Implement the specialized Gate-Up/SwiGLU kernel behind an explicit opt-in/runtime or build-time switch.
3. Preserve the same tensor shapes, output contract, precision/quantization semantics and stock GLU reference behavior.
4. Add explicit activation/fallback markers and ensure the JNI journal forwards them.
5. First validate numerical/output equivalence and exact PCM structure; only then run matched FULL/SUMMARY performance comparisons.
6. Do not carry Group B's paired receiver or direct epilogue into C as an assumed foundation. C must be independently designed and validated against the clean F32/B2 reference.

**Go/no-go:** proceed to Group C as a separate experiment, but do not promote it to the default path until it passes acoustic/numerical equivalence and shows a repeatable improvement beyond measurement noise. B2 remains the safe reference candidate; clean F32 remains the immutable benchmark anchor.

