# Test & Coverage Evidence: sprint_2026-12-05_03_Nacht

- **Target**: `sprint_2026-12-05_03_Nacht` (Type: `sprint`)
- **Git Commit**: `c3e50a9fecf9cbde56e21419ecde6158ab9b06f7`
- **Timestamp**: `2026-12-06T04:23:03.461267+00:00`
- **Overall Test Result**: **PASS** (0 failure(s), 0 error(s))

---

## 1. Unit Test Metrics
- **Total Tests Executed**: 2,133
- **Passed**: 2,133
- **Failures**: 0
- **Errors**: 0
- **Skipped**: 0
- **Execution Duration**: 1316.37s

---

## 2. Code Coverage Metrics (Kover)
- **Status**: Not Measured (Kover skipped for regular Schicht (executed in weekly Code Review / ASPICE Audit and releases))

---

## 3. Evaluated TST Specifications (Method-Level Correlation)
- **Correlation Mode**: `method_level` (ATT-9515 / Finding C-01; zero comment-only or class-level inflation)
- **Total Correlated TSTs**: 143
- **Method-Level `[Verified]` Re-Baseline**: 382/1474 (25.9%) method-level linked (143 passing, 22 doc-lint-only excluded, 1070 legacy comment-only pending `@Tst` migration)

| TST ID | Status | Passing Cases | Failing Cases | Skipped Cases |
| :--- | :---: | :---: | :---: | :---: |
| `TST-DAT-032` | **PASS** | 6 | 0 | 0 |
| `TST-DAT-041` | **PASS** | 3 | 0 | 0 |
| `TST-DAT-044` | **PASS** | 4 | 0 | 0 |
| `TST-DAT-051` | **PASS** | 2 | 0 | 0 |
| `TST-DAT-052` | **PASS** | 7 | 0 | 0 |
| `TST-DAT-053` | **PASS** | 10 | 0 | 0 |
| `TST-EXP-054` | **PASS** | 3 | 0 | 0 |
| `TST-FIL-045` | **PASS** | 1 | 0 | 0 |
| `TST-FIL-070` | **PASS** | 2 | 0 | 0 |
| `TST-FIL-075` | **PASS** | 7 | 0 | 0 |
| `TST-GEO-003` | **PASS** | 1 | 0 | 0 |
| `TST-HRV-040` | **PASS** | 5 | 0 | 0 |
| `TST-HRV-041` | **PASS** | 8 | 0 | 0 |
| `TST-HRV-048` | **PASS** | 5 | 0 | 0 |
| `TST-HRV-049` | **PASS** | 5 | 0 | 0 |
| `TST-HRV-054` | **PASS** | 12 | 0 | 0 |
| `TST-HRV-055` | **PASS** | 2 | 0 | 0 |
| `TST-HRV-056` | **PASS** | 14 | 0 | 0 |
| `TST-HRV-057` | **PASS** | 1 | 0 | 0 |
| `TST-INT-002` | **PASS** | 1 | 0 | 0 |
| `TST-LOC-003` | **PASS** | 1 | 0 | 0 |
| `TST-LOC-004` | **PASS** | 1 | 0 | 0 |
| `TST-MAP-074` | **PASS** | 6 | 0 | 0 |
| `TST-MAP-075` | **PASS** | 7 | 0 | 0 |
| `TST-MAP-076` | **PASS** | 18 | 0 | 0 |
| `TST-MAP-078` | **PASS** | 23 | 0 | 0 |
| `TST-MAP-080` | **PASS** | 3 | 0 | 0 |
| `TST-MAP-081` | **PASS** | 18 | 0 | 0 |
| `TST-MAP-082` | **PASS** | 15 | 0 | 0 |
| `TST-MIG-001` | **PASS** | 2 | 0 | 0 |
| `TST-MIG-002` | **PASS** | 1 | 0 | 0 |
| `TST-MIG-003` | **PASS** | 1 | 0 | 0 |
| `TST-MIG-004` | **PASS** | 1 | 0 | 0 |
| `TST-MIG-005` | **PASS** | 1 | 0 | 0 |
| `TST-MIG-006` | **PASS** | 2 | 0 | 0 |
| `TST-MIG-007` | **PASS** | 2 | 0 | 0 |
| `TST-MIG-008` | **PASS** | 1 | 0 | 0 |
| `TST-MIG-010` | **PASS** | 1 | 0 | 0 |
| `TST-MIG-011` | **PASS** | 1 | 0 | 0 |
| `TST-MIG-012` | **PASS** | 1 | 0 | 0 |
| `TST-MIG-013` | **PASS** | 1 | 0 | 0 |
| `TST-MIG-014` | **PASS** | 1 | 0 | 0 |
| `TST-MIG-015` | **PASS** | 1 | 0 | 0 |
| `TST-MIG-016` | **PASS** | 1 | 0 | 0 |
| `TST-MIG-017` | **PASS** | 1 | 0 | 0 |
| `TST-MIG-018` | **PASS** | 1 | 0 | 0 |
| `TST-MIG-019` | **PASS** | 1 | 0 | 0 |
| `TST-MIG-025` | **PASS** | 4 | 0 | 0 |
| `TST-MIG-045` | **PASS** | 3 | 0 | 0 |
| `TST-MIG-050` | **PASS** | 4 | 0 | 0 |

*(Remaining 93 TST specifications recorded in companion JSON)*

---

## 4. Non-Functional Requirements (NFR) Verification Summary
- **Group A (JVM/Robolectric Measured)**: 11/11 passed (0 failed)

| REQ ID | TST ID | Metric | Measured Value | Budget | Verdict |
| :--- | :--- | :--- | :---: | :---: | :---: |
| `REQ-NFR-001` | `TST-NFR-001` | `ekf_cycle_p95_ms` | `0.6305 ms` | `<= 2.0 ms` | **PASS** |
| `REQ-NFR-002` | `TST-NFR-002` | `stationary_drift_m_per_min` | `0.0000 m/min` | `< 0.5 m/min` | **PASS** |
| `REQ-NFR-003` | `TST-NFR-003` | `tick_p99_ms` | `15.6010 ms` | `< 50.0 ms` | **PASS** |
| `REQ-NFR-005` | `TST-NFR-005` | `retained_heap_delta_mb` | `0.0000 MB` | `< 40.0 MB (total <= 150 MB)` | **PASS** |
| `REQ-NFR-007` | `TST-NFR-007` | `dispatch_p99_ms` | `0.0004 ms` | `< 25.0 ms` | **PASS** |
| `REQ-NFR-008` | `TST-NFR-008` | `watchdog_failover_ms` | `3500.0000 ms` | `<= 3500 ms` | **PASS** |
| `REQ-NFR-009` | `TST-NFR-009` | `wakelock_release_latency_ms` | `111.4287 ms` | `0 leaks (immediate release)` | **PASS** |
| `REQ-NFR-010` | `TST-NFR-010` | `db_write_p99_ms` | `0.3473 ms` | `< 30.0 ms` | **PASS** |
| `REQ-NFR-011` | `TST-NFR-011` | `storage_growth_kb_per_h` | `260.0000 KB/h` | `<= 360.0 KB/h` | **PASS** |
| `REQ-NFR-013` | `TST-NFR-013` | `polyline_update_p95_ms` | `0.0055 ms` | `< 30.0 ms` | **PASS** |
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
