# Test & Coverage Evidence: sprint_2026-12-04_03_Nacht

- **Target**: `sprint_2026-12-04_03_Nacht` (Type: `sprint`)
- **Git Commit**: `cd22bd0fb7088a8271275dc20a31f98978033ea6`
- **Timestamp**: `2026-12-05T04:27:19.570462+00:00`
- **Overall Test Result**: **PASS** (0 failure(s), 0 error(s))

---

## 1. Unit Test Metrics
- **Total Tests Executed**: 2,347
- **Passed**: 2,347
- **Failures**: 0
- **Errors**: 0
- **Skipped**: 0
- **Execution Duration**: 1792.46s

---

## 2. Code Coverage Metrics (Kover)
- **Status**: Not Measured (Kover skipped for regular Schicht (executed in weekly Code Review / ASPICE Audit and releases))

---

## 3. Evaluated TST Specifications (Method-Level Correlation)
- **Correlation Mode**: `method_level` (ATT-9515 / Finding C-01; zero comment-only or class-level inflation)
- **Total Correlated TSTs**: 96
- **Method-Level `[Verified]` Re-Baseline**: 371/1466 (25.3%) method-level linked (96 passing, 22 doc-lint-only excluded, 1073 legacy comment-only pending `@Tst` migration)

| TST ID | Status | Passing Cases | Failing Cases | Skipped Cases |
| :--- | :---: | :---: | :---: | :---: |
| `TST-BUG-008` | **PASS** | 1 | 0 | 0 |
| `TST-BUG-009` | **PASS** | 1 | 0 | 0 |
| `TST-BUG-010` | **PASS** | 1 | 0 | 0 |
| `TST-BUG-011` | **PASS** | 1 | 0 | 0 |
| `TST-CON-049` | **PASS** | 4 | 0 | 0 |
| `TST-CON-053` | **PASS** | 8 | 0 | 0 |
| `TST-CON-054` | **PASS** | 14 | 0 | 0 |
| `TST-CON-055` | **PASS** | 7 | 0 | 0 |
| `TST-CON-057` | **PASS** | 5 | 0 | 0 |
| `TST-CON-060` | **PASS** | 8 | 0 | 0 |
| `TST-CON-062` | **PASS** | 6 | 0 | 0 |
| `TST-CON-064` | **PASS** | 1 | 0 | 0 |
| `TST-CON-066` | **PASS** | 5 | 0 | 0 |
| `TST-CON-067` | **PASS** | 5 | 0 | 0 |
| `TST-CON-068` | **PASS** | 4 | 0 | 0 |
| `TST-CON-069` | **PASS** | 11 | 0 | 0 |
| `TST-DAT-024` | **PASS** | 12 | 0 | 0 |
| `TST-DAT-041` | **PASS** | 2 | 0 | 0 |
| `TST-DAT-052` | **PASS** | 1 | 0 | 0 |
| `TST-EXP-004` | **PASS** | 2 | 0 | 0 |
| `TST-EXP-045` | **PASS** | 21 | 0 | 0 |
| `TST-EXP-047` | **PASS** | 5 | 0 | 0 |
| `TST-EXP-048` | **PASS** | 2 | 0 | 0 |
| `TST-EXP-049` | **PASS** | 1 | 0 | 0 |
| `TST-EXP-051` | **PASS** | 7 | 0 | 0 |
| `TST-EXP-053` | **PASS** | 10 | 0 | 0 |
| `TST-EXP-054` | **PASS** | 10 | 0 | 0 |
| `TST-FIL-038` | **PASS** | 3 | 0 | 0 |
| `TST-FIL-040` | **PASS** | 5 | 0 | 0 |
| `TST-FIL-041` | **PASS** | 4 | 0 | 0 |
| `TST-FIL-042` | **PASS** | 7 | 0 | 0 |
| `TST-FIL-043` | **PASS** | 3 | 0 | 0 |
| `TST-FIL-044` | **PASS** | 3 | 0 | 0 |
| `TST-FIL-045` | **PASS** | 3 | 0 | 0 |
| `TST-FIL-060` | **PASS** | 6 | 0 | 0 |
| `TST-FIL-067` | **PASS** | 7 | 0 | 0 |
| `TST-FIL-068` | **PASS** | 2 | 0 | 0 |
| `TST-FIL-069` | **PASS** | 5 | 0 | 0 |
| `TST-FIL-070` | **PASS** | 10 | 0 | 0 |
| `TST-FIL-071` | **PASS** | 8 | 0 | 0 |
| `TST-FIL-072` | **PASS** | 2 | 0 | 0 |
| `TST-FIL-073` | **PASS** | 2 | 0 | 0 |
| `TST-FIL-074` | **PASS** | 11 | 0 | 0 |
| `TST-FIL-075` | **PASS** | 17 | 0 | 0 |
| `TST-GEO-003` | **PASS** | 2 | 0 | 0 |
| `TST-HRV-048` | **PASS** | 3 | 0 | 0 |
| `TST-HRV-049` | **PASS** | 1 | 0 | 0 |
| `TST-HRV-050` | **PASS** | 14 | 0 | 0 |
| `TST-HRV-051` | **PASS** | 11 | 0 | 0 |
| `TST-HRV-053` | **PASS** | 8 | 0 | 0 |

*(Remaining 46 TST specifications recorded in companion JSON)*

---

## 4. Non-Functional Requirements (NFR) Verification Summary
- **Group A (JVM/Robolectric Measured)**: 11/11 passed (0 failed)

| REQ ID | TST ID | Metric | Measured Value | Budget | Verdict |
| :--- | :--- | :--- | :---: | :---: | :---: |
| `REQ-NFR-001` | `TST-NFR-001` | `ekf_cycle_p95_ms` | `0.7410 ms` | `<= 2.0 ms` | **PASS** |
| `REQ-NFR-002` | `TST-NFR-002` | `stationary_drift_m_per_min` | `0.0000 m/min` | `< 0.5 m/min` | **PASS** |
| `REQ-NFR-003` | `TST-NFR-003` | `tick_p99_ms` | `20.3008 ms` | `< 50.0 ms` | **PASS** |
| `REQ-NFR-005` | `TST-NFR-005` | `retained_heap_delta_mb` | `0.0000 MB` | `< 40.0 MB (total <= 150 MB)` | **PASS** |
| `REQ-NFR-007` | `TST-NFR-007` | `dispatch_p99_ms` | `0.0005 ms` | `< 25.0 ms` | **PASS** |
| `REQ-NFR-008` | `TST-NFR-008` | `watchdog_failover_ms` | `3500.0000 ms` | `<= 3500 ms` | **PASS** |
| `REQ-NFR-009` | `TST-NFR-009` | `wakelock_release_latency_ms` | `164.0326 ms` | `0 leaks (immediate release)` | **PASS** |
| `REQ-NFR-010` | `TST-NFR-010` | `db_write_p99_ms` | `0.4074 ms` | `< 30.0 ms` | **PASS** |
| `REQ-NFR-011` | `TST-NFR-011` | `storage_growth_kb_per_h` | `260.0000 KB/h` | `<= 360.0 KB/h` | **PASS** |
| `REQ-NFR-013` | `TST-NFR-013` | `polyline_update_p95_ms` | `0.0064 ms` | `< 30.0 ms` | **PASS** |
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
