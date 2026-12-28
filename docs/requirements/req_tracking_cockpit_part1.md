# Living Requirements: Tracking & Live Sensor Cockpit (Part 1 of 3)

**Document ID**: `DOC-REQ-TRK-P1`  
**Version**: 1.0.41  
**Status**: Reviewed  
**Approver**: Pending PO Sign-Off  
**Last-Approved-Baseline**: 2026-KW51 @ d05af810  
**Working-Tip-State**: Reviewed (delta since d05af810)  

**Domain**: `tracking_cockpit_part1`  
**Prefixes**: `CON`, `FIL`, `FUSION`, `SEN`, `TRK`, `WEA`  
**Scope**: Live sensor telemetry, ANT+/BLE connectivity, barometric/DEM altitude, filtering, kinematic odometry, HRV engine, tracking service lifecycle, auto-pause, and live cockpit UI (Feature-Structured Q1–Q5 Spec — `ATT-10444`).  
**Total Requirements**: 111

---

## 1. ANT+, BLE & Smartphone Sensor Connectivity, Discovery & Battery Telemetry
*Hardware ANT+/BLE sensor profiles, GATT discovery & lifecycle safety, pedal power balance normalization, radar light/GATT readiness, and host/peripheral battery telemetry.*

### REQ-CON-001: Support multiple ANT+ sensor profiles (HR, Speed, Cadence, Power, Env) [Verified]
- **Tests**: `TST-CON-025`
- **System Requirement(s)**: `SYSREQ-TRK-001`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `BANALService.java`, `ant_plus/`
- **Rationale**: Provide comprehensive telemetry across diverse athletic activities.
- **Description**: `BANALService` SHALL acquire live telemetry from supported ANT+ sensor profiles (Heart Rate, Bike Speed, Bike Cadence, Bike Speed & Cadence, Bike Power, Run Speed, and Environment).

### REQ-CON-002: Support Bluetooth LE (BLE) sensor profiles (HR, Speed, Cadence, Power) [Implemented]
- **Tests**: `TST-CON-003`, `TST-CON-005`
- **System Requirement(s)**: `SYSREQ-TRK-001`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `BANALService.java`, `bluetooth_le/`
- **Rationale**: Ensure compatibility with modern Bluetooth Low Energy fitness sensors.
- **Description**: `BANALService` SHALL acquire live telemetry from supported Bluetooth Low Energy (BLE) sensor profiles (Heart Rate, Bike Speed, Bike Cadence, Bike Speed & Cadence, Bike Power, and Run Speed).

### REQ-CON-003: Implement "Best Sensor" selection logic using priority lists [Implemented]
- **Tests**: `TST-TRK-016`
- **System Requirement(s)**: `SYSREQ-TRK-001`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `MySensorManager.java`
- **Rationale**: Maximize telemetry quality by preferring dedicated hardware sensors over fallback smartphone/GNSS sources.
- **Description**: `MySensorManager` SHALL select the highest-priority active source sensor for each `SensorType` using configured device-type priority lists.

### REQ-CON-004: Provide asynchronous background searching for devices [Verified]
- **Tests**: `TST-CON-009`, `TST-CON-011`
- **System Requirement(s)**: `SYSREQ-TRK-001`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `DeviceManager.java`
- **Rationale**: Allow athletes to discover nearby sensors without interrupting UI interaction.
- **Description**: `DeviceManager` SHALL execute asynchronous background discovery for ANT+ and BLE peripherals without blocking the main UI thread.

### REQ-CON-005: All BLE characteristic reads must be null-safe [Verified]
- **Tests**: `TST-CON-003`, `TST-CON-005`, `TST-STR-001`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-002`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `MyBTLEDevice.java`
- **Rationale**: Prevent crashes when peripherals omit optional GATT characteristics or return null payloads.
- **Description**: `MyBTLEDevice` SHALL guard all BLE GATT characteristic reads and payload extractions against null references without throwing unhandled exceptions.

### REQ-CON-007: Continuous Sensor Battery State Persistence, Live Battery Display in Sensors List & Post-Workout Alerting [Verified]
- **Tests**: `TST-CON-010`
- **System Requirement(s)**: `SYSREQ-TRK-001`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `MainActivityWithNavigation.kt`, `SensorBatteryNotificationManager.kt`, `TrackerService.java`, `ActiveDevicesDbHelper.java`, `MyBTLEDevice.java`, `GetMergedDevicesUseCase.kt`, `DeviceDataRepository.kt`, `DevicesDatabaseManager.java` (`Dispatchers.IO`, `StateFlow`)
- **Rationale**: Continuously persisting remote sensor battery updates, recording mid-workout active device participation, reflecting live battery levels in "Meine Sensoren", and alerting athletes post-workout prevents mid-ride sensor dropouts without modal disruption (`ATT-2192`, `ATT-3312`).
- **Description**:
  - **REQ-CON-007.1** (*Non-Modal Post-Workout Alerting*): Upon workout finalization (`checkBatteryStatus()`), the system SHALL NOT display blocking modal `AlertDialog`s over screen transitions.
  - **REQ-CON-007.2.1** (*Async Session Device Battery Evaluation*): Upon tracking finalization (`TRACKING_FINISHED_INTENT`), the system SHALL evaluate battery levels off the main UI thread for active session devices queried from `ActiveDevicesDbHelper.getDatabaseIdsOfActiveDevices(workoutId)`.
  - **REQ-CON-007.2.2** (*Critical Battery Threshold*): The system SHALL classify a session sensor as critical when its `LAST_BATTERY_PERCENTAGE` is $\ge 0\%$ and $\le 20\%$ (`CRITICAL_BATTERY_LEVEL = 20`).
  - **REQ-CON-007.3.1** (*Low-Battery Navigation Event & Snackbar*): When one or more session sensors are critical, the system SHALL emit a sticky `LowBatteryAlert` event consumed by `WorkoutSummariesTabbedScreen` to display a Material 3 `Snackbar` (`⚠️ [Sensor Name]: Akku schwach ([X]%)` or `⚠️ [N] Sensoren: Akku schwach ([Names])`) and clear it via `consumeLowBatteryAlert()`.
  - **REQ-CON-007.3.2** (*Snackbar Sensors Action*): Tapping the Snackbar action (`[View Sensors]` / `[Zu Sensoren]`) SHALL invoke `navigateToDrawerItem(R.id.drawer_my_sensors)`.
  - **REQ-CON-007.4** (*Persistent Android System Notification*): For critical session sensors, the system SHALL post an auto-cancel system notification (`NOTIFICATION_ID_SENSOR_BATTERY = 4300` on channel `NOTIFICATION_CHANNEL__SENSOR_BATTERY`) with localized title/text whose tap action opens `MainActivityWithNavigation` at `R.id.drawer_my_sensors` with `EXTRA_FILTER_CRITICAL_BATTERY = true`.
  - **REQ-CON-007.5** (*Normal Battery Neutrality*): When all active session sensors have battery $> 20\%$ or no remote sensors connected, the system SHALL suppress both the system notification and in-app Snackbar.
  - **REQ-CON-007.6** (*9-Language Battery Alert Parity*): All notification channel names, titles, body text, Snackbar messages, and action labels SHALL maintain 100% 9-locale parity across EN, DE, ES, FR, IT, JA, NL, PL, and PT.
  - **REQ-CON-007.7** (*Continuous Active Session Device Tracking*): `TrackerService` SHALL record newly observed remote device IDs from `getDatabaseIdsOfActiveRemoteDevices()` into `ActiveDevicesDbHelper` (`ActiveDevices.TABLE`) during `mWorkoutID` so mid-workout disconnects retain post-workout battery alerting.
  - **REQ-CON-007.8.1** (*BLE Battery Service Notification Subscription*): Upon discovering Bluetooth SIG Battery Service (`0x180F`) and Battery Level (`0x2A19`), `MyBTLEDevice` SHALL enable notifications (`setCharacteristicNotification`) and write `ENABLE_NOTIFICATION_VALUE` to CCCD (`0x2902`) when `PROPERTY_NOTIFY` is supported.
  - **REQ-CON-007.8.2** (*BLE Battery Callback Persistence*): In `onCharacteristicChanged()`, incoming battery level updates SHALL immediately invoke `setBatteryPercentage(batteryPercentage)`.
  - **REQ-CON-007.9.1** (*Live Merged Battery State*): `GetMergedDevicesUseCase` SHALL prefer live telemetry `batteryPercentage >= 0` over stored `knownDevice.batteryPercentage` when producing merged device lists.
  - **REQ-CON-007.9.2** (*Repository Battery Cache Refresh*): When `DevicesDatabaseManager.setBatteryPercentage()` updates the `DEVICES` table, `DeviceDataRepository` SHALL refresh its cached device list so live Sensors List UI updates immediately even when telemetry stops.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: `REQ-CON-007`, targeting `MainActivityWithNavigation.kt`, `TrackerService.java`, `ActiveDevicesDbHelper.java`, `DevicesDatabaseManager.java`, `MyBTLEDevice.java`, `GetMergedDevicesUseCase.kt`, and `DeviceDataRepository.kt`.
2. *Historical Origin & Commit Trace*: `ac493d2b` / `ATT-2192` / `ATT-3312`.
3. *Root Reason for Existing Formulation*: `endWorkout()` missed mid-workout disconnected devices because `ActiveDevicesDbHelper` was only populated at stop time.
4. *Preservation of Core Invariants*: Threshold $\le 20\%$, non-blocking `Dispatchers.IO` queries, navigation to `drawer_my_sensors`, normal-battery neutrality, and 9-locale parity remain preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an active workout with a sensor at 15% (or 12% disconnecting mid-workout), *When* the workout stops, *Then* no modal `AlertDialog` appears, notification `4300` and M3 Snackbar display, and tapping navigates to `R.id.drawer_my_sensors`.
• *Given* all active sensors at $\ge 50\%$, *When* the workout stops, *Then* zero notifications and zero Snackbars appear, while live Sensors List updates immediately on BLE/DB battery changes.

### REQ-CON-008: Detect missing ANT+ services and link to Play Store [Implemented]
- **Tests**: `TST-MAN-001`
- **System Requirement(s)**: Derived (SW-only) — Android Play Store ANT+ service installation UX prompt
- **Priority**: High
- **Type**: Functional
- **Verification Method**: On-Device Manual
- **Implementation**: `BANALService.java`
- **Rationale**: Enable users to install required ANT+ system services when missing on the device.
- **Description**: `BANALService` SHALL detect missing ANT+ runtime services and provide a prompt linking to Google Play Store installation.

### REQ-CON-009: Support per-device calibration (wheel circumference) [Implemented]
- **Tests**: `TST-MAN-001`
- **System Requirement(s)**: `SYSREQ-TRK-001`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: On-Device Manual
- **Implementation**: `EditDeviceDialog.kt`, `EditDeviceViewModel.kt`
- **Rationale**: Ensure speed and distance accuracy across different wheel and tire setups.
- **Description**: `EditDeviceDialog` SHALL allow athletes to inspect and update per-device calibration parameters such as wheel circumference for paired cycling speed sensors.

### REQ-CON-010: Internal Sensor Pairing [Verified]
- **Tests**: `TST-CON-010`, `TST-BUG-009`
- **System Requirement(s)**: `SYSREQ-TRK-001`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `DeviceManager.java`, `AttFusedDevice.kt`, `DeviceItem.kt`
- **Rationale**: Respect athlete choice over which internal smartphone sensors are enabled.
- **Description**: `DeviceManager` and "My Sensors" UI SHALL allow athletes to toggle pairing for internal smartphone sensors and emit telemetry exclusively from explicitly paired internal sources.

### REQ-CON-012: Asynchronous BLE GATT Lifecycle, Thread-Safe Concurrency & Read Queue Null-Safety [Verified]
- **Tests**: `TST-CON-003`
- **System Requirement(s)**: `SYSREQ-TRK-002`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `MyBTLEDevice.java` (`mGattLock`, `mHandler`, `mReadCharacteristicQueue`)
- **Rationale**: Prevent TOCTOU race conditions, null-pointer crashes, and zombie GATT operations on BLE disconnect or teardown.
- **Description**:
  - **REQ-CON-012.1** (*GATT Lock & Local Reference Snapshot*): All `MyBTLEDevice` operations accessing the active GATT handle and characteristic read queue SHALL serialize under a dedicated GATT mutex using local-variable snapshot checks to eliminate TOCTOU races between Binder callbacks and the main thread.
  - **REQ-CON-012.2** (*Defensive GATT API & Permission Guards*): Every BLE characteristic read/write, descriptor write, and service discovery call SHALL verify non-null GATT handle, non-null characteristic/descriptor, and `Manifest.permission.BLUETOOTH_CONNECT` authorization prior to invoking Android framework APIs.
  - **REQ-CON-012.3** (*Queue Purging & GATT Close on Disconnect*): Upon `STATE_DISCONNECTED`, search timeout, or `shutDown()`, `MyBTLEDevice` SHALL clear its pending characteristic queue and close and nullify the GATT reference under lock.
  - **REQ-CON-012.4** (*Delayed Battery Callback Cancellation*): `MyBTLEDevice` SHALL cancel pending periodic battery re-read callbacks immediately upon disconnection or shutdown.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `MyBTLEDevice` with null/closed GATT or pending 5-minute battery re-read, *When* `readNextCharacteristic()` runs or disconnect/`shutDown()` fires, *Then* zero `NullPointerException`/`SecurityException` occur, pending callbacks cancel, and the queue is emptied.

**Invariants**: Normal BLE telemetry (HR, Bike Speed/Cadence/Power, Run Speed), battery reporting, and Android 12+ permission handling preserved.

### REQ-CON-014: BLE GATT Measurement Packet Parsing Resilience & Null-Safe Telemetry Extraction [Verified]
- **Tests**: `TST-CON-005`
- **System Requirement(s)**: `SYSREQ-TRK-006`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `BTLEBikePowerDevice.java`, `BTLEBikeDevice.java`, `BTLERunSpeedDevice.java`, `BTLEHeartRateDevice.java`
- **Rationale**: Protect the main thread against malformed, truncated, or out-of-order BLE GATT payloads from third-party peripherals.
- **Description**:
  - **REQ-CON-014.1** (*Header Minimum Length Guard*): Before reading flags or mandatory fields in `BTLEBikePowerDevice`, `BTLEBikeDevice`, `BTLERunSpeedDevice`, and `BTLEHeartRateDevice`, the parser SHALL verify non-null payload bytes meeting the minimum Bluetooth SIG header length and discard shorter packets.
  - **REQ-CON-014.2** (*Optional Flagged Field Bounds Checking*): For each optional flagged field (power balance, torque, wheel/crank revolutions, stride length, total distance, UINT16 HR), the parser SHALL verify `offset + fieldWidth <= payload.length` before reading and stop parsing remaining fields if truncated.
  - **REQ-CON-014.3** (*Null-Safe Characteristic Integer Extraction*): All `characteristic.getIntValue(...)` calls SHALL guard against `null` returns prior to primitive unboxing so malformed payloads never trigger `NullPointerException` on the UI thread.

**Acceptance Criteria (Given-When-Then)**:
• *Given* truncated, empty, or null BLE notifications (e.g., 4-byte or 6-byte Cycling Power packets with optional flags set), *When* parsed, *Then* available mandatory fields parse cleanly and truncated optional fields are skipped without crashing, while full-length packets retain 100% mathematical fidelity.

**Invariants**: BLE telemetry formulas and `REQ-CON-012` GATT lifecycle preserved.

### REQ-CON-015: Smartphone Battery Level and Estimated Remaining Duration Telemetry Sensors (`PHONE_BATTERY` & `BATTERY_REMAINING_TIME`) [Verified]
- **Tests**: `TST-CON-006`
- **System Requirement(s)**: `SYSREQ-TRK-006`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `SensorType.java`, `BatteryDevice.java`, `DeviceManager.java`, `ActivityType.java`, `BatteryRemainingTimeFormatter.java`
- **Rationale**: Provide live smartphone battery level and remaining endurance projection during workouts (`ATT-1454`).
- **Description**:
  - **REQ-CON-015.1** (*Host Smartphone Battery Percentage*): `BatteryDevice` SHALL listen to `Intent.ACTION_BATTERY_CHANGED` and publish instantaneous charge as an integer percentage $0\dots 100\%$ (`PHONE_BATTERY`) via `IntegerFormatter`.
  - **REQ-CON-015.2** (*Derived Remaining Endurance Projection*): `BatteryDevice` SHALL compute drain rate ($\Delta\% / \Delta t$ in $\%/\text{h}$) strictly over active non-paused recording duration and format `Current Battery / Drain Rate` as `H:MM h` via `BatteryRemainingTimeFormatter` (`BATTERY_REMAINING_TIME`).
  - **REQ-CON-015.3.1** (*Stabilization Fallback Display*): During the initial stabilization period prior to measuring $\ge 1\%$ drain over active recording, `BATTERY_REMAINING_TIME` SHALL emit the stabilizing sentinel formatted as `--:--`.
  - **REQ-CON-015.3.2** (*External Charger & Non-Positive Drain Guard*): When externally powered (`BATTERY_STATUS_CHARGING` / `BATTERY_STATUS_FULL`) or when drain rate is $\le 0$, `BATTERY_REMAINING_TIME` SHALL display localized `"Charging"` / `"Lädt"` or `--:--` without projecting false depletion times.
  - **REQ-CON-015.4.1** (*Activity Profile Registration & 9-Locale Parity*): `PHONE_BATTERY` and `BATTERY_REMAINING_TIME` SHALL be selectable across all `ActivityType` profiles with 100% 9-locale string parity.
  - **REQ-CON-015.4.2** (*Zero-I/O 1-Hz Evaluation*): Battery telemetry evaluation SHALL execute strictly in memory on 1-Hz updates with zero wake-locks and zero disk I/O.

**Acceptance Criteria (Given-When-Then)**:
• *Given* 84% battery, 3-minute warm-up, 2% drain over 30 active minutes at 80%, or charger connected, *When* rendered in the cockpit, *Then* `PHONE_BATTERY` shows `84 %` and `BATTERY_REMAINING_TIME` shows `--:--`, `20:00 h`, or `Charging`/`Lädt` respectively.

**Invariants**: Peripheral battery alerts (`REQ-CON-007`) and 1-Hz dispatch preserved.

### REQ-CON-016: Smartphone Battery Remaining Duration Continuous Countdown & Discrete Transition Drain Rate Architecture [Verified]
- **Tests**: `TST-CON-007`
- **System Requirement(s)**: `SYSREQ-TRK-006`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `BatteryDevice.java`
- **Rationale**: Computing drain rate strictly across discrete 1% step-down transitions with continuous intra-step countdown prevents sampling-induced upward drift and abrupt estimate plunges (`ATT-1631`, refining `REQ-CON-015`).
- **Description**:
  - **REQ-CON-016.1.1** (*Discrete Battery Step Recording*): `BatteryDevice` SHALL record `BatteryStep(activeSeconds, percent)` baseline at workout start/reset and append a new step strictly when `mBatteryLevel < lastRecordedStep.percent`.
  - **REQ-CON-016.1.2** (*Transition-Window Drain Rate Calculation*): When $\Delta t = t_k - t_0 \ge 300\text{ s}$ and $\Delta P = P_0 - P_k \ge 1$, `BatteryDevice` SHALL update `mEstablishedDrainRatePerHour = ΔP / (Δt / 3600.0)` and `mBaseRemainingSeconds = round((mBatteryLevel / drainRate) * 3600.0)`.
  - **REQ-CON-016.2.1** (*Monotonic Intra-Step Countdown*): Between percentage transitions during active recording, remaining seconds SHALL count down second-by-second (`mBaseRemainingSeconds - elapsedSinceStep`) without ever drifting upward.
  - **REQ-CON-016.2.2** (*Lower-Bound `(P - 1)` Floor Clamping*): Intra-step countdown SHALL clamp remaining seconds to at least `max(0, round(((mBatteryLevel - 1) / mEstablishedDrainRatePerHour) * 3600.0))` until the next 1% drop occurs.
  - **REQ-CON-016.3** (*Warm-Up Stabilization Sentinel*): `BatteryDevice` SHALL emit `STABILIZING_STATUS_CODE` (`-2`, `--:--`) until active recording reaches $\ge 300\text{ s}$ and $\ge 1\%$ battery drop is observed.
  - **REQ-CON-016.4** (*Charger & Pause Freeze*): `BatteryDevice` SHALL emit `CHARGING_STATUS_CODE` (`-1`) while charging (`mIsCharging == true`) and freeze `mActiveRecordingSeconds` accumulation while tracking is paused.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines `REQ-CON-015` targeting `BatteryDevice.java`.
2. *Historical Origin & Commit Trace*: `809bc479` (`ATT-1454`), refined in `ATT-1631`.
3. *Root Reason for Existing Formulation*: Fixed-interval polling caused $\Delta t$ to grow while $\Delta P$ stayed constant at 1%, inflating projected endurance.
4. *Preservation of Core Invariants*: 1-Hz dispatch, zero wake-locks/disk I/O, `PHONE_BATTERY` accuracy, and charging detection remain intact.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an established 5%/h drain at 80% or 10%/h over 600s at constant level, *When* time advances, *Then* `BATTERY_REMAINING_TIME` counts down monotonically, never increases, clamps at the `(P - 1)` floor, and emits `--:--` during the first 300s without drop.

### REQ-CON-018: Robust Bluetooth LE Sensor Discovery: GATT Queue Deadlock Prevention and State Reset in BTSearchForNewDevicesEngine [Verified]
- **Tests**: `TST-CON-009`
- **System Requirement(s)**: `SYSREQ-TRK-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `BTSearchForNewDevicesEngine.java`
- **Rationale**: Guarding the characteristic read queue against null entries and stack-enqueue failures prevents BLE discovery deadlocks (`ATT-2224`).
- **Description**:
  - **REQ-CON-018.1** (*Null-Free Characteristic Queueing*): In `onServicesDiscovered()`, `BTSearchForNewDevicesEngine` SHALL enqueue strictly non-null `BluetoothGattCharacteristic` references into `mReadCharacteristicQueue`.
  - **REQ-CON-018.2** (*Fail-Forward Queue Progression*): In `readNextCharacteristic(address)`, if a polled characteristic is `null` or `gatt.readCharacteristic(...)` returns `false`, the engine SHALL advance immediately to the next queued characteristic.
  - **REQ-CON-018.3** (*Resilient Device Found Callback*): When all queued characteristics complete or skip, `BTSearchForNewDevicesEngine` SHALL invoke `newDeviceFound(address)` even when optional characteristics (Manufacturer Name, Battery Level) were absent or failed to read.
  - **REQ-CON-018.4** (*Discovery Start/Stop State Reset*): In `startAsyncSearch()` and `stopAsyncSearch()`, the engine SHALL disconnect/close active GATT connections (on stop) and clear `mBTGatts`, `mReadCharacteristicQueue`, `mInformedDevices`, `mNameMap`, `mManufacturerMap`, and `mBatteryPercentage`.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: `REQ-CON-018`, extending `REQ-CON-012` to `BTSearchForNewDevicesEngine.java` (`ATT-2224`).
2. *Root Reason for Existing Formulation*: Unchecked nulls and uninspected `readCharacteristic` booleans stalled discovery on peripherals missing optional descriptors.
3. *Preservation of Core Invariants*: Runtime telemetry parsing (`REQ-CON-012`, `REQ-CON-014`) and `BLUETOOTH_CONNECT` permissions remain preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a BLE peripheral missing Device Info/Battery characteristics or failing `readCharacteristic()`, *When* discovered and later stopped/restarted, *Then* zero nulls are queued, discovery skips failing reads without stalling, `newDeviceFound` fires, and stopped searches clean all maps for rediscovery.

### REQ-CON-019: Robust Bluetooth LE Sensor Discovery & Direct LE Transport Connection Architecture [Verified]
- **Tests**: `TST-CON-011`, `TST-CON-021`
- **System Requirement(s)**: `SYSREQ-TRK-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `MyBTLEDevice.java`, `BTSearchForNewDevicesEngine.java`, `AndroidManifest.xml`, `TrackerService.java`
- **Rationale**: Direct `TRANSPORT_LE` GATT connection prevents status-133 errors on BLE-only sensors, while `neverForLocation` and explicit API 23/31 permission checks keep scanning operational across Android versions (`ATT-2773`, `ATT-4449`).
- **Description**:
  - **REQ-CON-019.1** (*Direct `TRANSPORT_LE` GATT Connection*): On Android 6.0+ (API 23+), `MyBTLEDevice.startSearching()` and `BTSearchForNewDevicesEngine` SHALL connect using `BluetoothDevice.TRANSPORT_LE` (falling back to the 3-arg `connectGatt` on API < 23).
  - **REQ-CON-019.2** (*`neverForLocation` BLE Scan Flag*): `AndroidManifest.xml` SHALL declare `BLUETOOTH_SCAN` with `android:usesPermissionFlags="neverForLocation"` (`tools:targetApi="s"`) so Android 12+ delivers BLE scan results without requiring runtime `ACCESS_FINE_LOCATION`.
  - **REQ-CON-019.3.1** (*Scan Start/Stop Permission Guard*): `BTSearchForNewDevicesEngine` SHALL verify `BLUETOOTH_SCAN` (API 31+) or `ACCESS_FINE_LOCATION` (API < 31) before `startScan`/`stopScan`, aborting cleanly with a warning if denied.
  - **REQ-CON-019.3.2** (*Connect Permission Guard*): Before invoking `device.connectGatt()` on API 31+, `BTSearchForNewDevicesEngine` SHALL verify `BLUETOOTH_CONNECT` permission.
  - **REQ-CON-019.4** (*Aggressive Low-Latency Scan Settings*): On API 23+, `ScanSettings.Builder` SHALL configure `SCAN_MODE_LOW_LATENCY`, `CALLBACK_TYPE_ALL_MATCHES`, `MATCH_MODE_AGGRESSIVE`, and `MATCH_NUM_ONE_ADVERTISEMENT` (falling back to `SCAN_MODE_LOW_LATENCY` on API < 23).
  - **REQ-CON-019.5** (*Foreground Service Baseline Compatibility*): `TrackerService` foreground service declarations and startup promotion SHALL remain compatible with active BLE/location tracking on Android 14+ (subsequently minimized to `location`-only FGS in `REQ-TRK-022`).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: `REQ-CON-019`, extending `REQ-CON-012` and `REQ-CON-018` (`ATT-2773`, `ATT-4449`).
2. *Root Reason for Existing Formulation*: `TRANSPORT_AUTO` caused GATT 133 failures and omitting `neverForLocation` blocked BLE scans without fine location permission.
3. *Preservation of Core Invariants*: `mGattLock` thread safety (`REQ-CON-012`), queue reset (`REQ-CON-018`), and FGS minimization (`REQ-TRK-022`) preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an Android 6+ or Android 12+ device with `BLUETOOTH_SCAN` (`neverForLocation`), *When* scanning or connecting (with or without location/scan permission), *Then* `TRANSPORT_LE` and low-latency scan settings are used, advertisements deliver without location permission, and denied permissions abort cleanly without `SecurityException`.

### REQ-CON-020: Resilient Bluetooth LE & ANT+ Reconnection, Immutable Telemetry Dispatch, and Queue Integrity Architecture [Verified]
- **Tests**: `TST-CON-012`
- **System Requirement(s)**: `SYSREQ-TRK-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `MyBTLEDevice.java`, `DeviceManager.java`, `MyANTDevice.java` (`mGattLock`, `mHandler`)
- **Rationale**: Cloning BLE payloads on the Binder callback thread prevents main-thread buffer corruption on 4–8 Hz streams, while exponential reconnect backoff, alien search-stop filtering, and ANT+ `DEAD` cleanup prevent GATT 133/257 storms and `DEVICE_ALREADY_IN_USE` (`ATT-4007`, `ATT-7579`).
- **Description**:
  - **REQ-CON-020.1.1** (*Immutable BLE Payload Snapshot Dispatch*): In `MyBTLEDevice`, `onCharacteristicChanged` (supporting API 33 `byte[]` and legacy fallback) SHALL clone raw payload bytes on the Binder thread into an unshared snapshot characteristic dispatched to the main thread.
  - **REQ-CON-020.1.2** (*Stale Queued Notification Drop*): Queued BLE notification runnables SHALL re-check shutdown, active GATT identity, and `CONNECTED_WITH_SERVICE` state under the GATT lock before calling `measurementCharacteristicUpdate`.
  - **REQ-CON-020.2.1** (*Deterministic Search Timeout & Shutdown Guard*): `MyBTLEDevice` SHALL cancel its reusable search-timeout runnable on new search, GATT disconnect, shutdown, and discovery completion, and ignore disconnect callbacks after `shutDown()`.
  - **REQ-CON-020.2.2** (*Exponential Disconnect Reconnect Backoff*): Upon unexpected `STATE_DISCONNECTED`, `MyBTLEDevice` SHALL schedule reconnection with exponential backoff starting at `1,000 ms`, doubling on consecutive failures up to `16,000 ms`, and resetting to `1,000 ms` upon service discovery.
  - **REQ-CON-020.3** (*DeviceManager Search Queue Event Filtering*): `DeviceManager` SHALL advance `searchForNextRemoteDevice()` and update retry counters ONLY when `SEARCHING_STOPPED_FOR_ONE_INTENT` matches the active target device ID (clearing the active pointer beforehand and discarding alien events).
  - **REQ-CON-020.4** (*ANT+ Handle Release & `DEAD` Recovery*): `MyANTDevice` SHALL release any active `pccReleaseHandle` prior to `requestAccess()` in `startSearching()` and, upon `DeviceState.DEAD`, release `pccReleaseHandle`, notify `notifyStopSearching(false)`, and unregister sensors.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: `REQ-CON-020` (`ATT-4007`, `ATT-7579`), targeting `MyBTLEDevice.java`, `DeviceManager.java`, and `MyANTDevice.java`.
2. *Root Reason for Existing Formulation*: Fixed 8-slot pool wrapped under 4–8 Hz radar traffic during main-thread stalls, and alien search events popped queued devices.
3. *Preservation of Core Invariants*: All peripheral drivers, pairing flows, and single-thread callback contracts remain preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* 16 rapid BLE notifications, unexpected disconnect, stale queued callback post-disconnect, alien `SEARCHING_STOPPED_FOR_ONE_INTENT`, or ANT+ `DEAD`, *When* processed, *Then* all 16 payloads arrive uncorrupted, reconnect backs off `1s..16s`, stale callbacks drop, `mSearchQueue` stays intact, and ANT+ handle closes cleanly.

### REQ-CON-021: BLUETOOTH_ADMIN Manifest Declaration for Android 8–11 Compatibility and Defensive BLE Scan Exception Handling [Verified]
- **Tests**: `TST-CON-021`
- **System Requirement(s)**: `SYSREQ-TRK-006`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `app/src/main/AndroidManifest.xml`, `BTSearchForNewDevicesEngine.java`
- **Rationale**: Restoring `BLUETOOTH_ADMIN` (`maxSdkVersion="30"`) and catching `SecurityException`/`IllegalStateException` around scan start/stop prevents API 26–30 scan failures and stuck `scanning = true` lockups (`ATT-3997`).
- **Description**:
  - **REQ-CON-021.1** (*Legacy `BLUETOOTH_ADMIN` Manifest Declaration*): `AndroidManifest.xml` SHALL declare `<uses-permission android:name="android.permission.BLUETOOTH_ADMIN" android:maxSdkVersion="30" />` for Android 8–11 BLE discovery compatibility without affecting API 31+.
  - **REQ-CON-021.2** (*Pre-Scan Legacy Permission Check*): On Android `< API 31`, `BTSearchForNewDevicesEngine.startAsyncSearch()` SHALL verify both `BLUETOOTH_ADMIN` and `ACCESS_FINE_LOCATION`, logging a warning and leaving `scanning = false` if either is denied.
  - **REQ-CON-021.3** (*Defensive Scan Start Exception Handling*): `BTSearchForNewDevicesEngine.startAsyncSearch()` SHALL catch `SecurityException` and `IllegalStateException` from `scanner.startScan(...)`, log the error, and restore `scanning = false` so subsequent scans are never locked out.
  - **REQ-CON-021.4** (*Defensive Scan Stop Exception Handling*): `BTSearchForNewDevicesEngine.stopAsyncSearch()` SHALL catch `SecurityException` and `IllegalStateException` from `scanner.stopScan(...)`, maintain `scanning = false`, and execute `resetTrackingState()`.

**Acceptance Criteria (Given-When-Then)**:
• *Given* API 26–30 without `BLUETOOTH_ADMIN` or `ACCESS_FINE_LOCATION`, or `startScan`/`stopScan` throwing `SecurityException`/`IllegalStateException`, *When* search starts/stops, *Then* `scanning` resets to `false`, tracking state cleans up, and no crash escapes.

### REQ-CON-022: Automated BLE/ANT+ Pedal Power Balance Reference Normalization & Obsolete UI Checkbox Deprecation [Verified]
- **Tests**: `TST-CON-022`
- **System Requirement(s)**: `SYSREQ-TRK-006`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `BTLEBikePowerDevice.java`, `ANTBikePowerDevice.java`, `BikePowerSensorsHelper.java`, `DeviceData.kt`, `DeviceDataRepository.kt`, `EditDeviceDialog.kt`, `EditDeviceViewModel.kt`
- **Rationale**: Normalizing BLE and ANT+ pedal power balance automatically to Right-pedal percentage $P_R \in [0, 100]\%$ via protocol reference bits satisfies `REQ-UI-377.1` and removes error-prone manual correction checkboxes (`ATT-4554`).
- **Description**:
  - **REQ-CON-022.1** (*Automated BLE Pedal Power Balance Normalization*): When parsing Cycling Power Measurement (`0x2A63`) with balance present, `BTLEBikePowerDevice` SHALL scale the raw balance per `REQ-CON-084` (Bluetooth SIG CPS `0.5%` by default for compliant meters, or `1.0%` for known legacy/user-overridden meters), inspect flag Bit 1 (`PEDAL_POWER_BALANCE_REFERENCE_MASK`), and invert `100.0 - scaledBalance` when Left-referenced (`Bit 1 == 1`), publishing Right-pedal percentage $P_R \in [0.0, 100.0]\%$.
  - **REQ-CON-022.2** (*Automated ANT+ Pedal Power Balance Normalization*): In `ANTBikePowerDevice.onNewPedalPowerBalance(...)`, for valid balance $P \ge 0$, the driver SHALL publish `pedalPowerPercentage` when `rightPedalIndicator == true`, `100 - pedalPowerPercentage` when `false` (Left-referenced), and `null` when $P < 0$.
  - **REQ-CON-022.3** (*Deprecation of Manual Correction Checkboxes*): Obsolete `doublePowerBalanceValues` and `invertPowerBalanceValues` checkboxes, handlers, properties, and helper flags SHALL remain removed from `EditDeviceDialog`, `EditDeviceViewModel`, `DeviceData`, `DeviceDataRepository`, and `BikePowerSensorsHelper`.
  - **REQ-CON-022.4** (*9-Locale Deprecated String Cleanup*): Obsolete string keys (`bike_power__pedal_power_balance_correction`, `bike_power__double_power_balance_values`, `bike_power__invert_power_balance_values`) SHALL remain absent across all 9 locales.

**Acceptance Criteria (Given-When-Then)**:
• *Given* BLE or ANT+ packets with Right-referenced (52%) or Left-referenced (48%) pedal power balance, *When* parsed, *Then* `mPowerBalanceSensor` receives `52.0%` / `52%`, manual checkboxes are absent in `EditDeviceDialog`, and `TranslationParityTest` passes across 9 locales.

### REQ-CON-023: Paired BLE Random Static Address Resolution, Scan-Assisted Connection & Configurable Search Timeout [Verified]
- **Tests**: `TST-CON-023`
- **System Requirement(s)**: `SYSREQ-TRK-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `MyBTLEDevice.java`, `TrainingApplication.java`, `SensorSearchPreferences`, `SensorSearchTuningSection.kt`, `SearchSettingsDialog.kt`, `MyBTLEDeviceTest.java`
- **Rationale**: Resolving Random Static MACs with `ADDRESS_TYPE_RANDOM` on API 33+, warming the OS cache via targeted scan assistance, and exposing a configurable `3–15 s` BLE search timeout prevents head-of-line blocking after cold reboots (`ATT-5489`, refining `REQ-CON-019` and `REQ-UI-154`).
- **Description**:
  - **REQ-CON-023.1** (*Random Static MAC Classification & API 33+ Handle*): `MyBTLEDevice` SHALL classify a MAC as Random Static when `(firstOctet & 0xC0) == 0xC0` and resolve via `getRemoteLeDevice(mAddress, ADDRESS_TYPE_RANDOM / PUBLIC)` on API 33+ (falling back to `getRemoteDevice(mAddress)` on API < 33).
  - **REQ-CON-023.2** (*Targeted Scan Assistance & Unconditional Stop*): When `BLUETOOTH_SCAN` is granted during `startSearching()`, `MyBTLEDevice` SHALL run a targeted address-filtered LE scan to warm the cache and stop the scanner unconditionally on `STATE_CONNECTED`, timeout, disconnect, or `shutDown()`.
  - **REQ-CON-023.3** (*Configurable BLE Search Timeout Persistence*): `TrainingApplication` SHALL persist `btleSearchPeriodSec` in $[3, 15]\text{ s}$ (default `5 s`) and delay `MyBTLEDevice` search timeouts using `getBtleSearchPeriodMs()`.
  - **REQ-CON-023.4** (*Settings & Search Dialog Slider UI*): `SensorSearchTuningSection.kt` and `SearchSettingsDialog.kt` SHALL render a discrete `3–15 s` BLE search duration slider with dynamic `"%d s"` badge and transactional save/cancel support.
  - **REQ-CON-023.5** (*9-Locale Search Period Parity*): `prefs_btle_search_period_title` and `prefs_btle_search_period_summary` SHALL maintain 100% 9-locale parity.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an uncached Random Static MAC sensor after reboot or a configured 4s BLE search period, *When* searching runs, *Then* `ADDRESS_TYPE_RANDOM`/scan assistance connects without `addr_type=public` failure, offline searches advance at 4s, and `TranslationParityTest` passes.

### REQ-CON-024: BLE Crank Revolution 16-Bit Rollover, Precision & Disconnect State Reset [Verified]
- **Tests**: `TST-CON-024`
- **System Requirement(s)**: `SYSREQ-TRK-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `BTLEBikeDevice.java`, `BTLEBikePowerDevice.java`
- **Rationale**: Handling 16-bit UINT16 crank revolution rollover, floating-point RPM division, physiological `[0, 250] rpm` gating, and disconnect flag resets prevents multi-million-RPM spikes (`ATT-6162`, refining `REQ-CON-002` and `REQ-CON-014`).
- **Description**:
  - **REQ-CON-024.1** (*16-Bit Crank Revolution Rollover Masking*): `BTLEBikeDevice` and `BTLEBikePowerDevice` SHALL compute crank revolution deltas using 16-bit modular arithmetic `(cumulativeCrankRevolutions - mLastCrankRevolutions) & 0xFFFFL`.
  - **REQ-CON-024.2** (*Floating-Point RPM Precision*): Crank cadence SHALL be calculated in floating-point `(60.0 * revDiff * 1024.0) / timeDiff` without integer truncation.
  - **REQ-CON-024.3** (*Physiological Cadence Plausibility Gate*): Recomputed cadence SHALL be emitted to `mCadenceSensor` strictly when `0.0 <= cadence <= 250.0` rpm, discarding out-of-range spikes.
  - **REQ-CON-024.4** (*Disconnect Revolution Flag Reset*): `BTLEBikeDevice.unregisterSensors()` and `BTLEBikePowerDevice.unregisterSensors()` SHALL reset `mLastCrankRevolutionsValid`, `mLastWheelRevolutionsValid`, `mIdenticalCrankTime`, and `mIdenticalWheelTime`.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `65535 -> 1` crank rollover over 1024 ticks, `> 250 rpm` spike, or `unregisterSensors()`, *When* processed, *Then* cadence evaluates to `120.0 rpm`, spikes are dropped, and flags reset cleanly.

### REQ-CON-025: ANT+ Device Driver Resource Cleanup & Telemetry Routing Safety [Verified]
- **Tests**: `TST-CON-025`
- **System Requirement(s)**: `SYSREQ-TRK-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ANTBikeSpeedAndCadenceDevice.java`, `ANTBikePowerDevice.java`
- **Rationale**: Fixing guarded `super.releaseAccess()` leaks, inverted combined pedal smoothness sensor checks, and shadowed DB manager fields prevents `DEVICE_ALREADY_IN_USE` errors and dropped telemetry.
- **Description**:
  - **REQ-CON-025.1** (*Unconditional Primary & Secondary PCC Handle Release*): `ANTBikeSpeedAndCadenceDevice.releaseAccess()` SHALL close and null `pccReleaseHandle2` inside a guarded cleanup block before unconditionally invoking `super.releaseAccess()` regardless of secondary handle state.
  - **REQ-CON-025.2** (*Combined Pedal Smoothness Routing*): In `ANTBikePowerDevice.onNewPedalPowerBalance` / `onNewPedalSmoothness`, when `separatePedalSmoothnessSupport == false`, the driver SHALL guard and emit combined smoothness directly to `mPedalSmoothnessSensor` without checking `mPedalSmoothnessLeftSensor`.
  - **REQ-CON-025.3** (*Inherited DB Manager Shadowing Removal*): `ANTBikePowerDevice` SHALL use the inherited `mDevicesDatabaseManager` from `MyDevice` without declaring a redundant shadowing field.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `ANTBikeSpeedAndCadenceDevice` with null or active `pccReleaseHandle2`, or `ANTBikePowerDevice` receiving combined pedal smoothness, *When* `releaseAccess()` or `onNewPedalSmoothness()` runs, *Then* both handles close cleanly and combined smoothness publishes to `mPedalSmoothnessSensor`.

### REQ-CON-026: BLE Run Speed Device Lifecycle & Telemetry Hygiene [Verified]
- **Tests**: `TST-CON-026`
- **System Requirement(s)**: `SYSREQ-TRK-002`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `BTLERunSpeedDevice.java`, `BTLERunSpeedDeviceTest.kt`
- **Rationale**: Shutting down `mScheduler`, timing out stale speed after 5s, marking cross-thread fields `volatile`, and eliminating shadowed fields prevents thread leaks and runaway phantom distance.
- **Description**:
  - **REQ-CON-026.1** (*Scheduler Shutdown on Teardown*): `BTLERunSpeedDevice.shutDown()` SHALL invoke `mScheduler.shutdownNow()` alongside cancelling `mDistanceCalculatorHandle`.
  - **REQ-CON-026.2.1** (*Stale Speed Distance Timeout*): When `mDistancePresent == false` and $> 5000\text{ ms}$ elapse since `mLastMeasurementTimestamp`, `distanceCalculator` SHALL treat speed as `0.0` without accumulating phantom distance.
  - **REQ-CON-026.2.2** (*Unregister Speed Reset*): `BTLERunSpeedDevice.unregisterSensors()` SHALL reset `mSpeed = 0.0` and clear the measurement timestamp.
  - **REQ-CON-026.3** (*Cross-Thread Memory Visibility*): `mSpeed`, `mDistance`, and `mDistancePresent` SHALL be `volatile` across GATT callback and 1-Hz calculator threads.
  - **REQ-CON-026.4** (*Field Shadowing Cleanliness*): `BTLERunSpeedDevice` SHALL NOT declare redundant `mAddress` or `mTotalDistance` fields shadowing `MyDevice`.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `BTLERunSpeedDevice` `shutDown()`, `unregisterSensors()`, or $> 5\text{ s}$ packet silence with `mDistancePresent == false`, *When* evaluated, *Then* `mScheduler.isShutdown()` is `true`, `mSpeed` resets to `0.0`, and stale speed does not accumulate into `mDistance`.

### REQ-CON-055: Radar Quick-Switch Required Action Callbacks & StVZO-Safe Deferred BLE GATT Registration (`ATT-8123`, `ATT-10716`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-CON-055`
- **System Requirement(s)**: `SYSREQ-TRK-002`, `SYSREQ-TRK-007`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `RadarLightQuickSwitchSheet.kt`, `BTLERadarDevice.java`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Making `RadarLightQuickSwitchSheet` callbacks required prevents silent snooze no-ops, while deferring `RadarLightController.registerRadarDevice()` until `UUID_CHARACTERISTIC_MODEL_NUMBER` completes prevents misclassifying StVZO radars (`RTL516`, `010-03180-10`, `RVR316`) as flashing lights (`ATT-8123`, refining `REQ-CON-031`, `REQ-CON-047`, `REQ-TRK-064.1`).
- **Description**:
  - **REQ-CON-055.1** (*Required Quick-Switch Callbacks*): `RadarLightQuickSwitchSheet` and `RadarLightQuickSwitchSheetContent` SHALL require `onModeSelected`, `onAutoSelected`, `onSnoozeSelected`, `onResumeAudio`, and `onDismiss` without silent `= {}` defaults, firing action callbacks strictly before `onDismiss()`.
  - **REQ-CON-055.2** (*Deferred StVZO-Aware GATT Registration*): When light control and `UUID_CHARACTERISTIC_MODEL_NUMBER` are both present, `BTLERadarDevice.configureServices()` SHALL defer `RadarLightController.registerRadarDevice()` and initial light-mode dispatch until the model-number read resolves, registering once with `(isStvzo, hasHardwareBrake)` and clamping non-StVZO modes to `SOLID`.
  - **REQ-CON-055.3** (*Immediate Absent-DIS & Bounded Timeout Fallback*): `BTLERadarDevice` SHALL register immediately when DIS/Model-Number is absent, falling back idempotently once to `(isStvzo = false, hasHardwareBrake = (mRadarControlWriteChar != null))` on a `null`/empty read or `3000 ms` timeout.
  - **REQ-CON-055.4** (*Disconnect/Shutdown Timer & State Isolation*): `disconnectFromGatt()` and `shutDown()` SHALL cancel fallback timers, clear model/StVZO state, and drop late callbacks for stale/disconnected GATT sessions.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `RadarLightQuickSwitchSheet` or a BLE StVZO radar (`RTL516`) with active `DAY_FLASH`, *When* snooze/resume is tapped or `UUID_CHARACTERISTIC_MODEL_NUMBER` resolves, *Then* callbacks fire before `onDismiss()` and `registerRadarDevice` runs post-model read with `isStvzo = true` clamping light writes to `SOLID`.

**Invariants**: `BTLERadarDevice.java <= 1,500` LoC; `isReceivingData()` untouched (`ATT-8109`); `WATCHDOG_TIMEOUT_MS == 3500L`; absent-DIS FIFO queue order preserved; `0` string edits.

### REQ-CON-065: Bind-Race-Safe Cycling Resolution, Resume/Mid-Ride Radar Light Self-Healing & BLE/ANT+ Radar Sport Readiness [Verified]
- **Tests**: `TST-CON-065`
- **System Requirement(s)**: `SYSREQ-TRK-007`, `SYSREQ-TRK-001`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `RadarLightController.kt`, `TrackerService.java`, `BTLERadarDevice.java`, `ANTBikeRadarDevice.kt`, `FilterManager.kt` (`controllerLock`, `mLightRegistrationLock`)
- **Rationale**: Resolving `BSportType` via `BANALService.getActiveBSportType()` when `mBanalService` is unbound at workout start/resume and syncing `RadarLightController` across `BIKE <-> RUN` transitions and mid-ride radar connections ensures `SmartRadarLightEngine` activates reliably (`ATT-9814`, refining `REQ-CON-031.4`, `REQ-CON-034`, `REQ-CON-055.2`, `REQ-CON-056.4`, `REQ-FIL-030.3`).
- **Description**:
  - **REQ-CON-065.1.1** (*Bind-Race-Safe Sport Fallback*): `RadarLightController.resolveIsCycling(banalService)` SHALL read `banalService?.bSportType` falling back to `BANALService.getActiveBSportType()` when unbound, reading `BANALService.getAuthoritativeActiveBSportType()` strictly outside `controllerLock`.
  - **REQ-CON-065.1.2** (*`CONFLICT` & Tier-1 Lock Cycling Gating*): `resolveIsCycling` SHALL return `true` for `BIKE`, `false` for `RUN`/`CONFLICT` or Tier-1 user-locked `OTHER`/`UNKNOWN`, and `true` when unlocked non-`CONFLICT` `UNKNOWN` has `getEffectiveActiveBSportType() == BIKE` or an actively registered Bike Radar.
  - **REQ-CON-065.2.1** (*Open-Session Lifecycle Tracking*): `RadarLightController` SHALL track `isWorkoutSessionOpen` (preserved across `onWorkoutPaused()`, cleared only on `onWorkoutStopped()`/`reset()`) alongside `isWorkoutActive`/`appContext` even when `isCycling == false`.
  - **REQ-CON-065.2.2** (*Workout Resume Cycling Re-Resolution*): `onWorkoutResumed(ctx, isCycling = null)` SHALL re-query `BANALService.getActiveBSportType()` and `getAuthoritativeActiveBSportType()` (`BIKE -> true`, `RUN`/`CONFLICT`/locked -> `false`, unlocked non-`CONFLICT` `UNKNOWN` -> preserve `isCyclingSession`).
  - **REQ-CON-065.2.3** (*Dynamic `BIKE <-> RUN` Light Transition*): `onActiveSportTypeChanged(ctx, isCycling, isPaused)` SHALL be a no-op when `!isWorkoutSessionOpen`, update `isCyclingSession` without starting sensors when paused, and on `BIKE -> RUN` demotion clear `isCyclingSession`/brake hold while keeping session/`appContext` open and commanding `OFF` unless `MANUAL`.
  - **REQ-CON-065.2.4** (*Mid-Ride Radar Promotion*): `registerRadarDevice()` SHALL read `BANALService` sport outside `controllerLock` and promote open sessions on `BIKE && !CONFLICT`, starting sensors/lights only when `isWorkoutActive`.
  - **REQ-CON-065.2.5** (*TrackerService Sport-State Sync Hooks*): `TrackerService` SHALL sync cycling state on `onStartCommand()`, `onServiceConnected()`, `onSearchingFinished()`, `mMultisportTransitionReceiver`, `onUserSelectedSportTypeChanged()`, `updateActiveSessionDevices()`, and `sampleAndWriteToDb()`.
  - **REQ-CON-065.3.1** (*Leaf-Lock BLE Light Registration & Single-Write Dedup*): `BTLERadarDevice.completeLightControlRegistration()` and `resetConnectionState()` SHALL release `mLightRegistrationLock` (guarded by monotonic `mLightRegistrationEpoch` and disconnect/GATT checks) before invoking `registerRadarDevice()`/`unregisterRadarDevice()`, snapshotting `preRegisterMode` so cycling activation from `OFF` emits strictly 1 GATT write while preserving `REQ-CON-055.2` StVZO clamping.
  - **REQ-CON-065.3.2** (*BLE Connected Filter Notification*): `BTLERadarDevice.configureServices()` SHALL invoke `notifySensorsChanged()` upon `CONNECTED` so `FilterManager` attaches live radar filters immediately.
  - **REQ-CON-065.3.3** (*ANT+ First-Packet Discovery Readiness*): `ANTBikeRadarDevice` SHALL decode the first packet before `notifyStopSearching(true)`, mark `ANT_PLUS` `CONNECTED` on valid non-fault pages (`0x30`, `0x31`, `0x01` `state != 2`, `0x50`–`0x52`), and read `getThreatState(RadarSource.ANT_PLUS)` in `isReceivingData()`.
  - **REQ-CON-065.4** (*Pure Leaf-Lock Discipline*): `controllerLock` and `mLightRegistrationLock` SHALL remain pure leaf locks (`REQ-CON-056.4`) never held across `BANALService` or controller cross-calls.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `BANALService` in `BIKE` while `TrackerService.mBanalService == null`, or `RUN_SPEED + BIKE_RADAR` (`CONFLICT`), *When* `onStartCommand` / `onWorkoutResumed` / `BIKE -> RUN` runs, *Then* `BIKE` activates lighting with 1 GATT write, `CONFLICT` stays non-cycling, `BIKE -> RUN` stops sensors/commands `OFF` while preserving `isWorkoutSessionOpen`, and ANT+ first packet marks `isReceivingData() == true`.

**Invariants**: Pure leaf `controllerLock` & `mLightRegistrationLock`; Tier-1 `RUN`/`OTHER` lock & `CONFLICT` non-cycling (`REQ-FIL-030.3`); `BTLERadarDevice.isReceivingData()` untouched (`TST-CON-044.1`); `TrackerService.java <= 3,220` LoC; `BTLERadarDevice.java <= 1,500` LoC; `0` string edits.

---

## 2. Barometric Altitude, Elevation Calibration & DEM Positioning
*Barometric altitude acquisition, cold-start baseline protection, idempotent calibration & pocket-spike rejection, atomic retroactive altitude correction, VAM stabilization, DEM spatial caching, and network location removal.*

### REQ-CON-006: Support barometric pressure sensors for altitude [Verified]
- **Tests**: `TST-CON-004`, `TST-CON-008`
- **System Requirement(s)**: `SYSREQ-TRK-001`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `AttFusedDevice.kt`, `BarometricAltitudeFilter.kt`
- **Rationale**: Provide precise relative elevation data where raw GPS altitude exhibits high vertical noise.
- **Description**: The altitude subsystem SHALL acquire smartphone barometric pressure readings to derive continuous relative altitude telemetry during tracking.

### REQ-CON-011: Barometric Cold-Start Baseline Protection [Implemented]
- **Tests**: `TST-CON-002`
- **System Requirement(s)**: `SYSREQ-TRK-001`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `AttFusedDevice.kt`, `MslAltitudeResolver.kt`
- **Rationale**: Standard-atmosphere (1013.25 hPa) cold-start pressure altitude can differ by hundreds of meters from true terrain elevation and pollute session extrema (`REQ-CON-011`).
- **Description**: The barometric altitude subsystem SHALL suppress emitting uncalibrated standard-atmosphere (1013.25 hPa) readings to session statistics until a calibrated baseline is established via a known location, DEM, or valid GNSS reference.

### REQ-CON-013: Barometric Altitude Sensor Initialization & Null-Safe Correction Dispatch [Verified]
- **Tests**: `TST-CON-004`
- **System Requirement(s)**: `SYSREQ-TRK-006`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `AttFusedDevice.kt`
- **Rationale**: Prevent `NullPointerException` during cold-start calibration before the altitude sensor emits a live reading.
- **Description**:
  - **REQ-CON-013.1** (*Null-Safe Current Altitude Unboxing*): In `setAltitudeCorrection(correctAltitude)`, the barometric altimeter SHALL verify `mAltitudeSensor != null` and `mAltitudeSensor.getValue() != null` before unboxing the current sensor reading.
  - **REQ-CON-013.2** (*Cold-Start Raw Altitude Fallback*): When `mAltitudeSensor.getValue()` is `null`, the altimeter SHALL compute `mAltitudeCorrection = correctAltitude - mLastRawAltitude`.
  - **REQ-CON-013.3** (*Double-Fault Warning Fallback*): When both `mAltitudeSensor.getValue()` is `null` and `mLastRawAltitude` is `Double.NaN`, the altimeter SHALL log a warning and return cleanly without mutating `mAltitudeCorrection`.
  - **REQ-CON-013.4** (*Atomic Non-Zero Correction Broadcast*): When `mAltitudeCorrection` is computed and non-zero, the altimeter SHALL broadcast `ALTITUDE_CORRECTION_INTENT` with `ALTITUDE_CORRECTION_VALUE` so `TrackerService` atomically shifts existing workout samples.

**Acceptance Criteria (Given-When-Then)**:
• *Given* null sensor value with `mLastRawAltitude = 500.0 m`, live value `505.0 m`, or `Double.NaN`, *When* `setAltitudeCorrection(520.0)` runs, *Then* correction computes `+20.0 m` or `+15.0 m` and broadcasts without throwing, or logs and returns cleanly on `Double.NaN`.

**Invariants**: `TrackerService` broadcast consumption (`REQ-FIL-004`), raw location learning (`REQ-DAT-007`), and cold-start baseline protection (`REQ-CON-011`) preserved.

### REQ-CON-017: Barometric Altimeter Idempotent Calibration, Delta Shift Dispatch, Physical Sanity Limiting & Historical Workout Data Sanitization [Verified]
- **Tests**: `TST-CON-008`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-008`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `AttFusedDevice.kt`, `TrackerService.java`, `WorkoutSamplesDatabaseManager.java`, `WorkoutSummariesDatabaseManager.java`
- **Rationale**: Eliminating calibration oscillation, bounding delta shifts to physical limits, and leaving historical mountain climbs untouched during DB open ensures reliable elevation tracking (`ATT-1810`, `ATT-3990`).
- **Description**:
  - **REQ-CON-017.1** (*Absolute Baseline Correction Formulation*): In `setAltitudeCorrection(correctAltitude)`, the altimeter SHALL compute `newCorrection = correctAltitude - mLastRawAltitude`, `deltaOffset = newCorrection - mAltitudeCorrection`, update `mAltitudeCorrection = newCorrection`, set `mIsCalibrated = true`, and publish `mLastRawAltitude + mAltitudeCorrection`.
  - **REQ-CON-017.2** (*Bounded Non-Zero Shift Broadcast*): `ALTITUDE_CORRECTION_INTENT` SHALL be broadcast with `ALTITUDE_CORRECTION_VALUE = deltaOffset` if and only if $|\text{deltaOffset}| > 0.0$ and $|\text{deltaOffset}| \le 500.0\text{ m}$.
  - **REQ-CON-017.3** (*Idempotent Calibration & Geofence Gating*): Repeating `calibrate(targetAltitude)` within `0.5 m` SHALL return immediately without broadcasts, calibrating once per geofence transition.
  - **REQ-CON-017.4** (*Physical Climb-Rate Clamping & Atomic DB Shift*): Barometric processing SHALL reject vertical step rates $> 30\text{ m/s}$ and execute retroactive sample/summary altitude shifts inside atomic SQLite transactions.
  - **REQ-CON-017.5** (*High-Altitude Climb Preservation & Thread-Leak Free DB Open*): `WorkoutSummariesDbHelper.onOpen` SHALL preserve legitimate high-altitude climbs (e.g. `600 m..4200 m`) with zero mutations and create zero leaked background executor threads.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `lastRawAltitude = 450.0 m`, repeated `setAltitudeCorrection(507.0)` calls, `> 30 m/s` or `> 500 m` spikes, or a `600..4200 m` climb on DB open, *When* executed, *Then* correction stays `57.0 m` without oscillating, spikes are rejected, and high-altitude profiles remain untouched.

### REQ-FIL-004: Atomic Altitude Correction [Verified]
- **Tests**: `TST-FIL-003`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-008`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `TrackerService.java`, `KnownLocationsDatabaseManager.java`, `WorkoutSamplesDatabaseManager.java`, `WorkoutSummariesDatabaseManager.java`
- **Rationale**: Ensure altitude calibration shifts keep samples, summary extrema, and ascent/descent totals 100% consistent.
- **Description**: `TrackerService` and database managers SHALL apply known-location altitude corrections atomically across previous sample points, summary min/max extrema, and recalculated total ascent/descent for the active workout.

### REQ-FIL-006: Geographical rolling averages for start altitude [Verified]
- **Tests**: `TST-FIL-002`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-008`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutSamplesDatabaseManager.java`
- **Rationale**: Filter out momentary GPS or barometric jitter at workout start when deriving start altitude extrema.
- **Description**: `WorkoutSamplesDatabaseManager` SHALL compute smoothed initial altitude extrema over the opening rolling window of recorded trackpoints rather than relying on a single noisy first sample.

### REQ-FIL-012: Stabilized VAM (Vertical Speed) Metric, Location Accuracy Gating & Indoor Drift Suppression Architecture [Verified]
- **Tests**: `TST-FIL-004`, `TST-FIL-015`, `TST-FIL-024`, `TST-FIL-102`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-004`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `VerticalSpeedAndSlopeDevice.java`, `SensorType.java`, `TimedMovingAverageFilter.kt`, `FilterManager.kt`, `BANALService.java`
- **Rationale**: Computing VAM via least-squares linear regression over a 15-second window with GPS accuracy gating, stationary/walking drift deadbands, asymmetric physical bounds `[-8000, 3000] m/h`, and source-transition/calibration filter synchronization eliminates indoor and source-switch VAM spikes without clipping fast road/alpine descents (`ATT-1621`, `ATT-1738`, `ATT-5373`, `ATT-10888`).
- **Description**:
  - **REQ-FIL-012.1.1** (*15-Second Equidistant Altitude Buffer*): `VerticalSpeedAndSlopeDevice` SHALL maintain an equidistant 1-second circular buffer of up to $N = 15$ recent altitude samples.
  - **REQ-FIL-012.1.2** (*Least-Squares Linear Regression VAM*): Over the available $M \in [2, 15]$ buffered samples, `VerticalSpeedAndSlopeDevice` SHALL compute least-squares vertical slope $\hat{\beta} = \sum w_k a_k$ and unconstrained $\text{raw\_vam} = \hat{\beta} \times 3600\text{ m/h}$.
  - **REQ-FIL-012.2** (*Horizontal Accuracy Gating*): When GNSS horizontal accuracy (`SensorType.ACCURACY`) exceeds `20.0 m`, `VerticalSpeedAndSlopeDevice` SHALL clamp vertical speed to `0 m/h`.
  - **REQ-FIL-012.3.1** (*Stationary VAM Deadband & Lift Exemption*): When horizontal speed is below `minSpeed` (`max(getSlopeMinSpeed, 0.5 m/s)`), `VerticalSpeedAndSlopeDevice` SHALL clamp $|\text{raw\_vam}| < 150\text{ m/h}$ to `0 m/h` while broadcasting vertical speeds $\ge 150\text{ m/h}$ (e.g., elevators or ski lifts).
  - **REQ-FIL-012.3.2** (*Low-Speed Walking Drift Deadband*): When moving at $0.5\text{ m/s} \le \text{speed} < 1.2\text{ m/s}$, `VerticalSpeedAndSlopeDevice` SHALL clamp $|\text{raw\_vam}| < 150\text{ m/h}$ to `0 m/h`.
  - **REQ-FIL-012.4.1** (*Athletic Flat-Terrain Noise Deadband*): When moving at $\ge 1.2\text{ m/s}$ with GPS accuracy $\le 20.0\text{ m}$, `VerticalSpeedAndSlopeDevice` SHALL clamp $|\text{raw\_vam}| < 35\text{ m/h}$ to `0 m/h`.
  - **REQ-FIL-012.4.2** (*Asymmetric Outlier VAM Bounds*): Stabilized vertical speed SHALL be clamped strictly to `[-8000, 3000] m/h` (`SensorType.MIN_VERTICAL_SPEED_MPH`..`SensorType.MAX_VERTICAL_SPEED_MPH`, `ATT-10888`).
  - **REQ-FIL-012.5** (*Active Altitude Source Transition Re-Seeding*): Upon detecting an active `SensorType.ALTITUDE` source device transition (unwrapping `ProxySensor`), `VerticalSpeedAndSlopeDevice` SHALL uniformly re-seed `cAltitudeFilter` (21s), reset its ascent/descent hysteresis anchor and trend (`mLastAltitudeSuperFiltered`, `mAscentDescentTrend = 0`), and reset the 15s history buffer with the new source's altitude, keeping standstill descent `0.0 m` and preventing negative slope/VAM spikes (`REQ-FIL-102`).
  - **REQ-FIL-012.6** (*Barometric Calibration Filter Shift Parity*): Upon `ALTITUDE_CORRECTION_INTENT`, `VerticalSpeedAndSlopeDevice` SHALL shift its timed moving-average altitude filter (`cAltitudeFilter`), its ascent/descent hysteresis anchor (`mLastAltitudeSuperFiltered`, preserving active trend), and `mAltitudeHistory` uniformly by `deltaOffset` via `shiftValues`/`shiftFilter`.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: `REQ-FIL-012` (`ATT-1621`, `ATT-1738`, `ATT-5373`), refining `.4.2`, `.5`, `.6` on `VerticalSpeedAndSlopeDevice.java` and `SensorType.java` (`ATT-10888`).
2. *Historical Origin & Commit Trace*: `5ea15fa0` (`cAltitudeSuperFilter` `300 s`), `f91352e3` (`ATT-1621`, `[-3000, 3000] m/h`), `fd97792e` (`ATT-1738`), `8d45376e` (`ATT-5373`).
3. *Root Reason for Existing Formulation*: `5ea15fa0` used a `300 s` boxcar to damp GPS/baro noise without hysteresis, and `ATT-1621` chose a symmetric `±3000 m/h` outlier ceiling that flat-clipped legitimate `-3,200..-6,000 m/h` road cycling descents; source transitions and baro shifts required synchronized filter re-seeding/shifting to prevent phantom spikes.
4. *Preservation of Core Invariants*: Deadbands (`150`/`35 m/h`), GPS accuracy gate (`20 m`), ski-lift/elevator detection ($\ge 150\text{ m/h}$), `N = 15` linear regression VAM, `+3000 m/h` climb cap, multipath glitch rejection, source-switch reseeding, barometric shift parity, and thread safety remain intact.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an altitude source switch at standstill or `ALTITUDE_CORRECTION_INTENT` with `deltaOffset = ±20.0 m`, *When* processed by `VerticalSpeedAndSlopeDevice`, *Then* filters re-seed or shift uniformly by `deltaOffset` with `mDescentSensor == 0.0 m`, `mVerticalSpeedSensor == 0 m/h`, and zero slope spikes.

### REQ-TRK-047: Cockpit Manual Altitude Calibration with Permanent Known Location Persistence and Retroactive Piecewise-Linear Drift Correction [Verified]
- **Tests**: `TST-TRK-047`
- **System Requirement(s)**: `SYSREQ-TRK-008`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `SensorSourceDialog.kt`, `SensorStatus.kt`, `AttFusedDevice.kt`, `TrackerService.java`, `LiveWorkoutSession.java`, `WorkoutSamplesDatabaseManager.java`, `WorkoutSummariesDatabaseManager.java`, `BANALServiceRepository.kt`, `KnownLocationsDatabaseManager.java`
- **Rationale**: Letting athletes calibrate altitude from the cockpit header with optional Known Location persistence and applying piecewise-linear drift correction between calibrations eliminates vertical step discontinuities (`ATT-4845`, extending `REQ-UI-199` and `REQ-CON-017`).
- **Description**:
  - **REQ-TRK-047.1.1** (*Cockpit Altitude Calibration Input*): Tapping `SensorType.ALTITUDE` in `SensorStatus` SHALL present a calibration section in `SensorSourceDialog.kt` pre-filled via `AltitudeFormatter` in the athlete's configured unit (`m`/`ft`, `Rule 36`).
  - **REQ-TRK-047.1.2** (*Optional Unmatched Known Location Save*): When not at a matched known location, the "Save as Known Location" checkbox SHALL default to `false` (`ATT-5072`) with the location name input enabled only when checked, persisting `(LatLng, refAlt, name)` (`MANUAL_USER`, `isLocked = true`) only when saved.
  - **REQ-TRK-047.1.3** (*Matched Known Location Update & Altimeter Dispatch*): When at a matched known location, `SensorSourceDialog.kt` SHALL display its name, hide the save checkbox, pre-fill its stored elevation, update `KnownLocations.db` on confirm, and dispatch `calibrateAltimeter(referenceAltitudeMeters)`.
  - **REQ-TRK-047.2.1** (*Case A Uniform Initial Calibration Shift*): When previously uncalibrated in the workout ($t_0 = \text{none}$), calibrating by $\Delta h$ at $t_1$ SHALL shift all recorded samples in $[t_{\text{start}}, t_1]$ across `WorkoutSamples.db`, `LiveWorkoutSession`, and `_currentPathPoints` uniformly by $+\Delta h$.
  - **REQ-TRK-047.2.2** (*Case B Piecewise-Linear Drift Interpolation*): When previously calibrated at $t_0 < t_1$, recalibrating by $\Delta h$ at $t_1$ SHALL interpolate $\Delta h \cdot \frac{t - t_0}{t_1 - t_0}$ over $[t_0, t_1]$ ($0$ at $t_0$, $+\Delta h$ at $t_1$) and recompute running ascent, descent, and min/max extrema.
  - **REQ-TRK-047.3** (*Calibration Timestamp & Path Continuity IPC*): `ALTITUDE_CORRECTION_INTENT` SHALL carry `ALTITUDE_CORRECTION_VALUE` and calibration timestamp `t_1` enforcing `|Delta h| <= 500 m` (`REQ-CON-017`) while keeping `_currentPathPoints` elevations aligned.
  - **REQ-TRK-047.4** (*9-Locale Calibration String Parity*): All 6 manual altitude calibration strings SHALL maintain 100% 9-locale parity.

**Acceptance Criteria (Given-When-Then)**:
• *Given* manual calibration at 1215 m (new or matched location), Case A ($\Delta h = +35\text{ m}$), or Case B ($t_0 < t_1$, $\Delta h = -18\text{ m}$), *When* confirmed, *Then* `KnownLocations.db` updates if requested and `WorkoutSamples.db`/`LiveWorkoutSession`/`_currentPathPoints` shift uniformly (Case A) or linearly (Case B) with $C^0$ continuity.

### REQ-SEN-025: Pairable Position-Based Elevation Sensor & Dedicated Spatial DEM Cache [Verified]
- **Tests**: `TST-SEN-025`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-003`, `SYSREQ-TRK-008`, `SYSREQ-DEX-008`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `AttFusedDemResolver.kt`, `DeviceType.java`, `ElevationCacheDatabaseManager.kt`, `DeviceManager.java`, `DevicesDatabaseManager.java`, `SensorSourceDialog.kt`, `MySensorManager.java`, `DatabaseSchemaRegistry.kt`, `WorkoutRepository.kt`, `ElevationSmoothingMath.kt` (`AtomicBoolean`, `Dispatchers.IO`)
- **Rationale**: A dedicated spatial cache (`ElevationCache.db`) seeded from routes/segments and Open-Meteo DEM provides weather-immune topographic elevation without mutating *Lieblingsorte* (`KnownLocations.db`) (`ATT-4859`, `ATT-5199`, `ATT-5312`).
- **Description**:
  - **REQ-SEN-025.1** (*Position-Based Elevation Device Lifecycle*): The system SHALL register `DeviceType.ALTITUDE_FROM_POSITION` (`Protocol.SMARTPHONE`, `SensorType.ALTITUDE`), manage its pairing via `DevicesDatabaseManager`, and allow selection in `SensorSourceDialog`.
  - **REQ-SEN-025.2.1** (*`ElevationCache.db` Schema & Index*): `ElevationCacheDatabaseManager` (`DB_VERSION = 1`, registered in `DatabaseSchemaRegistry`) SHALL persist quantized coordinates `(lat_e5, lon_e5, altitude, source, updated_at)` with a unique index on `(lat_e5, lon_e5)` and nearest-neighbor lookup ($\Delta\text{E5} \le 2$).
  - **REQ-SEN-025.2.2** (*Spatial Cache Source Priority*): `ElevationCacheDatabaseManager` SHALL enforce `DEM_CACHE (30) > ROUTE_SEED (20) > SEGMENT_SEED (10)`, using `CONFLICT_IGNORE` for lower-priority seeds so authoritative `DEM_CACHE` rows are never overwritten.
  - **REQ-SEN-025.3.1** (*Offline Route/Segment Seeding & Online DEM Upgrade*): The elevation subsystem SHALL seed `ElevationCache.db` from `Routes.db`/`Segments.db`, emit cached altitudes immediately for low-latency offline display, and asynchronously fetch/upgrade misses or non-`DEM_CACHE` cells via `ElevationService`.
  - **REQ-SEN-025.3.2** (*In-Flight DEM Fetch Guard*): Asynchronous DEM network queries SHALL enforce a single-flight atomic guard preventing executor queue congestion during network outages or high-frequency fixes.
  - **REQ-SEN-025.4** (*Known Locations Isolation*): Position-based DEM queries and cache updates SHALL NOT insert, modify, or delete entries in `KnownLocations.db`.
  - **REQ-SEN-025.5** (*9-Locale Device String Parity*): All 4 `ALTITUDE_FROM_POSITION` device strings SHALL maintain 100% 9-locale parity.
  - **REQ-SEN-025.6** (*2D Zero-Elevation Rejection & Self-Healing Purge*): Route/segment seeding SHALL reject 2D tracks where `abs(elevation) < 1e-4` or all elevations are zero, purging corrupt zero `ROUTE_SEED`/`SEGMENT_SEED` rows via `purgeCorruptZeroSeeds()` while preserving genuine sea-level and `DEM_CACHE` records.
  - **REQ-SEN-025.7** (*Neighbor Seed DEM Anti-Poisoning*): When a DEM fetch resolves after hitting a non-authoritative neighbor seed cell, the system SHALL update both the queried cell and the matched neighbor cell to authoritative `DEM_CACHE` (or purge corrupt zero seeds).
  - **REQ-SEN-025.8** (*Null-Altitude Extraction & Coastal Smoothing*): `WorkoutRepository.loadWorkoutDetailTelemetry` SHALL extract missing altitude values as `null` while `ElevationSmoothingMath` interpolates isolated zero dropouts when `medianAlt > 50.0 m` and preserves authentic `0.0 m` samples when `medianAlt <= 50.0 m`.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `ElevationCache.db` seeded with valid routes vs. 2D `0.0 m` routes, neighbor seed cells, or missing telemetry altitude, *When* seeding, resolving DEM, or loading workout telemetry, *Then* `0.0 m` dummy seeds are purged/rejected, neighbor cells upgrade to `DEM_CACHE`, `KnownLocations.db` stays untouched, and sea-level `0.0 m` workouts are preserved.

### REQ-SEN-026: Specialized Altitude Devices: Barometric Altimeter Naming Parity, Idempotent SQLite Migration & Educational Operation Details [Verified]
- **Tests**: `TST-SEN-026`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-008`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `strings_devices.xml` (9 locales), `strings.xml` (9 locales), `DevicesDatabaseManager.java`, `EditDeviceDialog.kt`
- **Rationale**: Standardizing barometric altimeter naming ("Altitude from Pressure" / "Höhe aus Luftdruck") and displaying pros/cons (including DEM internet requirement for uncached areas) clarifies virtual altitude sensors (`ATT-5073`, `ATT-5198`).
- **Description**:
  - **REQ-SEN-026.1** (*Barometric Altimeter 9-Locale Naming*): `devices_altitude_from_pressure` SHALL be localized as `"Altitude from Pressure"` / `"Höhe aus Luftdruck"` (and equivalents) across all 9 locales.
  - **REQ-SEN-026.2** (*Idempotent Legacy Default Name Migration*): `DevicesDatabaseManager` SHALL idempotently migrate legacy localized default-named `ALTITUDE_FROM_PRESSURE` rows (such as `"Luftdruck"` and `"Air Pressure"`) to the new localized name while preserving custom user-edited names.
  - **REQ-SEN-026.3** (*Educational Operation & Trade-Off Card*): For `ALTITUDE_FROM_PRESSURE` or `ALTITUDE_FROM_POSITION`, `EditDeviceDialog.kt` SHALL display an `OutlinedCard` explaining `"How it works"` and `"Pros & Cons"`, explicitly noting the active internet requirement for uncached DEM areas.
  - **REQ-SEN-026.4** (*9-Locale Parity & Literal Linebreaks*): All educational strings SHALL preserve literal `\n` linebreaks, Material 3 `surfaceVariant`/`onSurfaceVariant` styling, and 100% 9-locale parity.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a DB upgrade or `EditDeviceDialog` opened for `ALTITUDE_FROM_PRESSURE` / `ALTITUDE_FROM_POSITION`, *When* rendered, *Then* default names migrate without overwriting custom names, and the educational card displays trade-offs including DEM network dependency in all 9 locales.

### REQ-SEN-027: Complete Removal of Obsolete Network Location Provider & Devices.db Version 10 Migration [Verified]
- **Tests**: `TST-SEN-027`
- **System Requirement(s)**: `SYSREQ-TRK-001`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `DeviceType.java`, `DeviceManager.java`, `MySensorManager.java`, `DevicesDatabaseManager.java`, `DatabaseSchemaRegistry.kt`, `DeviceData.kt`, `UIHelper.java`, `TrainingApplication.java`, `strings_devices.xml`
- **Rationale**: Raw cell/Wi-Fi network location lacks athletic precision (50–1,500 m) and is subsumed by Google Fused (`ATT-5492`).
- **Description**:
  - **REQ-SEN-027.1** (*Network Provider Driver & UI Excision*): `SpeedAndLocationDevice_Network`, `DeviceType.SPEED_AND_LOCATION_NETWORK`, and `devices_location_Network` (all 9 locales) SHALL remain excised from codebase and device types.
  - **REQ-SEN-027.2** (*`Devices.db` v10 Cleanup Migration*): `DevicesDbHelper` (`DB_VERSION >= 10`) SHALL delete legacy `SPEED_AND_LOCATION_NETWORK` rows on upgrade without inserting them on fresh `onCreate()` and without `getSpeedAndLocationNetworkDeviceId()`.
  - **REQ-SEN-027.3** (*Schema Registry Sync*): `DatabaseSchemaRegistry` SHALL validate `DevicesDbHelper.DB_VERSION` directly (`Rule 62`).
  - **REQ-SEN-027.4** (*Traceability Parity*): `REQ-TRK-024` and `REQ-SET-083` SHALL reflect the removal of `SPEED_AND_LOCATION_NETWORK`.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `DeviceType.values()`, fresh `onCreate()`, or `oldVersion <= 9` upgrade, *When* inspected, *Then* `SPEED_AND_LOCATION_NETWORK` is absent and legacy rows are removed.

### REQ-TRK-057: Barometer Altitude Pocket-Compression Spike Rejection & Sourced DB Sync [Verified]
- **Tests**: `TST-TRK-057`
- **System Requirement(s)**: `SYSREQ-TRK-008`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `AttFusedDevice.kt`, `BarometricAltitudeFilter.kt`, `WorkoutSamplesDatabaseManager.java`
- **Rationale**: A causal non-linear filter (slew-rate limiter + 7-sample median + EMA) rejects ±20–96 m pocket-compression spikes while preserving 3,000 m/h mountain climbs and synchronizing sourced altitude columns on drift correction (`ATT-6265`, extending `REQ-CON-017` and `REQ-TRK-047`).
- **Description**:
  - **REQ-TRK-057.1.1** (*Causal Non-Linear Barometric Spike Filter*): Raw barometric altitude samples SHALL pass through `BarometricAltitudeFilter` (vertical slew limiter $|\Delta h| \le 1.2\text{ m/s}\cdot\Delta t$, 7-sample sliding median, and EMA $\alpha = 0.18$) before publishing to `mAltitudeSensor`.
  - **REQ-TRK-057.1.2** (*Mountain Climb Fidelity*): `BarometricAltitudeFilter` SHALL reject 1–2s $\pm 20\text{--}96\text{ m}$ pocket pulses while tracking continuous climbs up to $0.83\text{ m/s}$ ($3,000\text{ m/h}$) within $< 0.5\text{ m}$ lag.
  - **REQ-TRK-057.2** (*Filtered Calibration Baseline*): `setAltitudeCorrection()` and `calibrate()` SHALL anchor `mAltitudeCorrection` to `mFilteredRawAltitude` rather than an unfiltered raw pressure sample.
  - **REQ-TRK-057.3** (*Sourced-Column Retroactive Drift Sync*): `WorkoutSamplesDatabaseManager.applyAltitudeDriftCorrection()` SHALL apply the identical Case A or Case B shift to all source-attributed altitude columns matching `^ALTITUDE($| \(.*\)$)` inside the same atomic SQLite transaction.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a $+50\text{ m}$ 1s pocket spike, a 300s $0.80\text{ m/s}$ climb, or `applyAltitudeDriftCorrection(+20.0)` with sourced columns, *When* processed, *Then* step output clamps $\le 1.2\text{ m/s}$ with $\le 1.0\text{ m}$ phantom gain, the climb tracks within $\pm 0.5\text{ m}$, and all `ALTITUDE*` columns shift identically.

---

## 3. Signal Filtering, Proxy Sensors, Kinematic Odometry & HRV Engine
*Smoothing/accumulator filters, thread-safe ProxySensor delegation, sensor onboarding, EKF odometry, GNSS jitter/doppler handling, iTPMS, live MMP, and Lipponen/DFA HRV engine.*

### REQ-FIL-001: Flexible filtering (Moving Avg, Exponential Smoothing) [Verified]
- **Tests**: `TST-FIL-004`, `TST-FIL-005`, `TST-FIL-014`, `TST-UNT-004`
- **System Requirement(s)**: `SYSREQ-TRK-003`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `FilterManager.kt`, `MovingAverageFilter.kt`, `TimedMovingAverageFilter.kt`, `NumberedMovingAverageFilter.kt`, `ExponentialSmoothingFilter.kt`, `AverageFilter.kt`, `MaxValueFilter.kt`, `InstantaneousFilter.kt`
- **Rationale**: Allow smooth visualization and statistical aggregation of noisy live sensor data.
- **Description**: `FilterManager` SHALL support configurable time-windowed, sample-counted, exponential, average, maximum, and instantaneous filters over active sensor streams.

### REQ-FIL-002: Configurable smoothing factors (α) for Power [Verified]
- **Tests**: `TST-FIL-005`, `TST-FIL-015`, `TST-UNT-005`
- **System Requirement(s)**: `SYSREQ-TRK-003`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ExponentialSmoothingFilter.kt`
- **Rationale**: Balance live responsiveness against readout stability for power telemetry.
- **Description**: `ExponentialSmoothingFilter` SHALL apply a configurable smoothing factor $\alpha \in (0, 1]$ to smooth incoming power and numeric sensor streams.

### REQ-FIL-003: Calculate derived metrics (VAM, slope, pace) [Verified]
- **Tests**: `TST-FIL-004`, `TST-UNT-002`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-008`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `VerticalSpeedAndSlopeDevice.java`, `SpeedAndLocationDevice.java`
- **Rationale**: Provide derived climbing and pace metrics for live display and post-workout analysis.
- **Description**: The telemetry pipeline SHALL compute derived metrics including vertical ascent/descent speed (VAM), terrain slope percentage, and pace from filtered altitude, distance, and speed inputs.

### REQ-FIL-005: Implement "Proxy Sensors" and "Accumulator Sensors" [Verified]
- **Tests**: `TST-TRK-028`
- **System Requirement(s)**: `SYSREQ-TRK-003`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ProxySensor.java`, `MyAccumulatorSensor.java`
- **Rationale**: Provide extensible abstractions for best-source delegation and cumulative session totals.
- **Description**: The sensor framework SHALL provide `ProxySensor` for transparent best-source delegation and `MyAccumulatorSensor` for cumulative session counters and distances.

### REQ-FIL-007: Coupled Unicycle Odometry Extended Kalman Filter Engine [Verified]
- **Tests**: `TST-FUSION-001`, `TST-FIL-025`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-004`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `com.atrainingtracker.banalservice.odometry.UnicycleOdometryEkf.kt`
- **Rationale**: Fuse GNSS position/Doppler with multi-source wheel speed and gyro yaw-rate for accurate kinematics (`ATT-131`).
- **Description**:
  - **REQ-FIL-007.1** (*5-State Unicycle EKF & ENU Propagation*): `UnicycleOdometryEkf` SHALL maintain a 5-state ENU filter ($E_k, N_k, v_k, \psi_k, b_{\omega_z, k}$) propagating heading and position from bias-corrected world yaw-rate $\omega_{ENU,z}$.
  - **REQ-FIL-007.2** (*Multi-Source Fusion & RTS State Export*): `UnicycleOdometryEkf` SHALL sequentially ingest wheel speeds and GNSS Doppler with Huber outlier down-weighting, anchor heading via GNSS course-over-ground ($v > 3\text{ m/s}$), update 2D $(E, N)$ from high-confidence GNSS, and export per-step states, covariances, and transition Jacobians ($F_k$) for backward RTS smoothing.

### REQ-FIL-008: Magnetometer-Free Quaternion Body-to-World Gyro Yaw-Rate Projection [Verified]
- **Tests**: `TST-FUSION-001`
- **System Requirement(s)**: `SYSREQ-TRK-003`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `com.atrainingtracker.banalservice.odometry.QuaternionGyroProjector.kt`
- **Rationale**: Extract horizontal world yaw-rate independent of handlebar/pocket mounting angle and steel-frame magnetic distortion (`ATT-131`).
- **Description**:
  - **REQ-FIL-008.1** (*Quaternion Body-to-ENU Yaw Projection*): `QuaternionGyroProjector` SHALL rotate 3D angular velocity $\vec{\omega}_{body}$ into the world ENU frame via `TYPE_GAME_ROTATION_VECTOR` quaternions so integrated vertical yaw-rate $\omega_{ENU,z}$ resolves turn angles within $< 2^\circ$ across arbitrary pitch/roll up to $90^\circ$.
  - **REQ-FIL-008.2** (*No Accelerometer Double-Integration*): The odometry projector SHALL NOT double-integrate linear acceleration vectors into position or velocity.

### REQ-FIL-009: Continuous Odometry Dead Reckoning in GPS-Denied Environments [Verified]
- **Tests**: `TST-FUSION-002`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-004`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `com.atrainingtracker.banalservice.odometry.UnicycleOdometryEkf.kt`
- **Rationale**: Maintain trajectory continuity through tunnels, alpine valleys, and dense tree canopies (`ATT-131`).
- **Description**: During GNSS outages or degraded fixes ($\text{accuracy} > 20\text{ m}$), `UnicycleOdometryEkf` SHALL dead-reckon 2D $(E_k, N_k)$ and forward speed $v_k$ from wheel speed and world yaw-rate with $< 1.0\%$ distance error across a 45s $90^\circ$ tunnel at $8\text{ m/s}$ and resume GNSS smoothly without teleportation spikes.

### REQ-FIL-010: Gated Online Wheel Circumference Auto-Calibration [Verified]
- **Tests**: `TST-FUSION-003`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-010`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `com.atrainingtracker.banalservice.odometry.WheelCircumferenceCalibrator.kt`
- **Rationale**: Dynamically calibrate effective wheel circumference $C_{wheel}$ against 3D GNSS displacement on straight segments (`ATT-131`).
- **Description**:
  - **REQ-FIL-010.1** (*Strict Straight-Segment Gating*): `WheelCircumferenceCalibrator` SHALL update its scalar Kalman circumference estimate $C_{wheel}$ strictly when GNSS horizontal accuracy $\le 6.0\text{ m}$, speed $\ge 4.0\text{ m/s}$, world yaw-rate $|\omega_{ENU,z}| < 3.0^\circ/\text{s}$, and 3D distance $\Delta s_{3D} \ge 20\text{ m}$.
  - **REQ-FIL-010.2** (*Convergence Precision*): On qualifying straight segments, $C_{wheel}$ SHALL converge within $< 0.3\%$ of ground truth within 1,000 meters of riding.

### REQ-FIL-011: Null-Safe Sensor Filtering [Verified]
- **Tests**: `TST-FIL-001`, `TST-FIL-002`, `TST-FIL-014`, `TST-FIL-015`
- **System Requirement(s)**: `SYSREQ-TRK-003`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `MyFilter.kt`, `AverageFilter.kt`, `ExponentialSmoothingFilter.kt`, `NumberedMovingAverageFilter.kt`
- **Rationale**: Prevent crashes during sensor initialization or signal dropouts when null values arrive.
- **Description**: All sensor filter implementations SHALL accept `null` sensor readings without throwing exceptions or mutating filter accumulators into invalid states.

### REQ-FIL-013: Continuous Pre-Start Rolling Telemetry Filtering, Session Reset Isolation & Live Cockpit Metric Readiness [Verified]
- **Tests**: `TST-FIL-005`, `TST-FIL-015`
- **System Requirement(s)**: `SYSREQ-TRK-003`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ExponentialSmoothingFilter.kt`, `TimedMovingAverageFilter.kt`, `NumberedMovingAverageFilter.kt`, `AverageFilter.kt`, `MaxValueFilter.kt`, `MyFilter.kt`, `FilterManager.kt`, `VerticalSpeedAndSlopeDevice.java`
- **Rationale**: Decoupling rolling smoothing filters from recording state lets athletes preview live 3s power and VAM in `READY` while keeping session `AVG`/`MAX` totals isolated (`ATT-3222`).
- **Description**:
  - **REQ-FIL-013.1** (*Continuous Rolling Filter Updates*): `ExponentialSmoothingFilter`, `TimedMovingAverageFilter`, and `NumberedMovingAverageFilter` SHALL process non-null readings continuously across `READY`, `TRACKING`, and `PAUSED` modes.
  - **REQ-FIL-013.2** (*Filter Null-Safety Preservation*): Passing `null` to any filter's `newValue()` SHALL NOT throw exceptions or corrupt internal state (`REQ-FIL-011`).
  - **REQ-FIL-013.3** (*Cumulative Session Aggregator Pause Isolation*): `AverageFilter` and `MaxValueFilter` SHALL accumulate samples strictly when recording is active (`!isPaused()`), ignoring `READY` and `PAUSED` samples.
  - **REQ-FIL-013.4** (*Filter `reset()` Contract*): `MyFilter` SHALL expose `reset()`, clearing buffered/accumulated state across `ExponentialSmoothingFilter`, `TimedMovingAverageFilter`, `NumberedMovingAverageFilter`, `AverageFilter`, and `MaxValueFilter`.
  - **REQ-FIL-013.5** (*Session Accumulator Reset Broadcast Handling*): `FilterManager` SHALL listen for `BANALService.RESET_ACCUMULATORS_INTENT`, invoke `reset()` across all registered filters, and unregister cleanly in `shutDown()`.
  - **REQ-FIL-013.6** (*Pre-Start Derived VAM & Slope*): `VerticalSpeedAndSlopeDevice` SHALL compute and broadcast live VAM and slope from filtered altitude and speed in `READY` mode prior to workout start.

**Acceptance Criteria (Given-When-Then)**:
• *Given* sensors emitting in `READY` followed by Start (`RESET_ACCUMULATORS_INTENT`), *When* rolling and cumulative filters process samples, *Then* rolling filters and VAM display live telemetry in `READY`, `AverageFilter`/`MaxValueFilter` ignore `READY` samples, and all filters reset cleanly on start.

### REQ-FIL-014: Backend Filter Key Normalization, Runtime 'Best Sensor' Field Registration & Post-Trim Rolling Filter NaN Guard [Verified]
- **Tests**: `TST-FIL-014`
- **System Requirement(s)**: `SYSREQ-TRK-003`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `EditSensorFieldViewModel.kt`, `TrackingViewsRepository.kt`, `TimedMovingAverageFilter.kt` (`synchronized`)
- **Rationale**: Normalizing sentinel `selectedDeviceId <= 0` to `null` prevents localized `"Best Sensor"` strings from breaking filter lookup keys, and checking emptiness after `trimValues()` eliminates `0.0 / 0 = Double.NaN` (`ATT-4282`, `Rule 50`).
- **Description**:
  - **REQ-FIL-014.1** (*Sentinel Device ID Normalization*): In `EditSensorFieldViewModel.saveChanges()`, when `selectedDeviceId <= 0` ("Best Sensor"), `newSourceDeviceName` and `newSourceDeviceId` SHALL normalize to `null` before creating the `FilterData` key and persisting the tile config (`Rule 50`).
  - **REQ-FIL-014.2** (*Post-Trim Emptiness NaN Guard*): In `TimedMovingAverageFilter`, `getFilteredValue()` SHALL invoke `trimValues()` before checking emptiness and return `null` whenever no samples remain in the window instead of computing `Double.NaN`.
  - **REQ-FIL-014.3** (*Locale-Independent Best-Sensor Resolution*): Best-sensor filter normalization SHALL operate strictly on numeric sentinel IDs without coupling to localized strings or altering 9-locale resources.
  - **REQ-FIL-014.4** (*Explicit Device Binding & Thread-Safety Preservation*): Explicit device selection (`selectedDeviceId > 0`) SHALL retain exact device-bound keys and thread-safe window access without SQLite schema changes.

**Acceptance Criteria (Given-When-Then)**:
• *Given* saving a tile with `selectedDeviceId = -1` or `123L`, or calling `TimedMovingAverageFilter.getFilteredValue()` after all samples expire, *When* executed across any locale, *Then* `FilterData` receives `deviceName = null` (`-1`) or `"Stages Power"` (`123L`), and expired windows return `null` instead of `Double.NaN`.

### REQ-FIL-015: Filter Initialization State Tracking, Alpha Range Validation & Zero-Bias Elimination [Verified]
- **Tests**: `TST-FIL-015`
- **System Requirement(s)**: `SYSREQ-TRK-003`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `MaxValueFilter.kt`, `ExponentialSmoothingFilter.kt` (`synchronized`)
- **Rationale**: Tracking `mIsInitialized` eliminates artificial zero-bias on the first sample (supporting sub-zero temperatures/elevations) and enforces `0.0 < alpha <= 1.0` (`ATT-6382`).
- **Description**:
  - **REQ-FIL-015.1** (*`MaxValueFilter` First-Sample Seeding & Sub-Zero Support*): `MaxValueFilter` SHALL track initialization state (reset on `reset()`), seed `mMaxValue` directly from the first non-paused non-null sample (supporting negative values like `-5.0`), and ignore samples while paused (`REQ-FIL-013.3`).
  - **REQ-FIL-015.2** (*`ExponentialSmoothingFilter` Alpha Bounds Validation*): `ExponentialSmoothingFilter` constructor SHALL reject `alpha <= 0.0 || alpha > 1.0 || !alpha.isFinite()` with `IllegalArgumentException`.
  - **REQ-FIL-015.3** (*`ExponentialSmoothingFilter` First-Sample & Reseed Baseline*): `ExponentialSmoothingFilter` SHALL initialize `mFilteredValue` directly to the first non-null sample (and after `reseed(value)`), applying exponential weighting only on subsequent samples.
  - **REQ-FIL-015.4** (*Thread-Safe Null-Safe Filter Contract*): `MaxValueFilter` and `ExponentialSmoothingFilter` SHALL preserve thread-safe read/write/reset serialization and ignore `null` inputs (`REQ-FIL-011`).

**Acceptance Criteria (Given-When-Then)**:
• *Given* reset `MaxValueFilter` receiving `-5.0` (unpaused) or `500` (paused), or `ExponentialSmoothingFilter` with invalid `alpha` or first sample `100.0`, *When* evaluated, *Then* `-5.0` seeds max, paused `500` is ignored, invalid `alpha` throws `IllegalArgumentException`, and `100.0` seeds without 50% zero-bias.

### REQ-SEN-020: Streamlined Sensor Onboarding, Empty-State Action & Discovery Auto-Pairing [Verified]
- **Tests**: `TST-SEN-020`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-003`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ControlTrackingScreen.kt`, `TrackingTabsScreen.kt`, `DeviceListScreen.kt`, `DevicesTabbedScreen.kt`, `DeviceManager.java`, `ANTSearchForNewDevicesEngineMultiDeviceSearch.java`, `values*/strings.xml`
- **Rationale**: Guiding users from empty sensor states directly into discovery and auto-pairing explicitly scanned sensors reduces onboarding friction (`ATT-4051`, `ATT-4288`).
- **Description**:
  - **REQ-SEN-020.1** (*Start Screen Pair-Sensor Onboarding*): When `devices.isEmpty()`, `!showResearchButton`, and `searchingFor == null`, `ControlTrackingScreen` SHALL render an `OutlinedButton` (`Icons.Default.Add` + `onboarding_pair_sensor_action`) navigating to `R.id.drawer_my_sensors` (disappearing once any remote sensor is paired, while `"My Stuff"` stays collapsed by default).
  - **REQ-SEN-020.2.1** (*Empty-State Search Action in My Sensors*): When `devices.isEmpty()`, `!isSearching`, and `filterCriteria.isEmpty`, `DeviceListScreen` SHALL display `devices_empty_state_search_hint` and an `OutlinedButton` (`devices_action_search_sensors`) opening the pairing protocol sheet.
  - **REQ-SEN-020.2.2** (*Explicit Scan Lifecycle Reset*): `isSearching` SHALL reset to `false` upon search-engine `onSearchStopped()`, manual stop, or navigation disposal so the empty-state action restores reliably when no devices are found.
  - **REQ-SEN-020.3** (*Safe Auto-Pairing on Explicit User Search*): Newly discovered BLE and ANT+ sensors found during explicit user-initiated scans SHALL be inserted into `Devices.db` with `paired = true`, broadcast via discovery notification, and support immediate unpairing/deletion via the item switch and long-press menu.
  - **REQ-SEN-020.4** (*9-Locale Text-Only Action Strings*): `onboarding_pair_sensor_action`, `devices_empty_state_search_hint`, and `devices_action_search_sensors` SHALL maintain 100% 9-locale parity with zero leading `'+'` characters (`Rule 49`).

**Acceptance Criteria (Given-When-Then)**:
• *Given* zero paired sensors, empty search result, or newly scanned BLE/ANT+ peripheral, *When* rendered or discovered, *Then* onboarding/search buttons appear without duplicate `+ +`, newly scanned devices persist `paired = 1`, toggling OFF persists `paired = 0`, and all 9 locales omit leading `+`.

### REQ-SEN-021: Lock-Free Initial newValue Dispatch & Decoupled ProxySensor Monitor Lifecycle [Verified]
- **Tests**: `TST-TRK-028`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-003`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `ProxySensor.java`, `MySensorManager.java`, `SensorAndDeviceConcurrencyStressTest.kt` (`synchronized (mSourceLock)`)
- **Rationale**: Never invoking `SensorListener.newValue()` while holding `ProxySensor` or `MySensorManager` locks eliminates circular A/B lock-order deadlocks (`ATT-4096`).
- **Description**:
  - **REQ-SEN-021.1** (*Lock-Free Public `ProxySensor` Listener API*): `ProxySensor.addSensorListener()` and `removeSensorListener()` SHALL NOT synchronize on the `ProxySensor` instance monitor when delegating to `super` and `source`.
  - **REQ-SEN-021.2** (*Private Source-Lock Listener Migration*): `ProxySensor.setSourceSensor()` SHALL serialize source swaps and listener migration under a private lock object (`mSourceLock`) and release it strictly before dispatching initial `newValue()` callbacks.
  - **REQ-SEN-021.3** (*Outside-Lock Best-Sensor Updates*): `MySensorManager.registerSensor()` and `unregisterSensor()` SHALL invoke `setBestSensorForProxySensor()` strictly outside the `MySensorManager` monitor lock.

**Acceptance Criteria (Given-When-Then)**:
• *Given* 8 concurrent threads calling `registerSensor`/`unregisterSensor` and `ProxySensor.addSensorListener` whose callbacks re-query `MySensorManager`, *When* stressed for 1,000 iterations, *Then* zero deadlocks occur and `!Thread.holdsLock(proxySensor)` holds during callbacks.

### REQ-CON-027: Beat-to-Beat RR-Interval Acquisition, BLE GATT 0x2A37 Multi-RR Unpacking & ANT+ Continuity Guard [Verified]
- **Target Release**: `V5.0.0`
- **Tickets**: `ATT-3540`, `ATT-7530`
- **Tests**: `TST-CON-027`, `TST-TRK-085`
- **System Requirement(s)**: `SYSREQ-TRK-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `SensorType.java`, `BTLEHeartRateDevice.java`, `ANTHeartRateDevice.java`, `MyDevice.java`, `MySensorManager.java`, `ProxySensor.java`, `RrBeatEvent.kt`, `RrBeatListener.kt`
- **Rationale**: Lossless beat-to-beat RR unpacking and beat-count gap detection are prerequisites for Kubios-grade DFA $\alpha_1$ and rMSSD telemetry (`ATT-3540`, `ATT-7530`).
- **Description**:
  - **REQ-CON-027.1.1** (*`SensorType.RR_INTERVAL` Registration*): The system SHALL activate `SensorType.RR_INTERVAL` (`ms`, `INTEGER`, `HEART_RATE_AND_ENERGY`) with 9-locale string parity.
  - **REQ-CON-027.1.2** (*Direct `RrBeatEvent` Push Dispatch*): HR drivers SHALL push immutable `RrBeatEvent(beatTimestampMs, rrMs, rawCounter, protocol, gapBeats, artifactFlag)` events directly to `RrBeatListener` subscribers without 1-Hz polling.
  - **REQ-CON-027.2** (*BLE `0x2A37` Multi-RR Unpacking*): When `0x2A37` flag Bit 4 (`0x10`) is set, `BTLEHeartRateDevice` SHALL unpack all Little-Endian `UINT16` RR intervals ($\text{raw} \times 1000.0 / 1024.0$) after HR and optional Energy Expended bytes.
  - **REQ-CON-027.3** (*Cumulative Timestamp Reconstruction & Drift Guard*): For multi-RR BLE packets, timestamps SHALL accumulate from arrival $t_{\text{pkt}}$ and re-anchor with computed `gapBeats` whenever $|t_{\text{pkt}} - t_{\text{beat},k}| > 2000\text{ ms}$.
  - **REQ-CON-027.4** (*ANT+ Beat-Count Continuity & Gap Emission*): `ANTHeartRateDevice` SHALL compute $\Delta c = (\text{heartBeatCount} - \text{prevCount}) \pmod{256}$, emitting normal beats for $\Delta c == 1$, dropping duplicates for $\Delta c == 0$, and emitting `GAP` (`artifactFlag = 5`, `gapBeats = deltaC - 1`) for $\Delta c \ge 2$ (unless Page 4 recovers `deltaC == 2` per `REQ-SEN-046`).
  - **REQ-CON-027.5** (*Defensive Parsing & HR-Only Compatibility*): Malformed BLE packets SHALL NOT crash (`REQ-CON-014`), omitting `mRrIntervalSensor` allocation on HR-only optical sensors when Bit 4 is clear.
  - **REQ-CON-027.6.1** (*RR Sensor Teardown & Same-Device Deduplication*): `BTLEHeartRateDevice`/`ANTHeartRateDevice` `unregisterSensors()` SHALL invoke `removeSensor(RR_INTERVAL)` before clearing `mRrIntervalSensor`, ensuring `MyDevice`/`MySensorManager` replace prior same-device sensor instances cleanly on re-registration.
  - **REQ-CON-027.6.2** (*Reconnect Proxy Rebinding*): Upon registering a replacement or lazily allocated `RR_INTERVAL` sensor, `MySensorManager` SHALL immediately update `ProxySensor(RR_INTERVAL)` via `setBestSensorForProxySensor`.

**Acceptance Criteria (Given-When-Then)**:
• *Given* multi-RR BLE `0x2A37`, $> 2000\text{ ms}$ drift, ANT+ $\Delta c = 2$ gap, HR-only `flag = 0x00`, or HR strap reconnect, *When* processed, *Then* all RR intervals unpack cleanly, gaps emit `GAP`, optical HR leaves `mRrIntervalSensor` null, and reconnect rebinds `ProxySensor(RR_INTERVAL)`.

### REQ-TRK-013: GPS Speed Inactivity Watchdog, Gradual Speed Decay & Pace Nullification Architecture [Verified]
- **Tests**: `TST-TRK-005`
- **System Requirement(s)**: `SYSREQ-TRK-002`, `SYSREQ-TRK-004`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `SpeedAndLocationDevice.java`, `SpeedAndLocationDevice_GoogleFused.java`, `tools/replay_workout.py`
- **Rationale**: Decaying speed after a 10s fix gap prevents frozen velocity in tunnels/stops without false-triggering on 7–8s GNSS cadences (`ATT-2616`, `ATT-4802`).
- **Description**:
  - **REQ-TRK-013.1** (*10-Second Inactivity Watchdog*): `SpeedAndLocationDevice` SHALL monitor time since the last valid `Location` fix and engage speed decay (`mIsDecaying = true`) once elapsed time reaches `10,000 ms`.
  - **REQ-TRK-013.2** (*1-Hz 50% Speed Decay & Zero Clamp*): Every `1,000 ms` while fixes remain absent, `SpeedAndLocationDevice` SHALL halve speed (`mSpeed *= 0.5`) until `< 0.1 m/s`, clamping to `0.0 m/s` on `mSpeedSensor`.
  - **REQ-TRK-013.3** (*Pace Nullification & Zero-Division Guard*): Whenever speed is `< 0.1 m/s` or `0.0 m/s`, `mPaceSensor` SHALL emit `null` (`--:--`) without ever passing `1.0 / 0.0`.
  - **REQ-TRK-013.4** (*Immediate Fresh-Fix Recovery*): Upon a fresh valid `Location`, `SpeedAndLocationDevice` SHALL cancel pending decay ticks and assign `mSpeed` directly when recovering from decay, `mPrevLocation == null`, or `Delta t >= 3000 ms`.
  - **REQ-TRK-013.5** (*Fused Fastest Interval & Replay EOF Hygiene*): `SpeedAndLocationDevice_GoogleFused` SHALL configure `setFastestInterval(SAMPLING_TIME)` (`1000 ms`), stopping location injection and releasing mock providers at replay EOF.
  - **REQ-TRK-013.6** (*Watchdog Shutdown Cleanup*): `SpeedAndLocationDevice.shutDown()` SHALL cancel all scheduled watchdog callbacks without leaking timers.

**Acceptance Criteria (Given-When-Then)**:
• *Given* 10s GPS outage, 7–8s nominal fix cadence, or fresh fix after decay, *When* evaluated, *Then* 7–8s cadence does not decay, 10s outage decays to `0.0 m/s` (`mPaceSensor == null`) without adding phantom distance, and fresh fixes recover immediately.

### REQ-TRK-014: Successive Geodesic Location Delta Fallback for Missing GPS Bearing and Speed in SpeedAndLocationDevice [Implemented]
- **Tests**: `TST-TRK-006`
- **System Requirement(s)**: `SYSREQ-TRK-004`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `SpeedAndLocationDevice.java`, `TrackingTabsScreen.kt`
- **Rationale**: Computing bearing and speed from geodesic displacement deltas when mock/location fixes omit them enables desk replay of navigation chevrons and turn prompts (`ATT-2467`).
- **Description**:
  - **REQ-TRK-014.1** (*Geodesic Bearing Fallback & Stationary Lock*): When `location.getBearing() == 0.0f`, `SpeedAndLocationDevice` SHALL derive forward azimuth from `mPrevLocation.bearingTo(location)` if displacement $> 0.5\text{ m}$, retain the last valid bearing if stationary ($\le 0.5\text{ m}$), and preserve non-zero hardware bearings directly.
  - **REQ-TRK-014.2** (*Plausibility-Clamped Geodesic Speed Fallback*): When `location.getSpeed() == 0.0`, `mPrevLocation != null`, `delta_distance > 0.1 m`, and `0 < dt_ms < 30000`, `SpeedAndLocationDevice` SHALL compute `delta_distance / (dt_ms / 1000.0)` and accept it when $\le 70.0\text{ m/s}$ while preserving non-zero hardware speeds.
  - **REQ-TRK-014.3** (*Navigation Route-Detector Location Enrichment*): `TrackingTabsScreen` SHALL populate `location.bearing` and `location.speed` before forwarding updates to `routeSelectorViewModel.onLocationChanged(location)`.

**Acceptance Criteria (Given-When-Then)**:
• *Given* East-bound fixes 7 m apart at 1 s with zero bearing/speed, stationary fixes, or hardware bearing `180°`, *When* processed, *Then* bearing resolves to `90°` (held when stationary) and hardware bearing `180°` takes precedence.

### REQ-TRK-038: Constructor State Seeding Parity (Rule 51), Telemetry-Gated W'bal Emission (Rule 52), Stationary/Paused W/kg Alignment, and Aftermath Presentation Defense [Verified]
- **Tests**: `TST-TRK-031`
- **System Requirement(s)**: `SYSREQ-TRK-006`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `CyclingPowerMetricsDevice.java`, `TelemetryMetricUtils.kt`, `WorkoutDataMapper.kt`
- **Rationale**: Enforcing constructor/`resetSession()` parity (`Rule 51`), gating `W_PRIME_BAL` on received power telemetry (`Rule 52`), keeping paused W/kg alive, and gating aftermath W'bal charts on `hasPowerData` eliminates phantom `20.0 kJ` charts on non-power rides (`ATT-5068`).
- **Description**:
  - **REQ-TRK-038.1.1** (*Constructor & `resetSession()` State Parity*): `CyclingPowerMetricsDevice` constructors SHALL align initial `W'bal` state with `resetSession()` (`Rule 51`) and initialize `mCurrentWPrimeBalJoules = wPrimeKj * 1000.0` when `CP > 0` and `W' > 0` (else `null`).
  - **REQ-TRK-038.1.2** (*Telemetry-Gated `W_PRIME_BAL` Emission*): `CyclingPowerMetricsDevice` SHALL emit `null` for `W_PRIME_BAL` upon `resetSession()`, publishing numeric values only after valid power (`power >= 0.0`) arrives in the active session (`mActivePowerDurationSec > 0`).
  - **REQ-TRK-038.2** (*Paused/Stationary W/kg Continuity*): While suspended with configured `athleteWeightKg > 0`, `CyclingPowerMetricsDevice` SHALL continue publishing `power / athleteWeightKg` (or `0.0` when a power sensor is present with `null` reading) so `W/kg (3s)` displays `0.0` alongside `0 W`.
  - **REQ-TRK-038.3** (*Transient Dropout Value Retention*): During active non-suspended tracking, non-finite/negative/null power samples SHALL NOT overwrite `W_PRIME_BAL`, `NP`, `IF`, or `TSS` with `null`.
  - **REQ-TRK-038.4** (*Suspended Cumulative Freeze & Gated W'bal Reconstitution*): While suspended, `NP`, `Work`, `IF`, and `TSS` SHALL freeze, stepping `0 W` exponential $W'_{\text{bal}}$ reconstitution only when `mActivePowerDurationSec > 0`.
  - **REQ-TRK-038.5** (*Aftermath W'bal Power Gating*): `TelemetryMetricUtils.hasWPrimeBalData(path)` and `WorkoutDataMapper.resolveWPrimeBalSummary()` SHALL require `hasPowerData(path)` so non-power rides suppress phantom W'-Bilanz charts and summaries (`Rule 20`).

**Acceptance Criteria (Given-When-Then)**:
• *Given* a power-less bike ride with offline power meter, paused ride with `0 W`, or aftermath ride lacking power, *When* evaluated, *Then* `W_PRIME_BAL` emits `null` without phantom `20.0 kJ`, paused W/kg shows `0.0`, and aftermath hides W'-Bilanz charts.

### REQ-TRK-041: Geodesic Displacement Plausibility Gating for Distance Accumulation & Canonical Multi-Sensor Summary Filtering [Verified]
- **Tests**: `TST-TRK-041`
- **System Requirement(s)**: `SYSREQ-TRK-004`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `SpeedAndLocationDevice.java`, `TrackerService.java`
- **Rationale**: Rejecting `> 70.0 m/s` multipath jumps in distance accumulators and restricting summary totals strictly to canonical `ProxySensor` (`deviceName == null`) prevents multi-kilometer indoor distance inflation (`ATT-4843`).
- **Description**:
  - **REQ-TRK-041.1** (*Teleportation Jump Distance Clamping*): In `SpeedAndLocationDevice.onNewLocation()`, when `0 < dt_ms < 30000` and `delta_distance / (dt_ms / 1000.0) > 70.0 m/s`, `delta_distance` SHALL clamp to `0.0` for `mDistanceSensor` and `mLapDistanceSensor`, while speeds $\le 70.0\text{ m/s}$ accumulate normally.
  - **REQ-TRK-041.2** (*Canonical `deviceName == null` Summary Filtering*): In `TrackerService.sampleAndWriteToDb()`, `summaryValues` and session accumulators (`mDistanceTotal_m`, `mTimeTotal_s`, `mTimeActive_s`, `CALORIES`, `LAPS`, `ASCENDING`, `DESCENDING`) SHALL update strictly from canonical proxy sensors (`deviceName == null`), logging device-qualified streams only to `samplingValues`.
  - **REQ-TRK-041.3** (*Authoritative Summary Average Speed*): `WorkoutSummaries.SPEED_AVERAGE_mps` SHALL derive strictly from canonical `mDistanceTotal_m / mTimeActive_s`.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a `4,245 m / 1 s` multipath jump or secondary `"Google Fused"` stream at `13,377 m` vs. canonical `4,370 m`, *When* processed, *Then* the jump adds `0 m`, `DISTANCE_TOTAL_m` stores `4,370 m`, and raw columns retain both streams.

### REQ-TRK-048: Stationary GPS Jitter Suppression, Doppler Zero Preservation & Anchor Pinning [Verified]
- **Tests**: `TST-TRK-048`
- **System Requirement(s)**: `SYSREQ-TRK-004`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `SpeedAndLocationDevice.java`, `BANALServiceRepository.kt`
- **Rationale**: Preserving GNSS Doppler zero speed and pinning an anchor within $\max(3.0\text{ m}, 0.6\cdot\text{accuracy})$ prevents spiderweb tracks, creeping distance, and spinning compasses during stops (`ATT-4850`).
- **Description**:
  - **REQ-TRK-048.1** (*Doppler Zero Velocity Preservation*): When `location.hasSpeed() && location.getSpeed() <= 0.05 m/s`, `SpeedAndLocationDevice` SHALL clamp speed to `0.0 m/s` without substituting geometric speed from multipath jitter.
  - **REQ-TRK-048.2** (*Stationary Anchor Pinning & Distance Gating*): While stationary, `SpeedAndLocationDevice` SHALL maintain a stationary anchor and suppress `mDistanceSensor`/`mLapDistanceSensor` increments until displacement exceeds $\max(3.0\text{ m}, 0.6 \cdot \text{accuracy})$.
  - **REQ-TRK-048.3** (*Stationary Bearing Lock & Anchor Coordinates*): While pinned within the deadband radius, `SpeedAndLocationDevice` SHALL retain the last valid bearing and publish stabilized anchor coordinates.
  - **REQ-TRK-048.4** (*Non-Doppler Provider Deadband Fallback*): When `!location.hasSpeed()`, `SpeedAndLocationDevice` SHALL compute geometric speed and accumulate distance only when displacement exceeds $\max(3.0\text{ m}, 0.6 \cdot \text{accuracy})$.
  - **REQ-TRK-048.5** (*Spider-Map Breadcrumb Suppression*): `BANALServiceRepository` SHALL suppress appending track breadcrumbs while stationary within the deadband radius.

**Acceptance Criteria (Given-When-Then)**:
• *Given* 1–4 m GPS jitter with `getSpeed() == 0.0f` vs. displacement exceeding the deadband radius, *When* processed, *Then* `SPEED_mps == 0.0`, distance/breadcrumbs/bearing stay frozen while pinned, and motion outside the radius unpins immediately.

### REQ-TRK-050: Indirect Tire Pressure Monitoring (iTPMS) via GPS vs. Wheel Circumference Drift [Verified]
- **Tests**: `TST-TRK-050`
- **System Requirement(s)**: `SYSREQ-TRK-010`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `IndirectTpmsEstimator.kt`, `DevicesDatabaseManager.java`, `DeviceData.kt`, `EditDeviceViewModel.kt`, `SensorGridScreen.kt`, `TpmsAlertBanner.kt`, `ic_tpms_warning.xml`
- **Rationale**: Comparing straight-line 3D GNSS distance against wheel revolutions detects slow punctures and multi-day tire deflation without valve hardware (`ATT-4880`, `ATT-9950`).
- **Description**:
  - **REQ-TRK-050.1** (*Straight-Line, 3D-Slope & GNSS Gating*): `IndirectTpmsEstimator` SHALL accumulate $(\Delta s_{3D}, \Delta N_{\text{wheel}})$ windows strictly when $|\Delta\text{bearing}/\Delta t| < 3.0^\circ/\text{s}$, horizontal accuracy $\le 6.0\text{ m}$, and speed $\ge 4.0\text{ m/s}$, applying 3D slope correction $\sqrt{\Delta s_{2D}^2 + \Delta h^2}$.
  - **REQ-TRK-050.2** (*Ride-Start Baseline & Multi-Day Low-Pressure Reminder*): `IndirectTpmsEstimator` SHALL lock ride-start $C_{\text{start}}$ after $1.5\text{--}2.5\text{ km}$ of gated riding and surface a low-pressure reminder whenever stored $C_{\text{baseline}} > 0$ and $C_{\text{start}} / C_{\text{baseline}} \le 0.994$ ($-0.6\%$).
  - **REQ-TRK-050.3** (*Sliding-Window CUSUM Slow Puncture Detection*): `IndirectTpmsEstimator` SHALL monitor rolling $C_{\text{short}}(t)$ over $2.0\text{ km}$ and raise an in-ride slow-puncture warning when $C_{\text{short}} / C_{\text{start}} \le 0.990$ ($-1.0\%$).
  - **REQ-TRK-050.4** (*Persistent Fresh-Pump Baseline*): `DevicesDatabaseManager` (`DB_VERSION >= 8`) SHALL store `baselineCircumference` updated via the `"Reset Tire Pressure Baseline (Just Pumped Tires)"` action in `EditDeviceDialog`.
  - **REQ-TRK-050.5** (*Handlebar-Legible Alert Banner, Swipe-to-Dismiss & 9-Locale Parity*): `TpmsAlertBanner` SHALL render opaque amber/error-red M3 containers across 9 locales with `titleLarge` ($\ge 20\text{ sp}$ bold) / `bodyLarge` ($\ge 16\text{ sp}$), `ic_tpms_warning` ($\ge 36\text{ dp}$), a `>= 56.dp` dismiss target unclipped on `360 dp @ 1.3x`, and bidirectional `SwipeToDismissBox` without flipping the cockpit `HorizontalPager`.

**Acceptance Criteria (Given-When-Then)**:
• *Given* $-0.7\%$ ride-start drift, $-1.0\%$ in-ride drift on straight GPS segments vs. cornering/poor-GPS segments, or tapping `"Reset Tire Pressure Baseline"`, *When* evaluated, *Then* reminders/puncture warnings trigger accurately while cornering is ignored, and `Devices.db` saves `baselineCircumference`.

### REQ-TRK-055: Persistent Sensor Proxy Binding & Automatic Filter Re-Connection [Verified]
- **Tests**: `TST-TRK-055`
- **System Requirement(s)**: `SYSREQ-TRK-003`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `MySensorManager.java`, `ProxySensor.java`, `FilterManager.kt`, `BANALService.java`, `DeviceManager.java`
- **Rationale**: Retaining `ProxySensor` instances across disconnects and re-binding existing `FilterManager` filters on `SENSORS_CHANGED` prevents frozen `--` cockpit tiles after sensor reconnection.
- **Description**:
  - **REQ-TRK-055.1.1** (*Persistent `ProxySensor` Retention*): `MySensorManager` SHALL retain each `ProxySensor` in `mSensorMap` across source unregister/re-register cycles, calling `proxy.setSourceSensor(null)` when no source exists and `proxy.setSourceSensor(newBestSensor)` on rebind.
  - **REQ-TRK-055.1.2** (*Active-Source GC & Availability Check*): `computeGCDataLocked()` and `getAvailableSensorTypeSet()` SHALL check `proxy.getSourceSensor() != null` so disconnected sensors are not reported as active.
  - **REQ-TRK-055.2** (*Dynamic `FilterManager` Re-Binding*): On `createFilter()` and `BANALService.SENSORS_CHANGED`, `FilterManager` SHALL audit existing filters in `myFilterMap` and rebind any filter whose active source sensor changed or became newly available.
  - **REQ-TRK-055.3** (*Named Device Filter Re-Binding*): When a named peripheral (`deviceName != null`) reconnects or is recreated, `FilterManager` SHALL rebind device-specific filters for that device name to the new `MySensor`.
  - **REQ-TRK-055.4** (*Clean Service & DeviceManager Singleton Reset*): `BANALService.onDestroy()` SHALL reset matching active static manager references (`cDeviceManager`, `cSensorManager`, `cFilterManager`) while clearing `DeviceManager` device references in `shutDown()`.

**Acceptance Criteria (Given-When-Then)**:
• *Given* GPS/BLE sensor disconnect and reconnect or `BANALService` restart, *When* `SENSORS_CHANGED` fires, *Then* existing `MyFilter` instances rebind via persistent `ProxySensor` and resume emitting live values without recreating the Cockpit screen.

### REQ-TRK-056: Google Fused Doppler Velocity Plausibility & Movement Pinning Prevention [Verified]
- **Tests**: `TST-TRK-056`
- **System Requirement(s)**: `SYSREQ-TRK-004`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `SpeedAndLocationDevice.java`
- **Rationale**: Checking displacement against `escapeRadius` before pinning on zero/damped Google Fused Doppler speed prevents 0-to-30 km/h oscillation while moving (`ATT-6256`, refining `REQ-TRK-048`).
- **Description**:
  - **REQ-TRK-056.1** (*Displacement-Gated Stationary Pinning*): In `SpeedAndLocationDevice.onNewLocation()`, when Doppler speed is $\le \text{SPEED\_ZERO\_THRESHOLD}$, stationary pinning SHALL activate only when `mPrevLocation == null` or displacement `rawDelta <= max(3.0, 1.5 * accuracy)`.
  - **REQ-TRK-056.2** (*Damped Doppler Geometric Speed Fallback*): When `rawDelta > escapeRadius` and reported speed is absent, zero, or implausibly damped (`rawSpeed < 0.2 * calcSpeed && calcSpeed > 1.0`), `SpeedAndLocationDevice` SHALL publish geometric speed `calcSpeed` (subject to $\le 70.0\text{ m/s}$ in `REQ-TRK-041.1`).
  - **REQ-TRK-056.3** (*True Standstill Preservation*): When genuinely stationary (`rawDelta <= escapeRadius`), `SpeedAndLocationDevice` SHALL clamp speed to `0.0 m/s`, pin the anchor, suppress distance increments, and lock bearing (`REQ-TRK-048`).

**Acceptance Criteria (Given-When-Then)**:
• *Given* 8 m/s movement with `getSpeed() == 0.0f` or `0.15f` vs. true standstill within `escapeRadius`, *When* processed, *Then* moving fixes compute ~8 m/s without pinning while standstill pins immediately at `0.0 m/s`.

### REQ-TRK-058: Live Mean Maximal Power (MMP) Accumulators, Benchmark Durations (5s, 1m, 5m, 20m) & Cockpit MMP Curve Chart [Verified]
- **Tests**: `TST-TRK-058`
- **System Requirement(s)**: `SYSREQ-TRK-005`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `CyclingPowerMetricsDevice.java`, `SlidingWindowPowerAccumulator.kt`, `SensorType.java`, `MmpCurveChartMath.kt`, `MmpSensorFilterHelper.kt`, `LiveMmpCurveChart.kt`, `SensorGridScreen.kt`, `TrackingViewModel.kt`, `TrackingViewsDatabaseManager.java`, `TrackingViewsRepository.kt`, `BANALServiceRepository.kt` (`MutableStateFlow`)
- **Rationale**: Real-time 5s/1m/5m/20m MMP accumulators and a logarithmic live cockpit MMP chart with historical PR overlays give cyclists immediate interval pacing feedback (`ATT-1298`, `ATT-6688`, `ATT-9719`).
- **Description**:
  - **REQ-TRK-058.1** (*$O(1)$ Sliding-Window MMP Accumulators & Warm-Up*): `CyclingPowerMetricsDevice` SHALL maintain circular sliding-window accumulators (`5 s`, `1 m`, `5 m`, `20 m`) computing rolling means over available warm-up samples ($1 \le k < W$, `Rule 40`) without emitting blank delays.
  - **REQ-TRK-058.2** (*Rolling Mean & Session Peak Emission*): At 1 Hz, the engine SHALL update `POWER_5S`/`1M`/`5M`/`20M` and `POWER_PEAK_5S`/`1M`/`5M`/`20M`, suppressing output prior to receiving valid physical power telemetry (`Rule 52`).
  - **REQ-TRK-058.3** (*8 MMP `SensorType`s & 9-Locale Parity*): All 8 MMP `SensorType` entries SHALL be registered under `POWER_AND_PEDALING` with 100% 9-locale string parity.
  - **REQ-TRK-058.4** (*Log-Scale `LiveMmpCurveChart` & Shared Math*): `MmpCurveChartMath` and `LiveMmpCurveChart` SHALL plot `5s..20m` (expanding dynamically if wider durations exist), render single-point markers during minute 1, clamp edge labels, highlight PR breakthroughs, and avoid snapshot-state writes in composition (`Rule 66`).
  - **REQ-TRK-058.5** (*Pause Freeze & Session Reset*): Suspension (`isSuspended`) SHALL freeze window accumulators and peak tracking without ingesting `0 W`, clearing all buffers and peaks upon `resetSession()`.
  - **REQ-TRK-058.6** (*Cockpit Layout `ShowMmpCurve` & PR Reference Overlay*): `TrackingViewsDbHelper` (DB v20 `ShowMmpCurve`, default `0`) and `SensorGridScreen` SHALL persist and render `LiveMmpCurveChart` with dashed PR `referencePoints` when `showMmpCurve == true`.
  - **REQ-TRK-058.7.1** (*Automatic MMP Filter Registration*): `TrackingViewsRepository.getAllFilterData()` and `TrackingViewModel` SHALL auto-register instantaneous filters for all 8 MMP sensors whenever `showMmpCurve == true` (replaying across late `BANALService` binding).
  - **REQ-TRK-058.7.2** (*Reactive PR Benchmark State Updates*): `TrackingViewModel` SHALL combine asynchronously loaded/refreshed PR benchmarks into `loadSensorFieldStates()` so PR reference curves appear immediately without waiting for unrelated ticks.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `DB v19 -> v20` upgrade, `showMmpCurve = true` with zero manual MMP tiles, or 1-Hz power + async PR load, *When* evaluated, *Then* `ShowMmpCurve` defaults to `0`, all 8 filters auto-register, `POWER_5S` emits from $t=1\text{ s}$, `LiveMmpCurveChart` plots `5s..20m` + PR curve, and pause freezes accumulators.

### REQ-TRK-060: Lipponen & Tarvainen RR Artifact Correction, Real-Time HRV Engine & NeuroKit2 Golden Parity [Verified]
- **Tests**: `TST-TRK-060`, `TST-TRK-085`
- **System Requirement(s)**: `SYSREQ-TRK-006`, `SYSREQ-TRK-012`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `SensorType.java`, `RrArtifactFilter.kt`, `DfaCalculator.kt`, `HRVMetricsDevice.kt`, `TuningPreferencesDataStore.kt`, `PhysiologyModelsSection.kt`, `DeviceType.java`, `DeviceManager.java`, `strings_hrv.xml`
- **Rationale**: Causal and centered Lipponen & Tarvainen (2019) filtering, artifact-adjacent rMSSD exclusion, 120s 50%-overlapping DFA $\alpha_1$, and NeuroKit2 0.2.10 golden parity enable reliable autonomic pacing (`ATT-3541`, `ATT-6714`).
- **Description**:
  - **REQ-TRK-060.1** (*HRV SensorTypes & 9-Locale `strings_hrv.xml`*): `HRV_RMSSD` (`ms`), `HRV_DFA_A1`, and `HRV_ARTIFACT_RATE` (`%`) SHALL be registered under `HEART_RATE_AND_ENERGY` with 100% 9-locale parity in `strings_hrv.xml`.
  - **REQ-TRK-060.2** (*Lipponen 2019 Causal & Centered Split/Merge Filter*): `RrArtifactFilter` ($c_1 = c_2 = 5.2$) SHALL provide causal streaming (`filterLiveCausal`, 5-beat look-ahead + 90-beat trailing) and centered post-hoc modes, splitting missed beats into $k = \max(2, \text{round}(rr/med))$, merging extra short beats, and expanding `ARTIFACT_GAP` into $gapBeats + 1$ median intervals.
  - **REQ-TRK-060.3** (*Bias-Free Rolling rMSSD*): `HRVMetricsDevice` SHALL compute 60s rolling $rMSSD$ requiring $\ge 10$ successive $(i, i+1)$ pairs while excluding artifact-adjacent pairs.
  - **REQ-TRK-060.4** (*120s Overlapping DFA $\alpha_1$ & Configurable Artifact Gate*): Every 5 s, `DfaCalculator` SHALL compute DFA $\alpha_1$ ($n \in [4, 16]$, 50% overlap) on the 120s NN window, suppressing $\alpha_1$ to `null` whenever window artifact rate exceeds the configurable $3.0\%\text{--}5.0\%$ threshold (default $5.0\%$).
  - **REQ-TRK-060.5** (*Virtual HRV Device Lifecycle & Drain Clearing*): `HRVMetricsDevice` SHALL seed identical constructor/reset state (`Rule 51`), gate emission on physical RR arrival (`Rule 52`), clear outputs to `null` when `mBeatQueue` drains, and reset on `RESET_ACCUMULATORS_INTENT`.
  - **REQ-TRK-060.6** (*NeuroKit2 0.2.10 Golden Parity*): Automated verification SHALL confirm $|\Delta rMSSD| \le 0.5\text{ ms}$ and DFA $\alpha_1$ within $|\Delta\alpha_1| \le 0.02$ (clean/pre-corrected across white/threshold/pink/aerobic regimes) and $\le 0.03$ end-to-end against pinned NeuroKit2 0.2.10.

**Acceptance Criteria (Given-When-Then)**:
• *Given* ectopic/missed/gap RR series, NeuroKit2 regimes, disconnect queue drain, or artifact rate $> 5\%$, *When* processed, *Then* split/merge/gap reconstruction, causal filtering, NeuroKit2 $\alpha_1$/rMSSD tolerances, `null` clearing on drain/gate, and zero phantom emissions without RR sensors hold.

---

## 4. Tracking Service Lifecycle, Persistence, Recovery & Auto-Naming
*Foreground service lifecycle, non-blocking stop/finalization, 1-Hz sampling loop & SQLite schema handling, crash/process-restart recovery, live session rehydration, and location/cluster workout auto-naming.*

### REQ-TRK-001: Support Start, Stop, Pause with Service persistence [Verified]
- **Tests**: `TST-TRK-075`, `TST-REG-001`
- **System Requirement(s)**: `SYSREQ-TRK-003`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Integration
- **Implementation**: `TrackerService.java`, `TrainingApplication.java`
- **Rationale**: Ensure workout recording state and background collection persist reliably across UI lifecycle events.
- **Description**: `TrackerService` SHALL manage workout `START`, `PAUSE`, `RESUME`, and `STOP` lifecycle transitions while persisting active session data across background execution.

### REQ-TRK-002: Workout Lap Recording Lifecycle, Manual Splitting & Pause/Resume Neutrality [Verified]
- **Tests**: `TST-TRK-002`
- **System Requirement(s)**: `SYSREQ-TRK-003`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `TrainingApplication.java`, `TrackerService.java`, `LapsDatabaseManager.java`
- **Rationale**: Prevent 00:00:00 phantom laps on pause/resume or workout stop while keeping manual lap splitting accurate.
- **Description**:
  - **REQ-TRK-002.1** (*Pause/Resume Lap Neutrality*): `pauseTracking()` and `resumeFromPaused()` SHALL NOT broadcast `REQUEST_NEW_LAP` or create/close laps, transparently pausing and resuming active lap time and distance.
  - **REQ-TRK-002.2** (*Manual Lap Splitting*): Explicit user/smartwatch lap requests SHALL finalize and persist the active lap to `Laps.db`, broadcast `BANALService.LAP_SUMMARY`, and start lap $N+1$.
  - **REQ-TRK-002.3** (*Zero-Metric Final Lap Discard*): On `TrackerService.endWorkout()`, `createNewLap()` SHALL persist the in-progress lap strictly when `lapTime_s > 0 || lapDistance > 0.0`, discarding empty final laps.
  - **REQ-TRK-002.4** (*Defensive DB & Receiver Lap Validation*): `TrackerService.mLapSummaryReceiver` and `LapsDatabaseManager.saveLap()` SHALL reject any lap where `timeTotal <= 0 && distanceTotal <= 0.0`.
  - **REQ-TRK-002.5** (*Historical Query Zero-Lap Filtering*): `LapsDatabaseManager.getLaps` and `getLapsForWorkouts` SHALL filter `TIME_TOTAL_s > 0 OR DISTANCE_TOTAL_m > 0` so legacy zero-duration rows never appear in UI or TCX/GPX exports.

**Acceptance Criteria (Given-When-Then)**:
• *Given* pause/resume cycles, 1 manual lap at minute 10, `saveLap(0, 0.0)`, or a legacy DB zero-lap, *When* recorded or queried, *Then* zero phantom laps are stored or returned and active lap splits match recorded durations.

**Invariants**: Manual lap splitting, `REQ-TRK-001`, live pause duration updates (`REQ-UI-038`), and TCX/GPX export parity (`REQ-DAT-012`) preserved.

### REQ-TRK-003: Use WakeLocks during active tracking [Verified]
- **Tests**: `TST-TRK-025`, `TST-TRK-026`, `TST-REG-001`
- **System Requirement(s)**: `SYSREQ-TRK-005`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `TrackerService.java`
- **Rationale**: Prevent CPU sleep from interrupting 1-Hz sampling and sensor polling during screen-off workouts.
- **Description**: `TrackerService` SHALL acquire a partial `PowerManager.WakeLock` during active tracking and release it deterministically once finalization completes.

### REQ-TRK-004: Automatically guess Sport Type and Equipment [Implemented]
- **Tests**: `TST-MAN-001`, `TST-UNT-003`
- **System Requirement(s)**: `SYSREQ-TRK-003`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: On-Device Manual
- **Implementation**: `EquipmentAndSportTypeDiscoveryManager.kt`, `TrackerService.java`
- **Rationale**: Minimize manual post-workout tagging by inferring sport type and matching equipment from active sensors.
- **Description**: The tracking finalization pipeline SHALL automatically infer the workout sport type and associated equipment from the sensors active during the session.

### REQ-TRK-005: Implement session recovery ("Resume from Crash") [Verified]
- **Tests**: `TST-TRK-018`, `TST-TRK-023`, `TST-STR-001`
- **System Requirement(s)**: `SYSREQ-TRK-005`, `SYSREQ-TRK-013`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Integration
- **Implementation**: `TrackerService.java`, `StartOrResumeDialog`
- **Rationale**: Protect active workout data against OS process termination or unexpected crashes.
- **Description**: The application SHALL detect unfinished workout sessions on startup or service recreation and support resuming the interrupted session without losing recorded totals or samples.

### REQ-TRK-006: Support sport-specific search triggers [Implemented]
- **Tests**: `TST-MAN-001`
- **System Requirement(s)**: Derived (SW-only) — Internal software tracking cockpit state and UI coordination
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: On-Device Manual
- **Implementation**: `TrainingApplication.java`
- **Rationale**: Ensure relevant sensors are searched when the athlete switches active sport type.
- **Description**: `TrainingApplication` SHALL trigger sport-specific sensor discovery when the athlete changes the selected activity profile prior to tracking.

### REQ-TRK-007: Deterministic 1Hz sampling rate during recording [Verified]
- **Tests**: `TST-TRK-019`, `TST-REG-001`
- **System Requirement(s)**: `SYSREQ-TRK-003`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `TrackerService.java`, `ClockDevice.java`
- **Rationale**: Provide a consistent 1-Hz time base for live metrics, charts, and FIT/TCX/GPX exports.
- **Description**: `TrackerService` SHALL sample active telemetry and persist trackpoint rows at a deterministic 1-Hz cadence driven by `ClockDevice` during active recording.

### REQ-TRK-008: Align session averages with core summary metrics [Verified]
- **Tests**: `TST-TRK-022`, `TST-STR-004`
- **System Requirement(s)**: `SYSREQ-TRK-005`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `TrackerService.java`
- **Rationale**: Keep background summary metrics (`SPEED_AVERAGE_mps`) aligned with canonical active totals.
- **Description**: `TrackerService` SHALL synchronize session extrema averages with canonical `WorkoutSummaries` summary totals (`mDistanceTotal_m / mTimeActive_s`).

### REQ-TRK-009: Total Time Persistence [Verified]
- **Tests**: `TST-TRK-002`, `TST-REG-007`
- **System Requirement(s)**: `SYSREQ-TRK-003`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `TrackerService.java`
- **Rationale**: Elapsed wall-clock workout duration must continue advancing even while active recording is paused.
- **Description**: `TrackerService` SHALL continue updating `TIME_TOTAL_s` in `WorkoutSummaries` while tracking is in `PAUSED` state.

### REQ-TRK-010: Live Tracking Finalization Event Dispatch [Implemented]
- **Tests**: `TST-TRK-008`, `TST-TRK-022`
- **System Requirement(s)**: `SYSREQ-TRK-003`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `TrackerService.java`, `WorkoutRepository.kt`, `PeriodsRepository.kt`
- **Rationale**: Trigger reactive workout list, period rollup, and cluster updates upon workout completion.
- **Description**:
  - **REQ-TRK-010.1** (*Finalization Intent Broadcasts*): Upon `endWorkout()`, `TrackerService` SHALL broadcast `WORKOUT_UPDATED_INTENT` (`WORKOUT_ID`) via `LocalBroadcastManager` and package-targeted `TRACKING_FINISHED_INTENT`.
  - **REQ-TRK-010.2** (*Reactive Repository & Period Rollup*): Downstream subscribers (`WorkoutRepository`, `PeriodsRepository`, `WorkoutClusterEngine`) SHALL consume the finalization broadcast to update workout caches and Day/Week/Month/Year period summaries.

**Acceptance Criteria**:
• *Given* an active session finishing via `endWorkout()`, *When* finalized, *Then* `LocalBroadcastManager` dispatches `WORKOUT_UPDATED_INTENT` with `WORKOUT_ID = mWorkoutID`, updating `PeriodsRepository`.

**Invariants**: Intent names, extras, and system-level receivers preserved.

### REQ-TRK-011: Intelligent Workout Auto-Naming based on Recognized Start and Destination Lieblingsorte [Verified]
- **Tests**: `TST-TRK-003`
- **System Requirement(s)**: Derived (SW-only) — Software workout title auto-naming from recognized start/destination locations.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `TrackerService.java`, `WorkoutAutoNamingHelper.kt`, `WorkoutClusterEngine.kt`, `KnownLocationsDatabaseManager.java`
- **Rationale**: Generate meaningful localized workout titles from recognized *Lieblingsorte* when no existing Route Cluster matches (`ATT-1398`).
- **Description**:
  - **REQ-TRK-011.1** (*Start/End Known Location Lookup*): When finalizing an unclustered workout (`suggestion == null`), `TrackerService` SHALL resolve start and end coordinates against `KnownLocationsDatabaseManager.getMyLocation(...)`.
  - **REQ-TRK-011.2.1** (*Round-Trip, Point-to-Point & Single-End Title Formatting*): `WorkoutAutoNamingHelper` SHALL format localized sport-specific titles for round trips (`Run/Ride/Loop from %1$s`), point-to-point (`Run/Ride/Activity from %1$s to %2$s`), start-only, and destination-only matches, retaining `mBaseFileName` when neither matches.
  - **REQ-TRK-011.2.2** (*Cluster Proposal Seeding*): When seeding a new Route Cluster starting at a known location, `WorkoutClusterEngine` SHALL default the cluster name to `"Loop from %1$s"` / `"Runde ab %1$s"`.
  - **REQ-TRK-011.3** (*Cluster Precedence & Manual Rename Immutability*): Existing route cluster matches (`suggestion != null`) SHALL take precedence over location auto-naming while keeping manual user edits (`WorkoutRepository.setWorkoutName`) immutable.

**Acceptance Criteria (Given-When-Then)**:
• *Given* unclustered round-trip, point-to-point, cluster-matched, or wilderness workouts, *When* finalized, *Then* localized titles (`"Lauf ab Zuhause"`, `"Fahrt von Zuhause nach Büro"`), cluster names, or default filenames apply accordingly across all 9 locales.

### REQ-TRK-012: Distance-Enriched Auto-Generated Workout Names for Start-Location Sessions [Verified]
- **Tests**: `TST-TRK-004`
- **System Requirement(s)**: Derived (SW-only) — Software distance-enriched workout title auto-naming heuristic.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `TrackerService.java`, `WorkoutAutoNamingHelper.kt` (`@JvmOverloads`)
- **Rationale**: Differentiate repeated loops/runs departing from Home or Office by appending formatted distance (`ATT-2247`, extending `REQ-TRK-011`).
- **Description**:
  - **REQ-TRK-012.1** (*Backward-Compatible Total Distance Parameter*): `WorkoutAutoNamingHelper.generateWorkoutName()` SHALL accept `distanceTotalMeters: Double = 0.0` (with Java-compatible overloads) passed from `TrackerService`'s `mDistanceTotal_m`.
  - **REQ-TRK-012.2** (*Unit-Aware Distance Formatting*): For Case 2 (Round Trip) and Case 3 (Start-Only) with `distanceTotalMeters > 0.0`, distance SHALL format in active Metric (`km`) or Imperial (`mi`) units (`%.1f` under `10.0`; `%.0f` within `0.05` of integer or `%.1f` at $\ge 10.0$).
  - **REQ-TRK-012.3** (*9-Locale Distance Templates*): `workout_name_run_from_with_distance`, `workout_name_ride_from_with_distance`, `workout_name_activity_from_with_distance`, and `workout_name_round_trip_with_distance` SHALL maintain 100% 9-locale `%1$s`/`%2$s` parity.
  - **REQ-TRK-012.4** (*Point-to-Point, Destination-Only & Zero-Distance Exclusions*): Point-to-point (Case 1), destination-only (Case 4), `distanceTotalMeters <= 0.0`, cluster matches, and manual renames SHALL NOT append the distance suffix.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a 42 km ride from `Zuhause`, 8.2 km run from `Büro`, 26.2 mi Imperial run, or 15 km point-to-point ride, *When* finalized, *Then* titles format `"Radfahrt ab Zuhause (42 km)"`, `"Lauf ab Büro (8,2 km)"`, `"Run from Home (26.2 mi)"`, and `"Fahrt von Zuhause nach Büro"` respectively.

### REQ-TRK-015: Permission-Gated Foreground Service Types in TrackerService [Verified]
- **Tests**: `TST-TRK-007`, `TST-TRK-025`, `TST-TRK-026`
- **System Requirement(s)**: `SYSREQ-TRK-005`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `TrackerService.java`
- **Rationale**: Evaluating held permissions before `startForeground` prevents Android 14+ `SecurityException` crashes (`ATT-2972`, later simplified to `location`-only in `REQ-TRK-022`).
- **Description**: `TrackerService` SHALL gate foreground service type derivation on granted runtime permissions so unpermitted FGS types never trigger `SecurityException` or falsely set `mTrackingInterrupted = true` during service startup.

**Acceptance Criteria (Given-When-Then)**:
• *Given* Android 14+ without health/optional permissions, *When* `TrackerService.onStartCommand()` promotes to foreground, *Then* no `SecurityException` is thrown and tracking proceeds cleanly.

### REQ-TRK-016: Guaranteed Workout Finalization and Unconditional Completion Broadcast on Stop [Verified]
- **Tests**: `TST-TRK-008`
- **System Requirement(s)**: `SYSREQ-TRK-005`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `TrackerService.java`
- **Rationale**: Guaranteeing `FINISHED = 1` and `TRACKING_FINISHED_INTENT` even when auxiliary finalization steps fail prevents phantom crash-recovery dialogs (`ATT-2972`).
- **Description**:
  - **REQ-TRK-016.1** (*Finalization Invocation on Stop*): In `TrackerService.onDestroy()`, whenever a workout row was created (`mWorkoutID > 0`), `endWorkout()` SHALL execute regardless of `mTrackingInterrupted` unless initial table creation aborted before row allocation.
  - **REQ-TRK-016.2** (*Guaranteed `FINISHED = 1` & Completion Broadcast*): `endWorkout()` SHALL isolate auxiliary steps in `try/finally` so committing `WorkoutSummaries.FINISHED = 1` and broadcasting `TRACKING_FINISHED_INTENT` with `WORKOUT_ID` execute even if subsidiary steps fail, preventing false `hasUnfinishedWorkout()` prompts.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an active workout (`mWorkoutID > 0`) encountering a subsidiary export/device persistence fault during stop, *When* finalized, *Then* `FINISHED = 1` commits, `TRACKING_FINISHED_INTENT` fires, and next launch reports `hasUnfinishedWorkout() == false`.

### REQ-TRK-017: Guaranteed Defensive Location Device Initialization on Tracking Startup and BANAL Connection [Verified]
- **Tests**: `TST-TRK-009`
- **System Requirement(s)**: `SYSREQ-TRK-004`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `TrackerService.java`, `BANALService.java`, `DeviceManager.java`, `TrainingApplication.java`
- **Rationale**: Calling `checkOrInitializeLocationDevices()` across service binding, startup, and `BANALService.onCreate()` prevents zero-distance trackpoints after fresh permission grants (`ATT-3045`).
- **Description**:
  - **REQ-TRK-017.1** (*Pre-Flight & Service-Connect Location Init*): `TrackerService` (`mBanalConnection.onServiceConnected()` prior to `onSearchingFinished()`, and `onStartCommand()`) and `TrainingApplication.startTracking()` SHALL invoke `BANALService.checkOrInitializeLocationDevices()`.
  - **REQ-TRK-017.2** (*`BANALServiceComm` & `onCreate()` Location Init*): `BANALService.onCreate()` SHALL expose `checkOrInitializeLocationDevices()` via `BANALServiceComm` and invoke it immediately after creating `cDeviceManager`.
  - **REQ-TRK-017.3** (*Idempotent Instantiation & Location Re-Registration*): `DeviceManager.checkOrInitializeLocationDevices()` SHALL instantiate paired `GPS` / `GoogleFused` / `AttFused` devices whenever location permissions are granted and re-register location listener updates if providers recover.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a fresh install granting `ACCESS_FINE_LOCATION` right before Start, *When* `TrackerService` binds `BANALService`, *Then* location devices instantiate before `onSearchingFinished()`, `getGCDataString()` includes location flags, and `WorkoutSamples.db` records coordinates and distance.

### REQ-TRK-022: Minimal Single-Type (`location`) Foreground Service Architecture & Elimination of Redundant FGS Permissions [Verified]
- **Tests**: `TST-TRK-014`
- **System Requirement(s)**: `SYSREQ-TRK-005`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `app/src/main/AndroidManifest.xml`, `TrackerService.java`, `MergedManifestFgsAuditTest.kt`, `TrackerServiceFGSTypeTest.kt`
- **Rationale**: Removing dead/unused `FOREGROUND_SERVICE_HEALTH`, `FOREGROUND_SERVICE_CONNECTED_DEVICE`, and `FOREGROUND_SERVICE_DATA_SYNC` declarations minimizes Google Play FGS policy overhead (`ATT-10168`, amending `REQ-CON-019` and `REQ-TRK-015`).
- **Description**:
  - **REQ-TRK-022.1** (*Minimal Play-Declarable FGS Permissions*): `AndroidManifest.xml` and merged manifests SHALL declare `FOREGROUND_SERVICE` and `FOREGROUND_SERVICE_LOCATION` while omitting `FOREGROUND_SERVICE_CONNECTED_DEVICE`, `FOREGROUND_SERVICE_HEALTH`, and `FOREGROUND_SERVICE_DATA_SYNC`.
  - **REQ-TRK-022.2** (*Service `foregroundServiceType` Declarations*): `TrackerService` SHALL declare strictly `android:foregroundServiceType="location"`, omitting `foregroundServiceType` from `BANALService` and keeping `shortService` on `WorkoutPostProcessingService`.
  - **REQ-TRK-022.3** (*Runtime `determineForegroundServiceType()` Simplification*): `TrackerService.determineForegroundServiceType()` SHALL return strictly `ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION` across all API levels with unreachable `hasHealthPermission()` removed.
  - **REQ-TRK-022.4** (*Background Recording & WakeLock Preservation*): Single-type `location` FGS promotion SHALL preserve uninterrupted background tracking, `START_STICKY` recovery, BLE/ANT+ ingestion, and `PARTIAL_WAKE_LOCK` upkeep with zero `SecurityException`.

**Acceptance Criteria (Given-When-Then)**:
• *Given* merged debug/release manifests and `TrackerService.determineForegroundServiceType()` on API 26–37, *When* audited, *Then* only `FOREGROUND_SERVICE_LOCATION` (`location` on `TrackerService`, `shortService` on `WorkoutPostProcessingService`) is declared and returned.

### REQ-TRK-024: Google Fused & Topographic DEM Priority Ordering in `MySensorManager`, Enum Declaration Alignment & `LINE_DISTANCE_m` Priority [Verified]
- **Tests**: `TST-TRK-016`
- **System Requirement(s)**: `SYSREQ-TRK-004`, `SYSREQ-DEX-008`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `MySensorManager.java`, `DeviceType.java`, `DevicesDatabaseManager.java`, `MySensorManagerPriorityTest.kt`
- **Rationale**: Explicit priority lists in `MySensorManager` ensure dedicated hardware sensors supersede GNSS/Fused, DEM supersedes barometer when paired, and fresh installs default to Google Fused when Play Services is available (`ATT-3961`, `ATT-4375`, `ATT-5491`, `ATT-5492`, `ATT-6264`).
- **Description**:
  - **REQ-TRK-024.1** (*`SPEED_PRIORITY`, `ALTITUDE_PRIORITY` & `LOCATION_PRIORITY` Lists*): `MySensorManager` SHALL enforce `SPEED_PRIORITY = [RUN_SPEED, BIKE_SPEED, BIKE_SPEED_AND_CADENCE, BIKE_POWER, GOOGLE_FUSED, GPS]`, `ALTITUDE_PRIORITY = [ALTITUDE_FROM_POSITION, ALTITUDE_FROM_PRESSURE, GOOGLE_FUSED, GPS]`, and `LOCATION_PRIORITY = [GOOGLE_FUSED, GPS]`.
  - **REQ-TRK-024.2** (*`ProxySensor` Retention & $O(1)$ Source Upgrade/Downgrade*): `MySensorManager` SHALL retain active `ProxySensor` instances across source changes, dynamically upgrading/falling back in bounded $O(1)$ time over the `EnumMap` priority list and keeping `SensorType.SENSORS` accurate.
  - **REQ-TRK-024.3** (*`DeviceType` Location Enum Alignment*): `DeviceType.java` SHALL declare `SPEED_AND_LOCATION_GPS` before `SPEED_AND_LOCATION_GOOGLE_FUSED` for deterministic ordinal ordering.
  - **REQ-TRK-024.4** (*`LINE_DISTANCE_m` Location Priority*): `MySensorManager` SHALL register `LOCATION_PRIORITY` for `SensorType.LINE_DISTANCE_m` so `GOOGLE_FUSED` takes precedence over `GPS`.
  - **REQ-TRK-024.5** (*Canonical `getPriorityRank()` Helper*): `MySensorManager.getPriorityRank(sensorType, deviceType)` SHALL return the 0-based priority index across `LOCATION_PRIORITY`, `SPEED_PRIORITY`, `ALTITUDE_PRIORITY`, `CADENCE`, and single-device sensors (`1000 + ordinal` if absent, `Integer.MAX_VALUE` if null).
  - **REQ-TRK-024.6** (*Fresh-Install Location Default Pairing*): `DevicesDatabaseManager.addLocationDevicesToDb` SHALL insert `GPS` then `GOOGLE_FUSED`, defaulting `GOOGLE_FUSED` paired when Play Services is available (or `GPS` paired on de-Googled devices) without altering existing upgrades (`oldVersion > 6`).

**Acceptance Criteria (Given-When-Then)**:
• *Given* `MySensorManager` with `GPS`, `GOOGLE_FUSED`, and `BIKE_SPEED`, `getPriorityRank`, or fresh `Devices.db` creation with/without Play Services, *When* evaluated, *Then* priority ranks (`BIKE_SPEED > GOOGLE_FUSED > GPS`), `ProxySensor` retention, `SENSORS` string `"-DS----AG--"`, and fresh pairing defaults hold.

### REQ-TRK-025: Deterministic `AdbGpsInjector` Mock Provider Lifecycle Bound to `PLAYING` State in `tools/replay_workout.py` [Implemented]
- **Tests**: `TST-TRK-017`
- **System Requirement(s)**: `SYSREQ-TRK-004`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `tools/replay_workout.py`, `tools/test_replay_workout.py`
- **Rationale**: Binding ADB mock location providers strictly to `PLAYING` restores hardware GNSS immediately on pause, stop, or unplug (`ATT-3961`, `ATT-3971`, amending `REQ-TOOL-002`).
- **Description**:
  - **REQ-TRK-025.1** (*Proactive Startup & `--cleanup` Provider Removal*): On startup while `STOPPED` and under `--cleanup`, `AdbGpsInjector` SHALL remove lingering `gps`, `network`, and `fused` mock test providers without registering new ones.
  - **REQ-TRK-025.2** (*Lazy `PLAYING` Registration & Immediate `PAUSED`/`STOPPED`/`EOF` Release*): `AdbGpsInjector` SHALL register mock providers lazily only when entering `PLAYING` (`not is_killed`) and immediately invoke `release_providers()` on `PAUSED`, `STOPPED`, `kill_gps(True)`, `EOF`, or `teardown()`.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `AdbGpsInjector.setup()` at startup vs. `PLAYING` transitioning to `PAUSED`/`STOPPED`/`EOF`, *When* executed, *Then* providers stay unregistered at startup and are immediately removed (`remove-test-provider`) on pause/stop/EOF.

### REQ-TRK-026: Resumed Workout Sample Table Resolution, Asynchronous BANAL Binding Barrier, and Sample Write Error Surfacing in `TrackerService` [Verified]
- **Tests**: `TST-TRK-018`
- **System Requirement(s)**: `SYSREQ-TRK-013`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Integration
- **Implementation**: `TrackerService.java`, `WorkoutSamplesDatabaseManager.java`, `TrackerServiceResumeTest.kt`
- **Rationale**: Ensuring `mSamplesTableName` is recomputed in `applyResumedState()`, guarded against `"\"null\""`, and ordered before `createNewLap()` prevents resumed workouts from losing 1-Hz samples when `BANALService` binds asynchronously (`ATT-3980`).
- **Description**:
  - **REQ-TRK-026.1** (*Resume Sample Table Resolution*): `TrackerService.applyResumedState(state)` SHALL immediately compute `mSamplesTableName = WorkoutSamplesDatabaseManager.getTableName(mBaseFileName)` and complete `mTableInitializationFuture`.
  - **REQ-TRK-026.2** (*Non-Null `getTableName` Guard*): `WorkoutSamplesDatabaseManager.getTableName` SHALL throw `IllegalArgumentException` on `null`, blank, or `"null"`, with `onStartCommand()` invoking it only for non-blank `mBaseFileName`.
  - **REQ-TRK-026.3.1** (*Table Initialization Future & Reusable Handle Cancellation*): `onStartCommand()` SHALL initialize an incomplete `mTableInitializationFuture` completed only upon table creation or `applyResumedState()`, with reusable `cancelTrackerHandle()` teardown (`ATT-5827`).
  - **REQ-TRK-026.3.2** (*Ordered `onServiceConnected()` Resume Recreation*): When resuming in `onServiceConnected()`, `recreateValuesWhenResuming()` SHALL run before `createNewLap()` and `onSearchingFinished()`, triggering `notifyTrackingStarted(mWorkoutID)` once restored while awaiting `mTableInitializationFuture` on altitude corrections.
  - **REQ-TRK-026.4** (*Invalid Table Name & SQLite DDL Error Surfacing*): `sampleAndWriteToDb()` SHALL abort and log errors on invalid `mSamplesTableName`, whereas `handleMissingColumns()` logs and rethrows non-missing-column or `ALTER TABLE` failures.

**Acceptance Criteria (Given-When-Then)**:
• *Given* deferred `BANALService` binding on `RESUME_BY_USER`/`RESUME_SERVICE_RECREATION`, or `getTableName(null/"null")`, *When* connected or invoked, *Then* `recreateValuesWhenResuming()` runs first, `mSamplesTableName` resolves to `"\"<BASE_FILE_NAME>\""`, and invalid table names throw `IllegalArgumentException`.

### REQ-TRK-027: Fault-Tolerant 1 Hz Sampling Loop, Clock Timer Exception Guard, and Volatile `BANALServiceComm` Snapshot Concurrency Safety [Verified]
- **Tests**: `TST-TRK-019`
- **System Requirement(s)**: `SYSREQ-TRK-006`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `TrackerService.java`, `ClockDevice.java`, `DeviceManager.java`, `TrackerServiceResilienceTest.kt`, `ClockDeviceResilienceTest.kt`
- **Rationale**: Catching `Throwable` inside periodic loops and snapshotting volatile `mBanalService` prevents single-tick faults or concurrent unbinds from killing the 1-Hz timer (`ATT-3981`).
- **Description**:
  - **REQ-TRK-027.1** (*1-Hz Sampling Loop Exception Barrier*): `TrackerService.tracker.run()` SHALL catch `Throwable`, increment `mSamplingErrorCount`, and log the error so subsequent 1-Hz ticks keep executing.
  - **REQ-TRK-027.2** (*Volatile `mBanalService` & Per-Tick Snapshot*): `TrackerService.mBanalService` SHALL be `volatile`, snapshotted once per tick and across lifecycle readers (`sampleAndWriteToDb`, `updateActiveSessionDevices`, `evaluateAutoPauseTick`, `createNewLap`, `endWorkout`, `finalizeLiveSession`), preserving a parameterless `sampleAndWriteToDb()` overload.
  - **REQ-TRK-027.3** (*`ClockTimeTask` Exception Barrier*): `ClockDevice.ClockTimeTask.run()` SHALL catch `Throwable`, increment `mClockTimerErrorCount`, and log the error so the 1-Hz clock timer survives transient faults.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an unchecked exception inside one `TrackerService.tracker` or `ClockTimeTask` tick, *When* subsequent seconds elapse, *Then* error counters increment and 1-Hz sampling and time sensors keep advancing.

### REQ-TRK-029: Safe SQLite Column Identifier Escaping for Custom Device Names & Rate-Limited Sample Insert Failure Telemetry in `TrackerService` [Verified]
- **Tests**: `TST-TRK-021`
- **System Requirement(s)**: `SYSREQ-TRK-003`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `TrackerService.java`, `TrackerServiceDeviceNameQuotingTest.kt` (`AtomicInteger`)
- **Rationale**: SQL-standard double-quoting (`"..."` with `""` escaping) prevents apostrophes/quotes in custom sensor names from breaking `INSERT`/`ALTER TABLE` while rate-limiting failure logs (`ATT-3985`).
- **Description**:
  - **REQ-TRK-029.1** (*SQL Double-Quote Identifier Escaping & Unquoting*): `TrackerService.quoteSqlColumnIdentifier` and `unquoteSqlColumnIdentifier` SHALL wrap identifiers in `"..."` escaping embedded `"` as `""` and strip only outer quote delimiters without corrupting internal apostrophes (`'`) or quotes (`"`).
  - **REQ-TRK-029.2** (*Coordinated 3-Point Identifier Handling*): `TrackerService` SHALL apply `quoteSqlColumnIdentifier` on `sampleAndWriteToDb` device column keys, `unquoteSqlColumnIdentifier` before column-existence lookup in `handleMissingColumns`, and `quoteSqlColumnIdentifier` in `ALTER TABLE ... ADD COLUMN` DDL.
  - **REQ-TRK-029.3** (*Rate-Limited Sample Insert Failure Counter*): `TrackerService` SHALL increment `mSampleInsertFailureCount` on every 1-Hz sample insert failure and log `Log.e` on the first 3 failures and every 60th failure thereafter.

**Acceptance Criteria (Given-When-Then)**:
• *Given* devices named `"Rainer's HRM"` / `"Pro \"2\" Power"` or 65 consecutive insert failures, *When* sampled, *Then* dynamic columns and 1-Hz rows persist with 0 SQL errors, `getSampleInsertFailureCount() == 65`, and `Log.e` fires at ticks 1, 2, 3, and 60.

### REQ-TRK-030: Fault-Isolated Workout Finalization, Dedicated `FINISHED=1` Commit, Defensive `AccumulatedSensorTypeSet` Copy, Zero-Duration Average Speed Guard & Custom Name Sovereignty (`ATT-3986`, `ATT-10914`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-TRK-022`, `TST-TRK-025`, `TST-TRK-026`
- **System Requirement(s)**: `SYSREQ-TRK-003`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `TrackerService.java`, `MySensorManager.java`, `PostWorkoutFinalizer.kt`, `PostTrimMetadataRecomputer.kt`, `WorkoutClusterEngine.kt`, `TrackerServiceFinalizationTest.kt`, `PostWorkoutFinalizerTest.kt` (`synchronized`)
- **Localization Parity**: `N/A - 0 UI string changes`
- **Rationale**: Committing `FINISHED = 1` first in its own transaction, guarding auxiliary/finalization sub-steps, copying `mAccumulatedSensorTypeSet`, returning `0.0` at `0 s` active time, and honoring explicit user-authored workout names and manual cluster assignments prevents rolled-back workouts, `NaN` speeds, and overwritten athlete titles (`ATT-3986`, `ATT-10914`).
- **Description**:
  - **REQ-TRK-030.1** (*Dedicated `FINISHED = 1` Transaction First*): `TrackerService.endWorkout()` SHALL commit `WorkoutSummaries.FINISHED = 1` first in its own minimal transaction before executing `try/catch`-isolated auxiliary summary updates.
  - **REQ-TRK-030.2** (*Thread-Safe Defensive `AccumulatedSensorTypeSet` Copy*): `MySensorManager.getAccumulatedSensorTypeSet()` SHALL return a defensive `HashSet` copy under thread-safe synchronization alongside `notifyNewSensor()`, preventing `ConcurrentModificationException`.
  - **REQ-TRK-030.3** (*Zero-Duration Average Speed Guard*): `TrackerService.averageSpeedCalculateable()` and `getAverageSpeed()` SHALL require `mTimeActive_s > 0` and finite `mDistanceTotal_m >= 0.0`, returning `0.0` otherwise (never `NaN`/`Infinity`).
  - **REQ-TRK-030.4** (*Fault-Isolated Priority-Ordered `finalizeLiveSession()`*): `finalizeLiveSession()` SHALL snapshot `mBanalService` once at entry and run independently guarded steps in order: (1) map polyline & streams, (2) positions/extrema/max-line distance, (3) aerobic efficiency & power metrics, (4) `guessCommuteAndTrainer()`, and (5) identity/clustering/auto-naming.
  - **REQ-TRK-030.5** (*Custom Workout Name & Manual Cluster Sovereignty in Live Finalization*, `ATT-10914`): When a live workout carries a non-blank trimmed title differing from its file base name, live finalization SHALL preserve that custom title across high- and low-confidence route-cluster matching, *Lieblingsorte* naming, and milestone evaluation while still assigning a matched route cluster unless a positive cluster ID is already manually set (and auto-naming null, blank, or file-base-name titles normally).
  - **REQ-TRK-030.6** (*Unconditional Custom Workout Name Preservation Across Post-Trim Recomputation*, `ATT-10914`): Across all post-trim metadata recomputations regardless of deferred finalization state, the system SHALL preserve any non-blank trimmed workout title differing from its file base name across route-cluster matching, *Lieblingsorte* naming, and milestone evaluation.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Extends `REQ-TRK-030` (`REQ-TRK-030.4`, `ATT-3986`) and aligns post-trim custom-name sovereignty with `REQ-WKO-041.6` (`ATT-10073`) and `REQ-WKO-044.3` (`ATT-9943`).
  2. *Historical Origin & Commit Trace*: `REQ-TRK-030` was established in `ATT-3986` and restructured under `REQ-PRO-161` in `c55f1174` (`ATT-10444`); `REQ-WKO-044.3` (`a3c5af14`, `ATT-9943`) isolated Stage 6 milestone evaluation; `REQ-WKO-041.6` (`ATT-10073`) added `PostTrimMetadataRecomputer` with a `deferredFromEndWorkout` guard.
  3. *Root Reason for Existing Formulation*: Live finalization previously assumed workouts held only default `FILE_BASE_NAME` titles until `endWorkout()`, and post-trim recomputation gated custom-name preservation on `deferredFromEndWorkout` to distinguish live-edit titles from prior auto-generated names.
  4. *Preservation of Core Invariants*: Preserves Stage 5 / Stage 6 fault isolation (`REQ-WKO-044.3`), milestone prefixing for auto-generated cluster/*Lieblingsorte* names (`REQ-REV-002`), stale-cluster unassignment on non-deferred trims (`REQ-WKO-041.6`), normal auto-naming for null/blank/default names, and zero SQLite schema or UI string changes.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `0 s` active time, a throwing auxiliary finalization step, or concurrent sensor registration, *When* stopping a workout, *Then* `getAverageSpeed() == 0.0`, `FINISHED = 1` and polylines/streams commit, and `getAccumulatedSensorTypeSet()` never throws `ConcurrentModificationException`.
• *Given* a live workout with custom name `"Shopping Tour"` (`!= fileBaseName`) or default unedited name (`null`/blank/`== fileBaseName`), *When* live finalization or deferred/non-deferred post-trim recomputation runs across cluster matches, *Lieblingsorte*, and milestone thresholds, *Then* `"Shopping Tour"` is strictly preserved (while matching `CLUSTER_ID` is assigned unless already `> 0`) and unedited default names continue to auto-name normally.

### REQ-TRK-031: LiveWorkoutSession Instantiation & State Rehydration on Workout Resume (`RESUME_BY_USER` & `RESUME_SERVICE_RECREATION`) [Verified]
- **Tests**: `TST-TRK-023`, `TST-TRK-029`
- **System Requirement(s)**: `SYSREQ-TRK-013`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Integration
- **Implementation**: `WorkoutSummariesDatabaseManager.java`, `LiveWorkoutSession.java`, `TrackerService.java`, `LiveWorkoutSessionTest.kt`, `TrackerServiceResumeTest.kt`
- **Rationale**: Rehydrating `LiveWorkoutSession` streams and per-sensor stats/counts on resume preserves continuous polylines and `MIN`/`MAX`/`AVG` statistics (`ATT-3987`).
- **Description**:
  - **REQ-TRK-031.1** (*`TABLE_EXTREMA_VALUES.count` Schema & DTO Symmetry*): `WorkoutSummariesDbHelper` (`DB_VERSION >= 25`) SHALL maintain `COUNT` (`"count" INTEGER`) on `ExtremumValues` with symmetric 6-arg/5-arg `ExtremaRecord` constructors (`Rule 20`) and `updateExtremaValue` overloads.
  - **REQ-TRK-031.2** (*`LiveWorkoutSession` Stream & Stats Rehydration API*): `LiveWorkoutSession` and `RunningStats` SHALL expose `rehydrate(...)`, `rehydrateSensorStats(...)`, and `rehydrateStreams(...)` restoring `rawLatLngs`, sampled streams, `sum = avg * count`, and delta-encoding anchors without false dirty flags.
  - **REQ-TRK-031.3** (*Resume Rehydration & `START` Preservation*): In `applyResumedState()`, `TrackerService` SHALL instantiate and rehydrate `mLiveSession` (preferring persisted `record.count > 0` with `mTimeActive_s` fallback), persist `stats.getCount()` on updates, and never overwrite an existing `ExtremaType.START` row.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a workout with persisted streams and extrema resumed via `RESUME_BY_USER` or `RESUME_SERVICE_RECREATION`, *When* additional samples record and `endWorkout()` runs, *Then* post-resume 20s streams continue delta-encoding smoothly, `COUNT` updates `AVG`, `START` is preserved, and `finalizeLiveSession()` persists complete streams.

### REQ-TRK-032: Thread-Safe Sensor, Device, Filter, Service & Live Session Concurrency Architecture [Verified]
- **Tests**: `TST-TRK-024`, `TST-TRK-028`
- **System Requirement(s)**: `SYSREQ-TRK-003`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `DeviceManager.java`, `MySensor.java`, `ProxySensor.java`, `MyAccumulatorSensor.java`, `MySensorManager.java`, `MyDevice.java`, `MyRemoteDevice.java`, `MyBTLEDevice.java`, `MyANTDevice.java`, `FilterManager.kt`, `BANALService.java`, `TrackerService.java`, `LiveWorkoutSession.java`, `SensorAndDeviceConcurrencyStressTest.kt` (`synchronized`)
- **Rationale**: Eliminating unsynchronized collection mutations, coarse locks across callbacks, and null collection teardowns prevents `ConcurrentModificationException`, NPEs, and deadlocks across tracking threads (`ATT-3988`).
- **Description**:
  - **REQ-TRK-032.1** (*Thread-Safe `DeviceManager` Collections & Non-Null Teardown*): `DeviceManager` SHALL use thread-safe concurrent maps/queues/lists, atomic `putIfAbsent` remote device registration, volatile engine references with local snapshots, and `.clear()` (never `null`) in `shutDown()`.
  - **REQ-TRK-032.2** (*Lock-Free Sensor & `MySensorManager` Listener Dispatch*): `MySensor`, `ProxySensor`, `MyAccumulatorSensor`, and `MySensorManager` SHALL compute updated values/GC strings atomically and invoke `newValue()` callbacks strictly outside monitor locks.
  - **REQ-TRK-032.3** (*Device State Visibility & Concurrent `FilterManager` Maps*): Device lifecycle/state flags across `MyBTLEDevice`, `MyANTDevice`, `MyRemoteDevice`, and `MyDevice`, as well as `FilterManager` collections, SHALL use thread-safe visibility and concurrent collections.
  - **REQ-TRK-032.4** (*Null-Safe `BANALService` Static & Binder Accessors*): `BANALService` static managers and binder methods SHALL capture volatile local references and return safe defaults before `onCreate()` or after `onDestroy()`.
  - **REQ-TRK-032.5** (*Thread-Safe `TrackerService` & Defensive `LiveWorkoutSession` Copies*): `TrackerService` shared state fields and `LiveWorkoutSession` accessors SHALL preserve thread-safe visibility and return defensive list copies without lock leakage.

**Acceptance Criteria (Given-When-Then)**:
• *Given* multi-threaded device discovery, sensor registration, 1-Hz sampling, and `DeviceManager.shutDown()`, *When* executed concurrently, *Then* zero `ConcurrentModificationException`/NPEs occur, `!Thread.holdsLock(mySensorManager)` holds during `newValue()`, and `putIfAbsent` prevents duplicates.

### REQ-TRK-033: Non-Blocking `TrackerService.onDestroy()` Finalization on `mDbExecutor`, Deterministic `mScheduler` Thread Teardown, and `TrainingApplication` State Recovery on Async Init Failure [Verified]
- **Tests**: `TST-TRK-025`, `TST-TRK-026`
- **System Requirement(s)**: `SYSREQ-TRK-005`, `SYSREQ-TRK-013`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `TrackerService.java`, `TrainingApplication.java`, `TrackerServiceFinalizationTest.kt`, `TrackerServiceResilienceTest.kt`, `TrackerServiceAsyncInitTest.kt`
- **Rationale**: Queuing `finalizationTask` onto the single-threaded FIFO `mDbExecutor` instead of calling `awaitTermination()` on the main thread eliminates `onDestroy()` ANRs while preserving FIFO sample-write ordering (`ATT-4006`).
- **Description**:
  - **REQ-TRK-033.1** (*Deterministic `mScheduler` Teardown*): `TrackerService.onDestroy()` SHALL cancel `mTrackerHandle` and call `mScheduler.shutdownNow()`, exposing test state helpers `isSchedulerShutdownForTesting()` and `isDbExecutorShutdownForTesting()`.
  - **REQ-TRK-033.2** (*Non-Blocking `onDestroy()` & FIFO `mDbExecutor` Finalization*): `TrackerService.onDestroy()` SHALL enqueue `finalizationTask` (running `endWorkout()`, clearing `mBanalService`, releasing wake-lock, and completing `mFinalizationFuture`, with inline fallback on `RejectedExecutionException`) onto `mDbExecutor` and call `shutdown()` without blocking the main thread.
  - **REQ-TRK-033.3** (*Async `START_NORMAL` Init Failure State Recovery*): When `START_NORMAL` database initialization throws on `mDbExecutor`, `TrackerService` SHALL invoke `handleTrackingAborted()` on the main thread to reset `TrainingApplication` (`TrackingMode.READY`, pause locks cleared) and broadcast `TRACKING_ABORTED_INTENT`.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a slow `300 ms` pending task on `mDbExecutor` or an async `START_NORMAL` init exception, *When* `onDestroy()` runs or init fails, *Then* `onDestroy()` returns in `< 100 ms` with prior tasks finishing before `endWorkout()`, and init failures reset `TrackingMode.READY` + broadcast `TRACKING_ABORTED_INTENT`.

### REQ-TRK-034: Foreground-Protected Asynchronous Workout Finalization and Stop Lifecycle Isolation [Verified]
- **Tests**: `TST-TRK-026`, `TST-TRK-027`, `TST-TRK-092`
- **System Requirement(s)**: `SYSREQ-TRK-005`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `TrackerService.java`, `TrainingApplication.java`, `TrackerServiceFinalizationTest.kt`, `TrackerServiceResilienceTest.kt`
- **Rationale**: Stopping via `ACTION_STOP` keeps Foreground Service priority and `BANALService` binding active until asynchronous `endWorkout()` completes without blocking `onDestroy()` (`ATT-4098`, `ATT-6178`).
- **Description**:
  - **REQ-TRK-034.1** (*`ACTION_STOP` Command Dispatch*): `TrainingApplication.stopTracking()` SHALL issue `TrackerService.ACTION_STOP` via `startService` (when running), reset pause locks, reset `cTrackingMode = READY` and `sActiveWorkoutId = -1`, and broadcast `TRACKING_STATE_CHANGED`.
  - **REQ-TRK-034.2** (*Foreground Priority Retention During Finalization*): On `ACTION_STOP`, `TrackerService` SHALL guard duplicate/idle stops, set `mIsStopping = true`, cancel `mTrackerHandle`, unregister transient receivers, release `mAutoPauseManager`, retain foreground service notification during `mDbExecutor` execution, and enqueue `finalizationTask`.
  - **REQ-TRK-034.3** (*Deferred Post-`endWorkout` Main-Thread Teardown*): In `finalizationTask`'s `finally` block (with `mBanalConnection` bound throughout `endWorkout()`), `TrackerService` SHALL dispatch idempotent, session-generation-guarded main-thread teardown (`safeUnbindBanalService`, `mBanalService = null`, `releaseWakeLock`, `performStopForeground`, `performStopSelf`) and complete `finalizationFuture`.
  - **REQ-TRK-034.4** (*Non-Blocking External `onDestroy()` While Stopping*): When `onDestroy()` fires while `mIsStopping == true` and `!mFinalizationFuture.isDone()`, `TrackerService` SHALL shut down executors cleanly without blocking on `mFinalizationFuture.get()` or unbinding `BANALService`, keeping `START_NORMAL` aborts routed cleanly through `handleTrackingAborted()`.

**Acceptance Criteria (Given-When-Then)**:
• *Given* active `ACTION_STOP` finalization (with duplicate `ACTION_STOP` or external `onDestroy()`), *When* running, *Then* `mBanalService` stays bound until `endWorkout()` completes, duplicate `ACTION_STOP` is ignored, and external `onDestroy()` returns in `< 100 ms` without premature unbind (`TST-TRK-092`).

### REQ-TRK-035: Deterministic BANAL State Snapshotting and Bound Lifecycle Preservation During Asynchronous Workout Finalization [Verified]
- **Tests**: `TST-TRK-027`
- **System Requirement(s)**: `SYSREQ-TRK-006`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `TrackerService.java`, `TrackerServiceFinalizationTest.kt`
- **Rationale**: Capturing an immutable `BanalFinalizationSnapshot` on the main thread at stop time prevents async `endWorkout()` from reading reset/unbound BANAL state (`ATT-4099`).
- **Description**:
  - **REQ-TRK-035.1** (*Immutable Main-Thread `BanalFinalizationSnapshot`*): At stop initiation (`handleActionStop` or `onDestroy`), `TrackerService` SHALL capture an immutable `BanalFinalizationSnapshot` (`lapNr`, `lapTime_s`, `lapDistance_m`, `activeRemoteDeviceIds`, `accumulatedSensorTypes`, `accumulatedGCDataString`, `bSportType`, `userSelectedSportType`, `sportTypeId`) with safe fallback defaults when `mBanalService == null`.
  - **REQ-TRK-035.2** (*In-Flight Tick Suppression*): `TrackerService.tracker.run()` and `sampleAndWriteToDb()` SHALL abort immediately whenever `mIsStopping == true`.
  - **REQ-TRK-035.3** (*Snapshot-Driven `endWorkout()` Persistence*): `endWorkout(snapshot)` SHALL persist the final lap, active remote devices, accumulated sensors, summary metadata (`GC_DATA`, `SPORT_ID`, `B_SPORT`), and `finalizeLiveSession(snapshot)` from the captured snapshot.
  - **REQ-TRK-035.4** (*Universal Idempotent Deferred Unbind*): Across both `handleActionStop()` and `onDestroy()`, `safeUnbindBanalService()` (guarded by `mBanalBound`) SHALL run at most once after `finalizationTask` finishes on `mDbExecutor`.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `TrackerService` stopping via `ACTION_STOP` or unexpected `onDestroy()` with in-flight ticks, *When* finalized, *Then* `BanalFinalizationSnapshot` supplies complete lap/sensor/device metadata, in-flight ticks abort, and `safeUnbindBanalService()` runs once post-`endWorkout()`.

### REQ-TRK-036: In-Memory `LiveWorkoutSession` Reuse on User Resume and Safe Publication after Rehydration [Verified]
- **Tests**: `TST-TRK-029`
- **System Requirement(s)**: `SYSREQ-TRK-013`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `TrackerService.java`, `LiveWorkoutSession.java`, `TrackerServiceResumeTest.kt`
- **Rationale**: Reusing the live in-memory `LiveWorkoutSession` on `RESUME_BY_USER` preserves 1-Hz `rawLatLngs`, while publishing a newly rehydrated session only after DB decoding completes prevents half-populated reads (`ATT-4095`, extending `REQ-TRK-031`).
- **Description**:
  - **REQ-TRK-036.1** (*In-Memory Session Reuse on User Resume*): In `TrackerService.applyResumedState(state)`, when `mLiveSession != null && mLiveSession.getWorkoutId() == state.workoutId && !mIsRehydrating`, `TrackerService` SHALL reuse the existing `mLiveSession` (preserving 1-Hz `rawLatLngs`), complete `mTableInitializationFuture`, and call `notifyTrackingStarted(mWorkoutID)` immediately without DB rehydration.
  - **REQ-TRK-036.2** (*Post-Rehydration Atomic Publication*): When `mLiveSession == null` or belongs to a different workout/rehydrating state, `TrackerService` SHALL construct and populate a candidate `LiveWorkoutSession` on `mDbExecutor` and assign `volatile mLiveSession = newSession` strictly after DB stream/extrema decoding completes before clearing `mIsRehydrating`, completing `mTableInitializationFuture`, and calling `notifyTrackingStarted`.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `RESUME_BY_USER` with alive `mLiveSession` vs. cold process restart (`mLiveSession == null`), *When* `applyResumedState()` executes, *Then* alive `mLiveSession` is preserved untouched while cold restart publishes `mLiveSession` only after DB rehydration completes.

### REQ-TRK-039: Tracking Subsystem Robustness, Resource Lifecycle & Rate-Limited Error Telemetry Hygiene [Verified]
- **Tests**: `TST-TRK-039`
- **System Requirement(s)**: `SYSREQ-TRK-005`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Integration
- **Implementation**: `BANALService.java`, `MyDevice.java`, `TrackerService.java`, `TrainingApplication.java`, `ClockDevice.java`, `DeviceManager.java`, `AttFusedDevice.kt`, `BatterySaverController.kt`
- **Rationale**: Hardening zero-duration lap speeds, caching device/sport UI names off the 1-Hz tick, gating stopped notifications, rate-limiting error logs, anchoring `ClockDevice` to `elapsedRealtime`, and cleaning up receivers/coroutines eliminates resource leaks and log flooding (`ATT-4032`).
- **Description**:
  - **REQ-TRK-039.1** (*Defensive Lap Speed & Empty Sport List Guards*): `BANALService.newLap` SHALL guard division-by-zero (`lapTime_s > 0 ? (lapDistance / lapTime_s) : 0.0`) alongside a safe fallback ID when `sportTypeIds` is empty.
  - **REQ-TRK-039.2** (*1-Hz Device & Sport Name Caching*): `MyDevice` (`mCachedDeviceName`) and `TrackerService` (sport UI name cache) SHALL eliminate synchronous per-tick SQLite queries on the 1-Hz scheduler loop.
  - **REQ-TRK-039.3** (*Stopped Notification Resurrection Guard*): `TrainingApplication.updateTimeAndDistanceToNotification` SHALL return early whenever `!isTracking() && !isPaused()`, preventing late ticks from resurrecting dismissed notifications.
  - **REQ-TRK-039.4** (*Rate-Limited Error Logging & Monotonic Clock Anchoring*): `TrackerService` and `ClockDevice.ClockTimeTask` SHALL rate-limit persistent error logs after 3 burst entries (every 60th occurrence) while anchoring `ClockDevice` ticks to monotonic elapsed time.
  - **REQ-TRK-039.5** (*Cursor, Receiver & Coroutine Teardown*): Teardown across `DeviceManager.createPairedRemoteDevices`, altimeter `shutDown()`, and `BatterySaverController.release()` SHALL close cursors, unregister receivers without stray registrations, and clamp screen brightness to `[DimmingLevel.SAFETY_FLOOR, 1.0f]`.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `lapTime_s == 0`, empty `sportTypeIds`, stopped notification updates, persistent loop errors, or `BatterySaverController.release()`, *When* invoked, *Then* lap speed is `0.0`, fallback sport ID returns, notifications stay suppressed, errors log rate-limited, and scopes/receivers clean up.

### REQ-TRK-042: 1-Hz Live-Tracking Allocation Hotspot Elimination, Recomposition Decoupling & Bounded Polyline Serialization [Verified]
- **Tests**: `TST-TRK-042`
- **System Requirement(s)**: `SYSREQ-TRK-003`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `BANALServiceRepository.kt`, `MapLayers.kt`, `SensorGridScreen.kt`, `TrackingViewModel.kt`
- **Rationale**: Eliminating $O(N)$ copy-on-append, full-track re-simplification, and redundant `DeviceTelemetry` emissions prevents GC churn and `OutOfMemoryError` on multi-hour rides (`ATT-4863`, `ATT-4923`).
- **Description**:
  - **REQ-TRK-042.1** (*Amortized $O(1)$ Chunked Track Append & Stationary Deduplication*): `BANALServiceRepository` SHALL store `_currentTrack` and `_currentPathPoints` in `SnapshotChunkedList<T>` and append only when `_currentLocation` is non-null and position or cumulative distance changed.
  - **REQ-TRK-042.2** (*Incremental Chunked Polyline Decimation*): `LiveTrackLayer` SHALL simplify frozen historical 200-point chunks once via `IncrementalTrackDecimator` (`PolyUtil.simplify(chunk, 3.0)`) while keeping the latest 200 points unsimplified and avoiding Compose state writes in composition (`Rule 66`).
  - **REQ-TRK-042.3** (*Non-State Index Holder & Elevation Profile Gating*): `SensorGridScreen` SHALL hold the last route segment index outside Compose snapshot state (`SegmentIndexHolder`) and evaluate `TrackingElevationProfileResolver` only when `showElevationProfile == true`.
  - **REQ-TRK-042.4** (*Memoized Base Sensor Fields & Combine Decoupling*): `TrackingViewModel.loadSensorFieldStates()` SHALL memoize `baseFields` across 1-Hz ticks and observe `currentPathPoints` strictly when `showElevationProfile == true`.
  - **REQ-TRK-042.5** (*Structural `DeviceTelemetry` Equality*): `DeviceTelemetry` SHALL omit synthetic per-tick non-deterministic fields so `_allActiveDevicesTelemetry` suppresses unchanged downstream emissions.

**Acceptance Criteria (Given-When-Then)**:
• *Given* 60s stationary ticks, 15,000-point tracks, `showElevationProfile == false`, or identical telemetry ticks, *When* observed, *Then* zero duplicate stationary points append, chunk appends are $O(1)$, historical chunks stay frozen, elevation resolution skips, and identical emissions deduplicate.

### REQ-TRK-049: Post-Workout State Cleansing, Breadcrumb Purge & Idle Service Dormancy [Verified]
- **Tests**: `TST-TRK-049`
- **System Requirement(s)**: `SYSREQ-TRK-005`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `TrainingApplication.java`, `BANALServiceRepository.kt`, `MainActivityWithNavigation.kt`, `ProxySensor.java`, `MyAccumulatorSensor.java`, `InstantaneousFilter.kt`, `FilterManager.kt`, `DefaultStringFormatter.java`, `SensorData.java`, `TrackingViewModel.kt`
- **Rationale**: Purging breadcrumbs on stop/abort, unbinding idle `BANALService`, re-seeding unwrapped `MyAccumulatorSensor` filters to zero baselines, and guarding null string formatters ensures a clean `READY` slate (`ATT-4926`, `ATT-5080`, `ATT-5191`).
- **Description**:
  - **REQ-TRK-049.1** (*Map & Path Breadcrumb Purge*): `TrainingApplication` SHALL invoke `BANALServiceRepository.clearBreadcrumbs()` in `stopTracking()`, `trackingStopped()`, and `onTrackingAborted()`, clearing `_currentTrack` and `_currentPathPoints` in `READY`.
  - **REQ-TRK-049.2** (*Idle Service Unbind Hygiene*): `MainActivityWithNavigation` SHALL pair resume binding with unbinding (`disconnectFromBANALService()` releasing positive reference counts) so `BANALService` stops cleanly when idle.
  - **REQ-TRK-049.3** (*Idle Accumulator Increment Gating*): When `mRespectPause` is true, `MyAccumulatorSensor.increment()` SHALL accumulate strictly while `isTracking() && !isPaused() && !isAutoPaused()`.
  - **REQ-TRK-049.4** (*Proxy-Unwrapped Accumulator Zero Re-Seeding*): `FilterManager.resetAllFilters()` SHALL unwrap `ProxySensor` references and re-seed `MyAccumulatorSensor` filters with `accumulator.getZeroValue()` while resetting `InstantaneousFilter` caches regardless of receiver order.
  - **REQ-TRK-049.5** (*Non-Null String Formatter & ViewModel Fallback*): `DefaultStringFormatter`, `SensorData.getStringValue()`, and `TrackingViewModel.applySensorData()` SHALL fall back to `"--"` on `null` string values without `NullPointerException`.

**Acceptance Criteria (Given-When-Then)**:
• *Given* workout stop/abort, `READY` ticks, `ProxySensor`-wrapped accumulators on `resetAllFilters()`, or `null` string telemetry, *When* processed, *Then* breadcrumbs clear, accumulators stay frozen in `READY` and re-seed to `0:00:00` / `0.00 km` / `1`, and null strings display `"--"`.

### REQ-TRK-051: Dynamic SQLite Schema Discovery via PRAGMA table_info & Decoupled Summary Telemetry [Verified]
- **Tests**: `TST-TRK-051`
- **System Requirement(s)**: `SYSREQ-TRK-005`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `TrackerService.java`, `TrackOnMapAftermathViewModel.kt`
- **Rationale**: Querying `PRAGMA table_info` bypasses Android `SQLiteConnection.mPreparedStatementCache` staleness after `ALTER TABLE`, and decoupling `updateWorkoutSummary()` prevents sample write errors from freezing summary totals (`ATT-4968`).
- **Description**:
  - **REQ-TRK-051.1** (*Uncached `PRAGMA table_info` Column Discovery*): `TrackerService.handleMissingColumns()` SHALL inspect sample-table columns via `PRAGMA table_info("<tableName>")` backed by a thread-safe per-table set cache rather than querying sample rows.
  - **REQ-TRK-051.2** (*Decoupled Summary Updates on Sample Write Failure*): In `TrackerService.sampleAndWriteToDb()`, if sample insertion fails, the service SHALL increment `mSampleInsertFailureCount` and log rate-limited diagnostics while still proceeding to update `WorkoutSummaries.db`.
  - **REQ-TRK-051.3** (*Multi-Point Polyline Fallback Protection*): In `TrackOnMapAftermathViewModel`, Phase 4 sample-track loading SHALL replace `fastTrack` only if `fullTracks.any { it.path.size >= 2 }`, retaining multi-point summary polylines otherwise.

**Acceptance Criteria (Given-When-Then)**:
• *Given* mid-workout `ALTER TABLE` additions on API <= 34, an isolated sample insert failure, or `< 2` sample points alongside a valid summary `mapPolyline`, *When* executed, *Then* no duplicate-column `SQLiteException` occurs, summaries keep updating, and `fastTrack` stays visible.

### REQ-TRK-052: Zero-Allocation 1-Hz ClockTimeTask Time-of-Day Formatting [Verified]
- **Tests**: `TST-TRK-052`
- **System Requirement(s)**: `SYSREQ-TRK-003`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `ClockDevice.java`, `ClockDeviceResilienceTest.kt`
- **Rationale**: Reusing a single `Date` holder on the `ClockDevice` timer thread eliminates $\ge 43,200$ ephemeral `Calendar`/`Date` allocations over a 4-hour workout (`ATT-5481`).
- **Description**:
  - **REQ-TRK-052.1** (*Pre-Allocated Reusable `Date` Holder*): `ClockDevice` SHALL hold a single pre-allocated `mReusableDate` instance initialized once with the device.
  - **REQ-TRK-052.2** (*Zero-Allocation 1-Hz Time Mutation*): `ClockDevice.ClockTimeTask.run()` SHALL update `mReusableDate.setTime(System.currentTimeMillis())` and format directly without invoking `Calendar.getInstance()` or allocating `Date` objects.
  - **REQ-TRK-052.3** (*Locale & Format Output Parity*): The formatted time-of-day string emitted on `mTimeOfDaySensor` SHALL match `DateFormat.format(new Date(timestamp))` identically under single-threaded `Timer` confinement.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `ClockTimeTask.run()` executing at 1 Hz, *When* evaluated, *Then* `mTimeOfDaySensor` emits the exact localized time string with zero `Calendar` or `Date` heap allocations.

### REQ-TRK-053: Persisted Deduplicated Workout Diagnostic Errors & Actionable Report Dialog [Verified]
- **Tests**: `TST-TRK-053`
- **System Requirement(s)**: `SYSREQ-TRK-005`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `TrackerService.java`, `WorkoutSummariesDatabaseManager.java`, `WorkoutData.kt`, `WorkoutHeaderData.kt`, `WorkoutDataMapper.kt`, `WorkoutRepository.kt`, `WorkoutSummary.kt`, `WorkoutDetailTabbedContent.kt`, `EditWorkoutScreen.kt`, `WorkoutDiagnosticBottomSheet.kt`
- **Rationale**: Capturing deduplicated recording errors in `WorkoutSummaries.RECORDING_ERRORS` makes field failures inspectable and reportable without adding UI/storage overhead on clean workouts.
- **Description**:
  - **REQ-TRK-053.1** (*`RECORDING_ERRORS` Schema v28 & Clear API*): `WorkoutSummariesDbHelper` (`DB_VERSION >= 28`, validated via `DatabaseSchemaRegistry`) SHALL maintain nullable `RECORDING_ERRORS TEXT` symmetrically in `onCreate`/`onUpgrade` (`NULL` on clean workouts) and expose `clearRecordingErrors(workoutId)`.
  - **REQ-TRK-053.2.1** (*Bounded Deduplicated Exception Collector*): `TrackerService` SHALL capture exceptions across `INIT`, `SAMPLE_WRITE`, and `FINALIZE` in `WorkoutDiagnosticCollector`, deduplicating by `(stage, exceptionClass, message)` with first/last timestamps, occurrence count, and sanitized stack trace capped at `<= 8 KB`.
  - **REQ-TRK-053.2.2** (*Independent Summary Error Persistence*): `TrackerService` SHALL persist `WorkoutSummaries.RECORDING_ERRORS` when a distinct error occurs and commit final counts during `finalizeLiveSession`.
  - **REQ-TRK-053.3** (*Symmetrical DTO & Repository Mapping*): `WorkoutData`, `WorkoutHeaderData`, `WorkoutDataMapper` (`fromCursor` and `fromSnapshot`, `Rule 20`), and `WorkoutRepository.clearRecordingErrors` SHALL map and clear `recordingErrors` symmetrically.
  - **REQ-TRK-053.4.1** (*Zero-Clutter Clean Workouts & Error Entry Points*): Diagnostic indicators SHALL stay hidden when `recordingErrors` is null/blank and surface on `WorkoutSummary`/`WorkoutHeader`, `WorkoutDetailTabbedContent`, and `EditWorkoutScreen` when errors exist.
  - **REQ-TRK-053.4.2** (*`WorkoutDiagnosticBottomSheet` Actions*): Tapping any diagnostic indicator SHALL open `WorkoutDiagnosticBottomSheet` showing cause-classified plain guidance (`SQLiteFullException`, `SAMPLE_WRITE`, `FINALIZE`, generic), expandable technical details with clipboard copy, an email report action (`mailto:rainer.blind@gmail.com` with version/device metadata), and a confirmed clear action calling `clearRecordingErrors`.
  - **REQ-TRK-053.5** (*9-Locale Diagnostic String Parity*): All diagnostic banners, guidance, email subject, copy feedback, and clear actions SHALL maintain 100% 9-locale parity with zero inline emojis (`ATT-5400`).

**Acceptance Criteria (Given-When-Then)**:
• *Given* a clean workout vs. 100 repeated `SQLiteException` ticks or `INIT`/`FINALIZE` faults, *When* finalized and viewed, *Then* clean workouts keep `RECORDING_ERRORS == NULL` with zero UI clutter, while faulty workouts deduplicate to 1 entry (`count = 100`, `<= 8 KB`), surface `WorkoutDiagnosticBottomSheet`, and clear cleanly on confirmation.

---

## 5. Auto-Pause Engine & Signal Loss Protection

### REQ-TRK-018: Sport-Specific Auto-Pause Engine, Gating Hierarchy & Recovery [Verified]
- **Tests**: `TST-TRK-010`, `TST-TRK-020`
- **System Requirement(s)**: `SYSREQ-TRK-006`, `SYSREQ-TRK-013`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `AutoPauseManager.kt`, `TrainingApplication.java`, `TrackerService.java`, `TuningPreferencesDataStore.kt`, `SensorsGpsFilterSection.kt`, `VerticalSpeedAndSlopeDevice.java`, `MyAccumulatorSensor.java`
- **Rationale**: Automated pausing prevents stationary periods from inflating moving-time metrics while protecting manual user pause sovereignty (`mManualPauseLock`) and preventing elevation/distance drift (`ATT-45`, `ATT-3677`; resume debounce refined in `REQ-TRK-043`). Single-threaded FIFO `mDbExecutor` flushes sample snapshots before summary state.
- **Description**:
  - **REQ-TRK-018.1** (*Sport-Specific Default Activation*): Auto-pause SHALL default to enabled for `BIKE` and disabled for `RUN` and `UNKNOWN` (`Other`), with independent per-sport enable toggles in preferences.
  - **REQ-TRK-018.2.1** (*Per-Sport Integer Threshold Bounds*): Auto-pause speed thresholds SHALL be configurable per sport as integer values `1..5` km/h (defaults `BIKE=3`, `RUN=2`, `UNKNOWN=1`) or `1..5` mph in Imperial mode (defaults `BIKE=2`, `RUN=1`, `UNKNOWN=1`).
  - **REQ-TRK-018.2.2** (*Numerical Sanitization*): Auto-pause evaluation SHALL reject non-finite speed inputs (`NaN` or infinity) rather than treating them as stationary `0.0` speed.
  - **REQ-TRK-018.3.1** (*Speed Source Hierarchy & Stale Packet TTL*): Speed evaluation SHALL prioritize hardware wheel speed over GPS speed and reject packets older than `5000 ms`, transitioning stale feeds to `SENSOR_LOST` rather than false auto-pause.
  - **REQ-TRK-018.3.2** (*State-Transition Audit Metadata*): Transitions among `TRACKING`, `AUTO_PAUSED`, and `SENSOR_LOST` SHALL record session metadata audit events without injecting synthetic spikes into `WorkoutSamples`.
  - **REQ-TRK-018.3.3** (*`SENSOR_LOST` Recovery Hysteresis*): Recovering from `SENSOR_LOST` to `TRACKING` SHALL require at least `2` consecutive fresh valid speed ticks.
  - **REQ-TRK-018.4.1** (*Synchronous Ingestion Gating*): Vertical speed/slope, `DISTANCE` accumulator, and location updates SHALL synchronously discard readings whenever manual pause (checked first) or auto-pause is active.
  - **REQ-TRK-018.4.2** (*Moving-Time Average Speed Invariant*): Summary average speed SHALL divide accumulated moving distance exclusively by active moving duration (`TimeActive`), unaffected by stationary pause duration.
  - **REQ-TRK-018.5** (*Persisted Manual Pause Mutex Precedence*): Explicit manual pause SHALL persist `mManualPauseLock = true` across restarts and block automatic resumption until explicitly cleared by user resume.
  - **REQ-TRK-018.6** (*Ordered Final Sample Flush & Debounce Reset*): Entering pause SHALL persist final sample and accumulator snapshots before summary pause state while restoring process restarts during pending debounce to `TRACKING`.
  - **REQ-TRK-018.7** (*Deterministic Startup State Recovery*): Startup recovery SHALL restore `MANUAL_PAUSED` first when `mManualPauseLock == true`, then `AUTO_PAUSED` when `isAutoPaused == true`, else `TRACKING`, restoring accumulator totals from `WorkoutSummaries`.
  - **REQ-TRK-018.8** (*Cockpit Status & Audio Cue*): `AUTO_PAUSED` and `SENSOR_LOST` states SHALL surface cockpit status badges (`Auto-Pause` with `"Resume Now"`, and `Speed Sensor Lost`) and emit audio cues on pause/resume transitions.
  - **REQ-TRK-018.9** (*9-Locale Parity*): All auto-pause toggles, slider units, and cockpit status badges SHALL maintain parity across all 9 locales.

**Acceptance Criteria (Given-When-Then)**:
• *Given* active bike tracking vs. manual pause vs. `> 5000 ms` signal dropout, *When* evaluated at `1 Hz`, *Then* sustained low speed pauses after debounce and gates distance/elevation synchronously, manual pause blocks auto-resume across restarts, and dropouts enter `SENSOR_LOST` requiring 2 valid ticks to recover.

### REQ-TRK-028: `ProxySensor` Timestamp Delegation, Registered-Source Standstill & Audio Lifecycle [Verified]
- **Tests**: `TST-TRK-020`
- **System Requirement(s)**: `SYSREQ-TRK-005`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `MySensor.java`, `ProxySensor.java`, `AutoPauseManager.kt`, `DefaultAutoPauseAudioNotifier`, `TrackerService.java`
- **Rationale**: `ProxySensor` previously omitted source timestamps (`0L`), causing false `SENSOR_LOST` transitions; delegating source timestamps and lifecycle cleanup ensures reliable standstill vs. signal-loss behavior (`ATT-3984`).
- **Description**:
  - **REQ-TRK-028.1** (*`MySensor` & `ProxySensor` Timestamp and `SensorData` Delegation*): `MySensor.getLastUpdateTimestamp()` and `ProxySensor.getLastUpdateTimestamp()` (null-source safe, returning `0L` when unbound) SHALL supply timestamps to `getSensorData()`, with `ProxySensor.getDeviceName()` returning `null`.
  - **REQ-TRK-028.2** (*Registered Speed Source Standstill vs. `SENSOR_LOST`*): `AutoPauseManager` SHALL evaluate stale/null/below-threshold speeds as standstill toward `AUTO_PAUSED` when `hasSpeedSource == true`, transitioning `!hasSpeedSource` or non-finite speeds to `SENSOR_LOST`.
  - **REQ-TRK-028.3** (*Manual Resume State Synchronization*): Manual user resume while `AUTO_PAUSED` and not `mManualPauseLock` SHALL invoke `AutoPauseManager.onManualResume(...)` to clear pause/debounce counters and re-enter `TRACKING`.
  - **REQ-TRK-028.4** (*Audio Notifier Reuse & Release*): `DefaultAutoPauseAudioNotifier` SHALL reuse one lazily initialized audio cue generator across transitions and release its native resources idempotently on teardown.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `ProxySensor` bound to a live speed source vs. unbound, *When* timestamps are queried, *Then* `getLastUpdateTimestamp()` reflects the source timestamp (`0L` if null), standstill triggers `AUTO_PAUSED`, manual resume resets `AutoPauseManager`, and teardown releases audio resources once.

### REQ-TRK-037: Standstill vs. In-Motion Dropout Discrimination & Decoupled Manual Resume [Verified]
- **Tests**: `TST-TRK-030`
- **System Requirement(s)**: `SYSREQ-TRK-004`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `AutoPauseManager.kt` (`@JvmOverloads onManualResume`), `TrackerService.java`, `AutoPauseManagerTest.kt`
- **Rationale**: Tunnels or brief RF dropouts while moving fast must transition to `SENSOR_LOST` rather than falsely auto-pausing, while explicit parameter injection removes static coupling in `onManualResume` (`ATT-4094`).
- **Description**:
  - **REQ-TRK-037.1** (*In-Motion vs. Standstill Stale Packet Classification*): When `hasSpeedSource == true` and packets expire (`> 5000 ms`), stale evaluation SHALL enter `SENSOR_LOST` (`"SENSOR_LOST_IN_MOTION_DROPOUT"`) if `lastValidSpeedMps >= inMotionDropoutThresholdMps`, and evaluate `0.0 m/s` toward `AUTO_PAUSED` otherwise.
  - **REQ-TRK-037.2** (*Dynamic Disconnection `lastValidSpeedMps` Reset*): When `!hasSpeedSource` or on reset into `TRACKING`/`MANUAL_PAUSED`, `AutoPauseManager` SHALL clear `lastValidSpeedMps = null` and transition disconnected sources to `SENSOR_LOST`.
  - **REQ-TRK-037.3** (*2-Tick Dropout Recovery*): Recovering from `SENSOR_LOST` to `TRACKING` SHALL require `2` consecutive fresh valid ticks (`"SENSOR_RECOVERED"`).
  - **REQ-TRK-037.4** (*Injected Manual Pause Lock Parameter*): `AutoPauseManager.onManualResume(manualPauseLocked: Boolean = false)` SHALL accept the manual pause lock flag explicitly and ignore resume calls when locked or `MANUAL_PAUSED`.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `lastValidSpeedMps = 8.0 m/s` vs. `0.5 m/s` prior to a `> 5000 ms` packet gap, *When* evaluated, *Then* high-speed dropouts transition to `SENSOR_LOST`, low-speed stops debounce to `AUTO_PAUSED`, unpairing clears `lastValidSpeedMps`, and `onManualResume(true)` stays paused.

### REQ-TRK-043: Sport-Specific Auto-Pause Resume Debounce & Symmetric Thresholds [Verified]
- **Tests**: `TST-TRK-043`
- **System Requirement(s)**: `SYSREQ-TRK-006`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `AutoPauseManager.kt`, `TuningConfig.kt`, `TuningPreferencesDataStore.kt`, `AutoPauseTabsScreen.kt`, `AutoPauseViewModel.kt`
- **Rationale**: Replacing the hidden `+0.5` asymmetric speed offset with sport-specific resume debounce windows prevents single GPS spikes from falsely resuming an auto-paused session (`ATT-4839`).
- **Description**:
  - **REQ-TRK-043.1** (*Configurable Resume Debounce Ranges*): Preferences SHALL store per-sport integer resume debounce durations in whole seconds: `BIKE` `1..20 s` (default `2 s`), `RUN` `1..20 s` (default `5 s`), and `UNKNOWN` `1..60 s` (default `10 s`).
  - **REQ-TRK-043.2** (*Symmetric Single-Threshold Speed Evaluation*): Pause (`v < threshold`) and resume (`v >= threshold`) decisions SHALL compare against the exact configured sport speed threshold without a `+0.5` offset deadband.
  - **REQ-TRK-043.3** (*Consecutive-Tick Resume Confirmation*): Leaving `AUTO_PAUSED` for `TRACKING` SHALL require `resumeDebounceSec` consecutive fresh valid ticks at or above threshold, resetting the resume counter on any sub-threshold, stale, or invalid tick.
  - **REQ-TRK-043.4** (*Settings UI Resume Detection Sliders*): Each sport tab in `AutoPauseTabsScreen` SHALL expose a *Resume Detection Time* slider supporting immediate persistence and per-sport reset.
  - **REQ-TRK-043.5** (*9-Locale Parity*): Resume detection titles, descriptions, and default hints SHALL maintain 100% 9-locale parity.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `AUTO_PAUSED` with `resumeDebounceSec = 2 s` and `threshold = 3 km/h`, *When* a single `5 km/h` spike occurs before `0 km/h` vs. `3.5 km/h` for `2` consecutive seconds, *Then* the spike resets the counter and stays paused while `2` consecutive ticks resume tracking.

### REQ-TRK-044: Optional Automatic Stationary Auto-Pause at Workout Start [Verified]
- **Tests**: `TST-TRK-044`
- **System Requirement(s)**: `SYSREQ-TRK-006`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `AutoPauseManager.kt`, `TuningConfig.kt`, `TuningPreferencesDataStore.kt`, `AutoPauseTabsScreen.kt`, `AutoPauseViewModel.kt`, `TrainingApplication.java`, `TrackerService.java`, `BANALServiceRepository.kt`
- **Rationale**: Starting stationary workouts directly in `AUTO_PAUSED` prevents setup delays from skewing moving time while still preventing deadlocks when no speed sensor is available (`ATT-4840`, `ATT-4925`).
- **Description**:
  - **REQ-TRK-044.1** (*Global `startInAutoPauseEnabled` Preference*): Preferences SHALL persist a global boolean `startInAutoPauseEnabled` defaulting to `false`.
  - **REQ-TRK-044.2** (*Auto-Pause Settings Toggle*): `AutoPauseTabsScreen` SHALL display a global *Start in Auto-Paused* toggle above sport tabs.
  - **REQ-TRK-044.3** (*Startup Predicate Evaluation*): `AutoPauseManager.shouldStartInAutoPause(...)` SHALL return `true` only when `hasSpeedSource == true`, `startInAutoPauseEnabled == true`, sport auto-pause is enabled, and current speed is below threshold (or null/zero/invalid).
  - **REQ-TRK-044.4.1** (*Direct `AUTO_PAUSED` Workout Start*): When `shouldStartInAutoPause` is `true`, tracking SHALL start directly in `PAUSED` (`isAutoPaused = true`) and `AutoPauseState.AUTO_PAUSED` without waiting for pause debounce, starting in `TRACKING` otherwise.
  - **REQ-TRK-044.4.2** (*Mid-Workout Speed Source Removal Recovery*): If `hasSpeedSource` becomes `false` while in `AUTO_PAUSED`, `AutoPauseManager` SHALL transition to `SENSOR_LOST` with `triggerResume = true` so sensorless workouts cannot remain stuck paused.
  - **REQ-TRK-044.5** (*9-Locale Parity*): Start-in-auto-pause toggle strings SHALL maintain 100% 9-locale parity.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `startInAutoPauseEnabled == true`, bike auto-pause enabled, and `0.0 m/s` with `hasSpeedSource == true` vs. `hasSpeedSource == false`, *When* starting or losing all speed sources mid-ride, *Then* stationary start with a speed source enters `AUTO_PAUSED`, sensorless start enters `TRACKING`, and mid-ride removal triggers `SENSOR_LOST` with `triggerResume = true`.

---

## 6. Cockpit Derived Metrics, Responsive Layouts, Display Elements & HRV Zones

### REQ-TRK-019: Real-Time Power-to-Weight (W/kg) Telemetry & Weight Baseline [Verified]
- **Tests**: `TST-TRK-011`
- **System Requirement(s)**: `SYSREQ-TRK-006`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `SettingsDataStore.kt`, `SettingsDataStoreJavaHelper.kt`, `SensorType.java`, `PowerToWeightFormatter.java`, `SensorFilterDefaults.kt`, `CyclingPowerMetricsDevice.java`, `ZonesSettingsActivity.kt`, `SensorGridScreen.kt`, `AthleteWeightDialog.kt`
- **Rationale**: Mass-normalized power (`W/kg`) enables climbing pacing using canonical kilogram DataStore persistence (`athleteWeightKgFlow`), `@JvmStatic` Java accessors, and unconfigured weight fallback dialogs (`ATT-1289`).
- **Description**:
  - **REQ-TRK-019.1.1** (*Canonical Weight Preference & Clamping*): Athlete body weight SHALL persist in canonical kilograms constrained to `[30.0, 300.0] kg` (or `0.0f` when unconfigured), clamping out-of-range inputs to bounds.
  - **REQ-TRK-019.1.2** (*Imperial Body Weight Conversion*): Under Imperial units (`MyUnits.IMPERIAL`), UI display and entry SHALL convert pounds (`lbs`) against canonical kilograms using `1 kg = 2.20462262185 lbs`.
  - **REQ-TRK-019.2** (*`POWER_TO_WEIGHT` Sensor, Formatter & Default Filter*): `SensorType.POWER_TO_WEIGHT` SHALL use `PowerToWeightFormatter` (`#0.0` locale decimal format, or `"--"` for null, non-finite, or non-positive values) and default to a `3.0 s` moving average filter (`FilterType.MOVING_AVERAGE_TIME`).
  - **REQ-TRK-019.3** (*1-Hz Computed `W/kg` Emission*): `CyclingPowerMetricsDevice` SHALL emit `P / athleteWeightKg` every `1 s` when recording is active, power is non-negative, and weight exceeds `0.0` (emitting `null` otherwise).
  - **REQ-TRK-019.4** (*Zone Settings Athlete Baselines UI*): `ZoneSettingsScreen` SHALL display configured body weight in the active unit alongside cycling FTP with modal editing and validation.
  - **REQ-TRK-019.5** (*Cockpit Fallback & Weight Prompt*): Unconfigured `POWER_TO_WEIGHT` tiles SHALL display `"-- W/kg"` and open `AthleteWeightDialog` on tap or field selection, commencing live emission immediately on save without service restart.
  - **REQ-TRK-019.6** (*9-Locale Parity*): All power-to-weight and weight baseline strings SHALL maintain 100% parity across all 9 locales.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `75.0 kg` (or `165.3 lbs`) and `300 W` filtered power vs. unconfigured `0.0 kg`, *When* evaluated on the cockpit, *Then* configured telemetry renders `"4.0 W/kg"`, unconfigured renders `"-- W/kg"`, and saving via `AthleteWeightDialog` starts live emission immediately.

### REQ-TRK-020: Live Normalized Power (NP) & Intensity Factor (IF) Telemetry [Verified]
- **Tests**: `TST-TRK-012`
- **System Requirement(s)**: `SYSREQ-TRK-006`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Integration
- **Implementation**: `CyclingPowerMetricsDevice.java`, `SensorType.java`, `IntensityFactorFormatter.java`, `SensorFilterDefaults.kt`, `ActivityType.java`, `EditSensorFieldDialog.kt`
- **Rationale**: Real-time Coggan NP and IF quantify neuromuscular ride intensity from a synchronized `1 Hz` engine in `CyclingPowerMetricsDevice` (`ATT-1290`; warm-up behavior extended to growing `1..29 s` window in `REQ-TRK-023`).
- **Description**:
  - **REQ-TRK-020.1** (*Sensor & Formatter Definitions*): `SensorType.NORMALIZED_POWER` (`"NP"`, `"W"`, `IntegerFormatter`) and `SensorType.INTENSITY_FACTOR` (`"IF"`, dimensionless, `IntensityFactorFormatter` `#0.00`) SHALL map to the power icon.
  - **REQ-TRK-020.2.1** (*30-Second Rolling Power & 4th-Power Mean*): `CyclingPowerMetricsDevice` SHALL compute rolling `30 s` average power (ingesting `0 W` coasting samples) and emit `NP = (mean(P_rolling^4))^(1/4)` (supporting `1..29 s` warm-up per `REQ-TRK-023`).
  - **REQ-TRK-020.2.2** (*Intensity Factor & Active Pause Gating*): `IF` SHALL equal `NP / FTP` when `FTP > 0` and emit `null` (`"--"`) when FTP is unconfigured, while both window updates and cumulative sums freeze whenever `TrainingApplication.isRecordingSuspended()` is true.
  - **REQ-TRK-020.3** (*Concurrency & Teardown Release*): `CyclingPowerMetricsDevice` metric calculation, buffer mutation, and emissions SHALL remain thread-safe and terminate scheduled updates on teardown.
  - **REQ-TRK-020.4** (*Instantaneous Filter Defaults*): `NORMALIZED_POWER` and `INTENSITY_FACTOR` SHALL default to `FilterType.INSTANTANEOUS`.
  - **REQ-TRK-020.5** (*`BIKE_POWER` Profile Registration*): Both metrics SHALL be registered in `ActivityType.BIKE_POWER`.
  - **REQ-TRK-020.6** (*Unconfigured FTP Guidance*): Selecting `INTENSITY_FACTOR` in `EditSensorFieldDialog` while FTP is unconfigured SHALL present guidance linking directly to Zone Settings.
  - **REQ-TRK-020.7** (*9-Locale Parity*): All NP and IF strings and guidance copy SHALL maintain 100% parity across all 9 locales.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `200 W` steady vs. `100 W`/`300 W` intervals with `FTP = 300 W`, *When* evaluated under active vs. paused tracking, *Then* interval NP exceeds `200 W`, `240 W` NP yields `"0.80"` IF, unconfigured FTP prompts guidance, and paused ticks leave accumulators unchanged.

### REQ-TRK-021: Real-Time Mechanical Work (kJ) and Training Stress Score (TSS) Telemetry [Verified]
- **Tests**: `TST-TRK-013`
- **System Requirement(s)**: `SYSREQ-TRK-006`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `CyclingPowerMetricsDevice.java`, `SensorType.java`, `SensorFilterDefaults.kt`, `ActivityType.java`, `EditSensorFieldDialog.kt`
- **Rationale**: Mechanical work (`kJ`) supports fueling calculations and live `TSS` guides endurance load pacing alongside NP/IF (`ATT-1291`; warm-up extended in `REQ-TRK-023`).
- **Description**:
  - **REQ-TRK-021.1** (*Work & TSS Sensor Definitions*): `SensorType.WORK_KJ` (`"kJ"`, `IntegerFormatter`, non-instantaneous) and `SensorType.TSS` (`"TSS"`, unitless, `IntegerFormatter`, non-instantaneous) SHALL map to the power icon.
  - **REQ-TRK-021.2.1** (*Mechanical Work Integration*): On every active non-suspended `1 s` tick with valid `P(t) >= 0.0 W`, `CyclingPowerMetricsDevice` SHALL accumulate `W_joules += P(t) * 1.0 s` and emit `W_joules / 1000.0` from second `1`.
  - **REQ-TRK-021.2.2** (*TSS Formula, Pause Gating & Session Reset*): When `FTP > 0`, `NP >= 0`, and `IF >= 0`, `TSS` SHALL emit `(t * NP * IF) / (FTP * 3600.0) * 100.0` (freezing during pause and resetting `W_joules = 0`, `t = 0`, and `null` emissions on `resetSession()`).
  - **REQ-TRK-021.3** (*Concurrency Invariant*): Work and TSS accumulation and emissions SHALL execute safely under `CyclingPowerMetricsDevice` synchronization.
  - **REQ-TRK-021.4** (*Instantaneous Filter Defaults*): `WORK_KJ` and `TSS` SHALL default to `FilterType.INSTANTANEOUS`.
  - **REQ-TRK-021.5** (*`BIKE_POWER` Profile Registration*): `WORK_KJ` and `TSS` SHALL be registered in `ActivityType.BIKE_POWER`.
  - **REQ-TRK-021.6** (*Unconfigured FTP Guidance*): Selecting `TSS` in `EditSensorFieldDialog` while FTP is unconfigured SHALL display the Zone Settings FTP guidance prompt.
  - **REQ-TRK-021.7** (*9-Locale Parity*): All `work_kj` and `tss` resource keys SHALL maintain 100% parity across all 9 locales.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `200 W` for `10 s` and `250 W` for `3600 s` at `FTP = 250 W`, *When* evaluated active vs. suspended, *Then* Work reaches `2.0 kJ` in `10 s`, TSS reaches `100` at `3600 s`, unconfigured FTP emits `"--"` with edit guidance, and pause freezes both metrics.

### REQ-TRK-023: Growing 1..29s Warm-Up Rolling Window for NP, IF, and TSS [Verified]
- **Tests**: `TST-TRK-015`
- **System Requirement(s)**: `SYSREQ-TRK-005`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `CyclingPowerMetricsDevice.java`, `NormalizedPowerMathTest.kt`, `MechanicalWorkAndTssMathTest.kt`, `CyclingPowerMetricsDeviceTest.kt`
- **Rationale**: Showing `NP`, `IF`, and `TSS` immediately from second `1` during startup and after `> 30 s` pause flushes eliminates misleading `"--"` warm-up delays while preserving Welford 4th-power math (`ATT-3778`, Rule 40).
- **Description**:
  - **REQ-TRK-023.1** (*Growing Rolling Window & Welford Mean*): Whenever `1 <= k <= 30` samples occupy `mPowerWindow30s`, `CyclingPowerMetricsDevice` SHALL compute `pRolling = sum / k` and update Welford's online 4th-power running mean starting at `k = 1`.
  - **REQ-TRK-023.2** (*Immediate Second-1 Emission*): Starting at `k = 1`, `CyclingPowerMetricsDevice` SHALL emit non-null `NORMALIZED_POWER` and (when `FTP > 0`) non-null `INTENSITY_FACTOR` and `TSS`.
  - **REQ-TRK-023.3** (*Full 30s Transition & Empty Guard*): From `k = 30` onward the rolling average SHALL use the 30-sample sliding FIFO window, emitting `null` only when the window is empty or instantaneous power is null, non-finite, or negative.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `250 W` from second `1` (`FTP = 250 W`) or post-`>30 s` pause buffer flush, *When* ticks `1..29` evaluate, *Then* `NP`, `IF`, and `TSS` emit valid values immediately from `k = 1` and transition seamlessly to the full 30-sample window at `k = 30`.

### REQ-TRK-040: Landscape Dual-Pane Split, Widescreen Grid & Sub-Pane Docking [Verified]
- **Tests**: `TST-TRK-040`
- **System Requirement(s)**: `SYSREQ-TRK-006`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `SensorGridScreen.kt`, `SensorFieldView.kt`, `TrackingTabsScreen.kt`, `MainActivityWithNavigation.kt`
- **Rationale**: Handlebar and indoor-trainer mounts require landscape orientation with non-occluded left telemetry beside the map pane while honoring the portrait lock setting (`ATT-52`, Epic `ATT-2144`).
- **Description**:
  - **REQ-TRK-040.1** (*Orientation Adaptation & Portrait Lock*): The tracking cockpit SHALL adapt dynamically to landscape orientation unless `forcePortrait` is enabled in Display Settings to enforce portrait lock.
  - **REQ-TRK-040.2** (*50/50 Landscape Map Split*): In landscape mode with `showMap == true`, `SensorGridScreen` SHALL render a horizontal `50/50` split placing scrollable sensor fields on the left half and `TrackingMapContainer` with `ElevationProfile` on the right half.
  - **REQ-TRK-040.3** (*Map-Pane Sub-Sheet Docking*): In landscape split mode, active `LiveSegmentSheet` or `LiveClimbSheet` panels SHALL dock exclusively inside the right map pane so left-pane telemetry stays completely visible and interactive.
  - **REQ-TRK-040.4** (*Landscape Widescreen Grid*): In landscape mode with `showMap == false`, the sensor grid SHALL expand across the full horizontal width with proportionally scaled telemetry tiles.
  - **REQ-TRK-040.5** (*Landscape Configuration & Ambient Overlays*): Configuration gestures (edit, add/remove, drag reorder) and ambient overlays (`TurnPromptBanner`, `ForkDecisionCard`, `ReturnNavigationHud`, `AutoPauseHudBanner`) SHALL remain fully functional in landscape mode without displacing pane allocation.

**Acceptance Criteria (Given-When-Then)**:
• *Given* landscape rotation with `forcePortrait` off and `showMap = true` vs. `false`, *When* segments/climbs trigger or configuration mode opens, *Then* `showMap = true` splits `50/50` with right-docked sub-sheets keeping telemetry visible, `showMap = false` fills full width, and `forcePortrait = true` prevents rotation.

### REQ-TRK-045: Non-Recording Status Banner & Sensor Grid Opacity Dimming [Verified]
- **Tests**: `TST-TRK-045`
- **System Requirement(s)**: `SYSREQ-TRK-005`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `TrackingTabsScreen.kt`, `SensorGridScreen.kt`, `Color.kt`, `strings.xml`
- **Rationale**: A stationary floating HUD banner and `0.6f` grid dimming give unmistakable feedback when the user views sensor tabs without active recording (`ATT-4856`, hoisted in `ATT-5283`).
- **Description**:
  - **REQ-TRK-045.1.1** (*Stationary Floating Non-Recording Banner*): In `ScreenMode.TRACKING` on non-control tabs (`currentPage > 0`) when recording is not active (`READY` or `PAUSED`), `TrackingTabsScreen` SHALL display a stationary primary-blue `NonRecordingStatusBanner` at top center (`Not Started` + `"Start"` for `READY`, `Paused` + `"Resume Now"` for manual pause, `Auto-Paused` + `"Resume Now"` for auto-pause), staying hidden on page `0`.
  - **REQ-TRK-045.1.2** (*Banner Action Broadcasts*): `NonRecordingStatusBanner` action buttons SHALL dispatch `REQUEST_START_TRACKING` on `"Start"` and `REQUEST_RESUME_FROM_PAUSED` on `"Resume Now"`.
  - **REQ-TRK-045.2** (*Grid Opacity Dimming*): In `ScreenMode.TRACKING` while non-recording (`READY`/`PAUSED`/`AUTO_PAUSED`), sensor grid content SHALL dim to `alpha = 0.6f` beneath the full-brightness banner, remaining `alpha = 1.0f` during `TRACKING`, `CONFIGURATION`, and `PREVIEW`.
  - **REQ-TRK-045.3** (*Synchronous State Observation*): `SensorGridScreen` and `TrackingTabsScreen` SHALL update banner visibility, label, and grid alpha synchronously upon tracking mode or auto-pause state changes.
  - **REQ-TRK-045.4** (*9-Locale Parity*): `cockpit_status_not_started` and `cockpit_status_paused` strings SHALL maintain 100% 9-locale parity.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `ScreenMode.TRACKING` on page `> 0` across `READY`, `PAUSED`, `AUTO_PAUSED`, and `TRACKING` vs. `CONFIGURATION`, *When* rendered or swiped across tabs, *Then* non-recording states pin the appropriate blue action banner above a `0.6f`-alpha grid, whereas `TRACKING` and non-tracking modes render at `1.0f` with no banner.

### REQ-TRK-046: Per-Sensor-Field Value and Bar Display Elements Gating [Verified]
- **Tests**: `TST-TRK-046`, `TST-TRK-087`
- **System Requirement(s)**: `SYSREQ-TRK-005`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `TrackingViewsDatabaseManager.java`, `TrackingViewsRepository.kt`, `SensorFieldState.kt`, `EditSensorFieldViewModel.kt`, `EditSensorFieldDialog.kt`, `SensorFieldView.kt`, `TrackingViewModel.kt`, `ZonesSettingsActivity.kt`, `DatabaseSchemaRegistry.kt`
- **Rationale**: Per-field `ShowValue`/`ShowBar` flags let athletes mix numeric and gauge tiles while preventing blank cards via empty-tile fallback and migrating legacy global `showGauge` settings (`ATT-4841`, `ATT-4927`).
- **Description**:
  - **REQ-TRK-046.1** (*Schema v18 Migration & Global Preference Carryover*): Upgrading `TrackingViewsDbHelper` to `DB_VERSION = 18` SHALL set `ShowBar` from legacy `showGauge` for sport-valid `HR`/`POWER` rows, `1` for `BIKE` `PEDAL_POWER_BALANCE`/`W_PRIME_BAL`, and `0` elsewhere while forcing `ShowValue = 1` whenever `ShowBar == 0`.
  - **REQ-TRK-046.2.1** (*Sport-Dependent `isBarSupported` Predicate*): `isBarSupported(SensorType, BSportType)` SHALL allow bars for `HR` (`RUN`/`BIKE`), `POWER`/`PEDAL_POWER_BALANCE`/`W_PRIME_BAL` (`BIKE`), and `HRV_DFA_A1` (all sports per `REQ-TRK-061.4`), returning `false` otherwise.
  - **REQ-TRK-046.2.2** (*Dialog Visibility & Non-Empty Selection Guard*): `EditSensorFieldDialog` SHALL hide display-element toggles whenever `isBarSupported` is false (saving `showValue = true, showBar = false`) and prevent simultaneous deselection of all visible elements.
  - **REQ-TRK-046.3** (*Cockpit Empty Tile Fallback*): `SensorFieldView` SHALL render the numeric value row whenever `showValue == true || !hasActiveBar` so no tile renders blank.
  - **REQ-TRK-046.4** (*Removal of Global `showGauge` Toggle*): `ZonesSettingsActivity` SHALL omit the legacy global `showGauge` toggle row so per-field `showBar` acts as single source of truth.
  - **REQ-TRK-046.5** (*9-Locale Parity*): `sensor_field_display_elements_title`, `sensor_field_show_value`, and `sensor_field_show_bar` SHALL maintain 100% 9-locale parity.
  - **REQ-TRK-046.6** (*Bike-Gated Pedal Balance & W' State*): `TrackingViewModel` SHALL publish `pedalBalanceState` and `wPrimeBatteryState` strictly for `BSportType.BIKE`.

**Acceptance Criteria (Given-When-Then)**:
• *Given* v18 migration with `HR` `showGauge = false`, an `Other`-sport HR field, or a bar-only field without bar state, *When* migrated, edited, or rendered, *Then* migration preserves `ShowBar = 0`, `Other`-sport hides bar toggles, and `SensorFieldView` falls back to rendering the numeric value.

### REQ-TRK-054: Hardware Volume Keys Cockpit Tab Cycling [Verified]
- **Tests**: `TST-TRK-054`
- **System Requirement(s)**: `SYSREQ-TRK-006`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `TrackingTabsPageResolver.kt`, `MainActivityWithNavigation.kt`, `TrackingTabsScreen.kt`, `DisplaySettingsDialog.kt`, `TrainingApplication.java`
- **Rationale**: Physical volume button tab cycling with cyclic wrap-around keeps cockpit navigation reliable in rain, cold, or gloved rides (`ATT-4838`, `ATT-5879`).
- **Description**:
  - **REQ-TRK-054.1** (*Cyclic Wrap-Around Page Resolution*): `TrackingTabsPageResolver.resolveNextPage(currentPage, pageCount, forward)` SHALL compute `(currentPage + 1) % pageCount` when forward, `(currentPage - 1 + pageCount) % pageCount` when backward, and `0` when `pageCount <= 1`.
  - **REQ-TRK-054.2** (*Window Key Interception & Audio HUD Suppression*): When an active tab interceptor is registered, `MainActivityWithNavigation` SHALL consume both `ACTION_DOWN` and `ACTION_UP` for `KEYCODE_VOLUME_UP` and `KEYCODE_VOLUME_DOWN` so the Android volume HUD stays suppressed.
  - **REQ-TRK-054.3** (*Tracking-Mode Scoped Registration*): `TrackingTabsScreen` SHALL register the volume interceptor exclusively while `screenMode == ScreenMode.TRACKING` and `volumeKeysSwitchCockpitTabs()` is enabled, unregistering immediately in `CONFIGURATION` mode or on screen exit so normal audio control resumes.
  - **REQ-TRK-054.4** (*Display Settings Toggle & Default*): `TrainingApplication.DEFAULT_DISPLAY_OPTIONS` SHALL enable `"volumeKeysSwitchCockpitTabs"` by default, exposed via `DisplaySettingsDialog` alongside existing display toggles.
  - **REQ-TRK-054.5** (*9-Locale Parity*): `prefs_volume_keys_switch_cockpit_tabs_title` and `prefs_volume_keys_switch_cockpit_tabs_summary` SHALL maintain 100% 9-locale parity.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `volumeKeysSwitchCockpitTabs` enabled on a 3-tab cockpit in `ScreenMode.TRACKING` vs. `CONFIGURATION`, *When* pressing Volume Up on tab `2` or Volume Down on tab `0`, *Then* tracking wraps cyclically (`2 -> 0`, `0 -> 2`) with no volume HUD, whereas non-tracking screens adjust device volume normally.

### REQ-TRK-059: Configurable Live Sparkline Graph Tiles Across Numeric Sensors [Verified]
- **Tests**: `TST-TRK-059`
- **System Requirement(s)**: `SYSREQ-TRK-005`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `TrackingViewsDatabaseManager.java`, `SensorFieldView.kt`, `EditSensorFieldDialog.kt`, `LiveSparklineBuffer.kt`, `SensorSparklineView.kt`, `BANALServiceRepository.kt`, `TrackingViewModel.kt`, `ATrainingTrackerApp.kt`, `TrackingTabsScreen.kt` (`TrackingTabsBackHandlers`, `Modifier.heightIn`/`weight`, `BackHandler`, `DisposableEffect`)
- **Rationale**: In-tile sparklines with bounded ring/decimated buffers, singleton repository retention, stepped time-horizon controls, X-axis span labels, preview/placeholder fallbacks, and clean Back navigation surface metric trends without layout collapse or battery drain (`ATT-1294`, `ATT-6689`, `ATT-6690`, `ATT-6695`, `ATT-6710`, `ATT-7314`, `ATT-7522`, `ATT-9929`).
- **Description**:
  - **REQ-TRK-059.1** (*Schema v19 Migration*): `TrackingViewsDbHelper` SHALL upgrade to `DB_VERSION = 19`, adding `ShowGraph` (default `0`) and `GraphHorizonS` (default `300`) to `ROWS_TABLE` without losing layout data.
  - **REQ-TRK-059.2** (*Numeric SensorType Graph Gating*): `isGraphSupported(sensorType)` SHALL return `true` for numeric `DOUBLE`/`INTEGER` sensors and `false` for string diagnostics (`ACCUMULATED_SENSORS`, `SENSORS`, `TIME_OF_DAY`), timers/lap counters (`TIME_TOTAL`, `TIME_ACTIVE`, `TIME_LAP`, `LAP_NR`), and coordinates (`LATITUDE`, `LONGITUDE`).
  - **REQ-TRK-059.3** (*Graph Chip & Stepped 7-Stop Horizon Selector*): `EditSensorFieldDialog` SHALL expose a `Graph` toggle for supported sensors and a 7-stop time-horizon selector (`60s`, `120s`, `300s`, `600s`, `1200s`, `3600s`, `0s` Full Workout) with localized duration badge and min/max hints.
  - **REQ-TRK-059.4** (*Bounded Sparkline Buffers & Pairwise Decimation*): `LiveSparklineBuffer` SHALL use a fixed capacity buffer for `1m..1h` horizons and apply pairwise decimation above `300` samples for Full Workout mode (`<= 1 KB` per tile).
  - **REQ-TRK-059.5** (*Tile Sparkline Composition*): `SensorFieldView` SHALL render `SensorSparklineView` beneath values in Value+Graph mode or full-card in Graph-only mode using theme colors and zero state mutation during render.
  - **REQ-TRK-059.6** (*Repository Buffer Persistence*): `BANALServiceRepository` SHALL hold active `LiveSparklineBuffer` instances across navigation and activity lifecycles, clearing only on workout reset/start boundaries.
  - **REQ-TRK-059.7** (*Non-Emitting Tick Sample Retention*): `TrackingViewModel.applySensorData` SHALL retain accumulated sparkline samples for graph-enabled tiles whenever a tick omits that sensor instead of resetting to empty.
  - **REQ-TRK-059.8** (*Root Back Backgrounding*): On the root `START_TRACKING` screen at page `0` with no overlay, system Back SHALL move the task to the background (`moveTaskToBack(true)`) without destroying activity state.
  - **REQ-TRK-059.9.1** (*X-Axis Elapsed Span Tracking & Labels*): `LiveSparklineBuffer.currentSpanSeconds` SHALL track elapsed seconds clamped to fixed horizons (or unclamped across decimated Full Workout), rendering `-T`, `-T/2` (`-M:SS` or `-H:MM:SS`), and localized `sparkline_axis_now` below the curve.
  - **REQ-TRK-059.9.2** (*9-Locale Parity*): `sparkline_axis_now` and horizon/cockpit strings SHALL maintain 100% 9-locale parity.
  - **REQ-TRK-059.10.1** (*Graph-Only Non-Zero Height Constraint*): In Graph-only mode (`!showValue && showGraph`), `SensorFieldView` SHALL enforce a minimum sparkline height of `resolveSparklineHeight(viewSize, isGraphOnly = true)` so intrinsic-height rows cannot collapse the canvas to `0 px`.
  - **REQ-TRK-059.10.2** (*Workout Start & Reset Buffer Clearance*): Transitioning `READY -> TRACKING` or receiving `RESET_ACCUMULATORS_INTENT` SHALL clear all sparkline buffers so idle pre-start readings never leak into a new workout.
  - **REQ-TRK-059.11.1** (*Configuration Preview & Empty Tracking Placeholder Curve*): When `sparklineSamples` is empty, `SensorFieldView` SHALL supply `DEFAULT_PREVIEW_SPARKLINE_SAMPLES` with `isPlaceholder = false` in `CONFIGURATION`/`PREVIEW` modes (and in `EditSensorFieldDialog`) vs. `isPlaceholder = true` in `TRACKING` mode until live data arrives.
  - **REQ-TRK-059.11.2** (*Placeholder Visual Distinction*): When `isPlaceholder == true`, `SensorSparklineView` SHALL render a dimmed (`alpha = 0.35f`) dashed trend polyline without terminal dot and `0.5f`-alpha X-axis labels.
  - **REQ-TRK-059.12** (*Horizon Change Buffer Migration*): Updating a tile's `horizonSeconds` with matching `configHash` SHALL migrate prior samples and elapsed span via `LiveSparklineBuffer.transferFrom` instead of discarding history.
  - **REQ-TRK-059.13** (*Non-Control Tab Back Return*): While in `ScreenMode.TRACKING` on `currentPage != 0` with no drawer, sheet, or map overlay open, Back navigation SHALL scroll smoothly back to page `0` (`Control` tab) and keep the app foregrounded.

**Acceptance Criteria (Given-When-Then)**:
• *Given* v19 DB upgrade, Graph-only tiles in packed rows, `READY -> TRACKING` start, horizon edits, inactive tracking sensors, and Back from page `> 0`, *When* rendered and interacted with, *Then* `ShowGraph`/`GraphHorizonS` migrate cleanly, Graph-only keeps non-zero height, `READY` samples clear on start, `transferFrom` preserves samples, inactive tiles show dimmed dashed placeholders replaced immediately on telemetry arrival, and Back returns from tab `> 0` to page `0` before backgrounding.

### REQ-TRK-061: Live HRV Telemetry & Aerobic Threshold Zone Indicators [Verified]
- **Tests**: `TST-TRK-061`, `TST-TRK-086`, `TST-TRK-087`
- **System Requirement(s)**: `SYSREQ-TRK-006`, `SYSREQ-TRK-012`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `SensorType.java`, `ActivityType.java`, `DfaA1Formatter.java`, `SensorFieldView.kt`, `SensorFieldState.kt`, `TrackingViewModel.kt`, `TuningPreferencesDataStore.kt`, `ZonesSettingsActivity.kt`, `HrvInfoBottomSheet.kt`, `HrvZoneIndicator.kt`, `ZoneGaugeBar.kt`, `TrackingViewsDatabaseManager.java`, `PhysiologyModelsSection.kt`, `strings_hrv.xml`
- **Rationale**: Exposing HR-gated HRV metrics (`HRV_DFA_A1`, `HRV_RMSSD`, `RR_INTERVAL`, `HRV_ARTIFACT_RATE`, `HRV_SDNN`), 3-segment proportional zone gauges with athlete-configurable `T1`/`T2` boundaries, and educational disclosures keeps live aerobic pacing accurate and consistent (`ATT-3542`, `ATT-7520`, `ATT-7741`, `ATT-7742`, `ATT-8712`).
- **Description**:
  - **REQ-TRK-061.1** (*HR-Gated HRV Sensor Exposure*): `ActivityType.getSensorTypeArray()` SHALL expose HRV sensors (`HRV_DFA_A1`, `HRV_RMSSD`, `RR_INTERVAL`, `HRV_ARTIFACT_RATE`, `HRV_SDNN`) only when HR capability exists (`SensorType.HR` or paired HR device).
  - **REQ-TRK-061.2** (*Formatters & Artifact Gating Icon*): `DfaA1Formatter` SHALL render `0.00` (or `"--.--"` with an amber warning icon when `isArtifactGated == true` or value is unavailable), while `HRV_RMSSD` formats integer `ms`.
  - **REQ-TRK-061.3.1** (*Semantic HRV Colors & Dedicated Options*): Across all sports, `HRV_DFA_A1` SHALL resolve display options from `hrvDisplayOptions` and map colors to `TTColor.Zone2` (`> T1`), `TTColor.Zone3` (`T2..T1`), `TTColor.Zone4` (`< T2`), or neutral outline when artifact-gated.
  - **REQ-TRK-061.3.2** (*3-Segment Proportional HRV Gauge & Zone Labels*): `HrvZoneIndicator.calculateZoneGaugeState` SHALL produce a 3-segment `ZoneGaugeState` (`Zone2`/`Zone3`/`Zone4`, proportional weights over `[1.20, 0.20]`, continuous `needleFraction`, null on invalid `alpha1`) displaying localized labels (`Aerobic`/`Transition`/`Anaerobic`) via optional `zoneLabels` without `"Z2"`/`"Z3"`/`"Z4"`.
  - **REQ-TRK-061.4.1** (*Configurable `T1`/`T2` Bounds & Dedicated HRV Tab*): `TuningPreferencesDataStore` SHALL persist `dfaA1ThresholdT1` (`0.75f`) and `dfaA1ThresholdT2` (`0.50f`) within `[0.20, 1.50]` enforcing `T1 >= T2 + 0.05f`, exposed via a dedicated 4th tab (`HRV (DFA a1)`) in `ZoneSettingsScreen` with dual-thumb `0.30..1.20` slider (`Zone2` left, `Zone3` middle, `Zone4` right), `0.01` steppers, and single-line badges without parenthetical zone numbers or redundant sliders in `PhysiologyModelsSection`.
  - **REQ-TRK-061.4.2** (*HRV Bar Support & Display Options Parity*): `isBarSupported` SHALL allow `HRV_DFA_A1` across all sports while `HrvDfaA1SettingsContent` omits the global `zone_display_gauge` toggle (`showGaugeToggle = false`, `REQ-TRK-046.4`).
  - **REQ-TRK-061.5** (*Dynamic HRV Info Sheet & 9-Locale Parity*): `HrvInfoBottomSheet` SHALL display active dynamic `T1`/`T2` values without nested scroll clipping and maintain 100% 9-locale parity across all HRV strings.

**Acceptance Criteria (Given-When-Then)**:
• *Given* HR vs. non-HR activity profiles, `alpha1 = 0.85/0.65/0.45` or `> 5.0%` artifacts, and custom thresholds `T1 = 0.80 / T2 = 0.55`, *When* configuring sensors, viewing tiles/gauges, or opening `HrvInfoBottomSheet`, *Then* non-HR profiles hide HRV sensors, artifact gating displays `"--.--"` + amber warning, 3-segment gauge shows localized `"Aerobic"`/`"Transition"`/`"Anaerobic"` without `Z2..Z4`, and `T1 >= T2 + 0.05f` updates cockpit and info sheet across all 9 locales.

---

## 7. Retired & Superseded Requirements (Traceability Archive)

### REQ-WEA-001: Support Pebble smartwatches for live metrics [Retired]
- **Retired By**: `ATT-8130`
- **Tests**: `TST-MAN-001`
- **System Requirement(s)**: Derived (SW-only) — Companion smartwatch software integration outside core BLE/ANT+ SYSREQs
- **Priority**: High
- **Type**: Functional
- **Verification Method**: On-Device Manual
- **Implementation**: Legacy Pebble integration (`PebbleService.java` / `Watchapp.java` excised in `ATT-8130`; legacy `PebbleView.db` schema identifier retained in `DatabaseSchemaRegistry.kt`)
- **Rationale**: Pebble companion smartwatch live metric streaming was originally implemented for legacy wrist hardware and retired in `ATT-8130` (`e079ff04`) when Pebble integration was removed from the codebase; ID preserved exclusively for bidirectional traceability (`REQ-PRO-161`).
- **Description**:
  - **REQ-WEA-001.1** (*Retired Capability Archive*): Pebble smartwatch live-metric companion broadcasting SHALL remain retired following `ATT-8130` excision of Pebble service and watchapp components.

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.41` | 2026-12-27 | Lane 1 Author (`ATT-10989`, `--as agent1`) | `ATT-10989` | Refined `REQ-CON-022.1` (Chesterton's Fence in `REQ-CON-084`, `req_tracking_cockpit_part4.md` `v1.0.116`) to cross-reference `REQ-CON-084` per-device `AUTO`/`0.5%`/`1%` scaling while preserving automatic BLE `Bit 1` & ANT+ `rightPedalIndicator` L/R inversion (`REQ-CON-022.1`/`.2`), legacy checkbox removal (`REQ-CON-022.3`), and 3-key string pruning (`REQ-CON-022.4`). |
| `1.0.40` | 2026-12-25 | Lane 1 Author (`ATT-10914`, `--as agent1`) | `ATT-10914` | Promoted `REQ-TRK-030` (`.5`–`.6`, symmetric with `TST-TRK-022` `v1.0.155`) to `[Verified]` after `101/101` targeted Tier-1 PASS (`PostWorkoutFinalizerTest 26/26`, `WorkoutClusterEngineLearningTest 11/11`, `MilestoneAutoNamingManagerTest 6/6`, `VehicleDrivingStopTrimCoordinatorTest 10/10`, `TrackerServiceFinalizationTest 48/48`) and static-analysis baseline checks (`N/A - 0 UI string changes`). |
| `1.0.39` | 2026-12-25 | Lane 1 Author (`ATT-10914`, `--as agent1`) | `ATT-10914` | Refined `REQ-TRK-030` (`[Planned]`, `.5`–`.6` + Chesterton's Fence, symmetric with `TST-TRK-022` `v1.0.154`): added custom workout name and manual `CLUSTER_ID > 0` sovereignty across live finalization (`PostWorkoutFinalizer`, `WorkoutClusterEngine`) and unconditional custom-name preservation across deferred and non-deferred post-trim recomputation (`PostTrimMetadataRecomputer`) (`N/A - 0 UI string changes`). |
| `1.0.34` | 2026-12-16 | Lane 3 Author (`ATT-10444`, `--as agent1`) | `ATT-10444` | Restructured shard to Wave 1 feature-structured Q1–Q5 specification (`REQ-PRO-161`, `docs/coding_standards.md` §5.14): organized 111 requirements across 6 capability sections + Section 7 Retired Traceability Archive (`REQ-WEA-001` marked `[Retired]` by `ATT-8130`); backfilled all 71 missing `- **Description**:` blocks grounded in `app/src/main/`; decomposed multi-`SHALL` blocks into atomic numbered sub-REQs with zero `MUST` leakage; moved implementation/process constraints out of normative descriptions; repaired 9 legacy `\|\|`-truncated entries (`REQ-CON-017`, `019`, `021`, `REQ-TRK-015`, `022`, `028`, `029`, `036`, `037`); preserved 100% of REQ IDs, sub-REQ anchors, `Tests`, and `System Requirement(s)` links within `< 4,000` lines. |
| `1.0.35` | 2026-12-19 | Lane 1 Author (`ATT-10716`, `--as agent1`) | `ATT-10716` | Refined `REQ-CON-055.3` (`[Planned]`, symmetric with `TST-CON-055` `v1.0.285`): absent-DIS, null/empty, and `3000 ms` timeout fallback registrations preserve `hasHardwareBrake = (mRadarControlWriteChar != null)` (`true` for RearVue 820 `6a4e2f11`, `false` for legacy `6a4e3202`). |
| `1.0.36` | 2026-12-19 | Lane 1 Author (`ATT-10716`, `--as agent1`) | `ATT-10716` | Promoted `REQ-CON-055` (`REQ-CON-055.3`, symmetric with `TST-CON-055` `v1.0.286`) to `[Verified]` (`BTLERadarDeviceTest 85/85`, `RadarLightControllerTest 50/50`, `ArchitectureConformanceContractTest 16/16`, `DetailedDesignParityContractTest 3/3`; `docs/engineering/test_evidence/tickets/ATT-10716/`). |
| `1.0.37` | 2026-12-24 | Lane 1 Author (`ATT-10888`, `--as agent1`) | `ATT-10888` | Refined `REQ-FIL-012` (`.4.2`, `.5`, `.6`, `[Planned]`, symmetric with `TST-FIL-004` `v1.0.152` & `REQ-FIL-102`): updated VAM bounds to asymmetric `[-8000, 3000] m/h` (`SensorType.MIN_VERTICAL_SPEED_MPH`..`MAX_VERTICAL_SPEED_MPH`) and retired the 300 s `cAltitudeSuperFilter` in favor of `21 s` `cAltitudeFilter` + `2.5 m` peak-tracking hysteresis (`N/A - 0 string changes`). |
| `1.0.38` | 2026-12-24 | Lane 1 Author (`ATT-10888`, `--as agent1`) | `ATT-10888` | Promoted `REQ-FIL-012` (`.4.2`, `.5`, `.6`, symmetric with `TST-FIL-004` `v1.0.153` & `REQ-FIL-102` `v1.0.110`) to `[Verified]` after Gate 3 (`ATT-10932`) PASS, `203/203` targeted Tier-1 PASS across `10` suites (`VerticalSpeedAndSlopeDeviceTest 31/31`, `AttFusedDeviceTest 40/40`, `ErtsPostWorkoutRecomputerTest 40/40`, `SensorTypeUnitsContractTest 3/3`), static-analysis baselines PASS, and SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10888/` (`N/A - 0 string changes`). |
| `1.0.33` | 2026-12-07 | Lane 1 Author (`ATT-9521`, `--as agent1`) | `ATT-9521` | Pruned over-broad `SYSREQ-TRK-004` / dual-derived links to authentic `SYSREQ-*` parents or explicit `Derived (SW-only)` rationales for exact bidirectional `SYS <-> SWE` traceability (Finding `C-07`). |
| `1.0.32` | 2026-12-06 | Lane 1 Author (`ATT-10168`, `--as agent1`) | `ATT-10168` | Updated `REQ-TRK-022` (`[Planned]`) for Google Play FGS minimization: removed dead `FOREGROUND_SERVICE_HEALTH`, `TrackerService.hasHealthPermission()`, `TrackerService` `\|health`, and unused `BANALService` `foregroundServiceType`, retaining strictly `FOREGROUND_SERVICE_LOCATION` (+ `WorkoutPostProcessingService` `shortService`). |
| `1.0.31` | 2026-12-04 | Lane 1 Author (`ATT-9929`, `--as agent1`) | `ATT-9929` | Added and verified `REQ-TRK-059.13` (`TrackingTabsBackHandlers` in `TrackingTabsScreen.kt`) specifying Back navigation from non-control tracking tabs (`currentPage != 0`) back to Control Tracking view (`page 0`) while preserving `REQ-TRK-059.8` `moveTaskToBack(true)` on page `0` and LIFO overlay/`CONFIGURATION`/`PREVIEW` precedence (`TST-TRK-059.13`, `N/A - 0 string changes`). |
| `1.0.30` | 2026-12-01 | Lane 1 Author (`ATT-9950`, `--as agent1`) | `ATT-9950` | Refined `REQ-TRK-050.5` for handlebar-legible iTPMS banner ergonomics (`TpmsAlertBanner.kt`, `ic_tpms_warning.xml`): enlarged `titleLarge` bold & `bodyLarge` typography, `40.dp` ISO tire-pressure icon, `56.dp × 56.dp` dismiss touch target, and bidirectional `SwipeToDismissBox` without flipping `HorizontalPager`. |
| `1.0.29` | 2026-11-28 | Lane 3 Author (`ATT-9814`, `--as agent1`) | `ATT-9814` | Promoted `REQ-CON-065` to `[Verified]` after Stage 4–5 implementation (`RadarLightController.kt` `1,072` LoC, `TrackerService.java` `3,210/3,220` LoC, `BTLERadarDevice.java` `1,485/1,500` LoC, `ANTBikeRadarDevice.kt` `672` LoC), `206/206` PASS across 12 targeted unit/contract suites (`0` fail, `0` err, `0` skip, `0` new warnings), and clean `emulator-5554` APK install & cold-boot smoke (`0` crashes). |
| `1.0.28` | 2026-11-28 | Lane 3 Author (`ATT-9814`, `--as agent1`) | `ATT-9814` | Added `[Planned]` `REQ-CON-065` (`.1`–`.4`, `SYSREQ-TRK-007`, `SYSREQ-TRK-001`) for bind-race-safe cycling resolution, resume/mid-ride radar light self-healing, and BLE/ANT+ radar search-to-`BIKE` readiness (`TST-CON-065`, `N/A - 0 string changes`). |
| `1.0.25` | 2026-11-22 | Lane 3 Author (`ATT-8123`, `--as agent1`) | `ATT-8123` | Bounce 1 concurrency hardening & sprint sync (`ATT-6178`): marked `mLightControlCharacteristic`/`mRadarControlWriteChar`/`mRadarControlNotifyChar` `volatile` with local snapshot in `setLightMode()`, guarded fallback timer posting under `mLightRegistrationLock`, and gated clamped legacy `updateHardwareLightMode()` on `writeQueued && clamped && isLegacyLightOnly` + post-write disconnect re-check (`141/141` PASS). |
| `1.0.24` | 2026-11-22 | Lane 3 Author (`ATT-8123`, `--as agent1`) | `ATT-8123` | Promoted `REQ-CON-055` to `[Verified]` after Stage 4–5 implementation (`RadarLightQuickSwitchSheet.kt` required callbacks, `BTLERadarDevice.java` `1,455` LoC atomic `mLightRegistrationLock` deferred StVZO GATT registration + bounded fallbacks + late-StVZO self-heal), `140/140` targeted tests PASS across 8 suites (`0` fail, `0` err, `0` skip), Compose preview + live `emulator-5554` boot smoke (`0` crashes). |
| `1.0.23` | 2026-11-22 | Lane 3 Author (`ATT-8123`, `--as agent1`) | `ATT-8123` | Added `[Planned]` `REQ-CON-055` (`SYSREQ-TRK-002`, `SYSREQ-TRK-007`) for required `RadarLightQuickSwitchSheet` action callbacks and StVZO-safe deferred BLE GATT registration with bounded fallbacks and disconnect isolation (`N/A - 0 string changes`). |
| `1.0.24` | 2026-11-22 | Lane 1 Author (`ATT-6178`, `--as agent1`) | `ATT-6178` | Promoted `REQ-TRK-034` to `[Verified]` following Stage 4/5 verification (`TrackerService.java` `3,550/3,559` LoC, `tracker_service.md` `v1.0.8`, pre-fix RED `2,001 ms` -> post-fix `< 100 ms` GREEN, `163/163` PASS across 24 unit/contract suites, clean `emulator-5554` smoke `0` crashes, `ATT-6178_walkthrough.md`). |
| `1.0.23` | 2026-11-22 | Lane 1 Author (`ATT-6178`, `--as agent1`) | `ATT-6178` | Amended `REQ-TRK-034` (`[Planned]`, `REQ-TRK-034.4` + Chesterton's Fence) to remove the Main-Thread blocking `mFinalizationFuture.get(...)` wait and premature unbind in `TrackerService.onDestroy()` while `mIsStopping == true`, delegating idempotent fault-isolated teardown to the post-`endWorkout` Main-Thread Runnable (`TST-TRK-092`, `N/A - no UI strings`). |
| `1.0.22` | 2026-11-19 | Lane A Flash (`ATT-8329`, `--as agent1`) | `ATT-8329` | Promoted `REQ-FIL-004`, `REQ-FIL-006`, and `REQ-CON-016` from `[Implemented]` to `[Verified]` following Stage 4/Gate 4 unit & Robolectric verification (`33/33` PASS across `BatteryDeviceTest`, `LiveWorkoutSessionAltitudeDriftTest`, `WorkoutSamplesDatabaseManagerTest`, `WorkoutSummariesAltitudeShiftTest`, `SourceTextReadingAuditContractTest`; `ATT-8329_walkthrough.md`). |
| `1.0.21` | 2026-11-18 | AI Agent (`ATT-8201`) | `ATT-8201` | Linked refined `REQ-*` entries in-place to net-new `SYSREQ-TRK-007..013` and `SYSREQ-DEX-007..008`. |
| `1.0.20` | 2026-11-18 | AI Agent (`ATT-8712`) | `ATT-8712` | Aligned `REQ-TRK-061.4` with `REQ-TRK-046.4` and `REQ-TRK-087` (`ZonesSettingsActivity` HRV tab parity). |
| `1.0.0` | 2026-11-18 | AI Agent (`ATT-8206`) | `ATT-8206` | Split oversized shard into compliant sub-shard (`<= 4,000` lines, `REQ-PRO-093.4`, `REQ-PRO-127.3`). |
