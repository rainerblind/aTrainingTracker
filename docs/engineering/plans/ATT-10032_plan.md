# Stage 3: Implementation Plan - ATT-10032: Triathlon Race Sport Type, Standard Distances & Leg/Transition Splits

**Ticket**: `ATT-10032` (`5 SP`, `Feature`, `tier-a`) | **Parent Epic**: `ATT-9024` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-05_02_Spät` | **Branch**: `feature/ATT-10032` (base `d28cb1a2`) | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-05  
**Requirement Mapping**: `REQ-REV-027` (`REQ-REV-027.1`–`.4`) | **Test Mapping**: `TST-REV-027` (`TST-REV-027.1`–`.4`)

---

## 1. Architecture, Schema Migration & Machine-Checkable LoC Budgets (`SWE.2` / `SWE.3`)
* **`RaceSportType` Isolation (Zero `BSportType` Mutation)**: Introduce race-domain `enum class RaceSportType(storageKey, labelRes, iconResId)` (`RUN="RUN"`, `BIKE="BIKE"`, `TRIATHLON="TRIATHLON"`, `OTHER="UNKNOWN"`) and immutable `data class TriathlonSplits(swimTimeMs, swimDistanceM, t1TimeMs, bikeTimeMs, bikeDistanceM, t2TimeMs, runTimeMs, runDistanceM)` inside `ui/aftermath/RaceResult.kt`. `BSportType.java` (bitmask `or()`) stays 100% untouched. `RaceResults.bSport` (`TEXT`) persists `"TRIATHLON"` seamlessly alongside legacy `"RUN"`/`"BIKE"`/`"UNKNOWN"`.
* **SQLite `WorkoutSummaries.db` `v36 -> v37` (`Rule 64`) & Backup/FIT Parity**: Add 8 nullable columns (`swim_time_ms INTEGER`, `swim_distance_m REAL`, `t1_time_ms INTEGER`, `bike_time_ms INTEGER`, `bike_distance_m REAL`, `t2_time_ms INTEGER`, `run_time_ms INTEGER`, `run_distance_m REAL`; `27` total columns) to `RaceResultsSchema.CREATE_TABLE_SQL` and idempotent `@JvmStatic fun migrateToV37(db: SQLiteDatabase)` (using `PRAGMA table_info` + `ALTER TABLE ... ADD COLUMN`). `WorkoutSummariesDbHelper.DB_VERSION` bumps `36 -> 37` (auto-synced in `DatabaseSchemaRegistry`) and calls `if (oldVersion < 37) RaceResultsSchema.migrateToV37(db);` (`+1` LoC in `WorkoutSummariesDatabaseManager.java`; `+0` LoC in `WorkoutRepository.kt`). Add the 8 columns to `RaceResultsStore` and `ImportEngine.ALLOWED_RACE_RESULTS_COLUMNS` (auto-covering linked & standalone `.attbackup` merge/dedup in `StandaloneRaceImportHelper`), and optional FIT 2.0 fields `20..28` in `FitRaceResultCodec` (`fields 0..19` & non-triathlon FIT files remain byte-identical).
* **Shared DRY Triathlon UI Components (`coding_standards.md §1.1`)**: Extract `TriathlonSplitsEditorSection` and `TriathlonSplitsDisplayStrip` into a dedicated `ui/aftermath/editworkout/TriathlonSplitsComponents.kt` (`<= 340` LoC) reused across `OfficialRaceResultFormCard`, `ManualRaceEntrySheet`, `OfficialRaceResultSummaryCard`, `MilestoneOfficialResultStrip` (`StandaloneRaceCard` + linked Race cards), and `EvaluatedRaceEntryCard` (`History & Trends`).

| Target Production File (`app/src/main/java/com/atrainingtracker/trainingtracker/...`) | Current LoC | Target LoC Cap | Change Summary |
| :--- | :---: | :---: | :--- |
| `database/RaceResultsSchema.kt` | 79 | <= 170 | 8 nullable split column constants, v37 `CREATE_TABLE_SQL`, idempotent `migrateToV37(db)` |
| `database/WorkoutSummariesDatabaseManager.java` | 3146 | <= 3148 | Bump `DB_VERSION = 37`, 1-line `if (oldVersion < 37) RaceResultsSchema.migrateToV37(db);` |
| `repositories/RaceResultsStore.kt` | 255 | <= 330 | Symmetric `toContentValues` & `readCursorRow` mapping for 8 nullable split columns |
| `migration/ImportEngine.kt` | 870 | <= 890 | Register 8 split columns in `ALLOWED_RACE_RESULTS_COLUMNS` for `.attbackup` merge |
| `exporter/writer/FitRaceResultCodec.kt` | 274 | <= 420 | Optional FIT 2.0 developer fields `20..27` (splits) + `28` (`race_sport` for `TRIATHLON`) |
| `ui/aftermath/RaceResult.kt` | 87 | <= 210 | `RaceSportType`, `TriathlonSplits`, `RaceDistanceCategory` `TRI_*` keys & meter constants |
| `ui/aftermath/editworkout/RaceResultFormState.kt` | 593 | <= 780 | `TRI_*` presets (Metric `m`/`km`, Imperial `yd`/`mi`), split text/validation/sum helper |
| `ui/aftermath/editworkout/TriathlonSplitsComponents.kt` | 0 (new) | <= 360 | Reusable collapsible `TriathlonSplitsEditorSection`, `RaceSportChipRow`, `TriathlonSplitsDisplayStrip` |
| `ui/aftermath/editworkout/OfficialRaceResultFormCard.kt` | 620 | <= 710 | Mount `RaceSportChipRow` + conditional `TriathlonSplitsEditorSection` |
| `ui/aftermath/editworkout/EditWorkoutViewModel.kt` + `EditWorkoutScreen.kt` | 830 / 906 | <= 900 / <= 940 | Wire race sport override & split field callbacks (`EditWorkoutViewModel` preserves sport sync) |
| `ui/aftermath/workoutdetail/OfficialRaceResultSummaryCard.kt` | 384 | <= 430 | Render `TriathlonSplitsDisplayStrip`; omit meaningless combined pace/speed for Triathlon |
| `ui/aftermath/milestones/ManualRaceEntryModels.kt` + `ManualRaceEntrySheet.kt` | 449 / 802 | <= 520 / <= 870 | Switch to `RaceSportType`, preserve `"TRIATHLON"` on same-day link, mount `RaceSportChipRow` + splits |
| `ui/aftermath/milestones/StandaloneRaceCard.kt` + `MilestoneModels.kt` + `MilestoneShowcaseComponents.kt` | 335 / 322 / 1319 | <= 360 / <= 350 / <= 1350 | `bsport_triathlon.xml` icon, `hasAnyTriathlonSplit()` display guard, `TriathlonSplitsDisplayStrip` |
| `ui/aftermath/milestones/RaceHistoryEvaluator.kt` + `RaceHistoryEvaluationView.kt` + `RaceHistoryCharts.kt` | 1066 / 973 / 1051 | <= 1160 / <= 1040 / <= 1070 | `RaceSportType` grouping (`[RUN, BIKE, TRIATHLON, OTHER]`), `CAT_TRI_*` buckets & PRs, split summary line |
| `ui/aftermath/milestones/RacesAndEpicsViewModel.kt` | 390 | <= 410 | Pass `form.sportType.toPreferredBSportType()` to `findSameDayRaceCandidates` (`WorkoutRepository.kt` `+0` LoC) |

---

## 2. UI Consistency (`docs/design_guidelines.md`) & Upgrade-Path Behaviour (§5.6)
* **UI Consistency**: (1) **Sport Selector (`§1.2`)**: 4-option wrapping `FlowRow` of M3 `FilterChip`s (`RoundedCornerShape(8.dp)`, `maxLines = 1, softWrap = false`, `Other` strictly far right: `[Run, Bike, Triathlon, Other]`) preventing `de`/`pl` `360.dp @ 1.3x` truncation. (2) **Collapsible Triathlon Splits**: M3 `Surface(RoundedCornerShape(8.dp))` defaulting expanded when `TRIATHLON` is active, chronological order (`Swim [Time|Dist] -> T1 [Time] -> Bike [Time|Dist] -> T2 [Time] -> Run [Time|Dist]`) with 1-tap *"Sum splits $\to$ Official Time"* helper. (3) **Vector Icon (`§5.5`)**: New `48dp` `<vector>` `app/src/main/res/drawable/bsport_triathlon.xml` (never `<layer-list>` in Compose `painterResource`). (4) **Split Pills**: Wrapping `FlowRow` tonal pills (`RoundedCornerShape(8.dp)`, `surfaceContainerHighest`, `0.5.dp outlineVariant`) using strictly `MaterialTheme.colorScheme` / `TTColor` tokens (`0` inline hex colors, `0` inline emojis).
* **Upgrade-Path Behaviour (`§5.6`)**: Existing v36 (or v32–v35) users upgrade transparently via additive nullable `ALTER TABLE` columns; all existing Run/Bike/Other `RaceResults` rows retain identical values with `null` splits, zero behavior change on Run/Bike/Other forms, and clean legacy `.attbackup` restore/merge.

---

## 3. System Invariants & Preserved Contracts
1. `BSportType.java` enum values and `or()` bitmask remain 100% untouched; `WorkoutRepository.kt` remains `<= 5,117` LoC (`+0` LoC) and `WorkoutSummariesDatabaseManager.java` remains `<= 3,148` LoC (`+1` LoC).
2. Existing `RaceResults` rows, FIT fields `0..19` & radar index `0`, byte-identical non-race & non-triathlon FIT exports, Run/Bike/Other distance presets, non-destructive Race untoggle, and `REQ-UI-2807` destructive delete remain 100% intact.
3. **Strict Code Lock (`Rule 4.1`)**: Zero `app/src/` edits during Stages 1–3; Stage 4 begins strictly after `check-gate <Gate3-Subtask-Key>` exits `0`.

---

## 4. Atomic Stage 4 Implementation Sequence
* **Step 0 — Gate 3 Code Lock Verification (`Rule 4.1`)**: Run `python3 /home/rainer/AndroidStudioProjects/aTrainingTracker/tools/jira_util.py check-gate <IMPL_PLAN_SUBTASK_KEY>` and confirm `GATE_PASSED` (`exit 0`).
* **Step 1 — Persistence, Domain Models, `.attbackup` & FIT (`REQ-REV-027.1`)**: Update `RaceResultsSchema.kt` (`CREATE_TABLE_SQL` + `migrateToV37`), `WorkoutSummariesDatabaseManager.java` (`DB_VERSION = 37` + 1-line `onUpgrade`), `RaceResult.kt` (`RaceSportType`, `TriathlonSplits`, `TRI_*` constants), `RaceResultsStore.kt`, `ImportEngine.kt` (`ALLOWED_RACE_RESULTS_COLUMNS`), and `FitRaceResultCodec.kt` (`fields 20..28`).
* **Step 2 — Form State, Shared Split Editor & Entry Flows (`REQ-REV-027.2`)**: Update `RaceResultFormState.kt` (`TRI_*` presets, swim `m`/`yd` + bike/run `km`/`mi` conversion, split validation, sum-splits helper), create `TriathlonSplitsComponents.kt` (`RaceSportChipRow`, `TriathlonSplitsEditorSection`, `TriathlonSplitsDisplayStrip`), and wire into `OfficialRaceResultFormCard.kt`, `EditWorkoutViewModel.kt`, `EditWorkoutScreen.kt`, `ManualRaceEntryModels.kt` (preserving `"TRIATHLON"` in `toLinkedRaceResult`), `ManualRaceEntrySheet.kt`, and `RacesAndEpicsViewModel.kt`.
* **Step 3 — Display Cards, Race History Evaluator & Vector Icon (`REQ-REV-027.3`)**: Create `app/src/main/res/drawable/bsport_triathlon.xml`, mount `TriathlonSplitsDisplayStrip` in `OfficialRaceResultSummaryCard.kt`, `MilestoneShowcaseComponents.kt` (`MilestoneOfficialResultStrip`), `StandaloneRaceCard.kt`, and `RaceHistoryEvaluationView.kt`, update `MilestoneModels.kt` (`hasShowcaseDisplayableResult`), and upgrade `RaceHistoryEvaluator.kt` / `RaceHistoryEvaluationView.kt` / `RaceHistoryCharts.kt` to `RaceSportType` + `CAT_TRI_*` buckets & PRs.
* **Step 4 — 9-Locale Strings (`REQ-REV-027.4`)**: Add all Triathlon preset, sport, and Swim/T1/Bike/T2/Run keys across all 9 locales in `values*/strings_race_results.xml` and `values*/strings_race_history.xml` (`0` emojis, positional args).
* **Step 5 — Continuous SWE.2 / SWE.3 Living Docs (`Rule 8.8`, `REQ-PRO-114`)**: Update `docs/architecture.md` and `docs/architecture/detailed_design/persistence_managers.md` (`WorkoutSummaries.db` v37, `RaceResults` 27 columns, `FitRaceResultCodec` `20..28`).
* **Step 6 — Verification, Stress UI, Live Emulator & Evidence Bundle (`TST-REV-027.1`–`.4`)**: Update `WorkoutSummariesRaceResultsMigrationTest` (`19 -> 27` cols + v36->v37 & legacy hydration), `BackupMigrationCycleTest`, `FitLosslessRoundTripTest`, `RaceResultFormStateTest`, `EditWorkoutRaceResultViewModelTest`, `OfficialRaceResultUiTest`, `ManualRaceEntryTest`, `ManualRaceEntryUiTest`, `RaceHistoryEvaluatorTest`, `RaceHistoryEvaluationUiTest` (`@Tst("TST-REV-027.*")`), run locked incremental Gradle (`--rerun`, never `--rerun-tasks`) including `SqliteSchemaParityContractTest`, `DatabaseSchemaRegistryParityContractTest`, `TranslationParityTest`, `ThemeColorCentralizationAuditTest`, `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`, `:app:detekt`, capture & inspect `de`/`pl`/`en` `360.dp @ 1.3x` Light/Dark/AMOLED + live `emulator-5554` PNGs via `read_file` (`Rule 8.5`), run `tools/auto_gate.py --ticket ATT-10032 --tier tier-a --write-bundle --advance-jira`, and promote `REQ-REV-027`/`TST-REV-027` to `[Verified]`.

---

## 5. Requirement-to-Step & Test Traceability Matrix
| Requirement | Plan Step(s) | Target File(s) | Test Case | Test Suite(s) |
| :--- | :---: | :--- | :---: | :--- |
| `REQ-REV-027.1` | Steps 1, 5 | `RaceResultsSchema`, `WorkoutSummariesDatabaseManager`, `RaceResultsStore`, `ImportEngine`, `FitRaceResultCodec`, `RaceResult` | `TST-REV-027.1` | `WorkoutSummariesRaceResultsMigrationTest`, `SqliteSchemaParityContractTest`, `DatabaseSchemaRegistryParityContractTest`, `BackupMigrationCycleTest`, `FitLosslessRoundTripTest` |
| `REQ-REV-027.2` | Step 2 | `RaceResultFormState`, `TriathlonSplitsComponents`, `OfficialRaceResultFormCard`, `EditWorkoutViewModel/Screen`, `ManualRaceEntryModels/Sheet`, `RacesAndEpicsViewModel` | `TST-REV-027.2` | `RaceResultFormStateTest`, `EditWorkoutRaceResultViewModelTest`, `ManualRaceEntryTest` |
| `REQ-REV-027.3` | Step 3 | `OfficialRaceResultSummaryCard`, `MilestoneShowcaseComponents`, `StandaloneRaceCard`, `MilestoneModels`, `RaceHistoryEvaluator/View/Charts`, `bsport_triathlon.xml` | `TST-REV-027.3` | `RaceHistoryEvaluatorTest`, `RaceHistoryEvaluationUiTest`, `OfficialRaceResultUiTest`, `ManualRaceEntryUiTest` |
| `REQ-REV-027.4` | Steps 4, 5, 6 | `values*/strings_race_{results,history}.xml`, `docs/architecture.md`, `persistence_managers.md` | `TST-REV-027.4` | `ManualRaceEntryUiTest`, `OfficialRaceResultUiTest`, `RaceHistoryEvaluationUiTest`, `TranslationParityTest`, `ThemeColorCentralizationAuditTest`, `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest` |
