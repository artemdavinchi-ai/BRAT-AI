# BRAT Voice — Foundation / каноническая основа

**Назначение:** единая точка истины для исходной основы BRAT Voice и всех последующих диагностических и оптимизационных веток. При конфликте предположений приоритет имеют точные commit ancestry и паспорта Group A/B.

## 1. Каноническая основа для Talker Groups A и B

<badge>КАНОНИЧЕСКАЯ ОСНОВА</badge>

- **Точный source SHA:** `78fd4dbc32362285a06e9f43ac4b229369c0423e`
- **Тип:** clean golden F32 base; исходная F32-арифметика, без Gate-Up Group A/B изменений.
- **Подтверждение Group A:** commit `f61a59681871e1c6fcbd7bea13fc66599a7b7736` («port Gate-Up patch onto golden F32 base») имеет родителем именно `78fd4dbc...`.
- **Подтверждение Group B:** паспорт `docs/activity/optimization-talker-gate-up-b-golden-f32-2026-12-26.md` прямо называет `78fd4dbc...` clean golden F32 base; Group B строилась отдельно от Group A.
- **Group A branch:** `optimization/talker-gate-up-a-golden-f32-2026-12-26`.
- **Group B branch:** `optimization/talker-gate-up-b-golden-f32-2026-12-26`.

Первичные подтверждения:
- [Commit 78fd4dbc](https://github.com/artemdavinchi-ai/BRAT-AI/commit/78fd4dbc32362285a06e9f43ac4b229369c0423e)
- [Group A activity passport](https://github.com/artemdavinchi-ai/BRAT-AI/blob/optimization/talker-gate-up-a-golden-f32-2026-12-26/docs/activity/optimization-talker-gate-up-a-golden-f32-2026-12-26.md)
- [Group B activity passport](https://github.com/artemdavinchi-ai/BRAT-AI/blob/optimization/talker-gate-up-b-golden-f32-2026-12-26/docs/activity/optimization-talker-gate-up-b-golden-f32-2026-12-26.md)

**Это и есть общая основа, на которую опирались Groups A и B.** Не заменять её другой сборкой только потому, что другая ветка позже получила название clean F32 или thermal baseline.

## 2. Не путать с другими F32-сборками

- `14e9336043fadc1efbae29e6ba75e3e934060348`, ветка `experiment/sb-cross-baseline-clean-1145-2026-12-26`, APK 1148 / `0.3.5.10.6` — отдельная clean F32 thermal rebuild. Она полезна как контрольная сборка для соответствующей температурной серии, но **не является родительской основой Talker Groups A/B**.
- `83933af97dfc08cbf531f17e2226d507cbb2df2f` — Config A (F16 DAC weights + F32 compute), не clean F32.
- Commit `78fd4dbc...` не является Group A или Group B реализацией: это их общий чистый F32 исходник.

## 3. Обязательные invariants для новых веток от этой основы

1. Не возвращать экспериментальный ARM F16xF32 runtime-переключатель или его custom kernel без отдельной новой гипотезы и явного разрешения.
2. Сохранять постоянную диагностическую инфраструктуру FULL/SUMMARY и итоговый dump в конце синтеза.
3. SUMMARY не должен удалять или отключать возможность FULL/DETAILED journal.
4. AudioTrack threshold — 400 ms.
5. Стандартное число CPU threads — 4.
6. Сохранять streaming-путь и исходную F32-арифметику, если конкретный эксперимент явно не меняет ровно один из этих аспектов.
7. Каждая ветка — от точного SHA, записанного в паспорте; Group B не накладывается поверх Group A.

Перед передачей APK проверить source SHA, diff, runtime flags, отсутствие ARM F16xF32 UI/runtime switch, journal FULL/SUMMARY, final dump, AudioTrack threshold, thread default, package/version/signature и artifact SHA. Зелёный CI сам по себе этих условий не доказывает.

## 4. Отдельная thermal rebuild 1148

- Branch: `experiment/sb-cross-baseline-clean-1145-2026-12-26`
- Commit: `14e9336043fadc1efbae29e6ba75e3e934060348`
- VersionCode / VersionName: `1148 / 0.3.5.10.6`
- CI #481, run `51868999792`
- Эта сборка зафиксирована как clean F32 rebuild для thermal test, где пользователь сообщил температуру около 44 °C.
- Не использовать её задним числом как родителя Groups A/B.

## 5. Правило выбора основы

Для продолжения или повторения Talker Groups A/B и работ, которые должны сравниваться с ними, использовать `78fd4dbc32362285a06e9f43ac4b229369c0423e` как исходную clean golden F32 основу, а затем переносить только необходимые подтверждённые диагностические инфраструктурные изменения отдельными коммитами. Не брать Group A/B ветки как взаимную основу.

Если будущая задача явно требует именно thermal rebuild 1148, использовать её отдельную ветку и паспорт. Не смешивать эти два назначения.

## Журнал исправлений

### 2026-12-26 — исправление идентификации общей основы Groups A/B

Первичная проверка ancestry Group A показала, что реализация Gate-Up Group A была портирована непосредственно поверх `78fd4dbc32362285a06e9f43ac4b229369c0423e`. Паспорт Group B независимо и прямо указывает тот же SHA как clean golden F32 base. Предыдущая редакция ошибочно назначила thermal rebuild 1148 общей основой. Исправлено: `78fd4dbc...` — общая основа Groups A/B; `14e933...` — отдельная thermal rebuild 1148.
