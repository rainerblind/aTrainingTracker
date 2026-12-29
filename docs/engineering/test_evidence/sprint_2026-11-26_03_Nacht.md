# Test & Coverage Evidence: sprint_2026-11-26_03_Nacht

- **Target**: `sprint_2026-11-26_03_Nacht` (Type: `sprint`)
- **Git Commit**: `9d1e3270bd70cb0287d84d24720fc7ff10c4f996`
- **Timestamp**: `2026-11-27T04:38:26.871746+00:00`
- **Overall Test Result**: **PASS** (0 failure(s), 0 error(s))

---

## 1. Unit Test Metrics
- **Total Tests Executed**: 2,814
- **Passed**: 2,814
- **Failures**: 0
- **Errors**: 0
- **Skipped**: 0
- **Execution Duration**: 2325.95s

---

## 2. Code Coverage Metrics (Kover)
- **Status**: Not Measured (Kover skipped for regular Schicht (executed in weekly Code Review / ASPICE Audit and releases))

---

## 3. Evaluated TST Specifications
- **Total Correlated TSTs**: 501

| TST ID | Status | Passing Cases | Failing Cases |
| :--- | :---: | :---: | :---: |
| `TST-ARC-002` | **PASS** | 8 | 0 |
| `TST-ARC-003` | **PASS** | 6 | 0 |
| `TST-ARC-004` | **PASS** | 2 | 0 |
| `TST-ARC-010` | **PASS** | 19 | 0 |
| `TST-BLD-002` | **PASS** | 33 | 0 |
| `TST-BLD-003` | **PASS** | 7 | 0 |
| `TST-BUG-007` | **PASS** | 18 | 0 |
| `TST-BUG-008` | **PASS** | 4 | 0 |
| `TST-BUG-009` | **PASS** | 4 | 0 |
| `TST-BUG-010` | **PASS** | 4 | 0 |
| `TST-BUG-011` | **PASS** | 3 | 0 |
| `TST-CLM-011` | **PASS** | 7 | 0 |
| `TST-CON-002` | **PASS** | 18 | 0 |
| `TST-CON-003` | **PASS** | 16 | 0 |
| `TST-CON-004` | **PASS** | 18 | 0 |
| `TST-CON-005` | **PASS** | 19 | 0 |
| `TST-CON-006` | **PASS** | 11 | 0 |
| `TST-CON-007` | **PASS** | 11 | 0 |
| `TST-CON-008` | **PASS** | 25 | 0 |
| `TST-CON-009` | **PASS** | 22 | 0 |
| `TST-CON-011` | **PASS** | 38 | 0 |
| `TST-CON-012` | **PASS** | 36 | 0 |
| `TST-CON-021` | **PASS** | 22 | 0 |
| `TST-CON-022` | **PASS** | 29 | 0 |
| `TST-CON-023` | **PASS** | 11 | 0 |
| `TST-CON-024` | **PASS** | 19 | 0 |
| `TST-CON-025` | **PASS** | 19 | 0 |
| `TST-CON-026` | **PASS** | 5 | 0 |
| `TST-CON-027` | **PASS** | 31 | 0 |
| `TST-CON-028` | **PASS** | 106 | 0 |
| `TST-CON-029` | **PASS** | 10 | 0 |
| `TST-CON-030` | **PASS** | 71 | 0 |
| `TST-CON-031` | **PASS** | 118 | 0 |
| `TST-CON-032` | **PASS** | 28 | 0 |
| `TST-CON-033` | **PASS** | 11 | 0 |
| `TST-CON-034` | **PASS** | 13 | 0 |
| `TST-CON-035` | **PASS** | 53 | 0 |
| `TST-CON-036` | **PASS** | 19 | 0 |
| `TST-CON-037` | **PASS** | 14 | 0 |
| `TST-CON-038` | **PASS** | 42 | 0 |
| `TST-CON-039` | **PASS** | 21 | 0 |
| `TST-CON-040` | **PASS** | 96 | 0 |
| `TST-CON-041` | **PASS** | 99 | 0 |
| `TST-CON-042` | **PASS** | 89 | 0 |
| `TST-CON-044` | **PASS** | 89 | 0 |
| `TST-CON-045` | **PASS** | 64 | 0 |
| `TST-CON-046` | **PASS** | 140 | 0 |
| `TST-CON-048` | **PASS** | 41 | 0 |
| `TST-CON-049` | **PASS** | 179 | 0 |
| `TST-CON-050` | **PASS** | 85 | 0 |

*(Remaining 451 TST specifications recorded in companion JSON)*

---

## 4. Non-Functional Requirements (NFR) Verification Summary
- **Group A (JVM/Robolectric Measured)**: 11/11 passed (0 failed)

| REQ ID | TST ID | Metric | Measured Value | Budget | Verdict |
| :--- | :--- | :--- | :---: | :---: | :---: |
| `REQ-NFR-001` | `TST-NFR-001` | `ekf_cycle_p95_ms` | `0.7094 ms` | `<= 2.0 ms` | **PASS** |
| `REQ-NFR-002` | `TST-NFR-002` | `stationary_drift_m_per_min` | `0.0000 m/min` | `< 0.5 m/min` | **PASS** |
| `REQ-NFR-003` | `TST-NFR-003` | `tick_p99_ms` | `18.5044 ms` | `< 50.0 ms` | **PASS** |
| `REQ-NFR-005` | `TST-NFR-005` | `retained_heap_delta_mb` | `0.0000 MB` | `< 40.0 MB (total <= 150 MB)` | **PASS** |
| `REQ-NFR-007` | `TST-NFR-007` | `dispatch_p99_ms` | `0.0009 ms` | `< 25.0 ms` | **PASS** |
| `REQ-NFR-008` | `TST-NFR-008` | `watchdog_failover_ms` | `3500.0000 ms` | `<= 3500 ms` | **PASS** |
| `REQ-NFR-009` | `TST-NFR-009` | `wakelock_release_latency_ms` | `106.1966 ms` | `0 leaks (immediate release)` | **PASS** |
| `REQ-NFR-010` | `TST-NFR-010` | `db_write_p99_ms` | `0.3797 ms` | `< 30.0 ms` | **PASS** |
| `REQ-NFR-011` | `TST-NFR-011` | `storage_growth_kb_per_h` | `260.0000 KB/h` | `<= 360.0 KB/h` | **PASS** |
| `REQ-NFR-013` | `TST-NFR-013` | `polyline_update_p95_ms` | `0.0029 ms` | `< 30.0 ms` | **PASS** |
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
