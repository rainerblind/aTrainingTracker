# Stage 5 Verification Walkthrough: `ATT-11052`

**Ticket**: `ATT-11052` (`2 SP`, `Verbesserung`, `tier-a`) | **Epic**: `ATT-5910` | **Target Release**: `V5.1`
**Requirements**: `REQ-SET-085` (`.2`, `.3`, `.5`, `.10`, `.14`) | **Tests**: `TST-SET-085` (`.6`, `.7`, `.9`), `TST-LOC-001` | **Branch**: `feature/ATT-11052` | **Date**: 2026-12-31

---

## 1. Implementation Summary
1. **SQLite `TRACKED`-Only Entitlement Queries (`WorkoutSummariesDatabaseManager.java`, `2,166 / 2,175` LoC post-`ATT-10145`, `+3` net LoC, `0` schema bumps)**:
   - Added `TRACKED_SOURCE_FILTER` (`COALESCE(NULLIF(TRIM(source), ''), 'TRACKED') = 'TRACKED'`) to both `hasWorkoutBefore(String cutoffTimestamp)` (`REQ-SET-085.2`) and `getEarliestWorkoutYear()` (`REQ-SET-085.5`).
   - Excludes externally imported `FIT`, `TCX`, `GPX`, Strava, and other non-`TRACKED` workouts while preserving native `'TRACKED'` rows, legacy pre-v24 `NULL`/blank `source` rows, and `.attbackup` native sessions.
2. **External Import Decoupling (`WorkoutLiveIngestionService.kt`, `782 / 1,000` LoC; `ProFeatureManager.kt`, `428 / 1,500` LoC)**:
   - Routed `insertImportedWorkout(...)` directly to `summariesDao.insertWorkoutSummary(summaryValues)` (zero `ProFeatureManager.notifyWorkoutPersisted` call on imports, `REQ-SET-085.14`).
   - Guarded `insertWorkoutSummary(values)` to invoke `ProFeatureManager.notifyWorkoutPersisted(application)` strictly when `source` is null/blank or `'TRACKED'`, preserving immediate triggers on `createNewTrackedWorkout` and `markWorkoutFinishedBlocking` (`REQ-SET-085.10`). Updated `ProFeatureManager.notifyWorkoutPersisted` KDoc only (irrevocability short-circuit intact).
3. **Incremental `.attbackup` Restore Reconciliation (`ImportEngine.kt`, `910 / 1,500` LoC)**:
   - Invoked `ProFeatureManager.notifyWorkoutPersisted(context)` inside `if (importedCount > 0)` strictly post-`dedicatedDb.close()` so incremental `.attbackup` merges containing pre-cutoff `TRACKED` / legacy `NULL` rows reconcile Pioneer in-session while import-only `.attbackup` archives stay excluded (`REQ-SET-085.10`).
4. **SWE.3 Living Design & Living Docs**: Updated `docs/architecture/detailed_design/persistence_managers.md` (`v1.0.39`), `docs/architecture/detailed_design/workout_repository.md` (`v1.0.33`), `docs/requirements/req_settings_profiles_part2.md` (`v1.0.3`, `REQ-SET-085 [Verified]`), and `docs/tests/tst_settings_profiles.md` (`v1.0.173`, `TST-SET-085 [Verified]`).

---

## 2. Acceptance Criteria Verification Matrix
| Criterion | Verdict | Automated Evidence |
| :--- | :---: | :--- |
| **AC-1**: Post-cutoff historical `.FIT`/`.TCX`/`.GPX`/Strava import does not unlock Pioneer or trigger `notifyWorkoutPersisted`; `effectiveTier == FREE` | **MET** | `WorkoutSummariesDatabaseManagerPioneerTest#importedSourcesExcludedFromCutoffAndEarliestYear_TST_SET_085_9`, `#postCutoffHistoricalImport_doesNotUnlockPioneerOrNotify_TST_SET_085_9`; `ProFeatureManagerTest#testPostCutoffImportOnlyDb_staysFreeWhileRestoredTrackedUnlocksAndPersistedFlagIsIrrevocable`; `PioneerSourceEntitlementAndroidTest#androidSqlite_filtersImportedSourcesAndHonorsTrackedAndLegacyNullBlank_TST_SET_085_9` |
| **AC-2**: Pre-cutoff import keeps temporary `isPioneerActive == true` & `hydratedIsPermanentPioneer == false` until native `TRACKED` workout persists `isPioneerEarlyAdopter = true` & native `pioneerSinceYear` | **MET** | `WorkoutSummariesDatabaseManagerPioneerTest#preCutoffImportKeepsTemporaryPioneerUntilNativeTrackedWorkout_TST_SET_085_9`, `#workoutRepository_firstPreCutoffWorkoutPersistsPermanentPioneerAndYear_TST_SET_085_7` |
| **AC-3**: Legacy pre-v24 `NULL`/blank `SOURCE` & `.attbackup` restore/merge compatibility post-cutoff (while FIT-only `.attbackup` stays `FREE`) | **MET** | `WorkoutSummariesDatabaseManagerPioneerTest#legacyNullAndBlankSourceRowsRemainEligible_TST_SET_085_9`, `#attbackupIncrementalMerge_reconcilesTrackedOnlyPioneer_TST_SET_085_9`; `PioneerSourceEntitlementAndroidTest#androidAttbackupIncrementalImport_distinguishesFitOnlyFromTrackedAndLegacyRows_TST_SET_085_9` |
| **AC-4**: Already-persisted `isPioneerEarlyAdopter == true` irrevocability invariant (`REQ-SET-085.3`) | **MET** | `ProFeatureManagerTest#testAfterCutoffPersistedPioneer_remainsPermanentPioneerForever`, `#testPostCutoffImportOnlyDb_staysFreeWhileRestoredTrackedUnlocksAndPersistedFlagIsIrrevocable` |

---

## 3. Executed Test Scope & Evidence Bundle
- **Tier 1 Targeted Unit, Robolectric SQLite & Contract Suites (`--verify-warm`, `112/112 PASS`, `0` failures/errors/skipped)**:
  - `WorkoutSummariesDatabaseManagerPioneerTest` (`9/9`), `ProFeatureManagerTest` (`20/20`), `BackupMigrationCycleTest` (`8/8`), `BackupImportSecurityTest` (`15/15`), `BackupStagingReuseTest` (`4/4`), `SupporterScreenLayoutUiTest` (`23/23`), `SupporterTrialUiTest` (`6/6`), `ArchitectureConformanceContractTest` (`19/19`), `DetailedDesignParityContractTest` (`3/3`), `TryWithResourcesCursorAuditTest` (`5/5`).
- **On-Device Instrumented Verification (`Rule 3.3` `G52-04`, `emulator-5554` `Pixel_8_Android_15`, `2/2 PASS`)**:
  - `PioneerSourceEntitlementAndroidTest` (`2/2 PASS`, `0` failures/errors/skipped); `adb -s emulator-5554 logcat -b crash -d`: `CRASH_LOGCAT_COUNT=0`.
- **Static Analysis & Governance**: `:app:detekt` PASS (`0` violations); `check_static_analysis_baselines.py --base-ref sprint/2026-12-31_01_Früh` PASS; `verify_requirement_governance.py --sync-indexes` PASS (`100%` parity); `N/A - 0 UI string changes`.
- **SHA-256 Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-11052/`](../test_evidence/tickets/ATT-11052/) (generated via `tools/auto_gate.py --ticket ATT-11052 --tier tier-a --write-bundle`).
