# Test & Coverage Evidence: sprint_2026-12-01_03_Nacht

- **Target**: `sprint_2026-12-01_03_Nacht` (Type: `sprint`)
- **Git Commit**: `7aae921bb432815c553c3c8018c7ddb7723595c1`
- **Timestamp**: `2026-12-02T04:26:33.254087+00:00`
- **Overall Test Result**: **PASS** (0 failure(s), 0 error(s))

---

## 1. Unit Test Metrics
- **Total Tests Executed**: 2,691
- **Passed**: 2,691
- **Failures**: 0
- **Errors**: 0
- **Skipped**: 0
- **Execution Duration**: 1583.55s

---

## 2. Code Coverage Metrics (Kover)
- **Status**: Not Measured (Kover skipped for regular Schicht (executed in weekly Code Review / ASPICE Audit and releases))

---

## 3. Evaluated TST Specifications (Method-Level Correlation)
- **Correlation Mode**: `method_level` (ATT-9515 / Finding C-01; zero comment-only or class-level inflation)
- **Total Correlated TSTs**: 128
- **Method-Level `[Verified]` Re-Baseline**: 331/1436 (23.1%) method-level linked (128 passing, 22 doc-lint-only excluded, 1083 legacy comment-only pending `@Tst` migration)

| TST ID | Status | Passing Cases | Failing Cases | Skipped Cases |
| :--- | :---: | :---: | :---: | :---: |
| `TST-CON-049` | **PASS** | 6 | 0 | 0 |
| `TST-DAT-041` | **PASS** | 5 | 0 | 0 |
| `TST-DAT-042` | **PASS** | 2 | 0 | 0 |
| `TST-DAT-044` | **PASS** | 8 | 0 | 0 |
| `TST-DAT-052` | **PASS** | 1 | 0 | 0 |
| `TST-DAT-053` | **PASS** | 6 | 0 | 0 |
| `TST-EXP-054` | **PASS** | 3 | 0 | 0 |
| `TST-FIL-017` | **PASS** | 2 | 0 | 0 |
| `TST-FIL-046` | **PASS** | 1 | 0 | 0 |
| `TST-GEO-003` | **PASS** | 1 | 0 | 0 |
| `TST-HRV-046` | **PASS** | 2 | 0 | 0 |
| `TST-HRV-047` | **PASS** | 4 | 0 | 0 |
| `TST-HRV-049` | **PASS** | 1 | 0 | 0 |
| `TST-HRV-051` | **PASS** | 1 | 0 | 0 |
| `TST-HRV-054` | **PASS** | 1 | 0 | 0 |
| `TST-INT-002` | **PASS** | 1 | 0 | 0 |
| `TST-LOC-003` | **PASS** | 1 | 0 | 0 |
| `TST-LOC-004` | **PASS** | 1 | 0 | 0 |
| `TST-LOG-001` | **PASS** | 1 | 0 | 0 |
| `TST-LOG-002` | **PASS** | 1 | 0 | 0 |
| `TST-MAP-058` | **PASS** | 8 | 0 | 0 |
| `TST-MAP-059` | **PASS** | 5 | 0 | 0 |
| `TST-MAP-060` | **PASS** | 3 | 0 | 0 |
| `TST-MAP-062` | **PASS** | 4 | 0 | 0 |
| `TST-MAP-064` | **PASS** | 3 | 0 | 0 |
| `TST-MAP-065` | **PASS** | 4 | 0 | 0 |
| `TST-MAP-066` | **PASS** | 1 | 0 | 0 |
| `TST-MAP-075` | **PASS** | 1 | 0 | 0 |
| `TST-NFR-001` | **PASS** | 1 | 0 | 0 |
| `TST-NFR-002` | **PASS** | 1 | 0 | 0 |
| `TST-NFR-003` | **PASS** | 1 | 0 | 0 |
| `TST-NFR-005` | **PASS** | 1 | 0 | 0 |
| `TST-NFR-007` | **PASS** | 1 | 0 | 0 |
| `TST-NFR-008` | **PASS** | 1 | 0 | 0 |
| `TST-NFR-009` | **PASS** | 1 | 0 | 0 |
| `TST-NFR-010` | **PASS** | 1 | 0 | 0 |
| `TST-NFR-011` | **PASS** | 1 | 0 | 0 |
| `TST-NFR-013` | **PASS** | 1 | 0 | 0 |
| `TST-NFR-014` | **PASS** | 1 | 0 | 0 |
| `TST-PER-009` | **PASS** | 2 | 0 | 0 |
| `TST-PER-010` | **PASS** | 1 | 0 | 0 |
| `TST-PER-012` | **PASS** | 1 | 0 | 0 |
| `TST-PER-017` | **PASS** | 2 | 0 | 0 |
| `TST-PER-029` | **PASS** | 4 | 0 | 0 |
| `TST-PER-031` | **PASS** | 1 | 0 | 0 |
| `TST-PER-032` | **PASS** | 3 | 0 | 0 |
| `TST-PER-035` | **PASS** | 2 | 0 | 0 |
| `TST-PER-036` | **PASS** | 3 | 0 | 0 |
| `TST-PER-040` | **PASS** | 1 | 0 | 0 |
| `TST-PER-044` | **PASS** | 8 | 0 | 0 |

*(Remaining 78 TST specifications recorded in companion JSON)*

---

## 4. Non-Functional Requirements (NFR) Verification Summary
- **Group A (JVM/Robolectric Measured)**: 11/11 passed (0 failed)

| REQ ID | TST ID | Metric | Measured Value | Budget | Verdict |
| :--- | :--- | :--- | :---: | :---: | :---: |
| `REQ-NFR-001` | `TST-NFR-001` | `ekf_cycle_p95_ms` | `0.7195 ms` | `<= 2.0 ms` | **PASS** |
| `REQ-NFR-002` | `TST-NFR-002` | `stationary_drift_m_per_min` | `0.0000 m/min` | `< 0.5 m/min` | **PASS** |
| `REQ-NFR-003` | `TST-NFR-003` | `tick_p99_ms` | `16.9490 ms` | `< 50.0 ms` | **PASS** |
| `REQ-NFR-005` | `TST-NFR-005` | `retained_heap_delta_mb` | `0.0000 MB` | `< 40.0 MB (total <= 150 MB)` | **PASS** |
| `REQ-NFR-007` | `TST-NFR-007` | `dispatch_p99_ms` | `0.0005 ms` | `< 25.0 ms` | **PASS** |
| `REQ-NFR-008` | `TST-NFR-008` | `watchdog_failover_ms` | `3500.0000 ms` | `<= 3500 ms` | **PASS** |
| `REQ-NFR-009` | `TST-NFR-009` | `wakelock_release_latency_ms` | `76.8090 ms` | `0 leaks (immediate release)` | **PASS** |
| `REQ-NFR-010` | `TST-NFR-010` | `db_write_p99_ms` | `0.3784 ms` | `< 30.0 ms` | **PASS** |
| `REQ-NFR-011` | `TST-NFR-011` | `storage_growth_kb_per_h` | `260.0000 KB/h` | `<= 360.0 KB/h` | **PASS** |
| `REQ-NFR-013` | `TST-NFR-013` | `polyline_update_p95_ms` | `0.0060 ms` | `< 30.0 ms` | **PASS** |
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
