# Stage 1: Problem Domain & Root Cause Analysis — ATT-10422

**Ticket**: `ATT-10422` (`2 SP`, `Bug`, `tier-a`) | **Epic**: `ATT-5910` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-11_01_Früh` | **Branch**: `feature/ATT-10422` | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-11

---

## 1. Problem Domain, Root Cause Analysis & Codebase Audit
Pixel 10 (`com.atrainingtracker.debug` `1a3f1851`) logs during PO review of `ATT-9813` captured `ATT-HRM` (`id=16`) and `ATT-Pwr` (`id=17`) latching onto laptop BlueZ simulator MAC `D0:C6:37:33:67:AA` while it advertised only `ATT RDR` (`6a4e3200` + Battery `0x180F`): both subscribed to `0x2A19`, entered `CONNECTED_WITH_SERVICE`, registered sensors, updated `Devices4.lastActive`, and held 3 concurrent LE GATT clients (`connId=159, 162, 177`) open, pinning the ACL link and stale GATT handle cache (`6a4e3202` `status=1` `GATT_INVALID_HANDLE`).

| Root Cause | Verified Codebase Location | Forensic Mechanism |
| :--- | :--- | :--- |
| **1. Unvalidated Service Discovery & Premature Battery Subscribe** | `MyBTLEDevice.java:667-698` (`onServicesDiscovered`) | Ignores `status != GATT_SUCCESS` and never verifies `BluetoothConstants.getServiceUUID(getDeviceType())` / measurement characteristic before subscribing to optional Battery (`0x180F`/`0x2A19`) and calling `readNextCharacteristic(gatt)`. |
| **2. Unconditional `CONNECTED_WITH_SERVICE`, `setLastActive()`, & `registerSensors()`** | `MyBTLEDevice.java:1389-1427` (`readNextCharacteristic`), `L1439-1449` (`configureServices`) | Transitions `mState = CONNECTED_WITH_SERVICE`, sets `mHasConnectedInSession = true`, updates `setLastActive()`, and invokes `registerSensors()` *before* `configureServices(gatt)` checks `gatt.getService(...) == null` and silently returns without disconnecting or unregistering. |
| **3. Premature `mHasConnectedInSession = true` & `notifyStopSearching(true)` on `STATE_CONNECTED`** | `MyBTLEDevice.java:576-614` (`onConnectionStateChange`) | Marks `mHasConnectedInSession = true`, resets backoff, and broadcasts `SEARCHING_STOPPED_FOR_ONE_INTENT(success=true)` on raw ACL/GATT connect *before* `discoverServices()` validates the target service, poisoning `DeviceManager` search results and triggering reconnect storms against mismatched MACs. |

---

## 2. Independent Peer Review & Verification (4-Augen-Prinzip — Rules 69 & 70)
1. **Verified Hypothesis + 4 Blind Spots Found in Live Codebase (`fa2d51aa`)**:
   - **Premature Search-Success & Backoff Reset (`L583-613`)**: If `STATE_CONNECTED` continues setting `mHasConnectedInSession = true`, resetting `mCurrentReconnectDelayMs`, and firing `notifyStopSearching(true)`, `DeviceManager` marks the mismatched device matched (`onDeviceSearchSucceeded`) and ignores any later `notifyStopSearching(false)` from `onServicesDiscovered`. Deferring `mHasConnectedInSession = true`, backoff reset, and `notifyStopSearching(true)` until target-service validation (plus adding a bounded `mServiceDiscoveryTimeoutRunnable` and immediate failure teardown when `discoverServices()` returns `false`) guarantees `DeviceManager` treats mismatches as unmatched and never wedges.
   - **Late `STATE_DISCONNECTED` After Local Mismatch Close (`L621-658`)**: After mismatch teardown nulls `mBluetoothGatt`, a delayed Android `onConnectionStateChange(staleGatt, 0, STATE_DISCONNECTED)` passes `mBluetoothGatt != null && gatt != mBluetoothGatt` (`false`) and would arm `mReconnectRunnable` during `TRACKING`/`PAUSED`. Tracking `mRejectedMismatchGatt` under `mGattLock` suppresses late callbacks strictly for rejected handles without breaking legacy null-GATT unit tests.
   - **All 7 `MyBTLEDevice` Subclasses & Multi-Service/Legacy Safety (`Rule 68`)**: Verified via `DeviceManager.createNewBluetoothLEDevice`: `BTLEHeartRateDevice` (`0x180D`/`0x2A37`), `BTLEBikePowerDevice` (`0x1818`/`0x2A63`), `BTLEBikeSpeedDevice`/`Cadence`/`SpeedAndCadence` (`0x1816`/`0x2A5B`), `BTLERunSpeedDevice` (`0x1814`/`0x2A53`, incl. Stryd BLE), and `BTLERadarDevice` (`6a4e3200` + `6a4e3203` V1 **or** `6a4e3204` V2). Optional services (`0x180F` Battery, `0x180A` DIS, `6a4e2f00` RearVue control, Polar PMD/PFTP) are NEVER required, and co-hosted multi-service peripherals (e.g. CPS+CSC on one MAC) remain 100% supported.
   - **LoC & Existing Test Audit**: `MyBTLEDevice.java` sits at `1,472 / 1,500` LoC (`28` lines headroom); extracting `BleGattServiceValidator.kt` keeps `MyBTLEDevice.java <= 1,495 / 1,500` LoC with `0` new PMD issues and `0` LoC added to `BTLERadarDevice.java` (`1,495 / 1,500`). Existing mocks stubbing `getService(any()) -> null` or unstubbed `discoverServices()` (`MyBTLEDeviceLifecycleTest`, `MyBTLEDeviceAddressAndSearchTest`, `BluetoothAdapterStateMonitorTest`, `BTLERadarDeviceTest`, `BLEReconnectRobustnessTest`) need target-service / `discoverServices() -> true` stubs aligned to real BLE handshakes.

---

## 3. Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: New `REQ-CON-074` (exact ID reserved atomically in Stage 2), refining `REQ-CON-012` (`MyBTLEDevice` GATT lifecycle), `REQ-CON-051` (search timeout queue release), `REQ-CON-071` (`ATT-10425` per-GATT `configureServices`), and `REQ-SET-123` (passive workout reconnect upgrade).
2. **Historical Origin & Commit Trace**: `216a71e6` (`ATT-10425`, per-GATT `mConfiguredGatt` & teardown helpers), `7bf3e686` (`ATT-8998`, `mSearchTimeoutRunnable` `CONNECTED_TO_GATT` guard), `43e541e0` (`ATT-8723`, DIS reconnect backfill), `2f53441f` (`ATT-10111`, API 26–30 permission gate).
3. **Root Reason for Existing Formulation**: Early BLE code assumed every paired MAC hosted a fixed single profile, so `STATE_CONNECTED` immediately reported search success and `onServicesDiscovered()` unconditionally subscribed to Battery and registered sensors.
4. **Preservation of Core Invariants**: Preserves `ATT-10425` per-GATT `configureServices(gatt)` & idempotency, `MyBTLEDeviceLifecycleTest` TC-2 null-GATT safety, `REQ-TRK-093.4` synchronous pause/resume, `REQ-CON-051` `mSearchTimeoutRunnable` `CONNECTED_TO_GATT` abort, `REQ-CON-062` DIS backfill, `REQ-SET-123` passive workout upgrade post-service-match, `REQ-CON-070` ANT+ isolation, and `InterfaceSignatureDriftContractTest` ABI.

---

## 4. Scope Bounding & Complexity Assessment (`ATT-1250`, `REQ-PRO-029`)
* **In Scope (`2 SP`, `tier-a`, no split needed)**: (1) `BleGattServiceValidator.kt` target service + measurement characteristic validation across all 7 BLE `DeviceType`s (incl. Radar V1/V2); (2) `MyBTLEDevice.java` pre-validation in `onServicesDiscovered()` & `readNextCharacteristic()`, synchronous mismatch teardown + `mRejectedMismatchGatt` late-disconnect suppression, deferred `mHasConnectedInSession`/`notifyStopSearching(true)` post-validation, `discoverServices() == false` & discovery timeout guard; (3) targeted unit tests & SWE.3 `my_btle_device.md` sync.
* **Out of Scope**: `BTSearchForNewDevicesEngine` (already filters services per `REQ-CON-068`), `PolarOnlineStreamingBridge`, UI/strings (`0` strings), SQLite schema, ANT+ devices.

---

## Change-Request Impact Analysis
* **Affected Requirements**: Reserves new `[Planned]` `REQ-CON-*` & `TST-CON-*` in `docs/requirements/req_tracking_cockpit_part3.md` / `docs/tests/tst_tracking_cockpit_part2.md`, refining `REQ-CON-012`, `REQ-CON-051`, `REQ-CON-071`, and `REQ-SET-123`. **SYS.2/SYS.3 Impact (`REQ-PRO-131.4`)**: Zero new hardware profiles, manifest permissions, or external APIs; traces symmetrically to `SYSREQ-TRK-001` & `SYSREQ-TRK-002` in `sysreq_live_tracking.md` and `system_software_traceability.md`.
* **Affected Architecture Elements**: `BleGattServiceValidator.kt` (new), `MyBTLEDevice.java`; SWE.3 living doc `docs/architecture/detailed_design/my_btle_device.md`.
* **Verification Impact & Test Surface**: New `@Tst` tests in `BleGattServiceValidatorTest` and `MyBTLEDeviceLifecycleTest` + `BLEReconnectRobustnessTest`; alignment & full regression across `MyBTLEDeviceAddressAndSearchTest`, `BluetoothAdapterStateMonitorTest`, `BTLERadarDeviceTest`, `BTLEHeartRateDeviceTest`, `BleDisReconnectBackfillHelperTest`, `DeviceManagerSearchQueueTest`, and governance contract suites.
* **Risk Assessment & Invariants**: **HIGH (`tier-a`)** — BLE GATT Binder/Main-Looper concurrency, `mGattLock` discipline (`0` Binder IPC under lock), `MyBTLEDevice.java <= 1,500` LoC ratchet, `0` new PMD/Detekt violations, and strict Gate 3 Code Lock (`Rule 4.1`).
