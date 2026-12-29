# Test & Coverage Evidence: weekly_2026_KW51

- **Target**: `weekly_2026_KW51` (Type: `generic`)
- **Git Commit**: `b6bfbe6ad9e05465d16888517d2799efecc7626c`
- **Integrated Commit**: `922d6e2c7f41e58856c3911a17dabee76bf47f42` (`sprint/2026-12-20_01_Früh`)
- **Branch / Reachability**: `feature/ATT-10755` | Reachable on: `feature/ATT-10755` | Clean Tree: `True`
- **Timestamp**: `2026-12-20T10:47:39.761399+00:00`
- **Overall Test Result**: **PASS (reconciled)** (0 failure(s), 0 error(s); first-run had 1 failure(s) before targeted re-run)
- **Drift Since Baseline**: `440` `app/src/main` file(s), `284` `app/src/test` file(s) changed (`weekly_2026_KW50` (`2cf76316`) -> `922d6e2c`)

---

## 1. Unit Test Metrics
- **Total Tests Executed**: 12,146
- **Passed**: 12,146
- **Failures**: 0
- **Errors**: 0
- **Skipped**: 0
- **Execution Duration**: 10044.19s
- **First-Run Failures (Pre-Rerun)**: 1
- **Targeted Re-Run Suites**: `ElevationSmoothingMathTest`
- **Re-Run Provenance Note**: Initial KW51 full Kover run (b6bfbe6a) ran 11,085 Android unit tests with 11,084 passed and 1 failure: ElevationSmoothingMathTest.testHighDensityBenchmark_10000Points (56 ms vs < 50 ms budget under Kover bytecode instrumentation + --max-workers=2; tracked in ATT-10777 / ATT-10493). Isolated targeted rerun of ElevationSmoothingMathTest passed immediately.
- **Python Tooling Tests Included**: 1,061/1,061 passed (0 fail, 0 err, 0 skipped)

---

## 2. Code Coverage Metrics (Kover)
- **Status**: Measured
- **Global Line Coverage**: `90.92%`
- **Global Branch Coverage**: `71.6%`

### Critical Subsystem Coverage
| Subsystem | Line Coverage | Floor | Line Verdict | Branch Coverage | Floor | Branch Verdict |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: |
| **Critical Tracking** | 92.69% | 55.0% | PASS | 74.5% | 45.0% | PASS |
| **Critical Filters** | 93.94% | 70.0% | PASS | 80.43% | 50.0% | PASS |
| **Critical Sensors & Protocols** | 90.47% | 60.0% | PASS | 70.91% | 50.0% | PASS |

---

## 3. Evaluated TST Specifications (Method-Level Correlation)
- **Correlation Mode**: `method_level` (ATT-9515 / Finding C-01; zero comment-only or class-level inflation)
- **Total Correlated TSTs**: 545
- **Method-Level `[Verified]` Re-Baseline**: 545/1597 (34.1%) method-level linked (544 passing, 21 doc-lint-only excluded, 1024 legacy comment-only pending `@Tst` migration)

| TST ID | Status | Passing Cases | Failing Cases | Skipped Cases |
| :--- | :---: | :---: | :---: | :---: |
| `TST-BLD-003` | **PASS** | 5 | 0 | 0 |
| `TST-BUG-008` | **PASS** | 1 | 0 | 0 |
| `TST-BUG-009` | **PASS** | 1 | 0 | 0 |
| `TST-BUG-010` | **PASS** | 1 | 0 | 0 |
| `TST-BUG-011` | **PASS** | 1 | 0 | 0 |
| `TST-CLM-012` | **PASS** | 16 | 0 | 0 |
| `TST-CON-028` | **PASS** | 3 | 0 | 0 |
| `TST-CON-030` | **PASS** | 30 | 0 | 0 |
| `TST-CON-035` | **PASS** | 3 | 0 | 0 |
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
| `TST-DAT-024` | **PASS** | 12 | 0 | 0 |
| `TST-DAT-032` | **PASS** | 11 | 0 | 0 |
| `TST-DAT-041` | **PASS** | 8 | 0 | 0 |
| `TST-DAT-042` | **PASS** | 2 | 0 | 0 |
| `TST-DAT-044` | **PASS** | 18 | 0 | 0 |
| `TST-DAT-051` | **PASS** | 2 | 0 | 0 |
| `TST-DAT-052` | **PASS** | 12 | 0 | 0 |
| `TST-DAT-053` | **PASS** | 35 | 0 | 0 |
| `TST-DAT-054` | **PASS** | 10 | 0 | 0 |
| `TST-EXP-004` | **PASS** | 2 | 0 | 0 |
| `TST-EXP-045` | **PASS** | 23 | 0 | 0 |
| `TST-EXP-047` | **PASS** | 8 | 0 | 0 |
| `TST-EXP-048` | **PASS** | 2 | 0 | 0 |
| `TST-EXP-049` | **PASS** | 1 | 0 | 0 |
| `TST-EXP-051` | **PASS** | 7 | 0 | 0 |

*(Remaining 495 TST specifications recorded in companion JSON)*

---

## 4. Non-Functional Requirements (NFR) Verification Summary
- **Group A (JVM/Robolectric Measured)**: 11/11 passed (0 failed; 2 non-discriminating/tautological flagged)

| REQ ID | TST ID | Metric | Measured Value | Budget | Verdict |
| :--- | :--- | :--- | :---: | :---: | :---: |
| `REQ-NFR-001` | `TST-NFR-001` | `ekf_cycle_p95_ms` | `0.6923 ms` | `<= 2.0 ms` | **PASS** |
| `REQ-NFR-002` | `TST-NFR-002` | `stationary_drift_m_per_min` | `0.0000 m/min` | `< 0.5 m/min` | **PASS** *(NOT DISCRIMINATING)* |
| `REQ-NFR-003` | `TST-NFR-003` | `tick_p99_ms` | `13.6933 ms` | `< 50.0 ms` | **PASS** |
| `REQ-NFR-005` | `TST-NFR-005` | `thread_allocated_mb` | `2.6365 MB` | `< 40.0 MB delta (effective total <= 178.3 MB; harness baseline 138.3 MB + 40.0 MB)` | **PASS** |
| `REQ-NFR-007` | `TST-NFR-007` | `dispatch_p99_ms` | `0.0006 ms` | `< 25.0 ms` | **PASS** |
| `REQ-NFR-008` | `TST-NFR-008` | `virtual_clock_watchdog_failover_ms` | `3500.0000 ms` | `<= 3500 ms (design-constant + virtual-clock looper; not wall-clock)` | **PASS** *(NOT DISCRIMINATING)* |
| `REQ-NFR-009` | `TST-NFR-009` | `wakelock_release_latency_ms` | `100.4439 ms` | `0 leaks (immediate release)` | **PASS** |
| `REQ-NFR-010` | `TST-NFR-010` | `db_write_p99_ms` | `0.3566 ms` | `< 30.0 ms` | **PASS** |
| `REQ-NFR-011` | `TST-NFR-011` | `storage_growth_kb_per_h` | `260.0000 KB/h` | `<= 360.0 KB/h` | **PASS** |
| `REQ-NFR-013` | `TST-NFR-013` | `polyline_update_p95_ms` | `0.0049 ms` | `< 30.0 ms` | **PASS** |
| `REQ-NFR-014` | `TST-NFR-014` | `emissions_in_5s` | `5.0000 emissions` | `<= 5 emissions / 5s (<= 1.0 Hz)` | **PASS** |

### Group B — On-Device Manual Protocols (`[MANUAL PROTOCOL — NOT EXECUTED IN JVM]`)
| REQ ID | TST ID | Budget | Method | Device / Build | Measured | Verdict |
| :--- | :--- | :---: | :--- | :--- | :---: | :---: |
| `REQ-NFR-004` | `TST-NFR-004` | `< 5.0% single-core` | On-Device Manual | `<TBD>` | `<NOT MEASURED>` | **PENDING MANUAL** |
| `REQ-NFR-006` | `TST-NFR-006` | `<= 5.0%/h bg / <= 12.0%/h fg` | On-Device Manual | `<TBD>` | `<NOT MEASURED>` | **PENDING MANUAL** |
| `REQ-NFR-012` | `TST-NFR-012` | `< 16.6 ms p95 (60 FPS)` | On-Device Manual | `Pixel 10 (66020DLCR002FL) / Android 17 CP3A.261005.005 / .debug 5.0.0-dev-1a3f1851` | `6,086 frames; jank 4.04% (246); p50=7ms, p90=15ms, p95=22ms, p99=61ms; GPU p99=2ms (un-minified debug Compose; re-run on V5.0.0 R8 Beta)` | **BASELINE (PENDING V5.0.0 BETA)** |
| `REQ-NFR-015` | `TST-NFR-015` | `TTID <= 1200 ms / TTFD <= 1500 ms` | On-Device Manual | `Pixel 10 (66020DLCR002FL) / Android 17 CP3A.261005.005 / .debug 1a3f1851 & Rel 4.9.41` | `.debug 5.0.0-dev: median 1,704 ms, p95 1,749 ms (5 runs); Rel 4.9.41 (R8): median 397 ms, p95 453 ms (5 runs); re-run on V5.0.0 R8 Beta` | **BASELINE (PENDING V5.0.0 BETA)** |
| `REQ-NFR-016` | `TST-NFR-016` | `p95 <= 5.0 m / RMSE <= 3.0 m` | On-Device Manual | `<TBD>` | `<NOT MEASURED>` | **PENDING MANUAL** |
| `REQ-NFR-017` | `TST-NFR-017` | `>= 99.5% prod / >= 99.0% staging` | On-Device Manual | `Firebase Crashlytics 30d (2026-11-11..12-10) / Legacy Prod 4.9.41 (vc 272)` | `94.56% crash-free sessions (88.82% users; 39 crashes / 19 users on legacy 4.9.x; all app-code causes fixed in V5.0.0; small-cohort sensitivity; ATT-10434 sha256:8e4a320a...)` | **BASELINE (PENDING V5.0.0 BETA)** |
| `REQ-NFR-018` | `TST-NFR-018` | `<= 0.05% ANR / < 100 ms main thread` | On-Device Manual | `Firebase Crashlytics 30d (2026-11-11..12-10) / Legacy Prod 4.9.41 (vc 272)` | `1 ANR / 1 user on legacy 4.9.41 (com.google.android.gms.policy_maps_core_dynamite, Nov 28; ATT-10434 sha256:8e4a320a...)` | **BASELINE (PENDING V5.0.0 BETA)** |

---

## 5. Instrumented Tests & Static Analysis Verification (KW51)
- **Instrumented Suite (`./gradlew connectedDebugAndroidTest` on `emulator-5554` / `Pixel_8_Android_15(AVD) - 15`)**: **PASS** — `18/18` passed (`0` failures, `0` errors, `0` skipped; `app/build/outputs/androidTest-results/connected/debug/flavors/play/TEST-Pixel_8_Android_15(AVD) - 15.xml`).
- **Android Lint (`./gradlew :app:lintDebug`)**: **PASS** — `0` errors, `1280` warnings, `23` hints (`127` warnings filtered by `app/lint-baseline.xml`).
- **Detekt (`./gradlew :app:detekt`)**: **PASS** (`0` unbaselined violations).
- **Static Analysis Baselines (`check_static_analysis_baselines.py --require-pmd --base-ref sprint/2026-12-20_01_Früh`)**: **PASS** — `detekt-baseline.xml = 8168`, `lint-baseline.xml = 128` (`0` Recycle entries), `pmd-baseline.xml = 60`.
- **Filed Kover Flake Bug**: `ATT-10777` (linked to `ATT-10493`) for `ElevationSmoothingMathTest.testHighDensityBenchmark_10000Points` (`56 ms` vs `< 50 ms` under Kover bytecode instrumentation; passed immediately on isolated rerun).
