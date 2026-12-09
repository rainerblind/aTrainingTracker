# Living Requirements: Tracking & Live Sensor Cockpit (Part 2 of 3)

**Document ID**: `DOC-REQ-TRK-P2`  
**Version**: 1.0.122  
**Status**: Reviewed  
**Approver**: Rainer Blind (PO)  
**Last-Approved-Baseline**: 2026-KW49 @ 01b17236  
**Working-Tip-State**: Reviewed (delta since 01b17236)  

**Domain**: `tracking_cockpit_part2`  
**Prefixes**: `CON`, `FIL`, `FUSION`, `SEN`, `TRK`, `WEA`  
**Scope**: Live sensor telemetry, Bluetooth/ANT+ connectivity, filtering, GPS/tracking lifecycle.  
**Total Requirements**: 50

---

### REQ-CON-028: BLE Cycling Radar Protocol Driver, Serialized GATT Queue, Scalar Telemetry & Bike Equipment Integration [Verified]
- **Tests**: `TST-CON-028`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-002`, `SYSREQ-TRK-006`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `DeviceType.java`, `SensorType.java`, `ActivityType.java`, `BluetoothConstants.java`, `MyBTLEDevice.java`, `BTSearchForNewDevicesEngine.java`, `BTLERadarDevice.java`, `RadarStateRepository.kt`, `RadarWindowAggregator.kt`, `EquipmentSensorOrdering.kt`, `strings_radar.xml`
- **Rationale**: Cyclists operating in traffic require real-time rearward situational awareness. To integrate Garmin Varia cycling radar units (RearVue 820, RTL515, RCT715) into *aTrainingTracker*, BANALService requires a dedicated `DeviceType.BIKE_RADAR` and `BTLERadarDevice` protocol driver. Because radars interleave threat packets with heartbeat/sector frames on characteristic `6a4e3203` and require sequential CCCD configuration, `MyBTLEDevice` requires a serialized GATT operation queue. High-frequency (4–8 Hz) multi-target streams must feed reactive UI via `RadarStateRepository` (`StateFlow<RadarState>`) with a 3.5s fail-safe disconnect watchdog, while Cockpit and `TrackerService` require 1 Hz scalar metrics (`RADAR_THREAT_COUNT`, `RADAR_CLOSEST_DISTANCE_m`, `RADAR_APPROACH_SPEED_mps`, `RADAR_VEHICLE_COUNT`) via a 1,000 ms rolling window aggregator with zero SQLite schema migrations and full 9-language localization parity (ATT-5083, ATT-6700, ATT-6701, ATT-7543, Parent Epic ATT-1286, extending `REQ-CON-002`, `REQ-CON-014`, and `REQ-CON-020`):
1. *DeviceType.BIKE_RADAR & Equipment Matrix (`REQ-CON-028.1`)*:
• The system SHALL define `DeviceType.BIKE_RADAR` associated with `BSportType.BIKE` and main sensor `SensorType.RADAR_THREAT_COUNT`.
• `DevicesDatabaseManager.isBikeSensor()` SHALL classify `BIKE_RADAR` as a bike sensor, automatically integrating it into `EquipmentSensorMatrixScreen` and bike equipment profiles.
2. *Serialized GATT Operation Queue in MyBTLEDevice (`REQ-CON-028.2`)*:
• `MyBTLEDevice` SHALL serialize GATT operations (CCCD descriptor writes, characteristic reads, and control-point writes) via a thread-safe FIFO queue.
• The system SHALL route all characteristic reads (including initial and periodic battery reads) through `mGattQueue` via `enqueueReadCharacteristic`, ensuring zero concurrent unqueued GATT operations.
• The system SHALL advance to the next queued GATT operation only upon receiving `onDescriptorWrite`, `onCharacteristicRead`, or `onCharacteristicWrite` callback confirmation, preventing dropped commands during multi-characteristic setup and eliminating split-brain queue races between `onCharacteristicRead` and inflight writes.
3. *Resilient BLE Radar Peripheral Discovery (`REQ-CON-028.3`)*:
• `BTSearchForNewDevicesEngine` SHALL match Garmin Varia Radar service `6a4e3200-667b-11e3-949a-0800200c9a66` and 16-bit Member Service UUID `0xFE1F` (`0000fe1f-0000-1000-8000-00805f9b34fb`) across primary advertisement UUIDs, scan response records, and post-connect service discovery.
• In `buildScanFilters(DeviceType.BIKE_RADAR)`, the discovery engine SHALL include scan filters matching both 128-bit `UUID_SERVICE_RADAR` and 16-bit `UUID_SERVICE_GARMIN_MEMBER` (service UUID and service data).
• In `onServicesDiscovered`, the discovery engine SHALL follow the unified peripheral flow by enqueuing Device Information and Battery Level metadata characteristics first, and validating the presence of `UUID_SERVICE_RADAR` in `readNextCharacteristic(address)` upon queue completion before invoking `newDeviceFound(address)`.
• Dead scan-record matching helpers (`matchesScanRecord`) SHALL be eliminated in compliance with dead-code prevention rules.
4. *BTLERadarDevice V1 Threat Decoding, GATT Lifecycle & Reactive Repository (`REQ-CON-028.4`)*:
• `BTLERadarDevice` SHALL transition `RadarStateRepository` to `RadarConnectionState.CONNECTING` when `startSearching()` is invoked.
• `BTLERadarDevice` SHALL transition `RadarStateRepository` to `RadarConnectionState.CONNECTED` (with empty targets and armed 3.5s watchdog) once radar service and characteristic CCCD subscription are configured in `configureServices(BluetoothGatt)`.
• `BTLERadarDevice` SHALL subscribe to V1 characteristic `6a4e3203-667b-11e3-949a-0800200c9a66`, inspect header `byte[0]` supporting sequence framing `(payload[0] & 0x0F) == 0x02` (cycling `0x02..0xF2`) and legacy `0x00`.
• 1-byte V1 heartbeats (`len == 1 && (payload[0] & 0x0F) == 0x02`) and 6-byte sector amplitude diagnostic frames (`len == 6 && payload[0] == 0x06`) SHALL be recognized as valid link-alive packets that reset the 3.5s watchdog, prune stale tracks (`STALE_MS = 2000L`), and publish `RadarConnectionState.CONNECTED`.
• Threat frames (`len >= 4 && (len - 1) % 3 == 0 && ((payload[0] & 0x0F) == 0x02 || payload[0] == 0x00)`) SHALL decode `1 + 3*N` bytes into triplets `[vid, dist, flag]`, discarding invalid tracks with `vid < 0x80`, `vid == 0xFD`, or `dist == 0xFF`. Valid tracks (`trackId = vid & 0x7F`, `rangeMeters = dist & 0xFF`) SHALL be maintained in a stateful track history with ageing (`STALE_MS = 2000L`) to derive closing speed (`approachSpeedMps`) from range deltas over time ($\Delta d / \Delta t$) and classify `ThreatLevel` (`FAST_APPROACHING` for closing speed $\ge 15.0\text{ m/s}$ or legacy threat bits, `APPROACHING` for closing speed $> 0.0\text{ m/s}$).
• Target updates SHALL be published to `RadarStateRepository` (`StateFlow<RadarState>`) at 4–8 Hz.
• A 3.5s watchdog timer SHALL transition `RadarState` to `DISCONNECTED_ERROR` if no valid packets arrive or GATT disconnects.
• Upon GATT disconnection (`disconnectFromGatt()`), `RadarStateRepository` SHALL transition to `RadarConnectionState.DISCONNECTED` with empty targets; late-arriving queued measurement runnables on `mHandler` SHALL be dropped under `mGattLock` when `gatt != mBluetoothGatt` or `mState != State.CONNECTED_WITH_SERVICE`, strictly preventing post-disconnect stale target revival and false reconnection (ATT-7579).
5. *Scalar 1 Hz Latch Aggregator, Vehicle Counter & Zero-Migration Persistence (`REQ-CON-028.5`)*:
• The system SHALL expose scalar metrics `RADAR_THREAT_COUNT`, `RADAR_CLOSEST_DISTANCE_m`, `RADAR_APPROACH_SPEED_mps`, and `RADAR_VEHICLE_COUNT` in `SensorType.java`.
• `RadarWindowAggregator` SHALL maintain a 1,000 ms rolling latch window using timestamped target observations, retaining peak threat count, max approach speed, minimum closest distance, and minimum passing clearance across the last 1,000 ms so sub-second vehicle passes are preserved for 1 Hz `TrackerService` database sampling.
• When no active approaching targets exist in the 1,000 ms window (clear road), the aggregator SHALL return `null` for closest distance and passing distance, `0` for threat count, and `0.0` for approach speed; `BTLERadarDevice` SHALL forward `null` to `mClosestDistanceSensor` and `mPassingDistanceSensor` so live cockpit tiles return to `--` and database records do not persist stale distances across clear road segments.
• Upon receiving `BANALService.RESET_ACCUMULATORS_INTENT`, `BTLERadarDevice.onAccumulatorsReset()` SHALL invoke `mWindowAggregator.resetSession()` and publish `0` to `mVehicleCountSensor` and `mLargeVehicleCountSensor`.
• The system SHALL track cumulative passing vehicles using target-ID lifecycle and closing-range hysteresis.
• Database persistence in `WorkoutSamplesDatabaseManager` and `WorkoutSummariesDatabaseManager` SHALL require zero SQLite schema migrations (`DB_VERSION` unchanged).
6. *9-Language Localization Parity (`REQ-CON-028.6`)*:
• String resources for `DeviceType.BIKE_RADAR` and all radar scalar `SensorType`s SHALL be provided in `strings_radar.xml` across all 9 canonical languages (`values`, `values-de`, `values-es`, `values-fr`, `values-it`, `values-ja`, `values-nl`, `values-pl`, `values-pt`).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new requirement `REQ-CON-028`, extending `REQ-CON-002` (*Bluetooth LE Sensor Support*), `REQ-CON-014` (*GATT Packet Resilience*), and `REQ-CON-020` (*GATT Queue Integrity*). Targets `DeviceType.java`, `SensorType.java`, `MyBTLEDevice.java`, `BTSearchForNewDevicesEngine.java`, `BTLERadarDevice.java`, `RadarWindowAggregator.kt`.
2. *Historical Origin & Commit Trace*: `ATT-1485` (`REQ-CON-014`) established safe BLE payload parsing; `ATT-3312` introduced chained battery CCCD writes; `ATT-3540` established multi-sensor push architecture; `ATT-6700` refined 1,000 ms rolling latch window, road-clear null distance reset, and workout-start accumulator reset; `ATT-6701` unified `MyBTLEDevice` GATT read queue and aligned `BTSearchForNewDevicesEngine` discovery; `ATT-7543` aligned V1 packet parsing with real Garmin Varia / RearVue 820 framing (`(seq << 4) | 0x02`), heartbeats, sector frames, track ageing, GATT connection states, and Member Service UUID `0xFE1F` discovery; refined in `ATT-7579` for post-disconnect stale target prevention.
3. *Root Reason for Existing Formulation*: Existing BLE devices relied on single-characteristic notifications or ad-hoc descriptor writes. Multi-target radar requires sequential CCCD setup, packet demuxing, and dual-rate (reactive 8 Hz vs. persisted 1 Hz) handling. In ATT-5083, synthetic simulator assumptions assumed `header = 0x00`, hardcoded approach speed in byte 3, and only updated connection state upon target reception. Real hardware uses sequence-nibble framing, heartbeats when no cars are present, stateful closing speed derivation ($\Delta d / \Delta t$), and requires explicit `CONNECTING`/`CONNECTED` state progression to render `RadarEdgeOverlay`. In ATT-5083, asynchronous main-thread handler execution was assumed to be cleared on shutdown, but mid-ride disconnects left queued measurement runnables in `mHandler` that revived `CONNECTED` state.
4. *Preservation of Core Invariants*: Existing BLE sensors (HRM, Power, Speed, Cadence) remain completely unaffected; zero SQLite schema migrations; 100% 9-language translation parity; vehicle counting hysteresis and Rule 1.8 constructor parity preserved. Unifying reads into `mGattQueue` and verifying radar service at the end of discovery preserves strict FIFO serialization without dropped callbacks, while ensuring Device Information and Battery Level are read consistently across all peripheral types. Real-hardware framing maintains full backward compatibility with legacy simulator packets (`0x00`).

**Acceptance Criteria (Given-When-Then)**:
• *Given* an initiated connection to a Garmin Varia radar peripheral in `BTLERadarDevice.startSearching()`,
• *When* the BLE connection sequence begins,
• *Then* `RadarStateRepository` immediately transitions to `RadarConnectionState.CONNECTING`.
• *Given* a discovered and subscribed Garmin Varia radar service in `configureServices()`,
• *When* CCCD descriptor configuration completes,
• *Then* `RadarStateRepository` transitions to `RadarConnectionState.CONNECTED` with an armed 3.5s watchdog, enabling `RadarEdgeOverlay` rendering prior to target packet arrival.
• *Given* a physical Garmin Varia emitting 1-byte heartbeats (`len == 1 && (b & 0x0F) == 0x02`) or 6-byte sector frames (`len == 6 && b == 0x06`) on `6a4e3203`,
• *When* received by `BTLERadarDevice`,
• *Then* the 3.5s watchdog is reset, stale tracks are pruned (`STALE_MS = 2000L`), and `CONNECTED` state is maintained without false disconnection.
• *Given* a BLE radar streaming interleaved threat, heartbeat, and sector packets on `6a4e3203`,
• *When* parsed by `BTLERadarDevice`,
• *Then* non-threat packets are filtered, invalid tracks (`vid < 0x80`, `vid == 0xFD`, `dist == 0xFF`) discarded, and valid targets are published to `RadarStateRepository` at 4–8 Hz with stateful closing speed and threat level.
• *Given* a BLE discovery scan for `DeviceType.BIKE_RADAR`,
• *When* `BTSearchForNewDevicesEngine.buildScanFilters()` is executed,
• *Then* scan filters include both Garmin Radar service UUID `6a4e3200-667b-11e3-949a-0800200c9a66` and Garmin Member Service UUID `0xFE1F` (`0000fe1f-0000-1000-8000-00805f9b34fb`).
• *Given* an active workout with 4–8 Hz radar stream,
• *When* sampled at 1 Hz by `TrackerService`,
• *Then* peak speed and closest distance within the 1,000 ms rolling window are latched and saved to `WorkoutSamples.db` with zero schema alterations.
• *Given* an overtaking vehicle that completes its pass and leaves the radar tracking field,
• *When* 1,000 ms elapse with no approaching targets,
• *Then* `RadarWindowAggregator` emits null for closest distance and `BTLERadarDevice` updates `mClosestDistanceSensor` with null so cockpit displays `--`.
• *Given* an active or connected radar before workout start,
• *When* `BANALService.RESET_ACCUMULATORS_INTENT` is broadcast,
• *Then* `BTLERadarDevice.onAccumulatorsReset()` resets aggregator session and sets vehicle count sensors to 0.
• *Given* a disconnected or out-of-range radar,
• *When* 3.5 seconds elapse without valid packets,
• *Then* `RadarStateRepository` transitions to `DISCONNECTED_ERROR`.
• *Given* `BTLERadarDevice.disconnectFromGatt()` has executed,
• *When* late measurement runnables execute on `mHandler`,
• *Then* they are ignored and `RadarStateRepository` remains in `DISCONNECTED` state with zero active targets (ATT-7579).
• *Given* a peripheral discovery session for `DeviceType.BIKE_RADAR` in `BTSearchForNewDevicesEngine`,
• *When* services are discovered,
• *Then* Device Information and Battery Level characteristics are enqueued first, and `UUID_SERVICE_RADAR` is verified upon queue completion before invoking `newDeviceFound`.
• *Given* a connected BLE device running periodic battery reads via `mBatteryReadRunnable` while a GATT descriptor write is queued,
• *When* the battery read is requested,
• *Then* it is enqueued on `mGattQueue` via `enqueueReadCharacteristic` and executes strictly after preceding GATT operations without releasing `mGattOperationPending` prematurely.

**Invariants**: Existing BLE sensors unaffected; zero schema migrations; 100% 9-language translation parity; Rule 1.8 constructor baseline state parity.

### REQ-CON-029: Built-in Cycling Radar Traffic Simulator & Scenario Engine (Retired in ATT-8672) [Verified]
- **Tests**: `TST-CON-029`
- **System Requirement(s)**: `SYSREQ-TRK-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `RadarState.kt`, `RadarStateRepository.kt`, `RadarLightController.kt`, `RadarSettingsSection.kt`, `AdvancedTuningAccordion.kt`, `AdvancedTuningScreen.kt`, `TrackingTabsScreen.kt`, `EditDeviceDialog.kt`, `BTLERadarDevice.java`, `ANTBikeRadarDevice.kt`, `TrackerService.java`, `TrainingApplication.java`, `strings_radar.xml`
- **Rationale**: Originally introduced in `ATT-5087` / `ATT-6704` to unblock UI/audio/analytics verification prior to physical radar hardware delivery (`Garmin Varia RearVue 820`). Following Ceremony 2 PO feedback on `ATT-8455`, `ATT-8672` permanently removes the in-app `RadarTrafficSimulator`, `RadarScenario`, `SimulatedRadarDevice`, `RadarSource.SIMULATOR`, and all simulator UI controls/strings from `app/src/main/` while retaining the external Python BLE peripheral simulator (`tools/ble_radar_simulator.py`) for developer testing:
1. *Complete App & UI Excision (`REQ-CON-029.1`, `ATT-8672`)*:
• `RadarTrafficSimulator.kt`, `SimulatedRadarDevice.kt`, `RadarScenario`, and `RadarSource.SIMULATOR` SHALL be completely absent from `app/src/main/` and the compiled classpath.
• `RadarSettingsSection.kt`, `AdvancedTuningAccordion.kt`, `AdvancedTuningScreen.kt`, `TrackingTabsScreen.kt`, `EditDeviceDialog.kt`, `RadarLightController.kt`, `BTLERadarDevice.java`, `ANTBikeRadarDevice.kt`, `TrackerService.java`, and `TrainingApplication.java` SHALL contain zero simulator hooks, `isSimulating` branches, or `radar_simulator_*` / `radar_scenario_*` string resources across all 9 locales.
• Physical BLE (`BTLERadarDevice`), ANT+ (`ANTBikeRadarDevice`), `RadarLightController`, `RadarStateRepository`, and external `tools/ble_radar_simulator.py` SHALL remain intact.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: `REQ-CON-029` (Built-in Cycling Radar Traffic Simulator & Scenario Engine), originally targeting `RadarTrafficSimulator.kt`, `SimulatedRadarDevice.kt`, `BANALService.java`, `BTLERadarDevice.java`, `TrackerService.java`, and `RadarSettingsSection.kt`.
2. *Historical Origin & Commit Trace*: Introduced in `ATT-5087` (`69fec8e7`), refined in `ATT-6704`, and retired/excised in `ATT-8672` per PO Ceremony 2 feedback on `ATT-8455` once physical Garmin Varia RearVue 820 hardware became available.
3. *Root Reason for Existing Formulation*: Built as a temporary pre-hardware test aid; keeping it in production settings and tracking code added dead UI controls and maintenance overhead once hardware and `tools/ble_radar_simulator.py` were available.
4. *Preservation of Core Invariants*: Real BLE/ANT+ radar acquisition, `RadarLightController`, `RadarStateRepository`, `RadarTrafficSummaryCard` analytics, external `tools/ble_radar_simulator.py`, and 100% 9-language localization parity remain intact.

**Acceptance Criteria (Given-When-Then)**:
• *Given* the compiled app classpath, `app/src/main/`, and `RadarSettingsSection`,
• *When* inspecting `RadarSource`, `RadarSettingsSection`, and all 9 `strings_radar.xml` files,
• *Then* `RadarTrafficSimulator`, `RadarScenario`, `SimulatedRadarDevice`, `RadarSource.SIMULATOR`, and all 19 `radar_simulator_*`/`radar_scenario_*` strings are completely absent while real radar settings and hardware drivers remain operational.

**Invariants**: Real BLE/ANT+ radar & light control intact; zero SQLite schema modifications; 100% 9-language translation parity.

### REQ-TRK-062: Live Rearview Radar Vertical Edge Overlay Across Tracking Tabs [Verified]
- **Tests**: `TST-TRK-062`
- **System Requirement(s)**: `SYSREQ-TRK-006`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `RadarEdgeOverlay.kt`, `TrackingTabsScreen.kt`, `BTLERadarDevice.java`, `TuningPreferencesDataStore.kt`, `RadarSettingsSection.kt`, `AdvancedTuningAccordion.kt`, `strings_radar.xml`
- **Rationale**: Cyclists operating in traffic require visual awareness of approaching vehicles across all workout tabs (Cockpit grids, Live Map, Elevation/Climb charts, Zone screens). `RadarEdgeOverlay` observes `RadarStateRepository.radarState` to render a high-contrast vertical edge rail or full-screen vehicle overlay with animated vehicle dots/badges (0–140m / 175m) and semantic threat colors. The overlay must preserve full gesture pass-through for `HorizontalPager` swipes and Map gestures, enforce fail-safe disconnect visualization (strictly preventing false "All Clear" signals during packet loss or disconnect), permanently omit the green connected status circle (`RadarStatusBadgePill`) when road is clear across all tabs and edge modes, and integrate customizable edge/full-screen placement and clear-state behavior in `TuningPreferencesDataStore` (ATT-5085, ATT-6703, ATT-7537, ATT-8679, Parent Epic ATT-1286, extending `REQ-CON-028` and `REQ-CON-029`):
1. *Vertical Edge Rail & Full-Screen Kinematics (`REQ-TRK-062.1`)*:
• The system SHALL render a vertical rail (24–28 dp width) on the configured screen edge (`LEFT` or `RIGHT`), OR a full-screen vehicle overlay spanning the active Tracking screen (`FULL_SCREEN`), displaying approaching vehicle dots/badges with smooth 60 fps position interpolation entering at the bottom of the screen/rail ($140\text{ m} / 175\text{ m} \to y = 1.0$) and moving upward toward the rider at the top ($0\text{ m} \to y = 0.0$, $y = d / d_{\max}$). In `FULL_SCREEN` mode, approaching vehicles SHALL be mapped laterally across screen width according to lateral offset / lane state and traffic orientation (`RIGHT_HAND` vs `LEFT_HAND`).
2. *Semantic Threat Level Visualization & Conditional Pulse (`REQ-TRK-062.2`)*:
• Target dots and rail accents SHALL reflect semantic threat levels: translucent Green (`TTColor.RadarClearGreen.copy(alpha = 0.25f)`) for the slim vertical rail during clear road (`SLIM_RAIL` / active `AUTO_HIDE_3S`), Amber for `APPROACHING`, and pulsing Red for `FAST_APPROACHING`. The top `RadarStatusBadgePill` SHALL NOT render a green clear-state badge (`CONNECTED` + `!hasActiveThreats`, including `snoozeState.isSnoozed && isClear`). The pulsing red alert animation SHALL be evaluated and composed ONLY when `overallThreatLevel == ThreatLevel.FAST_APPROACHING`, halting all infinite animation frame scheduling and drawing when the road is clear or in standard approach to prevent battery drain.
3. *Clear-State Badge Suppression, Rail Alignment & Touch Pass-Through (`REQ-TRK-062.3`)*:
• The vertical rail and full-screen overlay container SHALL NOT consume touch or scroll gestures, allowing unhindered `HorizontalPager` swiping, Google Map panning/zooming, and Android system edge gestures.
• Whenever `!isDisconnectError && !hasActiveThreats` (`CONNECTED` + clear road, regardless of `audioSnoozeState.isSnoozed`), `RadarStatusBadgePill` SHALL NOT be rendered across `RadarEdgeSide.LEFT`, `RadarEdgeSide.RIGHT`, or `RadarEdgeSide.FULL_SCREEN` on either the Start tab (`page == 0`) or live tracking tabs (`page > 0`), ensuring zero green connected status circles or clear-state snooze circles appear.
• In `LEFT`/`RIGHT` edge rail mode, the top `Spacer(8.dp)` and post-badge `Spacer(6.dp)` MUST be guarded on badge visibility (`isDisconnectError || hasActiveThreats`) so `RadarVerticalRail` does not shift downward by `14.dp` when no badge is shown.
• When `FULL_SCREEN` is active and the road is clear, neither background rail nor `RadarStatusBadgePill` is rendered (zero touch-intercepting hit targets). In `AUTO_HIDE_3S` mode, auto-hiding after 3 seconds of all-clear road SHALL fade out the vertical rail leaving zero clear-state badge; `RadarStatusBadgePill` SHALL render and consume tap events strictly when `isDisconnectError` or `hasActiveThreats` is true, preventing invisible touch-intercepting hit targets.
4. *Fail-Safe Disconnect, Error State & Active-Threat Badge (`REQ-TRK-062.4`)*:
• `TrackingTabsScreen` SHALL render the `RadarEdgeOverlay` strictly when `radarState.connectionState == RadarConnectionState.CONNECTED` or `radarState.connectionState == RadarConnectionState.DISCONNECTED_ERROR` (mid-ride connection drop). The overlay bar SHALL remain hidden while merely searching for unconnected sensors (`CONNECTING` or initial `DISCONNECTED`).
• When radar connection state is `DISCONNECTED_ERROR`, the overlay SHALL NOT render a green "All Clear" state; it SHALL display the amber hazard `RadarStatusBadgePill` with `ic_device_not_available`. Tapping `RadarStatusBadgePill` while in `DISCONNECTED_ERROR` SHALL trigger radar peripheral reconnection via `TrainingApplication.REQUEST_START_SEARCH_FOR_PAIRED_DEVICES`.
• When `hasActiveThreats` is true (`APPROACHING` or `FAST_APPROACHING`), `RadarStatusBadgePill` SHALL remain rendered with `targets.size` (plus muted-bell/countdown when `audioSnoozeState.isSnoozed` per `REQ-TRK-064.2`) and invoke `onBadgeClick` on tap.
• `BTLERadarDevice.startSearching()` SHALL preserve `RadarConnectionState.DISCONNECTED_ERROR` across reconnection attempts rather than overwriting it with `CONNECTING`, maintaining fail-safe amber indication until data resumes or device disconnects (`ATT-7744`).
5. *User Customization, System Navigation Clearance & DataStore Integration (`REQ-TRK-062.5`)*:
• `TuningPreferencesDataStore` SHALL persist orthogonal `radarOverlayMode` (`COMPACT_STRIP` / `SMART_OVERLAY`, default `COMPACT_STRIP`, key `tuning_radar_overlay_mode`), `radarEdgeSide` (`LEFT` / `RIGHT`, default `RIGHT`, retaining `FULL_SCREEN` enum value strictly for lossless upgrade migration resolving legacy `KEY_RADAR_EDGE_SIDE = "FULL_SCREEN"` to `SMART_OVERLAY` + `RIGHT`, `ATT-9815`), and `radarClearMode` (`SLIM_RAIL`, `BADGE_ONLY`, `AUTO_HIDE_3S`, default `SLIM_RAIL`). `RadarSettingsSection.kt` SHALL expose two 2-option segmented selectors: **Overlay Mode** (`Compact Strip | Smart Overlay`; DE: `Kompakte Leiste | Smart-Overlay`) and **Screen Edge** (`Left Edge | Right Edge`; DE: `Linke Kante | Rechte Kante`, active in both modes for Compact Strip and 1D Smart Overlay alignment), conditionally showing `RadarClearMode` in `COMPACT_STRIP` and `RadarFullScreenMarkerStyle` in `SMART_OVERLAY`. `AdvancedTuningAccordion.kt` (`TuningSubtitleFormatter.formatCyclingRadarSubtitle`) SHALL format `Compact Strip (<Edge>)` and `Smart Overlay` consistently. The overlay layout SHALL apply `.navigationBarsPadding()` to guarantee bottom rail/overlay clearance above system 3-button or gesture navigation insets per Design Guidelines §5.6 Rule 41.
6. *9-Language Localization, Resource Hygiene & Accessibility Parity (`REQ-TRK-062.6`)*:
• All overlay settings (including `radar_overlay_mode_title`, `radar_overlay_mode_compact_strip`, `radar_overlay_mode_fullscreen` renamed to `"Smart Overlay"` / `"Smart-Overlay"`, helper descriptions, and `radar_fullscreen_marker_style_title`), status labels, and screen-reader accessibility descriptions in `strings_radar.xml` SHALL maintain 100% parity across EN, DE, ES, FR, IT, JA, NL, PL, PT (zero inline emojis, zero legacy `"Full Screen"` / `"Vollbild"` labels, and zero untranslated string concatenations). Orphaned badge resources (`R.drawable.ic_device_available`, `R.string.radar_overlay_clear`, and `R.string.radar_overlay_connecting` across all 9 `values*/strings_radar.xml` locales) MUST be removed cleanly so `:app:lintDebug` (`UnusedResources`) and `TranslationParityTest` remain 100% compliant.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: `REQ-TRK-062` (Live Rearview Radar Vertical Edge Overlay Across Tracking Tabs), targeting `RadarEdgeOverlay.kt`, `TrackingTabsScreen.kt`, `RadarOverlayMath`, `TuningPreferencesDataStore.kt`, `RadarSettingsSection.kt`, `AdvancedTuningAccordion.kt`, `BTLERadarDevice.java`, `ic_device_available.xml`, and `strings_radar.xml`.
2. *Historical Origin & Commit Trace*: Introduced in `ATT-5085` (commit `671c4c1a`); refined in `ATT-6703` (kinematics inversion, rail auto-hide scoping, nav bar insets); amended in `ATT-7537` to add 3-way position selection (`LEFT`, `FULL_SCREEN`, `RIGHT`), full-screen vehicle badges traversing directly over active tracking screen with 100% touch pass-through, and conditional `RadarClearMode` visibility; refined in `ATT-7744` to suppress overlay bar during initial unconnected sensor search and preserve mid-ride `DISCONNECTED_ERROR` fail-safe state across BLE reconnect attempts; refined in `ATT-8679` to permanently remove the green connected status circle (`RadarStatusBadgePill` during clear road, including snoozed clear road) per PO Ceremony 2 review (`ATT-8109`).
3. *Root Reason for Existing Formulation*: Originally, `RadarStatusBadgePill` served as the clear-road indicator (`BADGE_ONLY` / `AUTO_HIDE_3S`) and cockpit quick-switch trigger before `ATT-7972` introduced the dedicated `RadarLightButton` in the Cockpit action row; keeping a persistent green circle on Start and Live Tracking tabs created unwanted visual clutter ("Der grüne Kreis soll immer raus").
4. *Preservation of Core Invariants*: Cyclist safety through physical rearview perspective (upward approach $140\text{ m}/175\text{ m} \to 0\text{ m}$); 100% gesture pass-through over MapView and HorizontalPager; fail-safe amber disconnect indication & 1-tap reconnect (`REQ-TRK-062.4`); active-threat count & snooze indicator (`REQ-TRK-064.2`); `14.dp` top spacer guard on `LEFT`/`RIGHT` rail; system nav-bar clearance; 100% 9-language translation parity (`TranslationParityTest`).

**Acceptance Criteria (Given-When-Then)**:
• *Given* an active tracking session (Start tab `page == 0` or live tracking tab `page > 0`) with a connected radar and clear road (`targets.isEmpty()`, `ThreatLevel.NONE`, with or without `audioSnoozeState.isSnoozed`),
• *When* `RadarEdgeOverlay` renders in `LEFT`, `RIGHT`, or `FULL_SCREEN` mode,
• *Then* `RadarStatusBadge` does NOT exist (zero green connected or snooze circle is rendered), and in `LEFT`/`RIGHT` mode `RadarVerticalRail` aligns at the top without a `14.dp` (`8.dp + 6.dp`) downward shift.
• *Given* an active tracking session with a connected radar,
• *When* vehicles approach at 80m and 30m,
• *Then* the edge overlay renders distinct animated dots at proportional vertical heights with threat-appropriate colors moving upward toward the rider ($y = d / d_{\max}$) and displays `RadarStatusBadge` with target count (plus muted-bell/countdown if snoozed) invoking `onBadgeClick` on tap.
• *Given* a user swiping horizontally across the vertical rail or full-screen overlay,
• *When* gestured,
• *Then* `HorizontalPager` page transitions and map pan/zoom occur without gesture interruption or drag locking.
• *Given* `radarEdgeSide == RadarEdgeSide.FULL_SCREEN` and 1 or more vehicles approaching,
• *When* viewing any Tracking Tab,
• *Then* vehicle icons travel upward from bottom to top over the tracking screen according to range and lateral lane offset, while tab swipes and map gestures underneath pass through unimpeded.
• *Given* `radarEdgeSide == RadarEdgeSide.FULL_SCREEN` and road is clear,
• *When* viewing any Tracking Tab,
• *Then* neither background track rail nor `RadarStatusBadgePill` is rendered (zero touch capture).
• *Given* the user navigates to Radar Settings,
• *When* viewing overlay position selector,
• *Then* the 3-way segmented button presents `Links | Vollbild | Rechts`, and selecting `Vollbild` (FULL_SCREEN) conditionally hides the `RadarClearMode` selector.
• *Given* a radar packet starvation timeout (3.5s) or disconnect,
• *When* `connectionState` transitions to `DISCONNECTED_ERROR`,
• *Then* the overlay displays the amber warning badge with `ic_device_not_available`, strictly prohibits green "All Clear" rendering, and initiates device reconnection broadcast when tapped.
• *Given* `AUTO_HIDE_3S` mode and 3 seconds of all-clear road,
• *When* the auto-hide timer elapses,
• *Then* the vertical rail fades out with zero clear-state `RadarStatusBadgePill` rendered and zero phantom click interception.

**Invariants**: Upward vehicle approach kinematics; touch pass-through; zero green connected status circle (`isClear`); `14.dp` top spacer guard; zero false green on disconnect; active-threat badge/snooze retained; zero SQLite schema modifications; 100% 9-language translation parity (`radar_overlay_clear` & `ic_device_available` cleanly removed).

### REQ-TRK-063: Radar Audio Chime and Haptic Alert Engine [Verified]
- **Tests**: `TST-TRK-063`
- **System Requirement(s)**: `SYSREQ-TRK-005`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `RadarAlertManager.kt`, `RadarAudioSynthesizer.kt`, `TrackerService.kt`, `TuningPreferencesDataStore.kt`, `RadarSettingsSection.kt`, `strings_radar.xml`
- **Rationale**: Cyclists operating in traffic require eyes-free situational awareness through audible and tactile cues that cut through outdoor wind and road noise. `RadarAlertManager` observes `RadarStateRepository.radarState` during active tracking in `TrackerService` (including foreground and screen-off execution), synthesizing distinct PCM audio chimes via `AudioTrack` (`USAGE_MEDIA`, `MODE_STATIC` warm replay) and triggering `VibrationEffect` patterns on threat level transitions (`APPROACHING`, `FAST_APPROACHING`, `ALL_CLEAR`, `DISCONNECTED_ERROR`). The alert engine must support independent radar alert volume, transient background media audio ducking (`AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`), temporary hardware phone-speaker volume boost with guaranteed auto-restore, and configurable audio routing to connected headphones or forced phone speaker output (`AudioTrack.setPreferredDevice()`) without switching `AudioManager` into telephony communication mode (ATT-5086, Parent Epic ATT-1286, extending `REQ-CON-028` and `REQ-TRK-062`):
1. *Threat Transition Alerts, Target Selection & Debouncing (`REQ-TRK-063.1`)*:
• The system SHALL emit distinct acoustic chimes and vibration patterns on threat transitions: double ascending chime for initial approach (`NONE -> APPROACHING`), urgent triple high-pitch chime for high-speed threat (`-> FAST_APPROACHING`), soft single chime for all-clear (`APPROACHING/FAST -> NONE`), and descending warning chime with long vibration for disconnect (`-> DISCONNECTED_ERROR`). When multiple approaching targets exist during high-speed threat escalation, the system SHALL select the `FAST_APPROACHING` target with highest approach speed to drive alert pitch and spatial panning. State transitions SHALL be debounced to prevent alert spamming during continuous 4–8 Hz telemetry updates; however, high-speed escalations (`-> FAST_APPROACHING`) SHALL NOT be suppressed by routine debounce cooldown windows, and debounced frames SHALL NOT advance or mutate the tracked threat level unless the transition alert is actually emitted. Alert debounce cooldowns, chime playback intervals, and lane change cooldowns SHALL be tracked using a strictly monotonic time clock (`SystemClock.elapsedRealtime()`), ensuring wall-clock NTP adjustments or timezone jumps do not freeze or prematurely expire alert timers.
2. *AudioTrack USAGE_MEDIA Synthesis & Warm MODE_STATIC Replay (`REQ-TRK-063.2`)*:
• `RadarAudioSynthesizer` SHALL synthesize low-latency multi-tone PCM audio (2.2–3.2 kHz harmonics) via `AudioTrack` configured with `AudioAttributes.USAGE_MEDIA` (never sonification). Persistent static tracks SHALL use warm replay (`pause()` + `playbackHeadPosition = 0` + `play()`), strictly prohibiting `track.stop()` prior to replay.
3. *Independent Volume & Speaker Override Hardware Boost (`REQ-TRK-063.3`)*:
• The system SHALL provide an independent alert volume (10–100%, default 90%). When routed to the built-in phone speaker (`FORCE_SPEAKER` or `SYSTEM_DEFAULT` when no external wired or Bluetooth headphones are connected) with "Boost Speaker Volume" enabled, the system SHALL temporarily save the current stream volume, boost hardware speaker volume to the target level without system UI popups (`flags = 0`) for the duration of the chime (~300 ms), and restore the saved volume immediately in `finally`, upon cancellation in `stop()`, and service `onDestroy()`.
4. *Transient Audio Ducking (`REQ-TRK-063.4`)*:
• The system SHALL request transient audio focus (`AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`) immediately prior to chime playback and abandon focus immediately upon chime completion, allowing background media playback to duck briefly and restore automatically.
5. *Headphone vs. Forced Phone Speaker Routing (`REQ-TRK-063.5`)*:
• The system SHALL configure `AudioTrack.setPreferredDevice(AudioDeviceInfo)`: `TYPE_BUILTIN_SPEAKER` when "Force Phone Speaker" is enabled, or `null` for system default / connected Bluetooth headphones, without placing `AudioManager` in `MODE_IN_COMMUNICATION`.
6. *User Customization & DataStore Integration (`REQ-TRK-063.6`)*:
• `TuningPreferencesDataStore` SHALL persist `radarAudioAlertMode` (`ALL_ALERTS`, `APPROACH_AND_FAST`, `FAST_ONLY`, `MUTED`), `radarAlertVolume` (10..100), `radarSpeakerBoost` (Boolean), `radarAudioRoute` (`SYSTEM_DEFAULT`, `FORCE_SPEAKER`), and `radarHapticAlert` (Boolean), exposed in `RadarSettingsSection.kt`. `RadarAlertManager` SHALL collect `tuningConfigFlow` reactively to eliminate blocking synchronous DataStore queries on 8 Hz telemetry frames, and `RadarAlertManager.stop()` SHALL remove pending `restoreRunnable` callbacks prior to restoring stream volume.
7. *9-Language Localization Parity & Compact Segmented Controls (`REQ-TRK-063.7`)*:
• All audio and alert settings and labels in `strings_radar.xml` SHALL maintain 100% key and format parity across EN, DE, ES, FR, IT, JA, NL, PL, PT (zero inline emojis). Audio alert mode `TuningSegmentedButtonRow` labels in `RadarSettingsSection.kt` SHALL use compact phrasing (`radar_alert_mode_all`, `radar_alert_mode_approach_fast`, `radar_alert_mode_fast_only`, `radar_alert_mode_muted`) fitting comfortably on 360–412dp viewports without ellipsizing, backed by dynamic helper text explaining the active alert mode. Half-width audio route `SegmentedButton` labels in `RadarSettingsSection.kt` SHALL use compact phrasing and enforce single-line rendering (`maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis`) across all 9 locales (Design Guidelines §5.6 Rule 38).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: `REQ-TRK-063` (Radar Audio Chime and Haptic Alert Engine), targeting `RadarAlertManager.kt`, `RadarAudioSynthesizer.kt`, `RadarSettingsSection.kt`, and `strings_radar.xml`.
2. *Historical Origin & Commit Trace*: Introduced in `ATT-5086` (commit `85790a1b`) and refined in `ATT-6709`; refined in `ATT-6705` for escalation debouncing, `SYSTEM_DEFAULT` speaker boost, reactive caching, and single-line button rendering.
3. *Root Reason for Existing Formulation*: Debounce was added to avoid chime flutter during rapid signal oscillations, but naively overwriting `lastThreatLevel = currentThreat` permanently silenced `< 800 ms` high-speed escalations. `FORCE_SPEAKER` was the only explicit speaker route originally checked, neglecting phone-mounted cyclists on default routing without headphones.
4. *Preservation of Core Invariants*: Full volume boost safety guaranteed; high-speed escalation alert priority guaranteed; 8 Hz non-blocking processing preserved; zero SQLite schema modifications; 100% 9-language translation parity.

**Acceptance Criteria (Given-When-Then)**:
• *Given* Audio Alert Mode set to `ALL_ALERTS`,
• *When* `RadarState` transitions from `NONE` to `APPROACHING`, escalates to `FAST_APPROACHING`, and returns to `NONE`,
• *Then* `RadarAlertManager` plays Approach chime once, Fast-Threat chime on escalation, and All-Clear chime on last vehicle clearance without repeating on 8 Hz range updates.
• *Given* an initial `APPROACHING` alert triggered at `t = 0 ms`,
• *When* a target escalates to `FAST_APPROACHING` at `t = 250 ms` (`< 800 ms`),
• *Then* `RadarAlertManager` immediately emits the urgent Fast-Threat chime and haptic pattern without debounce suppression.
• *Given* phone media volume set low (e.g. 2/15), Speaker Boost enabled, and route set to `SYSTEM_DEFAULT` with no external headphones connected,
• *When* an alert chime plays through the built-in speaker,
• *Then* hardware stream volume boosts to configured Radar Alert Volume during the chime and restores to 2/15 immediately upon completion.
• *Given* active background media playback over Bluetooth headphones and "Force Phone Speaker" enabled,
• *When* an alert chime plays,
• *Then* background media ducks transiently and the chime routes to `TYPE_BUILTIN_SPEAKER` via `setPreferredDevice()`.
• *Given* active alert debouncing in `RadarAlertManager`,
• *When* the system wall clock jumps backwards or forwards by 1 hour (NTP sync / timezone change),
• *Then* debounce cooldowns remain strictly governed by monotonic elapsed time without freezing or sticking.

**Invariants**: Guaranteed volume restoration in `finally`/`onDestroy()`; §3.4 warm static replay (zero `track.stop()`); zero main-thread blocking; zero SQLite schema modifications; 100% 9-language translation parity.

### REQ-CON-030: Garmin Varia BLE V2 High-Resolution Radar Stream & Vehicle Classification [Verified]
- **Tests**: `TST-CON-030`
- **System Requirement(s)**: `SYSREQ-TRK-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `BTLERadarDevice.java`, `MyBTLEDevice.java`, `DeviceType.java`, `RadarTarget.kt`, `RadarWindowAggregator.kt`, `SensorType.java`, `BluetoothConstants.java`, `SettingsDataStore.kt`, `SettingsDataStoreJavaHelper.kt`, `DeveloperMenuScreen.kt`, `strings_radar.xml`
- **Rationale**: Next-generation Garmin Varia radar units (e.g. RearVue 820) introduce a high-resolution 2D BLE telemetry stream on characteristic `6a4e3204-667b-11e3-949a-0800200c9a66` extending radar detection range up to 175 m, providing lateral offset (identifying overtaking trajectory and close passes), and classifying vehicle size (Bikes/Motorcycles vs. Cars vs. Trucks/Busses). The protocol requires LESC bonding, MTU 247 negotiation, and a serialized GATT handshake while enforcing seamless, automatic fallback to legacy V1 characteristic `6a4e3203` on unbonded devices, silent streams, or older hardware (RTL515/516/315/715) without breaking the 3.5s starvation watchdog (ATT-5095, ATT-6706, ATT-7542, Parent Epic ATT-1286, extending `REQ-CON-028` and `REQ-CON-029`):
1. *BLE V2 Handshake Choreography (`REQ-CON-030.1`)*:
• Upon peripheral connection and service discovery, `BTLERadarDevice` SHALL enqueue Battery Level (`0x2A19`) read and CCCD notification subscription *before* proceeding to V2 characteristic `6a4e3204`.
• The system SHALL NEVER subscribe to legacy V1 characteristic `6a4e3203` prior to attempting V2 negotiation, avoiding firmware V1 pinning.
• If characteristic `6a4e3204` is present and the device is bonded (`BluetoothDevice.BOND_BONDED`), `BTLERadarDevice` SHALL enqueue an MTU expansion request to 247 bytes (`RequestMtuOp`) in `mGattQueue`, enable CCCD indications/notifications on `6a4e3204`, and arm a 1500 ms V2 silence-timeout timer upon CCCD write completion.
• `MyBTLEDevice` SHALL delegate measurement characteristic filtering to an overridable `isMeasurementCharacteristic(UUID)` method, enabling `BTLERadarDevice` to route both V1 (`6a4e3203`) and V2 (`6a4e3204`) telemetry packets to `measurementCharacteristicUpdate()`.
2. *Automatic Legacy Fallback Invariant (`REQ-CON-030.2`)*:
• If characteristic `6a4e3204` is absent, or if peripheral is not bonded, or if MTU/handshake negotiation or CCCD descriptor write fails (e.g., non-`GATT_SUCCESS`), or if 0 notifications arrive within 1500 ms of CCCD activation, `BTLERadarDevice` SHALL immediately fall back to subscribing to legacy V1 characteristic `6a4e3203` (`fallbackToV1()`), maintaining 100% backward compatibility with legacy radar devices and preventing silent deadlocks.
• Upon disconnection, `BTLERadarDevice` SHALL reset V2 fallback state so reconnects re-attempt V2 negotiation cleanly.
3. *High-Resolution V2 Packet Parsing & Domain Mapping (`REQ-CON-030.3`)*:
• The system SHALL parse multi-target V2 telemetry frames formatted as `[2-byte LE header] + N * [9-byte target struct]`.
• 2-byte idle heartbeats (`len == 2`, e.g. `02 00` or `02 90`) and 5- or 6-byte device-status frames (header bit 2 `0x0004` set) SHALL reset the 3.5s watchdog, prune stale tracks, and publish `RadarConnectionState.CONNECTED` without emitting spurious targets.
• Multi-target frames (`len >= 11 && (len - 2) % 9 == 0`) SHALL unpack 24-bit little-endian range words into 11-bit signed lateral offset $x$ ($0.1\text{ m}$ precision, positive = right) and 13-bit signed longitudinal distance $y$ ($0.1\text{ m}$ precision behind rider), map `targetClass` (`LARGE = 36` $\to$ `TRUCK_OR_BUS`, `MODERATE = 23 | 26` $\to$ `CAR`, `FAINT = 13 | 16` $\to$ `UNKNOWN_OR_LIGHT`), decode longitudinal velocity ($v = -speedY$, $0.5\text{ m/s}$ resolution), and classify `ThreatLevel` and `LaneState`.
4. *Lateral Passing Clearance & Large Vehicle Aggregation (`REQ-CON-030.4`)*:
• `RadarWindowAggregator` SHALL track minimum lateral passing distance during vehicle overtaking ($y \le 3.0\text{ m}$) and latch `RADAR_PASSING_DISTANCE_m` (in meters) and `RADAR_LARGE_VEHICLE_COUNT` (cumulative count of passed large vehicles) at each 1 Hz tick.
5. *Scalar Sensor Publishing & DeviceType Registration (`REQ-CON-030.5`)*:
• `BTLERadarDevice` SHALL register and publish `SensorType.RADAR_PASSING_DISTANCE_m` and `SensorType.RADAR_LARGE_VEHICLE_COUNT` to `MySensorManager` for live cockpit telemetry and storage.
• `DeviceType.getSensorDeviceTypes()` SHALL map both `RADAR_PASSING_DISTANCE_m` and `RADAR_LARGE_VEHICLE_COUNT` to `DeviceType.BIKE_RADAR`.
6. *Developer V2 Trajectory Verification (`REQ-CON-030.6`)*:
• V2 trajectory scenarios (vehicle size diversity, lane positioning, close-pass overtaking) SHALL be exercised via `tools/ble_radar_simulator.py` and deterministic unit tests (in-app `RadarTrafficSimulator` retired in `ATT-8672`).
7. *9-Language Localization Parity (`REQ-CON-030.7`)*:
• All sensor names and short labels in `strings_radar.xml` SHALL maintain 100% key and format parity across EN, DE, ES, FR, IT, JA, NL, PL, PT (zero inline emojis).
8. *Developer BLE V1-Only Protocol Override (`REQ-CON-030.8`)*:
• In debug builds (`BuildConfig.DEBUG == true`), a developer toggle `radar_v1_only_override` (persisted in DataStore/SharedPreferences) SHALL allow developers and QA to disable V2 radar negotiation. When enabled, `BTLERadarDevice.configureServices()` SHALL bypass V2 characteristic discovery and directly invoke `fallbackToV1()`, forcing legacy V1 protocol parsing for testing backward compatibility.
• In release builds (`BuildConfig.DEBUG == false`), the override SHALL be strictly ignored and default to false (V2 negotiation enabled).

### Requirement Archaeology & Chesterton's Fence Audit
1. *Original Requirement ID & Target*: `REQ-CON-030` (Garmin Varia BLE V2 High-Resolution Radar Stream & Vehicle Classification), targeting `MyBTLEDevice.java`, `BTLERadarDevice.java`, `DeviceType.java`, `ActivityType.java`, and `RadarTrafficSimulator.kt`.
2. *Historical Origin & Commit Trace*: Introduced in `ATT-5095` (commit `524e937d`) establishing BLE V2 packet decoding and window aggregation for 2D radar metrics; refined in `ATT-6706`; refined in `ATT-7542` to align with authentic RearVue 820 GATT pre-handshake ordering, 1500 ms silence fallback, and 24-bit packed range `2 + 9*N` wire framing; refined in `ATT-7659` to introduce debug-only Developer Menu V1-only protocol override for backward compatibility QA.
3. *Root Reason for Existing Formulation*: The initial formulation assumed single-characteristic measurement filtering, synthetic 1-byte header `0x01`, and 8-byte target structs with embedded threat bits. Real hardware accepts V2 CCCD writes with `GATT_SUCCESS` even when silent, requiring Battery CCCD prioritization, a 1500 ms silence watchdog fallback to V1, and 24-bit packed range word unpacking.
4. *Preservation of Core Invariants*: Refining `REQ-CON-030` with `isMeasurementCharacteristic(UUID)` extraction, serialized `RequestMtuOp`, LESC bonding verification, 1500 ms fallback, and `DeviceType` registration guarantees 100% backward compatibility for legacy V1 radars (`6a4e3203`), seamless fallback on unbonded/failed handshakes, and full Cockpit UI tile availability without schema migrations.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a connected Garmin Varia BLE peripheral exposing characteristic `6a4e3204`,
• *When* GATT discovery completes,
• *Then* `BTLERadarDevice` prioritizes Battery CCCD, requests MTU 247, completes the V2 handshake, and streams 2D targets with range up to 175 m and lateral offset.
• *Given* a bonded Garmin Varia with silent V2 stream,
• *When* 1500 ms elapse after CCCD write without V2 notifications,
• *Then* `BTLERadarDevice` automatically invokes `fallbackToV1()` subscribing to `6a4e3203`.
• *Given* a legacy Garmin Varia RTL515 exposing only `6a4e3203`,
• *When* GATT discovery completes,
• *Then* `BTLERadarDevice` automatically subscribes to V1 `6a4e3203` without error or connection timeout.
• *Given* a large truck overtaking at 1.2 m lateral clearance,
• *When* the vehicle passes ($y \le 3.0\text{ m}$),
• *Then* `RadarWindowAggregator` latches `RADAR_PASSING_DISTANCE_m` to 1.2 m and increments `RADAR_LARGE_VEHICLE_COUNT`.

**Invariants**: Guaranteed legacy V1 fallback; 3.5s packet starvation watchdog preservation; non-blocking serialized GATT operations; thread safety across 4–8 Hz updates and 1 Hz latching; 100% 9-language translation parity.

### REQ-CON-031: BLE Radar Tail Light Mode Control, Smart Auto Persistence & Quick-Switch Unification [Verified]
- **Tests**: `TST-CON-031`, `TST-CON-047`
- **System Requirement(s)**: `SYSREQ-TRK-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `BTLERadarDevice.java`, `MyBTLEDevice.java`, `BluetoothConstants.java`, `RadarLightController.kt`, `RadarLightMode.kt`, `RadarEdgeOverlay.kt`, `RadarSettingsSection.kt`, `TuningPreferencesDataStore.kt`, `TrackerService.java`, `RadarLightQuickSwitchSheet.kt`, `EditDeviceDialog.kt`, `strings_radar.xml`, `tools/ble_radar_simulator.py`
- **Rationale**: Garmin Varia radar tail lights (e.g. RearVue 820, RTL515, RTL516) expose tail light mode control. On next-generation RearVue 820 hardware, control operates over dedicated Control Service `6a4e2f00-667b-11e3-949a-0800200c9a66` (write+indicate characteristic `6a4e2f11-667b-11e3-949a-0800200c9a66`, notify characteristic `6a4e2f14-667b-11e3-949a-0800200c9a66`), while legacy units expose characteristic `6a4e3202-667b-11e3-949a-0800200c9a66` on service `6a4e3200-667b-11e3-949a-0800200c9a66`. Cyclists require on-the-fly handlebar switching of tail light modes without reaching behind the saddle, bidirectional sync of physical device button presses, unified preference persistence remembering active operating state (Automatik vs. explicit mode) across rides, seamless transition without trapping automation, and automated workout start/finish lighting control to preserve peripheral battery and prevent riding without active lighting (ATT-5102, ATT-6707, ATT-7545, ATT-7540, ATT-7538, ATT-7991, ATT-7737, Parent Epic ATT-1286, extending `REQ-CON-028`, `REQ-CON-029`, and `REQ-CON-030`):
1. *BLE Light Control Discovery, `6a4e2f11` CCCD Handshake, StVZO Detection & Serialized Queue Routing (`REQ-CON-031.1`)*:
• Upon service discovery on `BTLERadarDevice`, the system SHALL discover dedicated Control Service `6a4e2f00` (characteristics `6a4e2f11` for `(WRITE, INDICATE)` control and `6a4e2f14` for notifications) if present; if absent, it SHALL fall back to discovering legacy characteristic `6a4e3202` on service `6a4e3200`.
• When service `6a4e2f00` is present, `BTLERadarDevice` SHALL register light control capabilities, enable local notifications and subscribe to `0x2902` CCCD on **`6a4e2f11`** (`ENABLE_INDICATION_VALUE` if `PROPERTY_INDICATE` else `ENABLE_NOTIFICATION_VALUE`) *before* dispatching any control writes, and subscribe to `6a4e2f14` CCCD notifications.
• The device SHALL discover Device Information service `0x180A` and read `0x2A24` (Model Number string); if the model string corresponds to StVZO hardware (e.g. `010-03180-10`, `RTL516`), `isStvzo` SHALL be set to `true`.
• On connect or reconnect, `BTLERadarDevice` SHALL read/subscribe `6a4e2f11` and `6a4e2f14` (or legacy `6a4e3202`) to reflect physical light state, handle `6a4e2f11` indication/response frames in `onOtherCharacteristicUpdate()`, and re-apply the active workout light mode upon mid-ride reconnect strictly after `6a4e2f11` CCCD subscription is queued.
2. *Property-Aware Tail Light Mode Command Mapping, Write Status Propagation, StVZO Pruning & Gated Mutation (`REQ-CON-031.2`)*:
• The system SHALL support `RadarLightMode` states (`OFF`, `DAY_FLASH`, `NIGHT_FLASH`, `SOLID`, `PELOTON`).
• When `6a4e2f11` is active, mode changes SHALL dispatch a 4-byte set-mode override command `06 09 01 TT` where `TT` is `0x11` (SOLID), `0x12` (PELOTON), `0x13` (DAY_FLASH), `0x14` (NIGHT_FLASH), `0x1F` (OFF). Both `BTLERadarDevice` and `MyBTLEDevice.WriteCharacteristicOp` SHALL select write type strictly from characteristic properties: `WRITE_TYPE_DEFAULT` (GATT Write Request, preserving SMP `GATT_INSUFFICIENT_AUTHENTICATION` bonding elevation) whenever `(properties & PROPERTY_WRITE) != 0`, and `WRITE_TYPE_NO_RESPONSE` ONLY when `(properties & PROPERTY_WRITE) == 0 && (properties & PROPERTY_WRITE_NO_RESPONSE) != 0` (such as legacy `6a4e3202`).
• When legacy `6a4e3202` is active, mode changes SHALL dispatch a 1-byte command `mode.getCommandByte()`.
• `MyBTLEDevice.onCharacteristicWrite()` SHALL propagate `(gatt, characteristic, status)` to `BTLERadarDevice` via a subclass hook (`onCharacteristicWriteCompleted`). On `status != BluetoothGatt.GATT_SUCCESS`, `BTLERadarDevice` SHALL log the failure status, verify/initiate bonding if `status == BluetoothGatt.GATT_INSUFFICIENT_AUTHENTICATION`, and reconcile/roll back optimistic `mLastConfiguredLightMode` and `RadarLightController` state cleanly rather than silently masking write rejection until `6a4e2f14` snaps back to `OFF`.
• Physical button press notifications and status frames on `6a4e2f14` formatted as 4-byte frames `01 [slot] ff [type]` SHALL be decoded (`0x11` SOLID, `0x12` PELOTON, `0x13` DAY_FLASH, `0x14` NIGHT_FLASH, `0x1F` OFF, `0x01` custom/SOLID) and synchronized with `RadarLightController.updateHardwareLightMode(mode)` while preserving confirmed/optimistic user selection during verified hardware transitions.
• When connected to StVZO-certified hardware, flashing modes (`DAY_FLASH`, `NIGHT_FLASH`, `PELOTON`) SHALL be pruned automatically from user selection, exposing only legal steady modes (`SOLID`, `OFF`). `RadarLightController.setLightMode()` SHALL mutate `_currentMode` and `RadarStateRepository` strictly when `dispatched == true` (or confirmed by GATT).
3. *Cockpit Quick-Switch Bottom Sheet & Automatik Selection (`REQ-CON-031.3`)*:
• Tapping the radar status badge in `RadarEdgeOverlay` SHALL display a modal quick-switch bottom sheet (`RadarLightQuickSwitchSheet.kt`) presenting `Automatik` (`R.string.radar_light_control_mode_smart`) as the first selectable option followed by available physical light modes, with live active state indication for both the user selection (`isAutoMode`) and the live underlying mode (`currentMode`).
• Selecting `Automatik` SHALL clear manual override, activate `SmartRadarLightEngine` evaluation, and persist `isAutoMode = true`. Selecting an explicit physical mode SHALL set `isAutoMode = false`, persist the mode to `radarLightDefaultMode`, and dispatch the mode to hardware without permanently trapping the user in manual mode.
• On radar devices without light control, the sheet SHALL present only audio snooze controls. Inactive mode indicators SHALL use `MaterialTheme.colorScheme.outline`, accompanied by Light, Dark, and StVZO `@Preview` composables.
4. *Workout Lifecycle Lighting Automation & Safety Pause Preservation (`REQ-CON-031.4`)*:
• `TrackerService` and `RadarLightController` SHALL govern tail light activation via persisted user selection (`isAutoMode` and `radarLightDefaultMode`):
  - In pre-workout `READY` or active `TRACKING`, mode selections persist immediately to `TuningPreferencesDataStore`.
  - On cycling workout start/resume (`onWorkoutStarted`, `onWorkoutResumed`), the system SHALL automatically activate the persisted selection: when `isAutoMode == true`, it SHALL start `SmartRadarLightEngine` without dispatching conflicting fixed modes; when `isAutoMode == false`, it SHALL command `radarLightDefaultMode` (if not `OFF`).
• During workout **Pause**, the system SHALL strictly preserve active tail light illumination and NEVER extinguish the rear safety light.
• On explicit workout finish/stop (`onWorkoutStopped` / `handleActionStop`), the system SHALL command `RadarLightMode.OFF` synchronously *before* unbinding `BANALService`, stopping sensor listeners and disconnecting light **without overwriting** or erasing the user's persisted lighting preference for subsequent workouts.
• `RadarLightController` SHALL use synchronously cached preferences without spawning unstructured background coroutines or accessing `context.filesDir` (Coding Standards §5.5).
5. *Unified Preference Persistence, Migration, Expert Settings Retirement & EditDeviceDialog UI Consistency (`REQ-CON-031.5`)*:
• `TuningPreferencesDataStore` SHALL persist radar tail light preference as a unified selection model: `isAutoMode: Boolean` (defaulting to `true` on fresh installations) and `radarLightDefaultMode: RadarLightMode` (defaulting to `DAY_FLASH`), with reactive flows `radarLightIsAutoFlow` and `radarLightDefaultModeFlow`.
• DataStore deserialization SHALL seamlessly migrate legacy preferences: legacy `SMART_AUTOMATION` maps to `isAutoMode = true`; legacy `FIXED_WORKOUT_MODE` maps to `isAutoMode = false` with existing `radarLightDefaultMode` preserved; legacy `MANUAL` maps to `isAutoMode = false` with `radarLightDefaultMode = OFF` (or last explicit mode).
• In compliance with Design Guidelines §3.2 (single unambiguous configuration surface), `RadarSettingsSection.kt` SHALL retire the redundant 3-way `Rücklicht-Steuerung` segmented button row and conditional `Lichtmodus` dropdown, while strictly retaining the `Bremslicht-Erkennung` (`radarBrakeLightEnabled`) toggle.
• `EditDeviceDialog.kt` (`RadarLightControlSection`) SHALL provide parity with `RadarLightQuickSwitchSheet.kt`, exposing `Automatik` as the first selectable option alongside physical modes with live active state indication bound consistently to `RadarLightController.isAutoMode` and `RadarLightController.currentMode` via `collectAsStateWithLifecycle()`, dispatching selection immediately to `RadarLightController` without dirtying device draft state and reflecting active hardware state upon dialog close and reopen.
6. *BLE Peripheral Simulator Light State Fidelity (`REQ-CON-031.6`)*:
• `tools/ble_radar_simulator.py` (`RadarControlWriteCharacteristic` on `6a4e2f11`) SHALL faithfully expose GATT flags `['write', 'indicate']` (never `write-without-response`) and enforce `6a4e2f11` CCCD subscription before accepting control writes, preventing simulator tests from masking `WRITE_TYPE_NO_RESPONSE` or missing-CCCD defects (in-app `RadarTrafficSimulator` retired in `ATT-8672`).
7. *9-Language Localization Parity (`REQ-CON-031.7`)*:
• All light mode names, dialog titles, and settings strings in `strings_radar.xml` SHALL maintain 100% key and format parity across EN, DE, ES, FR, IT, JA, NL, PL, PT (zero inline emojis).
8. *StVZO-Aware Debounced Hardware Mode Cycling & Reactive State Separation (`REQ-CON-031.8`)*:
• `RadarLightController` and `RadarState` SHALL expose two distinct reactive `StateFlow`s:
  1. `isAutoMode: StateFlow<Boolean>` representing whether `Automatik` is the active user selection.
  2. `currentMode: StateFlow<RadarLightMode>` representing the live physical operating mode on the tail light (reflecting `SmartRadarLightEngine` escalations and transient brake overrides).
• `RadarLightController.cycleNextMode()` SHALL step through valid modes matching the quick-switch grid order (`ATT-8674`, refining `ATT-8456`):
  - Non-StVZO: `OFF` -> `AUTO` -> `PELOTON` -> `SOLID` -> `NIGHT_FLASH` -> `DAY_FLASH` -> `OFF`.
  - StVZO (`isStvzo == true`): `OFF` -> `AUTO` -> `SOLID` -> `OFF`.
• `cycleNextMode()` SHALL update UI-observable target state immediately on each invocation, while debouncing outbound hardware commands (BLE GATT / ANT+ `0x23`) over a ~400 ms window to coalesce rapid multi-tap sequences and protect the peripheral GATT queue.

**Acceptance Criteria (Given-When-Then)**:
• *Criterion 1 (Workout Start/Stop Lifecycle & Persistence)*:
  - *Given* the cyclist selects `Tag-Blinken` (or `Automatik`) via Cockpit sheet or light control,
  - *When* the cycling workout ends and a new cycling workout is started later,
  - *Then* the physical tail light turns `OFF` upon workout stop, and automatically resumes `Tag-Blinken` (or `Automatik`) when the next cycling workout starts without preference erasure.
• *Criterion 2 (Debounced Mode Cycling & StVZO Filtering)*:
  - *Given* a connected non-StVZO radar light in `OFF` mode,
  - *When* `cycleNextMode()` is invoked 3 times within 250 ms (`OFF` -> `AUTO` -> `PELOTON` -> `SOLID`),
  - *Then* UI state updates immediately on each step, and only a single hardware command (`SOLID`) is transmitted after the ~400 ms debounce window expires (and on StVZO hardware, non-StVZO flashing modes are skipped).
• *Criterion 3 (Live Status Separation in Auto Mode)*:
  - *Given* `Automatik` is selected,
  - *When* `SmartRadarLightEngine` escalates from `OFF` to `SOLID` or `DAY_FLASH` due to approaching traffic or tunnel entry,
  - *Then* `isAutoMode` remains `true` while `currentMode` reactively emits the active physical `RadarLightMode`.
• *Criterion 4 (Expert Settings Cleanup & Quick-Switch / EditDevice Parity)*:
  - *Given* the user opens Expert Settings -> Bike Radar or opens `RadarLightQuickSwitchSheet` / `EditDeviceDialog`,
  - *When* inspecting the Tail Light section,
  - *Then* the legacy 3-way mode selector and dropdown are absent from Expert Settings, `Bremslicht-Erkennung` remains intact, and `Automatik` is directly selectable in both `RadarLightQuickSwitchSheet` and `EditDeviceDialog`.
• *Criterion 5 (`6a4e2f11` CCCD Handshake, Property-Aware Write Type & Write Status Reconciliation)*:
  - *Given* a connected RearVue 820 radar exposing `6a4e2f11` with `(PROPERTY_WRITE | PROPERTY_INDICATE)`,
  - *When* `configureServices()` runs and the user selects `NIGHT_FLASH` in `EditDeviceDialog`,
  - *Then* `6a4e2f11` CCCD (`ENABLE_INDICATION_VALUE`) is queued before any `setLightMode` write, the command transmits with `WRITE_TYPE_DEFAULT`, `MyBTLEDevice.onCharacteristicWrite()` propagates GATT status (`GATT_SUCCESS` confirms while non-zero status logs/reconciles optimistic state and handles `GATT_INSUFFICIENT_AUTHENTICATION`), `EditDeviceDialog` reflects `NIGHT_FLASH` upon close/reopen, and `tools/ble_radar_simulator.py` enforces `['write', 'indicate']` + CCCD subscription.

**Invariants**: Non-blocking serialized GATT writes (`6a4e2f11` CCCD before initial `setLightMode`); ~400 ms command debouncing (zero GATT queue flooding); legacy `6a4e3202` `WRITE_TYPE_NO_RESPONSE` preservation; StVZO regulatory compliance; safety illumination during pause stops; fail-safe degradation on radar-only hardware; zero UI layout changes in `EditDeviceDialog.kt` / `RadarSettingsSection.kt`; `ANTBikeLightDevice.kt` untouched; zero SQLite schema modifications; zero MockK crashes in unit tests; 100% 9-language translation parity.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: `REQ-CON-031.1`, `REQ-CON-031.2`, `REQ-CON-031.3`, `REQ-CON-031.5`, `REQ-CON-031.6`, and `REQ-CON-031.8`, targeting `BTLERadarDevice.java`, `MyBTLEDevice.java`, `RadarLightController.kt`, `RadarLightMode.kt`, `RadarLightQuickSwitchSheet.kt`, `EditDeviceDialog.kt`, and `tools/ble_radar_simulator.py`.
2. *Historical Origin & Commit Trace*: Introduced in Sprint 2026-46.1 via `ATT-5102` (`c1d27049`), refined in `ATT-6707` (`fe09f672`), `ATT-7545` (`6bfac996`), `ATT-7540`, `ATT-7538` (`b645651f`), `ATT-7991` (`c422e1b6`), `ATT-7737` (`60e14c9b`), and `ATT-8456` (ascending intensity mode order).
3. *Root Reason for Existing Formulation*: `c1d27049` listed `RadarLightMode` enum values in arbitrary order (`OFF, DAY_FLASH, NIGHT_FLASH, SOLID, PELOTON`), and `c422e1b6` added `cycleNextMode()` with `DAY_FLASH -> SOLID -> PELOTON -> NIGHT_FLASH -> OFF`; unifying both to ascending intensity (`OFF -> PELOTON -> SOLID -> NIGHT_FLASH -> DAY_FLASH`) eliminates sheet-vs-tap cognitive dissonance. Meanwhile `60e14c9b` established `6a4e2f11` CCCD + `WRITE_TYPE_DEFAULT` + `onCharacteristicWrite()` reconciliation.
4. *Preservation of Core Invariants*: `Automatik` remains first; StVZO pruning strictly removes flashing modes (`OFF`, `SOLID` only); `TuningPreferencesDataStore` persists `.name` (never `.ordinal`); legacy `6a4e3202` `WRITE_TYPE_NO_RESPONSE`, ~400 ms debounce, `commandByte` wire mappings, `ANTBikeLightDevice.kt` path, and 9-language parity remain intact.

### REQ-CON-032: ANT+ Cycling Rearview Radar Profile (Device Type 0x28) Acquisition & Target Demuxing [Verified]
- **Tests**: `TST-CON-032`
- **System Requirement(s)**: `SYSREQ-TRK-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ANTBikeRadarDevice.java`, `ANTSearchForNewDevicesEngineMultiDeviceSearch.java`, `DeviceManager.java`, `DeviceType.java`, `RadarStateRepository.kt`, `RadarState.kt`, `RadarTarget.kt`, `app/build.gradle`
- **Rationale**: Legacy cycling rearview radars (Garmin Varia RTL500, RTL510) and multiple third-party radars (Sigma RECO 80/81 LINK, Bryton Gardia R300L, Magene L508, Trek CarBack) transmit target telemetry over the standardized ANT+ Bike Radar profile (Device Type 40 / 0x28). Since `antpluginlib_3-9-0.aar` predates Device Type 40 and omits it from PCC drivers and `MultiDeviceSearch`, the system must link low-level `android_antlib_4-16-0.aar`, acquire an ANT slave channel on predefined network slot 1 (`ANT_PLUS`), decode Data Pages 0x30/0x31/0x01/0x50/0x51/0x52, and route demuxed multi-target frames into the unified `RadarStateRepository` and `RadarWindowAggregator` pipeline (ATT-5084, Parent Epic ATT-1286, extending `REQ-CON-001`, `REQ-CON-004`, and `REQ-CON-028`):
1. *SDK Dependency & Predefined ANT+ Network Channel Acquisition (`REQ-CON-032.1`)*:
• The application build configuration SHALL link `android_antlib_4-16-0.aar` alongside `antpluginlib_3-9-0.aar`. When initializing an ANT+ radar connection, `ANTBikeRadarDevice` SHALL bind `AntService` and acquire a channel via `AntChannelProvider` on Predefined Network slot 1 (`ANT_PLUS`), avoiding raw network key rejection or RF 57 frequency bounds rejection by `Android_ANTRadioService`.
2. *Slave Channel Parameters & RF Kinematics (`REQ-CON-032.2`)*:
• `ANTBikeRadarDevice` SHALL configure the acquired channel with Channel Type `ChannelType.BIDIRECTIONAL_SLAVE`, Device Type `40` (`0x28`), Transmission Type `0` (wildcard pairing or paired transmission type), RF Frequency `57` (2457 MHz), and Channel Period `4084` counts (~8.02 Hz broadcast rate).
3. *Data Page 0x30 & 0x31 Multi-Target Bit Demuxing (`REQ-CON-032.3`)*:
• Upon receiving ANT broadcast event frames, `ANTBikeRadarDevice` SHALL unpack multi-target payload pages:
  - Data Page `0x30`: Targets 1–4 (Target IDs 0–3).
  - Data Page `0x31`: Targets 5–8 (Target IDs 4–7).
  For each target index $i \in [0..3]$ within the page, 2-bit Threat Level SHALL be extracted as `(byte1 >> (i * 2)) & 0x03`, 2-bit Threat Side SHALL be extracted as `(byte2 >> (i * 2)) & 0x03`, 6-bit Range SHALL be extracted from bytes 3–5 (`((ranges >> (i * 6)) & 0x3F) * 3.125f` meters, range 0..196.875 m), and 4-bit Closing Speed SHALL be extracted from bytes 6–7 (`((speeds >> (i * 4)) & 0x0F) * 3.04f` m/s, range 0..45.6 m/s). Valid targets (Threat Level > 0 and Range > 0) SHALL be assembled into immutable `RadarTarget` entities and published via `RadarStateRepository.updateState()`.
4. *Data Page 0x01 System State & Common Pages 0x50/0x51/0x52 Telemetry (`REQ-CON-032.4`)*:
• `ANTBikeRadarDevice` SHALL decode Data Page `0x01` (Radar System Status: 0 = Normal, 1 = Limited, 2 = Error) and map errors to `RadarThreatLevel.DISCONNECTED_ERROR` when indicated. Common pages `0x50` (Manufacturer ID), `0x51` (Model & HW Revision), and `0x52` (Battery Status & Operating Time) SHALL be decoded to update device metadata and battery status without throwing exceptions on unrecognized sub-pages.
5. *Wildcard Discovery & Device Pairing Integration (`REQ-CON-032.5`)*:
• `DeviceType.getRemoteDeviceTypes(Protocol.ANT_PLUS)` SHALL include `DeviceType.BIKE_RADAR`. `ANTSearchForNewDevicesEngineMultiDeviceSearch` SHALL open a wildcard `AntChannel` scan (`DeviceNumber = 0`, `DeviceType = 40`, `TransType = 0`) on Predefined Network slot 1 with `LibConfig` enabled (extended device number and RSSI) when searching for `DeviceType.BIKE_RADAR` or `DeviceType.ALL`, reporting discovered radar peripherals to `DeviceManager`.
6. *Starvation Watchdog (`REQ-CON-032.6`)*:
• `ANTBikeRadarDevice` SHALL maintain a 3.5s starvation watchdog timer. If no valid ANT broadcast frame is received within 3.5 seconds, the state SHALL transition to disconnected error (`RadarState.DISCONNECTED_ERROR`), resetting active scalar sensor telemetry to clear state.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `android_antlib_4-16-0.aar` linked and an ANT+-capable device,
• *When* the user pairs and connects an ANT+ bike radar unit (Device Type 40),
• *Then* `ANTBikeRadarDevice` acquires an `AntChannel` on Predefined Network slot 1 with RF 57 and period 4084 counts without service exceptions.
• *Given* raw ANT+ broadcast payloads for Page 0x30 (Targets 1–4) and Page 0x31 (Targets 5–8),
• *When* decoded by `ANTBikeRadarDevice`,
• *Then* target ranges (scaled by 3.125 m), closing speeds (scaled by 3.04 m/s), threat levels, and threat sides for up to 8 targets are unpacked accurately into `RadarTarget` records and emitted to `RadarStateRepository`.
• *Given* an active ANT+ radar connection,
• *When* broadcast packets cease for $\ge 3.5\text{ s}$,
• *Then* the system transitions to disconnected state and clears active threat overlays.

**Invariants**: Predefined Network Slot 1 isolation; coexistence with legacy `antpluginlib_3-9-0.aar` PCC devices (HR, Speed, Cadence, Power); non-blocking background AIDL message handling; fail-safe 3.5s disconnect watchdog; zero SQLite schema migrations; 100% test pass rate.

### REQ-CON-033: ANT+ Bike Lights Profile (Device Type 0x23) Companion Channel, Connect Handshake & Tail Light Mode Control [Verified]
- **Tests**: `TST-CON-033`
- **System Requirement(s)**: `SYSREQ-TRK-002`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit / Integration
- **Implementation**: `ANTBikeLightDevice.kt`, `AntChannelHelper.kt`, `ANTBikeRadarDevice.kt`, `RadarLightController.kt`, `RadarLightDeviceClient.kt`, `RadarLightMode.kt`
- **Rationale**: Cycling rearview radar tail lights (Garmin Varia RTL515, RTL516, RearVue 820, Magene L508, Bryton Gardia R300L) broadcast radar telemetry over the ANT+ Bike Radar profile (`0x28`), but expose light control and battery status exclusively via the standardized ANT+ Bike Lights profile (Device Type 35 / `0x23`). Cyclists require handlebar mode switching (Day Flash, Night Flash, Solid, Peloton, Off) and automated workout start/stop light control without discovering and pairing duplicate sensors in the database. The system must establish an automated companion channel bound to the paired radar, execute the mandatory 3-step handshake (Data Page `0x21` Connect Command assigning `Light Index = 1`, Data Page `0x22` Mode Command with sequence indexing, and Data Page `0x20` Disconnect Command), and integrate seamlessly into `RadarLightController` (ATT-5103, Parent Epic ATT-1286, extending `REQ-CON-001`, `REQ-CON-031`, and `REQ-CON-032`):
1. *ANT+ Bike Lights Channel Acquisition & Companion Lifecycle (`REQ-CON-033.1`)*:
• `AntChannelHelper` SHALL define Bike Lights constants (`BIKE_LIGHT_DEVICE_TYPE = 35` / `0x23`, `BIKE_LIGHT_CHANNEL_PERIOD = 4084` counts / ~8.02 Hz).
• When an `ANTBikeRadarDevice` connects, it SHALL automatically instantiate and bind an `ANTBikeLightDevice` companion channel on Predefined Network slot 1 (`ANT_PLUS`), RF frequency `57`, Channel Type `BIDIRECTIONAL_SLAVE`, matching the radar's device number.
• Fallback to wildcard search (`ChannelId(0, 35, 0)`) SHALL be triggered strictly upon `EventCode.RX_SEARCH_TIMEOUT` or `EventCode.CHANNEL_CLOSED` (never on non-timeout events), and the active channel SHALL be closed before reconfiguring channel ID.
• During wildcard search, pairing and connection SHALL be restricted to matching the radar's `antDeviceNumber` and/or verified `manufacturerId` (Page `0x50`), preventing hijacking of third-party lights in group rides.
• The companion light channel SHALL NOT create a duplicate device entry in `DevicesDatabaseManager`. On radar teardown or disconnect, the companion channel SHALL release cleanly.
2. *Broadcast Decoding: Page 0x01 (Main Light State) & Page 0x02 (Light Capabilities) (`REQ-CON-033.2`)*:
• `ANTBikeLightDevice` SHALL decode Data Page `0x01`: Light Index (`0` = unassociated, `1..63` = assigned index), Light Type (`2` = Tail Light), current Beam/Flash mode (`0x00`=Off, `0x01`=Solid High, `0x05`=Peloton/Solid Low, `0x06`=Night Flash/Slow Flash, `0x07`=Day Flash/Fast Flash), and battery status.
• `ANTBikeLightDevice` SHALL decode Data Page `0x02`: bitmask of supported light modes.
• Discovered capabilities SHALL update `RadarLightController` and `RadarStateRepository`.
3. *Stateful 3-Step Handshake: Connect (Page 0x21), Mode Control (Page 0x22) & Disconnect (Page 0x20) (`REQ-CON-033.3`)*:
• *Step 1 (Connect Handshake, Page `0x21`)*: When Data Page `0x01` reports `Light Index == 0` (unassociated), `ANTBikeLightDevice` SHALL transmit an acknowledged Data Page `0x21` message assigning `Light Index = 1`, phone-derived Controller ID, and Light Type `2` (Tail Light). Mode setting commands SHALL NOT be transmitted until Page `0x01` confirms `Light Index == 1`.
• *Step 2 (Mode Settings Command, Page `0x22`)*: Upon receiving confirmation that `Light Index == 1`, `ANTBikeLightDevice` SHALL transmit acknowledged Data Page `0x22` containing `Light Index = 1`, incrementing sequence number, and the target mode byte mapped from `RadarLightMode` (`OFF = 0x00`, `SOLID = 0x01`, `PELOTON = 0x05`, `NIGHT_FLASH = 0x06`, `DAY_FLASH = 0x07`). Applied mode state SHALL NOT update on initial queueing; confirmation SHALL be gated on radio ACK (`EventCode.TRANSFER_TX_COMPLETED`) or Page `0x01` broadcast.
• *Step 3 (Disconnect Release, Page `0x20`)*: Upon sensor teardown or workout finalization, `ANTBikeLightDevice` SHALL transmit acknowledged Data Page `0x20` with `Light Index = 1` and Controller ID to release the peripheral back to unassociated state.
4. *Unified `RadarLightController` Abstraction (`REQ-CON-033.4`)*:
• `RadarLightController` SHALL decouple from concrete `BTLERadarDevice` via a common interface (`RadarLightDeviceClient`).
• Both BLE (`BTLERadarDevice`) and ANT+ (`ANTBikeLightDevice`) SHALL register as active light clients, ensuring identical operation for Cockpit quick-switch bottom sheets, workout auto-switch (`ATT-5102`), and traffic alerts.
5. *Fail-Safe Channel Isolation & Radar Telemetry Non-Interference (`REQ-CON-033.5`)*:
• Acknowledged transmissions, retries, or companion channel unavailability (e.g. radar-only models such as Garmin Varia RVR315) SHALL execute asynchronously and SHALL NOT block or degrade `ANTBikeRadarDevice` radar target parsing (Pages `0x30`/`0x31`) or the 3.5s starvation watchdog.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an active ANT+ radar whose companion channel initially broadcasts Data Page `0x01` with `Light Index = 0`,
• *When* the user or auto-light policy requests a light mode transition (`Day Flash`, `Peloton`, `Solid`, `Off`),
• *Then* `ANTBikeLightDevice` transmits Data Page `0x21` to establish association (`Light Index = 1`), and upon confirmation transmits Data Page `0x22` with the desired mode byte.
• *Given* an ANT+ radar tail light connected during a workout,
• *When* the workout starts and finishes with auto-light control enabled,
• *Then* the light automatically turns on at workout start and turns off/disconnects (`Page 0x20`) at workout finish without duplicate sensor entries in the database.
• *Given* a radar-only unit (e.g. Garmin Varia RVR315) with no companion light channel,
• *When* light connection times out or fails,
• *Then* radar target tracking proceeds uninterrupted, setting `isLightControlSupported = false`.

**Invariants**: Predefined Network slot 1 isolation; non-blocking asynchronous ACK transmission; zero database migrations or duplicate device rows; radar target telemetry and starvation watchdog independence; seamless UI parity across BLE and ANT+.

### REQ-CON-034: Environmental & Traffic-Adaptive Smart Tail Light Mode Automation [Verified]
- **Tests**: `TST-CON-034`
- **System Requirement(s)**: `SYSREQ-TRK-006`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `SmartRadarLightEngine.kt`, `SolarElevationCalculator.kt`, `RadarLightController.kt`, `RadarLightMode.kt`, `RadarStateRepository.kt`, `TuningPreferencesDataStore.kt`, `RadarSettingsSection.kt`, `strings_radar.xml`
- **Rationale**: Cyclists need their radar tail light to adapt dynamically to lighting conditions (daylight, tunnels, dusk, night) and approaching traffic threats without manual distraction. At night, lights must alert drivers without blinding them (anti-glare cap preventing 100 lm flash), while tunnels demand rapid activation (< 2s) from daytime modes. Ambient sensors on smartphones in jersey pockets or with screens turned off experience total darkness and must not falsely trigger tunnel modes. The system must establish a robust smart lighting engine utilizing pocket/screen-off sensor gating, astronomical solar elevation fallback, 3-stage threat escalation, and $\ge 1.5\text{ s}$ command rate-limiting (ATT-5104, Parent Epic ATT-1286, extending `REQ-CON-031`, `REQ-CON-032`, and `REQ-CON-033`):
1. *Sensor Gating & Pocket/Screen-Off Protection (`REQ-CON-034.1`)*:
• Ambient illuminance from `Sensor.TYPE_LIGHT` SHALL be processed ONLY when `PowerManager.isInteractive` is `true` (screen ON) AND `Sensor.TYPE_PROXIMITY` indicates `FAR` (or unoccluded).
• When the screen is OFF or proximity indicates `NEAR` (e.g. phone stowed in a jersey pocket or bag), ambient light values SHALL be ignored, and environmental profile determination SHALL fall back to astronomical solar elevation.
2. *Astronomical Solar Elevation Fallback (`REQ-CON-034.2`)*:
• `SolarElevationCalculator` SHALL compute the solar elevation angle $\alpha$ based on current GPS coordinates (`LATITUDE`, `LONGITUDE`) and epoch timestamp.
• The system SHALL classify solar elevation as `DAY` when $\alpha \ge -3.0^\circ$ and `DUSK_NIGHT` when $\alpha < -3.0^\circ$.
3. *Fast Tunnel Detection & Illuminance Hysteresis (`REQ-CON-034.3`)*:
• When sensor gating permits, a sudden drop in illuminance from $> 1000\text{ lx}$ to $< 50\text{ lx}$ sustained for $\ge 1.5\text{ s}$ SHALL immediately trigger tunnel mode (`SOLID` or `NIGHT_FLASH`), activating within $2\text{ s}$.
• Recovery back to daytime profile SHALL require illuminance $> 300\text{ lx}$ sustained for a $10\text{ s}$ hysteresis window.
4. *3-Stage Threat Escalation Matrix & Strict Anti-Glare Cap (`REQ-CON-034.4`)*:
• *Night / Dusk Profile*:
  - Stage 0 (No threat / `NONE`): `PELOTON` (8 lm, non-dazzling).
  - Stage 1 (Normal approach / `APPROACHING`): `SOLID` (25 lm).
  - Stage 2 (High threat / `FAST_APPROACHING` or vehicle `IN_RIDER_LANE` with low clearance): `NIGHT_FLASH` (40 lm, strictly capped; `DAY_FLASH` 100 lm is strictly prohibited at night to prevent blinding approaching motorists).
• *Daytime Profile*:
  - Stage 0: `OFF` (or `PELOTON`).
  - Stage 1: `SOLID` or `DAY_FLASH`.
  - Stage 2: `DAY_FLASH` (100 lm).
5. *Command Rate-Limiting & Post-Pass Cooldown Hysteresis (`REQ-CON-034.5`)*:
• Dispatched mode transitions via `RadarLightController` SHALL enforce a minimum interval of $\ge 1.5\text{ s}$ between hardware writes to protect BLE and ANT+ message queues.
• Following threat de-escalation back to `NONE`, the engine SHALL enforce a $3\text{--}5\text{ s}$ cooldown hysteresis before stepping down to Stage 0.
6. *Settings Preference, Mode Integration & 9-Language Localization Parity (`REQ-CON-034.6`)*:
• Smart light automation SHALL be integrated into the unified `RadarLightControlMode.SMART_AUTOMATION` setting in `TuningPreferencesDataStore`. Legacy preference `radarSmartLightAutomation` SHALL be migrated seamlessly and retained for downgrade compatibility.
• `RadarSettingsSection.kt` and mode descriptions SHALL maintain 100% localization parity across EN, DE, ES, FR, IT, JA, NL, PL, PT.

**Acceptance Criteria (Given-When-Then)**:
• *Given* Smart Tail Light Automation enabled during daytime,
• *When* ambient light drops from $3000\text{ lx}$ to $20\text{ lx}$ while screen is ON and proximity is FAR (tunnel entry),
• *Then* `SmartRadarLightEngine` switches the tail light to tunnel mode within $2\text{ s}$, and recovers to daytime mode $10\text{ s}$ after exiting into sunlight.
• *Given* the phone stowed in a dark jersey pocket ($0\text{ lx}$) during daytime ($\alpha \ge -3.0^\circ$),
• *When* proximity is NEAR or screen is OFF,
• *Then* `SmartRadarLightEngine` ignores the $0\text{ lx}$ reading and maintains the daytime lighting profile.
• *Given* the Night/Dusk profile active at Stage 0 (`PELOTON`),
• *When* a fast-approaching vehicle is detected (`FAST_APPROACHING`),
• *Then* the light escalates to `NIGHT_FLASH` (40 lm) and never to `DAY_FLASH` (100 lm), enforcing a $\ge 1.5\text{ s}$ interval between mode changes.

**Invariants**: Strict night anti-glare cap; pocket and screen-off false trigger immunity; $\ge 1.5\text{ s}$ command rate-limiting; StVZO mode pruning compliance; zero SQLite migrations.

### REQ-CON-035: Smartphone IMU/GPS Deceleration Brake-Light Trigger for BLE & ANT+ (0x23) Radar Tail Lights [Verified]
- **Tests**: `TST-CON-035`
- **System Requirement(s)**: `SYSREQ-TRK-002`, `SYSREQ-TRK-007`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `SmartBrakeLightDetector.kt`, `RadarLightController.kt`, `RadarLightMode.kt`, `TuningPreferencesDataStore.kt`, `RadarSettingsSection.kt`, `strings_radar.xml`
- **Rationale**: Cycling radar tail lights lacking internal brake sensors (e.g. Garmin Varia RTL515, RTL516, RTL510, Bryton Gardia R300L, Magene L508) cannot warn approaching traffic or group ride partners during emergency or sudden braking. Smartphone devices mounted on handlebars or carried during rides feature high-frequency IMU sensors (`Sensor.TYPE_LINEAR_ACCELERATION`, `Sensor.TYPE_GRAVITY`) and GPS/wheel-speed telemetry. The system provides an automated software brake-light trigger that fuses linear deceleration and attitude compensation, rejects road shocks/potholes, immediately overrides tail light rate-limiting with high-visibility illumination (`SOLID` or `DAY_FLASH`), preserves a 2.0s hold window, and automatically bypasses when radar hardware with onboard brake sensing (Garmin Varia RearVue 820) is detected (ATT-5121, Parent Epic ATT-1286, extending `REQ-CON-031`, `REQ-CON-033`, and `REQ-CON-034`):
1. *Sensor Fusion Deceleration Trigger & Sustained Threshold (`REQ-CON-035.1`)*:
• `SmartBrakeLightDetector` SHALL process 3-axis linear acceleration from `Sensor.TYPE_LINEAR_ACCELERATION` ($\vec{a}_{\text{lin}}$) attitude-compensated using `Sensor.TYPE_GRAVITY` ($\hat{g}$), projecting forward longitudinal deceleration $a_{\text{long}} = \vec{a}_{\text{lin}} \cdot \hat{f}$ along the travel axis.
• A Brake Event SHALL be triggered when forward deceleration $a \le -2.0\text{ m/s}^2$ is sustained continuously for $\ge 250\text{ ms}$ while current riding speed $v \ge 2.5\text{ m/s}$ ($9\text{ km/h}$) and speed derivative $dv/dt \le 0$.
2. *Pothole & Vertical Shock Rejection (`REQ-CON-035.2`)*:
• High-frequency vertical acceleration spikes ($|a_v| = |\vec{a}_{\text{lin}} \cdot \hat{g}| > 4.0\text{ m/s}^2$) caused by road bumps, expansion joints, or potholes without sustained longitudinal deceleration ($a_{\text{long}} > -2.0\text{ m/s}^2$) SHALL NOT trigger a Brake Event.
3. *Immediate Priority Override & 2.0s Post-Brake Hold Window (`REQ-CON-035.3`)*:
• Upon a confirmed Brake Event, `RadarLightController` SHALL immediately override `SmartRadarLightEngine` rate limits and command the active radar peripheral to brake mode (`DAY_FLASH` 100 lm in daytime, or `SOLID` 25 lm).
• The brake illumination SHALL be held continuously throughout the deceleration duration plus a $2.0\text{ s}$ post-brake hold window after deceleration ceases ($a > -2.0\text{ m/s}^2$).
• Upon expiration of the $2.0\text{ s}$ hold window, `RadarLightController` SHALL smoothly restore the tail light to its pre-brake mode (`preBrakeMode`), resuming background `SmartRadarLightEngine` evaluation.
4. *StVZO & Night Anti-Glare Mode Clamping Invariant (`REQ-CON-035.4`)*:
• In strict compliance with `REQ-CON-031.2`, `REQ-CON-034.4`, and StVZO regulations, if connected hardware is StVZO-certified (`isStvzo == true`) OR the ambient environment is dark/night/tunnel (`SmartRadarLightEngine.isTunnelActive == true` or solar profile `DUSK_NIGHT`), the brake mode command SHALL be clamped to steady `RadarLightMode.SOLID` (25 lm), strictly prohibiting `DAY_FLASH` (100 lm) or any flashing mode at night to prevent blinding trailing motorists.
5. *Hardware Brake Sensor Auto-Bypass (`REQ-CON-035.5`)*:
• When the connected radar peripheral is identified as having an onboard hardware brake sensor—specifically Garmin Varia RearVue 820 (`010-03180-00` or `010-03180-10`) identified via BLE Model Number `0x2A24` or ANT+ Page `0x50` Product ID—software deceleration triggering SHALL be automatically bypassed (defaulted to disabled) to prevent redundant actuation, with manual override permitted in Settings.
• Auto-bypass status SHALL persist across sequential workout sessions while the hardware device remains connected; stopping a workout SHALL reset transient motion state without resetting the hardware auto-bypass flag.
6. *Settings Preference & 9-Language Localization Parity (`REQ-CON-035.6`)*:
• `TuningPreferencesDataStore` SHALL persist preference `radarBrakeLightEnabled` (`Boolean`, default `true`, auto-bypassed for RearVue 820).
• `RadarSettingsSection.kt` SHALL expose a dedicated toggle and status description with 100% localization parity across EN, DE, ES, FR, IT, JA, NL, PL, PT in `strings_radar.xml`.
7. *Active Workout Lifecycle Management & Sensor Conservation (`REQ-CON-035.7`)*:
• `SmartBrakeLightDetector` SHALL register Android `SensorEventListener` (`Sensor.TYPE_LINEAR_ACCELERATION` and `Sensor.TYPE_GRAVITY`) exclusively during active cycling tracking sessions when radar light control is connected and enabled.
• Sensor listeners SHALL be immediately unregistered, any active brake light immediately reverted to `preBrakeMode` (including restoring `OFF` when `preBrakeMode == RadarLightMode.OFF`), and any pending post-brake hold cancelled upon workout pause, stop, or service destruction to prevent battery drain and prevent tail light resuscitation.

**Acceptance Criteria (Given-When-Then)**:
• *Given* Software Brake Light enabled and tail light in `PELOTON` (8 lm) mode at $25\text{ km/h}$,
• *When* the cyclist brakes hard ($a \le -2.0\text{ m/s}^2$ for $\ge 250\text{ ms}$),
• *Then* `RadarLightController` immediately commands brake mode (`DAY_FLASH` or `SOLID`) overriding normal rate limits, holds through braking, and restores `PELOTON` exactly $2.0\text{ s}$ after braking ends.
• *Given* the cyclist rides over a pothole at constant speed ($25\text{ km/h}$) causing a vertical acceleration spike ($|a_v| > 5.0\text{ m/s}^2$),
• *When* longitudinal deceleration does not exceed $-2.0\text{ m/s}^2$ for $250\text{ ms}$,
• *Then* `SmartBrakeLightDetector` rejects the shock and does not trigger the brake light.
• *Given* an StVZO-certified radar tail light connected,
• *When* a brake event occurs,
• *Then* `RadarLightController` clamps the brake mode to `SOLID` and never triggers a flashing mode.
• *Given* a Garmin Varia RearVue 820 connected,
• *When* device identification completes,
• *Then* software brake triggering is automatically bypassed to defer to the peripheral's hardware brake sensor.
• *Given* an active cycling workout with tail light in `OFF` mode (`RadarLightMode.OFF`),
• *When* the cyclist decelerates hard triggering a brake light event and the workout pauses,
• *Then* `RadarLightController` immediately reverts the tail light to `preBrakeMode` (`OFF`), clearing active brake state and cancelling pending holds.
• *Given* a connected Garmin Varia RearVue 820 with hardware brake sensing (`isAutoBypassed == true`),
• *When* a workout is stopped and a subsequent cycling workout is started without disconnecting the peripheral,
• *Then* `SmartBrakeLightDetector.isAutoBypassed` remains `true` and smartphone IMU sensor listeners are NOT registered.

**Invariants**: StVZO flashing prohibition compliance; road shock/pothole immunity; 2.0s hold window with exact pre-brake mode restoration; zero SQLite schema modifications; 100% 9-language translation parity.

### REQ-CON-036: Resilient Mid-Workout BLE Peripheral Reconnection, Scan-Quota Throttling & Hardware Auto-Connect Architecture [Verified]
- **Tests**: `TST-CON-036`
- **System Requirement(s)**: `SYSREQ-TRK-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `MyBTLEDevice.java`, `DeviceManager.java`
- **Rationale**: Mid-workout BLE disconnections caused by RF body-shadowing or momentary signal loss must not permanently abandon reconnection when a single search timeout expires. Peripheral drivers must persist retry chains with exponential backoff and hardware autoConnect while preserving battery bounding for never-seen offline sensors at startup (ATT-7755, Parent Epic ATT-5910, extending REQ-CON-020 and REQ-CON-023).
- **Description**:
1. *Continuous Mid-Session Reconnection Invariant (`REQ-CON-036.1`)*:
• `MyBTLEDevice` SHALL track whether the device has successfully connected in the current session (`mHasConnectedInSession`) and/or whether workout tracking is active (`TrackingMode.TRACKING` / `PAUSED`).
• While initial startup search for never-seen offline sensors MUST continue to terminate after `mSearchTimeoutRunnable` and bounded `mMyRemoteDeviceTries` (conserving battery), a mid-session disconnect of a previously connected peripheral (`!mIsShutDown`) SHALL NEVER abandon reconnection upon search timeout expiration. Upon timeout expiration without data, it SHALL reschedule `mReconnectRunnable` with exponential backoff (1s up to 16s) until reconnected or shut down.
2. *Hardware-Offloaded `autoConnect = true` & Direct Connection Resilience (`REQ-CON-036.2`)*:
• For reconnecting an already-known / session-connected BLE peripheral, `MyBTLEDevice` SHALL maintain a persistent controller-level GATT connection request (`connectGatt(mContext, /* autoConnect = */ true, mGattCallback, BluetoothDevice.TRANSPORT_LE)`) so the Bluetooth controller automatically establishes connection upon receiving the peripheral's advertisement without hammering active scanner windows.
3. *Sliding-Window BLE Scan Quota Throttling & Safe Fallback (`REQ-CON-036.3`)*:
• `MyBTLEDevice` SHALL enforce sliding-window scan rate throttling (maximum 4 scans per 30 seconds) to comply with Android framework BLE scanner limits (preventing `BluetoothLeScanner` unregistration errors).
• When scan assistance is throttled, unavailable, or encounters `onScanFailed`, `MyBTLEDevice` SHALL fall back immediately to direct/auto `connectGatt` without stranding the state machine.
4. *Session Re-Registration & State Machine Hygiene (`REQ-CON-036.4`)*:
• Upon successful reconnection (`STATE_CONNECTED` -> `onServicesDiscovered`), `MyBTLEDevice` SHALL re-discover services, re-enable characteristic notifications (CCCD), re-register sensors with `MySensorManager`, and reset backoff delay to `INITIAL_RECONNECT_DELAY_MS`.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an active workout tracking session with a connected BLE heart rate monitor (e.g. Polar H10),
• *When* an RF body-shadowing disconnect occurs (LSTO `HCI reason = 8`) and no advertisement is received during the initial 5-second search window,
• *Then* `MyBTLEDevice` does not abandon reconnection; it reschedules reconnection with exponential backoff, maintains auto-connect, and reconnects as soon as the peripheral reappears.
• *Given* a paired sensor that is offline during app startup,
• *When* the startup discovery search queue exhausts its configured retry attempts,
• *Then* `DeviceManager` and `MyBTLEDevice` terminate searching cleanly to conserve battery.
• *Given* multiple rapid reconnect cycles within 30 seconds,
• *When* BLE scan start is requested,
• *Then* scan quota throttling limits scanner invocations to <= 4 per 30 seconds and falls back to direct `connectGatt`.

**Invariants**: Offline sensor startup battery bounding preserved; thread safety under `mGattLock` preserved; zero idle battery regression; 100% test pass rate.

### REQ-CON-037: ANT+ Bike Radar Cold-Start Channel Acquisition and UsbAntService Race Resilience [Verified]
- **Tests**: `TST-CON-037`
- **System Requirement(s)**: `SYSREQ-TRK-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `AntChannelHelper.kt`, `ANTBikeRadarDevice.kt`, `ANTSearchForNewDevicesEngineMultiDeviceSearch.java`
- **Rationale**: When an external USB ANT+ stick is plugged in, `AntRadioService` cold-starts `UsbAntService` asynchronously on a background executor. Initial channel acquisition attempts via `AntChannelHelper.acquireAntPlusChannel()` immediately throw `ChannelNotAvailableException` (`SERVICE_INITIALIZING` / `NO_ADAPTERS_EXIST` or zero available channels). The system must register a broadcast receiver for `AntChannelProvider.ACTION_CHANNEL_PROVIDER_STATE_CHANGED` with `ContextCompat.RECEIVER_EXPORTED`, execute bounded interval retry backoff (up to 5 retries spaced 1000ms apart with 10s overall timeout), and automatically acquire the channel once channels become available, ensuring clean unregistration upon teardown (ATT-7546, Parent Epic ATT-1286, extending `REQ-CON-032`):
- **Description**:
  1. *Shared Asynchronous Channel Acquisition Engine (`REQ-CON-037.1`)*:
     - `AntChannelHelper` SHALL provide an asynchronous channel acquisition facility (`acquireAntPlusChannelAsync`) returning an `AcquisitionCancellationHandle`.
     - Upon invocation, it SHALL attempt immediate channel acquisition. If channels are available (`provider.getNumChannelsAvailable() > 0`), it SHALL acquire the channel and deliver it via `onChannelAcquired(channel)`.
  2. *Cold-Start State Observation & Bounded Backoff (`REQ-CON-037.2`)*:
     - If initial acquisition fails with `ChannelNotAvailableException` indicating `SERVICE_INITIALIZING` or `NO_ADAPTERS_EXIST` (or `getNumChannelsAvailable() == 0`), the engine SHALL register a `BroadcastReceiver` for `AntChannelProvider.ACTION_CHANNEL_PROVIDER_STATE_CHANGED` using `ContextCompat.RECEIVER_EXPORTED`.
     - The engine SHALL schedule periodic retry attempts (1000ms interval, up to 5 retries) and enforce a 10-second overall timeout.
     - When `ACTION_CHANNEL_PROVIDER_STATE_CHANGED` is received or a retry timer fires, the engine SHALL verify `provider.getNumChannelsAvailable() > 0` before attempting `acquireAntPlusChannel`.
     - Upon successful acquisition, the receiver and retry timers SHALL be unregistered and `onChannelAcquired(channel)` SHALL be invoked.
     - If the 10-second timeout expires or an unrecoverable exception occurs, the receiver and timers SHALL be unregistered and `onAcquisitionFailed(exception)` SHALL be invoked.
  3. *Clean Lifecycle Teardown & Unregistration (`REQ-CON-037.3`)*:
     - In `ANTSearchForNewDevicesEngineMultiDeviceSearch`, invocation of `stopAsyncSearch()` or `onServiceDisconnected()` SHALL invoke `cancel()` on any pending channel acquisition handle.
     - In `ANTBikeRadarDevice`, invocation of `shutDown()`, `onWatchdogTimeout()`, or `onServiceDisconnected()` SHALL invoke `cancel()` on any pending channel acquisition handle.
  4. *Security & Broadcast Spoofing Guard (`REQ-CON-037.4`)*:
     - The broadcast receiver SHALL treat `ACTION_CHANNEL_PROVIDER_STATE_CHANGED` solely as an event notification and SHALL query the authentic bound `AntChannelProvider` IPC interface for channel availability, never relying on untrusted intent extras.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: `REQ-CON-032.1` and `REQ-CON-032.5` targeting `AntChannelHelper.kt`, `ANTBikeRadarDevice.kt`, and `ANTSearchForNewDevicesEngineMultiDeviceSearch.java`.
2. *Historical Origin & Commit Trace*: Sprint 2026-46.3 (`ATT-5084`).
3. *Root Reason for Existing Formulation*: Assumed synchronous channel availability upon `onServiceConnected()` (valid for built-in SOC ANT chips, but races with USB ANT+ stick asynchronous driver initialization).
4. *Preservation of Core Invariants*: Predefined Network Slot 1 (`ANT_PLUS`) isolation, channel parameters (4084 period, RF 57, device type 40), and 3.5s starvation watchdog remain 100% preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an external USB ANT+ stick plugged in and `AntRadioService` cold-starting,
• *When* `ANTBikeRadarDevice` or `ANTSearchForNewDevicesEngineMultiDeviceSearch` attempts channel acquisition and encounters `SERVICE_INITIALIZING` or `NO_ADAPTERS_EXIST`,
• *Then* the acquisition engine registers a receiver for `ACTION_CHANNEL_PROVIDER_STATE_CHANGED` with `ContextCompat.RECEIVER_EXPORTED` and schedules 1000ms retry backoff.
• *Given* an active waiting acquisition session,
• *When* `UsbAntService` completes initialization and broadcasts `ACTION_CHANNEL_PROVIDER_STATE_CHANGED` or a retry fires with available channels,
• *Then* `AntChannel` is acquired on Predefined Network slot 1, the receiver is unregistered, and `onChannelAcquired(channel)` is invoked.
• *Given* channels remain unavailable for 10 seconds,
• *When* the overall timeout expires,
• *Then* the receiver is cleanly unregistered and `onAcquisitionFailed(exception)` is invoked without unhandled crashes.
• *Given* an ongoing acquisition attempt,
• *When* the user stops search (`stopAsyncSearch()`) or the device is shut down (`shutDown()`),
• *Then* `cancel()` unregisters the receiver and removes all pending handler callbacks immediately.

**Invariants**: Predefined Network Slot 1 isolation; zero regression on BLE radar or standard ANT PCC devices; memory leak prevention via deterministic unregistration; thread safety on MainLooper.

### REQ-CON-038: ANT+ Bike Radar Continuous Discovery, Channel Event Re-Opening & ExtendedData SDK Parsing [Verified]
- **Tests**: `TST-CON-038`
- **System Requirement(s)**: `SYSREQ-TRK-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `AntChannelHelper.kt`, `ANTSearchForNewDevicesEngineMultiDeviceSearch.java`, `ANTBikeRadarDevice.kt`
- **Rationale**: When searching for or tracking ANT+ bike radar units, slave channels automatically close after 25s (`LowPrioritySearchTimeout.TWENTY_FIVE_SECONDS`) with `EVENT_RX_SEARCH_TIMEOUT` and `EVENT_CHANNEL_CLOSED`. The system must observe `CHANNEL_EVENT` messages, automatically re-open the channel while search remains active, utilize `ExtendedAssignment(BACKGROUND_SCANNING)` where supported by adapter capabilities, gracefully handle `AntCommandFailedException` on `setAdapterWideLibConfig()`, and unpack extended data (`ChannelId` and `Rssi`) through authentic ANT SDK `DataMessage` abstractions (ATT-7547, Parent Epic ATT-1286, extending `REQ-CON-032` and `REQ-CON-037`):
- **Description**:
  1. *Continuous Radar Discovery & Channel Event Handling (`REQ-CON-038.1`)*:
     - In `ANTSearchForNewDevicesEngineMultiDeviceSearch`, incoming `MessageFromAntType.CHANNEL_EVENT` messages SHALL be decoded via `ChannelEventMessage`.
     - When `eventCode` is `EventCode.RX_SEARCH_TIMEOUT` or `EventCode.CHANNEL_CLOSED` and `mIsRadarSearchActive == true`, `mRadarAntChannel.open()` SHALL be invoked to maintain continuous discovery.
  2. *Tracking Channel Search Re-Opening (`REQ-CON-038.2`)*:
     - In `ANTBikeRadarDevice`, when `isSearching == true` and `CHANNEL_EVENT` reports `RX_SEARCH_TIMEOUT` or `CHANNEL_CLOSED`, `antChannel.open()` SHALL be invoked so pairing and connecting to a newly switched-on radar unit is not silently abandoned after 25 seconds.
  3. *Adapter Background Scanning Assignment (`REQ-CON-038.3`)*:
     - When configuring the radar discovery channel, `AntChannelHelper` SHALL check if the adapter supports background scanning via `channel.getCapabilities().hasBackgroundScanning()`.
     - If supported, the channel SHALL be assigned with `ExtendedAssignment` enabling background scanning. If unsupported or rejected, assignment SHALL fall back gracefully to standard `ChannelType.BIDIRECTIONAL_SLAVE`.
  4. *Safe Adapter-Wide LibConfig Handling (`REQ-CON-038.4`)*:
     - In both `ANTSearchForNewDevicesEngineMultiDeviceSearch` and `ANTBikeRadarDevice`, calls to `setAdapterWideLibConfig()` SHALL catch `AntCommandFailedException`, logging a warning and proceeding with channel configuration rather than aborting connection setup when another channel already configured the adapter.
  5. *Standardized Extended Data & RSSI Extraction (`REQ-CON-038.5`)*:
     - Incoming ANT messages SHALL be handled uniformly for both `BROADCAST_DATA` and `ACKNOWLEDGED_DATA` using `DataMessage`.
     - When `msg.hasExtendedData()` is true, `ChannelId.getDeviceNumber()` SHALL be extracted, and if `msg.getExtendedData().hasRssi()` is true, `Rssi.getRssiValue()` SHALL be forwarded to `onNewDeviceFound(...)`.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: `REQ-CON-032.2` and `REQ-CON-032.5` targeting `AntChannelHelper.kt`, `ANTBikeRadarDevice.kt`, and `ANTSearchForNewDevicesEngineMultiDeviceSearch.java`.
2. *Historical Origin & Commit Trace*: Sprint 2026-46.3 (`ATT-5084`).
3. *Root Reason for Existing Formulation*: Assumed wildcard slave channel remains open indefinitely and `setAdapterWideLibConfig()` always succeeds on an exclusive adapter.
4. *Preservation of Core Invariants*: Predefined Network Slot 1 (`ANT_PLUS`) isolation, channel parameters (4084 period, RF 57, device type 40), and 3.5s starvation watchdog remain 100% preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an active ANT+ radar search or device tracking session,
• *When* the 25-second slave search timeout expires emitting `RX_SEARCH_TIMEOUT` or `CHANNEL_CLOSED`,
• *Then* the channel event handler automatically re-opens the channel without user intervention while search is active.
• *Given* an ANT adapter supporting background scanning capabilities,
• *When* radar discovery starts,
• *Then* the channel is assigned with `ExtendedAssignment` enabling background scanning.
• *Given* an adapter where another channel already configured adapter-wide lib config,
• *When* `setAdapterWideLibConfig()` throws `AntCommandFailedException`,
• *Then* the exception is caught, logged as a warning, and channel configuration completes successfully.
• *Given* an incoming `BROADCAST_DATA` or `ACKNOWLEDGED_DATA` message containing extended data and RSSI,
• *When* parsed by the discovery engine,
• *Then* `deviceNumber` and real RSSI values are extracted and reported to `onNewDeviceFound(...)`.

**Invariants**: Predefined Network Slot 1 isolation; backward compatibility with adapters lacking background scanning; zero disruption to concurrently open ANT+ channels.

### REQ-CON-039: ANT+ Bike Radar Shutdown Cleanup, MainLooper Thread Serialization & Channel-Close Reconnect [Verified]
- **Tests**: `TST-CON-039`
- **System Requirement(s)**: `SYSREQ-TRK-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ANTBikeRadarDevice.kt`
- **Rationale**: When an ANT+ Bike Radar device is shut down, all active target maps, sensor values, and `RadarStateRepository` states must be cleanly reset to prevent ghost vehicles from lingering in downstream Cockpit overlays. Concurrently, ANT message ingestion runs on the IPC binder thread while starvation watchdog timers and shutdown routines run on the main thread; message processing must be serialized onto `Handler(Looper.getMainLooper())` to avoid race conditions. Furthermore, if tracking channel connection drops or the 25-second slave search timeout expires, the device must re-open the channel automatically to resume tracking (ATT-7576, Parent Epic ATT-1286, extending `REQ-CON-032`, `REQ-CON-037`, and `REQ-CON-038`):
- **Description**:
  1. *Clean Shutdown State & Repository Disconnect (`REQ-CON-039.1`)*:
     - In `ANTBikeRadarDevice.shutDown()`, the device SHALL mark `isShutDown = true`, invoke `handler.removeCallbacksAndMessages(null)` to cancel pending runnables and watchdogs, clear `activeTargets`, and publish `RadarState` with `RadarConnectionState.DISCONNECTED`, `ThreatLevel.NONE`, and empty targets to `RadarStateRepository`.
     - `resetSensorsToClear()` SHALL be invoked to clear all scalar sensor values.
  2. *MainLooper Thread Serialization for ANT Message Ingestion (`REQ-CON-039.2`)*:
     - In `ANTBikeRadarDevice.channelEventHandler`, incoming `BROADCAST_DATA` and `ACKNOWLEDGED_DATA` messages received on the ANT binder thread SHALL clone their payload (`payload.clone()`) and dispatch `decodeBroadcastData` onto `handler` (`Looper.getMainLooper()`).
     - State mutations (`activeTargets`, `RadarStateRepository.updateState()`, `windowAggregator`, and `MySensor.newValue()`) SHALL execute exclusively on the main thread, eliminating thread concurrency races with `onWatchdogTimeout()` and `shutDown()`.
     - In `channelEventHandler.onChannelDeath()`, `onWatchdogTimeout()` SHALL also be posted to `handler`.
  3. *Tracking Mode Channel-Close Reconnect (`REQ-CON-039.3`)*:
     - In `ANTBikeRadarDevice.channelEventHandler`, when `MessageFromAntType.CHANNEL_EVENT` reports `EventCode.RX_SEARCH_TIMEOUT` or `EventCode.CHANNEL_CLOSED`, if `!isShutDown` and `antChannel != null`, the event handler SHALL dispatch a channel re-open request (`antChannel.open()`) via `handler`.
     - This re-open SHALL occur regardless of whether `isSearching` is true or false, allowing the radar channel to automatically recover and resume tracking after a 25-second slave search timeout or transient radio drop.
  4. *Shutdown Guard on Late-Arriving Messages (`REQ-CON-039.4`)*:
     - Once `shutDown()` has been invoked (`isShutDown == true`), all callbacks posted to `handler` and any late-arriving ANT messages SHALL be dropped immediately without modifying state, touching sensors, or re-opening `antChannel`.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: `REQ-CON-032.2` & `REQ-CON-038.2` targeting `ANTBikeRadarDevice.kt`.
2. *Historical Origin & Commit Trace*: Sprints 2026-46.3 (`ATT-5084`) and 2026-46.6 (`ATT-7547`).
3. *Root Reason for Existing Formulation*: Scoped channel re-open strictly to initial discovery search (`isSearching == true`) to avoid interference with tracking, overlooking that a 25s tracking loss also closes the slave channel.
4. *Preservation of Core Invariants*: Predefined Network Slot 1 isolation, 3.5s starvation watchdog, and strict sensor decoupling remain intact.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `ANTBikeRadarDevice.shutDown()` is called while targets are active,
• *When* shutdown completes,
• *Then* `activeTargets` is cleared and `RadarStateRepository` transitions to `DISCONNECTED` with empty targets.
• *Given* concurrent ANT+ broadcast packets on the binder thread and watchdog timeout on main,
• *When* messages are received,
• *Then* payload bytes are cloned and decoded sequentially on `Handler(Looper.getMainLooper())` without race conditions.
• *Given* an active tracking session (`isSearching == false`),
• *When* `EVENT_RX_SEARCH_TIMEOUT` or `EVENT_CHANNEL_CLOSED` is received,
• *Then* the channel event handler dispatches `antChannel.open()` to re-arm tracking.
• *Given* `shutDown()` has executed,
• *When* late ANT events arrive,
• *Then* they are ignored without re-opening channels or emitting state changes.

**Invariants**: Predefined Network Slot 1 isolation; thread safety via single-threaded MainLooper serialization; zero memory leaks or unhandled exceptions on shutdown.

### REQ-CON-040: ANT+ Radar Track Identity Continuity, 0-Bin Target Ingestion & Rolling Window Latch Preservation [Verified]
- **Tests**: `TST-CON-040`
- **System Requirement(s)**: `SYSREQ-TRK-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ANTBikeRadarDevice.kt`, `RadarWindowAggregator.kt`, `BTLERadarDevice.java`
- **Rationale**: In the ANT+ Bike Radar device profile (0x28), targets are reported sorted by proximity across Data Pages 0x30/0x31. When a leading vehicle overtakes and passes the cyclist, trailing vehicles shift to lower slot indices (e.g., slot 1 -> slot 0). Using raw slot indices as track IDs causes track identity churn, leading `RadarWindowAggregator` to prematurely count passes and subsequently double-count vehicles. Furthermore, filtering out `rawRange == 0` truncates targets in the critical 0-bin ($< 3.125\text{ m}$) right at the overtake point and prevents close-pass lateral clearance ($\le 3.0\text{ m}$) from latching. In addition, calling `sampleAndResetWindow()` per packet wipes `latchedPassingDistance` before 1 Hz database sampling. The system must establish range-continuity track association, accept 0-bin targets at $0.0\text{ m}$, preserve latched passing clearances over the 1,000 ms rolling window, and gate scalar sensor sampling on a 1-second cadence (ATT-7578, Parent Epic ATT-1286, extending `REQ-CON-028` and `REQ-CON-032`):
- **Description**:
  1. *Stable Track Identity via Range-Continuity Matching (`REQ-CON-040.1`)*:
     - In `ANTBikeRadarDevice.kt`, incoming targets decoded from Data Pages `0x30` and `0x31` SHALL NOT use raw slot indices (`baseId + i`) as persistent track IDs.
     - The device SHALL maintain an active track registry and associate incoming targets to existing tracks using range-continuity matching: an incoming target matches an unassigned active track if its range $r_{new} \in [r_{old} - 16.0\text{ m}, r_{old} + 4.0\text{ m}]$, selecting the candidate with minimal $|r_{new} - r_{old}|$.
     - Unmatched incoming targets SHALL be assigned a novel unique `trackId`. Unmatched active tracks from the reporting page bank SHALL be removed. When a closer vehicle passes and slot indices shift, trailing vehicles SHALL retain their unique track ID, ensuring `RadarWindowAggregator` increments vehicle pass count strictly once per passing vehicle.
  2. *0-Bin Target Ingestion ($< 3.125\text{ m}$ Range) (`REQ-CON-040.2`)*:
     - In `ANTBikeRadarDevice.kt`, targets with `threatLevelBits > 0` and `rawRange == 0` SHALL be accepted as valid targets at $0.0\text{ m}$ distance rather than dropped by a defensive `rawRange > 0` filter.
     - Targets at $0.0\text{ m}$ with lateral offset SHALL satisfy the longitudinal proximity threshold ($\le 3.0\text{ m}$), enabling `minPassingLateral` to be latched in `RadarWindowAggregator`.
  3. *1,000 ms Window Latch Preservation for Passing Distance (`REQ-CON-040.3`)*:
     - In `RadarWindowAggregator.kt`, `latchedPassingDistance` SHALL be timestamped upon vehicle exit and preserved across successive frames for the duration of the 1,000 ms rolling latch window (`WINDOW_DURATION_MS = 1000L`).
     - Calling `sampleAndResetWindow(nowMs)` within 1,000 ms of target exit SHALL return `latchedPassingDistance` non-null, and `latchedPassingDistance` SHALL decay to `null` strictly when `nowMs - latchedPassingDistanceTimestampMs > WINDOW_DURATION_MS`.
  4. *1 Hz Driver Gating for Scalar Metric Sampling (`REQ-CON-040.4`)*:
     - In both `ANTBikeRadarDevice.kt` and `BTLERadarDevice.java`, invocation of `sampleAndResetWindow()` and scalar sensor `.newValue()` updates SHALL be gated on a 1-second cadence ($\Delta t \ge 1000\text{ ms}$) rather than executed per high-rate (4–8 Hz) packet.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: `REQ-CON-032.3` (Data Page 0x30/0x31 bit unpacking) and `REQ-CON-028.5` (Scalar 1 Hz latch aggregator) in `docs/requirements/req_tracking_cockpit.md`.
2. *Historical Origin & Commit Trace*: Sprints 2026-46.3 (`ATT-5083`, `ATT-5084`) and 2026-46.4 (`ATT-6700`).
3. *Root Reason for Existing Formulation*: In `ATT-5084`, `targetId = baseId + i` assumed slot assignments were static tracks, unaware that ANT+ devices dynamically sort targets by proximity. `rawRange > 0` was defensive against unpopulated payload bytes. In `ATT-6700`, `sampleAndResetWindow()` was intended for 1 Hz polling, but drivers called it per packet, while `latchedPassingDistance` lacked windowed decay.
4. *Preservation of Core Invariants*: Predefined Network Slot 1 isolation; 3.5s starvation watchdog; Rule 1.8 constructor parity; sensor decoupling; 100% 9-language localization parity.

**Acceptance Criteria (Given-When-Then)**:
• *Given* two approaching vehicles where the closest passes and slot indices shift,
• *When* `ANTBikeRadarDevice` decodes consecutive frames,
• *Then* the remaining vehicle retains its track identity and only one pass is counted.
• *Given* an ANT+ target frame with `threatLevelBits > 0` and `rawRange == 0`,
• *When* decoded by `ANTBikeRadarDevice`,
• *Then* the vehicle is retained at `0.0m` range and its lateral passing clearance is recorded.
• *Given* 8 Hz radar packets,
• *When* `RadarWindowAggregator` is sampled,
• *Then* `latchedPassingDistance` is preserved across frames within the 1-second window.
• *Given* rapid 8 Hz radar packets in `ANTBikeRadarDevice` and `BTLERadarDevice`,
• *When* packets arrive,
• *Then* `sampleAndResetWindow()` and scalar sensor updates execute at a 1-second cadence.

**Invariants**: Predefined Network Slot 1 isolation; thread safety via single-threaded MainLooper serialization; zero memory leaks or unhandled exceptions on shutdown; 100% test pass rate.

### REQ-CON-041: Concurrent Radar Source Arbitration & Multi-Transport State Decoupling [Verified]
- **Tests**: `TST-CON-041`
- **System Requirement(s)**: `SYSREQ-TRK-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `RadarState.kt`, `RadarStateRepository.kt`, `ANTBikeRadarDevice.kt`, `BTLERadarDevice.java`
- **Rationale**: Dual-protocol cycling rearview radars (e.g., Garmin Varia RTL515, RearVue 820) broadcast telemetry over Bluetooth LE and ANT+ concurrently. If a cyclist pairs both transports in the application, unarbitrated updates in `RadarStateRepository` cause high-frequency target clobbering, jitter in Cockpit overlays, and erroneous disconnect alerts when one transport experiences transient packet starvation while the other is healthy. Furthermore, drivers inspecting global state for link health misreport their own connectivity. The system must establish deterministic source priority arbitration (`BLE` > `ANT_PLUS`), isolate watchdog disconnect states, provide per-source state inspection, and scope driver link telemetry strictly to its own transport (ATT-7575, updated ATT-8672, Parent Epic ATT-1286, extending `REQ-CON-028` and `REQ-CON-032`):
- **Description**:
  1. *RadarSource Classification & Priority Hierarchy (`REQ-CON-041.1`)*:
     - The system SHALL define `RadarSource` enum (`NONE`, `ANT_PLUS`, `BLE`) with priority order `BLE` (3) > `ANT_PLUS` (2) > `NONE` (0).
     - Every `RadarState` published SHALL include `source: RadarSource`.
  2. *Active Source Arbitration & Clashing Prevention (`REQ-CON-041.2`)*:
     - In `RadarStateRepository`, updates from a lower-priority source SHALL NOT overwrite the active prioritized source's `targets` or `connectionState` while the active prioritized source remains in `CONNECTED` state and has received updates within 3,500 ms.
     - When both `BLE` and `ANT_PLUS` drivers are connected and receiving packets, `RadarStateRepository.radarState` SHALL exclusively emit telemetry from the higher-priority `BLE` stream.
  3. *Watchdog Collision & Disconnect Isolation (`REQ-CON-041.3`)*:
     - If a secondary or subordinate radar source times out (watchdog fires with `DISCONNECTED_ERROR`), `RadarStateRepository` SHALL ignore the error state while the active prioritized source remains `CONNECTED`, strictly preventing false disconnect flashes or target erasure in Cockpit overlays.
     - If the active prioritized source disconnects (`DISCONNECTED` or `DISCONNECTED_ERROR`), `RadarStateRepository` SHALL failover immediately to any connected secondary source (e.g. `ANT_PLUS`), or transition to disconnected if no other source is active.
  4. *Per-Source State Inspection & Driver isReceivingData Isolation (`REQ-CON-041.4`)*:
     - `RadarStateRepository` SHALL expose `getState(source: RadarSource): RadarState` returning the isolated state of the specified transport.
     - In `ANTBikeRadarDevice.kt`, `isReceivingData()` SHALL query `RadarStateRepository.getState(RadarSource.ANT_PLUS).connectionState == RadarConnectionState.CONNECTED`, strictly isolating ANT+ link status from concurrent BLE activity.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: `REQ-CON-028.4` (Reactive Repository) and `REQ-CON-032.3` (Target Demuxing) in `docs/requirements/req_tracking_cockpit.md`.
2. *Historical Origin & Commit Trace*: Sprints 2026-46.3 (`ATT-5083`, `ATT-5084`).
3. *Root Reason for Existing Formulation*: `RadarStateRepository` was introduced as a single `MutableStateFlow` under the initial assumption that only one radar transport would be paired or active at a time.
4. *Preservation of Core Invariants*: 4–8 Hz reactive telemetry stream; fail-safe timeout transitions; backward-compatible `RadarState` constructors; 100% test pass rate.

**Acceptance Criteria (Given-When-Then)**:
• *Given* both BLE and ANT+ radar drivers are connected,  
• *When* both receive packets,  
• *Then* only the active prioritized source updates `RadarStateRepository.radarState`.  
• *Given* the primary link is streaming and the secondary link times out,  
• *When* the secondary watchdog fires,  
• *Then* the primary `CONNECTED` state is not overwritten with `DISCONNECTED_ERROR`.  
• *Given* the primary link disconnects while a secondary link is connected,  
• *When* the primary disconnects,  
• *Then* `RadarStateRepository` seamlessly fails over to the secondary source.  
• *Given* only BLE is connected and ANT+ is not receiving data,  
• *When* `ANTBikeRadarDevice.isReceivingData()` is invoked,  
• *Then* it returns `false`.  

**Invariants**: Predefined Network Slot 1 isolation; thread-safe state synchronization; zero memory leaks; 100% test pass rate.

### REQ-CON-042: Radar Application State Preservation During Hardware Packet Ingestion [Verified]
- **Tests**: `TST-CON-042`
- **System Requirement(s)**: `SYSREQ-TRK-002`
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `BTLERadarDevice.java`, `ANTBikeRadarDevice.kt`, `RadarStateRepository.kt`
- **Rationale**: Cyclists setting active 1-tap audio snooze (`RadarAudioSnoozeState`) or active tail light operating modes (`RadarLightMode`) expect these user-configured application states to persist when connecting real radar hardware or when receiving 4–8 Hz physical telemetry frames. The system must guarantee that hardware packet processing non-destructively preserves active audio snooze and tail light modes (`ATT-7574`, updated `ATT-8672` removing retired simulator preemption, Parent Epic `ATT-1286`, extending `REQ-CON-031` and `REQ-TRK-064`):
- **Description**:
  1. *Application State Preservation Invariant (`REQ-CON-042.3`)*:
     - In `RadarStateRepository`, an active `audioSnoozeState` or `lightMode` SHALL NOT be reset to defaults by physical radar telemetry packets arriving over BLE or ANT+.
     - (`REQ-CON-042.1` and `REQ-CON-042.2` simulator preemption rules retired upon complete removal of `RadarTrafficSimulator` in `ATT-8672`.)

**Acceptance Criteria (Given-When-Then)**:
• *Given* an active audio snooze or non-default tail light mode in `RadarStateRepository`,  
• *When* real BLE or ANT+ radar packets arrive,  
• *Then* `audioSnoozeState` and `lightMode` remain preserved in `RadarStateRepository.getState()`.  

**Invariants**: Predefined Network Slot 1 isolation; thread safety via repository synchronization lock; zero memory leaks; 100% test pass rate.

### REQ-CON-043: Cockpit Radar Tail Light Button, Live Auto Status & Canonical Action Row [Verified]
- **Tests**: `TST-CON-043`
- **System Requirement(s)**: `SYSREQ-TRK-002`, `SYSREQ-TRK-007`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `TrackingViewsDatabaseManager.java`, `TrackingViewsRepository.kt`, `TrackingViewModel.kt`, `TrackingTabsViewModel.kt`, `TrackingTabsScreen.kt`, `SensorGridScreen.kt`, `RadarLightButton.kt`, `strings_radar.xml`
- **Rationale**: Cyclists operating in traffic require rapid handlebar control to cycle radar tail light modes directly from the Cockpit without taking a hand off the bars to reach the saddle or navigating multi-step settings menus. A dedicated Cockpit action button with live physical status, `AUTO` micro-badge, tap-to-cycle, long-press menu, and canonical integration into a responsive `[Licht, Lap, Klingel]` action row provides immediate situational lighting control while preserving Cockpit layout ergonomics (ATT-7972, Parent Epic ATT-1286, extending `REQ-CON-031` and `REQ-UI-421`):
1. *TrackingViewsDbHelper Version 21 Migration & Schema Parity (`REQ-CON-043.1`)*:
• `TrackingViewsDbHelper` SHALL increment `DB_VERSION` from 20 to 21, adding column `ShowRadarLight` (`INTEGER DEFAULT 0`, with default `1` for cycling sport views).
• Database migration `onUpgrade` from version 20 to 21 SHALL be idempotent, checking column existence via `PRAGMA table_info(tracking_views)` prior to executing `ALTER TABLE`.
• Fresh installation schema `onCreate()` and `DatabaseSchemaRegistry` SHALL include `ShowRadarLight` with 100% parity across fresh and upgraded databases.
• `TrackingViewsDatabaseManager` and `TrackingViewsRepository` SHALL map `ShowRadarLight` symmetrically across single and batch cursor extraction methods.
2. *Cockpit RadarLightButton Live State, Micro-Badge & Tap/Long-Press Demuxing (`REQ-CON-043.2`)*:
• The system SHALL provide `RadarLightButton.kt` styled as a Material 3 `ElevatedButton` (`height = 72.dp`, `RoundedCornerShape(12.dp)`, `6.dp` elevation).
• `RadarLightButton` SHALL display live semantic vector icons and container/content colors corresponding to the active physical `RadarLightMode` (`OFF`, `SOLID`, `DAY_FLASH`, `NIGHT_FLASH`, `PELOTON`).
• When `isAutoMode == true`, the button SHALL continue rendering the live physical `RadarLightMode` icon and color while displaying a compact `AUTO` micro-badge at the bottom (`PlatformTextStyle(includeFontPadding = false)`, `lineHeight = fontSize`).
• `RadarLightButton` SHALL track gestures via `MutableInteractionSource`: a short tap triggers `HapticFeedback` and `RadarLightController.cycleNextMode()`; a long press triggers `HapticFeedbackType.LongPress` and displays `RadarLightQuickSwitchSheet` without advancing the mode.
• When `screenMode == ScreenMode.CONFIGURATION` or when no controllable light is connected (`isLightControlAvailable == false`), the button SHALL be completely hidden from the Cockpit.
3. *Canonical Action Row Ordering & Responsive Width Budget (`REQ-CON-043.3`)*:
• `TrackingTabsScreen.kt` SHALL layout bottom action buttons in strict left-to-right order: `[RadarLightButton, LapButton, BikeBellButton]`.
• When all three buttons are enabled simultaneously on a 360.dp wide portrait viewport at up to 130% font scale, the layout SHALL adapt horizontal padding and enforce single-line text (`maxLines = 1`, `softWrap = false`, `overflow = TextOverflow.Ellipsis`) on `LapButton` (`"Runde"`) so zero clipping or horizontal wrapping occurs.
4. *SensorGridScreen Configuration Toggle & Floating Clearance (`REQ-CON-043.4`)*:
• In `SensorGridScreen.kt` (`ScreenMode.CONFIGURATION`), the bottom configuration panel SHALL expose a dedicated toggle for `ShowRadarLight` alongside Lap and Bike Bell toggles.
• `ElevationProfile` and `LiveMmpCurveChart` SHALL dynamically adjust `fabBottomClearance` when `isRadarLightButtonVisible` is true, ensuring charts never overlap the floating button row.
5. *9-Language Localization Parity (`REQ-CON-043.5`)*:
• All button content descriptions, tab configuration toggle titles, and accessibility labels SHALL maintain 100% key and format parity across EN, DE, ES, FR, IT, JA, NL, PL, PT in `strings_radar.xml` (zero inline emojis).

**Acceptance Criteria (Given-When-Then)**:
• *Criterion 1 (Conditional Visibility & Cycling Tab Default)*:
  - *Given* a cycling tracking tab where `ShowRadarLight` defaults to `true`,
  - *When* no controllable radar light is connected vs. when a light-capable radar connects in `READY`, `TRACKING`, or `PAUSED`,
  - *Then* the button is hidden while disconnected and appears immediately once light control becomes available.
• *Criterion 2 (Live Status + Bottom AUTO Indicator)*:
  - *Given* `Automatik` mode is active and `SmartRadarLightEngine` switches the physical light from `OFF` to `DAY_FLASH` as a vehicle approaches,
  - *When* viewing `RadarLightButton`,
  - *Then* the button's main icon and color update live from `OFF` to `DAY_FLASH` while the `AUTO` text remains cleanly visible at the bottom of the button without clipping.
• *Criterion 3 (Short-Tap Cycle vs. Long-Press Selection Sheet)*:
  - *Given* `RadarLightButton` is visible on the Cockpit,
  - *When* the cyclist performs a short tap vs. a long press,
  - *Then* a short tap advances to the next mode with debounced radio dispatch, whereas a long press opens `RadarLightQuickSwitchSheet` without triggering a mode step.
• *Criterion 4 ([Licht, Lap, Klingel] Ordering & 3-Button Portrait Fit)*:
  - *Given* `ShowRadarLight`, `ShowLapButton`, and `ShowBikeBell` are all active on a 360.dp portrait screen in German at 130% font scale,
  - *When* the Cockpit renders the bottom button row,
  - *Then* the buttons appear in exact order `[Licht, Lap, Klingel]` on a single horizontal row without text wrapping, clipping, or overlapping `ElevationProfile` / `LiveMmpCurveChart`.

**Invariants**: Non-blocking GATT mode cycling; zero ElevatedCard/pointerInput contention; idempotent SQLite upgrade; 100% 9-language translation parity.

### REQ-CON-044: Instance-Isolated Connection State & Multi-Device Gating for BLE & ANT+ Radar [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-CON-044`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `BTLERadarDevice.java`, `ANTBikeRadarDevice.kt`, `MyBTLEDevice.java`
- **Rationale**: When multiple radar peripherals are paired in `DeviceManager` across multiple bikes (e.g. `RearVue8` on bike A and `ATT-Rdr` on bike B), connecting to one radar must not falsely mark all paired radar peripherals as connected on the Start screen or in Cockpit device status headers. Each device instance must evaluate its own physical connection and packet reception status while preserving fail-safe packet-starvation watchdog detection (ATT-8109, Parent Epic ATT-1286, extending `REQ-CON-028` and `REQ-CON-041.4`):
- **Description**:
  1. *Per-Instance BLE GATT Connection Qualification (`REQ-CON-044.1`)*:
     - `BTLERadarDevice.isReceivingData()` SHALL verify that *this specific device instance* has an active GATT connection and discovered services via `super.isReceivingData()` (`mState == State.CONNECTED_WITH_SERVICE`), in conjunction with `RadarStateRepository.getState(RadarSource.BLE).getConnectionState() == RadarConnectionState.CONNECTED`.
     - When multiple `BTLERadarDevice` instances are paired, an active connection on one peripheral SHALL NOT cause disconnected or powered-off peer instances to return `true`.
  2. *Fail-Safe Watchdog Starvation Preservation (`REQ-CON-044.2`)*:
     - If the underlying GATT connection of a `BTLERadarDevice` remains open but incoming packet flow ceases (triggering the 3.5s packet-starvation watchdog and setting `RadarConnectionState.DISCONNECTED_ERROR`), `isReceivingData()` SHALL evaluate to `false` via the conjunction with `RadarStateRepository`.
  3. *Per-Instance ANT+ Radar Packet Reception Gating (`REQ-CON-044.3`)*:
     - `ANTBikeRadarDevice.isReceivingData()` SHALL verify that *this specific device instance* has received valid radar broadcast packets within the active watchdog timeout window (`WATCHDOG_TIMEOUT_MS = 3500L`), in conjunction with `RadarStateRepository.getState(RadarSource.ANT_PLUS).connectionState == RadarConnectionState.CONNECTED`.
     - When multiple ANT+ radars are configured, a live broadcast stream on one device SHALL NOT cause a silent peer ANT+ radar to report `isReceivingData() == true`.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new `REQ-CON-044` extending `REQ-CON-041.4` (*Isolated Transport Inspection* in `ATT-7575`). Targets `BTLERadarDevice.java` and `ANTBikeRadarDevice.kt`.
2. *Historical Origin & Commit Trace*: Commit `663c69ea` (ATT-7575) introduced `BTLERadarDevice.isReceivingData()` inspecting `RadarStateRepository.getState(RadarSource.BLE)` to prevent ANT+ streams from falsely activating BLE radar tiles.
3. *Root Reason for Existing Formulation*: The formulation in ATT-7575 focused on cross-protocol arbitration (BLE vs. ANT+), inadvertently omitting the per-instance GATT connection check from `MyBTLEDevice`.
4. *Preservation of Core Invariants*: Preserves cross-protocol isolation (`RadarSource.BLE` vs. `RadarSource.ANT_PLUS`), watchdog fail-safe timeout upon packet starvation, and single-radar operation.

**Acceptance Criteria (Given-When-Then)**:
• *Criterion 1 (Multi-Instance BLE Radar Gating)*:
  - *Given* two paired BLE radar devices (`device1` and `device2`) in `DeviceManager`,
  - *When* `device1` is connected (`CONNECTED_WITH_SERVICE`) and streaming, while `device2` is powered off (`DISCONNECTED`),
  - *Then* `device1.isReceivingData()` returns `true`, and `device2.isReceivingData()` returns `false`.
• *Criterion 2 (BLE Watchdog Packet Starvation)*:
  - *Given* a connected `BTLERadarDevice` (`CONNECTED_WITH_SERVICE`),
  - *When* radar packet delivery stops and the 3.5s watchdog timer fires (setting `RadarConnectionState.DISCONNECTED_ERROR`),
  - *Then* `device.isReceivingData()` returns `false` despite GATT connection remaining open.
• *Criterion 3 (Multi-Instance ANT+ Radar Gating)*:
  - *Given* two configured ANT+ radar devices,
  - *When* only one device receives broadcast data pages,
  - *Then* only that active instance returns `isReceivingData() == true`.

**Invariants**: Zero false-positive device status on Start/Cockpit screens; 100% fail-safe watchdog retention; 100% clean-room test pass rate.

### REQ-CON-045: Polar Live IMU Streaming Bridge Search Timeout & GATT Contention Recovery [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-CON-045`, `TST-CON-050`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-002`, `SYSREQ-DEX-007`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `PolarOnlineStreamingBridge.kt`, `DeviceManager.java`
- **Rationale**: During sequential sensor discovery (`DeviceManager.mSearchQueue`), `PolarOnlineStreamingBridge.startSearching()` starts scanning without a search timeout watchdog. If the Polar sensor (H10 or Verity Sense) is turned off, out of range, or held in an open GATT connection by another application (e.g., Polar Flow suppressing connectable advertisements), Polar SDK's internal scan hangs indefinitely. Without `notifyStopSearching(false)`, the entire peripheral search queue deadlocks, blocking subsequent sensors (such as Garmin Varia Radar or powermeters). Furthermore, if `polarApi != null`, `connectPersistentSession()` exits silently after `notifyStartSearching()` has already been dispatched, permanently freezing the UI on repeated searches or after disconnect / Bluetooth adapter power cycles (`ATT-8451`, extending `REQ-SET-112.2` and `REQ-CON-004`):
- **Description**:
  1. *Deterministic Search Timeout & Queue Unblocking (`REQ-CON-045.1`)*:
     - `PolarOnlineStreamingBridge.startSearching()` SHALL schedule a deterministic search timeout matching `TrainingApplication.getBtleSearchPeriodMs()` (analogous to `MyBTLEDevice`).
     - If the timeout expires before `deviceConnected` is received, the bridge SHALL abort the ongoing scan/connect attempt, invoke `notifyStopSearching(false)` to unblock `DeviceManager.mSearchQueue`, and (if `!isReceivingData()`) disconnect from the device via `polarApi.disconnectFromDevice(polarId)`.
  2. *Idempotent Search & Session State Recovery on Cached `polarApi` (`REQ-CON-045.2`)*:
     - Calling `startSearching()` when `polarApi != null` SHALL NOT silently exit without attempting connection.
     - If already connected and receiving data (`isReceivingData() == true`), `startSearching()` SHALL immediately invoke `notifyStopSearching(true)` without re-opening sessions.
     - If disconnected (`isReceivingData() == false`), `startSearching()` SHALL re-initiate `api.connectToDevice(polarId)` (or re-instantiate `polarApi` if the SDK session is invalidated/closed) and schedule the search timeout watchdog.
  3. *Search Watchdog Cancellation on Connection (`REQ-CON-045.3`)*:
     - When `deviceConnected(polarDeviceInfo)` callback is received during an active search, `PolarOnlineStreamingBridge` SHALL immediately cancel the active search timeout watchdog, invoke `notifyStopSearching(true)`, register sensors, and synchronize active streaming sessions.
  4. *Bluetooth Power Cycle & Lifecycle Teardown (`REQ-CON-045.4`)*:
     - `PolarOnlineStreamingBridge.sdkCallback` SHALL implement `blePowerStateChanged(powered: Boolean)`.
     - When `powered == false`, the bridge SHALL mark `isConnectedFlag = false`, cancel active streaming coroutines (`hrJob`, `accJob`, `gyroJob`), release the `ACC` ownership lock in `PolarOfflineGattCoordinator`, unregister sensors, and (if currently searching) cancel the search timeout watchdog and invoke `notifyStopSearching(false)`.
     - `shutDown()` SHALL cancel the search timeout watchdog, disconnect/cleanup `polarApi`, unregister receivers, and cancel the coroutine scope, while strictly preserving `activeBridges` registry contracts (`ATT-8019`), API < 33 fallback, cadence/dynamics arbitration (`REQ-SET-112.4`), and offline GATT sharing (`REQ-SET-112.3`).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new `REQ-CON-045` extending `REQ-SET-112.2` and `REQ-CON-004`. Targets `PolarOnlineStreamingBridge.kt` and `DeviceManager.java`.
2. *Historical Origin & Commit Trace*: Commit `d9f9a263` (`ATT-8016`, persistent single-GATT Polar live IMU streaming bridge).
3. *Root Reason for Existing Formulation*: In ATT-8016, `connectPersistentSession()` used `if (polarApi != null) return` to avoid duplicate `PolarBleApi` instantiation across workout cycles, but overlooked that repeated search attempts or post-disconnect retries require re-initiating connection. Search timeout was omitted during live streaming focus.
4. *Preservation of Core Invariants*: Preserves standard `BTLEHeartRateDevice` fallback when live IMU is disabled or `< API 33`; preserves IMU cadence priority and `BSportType.RUN` gating (`REQ-SET-112.4`); preserves offline session sharing (`REQ-SET-112.3`); preserves `activeBridges` registry (`ATT-8019`).

**Acceptance Criteria (Given-When-Then)**:
• *Criterion 1 (Deterministic Search Timeout & Unblocking)*:
  - *Given* a paired Polar H10 or Verity Sense with live IMU enabled (`polarLiveImuEnabled = 1`) that is powered off, out of range, or advertisement-starved by an existing Polar Flow GATT connection,
  - *When* `startSearching()` is invoked by `DeviceManager.searchForNextRemoteDevice()`,
  - *Then* `notifyStartSearching()` is broadcast, and after `TrainingApplication.getBtleSearchPeriodMs()` elapses without connection, the bridge disconnects and broadcasts `notifyStopSearching(false)`, allowing `DeviceManager.mSearchQueue` to advance to the next sensor.
• *Criterion 2 (Idempotent Repeated Search with Existing `polarApi`)*:
  - *Given* a `PolarOnlineStreamingBridge` whose `polarApi` instance is already initialized (e.g. following a prior search, disconnect, or Bluetooth restart) but currently disconnected,
  - *When* `startSearching()` is invoked again (e.g. manual user search retry),
  - *Then* the bridge re-initiates connection via `api.connectToDevice(polarId)`, arms the search timeout watchdog, and does not silently deadlock the search queue.
• *Criterion 3 (Connection Success Timeout Cancellation)*:
  - *Given* an active search with the search timeout watchdog running,
  - *When* the Polar sensor connects and `deviceConnected` is received,
  - *Then* the search timeout watchdog is immediately cancelled, `notifyStopSearching(true)` is broadcast, and live streaming is established without delayed disconnect timeouts.
• *Criterion 4 (Bluetooth Adapter Power Cycle)*:
  - *Given* an active search or connected streaming session on `PolarOnlineStreamingBridge`,
  - *When* the Bluetooth adapter powers off (`blePowerStateChanged(false)`),
  - *Then* active timeout jobs are cancelled, connection state is cleared, streaming jobs are halted, and if searching, `notifyStopSearching(false)` is dispatched.

**Invariants**: `TrainingApplication.getBtleSearchPeriodMs()` remains source of truth; zero regression on standard `BTLEHeartRateDevice` fallback (< API 33 or live IMU disabled); `MySensorManager.CADENCE_PRIORITY` ranking (`RUN_SPEED` > `BIKE_*` > `HRM`) preserved; `PolarOfflineGattCoordinator` session sharing preserved; `activeBridges` registry (`ATT-8019`) preserved; zero localized string changes.

### REQ-CON-046: Radar `isAutoMode` Preservation Across Telemetry Frames, Simulator & Source Arbitration [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-CON-046`
- **System Requirement(s)**: `SYSREQ-TRK-002`, `SYSREQ-TRK-007`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `RadarState.kt`, `RadarStateRepository.kt`, `BTLERadarDevice.java`, `ANTBikeRadarDevice.kt`, `RadarLightController.kt`
- **Rationale**: When a cyclist selects a manual tail-light mode (`RadarLightController.setManualLightMode()` / `cycleNextMode()`), `isAutoMode = false` is published to `RadarStateRepository`. However, telemetry and lifecycle `RadarState` constructions in `BTLERadarDevice.java` and `ANTBikeRadarDevice.kt` omit `isAutoMode`, falling back to the Kotlin default `isAutoMode = true` at 4–8 Hz and causing Cockpit UI (`TrackingTabsScreen.kt`) to revert immediately to `Automatik` (`ATT-8455`, updated `ATT-8672`, extending `REQ-CON-031.8` and `REQ-CON-042.3`):
- **Description**:
  1. *Driver `isAutoMode` Preservation (`REQ-CON-046.1`)*:
     - All 6 `RadarState` emission sites in `BTLERadarDevice.java` (`mWatchdogRunnable`, `startSearching`, `notifyStopSearching`, `configureServices`, `processTargets`, `disconnectFromGatt`) and all 3 sites in `ANTBikeRadarDevice.kt` (`publishTargets`, `onWatchdogTimeout`, `shutDown`) SHALL propagate the current `isAutoMode` flag without resetting manual overrides to `true`.
  2. *Cross-Source Control-State Sync & Failover Continuity (`REQ-CON-046.2`)*:
     - `RadarStateRepository` SHALL preserve and synchronize `isAutoMode` (and `audioSnoozeState` per `REQ-CON-042.3`) across `sourceStates` entries during multi-source arbitration and failover (`BLE` <-> `ANT_PLUS`), while explicit `RadarLightController.setAutoMode()` transitions SHALL restore `isAutoMode = true` and manual overrides SHALL keep `SmartRadarLightEngine` automation suspended.
  3. *Repository Isolation & Reset Contract (`REQ-CON-046.3`)*:
     - `RadarStateRepository.reset()` SHALL remain cleanly decoupled from `RadarLightController`, clearing `sourceStates` and resetting `_radarState` to default `RadarState()` without leaking state across unit tests (`REQ-CON-042.3`).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new `REQ-CON-046` extending `REQ-CON-031.8` and `REQ-CON-042.3`; targets `BTLERadarDevice.java`, `ANTBikeRadarDevice.kt`, `RadarStateRepository.kt`, and `RadarLightController.kt`.
2. *Historical Origin & Commit Trace*: Commit `a3783bd7` (`ATT-7574`, `REQ-CON-042`) established `lightMode`/`audioSnoozeState` preservation; commit `c422e1b6` (`ATT-7991`, `REQ-CON-031.8`) appended `val isAutoMode: Boolean = true` to `RadarState.kt:123` (`ATT-8672` removed retired `RadarTrafficSimulator`).
3. *Root Reason for Existing Formulation*: `ATT-7991` added `isAutoMode = true` as a 9th `@JvmOverloads` parameter, leaving existing 8-arg Java calls (`BTLERadarDevice.java`) and Kotlin constructor/copy sites (`ANTBikeRadarDevice.kt`) silently defaulting to `true`.
4. *Preservation of Core Invariants*: Preserves `REQ-CON-041` source priority (`BLE > ANT_PLUS`), `REQ-CON-042.3` application state preservation, `SmartRadarLightEngine` manual override suspension, and `RadarStateRepository.reset()` isolation.

**Acceptance Criteria (Given-When-Then)**:
• *Criterion 1 (Telemetry & Lifecycle Frame Preservation)*:
  - *Given* `RadarStateRepository` has `isAutoMode == false` after manual light selection,
  - *When* telemetry or lifecycle frames are emitted by `BTLERadarDevice` or `ANTBikeRadarDevice`,
  - *Then* `RadarStateRepository.getState().isAutoMode` remains `false`.
• *Criterion 2 (Explicit Auto Restoration & Multi-Source Failover)*:
  - *Given* `isAutoMode == false` across active `BLE`/`ANT_PLUS` streams,
  - *When* the active source fails over to another transport in `RadarStateRepository.sourceStates`,
  - *Then* `isAutoMode` remains `false`, and *When* `RadarLightController.setAutoMode()` is invoked, *Then* `isAutoMode` transitions cleanly to `true` and resumes `SmartRadarLightEngine`.
• *Criterion 3 (Reset Isolation)*:
  - *Given* non-default `isAutoMode == false` in `RadarStateRepository`,
  - *When* `RadarStateRepository.reset()` is called,
  - *Then* `sourceStates` clears and `RadarStateRepository.getState()` resets to default `RadarState()` (`isAutoMode == true`).

**Invariants**: `REQ-CON-041` priority (`BLE > ANT_PLUS`), `REQ-CON-042.3` `lightMode`/`audioSnoozeState` preservation, `SmartRadarLightEngine` override gating, zero SQLite schema changes, zero localization changes.

### REQ-CON-047: Compact Quick-Switch Sheet & Shared 2-Column RadarLightModeGrid, Button-Matching Icons & Ascending Mode Order [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-CON-047`, `TST-CON-048`
- **System Requirement(s)**: `SYSREQ-TRK-002`, `SYSREQ-TRK-007`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `RadarLightModeGrid.kt`, `RadarLightQuickSwitchSheet.kt`, `RadarLightButton.kt`, `RadarLightMode.kt`, `RadarLightController.kt`, `EditDeviceDialog.kt`
- **Rationale**: PO review on Pixel 10 (`ATT-7972`) observed `RadarLightQuickSwitchSheet` overflowing vertically past the 4th audio snooze option due to 10 tall full-width `RadioButton` rows, using generic `10.dp` colored dots instead of semantic vector icons from `RadarLightButton`, and presenting a different mode sequence than `RadarLightController.cycleNextMode()` (`ATT-8456`, refining `REQ-CON-031.3` and `REQ-CON-031.8`). Subsequently, `EditDeviceDialog.kt` (`RadarLightControlSectionContent`) retained legacy `SingleChoiceSegmentedButtonRow` (StVZO) and `10.dp` `CircleShape` dot + `RadioButton` rows; `ATT-8678` consolidates both surfaces onto a single shared stateless `RadarLightModeGrid` composable with zero duplicated mode-grid UI:
- **Description**:
  1. *Compact Non-Scrolling Quick-Switch Layout (`REQ-CON-047.1`)*:
     - `RadarLightQuickSwitchSheet` / `RadarLightQuickSwitchSheetContent` SHALL arrange all light modes (including `Automatik`) and all 4 audio snooze options (`SNOOZE_15M`, `SNOOZE_30M`, `FAST_ONLY`, `REST_OF_RIDE`, plus `Resume Audio` when snoozed) in a compact layout that fits completely within standard smartphone viewports (e.g. Pixel 10) without vertical scroll clipping, while retaining all `RadarLightMode_*` and `RadarSnooze_*` testTags and Light/Dark/StVZO `private` `@Preview`s (`DeadCodeEliminationContractTest`).
  2. *Shared Stateless `RadarLightModeGrid` & Semantic Vector Icons (`REQ-CON-047.2`)*:
     - A single shared, stateless composable `RadarLightModeGrid` alongside `resolveLightVisuals` SHALL reside in `com.atrainingtracker.trainingtracker.ui.components.radar` (`RadarLightModeGrid.kt`) and be invoked identically by BOTH `RadarLightQuickSwitchSheetContent` (keeping Audio Snooze local) and `EditDeviceDialog`'s `RadarLightControlSection` / `RadarLightControlSectionContent` (`0` duplicated dot/segmented-row UI), using semantic vector icons and mode colors (`FlashlightOff`, `Groups`, `FlashlightOn`, `NightlightRound`, `WbSunny` via `TTColor.RadarLightContainer`) and Light/Dark `MaterialTheme.colorScheme` tokens.
     - `RadarLightModeGrid` SHALL render the StVZO notice banner (`testTag("RadarLightStvzoNotice")`) when `isStvzo == true`, and a row-major 2-column grid placing `Off (Radar Only)` (`testTag("RadarLightMode_OFF")`) in the top-left slot and `Automatik` / `Smart Auto` (`testTag("RadarLightMode_AUTO")`, with active-mode subtitle gated by `showActiveModeSubtitle: Boolean`: `true` in `RadarLightQuickSwitchSheetContent`; `!isOffline` in `EditDeviceDialog`) in the top-right slot, followed by remaining ascending-intensity physical mode tiles (`testTag("RadarLightMode_${mode.name}")`, `Role.RadioButton`, merged selection semantics), while preserving `RadarLightQuickSwitchSheet*` and `RadarLightButton` (`resolveLightVisuals` delegation) reflection/IF-SWE signatures and adding zero new `internal`/`public` `@Preview`s.
  3. *Unified Quick-Switch & Cycle Mode Order (`REQ-CON-047.3`, `ATT-8674`)*:
     - `RadarLightController.cycleNextMode()`, `RadarLightQuickSwitchSheet` (via `RadarLightModeGrid`), and `EditDeviceDialog` (via `RadarLightModeGrid`) SHALL share the identical canonical order (`Off (Radar Only)` top-left, `Smart Auto` top-right, followed by ascending-intensity light modes):
       - Non-StVZO: `OFF` (0 lm) -> `Automatik` -> `PELOTON` (~8 lm) -> `SOLID` (~25 lm) -> `NIGHT_FLASH` (~40 lm) -> `DAY_FLASH` (100 lm) (-> `OFF`).
       - StVZO (`isStvzo == true`): `OFF` -> `Automatik` -> `SOLID` (-> `OFF`).
     - `RadarLightMode.getAvailableModes(false)` retains `[OFF, PELOTON, SOLID, NIGHT_FLASH, DAY_FLASH]` (`getAvailableModes(true)` = `[OFF, SOLID]`).
  4. *Localization & Persistence Preservation (`REQ-CON-047.4`)*:
     - All UI labels SHALL reuse existing 9-locale string resources in `strings_radar.xml` (zero hardcoded literals; `Localization Parity: N/A - no UI strings` added/modified), and `TuningPreferencesDataStore` `.name` persistence + `RadarLightMode.commandByte` wire bytes + Workout Auto-Switch behavior SHALL remain unchanged.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines `REQ-CON-047` (`.2`/`.3`), `REQ-CON-031.3`, and `REQ-CON-031.8`; targets `RadarLightModeGrid.kt`, `RadarLightQuickSwitchSheet.kt`, `RadarLightButton.kt`, `RadarLightMode.kt`, `RadarLightController.kt`, and `EditDeviceDialog.kt`.
2. *Historical Origin & Commit Trace*: `ATT-5102` (`c1d27049`) introduced `RadarLightMode` enum order; `ATT-7991` (`c422e1b6`) added `Automatik` and `cycleNextMode()`; `ATT-8456` introduced the 2-column tile grid in `RadarLightQuickSwitchSheet.kt`; `ATT-8450` added offline `EditDeviceDialog` light controls using legacy rows; `ATT-8678` consolidated both onto `RadarLightModeGrid`; `ATT-8674` swapped `Off (Radar Only)` (top-left) and `Smart Auto` (top-right) in both grid and `cycleNextMode()`.
3. *Root Reason for Existing Formulation*: `ATT-8456` placed `Automatik` before `OFF`; PO Ceremony 2 review of `ATT-8456` requested `Off (Radar Only)` top-left and `Smart Auto` top-right (`OFF -> AUTO -> ...`) across sheet and short-tap cycle.
4. *Preservation of Core Invariants*: `RadarLightMode.getAvailableModes()` enum order remains intact; StVZO pruning excludes flashing modes; `TuningPreferencesDataStore` persists `.name` (never `.ordinal`); ~400 ms `cycleNextMode()` debounce, Workout Auto-Switch, `RadarLightQuickSwitchSheet*`/`RadarLightButton` IF-SWE/reflection signatures, and 9-locale `strings_radar.xml` parity remain intact.

**Acceptance Criteria (Given-When-Then)**:
• *Criterion 1 (Shared 2-Column Layout & Semantic Icons)*:
  - *Given* `RadarLightQuickSwitchSheetContent` or `RadarLightControlSectionContent` is rendered with `isLightControlSupported = true` and `isStvzo = false` (or `isStvzo = true`),
  - *When* inspected in Compose UI tests and Light/Dark `@Preview` PNG captures,
  - *Then* both surfaces delegate to the identical `RadarLightModeGrid` 2-column row-major layout (`[OFF, AUTO]`, `[PELOTON, SOLID]`, `[NIGHT_FLASH, DAY_FLASH]` for non-StVZO; `RadarLightStvzoNotice` + `[OFF, AUTO]` row 1 + `[SOLID]` row 2 for StVZO), matching `resolveLightVisuals` semantic icons and Light/Dark M3 tokens with zero duplicated dot/segmented-row UI.
• *Criterion 2 (Unified Mode Order Across UI & Tap Cycling)*:
  - *Given* non-StVZO or StVZO hardware,
  - *When* querying `EditDeviceDialog`, `RadarLightQuickSwitchSheet`, and stepping through `RadarLightController.cycleNextMode()`,
  - *Then* all surfaces follow the exact order `OFF -> Automatik -> PELOTON -> SOLID -> NIGHT_FLASH -> DAY_FLASH` (StVZO: `OFF -> Automatik -> SOLID`).
• *Criterion 3 (Contract Guards & Zero New Strings)*:
  - *Given* `RadarLightModeGrid.kt`, `RadarLightQuickSwitchSheet.kt`, and `EditDeviceDialog.kt`,
  - *When* audited by contract tests (`ArchitectureConformanceContractTest`, `InterfaceSignatureDriftContractTest`, `DeadCodeEliminationContractTest`),
  - *Then* zero layering/signature violations and zero new `internal`/`public` `@Preview`s exist, and all labels resolve exclusively via existing `strings_radar.xml` resources (`Localization Parity: N/A - no UI strings`).

**Invariants**: Single shared `RadarLightModeGrid` in `ui/components/radar/`; `OFF` top-left & `AUTO` top-right on Row 1; StVZO pruning excludes `PELOTON`/`NIGHT_FLASH`/`DAY_FLASH`; `RadarLightQuickSwitchSheet*` & `RadarLightButton` signatures preserved; Workout Auto-Switch & ~400 ms debounce unchanged; `RadarLightMode.commandByte` & `TuningPreferencesDataStore` `.name` persistence unchanged; zero SQLite changes; `Localization Parity: N/A - no UI strings`.

### REQ-TRK-064: 1-Tap Radar Audio Snooze, Peloton-Mode Audio Sync & Smart Urban Alert Suppression [Verified]
- **Tests**: `TST-TRK-064`
- **System Requirement(s)**: `SYSREQ-TRK-005`, `SYSREQ-TRK-007`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `RadarSnoozeController.kt`, `RadarAlertManager.kt`, `RadarEdgeOverlay.kt`, `RadarStatusBadgePill.kt`, `RadarLightQuickSwitchSheet.kt`, `RadarState.kt`, `RadarStateRepository.kt`, `BTLERadarDevice.java`, `TuningPreferencesDataStore.kt`, `RadarSettingsSection.kt`, `strings_radar.xml`
- **Rationale**: Cyclists riding through city traffic, along busy parallel roads, or in group rides experience severe alert fatigue from continuous radar beeping. Navigating deeply buried menus mid-ride is hazardous, and following riders in peloton formations trigger constant spurious alerts. The system must provide 1-tap temporary audio snooze from the Cockpit (`RadarLightQuickSwitchSheet` via threat-state `RadarEdgeOverlay` badge or `RadarLightButton` long-press), automatic audio suppression coupled to tail light Peloton mode, and an automated smart urban convoy filter while preserving 100% active visual rail tracking, haptic feedback, and high-speed threat alerts (ATT-5119, ATT-6708, ATT-8679, ATT-9718, Parent Epic ATT-1286, extending `REQ-TRK-062`, `REQ-TRK-063`, and `REQ-CON-031`):
1. *Lifecycle-Decoupled 1-Tap Cockpit Audio Snooze (`REQ-TRK-064.1`)*:
• The system SHALL provide 1-tap quick snooze actions accessible from `RadarLightQuickSwitchSheet` (opened via active-threat `RadarEdgeOverlay` badge or `RadarLightButton` long-press): Snooze 15 minutes, Snooze 30 minutes, High-Threat Only, and Mute Rest of Ride. Snooze state, ticker countdown, and expiration SHALL be managed by a lifecycle-safe singleton (`RadarSnoozeController`) in `com.atrainingtracker.banalservice.devices.radar` using a strictly monotonic time clock (`SystemClock.elapsedRealtime()`), ensuring snooze and resume operate consistently across `READY`, `PAUSED`, and `TRACKING` states, survive transient BLE disconnects/reconnects without reset to `INACTIVE`, remain unaffected by wall-clock NTP adjustments or timezone jumps, and reset cleanly upon explicit workout finish.
2. *Mode-Aware Unclipped Approaching Vehicle Count Retention, Muted-Bell Vector Icon & Accessibility Localization (`REQ-TRK-064.2`, `ATT-9718`)*:
• While audio is snoozed and vehicles are approaching (`hasActiveThreats`), `RadarStatusBadgePill` SHALL render a dedicated muted-bell vector icon (`ic_radar_bell_muted`) and snooze indicator (`"P"`, `"15m"`, `"U"`, `"!"`, `"M"`) alongside (never replacing or clipping) the active approaching vehicle count (`targets.size`), using `PlatformTextStyle(includeFontPadding = false)`, explicit tight `lineHeight`, `maxLines = 1`, `softWrap = false`, and dynamic sizing across `1.0x` and `1.3x` system font scales. In `RadarEdgeSide.FULL_SCREEN` mode, `RadarStatusBadgePill` SHALL render as a horizontal dual-rim stadium capsule (`TTColor.RadarFullScreenMarkerScrim`, `TTColor.RadarFullScreenMarkerInnerBorder`, elevation, solid opaque fill) matching full-screen vehicle capsules; in `LEFT`/`RIGHT` Edge Rail mode, `RadarStatusBadgePill` SHALL preserve narrow rail compatibility without clipping vertically or horizontally. When road is clear (`isClear`), `RadarStatusBadgePill` remains suppressed per `REQ-TRK-062.3` (zero green circle). Audio snooze SHALL strictly preserve 100% active, un-dimmed visual vertical target rail tracking and threat animations. All threat badge accessibility descriptions SHALL be localized across all 9 supported locales via `radar_overlay_threats_format` and `radar_overlay_threats_fast_format`.
3. *Acoustic Chime Gating, Haptics Preservation & Manual Resume Override (`REQ-TRK-064.3`)*:
• Audio snooze, Peloton light mode sync, and Urban congestion mute SHALL gate only acoustic chime playback while strictly preserving haptic vibrations when `config.haptics` is enabled. Tapping "Resume Audio" SHALL cancel active snooze and provide an explicit manual override of active Peloton sync and Urban congestion auto-mute until the next state transition. `RadarSnoozeController` SHALL expose a static `toggleRadarAudioSnooze()` API to support remote handlebar/shifter button invocation (`ATT-1288`).
4. *Peloton Light Mode Audio Sync (`REQ-TRK-064.4`)*:
• When `radarPelotonAudioSync` is enabled in `TuningPreferencesDataStore` (default `true`), switching the radar tail light to `PELOTON` mode (`ATT-5102`) SHALL automatically suppress routine `APPROACHING` and `ALL_CLEAR` chimes, retaining only `FAST_APPROACHING` threats and haptic alerts. Reverting from `PELOTON` mode SHALL immediately restore configured audio alerts.
5. *Resilient Smart Urban Congestion Suppression (`REQ-TRK-064.5`)*:
• When `radarSmartUrbanMute` is enabled (default `false`), `RadarAlertManager` SHALL suppress repetitive `APPROACHING` and `ALL_CLEAR` chimes when $\ge 3$ vehicles approach with relative speed $< 5.0\text{ m/s}$ ($< 18\text{ km/h}$) continuously for $\ge 30\text{ s}$. The 30s congestion accumulator SHALL remain intact when $\ge 3$ total vehicles are present and at least 2 are slow, even if a single faster vehicle ($\ge 5.0\text{ m/s}$) passes. The system SHALL exit urban suppression once clear or uncongested for $\ge 20\text{ s}$. Any `FAST_APPROACHING` vehicle SHALL immediately sound the urgent threat chime.
6. *Settings Configuration & DataStore Persistence (`REQ-TRK-064.6`)*:
• `TuningPreferencesDataStore` SHALL persist `radarPelotonAudioSync` (Boolean, default `true`) and `radarSmartUrbanMute` (Boolean, default `false`), exposed in `RadarSettingsSection.kt`.
7. *9-Language Localization Parity (`REQ-TRK-064.7`)*:
• All snooze options, badge text, dialog strings, accessibility threat strings, and settings toggles in `strings_radar.xml` SHALL maintain 100% key and format parity across EN, DE, ES, FR, IT, JA, NL, PL, PT (zero inline emojis).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: `REQ-TRK-064` (Radar Audio Snooze, Peloton Sync & Urban Suppression), targeting `RadarAlertManager.kt`, `RadarEdgeOverlay.kt`, `RadarLightQuickSwitchSheet.kt`, `TrackingTabsScreen.kt`, and `BTLERadarDevice.java`.
2. *Historical Origin & Commit Trace*: `ATT-5119` (commit `24a520e5`). Refined under `ATT-6708` to decouple snooze from `TrackerService` lifecycle, decouple audio mute from haptic alerts, preserve approaching vehicle count on the overlay badge, and prevent urban timer resets from passing cars; reconciled under `ATT-8679` with `REQ-TRK-062` clear-state badge suppression.
3. *Root Reason for Existing Formulation*: Snooze logic was originally housed in `RadarAlertManager` for convenience alongside chime playback; gating checks were placed at method entry, inadvertently suppressing haptics; `disconnectFromGatt()` cleared snooze state assuming all state was session-bound; badge text replaced vehicle count because a combined layout had not yet been designed.
4. *Preservation of Core Invariants*: 100% visual target rail continuity preserved; `FAST_APPROACHING` safety chimes and haptics always sound; zero native `AudioTrack` leaks; zero SQLite migrations; 100% 9-language translation parity.

**Acceptance Criteria (Given-When-Then)**:
• *Given* the app is in `READY` or `PAUSED` mode with radar connected and `RadarLightQuickSwitchSheet` opened (via `RadarLightButton` long-press or threat-state `RadarEdgeOverlay` badge),
• *When* the user selects "Snooze 15 min",
• *Then* `RadarSnoozeController` activates 15m snooze, the state persists when tracking starts, and `RadarStatusBadgePill` displays remaining time and a muted bell icon alongside `targets.size` whenever threats approach (while clear-state green badge remains suppressed per `REQ-TRK-062.3`).
• *Given* active audio snooze or Peloton mode mute with haptics enabled,
• *When* a vehicle approaches at normal speed,
• *Then* the audio chime is silenced but haptic vibration triggers normally.
• *Given* active Peloton or Urban auto-mute,
• *When* the user taps "Resume Audio Alerts",
• *Then* audio chimes resume immediately and remain active until the next radar state transition.
• *Given* audio snooze is active and a vehicle approaches,
• *Then* `RadarStatusBadgePill` continues to display the approaching vehicle count alongside the muted-bell indicator.
• *Given* an active 15m or 30m audio snooze,
• *When* the system wall clock jumps backwards or forwards by 1 hour (NTP sync / timezone change),
• *Then* `RadarSnoozeController` remaining snooze duration and expiration remain strictly governed by monotonic elapsed time.

**Invariants**: Visual target rail remains 100% active during audio snooze; `FAST_APPROACHING` high-speed threat safety alerts preserved; haptic vibrations preserved during audio snooze; zero SQLite schema modifications; 100% 9-language translation parity.

### REQ-TRK-065: 3D Stereo Lateral-Offset Panning & Approach-Speed Pitch Modulation for Radar Audio [Verified]
- **Tests**: `TST-TRK-065`
- **System Requirement(s)**: `SYSREQ-TRK-006`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `RadarSpatialAudioMath.kt`, `RadarAlertManager.kt`, `RadarAudioSynthesizer.kt`, `TuningPreferencesDataStore.kt`, `RadarSettingsSection.kt`, `strings_radar.xml`
- **Rationale**: Standard mono radar beeps only signal vehicle proximity, requiring cyclists with headphones to divert their gaze from the roadway to assess whether an approaching vehicle is directly behind them or has pulled into the passing lane, and how rapidly it is closing. By decoding BLE V2 lateral lane offset $x$ and approach speed $v_{\text{rel}}$, the system delivers intuitive 3D spatial audio panning and speed-adaptive pitch modulation directly over stereo and bone-conduction headphones without compromising visual rail tracking or maximum phone speaker output (ATT-5120, Parent Epic ATT-1286, extending `REQ-TRK-063` and `REQ-CON-030`):
1. *Stereo Lateral-Offset Panning & Speaker Gain Collapsing (`REQ-TRK-065.1`)*:
• When stereo audio output is active and `RadarTarget.lateralOffsetMeters` ($x$) is available from the BLE V2 stream (`6a4e3204`), the system SHALL compute left and right channel gains `(leftGain, rightGain)` according to lateral offset $x$ and configured traffic orientation:
  - In-Lane ($|x| < 1.0\text{ m}$): Centered stereo `(1.0, 1.0)`.
  - Passing Lane ($|x| \ge 1.5\text{ m}$): Panned toward the overtaking ear `(1.0, 0.20)` for Right-Hand Traffic (left ear) or `(0.20, 1.0)` for Left-Hand Traffic (right ear).
  - Linear transition attenuation between $1.0\text{ m}$ and $1.5\text{ m}$.
  - When `route == FORCE_SPEAKER`, or 3D spatial audio is disabled, or `route == SYSTEM_DEFAULT` when no external headphones/Bluetooth audio devices are connected, stereo gains SHALL collapse to centered `(1.0, 1.0)` to preserve maximum phone speaker loudness.
2. *Approach-Speed Pitch & Tempo Modulation (`REQ-TRK-065.2`)*:
• When `radarSpeedPitchModulation` is enabled (default `true`), the system SHALL scale playback pitch and tempo linearly across relative approach speeds $3.0\text{ m/s} \le v_{\text{rel}} \le 30.0\text{ m/s}$ ($11\text{--}108\text{ km/h}$) to pitch range `0.95x .. 1.35x` using `AudioTrack.setPlaybackParams()` without rebuilding static PCM buffers.
3. *Lane-Change Confirmation Spatial Cue & Multi-Target Hysteresis (`REQ-TRK-065.3`)*:
• When `radarLaneChangeTickEnabled` is enabled (default `true`), transitioning a tracked vehicle from `IN_RIDER_LANE` ($|x| < 1.0\text{ m}$) to `CHANGING_LANE_SAFE` ($|x| \ge 1.5\text{ m}$) SHALL emit a subtle directional spatial tick cue in the overtaking ear. `RadarAlertManager` SHALL track per-target `LaneTrackState` across multi-car convoys with spatial boundary hysteresis and a 3,000 ms per-target cooldown, pruning departed target IDs to prevent 8 Hz jitter fluttering.
4. *DataStore Persistence & Traffic Orientation Configuration (`REQ-TRK-065.4`)*:
• `TuningPreferencesDataStore` SHALL persist `radarSpatialAudioEnabled` (Boolean, default `true`), `radarSpeedPitchModulation` (Boolean, default `true`), `radarTrafficOrientation` (String/enum `RIGHT_HAND`/`LEFT_HAND`, default `RIGHT_HAND`), and `radarLaneChangeTickEnabled` (Boolean, default `true`), exposed in `RadarSettingsSection.kt`.
5. *Interactive Audio Preview Controls & Lifecycle Management (`REQ-TRK-065.5`)*:
• `RadarSettingsSection.kt` SHALL provide interactive audio preview controls (Centered In-Lane, Passing Lane, Slow Approach, Fast Approach, Lane Change Tick) rendered as `AssistChip` action buttons per Design Guidelines §1.2. `RadarAlertManager` SHALL expose `releasePreviewSynthesizer()` invoked via `DisposableEffect` on Settings disposal to release native `AudioTrack` resources. Subordinate settings nested under spatial audio SHALL render as `SubordinateTuningToggleItem` per Design Guidelines §3.3. Deprecated `setStereoVolume()` on mono tracks SHALL be replaced with non-deprecated `setVolume()`.
6. *9-Language Localization Parity (`REQ-TRK-065.6`)*:
• All spatial audio toggles, traffic orientation labels, and audio preview buttons in `strings_radar.xml` SHALL maintain 100% key and format parity across EN, DE, ES, FR, IT, JA, NL, PL, PT (zero inline emojis).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: `REQ-TRK-063` (Radar Alert Engine) and `REQ-TRK-065` (Spatial Audio & Speed Pitch Modulation), extending `REQ-CON-028` and `REQ-CON-030`. Targets `RadarSpatialAudioMath.kt`, `RadarAlertManager.kt`, `RadarAudioSynthesizer.kt`, and `RadarSettingsSection.kt`.
2. *Historical Origin & Commit Trace*: `ATT-5120` introduced spatial audio panning and pitch modulation in commit `28fb9956`; `ATT-5086` introduced the core alert manager in commit `85790a1b`; `ATT-6709` refines speaker gain collapse on `SYSTEM_DEFAULT`, `FAST_APPROACHING` kinematics selection, multi-car lane tracking with cooldown, and `AudioTrack` cleanup.
3. *Root Reason for Existing Formulation*: `FORCE_SPEAKER` was the only explicit phone speaker route initially anticipated, leaving `SYSTEM_DEFAULT` without headphones subject to stereo attenuation. Closest-target selection was used uniformly for simplicity without considering multi-vehicle fast-threat scenarios. Stateless `FilterChip`s and `Switch` rows were used before Design Guidelines §1.2 and §3.3 standardized subordinate and action patterns.
4. *Preservation of Core Invariants*: Full phone speaker volume preserved; zero regression on headphone stereo panning; 100% 9-language translation parity; zero native `AudioTrack` resource leaks.

**Acceptance Criteria (Given-When-Then)**:
• *Given* 3D spatial audio enabled and Right-Hand Traffic configured,
• *When* an approaching vehicle shifts laterally from $x = 0.0\text{ m}$ to $x = -2.0\text{ m}$,
• *Then* the audio chime pans from centered `(1.0, 1.0)` toward the left ear `(1.0, 0.20)`.
• *Given* speed-adaptive pitch modulation enabled,
• *When* a vehicle approaches at $25.0\text{ m/s}$ ($90\text{ km/h}$) versus $5.0\text{ m/s}$ ($18\text{ km/h}$),
• *Then* the alert chime playback pitch scales from `~1.0x` to `~1.28x`.
• *Given* `route == FORCE_SPEAKER` or `route == SYSTEM_DEFAULT` without headphones connected,
• *When* a passing vehicle triggers an alert,
• *Then* stereo gains remain centered `(1.0, 1.0)` to preserve full phone speaker volume.
• *Given* multiple approaching targets including a slow trailing car and a fast approaching threat,
• *When* escalating to `FAST_APPROACHING`,
• *Then* `RadarAlertManager` selects the kinematics of the `FAST_APPROACHING` target to drive alert pitch and panning.
• *Given* `RadarSettingsSection` leaving composition,
• *When* disposed,
• *Then* `RadarAlertManager.releasePreviewSynthesizer()` is invoked releasing native `AudioTrack`s.

**Invariants**: Warm `MODE_STATIC` replay latency preserved without AudioFlinger port teardown; zero volume reduction on phone speaker; zero SQLite schema modifications; 100% 9-language translation parity; zero native resource leaks.

### REQ-TRK-066: Repository-Only Live Recording Service Database Access Layer (Phase C) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-TRK-066`
- **System Requirement(s)**: `SYSREQ-TRK-003`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `app/src/main/java/com/atrainingtracker/trainingtracker/tracker/TrackerService.java`, `app/src/main/java/com/atrainingtracker/banalservice/BANALService.java`, `app/src/main/java/com/atrainingtracker/banalservice/devices/DeviceManager.java`, `app/src/main/java/com/atrainingtracker/trainingtracker/repositories/WorkoutRepository.kt`, `app/src/main/java/com/atrainingtracker/banalservice/repositories/SportTypesRepository.kt`, `app/src/main/java/com/atrainingtracker/banalservice/repositories/DeviceDataRepository.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/database/KnownLocationsRepository.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/database/hrv/WorkoutRrRepository.kt`
- **Rationale**: Direct instantiation of SQLite database manager singletons (`*DatabaseManager.getInstance()`) and raw `Cursor` queries within foreground services (`TrackerService`, `BANALService`) and hardware coordinators (`DeviceManager`) violate SWE.2 Clean Architecture boundaries, couple service lifecycles to low-level SQLite helpers, and impede automated unit testing. All persistence operations across Phase C live recording components SHALL route through domain repositories, and raw `Cursor` extractions for paired devices SHALL be encapsulated behind domain DTOs (`PairedRemoteDeviceDto`).
- **Description**:
  1. *TrackerService Persistence Decoupling (`REQ-TRK-066.1`)*:
     - `TrackerService.java` SHALL eliminate all direct calls to `WorkoutSummariesDatabaseManager`, `WorkoutSamplesDatabaseManager`, `LapsDatabaseManager`, `SportTypeDatabaseManager`, `ActiveDevicesDbHelper`, `WorkoutRrDatabaseManager`, and `KnownLocationsDatabaseManager`.
     - All session initialization, crash-resume rehydration, lap persistence, 1-Hz sample recording, extrema updates, error logging, active device binding, and session finalization SHALL route through `WorkoutRepository`, `SportTypesRepository`, `DeviceDataRepository`, `KnownLocationsRepository`, and `WorkoutRrRepository`.
  2. *BANALService Sport Type Decoupling (`REQ-TRK-066.2`)*:
     - `BANALService.java` SHALL eliminate all direct calls to `SportTypeDatabaseManager.getInstance(...)`.
     - Sport type identifier resolution, UI names, default sport type lookups, and active sport type lists SHALL route through `SportTypesRepository`.
  3. *DeviceManager Decoupling & PairedRemoteDeviceDto (`REQ-TRK-066.3`)*:
     - `DeviceManager.java` SHALL eliminate all direct calls to `DevicesDatabaseManager.getInstance(...)` and raw SQLite queries on `DevicesDbHelper.DEVICES`.
     - `DeviceDataRepository` SHALL expose `getPairedRemoteDevices(protocol)` returning a list of strongly-typed `PairedRemoteDeviceDto` instances, encapsulating device ID, protocol, device type, ANT device number, and Bluetooth MAC address with zero leaky Cursors or SQLite handles.
  4. *High-Frequency Execution & Invariant Preservation (`REQ-TRK-066.4`)*:
     - High-frequency 1-Hz sample recording delegates in `WorkoutRepository` SHALL execute on `TrackerService.mDbExecutor` with zero thread contention or dropped samples.
     - Core system invariants SHALL remain strictly preserved: unconditional `FINISHED = 1` commitment in a minimal transaction (`REQ-TRK-030.1`), mid-workout PRAGMA table info schema discovery (`REQ-TRK-026.4` / `REQ-TRK-051.1`), and bit-exact crash resume (`REQ-TRK-031.3`).
  5. *Zero Backdoor Getters & Service Architecture Cleanliness (`REQ-TRK-066.5`)*:
     - Domain repositories SHALL NOT expose public or internal `get*DatabaseManager()`, `get*DbHelper()`, `SQLiteDatabase`, or raw `Cursor` getters to service callers (adhering to coding standards §2.5).

**Acceptance Criteria (Given-When-Then)**:
• *Given* `TrackerService.java`, `BANALService.java`, and `DeviceManager.java`,
• *When* auditing source code and AST references,
• *Then* zero occurrences of `*DatabaseManager.getInstance(...)` or `*DbHelper.getInstance(...)` exist across all Phase C service files.
• *Given* `DeviceManager.createPairedRemoteDevices(...)`,
• *When* querying paired ANT+ or Bluetooth LE devices,
• *Then* `DeviceDataRepository.getPairedRemoteDevices(protocol)` returns typed `PairedRemoteDeviceDto` objects with zero direct `Cursor` access.
• *Given* an active workout recording session,
• *When* 1-Hz telemetry samples are captured, laps are saved, or a crash-resume occurs,
• *Then* all summary, sample, and lap persistence operate bit-exact and functionally identical to previous database manager behavior.

**Invariants**: Unconditional `FINISHED = 1` transaction committed before metadata updates (`REQ-TRK-030.1`); 1-Hz write cadence on `mDbExecutor` preserved; zero SQLite schema modifications; zero dropped telemetry samples; 100% unit test pass rate.

### REQ-TRK-067: Firmware-Smoothed & Quantized Synthetic RR Stream Detection (HrvSignalQualityAnalyzer) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-TRK-067`
- **System Requirement(s)**: `SYSREQ-TRK-006`, `SYSREQ-TRK-012`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `app/src/main/java/com/atrainingtracker/banalservice/devices/hrv/HrvSignalQualityAnalyzer.kt`, `app/src/main/java/com/atrainingtracker/banalservice/devices/hrv/HrvSignalQualityResult.kt`, `app/src/main/java/com/atrainingtracker/banalservice/devices/HRVMetricsDevice.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/morninghrv/MorningHrvCheckViewModel.kt`, `app/src/main/java/com/atrainingtracker/banalservice/devices/hrv/HrvPostWorkoutRecomputer.kt`
- **Rationale**: Budget dual-band ECG chest straps (e.g. Magene H64/H303, CooSpo) apply internal moving-average smoothing to beat-to-beat intervals in firmware prior to BLE `0x2A37` transmission, while some optical/budget sensors synthesize stepped RR intervals from integer BPM ($RR = 60000 / \text{BPM}$). Because smoothed intervals lack abrupt spike outliers, the Lipponen & Tarvainen (2019) artifact detector reports 0.0% artifacts (green light) while adjacent interval differences collapse ($rMSSD$ 3–8 ms even at rest) and short-scale variance $F(4)$ is erased, artificially inflating DFA $\alpha_1$ into a smooth Brownian regime (1.40–1.85). In real human physiology, $rMSSD < 10.0\text{ ms}$ and DFA $\alpha_1 > 1.35$ are mutually exclusive (intense sympathetic exercise collapses $\alpha_1 \to 0.50$, never $> 1.35$). The system must detect smoothed and quantized synthetic streams using Turning-Point Ratio ($TPR$), zero-diff rate, and discordance gates without falsely penalizing authentic exercise or resting ECG.
- **Description**:
  1. *Stateless Signal Quality Classifier (`REQ-TRK-067.1`)*:
     - `HrvSignalQualityAnalyzer.kt` SHALL provide a pure, stateless evaluation function analyzing a window of RR intervals and returning structured `HrvSignalQualityResult` (`status: HrvSignalQualityStatus`, `tpr: Double`, `zeroDiffRate: Double`, `rmssdMs: Double`, `dfaAlpha1: Double`, `artifactRate: Double`).
     - Supported status values SHALL include `VALID`, `INSUFFICIENT_DATA`, `HIGH_ARTIFACTS`, `SMOOTHED_STREAM`, and `QUANTIZED_SYNTHETIC`.
  2. *Data Sufficiency & Artifact Pre-Gating (`REQ-TRK-067.2`)*:
     - If the beat sequence contains fewer than 30 beats ($N < 30$), the analyzer SHALL return status `INSUFFICIENT_DATA`.
     - If the artifact rate exceeds 5.0% ($> 0.05$), the analyzer SHALL return status `HIGH_ARTIFACTS`.
  3. *Smoothed Stream Detection via Discordance & Turning-Point Ratio (`REQ-TRK-067.3`)*:
     - The analyzer SHALL flag the window as `SMOOTHED_STREAM` if:
       a. Discordance: $rMSSD < 10.0\text{ ms}$ AND DFA $\alpha_1 > 1.35$ AND accompanied by either suppressed Turning-Point Ratio ($TPR < 0.28$) or extreme variance collapse ($rMSSD < 2.0\text{ ms}$); OR
       b. Turning-Point Ratio ($TPR$) of consecutive non-zero differences $\Delta RR_i = RR_i - RR_{i-1}$ satisfies $TPR < 0.20$ alongside DFA $\alpha_1 > 1.30$.
  4. *Quantized Synthetic RR Detection (`REQ-TRK-067.4`)*:
     - The analyzer SHALL flag the window as `QUANTIZED_SYNTHETIC` if more than 55% ($> 0.55$) of consecutive beat pairs satisfy $|\Delta RR_i| < 1.0\text{ ms}$ over $\ge 30$ beats.
  5. *Preservation of Authentic Physiology Invariants (`REQ-TRK-067.5`)*:
     - Authentic resting ECG ($rMSSD \approx 42\text{ ms}$, $\alpha_1 \approx 1.12$, normal RSA turning points) SHALL evaluate to `VALID`.
     - Authentic high-intensity exercise ECG ($rMSSD \approx 4.5\text{ ms}$, $\alpha_1 \approx 0.48$) SHALL evaluate to `VALID` and MUST NEVER be falsely flagged as `SMOOTHED_STREAM` or `QUANTIZED_SYNTHETIC`.
     - Authentic resting sinus rhythm under sympathetic/evening/orthostatic conditions with low vagal tone and baroreflex Mayer-wave drift ($rMSSD < 10.0\text{ ms}$, DFA $\alpha_1 > 1.35$, $TPR \ge 0.28$, e.g. Polar H10 with $rMSSD = 4.5\text{ ms}$, $\alpha_1 = 1.52$, $TPR = 0.38$) SHALL evaluate to `VALID`.
  6. *Engine Telemetry & Service Wiring (`REQ-TRK-067.6`)*:
     - `HRVMetricsDevice.kt` SHALL expose `@Volatile var signalQualityResult: HrvSignalQualityResult` updated on each 5s evaluation tick, resetting to default state upon `resetSession()` (`Rule 51`/`52`).
     - `MorningHrvCheckViewModel.kt` SHALL evaluate signal quality at completion of 60s/120s measurements and hold the status in `MorningHrvUiState`.
     - `HrvPostWorkoutRecomputer.kt` SHALL expose helper evaluation for post-workout RR streams.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an empirical Magene-style smoothed series ($rMSSD \approx 3\text{--}8\text{ ms}$, $\alpha_1 > 1.35$ with $TPR < 0.28$, or low $TPR < 0.20$ with $\alpha_1 > 1.30$),
• *When* evaluated by `HrvSignalQualityAnalyzer.analyze(...)`,
• *Then* `status` equals `SMOOTHED_STREAM`.
• *Given* an authentic resting ECG series with baroreflex Mayer drift ($rMSSD = 4.5\text{ ms}$, $\alpha_1 = 1.52$, $TPR = 0.38$),
• *When* evaluated by `HrvSignalQualityAnalyzer.analyze(...)`,
• *Then* `status` equals `VALID` (no false-positive smoothed sensor warning).
• *Given* a quantized constant-BPM synthetic series derived from $RR = 60000 / \text{integer\_BPM}$ with $>55\%$ $|\Delta RR| < 1.0\text{ ms}$,
• *When* evaluated by `HrvSignalQualityAnalyzer.analyze(...)`,
• *Then* `status` equals `QUANTIZED_SYNTHETIC`.
• *Given* an authentic resting ECG series ($rMSSD \approx 42\text{ ms}$, $\alpha_1 \approx 1.12$),
• *When* evaluated by `HrvSignalQualityAnalyzer.analyze(...)`,
• *Then* `status` equals `VALID`.
• *Given* an authentic high-intensity exercise ECG series ($rMSSD \approx 4.5\text{ ms}$, $\alpha_1 \approx 0.48$),
• *When* evaluated by `HrvSignalQualityAnalyzer.analyze(...)`,
• *Then* `status` equals `VALID` (never falsely flagged as smoothed or synthetic).
• *Given* an RR stream with artifact rate $> 5.0\%$,
• *When* evaluated by `HrvSignalQualityAnalyzer.analyze(...)`,
• *Then* `status` equals `HIGH_ARTIFACTS`.
• *Given* an RR stream with $< 30$ beats,
• *When* evaluated by `HrvSignalQualityAnalyzer.analyze(...)`,
• *Then* `status` equals `INSUFFICIENT_DATA`.

**Requirement Archaeology & Chesterton's Fence (REQ-PRO-022)**:
- `Original Requirement ID & Target`: `REQ-TRK-067.3` (Discordance Gate, ATT-6744).
- `Historical Origin & Commit Trace`: Commit `5551c89e` (`ATT-6744`, Sprint 2026-46.3).
- `Root Reason for Existing Formulation`: Unconditionally assumed $rMSSD < 10\text{ ms}$ and $\alpha_1 > 1.35$ were physiologically discordant, based on high-intensity exercise dynamics where $\alpha_1 \to 0.50$, overlooking resting/orthostatic Mayer-wave baroreflex drift where $\alpha_1$ legitimately exceeds $1.35$ while $TPR \ge 0.28$.
- `Preservation of Core Invariants`: Firmware-smoothed series ($TPR < 0.20$ or discordant $TPR < 0.28$) remain 100% detected; authentic resting sinus rhythm is preserved without false alerts.

**Invariants**: Zero false-positive smoothing flags during authentic intense exercise; Rule 51 (state seeding parity) & Rule 52 (presence gating before RR arrival) preserved in `HRVMetricsDevice`; zero SQLite schema modifications; 100% unit test pass rate.

### REQ-TRK-068: Smoothed RR Stream Warnings & Sensor Compatibility Guidance across Presentation Surfaces [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-TRK-068`
- **System Requirement(s)**: `SYSREQ-TRK-006`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit / Review
- **Implementation**: `app/src/main/java/com/atrainingtracker/trainingtracker/ui/hrv/HrvInfoBottomSheet.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/hrv/MorningHrvCheckScreen.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/hrv/HrvAlpha1ScatterCard.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/cockpit/HrvZoneIndicator.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/viewmodel/TrackingViewModel.kt`, `app/src/main/res/values*/strings_hrv.xml`
- **Rationale**: When athletes pair budget ECG chest straps applying firmware moving-average smoothing (e.g. Magene H64/H303, CooSpo) or synthetic stepped RR streams, the outlier filter reports 0.0% artifacts while DFA $\alpha_1$ is falsely inflated into an easy aerobic Zone 2 (> 1.40) and $rMSSD$ collapses. Without explicit UI warnings, athletes pacing live efforts receive deceptive guidance, morning readiness baselines ($SWC$) are polluted with artificially low $rMSSD$, and athletes are unaware their sensor hardware is unsuitable for aerobic threshold estimation. The presentation layer must surface prominent cautionary warnings across all 4 touchpoints and provide clear sensor hardware recommendations with 9-language parity.
- **Description**:
  1. *HrvInfoBottomSheet Sensor Recommendation Modernization (`REQ-TRK-068.1`)*:
     - `HrvInfoBottomSheet.kt` and `strings_hrv.xml` (`hrv_info_sensor_recommendation_desc`) SHALL explicitly distinguish recommended unsmoothed ECG straps (Polar H10, Polar H9, Garmin HRM-Dual, HRM-Pro, HRM-Pro Plus) from unsuitable sensors (optical wrist sensors, Magene, CooSpo firmware-smoothed straps).
  2. *Live Cockpit Smoothed Stream Warning & Zone Suppression (`REQ-TRK-068.2`)*:
     - `HrvInfoBottomSheet.kt` SHALL render a top warning banner when the active device `signalQualityStatus` is `SMOOTHED_STREAM` or `QUANTIZED_SYNTHETIC`.
     - `HrvZoneIndicator.kt` and `TrackingViewModel.kt` SHALL suppress/caution the green aerobic Zone 2 indicator when `isSmoothedStream` is true, replacing misleading green feedback with a neutral warning state.
  3. *Morning HRV Check Smoothed Warning Card & Dynamic Action Button Prominence (`REQ-TRK-068.3`, refined in `ATT-9833`)*:
     - `MorningHrvCheckScreen.kt` SHALL render a dedicated `SmoothedSignalWarningCard` when measurement completion yields `signalQualityStatus == SMOOTHED_STREAM` or `QUANTIZED_SYNTHETIC`, cautioning the athlete that firmware smoothing suppresses $rMSSD$ and advising against saving into longitudinal readiness baselines.
     - When discard is recommended (`recommendDiscard == true`, due to `highArtifactWarning` or `signalQualityStatus` in `SMOOTHED_STREAM`, `QUANTIZED_SYNTHETIC`, `HIGH_ARTIFACTS`), the reading SHALL **not** be auto-saved (`isSaved == false`), and the action bar directly beneath `ReadinessResultCard` (above the `HorizontalDivider` and `MorningWellnessInputCard`) SHALL emphasize:
       a. *Verwerfen* (Discard) as the primary filled `Button`.
       b. *Speichern* (Save) as the secondary `OutlinedButton`.
     - When a reading is already persisted (`isSaved == true`, e.g. auto-saved clean completion or manually saved reading), `ReadinessResultCard` SHALL display the saved confirmation indicator and the action bar directly beneath `ReadinessResultCard` SHALL render *Verwerfen* (Discard) as a secondary `OutlinedButton`.
     - Action buttons SHALL enforce `Modifier.heightIn(min = 52.dp)` and button text SHALL specify `maxLines = 1` with `softWrap = false` and `overflow = TextOverflow.Ellipsis`, preventing multi-line wrapping and vertical slicing/clipping.
  4. *Post-Workout DFA Alpha 1 Scatter Warning Banner (`REQ-TRK-068.4`)*:
     - `HrvAlpha1ScatterCard.kt` SHALL render an inline warning banner when workout RR intervals were detected as firmware-smoothed or synthetic (`isSmoothedStream == true`), indicating that $\alpha_1 = 0.75$ ($HRVT_1$) and $\alpha_1 = 0.50$ ($HRVT_2$) threshold estimates are uncalibrated.
  5. *9-Language Localization Parity & Copy Polish (`REQ-TRK-068.5`)*:
     - All user-facing strings across warnings and sensor recommendations SHALL maintain 100% parity across all 9 canonical locales (`values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/`).
     - `morning_hrv_subtitle` SHALL use natural resting guidance phrasing across all 9 locales (DE: *"Ruhemessung direkt nach dem Aufwachen"*; EN: *"Resting measurement right after waking"*).
     - `ReadinessResultCard` SHALL display dedicated title `morning_hrv_result_title` (DE: *"Messergebnis"*; EN: *"Measurement Result"*) rather than duplicating `morning_hrv_state_completed`.
     - `morning_hrv_btn_save` SHALL be shortened to a single-word verb (DE: *"Speichern"*; EN: *"Save"*) matching *"Verwerfen"* across all 9 locales.
  6. *Presentation Invariants & Theme Parity (`REQ-TRK-068.6`)*:
     - Warning banners SHALL use centralized `TTColor.ArtifactWarning*` / `TTColor.Warning` theme tokens (Rule 71).
     - Standard zone pacing on valid unsmoothed streams and independent $> 5\%$ artifact warning cards SHALL continue to function without regression.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `HrvInfoBottomSheet`,
• *When* the sensor recommendation section is rendered,
• *Then* it explicitly lists Polar H10/H9 and Garmin HRM-Dual/Pro as recommended, and optical sensors and Magene/CooSpo smoothed straps as unsuitable.
• *Given* `HRVMetricsDevice.signalQualityResult.status == SMOOTHED_STREAM`,
• *When* opening `HrvInfoBottomSheet` or viewing live DFA $\alpha_1$ cockpit tile,
• *Then* `HrvInfoBottomSheet` displays a top warning banner and the cockpit suppresses the green Zone 2 indicator.
• *Given* `MorningHrvCheckViewModel` completes with `signalQualityStatus == SMOOTHED_STREAM` or `QUANTIZED_SYNTHETIC`,
• *When* rendering `MorningHrvCheckScreen`,
• *Then* a dedicated `SmoothedSignalWarningCard` is displayed above the readiness actions.
• *Given* `MorningHrvCheckScreen` with `recommendDiscard == true`,
• *When* rendering completion action buttons,
• *Then* *Verwerfen* is rendered as the primary filled `Button` and *Speichern* is rendered as secondary `OutlinedButton`.
• *Given* the German locale on `MorningHrvCheckScreen`,
• *When* viewing the top bar and completed result card,
• *Then* the subtitle reads *"Ruhemessung direkt nach dem Aufwachen"*, the card title reads *"Messergebnis"*, and the save button reads *"Speichern"* on a single line without vertical clipping.
• *Given* a workout session with smoothed RR intervals,
• *When* `HrvAlpha1ScatterCard` is displayed,
• *Then* an inline warning banner informs the user that threshold estimates are uncalibrated due to sensor smoothing.
• *Given* all 9 supported locales,
• *When* checking `strings_hrv.xml`,
• *Then* all new warning and recommendation strings have 100% key and format-specifier parity.

**Requirement Archaeology & Chesterton's Fence (REQ-PRO-022)**:
- `Original Requirement ID & Target`: `REQ-TRK-068.3` & `REQ-TRK-068.5` (Morning HRV warnings and strings, ATT-6745).
- `Historical Origin & Commit Trace`: Commit `fb6797a7` (`ATT-6745`, Sprint 2026-46.3).
- `Root Reason for Existing Formulation`: ATT-6745 introduced warning cards and action buttons with fixed `52.dp` height and static save prominence, without dynamic discard highlighting when bad data was detected, and used literal translations that caused two-line button text clipping.
- `Preservation of Core Invariants`: Theme colors, warning card conditions, and standard save workflows are preserved while UI ergonomics and button hierarchy are aligned with recommended user actions.

**Invariants**: Independent $> 5\%$ artifact warnings preserved; Rule 71 theme tokens enforced; Rule 72 modal sheet scrolling safety maintained; zero SQLite schema modifications; 100% unit test pass rate.

### REQ-TRK-069: ANT+ UTC Epoch Timestamping, Reconnection Sensor Registration & BLE Bundled Drift Guard [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-TRK-069`
- **System Requirement(s)**: `SYSREQ-TRK-003`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `app/src/main/java/com/atrainingtracker/banalservice/devices/ANTHeartRateDevice.java`, `app/src/main/java/com/atrainingtracker/banalservice/devices/BTLEHeartRateDevice.java`, `app/src/main/java/com/atrainingtracker/banalservice/devices/hrv/HRVMetricsDevice.kt`
- **Rationale**: Real-time HRV metrics (`rMSSD`, `DFA a1`) and lossless `WorkoutRrIntervals` persistence require accurate UTC Unix epoch timestamps across hardware acquisition interfaces. Under `ATT-3540`/`ATT-6742`, ANT+ `estTimestamp` was passed as raw boot-relative time (`SystemClock.elapsedRealtime()`), causing immediate eviction in `HRVMetricsDevice.pruneOldBeats()` and near-1970 timestamp corruption. Additionally, `unregisterSensors()` in both ANT+ and BLE drivers failed to clear `mRrIntervalSensor`, preventing sensor re-registration upon device reconnection. Finally, BLE bundled RR packets anchored the first beat instead of the newest beat and accumulated integer millisecond rounding errors, triggering spurious `ARTIFACT_GAP` drift events after 30–40 min. Hardware drivers must convert ANT+ timestamps to UTC epoch ms, reset sensor handles on disconnect, anchor bundled BLE packets to arrival time, and accumulate timestamps with sub-millisecond precision.
- **Description**:
  1. *ANT+ estTimestamp UTC Epoch Conversion (`REQ-TRK-069.1`)*:
     - `ANTHeartRateDevice.java` SHALL convert `estTimestamp` from boot-relative monotonic time to UTC epoch milliseconds: `epochOffset = System.currentTimeMillis() - SystemClock.elapsedRealtime()`, setting `beatTimestampMs = (estTimestamp > 0) ? (epochOffset + estTimestamp) : System.currentTimeMillis()`.
     - When `estTimestamp <= 0` or upon gap recovery / `DataState.ZERO_DETECTED`, `beatTimestampMs` SHALL fall back safely to `System.currentTimeMillis()`.
     - ANT+ beats delivered to `HRVMetricsDevice` SHALL survive `pruneOldBeats(now)` evaluation over the 120s sliding window without spurious eviction.
  2. *Driver Reconnection Sensor Re-Registration (`REQ-TRK-069.2`)*:
     - `ANTHeartRateDevice.unregisterSensors()` and `BTLEHeartRateDevice.unregisterSensors()` SHALL set `mRrIntervalSensor = null`.
     - On sensor reconnection and subsequent `registerSensors()` execution, `mRrIntervalSensor` SHALL be newly instantiated and registered with `addAndRegisterSensor`, ensuring continuous RR beat streaming after reconnect.
  3. *BLE Bundled RR Backward Anchoring & Sub-ms Drift Guard (`REQ-TRK-069.3`)*:
     - In `BTLEHeartRateDevice.java`, when receiving bundled RR packets ($K > 1$), the most recent beat ($K$) SHALL be anchored to `packetArrivalMs`, and prior beats ($1 \dots K-1$) SHALL be back-calculated in reverse: `t_{k-1} = t_k - RR_k`.
     - Continuous timestamp accumulation SHALL maintain floating-point (`double`) precision to prevent integer round-off drift accumulation, guaranteeing that drift against phone arrival clock remains $< 2000\text{ ms}$ over $\ge 60\text{ min}$ of continuous streaming without packet loss.
  4. *End-to-End ANT+ & BLE Integration Integrity (`REQ-TRK-069.4`)*:
     - Integration tests wiring `ANTHeartRateDevice` into `HRVMetricsDevice` SHALL verify that valid ANT+ beat streams compute non-zero `rMSSD` and valid `DFA a1` in real-time.
     - Core invariants (`deltaC == 1` continuity guard, `ARTIFACT_GAP` on packet drop, optical sensor fallback `flag = 0x00`) SHALL remain 100% preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `ANTHeartRateDevice` receiving an RR event with `estTimestamp > 0`,
• *When* calculating `beatTimestampMs`,
• *Then* `beatTimestampMs` equals `(System.currentTimeMillis() - SystemClock.elapsedRealtime()) + estTimestamp` within $\pm 50\text{ ms}$ of `System.currentTimeMillis()`.
• *Given* `ANTHeartRateDevice` connected to `HRVMetricsDevice`,
• *When* continuous ANT+ beats are streamed over 120 seconds,
• *Then* `HRVMetricsDevice.pruneOldBeats()` retains all active window beats and computes valid real-time `rMSSD` and `DFA a1`.
• *Given* `ANTHeartRateDevice` or `BTLEHeartRateDevice`,
• *When* `unregisterSensors()` is called followed by `registerSensors()`,
• *Then* `mRrIntervalSensor` is not null and is active in `MyDevice`.
• *Given* `BTLEHeartRateDevice` receiving a bundled packet of 3 RR intervals at `t = 10000 ms` with intervals [800 ms, 810 ms, 820 ms],
• *When* timestamps are computed,
• *Then* Beat 3 has timestamp `10000 ms`, Beat 2 has `9180 ms`, and Beat 1 has `8370 ms`.
• *Given* `BTLEHeartRateDevice` running a continuous 60-minute session (3600 beats) without packet loss,
• *When* tracking cumulative drift against arrival time,
• *Then* $|t_{\text{cumulative}} - t_{\text{arrival}}| < 2000\text{ ms}$ and zero false `ARTIFACT_GAP` events are emitted.

**Invariants**: `deltaC == 1` ANT+ continuity check preserved; `ARTIFACT_GAP` emitted on genuine packet drop; 1-Hz HR display unaffected; optical sensor fallback intact; zero SQLite schema modifications; 100% unit test pass rate.

### REQ-TRK-070: 2-Level Sensor Hierarchy (SensorSubCategory), Unified HRV/Radar Groups & Complete ActivityType Sensor Mapping [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-TRK-070`
- **System Requirement(s)**: `SYSREQ-TRK-006`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `app/src/main/java/com/atrainingtracker/banalservice/sensor/SensorCategory.java`, `app/src/main/java/com/atrainingtracker/banalservice/sensor/SensorSubCategory.java`, `app/src/main/java/com/atrainingtracker/banalservice/sensor/SensorType.java`, `app/src/main/java/com/atrainingtracker/banalservice/ActivityType.java`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/tracking/editsensorfield/EditSensorFieldDialog.kt`
- **Rationale**: Since `ATT-3852` introduced the 7-category accordion in `EditSensorFieldDialog.kt` (`REQ-UI-395`), telemetry metrics have grown from 43 to 63 constants (50 cockpit-selectable), creating significant UX and architectural friction: `POWER_AND_PEDALING` contains 22 flat metrics, and `SYSTEM_ENVIRONMENT_AND_DIAGNOSTICS` contains 16 mixed metrics; HRV metrics are fragmented across Heart Rate (`HRV_DFA_A1`, `HRV_RMSSD`) and System Diagnostics (`RR_INTERVAL`, `HRV_ARTIFACT_RATE`); `CADENCE` is stranded under a running icon in cycling; `ELEVATION_AND_NAVIGATION` mentions navigation without selectable navigational coordinates; 10 telemetry metrics (8 power duration metrics `POWER_5S..20M`, `POWER_PEAK_5S..20M` and 2 radar v2 metrics `RADAR_PASSING_DISTANCE_m`, `RADAR_LARGE_VEHICLE_COUNT`) are missing from `ActivityType.getSensorTypeArray()`; `CALORIES` is commented out across 3 profiles; and athletes have no visual indicators in the picker for Bar (`isBarSupported`) or Graph (`isGraphSupported`) capabilities. The system must establish a 2-level taxonomy (`SensorCategory` and `SensorSubCategory`), wire all missing telemetry into `ActivityType`, and provide a 2-level accordion with capability badges in `EditSensorFieldDialog.kt`.
- **Description**:
  1. *Authoritative 6-Group Top-Level Category Taxonomy (`REQ-TRK-070.1`)*:
     - `com.atrainingtracker.banalservice.sensor.SensorCategory` SHALL define exactly 6 top-level categories:
       1. `POWER_AND_PEDALING` (`R.string.sensor_category_power_and_pedaling`, `R.drawable.ic_power`)
       2. `HEART_RATE_AND_ENERGY` (`R.string.sensor_category_heart_rate_and_energy`, `R.drawable.ic_heart_rate`): unifies all 5 HRV metrics (`HRV_DFA_A1`, `HRV_RMSSD`, `RR_INTERVAL`, `HRV_ARTIFACT_RATE`, `LIVE_HR_DRIFT`), heart rate (`HR`), and energy (`CALORIES`).
       3. `SPEED_PACE_AND_DISTANCE` (`R.string.sensor_category_speed_pace_and_distance`, `R.drawable.ic_speed`): merges `CADENCE` and `STRIDES`, eliminating stranded cadence.
       4. `TIME_AND_LAPS` (`R.string.sensor_category_time_and_laps`, `R.drawable.ic_time_active`)
       5. `ELEVATION` (`R.string.sensor_category_elevation`, `R.drawable.ic_altitude`): renamed from `ELEVATION_AND_NAVIGATION`.
       6. `SYSTEM_ENVIRONMENT_AND_DIAGNOSTICS` (`R.string.sensor_category_system_environment_and_diagnostics`, `R.drawable.ic_battery_full`): radar safety, battery, ambient temperature, and system diagnostics.
     - Legacy enums `CADENCE_AND_RUNNING` and `ELEVATION_AND_NAVIGATION` SHALL be eliminated.
  2. *SensorSubCategory Hierarchy & SensorType Mapping (`REQ-TRK-070.2`)*:
     - `com.atrainingtracker.banalservice.sensor.SensorSubCategory` SHALL define 9 sub-categories with localized title resource IDs (`getTitleResId()`):
       1. `POWER_LOAD` (`R.string.sensor_sub_category_power_load`): `NORMALIZED_POWER`, `POWER_TO_WEIGHT`, `INTENSITY_FACTOR`, `TSS`, `WORK_KJ`
       2. `POWER_ROLLING` (`R.string.sensor_sub_category_power_rolling`): `POWER_5S`, `POWER_1M`, `POWER_5M`, `POWER_20M`
       3. `POWER_PEAK` (`R.string.sensor_sub_category_power_peak`): `POWER_PEAK_5S`, `POWER_PEAK_1M`, `POWER_PEAK_5M`, `POWER_PEAK_20M`
       4. `PEDALING_DYNAMICS` (`R.string.sensor_sub_category_pedaling_dynamics`): `TORQUE`, `PEDAL_POWER_BALANCE`, `PEDAL_SMOOTHNESS`, `PEDAL_SMOOTHNESS_L`, `PEDAL_SMOOTHNESS_R`, `TORQUE_EFFECTIVENESS_L`, `TORQUE_EFFECTIVENESS_R`
       5. `HRV_AND_DRIFT` (`R.string.sensor_sub_category_hrv_and_drift`): `HRV_DFA_A1`, `HRV_RMSSD`, `RR_INTERVAL`, `HRV_ARTIFACT_RATE`, `LIVE_HR_DRIFT`
       6. `LAP_METRICS` (`R.string.sensor_sub_category_lap_metrics`): `TIME_LAP`, `DISTANCE_m_LAP`, `LAP_NR`
       7. `RADAR_SAFETY` (`R.string.sensor_sub_category_radar_safety`): `RADAR_THREAT_COUNT`, `RADAR_CLOSEST_RANGE_m`, `RADAR_APPROACH_SPEED_mps`, `RADAR_THREAT_SEVERITY`, `RADAR_PASSING_DISTANCE_m`, `RADAR_LARGE_VEHICLE_COUNT`
       8. `AMBIENT_TEMPERATURE` (`R.string.sensor_sub_category_ambient_temperature`): `TEMPERATURE`, `TEMPERATURE_MIN`, `TEMPERATURE_MAX`
       9. `PHONE_BATTERY_GROUP` (`R.string.sensor_sub_category_phone_battery`): `PHONE_BATTERY`, `BATTERY_REMAINING_TIME`
     - `SensorType` SHALL expose `@Nullable public SensorSubCategory getSubCategory()`.
     - Direct core metrics (`POWER`, `W_PRIME_BAL`, `HR`, `CALORIES`, `SPEED_mps`, `PACE_spm`, `DISTANCE_m`, `CADENCE`, `STRIDES`, `TIME_ACTIVE`, `TIME_TOTAL`, `TIME_OF_DAY`, `ALTITUDE`, `ASCENT`, `DESCENT`, `SLOPE`, `VERTICAL_SPEED`, `BEARING`, `LINE_DISTANCE_m`, `LATITUDE`, `LONGITUDE`, `ACCURACY`, `SENSORS`, `ACCUMULATED_SENSORS`) SHALL return `null` for `getSubCategory()`.
     - All 63 `SensorType` constants SHALL map to their designated `SensorCategory` and `@Nullable SensorSubCategory`.
  3. *ActivityType Sensor Telemetry Wiring & Priority Athletic Ordering (`REQ-TRK-070.3`)*:
     - `ActivityType.getSensorTypeArray()` SHALL wire all 8 missing Power Duration metrics (`POWER_5S`, `POWER_1M`, `POWER_5M`, `POWER_20M`, `POWER_PEAK_5S`, `POWER_PEAK_1M`, `POWER_PEAK_5M`, `POWER_PEAK_20M`) into `BIKE_POWER`, achieving 100% parity with `CyclingPowerMetricsDevice.java`.
     - `ActivityType.getSensorTypeArray()` SHALL wire both Radar V2 metrics (`RADAR_PASSING_DISTANCE_m`, `RADAR_LARGE_VEHICLE_COUNT`) into cycling profiles (`BSportType.BIKE`). Radar metrics SHALL NOT be included in running or non-cycling profiles.
     - `CALORIES` SHALL be uncommented and enabled across all sports profiles where previously disabled.
     - Metrics within `getSensorTypeArray()` SHALL be ordered by athletic priority: primary immediate telemetry (Power, HR, Speed, Cadence) precedes calculated load metrics, duration benchmarks, pedaling dynamics, and diagnostic metadata.
  4. *2-Level Nested Accordion Selector & Capability Badging in EditSensorFieldDialog (`REQ-TRK-070.4`)*:
     - `EditSensorFieldDialog.kt` (`SensorTypeSelectorSection`) SHALL present a 2-level accordion hierarchy:
       - 6 top-level `SensorCategory` accordion headers.
       - Inside each expanded category, direct core metrics (`subCategory == null`) SHALL be rendered immediately at the top for instant 1-tap selection.
       - Sub-category items SHALL be grouped into collapsible `SensorSubCategory` accordion cards.
       - Upon opening the dialog or changing selection, the active `SensorType`'s parent `SensorCategory` and child `SensorSubCategory` (if present) SHALL be automatically expanded.
       - When the athlete enters a search query, matching categories and sub-categories SHALL expand automatically.
       - Each sensor type item row SHALL display compact capability badges:
         - A "Bar" badge if `TrackingViewsDbHelper.isBarSupported(sensorType, activityType)` is true.
         - A "Graph" badge if `TrackingViewsDbHelper.isGraphSupported(sensorType)` is true.
     - Strict preservation of `AppModalBottomSheet` scroll safety (Section 5.8): all accordions and rows SHALL render within standard `Column` layouts without nested scroll containers.
  5. *9-Language Localization Parity (`REQ-TRK-070.5`)*:
     - All category and sub-category title string resources (`sensor_category_*`, `sensor_sub_category_*`) SHALL achieve 100% parity across all 9 application locales: English (`values/`), German (`values-de/`), Spanish (`values-es/`), French (`values-fr/`), Italian (`values-it/`), Japanese (`values-ja/`), Dutch (`values-nl/`), Polish (`values-pl/`), and Portuguese (`values-pt/`).
     - Capability badges SHALL provide localized accessibility descriptions and labels.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: `REQ-UI-395` (*Categorized & Searchable SensorType Selector in EditSensorFieldDialog*), targeting `SensorCategory.java`, `SensorType.java`, `ActivityType.java`, and `EditSensorFieldDialog.kt`.
2. *Historical Origin & Commit Trace*: Introduced in `ATT-3852` (commit `14292b35206`), refined in `ATT-3542` (`REQ-TRK-061`) and `ATT-5879`.
3. *Root Reason for Existing Formulation*: 7 flat categories were created for 43 metrics. As metrics grew to 63 (with 50 cockpit-selectable), `POWER_AND_PEDALING` expanded to 22 flat metrics and `SYSTEM_ENVIRONMENT_AND_DIAGNOSTICS` expanded to 16 mixed metrics; HRV was split across HR and Diagnostics; Cadence sat stranded in a running-focused category; and 10 telemetry metrics were omitted from `ActivityType.getSensorTypeArray`.
4. *Preservation of Core Invariants*: All 63 `SensorType` enum identifiers and integer IDs remain unchanged. Persistence schema in `ROWS_TABLE` stores `sensorType.name()`, preserving backward compatibility. Section 5.8 bottom-sheet scroll safety (no nested scrollable containers) is strictly maintained. 9-language translation parity across all new and existing category/sub-category string keys is preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `SensorCategory.values()` and `SensorSubCategory.values()`,
• *When* evaluated by unit tests,
• *Then* exactly 6 top-level categories and 9 sub-categories exist, and all 63 `SensorType` constants map to valid categories and expected sub-categories (or null for direct core metrics).
• *Given* `ActivityType.BIKE_POWER`,
• *When* `getSensorTypeArray()` is inspected,
• *Then* all 8 Power Duration metrics (`POWER_5S..20M`, `POWER_PEAK_5S..20M`) are present and match `CyclingPowerMetricsDevice.java`.
• *Given* `ActivityType` profiles for cycling and non-cycling sports,
• *When* `getSensorTypeArray()` is evaluated,
• *Then* Radar metrics (including `RADAR_PASSING_DISTANCE_m` and `RADAR_LARGE_VEHICLE_COUNT`) are present only in cycling profiles, and `CALORIES` is present across active profiles.
• *Given* `EditSensorFieldDialog.kt`,
• *When* the selector is opened with a selected sensor having a sub-category,
• *Then* its category and sub-category are auto-expanded, direct metrics appear at the category top, and capability badges ("Bar", "Graph") are visible matching `TrackingViewsDbHelper`.
• *Given* all 9 locale directories,
• *When* audited by localization parity tests,
• *Then* 100% of category and sub-category title strings exist without missing translations or malformed format tokens.

**Invariants**: All 63 `SensorType` enum names and ordinals preserved; zero SQLite schema modifications; Section 5.8 bottom sheet scroll safety preserved; 100% unit and localization test pass rate.

### REQ-TRK-071: Google Fused Location Registration Idempotency & Teardown Lifecycle [Verified]
- **Tests**: `TST-TRK-071`
- **System Requirement(s)**: `SYSREQ-TRK-004`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `SpeedAndLocationDevice_GoogleFused.java`
- **Rationale**: When tracking with Google Fused (`SpeedAndLocationDevice_GoogleFused`), Android lifecycle and tracking startup invoke `BANALService.checkOrInitializeLocationDevices()` repeatedly across UI and service entry points (e.g. `MainActivityWithNavigation.onResume`, `ControlTrackingScreen` composition and start button, `TrainingApplication.startTracking`, and `TrackerService` connection/start). Without internal registration state tracking, `checkOrReRegisterLocationUpdates()` executed `LocationServices.FusedLocationApi.requestLocationUpdates(...)` on every invocation, creating up to 7 concurrent duplicate listeners in Google Play Services and flooding Logcat 6 times per second (`location delivery to %s blocked - too fast`). Furthermore, `shutDown()` failed to unregister listeners via `LocationServices.FusedLocationApi.removeLocationUpdates(...)`, leaking active registrations until process death. Introducing an idempotent `mUpdatesRegistered` guard and clean defensive lifecycle teardown guarantees strictly at most 1 active listener while preserving permission recovery (ATT-6683, Parent Epic ATT-166, refining `REQ-STB-004`).
- **Description**:
1. *Idempotent Registration Guard (`REQ-TRK-071.1`)*:
• `SpeedAndLocationDevice_GoogleFused` SHALL maintain an internal registration flag `mUpdatesRegistered` (initially `false`).
• In `onConnected()` and `checkOrReRegisterLocationUpdates()`, if `mUpdatesRegistered == true`, the device SHALL immediately return without invoking `LocationServices.FusedLocationApi.requestLocationUpdates(...)`.
2. *State Flag Transition on Registration (`REQ-TRK-071.2`)*:
• Upon successfully requesting location updates via `LocationServices.FusedLocationApi.requestLocationUpdates(...)`, `SpeedAndLocationDevice_GoogleFused` SHALL set `mUpdatesRegistered = true`.
3. *Defensive Lifecycle Teardown & Clean Unregistration (`REQ-TRK-071.3`)*:
• In `shutDown()`, if `mGoogleApiClient != null && mGoogleApiClient.isConnected()`, `SpeedAndLocationDevice_GoogleFused` SHALL invoke `LocationServices.FusedLocationApi.removeLocationUpdates(mGoogleApiClient, this)` within a defensive try-catch block, reset `mUpdatesRegistered = false`, and disconnect the client.
4. *Connection State Reset (`REQ-TRK-071.4`)*:
• Upon `onConnectionSuspended()` or `onConnectionFailed()`, `SpeedAndLocationDevice_GoogleFused` SHALL reset `mUpdatesRegistered = false`.
5. *Registration State Observability (`REQ-TRK-071.5`)*:
• `SpeedAndLocationDevice_GoogleFused` SHALL expose `public synchronized boolean isLocationUpdatesRegistered()` returning `mUpdatesRegistered` for contract verification and parity with `SpeedAndLocationDevice_GPS`.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new requirement `REQ-TRK-071`, refining `REQ-STB-004` (*Resilient Location Provider Initialization & Device Hardware Fault Tolerance*). Targets `SpeedAndLocationDevice_GoogleFused.java`.
2. *Historical Origin & Commit Trace*: `ATT-3045` (commit `53ba5fa8`). Introduced `checkOrReRegisterLocationUpdates()` to re-attempt provider registration following runtime permission grants.
3. *Root Reason for Existing Formulation*: `SpeedAndLocationDevice_GPS` received the `mUpdatesRegistered` guard and unregistration teardown in `ATT-3045`, but `SpeedAndLocationDevice_GoogleFused` omitted them, causing Google Play Services to accumulate concurrent listeners whenever tracking startup triggered multiple checks.
4. *Preservation of Core Invariants*: Runtime permission recovery on fresh installs or late permission grants is fully preserved (if permission is granted after initial connection, `checkOrReRegisterLocationUpdates()` proceeds because `!mUpdatesRegistered`). GoogleApiClient architecture (`SYSREQ-TRK-004`) is strictly maintained.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `SpeedAndLocationDevice_GoogleFused` connected with updates registered (`isLocationUpdatesRegistered() == true`),
• *When* `checkOrReRegisterLocationUpdates()` is called repeatedly,
• *Then* `requestLocationUpdates(...)` SHALL NOT be called again, maintaining exactly 1 active registration.
• *Given* `SpeedAndLocationDevice_GoogleFused` with active updates,
• *When* `shutDown()` is invoked,
• *Then* `removeLocationUpdates(...)` SHALL be invoked, `isLocationUpdatesRegistered()` SHALL become `false`, and `disconnect()` SHALL execute cleanly.
• *Given* an active registered client,
• *When* `onConnectionSuspended()` or `onConnectionFailed()` occurs,
• *Then* `isLocationUpdatesRegistered()` SHALL reset to `false`.

**Invariants**: Retains `GoogleApiClient` / `LocationServices.FusedLocationApi` architecture (`SYSREQ-TRK-004`); zero concurrent duplicate registrations; 100% test pass rate.

### REQ-TRK-072: Guided DFA a1 Step & Ramp Test Protocol Screen [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-TRK-072`
- **System Requirement(s)**: `SYSREQ-TRK-012`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `app/src/main/java/com/atrainingtracker/trainingtracker/ui/hrv/HrvRampTestScreen.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/hrv/HrvRampTestViewModel.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/hrv/HrvRampTestConfig.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/hrv/HrvRampTestState.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/navigation/NavRoutes.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/ATrainingTrackerApp.kt`
- **Rationale**: While `ATT-3554` established confidence-gated post-workout threshold estimation (`REQ-PER-036`), determining physiological thresholds ($HRVT_1$ and $HRVT_2$) in unstandardized free-form workouts suffers from non-monotonic power/pace progressions, cadence surges, and pacing variability that reduce $R^2$ and trigger span failures. Furthermore, athletes often mistakenly believe threshold testing requires riding to maximal physical exhaustion, whereas autonomic threshold capture is complete as soon as DFA $\alpha_1$ sustainably drops below $(T_2 - 0.05f).\text{coerceAtLeast}(0.25f)$ (defaulting to $0.45$). The system SHALL provide a dedicated, guided DFA $\alpha_1$ step and continuous ramp test protocol screen with inline real-time sensor quality status, dynamic protocol guidance and pros/cons, clean single-line controls, prominent live target vs. actual pacing guidance, and automated early sub-exhaustion completion detection.
- **Description**:
  1. *Protocol Configuration, Pacing Presets & Dynamic Guidance (`REQ-TRK-072.1`)*:
     - The system SHALL provide configurable test protocols supporting both Cycling (`BIKE_POWER`, power in Watts) and Running (`RUNNING`, speed in km/h or pace in min/km).
     - **Progressive Step Protocol (`GUIDED_STEP`)**: Defaults to 4 min (240 s) steps for complete cardiodynamic and autonomic settling (with selectable 3 min / 180 s minimum option). Configurable starting target (e.g. 100 W or 45% FTP for cycling) and step increment (default +15 W or +20 W; +0.5 km/h for running).
     - **Continuous Ramp Protocol (`GUIDED_RAMP`)**: Continuous linear progression with gentle slope $s \in \{+10\text{ W/min}, +15\text{ W/min}\}$ starting at 100 W or 45% FTP, tagging Mean Response Time $\tau_{\text{MRT}} = 45\text{ s}$ for downstream lag-compensated threshold estimation.
     - **Standard Warm-up**: Configurable steady warm-up defaulting to 10 minutes prior to protocol steps.
     - **Segmented Control Layout**: All `SegmentedButton` rows (Sport, Protocol Type, Step Duration) SHALL render without checkmark icons (`icon = {}`) and enforce single-line text formatting (`maxLines = 1, overflow = TextOverflow.Ellipsis`).
     - **Dynamic Protocol Information Box**: The configuration card SHALL render a structured protocol summary card containing a title and badge, 3 numbered procedural steps (*Ablauf & Durchführung*), and protocol-specific *+ Vorteil* / *– Nachteil* items dynamically updated when toggling sport, protocol type, or step duration.
  2. *Per-Step Evaluation Window & Zero Bleed Contract (`REQ-TRK-072.2`)*:
     - For `GUIDED_STEP`, each completed step $j$ ending at $t_{\text{end},j}$ SHALL contribute exactly one $(\overline{P}_j, \overline{\text{HR}}_j, \alpha_{1,j})$ data point evaluated strictly on RR beats inside $[t_{\text{end},j} - 120\text{ s}, t_{\text{end},j}]$.
     - Step evaluation SHALL NOT use data points beyond $t_{\text{end},j} - 60\text{ s}$ for centered windows, guaranteeing zero bleed into subsequent step transitions and eliminating step settling transients.
  3. *Inline Sensor Quality & Direct Test Launch (`REQ-TRK-072.3`)*:
     - The system SHALL immediately bind to sensor telemetry and begin evaluating heart rate and beat-to-beat RR intervals upon opening `HrvRampTestScreen`.
     - Sensor readiness and diagnostic advice SHALL be embedded inline directly on `ProtocolConfigurationCard` above the primary **`Test starten`** action button, eliminating the separate intermediate pre-flight screen.
     - The inline sensor card SHALL grade sensor readiness:
       - **High Quality**: ECG chest strap connected, beat-to-beat RR streaming, artifact rate $\le 3.0\%$.
       - **Moderate Quality**: Artifact rate between $3.0\%$ and $5.0\%$, displaying a warning that results will be capped at `Confidence.MEDIUM`.
       - **Unsuitable**: Artifact rate $> 5.0\%$, firmware-smoothed RR stream detected, or no RR interval stream available (e.g., optical wrist sensor). Test start SHALL be gated (`enabled = uiState.canStartTest`) with actionable user diagnostics.
     - User-visible status copy across all 9 supported locales SHALL use natural phrasing (*"Sensor- & Signalstatus"* / *"Sensor & Signal Status"*) replacing literal aviation translations (*"Vorflug-Sensorkontrolle"*).
  4. *In-Workout Real-Time Guidance & Cockpit Overlay (`REQ-TRK-072.4`)*:
     - `HrvRampTestViewModel` SHALL collect `SensorType.SPEED_mps` and expose `currentSpeedKmh = speedMps * 3.6`.
     - The protocol screen SHALL render current phase (`WARMUP`, `STEP`, `RAMP`, `COOLDOWN`), active target intensity (Watts or Pace), step countdown timer ($MM:SS$), live DFA $\alpha_1$, live artifact rate (%), and current HR.
     - `ActivePacingGuidanceCard` SHALL display a prominent **Ziel** vs. **Aktuell (Ist)** pacing comparison block and show both live Power (`W`) and live Speed (`km/h`).
     - Action buttons on `ActivePacingGuidanceCard` (*Abwärmen beginnen* / *Test beenden*) SHALL enforce uniform single-line height (`height(44.dp)`, `maxLines = 1, overflow = TextOverflow.Ellipsis`).
  5. *Early Sub-Exhaustion Auto-Completion Detection (`REQ-TRK-072.5`)*:
     - During the test phase, when live DFA $\alpha_1$ drops sustainably below $(T_2 - 0.05f).\text{coerceAtLeast}(0.25f)$ (where $T_2$ is the athlete's anaerobic threshold from `TuningPreferencesDataStore.dfaA1ThresholdT2Flow`, defaulting to $0.50f$ yielding cutoff $0.45f$) for at least 60 consecutive seconds (confirming both $HRVT_1$ and $HRVT_2$ have been traversed), the system SHALL immediately notify the athlete via visual banner and audible tone that threshold determination is complete.
     - The system SHALL offer a 1-tap transition into cool-down, terminating test loading without requiring maximal volitional exhaustion.
  6. *Session Metadata Tagging & Decimated Grid Quality Governance (`REQ-TRK-072.6`)*:
     - Upon completion, the session SHALL be tagged with `hrvTestProtocol = GUIDED_STEP` or `GUIDED_RAMP` and associated protocol parameters (`stepDurationSec`, `rampSlopeWattsPerMin`).
     - Downstream threshold estimation in `HrvThresholdEstimator` (`REQ-PER-036`) SHALL restrict regression analysis strictly to the post-warmup monotonic test window and enforce quality gates on the decimated grid ($R^2 \ge 0.70$, artifact rate $\le 3.0\%$, $\ge 5$ steps or $N_{\text{eff}} \ge 10$) for `Confidence.HIGH`.
  7. *Consolidated Launcher Access & Ergonomic Entry Point Alignment (`REQ-TRK-072.7`)*:
     - The Guided DFA $\alpha_1$ Threshold Test launcher SHALL reside exclusively in **`ZoneSettingsScreen` -> `HRV (DFA a1)` tab** (`ZonesSettingsActivity.kt`) with leading icon `Icons.AutoMirrored.Filled.TrendingUp` and single-line label rendering (`maxLines = 1, overflow = TextOverflow.Ellipsis` for 31-char German `"Geführten Schwellentest starten"` at phone widths).
     - Inside `HrvDfaA1SettingsContent` (`ZonesSettingsActivity.kt`), when `onOpenHrvTest != null`, the CTA `OutlinedButton` (`R.string.hrv_start_guided_ramp_test`) SHALL be positioned immediately below the explanatory intro text (`R.string.hrv_zones_guidance_desc`) and above the physiological band cards (`HrvZoneBandCard`) and threshold controls (`HrvDfaA1RangeSlider`, `HrvThresholdControlRow`) with minimal vertical spacing (avoiding double `Spacer` padding on top of `Column` `Arrangement.spacedBy(8.dp)`) so the CTA appears above the fold without scrolling and `HrvDfaA1RangeSliderCard` stays visible within `680.dp` height (`ATT-8951`).
     - Redundant launcher CTA buttons in the Start Tracking screen (`TrackingTabsScreen.kt`, `hrv_test_cockpit_launcher`) and Athlete Profile HRV Readiness tab (`AthleteProfileScreen.kt`, `btn_guided_hrv_test`) SHALL be removed, preventing everyday workout clutter and separating resting morning readiness checks from exercise threshold testing.
  8. *Lifecycle Automation: Auto-Naming, Lap Splits & Automated Stop (`REQ-TRK-072.8`)*:
     - **Phase Lap Splits**: Upon `WARMUP -> TESTING` countdown reaching 0, `HrvRampTestViewModel` SHALL broadcast `TrainingApplication.REQUEST_NEW_LAP`. Upon transition into `COOLDOWN` (`transitionToCooldown()`), `HrvRampTestViewModel` SHALL broadcast `TrainingApplication.REQUEST_NEW_LAP`. Intermediate laps between steps in `GUIDED_STEP` SHALL NOT be triggered, guaranteeing exactly 3 canonical laps (Warmup, Active Test, Cooldown).
     - **Descriptive Protocol Auto-Naming & Overwrite Guard**: In `tagActiveWorkoutWithProtocol()`, the system SHALL persist `WorkoutSummaries.WORKOUT_NAME` as a localized protocol title (`hrv_workout_name_step` / `hrv_workout_name_ramp` across all 9 supported locales). In `TrackerService.finalizeLiveSession()`, the system SHALL check whether `method` is `"GUIDED_STEP"` or `"GUIDED_RAMP"`; if true, the pre-assigned protocol workout name SHALL be strictly preserved and route cluster / known-location auto-naming overwrites SHALL be suppressed.
     - **Automated Stop on Test Completion**: When cooldown expires (`COOLDOWN -> FINISHED`) or `finishTest()` is invoked while tracking is active (`TrainingApplication.isTracking() == true`), `HrvRampTestViewModel` SHALL broadcast `TrainingApplication.REQUEST_STOP_TRACKING` to stop and finalize workout recording.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new requirement `REQ-TRK-072`, extending `REQ-TRK-061` (*Live HRV Telemetry & Configurable DFA a1 Thresholds*) and companion to `REQ-PER-036` (*Confidence-Gated HRVT1/HRVT2 Estimation & Summary Card*). Targets `HrvRampTestScreen.kt`, `HrvRampTestViewModel.kt`, `HrvRampTestConfig.kt`, `TrackingTabsScreen.kt`, `AthleteProfileScreen.kt`, `ZonesSettingsActivity.kt`, and `ATrainingTrackerApp.kt`.
2. *Historical Origin & Commit Trace*: Conceived in Epic `ATT-3539` (*Heart Rate Variability*), companion to `ATT-3554` (commit `5deec7cd`), implemented in `ATT-4969` (commit `424580a2`), refined in `ATT-7317` (commit `fce6777b`), ergonomically streamlined in `ATT-7529`, launcher access consolidated in `ATT-7527` (`b7d3ce84`), and CTA repositioned above the fold in `ATT-8951`.
3. *Root Reason for Existing Formulation*: Athletic tracking previously supported only free progression or static zone alerts. Free progression frequently suffers from pacing variability and non-monotonicity, while athletes lacked guidance to terminate tests sub-maximally when DFA $\alpha_1 < 0.45$. ATT-4969 initially created a separate `PRE_FLIGHT` screen to enforce sensor checking, and sprinkled launcher buttons across tracking and profile screens to boost beta discoverability. Once the dedicated Training Zones `HRV (DFA a1)` tab was built in ATT-7317, these duplicated buttons caused UI clutter on everyday tracking launches and conflated resting readiness checks with strenuous exercise ramp testing; `ATT-7317`/`ATT-7527` placed the consolidated CTA at the bottom of `HrvDfaA1SettingsContent`, which subsequent preview/display sections pushed below the fold (`ATT-8951`).
4. *Preservation of Core Invariants*: Full host navigation reachability (`NavRoutes.HRV_TEST`) is preserved via the authoritative Training Zones entry point; resting morning HRV and everyday tracking remain completely intact; strict signal quality gating ($rMSSD$, artifact rate $\le 3.0\%$ for `HIGH`, $> 5.0\%$ blocks start), early sub-45 s completion detection, and `GUIDED_STEP`/`GUIDED_RAMP` session tagging preserved; zero regressions in tracking, readiness, or ramp test functionality.
5. *Chesterton's Fence Audit (`REQ-TRK-072.8` - ATT-7745)*:
   - *Original Requirement ID & Target*: `REQ-TRK-072.8` (Lifecycle Automation: Auto-Naming, Lap Splits & Automated Stop).
   - *Historical Origin & Commit Trace*: `ATT-4969` (commit `424580a2`), `ATT-7317` (`fce6777b`), `ATT-7745`.
   - *Root Reason for Existing Formulation*: Initial guided test implementation left workout stop and lap boundaries to manual user intervention. Free workout clustering in `TrackerService.finalizeLiveSession()` assumed any workout with location points was an outdoor route eligible for cluster renaming.
   - *Preservation of Core Invariants*: Manual stop and lap splits remain available; free workouts and outdoor rides retain full cluster and known-location auto-naming; Option A (phase lap transitions only) avoids per-step lap fragmentation; 100% 9-language localization parity.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete opening `HrvRampTestScreen`,
• *When* the setup screen renders,
• *Then* sensor quality status (HR, RR artifact rate %, quality tier `HIGH`/`MODERATE`/`UNSUITABLE`) is displayed directly inline on `ProtocolConfigurationCard` above the `Test starten` button (`enabled = uiState.canStartTest`), and tapping `Test starten` directly commences the test protocol into `WARMUP` without requiring an intermediate screen.
• *Given* an active guided test on `ActivePacingGuidanceCard`,
• *When* telemetry updates arrive from connected sensors,
• *Then* `HrvRampTestViewModel` ingests both `SensorType.POWER` and `SensorType.SPEED_mps`, displaying a prominent **Ziel** vs. **Aktuell (Ist)** pacing comparison block and rendering both live Power (`W`) and live Speed (`km/h`) alongside current HR, live DFA $\alpha_1$, and artifact rate %.
• *Given* the configuration and active pacing cards in `HrvRampTestScreen.kt`,
• *When* controls are rendered,
• *Then* all `SegmentedButton` rows display without checkmark icons (`icon = {}`) with single-line labels (`maxLines = 1, overflow = TextOverflow.Ellipsis`), and active-screen action buttons share uniform `height(44.dp)`.
• *Given* an athlete configuring protocol options on `ProtocolConfigurationCard`,
• *When* toggling Sport (`Radfahren` / `Laufen`), Protocol (`Stufentest` / `Rampentest`), or Step Duration (`4 Min.` / `3 Min.`),
• *Then* the dynamic Protocol Info card updates immediately with the matching title badge, 3 numbered procedural steps (*Ablauf & Durchführung*), and protocol-specific *+ Vorteil* and *– Nachteil* bullet items.
• *Given* the 9 supported application locales,
• *When* inspecting sensor readiness and protocol guidance strings in `strings_hrv.xml`,
• *Then* aviation terminology (*"Vorflug-Sensorkontrolle"*) is replaced with natural sensor status wording with 100% parity verified by `TranslationParityTest`.
• *Given* a test in progress where DFA $\alpha_1$ drops below $0.45$ sustainably for $\ge 60\text{ s}$,
• *When* the condition is met,
• *Then* the screen notifies the athlete that both thresholds ($HRVT_1$ and $HRVT_2$) are captured and prompts immediate transition to cool-down without exhaustion.
• *Given* a completed Guided Step Test session evaluated by `HrvThresholdEstimator`,
• *When* regression is performed,
• *Then* each step is evaluated strictly over $[t_{\text{end},j} - 120\text{ s}, t_{\text{end},j}]$ with zero bleed into subsequent steps, and high confidence is emitted only if $R^2 \ge 0.70$, artifact rate $\le 3.0\%$, and $\ge 5$ valid steps are present.
• *Given* the Start Tracking screen (`TrackingTabsScreen.kt`),
• *When* `ControlTrackingScreen` renders,
• *Then* `hrv_test_cockpit_launcher` is absent from `bottomContent`, displaying only `RouteSelectionButton` and optional Morning HRV check.
• *Given* the Athlete Profile screen (`AthleteProfileScreen.kt`),
• *When* the HRV Readiness tab is displayed,
• *Then* `btn_guided_hrv_test` is absent, presenting only the resting Morning Readiness CTA and readiness trend cards.
• *Given* `ZoneSettingsScreen` in `ZonesSettingsActivity.kt`,
• *When* viewing the `HRV (DFA a1)` tab (`HrvDfaA1SettingsContent`) with `onOpenHrvTest != null`,
• *Then* the Guided Threshold Test `OutlinedButton` (`R.string.hrv_start_guided_ramp_test`) renders cleanly on a single line directly below the explanatory intro text (`R.string.hrv_zones_guidance_desc`) and above the zone cards (`HrvZoneBandCard`) and threshold controls (`HrvDfaA1RangeSlider`, `HrvThresholdControlRow`), with leading icon `Icons.AutoMirrored.Filled.TrendingUp` navigating to `NavRoutes.HRV_TEST` and `HrvDfaA1RangeSliderCard` remaining visible inside a `680.dp` viewport.
• *Given* a Guided DFA α1 Threshold Test running in `HrvTestPhase.WARMUP`,
• *When* the warmup timer reaches 0,
• *Then* `REQUEST_NEW_LAP` is broadcast and the active test phase starts in a new lap.
• *Given* a Guided DFA α1 Threshold Test in `TESTING` or `EARLY_COMPLETION`,
• *When* transitioning to `COOLDOWN` (`transitionToCooldown()`),
• *Then* `REQUEST_NEW_LAP` is broadcast and the cooldown phase starts in a new lap.
• *Given* a Guided DFA α1 Threshold Test whose cooldown timer reaches 0 or `finishTest()` is invoked while tracking is active,
• *When* `finishTest()` or timer completion runs,
• *Then* `REQUEST_STOP_TRACKING` is broadcast to stop the recording.
• *Given* a guided test workout tagged with `method == "GUIDED_STEP"` or `"GUIDED_RAMP"`,
• *When* `finalizeLiveSession()` completes in `TrackerService`,
• *Then* the localized protocol title is preserved and not overwritten by cluster or location auto-naming.

**Invariants**: Zero background service sampling regressions; zero SQLite schema modifications; Section 5.8 Composable navigation safety; 100% clean-room test pass rate across all 9 locales.

### REQ-TRK-073: Live 2D Lane-Offset & Vehicle Sizing Radar Edge Overlay [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-TRK-073`, `TST-RAD-006`
- **System Requirement(s)**: `SYSREQ-TRK-006`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `app/src/main/java/com/atrainingtracker/trainingtracker/ui/tracking/radar/RadarEdgeOverlay.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/settings/radar/RadarSettingsSection.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/aftermath/TrackOnMapScreen.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/aftermath/RadarTrafficSummaryCard.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/exporter/writer/FitFileWriter.java`
- **Rationale**: Following BLE V2 high-resolution radar decoding (ATT-5095 / Garmin Varia RearVue 820), the system receives 2D spatial telemetry (lateral offset, vehicle classification, lane trajectory, passing clearance). Athletes need real-time visual distinction between vehicle sizes (cars vs trucks) and lateral lane-change status on the live Cockpit vertical edge overlay, alongside monotonic range-scale latching across the 140.0 m boundary (`ATT-8726`), configurable close-pass (< 1.5 m) safety thresholds, aftermath map hazard markers, summary card metrics, and FIT developer fields.
- **Description**:
  1. *Dynamic 175m Rail Scaling with Monotonic Per-Approach Latch (`REQ-TRK-073.1`, refined in `ATT-8726`)*: `RadarOverlayMath.resolveRailMaxRange(radarState)` SHALL dynamically resolve 175.0 m when any tracked target distance exceeds 140.0 m or carries V2 telemetry (`vehicleSizeCategory != UNKNOWN_OR_LIGHT` or `lateralOffsetMeters != null`), and 140.0 m otherwise. To prevent approaching V1/ANT+ targets spawned beyond 140.0 m from jumping backward toward the bottom of the rail when crossing `<= 140.0 m`, `RadarEdgeOverlay` SHALL apply a monotonic session latch (`RadarOverlayMath.resolveLatchedRailMaxRange`) shared across both `RadarVerticalRail` (`LEFT`/`RIGHT`) and `RadarFullScreenThreatOverlay` (`COMPACT_BADGE` & `TOP_DOWN_VEHICLES`): expanding `140.0 m -> 175.0 m` immediately whenever triggered while targets are active, holding `175.0 m` across all subsequent active threat frames without shrinking mid-approach, and resetting to `140.0 m` strictly upon All Clear (`targets.isEmpty()`) or disconnect (`connectionState != RadarConnectionState.CONNECTED`).
  2. *Vehicle Size Category Geometry (`REQ-TRK-073.2`)*: `RadarEdgeOverlay.kt` SHALL render target indicators according to `VehicleSizeCategory`:
     - `UNKNOWN_OR_LIGHT`: Compact circular dot (10.dp).
     - `CAR`: Standard circular marker (14.dp).
     - `TRUCK_OR_BUS`: Elongated pill badge (20.dp width x 12.dp height, rounded 6.dp) with high-contrast border and inner vehicle icon/glyph.
  3. *Lateral Lane Offset Mapping (`REQ-TRK-073.3`)*: The vertical rail track SHALL expand usable width (28.dp) and map `target.lateralOffsetMeters` (or `target.laneState`) to horizontal translation ($x \in [-6\text{dp}, +6\text{dp}]$), adjusted for `radarTrafficOrientation` (Right-Hand Traffic vs. Left-Hand Traffic). When vehicle has pulled into the passing lane, the target indicator SHALL visually shift away from the rider centerline.
  4. *Configurable Close-Pass Safety Threshold (`REQ-TRK-073.4`)*: `TuningPreferencesDataStore` SHALL persist `radarClosePassThresholdM` (Float, default `1.5f`), exposed in `RadarSettingsSection.kt` via `TuningSegmentedButtonRow` with selectable distance presets (`1.0 m (3.3 ft)`, `1.5 m (5.0 ft)`, `2.0 m (6.6 ft)`) that fit without ellipsizing, with `radar_close_pass_threshold_title` passed as title and `radar_close_pass_threshold_summary` passed as `helperText` (rendered as `bodySmall`).
     - `1.0 m` (3 ft, UK/US standard)
     - `1.5 m` (StVO § 5 Abs. 4 Innerorts / Urban standard)
     - `2.0 m` (StVO § 5 Abs. 4 Außerorts / Rural standard)
  5. *Post-Workout Close-Pass Hazard Map Layer (`REQ-TRK-073.5`)*: `WorkoutRepository.getWorkoutMarkers()` SHALL inspect `sample.radarPassingDistanceM` and per-pass delta `sample.radarLargeVehicleCount` (`> prevLargeVehicles`) upon vehicle pass intervals ($\Delta \text{RADAR\_VEHICLE\_COUNT} > 0$). If passing distance is less than the configured close-pass threshold, a dedicated compact centered Brown (`TTColor.RadarClosePassBrown`) Close-Pass car/truck `LocationMarker` (`REQ-RAD-006`, `ATT-8735`) SHALL be placed along the polyline on `TrackOnMapScreen.kt` with tooltip detailing clearance distance, accurate per-pass vehicle size, and speed.
  6. *Aftermath Summary Card Clearance Metrics (`REQ-TRK-073.6`)*: `RadarTrafficSummaryCard.kt` SHALL display Minimum Passing Distance, Close-Pass Count (with warning badge when $> 0$), and Large Vehicle Count / Share when V2 telemetry is present.
  7. *FIT Protocol V2.0 Developer Fields (`REQ-TRK-073.7`)*: `FitFileWriter.java` SHALL define and serialize developer fields for `passing_distance` (uint16, scale 100, "m") and `large_vehicle_count` (uint16, scale 1, "vehicles") on `RecordMesg`.
  8. *9-Language Localization Parity (`REQ-TRK-073.8`)*: All close-pass settings, map marker titles, and summary card labels SHALL maintain 100% parity across EN, DE, ES, FR, IT, JA, NL, PL, PT.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an active V2 radar stream with a `TRUCK_OR_BUS` target at 160m `IN_RIDER_LANE` and a `CAR` target at 50m `PASSING_LANE`,
• *When* `RadarEdgeOverlay` renders,
• *Then* the rail scales to 175m, the 160m target is drawn as an elongated heavy-vehicle pill in the center/rider rail position, and the 50m target is drawn as a standard car circle shifted laterally into the passing lane.
• *Given* a completed ride with a vehicle pass recorded at 1.12m passing clearance and close-pass threshold set to 1.50m,
• *When* `TrackOnMapScreen.kt` and `RadarTrafficSummaryCard.kt` render,
• *Then* a close-pass hazard marker is positioned at the exact pass GPS coordinate, and the summary card displays 1 close pass (<1.5m, min 1.12m).
• *Given* a legacy V1 or ANT+ radar without 2D telemetry where a target spawns at `160 m` (or `150 m`) and approaches across `140.0 m` down to `0 m`,
• *When* `RadarEdgeOverlay` (edge rail or `FULL_SCREEN`) renders consecutive frames across `140.0 m` and subsequently clears (`targets.isEmpty()`),
• *Then* the effective rail max range stays latched at `175.0 m` with monotonically decreasing `normalizedY` (zero backward jump) until All Clear or disconnect, and resets to `140.0 m` for the next V1 approach starting `<= 140 m`.

**Requirement Archaeology & Chesterton's Fence Audit (`ATT-8726`)**:
1. *Original Requirement ID & Target*: `REQ-TRK-073` (`REQ-TRK-073.1`) in `docs/requirements/req_tracking_cockpit_part2.md:1570-1607`, targeting `RadarEdgeOverlay.kt` and `RadarEdgeOverlayTest.kt`.
2. *Historical Origin & Commit Trace*: Introduced in `ATT-5096` (`f2c2e15e`) and reused by `FULL_SCREEN` modes in `ATT-7537` (`3206a504`), `ATT-8733` (`22853065`), `ATT-8958` (`5e26c348`), and `ATT-8959` (`1b62150e`).
3. *Root Reason for Existing Formulation*: `ATT-5096` scaled to `175.0 m` for RearVue 820 / distant targets while preserving `140.0 m` vertical resolution for legacy V1/ANT+ streams without specifying per-approach latching across the `140.0 m` boundary.
4. *Preservation of Core Invariants*: Preserves stateless `resolveRailMaxRange(radarState)`, `140.0 m` resolution for normal V1/ANT+ approaches (`<= 140 m`) and post-All-Clear resets, 100% gesture pass-through, `REQ-TRK-073.2`–`.8` behavior, and zero DB/decoder/string regressions.

**Invariants**: 100% V1 backward compatibility; zero SQLite database migrations; overlay rail touch pass-through preserved; zero Compose snapshot writes during composition; 100% 9-language translation parity.

### REQ-TRK-074: Duplicate Location Callback Filtering, Asymmetric Deadband Separation & Stationary Pinning Entry Hysteresis in `SpeedAndLocationDevice` [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-TRK-074`
- **System Requirement(s)**: `SYSREQ-TRK-004`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `app/src/main/java/com/atrainingtracker/banalservice/devices/SpeedAndLocationDevice.java`, `app/src/test/java/com/atrainingtracker/banalservice/devices/SpeedAndLocationDeviceStationaryJitterTest.kt`
- **Rationale**: During active athletic tracking (especially on devices using Google Fused Location Provider, `SpeedAndLocationDevice_GoogleFused`), sub-second duplicate/burst callbacks (e.g. 50–150 ms apart with identical coordinates and `speed == 0.0f` from resting phone IMUs) and low-speed movements (e.g. hill climbing $\le 15\text{--}21\text{ km/h}$ where 1-second displacement $\le \text{escapeRadius}$) erroneously triggered stationary anchor pinning (`mIsStationaryPinned = true`), repeatedly overwriting valid moving velocity with `0.0 km/h` and interrupting distance accumulation. The system SHALL ignore sub-interval and duplicate location callbacks, separate the stationary pinning entry threshold (`deadbandRadius`) from the exit escape threshold (`escapeRadius`), and enforce multi-tick entry hysteresis ($\ge 3$ consecutive 1 Hz updates) before transitioning from moving (`!mIsStationaryPinned`) into pinned (`mIsStationaryPinned = true`) state (ATT-6682, amending `REQ-TRK-048.1` and `REQ-TRK-056.1`):
- **Description**:
  1. *Sub-Interval & Duplicate Callback Guard (`REQ-TRK-074.1`)*:
     - In `SpeedAndLocationDevice.onNewLocation()`, when `mPrevLocation != null`:
       - If $\Delta t_{\text{ms}} = \text{location.getTime()} - \text{mPrevLocation.getTime()} < 250\text{ ms}$, OR if $(\text{rawDelta} == 0.0\text{ m} \land \Delta t_{\text{ms}} < 900\text{ ms})$:
         `SpeedAndLocationDevice` SHALL ignore the fix and return immediately without updating `mPrevLocation`, without mutating `mIsStationaryPinned`, without zeroing `mSpeed`, and without publishing spurious zero velocity to `mSpeedSensor`.
  2. *Separation of Entry and Exit Pinning Thresholds (`REQ-TRK-074.2`)*:
     - The entry candidate condition to begin stationary pinning while moving (`!mIsStationaryPinned`) SHALL be evaluated against `deadbandRadius` ($\max(3.0\text{ m}, 0.6 \times \text{accuracy})$) and NOT against `escapeRadius` ($\max(3.0\text{ m}, 1.5 \times \text{accuracy})$).
     - The exit condition to unpin while already pinned (`mIsStationaryPinned`) SHALL continue to require `distFromAnchor > deadbandRadius` (with positive Doppler speed or displacement exceeding `escapeRadius`).
  3. *Stationary Pinning Entry Hysteresis (`REQ-TRK-074.3`)*:
     - `SpeedAndLocationDevice` SHALL maintain an entry hysteresis streak counter `mStationaryHysteresisCount` (initialized to `0`).
     - When `mIsStationaryPinned == true`: `mStationaryHysteresisCount` SHALL remain `0`. When unpinning occurs, `mStationaryHysteresisCount` SHALL reset to `0`.
     - When `mIsStationaryPinned == false` and `mPrevLocation != null`:
       - If candidate stationary conditions are met:
         $(\text{isDopplerStationary} \land \text{rawDelta} \le \text{deadbandRadius}) \lor (\neg \text{hasSpeed} \land \text{rawDelta} \le \text{deadbandRadius} \land mSpeed \le \text{SPEED\_ZERO\_THRESHOLD})$:
         `mStationaryHysteresisCount` SHALL increment by `1`.
         - If `mStationaryHysteresisCount >= STATIONARY_PINNING_HYSTERESIS_TICKS` (constant $= 3$):
           The device SHALL transition to `mIsStationaryPinned = true`, set `mStationaryAnchor = location`, set `delta_distance = 0.0`, clamp `speed = 0.0`, and reset `mStationaryHysteresisCount = 0`.
         - Else (`mStationaryHysteresisCount < 3`):
           The device SHALL remain in `mIsStationaryPinned = false`, treat the tick as transient movement, compute `delta_distance = rawDelta`, calculate `calcSpeed`, and fall back to geometric speed (`REQ-TRK-056.2`), preventing single-sample zero-speed drops.
       - Else (when $\text{rawDelta} > \text{deadbandRadius}$ or $\text{rawSpeed} > \text{SPEED\_ZERO\_THRESHOLD}$):
         `mStationaryHysteresisCount` SHALL reset to `0`, and legitimate movement progression SHALL proceed.
  4. *Initial Fix Immediate Pinning Invariance (`REQ-TRK-074.4`)*:
     - When `mPrevLocation == null` (initial fix at session start):
       If $\text{isDopplerStationary}$ or $\neg \text{hasSpeed}$, `SpeedAndLocationDevice` SHALL immediately initialize `mStationaryAnchor = location` and `mIsStationaryPinned = true` with zero hysteresis delay, preserving start-line stationary jitter suppression (`REQ-TRK-048.1`).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new requirement `REQ-TRK-074`, amending `REQ-TRK-048.1` (*Stationary GPS Anchor Pinning & Multi-Provider Deadband Gating*, `ATT-4850`) and `REQ-TRK-056.1` (*Google Fused Location Stationary Doppler Pinning & Motion Escape Bounds*, `ATT-6256`). Targets `SpeedAndLocationDevice.java` and `SpeedAndLocationDeviceStationaryJitterTest.kt`.
2. *Historical Origin & Commit Trace*: Sprint 2026-44.2 (`ATT-4850`, commit `19175f0a`), Sprint 2026-45.13 (`ATT-6256`, commit `fa5f2791`).
3. *Root Reason for Existing Formulation (Why was this fence built?)*: `REQ-TRK-048.1` introduced immediate zero Doppler pinning to freeze GPS spiderwebs at traffic stops. `REQ-TRK-056.1` added `rawDelta <= escapeRadius` to avoid pinning when physical phone IMUs were stationary on a desk during fast mock replays. However, using `escapeRadius` (up to 6.0 m) as the entry threshold and allowing single-sample pinning without hysteresis caused low-speed movement ($v \le 15\text{--}21\text{ km/h}$) and sub-second duplicate bursts to falsely pin the device.
4. *Preservation of Core Invariants (Why is it safe to modify now?)*: Re-routing the entry check to `deadbandRadius`, requiring $N=3$ consecutive stationary ticks before transitioning to `mIsStationaryPinned = true`, filtering sub-second duplicates ($dt < 250\text{ ms}$ or identical coordinates $dt < 900\text{ ms}$), while retaining immediate pinning on the initial startup fix (`mPrevLocation == null`), completely prevents false velocity drops during movement while preserving 100% of stationary red light jitter suppression and start-line stabilization.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `SpeedAndLocationDevice` in active movement at $v = 8.0\text{ m/s}$ ($28.8\text{ km/h}$),
• *When* a duplicate location callback arrives $100\text{ ms}$ later with $\text{rawDelta} == 0.0\text{ m}$ and $\text{speed} == 0.0\text{ m/s}$,
• *Then* `SpeedAndLocationDevice` ignores the duplicate callback, leaves `isStationaryPinned == false`, and preserves the active moving speed.
• *Given* `SpeedAndLocationDevice` climbing a hill at $3.0\text{ m/s}$ ($10.8\text{ km/h}$, displacement $3.0\text{ m/s} \le \text{escapeRadius}$),
• *When* a single spurious Doppler zero fix ($\text{speed} == 0.0\text{ m/s}$) arrives,
• *Then* `SpeedAndLocationDevice` does not pin to stationary anchor, preserves `isStationaryPinned == false`, and maintains continuous speed via geometric fallback.
• *Given* `SpeedAndLocationDevice` halting at a traffic light,
• *When* $3$ consecutive $1\text{ Hz}$ updates arrive with $\text{rawDelta} \le \text{deadbandRadius}$ and $\text{isDopplerStationary} == \text{true}$,
• *Then* on the 3rd update, `SpeedAndLocationDevice` transitions to `isStationaryPinned == true`, anchors coordinates, clamps speed to $0.0\text{ m/s}$, and locks bearing.
• *Given* session start with initial fix (`mPrevLocation == null`) reporting $\text{speed} == 0.0\text{ m/s}$,
• *When* `onNewLocation` is invoked,
• *Then* `SpeedAndLocationDevice` immediately pins to stationary anchor on the 1st fix without waiting for 3 ticks.

**Invariants**: Zero background service IPC regressions; initial fix stationary pinning preserved; 100% test pass rate across `banalservice.devices.*`.

### REQ-TRK-075: Core Tracking Pipeline Integration Verification (TrackerService, Sensor Layer & SQLite Database) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-TRK-075`
- **System Requirement(s)**: `SYSREQ-TRK-003`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Integration
- **Implementation**: `TrackerService.java`, `WorkoutRepository.kt`, `AutoPauseManager.kt`, `LiveWorkoutSession.java`, `app/src/test/java/com/atrainingtracker/trainingtracker/integration/TrackerServiceIntegrationTest.kt`
- **Rationale**: Prior unit tests isolated tracking components using heavy mocking of databases and services, leaving the full tracking chain unverified as integrated software. In compliance with ASPICE SWE.5 (Remediation ID C-11), the system SHALL verify the integrated execution of TrackerService, sensor telemetry ingestion, active/pause/resume state transitions, and real SQLite persistence (workout_summaries, workout_samples, workout_rr_intervals, and laps) using Robolectric and authentic database engines (ATT-6185):
- **Description**:
  1. *Start Tracking and Multi-Sensor Telemetry Persistence (`REQ-TRK-075.1`)*:
     - Upon starting a workout, TrackerService SHALL create a record in `workout_summaries`, dynamically create the `workout_samples_<baseFileName>` table, ingest simulated multi-sensor telemetry (Heart Rate, Speed, Cadence, Power, GPS coordinates, Altitude), persist sample rows to SQLite, and stream beat-to-beat RR intervals to `workout_rr_intervals`.
  2. *Manual Pause Invariant (`REQ-TRK-075.2`)*:
     - When tracking is paused, TrackerService SHALL suspend sample row insertions into the dynamic samples table and freeze active time (`TIME_ACTIVE_s`), while continuing to update total elapsed time (`TIME_TOTAL_s`) in `workout_summaries`.
  3. *Manual Resume Continuity (`REQ-TRK-075.3`)*:
     - Upon resuming from pause, TrackerService SHALL resume accumulating active time (`TIME_ACTIVE_s`) and resume inserting sample rows into the dynamic samples table.
  4. *Auto-Pause State Transitions (`REQ-TRK-075.4`)*:
     - TrackerService and AutoPauseManager SHALL evaluate speed against the configured auto-pause speed threshold; dropping below threshold SHALL transition state to `AUTO_PAUSED` and trigger pause broadcast; exceeding threshold SHALL transition state to `TRACKING` and trigger resume broadcast.
  5. *Finalization and Summary Persistence (`REQ-TRK-075.5`)*:
     - Upon calling `endWorkout()`, TrackerService SHALL close out the active lap in `laps`, flush pending RR intervals synchronously to SQLite, compute terminal summary statistics (total distance, active time, total time, average speed, average/max heart rate, ascent), and commit `FINISHED = 1` in `workout_summaries`.

**Acceptance Criteria (Given-When-Then)**:
• *Given* TrackerService initialized with simulated multi-sensor telemetry (HR, Speed, Cadence, Power, GPS),
• *When* tracking is started and samples are processed,
• *Then* `workout_summaries`, `workout_samples_<baseFileName>`, and `workout_rr_intervals` tables in SQLite contain matching populated records.
• *Given* an active tracking session,
• *When* tracking is paused,
• *Then* no new sample rows are inserted into the samples table, `TIME_ACTIVE_s` stops increasing, and `TIME_TOTAL_s` continues updating.
• *Given* a paused tracking session,
• *When* tracking is resumed,
• *Then* active time accumulation resumes and new sample rows are written to SQLite.
• *Given* tracking with auto-pause enabled,
• *When* speed drops below the auto-pause threshold,
• *Then* the service transitions to `AUTO_PAUSED`; when speed subsequently rises above the threshold, it resumes to `TRACKING`.
• *Given* an active workout with recorded telemetry and laps,
• *When* `endWorkout()` is invoked,
• *Then* the final lap is saved, `FINISHED = 1` is committed, and computed summary metrics (distance, active time, max/avg HR, ascent) are persisted to SQLite.

**Invariants**: Zero modification to production code or database schemas; complete test isolation per run; 100% authentic SQLite persistence verification.

### REQ-TRK-076: Defensive Concurrency and Re-Entrant Stop-to-Start Lifecycle in TrackerService [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-TRK-076`
- **System Requirement(s)**: `SYSREQ-TRK-003`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `TrackerService.java`, `TrackerServiceFinalizationTest.kt`
- **Rationale**: When an athlete stops a workout and starts a new session immediately while asynchronous finalization (`finalizationTask`) is still running on `mDbExecutor`, `TrackerService` SHALL NOT throw `RejectedExecutionException`, SHALL NOT corrupt the finishing session's state, and SHALL NOT allow the finishing session's teardown callback to prematurely terminate the new session (ATT-7746, amending `REQ-TRK-034.2` and `REQ-TRK-034.3`):
- **Description**:
  1. *Deferred Executor Teardown strictly to onDestroy (`REQ-TRK-076.1`)*:
     - `TrackerService.handleActionStop()` SHALL cancel periodic sampling via `cancelTrackerHandle()`, but SHALL NOT invoke `mDbExecutor.shutdown()`, `mScheduler.shutdownNow()`, or `mRrFlushExecutor.shutdown()`. Complete executor shutdown SHALL be deferred strictly to `onDestroy()`.
     - In `onDestroy()`, `mDbExecutor.shutdown()` and `mScheduler.shutdownNow()` SHALL be invoked across all exit paths, including when `mIsStopping == true`.
  2. *Session-Isolated Snapshot Parameters (`REQ-TRK-076.2`)*:
     - In `handleActionStop()`, `TrackerService` SHALL capture immutable local references to the active session parameters (`workoutId`, `baseFileName`, `liveSession`) before submitting `finalizationTask` to `mDbExecutor`.
     - These parameters SHALL be passed explicitly to `endWorkout(...)` and `finalizeLiveSession(...)` so that subsequent mutations to `TrackerService` instance fields by `onStartCommand(START_NORMAL)` cannot cross-contaminate or corrupt the finalizing session.
  3. *Monotonic Session Generation Gating for Teardown (`REQ-TRK-076.3`)*:
     - `TrackerService` SHALL maintain a monotonic `mSessionGeneration` counter incremented upon each `START_NORMAL` dispatch.
     - In `finalizationTask`'s `finally` block, `performStopSelf()`, `performStopForeground()`, `safeUnbindBanalService()`, and `releaseWakeLock()` SHALL execute ONLY if `mSessionGeneration == stoppingGeneration` and `mIsStopping == true`. If a new session has started, the previous session's teardown callbacks SHALL NOT terminate or unbind resources for the active session.
  4. *Service State Re-initialization & Receiver Re-registration on Restart (`REQ-TRK-076.4`)*:
     - When `onStartCommand` receives `START_NORMAL` while `mIsStopping == true`, `TrackerService` SHALL reset `mIsStopping = false`, reset `mTrackingInterrupted = false`, re-register transient broadcast receivers (`mSearchingFinishedReceiver`, `mAltitudeCorrectionReceiver`, `mLapSummaryReceiver`, `mUserSelectedSportTypeChangedReceiver`), and ensure foreground service state and wakelock are actively maintained.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: `REQ-TRK-034` (Clauses 2 & 3), targeting `TrackerService.java` and `TrackerServiceFinalizationTest.kt`.
2. *Historical Origin & Commit Trace*: Sprint 2026-42.9 (`ATT-4098`, commit `4795a2cf`). Introduced `ACTION_STOP` to retain Foreground Service priority during async finalization on `mDbExecutor`.
3. *Root Reason for Existing Formulation*: Assumed a single linear session lifecycle where `ACTION_STOP` finalization runs to termination before a new session starts.
4. *Preservation of Core Invariants*: Retains 1-Hz tick suppression (`cancelTrackerHandle()`), foreground LMK protection, dedicated `FINISHED = 1` minimal transaction, and `TRACKING_FINISHED_INTENT` broadcast, while establishing re-entrant stop-to-start lifecycle safety.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `TrackerService` has received `ACTION_STOP` and `finalizationTask` is actively running on `mDbExecutor`,
• *When* `onStartCommand` with `START_NORMAL` is delivered to the same `TrackerService` instance before `finalizationTask` completes,
• *Then* no `RejectedExecutionException` is thrown, the new session task queues behind the finalization task in strict FIFO order, the previous session finalizes with its isolated parameters, and the previous session's completion callback does not invoke `performStopSelf()`.
• *Given* `TrackerService` receives `ACTION_STOP` and no subsequent `onStartCommand` arrives,
• *When* `finalizationTask` finishes,
• *Then* `performStopSelf()`, `performStopForeground()`, and `safeUnbindBanalService()` are invoked on the main thread, and all executors are cleanly shut down in `onDestroy()`.
• *Given* `TrackerService.onDestroy()` is invoked while `mIsStopping == true`,
• *When* `onDestroy()` executes,
• *Then* `mDbExecutor.shutdown()` and `mScheduler.shutdownNow()` are executed to prevent worker thread leaks.

**Invariants**: Zero `RejectedExecutionException`; strict single-thread FIFO execution on `mDbExecutor`; zero state cross-contamination between consecutive sessions; clean service and executor destruction on terminal exit.

### REQ-SEN-028: Pairable Virtual Sensor Odometry Fused (Odometrie-Fusion) with Priority Routing, Virtual Manufacturer Attribution, and Input Source Guards [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SEN-028`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-003`, `SYSREQ-TRK-010`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `DeviceType.java`, `SpeedAndLocationDevice_ATTFused.kt`, `DeviceManager.java`, `MySensorManager.java`, `DevicesDatabaseManager.java`, `DevicesDatabaseMigrationV16Helper.kt`, `Manufacturer.java`, `DeviceData.kt`, `DatabaseSchemaRegistry.kt`, `SensorType.java`, `TrackerService.java`, `EditDeviceDialog.kt`, `strings_devices.xml`
- **Rationale**: Expose the 5-state unicycle odometry fusion engine (ATT-131) as an activatable/pairable virtual Smartphone device with MySensorManager priority routing, 1-Hz world yaw-rate persistence in WorkoutSamples.db for post-workout ERTS replay (ATT-7750), clean non-`'ATT'` sensor list titles & `'a Training Tracker'`/`'Google'` manufacturer attribution (ATT-8111), and guarded UI source configuration in EditDeviceDialog.kt (ATT-7751, extending REQ-TRK-024 and REQ-FIL-007..010):
- **Description**:
  1. *Pairable Smartphone Virtual Device, Clean Titles, Manufacturer Attribution & Schema Migration (`REQ-SEN-028.1`)*:
     - `DeviceType.SPEED_AND_LOCATION_ATT_FUSED` SHALL be declared under `Protocol.SMARTPHONE`, providing `LATITUDE`, `LONGITUDE`, `SPEED_mps`, `PACE_spm`, `DISTANCE_m`, `DISTANCE_m_LAP`, `LINE_DISTANCE_m`, `BEARING`, and `ACCURACY`.
     - `DevicesDbHelper.DB_VERSION` SHALL insert `SPEED_AND_LOCATION_ATT_FUSED` (`PAIRED = 0`) on v11 migration / fresh install, and at `DB_VERSION = 16` (`DevicesDatabaseMigrationV16Helper`) idempotently remove legacy `"ATT "` prefixes from default `SPEED_AND_LOCATION_ATT_FUSED` names across all 9 locales while preserving custom user renames (`ATT-8111`).
     - `Manufacturer.getSmartphoneManufacturer` and `DeviceData.formatDeviceManufacturer` SHALL attribute virtual fused/derived smartphone sensors (`SPEED_AND_LOCATION_ATT_FUSED`, `ALTITUDE_AND_SLOPE_ATT_FUSED`, `ALTITUDE_FROM_POSITION`) to `"a Training Tracker"` (preserving lowercase `'a'`) and `SPEED_AND_LOCATION_GOOGLE_FUSED` to `"Google"`, while retaining `Build.BRAND` for physical phone hardware sensors (`SPEED_AND_LOCATION_GPS`, `ALTITUDE_FROM_PRESSURE`).
     - Display name strings `devices_location_ATT_fused` SHALL be localized without any `'ATT '` prefix across all 9 supported languages ("Odometrie-Fusion" / "Odometry Fused").
  2. *MySensorManager Priority Hierarchy Integration (`REQ-SEN-028.2`)*:
     - In `MySensorManager.java`, `SPEED_AND_LOCATION_ATT_FUSED` SHALL be placed at index 0 of `LOCATION_PRIORITY` (ahead of `SPEED_AND_LOCATION_GOOGLE_FUSED` and `SPEED_AND_LOCATION_GPS`).
     - `SPEED_AND_LOCATION_ATT_FUSED` SHALL be integrated at index 0 of `SPEED_PRIORITY` when active and paired, ensuring fused speed and distance incorporating calibrated wheel revolutions take precedence over raw speed, and cleanly falling back to standard hardware/GNSS priority when unpaired.
  3. *Device Driver Lifecycle & 1-Hz Yaw-Rate Persistence (`REQ-SEN-028.3`)*:
     - `SpeedAndLocationDevice_ATTFused` SHALL extend `SpeedAndLocationDevice`, driving `UnicycleOdometryEkf`, `QuaternionGyroProjector`, and `WheelCircumferenceCalibrator`.
     - `DeviceManager` SHALL instantiate and manage `mSpeedAndLocationDevice_ATTFused` upon pairing activation and shut it down upon unpairing.
     - `SensorType.WORLD_YAW_RATE_radps` SHALL be declared in `SensorType.java` (`SensorCategory.SYSTEM_ENVIRONMENT_AND_DIAGNOSTICS`).
     - While `SPEED_AND_LOCATION_ATT_FUSED` is active with Gyro turn support enabled, it SHALL emit 1-Hz world yaw-rate $\omega_{ENU,z}$ which `TrackerService` SHALL persist into `WorkoutSamples.db` for post-workout ERTS replay (ATT-7750).
  4. *EditDeviceDialog Educational Card & Paired-Source Guards (`REQ-SEN-028.4`)*:
     - In `EditDeviceDialog.kt`, opening configuration for `SPEED_AND_LOCATION_ATT_FUSED` SHALL display an educational "How It Works" card detailing multi-sensor fusion benefits and trade-offs.
     - The dialog SHALL provide 4 configuration toggles with pairing and hardware availability guards:
       a) *Location Source (GNSS)*: Default true; disabled with localized hint if neither GPS nor Google Fused is paired.
       b) *External Wheel/Footpod Sensors*: Default true; disabled with localized hint if no external speed sensor is paired.
       c) *3D Gyro Turn Support*: Default true; disabled with localized hint if hardware gyroscope / game rotation vector sensors are unavailable.
       d) *Auto Wheel Circumference Calibration ($C_{wheel}$)*: Default false; disabled with localized hint if no external wheel sensor is paired.
     - The UI layout SHALL satisfy Rule 84 visual inspection with zero text clipping or ellipsizing across German and English.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new requirement `REQ-SEN-028`, extending `REQ-TRK-024` (*Sensor Priority Hierarchy*) and `REQ-FIL-007`..`010` (*Odometry EKF*). Targets `DeviceType.java`, `SpeedAndLocationDevice_ATTFused.kt`, `DeviceManager.java`, `MySensorManager.java`, `DevicesDatabaseManager.java`, `EditDeviceDialog.kt`, and `TrackerService.java`.
2. *Historical Origin & Commit Trace*: `ATT-3961` / `ATT-5491` / `ATT-5492` (sensor priority hierarchy and network excision in `Devices.db` v10) and `ATT-131` (`bc4a4109`, 5-state unicycle EKF core).
3. *Root Reason for Existing Formulation*: Prior versions only supported single-source position tracking without cross-sensor coupling or modular opt-in virtual devices.
4. *Preservation of Core Invariants*: Default state is unpaired (`PAIRED = 0`). When inactive, priority routing, battery drain, and sensor behavior are 100% identical to baseline. Independent device-attributed columns in `WorkoutSamples.db` remain preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* the Smartphone sensor list on fresh install or upgrade to `DB_VERSION 16`,
• *When* the user views available sensors,
• *Then* `Odometrie-Fusion` / `Odometry Fused` (without `'ATT '` prefix, preserving custom user renames) is listed with manufacturer `"a Training Tracker"` (and `Google Location (Fused)` with `"Google"`) in default unpaired state (`PAIRED = 0`) across all 9 supported languages.
• *Given* `Odometrie-Fusion` (`SPEED_AND_LOCATION_ATT_FUSED`) is paired/activated,
• *When* tracking runs,
• *Then* `MySensorManager` prioritizes its fused coordinates, bearing, speed, and distance above Google Fused and GPS, and `WorkoutSamples.db` persists separate device-attributed columns and 1-Hz `WORLD_YAW_RATE_radps`.
• *Given* the user opens `EditDeviceDialog.kt` for `Odometrie-Fusion`,
• *When* hardware gyroscopes or external speed sensors are absent/unpaired,
• *Then* the corresponding toggle is greyed out with a clear localized hint and zero text clipping.
• *Given* `Odometrie-Fusion` is deactivated in the sensor list,
• *When* a workout is recorded,
• *Then* location and speed routing cleanly reverts to standard GPS/Google Fused/wheel priority with zero background gyro drain.

**Invariants**: Unpaired by default; zero battery consumption when inactive; thread safety on sensor single-thread dispatchers; 9-language localization parity; 100% clean-room test pass rate.

### REQ-FIL-016: Kinematic Terrain-Slope Altitude Fusion Engine & Pairable Fused (Höhe und Steigung) Virtual Device [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-016`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-008`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `KinematicAltitudeSlopeEkf.kt`, `AltitudeAndSlopeDevice_ATTFused.kt`, `BarometricAltitudeFilter.kt`, `DeviceType.java`, `DeviceManager.java`, `MySensorManager.java`, `DevicesDatabaseManager.java`, `DevicesDatabaseMigrationV16Helper.kt`, `Manufacturer.java`, `DeviceData.kt`, `EditDeviceDialog.kt`, `strings_devices.xml`
- **Rationale**: Provide a coupled kinematic altitude and slope estimation engine ($dh = g \cdot ds$) with observability-aware 2-State $[h_k, g_k]^T$ and 3-State $[h_k, g_k, b_{baro,k}]^T$ filtering, standstill altitude clamping, clean non-`'ATT'` title & `'a Training Tracker'` manufacturer attribution (`ATT-8111`), and paired-source UI configuration guards, exposed as pairable virtual sensor Fused (Höhe und Steigung) (ATT-6279, extending REQ-FIL-012, REQ-SEN-025, and REQ-SEN-026):
- **Description**:
  1. *Kinematic Terrain-Slope EKF & Observability Modes (`REQ-FIL-016.1`)*:
     - The system SHALL maintain state elevation $h$ (meters) and terrain slope grade $g$ (dimensionless, $\frac{dh}{ds}$) coupled to horizontal ground displacement $\Delta s_k = v_k \cdot \Delta t_k$ via $h_k = h_{k-1} + g_{k-1} \cdot \Delta s_k$.
     - When unanchored (Barometer + Speed only), the filter SHALL operate in *2-State mode $[h_k, g_k]^T$*, updating elevation via barometric measurements $z_{baro,k} = h_k$.
     - When anchored (DEM via `ALTITUDE_FROM_POSITION` or GPS altitude paired & enabled), the filter SHALL operate in *3-State mode $[h_k, g_k, b_{baro,k}]^T$*, where $z_{baro,k} = h_k + b_{baro,k}$ and $z_{ref,k} = h_k$, making barometric thermal and synoptic weather drift continuously observable and smoothly decoupling elevation from 1m DEM discrete grid staircase artifacts.
  2. *Standstill Clamping & Double-EMA Prevention (`REQ-FIL-016.2`)*:
     - When horizontal speed $v = 0$ ($\Delta s_k = 0$), slope process noise SHALL be zero ($Q_g = 0$) and ground altitude SHALL be clamped ($dh = 0$), preventing stationary barometric weather/temperature drift from accumulating false climbing meters or oscillating slope.
     - In 3-State mode, standstill barometric drift SHALL update barometric bias $b_{baro,k}$ directly.
     - `BarometricAltitudeFilter.kt` SHALL expose `filterSlewOnly(rawAltitude, timestampMs)` (or equivalent) providing median-filtered and slew-rate clamped raw elevation, which `AltitudeAndSlopeDevice_ATTFused` SHALL ingest to prevent cascaded double-EMA phase lag.
  3. *Pairable Virtual Device, Clean Titles, Manufacturer Attribution & Devices.db Schema Migration (`REQ-FIL-016.3`)*:
     - `DeviceType.ALTITUDE_AND_SLOPE_ATT_FUSED` SHALL be declared under `Protocol.SMARTPHONE`, providing `ALTITUDE`, `SLOPE`, `VERTICAL_SPEED`, `ASCENT`, and `DESCENT`.
     - `DevicesDbHelper` SHALL insert `ALTITUDE_AND_SLOPE_ATT_FUSED` with default `PAIRED = 0` on v12 migration / fresh install, and at `DB_VERSION = 16` (`DevicesDatabaseMigrationV16Helper`) idempotently remove legacy `"ATT "` prefixes from default titles while preserving custom user renames and assigning manufacturer `"a Training Tracker"` (`ATT-8111`).
     - Display name strings `devices_altitude_slope_ATT_fused` SHALL be localized without any `'ATT '` prefix across all 9 supported languages ("Fused (Höhe und Steigung)" / "Fused (Altitude & Slope)").
  4. *MySensorManager Priority Hierarchy Integration (`REQ-FIL-016.4`)*:
     - When paired, `ALTITUDE_AND_SLOPE_ATT_FUSED` SHALL be placed at index 0 of `ALTITUDE_PRIORITY` (ahead of `ALTITUDE_FROM_POSITION` and `ALTITUDE_FROM_PRESSURE`).
     - Dedicated priority arrays SHALL be established in `MySensorManager.java` for `SLOPE`, `VERTICAL_SPEED`, `ASCENT`, and `DESCENT` prioritizing `ALTITUDE_AND_SLOPE_ATT_FUSED` at index 0 over `VERTICAL_SPEED_AND_SLOPE`.
     - Deactivating `ALTITUDE_AND_SLOPE_ATT_FUSED` SHALL cleanly fall back to `VerticalSpeedAndSlopeDevice` and standard altitude priority.
  5. *EditDeviceDialog Educational Card & Source Guards (`REQ-FIL-016.5`)*:
     - In `EditDeviceDialog.kt`, opening configuration for `ALTITUDE_AND_SLOPE_ATT_FUSED` SHALL display an educational "How It Works" card detailing kinematic slope coupling, thermal drift decoupling, and battery considerations.
     - The dialog SHALL provide 4 configuration toggles with pairing and hardware availability guards:
       a) *Höhe aus Luftdruck (Barometer)*: Default true; disabled with localized hint if `ALTITUDE_FROM_PRESSURE` is not paired or pressure hardware is absent.
       b) *Topografische Höhe (DEM)*: Default false (opt-in); disabled with localized hint if `ALTITUDE_FROM_POSITION` is not paired.
       c) *GPS-Höhe (Langzeit-Driftkorrektur)*: Default false; disabled with localized hint if no location provider is paired.
       d) *Geschwindigkeits-Kopplung (Stillstands-Fix & dh = g * ds)*: Default true; uses active speed/distance sensor.
     - The UI layout SHALL satisfy Rule 84 visual inspection with zero text clipping or ellipsizing across German and English.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new requirement `REQ-FIL-016`, extending `REQ-FIL-012` (*Stabilized VAM Metric*), `REQ-SEN-025` (*DEM Elevation*), and `REQ-SEN-026` (*Barometric Elevation*). Targets `KinematicAltitudeSlopeEkf.kt`, `AltitudeAndSlopeDevice_ATTFused.kt`, `MySensorManager.java`, `DevicesDatabaseManager.java`, and `EditDeviceDialog.kt`.
2. *Historical Origin & Commit Trace*: `ATT-1621` / `ATT-1738` (VAM linear regression), `ATT-4859` (DEM altitude device), `ATT-6265` (causal barometric outlier filtering).
3. *Root Reason for Existing Formulation*: Prior designs treated barometric elevation, DEM elevation, and vertical speed as decoupled silos without kinematic terrain-slope progression ($dh = g \cdot ds$).
4. *Preservation of Core Invariants*: Default state is unpaired (`PAIRED = 0`). When inactive, priority routing, battery drain, and sensor behavior are 100% identical to baseline. Independent device-attributed columns in `WorkoutSamples.db` remain preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* the Smartphone sensor list on fresh install or upgrade to `DB_VERSION 16`,
• *When* the user views available sensors,
• *Then* `Fused (Höhe und Steigung)` / `Fused (Altitude & Slope)` (without `'ATT '` prefix, preserving custom user renames) is listed with manufacturer `"a Training Tracker"` in default unpaired state (`PAIRED = 0`) across all 9 supported languages.
• *Given* `Fused (Höhe und Steigung)` is configured with Barometer + Speed only (DEM disabled),
• *When* the user moves and then stops ($v = 0$),
• *Then* the filter operates in 2-State mode $[h_k, g_k]^T$ without double-EMA lag and clamps altitude changes during standstills to prevent false climb accumulation.
• *Given* `Fused (Höhe und Steigung)` is configured with Barometer + DEM + Speed,
• *When* DEM elevation updates arrive,
• *Then* the filter operates in 3-State mode $[h_k, g_k, b_{baro,k}]^T$, isolating barometric thermal/weather drift into $b_{baro}$ while maintaining smooth altitude and slope without 1m staircase artifacts.
• *Given* the user opens `EditDeviceDialog.kt` for `Fused (Höhe und Steigung)`,
• *When* `ALTITUDE_FROM_PRESSURE` or `ALTITUDE_FROM_POSITION` is not paired,
• *Then* the corresponding toggle is greyed out with a clear localized hint and zero text clipping.
• *Given* `Fused (Höhe und Steigung)` is deactivated in the sensor list,
• *When* a workout is recorded,
• *Then* altitude, slope, and VAM cleanly revert to `VerticalSpeedAndSlopeDevice` and standard altitude priority.

**Invariants**: Unpaired by default (`PAIRED = 0`); zero CPU/battery drain when inactive; single-thread sensor dispatcher safety; 9-language localization parity; 100% clean-room test pass rate.

### REQ-FIL-017: Post-Workout Extended Rauch-Tung-Striebel (ERTS/RTS) Zero-Phase Smoothing Engine [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-017`, `TST-FIL-025`
- **System Requirement(s)**: `SYSREQ-TRK-003`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ExtendedRtsOdometrySmoother.kt`, `ExtendedRtsAltitudeSlopeSmoother.kt`, `ErtsPostWorkoutRecomputer.kt`, `TuningPreferencesDataStore.kt`, `SensorsGpsFilterSection.kt`, `AdvancedTuningScreen.kt`, `EditDeviceDialog.kt`, `EditDeviceViewModel.kt`, `TrackerService.java`
- **Rationale**: Provide a non-causal bidirectional Extended Rauch-Tung-Striebel (ERTS/RTS) smoother for 2D track odometry and 3D elevation profiles reusing ATT-131 and ATT-6279 kinematic models, strictly preserving raw device columns in `WorkoutSamples.db` while updating canonical columns and `WorkoutSummaries.db` streams, guarded by an expert settings opt-in toggle (ATT-7750, extending `REQ-FIL-007`, `REQ-FIL-008`, `REQ-FIL-009`, `REQ-FIL-010`, and `REQ-FIL-016`):
- **Description**:
  1. *2D Trajectory & Speed Extended RTS Pass (`REQ-FIL-017.1`)*:
     - The system SHALL execute a forward EKF replay using the 5-state unicycle odometry model $[E, N, v, \psi, b_{\omega_z}]^T$, recording prior states $x_{k|k-1}$, prior covariances $P_{k|k-1}$, state-transition Jacobians $F_{k-1}$, posterior states $x_{k|k}$, and posterior covariances $P_{k|k}$ across discrete 1-Hz sample points $k = 0 \dots N$.
     - The backward recursion SHALL execute:
       $$C_k = P_{k|k} F_k^T (P_{k+1|k})^{-1}$$
       $$x_{k|N} = x_{k|k} + C_k \left(x_{k+1|N} - x_{k+1|k}\right)$$
       $$P_{k|N} = P_{k|k} + C_k \left(P_{k+1|N} - P_{k+1|k}\right) C_k^T$$
       for $k = N-1 \dots 0$, normalizing angular heading differences $\psi_{k+1|N} - \psi_{k+1|k}$ to $[-\pi, \pi)$ via `normalizeAngle`.
     - Backward smoothing SHALL propagate post-outage GNSS position and Doppler speed fixes backward through outages (e.g. 45s curved tunnel or canopy dropout) to eliminate trajectory steps and speed dropouts without rounding genuine sharp turns or hairpins.
     - The 5x5 matrix inversion $(P_{k+1|k})^{-1}$ and recursion across 14,400 samples (4-hour workout) SHALL execute in $< 100\text{ ms}$ with zero external matrix libraries.
  2. *Kinematic Altitude & Slope Extended RTS Pass (`REQ-FIL-017.2`)*:
     - The system SHALL execute a forward-backward RTS pass over vertical elevation and terrain slope using the exact kinematic model $[h_k, g_k, b_{baro,k}]^T$ (or 2-State $[h_k, g_k]^T$ if DEM/GPS reference is absent), driven by smoothed horizontal displacements $\Delta s_{k|N} = v_{k|N} \cdot \Delta t_k$.
     - Backward recursion SHALL eliminate causal startup transients and filter phase delay, yielding zero-phase altitude $h_{k|N}$, terrain slope $g_{k|N}$, vertical speed $v_{z,k|N} = \frac{h_{k|N} - h_{k-1|N}}{\Delta t_k}$, and cumulative ascent/descent.
     - Standstill segments ($v < 0.3\text{ m/s}$) SHALL clamp slope process noise ($Q_g = 0$) and prevent false climb accumulation.
  3. *Strict Column Scope Invariant (`REQ-FIL-017.3`)*:
     - In `WorkoutSamples.db`, the post-workout smoother SHALL update *exclusively* the canonical unsuffixed columns:
       `LATITUDE`, `LONGITUDE`, `SPEED_mps`, `PACE_spm`, `DISTANCE_m`, `BEARING`, `ALTITUDE`, `SLOPE`, `VERTICAL_SPEED`, `ASCENT`, and `DESCENT`.
     - Every source-attributed per-device column (`<SensorType> (<SourceName>)`), explicitly including `LATITUDE (GPS)`, `SPEED_mps (GPS)`, `SPEED_mps (Google Fused)`, `SPEED_mps (att_fused)`, `ALTITUDE (Höhe aus Luftdruck)`, `ALTITUDE (Topografische Höhe (DEM))`, and `ALTITUDE (att_fused_altitude_slope)`, SHALL remain 100% byte-for-byte untouched.
  4. *Workout Summaries & Stream Synchronization (`REQ-FIL-017.4`)*:
     - Upon successful ERTS smoothing of `WorkoutSamples.db`, the system SHALL update `WorkoutSummaries.db` via `WorkoutSummariesDatabaseManager.updateMapAndStreams` with the re-encoded smoothed polyline, altitude stream, and distance stream, and update summary metrics (total distance, total ascent/descent, max/avg speed).
  5. *Expert Settings & Fused Sensor Dialog Opt-In Configuration (`REQ-FIL-017.5`, refined by `ATT-8113`)*:
     - The smoother SHALL be guarded by a preference `postWorkoutErtsSmoothingEnabled` in `TuningPreferencesDataStore.kt` (`KEY_POST_WORKOUT_ERTS_SMOOTHING`), defaulting to `false`, updated via `editAndSync` so `tuningConfigStateFlow`, `getTuningConfig()`, `postWorkoutErtsSmoothingFlow`, and `SettingsDataStoreJavaHelper` stay immediately synchronized.
     - In `SensorsGpsFilterSection.kt` and `AdvancedTuningScreen.kt`, a dedicated `TuningToggleItem` SHALL expose this setting ("Post-Workout-ERTS-Glättung" / "Post-Workout ERTS Smoothing"), localized across all 9 supported languages with zero text clipping.
     - In `EditDeviceDialog.kt`, a dedicated `PostWorkoutErtsSmoothingCard` (`shouldShowPostWorkoutErtsToggle`) SHALL expose the exact same setting exclusively for both virtual ATT Fused sensors (`DeviceType.SPEED_AND_LOCATION_ATT_FUSED` and `DeviceType.ALTITUDE_AND_SLOPE_ATT_FUSED`, hidden for all non-Fused devices), staged in `EditDeviceViewModel` per `REQ-UI-2799.2` (Save persists to `KEY_POST_WORKOUT_ERTS_SMOOTHING`, Cancel discards with zero writes, rotation preserves draft) so toggling and saving in either `EditDeviceDialog` or `AdvancedTuningScreen` immediately reflects in the other.
     - When the preference is disabled, post-workout finalization SHALL bypass ERTS smoothing with zero behavioral change from baseline.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new requirement `REQ-FIL-017`, extending `REQ-FIL-007`..`REQ-FIL-010` (*Odometry EKF & Calibration*) and `REQ-FIL-016` (*Coupled Kinematic Elevation EKF*). Targets `ExtendedRtsOdometrySmoother.kt`, `ExtendedRtsAltitudeSlopeSmoother.kt`, `ErtsPostWorkoutRecomputer.kt`, `TuningPreferencesDataStore.kt`, and `TrackerService.java`.
2. *Historical Origin & Commit Trace*: `ATT-131` (Unicycle odometry EKF), `ATT-7751` (SpeedAndLocationDevice_ATTFused), `ATT-6279` (Kinematic altitude and slope EKF), `ATT-352` (Polyline and streams decoding).
3. *Root Reason for Existing Formulation*: Live filtering is inherently causal and suffers from irreversible filter lag and GNSS re-acquisition position steps. Post-workout zero-phase bidirectional smoothing eliminates latency while maintaining mathematical consistency.
4. *Preservation of Core Invariants*: Raw sensor and device-specific columns remain untouched; opt-in default (`false`); zero runtime overhead during active recording; 100% clean-room test pass rate.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an active workout with a 45s curved tunnel GNSS outage and a 15m exit position jump,
• *When* the workout is completed with ERTS smoothing enabled,
• *Then* the backward pass eliminates the exit step discontinuity and produces a smooth, continuous trajectory without jagged steps.
• *Given* an altitude profile with initial barometric offset followed by delayed DEM anchor lock,
• *When* processed by ERTS backward smoothing,
• *Then* the DEM anchor propagates backward to eliminate initial elevation bias and standstill climb accumulation is 0.0 m.
• *Given* a `WorkoutSamples.db` table containing canonical and device columns (`LATITUDE (GPS)`, `SPEED_mps (GPS)`, etc.),
• *When* `ErtsPostWorkoutRecomputer` runs,
• *Then* all device columns remain byte-for-byte identical, canonical columns are updated with smoothed data, and `WorkoutSummaries.db` streams are refreshed.
• *Given* the preference `postWorkoutErtsSmoothingEnabled` is false (default),
• *When* a workout is finalized,
• *Then* ERTS recomputation is completely bypassed and live recorded values remain unmodified.

**Invariants**: Disabled by default (`false`); raw device-attributed columns 100% byte-for-byte preserved; single-transaction SQLite update; zero external math libraries; 9-language localization parity; 100% clean-room test pass rate.

### REQ-TRK-077: Indoor GPS Suppression, External Speed Sensor Coupling & IMU Rest-Variance Stationary Pinning [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-TRK-077`
- **System Requirement(s)**: `SYSREQ-TRK-010`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `SpeedAndLocationDevice.java`, `SpeedAndLocationDevice_GPS.java`, `SpeedAndLocationDevice_GoogleFused.java`, `MySensorManager.java`, `TuningConfig.kt`, `SettingsDataStoreJavaHelper.kt`
- **Rationale**: While GNSS Doppler and spatial displacement pinning (REQ-TRK-048, REQ-TRK-056, REQ-TRK-074) suppress stationary jitter during outdoor riding at open sky, indoor trainer workouts and café/rest stops suffer from severe multipath coordinate jumps (> 1.5 * accuracy) that break stationary pinning, recording tangled spiderweb polylines and accumulating spurious GPS distance. The system SHALL support indoor GPS suppression, couple stationary pinning to connected external wheel/footpod sensors reporting 0.0 m/s, and gate unpinning on low-power accelerometer rest variance (ATT-47, refining REQ-TRK-048, REQ-TRK-056, and REQ-TRK-074):
- **Description**:
  1. *Indoor Workout GPS Drift & Distance Suppression (`REQ-TRK-077.1`)*:
     - `SpeedAndLocationDevice` SHALL maintain an `mIsIndoorMode` state (default `false`, with thread-safe `setIndoorMode(boolean)` and `isIndoorMode()`).
     - When `mIsIndoorMode == true`:
       - Upon receiving the first valid location fix, `SpeedAndLocationDevice` SHALL initialize `mStationaryAnchor = location` and `mIsStationaryPinned = true`.
       - While `mIsIndoorMode == true`, `SpeedAndLocationDevice` SHALL keep `mIsStationaryPinned = true` unconditionally: unpinning checks SHALL evaluate `shouldUnpin = false` regardless of coordinate displacement or GPS speed.
       - GPS distance increments SHALL be suppressed (`delta_distance = 0.0`), preventing distance creep in `mDistanceSensor` and `mLapDistanceSensor`.
       - GPS speed SHALL be clamped to `0.0 m/s` (`mSpeed = 0.0`), ensuring paired external sensors (smart trainer, speed sensor, footpod) retain uninterrupted priority for speed and distance in `MySensorManager`.
       - Published coordinates SHALL remain pinned to `mStationaryAnchor`, eliminating indoor spiderweb polylines.
  2. *External Wheel / Footpod Zero-Speed Pinning Coupling (`REQ-TRK-077.2`)*:
     - In `SpeedAndLocationDevice.onNewLocation()`, before evaluating coordinate displacement unpinning, the device SHALL inspect connected speed sensors via `mMySensorManager`.
     - When an active external speed sensor (`BIKE_SPEED`, `BIKE_SPEED_AND_CADENCE`, `RUN_SPEED`, or `BIKE_POWER`) is connected, has updated within the last $5000\text{ ms}$ (`System.currentTimeMillis() - sensor.getLastUpdateTimestamp() <= 5000L`), and reports zero velocity (`sensor.getValue() <= SPEED_ZERO_THRESHOLD` where threshold $= 0.1\text{ m/s}$):
       - Standstill is established by physical wheel/footpod measurement.
       - Unpinning SHALL be blocked (`shouldUnpin = false`), and `isCandidateStationary` SHALL evaluate as `true`.
       - The device SHALL remain pinned to `mStationaryAnchor` even if GNSS multipath displacement exceeds `escapeRadius` ($> 1.5 \times \text{accuracy}$).
       - Distance creep SHALL be suppressed (`delta_distance = 0.0`).
       - As soon as the external sensor reports physical motion ($v > 0.1\text{ m/s}$) or updates become stale ($> 5000\text{ ms}$), external standstill locking SHALL disengage immediately.
  3. *Low-Power Accelerometer Rest-Variance Gating (`REQ-TRK-077.3`)*:
     - When a hardware accelerometer (`Sensor.TYPE_ACCELEROMETER`) is available, `SpeedAndLocationDevice` SHALL monitor 3D acceleration samples $(a_x, a_y, a_z)$ at low power (`SensorManager.SENSOR_DELAY_UI`).
     - The device SHALL compute the Euclidean acceleration norm $||a|| = \sqrt{a_x^2 + a_y^2 + a_z^2}$ and maintain a rolling window of samples over $1.5\text{--}2.0\text{ s}$.
     - When the rolling variance $\sigma^2 = \frac{1}{N}\sum (||a||_i - \mu)^2$ is below the static rest floor ($\sigma^2 \le 0.05\text{ (m/s}^2)^2$):
       - The phone/bike is confirmed physically motionless (e.g. resting on table or stationary against a wall).
       - Stationary pinning SHALL be reinforced: unpinning on single-fix GNSS multipath spikes or noisy Doppler velocity SHALL be blocked (`shouldUnpin = false`).
       - As soon as physical motion variance resumes ($\sigma^2 > 0.05\text{ (m/s}^2)^2$), the rest gate SHALL release within $\le 1.0\text{ s}$, restoring standard dynamic escape bounds.
  4. *Mock & Sensorless Fallback Invariance (`REQ-TRK-077.4`)*:
     - When no external wheel/footpod sensor is connected and hardware accelerometer is absent (e.g. mock GPS replay via `tools/replay_workout.py`, headless emulators, or standard outdoor GPS-only tracking):
       - `SpeedAndLocationDevice` SHALL operate with neutral fallback, preserving 100% mathematical and behavioral equivalence with baseline `REQ-TRK-048`, `REQ-TRK-056`, and `REQ-TRK-074`.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new requirement `REQ-TRK-077`, refining `REQ-TRK-048` (*Stationary GPS Jitter Suppression*, `ATT-4850`), `REQ-TRK-056` (*Google Fused Doppler Velocity Plausibility & Movement Pinning Prevention*, `ATT-6256`), and `REQ-TRK-074` (*Entry Hysteresis & Sub-Second Duplicate Filtering*, `ATT-6682`). Targets `SpeedAndLocationDevice.java`, `SpeedAndLocationDevice_GPS.java`, and `SpeedAndLocationDevice_GoogleFused.java`.
2. *Historical Origin & Commit Trace*: Sprint 2026-44.2 (`ATT-4850`), Sprint 2026-45.13 (`ATT-6256`), and Sprint 2026-46.2 (`ATT-6682`).
3. *Root Reason for Existing Formulation*: Prior requirements assumed GPS signals alone were sufficient to detect standstill and motion. In indoor environments (trainers, gyms) and café stops under awnings, multipath reflection produces non-zero Doppler and 10–30 m coordinate jumps that defeat GPS-only deadbands.
4. *Preservation of Core Invariants*: Standalone outdoor GPS tracking, 3-tick entry hysteresis, start-line pinning (`mPrevLocation == null`), Doppler zero preservation, and teleportation spike limit $\le 70\text{ m/s}$ (`REQ-TRK-041.1`) remain 100% intact.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `SpeedAndLocationDevice` with indoor mode active (`mIsIndoorMode == true`),
• *When* indoor GNSS multipath fixes arrive with random coordinate jumps $> 1.5 \times \text{accuracy}$,
• *Then* `SpeedAndLocationDevice` remains pinned to `mStationaryAnchor`, clamps GPS speed to $0.0\text{ m/s}$, and accumulates zero distance creep (`delta_distance = 0.0`).
• *Given* an outdoor ride with a connected ANT+/BLE wheel speed sensor reporting $0.0\text{ m/s}$ at a café stop,
• *When* indoor GNSS multipath jumps beyond $\text{escapeRadius}$ ($> 1.5 \times \text{accuracy}$),
• *Then* `SpeedAndLocationDevice` remains pinned to `mStationaryAnchor` without accumulating false GPS coordinates or distance.
• *Given* the phone/bike resting completely motionless with accelerometer rolling variance $\sigma^2 \le 0.05\text{ (m/s}^2)^2$,
• *When* degraded GNSS reports noisy non-zero Doppler jumps,
• *Then* stationary pinning is maintained and releases within $\le 1.0\text{ s}$ once physical movement resumes.
• *Given* standalone GPS tracking without external sensors or accelerometer hardware (e.g. mock replay via `tools/replay_workout.py`),
• *When* location fixes arrive,
• *Then* existing GNSS/Doppler unpinning and hysteresis behavior works identically with zero regressions.

**Invariants**: Zero GPS distance creep during indoor trainer workouts; zero spiderweb polyline drift at rest stops; 100% backward compatibility for mock GPS replays and standalone GPS tracking; 100% test pass rate across `banalservice.devices.*`.

### REQ-SEN-029: Front/Rear Wheel Speed Sensor Mounting Position Tracking, Selection Dialog & Dual-Sensor Guidance [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SEN-029`, `TST-SEN-031`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-003`, `SYSREQ-TRK-010`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `EquipmentDbHelper.java`, `WheelPosition.java`, `EquipmentRepository.kt`, `EquipmentViewModel.kt`, `EquipmentSensorMatrixScreen.kt`, `EditDeviceDialog.kt`, `strings_equipment.xml`, `docs/guide/`
- **Rationale**: Track FRONT vs. REAR wheel sensor mounting positions in SQLite and Compose UI to enable dual-wheel odometry fusion (ATT-131 / ATT-7751), per-wheel circumference history, and dual-wheel iTPMS slow-puncture detection (ATT-7753), while providing clear contextual guidance explaining the physical benefits of 1 vs. 2 wheel speed sensors alongside smartphone GPS (ATT-7752, extending REQ-UI-256 and REQ-DAT-031):
- **Description**:
  1. *SQLite Schema Extension & Migration (`REQ-SEN-029.1`)*:
     - The system SHALL declare enum `WheelPosition` with values `FRONT`, `REAR`, `UNSPECIFIED`.
     - In `EquipmentDbHelper.java`, `DB_VERSION` SHALL be incremented to `4`.
     - On upgrade (`oldVersion < 4`), `onUpgrade` SHALL execute non-destructive migration: `ALTER TABLE Links ADD COLUMN wheel_position TEXT DEFAULT 'UNSPECIFIED'`.
     - In fresh installations, `CREATE_LINKS_TABLE` SHALL include `wheel_position text default 'UNSPECIFIED'`.
     - Existing links SHALL preserve 100% data integrity with `wheel_position = 'UNSPECIFIED'`.
     - `EquipmentDbHelper` SHALL expose `getDeviceWheelPositionsForEquipment(equipmentId)`, `getWheelPosition(equipmentId, deviceId)`, and `setDeviceLink(equipmentId, deviceId, isLinked, wheelPosition)`.
  2. *EquipmentRepository & ViewModel Synchronization with Bike Guardrail (`REQ-SEN-029.2`)*:
     - `EquipmentItem` SHALL encapsulate `linkedDeviceWheelPositions: Map<Long, WheelPosition>`.
     - `EquipmentRepository` and `EquipmentViewModel` SHALL support updating wheel mounting positions and dispatching reactive notifications via `equipmentLinksChanged`.
     - *Guardrail per bike*: When a bike already links a speed sensor with position `FRONT` and the user assigns `FRONT` to a second sensor on that bike, the system SHALL offer a clean swap or reassign the existing sensor to `REAR`/`UNSPECIFIED` so two sensors on the same bike are never accidentally both marked `FRONT` (and similarly for `REAR`).
  3. *Interactive Wheel Position Selection Dialog & Badge Rendering (`REQ-SEN-029.3`)*:
     - In `EquipmentSensorMatrixScreen.kt`, tapping a wheel speed sensor (`BIKE_SPEED`, `BIKE_SPEED_AND_CADENCE`) cell SHALL display a compact Material 3 dialog prompting for mounting position: *Vorderrad (Front)*, *Hinterrad (Rear)*, or *Trennen (Unlink)* if already linked (refined by `REQ-SEN-032`).
     - Tapping a non-wheel sensor (HRM, Cadence, Power, Radar) SHALL retain standard 1-tap checkbox toggling.
     - Linked wheel speed sensor cells SHALL display a localized short badge (e.g. `V` / `H` in German, `F` / `R` in English) alongside the checkmark within `SENSOR_COLUMN_WIDTH` (88 dp) without text clipping (`Rule 84`).
  4. *In-App Guidance Card & Living User Documentation (`REQ-SEN-029.4`)*:
     - `EquipmentSensorMatrixScreen.kt` and `EditDeviceDialog.kt` (for `BIKE_SPEED` and `SPEED_AND_LOCATION_ATT_FUSED`) SHALL provide a localized info card or dialog explaining the physical advantages of 1 vs. 2 wheel sensors:
       a) *1 Wheel Sensor + GPS*: Instant speed responsiveness without GNSS filter lag, exact distance under canopy, mountain hairpins and tunnels, sharper live slope %, and tire pressure baseline tracking.
       b) *2 Wheel Sensors (Front + Rear) + GPS*: Independent front/rear tire circumference history, GPS-free ABS-style dual-wheel slow-puncture detection within 150–250 m (identifying front vs. rear pressure loss), and triple-redundant multi-sensor fusion.
     - `docs/guide/en/03-equipment-sensor-matrix.md` and `docs/guide/de/03-equipment-sensor-matrix.md` SHALL detail Section 3.3 ("Why 1 or 2 Wheel Sensors Alongside GPS?").
     - All user-facing UI strings SHALL be translated with 100% parity across all 9 supported locales.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new requirement `REQ-SEN-029`, refining and extending `REQ-UI-256` (*Equipment Management Matrix*, `ATT-2126`) and `REQ-DAT-031` (*EquipmentDbHelper Schema*, `ATT-4011`). Targets `EquipmentDbHelper.java`, `WheelPosition.java`, `EquipmentRepository.kt`, `EquipmentViewModel.kt`, `EquipmentSensorMatrixScreen.kt`, `EditDeviceDialog.kt`, and `docs/guide/`.
2. *Historical Origin & Commit Trace*: Sprint 2026-40.15 (`ATT-2126`, `ATT-2307`, `REQ-UI-256` matrix) and Sprint 2026-46.6 (`ATT-7751`, `REQ-SEN-028` ATT Fused sensor).
3. *Root Reason for Existing Formulation*: Original matrix only supported binary association without tracking per-wheel mounting geometry or dual-wheel puncture differentials.
4. *Preservation of Core Invariants*: Default `UNSPECIFIED` value preserves 100% of existing equipment links; non-wheel sensors remain unaffected; backup/restore compatibility is maintained; 100% test pass rate across equipment and database suites.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an existing `Equipment.db` at version 3 with bike-sensor links,
• *When* the database is opened under `EquipmentDbHelper` version 4,
• *Then* `wheel_position` column is added non-destructively, existing links return `WheelPosition.UNSPECIFIED`, and new links with `FRONT`/`REAR` persist reliably.
• *Given* `EquipmentSensorMatrixScreen.kt`,
• *When* the user taps a `BIKE_SPEED` or `BIKE_SPEED_AND_CADENCE` cell for a bike,
• *Then* an interactive dialog prompts for *Vorderrad* or *Hinterrad*, and the cell renders a compact non-clipping badge (`V`/`H` or `F`/`R`) within 88 dp column width.
• *Given* a bike with an existing `FRONT` wheel sensor,
• *When* the user selects `FRONT` for a second wheel speed sensor on the same bike,
• *Then* the system detects the conflict and offers to swap positions or reassign cleanly without leaving two `FRONT` sensors on the same bike.
• *Given* the sensor matrix or `EditDeviceDialog.kt`,
• *When* the user opens the sensor info guidance,
• *Then* localized text across all 9 languages clearly explains the physical benefits of 1 vs. 2 wheel sensors alongside GPS.

**Invariants**: Zero data loss during SQLite upgrade; non-wheel sensors retain 1-tap checkbox toggling; zero text clipping across German and English UI strings (`Rule 84`); 100% clean-room test pass rate.

### REQ-SEN-030: Per-Bike Front/Rear Wheel Circumference Time-Series History & GPS-Free Dual-Wheel iTPMS Puncture Detection [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SEN-030`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-010`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `DualWheelTpmsEstimator.kt`, `IndirectTpmsEstimator.kt`, `BANALServiceRepository.kt`, `EquipmentDbHelper.java`, `EquipmentRepository.kt`, `EquipmentViewModel.kt`, `WheelCircumferenceHistoryChart.kt`, `strings.xml`
- **Rationale**: Provide automotive ABS-style GPS-free dual-wheel slow-puncture detection within 150–250 m by tracking the revolution ratio $\rho_k = \frac{\Delta N_{rear,k}}{\Delta N_{front,k}} = \frac{C_{front}}{C_{rear}}$ with yaw-rate gating ($|\omega_{ENU,z}| < 5^\circ/\text{s}$), identifying whether the front or rear tire is deflating without requiring GPS signal, and persist post-workout circumference estimates into `Equipment.db` table `WheelCircumferenceHistory` to render longitudinal Front vs. Rear tire pressure/wear time-series charts per bike with pumped baseline reset (ATT-7753, extending REQ-TRK-050 and REQ-SEN-029):
- **Description**:
  1. *GPS-Free Dual-Wheel Ratio CUSUM Detector (`REQ-SEN-030.1`)*:
     - When a bike has active `FRONT` and `REAR` wheel speed sensors, `DualWheelTpmsEstimator` SHALL monitor $\rho_k = \frac{\Delta N_{rear,k}}{\Delta N_{front,k}}$.
     - Updates SHALL be gated on low yaw-rate ($|\omega_{ENU,z}| < 0.087\text{ rad/s} \approx 5^\circ/\text{s}$ or straight bearing rate $< 5^\circ/\text{s}$) and minimum forward speed ($v \ge 3.0\text{ m/s}$).
     - The detector SHALL lock the baseline ratio $\rho_{start}$ after $300\text{ m}$ of qualified straight riding.
     - A sliding-window CUSUM detector over 150–250 m SHALL compute deviation $\delta = \frac{\rho_k - \rho_{start}}{\rho_{start}}$.
     - When $\delta \ge +0.008$ ($+0.8\%$), the system SHALL trigger a `CRITICAL` alert: *"Druckverlust am Hinterrad!"* (*Rear Wheel Pressure Loss!*).
     - When $\delta \le -0.008$ ($-0.8\%$), the system SHALL trigger a `CRITICAL` alert: *"Druckverlust am Vorderrad!"* (*Front Wheel Pressure Loss!*).
     - Sharp turns and hairpins ($|\omega_{ENU,z}| \ge 5^\circ/\text{s}$) SHALL be discarded with zero false alarms.
  2. *Concurrent Multi-Sensor Telemetry Routing (`REQ-SEN-030.2`)*:
     - `BANALServiceRepository.kt` SHALL maintain an estimator instance per active wheel speed sensor (`Map<Long, IndirectTpmsEstimator>`).
     - Each active wheel speed sensor SHALL be evaluated against GNSS to monitor multi-day pressure loss relative to pumped baseline (`baselineCircumferenceMeters`), alerting if both tires deflated equally in storage.
  3. *Longitudinal Wheel Circumference History Persistence (`REQ-SEN-030.3`)*:
     - `EquipmentDbHelper.java` (`DB_VERSION = 5`) SHALL declare table `WheelCircumferenceHistory` (`_id`, `workout_id`, `timestamp_ms`, `equipment_id`, `device_id`, `wheel_position`, `circumference_mm`, `std_error_mm`, `gated_distance_m`, `is_baseline`).
     - Upon workout finalization, converged circumference estimates from active wheel sensors SHALL be persisted into `WheelCircumferenceHistory`.
     - `EquipmentRepository` and `EquipmentViewModel` SHALL expose `getCircumferenceHistory(equipmentId)` and `setPumpedBaseline(equipmentId, deviceId)`.
  4. *Bike Equipment UI Circumference History Chart (`REQ-SEN-030.4`)*:
     - In Bike Equipment details (and embedded wheel-sensor details), `WheelCircumferenceHistoryChart` SHALL render Front, Rear, and optional Unspecified circumference curves over a **shared chronological X-axis domain `[minTimestampMs, maxTimestampMs]`** mapping each point proportionally to `record.timestampMs` (centering cleanly at `w / 2f` with zero `NaN` when `minTimestampMs == maxTimestampMs`, `ATT-10036`).
     - The chart SHALL render clean, unique `mm` Y-axis tick labels alongside horizontal grid lines without clipping plotted strokes/dots, and localized short X-axis date ticks (start/end, plus centered mid tick when horizontal space allows; collapsing to a single centered date label when all records share one timestamp or calendar day, `ATT-10036`).
     - The UI SHALL offer a *"Reifen gerade aufgepumpt (Baseline setzen)"* button to reset the pumped baseline for the selected bike/wheel and preserve the empty-state card when `historyRecords` is empty.
     - Layout SHALL comply with `Rule 8.5` visual inspection with zero text clipping or overlap across Light, Dark, and AMOLED themes, `360 dp` compact viewports, `1.3x` font scaling, and all 9 languages.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new requirement `REQ-SEN-030`, extending `REQ-TRK-050` (*iTPMS Single-Sensor GNSS*, `ATT-4880`) and `REQ-SEN-029` (*Wheel Mounting Positions*, `ATT-7752`). Targets `DualWheelTpmsEstimator.kt`, `IndirectTpmsEstimator.kt`, `BANALServiceRepository.kt`, `EquipmentDbHelper.java`, `EquipmentRepository.kt`, `EquipmentViewModel.kt`, and `WheelCircumferenceHistoryChart.kt`.
2. *Historical Origin & Commit Trace*: Sprint 2026-44.2 (`ATT-4880`, commit `8d400192`, single-wheel iTPMS) and Sprint 2026-46.6 (`ATT-7752`, commit `4edcda86`, front/rear position tracking).
3. *Root Reason for Existing Formulation*: Baseline only evaluated the first wheel sensor against GNSS due to absence of mounting position metadata in `Equipment.db`.
4. *Preservation of Core Invariants*: Single-wheel bikes maintain exact baseline behavior of `REQ-TRK-050` with zero regression; non-wheel sensors remain unaffected; 100% clean-room test pass rate.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a bike with active `FRONT` and `REAR` wheel speed sensors during a GNSS-degraded ride,
• *When* the rear tire effective circumference drops by $\ge 0.8\%$ over $250\text{ m}$,
• *Then* the GPS-free dual-wheel ratio detector triggers a critical alert explicitly naming the *rear wheel* (*Hinterrad*), while hairpins ($|\omega_{ENU,z}| \ge 5^\circ/\text{s}$) produce zero false positives.
• *Given* both tires simultaneously lost $0.8\%$ circumference over weeks in storage leaving $\frac{C_{front}}{C_{rear}}$ unchanged,
• *When* riding on open road,
• *Then* the per-sensor GNSS estimators trigger the low-pressure pump reminder for both wheels.
• *Given* completed rides with wheel speed sensors linked to a bike,
• *When* gated circumference estimation converges,
• *Then* each wheel sensor's estimated circumference is persisted into `WheelCircumferenceHistory` and rendered as a historical time-series chart per bike.

**Invariants**: Single-wheel bikes retain 100% baseline behavior; hairpins produce 0.0% false puncture alerts; SQLite migration v4 $\rightarrow$ v5 preserves existing tables; 100% test pass rate.

### REQ-FIL-018: Epoch-Bounded Barometric Calibration & Non-Barometric Column Isolation [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-018`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-008`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutSamplesDatabaseManager.java`, `WorkoutSummariesDatabaseManager.java`, `WorkoutRepository.kt`, `LiveWorkoutSession.java`, `TrackerService.java`
- **Rationale**: Prevent post-crash (`RESUME_SERVICE_RECREATION`) barometric calibration shifts from double-shifting already-calibrated pre-crash samples/streams, corrupting non-barometric elevation columns (DEM, GPS, Google Fused, ATT Fused), or causing a ~20x average altitude drop in `LiveWorkoutSession` Case B (`ATT-7876`, extending `REQ-CON-017`, `REQ-TRK-047.2`, and `REQ-TRK-057.3`).
- **Description**:
  1. *Strict Barometric Column Scope (`REQ-FIL-018.1`)*:
     - `WorkoutSamplesDatabaseManager.applyAltitudeDriftCorrection()` MUST mutate exclusively barometric pressure altitude column(s) (`DeviceType.ALTITUDE_FROM_PRESSURE` names resolved from `DevicesDatabaseManager`, current `R.string.devices_altitude_from_pressure`, known 9-locale defaults, and legacy `ATT-5073` names) and canonical `ALTITUDE`.
     - It SHALL NEVER mutate `ALTITUDE (GPS)`, `ALTITUDE (Google Fused)`, `ALTITUDE (Topografische Höhe (DEM))`, `ALTITUDE (ATT Fused ...)`, or any other non-barometric `ALTITUDE (*)` / `ALTITUDE_*` column.
     - Canonical `ALTITUDE` SHALL ONLY be shifted on rows where barometric pressure was the active canonical source (`baroCol IS NOT NULL AND ABS(ALTITUDE - baroCol) < 0.01`), evaluated atomically prior to shifting `baroCol`.
  2. *Process-Epoch Lower Bound & Upper-Bound Case A Guard (`REQ-FIL-018.2`)*:
     - `TrackerService` SHALL record `mSessionEpochStartTimeMs` on `START_NORMAL`, `RESUME_SERVICE_RECREATION`, and process-recreation resumes (`mLiveSession == null`) and propagate it through `WorkoutRepository`, `WorkoutSamplesDatabaseManager`, and `LiveWorkoutSession`.
     - When Case A executes (`t0Ms <= 0 || t1Ms <= t0Ms`), `WorkoutSamplesDatabaseManager` SHALL restrict updates to `TIME >= floor(sessionEpochStartTimeMs / 1000)` (when `sessionEpochStartTimeMs > 0`) and `TIME <= t1Ms / 1000.0` (when `t1Ms > 0`), leaving pre-crash calibrated rows and post-calibration rows untouched.
     - `LiveWorkoutSession.rehydrateStreams()` SHALL align `sampledAltitudeTimestamps` (`0L` sentinels for pre-resume entries) and preserve pre-epoch `RunningStats` and `sampledAltitudes` across Case A post-crash calibration.
     - `TrackerService.mAltitudeCorrectionReceiver` SHALL only update `LiveWorkoutSession` and `WorkoutSummariesDatabaseManager` canonical altitude summary/streams when `DeviceType.ALTITUDE_FROM_PRESSURE` is the active canonical `ALTITUDE` source.
  3. *Dimensionally Consistent Case B Average Altitude (`REQ-FIL-018.3`)*:
     - In `LiveWorkoutSession.applyRetroactiveAltitudeCorrection()` Case B (`t0Ms > 0 && t1Ms > t0Ms`), `altStats.sum` MUST remain dimensionally consistent with 1-Hz `altStats.count` by adding `meanAppliedCorrection * altStats.count` rather than overwriting `altStats.sum` with the sum over 20-second `sampledAltitudes`.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new `REQ-FIL-018` extending `REQ-CON-017` (*Barometric Calibration Sanity Guard*), `REQ-TRK-047.2` (*Retroactive Drift Correction*), and `REQ-TRK-057.3` (*Sourced Column Sync*).
2. *Historical Origin & Commit Trace*: `ATT-4845` (`REQ-TRK-047`) and `ATT-6265` (`e079f7a9`, `REQ-TRK-057.3`) introduced `"ALTITUDE (*)"` wildcard discovery when barometer was the sole named altitude source.
3. *Root Reason for Existing Formulation*: Multi-source DEM (`ATT-4859`) and ATT Fused (`ATT-6279`) columns were added later; unbounded Case A across process restarts and 1-Hz vs 20-s stat cadences were unmodeled.
4. *Preservation of Core Invariants*: Preserves $|\Delta h| \le 500\text{ m}$ (`REQ-CON-017`), Case B piecewise-linear interpolation over `[t0, t1]` (`REQ-TRK-047.2`), barometric column sync (`REQ-TRK-057.3`), passive `onOpen()`, and `mDbExecutor` single-thread safety.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `WorkoutSamples` containing `ALTITUDE (GPS)`, `ALTITUDE (Google Fused)`, `ALTITUDE (Topografische Höhe (DEM))`, and `ALTITUDE (Höhe aus Luftdruck)`,
• *When* `ALTITUDE_CORRECTION_INTENT` fires with `deltaOffset != 0`,
• *Then* GPS, Google Fused, and DEM columns remain unchanged, and canonical `ALTITUDE` shifts only on barometric-sourced rows.
• *Given* a workout with calibrated pre-crash samples resumed via `RESUME_SERVICE_RECREATION`,
• *When* the first post-restart barometric calibration fires (`prevCalTimeMs == -1L`),
• *Then* only uncalibrated post-restart barometric samples in `[restartTime, calibrationTime]` are shifted.
• *Given* `LiveWorkoutSession` with 1-Hz `ALTITUDE` samples around `445 m` and 20-second `sampledAltitudes`,
• *When* `applyRetroactiveAltitudeCorrection(offset, t0Ms, t1Ms)` executes Case B (`t0Ms > 0`),
• *Then* `altStats.getAverage()` remains around `445 m + meanCorrection` (never divided by ~20).

**Invariants**: Non-barometric columns 100% immutable; pre-crash calibrated rows untouched on `RESUME_SERVICE_RECREATION`; 1-Hz `altStats.count` and `sum` dimensionally consistent; passive DB `onOpen()`; 100% clean-room test pass rate.

### REQ-FIL-019: Post-Workout ERTS Smoother GNSS Fix Gating, Origin Anchoring & Output Sanity Guard [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-019`, `TST-FIL-025`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-004`
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ErtsPostWorkoutRecomputer.kt`, `ExtendedRtsOdometrySmoother.kt`, `WorkoutSamplesDatabaseManager.java`, `WorkoutSummariesDatabaseManager.java`
- **Rationale**: Prevent leading SQLite `NULL` coordinates from coercing to `0.0` ("Null Island" in Gulf of Guinea), anchoring the ENU reference origin to `(0.0, 0.0)`, and triggering catastrophic velocity shocks (~477 km/s) during post-workout Extended Rauch-Tung-Striebel (ERTS) smoothing that corrupt `WorkoutSamples.db`, `WorkoutSummaries.db` (10,196 km total distance), exports, period statistics, and route clusters (`ATT-8337`, extending `REQ-FIL-017`).
- **Description**:
  1. *Preservation of Nullable GNSS Coordinates (`REQ-FIL-019.1`)*:
     - `RawOdometrySample` SHALL support nullable `latitude: Double?` and `longitude: Double?` (defaulting to `null`).
     - `ErtsPostWorkoutRecomputer` SHALL preserve SQLite `NULL` coordinates when constructing `RawOdometrySample` objects and SHALL NEVER coerce `null` coordinates to `0.0`.
     - In `WorkoutSamplesDatabaseManager`, queries retrieving coordinates for post-workout smoothing or spatial calculations SHALL guard column reads with `cursor.isNull(idx)`.
  2. *First Valid GNSS Fix Reference Origin & Gated Measurement Ingestion (`REQ-FIL-019.2`)*:
     - `ExtendedRtsOdometrySmoother.smoothSamples()` SHALL select local tangent-plane reference coordinates `refLat` and `refLon` strictly from the **first valid GNSS sample** (`latitude != null && longitude != null && !latitude.isNaN() && !longitude.isNaN() && (abs(latitude) > 1e-6 || abs(longitude) > 1e-6)`).
     - If no sample in the workout contains a valid GNSS fix, `smoothSamples()` SHALL bypass odometry smoothing and return an empty list (preserving raw live coordinates).
     - In the forward EKF replay loop, `ekf.updateGnssPosition()` SHALL ONLY be invoked for samples with a valid GNSS fix; samples lacking a valid GNSS fix SHALL execute EKF prediction and wheel-speed / yaw-rate updates only without pulling the state toward `(0.0, 0.0)`.
  3. *Pre-Fix / Missing-Fix Column Integrity & Polyline Exclusion (`REQ-FIL-019.3`)*:
     - Leading and trailing workout rows lacking a valid GNSS fix SHALL NOT be populated with backward-smoothed coordinates or Null Island coordinates in `WorkoutSamples.db` (preserving SQLite `NULL` values).
     - `ErtsPostWorkoutRecomputer.updateWorkoutSummaries()` SHALL exclude samples lacking a valid GNSS fix (`(0.0, 0.0)` or `null`) from `mapPolyline` generation (`PolyUtil.encode`), start/end location extrema in `WorkoutSummaries.db`, and bounds calculation.
  4. *Post-Workout ERTS Output Sanity Guard (`REQ-FIL-019.4`)*:
     - Before committing smoothed odometry or altitude streams to `WorkoutSamples.db` or `WorkoutSummaries.db`, `ErtsPostWorkoutRecomputer` SHALL execute a sanity validation on the smoothed results.
     - The sanity guard MUST verify that smoothed total distance does not exceed raw distance by an impossible factor (e.g. $|\text{smoothed} - \text{raw}| > 3\times$ or total distance $> 1,000\text{ km}$), maximum smoothed speed is physically plausible ($< 100\text{ m/s}$ for cycling/running), and coordinates are finite within geographic bounds ($\text{lat} \in [-90, 90], \text{lon} \in [-180, 180]$).
     - If the sanity check fails, the transaction SHALL be aborted, original live tracking data in SQLite preserved, and an error logged.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new `REQ-FIL-019` extending `REQ-FIL-017` (*Post-Workout ERTS Zero-Phase Smoothing Engine*). Targets `ErtsPostWorkoutRecomputer.kt`, `ExtendedRtsOdometrySmoother.kt`, and `WorkoutSamplesDatabaseManager.java`.
2. *Historical Origin & Commit Trace*: `ATT-7750` (`d56b001a`) introduced `ExtendedRtsOdometrySmoother` assuming continuous GNSS fix availability and anchored `refLat`/`refLon` to `samples.first()`.
3. *Root Reason for Existing Formulation*: Workout initialization with indoor cold-starts or delayed GPS lock was not covered in the original unit test fixtures, which always passed complete synthetic circular/straight tracks starting with valid coordinates.
4. *Preservation of Core Invariants*: Preserves 5-state unicycle model $[E, N, v, \psi, b_{\omega_z}]^T$, backward RTS recursion equations, zero-phase error elimination on valid GNSS segments, device column isolation (`ALLOWED_CANONICAL_COLUMNS`), and opt-in Expert Settings gating (`KEY_POST_WORKOUT_ERTS_SMOOTHING`).

**Acceptance Criteria (Given-When-Then)**:
• *Given* a workout where the first $N$ samples ($N \ge 1$) have `LATITUDE = NULL, LONGITUDE = NULL` prior to the first valid GNSS fix,
• *When* `ErtsPostWorkoutRecomputer.recomputeWorkout()` / `ExtendedRtsOdometrySmoother.smoothSamples()` executes,
• *Then* `refLat`/`refLon` is anchored to the first valid GNSS fix, no `updateGnssPosition(0.0, 0.0)` is invoked, leading no-fix rows remain `NULL` in `WorkoutSamples.db`, and smoothed distance matches true ground track.
• *Given* a workout with mid-ride GNSS gaps (e.g. tunnel or forest canopy dropout),
• *When* `ExtendedRtsOdometrySmoother.smoothSamples()` executes,
• *Then* gap samples execute EKF prediction and wheel/yaw updates without pulling toward `(0.0, 0.0)` and backward RTS smoothly bridges the gap.
• *Given* smoothed odometry producing non-finite coordinates, impossible speeds ($> 100\text{ m/s}$), or total distance $> 1,000\text{ km}$,
• *When* `ErtsPostWorkoutRecomputer` validates the result,
• *Then* the SQLite update is aborted, original live data is preserved, and an error is logged.

**Invariants**: Zero Null Island $(0.0, 0.0)$ coordinates persisted to `WorkoutSamples.db` or encoded into `mapPolyline`; device-attributed columns 100% untouched; raw live data preserved if smoothing diverges; 100% test pass rate.

### REQ-FIL-020: MSL Normalization, Reference Precedence, and Elevation Hysteresis for ATT Fused Altitude [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-020`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-008`
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `AltitudeAndSlopeDevice_ATTFused.kt`, `SpeedAndLocationDevice.java`
- **Rationale**: Prevent WGS84 ellipsoid vs. MSL geoid datum tug-of-war (~47.5 m offset in Central Europe) between GPS and DEM reference sources from shifting fused altitude +11 m and inducing Kalman slope/VAM oscillations (-28% .. +13%), eliminate 5-Hz zero-hysteresis noise rectification inflating ascent/descent by ~4.5x, and decouple database column persistence from localized display names (`ATT-8081`, extending `REQ-FIL-016`).
- **Description**:
  1. *Reference Altitude Precedence & Geoid MSL Normalization (`REQ-FIL-020.1`)*:
     - In `AltitudeAndSlopeDevice_ATTFused`, when fresh orthometric MSL elevation from `AltitudeFromPositionDevice` (DEM) is available, it SHALL take strict precedence over GPS elevation as the absolute reference anchor for the Kalman filter.
     - When GPS elevation is utilized as reference anchor (e.g. DEM unavailable or stale), `AltitudeAndSlopeDevice_ATTFused` SHALL normalize ellipsoidal WGS84 altitude to orthometric Mean Sea Level (MSL) altitude via `LocationCompat.getMslAltitudeMeters(location)` when `LocationCompat.hasMslAltitude(location)` is true, preventing datum step-shifts.
  2. *Anchor-Based Elevation Hysteresis Deadband (`REQ-FIL-020.2`)*:
     - `publishAltitudeAndMetrics()` SHALL NOT accumulate raw single-step delta differences at 5 Hz directly into ascent/descent accumulators.
     - It SHALL implement an anchor-based elevation hysteresis deadband ($1.5\text{ m} \le \text{threshold} \le 2.0\text{ m}$, default $2.0\text{ m}$): ascent SHALL only accumulate when smoothed altitude rises $\ge \text{threshold}$ above the lowest anchor, and descent SHALL only accumulate when smoothed altitude drops $\ge \text{threshold}$ below the highest anchor, rejecting barometric micro-ripples and sensor noise.
  3. *Locale-Invariant Technical DB Identifier (`REQ-FIL-020.3`)*:
     - `AltitudeAndSlopeDevice_ATTFused.getName()` SHALL return the canonical, locale-invariant technical identifier `att_fused_altitude_slope` for SQLite column and device table persistence.
     - User-facing UI screens, dialogs, and settings SHALL continue to display the localized name via `DevicesDatabaseManager` and resource string `R.string.devices_altitude_slope_ATT_fused` across all 9 supported locales.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new `REQ-FIL-020` extending `REQ-FIL-016` (*Coupled Kinematic Elevation & Slope Filter Virtual Device*). Targets `AltitudeAndSlopeDevice_ATTFused.kt` and `SpeedAndLocationDevice.java`.
2. *Historical Origin & Commit Trace*: `ATT-6279` (Sprint 2026-46.6) introduced `AltitudeAndSlopeDevice_ATTFused` verifying DEM and GPS reference modes in isolation with synthetic zero-geoid coordinates.
3. *Root Reason for Existing Formulation*: Testing separate reference sources in artificial planar environments did not expose real-world $N \approx +47.5\text{ m}$ datum tug-of-war when both sensors are active, nor the rectification of 5-Hz barometric sensor noise into phantom ascent.
4. *Preservation of Core Invariants*: Standstill clamping ($v < 0.3\text{ m/s}$), 2-State / 3-State EKF observability switching, column whitelist invariants, and localized UI display in `DevicesDatabaseManager` remain 100% preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `AltitudeAndSlopeDevice_ATTFused` active with both DEM (MSL, 500.0 m) and GPS (WGS84, 547.5 m, $N = 47.5\text{ m}$) enabled,
• *When* reference altitude updates are processed,
• *Then* DEM takes precedence, no alternating ±48 m innovation kicks occur, and fused elevation converges to 500.0 m MSL without slope oscillations.
• *Given* stationary or flat riding with ±0.3 m barometric pressure noise at 5 Hz,
• *When* `publishAltitudeAndMetrics()` accumulates ascent and descent,
• *Then* 0.0 m phantom ascent and 0.0 m phantom descent are accumulated over 60 seconds.
• *Given* real terrain climbing with elevation rising from 500.0 m to 525.0 m,
• *When* climbing progression exceeds the 2.0 m hysteresis threshold,
• *Then* cumulative ascent accurately records 25.0 m climbing.
• *Given* a workout recorded in German, French, or Japanese locale,
• *When* `WorkoutSamples.db` records device columns for ATT Fused altitude and slope,
• *Then* the column names use the canonical technical identifier `att_fused_altitude_slope` consistently regardless of system locale.

**Invariants**: Standstill clamping produces 0.0 m drift during pauses; localized display names in `DevicesDatabaseManager` preserved across all 9 UI languages; zero regression in 2-State / 3-State EKF switching; 100% test pass rate.

### REQ-TRK-078: Mid-Workout Crash Recovery Accumulator Preservation and Baseline Seeding [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-TRK-078`
- **System Requirement(s)**: `SYSREQ-TRK-013`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `TrackerService.java`, `WorkoutRepository.kt`, `BANALService.java`, `MyAccumulatorSensor.java`, `TrackerServiceResumeTest.kt`
- **Rationale**: Prevent mid-workout process recreation (`StartType.RESUME_SERVICE_RECREATION` and `StartType.RESUME_BY_USER`) from resetting session accumulators (`TIME_TOTAL`, `TIME_ACTIVE`, `DISTANCE_m`, `CALORIES`, `LAP_NR`, `ASCENT`, `DESCENT`, `TIME_LAP`, `DISTANCE_m_LAP`), which causes data loss in summaries, exports (`.fit`, `.tcx`, `.gpx`), and fold-back elevation/telemetry artifacts in Aftermath (`ATT-7875`, refining `REQ-TRK-026` and `REQ-TRK-031`).
- **Description**:
  1. *Omission of Reset Accumulators Intent on Resume (`REQ-TRK-078.1`)*:
     - `TrackerService.mBanalConnection.onServiceConnected()` SHALL NOT broadcast `BANALService.RESET_ACCUMULATORS_INTENT` when resuming tracking (`mResumeTrackingWhenConnectedToBanalService` or `mResumeFromPausedWhenConnectedToBanalService`).
     - `BANALService.RESET_ACCUMULATORS_INTENT` SHALL strictly be reserved for fresh workout starts (`StartType.START_NORMAL` in `TrainingApplication.startTracking()`).
  2. *Extended Resumed Workout State Rehydration (`REQ-TRK-078.2`)*:
     - `ResumedWorkoutState` SHALL encapsulate `ascent: Double`, `descent: Double`, `timeLap_s: Int`, and `distanceLap_m: Double` alongside `baseFileName`, `workoutId`, `timeTotal_s`, `timeActive_s`, `calories`, `lapNr`, and `distanceTotal_m`.
     - `WorkoutRepository.getResumedWorkoutState(workoutId)` SHALL query `ASCENDING` and `DESCENDING` from `WorkoutSummaries.db`.
     - For active lap metrics: when `lapNr > 1`, `timeLap_s = timeActive_s - sum(completedLapTime)` and `distanceLap_m = distanceTotal_m - sum(completedLapDistance)` derived from `LapsDatabaseManager.getLaps(workoutId)`; when `lapNr == 1`, `timeLap_s = timeActive_s` and `distanceLap_m = distanceTotal_m`.
  3. *Full Sensor Baseline Seeding on Resume (`REQ-TRK-078.3`)*:
     - In `TrackerService.applyResumedState(@NonNull ResumedWorkoutState state)`, `TrackerService` SHALL invoke `BANALService.setInitialSensorValue` for `SensorType.ASCENT`, `SensorType.DESCENT`, `SensorType.TIME_LAP`, and `SensorType.DISTANCE_m_LAP` in addition to `TIME_TOTAL`, `TIME_ACTIVE`, `CALORIES`, `LAP_NR`, and `DISTANCE_m`.
  4. *Late-Binding Sensor Initial Value Inheritance (`REQ-TRK-078.4`)*:
     - `MyAccumulatorSensor` constructor SHALL query `mMySensorManager.getInitialValue(sensorType)` and seed `mInitialValue` when an initial value has been registered in `MySensorManager`, ensuring sensors connecting after service restart inherit the pre-crash baseline rather than defaulting to zero.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines `REQ-TRK-026` (`TST-TRK-018`) and complements `REQ-TRK-031` (`ATT-3987`, *Resumed LiveWorkoutSession Rehydration*). Targets `TrackerService.java`, `WorkoutRepository.kt`, `BANALService.java`, `MyAccumulatorSensor.java`, and `TrackerServiceResumeTest.kt`.
2. *Historical Origin & Commit Trace*: `845818c2cfe0` (Aug 2019) introduced `RESET_ACCUMULATORS_INTENT` unconditionally in `onServiceConnected()`. `ATT-3980` (`f4650d74e8b4`) ordered table name initialization in `recreateValuesWhenResuming()` but retained the unconditional reset broadcast.
3. *Root Reason for Existing Formulation*: In legacy code, `TrackerService` lacked distinct state tracking between fresh workout initialization and sticky process recreation; the reset intent was broadcast to ensure sensors did not carry over stale state from previously stopped workouts in the same process.
4. *Preservation of Core Invariants*: Fresh workout start resets via `TrainingApplication.startTracking()` remain 100% untouched. Backward compatibility of `ResumedWorkoutState` constructors is preserved. The `mTableInitializationFuture` barrier (`REQ-TRK-026.3`) and single-thread DB execution contracts remain strictly intact.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an active workout with persisted `timeTotal_s = 643`, `timeActive_s = 643`, `distanceTotal_m = 1098.8`, `ascent = 21.0`, `descent = 1.7`, `lapNr = 1`,
• *When* `TrackerService` restarts via `StartType.RESUME_SERVICE_RECREATION` and binds to `BANALService`,
• *Then* `RESET_ACCUMULATORS_INTENT` is not broadcast, all 9 accumulators are restored with pre-crash initial values, and subsequent samples proceed monotonically without resetting to 0.
• *Given* an active workout on `lapNr = 2` with lap 1 having `time = 300 s` and `distance = 500 m`,
• *When* `TrackerService` recovers from crash,
• *Then* `TIME_LAP` is initialized to `timeActive_s - 300` and `DISTANCE_m_LAP` is initialized to `distanceTotal_m - 500`.
• *Given* a new accumulator sensor instantiated after resume has executed,
• *When* constructed with a sensor type registered in `MySensorManager`,
• *Then* its initial value reflects the restored baseline rather than zero.

**Invariants**: Monotonic non-decreasing accumulator progression across service recreation boundaries; `START_NORMAL` fresh workout start behavior and resets remain strictly unchanged; 100% clean-room test pass rate.

### REQ-TRK-079: Application-Scoped DataStore Lifecycle and Offscreen Cockpit Map Disposal [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-TRK-079`
- **System Requirement(s)**: `SYSREQ-TRK-005`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `TuningPreferencesDataStore.kt`, `TrackingTabsScreen.kt`, `TrackingViewModel.kt`, `SensorGridScreen.kt`
- **Rationale**: Prevent fatal 512 MB OutOfMemoryError heap exhaustion, native JNI map crashes, GC stalls, and background CPU usage process kills during active workouts by enforcing application-scoped singleton DataStore lifecycle, bounding HorizontalPager offscreen composition, and gating live UI map telemetry on `Lifecycle.State.STARTED` (ATT-7874, extending `REQ-SET-073` and `REQ-MAP-051`).
- **Description**:
  1. *Application-Scoped TuningPreferencesDataStore Singleton Lifecycle (`REQ-TRK-079.1`)*:
     - `TuningPreferencesDataStore` primary constructor SHALL be scoped to internal / `@VisibleForTesting`, and production callers SHALL exclusively obtain instances via `TuningPreferencesDataStore.getInstance(context)`.
     - `getInstance(context)` SHALL normalize any supplied `Context` to `context.applicationContext`, preventing retention of `Activity`, `View`, or Compose hierarchies.
     - `TuningPreferencesDataStore` internal startup maintenance (such as legacy map camera preference purging) SHALL run within `appScope` rather than spawning independent unmanaged `CoroutineScope(Dispatchers.IO)` workers.
     - All 19 existing production call sites SHALL be migrated to `TuningPreferencesDataStore.getInstance(context.applicationContext)`.
  2. *Bounded Viewport Composition & Inactive Tab Map Disposal (`REQ-TRK-079.2`)*:
     - `TrackingTabsScreen` `HorizontalPager` SHALL NOT set `beyondViewportPageCount = trackingViews.size + 1`. It SHALL set `beyondViewportPageCount = 0` (or default bounded window), ensuring offscreen Cockpit tabs are not actively composed.
     - When a Cockpit tab containing `TrackingMapContainer` is not the active visible page (`!isTabActive`), the underlying `GoogleMap` composable and view hierarchy SHALL be disposed, freeing native map renderer resources and bitmap textures.
  3. *Lifecycle-Gated Cockpit Telemetry Collection (`REQ-TRK-079.3`)*:
     - In `TrackingViewModel`, live 1-Hz map telemetry and polyline state pipelines (`observeMapState`) and Compose collectors (`collectAsStateWithLifecycle`) SHALL gate emission on `Lifecycle.State.STARTED`.
     - When the athlete turns off the screen or moves the app to the background (`STOPPED`), UI map and polyline emissions SHALL pause completely, while `TrackerService` 1-Hz GPS tracking and SQLite database recording continue without interruption.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new requirement `REQ-TRK-079`, extending `REQ-SET-073` (*Advanced Tuning Preferences*) and `REQ-MAP-051` (*Map Segment Layer Isolation*). Targets `TuningPreferencesDataStore.kt`, `TrackingTabsScreen.kt`, `TrackingViewModel.kt`, `SensorGridScreen.kt`, and `ATrainingTrackerMap.kt`.
2. *Historical Origin & Commit Trace*: `ATT-2945` (`commit f3ff8577`) introduced `beyondViewportPageCount = trackingViews.size + 1` in `TrackingTabsScreen` to eliminate tab switching latency when athletes swipe between Cockpit tabs during tracking.
3. *Root Reason for Existing Formulation*: At the time, Cockpit tabs only hosted lightweight View/Compose text metric tiles; multi-tab Google Map composition and 1-Hz `observeMapState` coroutine pipelines were not present.
4. *Preservation of Core Invariants*: Tab swiping responsiveness for sensor metric grids is preserved while heavy native `GoogleMap` composition is deferred on inactive tabs; `TrackerService` 1-Hz background GPS tracking and SQLite database recording remain 100% independent and unaffected.

**Acceptance Criteria (Given-When-Then)**:
• *Given* repeated navigation across Cockpit tabs, Aftermath screens, Elevation Profiles, and Settings,
• *When* `TuningPreferencesDataStore` is queried,
• *Then* exactly one application-scoped instance exists and zero `Activity` contexts or orphaned coroutine scopes are retained.
• *Given* an active workout with multiple Cockpit tabs including map views,
• *When* the athlete is viewing a non-map tab or the device screen is turned off (`STOPPED`),
• *Then* offscreen `GoogleMap` composables are disposed and `TrackingViewModel.observeMapState()` pauses live polyline/marker emissions.
• *Given* an active workout with screen turned off,
• *When* `TrackerService` runs in the foreground service,
• *Then* 1-Hz workout sample recording to `WorkoutSamples.db` continues uninterrupted with zero data loss.

**Invariants**: `TrackerService` 1-Hz background recording 100% unaffected; immediate persistence of tuning preferences preserved; zero leak of `Activity` references; 100% clean-room test pass rate.

### REQ-TRK-080: Mid-Workout Process Restart Cockpit Telemetry, Live Map Track & Sparkline Rehydration [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-TRK-080`
- **System Requirement(s)**: `SYSREQ-TRK-013`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `BANALServiceRepository.kt`, `LiveSparklineBuffer.kt`, `WorkoutSamplesDatabaseManager.java`, `WorkoutRepository.kt`
- **Rationale**: When `aTrainingTracker` recovers from background process termination (`StartType.RESUME_SERVICE_RECREATION`) or when UI reconnects mid-workout, accumulator recovery (REQ-TRK-078) restores service scalar state, but `BANALServiceRepository` initializes empty `_currentTrack`, `_currentPathPoints`, and `sparklineBuffers`. Rehydrating telemetry asynchronously from `WorkoutSamples.db` ensures athletes immediately see their full pre-crash GPS route, elevation profile, and sparkline trends without UI stutter or data resets (ATT-7877, extending REQ-TRK-059 and REQ-TRK-042).
- **Description**:
  1. *Asynchronous Rehydration Dispatch & State Gating (`REQ-TRK-080.1`)*:
     - When `BANALServiceRepository` observes `TrackingMode.TRACKING` or `TrackingMode.PAUSED` for an active workout session with a valid `baseFileName` / `workoutId` (via `WorkoutRepository.getResumedWorkoutState()` or `TrainingApplication.getActiveWorkoutID()`) while `_currentTrack.value.isEmpty()`:
     - `BANALServiceRepository` SHALL dispatch an asynchronous rehydration task on `Dispatchers.IO` to load persisted coordinates and numeric sensor histories from `WorkoutSamples.db`.
     - Rehydration SHALL NOT execute during fresh workout starts (`StartType.START_NORMAL`), preserving clean initial states.
     - Telemetry emission to the UI layer SHALL preserve `Lifecycle.State.STARTED` gating per `REQ-TRK-079.3`.
  2. *Live Map Track & PathPoint Rehydration (`REQ-TRK-080.2`)*:
     - Persisted GPS samples (`LATITUDE`, `LONGITUDE`, `DISTANCE_m`, and `ALTITUDE`) ordered chronologically by `TIME` SHALL be retrieved from `WorkoutSamples.db` and converted into `List<LatLng>` and `List<PathPoint>`.
     - `_currentTrack` and `_currentPathPoints` SHALL be atomically populated using `SnapshotChunkedList.from()`, preserving chunked memory bounds and immutability.
     - Any live GPS location updates received concurrently while the asynchronous query is executing SHALL be merged monotonically at the tail via `ElevationProfilePathSanitizer.mergeRehydratedPathPoints` (and live 1-Hz appends gated via `appendMonotonicLivePathPoint`), eliminating duplicate overlapping elevation curves and backward distance regressions (`ATT-9816`).
  3. *LiveSparklineBuffer Horizon Historical Backfill (`REQ-TRK-080.3`)*:
     - For registered `sparklineBuffers`, `LiveSparklineBuffer` SHALL support `backfillHistoricalSamples(samples: List<Float>)` protected by thread-safe synchronization (`synchronized(lock)`).
     - Query results for the corresponding numeric sensor column (`HR`, `SPEED_mps`, `POWER_W`, `CADENCE`, `ALTITUDE`) across the past `horizonSeconds` window SHALL populate the buffer up to its configured `maxCapacity`.
     - Live samples appended via `updateSparklineBuffers()` concurrently with the asynchronous fetch SHALL be preserved monotonically without buffer overrun or corruption.
  4. *Localization Neutrality & System Invariants (`REQ-TRK-080.4`)*:
     - Rehydration operates exclusively within the data and repository layer; zero new UI string resources or layout changes are required across all 9 supported locales.
     - Query execution MUST NOT block the Android main thread. Total in-memory allocations MUST remain bounded via `SnapshotChunkedList` and `LiveSparklineBuffer` capacity limits.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new requirement `REQ-TRK-080`, extending `REQ-TRK-059` (*Live Sparklines*), `REQ-TRK-042` (*Snapshot Chunked Track*), and `REQ-TRK-078` (*Crash Recovery Accumulators*). Targets `BANALServiceRepository.kt`, `LiveSparklineBuffer.kt`, and `WorkoutSamplesDatabaseManager.java`.
2. *Historical Origin & Commit Trace*: `ATT-6710` introduced in-memory `LiveSparklineBuffer` for 1-Hz streaming; `REQ-TRK-042` introduced `SnapshotChunkedList` for live breadcrumbs. Both assumed a continuous lifecycle from workout start to stop.
3. *Root Reason for Existing Formulation*: Buffers were created empty at component construction because tracking was originally assumed to run within an uninterrupted process lifecycle.
4. *Preservation of Core Invariants*: Streaming 1-Hz updates, `SnapshotChunkedList` memory bounding, `ATT-7874` offscreen map disposal, and `ATT-7875` accumulator preservation remain 100% intact.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an active workout with 15 minutes of persisted 1-Hz telemetry in `WorkoutSamples.db` and configured Cockpit sparkline fields,
• *When* the app recovers from background process termination (`RESUME_SERVICE_RECREATION`) or UI reconnection,
• *Then* `_currentTrack`, `_currentPathPoints`, and registered `sparklineBuffers` backfill from `WorkoutSamples.db` on `Dispatchers.IO`, restoring the map route and 15-minute telemetry trend immediately.
• *Given* an ongoing rehydration task on `Dispatchers.IO`,
• *When* new 1-Hz GPS or sensor ticks arrive from `BANALService`,
• *Then* incoming samples are merged monotonically after the historical baseline with zero dropped ticks and zero race conditions.
• *Given* a new workout initialized via `StartType.START_NORMAL`,
• *When* `BANALServiceRepository` starts,
• *Then* rehydration is skipped and track collections remain empty.

**Invariants**: Zero main-thread blocking (`Dispatchers.IO`); strictly bounded memory footprint via `SnapshotChunkedList` and `LiveSparklineBuffer`; monotonic timestamp ordering; clean-room test pass rate.

### REQ-TRK-081: Per-Tile Cockpit Sparkline Graph Color Persistence and Minimalist Color Editor UI [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-TRK-081`
- **System Requirement(s)**: `SYSREQ-TRK-006`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `TrackingViewsDatabaseManager.java`, `TrackingViewsRepository.kt`, `SensorFieldState.kt`, `SensorFieldView.kt`, `EditSensorFieldDialog.kt`, `EditSensorFieldViewModel.kt`, `TelemetryGraphColorPreferences.kt`
- **Rationale**: Cockpit sparkline tiles allow configurable time horizons, but lack persistent graph colors and default to theme or zone colors. Providing per-tile color override options from the centralized 8-color telemetry palette, Theme Default, and Dynamic Zone (for HR, Power, and HRV DFA α1), paired with a compact 2-segment scope toggle ("This tile" vs "All <Metric>") and SQLite schema v22 persistence, enables customized live data differentiation while preserving global preference coherence and legacy backup backward compatibility (ATT-7760, Parent Epic ATT-5908, refining `REQ-TRK-059` and `REQ-UI-530`).
- **Description**:
  1. *Database Schema v22 Persistence & Migration (`REQ-TRK-081.1`)*:
     - SQLite `DB_VERSION` in `TrackingViewsDatabaseManager.java` SHALL increment to 22.
     - `ROWS_TABLE` SHALL add column `GraphColor text DEFAULT 'GLOBAL_DEFAULT'`.
     - `onUpgrade` for version 22 SHALL execute `ALTER TABLE LayoutRowsTable ADD COLUMN GraphColor text DEFAULT 'GLOBAL_DEFAULT'`, preserving all existing cockpit tile layouts without data loss.
     - Backup/restore (.attbackup JSON serialization and deserialization) SHALL include `graphColor`. Missing or null `graphColor` keys during import SHALL default safely to `"GLOBAL_DEFAULT"`.
  2. *Color Mode Model & Repository/State Threading (`REQ-TRK-081.2`)*:
     - The system SHALL support the following graph color tokens: `"GLOBAL_DEFAULT"`, `"THEME_DEFAULT"`, `"DYNAMIC_ZONE"`, and the 8 fixed telemetry palette color tokens (`"CRIMSON"`, `"VIOLET"`, `"EMERALD"`, `"AMBER"`, `"TEAL"`, `"MAGENTA"`, `"CYAN"`, `"CORAL"`).
     - `SensorFieldConfig` and `SensorFieldState` SHALL include `val graphColor: String = "GLOBAL_DEFAULT"`.
     - `TrackingViewsRepository` SHALL query and persist `graphColor` across insert, update, and fetch operations.
     - In `SensorFieldView.kt`, live sparkline stroke color SHALL resolve deterministically:
       • `"DYNAMIC_ZONE"`: resolves to `fieldState.zoneColor` when zone color is active (`zoneColor != Color.Transparent`), falling back to `MaterialTheme.colorScheme.primary`.
       • `"THEME_DEFAULT"`: resolves to `MaterialTheme.colorScheme.primary`.
       • `"GLOBAL_DEFAULT"`: resolves via `TelemetryGraphColorPreferences.getGraphColor(context, sensorType).resolveColor(colorScheme, isDarkTheme)`.
       • Explicit palette name: resolves via `TelemetryGraphColor.valueOf(graphColor).resolveColor(colorScheme, isDarkTheme)`.
  3. *Minimalist Color Editor UI & Scope Toggle (`REQ-TRK-081.3`)*:
     - When `isGraphSupported` and `showGraph` are true in `EditSensorFieldDialog.kt`, a minimalist color editor section SHALL be rendered directly below the time-horizon slider.
     - The editor SHALL display a compact row containing circular swatches for the 8 fixed palette colors, a chip for `Theme Default`, and a chip for `Dynamic Zone` (gated strictly to `SensorType.HR`, `SensorType.POWER` family, and `SensorType.HRV_DFA_A1`).
     - Below the swatches, a compact 2-segment scope toggle SHALL offer:
       • `This tile`: applies color selection strictly to the current tile's local `graphColor`.
       • `All <Metric>`: applies color selection globally to `TelemetryGraphColorPreferences.setGraphColor(context, sensorType, color)` and sets the current tile's `graphColor` to `"GLOBAL_DEFAULT"`.
  4. *9-Language Localization Parity (`REQ-TRK-081.4`)*:
     - All user-facing strings for the scope toggle (`cockpit_graph_color_this_tile`, `cockpit_graph_color_all_metric`), chips (`cockpit_graph_color_theme_default`, `cockpit_graph_color_dynamic_zone`), and section header (`cockpit_graph_color_title`) SHALL maintain 100% translation parity across all 9 supported locales: `values/` (EN), `values-de/` (DE), `values-es/` (ES), `values-fr/` (FR), `values-it/` (IT), `values-ja/` (JA), `values-nl/` (NL), `values-pl/` (PL), and `values-pt/` (PT), verified by `TranslationParityTest`.
  5. *Visual Compose Screenshot Verification (`REQ-TRK-081.5`)*:
     - Per Rule 8.5, visual self-inspection SHALL be conducted via a Robolectric Compose screenshot test generating `docs/engineering/walkthroughs/img/ATT-7760_color_picker.png` verifying the 4-point visual checklist (orientation & geometry, color mapping & M3 artifacts, typography & wrapping, touch ergonomics).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new requirement `REQ-TRK-081`, refining `REQ-TRK-059` (*Configurable Live Sparkline Graph Cockpit Tiles*) and integrating with `REQ-UI-530` (*Centralized Telemetry Color Palette*). Targets `TrackingViewsDatabaseManager.java`, `TrackingViewsRepository.kt`, `SensorFieldState.kt`, `SensorFieldView.kt`, `EditSensorFieldDialog.kt`, `EditSensorFieldViewModel.kt`, and `TelemetryGraphColorPreferences.kt`.
2. *Historical Origin & Commit Trace*: Sprint 2026-44.1 via `ATT-1294` added `ShowGraph` and `GraphHorizonS` to SQLite v19. `SensorFieldView.kt` lines 461-465 hardcoded sparkline colors to `zoneColor` or `MaterialTheme.colorScheme.primary`. Sprint 2026-46.7 via `ATT-7759` introduced `TelemetryGraphColorPreferences` and the 8-color palette.
3. *Root Reason for Existing Formulation*: During initial sparkline MVP (`ATT-1294`), color selection was omitted to minimize dialog complexity and database migrations.
4. *Preservation of Core Invariants*: Existing database rows and backups default to `GLOBAL_DEFAULT`, preserving current visual behavior without data loss or layout resets; non-graph tiles and unsupported sensor types remain completely unaffected; 100% 9-language translation parity preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete edits a Power tile with `showGraph` enabled and scope set to `This tile`,
• *When* they select Cyan and save,
• *Then* only that tile persists `GRAPH_COLOR = CYAN`, while other Power tiles and Workout Detail charts remain unchanged.
• *Given* an athlete edits a Heart Rate tile and switches scope to `All HR`,
• *When* they select Violet and save,
• *Then* `TelemetryGraphColorPreferences` for Heart Rate is updated to Violet, updating Workout Detail and all Heart Rate tiles set to `GLOBAL_DEFAULT`.
• *Given* `EditSensorFieldDialog` is open with `showGraph = true`,
• *When* the selected sensor is `HR`, `POWER`, or `HRV_DFA_A1`,
• *Then* the `Dynamic Zone` chip is visible; for other sensors (Speed, Cadence, Altitude), `Dynamic Zone` is hidden.
• *Given* an existing database (v21) or legacy `.attbackup` without `GRAPH_COLOR`,
• *When* upgraded to v22 or restored,
• *Then* all existing graph tiles default cleanly to `GLOBAL_DEFAULT` without crashing or resetting layouts.

**Invariants**: SQLite schema backward compatibility guaranteed; legacy backup JSON imports default cleanly; zero Compose snapshot state writes during composition; 100% 9-language localization parity; clean-room test pass rate.

### REQ-TRK-082: Decoupled Multi-Color Dynamic Zone Sparkline Rendering for HR, Power, HRV DFA α1, and W'bal [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-TRK-082`
- **System Requirement(s)**: `SYSREQ-TRK-006`, `SYSREQ-TRK-012`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `Color.kt`, `SensorSparklineView.kt`, `SensorFieldView.kt`, `SensorFieldState.kt`, `TrackingViewModel.kt`, `TrackingSparklineResolver.kt`, `EditSensorFieldViewModel.kt`, `EditSensorFieldDialog.kt`
- **Rationale**: In `ATT-7760` (`REQ-TRK-081.2`), `resolveSparklineLineColor` retained a legacy `showTextColor` fallback when `sensorType == null`, callers (`SensorFieldView.kt`, `EditSensorFieldDialog.kt`) still passed `showTextColor`, and `"DYNAMIC_ZONE"` painted the entire sparkline with a single instantaneous `fieldState.zoneColor`. Fully decoupling sparkline color resolution from `zoneDisplayOptions.showTextColor` and mapping athlete zone thresholds onto `Brush.verticalGradient` stops lets athletes keep crisp high-contrast numbers while inspecting historical multi-zone transitions across HR, Power, HRV DFA α1, and W'bal (`SensorType.W_PRIME_BAL` with fixed `0–100%` Y-axis bounds `[0..totalWPrimeKj]` per `ATT-9726`) with zero extra `List<Float>` ring-buffer allocations (ATT-7761, ATT-8436, ATT-9726, Parent Epic ATT-5908, refining `REQ-TRK-081` and `REQ-TRK-059`).
- **Description**:
  1. *Complete Decoupling from `showTextColor` (`REQ-TRK-082.1`)*:
     - `resolveSparklineLineColor` in `SensorSparklineView.kt` SHALL NOT read, accept, or depend on `zoneDisplayOptions.showTextColor` across any color resolution branch (including `"GLOBAL_DEFAULT"` when `sensorType == null`, `"THEME_DEFAULT"`, `"DYNAMIC_ZONE"`, and explicit palette tokens); callers in `SensorFieldView.kt` and `EditSensorFieldDialog.kt` SHALL NOT pass `showTextColor` to sparkline color resolution.
     - Numeric tile text coloring in `SensorFieldView.kt` SHALL remain governed exclusively by `fieldState.zoneDisplayOptions.showTextColor`, independent of `fieldState.graphColor`.
  2. *Multi-Color Historical `Brush.verticalGradient` Zone Curve & Terminal Dot (`REQ-TRK-082.2`)*:
     - `SensorFieldState` SHALL carry an optional sparkline zone threshold specification (`sparklineZoneThresholds`) and optional fixed Y-axis bounds (`sparklineYAxisMin`, `sparklineYAxisMax`) derived from `TrackingViewModel` / `TrackingSparklineResolver` without modifying `List<Float>` sample ring buffers or allocating per-sample colors during 1 Hz updates.
     - When `graphColor == "DYNAMIC_ZONE"` and valid zone threshold stops are available, `SensorSparklineView.kt` SHALL render both the stroke path and subtle gradient fill via `Brush.verticalGradient` using monotonically non-decreasing normalized color stops in `[0f, 1f]` mapped onto the effective Y-axis range (`[yAxisMin, yAxisMax]` when explicit valid bounds are provided, otherwise `[minVal, maxVal]`) within `[verticalPaddingPx, height - verticalPaddingPx]` (`maxVal -> 0f` top, `minVal -> 1f` bottom for standard metrics), and SHALL render the terminal dot in the zone color corresponding to the latest sample (`samples.last()`).
     - `EditSensorFieldDialog.kt` / `EditSensorFieldViewModel.kt` SHALL expose `"DYNAMIC_ZONE"` for `HR`, `POWER` family, `HRV_DFA_A1`, and `W_PRIME_BAL` (`isDynamicZoneSupported`), and SHALL provide representative 5/7/3-zone stops via `resolvePreviewSparklineZoneThresholds` to its `SensorSparklineView` preview whenever `uiState.graphColor == "DYNAMIC_ZONE"`.
     - Zone threshold mappings MUST cover:
       • **Heart Rate (`SensorType.HR`)**: 4 cutoffs (`HR_RUN` / `HR_BIKE`) mapping ascending values across `TTColor.Zone1`..`TTColor.Zone5`.
       • **Power (`SensorType.POWER` family, excluding `POWER_TO_WEIGHT`)**: 6 cutoffs (`PWR_BIKE`) mapping ascending values across `TTColor.Zone1`..`TTColor.Zone7`. `SensorType.POWER_TO_WEIGHT` (W/kg) MUST be guarded against raw Watt cutoffs and MUST NOT receive `PWR_BIKE` gradient stops.
       • **HRV DFA α1 (`SensorType.HRV_DFA_A1`)**: inverted polarity and inverted Y-axis where higher aerobic values (`alpha1 > t1`) map to `TTColor.Zone2` (green, bottom / `stop = 1f`) and lower anaerobic values (`alpha1 < t2`) map to `TTColor.Zone4` (red, top / `stop = 0f`), with `t2 <= alpha1 <= t1` mapping to `TTColor.Zone3` (orange, middle); `SensorSparklineView.kt` SHALL invert the canvas Y-axis coordinate mapping (`currentY = verticalPaddingPx + ((value - minVal) / range) * usableHeight`) whenever `sensorType == SensorType.HRV_DFA_A1` or `thresholds.invertedPolarity == true` across both dynamic-zone and fixed-color modes, ensuring that the sparkline curve and fill rise upward into red under strain and fall downward into green during recovery (`ATT-8436`); zone coloring MUST be suppressed (falling back to solid `lineColor`) when `hrvSignalQualityStatus` is `SMOOTHED_STREAM` or `QUANTIZED_SYNTHETIC` (consistent with `HrvZoneIndicator`).
       • **W' Balance (`SensorType.W_PRIME_BAL`, `ATT-9726`)**: 4 ascending cutoffs `listOf(0.10f, 0.25f, 0.50f, 0.80f) * totalWPrimeKj` mapping ascending kJ values across `listOf(TTColor.Zone5, TTColor.Zone4, TTColor.Zone3, TTColor.Zone2, TTColor.Zone1)` with `invertedPolarity = false` (100% full tank at top in Lime, 0% empty tank at bottom in Violet) and `useThemeStrokeContrast = true` (`TTColor.Zone1StrokeLight..Zone5StrokeDark` for Light/Dark/AMOLED contrast). Live `W_PRIME_BAL` sparklines SHALL pass fixed Y-axis bounds `yAxisMin = 0f, yAxisMax = totalWPrimeKj` (guarded against `totalWPrimeKj <= 0` or non-finite, and omitted on synthetic `DEFAULT_PREVIEW_SPARKLINE_SAMPLES` standby placeholders) so remaining tank height matches actual `0%–100%` fill level across both `"DYNAMIC_ZONE"` and fixed-color modes.
  3. *Dark/AMOLED Zone 7 Contrast & Graceful Edge-Case Fallbacks (`REQ-TRK-082.3`)*:
     - When `TTColor.Zone7` (`#000000`) appears on a dark or AMOLED surface (`TelemetryGraphColor.isDarkSurface(colorScheme) == true`), `SensorSparklineView.kt` MUST substitute a high-contrast dark-surface zone color (e.g., `colorScheme.onSurface`) so Zone 7 segments and terminal dots remain legible; when `useThemeStrokeContrast == true`, `Zone1..Zone5` MUST map via `TTColor.resolveZoneStrokeContrast` (`Zone1StrokeLight..Zone5StrokeDark`).
     - `SensorSparklineView.kt` MUST fall back gracefully to solid `lineColor` (zero divide-by-zero or invalid gradient stop errors) whenever `samples.size == 1`, `range == 0f` (`minVal == maxVal`), `isPlaceholder == true`, invalid/non-positive explicit Y bounds, or zone threshold stops are null/empty.
  4. *Visual Compose Screenshot Verification (`REQ-TRK-082.4`, Rule 8.5)*:
     - Robolectric Compose screenshot tests and live `emulator-5554` verification SHALL capture `docs/engineering/walkthroughs/img/ATT-7761_dynamic_zone_sparkline.png`, `docs/engineering/walkthroughs/img/ATT-9726_wprime_sparkline_preview.png`, and `docs/engineering/walkthroughs/img/ATT-9726_wprime_sparkline.png` verifying Light and Dark/AMOLED rendering across HR (5-zone), Power (7-zone including Zone 7 dark contrast), HRV DFA α1 (inverted polarity), W'bal (5-zone fixed `0–100%` Y-axis + `EditSensorFieldDialog` preview), decoupled fixed-color + `showTextColor = true`, and placeholder/flat-line fallbacks against the 4-point visual checklist.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines `REQ-TRK-081` (`REQ-TRK-081.2`) and `REQ-TRK-059` in `docs/requirements/req_tracking_cockpit.md` (`5854-5908`). Targets `Color.kt`, `SensorSparklineView.kt`, `SensorFieldView.kt`, `SensorFieldState.kt`, `TrackingViewModel.kt`, `TrackingSparklineResolver.kt`, `EditSensorFieldViewModel.kt`, and `EditSensorFieldDialog.kt`.
2. *Historical Origin & Commit Trace*: `ATT-7760` (`65d2c2d5`, Sprint 2026-46.8), `ATT-7761`, `ATT-8436`, `ATT-9164` (`Zone1StrokeLight..Zone5StrokeDark`), and `ATT-9726`.
3. *Root Reason for Existing Formulation*: `ATT-7761` initially wired HR, Power, and HRV DFA α1 dynamic-zone sparklines with auto-scaled `[minSample..maxSample]` Y-axis; `W_PRIME_BAL` lacked `"DYNAMIC_ZONE"` support and suffered from bottom-edge auto-scale distortion at high tank levels (`86%`).
4. *Preservation of Core Invariants*: Fixed palette tokens, `THEME_DEFAULT`, `GLOBAL_DEFAULT`, SQLite v22 schema, `List<Float>` sample ring buffers, `showTextColor` numeric text coloring, and auto-scaled HR/Power/DFA behavior remain intact; `W_PRIME_BAL` adds 5-zone dynamic gradients and guarded fixed `[0..totalWPrimeKj]` Y-axis bounds.
5. *DFA Alpha 1 Y-Axis Inversion Refinement (`ATT-8436`)*: Ceremony 2 Sprint Review follow-up in Sprint `2026-11-16_02_Spät`. Inverts the spatial Y-axis and gradient stop orientation for DFA alpha 1 so that aerobic/green values sit at the bottom and anaerobic/red values sit at the top, ensuring intuitive visual strain alignment with HR and Power sparklines.
6. *W'bal 5-Zone & Fixed 0–100% Y-Axis Extension (`ATT-9726`)*: Adds `SensorType.W_PRIME_BAL` 5-zone thresholds (`10/25/50/80%` * `totalWPrimeKj`, `Zone5..Zone1`, `invertedPolarity = false`, `useThemeStrokeContrast = true`), fixed `[0..totalWPrimeKj]` Y-axis bounds, and `EditSensorFieldDialog` `"DYNAMIC_ZONE"` selection & preview.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an HR tile with `showTextColor = true` and `graphColor` set to a fixed palette color (e.g., `CRIMSON` or `VIOLET`) or `GLOBAL_DEFAULT` (even when `sensorType == null`),
• *When* the athlete enters Zone 4,
• *Then* the numeric value tints to Zone 4 color while the sparkline stroke, fill, and terminal dot remain in the configured sparkline color without reading `showTextColor`.
• *Given* an HR (4 cutoffs -> Z1..5), Power (6 cutoffs -> Z1..7, excluding `POWER_TO_WEIGHT`), HRV DFA α1 (`t1`, `t2` inverted polarity; not `SMOOTHED_STREAM`/`QUANTIZED_SYNTHETIC`), or W'bal (`10/25/50/80%` of `totalWPrimeKj`, `Zone5..Zone1`, `invertedPolarity = false`) tile with `graphColor = "DYNAMIC_ZONE"` and `showTextColor = false`,
• *When* sparkline samples span multiple zones,
• *Then* the stroke and fill render historical multi-colored `Brush.verticalGradient` segments aligned with the athlete's thresholds, the terminal dot matches the latest sample's zone (with dark/AMOLED contrast fallback for `Zone7` and `Zone1StrokeLight..Zone5StrokeDark` for `W_PRIME_BAL`), and the numeric value remains standard `onSurface`.
• *Given* a `W_PRIME_BAL` tile with `W' = 20.0 kJ` and samples between `17.2 kJ (86%)` and `19.0 kJ (95%)`,
• *When* `SensorSparklineView` renders with fixed Y-axis bounds `[0f, 20f]`,
• *Then* the trace plots in the upper `~86%–95%` band rather than touching the bottom edge (`invertYAxis == false`), and `EditSensorFieldDialog` offers `"DYNAMIC_ZONE"` with a 5-zone preview.
• *Given* a `DYNAMIC_ZONE` sparkline with `isPlaceholder = true`, `samples.size == 1`, `minVal == maxVal` (without fixed bounds), `totalWPrimeKj <= 0`, `POWER_TO_WEIGHT`, or `hrvSignalQualityStatus` in `{SMOOTHED_STREAM, QUANTIZED_SYNTHETIC}`,
• *When* rendered in `SensorSparklineView`,
• *Then* it renders cleanly without divide-by-zero or invalid gradient stops, falling back to placeholder dashed styling, auto-scaled bounds, or solid `lineColor`.

**Invariants**: Zero extra per-sample color allocations in `List<Float>` ring buffers; zero SQLite v22 schema changes; monotonically non-decreasing `Brush.verticalGradient` stops in `[0f, 1f]`; zero Compose snapshot state writes during composition; clean-room test pass rate and Rule 8.5 PNG inspection.

### REQ-TRK-102: Sensor & Filter Pipeline Hardening — Finite-Value Gate, Monotonic Filter Clock, Bounds/Key Immutability & Serialized Accumulator Ordering (`ATT-10114`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-TRK-102`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-004`, `SYSREQ-TRK-006`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `MySensor.java`, `MyAccumulatorSensor.java`, `MyFilter.kt`, `ExponentialSmoothingFilter.kt`, `AverageFilter.kt`, `MaxValueFilter.kt`, `TimedMovingAverageFilter.kt`, `NumberedMovingAverageFilter.kt`, `FilterManager.kt`, `FilterData.kt`, `SpeedAndLocationDevice.java`
- **Rationale**: The `ATT-10088` Dual-Vendor `banalservice/` code review (`ERR-01`, `ERR-02`, `ERR-03`, `ERR-05`, `CON-08`, `G-19`) identified five numerical, timing, and concurrency vulnerabilities: unguarded `NaN`/`±Infinity` inputs permanently freezing `MyAccumulatorSensor` and poisoning filters/`SpeedAndLocationDevice`; wall-clock `System.currentTimeMillis()` breaking `TimedMovingAverageFilter` on NTP/NITZ jumps; unclamped `size <= 0` throwing `ArithmeticException`/`IndexOutOfBoundsException` in `NumberedMovingAverageFilter`; in-place `FilterData.filterType` mutation corrupting caller map keys; and unsynchronized `MyAccumulatorSensor` listener dispatch allowing out-of-order totals across concurrent `reset()` vs `increment()` (`ATT-10114`, Epic `ATT-166`).
- **Description**:
  1. *Central Finite-Value Gate & Auto-Pause Isolation (`REQ-TRK-102.1`)*:
     - `MySensor.newValue(T)` SHALL drop non-finite `Number` inputs (`Double`/`Float`/`Number` where `!Double.isFinite`) with a rate-limited, plain-JVM-safe warning (without altering `mValue`/`mLastUpdateTimestamp` or notifying listeners) while continuing to accept `null` (disconnect/clear semantics) and non-floating-point values.
     - `MyAccumulatorSensor` SHALL reject `null` and non-finite values at entry of `accumulate(N)`, `increment(N, boolean)`, `setInitialValue(N)`, `resetTo(N)`, and constructor `registeredInitial` seeding, and SHALL verify `diff`/`nextValue` remain finite before updating `mLastAbsoluteValue`, `mValue`, or `mInitialValue`.
     - `ExponentialSmoothingFilter`, `AverageFilter`, `MaxValueFilter`, `TimedMovingAverageFilter`, and `NumberedMovingAverageFilter` SHALL reject non-finite `Number` samples in `newValue()` (and non-finite `delta` in `shiftValues()` and non-finite `value` in `MyFilter.reseed()` / `TimedMovingAverageFilter.reseed()` before clearing history). `AverageFilter.newValue()` and `MaxValueFilter.newValue()` SHALL gate on `!TrainingApplication.isRecordingSuspended()` (covering auto-pause and manual pause).
     - `SpeedAndLocationDevice.applyFusedDistanceOverride()` SHALL evaluate `Double.isFinite(fusedDelta)` (replacing `Double.isNaN(fusedDelta)`) and sanitize non-finite `fallbackDelta` to `0.0`.
  2. *Injectable Monotonic Clock in `TimedMovingAverageFilter` (`REQ-TRK-102.2`)*:
     - `TimedMovingAverageFilter` SHALL replace `System.currentTimeMillis()` across `newValue()`, `reseed()`, and `trimValues()` with an injectable monotonic millisecond clock (`@JvmOverloads constructor(..., clockMs: () -> Long = ClockDevice::getMonotonicTimeMs)`, exposed via `protected fun nowMs(): Long`), preserving 3-arg Kotlin/Java ABI and plain-JVM fallback (`SystemClock.elapsedRealtime()` -> `System.nanoTime() / 1_000_000L`), immune to backward/forward wall-clock jumps while preserving Rule 50 post-trim `null` return (`REQ-FIL-014.2`).
  3. *`NumberedMovingAverageFilter` Size Clamping & Immutable `FilterData` Key Normalization (`REQ-TRK-102.3`)*:
     - `NumberedMovingAverageFilter` SHALL clamp `mSize = size.coerceAtLeast(1)` and `FilterManager.instantiateFilter()` SHALL sanitize non-finite or `<= 0` `filterConstant` values to `>= 1` (`MOVING_AVERAGE_NUMBER`) / `>= 1L` (`MOVING_AVERAGE_TIME`), preventing `ArithmeticException` and `IndexOutOfBoundsException`.
     - `FilterData` SHALL expose immutable `@JvmField val` fields (preserving `@JvmOverloads` constructors and `deviceId`/`hashKey` ABI) and a pure `normalized(): FilterData` method. `FilterManager.createFilter()`, `getFilteredSensorData()`, `shiftFilter()`, and `reseedFilter()` SHALL normalize via `filterData.normalized()` without mutating caller-owned instances.
  4. *Per-Sensor Serialized Listener Notification Ordering in `MyAccumulatorSensor` & Governance Parity (`REQ-TRK-102.4`)*:
     - `MyAccumulatorSensor` SHALL serialize state mutation and listener dispatch per sensor across `accumulate()`, `increment()`, `reset()`, `setInitialValue()`, and `resetTo()` using a dedicated private `mNotificationLock` with strict lock order `mNotificationLock -> this` (releasing `this` before invoking `SensorListener.newValue()`), guaranteeing exact mutation-order delivery (zero stale pre-reset totals after reset), `Thread.holdsLock(this) == false` inside callbacks (`REQ-FIL-031.2`), deadlock freedom under re-entrant reads, `<= 1,500` LoC per file, `InterfaceSignatureDriftContractTest` pass, and SWE.3 `docs/architecture/detailed_design/banal_service.md` parity (`REQ-PRO-114`).

**Acceptance Criteria (Given-When-Then)**:
• *Given* `MySensor`, `MyAccumulatorSensor`, numeric filters, or `SpeedAndLocationDevice`, *When* `NaN`/`±Infinity` arrive (or `AverageFilter`/`MaxValueFilter` receive samples during `isAutoPaused() == true`), *Then* non-finite values are rejected without freezing accumulators or poisoning outputs, `MySensor.newValue(null)` still clears, `AverageFilter`/`MaxValueFilter` skip auto-paused samples, and `SpeedAndLocationDevice` falls back safely.
• *Given* `TimedMovingAverageFilter` with an injectable monotonic clock, *When* monotonic time advances across simulated wall-clock backward/forward jumps, *Then* trimming expires strictly samples older than `mSeconds * 1000L` without unbounded growth or premature blanking and works on plain JVM.
• *Given* `NumberedMovingAverageFilter` with `size <= 0` and a caller-owned non-filterable `FilterData` held as a map/set key, *When* created, updated, and queried in `FilterManager`, *Then* zero exceptions occur, caller `FilterData` remains unmutated, and lookups remain symmetric.
• *Given* concurrent `increment()`/`accumulate()` and `reset()`/`resetTo()`/`setInitialValue()` on `MyAccumulatorSensor`, *When* executed under contention, *Then* listener notifications arrive strictly in state-mutation order with `Thread.holdsLock(this) == false` and zero deadlocks.

**Invariants**: Preserves `MySensor.newValue(null)` disconnect clearing (`REQ-FIL-038`), `MyAccumulatorSensor` `mZeroValue = 1` (`REQ-STB-025.1`) and lock-free `this` during callbacks (`REQ-FIL-031.2`), Rule 50 post-trim `null` (`REQ-FIL-014.2`), `ExponentialSmoothingFilter` `alpha` `IllegalArgumentException` (`REQ-FIL-015.2`), `@JvmOverloads` ABI (`REQ-UI-2800.3`), and `0` UI/string/DB changes (`Localization Parity: N/A - 0 string changes`).

---

## Change History

| Version | Date | Author | Ticket | Summary |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.104` | 2026-11-22 | Interactive-PO (`ATT-9504`) | `ATT-9504` | Split tracking cockpit requirements into 3 parts (`part2` + `part3`) to keep all shards comfortably below 4,000 lines (`ATT-9504`). |
| `1.0.105` | 2026-11-24 | Lane 2 Author (`ATT-8674`, `--as agent1`) | `ATT-8674` | Updated `REQ-CON-031.8` & `REQ-CON-047` (`.2`/`.3`) `[Verified]` for `Off (Radar Only)` top-left / `Smart Auto` top-right swap in `RadarLightModeGrid` (`[OFF, AUTO], [PELOTON, SOLID], [NIGHT_FLASH, DAY_FLASH]`; StVZO `[OFF, AUTO], [SOLID]`) and `RadarLightController.cycleNextMode()` (`OFF -> AUTO -> ...`). |
| `1.0.108` | 2026-11-25 | Lane 3 Author (`ATT-8113`, `--as agent1`) | `ATT-8113` | Refined `REQ-FIL-017.5` `[Verified]` to expose the shared Post-Workout ERTS smoothing switch (`KEY_POST_WORKOUT_ERTS_SMOOTHING`, `editAndSync`) inside `EditDeviceDialog.kt` exclusively for `SPEED_AND_LOCATION_ATT_FUSED` and `ALTITUDE_AND_SLOPE_ATT_FUSED`, draft/Cancel/rotation-safe per `REQ-UI-2799.2` and bidirectionally synchronized with `AdvancedTuningScreen` / `SensorsGpsFilterSection`. |
| `1.0.110` | 2026-11-24 | Lane 1 Author (`ATT-8726`, `--as agent1`) | `ATT-8726` | Refined `REQ-TRK-073.1` (`[Planned]`, with 4-field Chesterton's Fence Audit) to enforce monotonic per-approach `175.0 m` range latching across the `140.0 m` boundary on V1/ANT+ streams in `RadarEdgeOverlay` (edge rail & `FULL_SCREEN`), resetting to `140.0 m` strictly on All Clear or disconnect while preserving stateless `resolveRailMaxRange`. |
| `1.0.110` | 2026-11-25 | Lane 1 Author (`ATT-8726`, `--as agent1`) | `ATT-8726` | Promoted `REQ-TRK-073` (`REQ-TRK-073.1`) to `[Verified]` following `72/72` PASS across `5` targeted unit/Compose/contract suites (`RadarEdgeOverlayTest 45/45`, `RadarTopDownVehicleMarkerTest 6/6`, `ArchitectureConformanceContractTest 11/11`, `SystemLiveTrackingRequirementsContractTest 4/4`, `SourceTextReadingAuditContractTest 6/6`), live `emulator-5554` Light/Dark smoke (`0` crashes), and SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-8726/`. |
| `1.0.112` | 2026-11-25 | Lane 2 Author (`ATT-9718`, `--as agent1`) | `ATT-9718` | Clarified & re-verified `REQ-TRK-064.2` (`[Verified]`) with mode-aware `RadarStatusBadgePill.kt` (Full-Screen horizontal dual-rim stadium pill & Edge Rail unclipped dynamic pill with `PlatformTextStyle(includeFontPadding = false)` + explicit `lineHeight` across `1.0x`/`1.3x` font scales), verified by `70/70` PASS (`RadarEdgeOverlayTest 48/48`, `RadarTopDownVehicleMarkerTest 6/6`, `ThemeColorCentralizationAuditTest 5/5`, `ArchitectureConformanceContractTest 11/11`), `Rule 8.5` Light/Dark/AMOLED PNG + live `emulator-5554` smoke (`0` crashes), and SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-9718/`. |
| `1.0.113` | 2026-11-26 | Lane 2 Author (`ATT-9726`, `--as agent1`) | `ATT-9726` | Amended `REQ-TRK-082` (`REQ-TRK-082.2/.3/.4`, `[Verified]`): enabled `"DYNAMIC_ZONE"` 5-zone sparkline rendering (`10/25/50/80%` * `totalWPrimeKj`, `Zone5..Zone1`, `invertedPolarity = false`, `useThemeStrokeContrast = true`), fixed `[0..totalWPrimeKj]` Y-axis bounds (guarded against `<= 0`/non-finite & synthetic placeholders), and `EditSensorFieldDialog` selection + 5-zone preview for `SensorType.W_PRIME_BAL` (extracted `TrackingSparklineResolver.kt` keeping `TrackingViewModel.kt` = `1,480` LoC `< 1,500`), verified by `119/119 PASS` targeted suites + `Rule 8.5` Light/Dark/AMOLED & live `emulator-5554` screenshots (`docs/engineering/test_evidence/tickets/ATT-9726/`). |
| `1.0.114` | 2026-11-26 | Lane 2 Author (`ATT-9726`, `--as agent1`) | `ATT-9726` | Stage 6 Bounce 1/5 heal on `REQ-TRK-082`: added `exclusiveUpperCutoffs = true` for `W_PRIME_BAL` (exact `<` vs `>=` cutoff parity at `16.0/10.0/5.0/2.0 kJ`) and `NaN`/`Infinity` guards across `WPrimeBatteryMath`, `TrackingViewModel`, `TrackingSparklineResolver`, `resolveSparklineYAxisBounds`, and `computeSparklineY`. |
| `1.0.115` | 2026-11-28 | Lane 3 Author (`ATT-9816`, `--as agent1`) | `ATT-9816` | Reinforced & re-verified `REQ-TRK-080.2` (`[Verified]`): guarded live `_currentPathPoints` appends (`appendMonotonicLivePathPoint`) and async DB rehydration merges (`mergeRehydratedPathPoints`) in `BANALServiceRepository.kt` via `ElevationProfilePathSanitizer.kt` to prevent double overlapping live elevation curves (`ElevationProfilePathSanitizerTest`, `BANALServiceRepositoryTest`, `docs/engineering/test_evidence/tickets/ATT-9816/`). |
| `1.0.116` | 2026-11-28 | Lane 3 Author (`ATT-9815`, `--as agent1`) | `ATT-9815` | Refined & re-verified `REQ-TRK-062.5/.6` (`[Verified]`): introduced orthogonal `RadarOverlayMode` (`COMPACT_STRIP` / `SMART_OVERLAY`) with lossless upgrade migration from legacy `RadarEdgeSide.FULL_SCREEN`, renamed mode labels to `Compact Strip` / `Smart Overlay` (DE: `Kompakte Leiste` / `Smart-Overlay`) across settings, accordion summaries, and all 9 locales (`112/112` PASS across 9 suites, `docs/engineering/test_evidence/tickets/ATT-9815/`). |
| `1.0.117` | 2026-11-28 | Lane 1 Author (`ATT-9833`, `--as agent1`) | `ATT-9833` | Refined `REQ-TRK-068.3` to prevent auto-save on poor-quality readings (`recommendDiscard == true`) and anchor completed HRV Discard/Save actions directly beneath `ReadinessResultCard` above the wellness divider. |
| `1.0.118` | 2026-12-04 | Lane 1 Author (`ATT-10036`, `--as agent1`) | `ATT-10036` | Refined & re-verified `REQ-SEN-030.4` (`[Verified]`): added shared chronological `[minTimestampMs, maxTimestampMs]` X-axis plotting (NaN-free midpoint centering on single timestamp), unique rounded `mm` Y-axis ticks, and localized short X-axis date ticks (start/mid/end with same-day single-label collapse and narrow-width overlap guard) to `WheelCircumferenceHistoryChart.kt` (`35/35` targeted PASS across 5 suites, `:app:detekt` `0` findings, Light/Dark/AMOLED & `de` `360 dp` `1.3x` PNGs inspected via `read_file`, SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10036/`). |
| `1.0.119` | 2026-12-07 | Lane 1 Author (`ATT-9521`, `--as agent1`) | `ATT-9521` | Pruned over-broad `SYSREQ-TRK-004` / dual-derived links to authentic `SYSREQ-*` parents or explicit `Derived (SW-only)` rationales for exact bidirectional `SYS <-> SWE` traceability (Finding `C-07`). |
| `1.0.120` | 2026-12-09 | Lane 3 Author (`ATT-10114`, `--as agent1`) | `ATT-10114` | Added `[Planned]` `REQ-TRK-102` (`.1`–`.4`, linked to `TST-TRK-102`) for sensor/filter finite-value gating & `AverageFilter` auto-pause isolation, injectable monotonic clock in `TimedMovingAverageFilter`, `NumberedMovingAverageFilter` size clamping & immutable `FilterData` key normalization, and per-sensor serialized `MyAccumulatorSensor` notification ordering (`N/A - 0 string changes`). |
| `1.0.121` | 2026-12-09 | Lane 3 Author (`ATT-10114`, `--as agent1`) | `ATT-10114` | Promoted `REQ-TRK-102` (`.1`–`.4`) to `[Verified]` following `93/93` Tier-1 targeted & contract JVM unit test PASS across `15` suites (`SensorAndFilterHardeningTest 7/7`, `SpeedAndLocationDeviceResilienceTest 10/10`, `FilterNullSafetyTest 7/7`, plus `12` regression/contract suites), `0` compiler warnings on modified files, `banal_service.md` SWE.3 parity, and SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10114/`. |
| `1.0.122` | 2026-12-09 | Lane 3 Author (`ATT-10114`, `--as agent1`) | `ATT-10114` | Stage 6 Bounce 1/5 heal on `REQ-TRK-102.1`: aligned `MaxValueFilter.newValue()` with sibling `AverageFilter.newValue()` on `!TrainingApplication.isRecordingSuspended()` (auto-pause + manual pause isolation) with dedicated `MaxValueFilter` auto-pause/non-finite unit test (`TST-TRK-102.1`). |
