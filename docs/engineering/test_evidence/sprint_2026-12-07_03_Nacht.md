# Test & Coverage Evidence: sprint_2026-12-07_03_Nacht

- **Target**: `sprint_2026-12-07_03_Nacht` (Type: `sprint`)
- **Git Commit**: `6b077b388dd82f9d9fecddcd12343910f773c25d`
- **Branch / Reachability**: `sprint/2026-12-07_03_Nacht` | Reachable on: `feature/ATT-10141`, `sprint/2026-12-07_03_Nacht` | Clean Tree: `True`
- **Timestamp**: `2026-12-08T04:11:01.242273+00:00`
- **Overall Test Result**: **FAIL** (2 failure(s), 0 error(s))

---

## 1. Unit Test Metrics
- **Total Tests Executed**: 627
- **Passed**: 625
- **Failures**: 2
- **Errors**: 0
- **Skipped**: 0
- **Execution Duration**: 495.65s

---

## 2. Code Coverage Metrics (Kover)
- **Status**: Not Measured (Kover skipped for regular Schicht (executed in weekly Code Review / ASPICE Audit and releases))

---

## 3. Evaluated TST Specifications (Method-Level Correlation)
- **Correlation Mode**: `method_level` (ATT-9515 / Finding C-01; zero comment-only or class-level inflation)
- **Total Correlated TSTs**: 40
- **Method-Level `[Verified]` Re-Baseline**: 411/1493 (27.5%) method-level linked (40 passing, 22 doc-lint-only excluded, 1059 legacy comment-only pending `@Tst` migration)

| TST ID | Status | Passing Cases | Failing Cases | Skipped Cases |
| :--- | :---: | :---: | :---: | :---: |
| `TST-BLD-003` | **PASS** | 2 | 0 | 0 |
| `TST-DAT-044` | **PASS** | 1 | 0 | 0 |
| `TST-GEO-003` | **PASS** | 1 | 0 | 0 |
| `TST-LOC-003` | **PASS** | 1 | 0 | 0 |
| `TST-LOC-004` | **PASS** | 1 | 0 | 0 |
| `TST-MAP-074` | **PASS** | 6 | 0 | 0 |
| `TST-MAP-075` | **PASS** | 8 | 0 | 0 |
| `TST-MAP-076` | **PASS** | 18 | 0 | 0 |
| `TST-MAP-077` | **PASS** | 12 | 0 | 0 |
| `TST-MAP-078` | **PASS** | 23 | 0 | 0 |
| `TST-MAP-080` | **PASS** | 18 | 0 | 0 |
| `TST-MAP-081` | **PASS** | 25 | 0 | 0 |
| `TST-MAP-082` | **PASS** | 10 | 0 | 0 |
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
| `TST-PER-017` | **PASS** | 1 | 0 | 0 |
| `TST-PER-040` | **PASS** | 1 | 0 | 0 |
| `TST-PER-048` | **PASS** | 2 | 0 | 0 |
| `TST-PRI-007` | **PASS** | 3 | 0 | 0 |
| `TST-PRO-142` | **PASS** | 1 | 0 | 0 |
| `TST-PRO-143` | **PASS** | 3 | 0 | 0 |
| `TST-PRO-149` | **PASS** | 2 | 0 | 0 |
| `TST-PRO-152` | **PASS** | 4 | 0 | 0 |
| `TST-STB-037` | **PASS** | 1 | 0 | 0 |
| `TST-STB-038` | **PASS** | 2 | 0 | 0 |
| `TST-STB-044` | **PASS** | 14 | 0 | 0 |
| `TST-UI-028` | **PASS** | 1 | 0 | 0 |
| `TST-UI-075` | **PASS** | 1 | 0 | 0 |
| `TST-UI-279` | **PASS** | 4 | 0 | 0 |
| `TST-UI-455` | **PASS** | 1 | 0 | 0 |
| `TST-WKO-041` | **PASS** | 2 | 0 | 0 |

---

## 4. Non-Functional Requirements (NFR) Verification Summary
- **Group A (JVM/Robolectric Measured)**: 11/11 passed (0 failed)

| REQ ID | TST ID | Metric | Measured Value | Budget | Verdict |
| :--- | :--- | :--- | :---: | :---: | :---: |
| `REQ-NFR-001` | `TST-NFR-001` | `ekf_cycle_p95_ms` | `0.8232 ms` | `<= 2.0 ms` | **PASS** |
| `REQ-NFR-002` | `TST-NFR-002` | `stationary_drift_m_per_min` | `0.0000 m/min` | `< 0.5 m/min` | **PASS** |
| `REQ-NFR-003` | `TST-NFR-003` | `tick_p99_ms` | `20.8680 ms` | `< 50.0 ms` | **PASS** |
| `REQ-NFR-005` | `TST-NFR-005` | `retained_heap_delta_mb` | `0.0000 MB` | `< 40.0 MB delta (effective total <= 182.5 MB; harness baseline 142.5 MB + 40.0 MB)` | **PASS** |
| `REQ-NFR-007` | `TST-NFR-007` | `dispatch_p99_ms` | `0.0007 ms` | `< 25.0 ms` | **PASS** |
| `REQ-NFR-008` | `TST-NFR-008` | `virtual_clock_watchdog_failover_ms` | `3500.0000 ms` | `<= 3500 ms (design-constant + virtual-clock looper; not wall-clock)` | **PASS** |
| `REQ-NFR-009` | `TST-NFR-009` | `wakelock_release_latency_ms` | `126.1609 ms` | `0 leaks (immediate release)` | **PASS** |
| `REQ-NFR-010` | `TST-NFR-010` | `db_write_p99_ms` | `0.3837 ms` | `< 30.0 ms` | **PASS** |
| `REQ-NFR-011` | `TST-NFR-011` | `storage_growth_kb_per_h` | `260.0000 KB/h` | `<= 360.0 KB/h` | **PASS** |
| `REQ-NFR-013` | `TST-NFR-013` | `polyline_update_p95_ms` | `0.0051 ms` | `< 30.0 ms` | **PASS** |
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
