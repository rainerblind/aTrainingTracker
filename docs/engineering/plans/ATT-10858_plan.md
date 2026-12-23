# Stage 3 Implementation Plan: ATT-10858 — Fix Polar Verity Sense Offline Sync 20 s TRANSFER_TIMEOUT & Warm-Up Null-HR False-Positive Backfill

**Ticket**: [ATT-10858](https://atrainingtracker.atlassian.net/browse/ATT-10858) | **Parent Epic**: [ATT-5910](https://atrainingtracker.atlassian.net/browse/ATT-5910) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Requirements**: `REQ-SET-154` (`.1`–`.4`, refining `REQ-SET-109`, `REQ-SET-110`, `REQ-SET-129`) | **Tests**: `TST-SET-154` (`.1`–`.4`) | **Code Lock**: Active (`0` edits in `app/src/`)  
**Author**: AI Agent 1 (Lane 2 Author) | **Date**: 2026-12-22

---

## 1. SWE.2 / SWE.3 Architectural Design
* **1A. Verity Sense / OH1 Offline Feature Set & Dynamic Pool-Swim PFTP Guard (`PolarVeritySenseOfflineController.kt`, `REQ-SET-154.1`–`.2`)**:
  * Narrow `REQUIRED_OFFLINE_FEATURES` (`:102-105`) from `{FEATURE_POLAR_OFFLINE_RECORDING, FEATURE_POLAR_TRAINING_DATA}` to `setOf(PolarBleApi.PolarBleSdkFeature.FEATURE_POLAR_OFFLINE_RECORDING)` so all three `awaitFeaturesReady()` sites (`stopAndFetchOfflineHr` `:560`, `removeOfflineRecord` `:617`, `connectAndMatchSession` `:941`) resolve on PMD+PFTP readiness (`~2–3 s`) without waiting `20 s` for Verity Sense / OH1's unreachable `bleSdkFeatureReady(FEATURE_POLAR_TRAINING_DATA)` callback.
  * Keep `FEATURE_POLAR_TRAINING_DATA` in `PolarOfflineGattCoordinator.ALL_POLAR_FEATURES` (`:88`, `REQ-SET-110.1`) so `PolarBleApi` initializes `trainingSessionApiImpl`.
  * Define `SWIM_TRAINING_PFTP_FEATURES = setOf(FEATURE_POLAR_FILE_TRANSFER, FEATURE_POLAR_TRAINING_DATA)`. In `connectAndMatchSession()` (`:976`), after `selectMatchingHrEntry(...) == null`, guard `getTrainingSessionReferences()` dynamically via `PolarOfflineGattCoordinator.isAnyFeatureReadyAcrossAliases(api, polarId, SWIM_TRAINING_PFTP_FEATURES)` (returning `emptyList()` with `Log.d` if neither is ready, and executing the existing swim lookup/commit/delete path identically when ready). Zero net LoC growth (`<= 1,495 / 1,500`).
* **1B. Defensive Callback-Driven Synchronous Readiness Re-Check (`PolarOfflineGattCoordinator.kt`, `REQ-SET-154.2`–`.3`)**:
  * Add `internal fun isAnyFeatureReadyAcrossAliases(api, polarId, features): Boolean = features.any { isFeatureReadyAcrossAliases(api, polarId, it) }` reusing existing alias-closure helper.
  * Extract shared `private fun recordFeatureReadyAndCheck(api, polarId, requiredFeatures, readyFeatures, feature, deferred)` invoked by BOTH managed (`isManagedApi`, `:1292-1297`) and unmanaged (`apiOverride`, `:1336-1341`) `bleSdkFeatureReady` callbacks in `awaitFeaturesViaCallback()`: adds incoming `feature`, re-checks `isFeatureReadyAcrossAliases(api, polarId, req)` for every remaining `req !in readyFeatures`, and calls `deferred.complete(true)` once `readyFeatures.containsAll(requiredFeatures)`. Keeps `PolarOfflineGattCoordinator.kt <= 1,480 / 1,485` LoC.
* **1C. Initial BLE Startup Grace in Missing-HR Detection (`WorkoutSamplesDatabaseManager.java` & `WorkoutSamplesHrRrBackfillHelper.kt`, `REQ-SET-154.4`)**:
  * Add `public static final long MAX_INITIAL_HR_STARTUP_GRACE_SECONDS = 5L;` to `WorkoutSamplesDatabaseManager` and preserve the exact 1-arg public JVM signature `public boolean hasMissingHeartRateSamples(@Nullable String baseFileName)`, delegating post-`existsTable` to `WorkoutSamplesHrRrBackfillHelper.hasMissingHeartRateSamples(getDatabase(), getTableName(baseFileName), MAX_INITIAL_HR_STARTUP_GRACE_SECONDS)` (shrinking `WorkoutSamplesDatabaseManager.java` from `1,497` to `<= 1,490 / 1,500` LoC).
  * In `WorkoutSamplesHrRrBackfillHelper.kt` (`<= 400 / 1,500` LoC, strict `.use {}` cursor closure for `TryWithResourcesCursorAuditTest`, Detekt `maxIssues: 0`):
    1. Return `true` if `SensorType.HR.name` column is absent (`SqliteSchemaUtils.getTableColumnNames`).
    2. Single-pass summary query (`SELECT COUNT(*), COUNT(CASE WHEN HR IS NOT NULL AND HR > 0 THEN 1 END), MIN(_id), MIN(CASE WHEN HR IS NOT NULL AND HR > 0 THEN _id END) FROM table`): return `true` if `totalCount == 0 || validHrCount == 0`; return `false` immediately if `validHrCount == totalCount`.
    3. Parameterized leading/post-first-valid query (`?` bound args for `firstValidId` & `firstRowId`, checking `TIME` column presence before `strftime('%s', TIME)` with `HrvPostWorkoutRecomputer.parseTimestampMs()` fallback): return `true` if `missingAfterFirstValid > 0` (any mid-workout or trailing dropout, even `1` row), `maxStartupGraceSeconds <= 0L`, `leadingMissingCount > maxStartupGraceSeconds` (`> 5` rows), or `firstRowMs > 0L && firstValidMs >= firstRowMs && (firstValidMs - firstRowMs) > maxStartupGraceSeconds * 1000L` (`> 5 s` sparse leading span); else return `false`. Fail-safe `catch (SQLiteException)` logs warning and returns `true`.
  * Keep `hasMissingPerDeviceOrRrSamples()`, `PolarOnlineStreamingBridge.kt`, and `PolarH10OfflineController.kt` untouched. **UI Consistency**: `N/A — 0 UI/string changes`.

---

## 2. Target LoC Budgets & File Plan (`REQ-PRO-129.2`)
*Exact `wc -l` verified on `feature/ATT-10858` (`0` edits in `app/src/` prior to Gate 3 PASS).*

| File | Current LoC | Target LoC Ceiling | Responsibility |
| :--- | ---: | :--- | :--- |
| `banalservice/.../polar/PolarVeritySenseOfflineController.kt` | `1,495` | `<= 1,495 / 1,500` | `REQUIRED_OFFLINE_FEATURES` (`FEATURE_POLAR_OFFLINE_RECORDING` only) & dynamic `SWIM_TRAINING_PFTP_FEATURES` guard before `getTrainingSessionReferences()` |
| `banalservice/.../polar/PolarOfflineGattCoordinator.kt` | `1,475` | `<= 1,480 / 1,485` | `isAnyFeatureReadyAcrossAliases()` + shared `recordFeatureReadyAndCheck()` callback re-check across managed & `apiOverride` paths |
| `trainingtracker/database/WorkoutSamplesDatabaseManager.java` | `1,497` | `<= 1,490 / 1,500` | `MAX_INITIAL_HR_STARTUP_GRACE_SECONDS = 5L` + 1-arg `hasMissingHeartRateSamples()` delegation to helper |
| `trainingtracker/database/WorkoutSamplesHrRrBackfillHelper.kt` | `335` | `<= 400 / 1,500` | `hasMissingHeartRateSamples(db, table, maxStartupGraceSeconds)` leading-only `<= 5 s` / `<= 5`-row startup grace + strict post-first-valid dropout detection |
| `docs/architecture/detailed_design/my_btle_device.md` | `216` | living update | SWE.3 (`REQ-PRO-114`): Verity feature readiness, dynamic swim PFTP check, coordinator callback re-check, `REQ-SET-154`/`TST-SET-154` trace & LoC ceilings |
| `docs/architecture/detailed_design/persistence_managers.md` | `149` | living update | SWE.3 (`REQ-PRO-114`): `hasMissingHeartRateSamples()` startup grace delegation, `REQ-SET-154`/`TST-SET-154` trace & updated LoC ceilings |

---

## 3. Atomic Implementation Sequence (Stage 4 — Strictly Post-Gate-3 `PASS`)
1. **Step 0 (`Rule 4.1` Code Lock)**: Run `python3 tools/jira_util.py check-gate <Impl-Plan-Subtask-Key>` (`GATE_PASSED`) before modifying `app/src/`.
2. **Step 1 (`REQ-SET-154.2`, `.3`)**: Add `isAnyFeatureReadyAcrossAliases()` and shared `recordFeatureReadyAndCheck()` in `PolarOfflineGattCoordinator.kt` (`<= 1,480 / 1,485` LoC).
3. **Step 2 (`REQ-SET-154.1`, `.2`)**: Narrow `REQUIRED_OFFLINE_FEATURES` and wire dynamic `SWIM_TRAINING_PFTP_FEATURES` check in `PolarVeritySenseOfflineController.kt` (`<= 1,495 / 1,500` LoC).
4. **Step 3 (`REQ-SET-154.4`)**: Implement `hasMissingHeartRateSamples(db, table, maxStartupGraceSeconds)` in `WorkoutSamplesHrRrBackfillHelper.kt` (`<= 400 / 1,500` LoC) and delegate from `WorkoutSamplesDatabaseManager.java` (`<= 1,490 / 1,500` LoC).
5. **Step 4 (`TST-SET-154.1`–`.4` & SWE.3)**: Add `@Tst("TST-SET-154.*")` tests in `PolarVeritySenseOfflineControllerTest.kt`, `PolarOfflineGattCoordinatorCoexistenceTest.kt`, and `WorkoutSamplesHrBackfillTest.kt`; update `my_btle_device.md` and `persistence_managers.md`; promote `REQ-SET-154`/`TST-SET-154` to `[Verified]`; run Tier-1 tests, `:app:detekt` (`maxIssues: 0`), `verify_requirement_governance.py`, and `tools/auto_gate.py --ticket ATT-10858 --tier tier-a --write-bundle`.

---

## 4. Pre-Submission Architectural Self-Check (`ATT-10186`)
* **Invariants**: `PolarOfflineGattCoordinator.ALL_POLAR_FEATURES` retains `FEATURE_POLAR_TRAINING_DATA` (`REQ-SET-110.1`); pool-swim `getTrainingSessionReferences`/`getTrainingSession`/`deleteTrainingSession` preserved (`REQ-SET-110`/`REQ-SET-111`); zero `WorkoutRr.db` writes by Verity; post-commit-only flash deletion; `PolarOnlineStreamingBridge.kt`, `PolarH10OfflineController.kt`, and `hasMissingPerDeviceOrRrSamples()` untouched; exact 1-arg `hasMissingHeartRateSamples(String)` JVM signature preserved; `Rule 81` live production callers already wired (`TrackerService`, `WorkoutPostProcessingCoordinator`, `PolarRetrySyncCoordinator`); `0` SQLite schema, UI, or string edits.
* **Concurrency & Dispatcher Ownership**: `PolarVeritySenseOfflineController` offline/retry flows run on `Dispatchers.IO`; `awaitFeaturesViaCallback()` mutates thread-safe `ConcurrentHashMap.newKeySet()` and idempotent `CompletableDeferred.complete(true)` from Polar SDK callback threads; `isFeatureReadyAcrossAliases()` acquires only leaf L5 `aliasLock` inside `collectAliasClosure()` and releases it BEFORE invoking `api.isFeatureReady()` (zero lock nesting, zero BLE Binder IPC under locks, acyclic 5-level DAG preserved); `hasMissingHeartRateSamples()` executes read-only SQLite queries on caller's `Dispatchers.IO` thread with `.use {}` cursor closure.
* **Failure & Rollback Behavior**: `isFeatureReadyAcrossAliases()` wraps `api.isFeatureReady()` in `try/catch` returning `false`; genuinely unready features still time out cleanly at `featureTimeoutMs` (`TRANSFER_TIMEOUT`); absent PFTP training readiness skips `getTrainingSessionReferences()` cleanly without crash; `hasMissingHeartRateSamples()` catches `SQLiteException` and fails safe to `true` (never suppressing backfill on DB error); all changes isolated on `feature/ATT-10858` for clean revert.
* **Explicit Test Contract & `@Tst` Linkage (`TST-SET-154.1`–`.4`)**:
  `./gradlew :app:testDebugUnitTest --rerun --tests "com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarVeritySenseOfflineControllerTest" --tests "com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarOfflineGattCoordinatorCoexistenceTest" --tests "com.atrainingtracker.banalservice.devices.bluetooth_le.polar.WorkoutSamplesHrBackfillTest" --tests "com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarH10OfflineControllerTest" --tests "com.atrainingtracker.trainingtracker.build.ArchitectureConformanceContractTest" --tests "com.atrainingtracker.trainingtracker.build.InterfaceSignatureDriftContractTest" --tests "com.atrainingtracker.trainingtracker.build.DetailedDesignParityContractTest" --tests "com.atrainingtracker.trainingtracker.database.TryWithResourcesCursorAuditTest"`
