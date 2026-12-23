# Stage 2 Requirement & Test Specification: ATT-10858 — Polar Verity Sense Fresh-Connection Feature Readiness, Dynamic Swim PFTP Fallback & Initial BLE HR Startup Grace

**Ticket**: [ATT-10858](https://atrainingtracker.atlassian.net/browse/ATT-10858) | **Parent Epic**: [ATT-5910](https://atrainingtracker.atlassian.net/browse/ATT-5910) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Reserved IDs**: `REQ-SET-154` (`.1`–`.4`), `TST-SET-154` (`.1`–`.4`) | **Localization Parity**: `N/A - 0 string changes`  
**Author**: AI Agent 1 (Lane 2 Author) | **Date**: 2026-12-22

---

## 1. Formal Requirement Specification (`REQ-SET-154`)
- **Title**: Polar Verity Sense Fresh-Connection Offline Feature Readiness, Dynamic Swim PFTP Fallback & Initial BLE HR Startup Grace (`ATT-10858`) `[Planned]`
- **System Requirement(s)**: `SYSREQ-DEX-007`, `SYSREQ-TRK-002`
- **Priority**: High | **Type**: Functional | **Verification Method**: Unit, Integration
- **Living Shards**: `docs/requirements/req_settings_profiles.md` (`v1.0.150`), `docs/tests/tst_settings_profiles.md` (`v1.0.153`)

### Normative Clauses (`REQ-PRO-161` `Q1`–`Q5` Compliant)
1. **Verity Sense / OH1 Offline Feature Readiness (`REQ-SET-154.1`)**: On fresh BLE connections across stop-time cleanup, `stopAndFetchOfflineHr`, `removeOfflineRecord`, and Aftermath retry sync, `PolarVeritySenseOfflineController` SHALL await exclusively `FEATURE_POLAR_OFFLINE_RECORDING` via `PolarOfflineGattCoordinator.awaitFeaturesReady()` so readiness completes as soon as PMD and PFTP report ready without waiting for the unreachable `bleSdkFeatureReady(FEATURE_POLAR_TRAINING_DATA)` callback while preserving `FEATURE_POLAR_TRAINING_DATA` in `PolarOfflineGattCoordinator.ALL_POLAR_FEATURES`.
2. **Dynamic Pool-Swim PFTP Fallback Readiness (`REQ-SET-154.2`)**: When raw offline HR listing yields no matching entry, `PolarVeritySenseOfflineController` SHALL dynamically verify alias-aware PFTP training-session readiness (`FEATURE_POLAR_FILE_TRANSFER` or `FEATURE_POLAR_TRAINING_DATA` via `PolarOfflineGattCoordinator.isAnyFeatureReadyAcrossAliases()`) before invoking `getTrainingSessionReferences()`, `getTrainingSession()`, and `deleteTrainingSession()` so White Swimming Mode lap, distance, and HR import continues without blocking on unsupported callbacks.
3. **Callback-Driven Synchronous Readiness Re-Check (`REQ-SET-154.3`)**: Whenever any `bleSdkFeatureReady` callback matching the target Polar device or its registered aliases arrives during `PolarOfflineGattCoordinator.awaitFeaturesReady()`, the coordinator SHALL re-evaluate `isFeatureReadyAcrossAliases()` for all remaining unready required features across both managed (`isManagedApi`) and unmanaged (`apiOverride`) sessions so synchronous SDK feature readiness immediately satisfies pending waits.
4. **Initial BLE Startup Grace in Missing-HR Detection (`REQ-SET-154.4`)**: `WorkoutSamplesDatabaseManager.hasMissingHeartRateSamples()` (delegated to `WorkoutSamplesHrRrBackfillHelper`) SHALL return `false` when at least one positive `SensorType.HR` sample exists, zero missing (`NULL` or `<= 0`) `SensorType.HR` rows occur after the first positive HR row, and leading missing startup rows stay within `<= 5` rows and `<= 5` seconds elapsed (`MAX_INITIAL_HR_STARTUP_GRACE_SECONDS = 5L`), while returning `true` for missing/empty tables, zero positive HR rows, any mid-workout or trailing HR dropout, or any leading startup gap exceeding `5` rows or `5` seconds.

### Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Net-new `REQ-SET-154` (`.1`–`.4`), refining `[Verified]` `REQ-SET-109`, `REQ-SET-110`, and `REQ-SET-129`.
2. **Historical Origin & Commit Trace**: `5795a8d2` (`ATT-7924`), `8f4df4f8` (`ATT-8000`), `34b78941` (`ATT-8690`), `b17c6563` (`ATT-9611`), `ATT-9612`.
3. **Root Reason for Existing Formulation**: `ATT-8000` added `FEATURE_POLAR_TRAINING_DATA` to `REQUIRED_OFFLINE_FEATURES` assuming Verity Sense emitted its callback like watches; `ATT-7918`/`ATT-7924` checked strict `validHrCount < totalCount` before physical traces showed normal `1–5 s` BLE HR startup null rows.
4. **Preservation of Core Invariants**: Preserves `FEATURE_POLAR_TRAINING_DATA` in `ALL_POLAR_FEATURES` (`REQ-SET-110.1`), pool-swim session import (`REQ-SET-110`/`REQ-SET-111`), `shouldBackfill()` single-DB contract (`REQ-SET-109.3`), zero `WorkoutRr.db` writes by Verity, `MAX_HR_MATCH_TOLERANCE_MS = 5_000L` (`REQ-SET-130.2`), 1-arg `hasMissingHeartRateSamples(String)` signature, and `0` UI/string/DB schema changes.

---

## 2. 9-Language Localization Parity Audit
`N/A - 0 string changes` (pure Polar BLE feature-readiness and SQLite HR gap-detection fix; zero edits to `res/values*/strings*.xml` across all 9 locales; `TranslationParityTest` unchanged).

---

## 3. Acceptance Criteria (Given-When-Then) & Test Traceability Matrix (`TST-SET-154`)
| Test ID | Target Suite (`app/src/test/...`) | Given-When-Then Verification Scope (`@Tst("TST-SET-154.*")`) | Maps To |
| :--- | :--- | :--- | :--- |
| `TST-SET-154.1` | `PolarVeritySenseOfflineControllerTest.kt` | **AC-1 Fresh BLE Connection & Aftermath Retry Without `FEATURE_POLAR_TRAINING_DATA` Callback**: Given a fresh BLE connection (managed shared API & `apiOverride`, no open bridge PFTP) emitting only `bleSdkFeatureReady(FEATURE_POLAR_OFFLINE_RECORDING)` and never `FEATURE_POLAR_TRAINING_DATA`, When `stopAndBackfillWorkout()`, `syncPendingWorkoutResult()`, `stopAndFetchOfflineHr()`, and `removeOfflineRecord()` run, Then readiness succeeds promptly without `TRANSFER_TIMEOUT`, pending sync clears, flash entry removes post-commit, and `ALL_POLAR_FEATURES` still includes `FEATURE_POLAR_TRAINING_DATA`. | `REQ-SET-154.1` |
| `TST-SET-154.2` | `PolarVeritySenseOfflineControllerTest.kt` | **AC-3 Dynamic Pool-Swim PFTP Fallback**: Given a White Swimming Mode pool-swim workout on a fresh BLE connection where `listOfflineRecordings()` is empty, `bleSdkFeatureReady` emits only `FEATURE_POLAR_OFFLINE_RECORDING`, and synchronous `isFeatureReady` reports `FEATURE_POLAR_FILE_TRANSFER` or `FEATURE_POLAR_TRAINING_DATA` ready, When stop/retry runs, Then `getTrainingSessionReferences()`/`getTrainingSession()`/`deleteTrainingSession()` import swim HR/laps/distance cleanly; when neither PFTP training feature is ready, lookup skips cleanly without crash. | `REQ-SET-154.2` |
| `TST-SET-154.3` | `PolarOfflineGattCoordinatorCoexistenceTest.kt` | **AC-1 Defensive Coordinator Re-Check**: Given `awaitFeaturesReady()` awaiting `{FEATURE_POLAR_OFFLINE_RECORDING, FEATURE_POLAR_TRAINING_DATA}` on both managed (`isManagedApi`) and unmanaged (`apiOverride`) APIs where `isFeatureReady(alias, FEATURE_POLAR_TRAINING_DATA)` flips `false -> true` upon `bleSdkFeatureReady(id, FEATURE_POLAR_OFFLINE_RECORDING)`, When the single callback fires, Then `awaitFeaturesReady()` resolves `true` immediately without timeout while genuinely unready features still time out. | `REQ-SET-154.3` |
| `TST-SET-154.4` | `WorkoutSamplesHrBackfillTest.kt`, `PolarH10OfflineControllerTest.kt`, Build Contract Suites | **AC-2 Startup Grace vs. Genuine Dropouts & Contracts**: Given real Robolectric SQLite `WorkoutSamples.db`, When `hasMissingHeartRateSamples()` runs, Then `1` leading null row (`2026-12-22_175232` repro) and `5` leading null/zero rows spanning `<= 5 s` with continuous HR thereafter return `false`; `6` leading rows, `1` leading row spanning `> 5 s` (sparse table), `0` valid HR rows (empty/all-null/missing-column), and ANY single `NULL`/`0` HR row after the first positive HR return `true`; LoC/ABI/SWE.3/cursor-audit/Detekt/governance contracts pass `100%`. | `REQ-SET-154.4` |
