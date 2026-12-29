# Stage 5 Walkthrough — ATT-10858: Fix Polar Verity Sense Offline Sync 20 s TRANSFER_TIMEOUT & Initial BLE HR Startup Grace

**Ticket**: [ATT-10858](https://atrainingtracker.atlassian.net/browse/ATT-10858) | **Parent Epic**: [ATT-5910](https://atrainingtracker.atlassian.net/browse/ATT-5910) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Active Sprint**: `2026-12-22_03_Nacht` | **Branch**: `feature/ATT-10858` | **Gate 3**: `ATT-10865` (`Erledigt` / PASS)  
**Requirements**: `REQ-SET-154` (`.1`–`.4`, `[Verified]`) | **Tests**: `TST-SET-154` (`.1`–`.4`, `[Verified]`) | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-22

---

## 1. Summary of Implemented Changes
1. **Verity Sense / OH1 Offline Feature Readiness & Dynamic Pool-Swim PFTP Guard (`PolarVeritySenseOfflineController.kt`, `1,494 / 1,500` LoC, `REQ-SET-154.1`–`.2`)**:
   * Narrowed `REQUIRED_OFFLINE_FEATURES` to `setOf(FEATURE_POLAR_OFFLINE_RECORDING)` (which guarantees both PMD and PFTP readiness on Verity Sense / OH1 without awaiting the unsupported `bleSdkFeatureReady(FEATURE_POLAR_TRAINING_DATA)` callback) while preserving `FEATURE_POLAR_TRAINING_DATA` in `PolarOfflineGattCoordinator.ALL_POLAR_FEATURES`.
   * Added `SWIM_TRAINING_PFTP_FEATURES = setOf(FEATURE_POLAR_FILE_TRANSFER, FEATURE_POLAR_TRAINING_DATA)` and dynamically guarded `getTrainingSessionReferences()` in `connectAndMatchSession()` via `PolarOfflineGattCoordinator.isAnyFeatureReadyAcrossAliases(...)`, preserving White Swimming Mode session import when PFTP is ready and skipping cleanly otherwise.
2. **Defensive Callback-Driven Synchronous Readiness Re-Check (`PolarOfflineGattCoordinator.kt`, `1,480 / 1,485` LoC, `REQ-SET-154.2`–`.3`)**:
   * Added `internal fun isAnyFeatureReadyAcrossAliases(api, polarId, features)` reusing alias closure lookups.
   * Extracted shared `onFeatureReady(...)` inside `awaitFeaturesViaCallback()` for both managed (`isManagedApi`) and unmanaged (`apiOverride`) `bleSdkFeatureReady` callbacks to re-check `isFeatureReadyAcrossAliases()` for remaining unready required features upon any matching feature callback.
3. **Bounded Initial BLE Startup Grace in Missing-HR Detection (`WorkoutSamplesDatabaseManager.java` `1,484 / 1,500` LoC & `WorkoutSamplesHrRrBackfillHelper.kt` `399 / 1,500` LoC, `REQ-SET-154.4`)**:
   * Added `MAX_INITIAL_HR_STARTUP_GRACE_SECONDS = 5L`, preserved the exact 1-arg JVM signature `hasMissingHeartRateSamples(@Nullable String baseFileName)`, and delegated to `WorkoutSamplesHrRrBackfillHelper.hasMissingHeartRateSamples(db, table, maxStartupGraceSeconds)`.
   * Tolerates strictly leading warm-up null/zero HR rows within `<= 5` rows and `<= 5 s` elapsed when `validHrCount > 0` and zero missing HR rows occur after the first positive HR; still returns `true` for absent/empty/all-null/missing-column tables, `> 5` leading rows or `> 5 s` sparse leading span, and ANY single mid-workout or trailing HR dropout.
4. **SWE.3 Living Detailed Design & Localization Parity**:
   * Updated `docs/architecture/detailed_design/my_btle_device.md` (`v1.0.61`) and `docs/architecture/detailed_design/persistence_managers.md` (`v1.0.26`) with exact LoC ceilings and `REQ-SET-154` / `TST-SET-154` traces. `Localization Parity: N/A - 0 string changes`; zero UI/Compose/manifest/schema edits (`check-install-required` non-UI skip applies).

---

## 2. Automated Verification (`134/134` Targeted Tier-1 + Contract Suites PASS, `:app:detekt` `0` Issues)
| Suite | Scope (`--rerun` Incremental Targeted Tier-1) | Result |
| :--- | :--- | :---: |
| `PolarVeritySenseOfflineControllerTest` | Fresh BLE connection without `FEATURE_POLAR_TRAINING_DATA` callback (`stopAndBackfillWorkout`, `syncPendingWorkoutResult`, `stopAndFetchOfflineHr`, `removeOfflineRecord`) + dynamic pool-swim PFTP fallback (`TST-SET-154.1`–`.2`) | **39/39 PASS** |
| `PolarOfflineGattCoordinatorCoexistenceTest` | Managed & `apiOverride` callback-driven alias `isFeatureReady` re-check + timeout preservation (`TST-SET-154.3`) | **23/23 PASS** |
| `WorkoutSamplesHrBackfillTest` | Real Robolectric SQLite `2026-12-22_175232` row-#1 null repro, `5`-row/`5 s` boundary, `6`-row & `6 s` sparse rejection, mid-workout/trailing dropouts, empty/all-null/missing-column (`TST-SET-154.4`) | **6/6 PASS** |
| `PolarH10OfflineControllerTest` | Regression check on shared `hasMissingHeartRateSamples()` & `PolarOfflineGattCoordinator` | **39/39 PASS** |
| `ArchitectureConformanceContractTest` | LoC budgets (`1,494/1,500`, `1,480/1,485`, `1,484/1,500`, `399/1,500`), layering, zero island violations | **16/16 PASS** |
| `DetailedDesignParityContractTest` / `InterfaceSignatureDriftContractTest` | SWE.3 parity & public ABI preservation (`hasMissingHeartRateSamples(String)`) | **6/6 PASS** |
| `TryWithResourcesCursorAuditTest` | Strict `.use {}` / try-with-resources SQLite cursor closure across `WorkoutSamplesHrRrBackfillHelper.kt` | **5/5 PASS** |
| `:app:detekt` | Static analysis (`maxIssues: 0`) across all modified Kotlin sources | **PASS (0)** |

---

## 3. Living Docs, Machine Evidence Bundle & Stage 6 Handoff
* Synced living shards `docs/requirements/req_settings_profiles.md` (`v1.0.151`, `REQ-SET-154 [Verified]`), `docs/tests/tst_settings_profiles.md` (`v1.0.154`, `TST-SET-154 [Verified]`), master indexes (`docs/requirements.md`, `docs/tests.md`), and SWE.3 detailed designs with `verify_requirement_governance.py` passing `100%`.
* Machine-generated SHA-256 evidence bundle archived under `docs/engineering/test_evidence/tickets/ATT-10858/` via `python3 tools/auto_gate.py --ticket ATT-10858 --tier tier-a --base-ref sprint/2026-12-22_03_Nacht --write-bundle --advance-jira`.
* Branch `feature/ATT-10858` preserved intact (not merged onto `sprint/2026-12-22_03_Nacht`) and ticket advanced to `Final Review (Agent)` for Stage 6 Cold Review.
