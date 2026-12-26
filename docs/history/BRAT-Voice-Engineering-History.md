# BRAT Voice — единая инженерная история

**Назначение:** непрерывная хронология всей инженерной работы над BRAT Voice, восстановленная из чекпоинтов, state-файлов, activity-журналов, паспортов экспериментов, CI и известных сырых логов. Новые записи добавляются в конец. Старые записи не переписываются задним числом; исправления добавляются отдельным пунктом с указанием, что именно было неверно.

## Принцип доказательности

Для каждого события отдельно фиксировать: намерение → изменение → source SHA → CI/build/artifact → установка/проверка на устройстве → runtime path proof → benchmark → вывод. Эти этапы не взаимозаменяемы.

Если точный SHA, APK или сырой лог не найден, прямо отмечать это. Воспоминание пользователя сохраняется как воспоминание, а не превращается в измеренный факт.

## 2026-12-20 — историческая сессия H-6d

- Сессия: `6d9ef5ac-feea-4459-8c8e-ba9bf23bd19d`, старт 17:31:24 UTC.
- Runtime markers: `BRAT_ARM_F16F32_HIT` / `ggml_vec_dot_f16_f32`, `BRAT_SNAKE_NEON_HIT` / `F32_polynomial_sin2`; CPU backend; 4 GGML threads; Talker/Codec split отсутствовал.
- Сильнейшая связь с исходниками: `d5822c2cdd9e1267f3c24feff758f1aa654f528c`; Voice CI #283 / run `50656592613` успешен. Artifact ID `17377958167`, SHA-256 `74a814866a7bba3331f84568dcd24e3f48cf7680d04eed674630573f6367ba33`. Связь сильная, но не криптографическая: JSONL не содержит APK SHA.
- End-to-end: 3.76 s аудио; native duration 9,327 ms; native RTF 2.481; app RTF 2.532.
- Часто цитируемые 1.96–1.98 — cadence чанков относительно 640 ms, а не полный RTF.
- Важное различие: H-6d уже содержал F16F32 vector-dot и NEON SnakeBeta. Это не strict all-F32 контроль.
- Этот факт позднее исправил прежнюю ошибочную трактовку H-6d как чистого F32/SnakeBeta OFF.

## 2026-12-21 — Q8 DAC и CPU affinity

- Создана ветка `experiment/dac-q8-0-weights`; серия коммитов добавляла Q8_0 conversion, im2col + mul_mat route, strict conversion guards и loader diagnostics.
- Ключевые коммиты ветки включали `77659f5`, `0ade4fc`, `8a23867`, `64e374b`, `ec30a45`, `da7ebed`, `6774dd0`; это история разработки, а не доказательство runtime coverage.
- Для обычных DAC Conv2D планировалось загрузить 26 Q8_0 convolution weights. Фактически loader ожидал 26, но загружал 0. Поэтому полноценный benchmark Q8 Conv2D не состоялся.
- Q8 ConvTranspose исторически показывал около 234.9 ms против прежних 231–232 ms в CodecStreamPerf. Контроль был недостаточно чистым для окончательного причинного вывода.
- Отдельная ветка `experiment/ggml-big-core-affinity` исследовала CPU affinity и pool placement. Позже стало ясно, что перенос нагрузки/overlap на ядра 4–7 способен создавать contention и throttling. Универсальный выигрыш affinity не доказан.
- Вывод: Q8 Conv2D — setup failure, не performance regression; Q8 ConvTranspose — слабый исторический сигнал, требующий повторного изолированного теста; affinity — не принимать как default.

## 2026-12-22 — диагностика, журнал и поиск честного baseline

- Работа велась вокруг диагностической ветки `diagnostics/qwen-current-max-journal-1140`, связанной с baseline-кандидатом `78fd4dbc32362285a06e9f43ac4b229369c0423e`.
- В документацию попали CI #394 / run `50968992268` (успешная диагностическая сборка), далее серии исправлений логирования, тесты FULL/SUMMARY, native journal и AudioTrack hot-path.
- Добавлялись app version, versionCode, Git SHA, GitHub run metadata; исправлялись per-synthesis ARM path markers; аудитировалась разница FULL/SUMMARY.
- В одном раннем наборе четыре app RTF были 2.248, 2.148, 2.060 и 1.974. 1.974 — лучший единичный результат, но не повторяемый clean baseline.
- В другой серии из девяти прогонов значения app RTF в файле были 2.192–2.412. OFF: 2 прогона, mean 2.323; ON: 7 прогонов, mean 2.2456. Разные размеры выборок, порядок и термальные/нагрузочные различия не позволяют приписать разницу ARM kernel.
- Во всех девяти прогонах отмечалось 5 starvation events; это не означало потерю всех PCM samples — в предыдущем разборе все 90,240 samples были воспроизведены.
- Старый checkpoint подчёркивал, что Talker/Codec не следует без доказательств переносить на малые ядра; реальная цель — end-to-end RTF и first audible output.
- Baseline 78fd: native RTF 2.217 / app RTF 2.235 / first chunk 509 ms; CI #200 / run `50558694738`. Сохранять отдельно от 1.974 и 2.087.
- FULL/SUMMARY — режимы диагностики, не оптимизации. Позднейшие сопоставимые серии не выявили устойчивого преимущества одного режима.
- Важный инженерный инвариант, закреплённый пользователем: подробный журнал остаётся в каждой сборке; пользователь выбирает DETAILED или SUMMARY; SUMMARY не вырезает реализацию журнала; полный dump — только один раз в конце сессии.

## 2026-12-23 — DAC precision experiments

- Началась серия DAC F16 convolution/weight/tunnel экспериментов в ветках `optimization/dac-f16-implementation-2026-12-23`, `optimization/dac-f16-full-2026-12-23`, `optimization/dac-f16-full-v2-2026-12-23`.
- В планах и реализациях уточнялись tensor storage types, im2col scratch, streaming contexts, residuals, bias, SnakeBeta и границы F32/F16 casts.
- Контракт full-F16 был скорректирован: ConvTranspose использовал F32 MatMul/col2im region; поэтому даже задуманная F16 convolution линия не была полностью F16 arithmetic.
- В source `a3556d5ef58c4d16784ab067fec7a86496a3f3d8` / CI #463 / run `51211801883` тестировались SnakeBeta F32 и F16 в F16 tunnel. Mean RTF: 3.072 для SB F32 и 3.380 для SB F16; F16 SB хуже примерно на 10% в этой сборке.
- Ветка `checkpoint/dac-f16-weights-2026-12-23` и коммит `83933af97dfc08cbf531f17e2226d507cbb2df2f` связаны с DAC F16 weights + F32 compute. 4T mean app RTF 2.699 (10 syntheses), 8T 3.111 (10); ожидаемые 30 runtime weight markers отсутствовали. Не продвигать как доказанный speedup.
- Q8/F16 эксперименты не должны менять baseline задним числом. Отдельные отчёты и исходники сохранить.

## 2026-12-24–25 — исправление происхождения конфигураций

- В старых документах смешались: чистая pre-DAC база, 78fd baseline, старый build с RTF 2.087, H-6d и DAC F16 weights/F32 compute.
- Пользователь прямо уточнил: RTF 2.087 относится к старой сборке с ARM runtime switch и без detailed journal. Это не доказательство stock-path build после удаления switch.
- Пользователь исправил маркировку `83933af...`: это не legacy DAC F32. Это DAC F16 weights с F32 вычислением. Ранее созданный паспорт, называвший его legacy F32, неверен и не должен использоваться как доказательство.
- Пользователь помнит более раннюю чистую pre-DAC сборку с RTF ниже 2.0, но точный SHA, APK identity и raw measurement пока не восстановлены.
- Следствие: не использовать короткие буквенные labels A/B/C без определения precision path. Для baseline в новых документах писать полное имя конфигурации.

## 2026-12-26 — SnakeBeta и новая документационная сборка

### Config-A + SnakeBeta series
- Ветка: `experiment/sb-config-a-f16weights-2026-12-26`.
- Version 1147 / `0.3.5.10.5`.
- Source commit `1c4bd974be7d120730ad5d20bc9d8c72cfa5da74`; CI #474 / run `51865490899` successful.
- Artifact ID `17879850861`; archive SHA-256 `82a3e6522963065da37b640c53e8628871bb19690375d5cbfcb8636c14bce95a`.
- Серия 5 OFF и 5 ON, path markers проверялись. Разница порядка 1–3% не была стабильной; вывод — значимый эффект не доказан, не объявлять победителя.
- Документ результатов: `docs/activity/experiment-config-a-f16weights-snakebeta-results-2026-12-26.md` на соответствующей экспериментальной ветке.

### Clean F32 thermal rebuild
- Ветка: `experiment/sb-cross-baseline-clean-1145-2026-12-26`.
- VersionCode 1148 / `0.3.5.10.6`; intended diff — только versionCode/versionName.
- Commit `148f95cc126a1930123ffe180d4d2b1f74da8ac5`; CI #477 / run `51868456480`.
- Повторная попытка CI завершилась `cancelled`; успешный APK/artifact не подтверждён. Не устанавливать и не ссылаться на него как на готовую сборку.
- Один предыдущий Config-A лог был загрязнён термальными условиями: телефон около 42 °C, cooler отключился во время зарядки. Такой прогон не является честным сравнением.

### Документационная архитектура
- Обнаружено, что инженерные документы последних дней действительно разбросаны по веткам: baseline, diagnostics, Q8, F16, affinity, SnakeBeta, checkpoints и activity logs.
- Ошибочная попытка сделать PR #25 с main-only «каноническим чекпоинтом» закрыта как не соответствующая задаче. PR #25 закрыт, не слит.
- Правильная модель: единая история и единый реестр собирают данные из всех веток; экспериментальные ветки сохраняют свои source/build/test artifacts. Не требовать main как единственное место и не копировать один глобальный чекпоинт в каждую ветку.

## Текущая инженерная позиция на конец 2026-12-26

1. Основная цель — ускорять математическое производство PCM, не подменять её настройкой AudioTrack.
2. 4 потока — стандарт.
3. AudioTrack threshold — 400 ms, заморожен на время MATH экспериментов.
4. Подробный journal + DETAILED/SUMMARY + final dump only at end — обязательная часть каждого build.
5. ARM runtime F16F32 switch не возвращать без новой технической гипотезы.
6. F16 DAC weights/F32 compute и full-F16 tunnel не продвигать как speed wins.
7. Q8 Conv2D не был честно измерен: loader 0/26.
8. F32 GEMM и F32 MatMul пока не получили независимые benchmarks.
9. SnakeBeta ON/OFF на Config-A дал лишь шум/неустойчивую разницу 1–3%.
10. Следующая работа начинается с восстановления точной текущей сборки и контрольного benchmark, затем узкий DAC profile. Не угадывать baseline по названию ветки.

## Формат новой записи (добавлять в конец)

### YYYY-MM-DD — краткое название работы

- **Задача / гипотеза:**
- **Категория и ID из Atlas:**
- **Исходная ветка / SHA:**
- **Изменения (ровно что менялось):**
- **Что оставалось неизменным:**
- **CI / run / artifact / APK SHA:**
- **Устройство / модель / voice / text / seed / threads:**
- **Диагностика FULL/SUMMARY:**
- **Термальные условия / зарядка / cooler:**
- **Число валидных прогонов:**
- **Native RTF / App RTF / TTFA / first chunk:**
- **Stage/kernel timings:**
- **PCM integrity / starvation / underrun / audio quality:**
- **Mean / median / spread:**
- **Validity / confounders:**
- **Результат и решение:**
- **Следующий шаг:**
- **Ссылки на raw logs и отдельный experiment report:**


## Архив первичных документов и веток-источников

Эти материалы сохранены в исходных ветках. Они являются первичными/поддерживающими записями; сводные выводы выше должны оставаться согласованными с ними. Не удалять их после консолидации.

| Область | Ветка / источник | Что там лежит |
|---|---|---|
| Общая инвентаризация и аудит | [docs/comprehensive-audit-2026-12-22](https://github.com/artemdavinchi-ai/BRAT-AI/tree/docs/comprehensive-audit-2026-12-22/docs/audits) | Предварительный список технологий, аудит репозитория и ранние ограничения. Atlas выше — нормализованная версия с поздними исправлениями. |
| Большой диагностический checkpoint | [diagnostics/qwen-current-max-journal-1140](https://github.com/artemdavinchi-ai/BRAT-AI/tree/diagnostics/qwen-current-max-journal-1140/docs/checkpoints) | Полный checkpoint 22.12, ранние RTF серии, FULL/SUMMARY, ARM switch, TTFA/underrun, диагностические исправления. |
| Q8_0 DAC | [experiment/dac-q8-0-weights](https://github.com/artemdavinchi-ai/BRAT-AI/tree/experiment/dac-q8-0-weights/docs/activity) | Loader, Q8 conversion, Conv2D 26/26 failure, diagnostics и activity commits. |
| CPU affinity | [experiment/ggml-big-core-affinity](https://github.com/artemdavinchi-ai/BRAT-AI/tree/experiment/ggml-big-core-affinity/docs/activity) | История pinning, cluster/pool placement и попыток устранения contention. |
| DAC F16 implementation | [optimization/dac-f16-implementation-2026-12-23](https://github.com/artemdavinchi-ai/BRAT-AI/tree/optimization/dac-f16-implementation-2026-12-23/docs/activity) | Патчи Conv2D, typed scratch/state, SnakeBeta precision, CI/build activity. |
| DAC F16 full / v2 | [optimization/dac-f16-full-v2-2026-12-23](https://github.com/artemdavinchi-ai/BRAT-AI/tree/optimization/dac-f16-full-v2-2026-12-23) | Исправленный precision contract: F16 convolution interfaces, F32 MatMul/col2im islands, conversion accounting. |
| Legacy baseline archive | [baseline/dac-f32-known-good-2026-12-23](https://github.com/artemdavinchi-ai/BRAT-AI/tree/baseline/dac-f32-known-good-2026-12-23) | Сохранённые benchmark JSONL и старый baseline passport. ВАЖНО: паспорт ошибочно связывает 83933af с legacy F32; SHA/label не использовать без исправления. |
| SnakeBeta Config-A series | [experiment/sb-config-a-f16weights-2026-12-26](https://github.com/artemdavinchi-ai/BRAT-AI/tree/experiment/sb-config-a-f16weights-2026-12-26/docs/activity) | Полный отчёт 5 OFF / 5 ON, CI #474, artifact и вывод об отсутствии устойчивого выигрыша. |
| Clean F32 thermal rebuild | [experiment/sb-cross-baseline-clean-1145-2026-12-26](https://github.com/artemdavinchi-ai/BRAT-AI/tree/experiment/sb-cross-baseline-clean-1145-2026-12-26/docs/activity) | APK 1148 успешно собран в CI #481 / run `51868999792`; тест при ~44 °C описан в thermal report. CI #477 был отменён, но поздний #481 успешен. |
| Ранние H-6d / SnakeBeta паспорта | [docs/voice-optimization-atlas-2026-12-26](https://github.com/artemdavinchi-ai/BRAT-AI/tree/docs/voice-optimization-atlas-2026-12-26/docs) | Исторические checkpoints и исправление H-6d: фактически F16F32 + NEON SnakeBeta, не all-F32. |
| Ошибочная main-only попытка | [PR #25](https://github.com/artemdavinchi-ai/BRAT-AI/pull/25) | Закрыт без merge как не соответствующий требуемой архитектуре. |

## Что осталось восстановить из первичных данных

1. Точный SHA + APK + raw JSONL той самой clean pre-DAC сборки, которую пользователь помнит с RTF ниже 2.0.
2. Исправленную привязку golden baseline passport к реальному source precision path; не использовать ошибочную запись 83933af как all-F32.
3. Полную первичную математику/статистику для ранних Q8 ConvTranspose и affinity тестов, если эти темы снова станут приоритетными.
4. Точный результат старого chunk queue reordering / first-output sensor теста; пока это пользовательское воспоминание без восстановленного источника.



## 2026-12-26 — clean F32 thermal test at approximately 44 °C

- **Tested build:** BRAT Voice versionCode 1148 / `0.3.5.10.6`, branch `experiment/sb-cross-baseline-clean-1145-2026-12-26`, successful Voice CI #481 / run `51868999792`, head `14e9336043fadc1efbae29e6ba75e3e934060348`. This is the clean F32 rebuild, not Config A / F16 DAC weights + F32 compute.
- **Device and runtime:** POCO X7 Pro Global / 2412DPC0AG / rodin / MT6899 / Android 17 API 37; Qwen3-TTS 0.6B CustomVoice Q4_K_M; 4 CPU threads; Ryan; fixed seed 42; same Russian 44-character test phrase; streaming; experimental ARM F16F32 switch OFF.
- **Thermal condition:** user reports approximately **44 °C** during the test and confirms a performance regression. User's qualitative observation: the entire phone behaves poorly at this temperature, not just BRAT Voice. This supports treating the result as a device-level thermal issue; the JSONL does not include thermal sensor readings, CPU frequencies, or throttle-state telemetry, so the precise mechanism is not proven. Do not interpret 44 °C as a threshold or onset temperature. The user's model is continuous temperature-dependent degradation: increasing temperature progressively worsens performance / raises RTF; there is no assumed universal trigger point. The illustrative 26 °C (<2.0 RTF), 27 °C (~2.01), and 30 °C (~2.1) values are the user's explanation, not measurements in this test. The actual response curve and linearity remain unquantified.
- **20 syntheses / app RTF:**

| Journal | SB | n | Mean | Median | Range | Mean first chunk |
|---|---:|---:|---:|---:|---:|---:|
| FULL | OFF | 5 | 2.3050 | 2.289 | 2.227–2.392 | 510 ms |
| FULL | ON | 5 | 2.5522 | 2.609 | 2.383–2.674 | 634 ms |
| SUMMARY | ON | 5 | 2.7868 | 2.748 | 2.586–3.030 | 690 ms |
| SUMMARY | OFF | 5 | 2.9506 | 2.965 | 2.693–3.098 | 746 ms |

- Block order was FULL/SB OFF → FULL/SB ON → SUMMARY/SB ON → SUMMARY/SB OFF. The FULL block makes SB ON look slower; the SUMMARY block makes SB ON look faster. Pooled means are 2.6695 (ON) vs 2.6278 (OFF), around 1.6% apart, but are confounded by journal mode and block order. The raw series does not isolate a causal SB effect.
- **User's SB observation:** user confirms there was no additional SnakeBeta regression at elevated temperature. Preserve this operational observation; do not rewrite it as a statistically proven no-effect result given the mixed raw blocks.
- Playback diagnostics: all 20 playbacks completed; 100 total `PCM_QUEUE_STARVATION` events, with 5 starvation events and 5 AudioTrack underruns in each playback. Keep these separate from synthesis RTF and do not infer that playback caused the compute regression.
- **Decision:** thermal regression is user-confirmed and should be treated as continuous temperature dependence, not threshold activation; hot measurements are not the normal-temperature clean F32 baseline. If a numerical thermal delta is needed, repeat the same APK/configuration at cool and hot conditions while recording device temperature, charging/cooler state, and preferably CPU frequency/thermal status. Keep SnakeBeta and journal mode fixed during that A/B.
- Full report: [thermal test report](https://github.com/artemdavinchi-ai/BRAT-AI/blob/experiment/sb-cross-baseline-clean-1145-2026-12-26/docs/activity/thermal-test-clean-f32-44c-2026-12-26.md); raw JSONL: [Claer build thermic.jsonl](https://github.com/artemdavinchi-ai/BRAT-AI/blob/main/scrin/Claer%20build%20thermic.jsonl).



## 2026-12-26 — clarification of thermal-regression model

The user explicitly corrected the interpretation: there is **no universal temperature threshold** at which thermal regression suddenly begins. Performance degradation is understood as a continuous function of the device's current thermal state: even a small temperature increase can worsen performance, and higher temperature progressively increases RTF. The user described this as directly proportional in practical terms.

Illustrative values supplied by the user — around 26 °C with RTF below 2.0, 27 °C around 2.01, and 30 °C around 2.1 — explain the expected trend; they are not extracted measurements from the 44 °C JSONL and do not establish a fitted linear law. Until a multi-point controlled series exists, document the relationship as monotonic / temperature-dependent and leave its exact shape and slope unmeasured. Future thermal characterization should use several stabilized temperature points, not a binary threshold search.

Correction to prior wording: references to 44 °C as "not a universal threshold" were still too threshold-centric. 44 °C is simply the temperature observed in this run, at which degradation was pronounced.


## 2026-12-26 — Correction: approved order for the next math technologies

The user clarified the actual plan that follows the Gate-Up stage. Gate-Up (packed Gate+Up / SwiGLU, including Group B2) is the preceding, separate workstream. It is not to be conflated with the next technologies.

The approved order is:

1. **GEMM** — first. Recover the exact external source/project previously found online, inspect its original implementation, license, Android ARM64 compatibility, supported dtypes/shapes, dependencies, and the concrete integration point in the current GGML/Qwen runtime. Prepare an integration passport, then implement and benchmark independently.
2. **MUL_MAT / GGML MatMul** — second, only after the independent GEMM stage. Recover its exact external source, inspect GGML operator/backend dispatch and integration requirements, then implement and benchmark independently.
3. **KleidiAI** — third, after GEMM and MUL_MAT.
4. **ARM DotProd / SDOT**, including K-Quant/Q8 dot paths — fourth, after KleidiAI.

GEMM and MUL_MAT must not be collapsed into one initial implementation or benchmark. A combined test is allowed only after both standalone paths have been integrated and measured. The external primary sources for GEMM and MUL_MAT have not yet been recovered in this correction; no upstream project/library is asserted until its source is verified.

**Explicit correction:** the previously documented “NEON F32 4×4 multi-output GEMM microkernel” was not part of the user's plan and was not approved. Remove it from the active inventory/ideas and do not reintroduce it as a presumed technology. This was an assistant-introduced error, not a user-selected direction.

The next task is source recovery and integration-path analysis for GEMM, not another Gate-Up change, DAC optimization, or an invented NEON kernel.


## 2026-12-26 — GEMM candidate selected: EMLL

The first concrete GEMM candidate is **EMLL (Edge Machine Learning Library)**: https://github.com/netease-youdao/EMLL. Its v1.0 usage guide is https://github.com/netease-youdao/EMLL/blob/v1.0/doc/Usage_EN.md. License: Apache-2.0. The project provides a C/static-library model, AArch64/Android build path and FP32/FP16/int8 GEMM interfaces. It is an old, archived project and has no demonstrated tuning for the target Dimensity 8400 / Cortex-A725 device.

This selection is limited to source audit and isolated benchmark preparation. It is **not** approval to integrate EMLL into BRAT and is not evidence of a speedup. The current Qwen3-TTS model is Q4_K_M; EMLL does not directly consume GGML Q4_K/Q5_K/Q6_K block-quantized weights. Runtime tensor-type/shape inventory is therefore a mandatory first gate. No per-inference dequantization path is to be assumed.

The EMLL SGEMM output is column-major. A possible mapping to GGML's contiguous row-major result using the transposed identity C^T = B^T × A^T is only an addressing/layout hypothesis; it must be validated against a GGML reference across non-square shapes, strides, tails and beta modes before claiming a zero-copy bridge. This does not propose a physical transpose or additional mathematical operation.

The first benchmark must also prove whether EMLL was compiled serial-only or with OpenMP. BRAT has GGML_OPENMP=OFF; avoid nested thread pools. Preserve the clean F32 + FULL/SUMMARY journal foundation, 4-thread default, final end-of-session dump and AudioTrack 400 ms. No ARM runtime switch and no playback changes.

Detailed gate sequence and decision: [GEMM-EMLL-Candidate-Passport.md](../optimization/GEMM-EMLL-Candidate-Passport.md). Next technology remains MUL_MAT / GGML MatMul, only after this GEMM candidate has been independently evaluated.
