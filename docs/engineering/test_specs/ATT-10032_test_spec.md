# Stage 2: Requirement & Test Specification - ATT-10032: Triathlon Race Sport Type, Standard Distances & Leg/Transition Splits

**Ticket**: `ATT-10032` (`5 SP`, `Feature`, `tier-a`) | **Parent Epic**: `ATT-9024` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-05_02_Spät` | **Branch**: `feature/ATT-10032` (base `d28cb1a2`)  
**Requirement Mapping**: `REQ-REV-027` (`REQ-REV-027.1`–`.4`) | **Test Spec ID**: `TST-REV-027` (`TST-REV-027.1`–`.4`)  
**Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-05

---

## 1. Requirement Specification (`REQ-REV-027`)

### 1.1 Attributes
* **Priority**: Medium | **Type**: Functional | **Verification Method**: Unit, Integration, On-Device Manual
* **System Requirement(s)**: `Derived (SW-only)` refining `SYSREQ-TRK-004` & `SYSREQ-DEX-001`
* **Implementation**: `RaceResultsSchema.kt`, `WorkoutSummariesDatabaseManager.java`, `RaceResultsStore.kt`, `ImportEngine.kt`, `FitRaceResultCodec.kt`, `RaceResult.kt`, `RaceResultFormState.kt`, `TriathlonSplitsComponents.kt`, `OfficialRaceResultFormCard.kt`, `EditWorkoutViewModel.kt`, `EditWorkoutScreen.kt`, `OfficialRaceResultSummaryCard.kt`, `ManualRaceEntryModels.kt`, `ManualRaceEntrySheet.kt`, `StandaloneRaceCard.kt`, `MilestoneModels.kt`, `MilestoneShowcaseComponents.kt`, `RaceHistoryEvaluator.kt`, `RaceHistoryEvaluationView.kt`, `RaceHistoryCharts.kt`, `RacesAndEpicsViewModel.kt`, `bsport_triathlon.xml`, `values*/strings_race_results.xml`, `values*/strings_race_history.xml`
* **Localization Parity**: All 9 locales (`en`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`) across `values*/strings_race_results.xml` (`race_result_preset_tri_sprint`, `race_result_preset_tri_olympic`, `race_result_preset_tri_middle`, `race_result_preset_tri_full`, `race_result_sport_label`, `race_result_triathlon_splits_title`, `race_result_triathlon_splits_count`, `race_result_split_swim`, `race_result_split_t1`, `race_result_split_bike`, `race_result_split_t2`, `race_result_split_run`, `race_result_split_time_label`, `race_result_split_distance_label`, `race_result_sum_splits_action`) and `values*/strings_race_history.xml` (`race_history_sport_triathlon`, `race_history_dist_tri_sprint`, `race_history_dist_tri_olympic`, `race_history_dist_tri_middle`, `race_history_dist_tri_full`), zero inline emojis (`ATT-5400`).

### 1.2 Normative Clauses
1. **`RaceSportType` Isolation, SQLite v37 Schema & `.attbackup`/FIT Parity (`REQ-REV-027.1`)**:
   * `RaceResult.kt` **SHALL** define race-domain `RaceSportType` (`RUN="RUN"`, `BIKE="BIKE"`, `TRIATHLON="TRIATHLON"`, `OTHER="UNKNOWN"`) and immutable `TriathlonSplits` (`swimTimeMs`, `swimDistanceM`, `t1TimeMs`, `bikeTimeMs`, `bikeDistanceM`, `t2TimeMs`, `runTimeMs`, `runDistanceM` — all nullable), keeping `BSportType.java` unmodified.
   * `WorkoutSummariesDbHelper.DB_VERSION` **SHALL** increment `36 -> 37` (auto-synced in `DatabaseSchemaRegistry`) adding those 8 nullable columns (`INTEGER` / `REAL`, `27` total columns) symmetrically in `RaceResultsSchema.CREATE_TABLE_SQL` and idempotent `RaceResultsSchema.migrateToV37(db)`.
   * `RaceResultsStore`, `ImportEngine.ALLOWED_RACE_RESULTS_COLUMNS` + `StandaloneRaceImportHelper` (linked + standalone `.attbackup` restore/merge & v33–v36 legacy hydration), and `FitRaceResultCodec` optional fields `20..28` (non-race & non-triathlon FIT files strictly byte-identical) **SHALL** round-trip all 8 split fields and `bSport = "TRIATHLON"`.
2. **Triathlon Presets & Collapsible Swim/T1/Bike/T2/Run Editor (`REQ-REV-027.2`)**:
   * `RaceDistanceCategory` / `RaceDistancePreset` **SHALL** provide `TRI_SPRINT` (`25.75 km`: `750 m`/`20 km`/`5 km`), `TRI_OLYMPIC` (`51.5 km`: `1.5 km`/`40 km`/`10 km`), `TRI_MIDDLE_70_3` (`113 km`: `1.9 km`/`90 km`/`21.1 km`), `TRI_FULL` (`226 km`: `3.8 km`/`180 km`/`42.2 km`), and `CUSTOM`, auto-filling Metric (`m` swim, `km` bike/run) or Imperial (`yd` swim, `mi` bike/run) while storing exact SI meters.
   * Both `ManualRaceEntrySheet` and `OfficialRaceResultFormCard` (`EditWorkoutScreen`) **SHALL** expose a 4-chip `FlowRow` `RaceSportType` selector (`[Run, Bike, Triathlon, Other]`, `Other` far right per `§1.2`) and a collapsible M3 `TriathlonSplitsEditorSection` visible only when `TRIATHLON` is active, supporting optional Swim/T1/Bike/T2/Run times & leg distances, inline validation, 1-tap *"Sum splits $\to$ Official Time"*, and preserving `"TRIATHLON"` on same-day workout link (`ManualRaceFormState.toLinkedRaceResult`).
3. **Triathlon Split Display & Race History Evaluation (`REQ-REV-027.3`)**:
   * Shared `TriathlonSplitsDisplayStrip` **SHALL** render populated Swim/T1/Bike/T2/Run split pills across `OfficialRaceResultSummaryCard`, `MilestoneOfficialResultStrip` (`StandaloneRaceCard` + linked Race cards), and `EvaluatedRaceEntryCard` (`History & Trends`), with dedicated `<vector>` icon `bsport_triathlon.xml` on `StandaloneRaceCard`.
   * `RaceHistoryEvaluator` / `RaceHistoryEvaluationView` **SHALL** group by `RaceSportType` (`[RUN, BIKE, TRIATHLON, OTHER]`), add `CAT_TRI_SPRINT`/`CAT_TRI_OLYMPIC`/`CAT_TRI_MIDDLE_70_3`/`CAT_TRI_FULL` to `STANDARD_BUCKETS` (with sport-aware inference, `TRIATHLON -> CAT_TRI_OLYMPIC` fallback, Career Summary & `SportingJourneyInsightQueries` PRs, and Official Time Progression plotting), and omit meaningless combined multi-discipline pace/speed for Triathlon entries.
4. **9-Locale Parity, Stress-Locale Ergonomics & Architecture Invariants (`REQ-REV-027.4`)**:
   * Zero mid-word wrapping or truncation on `360.dp @ 1.3x` in `en`, `de`, `pl` (`Rule 8.5`); `0` inline `Color(0x...)` outside `Color.kt`; `WorkoutSummariesDatabaseManager.java <= 3,148` LoC; `WorkoutRepository.kt <= 5,117` LoC; all non-monolith files `< 1,500` LoC; `docs/architecture.md` & `persistence_managers.md` synchronized (`Rule 8.8`).

---

## 2. Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Net-new `REQ-REV-027` (`req_aftermath_reviews.md`) refining `REQ-DAT-051`, `REQ-WKO-040`, `REQ-REV-020`, `REQ-REV-026`.
2. **Historical Origin & Commit Trace**: `d2fb2400` (`ATT-9025`), `fef45f1e` (`ATT-9026`), `d83aa203` (`ATT-9866`), `41cef85c` (`ATT-10031`).
3. **Root Reason for Existing Formulation**: `BSportType` encodes 2-bit sensor bitmasks (`or()`); `RaceResults.bSport` (`TEXT`) and nullable companion columns were designed for non-disruptive schema evolution.
4. **Preservation of Core Invariants**: `BSportType` unmodified; Run/Bike/Other presets & legacy rows preserved; non-race/non-triathlon FIT exports byte-identical; monolith LoC ceilings & non-destructive untoggle intact.

---

## 3. Acceptance Criteria (Given-When-Then)
* **AC-1 (DB v37 Migration & Backup/FIT Parity)**: *Given* a v36 (or v32) `WorkoutSummaries.db`, *When* upgraded idempotently to v37 and compared with fresh `onCreate()`, *Then* `RaceResults` has `27` identical columns, legacy rows hydrate with `null` splits, `.attbackup` restore/repeat incremental merge preserves linked & standalone Triathlon splits (`0` duplicates), and FIT `20..28` round-trips while non-triathlon FIT stays byte-identical.
* **AC-2 (Triathlon Presets & Splits Entry)**: *Given* `ManualRaceEntrySheet` or `EditWorkoutScreen` (`Race` on), *When* selecting `Triathlon` and `Olympic`, *Then* presets show Sprint/Olympic/Middle (70.3)/Full/Custom, distances auto-fill (`51.5 km`, `1500 m`/`40 km`/`10 km`), Swim/T1/Bike/T2/Run fields validate optional times/distances, *"Sum splits"* fills Official Time, and same-day workout link preserves `"TRIATHLON"`.
* **AC-3 (Display & History Evaluation)**: *Given* saved Triathlon races with splits, *When* viewing Workout Detail, `Races -> List`, and `Races -> History & Trends`, *Then* Swim/T1/Bike/T2/Run pills display cleanly, Triathlon appears in `[Run, Bike, Triathlon, Other]` filter with Career Summary PRs & Official Time Progression, and bogus combined pace/speed is omitted.
* **AC-4 (9-Locale & `360.dp @ 1.3x` Stress UI)**: *Given* `en`, `de`, and `pl` at `360.dp @ 1.3x` across Light/Dark/AMOLED, *When* rendering sport chips, presets, split editor, and split cards, *Then* zero clipping, overflow, or mid-word wrapping occurs (`Rule 8.5`).

---

## 4. Test Specification & Traceability Matrix (`TST-REV-027`)
| Test Case | Scope & Concrete Assertions | Target Test Suite(s) | Requirement | Status |
| :--- | :--- | :--- | :---: | :---: |
| `TST-REV-027.1` | `v36 -> v37` & `v32 -> v37` idempotent `onCreate`/`onUpgrade` parity (`27` cols), `DatabaseSchemaRegistry == 37`, legacy `null` split hydration, `.attbackup` linked+standalone merge deduplication, FIT `20..28` round-trip & non-triathlon byte parity | `WorkoutSummariesRaceResultsMigrationTest`, `SqliteSchemaParityContractTest`, `DatabaseSchemaRegistryParityContractTest`, `BackupMigrationCycleTest`, `FitLosslessRoundTripTest` | `REQ-REV-027.1` | Planned |
| `TST-REV-027.2` | `RaceSportType` keys, Metric (`m`/`km`) & Imperial (`yd`/`mi`) Triathlon preset auto-fill -> exact SI meters, Swim/T1/Bike/T2/Run parsing/validation/partial splits/sum-splits helper, sport-switch reconciliation, same-day link preserving `"TRIATHLON"` | `RaceResultFormStateTest`, `EditWorkoutRaceResultViewModelTest`, `ManualRaceEntryTest` | `REQ-REV-027.2` | Planned |
| `TST-REV-027.3` | `RaceHistoryEvaluator` `[RUN, BIKE, TRIATHLON, OTHER]` grouping, `TRI_*` buckets & distance inference, Career PRs, Official Time Progression, omitted bogus pace/speed; `TriathlonSplitsDisplayStrip` in Summary/Standalone/History cards | `RaceHistoryEvaluatorTest`, `RaceHistoryEvaluationUiTest`, `OfficialRaceResultUiTest`, `ManualRaceEntryUiTest` | `REQ-REV-027.3` | Planned |
| `TST-REV-027.4` | 9-locale parity (`strings_race_results.xml`, `strings_race_history.xml`, `0` emojis), `de`/`pl`/`en` `360.dp @ 1.3x` Light/Dark/AMOLED UI & live `emulator-5554` inspection (`Rule 8.5`), `ThemeColorCentralizationAuditTest`, `ArchitectureConformanceContractTest` | `ManualRaceEntryUiTest`, `OfficialRaceResultUiTest`, `RaceHistoryEvaluationUiTest`, `TranslationParityTest`, `ThemeColorCentralizationAuditTest`, `ArchitectureConformanceContractTest` | `REQ-REV-027.4` | Planned |
