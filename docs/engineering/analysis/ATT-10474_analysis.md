# Stage 1: Problem Domain & Root Cause Analysis - ATT-10474: Prevent ANT+ Sensor Crash from Non-Looper DB Executor Thread

**Ticket**: `ATT-10474` (`2 SP`, `Bug`, `tier-a`, `severity-critical`) | **Parent Epic**: `ATT-5910` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-12_01_Früh` | **Branch**: `feature/ATT-10474` (base `sprint/2026-12-12_01_Früh`) | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-12

---

## 1. Problem Domain, Root Cause Analysis & Codebase Audit
* **Observed Production Crash (Pixel 10, `com.atrainingtracker.debug`, 2026-12-12)**: Discovering/auto-pairing an ANT+ Run Pod (or starting paired search for any `MyANTDevice` subclass: Run Pod, HRM, Bike Speed, Bike Cadence, Bike Speed & Cadence, Bike Power, Environment) crashes fatally on `Thread[DeviceManager-DB-IO]`:
  `java.lang.RuntimeException: Can't create handler inside thread Thread[DeviceManager-DB-IO,5,main] that has not called Looper.prepare()` at `android.os.Handler.<init>` <- `AntPluginPcc$RequestAccessResultHandler.<init>` <- `AntPlusStrideSdmPcc.requestAccess` <- `ANTRunSpeedDevice.requestAccess(ANTRunSpeedDevice.java:93)` <- `MyANTDevice.startSearching(MyANTDevice.java:103)` <- `DeviceManager.searchForNextRemoteDevice(DeviceManager.java:951)` <- `DeviceManager.pairingChanged(DeviceManager.java:873)`.
* **Regression Origin (`ATT-10115`, commit `f4fb4f32`)**: `ATT-10115` moved synchronous `DeviceManager` SQLite I/O onto a plain `Executors.newSingleThreadExecutor` daemon (`DeviceManager-DB-IO`, no Android `Looper`) and bounced smartphone location-device creation back to Main via `runOnMainExecutor(...)`, but left `searchForNextRemoteDevice()` calling `deviceToStart.startSearching()` directly on `DeviceManager-DB-IO`. Inside `antpluginlib_3-9-0`, every `AntPlus*Pcc.requestAccess(...)` constructs `AntPluginPcc$RequestAccessResultHandler` using the no-arg `Handler()` constructor, throwing whenever `Looper.myLooper() == null`.
* **All 5 `runOnDbExecutor(...)` Call Paths Reaching `searchForNextRemoteDevice()` (`DeviceManager.java`)**:
  1. `pairingChanged(long, boolean)` (`:847-878`): auto-pair on discovery & manual pair toggle (`:873`), plus unpair of currently searching device via `removeAndStopRemoteDevice()` (`:856 -> :1319`).
  2. `startSearchForPairedDevices()` / `executeStartSearchForPairedDevicesOnDbThread()` (`:973-1017`, also invoked from constructor `:446-448` when `startSearchWhenAppStarts()` is enabled) -> `:1016`.
  3. `polarLiveImuChanged()` (`:1257-1280` -> `removeAndStopRemoteDevice` `:1275 -> :1319`) and `onLiveImuTeardownComplete()` (`:1282-1295 -> :1289`).
  4. `requeueStrandedNewlyFoundDevices()` (`:1615-1659 -> :1656`).
  5. Main-thread callers (`mSearchingStoppedForOneReceiver`:170, `DeviceSearchPeriodicRetryCoordinator` callback `:161`, `onBluetoothAdapterTurnedOff`:484) also invoke `searchForNextRemoteDevice()` and remain safe under `runOnMainExecutor(...)`.

---

## 2. Independent Peer Review & Verification (4-Augen-Prinzip)
* **Sibling Device & Search Engine Audit (No-Arg `Handler()` / Off-Looper `requestAccess()`)**:
  * `MyBTLEDevice.java:725`, `BTSearchForNewDevicesEngine.java:340`, `ANTBikeRadarDevice.kt:125`, `AntChannelHelper.kt:171` (used by `ANTBikeLightDevice.kt`), `PolarStreamingLifecycleCoordinator.kt:136`, and `DeviceSearchPeriodicRetryCoordinator.kt:58` all bind explicitly to `Looper.getMainLooper()`; `SpeedAndLocationDevice.java:136,450` uses a prepared `HandlerThread` looper; `BleScanCoordinator.kt` allocates zero `Handler`s.
  * `ANTBikeSpeedAndCadenceDevice.java:133` calls `AntPlusBikeCadencePcc.requestAccess(...)` inside `setSpecificPcc()` <- `MyResultReceiver.onResultReceived()`, which `AntPluginPcc` delivers on the Looper that invoked `MyANTDevice.startSearching()` -> guaranteed on Main Looper once `startSearching()` runs on Main Looper.
  * `ANTSearchForNewDevicesEngineMultiDeviceSearch` (`MyANTAsyncSearchDevice.java:83`) starts from `mStartSearchingForNewDevicesReceiver` (Main Looper), so `MultiDeviceSearch` callbacks and `MyANTAsyncSearchDevice` construction execute on Main Looper.
* **Off-Main SQLite Warmup Finding (`REQ-SET-147.1`)**: `MyRemoteDevice.notifyStartSearching()` (`MyRemoteDevice.java:84,154`) calls `addSearchDetails()` -> `MyDevice.getName()` (`MyDevice.java:122-131`), which queries `mDevicesDatabaseManager.getDeviceName(getDeviceId())` when `mCachedDeviceName == null`. Calling `deviceToStart.getName()` in `searchForNextRemoteDevice()` **before** `runOnMainExecutor(...)` warms `mCachedDeviceName` on `DeviceManager-DB-IO`, preventing Main-thread SQLite regression when `startSearching()` moves to Main.
* **Shutdown/Unpair Race Window**: Between claiming `cMyRemoteDeviceCurrentlySearchingFor = deviceToStart` on `DeviceManager-DB-IO` and running the posted lambda on `mMainExecutor`, `shutDown()`, `removeAndStopRemoteDevice(deviceId)`, or `onBluetoothAdapterTurnedOff()` can clear or replace `cMyRemoteDeviceCurrentlySearchingFor`. Re-checking `mIsShutDown || cMyRemoteDeviceCurrentlySearchingFor != deviceToStart` inside `synchronized (mSearchQueue)` (and releasing the lock before calling `deviceToStart.startSearching()`) closes this race without violating `TST-CON-071.3` (`Thread.holdsLock(mSearchQueue) == false`).
* **LoC & Static Analysis Ceilings**: `DeviceManager.java` is `1,682 / 1,708` LoC (`26` LoC headroom; `ArchitectureConformanceContractTest` monolith baseline); `MyANTDevice.java` is `491 / 1,500` LoC (plan target `<= 495` LoC); both files have `0` entries in `app/pmd-baseline.xml`.

---

## 3. Scope Grounding, Non-Goals & Complexity Audit
* **In-Scope**: (1) `DeviceManager.searchForNextRemoteDevice()` cache warmup + guarded `runOnMainExecutor(...)` dispatch; (2) defense-in-depth non-Looper Main-Looper bounce in `MyANTDevice.startSearching()`; (3) unit/Robolectric regression tests for AC 1–4; (4) `docs/architecture/detailed_design/banal_service.md` SWE.3 sync (`REQ-PRO-114`).
* **Out-of-Scope / Non-Goals**: Refactoring `ANTBikeRadarDevice`, `MyBTLEDevice`, `MyANTAsyncSearchDevice`, or `DevicesDatabaseManager`; UI/string changes (`0` `strings.xml` edits).
* **Sizing & Risk Tier**: `2 SP` confirmed (`<= 5 SP` Fibonacci ceiling); **`tier-a`** (`severity-critical` ANT+ sensor / concurrency crash) confirmed per Rule 8.3 (Code Lock until Gate 3 PASS).

---

## 4. Chesterton's Fence & Preserved System Invariants
* **Requirement Archaeology**: Net-new `REQ-CON-*` IDs will be reserved in `docs/requirements/req_tracking_cockpit_part3.md` (zero existing requirements weakened or relaxed; Chesterton's Fence exempt per `stage2-req-test-spec`).
* **Preserved Invariants**: `REQ-SET-147.1` (zero Main-Thread SQLite in `DeviceManager` startup/pairing/search; `BanalServiceOffMainDbTest`); `REQ-CON-020.4` (`releaseAccess()` prior to `requestAccess()`); `REQ-CON-070` / `TST-CON-071.3` (`startSearching()` invoked strictly outside `synchronized (mSearchQueue)`); `REQ-CON-073.3` (single `SEARCHING_STOPPED_FOR_ONE` broadcast & post-shutdown late-PCC release); plain-JVM/Robolectric inline execution when Main Looper is unavailable or already active (`coding_standards.md §5.5`).

---

## 5. Change-Request Impact Analysis (`REQ-PRO-064` / ASPICE `SUP.10`)
* **Affected Requirements & `SYS.2`/`SYS.3` Impact**: Net-new `REQ-CON-*` / `TST-CON-*` in `req_tracking_cockpit_part3.md` / `tst_tracking_cockpit_part2.md`; refines `SYSREQ-TRK-001` (ANT+/BLE sensor acquisition) and `REQ-SET-147.1`. **SYS.2/SYS.3 Impact**: Traceability row updates in `docs/system/sysreq_live_tracking.md` and `docs/system/system_software_traceability.md`; zero changes to external ANT+/BLE RF protocols, hardware HALs, or `SYS-EL-*`/`SYS-IF-*` boundaries.
* **Affected Architecture Elements**: `DeviceManager.java` (`searchForNextRemoteDevice()`), `MyANTDevice.java` (`startSearching()`), and living SWE.3 doc `docs/architecture/detailed_design/banal_service.md`.
* **Verification Impact & Test Surface**: Targeted JVM + Robolectric tests in `BanalServiceOffMainDbTest`, `DeviceManagerSearchQueueTest`, `DeviceManagerDiscoveryTest`, `DeviceManagerTeardownTest`, `ANTDeviceLifecycleTest`, `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`, plus `:app:pmdMain` and emulator sanity verification.
* **Risk Assessment & Invariants**: **HIGH (`tier-a`)** — concurrency race between `DeviceManager-DB-IO` claim, Main Looper dispatch, and `shutDown()`/`removeAndStopRemoteDevice()`. Mitigated by identity-checked `synchronized (mSearchQueue)` re-validation, `MyANTDevice.mIsShutDown` double-check, defense-in-depth off-Looper guard, and Gate 3 + Stage 6 Claude Cold Review.
