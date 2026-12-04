# Stage 5 Walkthrough: ATT-10007 — Polar H10 Offline Backfill Multi-Column HR/RR/HRV Population

**Ticket**: [ATT-10007](https://atrainingtracker.atlassian.net/browse/ATT-10007) | **Parent Epic**: [ATT-5910](https://atrainingtracker.atlassian.net/browse/ATT-5910) | **Target Release**: `V5.0.0` | **Sprint**: `2026-12-03_03_Nacht` (506) | **Branch**: `feature/ATT-10007` | **Requirements**: `REQ-SET-141` (`SYSREQ-DEX-007`) | **Tests**: `TST-SET-141` | **Date**: 2026-12-03

---

## 1. Implementation Summary
* **Multi-Column Gap-Only SQLite Backfill (`WorkoutSamplesHrRrBackfillHelper.kt`, `335/350` LoC; `WorkoutSamplesDatabaseManager.java`, `1,426/1,450` LoC)**:
  * Extracted single-transaction `patchMissingHrAndRrSamples()` inspecting `PRAGMA table_info` via `SqliteSchemaUtils.getTableColumnNames()`, ensuring main `HR` and (strictly when `hasRrData`) main `RR_INTERVAL`, and targeting existing per-device `"HR (<H10>)"` / `"RR_INTERVAL (<H10>)"` columns (exact `deviceName` first, distinct-`Set<String>` unique `isPolarH10Name` fallback strictly when exact match yields `0` columns; never fabricating absent per-device columns) with SQL double-quote escaping (`"` -> `""`).
  * Projects per-column missingness flags in the candidate `SELECT` to skip no-op rows and tally exact `patchedRowCount`, `hrCellsPatched`, and `rrCellsPatched`, updating strictly `NULL`/`<= 0` cells via `CASE WHEN col IS NULL OR col <= 0 THEN COALESCE(?, col) ELSE col END` within `MAX_HR_MATCH_TOLERANCE_MS = 5_000L` while preserving non-null live main `HR` (e.g., Verity Sense), empty-table swim inserts, and `PolarVeritySenseOfflineController` ABI (`patchMissingHeartRateSamples()`).
  * Added `hasMissingPerDeviceOrRrSamples()` inspecting strictly existing `RR_INTERVAL` / matching H10 per-device columns and returning `false` when none exist.
* **Stop-Time & Deferred Aftermath Parity (`PolarH10OfflineController.kt`, `1,021/1,050` LoC; `PolarOfflineGattCoordinator.kt`, `1,497/1,497` untouched)**:
  * Added `@JvmOverloads` `deviceName: String? = null` to `shouldBackfill()` (preserving 3-arg ABI, wired with `targetDevice.name` in `stopAndBackfillWorkout()`) to catch dual-HRM tail dropouts without breaking the Zero-Gap Fast Path.
  * Added `resolveDeviceNameForPolarId()` and shared `patchSamplesAndRecordSensors()` wired into both `stopAndBackfillWorkout()` and `syncPendingWorkout()`, conditionally upserting `SensorType.HR` (`hrCellsPatched > 0`) and `SensorType.RR_INTERVAL` (`rrCellsPatched > 0`) into `AccumulatedSensors` strictly before `removeExercise()`.
* **Composite & Per-Device H10 `HRV_*` Recomputation (`HrvPostWorkoutRecomputer.kt`, `610/620` LoC)**:
  * Preserved 2/3-arg `recomputeWorkout()` ABI (`Rule 75`) and whole-session `sessionSdnn` extrema while updating composite `HRV_DFA_A1`, `HRV_RMSSD`, `HRV_ARTIFACT_RATE`, and centered 120s `HRV_SDNN` (`>= 10` valid beats) plus existing single-H10 `"HRV_* (<H10>)"` columns (authoritatively excluding confirmed non-H10 GATT devices in `Devices.db`, warning & updating composite only on ambiguous 2-H10 tables) inside one SQLite transaction before `ExportManager` / `CSVFileWriter`.
* **Architecture & Living Docs**: Updated `docs/architecture.md` (`v1.0.84`), `docs/architecture/detailed_design/persistence_managers.md` (`v1.0.8`), `docs/system/sysreq_data_exchange.md` (`v1.2.10`), promoted `REQ-SET-141` & `TST-SET-141` to `[Verified]` (`v1.0.87`), and synced master indexes (`0` DB schema migrations, `0` UI/string edits).

---

## 2. Verification Evidence (`Tier-1 Targeted + Auto Gate`)
* **Targeted Incremental Unit & Contract Suites (`310/310 PASS`, `0` fail, `0` skip across `28` suites, `0` new compiler warnings)**:

| Test Suite | Result | Verified Scope |
| :--- | :---: | :--- |
| `WorkoutSamplesHrBackfillTest` | **5/5 PASS** | `TST-SET-141.1`: Dual-HRM non-null main `HR` preservation, `RR_INTERVAL` + per-device H10 backfill, exact cell counts, `COALESCE(?, col)`, `!hasRrData` omission, SQL quote escaping, unique vs ambiguous 2-H10 fallback, empty-table swim insert, idempotency |
| `PolarH10OfflineControllerTest` | **29/29 PASS** | `TST-SET-141.2`: Dual-HRM tail-dropout `shouldBackfill()` (3-arg & 4-arg), stop-time & deferred `syncPendingWorkout()` `deviceName` parity, conditional `AccumulatedSensors` (`HR`, `RR_INTERVAL`), commit-gated `removeExercise()` |
| `HrvPostWorkoutRecomputerTest` | **16/16 PASS** | `TST-SET-141.3`: Composite `HRV_SDNN` + single-H10 `"HRV_* (<H10>)"` recomputation, `Garmin HRM-Pro` preservation, multi-H10 disambiguation, authoritative `Devices.db` non-H10 exclusion, end-to-end `CSVFileWriter` continuity across dropout |
| `PolarVeritySenseOfflineControllerTest`, `WorkoutPostProcessingCoordinatorTest`, `WorkoutSamplesDatabaseManager*Test`, 16 sibling `polar.*` suites | **231/231 PASS** | Regression parity across Verity Sense HR-only ABI, post-workout coordinator order before `ExportManager`, SQLite escaping & Polar GATT/PMD coexistence |
| `ArchitectureConformanceContractTest`, `InterfaceSignatureDriftContractTest`, `DetailedDesignParityContractTest`, `TryWithResourcesCursorAuditTest`, `SystemDataExchangeRequirementsContractTest` | **29/29 PASS** | `TST-SET-141.4`: LoC ceilings (`<= 1,500`), ABI stability, SWE.3/SYS.2 parity, zero cursor leaks (`Localization Parity: N/A - 0 string edits`) |

* **Non-UI Backend Verification**: Zero Compose/XML/UI/string changes (`0` edits to `res/values*/strings*.xml`); verified via Robolectric real SQLite + `CSVFileWriter` integration tests.
* **Machine Evidence Bundle & Automated Gate**: `docs/engineering/test_evidence/tickets/ATT-10007/` generated by `python3 tools/auto_gate.py --ticket ATT-10007 --tier tier-a --base-ref sprint/2026-12-03_03_Nacht --write-bundle --advance-jira` (JUnit summary + diff-scoped Detekt + safety linters + SHA-256 `manifest.json`) and `python3 tools/verify_requirement_governance.py` (`exit 0`).

---

## 3. Acceptance Criteria Sign-Off (`ATT-10007`)
* **AC 1 (Dual-HRM Dropout Without Overwriting Main `HR`)**: **PASS** — Non-null Verity Sense main `HR` preserved while `NULL` main `RR_INTERVAL`, `"HR (<H10>)"`, and `"RR_INTERVAL (<H10>)"` populate within `<= 5_000 ms` idempotently (`TST-SET-141.1`, `TST-SET-141.2`).
* **AC 2 (Single-H10 & Deferred `syncPendingWorkout` Parity)**: **PASS** — Both stop-time and deferred sync resolve H10 `deviceName`, fill missing main + existing per-device columns idempotently, and record `HR` + `RR_INTERVAL` in `AccumulatedSensors` (`TST-SET-141.1`, `TST-SET-141.2`).
* **AC 3 (Main & Per-Device `HRV_*` Recomputation Before Export)**: **PASS** — Composite `HRV_*` (incl. `HRV_SDNN`) and single-H10 `"HRV_* (<H10>)"` recompute continuously across dropout rows in `WorkoutSamples.db` and `CSVFileWriter` export without touching non-H10 or ambiguous multi-H10 columns (`TST-SET-141.3`).
