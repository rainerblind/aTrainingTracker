# Stage 3 Implementation Plan: `ATT-11052`

**Ticket**: `ATT-11052` (`2 SP`, `Verbesserung`, `tier-a`) | **Requirements**: `REQ-SET-085` (`.2`, `.3`, `.5`, `.10`, `.14`) | **Tests**: `TST-SET-085` (`.6`, `.7`, `.9`), `TST-LOC-001` | **Base**: `sprint/2026-12-31_01_Früh` (`fbabec12`) | **Target Release**: `V5.1`

## 1. SWE.2 Architectural Decomposition, Concurrency & LoC Budgets (`Rule 8.8`, `REQ-PRO-114`, `REQ-PRO-129.2`)
- **Layering & Boundary Preservation**: `0` new subsystems/schemas (`WorkoutSummaries.db` stays v39), `0` UI/`strings*.xml` edits (`UI Consistency`: N/A), `0` `database/` upward imports, `0` public `*DatabaseManager`/`Cursor` getters (`Rule 81`).
- **Call-Site Impact Audit**:
  - `hasWorkoutBefore` / `hasPioneerEarlyAdopterWorkout` / `getEarliestWorkoutYear`: sole production caller is `ProFeatureManager.kt:88,94` (0 other prod callers; 0 ABI signature changes).
  - `insertImportedWorkout`: sole production caller is `LegacyImportEngine.kt:555` (serving FIT/TCX/GPX, `StravaBulkExportImporter`, `AutoImportManager`); `createNewTrackedWorkout` & `markWorkoutFinishedBlocking` (`TrackerService.java:1448,2479,2644`) retain immediate `notifyWorkoutPersisted`.
  - `.attbackup` restore: full restore (`MigrationEngine.performFullRestore:594`) restarts the process so `ProFeatureManager.init:72` reconciles automatically; incremental merge (`ImportEngine.importFromBackup:465-502`) adds post-close `ProFeatureManager.notifyWorkoutPersisted(context)`.
- **Concurrency & Dispatcher Ownership**:
  - `WorkoutSummariesDatabaseManager` read-only queries execute on `ProFeatureManager.ioDispatcher` (`Dispatchers.IO`) under WAL + `busy_timeout = 5000` with `try-with-resources` `Cursor` closure.
  - `WorkoutLiveIngestionService` calls `ProFeatureManager.notifyWorkoutPersisted(application)` non-blockingly off `TrackerService.mDbExecutor` (dispatches async onto `ProFeatureManager`'s `coroutineScope` + `ioDispatcher`, guarded for plain-JVM `SDK_INT == 0`).
  - `ImportEngine.performIncrementalImport` invokes `ProFeatureManager.notifyWorkoutPersisted(context)` strictly after `dedicatedDb.close()` (`finally` block) outside all SQLite locks/transactions.
- **SWE.3 Living Design Maintenance (`REQ-PRO-114`)**: Update `docs/architecture/detailed_design/persistence_managers.md` (`hasWorkoutBefore`/`getEarliestWorkoutYear` `TRACKED` filter + `REQ-SET-085`) and `docs/architecture/detailed_design/workout_repository.md` (native-only `notifyWorkoutPersisted` trigger + `insertImportedWorkout` decoupling), verified via `DetailedDesignParityContractTest`.

| Production File | Exact Planned Changes | Current -> Target LoC |
| :--- | :--- | :---: |
| `WorkoutSummariesDatabaseManager.java` | Add `TRACKED_SOURCE_FILTER` (`COALESCE(NULLIF(TRIM(source), ''), 'TRACKED') = 'TRACKED'`) to `hasWorkoutBefore` (`:1068`) & `getEarliestWorkoutYear` (`:1098`) | `2,163 -> <= 2,175 / 2,175` |
| `WorkoutLiveIngestionService.kt` | Route `insertImportedWorkout` (`:443`) directly to `summariesDao.insertWorkoutSummary(summaryValues)`; guard `insertWorkoutSummary` (`:398`) `notifyWorkoutPersisted` on `source.isNullOrBlank() \|\| source.trim() == WorkoutSource.TRACKED.name` | `780 -> <= 795 / 1,000` |
| `ImportEngine.kt` | Call `ProFeatureManager.notifyWorkoutPersisted(context)` inside `if (importedCount > 0)` post-`dedicatedDb.close()` (`:465-502`) | `907 -> <= 915 / 1,500` |
| `ProFeatureManager.kt` | Update KDoc of `notifyWorkoutPersisted` (`:315`) only (`0` behavioral changes; `alreadyPioneer \|\| ...` irrevocability intact) | `427 -> <= 430 / 1,500` |

## 2. Atomic Implementation Steps (Execute Strictly After Gate 3 `PASS`)
1. **Step 1 — Verify Gate 3 Sign-Off (`Rule 4.1`)**: Run `python3 tools/jira_util.py check-gate <IMPL_PLAN_SUBTASK_KEY>` and confirm exit `0` (`GATE_PASSED`) before modifying any file under `app/src/`.
2. **Step 2 — SQLite `TRACKED`-Only Filter (`REQ-SET-085.2`, `.5`)**:
   - In `WorkoutSummariesDatabaseManager.java`, add `private static final String TRACKED_SOURCE_FILTER = "COALESCE(NULLIF(TRIM(" + WorkoutSummaries.SOURCE + "), ''), '" + WorkoutSource.TRACKED.name() + "') = '" + WorkoutSource.TRACKED.name() + "'";`.
   - Update `hasWorkoutBefore` SQL to `"SELECT COUNT(*) FROM " + WorkoutSummaries.TABLE + " WHERE TRIM(" + WorkoutSummaries.TIME_START + ") != '' AND " + WorkoutSummaries.TIME_START + " <= ? AND " + TRACKED_SOURCE_FILTER`.
   - Update `getEarliestWorkoutYear` SQL to `"SELECT MIN(" + WorkoutSummaries.TIME_START + ") FROM " + WorkoutSummaries.TABLE + " WHERE TRIM(" + WorkoutSummaries.TIME_START + ") != '' AND " + TRACKED_SOURCE_FILTER`.
3. **Step 3 — Decouple External Imports & Guard `insertWorkoutSummary` (`REQ-SET-085.10`, `.14`)**:
   - In `WorkoutLiveIngestionService.kt`, change `insertImportedWorkout` (`:443`) to `return summariesDao.insertWorkoutSummary(summaryValues)` (zero `notifyWorkoutPersisted` invocation).
   - In `insertWorkoutSummary(values)` (`:395-401`), compute `val rawSource = values.getAsString(WorkoutSummaries.SOURCE)` and invoke `ProFeatureManager.notifyWorkoutPersisted(application)` iff `rowId > 0L && (rawSource.isNullOrBlank() || rawSource.trim() == WorkoutSource.TRACKED.name)`.
   - Retain `ProFeatureManager.notifyWorkoutPersisted(application)` in `markWorkoutFinishedBlocking` (`:163`) and update KDoc in `ProFeatureManager.kt:315`.
4. **Step 4 — Incremental `.attbackup` Restore Reconciliation (`REQ-SET-085.10`)**:
   - In `ImportEngine.kt` (`if (importedCount > 0)` at `:465-502`), call `ProFeatureManager.notifyWorkoutPersisted(context)` after `dedicatedDb.close()` so incremental `.attbackup` merges containing pre-cutoff `TRACKED` or legacy `NULL`/blank `source` rows persist Pioneer immediately without an app restart, while non-`TRACKED`-only backups stay excluded.
5. **Step 5 — Author Unit & `G52-04` Emulator `androidTest` Suites (`TST-SET-085.6`, `.7`, `.9`)**:
   - Update `WorkoutSummariesDatabaseManagerPioneerTest.kt`: replace `source = "IMPORT"` in `workoutRepository_firstPreCutoffWorkoutPersistsPermanentPioneerAndYear_TST_SET_085_7` with native `createNewTrackedWorkout` + `markWorkoutFinishedBlocking`; add `@Tst("TST-SET-085", "TST-SET-085.9")` tests: `importedSourcesExcludedFromCutoffAndEarliestYear_TST_SET_085_9`, `legacyNullAndBlankSourceRowsRemainEligible_TST_SET_085_9`, `postCutoffHistoricalImport_doesNotUnlockPioneerOrNotify_TST_SET_085_9`, `preCutoffImportKeepsTemporaryPioneerUntilNativeTrackedWorkout_TST_SET_085_9`, `attbackupIncrementalMerge_reconcilesTrackedOnlyPioneer_TST_SET_085_9`.
   - Extend `ProFeatureManagerTest.kt` (`@Tst("TST-SET-085", "TST-SET-085.9")`) covering post-cutoff import-only `FREE` vs. restored `TRACKED` permanent unlock and already-persisted `isPioneerEarlyAdopter == true` irrevocability.
   - Add `app/src/androidTest/java/com/atrainingtracker/trainingtracker/monetization/PioneerSourceEntitlementAndroidTest.kt` (`@Tst("TST-SET-085", "TST-SET-085.9")`, mandatory under `Rule 3.3` `G52-04` because `ImportEngine.kt` `.attbackup` restore + SQLite entitlement queries are modified) verifying real Android SQLite `COALESCE(NULLIF(TRIM(source), ''), 'TRACKED') = 'TRACKED'` and `.attbackup` merge reconciliation on `emulator-5554`.
6. **Step 6 — Living Docs, SWE.3 Sync & Stage 5 Verification**:
   - Sync `persistence_managers.md` & `workout_repository.md`, run targeted Tier-1 JVM/Robolectric tests, `G52-04` `emulator-5554` `androidTest`, and `tools/auto_gate.py --ticket ATT-11052 --tier tier-a --write-bundle`, promote `REQ-SET-085` & `TST-SET-085` to `[Verified]`, run `--sync-indexes`, and author `docs/engineering/walkthroughs/ATT-11052_walkthrough.md`.

## 3. Invariants, Failure/Rollback Safety & Verification Commands
- **Invariants**: `0` `DB_VERSION` bumps (`WorkoutSummaries.db` v39); `0` UI/`strings*.xml` edits; `PIONEER_CUTOFF_TIMESTAMP = "2027-01-31 23:59:59"` unchanged; already-persisted `isPioneerEarlyAdopter == true` irrevocable; legacy pre-v24 `NULL`/blank `source` rows eligible; `BRONZE..DIAMOND > PIONEER > FREE`, `OPEN_SOURCE`, and `FORCE_FREE`/`FORCE_PIONEER` unchanged; `0` semicolon-packed lines; `app/detekt-baseline.xml` untouched.
- **Failure & Rollback**: Read-only SQLite queries catch non-cancellation `Exception` and return fail-closed `false`/`null` (`try-with-resources` `Cursor` cleanup); `ProFeatureManager.notifyWorkoutPersisted` wraps async dispatch in `runCatching` and guards `SDK_INT == 0` plain-JVM contexts; zero schema/row mutations guarantee clean single-commit `git revert` rollback.
- **Verification Commands** (NEVER `--rerun-tasks`):
  - `python3 tools/parallel_sprint_lock.py --verify-warm --ref feature/ATT-11052 -- ./gradlew :app:testPlayDebugUnitTest --rerun --tests "*WorkoutSummariesDatabaseManagerPioneerTest*" --tests "*ProFeatureManagerTest*" --tests "*ImportEngine*" --tests "*LegacyImportEngine*" --tests "*SupporterScreenLayoutUiTest*" --tests "*SupporterTrialUiTest*" --tests "*ArchitectureConformanceContractTest*" --tests "*DetailedDesignParityContractTest*" --tests "*TryWithResourcesCursorAuditTest*"`
  - `python3 device_testing/agent_emulator.py exec -- ./gradlew :app:connectedPlayDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.atrainingtracker.trainingtracker.monetization.PioneerSourceEntitlementAndroidTest`
  - `python3 tools/auto_gate.py --ticket ATT-11052 --tier tier-a --write-bundle --advance-jira`
