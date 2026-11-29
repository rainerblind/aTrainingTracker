# ATT-9817 Walkthrough: MMP PR Benchmark Protection & Rolling Windows

**Document ID**: `DOC-WLK-ATT-9817`  
**Version**: 1.0.0  
**Status**: Draft  
**Approver**: Pending PO Sign-Off  
**Ticket**: `ATT-9817` (`tier-a`, Gate 3 `ATT-9832` PASSED) | **Target Release**: `V5.0.0`  
**Requirements / Tests**: `REQ-DAT-053` (`.1`–`.5`), `TST-DAT-053` (`.1`–`.5`)  
**Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-9817/`](../test_evidence/tickets/ATT-9817/)

## 1. Delivered Changes
1. **Duration-Dependent Physiological PR Ceilings (`REQ-DAT-053.1`)**:
   - Added `MAX_PLAUSIBLE_PR_5S_WATTS = 2500.0`, `MAX_PLAUSIBLE_PR_1M_WATTS = 1200.0`, `MAX_PLAUSIBLE_PR_5M_WATTS = 700.0`, `MAX_PLAUSIBLE_PR_20M_WATTS = 600.0`, `maxPlausiblePrWatts(durationSec)`, and `isPlausiblePrPower(durationSec, watts)` in `PowerPhysiologyCalculator.kt`.
   - Applied SQL `CASE` duration ceilings in `WorkoutMmpBenchmarkQueries.kt`, `AthleteMmpBenchmarkQueries.kt`, and `WorkoutSummariesDatabaseManager.getHistoricalPowerBenchmarks()`, plus live & post-workout breakthrough guards in `LiveMmpCurveData.getBreakthroughs()` and `WorkoutMmpCurveMath.buildUiModel()`.
2. **SQLite v34 `excludeFromPrs` Schema, Mapping Symmetry & UI Toggle (`REQ-DAT-053.2`, `.3`)**:
   - Bumped `WorkoutSummariesDbHelper.DB_VERSION` `33 -> 34` (`DatabaseSchemaRegistry` auto-synced), adding `WorkoutSummaries.EXCLUDE_FROM_PRS = "excludeFromPrs"` (`int DEFAULT 0`) symmetrically in `CREATE_TABLE`, `onUpgrade(oldVersion < 34)`, `updateWorkoutData`, `WorkoutData`, and `WorkoutDataMapper` (`Rule 20`).
   - Kept `WorkoutMmpBenchmarkQueries` strictly DB-only (`0` `.ui.*` imports, `REQ-PRO-050.5`); extracted `WorkoutMmpRepositoryHelper.kt` (`ui/aftermath/`) for backfill & `setWorkoutExcludedFromPrs` (emitting `WorkoutMutationEvent.Finalized(workoutId)`).
   - Wired 1-tap `Exclude from PRs` toggle + theme-token warning banner + Gold PR badge suppression in `WorkoutMmpCurveCard.kt` via `TrackOnMapAftermathViewModel.toggleExcludeFromPrs` across all 5 `TrackOnMapScreen` hosts (in-place snapshot refresh, zero `isLoading = true` pager unmount), plus matching toggle in `EditWorkoutScreen.kt` / `EditWorkoutViewModel.kt`.
3. **Configurable Rolling PR Reference Windows (`REQ-DAT-053.4`)**:
   - Persisted `MmpPrReferenceWindow` (`LAST_42_DAYS`, `LAST_90_DAYS`, `LAST_12_MONTHS`, `ALL_TIME`; default `ALL_TIME`) in `SettingsDataStore` (`KEY_MMP_PR_REFERENCE_WINDOW`).
   - Wired mock-safe `MmpSensorFilterHelper` observation in `TrackingViewModel` (preserving 0-arg `getHistoricalPowerBenchmarks()`), header window badge & `MmpPrReferenceWindowSelector` (`heightIn(min = 36.dp)`, `icon = {}`) through `TrackingTabGridContent.kt` into `SensorGridScreen.kt` Tab Config, and 4-option `MmpReferenceMode` (`Rule 82` nullable local override) in `WorkoutMmpCurveCard.kt`.
4. **9-Locale Parity, LoC Budgets & Living Docs (`REQ-DAT-053.5`)**:
   - Updated all 18 locale XML files (`values*/strings_workout_details.xml`, `values*/strings_cockpit.xml`; `pl` short All = `"Całość"`).
   - All 5 monoliths within ceiling: `WorkoutSummariesDatabaseManager.java` (`3,126/3,148`), `WorkoutRepository.kt` (`5,100/5,117`), `TrackingViewModel.kt` (`1,485/1,500`), `SettingsDataStore.kt` (`1,493/1,500`), `SensorGridScreen.kt` (`1,917/1,953`).
   - Synchronized `docs/architecture.md` (`v1.0.62`), `persistence_managers.md` (`v1.0.1`), `workout_repository.md` (`v1.0.11`), and promoted `REQ-DAT-053` & `TST-DAT-053` to `[Verified]` (`v1.0.79` / index `v1.0.240`).

## 2. Verification Summary
- **Targeted Gradle Tests (`21` suites, `0` failures, `0` new compiler warnings)**:
  - Migration & Schema: `WorkoutSummariesExcludePrMigrationTest` (`3/3`), `SqliteSchemaParityContractTest`, `DatabaseMigrationIndexTest`, `WorkoutSummariesRaceResultsMigrationTest`, `WorkoutSummariesEpicMigrationTest`, `WorkoutSummariesDatabaseManagerMigrationV31Test`, `DatabaseSchemaRegistryParityContractTest`.
  - Domain, Queries, DataStore & ViewModels: `PowerPhysiologyCalculatorTest` (`22/22`), `WorkoutDataMappingSymmetryTest`, `WorkoutMmpBenchmarkQueriesTest` (`6/6`), `AthleteMmpBenchmarkQueriesTest` (`6/6`), `SettingsDataStoreMmpWindowTest`, `TrackingViewModelMmpTest` (`10/10`), `LiveMmpCurveChartTest` (`6/6`), `WorkoutMmpCurveModelsTest` (`7/7`), `EditWorkoutViewModelTest`.
  - Compose UI, Stress Locales & Contracts: `WorkoutMmpCurveCardUiTest` (`11/11`, incl. `Rule 82` hydration & `StressLocaleComposeTestHelper` across `de`/`pl`/`es`/`fr` at `360.dp`/`1.3x`), `TranslationParityTest`, `ThemeColorCentralizationAuditTest`, `ArchitectureConformanceContractTest` (`13/13`), `DetailedDesignParityContractTest`.
- **Live `emulator-5554` (`Pixel_8_Android_15`) Verification (`0` logcat crashes/ANRs)**:
  - Verified authentic live SQLite `v33 -> v34` upgrade on device (`PRAGMA user_version = 34`, `excludeFromPrs` column present across 20 pre-existing workouts, live UI toggle persisted `excludeFromPrs = 1` on Workout `#6`).
  - Inspected all 4 screenshots via `read_file` (`Rule 8.5` 4-point checklist PASS — crisp geometry, WCAG contrast, zero mid-word wrapping, zero pager reset):
    - [`ATT-9817_emulator_light.png`](../test_evidence/tickets/ATT-9817/screenshots/ATT-9817_emulator_light.png)
    - [`ATT-9817_emulator_excluded_light.png`](../test_evidence/tickets/ATT-9817/screenshots/ATT-9817_emulator_excluded_light.png)
    - [`ATT-9817_emulator_dark.png`](../test_evidence/tickets/ATT-9817/screenshots/ATT-9817_emulator_dark.png)
    - [`ATT-9817_emulator_de.png`](../test_evidence/tickets/ATT-9817/screenshots/ATT-9817_emulator_de.png)
- **Governance**: `python3 tools/verify_requirement_governance.py --base-ref sprint/2026-11-28_02_Spät` exited `0`.
