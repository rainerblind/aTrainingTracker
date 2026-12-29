# Stage 2: Requirement & Test Specification — ATT-10423 (Rev 1 — Gate 3 `ATT-10450` Alignment)

**Ticket**: `ATT-10423` (`3 SP`, `Bug`, `tier-a`) | **Epic**: `ATT-5910` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-11_01_Früh` | **Branch**: `feature/ATT-10423`  
**Requirement Mapping**: `REQ-CON-073` (`REQ-CON-073.1`–`.4`) | **Test Spec ID**: `TST-CON-074` (`TST-CON-074.1`–`.4`)  
**Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-11

---

## 1. Requirement Specification (`REQ-CON-073`)

### 1.1 Attributes
* **Priority**: High | **Type**: Functional | **Verification Method**: Unit, Integration
* **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-002`, `SYSREQ-DEX-007`
* **Implementation**: `BleScanCoordinator.kt`, `PolarSearchPreScanCoordinator.kt`, `PolarOnlineStreamingBridge.kt`, `PolarOfflineGattCoordinator.kt`, `BTSearchForNewDevicesEngine.java`
* **Localization Parity**: `N/A - 0 string changes (non-UI BLE scan quota & priority coordination fix)`

### 1.2 Normative Clauses (`ATT-9522` §5.14 `Q1`–`Q4` Compliant)
1. **Interactive Discovery Slot Reservation, Owner-Scoped Fence & Deferred Auto-Start (`REQ-CON-073.1`)**:
   * The BLE scan coordinator SHALL enforce a two-tier UID-wide 30-second scan budget capping background paired-device, Polar, and reconnect scans at `<= 3` scans per `30,000 ms` while reserving `1` slot up to the `<= 4` scans per `30,000 ms` UID ceiling exclusively for explicit user-initiated new-device discovery, suppressing background scan starts via an owner-scoped interactive discovery fence until the owning discovery session stops, fails, or Bluetooth powers off (resuming waiting background scan subscribers once the final interactive fence releases), clearing active scanning state on scan failure, and automatically scheduling a cancellable deferred interactive scan launch upon the earliest slot expiration when all `4` UID slots are transiently occupied without tearing down in-flight connected-GATT probes or duplicating discovered-device callbacks.
2. **Polar SDK Connect-Scan UID Accounting & Non-Amplifying Throttle Handling (`REQ-CON-073.2`)**:
   * The Polar BLE connectivity layer SHALL account for Polar SDK connection attempts on unconnected peripherals (across post-pre-scan, pre-scan fallback, background reconnect, and managed offline retry paths) against the shared UID-wide background scan budget while rolling back or omitting quota charges when connection dispatch is aborted, yielded, or fails, suppressing immediate Polar SDK connection fallback whenever pre-scanning is throttled by scan quota, active interactive discovery, platform-rejection backoff, or scan-frequency/resource rejection errors, and deferring background Polar reconnect or event-aware managed offline connection retries until a background UID scan slot becomes available or an active connection event arrives.
3. **Unconditional Shared-Coordinator Routing, Pre-Quota Coalescing & Platform-Rejection Backoff (`REQ-CON-073.3`)**:
   * Background BLE and Polar pre-scans SHALL route unconditionally through the shared BLE scan coordinator to reuse fresh (`<= 20,000 ms`) cached advertisements and coalesce into any already-running covering scan at zero extra quota cost without restarting the underlying OS scan, and upon platform scan rejection (`SCAN_FAILED_APPLICATION_REGISTRATION_FAILED`, `SCAN_FAILED_OUT_OF_HARDWARE_RESOURCES`, or `SCAN_FAILED_SCANNING_TOO_FREQUENTLY`) apply bounded exponential background scan cooldown (`5,000 ms -> 10,000 ms -> 20,000 ms -> 30,000 ms`, reset on subsequent successful scan start or Bluetooth power-off) without blocking interactive discovery slots.
4. **Preservation of Existing BLE, Polar & New-Device Discovery Invariants (`REQ-CON-073.4`)**:
   * Priority-based UID-wide BLE scan coordination and Polar SDK connect-scan accounting SHALL preserve exact user-configured offline Polar search timeouts, pre-connect scan stopping, and transient non-quota internal-error fallback when quota permits (`REQ-CON-069.2`), zero-scan passive workout convergence (`REQ-SET-123`), MIA-only reconnect backoff (`REQ-CON-052`), per-device discovery GATT release prior to pairing callbacks (`REQ-CON-068`), and learned public/random address resolution plus Bluetooth power-cycle recovery (`REQ-CON-070.2`, `REQ-CON-070.3`).

---

## 2. Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: New `REQ-CON-073`, refining `REQ-CON-070.1`, `REQ-CON-069.1`/`.2`, `REQ-CON-054.2`, and `REQ-SET-119.3`/`129.2`.
2. **Historical Origin & Commit Trace**: `22d8c54d` (`ATT-5489`), `9306d01e` (`ATT-10056`), `470b5360` (`ATT-10433`).
3. **Root Reason for Existing Formulation**: `ATT-10433` unified raw `BluetoothLeScanner` calls under a flat `4 / 30 s` cap without reserving an interactive discovery slot or tracking Polar SDK's internal `connectToDevice()` scans; `ATT-10056` fell back unconditionally on `UNAVAILABLE` to preserve `REQ-SET-120.3` when scanner permissions/hardware were absent.
4. **Preservation of Core Invariants**: Preserves hard `<= 4 / 30 s` UID ceiling (`< 5` Android limit), `REQ-CON-069.2` exact offline Polar timeout + outside-lock `stopScan()` + transient `SCAN_FAILED_INTERNAL_ERROR` fallback when quota permits, `REQ-SET-123` zero-scan passive workout convergence, `REQ-CON-052` MIA-only backoff, `REQ-CON-054.2` connected-GATT probe, `REQ-CON-068` discovery GATT release, and `InterfaceSignatureDriftContractTest` ABI.

---

## 3. Acceptance Criteria (Given-When-Then)
* **AC1 (Interactive Priority Slot, Token-Scoped Fence & Probe-Preserving Deferred Auto-Start)**: *Given* background scans consumed `3/3` background slots in `30 s`, *When* a 4th background scan is requested, *Then* it is throttled (`0` OS scans); *When* `"Search for New Devices"` starts, *Then* it acquires reserved slot `#4` and an owner-scoped token blocking background scans until stopped/failed/BT-off (resuming waiting subscribers on final token release), clears `scanning` on `onScanFailed`, and on transient `4/4` saturation probes connected GATT immediately while launching deferred scanning without tearing down in-flight probes or duplicating `onNewDeviceFound()`.
* **AC2 (Polar SDK Connect-Scan Accounting, Rollback & Event-Aware Wait)**: *Given* an offline Polar sensor under quota saturation, active interactive discovery, or `onScanFailed(2/5/6)`, *When* `startSearching()` (`THROTTLED` or `UNAVAILABLE`), MIA backoff reconnect, or managed `connectWithinTimeout()` runs, *Then* `0` unaccounted `connectToDevice()` calls fire, aborted/thrown connects roll back quota cleanly, confirmed-present post-pre-scan connects record on dispatch, and managed offline waits wake immediately on `ConnectionEvent.CONNECTED`.
* **AC3 (Shared Routing, Pre-Quota Coalescing & Platform-Rejection Backoff)**: *Given* a standalone production Polar pre-scan or repeated `beginPairedSearchSession()` for already-covered targets (even at `3/3` background usage), *When* invoked, *Then* it routes through `BleScanCoordinator` reusing fresh (`<= 20 s`) cache or active OS scans (`0` restarts, `0` extra quota); on `errorCode = 2/5/6`, background backoff scales `5s -> 10s -> 20s -> 30s` without blocking interactive slots.
* **AC4 (Non-Regression Preservation)**: *Given* all existing BLE/Polar/DeviceManager/contract suites, *When* executed, *Then* `REQ-CON-069.2`, `REQ-SET-123`, `REQ-CON-052`, `REQ-CON-068`, and `REQ-CON-070.2`/`.3` pass `100%`.

---

## 4. Test Specification & Traceability Matrix (`TST-CON-074`)
| Test Case | Scope & Concrete Assertions | Target Test Suite(s) | Requirement | Status |
| :--- | :--- | :--- | :---: | :---: |
| `TST-CON-074.1` | `BACKGROUND <= 3` vs `INTERACTIVE <= 4` slot reservation, exact `+ 1L` / `size == 4` `index 1` / non-zero fenced `nextAvailableSlotDelayMs()` math, token-scoped `beginInteractiveDiscovery()` / `endInteractiveDiscovery(token)` & waiting-subscriber resumption + preemption rollback (`THROTTLED`), `volatile scanning = false` on `onScanFailed(2/5/6)`, and transient `4/4` probe-preserving deferred auto-start | `BleScanCoordinatorTest`, `BTSearchForNewDevicesEngineTest` | `REQ-CON-073.1` | Planned |
| `TST-CON-074.2` | `StartResult.THROTTLED`, `StartResult.UNAVAILABLE` background-quota gating, & `onScanFailed(2/5/6)` suppressing `connectToDevice()` fallback (`0` calls) while preserving transient `SCAN_FAILED_INTERNAL_ERROR` fallback when quota permits; post-pre-scan connect accounting with abort/yield/throw rollback; MIA backoff deferral & event-aware managed `connectWithinTimeout()` wait | `PolarOnlineStreamingBridgeTest`, `PolarOfflineGattCoordinatorCoexistenceTest` | `REQ-CON-073.2` | Planned |
| `TST-CON-074.3` | Unconditional production `PolarSearchPreScanCoordinator` routing through `BleScanCoordinator.subscribe()` (cache hit, shared attach, `THROTTLED`); pre-quota `beginPairedSearchSession()` compatible active-scan coalescing (`0` extra OS scans even at `3/3`); `5s -> 10s -> 20s -> 30s` platform-rejection backoff (`2/5/6`) reset on success/BT-off without blocking interactive discovery | `BleScanCoordinatorTest`, `PolarSearchPreScanCoordinatorTest` | `REQ-CON-073.3` | Planned |
| `TST-CON-074.4` | Behavioral non-regression across `MyBTLEDeviceAddressAndSearchTest`, `MyBTLEDeviceLifecycleTest`, `BLEReconnectRobustnessTest`, `DeviceManagerSearchQueueTest`, Polar suites, `BTSearchForNewDevicesEngineTest`, and LoC/ABI/SWE.3 contract suites (`0` UI string changes) | Regression & Governance Contract Suites | `REQ-CON-073.4` | Planned |
