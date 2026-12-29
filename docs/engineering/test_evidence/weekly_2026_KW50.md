# Test & Coverage Evidence: weekly_2026_KW50

- **Target**: `weekly_2026_KW50` (Type: `generic`)
- **Git Commit**: `2cf76316593e3f9df86e0b593ea2548421ac79f9`
- **Branch / Reachability**: `feature/ATT-10438` | Reachable on: `feature/ATT-10438` | Clean Tree: `True`
- **Timestamp**: `2026-12-13T04:19:32.128984+00:00`
- **Overall Test Result**: **PASS** (0 failure(s), 0 error(s); first-run had 9 failure(s) before targeted re-run)

---

## 1. Unit Test Metrics
- **Total Tests Executed**: 11,373
- **Passed**: 11,373
- **Failures**: 0
- **Errors**: 0
- **Skipped**: 0
- **Execution Duration**: 7816.81s
- **First-Run Failures (Pre-Rerun)**: 9
- **Targeted Re-Run Suites**: `AdvancedTuningAccordionTest`, `MeasuredNfrBenchmarkTest`, `WorkoutPostProcessingCoordinatorTest`, `RrArtifactFilterPerformanceEquivalenceTest`, `ExtendedRtsOdometrySmootherTest`, `test_verify_requirement_governance`
- **Re-Run Provenance Note**: Initial KW50 full Kover run (0bbbeacaf7) hit 5 Android failures (1 fixed in ATT-10438/ea47813e: AdvancedTuningAccordionTest section count 17->18 + WorkoutDetailTabConfig.kt KDoc sync for ATT-8194; 4 Kover/multi-worker flakes tracked in ATT-10493) + 4 Python test_verify_requirement_governance failures caused by stale pre-fix weekly_2026_KW50.json baseline. All targeted reruns and full Python suite passed after remediation.
- **Python Tooling Tests Included**: 976/976 passed (0 fail, 0 err, 0 skipped)

---

## 2. Code Coverage Metrics (Kover)
- **Status**: Measured
- **Global Line Coverage**: `89.92%`
- **Global Branch Coverage**: `70.16%`

### Critical Subsystem Coverage
| Subsystem | Line Coverage | Floor | Line Verdict | Branch Coverage | Floor | Branch Verdict |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: |
| **Critical Tracking** | 92.4% | 55.0% | PASS | 73.84% | 45.0% | PASS |
| **Critical Filters** | 93.47% | 70.0% | PASS | 79.2% | 50.0% | PASS |
| **Critical Sensors & Protocols** | 89.21% | 60.0% | PASS | 69.15% | 50.0% | PASS |

---

## 3. Evaluated TST Specifications (Method-Level Correlation)
- **Correlation Mode**: `method_level` (ATT-9515 / Finding C-01; zero comment-only or class-level inflation)
- **Total Correlated TSTs**: 468
- **Method-Level `[Verified]` Re-Baseline**: 468/1543 (30.3%) method-level linked (467 passing, 22 doc-lint-only excluded, 1046 legacy comment-only pending `@Tst` migration)

| TST ID | Status | Passing Cases | Failing Cases | Skipped Cases |
| :--- | :---: | :---: | :---: | :---: |
| `TST-BLD-003` | **PASS** | 5 | 0 | 0 |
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
| `TST-CON-071` | **PASS** | 12 | 0 | 0 |
| `TST-CON-072` | **PASS** | 4 | 0 | 0 |
| `TST-CON-073` | **PASS** | 9 | 0 | 0 |
| `TST-CON-074` | **PASS** | 6 | 0 | 0 |
| `TST-CON-075` | **PASS** | 4 | 0 | 0 |
| `TST-CON-076` | **PASS** | 4 | 0 | 0 |
| `TST-DAT-024` | **PASS** | 12 | 0 | 0 |
| `TST-DAT-032` | **PASS** | 11 | 0 | 0 |
| `TST-DAT-041` | **PASS** | 8 | 0 | 0 |
| `TST-DAT-042` | **PASS** | 2 | 0 | 0 |
| `TST-DAT-044` | **PASS** | 18 | 0 | 0 |
| `TST-DAT-051` | **PASS** | 2 | 0 | 0 |
| `TST-DAT-052` | **PASS** | 12 | 0 | 0 |
| `TST-DAT-053` | **PASS** | 15 | 0 | 0 |
| `TST-EXP-004` | **PASS** | 2 | 0 | 0 |
| `TST-EXP-045` | **PASS** | 23 | 0 | 0 |
| `TST-EXP-047` | **PASS** | 8 | 0 | 0 |
| `TST-EXP-048` | **PASS** | 2 | 0 | 0 |
| `TST-EXP-049` | **PASS** | 1 | 0 | 0 |
| `TST-EXP-051` | **PASS** | 7 | 0 | 0 |
| `TST-EXP-052` | **PASS** | 1 | 0 | 0 |
| `TST-EXP-053` | **PASS** | 10 | 0 | 0 |
| `TST-EXP-054` | **PASS** | 18 | 0 | 0 |
| `TST-EXP-055` | **PASS** | 19 | 0 | 0 |
| `TST-EXT-001` | **PASS** | 1 | 0 | 0 |
| `TST-EXT-002` | **PASS** | 2 | 0 | 0 |
| `TST-FIL-017` | **PASS** | 2 | 0 | 0 |
| `TST-FIL-038` | **PASS** | 10 | 0 | 0 |
| `TST-FIL-040` | **PASS** | 2 | 0 | 0 |
| `TST-FIL-041` | **PASS** | 1 | 0 | 0 |
| `TST-FIL-042` | **PASS** | 5 | 0 | 0 |
| `TST-FIL-043` | **PASS** | 3 | 0 | 0 |

*(Remaining 418 TST specifications recorded in companion JSON)*

---

## 4. Non-Functional Requirements (NFR) Verification Summary
- **Group A (JVM/Robolectric Measured)**: 11/11 passed (0 failed)

| REQ ID | TST ID | Metric | Measured Value | Budget | Verdict |
| :--- | :--- | :--- | :---: | :---: | :---: |
| `REQ-NFR-001` | `TST-NFR-001` | `ekf_cycle_p95_ms` | `0.5700 ms` | `<= 2.0 ms` | **PASS** |
| `REQ-NFR-002` | `TST-NFR-002` | `stationary_drift_m_per_min` | `0.0000 m/min` | `< 0.5 m/min` | **PASS** |
| `REQ-NFR-003` | `TST-NFR-003` | `tick_p99_ms` | `12.9031 ms` | `< 50.0 ms` | **PASS** |
| `REQ-NFR-005` | `TST-NFR-005` | `retained_heap_delta_mb` | `0.0000 MB` | `< 40.0 MB delta (total <= 150.0 MB)` | **PASS** |
| `REQ-NFR-007` | `TST-NFR-007` | `dispatch_p99_ms` | `0.0005 ms` | `< 25.0 ms` | **PASS** |
| `REQ-NFR-008` | `TST-NFR-008` | `virtual_clock_watchdog_failover_ms` | `3500.0000 ms` | `<= 3500 ms (design-constant + virtual-clock looper; not wall-clock)` | **PASS** |
| `REQ-NFR-009` | `TST-NFR-009` | `wakelock_release_latency_ms` | `56.3595 ms` | `0 leaks (immediate release)` | **PASS** |
| `REQ-NFR-010` | `TST-NFR-010` | `db_write_p99_ms` | `0.2817 ms` | `< 30.0 ms` | **PASS** |
| `REQ-NFR-011` | `TST-NFR-011` | `storage_growth_kb_per_h` | `260.0000 KB/h` | `<= 360.0 KB/h` | **PASS** |
| `REQ-NFR-013` | `TST-NFR-013` | `polyline_update_p95_ms` | `0.0039 ms` | `< 30.0 ms` | **PASS** |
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
