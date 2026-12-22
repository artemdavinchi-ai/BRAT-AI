# BRAT AI — комплексный аудит репозитория и контрольная памятка

**Срез:** 22 декабря 2026 года  
**Репозиторий:** https://github.com/artemdavinchi-ai/BRAT-AI  
**Назначение:** единая точка восстановления контекста проекта при переходе между чатами и рабочими сессиями.

> Это исторический срез на 22.12.2026. Перед дальнейшими техническими решениями необходимо сверять текущие HEAD, ветки и CI. GitHub подтверждает историю кода и автоматизации, но не может самостоятельно подтвердить субъективное качество звучания, отсутствие слышимых пауз или факт установки каждого APK на физическое устройство.

## 1. Резюме

BRAT AI прошёл путь от Android-приложения с простыми голосовыми командами до проекта с несколькими самостоятельными инженерными подсистемами:

- Android-приложение и command dispatch;
- долговременная память;
- Voice System;
- локальный Qwen3-TTS native runtime;
- JNI-интеграция с C++/GGML;
- PCM streaming и Android AudioTrack;
- Resource Orchestrator;
- диагностическая инфраструктура;
- отдельная графическая архитектура ORB;
- автоматизация сборок, тестов, релизов и журналирования через GitHub Actions.

**Главный незавершённый участок на дату среза:** добиться стабильной непрерывной речи без слышимых пауз и заиканий при приемлемом RTF.

Основные выводы:

1. `main` не содержит всю актуальную разработку. Крупные линии голосовой, ресурсной и графической архитектуры находятся в отдельных ветках.
2. Историческая контрольная точка голосового ядра — `78fd4dbc32362285a06e9f43ac4b229369c0423e`.
3. Диагностическая ветка отделена от baseline и содержит преимущественно изменения инструментирования, а не новую версию вычислительного движка.
4. Qwen3-TTS интегрирован в Android-проект через нативный runtime и JNI.
5. Непрерывность воспроизведения пока не подтверждена требуемым эксплуатационным уровнем.
6. ARM F16×F32 vector-dot hit не доказывает ускорение DAC convolution: в последней сессии DAC оставался на F32 `CONV_2D`.
7. ORB имеет самостоятельную архитектуру, но его основная линия не интегрирована в `main`.
8. Resource Orchestrator существует как отдельная подсистема, однако единый BRAT Runtime ещё не завершён.
9. Успешная сборка не является доказательством стабильного звучания.
10. Следующая работа должна идти от чистого baseline, через достоверную диагностику, независимые оптимизации и только затем к их объединению.

## 2. Состояние репозитория

На дату аудита:

- создан: 27 ноября 2026 года;
- основная ветка: `main`;
- HEAD `main`: `7eff3f883963ee6a936bda96d09c224362b24b89`;
- открытых Issues: 19;
- Pull Requests: 6 (5 открытых, 1 закрытый);
- обнаружено 28 веток;
- GitHub Actions: 3 176 workflow runs за период с 27 ноября по 22 декабря.

Workflow run не равен отдельной Android-сборке: в статистику входят тесты, публикации, отменённые запуски, журналирование и вспомогательные workflow.

### 2.1. Реестр веток

| Ветка | HEAD (сокращённо) | Ahead / Behind относительно main |
|---|---|---:|
| `main` | `7eff3f8839` | — |
| `artemdavinchi-ai-patch-1` | `e836252feb` | 2 / 46 |
| `artemdavinchi-ai-patch-2` | `06a09be4a4` | 2 / 46 |
| `artemdavinchi-ai-patch-3` | `edf2c38ee0` | 2 / 45 |
| `artemdavinchi-ai-patch-4` | `882d1f56e0` | 2 / 41 |
| `circleci-project-setup` | `f459bcaac5` | 5 / 50 |
| `diagnostics/qwen-current-max-journal-1140` | `20e0da4b71` | 522 / 50 |
| `diagnostics/qwen-max-journal-1139` | `fd784cc753` | 496 / 50 |
| `docs/project-freeze-2026-12-16` | `3f53090215` | 1 / 55 |
| `experiment/dac-q8-0-weights` | `5bb6aed403` | 886 / 50 |
| `experiment/ggml-big-core-affinity` | `f3425a6a77` | 816 / 50 |
| `experiment/qwen-buffered-studio` | `d8d006e9e9` | 910 / 50 |
| `experiment/qwen-pure-c-engine` | `3e879d6127` | 829 / 50 |
| `feature/brat-graphics-foundation` | `4472c6fe1a` | 409 / 138 |
| `feature/brat-qwen3-tts-prototype` | `1c6040d7f1` | 194 / 50 |
| `feature/brat-resource-orchestrator` | `1fd2c47293` | 749 / 50 |
| `feature/brat-voice-system` | `f30e4c76b7` | 93 / 50 |
| `feature/glass-edition-foundation` | `61462a7a26` | 29 / 138 |
| `release/qwen-best-rtf` | `cdafc99165` | 4 / 32 |
| `release/qwen-best-rtf-direct` | `3ee7b5583f` | 10 / 32 |
| `release/qwen-best-rtf-installable-1138` | `fb73d8c0db` | 483 / 50 |
| `release/qwen-best-rtf-run` | `d4bbc380f3` | 2 / 3 |
| `spike/brat-rendering-benchmark` | `9eaefb4b80` | 541 / 138 |
| `spike/filament-living-orb` | `30d6a3ae7f` | 64 / 138 |
| `spike/gpu-geometry-foundation` | `8867366a89` | 446 / 138 |
| `spike/musia` | `438443ef4a` | 12 / 55 |
| `spike/organic-matter-prototype` | `31a6a33af1` | 425 / 138 |
| `spike/our-work` | `169a00b658` | 0 / 55 |

Ahead/behind — показатели GitHub Compare относительно общей точки ветвления. Они не являются мерой полезного объёма работы: автоматические коммиты документации и журналирования влияют на числа.

**Структурный вывод:** `main` нельзя использовать как единственный источник истины о текущем состоянии BRAT. Значительная часть голосовой, ресурсной и графической разработки находится в отдельных линиях.

## 3. Хронология развития

### 27–30 ноября: основа Android-приложения

Первоначально BRAT был Android-приложением с базовым голосовым управлением. Реализовывались SpeechRecognizer, TextToSpeech, запуск приложений, управление медиаплеером, обработка времени, память пользователя и GitHub Actions.

Контрольные точки:
- Build 103 — долговременная память и проверка сохранения фактов после перезапуска.
- Build 111 — уведомления о сборках в Telegram.
- Build 120 — запуск TikTok голосовой командой, работа подтверждена пользователем.
- 30 ноября — первый релиз `v0.2.120`.

### 1–13 декабря: развитие продукта и ORB

Развитие вышло за пределы голосовых команд. Появились архитектурные материалы о BRAT как самостоятельной системе, развитие памяти и контекстных команд, а также графическая линия ORB.

### 13–16 декабря: Graphics Foundation

Основная ветка: `feature/brat-graphics-foundation`.

Компоненты:
- `GraphicsRuntime`, `GraphicsDataHub`, `GraphicsFramePacket`, `GraphicsRenderer`;
- `GraphicsRuntimeLifecycleCoordinator`;
- `InputInteractionArbitrator`;
- `OrganicOrbGeometryRuntime`, `OrganicOrbMesh`;
- `PrimaryShapeDynamics`, `ShapeDynamics`;
- `SurfaceTopology`, `SurfaceFrameStream`, `SurfaceFieldMatterSolver`;
- `FilamentGraphicsRenderer`, `FilamentOrbSceneBinding`.

Архитектурные направления: отделение геометрии от renderer, собственный lifecycle, обработка жестов, контракты поверхности, контактная деформация, восстановление формы, перераспределение объёма, нормали и UV-швы, разделение подготовки геометрии и рендеринга.

Наличие архитектуры и тестов не означает, что финальное визуальное качество ORB уже достигнуто.

### 16–18 декабря: Voice System

Основная ветка: `feature/brat-voice-system`.

Принцип: BRAT Core формирует смысл и текст, Voice System превращает подготовленный текст в речь. Голосовая подсистема не должна подменять смысл, команды или бизнес-логику приложения.

Компоненты: Voice Profile Manager, Model Registry, Voice Resource Manager, Voice Controller, TTS Runtime и Playback Controller.

Реализовывались Sherpa ONNX, Piper runtime, голосовые профили, модельный реестр, проверка ресурсов и lifecycle runtime. Позднее основным технологическим направлением стал Qwen3-TTS.

### 18–19 декабря: Qwen3-TTS

Модель: `qwen3-tts-0.6b-customvoice-q4-k-m`  
Каталог: `serveurperso-gguf-q4-k-m-2026-12`

Технологический стек: qwentts.cpp, GGUF, GGML, Android NDK, CMake, JNI и Android AudioTrack.

Реализованы/развивались Qwen model catalog, model installer и SHA verification, Qwen3TtsRuntime, QwenNativeApi, JNI bridge, native runtime, sampler settings, speaker selection, повторное использование загруженной модели и диагностика.

Значимые коммиты:
- `c8783698` — verified multi-file Qwen model installer.
- `9a14afd7` — восстановление проверенной модели после перезапуска.
- `098bd56b` — изменение speaker без повторной загрузки Qwen.
- `a929482a` — изоляция Qwen native API за runtime-конструктором.
- `6f25ddb2` — диагностические метаданные.
- `9f869816` — отдельная панель проверки Qwen runtime.
- `81257e90` — настройки sampler и диагностические параметры.
- `9a12afc8` — ограничение диагностической сессии по числу синтезов.
- `c3d85b19` — проверка производственных ограничений синтеза.

### 19 декабря: Resource Orchestrator

Основная ветка: `feature/brat-resource-orchestrator`.

Компоненты: `BratResourcePolicy`, `BratResourceOrchestrator`, `BratAndroidResourceMonitor`, `BratResourceDiagnosticsPanel`, `BratResourceSamplingBenchmark`.

Функции: оценка ресурсов, NORMAL/CONSTRAINED/CRITICAL, ограниченные резервы, admission control, lifecycle reservation, отмена задач и диагностика решений.

Значимые коммиты:
- `cea60ef8` — базовая архитектура Resource Orchestrator.
- `f59a20b4` — платформенно-независимая политика ресурсов.
- `74ed295f` — тестирование политики.
- `383e8ff2` — bounded resource reservation coordinator.
- `836e9d1f` — диагностическая панель.
- `1b93180f` — конкурентный доступ.
- `dc9d3f05` — lifecycle reservation.

Это важная часть будущего BRAT Runtime, но не доказательство завершённого единого координатора всей системы.

## 4. Голосовое ядро и baseline

**Основная историческая контрольная точка:**

- Branch: `feature/brat-resource-orchestrator`
- Commit: `78fd4dbc32362285a06e9f43ac4b229369c0423e`
- Model: `qwen3-tts-0.6b-customvoice-q4-k-m`
- Catalog: `serveurperso-gguf-q4-k-m-2026-12`
- Voice System CI #200, Run ID `50558694738`: https://github.com/artemdavinchi-ai/BRAT-AI/actions/runs/50558694738

Зафиксированные показатели:
- Native RTF: 2.217;
- App RTF: 2.235;
- First chunk: 509 ms;
- Android AudioTrack присутствовал в рабочем контуре;
- ARM F16×F32 vector-dot kernel подтверждён.

Это историческая точка сравнения, а не доказательство превосходства всех последующих изменений.

### Релизная сборка 1138

- VersionName: `0.3.5.9.6`;
- VersionCode: `1138`;
- Package: `com.bratai.assistant`;
- SHA-256 APK: `18b60111cefdf371ac9a60776fdf2d70a9e3517d302f786ed090be04d123e28e`.

В APK присутствовал `libbrat_qwen.so`.

## 5. Экспериментальные линии

### ARM affinity

Ветка: `experiment/ggml-big-core-affinity`.

Направления: определение CPU, выделение быстрых ядер, назначение ролей Talker/Codec, размещение GGML worker threads и регистрация CPU mask.

Важный результат: `6f38596f` — отключение глобального GGML affinity после регрессии стриминга.

Вывод: механизмы affinity существуют, но универсальное ускорение всего движка не доказано.

### DAC Q8_0

Ветка: `experiment/dac-q8-0-weights`.

Направление — перевод DAC convolution weights на Q8_0 и маршрутизация через GEMM/im2col.

Значимые коммиты:
- `77659f5c` — Q8_0 quantization и im2col GEMM patch.
- `64e374b1` — строгая проверка DAC Q8.
- `4592014e` — преобразование transposed-convolution weights.
- `6774dd0d` — запрет загрузки при неполной Q8-конвертации.
- `873e369b` — маршрутизация DAC convolution weights через Q8 loader.

Самостоятельная экспериментальная линия; подтверждённого превосходства над baseline нет.

### Pure C Engine

Ветка: `experiment/qwen-pure-c-engine`.

Содержит альтернативный C runtime, отдельный JNI, Safetensors, ARM64 kernels, CPU decoder, bounded streaming и cancellation.

Не является текущей целевой линией. Не переносить изменения в основной голосовой контур без отдельного подтверждения результата.

### Qwen Buffered Studio

Ветка: `experiment/qwen-buffered-studio`.

Содержит отдельную студию генерации: голосовые профили, библиотеку записей, воспроизведение, экспорт MP3 и параметры генерации.

Это отдельный инструмент проверки и прослушивания, а не автоматически новая production-версия движка.

## 6. Результаты замеров Qwen

Разные сессии нельзя объединять в одну выборку без учёта конфигурации, порядка прогонов и условий устройства.

### Четыре прогона

Файл: `scrin/brat-qwen-6d4c6941-f8c0-4d48-8502-d17b0314d6fd.jsonl`  
SHA: `213d8f15768a00e6279e2cc87ac12c7170c1253e`

| Прогон | ARM F16×F32 | App RTF |
|---:|:---:|---:|
| 1 | OFF | 2.042 |
| 2 | OFF | 1.923 |
| 3 | ON | 1.932 |
| 4 | ON | 2.255 |

Среднее: OFF 1.9825; ON 2.0935. В этой небольшой выборке ARM-вариант оказался примерно на 5.6% медленнее. Средний first chunk: OFF 537.5 ms, ON 475 ms. Это не доказывает единственную причину изменения RTF.

### Девять прогонов

Файл: `scrin/brat-qwen-a4cb2a90-d459-47c7-b2fa-9898404a3edc.jsonl`  
SHA: `99798ae435972b8ef56dac474650607cfeb776c3`

Сессия содержит 10 355 валидных JSONL-записей и 9 прогонов.

Устройство: Xiaomi `2412DPC0AG`, codename `rodin`, Android 17 / SDK 37, MT6899, ARM64, 8 доступных процессоров.

| Прогон | ARM F16×F32 | App RTF | First chunk | CodecDecode |
|---:|:---:|---:|---:|---:|
| 1 | OFF | 2.234 | 573 ms | 4,392 ms |
| 2 | OFF | 2.412 | 448 ms | 5,141 ms |
| 3 | ON | 2.192 | 458 ms | 4,510 ms |
| 4 | ON | 2.267 | 608 ms | 4,498 ms |
| 5 | ON | 2.199 | 445 ms | 4,558 ms |
| 6 | ON | 2.279 | 468 ms | 4,328 ms |
| 7 | ON | 2.212 | 469 ms | 4,348 ms |
| 8 | ON | 2.339 | 630 ms | 4,756 ms |
| 9 | ON | 2.231 | 528 ms | 4,616 ms |

Среднее: OFF 2.323; ON 2.2456. Разница около 3.3% в пользу ON, но выборки неравномерны. Порядок прогонов, тепловое состояние и нагрузка не позволяют делать причинный вывод.

### Интерпретация

В журнале присутствует:

`BRAT_ARM_F16F32_HIT path=ggml_vec_dot_f16_f32`

Это подтверждает исполнение ARM F16×F32 vector-dot kernel. Это **не подтверждает**, что DAC convolution работает в F16.

DAC profiler продолжает показывать `op=CONV_2D` и F32 convolution.

Время DAC convolution по прогонам:
578 082; 664 917; 714 941; 612 896; 621 460; 556 575; 647 138; 612 464; 647 754 μs.

В девятипроходной сессии:
- CodecDecode: 4.328–5.141 s;
- CodePredictor: 2.096–2.480 s;
- TalkerDecode: 1.235–1.404 s.

CodecDecode — крупнейший измеренный этап. Названия стадий профайлера необходимо сохранять буквально; не считать CodePredictor и Codec Production одним этапом без подтверждения.

PCM:
- 9 прогонов;
- 8 PCM chunks на прогон;
- 90 240 samples на прогон;
- 45 starvation events суммарно;
- 5 событий на прогон.

AudioTrack получил все 90 240 samples в каждом прогоне. Starvation events не равны доказанной потере всех PCM-данных; полное количество samples также не доказывает непрерывность воспроизведения. Критерий готовности — отсутствие слышимых пауз и заиканий.

## 7. Диагностическая ветка

- Branch: `diagnostics/qwen-current-max-journal-1140`
- HEAD: `20e0da4b71ca7e4e28d3f39ac921674c35d7d93d`
- Checkpoint: `docs/checkpoints/2026-12-22-qwen-diagnostics-session-checkpoint.md`
- https://github.com/artemdavinchi-ai/BRAT-AI/blob/diagnostics/qwen-current-max-journal-1140/docs/checkpoints/2026-12-22-qwen-diagnostics-session-checkpoint.md

Ветка основана на baseline `78fd4dbc`; на дату среза имела 43 дополнительных коммита относительно baseline и не отставала от него.

Добавлено:
- FULL/SUMMARY switch;
- передача режима через Kotlin и JNI;
- native diagnostic flags;
- счётчики и таймеры;
- диагностика PCM и AudioTrack;
- APK/Git SHA/CI metadata;
- фильтрация подробных событий;
- тесты журнала.

Важные изменения:
- `e09d8691` — convolution gather timing независимо от verbose-вывода.
- `6aced690` — в SUMMARY отключён подробный PCM scan и часть native callback logs.
- `b27830e6` — убрано постоянное построение полного snapshot и форматирование строк на каждом событии.
- `7f17b79f` — VersionName `0.3.5.9.9`, VersionCode `1141`.
- `f1029bf0` — убраны per-chunk attributes map и RMS/peak из AudioTrack hot path.

Незакрытые вопросы:
- подтвердить фактическое включение SUMMARY на устройстве;
- доказать идентичность вычислительных путей FULL и SUMMARY;
- проверить одинаковое накопление таймеров и счётчиков;
- проверить cleanup process-global native flags;
- измерить полную стоимость журналирования, включая сериализацию и экспорт;
- проверить, что подробный dump выполняется после завершения синтеза.

CI на дату среза:
- Voice CI #406 — SUCCESS;
- Voice CI #407 — SUCCESS;
- Voice CI #408 — FAILURE.

Последний успешный #407 относится к коммиту `4f8c30a64493bbe099dc664c7da64c1fd2fec507`. Последний HEAD `20e0da4b71ca7e4e28d3f39ac921674c35d7d93d` имеет неуспешный #408. Причина падения достоверно не установлена: полные логи конкретных job получить не удалось. Поэтому HEAD нельзя считать полностью проверенной сборкой.

## 8. GitHub Actions

На дату аудита обнаружено 3 176 workflow runs за период 27 ноября — 22 декабря.

| Workflow | Всего | Success | Failure | Cancelled / другие |
|---|---:|---:|---:|---:|
| BRAT AI Project Documentation | 1 177 | 777 | 262 | 138 |
| BRAT Voice System CI | 408 | 53 | 99 | 256 |
| Build BRAT AI | 599 | 397 | 202 | 0 |
| Telegram Bridge Inbox | 488 | 340 | 148 | 0 |
| BRAT Resource Orchestrator CI | 220 | 48 | 11 | 161 |
| BRAT GGML CPU Release | 99 | 11 | 16 | 72 |
| BRAT Big-Core Affinity Experiment | 66 | 34 | 32 | 0 |
| Qwen Vulkan experiment APK | 36 | 6 | 10 | 20 |
| Qwen Buffered Studio | 13 | 10 | 3 | 0 |
| Project events journal | 54 | 30 | 14 | 10 |

Оставшиеся запуски относятся к вспомогательным workflow, публикациям, проверкам и настройке инфраструктуры.

Интерпретация:
- Documentation workflow активно фиксировал изменения.
- Большое число отменённых Voice CI связано с частыми изменениями и перезапусками, а не обязательно с независимыми функциональными провалами.
- Android Build: 397 успешных и 202 неуспешных запуска.
- Resource Orchestrator CI: 48 успешных, 11 неуспешных, 161 отменённый.
- Big-Core Affinity: 34 успешных и 32 неуспешных запуска.

Workflow run не следует приравнивать к завершённой функции, успешной оптимизации или проверке на физическом устройстве.

## 9. Релизы

На дату аудита обнаружено пять GitHub Releases:

| Релиз | Назначение | Дата |
|---|---|---|
| `v0.2.120` | Первый релиз BRAT AI | 30 ноября |
| `qwen-best-rtf-1-1` | Первый Qwen Best RTF release | 22 декабря |
| `qwen-best-rtf-build-599` | Qwen Best RTF | 22 декабря |
| `qwen-best-rtf-build-600` | Qwen Best RTF | 22 декабря |
| `qwen-best-rtf-build-601` | Qwen Best RTF | 22 декабря |

Успешные релизные workflow: Build BRAT AI #599, #600 и #601. Наличие Release и успешной сборки подтверждает выпуск артефакта, но не подтверждает стабильность речи на устройстве.

## 10. ORB

Основная кандидатная ветка: `feature/brat-graphics-foundation`.  
HEAD: `4472c6fe1a3d4421d9cb8d4dbb1ac4af9caa12da`.

Содержит Graphics Runtime, Data Hub, renderer abstraction, Filament backend, organic geometry, mesh topology, shape dynamics, surface deformation, touch interaction, camera controllers и surface-field matter solver.

Другие ветки:
- `spike/filament-living-orb` — ранняя Filament-линия;
- `spike/gpu-geometry-foundation` — геометрический эксперимент;
- `spike/brat-rendering-benchmark` — линия графических замеров;
- `spike/organic-matter-prototype` — дополнительные matter solvers и изменения динамики;
- `spike/musia` — изолированная сторонняя линия, не объединять автоматически.

Сравнения на дату аудита:
- organic-matter-prototype относительно graphics foundation: 36 ahead, 20 behind, 10 изменённых файлов;
- musia относительно graphics foundation: 95 ahead, 409 behind, 121 изменённый файл.

**Решение:** основной кандидат ORB — `feature/brat-graphics-foundation`. Остальные ветки сохранять как источники отдельных решений, не создавать несколько конкурирующих основных реализаций.

## 11. Сопоставление с архитектурой BRAT

Первоначальная цель BRAT Runtime:
- Core Coordinator;
- Data Hub;
- Logic Layer;
- Visual Layer;
- Device & Platform Layer;
- Configuration;
- Runtime State;
- Event Stream;
- Feature Registry.

| Компонент | Состояние на дату аудита |
|---|---|
| Resource Policy | Реализована в отдельной ветке |
| Resource Orchestrator | Реализован в отдельной ветке |
| Android Resource Monitor | Реализован |
| Graphics Runtime | Реализован в графической ветке |
| Graphics Data Hub | Реализован |
| Voice Runtime | Реализован |
| Voice Profile Manager | Реализован |
| Voice Model Registry | Реализован |
| Voice Resource Manager | Реализован |
| Единый Core Coordinator | Не подтверждён как завершённый |
| Единый системный Event Stream | Частично представлен отдельными журналами |
| Единый Feature Registry | Не подтверждён как завершённый |
| Общая конфигурация всех подсистем | Не подтверждена как единый контракт |

Фундаментальные подсистемы существуют, но пока представлены несколькими самостоятельными архитектурными линиями. Единый интегрированный BRAT Runtime не завершён.

### Интеллект между запросами

Фундаментальный принцип: интеллектуальная система должна существовать между запросами, а не только реагировать на входящие сообщения.

Предполагаемый цикл:
1. модель текущей ситуации;
2. гипотезы и ожидания;
3. источники, условия проверки и актуальность;
4. поступающие события;
5. переоценка;
6. обновление рабочей модели;
7. непрерывность между отдельными диалогами.

В проекте есть долговременная память, Conversation Context, Conversation Manager, Memory Fact Extractor, Memory Query Resolver и Conversation Memory. Но полноценный цикл самоподдержания модели ситуации и пересмотра гипотез не подтверждён как завершённый механизм.

Память — компонент интеллекта, а не весь интеллект.

## 12. Матрица готовности

### Реализовано и имеет подтверждения
- Android-приложение BRAT AI;
- голосовой ввод через Android SpeechRecognizer;
- ранний голосовой вывод через Android TTS;
- запуск приложений голосовыми командами;
- управление медиаплеером;
- долговременная память и её сохранение после перезапуска;
- Telegram-интеграция;
- GitHub Actions;
- подписанные Android Release APK;
- отдельная Voice System архитектура;
- Qwen3-TTS native runtime;
- JNI-интеграция;
- модельный каталог и installer;
- голосовые профили;
- AudioTrack playback;
- диагностический журнал;
- Resource Orchestrator;
- графический runtime ORB;
- органическая геометрия и система деформаций.

### Реализовано, но не прошло окончательную эксплуатационную проверку
- полностью стабильное непрерывное Qwen-воспроизведение;
- отсутствие слышимых пауз и заиканий;
- достоверный low-overhead SUMMARY;
- полная оценка стоимости журналирования;
- реальное ускорение DAC convolution через F16;
- отдельное ускорение Matmul через F16;
- оптимальное размещение всех стадий по CPU-кластерам;
- полный overlap вычислительных стадий;
- финальная интеграция графической архитектуры в основное приложение;
- единый BRAT Runtime.

### Не подтверждено как завершённая система
- непрерывный интеллектуальный цикл между запросами;
- полноценный Core Coordinator;
- единый Feature Registry;
- полная интеграция голосового, графического и интеллектуального контуров;
- завершённая экосистема устройств.

## 13. Решения по веткам

| Ветка | Решение |
|---|---|
| `main` | Сохранить защищённой базовой линией |
| `feature/brat-resource-orchestrator` | Сохранить как основную историю голосового и ресурсного развития |
| `diagnostics/qwen-current-max-journal-1140` | Продолжать как изолированную диагностическую линию |
| `diagnostics/qwen-max-journal-1139` | Сохранить как историческую диагностическую версию |
| `feature/brat-voice-system` | Сохранить как архитектурную историю Voice System |
| `feature/brat-qwen3-tts-prototype` | Сохранить как историю первоначальной Qwen-интеграции |
| `feature/brat-graphics-foundation` | Основная кандидатная линия ORB |
| `spike/organic-matter-prototype` | Сохранить для сравнения matter solvers |
| `spike/filament-living-orb` | Сохранить как ранний прототип |
| `spike/gpu-geometry-foundation` | Сохранить как геометрический эксперимент |
| `spike/brat-rendering-benchmark` | Сохранить как линию графических замеров |
| `experiment/dac-q8-0-weights` | Не объединять без подтверждённого результата |
| `experiment/ggml-big-core-affinity` | Не объединять без доказанного выигрыша |
| `experiment/qwen-pure-c-engine` | Не использовать как текущую целевую линию |
| `experiment/qwen-buffered-studio` | Оставить отдельным инструментом голосовой студии |
| `spike/musia` | Сохранить изолированной до независимого аудита |
| `release/*` | Сохранить как исторические релизные точки |
| `docs/project-freeze-2026-12-16` | Сохранить как исторический freeze |
| `spike/our-work` | Сохранить как отдельную контрольную линию |

На основании аудита не требуется удалять ветки или выполнять массовое слияние.

## 14. Утверждённый план завершения Qwen

### Этап 0 — исправить журнал
- минимум работы во время compute;
- собирать дешёвые счётчики и timestamps;
- не форматировать и не сериализовать события в hot path;
- не выполнять экспорт JSONL во время синтеза;
- один полный dump после завершения синтеза;
- одинаковый вычислительный путь FULL и SUMMARY;
- проверить реальное поведение на устройстве.

**AudioTrack threshold = 400. Не менять.**

Статус: частично реализовано, но фактическое включение SUMMARY в последней сессии не подтверждено.

### Этап 1A — DAC F16 отдельно
- конвертация весов при подготовке модели;
- корректное преобразование активаций;
- подтверждение реального F16 convolution kernel;
- замеры времени стадии и общего RTF;
- прослушивание результата.

Статус: не завершено; последняя сессия показывает F32 `CONV_2D`.

### Этап 1B — Matmul F16 отдельно
- отдельная реализация и сборка;
- подтверждение реального kernel;
- проверка strides;
- проверка места конвертации;
- сравнение с чистым baseline.

Статус: не подтверждено.

### Этап 2 — Pipeline и CPU clusters
- DAC F16 — small cluster;
- Talker — big cluster;
- Codec Production — big cluster;
- Codec Decoder — big cluster;
- реальный overlap;
- double buffering;
- bounded ready queue на 2–3 chunks;
- readiness barrier;
- корректное состояние DAC между workers.

Статус: отдельные механизмы и эксперименты существуют, полное выполнение утверждённого расписания не подтверждено.

### Этап 3 — объединение
Объединять только после независимых результатов. Критерии выбора:
- end-to-end RTF;
- first audible output;
- стабильность воспроизведения;
- качество звучания;
- повторяемость замеров.

## 15. Приоритеты дальнейшего развития

### Приоритет 1 — завершить голосовое ядро
1. Сохранить `78fd4dbc` как baseline.
2. Разобраться с последним неуспешным CI #408.
3. Довести SUMMARY до фактического низконакладного режима.
4. Получить чистый baseline.
5. Отдельно выполнить DAC F16.
6. Отдельно выполнить Matmul F16.
7. Реализовать и подтвердить реальный overlap.
8. Сравнить комбинации по RTF и first audible output.
9. Проверить качество речи прослушиванием.

**Критерий завершения:** Qwen стабильно разговаривает без слышимых заиканий и разрывов, а показатели повторяемы.

### Приоритет 2 — интегрировать Voice System
- подключить runtime через границу VoiceController;
- сохранить Conversation Memory;
- сохранить command dispatch;
- сохранить обработку входящего распознавания;
- не смешивать голосовой runtime с генерацией смысла.

### Приоритет 3 — завершить BRAT Runtime
Связать Core Coordinator, Data Hub, Resource Orchestrator, Event Stream, Feature Registry, Device & Platform Layer, Logic Layer и Visual Layer. Не переписывать готовые подсистемы без необходимости: сначала определить и проверить контракты взаимодействия.

### Приоритет 4 — вернуться к ORB
Основная линия: `feature/brat-graphics-foundation`. Отдельно оценить полезные дополнения из organic-matter-prototype, gpu-geometry-foundation и brat-rendering-benchmark. Не смешивать графическую архитектуру с голосовым runtime.

### Приоритет 5 — непрерывность интеллекта
После стабилизации системной основы вернуться к циклу модели ситуации, гипотез, ожиданий, событий, переоценки и непрерывности между запросами.

## 16. Итоговое заключение

BRAT AI уже нельзя описывать как обычное Android-приложение с голосовыми командами. В репозитории сформировались самостоятельные инженерные подсистемы:

1. Android Assistant;
2. Voice System;
3. Qwen Native Runtime;
4. Resource Orchestrator;
5. Graphics Runtime;
6. Organic Orb Engine;
7. Automation and Diagnostics Infrastructure.

Наиболее зрелая техническая линия — локальное голосовое ядро на Qwen3-TTS, но именно она остаётся главным незавершённым участком.

Главный результат последних дней — появление полноценной нативной голосовой архитектуры с реальным Android-аудиоконтуром, инструментами измерения и несколькими направлениями оптимизации. Это не следует подменять заявлением о достижении идеального RTF.

Главный риск — одновременно менять несколько уровней системы без чистой контрольной точки измерения.

**Итоговый статус на 22.12.2026:**
- архитектурный фундамент — сформирован;
- основное Android-приложение — существует;
- голосовая система — реализована в отдельной линии;
- локальный Qwen runtime — интегрирован;
- производительность — требует завершения оптимизации;
- ORB — имеет самостоятельную инженерную основу;
- BRAT Runtime — требует системной интеграции;
- непрерывный интеллект — долгосрочная архитектурная цель.

**Ближайшая цель неизменна: сначала добиться того, чтобы BRAT нормально говорил. Затем соединить голосовое ядро с остальной системой и продолжить развитие самого BRAT.**

## 17. Контрольные ссылки

- Репозиторий: https://github.com/artemdavinchi-ai/BRAT-AI
- Qwen diagnostic checkpoint: https://github.com/artemdavinchi-ai/BRAT-AI/blob/diagnostics/qwen-current-max-journal-1140/docs/checkpoints/2026-12-22-qwen-diagnostics-session-checkpoint.md
- Qwen performance audit: https://github.com/artemdavinchi-ai/BRAT-AI/blob/feature/brat-resource-orchestrator/docs/BRAT_QWEN_PERFORMANCE_AUDIT.md
- Voice System specification: https://github.com/artemdavinchi-ai/BRAT-AI/blob/feature/brat-voice-system/docs/BRAT_VOICE_SYSTEM_SPEC.md
- Qwen Android integration: https://github.com/artemdavinchi-ai/BRAT-AI/blob/feature/brat-resource-orchestrator/docs/BRAT_QWEN3_TTS_ANDROID_INTEGRATION.md
- Resource Orchestrator architecture: https://github.com/artemdavinchi-ai/BRAT-AI/blob/feature/brat-resource-orchestrator/docs/architecture/BRAT_RESOURCE_ORCHESTRATOR.md
- ORB architecture: https://github.com/artemdavinchi-ai/BRAT-AI/tree/feature/brat-graphics-foundation
- Последняя девятипроходная Qwen-сессия: https://github.com/artemdavinchi-ai/BRAT-AI/blob/main/scrin/brat-qwen-a4cb2a90-d459-47c7-b2fa-9898404a3edc.jsonl
- Лучший исторический Voice CI candidate #200: https://github.com/artemdavinchi-ai/BRAT-AI/actions/runs/50558694738
- Последний успешный диагностический CI #407: https://github.com/artemdavinchi-ai/BRAT-AI/actions/runs/50975302514
- Последний диагностический CI #408: https://github.com/artemdavinchi-ai/BRAT-AI/actions/runs/50978127689

## 18. Правила использования памятки

1. Это исторический срез. Перед техническими решениями сверять HEAD, статус веток и свежие workflow.
2. Не считать Ahead/Behind мерой качества или объёма полезной работы.
3. Не смешивать результаты разных тестовых сессий без проверки условий.
4. Не считать CI success доказательством отсутствия слышимых проблем на устройстве.
5. Не считать ARM F16×F32 vector-dot hit доказательством F16 DAC convolution.
6. Не менять AudioTrack threshold 400 в рамках текущей задачи без отдельного решения пользователя.
7. Не объединять экспериментальные ветки без отдельной проверки и подтверждённого выигрыша.
8. Перед продолжением работы над Qwen сначала прочитать актуальный diagnostic checkpoint и проверить, не изменилось ли состояние после 22.12.2026.
9. Сохранять `78fd4dbc` как исторический baseline, пока не утверждена новая контрольная точка.
10. Главный критерий голосового ядра — реальное непрерывное звучание, а не только RTF, логи или успешная сборка.
