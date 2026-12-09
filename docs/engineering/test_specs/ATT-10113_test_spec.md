# Stage 2: Requirement & Test Specification - ATT-10113: Polar GATT & ACC Concurrency Hardening

**Ticket**: `ATT-10113` (`3 SP`, `Bug`, `tier-a`, `severity-major`) | **Parent Epic**: `ATT-5910` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-08_03_Nacht` | **Branch**: `feature/ATT-10113` (base `sprint/2026-12-08_03_Nacht`)  
**Requirement Mapping**: `REQ-SET-144` (`REQ-SET-144.1`–`.4`) | **Test Spec ID**: `TST-SET-145` (`TST-SET-145.1`–`.4`)  
**Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-09

---

## 1. Requirement Specification (`REQ-SET-144`)

### 1.1 Attributes
* **Priority**: High | **Type**: Functional | **Verification Method**: Unit, Integration
* **Implementation**: `PolarOfflineGattCoordinator.kt`, `PolarOnlineStreamingBridge.kt`, `my_btle_device.md`
* **Localization Parity**: `N/A - 0 string changes` (`0` edits to `res/values*/strings*.xml`)

### 1.2 Normative Clauses
1. **Serialized Dynamic Sensor & RR State Lifecycle (`REQ-SET-144.1`, `G-02`)**:
   * `PolarOnlineStreamingBridge` **SHALL** unify dynamic sensor registration/unregistration and RR state (`mRrIntervalSensor`, `mCadenceSensor`, `mStridesSensor`, `mVerticalOscillationSensor`, `mGroundContactTimeSensor` — all `@Volatile` — plus `stridesSensorRegistered`, `@Volatile sensorsDetached`, `lastBeatTimestampMs`, `lastNormalRrMs`, and `packetCounter`) under `sensorStateLock` (replacing `stridesSensorLock`).
   * `unregisterSensors()` **SHALL** atomically set `sensorsDetached = true`, deactivate/unregister/null all dynamic sensors (retaining `mStridesSensor` across intra-workout reconnects unless `clearStridesInstance || isShutDown` per `REQ-FIL-038`), and reset `lastBeatTimestampMs`/`lastNormalRrMs`/`packetCounter` inside `sensorStateLock`, and **ONLY AFTER** releasing `sensorStateLock` invoke `perDeviceHrvController.onDisconnect()`, `cadenceEstimatorLock` reset, `ppiStreamProcessor.reset()`, and `super.unregisterSensors()`. `registerSensors()` **SHALL** clear `sensorsDetached = false` inside `sensorStateLock` strictly when `!isShutDown.get()` and invoke `super.registerSensors()` strictly **outside** `sensorStateLock`.
   * `dispatchRrSamples()`, `processPpiData()` (both at entry and inside `sensorStateLock`), `dispatchRrBeat()` (pre-check + post-`onRrBeat` Dekker re-check calling `perDeviceHrvController.onDisconnect()` if detached), and `syncCadenceSensorRegistration()` (evaluating `isVeritySense` outside `sensorStateLock`) **MUST** gate on `!isShutDown.get() && !sensorsDetached` so zero dynamic or 4-sensor `HRV_*` ghosts leak into `MySensorManager`, **MUST NOT** invoke `notifySensorsChanged()` or listener callbacks under `sensorStateLock`, and **SHALL** preserve pre-disconnect direct unit-test calls (`sensorsDetached` initially `false`).
2. **Alias-Aware `ACC` Mutex, Atomic Alias Merging & Multiplexer Isolation (`REQ-SET-144.2`, `G-03`)**:
   * `PolarOfflineGattCoordinator` **SHALL** guard all `deviceAliases` reads/writes (`registerDeviceAliases`, `matchesDeviceIdentifier`, `collectAliasClosure`, `resetForTesting`) under a strictly leaf-only `aliasLock`, storing atomically swapped immutable equivalence-class sets so concurrent `(A, B)` + `(B, C)` merges always produce symmetric `{A, B, C}`.
   * `tryAcquireAccChannel()`, `releaseAccChannel()`, `getAccChannelOwner()`, `forceDisconnectDevice()`, and `resetForTesting()` **SHALL** synchronize `activeAccOwners` under `accLock` (`accLock -> aliasLock`), checking/releasing across `collectAliasClosure(polarId)` (`MAC <-> 8-hex`, including late-registered aliases) and returning `false`/`null` on blank IDs (`REQ-SET-112.3`).
   * Every `multiplexerCallback` method **SHALL** isolate per-listener invocations in `try/catch` (logging `Exception` via `Log.w`, rethrowing fatal JVM `Error`s) so one throwing callback never starves sibling sensors, `connectWithinTimeout()`, or `awaitFeaturesReady()`.
3. **Atomic `acquirePolarApi` Callback Wiring & `releasePolarApi` Cleanup (`REQ-SET-144.3`, `CON-07`)**:
   * `acquirePolarApi()` **SHALL** execute `bleLoggerDisabler` and `created.setApiCallback(multiplexerCallback)` inside `synchronized(apiLock)` strictly before publishing `sharedApi = created` and `activeLeaseCount = 1` (catching non-fatal `Exception`s via `Log.w` and rethrowing fatal JVM `Error`s so `sharedApi` stays `null`).
   * `releasePolarApi()` **SHALL** clear `connectedDeviceIds`, `connectingDeviceIds`, and `batteryCache` inside `synchronized(apiLock)` atomically with `sharedApi = null` on `1 -> 0` lease release, while invoking `apiToShutdown.shutDown()` outside `apiLock`.
4. **Paired-Only `findEnabledPolarDevice()`, Acyclic Lock DAG & LoC Ceilings (`REQ-SET-144.4`, `G-17`)**:
   * `buildTargetIfEnabled()` **SHALL** require `db.isPaired(deviceId)` before returning a `PolarTargetDevice`, excluding unpaired Polar rows while preserving `DeviceManager == null` fallback (`REQ-SET-118.4`) and leaving `findMacAddressForPolarId()` unchanged.
   * Polar concurrency **MUST** obey the strict 5-level acyclic lock DAG (`gattActionLock (1) -> apiLock (2) -> {OneShotTimer.lock, slotLock, PerDeviceHrvController.publishLock (-> lock), sensorStateLock, reconnectLock, searchTimeoutLock, cadenceEstimatorLock} (3) -> {accLock, offlineYieldLock, scanLock, quotaLock, MyDevice(this)} (4) -> {aliasLock, MySensorManager(this)} (5)`); `PolarOfflineGattCoordinator.kt <= 1,490` LoC and `PolarOnlineStreamingBridge.kt <= 1,496` LoC (`<= 1,500` cap).

---

## 2. Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Refines `REQ-SET-112.3`, `REQ-SET-118.2`/`.3`/`.4`, and `REQ-SET-129.1` in `docs/requirements/req_settings_profiles.md`.
2. **Historical Origin & Commit Trace**: `f4bef44c` (`ATT-8016`), `34b78941` (`ATT-8690`), `ATT-9612`, `ATT-10006`.
3. **Root Reason for Existing Formulation**: Single-key `activeAccOwners` predated alias closures; `setApiCallback` was placed outside `apiLock` defensively; `isPaired` was omitted when adding unworn-HRM gating; `stridesSensorLock` targeted only `mStridesSensor`.
4. **Preservation of Core Invariants**: 8-feature `ALL_POLAR_FEATURES` singleton, zero `api.cleanup()`, `apiOverride`/`apiFactory` seams, pre-activated `mStridesSensor` across intra-workout reconnects (`REQ-FIL-038`), `gattActionLock` yield quiescence (`REQ-SET-129.1`), `DeviceManager == null` fallback, and zero DB/UI/string edits remain 100% preserved.

---

## 3. Acceptance Criteria (Given-When-Then)
* **AC-1 (Alias-Aware ACC Mutex)**: *Given* `MAC <-> 8-hex` aliases registered before or after initial acquire, *When* `ONLINE` acquires via MAC and `OFFLINE` attempts acquire via 8-hex ID, *Then* `OFFLINE` returns `false`, `getAccChannelOwner` returns `ONLINE` for both, and `releaseAccChannel` on either alias frees both.
* **AC-2 (Atomic Aliases, Multiplexer Isolation & Lease Atomicity)**: *Given* concurrent `(A,B)`/`(B,C)` alias merges, a throwing listener ahead of a sibling/transient listener, and concurrent `acquirePolarApi`/`releasePolarApi` calls, *Then* alias sets are symmetric (`A <-> C`), sibling/`connectWithinTimeout` still receive events, `setApiCallback` precedes `sharedApi` visibility, and `1 -> 0` release never wipes a newly acquired session's state.
* **AC-3 (Paired-Only Offline Target & Ghost-Free Dynamic Sensors)**: *Given* an unpaired offline-enabled Polar row, *When* `findEnabledPolarDevice()` runs, *Then* it returns `null`; *Given* `PolarOnlineStreamingBridge` streaming/sync threads racing `deviceDisconnected()`/`shutDown()`, *Then* `0` ghost dynamic sensors leak into `MySensorManager` and RR counters reset cleanly.

---

## 4. Unit Test Matrix & Traceability (`TST-SET-145`)
| Test Case | Scenario & Concrete Assertions | Target Test Suite(s) | Requirement | Status |
| :--- | :--- | :--- | :---: | :---: |
| `TST-SET-145.1` | Multi-threaded race between `processHrData`/`processPpiData` (clean & artifact)/`processAccData`/`syncCadenceSensorRegistration` and `deviceDisconnected`/`unregisterSensors`/`shutDown`: `0` ghost dynamic OR `HRV_*` (`HRV_RMSSD`, `HRV_DFA_A1`, `HRV_ARTIFACT_RATE`, `HRV_SDNN`) sensors in `MySensorManager`, clean RR reset, reconnect re-enables registration, direct pre-disconnect calls & `mStridesSensor` continuity preserved | `PolarOnlineStreamingBridgeTest` | `REQ-SET-144.1` | Planned |
| `TST-SET-145.2` | Alias-closure `tryAcquireAccChannel`/`releaseAccChannel`/`getAccChannelOwner` (pre-registered & late-registered aliases, blank IDs, wrong-owner release); concurrent multi-thread `registerDeviceAliases` transitive symmetry; throwing listener #1 isolated from sibling sensor, `connectWithinTimeout`, and `awaitFeaturesReady` | `PolarOfflineGattCoordinatorCoexistenceTest` | `REQ-SET-144.2` | Planned |
| `TST-SET-145.3` | Barrier-synchronized `acquirePolarApi` proves `setApiCallback` completes before thread #2 observes `sharedApi`, sync `blePowerStateChanged` is deadlock-free, and fatal `Error` in `setApiCallback`/`bleLoggerDisabler` propagates leaving `sharedApi == null`; barrier inside `api1.shutDown()` proves `releasePolarApi` `1->0` clears maps inside `apiLock` without wiping newly acquired `api2` `connectedDeviceIds`/`batteryCache` | `PolarOfflineGattCoordinatorCoexistenceTest` | `REQ-SET-144.3` | Planned |
| `TST-SET-145.4` | `findEnabledPolarDevice()` excludes unpaired Polar H10/Verity Sense rows (`isPaired=false`, offline enabled), resolves paired rows, preserves `DeviceManager == null` fallback, syncs relaxed `isPaired` stubs in H10/Verity controller tests; LoC/Detekt/Architecture/Interface/DetailedDesign & governance contracts 100% PASS | `PolarOfflineGattCoordinatorCoexistenceTest`, `PolarH10OfflineControllerTest`, `PolarVeritySenseOfflineControllerTest`, Contracts | `REQ-SET-144.4` | Planned |
