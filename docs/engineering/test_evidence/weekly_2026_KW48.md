# Test & Coverage Evidence: weekly_2026_KW48

> **STATUS: INVALID (worker OOM — ATT-9890)** — Kover coverage metrics in this report are **INVALID** due to a Kover coverage worker `OutOfMemoryError` during KW48 report generation (`ATT-9890` / KW48 E-02 / `ATT-10124` C49-12). Original raw coverage numbers (`40.2%` / `29.13%`, critical subsystem figures) and unit test counts (`8,806`) are preserved below strictly for auditability and MUST NOT be cited as valid measured coverage.

- **Target**: `weekly_2026_KW48` (Type: `generic`)
- **Validity Status**: **INVALID (worker OOM — ATT-9890)**
- **Git Commit**: `48a9e5dca00ee8994d334336203ecde5962e826c`
- **Timestamp**: `2026-11-29T06:40:51.625215+00:00`
- **Overall Test Result**: **PASS** (0 failure(s), 0 error(s))

---

## 1. Unit Test Metrics
- **Total Tests Executed**: 8,806
- **Passed**: 8,806
- **Failures**: 0
- **Errors**: 0
- **Skipped**: 0
- **Execution Duration**: 6484.37s

---

## 2. Code Coverage Metrics (Kover)
- **Status**: **INVALID (worker OOM — ATT-9890)** *(original raw Kover figures preserved below for auditability)*
- **Global Line Coverage**: `40.2%`
- **Global Branch Coverage**: `29.13%`

### Critical Subsystem Coverage
| Subsystem | Line Coverage | Floor | Line Verdict | Branch Coverage | Floor | Branch Verdict |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: |
| **Critical Tracking** | 88.05% | 55.0% | PASS | 67.67% | 45.0% | PASS |
| **Critical Filters** | 12.93% | 70.0% | FAIL | 8.55% | 50.0% | FAIL |
| **Critical Sensors & Protocols** | 30.51% | 60.0% | FAIL | 21.72% | 50.0% | FAIL |

---

## 3. Evaluated TST Specifications
- **Total Correlated TSTs**: 1,305

| TST ID | Status | Passing Cases | Failing Cases |
| :--- | :---: | :---: | :---: |
| `TST-ARC-001` | **PASS** | 1 | 0 |
| `TST-ARC-002` | **PASS** | 8 | 0 |
| `TST-ARC-003` | **PASS** | 6 | 0 |
| `TST-ARC-004` | **PASS** | 2 | 0 |
| `TST-ARC-005` | **PASS** | 9 | 0 |
| `TST-ARC-006` | **PASS** | 5 | 0 |
| `TST-ARC-007` | **PASS** | 19 | 0 |
| `TST-ARC-008` | **PASS** | 21 | 0 |
| `TST-ARC-009` | **PASS** | 3 | 0 |
| `TST-ARC-010` | **PASS** | 19 | 0 |
| `TST-BLD-001` | **PASS** | 3 | 0 |
| `TST-BLD-002` | **PASS** | 34 | 0 |
| `TST-BLD-003` | **PASS** | 7 | 0 |
| `TST-BUG-001` | **PASS** | 20 | 0 |
| `TST-BUG-002` | **PASS** | 7 | 0 |
| `TST-BUG-007` | **PASS** | 18 | 0 |
| `TST-BUG-008` | **PASS** | 4 | 0 |
| `TST-BUG-009` | **PASS** | 4 | 0 |
| `TST-BUG-010` | **PASS** | 4 | 0 |
| `TST-BUG-011` | **PASS** | 3 | 0 |
| `TST-CLM-008` | **PASS** | 20 | 0 |
| `TST-CLM-009` | **PASS** | 19 | 0 |
| `TST-CLM-010` | **PASS** | 9 | 0 |
| `TST-CLM-011` | **PASS** | 21 | 0 |
| `TST-CON-002` | **PASS** | 18 | 0 |
| `TST-CON-003` | **PASS** | 16 | 0 |
| `TST-CON-004` | **PASS** | 18 | 0 |
| `TST-CON-005` | **PASS** | 19 | 0 |
| `TST-CON-006` | **PASS** | 15 | 0 |
| `TST-CON-007` | **PASS** | 11 | 0 |
| `TST-CON-008` | **PASS** | 43 | 0 |
| `TST-CON-009` | **PASS** | 22 | 0 |
| `TST-CON-010` | **PASS** | 16 | 0 |
| `TST-CON-011` | **PASS** | 42 | 0 |
| `TST-CON-012` | **PASS** | 36 | 0 |
| `TST-CON-021` | **PASS** | 22 | 0 |
| `TST-CON-022` | **PASS** | 36 | 0 |
| `TST-CON-023` | **PASS** | 11 | 0 |
| `TST-CON-024` | **PASS** | 19 | 0 |
| `TST-CON-025` | **PASS** | 19 | 0 |
| `TST-CON-026` | **PASS** | 5 | 0 |
| `TST-CON-027` | **PASS** | 37 | 0 |
| `TST-CON-028` | **PASS** | 109 | 0 |
| `TST-CON-029` | **PASS** | 22 | 0 |
| `TST-CON-030` | **PASS** | 74 | 0 |
| `TST-CON-031` | **PASS** | 146 | 0 |
| `TST-CON-032` | **PASS** | 29 | 0 |
| `TST-CON-033` | **PASS** | 11 | 0 |
| `TST-CON-034` | **PASS** | 13 | 0 |
| `TST-CON-035` | **PASS** | 55 | 0 |

*(Remaining 1255 TST specifications recorded in companion JSON)*

---

## 4. Non-Functional Requirements (NFR) Verification Summary
- **Group A (JVM/Robolectric Measured)**: 11/11 passed (0 failed)

| REQ ID | TST ID | Metric | Measured Value | Budget | Verdict |
| :--- | :--- | :--- | :---: | :---: | :---: |
| `REQ-NFR-001` | `TST-NFR-001` | `ekf_cycle_p95_ms` | `0.7244 ms` | `<= 2.0 ms` | **PASS** |
| `REQ-NFR-002` | `TST-NFR-002` | `stationary_drift_m_per_min` | `0.0000 m/min` | `< 0.5 m/min` | **PASS** |
| `REQ-NFR-003` | `TST-NFR-003` | `tick_p99_ms` | `20.2218 ms` | `< 50.0 ms` | **PASS** |
| `REQ-NFR-005` | `TST-NFR-005` | `retained_heap_delta_mb` | `0.0675 MB` | `< 40.0 MB (total <= 150 MB)` | **PASS** |
| `REQ-NFR-007` | `TST-NFR-007` | `dispatch_p99_ms` | `0.0006 ms` | `< 25.0 ms` | **PASS** |
| `REQ-NFR-008` | `TST-NFR-008` | `watchdog_failover_ms` | `3500.0000 ms` | `<= 3500 ms` | **PASS** |
| `REQ-NFR-009` | `TST-NFR-009` | `wakelock_release_latency_ms` | `85.1613 ms` | `0 leaks (immediate release)` | **PASS** |
| `REQ-NFR-010` | `TST-NFR-010` | `db_write_p99_ms` | `0.4428 ms` | `< 30.0 ms` | **PASS** |
| `REQ-NFR-011` | `TST-NFR-011` | `storage_growth_kb_per_h` | `260.0000 KB/h` | `<= 360.0 KB/h` | **PASS** |
| `REQ-NFR-013` | `TST-NFR-013` | `polyline_update_p95_ms` | `0.0061 ms` | `< 30.0 ms` | **PASS** |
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
