# Test & Coverage Evidence: weekly_2026_KW52

- **Target**: `weekly_2026_KW52` (Type: `generic`)
- **Git Commit**: `6ad2ba4c0a923d1392de1d43060c845a0b5c29a7`
- **Integrated Commit**: `0f7e60305dbcdc9e8f3ca2ee8e798a68c0c7d767` (`sprint/2026-12-28_01_Früh`)
- **Branch / Reachability**: `feature/ATT-10985` | Reachable on: `feature/ATT-10985` | Clean Tree: `True`
- **Timestamp**: `2026-12-28T06:52:21.899354+00:00`
- **Evidence As-Of**: `2026-12-28T06:52:21.899354+00:00` @ `0f7e60305dbcdc9e8f3ca2ee8e798a68c0c7d767` (snapshot as of `0f7e6030`; commits landed later are outside this run)
- **Overall Test Result**: **FAIL** (0 failure(s), 0 error(s); first-run had 1 failure(s) before targeted re-run)
- **Drift Since Baseline**: `712` `app/src/main` file(s), `558` `app/src/test` file(s) changed (`weekly_2026_KW51` (`922d6e2c`) -> `0f7e6030`)

---

## 1. Unit Test Metrics
- **Combined Total Tests Executed (Android + Python)**: 12,923 (11,684 Android + 1,239 Python)
- **Android-Only Unit Tests**: 11,684/11,684 passed (0 fail, 0 err, 0 skipped)
- **Python Tooling Tests Included**: 1,239/1,239 passed (0 fail, 0 err, 0 skipped)
- **Passed (Combined)**: 12,923
- **Failures (Combined)**: 0
- **Errors (Combined)**: 0
- **Skipped (Combined)**: 0
- **Execution Duration**: 9841.80s
- **First-Run Failures (Pre-Rerun)**: 1
- **Targeted Re-Run Suites**: `WorkoutListScrollBehaviorUiTest`
- **First-Run Failed Tests Logged to Flake Register**: `com.atrainingtracker.trainingtracker.ui.aftermath.workoutlist.WorkoutListScrollBehaviorUiTest.prependAtTop_underDateSort_keepsFirstVisibleItemIndexZeroAcrossTabs`
- **Re-Run Provenance Note**: Initial KW52 full Kover unit-test run (6a7af1f2, tree identical to develop 00ac6d28) executed 11,684 Android tests with 11,683 passed and 1 failure: WorkoutListScrollBehaviorUiTest.prependAtTop_underDateSort_keepsFirstVisibleItemIndexZeroAcrossTabs (tracked in ATT-10998). Isolated targeted rerun passed 4/4 (29s). :app:lintDebug reported 3 pre-existing NonObservableLocale errors (already tracked in ATT-10971). :app:detekt passed (0 violations). connectedDebugAndroidTest passed 17/18 with 1 deterministic failure in DeepSubscreensMultiLocaleComposeAndroidTest (tracked in ATT-10997).

---

## 2. Code Coverage Metrics (Kover)
- **Status**: Measured
- **Global Line Coverage**: `90.89%`
- **Global Branch Coverage**: `71.64%`

### Critical Subsystem Coverage
| Subsystem | Line Coverage | Floor | Line Verdict | Branch Coverage | Floor | Branch Verdict |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: |
| **Critical Tracking** | 92.7% | 55.0% | PASS | 74.47% | 45.0% | PASS |
| **Critical Filters** | 93.94% | 70.0% | PASS | 80.43% | 50.0% | PASS |
| **Critical Sensors & Protocols** | 90.42% | 60.0% | PASS | 70.94% | 50.0% | PASS |
| **Critical Physiology Engines** | N/A | 70.0% | N/A | N/A | 55.0% | N/A |
| **Critical Geospatial & Polyline Math** | N/A | 70.0% | N/A | N/A | 55.0% | N/A |
| **Critical Elevation & DEM Services** | N/A | 65.0% | N/A | N/A | 50.0% | N/A |
| **Critical Strava Segments & Live Tracking** | N/A | 65.0% | N/A | N/A | 50.0% | N/A |
| **Critical Climb Detection, Deduplication & Live Tracking** | N/A | 70.0% | N/A | N/A | 55.0% | N/A |
| **Critical Map & Telemetry UI** | N/A | 60.0% | N/A | N/A | 45.0% | N/A |

---

## Static Analysis (Android Lint)
- **lint_status**: `FAIL`
- **lint_errors**: `3`
- **lint_seconds**: `N/A`
- **Lint Report(s)**: `app/build/reports/lint-results-playDebug.xml` (warnings: `1312`)
- **Lint Error Findings**:
  - `app/src/main/java/com/atrainingtracker/trainingtracker/ui/climbs/ClimbOnMapScreen.kt:200 [NonObservableLocale/Error] Reading locale in a non-observable way in a composable function`
  - `app/src/main/java/com/atrainingtracker/trainingtracker/ui/climbs/LiveClimbSheet.kt:156 [NonObservableLocale/Error] Reading locale in a non-observable way in a composable function`
  - `app/src/main/java/com/atrainingtracker/trainingtracker/ui/climbs/LiveClimbSheet.kt:206 [NonObservableLocale/Error] Reading locale in a non-observable way in a composable function`

---

## 3. Evaluated TST Specifications (Method-Level Correlation)
- **Correlation Mode**: `method_level` (ATT-9515 / Finding C-01; zero comment-only or class-level inflation)
- **Total Correlated TSTs**: 779
- **Method-Level `[Verified]` Re-Baseline**: 785/1670 (47.0%) method-level linked (778 passing, 21 doc-lint-only excluded, 849 legacy comment-only pending `@Tst` migration)

| TST ID | Status | Passing Cases | Failing Cases | Skipped Cases |
| :--- | :---: | :---: | :---: | :---: |
| `TST-BLD-003` | **PASS** | 5 | 0 | 0 |
| `TST-BLD-004` | **PASS** | 8 | 0 | 0 |
| `TST-BUG-001` | **PASS** | 1 | 0 | 0 |
| `TST-BUG-008` | **PASS** | 1 | 0 | 0 |
| `TST-BUG-009` | **PASS** | 1 | 0 | 0 |
| `TST-BUG-010` | **PASS** | 1 | 0 | 0 |
| `TST-BUG-011` | **PASS** | 1 | 0 | 0 |
| `TST-CLM-009` | **PASS** | 1 | 0 | 0 |
| `TST-CLM-010` | **PASS** | 4 | 0 | 0 |
| `TST-CLM-011` | **PASS** | 8 | 0 | 0 |
| `TST-CLM-012` | **PASS** | 17 | 0 | 0 |
| `TST-CON-028` | **PASS** | 3 | 0 | 0 |
| `TST-CON-030` | **PASS** | 42 | 0 | 0 |
| `TST-CON-032` | **PASS** | 1 | 0 | 0 |
| `TST-CON-035` | **PASS** | 3 | 0 | 0 |
| `TST-CON-047` | **PASS** | 2 | 0 | 0 |
| `TST-CON-049` | **PASS** | 10 | 0 | 0 |
| `TST-CON-053` | **PASS** | 9 | 0 | 0 |
| `TST-CON-054` | **PASS** | 14 | 0 | 0 |
| `TST-CON-055` | **PASS** | 9 | 0 | 0 |
| `TST-CON-057` | **PASS** | 8 | 0 | 0 |
| `TST-CON-060` | **PASS** | 11 | 0 | 0 |
| `TST-CON-061` | **PASS** | 6 | 0 | 0 |
| `TST-CON-062` | **PASS** | 6 | 0 | 0 |
| `TST-CON-064` | **PASS** | 5 | 0 | 0 |
| `TST-CON-066` | **PASS** | 5 | 0 | 0 |
| `TST-CON-067` | **PASS** | 5 | 0 | 0 |
| `TST-CON-068` | **PASS** | 5 | 0 | 0 |
| `TST-CON-069` | **PASS** | 11 | 0 | 0 |
| `TST-CON-070` | **PASS** | 11 | 0 | 0 |
| `TST-CON-071` | **PASS** | 12 | 0 | 0 |
| `TST-CON-072` | **PASS** | 4 | 0 | 0 |
| `TST-CON-073` | **PASS** | 9 | 0 | 0 |
| `TST-CON-074` | **PASS** | 6 | 0 | 0 |
| `TST-CON-075` | **PASS** | 4 | 0 | 0 |
| `TST-CON-076` | **PASS** | 4 | 0 | 0 |
| `TST-CON-077` | **PASS** | 7 | 0 | 0 |
| `TST-CON-078` | **PASS** | 11 | 0 | 0 |
| `TST-CON-079` | **PASS** | 5 | 0 | 0 |
| `TST-CON-080` | **PASS** | 3 | 0 | 0 |
| `TST-CON-081` | **PASS** | 5 | 0 | 0 |
| `TST-CON-082` | **PASS** | 9 | 0 | 0 |
| `TST-CON-083` | **PASS** | 6 | 0 | 0 |
| `TST-CON-084` | **PASS** | 11 | 0 | 0 |
| `TST-CON-085` | **PASS** | 10 | 0 | 0 |
| `TST-DAT-008` | **PASS** | 7 | 0 | 0 |
| `TST-DAT-024` | **PASS** | 12 | 0 | 0 |
| `TST-DAT-032` | **PASS** | 11 | 0 | 0 |
| `TST-DAT-041` | **PASS** | 8 | 0 | 0 |
| `TST-DAT-042` | **PASS** | 2 | 0 | 0 |

*(Remaining 729 TST specifications recorded in companion JSON)*

---

## 4. Non-Functional Requirements (NFR) Verification Summary
- **Group A (JVM/Robolectric Measured)**: 11/11 passed (0 failed; 2 non-discriminating/tautological flagged)

| REQ ID | TST ID | Metric | Measured Value | Budget | Verdict |
| :--- | :--- | :--- | :---: | :---: | :---: |
| `REQ-NFR-001` | `TST-NFR-001` | `ekf_cycle_p95_ms` | `0.4996 ms` | `<= 2.0 ms` | **PASS** |
| `REQ-NFR-002` | `TST-NFR-002` | `stationary_drift_m_per_min` | `0.0000 m/min` | `< 0.5 m/min` | **PASS** *(NOT DISCRIMINATING)* |
| `REQ-NFR-003` | `TST-NFR-003` | `tick_p99_ms` | `12.9589 ms` | `< 50.0 ms` | **PASS** |
| `REQ-NFR-005` | `TST-NFR-005` | `thread_allocated_mb` | `2.6365 MB` | `< 40.0 MB delta (total <= 150.0 MB)` | **PASS** |
| `REQ-NFR-007` | `TST-NFR-007` | `dispatch_p99_ms` | `0.0005 ms` | `< 25.0 ms` | **PASS** |
| `REQ-NFR-008` | `TST-NFR-008` | `virtual_clock_watchdog_failover_ms` | `3500.0000 ms` | `<= 3500 ms (design-constant + virtual-clock looper; not wall-clock)` | **PASS** *(NOT DISCRIMINATING)* |
| `REQ-NFR-009` | `TST-NFR-009` | `wakelock_release_latency_ms` | `44.5228 ms` | `0 leaks (immediate release)` | **PASS** |
| `REQ-NFR-010` | `TST-NFR-010` | `db_write_p99_ms` | `0.2740 ms` | `< 30.0 ms` | **PASS** |
| `REQ-NFR-011` | `TST-NFR-011` | `storage_growth_kb_per_h` | `260.0000 KB/h` | `<= 360.0 KB/h` | **PASS** |
| `REQ-NFR-013` | `TST-NFR-013` | `polyline_update_p95_ms` | `0.0040 ms` | `< 30.0 ms` | **PASS** |
| `REQ-NFR-014` | `TST-NFR-014` | `emissions_in_5s` | `5.0000 emissions` | `<= 5 emissions / 5s (<= 1.0 Hz)` | **PASS** |

### Group B — On-Device Manual Protocols (`[MANUAL PROTOCOL — NOT EXECUTED IN JVM]`)
| REQ ID | TST ID | Budget | Method | Device / Build | Measured | Verdict |
| :--- | :--- | :---: | :--- | :--- | :---: | :---: |
| `REQ-NFR-004` | `TST-NFR-004` | `< 5.0% single-core` | On-Device Manual | `Pixel 10 (66020DLCR002FL) / Android 17 CP4A.261205.008.B3 / R8 Beta 5.0.0-beta.2026-12-20 (vc 275)` | `70-min screen-off run: persistent app threads 4.82% single-core (< 5.0%; Main 1.09%, DefaultDispatch 1.96%, Binder 1.14%), CPU rail 0.101 mAh (94.7% efficiency cores @ 849 MHz); total process CPU 18.82% from raw .csv.gz sidecars + export (13.99%); PO accepted deviation tracked in ATT-10829 (ATT-10434 sha256:3c40e5d7...)` | **PASS WITH PO WAIVER (ATT-10829)** |
| `REQ-NFR-006` | `TST-NFR-006` | `<= 5.0%/h bg / <= 12.0%/h fg` | On-Device Manual | `Pixel 10 (66020DLCR002FL) / Android 17 CP4A.261205.008.B3 / R8 Beta vc 275 (bg) & .debug 0b86dee1 (fg)` | `Screen-off bg (2026-12-22, R8 Beta, 70 min): 3.95%/h whole-device (0.98%/h app FGS; <= 5.0%/h PASS). Screen-on fg (2026-12-23, 2h 03m ride on .debug upper bound, adaptive dark): 6.94%/h whole-device / 6.12%/h SoC (1.40%/h app fg; <= 12.0%/h PASS; PO waiver accepting un-minified .debug upper bound; ATT-10434 sha256:c6c9dd7f...)` | **PASS (PO WAIVER ON FG .debug UPPER BOUND)** |
| `REQ-NFR-012` | `TST-NFR-012` | `< 16.6 ms p95 (60 FPS)` | On-Device Manual | `Pixel 10 (66020DLCR002FL) / Android 17 CP3A.261005.005 / R8 Beta 5.0.0-beta.2026-12-20 (vc 275)` | `Post-ATT-10681: 62s steady 1-Hz SensorGridScreen p50=12ms, p90=15ms, p95=15ms (< 16.6ms), p99=17ms, jank 3.23% (2/62); 10s tab swipe p95=16ms (< 16.6ms), jank 2.78% (12/432); GPU p95=2ms (ATT-10434 sha256:90200247...)` | **PASS** |
| `REQ-NFR-015` | `TST-NFR-015` | `TTID <= 1200 ms / TTFD <= 1500 ms` | On-Device Manual | `Pixel 10 (66020DLCR002FL) / Android 17 CP3A.261005.005 / R8 Beta 5.0.0-beta.2026-12-20 (vc 275)` | `5x cold launches (am start -W): 218, 214, 172, 278, 191 ms -> Median 214 ms, Max/p95 278 ms (> 4.3x faster than 1,200 ms TTID / 1,500 ms TTFD budget)` | **PASS** |
| `REQ-NFR-016` | `TST-NFR-016` | `p95 <= 5.0 m / RMSE <= 3.0 m` | On-Device Manual | `Pixel 10 (66020DLCR002FL) / Android 17 CP3A.261005.005 / R8 Beta 5.0.0-beta.2026-12-20 (vc 275)` | `Multi-day cross-track repeatability (÷ sqrt(2)): Zum Bäcker 3x 1.95 km road cycling ATT_FUSED p95=2.69–3.13 m, RMSE=1.35–1.42 m (GPS p95=2.39–2.84 m); Prinzessin Runde 8.7 km wooded run p95=4.28 m, RMSE=2.29 m; PO waiver accepting repeatability in lieu of RTK rover` | **PASS WITH PO WAIVER (REPEATABILITY)** |
| `REQ-NFR-017` | `TST-NFR-017` | `>= 99.5% prod / >= 99.0% staging` | On-Device Manual | `Firebase Crashlytics 7d (2026-12-15..12-21) / V5.0.0 Beta (vc 274/275)` | `5.0.0-beta.* (vc 274/275): 0 crashes (100% crash-free on beta cohort; >= 99.0% staging met; all 9 open crashes in 7d window are legacy 4.9.40–4.9.41, fixed in V5.0.0); PO waiver for pre-GA cohort volume, 30d prod tracked post-GA (ATT-10434 sha256:44542eef...)` | **PASS (BETA STAGING; PO WAIVER PRE-GA)** |
| `REQ-NFR-018` | `TST-NFR-018` | `<= 0.05% ANR / < 100 ms main thread` | On-Device Manual | `Firebase Crashlytics 7d (2026-12-15..12-21) / V5.0.0 Beta (vc 274/275)` | `5.0.0-beta.* (vc 274/275): 0 ANRs (0.00% <= 0.05% budget; 0 ANRs across all versions in 7d window); PO waiver for pre-GA cohort volume, 30d prod tracked post-GA (ATT-10434 sha256:44542eef...)` | **PASS (BETA STAGING; PO WAIVER PRE-GA)** |
