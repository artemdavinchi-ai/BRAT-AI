# Development activity: optimization/talker-gate-up-a-golden-f32-2026-12-26

> Automatically generated from GitHub push events.


## 2026-12-26T04:59:20+03:00

- **Branch:** `optimization/talker-gate-up-a-golden-f32-2026-12-26`
- **Commit:** [`f61a596`](https://github.com/artemdavinchi-ai/BRAT-AI/commit/f61a59681871e1c6fcbd7bea13fc66599a7b7736)
- **Author:** artemdavinchi-ai
- **Change:**

> feat(voice): port Gate-Up patch onto golden F32 base

- **Repository:** https://github.com/artemdavinchi-ai/BRAT-AI

## 2026-12-26T04:59:27+03:00

- **Branch:** `optimization/talker-gate-up-a-golden-f32-2026-12-26`
- **Commit:** [`70b14c4`](https://github.com/artemdavinchi-ai/BRAT-AI/commit/70b14c42324adc6d23eaa4d99fa10953a7e76eb0)
- **Author:** artemdavinchi-ai
- **Change:**

> ci(voice): enable golden F32 Gate-Up branch

- **Repository:** https://github.com/artemdavinchi-ai/BRAT-AI

## 2026-12-26T04:59:53+03:00

- **Branch:** `optimization/talker-gate-up-a-golden-f32-2026-12-26`
- **Commit:** [`c2dd847`](https://github.com/artemdavinchi-ai/BRAT-AI/commit/c2dd84779f7db41a8d9407f26cb70f93b689884a)
- **Author:** artemdavinchi-ai
- **Change:**

> diag(voice): preserve FULL/SUMMARY journal capability on golden F32 branch

- **Repository:** https://github.com/artemdavinchi-ai/BRAT-AI

## 2026-12-26T05:00:04+03:00

- **Branch:** `optimization/talker-gate-up-a-golden-f32-2026-12-26`
- **Commit:** [`2251953`](https://github.com/artemdavinchi-ai/BRAT-AI/commit/2251953c4f353751ad1b45903046c4dadecd89a9)
- **Author:** artemdavinchi-ai
- **Change:**

> diag(voice): thread FULL/SUMMARY mode through Qwen runtime

- **Repository:** https://github.com/artemdavinchi-ai/BRAT-AI

## 2026-12-26T05:00:22+03:00

- **Branch:** `optimization/talker-gate-up-a-golden-f32-2026-12-26`
- **Commit:** [`51d2e64`](https://github.com/artemdavinchi-ai/BRAT-AI/commit/51d2e6425c46c569cc31257985cd44bcf49158f6)
- **Author:** artemdavinchi-ai
- **Change:**

> diag(voice): gate expensive JNI diagnostics by FULL/SUMMARY mode

- **Repository:** https://github.com/artemdavinchi-ai/BRAT-AI

## 2026-12-26T05:00:40+03:00

- **Branch:** `optimization/talker-gate-up-a-golden-f32-2026-12-26`
- **Commit:** [`bb29045`](https://github.com/artemdavinchi-ai/BRAT-AI/commit/bb2904555ef8155717dc3437d7ac6deb1440ca7d)
- **Author:** artemdavinchi-ai
- **Change:**

> diag(voice): add FULL/SUMMARY selector without removing ARM control

- **Repository:** https://github.com/artemdavinchi-ai/BRAT-AI

## 2026-12-26T05:00:56+03:00

- **Branch:** `optimization/talker-gate-up-a-golden-f32-2026-12-26`
- **Commit:** [`66a672b`](https://github.com/artemdavinchi-ai/BRAT-AI/commit/66a672b67b8297d8487df382cd609ef6f341edbe)
- **Author:** artemdavinchi-ai
- **Change:**

> fix(diag): capture Gate-Up markers and reset verbose mode

- **Repository:** https://github.com/artemdavinchi-ai/BRAT-AI

## 2026-12-26T05:01:13+03:00

- **Branch:** `optimization/talker-gate-up-a-golden-f32-2026-12-26`
- **Commit:** [`0a8586a`](https://github.com/artemdavinchi-ai/BRAT-AI/commit/0a8586a5506d0168ac46f72166ddd2c05c0ea276)
- **Author:** artemdavinchi-ai
- **Change:**

> fix(diag): reset FULL logging after streaming synthesis

- **Repository:** https://github.com/artemdavinchi-ai/BRAT-AI

## 2026-12-26T05:03:19+03:00

- **Branch:** `optimization/talker-gate-up-a-golden-f32-2026-12-26`
- **Commit:** [`c4d3436`](https://github.com/artemdavinchi-ai/BRAT-AI/commit/c4d343612b5bdeca163e471eeed2c8fabb0d303a)
- **Author:** artemdavinchi-ai
- **Change:**

> remove(voice): remove obsolete ARM experiment toggle

- **Repository:** https://github.com/artemdavinchi-ai/BRAT-AI


## 2026-12-26 — On-device result: Gate-Up A (interim assessment)

**Status: no demonstrated performance benefit; classify as a provisional “placeholder” optimization, not a successful speedup.**

The packed Gate-Up projection path was confirmed active in both prefill and decode by `[BRAT_TALKER_GATE_UP_GRAPH] path=packed projection=1` markers. The implementation is architecturally valid as a combined projection plus zero-copy Gate/Up views feeding the existing `ggml_swiglu_split` operation. However, the current phone measurements do not show a meaningful reduction in Talker time.

### Comparable SUMMARY-mode measurements

- Clean F32 base, no Gate-Up: 10 runs; TalkerDecode mean **1195.02 ms**, median **1192.2 ms**; **25.43 ms/frame**.
- Gate-Up A, SUMMARY subset: 5 runs; TalkerDecode mean **1197.68 ms**, median **1180.95 ms**; **25.45 ms/frame**.
- Difference in mean: **+2.66 ms (+0.22%)**, i.e. effectively unchanged / marginally slower within the observed run-to-run spread.

Both sets used the same text, 47 Talker frames and 3760 ms audio duration. The comparison is useful but not a definitive thermal-controlled benchmark; the smaller Gate-Up sample (n=5) does not justify claiming a gain.

### Decision

1. Record Gate-Up A as **architectural groundwork with no demonstrated standalone performance gain**. In the current optimization ledger it is a **“placeholder” / “empty” result by numbers**, not a proven optimization.
2. Do not spend more time polishing or defending it as a speedup, and do not count it as progress toward the RTF target.
3. Keep the implementation available as a structural foundation for subsequent Talker optimizations. Re-evaluate only if a later change composes with it and produces a measurable end-to-end or Talker-stage improvement without regressions.
4. Treat it as a neutral teammate for now—not a known saboteur, but not a useful accelerator yet. Any future claim of benefit must be supported by comparable repeated phone runs.

**Evidence files:** `scrin/Clear bild rtf2.0 sbOnOff nfj.jsonl` (clean F32 base) and `scrin/In base Gate и Up to TLK.jsonl` (Gate-Up A; use SUMMARY runs for the fair comparison).

---

## 2026-12-26 — Checkpoint: Group A complete; transition to Group B

### Group A — Gate-Up combined projection

**Status: implemented and tested on device; no standalone performance gain demonstrated.**

- Packed Gate/Up weights and a single combined projection are active.
- Combined projection output is split into zero-copy Gate and Up views.
- The views feed the existing GGML `ggml_swiglu_split` operation (`SiLU(Gate) × Up`).
- Both prefill and batched decode paths were observed active through the Gate-Up graph markers.
- The comparable SUMMARY-mode phone measurements recorded above show TalkerDecode at 1195.02 ms on the clean F32 base (n=10) and 1197.68 ms with Group A (n=5), a +2.66 ms / +0.22% mean difference. Treat this as effectively neutral, not a speedup.
- Full implementation details and measured result remain in this checkpoint record; no further Group A tuning is planned now.

### Group B — next optimization group

**Status: next; not yet implemented.**

Start Group B from the clean golden F32 base, not from the Group A branch or its packed Gate-Up implementation.

Goal: move beyond the separate combined projection + existing SwiGLU graph operation and investigate deeper GGML graph/backend fusion of Gate-Up projection with `SiLU(Gate) × Up`, aiming to avoid materializing the intermediate Gate and Up tensors where possible, while preserving the optimized matrix-multiplication path. Validate correctness and performance before treating this as an optimization.

The Group B branch must retain the permanent diagnostic journal capability (FULL/SUMMARY selectable mode and final dump at synthesis end) but must not inherit Group A's Gate-Up implementation. The removed experimental ARM F16xF32 path stays removed.

### Group C — reserved fallback

A custom specialized kernel remains the third, deferred group. Consider it only if Groups A and B fail to deliver a worthwhile result. Do not start Group C as part of this transition.

### Transition rules

1. Keep Group A implementation and its measurements intact as a completed experiment.
2. Create Group B from the clean golden F32 baseline; do not stack Group B on top of Group A.
3. One implementation change per build; preserve the golden F32 math as the comparison reference.
4. No performance claim without comparable repeated on-device measurements.
