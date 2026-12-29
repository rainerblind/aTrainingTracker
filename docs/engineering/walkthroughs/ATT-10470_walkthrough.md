# Stage 5 Verification Walkthrough: ATT-10470 — HRM-Scoped Paired Device Search for Morning HRV Check

**Ticket**: [ATT-10470](https://atrainingtracker.atlassian.net/browse/ATT-10470) | **Parent Epic**: [ATT-3539](https://atrainingtracker.atlassian.net/browse/ATT-3539) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Gate 3 Subtask**: `ATT-10495` (`Erledigt` / `GATE_PASSED`) | **Branch**: `feature/ATT-10470`  
**Requirements / Tests**: `REQ-CON-076` (`.1`–`.4`) / `TST-CON-077` (`.1`–`.4`) `[Verified]` | **Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-10470/`](../test_evidence/tickets/ATT-10470/)  
**Author**: AI Agent 1 (Lane 1 Author) | **Date**: 2026-12-13

---

## 1. Summary of Implemented Changes (All 4 Gate 3 Findings Addressed)
1. **Morning HRV Scoped Dispatch & Cold-Bind Replay/Cancel (`REQ-CON-076.1`)**:
   - `MorningHrvCheckViewModel.kt` (`1,146 / 1,500` LoC): Line `170` calls `banalServiceRepository.startSearchingForPairedDevices(DeviceType.HRM)` without mutating any global sport lock (`HrvRampTestViewModel.kt:102` and `ControlTrackingViewModel.kt:487` preserved unscoped).
   - `BANALServiceRepository.kt` (`1,482 / 1,500` LoC — `-6` LoC net reduction via DRY `releaseServiceConnectionLocked(unbindFromContext: Boolean)`): Preserved 0-arg `startSearchingForPairedDevices()` and added 1-arg `startSearchingForPairedDevices(deviceTypeFilter: DeviceType?)` attaching `BANALService.EXTRA_SEARCH_DEVICE_TYPE`. Synchronizes `pendingScopedSearchDeviceType = if (_serviceBinder.value == null) deviceTypeFilter else null` under `connectionLock` (so unscoped cancels pending scoped before connect), replays once strictly outside lock on accepted `onServiceConnected`, and clears across all 4 cleanup paths (`onServiceConnected` late-unbind rejection, `onServiceDisconnected`, `unbindFromBANALService`, `forceUnbindFromBANALService`).
2. **Safe Service Broadcast Extra Parsing (`REQ-CON-076.4`)**:
   - `BANALService.java` (`1,385 / 1,500` LoC): Added `EXTRA_SEARCH_DEVICE_TYPE`, exception-free `parseSearchDeviceTypeFilter(@Nullable Intent)` via `DeviceType.fromPersistedNameOrNull()` (normalizing `DeviceType.ALL` -> `null`), and overloaded `startSearchForPairedDevices(@Nullable DeviceType)`.
3. **Scoped Search, Active Reprioritization, Evicted Teardown, Free-Tier Quota & Widening (`REQ-CON-076.2`, `.3`, `.4`)**:
   - New `PairedDeviceSearchQueuePlanner.kt` (`138 / 1,500` LoC): Pure-JVM stateless planner handling idle scoping, active `READY`/`IDLE` non-matching eviction (`PlanResult.devicesToShutDown` for outside-lock teardown) + in-flight non-matching tries clamp to `1` + matching `currentlySearching` tries refresh (`registerCreatedRemoteDevice()` race guard), `TRACKING`/`PAUSED` promotion without evicting workout sensors, and active `scoped -> unscoped` widening.
   - `DeviceManager.java` (`1,700 / 1,708` LoC): Added `volatile DeviceType mActiveSearchDeviceTypeFilter` (cleared on queue exhaustion/`shutDown()`), gated unscoped early return on `mActiveSearchDeviceTypeFilter == null`, filtered `createPairedRemoteDevices(Protocol, @Nullable DeviceType)` prior to Free-tier quota counting only `d.getDeviceType() == filterDeviceType || d.isReceivingData()`, shut down evicted devices strictly outside locks (`detachIfRrBeatSource + shutDown()`), and refreshed `BleScanCoordinator.beginPairedSearchSessionForDevices(...)` outside locks (reusing `tryCoalesceCoveringSession()` for `0` extra 30s quota slots when covered).
4. **SWE.3 & SYS Grounding (`REQ-PRO-114`, `Rule 8.7`)**: Updated `docs/architecture/detailed_design/banal_service.md` (`v1.0.38`) and grounded `PairedDeviceSearchQueuePlanner.kt` in `sysreq_live_tracking.md` (`v2.0.29`) and `system_software_traceability.md` (`v2.0.33`). `Localization Parity`: `N/A - 0 string changes`.

---

## 2. Verification Results (Tier 1 Targeted & `auto_gate.py` Evidence Bundle)
* **Scope**: Incremental Tier-1 targeted unit & contract suites (`PairedDeviceSearchQueuePlannerTest`, `DeviceManagerSearchQueueTest`, `DeviceManagerQuotaClampingTest`, `BANALServiceLifecycleTest`, `BANALServiceSportInferenceTest`, `BanalServiceOffMainDbTest`, `MorningHrvCheckViewModelTest`, `HrvRampTestViewModelTest`, `ControlTrackingViewModelQuotaTest`, `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`) plus `tools/auto_gate.py --ticket ATT-10470 --tier tier-a --write-bundle` (`dependent_unit_tests`, `detekt_diff`, `loc_budgets`, `static_safety_linters`, `deliverable_lint`) and `tools/verify_requirement_governance.py`.
* **Result**: **`115/115` targeted PASS** (`0` failures, `0` skipped) + `auto_gate.py` `PASS` (archived with SHA-256 checksums in [`docs/engineering/test_evidence/tickets/ATT-10470/manifest.json`](../test_evidence/tickets/ATT-10470/manifest.json)).

| Test ID | Suite | Verified Assertions | Status |
| :--- | :--- | :--- | :---: |
| `TST-CON-077.1` | `MorningHrvCheckViewModelTest`, `HrvRampTestViewModelTest`, `ControlTrackingViewModelQuotaTest` | `MorningHrvCheckViewModel.init` dispatches `EXTRA_SEARCH_DEVICE_TYPE="HRM"` without mutating sport lock; cold-bind replay fires once on connect, cancels on subsequent unscoped call, and clears across all 4 cleanup paths; `ControlTracking` & `HrvRampTest` remain unscoped. | PASS |
| `TST-CON-077.2` | `DeviceManagerSearchQueueTest`, `DeviceManagerQuotaClampingTest` | Idle HRM search creates/queues strictly BLE & ANT+ HRMs (even under `BIKE` sport lock and Free-tier idle/active-search race), leaves connected non-HRM untouched (and enforces Free-tier active cap), and finishes with `0` OS scans when `0` HRMs paired. | PASS |
| `TST-CON-077.3` | `PairedDeviceSearchQueuePlannerTest`, `DeviceManagerSearchQueueTest` | Active `READY` reprioritization removes & shuts down never-connected bike sensors outside `mSearchQueue` lock, clamps non-HRM `cur` tries to `1`, refreshes matching `cur` tries, widens `scoped -> unscoped` cleanly, and verifies real `BleScanCoordinator` `0`-quota coalesce + uncovered target refresh; `TRACKING`/`PAUSED` promotes without evicting. | PASS |
| `TST-CON-077.4` | `BANALServiceLifecycleTest`, `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest` | `BANALService` maps `"HRM"` -> `DeviceType.HRM` and absent/`"ALL"`/invalid extra -> `null` exception-free; unscoped-on-unscoped preserves early return; monolith LoC ceilings & SWE.3 `banal_service.md` parity PASS. | PASS |

---

## 3. Live Emulator Verification (`emulator-5554`, `Rule 7.6` / `Rule 8.5`)
* **`agent_emulator.py check-install-required`**: `INSTALL_REQUIRED=true` (5 Android UI/runtime files touched).
* **Execution**: Installed debug APK inside `agent_emulator.py exec --ensure` on `emulator-5554` (`Pixel_8_Android_15`), navigated via Drawer -> `Fitness & Physiology` -> `HRV & Readiness` -> `Measure Morning HRV`, verified clean launch of `MorningHrvCheckScreen` with zero crashes in `logcat -b crash -d`, and visually inspected [`ATT-10470_morning_hrv_check.png`](img/ATT-10470_morning_hrv_check.png) via `read_file` (clean M3 layout, zero typography wrapping/clipping, proper `No HR Sensor Connected` / `-- bpm` idle state).
