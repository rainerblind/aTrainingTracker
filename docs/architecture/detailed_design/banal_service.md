# Detailed Design: BANALService & DeviceManager (ASPICE SWE.3)

**Document ID**: `DOC-ARC-DD-BANAL`  
**Version**: 1.0.16  
**Status**: Reviewed  
**Approver**: Pending PO Sign-Off  

**Units**: `BANALService` (`app/src/main/java/com/atrainingtracker/banalservice/BANALService.java`, 1,199 LOC), `DeviceManager` (`app/src/main/java/com/atrainingtracker/banalservice/devices/DeviceManager.java`, 1,695 LOC), `MySensorManager` (`MySensorManager.java`, 733 LOC), `ProxySensor` (`ProxySensor.java`, 196 LOC), `FilterManager` (`FilterManager.kt`, 387 LOC), `MyDevice` (`MyDevice.java`, 301 LOC), `MyRemoteDevice` (`MyRemoteDevice.java`, 186 LOC), `MyANTDevice` (`MyANTDevice.java`, 459 LOC), `ClockDevice` (`ClockDevice.java`), `DeviceSearchPeriodicRetryCoordinator` (`DeviceSearchPeriodicRetryCoordinator.kt`)  
**Collaborators**: `SportTypesRepository`, `BANALServiceComm`, `PrimaryHrSensorArbitrator`, `ClockTickSnapshot`, `ClockTickListener`, `SensorReconnectBackoffPolicy`, `KinematicSportTypeDiscriminator`, `MovingSpeedSummary`, `MultisportTransitionDetector`, `MultisportTransitionBridge`, `VehicleDrivingDetector`, `VehicleDrivingBridge`  
**SWE.2 Alignment**: `docs/architecture.md` §3.2, §4.2, §4.7, §4.8, §4.9 (`IF-SWE-03`, `IF-SWE-04`)  
**Requirement Trace**: `REQ-PRO-114.1`, `REQ-ARC-008.2`, `REQ-SEN-021`, `REQ-TRK-024`, `REQ-TRK-055`, `REQ-TRK-077`, `REQ-TRK-099`, `REQ-CON-051`, `REQ-FIL-029`, `REQ-CON-052`, `REQ-FIL-030`, `REQ-CON-054`, `REQ-FIL-046`, `REQ-FIL-059`, `REQ-CON-065`

---

## 1. Composite State Model
`BANALService` defines **no** standalone `SearchingState` enum. Instead, service lifecycle, sensor arbitration, and peripheral discovery state are partitioned cleanly across:
1. **Service Singleton Lifecycle (`BANALService`)**:
   - Static references (`cServiceContext`, `cServiceInstance`, `cSensorManager`, `cDeviceManager`, `cFilterManager`): populated in `onCreate()` (keeping `cServiceContext = getApplicationContext()` leak-free while `cServiceInstance = this` backs `getActiveBSportType()`), queried statically or via `BANALServiceComm` binder, and explicitly nullified in `onDestroy()`.
   - Sport & Indoor State: `mUserSelectedSportTypeId`, `mUserSelectedBSportType` (volatile cache resolved once in `setUserSelectedSportTypeId()` before publishing `mHaveUserSelectedSportType = true` so 100-Hz IMU reads perform zero SQLite lookups), `mHaveUserSelectedSportType`, volatile Tier 3 `mInferredBSportType` & `mMovingSpeedSummary` (`setInferredSportTelemetry()`, cleared via `mResetAccumulatorsReceiver` on `RESET_ACCUMULATORS_INTENT` without touching user selection, and on `onDestroy()`), `mIsIndoorMode`, `mActivityTypeMax`; `getAuthoritativeBSportType()` / `getAuthoritativeActiveBSportType()` return strictly Tier 1 (`mHaveUserSelectedSportType`) > Tier 2 (`cDeviceManager.getSportType()`) so `PhoneCarriageClassifier` never receives circular kinematic hints, whereas `getBSportType()` / `getActiveBSportType()` / unified `getSportTypeId()` / `getSportTypeId(avgSpd)` enforce full 4-tier precedence (`User > Hardware > Kinematic > UNKNOWN`).
2. **Paired Peripheral Search State Machine (`DeviceManager` + `MyRemoteDevice` + `MyANTDevice`)**:
   - `BANALService.isSearching()` delegates directly to `DeviceManager.isSearchingForARemoteDevice()`, which checks `cMyRemoteDeviceCurrentlySearchingFor != null`.
   - Queue & Retry State (`DeviceManager` synchronized on `mSearchQueue`): `mSearchQueue` (`Deque<MyRemoteDevice>`), `cMyRemoteDeviceCurrentlySearchingFor` (`static volatile MyRemoteDevice`), `mMyRemoteDeviceTries` (`Map<MyRemoteDevice, Integer>`), and per-device flag `MyRemoteDevice.mSearching`.
   - Shared Device Hierarchy (`MyDevice` -> `MyRemoteDevice`): `MyDevice` holds `mSensorMap`, `mMySensorManager`, `mDevicesDatabaseManager`, `mDeviceId`, and `registerSensors()` / `unregisterSensors()` / `shutDown()`. `MyRemoteDevice` adds `getProtocol()`, `startSearching()`, `isReceivingData()`, `mCalibrationFactor`, `hasConnectedInSession()`, `resetSessionConnectionState()`, and `shouldKeepAliveOnSearchTimeout()`.
   - ANT+ Driver Abstraction (`MyANTDevice`): wraps `ANT-Android-SDKs` `AntPluginPcc` (`mAntDeviceNumber`, `pccReleaseHandle`, `mDeviceState` `DeviceState`, `requestAccess()`, `releaseAccess()`, `onDeviceStateChangeHandler()`, `MyDeviceStateChangeReceiver`, `MyResultReceiver`), releasing prior `PccReleaseHandle` before `requestAccess()` to eliminate `DEVICE_ALREADY_IN_USE`.
   - New-Device Discovery Engines (`DeviceManager`): `mAntAsyncSearchEngine` and `mBTSearchForNewDevicesEngine` (exposed via `isSearchingForNewRemoteDevices()`, `getNewRemoteDeviceTypeCurrentlySearchingFor()`).
3. **`ProxySensor` Pass-Through & `FilterManager` Separation**:
   - `ProxySensor<T>` (`ProxySensor.java`, `196` LoC) is a **pure pass-through source-delegating proxy** (`mSourceSensor`, `mSourceLock`, `MAX_LISTENER_ATTACH_RETRIES = 4`, `getSourceSensor()`, `getBestSensor()`, `setSourceSensor()`, `isAccumulatorBacked()`) with **zero** internal smoothing or packet-timeout timers.
   - `MySensorManager` (`registerSensor()`, `unregisterSensor()`, `setBestSensorForProxySensor()`, `reevaluatePrimaryHrSensor()`) evaluates priority arrays + `PrimaryHrSensorArbitrator` and updates `ProxySensor#setSourceSensor()` strictly outside `synchronized (this)`.
   - `FilterManager` (`myFilterMap`, `mMapFilter2Sensor`, `mAccumulatorFilters`, `mRequiredButNotAvailableFilters`, `createFilter()`, `resolveSensor()`, `resetAllFilters()`) subscribes `MyFilter` instances (`InstantaneousFilter`, `ExponentialSmoothingFilter`, `TimedMovingAverageFilter`, `NumberedMovingAverageFilter`, `AverageFilter`, `MaxValueFilter`) downstream and unwraps `ProxySensor#getBestSensor()` before `MyAccumulatorSensor` checks.

---

## 2. Dynamic State Machine (`stateDiagram-v2`)

### 2.1 Service Lifecycle & Paired Device Search State Machine

```mermaid
stateDiagram-v2
    [*] --> UNBOUND: Service not created
    UNBOUND --> BOUND_IDLE: onCreate() initializes cSensorManager, cDeviceManager, cFilterManager + onBind(BANALServiceComm)
    BOUND_IDLE --> SEARCH_QUEUE_ACTIVE: startSearchForPairedDevices() / REQUEST_START_SEARCH_FOR_PAIRED_DEVICES
    SEARCH_QUEUE_ACTIVE --> SEARCHING_DEVICE: searchForNextRemoteDevice() polls next & calls next.startSearching()
    SEARCHING_DEVICE --> SEARCH_QUEUE_ACTIVE: SEARCHING_STOPPED_FOR_ONE_INTENT (success=true)
    SEARCHING_DEVICE --> RETRY_REQUEUED: SEARCHING_STOPPED_FOR_ONE_INTENT (success=false, tries > 1 -> mSearchQueue.addLast)
    RETRY_REQUEUED --> SEARCH_QUEUE_ACTIVE: searchForNextRemoteDevice()
    SEARCHING_DEVICE --> DEVICE_DROPPED: SEARCHING_STOPPED_FOR_ONE_INTENT (success=false, tries <= 1, !shouldKeepAliveOnSearchTimeout -> shutDown + remove)
    DEVICE_DROPPED --> SEARCH_QUEUE_ACTIVE: searchForNextRemoteDevice()
    SEARCHING_DEVICE --> SEARCH_QUEUE_ACTIVE: SEARCHING_STOPPED_FOR_ONE_INTENT (success=false, tries <= 1, shouldKeepAliveOnSearchTimeout -> keep in mMyRemoteDevices)
    SEARCH_QUEUE_ACTIVE --> BOUND_IDLE: mSearchQueue empty -> cMyRemoteDeviceCurrentlySearchingFor=null -> SEARCHING_FINISHED_FOR_ALL_INTENT
    BOUND_IDLE --> NEW_DEVICE_SCANNING: startSearchForNewRemoteDevices(protocol, deviceType)
    NEW_DEVICE_SCANNING --> BOUND_IDLE: stopSearchForNewRemoteDevices()
    BOUND_IDLE --> DESTROYED: onDestroy() shuts down DeviceManager, MySensorManager, FilterManager & nullifies statics
    SEARCH_QUEUE_ACTIVE --> DESTROYED: onDestroy()
    NEW_DEVICE_SCANNING --> DESTROYED: onDestroy()
    DESTROYED --> [*]
```

---

## 3. Events, Guards & Transitions

| Trigger / Event | Pre-State & Guard | Transition / Side Effect | Target State |
| :--- | :--- | :--- | :--- |
| `onCreate()` | Service starting | Initialize `cServiceContext` (`getApplicationContext()`), `cServiceInstance` (`this`), `cSensorManager`, `cDeviceManager`, `cFilterManager`; apply indoor mode; create virtual devices (`createVerticalSpeedAndSlopeDevice`, `createCyclingPowerMetricsDevice`, `createHrvMetricsDevice`); register `mStartSearchForPairedDevices` and `mNewLapReceiver` | `BOUND_IDLE` |
| `startSearchForPairedDevices()` | `!isSearchingForARemoteDevice()` | Populate paired ANT+/BLE devices into `mSearchQueue` (clamped to `MAX_FREE_PAIRED_DEVICES` on Free tier); seed `mMyRemoteDeviceTries`; broadcast `SEARCHING_STARTED_FOR_ALL_INTENT`; call `searchForNextRemoteDevice()` | `SEARCH_QUEUE_ACTIVE` |
| `searchForNextRemoteDevice()` | `next == null` | Set `cMyRemoteDeviceCurrentlySearchingFor = null`; broadcast `SEARCHING_FINISHED_FOR_ALL_INTENT` | `BOUND_IDLE` |
| `searchForNextRemoteDevice()` | `next != null && !next.isSearching() && !next.isReceivingData()` and sport filter matches | Set `cMyRemoteDeviceCurrentlySearchingFor = next`; call `next.startSearching()` (which invokes `MyRemoteDevice.notifyStartSearching()` -> `SEARCHING_STARTED_FOR_ONE_INTENT` and ends via `notifyStopSearching(success)` -> `SEARCHING_STOPPED_FOR_ONE_INTENT`) | `SEARCHING_DEVICE` |
| `mSearchingStoppedForOneReceiver.onReceive` | `current != null && current.getDeviceId() == deviceID` | Clear `cMyRemoteDeviceCurrentlySearchingFor = null`; delegate to `getPeriodicRetryCoordinator().handleSearchStoppedForCurrentDevice(...)` (on `success=true` reset periodic backoff; on `!success && current.shouldKeepAliveOnSearchTimeout()` remove `deviceTries` without re-enqueueing; on `!success && tries <= 1` give up immediately via `shutDown()` + removal when `!current.hasConnectedInSession()`, or schedule extended `min(32s, cap)->64s->120s` periodic re-search strictly for previously connected MIA sensors when enabled; on `!success && tries > 1` decrement tries & `mSearchQueue.addLast(current)`); call `searchForNextRemoteDevice()` | `SEARCH_QUEUE_ACTIVE` |
| `mTrackingStateChangedReceiver.onReceive` (`TRACKING_STATE_CHANGED`) | Any `TrackingMode` transition | Unconditionally call `getPeriodicRetryCoordinator().onTrackingModeChanged(mode, mMyRemoteDevices)` (eagerly instantiated in `DeviceManager` constructor) so `TRACKING|PAUSED -> READY|IDLE` cancels pending retries and calls `resetSessionConnectionState()` strictly on disconnected (`!isReceivingData()`) devices outside `lock` while preserving live connected sensors; if `READY`/`IDLE`, invoke `startSearchForPairedDevices()` | `SEARCH_QUEUE_ACTIVE` / Unchanged |
| `mNewLapReceiver.onReceive` (`REQUEST_NEW_LAP`) | Active service | Read `LAP_NR`, `TIME_LAP`, `DISTANCE_m_LAP`, compute `lapSpeed`, forward `deviceManager.newLap()`, broadcast `LAP_SUMMARY` (optionally trigger `REQUEST_START_SEARCH_FOR_PAIRED_DEVICES`) | Unchanged |
| `setUserSelectedSportTypeId(sportTypeId)` | `BANALServiceComm` call | Resolve `BSportType` once via `SportTypesRepository`, publish `mUserSelectedSportTypeId` & `mUserSelectedBSportType` before `mHaveUserSelectedSportType = true`; `updateIndoorModeForSportType`; broadcast `SPORT_TYPE_CHANGED_BY_USER_INTENT` | Unchanged |
| `mResetAccumulatorsReceiver.onReceive` (`RESET_ACCUMULATORS_INTENT`) | Active service | Clear volatile Tier 3 `mInferredBSportType = UNKNOWN`, `mMovingSpeedSummary = null`, `mVehicleDrivingAlertDismissed = false`, and `mVehicleDrivingDetector.reset()` (`clearInferredSportTelemetry()`) while strictly preserving `mHaveUserSelectedSportType`, `mUserSelectedSportTypeId`, and `mUserSelectedBSportType` | Unchanged |
| `mPolarLiveImuChangedReceiver.onReceive` (`POLAR_LIVE_IMU_CHANGED`) | Paired BLE HRM (`deviceId > 0`, `!mIsShutDown`) | Detach `RrBeatSource`, remove from `mMyRemoteDevices`/`mSearchQueue`, track `mPendingTeardownDeviceIds` (so rapid repeat toggles wait for active teardown), call `shutDown(onTeardownComplete)` on active Polar HRM, and only in `onLiveImuTeardownComplete` invoke `createRemoteDevice(deviceId)` + `searchForNextRemoteDevice()` (`mSdkInt >= TIRAMISU`) | `SEARCH_QUEUE_ACTIVE` |
| `onDestroy()` | Service tearing down | `deviceManager.stopSearchForNewRemoteDevices()`, `deviceManager.shutDown()`, `sensorManager.shutDown()`, `filterManager.shutDown()`; nullify `cDeviceManager`, `cSensorManager`, `cFilterManager`, `cServiceInstance`, `cServiceContext`; `LifecycleUtils.safeUnregisterReceiver` | `DESTROYED` |

---

## 4. Interfaces, Threading & Error Handling

### 4.1 Interfaces (`IF-SWE-03`, `IF-SWE-04`)
| Interface | Direction | Contract / Symbols |
| :--- | :--- | :--- |
| `IF-SWE-03` | `BANALServiceComm` -> `TrackerService` / Repo | Local `Binder` exposing `getBestSensorData(SensorType)`, `getAllSensorData()`, `getAllButBestSensorData()`, `getAvailableSensorTypeSet()`, `getAccumulatedSensorTypeSet()`, `getFilteredSensorData(FilterData)`, `getSourceDeviceId(SensorType)`, `getBSportType()`, `setResolvedBSportType(BSportType)`, `getSportTypeId()`, `getActivityType()`, `setIndoorMode(boolean)`, `addRrBeatListener(RrBeatListener)`, `addClockTickListener(ClockTickListener)` / `removeClockTickListener(ClockTickListener)` |
| `IF-SWE-04` | Hardware HAL -> `DeviceManager` / `MySensorManager` | `MyRemoteDevice` subclasses (`MyBTLEDevice`, ANT+ devices) & location/pressure devices register `MySensor` instances into `MySensorManager`, which arbitrates priority via `ProxySensor` (`SPEED_PRIORITY`, `ALTITUDE_PRIORITY`, `LOCATION_PRIORITY`, `CADENCE_PRIORITY` [`RUN_SPEED > BIKE_CADENCE > BIKE_SPEED_AND_CADENCE > BIKE_POWER > HRM > SPEED_AND_LOCATION_ATT_FUSED`], `STRIDES_PRIORITY` [`RUN_SPEED > HRM > SPEED_AND_LOCATION_ATT_FUSED`]); `SpeedAndLocationDevice_ATTFused` dynamically registers smartphone IMU `CADENCE`/`BSportType.RUN`-gated `STRIDES` via `SmartphoneImuCadenceEstimator`, `ImuCadenceDsp` & `MyAccumulatorSensor` (`addSensorListener` total delivery) while suppressing `BIKE_HANDLEBAR`; `DeviceManager` arbitrates single-primary `RrBeatSource` forwarding (`ECG` > `ANT+` > `PPG`, `5000 ms` stale fallback) |
| Broadcasts | `BANALService` <-> `TrackerService` / UI | Emits `SEARCHING_STARTED_FOR_ALL_INTENT`, `SEARCHING_STARTED_FOR_ONE_INTENT`, `SEARCHING_STOPPED_FOR_ONE_INTENT`, `SEARCHING_FINISHED_FOR_ALL_INTENT`, `LAP_SUMMARY`, `SPORT_TYPE_CHANGED_BY_USER_INTENT`, `MULTISPORT_TRANSITION_INTENT`, `VEHICLE_DRIVING_DETECTED_INTENT` (package-scoped via `VehicleDrivingBridge.toIntent`); receives `REQUEST_START_SEARCH_FOR_PAIRED_DEVICES`, `REQUEST_NEW_LAP`, `RESET_ACCUMULATORS_INTENT` |

### 4.2 Threading & Synchronization
* **Main Looper / Binder Pool**: `onCreate`, `onBind`, `onDestroy`, `BroadcastReceiver` callbacks, and `BANALServiceComm` synchronous read queries.
* **`DeviceManager` Queue Lock (`synchronized (mSearchQueue)`)**: Protects `mSearchQueue`, `cMyRemoteDeviceCurrentlySearchingFor`, and `mMyRemoteDeviceTries` against concurrent search-completion broadcasts and `pairingChanged` mutations.
* **Volatile Static & Sensor State**: `cServiceContext`, `cServiceInstance`, `cDeviceManager`, `cSensorManager`, `cFilterManager`, `mIsIndoorMode`, `mUserSelectedBSportType`, `mHaveUserSelectedSportType`, and `MyRemoteDevice.mSearching` are `volatile` for safe cross-thread reads (zero per-sample SQLite reads on high-rate IMU callbacks).
* **RR Arbitration Lock (`synchronized (mRrArbitrationLock)`)**: Arbitrates a single active primary `RrBeatSource` (`BTLEHeartRateDevice` / H10 ECG > `ANTHeartRateDevice` > `PolarOnlineStreamingBridge.isVeritySense` PPG) with `RR_SOURCE_STALE_TIMEOUT_MS` (`5000 ms`) / disconnect fallback and monotonic `mLastForwardedRrTimestampMs` clamping before forwarding to `mHrvMetricsDevice` and `mRrBeatListeners` (`REQ-TRK-085.1`).
* **Single-Authority 1-Hz Monotonic `ClockDevice` (`mTickStateLock`)**: `ClockDevice` schedules on a single-thread monotonic daemon `ScheduledExecutorService` (`"ClockDeviceTimer"`), tracks `CLOCK_BOOTTIME` vs `CLOCK_MONOTONIC` under leaf-only `mTickStateLock` for deep-sleep UTC recovery (`suspendGapMs >= 2000 ms`) while stepping strictly `+1 s` on awake jitter/GC bursts, atomically increments `TIME_ACTIVE`/`TIME_LAP` on `activeAtTick`, stops its timer & clears `mClockTickListeners` before `super.shutDown()`, and publishes immutable `ClockTickSnapshot`s via `DeviceManager` & `BANALServiceComm` (`REQ-TRK-099`).

### 4.3 Error Handling & Fault Recovery
* **Null-Safe Static & Binder Access**: `getSensorData`, `getBestSensorData`, `getAvailableSensorTypeSet`, and `BANALServiceComm` methods guard against null `cDeviceManager` / `cSensorManager` / `cFilterManager` after `onDestroy()`, and exclude unbound `ProxySensor` instances (`getSourceSensor() == null`) per `REQ-TRK-055.1`.
* **Stale Broadcast Filtering**: `mSearchingStoppedForOneReceiver` ignores `SEARCHING_STOPPED_FOR_ONE_INTENT` when `current == null || current.getDeviceId() != deviceID` so background reconnect stops from already-tracking devices cannot corrupt `mSearchQueue`.
* **Safe Teardown**: `LifecycleUtils.safeUnregisterReceiver` absorbs duplicate/unregistered receiver exceptions; `updateIndoorModeForSportType` wraps `SportTypesRepository` lookup in `try/catch (Throwable)`.

### 4.4 Resource Constraints
* **Dispatch & Failover Ceilings**: Sensor dispatch latency `< 25 ms` at p99 (`REQ-NFR-007`), radar packet watchdog `WATCHDOG_TIMEOUT_MS = 3500L` (`3.5 s` in `BTLERadarDevice`/`ANTBikeRadarDevice`, `REQ-NFR-008`), and RR primary source staleness fallback `RR_SOURCE_STALE_TIMEOUT_MS = 5000L`.
* **Hot-Path Lock & Allocation Ceilings**: Zero SQLite queries on 50–100 Hz IMU callbacks (`mUserSelectedBSportType` volatile cache); `ProxySensor#setSourceSensor` and `MySensorManager#reevaluatePrimaryHrSensor()` run strictly outside `synchronized (this)` (`MAX_LISTENER_ATTACH_RETRIES = 4`); Free-tier paired remote devices clamped at `MAX_FREE_PAIRED_DEVICES = 2`.
* **Unit LoC Ceilings**: `BANALService.java` `1,199 / 1,500` LoC, `DeviceManager.java` `1,695 / 1,708` LoC, `ProxySensor.java` `196 / 1,500` LoC, `FilterManager.kt` `387 / 1,500` LoC, `MyANTDevice.java` `459 / 1,500` LoC.

---

## 5. Verification & Characterisation Test Traceability (`ATT-7902`)

| Test Class (`app/src/test/...`) | Verified Behavior & Arbitration |
| :--- | :--- |
| `BANALServiceArbitrationCharacterisationTest` | `SPEED_PRIORITY` (`ATT_FUSED > BIKE_SPEED > GPS`) & dynamic fallback, `ALTITUDE_PRIORITY` (`ATT_FUSED > POSITION > PRESSURE`), `ProxySensor` transparent listener migration on source switch, `WheelMeasurementListener` dispatch, `shutDown()` unbound proxy cleanup (`TST-ARC-008.3`) |
| `BANALServiceLifecycleTest` | `onDestroy()` nullifies `BANALService.getDeviceManager()` & `getSensorData()`, unbound `ProxySensor` exclusion from available set, `DeviceManager.shutDown()` nullifies internal devices (`TST-TRK-055.4`) |
| `HardwareHalIngestionIntegrationTest` | HAL -> `BANALService` / `MySensorManager` integration verification (`INT-SWE-04`, `TST-INT-012`) |
| `DeviceManagerRrSourceTest` | Single-primary `RrBeatSource` arbitration (`ECG` > `ANT+` > `PPG`), `5000 ms` stale/disconnect fallback & monotonic timestamp clamping (`TST-TRK-085.1`) |
| `DeviceManagerTeardownTest` | Defensive `removeAndStopRemoteDevice`, `POLAR_LIVE_IMU_CHANGED` ordered GATT/bridge teardown-before-connect handoff, `< API 33` fallback & `RrBeatSource` continuity (`TST-CON-050.1`) |
| `DeviceManagerSearchQueueTest` | Search-queue alien-event isolation, multi-sensor queue advancement on BLE timeout, `tries <= 1` background-reconnect preservation via `shouldKeepAliveOnSearchTimeout()` vs. `TrackingMode.READY` teardown (`TST-CON-012.3`, `TST-CON-051`) |
| `MySensorManagerCadenceArbitrationTest` | `CADENCE_PRIORITY` (`RUN_SPEED > BIKE_CADENCE > BIKE_SPEED_AND_CADENCE > BIKE_POWER > HRM > SPEED_AND_LOCATION_ATT_FUSED`), explicit `STRIDES_PRIORITY` (`RUN_SPEED > HRM > SPEED_AND_LOCATION_ATT_FUSED`) arbitration & `BSportType.RUN` gating (`TST-FIL-029.4`) |
| `SmartphoneImuCadenceEstimatorTest` | Shared `ImuCadenceDsp`, `BIKE_FRONT_POCKET` coasting zero gate, `BIKE_JERSEY_BACK` harmonic disambiguation/prominence gate, strict `BIKE_HANDLEBAR` suppression & `RUN_*` glance blanking + gyro-absent step-period fallback (`TST-FIL-029.2`, `TST-FIL-029.3`) |
| `SpeedAndLocationDevice_ATTFusedTest` | 50-Hz `TYPE_ACCELEROMETER` lifecycle across `LocationUnavailable()`, per-sensor monotonic timestamps, dynamic `CADENCE`/`STRIDES` registration, listener-safe mid-run `STRIDES` retention, non-`RUN` dwell stride baseline sync, `SPORT_TYPE_CHANGED_BY_USER_INTENT` & `onAccumulatorsReset()` (`TST-FIL-029.2`, `TST-FIL-029.3`) |
| `SpeedAndLocationDevice_ATTFusedBANALServiceIntegrationTest` | End-to-end Robolectric smartphone-only `BANALService` sport resolution (`cServiceInstance` / `getActiveBSportType()` without test hints), `WALKING_TRANSITION` + running `STRIDES` registration, `BIKE` broadcast teardown, `onDestroy()` cleanup (`TST-FIL-029.3`), and sensorless kinematic `RUN` inference with anti-circular `getAuthoritativeBSportType() == UNKNOWN` isolation & `onAccumulatorsReset()` (`TST-FIL-030.2`) |
| `BANALServiceSportInferenceTest` | 4-tier `BSportType` precedence (`User [incl. OTHER/WALK] > Hardware > Kinematic > UNKNOWN`), `getAuthoritativeBSportType()` isolation, BLE & ANT+ `DeviceType.BIKE_RADAR` -> `BIKE` inference + `RUN_SPEED + BIKE_RADAR` `authoritative == CONFLICT` exposure, unified `getSportTypeId*`, `RESET_ACCUMULATORS_INTENT`, and `onDestroy()` full clear (`TST-FIL-030.3`, `TST-CON-065.3`) |
| `ClockDeviceResilienceTest`, `ClockTrackerSynchronizationTest` | Monotonic `ClockDevice` `ScheduledExecutorService` lifecycle & teardown ordering, suspend-aware UTC quantization, atomic `activeAtTick` pause gating, listener fault isolation, and end-to-end `BANALServiceComm.addClockTickListener` synchronization (`TST-TRK-099`) |
| `VehicleDrivingBridgeAndServiceTest` | `BANALService`-owned `VehicleDrivingDetector` driven via `ClockTickListener` for default `GPS`/`GoogleFused` users (`ATT_FUSED == null`), package-scoped `VEHICLE_DRIVING_DETECTED_INTENT` codec round-trip, synchronized `dismissVehicleDrivingAlertForCurrentWorkout()` latch, and `RESET_ACCUMULATORS_INTENT`/`onDestroy()` cleanup (`TST-FIL-059.4`) |

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.0` | 2026-11-17 | AI Agent (`ATT-8164`) | `ATT-8164` | Added standardized `DOC-ARC-DD-BANAL` work-product control header and Change History. |
| `1.0.1` | 2026-11-18 | AI Agent (`ATT-8706`) | `ATT-8706` | Documented single-primary `RrBeatSource` arbitration (`mRrArbitrationLock`, `RR_SOURCE_STALE_TIMEOUT_MS`), monotonic forwarding, and `DeviceManagerRrSourceTest` parity (`REQ-PRO-114`, `REQ-TRK-085.1`). |
| `1.0.2` | 2026-11-18 | AI Agent (`ATT-8714`) | `ATT-8714` | Documented `POLAR_LIVE_IMU_CHANGED` receiver, `mLiveImuHandoffGenerations`, ordered `shutDown(onTeardownComplete)` handoff, and `DeviceManagerTeardownTest` (`REQ-CON-050.1`). |
| `1.0.3` | 2026-11-18 | AI Agent (`ATT-8714`) | `ATT-8714` | Bounce 1/3 heal: added `mPendingTeardownDeviceIds` + `onLiveImuTeardownComplete` to serialize rapid repeat Live-IMU toggles against active GATT teardown. |
| `1.0.4` | 2026-11-19 | AI Agent (`ATT-8998`) | `ATT-8998` | Stage 6 Bounce 1/3 heal: documented `shouldKeepAliveOnSearchTimeout()` `tries <= 1` exemption in `mSearchingStoppedForOneReceiver`, updated unit LOC (`DeviceManager` `1,707`, `MyRemoteDevice` `159`), and added `DeviceManagerSearchQueueTest` parity (`REQ-CON-051`). |
| `1.0.5` | 2026-11-19 | AI Agent (`ATT-8895`, `--as agent1`) | `ATT-8895` | Updated §4.1 (`IF-SWE-04`) for `CADENCE_PRIORITY` tail (`SPEED_AND_LOCATION_ATT_FUSED`), explicit `STRIDES_PRIORITY` (`RUN_SPEED > HRM > SPEED_AND_LOCATION_ATT_FUSED`), and `MyAccumulatorSensor` total-listener restoration, and added `ATT-8895` verification traceability in §5 (`REQ-FIL-029.4`, `REQ-PRO-114`). |
| `1.0.6` | 2026-11-19 | AI Agent (`ATT-8895`, `--as agent1`) | `ATT-8895` | Stage 6 Bounce 3/3 heal (+ Gate 4 revision): documented `cServiceInstance` lifecycle + `getActiveBSportType()` resolution and volatile `mUserSelectedBSportType` cache in `BANALService.java` (`980 LOC`, zero per-sample SQLite lookups on 100-Hz IMU hot path, preserving leak-free `cServiceContext = getApplicationContext()`), non-`RUN` dwell stride baseline sync in `SpeedAndLocationDevice_ATTFused`, and `SpeedAndLocationDevice_ATTFusedBANALServiceIntegrationTest` parity (`REQ-FIL-029.3`, `REQ-PRO-114`). |
| `1.0.7` | 2026-11-19 | AI Agent (`ATT-8965`, `--as agent1`) | `ATT-8965` | Delegated `tries <= 1` exhaustion & extended periodic re-search (`32s->64s->128s->finalPeriodMs`) to `DeviceSearchPeriodicRetryCoordinator` (`DeviceManager.java` `1,707` LOC, thread-safe double-checked init + disabled-mid-flight give-up cleanup, `REQ-CON-052`). |
| `1.0.8` | 2026-11-19 | AI Agent (`ATT-8891`, `--as agent1`) | `ATT-8891` | Documented volatile Tier 3 `mInferredBSportType`/`mMovingSpeedSummary`, `getAuthoritativeBSportType()` anti-circular split hint, unified `getSportTypeId*`, `mResetAccumulatorsReceiver` (`RESET_ACCUMULATORS_INTENT` preserving user selection), updated `BANALService.java` (`1,018 LOC`), and added `BANALServiceSportInferenceTest` / `TST-FIL-030.2`–`.3` parity (`REQ-FIL-030`, `REQ-PRO-114`). |
| `1.0.9` | 2026-11-19 | AI Agent (`ATT-8917`, `--as agent1`) | `ATT-8917` | Documented `mMultisportBSportType` precedence (subordinate to Tier 1 `mHaveUserSelectedSportType`, overriding `CONFLICT`/parked bike sensors while keeping `getAuthoritativeBSportType()` Tier 1+2), `onConfirmedMultisportTransition` (`mActivityTypeMax` reset + `MULTISPORT_TRANSITION_INTENT`), `advanceLapsForMultisport` + `MyAccumulatorSensor.resetTo(N)` (`resetAccumulatorSensorsTo`), `BANALService.java` (`1,074 LOC`), and `BANALServiceMultisportTransitionTest` / `MyAccumulatorSensorResetToTest` parity (`REQ-FIL-031`, `REQ-PRO-114`). |
| `1.0.10` | 2026-11-20 | Lane B Author (`ATT-9155`, `--as agent1`) | `ATT-9155` | Delegated unpair events for devices absent from `mMyRemoteDevices` in `DeviceManager.pairingChanged()` (`1,707 LOC`, `+0` net LoC) to `PolarOfflineGattCoordinator.forceDisconnectDevice()` and added `DeviceManagerTeardownTest` coverage (`REQ-CON-054.1`). |
| `1.0.11` | 2026-11-24 | Lane 2 Author (`ATT-9178`, `--as agent1`) | `ATT-9178` | Restricted `DeviceSearchPeriodicRetryCoordinator` periodic re-search strictly to lost/MIA sensors (`MyRemoteDevice.hasConnectedInSession() == true`, `15s/30s/1m/2m` presets default `1m`), added `device === current` identity guard & eager coordinator init in `DeviceManager` (`1,681 LOC`) + `mTrackingStateChangedReceiver` `onTrackingModeChanged()` workout-end reset for disconnected MIA devices (`REQ-CON-052`). |
| `1.0.12` | 2026-11-25 | Lane 3 Author (`ATT-9695`, `--as agent1`) | `ATT-9695` | Added volatile Tier-4 `mResolvedBSportType` (`setResolvedBSportType` on `BANALService`/`BANALServiceComm`/static `updateActiveResolvedBSportType`, cleared in `clearInferredSportTelemetry()`) and `getEffectiveBSportType()` / `getEffectiveActiveBSportType()` (`User > Multisport > HW > Kinematic > Resolved`) for `SpeedAndLocationDevice_ATTFused` walking cadence/stride gating while preserving `getAuthoritativeBSportType()` & `getBSportType()` unchanged (`BANALService.java` `1,121 LOC`, `REQ-FIL-046`, `TST-FIL-046`). |
| `1.0.13` | 2026-11-27 | Lane 3 Author (`ATT-9788`, `--as agent1`) | `ATT-9788` | Upgraded `ClockDevice` from wall-clock `java.util.Timer` to monotonic single-thread daemon `ScheduledExecutorService` with leaf-locked `CLOCK_BOOTTIME`/`CLOCK_MONOTONIC` deep-sleep UTC recovery, atomic `activeAtTick` `TIME_ACTIVE`/`TIME_LAP` increment, pre-deactivation `shutDown()` ordering, and `ClockTickSnapshot` / `ClockTickListener` bridged through `DeviceManager` (`1,695 / 1,708` LOC) and `BANALServiceComm` (`1,135 / 1,500` LOC) (`REQ-TRK-099`, `TST-TRK-099`). |
| `1.0.14` | 2026-11-27 | Lane 2 Author (`ATT-9523`, `--as agent1`) | `ATT-9523` | Documented `ProxySensor` pass-through delegation (`mSourceSensor`, `mSourceLock`, `MAX_LISTENER_ATTACH_RETRIES`), `FilterManager` smoothing separation, `MyDevice` -> `MyRemoteDevice` -> `MyANTDevice` (`mAntDeviceNumber`, `pccReleaseHandle`, `requestAccess`, `releaseAccess`) abstraction, and §4.4 `Resource Constraints`. |
| `1.0.15` | 2026-11-28 | Lane 3 Author (`ATT-9814`, `--as agent1`) | `ATT-9814` | Verified BLE & ANT+ `DeviceType.BIKE_RADAR` -> `BSportType.BIKE` inference & `RUN_SPEED + BIKE_RADAR` `CONFLICT` authoritative exposure (`BANALServiceSportInferenceTest`, `BTLERadarDevice` `FilterManager` `SENSORS_CHANGED` & leaf `mLightRegistrationLock`, `ANTBikeRadarDevice` first-packet decode-before-stop; `REQ-CON-065`, `TST-CON-065.3`). |
| `1.0.16` | 2026-11-28 | Lane 3 Author (`ATT-9834`, `--as agent1`) | `ATT-9834` | Added `BANALService`-owned `VehicleDrivingDetector` (`mVehicleDrivingClockTickListener` registered on `cDeviceManager.addClockTickListener` and removed in `onDestroy()`, `VEHICLE_DRIVING_DETECTED_INTENT`, synchronized `dismissVehicleDrivingAlertForCurrentWorkout()`, reset in `clearInferredSportTelemetry()`, `BANALService.java` `1,199 / 1,500` LoC, `DeviceManager.java` `+0` LoC) and `VehicleDrivingBridgeAndServiceTest` parity (`REQ-FIL-059`, `TST-FIL-059.4`). |
