# BRAT Voice / Qwen3-TTS — инвентаризация вариантов оптимизации

**Дата:** 2026-12-22  
**Назначение:** единый перечень технологий и подходов, которые встречались в истории BRAT Voice / Qwen3-TTS, чтобы затем провести повторные изолированные A/B-проверки и построить дерево совместимых комбинаций.

> **Статус документа: предварительный инвентарь, не финальный доказательный реестр.** Список собран по доступным веткам, activity-документам, техническим отчётам, CMake-патчерам и известным коммитам. Наличие технологии в этом списке не означает, что она успешно собиралась, была включена в финальный runtime или дала ускорение. Для каждой позиции требуется привязка к точному commit SHA и проверка текущего состояния исходников перед повторным экспериментом. Некоторые пункты — отдельные уровни одной системы, а не независимые оптимизации.

## Правила повторной проверки

1. Одна технология / одно изменение за один экспериментальный билд.
2. Один и тот же тестовый сценарий и одинаковые условия.
3. Несколько повторных прогонов; не делать вывод по одной цифре.
4. Сравнение с зафиксированным baseline.
5. Отдельно фиксировать TTFA, native RTF, app RTF, длительность стадий, starvation/underrun, стабильность и точность, когда это применимо.
6. Результат классифицировать как: ускорение подтверждено; замедление; значимого эффекта нет; результат шумный/неопределённый; тест не состоялся; только обсуждалось.
7. Не объединять новые или непроверенные изменения до их отдельной проверки.
8. После одиночных проверок строить дерево зависимостей и совместимости. Комбинации проверять отдельно, не перемножать механически все варианты.
9. Все результаты заносить в `state.md`, исторические события — в аудит, текущие открытия и контекст — в чекпоинт-журнал.

## 1. Вычислительные ядра и математика

| ID | Вариант | Что представлял собой | Известный статус / результат |
|---|---|---|---|
| MATH-01 | ARM NEON FP16×F32 Vector Dot | ARM-ядро для умножения F16-весов на F32-активации. | Фактический dispatch подтверждён маркерами HIT/STOCK_PATH, но ускорение полного синтеза не доказано. В сериях на 4 и 8 потоках ON не показывает стабильного выигрыша; в 8-поточной серии средний RTF ON хуже OFF в FULL и SUMMARY. Решение на 2026-12-23: не использовать в активной конфигурации; отложено до принципиально другого варианта реализации/новой гипотезы. |
| MATH-02 | KleidiAI / ARM DotProd / SDOT | Использование ARM Dot Product для ускорения квантованных операций GGML. | Реализовывались маршрутизация и проверки CPU-возможностей. Чистого отдельного A/B-выигрыша в доступных итогах нет. |
| MATH-03 | K-Quant Dot Products через SDOT | Перенаправление K-quant операций на runtime SDOT dispatch. | Реализовывалось; добавлялась диагностика фактического маршрута. Отдельный устойчивый выигрыш не установлен. |
| MATH-04 | NEON SnakeBeta | Замена стандартных вычислений SnakeBeta собственным NEON-вариантом с FMA и полиномиальной аппроксимацией. | Код внедрялся, исправлялись Horner chain и range reduction; позднее применялся для batched streaming graphs. Изолированный эффект требует повторной проверки. |
| MATH-05 | DAC Q8_0 ConvTranspose | Переквантование весов transposed convolution, padding до Q8-блоков, вычисление через GEMM. | Q8-путь запускался, но CodecStreamPerf не показал выигрыша: около 234,9 мс против прежних 231–232 мс. |
| MATH-06 | DAC Q8_0 обычные свёртки | Перевод 26 обычных DAC convolution weights в Q8_0 и схема im2col → mul_mat. | Тест полной конвертации не состоялся: загрузчик ожидал 26 весов, загрузил 0. Это не доказательство медлительности Q8. |
| MATH-07 | Q8_0 Pointwise Matrices | Расширение Q8-маршрута на pointwise-матрицы и блоки ConvTranspose. | Реализация присутствовала в экспериментальной линии; самостоятельный выигрыш не подтверждён. |
| MATH-08 | DAC F32 legacy math — golden baseline | Исходный DAC F32 вычислительный путь без F16 tunnel/конверсий экспериментальной реализации. | **Принят как текущий known-good baseline**: commit `83933af97dfc08cbf531f17e2226d507cbb2df2f`, 4 threads, 10 syntheses, mean app RTF 2.699, mean summed DAC Conv2D profiler time ~5,283 ms. См. раздел 13 и golden-baseline checkpoint. |
| MATH-09 | Packed Talker Gate-Up / SwiGLU | Объединение gate и up проекций в один ggml_mul_mat вместо двух отдельных матмулов. | Реализовано, добавлялись маркеры попадания и fallback; затем отключено коммитом 5efd4a90. Доказанного ускорения нет. |
| MATH-10 | GEMM / Mul-Mat Optimization | Работа с матричными умножениями, маршрутизацией ядер, workers и размерами матриц. | Диагностика и отдельные экспериментальные подходы существовали. Универсальный быстрый GEMM-путь с подтверждённым выигрышем не установлен. |
| MATH-11 | ARM64 NEON F32 4×4 multi-output GEMM microkernel | Предложенное ядро для переиспользования данных и вычисления нескольких выходов за проход. | Предложение/план; не считать подтверждённой внедрённой оптимизацией без проверки коммитов и исходников. |

## 2. CPU, потоки и распределение нагрузки

| ID | Вариант | Что представлял собой | Известный статус / результат |
|---|---|---|---|
| CPU-01 | CPU Thread Count Tuning | Управление числом GGML workers, включая BRAT_QWEN_CPU_THREADS. | Рабочий стандарт — 4 потока. 8 потоков проверены отдельной серией из 20 синтезов и оказались заметно медленнее сопоставимой 4-поточной серии. Для каждой будущей оптимизации проверять 8 потоков дополнительно только тогда, когда технология действительно CPU/math-bound и число потоков релевантно. Это не универсальный sweep 1–8 и не основание менять default. |
| CPU-02 | Global CPU Affinity | Привязка GGML workers к производительным ядрам Dimensity. | Глобальная affinity отключалась после проблем со streaming; повторять только отдельным экспериментом. |
| CPU-03 | Per-Pool CPU Affinity | Раздельная привязка Talker и Codec к разным CPU-группам. | Реализовывались динамическое определение доступных CPU, частотных уровней и масок. Независимый выигрыш не установлен. |
| CPU-04 | PoolRole: TALKER / CODEC | Разделение ролей вычислительных пулов внутри GGML. | Реализовано; позволяет отдельно управлять CPU-пулами. |
| CPU-05 | Codec / Talker Worker Separation | Разделение выполнения Codec и Talker по независимым backend contexts. | Реализовывалось в async-линии для безопасного параллельного исполнения. |
| CPU-06 | Dedicated Codec Worker | Выделенный последовательный worker для операций PipelineCodec. | Ранняя реализация отключалась из-за нестабильности; позднее появилась более защищённая bounded-реализация. |
| CPU-07 | Worker Count Partitioning | Разделение доступных потоков между Codec и Talker. | В документации встречалась конфигурация Codec — 2 workers, Talker + CodePredictor — 2 workers. Это кандидат, не доказанный оптимум. |

## 3. Параллелизм и архитектура синтеза

| ID | Вариант | Что представлял собой | Известный статус / результат |
|---|---|---|---|
| PIPE-01 | Bounded Async Codec Worker | Асинхронный Codec через отдельную очередь и worker. | Реализовывался; ранняя версия отключалась из-за нестабильности. |
| PIPE-02 | Codec / Talker Pipeline Overlap | Пока Codec декодирует предыдущую порцию, Talker генерирует следующую. | Архитектура overlap реализовывалась; независимое преимущество по RTF не доказано. |
| PIPE-03 | Separate GGML Backend Contexts | Раздельные вычислительные контексты Talker и Codec. | Реализовывалось для исключения конфликтов общего graph/threadpool state. |
| PIPE-04 | Bounded Worker Queues | Ограничение очередей и числа незавершённых задач. | В одной из реализаций указаны две позиции для PCM handoff и две outstanding-задачи Codec worker. |
| PIPE-05 | Stateful Codec Ownership | Все операции изменения состояния Codec принадлежат одному worker. | Реализовывались FIFO, барьеры и контроль жизненного цикла. |
| PIPE-06 | First T=1 Synchronous Flush | Первый Codec flush синхронный для защиты времени первого PCM. | Архитектурное решение присутствовало; влияние на TTFA требует замера. |
| PIPE-07 | Incremental PCM Handoff | Передача PCM порциями, не ожидая полного синтеза. | Реализовано в голосовом контуре. |
| PIPE-08 | Dedicated PCM Producer | Отдельный поток между native callback и PCM accumulator. | Реализовывался для выноса тяжёлой передачи/журналирования из native callback. |
| PIPE-09 | Bounded PCM Accumulator | Ограниченная очередь аудиоданных с контролем заполнения и давления. | Реализовано. |
| PIPE-10 | Streaming AudioTrack | Начало воспроизведения по мере поступления PCM. | Реализовано; может снижать задержку начала речи, но не гарантирует снижение вычислительного RTF. |

## 4. Модели, форматы и альтернативные движки

| ID | Вариант | Что представлял собой | Известный статус / результат |
|---|---|---|---|
| MODEL-01 | Qwen3-TTS 0.6B CustomVoice Q4_K_M | Основной локальный голосовой движок. | Основная линия. Известная контрольная конфигурация: qwen3-tts-0.6b-customvoice-q4-k-m. |
| MODEL-02 | Qwen3-TTS Q8 варианты | Повышение точности/изменение формата Talker или отдельных компонентов. | Обсуждалось/рассматривалось; полноценного сравнительного теста нет. |
| MODEL-03 | F16 / BF16 веса и операции | Использование низшей точности в отдельных вычислительных участках. | ARM F16×F32 vector-dot не дал доказанного ускорения и исключён из активной конфигурации. Экспериментальный DAC F16/tunnel путь собран и проверен на устройстве; в записанных сериях он уступает legacy DAC F32 baseline. Не продвигать в active config. BF16 остаётся отдельным непроверенным кандидатом; не смешивать с результатом DAC F16. См. раздел 13. |
| MODEL-04 | Q8_0 repack / quantization | Переквантование отдельных весов и подготовка данных для Q8-ядер. | Частично реализовывалось; готовность различается по компонентам. |
| MODEL-05 | Pure C Engine | Отдельная реализация Qwen на ARM64 с собственным native runtime, Safetensors, JNI и CPU kernels. | Изолированная экспериментальная линия; сравнение с основным движком не завершено. |
| MODEL-06 | Piper | Piper runtime и голоса для отдельного TTS-контура. | Реализовывался как отдельный TTS runtime; не считать оптимизацией Qwen. |
| MODEL-07 | Sherpa-ONNX | Android runtime, включая Piper-совместимые сценарии и другие модели. | Интеграционный runtime/альтернативный движок. |
| MODEL-08 | Supertonic | Подключение через Sherpa ONNX runtime adapter. | Интеграционный кандидат; не основной Qwen runtime. |

## 5. GPU и альтернативные backend

| ID | Вариант | Что представлял собой | Известный статус / результат |
|---|---|---|---|
| GPU-01 | Android Vulkan Backend | Vulkan backend, выбор устройства, JNI-переключение и диагностика исполнения GGML nodes. | Линия впоследствии снималась/удалялась; подтверждённого выигрыша полного синтеза нет. |
| GPU-02 | CPU vs Vulkan | Сравнение архитектурных возможностей и подготовка отдельных сборок. | Доказанного превосходства GPU над CPU в полном синтезе нет. |
| GPU-03 | GGML Android CPU Variants | Динамическая загрузка CPU-вариантов GGML для runtime DotProd dispatch. | Инфраструктура реализовывалась; отдельный устойчивый результат не зафиксирован. |

## 6. Аудиопередача, воспроизведение и задержки

Эти изменения могут влиять на TTFA, непрерывность и starvation, но не обязательно ускоряют саму нейросеть.

| ID | Вариант | Что представлял собой | Известный статус / результат |
|---|---|---|---|
| AUDIO-01 | Native → Java PCM overhead reduction | Сокращение лишней работы при передаче полной аудиоволны. | Направление оптимизации присутствовало; точный отдельный эффект требует замера. |
| AUDIO-02 | Bounded PCM Producer queue | Отделение генерации аудио от передачи в AudioTrack. | Реализовывалось. |
| AUDIO-03 | PCM Accumulator | Накопление аудиоданных с ограничением размера очереди. | Реализовано. |
| AUDIO-04 | AudioTrack first-chunk startup | Запуск воспроизведения после получения первого пригодного PCM. | Реализовано. |
| AUDIO-05 | Chunk size tuning | Управление размерами PCM-порций. | Настраивалось/обсуждалось; требуется отдельный контролируемый sweep. |
| AUDIO-06 | AudioTrack buffer tuning | Настройка размера буфера и поведения очереди. | Настраивалось; не смешивать с вычислительными тестами. |
| AUDIO-07 | Playback polling | Проверка состояния воспроизведения; в текущей архитектуре встречался опрос с интервалом 5 мс. | Реализовано; влияние на нагрузку требует отдельного измерения. |
| AUDIO-08 | Playback start sensor | Определение готовности аудио к запуску. | Реализовано в аудиоконтуре. |
| AUDIO-09 | PCM starvation / underrun handling | Диагностика и контроль нехватки аудиоданных. | Диагностика присутствует; starvation фиксировался в прогонах. |
| AUDIO-10 | AudioTrack threshold | Порог запуска/передачи аудио. | Зафиксированное значение 400. Не менять в текущей серии без отдельного решения. |

## 7. Диагностика и стоимость измерений

Диагностические механизмы сами по себе не являются ускорениями, но могут влиять на измеряемую производительность.

| ID | Вариант | Что представлял собой | Известный статус / результат |
|---|---|---|---|
| DIAG-01 | FULL / SUMMARY diagnostics | Полный журнал против облегчённого режима. | Оба режима присутствуют; чистое сравнение SUMMARY ещё требуется. |
| DIAG-02 | Удаление per-chunk allocations | Отказ от построения подробных объектов событий на каждом аудиокуске. | Направление оптимизации hot path реализовывалось. |
| DIAG-03 | Удаление RMS / Peak / PCM scan из hot path | Перенос дорогой аудиодиагностики из рабочего пути. | Реализовывалось/обсуждалось в облегчении диагностики; точный вклад не выделен. |
| DIAG-04 | Native profiling | Измерение стадий Talker, CodePredictor, Codec и DAC. | Используется для профилирования. |
| DIAG-05 | GEMM worker tracing | Диагностика матричных вычислений и workers. | Реализовывалось. |
| DIAG-06 | Codec phase profiling | Разделение времени на build, allocation, upload, compute и readback. | Диагностическое направление. |
| DIAG-07 | PCM handoff profiling | Измерение очередей и задержек между producer и consumer. | Диагностическое направление. |
| DIAG-08 | Post-synthesis dump | Перенос сериализации и экспорта журнала за пределы вычислительного участка. | Предусматривалось/реализовывалось как способ уменьшить влияние диагностики. |

## 8. Обсуждалось или планировалось, но не считать внедрённым

| ID | Вариант | Суть | Статус |
|---|---|---|---|
| IDEA-01 | Stateful Incremental Decoding | Сохранение состояния декодирования между шагами вместо повторного полного декодирования. | Обсуждалось; в основной движок не интегрировано по доступным подтверждениям. |
| IDEA-02 | Speculative CodePredictor Decoding | Предсказание нескольких следующих кодов с последующей проверкой. | Не портировано в текущий CPU GGML runtime. |
| IDEA-03 | NEON F32 4×4 multi-output GEMM microkernel | Собственное ARM64-ядро с повторным использованием данных. | Предложение, не подтверждённая реализация. |
| IDEA-04 | Q8 Talker / tokenizer independent sweep | Отдельное сравнение квантования Talker и tokenizer/codec. | Требует постановки тестов. |
| IDEA-05 | BF16 DAC / Matmul | Проверка BF16 на конкретных DAC и матричных операциях. | Кандидат, отдельный тест не подтверждён. |
| IDEA-06 | Thread sweep 1–8 | Подбор числа CPU workers при одинаковом сценарии. | Полный контролируемый sweep не подтверждён. |
| IDEA-07 | Полная Vulkan/CPU сравнительная серия | Сравнение полного синтеза на двух backend. | Доказательная серия не подтверждена. |

## 9. Основные исторические ветки и известные контрольные точки

Ниже — ориентиры, встречавшиеся в документации и предыдущих контрольных снимках. SHA указаны сокращённо; перед повторным использованием необходимо проверить их через GitHub и не трактовать их автоматически как текущие HEAD веток.

| Ветка | Назначение | Известный контрольный SHA |
|---|---|---|
| `feature/brat-voice-system` | Архитектура Voice System, Sherpa, Piper | `f30e4c76` |
| `feature/brat-qwen3-tts-prototype` | Первоначальная интеграция Qwen3-TTS | `1c6040d7` |
| `feature/brat-resource-orchestrator` | Основной Qwen runtime, ARM, SDOT, streaming, диагностика | `1fd2c472` |
| `experiment/ggml-big-core-affinity` | CPU affinity и PoolRole | `f3425a6a` |
| `experiment/dac-q8-0-weights` | DAC Q8, im2col и GEMM | `5bb6aed4` |
| `experiment/qwen-buffered-studio` | Async Codec, packed Talker и studio | `d8d006e9` |
| `experiment/qwen-pure-c-engine` | Альтернативный native C/ARM64 runtime | `3e879d61` |
| `release/qwen-best-rtf` | Исторические релизные кандидаты | `cdaf991` |

### Известные коммиты для поиска происхождения

- ARM FP16 vector dot: [51f10f217347bba98c693a15a5b05ebd45bb51d6](https://github.com/artemdavinchi-ai/BRAT-AI/commit/51f10f217347bba98c693a15a5b05ebd45bb51d6)
- NEON SnakeBeta: [ce8a91daf4](https://github.com/artemdavinchi-ai/BRAT-AI/commit/ce8a91daf4)
- K-quant SDOT dispatch: [24e00bf125635f53846443d2bda9718315d50c5e](https://github.com/artemdavinchi-ai/BRAT-AI/commit/24e00bf125635f53846443d2bda9718315d50c5e)
- Async Codec stage: [8b39e8eb7dab478ef433dfecb58f9c5de9f4705e](https://github.com/artemdavinchi-ai/BRAT-AI/commit/8b39e8eb7dab478ef433dfecb58f9c5de9f4705e)
- Separate Codec backend: [ad58cbd43d](https://github.com/artemdavinchi-ai/BRAT-AI/commit/ad58cbd43d)
- Packed Talker Gate-Up: [9f93dfe7d3](https://github.com/artemdavinchi-ai/BRAT-AI/commit/9f93dfe7d3)
- Disable packed Talker Gate-Up: [5efd4a906c00f256b02527a6c6283648828f3be8](https://github.com/artemdavinchi-ai/BRAT-AI/commit/5efd4a906c00f256b02527a6c6283648828f3be8)
- DAC Q8_0: [77659f5c813f59e5cbbaf80ef750088ce997cd20](https://github.com/artemdavinchi-ai/BRAT-AI/commit/77659f5c813f59e5cbbaf80ef750088ce997cd20)
- Big-core affinity: [75c800646e311edafe9abbf46b7b9cd481ee24b2](https://github.com/artemdavinchi-ai/BRAT-AI/commit/75c800646e311edafe9abbf46b7b9cd481ee24b2)

## 10. Предварительный вывод

Инвентарь содержит **55 пронумерованных вариантов/механизмов**, включая вычислительные ядра, CPU-настройки, архитектуру конвейера, аудиопередачу, диагностику и альтернативные runtime. Это не 55 доказанных ускорений и не 55 независимых переключателей.

Ключевые пробелы:
- Для части технологий есть реализация, но нет чистого независимого A/B.
- Некоторые тесты не состоялись из-за загрузчика/формата весов.
- Некоторые технологии были отключены после нестабильности или отсутствия выигрыша.
- Несколько пунктов — архитектурные механизмы, которые нельзя честно оценить одним числом RTF.
- Взаимодействия между оптимизациями пока не описаны полностью.

**Следующий этап — превратить этот инвентарь в реестр экспериментов.** Для каждой технологии определить точный commit, состояние кода, флаг/патч включения, зависимости, baseline, сценарий, число прогонов, среднее/медиану/разброс, TTFA, native/app RTF, starvation и точность. Только после одиночных проверок строить дерево комбинаций.

Главный принцип остаётся неизменным: **одна технология — один эксперимент — много тестов — сравнение.**


## 11. Итог отдельной серии ARM F16×F32 и CPU thread count — 2026-12-23

### Решение по числу потоков
- Основной рабочий режим BRAT Voice — **4 CPU threads**.
- 8 потоков проверять дополнительно для каждой оптимизации только при наличии технического основания: вычислительная/математическая нагрузка на CPU и правдоподобное влияние числа workers на конкретный путь.
- Восемь потоков не являются универсальным default и не должны автоматически добавляться к тестам технологий, на которые thread count не влияет.

### 8-thread log
- Файл: `23.12.26 Брат тест 00.06.jsonl`.
- Session UUID: `ae0029c5-e311-4af5-b214-20dab9bf49a4`.
- 14,774 records, 0 dropped; SHA-256: `ae1d4eef68de959ad52173285c721d86f00b2431a21ada04b532373b1034f7f0`.
- APK 1142 / 0.3.5.10.0; source SHA `2c2caac9a65eeb92d3107235c554009fa24419ed`; CI #421 / run ID `51158659341`.
- Device: Xiaomi 2412DPC0AG / rodin, Android 17 / SDK 37, MT6899, arm64-v8a.
- All four LOAD_COMPLETED records report `requestedCpuThreads=8`.
- 20 syntheses: 10 FULL and 10 SUMMARY; 5 ARM OFF and 5 ARM ON within each journal mode.

| Journal | ARM | Mean app RTF | Median app RTF | N |
|---|---|---:|---:|---:|
| FULL | OFF | 2.7586 | 2.619 | 5 |
| FULL | ON | 2.8268 | 2.589 | 5 |
| SUMMARY | OFF | 2.7040 | 2.738 | 5 |
| SUMMARY | ON | 2.7310 | 2.618 | 5 |

Earlier 4-thread series: FULL/OFF 2.228; FULL/ON 2.218; SUMMARY/OFF 2.131; SUMMARY/ON 2.327. Across these sessions, 4 threads are the better operating choice. Keep 4 as the default.

### ARM F16×F32 conclusion
- Actual vector-dot dispatch was confirmed: 570 `BRAT_ARM_F16F32_HIT` markers and 570 `BRAT_ARM_F16F32_STOCK_PATH` markers.
- The markers establish execution-path selection, not end-to-end acceleration.
- ARM ON does not improve mean app RTF in either 8-thread journal group; the 4-thread results likewise do not establish a stable speedup.
- **Status: tested; dispatch verified; acceleration not demonstrated; excluded from active configuration / not used for now.**
- Do not describe this as a DAC convolution F16 result. The test covers the ARM F16×F32 vector-dot kernel only.

### Journal-mode conclusion
- FULL and SUMMARY results do not show a consistent direction across ARM states or thread-count series.
- **No meaningful journal-mode performance influence was demonstrated.** Do not infer a journal-related gain from the observed differences.

### Playback
- All 20 playback sessions completed.
- 100 PCM queue-starvation / AudioTrack underrun events total (5 per run); track separately from compute-kernel performance.



## 12. Реализация DAC convolution weights в F16 и удаление ARM F16×F32 toggle — 2026-12-23

### Изменение
- Implementation branch: `optimization/dac-f16-full-2026-12-23`.
- Source commit: `25d197bc0cfba455f4968704f35d2762edc2464b`.
- Все регулярные DAC convolution kernels проходят через проверяемый F16 loader на базе `gf_load_conv`.
- DAC transposed-convolution weights после обязательной перестановки в GGML layout также сохраняются как F16.
- По структуре закреплённой версии DAC ожидается 30 F16 convolution-weight tensors на загрузку: 26 обычных conv weights и 4 transposed-conv matrices.
- Добавлены записи `[BRAT_DAC_WEIGHT]` с исходным и runtime типом каждого веса.
- Экспериментальный ARM F16×F32 toggle удалён из UI, Kotlin runtime/API и JNI; CMake больше не внедряет custom ARM dot kernel. Добавлена очистка прежней инъекции для повторно используемого FetchContent source tree.

### Точная граница реализации
- F16 применяется ко всем DAC convolution kernel weights.
- Это не означает, что весь DAC graph стал F16: activations, convolution biases, graph outputs и accumulation остаются F32 там, где этого требует контракт pinned Qwen/GGML operations.
- Не классифицировать это как F16 activation/accumulation graph.

### Статус
- Статическая проверка трансформации выполнена относительно закреплённой upstream-версии `qwentts.cpp` commit `f7e9ad57e01b2fb6a3f55785d683e09a19cc0153`.
- Kotlin/JNI streaming signature согласована после удаления ARM boolean parameter.
- Документационный workflow #1207 / run ID `51172945964` завершился успешно; он не является Voice System CI build.
- **Не подтверждено:** native compilation, APK artifact, загрузка модели на POCO, 30 runtime F16 markers, качество голоса и изменение RTF.

### Статус после последующей проверки
- Эта ранняя implementation-запись superseded результатами раздела 13.
- Не использовать список следующих проверок выше как активный план DAC F16: экспериментальная F16/tunnel линия уже получила runtime-сравнение и не была выбрана как рабочая конфигурация.
- Сохранить реализацию и логи как историю эксперимента; не переносить её в golden baseline.



## 13. DAC F32 baseline и результат экспериментального DAC F16/tunnel — 2026-12-23

### Контрольная конфигурация A — legacy DAC F32

- Source commit: `83933af97dfc08cbf531f17e2226d507cbb2df2f`.
- Voice CI #429 / run ID `51177239524`: completed / success; signed Release APK artifact ID `17598201029`.
- APK SHA-256: `4df7434a81638ca62f362d67708269632eba52dade65338c87d2e72fa35988ac`.
- Device: Xiaomi POCO X7 Pro / rodin, MT6899, Android 17 / API 37; Qwen3-TTS 0.6B; 4 CPU threads; fixed text and seed 42.
- 10 syntheses: mean app RTF **2.699**; mean total DAC Conv2D profiler time **~5,283 ms** per synthesis.
- Original JSONL: `scrin/DAC 16 in 32 4×8.jsonl`; source Git blob SHA-1 `6efcd0a52816d3c4658566aa9978179250128ea0`; 7,368 lines. Archived as nine newline-boundary chunks with reconstruction index in `baseline/dac-f32-known-good-2026-12-23`.
- Preservation branch: `baseline/dac-f32-known-good-2026-12-23`; full provenance in `docs/baselines/2026-12-23-legacy-dac-f32-golden-baseline.md`.

### Экспериментальная конфигурация B — DAC F16/tunnel

- Tested source commit: `a3556d5ef58c4d16784ab067fec7a86496a3f3d8`; Voice CI #463 / run ID `51211801883`.
- Log: `scrin/DAC 16 SB F32×F16 4×8.jsonl`; Git blob SHA-1 `993af595ab050b5687a0db2f73a9184adb14a30c`; 11,487 lines.
- Same device family, app version 1142, model, 4 CPU threads, fixed text and seed. Two blocks of five syntheses.
- Both blocks use the experimental DAC F16 path. `snakeBetaPrecision=F32/F16` controls SnakeBeta only; it is not the DAC Conv2D precision switch.

| Configuration | N | Mean app RTF | Mean synthesis duration | Mean first chunk | Mean summed Conv2D profiler time |
|---|---:|---:|---:|---:|---:|
| DAC F16/tunnel + SnakeBeta F32 | 5 | 3.072 | 11,551 ms | 691 ms | ~6,408 ms |
| DAC F16/tunnel + SnakeBeta F16 | 5 | 3.380 | 12,711 ms | 704 ms | ~6,991 ms |
| Legacy DAC F32 baseline | 10 | 2.699 | 10,150 ms | — | ~5,283 ms |

### Интерпретация

- Экспериментальные DAC F16/tunnel конфигурации медленнее записанного legacy DAC F32 baseline.
- Внутри одной экспериментальной сборки SnakeBeta F16 также медленнее SnakeBeta F32: mean app RTF примерно на 10.0% выше, суммарное время Conv2D profiler примерно на 9.1% выше. SnakeBeta F32 оставить контрольным режимом.
- Между старым baseline и новой экспериментальной сборкой — 69 коммитов. Поэтому разница old-vs-new является регрессией конфигурации в целом; её нельзя приписать исключительно F16 tunnel или одному изменению без same-commit A/B. Не преувеличивать причинность.
- Все десять экспериментальных синтезов записали по пять PCM queue-starvation / AudioTrack-underrun событий. Рассматривать это как отдельный сигнал playback pipeline, а не как доказательство регрессии вычислительного ядра.
- F16 storage/dispatch само по себе не доказывает ускорение аппаратной математики. В новом пути есть F16 operands/scratch и F32 accumulation/widening islands; стоимость конверсий и scratch важна.

### Решение

- **Legacy DAC F32 — golden baseline и активная контрольная конфигурация.**
- Экспериментальный DAC F16/tunnel: протестирован; в записанном сравнении медленнее; **не продвигать**. Сохранить как отдельный эксперимент, не переносить в активный baseline.
- Поставить на паузу продолжение DAC C (F16 activations/intermediates). Не продолжать менять математику DAC ради спасения этой реализации.
- Новые технологии проверять независимо относительно legacy F32. Если будущая оптимизация требует другой математики, изолировать альтернативу в рамках конкретного эксперимента.

### Следующее направление — playback/streaming pipeline

- Инвентарь содержит 55 вариантов/механизмов и является каталогом, а не жёстко упорядоченным списком.
- Следующий практический кандидат — локализовать повторяющиеся PCM queue starvation / AudioTrack underruns (пять событий на синтез в последних тестовых сериях).
- Проследить текущие bounded PCM queue, producer/handoff, AudioTrack startup/buffer thresholds и Codec/Talker overlap. Выбрать один механизм только после установления источника starvation.
- Во время этой работы не менять DAC math и не трогать F32 baseline. Отдельно оценивать playback continuity/first-chunk/queue wait и native/app RTF.
- Сохранять 4 CPU threads по умолчанию. Сравнивать 8 только если кандидат действительно CPU/math-bound и число потоков релевантно.
