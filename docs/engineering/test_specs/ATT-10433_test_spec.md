# Stage 2: Requirement & Test Specification — ATT-10433 (Rev 1 — Gate 3 `ATT-10440` Alignment)

**Ticket**: `ATT-10433` (`3 SP`, `Bug`, `tier-a`) | **Epic**: `ATT-5910` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-10_03_Nacht` | **Branch**: `feature/ATT-10433`  
**Requirement Mapping**: `REQ-CON-070` (`REQ-CON-070.1`–`.4`) | **Test Spec ID**: `TST-CON-071` (`TST-CON-071.1`–`.4`)  
**Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-10

---

## 1. Requirement Specification (`REQ-CON-070`)

### 1.1 Attributes
* **Priority**: High | **Type**: Functional | **Verification Method**: Unit, Integration
* **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-002`, `SYSREQ-DEX-007`
* **Implementation**: `BleScanCoordinator.kt`, `BleAddressTypeStore.kt`, `BluetoothAdapterStateMonitor.kt`, `MyBTLEDevice.java`, `PolarSearchPreScanCoordinator.kt`, `PolarOnlineStreamingBridge.kt`, `BTSearchForNewDevicesEngine.java`, `DeviceManager.java`, `DeviceSearchPeriodicRetryCoordinator.kt`, `RadarBluetoothBondingHelper.kt`
* **Localization Parity**: `N/A - 0 string changes (non-UI BLE scan coordination & reconnection fix)`

### 1.2 Normative Clauses (`ATT-9522` §5.14 `Q1`–`Q4` Compliant)
1. **Shared Paired-Sensor BLE Discovery & Cross-Stack 30-Second Scan Quota (`REQ-CON-070.1`)**:
   * The BLE connectivity subsystem SHALL coordinate all paired-sensor BLE pre-scans and new-device discovery scans under a single process-wide 30-second rate limiter (`<= 4` OS `startScan()` calls per `30,000 ms`, rolling back failed scan starts) and execute at most `1` shared filtered scan session per paired-device search pass for eligible unconnected BLE sensors with a `20,000 ms` fresh-advertisement cache, lazily resuming the shared session after a confirmed Polar detection stops the scan prior to Polar connection and suspending paired scanning when new-device discovery begins.
2. **Learned BLE Address-Type Persistence & Public/Random Direct-Connect Alternation (`REQ-CON-070.2`)**:
   * On Android 13+ (API 33+), BLE remote device resolution SHALL persist and prefer each peripheral's confirmed address type (`ADDRESS_TYPE_PUBLIC` vs `ADDRESS_TYPE_RANDOM`, learned from API 35+ platform address-type reporting or confirmed direct GATT connection without persisting unverified scan-assist guesses), retain the MSB Random Static initial classification for unconfirmed MACs on initial direct connect, and alternate between `ADDRESS_TYPE_RANDOM` and `ADDRESS_TYPE_PUBLIC` after failed direct-connect attempts for unconfirmed MACs so public-MAC peripherals in `0xC0..0xFF` connect reliably.
3. **Bluetooth Adapter Power-Cycle Recovery & ANT+ Search Isolation (`REQ-CON-070.3`)**:
   * The sensor management subsystem SHALL observe platform Bluetooth adapter state transitions to immediately stop active BLE scans, clear stale cached advertisements, and unwind any active BLE-only search slot on Bluetooth power-off without interrupting ANT+ searches, and upon Bluetooth power-on reset stale BLE reconnect backoffs, clear disconnected pre-toggle GATT handles, and initiate paired-device discovery within `< 1 s` unless shut down or already searching.
4. **Preservation of Existing BLE & Polar Search/Reconnect Invariants (`REQ-CON-070.4`)**:
   * Unified BLE scan coordination, address-type resolution, and Bluetooth power-cycle recovery SHALL preserve exact user-configured offline Polar search timeouts and pre-connect scan stopping (`REQ-CON-069.2`), zero-scan passive workout convergence (`REQ-SET-123`), MIA-only reconnect backoff (`REQ-CON-052`), and per-device discovery GATT release prior to pairing callbacks (`REQ-CON-068`).

---

## 2. Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: New `REQ-CON-070`, refining `REQ-CON-023.1`/`.2`, `REQ-CON-069.1`, `REQ-CON-068`, and `DeviceManager` paired search.
2. **Historical Origin & Commit Trace**: `22d8c54d` (`ATT-5489`), `3dc19303` (`ATT-7755`), `44ca00f5` (`ATT-9178`), `51a64192` (`ATT-9928`), `9306d01e` (`ATT-10056`).
3. **Root Reason for Existing Formulation**: `ATT-5489` added `(firstOctet & 0xC0) == 0xC0` for Random Static MACs; `ATT-10056` gave Polar pre-scan an isolated 4/30s tracker to avoid modifying `MyBTLEDevice` (`1,498` LoC), splitting quota accounting and multiplying per-device OS scans.
4. **Preservation of Core Invariants**: Preserves initial Random Static classification for unconfirmed `0xC0..0xFF` MACs, exact offline Polar timeout & outside-lock `stopScan()` before `connectToDevice()` (`REQ-CON-069`), zero-scan passive workout convergence (`REQ-SET-123`), MIA-only backoff (`REQ-CON-052`), discovery GATT release (`REQ-CON-068`), and `MyBTLEDevice.getScanCallbackForTesting()` / JVM ABI contracts.

---

## 3. Acceptance Criteria (Given-When-Then)
* **AC1 (Single Shared Scan, Lazy Resumption & Unified Quota)**: *Given* 4–7 paired BLE sensors (including offline Polar H10, Polar Verity Sense, wheel sensors, and advertising `ATT-Pwr`) searching across `3` retries, *When* paired search executes, *Then* at most `1` OS `startScan()` runs for eligible unconnected BLE targets (`0` scans if none qualify), fresh (`<= 20 s`) cached ads replay outside locks, a Polar match stops the scan outside locks before `connectToDevice()` and lazily resumes scanning for subsequent uncached BLE targets, mid-session uncovered targets fall back cleanly, and all BLE scan callers share one `<= 4 / 30 s` limiter.
* **AC2 (Public-MAC `0xC0..0xFF` Connection Without API 33–34 Poisoning)**: *Given* `D0:C6:37:33:67:AA` on API 33+, *When* scan-assist connects on API 33–34, *Then* unverified heuristic guesses are never persisted and pure scan-assist timeouts never flip alternation; *When* direct Try 1 (`RANDOM`) fails without scan-assist, *Then* Try 2 alternates to `ADDRESS_TYPE_PUBLIC`, connects, and persists `"PUBLIC"` for future connects.
* **AC3 (Immediate Post-BT-Toggle Recovery & ANT+ Isolation)**: *Given* Bluetooth toggles `STATE_OFF -> STATE_ON`, *Then* `STATE_OFF` stops BLE scans and unwinds active BLE-only (never `MyANTDevice`) search slots, while debounced `STATE_ON` restores Polar `bleEnabled = true`, resets BLE backoffs/disconnected GATT handles, and starts paired search in `< 1 s` without clobbering healthy active searches on duplicate `STATE_ON`.
* **AC4 (Non-Regression Preservation)**: *Given* all existing BLE/Polar/Radar/DeviceManager suites, *When* executed, *Then* `REQ-CON-069.2`, `REQ-SET-123`, `REQ-CON-052`, and `REQ-CON-068` pass `100%`.

---

## 4. Test Specification & Traceability Matrix (`TST-CON-071`)
| Test Case | Scope & Concrete Assertions | Target Test Suite(s) | Requirement | Status |
| :--- | :--- | :--- | :---: | :---: |
| `TST-CON-071.1` | Eligible-target filtering (`0` scans when none qualify) & uppercase MAC normalization; `1` OS `startScan()` across `4–5` BLE sensors × `3` tries; outside-lock `20 s` cache replay; lazy session-scan resumption after Polar match stops scan outside locks before `connectToDevice()`; `isCoveredByActiveFilters` fallback for mid-session added sensors; unified 4/30s monotonic quota + throw rollback + `BTSearchForNewDevicesEngine` `suspendForNewDeviceDiscovery()` & clean quota-exhausted abort (`scanning = false`) + test `@Before` quota reset | `BleScanCoordinatorTest`, `PolarSearchPreScanCoordinatorTest`, `BTSearchForNewDevicesEngineTest`, `DeviceManagerSearchQueueTest` | `REQ-CON-070.1` | Planned |
| `TST-CON-071.2` | String-token `"PUBLIC"`/`"RANDOM"` store via `.apply()` (immune to relaxed MockK `getInt() == 0`), strict API 35+ `PUBLIC(0)`/`RANDOM(1)` validation, `clearForTesting()`; injectable `getBuildVersionSdkInt()` API 33+ resolution; API 33–34 scan-assist non-poisoning & pure scan-assist timeout (`mBluetoothGatt == null`) non-flip; direct failure alternation `RANDOM -> PUBLIC` on `D0:C6:37:33:67:AA` & persistence on direct `STATE_CONNECTED`; `RadarBluetoothBondingHelper` integration | `BleAddressTypeStoreTest`, `MyBTLEDeviceAddressAndSearchTest`, `RadarBluetoothBondingHelperTest` | `REQ-CON-070.2` | Planned |
| `TST-CON-071.3` | `BluetoothAdapterStateMonitor` `RECEIVER_EXPORTED` (`SDK_INT == 0` safe) & `shutDown()` unregister; `STATE_OFF` BLE-only unwind preserving `MyANTDevice`; `STATE_ON` `PolarOnlineStreamingBridge.bleEnabled = true` + backoff reset, synchronous nulling of stale disconnected `MyBTLEDevice` GATT before `closeGattSafely`, duplicate-`STATE_ON` non-clobber guard (`!isSearchingForARemoteDevice`), and outside-`mSearchQueue` dispatch of `next.startSearching()` & `endPairedSearchSession()` | `BluetoothAdapterStateMonitorTest`, `DeviceManagerSearchQueueTest`, `MyBTLEDeviceLifecycleTest`, `PolarOnlineStreamingBridgeTest` | `REQ-CON-070.3` | Planned |
| `TST-CON-071.4` | Behavioral non-regression across `REQ-CON-069.2`, `REQ-SET-123`, `REQ-CON-052`, `REQ-CON-068`, `MyBTLEDevice.getScanCallbackForTesting()` parity, `Api26To30PermissionBoundaryMatrixTest`, and Stage 3 governance/LoC/ABI/SWE.3 suites | Regression & Governance Contract Suites | `REQ-CON-070.4` | Planned |
