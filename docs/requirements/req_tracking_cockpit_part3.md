# Living Requirements: Tracking & Live Sensor Cockpit (Part 3 of 4)

**Document ID**: `DOC-REQ-TRK-P3`  
**Version**: 1.0.251  
**Status**: Reviewed  
**Approver**: Pending PO Sign-Off  
**Last-Approved-Baseline**: 2026-KW50 @ 8589c9ef  
**Working-Tip-State**: Reviewed (delta since 8589c9ef)  

**Domain**: `tracking_cockpit_part3`  
**Prefixes**: `CON`, `FIL`, `SEN`, `TRK`  
**Scope**: BLE/ANT+ sensor connectivity, Polar IMU/HRM & Radar control, Wheel/iTPMS calibration, ATT Fused live EKF & carriage/sport/driving inference, ERTS post-workout smoothing, sensor metadata & cockpit lifecycle (`121` requirements organized by functional capability; `<= 4,000` lines).  
**Total Requirements**: 121

---

## 1. BLE/ANT+ Connectivity, Polar IMU/HRM & Radar Control

### REQ-CON-048: Offline & Unified EditDeviceDialog Radar Tail Light Configuration & StVZO Handling [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-CON-048`
- **System Requirement(s)**: `SYSREQ-TRK-002`, `SYSREQ-TRK-007`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `EditDeviceDialog.kt`, `RadarLightModeGrid.kt`, `RadarLightController.kt`, `strings_radar.xml`
- **Rationale**: Replacing duplicated dot/segmented rows in `EditDeviceDialog` with shared `RadarLightModeGrid` (`ATT-8450`, `ATT-8678`, refining `REQ-CON-031.5`/`.7` and `REQ-CON-047.2`/`.3`) provides offline radar tail-light config while keeping `EditDeviceViewModel` draft state decoupled, connected radar-only exclusion intact, `@Preview` visibility private, and 9-locale `strings_radar.xml` unchanged.
- **Description**:
  - **REQ-CON-048.1** (*Offline Visibility & Radar-Only Exclusion*): `EditDeviceDialog` (`RadarLightControlSection`) SHALL remain visible and interactive for `DeviceType.BIKE_RADAR` when disconnected unless connected without light support (`isConnected && !isLightControlAvailable && !isSimulating`) or matching a radar-only model such as `RVR315`.
  - **REQ-CON-048.2.1** (*Cold-Start DataStore Hydration & Offline Mode Selection*): `RadarLightController` SHALL hydrate `isAutoMode` and `preferredMode` from preferences before workout start or dialog open, keeping offline manual selections highlighted without falling back to `OFF` and resetting `_isStvzo` to `false` in `unregisterRadarDevice()`.
  - **REQ-CON-048.2.2** (*Direct Controller Wiring Without Draft Mutation*): `RadarLightControlSection` SHALL dispatch mode changes directly to `RadarLightController.setAutoMode()` and `setManualLightMode(mode)` without mutating `EditDeviceViewModel` draft state while preserving Workout Auto-Switch.
  - **REQ-CON-048.3.1** (*Shared `RadarLightModeGrid` & Active Subtitle Gating*): `RadarLightControlSectionContent` SHALL render the shared `RadarLightModeGrid` with `showActiveModeSubtitle = !isOffline` and existing `RadarLightMode_AUTO`, `RadarLightMode_<MODE>`, and `RadarLightStvzoNotice` semantic tags.
  - **REQ-CON-048.3.2** (*Offline Hint & StVZO Mode Pruning*): While offline, `RadarLightControlSection` SHALL display `RadarLightOfflineHint`, suppress live-mode subtitle and `RadarLightStvzoNotice` until StVZO is confirmed (`isStvzo == true`), and prune/clamp to `Automatik`, `OFF`, `SOLID` whenever `isStvzo == true`.
  - **REQ-CON-048.4** (*9-Locale Parity*): All radar tail-light grid labels, hints, and StVZO notices SHALL maintain 100% parity across all 9 locales.

**Acceptance Criteria (Given-When-Then)**:
• *Given* disconnected `RearVue8` vs. live-connected non-StVZO or StVZO radar vs. `RVR315`, *When* `RadarLightControlSectionContent` evaluates, *Then* `RVR315` omits light controls, offline renders the 2-column grid with `RadarLightOfflineHint` (no live subtitle or false StVZO banner), and online StVZO prunes flashing modes.

### REQ-CON-049: Hardware-Grounded Polar Detection & Canonical ID via BLE Services & DIS [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-CON-049`, `TST-CON-050`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-002`, `SYSREQ-DEX-007`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `BluetoothConstants.java`, `PolarOfflineCapabilityStore.kt`, `PolarOfflineGattCoordinator.kt`, `PolarPmdStreamCoordinator.kt`, `BTSearchForNewDevicesEngine.java`, `MyBTLEDevice.java`, `BTLEHeartRateDevice.java`, `PolarOnlineStreamingBridge.kt`, `DeviceDataRepository.kt`, `EditDeviceViewModel.kt`, `EditDeviceDialog.kt`
- **Rationale**: Classifying Polar H10 vs. Verity Sense and extracting 8-hex Polar IDs from GATT `PMD`/`PFTP` UUIDs and DIS `0x2A24`/`0x2A25` instead of editable device names prevents non-Polar spoofing, empty-name hiding, and rename metadata loss (`ATT-8717`, `ATT-8949`, refining `REQ-SET-104.3`, `REQ-SET-108.1`, `REQ-SET-112.1/.2`, `REQ-SET-118.2`; `Devices.db` v14 unchanged).
- **Description**:
  - **REQ-CON-049.1.1** (*Separated PMD/PFTP GATT Capability Flags*): `PolarOfflineCapabilityStore` SHALL store `hasPmdService` (`UUID_SERVICE_POLAR_PMD`) and `hasPftpService` (`UUID_SERVICE_POLAR_PFTP`) independently per normalized MAC so H10 PFTP presence never triggers Verity Sense classification.
  - **REQ-CON-049.1.2** (*Explicit Non-Polar GATT Confirmation*): On every successful `0x180D` HRM GATT service discovery, `BTLEHeartRateDevice` and `BTSearchForNewDevicesEngine` SHALL record `(hasPmd, hasPftp)` including `(false, false)` so `isConfirmedNonPolarGatt` short-circuits name heuristics.
  - **REQ-CON-049.2** (*DIS Metadata Persistence & Polar-Gated `"Sense"` Classification*): `PolarOfflineCapabilityStore` SHALL persist `0x2A24` `modelNumber`, `0x2A25`/SDK `polarDeviceId`, and derived `PolarDeviceType` (`H10`, `VERITY_SENSE`, `UNKNOWN`), classifying exact `"Sense"` as `VERITY_SENSE` only when Polar PMD/PFTP services are confirmed and rejecting `"CardioSense"`.
  - **REQ-CON-049.3.1** (*Three-Path Hardware Metadata Hydration*): The system SHALL record PMD/PFTP capabilities and DIS `0x2A24`/`0x2A25` metadata across BLE pairing discovery, standard BLE HRM connect/reconnect, and Polar SDK session callbacks.
  - **REQ-CON-049.3.2** (*Pre-Rename Legacy Backfill & Non-Polar Rename Suppression*): For pre-hardware-metadata BLE HRMs, `DeviceDataRepository` SHALL seed hardware-overridable legacy Polar identity before H10/Verity renames and suppress legacy name heuristics after non-Polar renames, always yielding to real GATT/DIS/SDK records.
  - **REQ-CON-049.4.1** (*Protocol, Name-Clear & Pre-Edit Identity Classification*): `PolarOfflineGattCoordinator` and `EditDeviceDialog` SHALL gate Polar controls strictly on `Protocol.BLUETOOTH_LE`, evaluate legacy fallback against stable pre-edit persisted identity, resolve canonical 8-hex IDs before `deviceConnected`, and keep Polar options visible when clearing `name` to `""` on hardware- or capability-confirmed sensors.
  - **REQ-CON-049.5** (*9-Locale Parity*): All Polar device capability and offline UI strings SHALL preserve 9-locale parity with zero unintended copy changes.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a GATT-confirmed non-Polar HRM or ANT+ HRM renamed `"Polar H10"`, vs. a pre-metadata Polar H10 renamed `"Brustgurt"`, vs. a hardware-confirmed `"Sense"` with `""` name, *When* classified or edited, *Then* non-Polar/ANT+ hide Polar cards, renamed H10 retains H10 metadata until GATT supersedes, and empty-name Verity Sense stays visible.

### REQ-CON-050: Live Polar-IMU Toggle Handoff & Shared-Session HR/Raw Telemetry Continuity [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-CON-050`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-002`, `SYSREQ-DEX-007`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `BANALService.java`, `DeviceDataRepository.kt`, `DeviceManager.java`, `MyBTLEDevice.java`, `PolarOnlineStreamingBridge.kt`, `PolarOfflineGattCoordinator.kt`, `PolarRawTelemetryRecorder.kt`
- **Rationale**: Toggling `polarLiveImuEnabled` mid-session requires ordered GATT/SDK handoff, already-open `SESSION_OPEN` synchronization on the shared `PolarBleApi` singleton, consistent `polarBleSessionId` lookup, and coroutine teardown so `HR`/`RR_INTERVAL` and `raw_sensor/` sidecars continue uninterrupted (`ATT-8714`, refining `REQ-SET-112.1/.2`, `REQ-CON-045.2`, `REQ-CON-049.4`).
- **Description**:
  - **REQ-CON-050.1.1** (*Live-IMU Toggle Broadcast*): `DeviceDataRepository.updateDevice()` SHALL broadcast `BANALService` Live-IMU changes with `deviceId` and `polarLiveImuEnabled` whenever `polarLiveImuEnabled` changes, both idle and during active workouts.
  - **REQ-CON-050.1.2** (*Ordered Device Replacement Handoff*): On Live-IMU toggle for paired BLE HRMs (`API >= 33`), `DeviceManager` SHALL detach `RrBeatSource`, wait for prior GATT/SDK session teardown on the active HRM instance, create the replacement driver, and re-attach `RrBeatSource`, filters, and search queue.
  - **REQ-CON-050.2** (*Shared `SESSION_OPEN` & Ready-Feature Synchronization*): When `PolarOnlineStreamingBridge.connectPersistentSession()` attaches to an already-open shared `PolarBleApi` session without fresh connect/ready callbacks, it SHALL synchronize connected state, register sensors, attach `PolarRawTelemetryRecorder`, signal `notifyStopSearching(true)`, and start already-ready HR/IMU streams.
  - **REQ-CON-050.3.1** (*Consistent In-Session `polarBleSessionId`*): `PolarOnlineStreamingBridge` SHALL retain the exact `polarBleSessionId` used to open `connectToDevice(...)` across all in-session stream control and disconnect calls regardless of dynamic `macAddress`/8-hex flips.
  - **REQ-CON-050.3.2** (*Disconnect Stream Job Cancellation*): `PolarOnlineStreamingBridge.sdkCallback.deviceDisconnected()` SHALL cancel active `HR`, `ACC`, and `GYRO` streaming jobs and clear streaming flags prior to reconnect.
  - **REQ-CON-050.4** (*Continuous `HR`/`RR` & Sidecar Recording*): Across Live-IMU enable and disable transitions, `ProxySensor`/`FilterManager`/`RrBeatSource` arbitration SHALL maintain continuous `HR`/`RR_INTERVAL` delivery and attach `PolarRawTelemetryRecorder` (`rowCount > 0`) when active.
  - **REQ-CON-050.5** (*No-UI-Impact Invariant*): Live-IMU handoff SHALL operate without introducing UI dialog or string changes.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a connected Polar H10/Verity Sense toggling `polarLiveImuEnabled` (`false <-> true`) or attaching to an already-open `SESSION_OPEN` shared session, *When* handoff and reconnect execute, *Then* prior GATT/SDK teardown finishes before replacement start, `polarBleSessionId` stays consistent, `HR`/`RR` continue seamlessly, and `PolarRawTelemetryRecorder` captures frames.

### REQ-CON-051: Non-Blocking BLE Search-Queue Timeout Handoff & Decoupled Background Reconnect [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-CON-051`
- **System Requirement(s)**: `SYSREQ-TRK-002`
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `MyBTLEDevice.java`, `MyRemoteDevice.java`, `DeviceManager.java`, `docs/architecture/detailed_design/my_btle_device.md`, `docs/architecture/detailed_design/banal_service.md`
- **Rationale**: Unblocking `DeviceManager.mSearchQueue` when offline BLE sensors time out during `TRACKING`/`PAUSED` prevents permanent queue starvation on subsequent sensors while decoupling mid-session `autoConnect` and exponential backoff (`ATT-8998`, refining `REQ-CON-020.2`/`.3`, `REQ-CON-036.1`/`.2`; `DeviceManager.java <= 1,708` LoC, `mGattLock`/`mSearchQueue` thread safety preserved).
- **Description**:
  - **REQ-CON-051.1.1** (*Unconditional Search Timeout State Reset*): When `mSearchTimeoutRunnable` expires without `!isReceivingData()` (guarded against active `CONNECTED_TO_GATT`/`CONNECTED_WITH_SERVICE`), `MyBTLEDevice` SHALL transition out of `State.SEARCHING` and invoke `notifyStopSearching(false)` regardless of `TrackingMode` or `mHasConnectedInSession`.
  - **REQ-CON-051.1.2** (*Immediate Search-Queue Advancement*): Upon receiving `SEARCHING_STOPPED_FOR_ONE_INTENT`, `DeviceManager` SHALL clear `cMyRemoteDeviceCurrentlySearchingFor` and invoke `searchForNextRemoteDevice()` so remaining sensors proceed and `isSearching()` returns `false` when drained.
  - **REQ-CON-051.2.1** (*Queue-Independent Background Reconnect*): Active-workout/mid-session BLE reconnect (`1s..16s` backoff and passive `autoConnect = true`) SHALL operate outside `DeviceManager` search-queue ownership without setting `mSearching = true` or stalling subsequent paired searches, cancelling cleanly on `shutDown()`.
  - **REQ-CON-051.2.2** (*Selective `tries <= 1` Eviction vs. Active-Session Retention*): On `!success` with `tries <= 1`, `DeviceManager` SHALL retain devices persisting active mid-session reconnect while shutting down and removing never-connected offline devices in `TrackingMode.READY`.
  - **REQ-CON-051.3** (*Passive Connect Parity*): `MyBTLEDevice` background reconnect SHALL preserve `triggerGattConnect(dev, true)` and `onScanResult()` attachment without holding `State.SEARCHING`.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `TRACKING`/`PAUSED` with `[Offline BLE Radar, Online BLE HRM]` queued vs. `READY` with an offline sensor (`tries <= 1`), *When* `mSearchTimeoutRunnable` expires, *Then* the Radar releases the search queue immediately so the HRM connects while keeping active-workout reconnects alive, whereas the `READY` offline sensor is shut down and removed.

### REQ-CON-052: Lost/MIA-Only Extended Exponential Reconnect/Re-Search Backoff & `15s..2m` Presets [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-CON-052`, `TST-CON-070`
- **System Requirement(s)**: `SYSREQ-TRK-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `MyRemoteDevice.java`, `MyANTDevice.java`, `SensorReconnectBackoffPolicy.kt`, `DeviceSearchPeriodicRetryCoordinator.kt`, `SensorSearchSettings.kt`, `MyBTLEDevice.java`, `DeviceManager.java`, `PolarOnlineStreamingBridge.kt`, `SearchSettingsDialog.kt`, `SensorSearchTuningSection.kt`, `prefs_search.xml`, `strings_devices.xml`
- **Rationale**: Restricting extended periodic re-search strictly to previously connected MIA ("Missing in Action") sensors avoids infinite search loops for powered-off spare sensors in `READY` while offering responsive `15s/30s/1m/2m` steady-state presets (`ATT-9178`, refining `REQ-CON-020.2`, `REQ-CON-036.1`, `REQ-CON-051.2`, preserving `REQ-SET-123` passive convergence; `INITIAL_RECONNECT_DELAY_MS = 1000L`, `MAX_RECONNECT_DELAY_MS = 16000L`, `DeviceManager <= 1,708`, `MyBTLEDevice <= 1,500`, `PolarOnlineStreamingBridge <= 1,500`).
- **Description**:
  - **REQ-CON-052.1** (*Extended Exponential Backoff Progression & Dynamic Clamping*): `SensorReconnectBackoffPolicy` SHALL step reconnect/re-search delays `1s -> 2s -> 4s -> 8s -> 16s -> 32s -> 64s -> 120s` up to the configured cap (`15/30/60/120 s`, default `60 s`, or `16 s` when periodic re-search is disabled), clamping live setting changes via `effectiveDelayMs()` and resetting to `1000 ms` on connection/service discovery.
  - **REQ-CON-052.2.1** (*Session-Connection Flag & MIA-Only Retry Gating*): `MyRemoteDevice` SHALL expose `hasConnectedInSession()` and `resetSessionConnectionState()` (marked `true` on authentic BLE, ANT+, or Polar SDK connection), driving `DeviceSearchPeriodicRetryCoordinator` to schedule periodic re-search strictly when `hasConnectedInSession() == true` and enabled while detaching never-connected non-keepalive devices when `tries <= 1`.
  - **REQ-CON-052.2.2** (*Polar SDK & BLE MIA Guardrails*): `PolarOnlineStreamingBridge` and `MyBTLEDevice` SHALL gate backoff reconnect and keep-alive on `hasConnectedInSession()` (preserving passive `autoConnect = true` during active workouts without scheduling active `mReconnectRunnable` for never-connected sensors).
  - **REQ-CON-052.2.3** (*Workout-End MIA Reset & Connected Preservation*): Transitioning `TRACKING`/`PAUSED -> READY`/`IDLE` in `DeviceManager` SHALL cancel pending periodic retries and reset session-connection state on disconnected devices (`!isReceivingData()`) while preserving actively connected devices (`isReceivingData() == true`).
  - **REQ-CON-052.3.1** (*Search Settings Clamping & Legacy Normalization*): `SensorSearchSettings` and `prefs_search.xml` SHALL persist the periodic re-search toggle (default `true`) and `15s/30s/1m/2m` period presets (default `60 s`), normalizing legacy `300`/`600` values to `120 s` and `< 15` to `15 s`.
  - **REQ-CON-052.3.2** (*Dual Search UI & 9-Locale Parity*): `SearchSettingsDialog` and `SensorSearchTuningSection` SHALL expose consistent toggle and segmented period controls across all 9 locales.

**Acceptance Criteria (Given-When-Then)**:
• *Given* never-connected sensor A (`tries <= 1`) vs. MIA sensor B vs. still-connected sensor C, *When* searches exhaust and later tracking returns to `READY`, *Then* A detaches with `0` periodic timers, B backs off up to `15s..2m` during workout and resets on `READY`, and C stays connected.

### REQ-CON-053: PolarOnlineStreamingBridge Atomic Stream Start Guards & PMD Recovery (`ATT-9161`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-CON-053`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PolarPmdStreamCoordinator.kt`, `PolarOnlineStreamingBridge.kt`, `PolarPmdStreamWarningEffect.kt`, `TrackingTabsScreen.kt`, `DevicesTabbedScreen.kt`, `strings_devices.xml` (`compareAndSet`, `CoroutineStart.LAZY`, `StateFlow`, `PolarOnlineStreamingBridge.kt <= 1,306/1,500`, `TrackingTabsScreen.kt <= 1,450/1,500`)
- **Rationale**: Overlapping Polar SDK handshake callbacks re-entrantly cancelled active PMD streams and left `ERROR_ALREADY_IN_STATE` fatal without recovery; atomic slot guards, lazy job publication, bounded backoff recovery, and deduplicated user warnings eliminate dropped `HR`/`ACC`/`GYRO`/`PPI` streams (`ATT-9161`, refining `REQ-SET-112.2/.3`, `REQ-CON-045.4`, `REQ-CON-050.2/.3`, `REQ-HRV-051.2`).
- **Description**:
  - **REQ-CON-053.1** (*Unified 4-Stream Re-Entrancy Guard & Slot Cleanup*): `PolarPmdStreamCoordinator` SHALL guard `HR`, `ACC`, `GYRO`, and `PPI` subscription slots atomically (claiming `ACC` slot before acquiring the shared online ACC channel and rolling back on offline lock) so duplicate overlapping triggers are no-ops and cancelled jobs never overwrite newer stream slots or ownership.
  - **REQ-CON-053.2** (*Bounded PMD `ERROR_ALREADY_IN_STATE` Recovery*): On `ERROR_ALREADY_IN_STATE` across `ACC`, `GYRO`, or `PPI`, `PolarOnlineStreamingBridge` SHALL execute up to `3` bounded stop-and-restart recovery attempts (`500 ms -> 1000 ms -> 2000 ms`), resetting the retry counter on first received frame and propagating cancellation immediately.
  - **REQ-CON-053.3** (*Session-Deduplicated Warning & 9-Locale Snackbar*): Upon exhausting recovery retries while connected, `PolarPmdStreamCoordinator` SHALL emit one session-deduplicated `PolarPmdStreamWarning` (reset on connect/disconnect/power-off/shutdown) rendered as a 9-locale Snackbar in `TrackingTabsScreen` and `DevicesTabbedScreen`.
  - **REQ-CON-053.4** (*Downstream Stream & Dynamic Sensor Preservation*): Stream coordination SHALL preserve `ACC` offline mutual exclusion, `BSportType.RUN` PPI gating, `activeSdkStreamId` pinning, and dynamic IMU sensor deactivation (`REQ-FIL-038.2`).

**Acceptance Criteria (Given-When-Then)**:
• *Given* overlapping SDK feature/DIS/session-sync callbacks or PMD `ERROR_ALREADY_IN_STATE` on `ACC`/`GYRO`/`PPI`, *When* streams start or recover, *Then* at most one stream runs per channel, bounded `500/1000/2000 ms` retries recover flow or emit one 9-locale Snackbar warning on exhaustion.

### REQ-CON-054: BLE HRM Silent-Connection Watchdog, Unpair Teardown & GATT Rediscovery (`ATT-9155`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-CON-054`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `BleHrmSilentConnectionWatchdog.kt`, `PolarOfflineGattCoordinator.kt`, `PolarOnlineStreamingBridge.kt`, `PolarPmdStreamCoordinator.kt`, `MyBTLEDevice.java`, `BTLEHeartRateDevice.java`, `BTSearchForNewDevicesEngine.java`, `DeviceDataRepository.kt`, `DeviceManager.java` (`DeviceManager.java <= 1,708` LoC, `0` UI string edits)
- **Rationale**: Unpaired peripherals left connected via raw GATT or Polar SDK aliases vanish from BLE scans, while stalled `0x2A37`/HR streams leave cockpit tiles frozen at `"--"`; alias-complete unpair teardown, `BluetoothProfile.GATT` probes, and a generation-guarded `12 s` silent-HR watchdog resolve both (`ATT-9155`, refining `REQ-CON-012`, `REQ-CON-018`, `REQ-CON-050`, `REQ-CON-053`, `REQ-SET-118.3`).
- **Description**:
  - **REQ-CON-054.1** (*Alias-Complete Unpair/Delete Teardown*): Unpairing or deleting a Polar/BLE HRM across `DeviceDataRepository`, `DeviceManager`, `BTLEHeartRateDevice`, and `PolarOnlineStreamingBridge` SHALL disconnect and close raw GATT handles and all MAC/8-hex Polar SDK aliases without disrupting sibling paired Polar sensors.
  - **REQ-CON-054.2** (*Connected-GATT Discovery Probe*): `BTSearchForNewDevicesEngine.startAsyncSearch()` SHALL release unpaired Polar SDK sessions for `HRM`, probe already-connected `BluetoothProfile.GATT` devices (skipping paired DB entries), verify target GATT services, and immediately close non-matching probes.
  - **REQ-CON-054.3** (*Generation-Guarded `12 s` Silent-HR Watchdog*): `BleHrmSilentConnectionWatchdog` SHALL monitor `BTLEHeartRateDevice` and `PolarOnlineStreamingBridge`, re-enabling `0x2A37`/HR streaming once after `12 s` of silence (deferred while GATT-paused, disarming on any packet) and disconnecting/reconnecting cleanly if silence persists.
  - **REQ-CON-054.4** (*DIS-Before-CCCD & Null-GATT Safety*): Watchdog and teardown paths SHALL preserve DIS-before-HR-CCCD ordering (`REQ-CON-049`) and safe cleanup of late `STATE_CONNECTED` callbacks during shutdown.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an unpaired/deleted Polar/BLE HRM, an already-GATT-connected unpaired HRM during scan, or a `12 s` silent connected HRM, *When* teardown, search, or watchdog triggers, *Then* all alias sessions/GATTs close without harming sibling Polar devices, connected-GATT probes surface eligible unpaired HRMs, and silent HRMs retry subscription before reconnecting.

### REQ-CON-056: Radar State-Cache Consolidation, 3-StateFlow Split & Deadlock Elimination (`ATT-8132`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-CON-056`
- **System Requirement(s)**: `SYSREQ-TRK-006`, `SYSREQ-TRK-007`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `TuningPreferencesDataStore.kt`, `SettingsDataStore.kt`, `TrainingApplication.java`, `TrackerService.java`, `RadarState.kt`, `RadarAudioSnoozeState.kt`, `RadarStateRepository.kt`, `RadarSnoozeController.kt`, `RadarLightController.kt`, `SmartBrakeLightDetector.kt`, `SmartRadarLightEngine.kt`, `RadarAlertManager.kt`, `TrackingTabsScreen.kt`, `RadarEdgeOverlay.kt` (`StateFlow`, `MutableStateFlow`, `CoroutineScope(Dispatchers.IO)`, `AtomicBoolean`, `synchronized`, `TrackerService.java <= 3,220`, `TrainingApplication.java <= 2,050`)
- **Rationale**: Consolidating 5 overlapping radar-light preference keys, removing stale intermediate caches, splitting monolithic `RadarState` into 3 orthogonal flows (removing 1-Hz snooze ticker wakeups), and enforcing disjoint lock ordering eliminates config drift, battery wakeups, and AB-BA deadlocks (`ATT-8132`, Epic `ATT-8120`).
- **Description**:
  - **REQ-CON-056.1** (*Canonical Radar-Light Preference Model & One-Time Migration*): `TuningPreferencesDataStore` SHALL store radar-light settings canonically in `KEY_RADAR_LIGHT_CONTROL_MODE` (`SMART_AUTOMATION` default) and `KEY_RADAR_LIGHT_DEFAULT_MODE` (`DAY_FLASH` default) with a one-time `DataMigration` preserving prior legacy preferences, removing legacy keys and cluster dual-writes while projecting boolean properties deterministically.
  - **REQ-CON-056.2** (*Direct Reactive Preference Reads Without Stale Caches*): `RadarLightController` and `TrackerService` SHALL remove stale cached preference fields and read live `TuningConfig`/`AutoPauseConfig` snapshots directly without `runBlocking`, persisting selections asynchronously via a single long-lived controller scope.
  - **REQ-CON-056.3** (*Three Orthogonal Radar Slices & One-Shot Snooze Expiry*): `RadarStateRepository` SHALL publish `threatState` (`BLE > ANT_PLUS`, `CONNECTED > CONNECTING`, `sourceStates <= 3`), `lightState`, and `snoozeState` (monotonic `snoozeUntilElapsedRealtimeMs`) independently, while `RadarSnoozeController` uses a one-shot expiry timer so `SmartRadarLightEngine` and `RadarAlertManager` receive `0` 1-Hz countdown wakeups.
  - **REQ-CON-056.4** (*Deadlock-Free Brake-Light & Radar Controller Concurrency*): `SmartBrakeLightDetector` state (`isEnabled`, `isAutoBypassed`) SHALL remain lock-free without either `RadarLightController` or `SmartBrakeLightDetector` invoking the other, `RadarLightDeviceClient`, `SmartRadarLightEngine`, or `RadarStateRepository` while holding its own monitor.

**Acceptance Criteria (Given-When-Then)**:
• *Given* legacy radar/map/cluster keys on upgrade, active snooze alongside 8-Hz targets, and concurrent brake-light/controller stress threads, *When* evaluated, *Then* migration runs once preserving behavior, `SmartRadarLightEngine`/`RadarAlertManager` experience `0` 1-Hz snooze wakeups, and zero deadlocks occur.

### REQ-CON-057: Capability-Gated Polar Live-IMU HRM Source Selection & Slope `BIKE_POWER` Removal (`ATT-8991`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-CON-057`
- **System Requirement(s)**: `SYSREQ-TRK-001`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `HrmSensorCapabilityHelper.kt`, `DeviceType.java`, `DevicesDatabaseManager.java`, `SensorSourceDialog.kt` (`DevicesDatabaseManager.java <= 1,671`, `0` UI string edits)
- **Rationale**: Only BLE Polar H10 (and Verity Sense/OH1 for cadence/strides) emit Live-IMU metrics, whereas listing every `HRM` or mapping `BIKE_POWER` to slope/VAM/ascent/descent exposed invalid sources in pickers (`ATT-8991`, refining `REQ-SET-112`, `REQ-SET-115`, `REQ-CON-049`, `REQ-HRV-050.1`).
- **Description**:
  - **REQ-CON-057.1** (*`DeviceType.getDeviceTypeList()` Polar HRM & Slope/VAM Cleanup*): `DeviceType.getDeviceTypeList(SensorType)` SHALL include `DeviceType.HRM` for `CADENCE` and `STRIDES`, retain `HRM` for `VERTICAL_OSCILLATION` and `GROUND_CONTACT_TIME`, and exclude `DeviceType.BIKE_POWER` from `SLOPE`, `VERTICAL_SPEED`, `ASCENT`, and `DESCENT`.
  - **REQ-CON-057.2** (*Hardware-Grounded HRM Live-IMU Capability Gate*): `HrmSensorCapabilityHelper.isSensorSupported(...)` SHALL allow `CADENCE`/`STRIDES` strictly for BLE Polar H10 or Verity Sense/OH1, allow `VERTICAL_OSCILLATION`/`GROUND_CONTACT_TIME` strictly for BLE Polar H10, reject ANT+ and non-Polar HRMs for those 4 metrics, and allow all HRMs for `HR`, `RR_INTERVAL`, and `HRV_*`.
  - **REQ-CON-057.3** (*`DevicesDatabaseManager` & `SensorSourceDialog` Filtering Parity*): `DevicesDatabaseManager.getDeviceIdAndNameLists()` and `SensorSourceDialog.sortNotConnectedDevices()` SHALL apply `HrmSensorCapabilityHelper.isSensorSupported(...)` to `DeviceType.HRM` entries while preserving `BIKE_POWER` flag filtering and HR modality sorting.
  - **REQ-CON-057.4** (*Source-Picker Priority & Fallback Preservation*): Picker filtering SHALL preserve `MySensorManager` priority tables, `BikePowerSensorsHelper`, and `"Best Sensor"` fallback behavior.

**Acceptance Criteria (Given-When-Then)**:
• *Given* BLE Polar H10, BLE Polar Verity Sense, ANT+ Polar H10, generic BLE HRM, and `BIKE_POWER`, *When* querying `DeviceType`, `DevicesDatabaseManager`, and `SensorSourceDialog`, *Then* `VO`/`GCT` include only BLE H10, `CADENCE`/`STRIDES` include only BLE H10 & Verity Sense, `SLOPE`/`VAM`/`ASCENT`/`DESCENT` exclude `BIKE_POWER`, and `HR`/`HRV_*` list all HRMs.

### REQ-CON-058: Null Guard & Standstill `null` Pace in `ANTBikeSpeedDevice` & `ANTBikeSpeedAndCadenceDevice` (`ATT-9605`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-CON-058`
- **System Requirement(s)**: `SYSREQ-TRK-001`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ANTBikeSpeedDevice.java`, `ANTBikeSpeedAndCadenceDevice.java`
- **Rationale**: Unconditionally dereferencing `calculatedSpeed` risked NPE on null ANT+ callbacks and divided `1.0 / 0.0` to `POSITIVE_INFINITY` at standstill, breaking `ThresholdSensor` 8-tick decay (`ATT-9605`, aligning with `REQ-STB-026` and `BTLEBikeDevice`).
- **Description**:
  - **REQ-CON-058.1** (*Pre-Dereference Null Speed Callback Guard*): `ANTBikeSpeedDevice.onNewCalculatedSpeed` and `ANTBikeSpeedAndCadenceDevice.onNewCalculatedSpeed` SHALL return immediately before logging or unboxing when `calculatedSpeed == null`, leaving sensor values undisturbed.
  - **REQ-CON-058.2** (*Direct `m/s` Speed & Standstill `null` Pace*): For non-null `calculatedSpeed`, both callbacks SHALL publish `speed` (`m/s`) directly to `mSpeedSensor` and `speed > 0.0 ? 1.0 / speed : null` (`s/m`) to `mPaceSensor` (never `Infinity` or negative pace), preserving 8-tick standstill decay.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `null`, `0.0 m/s`, `-1.0 m/s`, `10.0 m/s`, and 8 consecutive `0.0 m/s` callbacks, *When* processed by either ANT+ bike speed device, *Then* `null` never throws, `0.0` / `-1.0` emit `null` pace, `10.0` emits `0.1 s/m`, and 8 standstill ticks decay `mPaceSensor` to `null`.

### REQ-CON-059: Immediate & Debounce-Consistent Manual-to-Automatic Radar Light Activation (`ATT-8673`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-CON-059`
- **System Requirement(s)**: `SYSREQ-TRK-006`, `SYSREQ-TRK-007`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `RadarLightController.kt`, `SmartRadarLightEngine.kt` (`@JvmStatic`, `RadarLightController.kt <= 1,500`, `SmartRadarLightEngine.kt <= 1,500`)
- **Rationale**: Stale `lastDispatchedMode`, 1.5 s rate-limiting on manual `Automatik` re-selection, `400 ms` `OFF -> AUTO` debounce cancellation, unstarted `SmartRadarLightEngine` mid-ride, unserialized DataStore completions, and post-brake restoration could leave radar tail lights stuck on a manual mode (`ATT-8673`, refining `REQ-CON-031.3`/`.8`, `REQ-CON-034.4`/`.5`, `REQ-CON-035.3`, `REQ-CON-047.3`, `REQ-CON-056.2`/`.4`).
- **Description**:
  - **REQ-CON-059.1.1** (*Immediate `setAutoMode()` Evaluation & Mid-Ride Engine Start*): Switching to `Automatik` via `RadarLightController.setAutoMode()` SHALL cancel pending debounce, clear `isManualOverridden`, synchronize `currentThreatStage`, immediately evaluate and dispatch the StVZO-safe automatic mode bypassing the `1500 ms` rate limiter, and start `SmartRadarLightEngine` if in an active cycling session.
  - **REQ-CON-059.1.2** (*Paused-Workout Ambient Sensor Suppression*): While a workout is paused (`isWorkoutPaused == true`), switching to `Automatik` SHALL still apply baseline light mode without registering `TYPE_LIGHT`/`TYPE_PROXIMITY` sensors.
  - **REQ-CON-059.2.1** (*Deferred-Persistence Debounced `OFF -> AUTO` Step*): Stepping `OFF -> AUTO` in `cycleNextMode()` SHALL update UI preview state immediately while deferring hardware dispatch and persistence strictly to `flushDebouncedDispatch()` (`400 ms`) so rapid taps through `AUTO` emit only the final manual mode.
  - **REQ-CON-059.2.2** (*Post-Stop Non-Resuscitation & Truthful `lastDispatchedMode`*): Stopping a workout SHALL halt `SmartRadarLightEngine` without resuscitating `OFF` lights while recording only successfully committed hardware writes in `lastDispatchedMode`.
  - **REQ-CON-059.3** (*Serialized Preference Persistence & Stale-Emission Guard*): `RadarLightController` SHALL serialize preference writes in generation order and ignore stale pre-write DataStore `isAuto == false` emissions while keeping external preference updates immediate.
  - **REQ-CON-059.4** (*Brake Preemption Atomicity & Post-Brake Automatic Restoration*): Active brake illumination SHALL preempt competing light commands atomically and restore the computed automatic target mode under disjoint leaf locks once the `2.0 s` post-brake hold expires without manual override.

**Acceptance Criteria (Given-When-Then)**:
• *Given* manual `SOLID`/`DAY_FLASH` or rapid `OFF -> AUTO -> PELOTON -> SOLID` or active brake hold, *When* returning to `Automatik` via `setAutoMode()` or settled `OFF -> AUTO`, *Then* rapid tap-through emits 1 final write, settled `AUTO` dispatches the computed mode immediately, and brake release restores active automation without deadlocks.

### REQ-CON-060: BLE GATT/DIS NUL-Byte Sanitization & `Devices.db` v15 Hygiene (`ATT-8996`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-CON-060`
- **System Requirement(s)**: `SYSREQ-TRK-001`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `BleDisStringSanitizer.kt`, `BTSearchForNewDevicesEngine.java`, `BTLEHeartRateDevice.java`, `BTLERadarDevice.java`, `PolarPmdStreamCoordinator.kt`, `PolarOfflineCapabilityStore.kt`, `PolarOfflineGattCoordinator.kt`, `DevicesDatabaseManager.java`, `RawDeviceDataProvider.kt`, `DeviceDataRepository.kt`
- **Rationale**: C-string NUL bytes (`0x00`) in BLE GATT/DIS strings bypassed Kotlin whitespace trimming, corrupting `Devices.db`, 8-hex Polar serial matching, `"Sense"` model matching, and non-Polar manufacturer checks (`ATT-8996`).
- **Description**:
  - **REQ-CON-060.1** (*Shared BLE String Sanitizer Across All Read Sites*): `BleDisStringSanitizer` SHALL strip all `'\u0000'` bytes, trim surrounding whitespace, preserve UTF-8 non-ASCII characters, and return `null` when empty across every GAP name and DIS (`0x2A29`/`0x2A24`/`0x2A25`) read site in BLE discovery, HRM/Radar drivers, and Polar DIS callbacks.
  - **REQ-CON-060.2** (*NUL-Safe Polar Capability & Coordinator Self-Healing*): `PolarOfflineCapabilityStore` and `PolarOfflineGattCoordinator` SHALL sanitize all DIS/SDK/name inputs and self-heal legacy stored entries containing `'\u0000'` on read.
  - **REQ-CON-060.3** (*`Devices.db` Write/Read Sanitization & v15 Migration*): `DevicesDatabaseManager`, `RawDeviceDataProvider`, and `DeviceDataRepository` SHALL sanitize persisted `manufacturerName` and `name`, with `DevicesDbHelper` (`DB_VERSION = 15`) idempotently stripping `'\u0000'` bytes on upgrade (`NULL` for NUL-only values).

**Acceptance Criteria (Given-When-Then)**:
• *Given* DIS payloads `"Polar Electro Oy\u0000"`, `"Sense\u0000"`, `"\u0000\u0000"`, or dirty v14 DB rows, *When* decoded or upgraded to v15, *Then* zero `'\u0000'` bytes persist, `"Sense"` classifies as `VERITY_SENSE`, and NUL-only values normalize to `null`/`NULL`.

### REQ-CON-061: User-Facing Bluetooth Bonding Hint & Pair Action on V2-Capable Radar V1 Fallback [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-CON-061`
- **System Requirement(s)**: `SYSREQ-TRK-002`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `RadarState.kt`, `RadarStateRepository.kt`, `RadarLightController.kt`, `BTLERadarDevice.java`, `RadarBluetoothBondingHelper.kt`, `RadarV2BondingHintCard.kt`, `RadarV2BondingPromptOverlay.kt`, `EditDeviceDialog.kt`, `DevicesTabbedScreen.kt`, `TrackingTabsScreen.kt`, `strings_radar.xml` (`@JvmOverloads`, `BTLERadarDevice <= 1,500`, `EditDeviceDialog <= 2,004`, `TrackingTabsScreen <= 1,500`, `DevicesTabbedScreen <= 1,500`)
- **Rationale**: Unbonded V2-capable radars (e.g., Varia RearVue 820) silently fall back to V1 `6a4e3203` for safety, leaving cyclists unaware why 2D lateral data is missing or how to bond (`ATT-8731`, hardened in `ATT-9813`, refining `REQ-CON-030.2`/`.8`).
- **Description**:
  - **REQ-CON-061.1.1** (*Address-Scoped V2 Bonding State & Multi-Radar Isolation*): `RadarStateRepository` SHALL serve as single source of truth for `(isV2BondingRequired, v2BondingDeviceAddress)` scoped by active BLE owner MAC so non-owner offline radars never clear active bonding hints, brake detectors, or light state (`!wasActive` guard).
  - **REQ-CON-061.1.2** (*Watchdog Recovery Re-Check & Bond State Unregistration*): `BTLERadarDevice` SHALL raise `isV2BondingRequired` strictly when `v2Char != null && !isBonded && !isV1Override` (re-checking bond state upon V1 watchdog recovery without resurrecting already-cleared flags) and unregister bond receivers on V2 receipt, `BOND_BONDED`, disconnect, or `shutDown()`.
  - **REQ-CON-061.2** (*Permission-Safe Bond Initiation & Settings Fallback*): `RadarBluetoothBondingHelper.requestBondOrOpenSettings()` SHALL invoke `createBond()` when `BLUETOOTH_CONNECT` is granted (clearing bonding-required if already `BOND_BONDED`) and fall back safely to Android Bluetooth Settings when permission, adapter state, or bonding initiation fails.
  - **REQ-CON-061.3.1** (*`EditDeviceDialog` Inline Guidance Card*): `EditDeviceDialog` SHALL show WCAG-compliant `RadarV2BondingHintCard` with a single-line Pair action strictly for matching-MAC `BIKE_RADAR` (`BLUETOOTH_LE`) devices when `isV2BondingRequired == true`.
  - **REQ-CON-061.3.2** (*Persistent Dismissible `READY`/`IDLE`-Only Prompt*): `RadarV2BondingPromptOverlay` SHALL display independently of `SnackbarHostState` on `DevicesTabbedScreen` and strictly in `READY`/`IDLE` on `TrackingTabsScreen` (never interrupting `TRACKING`/`PAUSED` or burning the prompt latch) until dismissed, paired, bonded, or disconnected.
  - **REQ-CON-061.4** (*9-Locale Parity*): All 6 `radar_v2_bonding_*` keys SHALL maintain 100% 9-locale parity with zero emojis.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an unbonded V2-capable BLE radar in `READY` vs. `TRACKING` alongside an offline secondary radar, *When* connected in V1 fallback, *Then* offline radar actions never clear the hint, `READY` and matching `EditDeviceDialog` show the Pair prompt, `TRACKING` suppresses modal distraction, and `BOND_BONDED` clears the state.

### REQ-CON-062: Universal `MyBTLEDevice` DIS (`0x2A29`/`0x2A24`/`0x2A25`) Reconnect Backfill (`ATT-8723`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-CON-062`
- **System Requirement(s)**: `SYSREQ-TRK-001`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `BleDisReconnectBackfillHelper.kt`, `MyBTLEDevice.java` (`mHandler`, `mGattQueue`, `<= 1,500`), `BTLEHeartRateDevice.java`, `DevicesDatabaseManager.java` (`<= 1,671`)
- **Rationale**: Backfilling missing/NUL-dirty `0x2A29` Manufacturer Name across all `MyBTLEDevice` subclasses while skipping redundant Polar `0x2A24`/`0x2A25` reads once `PolarOfflineCapabilityStore` is populated eliminates stale device metadata without GATT queue stalls (`ATT-8723`).
- **Description**:
  - **REQ-CON-062.1** (*Universal Post-`configureServices` `0x2A29` Backfill Enqueue*): On reconnect after `configureServices(gatt)`, `BleDisReconnectBackfillHelper` SHALL enqueue one `0x2A29` read strictly when `manufacturerName` is missing/blank/NUL-dirty, `0x180A`/`0x2A29` exists, and no `0x2A29` read is already queued, skipping cleanly when already populated.
  - **REQ-CON-062.2** (*Non-Blocking Sanitized `0x2A29` Persistence*): Upon `GATT_SUCCESS` `0x2A29` read, `BleDisReconnectBackfillHelper` SHALL sanitize via `BleDisStringSanitizer`, advance the GATT queue immediately without blocking Binder on SQLite, and persist `setManufacturerName()` off-callback strictly if still attached to the active non-paused GATT handle (ignoring failed/NUL-only/stale reads).
  - **REQ-CON-062.3** (*Deduplicated Polar `0x2A24`/`0x2A25` Reads & Alias Hydration*): `BTLEHeartRateDevice` SHALL enqueue `0x2A24`/`0x2A25` strictly for unpopulated `PolarOfflineCapabilityStore` fields before HR CCCD, hydrating `PolarOfflineGattCoordinator` aliases whenever `polarDeviceId` is already cached without extra GATT reads and without altering non-Polar HRMs or Radar `0x2A24` checks.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `MyBTLEDevice` with missing/dirty `manufacturerName` vs. populated `manufacturerName`, or Polar HRM with cached vs. empty `0x2A24`/`0x2A25`, *When* reconnecting, *Then* only missing/dirty metadata triggers serialized DIS reads and populated sensors enqueue zero redundant DIS reads.

### REQ-CON-063: FIT SDK-Backed `Manufacturer` Lookup with Sparse Overrides (`ATT-8722`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-CON-063`
- **System Requirement(s)**: `SYSREQ-TRK-001`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `Manufacturer.java` (`ADR-001` Keep)
- **Rationale**: Replacing the index-shifted 347-element `manufacturerString[]` array with a sparse override map plus `com.garmin.fit.Manufacturer` lookup fixes `337..350` ID skew while retaining curated brand punctuation and pure-Java compatibility (`ATT-8722`, refining `REQ-CON-001`).
- **Description**:
  - **REQ-CON-063.1** (*Sparse Override Map & FIT SDK Lookup*): `Manufacturer.getName(int manID)` SHALL check an unmodifiable sparse `MANUFACTURER_OVERRIDES` map (preserving curated names and missing ANT+ IDs `151..153`, `330..350`, `5759`) before delegating to `com.garmin.fit.Manufacturer.getStringFromValue(manID)`.
  - **REQ-CON-063.2** (*Title-Case Formatter & Unknown-ID `null` Return*): `Manufacturer.formatFitToken` SHALL strip leading underscores and convert `SCREAMING_SNAKE_CASE` FIT tokens to `Locale.ROOT` Title Case, returning `null` for `manID <= 0`, gap IDs, `INVALID` (`65535`), or blank SDK responses.
  - **REQ-CON-063.3** (*Pure-Java Signature & API Parity*): `Manufacturer` SHALL retain its public `getName(int)` contract and pure-Java static execution without Android platform dependencies.

**Acceptance Criteria (Given-When-Then)**:
• *Given* sparse IDs (`337 -> "Runna"`, `350 -> "Cadence App"`, `5759 -> "ActiGraph"`), curated IDs (`1`, `32`, `320`), and unknown/gap IDs (`0`, `336`, `65535`), *When* `Manufacturer.getName(manID)` executes, *Then* mapped IDs resolve accurately with zero index shift and invalid/gap IDs return `null`.

### REQ-CON-064: Polar Live-IMU Opt-In & Android 13+ Gating for Source Pickers (`ATT-8446`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-CON-064`
- **System Requirement(s)**: `SYSREQ-TRK-001`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `HrmSensorCapabilityHelper.kt`, `SensorSourceDialog.kt`, `DevicesDatabaseManager.java` (`@JvmOverloads`, `DevicesDatabaseManager <= 1,671`, `SensorSourceDialog <= 1,500`, `EditDeviceDialog` untouched)
- **Rationale**: Exposing non-opted-in, unpaired, or `< API 33` Polar HRMs in `CADENCE`/`STRIDES`/`VO`/`GCT` source pickers misled users into selecting sensors that cannot stream Live IMU (`ATT-8446`, refining `REQ-CON-057`, `REQ-SET-112`, `REQ-CON-049`, `REQ-FIL-029`, `REQ-HRV-050.1`).
- **Description**:
  - **REQ-CON-064.1** (*Opt-In & Android 13+ Live-IMU Capability Gate*): `HrmSensorCapabilityHelper.isSensorSupported` SHALL require `Protocol.BLUETOOTH_LE`, `polarLiveImuEnabled == true`, and Android 13+ (`sdkInt == 0 || sdkInt >= 33`) for Live-IMU metrics (`CADENCE`, `STRIDES`, `VERTICAL_OSCILLATION`, `GROUND_CONTACT_TIME`) while leaving `HR`, `RR_INTERVAL`, and `HRV_*` unconditionally supported.
  - **REQ-CON-064.2** (*`SensorSourceDialog` Paired + Opt-In Source Filtering*): `SensorSourceDialog.sortNotConnectedDevices()` SHALL require `isPaired == true` and Live-IMU support when picking a Live-IMU metric, keeping `MySensorManager` priority order intact.
  - **REQ-CON-064.3** (*`DevicesDatabaseManager` Column-Safe Opt-In Parity*): `DevicesDatabaseManager.getDeviceIdAndNameLists(SensorType)` SHALL read `POLAR_LIVE_IMU_ENABLED` column safely (`false` if missing/null) and apply the identical Live-IMU eligibility filter.

**Acceptance Criteria (Given-When-Then)**:
• *Given* paired vs. unpaired, opted-in vs. opted-out Polar H10/Verity Sense on API `34` vs. `31`, *When* listing `CADENCE`/`STRIDES`/`VO`/`GCT` vs. `HR`/`HRV_*`, *Then* only paired opted-in API 33+ BLE Polar sensors appear for Live IMU while all HRMs appear for HR/HRV.

### REQ-CON-066: Polar Shared-Session Battery Cache Hydration & Alias Replay (`ATT-10014`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-CON-066`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-002`, `SYSREQ-DEX-007`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `PolarSessionBatteryCache.kt`, `PolarOfflineGattCoordinator.kt`, `PolarOnlineStreamingBridge.kt` (`ConcurrentHashMap`, `AtomicLong`, `PolarSessionBatteryCache <= 75`, `PolarOfflineGattCoordinator <= 1,499`, `PolarOnlineStreamingBridge <= 1,499`)
- **Rationale**: Polar SDK emits `batteryLevelReceived` once at session open; caching validated levels across alias closures and replaying on shared-session attachment or late alias registration prevents `-1` / stale DB battery percentages (`ATT-10014`, refining `REQ-CON-050.2`, `REQ-SET-118.2`).
- **Description**:
  - **REQ-CON-066.1** (*Alias-Closure Battery Cache & Targeted Disconnect Eviction*): `PolarOfflineGattCoordinator` SHALL store validated `0..100` battery levels keyed across MAC/8-hex alias closures with monotonic ordering, clearing strictly the disconnected sensor's closure on disconnect/unpair (and globally on BT off or final API release) without affecting sibling Polar devices.
  - **REQ-CON-066.2** (*Shared-Session `FEATURE_BATTERY_INFO` Hydration*): On shared `SESSION_OPEN` sync or `FEATURE_BATTERY_INFO` readiness, `PolarOnlineStreamingBridge` SHALL check the session battery cache first and fall back to `api.getBatteryLevel(id)` (`0..100`) only when feature readiness permits and cache is empty.
  - **REQ-CON-066.3** (*Unified Alias Filtering & Late Alias Replay*): `PolarOnlineStreamingBridge` SHALL filter `batteryLevelReceived` via `matchesBridgeIdentifier` and replay cached coordinator levels without API calls upon `deviceConnected`, `bleSdkFeatureReady`, or DIS `0x2A25` alias registration.
  - **REQ-CON-066.4** (*Lock-Free & Sibling-Isolation Invariant*): Session battery caching and hydration SHALL execute without adding new lock edges to `gattActionLock` or cross-contaminating sibling Polar battery levels.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `batteryLevelReceived("24825632", 23)` before bridge attach or custom-name alias registration alongside sibling `90%` sensor, *When* attaching or disconnecting `24825632`, *Then* bridge battery updates immediately to `23%` and disconnect clears `24825632` while leaving sibling `90%` intact.

### REQ-CON-067: Polar Live-IMU Periodic 5-Minute GATT `0x2A19` Battery Polling (`ATT-10015`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-CON-067`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-002`, `SYSREQ-DEX-007`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `PolarBatteryRefreshHelper.kt` (`<= 165`), `PolarOnlineStreamingBridge.kt` (`<= 1,496`), `PolarOfflineGattCoordinator.kt` (`1,497` untouched), `app/proguard-rules.pro`
- **Rationale**: `BDBleApiImpl.getBatteryLevel()` only returns a cached value; periodic 5-minute GATT `0x2A19` reads give parity with `MyBTLEDevice` on long workouts while suspending cleanly during offline PFTP yields (`ATT-10015`, extending `REQ-CON-066`).
- **Description**:
  - **REQ-CON-067.1** (*Safe Single-Device Active GATT `0x2A19` Trigger*): `PolarBatteryRefreshHelper` SHALL safely trigger `0x180F`/`0x2A19` GATT reads strictly on the matching `SESSION_OPEN` Polar session when service discovery and transport connection are active, guarding against missing characteristics or security exceptions without touching sibling sessions.
  - **REQ-CON-067.2** (*5-Minute Periodic Loop & Unsolicited Notification Reset*): `PolarBatteryRefreshHelper` SHALL schedule a single-flight `300_000 ms` refresh loop while connected and not yielded for offline sync, re-arming after transient failures and resetting the countdown whenever `batteryLevelReceived` arrives.
  - **REQ-CON-067.3** (*Linearizable Offline-Yield & Teardown Cancellation*): `PolarOnlineStreamingBridge` SHALL start periodic battery polling on connect and post-offline-sync resume while cancelling immediately before `pauseForOfflineSync()` quiescence, disconnect, BT off, and `shutDown()`.
  - **REQ-CON-067.4** (*Consolidated Hydration & Lock-DAG Parity*): Periodic battery refresh SHALL preserve `REQ-CON-066` hydration semantics and the acyclic `gattActionLock -> OneShotTimer.lock -> offlineYieldLock` ordering.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an active connected `PolarOnlineStreamingBridge` session vs. PFTP yield/disconnect/BT-off, *When* `5 min` elapse without unsolicited notifications or offline sync starts, *Then* `0x2A19` refresh executes after `5 min` and cancels immediately prior to PFTP yield or teardown.

### REQ-CON-068: Per-Device Discovery GATT Release & Resilient Auto-Pair Handoff (`ATT-9928`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-CON-068`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `BTSearchForNewDevicesEngine.java` (`<= 840`), `DeviceManager.java` (`<= 1,665`), `BANALService.java` (`<= 1,194`), `MyBTLEDevice.java` (`1,498` untouched)
- **Rationale**: Holding discovery GATTs open until scan end collided with immediate auto-pair reconnects, and 1-try pairing caused premature eviction; releasing discovery GATTs before handoff and preserving post-discovery retry recovery fixes immediate first-pair streaming (`ATT-9928`, extending `REQ-CON-018`, `REQ-CON-019`, `REQ-CON-054.2`, `REQ-SEN-020`).
- **Description**:
  - **REQ-CON-068.1** (*Per-Device Discovery GATT Release Before Handoff*): `BTSearchForNewDevicesEngine` SHALL defer CSC/Power match emission until queue drain, disconnect and close the discovery GATT handle strictly before invoking `onNewDeviceFound(...)` (closing non-matching probes cleanly without notifying), and guard shared metadata maps safely.
  - **REQ-CON-068.2** (*Continuous Multi-Sensor Scan & Monotonic Session Guard*): Per-device GATT teardown SHALL keep active scanning running for additional peripherals, ignore stale callbacks from prior scan generations (`mSessionGeneration` / handle identity), and allow retries for failed un-notified probes.
  - **REQ-CON-068.3.1** (*Resilient Auto-Pair Retry Budget*): Newly auto-paired remote devices in `DeviceManager.pairingChanged(deviceId, true)` SHALL receive `max(1, getNumberOfSearchTries())` retries before entering the paired search queue.
  - **REQ-CON-068.3.2** (*Post-Discovery Stranded-Device Recovery*): When stopping new-device search while idle/ready (`!mIsShutDown && TrackingMode != TRACKING`), `DeviceManager` SHALL re-enqueue any stranded newly paired disconnected devices outside queue locks while honoring Free-tier device quotas.
  - **REQ-CON-068.4** (*Workout Isolation & Clean Shutdown Teardown*): Active tracking (`TrackingMode.TRACKING`) SHALL continue suppressing auto-pair search interruption, keeping `BANALService.onDestroy()` reliant solely on `deviceManager.shutDown()` without triggering new paired searches during teardown.

**Acceptance Criteria (Given-When-Then)**:
• *Given* BLE discovery across `2+` sensors and immediate auto-pair stop, *When* a sensor probe finishes vs. `TRACKING` or `shutDown()`, *Then* discovery GATT disconnects/closes before `onNewDeviceFound`, stranded sensors recover with full search-try budget when not tracking, and `TRACKING`/`shutDown()` never disrupt telemetry or start searches.

### REQ-CON-069: Polar BLE Advertisement Pre-Scan & Search Timeout Fidelity (`ATT-10056`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-CON-069`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-002`, `SYSREQ-DEX-007`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PolarSearchPreScanCoordinator.kt` (`<= 320`), `PolarOnlineStreamingBridge.kt` (`<= 1,475`), `PolarOfflineGattCoordinator.kt` (`1,497` untouched)
- **Rationale**: Calling `PolarBleApi.connectToDevice()` directly on powered-off Polar sensors triggers immediate `deviceConnecting()` callbacks and stalls `DeviceManager.mSearchQueue` for `15 s`; bounded BLE advertisement pre-scan prevents queue stalls (`ATT-10056`, refining `REQ-CON-045`, `REQ-SET-120.3`).
- **Description**:
  - **REQ-CON-069.1** (*Bounded Target-Matched BLE Pre-Scan & Safety Guards*): `PolarSearchPreScanCoordinator` SHALL execute low-latency filtered BLE pre-scans matching strictly target MAC or Polar local name containing canonical 8-hex ID, guarded by required permissions, enabled scanner, and shared 30-second sliding quota with clean rollback on failure.
  - **REQ-CON-069.2.1** (*Configured Timeout Fidelity & Queue-Stall Elimination*): When unconnected Polar sensors emit no matching advertisement within `getBtleSearchPeriodMs()`, `PolarOnlineStreamingBridge` SHALL stop pre-scan, skip `connectToDevice()`, ignore stray `deviceConnecting()`, and signal `notifyStopSearching(false)` promptly.
  - **REQ-CON-069.2.2** (*Stop-Before-Connect & Generation-Guarded Handshake Grace*): Upon advertisement detection, `PolarSearchPreScanCoordinator` SHALL stop scanning strictly before invoking `onTargetDetected`, advancing watchdog generation when arming single-shot `15 s` handshake grace (falling back immediately on scan unavailability).
  - **REQ-CON-069.3** (*Shared-Session Fast-Path & Offline-Yield Pre-Scan Cancellation*): Already-connected shared `PolarBleApi` sessions SHALL sync immediately with zero pre-scan, while offline yield, BT off, session reset, and `shutDown()` cancel active pre-scans outside locks (keeping MIA backoff reconnects pre-scan-free).
  - **REQ-CON-069.4** (*Acyclic Pre-Scan & Offline-Yield Lock Parity*): Pre-scan start, timeout, and teardown SHALL uphold acyclic lock ordering (`gattActionLock -> OneShotTimer.lock / scanLock / quotaLock`) with zero Binder IPC under locks.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an offline Polar sensor ahead of a reachable BLE sensor vs. an advertising Polar sensor vs. an already-open shared session, *When* `startSearching()` runs, *Then* offline sensors release at exact `getBtleSearchPeriodMs()` without `15 s` stall, advertising sensors stop scanning before `connectToDevice()` with `15 s` grace, and shared sessions sync immediately.

### REQ-CON-070: Unified BLE Scan Coordinator, 30s Quota, Learned Address Type & BT Recovery (`ATT-10433`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-CON-071`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-002`, `SYSREQ-DEX-007`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `BleScanCoordinator.kt`, `BleAddressTypeStore.kt`, `BluetoothAdapterStateMonitor.kt`, `MyBTLEDevice.java`, `PolarSearchPreScanCoordinator.kt`, `PolarOnlineStreamingBridge.kt`, `BTSearchForNewDevicesEngine.java`, `DeviceManager.java`, `DeviceSearchPeriodicRetryCoordinator.kt`, `RadarBluetoothBondingHelper.kt`
- **Rationale**: Consolidating fragmented BLE scan trackers into one shared session/quota (`<= 4 / 30 s`), learning/alternating `PUBLIC`/`RANDOM` MAC types in `0xC0..0xFF`, and reacting to `ACTION_STATE_CHANGED` eliminates scan-frequency throttling, API 33+ public-MAC deadlocks, and `> 80 s` post-toggle blackouts (`ATT-10433`, refining `REQ-CON-023`, `REQ-CON-068`, `REQ-CON-069`).
- **Description**:
  - **REQ-CON-070.1** (*Shared Paired-Sensor Discovery & Cross-Stack 30s Scan Quota*): All paired-sensor BLE pre-scans and new-device scans SHALL share one process-wide `<= 4` starts per `30_000 ms` rate limiter (rolling back failed starts), executing at most one shared filtered paired-scan session with a `20_000 ms` advertisement cache while suspending paired scanning during new-device discovery.
  - **REQ-CON-070.2** (*Learned Address-Type Persistence & Public/Random Alternation*): On API 33+, BLE address resolution SHALL start unconfirmed `0xC0..0xFF` MACs as Random Static, alternate between `RANDOM` and `PUBLIC` after failed direct connects, and persist confirmed `ADDRESS_TYPE_PUBLIC`/`RANDOM` solely upon verified platform reporting or successful GATT connection.
  - **REQ-CON-070.3** (*Bluetooth Power-Cycle Recovery & ANT+ Isolation*): On Bluetooth `STATE_OFF` and `STATE_ON` transitions, the sensor manager SHALL halt BLE scans and clear cached advertisements/handles without interrupting ANT+ searches while resetting BLE reconnect backoffs and starting paired search within `< 1 s`.
  - **REQ-CON-070.4** (*Preserved Offline Timeout & Passive Reconnect Invariants*): Unified BLE scan coordination SHALL preserve exact Polar offline timeouts (`REQ-CON-069.2`), passive workout convergence (`REQ-SET-123`), MIA-only backoff (`REQ-CON-052`), and discovery GATT release (`REQ-CON-068`).

**Acceptance Criteria (Given-When-Then)**:
• *Given* `4–7` paired BLE sensors across retries, a public-MAC peripheral in `0xC0..0xFF`, and a Bluetooth `STATE_OFF -> STATE_ON` toggle, *When* searching or toggling Bluetooth, *Then* paired search shares `<= 1` OS scan within `<= 4/30s`, alternating address resolution learns and persists `ADDRESS_TYPE_PUBLIC`, and BT `STATE_ON` restarts paired search within `< 1 s` without disturbing ANT+.

### REQ-CON-071: Per-GATT BLE Service Configuration, Idempotent Reconnect & BT-Toggle Teardown (`ATT-10425`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-CON-072`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `MyBTLEDevice.java`, `BTLERadarDevice.java`, `DeviceManager.java`
- **Rationale**: Gating `configureServices(gatt)` and `lastActive` updates on `!sensorsRegistered()` skipped telemetry/light subscriptions whenever a replacement `BluetoothGatt` connected across Bluetooth toggles or scan-assist replacement (`ATT-10425`, refining `REQ-CON-012`, `REQ-CON-070.3`, `REQ-TRK-093.4`).
- **Description**:
  - **REQ-CON-071.1** (*Per-Connection Service Configuration & Reconnect Idempotency*): Upon service discovery completion on a new or replacement GATT session, `MyBTLEDevice` SHALL enter `CONNECTED_WITH_SERVICE`, refresh `lastActive`, register only unregistered sensors, and run `configureServices(gatt)` + DIS backfill once per active GATT handle while ignoring duplicate callbacks on that same configured handle.
  - **REQ-CON-071.2** (*Clean GATT, Queue & Sensor Teardown on Replacement*): Before replacing an active or stale connected GATT handle via scan-assist or paired re-search, `MyBTLEDevice` SHALL drain queues, clear cached battery characteristic references, unregister sensors, and close the superseded GATT handle.
  - **REQ-CON-071.3** (*Bluetooth Adapter Power-Cycle Peripheral Teardown*): On Bluetooth `STATE_OFF` (and stale pre-toggle cleanup on `STATE_ON`), `DeviceManager` and `MyBTLEDevice` SHALL close dead BLE GATTs, clear queues, unregister active BLE sensors, and reset radar connection/light state without disturbing ANT+ searches or idle devices.
  - **REQ-CON-071.4** (*Radar & Subclass Re-Subscription Parity*): Replacement-GATT configuration SHALL clear stale radar track history, cancel stale V2 silence timers, reset CSC revolution trackers, and preserve pause/resume and passive workout reconnect behavior across all BLE profiles.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `MyBTLEDevice` with `sensorsRegistered() == true` receiving replacement `gatt2` or undergoing BT `STATE_OFF -> STATE_ON` without `STATE_DISCONNECTED`, *When* teardown and reconnect execute, *Then* `configureServices(gatt2)` and `lastActive` execute once per GATT without duplicating sensor registrations or stalling ANT+.

### REQ-CON-072: BLE GATT Teardown Drain, Callback/HR Hardening & Lifecycle Synchronization (`ATT-10112`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-CON-073`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-002`, `SYSREQ-TRK-007`
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `BleGattTeardownCoordinator.kt`, `MyBTLEDevice.java`, `BTLEHeartRateDevice.java`, `BTSearchForNewDevicesEngine.java`, `MyANTDevice.java`, `MyRemoteDevice.java`, `PolarOnlineStreamingBridge.kt`, `DeviceManager.java`, `BANALService.java`, `DeviceSearchPeriodicRetryCoordinator.kt`, `RadarLightController.kt`
- **Rationale**: Comprehensive Dual-Vendor Code Review hardening (`ATT-10112`, refines `REQ-STB-051.3`, complements `REQ-CON-020.4`, `REQ-CON-050.1`, `REQ-CON-061.1`, `REQ-CON-068`, `REQ-CON-070`) eliminates native GATT leaks on revoked permissions, stale-GATT queue advancement, duplicate `DEAD` search broadcasts, post-shutdown `DeviceManager` races, and swallowed coroutine cancellation.
- **Description**:
  - **REQ-CON-072.1** (*BLE GATT Shutdown Drain & Permission-Safe Close*): On shutdown or GATT teardown, `MyBTLEDevice` and `BleGattTeardownCoordinator` SHALL close every active and deferred superseded GATT handle (guarding `disconnect()` on permissions while always invoking exception-safe `close()` in finalization) before invoking all registered teardown callbacks.
  - **REQ-CON-072.2** (*Stale Callback Isolation, Multi-Stage HR Recovery & Discovery Clones*): BLE drivers SHALL close mismatched late `STATE_CONNECTED` handles, drop stale GATT callbacks without advancing queues, reschedule multi-stage HR staleness recovery, always clear discovery scan/probe state on stop, clone read payloads synchronously, and apply symmetric Garmin Member radar filtering.
  - **REQ-CON-072.3** (*ANT+ Single-Broadcast `DEAD` & Race-Free PCC Shutdown*): `MyANTDevice` SHALL emit `SEARCHING_STOPPED_FOR_ONE_INTENT` at most once per search cycle (including `DeviceState.DEAD`) and release late post-shutdown PCC handles immediately without subscribing.
  - **REQ-CON-072.4** (*`DeviceManager` Shutdown Gate & Instance-Isolated Queues*): `DeviceManager` SHALL reject device creation/search once shutdown starts, serialize location teardown with shutdown, compose queues/retries atomically without duplicates while running `startSearching()`/`shutDown()` outside locks, and isolate active-searching references per instance.
  - **REQ-CON-072.5** (*Radar Active-Owner Isolation & Cancellation Propagation*): `RadarLightController` SHALL ignore unregistration from non-active radars (`REQ-CON-061.1`) and propagate cancellation during async preference hydration instead of swallowing it.

**Acceptance Criteria (Given-When-Then)**:
• *Given* superseded GATT close tasks, concurrent `shutDown(cb)`, revoked `BLUETOOTH_CONNECT`, stale GATT callbacks, `DeviceState.DEAD`, post-shutdown callbacks, or cancelled preference hydration, *When* executed, *Then* zero GATT handles leak, callbacks run post-drain, `DEAD` broadcasts once, post-shutdown spawns `0` devices, and cancellation propagates cleanly.

### REQ-CON-073: UID-Wide BLE Scan Priority, Interactive Fence & Connect-Scan Accounting (`ATT-10423`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-CON-074`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-002`, `SYSREQ-DEX-007`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `BleScanCoordinator.kt`, `PolarSearchPreScanCoordinator.kt`, `PolarOnlineStreamingBridge.kt`, `PolarOfflineGattCoordinator.kt`, `BTSearchForNewDevicesEngine.java`
- **Rationale**: Reserving interactive discovery slot `#4` below Android's `5/30 s` ceiling, fencing background scans during user discovery, accounting Polar SDK internal `connectToDevice()` scans, and applying exponential cooldown on platform scan rejections prevent UID scan starvation (`ATT-10423`, refining `REQ-CON-070.1`, `REQ-CON-069.1`/`.2`, `REQ-CON-054.2`).
- **Description**:
  - **REQ-CON-073.1** (*Two-Tier UID Budget, Interactive Fence & Deferred Auto-Start*): `BleScanCoordinator` SHALL cap background scans at `<= 3 / 30_000 ms`, reserve slot `4` strictly for user-initiated discovery, fence background scans via owner-scoped tokens while interactive discovery is active (resuming waiters on release), and auto-schedule a cancellable deferred interactive scan on slot expiry when saturated without interrupting connected-GATT probes.
  - **REQ-CON-073.2** (*Polar SDK Connect-Scan Accounting & Non-Amplifying Throttle*): Polar connection attempts on unconnected devices SHALL charge the shared background scan budget (rolling back on abort/failure) and suppress immediate `connectToDevice()` fallback when pre-scan is throttled by quota, active fence, or platform-rejection backoff.
  - **REQ-CON-073.3** (*Coordinator Routing, Session Coalescing & Platform-Rejection Backoff*): Background BLE and Polar pre-scans SHALL route through `BleScanCoordinator` to reuse `<= 20 s` cached ads or coalesce into compatible active scans with zero extra quota cost, applying `5s -> 10s -> 20s -> 30s` background-only exponential backoff on platform scan rejections (reset on success or BT off).
  - **REQ-CON-073.4** (*Preserved Offline Polar, Passive Reconnect & Discovery Invariants*): Priority scan coordination SHALL preserve exact Polar offline timeouts and transient non-quota fallback (`REQ-CON-069.2`), passive workout convergence (`REQ-SET-123`), MIA backoff (`REQ-CON-052`), discovery GATT release (`REQ-CON-068`), and BT recovery (`REQ-CON-070.3`).

**Acceptance Criteria (Given-When-Then)**:
• *Given* `3/3` background scan slots used vs. user tapping `"Search for New Devices"` vs. `SCAN_FAILED_SCANNING_TOO_FREQUENTLY`, *When* scans or Polar connects trigger, *Then* excess background scans & fallback `connectToDevice()` throttle at `0` OS scans, user discovery claims slot `4` and fences background scans, and platform rejections engage `5s..30s` background cooldown.

### REQ-CON-074: Paired BLE Target GATT Service Validation & Deferred Match Signaling (`ATT-10422`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-CON-075`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `BleGattServiceValidator.kt`, `MyBTLEDevice.java`
- **Rationale**: Prematurely emitting `notifyStopSearching(true)` and subscribing to Battery on reused MAC addresses exposing only unrelated profiles pinned idle GATT clients and corrupted Android GATT handle caches; validating target service + primary measurement characteristic prior to activation prevents ACL pinning (`ATT-10422`, refining `REQ-CON-012`, `REQ-CON-051`, `REQ-CON-071`, `REQ-SET-123`).
- **Description**:
  - **REQ-CON-074.1** (*Target GATT Service & Characteristic Validation Prior to Activation*): After service discovery succeeds (`GATT_SUCCESS`), `MyBTLEDevice` SHALL verify via `BleGattServiceValidator` that the peripheral exposes the profile's required target GATT service UUID and at least one primary measurement characteristic (V1 or V2 for radar) before subscribing to optional services, entering `CONNECTED_WITH_SERVICE`, updating `lastActive`, registering sensors, or configuring subclass services.
  - **REQ-CON-074.2** (*Mismatched-GATT Teardown & Late-Disconnect Suppression*): On failed/timed-out discovery or missing target service/characteristic, `MyBTLEDevice` SHALL synchronously disconnect and close the rejected GATT handle outside locks, clear queues and battery refs, unregister sensors, return to `DISCONNECTED`, and suppress spurious reconnects from late disconnects on that rejected handle.
  - **REQ-CON-074.3** (*Deferred Search-Match Notification & Session Connect Marking*): `MyBTLEDevice` SHALL defer `mHasConnectedInSession = true`, backoff reset, and `notifyStopSearching(true)` until target service validation succeeds, emitting `notifyStopSearching(false)` on mismatch/failure so never-matched devices do not schedule reconnect loops.
  - **REQ-CON-074.4** (*Multi-Service & Legacy Profile Compatibility*): Service validation SHALL support all paired BLE profiles without requiring optional Battery/DIS/light services, permit co-hosted multi-service peripherals, and preserve per-GATT reconnect, null-GATT safety, pause/resume, and passive workout convergence.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a paired HRM/Power/Radar connecting to a wrong-profile peripheral (`Battery`-only or failed `onServicesDiscovered`) vs. a valid single/co-hosted-service peripheral, *When* service discovery completes, *Then* wrong-profile GATTs close immediately with `0` Battery/sensor/`lastActive` actions and `notifyStopSearching(false)`, whereas valid peripherals activate normally.

### REQ-CON-075: Main-Looper Remote Search Dispatch & Non-Looper ANT+ Guard (`ATT-10474`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-CON-076`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-002`
- **Priority**: Critical
- **Type**: Non-Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `DeviceManager.java` (`<= 1,708`), `MyANTDevice.java` (`<= 495`)
- **Rationale**: Moving SQLite off Main onto a background executor left `searchForNextRemoteDevice()` calling `AntPluginPcc.requestAccess()` on a non-Looper thread, crashing all 7 `MyANTDevice` drivers (`Handler()` requires a Looper); pre-warming DB metadata off-Main and dispatching `startSearching()` on Main eliminates the crash (`ATT-10474`, preserving `REQ-SET-147.1`, `REQ-CON-020.4`, `REQ-CON-070`).
- **Description**:
  - **REQ-CON-075.1** (*Main-Looper Search Dispatch After Off-Main Warmup*): Whenever `DeviceManager` claims the next queued paired device across any search/pairing path, it SHALL pre-warm database-backed device metadata (`getName()`) on the background I/O thread before dispatching `startSearching()` onto the Android Main Looper outside search-queue locks.
  - **REQ-CON-075.2** (*Shutdown, Unpair & Stale-Claim Race Guard*): Prior to executing `startSearching()` on the Main Looper, `DeviceManager` SHALL re-verify non-shutdown and active claimed-device ownership, skipping stale dispatches on concurrent shutdown, unpair, or BT off with zero leaked ANT+ handles.
  - **REQ-CON-075.3** (*Non-Looper ANT+ Search Defense-in-Depth*): If `MyANTDevice.startSearching()` is entered on a non-Looper thread while the platform Main Looper exists, it SHALL re-post onto the Main Looper honoring `mIsShutDown` before and after dispatch while keeping inline execution on prepared Looper threads and headless JVM tests.
  - **REQ-CON-075.4** (*Zero Main-Thread SQLite & Pre-Search Access Release Invariants*): Main-Looper search dispatch SHALL perform zero Main-Thread SQLite queries (`REQ-SET-147.1`) and preserve prior-handle `releaseAccess()` before `requestAccess()` (`REQ-CON-020.4`).

**Acceptance Criteria (Given-When-Then)**:
• *Given* `DeviceManager` queueing ANT+ searches on `DeviceManager-DB-IO`, concurrent `shutDown()`/`removeAndStopRemoteDevice()` before Main drains, or off-Looper `MyANTDevice.startSearching()`, *When* executed, *Then* `getName()` warms off-Main, `requestAccess()` runs on Main with `0` `RuntimeException`s, stale dispatches leak `0` PCCs, and headless JVM tests execute inline.

### REQ-CON-077: RearVue 820 BLE `0x04` Hardware Threat-Flash Policy, Pause Debounce Flush & `EditDeviceDialog` Automatik Clarity (`ATT-10606`) [Implemented] (Reverted: ATT-10709)
- **Target Release**: `V5.0.0`
- **Tests**: `TST-CON-078`
- **System Requirement(s)**: `SYSREQ-TRK-002`, `SYSREQ-TRK-006`, `SYSREQ-TRK-007`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Reverted By**: `ATT-10709` (2026-12-18) — Severity-major follow-up bug ATT-10709 filed against accepted ticket ATT-10606
- **Implementation**: `BTLERadarDevice.java`, `RearVueSystemSettingsCodec.kt`, `RearVueSystemSettingsSession.kt`, `RadarHardwareCapabilityStore.kt`, `RadarLightAtomicSaveLatch.kt`, `RadarLightDeviceClient.kt`, `RadarLightController.kt`, `TuningPreferencesDefaults.kt`, `TuningPreferencesDataStore.kt`, `EditDeviceViewModel.kt`, `EditDeviceDialog.kt`, `RadarLightEditDeviceExtras.kt`, `RadarLightModeGrid.kt`, `strings_radar.xml`, `tools/ble_radar_simulator.py`
- **Rationale**: On Garmin Varia RearVue 820 international firmware, onboard Radar Threat Mode (`threatMode = 1` default on `6a4e2f11` opcode `0x04`) flashes on approaching vehicles even when `OFF` (`0x1F`) is set, while `RadarLightController.onWorkoutPaused()` dropped pending `< 400 ms` debounced `cycleNextMode()` taps and `EditDeviceDialog` lacked an `Automatik` traffic-escalation summary, per-category threat-flash controls, and clean wrapping for German `"Nacht-Blinken"` (`ATT-10606`, refining `REQ-CON-031.2`/`.5`/`.8`/`.13`/`.15`, `REQ-CON-034`, `REQ-CON-048`).
- **Description**:
  - **REQ-CON-077.1** (*RearVue 820 `0x04` System Settings RMW & Write Isolation*): After queuing `6a4e2f11` CCCD subscription, `BTLERadarDevice` SHALL query `[0x04]`, decode `20 04 00 <threatByte> <configByte>` indications via `RearVueSystemSettingsCodec` caching `threatMode`, `brakeLight`, `orientation`, and reserved config bits, and perform safe read-modify-write `[0x04, threatBit << 4, configByte]` via `RadarLightDeviceClient.setHardwareThreatFlashEnabled()` strictly for non-StVZO `6a4e2f11` peripherals (deferring until queried, never writing default `0` for `brakeLight`/`orientation`, isolating `0x04` write completions/failures from `mPendingLightMode`, and updating `tools/ble_radar_simulator.py` to support `0x04` queries/writes).
  - **REQ-CON-077.2** (*Per-Category Threat-Flash Policy & Persistence*): `TuningPreferencesDataStore` and `RadarLightController` SHALL persist `radarHardwareThreatFlashInOff` (default `false`), `radarHardwareThreatFlashInAuto` (default `false`), and `radarHardwareThreatFlashInFixed` (default `true`) and dispatch deduplicated `setHardwareThreatFlashEnabled()` strictly outside `controllerLock` whenever active mode category, policy, workout lifecycle, or device connection changes.
  - **REQ-CON-077.3** (*Pause Debounce Flush & Auto-Pause Escalation Preservation*): `RadarLightController.onWorkoutPaused()` SHALL flush any pending debounced `cycleNextMode()` manual or auto transition (hardware light mode, threat-flash policy, and DataStore persistence) before clearing debounce state while keeping `SmartRadarLightEngine` vehicle-approach escalation active during auto-pause (`REQ-CON-031.4.4`).
  - **REQ-CON-077.4** (*`EditDeviceDialog` Automatik Info & Capability-Gated Threat-Flash Switches*): `EditDeviceDialog` (`RadarLightEditDeviceExtras.kt`) SHALL display a concise `Automatik` Day vs. Night/Dusk/Tunnel 3-stage escalation card below `RadarLightModeGrid` for all light-capable radars, and 3 draft-staged (`Save`/`Cancel`, `REQ-UI-2799.2`) Hardware Threat Flash switches strictly for non-StVZO RearVue 820 / `6a4e2f11` BLE radars (live capability when connected; cached `RadarHardwareCapabilityStore` MAC capability or non-StVZO `"REARVUE"` name fallback covering `"RearVue8"` offline; hidden on StVZO, legacy `6a4e3202`, `RVR315`, ANT+, and absent from `RadarLightQuickSwitchSheet`).
  - **REQ-CON-077.5** (*`RadarLightModeGrid` Wrap Fix, Compact Quick-Switch & 9-Locale Parity*): `RadarLightModeTile` SHALL render labels in `labelMedium` with `Hyphens.Auto` and compact horizontal spacing so `"Nacht-Blinken"` and all 9 locales avoid mid-word orphan breaks while `RadarLightQuickSwitchSheet` stays non-scrolling (`REQ-CON-031.12`) and all 8 new `strings_radar.xml` keys achieve 9-locale parity with zero inline emojis.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a connected RearVue 820 with defaults (`inOff=false, inAuto=false, inFixed=true`) and onboard `brakeLight`/`orientation`, *When* switching `OFF`/`AUTO`/`SOLID`, pausing `< 400 ms` after a `cycleNextMode()` tap, or opening `EditDeviceDialog` (`de`/`en`), *Then* `0x04` RMW preserves `brakeLight`/`orientation`, default `OFF` sends `threatMode = 0`, pause flushes pending taps while preserving `Automatik` traffic escalation, `EditDeviceDialog` shows Automatik info + capability-gated switches without mid-word `"Nacht-Blinken"` wrap, and `RadarLightQuickSwitchSheet` remains non-scrolling.

### REQ-CON-078: BLE Cycling Power Stale Telemetry Clearing, `0x2A63` Silent-Connection Watchdog & CCCD Retry (`ATT-10690`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-CON-079`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `BTLEBikePowerDevice.java`, `BlePowerStreamWatchdog.kt`, `BleHrmSilentConnectionWatchdog.kt`
- **Rationale**: When a BLE Cycling Power (`0x1818`/`0x2A63`) notification stream goes silently dead without a GATT disconnect (e.g., after LE LESC bonding/encryption), `BTLEBikePowerDevice` kept `mPowerSensor.mValue` frozen at its last wattage (`205 W`), causing `WorkoutSamples` and `CyclingPowerMetricsDevice`'s raw-sensor fallback to record a flat phantom wattage indefinitely; clearing stale instantaneous sensors after `6 s` and applying two-stage `0x2A63` CCCD recovery + reconnect mirrors `REQ-CON-054.3` without disturbing legitimate `0 W` coasting or cumulative wheel distance (`ATT-10690`, preserving `REQ-CON-014`, `REQ-CON-022.1`, `REQ-CON-024`, `REQ-SEN-042`, `REQ-CON-054.3`).
- **Description**:
  - **REQ-CON-078.1** (*Stale Cycling-Power Telemetry Expiration & Accumulator Preservation*): While connected to the BLE Cycling Power service (`0x1818` / `0x2A63`) without paused GATT operations, the BLE cycling power device SHALL clear instantaneous power and any supported pedal power balance, crank cadence, wheel speed, and pace sensors to `null` once `6 s` elapse without a valid `0x2A63` measurement notification, while leaving cumulative total and lap wheel distance accumulators unchanged.
  - **REQ-CON-078.2** (*Legitimate `0 W` Coasting Preservation & Malformed-Packet Rejection*): Whenever a valid `0x2A63` measurement packet arrives—including `0 W` coasting packets—the BLE cycling power device SHALL publish the measured wattage, reset the staleness timeout, and disarm any pending silent-connection recovery, while ignoring truncated or malformed packets without clearing active recovery timers.
  - **REQ-CON-078.3** (*Two-Stage `0x2A63` Silent-Connection Watchdog & Single CCCD Write Retry*): When zero valid `0x2A63` measurement packets arrive for `12 s` after initial service configuration or after mid-stream telemetry silence while GATT remains connected and unpaused, the BLE cycling power device SHALL first re-enable `0x2A63` notifications with a `0x2902` CCCD write (retrying an active-handle failed `0x2A63` CCCD write at most once) and trigger a clean disconnect-and-reconnect cycle if silence persists across a second `12 s` interval.
  - **REQ-CON-078.4** (*Lifecycle Teardown Cleanup & Pause Suppression*): Upon GATT disconnect, GATT pause, teardown cleanup, or device shutdown, the BLE cycling power device SHALL cancel all pending staleness and silent-connection recovery timers so no stale callback mutates sensor values, re-enables notifications, or initiates reconnection after teardown or while GATT operations are paused.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `BTLEBikePowerDevice` is `CONNECTED_WITH_SERVICE` after receiving `205 W` (or connected with `0` packets), *When* `0x2A63` notifications go silent vs. arrive at `1 Hz` with `0 W` vs. GATT disconnects/pauses/shuts down, *Then* `6 s` silence clears instantaneous power/balance/cadence/speed/pace to `null` (preserving accumulators), `12 s` silence re-enables `0x2A63` CCCD (retrying failed writes once) followed by clean reconnect after another `12 s` silence, `0 W` coasting remains `0` with zero recovery triggers, and teardown cancels all pending callbacks.

---

## 2. Wheel Speed, Circumference Calibration & iTPMS Pressure Estimation

### REQ-SEN-031: EditDeviceDialog Wheel Mounting Position Display, Draft Selection & Swap [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SEN-031`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-003`, `SYSREQ-TRK-010`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `DeviceData.kt`, `RawDeviceDataProvider.kt`, `DeviceDataRepository.kt`, `EditDeviceViewModel.kt`, `EditDeviceDialog.kt`, `WheelPositionSelectionDialog.kt`, `EquipmentRepository.kt`, `EquipmentDbHelper.java`, `strings_equipment.xml`
- **Rationale**: Extending `WheelPosition` (`FRONT`/`REAR`/`UNSPECIFIED`) to `EditDeviceDialog`'s `EquipmentSection` and atomic `Save` commits (`ATT-8719`, refining `REQ-SEN-029` and `REQ-UI-149`) while preserving `SaveCancel` draft isolation (`Rule 68`) and `EquipmentDbHelper` schema v4.
- **Description**:
  - **REQ-SEN-031.1** (*Per-Bike `WheelPosition` Hydration & Summary Display*): `DeviceRawData` and `DeviceUiData` SHALL expose `linkedWheelPositions` hydrated from `EquipmentDbHelper`, displaying each linked bike's localized `WheelPosition` in both the `EditDeviceDialog` summary and bike-linking sheet for `BIKE_SPEED` and `BIKE_SPEED_AND_CADENCE`.
  - **REQ-SEN-031.2.1** (*`WheelPositionSelectionDialog` Conflict Preview*): Tapping a bike row for a wheel speed sensor SHALL open `WheelPositionSelectionDialog` to stage `FRONT`, `REAR`, or unlink while surfacing conflict/swap indicators when another wheel sensor already occupies that slot.
  - **REQ-SEN-031.2.2** (*Strict Draft Isolation on Cancel*): Staging bike links or wheel positions in `EditDeviceDialog` and sub-sheets SHALL remain in `EditDeviceViewModel` draft memory so tapping `Cancel` discards edits with zero `Equipment.db` writes.
  - **REQ-SEN-031.3** (*Atomic `Save` Commit & Swap Parity*): Confirming `Save` in `DeviceDataRepository.updateDevice()` SHALL detect changes to `linkedEquipment` or `linkedWheelPositions`, commit links with `swapConflict = true`, unlink removed bikes, and notify sibling sensors to refresh `wheelPositionConflicts`.
  - **REQ-SEN-031.4** (*Non-Wheel Isolation & 9-Locale Parity*): Non-wheel sensors SHALL keep simple checkbox selection without wheel-position prompts while maintaining 100% equipment wheel label and hint parity across all 9 locales.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a wheel speed sensor linked to Bike A (`FRONT`) and Bike B occupied at `REAR`, *When* tapping Bike B, choosing `REAR`, and pressing `Save` vs. `Cancel`, *Then* `Save` swaps conflicting sensors atomically via `swapConflict = true` while `Cancel` leaves `Equipment.db` unchanged.

### REQ-SEN-032: WheelPositionSelectionDialog Front/Rear-Only Selection [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SEN-032`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-003`, `SYSREQ-TRK-010`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `WheelPositionSelectionDialog.kt` (`@Preview` visibility strictly `private fun`, `EditDeviceDialog <= 2,004`)
- **Rationale**: Restricting interactive selection to explicit `Front`/`Rear` prevents ambiguous sensor links that disable Front/Rear odometry and dual-wheel iTPMS while keeping `WheelPosition.UNSPECIFIED` in the enum and `Equipment.db` v4 fallback (`ATT-8859`, refining `REQ-SEN-029.3` and `REQ-SEN-031.2`).
- **Description**:
  - **REQ-SEN-032.1** (*Front & Rear Only Interactive Options*): `WheelPositionSelectionDialog` SHALL render strictly `WheelPosition.FRONT` (`wheel_position_front`) and `WheelPosition.REAR` (`wheel_position_rear`), omitting `WheelPosition.UNSPECIFIED`.
  - **REQ-SEN-032.2** (*Legacy `UNSPECIFIED`, `Unlink`, `Cancel` & Swap Hints*): Opening with `currentPosition == WheelPosition.UNSPECIFIED` SHALL leave both radio buttons unselected while preserving `Unlink` (when linked), `Cancel`, conflict/swap hints, and selection callbacks for `FRONT`/`REAR`.
  - **REQ-SEN-032.3** (*Preserved Enum, DB Default & 9-Locale Legacy Display*): `WheelPosition.UNSPECIFIED` enum/schema fallback and localized `equipment_wheel_position_unspecified` display in `EditDeviceDialog` SHALL remain intact across all 9 locales.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `WheelPositionSelectionDialog` opened with `FRONT`, `REAR`, or legacy `UNSPECIFIED` (`isLinked = true`), *When* rendered, *Then* strictly `Front` and `Rear` radio options appear (both unselected on `UNSPECIFIED`) while `EditDeviceDialog` still renders localized legacy `Unspecified` summaries.

### REQ-SEN-033: EditDeviceDialog Wheel Calibration Cleanup & Embedded History Chart [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SEN-033`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-010`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `EditDeviceDialog.kt`, `WheelCircumferenceSection.kt`, `EditDeviceViewModel.kt` (`ioDispatcher = Dispatchers.IO`, `StateFlow`), `DeviceDataRepository.kt`, `EquipmentRepository.kt`, `WheelCircumferenceHistoryChart.kt`, `strings_devices.xml`, `strings_equipment.xml` (`EditDeviceDialog <= 1,843/2,004`, zero direct `*DbHelper` in UI)
- **Rationale**: Bike wheel circumferences auto-calibrate via GNSS, making the legacy manual known-distance calculator obsolete while an embedded per-sensor history chart surfaces GNSS convergence trends (`ATT-8422`, refining `REQ-SEN-030`, `REQ-TRK-050`, `REQ-SEN-031`, `REQ-UI-149`, `REQ-LOC-001`).
- **Description**:
  - **REQ-SEN-033.1.1** (*Bike-Sensor Manual Calculator Removal*): `EditDeviceDialog` SHALL omit the manual known-distance calculator button and `CorrectCalibrationDialog` trigger for `BIKE_SPEED`, `BIKE_SPEED_AND_CADENCE`, and wheel-capable `BIKE_POWER` while keeping `RunCalibrationFactorSelector` + `CorrectCalibrationDialog` intact for `RUN_SPEED`.
  - **REQ-SEN-033.1.2** (*Tire-Size Preset, Auto-Calibration Hint & Localized Baseline*): `EditDeviceDialog` SHALL keep the tire-size preset selector (e.g., `"700 x 28"`, `"29 x 2.0"`) and numeric millimeter input while showing the localized GNSS auto-calibration hint and localized baseline format across all 9 locales.
  - **REQ-SEN-033.2** (*Per-Sensor Chronological History & Async Baseline Sync*): `EquipmentRepository.getCircumferenceHistoryForDevice(deviceId)` SHALL return linked-bike history scoped by assigned `WheelPosition` sorted chronologically ascending (`emptyList()` when unlinked), while `EditDeviceViewModel` loads history off the main thread and synchronizes `Devices.db` and `WheelCircumferenceHistory` on baseline reset.
  - **REQ-SEN-033.3** (*Embedded History Chart, `UNSPECIFIED` Legend & Unified Reset*): `EditDeviceDialog` SHALL embed `WheelCircumferenceHistoryChart` (rendering `UNSPECIFIED` series/legend when present and sensor empty state when empty) with a single unified baseline reset button across all 9 locales.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a bike wheel sensor vs. `RUN_SPEED` footpod in `EditDeviceDialog`, *When* inspecting calibration controls and `WheelCircumferenceHistoryChart`, *Then* bike sensors show tire presets, GNSS hint, single reset button, and chronological chart (no calculator), while `RUN_SPEED` retains its calculator.

### REQ-SEN-034: iTPMS Persisted Baseline Wiring, Reset Propagation & GNSS Accuracy Gating [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SEN-034`
- **System Requirement(s)**: `SYSREQ-TRK-010`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `BANALServiceRepository.kt` (`Dispatchers.IO`, `<= 1,500`), `DeviceDataRepository.kt` (`SharedFlow<Long>`, `<= 1,500`), `IndirectTpmsEstimator.kt`, `DualWheelTpmsEstimator.kt`
- **Rationale**: Wiring persisted `Devices.db` `baselineCircumference`, propagating resets reactively onto live cached estimators, and dropping synthetic `5.0`/`0.0` GNSS fallbacks keep single-wheel and GPS-free dual-wheel iTPMS accurate (`ATT-8421`, hardening `REQ-TRK-050`, `REQ-SEN-030.2`, `REQ-SEN-033.3`).
- **Description**:
  - **REQ-SEN-034.1.1** (*Off-Main Baseline Loading & Estimator Cache Hydration*): `BANALServiceRepository` SHALL load per-device `baselineCircumference` off the main thread and hydrate newly created and cached `IndirectTpmsEstimator` instances so `LowPressure` alerts compare against persisted baselines.
  - **REQ-SEN-034.1.2** (*Live Baseline Reset Propagation & Explicit Zero Overwrite*): `DeviceDataRepository` reset events, calibration-factor broadcasts, `clearBreadcrumbs()`, and workout start reloads SHALL update live cached estimators immediately, overwriting `baselineCircumferenceMeters = 0.0` whenever persisted baseline is `<= 0.0` or non-finite.
  - **REQ-SEN-034.2** (*Strict GNSS Accuracy/Bearing Gating & GPS-Free Dual-Wheel Isolation*): `BANALServiceRepository` SHALL skip single-wheel GNSS iTPMS whenever location, accuracy, or bearing is `null` or non-finite (zero synthetic fallback defaults) while keeping GPS-free dual-wheel `DualWheelTpmsEstimator` running uninterrupted during `TrackingMode.TRACKING`.
  - **REQ-SEN-034.3** (*9-Locale Baseline Label Regression Guard*): The localized wheel baseline label (`devices_wheel_baseline_format`) SHALL preserve 100% 9-locale parity without hardcoded English strings.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `baselineCircumference = 2.130 m` (or reset to `0.0`) and ticks missing GNSS accuracy/bearing with two active wheels, *When* processed, *Then* live single-wheel estimators hydrate and overwrite cleanly, Section 1 skips null GNSS without fake `5.0`/`0.0`, and GPS-free dual-wheel detection continues running.

### REQ-SEN-035: Wheel Mounting Position Prompt, Display & Atomic Persistence Parity in `EditEquipmentDialog` (`ATT-9320`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SEN-035`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-003` — Extends Front/Rear wheel mounting position parity (`REQ-SEN-029`, `REQ-SEN-031`, `REQ-SEN-032`) to bike creation and editing in `EditEquipmentDialog.kt`, `EquipmentTabsScreen.kt`, `EquipmentViewModel.kt`, `EquipmentRepository.kt`, and `EquipmentDbHelper.java`.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `EditEquipmentDialog.kt`, `EquipmentTabsScreen.kt`, `EquipmentViewModel.kt`, `EquipmentRepository.kt`, `EquipmentDbHelper.java` (`<= 1,500` LoC caps, backward-compatible 3-arg `addEquipment` / 5-arg `updateEquipment` overloads, atomic SQLite transactions)
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: `EditEquipmentDialog` previously saved linked wheel speed sensors silently as `WheelPosition.UNSPECIFIED` without displaying or editing mounting slots, breaking parity with `EditDeviceDialog` and `EquipmentSensorMatrixScreen` (`ATT-9320`).
- **Description**:
  1. *Wheel Speed Sensor Prompt & Conflict-Swap Staging (`REQ-SEN-035.1`)*: When adding or editing a bike (`frameType > 0`) in `EditEquipmentDialog`, tapping a wheel speed sensor (`BIKE_SPEED` or `BIKE_SPEED_AND_CADENCE`) SHALL present `WheelPositionSelectionDialog` with `Front Wheel`, `Rear Wheel`, dynamic conflict hints, and `Unlink Sensor` options, performing draft conflict-swap resolution without duplicate `FRONT`/`REAR` slots and discarding draft changes on dismiss.
  2. *Visible Mounting Position Display & Non-Wheel Sensor Passthrough (`REQ-SEN-035.2`)*: `MultiSelectSensorSpinner` on bikes SHALL render assigned wheel positions with `F`/`R` / `V`/`H` badges in both collapsed summary fields and dropdown sensor rows (reusing 9-locale `strings_equipment.xml` resources) while non-wheel sensors (HR, Power, Cadence-only, Radar) and shoe equipment (`frameType <= 0`) retain single-tap toggling without wheel prompts or mutating other sensors.
  3. *Atomic Equipment Link Persistence & Untouched Position Preservation (`REQ-SEN-035.3`)*: `EquipmentTabsScreen`, `EquipmentViewModel`, `EquipmentRepository`, and `EquipmentDbHelper` SHALL atomically persist `linkedDeviceWheelPositions` during bike creation and updates via backward-compatible overloads while preserving previously stored `WheelPosition` values on untouched linked sensors and notifying equipment link observers.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* `EditEquipmentDialog` opened for a bike with paired wheel speed and HR sensors, *When* tapping a wheel speed sensor, *Then* `WheelPositionSelectionDialog` opens, shows conflict-swap hints if needed, updates visible position badges on selection, and persists exact slots on Save without overwriting untouched sensors.
  - *Given* a non-wheel sensor or shoes (`frameType <= 0`), *When* tapped, *Then* it toggles directly without opening `WheelPositionSelectionDialog`.

### REQ-SEN-036: Suppress iTPMS Warnings Until Wheel Circumference Is Calibrated [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SEN-036`
- **System Requirement(s)**: `SYSREQ-TRK-010`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `IndirectTpmsEstimator.kt`, `DualWheelTpmsEstimator.kt`, `ItpmsSessionCoordinator.kt` (`<= 380`), `BANALServiceRepository.kt` (`<= 1,380`), `DevicesDatabaseManager.java` (`<= 1,665/1,671`), `DeviceDataRepository.kt`, `EditDeviceViewModel.kt`, `EquipmentViewModel.kt`, `WheelCircumferenceSection.kt`, `strings_devices.xml`
- **Rationale**: Freshly paired or just-pumped wheel sensors lack a calibrated loaded rolling circumference; learning `startCircumferenceMeters` silently at `2.0 km` while suppressing alerts until calibrated prevents Ride #1 false alarms and nominal-value overwrites (`ATT-9948`, refining `REQ-TRK-050`, `REQ-SEN-030`, `REQ-SEN-033`, `REQ-SEN-034`).
- **Description**:
  - **REQ-SEN-036.1** (*Single-Wheel Uncalibrated Alert Suppression & Silent Learning*): While `!isBaselineCalibrated` (`baseline <= 0.0` or non-finite), `IndirectTpmsEstimator` SHALL still lock `startCircumferenceMeters` after Phase 1 while suppressing `LowPressure` and skipping Phase 2 `SlowPuncture` detection.
  - **REQ-SEN-036.2** (*Dual-Wheel Calibration Gate & Mixed-Pair Isolation*): `DualWheelTpmsEstimator` SHALL suppress puncture detection whenever `!isCalibrated` (`!(frontCalibrated && rearCalibrated)`), preserving calibrated single-wheel GNSS alerts on mixed pairs.
  - **REQ-SEN-036.3** (*Workout-End Baseline Persistence & Non-Overwrite Guard*): `ItpmsSessionCoordinator` SHALL buffer locked `startCircumferenceMeters` across `clearBreadcrumbs()` (discarded on `READY -> TRACKING`), persist `0.5..4.0 m` into `Devices.db.baselineCircumference` (even when unlinked from equipment) strictly when persisted baseline `<= 0.0` (never overwriting `> 0.0`), and insert `SOURCE_GNSS_AUTO` history when linked.
  - **REQ-SEN-036.4** (*Silent `-1.0` Baseline Reset & Wheel-Sensor Scoping*): Resetting tire baseline in `EditDeviceViewModel` (draft-isolated on `Save`), `EquipmentViewModel` (scoped strictly to wheel-capable sensors), or `DevicesDatabaseManager` SHALL persist `BASELINE_PENDING_RECALIBRATION = -1.0`, reset active session estimators without backfilling legacy history, and reserve one-time `SOURCE_GNSS_AUTO` legacy backfill strictly for `0.0`.
  - **REQ-SEN-036.5** (*9-Locale Pending Baseline Feedback*): `WheelCircumferenceSection` SHALL display localized `devices_wheel_baseline_format` for finite positive baselines and `devices_wheel_baseline_pending` otherwise across all 9 locales.

**Acceptance Criteria (Given-When-Then)**:
• *Given* uncalibrated (`0.0`) vs. reset (`-1.0`) vs. calibrated (`> 0.0`) sensors across Ride #1 and subsequent rides, *When* riding `>= 2.0 km` and finalizing, *Then* Ride #1 and post-pump rides stay silent (`0` alerts) while persisting true converged `startCircumferenceMeters`, `-1.0` skips legacy backfill, and calibrated rides alert normally.

### REQ-SEN-037: DualWheelTpmsEstimator Synchronized Deltas & Disjoint CUSUM (`ATT-9949`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SEN-037`
- **System Requirement(s)**: `SYSREQ-TRK-010`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `DualWheelTpmsEstimator.kt` (`<= 380`), `ItpmsSessionCoordinator.kt` (`<= 425`), `BANALServiceRepository.kt` (`<= 1,300`), `docs/architecture/interfaces.md` (`IF-SWE-03`)
- **Rationale**: Overwriting prior wheel distances on staggered 1-Hz `d == 0` polls, tiny 1-rev-sensitive windows, overlapping CUSUM ticks, and defaulting missing `WORLD_YAW_RATE_radps` to `0.0` caused false ~3% dual-wheel alarms (`ATT-9949`, refining `REQ-SEN-030.1`, preserving `REQ-SEN-034.2`, `REQ-SEN-036.2`).
- **Description**:
  - **REQ-SEN-037.1** (*Both-Fresh Synchronized Delta Conservation & Gate Resync*): `DualWheelTpmsEstimator` SHALL freeze step anchors across staggered single-wheel `d == 0` ticks, consume paired wheel increments strictly when both wheels freshly advance, guard all inputs for finiteness, and flush/reset anchors on gate violations (`!isCalibrated`, `speed < 3.0 m/s`, invalid/high yaw-rate), backward jumps, or `> 5` single-wheel stalls.
  - **REQ-SEN-037.2** (*Pooled Symmetric Slope & Disjoint-Block CUSUM*): `DualWheelTpmsEstimator` SHALL compute `startRatio` and `500 m` disjoint-block ratios via pooled Reduced Major Axis slope (`sqrt(S_yy / S_xx)`, total-rev fallback), locking at `800 m` and triggering front/rear puncture alerts via one-sided disjoint-block CUSUM (`CUSUM_SLACK_RATIO = 0.008`, `CUSUM_THRESHOLD = 0.018`, zero single-tick bypass).
  - **REQ-SEN-037.3** (*Nullable Yaw-Rate & GNSS Bearing-Rate Gating*): `BANALServiceRepository` SHALL pass nullable finite `WORLD_YAW_RATE_radps` (never substituting `0.0`), while `ItpmsSessionCoordinator` prefers gyro yaw-rate, falls back to GNSS bearing-rate only for finite `0 < dt <= 5.0 s` and `accuracy in 0..12 m`, and clears cached bearing state across session resets/transitions.
  - **REQ-SEN-037.4** (*Mixed-Pair & GPS-Free Parity Preservation*): Dual-wheel calibration gating and nullable yaw-rate handling SHALL preserve mixed-pair suppression (`REQ-SEN-036.2`) and GPS-free dual-wheel alerting when gyro yaw-rate is valid (`REQ-SEN-034.2`).

**Acceptance Criteria (Given-When-Then)**:
• *Given* alternating `d == 0` ticks, `±1–2` rev jitter with hairpins, missing yaw-rate without bearing, vs. sustained `>= 1.5–2.0%` deflation, *When* evaluated, *Then* constant wheels fire `0` false alarms, null yaw+bearing pauses safely, and sustained puncture fires reliably.

### REQ-SEN-038: Wheel Circumference Persistence Lifecycle, Reactive Chart & Contrast Palette (`ATT-9951`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SEN-038`
- **System Requirement(s)**: `SYSREQ-TRK-010`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ItpmsSessionCoordinator.kt` (`<= 425`), `BANALServiceRepository.kt` (`<= 1,300`), `TrainingApplication.java` (`<= 2,050`), `EquipmentRepository.kt`, `EquipmentViewModel.kt`, `EquipmentTabsScreen.kt`, `EditDeviceViewModel.kt`, `Color.kt`, `WheelCircumferenceHistoryChart.kt` (`SharedFlow<Long?>`, `StateFlow`, `LaunchedEffect`, `Rule 8.5`)
- **Rationale**: Synchronizing `clearBreadcrumbs()` stop-order snapshots with `TrackerService.isRunning()`, discarding snapshots on aborts/cold starts, driving chart refreshes reactively, and using accessible `TTColor` series tokens fix missing `WheelCircumferenceHistory` persistence and low-contrast chart lines (`ATT-9951`, hardening `REQ-SEN-030.3`/`.4`, `REQ-SEN-033.2`/`.3`, `REQ-SEN-036.3`/`.4`).
- **Description**:
  - **REQ-SEN-038.1** (*Stop-Order Safe Front/Rear History Persistence*): Across active `stopTracking()` `clearBreadcrumbs()` calls preceding async `PostWorkoutFinalizer`, `ItpmsSessionCoordinator` SHALL retain locked per-device and fallback circumferences, persist non-duplicate `SOURCE_GNSS_AUTO` rows for `FRONT`, `REAR`, and `UNSPECIFIED`, and clear consumed snapshots atomically.
  - **REQ-SEN-038.2** (*Abort, Idle-Stop & Cold-Start Snapshot Discard*): `ItpmsSessionCoordinator` and `TrainingApplication` SHALL discard pending persistence snapshots on aborts, idle (`!TrackerService.isRunning()`) stops, and fresh non-resume starts, while `BANALServiceRepository` triggers `onTrackingStarted()` strictly on idle-to-active (`READY -> TRACKING`/`PAUSED`) transitions without breaking auto-pause starts or mid-ride pauses.
  - **REQ-SEN-038.3** (*Reactive Circumference History Observation*): `EquipmentRepository` SHALL emit targeted history-change notifications (preserving bike `equipmentId` scoping) so `EquipmentViewModel`, `EquipmentTabsScreen`, and `EditDeviceViewModel` cancel stale loads and refresh `WheelCircumferenceHistoryChart` automatically in-place without main-thread queries.
  - **REQ-SEN-038.4** (*Centralized WCAG-AA Chart Series Palette*): `Color.kt` (`TTColor`) and `WheelCircumferenceHistoryChart` SHALL provide theme-adaptive `>= 4.5:1` WCAG 2.1 AA high-contrast colors for Front (Blue), Rear (Coral/Deep Orange), and Unspecified (Teal) series across Light, Dark, and AMOLED surfaces with zero inline hex colors.

**Acceptance Criteria (Given-When-Then)**:
• *Given* active stops vs. aborts/auto-pause starts, baseline resets in open dialogs, and Light/Dark/AMOLED themes, *When* stopping or resetting, *Then* active rides persist Front/Rear `SOURCE_GNSS_AUTO` once, aborts discard snapshots, charts refresh live in-place, and all 3 series meet high contrast.

### REQ-SEN-039: Block-Based 95% Student-t CI Calibration Lock for GNSS iTPMS (`ATT-9989`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SEN-039`
- **System Requirement(s)**: `SYSREQ-TRK-010`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `IndirectTpmsEstimator.kt` (`<= 430`)
- **Rationale**: Locking `C_start` blindly at `2,000 m` regardless of GNSS scatter froze noisy multipath estimates permanently; aggregating `250 m` quasi-independent blocks in a `32`-block ring buffer and requiring `95% Student-t CI <= 0.20%` guarantees statistically tight baselines (`ATT-9989`, refining `REQ-TRK-050.2`, `REQ-SEN-036.1`).
- **Description**:
  - **REQ-SEN-039.1** (*Equal-Distance `250 m` Block Aggregation & Sanity Guards*): `IndirectTpmsEstimator` Phase 1 SHALL split straight-line telemetry proportionally into `250.0 m` equal-distance blocks while rejecting non-finite inputs, negative accuracy, single-step teleports (`>= 250 m` or `> 45.0 m/s`), and out-of-range block ratios outside `0.5..4.0 m`.
  - **REQ-SEN-039.2** (*`32`-Block Ring Buffer & 95% Student-t CI Lock Gate*): Over the most recent `MAX_CALIBRATION_BLOCKS = 32` valid blocks, Phase 1 SHALL compute unbiased sample mean and two-sided 95% Student-t relative half-width `r_95`, locking `startCircumferenceMeters = mean` only when `n >= 8` (`2.0 km`), `mean in 0.5..4.0`, and `r_95 <= 0.002` (`0.20%`).
  - **REQ-SEN-039.3** (*Adaptive Extension, Urban Recovery & Non-Convergence Protection*): Noisy starts SHALL defer locking past `2.0 km` and evict degraded early blocks as open-sky blocks arrive, leaving `isStartLocked = false` under persistent severe noise or progressive mid-calibration deflation so corrupted baselines never trigger alerts or persist.
  - **REQ-SEN-039.4** (*Diagnostic Metrics & Session Reset Parity*): `IndirectTpmsEstimator` SHALL expose `calibrationBlockCount`, `totalCalibrationBlocksCompleted`, `calibrationCiHalfWidthMeters`, and `calibrationCiRelativeHalfWidth`, clearing all block arrays and diagnostics on `resetSession()`.

**Acceptance Criteria (Given-When-Then)**:
• *Given* clean open-sky riding vs. urban-then-open-sky vs. persistent severe scatter/teleport/deflation, *When* accumulating `250 m` blocks, *Then* clean rides lock at `2.0 km` (`8` blocks), noisy rides defer until `r_95 <= 0.20%`, and degraded rides never lock.

### REQ-SEN-040: Event-Driven Raw-GNSS iTPMS, Anchor Holding, Wheel-Power & Bike Resolution (`ATT-10034`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SEN-040`
- **System Requirement(s)**: `SYSREQ-TRK-004`, `SYSREQ-TRK-010`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `IndirectTpmsEstimator.kt`, `WheelDistanceSynchronizer.kt`, `ItpmsLocationBridge.kt`, `ItpmsSessionCoordinator.kt`, `BANALServiceRepository.kt`, `BANALService.java`, `SpeedAndLocationDevice.java`, `AttFusedHorizontalController.kt`, `EquipmentAndSportTypeDiscoveryManager.kt`, `PostWorkoutFinalizer.kt`, `EquipmentViewModel.kt`, `EquipmentTabsScreen.kt`, `EditEquipmentDialog.kt` (`<= 1,500` caps, `0` UI string edits)
- **Rationale**: Eliminating circular `ATT_FUSED` EKF feedback, staggered 1-Hz anchor-drop spikes, Activity-bound polling gaps, multi-bike shared-sensor `flatMap` ambiguity, omitted wheel-power meters, and `frameType > 0` Strava chart suppression ensures reliable real-world GNSS iTPMS learning (`ATT-10034`, refining `REQ-TRK-050`, `REQ-SEN-030`, `REQ-SEN-034`, `REQ-SEN-036`, `REQ-SEN-038`, `REQ-SEN-039`).
- **Description**:
  - **REQ-SEN-040.1** (*Anchor-Holding Integration, Gyro Gating & Reliability-Weighted Student-t CI*): `IndirectTpmsEstimator` SHALL hold its step anchor across up to `3` single-stream stalls (`dt <= 5.0 s`), prefer gyro `yawRateRadPerSec` (`< 3 deg/s`) over EMA-smoothed bearing, accept GNSS accuracy `<= 10.0 m`, and weight `250 m` blocks by `1 / max(meanAcc, 3.0)^2` with Kish effective sample size (`n_eff >= 6.0`, `n >= 8`, `r_95 <= 0.20%`).
  - **REQ-SEN-040.2** (*Monotonic Event-Driven Pre-EKF GNSS & `ClockDevice` Ingestion*): `ItpmsLocationBridge` and `WheelDistanceSynchronizer` SHALL ingest raw pre-EKF `GPS_PROVIDER` fixes on a unified monotonic clock using a 1-tick causal bracket against wheel distance (no `ATT_FUSED` EKF output) and drive GPS-free `DualWheelTpmsEstimator` from `BANALService`'s `ClockDevice` listener without requiring UI binding or `delay(1000)` loops.
  - **REQ-SEN-040.3** (*Zero-SQLite Wheel-Capable `BIKE_POWER` Inclusion*): `ItpmsLocationBridge.isItpmsWheelDevice` SHALL include `BIKE_POWER` sensors exposing numeric `DISTANCE_m` purely in memory (`0` 1-Hz SQLite) for identical iTPMS calibration and persistence.
  - **REQ-SEN-040.4** (*Intersected Wheel-Sensor & Post-Cluster Bike Resolution*): `EquipmentAndSportTypeDiscoveryManager`, `PostWorkoutFinalizer`, and `BANALServiceRepository` SHALL intersect strictly non-empty per-device bike links (using post-cluster `workoutId` fallback when needed) and skip persistence rather than assigning an unrelated arbitrary bike when ambiguous.
  - **REQ-SEN-040.5** (*`BSportType.BIKE` Circumference Chart Guard*): `EquipmentItem.isBike` (derived from `EquipmentData.sportType` rather than `frameType > 0`) SHALL govern bike sensors and `WheelCircumferenceHistoryChart` visibility so Strava-imported bikes with `frameType == 0` display wheel history properly.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `ATT_FUSED` with phase-jittered BLE wheel sensors, screen-off `BANALService` recording, shared HRM across Bike A/B, wheel-capable `BIKE_POWER`, and a `frameType == 0` Strava bike, *When* riding and finalizing, *Then* `0` anchor-drop spikes occur, learning succeeds without Activity UI, circumference persists strictly under the ridden bike, and the Strava bike renders its chart.

### REQ-SEN-041: Cross-Ride Persistence of Partial iTPMS Calibration Blocks (`ATT-10035`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SEN-041`
- **System Requirement(s)**: `SYSREQ-TRK-010`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `ItpmsCalibrationCarryOverStore.kt`, `IndirectTpmsEstimator.kt`, `ItpmsSessionCoordinator.kt`, `BANALServiceRepository.kt`, `DeviceDataRepository.kt`, `EquipmentViewModel.kt`, `EquipmentRepository.kt` (`Devices.db` v18 & `Equipment.db` v5 unchanged)
- **Rationale**: Commuters riding `< 2.0 km` accumulate `1..7` valid `250 m` blocks without hitting the 8-block lock threshold in a single ride; persisting completed partial blocks per `(deviceId, equipmentId)` with a 14-day TTL and pump-reset invalidation enables convergence across short commutes (`ATT-10035`, refining `REQ-SEN-036.3`/`.4`, `REQ-SEN-038.2`, `REQ-SEN-039.2`, `REQ-SEN-040.1`/`.4`).
- **Description**:
  - **REQ-SEN-041.1** (*Accuracy-Weighted Block Export & Prepend-Safe Restore*): `IndirectTpmsEstimator` SHALL export chronological `CalibrationBlock(circumferenceMeters, weight)` entries (excluding incomplete `< 250 m` tails) when `!isStartLocked && calibrationBlockCount > 0`, and prepend restored blocks idempotently once per session requiring `totalCalibrationBlocksCompleted > 0` before locking so carry-over alone never locks at `0 m`.
  - **REQ-SEN-041.2** (*Locale-Safe Keyed `(deviceId, equipmentId)` Carry-Over Store & 14-Day TTL*): `ItpmsCalibrationCarryOverStore` SHALL persist carry-over blocks in dedicated locale-invariant preferences (`Double.toString()`) keyed by `"carryover_<deviceId>_<equipmentId>"` and purge corrupt or `> 14 day` (`1_209_600_000 ms`) stale entries on load.
  - **REQ-SEN-041.3** (*Stop-Order Snapshot, Deduped Restore & Finalization Commit*): `ItpmsSessionCoordinator` SHALL restore `(deviceId, equipmentId)` carry-over once per session, snapshot unlocked partial blocks across duplicate `clearBreadcrumbs()` calls, wipe snapshots without saving on aborts/`!TrackerService.isRunning()`, and persist new blocks (or promote to calibrated baseline + delete carry-over on lock) strictly when `resolvedEqId` is known.
  - **REQ-SEN-041.4** (*Immediate Pump-Reset, Unpair & Bike-Delete Invalidation*): Resetting baseline (`"Just Pumped Tires"`), unpairing/resetting device baseline, deleting a device, or deleting a bike SHALL immediately clear affected carry-over entries and reset active matching-bike estimators without disturbing rides on unrelated bikes.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `4` blocks in Ride #1 (`0` premature DB rows) followed by `4` blocks in Ride #2 on the same bike vs. `> 14 day` expiry, abort, pump reset, or bike delete, *When* finalizing or resetting, *Then* Ride #2 locks at 8 total blocks and clears carry-over, while stale/aborted/reset/deleted carry-over clears cleanly and Bikes A/B remain isolated.

### REQ-SEN-042: Incremental BLE Wheel Distance Continuity & Plausibility Guard (`ATT-10322`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SEN-042`
- **System Requirement(s)**: `SYSREQ-TRK-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `CscRevolutionTracker.kt` (`<= 260`), `BTLEBikeDevice.java` (`<= 275`), `BTLEBikePowerDevice.java` (`MyAccumulatorSensor.java` & `MyBTLEDevice.java` untouched, `0` UI string edits)
- **Rationale**: Resetting `CscRevolutionTracker` on transient disconnects (`REQ-CON-024.4`) while `MyAccumulatorSensor` kept pre-disconnect totals (`REQ-FIL-038.1`) turned post-reconnect `accumulate(distanceMeters)` into negative diffs (`"Negative increment detected"`); feeding per-packet `deltaDistanceMeters` via `increment()` fixes reconnect continuity while guarding counter wraps/rollbacks (`ATT-10322`, refining `REQ-SET-124` and `REQ-CON-024.4`).
- **Description**:
  - **REQ-SEN-042.1** (*Per-Packet Incremental Wheel Delta & Reconnect Continuity*): `BTLEBikeDevice.applyWheelSample()` SHALL increment `mDistanceSensor` and `mLapDistanceSensor` by finite non-negative per-packet `deltaDistanceMeters` (`WheelStatus.COMPUTED`, including `0.0` when advancing time with zero revolution delta) instead of feeding cumulative `accumulate(distanceMeters)`.
  - **REQ-SEN-042.2** (*Disconnect Speed Re-Anchoring & Event-Time Rollover Safety*): `BTLEBikeDevice` and `BTLEBikePowerDevice` `unregisterSensors()` SHALL continue resetting `CscRevolutionTracker` so `> 32 s` / `> 64 s` disconnects re-anchor cleanly on packet #1 (`INITIAL_BASELINE`) without aliased speed spikes while packet #2 immediately increments preserved distance totals.
  - **REQ-SEN-042.3** (*Wheel Plausibility Guard Against Battery-Pull Rollbacks*): `CscRevolutionTracker.processWheel()` SHALL reject `revDiff > 10_000L` or `speedMps > 70.0 m/s` (e.g., mid-connection counter resets `444 -> 0`) as `IGNORED_OUT_OF_RANGE` (`deltaDistanceMeters = 0.0`), re-anchoring baselines without updating telemetry or wheel-revolution listeners while allowing legitimate `UINT32` wraps (`0xFFFFFFFE -> 2`).
  - **REQ-SEN-042.4** (*Pause Gating, Lap Parity & `BTLEBikePowerDevice` Isolation*): Incremental `increment()` accumulation SHALL preserve `mRespectPause` freeze, `newLap()` independent lap totals, crank cadence `0..250 rpm` bounds, and omission of `notifyWheelRevolutions` from `BTLEBikePowerDevice`.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `444` revs (`948.384 m`), transient GATT disconnect/reconnect, `> 64 s` timer rollover, mid-session battery-pull reset `444 -> 0`, and `0xFFFFFFFE -> 2` wrap, *When* `applyWheelSample` runs, *Then* `0` negative-increment warnings emit, reconnect increments immediately from packet #2, rollbacks re-anchor cleanly with `0` spike, and legitimate `UINT32` wraps compute accurately.

---

## 3. ATT Fused Live Horizontal/Vertical EKF & Altitude Calibration

### REQ-FIL-022: 3-State EKF Barometer Weather-Offset Bias Initialization & Ascent Guard [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-022`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-008`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `KinematicAltitudeSlopeEkf.kt`, `AltitudeAndSlopeDevice_ATTFused.kt` (`@Synchronized`, 2-state `p00 = varBaro = 0.25`)
- **Rationale**: Separating 3-state unanchored barometer startup from 2-state `p00 = varBaro` tracking and resetting the hysteresis anchor upon initial reference lock eliminates `+130 m` synoptic weather-offset lock-in and phantom startup `ASCENT`/`DESCENT` spikes (`ATT-8575`, refining `REQ-FIL-016.1`/`.2`, `REQ-FIL-020.2`).
- **Description**:
  - **REQ-FIL-022.1** (*3-State Baro-before-Ref Weather-Offset Anchoring*): In 3-state mode (`is3StateMode == true`) prior to any reference anchor, `KinematicAltitudeSlopeEkf` SHALL initialize `p00` with high unanchored uncertainty and, on first valid reference `refAltM`, snap `altitude = refAltM`, absorb `oldAltitude - refAltM` into `baroBias`, clear cross-covariances, and signal initial re-anchoring.
  - **REQ-FIL-022.2.1** (*3-State Ref-before-Baro Bias Seeding*): When reference altitude initializes first (`hasReferenceAnchor == true`), arrival of the first barometer sample in 3-state mode SHALL seed `baroBias = baroAltM - altitude` directly so large weather offsets (`>= 130 m`) do not pull `altitude` via Huber clamping.
  - **REQ-FIL-022.2.2** (*2-State Covariance Parity & State Reset*): In 2-state mode (`!is3StateMode`), `updateBarometer()` SHALL preserve `p00 = varBaro` (`0.25`) propagation, while `reset()` and `setMode()` clear all initialization flags.
  - **REQ-FIL-022.3** (*Calibration Jump Ascent/Descent Guard*): On initial reference re-anchoring in `AltitudeAndSlopeDevice_ATTFused`, `mAscentDescentAnchorAltitude` and `mLastAltitude` SHALL align to the calibrated altitude before publication so the snap adds `0.0 m` `ASCENT`/`DESCENT`.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `+130.4 m` synoptic offset in Baro-before-Ref or Ref-before-Baro 3-state mode vs. 2-state mode, *When* first `438.0 m` DEM arrives and barometer ticks continue, *Then* 3-state anchors at `438.0 m` (`baroBias ~= +130.4 m`, `0.0 m` ascent/descent) while 2-state preserves `p00 = 0.25`.

### REQ-FIL-023: att_fused Cold GNSS Jump Gating, Standstill Slope Clearing & Low-Speed Damping [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-023`, `TST-FIL-025`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-004`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `SpeedAndLocationDevice_ATTFused.kt`, `UnicycleOdometryEkf.kt`, `AltitudeAndSlopeDevice_ATTFused.kt`, `KinematicAltitudeSlopeEkf.kt`
- **Rationale**: Rejecting unanchored coarse GNSS cold convergence jumps (`> 20 m`), clearing frozen pre-stop slope to `0%` on sustained standstill, and damping `< 1.2 m/s` slope gain prevent `46 km/h` phantom jumps and `+29%` baro-noise slope spikes (`ATT-8576`, refining `REQ-FIL-007`, `REQ-SEN-028.3`, `REQ-FIL-016.1`/`.2`, `REQ-FIL-022`).
- **Description**:
  - **REQ-FIL-023.1.1** (*Cold GNSS Anchor & Jump Gating*): `SpeedAndLocationDevice_ATTFused` SHALL defer tangent-origin initialization (`refLat`/`refLon`) until `accuracy <= 20.0 m`, ingest speed/ZUPT before `updateGnssPosition()`, preserve `location.accuracy >= max(acc, sqrt(posVar))`, and apply innovation/ZUPT gating in `UnicycleOdometryEkf` without breaking active `REQ-FIL-009` tunnel exits.
  - **REQ-FIL-023.2** (*Standstill Slope Decay & `0%` Clearing*): During sustained standstill (`speed < minSpeed` or EKF standstill), `KinematicAltitudeSlopeEkf` SHALL decay `slope` toward `0.0` (preserving `dh = 0` and `baroBias`) so `AltitudeAndSlopeDevice_ATTFused` publishes `0%` `SLOPE` instead of freezing prior slope.
  - **REQ-FIL-023.3** (*Low-Speed Slope Coupling Damping*): Below `~1.2 m/s`, `KinematicAltitudeSlopeEkf` SHALL damp slope gain and enforce physical terrain bounds so walking-speed baro micro-noise cannot spike `SLOPE` or trigger `2.0 m` ascent hysteresis while true `>= 1.5 m/s` climbs track accurately.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `25.1 -> 16.0 m` cold stationary fix jumps, `-21%` pre-stop slope entering a `10 s` stop, and `0.85 m/s` roll-away with `±0.35 m` baro noise, *When* processed, *Then* `SPEED_mps < 2.0 m/s` / `DISTANCE_m < 5.0 m`, `SLOPE` clears to `0%` at stop, and low-speed noise never inflates `ASCENT`.

### REQ-FIL-024: Barometric Broadcast Source Guard, Start Reset & Step Re-Seeding [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-024`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-008`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `VerticalSpeedAndSlopeDevice.java` (`synchronized(VerticalSpeedAndSlopeDevice.this)`, `N=15` regression, `[-3000, 3000] m/h`)
- **Rationale**: Background barometric calibration broadcasts (`ALTITUDE_CORRECTION_INTENT`) corrupted `VerticalSpeedAndSlopeDevice` when `ATT_FUSED` outranked `ALTITUDE_FROM_PRESSURE`; gating broadcasts by active source, resetting accumulators atomically, and reseeding `>= 15 m` non-baro snaps eliminates `-203%` slope spikes (`ATT-8707`, refining `REQ-FIL-012.5`/`.6`, `REQ-FIL-018.2`).
- **Description**:
  - **REQ-FIL-024.1** (*Barometric Broadcast Source Guard*): `VerticalSpeedAndSlopeDevice` SHALL apply `ALTITUDE_CORRECTION_INTENT` `delta` shifts to its filters and history strictly when the unwrapped active `SensorType.ALTITUDE` source device has `DeviceType.ALTITUDE_FROM_PRESSURE`, ignoring broadcasts when `ATT_FUSED` or `ALTITUDE_FROM_POSITION` is active.
  - **REQ-FIL-024.2** (*Serialized Workout-Start Reset*): `VerticalSpeedAndSlopeDevice.onAccumulatorsReset()` SHALL clear `mLastAltitudeSuperFiltered`, `mLastAltitude`, `mLastAltitudeSourceDevice`, and `mAltitudeHistory` consistently under shared access with `calculateMetrics()`, `mAltitudeCorrectionReceiver`, and `reseedAltitudeFilters()`.
  - **REQ-FIL-024.3** (*Same-Device Altitude Step Re-Seeding & Finite Guards*): When a non-barometric `SensorType.ALTITUDE` source jumps `>= 15.0 m` on a single tick relative to `mLastAltitude`, `VerticalSpeedAndSlopeDevice` SHALL invoke `reseedAltitudeFilters(rawAlt)` instead of accumulating phantom `ASCENT`/`DESCENT`/`SLOPE` (excluding `ALTITUDE_FROM_PRESSURE`), rejecting all non-finite inputs.
  - **REQ-FIL-024.4** (*Steady-State & Active-Baro Shift Preservation*): Steady `N=15` VAM, low-speed/accuracy deadbands, `[-3000, 3000] m/h` clamping, and active-baro shift parity (`TST-FIL-004.5`) SHALL remain intact.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `ATT_FUSED` active during `ALTITUDE_CORRECTION_INTENT +100 m`, `RESET_ACCUMULATORS_INTENT`, or a `-54 m` same-device anchor snap, *When* processed, *Then* filters ignore the baro broadcast, reset cleanly on start, and reseed on the snap with `0.0 m` phantom descent.

### REQ-FIL-026: 1-Hz Barometric Rate-Matching & Adaptive Cyclic Jitter Variance Scaling [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-026`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-008`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `AltitudeAndSlopeDevice_ATTFused.kt`, `BarometricAltitudeFilter.kt`, `KinematicAltitudeSlopeEkf.kt` (`@Synchronized`, `WorkoutRepository.kt <= 5,117` untouched, `0` UI edits)
- **Rationale**: `~5 Hz` `TYPE_PRESSURE` events shrank the 7-sample median filter to `1.4 s` and over-updated `KinematicAltitudeSlopeEkf` `5x` per `1 s` prediction; 1-Hz event-time bucketing and cyclic jitter variance inflation suppress jeans-pocket oscillations while preserving `DEFAULT_VAR_BARO = 0.25` and climb fidelity (`ATT-8881`, refining `REQ-FIL-016.2`, `REQ-FIL-020.2`, `REQ-FIL-023.3`, `REQ-TRK-057.1`).
- **Description**:
  - **REQ-FIL-026.1.1** (*1-Hz Event-Time Barometric Aggregation*): `AltitudeAndSlopeDevice_ATTFused` SHALL aggregate sub-second pressure samples into `1_000 ms` timestamp buckets via deterministic `timestampMs` boundaries before running `BarometricAltitudeFilter.filterSlewOnly()` (`medianWindowSize = 7`) and `1-Hz` `ekf.updateBarometer()`.
  - **REQ-FIL-026.1.2** (*Immediate First-Sample Init & Clean `shutDown()` Reset*): When `!ekf.isInitialized`, the very first `handlePressureMeasurement()` sample SHALL initialize `ekf` and publish `mAltitudeSensor` immediately, while `shutDown()` clears all pending bucket and filter state.
  - **REQ-FIL-026.2** (*Adaptive Cyclic Jitter Variance Scaling*): Preserving `DEFAULT_VAR_BARO = 0.25` and 2-state `p00 = varBaro`, `KinematicAltitudeSlopeEkf` SHALL detect short-term sign-reversing barometric jitter and adaptively inflate effective `varBaro` so `±1.2 m` pocket ripples keep flat `slopePercent` within `±2%` without lagging true monotonic climbs.
  - **REQ-FIL-026.3** (*Sibling Altimeter & Post-Workout Isolation*): Standalone pressure altimeter (`AltitudeFromPressureDevice`) and post-workout ERTS behavior SHALL remain unaffected by live 1-Hz pocket jitter scaling.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `5 Hz` `TYPE_PRESSURE` with `±1.2 m` cycling oscillations on flat terrain vs. steady `+0.83 m/s` climb vs. single initial sample, *When* processed, *Then* flat `SLOPE` stays within `±2%` (`0.0 m` phantom ascent), steady climb tracks full ascent, and sample 1 initializes immediately.

### REQ-FIL-036: ATT Fused Cold-Start Pinning Release, Unanchored Heading & ERTS Teleport Guard [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-036`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-004`, `SYSREQ-TRK-010`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `AttFusedColdStartHelper.kt`, `SpeedAndLocationDevice_ATTFused.kt` (`<= 1,485/1,500`), `SpeedAndLocationDevice.java`, `UnicycleOdometryEkf.kt`, `ExtendedRtsOdometrySmoother.kt`, `ErtsPostWorkoutRecomputer.kt` (`@JvmOverloads`)
- **Rationale**: Coarse `10–20 m` cold starts froze running telemetry for `23 s` on an unanchored `PI/2` heading and later produced `5.73 m/s` backward RTS catch-up spikes; directed progress pinning release, early chord seeding, and `dt_gnss`-normalized discontinuity decoupling eliminate both (`ATT-9158`, refining `REQ-FIL-023.1`, `REQ-FIL-017.1`/`.3`, `REQ-FIL-025`, `REQ-FIL-027.3`, `REQ-FIL-032.3`, `REQ-TRK-048.2`, `REQ-TRK-077`).
- **Description**:
  - **REQ-FIL-036.1.1** (*Unbypassable Indoor/Wheel/Rest Pinning Veto Hook*): `SpeedAndLocationDevice` SHALL evaluate `shouldReleaseColdStartStationaryPin(location)` (default `false` for GPS/GoogleFused) strictly after indoor check and before external wheel/accelerometer rest vetoes so indoor, wheel-zero, and rest vetoes stay unbypassable.
  - **REQ-FIL-036.1.2** (*Corroborated Directed-Motion Cold-Start Release*): `AttFusedColdStartHelper` SHALL release cold-start pinning under `10–20 m` accuracy only when `>= 2` consecutive non-stationary corroborated fixes exhibit net directed non-oscillating progress (`netDist >= 3.0 m`, straightness `>= 0.55`), releasing outdoor runs within `<= 5 s` while rejecting indoor multipath oscillation.
  - **REQ-FIL-036.2.1** (*Raw-Chord Cold-Start Heading & Velocity Decoupling*): While EKF heading is unanchored, `AttFusedColdStartHelper` SHALL seed heading once directed progression reaches `>= 4.0 m` (or corroborated moving GPS bearing `>= 1.0 m/s`), while `UnicycleOdometryEkf.updateGnssPosition()` decouples velocity gains (`k[2][0..1] = 0`) when requested or post-outage.
  - **REQ-FIL-036.2.2** (*Bounded Trusted Doppler Variance*): For trusted fixes (`0 < acc <= 20.0 m`), Doppler `speedVar` SHALL evaluate `((acc * 0.08)^2).coerceIn(0.25, 2.25)`, preserving distrust for `acc > 20.0 m`.
  - **REQ-FIL-036.3** (*ERTS `dt_gnss` Teleport Decoupling & Catch-Up Velocity Bound*): `ExtendedRtsOdometrySmoother` SHALL apply moving speed updates before GNSS position updates, pre-gate 1-tick non-wheel speed glitches without damping multi-second sprints, decouple `[0..1, 2]` covariance across `dt_gnss`-normalized teleports (`dt_gnss <= 5.0 s`, ignoring curved `45 s` tunnels), and cap backward velocity catch-up overshoot.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `9.2–18.9 m` outdoor running start vs. indoor multipath/wheel-zero/rest veto vs. post-pinning `9.34 m` teleport in ERTS, *When* processed, *Then* outdoor running releases in `<= 5 s` with aligned heading, vetoes hold `0.0 m/s`, and ERTS emits no `5.73 m/s` spike while preserving true sprints.

### REQ-FIL-037: Live EKF DEM Jump Gating, Coherent Variance & Joseph SPD Update [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-037`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-008`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `KinematicAltitudeSlopeEkf.kt`, `AltitudeAndSlopeDevice_ATTFused.kt` (`@JvmOverloads`, `@Synchronized`)
- **Rationale**: Over-confident `DEFAULT_VAR_DEM = 4.0 m²`, direct DEM-to-slope coupling with an active barometer, and missing baro-vs-DEM step gating inflated live ascent `2.7x` across SRTM cell jumps (`ATT-9156`, refining `REQ-FIL-016.1`/`.2`, `REQ-FIL-020.1`/`.2`, `REQ-FIL-022`, `REQ-FIL-023.2`/`.3`, `REQ-FIL-026`).
- **Description**:
  - **REQ-FIL-037.1** (*Coherent DEM/GPS Variances, Baro Slope Decoupling & Joseph SPD*): `KinematicAltitudeSlopeEkf` SHALL set `DEFAULT_VAR_DEM = 25.0 m²` and `DEFAULT_VAR_GPS = 64.0 m²`, decouple reference-to-slope gain (`k1Eff = 0.0`) whenever barometer or standstill is active (retaining slope learning for baro-free tracks), and use symmetric 3×3 Joseph SPD covariance updates.
  - **REQ-FIL-037.2** (*Post-Anchor Baro-vs-DEM Step Gating & Huber Inflation*): Strictly for post-anchor lower-precision references (`hasReferenceAnchor && enableStepGating && varRef > 1.0 && hasBarometerSample`), `KinematicAltitudeSlopeEkf` SHALL inflate `stepVarRef` quadratically when relative baro-vs-ref discrepancy exceeds `3.0 m`, advance reference trackers so persistent corrections converge on subsequent ticks, and apply quadratic Huber inflation (`reset()`/`setMode()` clearing all trackers) while letting high-precision calibration (`varRef <= 1.0 m²`) pass un-gated.
  - **REQ-FIL-037.3** (*Live Loop Ascent Accuracy & MSL Closure*): `AltitudeAndSlopeDevice_ATTFused` SHALL feed retuned DEM/GPS variances while preserving `REQ-FIL-020.1`/`.2` DEM precedence and `2.0 m` hysteresis so `13–21 m` DEM bounces add `0.0 m` phantom ascent/slope spikes.

**Acceptance Criteria (Given-When-Then)**:
• *Given* live 3-state fusion experiencing `13–21 m` 1–2 s DEM cell jumps (`440 -> 427 -> 440 m`), vs. persistent `453 -> 438 m` correction, vs. high-precision `varRef <= 1.0` calibration, *When* processed, *Then* bounces add `0.0 m` phantom ascent, persistent fixes converge cleanly, and calibrations apply immediately.

### REQ-FIL-038: Sensor Disconnect Filter Reset, Accumulator Preservation & Sparkline Stop (`ATT-8994`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-038`, `TST-CON-070`
- **System Requirement(s)**: Derived (SW-only) — Internal sensor deactivation, `ProxySensor` unbinding, and `FilterManager` disconnect teardown lifecycle fix (refining `REQ-TRK-055` and `REQ-FIL-013`)
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `MySensor.java`, `MyAccumulatorSensor.java`, `ProxySensor.java`, `FilterManager.kt`, `ANTHeartRateDevice.java`, `BTLEHeartRateDevice.java`, `PolarOnlineStreamingBridge.kt` (`0` edits to `BANALServiceRepository`/`SensorFieldView`/`DeviceManager`/`TrackerService`)
- **Rationale**: Disconnecting live HR/RR/IMU sensors left stale values cached in `FilterManager`, feeding frozen flat-lines into sparklines, while clearing accumulators risked wiping `STRIDES`/`DISTANCE` session totals (`ATT-8994`, refining `REQ-TRK-055`, `REQ-FIL-011`, `REQ-FIL-013`, `REQ-SEN-021`).
- **Description**:
  - **REQ-FIL-038.1** (*Lock-Free Deactivation & Silent Accumulator/`ProxySensor` Override*): `MySensor.deactivateSensor()` SHALL set `mActivated = false`, clear `mValue = null`, and notify listeners lock-free with `null`, whereas `MyAccumulatorSensor` and `ProxySensor` deactivate silently and `ProxySensor.setSourceSensor(null)` notifies `null` outside lock strictly for non-accumulator sources.
  - **REQ-FIL-038.2** (*Dynamic Sensor Deactivation Prior to Removal*): `ANTHeartRateDevice`, `BTLEHeartRateDevice`, and `PolarOnlineStreamingBridge` SHALL call `deactivateSensor()` before removing dynamic RR and IMU sensors across `unregisterSensors()` and `shutDown()`.
  - **REQ-FIL-038.3** (*`FilterManager` Disconnect Clearing & Accumulator Immunity*): `FilterManager` SHALL track accumulator-backed filters explicitly and clear non-accumulator live filters (`InstantaneousFilter`/`MovingAverageFilter`) to `null` (`"--"`) when pinned or `"Bester Sensor"` sources become inactive while preserving `AverageFilter`, `MaxValueFilter`, retained `ProxySensor` fallback (`REQ-TRK-055.1`), and session accumulators.
  - **REQ-FIL-038.4** (*Sparkline Flat-Line Termination*): Clearing disconnected live filters to `null` SHALL halt feeding stale values into `LiveSparklineBuffer` while allowing seamless rebind on reconnect.

**Acceptance Criteria (Given-When-Then)**:
• *Given* active live HR/RR/cadence filters alongside `AverageFilter`, `MaxValueFilter`, and `STRIDES`, *When* the peripheral disconnects and reconnects, *Then* live tiles clear to `"--"` and sparklines stop feeding while session totals stay intact and reconnect rebinds cleanly.

### REQ-FIL-040: Intra-Bucket Barometer Dispersion, 3-State Grace & Braking Slope (`ATT-9602`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-040`
- **System Requirement(s)**: `SYSREQ-TRK-008` — Refines live barometric pressure & EKF altitude/slope fusion (`REQ-FIL-026`, `REQ-FIL-022.3`, `REQ-FIL-033.1`, `REQ-FIL-037.2`).
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `BarometricBucketDispersion.kt`, `AltitudeAndSlopeDevice_ATTFused.kt`, `KinematicAltitudeSlopeEkf.kt`, `ExtendedRtsAltitudeSlopeSmoother.kt`
- **Localization Parity**: `N/A - no UI strings`
- **Rationale**: Asymmetric `~0.92 Hz` jeans-pocket compression bias evaded sign-reversal jitter detection, row `0..1` published uncalibrated `1013.25 hPa` ISA altitude before DEM lock, and ERTS flat braking dropped to `-11%` (`ATT-9602`).
- **Description**:
  - **REQ-FIL-040.1.1** (*Calm-Pocket Pass-Through Dispersion Check*): `BarometricBucketDispersion` SHALL evaluate intra-bucket spread against `physicalSpan = max(2.5, 0.20 * max(0.0, speedMps))`, returning `dispersionVarM2 = 0.0` and the exact 1-Hz bucket median with zero added lag whenever `excessSpread == 0.0`.
  - **REQ-FIL-040.1.2** (*Pocket-Compression Variance Inflation & IQ-Trimmed Mean*): When `excessSpread > 0.0`, `BarometricBucketDispersion` SHALL inflate `dispersionVarM2` (`min(2500.0, 2.0 * excessSpread^2)`) with `0.65` recovery decay, emit the rolling `3_000 ms` interquartile trimmed mean (`<= 128` samples), tighten base filter slew (`speedMps = 0.0`), and feed `effectiveRBaro + dispersionVarM2` to EKF.
  - **REQ-FIL-040.2** (*Corrupted-Barometer DEM Step-Gate Protection*): `KinematicAltitudeSlopeEkf` SHALL apply baro-vs-ref step gating and DEM-to-slope decoupling (`k1Eff = 0`) only while `lastBaroVarM2 <= 16.0 m²`, clearing `lastRefBaroAltM` while untrusted so pocket waves cannot veto flat DEM anchoring.
  - **REQ-FIL-040.3** (*3-State Startup Calibration Grace Guard*): In 3-state unanchored mode (`ekf.is3StateMode && !ekf.hasReferenceAnchor`), `AltitudeAndSlopeDevice_ATTFused` SHALL defer telemetry emission for up to `5_000 ms` (`ekf.isInitialized = true` immediately on sample 1), emitting calibrated altitude immediately when DEM/GPS arrives or falling back seamlessly after `5 s` without delaying 2-state or `reanchorOnResume()`.
  - **REQ-FIL-040.4** (*ERTS Low-Speed Braking Slope Stability*): Preserving `LOW_SPEED_SLOPE_THRESHOLD_MPS = 1.2` (`TST-FIL-033.1`), `ExtendedRtsAltitudeSlopeSmoother` SHALL detect deceleration (`dv/dt <= -0.25 m/s²` with `4.0 s` hold `< 2.5 m/s`), inflate `effectiveVarBaro`, and scale low-speed braking slope updates smoothly by `(speedMps / 2.5)^2` so flat braking avoids `-11%` plunges while downhill braking stays accurate.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `~13 Hz` pocket pressure compression vs. calm `8–12%` climb vs. `+35 m` startup QNH with DEM at `t = 2 s` vs. flat braking (`5.5 -> 0.6 m/s`), *When* processed, *Then* flat pocket altitude stays within `<= 2.0 m`, calm climb has zero added lag, `t = 0..1` emits no startup cliff, and ERTS braking stays within `|SLOPE| <= 4%`.

### REQ-FIL-041: Stationary Rejected-GNSS Zero-Speed & Post-Pause Spike Bounding (`ATT-9601`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-041`
- **System Requirement(s)**: `SYSREQ-TRK-010` — Refines smartphone fused odometry speed publication and post-pause position-velocity decoupling (`REQ-FIL-023.1`, `REQ-FIL-036.2`, `REQ-TRK-056.2`).
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `SpeedAndLocationDevice.java`, `UnicycleOdometryEkf.kt`, `SpeedAndLocationDevice_ATTFused.kt` (`SpeedAndLocationDevice_ATTFused <= 1,500`, `this -> ekf` lock ordering, `MIN_DOPPLER_SPEED_MPS = 3.0`, `ZUPT_SPEED_VARIANCE = 2.0`, `MAX_GNSS_ACCURACY_METERS = 20.0`)
- **Localization Parity**: `N/A - no UI strings`
- **Rationale**: Rejecting coarse indoor GNSS fixes (`acc > 20 m`) without publishing `0.0 m/s` froze stale speed until the 10 s watchdog, while un-decoupled post-pause `P[pos, v]` and `SpeedAndLocationDevice`'s `calcSpeed` override spiked post-stop resume speed to `39.1 km/h` (`ATT-9601`).
- **Description**:
  - **REQ-FIL-041.1** (*Immediate Stationary Zero-Speed Publication*): On rejected non-accepted fixes where `isStationary || fusedSpeed <= SPEED_ZERO_THRESHOLD`, `SpeedAndLocationDevice_ATTFused` SHALL invoke `SpeedAndLocationDevice.publishStationaryZeroSpeed()` outside `ekf` locks to cancel decay, publish `0.0 m/s` and `null` pace immediately, and leave coordinates and distance unchanged (`+0.0 m`).
  - **REQ-FIL-041.2** (*Post-Pause Position-Velocity Decoupling*): Executing ZUPT, receiving a stationary fix, or crossing a `>= 5_000 ms` GNSS gap SHALL arm `postPauseDecoupleRemainingFixes = 3` in `UnicycleOdometryEkf`, zeroing `k[2][0..1]` and `[pos, v]` cross-covariances across the next `3` accepted moving GNSS fixes without throttling `updateSpeed()`.
  - **REQ-FIL-041.3** (*Fused-Speed Trust Hook & Sibling Preservation*): `SpeedAndLocationDevice_ATTFused` SHALL override `trustsFusedLocationSpeed() = true` so EKF-fused positive speed is preserved across post-pause coordinate snaps while keeping `REQ-TRK-056.2` (`false`) untouched for `GPS` and `GoogleFused`.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `1.54 m/s` entering an indoor `acc = 45.9 m` `STATIONARY` stop vs. resuming after a `159 s` stop with a `+19.1 m` snap at `3.51 m/s` Doppler, *When* evaluated, *Then* indoor entry publishes `0.0 m/s` immediately (`+0.0 m` distance) and post-stop resume stays within `<= 1.5 m/s` of `3.51 m/s` (no `39 km/h` spike).

### REQ-FIL-042: Unified Monotonic `elapsedRealtime` Clock Domain in ATT Fused (`ATT-9600`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-042`
- **System Requirement(s)**: `SYSREQ-TRK-010` — Refines smartphone IMU kinematics, carriage classification & fused odometry clock-domain coherence (`REQ-FIL-028.1`/`.3`, `REQ-FIL-029.3`, `REQ-FIL-031.1`).
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `AttFusedTimestampNormalizer.kt`, `SpeedAndLocationDevice_ATTFused.kt` (`<= 1,500`), `PhoneCarriageClassifier.kt`, `UnicycleOdometryEkf.kt`
- **Localization Parity**: `N/A - no UI strings`
- **Rationale**: Mixing GPS `location.time` (`~2.18 s` behind wall clock) with `System.currentTimeMillis()` IMU callbacks created backward sawtooths that bypassed `dismountHysteresisMs = 2.0 s`; unifying all internal fusion onto monotonic `elapsedRealtime` eliminates clock-domain chatter (`ATT-9600`).
- **Description**:
  - **REQ-FIL-042.1** (*Unified `elapsedRealtime` Internal Clock & UTC External Boundaries*): `SpeedAndLocationDevice_ATTFused` SHALL map all internal EKF, carriage, sport, cold-start, cadence, and wheel-freshness timestamps onto monotonic `elapsedRealtime` ms (`location.elapsedRealtimeNanos / 1_000_000L` with broken-HAL guard and test-input compatibility) while emitting UTC wall-clock timestamps on external multisport anchors and raw sidecar rows.
  - **REQ-FIL-042.2** (*Cross-Device HAL `SensorEvent` & Wheel Normalization*): `AttFusedTimestampNormalizer` SHALL pass `CLOCK_BOOTTIME` events (`|sensorMs - elapsedMs| <= 5_000 ms`) unmodified, dynamically offset-align divergent `uptimeMillis`/epoch-ns HALs and wall-clock wheel callbacks onto `elapsedRealtime`, and degrade safely to `currentTimeMillis()` when `SystemClock` is unmocked.
  - **REQ-FIL-042.3** (*Out-of-Order Monotonic Classifier & EKF Guards*): `PhoneCarriageClassifier` SHALL clamp evaluation `effectiveNowMs >= lastEventTimestampMs` and guard out-of-order GNSS speeds, while `UnicycleOdometryEkf.currentTimestampMs` stays monotonically non-decreasing.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `location.time` lagging wall clock by `2.18 s` alongside `50 Hz` IMU or divergent `uptimeMillis` HAL timestamps, *When* processed concurrently, *Then* zero backward sawtooths occur and full `2.0 s`/`4.0 s` dwell hysteresis holds with zero `4 <-> 1` chatter.

### REQ-FIL-048: Datum-Invariant 3-State Altitude EKF (`k2 = -k0`) & Walking ERTS Slope (`ATT-9693`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-048`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-008`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `KinematicAltitudeSlopeEkf.kt`, `ExtendedRtsAltitudeSlopeSmoother.kt`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Persistent `+10..14 m` urban SRTM DEM plateaus pulled `altitude` faster than `baroBias`, projecting contradictory `-7..-25%` slope in `updateBarometer()`, while unseeded `x[2]` and unregularized `1.2–1.6 m/s` walking `q_g` distorted ERTS (`ATT-9693`, refining `REQ-FIL-016`, `REQ-FIL-017`, `REQ-FIL-023`, `REQ-FIL-033`, `REQ-FIL-037`, `REQ-FIL-040`).
- **Description**:
  - **REQ-FIL-048.1** (*Datum-Invariant 3-State Coupling & Baro Joseph SPD*): When `is3StateMode && baroTrusted` (`varBaro <= 16.0 m²`), `KinematicAltitudeSlopeEkf.updateReferenceAltitude()` SHALL decouple `k1Eff = 0.0`, quadratically blend `k2` toward `-k0` above `1.5 m` innovation so `altitude + baroBias` cancels plateau offsets without slope artifacts, and use exact 3×3 Joseph SPD covariance updates on barometer ingestion.
  - **REQ-FIL-048.2** (*ERTS Initial/Delayed QNH Seeding & Walking `q_g` Regularization*): `ExtendedRtsAltitudeSlopeSmoother` SHALL seed initial `x[2]` (`rawAltitudeM - initialAlt`), absorb initial delayed QNH offsets (`> 100 m`) unclipped, enforce `k2 = -k0` + `BARO_EQUIPPED_VAR_DEM = 16.0` + post-anchor DEM-jump step gating when baro is present (keeping `DEFAULT_VAR_DEM = 4.0` when baro-free), and scale walking-speed `qgVal` across `[0.3, 2.8] m/s` without altering `lowSpeedSlopeGainFactor`.
  - **REQ-FIL-048.3** (*Cross-Terrain Grade Fidelity*): Both live EKF and offline ERTS SHALL suppress flat-city walking slope spikes and urban DEM tug-of-war while converging cleanly on `~+12%` hiking climbs (`1.2 m/s`) and `~-10%` cycling descents (`12 m/s`) with or without a barometer.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `+10..14 m` 7-min urban DEM plateau, flat city walks with QNH offsets, and sustained `+12%` climb / `-10%` descent, *When* processed by live EKF and ERTS, *Then* live plateau slope stays within `[-3%, +3%]`, ERTS walks avoid `-35%` saturation, and climbs/descents track accurately.

### REQ-FIL-051: Proximity- & Accuracy-Gated KnownLocation Barometer Calibration (`ATT-9753`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-051`
- **System Requirement(s)**: `SYSREQ-TRK-008`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `KnownLocationCalibrationPolicy.kt`, `BANALServiceRepository.kt` (`StateFlow<Double?>`, `<= 1,500`), `TrackingTabsViewModel.kt`, `AltitudeFromPressureDevice.java` (`@Synchronized`, `<= 1,500`)
- **Rationale**: Grazing the outer `200–300 m` naming rim of Known Locations distorted barometric altitude by up to `+30.2 m`; tightening auto-calibration eligibility to `<= 30 m` center proximity, `<= 15 m` GNSS accuracy, DEM consistency (for unlocked sites), and mid-workout drift bounds stops false rim ramps while keeping `200–300 m` naming geofences intact (`ATT-9753`, refining `REQ-UI-199` and `REQ-CON-017`).
- **Description**:
  - **REQ-FIL-051.1** (*Pure Calibration Eligibility Policy*): `KnownLocationCalibrationPolicy` SHALL approve automatic KnownLocation calibration strictly when `distanceMeters <= min(radius, 30.0)`, GNSS `accuracyMeters in (0.0, 15.0]`, reference altitude lies in `(-500, 9000) m`, unlocked non-manual sites satisfy `|refAlt - localDem| <= 15.0 m`, and already-calibrated mid-workout recalibrations stay within `min(30.0, 10.0 + 15.0 * elapsedHours) m`.
  - **REQ-FIL-051.2.1** (*Cockpit ViewModel Accuracy Combining & Standby Recognition*): `BANALServiceRepository` SHALL expose live `SensorType.ACCURACY` so `TrackingTabsViewModel` preserves `200–300 m` geofence recognition while dispatching auto-calibration strictly upon `KnownLocationCalibrationPolicy` approval (showing recognized-uncalibrated standby state on rim passes).
  - **REQ-FIL-051.2.2** (*Serialized Altimeter Init Pre-Gating & Stale DEM Guard*): `AltitudeFromPressureDevice.initPressureSensor()` SHALL gate GNSS accuracy in memory before querying SQLite or latching initialization, fall back to read-only DEM baseline on rim rejection, and skip stale async DEM updates once `mIsCalibrated == true`.
  - **REQ-FIL-051.3** (*Known-Location Center vs. Rim Pass Immunity*): Replaying hill-side rim grazes (`~198–295 m`) SHALL emit zero auto-calibrations while starting within `<= 30 m` (`acc <= 15 m`) calibrates once accurately.
  - **REQ-FIL-051.4** (*Manual Calibration & Naming Geofence Preservation*): Manual user `calibrateAltitude()`, `0.5 m` idempotency (`REQ-CON-017`), silent `reanchorSilently` (`REQ-STB-025.3`), and `KnownLocationsDatabaseManager` naming/clustering SHALL remain intact.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `radius = 200 m` (`DEM = 435 m`, site `452 m`) passed at `198.5 m` vs. center `2.8 m` as accuracy improves `25 m -> 5 m`, *When* evaluated, *Then* rim pass fires `0` calibrations while center pass calibrates cleanly once accuracy reaches `5 m`.

### REQ-FIL-054: Live EKF Physical DEM Jump Gating, Chatter Memory & Trimmed Variance (`ATT-9749`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-054`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-008`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `BarometricBucketDispersion.kt`, `KinematicAltitudeSlopeEkf.kt`, `AltitudeAndSlopeDevice_ATTFused.kt` (`@JvmOverloads`, `<= 1,500`)
- **Rationale**: `2.8 Hz` waist-belt running swings pushed raw single-sample dispersion above `16.0 m²` even though the 3-s IQ-trimmed mean was clean (`0.49 m/s`), wrongly disabling DEM jump gating and inflating ascent `> 2x` across `86` SRTM tile jumps (`ATT-9749`, refining `REQ-FIL-016`, `REQ-FIL-037`, `REQ-FIL-040`, `REQ-FIL-048`).
- **Description**:
  - **REQ-FIL-054.1.1** (*Baro-Independent Physical DEM Self-Step & Chatter Memory*): `KinematicAltitudeSlopeEkf` SHALL track travel distance since the prior reference fix, apply physical bound `3.0 + MAX_PHYSICAL_SLOPE * distSinceLastRefM` on post-anchor DEM jumps (`enableStepGating && !isAccuracyUpgrade`), and sustain decaying `demChatterVarM2` once repeated jumps reach `demJumpScore >= 1.3`, resetting trackers on accuracy upgrades, calibrations, and resets.
  - **REQ-FIL-054.1.2** (*Unified Barometer-Present DEM Slope Decoupling*): `KinematicAltitudeSlopeEkf.updateReferenceAltitude()` SHALL decouple `k1Eff = 0.0` and blend datum-invariant `k2` toward `-k0` whenever `hasBarometerSample && lastBaroVarM2 <= 100.0 m²` using 3×3 Joseph SPD updates, keeping DEM-only slope estimation intact when baro is absent or severely wave-corrupted (`> 100 m²`).
  - **REQ-FIL-054.2** (*Trimmed-Mean EKF Dispersion Scaling*): `BarometricBucketDispersion.ekfEffectiveDispersionVarM2` SHALL scale raw dispersion by `0.15` for EKF weighting (keeping waist-belt running trusted `<= 16 m²` while keeping `70–88 m` pocket waves heavily down-weighted) so sustained `10–30 m` offsets converge cleanly within `< 3.0 m`.
  - **REQ-FIL-054.3** (*Rough-DEM Loop Ascent & Closure Fidelity*): On multi-jump rough-DEM running loops, live cumulative ascent/descent SHALL stay within `±20%` of route gain without `+29–31%` DEM-chatter spikes and close within `< 3.0 m`.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `86` DEM tile jumps (`>= 5 m`, up to `21 m`) with waist-belt running barometer swings vs. `10–30 m` weather offset vs. `70–88 m` pocket waves, *When* processed, *Then* rough-DEM ascent stays within `56..84 m` (`~70 m` true), weather offsets converge `< 3 m`, and flat DEM stays protected under severe pocket waves.

### REQ-FIL-058: Defer GPS Reference Altitude Fallback During Startup DEM Grace Window in `AltitudeAndSlopeDevice_ATTFused` (`ATT-9785`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-058`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-008`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `AltitudeAndSlopeDevice_ATTFused.kt` (`<= 1,500` LoC, `@Synchronized` thread safety, unchanged public ABI)
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Prevents cold GPS (`444.03 m`) arriving `1–3 s` before SRTM DEM (`438.0 m`) from anchoring the EKF prematurely and bypassing `STARTUP_REFERENCE_GRACE_MS` (`5 s`), while guarding `demSensor.lastUpdateTimestamp > 0L` so unpopulated `0L` DEM sensors do not starve fallback (`ATT-9785`).
- **Description**:
  1. *Startup DEM Grace Deferral of GPS Fallback (`REQ-FIL-058.1`)*: `AltitudeAndSlopeDevice_ATTFused` SHALL record `mStartupGraceStartTimestampMs` (from `mFirstBaroTimestampMs` or monotonic `nowMs`, cleared in `shutDown()`) and defer GPS reference ingestion in `checkReferenceAltitudeFromSensors(nowMs)` while `isEffectiveDem` is enabled, the EKF lacks a reference anchor, `mLastDemUpdateTimestampMs == 0L`, and elapsed grace lies in `[0, STARTUP_REFERENCE_GRACE_MS)` (`5_000L`), leaving `mLastGpsUpdateTimestampMs` unadvanced.
  2. *Post-Grace Fallback, Unpopulated-DEM Guard & Resume Parity (`REQ-FIL-058.2`)*: `checkReferenceAltitudeFromSensors()` SHALL require `demSensor.lastUpdateTimestamp > 0L` within `DEM_STALENESS_THRESHOLD_MS` and ingest eligible cached GPS reference altitudes (`lastUpdateTimestamp > mLastGpsUpdateTimestampMs`) immediately once `STARTUP_REFERENCE_GRACE_MS` elapses without DEM, when `isEffectiveDem == false`, or after `reanchorOnResume()`.
  3. *Startup & Mid-Workout Non-Regression Contract (`REQ-FIL-058.3`)*: `AltitudeAndSlopeDevice_ATTFused` SHALL preserve GPS-only immediate anchoring (`testFinding4`), DEM precedence (`tstFil020_1`), offline `>= 5 s` fallback (`tstFil040_3`), `reanchorOnResume()` (`tstStb025_3`), mid-workout `> 15 s` stale-DEM fallback, and thread-safe altitude publication parity.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* `isEffectiveDem == true` & `isEffectiveGps == true`, cold GPS (`444.03 m`) at `t = 2 s` and DEM (`438.0 m`) at `t = 4 s`, *When* `calculateMetrics()` runs, *Then* GPS is deferred during grace, DEM anchors first at `438.0 m`, and phantom startup descent is `0.0 m`.
  - *Given* no DEM arrives within `5 s` (including unpopulated `demSensor.lastUpdateTimestamp == 0L`), *When* `t >= 5 s`, *Then* cached GPS anchors immediately without deadlock; when `isEffectiveDem == false`, GPS anchors immediately at `t = 2 s`.

---

### REQ-FIL-063: Prevent Unanchored Raw ISA Altitude Publication After Pre-Start Wait & Anchor Before Baro Publish (`ATT-9854`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-063`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-008`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `AltitudeAndSlopeDevice_ATTFused.kt` (`<= 1,500` LoC, `<= 630` target, `@Synchronized` monitor safety)
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Prevents `handlePressureMeasurement()` from burning `STARTUP_REFERENCE_GRACE_MS` or publishing raw ISA barometric altitude during pre-tracking `READY` waits, while ensuring populated DEM/GPS references anchor before baro output (`ATT-9854`).
- **Description**:
  1. *Tracking-Gated Grace Clock & Unanchored 3-State Suppression (`REQ-FIL-063.1`)*: `AltitudeAndSlopeDevice_ATTFused` SHALL seed `mFirstBaroTimestampMs` and `mStartupGraceStartTimestampMs` strictly while `TrainingApplication.isTracking()` is `true` and defer unanchored 3-State altitude emission (`ekf.is3StateMode && !ekf.hasReferenceAnchor`) whenever `!TrainingApplication.isTracking()` or within `STARTUP_REFERENCE_GRACE_MS = 5_000L`.
  2. *Pre-Publication Reference Consumption (`REQ-FIL-063.2`)*: Inside `ingestFilteredBaroAltitude()`, when operating in unanchored 3-State mode, `AltitudeAndSlopeDevice_ATTFused` SHALL invoke `checkReferenceAltitudeFromSensors(timestampMs, maxRefTimestampMs = timestampMs)` after `ekf.updateBarometer()` and before `publishAltitudeAndMetrics()` so already-populated DEM/GPS references anchor before emission.
  3. *2-State, Offline Fallback & Lifecycle Parity (`REQ-FIL-063.3`)*: In 2-State barometer-only mode (`!isEffectiveDem && !isEffectiveGps`), after `reanchorOnResume()`, and during active-tracking `>= 5 s` offline fallback, `AltitudeAndSlopeDevice_ATTFused` SHALL publish barometric altitude cleanly while preserving `REQ-FIL-058` GPS deferral and thread-safe altitude access.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* 3-State mode in pre-tracking `READY` receiving raw ISA pressure (`312.94 m`) for `> 10 s` with no DEM/GPS, *When* DEM (`438.0 m`) arrives before or at `t = 2 s` after tracking starts, *Then* `mAltitudeSensor` never emits `312.94 m`, publishes `438.0 m` on anchor, and produces `0.0 m` phantom cliff.
  - *Given* 2-State barometer-only mode, *When* pressure events arrive before or during tracking, *Then* barometric altitude publishes immediately with zero regression.

---

### REQ-FIL-064: Modular 3D Horizontal & Vertical Fusion Controllers, Unified `AttFusedDevice` Facade, Direct Baro/DEM Access & Independent Master Toggles (`ATT-9859`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-064`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-008`, `SYSREQ-TRK-010`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `AttFusedHorizontalController.kt` (`<= 780` LoC), `AttFusedCadenceController.kt` (`<= 300` LoC), `AttFusedVerticalController.kt` (`<= 550` LoC), `AttFusedDemResolver.kt` (`<= 180` LoC), `AttFusedDevice.kt` (`<= 480` LoC), `SpeedAndLocationDevice_ATTFused.kt` (`<= 420` LoC), `AltitudeAndSlopeDevice_ATTFused.kt` (`<= 260` LoC), `AttFusedPreferences.kt` (`<= 140` LoC), `AttFusedAltitudePreferences.kt` (`<= 190` LoC), `SpeedAndLocationDevice.java`; `@Volatile` snapshots and 3-level lock ordering `AttFusedDevice -> Horizontal -> Vertical`.
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Eliminates dual `Sensor.TYPE_PRESSURE` listeners, decouples horizontal/vertical fusion from 3-step cross-device `MySensorManager` indirection, and gives users independent horizontal vs. vertical ATT Fused master switches (`ATT-9859`).
- **Description**:
  1. *Modular 3D Controllers & Legacy Shim Delegation (`REQ-FIL-064.1`)*: `AttFusedHorizontalController`, `AttFusedCadenceController`, and `AttFusedVerticalController` SHALL encapsulate horizontal EKF/carriage/sport/multisport fusion, IMU cadence lifecycle, and vertical EKF/baro/causal reference anchoring (`STARTUP_REFERENCE_GRACE_MS = 5_000L`, `STANDSTILL_SLOPE_CLEAR_DELAY_MS = 10_000L`, `2.0 m` hysteresis, resume re-anchoring) behind non-blocking snapshots while legacy `SpeedAndLocationDevice_ATTFused` and `AltitudeAndSlopeDevice_ATTFused` delegate with preserved APIs and contracts.
  2. *Unified `AttFusedDevice` 3D Facade, Single Barometer Listener & Lock Hierarchy (`REQ-FIL-064.2`)*: `AttFusedDevice` (`managesOwnAltitudeSensor() = true`, preventing base `SpeedAndLocationDevice` sensor leakage) SHALL register at most one `Sensor.TYPE_PRESSURE` listener to drive both horizontal and vertical controllers directly in-process under unidirectional lock ordering (`AttFusedDevice -> Horizontal -> Vertical`, with zero reverse callbacks or blocking shutdown waits).
  3. *Direct Barometer/DEM Access & Independent Master Toggles (`REQ-FIL-064.3`)*: `AttFusedPreferences`, `AttFusedAltitudePreferences`, and `AttFusedDemResolver` SHALL persist independent horizontal/vertical master switches (`true` default), expose pairing-free hardware/DEM availability without `Devices.db` pairing rows, resolve background DEM queries with Null-Island and shutdown guards, and register horizontal vs. vertical channels independently.
  4. *Legacy Parity & Dual-Registration Equivalence (`REQ-FIL-064.4`)*: `AttFusedDevice` SHALL produce identical filtered horizontal and vertical outputs to the legacy split shims when both axes are enabled and preserve legacy `Devices.db` pairing, broadcast receivers, and `SpeedAndLocationDevice` fallback contracts unchanged.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* `AttFusedDevice` with both master switches enabled, *When* barometer, IMU, and GNSS streams are replayed, *Then* only one `TYPE_PRESSURE` listener is active and filtered outputs match legacy parity.
  - *Given* `isPositionFusionEnabled = false` and `isAltitudeFusionEnabled = true`, *When* `AttFusedDevice` registers sensors, *Then* zero horizontal location/speed/cadence sensors are registered while `ALTITUDE`/`SLOPE`/`VERTICAL_SPEED` remain active and paired DEM/GPS/baro work without legacy pairings.

---

### REQ-FIL-065: Single `DeviceType.ATT_FUSED`, `Devices.db` v17 Migration, Cross-DB ID Remap & `DeviceManager` Cutover (`ATT-9860`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-065`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-008`, `SYSREQ-TRK-010`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `DeviceType.java`, `MySensorManager.java`, `DevicesDatabaseMigrationV17Helper.kt` (`<= 300` LoC, SQLite transactions), `DevicesDatabaseManager.java` (`<= 1,662` LoC), `DeviceManager.java` (`<= 1,695` LoC), `BANALService.java`, `AttFusedDevice.kt`, `Manufacturer.java`, `DeviceData.kt`, `DeviceDataRepository.kt`, `RawDeviceDataProvider.kt`, `DeviceFilterCriteria.kt`, `DevicesTabbedViewModel.kt`, `EditDeviceDialog.kt`, `EditDeviceViewModel.kt`, `AttFusedDeviceSections.kt` (`@Deprecated` legacy `DeviceType` constants, `@Volatile mAttFusedDevice`).
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Consolidates legacy dual `SPEED_AND_LOCATION_ATT_FUSED` / `ALTITUDE_AND_SLOPE_ATT_FUSED` `Devices.db` rows and dual `DeviceManager` drivers into canonical `DeviceType.ATT_FUSED` with atomic v16->v17 migration, cross-DB ID remapping, and permission-free barometer initialization (`ATT-9860`).
- **Description**:
  1. *Canonical `DeviceType.ATT_FUSED`, Alias Deserialization & `MySensorManager` Precedence (`REQ-FIL-065.1`)*: `DeviceType`, `Manufacturer`, `DeviceData`, and `MySensorManager` SHALL introduce canonical `ATT_FUSED` (deprecating legacy `SPEED_AND_LOCATION_ATT_FUSED` and `ALTITUDE_AND_SLOPE_ATT_FUSED`), normalize legacy names across all 6 deserialization sites, preserve `CALORIES`/`BIKE_POWER` exclusions, and rank `ATT_FUSED` first among smartphones across all 6 sensor priority arrays.
  2. *`Devices.db` v16 -> v17 Atomic Migration, Cross-DB ID Remap & Backup Restore Compatibility (`REQ-FIL-065.2`)*: `DevicesDbHelper` (`DB_VERSION = 17` with matching `DatabaseSchemaRegistry` parity) and `DevicesDatabaseMigrationV17Helper` SHALL seed a single `ATT_FUSED` row on fresh creation, idempotently merge legacy rows preserving pairing intent and custom renames (carrying partial-pairing switches into `AttFusedPreferences` strictly on legacy migration), and remap cross-DB IDs across views, active devices, and equipment tables including `.attbackup` restores.
  3. *Single `AttFusedDevice` Lifecycle Cutover & Permission-Free Baro Startup (`REQ-FIL-065.3`)*: `AttFusedDevice` (`DeviceType.ATT_FUSED`) and `DeviceManager` (`mAttFusedDevice`) SHALL initialize unified `ATT_FUSED` sensing whenever location permission is granted OR barometer hardware is present, running vertical-only sensing when location permission is absent.
  4. *Legacy Query & UI Continuity Contract (`REQ-FIL-065.4`)*: `DevicesDatabaseManager` and `DeviceDataRepository` SHALL expose `getAttFusedDeviceId()` with canonical fallback in `getSmartphoneDeviceId(DeviceType)`, preserving existing views, active-device trackers, and pairing workflows during interim cutover.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a `Devices.db` v16 fixture with one or both legacy ATT-Fused rows (including custom renames and linked `ActiveDevices.db`/`Equipment.db`/`FlexibleGenericView.db` rows), *When* upgraded to v17 or restored from `.attbackup`, *Then* exactly one `ATT_FUSED` row exists, `PAIRED` and master toggles reflect legacy intent, and cross-DB IDs resolve to `survivingId`.
  - *Given* barometer hardware present without location permission, *When* `DeviceManager` initializes `ATT_FUSED`, *Then* vertical barometric sensing starts cleanly without location exceptions.

---

### REQ-FIL-066: Unified `ATT-Fused` Devices Card & Two-Section `EditDeviceDialog` Configuration UI (`ATT-9861`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-066`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-008`, `SYSREQ-TRK-010`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ic_att_fused.xml`, `DeviceData.kt`, `DeviceItem.kt`, `UIHelper.java`, `AttFusedPreferences.kt`, `EditDeviceViewModel.kt`, `AttFusedUnifiedConfigSection.kt`, `AttFusedDeviceSections.kt`, `EditDeviceDialog.kt` (`<= 1,500` LoC), `values*/strings_devices.xml`
- **Localization Parity**: `100% 9-language parity verified`
- **Rationale**: Replaces the split `SPEED_AND_LOCATION_ATT_FUSED` and `ALTITUDE_AND_SLOPE_ATT_FUSED` cards with one cohesive `"ATT Fused"` card and two-axis Material 3 configuration sheet (`ATT-9861`).
- **Description**:
  1. *Single `ATT-Fused` Smartphone Device Card (`REQ-FIL-066.1`)*: The *Devices → Smartphone* list SHALL display strictly one `DeviceType.ATT_FUSED` card with manufacturer `"a Training Tracker"`, icon `R.drawable.ic_att_fused`, and a localized `DeviceUiData.capabilitySubtitle` summarizing enabled axes (`"Position, Speed, Altitude & Slope"`, `"Position & Speed"`, `"Altitude & Slope"`, or `"Fusion disabled"`), refreshing immediately on save.
  2. *Unified Two-Section `EditDeviceDialog` with Master Toggle Cascade (`REQ-FIL-066.2`)*: Editing `DeviceType.ATT_FUSED` SHALL display a unified 3D overview card, two Material 3 `OutlinedCard` sections (**Position & Speed Fusion** with master + GNSS/Wheel/Gyro/Auto-Calibration toggles; **Altitude & Slope Fusion** with master + Barometer/DEM/GPS-Altitude/Speed-Coupling toggles), and `PostWorkoutErtsSmoothingSection`, dimming and disabling child toggles when their section master toggle is off.
  3. *Direct Hardware/Permission Guards & Atomic Save (`REQ-FIL-066.3`)*: Altitude & Slope child toggles SHALL evaluate direct hardware/permission/DEM availability without requiring legacy virtual-device pairings while `EditDeviceViewModel` stages all switches across rotation, discards changes on Cancel, and commits atomically on Save to refresh card subtitles.
  4. *9-Locale UI Layout & Theme Parity (`REQ-FIL-066.4`)*: All unified ATT-Fused labels, capability subtitles, and configuration rows SHALL satisfy 100% 9-locale translation parity without mid-word wrapping or switch overlap up to `130%` font scale across Light, Dark, and AMOLED themes.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* the *Devices → Smartphone* list, *When* rendered, *Then* exactly one `"ATT Fused"` card appears showing the live axis capability subtitle matching `AttFusedPreferences` / `AttFusedAltitudePreferences`.
  - *Given* a user toggles switches inside `EditDeviceDialog` for `ATT_FUSED`, *When* Cancel is tapped, *Then* zero preference writes occur; *When* Save is tapped, *Then* all toggles persist atomically and the card subtitle updates immediately.

---

### REQ-FIL-069: GNSS-Epoch-Aligned Exact Interval World Yaw-Rate Integration & Zero-Aliasing ERTS Corner Fidelity (`ATT-9954`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-069`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-010`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `AttFusedCarriageCoordinator.kt` (`<= 425` LoC), `AttFusedHorizontalController.kt`, `PhoneCarriageMode.kt`, `ExtendedRtsOdometrySmoother.kt`; pre-allocated primitive `DoubleArray(512)` yaw-rate ring under `yawRateLock` outside `ekf` monitor.
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Eliminates 0.25-s handlebar gyro aliasing and decoupled `Sensor.TYPE_GYROSCOPE` vs. GNSS epoch jitter that caused premature 90° corner cutting during live fusion and ERTS post-workout smoothing (`ATT-9954`).
- **Description**:
  1. *Nyquist Anti-Aliasing Floor & Zero-Allocation `512`-Slot Accumulator (`REQ-FIL-069.1`)*: `PhoneCarriageMode.BIKE_HANDLEBAR.profile.yawWindowSec` SHALL enforce a `1.0` s window (`>= 1.0 s` across all 9 carriage modes) backed by a pre-allocated `512`-slot circular yaw-rate accumulator (`DoubleArray(512)` supporting `<= 250 Hz` OEM rates over `2.0 s`) with head-eviction overflow handling and finiteness clamping.
  2. *Skew-Safe GNSS-Epoch Latching & Outage Fallback (`REQ-FIL-069.2`)*: After each anchored GNSS step (`>= 0.05 s`), `AttFusedHorizontalController` and `AttFusedCarriageCoordinator` SHALL latch interval-integrated `WORLD_YAW_RATE_radps` cleanly without resetting brief dropouts (`< 1500 ms`), falling back to `1.0 s` bucket emissions during `>= 1500 ms` outages while preserving sample-1 `0.1 rad/s` telemetry semantics.
  3. *ERTS Transition Alignment & 90° Corner Fidelity (`REQ-FIL-069.3`)*: `ExtendedRtsOdometrySmoother.smoothContiguousSegment()` SHALL align `yawRate[i]` over `(t_{i-1}, t_i]` against GNSS-latched `WORLD_YAW_RATE_radps`, keeping synthetic 90° corners under handlebar wobble within `< 2°` recovered turn angle with zero `> 10 m` overshoot and improving archived capture `2026-11-30_060403` corner fidelity.
  4. *Legacy Carriage & Concurrency Compatibility (`REQ-FIL-069.4`)*: Horizontal fusion SHALL preserve `REQ-FIL-027.2` sample-1 `0.1 rad/s` emission, `REQ-FIL-028.3` `BIKE_FRONT_POCKET` rolling-window cancellation and `RUN_HANDHELD` glance exclusion, and non-nesting lock discipline (`REQ-FIL-064.2`).
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a synthetic 90° turn with `3.5 Hz` `±0.4 rad/s` handlebar wobble sampled at `50 Hz`, *When* processed live and via `ExtendedRtsOdometrySmoother`, *Then* recovered turn angle deviates by `< 2°` with zero `> 10 m` corner overshoot.
  - *Given* GNSS dropouts `< 1.5 s` vs. outages `>= 1.5 s`, *When* IMU yaw samples continue, *Then* `< 1.5 s` dropouts yield exact multi-sample epoch averages and `>= 1.5 s` outages emit `1.0 s` bucket updates without NaN.

---

### REQ-FIL-070: Physical Wheel-Speed Freshness Tracking, Upper-Bound Decay & ERTS Flat-Distance Stale-Speed Rejection (`ATT-9955`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-070`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-010`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `WheelSpeedFreshnessTracker.kt` (`<= 285` LoC, `MAX_TRACKED_SENSORS = 8` fixed slot array), `MySensorManager.java`, `UnicycleOdometryEkf.kt`, `AttFusedHorizontalController.kt`, `ErtsPostWorkoutRecomputer.kt`, `ExtendedRtsOdometrySmoother.kt`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Prevents BLE/ANT+ cached wheel speed (`1.5–4.5 m/s` held up to `4 s` on sudden stops) from inflating post-stop EKF speed/distance live or creating flat-distance `DISTANCE_m` ramps during post-workout ERTS recomputation (`ATT-9955`).
- **Description**:
  1. *Per-Sensor Physical Freshness & Clamped Upper-Bound Decay (`REQ-FIL-070.1`)*: `WheelSpeedFreshnessTracker` SHALL track up to `8` wheel sensors independently by `sensorId` (separating cumulative `DISTANCE_m` from revolution timestamps so silent slots never taint active wheels) and upper-bound stale speeds via `v_max(dt) = (1.5 * wheelCircumferenceM) / dt` past `clamp(1.5 * C / v, 1.15, 5.0)` before expiring stale slots after `> 5.0 s`.
  2. *Live `ATT_FUSED` Braking, Stop Pinning & Keyed Dual-Wheel Isolation (`REQ-FIL-070.2`)*: `MySensorManager.WheelMeasurementListener` (`sensorId`-keyed callbacks plus `onWheelSensorRemoved`, preserving unkeyed compatibility) and horizontal fusion SHALL cap stale decelerating wheel speeds, pin zero velocity (`<= 0.60 m/s` silent wheels), and clear wheel state immediately on removal.
  3. *Post-Workout ERTS Multi-Wheel Flat-Distance Rejection & Dismount Walking (`REQ-FIL-070.3`)*: `ErtsPostWorkoutRecomputer` SHALL correlate all paired wheel speed/distance columns from track telemetry, reject cached flat-distance stale speed tails before fusing into `ExtendedRtsOdometrySmoother`, and accurately capture low-speed dismount walking transitions.
  4. *Single/Dual/No-Wheel Backward Compatibility Contract (`REQ-FIL-070.4`)*: Horizontal fusion and ERTS recomputation SHALL preserve no-wheel GNSS-only operation, single/dual-wheel setups, `TST-FIL-023.1` HAL timestamp skew tolerance, `REQ-FIL-069` corner geometry, `REQ-FIL-017.3` telemetry column immutability, and 3-level lock discipline (`REQ-FIL-064.2`).
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a sudden bike stop where BLE holds `3.5 m/s` while cumulative wheel `DISTANCE_m` stops advancing, *When* processed live and via ERTS, *Then* stale wheel speed decays via `v_max(dt)` and pins to `0.0 m/s` within physical revolution intervals rather than dragging position forward.
  - *Given* two paired wheel sensors where one goes silent while the other keeps advancing, *When* telemetry updates arrive, *Then* the active sensor keeps full moving priority without false staleness from the silent slot.

---

### REQ-FIL-071: Post-Stop EKF Covariance Re-Inflation, Live `TRACKING_STATE_CHANGED` Wiring & Cold-Start Accuracy Anchor (`ATT-9956`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-071`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-004`, `SYSREQ-TRK-010`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `UnicycleOdometryEkf.kt` (`<= 975` LoC), `AttFusedColdStartHelper.kt` (`<= 315` LoC), `AttFusedHorizontalController.kt` (`<= 845` LoC), `AttFusedDeviceHardwareHelper.kt` (`<= 505` LoC), `AttFusedDevice.kt` (`<= 538` LoC), `SpeedAndLocationDevice_ATTFused.kt` (`<= 455` LoC), `ExtendedRtsOdometrySmoother.kt` (`<= 1,095` LoC); `@JvmOverloads` ABI compatibility preserved.
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Prevents tiny converged EKF position/heading covariances after `PAUSED -> TRACKING` or prolonged `>= 5 s` stops from rejecting valid post-stop GNSS fixes or cold-start poor fixes (`ATT-9956`).
- **Description**:
  1. *Pause-Resume & Standstill EKF Covariance Re-Inflation (`REQ-FIL-071.1`)*: Upon `onPauseResumed()` and standstill-resume transitions (`>= 5.0 s`), `UnicycleOdometryEkf` SHALL ensure `P_pos >= 300.0 m²` and `P_heading >= 2.5 rad²` (strictly preserving Huber tunnel damping on long non-zero-velocity tunnels) and arm post-pause heading/position recovery.
  2. *Live `TRACKING_STATE_CHANGED` Wiring & Post-Standstill Heading Re-Anchor (`REQ-FIL-071.2`)*: `AttFusedDeviceHardwareHelper` SHALL subscribe to `TrainingApplication.TRACKING_STATE_CHANGED` (guarded on non-shutdown state) so both `AttFusedDevice` and `SpeedAndLocationDevice_ATTFused` notify `AttFusedHorizontalController.onTrackingModeChanged()` on `PAUSED -> TRACKING` resume and re-anchor heading cleanly after prolonged stops.
  3. *Cold-Start Honest Anchor Covariance, Step-Bounded Refinement & ERTS Start Alignment (`REQ-FIL-071.3`)*: `AttFusedHorizontalController` SHALL initialize newly anchored positions with honest `max(25.0, acc * acc)` covariance, step-boundedly refine poor (`acc > 12 m`) cold-start anchors (`<= 5.0 m` per step) until moving clear-sky stabilization clears the poor cold-start flag, and mirror honest start covariance in ERTS forward passes.
  4. *Legacy Cold-Start & Lock-Order Preservation (`REQ-FIL-071.4`)*: Horizontal fusion SHALL preserve existing cold-start contracts (`REQ-FIL-023.1`, `REQ-FIL-036.1`/`.2`, `REQ-FIL-041.2`), 3-level non-nesting lock hierarchy (`REQ-FIL-064.2`), and zero UI/database/string side effects.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a converged EKF followed by a manual/auto `PAUSED -> TRACKING` transition or `>= 5 s` stop where the athlete changes position or turns `120°`, *When* motion resumes, *Then* covariance inflates (`P_pos >= 300 m²`, `P_heading >= 2.5 rad²`) and the next valid GNSS fixes converge smoothly without Huber starvation.
  - *Given* a poor `acc = 28 m` cold-start initial fix followed by moving `5 m` clear-sky fixes, *When* EKF steps execute, *Then* initial anchor covariance honors `acc^2` and subsequent updates refine position step-boundedly (`<= 5.0 m/step`) onto the true path.

---

### REQ-FIL-072: Absorb Standalone Barometer (`ALTITUDE_FROM_PRESSURE`) & Topographic DEM (`ALTITUDE_FROM_POSITION`) Fully into `ATT Fused` (`ATT-9957`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-072`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-008`, `SYSREQ-TRK-010`, `SYSREQ-DEX-008`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `DevicesDatabaseMigrationV18Helper.kt` (`<= 260` LoC), `DevicesDatabaseManager.java` (`<= 1,655` LoC), `DeviceManager.java` (`<= 1,630` LoC), `BANALService.java`, `DeviceType.java`, `AttFusedDevice.kt`, `AttFusedVerticalController.kt`, `KinematicAltitudeSlopeEkf.kt`, `AttFusedDemResolver.kt`, `TrackerService.java` (`<= 3,125` LoC), `WorkoutSamplesDatabaseManager.java` (`<= 1,490` LoC), `EditDeviceDialog.kt` (`<= 1,400` LoC), `SensorSourceDialog.kt`; `@Deprecated` legacy enum constants preserved for ABI parity.
- **Localization Parity**: `100% 9-language parity verified`
- **Rationale**: Eliminates the remaining redundant standalone Smartphone Barometer and Topographic DEM device cards by migrating `Devices.db` v17->v18 and moving manual altimeter calibration and offline DEM route seeding into `AttFusedDevice` (`ATT-9957`).
- **Description**:
  1. *`Devices.db` v17 -> v18 Absorption, Preference Carry-Over & Cross-DB Remap (`REQ-FIL-072.1`)*: `DevicesDbHelper` (`DB_VERSION = 18` with matching schema registry parity) and `DevicesDatabaseMigrationV18Helper` SHALL seed strictly 3 smartphone rows (`GPS`, `Google Fused`, `ATT_FUSED`), atomically migrate v17->v18 and `.attbackup` restores by carrying legacy Barometer/DEM pairing intent into `AttFusedAltitudePreferences` and deleting retired rows while remapping cross-DB foreign keys cleanly.
  2. *Runtime Removal of Standalone Barometer & DEM Devices and UI Cleanup (`REQ-FIL-072.2`)*: `DeviceType`, `SensorSourceDialog`, and `DeviceManager` SHALL exclude retired standalone `ALTITUDE_FROM_PRESSURE` and `ALTITUDE_FROM_POSITION` devices from active altitude pickers and lifecycles (preserving deprecated enum constants for historical compatibility) while registering `ATT_FUSED` as the unified internal altitude source.
  3. *Altimeter Calibration & Offline DEM Route/Segment Seeding in `ATT Fused` (`REQ-FIL-072.3`)*: `KinematicAltitudeSlopeEkf` and `AttFusedDemResolver` SHALL support bounded manual altitude calibration (`(-500.0, 9000.0) m` with `0.5 m` idempotency and silent `reanchorOnResume`) alongside background-threaded offline DEM route/segment seeding without touching standalone altitude devices.
  4. *Smartphone UI List, Emulator & Localization Parity (`REQ-FIL-072.4`)*: The *Devices → Smartphone* screen SHALL display strictly 3 smartphone cards (`GPS`, `Google Fused`, `ATT Fused`) with full 9-locale localization parity and zero regressions across tracker/export/calibration workflows.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a `Devices.db` v17 database with legacy standalone Barometer or DEM rows paired and referenced in views/equipment, *When* opened on v18 or restored from `.attbackup`, *Then* strictly 3 smartphone rows remain, `ATT_FUSED` inherits the paired altitude toggles, and all FK references resolve cleanly.
  - *Given* `ALTITUDE_CORRECTION_INTENT` delivered while tracking on `ATT_FUSED`, *When* handled by `AttFusedDevice`, *Then* altitude anchors smoothly within `(-500.0, 9000.0) m` and silent resume re-anchoring preserves barometric continuity.

---

### REQ-FIL-074: ATT Fused Causal Kinematic Distance Integration (`v_ekf * dt`) & Directed Multi-Second GNSS Baseline Speed Under Degraded GPS (`ATT-10010`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-074`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-004`, `SYSREQ-TRK-010`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `KinematicDistanceIntegrator.kt` (`<= 190` LoC), `DirectedGnssBaselineEstimator.kt` (`<= 280` LoC), `AttFusedHorizontalController.kt` (`<= 850` LoC), `SpeedAndLocationDevice.java` (`<= 920` LoC), `AttFusedDevice.kt` (`<= 590` LoC), `SpeedAndLocationDevice_ATTFused.kt` (`<= 472` LoC), `UnicycleOdometryEkf.kt` (`970` LoC untouched), `OfflineTelemetryReplayHarness.kt`; leaf lock ordering respected.
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Eliminates `2–5%` noisy 2D GNSS chord over-integration and torso-shadowed `15–35 m` running speed collapses on `ATT_FUSED` via causal `v_ekf * dt` distance integration, bounded open-sky longitudinal reservoir catch-up, and directed `8–16 s` GNSS baseline speed fusion (`ATT-10010`).
- **Description**:
  1. *Causal Kinematic Distance Integration & Bounded Open-Sky Reservoir (`REQ-FIL-074.1`)*: `KinematicDistanceIntegrator` SHALL accumulate causal EKF-filtered speed over time (`v_ekf * dt`) with a bounded open-sky longitudinal correction reservoir (`[-15.0, +25.0] m` when `acc <= 10.0 m`, bleeding `<= ±25%` per step and disabled during wheel/Part 6B modes) wired into `SpeedAndLocationDevice` via `resolveFusedDistanceIncrementMeters` and `onDistanceSuppressedByStationaryPin` hooks without altering standalone `GPS` or `GoogleFused` behavior.
  2. *Shadowed Doppler Variance Inflation & Directed Multi-Second GNSS Baseline Speed (`REQ-FIL-074.2`)*: On moving fixes with `!suppressForWheel`, `DirectedGnssBaselineEstimator` SHALL inflate Doppler variance monotonically above `acc > 10.0 m` (`max(baseVar, ((acc - 8.0) * 0.30)^2)`) and fuse directed `8.0–16.0 s` multi-sample (`>= 4` fixes, `straightness >= 0.78`, `vBase in [0.5, 22.0] m/s`, `netDist >= max(10.0, 0.75 * maxAcc)`) baseline speed under `acc in (10.0, 38.0]` while clearing cleanly on stationary, pause/indoor, decay-to-zero, reset, or step gaps `> 5_000 ms`.
  3. *Offline Replay Parity & Corpus Accuracy (`REQ-FIL-074.3`)*: `OfflineTelemetryReplayHarness` SHALL reuse production `KinematicDistanceIntegrator` and `DirectedGnssBaselineEstimator`, maintaining `#47` (`2026-12-02_190618`) live distance and `∫ v dt` within `±2.0%` of `5,309.6 m` (`0` 1-s jumps `> 4.5 m`) while preserving curved-track (`straightness < 0.78`), wheel-active (`2026-12-02_060348` `#31`, max jump `<= 8.5 m`), and walk (`<= 3.0 m`) fidelity.
  4. *Lock-Order & Backward Compatibility Contract (`REQ-FIL-074.4`)*: Distance integration and directed baseline estimation SHALL uphold the 3-level non-nesting lock hierarchy (`REQ-FIL-064.2`), preserve legacy `GPS`/`GoogleFused` distance calculation bit-for-bit, and introduce zero UI/string/DB modifications.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* `#47` (`2026-12-02_190618`) torso-shadowed running capture replayed offline, *When* processed by `KinematicDistanceIntegrator` and `DirectedGnssBaselineEstimator`, *Then* live distance matches `∫ v dt` within `±2.0%` of `5,309.6 m` with `0` 1-s jumps `> 4.5 m`.
  - *Given* standalone `GPS`, `GoogleFused`, curved running tracks (`straightness < 0.78`), or active wheel-sensor rides (`#31`), *When* processed, *Then* Part 6A/6B overrides remain cleanly inactive with zero regressions.

---

### REQ-FIL-078: ATT Fused Live EKF Post-Stop Heading Covariance Unlock & Cadence-Backed Canopy Position/Heading Recovery (`ATT-10294`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-078`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-008`, `SYSREQ-TRK-010`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `CanopyHeadingRecoveryHelper.kt` (`<= 340` LoC), `AttFusedTimestampNormalizer.kt` (`<= 300` LoC), `UnicycleOdometryEkf.kt` (`<= 1,005` LoC), `AttFusedHorizontalController.kt` (`<= 835` LoC), `AttFusedDevice.kt` (`<= 645` LoC), `SpeedAndLocationDevice_ATTFused.kt` (`<= 520` LoC), `SpeedAndLocationDevice_GoogleFused.java` (`<= 186` LoC), `BANALService.java` (`<= 1,220` LoC), `OfflineTelemetryReplayHarness.kt`, `OfflineReplayModels.kt`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Eliminates severe `200 m` EKF trajectory drift and `0.00 m/s` false speed collapse under `~150°` map-check turns in dense forest canopy by unlocking post-stop/pocket-shift heading covariance and enabling two-tier cadence-backed canopy recovery (`ATT-10294`).
- **Description**:
  1. *Post-Stop & Pocket-Shift EKF Heading Covariance Unlock (`REQ-FIL-078.1`)*: `UnicycleOdometryEkf` and `CanopyHeadingRecoveryHelper` SHALL unlock heading covariance (`P_heading >= 2.5 rad²`) after stationary/stopped transitions or `>= 60°` orientation shifts relative to last anchored trajectory orientation so post-stop turns re-converge rapidly without multi-minute yaw drag.
  2. *Two-Tier Cadence-Backed Canopy Position, Speed & Measured-ENU Chord Recovery (`REQ-FIL-078.2`)*: During active non-stationary running under degraded raw GPS (`acc > 20.0 m`) without active wheel sensors, canopy recovery SHALL accept fresh Tier-1 `GNSS_FUSED` (`effAcc = max(12.0, 2.0 * fusedAcc)`) or Tier-2 raw GPS (`(20.0, 50.0] m`) fixes into `CanopyHeadingRecoveryHelper`'s `16`-slot measured-ENU chord ring (`12 s` expiry) for heading seeding/updates (`>= 3` fixes, `3.0..12.0 s`, `netDist >= 10.0 m`, `straightness >= 0.70`, `speed >= 0.8 m/s`) while enforcing strict `<= 20.0 m` gating whenever stationary, indoor, paused, or non-running.
  3. *Offline Replay Parity & Indoor-Stop Preservation Contract (`REQ-FIL-078.3`)*: `OfflineTelemetryReplayHarness` SHALL reuse production `CanopyHeadingRecoveryHelper` to keep `2026-12-07_173436` live speed `> 1.0 m/s` across `t = 2270..2308 s` with zero `> 25 m` step snaps, preserve bit-exact open-sky replay and `17`-col `OneHzReplayRow.CSV_HEADER`, and retain `GROUND TRUTH: PASS` on archived indoor cycling captures (`2026-12-05_090645`, `2026-12-06_094746`).
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* `2026-12-07_173436.phone_raw.csv.gz` across the map-check stop and ~`150°` SE turn (`t = 2212..2316 s`), *When* replayed in both `AUTO` (`GNSS_FUSED`) and pure `GPS` Tier-2 modes, *Then* live speed stays `> 1.0 m/s` across `t = 2270..2308 s`, zero `> 25 m` step snaps occur, and ground-truth checks pass.
  - *Given* multi-stop indoor cycling captures `2026-12-05_090645` and `2026-12-06_094746`, *When* replayed, *Then* canopy fallback stays strictly inactive during all indoor/stationary/non-running windows and both pass `GROUND TRUTH: PASS`.

---

### REQ-FIL-081: `ATT Fused` GNSS-Outage Stationary ZUPT, Uncorroborated Stale-GNSS Zeroing & Offline Replay Parity (`ATT-10463`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-081`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-004`, `SYSREQ-TRK-010` — Enforces Zero-Velocity Update (ZUPT), stationary EKF prediction freezing, and kinematic distance suppression in `ATT Fused` whenever `PhoneCarriageMode` is stationary (`STATIONARY`) without a fresh moving GNSS fix or when GNSS remains silent beyond the uncorroborated staleness timeout without moving wheel or foot/IMU locomotion corroboration, preserving wheel-driven tunnel integration, brief moving-dropout carry-through, and post-outage resume covariance inflation (`REQ-FIL-028.3`, `REQ-FIL-071.1`, `REQ-FIL-074.1`; zero `SYS.2`/`SYS.3` external sensor/RF/HAL/API changes).
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `KinematicDistanceIntegrator.kt`, `AttFusedHorizontalController.kt`, `AttFusedCarriageCoordinator.kt`, `OfflineTelemetryReplayHarness.kt`; 3-level non-nesting lock hierarchy (`REQ-FIL-064.2`).
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Eliminates catastrophic `2,078 m` ghost distance ramps during prolonged indoor GNSS outages where 50-Hz IMU ticks kept driving `v_ekf * dt` linearly (`ATT-10463`).
- **Description**:
  1. *Stationary GNSS-Outage Zero-Velocity Pinning & Distance Halt (`REQ-FIL-081.1`)*: Whenever carriage classification is `STATIONARY`, no wheel sensor is freshly moving, and no accepted moving GNSS fix arrived within `4.0 s`, horizontal fusion SHALL enforce a Zero-Velocity Update (`0.0 m/s`) within `<= 5.0 s`, freeze horizontal position prediction, and suppress kinematic distance output.
  2. *Uncorroborated Stale-GNSS Zeroing & Inactivity-Decay ZUPT (`REQ-FIL-081.2`)*: Whenever raw GNSS remains silent beyond `10.0 s` without a freshly moving wheel sensor and without active foot locomotion corroboration (fresh hardware step rate, `<= 4 Hz` throttled accelerometer running footstrikes, or confirmed pocket walking PDR per `REQ-FIL-083`, explicitly excluding sticky cached cadence), or when inactivity decay settles `<= 0.1 m/s`, horizontal fusion SHALL trigger ZUPT and zero speed output.
  3. *Wheel-Tunnel, Brief-Glitch & Active-Locomotion Preservation (`REQ-FIL-081.3`)*: During active wheel-sensor tunnel riding, brief `< 4.0 s` moving GNSS dropouts (including `>= 1.15 s` gap flushes), active walking/running underpasses with corroborated locomotion signals, and pre-motion cold starts, `ATT Fused` SHALL preserve uninterrupted kinematic speed and distance integration.
  4. *Offline Replay Parity & Corpus Accuracy Contract (`REQ-FIL-081.4`)*: Pure-JVM offline replay SHALL execute the shared outage-ZUPT policy identically to live tracking, capping `STATIONARY` reported distance at `< 50 m` and total reported distance within `<= 15%` above polyline on `2026-12-11_164256` while preserving `REQ-FIL-074.3` corpus accuracy bounds (`#31`, `#47`).
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* `ATT Fused` tracking at `1.33 m/s` when GNSS drops out and carriage shifts to `STATIONARY` with 50-Hz gyro events continuing for `20+` minutes, *When* processed, *Then* `ekf.speedMps` drops to `0.0 m/s` via ZUPT within `<= 5 s` and emitted kinematic distance stays `0.0 m`.
  - *Given* Tübinger Weihnachtsmarkt (`2026-12-11_164256.phone_raw.csv.gz`), *When* replayed, *Then* `STATIONARY` distance is `< 50 m` and total distance exceeds polyline by `<= 15%`.

---

### REQ-FIL-082: Impact-Gated Magnetometer-Free 3D Gyro Quaternion Integrator & Holonomy-Free Swing-Twist World Yaw-Rate Extractor (`ATT-10485`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-082`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-010` — Replaces Android `TYPE_GAME_ROTATION_VECTOR` as the primary 50-Hz horizontal yaw-rate orientation source across all `PhoneCarriageMode`s with a pure-Kotlin, zero-allocation, magnetometer-free impact-gated 3D gyro quaternion integrator and holonomy-free swing-twist yaw-rate extractor while preserving deterministic `ROTVEC` fallback and downstream `CanopyHeadingRecoveryHelper`/`PhoneCarriageClassifier` contracts (`REQ-FIL-008`; zero `SYS.2`/`SYS.3` external sensor/RF/HAL/API changes).
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ImpactGatedAttitudeEstimator.kt`, `QuaternionGyroProjector.kt`, `AttFusedHorizontalController.kt` (`<= 875/1,500` LoC), `OfflineTelemetryReplayHarness.kt` (`<= 1,375` LoC); 3-level lock ordering (`REQ-FIL-064.2`), zero `TYPE_MAGNETIC_FIELD`, zero linear-accel double-integration.
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Android's vendor `TYPE_GAME_ROTATION_VECTOR` suffered severe `> 100°/min` gravity-frame distortion under running/cycling dynamic impacts, corrupting world-Z yaw projection. Replacing it with a pure magnetometer-free quaternion integrator and holonomy-free swing-twist projection eliminates gait/road tilt corruption (`ATT-10485`).
- **Description**:
  1. *Impact-Gated Quaternion Gravity Integrator & Quiet Gyro Bias Calibration (`REQ-FIL-082.1`)*: `ImpactGatedAttitudeEstimator` SHALL propagate a magnetometer-free unit body-to-world quaternion at `50 Hz` (`100%` immune to bike-frame magnetic interference), applying proportional gravity tilt leveling (`kp = 0.04`) strictly when accelerometer magnitude falls inside the quiet `8.6..11.1 m/s²` band and updating bounded gyro bias (`0.05 rad/s` cap) only after `>= 3.0 s` of continuous quiet cadence.
  2. *Dual-Chart Holonomy-Free World Yaw Extraction & High-Swing Damping (`REQ-FIL-082.2`)*: World-Z yaw extraction SHALL use dual-chart stereographic selection (`|vz| >= 0.707` North/South hysteresis, pole guard fallback) to avoid Euler gimbal lock and holonomy false drift across 360° limb/pocket oscillations (`< 2.0°` drift), and resolve zero-bias low-pass swing damping (`0.50 s` tau) selectively for high-swing limb modes (`RUN_HANDHELD`, `RUN_BICEP_ARM`, `BIKE_FRONT_POCKET`) while keeping static-tilt 90° turn accuracy `< 2.0°`.
  3. *Deterministic `ROTVEC` Fallback, Internal Gyro Gap Tracking & Pause Hygiene (`REQ-FIL-082.3`)*: Whenever `TYPE_GYROSCOPE` or `TYPE_ACCELEROMETER` is unavailable, stale (`|t_gyro - t_acc| > 500 ms`), or violates finite `dt in [0.0001, 0.5] s`, horizontal fusion SHALL fall back cleanly to `ROTVEC`-projected or raw `wz` yaw rates without NaN/exceptions, reset quiet/gyro gap state across `> 500 ms` jumps, preserve `ROTVEC` feeds for `CanopyHeadingRecoveryHelper` and `PhoneCarriageClassifier`, and force `ACC`-first post-pause tilt re-initialization with preserved bias.
  4. *Corpus Drift Accuracy & Regression Parity Contract (`REQ-FIL-082.4`)*: Replaying `2026-12-11_164256` against straight GNSS chords (`acc <= 6 m`, `net >= 5 m`, `straightness >= 0.90`) SHALL achieve median heading delta errors `<= 10°` (`30 s`), `<= 12°` (`120 s`), `<= 25°` (`600 s`) and global drift `<= 2.5°/min`, while keeping `#31` (`2026-12-02_060348`) and `#47` (`2026-12-02_190618`) green across `REQ-FIL-074.3`, `REQ-FIL-078`, and `REQ-FIL-081` thresholds with zero new hardware registrations.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* `2026-12-11_164256.phone_raw.csv.gz` replayed through `ImpactGatedAttitudeEstimator`, *When* compared against straight GNSS chords, *Then* median heading delta errors stay `<= 10°` (`30 s`), `<= 12°` (`120 s`), `<= 25°` (`600 s`) and global drift rate is `<= 2.5°/min`.
  - *Given* `120 s` of zero-yaw synthetic thigh-pocket pitch oscillation (`±3.5 rad/s` at `0.7 Hz` phase-locked to `±12 m/s²` linear accel), *When* integrated, *Then* cumulative false world-yaw drift remains `< 2.0°`.
  - *Given* missing/stale `TYPE_GYROSCOPE` or `TYPE_ACCELEROMETER`, *When* horizontal fusion updates run, *Then* fallback to `ROTVEC` produces finite valid yaw rates with zero crashes.

---
## 4. IMU Carriage Classification, Sport & Multisport Inference, Driving Detection & Virtual Running Dynamics

### REQ-FIL-028: Activity & Phone Carriage Mode IMU/Barometer Classification, 1-Hz Persistence & Adaptive EKF/ERTS Filtering [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-028`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-010`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `PhoneCarriageMode.kt`, `PhoneCarriageClassifier.kt`, `PhoneCarriageModeFormatter.kt`, `SensorType.java`, `ActivityType.java`, `DeviceType.java`, `SpeedAndLocationDevice_ATTFused.kt`, `AltitudeAndSlopeDevice_ATTFused.kt`, `BarometricAltitudeFilter.kt`, `UnicycleOdometryEkf.kt`, `KinematicAltitudeSlopeEkf.kt`, `ExtendedRtsOdometrySmoother.kt`, `ExtendedRtsAltitudeSlopeSmoother.kt`, `ErtsPostWorkoutRecomputer.kt`, `values*/strings_devices.xml`
- **Localization Parity**: `100% 9-language parity verified`
- **Rationale**: Real-world phone mounting positions (handlebar, jersey rear pocket, front trouser pocket, waist belt, arm band, handheld) and dismount states exhibit distinct gyro oscillation spectra, barometric pocket-compression spikes, and step cadence; persisting the classified carriage state at `1 Hz` lets both live EKF and post-workout ERTS adapt smoothly (`ATT-8890`).
- **Description**:
  1. *`PhoneCarriageMode` Taxonomy & 50-Hz `PhoneCarriageClassifier` (`REQ-FIL-028.1`)*: `PhoneCarriageMode` (`UNKNOWN(-1)` through `RUN_HANDHELD(7)` with safe `fromCode(Int)` fallback) and `PhoneCarriageClassifier` SHALL fuse 50-Hz orientation, IMU oscillation spectra, barometric micro-slew turbulence, GNSS/wheel speed, opportunistic permission-guarded `TYPE_STEP_DETECTOR` cadence, and sport context into hysteresis-stabilized carriage modes with graceful sensor degradation.
  2. *1-Hz `SensorType.ACTIVITY_AND_CARRIAGE_MODE` Persistence, CSV & Reachability (`REQ-FIL-028.2`)*: `SensorType.ACTIVITY_AND_CARRIAGE_MODE` (ordinal `67`, `SensorCategory.SYSTEM_ENVIRONMENT_AND_DIAGNOSTICS`, `SensorValueType.INTEGER`, `filteringPossible = false`, exposed by `ActivityType` and `DeviceType`) SHALL record unfiltered discrete mode telemetry in tracking databases and CSV exports without distorting prior ordinals `0..66`.
  3. *Smooth Live EKF & Filter Adaptation Across Carriage Modes (`REQ-FIL-028.3`)*: Live horizontal EKF, barometric altitude filter, and yaw-projection consumers SHALL smoothly adapt process/observation noise covariances, yaw averaging windows, and stationary zero-velocity pinning per active `PhoneCarriageMode` without introducing state discontinuities or breaking sample-1 `WORLD_YAW_RATE_radps` (`0.1 rad/s`) emission.
  4. *1-Hz ERTS Ingestion & Legacy Kinematic Fallback (`REQ-FIL-028.4`)*: `ErtsPostWorkoutRecomputer` SHALL accept canonical `ACTIVITY_AND_CARRIAGE_MODE` telemetry for post-workout horizontal and vertical dismount/carriage smoothing while falling back deterministically to kinematic rules on legacy workouts lacking that column.
  5. *9-Locale Carriage & Sensor Label Parity (`REQ-FIL-028.5`)*: All 9 locales in `strings_devices.xml` SHALL provide parity translations for `ACTIVITY_AND_CARRIAGE_MODE` and all 9 `PhoneCarriageMode` states (`-1..7`).
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* 50-Hz IMU/barometer/GNSS streams across biking, running, walking dismounts, and stationary stops, *When* processed by `PhoneCarriageClassifier`, *Then* `PhoneCarriageMode` transitions smoothly with dwell hysteresis and persists 1-Hz integer codes at ordinal `67` without smoothing distortion.
  - *Given* legacy workout tracks lacking `ACTIVITY_AND_CARRIAGE_MODE`, *When* reprocessed via `ErtsPostWorkoutRecomputer`, *Then* kinematic fallback smoothing runs identically to pre-feature behavior.

---

### REQ-FIL-029: Carriage-Classified Smartphone IMU Cycling Crank Cadence & Running Stride/Step Cadence Estimation [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-029`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-003`, `SYSREQ-TRK-010`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ImuCadenceDsp.kt`, `SmartphoneImuCadenceEstimator.kt`, `AttFusedCadenceController.kt`, `SpeedAndLocationDevice_ATTFused.kt`, `MySensorManager.java`, `DeviceType.java`, `SensorType.java`, `docs/architecture/sensor_units.md`, `docs/architecture.md`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Extracts cycling crank RPM and running stride/step cadence from 50-Hz smartphone IMU motion during pocket/waist/arm carriage while suppressing handlebar cycling chatter and yielding priority to dedicated external bike/footpod/HRM sensors (`ATT-8895`).
- **Description**:
  1. *Pure-Kotlin IMU Cadence DSP Core (`REQ-FIL-029.1`)*: `ImuCadenceDsp` SHALL implement bandpass-filtered autocorrelation cadence extraction with harmonic gating so walking/running step and cycling crank frequencies resolve deterministically in pure JVM without Android runtime dependencies.
  2. *Carriage-Mode Cycling & Running Cadence Dispatch (`REQ-FIL-029.2`)*: `SmartphoneImuCadenceEstimator` SHALL estimate cycling crank RPM in `BIKE_FRONT_POCKET` (conservatively gated in `BIKE_JERSEY_BACK`, strictly suppressed on `BIKE_HANDLEBAR`) and running step/stride cadence across `RUN_WAIST_HIP`, `RUN_BICEP_ARM`, `RUN_HANDHELD`, and running walks, expiring stale values on signal loss.
  3. *Dual-Rate Smartphone IMU Ingestion & Dynamic `CADENCE`/`STRIDES` Lifecycle (`REQ-FIL-029.3`)*: `AttFusedCadenceController` SHALL register 50-Hz accelerometer support cleanly alongside gyroscope updates and expose dynamic `CADENCE` and `STRIDES` sensors when valid IMU cadence is active.
  4. *`MySensorManager` Priority Arbitration & Hardware Precedence (`REQ-FIL-029.4`)*: `MySensorManager` SHALL place `DeviceType.ATT_FUSED` behind dedicated external hardware (`BIKE_POWER`, `BIKE_SPEED_AND_CADENCE`, `BIKE_CADENCE`, `RUN_SPEED`, `HRM`) across `CADENCE_PRIORITY` and `STRIDES_PRIORITY` while preserving `CALORIES` and `BIKE_POWER` exclusions.
  5. *Sensor-Units Documentation & System Contract Parity (`REQ-FIL-029.5`)*: Smartphone IMU cadence and stride channels SHALL adhere strictly to canonical app unit definitions (`rpm`/`spm`, cumulative stride counts) and documented `ATT_FUSED` architecture contracts.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* 50-Hz IMU data in `BIKE_FRONT_POCKET` (`85 rpm`) vs. `BIKE_HANDLEBAR`, *When* processed by `SmartphoneImuCadenceEstimator`, *Then* pocket riding reports `~85 rpm` while handlebar riding suppresses phantom cycling cadence (`null`).
  - *Given* an active external `RUN_SPEED` footpod or `BIKE_CADENCE` sensor paired alongside `ATT_FUSED`, *When* priority arbitration runs in `MySensorManager`, *Then* the external sensor retains strict priority over smartphone IMU cadence.

---

### REQ-FIL-030: Kinematic `BSportType` Inference & Stop-Filtered Moving-Speed Sport Identity Resolution [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-030`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-010`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `KinematicSportTypeDiscriminator.kt`, `MovingSpeedSummary.kt`, `SpeedAndLocationDevice_ATTFused.kt`, `BANALService.java`, `TrackerService.java` (`getSportTypeId` resolution)
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Infers `BSportType` (`RUN` vs. `BIKE` vs. `UNKNOWN`) strictly from physical speed/cadence/carriage kinematics when no explicit sport or equipment is locked, without polluting `getAuthoritativeBSportType()` or altering recorded `SPEED_AVERAGE_mps` (`ATT-8891`).
- **Description**:
  1. *Pure-Kotlin Kinematic `BSportType` Discriminator (`REQ-FIL-030.1`)*: `KinematicSportTypeDiscriminator` SHALL fuse moving GNSS/wheel speeds, footstrike cadence/step-length coherence, coasting-at-speed signatures, and carriage-mode votes to emit conservative `BSportType` classifications (`RUN`, `BIKE`, or `UNKNOWN`), degrading safely when optional cadence/gyro sensors are absent.
  2. *Split Sport Context Hint & Horizontal Fusion Integration (`REQ-FIL-030.2`)*: `SpeedAndLocationDevice_ATTFused` SHALL supply current authoritative sport hints to the carriage classifier separately from the kinematic discriminator's own inferred output so auto-inference avoids circular self-reinforcement.
  3. *`BANALService` 4-Tier Precedence & Accumulator Reset Hygiene (`REQ-FIL-030.3`)*: `BANALService` SHALL isolate `getAuthoritativeBSportType()` (user/equipment/external-sensor priority tiers) from inferred `BSportType` and clear kinematic sport telemetry unconditionally upon `RESET_ACCUMULATORS_INTENT`, origin/EKF reset, and service teardown.
  4. *Stop-Filtered Moving-Speed Sport Discovery (`REQ-FIL-030.4`)*: `MovingSpeedSummary` SHALL track stop-filtered moving speeds for final sport/equipment auto-resolution while leaving persisted workout `SPEED_AVERAGE_mps` unchanged.
  5. *Tracker Sport-Identity & Telemetry Contract Parity (`REQ-FIL-030.5`)*: Unified sport-ID resolution across active tracking and finalization SHALL preserve user-locked sport selections, existing external bike/run hardware priority, and legacy database schemas.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a tracking session without explicit sport selection riding at `7.5 m/s` with coasting and `BIKE_*` carriage votes (vs. running at `3.2 m/s` with `2.8 Hz` footstrikes), *When* processed by `KinematicSportTypeDiscriminator`, *Then* inferred `BSportType` resolves cleanly to `BIKE` (or `RUN`) and clears on `RESET_ACCUMULATORS_INTENT`.
  - *Given* an explicit user sport lock or dedicated bike/run hardware sensor, *When* `getAuthoritativeBSportType()` is queried, *Then* authoritative sport precedence overrides kinematic inference.

---

### REQ-FIL-031: Multisport Transition Detection, Retroactive Dismount/Mount Anchoring & Automatic Named Laps [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-031`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-006`, `SYSREQ-TRK-010`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `MultisportTransitionDetector.kt`, `MultisportLapCoordinator.kt`, `MultisportTransitionBridge.kt`, `MyAccumulatorSensor.java`, `BANALService.java`, `WorkoutSamplesDatabaseManager.java`, `values*/strings.xml`
- **Localization Parity**: `100% 9-language parity verified`
- **Rationale**: Detects authentic `BIKE <-> RUN` brick transitions after sustained confirmation while staying immune to brief bakery/errand stops, retroactively creating named sport laps (`T1`/`T2`) (`ATT-8917`).
- **Description**:
  1. *Pure-Kotlin Multisport Transition State Machine (`REQ-FIL-031.1`)*: `MultisportTransitionDetector` SHALL detect authentic cross-sport `BIKE <-> RUN` transitions strictly after sustained active unpaused confirmation (`>= 15 s`), remaining immune to stationary or brief walking errand/bakery stops (`STATIONARY`/`WALKING_TRANSITION` `<= 15 s` -> resume same sport).
  2. *Accumulator Anchor Reset & `BANALService` Transition Precedence (`REQ-FIL-031.2`)*: `MyAccumulatorSensor` (`resetTo(value)`) and `BANALService` SHALL apply detected multisport transitions ahead of initial kinematic inference while yielding to explicit user overrides until the next valid transition.
  3. *Retroactive Named Laps, Auto-Pause `T2` Policy & Manual-Lap Clamping (`REQ-FIL-031.3`)*: `MultisportLapCoordinator` SHALL backfill missed transition split boundaries (`>= 10 s` transition gaps) retroactively with UTC `TIME_START`, sequential `LAP_NR` backfilling, localized sport lap names, clamped manual-lap boundaries, and aligned `WorkoutSamples.db` lap persistence.
  4. *9-Locale Multisport Lap Name Parity (`REQ-FIL-031.4`)*: All 9 locales SHALL define complete parity translations for automatic multisport `lap_name_*` resources (`Cycling`, `Running`, `Transition`).
  5. *Multisport Telemetry & Persistence Contract Parity (`REQ-FIL-031.5`)*: Multisport transition broadcasts and retroactive lap inserts SHALL preserve non-blocking service lifecycle bounds, existing single-sport lap behavior, and active accumulator invariants.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a cycling workout interrupted by a `60 s` walk-into-bakery stop followed by resumed cycling, *When* processed by `MultisportTransitionDetector`, *Then* zero false `RUN` transition fires.
  - *Given* a genuine `BIKE -> T2 -> RUN` brick where `RUN` confirms `15 s` into the run leg, *When* transition finalizes, *Then* retroactive named laps split cleanly at dismount/mount boundaries with sequential `LAP_NR` and UTC timestamps.

---

### REQ-FIL-034: PhoneCarriageClassifier Indoor GNSS-Outage Stationary Transition, Cyclic-Immune Glance Gating, Multipath Speed Gating & Cross-Device Portability [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-034`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-010`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PhoneCarriageClassifier.kt`, `SpeedAndLocationDevice_ATTFused.kt`, `SpeedAndLocationDevice_ATTFusedTest`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Prevents stale speed or indoor multipath spikes from holding pocket modes away from `STATIONARY`, prevents cyclic pedaling pitch from triggering wrist-glance transitions, and improves footstrike portability across runners/speeds (`ATT-9062`).
- **Description**:
  1. *Indoor GNSS-Outage, Stagnant-Fix & Quiet-IMU `STATIONARY` Transition (`REQ-FIL-034.1`)*: `PhoneCarriageClassifier` SHALL resolve stale GNSS speed (`> 5 s`), stationary position dispersion (`<= 4.0 m` over `>= 10 s`), or sub-threshold velocity with quiet IMU energy cleanly to `STATIONARY` (preserving active external wheel riding).
  2. *Cyclic-Immune `detectGlanceShift()` & Front-Pocket Stability (`REQ-FIL-034.2`)*: `detectGlanceShift()` SHALL reject cyclic thigh/pedal pitch oscillations while permitting genuine non-cyclic wrist/arm raises (`RUN_HANDHELD`) across both `BIKE_FRONT_POCKET` and running modes.
  3. *Degraded Multipath GNSS Speed & `isMovingByGnss` Gating (`REQ-FIL-034.3`)*: `PhoneCarriageClassifier` SHALL distrust coarse multipath GNSS speed fixes (`accuracyMeters > 20.0 m`) unless active wheel or footstrike signals corroborate motion.
  4. *Cross-Device & Cross-Athlete Step/Footstrike Portability (`REQ-FIL-034.4`)*: Running classification SHALL combine hardware step cadence with `ImuCadenceDsp` accelerometer footstrikes so `5.6 m/s` runners classify as `RUN_*` even without hardware step permissions, while slower `2.0 m/s` uphill cycling without footstrikes retains `BIKE_*`.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* an athlete walking indoors (`GNSS` lost, quiet pocket IMU), *When* GNSS age exceeds staleness or fixes cluster indoors, *Then* `PhoneCarriageClassifier` transitions to `STATIONARY` without holding `BIKE_FRONT_POCKET`.
  - *Given* cyclic pedaling pitch oscillations vs. a fast `5.6 m/s` runner without `TYPE_STEP_DETECTOR`, *When* evaluated, *Then* pedaling stays immune to glance flips while the runner locks `RUN_*` and a `2.0 m/s` uphill rider stays `BIKE_*`.

---

### REQ-FIL-035: PhoneCarriageClassifier Front-Hip Running Belt, Easy-Pace Running & Sport-Context Guardrail Calibration [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-035`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-010`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PhoneCarriageClassifier.kt`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Calibrates waist-belt running scoring against easy-pace jogging and brick triathlon overrides while suppressing chatter across intra-run modes (`ATT-9157`).
- **Description**:
  1. *Sport-Context Cycling Guardrail with Brick Override & Non-Sticky Eviction (`REQ-FIL-035.1`)*: When explicit/known sport context is `RUNNING`, `PhoneCarriageClassifier` SHALL suppress `BIKE_*` modes until active moving wheel speed (`> 0.5 m/s`) or cycling-tier velocity (`>= 5.5 m/s`) lifts the suppression for brick transitions.
  2. *Easy-Pace Running Walking-Gate Calibration & Front-Hip Scoring (`REQ-FIL-035.2`)*: In `RUNNING` context at `>= 1.65 m/s`, `easyRunSuppressWalk` (`impactRms >= 1.8 m/s²`, step cadence `>= 2.15 Hz`, or `>= 1.75 m/s` with moderate impact) SHALL keep easy jogs out of `WALKING_TRANSITION` and score front-hip waist-belt kinematics accurately against bicep-arm and handheld carriage.
  3. *Chatter-Resistant Margin & Asymmetric Running Dwell Hysteresis (`REQ-FIL-035.3`)*: `PhoneCarriageClassifier` SHALL enforce `SCORE_MARGIN = 0.85` with `0 ms` verified glance switch, `4 s` run-to-walk, `6 s` non-glance intra-run switch, and `2 s` resume/dismount hysteresis.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* easy-pace waist-belt running (`~1.9–2.4 m/s`, `impactRms >= 1.8 m/s²`), *When* evaluated, *Then* `PhoneCarriageClassifier` stays locked on `RUN_WAIST_HIP` rather than flickering to `WALKING_TRANSITION` or `BIKE_*`.
  - *Given* an explicit `RUNNING` workout transitioning onto a bike with moving wheel pulses or `>= 5.5 m/s` speed, *Then* cycling suppression lifts cleanly for brick detection.

---

### REQ-FIL-039: PhoneCarriageClassifier Front-Hip Belt Discrimination, Viewing-Inclination Glance Guard & Active-Footstrike Cycling Mask (`ATT-9347`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-039`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-010`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PhoneCarriageClassifier.kt`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Prevents belt-bounce roll from tripping `detectGlanceShift()` or `BIKE_*` scoring during fast road/trail runs (`ATT-9347`).
- **Description**:
  1. *Active-Footstrike Cycling Mask & High-Impact Guard (`REQ-FIL-039.1`)*: `PhoneCarriageClassifier` SHALL suppress `BIKE_*` modes whenever active running footstrikes (`>= 2.25 Hz`) or high-impact jogging (`impactRms >= 1.8 m/s²`, guarding batched `TYPE_STEP_DETECTOR` gaps) are present without moving wheel hardware.
  2. *Viewing-Inclination Glance Guard (`REQ-FIL-039.2`)*: `detectGlanceShift()` SHALL verify downward viewing inclination thresholds (`recInclinationDeg <= 60.0°` and `(prevInclinationDeg - recInclinationDeg) >= 10.0°`) so near-vertical belt bounces do not trigger immediate handheld swaps.
  3. *Calibrated Front-Hip Belt Scoring & Non-Glance Dwell (`REQ-FIL-039.3`)*: Front-hip waist scoring and `10 s` non-glance `RUN_WAIST_HIP -> RUN_HANDHELD` dwell SHALL eliminate spurious mid-run belt-to-handheld flips while keeping true wrist-glance recognition immediate.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a runner wearing a front-hip belt whose phone shifts vertically without tipping into viewing inclination (`recInclinationDeg > 60°`), *When* `detectGlanceShift()` runs, *Then* no false glance fires.
  - *Given* active footstrikes (`>= 2.25 Hz`) or high trail impact (`>= 1.8 m/s²`) without wheel hardware, *When* evaluated, *Then* `BIKE_*` remains strictly suppressed.

---

### REQ-FIL-043: Fast `STATIONARY` Exit on Unambiguous Motion & Continuous Non-Stationary Dwell in `PhoneCarriageClassifier` (`ATT-9469`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-043`
- **System Requirement(s)**: `SYSREQ-TRK-010` — Refines smartphone carriage classification responsiveness and stationary multipath immunity (`PhoneCarriageClassifier.kt`).
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `PhoneCarriageClassifier.kt`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Eliminates multi-second `STATIONARY` stickiness after rapid remount acceleration while shielding indoor stops against coarse multipath GNSS spikes (`ATT-9469`).
- **Description**:
  1. *Continuous Non-Stationary Exit Dwell (`REQ-FIL-043.1`)*: While committed to `STATIONARY`, `PhoneCarriageClassifier` SHALL track continuous non-stationary dwell across active moving candidates without resetting dwell timers across brief intra-active candidate alternations.
  2. *Fast `<= 1.0 s` Exit on Unambiguous Motion (`REQ-FIL-043.2`)*: While committed to `STATIONARY`, `PhoneCarriageClassifier` SHALL exit to the active moving mode within `<= 1.0 s` upon active wheel motion OR trusted directed GNSS progress (`>= 3.2 m/s`, `>= 10.0 m` net progress, `accuracy <= 20.0 m` when supplied).
  3. *Indoor Multipath GNSS-Spike Immunity & Buffer Gating (`REQ-FIL-043.3`)*: `PhoneCarriageClassifier` SHALL gate displacement buffers strictly on trusted finite GNSS accuracy (`<= 20.0 m` when non-null) so noisy indoor multipath jumps with quiet IMU cannot exit `STATIONARY` spuriously.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a stop at `STATIONARY` followed by immediate wheel motion or trusted `>= 3.2 m/s` & `>= 10 m` progress, *When* evaluated, *Then* `PhoneCarriageClassifier` exits `STATIONARY` within `<= 1.0 s`.
  - *Given* `35 m` accuracy multipath GNSS jumps indoors alongside quiet IMU, *When* evaluated, *Then* position buffers stay unpolluted and carriage holds `STATIONARY`.

---

### REQ-FIL-044: False `RUN_HANDHELD` Suppression & Kinematic/Footstrike Multisport `RUN` Confirmation Guardrails (`ATT-9467`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-044`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-006`, `SYSREQ-TRK-010` — Refines smartphone carriage classification and multisport `BIKE <-> RUN` transition gating (`PhoneCarriageClassifier.kt`, `MultisportTransitionDetector.kt`, `MultisportTransitionBridge.kt`, `SpeedAndLocationDevice_ATTFused.kt`).
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `PhoneCarriageClassifier.kt`, `MultisportTransitionDetector.kt`, `MultisportTransitionBridge.kt`, `SpeedAndLocationDevice_ATTFused.kt`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Prevents walking errand stops while holding a phone (`1.2 m/s`, zero run footstrikes) from misclassifying as `RUN_HANDHELD` and triggering false `BIKE -> RUN` multisport laps (`ATT-9467`).
- **Description**:
  1. *Sub-Running Speed Floor & Footstrike-Gated `RUN_*` (`REQ-FIL-044.1`)*: `PhoneCarriageClassifier` SHALL enforce `RUN_MIN_SPEED_MPS = 1.60` and require active running footstrike evidence (`>= 2.25 Hz`) before awarding `RUN_*` scores or glance bonuses during low-speed/handheld walking.
  2. *Underflow-Safe Active Footstrike Query (`REQ-FIL-044.2`)*: `PhoneCarriageClassifier` SHALL expose `hasActiveRunFootstrike(nowMs)` with timestamp sentinel bounds checks (`Long.MIN_VALUE`) and wire it cleanly into live multisport transition ticks.
  3. *Trailing Active-Unpaused Sliding-Window `RUN` Guardrails (`REQ-FIL-044.3`)*: `MultisportTransitionDetector` SHALL gate `BIKE -> RUN` Phase 1 and Phase 2 confirmations over active-unpaused sliding windows requiring sufficient distance, speed, and running footstrike/mode corroboration while preserving genuine slow `2.0 m/s` `T2` transitions.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a cyclist walking at `1.2 m/s` holding the phone in hand during an errand stop, *When* evaluated, *Then* carriage remains `WALKING_TRANSITION` (never `RUN_HANDHELD`) and `MultisportTransitionDetector` suppresses `RUN` transition.
  - *Given* a brick transition exiting `T2` into a `2.0 m/s` jog with `2.5 Hz` footstrikes, *When* sustained past confirmation dwell, *Then* `BIKE -> RUN` transition fires accurately.

---

### REQ-FIL-046: Resolved Walking `SportType` Propagation & Sustained Unclassified Walking Cadence/Strides in `SpeedAndLocationDevice_ATTFused` (`ATT-9695`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-046`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-003`, `SYSREQ-TRK-010`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `BANALService.java`, `SmartphoneImuCadenceEstimator.kt`, `SpeedAndLocationDevice_ATTFused.kt`, `PhoneCarriageClassifier.kt`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Enables sustained unclassified walks (`> 25 s`, zero sport lock) to emit walking cadence/strides while isolating resolved walking hints from cycling/other modes and enforcing `1.8 m/s` minimum bike carriage voting (`ATT-9695`).
- **Description**:
  1. *Tier-4 Auto-Resolved `BSportType` Isolation & Bike Vote Floor (`REQ-FIL-046.1`)*: `BANALService` SHALL keep Tier-4 auto-resolved `mResolvedBSportType` separate from `getAuthoritativeBSportType()`, while `PhoneCarriageClassifier` enforces `MIN_BIKE_CARRIAGE_VOTE_SPEED_MPS = 1.8` before counting unclassified speed samples toward `BIKE_*`.
  2. *Sustained Unclassified Walking Cadence & Strides (`REQ-FIL-046.2`)*: `SmartphoneImuCadenceEstimator` SHALL map `WALKING_TRANSITION` to step cadence immediately in `RUNNING` context and strictly after `25_000 ms` sustained dwell in `UNKNOWN` context, suppressing cadence/strides completely during `CYCLING` and `OTHER`.
  3. *Horizontal Effective Sport & Stride Synchronization (`REQ-FIL-046.3`)*: `SpeedAndLocationDevice_ATTFused` SHALL synchronize sport context hints from `BANALService` effective sport resolution (mapping user-locked `UNKNOWN` safely) and maintain coherent cadence/stride sensor availability.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* an unclassified tracking session walking continuously for `> 25 s`, *When* step cadence is extracted, *Then* `CADENCE` and `STRIDES` activate smoothly; during `CYCLING` walking errand stops `< 25 s` or locked `OTHER`, step output remains suppressed.

---

### REQ-FIL-047: Walking-Speed `BIKE` Classification & Multisport Gating with Bounded User `SportTypes` Speed Priors (`ATT-9694`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-047`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-006`, `SYSREQ-TRK-010`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `SportSpeedPriors.kt`, `PhoneCarriageClassifier.kt`, `KinematicSportTypeDiscriminator.kt`, `MultisportTransitionDetector.kt`, `SportTypeDatabaseManager.java`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Uses bounded user-configured walk/bike/run speed priors from `SportTypes` (read off the main thread) to block walking-speed `BIKE` misclassifications symmetrically across carriage, sport, and multisport gates without starving steep uphill MTB rides (`ATT-9694`).
- **Description**:
  1. *Bounded Pure-JVM `SportSpeedPriors` & Off-Main Loader (`REQ-FIL-047.1`)*: `SportSpeedPriors` SHALL clamp user-configured `maxWalkSpeedMps` (`[1.5, 2.5]`), `minBikeSpeedMps` (`[1.8, 3.5]`), and `maxRunSpeedMps` (`[3.5, 6.5]`) with finite safe defaults and load asynchronously off the main thread (no-op in pure-JVM unit tests).
  2. *Low-Speed `BIKE_*` Suppression in Classifier & Sport Discriminator (`REQ-FIL-047.2`)*: `PhoneCarriageClassifier` and `KinematicSportTypeDiscriminator` SHALL apply bounded `SportSpeedPriors` (retaining priors across `reset()`) and sustained GNSS speed floors to suppress low-speed walking-pace `BIKE` misclassification while preserving MTB uphill and wheel-sensor rides.
  3. *Symmetric `BIKE` Window Guardrails in `MultisportTransitionDetector` (`REQ-FIL-047.3`)*: `MultisportTransitionDetector` SHALL enforce `SportSpeedPriors`-based `evaluateBikeWindow` guardrails across both Phase 1 and Phase 2 `RUN -> BIKE` confirmation windows unless active bike wheel/power hardware confirms cycling.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* sustained `1.6 m/s` walking without bike hardware, *When* evaluated across `PhoneCarriageClassifier`, `KinematicSportTypeDiscriminator`, and `MultisportTransitionDetector`, *Then* false `BIKE` promotion is blocked cleanly.
  - *Given* an active wheel sensor or `>= minBikeSpeedMps` MTB climb, *When* evaluated, *Then* `BIKE_*` classification remains unimpeded.

---

### REQ-FIL-049: Stationary & Coarse-GNSS Immunity for `KinematicSportTypeDiscriminator` (`ATT-9712`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-049`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-006`, `SYSREQ-TRK-010` — Hardens kinematic `BSportType` inference against indoor coarse-accuracy GNSS speed glitches and stationary multipath spikes across `KinematicSportTypeDiscriminator.kt`, `SpeedAndLocationDevice_ATTFused.kt`, and `OfflineTelemetryReplayHarness.kt` (`REQ-FIL-030`, `REQ-FIL-046`, `REQ-FIL-047`).
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `KinematicSportTypeDiscriminator.kt`, `SpeedAndLocationDevice_ATTFused.kt`, `OfflineTelemetryReplayHarness.kt`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Prevents stationary indoor coarse GNSS speed spikes (`accuracy > 20 m`) from causing unclassified walks or indoor stops to flip to `BSportType.BIKE` (`ATT-9712`).
- **Description**:
  1. *Accuracy-Gated & Stationary-Immune `KinematicSportTypeDiscriminator` (`REQ-FIL-049.1`)*: `KinematicSportTypeDiscriminator.onSpeedSample()` SHALL reject non-finite, non-positive, or coarse (`accuracyMeters > 20.0 m`) GNSS speed updates unless corroborated by external bike hardware, remaining immune during `STATIONARY` carriage.
  2. *Carriage-First Ordering & Wheel-Hardware Tagging (`REQ-FIL-049.2`)*: Both live `ATT_FUSED` fusion and `OfflineTelemetryReplayHarness` SHALL update `PhoneCarriageClassifier` prior to `sportDiscriminator.onSpeedSample()`, supply trusted GNSS accuracy gating, and tag wheel-sensor samples with `isExternalBikeHardware = true`.
  3. *Cycling & Errand-Stop Preservation (`REQ-FIL-049.3`)*: Real cycling rides (with or without external sensors, coasting, uphill MTB, `RUN -> BIKE`, and errand stops keeping committed `BIKE`) SHALL retain prompt `BSportType.BIKE` inference while pure walking sessions produce zero `UNKNOWN -> BIKE` flips.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* indoor multipath GNSS speed spikes (`accuracy = 35 m`) during walking sessions (`2026-11-23_182416`, `093732`, `171814`), *When* replayed, *Then* zero `UNKNOWN -> BIKE` flips occur.
  - *Given* `2026-11-22_081402` or active external wheel sensors during brief `STATIONARY` stops, *Then* `BSportType.BIKE` resolves and remains intact.

---

### REQ-FIL-050: Asymmetric Handling-Gated Carriage Transition Priors & Direction-Agnostic Relocation Detector in `PhoneCarriageClassifier` (`ATT-9710`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-050`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-006`, `SYSREQ-TRK-010` — Enforces physical carriage transition plausibility in `PhoneCarriageClassifier.kt` so downhill coasting never triggers false `BIKE_FRONT_POCKET -> BIKE_JERSEY_BACK` swaps (`REQ-FIL-028`, `REQ-FIL-039`, `REQ-FIL-043`).
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PhoneCarriageClassifier.kt` (`<= 1,500` LoC, unchanged `@JvmOverloads` constructor ABI)
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Downhill coasting lowers thigh swing SD into `BIKE_JERSEY_BACK`'s envelope, causing false `4 s` flips unless improbable mid-motion swaps require either physical phone handling or sustained `60 s` dwell (`ATT-9710`).
- **Description**:
  1. *Direction-Agnostic Handling & Relocation Detector (`REQ-FIL-050.1`)*: `PhoneCarriageClassifier` SHALL track monotonic `lastHandlingEventMs` (`700 ms` debounce, distinct from `detectGlanceShift()`, shared `GravityShiftWindow` helper) triggered by non-cyclic gyro + gravity relocation (`>= 5.5 rad/s` & `>= 40°`), rigid flat-mount placement (`>= 52°`, `recSd <= 2.5°`, `recIncl <= 15°`), or gyro-free settled `>= 45°` shifts (plus gyro-only `>= 5.5 rad/s` fallback).
  2. *Asymmetric Handling-Gated Transition Dwell (`REQ-FIL-050.2`)*: Outside the initial `10 s` warmup refinement window, improbable mid-motion swaps (`BIKE_FRONT_POCKET -> BIKE_JERSEY_BACK`, `* <-> BIKE_HANDLEBAR`, `RUN_WAIST_HIP <-> RUN_BICEP_ARM`) SHALL apply normal dwell (`4 s` bike / `6 s` run) only when preceded within `15 s` by a handling event, else enforcing `60 s` fallback dwell.
  3. *Startup Refinement, Dismount & Glance Invariance (`REQ-FIL-050.3`)*: `PhoneCarriageClassifier` SHALL keep startup upgrades (`BIKE_JERSEY_BACK -> BIKE_FRONT_POCKET`, `4 s`), `STATIONARY`/`WALKING_TRANSITION` dismounts, cross-sport transitions, and verified wrist glances fast without handling prerequisites.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* `2026-11-22_081402.phone_raw.csv.gz` with two `~18 s` downhill coasting segments, *When* replayed, *Then* false `BIKE_JERSEY_BACK` drops from `6.0%` to `0.0%`.
  - *Given* a genuine phone relocation with `>= 5.5 rad/s` + `>= 40°` gravity shift, *When* settled for `4 s` (bike) or `6 s` (run), *Then* transition succeeds while pre-accumulated coasting bursts `< 4 s` do not flash.

---

### REQ-FIL-052: Hardened Waist-Belt-Immune `detectGlanceShift()` Geometry & Dual-Path Viewing Corroboration in `PhoneCarriageClassifier` (`ATT-9751`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-052`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-006`, `SYSREQ-TRK-010` — Hardens `PhoneCarriageClassifier.detectGlanceShift()` against waist-belt tilt drift causing `21 s` phantom `RUN_HANDHELD` bursts while preserving genuine screen glances (`REQ-FIL-039.2`).
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PhoneCarriageClassifier.kt` (`<= 1,500` LoC, unchanged `@JvmOverloads` ABI)
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Slow waist-belt sag (`15°–23°`) repeatedly fired `detectGlanceShift()`, causing phantom `21 s` `RUN_HANDHELD` bursts (`29.5%` on `2026-11-26_162202`); tightening inclination geometry and dual-path corroboration eliminates belt sag false positives (`ATT-9751`).
- **Description**:
  1. *Hardened Viewing-Geometry & Dual-Path `detectGlanceShift()` Guard (`REQ-FIL-052.1`)*: `PhoneCarriageClassifier.detectGlanceShift()` SHALL enforce `GLANCE_DEBOUNCE_MS = 700L` (ignoring invalid negative/retrograde timestamps) and trigger strictly when non-cyclic `deltaDeg >= 24.0°`, `recInclinationDeg <= 45.0°`, drop `>= 20.0°`, and either `maxGyro >= 4.5 rad/s` OR calm settled viewing (`recInclinationDeg <= 36.0° && recSdDeg <= 3.5°`).
  2. *Waist-Belt Tilt-Drift Immunity & Genuine Glance Preservation (`REQ-FIL-052.2`)*: Slow waist-belt/hip-pocket tilt drift (`recSdDeg >= 4.4°`, `maxGyro < 4.5 rad/s`) SHALL trigger zero false glances while both dynamic wrist glances (`<= 45°`, `>= 4.5 rad/s`) and calm flat holds (`<= 36°`, `recSdDeg <= 3.5°`) preserve immediate `0 ms` `RUN_HANDHELD` recognition.
  3. *Replay Accuracy & Cross-Sport Non-Regression Contract (`REQ-FIL-052.3`)*: Replaying `2026-11-26_162202.phone_raw.csv.gz` SHALL keep false `RUN_HANDHELD` share `< 3%` while preserving `WALKING_TRANSITION` stops (`1375–1623 s`, `2540–2586 s`) and archived Pixel 10 cycling/walking replay parity (`2026-11-22_081402`, `2026-11-23_*`).
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* Pixel 10 running replay `2026-11-26_162202.phone_raw.csv.gz`, *When* evaluated by `PhoneCarriageClassifier`, *Then* false `RUN_HANDHELD` drops from `29.5%` to `< 3%` with zero `21 s` belt-sag bursts while walk stops remain `WALKING_TRANSITION`.
  - *Given* either a dynamic wrist glance (`<= 45°`, `>= 4.5 rad/s`) or a settled flat hold (`<= 36°`, `recSdDeg <= 3.5°`), *Then* `detectGlanceShift()` fires immediately (`0 ms`).

---

### REQ-FIL-053: Trusted-Accuracy Gating for `PhoneCarriageClassifier` GNSS Speed Admission & Indoor Multipath Immunity (`ATT-9750`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-053`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-006`, `SYSREQ-TRK-010` — Gates `PhoneCarriageClassifier` `lastGnssSpeedMps` and `gnssSpeedSamples` admission on `isAccuracyTrusted(accuracyMeters)` (`<= 20.0 m`) to prevent indoor multipath flips to `BIKE_FRONT_POCKET` or `RUN_*` (`REQ-FIL-043.3`, `REQ-FIL-047.2`).
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PhoneCarriageClassifier.kt` (`<= 1,500` LoC, `@JvmOverloads` ABI preserved)
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Unfiltered coarse indoor `GNSS` multipath speed spikes (`2.18–4.45 m/s` at `acc = 29–65 m`) poisoned `lastGnssSpeedMps` and `gnssSpeedSamples`, causing false `BIKE_FRONT_POCKET` flips during indoor walking transitions (`ATT-9750`).
- **Description**:
  1. *Trusted-Accuracy Gating & Sub-Walking-Step Guard (`REQ-FIL-053.1`)*: `PhoneCarriageClassifier.ingestGnssSpeed()` SHALL admit `lastGnssSpeedMps` and `gnssSpeedSamples` strictly when `isAccuracyTrusted(accuracyMeters)` holds (`<= 20.0 m` or omitted `null`), pruning stale untrusted speeds and suppressing sub-walking step rates (`< 1.15 Hz`) when `effectiveSpeed == null`.
  2. *Indoor Multipath Walk Immunity & Wheel/Step Preservation (`REQ-FIL-053.2`)*: Slow indoor walks entering coarse multipath GNSS (`acc > 20.0 m` or non-finite accuracy) SHALL hold `WALKING_TRANSITION` without flipping to `BIKE_FRONT_POCKET` or `RUN_*`, while trusted canopy fixes (`<= 20.0 m`), active wheel hardware, and active running footstrikes remain unaffected.
  3. *Walk Replay & Cross-Sport Parity Contract (`REQ-FIL-053.3`)*: Replaying `2026-11-25_223826.phone_raw.csv.gz` SHALL emit `0 s` `BIKE_FRONT_POCKET` and `0 s` `RUN_*` during `t = 1658–1669 s` while preserving all existing cycling, running, and walking replay regressions.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* `2026-11-25_223826.phone_raw.csv.gz` encountering `29–65 m` coarse multipath spikes at `t = 1658–1661 s`, *When* evaluated, *Then* zero `BIKE_FRONT_POCKET` or `RUN_*` flips occur.
  - *Given* trusted GNSS (`<= 20.0 m`), moving wheel pulses, or active `>= 2.25 Hz` steps, *When* processed, *Then* normal carriage responsiveness stays intact.

---

### REQ-FIL-056: Physical Inclination & Outdoor Steering/Grade Calibration for Flat Handlebar Classification in `PhoneCarriageClassifier` (`ATT-9787`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-056`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-006`, `SYSREQ-TRK-010` — Recalibrates `PhoneCarriageClassifier` cycling carriage scoring (`scoreBikeHandlebar`, `scoreBikeJerseyBack`, `scoreBikeFrontPocket`) so flat/angled handlebar mounts classify reliably as `BIKE_HANDLEBAR` and downstream `SmartphoneImuCadenceEstimator` suppresses phantom handlebar cadence (`REQ-FIL-028.1`, `REQ-FIL-029.2`, `REQ-FIL-050.2`).
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PhoneCarriageClassifier.kt` (`<= 1,500` LoC, `@JvmOverloads` ABI preserved)
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Outdoor flat handlebar rides exhibited mild steering yaw (`0.21–0.28 rad/s`) and barometric climb trends (`0.22–0.32`) that outscored strict `BIKE_HANDLEBAR` limits in favor of `BIKE_JERSEY_BACK` (`ATT-9787`).
- **Description**:
  1. *Physical Inclination & Outdoor Steering/Grade Scoring Recalibration (`REQ-FIL-056.1`)*: `PhoneCarriageClassifier` SHALL score `BIKE_HANDLEBAR` primarily by physical near-horizontal inclination (`meanInclinationDeg < 18.0°`, `< 28.0°`, `< 35.0°`) combined with low swing SD (`< 3.8°`..`< 8.5°`), tolerating real outdoor steering yaw and grade changes without losing separation against upright back pockets.
  2. *Flat/Angled Handlebar Lock & Phantom Cadence Suppression (`REQ-FIL-056.2`)*: Outdoor flat (`~4°`), angled stem (`20°`), tilted aero (`32°`), and wind-gust handlebar mounts SHALL classify cleanly as `BIKE_HANDLEBAR`, guaranteeing `SmartphoneImuCadenceEstimator` suppresses phantom handlebar cycling cadence (`null`).
  3. *Empirical Replay Accuracy & Back-Pocket Parity Contract (`REQ-FIL-056.3`)*: Replaying `2026-11-27_060307.phone_raw.csv.gz` SHALL classify `> 95%` of riding ticks as `BIKE_HANDLEBAR` (`0.0%` `BIKE_JERSEY_BACK`), while back-pocket (`2026-11-26_202109`) and front-pocket (`2026-11-22_081402`) rides remain unaffected.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* `2026-11-27_060307.phone_raw.csv.gz` outdoor handlebar capture, *When* replayed, *Then* `> 95%` of riding ticks classify as `BIKE_HANDLEBAR` with zero phantom handlebar cadence.
  - *Given* archived upright back-pocket (`2026-11-26_202109`) and front-pocket (`2026-11-22_081402`) rides, *Then* `BIKE_HANDLEBAR` remains `0.0%`.

---

### REQ-FIL-057: Guard `PhoneCarriageClassifier` Cycling Footstrike Suppression Against Road-Vibration Accel ACF Spikes (`ATT-9786`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-057`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-006`, `SYSREQ-TRK-010` — Guards accel-only ACF footstrike admission in `PhoneCarriageClassifier` against cycling road-vibration / pedaling-harmonic spikes while preserving hardware `TYPE_STEP_DETECTOR` authority, permission-denied runners, high-impact trail step-batching gaps, and Triathlon T2 dismounts (`REQ-FIL-034.4`, `REQ-FIL-039.1`, `REQ-FIL-044.1`/`.2`).
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PhoneCarriageClassifier.kt`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Road bumps on cycling descents produced `2.25–4.0 Hz` accelerometer ACF harmonics while `TYPE_STEP_DETECTOR` stayed silent (`0 steps`), tripping the unguarded accel-only cycling mask and triggering false `BIKE -> RUN` detections (`ATT-9786`).
- **Description**:
  1. *Accel-Only Cycling Road-Vibration Guard (`REQ-FIL-057.1`)*: `PhoneCarriageClassifier` SHALL define `ACCEL_ONLY_CYCLING_GUARD_SPEED_MPS = 4.5` via `isAccelOnlyFootstrikeBlocked(effectiveSpeed, bikeSpeedEvalMps)` to ignore synthetic accelerometer-ACF footstrike echoes during high-speed (`>= 4.5 m/s`) cycling when hardware `TYPE_STEP_DETECTOR` registers zero steps.
  2. *Hardware-Step Authority & Runner/T2 Preservation (`REQ-FIL-057.2`)*: Hardware `TYPE_STEP_DETECTOR` cadence (`>= 2.25 Hz`) SHALL remain unconditionally authoritative across all speeds, while `hasActiveRunFootstrike(nowMs)` mirrors the `isAccelOnlyFootstrikeBlocked` guard without blocking permission-denied runners (`!stepDetectorRegistered`), trail batching gaps, or `< 4.5 m/s` `T2` dismounts.
  3. *Cycling Replay Parity Contract (`REQ-FIL-057.3`)*: Replaying `2026-11-26_202109.phone_raw.csv.gz` (`Norma #10`) SHALL emit zero `RUN_*` flips under cycling road-vibration harmonics while preserving existing running and brick-transition assertions.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* `2026-11-26_202109.phone_raw.csv.gz` hitting road bumps at `>= 4.5 m/s` with zero hardware `TYPE_STEP_DETECTOR` steps, *When* replayed, *Then* zero false `RUN_*` flips occur.
  - *Given* an active runner with denied step permissions (`!stepDetectorRegistered`) or `>= 2.25 Hz` hardware steps at `5.6 m/s`, *When* evaluated, *Then* `RUN_*` carriage and multisport detection stay fully active.

---

### REQ-FIL-059: On-Device Motorized Vehicle Driving Detection via GNSS, IMU, Grade & Sensor Fusion (`ATT-9834`, `ATT-10075`, `ATT-10469`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-059`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-006`, `SYSREQ-TRK-010` — Extends on-device 1-Hz odometry fusion (`VehicleDrivingDetector.kt`, `VehicleDrivingBridge.kt`, `BANALService.java`, `SpeedAndLocationDevice.java`, `SpeedAndLocationDevice_ATTFused.kt`) to detect forgotten-stop motorized vehicle driving offline across GPS, GoogleFused, and ATT_FUSED (`REQ-FIL-028`, `REQ-FIL-030`, `REQ-FIL-031`, `REQ-FIL-046`, `REQ-FIL-047`, `REQ-FIL-049`).
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `VehicleDrivingDetector.kt`, `PreDriveAnchorHistory.kt`, `VehicleDrivingBridge.kt`, `BANALService.java`, `ClockDevice.java`, `SpeedAndLocationDevice.java`, `SpeedAndLocationDevice_ATTFused.kt`, `OfflineTelemetryReplayHarness.kt`, `OfflineReplayModels.kt`
- **Localization Parity**: `100% 9-language parity verified`
- **Rationale**: Protects workout stats when athletes forget to stop recording before entering a car/train, operating strictly offline without Google Play Activity Recognition while rejecting steep alpine cycling descents and slow walking false triggers (`ATT-9834`, `ATT-10075`, `ATT-10469`).
- **Description**:
  1. *Pure-JVM 1-Hz Detector, Hardware/Footstrike Vetoes & Pre-Drive Sport Latch (`REQ-FIL-059.1`)*: `VehicleDrivingDetector` SHALL execute deterministically at `1 Hz` with zero external Play Services or persistence dependencies, strictly vetoing detection and clearing dwell on active external bike hardware (`cadence > 0`, `power > 0`, `wheelSpeed > 0.5`), active running footstrikes (`stepFreq >= 2.25 Hz`), or `BSportType.OTHER`.
  2. *Sport-Aware Speed, Datum-Safe Grade & Fast-Descent Immunity (`REQ-FIL-059.2`)*: Using fresh trusted GNSS fixes (`acc <= 25.0 m`, `speed <= 70.0 m/s`, age `<= 5 s`) and a datum-tagged elevation/distance grade ring (`>= 60 m` span), the detector SHALL corroborate motorized travel across sports via high speeds (`>= 13.5 m/s` cycling / `>= 9.0 m/s` running or steep-descent guards) while remaining immune to alpine bike descents (`grade <= -3%`).
  3. *Unpaused Dwell Confirmation, Spike Rejection & Pre-Drive Stop Anchor (`REQ-FIL-059.3`)*: `VehicleDrivingDetector` and `PreDriveAnchorHistory` (`300 s` history) SHALL accumulate unpaused moving dwell (`18 s` uncorroborated / `15 s` corroborated), reject isolated GNSS spikes, and resolve a backward-inflection stop anchor (`elapsedSec`, `lat`, `lon`, `confidence`) preceding vehicle acceleration.
  4. *Service Ownership, Multi-Device Support, Bridge & Dismissal Parity (`REQ-FIL-059.4`)*: `BANALService` SHALL drive `VehicleDrivingDetector` non-blockingly at `1 Hz` across `GPS`, `GoogleFused`, and `ATT_FUSED`, dispatch events cleanly through `VehicleDrivingBridge`, and honor user dismissals gracefully.
  5. *Offline Replayability & Telemetry Compatibility (`REQ-FIL-059.5`)*: `OfflineTelemetryReplayHarness` SHALL execute `VehicleDrivingDetector` at `1 Hz` and expose detection counts/events on `OfflineReplayScorecard` without altering persisted `PhoneCarriageMode` codes `-1..7` or `WorkoutSamples.db` schemas.
  6. *Footstrike-Latch Dwell & Cycling-Conflict Guard (`REQ-FIL-059.6`)*: Without active external run hardware, `VehicleDrivingDetector` SHALL guard against `BIKE` sport-context conflicts and confirm continuous unpaused running-footstrike absence (`3 s` / `5 s` latch dwell) before latching `establishedPreDriveSport = RUN`.
  7. *Bounded Corroborated `RUN -> BIKE` Recovery (`REQ-FIL-059.7`)*: `VehicleDrivingDetector` SHALL recover `establishedPreDriveSport` from `RUN` to `BIKE` strictly after `>= 30 s` of continuous unpaused corroborated cycling motion while resetting stale exit anchors cleanly.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* an athlete finishing a ride/run and driving away at `15 m/s` (`54 km/h`) without stopping tracking, *When* sustained past dwell confirmation, *Then* `VehicleDrivingDetector` fires with a pre-drive stop anchor prior to car boarding.
  - *Given* a steep `-7%` alpine bike descent at `16 m/s` or active `85 rpm` pedaling, *When* evaluated, *Then* zero false motorized vehicle trigger fires.

---

### REQ-FIL-061: Kinematics-Anchored Jacket Back Pocket Classification, Post-Mount Refinement & Baro Profile Alignment (`ATT-9856`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-061`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-006`, `SYSREQ-TRK-010` — Recalibrates `BIKE_JERSEY_BACK` vs `BIKE_FRONT_POCKET` scoring, post-mount cycling refinement, and `BIKE_JERSEY_BACK` barometric noise parameters across `PhoneCarriageClassifier.kt` and `PhoneCarriageMode.kt` (`REQ-FIL-028.1`, `REQ-FIL-028.3`, `REQ-FIL-050.2`, `REQ-FIL-056.1`).
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PhoneCarriageClassifier.kt`, `PhoneCarriageMode.kt`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Jacket rear pockets exhibit elevated `1.5–3.5 m/s` baro turbulence in torso upright posture (`28°–75°`); anchoring back-pocket classification on torso inclination/low swing SD and aligning `rBaro = 1.5` stabilizes back-pocket accuracy (`ATT-9856`).
- **Description**:
  1. *Kinematics-Anchored `BIKE_JERSEY_BACK` vs `BIKE_FRONT_POCKET` Scoring (`REQ-FIL-061.1`)*: `PhoneCarriageClassifier` SHALL anchor torso-pocket scoring on physical inclination (`28°–75°`) and restrained swing (`swingSdDeg in 1.2°..8.5°`) rather than penalizing heavy-fabric barometer turbulence against front thigh pockets.
  2. *Per-Leg Post-Mount Refinement & Bump-Resistant Dwell (`REQ-FIL-061.2`)*: Tracking `cyclingRegimeSinceMs` on transitions into cycling modes SHALL allow a bounded `15 s` post-mount refinement window (`BIKE_FRONT_POCKET <-> BIKE_JERSEY_BACK` at `4 s`) while requiring `6 s` sustained `BIKE_JERSEY_BACK -> BIKE_FRONT_POCKET` dwell afterward to absorb road-bump turbulence.
  3. *`BIKE_JERSEY_BACK` Barometric Profile Alignment (`REQ-FIL-061.3`)*: `PhoneCarriageMode.BIKE_JERSEY_BACK` SHALL configure `baroMedianWindowSize = 7`, `baroMaxSlewRateMps = 0.85`, `rBaroM2 = 1.5`, and `ertsBaroVarianceM2 = 1.5` while preserving codes `-1..7` and horizontal filtering contracts.
  4. *Empirical Back-Pocket Replay Parity Contract (`REQ-FIL-061.4`)*: Replaying Pixel 10 jacket-pocket sessions (`2026-11-28_114905`, `2026-11-28_090621`, `2026-11-26_202109`) SHALL classify `>= 75%` of riding ticks as `BIKE_JERSEY_BACK` (`0.0%` `BIKE_HANDLEBAR`, `0` `RUN_*` flips on `Norma #10`) while preserving `2026-11-22_081402` front-pocket fidelity.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* Pixel 10 back-pocket cycling captures (`2026-11-28_114905`, `2026-11-28_090621`, `2026-11-26_202109`), *When* replayed, *Then* `>= 75%` classify as `BIKE_JERSEY_BACK` with `0.0%` `BIKE_HANDLEBAR` and improved barometric spike resilience (`rBaro = 1.5`).

---

### REQ-FIL-062: Extend Cycling Accel-ACF Footstrike Guard to Post-Pause `WALKING_TRANSITION` Remounts (`ATT-9855`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-062`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-006`, `SYSREQ-TRK-010` — Extends `PhoneCarriageClassifier.isAccelOnlyFootstrikeBlocked()` cycling context guard across `WALKING_TRANSITION` remounts (`REQ-FIL-057.1`, `REQ-FIL-057.2`).
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PhoneCarriageClassifier.kt` (`<= 1,498 / 1,500` LoC, `@JvmOverloads` ABI unchanged)
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: After a mid-ride stop (`WALKING_TRANSITION`), remounting into `CYCLING` context caused initial road bumps (`>= 4.5 m/s`, zero hardware steps) to bypass the cycling accel-ACF footstrike guard because `committedMode` was not yet `isCyclingMode()` (`ATT-9855`).
- **Description**:
  1. *Post-Pause `WALKING_TRANSITION` Remount Coverage (`REQ-FIL-062.1`)*: `PhoneCarriageClassifier.isAccelOnlyFootstrikeBlocked()` SHALL activate whenever `committedMode.isCyclingMode()` OR `(sportHint == CYCLING && !committedMode.isRunningMode())` so post-pause cycling remounts from `WALKING_TRANSITION` ignore accel-only harmonic spikes above `4.5 m/s`.
  2. *Hardware-Step, Non-Cycling Sport & `T2` Preservation (`REQ-FIL-062.2`)*: Transitions from `WALKING_TRANSITION -> RUN_*` SHALL stay intact during `RUNNING` or `UNKNOWN` sport contexts, authentic hardware `TYPE_STEP_DETECTOR` footstrikes (`>= 2.25 Hz`), or slow `< 4.5 m/s` `T2` dismounts.
  3. *Carriage Taxonomy & Telemetry Parity Contract (`REQ-FIL-062.3`)*: Extending the remount guard SHALL preserve `PhoneCarriageMode` codes `-1..7` and cause zero UI, string, or database schema regressions.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a cyclist resuming riding from `WALKING_TRANSITION` in `CYCLING` sport context above `4.5 m/s` with `0` hardware steps, *When* road-bump accel harmonics occur, *Then* false `RUN_*` flips stay blocked (`0` flips) while genuine `< 4.5 m/s` `T2` runs still convert.

---

### REQ-FIL-067: Smartphone Hip-Belt Running Dynamics (Vertical Oscillation & Ground Contact Time) from 100 Hz `ACC+ROTVEC` (`ATT-9970`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-067`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-003`, `SYSREQ-TRK-010` — Extends unified `AttFusedDevice` smartphone IMU kinematics with pure-Kotlin `100 Hz` `ACC+ROTVEC` Vertical Oscillation and Ground Contact Time estimation gated strictly on `PhoneCarriageMode.RUN_WAIST_HIP` and running cadence `>= 130 spm` with explicit external RD sensor precedence (`ATT-9970`).
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `SmartphoneRunningDynamicsEstimator.kt`, `AttFusedRunningDynamicsController.kt`, `SmartphoneImuCadenceEstimator.kt`, `AttFusedDevice.kt`, `SpeedAndLocationDevice_ATTFused.kt`, `MySensorManager.java`, `DeviceType.java`; `@Volatile latestCadence`, `rdLock` leaf lock, Rule 52 lazy sensor lifecycle.
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Enables waist-belt runners without an external chest strap or footpod to capture real-time `VERTICAL_OSCILLATION` and `GROUND_CONTACT_TIME` from `100 Hz` IMU kinematics while deferring automatically to external RD hardware (`ATT-9970`).
- **Description**:
  1. *Pure-Kotlin 100 Hz `ACC+ROTVEC` Biomechanics DSP Core (`REQ-FIL-067.1`)*: `SmartphoneRunningDynamicsEstimator` SHALL project 3D acceleration onto world-vertical via orientation projection in pure Kotlin without hot-path heap allocations, resolving bounded Vertical Oscillation (`[5.0, 13.0] cm`) and `8.0 Hz` low-pass filtered Ground Contact Time (`[140, 400] ms`).
  2. *Strict `RUN_WAIST_HIP` & Cadence `>= 130 spm` Double Gating (`REQ-FIL-067.2`)*: Both `VERTICAL_OSCILLATION` and `GROUND_CONTACT_TIME` outputs SHALL require simultaneous `RUN_WAIST_HIP` carriage classification and effective running cadence `>= 130.0 spm`, clearing immediately whenever either gate fails or carriage shifts to hand/arm/bike/stop.
  3. *Unified `ATT_FUSED` Wiring & Lazy Sensor Lifecycle (`REQ-FIL-067.3`)*: `AttFusedRunningDynamicsController` SHALL integrate with both `AttFusedDevice` and `SpeedAndLocationDevice_ATTFused` under non-blocking leaf synchronization and lazily register/unregister `VERTICAL_OSCILLATION` and `GROUND_CONTACT_TIME` strictly upon valid active output.
  4. *External RD Precedence & Corpus Accuracy Contract (`REQ-FIL-067.4`)*: `MySensorManager` SHALL register `ATT_FUSED` behind `RUN_SPEED` and `HRM` (`RUNNING_DYNAMICS_PRIORITY`), matching `2026-11-26_162202` ground-truth envelopes without false waist-belt leaks during non-waist carries.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* 100-Hz `ACC+ROTVEC` waist-belt running telemetry (`>= 130 spm`), *When* processed by `SmartphoneRunningDynamicsEstimator`, *Then* bounded `VO` (`[5.0, 13.0] cm`) and `GCT` (`[140, 400] ms`) publish lazily and suppress immediately when shifting to `RUN_HANDHELD` or stopping.
  - *Given* an active external Polar H10 `HRM` or `RUN_SPEED` RD sensor paired alongside `ATT_FUSED`, *Then* the external hardware retains strict sensor priority.

---

### REQ-FIL-068: Tighten `BIKE_JERSEY_BACK` vs `BIKE_FRONT_POCKET` Separation via 3D `rawGyroRms` & Raised `swingSdDeg` Floor (`ATT-9990`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-068`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-006`, `SYSREQ-TRK-010` — Refines `BIKE_JERSEY_BACK` vs `BIKE_FRONT_POCKET` scoring in `PhoneCarriageClassifier.kt` using 3D `rawGyroRms` and a raised `swingSdDeg` boundary with graceful gyro-free degradation (`REQ-FIL-061.1`, `REQ-FIL-061.4`, `REQ-FIL-028.1`).
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PhoneCarriageClassifier.kt`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: In seated gravel/sprint climbs (`2026-12-01_155709`), torso sway nudged `swingSdDeg` past `8.5°` while rotational 3D `rawGyroRms` remained low (`< 1.0 rad/s`), distinguishing back-pocket torso lean from vigorous thigh pedaling (`>= 1.45 rad/s`) (`ATT-9990`).
- **Description**:
  1. *3D `rawGyroRms` Scoring & Raised `swingSdDeg` Boundary (`REQ-FIL-068.1`)*: `PhoneCarriageClassifier` SHALL incorporate 6-second 3D gyro magnitude RMS (`< 1.00 rad/s` favoring `BIKE_JERSEY_BACK`; `>= 1.45 rad/s` favoring `BIKE_FRONT_POCKET`) alongside a raised `swingSdDeg` separation envelope between torso pocket and thigh pedaling.
  2. *Graceful Gyro-Free Fallback (`REQ-FIL-068.2`)*: When `TYPE_GYROSCOPE` is absent or stale, `PhoneCarriageClassifier` SHALL separate back-pocket torso sway (`<= 11.3°`) from thigh-pocket pedaling (`>= 15.0°`) via inclination and swing SD alone without null-pointer or scoring instability.
  3. *16-Session Archived Corpus Parity Contract (`REQ-FIL-068.3`)*: Replaying the archived Pixel 10 corpus SHALL keep `2026-12-01_155709` `>= 90%` `BIKE_JERSEY_BACK` with zero mid-ride flips to `BIKE_FRONT_POCKET` while keeping `2026-12-01_161214` and `2026-11-22_081402` at `0.0%` `BIKE_JERSEY_BACK`.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* `2026-12-01_155709.phone_raw.csv.gz` back-pocket ride vs. `2026-12-01_161214` front-pocket ride, *When* replayed with or without gyro, *Then* `155709` achieves `>= 90%` `BIKE_JERSEY_BACK` (`0` swaps to front pocket) and `161214` maintains `0.0%` `BIKE_JERSEY_BACK`.

---

### REQ-FIL-073: Running Carriage Disambiguation (`RUN_HANDHELD` vs `RUN_WAIST_HIP`) via World-Z Sub-Harmonic Arm-Swing DFT & Option 4A Waist-Belt Glance Corroboration (`ATT-10009`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-073`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-006`, `SYSREQ-TRK-010` — Refines running carriage separation and Option `4A` waist-belt glance corroboration in `PhoneCarriageClassifier.kt` and extracted `PhoneCarriageModeScorer.kt` (`REQ-FIL-028.1`, `REQ-FIL-035.2`/`.3`, `REQ-FIL-039.2`/`.3`, `REQ-FIL-052.1`/`.2`).
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PhoneCarriageClassifier.kt`, `PhoneCarriageModeScorer.kt`, `ImuCadenceDsp.kt`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Handheld running held flat near hip level mimicked `RUN_WAIST_HIP` inclination/swing SD while real waist belts experienced brief `2 s` jostles; `0.5 * f_step` arm-swing sub-harmonic spectral detection cleanly separates arm carry from bilateral waist belts (`ATT-10009`).
- **Description**:
  1. *World-Vertical Sub-Harmonic Arm-Swing Feature Extraction (`REQ-FIL-073.1`)*: At `50 Hz`, `PhoneCarriageClassifier` SHALL project body acceleration onto fresh `ROTVEC` world `+Z` across an overflow-safe timestamp-contiguous Hann-window DFT ring (`worldZRing`, splicing resets across gaps) to extract unilateral `0.5 * f_step` arm-swing sub-harmonic energy vs. bilateral waist bounce.
  2. *Option `4A` Rear-Hip Glance Corroboration Guard (`REQ-FIL-073.2`)*: While committed to `RUN_WAIST_HIP`, `isGlanceActive` alone SHALL NOT force a zero-delay `0 ms` flip to `RUN_HANDHELD`, enforcing `2.0 s` corroborated glance confirmation (or `10.0 s` non-glance uncorroborated dwell) while preserving `0 ms` glances out of `RUN_BICEP_ARM` and `UNKNOWN`.
  3. *Extracted `PhoneCarriageModeScorer` Running Calibration (`REQ-FIL-073.3`)*: `PhoneCarriageModeScorer` SHALL preserve all cycling carriage scoring rules (`REQ-FIL-056`, `REQ-FIL-061`, `REQ-FIL-068`) unchanged while scoring sub-harmonic running features consistently across `RUN_WAIST_HIP`, `RUN_BICEP_ARM`, and `RUN_HANDHELD`.
  4. *Archived Corpus Parity & False-RD Elimination Contract (`REQ-FIL-073.4`)*: Replaying `2026-11-30_180637.phone_raw.csv.gz` SHALL achieve `>= 80%` `RUN_HANDHELD`, `< 5%` `RUN_WAIST_HIP`, and `> 85%` false hip-belt RD reduction while keeping `2026-12-02_190618` and `2026-11-26_162202` `>= 90%` `RUN_WAIST_HIP`.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* `2026-11-30_180637.phone_raw.csv.gz` handheld run vs. waist-belt runs `2026-12-02_190618` and `2026-11-26_162202`, *When* classified, *Then* `180637` stays `>= 80%` `RUN_HANDHELD` (`> 85%` false waist RD eliminated) and both waist-belt runs maintain `>= 90%` `RUN_WAIST_HIP`.

---

### REQ-FIL-075: Virtual `STEP_LENGTH` & `VERTICAL_RATIO` on `ATT_FUSED`, Post-Workout ERTS Refresh & `Laps.db` Running Dynamics Persistence (`ATT-10011`, `ATT-10387`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-075`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-003`, `SYSREQ-TRK-010`, `SYSREQ-DEX-001`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `AttFusedStepLengthEstimator.kt`, `AttFusedStepLengthController.kt`, `ErtsRunningDynamicsRecomputer.kt`, `MySensorManager.java`, `DeviceType.java`, `AttFusedCadenceController.kt`, `AttFusedDevice.kt`, `SpeedAndLocationDevice_ATTFused.kt`, `LiveWorkoutSession.java`, `LapsDatabaseManager.java`, `WorkoutRepository.kt`, `LapsDbHelper` (`DB_VERSION = 4` unchanged, zero `.ui.*` imports in DB layer)
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Completes the full Running Dynamics tuple (`STEP_LENGTH` and `VERTICAL_RATIO`) from fused speed, cadence, and vertical oscillation on `ATT_FUSED`, with post-workout ERTS recomputation and `Laps.db` summary persistence (`ATT-10011`, `ATT-10387`).
- **Description**:
  1. *Live Virtual `STEP_LENGTH` & `VERTICAL_RATIO` Estimator (`REQ-FIL-075.1`)*: `AttFusedStepLengthEstimator` SHALL compute causal growing-window `STEP_LENGTH` (`[0.40, 2.50] m` when speed `>= 1.0 m/s` and cadence `>= 65 spm`) and bounded `VERTICAL_RATIO` (`VO / SL`), registering/publishing lazily under dual-device horizontal lifecycles without division-by-zero singularities.
  2. *Hardware Priority Override & `DeviceType` Attribution (`REQ-FIL-075.2`)*: `MySensorManager` (`RUN_SPEED > HRM > ATT_FUSED`) and `DeviceType` SHALL enforce hardware priority over `ATT_FUSED` across `STEP_LENGTH` and `VERTICAL_RATIO` while listing `ATT_FUSED` cleanly in sensor source pickers without inventing unsupported `HRM` `STEP_LENGTH` entries.
  3. *Post-Workout ERTS Refresh & `Laps.db` Running Dynamics Persistence (`REQ-FIL-075.3`)*: `ErtsRunningDynamicsRecomputer` and `LapsDatabaseManager` SHALL recompute smoothed `STEP_LENGTH` and `VERTICAL_RATIO` channels during ERTS runs (respecting existing hardware columns) while persisting all 5 `LapRunningDynamics` averages cleanly in `Laps.db` v4 via backward-compatible overloads.
  4. *Schema & Persistence Contract Parity (`REQ-FIL-075.4`)*: Running dynamics estimation and ERTS refresh SHALL preserve `Laps.db` schema v4 (`0` schema bumps), maintain strict non-UI layering in database packages, and keep workout export and legacy single-sport lap behavior invariant.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* running speed `3.2 m/s`, cadence `170 spm`, and `VO = 9.0 cm`, *When* evaluated by `AttFusedStepLengthEstimator` and persisted via `LapsDatabaseManager`, *Then* `STEP_LENGTH` (`~1.13 m`) and `VERTICAL_RATIO` (`~8.0%`) fall cleanly in physical bounds and save into `Laps.db` v4.

---

### REQ-FIL-079: Harmonize Smartphone vs Polar H10 VO & GCT Calibration, Damp Waist-Belt VO Whip & Prevent Brief `RUN_HANDHELD` Dropouts (`ATT-10361`, `ATT-10627`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-079`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-003`, `SYSREQ-TRK-006`, `SYSREQ-TRK-010` — Harmonizes live smartphone (`ATT_FUSED`) and Polar H10 Running Dynamics calibration and waist-belt carriage continuity without modifying external sensor protocols, permissions, or UI (`REQ-FIL-067`, `REQ-FIL-073`, `REQ-SET-116`).
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `SmartphoneRunningDynamicsEstimator.kt`, `SmartphoneRunningDynamicsDsp.kt`, `PolarH10RunningDynamicsEstimator.kt`, `PhoneCarriageClassifier.kt`, `PhoneCarriageModeScorer.kt`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Harmonizes `ATT_FUSED` and Polar H10 ground-contact / vertical-oscillation physics via shared Cavagna positive-impulse GCT and carriage-rigidity waist-to-sternum VO calibration while suppressing elastic belt-whip overestimation and brief false `RUN_HANDHELD` dropouts (`ATT-10361`, `ATT-10627`).
- **Description**:
  1. *Gravity-Consistent `ROTVEC` Alignment & Harmonized Cavagna Positive-Impulse GCT Parity (`REQ-FIL-079.1`)*: `SmartphoneRunningDynamicsEstimator` and `PolarH10RunningDynamicsEstimator` SHALL apply Schmitt-hysteresis gravity-consistent `ROTVEC` vertical projection (with clean reset hygiene) and harmonized `8.0 Hz` Cavagna positive-impulse flight-time GCT estimation (keeping bilateral ground-contact-balance stance boundary tracking decoupled) so smartphone and Polar H10 GCT agree tightly in both mean and step-to-step dynamics across flat and hilly running while preserving physiological speed and grade responses.
  2. *Carriage-Rigidity Waist-to-Sternum VO Calibration & Elastic Belt-Whip Damping (`REQ-FIL-079.2`)*: `SmartphoneRunningDynamicsDsp` and `SmartphoneRunningDynamicsEstimator` SHALL apply a `+7.0%` pelvis-to-sternum vertical-oscillation calibration gain during rigidly coupled waist-belt running (tracked via a bounded carriage-rigidity harmonic-excess estimator reset on standstill, walking, or carriage exit) while smoothly transitioning via a `C^0`-continuous blend to higher-harmonic elastic belt-whip damping during loose-pocket running so rigid front waist-belt VO tracks chest-strap VO within `|bias| <= 0.40 cm`, `MAE <= 0.55 cm`, and `r >= 0.89` without regressing rear-pocket whip attenuation (`|bias| <= 0.60 cm`, `MAE <= 0.80 cm`, `r >= 0.80`).
  3. *Drift-Immune `worldZ` & Pelvis-Locked Continuity Guard (`REQ-FIL-079.3`)*: `PhoneCarriageClassifier` and `PhoneCarriageModeScorer` SHALL enforce Schmitt-hysteresis freshness gating on `worldZ` projection plus pelvis-locked `subHarmonicRatio` continuity to eliminate brief false `RUN_HANDHELD` dropouts during sustained waist-belt running.
- **Chesterton's Fence (`REQ-PRO-022`)**:
  - **Original Requirement ID & Target**: `REQ-FIL-079` clauses `.1` and `.2` (`ATT-10361` Phone/H10 GCT parity and waist-belt VO whip damping).
  - **Historical Origin & Commit Trace**: `28d482eb` (`ATT-10361`), `22b86802` (`ATT-10480`).
  - **Root Reason for Existing Formulation**: `ATT-10361` tuned `hiRatio > 0.60` whip damping without rigid-pelvis VO calibration on rear-pocket capture `#8` and retained amplitude-coupled `0.168`-relative GCT on Polar H10, which collapsed uphill GCT and capped rigid front-belt phone-vs-H10 correlation at `r = 0.29` while biasing front-belt VO by `−0.74 cm`.
  - **Preservation of Core Invariants**: Retains `ROTVEC` Schmitt alignment, `RUN_WAIST_HIP` + `>= 130 spm` double gate, `0` non-waist leaks, rear-pocket `#8` VO whip attenuation (`|bias| <= 0.60 cm`, `MAE <= 0.80 cm`, `r >= 0.80`), Polar H10 `236..248 ms` 2-ms monotonicity & `PolarH10GroundContactBalanceTracker` (`TST-SET-149`), `PhoneCarriageClassifier` untouched, and `0` UI/string/DB edits.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* paired dual-sensor smartphone (`ATT_FUSED`) and Polar H10 chest strap telemetry across rigid front waist belts (`2026-12-16_182445`, `2026-12-14_164520`, `#9`, `12-12`, `#55`) and loose rear hip pocket (`#8`), *When* processed side by side, *Then* harmonized GCT achieves `r >= 0.55`, `MAE <= 8.0 ms`, `|bias| <= 5.0 ms` on `2026-12-16_182445` and calibrated VO achieves `|bias| <= 0.40 cm`, `MAE <= 0.55 cm`, `r >= 0.89` while high-whip elastic belts remain accurately damped and immune to transient `RUN_HANDHELD` flickers.

---

### REQ-FIL-080: Bilateral Ground Contact Balance (`% L / % R`) Estimation for `ATT_FUSED` Smartphone Waist-Belt Running (`ATT-10410`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-080`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-003`, `SYSREQ-TRK-006`, `SYSREQ-TRK-010` — Extends `ATT_FUSED` smartphone waist-belt running dynamics with confidence-gated bilateral Ground Contact Balance (`% L / % R`) without introducing new Android permissions, hardware sensors, RF protocols, or UI strings (`REQ-FIL-067`, `REQ-FIL-079`).
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `SmartphoneGroundContactBalanceEstimator.kt`, `SmartphoneRunningDynamicsEstimator.kt`, `AttFusedRunningDynamicsController.kt`, `AttFusedDeviceHardwareHelper.kt`, `AttFusedDevice.kt`, `SpeedAndLocationDevice_ATTFused.kt`, `DeviceType.java`, `MySensorManager.java`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Adds bilateral `GROUND_CONTACT_BALANCE` (`% L / % R`) to smartphone `RUN_WAIST_HIP` running dynamics using pelvic yaw + midline AP->ML coherence (Mode A) or magnetometer-referenced world-lateral projection (Mode B), suppressing cleanly whenever heading or stance symmetry confidence drops (`ATT-10410`).
- **Description**:
  1. *Rotation-Invariant Bilateral Classification & Dual-Mode Schmitt Confidence Gate (`REQ-FIL-080.1`)*: `SmartphoneGroundContactBalanceEstimator` SHALL compute clamped rolling bilateral Ground Contact Balance (`[40.0, 60.0]% L` at `0.1%` precision across `8`-step L/R buffers, min `3` steps/side) via Mode A (`omega_Up` + midline AP->ML coherence) or Mode B (`TYPE_ROTATION_VECTOR` world-yaw projection), emitting a single non-repeating `null` suppression transition immediately when `mode != RUN_WAIST_HIP`, cadence `< 130 spm`, standstill/gap `> 500 ms`, or invalid/stale heading (`speed < 1.2 m/s`, `!isStationary` violated) occurs.
  2. *Lowest-Priority `ATT_FUSED` Lifecycle & Hardware Wiring (`REQ-FIL-080.2`)*: `AttFusedRunningDynamicsController` SHALL lazily register/publish/unregister `SensorType.GROUND_CONTACT_BALANCE` behind `RUN_SPEED > HRM > ATT_FUSED` in `MySensorManager`, forwarding gyro, `isWorldYawReferenced`, EKF heading, post-location speed, and stationary state cleanly across both `ATT_FUSED` devices.
  3. *Empirical Corpus Accuracy & Off-Center Suppression Contract (`REQ-FIL-080.3`)*: Replaying `#8` (`2026-12-07_173436`) SHALL track Polar H10 200-Hz GCTB (`|bias| <= 1.0%`, `MAE <= 1.0%`, `r >= 0.55`, `>= 50%` coverage, `0` `nonWaistLeaks`), keep `#47` mean GCTB in `[49.5%, 52.0%]`, and suppress off-center `#55` cleanly (`< 5%` publication).
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* asymmetric running (`52.0% L` / `48.0% L`) in Mode A or Mode B under `RUN_WAIST_HIP` (`>= 130 spm`, `speed >= 1.2 m/s`), *When* processed, *Then* `latestGroundContactBalancePct` converges within `±0.5%` and emits a single `null` transition on stale heading or invalid cadence.
  - *Given* `#8`, `#47`, `#55`, and `#46` replays, *Then* `#8` tracks Polar H10 within `|bias| <= 1.0%` & `MAE <= 1.0%`, `#55` suppresses `< 5%`, and `#46` emits `0` values.

---
## 5. Post-Workout ERTS Recomputation & Physical Smoothing

### REQ-FIL-021: Post-Workout ERTS `VERTICAL_SPEED` `m/h` Unit Conversion, Clamping & Integer Persistence [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-021`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-008`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ErtsPostWorkoutRecomputer.kt`, `SensorType.java`, `docs/architecture/sensor_units.md` (`bindColumnValue()` SQLite integer binding)
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: `SensorType.VERTICAL_SPEED` specifies `INTEGER` `m/h` clamped to `[-3000, 3000]` (`REQ-TRK-083`); `ErtsPostWorkoutRecomputer` previously wrote raw `m/s` values directly into SQLite (`ATT-8577`).
- **Description**:
  1. *`m/s` to `m/h` Conversion, Clamping & Integer Persistence (`REQ-FIL-021.1`)*: `ErtsPostWorkoutRecomputer.bindColumnValue()` SHALL convert smoothed `verticalSpeedMps * 3600.0`, clamp to `[-3000.0, 3000.0]` `m/h`, round to `Long`, and bind null when absent while keeping `SmoothedAltitudeSlopePoint.verticalSpeedMps` in `m/s`, canonical column scoping, device-attributed column immutability, `SLOPE`, `KEY_POST_WORKOUT_ERTS_SMOOTHING = false` default, and `SensorType` enums unchanged.
  2. *Canonical Unit Documentation Synchronization (`REQ-FIL-021.2`)*: `SensorType.java` and `docs/architecture/sensor_units.md` SHALL document the `m/h` persistence contract and retain the `ATT-8577` resolution reference.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* smoothed `verticalSpeedMps = +0.25 m/s` (or `-0.25 m/s`, or `±3.0 m/s`), *When* `ErtsPostWorkoutRecomputer.recomputeWorkout()` updates `WorkoutSamples.db`, *Then* `VERTICAL_SPEED` stores `900` (`-900`, `+3000`, `-3000`) `m/h` as integer values with null inputs and device-attributed columns preserved.

---

### REQ-FIL-025: Post-Workout ERTS Running-Pace Heading Anchoring, 1-Hz Yaw-Rate Anti-Aliasing, Symmetric Sanity Bounds & Laps.db Sync [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-025`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-005`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ExtendedRtsOdometrySmoother.kt`, `UnicycleOdometryEkf.kt`, `ErtsPostWorkoutRecomputer.kt`, `LapsDatabaseManager.java`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Replaces hardcoded `PI / 2.0` ERTS start heading, mitigates 1-Hz gyro aliasing, bounds runaway/collapsed ERTS totals, and keeps `Laps.db` distances consistent with smoothed tracks (`ATT-8802`).
- **Description**:
  1. *Offline ERTS Heading Initialization & Running-Pace Displacement Anchoring (`REQ-FIL-025.1`)*: `ExtendedRtsOdometrySmoother.smoothSamples()` SHALL initialize heading from the first valid GNSS displacement chord or moving GNSS bearing (falling back to `PI / 2.0` only when no valid chord exists) and anchor running-pace segments (`>= 0.8 m/s`) while leaving live `UnicycleOdometryEkf.MIN_DOPPLER_SPEED_MPS` (`3.0 m/s`) intact.
  2. *1-Hz Yaw-Rate Snapshot Anti-Aliasing & Non-Negative Velocity Guard (`REQ-FIL-025.2`)*: `ExtendedRtsOdometrySmoother` SHALL attenuate high-frequency 1-Hz yaw-rate aliasing via inflated process uncertainty and prevent non-physical negative velocity state collapse (`x[2] < 0`) during active motion.
  3. *Symmetric ERTS Odometry Sanity Bounds & Live Column Preservation (`REQ-FIL-025.3`)*: `ErtsPostWorkoutRecomputer.isOdometrySane()` SHALL enforce pause-aware symmetric lower and upper distance divergence bounds against raw distance while preserving live `att_fused` canonical and device-attributed columns (`REQ-FIL-017.3`).
  4. *Post-Workout `Laps.db` Synchronization (`REQ-FIL-025.4`)*: Whenever smoothed odometry totals commit to `WorkoutSummaries.db`, `ErtsPostWorkoutRecomputer` SHALL synchronize `Laps.db` lap distances and average speeds from smoothed `LAP_NR` segments (with deterministic proportional fallback when per-lap boundaries are missing).
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a running session heading southwest (`~225°`) at `~2.2 m/s`, *When* processed by `ExtendedRtsOdometrySmoother`, *Then* initial heading anchors accurately to the southwest chord without `0.0 m/s` velocity collapse, and `Laps.db` updates consistently with `WorkoutSummaries.db`.

---

### REQ-FIL-027: Post-Workout ERTS Monotonic Timing, Stationary Indoor Pinning, Jeans-Pocket Gyro/Baro Filtering, Lap Distance Sync & Stream Subsampling [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-027`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-005`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ErtsPostWorkoutRecomputer.kt`, `SpeedAndLocationDevice_ATTFused.kt`, `ExtendedRtsOdometrySmoother.kt`, `LapsDatabaseManager.java`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Eliminates indoor stationary drift during pauses/errand stops, stabilizes 1-Hz `WORLD_YAW_RATE_radps`, synchronizes `DISTANCE_m_LAP`, and preserves clean summary streams (`ATT-8880`).
- **Description**:
  1. *Monotonic `timestampMs` Reconstruction (`REQ-FIL-027.1`)*: `ErtsPostWorkoutRecomputer.readWorkoutSamples()` SHALL reconstruct strictly monotonic timestamps anchored to `SensorType.TIME_TOTAL` and the initial UTC epoch (falling back monotonically `+1000 ms` per step when `TIME_TOTAL` is absent or flat) while preserving real pause gaps.
  2. *Rolling 1.0-s Time-Weighted Mean `WORLD_YAW_RATE_radps` (`REQ-FIL-027.2`)*: Live horizontal fusion SHALL emit immediate sample-1 `WORLD_YAW_RATE_radps` (`0.1 rad/s` contract) followed by rolling `1.0 s` time-weighted mean yaw-rate updates, resetting accumulators cleanly across lifecycle teardown.
  3. *Stationary Indoor-Stop Pinning & Cross-Covariance Decoupling (`REQ-FIL-027.3`)*: `ExtendedRtsOdometrySmoother` SHALL detect stationary epochs (`speed <= 0.05 m/s` without moving wheel pulses), apply zero-velocity updates, and decouple velocity/position transition cross-covariance during smoothing without breaking tunnel wheel-active overrides.
  4. *`DISTANCE_m_LAP` Sync & Summary Stream Subsampling Parity (`REQ-FIL-027.4`)*: `ErtsPostWorkoutRecomputer` SHALL recompute canonical `DISTANCE_m_LAP` aligned at `LAP_NR` boundaries alongside `Laps.db` and persist simplified valid track streams to `WorkoutSummaries.db`.
  5. *9-Locale Raw Barometer Pre-Filtering & `2.0 m` Hysteresis (`REQ-FIL-027.5`)*: `ErtsPostWorkoutRecomputer` SHALL select raw 9-locale barometer altitude columns pre-filtered via `BarometricAltitudeFilter.filterSlewOnly()` (falling back to `ALTITUDE` only when absent) and enforce `2.0 m` ascent/descent hysteresis in `ExtendedRtsAltitudeSlopeSmoother` while keeping raw device telemetry columns untouched.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a workout with indoor stationary stops and multi-lap boundaries, *When* processed by `ErtsPostWorkoutRecomputer`, *Then* timestamps advance monotonically, indoor drift pins cleanly, `DISTANCE_m_LAP` resets at each `LAP_NR`, and live `0.1 rad/s` sample-1 behavior holds.

---

### REQ-FIL-032: Post-Workout ERTS Beat-Immune 1-Hz Timestamping, Authoritative speedAverage_mps Parity & Stationary Indoor Coordinate Pinning [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-032`
- **System Requirement(s)**: `SYSREQ-TRK-003`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ErtsPostWorkoutRecomputer.kt`, `ExtendedRtsOdometrySmoother.kt`, `UnicycleOdometryEkf.kt`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Prevents 1-Hz wall-clock sampling beat jitter from fabricating false pause splits, keeps `SPEED_AVERAGE_mps` consistent with `TIME_ACTIVE_s`, and freezes `[E, N]` coordinates to `0.00 m` Haversine drift at indoor stops (`ATT-8955`).
- **Description**:
  1. *Beat-Immune 1-Hz Timestamp Reconstruction (`REQ-FIL-032.1`)*: `ErtsPostWorkoutRecomputer` SHALL trigger pause splits strictly on genuine `> 5_000 ms` elapsed pauses rather than 1-Hz timer beat jitter on flat-second `TIME_TOTAL` ticks.
  2. *Authoritative `speedAverage_mps` & `ExtremaType.AVG(SPEED_mps)` Parity (`REQ-FIL-032.2`)*: `ErtsPostWorkoutRecomputer` SHALL compute one unified finite average speed (`totalDistance / TIME_ACTIVE_s` when `TIME_ACTIVE_s > 0`, matching `TrackerService`) across both `WorkoutSummaries.SPEED_AVERAGE_mps` and `ExtremumValues(SPEED_mps, AVG)`.
  3. *Stationary `[E, N]` Covariance Freeze & Backward RTS Coordinate Pinning (`REQ-FIL-032.3`)*: `UnicycleOdometryEkf.predict(isStationary)` and `ExtendedRtsOdometrySmoother` SHALL freeze `[E, N]` position prediction/process noise during `isStationary` steps and pin consecutive stationary smoothed coordinates (`0.00 m` Haversine drift) while keeping heading propagation positive-definite.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* 1-Hz `TIME_TOTAL` rows with minor clock jitter (`<= 5 s`) and an indoor stationary block, *When* smoothed via `ExtendedRtsOdometrySmoother`, *Then* zero spurious pause splits fire, average speed matches `totalDistance / TIME_ACTIVE_s`, and stationary coordinates exhibit `0.00 m` drift.

---

### REQ-FIL-033: Post-Workout ERTS Altitude/Slope DEM Grid-Step Decoupling, Contractive OU Standstill Decay, Barometer-Free Fallback & Speed-Coupled Slew Limit [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-033`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-008`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ExtendedRtsAltitudeSlopeSmoother.kt`, `BarometricAltitudeFilter.kt`, `ErtsPostWorkoutRecomputer.kt`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Prevents SRTM DEM `1–5 m` horizontal steps from biasing smoothed grade, avoids sharp slope discontinuities during standstill decay, supports dynamic descent-speed barometric slew limits, and handles barometer-free streams cleanly (`ATT-8956`).
- **Description**:
  1. *DEM Grid-Step Slope Decoupling, Contractive OU Standstill Decay & Joseph Covariance (`REQ-FIL-033.1`)*: `ExtendedRtsAltitudeSlopeSmoother` SHALL bound physical slope within `±0.35` (`±35%`), cap moving slope variance (`0.015`), apply continuous Ornstein-Uhlenbeck standstill decay (`alpha = exp(-dtSec / 2.5)` after `>= 2.0 s`), decouple DEM reference updates from slope (`k1 = 0.0`) whenever barometric telemetry exists, and update 3×3 covariance cleanly via exact Joseph form.
  2. *Speed-Coupled Barometric Slew Limiting (`REQ-FIL-033.2`)*: `BarometricAltitudeFilter` SHALL apply speed-coupled dynamic slew limits (`max(safeBase, 0.25 * clampedSpeed)`, capping finite speed at `35.0 m/s` and guarding `NaN`/`<= 0` speed to `safeBase`) during `ErtsPostWorkoutRecomputer` baro pre-filtering without mutating configured base limits.
  3. *Barometer-Free Fallback & NaN/Leading-Null Immunity (`REQ-FIL-033.3`)*: On barometer-free DEM/GPS tracks, `ExtendedRtsAltitudeSlopeSmoother` SHALL allow damped slope updates and scan sequentially for finite initial reference/raw altitudes (`NaN` and leading-null safe).
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* barometric + DEM tracking across steep climbs/descents and multi-second standstills, *When* smoothed via `ExtendedRtsAltitudeSlopeSmoother`, *Then* slope stays within `±35%`, DEM grid jumps do not spike grade, standstill slope decays smoothly, and barometer-free streams initialize without NaN.

---

### REQ-FIL-045: Post-Workout ERTS Pause-Gap Zero-Distance Integration & Segment-Independent EKF/RTS Decoupling (`ATT-9242`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-045`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-005`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ErtsPostWorkoutRecomputer.kt`, `ExtendedRtsOdometrySmoother.kt`, `ExtendedRtsAltitudeSlopeSmoother.kt`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Eliminates phantom pause-gap `v * dt_pause` distance and elevation smearing across long `PAUSED` intervals (`1,000 s+`) by splitting ERTS smoothing into contiguous active segments (`ATT-9242`).
- **Description**:
  1. *Pause-Aware Timing Reconstruction (`REQ-FIL-045.1`)*: `ErtsPostWorkoutRecomputer` SHALL read `SensorType.TIME_ACTIVE` alongside `TIME_TOTAL` and `time` to flag authentic pause boundaries (`> 5_000 ms` elapsed wall/active gaps) deterministically on track samples.
  2. *Segment-Independent Odometry ERTS Smoothing & Zero Pause Distance (`REQ-FIL-045.2`)*: `ExtendedRtsOdometrySmoother` SHALL partition telemetry at pause boundaries (`> 5_000 ms` or explicit pause flags) into independent active EKF/RTS segments with `0.0 m` distance integration across pauses.
  3. *Segment-Independent Altitude/Slope ERTS Smoothing & Continuity (`REQ-FIL-045.3`)*: `ExtendedRtsAltitudeSlopeSmoother` SHALL partition altitude/slope streams into independent contiguous segments at pause boundaries while preserving cumulative ascent/descent continuity across resumed legs.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a workout containing a `1,200 s` pause between moving legs, *When* reprocessed by `ErtsPostWorkoutRecomputer`, *Then* `0.0 m` distance integrates across the pause boundary and pre-pause states do not bleed across the gap.

---

### REQ-FIL-055: Sport-Aware Legacy Carriage Fallback & Pause-Bounded Persisted-Mode Borrowing in `ErtsPostWorkoutRecomputer` (`ATT-9748`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-055`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-010`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ErtsPostWorkoutRecomputer.kt` (`<= 1,500` LoC, unchanged public ABI, `REQ-FIL-017.3` column immutability)
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Legacy running tracks recorded without persisted `ACTIVITY_AND_CARRIAGE_MODE` defaulted to high-variance cycling `BIKE_FRONT_POCKET` barometric smoothing and allowed adjacent carriage modes to bleed across pause boundaries (`ATT-9748`).
- **Description**:
  1. *Authoritative Workout `BSportType` Resolution (`REQ-FIL-055.1`)*: Before resolving carriage modes, `ErtsPostWorkoutRecomputer` SHALL parse persisted `WorkoutSummaries.B_SPORT` safely to infer `BSportType` (`RUN`, `BIKE`, `OTHER`, `UNKNOWN`).
  2. *Sport-Aware Fallback & Pause-Bounded Adjacent Borrowing (`REQ-FIL-055.2`)*: `resolveCarriageModesAndFilterBaro()` SHALL preserve recorded carriage modes and stationary flags, select `RUN_WAIST_HIP` on moving legacy `RUN` workouts (instead of `BIKE_FRONT_POCKET`), and bound adjacent mode borrowing strictly within the same contiguous non-pause segment.
  3. *Recomputer Backward Compatibility Contract (`REQ-FIL-055.3`)*: Default `BSportType.UNKNOWN` overloads, existing `recomputeWorkout()` contracts, and immutable raw device telemetry columns (`REQ-FIL-017.3`) SHALL remain strictly preserved.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a legacy `RUN` workout lacking persisted `ACTIVITY_AND_CARRIAGE_MODE` and an active track split by a pause gap, *When* reprocessed by `ErtsPostWorkoutRecomputer`, *Then* moving epochs infer `RUN_WAIST_HIP` and mode borrowing never crosses pause boundaries.

---

### REQ-FIL-060: Post-Workout ERTS Cross-Pause Altitude Continuity & Drift-Gated Bias Equilibration (`ATT-9857`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-060`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-008`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ExtendedRtsAltitudeSlopeSmoother.kt`, `ErtsPostWorkoutRecomputer.kt`, `GeoUtils.kt`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Segment-independent pauses (`REQ-FIL-045.3`) allowed DEM quantization steps or indoor pauses to shift resumed altitude and inflate phantom post-pause ascent/descent (`ATT-9857`).
- **Description**:
  1. *Same-Location Pause Continuity Prior & Relocation Discrimination (`REQ-FIL-060.1`)*: Across pause boundaries (`segmentIndex > 0`), `ExtendedRtsAltitudeSlopeSmoother` SHALL classify same-location pauses vs. spatial relocations and inject smooth continuity priors from pre-pause elevation without smearing true relocated starts.
  2. *Window-Bounded Bias Equilibration (`REQ-FIL-060.2`)*: On same-location resumed legs, the smoother SHALL measure bounded 5-sample median barometric drift (`<= 180 s` post-pause window, DEM-cliff and direct-reset safe) to equilibrate barometric bias across stops smoothly.
  3. *Continuous Pause Hysteresis Anchor Carryover & Relocation Reset (`REQ-FIL-060.3`)*: Same-location resumed legs within `1.5 m` boundary continuity during motion SHALL preserve pre-pause hysteresis `anchorAlt` across stops while relocations reset anchor tracking cleanly.
  4. *Null-Island & Pause Displacement Wiring (`REQ-FIL-060.4`)*: `ErtsPostWorkoutRecomputer` SHALL compute Haversine pause displacement via `GeoUtils` with explicit Null-Island `(0.0, 0.0)` and finiteness guards.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a workout pausing at the same trailhead and resuming after barometric drift (vs. transporting `5 km` during a pause), *When* smoothed by `ExtendedRtsAltitudeSlopeSmoother`, *Then* the same-location resume eliminates phantom step jumps and keeps hysteresis continuity while relocation resets cleanly.

---

### REQ-FIL-076: ERTS Cross-Pause Barometric-Bias Coupling, Calibrated Wheel Arc-Length Preservation & MSL Geoid Reference Hygiene (`ATT-10321`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-076`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-008`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ExtendedRtsAltitudeSlopeSmoother.kt`, `ExtendedRtsOdometrySmoother.kt`, `ErtsPostWorkoutRecomputer.kt`, `MslAltitudeResolver.kt`, `Egm96GeoidModel.kt` (`<= 140` LoC), `AttFusedDeviceHardwareHelper.kt`, `AttFusedDevice.kt`, `AttFusedHorizontalController.kt`, `SpeedAndLocationDevice.java`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Weights GPS reference variance cleanly against DEM, preserves calibrated wheel circumference arc lengths across ERTS curves, and removes `+48 m` WGS84 ellipsoid vs. EGM96 MSL geoid biases across Android API 26–33 devices (`ATT-10321`).
- **Description**:
  1. *Accuracy-Weighted GPS Reference Variance & Cross-Pause Bias Coupling (`REQ-FIL-076.1`)*: `RawAltitudeSample` SHALL propagate `referenceIsGps` and `referenceAccuracyMeters` so `ExtendedRtsAltitudeSlopeSmoother` scales GPS reference uncertainty cleanly by accuracy and couples `b_baro` smoothly across same-location pauses.
  2. *Calibrated Hardware Wheel-Odometry Arc-Length Preservation in ERTS (`REQ-FIL-076.2`)*: During non-stationary validated hardware wheel-speed intervals, `ExtendedRtsOdometrySmoother` SHALL preserve calibrated wheel arc-length continuity across turns without flattening distance toward noisy chord shortcuts.
  3. *4-Tier MSL Geoid Reference Hygiene & API 26–33 Parity (`REQ-FIL-076.3`)*: `MslAltitudeResolver` and pure-Kotlin offline `Egm96GeoidModel` SHALL convert raw WGS84 ellipsoidal GNSS altitudes consistently to EGM96 Mean Sea Level (`0` main-thread disk I/O, pure-JVM safe) across both live and ERTS pipelines.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* raw WGS84 GNSS altitude on an API < 34 device lacking `hasMslAltitude()`, *When* resolved through `MslAltitudeResolver` and `Egm96GeoidModel`, *Then* output aligns within EGM96 MSL (`~48 m` Central Europe geoid separation eliminated) consistently across live and ERTS runs.

---

### REQ-FIL-077: ATT Fused Post-Workout ERTS Canopy/Standstill Hardening & Offline Telemetry Freshness Parity (`ATT-10323`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-077`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-008`, `SYSREQ-TRK-010`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ExtendedRtsOdometrySmoother.kt` (`<= 1,175` LoC), `ExtendedRtsAltitudeSlopeSmoother.kt` (`<= 1,174` LoC), `ErtsPostWorkoutRecomputer.kt` (`1,479` LoC untouched), `OfflineTelemetryReplayHarness.kt`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Eliminates canopy `0.0 m/s` plateaus, premature Baro-before-Ref covariance collapse during startup waits, and stale sample leakage between offline replay and ERTS (`ATT-10323`).
- **Description**:
  1. *ERTS Canopy Doppler Trust, Stationary Pinning & Velocity-Decoupled RTS (`REQ-FIL-077.1`)*: `ExtendedRtsOdometrySmoother` SHALL gate Doppler trust by GNSS accuracy (`> 20 m` vs `> 50 m`), require trusted accuracy before overriding stationary/wheel-stopped states, and apply 1D decoupled RTS velocity smoothing when direct speed measurements are present.
  2. *Unanchored-Standstill Covariance Protection & Pocket-Extraction Baro Guard (`REQ-FIL-077.2`)*: `ExtendedRtsAltitudeSlopeSmoother` SHALL protect initial bias covariance while awaiting first reference altitude, seed baro bias from the first finite segment reference on Baro-before-Ref workouts, apply `±10 s` standstill-boundary pocket-extraction baro variance inflation (`12.0x`), and damp cyclic pressure jitter.
  3. *Offline Replay Harness Freshness & GPS Reference Tagging Parity (`REQ-FIL-077.3`)*: `OfflineTelemetryReplayHarness` SHALL enforce `5_000 ms` GNSS/wheel/reference freshness expiry on emitted 1-Hz replay rows with accurate `referenceIsGps` and `referenceAccuracyMeters` tagging, keeping `2026-12-07_173436` canopy running speed non-zero and indoor stops (`2026-12-05_090645`, `2026-12-06_094746`) green (`GROUND TRUTH: PASS`).
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* `2026-12-07_173436` (canopy turn + 70 s Baro-before-Ref cold start) and indoor cycling errands (`2026-12-05_090645`, `2026-12-06_094746`), *When* processed by ERTS and offline replay, *Then* canopy running emits zero `> 5 s` `0.0 m/s` plateaus and indoor stops match `.truth.json` bounds (`GROUND TRUTH: PASS`).

---
## 6. Sensor Metadata, Session Lifecycle, HRV/Cockpit UI & Radar Visualization

### REQ-TRK-083: Canonical Internal Storage, Display & Export Unit Specification for SensorType [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-TRK-083`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-003`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `SensorType.java`, `docs/architecture/sensor_units.md`, `docs/architecture.md`, `SensorTypeUnitsContractTest.kt`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Only a subset of `SensorType` constants encode units in their names while `unitId` points to localized display strings; formalizing an explicit canonical storage-unit dictionary prevents scaling mismatches such as `ATT-8577` (`m/s` vs. `m/h`) (`ATT-8579`).
- **Description**:
  1. *Canonical Sensor Unit Data Dictionary (`REQ-TRK-083.1`)*: `docs/architecture/sensor_units.md` (linked from `docs/architecture.md`) SHALL define the complete unit data dictionary for every `SensorType` constant, specifying enum name, category/subcategory, internal storage unit, value type, valid range/sentinel conventions, UI formatter/display conversion, and export units (FIT, TCX, GPX, CSV, GC) including documented legacy discrepancies without altering runtime formatting/export behavior.
  2. *Code-Level `internalUnit` Metadata & Javadoc (`REQ-TRK-083.2`)*: `SensorType.java` SHALL declare non-null `internalUnit` metadata and `getInternalUnit()` plus per-constant Javadoc documenting internal storage unit, valid ranges/sentinels, and UI/export conversions while keeping declaration ordinals, enum names, deprecated `getUnitId()`, and runtime formatters unchanged.
  3. *Automated Bidirectional Parity Contract (`REQ-TRK-083.3`)*: `SensorTypeUnitsContractTest` SHALL verify 100% set and metadata parity (`SensorCategory`, `SensorValueType`, `internalUnit`, non-blank Javadoc) between `SensorType.values()` and `docs/architecture/sensor_units.md`, plus cross-links in `docs/architecture.md`.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* all `SensorType` constants, *When* `SensorTypeUnitsContractTest` executes, *Then* 100% match non-blank `getInternalUnit()`, Javadoc, and `docs/architecture/sensor_units.md` dictionary entries with zero missing or orphaned constants, while `ordinal()` and export outputs stay identical.

---

### REQ-TRK-084: Valid-Data `AccumulatedSensors` Persistence Filtering, Resume Rehydration & Post-Workout Backfill Upsert [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-TRK-084`
- **System Requirement(s)**: `SYSREQ-TRK-006`, `SYSREQ-TRK-011`, `SYSREQ-DEX-007`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `AccumulatedSensorsDatabaseManager.java`, `TrackerService.java`, `LiveWorkoutSession.java`, `WorkoutRepository.kt`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Prevents unpopulated/null virtual sensors from cluttering `AccumulatedSensors` while ensuring post-processed metrics, session resumes, and offline Polar backfills upsert cleanly (`ATT-8614`).
- **Description**:
  1. *Live Valid-Sample Observation & Virtual-Device Silence (`REQ-TRK-084.1`)*: `TrackerService` SHALL record only `SensorType` channels that emitted at least one valid non-null/finite sample during live tracking into `AccumulatedSensors`, omitting unpopulated virtual sensors.
  2. *Post-Processed Metric Upsert (`REQ-TRK-084.2`)*: `finalizeLiveSession()` SHALL idempotently upsert derived/post-processed `SensorType` entries into `AccumulatedSensors` when live summarization produces valid metrics.
  3. *Workout Resume Rehydration & Deduplication (`REQ-TRK-084.3`)*: Resuming an incomplete workout SHALL rehydrate previously persisted `AccumulatedSensors` entries into session observation state without duplicate rows.
  4. *Polar Offline Backfill & HRV Recomputation Upserts (`REQ-TRK-084.4`)*: Polar offline HR backfill and conditional HRV recomputation SHALL idempotently upsert newly populated `HR` / `HRV_DFA_A1` capabilities into `AccumulatedSensors`.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* live tracking with paired active HR and unused idle sensors, *When* stopped or resumed and backfilled offline, *Then* only valid observed and post-processed/backfilled sensors appear in `AccumulatedSensors` without duplicate rows.

---

### REQ-TRK-085: HRV/RR Ingestion Monotonicity, Physiological Gap Flagging, Pre-Filter Timestamp Sorting & DFA α1 Validity Gate [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-TRK-085`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-006`, `SYSREQ-TRK-012`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `RrIntervalBuffer.kt`, `HrvDfaA1Calculator.kt`, `HrvPostWorkoutRecomputer.kt`, `BANALService.java`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Prevents secondary-sensor duplicate RR streams, out-of-order timestamps, undetected physiological gaps, and negative/non-finite DFA α1 spikes from corrupting live or recomputed aerobic-threshold telemetry (`ATT-8616`).
- **Description**:
  1. *Single-Primary-Source RR Routing & Monotonic Timestamp Enforcement (`REQ-TRK-085.1`)*: HRV ingestion SHALL accept RR intervals strictly from the authoritative primary HR source and enforce monotonically non-decreasing sample timestamps.
  2. *Physiological RR Gap Flagging at Ingestion & Filter (`REQ-TRK-085.2`)*: Both live ingestion and artifact filtering SHALL detect and flag physiological beat-to-beat gaps exceeding threshold bounds before detrended fluctuation accumulation.
  3. *Pre-Filter Chronological Sorting (`REQ-TRK-085.3`)*: `HrvPostWorkoutRecomputer` SHALL sort recovered RR intervals chronologically prior to artifact filtering and DFA α1 sliding-window computation.
  4. *DFA α1 Positive Finite Validity Gate (`REQ-TRK-085.4`)*: `HrvDfaA1Calculator` SHALL reject non-finite or non-positive DFA α1 outputs, surfacing only bounded valid positive α1 estimates.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* unsorted or gap-containing RR packets alongside duplicate secondary HR telemetry, *When* processed live or via `HrvPostWorkoutRecomputer`, *Then* only primary monotonic beats contribute, gaps flag cleanly, and emitted α1 remains finite and positive.

---

### REQ-TRK-086: Gesture-Isolated HrvDfaA1RangeSlider Dragging in ZonesSettingsActivity HorizontalPager [Verified]
- **Tests**: `TST-TRK-086`
- **System Requirement(s)**: `SYSREQ-TRK-006`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ZonesSettingsActivity.kt` (`PointerEventPass.Initial` press/release detection, `MutableInteractionSource`, residual horizontal delta consumption in `PointerEventPass.Main`), `docs/engineering/walkthroughs/img/ATT-8105_hrv_slider_zones.png`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Prevents `HorizontalPager` on tab 3 (`HRV (DFA α1)`) from stealing touch-slop during rightward drags on `HrvDfaA1RangeSlider` thumbs (`T1`/`T2`) (`ATT-8105`).
- **Description**:
  1. *HorizontalPager Gesture Isolation During Slider Touch (`REQ-TRK-086.1`)*: `ZoneSettingsScreen` and `HrvDfaA1RangeSlider` / `HrvThresholdControlRow` SHALL disable `HorizontalPager` swiping and consume residual horizontal deltas inside slider card padding while an interactive slider touch/drag is active, restoring pager swiping on pointer release/cancel without impeding vertical scrolling or outside-slider tab swipes.
  2. *Bidirectional Thumb Tracking & Local Drag State (`REQ-TRK-086.2`)*: `HrvDfaA1RangeSlider` SHALL buffer local drag state against asynchronous persistence snap-back during active drags, smoothly supporting both rightward and leftward `T1`/`T2` drags within `[0.30f, 1.20f]` while enforcing `T1 >= T2 + 0.05f`.
  3. *Behavioral Compose UI Gesture Verification & Visual Parity (`REQ-TRK-086.3`)*: Behavioral Compose UI gesture tests and Light/Dark visual inspections SHALL verify pager lock during slider drags, bidirectional thumb tracking, and outside-slider swipe/scroll preservation.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* `ZoneSettingsScreen` open to tab 3 (`HRV (DFA α1)`), *When* dragging thumb `T2` or `T1` left or right (including from inside slider card padding), *Then* the pager remains on tab 3, thresholds update smoothly (`0.30f..1.20f`, `T1 >= T2 + 0.05f`), and horizontal swipes outside the slider switch tabs normally.

---

### REQ-TRK-087: Remove Redundant Zonen-Balken (`showGauge`) Switch from HRV Tab in ZonesSettingsActivity [Verified]
- **Tests**: `TST-TRK-087`
- **System Requirement(s)**: `SYSREQ-TRK-006`
- **Priority**: Low
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ZonesSettingsActivity.kt` (`HrvDfaA1SettingsContent`), `ZoneDisplayOptionsControls.kt`, `SettingsDataStore`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Eliminates the redundant global `zone_display_gauge` switch from `ZonesSettingsActivity` tab 3 after per-tile `ZoneDisplayOptions` moved into `EditSensorFieldDialog` and `SensorGridScreen` (`ATT-8498`).
- **Description**:
  1. *HRV Tab Display Options Parity (`REQ-TRK-087.1`)*: `HrvDfaA1SettingsContent` SHALL render strictly the 4 standard display toggles (`showBackground`, `showLeftBar`, `showRightBar`, `showTextColor`) matching tabs 0–2 (omitting the redundant divider and `zone_display_gauge` toggle) while keeping the live preview gauge bar visible (`showBar = true`).
  2. *Per-Tile Config & Behavioral Verification Preservation (`REQ-TRK-087.2`)*: `EditSensorFieldDialog` and `SensorGridScreen` SHALL retain per-tile `HRV_DFA_A1` gauge visibility persistence (`HRV_DFA_A1_ZONE_SHOW_GAUGE`), verified via behavioral Compose UI tests and Light/Dark visual parity checks.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* tab 3 in `ZonesSettingsActivity`, *When* rendered, *Then* only the 4 standard display switches appear and the preview gauge renders enabled; in `EditSensorFieldDialog` / `SensorGridScreen`, the per-tile gauge switch remains present and persisted.

---

### REQ-TRK-088: Radar Approach Speed Display Units in MyHelper & Sensor Unit Dictionary Sync [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-TRK-088`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-003`
- **Priority**: Low
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `MyHelper.java`, `SensorType.java`, `docs/architecture/sensor_units.md`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Fixes `MyHelper.getUnitsId()` fallback gaps where radar approach speed sensors mapped to `units_speed_basic` instead of localized speed unit strings (`km/h` / `mph`) (`ATT-8612`).
- **Description**:
  1. *`MyHelper` Radar Speed Unit Mapping (`REQ-TRK-088.1`)*: `MyHelper.getUnitsId()` SHALL map radar approach speed `SensorType` channels to the localized speed unit resource (`km/h` metric / `mph` imperial) instead of generic speed fallback resources.
  2. *Unit Dictionary & `SensorType` Javadoc Synchronization (`REQ-TRK-088.2`)*: `SensorType.java` Javadoc and `docs/architecture/sensor_units.md` SHALL reflect accurate radar display units under Metric and Imperial unit systems.
  3. *Storage & Export Unit Compatibility (`REQ-TRK-088.3`)*: Internal SI radar storage units, file exports, and existing non-radar `MyHelper` display conversions SHALL remain unchanged with zero localized string additions.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* Metric and Imperial user settings, *When* querying `MyHelper.getUnitsId()` for radar approach speed types, *Then* localized `km/h` and `mph` display unit IDs return consistently with `docs/architecture/sensor_units.md`.

---

### REQ-TRK-089: Full-Screen Radar Vehicle Markers with Handlebar-Legible Badges, Neutral V1 Icons, 2D-Gated Lane Guides & Non-Oscillating Threat Colors [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-TRK-089`
- **System Requirement(s)**: `SYSREQ-TRK-006`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `RadarEdgeOverlay.kt`, `RadarOverlayMath.kt`, `RadarOverlaySessionState.kt`, `Color.kt` (`TTColor`), `strings_radar.xml`
- **Localization Parity**: `100% 9-language parity verified (radar_vehicle_size_*)`
- **Rationale**: Fixes small capsule text legibility, misleading `TwoWheeler` icons on V1/1D targets, spurious lane guides without 2D lateral data, and rapid threat-color flicker in full-screen Smart Overlay radar rendering (`ATT-8958`).
- **Description**:
  1. *Handlebar-Legible Stadium Capsules, Perspective Scaling & Viewport Kinematics (`REQ-TRK-089.1`)*: `RadarFullScreenThreatOverlay` SHALL render compact content-sized tabular-numeral stadium markers scaled monotonically by size (`UNKNOWN_OR_LIGHT < CAR < TRUCK_OR_BUS`) and derivative-proportional range factor $u(d)$ (`0.72×` at $d_{\max}$ to `1.05×` at `0 m`, gliding smoothly to `1.05×` during `<= 18 m` pass-out exit with `0.32` overhang clearance supporting up to `1.30×` peak overlay markers; `ATT-10607`, `ATT-10649`), positioned via single-pass `.layout` logarithmic range mapping (`bottom -> top`, anchored cleanly at `0 m` and passing out at `<= 18 m`), with 2D lane guides shown strictly when lateral 2D data exists.
  2. *Neutral Vehicle Icons, Solid Threat Fills, Hysteresis & Localized Accessibility (`REQ-TRK-089.2`)*: Full-screen markers SHALL map `UNKNOWN_OR_LIGHT` and `CAR` to car silhouettes (never motorcycle icons) and `TRUCK_OR_BUS` to truck silhouettes, render 100% solid opaque dual-rim threat fills from theme tokens without alpha pulsing, apply per-target frame hysteresis (`3` escalate / `4` de-escalate), and bind 9-locale `radar_vehicle_size_*` descriptions.
  3. *100% Touch Pass-Through & Legacy Rail Preservation (`REQ-TRK-089.3`)*: Full-screen overlay containers, markers, and lane guides SHALL consume zero touch/pointer input so pager/map gestures pass through unobstructed while keeping clear-road badges hidden and `LEFT`/`RIGHT` rail overlays unchanged.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* V1 (`!has2DData`) and V2 (`has2DData`) targets at `15 m`, `128 m`, and `160 m`, *When* rendered in `FULL_SCREEN` Smart Overlay, *Then* legible opaque markers stay strictly inside viewport bounds from Frame 1, never flash motorcycle icons or false lane guides on V1 targets, stabilize jitter via hysteresis, and pass 100% gestures through.

---

### REQ-TRK-090: Actual UTC Lap Start Timestamp Persistence in `TrackerService`, `MultisportLapCoordinator` & `LapsDatabaseManager` [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-TRK-090`
- **System Requirement(s)**: `SYSREQ-TRK-003`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `TrackerService.java`, `MultisportLapCoordinator.kt`, `LapsDatabaseManager.java`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Persisting actual UTC start timestamps per lap avoids pause-skewed synthetic start times when reconstructing lap timelines and multisport splits (`ATT-9131`).
- **Description**:
  1. *Pause-Neutral Wall-Clock Start & Anchor Capture (`REQ-TRK-090.1`)*: `TrackerService` and `MultisportLapCoordinator` SHALL capture each lap's pause-neutral wall-clock UTC start timestamp prior to lap rollover mutations.
  2. *Backward-Compatible UTC `TIME_START` Fallback & Persistence (`REQ-TRK-090.2`)*: `TrackerService.saveLap()` and `LapsDatabaseManager.saveLap()` SHALL persist explicit UTC lap start timestamps (`TIME_START`) with deterministic fallback when legacy callers omit them, preserving existing method signatures and compatibility.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a workout containing pauses and multiple manual or multisport laps, *When* each lap saves to `Laps.db`, *Then* `TIME_START` records the authentic UTC start instant of that lap regardless of prior pause duration.

---

### REQ-TRK-091: Decoupled Stop-Workout Post-Processing, Short-Service Progress Notification & Edit-Safe Refresh (`ATT-9154`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-TRK-091`
- **System Requirement(s)**: `SYSREQ-TRK-005`, `SYSREQ-DEX-007`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `TrackerService.java` (`< 3,539 / 3,559` LoC), `WorkoutPostProcessingCoordinator.kt`, `WorkoutPostProcessingService.kt`, `WorkoutRepository.kt` (`<= 5,117` LoC), `PolarVeritySenseOfflineController.kt` (`<= 1,500` LoC), `NotificationHelper`, `AndroidManifest.xml` (`shortService`), `values*/strings_cockpit.xml`
- **Localization Parity**: `100% 9-language parity verified`
- **Rationale**: Stopping a long multi-hour workout with Polar H10 backfill, ERTS smoothing, and HRV recomputation previously blocked UI responsiveness and timed out foreground stop teardown (`ATT-9154`).
- **Description**:
  1. *Non-Blocking Stop & Armed-Token Isolation (`REQ-TRK-091.1`)*: `TrackerService.endWorkout()` SHALL commit finished workout flags, device/RR/sensor metadata, live finalization summaries, and armed-token state synchronously, then immediately enqueue asynchronous post-processing without blocking stop completion.
  2. *Atomic Export Deferral & Edit-Safe Refresh (`REQ-TRK-091.2`)*: `WorkoutPostProcessingCoordinator` SHALL defer automated file exports safely until post-processing completes while allowing immediate user workout edits (title, RPE, feel) to persist and refresh workout lists cleanly without clobbering ERTS/HRV results.
  3. *`shortService` FGS, Progress Notification & 9-Locale Parity (`REQ-TRK-091.3`)*: `WorkoutPostProcessingService` SHALL run under a `shortService` foreground service (with clean API 34+ `onTimeout()` handling and in-process fallback when background FGS starts are disallowed), displaying 9-locale localized progress notifications (`8047`/`8048`) without adding manifest permissions.
  4. *Service Boundary & Coordinator Non-Blocking Contract (`REQ-TRK-091.4`)*: Decoupled post-processing SHALL keep database writes, repository refreshes, and tracking service shutdown non-blocking across rotation and immediate follow-up workout edits.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* an athlete taps Stop on a workout with ERTS smoothing and Polar backfill queued, *When* post-processing runs asynchronously, *Then* Stop returns promptly, notification `8047`/`8048` reports localized progress, user metadata edits save immediately, and exports execute strictly after post-processing finishes.

---

### REQ-TRK-093: Polar H10 Exact Recording Time Anchor, Workout-End RR Trimming, Single-Pass Post-Backfill Physiology Recomputation & Legacy GATT Release [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-TRK-093`
- **System Requirement(s)**: `SYSREQ-DEX-007`, `SYSREQ-TRK-005`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `PolarH10OfflineController.kt`, `PolarOfflineBackfillRepository.kt`, `PostWorkoutPhysiologyRecomputer.kt`, `TrackerService.java`, `MyBTLEDevice.java`, `mGattLock`, `armedStateLock`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Prevents post-stop Polar H10 samples from leaking past `workoutEndMs`, eliminates double physiology passes, and releases legacy Android BLE GATT handles deterministically during offline backfill handoffs (`ATT-9195`).
- **Description**:
  1. *Exact `startRecording` Time Anchor & Lifecycle (`REQ-TRK-093.1`)*: `PolarH10OfflineController` SHALL capture `recordingStartTimeMs` strictly upon completed `startRecording` confirmation and clear it cleanly when armed state is discarded or consumed.
  2. *Workout-End RR Trimming & Clock-Inversion Guard (`REQ-TRK-093.2`)*: `TrackerService` and `WorkoutPostProcessingCoordinator` SHALL propagate `workoutEndMs` into offline backfill and pending sync recovery to trim post-stop RR/HR samples cleanly while guarding against clock inversion.
  3. *Single-Pass Post-Backfill Physiology Recomputation (`REQ-TRK-093.3`)*: `PostWorkoutPhysiologyRecomputer` SHALL validate positive finite backfilled HR samples, recompute HR min/max/avg, calories, TRIMP, and HRV cleanly in a single coherent pass with consistent armed snapshots.
  4. *Synchronous Legacy GATT Release & Crash-Recovery Safety (`REQ-TRK-093.4`)*: `MyBTLEDevice.pauseGattOperations()` SHALL release the active GATT handle deterministically without blocking on external callbacks under lock while preserving reconnect intent, crash-recovery state, and lap numbering invariants.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* an H10 armed workout stopped at `workoutEndMs` while H10 keeps recording momentarily, *When* offline backfill and physiology recomputation run, *Then* post-`workoutEndMs` samples are trimmed, single-pass HR/calorie/TRIMP/HRV totals commit consistently, and legacy GATT releases cleanly.

---

### REQ-TRK-094: Deduplicated TrackerService Shutdown & Type-Safe Lap Extraction, PostWorkoutFinalizer Extraction, Order-Preserving TrainingApplication Teardown & Parameterized Strava Sync [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-TRK-094`
- **System Requirement(s)**: `SYSREQ-TRK-005`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `TrackerService.java`, `PostWorkoutFinalizer.kt`, `TrainingApplication.java`, `StravaSyncPref`, `StravaSyncWorker`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Consolidates duplicate shutdown paths, unsafe cursor casts, monolithic finalization stages, duplicated teardown sequences, and 18 repetitive Strava preference methods into cohesive reusable abstractions (`ATT-9360`).
- **Description**:
  1. *Parameterized Shutdown & Type-Safe Lap Extraction (`REQ-TRK-094.1`)*: `TrackerService.handleActionStop()` and `onDestroy()` SHALL share parameterized controller-stop and asynchronous database finalization helpers while preserving non-blocking teardown (`ATT-6178`), initialization future cancellation, and type-safe `Number` lap extraction.
  2. *Extracted `PostWorkoutFinalizer` (`REQ-TRK-094.2`)*: `PostWorkoutFinalizer` SHALL encapsulate fault-isolated live finalization stages and `guessCommuteAndTrainer()` strictly via repository abstractions without direct database manager coupling.
  3. *Order-Preserving `TrainingApplication` Teardown Helpers (`REQ-TRK-094.3`)*: `TrainingApplication` SHALL centralize `resetPauseLocks()` and `resetActiveTrackingState()` across `stopTracking()`, `resetTrackingStateOnAbort()`, and `onTrackingAborted()` while preserving exact stop-tracking execution order.
  4. *Parameterized Strava Sync Preferences & Worker Scheduling (`REQ-TRK-094.4`)*: `TrainingApplication` SHALL unify all 18 Strava Equipment/Routes/Segments sync preferences via parameterized `StravaSyncPref` configuration with null-safe context guards and localized `"never"` fallbacks.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* `TrackerService` stop/destroy flows, `PostWorkoutFinalizer` stages, `TrainingApplication` abort/stop teardown, and Strava sync preferences, *When* exercised, *Then* all lifecycle invariants, state ordering, and Strava scheduling behave equivalently with zero duplicate control paths.

---

### REQ-TRK-095: Race-Free Foreground Service Startup/Teardown Handshake for `TrackerService` and `WorkoutPostProcessingService` (`ATT-9498`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-TRK-095`
- **System Requirement(s)**: `SYSREQ-TRK-005`, `SYSREQ-TRK-013`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `TrackerService.java` (`<= 3,220` LoC), `TrainingApplication.java` (`<= 2,050` LoC), `WorkoutPostProcessingService.kt` (`lifecycleLock`), `MultiLocaleUiSweepAndroidTest.kt`, `tools/run_multi_os_emulator_sweep.py`, `docs/architecture/detailed_design/tracker_service.md`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Prevents `ForegroundServiceDidNotStartInTimeException` on Android 12–16 during rapid Start→Pause→Stop races where `stopService()` or teardown arrived before `startForeground()` executed (`ATT-9498`).
- **Description**:
  1. *`TrackerService` Pending-FGS Handshake & Early Promotion (`REQ-TRK-095.1`)*: `TrainingApplication` and `TrackerService` SHALL coordinate foreground-start pending state so `TrackerService` promotes to foreground promptly upon creation, defers stop requests safely until foreground promotion completes, and resolves `mWorkoutID` in deterministic FIFO order.
  2. *`WorkoutPostProcessingService` Generation-Guarded FGS Lifecycle (`REQ-TRK-095.2`)*: `WorkoutPostProcessingService` SHALL synchronize generation tokens across start, foreground promotion, stop, and `onTimeout()` callbacks so coalesced or rapid post-processing transitions never orphan foreground promotion promises.
  3. *Multi-OS Android 12/15/16 & 9-Locale Sweep Verification (`REQ-TRK-095.3`)*: Instrumented multi-OS UI sweeps across Android 12/15/16 and 9 locales SHALL reliably complete Start→Pause→Stop stress flows and drain post-processing cleanly without `ForegroundServiceDidNotStartInTimeException`.
  4. *Service Documentation & Foreground Contract Parity (`REQ-TRK-095.4`)*: `docs/architecture/detailed_design/tracker_service.md` SHALL document the FGS handshake state machine while keeping service notifications, manifests, and UI strings regression-free.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* rapid Start→Pause→Stop triggers under Android 12/15/16 cold start load, *When* executed for both `TrackerService` and `WorkoutPostProcessingService`, *Then* zero `ForegroundServiceDidNotStartInTimeException` crashes occur and workouts finalize cleanly.

---

### REQ-TRK-096: Race-Free Monotonic `LAP_NR` Enforcement & Finalization Reconciliation Across Retroactive Multisport Backfills (`ATT-9468`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-TRK-096`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-005` — Ensures deterministic 1-Hz sample `LAP_NR` monotonicity across concurrent retroactive multisport transitions and background service finalization (`MultisportLapCoordinator.kt`, `TrackerService.java`).
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `MultisportLapCoordinator.kt` (leaf `@Synchronized` monitor, zero main-thread SQLite, `@JvmOverloads`), `TrackerService.java`, `docs/architecture/detailed_design/tracker_service.md`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Prevents concurrent retroactive multisport backfill commits and 1-Hz database sample writes from overwriting newer higher `LAP_NR` tags or missing `TIME_TOTAL IS NULL` sample rows (`ATT-9468`).
- **Description**:
  1. *Committed Transition Windows & Monotonic `LAP_NR` Enforcement (`REQ-TRK-096.1`)*: Whenever `MultisportLapCoordinator.planAndCommitAnchorTransition()` advances laps, it SHALL atomically record transition windows in memory prior to asynchronous persistence so concurrent sample writes and finalization never regress `LAP_NR` downward.
  2. *`TIME_TOTAL IS NULL`-Safe Backfill Predicates & Mixed-Window Reconciliation (`REQ-TRK-096.2`)*: `MultisportLapCoordinator.backfillWorkoutSamplesTable()` SHALL update sample `LAP_NR` monotonically (`existing < new OR existing IS NULL`) across exit, intermediate, and post-transition windows, safely handling rows lacking `TIME_TOTAL` as well as concurrent multisport backfills.
  3. *Non-Blocking Leaf Concurrency & Transaction Compatibility (`REQ-TRK-096.3`)*: Transition tracking SHALL execute zero blocking database/service calls under its in-memory monitor, perform zero main-thread SQLite I/O, and preserve backward-compatible signatures.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* rapid sequential `BIKE -> T2 -> RUN` transitions overlapping 1-Hz sample writes and finalization (including rows with `TIME_TOTAL IS NULL`), *When* committed and reconciled, *Then* every sample holds monotonically non-decreasing `LAP_NR` aligned with `Laps.db`.

---

### REQ-TRK-097: Dynamic 9-Language Re-Localization of Unmodified Default Tracking Cockpit Tab Titles (`ATT-9511`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-TRK-097`
- **System Requirement(s)**: `SYSREQ-TRK-006` — Ensures Tracking Cockpit tab headers localize consistently across all 9 supported languages whenever the device/app locale changes (`TrackingTabTitleResolver.kt`, `TrackingViewsRepository.kt`, `TrackingTabsScreen.kt`).
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `TrackingTabTitleResolver.kt`, `TrackingViewsRepository.kt`, `TrackingTabsScreen.kt`, `TrackingTabPreviewHeader.kt`, `TrackingViewsDatabaseManager.java` (`DB_VERSION = 22` unchanged)
- **Localization Parity**: `N/A - 0 string changes (reuses existing 9-locale text_default, tab_power, tab_map, tab_laps)`
- **Rationale**: `TrackingViews.db` previously persisted static localized strings from initial install (`"Standard"`, `"Leistung"`, etc.), leaving tab headers stuck in the install language after switching device/app locale (`ATT-9511`).
- **Description**:
  1. *Canonical 9-Language Default Tab Key Mapping (`REQ-TRK-097.1`)*: `TrackingTabTitleResolver` SHALL map every persisted unmodified default tab name across all 9 supported languages back to canonical keys (`DEFAULT`, `POWER`, `MAP`, `LAPS`) so any locale switch resolves dynamically to the active locale string resource.
  2. *Repository & Compose Dynamic Locale Resolution (`REQ-TRK-097.2`)*: `TrackingViewsRepository` and Cockpit tab headers SHALL resolve unmodified default titles dynamically via `TrackingTabTitleResolver` (falling back safely to raw persisted text if string lookup fails in isolation).
  3. *Custom Title Preservation & Schema Compatibility (`REQ-TRK-097.3`)*: User-customized tab names (such as `"Intervalle"` or `"Race Cockpit"`) and numeric empty tabs SHALL stay preserved verbatim across locale changes without bumping `TrackingViews.db` v22 or altering power-tab creation queries.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a workout profile created under German locale (`"Standard"`, `"Karte"`, `"Runden"`) and a user-renamed `"Intervalle"` tab, *When* device locale switches to English or Japanese, *Then* unmodified default tabs re-localize immediately (`"Default"`, `"Map"`, `"Laps"`) while `"Intervalle"` stays unchanged.

---

### REQ-TRK-098: Full-Screen Radar Top-Down ("GTA-1 Style") Overhead Vehicle Markers & Expert Settings Style Selector [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-TRK-098`
- **System Requirement(s)**: `SYSREQ-TRK-006`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `RadarTopDownVehicleMarker.kt`, `RadarEdgeOverlay.kt`, `RadarOverlayMath.kt`, `RadarOverlaySessionState.kt`, `Color.kt`, `TuningPreferencesDataStore.kt`, `RadarSettingsSection.kt`, `TrackingTabsScreen.kt`, `values*/strings_radar.xml`
- **Localization Parity**: `PASS - 9/9 locales (values*/strings_radar.xml: radar_fullscreen_marker_style_title, radar_fullscreen_marker_style_badge, radar_fullscreen_marker_style_top_down, radar_fullscreen_marker_style_badge_desc, radar_fullscreen_marker_style_top_down_desc)`
- **Rationale**: Adds optional overhead forward-aligned vehicle silhouettes ("GTA-1 style") for `FULL_SCREEN` Smart Overlay alongside `COMPACT_BADGE` so cyclists can choose quick directional spatial awareness (`ATT-8959`, `ATT-10550`, `ATT-10607`, `ATT-10649`).
- **Description**:
  1. *Persistent Full-Screen Marker Style Preference & 9-Locale Settings Selector (`REQ-TRK-098.1`)*: `TuningPreferencesDataStore` (`RadarFullScreenMarkerStyle`, default `COMPACT_BADGE`, safe enum fallback) and `RadarSettingsSection` SHALL persist and expose a 9-locale segmented style selector (`COMPACT_BADGE` vs `TOP_DOWN_VEHICLES`) when `RadarOverlayMode.SMART_OVERLAY` is active.
  2. *Compact Overhead Top-Down Vehicle Silhouettes & Log-Derivative Range Scaling (`REQ-TRK-098.2`)*: `RadarTopDownVehicleMarker` SHALL render pure upward-pointing (`bottom -> top`) overhead silhouettes without a visual distance text badge below the car (retaining `"<vehicle>, <distance>"` accessibility `contentDescription` for screen readers while `COMPACT_BADGE` retains its distance pill), scaled monotonically by category (`UNKNOWN_OR_LIGHT < CAR < TRUCK_OR_BUS` at every distance) and derivative-proportional range magnification `0.45× + u(d) * 0.85×` (`0.450×` at `175 m` -> `~0.523×` at `100 m` -> `~0.652×` at `50 m` -> `~0.814×` at `25 m` -> `~1.022×` at `10 m` -> `1.300×` at `0 m`) from `TTColor.RadarTopDown*` tokens, anchored cleanly at `y = 0` at `0 m` without horizontal/vertical clipping at `1.30×`, with smooth `<= 18 m` pass-out exit gliding `silhouetteScale -> 1.30×` past `y = 0` with `0.32` overhang clearance (`ATT-10649`).
  3. *Touch Pass-Through & Overlay Invariants (`REQ-TRK-098.3`)*: Top-down Smart Overlay markers SHALL consume zero touch/pointer events (`REQ-TRK-062.3`) while preserving 2D-gated lane guides, opaque non-pulsing threat colors, per-target threat hysteresis, clear-road suppression, and `LEFT`/`RIGHT` vertical rail behavior.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* Smart Overlay active with `TOP_DOWN_VEHICLES` selected in `RadarSettingsSection`, *When* `UNKNOWN_OR_LIGHT`, `CAR`, and `TRUCK_OR_BUS` targets approach (`160 m -> 15 m`), *Then* upward-oriented overhead silhouettes render unclipped inside viewport bounds on Frame 1 with localized settings parity and full gesture pass-through.

---

### REQ-TRK-099: Single-Authority Monotonic 1-Hz ClockDevice & TrackerService Synchronization with Capture-Time UTC Sample Stamping (`ATT-9788`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-TRK-099`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-005` — Eliminates dual-timer 1-Hz phase beating and deferred SQLite flush timestamp collisions across `ClockDevice`, `DeviceManager`, `BANALService`, and `TrackerService`.
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ClockDevice.java` (`ScheduledExecutorService` `"ClockDeviceTimer"`, `mTickStateLock` leaf lock), `ClockTickSnapshot`, `ClockTickListener`, `SampleClockSynchronizer`, `DeviceManager.java`, `BANALService.java`, `TrackerService.java` (`<= 3,220` LoC), `mDbExecutor`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Eliminates phase-beating duplicate/missing `TIME_TOTAL` ticks caused by independent `ClockDevice` vs. `TrackerService` 1-Hz timers and prevents deferred database queue flushes from colliding on post-pause `Samples.TIME` primary keys (`ATT-9788`).
- **Description**:
  1. *Monotonic `ClockDevice` Scheduling, Pause-Gated Increment & Teardown Safety (`REQ-TRK-099.1`)*: `ClockDevice` SHALL drive 1-Hz ticks from a single monotonic scheduler with atomic pause-gated `timeActive`/`timeLap` advancement, suspend-aware wall-clock quantization, and non-blocking scheduler teardown.
  2. *Immutable `ClockTickSnapshot` & `SampleClockSynchronizer`-Driven Sampling (`REQ-TRK-099.2`)*: `ClockDevice` SHALL publish immutable `ClockTickSnapshot` frames (`tickSequence`, `timeTotalSeconds`, `timeActiveSeconds`, `timeLapSeconds`, `lapNr`, `activeAtTick`, `timeOfDayMs`) through `ClockTickListener` and `SampleClockSynchronizer` so `TrackerService` samples strictly once per monotonic clock tick.
  3. *Pre-Pause Snapshot Sync & Capture-Time SQLite `Samples.TIME` (`REQ-TRK-099.3`)*: `TrackerService.sampleAndWriteToDb()` SHALL synchronize `mTimeTotal_s` and `mTimeActive_s` from `clockSnapshot` prior to paused-branch evaluation and stamp persisted rows using original tick capture-time UTC rather than delayed executor wall time, avoiding PK collisions after DB table init.
  4. *Leaf-Lock Ordering & Queue FIFO Preservation (`REQ-TRK-099.4`)*: `ClockDevice` state locking SHALL remain purely in-memory with zero blocking callbacks while pending initialization buffers drain strictly FIFO onto persistence queues.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* 1-Hz tracking across unpaused legs, manual pauses, and delayed SQLite init backlog, *When* driven by `ClockDevice` and `SampleClockSynchronizer`, *Then* zero beat-jitter `TIME_TOTAL` duplicates/skips occur and every flushed row retains its exact capture-time UTC timestamp.

---

### REQ-TRK-100: Live Car-Driving Alert — High-Priority Lock-Screen Notification, Audio/TTS Prompt, Cockpit Banner & Settings (`ATT-9836`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-TRK-100`
- **System Requirement(s)**: `SYSREQ-TRK-006`, `SYSREQ-TRK-010`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `VehicleDrivingAlertManager.kt`, `VehicleDrivingAlertStateRepository.kt`, `VehicleDrivingAlertBanner.kt`, `TuningPreferencesDataStore.kt` (`<= 2,410` LoC), `SensorsGpsFilterSection.kt`, `TrackerService.java` (`<= 3,220` LoC), `TrackingTabsScreen.kt` (`<= 1,500` LoC), `values*/strings_cockpit.xml`
- **Localization Parity**: `100% 9-language parity verified`
- **Rationale**: Surfaces an unambiguous multi-channel prompt (lock-screen notification, transient-ducked audio chime/haptic/TTS, and live Cockpit banner) whenever forgotten-stop motorized driving is detected (`REQ-FIL-059`), enabling one-tap workout stop or session dismissal (`ATT-9836`).
- **Description**:
  1. *High-Priority Lock-Screen Notification & Audio/Haptic/TTS Alert (`REQ-TRK-100.1`)*: `VehicleDrivingAlertManager` SHALL listen for `BANALService.VEHICLE_DRIVING_DETECTED_INTENT` during enabled tracking, post a high-priority public lock-screen notification (`ID = 8050`, permission-guarded), and play transient-ducked chime/haptic/localized TTS prompts cleanly respecting audio focus.
  2. *Synchronized Stop-Tracking Action & Manual-Stop Auto-Cancellation (`REQ-TRK-100.2`)*: Tapping `"Stop Tracking"` from either notification or Cockpit banner SHALL immediately dismiss the alert, release audio focus/TTS, and trigger standard workout stop & save alongside auto-cancelling active alerts on manual stop.
  3. *Synchronized "I'm not driving" Dismissal & Session Suppression (`REQ-TRK-100.3`)*: Tapping `"I'm not driving"` from either surface SHALL dismiss all alert UI/audio immediately, notify `BANALService` to suppress repeat driving alerts for the active workout, and keep recording uninterrupted.
  4. *Settings Toggle & Opt-Out (`REQ-TRK-100.4`)*: `TuningPreferencesDataStore` and Expert Tuning settings SHALL expose independent car-driving reminder and audio toggles (default enabled); when disabled, incoming driving intents produce zero notifications, audio prompts, or banners.
  5. *Cockpit Banner Ergonomics & 9-Language Parity (`REQ-TRK-100.5`)*: `VehicleDrivingAlertBanner` SHALL overlay non-blockingly at top-center during live tracking with semantic warning tokens and `>= 48.dp` controls, backed by 100% 9-locale parity across `strings_cockpit.xml` with zero inline emojis.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* active tracking with Car-Driving Reminder enabled receiving `VEHICLE_DRIVING_DETECTED_INTENT`, *When* triggered, *Then* notification `8050`, audio/TTS cue, and Cockpit banner activate; tapping `"Stop Tracking"` stops & saves the workout, while `"I'm not driving"` suppresses further alerts for the session.

---

### REQ-TRK-101: Live Cockpit Input Resilience, Locale Decimal Parsing, Null-Altitude Route Fallback & Dynamic Zone Capability Parity (`ATT-10148`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-TRK-101`
- **System Requirement(s)**: `SYSREQ-TRK-006`, `SYSREQ-TRK-008` — Hardens cockpit manual altitude calibration against 1-Hz telemetry wipes, provides locale-safe finite decimal parsing and non-snapping custom filter editing, enforces null/non-finite route altitude fallback to recorded workout paths, and unifies `DYNAMIC_ZONE` sparkline capability checks across UI and resolver (`REQ-TRK-047.1`, `REQ-UI-167`, `REQ-UI-355`, `REQ-TRK-082.2`).
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `SensorSourceDialog.kt`, `LocaleNumberParser.kt`, `EditSensorFieldDialog.kt`, `TrackingElevationProfileResolver.kt`, `TrackingSparklineResolver.kt`
- **Localization Parity**: `N/A - 0 string changes (existing 9-language resources preserved)`
- **Rationale**: Eliminates 1-Hz overwrite frustration when typing calibration altitudes, fixes German/European comma decimal rejection in custom filters, prevents blank elevation profiles on flat/null navigated routes, and eliminates stale `DYNAMIC_ZONE` token drift (`ATT-10148`).
- **Description**:
  1. *Jitter-Safe Manual Altitude Calibration Input (`REQ-TRK-101.1`)*: `SensorSourceDialog` SHALL seed altitude input once on dialog open with a dirty-state guard so ongoing 1-Hz telemetry refreshes never overwrite or clear in-progress user edits.
  2. *Locale-Safe Finite Decimal Parsing & Ergonomic Custom Filter Inputs (`REQ-TRK-101.2`)*: Shared `LocaleNumberParser.parseFiniteDoubleOrNull()` SHALL parse both `.` and `,` decimals safely, keeping custom filter text inputs un-snapped while typing (enabling Save only on valid finite inputs).
  3. *Null-Safe & Finite Route Elevation Fallback (`REQ-TRK-101.3`)*: `TrackingElevationProfileResolver` SHALL fall back to recorded workout elevation profiles whenever a navigated route contains fewer than 2 points or lacks finite non-zero altitude data, without `NaN`/`Infinity` boundary artifacts.
  4. *Single Shared Dynamic-Zone Capability Predicate & Stale Token Normalization (`REQ-TRK-101.4`)*: `TrackingSparklineResolver.isDynamicZoneSupported()` SHALL govern dynamic-zone availability across UI, resolver, and legacy graph-color normalization (clearing unsupported `"DYNAMIC_ZONE"` tokens on metrics such as `POWER_TO_WEIGHT`).
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* 1-Hz altitude refreshes while editing calibration altitude or entering `"0,25"`/`""` custom filter parameters, *Then* in-progress text never snaps/wipes, `"0,25"` parses cleanly to `0.25`, null-altitude navigated routes fall back to recorded paths, and `POWER_TO_WEIGHT` normalizes legacy `"DYNAMIC_ZONE"` cleanly.

---

### REQ-TRK-103: Live Cockpit Running Dynamics GCT Balance Symmetry Gauge, 5-Tier Biomechanical Form Bars & Picker Categorization (`ATT-8194`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-TRK-103`
- **System Requirement(s)**: Derived (SW-only) — Live Cockpit presentation of Running Dynamics telemetry (`GROUND_CONTACT_BALANCE`, `GROUND_CONTACT_TIME`, `VERTICAL_OSCILLATION`, `VERTICAL_RATIO`, `STEP_LENGTH`) built strictly on existing `ATT-8191` sensor channels without new hardware, permissions, or RF protocols.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `RunningDynamicsCockpitMath.kt`, `GroundContactBalanceBar.kt`, `SensorFieldState.kt`, `SensorFieldView.kt`, `ZoneGaugeState.kt`, `ZoneGaugeBar.kt`, `TrackingViewModel.kt`, `TrackingSparklineResolver.kt`, `SensorSparklineView.kt`, `TrackingViewsDatabaseManager.java`, `values*/strings_cockpit.xml`
- **Localization Parity**: `100% 9-language parity verified (running_form_band_*_short, gct_balance_status_*)`
- **Rationale**: Translates raw Running Dynamics numbers into glanceable center-zero L/R balance bars and 5-tier biomechanical form gauges/sparklines across Light, Dark, and AMOLED themes (`ATT-8194`).
- **Description**:
  1. *Field Picker Categorization & Bar Capability Discovery (`REQ-TRK-103.1`)*: `EditSensorFieldDialog` and `TrackingViewsDbHelper` SHALL group all 5 Running Dynamics metrics (`VERTICAL_OSCILLATION`, `GROUND_CONTACT_TIME`, `GROUND_CONTACT_BALANCE`, `STEP_LENGTH`, `VERTICAL_RATIO`) under `SPEED_PACE_AND_DISTANCE -> RUNNING_DYNAMICS` with accurate bar-capability discovery.
  2. *Bidirectional Center-Zero GCT Balance Symmetry Gauge (`REQ-TRK-103.2`)*: `GroundContactBalanceBar` SHALL map `GROUND_CONTACT_BALANCE` `% L` onto a forced-LTR zoomed `±5.0%` center-zero symmetry gauge (`50.0%` centered Green, escalating Amber/Red on `> 51.5%` / `> 52.5%` asymmetry, dimmed gracefully on `null`).
  3. *5-Tier Biomechanical Form Bars & Dynamic Zone Sparklines (`REQ-TRK-103.3`)*: `RunningDynamicsCockpitMath`, `TrackingViewModel`, `ZoneGaugeBar`, and `TrackingSparklineResolver` SHALL render Garmin 5-tier biomechanical form bars and dynamic-zone sparklines (`VO`, `GCT`, `VR`) using localized labels and Light/Dark/AMOLED theme tokens.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* live `GROUND_CONTACT_BALANCE` (`50.0%`, `51.8%`, `47.0%`, `null`) and `VO`/`GCT`/`VR` values with bar display enabled, *When* rendered across Light, Dark, and AMOLED Cockpit themes, *Then* center-zero symmetry bars and 5-tier form gauges match severity thresholds, 9-locale labels, and dimmed stale states cleanly.

---

## 7. Retired & Superseded Requirements (Traceability Archive)

No requirements in `req_tracking_cockpit_part3.md` are marked `[Retired]` or `[Superseded]` as of Version `1.0.239` (Wave 1 Q1–Q5 restructuring under `ATT-10444`). All `119` historical requirements remain `[Verified]` and active across Sections 1–6.

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.0` | 2026-11-18 | AI Agent (`ATT-8206`) | `ATT-8206` | Split oversized shard into compliant sub-shard (<= 4,000 lines, `REQ-PRO-093.4`, `REQ-PRO-127.3`). |
| `1.0.2` | 2026-11-18 | AI Agent (`ATT-8717` / `ATT-8712`) | `ATT-8717`, `ATT-8712` | Added `REQ-CON-049` [Verified] and `REQ-TRK-087` [Verified] cleanly post-split (`ATT-8206`). |
| `1.0.3` | 2026-11-18 | AI Agent (`ATT-8714`) | `ATT-8714` | Added `REQ-CON-050` [Verified] post-Bounce 1/3 heal (`ATT-8714` migrated onto `part2` post-`ATT-8206` shard split). |
| `1.0.4` | 2026-11-18 | AI Agent (`ATT-8679`) | `ATT-8679` | Refined `REQ-TRK-062` [Planned] to suppress green connected `RadarStatusBadgePill` when clear (incl. snoozed clear) with `14.dp` top spacer guard & resource cleanup, and reconciled `REQ-TRK-064` [Planned]. |
| `1.0.5` | 2026-11-18 | AI Agent (`ATT-8679`) | `ATT-8679` | Promoted `REQ-TRK-062` & `REQ-TRK-064` to `[Implemented]` following Stage 4 construction (`RadarEdgeOverlay.kt`, `ic_device_available.xml` & 9-locale `radar_overlay_clear`/`radar_overlay_connecting` removal, `RadarEdgeOverlayTest.kt`). |
| `1.0.6` | 2026-11-18 | AI Agent (`ATT-8679`) | `ATT-8679` | Promoted `REQ-TRK-062` & `REQ-TRK-064` to `[Verified]` in Stage 5 following 10-suite verification (`126/126`), `:app:lintDebug` (`0` errors), and `Rule 8.5` PNG audit. |
| `1.0.7` | 2026-11-18 | AI Agent (`ATT-8678`) | `ATT-8678` | Refined `REQ-CON-047` (`.2`/`.3`) & `REQ-CON-048` to `[Planned]` to extract single shared stateless `RadarLightModeGrid` + `resolveLightVisuals` under `ui/components/radar/` for both `RadarLightQuickSwitchSheetContent` and `EditDeviceDialog` (`showActiveModeSubtitle = !isOffline`, zero duplicated dot/segmented-row UI, `N/A - no UI strings`). |
| `1.0.8` | 2026-11-18 | AI Agent (`ATT-8678`) | `ATT-8678` | Promoted `REQ-CON-047` & `REQ-CON-048` to `[Implemented]` following Stage 4 extraction of `RadarLightModeGrid.kt`, refactoring of `RadarLightQuickSwitchSheet.kt` / `RadarLightButton.kt` / `EditDeviceDialog.kt` (`1843` LoC), `109/109` targeted tests across `14` suites, and `Rule 8.5` PNG verification. |
| `1.0.9` | 2026-11-18 | AI Agent (`ATT-8678`) | `ATT-8678` | Promoted `REQ-CON-047` & `REQ-CON-048` to `[Verified]` in Stage 5 following governance checks, `has_verified_test_evidence` verification, and `Rule 8.5` PNG audit. |
| `1.0.10` | 2026-11-18 | AI Agent (`ATT-8676`) | `ATT-8676` | Added `REQ-TRK-088` [Planned] for `MyHelper.getUnitsId`/`getShortUnitsId` `RADAR_APPROACH_SPEED_mps` unit mapping and `sensor_units.md`/`SensorType.java` synchronization (`N/A - no UI strings`). |
| `1.0.11` | 2026-11-18 | AI Agent (`ATT-8676`) | `ATT-8676` | Promoted `REQ-TRK-088` to `[Implemented]` following Stage 4 changes in `MyHelper.java`, `SensorType.java`, `docs/architecture/sensor_units.md`, and `MyHelperRadarUnitsTest.kt`. |
| `1.0.12` | 2026-11-18 | AI Agent (`ATT-8676`) | `ATT-8676` | Promoted `REQ-TRK-088` to `[Verified]` in Stage 5 following clean-room 10-suite verification (`55/56` PASS across 9/10 full-PASS suites; `1` pre-existing `ATT-8823` failure in `EditDeviceDialog.kt`) and `has_verified_test_evidence("TST-TRK-088")` PASS. |
| `1.0.13` | 2026-11-18 | AI Agent (`ATT-8881`) | `ATT-8881` | Added `REQ-FIL-026` `[Verified]` for 1-Hz barometric ingestion rate-matching and adaptive cyclic pocket-jitter `varBaro` scaling in `AltitudeAndSlopeDevice_ATTFused` and `KinematicAltitudeSlopeEkf` (`67/67` PASS across `8` XMLs). |
| `1.0.14` | 2026-11-18 | AI Agent (`ATT-8733`) | `ATT-8733` | Added `REQ-TRK-089` `[Verified]` (`RadarFullScreenThreatOverlay` non-clipping content-sized markers, touch-transparent `Box` + single-pass `.layout`, `TwoWheeler`/`DirectionsCar`/`LocalShipping`, `Color.kt` contrast & map-backdrop tokens, `9/9` locales, `76/76` scoped PASS, `:app:lintDebug` `0` errors, `Rule 8.5` PNG). |
| `1.0.16` | 2026-11-18 | AI Agent (`ATT-8201`) | `ATT-8201` | Linked refined `REQ-*` entries in-place to net-new `SYSREQ-TRK-007..013` and `SYSREQ-DEX-007..008`. |
| `1.0.17` | 2026-11-18 | AI Agent (`ATT-8880`) | `ATT-8880` | Added `REQ-FIL-027` `[Planned]` for ERTS monotonic `TIME_TOTAL` timestamp reconstruction, rolling 1.0-s gyro averaging, stationary indoor ZUPT/RTS decoupling, `DISTANCE_m_LAP` & `ENCODING_STEP_SIZE` / `PolyUtil.simplify(..., 10.0)` parity, and 9-locale `filterSlewOnly()` + `2.0 m` hysteresis. |
| `1.0.18` | 2026-11-18 | AI Agent (`ATT-8880`) | `ATT-8880` | Promoted `REQ-FIL-027` to `[Implemented]` following Stage 4 construction (`SpeedAndLocationDevice_ATTFused.kt`, `ExtendedRtsOdometrySmoother.kt`, `ExtendedRtsAltitudeSlopeSmoother.kt`, `ErtsPostWorkoutRecomputer.kt`). |
| `1.0.19` | 2026-11-18 | AI Agent (`ATT-8880`) | `ATT-8880` | Promoted `REQ-FIL-027` to `[Verified]` in Stage 5 following Tier 1 targeted verification (`54/54` PASS across 6 JUnit XMLs) and `verify_requirement_governance.py` (`exit 0`). |
| `1.0.20` | 2026-11-18 | AI Agent (`ATT-8880`) | `ATT-8880` | Stage 4 Bounce 1/3 heal: restricted wheel-speed column detection to `SPEED_mps (` (excluding `RADAR`/`YAW`/`CADENCE`/`ATT`/`GPS`/`Google`), added `.isFinite()` sanitization across `ErtsPostWorkoutRecomputer`/`ExtendedRtsOdometrySmoother`/`UnicycleOdometryEkf`, re-anchored `baseEpochMs`/`firstTimeTotalSec` on leading null `TIME_TOTAL` & `wallJumpPastTimeTotal` vs reconstructed time, and set `[Implemented]` pending Stage 5 re-verification. |
| `1.0.21` | 2026-11-18 | AI Agent (`ATT-8880`) | `ATT-8880` | Promoted `REQ-FIL-027` to `[Verified]` in Stage 5 (Bounce 1/3) on `8a976a35` (`58/58` Author Tier 1 + `62/62` Gate 4 Bounce 1 PASS, `verify_requirement_governance.py` `exit 0`). |
| `1.0.22` | 2026-11-18 | AI Agent (`ATT-8890`, `--as agent1`) | `ATT-8890` | Added `REQ-FIL-028` (`[Planned]`, `REQ-FIL-028.1`–`.5`) for activity & phone carriage mode IMU/baro classification, `SensorType.ACTIVITY_AND_CARRIAGE_MODE` 1-Hz DB/CSV persistence, adaptive EKF/filter/ERTS tuning with legacy fallback, optional `TYPE_STEP_DETECTOR` gating, and 9-locale parity plan. |
| `1.0.23` | 2026-11-18 | AI Agent (`ATT-8890`, `--as agent1`) | `ATT-8890` | Promoted `REQ-FIL-028` to `[Implemented]` following Stage 4 implementation and targeted unit/contract test validation across all 23 suites. |
| `1.0.24` | 2026-11-18 | AI Agent (`ATT-8890`, `--as agent1`) | `ATT-8890` | Promoted `REQ-FIL-028` to `[Verified]` in Stage 5 following Gate 4 Pass (`ATT-8987`: initial `195/195` across 24 suites + Rev-1 `89/89` `--rerun-tasks` across 9 suites, `0` failed/`0` skipped, `verify_requirement_governance.py` `exit 0`). |
| `1.0.25` | 2026-11-18 | AI Agent (`ATT-8890`, `--as agent1`) | `ATT-8890` | Stage 4 Bounce 1/3 heal: prioritized confirmed `>= 3.0 s` standstill cluster in `computeRawGnssDisplacementSpeedMps`, throttled 50-Hz gyro classify/sensor emission with `dt`-exponential smoothing + zero-alloc classifier scoring, reset `estimatedGnssYawRateRadPerSec` across expired/invalid GNSS bearing gaps, and set `[Implemented]` pending Stage 5 re-verification. |
| `1.0.26` | 2026-11-18 | AI Agent (`ATT-8890`, `--as agent1`) | `ATT-8890` | Promoted `REQ-FIL-028` to `[Verified]` in Stage 5 (Bounce 1/3) following Gate 4 Pass (`ATT-9006`: `92/92` `--rerun-tasks` across 9 post-heal suites + unchanged `195/195` baseline across 24 suites, `0` failed/`0` skipped, `verify_requirement_governance.py` `exit 0`). |
| `1.0.27` | 2026-11-18 | AI Agent (`ATT-8998`, `--as agent1`) | `ATT-8998` | Added `REQ-CON-051` `[Planned]` (`REQ-CON-051.1`–`.3`) for non-blocking BLE search-queue timeout handoff (`notifyStopSearching(false)` + state reset) and decoupled mid-session background reconnect with `DeviceManager.java <= 1,708` LoC guardrail. |
| `1.0.28` | 2026-11-19 | AI Agent (`ATT-8998`, `--as agent1`) | `ATT-8998` | Promoted `REQ-CON-051` to `[Implemented]` following Stage 4 implementation (`MyRemoteDevice.java`, `MyBTLEDevice.java`, `DeviceManager.java` at `1,707` LoC). |
| `1.0.29` | 2026-11-19 | AI Agent (`ATT-8998`, `--as agent1`) | `ATT-8998` | Promoted `REQ-CON-051` to `[Verified]` in Stage 5 following targeted unit/contract verification, static analysis baselines, and emulator deployment. |
| `1.0.30` | 2026-11-19 | AI Agent (`ATT-8998`, `--as agent1`) | `ATT-8998` | Stage 6 Bounce 1/3 heal: guarded `mSearchTimeoutRunnable` on `CONNECTED_TO_GATT`/`CONNECTED_WITH_SERVICE` under `mGattLock`, synchronized `banal_service.md` & `my_btle_device.md`, and set `[Implemented]` pending Stage 5 re-verification. |
| `1.0.31` | 2026-11-19 | AI Agent (`ATT-8998`, `--as agent1`) | `ATT-8998` | Promoted `REQ-CON-051` to `[Verified]` in Stage 5 (Bounce 1/3) following `--rerun-tasks` verification (`125/125` PASS across 19 suites), static baselines, emulator check, and governance `exit 0`. |
| `1.0.32` | 2026-11-18 | AI Agent (`ATT-8895`, `--as agent1`) | `ATT-8895` | Added `REQ-FIL-029` (`[Planned]`, `REQ-FIL-029.1`–`.5`) for shared IMU cadence DSP core extraction, carriage-classified cycling/running cadence (`BIKE_FRONT_POCKET`, `BIKE_JERSEY_BACK`, `RUN_*`) with strict `BIKE_HANDLEBAR` suppression, 50-Hz `ACC` lifecycle, explicit `CADENCE_PRIORITY`/`STRIDES_PRIORITY`, and `N/A - no UI strings`. |
| `1.0.33` | 2026-11-18 | AI Agent (`ATT-8895`, `--as agent1`) | `ATT-8895` | Promoted `REQ-FIL-029` to `[Implemented]` following Stage 4 implementation (`ImuCadenceDsp.kt`, `PolarLiveRunningCadenceEstimator.kt`, `SmartphoneImuCadenceEstimator.kt`, `SpeedAndLocationDevice_ATTFused.kt`, `MySensorManager.java`, `DeviceType.java`), `SWE.2`/`SWE.3`/`SYS.2`/`SYS.3` doc sync, and targeted unit/contract validation. |
| `1.0.34` | 2026-11-19 | AI Agent (`ATT-8895`, `--as agent1`) | `ATT-8895` | Promoted `REQ-FIL-029` to `[Verified]` in Stage 5 following post-rebase `--rerun` verification across 18 suites (`146/146 PASS`, `0` skipped, `0` failed), `LifecycleUtils.safeUnregisterReceiver` fix in `SpeedAndLocationDevice_ATTFused.kt`, 4 Python safety linters + static baselines PASS, live `emulator-5554` debug tracking smoke check (clean crash buffer), and `docs/engineering/walkthroughs/ATT-8895_walkthrough.md`. |
| `1.0.35` | 2026-11-19 | AI Agent (`ATT-8895`, `--as agent1`) | `ATT-8895` | Stage 6 Bounce 1/3 heal + Gate 4 revision: implemented per-sensor-type monotonic timestamp clamping (`resolveSensorEventTimestampMs`), monotonic cross-sensor `updateCarriageClassification()` clocks (`mLastClassifyTimestampMs`, `mLastModeEmissionTimestampMs`, `mLastAdaptationTimestampMs`), preserved mid-run `STRIDES` accumulator across `unregisterStridesSensor()`/`ensureStridesSensorRegistered()` (`SpeedAndLocationDevice_ATTFused.kt`), enabled `detectImpactWaveformStep()` for gyro-absent `RUN_BICEP_ARM`/`RUN_HANDHELD` (`SmartphoneImuCadenceEstimator.kt`), updated `WorkoutRepository.kt <= 4,973` (`+0` LoC), and set `[Implemented]` pending Stage 5 re-verification. |
| `1.0.36` | 2026-11-19 | AI Agent (`ATT-8895`, `--as agent1`) | `ATT-8895` | Promoted `REQ-FIL-029` to `[Verified]` in Stage 5 (Bounce 1/3) following Gate 4 Pass (`ATT-9044`), Stage 5 `--rerun` verification across all 18 unit/NFR/contract/audit/localization suites, static baselines & 4 Python safety linters PASS, live `emulator-5554` cycling/running smoke verification, and `docs/engineering/walkthroughs/ATT-8895_walkthrough.md`. |
| `1.0.37` | 2026-11-19 | AI Agent (`ATT-8895`, `--as agent1`) | `ATT-8895` | Stage 6 Bounce 2/3 heal: separated `currentStepAcfIntervalMs` vs `currentArmAcfIntervalMs` in `SmartphoneImuCadenceEstimator.kt` (eliminating ~50% gyro-absent `RUNNING_ARM` stride undercount and `RUNNING_ARM -> RUNNING_STEP` refractory bleed), overrode `MyAccumulatorSensor.addSensorListener` to push `getValue()` instead of raw `mValue` so mid-run `STRIDES` re-registration never pushes a transient `0` to `ProxySensor`/`FilterManager` listeners, rebased cleanly onto `sprint/2026-11-18_03_Nacht` (`e62a6ba4`), and set `[Verified]` for Stage 5 Bounce 2 verification. |
| `1.0.38` | 2026-11-19 | AI Agent (`ATT-8895`, `--as agent1`) | `ATT-8895` | Promoted `REQ-FIL-029` to `[Verified]` in Stage 5 (Bounce 2/3) on `sprint/2026-11-18_03_Nacht` (`e62a6ba4`) following `--rerun-tasks` verification across `29` unit/NFR/contract/audit/localization suites (`201/201 PASS`, `0` fail, `0` error, `0` skipped), static analysis baselines & 4 Python safety linters PASS, `+0` monolith LoC growth, and `docs/engineering/walkthroughs/ATT-8895_walkthrough.md`. |
| `1.0.39` | 2026-11-19 | AI Agent (`ATT-8895`, `--as agent1`) | `ATT-8895` | Stage 6 Bounce 3/3 heal (+ Gate 4 revision): added `BANALService.cServiceInstance` (cleared in `onDestroy()`, keeping leak-free `cServiceContext = getApplicationContext()`) and volatile `mUserSelectedBSportType` cache (resolved once in `setUserSelectedSportTypeId()` before publishing `mHaveUserSelectedSportType = true` for zero per-sample SQLite lookups on 100-Hz IMU callbacks) in `BANALService.getActiveBSportType()` + `SpeedAndLocationDevice_ATTFused.resolveActiveBSportType()`; synced `mLastEstimatorTotalStrides` during non-`RUN` dwell in `applyCadenceAndStrideSensors()`; updated `banal_service.md` (`980 LOC`), listed `BANALService.java` in `Implementation`, and set `[Implemented]` pending Stage 5 re-verification. |
| `1.0.40` | 2026-11-19 | AI Agent (`ATT-8895`, `--as agent1`) | `ATT-8895` | Promoted `REQ-FIL-029` to `[Verified]` in Stage 5 (Bounce 3/3) rebased cleanly atop `sprint/2026-11-19_01_Früh` (`8e44039d`) reusing Gate 4 Pass (`ATT-9068`) & Stage 4 verified test evidence (`Rule 7.5`), static baselines/linters PASS, `+0` monolith LoC growth, and fresh `docs/engineering/walkthroughs/ATT-8895_walkthrough.md`. |
| `1.0.41` | 2026-11-19 | AI Agent (`ATT-8965`, `--as agent1`) | `ATT-8965` | Added & verified `REQ-CON-052` (`[Verified]`, linked to `SYSREQ-TRK-002`) following Gate 4 Pass (`ATT-9083`: `105/105` incremental `--rerun` PASS; Author Stage 4 `103/103` across 14 suites, `0` new compiler warnings) reusing Gate 4 evidence (`Rule 7.5`) and `docs/engineering/walkthroughs/ATT-8965_walkthrough.md`. |
| `1.0.42` | 2026-11-19 | AI Agent (`ATT-8965`, `--as agent1`) | `ATT-8965` | Stage 6 Bounce 1/3 heal: restored `ATT-8895` (`1.0.32`–`1.0.39`) revision rows & fixed cancellation symbol names; added `SensorReconnectBackoffPolicy.effectiveDelayMs` live clamping before scheduling; fixed `DeviceSearchPeriodicRetryCoordinator` disable-while-pending zombie cleanup + inside-lock runnable identity scheduling + synchronized `DeviceManager` lazy init (`1,707` LoC); fixed `PolarOnlineStreamingBridge` exception reschedule, timeout/disconnect echo double-advance guard, and `blePowerStateChanged` cancellation; set `[Implemented]` pending Stage 5 re-verification. |
| `1.0.43` | 2026-11-19 | AI Agent (`ATT-8965`, `--as agent1`) | `ATT-8965` | Promoted `REQ-CON-052` to `[Verified]` in Stage 5 (Bounce 2) reusing Gate 4 Bounce 2 Pass (`ATT-9088`: `128/128` incremental `--rerun` PASS across 16 suites, `0` failed/`0` skipped, static baselines & 4 safety linters exit `0`, zero `app/` edits post-`587730da` per `Rule 7.5`) and updated `docs/engineering/walkthroughs/ATT-8965_walkthrough.md`. |
| `1.0.44` | 2026-11-19 | AI Agent (`ATT-8891`, `--as agent1`) | `ATT-8891` | Added & verified `REQ-FIL-030` (`[Verified]`, `REQ-FIL-030.1`–`.5`) for kinematic `BSportType` discrimination & stop-filtered moving-speed sport identity rebased cleanly atop `sprint/2026-11-19_01_Früh` (`6bb37af4`), reusing Gate 4 Pass (`ATT-9091`: `19` suites / `147/147` PASS, `0` `app/` diff post-Gate 4 per `Rule 7.5`), `TrackerService.java = 3,540` LoC (`-16`), and `docs/engineering/walkthroughs/ATT-8891_walkthrough.md`. |
| `1.0.45` | 2026-11-19 | AI Agent (`ATT-8951`, `--as agent1`) | `ATT-8951` | Refined `REQ-TRK-072.7` (`[Planned]`) to position the Guided Threshold Test CTA `OutlinedButton` in `HrvDfaA1SettingsContent` immediately between `R.string.hrv_zones_guidance_desc` and the zone cards / threshold controls with single-line DE label enforcement and minimal vertical spacing (`N/A - no UI strings`). |
| `1.0.46` | 2026-11-19 | AI Agent (`ATT-8951`, `--as agent1`) | `ATT-8951` | Promoted `REQ-TRK-072` to `[Implemented]` following Stage 4 relocation of `OutlinedButton` in `ZonesSettingsActivity.kt` (`contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)`), behavioral `createComposeRule()` ordering + DE-360dp single-line tests, `Rule 8.5` PNG audit, and `34/34` targeted Gradle PASS (`--rerun`). |
| `1.0.47` | 2026-11-19 | AI Agent (`ATT-8951`, `--as agent1`) | `ATT-8951` | Promoted `REQ-TRK-072` to `[Verified]` in Stage 5 reusing Gate 4 `34/34` PASS (`Rule 7.5`, zero `app/` edits post-`3da26c27`), `Rule 8.5` PNG `img/ATT-8951_hrv_cta_above_fold.png`, `Localization Parity: N/A`, and `docs/engineering/walkthroughs/ATT-8951_walkthrough.md`. |
| `1.0.51` | 2026-11-19 | AI Agent (`ATT-8917`, `--as agent1`) | `ATT-8917` | Added `REQ-FIL-031` (`[Planned]`, `REQ-FIL-031.1`–`.5`, linked to `SYSREQ-TRK-003`/`006`/`010`) for triathlon/duathlon/brick multisport transition detection, retroactive dismount/mount anchoring, `MyAccumulatorSensor.resetTo(N)`, auto-pause `T2` & manual-lap clamping, named laps (`Bike`/`Transition`/`Run` across 9 locales), and zero-growth monolith ceilings. |
| `1.0.49` | 2026-11-19 | AI Agent (`ATT-8917`, `--as agent1`) | `ATT-8917` | Promoted `REQ-FIL-031` to `[Implemented]` following Stage 4 construction (`MultisportTransitionDetector.kt`, `MultisportTransitionBridge.kt`, `MultisportLapCoordinator.kt`, `MyAccumulatorSensor.resetTo`, `BANALService.java` `1,074` LoC, `SpeedAndLocationDevice_ATTFused.kt` `1,441` LoC, `TrackerService.java` `3,537` LoC [`-3`], 9-locale `strings_cockpit.xml`, and `SWE.2`/`SWE.3`/`SYS.2`/`SYS.3` sync). |
| `1.0.50` | 2026-11-19 | AI Agent (`ATT-8917`, `--as agent1`) | `ATT-8917` | Promoted `REQ-FIL-031` to `[Verified]` in Stage 5 rebased cleanly atop `sprint/2026-11-19_01_Früh` (`50a57b3e`), reusing Gate 4 Pass (`ATT-9113`: `17` suites / `140/140` PASS, `0` warnings, `0` `app/` diff post-Gate 4 per `Rule 7.5`), static baselines & safety linters PASS, and `docs/engineering/walkthroughs/ATT-8917_walkthrough.md`. |
| `1.0.51` | 2026-11-19 | AI Agent (`ATT-8917`, `--as agent1`) | `ATT-8917` | Stage 6 Bounce 1/3 heal verified (`ATT-9128`: `11` suites / `123/123` PASS, `TrackerService.java = 3,538 <= 3,540`): scoped branch 3 cycling override to parked bike hardware (`hw.hardwareSportType == BIKE`), moved `resetForSession` past in-memory `mLiveSession` reuse guard, and moved `mLastMultisportTickMs` reset inside `synchronized(mYawRateLock)`; rebased cleanly atop `sprint/2026-11-19_02_Spät` (`73ff0cdd`). |
| `1.0.52` | 2026-11-19 | AI Agent (`ATT-8859`, `--as agent1`) | `ATT-8859` | Added `REQ-SEN-032` `[Planned]` (`REQ-SEN-032.1`–`.3`) and refined `REQ-SEN-029.3` / `REQ-SEN-031.2` dialog option text so `WheelPositionSelectionDialog` presents strictly `Front` and `Rear` while preserving `WheelPosition.UNSPECIFIED` enum/DB fallback and 9-locale legacy summary display (`N/A - no UI strings`). |
| `1.0.53` | 2026-11-19 | AI Agent (`ATT-8859`, `--as agent1`) | `ATT-8859` | Promoted `REQ-SEN-032` to `[Implemented]` following Stage 4 implementation in `WheelPositionSelectionDialog.kt`, behavioral Compose UI test `WheelPositionSelectionDialogUiTest.kt` (`4/4` PASS), `Rule 8.5` Light/Dark PNG capture (`ATT-8859_wheel_position_dialog.png`), and `35/35` targeted test PASS across 6 suites post-rebase onto `6927b2f8`. |
| `1.0.54` | 2026-11-19 | AI Agent (`ATT-8859`, `--as agent1`) | `ATT-8859` | Promoted `REQ-SEN-032` to `[Verified]` in Stage 5 reusing Gate 4 (`ATT-9145`) `35/35` PASS evidence (`Rule 7.5`, zero `app/` diff since `9e265f02`), `Rule 8.5` Light/Dark PNG audit (`ATT-8859_wheel_position_dialog.png`), and `verify_requirement_governance.py` `exit 0`. |
| `1.0.55` | 2026-11-19 | AI Agent (`ATT-9064`, `--as agent1`) | `ATT-9064` | Added `REQ-FIL-032` `[Planned]` (`REQ-FIL-032.1`–`.3`, linked to `SYSREQ-TRK-003`/`004`) for beat-immune 1-Hz ERTS timestamping, authoritative `speedAverage_mps` / `ExtremaType.AVG(SPEED_mps)` parity with matched `activeDist / activeDt` fallback, and stationary `[E, N]` covariance freeze & backward RTS pinning (`N/A - no UI strings`). |
| `1.0.56` | 2026-11-19 | AI Agent (`ATT-9064`, `--as agent1`) | `ATT-9064` | Promoted `REQ-FIL-032` to `[Implemented]` following Stage 4 construction (`ErtsPostWorkoutRecomputer.kt` `1,051` LoC, `ExtendedRtsOdometrySmoother.kt` `742` LoC, `UnicycleOdometryEkf.kt` `810` LoC; `0` monolith edits; `84/84` PASS across 9 targeted/contract suites, `0` warnings, 4 safety linters PASS). |
| `1.0.57` | 2026-11-19 | AI Agent (`ATT-9064`, `--as agent1`) | `ATT-9064` | Promoted `REQ-FIL-032` to `[Verified]` in Stage 5 reusing Gate 4 (`ATT-9167`) `84/84` PASS evidence (`Rule 7.5`, zero `app/` diff since `75f3bff9`), 4 safety linters PASS, `verify_requirement_governance.py` `exit 0`, and `docs/engineering/walkthroughs/ATT-9064_walkthrough.md`. |
| `1.0.58` | 2026-11-19 | AI Agent (`ATT-9063`, `--as agent1`) | `ATT-9063` | Added `REQ-FIL-033` `[Planned]` (`REQ-FIL-033.1`–`.3`, linked to `SYSREQ-TRK-003`/`004`) for DEM grid-step slope decoupling, `±35%` forward+backward clamping, low-speed slope damping, contractive OU standstill decay, 3×3 Joseph SPD updates, speed-coupled NaN-safe barometer slew, and barometer-free/leading-null fallback (`N/A - no UI strings`). |
| `1.0.59` | 2026-11-19 | AI Agent (`ATT-9063`, `--as agent1`) | `ATT-9063` | Promoted `REQ-FIL-033` to `[Implemented]` following Stage 4 construction (`ExtendedRtsAltitudeSlopeSmoother.kt` `547` LoC, `BarometricAltitudeFilter.kt` `234` LoC, `ErtsPostWorkoutRecomputer.kt` `1,054` LoC; `0` monolith edits; `109/109` PASS across 11 targeted/contract suites, `0` warnings). |
| `1.0.60` | 2026-11-19 | AI Agent (`ATT-9063`, `--as agent1`) | `ATT-9063` | Promoted `REQ-FIL-033` to `[Verified]` in Stage 5 reusing Gate 4 (`ATT-9196`) `109/109` PASS evidence (`Rule 7.5`, zero `app/` diff since `0f4dd34b`), `verify_requirement_governance.py --check-verified-evidence` `exit 0`, and `docs/engineering/walkthroughs/ATT-9063_walkthrough.md`. |
| `1.0.61` | 2026-11-20 | AI Agent (`ATT-9062`, `--as agent1`) | `ATT-9062` | Added `REQ-FIL-034` `[Planned]` (`REQ-FIL-034.1`–`.4`, linked to `SYSREQ-TRK-003`/`004`/`010`) for indoor GNSS-outage/stagnant-fix/decay-to-zero `STATIONARY` transition, cyclic-immune `detectGlanceShift()`, accuracy-gated multipath speed & `isMovingByGnss`, and cross-device/athlete `ImuCadenceDsp` footstrike portability (`N/A - no UI strings`). |
| `1.0.62` | 2026-11-20 | AI Agent (`ATT-9062`, `--as agent1`) | `ATT-9062` | Promoted `REQ-FIL-034` to `[Implemented]` following Stage 4 construction (`PhoneCarriageClassifier.kt` `1,062` LoC, `SpeedAndLocationDevice_ATTFused.kt` `1,459 / 1,500` LoC; `0` monolith edits; `135/135` PASS across 12 executed suites, `0` new warnings). |
| `1.0.63` | 2026-11-20 | AI Agent (`ATT-9062`, `--as agent1`) | `ATT-9062` | Promoted `REQ-FIL-034` to `[Verified]` in Stage 5 reusing Gate 4 (`ATT-9208`) `135/135` PASS evidence (`Rule 7.5`, zero `app/` diff since `4b47831a`), clean-checkout `verify_requirement_governance.py --check-verified-evidence` `exit 0`, and `docs/engineering/walkthroughs/ATT-9062_walkthrough.md`. |
| `1.0.64` | 2026-11-20 | AI Agent (`ATT-9157`, `--as agent1`) | `ATT-9157` | Added `REQ-FIL-035` `[Planned]` (`REQ-FIL-035.1`–`.3`, linked to `SYSREQ-TRK-003`/`004`/`010`) for `PhoneCarriageClassifier` sport-context cycling guardrail + non-sticky eviction, easy-pace `walkingStepBand`/`walkingSpeedBand` bypass, front-hip running belt scoring tiers, and chatter-resistant `SCORE_MARGIN = 0.85` + asymmetric dwell (`0` edits to `SpeedAndLocationDevice_ATTFused.kt`, `N/A - no UI strings`). |
| `1.0.65` | 2026-11-20 | AI Agent (`ATT-9157`, `--as agent1`) | `ATT-9157` | Promoted `REQ-FIL-035` to `[Implemented]` following Stage 4 construction (`PhoneCarriageClassifier.kt` `1,124 / 1,500` LoC, `SpeedAndLocationDevice_ATTFused.kt` `1,459` LoC [`0` edits], `0` monolith edits; `138/138` PASS across 12 suites, `0` new compiler warnings). |
| `1.0.66` | 2026-11-20 | AI Agent (`ATT-9157`, `--as agent1`) | `ATT-9157` | Promoted `REQ-FIL-035` to `[Verified]` in Stage 5 reusing Gate 4 (`ATT-9224`) `138/138` PASS evidence (`Rule 7.5`, zero `app/` diff since `9b89af95`), clean-checkout `verify_requirement_governance.py --check-verified-evidence` `exit 0`, and `docs/engineering/walkthroughs/ATT-9157_walkthrough.md`. |
| `1.0.67` | 2026-11-20 | AI Agent (`ATT-9158`, `--as agent1`) | `ATT-9158` | Added `REQ-FIL-036` `[Planned]` (`REQ-FIL-036.1`–`.3`, linked to `SYSREQ-TRK-003`/`004`/`010`) for corroborated cold-start pinning release with unbypassable indoor/wheel/rest vetoes & anti-oscillation guard, raw-chord heading seeding + unanchored/post-outage velocity decoupling + bounded Doppler variance, and `dt_gnss`-normalized ERTS teleport decoupling + 1-tick glitch pre-gate + backward catch-up velocity bound (`SpeedAndLocationDevice_ATTFused.kt <= 1,485 / 1,500` LoC, `N/A - no UI strings`). |
| `1.0.68` | 2026-11-20 | AI Agent (`ATT-9158`, `--as agent1`) | `ATT-9158` | Promoted `REQ-FIL-036` to `[Implemented]` following Stage 4 construction (`AttFusedColdStartHelper.kt` `256` LoC, `SpeedAndLocationDevice_ATTFused.kt` `1,481 / 1,500` LoC, `SpeedAndLocationDevice.java` `824` LoC, `UnicycleOdometryEkf.kt` `844` LoC, `ExtendedRtsOdometrySmoother.kt` `920` LoC; `0` monolith edits; `144/144` PASS across 12 suites + `:app:assembleDebug`, `0` new compiler warnings). |
| `1.0.69` | 2026-11-20 | AI Agent (`ATT-9158`, `--as agent1`) | `ATT-9158` | Promoted `REQ-FIL-036` to `[Verified]` in Stage 5 reusing Gate 4 (`ATT-9246`) `144/144` PASS evidence on `97f49453` (`Rule 7.5`, zero `app/` diff since `97f49453`), `4/4` Python safety linters PASS, clean-checkout `verify_requirement_governance.py --check-verified-evidence` `exit 0`, and `docs/engineering/walkthroughs/ATT-9158_walkthrough.md`. |
| `1.0.70` | 2026-11-20 | AI Agent (`ATT-9156`, `--as agent1`) | `ATT-9156` | Added `REQ-FIL-037` `[Planned]` (`REQ-FIL-037.1`–`.3`, linked to `SYSREQ-TRK-003`/`004`/`008`) for live `KinematicAltitudeSlopeEkf` coherent `DEFAULT_VAR_DEM = 25.0 m²` / `DEFAULT_VAR_GPS = 64.0 m²`, baro/standstill slope decoupling (`k1 = 0`) + 3×3 Joseph SPD update, post-anchor baro-vs-DEM step-discrepancy jump gating with reference tracker advancement + quadratic Huber variance inflation + `varRef <= 1.0` high-precision guard (`N/A - no UI strings`). |
| `1.0.71` | 2026-11-20 | AI Agent (`ATT-9156`, `--as agent1`) | `ATT-9156` | Promoted `REQ-FIL-037` to `[Implemented]` following Stage 4 construction (`KinematicAltitudeSlopeEkf.kt` `614 / 1,500` LoC, `AltitudeAndSlopeDevice_ATTFused.kt` `514 / 1,500` LoC; `0` protected monolith edits; `72/72` PASS across 7 unit & contract suites + `:app:assembleDebug`, `0` new compiler warnings). |
| `1.0.72` | 2026-11-20 | AI Agent (`ATT-9156`, `--as agent1`) | `ATT-9156` | Promoted `REQ-FIL-037` to `[Verified]` in Stage 5 reusing Gate 4 (`ATT-9260`) independent `72/72` PASS evidence on `0b792832` (`Rule 7.5`, zero `app/` diff since `0b792832`), `4/4` Python safety linters PASS, clean-checkout `verify_requirement_governance.py --check-verified-evidence` `exit 0`, and `docs/engineering/walkthroughs/ATT-9156_walkthrough.md`. |
| `1.0.73` | 2026-11-20 | AI Agent (`ATT-8422`, `--as agent1`) | `ATT-8422` | Added `REQ-SEN-033` `[Planned]` (`REQ-SEN-033.1`–`.3`, linked to `SYSREQ-TRK-001`/`010`) for `EditDeviceDialog` wheel-sensor calibration UI cleanup (removing known-distance calculator for bike sensors while preserving `RUN_SPEED`), initial tire-size preset + localized auto-calibration hint & baseline label, `EquipmentRepository` chronological per-sensor history query & async baseline sync, and embedded `WheelCircumferenceHistoryChart` with `UNSPECIFIED` series/legend fallback, sensor empty state, unified baseline button, and 9-locale parity. |
| `1.0.74` | 2026-11-20 | AI Agent (`ATT-8422`, `--as agent1`) | `ATT-8422` | Promoted `REQ-SEN-033` to `[Implemented]` following Stage 4 construction (`EditDeviceDialog.kt` shrunk `1,843 -> 1,774 / 2,004` LoC via new `WheelCircumferenceSection.kt` `168` LoC, `EditDeviceViewModel.kt` `429` LoC, `DeviceDataRepository.kt` `738` LoC, `EquipmentRepository.kt` `315` LoC, `WheelCircumferenceHistoryChart.kt` `298` LoC, 18 9-locale XML files; `0` monolith edits; `61/61` PASS across 11 suites + `:app:assembleDebug`, `0` production compiler warnings, Rule 8.5 PNG visually verified). |
| `1.0.75` | 2026-11-20 | AI Agent (`ATT-8422`, `--as agent1`) | `ATT-8422` | Promoted `REQ-SEN-033` to `[Verified]` in Stage 5 reusing Gate 4 (`ATT-9268`) independent `61/61` PASS evidence on `f05ab17b` (`Rule 7.5`, zero `app/` diff since `f05ab17b`), `Rule 8.5` Light/Dark PNG certification (`docs/engineering/walkthroughs/img/ATT-8422_wheel_circumference_edit_device.png`), `4/4` Python safety linters PASS, clean-checkout `verify_requirement_governance.py --check-verified-evidence` `exit 0`, and `docs/engineering/walkthroughs/ATT-8422_walkthrough.md`. |
| `1.0.76` | 2026-11-20 | AI Agent (`ATT-9159`, `--as agent1`) | `ATT-9159` | Added `REQ-TRK-090` `[Planned]` (`REQ-TRK-090.1`–`.2`, linked to `SYSREQ-TRK-003`) for pause-neutral pre-mutation UTC `TIME_START` lap start persistence in `MultisportLapCoordinator`, `TrackerService.saveLap`, and `LapsDatabaseManager.saveLap` (`now - lapTime` UTC fallback, preserving 4-/5-arg APIs and `TrackerService.java <= 3,559` LoC, `N/A - no UI strings`). |
| `1.0.77` | 2026-11-20 | AI Agent (`ATT-9159`, `--as agent1`) | `ATT-9159` | Promoted `REQ-TRK-090` to `[Implemented]` following Stage 4 construction (`MultisportLapCoordinator.kt`, `TrackerService.java` `3,539 / 3,559` LoC, `LapsDatabaseManager.java`, `tracker_service.md`). |
| `1.0.78` | 2026-11-20 | AI Agent (`ATT-9159`, `--as agent1`) | `ATT-9159` | Promoted `REQ-TRK-090` to `[Verified]` in Stage 5 reusing Gate 4 (`ATT-9294`) `103/103 PASS` across 10 targeted/contract suites on `45c3fd9c` (`Rule 7.5`, zero `app/` diff since `45c3fd9c`, `0` new compiler warnings), clean-checkout `verify_requirement_governance.py --check-verified-evidence` `exit 0`, and `docs/engineering/walkthroughs/ATT-9159_walkthrough.md`. |
| `1.0.79` | 2026-11-20 | Lane B Author (`ATT-8994`, `--as agent1`) | `ATT-8994` | Added `REQ-FIL-038` (`[Planned]`, `.1`–`.4`, Derived SW-only) for lock-free `MySensor.deactivateSensor()` null notification, silent `MyAccumulatorSensor`/`ProxySensor` overrides, dynamic HRM sensor deactivation, `FilterManager` disconnect clearing with accumulator/cumulative immunity & `ProxySensor` retention, and sparkline flat-line termination (`N/A - no UI strings`). |
| `1.0.80` | 2026-11-20 | Lane B Author (`ATT-8994`, `--as agent1`) | `ATT-8994` | Promoted `REQ-FIL-038` to `[Implemented]` following Stage 4 construction (`MySensor.java`, `MyAccumulatorSensor.java`, `ProxySensor.java`, `FilterManager.kt`, `ANTHeartRateDevice.java`, `BTLEHeartRateDevice.java`, `PolarOnlineStreamingBridge.kt`), `:app:assembleDebug`, `0` new Kotlin compiler warnings, and 100% PASS across all 16 unit/concurrency/contract suites. |
| `1.0.81` | 2026-11-20 | Lane B Author (`ATT-8994`, `--as agent1`) | `ATT-8994` | Promoted `REQ-FIL-038` to `[Verified]` in Stage 5 reusing Gate 4 (`ATT-9293`) verified `140/140 PASS` evidence across all 16 suites + `:app:assembleDebug` + `0` new warnings (`Rule 7.5`, `0` `app/` code drift since `b34c62cc`), `4/4` Python safety linters PASS, clean-checkout `TST-FIL-038` verbatim traceability parity, and `docs/engineering/walkthroughs/ATT-8994_walkthrough.md`. |
| `1.0.82` | 2026-11-20 | AI Agent (`ATT-8421`, `--as agent1`) | `ATT-8421` | Added `REQ-SEN-034` `[Planned]` (`REQ-SEN-034.1`–`.3`, linked to `SYSREQ-TRK-004`/`010`) for `BANALServiceRepository` persisted `baselineCircumference` IO cache + live reset propagation (`DeviceDataRepository.baselineCircumferenceChanged` buffered `SharedFlow`, `CALIBRATION_FACTOR_CHANGED` via `registerInternalReceiver()`, `clearBreadcrumbs()` / `READY -> TRACKING` reload, explicit `0.0` overwrite), strict null/non-finite GNSS accuracy/bearing skip guard with GPS-free `DualWheelTpmsEstimator` isolation, and `ATT-8422` 9-locale Baseline label parity verification. |
| `1.0.83` | 2026-11-20 | AI Agent (`ATT-8421`, `--as agent1`) | `ATT-8421` | Promoted `REQ-SEN-034` to `[Implemented]` following Stage 4 construction (`BANALServiceRepository.kt` `1,336 / 1,500` LoC, `DeviceDataRepository.kt` `764 / 1,500` LoC, `0` protected monolith edits, `0` new Kotlin compiler warnings, `75/75` PASS across `12` suites + `:app:assembleDebug`). |
| `1.0.84` | 2026-11-20 | AI Agent (`ATT-8421`, `--as agent1`) | `ATT-8421` | Promoted `REQ-SEN-034` to `[Verified]` in Stage 5 reusing Gate 4 (`ATT-9292`) independent `77/77` PASS evidence on `ba662145` (`Rule 7.5`, zero `app/` diff since `ba662145`, `BANALServiceRepository.kt = 1,354 / 1,500`, `DeviceDataRepository.kt = 769 / 1,500`, `0` protected monolith edits, `0` new Kotlin warnings, `4/4` Python safety linters PASS, clean-checkout `verify_requirement_governance.py --check-verified-evidence` `exit 0`, and `docs/engineering/walkthroughs/ATT-8421_walkthrough.md`). |
| `1.0.85` | 2026-11-20 | Lane B2 Author (`ATT-9161`, `--as agent1`) | `ATT-9161` | Added `REQ-CON-053` (`[Planned]`, `.1`–`.4`, linked to `SYSREQ-TRK-001`/`SYSREQ-TRK-002`) for unified 4-stream atomic CAS/`CoroutineStart.LAZY`/job-identity guards, bounded PMD `ERROR_ALREADY_IN_STATE` recovery across `ACC`/`GYRO`/`PPI`, deduplicated Snackbar warning (`PolarPmdStreamWarningEffect`), and 9-locale `strings_devices.xml` parity. |
| `1.0.86` | 2026-11-20 | Lane B2 Author (`ATT-9161`, `--as agent1`) | `ATT-9161` | Promoted `REQ-CON-053` to `[Implemented]` following Stage 4 construction (`PolarPmdStreamCoordinator.kt` `294` LoC, `PolarOnlineStreamingBridge.kt` shrunk `1,306 -> 1,261/1,500` LoC, `PolarPmdStreamWarningEffect.kt` `56` LoC, `TrackingTabsScreen.kt` `1,419/1,500` LoC, `DevicesTabbedScreen.kt` `813/1,500` LoC, 9-locale `strings_devices.xml`), `0` protected monolith edits, `:app:assembleDebug` + `172/172` PASS across 22 suites, and `0` new Kotlin warnings. |
| `1.0.87` | 2026-11-20 | Lane B2 Author (`ATT-9161`, `--as agent1`) | `ATT-9161` | Promoted `REQ-CON-053` to `[Verified]` in Stage 5 reusing Gate 4 (`ATT-9309` @ `80bd02ca`) `172/172 PASS` across 22 suites + `:app:assembleDebug` + `0` new warnings (`Rule 7.5`, `0` `app/` drift since `80bd02ca`), `4/4` Python safety linters PASS, clean-checkout `--check-verified-evidence` EXIT `0`, and `docs/engineering/walkthroughs/ATT-9161_walkthrough.md`. |
| `1.0.88` | 2026-11-20 | Lane B2 Author (`ATT-9161`, `--as agent1`) | `ATT-9161` | Stage 6 Bounce 1/3 heal: executed `onFinalCleanup` and `onStreamsCancelled` atomically under `slotLock` prior to slot release, added `preAcquire` exception CAS rollback in `PolarPmdStreamCoordinator.kt`, wired `cancelAllStreams { releaseOnlineAccChannels() }` in `PolarOnlineStreamingBridge.kt`, added deterministic ownership test in `PolarPmdStreamCoordinatorTest.kt`, and set `[Implemented]` pending Gate 4 / Stage 5 re-verification. |
| `1.0.89` | 2026-11-20 | Lane B2 Author (`ATT-9161`, `--as agent1`) | `ATT-9161` | Promoted `REQ-CON-053` to `[Verified]` in Stage 5 Bounce 1 reusing Gate 4 Bounce 1 (`ATT-9313` @ `79e9e1b1`) `173/173 PASS` across 22 suites + `:app:assembleDebug` + `0` new warnings (`Rule 7.5`, `0` `app/` drift since `79e9e1b1`), `4/4` Python safety linters PASS, clean-checkout `--check-verified-evidence` EXIT `0`, and refreshed `ATT-9161_walkthrough.md`. |
| `1.0.90` | 2026-11-20 | Lane B Author (`ATT-9155`, `--as agent1`) | `ATT-9155` | Added `REQ-CON-054` (`[Planned]`, `.1`–`.4`, linked to `SYSREQ-TRK-001`/`SYSREQ-TRK-002`) for alias-complete GATT/Polar unpair/delete teardown, connected-GATT discovery fallback, and shared `12 s` silent-HR watchdog & CCCD retry (`N/A - no UI strings`). |
| `1.0.91` | 2026-11-20 | Lane B Author (`ATT-9155`, `--as agent1`) | `ATT-9155` | Promoted `REQ-CON-054` to `[Implemented]` following Stage 4 construction (`BleHrmSilentConnectionWatchdog.kt`, `PolarOfflineGattCoordinator.kt`, `PolarPmdStreamCoordinator.kt`, `PolarOnlineStreamingBridge.kt`, `MyBTLEDevice.java`, `BTLEHeartRateDevice.java`, `BTSearchForNewDevicesEngine.java`, `DeviceDataRepository.kt`, `DeviceManager.java` `1,707/1,708` `+0` LoC, `0` protected monolith edits). |
| `1.0.92` | 2026-11-20 | Lane B Author (`ATT-9155`, `--as agent1`) | `ATT-9155` | Promoted `REQ-CON-054` to `[Verified]` in Stage 5 reusing Gate 4 (`ATT-9336` @ `3b81ce09`) `180/180 PASS` across 19 suites + `:app:assembleDebug` + `0` new Kotlin warnings (`Rule 7.5`, `0` `app/` drift since `3b81ce09`), `4/4` Python safety linters PASS, `--check-verified-evidence` EXIT `0`, and `docs/engineering/walkthroughs/ATT-9155_walkthrough.md`. |
| `1.0.93` | 2026-11-20 | Lane B Author (`ATT-9155`, `--as agent1`) | `ATT-9155` | Stage 6 Bounce 1/3 heal: added monotonic watchdog `generation` + `silentHrWatchdogLock` job-identity guard (`BleHrmSilentConnectionWatchdog`, `PolarOnlineStreamingBridge`, `BTLEHeartRateDevice`), stale `gatt != mBluetoothGatt` guard in `onDescriptorWriteCompleted()`, `!posted -> closeRunnable.run()` GATT close fallback in `MyBTLEDevice.disconnectFromGatt()`, and `my_btle_device.md` precision fix; set `[Implemented]` pending Gate 4 / Stage 5 re-verification. |
| `1.0.94` | 2026-11-20 | Lane B Author (`ATT-9155`, `--as agent1`) | `ATT-9155` | Promoted `REQ-CON-054` to `[Verified]` in Stage 5 Bounce 1 reusing Gate 4 Bounce 1 (`ATT-9351` @ `98a377f6`) `184/184 PASS` across 19 suites + `:app:assembleDebug` + `0` new production Kotlin warnings (`Rule 7.5`, `0` `app/` drift since `98a377f6`), `4/4` Python safety linters PASS, `--check-verified-evidence` EXIT `0`, and refreshed `docs/engineering/walkthroughs/ATT-9155_walkthrough.md`. |
| `1.0.90` | 2026-11-20 | Lane A Author (`ATT-9154`, `--as agent1`) | `ATT-9154` | Added `REQ-TRK-091` (`[Planned]`, `.1`–`.4`, linked to `SYSREQ-TRK-005`/`SYSREQ-DEX-007`) for decoupled stop-workout post-processing, armed-token isolation, atomic export deferral lock, edit-safe telemetry refresh, `shortService` FGS, and 9-locale progress notification `8047`. |
| `1.0.91` | 2026-11-20 | Lane A Author (`ATT-9154`, `--as agent1`) | `ATT-9154` | Promoted `REQ-TRK-091` to `[Implemented]` (`TrackerService.java` `3,511/3,559`, `WorkoutRepository.kt` `4,953/5,117`, `PolarVeritySenseOfflineController.kt` `1,483/1,500`, `WorkoutPostProcessing{Coordinator,Service,NotificationManager}.kt`, 9-locale `strings.xml`; `200/200` PASS across 23 suites + `:app:assembleDebug` + `0` new Kotlin warnings). |
| `1.0.92` | 2026-11-20 | Lane A Author (`ATT-9154`, `--as agent1`) | `ATT-9154` | Promoted `REQ-TRK-091` to `[Verified]` in Stage 5 reusing Gate 4 (`ATT-9341` @ `9ca92f78`) `115/115` Bounce 1 (17 suites) + `200/200` full 23-suite (`7d3b0908`) PASS + `:app:assembleDebug` + `0` new Kotlin warnings (`Rule 7.5`, `0` `app/` diff since `9ca92f78`), `4/4` Python safety linters PASS, `--check-verified-evidence` `exit 0`, and `docs/engineering/walkthroughs/ATT-9154_walkthrough.md`. |
| `1.0.93` | 2026-11-20 | Lane A Author (`ATT-9154`, `--as agent1`) | `ATT-9154` | Stage 6 Bounce 1/3 heal: overrode both 1-arg `onTimeout(startId)` and 2-arg `onTimeout(startId, fgsType)` in `WorkoutPostProcessingService.kt`, preserved transient `syncToHealthConnect` across deferred export via `MutableMap<Long, Boolean?>` + `DeferredExportDecision`, added `hostLock -> stateLock` TOCTOU protection, propagated `initialHadWarning` on drain restart, exposed `currentProgress` for `onStartCommand()`, and reset to `[Implemented]` pending Gate 4 / Stage 5 re-verification. |
| `1.0.94` | 2026-11-20 | Lane A Author (`ATT-9154`, `--as agent1`) | `ATT-9154` | Promoted `REQ-TRK-091` to `[Verified]` in Stage 5 Bounce 1 reusing Gate 4 Bounce 1 (`ATT-9361` @ `7725517b`) `113/113 PASS` (16 suites, `+6` regression tests) layered on full 23+ suite baseline + `:app:assembleDebug` + `0` new Kotlin warnings (`Rule 7.5`, `0` `app/` diff since `7725517b`), `4/4` Python safety linters PASS, `--check-verified-evidence` `exit 0`, and refreshed `ATT-9154_walkthrough.md`. |
| `1.0.96` | 2026-11-21 | Lane B Author (`ATT-9347`, `--as agent1`) | `ATT-9347` | Added `REQ-FIL-039` `[Planned]` (`REQ-FIL-039.1`–`.3`, linked to `SYSREQ-TRK-003`/`004`/`010`) for active-footstrike cycling mask + `impactRms >= 1.8` batching guard, viewing-inclination `detectGlanceShift()` filter (`recIncl <= 60°`, drop `>= 10°`), calibrated front-hip belt vs. handheld/bicep scoring tiers, and `10 s` non-glance `RUN_WAIST_HIP -> RUN_HANDHELD` dwell (`0` edits to `SpeedAndLocationDevice_ATTFused.kt`, `N/A - no UI strings`). |
| `1.0.97` | 2026-11-21 | Lane B Author (`ATT-9347`, `--as agent1`) | `ATT-9347` | Promoted `REQ-FIL-039` to `[Implemented]` following Stage 4 construction (`PhoneCarriageClassifier.kt` `1,161 / 1,500` LoC, `0` edits to `SpeedAndLocationDevice_ATTFused.kt` & monoliths; baro `0.60`/`0.45` & glance `+3.8`/`-2.2` code-grounded sync; `130/130` PASS across 11 suites, `0` new warnings, `3/3` safety linters PASS). |
| `1.0.98` | 2026-11-21 | Lane B Author (`ATT-9347`, `--as agent1`) | `ATT-9347` | Promoted `REQ-FIL-039` to `[Verified]` in Stage 5 reusing Gate 4 (`ATT-9449`) independent `130/130` PASS evidence @ `2680a799` (`Rule 7.5`, `0` `app/` diff since `2680a799`), `3/3` safety linters PASS, `--check-verified-evidence` `exit 0`, and `docs/engineering/walkthroughs/ATT-9347_walkthrough.md`. |
| `1.0.99` | 2026-11-22 | Lane 3 Author (`ATT-8949`, `--as agent1`) | `ATT-8949` | Refined `REQ-CON-049` (`[Planned]`, `.1`–`.5`) to harden negative non-Polar GATT `(false, false)` persistence + `isConfirmedNonPolarGatt` short-circuit, `Protocol.BLUETOOTH_LE` + stable pre-edit identity gating, pre-rename legacy Polar backfill & non-Polar rename suppression, empty-name resilience (removing `name.isNotEmpty()`), and Polar-service-gated `"Sense"` DIS classification (`DevicesDatabaseManager.java` untouched, `N/A - no UI strings`). |
| `1.0.100` | 2026-11-22 | Lane 3 Author (`ATT-8949`, `--as agent1`) | `ATT-8949` | Promoted `REQ-CON-049` to `[Implemented]` following Stage 4 construction across `PolarOfflineCapabilityStore.kt`, `PolarOfflineGattCoordinator.kt`, `BTLEHeartRateDevice.java`, `BTSearchForNewDevicesEngine.java`, `PolarOnlineStreamingBridge.kt`, `PolarPmdStreamCoordinator.kt`, `DeviceDataRepository.kt`, `EditDeviceViewModel.kt`, and `EditDeviceDialog.kt` (`DevicesDatabaseManager.java` untouched, `0` new UI strings). |
| `1.0.101` | 2026-11-22 | Lane 3 Author (`ATT-8949`, `--as agent1`) | `ATT-8949` | Promoted `REQ-CON-049` to `[Verified]` in Stage 5 reusing Gate 4 (`ATT-9590`) `176/176` PASS + Stage 4 `283/283` PASS (`Rule 7.5`, `0` `app/` drift), locked `emulator-5554` smoke (`0` crashes), `Rule 8.5` Light/Dark PNG audit, `ATT-9544` evidence bundle (`docs/engineering/test_evidence/tickets/ATT-8949/`), and `docs/engineering/walkthroughs/ATT-8949_walkthrough.md`. |
| `1.0.102` | 2026-11-22 | Lane 3 Author (`ATT-8949`, `--as agent1`) | `ATT-8949` | Stage 6 Bounce 1/5 heal: seeded legacy `VERITY_SENSE` from `offline_rec_` in `DeviceDataRepository.backfillLegacyPolarIdentityIfNeeded()` (blocking `"Armband" -> "Polar H10"` H10 bleed), wrapped `loadAllDevices()` backfill loop in per-device `runCatching`, fixed `PolarOfflineCapabilityStore.recordGattServiceCapabilities()` `KEY_TYPE_PREFIX` persistence (removing dead branch), added regression tests & negative-case Rule 8.5 PNG panel; reset `[Implemented]` pending Gate 4 Bounce 1. |
| `1.0.103` | 2026-11-22 | Lane 3 Author (`ATT-8949`, `--as agent1`) | `ATT-8949` | Promoted `REQ-CON-049` to `[Verified]` in Stage 5 Bounce 1 following Gate 4 Bounce 1 (`ATT-9593`), `DeviceManagementUiTest` `persistedDeviceIdentity` stub fix (`d7d42580`), full `auto_gate.py --write-bundle` PASS (`566/566` tests across `68` JUnit XMLs + `2` clean screenshots = `71` SHA-256 hashed files), clean `emulator-5554` launch smoke (`0` crashes), and refreshed `docs/engineering/walkthroughs/ATT-8949_walkthrough.md`. |
| `1.0.0` | 2026-11-22 | Lane 1 Author (`ATT-8124`, `--as agent1`) | `ATT-8124` | Created Part 3 shard (`req_tracking_cockpit_part3.md`, keeping `part1` `3,931/4,000` and `part2` `3,973/4,000` within 4,000-line cap) and added `REQ-TRK-093` `[Planned]` (`REQ-TRK-093.1`–`.4`, linked to `SYSREQ-TRK-004`/`005`, `N/A - no UI strings`). |
| `1.0.1` | 2026-11-22 | Lane 1 Author (`ATT-8124`, `--as agent1`) | `ATT-8124` | Gate 3 (`ATT-9608`) revision: added synchronous GATT close + `unregisterSensors()` + lock-outside callback close (`REQ-TRK-093.4`), post-`startRecording` anchor lifecycle & 3-case clock-inversion trimming (`REQ-TRK-093.1`/`.2`), and null/finite HR filtering, `getWorkoutSummaryUpdateData` `BSportType` resolution & single `h10Armed` snapshot (`REQ-TRK-093.3`). |
| `1.0.2` | 2026-11-22 | Lane 1 Author (`ATT-8124`, `--as agent1`) | `ATT-8124` | Promoted `REQ-TRK-093` to `[Verified]` (`192/192` PASS across 18 unit/contract suites including `TST-TRK-093.1`–`.4` and `TST-CON-054.3`, `TrackerService.java` `3,555/3,559` LoC, `MyBTLEDevice.java` `1,464/1,500` LoC, clean `emulator-5554` smoke). |
| `1.0.3` | 2026-11-22 | Lane 1 Author (`ATT-6034`, `--as agent1`) | `ATT-6034` | Added `REQ-TRK-094` `[Planned]` (`REQ-TRK-094.1`–`.4`, linked to `SYSREQ-TRK-004`/`005`, `N/A - no UI strings`) covering `TrackerService` shutdown dedup, `Number`-safe `LapTelemetryExtractor`, `PostWorkoutFinalizer`, `TrainingApplication` static teardown helpers, and parameterized Strava sync preferences & scheduling. |
| `1.0.4` | 2026-11-22 | Lane 1 Author (`ATT-6034`, `--as agent1`) | `ATT-6034` | Promoted `REQ-TRK-094` to `[Verified]` (`224/224` PASS across 34 targeted unit/contract suites including `TST-TRK-094.1`–`.4` & Stage 6 Bounce 1 lazy `activeSessionDeviceIdsProvider` + `ConcurrentHashMap.newKeySet()`, `TrackerService.java` `3,180/3,220` LoC, `TrainingApplication.java` `2,038/2,050` LoC, clean `emulator-5554` smoke). |
| `1.0.6` | 2026-11-22 | Lane 1 Author (`ATT-9498`, `--as agent1`) | `ATT-9498` | Added `REQ-TRK-095` `[Planned]` (`REQ-TRK-095.1`–`.4`, linked to `SYSREQ-TRK-005`/`013`, `N/A - no UI strings`) for race-free `TrackerService` & `WorkoutPostProcessingService` FGS startup/teardown handshakes, FIFO `mWorkoutID` finalization, and 3-OS/9-locale sweep verification. |
| `1.0.7` | 2026-11-22 | Lane 1 Author (`ATT-9498`, `--as agent1`) | `ATT-9498` | Promoted `REQ-TRK-095` (`REQ-TRK-095.1`–`.4`) to `[Verified]` (`24` JVM suites / `174/174` PASS incl. `TST-TRK-095`, `47/47` Python tooling tests PASS, `12/12` live Multi-OS & 9-language emulator sweep `PASS` in `docs/engineering/emulator_sweeps/2026-11-22_sweep.md`, `TrackerService.java` `3,207/3,220` LoC, `TrainingApplication.java` `2,040/2,050` LoC, `0` new warnings). |
| `1.0.8` | 2026-11-23 | Lane 2 Author (`ATT-9602`, `--as agent1`) | `ATT-9602` | Added `[Planned]` `REQ-FIL-040` (`Derived (SW-only)`, `.1`–`.4`) for self-adapting intra-bucket barometer dispersion variance & 3-s trimmed-mean anti-aliasing (`BarometricBucketDispersion`), corrupted-barometer DEM step-gate guard, 3-state `5 s` startup calibration grace, and ERTS low-speed braking slope damping (`N/A - no UI strings`). |
| `1.0.10` | 2026-11-23 | Lane 2 Author (`ATT-9602`, `--as agent1`) | `ATT-9602` | Promoted `REQ-FIL-040` (`.1`–`.4`) to `[Verified]` and aligned shard header `Version` (`1.0.10`) following Gate 3 (`ATT-9650`) PASS, full Stage 4 construction (`BarometricBucketDispersion.kt` `198` LoC, `KinematicAltitudeSlopeEkf.kt` `697/1,500` LoC, `AltitudeAndSlopeDevice_ATTFused.kt` `571/1,500` LoC, `ExtendedRtsAltitudeSlopeSmoother.kt` `656/1,500` LoC), `90/90` targeted unit/contract tests PASS across 8 suites, `0` new warnings, and `docs/engineering/walkthroughs/ATT-9602_walkthrough.md`. |
| `1.0.11` | 2026-11-23 | Lane 2 Author (`ATT-9601`, `--as agent1`) | `ATT-9601` | Added `[Planned]` `REQ-FIL-041` (`Derived (SW-only)`, `.1`–`.3`) for immediate zero-speed publication on stationary rejected GNSS fixes, post-pause/post-standstill `UnicycleOdometryEkf` position-velocity decoupling (`3`-fix window), and `SpeedAndLocationDevice.trustsFusedLocationSpeed()` preserving `REQ-TRK-056.2` for `GPS`/`GoogleFused` (`N/A - no UI strings`). |
| `1.0.12` | 2026-11-23 | Lane 2 Author (`ATT-9601`, `--as agent1`) | `ATT-9601` | Promoted `REQ-FIL-041` (`.1`–`.3`) to `[Verified]` following Gate 3 (`ATT-9652`) PASS, Stage 4 construction (`SpeedAndLocationDevice.java` `867/1,500`, `UnicycleOdometryEkf.kt` `882/1,500`, `SpeedAndLocationDevice_ATTFused.kt` `1,498/1,500` LoC), `146/146` targeted tests PASS across 11 suites, `0` new warnings, and `docs/engineering/walkthroughs/ATT-9601_walkthrough.md`. |
| `1.0.13` | 2026-11-23 | Lane 2 Author (`ATT-9600`, `--as agent1`) | `ATT-9600` | Added `[Planned]` `REQ-FIL-042` (`Derived (SW-only)`, `.1`–`.3`) for unified monotonic `elapsedRealtime` GNSS/IMU/wheel timestamp normalization (`AttFusedTimestampNormalizer`), OEM `> 5 s` `uptimeMillis`/epoch-ns re-anchoring, UTC boundary preservation (`MultisportTelemetryAnchor` / sidecar), out-of-order `PhoneCarriageClassifier` / `UnicycleOdometryEkf` guards, and `SpeedAndLocationDevice_ATTFused.kt <= 1,500` LoC (`N/A - no UI strings`). |
| `1.0.14` | 2026-11-23 | Lane 2 Author (`ATT-9600`, `--as agent1`) | `ATT-9600` | Promoted `REQ-FIL-042` (`.1`–`.3`) to `[Verified]` following Gate 3 (`ATT-9654`) PASS, Stage 4 construction (`AttFusedTimestampNormalizer.kt` `278` LoC, `SpeedAndLocationDevice_ATTFused.kt` shrunk `1,498 -> 1,472/1,500` LoC, `PhoneCarriageClassifier.kt` `1,175/1,500` LoC, `UnicycleOdometryEkf.kt` `888/1,500` LoC, `docs/architecture.md` `v1.0.29`), `160/160` targeted tests PASS across 13 suites (incl. Robolectric), `0` new warnings, and `docs/engineering/walkthroughs/ATT-9600_walkthrough.md`. |
| `1.0.15` | 2026-11-23 | Sprint Coordinator (`ATT-9648`) | `ATT-9648` | Tier-2 traceability reconciliation: linked `REQ-FIL-040` to `SYSREQ-TRK-008` and `REQ-FIL-041`/`REQ-FIL-042` to `SYSREQ-TRK-010` (`TST-PRO-102.3` / `TST-PRO-103.2`). |
| `1.0.16` | 2026-11-23 | Lane 1 Author (`ATT-8132`, `--as agent1`) | `ATT-8132` | Added `[Planned]` `REQ-CON-056` (`.1`–`.4`, linked to `SYSREQ-TRK-006`, `SYSREQ-TRK-007`) for canonical 2-key radar-light DataStore consolidation + one-time migration, removal of `RadarLightController.cached*`/`TrackerService.mCachedAutoPauseConfig`, 3-`StateFlow` `RadarStateRepository` split without 1-Hz snooze wakeups, and `RadarLightController` <-> `SmartBrakeLightDetector` AB-BA deadlock elimination (`N/A - no UI strings`). |
| `1.0.17` | 2026-11-23 | Lane 1 Author (`ATT-8132`, `--as agent1`) | `ATT-8132` | Promoted `REQ-CON-056` (`.1`–`.4`) to `[Verified]` following Gate 3 (`ATT-9653`) PASS, full Stage 4 construction (`TrainingApplication.java` `1,969/2,050` LoC, `TrackerService.java` `3,184/3,220` LoC, `docs/architecture.md` `v1.0.30`, `tracker_service.md` `v1.0.12`), `569/569` in-scope unit/contract tests PASS (`:app:assembleDebug` + `:app:compileDebugAndroidTestKotlin` PASS), live `emulator-5554` smoke (`0` crashes, `Rule 8.5` PNG verified), and `docs/engineering/walkthroughs/ATT-8132_walkthrough.md`. |
| `1.0.18` | 2026-11-23 | Lane 2 Author (`ATT-8991`, `--as agent1`) | `ATT-8991` | Added `[Planned]` `REQ-CON-057` (`.1`–`.4`, linked to `SYSREQ-TRK-001`) for capability-gated Polar Live-IMU HRM source selection (`CADENCE`/`STRIDES` = BLE H10 & Verity Sense; `VERTICAL_OSCILLATION`/`GROUND_CONTACT_TIME` = BLE H10 only) across `DeviceType`, `DevicesDatabaseManager`, and `SensorSourceDialog`, and removal of `DeviceType.BIKE_POWER` from `SLOPE`/`VERTICAL_SPEED`/`ASCENT`/`DESCENT` (`N/A - no UI strings`). |
| `1.0.19` | 2026-11-23 | Lane 2 Author (`ATT-8991`, `--as agent1`) | `ATT-8991` | Promoted `REQ-CON-057` (`.1`–`.4`) to `[Verified]` following Gate 3 (`ATT-9665`) PASS, full Stage 4 construction (`HrmSensorCapabilityHelper.kt` `98` LoC, `DeviceType.java` `269` LoC, `DevicesDatabaseManager.java` `1,657/1,671` LoC, `SensorSourceDialog.kt` `601/1,500` LoC), `127/127` PASS across 15 unit/Compose/contract suites (`0` new warnings), `4/4` Python safety linters PASS, live `emulator-5554` `CADENCE` `SensorSourceDialog` smoke (`0` crashes, `Rule 8.5` PNG verified), and `docs/engineering/walkthroughs/ATT-8991_walkthrough.md`. |
| `1.0.20` | 2026-11-23 | Lane 2 Author (`ATT-9605`, `--as agent1`) | `ATT-9605` | Added `[Planned]` `REQ-CON-058` (`.1`–`.2`, linked to `SYSREQ-TRK-001`) for pre-dereference `calculatedSpeed == null` early-return (before `myLog`/dereference) and standstill `null` pace (`speed > 0.0 ? 1.0 / speed : null`, direct `m/s`) in `ANTBikeSpeedDevice` and `ANTBikeSpeedAndCadenceDevice` (`N/A - 0 string changes`). |
| `1.0.21` | 2026-11-23 | Lane 2 Author (`ATT-9605`, `--as agent1`) | `ATT-9605` | Promoted `REQ-CON-058` (`.1`–`.2`) to `[Verified]` following Gate 3 (`ATT-9670`) PASS, Stage 4 construction (`ANTBikeSpeedDevice.java` `149/1,500` LoC, `ANTBikeSpeedAndCadenceDevice.java` `254/1,500` LoC), `36/36` targeted unit & contract tests PASS (`ANTBikeSpeedDeviceTest 6/6`, `ANTBikeSpeedAndCadenceDeviceTest 9/9`, `ANTBikePowerDeviceTest 10/10`, `ArchitectureConformanceContractTest 11/11`, `0` warnings), `3/3` safety linters PASS, live `emulator-5554` smoke (`0` crashes, `Rule 8.5` PNG verified), and `docs/engineering/walkthroughs/ATT-9605_walkthrough.md`. |
| `1.0.22` | 2026-11-24 | Lane 2 Author (`ATT-9469`, `--as agent1`) | `ATT-9469` | Added `[Planned]` `REQ-FIL-043` (`.1`–`.3`, linked to `SYSREQ-TRK-010`, refining `REQ-FIL-028.1`/`034.1`/`035.3`/`042.3`) for continuous non-stationary exit dwell (`nonStationarySinceMs`), `<= 1.0 s` fast exit on unambiguous motion (`wheelActiveMoving` or `effectiveSpeed >= 3.2 m/s`, `acc <= 20 m`, `!isPositionStagnant`, `!quietImu || >= 10 m` trusted displacement), and indoor `quietImu` + `acc > 20 m` multipath spike immunity in `PhoneCarriageClassifier.kt` (`N/A - 0 string changes`). |
| `1.0.23` | 2026-11-24 | Lane 2 Author (`ATT-9469`, `--as agent1`) | `ATT-9469` | Gate 3 (`ATT-9674`) revision on `[Planned]` `REQ-FIL-043`: specified `isAccuracyTrusted(acc)` rejecting `NaN`/`±Infinity`/`<= 0.0`/`> 20.0` while keeping omitted `null` compatible, gated `positionSamples.addLast(...)` on `isAccuracyTrusted(accuracyMeters)` so coarse jumps never poison `isPositionStagnant(nowMs)`, added `size >= 2` + `<= STALENESS_MS` staleness guards on `hasConfirmedDisplacement(nowMs)`, and added `UNKNOWN`-gap `nonStationarySinceMs` reset + synchronized `candidateMode`/`candidateSinceMs` clear on `STATIONARY` exit. |
| `1.0.24` | 2026-11-24 | Lane 2 Author (`ATT-9469`, `--as agent1`) | `ATT-9469` | Promoted `REQ-FIL-043` (`.1`–`.3`) to `[Verified]` following Gate 3 (`ATT-9674`) PASS, Stage 4 implementation (`PhoneCarriageClassifier.kt` `1,264/1,500` LoC, `0` edits to `SpeedAndLocationDevice_ATTFused.kt`, `0` new warnings), `149/149` targeted unit/contract tests PASS across `12` suites (`PhoneCarriageClassifierTest` `19/19`), `3/3` safety linters PASS, live `emulator-5554` smoke (`0` crashes, `Rule 8.5` PNG verified), and `docs/engineering/walkthroughs/ATT-9469_walkthrough.md`. |
| `1.0.25` | 2026-11-24 | Lane 1 Author (`ATT-9467`, `--as agent1`) | `ATT-9467` | Added `[Planned]` `REQ-FIL-044` (`.1`–`.3`, linked to `SYSREQ-TRK-003`, `SYSREQ-TRK-006`, `SYSREQ-TRK-010`, refining `REQ-FIL-028.1`/`031.1`/`034.4`/`035.1`/`039.3`/`043`) for sub-running `< 1.60 m/s` `WALKING_TRANSITION` floor, `confirmedNoFootstrikes` `RUN_*` suppression & running-gated `scoreRunHandheld` glance bonus in `PhoneCarriageClassifier`, `hasActiveRunFootstrike` wiring via `MultisportTransitionBridge`, and `MultisportTransitionDetector` `RUN` displacement/speed/corroboration guardrails (`N/A - 0 string changes`). |
| `1.0.26` | 2026-11-24 | Lane 1 Author (`ATT-9467`, `--as agent1`) | `ATT-9467` | Gate 3 (`ATT-9678`) revision on `[Planned]` `REQ-FIL-044`: replaced unbounded cumulative Phase 1/2 averaging with bounded trailing active-unpaused sliding windows (`ArrayDeque<CandidateWindowSample>`, `2 s / 3 s` Phase 1 & `9 s / 15 s` Phase 2 corroboration, `windowActiveSec > 0.0` guard, qualifying-head `enterAnchor` anchoring) eliminating slow-start lock-out and `60 s + 5 s` corroboration dilution; added `nowMs == Long.MIN_VALUE || firstSampleTimestampMs == Long.MIN_VALUE` underflow guard on `hasActiveRunFootstrike()`, explicit `@JvmStatic @JvmOverloads` preservation on `MultisportTransitionBridge.evaluateAndDispatch()`, and monotonic `timestampMs` forwarding. |
| `1.0.27` | 2026-11-24 | Lane 1 Author (`ATT-9467`, `--as agent1`) | `ATT-9467` | Promoted `REQ-FIL-044` (`.1`–`.3`) to `[Verified]` following Gate 3 (`ATT-9678`) PASS, Stage 4 implementation (`PhoneCarriageClassifier.kt` `1,312/1,500`, `MultisportTransitionDetector.kt` `496/1,500`, `MultisportTransitionBridge.kt` `239/1,500`, `SpeedAndLocationDevice_ATTFused.kt` `1,473/1,500`, `0` new warnings), `119/119` targeted unit/contract tests PASS across `10` suites (`PhoneCarriageClassifierTest` `21/21`, `MultisportTransitionDetectorTest` `11/11`), `auto_gate.py --write-bundle`, and `docs/engineering/walkthroughs/ATT-9467_walkthrough.md`. |
| `1.0.28` | 2026-11-24 | Lane 1 Author (`ATT-9242`, `--as agent1`) | `ATT-9242` | Added `[Planned]` `REQ-FIL-045` (`.1`–`.3`, linked to `SYSREQ-TRK-003`, `SYSREQ-TRK-004`, `SYSREQ-TRK-005`, refining `REQ-FIL-017.1`–`.3`/`027.1`/`032.1`) for `TIME_ACTIVE`-aware pause detection (`dt > 5 s` or `d(TIME_TOTAL)-d(TIME_ACTIVE) > 2 s && extraGap >= 2 s`), segment-independent odometry & altitude/slope ERTS decoupling, `deltaDistanceMeters = 0.0` and `verticalSpeedMps = 0.0` across auto-pause/manual pause gaps, and `Laps.db` / `DISTANCE_m_LAP` parity (`N/A - 0 string changes`). |
| `1.0.29` | 2026-11-24 | Lane 1 Author (`ATT-9242`, `--as agent1`) | `ATT-9242` | Gate 3 (`ATT-9679`) revision on `[Planned]` `REQ-FIL-045`: fixed `resolveInitialHeadingRad()` relative `(firstEast, firstNorth)` chord offset & Segment 0-only `explicitHeadingRad` (blocking 180° out-and-back inversion), added `timeActivePauseTs` timestamp advancement & null-`TIME_ACTIVE` `prevPair*` reset on any pause branch, hardened altitude `n == 1` `ascentOffset`/`descentOffset` + `fallbackInitialAlt` + DEM-only `inheritedBaroBias` handoff, and isolated `detectAndCompensateBaroResetSteps()` per segment + `updateExtrema()` `pauseGapMask` parity. |
| `1.0.30` | 2026-11-24 | Lane 1 Author (`ATT-9242`, `--as agent1`) | `ATT-9242` | Promoted `REQ-FIL-045` (`.1`–`.3`) to `[Verified]` following Gate 3 (`ATT-9679`) PASS, Stage 4 implementation (`ErtsPostWorkoutRecomputer.kt` `1,252/1,500`, `ExtendedRtsOdometrySmoother.kt` `1,042/1,500`, `ExtendedRtsAltitudeSlopeSmoother.kt` `757/1,500`, `0` new warnings), `106/106` targeted unit/Robolectric/contract tests PASS across `11` suites (`ErtsPostWorkoutRecomputerTest` `22/22`, `ExtendedRtsOdometrySmootherTest` `15/15`, `ExtendedRtsAltitudeSlopeSmootherTest` `11/11`), and `docs/engineering/walkthroughs/ATT-9242_walkthrough.md`. |
| `1.0.31` | 2026-11-24 | Lane 1 Author (`ATT-9320`, `--as agent1`) | `ATT-9320` | Added `[Planned]` `REQ-SEN-035` (`.1`–`.3`, linked to `SYSREQ-TRK-001`, `SYSREQ-TRK-003`) for `EditEquipmentDialog` `WheelPositionSelectionDialog` prompting (`Front`/`Rear`, conflict swap hints, `Unlink`), visible position summary/row badges, non-wheel sensor passthrough, and atomic `addEquipment`/`updateEquipment` persistence (`N/A - 0 string changes`). |
| `1.0.32` | 2026-11-24 | Lane 1 Author (`ATT-9320`, `--as agent1`) | `ATT-9320` | Promoted `REQ-SEN-035` (`.1`–`.3`) to `[Verified]` following `tier-b` implementation (`EditEquipmentDialog.kt` `598/1,500`, `EquipmentTabsScreen.kt` `821/1,500`, `EquipmentViewModel.kt` `452/1,500`, `EquipmentRepository.kt` `331/1,500`, `EquipmentDbHelper.java` `1,147/1,500`, `0` new warnings, `0` new strings), `64/64` targeted unit/Robolectric/contract tests PASS across `18` suites, live `emulator-5554` SQLite `Links` persistence + `0`-crash verification, `4` Light/Dark `Rule 8.5` PNG screenshots audited, and `docs/engineering/tickets/ATT-9320.md`. |
| `1.0.31` | 2026-11-24 | Lane 2 Author (`ATT-9468`, `--as agent1`) | `ATT-9468` | Added `[Planned]` `REQ-TRK-096` (`.1`–`.3`, linked to `SYSREQ-TRK-003`, `SYSREQ-TRK-005`, extending `REQ-FIL-031.3`/`REQ-TRK-090`) for committed multisport transition window monotonic `LAP_NR` / `summaryValues.LAPS` enforcement on `mDbExecutor`, strict `< targetLapNr` backfill predicates, idempotent `endWorkout()` finalization reconciliation with `baseFileName` isolation, leaf-only lock ordering, and `SWE.3` `tracker_service.md` parity (`N/A - 0 string changes`). |
| `1.0.32` | 2026-11-24 | Lane 2 Author (`ATT-9468`, `--as agent1`) | `ATT-9468` | Gate 3 (`ATT-9680`) revision on `[Planned]` `REQ-TRK-096`: decoupled workout-wide `summaryValues[WorkoutSummaries.LAPS]` floor (`maxCommittedNewLegLapNr`) from per-sample `requiredLapNr`, added combined `TIME_TOTAL IS NULL` + UTC `time` fallback SQL predicates when both columns exist, and added `baseFileName.isNullOrBlank()` short-circuit + order-preserving deduplicated merge of `null`-scoped & keyed windows in `reconcileWorkoutSamplesOnFinalization()`. |
| `1.0.33` | 2026-11-24 | Lane 2 Author (`ATT-9468`, `--as agent1`) | `ATT-9468` | Promoted `REQ-TRK-096` (`.1`–`.3`) to `[Verified]` following Gate 3 (`ATT-9680`) PASS, Stage 4 implementation (`MultisportLapCoordinator.kt` `783/1,500`, `TrackerService.java` `3,186/3,220` `+2` LoC, `tracker_service.md` `v1.0.13`, `0` edits to `WorkoutSamplesDatabaseManager.java`/`BANALService.java`/`DeviceManager.java`/`WorkoutRepository.kt`, `0` new warnings), `108/108` targeted unit/Robolectric/contract tests PASS across `11` suites (`MultisportLapCoordinatorTest` `10/10`, `TrackerServiceMultisportMonotonicLapTest` `1/1`), and `docs/engineering/walkthroughs/ATT-9468_walkthrough.md`. |
| `1.0.34` | 2026-11-24 | Lane 2 Author (`ATT-9511`, `--as agent1`) | `ATT-9511` | Added `[Planned]` `REQ-TRK-097` (`.1`–`.3`, linked to `SYSREQ-TRK-006`) for dynamic 9-language re-localization of unmodified default SQLite tracking tab names (`text_default`, `tab_power`, `tab_map`, `tab_laps`) across repository & Compose UI while preserving user-renamed custom tab titles (`N/A - 0 string changes`). |
| `1.0.35` | 2026-11-24 | Lane 2 Author (`ATT-9511`, `--as agent1`) | `ATT-9511` | Promoted `REQ-TRK-097` (`.1`–`.3`) to `[Verified]` following Stage 4 implementation (`TrackingTabTitleResolver.kt` `126/1,500`, `TrackingViewsRepository.kt` `707/1,500`, `TrackingTabsScreen.kt` `1,460/1,500`, `TrackingTabPreviewHeader.kt` `122/1,500`, `TrackingTabConfigHeader.kt` `193/1,500`, `0` new production warnings, `0` string changes), `125/125` targeted unit/Robolectric/Compose/contract tests PASS across `19` suites, live `emulator-5554` `de -> es -> ja` locale-switch verification (`3` `Rule 8.5` PNGs inspected, `0` crashes in `logcat`), and `docs/engineering/tickets/ATT-9511.md`. |
| `1.0.38` | 2026-11-24 | Lane 2 Author (`ATT-8674`, `--as agent1`) | `ATT-8674` | Aligned `REQ-CON-048` `[Verified]` Acceptance Criteria with `REQ-CON-047.3` (`ATT-8674`): `OFF` top-left & `AUTO` top-right (`[OFF, AUTO], [PELOTON, SOLID], [NIGHT_FLASH, DAY_FLASH]`; StVZO `[OFF, AUTO], [SOLID]`). |
| `1.0.36` | 2026-11-24 | Lane 1 Author (`ATT-8958`, `--as agent1`) | `ATT-8958` | Refined & promoted `REQ-TRK-089` (`.1`–`.3`) to `[Verified]` following `tier-b` implementation (`RadarEdgeOverlay.kt` `1,318/1,500` LoC, `0` new warnings, `0` string edits): replaced V1 `TwoWheeler` with `DirectionsCar`, enlarged stadium markers (`>= 92×42..114×52 dp`, `18–21.sp` bold `tnum`), gated `RadarFullScreenLaneGuides` on `hasFullScreen2DLateralData`, eliminated full-screen fill alpha pulsing + added per-target `stepThreatHysteresis` (`3`/`4`-frame), verified `58/58` PASS (`RadarEdgeOverlayTest` `42/42`, `ThemeColorCentralizationAuditTest` `5/5`, `ArchitectureConformanceContractTest` `11/11`) + live `emulator-5554` Light/Dark `Rule 8.5` PNGs (`0` crashes) and `docs/engineering/tickets/ATT-8958.md`. |
| `1.0.40` | 2026-11-24 | Lane 1 Author (`ATT-8959`, `--as agent1`) | `ATT-8959` | Added & verified `REQ-TRK-098` (`.1`–`.3`, linked to `SYSREQ-TRK-004`) for optional Full-Screen Radar top-down ("GTA-1 style") overhead Canvas vehicle markers (`RadarTopDownVehicleMarker.kt` `713/1,500`, `RadarEdgeOverlay.kt` `1,334/1,500`, `RadarSettingsSection.kt` `603/1,500`, `TrackingTabsScreen.kt` `1,461/1,500`, `0` new prod warnings, `9/9` locale parity across `values*/strings_radar.xml`), `84/84` targeted tests PASS across `6` suites, live `emulator-5554` Settings + Light/Dark `Convoy` `Rule 8.5` PNGs (`0` crashes), and `docs/engineering/tickets/ATT-8959.md`. |
| `1.0.39` | 2026-11-24 | Lane 2 Author (`ATT-8673`, `--as agent1`) | `ATT-8673` | Added `[Planned]` `REQ-CON-059` (`.1`–`.4`, linked to `SYSREQ-TRK-006`, `SYSREQ-TRK-007`, refining `REQ-CON-031`/`034`/`035`/`047`/`056`) for immediate manual-to-Automatic evaluation & mid-ride `SmartRadarLightEngine.start(ctx)` on `setAutoMode()`, debounced `cycleNextMode()` (`OFF -> AUTO`) coalescing & truthful `lastDispatchedMode`, generation-guarded `Mutex` DataStore persistence, and brake-preemption / deadlock-free concurrency (`N/A - 0 string changes`). |
| `1.0.40` | 2026-11-24 | Lane 2 Author (`ATT-8673`, `--as agent1`) | `ATT-8673` | Gate 3 (`ATT-9682`) revision on `[Planned]` `REQ-CON-059`: deferred `persistSelectionAsync()` into `flushDebouncedDispatch()` (zero premature `editAndSync` writes during rapid `cycleNextMode()`), defined exact `pendingPersistedAutoMode` / `shouldIgnoreStaleDataStoreAutoMode()` state machine against mid-ride `collectLatest` stale-`false` kill-races, added `resolveActiveConfig(..., syncEngine = false)` post-stop non-resuscitation, added `isWorkoutPaused` sensor gate, removed `@Synchronized` in favor of leaf `engineLock` + `committed`-gated `setAutomationLightMode()`, and ordered external `clearManualOverrideForExternalAuto()` before `isAutomationEnabled = true`. |
| `1.0.41` | 2026-11-24 | Lane 2 Author (`ATT-8673`, `--as agent1`) | `ATT-8673` | Promoted `REQ-CON-059` (`.1`–`.4`) to `[Verified]` following Gate 3 (`ATT-9682`) PASS, Stage 4 implementation (`RadarLightController.kt` `961/1,500`, `SmartRadarLightEngine.kt` `684/1,500`, `0` new warnings, `0` UI/string/schema edits), `228/228` targeted unit & contract tests PASS across `15` suites (`RadarLightControllerTest 42/42`, `SmartRadarLightEngineTest 10/10`, `RadarBrakeLightConcurrencyStressTest 7/7`), SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-8673/`), and `docs/engineering/walkthroughs/ATT-8673_walkthrough.md`. |
| `1.0.43` | 2026-11-24 | Lane 2 Author (`ATT-9178`, `--as agent1`) | `ATT-9178` | Refined `REQ-CON-052` (`.1`–`.3`) to `[Planned]` (linked to `SYSREQ-TRK-002`): restricted periodic re-search strictly to lost/MIA sensors (`hasConnectedInSession() == true`), added workout-end (`TRACKING`/`PAUSED -> READY`/`IDLE`) disconnected MIA reset & `READY` GATT-133 initial-search termination, tightened presets to `15s / 30s / 1m / 2m` (default `1m` = `60 s`) with legacy `300`/`600 -> 120 s` clamping/snapping, and updated 9-locale `strings_devices.xml` parity (`ATT-8965` follow-up). |
| `1.0.44` | 2026-11-24 | Lane 2 Author (`ATT-9178`, `--as agent1`) | `ATT-9178` | Gate 3 (`ATT-9686`) revision on `[Planned]` `REQ-CON-052.2`: hardened `SEARCHING`-safe `resetSessionConnectionState()` in `MyBTLEDevice` & `PolarOnlineStreamingBridge` (preventing search-queue wedge & tearing down in-flight background Polar reconnects under `gattActionLock`), gated `MyBTLEDevice.onConnectionStateChange(STATE_DISCONNECTED)` strictly on `!mHasConnectedInSession && !isMidSessionOrWorkoutActive()` regardless of `isSearching()`, mandated eager `mPeriodicRetryCoordinator` instantiation + unconditional `onTrackingModeChanged()` before `READY`/`IDLE`, and added `device === current` identity guard + delay clear in `enqueueDeviceForPeriodicResearch()`. |
| `1.0.45` | 2026-11-24 | Lane 2 Author (`ATT-9178`, `--as agent1`) | `ATT-9178` | Promoted `REQ-CON-052` (`.1`–`.3`) to `[Verified]` following Gate 3 (`ATT-9686`) PASS, Stage 4 implementation (`DeviceManager.java` `1,681/1,708`, `MyBTLEDevice.java` `1,489/1,500`, `PolarOnlineStreamingBridge.kt` `1,472/1,500`, `MyRemoteDevice.java` `186`, `DeviceSearchPeriodicRetryCoordinator.kt` `291`, `SensorSearchSettings.kt`, `SensorReconnectBackoffPolicy.kt`, `SearchSettingsDialog.kt`, `SensorSearchTuningSection.kt`, `prefs_search.xml`, 9-locale `strings_devices.xml`, `docs/architecture.md` `v1.0.36`, `banal_service.md` `v1.0.11`, `my_btle_device.md` `v1.0.14`), `154/154` PASS across `13` targeted unit/Compose/contract suites, live `emulator-5554` Light/Dark `Rule 8.5` PNG verification (`0` crashes, live legacy `300 -> 120` clamping verified), and `docs/engineering/walkthroughs/ATT-9178_walkthrough.md`. |
| `1.0.46` | 2026-11-24 | Lane 2 Author (`ATT-8996`, `--as agent1`) | `ATT-8996` | Added `[Planned]` `REQ-CON-060` (`.1`–`.3`, linked to `SYSREQ-TRK-001`) for shared pure-JVM `BleDisStringSanitizer`, NUL-byte stripping across all BLE GATT/GAP/Polar DIS read sites, `PolarOfflineCapabilityStore` self-healing & `PolarOfflineGattCoordinator` NUL-safe matching, and `Devices.db` write/read sanitization + idempotent v14->v15 row-cleanup migration (`N/A - 0 string changes`). |
| `1.0.47` | 2026-11-24 | Lane 2 Author (`ATT-8996`, `--as agent1`) | `ATT-8996` | Promoted `REQ-CON-060` (`.1`–`.3`) to `[Verified]` following Gate 3 (`ATT-9687`) PASS, Stage 4 implementation (`BleDisStringSanitizer.kt` `154/1,500`, `DevicesDatabaseManager.java` `1,665/1,671`, `PolarOfflineGattCoordinator.kt` `1,487/1,500`, `MyBTLEDevice.java` untouched `1,494/1,500`, `PolarOfflineCapabilityStore.kt` `505/1,500`, `BTSearchForNewDevicesEngine.java`, `BTLEHeartRateDevice.java`, `BTLERadarDevice.java`, `PolarPmdStreamCoordinator.kt`, `RawDeviceDataProvider.kt`, `DeviceDataRepository.kt`), `196/196` PASS across `17` targeted unit/Robolectric/migration/contract suites (`0` new warnings, `0` string edits), and `docs/engineering/walkthroughs/ATT-8996_walkthrough.md`. |
| `1.0.48` | 2026-11-24 | Lane 1 Author (`ATT-8731`, `--as agent1`) | `ATT-8731` | Added `[Planned]` `REQ-CON-061` (`.1`–`.4`, linked to `SYSREQ-TRK-002`, refining `REQ-CON-030.2`/`.8`) for `RadarState.isV2BondingRequired` + `v2BondingDeviceAddress` detection/clearing in `BTLERadarDevice`/`RadarStateRepository`, Android 12+/13+ permission-safe `RadarBluetoothBondingHelper`, `EditDeviceDialog` inline `RadarV2BondingHintCard`, `READY`-only `RadarV2BondingSnackbarEffect`, and 9-locale `strings_radar.xml` parity. |
| `1.0.49` | 2026-11-24 | Lane 1 Author (`ATT-8731`, `--as agent1`) | `ATT-8731` | Gate 3 (`ATT-9688`) revision on `[Planned]` `REQ-CON-061`: established `RadarStateRepository` (under `threatLock`) as single source of truth removing cached `mIsV2BondingRequired` (eliminating 4–8 Hz resurrection), added `mBondReceiverLock` + `unregisterSensors()` remote-disconnect teardown in `BTLERadarDevice`, specified `FLAG_ACTIVITY_NEW_TASK` for non-`Activity` contexts, trimmed case-insensitive MAC matching, and `LaunchedEffect(snackbarHostState, isAllowedToShow)` pre-latch gating. |
| `1.0.50` | 2026-11-24 | Lane 1 Author (`ATT-8731`, `--as agent1`) | `ATT-8731` | Promoted `REQ-CON-061` (`.1`–`.4`) to `[Verified]` following Gate 3 (`ATT-9688`) PASS, Stage 4 implementation (`RadarState.kt` `148`, `RadarStateRepository.kt` `395/1,500`, `RadarBluetoothBondingHelper.kt` `155`, `BTLERadarDevice.java` `1,457/1,500`, `EditDeviceDialog.kt` `1,853/2,004`, `RadarV2BondingHintCard.kt` `228`, `RadarV2BondingSnackbarEffect.kt` `80`, `DevicesTabbedScreen.kt` `815/1,500`, `TrackingTabsScreen.kt` `1,461/1,500`, 9-locale `strings_radar.xml`; `0` new Kotlin warnings), `256/256` PASS across `24` targeted suites, `Rule 8.5` Light/Dark card + live `emulator-5554` smoke PNGs (`0` crashes), SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-8731/`, and `docs/engineering/walkthroughs/ATT-8731_walkthrough.md`. |
| `1.0.51` | 2026-11-24 | Lane 1 Author (`ATT-8731`, `--as agent1`) | `ATT-8731` | Stage 6 Bounce 1/5 heal & rebase onto `sprint/2026-11-24_02_Spät` (`27436048` / `Devices.db` v15): scoped `RadarV2BondingSnackbarEffect` (`93` LoC) dismissal strictly to owned `RadarV2BondingSnackbarVisuals`, enforced `BLE == CONNECTED` guard in `RadarStateRepository.setV2BondingRequired(true, ...)` (`398/1,500`) + `mBondSessionActive`/`mBondDeviceShutDown` concurrent-disconnect/shutdown double-check under `mBondReceiverLock` in `BTLERadarDevice.java` (`1,480/1,500`), short-circuited `BOND_BONDING -> BONDING_INITIATED` in `RadarBluetoothBondingHelper.kt` (`158`), verified `261/261` PASS across `24` suites (`0` new Kotlin warnings) + clean `emulator-5554` `Devices.db` v15 smoke (`0` crashes). |
| `1.0.52` | 2026-11-24 | Lane 2 Author (`ATT-8723`, `--as agent1`) | `ATT-8723` | Added `[Planned]` `REQ-CON-062` (`.1`–`.3`, linked to `SYSREQ-TRK-001`) for universal post-`configureServices` `MyBTLEDevice` `0x2A29` reconnect backfill via `BleDisReconnectBackfillHelper.kt`, non-blocking `mHandler`-dispatched sanitized persistence, deduplicated Polar `0x2A24`/`0x2A25` reads with cold-start alias hydration, and monolith LoC compliance (`N/A - 0 string changes`). |
| `1.0.53` | 2026-11-24 | Lane 2 Author (`ATT-8723`, `--as agent1`) | `ATT-8723` | Promoted `REQ-CON-062` (`.1`–`.3`) to `[Verified]` following Gate 3 (`ATT-9689`) PASS, Stage 4 implementation (`BleDisReconnectBackfillHelper.kt` `182/1,500`, `MyBTLEDevice.java` `1,498/1,500`, `BTLEHeartRateDevice.java` `583/1,500`, `DevicesDatabaseManager.java` untouched `1,665/1,671`, `BTLERadarDevice.java` untouched `1,333/1,500`), `178/178` PASS across `12` targeted unit & contract suites (`0` new production warnings, `0` string edits), clean live `emulator-5554` smoke (`0` crashes, `Rule 8.5` PNG verified), and `docs/engineering/walkthroughs/ATT-8723_walkthrough.md`. |
| `1.0.55` | 2026-11-25 | Lane 2 Author (`ATT-8722`, `--as agent1`) | `ATT-8722` | Added `[Planned]` `REQ-CON-063` (`.1`–`.3`, linked to `SYSREQ-TRK-001`, refining `REQ-CON-001`) for `com.garmin.fit.Manufacturer` + sparse pure-Java `Map<Integer, String>` lookup with `Locale.ROOT` token formatting and `337`–`350` index-shift elimination (`N/A - 0 string changes`). |
| `1.0.56` | 2026-11-25 | Lane 2 Author (`ATT-8722`, `--as agent1`) | `ATT-8722` | Promoted `REQ-CON-063` (`.1`–`.3`) to `[Verified]` following Stage 4 implementation (`Manufacturer.java`, `ManufacturerTest.kt`, `0` new warnings, `0` UI/string edits), `59/59` targeted unit & contract tests PASS across 5 suites, clean live `emulator-5554` smoke (`0` crashes, `Rule 8.5` PNG inspected), and `docs/engineering/tickets/ATT-8722.md`. |
| `1.0.57` | 2026-11-25 | Lane 2 Author (`ATT-8446`, `--as agent1`) | `ATT-8446` | Added `[Planned]` `REQ-CON-064` (`.1`–`.3`, linked to `SYSREQ-TRK-001`, refining `REQ-CON-057`/`REQ-SET-112`) for `polarLiveImuEnabled` opt-in, `isPaired`, and Android 13+ (`TIRAMISU`) gating in `HrmSensorCapabilityHelper`, `SensorSourceDialog`, and `DevicesDatabaseManager` (`N/A - 0 string changes`). |
| `1.0.58` | 2026-11-25 | Lane 2 Author (`ATT-8446`, `--as agent1`) | `ATT-8446` | Promoted `REQ-CON-064` (`.1`–`.3`) to `[Verified]` following Stage 4 implementation (`HrmSensorCapabilityHelper.kt` `121/1,500`, `SensorSourceDialog.kt` `609/1,500`, `DevicesDatabaseManager.java` `1,667/1,671`, `0` edits to `EditDeviceDialog.kt`, `0` new warnings, `0` string edits), `117/117` targeted unit/Compose/contract tests PASS across 14 suites, live `emulator-5554` `CADENCE` `SensorSourceDialog` smoke (`0` crashes, `3` `Rule 8.5` PNGs inspected), and `docs/engineering/tickets/ATT-8446.md`. |
| `1.0.60` | 2026-11-25 | Lane 3 Author (`ATT-9695`, `--as agent1`) | `ATT-9695` | Added `[Planned]` `REQ-FIL-046` (`.1`–`.3`, linked to `SYSREQ-TRK-001`, `SYSREQ-TRK-003`, `SYSREQ-TRK-010`, refining `REQ-FIL-029`/`REQ-FIL-030`) for Tier-4 `mResolvedBSportType` propagation (`TrackerService` -> `BANALService.getEffectiveBSportType()`), `6.0 s` sustained unclassified walking dwell in `SmartphoneImuCadenceEstimator`, strict `CYCLING`/`OTHER`/`STATIONARY` suppression, and `SpeedAndLocationDevice_ATTFused` 1-Hz effective-sport sync (`N/A - 0 string changes`). |
| `1.0.61` | 2026-11-25 | Lane 3 Author (`ATT-9695`, `--as agent1`) | `ATT-9695` | Promoted `REQ-FIL-046` (`.1`–`.3`) to `[Verified]` following Gate 3 (`ATT-9697`) PASS + all 4 Watchpoints + empirical Pixel 10 replay calibration (`UNKNOWN_WALK_CONFIRM_DWELL_MS = 25_000L` rejecting `18–20 s` pre-ride driveway bike-pushing in `2026-11-22_081402`; `KinematicSportTypeDiscriminator.MIN_BIKE_CARRIAGE_VOTE_SPEED_MPS = 1.8` eliminating walking-speed `BIKE_FRONT_POCKET` false latches in `2026-11-23_171814`), Stage 4 implementation (`BANALService.java` `1,121/1,500`, `TrackerService.java` `3,193/3,220`, `SmartphoneImuCadenceEstimator.kt` `1,120/1,500`, `KinematicSportTypeDiscriminator.kt` `537/1,500`, `SpeedAndLocationDevice_ATTFused.kt` `1,489/1,500`; `banal_service.md` `v1.0.12`, `tracker_service.md` `v1.0.14`; `0` new warnings, `0` string edits), `190/190` PASS across `15` targeted unit/Robolectric/replay/contract suites, live `emulator-5554` smoke (`0` crashes, `Rule 8.5` PNG verified), and `docs/engineering/walkthroughs/ATT-9695_walkthrough.md`. |
| `1.0.62` | 2026-11-25 | Lane 2 Author (`ATT-9694`, `--as agent1`) | `ATT-9694` | Added `[Planned]` `REQ-FIL-047` (`.1`–`.3`, linked to `SYSREQ-TRK-003`, `SYSREQ-TRK-006`, `SYSREQ-TRK-010`, refining `REQ-FIL-028`/`030`/`031`/`034`/`035`/`044`/`046`) for pure-JVM bounded `SportSpeedPriors` + off-main-thread `SportTypes` loader (`SDK_INT == 0` safe), walking-speed `BIKE_*` suppression in `PhoneCarriageClassifier` & `KinematicSportTypeDiscriminator`, and symmetric sliding-window `BIKE` guardrails in `MultisportTransitionDetector` (`N/A - 0 string changes`). |
| `1.0.63` | 2026-11-25 | Lane 2 Author (`ATT-9694`, `--as agent1`) | `ATT-9694` | Promoted `REQ-FIL-047` (`.1`–`.3`) to `[Verified]` following Gate 3 (`ATT-9700`) PASS + all 3 watchpoints (`@Volatile mIsShuttingDown`, `SpeedAndLocationDevice_ATTFused.kt` `1,495/1,500`, deterministic `SportSpeedPriorsLoader.executorOverride`), empirical trailing `3.0 s` `sustainedGnssSpeedMps` + `unambiguousMotionExit` bypass + `1.2 s` interleaved-sample hold (`PhoneCarriageClassifier.kt` `1,384/1,500`, `MultisportTransitionDetector.kt` `549/1,500`, `KinematicSportTypeDiscriminator.kt` `555/1,500`, `SportTypeDatabaseManager.java` `970/1,500`, `SportSpeedPriors.kt` `151`, `SportSpeedPriorsLoader.kt` `110`), `140/140` PASS across `15` targeted suites (`0` new warnings), `:app:replayRawTelemetry` across all 4 Pixel 10 sidecars (`0.0%` `BIKE_*`, `0` phantom `BIKE` locks/transitions on `093732`/`171814`/`182416`; `BIKE` established & `0` walking strides on `081402`), and `docs/engineering/walkthroughs/ATT-9694_walkthrough.md`. |
| `1.0.64` | 2026-11-25 | Lane 2 Author (`ATT-9693`, `--as agent1`) | `ATT-9693` | Added `[Planned]` `REQ-FIL-048` (`.1`–`.3`, linked to `SYSREQ-TRK-003`, `SYSREQ-TRK-004`, `SYSREQ-TRK-005`, refining `REQ-FIL-016`/`017`/`023`/`033`/`037`/`040`) for datum-invariant 3-State `KinematicAltitudeSlopeEkf` reference coupling (`k2 = -k0`) + 3×3 barometer Joseph SPD and `ExtendedRtsAltitudeSlopeSmoother` initial QNH bias seeding, baro-armed DEM variance/step gating, and smooth walking-speed `q_g` regularization (`N/A - 0 string changes`). |
| `1.0.65` | 2026-11-25 | Lane 2 Author (`ATT-9693`, `--as agent1`) | `ATT-9693` | Promoted `REQ-FIL-048` (`.1`–`.3`) to `[Verified]` following Gate 3 (`ATT-9704`) PASS + both watchpoints (`p[0][0]` baro-armed `16.0 m²` parity, `!isBaroResetStep`/finite-baro/DEM-jump-only step gate) + smooth quadratic `DEM_DATUM_BLEND_THRESHOLD_M = 1.5` blend + un-Hubered delayed initial QNH anchor (`KinematicAltitudeSlopeEkf.kt` `737/1,500`, `ExtendedRtsAltitudeSlopeSmoother.kt` `821/1,500`, `0` new warnings), `111/111` PASS across `8` targeted suites, `:app:replayRawTelemetry` across all 4 Pixel 10 sidecars (`093732`/`171814`/`182416`/`081402`), and `docs/engineering/walkthroughs/ATT-9693_walkthrough.md`. |
| `1.0.66` | 2026-11-25 | Lane 1 Author (`ATT-9712`, `--as agent1`) | `ATT-9712` | Added `[Planned]` `REQ-FIL-049` (`.1`–`.3`, linked to `SYSREQ-TRK-003`, `SYSREQ-TRK-006`, `SYSREQ-TRK-010`, refining `REQ-FIL-030`/`046`/`047`) for coarse-GNSS (`acc > 20 m`) rejection, `STATIONARY` zero-drift/no-histogram/no-leak guards (with active external bike-wheel hardware bypass), interleaved `0.0 m/s` coasting-streak clearing, and carriage-first accuracy-gated wiring in `SpeedAndLocationDevice_ATTFused` (`+0` LoC) & `OfflineTelemetryReplayHarness` (`N/A - 0 string changes`). |
| `1.0.67` | 2026-11-25 | Lane 1 Author (`ATT-9712`, `--as agent1`) | `ATT-9712` | Promoted `REQ-FIL-049` (`.1`–`.3`) to `[Verified]` following Gate 3 (`ATT-9731`) PASS + all 3 watchpoints (monotonic `timestampMs >= lastSpeedTimestampMs` coasting-streak clear, `accValid && acc <= UnicycleOdometryEkf.MAX_GNSS_ACCURACY_METERS` + `syncCadenceSportHint` replay parity, `SpeedAndLocationDevice_ATTFused.kt = 1,495/1,500` LoC `+0` net), `KinematicSportTypeDiscriminator.kt = 607/1,500` LoC, `0` new warnings, `127/127` PASS across `10` targeted/contract suites (incl. archived Pixel 10 `2026-11-23_182416` `0` `BIKE` rows & `2026-11-22_081402` `BIKE` preserved), and `docs/engineering/walkthroughs/ATT-9712_walkthrough.md`. |
| `1.0.68` | 2026-11-25 | Lane 1 Author (`ATT-9712`, `--as agent1`) | `ATT-9712` | Stage 6 Bounce 1/5 heal on `REQ-FIL-049.1`: guarded `onCarriageMode` on `timestampMs >= 0L`, switched `hasActiveExternalBikeHardware(nowMs)` to symmetric `abs(nowMs - lastExternalBikeSpeedTimestampMs) <= SPEED_STALE_MS` for `10–500 ms` cross-sensor lag parity (`SpeedAndLocationDevice_ATTFused.kt:517`), and ignored lower-authority GNSS speed (`!isExternalBikeHardware`) while active wheel hardware is moving (`KinematicSportTypeDiscriminator.kt = 611/1,500`, `SpeedAndLocationDevice_ATTFused.kt = 1,495/1,500`). |
| `1.0.69` | 2026-11-26 | Lane 1 Author (`ATT-9710`, `--as agent1`) | `ATT-9710` | Added `[Planned]` `REQ-FIL-050` (`.1`–`.3`, linked to `SYSREQ-TRK-003`, `SYSREQ-TRK-006`, `SYSREQ-TRK-010`, refining `REQ-FIL-028`/`039`/`043`) for direction-agnostic handling/reorientation detection (gyro+gravity, gyro-free, rotvec-free) and asymmetric handling-gated carriage transition priors with post-handling settled dwell & `60 s` silent fallback in `PhoneCarriageClassifier.kt` (`N/A - 0 string changes`). |
| `1.0.70` | 2026-11-26 | Lane 1 Author (`ATT-9710`, `--as agent1`) | `ATT-9710` | Promoted `REQ-FIL-050` (`.1`–`.3`) to `[Verified]` following Gate 3 (`ATT-9733`) PASS + all 3 watchpoints (`PhoneCarriageClassifier.kt = 1,476/1,500` LoC, `0` edits to `SpeedAndLocationDevice_ATTFused.kt`, `STARTUP_REFINEMENT_WINDOW_MS = 10_000L`, rigid flat-mount `>= 52°`/`<= 2.5°`/`<= 15°` clause), `111/111` PASS across `6` targeted/contract suites (`0` new warnings), live `:app:replayRawTelemetry` on `2026-11-22_081402` (`BIKE_JERSEY_BACK = 0.0%`, `BIKE_FRONT_POCKET = 55.0%`, `11` transitions), and `docs/engineering/walkthroughs/ATT-9710_walkthrough.md`. |
| `1.0.71` | 2026-11-26 | Lane 1 Author (`ATT-9753`, `--as agent1`) | `ATT-9753` | Added `[Planned]` `REQ-FIL-051` (`.1`–`.4`, linked to `SYSREQ-TRK-004`, `SYSREQ-TRK-008`, refining `REQ-UI-199` & `REQ-CON-017`) for tight proximity (`<= 30 m`), trusted GNSS accuracy (`<= 15 m`), unlocked DEM consistency (`<= 15 m`), and mid-workout drift-envelope gating across `KnownLocationCalibrationPolicy.kt`, `BANALServiceRepository.kt`, `TrackingTabsViewModel.kt`, and `AltitudeFromPressureDevice.java` (`N/A - 0 string changes`). |
| `1.0.72` | 2026-11-26 | Lane 1 Author (`ATT-9753`, `--as agent1`) | `ATT-9753` | Gate 3 (`ATT-9766`) revision on `[Planned]` `REQ-FIL-051.1`/`.2`: made `initPressureSensor()` `synchronized` with RAM-first `isTrustedGnssAccuracy` pre-gate before SQLite & latching `mPressureSensorInitialized`, added `synchronized applyAsyncDemBaselineIfUncalibrated` stale-DEM race guard, specified nullable `lastAutoCalibrationTimestampMs: Long?` rising-edge seed + `if (dispatched || !isCalibrated)` guard, pinned `@JvmStatic @JvmOverloads` `evaluate(...)` signature with nullable `elevationSource` & `latLng` guard, and unified `haversineDistanceMeters` across both entry points. |
| `1.0.73` | 2026-11-26 | Lane 1 Author (`ATT-9753`, `--as agent1`) | `ATT-9753` | Promoted `REQ-FIL-051` (`.1`–`.4`) to `[Verified]` following Gate 3 (`ATT-9766`) PASS, Stage 4 implementation (`KnownLocationCalibrationPolicy.kt` `222/1,500`, `BANALServiceRepository.kt` `1,498/1,500`, `TrackingTabsViewModel.kt` `677/1,500`, `AltitudeFromPressureDevice.java` `543/1,500`; `0` new warnings, `0` string edits), `74/74` Tier-1 unit & contract tests PASS across 7 suites, live `emulator-5554` cold-launch smoke (`0` crashes, `ATT-9753_emulator_smoke.png` inspected via `read_file`), SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-9753/`, and `docs/engineering/walkthroughs/ATT-9753_walkthrough.md`. |
| `1.0.74` | 2026-11-26 | Lane 1 Author (`ATT-9751`, `--as agent1`) | `ATT-9751` | Added `[Planned]` `REQ-FIL-052` (`.1`–`.3`, linked to `SYSREQ-TRK-003`, `SYSREQ-TRK-006`, `SYSREQ-TRK-010`, refining `REQ-FIL-039.2`) hardening `PhoneCarriageClassifier.detectGlanceShift()` (`delta >= 24°`, `recIncl <= 45°`, `drop >= 20°`, dual-path wrist gyro `>= 4.5 rad/s` OR settled flat hold `<= 36°` / `recSd <= 3.5°`, monotonic guard) against waist-belt tilt drift (`N/A - 0 string changes`). |
| `1.0.75` | 2026-11-26 | Lane 1 Author (`ATT-9751`, `--as agent1`) | `ATT-9751` | Promoted `REQ-FIL-052` (`.1`–`.3`) to `[Verified]` following Gate 3 (`ATT-9769`) PASS, Stage 4 implementation (`PhoneCarriageClassifier.kt` `1,491/1,500` LoC, symmetric `allowGlanceTerm` & cycling prior guard, `0` edits to `SpeedAndLocationDevice_ATTFused.kt`, `0` new warnings, `0` string edits), Tier-1 dependent/contract tests (`115/115` PASS across 6 suites; `112/112` in 5 `auto_gate.py` JUnit XMLs + `3/3` `InterfaceSignatureDriftContractTest`), live `:app:replayRawTelemetry` on `2026-11-26_162202.phone_raw.csv.gz` (`RUN_HANDHELD` `29.5% -> 1.3%`, `RUN_WAIST_HIP = 91.0%`, `WALKING_TRANSITION = 6.8%`, transitions `66 -> 19`), SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-9751/`, and `docs/engineering/walkthroughs/ATT-9751_walkthrough.md`. |
| `1.0.76` | 2026-11-27 | Lane 1 Author (`ATT-9750`, `--as agent1`) | `ATT-9750` | Added `[Planned]` `REQ-FIL-053` (`.1`–`.3`, linked to `SYSREQ-TRK-003`, `SYSREQ-TRK-006`, `SYSREQ-TRK-010`, refining `REQ-FIL-043.3` & `REQ-FIL-047.2`) gating `PhoneCarriageClassifier` `lastGnssSpeedMps` & `gnssSpeedSamples` admission on `isAccuracyTrusted(accuracyMeters)` (`<= 20.0 m`) and resetting `candidateSinceMs` on `UNKNOWN` gaps (`N/A - 0 string changes`). |
| `1.0.77` | 2026-11-27 | Lane 1 Author (`ATT-9750`, `--as agent1`) | `ATT-9750` | Gate 3 (`ATT-9779`) revision on `[Planned]` `REQ-FIL-053.1`/`.2`: added `gnssSpeedSamples.clear()` on `!accTrusted` (blocking stale pre-outage `2.98 m/s` blending on `< 2 s` walk resumption) and widened no-speed `UNKNOWN` guard (`effectiveRunStepFreqHz == null || effectiveRunStepFreqHz < 1.15`) protecting slow doorway `TYPE_STEP_DETECTOR` walkers (`0.40..<1.15 Hz`). |
| `1.0.78` | 2026-11-27 | Lane 1 Author (`ATT-9750`, `--as agent1`) | `ATT-9750` | Promoted `REQ-FIL-053` (`.1`–`.3`) to `[Verified]` following Gate 3 (`ATT-9779`) PASS, Stage 4 implementation (`PhoneCarriageClassifier.kt` `1,496/1,500` LoC using selective `gnssSpeedSamples.removeIf { it.speedMps >= SportSpeedPriors.MIN_BIKE_SPEED_FLOOR_MPS }` preserving interleaved `< 1.8 m/s` walking baselines on `2026-11-23_171814`, `0` edits to `SpeedAndLocationDevice_ATTFused.kt`, `0` new warnings, `0` string edits), Tier-1 targeted tests (`118/118` PASS across 6 suites), live `:app:replayRawTelemetry` on `2026-11-25_223826.phone_raw.csv.gz` (`WALKING_TRANSITION = 99.3%`, `0.0%` `BIKE_FRONT_POCKET`, `0.0%` `RUN_HANDHELD`, `0 s` `BIKE_*`/`RUN_*` in `1658–1669 s`, transitions `6 -> 4`), SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-9750/`, and `docs/engineering/walkthroughs/ATT-9750_walkthrough.md`. |
| `1.0.79` | 2026-11-27 | Lane 1 Author (`ATT-9749`, `--as agent1`) | `ATT-9749` | Added `[Planned]` `REQ-FIL-054` (`.1`–`.3`, linked to `SYSREQ-TRK-003`, `SYSREQ-TRK-004`, `SYSREQ-TRK-008`, refining `REQ-FIL-016`/`037`/`040`/`048`) for baro-independent physical DEM self-step gating, repeated-jump rough-DEM chatter memory (`demJumpScore >= 1.3`, `decay = 0.96`), barometer-present `k1Eff = 0` + datum-invariant `k2` blend, and trimmed-mean EKF dispersion variance scaling (`TRIMMED_MEAN_VAR_SCALE = 0.12`, `N/A - 0 string changes`). |
| `1.0.80` | 2026-11-27 | Lane 1 Author (`ATT-9749`, `--as agent1`) | `ATT-9749` | Gate 3 (`ATT-9780`) revision on `[Planned]` `REQ-FIL-054.1`: initialized `lastRefVarM2`/`distSinceLastRefM`/`demJumpScore`/`demChatterVarM2` in both early-return anchor branches, gated `demJumpScore`/chatter latch on `!isAccuracyUpgrade`, and added `deltaDist.isFinite()` guard. |
| `1.0.81` | 2026-11-27 | Lane 1 Author (`ATT-9749`, `--as agent1`) | `ATT-9749` | Promoted `REQ-FIL-054` (`.1`–`.3`) to `[Verified]` following Gate 3 (`ATT-9780`) PASS, Stage 4 implementation (`BarometricBucketDispersion.kt` `216/1,500`, `KinematicAltitudeSlopeEkf.kt` `812/1,500`, `AltitudeAndSlopeDevice_ATTFused.kt` `571/1,500`; `TRIMMED_MEAN_VAR_SCALE = 0.15` & unified `baroSlopeDecoupled <= 100.0 m²` guard; `0` new warnings, `0` string edits), `89/89` PASS across 6 Tier-1 unit/replay/contract suites (incl. real Pixel 10 `2026-11-26_162202` `78.8/79.8 m` & `0` spikes `>= 15%`, `2026-11-22_081402`, `2026-11-26_060303`, `2026-11-25_223826`, `2026-11-23_*`), SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-9749/`, and `docs/engineering/walkthroughs/ATT-9749_walkthrough.md`. |
| `1.0.82` | 2026-11-27 | Lane 1 Author (`ATT-9748`, `--as agent1`) | `ATT-9748` | Added `[Planned]` `REQ-FIL-055` (`.1`–`.3`, linked to `SYSREQ-TRK-003`, `SYSREQ-TRK-004`, `SYSREQ-TRK-010`, refining `REQ-FIL-028.4`) for sport-aware legacy carriage fallback & pause-bounded `60 s` adjacent persisted-mode borrowing in `ErtsPostWorkoutRecomputer.kt` (`N/A - 0 string changes`). |
| `1.0.83` | 2026-11-27 | Lane 1 Author (`ATT-9748`, `--as agent1`) | `ATT-9748` | Promoted `REQ-FIL-055` (`.1`–`.3`) to `[Verified]` following Gate 3 (`ATT-9782`) PASS + all 3 hardening notes (`EnumUtils.safeValueOfOrNull`, `SportTypeDatabaseManager.resetForTesting`, multisport `BIKE_*` neighbor ignore + verbatim preservation), Stage 4 implementation (`ErtsPostWorkoutRecomputer.kt` `1,372/1,500` LoC, `0` new warnings, `0` string edits), `41/41` Tier-1 targeted & contract tests PASS across 4 suites (`ErtsPostWorkoutRecomputerTest 25/25`, `TrackerServiceErtsFinalizationTest 2/2`, `InterfaceSignatureDriftContractTest 3/3`, `ArchitectureConformanceContractTest 11/11`), SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-9748/`, and `docs/engineering/walkthroughs/ATT-9748_walkthrough.md`. |
| `1.0.84` | 2026-11-27 | Lane 3 Author (`ATT-9788`, `--as agent1`) | `ATT-9788` | Added `[Planned]` `REQ-TRK-099` (`.1`–`.4`, linked to `SYSREQ-TRK-003`, `SYSREQ-TRK-005`, extending `REQ-TRK-027`/`039.4`/`052`) for monotonic `ClockDevice` `ScheduledExecutorService` + quantized wall-clock seconds, atomic `activeAtTick` `TIME_ACTIVE`/`TIME_LAP` increment, non-blocking `ClockTickSnapshot` -> `TrackerService` `mScheduler` dispatch eliminating dual-timer `{0, 2}` phase beating, and explicit capture-time UTC `WorkoutSamplesDbHelper.TIME` stamping (`N/A - 0 string changes`). |
| `1.0.85` | 2026-11-27 | Lane 3 Author (`ATT-9788`, `--as agent1`) | `ATT-9788` | Gate 3 (`ATT-9803`) Rev 2 hardening on `[Planned]` `REQ-TRK-099` (`.1`–`.4`): added dual-clock `CLOCK_BOOTTIME` vs `CLOCK_MONOTONIC` `suspendGapMs >= 2000 ms` deep-sleep UTC recovery (`1 + round(suspendGapMs/1000)`) preserving `+1 s` awake GC catch-up bursts, reordered `ClockDevice.shutDown()` (`stopTimer()` + clear listeners before `super.shutDown()`) with null-safe sensor unboxing, moved `samplingActive`/listener/dispatch ownership into `SampleClockSynchronizer` (keeping `TrackerService.java ~3,203–3,208/3,220` LoC) with `isSamplingActive && !mIsStopping` `onServiceConnected()` guard and pre-pause `mTimeTotal_s`/`mTimeActive_s` snapshot update, and aligned header/history version `1.0.85`. |
| `1.0.86` | 2026-11-27 | Lane 3 Author (`ATT-9788`, `--as agent1`) | `ATT-9788` | Promoted `REQ-TRK-099` (`.1`–`.4`) to `[Verified]` following Gate 3 (`ATT-9803`) PASS, Stage 4 implementation (`ClockTickSnapshot.kt` `80/1,500`, `SampleClockSynchronizer.kt` `223/1,500` incl. strict FIFO `enqueueAfterInit` fixing `CompletableFuture` LIFO startup burst inversion, `ClockDevice.java` `377/1,500`, `MyAccumulatorSensor.java` `235/1,500`, `DeviceManager.java` `1,695/1,708`, `BANALService.java` `1,135/1,500`, `TrackerService.java` `3,212/3,220`; `tracker_service.md` `v1.0.15`, `banal_service.md` `v1.0.13`; `0` new warnings, `0` string edits), 16/16 Tier-1 targeted/contract suites PASS, live `emulator-5554` Start/Pause/Resume/Stop verification (`2026-11-27_141223`, `36` rows, `1` pause gap, `0` `dt=0`/`dt=2`/`time` collisions, `0` crashes/errors in `logcat`), and `docs/engineering/walkthroughs/ATT-9788_walkthrough.md`. |
| `1.0.87` | 2026-11-27 | Lane 2 Author (`ATT-9788`, `--as agent1`) | `ATT-9788` | Stage 6 Bounce 1/5 heal on `REQ-TRK-099` (`.3`/`.4`): synchronized `SampleClockSynchronizer.enqueueAfterInit` & `drainPendingInitQueue` end-to-end under `pendingInitLock` (eliminating Window A/B FIFO overtaking, `240/1,500` LoC), routed paused startup ticks through `enqueueAfterInit` with lazy inside-lambda `mWorkoutID` resolution (`TrackerService.java` `3,213/3,220` LoC), wrapped `ClockDevice.java:178` to `<= 120` chars (`378/1,500` LoC), and aligned LoC citations. |
| `1.0.88` | 2026-11-27 | Lane 3 Author (`ATT-9787`, `--as agent1`) | `ATT-9787` | Added `[Planned]` `REQ-FIL-056` (`.1`–`.3`, linked to `SYSREQ-TRK-003`, `SYSREQ-TRK-006`, `SYSREQ-TRK-010`, refining `REQ-FIL-028.1`) recalibrating `PhoneCarriageClassifier` flat/angled handlebar vs `BIKE_JERSEY_BACK`/`BIKE_FRONT_POCKET` scoring to eliminate flat-handlebar misclassification and phantom handlebar cadence (`N/A - 0 string changes`). |
| `1.0.89` | 2026-11-27 | Lane 3 Author (`ATT-9787`, `--as agent1`) | `ATT-9787` | Promoted `REQ-FIL-056` (`.1`–`.3`) to `[Verified]` following Gate 3 (`ATT-9805`) PASS, Stage 4 implementation (`PhoneCarriageClassifier.kt` `1,498/1,500` LoC, max edited line `104 <= 120`, `0` new Detekt findings across main + test after Stage 6 Bounce 1/5 test-file cleanup, `0` edits to `SmartphoneImuCadenceEstimator.kt`/`SpeedAndLocationDevice_ATTFused.kt`), Tier-1 targeted verification (`147/147` PASS across 8 suites), live `:app:replayRawTelemetry` on Pixel 10 `2026-11-27_060307` (`BIKE_HANDLEBAR = 50.7%`, `BIKE_JERSEY_BACK = 0.0%`, phantom cadence `n = 0`), `emulator-5554` smoke (`0` crashes, `ATT-9787_emulator_smoke.png` inspected via `read_file`), SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9787/`, and `docs/engineering/walkthroughs/ATT-9787_walkthrough.md`. |
| `1.0.90` | 2026-11-27 | Lane 3 Author (`ATT-9786`, `--as agent1`) | `ATT-9786` | Added `[Planned]` `REQ-FIL-057` (`.1`–`.3`, linked to `SYSREQ-TRK-003`, `SYSREQ-TRK-006`, `SYSREQ-TRK-010`, refining `REQ-FIL-034.4`/`035.1`/`039.1`/`044.2`) guarding accel-only ACF footstrike admission against cycling road-vibration spikes in `PhoneCarriageClassifier.kt` (`<= 1,500` LoC, `N/A - 0 string changes`). |
| `1.0.91` | 2026-11-27 | Lane 3 Author (`ATT-9786`, `--as agent1`) | `ATT-9786` | Promoted `REQ-FIL-057` (`.1`–`.3`) to `[Verified]` following Gate 3 (`ATT-9811`) PASS + both watchpoints, Stage 4 implementation (`PhoneCarriageClassifier.kt` `1,496/1,500` LoC, `0` new Detekt findings across main & test, `0` ABI drift, `0` UI/string edits), Tier-1 targeted verification (`150/150` PASS across 8 suites), live `:app:replayRawTelemetry` on Pixel 10 `Norma #10` (`2026-11-26_202109`: `BIKE_FRONT_POCKET = 48.6%`, `0.0%` `RUN_*`, `0.0%` `BIKE_JERSEY_BACK`, `0.0%` `BIKE_HANDLEBAR`), `emulator-5554` smoke (`0` crashes, `ATT-9786_emulator_smoke.png` verified via `read_file`), SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9786/`, and `docs/engineering/walkthroughs/ATT-9786_walkthrough.md`. |
| `1.0.92` | 2026-11-27 | Lane 3 Author (`ATT-9785`, `--as agent1`) | `ATT-9785` | Added `[Planned]` `REQ-FIL-058` (`.1`–`.3`, linked to `SYSREQ-TRK-003`, `SYSREQ-TRK-004`, `SYSREQ-TRK-008`, refining `REQ-FIL-020.1`/`040.3`) deferring GPS reference altitude fallback during `STARTUP_REFERENCE_GRACE_MS` in `AltitudeAndSlopeDevice_ATTFused.kt` (`N/A - 0 string changes`). |
| `1.0.93` | 2026-11-27 | Lane 3 Author (`ATT-9785`, `--as agent1`) | `ATT-9785` | Promoted `REQ-FIL-058` (`.1`–`.3`) to `[Verified]` following Gate 3 (`ATT-9823`) PASS + watchpoint, Stage 4 implementation (`AltitudeAndSlopeDevice_ATTFused.kt` `587/1,500` LoC, `0` new Detekt findings across main & test, `0` ABI drift, `0` UI/string edits), Tier-1 targeted verification (`93/93` PASS across 6 suites), `emulator-5554` smoke (`0` crashes, `ATT-9785_emulator_smoke.png` verified via `read_file`), SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9785/`, and `docs/engineering/walkthroughs/ATT-9785_walkthrough.md`. |
| `1.0.94` | 2026-11-28 | Lane 3 Author (`ATT-9815`, `--as agent1`) | `ATT-9815` | Refined & re-verified `REQ-TRK-089.1` and `REQ-TRK-098.1/.2` (`[Verified]`): aligned 1D BLE V1 & ANT+ Smart Overlay vehicle markers cleanly along configured `LEFT`/`RIGHT` edge (zero center cockpit obstruction, zero lane guides) while preserving 2D BLE V2 full-width lane positioning, mapped longitudinal travel across full `.clipToBounds()` overlay height from bottom-edge ~22% entry peek to full top-edge exit at `0 m`, and renamed style selector to Smart Overlay across all 9 locales (`112/112` PASS, `docs/engineering/test_evidence/tickets/ATT-9815/`). |
| `1.0.95` | 2026-11-28 | Lane 1 Author (`ATT-9813`, `--as agent1`) | `ATT-9813` | Refined `REQ-CON-061.3` (`[Verified]`, `ATT-8731` PO follow-up + Stage 6 Bounce 1 heal): replaced timed dark Light-mode `RadarV2BondingSnackbarEffect` with theme-matched persistent dismissible `RadarV2BondingPromptOverlay` / `RadarV2BondingPromptBanner` (`310/1,500` LoC, luminance-aware `LightWarning*`/`DarkWarning*` WCAG AAA tokens across Light/Dark/AMOLED, `48.dp` Close `×` + single-line Pair CTA gated on `consumeV2BondingPromptIfPending`, decoupled from `SnackbarHostState`), added atomic `_pendingV2BondingPrompt` `StateFlow` in `RadarStateRepository.kt` (zero torn phantom re-emissions), wired `TrackingTabsScreen.kt` (`1,485/1,500` LoC) & `DevicesTabbedScreen.kt` (`852/1,500` LoC), verified `54/54` targeted unit/Compose/contract tests & `365/365` `auto_gate.py` dependent tests PASS (`0` new compiler warnings, `0` string edits), `Rule 8.5` Light/Dark/AMOLED/`de`-360dp + live `emulator-5554` screenshots (`0` crashes), and `docs/engineering/tickets/ATT-9813.md`. |
| `1.0.96` | 2026-11-28 | Lane 3 Author (`ATT-9834`, `--as agent1`) | `ATT-9834` | Added `[Planned]` `REQ-FIL-059` (`.1`–`.5`, linked to `SYSREQ-TRK-003`, `SYSREQ-TRK-006`, `SYSREQ-TRK-010`) for pure-JVM on-device motorized vehicle driving detection (`VehicleDrivingDetector.kt`, `VehicleDrivingBridge.kt`), fast-descent/e-bike/footstrike/GPS-spike immunity, pre-drive stop anchor capture, `BANALService` broadcast + per-workout dismissal latch, and `OfflineTelemetryReplayHarness` replayability (`N/A - 0 string changes`). |
| `1.0.97` | 2026-11-28 | Lane 3 Author (`ATT-9834`, `--as agent1`) | `ATT-9834` | Gate 3 (`ATT-9885`) Rev 2 hardening on `[Planned]` `REQ-FIL-059` (`.1`–`.5`): moved detector ownership to `BANALService` driven by `cDeviceManager.addClockTickListener(...)` with dual raw-GNSS forwarding (`SpeedAndLocationDevice.onNewLocation` + pre-EKF `SpeedAndLocationDevice_ATTFused.onLocationChanged` before `updateCarriageClassification()`, `<= 1,498/1,500` LoC) & optional `ATTFused` cues; added `establishedPreDriveSport` latch against post-run `RUN -> BIKE` coasting flips, `AltitudeSource` datum tagging + `LocationCompat.getMslAltitudeMeters` + `|dh/dt| > 15 m/s` spike rejection, `MAX_GNSS_STALENESS_MS = 5_000L`, pause/resume dwell freeze & grade-ring clear, `<= 60 s` post-stop recency, synchronized dismissal, and guaranteed package-scoped broadcast. |
| `1.0.98` | 2026-11-29 | Lane 3 Author (`ATT-9834`, `--as agent1`) | `ATT-9834` | Promoted `REQ-FIL-059` (`.1`–`.5`) to `[Verified]` following Gate 3 (`ATT-9885`) PASS, Stage 4 implementation (`VehicleDrivingDetector.kt` `518/520`, `VehicleDrivingBridge.kt` `257/260`, `KinematicSportTypeDiscriminator.kt` `634/660`, `SpeedAndLocationDevice.java` `869/890`, `SpeedAndLocationDevice_ATTFused.kt` `1,498/1,500`, `BANALService.java` `1,199/1,240`; `docs/architecture.md` `v1.0.63`, `fusion_ekf.md` `v1.0.1`, `banal_service.md` `v1.0.16`; `0` new Detekt findings on all 4 new `.kt` files and all added `.kt` lines, `0` new warnings, `0` UI/string/DB edits), Tier-1 targeted verification (`252/252` PASS across `32` suites; post-Detekt-fix `f028f519` `36/36` PASS across `VehicleDrivingDetectorTest`/`VehicleDrivingBridgeAndServiceTest`/`OfflineTelemetryReplayHarnessTest`), SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-9834/`, and `docs/engineering/walkthroughs/ATT-9834_walkthrough.md`. |
| `1.0.99` | 2026-11-29 | Lane 3 Author (`ATT-9857`, `--as agent1`) | `ATT-9857` | Added `[Planned]` `REQ-FIL-060` (`.1`–`.4`, linked to `SYSREQ-TRK-003`, `SYSREQ-TRK-004`, `SYSREQ-TRK-005`, refining `REQ-FIL-045.3`) for post-workout ERTS same-location pause altitude continuity prior, 5-sample-median DEM-cliff-gated post-pause bias equilibration, continuous pause hysteresis anchor carryover, and `ErtsPostWorkoutRecomputer` Haversine pause-displacement wiring (`N/A - 0 string changes`). |
| `1.0.100` | 2026-11-29 | Lane 3 Author (`ATT-9857`, `--as agent1`) | `ATT-9857` | Gate 3 (`ATT-9887`) Rev 2 hardening on `[Planned]` `REQ-FIL-060` (`.1`–`.4`): bounded `computePostPauseBaroBiasDriftM()` strictly to `POST_PAUSE_DRIFT_WINDOW_MS = 180_000L` (`180 s`), added `sawResetSinceLastPair` across unpaired `referenceAltitudeM == null` reset steps, time-bounded prior `endRefAltM` symmetrically to final `10_000L` ms, applied decaying `qBias(t)`/`varBaro` symmetrically in both `isStandstill` and moving branches, and mandated DRY `GeoUtils.haversineDistanceMeters()` + `ExtendedRtsOdometrySmoother.hasValidGnssFix()` + `isPauseBoundary()` scan bounds. |
| `1.0.101` | 2026-11-29 | Lane 3 Author (`ATT-9857`, `--as agent1`) | `ATT-9857` | Promoted `REQ-FIL-060` (`.1`–`.4`) to `[Verified]` following Gate 3 (`ATT-9887`) PASS, Stage 4 implementation (`ExtendedRtsAltitudeSlopeSmoother.kt` `975/980` LoC, `ErtsPostWorkoutRecomputer.kt` `1,428/1,430` LoC, `fusion_ekf.md` `v1.0.2`, `0` new compiler warnings, `0` added-line Detekt findings, `0` UI/string/DB edits), Tier-1 targeted verification (`159/159` PASS across `10` suites), SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-9857/`, and `docs/engineering/walkthroughs/ATT-9857_walkthrough.md`. |
| `1.0.102` | 2026-11-29 | Lane 3 Author (`ATT-9856`, `--as agent1`) | `ATT-9856` | Added `[Planned]` `REQ-FIL-061` (`.1`–`.4`, linked to `SYSREQ-TRK-003`, `SYSREQ-TRK-006`, `SYSREQ-TRK-010`, refining `REQ-FIL-028.1`/`.3`, `REQ-FIL-050.2`/`.3`, `REQ-FIL-056.1`/`.2`) for kinematics-anchored `BIKE_JERSEY_BACK` vs `BIKE_FRONT_POCKET` scoring under clothing baro noise, per-leg `15 s` post-mount refinement + `6 s` `JB -> FP` bump dwell, and `BIKE_JERSEY_BACK.profile` baro variance/median/slew alignment (`N/A - 0 string changes`). |
| `1.0.103` | 2026-11-29 | Lane 3 Author (`ATT-9856`, `--as agent1`) | `ATT-9856` | Promoted `REQ-FIL-061` (`.1`–`.4`) to `[Verified]` following Gate 3 (`ATT-9892`) PASS + all 3 watchpoints (non-negative delta guard `in 0L..POST_MOUNT_REFINEMENT_WINDOW_MS`, thigh-swing `>= 12.0°` / `> 11.5°` & vertical-pocket `yaw >= 0.24` refinement for `SpeedAndLocationDevice_ATTFusedTest`, `PhoneCarriageClassifier.kt` `1,494/1,500` LoC, `PhoneCarriageMode.kt` `256/1,500` LoC, `fusion_ekf.md` `v1.0.3`, `0` new compiler warnings, `0` UI/string/DB edits), Tier-1 targeted verification (`237/237` PASS across `12` suites incl. Pixel 10 `114905`/`090621`/`202109`/`081402`/`060307` replays), SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-9856/`, and `docs/engineering/walkthroughs/ATT-9856_walkthrough.md`. |
| `1.0.104` | 2026-11-29 | Lane 3 Author (`ATT-9855`, `--as agent1`) | `ATT-9855` | Added `[Planned]` `REQ-FIL-062` (`.1`–`.3`, linked to `SYSREQ-TRK-003`, `SYSREQ-TRK-006`, `SYSREQ-TRK-010`, refining `REQ-FIL-057.1`/`.2`) extending `PhoneCarriageClassifier.isAccelOnlyFootstrikeBlocked()` cycling accel-ACF guard to cover post-pause `WALKING_TRANSITION` remounts while preserving hardware-step, `RUNNING`/`UNKNOWN`, and permission-denied T2 dismount transitions (`PhoneCarriageClassifier.kt <= 1,498 / 1,500` LoC, `N/A - 0 string changes`). |
| `1.0.105` | 2026-11-29 | Lane 3 Author (`ATT-9855`, `--as agent1`) | `ATT-9855` | Promoted `REQ-FIL-062` (`.1`–`.3`) to `[Verified]` following Gate 3 (`ATT-9906`) PASS + all 3 watchpoints (`PhoneCarriageClassifier.kt` `1,493/1,500` LoC, `fusion_ekf.md` `v1.0.4`, `0` new compiler warnings, `0` added-line Detekt findings, `0` UI/string/DB edits), Tier-1 targeted verification (`189/189` PASS across `10` unit/replay/contract suites), SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-9855/`, and `docs/engineering/walkthroughs/ATT-9855_walkthrough.md`. |
| `1.0.106` | 2026-11-29 | Lane 3 Author (`ATT-9854`, `--as agent1`) | `ATT-9854` | Added `[Planned]` `REQ-FIL-063` (`.1`–`.3`, linked to `SYSREQ-TRK-003`, `SYSREQ-TRK-004`, `SYSREQ-TRK-008`, refining `REQ-FIL-040.3` & `REQ-FIL-058`) preventing unanchored raw ISA altitude publication after indoor pre-start waits and consuming available DEM/GPS references prior to baro publication in `AltitudeAndSlopeDevice_ATTFused.kt` (`<= 630/1,500` LoC, `N/A - 0 string changes`). |
| `1.0.107` | 2026-11-29 | Lane 2 Author (`ATT-9854`, `--as agent1`) | `ATT-9854` | Promoted `REQ-FIL-063` (`.1`–`.3`) to `[Verified]` following Gate 3 (`ATT-9918`) PASS + all 4 watchpoints (`isActivelyRecording()` covering indoor `READY` & Start-in-Auto-Pause, `super.onAccumulatorsReset()` + non-null clear guard, causal `tryConsumeDemReference`/`tryConsumeGpsReference` extraction with `0` added-line Detekt findings, `AltitudeAndSlopeDevice_ATTFused.kt` `616/1,500` LoC, `fusion_ekf.md` `v1.0.5`, `0` new compiler warnings, `0` UI/string/DB edits), Tier-1 targeted verification (`103/103` PASS across `7` unit/replay/contract suites), SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-9854/`, and `docs/engineering/walkthroughs/ATT-9854_walkthrough.md`. |
| `1.0.106` | 2026-11-29 | Lane 1 Author (`ATT-9836`, `--as agent1`) | `ATT-9836` | Added & verified `REQ-TRK-100` (`.1`–`.5`, linked to `SYSREQ-TRK-006`, `SYSREQ-TRK-010`) for live car-driving reminder (`VehicleDrivingAlertManager.kt`, `VehicleDrivingAlertStateRepository.kt`, `TrackerService.java` `3,214/3,220`, `VehicleDrivingAlertBanner.kt`, `TrackingTabsScreen.kt` `1,493/1,500`, `TuningPreferencesDefaults.kt` / `TuningPreferencesDataStore.kt` `2,154/2,410`, `SensorsGpsFilterSection.kt`, `AdvancedTuningScreen.kt`, `AndroidManifest.xml`, 9-locale `strings_cockpit.xml`, `docs/architecture.md` `v1.0.65`; `96/96` PASS across 14 suites, `0` added-line Detekt / PMD findings, `4` `Rule 8.5` PNGs incl. DE-360dp & live `emulator-5554` verified, `docs/engineering/tickets/ATT-9836.md`). |
| `1.0.107` | 2026-11-29 | Lane 1 Author (`ATT-9836`, `--as agent1`) | `ATT-9836` | Stage 6 Bounce 1/5 heal on `REQ-TRK-100.1`/`.5`: switched alert notification to `CATEGORY_REMINDER` + `.setSilent(true)` (silent channel) so DND & audio sub-toggle strictly gate sound/haptics, sequenced `TextToSpeech` `300 ms` after chime with cancel-on-dismiss, added immediate `releaseTtsLocked()` on `onTtsInitialized(ERROR)`, removed unused `tuning_car_driving_reminder_audio_desc` across all 9 `strings_cockpit.xml` files (`VehicleDrivingAlertManager.kt` `790/800` LoC; `98/98` PASS across 14 suites). |
| `1.0.108` | 2026-11-29 | Lane 2 Author (`ATT-9859`, `--as agent1`) | `ATT-9859` | Added `[Planned]` `REQ-FIL-064` (`.1`–`.4`, linked to `SYSREQ-TRK-003`, `SYSREQ-TRK-004`, `SYSREQ-TRK-008`, `SYSREQ-TRK-010`) extracting modular `AttFusedHorizontalController`, `AttFusedCadenceController`, `AttFusedVerticalController`, `AttFusedDemResolver`, and unified 3D `AttFusedDevice` facade with single `TYPE_PRESSURE` listener, direct baro/DEM access, independent master toggles, and legacy shim parity (`<= 780` LoC per `.kt` file, `N/A - 0 string changes`). |
| `1.0.109` | 2026-11-29 | Lane 2 Author (`ATT-9859`, `--as agent1`) | `ATT-9859` | Gate 3 (`ATT-9921`) Rev 2 hardening on `[Planned]` `REQ-FIL-064.1`–`.3`: guarded `SpeedAndLocationDevice.addSensors()` + no-op `AttFusedDevice.addSensors()` + `registerVerticalSensors()`/`unregisterVerticalSensors()` independent of `MyDevice.mSensorsRegistered` + `unregisterSensors()` override; specified strict 3-level lock ordering `this -> horizontal -> vertical` (zero host callbacks under vertical lock); routed direct DEM/GPS strictly through monotonic buffered causal `checkReferenceAltitude(nowMs, maxRefTimestampMs)` preserving `ATT-9854`; added injectable `autoStartScheduler`/`demResolver`/clock hooks & `@Volatile isShutDown` DEM callback gate + legacy shim clock/listener bindings. |
| `1.0.110` | 2026-11-29 | Lane 2 Author (`ATT-9859`, `--as agent1`) | `ATT-9859` | Promoted `REQ-FIL-064` (`.1`–`.4`) to `[Verified]` following Gate 3 (`ATT-9921`) PASS, Stage 4 modular decomposition (`AttFusedHorizontalController` 757 LoC, `AttFusedCarriageCoordinator` 318 LoC, `AttFusedCadenceController` 267 LoC, `AttFusedVerticalController` 487 LoC, `AttFusedDemResolver` 177 LoC, `AttFusedDevice` 480 LoC, `AttFusedDeviceHardwareHelper` 494 LoC, delegated legacy shims `SpeedAndLocationDevice_ATTFused` 402 LoC & `AltitudeAndSlopeDevice_ATTFused` 253 LoC, `AttFusedPreferences` 115 LoC, `AttFusedAltitudePreferences` 178 LoC, `SpeedAndLocationDevice.java` 887 LoC), `docs/architecture.md` `v1.0.67` + `fusion_ekf.md` `v1.0.6` sync, `:app:pmdMain` PASS, `0` new compiler/Detekt warnings, `TST-FIL-064` (`18/18` new + `100%` legacy/EKF/replay/NFR/contract PASS), SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-9859/`, and `docs/engineering/walkthroughs/ATT-9859_walkthrough.md`. |
| `1.0.111` | 2026-11-29 | Lane 2 Author (`ATT-9859`, `--as agent1`) | `ATT-9859` | Stage 6 Bounce 1/5 heal on `REQ-FIL-064.3`: fixed `AttFusedDevice.handleLocationWithHorizontal()` to fall back to `handleLocationVerticalOnly()` when horizontal GNSS sub-toggle is OFF (`processLocation() == null`) and `isAltitudeFusionEnabled == true`, hardened `AttFusedDevice.getOrCreateDemResolver()` to check `mIsShuttingDown` under `synchronized(this)` and instantiate `demResolverFactory` lazily (zero post-shutdown executor leak), rebased cleanly onto `sprint/2026-11-29_02_Spät` (`80d9c316`), and added 2 regression tests (`AttFusedDeviceTest 9/9`, `AttFusedDevice.kt` `479/480` LoC, `0` Detekt/PMD/compiler warnings). |
| `1.0.112` | 2026-11-29 | Lane 2 Author (`ATT-9860`, `--as agent1`) | `ATT-9860` | Added `[Planned]` `REQ-FIL-065` (`.1`–`.4`, linked to `SYSREQ-TRK-003`, `SYSREQ-TRK-004`, `SYSREQ-TRK-008`, `SYSREQ-TRK-010`) unifying `DeviceType.ATT_FUSED`, alias deserialization, `MySensorManager` 6-list precedence, `Devices.db` v16->v17 atomic migration (`DevicesDatabaseMigrationV17Helper <= 300` LoC) + partial-pairing master-toggle preservation + cross-DB ID remap (`FlexibleGenericView.db`, `ActiveDevices.db`, `Equipment.db`) + `.attbackup` restore compatibility, and single location-permission-free `AttFusedDevice` cutover in `DeviceManager`/`BANALService` with interim `EditDevice*` continuity (`N/A - 0 string changes`). |
| `1.0.113` | 2026-11-29 | Lane 2 Author (`ATT-9860`, `--as agent1`) | `ATT-9860` | Gate 3 (`ATT-9930`) Rev 2 hardening on `[Planned]` `REQ-FIL-065.1`–`.3`: fixed `LayoutRowsTable.SourceDeviceId` + `ActiveDevices.workoutID`/`deviceDbId` + `Links.EquipmentId`/`ANTDeviceId` with `SqliteSchemaUtils.hasColumn` & legacy `"TrackingViews.db"` guards; added `.canonical()` to `MySensorManager.getSensorForDeviceType`/`getFirstSensor`, canonical fallback in `DevicesDatabaseManager.getSmartphoneDeviceId`, and 6th deserializer at `DeviceDataRepository.kt:890`; added explicit `case 17:` in `DevicesDbHelper.onCreate()` & 9-locale v16 default title recognition; corrected `BANALService.reanchorBarometricAltitudeOnResume()` & machine-checkable `cols[2]` LoC table. |
| `1.0.114` | 2026-11-30 | Lane 2 Author (`ATT-9860`, `--as agent1`) | `ATT-9860` | Promoted `REQ-FIL-065` to `[Verified]` after Stage 4–5 implementation, 28 targeted unit/contract suites (244/244 tests PASS), `:app:pmdMain` & diff-clean Detekt, live `emulator-5554` v16->v17 upgrade verification (`Devices.db` v17 single `ATT_FUSED` row, 0 crashes), and SWE.2/SWE.3 sync. |
| `1.0.115` | 2026-11-30 | Lane 2 Author (`ATT-9861`, `--as agent1`) | `ATT-9861` | Added `[Planned]` `REQ-FIL-066` (`.1`–`.4`, linked to `SYSREQ-TRK-003`, `SYSREQ-TRK-004`, `SYSREQ-TRK-008`, `SYSREQ-TRK-010`) unifying the `ATT-Fused` smartphone Devices card (icon + dynamic capability subtitle), two-section `EditDeviceDialog` with Position & Altitude master toggle cascades, direct pairing-free hardware/permission guards, atomic `saveUnifiedConfig` Save/Cancel semantics, and 9-locale parity (`EditDeviceDialog.kt <= 1,500` LoC). |
| `1.0.116` | 2026-11-30 | Lane 2 Author (`ATT-9861`, `--as agent1`) | `ATT-9861` | Promoted `REQ-FIL-066` (`.1`–`.4`) to `[Verified]` after implementation (`ic_att_fused.xml`, `AttFusedUnifiedConfigSection.kt` 242 LoC, `EditDeviceDialog.kt` 1,487/1,500 LoC, 9-locale `strings_devices.xml` + DE ERTS wrap fix), 11 targeted unit/UI/localization/contract suites (`84/84` PASS), `:app:pmdMain` & `ADDED_LINE_DETEKT_FINDINGS=0`, and 8 `Rule 8.5` PNGs (Light/Dark/AMOLED, DE/PL 130%, and live `emulator-5554` toggle+Save refresh with 0 crashes). |
| `1.0.117` | 2026-12-01 | Lane 2 Author (`ATT-9948`, `--as agent1`) | `ATT-9948` | Added `[Planned]` `REQ-SEN-036` (`.1`–`.5`, linked to `SYSREQ-TRK-004`, `SYSREQ-TRK-010`, refining `REQ-TRK-050`/`REQ-SEN-030`/`REQ-SEN-033`/`REQ-SEN-034`) suppressing single-wheel & dual-wheel iTPMS warnings until wheel circumference is GNSS-calibrated, persisting converged rolling circumference at workout end, introducing `BASELINE_PENDING_RECALIBRATION (-1.0)` silent-learning reset + legacy `SOURCE_GNSS_AUTO` backfill, extracting `ItpmsSessionCoordinator` (`BANALServiceRepository.kt <= 1,380` LoC), and adding 9-locale `devices_wheel_baseline_pending` feedback. |
| `1.0.118` | 2026-12-01 | Lane 2 Author (`ATT-9948`, `--as agent1`) | `ATT-9948` | Gate 3 (`ATT-9983`) Rev 2 hardening on `[Planned]` `REQ-SEN-036.3`/`.4`/`.5`: added pending-persist snapshot buffer in `clearSession()` surviving `stopTracking()`'s duplicate `clearBreadcrumbs()` calls before `PostWorkoutFinalizer` (cleared on `READY -> TRACKING`), mid-ride reset session/pending/dual-wheel wipe in `applyResolvedBaseline()`, strict wheel-capable sensor filtering in `EquipmentViewModel.resetCircumferenceBaseline()`, non-cold-creating `INSTANCE?._allDevices` guard in `notifyBaselineCircumferenceLearned()`, and `isFinite()` guard in `WheelCircumferenceSection`. |
| `1.0.119` | 2026-12-01 | Lane 2 Author (`ATT-9948`, `--as agent1`) | `ATT-9948` | Promoted `REQ-SEN-036` (`.1`–`.5`) to `[Verified]` following Gate 3 (`ATT-9983`) PASS, Stage 4 implementation (`IndirectTpmsEstimator.kt` 285 LoC, `DualWheelTpmsEstimator.kt` 256 LoC, `ItpmsSessionCoordinator.kt` 378/380 LoC, `BANALServiceRepository.kt` 1,284/1,380 LoC, `DevicesDatabaseManager.java` 1,655/1,665 LoC, `DeviceDataRepository.kt` 925/935 LoC, `EditDeviceViewModel.kt` 681/700 LoC, `EquipmentViewModel.kt` 483/500 LoC, `WheelCircumferenceSection.kt` 178/195 LoC, 9-locale `strings_devices.xml`), `0` Detekt/PMD findings, `TST-SEN-036` PASS across targeted unit/UI/localization/contract suites, `Rule 8.5` EN Light & DE Dark PNGs + live `emulator-5554` smoke (`0` crashes), SWE.3/SYS.2 living-doc sync, and SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9948/`. |
| `1.0.120` | 2026-12-01 | Lane 2 Author (`ATT-9949`, `--as agent1`) | `ATT-9949` | Added `[Planned]` `REQ-SEN-037` (`.1`–`.4`, linked to `SYSREQ-TRK-004`, `SYSREQ-TRK-010`, refining `REQ-SEN-030.1` while preserving `REQ-SEN-034.2`/`REQ-SEN-036.2`) for synchronized both-fresh delta conservation, pooled symmetric RMA slope + disjoint-block CUSUM (`800 m` lock / `500 m` block / `0.8%` slack / `1.8%` threshold), nullable `WORLD_YAW_RATE_radps` with wrapped GNSS bearing-rate fallback, and `IF-SWE-03` parity (`N/A - 0 UI/string changes`). |
| `1.0.121` | 2026-12-01 | Lane 2 Author (`ATT-9949`, `--as agent1`) | `ATT-9949` | Gate 3 (`ATT-9986`) Rev 2 hardening on `[Planned]` `REQ-SEN-037.1`–`.3`: rejected `accuracyMeters == null` in GNSS bearing-rate fallback + 6-point bearing state clear (`clearSession`, `configureForTesting`, `onTrackingStarted`, `applyResolvedBaseline`, gyro handoff, invalid bearing/accuracy/`dtSec <= 0`), guarded `sxx <= 1e-9 || syy <= 1e-9` & `ratio > 0.0`, enforced `isFinite()` on all numeric inputs without poisoning `lastObserved*`, and specified active-segment scatter + origin `(0.0, 0.0)` + finite gated-out `lastObserved*` updates. |
| `1.0.122` | 2026-12-01 | Lane 2 Author (`ATT-9949`, `--as agent1`) | `ATT-9949` | Promoted `REQ-SEN-037` (`.1`–`.4`) to `[Verified]` following Gate 3 (`ATT-9986`) PASS, Stage 4 implementation (`DualWheelTpmsEstimator.kt` 352/380 LoC, `ItpmsSessionCoordinator.kt` 420/425 LoC, `BANALServiceRepository.kt` 1,287/1,300 LoC, `docs/architecture/interfaces.md` `v1.0.5` `IF-SWE-03` sync), `0` compiler warnings, `:app:detekt` `0` findings, `TST-SEN-037` Tier-1 targeted `74/74` PASS across 9 suites + `:app:assembleDebug`, `emulator-5554` cold-launch smoke (`0` crashes), and SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-9949/`. |
| `1.0.123` | 2026-12-01 | Lane 2 Author (`ATT-9949`, `--as agent1`) | `ATT-9949` | Stage 6 Bounce 1/5 heal on `REQ-SEN-037.1`/`.3`/`.4`: enforced `bearingTimestampMs` freshness (`> 0L`, age `<= 5 s`, advancing `0 < dt <= 5 s`) preventing frozen GNSS bearing `0.0 rad/s` fabrication, added `DualWheelTpmsEstimator.breakSegment()` & coordinator/repository segment/bearing break on wheel disconnect/null `DISTANCE_m`/`PAUSED`, removed `!frontFresh && !rearFresh` stall-counter zero-reset (`DualWheelTpmsEstimator.kt` 358/380, `ItpmsSessionCoordinator.kt` 424/425, `BANALServiceRepository.kt` 1,296/1,300 LoC, `:app:detekt` `0` findings, `78/78` targeted PASS), and refreshed SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9949/`. |
| `1.0.124` | 2026-12-01 | Lane 2 Author (`ATT-9949`, `--as agent1`) | `ATT-9949` | Stage 6 Bounce 2/5 heal on `REQ-SEN-037.3`/`.4`: preserved `prevDualBearingDeg`/`prevDualBearingTimestampMs` on `dtSec == 0.0` within 5 s for `0.5 Hz` / phase-jitter GNSS fixes (clearing strictly on `< 0.0` or expiry), removed 3 redundant Elvis `?:` test warnings (`0` compiler warnings, `:app:detekt` `0` findings, `ItpmsSessionCoordinator.kt` 424/425 LoC, `79/79` targeted PASS), and refreshed SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9949/`. |
| `1.0.125` | 2026-12-01 | Lane 2 Author (`ATT-9951`, `--as agent1`) | `ATT-9951` | Added `[Planned]` `REQ-SEN-038` (`.1`–`.4`, linked to `SYSREQ-TRK-004`, `SYSREQ-TRK-010`, hardening `REQ-SEN-030.3`/`.4`, `REQ-SEN-033.2`/`.3`, `REQ-SEN-036.3`/`.4`) for end-to-end Front/Rear `WheelCircumferenceHistory` persistence across stop-order races, leak-free snapshot discard on abort/idle-stop/Auto-Pause/cold-start, reactive `EquipmentRepository.circumferenceHistoryChanged` + `EquipmentViewModel`/`EditDeviceViewModel` in-place chart refresh, and centralized high-contrast `TTColor.WheelCircumferenceChartPalette` across Light/Dark/AMOLED (`N/A - 0 UI string changes`). |
| `1.0.126` | 2026-12-01 | Lane 2 Author (`ATT-9951`, `--as agent1`) | `ATT-9951` | Gate 3 (`ATT-9991`) Rev 2 hardening on `[Planned]` `REQ-SEN-038.2`–`.4`: replaced `#D84315` (`4.44:1`) with Deep Orange 900 `#BF360C` (`5.60:1` White / `4.97:1` `#F0F1F6`) + reused `TelemetryGraphColor.isDarkSurface(MaterialTheme.colorScheme)`, replaced async `_trackingMode.value` reads with synchronous `@Volatile lastObservedTrackingMode` + 2-clause `wasIdle`/`isActive` locals (`0` Detekt `ComplexCondition`), mandated `historyLoadJob` + `collectLatest` cancellation in `EditDeviceViewModel`, immediate bike-switch clear in `EquipmentViewModel`, `equipmentId`/`null`-keyed `recordManualBaselineResetForDevice` emits, and `<= 120` char/line wrapping in `ItpmsSessionCoordinator.kt`. |
| `1.0.127` | 2026-12-01 | Lane 3 Author (`ATT-9951`, `--as agent1`) | `ATT-9951` | Promoted `REQ-SEN-038` (`.1`–`.4`) to `[Verified]` following Gate 3 (`ATT-9991`) PASS, Stage 4 implementation (`ItpmsSessionCoordinator.kt` 424/425, `BANALServiceRepository.kt` 1,294/1,300, `TrainingApplication.java` 1,994/2,000, `EquipmentRepository.kt` 379/380, `EquipmentViewModel.kt` 538/540, `EquipmentTabsScreen.kt` 825/850, `EditDeviceViewModel.kt` 705/710, `Color.kt` 957/960, `WheelCircumferenceHistoryChart.kt` 328/360 LoC), `:app:detekt` `0` findings, `TST-SEN-038` Tier-1 targeted `133/133` PASS across 17 unit/UI/contract suites + `:app:assembleDebug`, `Rule 8.5` Light/Dark/AMOLED & `de` 360dp PNGs + live `emulator-5554` `EditEquipmentDialog` chart verification (`0` crashes), and SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9951/`. |
| `1.0.128` | 2026-12-02 | Lane 3 Author (`ATT-9951`, `--as agent1`) | `ATT-9951` | Stage 6 Bounce 1/5 heal on `REQ-SEN-038.3` (rebased onto `sprint/2026-12-01_03_Nacht` `8d11a6f5`): extracted `EditDeviceViewModel.cancelObservers()` invoked from `saveChanges()` (`704/710` LoC) eliminating post-save `historyObserverJob` leaks, added `DisposableEffect(viewModel)` cleanup in `EquipmentTabsScreen.kt` (`829/850` LoC) releasing Activity-scoped `observedHistoryEquipmentId` on disposal, updated `Color.kt` rebased baseline (`1,013 -> 1,062/1,070` LoC, `+49` delta), verified `85/85` targeted Bounce 1/5 PASS + `:app:detekt` `0` findings, and refreshed SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9951/`. |
| `1.0.129` | 2026-12-02 | Lane 3 Author (`ATT-9990`, `--as agent1`) | `ATT-9990` | Added `[Planned]` `REQ-FIL-068` (`.1`–`.3`, linked to `SYSREQ-TRK-003`, `SYSREQ-TRK-006`, `SYSREQ-TRK-010`, refining `REQ-FIL-061.1`/`.4` & `REQ-FIL-056.2`/`REQ-FIL-057.1`/`.3` synthetic envelopes) wiring existing zero-allocation 3D `rawGyroRms` and a raised `swingSdDeg` floor (plus `< 18°` flat-handlebar corner guard & zero-inflation ceiling) into `PhoneCarriageClassifier.scoreBikeJerseyBack()` and `scoreBikeFrontPocket()` with graceful gyro-free fallback (`PhoneCarriageClassifier.kt <= 1,499 / 1,500` LoC, `<= 120` chars/line, `N/A - 0 string changes`). |
| `1.0.130` | 2026-12-02 | Lane 3 Author (`ATT-9990`, `--as agent1`) | `ATT-9990` | Promoted `REQ-FIL-068` (`.1`–`.3`) to `[Verified]` following Gate 3 (`ATT-9995`) PASS, Stage 4 implementation (`PhoneCarriageClassifier.kt` `1,498 / 1,500` LoC, `0` compiler warnings, `:app:detekt` `0` findings, `docs/architecture/detailed_design/fusion_ekf.md` `v1.0.8` SWE.3 sync), Tier-1 targeted `159/159` PASS across 10 unit/replay/contract suites covering all 16 archived Pixel 10 corpus sessions (`2026-12-01_155709 >= 90%` cycling `JB` & `0` `JB -> FP` swaps, `2026-12-01_161214`/`2026-11-22_081402` `FP` dominance & `0%` `JB`), `:app:assembleDebug` + live `emulator-5554` cold-launch smoke (`0` crashes), and SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-9990/`. |
| `1.0.131` | 2026-12-02 | Lane 3 Author (`ATT-9989`, `--as agent1`) | `ATT-9989` | Added `[Planned]` `REQ-SEN-039` (`.1`–`.4`, linked to `SYSREQ-TRK-004`, `SYSREQ-TRK-010`, refining `REQ-TRK-050.2` and `REQ-SEN-036.1`) gating `IndirectTpmsEstimator` Phase 1 `C_start` lock on a bounded `32 × 250 m` (`8.0 km`) equal-distance block ring buffer with `N_min = 8` (`2.0 km`), exact Student-t 95% CI relative half-width `<= 0.20%`, IEEE-754 & GNSS teleport guards, and read-only CI diagnostics (`IndirectTpmsEstimator.kt <= 430` LoC, `N/A - 0 UI/string changes`). |
| `1.0.132` | 2026-12-02 | Lane 3 Author (`ATT-9989`, `--as agent1`) | `ATT-9989` | Promoted `REQ-SEN-039` (`.1`–`.4`) to `[Verified]` following Gate 3 (`ATT-9997`) PASS + both guardrails (mega-step progress/slice bound + `accuracyMeters >= 0.0` pre-check), Stage 4 implementation (`IndirectTpmsEstimator.kt` `417 / 430` LoC, `0` compiler warnings, `:app:detekt` `0` findings), Tier-1 targeted `88/88` PASS across 10 suites + `:app:assembleDebug`, `emulator-5554` cold-launch smoke (`0` crashes), and SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-9989/`. |
| `1.0.135` | 2026-12-02 | Lane 2 Author (`ATT-9970`, `--as agent1`) | `ATT-9970` | Added `[Planned]` `REQ-FIL-067` (`.1`–`.4`, linked to `SYSREQ-TRK-001`, `SYSREQ-TRK-003`, `SYSREQ-TRK-010`) for pure-Kotlin `100 Hz` `ACC+ROTVEC` smartphone hip-belt Vertical Oscillation & Ground Contact Time estimation (`SmartphoneRunningDynamicsEstimator`, `AttFusedRunningDynamicsController`), strict `RUN_WAIST_HIP` + `>= 130 spm` double gating, `MySensorManager.RUNNING_DYNAMICS_PRIORITY` (`RUN_SPEED > HRM > ATT_FUSED`), `DeviceType` attribution, and Pixel 10 corpus accuracy/suppression tolerances (`N/A - 0 string changes`). |
| `1.0.136` | 2026-12-02 | Lane 2 Author (`ATT-9970`, `--as agent1`) | `ATT-9970` | Gate 3 (`ATT-9994`) Rev 2 hardening on `[Planned]` `REQ-FIL-067.1`/`.3`: added `@Volatile` `SmartphoneImuCadenceEstimator.latestCadence`, wired `onCarriageModeChanged` in both `onCarriageModeChanged` & `handleSportTypeChanged` + `reset(clearSensors = true)` in `removeAndUnregisterHorizontalSensors()`, added 3-element `ROTVEC` `qw` reconstruction & `> 2_000L` ms staleness fallback + pre-resample gap/non-monotonic guard, and aligned LoC ceiling `AttFusedDeviceHardwareHelper.kt <= 540`. |
| `1.0.135` | 2026-12-02 | Lane 2 Author (`ATT-9970`, `--as agent1`) | `ATT-9970` | Promoted `REQ-FIL-067` (`.1`–`.4`) to `[Verified]` after Stage 4–5 implementation (`SmartphoneRunningDynamicsEstimator.kt` 419/420, `SmartphoneRunningDynamicsDsp.kt` 317, `AttFusedRunningDynamicsController.kt` 198/220, `AttFusedDevice.kt` 508/530, `SpeedAndLocationDevice_ATTFused.kt` 425/440, `AttFusedDeviceHardwareHelper.kt` 499/540, `SmartphoneImuCadenceEstimator.kt` 1,121/1,125, `MySensorManager.java` 757/765, `DeviceType.java` 310/315 LoC; `MIN_STANCE_AMPLITUDE_MPS2 = 6.0` + VO co-validity guard), `93/93` Tier-1 targeted PASS across 11 suites (`2026-11-26_162202`: VO bias `-0.413 cm`, MAE `0.476 cm`, `r = 0.933`; GCT bias `+0.82 ms`, MAE `13.34 ms`; `0` leaks on `2026-11-30_180637` & 14 walking/cycling sessions), `:app:detekt` `0` findings, `emulator-5554` install+launch (`0` crashes), and SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9970/`. |
| `1.0.136` | 2026-12-02 | Lane 2 Author (`ATT-9970`, `--as agent1`) | `ATT-9970` | Stage 6 Bounce 1/5 heal on `REQ-FIL-067.1`/`.4` (rebased onto `sprint/2026-12-02_01_Früh` `af9871f6`): changed `rotFresh` to `abs(gridTsMs - lastRotVecTsMs) <= ROTVEC_STALENESS_MS` + guarded non-monotonic `ROTVEC` timestamps in `SmartphoneRunningDynamicsEstimator.kt` (`419/420` LoC), added 50 Hz `ROTVEC`-before-`ACC` & `+2..+10 ms` leading-`ROTVEC` ±25° belt-sway test and 14th archived corpus session `2026-11-23_182416` (`95/95` Tier-1 targeted PASS across 11 suites, `:app:detekt` `0` findings), and refreshed SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9970/`. |
| `1.0.137` | 2026-12-02 | Lane 3 Author (`ATT-9954`, `--as agent1`) | `ATT-9954` | Added `[Planned]` `REQ-FIL-069` (`.1`–`.4`, linked to `SYSREQ-TRK-003`, `SYSREQ-TRK-004`, refining `REQ-FIL-027.2` and `REQ-FIL-028.3` `BIKE_HANDLEBAR.yawWindowSec`) for `BIKE_HANDLEBAR.yawWindowSec = 1.0`, zero-allocation 50-Hz primitive circular ring + exact per-interval yaw integrator, non-destructive GNSS-epoch latching eliminating 1-s async sampling lag with `>= 1.5 s` outage bucket fallback, and ERTS 90° corner fidelity preserving wheel+gyro authority over corner-cutting raw GNSS (`N/A - 0 string changes`). |
| `1.0.138` | 2026-12-02 | Lane 3 Author (`ATT-9954`, `--as agent1`) | `ATT-9954` | Gate 3 (`ATT-9998`) Rev 1 hardening on `[Planned]` `REQ-FIL-069.1`/`.2`/`.4`: resized ring buffer to `DoubleArray(512)` (`<= 250 Hz` × `2.0 s`) with explicit full-ring head eviction & removed dead `yawRateWeightedSum`; added monotonic `lastGyroTimestampMs` + skew-safe `latchMonoMs` & `>= 50 ms` post-outage clock-advance livelock guard; consolidated `finishAnchoredLocationStep()` to a single latch call right after `runEkfLocationStep()` (`AttFusedCarriageCoordinator.kt <= 425` LoC). |
| `1.0.139` | 2026-12-02 | Lane 3 Author (`ATT-9954`, `--as agent1`) | `ATT-9954` | Promoted `REQ-FIL-069` (`.1`–`.4`) to `[Verified]` following Gate 3 (`ATT-9998`) PASS, Stage 4 implementation (`PhoneCarriageMode.kt` `256/260`, `AttFusedCarriageCoordinator.kt` `418/425`, `AttFusedHorizontalController.kt` `759/775` LoC; `docs/architecture/detailed_design/fusion_ekf.md` `v1.0.10` SWE.3 sync; `0` production compiler warnings, `:app:detekt` `0` findings, `0` UI/string/DB edits), Tier-1 targeted `372/372` PASS across `26` unit/replay/contract suites + `15/15` `test_aspice_swe_audit.py` (incl. real Pixel 10 `2026-11-30_060556` Corner 1 replay `lag = 0 s`, `< 2°` turn error, zero `> 10 m` overshoot), live `emulator-5554` smoke (`0` crashes), SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9954/`, and `docs/engineering/walkthroughs/ATT-9954_walkthrough.md`. |
| `1.0.140` | 2026-12-02 | Lane 3 Author (`ATT-9955`, `--as agent1`) | `ATT-9955` | Added `[Planned]` `REQ-FIL-070` (`.1`–`.4`, linked to `SYSREQ-TRK-003`, `SYSREQ-TRK-004`, refining `REQ-FIL-007`, `REQ-FIL-017.1`/`.3`, `REQ-FIL-023.1`, `REQ-FIL-032.3`) for shared zero-alloc `WheelSpeedFreshnessTracker` per-sensor physical staleness & `v_max = C_wheel / elapsed` decay, keyed dual-wheel `MySensorManager.WheelMeasurementListener` `default` overloads, one-sided `UnicycleOdometryEkf.applySpeedUpperBound()` + `bypassHuber` braking pull-down, immediate stop pinning, and post-workout ERTS multi-wheel flat-distance (`Δd == 0`) plateau rejection preserving crisp `1.5–2.5 m/s` 90° cornering (`N/A - 0 string changes`). |
| `1.0.141` | 2026-12-02 | Lane 3 Author (`ATT-9955`, `--as agent1`) | `ATT-9955` | Gate 3 (`ATT-9999`) Rev 1 hardening on `[Planned]` `REQ-FIL-070.1`–`.4`: added dual-wheel dropout immunity + `> 5 s` silent dead-sensor expiry + `onWheelSensorRemoved()` disconnect cleanup, separated `recordDistance`/`recordRevolutions` + changed-speed BLE guard, clamped `staleThresholdSec` to `[1.15, 5.0]` s with `<= 0.05`/non-finite guard, mirrored `0.60 m/s` GNSS threshold in live `computeGnssStationary()`, suppressed `validWheelSpeed = null` on ERTS dismount walking + guarded moving segment-end plateaus, and included `DeviceType.BIKE_POWER` in ERTS wheel discovery. |
| `1.0.142` | 2026-12-02 | Lane 3 Author (`ATT-9955`, `--as agent1`) | `ATT-9955` | Promoted `REQ-FIL-070` (`.1`–`.4`) to `[Verified]` following Gate 3 (`ATT-9999`) PASS + both guardrails (`lastPacketTimestampMs` vs `lastRevTimestampMs`, idempotent `removeSensor()`), Stage 4 implementation (`WheelSpeedFreshnessTracker.kt` `285/285`, `ErtsWheelSpeedSanitizer.kt` `222`, `UnicycleOdometryEkf.kt` `917/925`, `MySensorManager.java` `810/810`, `BTLEBikeDevice.java` `259/265`, `ANTBikeSpeedDevice.java` `150/156`, `ANTBikeSpeedAndCadenceDevice.java` `255/262`, `AttFusedDevice.kt` `522/530`, `SpeedAndLocationDevice_ATTFused.kt` `439/445`, `AttFusedHorizontalController.kt` `795/795` incl. live dismount-walking guard, `ExtendedRtsOdometrySmoother.kt` `1,066/1,095`, `ErtsPostWorkoutRecomputer.kt` `1,469/1,475` LoC; `docs/architecture/detailed_design/fusion_ekf.md` `v1.0.11`; `0` compiler warnings, `:app:detekt` `0` findings, `0` UI/string/DB edits), Tier-1 targeted `256/256` PASS across `15` unit/replay/contract suites (incl. real Pixel 10 `2026-11-30_060556` replay: strictly `4/551` stale stop rows zeroed, `0/30` Corner 1 rows modified), `emulator-5554` `:app:installDebug` + cold-launch smoke (`APP_PID=22075`, `0` crashes), SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9955/`, and `docs/engineering/walkthroughs/ATT-9955_walkthrough.md`. |
| `1.0.143` | 2026-12-02 | Lane 3 Author (`ATT-9956`, `--as agent1`) | `ATT-9956` | Added `[Planned]` `REQ-FIL-071` (`.1`–`.4`, linked to `SYSREQ-TRK-003`, `SYSREQ-TRK-004`, `SYSREQ-TRK-010`, refining `REQ-FIL-023.1`, `REQ-FIL-036.1`/`.2`, `REQ-FIL-041.2`) for pause-resume & prolonged-standstill EKF covariance re-inflation (`P_pos >= 300 m²`, `P_psi >= 2.5 rad²`), `TRACKING_STATE_CHANGED` `PAUSED -> TRACKING` + heading re-anchor wiring, honest cold-start anchor variance with step-bounded (`<= 5.0 m`) poor-fix (`> 12 m`) smooth anchor refinement, and ERTS leading stationary poor-fix start back-propagation (`N/A - 0 string changes`). |
| `1.0.144` | 2026-12-02 | Lane 3 Author (`ATT-9956`, `--as agent1`) | `ATT-9956` | Gate 3 (`ATT-10002`) Rev 1 hardening on `[Planned]` `REQ-FIL-071.1`–`.4`: added `newlyAnchored` return & `!newlyAnchored && !isStationary && !host.isStationaryPinned()` gate against Row 3 noisy `1.61 m/s` Doppler clearing race; mandated uniform all-row `i in 0 until STATE_DIM` `alpha` gain scaling for provably exact symmetric SPD updates; mandated explicit `p[0][1] = p[1][0] = 0.0` in `inflateCovarianceForPauseResume()`; aligned ERTS `initSeedIdx` + `resolveInitialHeadingRad(firstValidIdx = initSeedIdx)` strictly post-`stationaryMask`; added `@Volatile` `lastTrackingMode`/`stationarySinceMs`, `!mIsShuttingDown` receiver guards, and pre-`evaluateStep` `onPauseResumed()` ordering. |
| `1.0.145` | 2026-12-02 | Lane 3 Author (`ATT-9956`, `--as agent1`) | `ATT-9956` | Promoted `REQ-FIL-071` (`.1`–`.4`) to `[Verified]` following Gate 3 (`ATT-10002`) PASS, Stage 4 implementation (`UnicycleOdometryEkf.kt` `970/975`, `AttFusedColdStartHelper.kt` `306/315`, `AttFusedHorizontalController.kt` `844/845`, `AttFusedDeviceHardwareHelper.kt` `498/505`, `AttFusedDevice.kt` `531/538`, `SpeedAndLocationDevice_ATTFused.kt` `448/455`, `ExtendedRtsOdometrySmoother.kt` `1,094/1,095` LoC; `docs/architecture/detailed_design/fusion_ekf.md` `v1.0.12`; `0` new compiler warnings, `:app:detekt` `0` findings, `0` UI/string/DB/monolith edits), Tier-1 targeted `187/187` PASS across `18` Android suites + `15/15` `test_aspice_swe_audit.py`, `emulator-5554` `:app:installDebug` + cold-launch smoke (`APP_PID=1499`, `0` crashes), SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9956/`, and `docs/engineering/walkthroughs/ATT-9956_walkthrough.md`. |
| `1.0.146` | 2026-12-03 | Lane 3 Author (`ATT-10014`, `--as agent1`) | `ATT-10014` | Added `[Planned]` `REQ-CON-066` (`.1`–`.4`, linked to `SYSREQ-TRK-001`, `SYSREQ-TRK-002`, `SYSREQ-DEX-007`, refining `REQ-CON-050.2`, `REQ-SET-118.2`) for lock-free alias-aware shared Polar session battery caching & disconnect cleanup (`PolarSessionBatteryCache`, `PolarOfflineGattCoordinator.getLastBatteryLevel`), already-open & `FEATURE_BATTERY_INFO` battery hydration with safe `api.getBatteryLevel()` fallback, and unified `matchesBridgeIdentifier` filtering + late alias replay in `PolarOnlineStreamingBridge` (`N/A - 0 string changes`). |
| `1.0.147` | 2026-12-03 | Lane 3 Author (`ATT-10014`, `--as agent1`) | `ATT-10014` | Promoted `REQ-CON-066` (`.1`–`.4`) to `[Verified]` following Gate 3 (`ATT-10020`) PASS, Stage 4 implementation (`PolarSessionBatteryCache.kt` `75/75`, `PolarOfflineGattCoordinator.kt` `1,497/1,499`, `PolarOnlineStreamingBridge.kt` `1,498/1,499` LoC; `docs/architecture/detailed_design/my_btle_device.md` `v1.0.20`; `:app:detekt` `0` findings, `0` new prod warnings, `0` UI/string/DB/monolith edits), Tier-1 targeted `179/179` PASS across `9` Android suites, SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10014/`, and `docs/engineering/walkthroughs/ATT-10014_walkthrough.md`. |
| `1.0.148` | 2026-12-03 | Lane 3 Author (`ATT-10015`, `--as agent1`) | `ATT-10015` | Added `[Planned]` `REQ-CON-067` (`.1`–`.4`, linked to `SYSREQ-TRK-001`, `SYSREQ-TRK-002`, `SYSREQ-DEX-007`, extending `REQ-CON-066`) for periodic 5-minute active GATT `0x2A19` battery polling in `PolarBatteryRefreshHelper` / `PolarOnlineStreamingBridge` with R8/ProGuard-resilient `BleDeviceListener` resolution, `gattActionLock`-linearized PFTP yield quiescence, unsolicited reset parity, and `<= 1,496/1,500` LoC budget (`N/A - 0 string changes`). |
| `1.0.149` | 2026-12-03 | Lane 3 Author (`ATT-10015`, `--as agent1`) | `ATT-10015` | Gate 3 (`ATT-10021`) Rev 1 hardening on `[Planned]` `REQ-CON-067.1`–`.3`: removed mutating `sessionByAddress()` fallback in favor of strictly read-only `listener.deviceSessions()`, added superclass walk up to `Any::class.java` in cached reflection, explicitly guarded concurrent multi-sensor sibling isolation, switched post-poll re-arm to `ensureStarted()`, and required `ensureStarted()` in both connected branches of `resumeAfterOfflineSync()`. |
| `1.0.150` | 2026-12-03 | Lane 3 Author (`ATT-10015`, `--as agent1`) | `ATT-10015` | Promoted `REQ-CON-067` (`.1`–`.4`) to `[Verified]` following Gate 3 (`ATT-10021`) PASS, Stage 4 implementation (`PolarBatteryRefreshHelper.kt` `164/165`, `PolarOnlineStreamingBridge.kt` `1,493/1,496`, untouched `PolarOfflineGattCoordinator.kt` `1,497/1,500`, `app/proguard-rules.pro` `66` LoC; `docs/architecture/detailed_design/my_btle_device.md` `v1.0.21`; `:app:detekt` `0` findings, `0` new prod warnings, `0` UI/string/DB/monolith edits), Tier-1 targeted `190/190` PASS across `11` Android suites, SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10015/`, and `docs/engineering/walkthroughs/ATT-10015_walkthrough.md`. |
| `1.0.151` | 2026-12-03 | Lane 1 Author (`ATT-9957`, `--as agent1`) | `ATT-9957` | Added `[Planned]` `REQ-FIL-072` (`.1`–`.4`, linked to `SYSREQ-TRK-001`, `SYSREQ-TRK-003`, `SYSREQ-TRK-004`, `SYSREQ-TRK-008`, `SYSREQ-TRK-010`, `SYSREQ-DEX-008`, refining `REQ-FIL-064`–`066`, `REQ-SEN-025.1`, `REQ-SEN-026.3`, `REQ-DAT-006`, `REQ-CON-010`, `REQ-CON-017`, `REQ-FIL-051`) to retire standalone Barometer (`ALTITUDE_FROM_PRESSURE`) and Topographic DEM (`ALTITUDE_FROM_POSITION`) via `Devices.db` v17->v18 migration with §5.6 preference carry-over & cross-DB FK remap, remove them from `DeviceManager`/Devices list/`EditDeviceDialog`, and fully absorb manual/Known-Location altimeter calibration, canonical baro drift sync, and offline route/segment DEM seeding into `ATT Fused` (`N/A - 0 string edits`). |
| `1.0.152` | 2026-12-03 | Lane 1 Author (`ATT-9957`, `--as agent1`) | `ATT-9957` | Gate 3 (`ATT-10023`) Rev 1 hardening on `[Planned]` `REQ-FIL-072.1`–`.4`: wired `AttFusedDevice.refreshPreferences()` eagerly to `AttFusedDemResolver.triggerBackgroundSeedingAsync()`, moved canonical `ALTITUDE_CORRECTION_*` constants onto non-deprecated `AttFusedDevice.Companion` with ABI aliases on `AltitudeFromPressureDevice`, mandated unconditional v18 overwrite for chained `v16 -> v18` `.attbackup` and `wasAttFusedPaired && !wasAltitudeFusionEnabled` cases, enforced UTC wall-clock `currentTimeMillis()` extras + `lastCalibrationWallTimeMs = -1L` reset in `onAccumulatorsReset()`/`reset()` + `reanchorOnResume()` `isExplicitlyCalibrated = true`, and hardened `TrackerService.isBarometricCanonicalAltitude()` against post-v18 `baroId == -1L`. |
| `1.0.153` | 2026-12-03 | Lane 1 Author (`ATT-9957`, `--as agent1`) | `ATT-9957` | Promoted `REQ-FIL-072` (`.1`–`.4`) to `[Verified]` following Gate 3 (`ATT-10023`) PASS, Stage 4 implementation (`DevicesDatabaseMigrationV18Helper.kt` `227/260`, `DevicesDatabaseManager.java` `1,648/1,671`, `DeviceManager.java` `1,605/1,708`, `BANALService.java` `1,195/1,500`, `AttFusedDevice.kt` `563/565`, `AttFusedVerticalController.kt` `565/1,500`, `AttFusedDemResolver.kt` `211/1,500`, `KinematicAltitudeSlopeEkf.kt` `829/1,500`, `TrackerService.java` `3,120/3,220`, `WorkoutSamplesDatabaseManager.java` `1,481/1,500`, `EditDeviceDialog.kt` `1,398/1,400`, `SensorSourceDialog.kt` `611/1,500`; `docs/architecture.md` `v1.0.79`, `persistence_managers.md` `v1.0.7`, `banal_service.md` `v1.0.20`, `fusion_ekf.md` `v1.0.13`; `:app:detekt` `0` findings, `0` new compiler/deprecation/PMD warnings, `0` string edits), `324/324` unique targeted unit/UI/contract tests PASS (`230/230` Batch A + `102/102` Batch B, `8` overlap in `SensorSourceDialogPriorityTest`, `46` suites), live `emulator-5554` verification (`Devices.db` `user_version=18`, strictly `3` Smartphone rows, `5` Light/Dark PNGs inspected via `read_file`, `0` crashes), SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-9957/`, and `docs/engineering/walkthroughs/ATT-9957_walkthrough.md`. |
| `1.0.154` | 2026-12-03 | Lane 1 Author (`ATT-9968`, `--as agent1`) | `ATT-9968` | Added `[Planned]` `REQ-FIL-073` (`.1`–`.4`, linked to `SYSREQ-TRK-003`, `SYSREQ-TRK-006`, `SYSREQ-TRK-010`, refining `REQ-FIL-028.1`, `REQ-FIL-035.2`/`.3`, `REQ-FIL-039.2`/`.3`, `REQ-FIL-052.1`/`.2`) calibrating `RUN_HANDHELD` vs `RUN_BICEP_ARM` / `RUN_WAIST_HIP` via 50-Hz `ROTVEC`-projected world-Z `0.5*f_step` vs `1.0*f_step` Hann-windowed DFT (`PhoneCarriageModeScorer.kt` extraction keeping `PhoneCarriageClassifier.kt <= 1,380 / 1,500` LoC), 3D `rawGyroRms`, Option `4A` rear-hip glance corroboration guard, and graceful `ROTVEC`/`GYRO`-free fallbacks (`N/A - 0 string changes`). |
| `1.0.155` | 2026-12-03 | Lane 1 Author (`ATT-9968`, `--as agent1`) | `ATT-9968` | Gate 3 (`ATT-10025`) Rev 1 hardening on `[Planned]` `REQ-FIL-073.1`–`.4`: added `> MAX_GAP_MS` (`500L`) & backward-ts `worldZRing` phase-splice clearing, overflow-safe `Long.MIN_VALUE` age guards, explicit DC-subtracted Hann coherent-gain DFT normalization (`2*hypot/wSum`) & `f_eval <= 4.5` edge guards, explicit `scoreRunBicepArm` `else -> 0.0` branch, and SWE.2 `docs/architecture.md` §2 registration of `PhoneCarriageModeScorer`. |
| `1.0.156` | 2026-12-03 | Lane 2 Author (`ATT-9968`, `--as agent1`) | `ATT-9968` | Promoted `REQ-FIL-073` (`.1`–`.4`) to `[Verified]` following Gate 3 (`ATT-10025`) PASS, Stage 4/5 implementation (`PhoneCarriageClassifier.kt` `1,378/1,380`, `PhoneCarriageModeScorer.kt` `351/360`, `ImuCadenceDsp.kt` `519/525` LoC; `docs/architecture.md` `v1.0.81`, `docs/architecture/detailed_design/fusion_ekf.md` `v1.0.14`; `:app:detekt` `0` findings, `0` new compiler warnings, `0` UI/string/DB edits), Tier-1 targeted `186/186` unique tests PASS across `12` Android suites (incl. full `OfflineTelemetryReplayHarnessTest` `30/30` with Pixel 10 corpus `180637` `96.6%` HH / `0.7%` WH / `93.3%` false-RD cut, `190618` `96.4%` WH / `0.9%` HH, `162202` `92.2%` WH / `0.0%` HH, `060348` `BIKE_FRONT_POCKET` `0` false RD), live `emulator-5554` `:app:installDebug` + launch smoke (`0` crashes), SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-9968/`, and `docs/engineering/walkthroughs/ATT-9968_walkthrough.md`. |
| `1.0.157` | 2026-12-03 | Lane 2 Author (`ATT-9968`, `--as agent1`) | `ATT-9968` | Stage 6 Bounce 1/5 heal on `REQ-FIL-073` (`.1`–`.4`): tightened `worldZRing` phase-splice clear guard to `gridTsMs <= lastWorldZTimestampMs \|\| gridTsMs - lastWorldZTimestampMs > ImuCadenceDspConstants.GRID_STEP_MS` (`20L` ms) eliminating `2.02–2.50 s` `ROTVEC` dropout splicing (with explicit `2.3 s` dropout unit test), removed undocumented `waistSettledHoldFallback`/`lastGlanceWasSettledHold` Option `4A` bypass (aligning legacy `tstFil039_2`/`TST_FIL_044_2`/`tstFil028_3` handheld/wrist fixtures), reconciled `REQ-FIL-073.3` 1:1 with `PhoneCarriageModeScorer.kt` (`351/360` LoC), synced all SWE.3 `fusion_ekf.md` (`v1.0.15`) LoC citations (`PhoneCarriageClassifier.kt` `1,368/1,380` LoC, `PhoneCarriageModeScorer.kt` `351/360` LoC), re-verified `157/157` Bounce 1/5 targeted tests PASS across `12` suites (`:app:detekt` `0` findings; identical Pixel 10 corpus results `180637` `96.6%`/`0.7%`/`-93.3%`, `190618` `96.4%`/`0.9%`, `162202` `92.2%`/`0.0%`, `060348` `BIKE_FRONT_POCKET` `0` false RD), and refreshed SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9968/`. |
| `1.0.158` | 2026-12-03 | Lane 2 Author (`ATT-9928`, `--as agent1`) | `ATT-9928` | Added `[Planned]` `REQ-CON-068` (`.1`–`.4`, linked to `SYSREQ-TRK-001`, `SYSREQ-TRK-002`, extending `REQ-CON-018`, `REQ-CON-019`, `REQ-CON-054.2`, `REQ-SEN-020`) specifying per-device discovery GATT release strictly before `newDeviceFound()`, multi-sensor scan continuity with per-session `mHandledAddresses` re-probe suppression & probe-error recovery, `Math.max(1, getNumberOfSearchTries())` retry budget + synchronized `mSearchQueue` start in `DeviceManager.pairingChanged()`, and `!mIsShutDown`/`!= TRACKING` post-discovery safety net in `stopSearchForNewRemoteDevices()` (`N/A - 0 string edits`). |
| `1.0.159` | 2026-12-03 | Lane 2 Author (`ATT-9928`, `--as agent1`) | `ATT-9928` | Gate 3 (`ATT-10027`) Rev 1 hardening on `[Planned]` `REQ-CON-068.1`–`.4`: removed redundant pre-shutdown `deviceManager.stopSearchForNewRemoteDevices()` from `BANALService.onDestroy()` (`<= 1,194 / 1,500` LoC); hardened `requeueStrandedNewlyFoundDevices()` with `LinkedHashSet<Long>` dedup, exclusion of `cMyRemoteDeviceCurrentlySearchingFor` & `mSearchQueue` members, outside-lock `createRemoteDevice()` without duplicate `addLast()`, full `mMyRemoteDeviceTries` seeding, and final `synchronized (mSearchQueue)` TOCTOU re-check; added monotonic `mSessionGeneration`, `mBTGatts.get(addr) == gatt` identity guards, and `synchronized (this)` metadata snapshots with outside-lock `onNewDeviceFound()` in `BTSearchForNewDevicesEngine.java` (`<= 840 / 1,500` LoC). |
| `1.0.160` | 2026-12-03 | Lane 2 Author (`ATT-9928`, `--as agent1`) | `ATT-9928` | Promoted `REQ-CON-068` (`.1`–`.4`) to `[Verified]` following Gate 3 (`ATT-10027`) PASS + watchpoint (`mHandledAddresses` clear on `probeAlreadyConnectedGattDevices()` failure), Stage 4 implementation (`BTSearchForNewDevicesEngine.java` `816/840`, `DeviceManager.java` `1,657/1,665`, `BANALService.java` `1,194/1,194`, `MyBTLEDevice.java` untouched `1,498/1,500`; `docs/architecture/detailed_design/banal_service.md` `v1.0.21`; `0` PMD findings in touched files, `0` new compiler warnings, `0` UI/string/DB edits), Tier-1 targeted `101/101` PASS across `11` Android suites + `:app:assembleDebug`, live `emulator-5554` smoke (`APP_PID=8490`, `0` crashes, screenshot verified via `read_file`), SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-9928/`, and `docs/engineering/walkthroughs/ATT-9928_walkthrough.md`. |
| `1.0.161` | 2026-12-03 | Lane 2 Author (`ATT-9928`, `--as agent1`) | `ATT-9928` | Stage 6 Bounce 1/5 heal on `REQ-CON-068.1`/`.2`/`.4`: added `mBTGatts.get(address) == gatt` identity guards at `onCharacteristicRead()` entry, in atomic `releaseDiscoveryGatt(address, expectedGatt)` (gating `newDeviceFound()` strictly on actual release to prevent zombie notifications/next-session closes on concurrent `stopAsyncSearch()`/`resetTrackingState()`), and in `closeNonMatchingConnectedProbe(address, expectedGatt)` (`BTSearchForNewDevicesEngine.java` `828/840` LoC; `docs/architecture/detailed_design/banal_service.md` `v1.0.22`), expanded `BTSearchForNewDevicesEngineTest` with authentic `BIKE_RADAR`/`HRM`/stale-`onCharacteristicRead`/concurrent-reset assertions (`101/101` targeted PASS, `:app:pmdMain` & `:app:detekt` `0` issues), and refreshed SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-9928/`. |
| `1.0.162` | 2026-12-03 | Lane 3 Author (`ATT-10034`, `--as agent1`) | `ATT-10034` | Added `[Planned]` `REQ-SEN-040` (`.1`–`.5`, linked to `SYSREQ-TRK-004`, `SYSREQ-TRK-010`, refining `REQ-TRK-050`, `REQ-SEN-030`, `REQ-SEN-034`, `REQ-SEN-036`, `REQ-SEN-038`, `REQ-SEN-039`) for event-driven raw pre-EKF GNSS & `ClockDevice` dual-wheel iTPMS ingestion in `BANALService`, 1-tick bracketed wheel-distance interpolation, `IndirectTpmsEstimator` anchor-holding / gyro-preferred straight gating / `<= 10 m` accuracy-weighted Student-t CI, wheel-capable `BIKE_POWER` inclusion, intersected wheel-sensor + post-cluster bike resolution, and `BSportType.BIKE` chart visibility guard (`N/A - 0 UI string changes`). |
| `1.0.163` | 2026-12-03 | Lane 3 Author (`ATT-10034`, `--as agent1`) | `ATT-10034` | Gate 3 (`ATT-10044`) Rev 1 hardening on `[Planned]` `REQ-SEN-040.1`–`.5`: unified GNSS (`elapsedRealtimeNanos`) and wheel timestamps onto one injectable monotonic clock (`ClockDevice.getMonotonicTimeMs()`), replaced synchronous interpolation with causal 1-tick delayed `pendingGnssFix` + full lifecycle/backward-jump resets, prohibited cold-instantiation of `BANALServiceRepository` on non-tracking/zero-wheel ticks (`getExistingInstanceOrNull()`), added unbound `DeviceManager` active-device wheel-cache refresh + `PAUSED -> breakAllSegments()` + converged-wheel-ID bike intersection, restricted `resolveIdentity()` intersection to non-empty sets with `bSportType` fallback, enforced zero hotpath SQLite in `isItpmsWheelDevice()`, pinned exact reliability-weighted `SE_w = sqrt((W2/(W*(W^2-W2)))*Q)`, and mandated unregistering both listeners + bridge reset in `BANALService.onDestroy()`. |
| `1.0.164` | 2026-12-04 | Lane 3 Author (`ATT-10034`, `--as agent1`) | `ATT-10034` | Promoted `REQ-SEN-040` (`.1`–`.5`) to `[Verified]` following Gate 3 (`ATT-10044`) PASS, Stage 4 implementation (`IndirectTpmsEstimator.kt` `521/525`, `WheelDistanceSynchronizer.kt` `148/150`, `ItpmsLocationBridge.kt` `220/220`, `ItpmsSessionCoordinator.kt` `465/500`, `BANALServiceRepository.kt` `1,318/1,320`, `BANALService.java` `1,203/1,230`, `SpeedAndLocationDevice.java` `890/900`, `AttFusedHorizontalController.kt` `845/855`, `EquipmentAndSportTypeDiscoveryManager.kt` `496/500`, `PostWorkoutFinalizer.kt` `600/620`, `EquipmentViewModel.kt` `542/550`, `EquipmentTabsScreen.kt` `827/835`, `EditEquipmentDialog.kt` `598/605` LoC; `0` edits to `WorkoutRepository.kt`, `0` DB schema/string edits, `:app:detekt` `0` findings), Tier-1 targeted `344/344` PASS across `48` suites (incl. real-ride Pixel 10 async GPS+BLE phase-jitter replay), live `emulator-5554` verification of Strava `frameType == 0` bike `WheelCircumferenceHistoryChart` (`0` crashes, PNG inspected via `read_file`), SWE.3/SYS.2 living-doc sync (`banal_service.md` `v1.0.23`, `sysreq_live_tracking.md` `v1.2.41`, `system_software_traceability.md` `v1.2.38`), SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10034/`, and `docs/engineering/walkthroughs/ATT-10034_walkthrough.md`. |
| `1.0.165` | 2026-12-04 | Lane 3 Author (`ATT-10035`, `--as agent1`) | `ATT-10035` | Added `[Planned]` `REQ-SEN-041` (`.1`–`.4`, linked to `SYSREQ-TRK-004`, `SYSREQ-TRK-010`, refining `REQ-SEN-036`, `REQ-SEN-038`, `REQ-SEN-039`, `REQ-SEN-040`) for cross-ride persistence of unfinished accuracy-weighted `250 m` iTPMS calibration blocks in lightweight `SharedPreferences` keyed by `(deviceId, equipmentId)` with `14-day` TTL, zero SQLite migrations (`Devices.db` v18 & `Equipment.db` v5), aborted-ride exclusion, and immediate cold-safe invalidation on baseline reset, device unpair/delete, and equipment deletion (`N/A - 0 UI string edits`). |
| `1.0.166` | 2026-12-04 | Lane 3 Author (`ATT-10035`, `--as agent1`) | `ATT-10035` | Gate 3 (`ATT-10049`) Rev 1 hardening on `[Planned]` `REQ-SEN-041.1`–`.4`: added `hasRestoredCarryOver` idempotency guard + `allowLock = totalCalibrationBlocksCompleted > 0` in `IndirectTpmsEstimator`, `restoredOrPendingCarryOverDevices` + dual-boundary `sessionGeneration` bumps + `explicitEquipmentResetGenerations` + idle-safe `onActiveEquipmentResolved()` + active-bike-scoped `onEquipmentCarryOverCleared()` in `ItpmsSessionCoordinator`, locale-safe `Double.toString()` codec + exact 3-token key parsing + `updatedAtMs > 0L` + empty-save removal in `ItpmsCalibrationCarryOverStore`, and strictly gated `updateDevice()` (preserving carry-over on renames) + `withContext(ioDispatcher)` in `deleteDevice()`. |
| `1.0.167` | 2026-12-04 | Lane 3 Author (`ATT-10035`, `--as agent1`) | `ATT-10035` | Promoted `REQ-SEN-041` (`.1`–`.4`) to `[Verified]` following Gate 3 (`ATT-10049`) PASS, Stage 4 implementation (`ItpmsCalibrationCarryOverStore.kt` `178/180`, `IndirectTpmsEstimator.kt` `583/590`, `ItpmsSessionCoordinator.kt` `615/615`, `BANALServiceRepository.kt` `1,339/1,355`, `DeviceDataRepository.kt` `945/955`, `EquipmentViewModel.kt` `546/555`, `EquipmentRepository.kt` `382/395` LoC; zero SQLite migrations `Devices.db == 18` / `Equipment.db == 5`, `0` UI/string edits), Tier-1 targeted `138/138` PASS across `19` suites, live `emulator-5554` smoke verification (`0` crashes, screenshots inspected via `read_file`), SWE.3/SYS.2 sync (`banal_service.md` `v1.0.24`), SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10035/`, and `docs/engineering/walkthroughs/ATT-10035_walkthrough.md`. |
| `1.0.168` | 2026-12-04 | Lane 3 Author (`ATT-10010`, `--as agent1`) | `ATT-10010` | Added `[Planned]` `REQ-FIL-074` (`.1`–`.4`, linked to `SYSREQ-TRK-003`, `SYSREQ-TRK-004`, `SYSREQ-TRK-010`, refining `REQ-TRK-048.2`/`.4`, `REQ-TRK-077.1`–`.3`, `REQ-FIL-036.1`/`.2`, `REQ-FIL-041.2`/`.3`, `REQ-FIL-070.2`, `REQ-FIL-071.1`–`.3`) for Part `6A` causal kinematic live distance integration + non-double-counting bounded open-sky `dLong` reservoir (`KinematicDistanceIntegrator.kt`, `SpeedAndLocationDevice.java` hooks, `AttFusedDevice` & `SpeedAndLocationDevice_ATTFused` parity) and Part `6B` shadowed Doppler variance inflation + directed `8–16 s` GNSS baseline speed (`DirectedGnssBaselineEstimator.kt`, keeping `AttFusedHorizontalController.kt <= 850` LoC; `N/A - 0 string changes`). |
| `1.0.169` | 2026-12-04 | Lane 3 Author (`ATT-10010`, `--as agent1`) | `ATT-10010` | Gate 3 (`ATT-10064`) Rev 1 hardening on `[Planned]` `REQ-FIL-074.1`/`.2`/`.4`: added `lastStepWasLocationTail` overlap clipping in `KinematicDistanceIntegrator`, routed `consumePendingKinematicDistance(location)` through `timestampNormalizer.resolveLocationTimestampMs(...)` (single monotonic clock domain), extended wheel suppression to `isAnyWheelFreshlyMoving \|\| hasStaleHeldWheel` (`REQ-FIL-070.2`), reset `lastStepTimestampMs`/`lastFlushTimestampMs` to `Long.MIN_VALUE` on `isStationary \|\| isPaused` & enforced `<= 5 s` step-gap / `>= 4`-fix straightness gating (preserving pre-start `READY` live speed), wired all 4 suppression & 3 unconditional moving hooks + `volatile` flags + lock-free `mIsIndoorMode` + post-`updateSpeed`/pre-`updateGnssPosition` `priorE`/`priorN` capture + explicit 50-Hz `isStationary` predicate, and updated preventive helper LoC budgets (`DirectedGnssBaselineEstimator.kt <= 280`, `KinematicDistanceIntegrator.kt <= 190`, `AttFusedHorizontalController.kt <= 850`). |
| `1.0.170` | 2026-12-04 | Lane 3 Author (`ATT-10010`, `--as agent1`) | `ATT-10010` | Promoted `REQ-FIL-074` (`.1`–`.4`) to `[Verified]` following Gate 3 (`ATT-10064`) PASS, Stage 4 implementation (`KinematicDistanceIntegrator.kt` `187/190`, `DirectedGnssBaselineEstimator.kt` `253/280`, `AttFusedHorizontalController.kt` `846/850` with 50-Hz `speedMps <= MOVING_GNSS_THRESHOLD_MPS` cold-start motion parity, `SpeedAndLocationDevice.java` `912/920`, `AttFusedDevice.kt` `586/590`, `SpeedAndLocationDevice_ATTFused.kt` `462/472` LoC; `UnicycleOdometryEkf.kt` untouched `970`; `docs/architecture.md` §2 & `fusion_ekf.md` `v1.0.16`; `:app:detekt` `0` findings, `:app:pmdMain` `0` violations in touched files, `0` new compiler warnings, `0` UI/string/DB/monolith edits), Tier-1 targeted `211/211` PASS across `16` Android suites + `15/15` `test_aspice_swe_audit.py` (incl. Pixel 10 `#47` `2026-12-02_190618` `5,248.5 m` / `∫ v dt = 5,244.3 m` within `±2.0%` of `5,309.6 m`, `maxJ = 3.26 m`, `0` jumps `> 4.5 m`; `#46` `5,385.9 m` / `0` jumps `> 4.5 m`; `#31` `maxJ = 7.54 m`; walks `<= 2.04 m`), live `emulator-5554` `:app:installDebug` + cold-launch smoke (`APP_PID=10949`, `CRASHES=NONE`, PNG inspected via `read_file`), SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10010/`, and `docs/engineering/walkthroughs/ATT-10010_walkthrough.md`. |
| `1.0.171` | 2026-12-04 | Lane 1 Author (`ATT-10056`, `--as agent1`) | `ATT-10056` | Added `[Planned]` `REQ-CON-069` (`.1`–`.4`, linked to `SYSREQ-TRK-001`, `SYSREQ-TRK-002`, `SYSREQ-DEX-007`, refining `REQ-CON-045` & `REQ-SET-120.3`) for bounded `BluetoothLeScanner` advertisement pre-scan (`PolarSearchPreScanCoordinator.kt <= 280` LoC) ahead of `PolarBleApi.connectToDevice()` in `PolarOnlineStreamingBridge.kt` (`<= 1,475/1,500` LoC), respecting `TrainingApplication.getBtleSearchPeriodMs()` on offline Polar sensors without `15 s` `DeviceManager.mSearchQueue` stalls while preserving already-connected shared-session fast-path, deterministic `stopScan() -> connectToDevice()`, single-shot `15 s` confirmed-present handshake grace, offline PFTP yield quiescence, and MIA backoff reconnects (`N/A - 0 string edits`). |
| `1.0.172` | 2026-12-04 | Lane 1 Author (`ATT-10056`, `--as agent1`) | `ATT-10056` | Gate 3 (`ATT-10068`) Rev 1 hardening on `[Planned]` `REQ-CON-069.1`–`.4`: replaced non-existent `UUID_SERVICE_HEART_RATE` with `BluetoothConstants.getServiceUUID(DeviceType.HRM)`, mandated pure-JVM MAC regex + sanitized `scanRecord?.deviceName` + multi-token `findAll` 8-hex ID matching + process-wide `companion object` quota + `startScan()` rollback/pre-registration + atomic `onScanFailed` cleanup, required `++searchAttemptGeneration` on re-arm in `consumePreScanDetection()` & `extendForConnectingHandshakeIfEligible()`, split `cancelWatchdogOnly()` (inside `gattActionLock`) + outside-lock `stopScan()` in `resetSessionConnectionState()`, required `Long?` null-watchdog abort & `expectedWatchdogGen` + `bleEnabled` guard in `connectPersistentSession()`, completed `isAlreadyConnectedOnSharedApi()` (`activeSdkStreamId`, `bleEnabled`, `getActiveSession()`), and updated helper budget `PolarSearchPreScanCoordinator.kt <= 320 / 1,500` LoC. |
| `1.0.173` | 2026-12-04 | Lane 1 Author (`ATT-10056`, `--as agent1`) | `ATT-10056` | Promoted `REQ-CON-069` (`.1`–`.4`) to `[Verified]` following Gate 3 (`ATT-10068`) PASS, Stage 4 implementation (`PolarSearchPreScanCoordinator.kt` `319/320` LoC, `PolarOnlineStreamingBridge.kt` `1,468/1,475` LoC; `PolarOfflineGattCoordinator.kt` `1,497`, `MyBTLEDevice.java` `1,498`, `DeviceManager.java` `1,657` untouched; `docs/architecture.md` `v1.0.87`, `my_btle_device.md` `v1.0.22`; `:app:detekt` `0` findings; `0` new Kotlin warnings; `0` UI/string/DB edits), Tier-1 targeted `269/269` PASS across `23` suites (`PolarSearchPreScanCoordinatorTest 3/3`, `PolarOnlineStreamingBridgeTest 73/73`, `DeviceManagerSearchQueueTest 9/9`, all `Polar*Test`, `ArchitectureConformanceContractTest 14/14`, `InterfaceSignatureDriftContractTest 3/3`, `DetailedDesignParityContractTest 3/3`), live `emulator-5554` cold-launch smoke (`APP_PID=21807`, `CRASHES=NONE`, PNG inspected via `read_file`), SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10056/`, and `docs/engineering/walkthroughs/ATT-10056_walkthrough.md`. |
| `1.0.174` | 2026-12-04 | Lane 3 Author (`ATT-10011`, `--as agent1`) | `ATT-10011` | Added `[Planned]` `REQ-FIL-075` (`.1`–`.4`, linked to `SYSREQ-TRK-001`, `SYSREQ-TRK-003`, `SYSREQ-TRK-004`, `SYSREQ-DEX-001`, refining `REQ-FIL-067.4`, `REQ-FIL-017.3`, `REQ-FIL-025.4`, `REQ-EXP-054.1`/`.3`) for lowest-priority virtual `STEP_LENGTH` & `VERTICAL_RATIO` on `ATT_FUSED` (`AttFusedStepLengthEstimator` + `AttFusedStepLengthController`, `strides/min * 2.0 = steps/min`, `MySensorManager.RUNNING_DYNAMICS_PRIORITY`), post-workout ERTS `SL`/`VR` recompute (`ErtsRunningDynamicsRecomputer`) with hardware column immunity, and live/post-workout `Laps.db` v4 `LapRunningDynamics` persistence (`AttFusedHorizontalController.kt` & `WorkoutSummariesDatabaseManager.java` untouched; `N/A - 0 string changes`). |
| `1.0.175` | 2026-12-04 | Lane 3 Author (`ATT-10011`, `--as agent1`) | `ATT-10011` | Gate 3 (`ATT-10070`) Rev 1 hardening on `[Planned]` `REQ-FIL-075.1`/`.3`/`.4`: removed `unregisterSensors()` preservation for location-driven `SL`/`VR` (suppress/unregister on `LocationUnavailable`), wired `onStationaryOrSuppressed()` into `onPublishStationaryZeroSpeed`, `onDistanceSuppressedByStationaryPin`, `setIndoorMode(true)`, and `triggerDecayTick` (`< 1.2 m/s`), mandated post-`onNewLocation` authoritative `(mSpeed, mIsStationaryPinned)` eval & `(value as? Number)?.toDouble()` cadence coercion (`BTLERunSpeedDevice` `Integer`); enforced synchronous post-phantom RD capture before `dbExecutor` enqueue, explicit `liveSession` isolation in `createNewLap`, single-consume `saveFinalLap` (Branch A & B), and multisport transition RD reset; restricted `singleLapFallback` to `lapCount == 1` with `putFiniteDoubleOrNull`, forbade `.ui.*` imports in `ErtsRunningDynamicsRecomputer.kt`, detailed `<= 20`-LoC ERTS delegation (`AVG` `count`), and added `workout_repository.md` to SWE.3 sync. |
| `1.0.176` | 2026-12-04 | Lane 2 Author (`ATT-10011`, `--as agent1`) | `ATT-10011` | Promoted `REQ-FIL-075` (`.1`–`.4`) to `[Verified]` following Gate 3 (`ATT-10070`) PASS, Stage 4/5 implementation (`AttFusedStepLengthEstimator.kt` `171/180`, `AttFusedStepLengthController.kt` `189/210`, `ErtsRunningDynamicsRecomputer.kt` `280/280` with `PRAGMA table_info` explicit projection avoiding API <= 34 `mPreparedStatementCache` `SELECT *` staleness and stale extrema deletion on `count == 0`, `MySensorManager.java` `818/822`, `DeviceType.java` `316/318`, `AttFusedCadenceController.kt` `268/272`, `AttFusedDevice.kt` `629/630`, `SpeedAndLocationDevice_ATTFused.kt` `503/506`, `LiveWorkoutSession.java` `828/835`, `LapsDatabaseManager.java` `729/745`, `WorkoutRepository.kt` `5,114/5,115`, `MultisportLapCoordinator.kt` `800/810`, `TrackerService.java` `3,130/3,155`, `PostWorkoutFinalizer.kt` `609/618`, `ErtsPostWorkoutRecomputer.kt` `1,492/1,495` LoC; `AttFusedHorizontalController.kt` `846/850` & `WorkoutSummariesDatabaseManager.java` `3,146/3,148` untouched; `Laps.db` `DB_VERSION = 4` unchanged; `0` UI/string edits; `docs/architecture.md` `v1.0.89` & SWE.3 docs synced), Tier-1 targeted `204/204` PASS across `21` suites, `:app:detekt` `0` findings, `:app:pmdMain` PASS, live `emulator-5554` cold-launch smoke (`APP_PID=27045`, `CRASHES=NONE`, PNG inspected via `read_file`), SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10011/`, and `docs/engineering/walkthroughs/ATT-10011_walkthrough.md`. |
| `1.0.177` | 2026-12-05 | Lane 3 Author (`ATT-10006`, `--as agent1`) | `ATT-10006` | Linked regression test spec `TST-CON-070` bidirectionally onto preserved `[Verified]` `REQ-CON-052` and `REQ-FIL-038` (`Bug` per `Rule 8.3`, existing requirements unchanged). |
| `1.0.178` | 2026-12-06 | Lane 3 Author (`ATT-10075`, `--as agent1`) | `ATT-10075` | Refined `REQ-FIL-059.3` (`[Planned]`, Chesterton's Fence documented against `ATT-9834` `7092abfc`) to add bounded O(1) 300-slot 1-Hz pre-acceleration history ring, walking-aware activity tracking (`0.5..maxWalkSpeedMps` excluding bike contexts & `STATIONARY`/cycling carriage, `RUN`-only latching), and backward inflection lookup on confirmation with ramp bridging (`<= 20 s`), 1-tick GPS blip tolerance, and `> 300 s` ring-horizon fallback (`VehicleDrivingDetector.kt <= 680 / 1,500` LoC; `N/A - 0 string changes`). |
| `1.0.179` | 2026-12-06 | Lane 3 Author (`ATT-10075`, `--as agent1`) | `ATT-10075` | Gate 3 (`ATT-10160`) Rev 1 hardening on `[Planned]` `REQ-FIL-059.3`/`.5`: preserved `fallbackExitAnchor ?: candidateStartAnchor` in Step D for `> 20 s` parking-lot/trailhead exit ramps, tightened isolated-blip guard (`stationaryRunSinceLastBlip >= 2` + `>= 2` preceding stationary ticks, reset to `0` on bridge) against alternating `0.4/0.6 m/s` GPS-only slow strolls, mandated `handlePausedTick()` `normalSportResumeMs = 0L` reset + full monotonic timestamp lifecycle across pause/veto/resume/reset, and updated `VehicleDrivingDetector.kt <= 700 / 1,500` LoC budget. |
| `1.0.180` | 2026-12-06 | Lane 3 Author (`ATT-10075`, `--as agent1`) | `ATT-10075` | Promoted `REQ-FIL-059` (`REQ-FIL-059.3` refined) to `[Verified]` following Gate 3 (`ATT-10160`) PASS, Stage 4/5 implementation (`VehicleDrivingDetector.kt` `689/700` LoC, main class `486/560`, `docs/architecture/detailed_design/fusion_ekf.md` `v1.0.20`, `0` Detekt findings, `0` new compiler warnings, `0` UI/string/DB/bridge edits), Tier-1 targeted `50/50` PASS across `8` suites (`VehicleDrivingDetectorTest 11/11`, `VehicleDrivingBridgeAndServiceTest 3/3`, `VehicleDrivingTrimMathTest 5/5`, `VehicleDrivingStopTrimCoordinatorTest 9/9`, `OfflineTelemetryReplayHarnessTest 2/2`, `ArchitectureConformanceContractTest 14/14`, `DetailedDesignParityContractTest 3/3`, `InterfaceSignatureDriftContractTest 3/3`), SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10075/`, and `docs/engineering/walkthroughs/ATT-10075_walkthrough.md`. |
| `1.0.181` | 2026-12-06 | Lane 2 Author (`ATT-10075`, `--as agent1`) | `ATT-10075` | Stage 6 Cold Review (`claude-sonnet-5-5-high`) Bounce 1/5 heal on `REQ-FIL-059.3` (rebased onto `sprint/2026-12-06_01_Früh`): extracted internal `PreDriveAnchorHistory.kt` (`287 / 1,500` LoC, `VehicleDrivingDetector.kt` `597 / 700` LoC, `0` Detekt findings, `0` new compiler warnings), added `findEarliestMotorizedIdxBefore()` (incl. non-active non-cycling `>= 5.0 m/s` across `RUN`/`UNKNOWN`/`BIKE`) and `rewindPostBoardingStopIfNeeded()` rejecting mid-drive stop-sign/traffic-light and post-creep exit-gate anchor theft before confirmation, guarded post-stop uncorroborated `UNKNOWN`-carriage car-park creep (`sawNonUnknownCarriage` block + `30_000L` ms pure-GPS resume dwell), and verified `53/53` Tier-1 targeted/replay/contract PASS (`VehicleDrivingDetectorTest 14/14`). |
| `1.0.182` | 2026-12-06 | Lane 2 Author (`ATT-10148`, `--as agent1`) | `ATT-10148` | Added `[Planned]` `REQ-TRK-101` (`.1`–`.4`, linked to `SYSREQ-TRK-006`, `SYSREQ-TRK-008`, complementing `REQ-TRK-047.1`, `REQ-UI-167`, `REQ-UI-355`, `REQ-TRK-082.2`) for 1-Hz jitter-safe altitude calibration input, shared locale decimal parsing & non-snapping custom filter editing, null/non-finite route elevation fallback, and single shared `DYNAMIC_ZONE` capability predicate (`N/A - 0 string changes`). |
| `1.0.183` | 2026-12-06 | Lane 2 Author (`ATT-10148`, `--as agent1`) | `ATT-10148` | Gate 3 (`ATT-10187`) Rev 1 hardening on `[Planned]` `REQ-TRK-101.1`–`.4`: normalized legacy `"DYNAMIC_ZONE"` -> `"GLOBAL_DEFAULT"` across `loadInitialState()`, `onSensorTypeChanged()`, `onGraphColorChanged()`, and `saveChanges()`; aligned `EXPONENTIAL_SMOOTHING` strictly to `0.01..1.0` with unconditional resync on mode/type switches and explicit `saveEnabled = true` on non-numeric/preset modes; pre-sanitized `slicePath()` endpoints (`takeIf { it.isFinite() }`); hardened clean `NonNull -> null` `matchedLocation` flicker, shared post-`METER_PER_FOOT` `parsedAltitudeMeters`, and ASCII `[0-9]` regex. |
| `1.0.184` | 2026-12-06 | Lane 2 Author (`ATT-10148`, `--as agent1`) | `ATT-10148` | Promoted `REQ-TRK-101` (`.1`–`.4`) to `[Verified]` following Gate 3 (`ATT-10187`) PASS, Stage 4/5 implementation (`LocaleNumberParser.kt` `45/60`, `SensorSourceDialog.kt` `648/655`, `ConfigureFilterDialog.kt` `468/470`, `TrackingElevationProfileResolver.kt` `182/190`, `EditSensorFieldViewModel.kt` `917/930`, `TrackingSparklineResolver.kt` `279/285`, `SensorSparklineView.kt` `753/755` LoC; `0` Detekt findings; `0` production compiler warnings), Tier-1 targeted `168/168` PASS across `18` suites + `:app:assembleDebug`, `Rule 8.5` German (`de`) Robolectric PNGs + live `emulator-5554` `SensorSourceDialog` verification (`APP_PID=21252`, `CRASHES=NONE`), and SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10148/`. |
| `1.0.185` | 2026-12-07 | Lane 1 Author (`ATT-9521`, `--as agent1`) | `ATT-9521` | Pruned over-broad `SYSREQ-TRK-004` / dual-derived links to authentic `SYSREQ-*` parents or explicit `Derived (SW-only)` rationales for exact bidirectional `SYS <-> SWE` traceability (Finding `C-07`). |
| `1.0.186` | 2026-12-08 | Lane 2 Author (`ATT-10322`, `--as agent1`) | `ATT-10322` | Added `[Planned]` `REQ-SEN-042` (`.1`–`.4`, linked to `SYSREQ-TRK-002`, refining `REQ-SET-124` and `REQ-CON-024.4`) for incremental BLE CSC/CPS wheel distance continuity across mid-workout GATT disconnects, preserved `> 64 s`/`> 32 s` reconnect speed re-anchoring, and `WheelStatus.IGNORED_OUT_OF_RANGE` battery-pull / speed-spike plausibility guard (`N/A - 0 string changes`). |
| `1.0.187` | 2026-12-08 | Lane 2 Author (`ATT-10322`, `--as agent1`) | `ATT-10322` | Promoted `REQ-SEN-042` (`.1`–`.4`) to `[Verified]` following Gate 3 (`ATT-10327`) PASS, Stage 4/5 implementation (`CscRevolutionTracker.kt` `251/260` LoC, `BTLEBikeDevice.java` `266/275` LoC; `BTLEBikePowerDevice.java` `425`, `MyAccumulatorSensor.java` `235`, `MyBTLEDevice.java` `1,498` untouched; `my_btle_device.md` `v1.0.25`; `0` UI/string/DB edits), Tier-1 targeted `78/78` PASS across `8` suites (`CscRevolutionTrackerTest 16/16`, `BTLEMeasurementParsingTest 25/25`, `MyAccumulatorSensorTest 7/7`, `AccumulatorTest 5/5`, `HardwareHalIngestionIntegrationTest 5/5`, `ArchitectureConformanceContractTest 14/14`, `DetailedDesignParityContractTest 3/3`, `InterfaceSignatureDriftContractTest 3/3`), SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10322/`, and `docs/engineering/walkthroughs/ATT-10322_walkthrough.md`. |
| `1.0.188` | 2026-12-08 | Lane 3 Author (`ATT-10321`, `--as agent1`) | `ATT-10321` | Added `[Planned]` `REQ-FIL-076` (`.1`–`.3`, linked to `SYSREQ-TRK-003`, `SYSREQ-TRK-008`, refining `REQ-FIL-045.3`, `REQ-FIL-060`, `REQ-FIL-070.3`, `REQ-FIL-017.1`–`.3`, `REQ-FIL-064`) for ERTS cross-pause Huber-gated $b_{\text{baro}}$ RTS coupling & accuracy-weighted GPS reference variance, calibrated wheel-odometry arc-length preservation (`WHEEL_SPEED_VARIANCE_MPS2 = 0.05` + `[E, N] <-> v` decoupling), and shared `MslAltitudeResolver` WGS84-vs-MSL reference hygiene (`N/A - 0 string changes`). |
| `1.0.189` | 2026-12-08 | Lane 3 Author (`ATT-10321`, `--as agent1`) | `ATT-10321` | Gate 3 (`ATT-10330`) Rev 1 hardening on `[Planned]` `REQ-FIL-076.1`–`.3`: added offline pure-Kotlin `Egm96GeoidModel` (`10°×10°` bilinear grid ~`1.4 KB`) Tier 3b fallback eliminating API 26–33 blackout, isolated single shared stateful `AltitudeConverter` in `@RequiresApi(34)` helper with defensive `Location(loc)` copies & pre-`hasAltitude()` `hasMslAltitude()` check, specified `max(P_h, P_b)` standstill-safe datum-bias variance + `n == 1` metadata + `isSameLocationPause` backward-skip guard, and mandated `pCurrPost` decoupling on wheel-active GNSS-dropout boundaries. |
| `1.0.190` | 2026-12-08 | Lane 3 Author (`ATT-10321`, `--as agent1`) | `ATT-10321` | Promoted `REQ-FIL-076` (`.1`–`.3`) to `[Verified]` and healed Stage 6 Bounce 1/5 (rebased onto `sprint/2026-12-08_02_Spät` `7b86d186`): fixed `n == 1` baro-only Segment 0 `biasM = s0.rawAltitudeM - alt` (`0.0` finite) so single-sample unanchored Segment 0 couples backward across pauses (`ExtendedRtsAltitudeSlopeSmoother.kt` `1,096/1,105` LoC, `ExtendedRtsOdometrySmoother.kt` `1,139/1,140`, `ErtsPostWorkoutRecomputer.kt` `1,495/1,497`, `MslAltitudeResolver.kt` `159/160`, `Egm96GeoidModel.kt` `137/140`, `AttFusedDeviceHardwareHelper.kt` `514/530`, `AttFusedDevice.kt` `629/632`, `AttFusedHorizontalController.kt` `846/850`, `SpeedAndLocationDevice.java` `910/920`; `fusion_ekf.md` `v1.0.22` LoC synced; `137/137` Tier-1 targeted & contract PASS across `12` suites with `11` `@Tst("TST-FIL-076.*")` methods; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10321/`). |
| `1.0.191` | 2026-12-09 | Lane 3 Author (`ATT-10293`, `--as agent1`) | `ATT-10293` | Added `[Planned]` `REQ-FIL-077` (`.1`–`.3`, linked to `SYSREQ-TRK-003`, `SYSREQ-TRK-008`, `SYSREQ-TRK-010`, refining `REQ-FIL-017.1`/`.2`, `REQ-FIL-032.3`, `REQ-FIL-033.1`, `REQ-FIL-036.3`, `REQ-FIL-048.2`, `REQ-FIL-070.3`, `REQ-FIL-076.1`/`.2`, `REQ-EXP-052`) for ERTS direct-speed `[E, N, ψ, b_ωz] ⊕ [v]` decoupling & indoor multipath stationary/Doppler gating, unanchored-standstill `p[2][2]`/`p[0][0]` protection + delayed-ref QNH seeding + pocket-extraction & cyclic baro jitter variance, and `OfflineTelemetryReplayHarness` freshness/GPS-ref parity (`N/A - 0 string changes`). |
| `1.0.192` | 2026-12-09 | Lane 3 Author (`ATT-10293`, `--as agent1`) | `ATT-10293` | Gate 3 (`ATT-10342`) Rev 1 hardening on `[Planned]` `REQ-FIL-077.1`–`.3`: unified `isDopplerSpeedTrusted(sample)` (with `validAccuracy` `> 0.0` at `:587`) across `ekf.updateSpeed`, `hasDirectSpeed`, `initialGatedSpeed`, and `updateDopplerHeading`; deferred `hasSeenBarometer = true` strictly to applied baro updates + added `isInitialBaroLock`/`!rawAltitudeM.isFinite()` jitter-tracker resets + `O(N)` overflow-safe `!exceedsWindowMs` `nearStandstillTransition` sweep; aligned baro-free `altInput` fallback to `freshRef` and synced untouched `ErtsPostWorkoutRecomputer.kt` LoC (`1,479 / 1,500`). |
| `1.0.193` | 2026-12-09 | Lane 3 Author (`ATT-10293`, `--as agent1`) | `ATT-10293` | Promoted `REQ-FIL-077` (`.1`–`.3`) to `[Verified]` following Gate 3 (`ATT-10342`) PASS, Stage 4/5 implementation (`ExtendedRtsOdometrySmoother.kt` `1,175/1,500` LoC, `ExtendedRtsAltitudeSlopeSmoother.kt` `1,174/1,500` LoC, `OfflineTelemetryReplayHarness.kt` `1,261`, untouched `ErtsPostWorkoutRecomputer.kt` `1,479/1,500`, `fusion_ekf.md` `v1.0.23`), `:app:detekt` `0` findings, `332/332` Tier-1 targeted & contract PASS (incl. `9/9` `@Tst("TST-FIL-077.*")`), `3/3` archived Pixel 10 `:app:replayRawTelemetry` `GROUND TRUTH: PASS` (`2026-12-07_173436`: `7,234.0 m`, `+94.6/-93.7 m`, `[-16.2%, +11.6%]`, `0` zero-speed plateaus, `0` `|slope| >= 20%`; `2026-12-05_090645`: `2,708.8 m`, `+25.6 m`; `2026-12-06_094746`: `2,341.0 m`, `+22.9 m`), and `docs/engineering/walkthroughs/ATT-10293_walkthrough.md`. |
| `1.0.194` | 2026-12-09 | Lane 3 Author (`ATT-10294`, `--as agent1`) | `ATT-10294` | Added `[Planned]` `REQ-FIL-078` (`.1`–`.3`, linked to `SYSREQ-TRK-003`, `SYSREQ-TRK-008`, `SYSREQ-TRK-010`, refining `REQ-FIL-009`, `REQ-FIL-023.1`, `REQ-FIL-036.2`, `REQ-FIL-064.1`, `REQ-FIL-071`, `REQ-SEN-028`) for post-stop & pocket-shift EKF heading covariance unlock (`P[3][3]`), two-tier cadence-backed canopy position/speed/chord-heading recovery (`GNSS_FUSED` Tier 1 + relaxed covariance-weighted raw GPS Tier 2), `CanopyHeadingRecoveryHelper.kt` extraction (`AttFusedHorizontalController.kt <= 835 / 850` LoC), and `OfflineTelemetryReplayHarness` parity (`N/A - 0 string changes`). |
| `1.0.195` | 2026-12-09 | Lane 3 Author (`ATT-10294`, `--as agent1`) | `ATT-10294` | Gate 3 (`ATT-10345`) Rev 1 hardening on `[Planned]` `REQ-FIL-078.1`–`.3`: added side-effect-free non-clamping `AttFusedTimestampNormalizer.resolveExternalLocationTimestampMs()`, mandated measured-ENU `(effEastM, effNorthM)` canopy chord ingestion before `runEkfLocationStep()` + `effAcc` propagation & ring-clear guards, unified all `7` `updateCarriageClassification()` call sites via `@Synchronized observeCarriageMode()` + `ingestImuMeasurement()` ROTVEC wiring + 3/4-elem antipodal-safe timestamp-window quaternion guards, grounded static `BANALService.forwardGoogleFusedLocationToAttFused()` on `cDeviceManager`, added EKF `NaN`/`<= 0` guards, and placed `evaluateCanopyFallback()` before `effAcc <= gnssMaxAccuracyM` in replay harness. |
| `1.0.196` | 2026-12-09 | Lane 1 Author (`ATT-10294`, `--as agent1`) | `ATT-10294` | Promoted `REQ-FIL-078` (`.1`–`.3`) to `[Verified]` following Gate 3 (`ATT-10345`) PASS, rebase onto `sprint/2026-12-09_02_Spät` (post-`ATT-10323`), Stage 4/5 implementation (`CanopyHeadingRecoveryHelper.kt` `334/340` LoC, `AttFusedTimestampNormalizer.kt` `300/300`, `UnicycleOdometryEkf.kt` `998/1,005`, `AttFusedHorizontalController.kt` `832/835` [cap `850`], `AttFusedDevice.kt` `641/645`, `SpeedAndLocationDevice_ATTFused.kt` `515/520`, `SpeedAndLocationDevice_GoogleFused.java` `177/186`, `BANALService.java` `1,215/1,215`; gated Tier-1 `GNSS_FUSED` speed update on `baselineEst == null` preserving `rawAcc` Doppler variance and calibrated Tier-2 canopy chord `CANOPY_SPEED_SIGMA_SCALE = 0.25`; `fusion_ekf.md` `v1.0.25`), Tier-1 targeted & contract `166/166` PASS across `10` suites (incl. `10/10` `@Tst("TST-FIL-078.*")`, `2026-12-07_173436` `AUTO` `minSpd=2.19 m/s` / `maxJump=2.26 m` & `GPS` `minSpd=1.79 m/s` / `maxJump=3.02 m`, `2026-12-02_190618` `5,342.3 m` / `0` jumps, `2026-12-05_090645` & `2026-12-06_094746` `GROUND TRUTH: PASS`), SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10294/`, and `docs/engineering/walkthroughs/ATT-10294_walkthrough.md`. |
| `1.0.197` | 2026-12-09 | Lane 1 Author (`ATT-10294`, `--as agent1`) | `ATT-10294` | Stage 6 Bounce 1/5 heal on `REQ-FIL-078.2`/`.3`: widened Tier-1 `GNSS_FUSED` HAL delivery-skew window to `-500..2,500 ms`, gated `hasDoppler` heading updates on `!isStationary && !isCanopyFallbackActive && rawAcc <= 20 m` in live & replay, split `clearCleanSkyChordAnchor()` from full `clearChordAnchor()`, aligned replay `coldStartHelper.evaluateStep()` to `accTrustedRaw` & removed dead `fusedBearingDeg`, and captured single local `AttFusedDevice att` in `BANALService.forwardGoogleFusedLocationToAttFused()` (`1,216/1,220` LoC; `CanopyHeadingRecoveryHelper.kt` `336/340`; `AttFusedHorizontalController.kt` `835/850`). |
| `1.0.198` | 2026-12-10 | Lane 1 Author (`ATT-9813`, `--as agent1`) | `ATT-9813` | Reopened & refined `REQ-CON-061` (`[Implemented]`, `.1`/`.2`/`.3`) following 2026-11-28 Pixel 10 PO rejection (`n.i.O.`): mandated address-scoped BLE ownership (`activeBleOwnerKey`, `updateBleDeviceThreatState`, address-scoped `setV2BondingRequired(false, deviceAddress)`) isolating a connected V2→V1 fallback radar from offline secondary `BTLERadarDevice` search/timeout/shutdown clobbering, transient 3.5 s watchdog V1 recovery re-assertion when still unbonded, and `TrackingMode.READY || IDLE` prompt allowance (`N/A - 0 string changes`). |
| `1.0.199` | 2026-12-10 | Lane 1 Author (`ATT-9813`, `--as agent1`) | `ATT-9813` | Gate 3 (`ATT-10395`) Rev 1 hardening on `REQ-CON-061.1`: added `RadarLightController.unregisterRadarDevice` `!wasActive` early-return (protecting `SmartBrakeLightDetector` & `RadarStateRepository.lightState`), retained `activeBleOwnerKey` across `DISCONNECTED_ERROR` with post-`_threatState` `consumedBondingPromptKey` handoff reset, added active-owner `BTLERadarDevice.shutDown()` BLE clear, and mandated `CONNECTED`-before-reassert ordering + `!mIsShutDown && !mBondDeviceShutDown` / null-GATT watchdog recovery semantics (`BTLERadarDevice.java <= 1,490/1,500` LoC). |
| `1.0.200` | 2026-12-10 | Lane 1 Author (`ATT-9813`, `--as agent1`) | `ATT-9813` | Promoted `REQ-CON-061` (`.1`–`.4`) to `[Verified]` following Gate 3 (`ATT-10395`) PASS and PO-rejection fix implementation (`BTLERadarDevice.java` `1,482/1,490` [cap `1,500`], `RadarStateRepository.kt` `574/1,500`, `RadarLightController.kt` `1,081/1,500`, `RadarBluetoothBondingHelper.kt` `158/1,500`, `TrackingTabsScreen.kt` `1,489/1,500`; `0` string/DB edits): `164/164` Tier-1 targeted & contract PASS across `7` suites (`BTLERadarDeviceTest 73/73`, `RadarLightControllerTest 45/45`, `RadarStateRepositoryTest 13/13`, `EditDeviceDialogRadarBondingTest 9/9`, `RadarBluetoothBondingHelperTest 4/4`, `ArchitectureConformanceContractTest 14/14`, `ThemeColorCentralizationAuditTest 6/6`), live `emulator-5554` Light/Dark smoke (`APP_PID=6539`, `CRASHES=NONE`), `Rule 8.5` PNGs inspected, and `docs/engineering/walkthroughs/ATT-9813_walkthrough.md`. |
| `1.0.201` | 2026-12-10 | Lane 1 Author (`ATT-10387`, `--as agent1`) | `ATT-10387` | Reopened & refined `REQ-FIL-075` (`[Planned]`, `REQ-FIL-075.1`): lowered `AttFusedStepLengthEstimator.MIN_SPEED_MPS` from `1.2` to `1.0 m/s` (`3.6 km/h`) for steep uphill jogging continuity (`1.00..1.19 m/s`, Workout `#8473`) while preserving `!isStationary`, `cadence >= 65.0 strides/min` (`130 spm`), `0.40..2.50 m` range clamping, 3-sample ring reset, and live/ERTS parity (`N/A - 0 string changes`). |
| `1.0.202` | 2026-12-10 | Lane 1 Author (`ATT-10387`, `--as agent1`) | `ATT-10387` | Promoted `REQ-FIL-075` (`REQ-FIL-075.1`–`.4`) to `[Verified]` following Gate 3 (`ATT-10416`) PASS, `AttFusedStepLengthEstimator.MIN_SPEED_MPS = 1.0` (`171 / 1,500` LoC), SWE.3 `fusion_ekf.md` `v1.0.27`, Tier-1 targeted & contract `139/139` PASS across `9` suites (`AttFusedStepLengthEstimatorTest 4/4`, `AttFusedStepLengthControllerTest 5/5`, `ErtsRunningDynamicsRecomputerTest 8/8`, `AttFusedDeviceTest 18/18`, `SpeedAndLocationDevice_ATTFusedTest 53/53`, `ErtsPostWorkoutRecomputerTest 30/30`, `ArchitectureConformanceContractTest 15/15`, `InterfaceSignatureDriftContractTest 3/3`, `DetailedDesignParityContractTest 3/3`), `:app:detekt` `0` findings, `docs/engineering/test_evidence/tickets/ATT-10387/`, and `docs/engineering/walkthroughs/ATT-10387_walkthrough.md`. |
| `1.0.203` | 2026-12-10 | Lane 1 Author (`ATT-10361`, `--as agent1`) | `ATT-10361` | Added `[Planned]` `REQ-FIL-079` (`.1`–`.3`, linked to `SYSREQ-TRK-001`, `SYSREQ-TRK-003`, `SYSREQ-TRK-006`, `SYSREQ-TRK-010`, refining `REQ-FIL-067.1`/`.4`, `REQ-SET-116.2`, `REQ-FIL-073.1`–`.4`) for gravity-consistency-gated `ROTVEC` projection & GCT threshold/sub-sample parity (`0.12` smartphone / `0.168` sub-sample Polar H10), deadbanded higher-harmonic elastic waist-belt VO whip damping (`hiThr = 0.60`, `k = 0.90`), and drift-immune `worldZ` + pelvis-locked continuity guard preventing brief `RUN_HANDHELD` dropout holes (`N/A - 0 string changes`). |
| `1.0.204` | 2026-12-10 | Lane 1 Author (`ATT-10361`, `--as agent1`) | `ATT-10361` | Gate 3 (`ATT-10417`) Rev 1 hardening on `[Planned]` `REQ-FIL-079.1`–`.3`: added Schmitt-trigger hysteresis latches (`useRotVecAligned` enter `>= 0.95/<= 0.15`, exit `< 0.92/> 0.18`; `worldZUseRotVec` enter `>= 0.92`, exit `< 0.86`), complete `resetStreamState()` + `!rotFresh` + `> MAX_GAP_MS` (`500 ms`) LPF reset hygiene, explicit preservation of `worldZRing` outer `WORLD_Z_ROTVEC_STALENESS_MS` gate, exact `n = count - 1` Parseval DFT period in `dampElasticBeltWhipVo()`, and `!amplitude.isFinite()` guard in `PolarH10RunningDynamicsEstimator.detectStanceDurationMs()`. |
| `1.0.205` | 2026-12-10 | Lane 1 Author (`ATT-10361`, `--as agent1`) | `ATT-10361` | Promoted `REQ-FIL-079` (`.1`–`.3`) to `[Verified]` following `81/81` targeted unit & contract PASS + `3/3` paired Pixel 10/Polar H10 corpus replay PASS (`2026-12-07_173436`: `RUN_WAIST_HIP=96.0%`, `RUN_HANDHELD=0.0%`, `0` `nonWaistLeaks`, `gctBias=-0.21 ms`, `gctMae=8.35 ms`, `voBias=+0.481 cm`, `voMae=0.574 cm`, `voR=0.880`; `2026-11-26_162202`: `voBias=-0.551 cm`, `voMae=0.582 cm`, `voR=0.919`, `gctBias=-10.35 ms`; `2026-11-30_180637`: `HH=97.3%`, `0` RD leaks; `2026-12-02_190618`: `WH=97.3%`, `HH=0.0%`), `:app:detekt` `0` findings, `fusion_ekf.md` `v1.0.28` parity, and SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10361/`. |
| `1.0.206` | 2026-12-10 | Lane 1 Author (`ATT-10360`, `--as agent1`) | `ATT-10360` | Added `[Planned]` `REQ-FIL-080` (`.1`–`.3`, linked to `SYSREQ-TRK-001`, `SYSREQ-TRK-003`, `SYSREQ-TRK-006`, `SYSREQ-TRK-010`, extending `REQ-FIL-067` / `REQ-FIL-079`) for confidence-gated smartphone waist-belt `GROUND_CONTACT_BALANCE` (`% L / % R`) via dual-mode Schmitt-gated pelvic yaw + midline AP->ML coherence (Mode A) and magnetometer-referenced `TYPE_ROTATION_VECTOR` + travel heading `psi` fallback (Mode B), Rule-52 lowest-priority `ATT_FUSED` registration, and empirical Polar H10 / off-center `#55` suppression gates (`N/A - 0 string changes`). |
| `1.0.207` | 2026-12-10 | Lane 1 Author (`ATT-10360`, `--as agent1`) | `ATT-10360` | Gate 3 (`ATT-10420`) Rev 1 hardening on `[Planned]` `REQ-FIL-080.1`–`.2`: fixed Mode B gravity-leakage by projecting raw specific force `a` via `R(q)` onto `(-sin(psi), cos(psi), 0)`; added mandatory double-cover short-arc canonicalization (`dq_w < 0 -> negate dq`), non-advancing `prevRotQ` for `dt < 0.005 s`, complete `clearCachedRotVec()`/`> 500 ms`/`reset()` cache clearing, and `peakIdx > icIdx && toIdx > peakIdx` `apEma` guard; mandated immediate `suppressBalanceOnly()` + `flushOutputs()` on stationary/slow/invalid `onTravelHeading` using post-`onNewLocation` `min(mSpeed, fusedSpeed)` and explicit `mGroundContactBalanceSensor` teardown & `preserved` exclusion. |
| `1.0.208` | 2026-12-10 | Lane 2 Author (`ATT-10360`, `--as agent1`) | `ATT-10360` | Promoted `REQ-FIL-080` (`.1`–`.3`) to `[Verified]` following Gate 3 (`ATT-10420`) PASS, full Stage 4/5 implementation (`SmartphoneGroundContactBalanceEstimator.kt` `311/1,500` LoC, `SmartphoneRunningDynamicsEstimator.kt` `524/1,500`, `SmartphoneRunningDynamicsDsp.kt` `468/1,500`, `AttFusedRunningDynamicsController.kt` `244/1,500`, `AttFusedDeviceHardwareHelper.kt` `544/1,500`, `AttFusedDevice.kt` `660/1,500`, `SpeedAndLocationDevice_ATTFused.kt` `531/1,500`, `DeviceType.java` `321/1,500`; SWE.3 `fusion_ekf.md` `v1.0.29` & `banal_service.md` `v1.0.30`; `0` UI/string/DB edits), `35/35` Tier-1 targeted & contract PASS (incl. `5/5` `@Tst("TST-FIL-080.*")` + paired `#8` Polar H10 `cov=95.0%`, `bias=-0.64%`, `MAE=0.78%`, `r=0.633`, `#47` `50.60%`/`0` leaks, `#55` `0.00%` off-center suppression, `#46` `0` handheld leaks), live `emulator-5554` `:app:installDebug` cold-launch smoke (`APP_PID=3684`, `CRASHES=NONE`), SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10360/`, and `docs/engineering/walkthroughs/ATT-10360_walkthrough.md`. |
| `1.0.209` | 2026-12-10 | Lane 1 Author (`ATT-10433`, `--as agent1`) | `ATT-10433` | Added `[Planned]` `REQ-CON-070` (`.1`–`.4`, linked to `TST-CON-071` and `SYSREQ-TRK-001`, `SYSREQ-TRK-002`, `SYSREQ-DEX-007`, refining `REQ-CON-023`, `REQ-CON-068`, `REQ-CON-069`) for unified shared BLE discovery session & process-wide 4-in-30s scan quota (`BleScanCoordinator`), learned/persisted & alternating `ADDRESS_TYPE_PUBLIC`/`RANDOM` resolution (`BleAddressTypeStore`), and `BluetoothAdapter.ACTION_STATE_CHANGED` `STATE_OFF`/`STATE_ON` paired-search recovery (`BluetoothAdapterStateMonitor`; `N/A - 0 string changes`). |
| `1.0.210` | 2026-12-10 | Lane 1 Author (`ATT-10433`, `--as agent1`) | `ATT-10433` | Gate 3 (`ATT-10440`) Rev 1 alignment on `[Planned]` `REQ-CON-070.1`–`.4`: brought all 4 clauses into strict `ATT-9522` §5.14 `Q1`–`Q4` compliance (single-`SHALL` atomicity, solution-free/process-free phrasing moving LoC/Detekt/ABI/doc-sync strictly to Stage 3 plan), added eligible-target filtering & lazy session-scan resumption post-Polar match (`.1`), API 33–34 non-poisoning guard (`.2`), and `STATE_OFF` BLE-only unwind with ANT+ isolation & no-clobber `STATE_ON` guard (`.3`). |
| `1.0.211` | 2026-12-11 | Lane 1 Author (`ATT-10433`, `--as agent1`) | `ATT-10433` | Promoted `REQ-CON-070` (`.1`–`.4`, symmetric with `TST-CON-071` `v1.0.230`) to `[Verified]` following `100%` targeted unit & contract PASS (`17` suites, `223/223`, `11` `@Tst("TST-CON-071.*")` methods), `:app:detekt` (`0` issues), `0` Kotlin compiler warnings on touched files, `0` new PMD findings, `:app:assembleDebug`, live `emulator-5554` smoke (`APP_PID=7655`, `CRASHES=NONE`), and SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10433/`. |
| `1.0.212` | 2026-12-11 | Lane 1 Author (`ATT-10425`, `--as agent1`) | `ATT-10425` | Added `[Planned]` `REQ-CON-071` (`.1`–`.4`, linked to `TST-CON-072` and `SYSREQ-TRK-001`, `SYSREQ-TRK-002`, refining `REQ-CON-012`, `REQ-CON-070.3`, `REQ-TRK-093.4`, compliant with `REQ-PRO-161` §5.14 `Q1`–`Q4`) for per-GATT `configureServices()` tracking & idempotency, clean teardown on scan-assist replacement / stale connected re-search / Bluetooth `STATE_OFF`–`STATE_ON` without `STATE_DISCONNECTED`, and `BTLERadarDevice` V1/V2/light re-subscription parity (`N/A - 0 string changes`). |
| `1.0.213` | 2026-12-11 | Lane 2 Author (`ATT-10425`, `--as agent1`) | `ATT-10425` | Promoted `REQ-CON-071` (`.1`–`.4`, symmetric with `TST-CON-072` `v1.0.236`) to `[Verified]` following `581/581` Tier-1 targeted & contract PASS across `42` suites (`4` `@Tst("TST-CON-072.*")` methods), `:app:detekt` `0` issues, `0` new PMD violations (`MyBTLEDevice.java` `1,472/1,500`, `BTLERadarDevice.java` `1,495/1,500`, `DeviceManager.java` `1,690/1,708`), `0` new compiler warnings on added code, `:app:assembleDebug` PASS, live `emulator-5554` smoke (`APP_PID=4033`, `CRASHES=NONE`), and SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10425/`. |
| `1.0.214` | 2026-12-11 | Lane 2 Author (`ATT-10423`, `--as agent1`) | `ATT-10423` | Added `[Planned]` `REQ-CON-073` (`.1`–`.4`, linked to `TST-CON-074` and `SYSREQ-TRK-001`, `SYSREQ-TRK-002`, `SYSREQ-DEX-007`, refining `REQ-CON-070.1`, `REQ-CON-069.1`/`.2`, `REQ-CON-054.2`, compliant with `REQ-PRO-161` §5.14 `Q1`–`Q4`) for two-tier UID-wide BLE scan priority (`<= 3` background / `<= 4` interactive), active interactive discovery fence & cancellable deferred auto-start, Polar SDK `connectToDevice()` UID quota accounting & non-amplifying throttle handling, unconditional shared-coordinator routing & compatible-session coalescing, and bounded `5s..30s` platform-rejection background backoff (`N/A - 0 string changes`). |
| `1.0.215` | 2026-12-11 | Lane 2 Author (`ATT-10423`, `--as agent1`) | `ATT-10423` | Gate 3 (`ATT-10450`) Rev 1 alignment on `[Planned]` `REQ-CON-073.1`–`.3`: tightened interactive fence to owner-scoped token lifecycle with post-release background subscriber resumption and probe-preserving deferred scan launch (`.1`), added explicit `StartResult.UNAVAILABLE` quota gating, abort/throw rollback, and event-aware managed offline wait (`.2`), and added pre-quota compatible-session coalescing plus `SCAN_FAILED_OUT_OF_HARDWARE_RESOURCES (5)` rejection coverage (`.3`). |
| `1.0.216` | 2026-12-11 | Lane 2 Author (`ATT-10423`, `--as agent1`) | `ATT-10423` | Promoted `REQ-CON-073` (`.1`–`.4`, symmetric with `TST-CON-074` `v1.0.239`) to `[Verified]` following `229/229` Tier-1 targeted & contract PASS across `14` suites (`6` `@Tst("TST-CON-074.*")` methods), `:app:detekt` `0` issues, `0` new PMD violations (`BleScanCoordinator.kt` `599/600`, `PolarSearchPreScanCoordinator.kt` `416/450`, `PolarOnlineStreamingBridge.kt` `1,497/1,499`, `PolarOfflineGattCoordinator.kt` `1,480/1,485`, `BTSearchForNewDevicesEngine.java` `900/905`; `MyBTLEDevice.java` & `DeviceManager.java` untouched), `:app:assembleDebug` PASS, live `emulator-5554` smoke (`APP_PID=5783`, `CRASHES=NONE`), and SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10423/`. |
| `1.0.217` | 2026-12-11 | Lane 3 Author (`ATT-10112`, `--as agent1`) | `ATT-10112` | Added `[Planned]` `REQ-CON-072` (`.1`–`.5`, linked to `TST-CON-073` and `SYSREQ-TRK-001`, `SYSREQ-TRK-002`, `SYSREQ-TRK-007`, refining `REQ-STB-051.3`) for BLE GATT shutdown drain & safe close, stale GATT callback / HR staleness / BLE discovery hardening, ANT+ idempotent `DEAD` single-broadcast & synchronized PCC shutdown, `DeviceManager` shutdown/location/queue/instance hardening, and `RadarLightController` non-active isolation & `CancellationException` propagation (`N/A - 0 string changes`). |
| `1.0.218` | 2026-12-11 | Lane 3 Author (`ATT-10112`, `--as agent1`) | `ATT-10112` | Promoted `REQ-CON-072` (`.1`–`.5`, symmetric with `TST-CON-073` `v1.0.242`) to `[Verified]` following Gate 3 (`ATT-10449`) PASS, Stage 4 implementation (`BleGattTeardownCoordinator.kt` `135/140`, `MyBTLEDevice.java` `1,482/1,495`, `BTLEHeartRateDevice.java` `615/615`, `BTSearchForNewDevicesEngine.java` `919/1,500`, `MyANTDevice.java` `491/495`, `MyRemoteDevice.java` `204/205`, `PolarOnlineStreamingBridge.kt` `1,497/1,500`, `DeviceManager.java` `1,681/1,705`, `BANALService.java` `1,314/1,320`, `DeviceSearchPeriodicRetryCoordinator.kt` `316/320`, `RadarLightController.kt` `1,083/1,086`; SWE.3 `my_btle_device.md` & `banal_service.md` `v1.0.34`; SYS.2 `v2.0.16`), `688/688` Tier-1 targeted & contract PASS across `53` suites (`9` `@Tst("TST-CON-073.*")` methods), `:app:pmdMain` (`0` new), `:app:detekt` (`0` new), `:app:assembleDebug` PASS, live `emulator-5554` smoke (`APP_PID=6357`, `CRASHES=NONE`), and SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10112/`. |
| `1.0.219` | 2026-12-11 | Lane 2 Author (`ATT-10422`, `--as agent1`) | `ATT-10422` | Added `[Planned]` `REQ-CON-074` (`.1`–`.4`, linked to `TST-CON-075` and `SYSREQ-TRK-001`, `SYSREQ-TRK-002`, refining `REQ-CON-012`, `REQ-CON-051`, `REQ-CON-071`, `REQ-SET-123`, compliant with `REQ-PRO-161` §5.14 `Q1`–`Q4`) for paired BLE target GATT service & measurement characteristic validation prior to Battery/sensor/lastActive activation, synchronous mismatched-GATT teardown + late-disconnect suppression, deferred `mHasConnectedInSession`/`notifyStopSearching(true)` post-validation, and multi-service/legacy/V1–V2 Radar compatibility (`N/A - 0 string changes`). |
| `1.0.220` | 2026-12-11 | Lane 1 Author (`ATT-10422`, `--as agent1`) | `ATT-10422` | Promoted `REQ-CON-074` (`.1`–`.4`, symmetric with `TST-CON-075` `v1.0.245`) to `[Verified]` following Gate 3 (`ATT-10451`) PASS, Stage 4 implementation rebased onto `sprint/2026-12-11_02_Spät` (`BleGattServiceValidator.kt` `83/120` LoC, `MyBTLEDevice.java` `1,432/1,500` LoC; `BTLERadarDevice.java` `1,495/1,500` & `DeviceManager.java` `1,681/1,705` untouched; SWE.3 `my_btle_device.md` `v1.0.35`, `sysreq_live_tracking.md` & `system_software_traceability.md` `v2.0.18`), `:app:detekt` `0` findings, `:app:pmdMain` `60 <= 62` baseline (`0` new PMD violations), Tier-1 `793/793` Android PASS across `71` suites + `25/25` Python PASS (`133/133` across 6 targeted BLE suites, `4` `@Tst("TST-CON-075.*")` methods), live `emulator-5554` smoke (`APP_PID=9958`, `CRASHES=NONE`), and SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10422/`. |
| `1.0.221` | 2026-12-12 | Lane 1 Author (`ATT-10463`, `--as agent1`) | `ATT-10463` | Added `[Planned]` `REQ-FIL-081` (`.1`–`.4`, linked to `TST-FIL-081` and `SYSREQ-TRK-003`, `SYSREQ-TRK-004`, `SYSREQ-TRK-010`, refining `REQ-FIL-074.1`, `REQ-FIL-028.3`, `REQ-FIL-071.1`) for `ATT Fused` stationary GNSS-outage ZUPT (`<= 4.0 s` freshness timeout), uncorroborated `10.0 s` stale-GNSS & wheel-guarded decay ZUPT, wheel-tunnel & active-locomotion preservation, `OfflineTelemetryReplayHarness` parity, and `REQ-FIL-064.2` lock discipline (`N/A - 0 string changes`). |
| `1.0.222` | 2026-12-12 | Lane 1 Author (`ATT-10463`, `--as agent1`) | `ATT-10463` | Gate 3 (`ATT-10465`) Rev 1 alignment on `[Planned]` `REQ-FIL-081.2`: guarded inactivity-decay ZUPT on active foot/IMU locomotion corroboration in addition to wheel motion (`> 15 s` active-running underpass immunity), mandated sustained post-decay horizontal position freeze, and mandated zero-speed re-publication if a rejected coarse fix temporarily lifts speed during an outage (`N/A - 0 string changes`). |
| `1.0.223` | 2026-12-12 | Lane 1 Author (`ATT-10463`, `--as agent1`) | `ATT-10463` | Promoted `REQ-FIL-081` (`.1`–`.4`, symmetric with `TST-FIL-081` `v1.0.248`) to `[Verified]` following Gate 3 (`ATT-10465`) PASS, Stage 4/5 implementation (`KinematicDistanceIntegrator.kt` `223/235`, `AttFusedHorizontalController.kt` `873/875` using fresh non-sticky footstrike/step corroboration, `OfflineTelemetryReplayHarness.kt` `1,358/1,375`, `AttFusedDevice.kt` `660` untouched; SWE.3 `fusion_ekf.md` `v1.0.32`), `49/49` Tier-1 targeted & contract PASS across `6` suites (`4/4` `@Tst("TST-FIL-081.*")`), real `2026-12-11_164256` 3-outage distance collapse `2,066.9 m -> 6.2 m` (`Outage 2 = 0.0 m`, `Outage 3 = 0.0 m`, workout total `4,316.3 m` vs `4,610.9 m` polyline), `#47` (`5,340.6 m`, `0` jumps) & `#31` (`1,950.2 m`, `maxJ=7.54 m`), `:app:detekt` `0` findings, live `emulator-5554` smoke (`APP_PID=7747`, `CRASHES=NONE`), and `docs/engineering/walkthroughs/ATT-10463_walkthrough.md`. |
| `1.0.224` | 2026-12-12 | Lane 1 Author (`ATT-10463`, `--as agent1`) | `ATT-10463` | Stage 6 Bounce 1/5 heal (symmetric with `TST-FIL-081` `v1.0.249` & `fusion_ekf.md` `v1.0.33`): aligned `REQ-FIL-081.2`/`.3` with fresh hardware step rate and `<= 4 Hz` (`250 ms`) throttled accelerometer running footstrikes (explicitly excluding sticky `SmartphoneImuCadenceEstimator.latestCadence`), added lazy short-circuiting `KinematicDistanceIntegrator.shouldForceOutageZupt(..., () -> Boolean)` + `OUTAGE_LOCOMOTION_POLL_INTERVAL_MS = 250L` (`223/235` LoC), moved throttled `hasActiveLocomotionCorroboration()` into `AttFusedCarriageCoordinator.kt` (`457/1,500` LoC, shrinking `AttFusedHorizontalController.kt` to `869/875` LoC) with symmetric `OfflineTelemetryReplayHarness.kt` (`1,367/1,375` LoC) throttling eliminating 50-Hz ACF overhead, and reconciled post-rebase master index & SYS.2/traceability versions (`N/A - 0 string changes`). |
| `1.0.225` | 2026-12-12 | Lane 2 Author (`ATT-8194`, `--as agent1`) | `ATT-8194` | Added `[Planned]` `REQ-TRK-103` (`.1`–`.3`, linked to `TST-TRK-103`) for live Cockpit Running Dynamics field picker `Bar` discovery, bidirectional center-zero `GROUND_CONTACT_BALANCE` symmetry gauge (`50.0%` center, `> 51.5%` Amber / `> 52.5%` Red), 5-tier physiological form bars (`VO`, `GCT`, `VR`) & `DYNAMIC_ZONE` sparklines with centralized Light/Dark/AMOLED `TTColor` tokens and 9-locale parity. |
| `1.0.226` | 2026-12-12 | Lane 2 Author (`ATT-8194`, `--as agent1`) | `ATT-8194` | Promoted `REQ-TRK-103` (`.1`–`.3`, symmetric with `TST-TRK-103` `v1.0.251`) to `[Verified]` after `128/128 PASS` across 11 targeted suites (`RunningDynamicsCockpitUiTest` `4/4`, `TrackingViewsDatabaseManagerTest` `34/34`, `SensorCategoryAndSelectorContractTest` `4/4`, `TranslationParityTest` `12/12`, `ThemeColorCentralizationAuditTest` `6/6`, `ArchitectureConformanceContractTest` `15/15`), `Rule 8.5` visual audits across Light/Dark/AMOLED & `en`/`de`/`pl` `360.dp @ 1.3x`, and crash-free `emulator-5554` verification. |
| `1.0.227` | 2026-12-12 | Lane 2 Author (`ATT-10474`, `--as agent1`) | `ATT-10474` | Added `[Planned]` `REQ-CON-075` (`.1`–`.4`, linked to `TST-CON-076` and `SYSREQ-TRK-001`, `SYSREQ-TRK-002`) for Main-Looper remote search dispatch after off-Main `getName()` warmup, shutdown/unpair stale-claim race guard, defense-in-depth non-Looper Main-Looper bounce in `MyANTDevice.startSearching()`, and preserved `REQ-SET-147.1` off-Main SQLite & LoC/PMD invariants (`N/A - 0 string changes`). |
| `1.0.228` | 2026-12-12 | Lane 1 Author (`ATT-10474`, `--as agent1`) | `ATT-10474` | Promoted `REQ-CON-075` (`.1`–`.4`, symmetric with `TST-CON-076` `v1.0.253`) to `[Verified]` following Gate 3 (`ATT-10475`) PASS, Stage 4/5 implementation (`DeviceManager.java` `1,688/1,708` LoC, `MyANTDevice.java` `494/495` LoC, SWE.3 `banal_service.md` `v1.0.36`), `82/82` Tier-1 targeted & contract PASS across `12` suites (`4/4` `@Tst("TST-CON-076.*")`), `:app:pmdMain` (`60 <= 62` baseline, `0` new), `verify_requirement_governance.py` exit `0`, `docs/engineering/walkthroughs/ATT-10474_walkthrough.md`, and SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10474/`. |
| `1.0.229` | 2026-12-12 | Lane 1 Author (`ATT-10462`, `--as agent1`) | `ATT-10462` | Added `[Planned]` `REQ-FIL-082` (`.1`–`.4`, linked to `TST-FIL-082` and `SYSREQ-TRK-003`, `SYSREQ-TRK-010`, refining `REQ-FIL-008`) for pure-Kotlin zero-allocation impact-gated 50-Hz 3D gyro quaternion integration (`8.6..11.1 m/s²`, tilt-only `kp = 0.04 rad/s`, stillness-gated stationary 3-axis gyro bias calibration), holonomy-free swing-twist world yaw-rate extraction across all `PhoneCarriageMode`s, deterministic `ROTVEC` fallback on missing/stale `ACC`/`GYRO`, and `164256`/`#31`/`#47` corpus parity (`N/A - 0 string changes`). |
| `1.0.230` | 2026-12-12 | Lane 1 Author (`ATT-10462`, `--as agent1`) | `ATT-10462` | Gate 3 (`ATT-10467`) Rev 1 alignment on `[Planned]` `REQ-FIL-082.2`/`.3` (symmetric with `TST-FIL-082` `v1.0.253`): upgraded yaw extraction to dual-chart swing-twist with wide deep-hemisphere hysteresis (`CHART_HYSTERESIS_VZ = 0.707`, `45°/135°`, eliminating near-south-pole blowup), added internal `lastGyroTimestampMs` `> 500 ms` gap reset for `quietDurationSec`/`hasPrevRawGyro`, and mandated deterministic `ACC`-first post-pause tilt re-initialization (`awaitAccAfterResume`) preserving calibrated bias (`N/A - 0 string changes`). |
| `1.0.231` | 2026-12-12 | Lane 1 Author (`ATT-10462`, `--as agent1`) | `ATT-10462` | Promoted `REQ-FIL-082` (`.1`–`.4`, symmetric with `TST-FIL-082` `v1.0.254`) to `[Verified]` following Gate 3 (`ATT-10467`) PASS, Stage 4/5 implementation (`ImpactGatedAttitudeEstimator.kt` `275/1,500` LoC, `AttFusedHorizontalController.kt` `875/875` LoC, `OfflineTelemetryReplayHarness.kt` `1,374/1,375` LoC; SWE.3 `fusion_ekf.md` `v1.0.34`, `architecture.md` `v1.0.105`, SYS.2 `v2.0.24`/`v2.0.26`), `95/95` Tier-1 targeted & contract PASS, AC #1 `2026-12-11_164256`, AC #2 `< 2.0°`, AC #4 `#47`/`#31`/`180637`, live `emulator-5554` smoke, and `ATT-10462_walkthrough.md`. |
| `1.0.232` | 2026-12-12 | Lane 1 Author (`ATT-10462`, `--as agent1`) | `ATT-10462` | Stage 6 Bounce 1/5 heal (symmetric with `TST-FIL-082` `v1.0.255` & `fusion_ekf.md` `v1.0.35`): centralized high-swing damping threshold/tau into shared `ImpactGatedAttitudeEstimator.resolveSwingDampingTauSec(mode)` (`290/1,500` LoC, `HIGH_SWING_GYRO_NOISE_SCALE_THRESHOLD = 25.0`, `HIGH_SWING_DAMPING_TAU_SEC = 0.50 s`, used by both `AttFusedHorizontalController` `875/875` & `OfflineTelemetryReplayHarness` `1,374/1,375`), accurately documented `BIKE_FRONT_POCKET` (~0.5 s transient turn lag, zero steady-state bias) alongside `RUN_HANDHELD` and `RUN_BICEP_ARM` in `REQ-FIL-082.2`, replaced the vacuous pocket-shift test in `AttFusedDeviceTest` with strict positive+negative unlock verification, and rebased cleanly onto `sprint/2026-12-12_01_Früh` preserving `ATT-8194` (`N/A - 0 string changes`). |
| `1.0.233` | 2026-12-12 | Lane 2 Author (`ATT-10461`, `--as agent1`) | `ATT-10461` | Rolled over `REQ-FIL-083` into new continuation shard `req_tracking_cockpit_part4.md` (preserving `part3 <= 3,961/4,000` lines) and cross-referenced `REQ-FIL-083` confirmed pocket walking PDR locomotion corroboration in `REQ-FIL-081.2`/`.3` while keeping `STATIONARY` Outage 2 `< 5.0 m` strictly unchanged. |
| `1.0.234` | 2026-12-13 | Lane 3 Author (`ATT-10469`, `--as agent1`) | `ATT-10469` | Amended `REQ-FIL-059` (`[Planned]`, aligned `.1`–`.5` with `REQ-PRO-161` `Q1`–`Q4` and added `REQ-FIL-059.6`–`.7`, symmetric with `TST-FIL-059.7`) for footstrike-latch dwell (`3 s` / `5 s` overriding `BIKE`) & cycling-conflict protection, `isActiveRunMotion()` `BIKE`-context guard, and `>= 30 s` sub-ceiling corroborated `RUN -> BIKE` recovery preserving `RUN -> CAR` coasting & `2026-12-11_164256` detection (`N/A - 0 string changes`). |
| `1.0.235` | 2026-12-13 | Lane 3 Author (`ATT-10469`, `--as agent1`) | `ATT-10469` | Gate 3 (`ATT-10530`) Rev 1 hardening on `[Planned]` `REQ-FIL-059.6`–`.7`: mandated first-tick arming without crediting prior `<= 5_000L` ms callback/Doze gap `dt` on both footstrike-latch and `RUN -> BIKE` recovery dwell timers, `!isUserSportLocked` guard on footstrike `RUN` latch, and explicit hold-without-advancing of recovery dwell across cycling-conflicted footstrike blips (`N/A - 0 string changes`). |
| `1.0.236` | 2026-12-13 | Lane 3 Author (`ATT-10469`, `--as agent1`) | `ATT-10469` | Promoted `REQ-FIL-059` (`.1`–`.7`, symmetric with `TST-FIL-059` `v1.0.261`) to `[Verified]` following Gate 3 (`ATT-10530`) PASS, Stage 4/5 implementation (`VehicleDrivingDetector.kt` `687/690` LoC, `PhoneCarriageClassifier.kt` untouched, SWE.3 `fusion_ekf.md` `v1.0.39`), `87/87` Tier-1 targeted & contract PASS across `7` suites (`3/3` `@Tst("TST-FIL-059.7")` methods incl. real `2026-12-12_083338` `STATE`-stripped `0` events & `2026-12-11_164256` `1` event), `:app:detekt` `0` issues, `docs/engineering/walkthroughs/ATT-10469_walkthrough.md`, and SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10469/`. |
| `1.0.237` | 2026-12-15 | Lane 1 Author (`ATT-10550`, `--as agent1`) | `ATT-10550` | Refined `REQ-TRK-089` & `REQ-TRK-098` (`[Planned]`, Stage 2): added logarithmic distance mapping (`d0 = 25 m`), `0 m` top-edge front-bumper anchor (`y = 0`), `~250 ms` ghost pass-out exit strictly for `<= 18 m` departures, ~25–30% smaller top-down markers (`34×54`..`44×84 dp`, `14–16 sp`) & ~15–20% tighter `COMPACT_BADGE` (`76×34`..`94×42 dp`, `15–17 sp`), and `0.78× -> 1.02×` perspective scaling (`N/A - 0 string changes`). |
| `1.0.238` | 2026-12-15 | Lane 1 Author (`ATT-10550`, `--as agent1`) | `ATT-10550` | Promoted `REQ-TRK-089` & `REQ-TRK-098` to `[Verified]` (`102/102` Tier-1 targeted & contract PASS across `6` suites: `RadarEdgeOverlayTest 55/55`, `RadarTopDownVehicleMarkerTest 11/11`, `RadarLightQuickSwitchSheetTest 13/13`, `TrackingTabsRadarSmartOverlayUiTest 4/4`, `TrackingTabsFallbackAndPurityUiTest 3/3`, `ArchitectureConformanceContractTest 16/16`; `RadarEdgeOverlay.kt 1,210/1,500`, `RadarOverlayMath.kt 444/1,500`, `RadarOverlaySessionState.kt 315/1,500`, `RadarTopDownVehicleMarker.kt 721/1,500`; live `emulator-5554` `APP_PID=12315` `CRASH_LINES=0`; `Rule 8.5` 4 PNGs inspected via `read_file`; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10550/`). |
| `1.0.239` | 2026-12-16 | Lane 3 Author (`ATT-10444`, `--as agent1`) | `ATT-10444` | Restructured all `119` requirements in `req_tracking_cockpit_part3.md` into `6` capability sections plus terminal `Section 7` Traceability Archive (`Q1`–`Q5` compliant, zero broken `@Req`/`TST-*`/`SYSREQ-*` links, `<= 4,000` lines). |
| `1.0.240` | 2026-12-16 | Lane 2 Author (`ATT-10607`, `--as agent1`) | `ATT-10607` | Refined `REQ-TRK-089.1` & `REQ-TRK-098.2` (`[Planned]`, Stage 2): coupled Smart Overlay marker sizing to log-curve derivative magnification $u(d)$ (`TOP_DOWN_VEHICLES` silhouette `0.30×..1.10×` with decoupled legible distance badge `0.72×..1.00×` seated snugly without inflated vertical gap; `COMPACT_BADGE` `0.72×..1.05×`; smooth `<= 18 m` pass-out exit to `1.10×`/`1.00×`/`1.05×` with `0.12` overhang clearance; `N/A - 0 string changes`). |
| `1.0.241` | 2026-12-17 | Lane 2 Author (`ATT-10607`, `--as agent1`) | `ATT-10607` | Promoted `REQ-TRK-089` & `REQ-TRK-098` to `[Verified]` (`74/74` Tier-1 targeted PASS across `3` suites: `RadarEdgeOverlayTest 56/56`, `RadarTopDownVehicleMarkerTest 13/13`, `TrackingTabsRadarSmartOverlayUiTest 5/5`; `RadarOverlayMath.kt 601/1,500`, `RadarTopDownVehicleMarker.kt 776/1,500`, `RadarEdgeOverlay.kt 1,259/1,500`; `:app:detekt` `0` issues; live `emulator-5554` `APP_PID=9104` `CRASH_LINES=0`; `Rule 8.5` 3 optimized PNGs inspected via `read_file`; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10607/`; `N/A - 0 string changes`). |
| `1.0.242` | 2026-12-17 | Lane 2 Author (`ATT-10606`, `--as agent1`) | `ATT-10606` | Added `[Planned]` `REQ-CON-077` (`.1`–`.5`, linked to `TST-CON-078` and `SYSREQ-TRK-002`, `SYSREQ-TRK-006`, `SYSREQ-TRK-007`) for RearVue 820 BLE `0x04` hardware threat-flash RMW & write-kind isolation, per-category DataStore policy (`inOff=false`, `inAuto=false`, `inFixed=true`), `onWorkoutPaused()` debounce flush preserving `SmartRadarLightEngine` traffic escalation, `EditDeviceDialog` Automatik info card & capability-gated switches, `RadarLightModeGrid` `"Nacht-Blinken"` wrap fix, and 9-locale `strings_radar.xml` parity. |
| `1.0.243` | 2026-12-17 | Lane 1 Author (`ATT-10606`, `--as agent1`) | `ATT-10606` | Promoted `REQ-CON-077` (`.1`–`.5`, symmetric with `TST-CON-078` `v1.0.32`, grounded `RearVueSystemSettingsSession.kt`) to `[Verified]` following Gate 3 (`ATT-10645`) PASS, `184/184` Tier-1 targeted PASS across `9` Android/Compose/localization/contract suites (`6/6` `@Tst("TST-CON-078.*")`, `TranslationParityTest 12/12` with code-grounded `SmartRadarLightEngine` Automatik strings across all 9 locales), `13/13` `tools/test_ble_radar_simulator.py` PASS, `Rule 8.5` inspection of 3 optimized DE Light/Dark/AMOLED PNGs via `read_file`, live `emulator-5554` smoke verification, and SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10606/`. |
| `1.0.244` | 2026-12-17 | Lane 2 Author (`ATT-10649`, `--as agent1`) | `ATT-10649` | Refined `REQ-TRK-089.1` & `REQ-TRK-098.2` (`[Planned]`, Stage 2): increased `TOP_DOWN_VEHICLES` silhouette log-derivative scaling from `0.30×..1.10×` to `0.45×..1.30×`, removed visual distance text badge below top-down car (retaining accessibility `contentDescription` and `COMPACT_BADGE` distance pill `0.72×..1.05×`), and bumped pass-out overhang clearance from `0.12` to `0.32` for zero clipping at `1.30×` (`N/A - 0 string changes`). |
| `1.0.245` | 2026-12-17 | Lane 2 Author (`ATT-10649`, `--as agent1`) | `ATT-10649` | Promoted `REQ-TRK-089` & `REQ-TRK-098` to `[Verified]` (`74/74` Tier-1 targeted PASS across `3` suites: `RadarEdgeOverlayTest 56/56`, `RadarTopDownVehicleMarkerTest 13/13`, `TrackingTabsRadarSmartOverlayUiTest 5/5`; `RadarOverlayMath.kt 573/1,500`, `RadarTopDownVehicleMarker.kt 681/1,500`, `RadarEdgeOverlay.kt 1,259/1,500`; live `emulator-5554` `APP_PID=9465` `CRASH_LINES=0`; `Rule 8.5` 3 optimized PNGs inspected via `read_file`; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10649/`; `N/A - 0 string changes`). |
| `1.0.246` | 2026-12-17 | Lane 3 Author (`ATT-10627`, `--as agent1`) | `ATT-10627` | Amended `REQ-FIL-079` (`.1`, `.2`, `[Planned]`, symmetric with `TST-FIL-079` `v1.0.271`, `REQ-PRO-161` `Q1`–`Q5` compliant with Chesterton's Fence): harmonized Smartphone and Polar H10 GCT onto `8.0 Hz` Cavagna positive-impulse flight-time physics (keeping GCTB stance boundary tracking decoupled) and added `+7.0%` carriage-rigidity pelvis-to-sternum VO calibration with smooth `C^0` transition to elastic whip damping (`N/A - 0 string changes`). |
| `1.0.247` | 2026-12-17 | Lane 3 Author (`ATT-10627`, `--as agent1`) | `ATT-10627` | Amended `REQ-FIL-079` (`.1`, `.2`, `[Planned]`, symmetric with `TST-FIL-079` `v1.0.271`, `REQ-PRO-161` `Q1`–`Q5` compliant with Chesterton's Fence): harmonized Smartphone and Polar H10 GCT onto `8.0 Hz` Cavagna positive-impulse flight-time physics (keeping GCTB stance boundary tracking decoupled) and added `+7.0%` carriage-rigidity pelvis-to-sternum VO calibration with smooth `C^0` transition to elastic whip damping (`N/A - 0 string changes`). |
| `1.0.248` | 2026-12-17 | Lane 3 Author (`ATT-10627`, `--as agent1`) | `ATT-10627` | Promoted `REQ-FIL-079` (`.1`–`.3`, symmetric with `TST-FIL-079` `v1.0.272`) to `[Verified]` after Gate 3 (`ATT-10670`) PASS, Stage 4/5 implementation (`SmartphoneRunningDynamicsDsp.kt` `562/1,500`, `SmartphoneRunningDynamicsEstimator.kt` `547/1,500`, `PolarH10RunningDynamicsEstimator.kt` `680/1,500`), `37/37` targeted unit & 6-session corpus replay PASS (`2026-12-16_182445`: `gctR=0.910`, `gctMae=6.64 ms`, `gctBias=+4.25 ms`, `voBias=-0.066 cm`, `voMae=0.382 cm`, `voR=0.899`, `0` leaks; held-out `2026-12-14`: `gctR=0.960`, `voBias=-0.025 cm`, `voR=0.941`; `#8`: `gctR=0.909`, `voBias=+0.528 cm`, `voR=0.829`), `:app:detekt` (`0`), SWE.3 `fusion_ekf.md` (`v1.0.54`), Stage 5 walkthrough (`docs/engineering/walkthroughs/ATT-10627_walkthrough.md`), and SHA-256 bundle (`docs/engineering/test_evidence/tickets/ATT-10627/`; `N/A - 0 string changes`). |
| `1.0.249` | 2026-12-18 | Lane 3 Author (`ATT-10690`, `--as agent1`) | `ATT-10690` | Added `[Planned]` `REQ-CON-078` (`.1`–`.4`, linked to `TST-CON-079` and `SYSREQ-TRK-001`, `SYSREQ-TRK-002`, compliant with `REQ-PRO-161` `Q1`–`Q5`) for BLE Cycling Power (`0x1818`/`0x2A63`) `6 s` stale instantaneous telemetry clearing (preserving `0 W` coasting and cumulative distance accumulators), two-stage `12 s` silent-connection CCCD recovery + clean reconnect, `1x` failed CCCD write retry, and teardown/pause callback cleanup (`N/A - 0 string changes`). |
| `1.0.250` | 2026-12-18 | Lane 3 Author (`ATT-10690`, `--as agent1`) | `ATT-10690` | Promoted `REQ-CON-078` (`.1`–`.4`, symmetric with `TST-CON-079` `v1.0.42`) to `[Verified]` following Gate 3 (`ATT-10695`) PASS, Stage 4/5 implementation (`BlePowerStreamWatchdog.kt` `173/180` LoC, `BTLEBikePowerDevice.java` `561/580` LoC, SWE.3 `my_btle_device.md` `v1.0.43`, SYS.2 `v2.0.59`/`v2.0.65`), `127/127` Tier-1 targeted & contract PASS across `10` suites (`5/5` `@Tst("TST-CON-079.*")`), `:app:detekt` (`0`), `:app:pmdMain` (`0` new), `:app:assemblePlayDebug` PASS, `docs/engineering/walkthroughs/ATT-10690_walkthrough.md`, and SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10690/` (`N/A - 0 string changes`). |
