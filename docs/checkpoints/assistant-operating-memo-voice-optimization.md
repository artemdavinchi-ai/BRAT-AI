# BRAT Voice — инструкция ассистенту для продолжения работы

Этот документ — обязательная точка восстановления контекста после перерыва, в том числе после ночного перерыва пользователя. Он дополняет инженерную историю и реестр; не заменяет их.

## 1. Порядок восстановления контекста

В начале каждого нового рабочего сеанса:

1. Прочитать `docs/PROJECT.md` как краткую текущую сводку, если она актуальна.
2. Прочитать этот документ.
3. Прочитать полностью или по нужным разделам `docs/optimization/BRAT-Voice-Optimization-Atlas.md`.
4. Прочитать конец `docs/history/BRAT-Voice-Engineering-History.md` — последние записи, текущие решения и незакрытые вопросы.
5. Проверить актуальные ветки/HEAD/статус CI в GitHub. Не полагаться на сохранённые в памяти SHA и статусы, если с тех пор могло что-то измениться.
6. Найти паспорт и activity log именно активного эксперимента. Проверить, не устарел ли он относительно последней записи в истории.
7. Только после этого формулировать следующий шаг или менять код.

Не считать `main` обязательным местом для всей документации. Рабочая ветка документации и структура проекта определяются задачей. Не создавать отдельные копии глобального чекпоинта в каждой экспериментальной ветке.

## 2. Что является целью

Главная цель текущей BRAT Voice оптимизации — уменьшить время математического производства PCM в Qwen3-TTS streaming pipeline.

- Основные категории: MATH, затем CPU при наличии конкретной гипотезы.
- Starvation/AudioTrack underrun — метрики непрерывности, а не автоматическое доказательство, что bottleneck находится в playback.
- Не переключать задачу на AUDIO/PIPE из-за одного симптома.
- Не жертвовать streaming ради буферной генерации: буферный режим ранее ломался на длинных текстах и вызывал нестабильность UI.
- Talker не менять в текущей DAC-последовательности без явного решения пользователя.

## 3. Неподвижные технические условия и build gates

- Целевое устройство: POCO X7 Pro Global / rodin, MT6899 Dimensity 8400-Ultra, Android 17 / API 37, arm64, без root.
- Целевая модель: Qwen3-TTS 0.6B CustomVoice Q4_K_M.
- Стандарт: 4 потока. 8 потоков не запускать автоматически.
- AudioTrack threshold: 400 ms; не менять в MATH/CPU benchmark.
- Любая сборка обязана содержать подробный диагностический journal и пользовательский переключатель DETAILED/SUMMARY. SUMMARY не удаляет detailed capability. Полный dump — один раз в самом конце сессии. Это постоянный build invariant.
- Перед объявлением APK готовым проверить source, CI, artifact, APK identity, journal selector, оба режима, end-only final dump и фактический runtime path.
- Отдельно обозначать: implemented, compiled, CI-passed, artifact-created, installed, device-functional, runtime-path-verified, benchmarked, performance-proven.

## 4. Правила эксперимента

1. Одна технология / одно изменение на экспериментальную сборку.
2. Сначала определить точную исходную конфигурацию по source SHA и runtime markers. Не использовать неоднозначные буквенные названия A/B/C без полного precision description.
3. Зафиксировать модель, speaker, text, seed, sampling, thread count, diagnostics mode, pipeline, AudioTrack threshold, cooler/charging и термальное состояние.
4. Минимум 10 валидных повторов на каждую сторону A/B; если разброс значим — 15–20.
5. Менять порядок/чередовать блоки, чтобы не спутать эффект с нагревом и временем.
6. Сохранять все raw logs; не выбирать лучший единичный run вместо статистики.
7. Отдельно считать native RTF, app RTF, TTFA, first chunk, synthesis duration, audio duration, stage/kernel timings, mean, median, spread.
8. Отдельно фиксировать PCM integrity, starvation, underrun, crashes, fallback, качество звука.
9. Dispatch marker доказывает, что путь исполнялся; не доказывает ускорение.
10. Сравнение разных commit SHA — только configuration-level observation, если не доказана сопоставимость остального кода.

## 5. Словарь статусов

- Not tested — не запускалось.
- Setup failed — тест не дошёл до измеряемого пути.
- Built/CI passed — сборка прошла, но это ещё не device test.
- Runtime path verified — подтверждён реальный dispatch.
- Device functional — звук/PCM/стрим работают.
- Benchmarked — есть серия измерений.
- Performance proven — повторяемый выигрыш против сопоставимого baseline.
- Regression / no meaningful gain / inconclusive — отдельные итоговые статусы.

Никогда не называть setup failure «Q8 медленнее», compile success — «ускорение есть», или marker — «победил».

## 6. Текущие известные решения, которые нельзя перепутать

- Историческая pre-DAC база с RTF ниже 2.0 известна со слов пользователя, но её SHA/APK/raw log ещё не найдены.
- 78fd: native 2.217 / app 2.235 / first chunk 509 ms; отдельный принятый контроль, не доказательство неизвестной pre-DAC <2.0 сборки.
- 2.087: старая сборка с ARM runtime switch и без detailed journal.
- H-6d: 2.481 native / 2.532 app; F16F32 и NEON SnakeBeta были включены; 1.96–1.98 — cadence чанков, не RTF.
- `83933af...` — DAC F16 weights + F32 compute, НЕ legacy DAC F32. В 4T/8T серии mean app RTF 2.699/3.111; ожидаемые 30 markers отсутствовали.
- F16 tunnel `a3556d5...`: SnakeBeta F32 3.072, F16 3.380; MatMul оставался F32.
- Config-A + SB ON/OFF: 5 OFF + 5 ON; разница 1–3% нестабильна, без победителя.
- 1148 clean F32 thermal rebuild: Voice CI #481 / run `51868999792` успешен; APK versionCode 1148 / `0.3.5.10.6` собран и установлен пользователем. Пользователь подтвердил thermal regression при ~44 °C; подробности и ограничения — в Atlas/Engineering History и thermal report.
- 42 °C при отключившемся cooler/зарядке — тепловой confounder; не использовать как честный сравнительный результат.
- ARM F16F32 runtime switch не возвращать без новой гипотезы.
- FULL/SUMMARY не показали устойчивого RTF преимущества, но обе возможности журнала должны оставаться в каждой сборке.

## 7. Как документировать каждую работу

После каждого изменения или теста:

1. Добавить новую запись в конец `docs/history/BRAT-Voice-Engineering-History.md`.
2. Обновить соответствующий ID и статус в Atlas.
3. Обновить отчёт конкретного эксперимента: методика, все повторы, средние/медианы/разброс, ссылки на логи, SHA/CI/artifact/APK, валидность и confounders.
4. Обновить текущую сводку `docs/PROJECT.md`, если реально изменилось текущее состояние.
5. Обновить этот memo, только если изменились постоянные правила, build gates, текущая точка входа или критические решения.
6. Не удалять старые отчёты, не переписывать хронологию так, будто старой ошибки не было. Исправление фиксировать отдельным dated note.
7. В экспериментальной ветке держать её experiment passport/activity log; общую историю и Atlas обновлять в документационной рабочей ветке, не плодить копии.

## 8. Режим возвращения после ночного перерыва

При новом сеансе после примерно девяти часов:

- Не предполагать, что CI продолжил работу или APK появился. Проверить live status.
- Не предполагать, что пользователь установил последний APK. Спросить только если факт установки влияет на следующий шаг и не подтверждён в переписке/логе.
- Сначала показать себе последние 1–3 записи истории и active task.
- Сверить branch HEAD, exact SHA, CI run/attempt, artifacts и последние docs.
- Если тест был начат, но его результат не подтверждён, продолжать с проверки его фактического состояния; не создавать параллельный build.
- Не начинать новый эксперимент до закрытия/архивации текущего результата.
- Если история содержит конфликтующие labels или цифры, приостановиться и разрешить конфликт по raw logs, source and user's explicit corrections.

Важно: ассистент не выполняет автономное пробуждение или обновление памяти в отсутствие запущенного сеанса. Этот протокол предназначен для надёжного восстановления контекста при следующем обращении; никакой фоновой работы не подразумевается.

## 9. Стартовая позиция на 2026-12-26 — утверждённый план MATH

Gate-Up (packed Gate+Up / SwiGLU, Group B2) — предыдущий отдельный этап. Следующие технологии проверять строго в таком порядке:

1. **GEMM** — первым: восстановить точный внешний источник, найденный ранее в интернете; изучить оригинальную реализацию, лицензию, ARM64/Android совместимость, shapes/dtypes, зависимости и точку интеграции в GGML/Qwen. Составить integration passport, затем отдельный билд и A/B.
2. **MUL_MAT / GGML MatMul** — вторым, только после GEMM: восстановить его внешний источник, разобрать operator/backend dispatch и точку интеграции, затем отдельный билд и A/B.
3. **KleidiAI** — третьим, после GEMM и MUL_MAT.
4. **ARM DotProd / SDOT**, включая K-Quant/Q8 — четвёртым, после KleidiAI.

Источники GEMM и MUL_MAT ещё нужно восстановить. Не выбирать случайный проект по названию, не придумывать kernel и не писать код до проверки upstream URL/commit, лицензии, совместимости, зависимости, dispatch/insertion point и fallback. GEMM + MUL_MAT объединять только после самостоятельной интеграции и A/B обоих направлений.

Не предлагать и не приписывать пользователю NEON F32 4×4 GEMM microkernel: такого пункта в утверждённом плане нет.

**EMLL GEMM candidate (2026-12-26):** the first concrete candidate is https://github.com/netease-youdao/EMLL (Apache-2.0; AArch64/Android; FP32/FP16/int8 GEMM). It is only approved for source audit and isolated benchmark preparation, not app integration. Read `docs/optimization/GEMM-EMLL-Candidate-Passport.md`. First prove actual Q4_K_M runtime tensor dtypes/shapes; EMLL is not a direct Q4_K/Q5_K/Q6_K backend. Validate its column-major output mapping against GGML, and prove serial-only vs OpenMP build mode before any device comparison. Preserve clean F32 + FULL/SUMMARY, 4 threads, final dump, no ARM switch, AudioTrack 400 ms. MUL_MAT remains second.

Сохраняются: golden F32 baseline, 4 CPU threads, фиксированный протокол сравнений, AudioTrack 400 ms и streaming architecture. В этих экспериментах не менять playback/PIPE/AUDIO параллельно.


## Дополнение 2026-12-26 — термальный результат

- Пользователь подтвердил просадку производительности clean F32 при температуре POCO X7 Pro около 44 °C; по наблюдению пользователя, при таком нагреве хуже работает весь телефон. Модель эффекта — непрерывная температурная деградация: нет универсального порога начала; с ростом температуры постепенно растёт RTF. Точную форму/наклон зависимости пока не измеряли; 26/27/30 °C примеры пользователя, не извлечённые данные.
- Пользователь не наблюдал дополнительной SB-регрессии на горячем устройстве. В raw JSONL SB ON/OFF блоки дают противоположное направление в FULL и SUMMARY; не объявлять причинную нейтральность SB доказанной.
- Горячий тест не использовать как normal-temperature baseline. Ссылки и числа находятся в разделе THERMAL Atlas и отчёте `docs/activity/thermal-test-clean-f32-44c-2026-12-26.md` на clean F32 experiment branch.


- **Thermal interpretation correction (2026-12-26):** do not frame the effect as threshold-triggered. User describes continuous temperature-dependent performance loss, with RTF progressively rising as device temperature rises. No universal onset temperature is assumed. The illustrative 26/27/30 °C values are not a measured curve; do not claim exact linear proportionality until multi-point controlled data exists.
