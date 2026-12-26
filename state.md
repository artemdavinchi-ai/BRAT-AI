# BRAT Voice — current working state

**Updated:** 2026-12-26 (math optimization order corrected)  
**Purpose:** compact entry point. The full record lives in the linked Atlas and Engineering History; do not turn this file into a competing long checkpoint.

## Read first after a break

1. [Assistant Work Protocol](docs/ASSISTANT_WORK_PROTOCOL.md)
2. [Optimization Atlas](docs/optimization/BRAT-Voice-Optimization-Atlas.md)
3. [Engineering History](docs/history/BRAT-Voice-Engineering-History.md), especially its final dated entries
4. The passport and activity report for the active experiment branch

## Current technical target

- Streaming Qwen3-TTS 0.6B CustomVoice Q4_K_M.
- Device: POCO X7 Pro / rodin / MT6899 Dimensity 8400-Ultra / Android 17 API 37.
- Objective: reduce mathematical PCM-production time, not blindly optimize playback.
- Default: 4 CPU threads.
- AudioTrack threshold: 400 ms, frozen during compute tests.
- Permanent build invariant: DETAILED/SUMMARY journal selector, detailed capability retained in both modes, one final dump at end of session only.

## Current verified decisions

- ARM F16F32 runtime switch: no stable end-to-end gain; removed. Do not reintroduce without a new kernel hypothesis.
- DAC F16 weights + F32 compute: no proven speed win; do not label commit 83933af as legacy DAC F32.
- F16 convolution tunnel: MatMul remained F32; full native-F16 tunnel not achieved. In the recorded C build, SB F16 RTF 3.380 vs SB F32 3.072.
- Q8 Conv2D: loader loaded 0 of 26 expected weights; test did not reach a performance measurement.
- Config-A SnakeBeta 5 OFF / 5 ON: about 1–3% variable difference; no robust winner.
- 78fd reference: native RTF 2.217 / app RTF 2.235 / first chunk 509 ms. Separate from the user's remembered pre-DAC <2.0 build, whose exact identity remains unresolved.
- RTF 2.087 belongs to an older build with ARM runtime switch and no detailed journal.
- H-6d session: native 2.481 / app 2.532; F16F32 and NEON SnakeBeta were active; 1.96–1.98 was chunk cadence, not whole-session RTF.
- Clean F32 version 1148 / `0.3.5.10.6` built successfully in Voice CI #481 / run `51868999792`; user confirmed thermal regression at approximately 44 °C. Thermal effect is treated as continuous temperature-dependent degradation, not a threshold event: higher temperature progressively raises RTF; exact curve/slope not yet measured. Hot run is not the normal-temperature baseline. User reports no additional SB regression at high temperature; raw SB comparison remains confounded by FULL/SUMMARY block order.

## Активная последовательность математических оптимизаций — уточнение 2026-12-26

Gate-Up (packed Gate+Up / SwiGLU, Group B2) — предыдущий отдельный этап. Следующие работы выполнять строго по очереди:

1. **GEMM — EMLL integration branch active.** Ветка `experiment/gemm-emll-arm64-inference-2026-12-26`: EMLL v1.0 закреплён точным SHA; добавлен guarded F32×F32 путь в pinned GGML CPU MUL_MAT с маркером `[BRAT_EMLL_GEMM]`. Сборка и device validation pending; Q4_K_M projection kernels пока stock GGML. Следом — CI/build, runtime dtype/shape hits, correctness/PCM checks и POCO A/B. См. [EMLL candidate passport](docs/optimization/GEMM-EMLL-Candidate-Passport.md) и [integration activity](docs/activity/gemm-emll-arm64-inference-2026-12-26.md).
2. **MUL_MAT / GGML MatMul** — отдельный этап после GEMM: восстановить источник, изучить backend dispatch и точку интеграции; затем отдельный A/B.
3. **KleidiAI** — только после двух предыдущих этапов.
4. **ARM DotProd / SDOT**, включая K-Quant/Q8 kernels — после KleidiAI.

Первоисточники GEMM и MUL_MAT пока не восстановлены: не подставлять случайные библиотеки/ядра и не начинать реализацию по догадке. Сначала upstream URL/commit, лицензия, ARM64/Android совместимость, типы и shapes, зависимости, GGML insertion/dispatch point, fallback и тест корректности. Объединение GEMM + MUL_MAT возможно только после отдельных реализаций и A/B.

**Не включать в план выдуманный NEON F32 4×4 GEMM microkernel:** пользователь не выбирал и не утверждал такую технологию.

## Documentation rules

- The Atlas is the one technology/result catalogue.
- Engineering History is append-only chronology across branches.
- Assistant Work Protocol is the session-resume and build/test contract.
- Keep experiment-specific passports and raw logs in their source branches; link them from the consolidated records.
- No main-only rule. Do not copy a global checkpoint into every branch.
- Correct old errors explicitly; never silently erase history.


## Latest thermal finding — 2026-12-26

- Clean F32 APK 1148 tested at user-reported ~44 °C on POCO X7 Pro.
- User confirms device-level performance regression; user observes the whole phone is impaired at this temperature.
- User reports no additional SnakeBeta regression under the hot condition. Raw ON/OFF groups are mixed by journal mode/order; do not overstate causal proof.
- 20 syntheses completed; all 20 playback sessions completed, with 100 queue-starvation events recorded separately.
- Detailed report: [thermal test report](https://github.com/artemdavinchi-ai/BRAT-AI/blob/experiment/sb-cross-baseline-clean-1145-2026-12-26/docs/activity/thermal-test-clean-f32-44c-2026-12-26.md).


## Thermal model clarification — 2026-12-26

Do not describe thermal regression as beginning at a universal threshold. User's working model is continuous temperature-dependent degradation: each increase in device temperature can progressively worsen performance and raise RTF. The illustrative 26/27/30 °C figures are user-provided examples, not verified measurements from the hot-test JSONL; exact linearity/slope remains unmeasured. See the thermal report and latest Engineering History note.
