# Test & Coverage Evidence: weekly_2026_KW49

- **Target**: `weekly_2026_KW49` (Type: `generic`)
- **Git Commit**: `dd707a1f4b818fa720a7f72129ba0ce992a3bfff`
- **Timestamp**: `2026-12-05T18:03:48.807068+00:00`
- **Overall Test Result**: **PASS** (0 failure(s), 0 error(s))

---

## 1. Unit Test Metrics
- **Total Tests Executed**: 9,762
- **Passed**: 9,762
- **Failures**: 0
- **Errors**: 0
- **Skipped**: 0
- **Execution Duration**: 5953.60s

---

## 2. Code Coverage Metrics (Kover)
- **Status**: Measured
- **Global Line Coverage**: `89.34%`
- **Global Branch Coverage**: `69.67%`

### Critical Subsystem Coverage
| Subsystem | Line Coverage | Floor | Line Verdict | Branch Coverage | Floor | Branch Verdict |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: |
| **Critical Tracking** | 92.58% | 55.0% | PASS | 73.65% | 45.0% | PASS |
| **Critical Filters** | 87.56% | 70.0% | PASS | 70.63% | 50.0% | PASS |
| **Critical Sensors & Protocols** | 88.51% | 60.0% | PASS | 68.69% | 50.0% | PASS |

---

## 3. Evaluated TST Specifications (Method-Level Correlation)
- **Correlation Mode**: `method_level` (ATT-9515 / Finding C-01; zero comment-only or class-level inflation)
- **Total Correlated TSTs**: 348
- **Method-Level `[Verified]` Re-Baseline**: 376/1469 (25.6%) method-level linked (346 passing, 22 doc-lint-only excluded, 1071 legacy comment-only pending `@Tst` migration)

| TST ID | Status | Passing Cases | Failing Cases | Skipped Cases |
| :--- | :---: | :---: | :---: | :---: |
| `TST-BUG-008` | **PASS** | 1 | 0 | 0 |
| `TST-BUG-009` | **PASS** | 1 | 0 | 0 |
| `TST-BUG-010` | **PASS** | 1 | 0 | 0 |
| `TST-BUG-011` | **PASS** | 1 | 0 | 0 |
| `TST-CON-049` | **PASS** | 10 | 0 | 0 |
| `TST-CON-053` | **PASS** | 9 | 0 | 0 |
| `TST-CON-054` | **PASS** | 14 | 0 | 0 |
| `TST-CON-055` | **PASS** | 9 | 0 | 0 |
| `TST-CON-057` | **PASS** | 8 | 0 | 0 |
| `TST-CON-060` | **PASS** | 11 | 0 | 0 |
| `TST-CON-062` | **PASS** | 6 | 0 | 0 |
| `TST-CON-064` | **PASS** | 5 | 0 | 0 |
| `TST-CON-066` | **PASS** | 5 | 0 | 0 |
| `TST-CON-067` | **PASS** | 5 | 0 | 0 |
| `TST-CON-068` | **PASS** | 5 | 0 | 0 |
| `TST-CON-069` | **PASS** | 11 | 0 | 0 |
| `TST-CON-070` | **PASS** | 11 | 0 | 0 |
| `TST-DAT-024` | **PASS** | 12 | 0 | 0 |
| `TST-DAT-032` | **PASS** | 6 | 0 | 0 |
| `TST-DAT-041` | **PASS** | 8 | 0 | 0 |
| `TST-DAT-042` | **PASS** | 2 | 0 | 0 |
| `TST-DAT-044` | **PASS** | 18 | 0 | 0 |
| `TST-DAT-051` | **PASS** | 2 | 0 | 0 |
| `TST-DAT-052` | **PASS** | 12 | 0 | 0 |
| `TST-DAT-053` | **PASS** | 15 | 0 | 0 |
| `TST-EXP-004` | **PASS** | 2 | 0 | 0 |
| `TST-EXP-045` | **PASS** | 25 | 0 | 0 |
| `TST-EXP-047` | **PASS** | 9 | 0 | 0 |
| `TST-EXP-048` | **PASS** | 2 | 0 | 0 |
| `TST-EXP-049` | **PASS** | 1 | 0 | 0 |
| `TST-EXP-051` | **PASS** | 7 | 0 | 0 |
| `TST-EXP-052` | **PASS** | 1 | 0 | 0 |
| `TST-EXP-053` | **PASS** | 10 | 0 | 0 |
| `TST-EXP-054` | **PASS** | 18 | 0 | 0 |
| `TST-EXT-001` | **PASS** | 1 | 0 | 0 |
| `TST-EXT-002` | **PASS** | 2 | 0 | 0 |
| `TST-FIL-017` | **PASS** | 2 | 0 | 0 |
| `TST-FIL-038` | **PASS** | 10 | 0 | 0 |
| `TST-FIL-040` | **PASS** | 5 | 0 | 0 |
| `TST-FIL-041` | **PASS** | 4 | 0 | 0 |
| `TST-FIL-042` | **PASS** | 7 | 0 | 0 |
| `TST-FIL-043` | **PASS** | 3 | 0 | 0 |
| `TST-FIL-044` | **PASS** | 3 | 0 | 0 |
| `TST-FIL-045` | **PASS** | 3 | 0 | 0 |
| `TST-FIL-046` | **PASS** | 1 | 0 | 0 |
| `TST-FIL-060` | **PASS** | 6 | 0 | 0 |
| `TST-FIL-067` | **PASS** | 9 | 0 | 0 |
| `TST-FIL-068` | **PASS** | 3 | 0 | 0 |
| `TST-FIL-069` | **PASS** | 5 | 0 | 0 |
| `TST-FIL-070` | **PASS** | 10 | 0 | 0 |

*(Remaining 298 TST specifications recorded in companion JSON)*

---

## 4. Non-Functional Requirements (NFR) Verification Summary
- **Group A (JVM/Robolectric Measured)**: 11/11 passed (0 failed)

| REQ ID | TST ID | Metric | Measured Value | Budget | Verdict |
| :--- | :--- | :--- | :---: | :---: | :---: |
| `REQ-NFR-001` | `TST-NFR-001` | `ekf_cycle_p95_ms` | `0.7373 ms` | `<= 2.0 ms` | **PASS** |
| `REQ-NFR-002` | `TST-NFR-002` | `stationary_drift_m_per_min` | `0.0000 m/min` | `< 0.5 m/min` | **PASS** |
| `REQ-NFR-003` | `TST-NFR-003` | `tick_p99_ms` | `19.6964 ms` | `< 50.0 ms` | **PASS** |
| `REQ-NFR-005` | `TST-NFR-005` | `retained_heap_delta_mb` | `0.0000 MB` | `< 40.0 MB (total <= 150 MB)` | **PASS** |
| `REQ-NFR-007` | `TST-NFR-007` | `dispatch_p99_ms` | `0.0028 ms` | `< 25.0 ms` | **PASS** |
| `REQ-NFR-008` | `TST-NFR-008` | `watchdog_failover_ms` | `3500.0000 ms` | `<= 3500 ms` | **PASS** |
| `REQ-NFR-009` | `TST-NFR-009` | `wakelock_release_latency_ms` | `93.3236 ms` | `0 leaks (immediate release)` | **PASS** |
| `REQ-NFR-010` | `TST-NFR-010` | `db_write_p99_ms` | `0.3077 ms` | `< 30.0 ms` | **PASS** |
| `REQ-NFR-011` | `TST-NFR-011` | `storage_growth_kb_per_h` | `260.0000 KB/h` | `<= 360.0 KB/h` | **PASS** |
| `REQ-NFR-013` | `TST-NFR-013` | `polyline_update_p95_ms` | `0.0044 ms` | `< 30.0 ms` | **PASS** |
| `REQ-NFR-014` | `TST-NFR-014` | `emissions_in_5s` | `5.0000 emissions` | `<= 5 emissions / 5s (<= 1.0 Hz)` | **PASS** |

### Group B — On-Device Manual Protocols (`[MANUAL PROTOCOL — NOT EXECUTED IN JVM]`)
| REQ ID | TST ID | Budget | Method | Device / Build | Measured | Verdict |
| :--- | :--- | :---: | :--- | :--- | :---: | :---: |
| `REQ-NFR-004` | `TST-NFR-004` | `< 5.0% single-core` | On-Device Manual | `<TBD>` | `<NOT MEASURED>` | **PENDING MANUAL** |
| `REQ-NFR-006` | `TST-NFR-006` | `<= 5.0%/h bg / <= 12.0%/h fg` | On-Device Manual | `<TBD>` | `<NOT MEASURED>` | **PENDING MANUAL** |
| `REQ-NFR-012` | `TST-NFR-012` | `< 16.6 ms p95 (60 FPS)` | On-Device Manual | `<TBD>` | `<NOT MEASURED>` | **PENDING MANUAL** |
| `REQ-NFR-015` | `TST-NFR-015` | `TTID <= 1200 ms / TTFD <= 1500 ms` | On-Device Manual | `<TBD>` | `<NOT MEASURED>` | **PENDING MANUAL** |
| `REQ-NFR-016` | `TST-NFR-016` | `p95 <= 5.0 m / RMSE <= 3.0 m` | On-Device Manual | `<TBD>` | `<NOT MEASURED>` | **PENDING MANUAL** |
| `REQ-NFR-017` | `TST-NFR-017` | `>= 99.5% prod / >= 99.0% staging` | On-Device Manual | `<TBD>` | `<NOT MEASURED>` | **PENDING MANUAL** |
| `REQ-NFR-018` | `TST-NFR-018` | `<= 0.05% ANR / < 100 ms main thread` | On-Device Manual | `<TBD>` | `<NOT MEASURED>` | **PENDING MANUAL** |

---

## 5. On-Device Instrumented Suite, Static Analysis, Governance & Remediation (ATT-10118)

### 5.1 On-Device Instrumented Suite (`REQ-TST-005`)
- **Command**: `python3 tools/agent_emulator.py exec --ensure -- ./gradlew connectedDebugAndroidTest`
- **Target Device**: `Pixel_8_Android_15(AVD) - 15` (`emulator-5554`)
- **Result**: **PASS** — `18` tests executed across `10` suites: `18` passed, `0` failures, `0` errors, `0` skipped (`196.61s` cumulative suite time; Gradle build `5m 22s`).
- **Suites Passed**: `EditDevicePolarBackupAndroidTest` (1), `ActivityLifecycleResilienceAndroidTest` (2), `AppSmokeAndroidTest` (3), `DeepSubscreensMultiLocaleComposeAndroidTest` (1), `DialogsMultiLocaleComposeAndroidTest` (1), `GoldenWorkoutE2eAndroidTest` (1), `MultiLocaleUiSweepAndroidTest` (1), `SystemInterfaceIntegrationAndroidTest` (6), `PolarRetrySyncBannerAndroidTest` (1), `SwimWorkoutAdjustCardAndroidTest` (1).

### 5.2 Static Analysis & Baselines
- **`:app:lintDebug`**: **PASS** — `0` errors (remediated from `31` initial errors), `1,216` warnings, `23` hints (`128` warnings filtered by `app/lint-baseline.xml`).
- **`:app:detekt`**: **PASS** — `0` new issues above `app/detekt-baseline.xml`.
- **`check_static_analysis_baselines.py`**: **PASS**
  - `app/detekt-baseline.xml`: `8,168` `<ID>` entries (ceiling `9,153`).
  - `app/lint-baseline.xml`: `216` `<issue>` entries (ceiling `216`), `0` `Recycle` entries (`REQ-PRO-133.4`).
  - `app/pmd-baseline.xml`: `62` `<ID>` entries (ceiling `62`).

### 5.3 Governance, Python Tooling & Safety Linters
- **`tools/verify_requirement_governance.py`**: **PASS** (exit `0`).
- **Python Tool Test Suite** (`python3 -m unittest discover -s tools -p 'test_*.py'`): **PASS** — `824` tests in `383.235s` (`OK`).
- **Safety & Hygiene Linters**: **PASS** (`lint_cursor_safety.py`, `lint_lifecycle_safety.py`, `lint_safe_enum.py`, `check_secrets_hygiene.py`).

### 5.4 Triage & Remediation Summary
- **Unit Test Leak Fixed (`ControlTrackingViewModel` + `ControlTracking*Test`)**: Initial full run had `1` failure (`ControlTrackingViewModelTest.isMorningHrvCheckVisible_whenNeitherHrvNorWellnessEnabled_emitsFalse` via `UncaughtExceptionsBeforeTest` from an earlier unmocked `Dispatchers.IO` -> `Dispatchers.Main` resume after `Dispatchers.resetMain()`). Fixed by rethrowing `CancellationException` in `ControlTrackingViewModel` via `launchResilient` / catch guards, mocking `WorkoutRepository` and `HrvReadinessRepository` in `ControlTrackingPermissionTest` and `ControlTrackingViewModelQuotaTest`, and clearing `ViewModelStore` before `Dispatchers.resetMain()` across all three `ControlTracking*Test` suites (targeted re-run PASS).
- **31 Lint Errors Remediated**:
  - Added `@SuppressLint("NewApi")` to `PolarOnlineStreamingBridge.armBackoffReconnectJobLocked()` (`scheduleBackoffReconnect()` already gates `sdkIntProvider() < TIRAMISU`).
  - Removed redundant `?: Locale.getDefault()` fallbacks triggering `NonObservableLocale` across 13 Compose UI files (20 sites) and unused `java.util.Locale` imports.
  - Replaced `LocalContext.current.getString(...)` with `LocalResources.current.getString(...)` in `SupporterScreen.kt` (4 `LocalContextGetResourceValueCall` sites).
  - Replaced `baseContext.resources.configuration` with `LocalConfiguration.current` in `HrvReadinessTrendCardUiTest.kt` (4 `LocalContextConfigurationRead` sites).
  - Replaced `currentLocationFlow.value` with collected `currentLocation` in `ATrainingTrackerMap.kt` and `playAvailableState.value` with `collectAsState()` in `GoogleMapsAvailabilityGuardComposeTest.kt` (2 `StateFlowValueCalledInComposition` sites).
- **Pre-Existing Tracked Issues (No Duplicates Filed)**: `ATT-10104`, `ATT-10107`, `ATT-10111`, `ATT-10112`, `ATT-10113`, `ATT-10114`, `ATT-10115`, `ATT-10117`.

