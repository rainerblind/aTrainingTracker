# Living Requirements: Tracking & Live Sensor Cockpit (Part 2 of 3)

**Document ID**: `DOC-REQ-TRK-P2`  
**Version**: 1.0.164  
**Status**: Reviewed  
**Approver**: Rainer Blind (PO)  
**Last-Approved-Baseline**: 2026-KW50 @ 8589c9ef  
**Working-Tip-State**: Reviewed (delta since 8589c9ef)  

**Domain**: `tracking_cockpit_part2`  
**Prefixes**: `CON`, `FIL`, `FUSION`, `SEN`, `TRK`, `WEA`  
**Scope**: Live sensor telemetry, rearview radar acquisition/alerts/tail-light control, Bluetooth/ANT+ connectivity, kinematic sensor fusion, HRV signal quality, and tracking cockpit resilience (Feature-Structured Pilot Domain — `ATT-9522` / Finding `C-08`).  
**Total Requirements**: 56

---

## 1. Rearview Radar Hardware Acquisition & Multi-Transport Arbitration
*BLE and ANT+ rearview cycling radar device drivers, protocol decoding, scalar telemetry aggregation, and multi-transport source arbitration.*

### REQ-CON-028: BLE Cycling Radar Protocol Driver, Serialized GATT Queue, Scalar Telemetry & Bike Equipment Integration [Verified]
- **Tests**: `TST-CON-028`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-002`, `SYSREQ-TRK-006`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `DeviceType.java`, `SensorType.java`, `ActivityType.java`, `BluetoothConstants.java`, `MyBTLEDevice.java`, `BTSearchForNewDevicesEngine.java`, `BTLERadarDevice.java`, `RadarStateRepository.kt`, `RadarWindowAggregator.kt`, `EquipmentSensorOrdering.kt`, `strings_radar.xml`
- **Rationale**: Cyclists operating in traffic require real-time rearward situational awareness. To integrate Garmin Varia cycling radar units (RearVue 820, RTL515, RCT715) into *aTrainingTracker*, BANALService requires a dedicated `DeviceType.BIKE_RADAR` and `BTLERadarDevice` protocol driver. Because radars interleave threat packets with heartbeat/sector frames on characteristic `6a4e3203` and require sequential CCCD configuration, `MyBTLEDevice` requires a serialized GATT operation queue. High-frequency (4–8 Hz) multi-target streams must feed reactive UI via `RadarStateRepository` (`StateFlow<RadarState>`) with a 3.5s fail-safe disconnect watchdog, while Cockpit and `TrackerService` require 1 Hz scalar metrics (`RADAR_THREAT_COUNT`, `RADAR_CLOSEST_DISTANCE_m`, `RADAR_APPROACH_SPEED_mps`, `RADAR_VEHICLE_COUNT`) via a 1,000 ms rolling window aggregator with zero SQLite schema migrations and full 9-language localization parity (ATT-5083, ATT-6700, ATT-6701, ATT-7543, Parent Epic ATT-1286, extending `REQ-CON-002`, `REQ-CON-014`, and `REQ-CON-020`).
- **Description**:
  - **REQ-CON-028.1.1** (*DeviceType.BIKE_RADAR & Equipment Matrix*): The system SHALL define `DeviceType.BIKE_RADAR` associated with `BSportType.BIKE` and main sensor `SensorType.RADAR_THREAT_COUNT`.
  - **REQ-CON-028.1.2** (*DeviceType.BIKE_RADAR & Equipment Matrix — Clause 2*): `DevicesDatabaseManager.isBikeSensor()` SHALL classify `BIKE_RADAR` as a bike sensor, automatically integrating it into `EquipmentSensorMatrixScreen` and bike equipment profiles.
  - **REQ-CON-028.2.1** (*Serialized GATT Operation Queue in MyBTLEDevice*): `MyBTLEDevice` SHALL serialize GATT operations (CCCD descriptor writes, characteristic reads, and control-point writes) via a thread-safe FIFO queue.
  - **REQ-CON-028.2.2** (*Serialized GATT Operation Queue in MyBTLEDevice — Clause 2*): The system SHALL route all characteristic reads (including initial and periodic battery reads) through the serialized GATT operation queue via `enqueueReadCharacteristic`, ensuring zero concurrent unqueued GATT operations.
  - **REQ-CON-028.2.3** (*Serialized GATT Operation Queue in MyBTLEDevice — Clause 3*): The system SHALL advance to the next queued GATT operation only upon receiving `onDescriptorWrite`, `onCharacteristicRead`, or `onCharacteristicWrite` callback confirmation, preventing dropped commands during multi-characteristic setup and eliminating split-brain queue races between `onCharacteristicRead` and inflight writes.
  - **REQ-CON-028.3.1** (*Resilient BLE Radar Peripheral Discovery*): `BTSearchForNewDevicesEngine` SHALL match Garmin Varia Radar service `6a4e3200-667b-11e3-949a-0800200c9a66` and 16-bit Member Service UUID `0xFE1F` (`0000fe1f-0000-1000-8000-00805f9b34fb`) across primary advertisement UUIDs, scan response records, and post-connect service discovery.
  - **REQ-CON-028.3.2** (*Resilient BLE Radar Peripheral Discovery — Clause 2*): In `buildScanFilters(DeviceType.BIKE_RADAR)`, the discovery engine SHALL include scan filters matching both 128-bit `UUID_SERVICE_RADAR` and 16-bit `UUID_SERVICE_GARMIN_MEMBER` (service UUID and service data).
  - **REQ-CON-028.3.3** (*Resilient BLE Radar Peripheral Discovery — Clause 3*): In `onServicesDiscovered`, the discovery engine SHALL follow the unified peripheral flow by enqueuing Device Information and Battery Level metadata characteristics first, and validating the presence of `UUID_SERVICE_RADAR` in `readNextCharacteristic(address)` upon queue completion before invoking `newDeviceFound(address)`.
  - **REQ-CON-028.3.4** (*Resilient BLE Radar Peripheral Discovery — Clause 4*): Dead scan-record matching helpers (`matchesScanRecord`) SHALL be eliminated in compliance with dead-code prevention rules.
  - **REQ-CON-028.4.1** (*BTLERadarDevice V1 Threat Decoding, GATT Lifecycle & Reactive Repository*): `BTLERadarDevice` SHALL transition `RadarStateRepository` to `RadarConnectionState.CONNECTING` when `startSearching()` is invoked.
  - **REQ-CON-028.4.2** (*BTLERadarDevice V1 Threat Decoding, GATT Lifecycle & Reactive Repository — Clause 2*): `BTLERadarDevice` SHALL transition `RadarStateRepository` to `RadarConnectionState.CONNECTED` (with empty targets and armed 3.5s watchdog) once radar service and characteristic CCCD subscription are configured in `configureServices(BluetoothGatt)`.
  - **REQ-CON-028.4.3** (*BTLERadarDevice V1 Threat Decoding, GATT Lifecycle & Reactive Repository — Clause 3*): `BTLERadarDevice` SHALL subscribe to V1 characteristic `6a4e3203-667b-11e3-949a-0800200c9a66`, inspect header `byte[0]` supporting sequence framing `(payload[0] & 0x0F) == 0x02` (cycling `0x02..0xF2`) and legacy `0x00`.
  - **REQ-CON-028.4.4** (*BTLERadarDevice V1 Threat Decoding, GATT Lifecycle & Reactive Repository — Clause 4*): 1-byte V1 heartbeats (`len == 1 && (payload[0] & 0x0F) == 0x02`) and 6-byte sector amplitude diagnostic frames (`len == 6 && payload[0] == 0x06`) SHALL be recognized as valid link-alive packets that reset the 3.5s watchdog, prune stale tracks (`STALE_MS = 2000L`), and publish `RadarConnectionState.CONNECTED`.
  - **REQ-CON-028.4.5** (*BTLERadarDevice V1 Threat Decoding, GATT Lifecycle & Reactive Repository — Clause 5*): Threat frames (`len >= 4 && (len - 1) % 3 == 0 && ((payload[0] & 0x0F) == 0x02 || payload[0] == 0x00)`) SHALL decode `1 + 3*N` bytes into triplets `[vid, dist, flag]`, discarding invalid tracks with `vid < 0x80`, `vid == 0xFD`, or `dist == 0xFF`.
  - **REQ-CON-028.4.6** (*BTLERadarDevice V1 Threat Decoding, GATT Lifecycle & Reactive Repository — Clause 6*): Valid tracks (`trackId = vid & 0x7F`, `rangeMeters = dist & 0xFF`) SHALL be maintained in a stateful track history with ageing (`STALE_MS = 2000L`) to derive closing speed (`approachSpeedMps`) from range deltas over time ($\Delta d / \Delta t$) and classify `ThreatLevel` (`FAST_APPROACHING` for closing speed $\ge 15.0\text{ m/s}$ or legacy threat bits, `APPROACHING` for closing speed $> 0.0\text{ m/s}$).
  - **REQ-CON-028.4.7** (*BTLERadarDevice V1 Threat Decoding, GATT Lifecycle & Reactive Repository — Clause 7*): Target updates SHALL be published to `RadarStateRepository` (observable `RadarState` stream) at 4–8 Hz.
  - **REQ-CON-028.4.8** (*BTLERadarDevice V1 Threat Decoding, GATT Lifecycle & Reactive Repository — Clause 8*): A 3.5s watchdog timer SHALL transition `RadarState` to `DISCONNECTED_ERROR` if no valid packets arrive or GATT disconnects.
  - **REQ-CON-028.4.9** (*BTLERadarDevice V1 Threat Decoding, GATT Lifecycle & Reactive Repository — Clause 9*): Upon GATT disconnection (`disconnectFromGatt()`), `RadarStateRepository` SHALL transition to `RadarConnectionState.DISCONNECTED` with empty targets.
  - **REQ-CON-028.4.10** (*BTLERadarDevice V1 Threat Decoding, GATT Lifecycle & Reactive Repository — Clause 10*): Late-arriving queued measurement callbacks SHALL be dropped under `mGattLock` whenever `gatt != mBluetoothGatt` or `mState != State.CONNECTED_WITH_SERVICE`, preventing post-disconnect stale target revival and false reconnection (`ATT-7579`).
  - **REQ-CON-028.5.1** (*Scalar 1 Hz Latch Aggregator, Vehicle Counter & Zero-Migration Persistence*): The system SHALL expose scalar metrics `RADAR_THREAT_COUNT`, `RADAR_CLOSEST_DISTANCE_m`, `RADAR_APPROACH_SPEED_mps`, and `RADAR_VEHICLE_COUNT` in `SensorType.java`.
  - **REQ-CON-028.5.2** (*Scalar 1 Hz Latch Aggregator, Vehicle Counter & Zero-Migration Persistence — Clause 2*): `RadarWindowAggregator` SHALL maintain a 1,000 ms rolling latch window using timestamped target observations, retaining peak threat count, max approach speed, minimum closest distance, and minimum passing clearance across the last 1,000 ms so sub-second vehicle passes are preserved for 1 Hz `TrackerService` database sampling.
  - **REQ-CON-028.5.3** (*Scalar 1 Hz Latch Aggregator, Vehicle Counter & Zero-Migration Persistence — Clause 3*): When no active approaching targets exist in the 1,000 ms window (clear road), the aggregator SHALL return `null` for closest distance and passing distance, `0` for threat count, and `0.0` for approach speed.
  - **REQ-CON-028.5.4** (*Scalar 1 Hz Latch Aggregator, Vehicle Counter & Zero-Migration Persistence — Clause 4*): `BTLERadarDevice` SHALL forward `null` to `mClosestDistanceSensor` and `mPassingDistanceSensor` so live cockpit tiles return to `--` and database records do not persist stale distances across clear road segments.
  - **REQ-CON-028.5.5** (*Scalar 1 Hz Latch Aggregator, Vehicle Counter & Zero-Migration Persistence — Clause 5*): Upon receiving `BANALService.RESET_ACCUMULATORS_INTENT`, `BTLERadarDevice.onAccumulatorsReset()` SHALL invoke `mWindowAggregator.resetSession()` and publish `0` to `mVehicleCountSensor` and `mLargeVehicleCountSensor`.
  - **REQ-CON-028.5.6** (*Scalar 1 Hz Latch Aggregator, Vehicle Counter & Zero-Migration Persistence — Clause 6*): `RadarWindowAggregator`, `BTLERadarDevice`, and `ANTBikeRadarDevice` SHALL track cumulative passing vehicles using target-ID lifecycle and closing-range hysteresis while gating pass increments (`RADAR_VEHICLE_COUNT`, `RADAR_LARGE_VEHICLE_COUNT`) and passing-clearance latching (`RADAR_PASSING_DISTANCE_m`) off whenever workout tracking is paused or auto-paused (`TrackingMode.PAUSED || TrainingApplication.isAutoPaused()`), preserving live `RadarStateRepository` target alerts and pre-workout `TrackingMode.READY` accumulator reset semantics.
  - **REQ-CON-028.5.7** (*Scalar 1 Hz Latch Aggregator, Vehicle Counter & Zero-Migration Persistence — Clause 7*): Database persistence in `WorkoutSamplesDatabaseManager` and `WorkoutSummariesDatabaseManager` SHALL require zero SQLite schema migrations (`DB_VERSION` unchanged).
  - **REQ-CON-028.6** (*9-Language Localization Parity*): String resources for `DeviceType.BIKE_RADAR` and all radar scalar `SensorType`s SHALL be provided in `strings_radar.xml` across all 9 canonical languages (`values`, `values-de`, `values-es`, `values-fr`, `values-it`, `values-ja`, `values-nl`, `values-pl`, `values-pt`).
  - **REQ-CON-028.7** (*Application State Preservation Invariant (consolidated from `REQ-CON-042`)*): In `RadarStateRepository`, an active `audioSnoozeState` or `lightMode` SHALL NOT be reset to defaults by physical radar telemetry packets arriving over BLE or ANT+.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new requirement `REQ-CON-028`, extending `REQ-CON-002` (*Bluetooth LE Sensor Support*), `REQ-CON-014` (*GATT Packet Resilience*), and `REQ-CON-020` (*GATT Queue Integrity*). Targets `DeviceType.java`, `SensorType.java`, `MyBTLEDevice.java`, `BTSearchForNewDevicesEngine.java`, `BTLERadarDevice.java`, `RadarWindowAggregator.kt`.
2. *Historical Origin & Commit Trace*: `ATT-1485` (`REQ-CON-014`) established safe BLE payload parsing; `ATT-3312` introduced chained battery CCCD writes; `ATT-3540` established multi-sensor push architecture; `ATT-6700` refined 1,000 ms rolling latch window, road-clear null distance reset, and workout-start accumulator reset; `ATT-6701` unified `MyBTLEDevice` GATT read queue and aligned `BTSearchForNewDevicesEngine` discovery; `ATT-7543` aligned V1 packet parsing with real Garmin Varia / RearVue 820 framing (`(seq << 4) | 0x02`), heartbeats, sector frames, track ageing, GATT connection states, and Member Service UUID `0xFE1F` discovery; refined in `ATT-7579` for post-disconnect stale target prevention and `ATT-10629` for workout pause/auto-pause pass-counter and clearance gating.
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

### REQ-CON-030: Garmin Varia BLE V2 High-Resolution Radar Stream & Vehicle Classification [Verified]
- **Tests**: `TST-CON-030`
- **System Requirement(s)**: `SYSREQ-TRK-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `BTLERadarDevice.java`, `ANTBikeRadarDevice.kt`, `MyRemoteDevice.java`, `DeviceManager.java`, `RadarV2PacketDecoder.kt`, `RadarV2ScanReassembler.kt`, `MyBTLEDevice.java`, `DeviceType.java`, `RadarTarget.kt`, `RadarWindowAggregator.kt`, `RadarPoseTrailBuffer.kt`, `SensorType.java`, `BluetoothConstants.java`, `SettingsDataStore.kt`, `SettingsDataStoreJavaHelper.kt`, `DeveloperMenuScreen.kt`, `strings_radar.xml`
- **Rationale**: Next-generation Garmin Varia radar units (e.g. RearVue 820) introduce a high-resolution 2D BLE telemetry stream on characteristic `6a4e3204-667b-11e3-949a-0800200c9a66` extending radar detection range up to 175 m, providing lateral offset (identifying overtaking trajectory and close passes), and classifying vehicle size (Bikes/Motorcycles vs. Cars vs. Trucks/Busses). The protocol requires LESC bonding, MTU 247 negotiation, serialized GATT handshake with automatic fallback to legacy V1 `6a4e3203`, non-destructive handling of interleaved 5/6-byte device-status frames, strict V2 header/sentinel/clutter filtering, sequence-keyed atomic `0x00` + `0x02` multi-fragment scan reassembly with bounded fail-safe flush, dropout-tolerant and rider-turn-guarded pass qualification (preserving pre-pass closing speed across post-pass `rangeMeters <= 0.0 m` `ThreatLevel.NONE` tails), spike-resistant closing speed latching, strictly positive bounded passing-clearance capture (`0.0 < |lat| <= 4.0 m`), and non-monotonic dimension-weighted large-vehicle classification without breaking the 3.5 s starvation watchdog (`ATT-5095`, `ATT-6706`, `ATT-7542`, `ATT-7659`, `ATT-10551`, `ATT-10648`, `ATT-10629`, `ATT-10628`, Parent Epic `ATT-1286`, extending `REQ-CON-028` and `REQ-CON-029`).
- **Description**:
  - **REQ-CON-030.1.1** (*BLE V2 Handshake Choreography*): Upon peripheral connection and service discovery, `BTLERadarDevice` SHALL enqueue Battery Level (`0x2A19`) read and CCCD notification subscription *before* proceeding to V2 characteristic `6a4e3204`.
  - **REQ-CON-030.1.2** (*BLE V2 Handshake Choreography — Clause 2*): The system SHALL NEVER subscribe to legacy V1 characteristic `6a4e3203` prior to attempting V2 negotiation, avoiding firmware V1 pinning.
  - **REQ-CON-030.1.3** (*BLE V2 Handshake Choreography — Clause 3*): If characteristic `6a4e3204` is present and the device is bonded (`BluetoothDevice.BOND_BONDED`), `BTLERadarDevice` SHALL enqueue an MTU expansion request to 247 bytes (`RequestMtuOp`) in the serialized GATT operation queue, enable CCCD indications/notifications on `6a4e3204`, and arm a 1500 ms V2 silence-timeout timer upon CCCD write completion.
  - **REQ-CON-030.1.4** (*BLE V2 Handshake Choreography — Clause 4*): `MyBTLEDevice` SHALL delegate measurement characteristic filtering to an overridable `isMeasurementCharacteristic(UUID)` method, enabling `BTLERadarDevice` to route both V1 (`6a4e3203`) and V2 (`6a4e3204`) telemetry packets to `measurementCharacteristicUpdate()`.
  - **REQ-CON-030.2.1** (*Automatic Legacy Fallback Invariant*): If characteristic `6a4e3204` is absent, or if peripheral is not bonded, or if MTU/handshake negotiation or CCCD descriptor write fails (non-`GATT_SUCCESS`), or if 0 notifications arrive within 1500 ms of CCCD activation, `BTLERadarDevice` SHALL immediately fall back to subscribing to legacy V1 characteristic `6a4e3203` (`fallbackToV1()`), preserving full backward compatibility with legacy radar devices and preventing silent deadlocks.
  - **REQ-CON-030.2.2** (*Automatic Legacy Fallback Invariant — Clause 2*): Upon disconnection, `BTLERadarDevice` SHALL reset V2 fallback state so reconnects re-attempt V2 negotiation cleanly.
  - **REQ-CON-030.3.1** (*High-Resolution V2 Packet Framing*): The system SHALL parse multi-target V2 telemetry frames formatted as `[2-byte LE header] + N * [9-byte target struct]` (`len >= 11 && (len - 2) % 9 == 0`).
  - **REQ-CON-030.3.2** (*Idle Heartbeats & Non-Destructive Device Status Frames*): The V2 packet handler SHALL reset the 3.5 s watchdog and prune stale tracks on both 2-byte idle heartbeats (`len == 2`, `02 00` / `02 90` / bit 0 set, emitting an empty target list) and 5- or 6-byte device-status frames (header bit 2 `0x0004` set, preserving active tracked targets without emitting an empty target list into `RadarStateRepository` or `RadarWindowAggregator`).
  - **REQ-CON-030.3.3** (*Validated V2 Target Decoding, Threat-Class Enum, Dimension-Based Size, Sentinel Guard & Unconfirmed Wide-Lateral Exclusion*): Multi-target V2 frames (`len >= 11 && (len - 2) % 9 == 0`) SHALL validate the 2-byte target header with status bit `0x0004` clear accepting final fragments (`(payload[0] & 0x0F) == 0x02`) and full multi-target continuation fragments (`(payload[0] & 0x0F) == 0x00 && len >= 20`, continuing to reject invalid 11-byte `0x00` frames), expose scan sequence byte (`payload[1] & 0xFF`) and continuation/final fragment classification alongside decoded targets, unpack 24-bit little-endian range words into signed 11-bit lateral offset $x$ ($0.1\text{ m}$, positive = right) and signed 13-bit longitudinal distance $y$ ($0.1\text{ m}$ behind rider), derive `VehicleSizeCategory` strictly from `0.25 m` physical dimensions `byte[5]` (`lengthMeters`) and `byte[6]` (`widthMeters`) (`lengthMeters >= 6.0 m || widthMeters >= 2.25 m -> TRUCK_OR_BUS`, `lengthMeters >= 3.0 m || widthMeters >= 1.5 m -> CAR`, otherwise `UNKNOWN_OR_LIGHT`), decode `byte[1]` per Garmin's V2 threat-class enum (`36=HIGH`, `26=NORMAL_STABLE`, `23=NORMAL`, `16=LOW`, `13=LOW_STABLE`, `4=UNKNOWN`), treat `rawSpeedY == 0x80` as unknown (`0.0 m/s`, `ThreatLevel.NONE`), decode longitudinal closing speed ($v = -\text{speedY} \times 0.5\text{ m/s}$), and classify stationary, receding, out-of-range (`approachSpeedMps <= 0.0`, `rangeMeters <= 0.0`, or `rangeMeters > 180.0`), non-active threat-class (`LOW`/`LOW_STABLE`/`UNKNOWN`), and unconfirmed wide-lateral high-speed (`lengthMeters == 0.0 && widthMeters == 0.0 && |lateralOffsetMeters| > 15.0 m && approachSpeedMps >= 15.0 m/s`) detections as `ThreatLevel.NONE` (`FAST_APPROACHING` for active classes with `>= 15.0 m/s`, `APPROACHING` for `> 0.0 m/s`).
  - **REQ-CON-030.3.4** (*Atomic Multi-Fragment Scan Reassembly & Bounded Fail-Safe Flush*): `RadarV2ScanReassembler` and `BTLERadarDevice` SHALL buffer decoded `0x00` continuation fragment targets keyed by scan sequence byte `payload[1]` (accumulating up to `4` fragments per scan while ignoring interleaved 5/6-byte device-status frames and recording every raw wire fragment verbatim via `RadarRawTelemetryRecorder`), emit one atomic merged target list to `RadarLateralStabilizer`, `RadarStateRepository`, and `RadarWindowAggregator` upon arrival of the matching non-empty `0x02` final fragment, fail-safe flush buffered continuation targets without silently dropping close-range threats when a different sequence byte, a 2-byte idle heartbeat, or the bounded `80 ms` (`<= 100 ms`) reassembly timeout expires (without resetting the 3.5 s hardware packet watchdog on timeout flush), and clear all pending fragment state and timeout callbacks on disconnect, V1 fallback, 3.5 s watchdog expiry, or session accumulator reset.
  - **REQ-CON-030.3.5** (*Stateful Wide-Lateral / Snap-to-Zero Phantom Suppression & Live Overlay Threat Filtering*): `RadarV2PacketDecoder.kt` (`RadarV2PhantomTrackFilter`) and `BTLERadarDevice.java` SHALL track per-`targetId` V2 corridor lock (`everInCorridor` latched strictly on `!suppressed && effThreat != ThreatLevel.NONE && |lateralOffsetMeters| in 0.05..8.0 m`) and `lastNonZeroLatMeters` (never overwritten by masked `|lateralOffsetMeters| < 0.05 m` or null/non-finite inputs, and clearing state on disconnect, V1 fallback, 3.5 s watchdog expiry, session accumulator reset, `dtMs > 2,000 ms || < 0 ms`, or bidirectional kinematic range discontinuity `range - lastRange > 25.0 m || (lastRange - range) > max(25.0 m, 50.0 * dtSec + 10.0 m)`), suppress tracks born as unconfirmed wide-lateral high-speed phantoms (`lengthMeters == 0.0 && widthMeters == 0.0 && |lateralOffsetMeters| > 15.0 m && approachSpeedMps >= 15.0 m/s`) or snapping directly from `|lastNonZeroLatMeters| >= 10.0 m` to masked `0.0 m` without prior corridor lock across all subsequent `byte[1]=0x24` / `lat=0.0 m` frames (advancing `lastNonZeroLatMeters` while suppressed strictly when `|lateralOffsetMeters - lastNonZeroLatMeters| < 10.0 m` so smooth inward curves recover while snap-unmask and direct inward teleports stay suppressed), handle non-finite `rangeMeters` as `ThreatLevel.NONE` without state mutation, and publish strictly active-threat V2 targets plus post-pass `rangeMeters <= 0.0 m` tails of previously active in-corridor tracks (`|lateralOffsetMeters| <= 8.0 m`) to `RadarStateRepository` while keeping verbatim pre-filter `RadarRawTelemetryRecorder` logging intact.
  - **REQ-CON-030.4.1** (*Disappearance Grace Window, Post-Pass Tail Speed Preservation & Last-Seen Pass Qualification*): `RadarWindowAggregator` SHALL retain absent targets across a `1,200 ms` disappearance grace window (finalizing immediately on `> 25.0 m` target-ID range jumps), preserve `lastConfirmedSpeedMps` without pushing `0.0 m/s` on post-pass `ThreatLevel.NONE` tail frames with finite `rangeMeters <= 0.0 m` (while continuing to decay positive-range `rangeMeters > 0.0 m` `ThreatLevel.NONE` followers to `0.0 m/s`), and increment `RADAR_VEHICLE_COUNT` strictly when an expired track observed `>= 3` approaching frames, net range closure `firstRange - lastRange >= 6.0 m`, recent confirmed closing speed `>= 1.5 m/s`, and final range at disappearance `lastRange <= 10.0 m`.
  - **REQ-CON-030.4.2** (*Rider Turn & Roundabout Pass Suppression Guard*): When fresh fused rider pose history (`speed >= 1.5 m/s`, age `<= 1.5 s`) detects a sharp maneuver (`|Δheading| >= 25°` or time-weighted sustained `|yawRate| >= 0.35 rad/s` over the preceding `2.0 s`) at target disappearance, `RadarWindowAggregator` SHALL suppress pass completion for tracks disappearing at `lastRange > 5.5 m` or wide-edge exits (`lastRange >= 3.5 m` with `|lateralOffsetMeters| > 3.5 m`) so rider turns and roundabouts do not count following or cross-street vehicles as overtakes.
  - **REQ-CON-030.4.3** (*Spike-Resistant Approach Speed Latching & Pass-Speed Preservation*): `RadarWindowAggregator` SHALL reject implausible (`> 55.0 m/s`), uncorroborated 1-frame, and kinematically inconsistent (`reportedSpeed > max(2.0 * (−Δrange/Δt) + 8.0, 20.0)` over a `>= 0.4 s` baseline) closing-speed outliers via per-track 2-of-3 / 3-frame median confirmation before latching 1-Hz `RADAR_APPROACH_SPEED_mps`, and preserve a qualified passing vehicle's peak confirmed closing speed across the `1,000 ms` post-pass latch window.
  - **REQ-CON-030.4.4** (*Bounded Strictly-Positive Lateral Passing Clearance Capture*): `RadarWindowAggregator` SHALL capture closest-range lateral passing clearance strictly for confirmed approaching tracks within longitudinal range `rangeMeters <= 8.0 m` and strictly positive plausible lateral offset `0.0 m < |lateralOffsetMeters| <= 4.0 m` (rejecting exact `0.0 m` masked/unavailable close-range offsets without overwriting prior valid clearance), emit `RADAR_PASSING_DISTANCE_m` strictly upon qualified pass completion (never prematurely while a track is in-progress or suppressed), and decay the latch to `null` strictly after the `1,000 ms` latch window.
  - **REQ-CON-030.4.5** (*Dimension-Weighted Non-Monotonic Large-Vehicle Classification*): `RadarWindowAggregator` SHALL increment `RADAR_LARGE_VEHICLE_COUNT` upon a qualified pass strictly when resolved positive physical dimensions (`lengthMeters >= 6.0 m` or `widthMeters >= 2.25 m`) hold a strict majority of dimension-bearing approaching frames (`confirmedLargeDimFrames > confirmedNonLargeDimFrames`), or—when zero positive physical dimensions were reported on any approaching frame—when the final approaching classification is `TRUCK_OR_BUS` with `largeCategoryFrames >= nonLargeCategoryFrames`, ensuring transient far-range zero-dimension `TRUCK_OR_BUS` frames that resolve to car dimensions or non-large classes never latch permanently.
  - **REQ-CON-030.4.6** (*Workout Pause & Auto-Pause Pass-Counter and Clearance Gating*): When workout tracking is paused or auto-paused (`TrackingMode.PAUSED || TrainingApplication.isAutoPaused()`), `DeviceManager`, `BTLERadarDevice`, `ANTBikeRadarDevice`, and `RadarWindowAggregator` SHALL suppress `RADAR_VEHICLE_COUNT` and `RADAR_LARGE_VEHICLE_COUNT` increments and `RADAR_PASSING_DISTANCE_m` latching (clearing any stale passing-distance latch on pause entry and purging in-flight paused tracks on pause-to-tracking resume so paused passes cannot leak across the `1,200 ms` grace boundary), while keeping live `RadarStateRepository` overlay targets and threat alerts operational.
  - **REQ-CON-030.5.1** (*Scalar Sensor Publishing & DeviceType Registration*): `BTLERadarDevice` SHALL register and publish `SensorType.RADAR_PASSING_DISTANCE_m` and `SensorType.RADAR_LARGE_VEHICLE_COUNT` to `MySensorManager` for live cockpit telemetry and storage.
  - **REQ-CON-030.5.2** (*Scalar Sensor Publishing & DeviceType Registration — Clause 2*): `DeviceType.getSensorDeviceTypes()` SHALL map both `RADAR_PASSING_DISTANCE_m` and `RADAR_LARGE_VEHICLE_COUNT` to `DeviceType.BIKE_RADAR`.
  - **REQ-CON-030.6** (*Developer V2 Trajectory Verification*): V2 trajectory scenarios (vehicle size diversity, lane positioning, close-pass overtaking) SHALL be exercised via `tools/ble_radar_simulator.py` and deterministic unit tests (in-app `RadarTrafficSimulator` retired in `ATT-8672`).
  - **REQ-CON-030.7** (*9-Language Localization Parity*): All sensor names and short labels in `strings_radar.xml` SHALL maintain 100% key and format parity across EN, DE, ES, FR, IT, JA, NL, PL, PT (zero inline emojis).
  - **REQ-CON-030.8.1** (*Developer BLE V1-Only Protocol Override*): In debug builds, a developer toggle `radar_v1_only_override` (persisted in DataStore/SharedPreferences) SHALL allow developers and QA to disable V2 radar negotiation.
  - **REQ-CON-030.8.2** (*Developer BLE V1-Only Protocol Override — Clause 2*): When enabled, `BTLERadarDevice.configureServices()` SHALL bypass V2 characteristic discovery and directly invoke `fallbackToV1()`, forcing legacy V1 protocol parsing for testing backward compatibility.
  - **REQ-CON-030.8.3** (*Developer BLE V1-Only Protocol Override — Clause 3*): In release builds, the override SHALL be strictly ignored and default to false (V2 negotiation enabled).

### Requirement Archaeology & Chesterton's Fence Audit
1. *Original Requirement ID & Target*: `REQ-CON-030` (`.3.2`, `.3.3`, `.3.4`, `.3.5`, `.4.1`–`.4.6`), targeting `BTLERadarDevice.java`, `ANTBikeRadarDevice.kt`, `MyRemoteDevice.java`, `DeviceManager.java`, `RadarV2PacketDecoder.kt`, `RadarV2ScanReassembler.kt`, `RadarWindowAggregator.kt`, and `RadarPoseTrailBuffer.kt`.
2. *Historical Origin & Commit Trace*: Introduced in `ATT-5095` (`2f93ceeb`); refined in `ATT-6706`, `ATT-7542` (`af548382`), `ATT-7659`, `ATT-9522` (`307d0c55`), `ATT-10551` (`8995baed`), `ATT-10648` (`c97e062b`), `ATT-10629` (`0160961c`), `ATT-10628`, and `ATT-10651` (Garmin `byte[1]` threat-class enum, dimension-based `VehicleSizeCategory`, and stateless + stateful wide-lateral / snap-to-zero phantom suppression).
3. *Root Reason for Existing Formulation*: Early V2 packet decoding (`ATT-5095`) mistook `byte[1]` (`36/26/23/16`) for vehicle size and ignored `LOW`/`LOW_STABLE`/`UNKNOWN` threat downgrades, causing RearVue 820 off-axis/snap-to-zero phantoms (`tid=62` in `2026-12-17_060455`, `tid=96` & `tid=251` in `2026-12-19_085437`) to flash red as `TRUCK_OR_BUS` / `FAST_APPROACHING` and pollute `ExtremumValues`.
4. *Preservation of Core Invariants*: Preserves `ATT-10648`, `ATT-10629`, and `ATT-10628` invariants (atomic `0x00`+`0x02` reassembly, post-pass `<= 0 m` `NONE` tail preservation for active in-corridor tracks, positive-range `NONE` deceleration rejection `tid=102`, `>= 3.5 m` turn-guard boundary, pause/auto-pause pass-counter & clearance gating, invalid 11-byte `0x00 0x00` & status-bit `0x04` rejection, non-destructive 5/6-byte status frames, verbatim `RadarRawTelemetryRecorder` raw logging, `TrackingMode.READY` pre-workout reset, ANT+ parity, zero SQLite migrations, and 100% 9-language translation parity).

**Acceptance Criteria (Given-When-Then)**:
• *Given* a connected Garmin Varia BLE peripheral exposing characteristic `6a4e3204`,
• *When* GATT discovery completes,
• *Then* `BTLERadarDevice` prioritizes Battery CCCD, requests MTU 247, completes the V2 handshake, and streams 2D targets with range up to 175 m and lateral offset.
• *Given* a single vehicle approaching from `80 m` to `5 m` and overtaking with interleaved RearVue 820 5/6-byte device-status frames (`0x0004`) and 1–3 frame dropouts,
• *When* processed by `BTLERadarDevice` and `RadarWindowAggregator`,
• *Then* the vehicle is counted strictly once (`cumulativeVehicleCount == 1`) with zero status-frame target wipes or dropout double-counts.
• *Given* a car following `12–16 m` (or `7–9 m`) behind while the rider executes a `>= 30°` turn, OR slow cars rolling at `< 1.5 m/s` in a roundabout, OR stationary/receding clutter (`speedY >= 0`),
• *When* targets leave the radar cone,
• *Then* `cumulativeVehicleCount` remains `0` and stationary/receding targets decode as `ThreatLevel.NONE`.
• *Given* a stream containing `rawSpeedY == 0x80`, an invalid-header 11-byte packet, or an isolated 1-frame `40.5 m/s` Doppler spike alongside `10 m/s` approaching cars, and a stray `7.0 m` lateral target vs. a real `1.4 m` overtake exiting at `5 m`,
• *When* decoded and aggregated,
• *Then* invalid/sentinel/1-frame spikes are rejected, confirmed speed reflects `10 m/s`, and `RADAR_PASSING_DISTANCE_m` latches `1.4 m` (ignoring `7.0 m`).
• *Given* authentic RearVue 820 tracks with (a) `3..12` post-pass `ThreatLevel.NONE` tail frames at `rangeMeters <= 0.0 m` (`0.0..-4.6 m`), (b) close-range masked lateral `0x00 -> 0.0 m` frames (`rng <= 8.0 m`), and (c) transient far-range zero-dimension (`w=0, l=0`) `TRUCK_OR_BUS` frames subsequently resolving to `w=1.75 m, l=4.0 m` / non-large class,
• *When* decoded by `RadarV2PacketDecoder` and aggregated by `RadarWindowAggregator`,
• *Then* authentic post-pass vehicles count strictly once with preserved pre-pass closing speed and bounded clearance, exact `0.0 m` lateral frames never corrupt `RADAR_PASSING_DISTANCE_m`, and transient zero-dimension `TRUCK_OR_BUS` tracks do not increment `RADAR_LARGE_VEHICLE_COUNT`.
• *Given* RearVue 820 3+ target BLE V2 continuation fragments (`00 B4` carrying `[250, 251]`) paired with matching final fragments (`02 B4` carrying `[10]`)—or a dropped `02 B4` followed by a newer sequence byte, idle heartbeat, or `80 ms` timeout expiry,
• *When* decoded by `RadarV2PacketDecoder` and processed by `RadarV2ScanReassembler` and `BTLERadarDevice`,
• *Then* matched fragments emit one atomic `[250, 251, 10]` scan to `RadarLateralStabilizer`, `RadarStateRepository`, and `RadarWindowAggregator` with zero intermediate flicker or spurious absence churn, dropped-final continuations flush cleanly without dropping close-range threats, raw wire payloads record verbatim, and disconnect/V1-fallback/watchdog/reset clears pending state.
• *Given* RearVue 820 field captures containing phantom `tid=62` (`2026-12-17_060455`, `byte[1]=36->16`, `lat=-23.6->0.0 m`) and snap-to-zero `byte[1]=0x24` phantoms `tid=96` / `tid=251` (`2026-12-19_085437`, `lat=-25.1/-28.6->0.0 m`) alongside real vehicles (`tid=169`, `tid=209`, `tid=216`, `tid=233`, `tid=250`, `tid=251`, `tid=10`),
• *When* decoded by `RadarV2PacketDecoder` and filtered by `RadarV2PhantomTrackFilter` in `BTLERadarDevice`,
• *Then* phantoms emit `0` live overlay/alert frames, `0` pass/large counts, `0.0 m/s` speed latch, and never classify as `TRUCK_OR_BUS`, `VehicleSizeCategory` reflects physical dimensions (`2.0x1.0 m -> UNKNOWN_OR_LIGHT`, `4.0x1.75 m -> CAR`, `>= 6.0 m || >= 2.25 m -> TRUCK_OR_BUS`), and real in-corridor vehicles preserve full live detection and exact pass counts.

**Invariants**: Guaranteed legacy V1 fallback; 3.5s packet starvation watchdog preservation; non-blocking serialized GATT operations; thread safety across 4–8 Hz updates and 1 Hz latching; 100% 9-language translation parity.

### REQ-CON-032: ANT+ Cycling Rearview Radar Profile (Device Type 0x28) Acquisition & Target Demuxing [Verified]
- **Tests**: `TST-CON-032`
- **System Requirement(s)**: `SYSREQ-TRK-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ANTBikeRadarDevice.java`, `ANTSearchForNewDevicesEngineMultiDeviceSearch.java`, `DeviceManager.java`, `DeviceType.java`, `RadarStateRepository.kt`, `RadarState.kt`, `RadarTarget.kt`, `app/build.gradle`
- **Rationale**: Legacy cycling rearview radars (Garmin Varia RTL500, RTL510) and multiple third-party radars (Sigma RECO 80/81 LINK, Bryton Gardia R300L, Magene L508, Trek CarBack) transmit target telemetry over the standardized ANT+ Bike Radar profile (Device Type 40 / 0x28). Since `antpluginlib_3-9-0.aar` predates Device Type 40 and omits it from PCC drivers and `MultiDeviceSearch`, the system must link low-level `android_antlib_4-16-0.aar`, acquire an ANT slave channel on predefined network slot 1 (`ANT_PLUS`), decode Data Pages 0x30/0x31/0x01/0x50/0x51/0x52, and route demuxed multi-target frames into the unified `RadarStateRepository` and `RadarWindowAggregator` pipeline (ATT-5084, Parent Epic ATT-1286, extending `REQ-CON-001`, `REQ-CON-004`, and `REQ-CON-028`).
- **Description**:
  - **REQ-CON-032.1.1** (*SDK Dependency & Predefined ANT+ Network Channel Acquisition*): The application build configuration SHALL link `android_antlib_4-16-0.aar` alongside `antpluginlib_3-9-0.aar`.
  - **REQ-CON-032.1.2** (*SDK Dependency & Predefined ANT+ Network Channel Acquisition — Clause 2*): When initializing an ANT+ radar connection, `ANTBikeRadarDevice` SHALL bind `AntService` and acquire a channel via `AntChannelProvider` on Predefined Network slot 1 (`ANT_PLUS`), avoiding raw network key rejection or RF 57 frequency bounds rejection by `Android_ANTRadioService`.
  - **REQ-CON-032.2** (*Slave Channel Parameters & RF Kinematics*): `ANTBikeRadarDevice` SHALL configure the acquired channel with Channel Type `ChannelType.BIDIRECTIONAL_SLAVE`, Device Type `40` (`0x28`), Transmission Type `0` (wildcard pairing or paired transmission type), RF Frequency `57` (2457 MHz), and Channel Period `4084` counts (~8.02 Hz broadcast rate).
  - **REQ-CON-032.3.1** (*Data Page 0x30 & 0x31 Multi-Target Bit Demuxing*): Upon receiving ANT broadcast event frames, `ANTBikeRadarDevice` SHALL map Data Page `0x30` to Targets 1–4 (Target IDs 0–3) and Data Page `0x31` to Targets 5–8 (Target IDs 4–7).
  - **REQ-CON-032.3.2** (*Data Page 0x30 & 0x31 Multi-Target Bit Demuxing — Clause 2*): For each target index $i \in [0..3]$ within Data Page `0x30` or `0x31`, `ANTBikeRadarDevice` SHALL demultiplex 2-bit Threat Level as `(byte1 >> (i * 2)) & 0x03`, 2-bit Threat Side as `(byte2 >> (i * 2)) & 0x03`, 6-bit Range from bytes 3–5 (`((ranges >> (i * 6)) & 0x3F) * 3.125f` meters, range `0..196.875 m`), and 4-bit Closing Speed from bytes 6–7 (`((speeds >> (i * 4)) & 0x0F) * 3.04f` m/s, range `0..45.6 m/s`).
  - **REQ-CON-032.3.3** (*Data Page 0x30 & 0x31 Multi-Target Bit Demuxing — Clause 3*): Valid targets (Threat Level > 0 and Range > 0) SHALL be assembled into immutable `RadarTarget` entities and published via `RadarStateRepository.updateState()`.
  - **REQ-CON-032.4.1** (*Data Page 0x01 System State & Common Pages 0x50/0x51/0x52 Telemetry*): `ANTBikeRadarDevice` SHALL decode Data Page `0x01` (Radar System Status: 0 = Normal, 1 = Limited, 2 = Error) and map errors to `RadarThreatLevel.DISCONNECTED_ERROR` when indicated.
  - **REQ-CON-032.4.2** (*Data Page 0x01 System State & Common Pages 0x50/0x51/0x52 Telemetry — Clause 2*): Common pages `0x50` (Manufacturer ID), `0x51` (Model & HW Revision), and `0x52` (Battery Status & Operating Time) SHALL be decoded to update device metadata and battery status without throwing exceptions on unrecognized sub-pages.
  - **REQ-CON-032.5.1** (*Wildcard Discovery & Device Pairing Integration*): `DeviceType.getRemoteDeviceTypes(Protocol.ANT_PLUS)` SHALL include `DeviceType.BIKE_RADAR`.
  - **REQ-CON-032.5.2** (*Wildcard Discovery & Device Pairing Integration — Clause 2*): `ANTSearchForNewDevicesEngineMultiDeviceSearch` SHALL open a wildcard `AntChannel` scan (`DeviceNumber = 0`, `DeviceType = 40`, `TransType = 0`) on Predefined Network slot 1 with `LibConfig` enabled (extended device number and RSSI) when searching for `DeviceType.BIKE_RADAR` or `DeviceType.ALL`, reporting discovered radar peripherals to `DeviceManager`.
  - **REQ-CON-032.6.1** (*Starvation Watchdog*): `ANTBikeRadarDevice` SHALL maintain a 3.5s starvation watchdog timer.
  - **REQ-CON-032.6.2** (*Starvation Watchdog — Clause 2*): If no valid ANT broadcast frame is received within 3.5 seconds, the state SHALL transition to disconnected error (`RadarState.DISCONNECTED_ERROR`), resetting active scalar sensor telemetry to clear state.
  - **REQ-CON-032.7.1** (*Shared Asynchronous Channel Acquisition Engine (consolidated from `REQ-CON-037`)*): `AntChannelHelper` SHALL provide an asynchronous channel acquisition facility (`acquireAntPlusChannelAsync`) returning an `AcquisitionCancellationHandle`.
  - **REQ-CON-032.7.2** (*Shared Asynchronous Channel Acquisition Engine (consolidated from `REQ-CON-037`) — Clause 2*): Upon invocation, it SHALL attempt immediate channel acquisition.
  - **REQ-CON-032.7.3** (*Shared Asynchronous Channel Acquisition Engine (consolidated from `REQ-CON-037`) — Clause 3*): If channels are available (`provider.getNumChannelsAvailable() > 0`), it SHALL acquire the channel and deliver it via `onChannelAcquired(channel)`.
  - **REQ-CON-032.8.1** (*Cold-Start State Observation & Bounded Backoff (consolidated from `REQ-CON-037`)*): If initial acquisition fails with `ChannelNotAvailableException` indicating `SERVICE_INITIALIZING` or `NO_ADAPTERS_EXIST` (or `getNumChannelsAvailable() == 0`), the engine SHALL register a system event listener for `AntChannelProvider.ACTION_CHANNEL_PROVIDER_STATE_CHANGED` using `ContextCompat.RECEIVER_EXPORTED`.
  - **REQ-CON-032.8.2** (*Cold-Start State Observation & Bounded Backoff (consolidated from `REQ-CON-037`) — Clause 2*): The engine SHALL schedule periodic retry attempts (1000ms interval, up to 5 retries) and enforce a 10-second overall timeout.
  - **REQ-CON-032.8.3** (*Cold-Start State Observation & Bounded Backoff (consolidated from `REQ-CON-037`) — Clause 3*): When `ACTION_CHANNEL_PROVIDER_STATE_CHANGED` is received or a retry timer fires, the engine SHALL verify `provider.getNumChannelsAvailable() > 0` before attempting `acquireAntPlusChannel`.
  - **REQ-CON-032.8.4** (*Cold-Start State Observation & Bounded Backoff (consolidated from `REQ-CON-037`) — Clause 4*): Upon successful acquisition, the engine SHALL unregister the receiver and retry timers and invoke `onChannelAcquired(channel)`.
  - **REQ-CON-032.8.5** (*Cold-Start State Observation & Bounded Backoff (consolidated from `REQ-CON-037`) — Clause 5*): If the 10-second timeout expires or an unrecoverable exception occurs, the engine SHALL unregister the receiver and timers and invoke `onAcquisitionFailed(exception)`.
  - **REQ-CON-032.9.1** (*Clean Lifecycle Teardown & Unregistration (consolidated from `REQ-CON-037`)*): In `ANTSearchForNewDevicesEngineMultiDeviceSearch`, invocation of `stopAsyncSearch()` or `onServiceDisconnected()` SHALL invoke `cancel()` on any pending channel acquisition handle.
  - **REQ-CON-032.9.2** (*Clean Lifecycle Teardown & Unregistration (consolidated from `REQ-CON-037`) — Clause 2*): In `ANTBikeRadarDevice`, invocation of `shutDown()`, `onWatchdogTimeout()`, or `onServiceDisconnected()` SHALL invoke `cancel()` on any pending channel acquisition handle.
  - **REQ-CON-032.10** (*Security & Broadcast Spoofing Guard (consolidated from `REQ-CON-037`)*): The state-change listener SHALL treat `ACTION_CHANNEL_PROVIDER_STATE_CHANGED` solely as an availability notification and query the authentic bound `AntChannelProvider` IPC interface for channel availability, never relying on untrusted intent extras.
  - **REQ-CON-032.11.1** (*Continuous Radar Discovery & Channel Event Handling (consolidated from `REQ-CON-038`)*): In `ANTSearchForNewDevicesEngineMultiDeviceSearch`, incoming `MessageFromAntType.CHANNEL_EVENT` messages SHALL be decoded via `ChannelEventMessage`.
  - **REQ-CON-032.11.2** (*Continuous Radar Discovery & Channel Event Handling (consolidated from `REQ-CON-038`) — Clause 2*): When `eventCode` is `EventCode.RX_SEARCH_TIMEOUT` or `EventCode.CHANNEL_CLOSED` and `mIsRadarSearchActive == true`, `mRadarAntChannel.open()` SHALL be invoked to maintain continuous discovery.
  - **REQ-CON-032.12** (*Tracking Channel Search Re-Opening (consolidated from `REQ-CON-038`)*): In `ANTBikeRadarDevice`, when `isSearching == true` and `CHANNEL_EVENT` reports `RX_SEARCH_TIMEOUT` or `CHANNEL_CLOSED`, `antChannel.open()` SHALL be invoked so pairing and connecting to a newly switched-on radar unit is not silently abandoned after 25 seconds.
  - **REQ-CON-032.13.1** (*Adapter Background Scanning Assignment (consolidated from `REQ-CON-038`)*): When configuring the radar discovery channel, `AntChannelHelper` SHALL check if the adapter supports background scanning via `channel.getCapabilities().hasBackgroundScanning()`.
  - **REQ-CON-032.13.2** (*Adapter Background Scanning Assignment (consolidated from `REQ-CON-038`) — Clause 2*): If supported, the channel SHALL be assigned with `ExtendedAssignment` enabling background scanning.
  - **REQ-CON-032.13.3** (*Adapter Background Scanning Assignment (consolidated from `REQ-CON-038`) — Clause 3*): If unsupported or rejected, assignment SHALL fall back gracefully to standard `ChannelType.BIDIRECTIONAL_SLAVE`.
  - **REQ-CON-032.14** (*Safe Adapter-Wide LibConfig Handling (consolidated from `REQ-CON-038`)*): In both `ANTSearchForNewDevicesEngineMultiDeviceSearch` and `ANTBikeRadarDevice`, calls to `setAdapterWideLibConfig()` SHALL catch `AntCommandFailedException`, logging a warning and proceeding with channel configuration rather than aborting connection setup when another channel already configured the adapter.
  - **REQ-CON-032.15.1** (*Standardized Extended Data & RSSI Extraction (consolidated from `REQ-CON-038`)*): Incoming ANT messages SHALL be handled uniformly for both `BROADCAST_DATA` and `ACKNOWLEDGED_DATA` using `DataMessage`.
  - **REQ-CON-032.15.2** (*Standardized Extended Data & RSSI Extraction (consolidated from `REQ-CON-038`) — Clause 2*): When `msg.hasExtendedData()` is true, the driver SHALL extract `ChannelId.getDeviceNumber()` and, whenever `msg.getExtendedData().hasRssi()` is true, forward `Rssi.getRssiValue()` to `onNewDeviceFound(...)`.
  - **REQ-CON-032.16.1** (*Clean Shutdown State & Repository Disconnect (consolidated from `REQ-CON-039`)*): In `ANTBikeRadarDevice.shutDown()`, the device SHALL mark `isShutDown = true`, invoke `handler.removeCallbacksAndMessages(null)` to cancel pending runnables and watchdogs, clear `activeTargets`, and publish `RadarState` with `RadarConnectionState.DISCONNECTED`, `ThreatLevel.NONE`, and empty targets to `RadarStateRepository`.
  - **REQ-CON-032.16.2** (*Clean Shutdown State & Repository Disconnect (consolidated from `REQ-CON-039`) — Clause 2*): `resetSensorsToClear()` SHALL be invoked to clear all scalar sensor values.
  - **REQ-CON-032.17.1** (*Main-Thread Serialization for ANT Message Ingestion (consolidated from `REQ-CON-039`)*): In `ANTBikeRadarDevice.channelEventHandler`, incoming `BROADCAST_DATA` and `ACKNOWLEDGED_DATA` messages received on the ANT binder thread SHALL clone their payload (`payload.clone()`) and dispatch `decodeBroadcastData` onto the application main thread.
  - **REQ-CON-032.17.2** (*Main-Thread Serialization for ANT Message Ingestion (consolidated from `REQ-CON-039`) — Clause 2*): State mutations (`activeTargets`, `RadarStateRepository.updateState()`, `windowAggregator`, and `MySensor.newValue()`) SHALL execute exclusively on the main thread, eliminating thread concurrency races with `onWatchdogTimeout()` and `shutDown()`.
  - **REQ-CON-032.17.3** (*Main-Thread Serialization for ANT Message Ingestion (consolidated from `REQ-CON-039`) — Clause 3*): In `channelEventHandler.onChannelDeath()`, `onWatchdogTimeout()` SHALL also be dispatched onto the application main thread.
  - **REQ-CON-032.18.1** (*Tracking Mode Channel-Close Reconnect (consolidated from `REQ-CON-039`)*): In `ANTBikeRadarDevice.channelEventHandler`, when `MessageFromAntType.CHANNEL_EVENT` reports `EventCode.RX_SEARCH_TIMEOUT` or `EventCode.CHANNEL_CLOSED`, if `!isShutDown` and `antChannel != null`, the event handler SHALL dispatch a channel re-open request (`antChannel.open()`) via `handler`.
  - **REQ-CON-032.18.2** (*Tracking Mode Channel-Close Reconnect (consolidated from `REQ-CON-039`) — Clause 2*): This re-open SHALL occur regardless of whether `isSearching` is true or false, allowing the radar channel to automatically recover and resume tracking after a 25-second slave search timeout or transient radio drop.
  - **REQ-CON-032.19** (*Shutdown Guard on Late-Arriving Messages (consolidated from `REQ-CON-039`)*): Once `shutDown()` has been invoked (`isShutDown == true`), all callbacks posted to `handler` and any late-arriving ANT messages SHALL be dropped immediately without modifying state, touching sensors, or re-opening `antChannel`.
  - **REQ-CON-032.20.1** (*Stable Track Identity via Range-Continuity Matching (consolidated from `REQ-CON-040`)*): In `ANTBikeRadarDevice.kt`, incoming targets decoded from Data Pages `0x30` and `0x31` SHALL NOT use raw slot indices (`baseId + i`) as persistent track IDs.
  - **REQ-CON-032.20.2** (*Stable Track Identity via Range-Continuity Matching (consolidated from `REQ-CON-040`) — Clause 2*): The device SHALL maintain an active track registry and associate incoming targets to existing tracks using range-continuity matching: an incoming target matches an unassigned active track if its range $r_{new} \in [r_{old} - 16.0\text{ m}, r_{old} + 4.0\text{ m}]$, selecting the candidate with minimal $|r_{new} - r_{old}|$.
  - **REQ-CON-032.20.3** (*Stable Track Identity via Range-Continuity Matching (consolidated from `REQ-CON-040`) — Clause 3*): Unmatched incoming targets SHALL be assigned a novel unique `trackId`.
  - **REQ-CON-032.20.4** (*Stable Track Identity via Range-Continuity Matching (consolidated from `REQ-CON-040`) — Clause 4*): Unmatched active tracks from the reporting page bank SHALL be removed.
  - **REQ-CON-032.20.5** (*Stable Track Identity via Range-Continuity Matching (consolidated from `REQ-CON-040`) — Clause 5*): When a closer vehicle passes and slot indices shift, trailing vehicles SHALL retain their unique track ID, ensuring `RadarWindowAggregator` increments vehicle pass count strictly once per passing vehicle.
  - **REQ-CON-032.21.1** (*0-Bin Target Ingestion ($< 3.125\text{ m}$ Range) (consolidated from `REQ-CON-040`)*): In `ANTBikeRadarDevice.kt`, targets with `threatLevelBits > 0` and `rawRange == 0` SHALL be accepted as valid targets at $0.0\text{ m}$ distance rather than dropped by a defensive `rawRange > 0` filter.
  - **REQ-CON-032.21.2** (*0-Bin Target Ingestion ($< 3.125\text{ m}$ Range) (consolidated from `REQ-CON-040`) — Clause 2*): Targets at $0.0\text{ m}$ with lateral offset SHALL satisfy the longitudinal proximity threshold ($\le 3.0\text{ m}$), enabling `minPassingLateral` to be latched in `RadarWindowAggregator`.
  - **REQ-CON-032.22.1** (*1,000 ms Window Latch Preservation for Passing Distance (consolidated from `REQ-CON-040`)*): In `RadarWindowAggregator.kt`, `latchedPassingDistance` SHALL be timestamped upon vehicle exit and preserved across successive frames for the duration of the 1,000 ms rolling latch window (`WINDOW_DURATION_MS = 1000L`).
  - **REQ-CON-032.22.2** (*1,000 ms Window Latch Preservation for Passing Distance (consolidated from `REQ-CON-040`) — Clause 2*): Calling `sampleAndResetWindow(nowMs)` within 1,000 ms of target exit SHALL return `latchedPassingDistance` non-null.
  - **REQ-CON-032.22.3** (*1,000 ms Window Latch Preservation for Passing Distance (consolidated from `REQ-CON-040`) — Clause 3*): `latchedPassingDistance` SHALL decay to `null` strictly when `nowMs - latchedPassingDistanceTimestampMs > WINDOW_DURATION_MS`.
  - **REQ-CON-032.23** (*1 Hz Driver Gating for Scalar Metric Sampling (consolidated from `REQ-CON-040`)*): In both `ANTBikeRadarDevice.kt` and `BTLERadarDevice.java`, invocation of `sampleAndResetWindow()` and scalar sensor `.newValue()` updates SHALL be gated on a 1-second cadence ($\Delta t \ge 1000\text{ ms}$) rather than executed per high-rate (4–8 Hz) packet.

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

### REQ-CON-041: Concurrent Radar Source Arbitration & Multi-Transport State Decoupling [Verified]
- **Tests**: `TST-CON-041`
- **System Requirement(s)**: `SYSREQ-TRK-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `RadarState.kt`, `RadarStateRepository.kt`, `ANTBikeRadarDevice.kt`, `BTLERadarDevice.java`
- **Rationale**: Dual-protocol cycling rearview radars (e.g., Garmin Varia RTL515, RearVue 820) broadcast telemetry over Bluetooth LE and ANT+ concurrently. If a cyclist pairs both transports in the application, unarbitrated updates in `RadarStateRepository` cause high-frequency target clobbering, jitter in Cockpit overlays, and erroneous disconnect alerts when one transport experiences transient packet starvation while the other is healthy. Furthermore, drivers inspecting global state for link health misreport their own connectivity. The system must establish deterministic source priority arbitration (`BLE` > `ANT_PLUS`), isolate watchdog disconnect states, provide per-source state inspection, and scope driver link telemetry strictly to its own transport (ATT-7575, updated ATT-8672, Parent Epic ATT-1286, extending `REQ-CON-028` and `REQ-CON-032`).
- **Description**:
  - **REQ-CON-041.1.1** (*RadarSource Classification & Priority Hierarchy*): The system SHALL define `RadarSource` enum (`NONE`, `ANT_PLUS`, `BLE`) with priority order `BLE` (3) > `ANT_PLUS` (2) > `NONE` (0).
  - **REQ-CON-041.1.2** (*RadarSource Classification & Priority Hierarchy — Clause 2*): Every `RadarState` published SHALL include `source: RadarSource`.
  - **REQ-CON-041.2.1** (*Active Source Arbitration & Clashing Prevention*): In `RadarStateRepository`, updates from a lower-priority source SHALL NOT overwrite the active prioritized source's `targets` or `connectionState` while the active prioritized source remains in `CONNECTED` state and has received updates within 3,500 ms.
  - **REQ-CON-041.2.2** (*Active Source Arbitration & Clashing Prevention — Clause 2*): When both `BLE` and `ANT_PLUS` drivers are connected and receiving packets, `RadarStateRepository.radarState` SHALL exclusively emit telemetry from the higher-priority `BLE` stream.
  - **REQ-CON-041.3.1** (*Watchdog Collision & Disconnect Isolation*): If a secondary or subordinate radar source times out (watchdog fires with `DISCONNECTED_ERROR`), `RadarStateRepository` SHALL ignore the error state while the active prioritized source remains `CONNECTED`, strictly preventing false disconnect flashes or target erasure in Cockpit overlays.
  - **REQ-CON-041.3.2** (*Watchdog Collision & Disconnect Isolation — Clause 2*): If the active prioritized source disconnects (`DISCONNECTED` or `DISCONNECTED_ERROR`), `RadarStateRepository` SHALL failover immediately to any connected secondary source (e.g. `ANT_PLUS`), or transition to disconnected if no other source is active.
  - **REQ-CON-041.4.1** (*Per-Source State Inspection & Driver isReceivingData Isolation*): `RadarStateRepository` SHALL expose `getState(source: RadarSource): RadarState` returning the isolated state of the specified transport.
  - **REQ-CON-041.4.2** (*Per-Source State Inspection & Driver isReceivingData Isolation — Clause 2*): In `ANTBikeRadarDevice.kt`, `isReceivingData()` SHALL query `RadarStateRepository.getState(RadarSource.ANT_PLUS).connectionState == RadarConnectionState.CONNECTED`, strictly isolating ANT+ link status from concurrent BLE activity.
  - **REQ-CON-041.5.1** (*Per-Instance BLE GATT Connection Qualification (consolidated from `REQ-CON-044`)*): `BTLERadarDevice.isReceivingData()` SHALL verify that *this specific device instance* has an active GATT connection and discovered services via `super.isReceivingData()` (`mState == State.CONNECTED_WITH_SERVICE`), in conjunction with `RadarStateRepository.getState(RadarSource.BLE).getConnectionState() == RadarConnectionState.CONNECTED`.
  - **REQ-CON-041.5.2** (*Per-Instance BLE GATT Connection Qualification (consolidated from `REQ-CON-044`) — Clause 2*): When multiple `BTLERadarDevice` instances are paired, an active connection on one peripheral SHALL NOT cause disconnected or powered-off peer instances to return `true`.
  - **REQ-CON-041.6** (*Fail-Safe Watchdog Starvation Preservation (consolidated from `REQ-CON-044`)*): If the underlying GATT connection of a `BTLERadarDevice` remains open but incoming packet flow ceases (triggering the 3.5s packet-starvation watchdog and setting `RadarConnectionState.DISCONNECTED_ERROR`), `isReceivingData()` SHALL evaluate to `false` via the conjunction with `RadarStateRepository`.
  - **REQ-CON-041.7.1** (*Per-Instance ANT+ Radar Packet Reception Gating (consolidated from `REQ-CON-044`)*): `ANTBikeRadarDevice.isReceivingData()` SHALL verify that *this specific device instance* has received valid radar broadcast packets within the active watchdog timeout window (`WATCHDOG_TIMEOUT_MS = 3500L`), in conjunction with `RadarStateRepository.getState(RadarSource.ANT_PLUS).connectionState == RadarConnectionState.CONNECTED`.
  - **REQ-CON-041.7.2** (*Per-Instance ANT+ Radar Packet Reception Gating (consolidated from `REQ-CON-044`) — Clause 2*): When multiple ANT+ radars are configured, a live broadcast stream on one device SHALL NOT cause a silent peer ANT+ radar to report `isReceivingData() == true`.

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

---

## 2. Rearview Radar Tail Light Control & Safety Automation
*BLE and ANT+ tail light mode control, Smart Auto mode automation, deceleration brake-light actuation, and cockpit quick-switch controls.*

### REQ-CON-031: BLE Radar Tail Light Mode Control, Smart Auto Persistence & Quick-Switch Unification [Verified]
- **Tests**: `TST-CON-031`, `TST-CON-047`
- **System Requirement(s)**: `SYSREQ-TRK-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `BTLERadarDevice.java`, `RearVueLightModeCodec.kt`, `MyBTLEDevice.java`, `BluetoothConstants.java`, `RadarLightController.kt`, `RadarLightMode.kt`, `RadarEdgeOverlay.kt`, `RadarSettingsSection.kt`, `TuningPreferencesDataStore.kt`, `TrackerService.java`, `RadarLightQuickSwitchSheet.kt`, `EditDeviceDialog.kt`, `strings_radar.xml`, `tools/ble_radar_simulator.py`
- **Rationale**: Garmin Varia radar tail lights (e.g. RearVue 820, RTL515, RTL516) expose tail light mode control. On next-generation RearVue 820 hardware, control operates over dedicated Control Service `6a4e2f00-667b-11e3-949a-0800200c9a66` (write+indicate characteristic `6a4e2f11-667b-11e3-949a-0800200c9a66`, notify characteristic `6a4e2f14-667b-11e3-949a-0800200c9a66`), while legacy units expose characteristic `6a4e3202-667b-11e3-949a-0800200c9a66` on service `6a4e3200-667b-11e3-949a-0800200c9a66`. Cyclists require on-the-fly handlebar switching of tail light modes without reaching behind the saddle, bidirectional sync of physical device button presses, unified preference persistence remembering active operating state (Automatik vs. explicit mode) across rides, seamless transition without trapping automation, and automated workout start/finish lighting control to preserve peripheral battery and prevent riding without active lighting (ATT-5102, ATT-6707, ATT-7545, ATT-7540, ATT-7538, ATT-7991, ATT-7737, ATT-10710, Parent Epic ATT-1286, extending `REQ-CON-028`, `REQ-CON-029`, and `REQ-CON-030`). Field testing (`ATT-10710`) confirmed RearVue 820 persistent taillight mode selection uses 3-byte `07 01 <mode>` (`1=SOLID..5=OFF`) rather than transient `06 09 01 TT` overrides, and `6a4e2f14` status notifications decode from slot index `data[1]` (`0..4`) rather than ambiguous `data[3] == 0x01`.
- **Description**:
  - **REQ-CON-031.1.1** (*BLE Light Control Discovery, `6a4e2f11` CCCD Handshake, StVZO Detection & Serialized Queue Routing*): Upon service discovery on `BTLERadarDevice`, the system SHALL discover dedicated Control Service `6a4e2f00` (characteristics `6a4e2f11` for `(WRITE, INDICATE)` control and `6a4e2f14` for notifications) when present, falling back to legacy characteristic `6a4e3202` on service `6a4e3200` when absent.
  - **REQ-CON-031.1.2** (*BLE Light Control Discovery, `6a4e2f11` CCCD Handshake, StVZO Detection & Serialized Queue Routing — Clause 2*): When service `6a4e2f00` is present, `BTLERadarDevice` SHALL register light control capabilities, enable local notifications and subscribe to `0x2902` CCCD on **`6a4e2f11`** (`ENABLE_INDICATION_VALUE` if `PROPERTY_INDICATE` else `ENABLE_NOTIFICATION_VALUE`) *before* dispatching any control writes, and subscribe to `6a4e2f14` CCCD notifications.
  - **REQ-CON-031.1.3** (*BLE Light Control Discovery, `6a4e2f11` CCCD Handshake, StVZO Detection & Serialized Queue Routing — Clause 3*): The device SHALL discover Device Information service `0x180A` and read characteristic `0x2A24` (Model Number string) on connection.
  - **REQ-CON-031.1.4** (*BLE Light Control Discovery, `6a4e2f11` CCCD Handshake, StVZO Detection & Serialized Queue Routing — Clause 4*): When the Model Number string matches StVZO-certified hardware (e.g., `010-03180-10`, `RTL516`), the device SHALL set `isStvzo = true`.
  - **REQ-CON-031.1.5** (*BLE Light Control Discovery, `6a4e2f11` CCCD Handshake, StVZO Detection & Serialized Queue Routing — Clause 5*): On connect or reconnect, `BTLERadarDevice` SHALL read/subscribe `6a4e2f11` and `6a4e2f14` (or legacy `6a4e3202`) to reflect physical light state, handle `6a4e2f11` indication/response frames in `onOtherCharacteristicUpdate()`, and re-apply the active workout light mode upon mid-ride reconnect strictly after `6a4e2f11` CCCD subscription is queued.
  - **REQ-CON-031.2.1** (*Property-Aware Tail Light Mode Command Mapping, Write Status Propagation, StVZO Pruning & Gated Mutation*): The system SHALL support `RadarLightMode` states (`OFF`, `DAY_FLASH`, `NIGHT_FLASH`, `SOLID`, `PELOTON`).
  - **REQ-CON-031.2.2** (*Property-Aware Tail Light Mode Command Mapping, Write Status Propagation, StVZO Pruning & Gated Mutation — Clause 2*): When `6a4e2f11` is active, mode changes SHALL dispatch the 3-byte persistent taillight mode command `07 01 <mode>` where `<mode>` is `0x01` (SOLID), `0x02` (PELOTON), `0x03` (NIGHT_FLASH), `0x04` (DAY_FLASH), or `0x05` (OFF), logging each outbound write unconditionally at `Log.i` with raw hex and target mode.
  - **REQ-CON-031.2.3** (*Property-Aware Tail Light Mode Command Mapping, Write Status Propagation, StVZO Pruning & Gated Mutation — Clause 3*): Both `BTLERadarDevice` and `MyBTLEDevice.WriteCharacteristicOp` SHALL select write type strictly from characteristic properties: `WRITE_TYPE_DEFAULT` (GATT Write Request, preserving SMP `GATT_INSUFFICIENT_AUTHENTICATION` bonding elevation) whenever `(properties & PROPERTY_WRITE) != 0`, and `WRITE_TYPE_NO_RESPONSE` ONLY when `(properties & PROPERTY_WRITE) == 0 && (properties & PROPERTY_WRITE_NO_RESPONSE) != 0` (such as legacy `6a4e3202`).
  - **REQ-CON-031.2.4** (*Property-Aware Tail Light Mode Command Mapping, Write Status Propagation, StVZO Pruning & Gated Mutation — Clause 4*): When legacy `6a4e3202` is active, mode changes SHALL dispatch a 1-byte command `mode.getCommandByte()`.
  - **REQ-CON-031.2.5** (*Property-Aware Tail Light Mode Command Mapping, Write Status Propagation, StVZO Pruning & Gated Mutation — Clause 5*): `MyBTLEDevice.onCharacteristicWrite()` SHALL propagate `(gatt, characteristic, status)` to `BTLERadarDevice` via a subclass hook (`onCharacteristicWriteCompleted`).
  - **REQ-CON-031.2.6** (*Property-Aware Tail Light Mode Command Mapping, Write Status Propagation, StVZO Pruning & Gated Mutation — Clause 6*): On `status != BluetoothGatt.GATT_SUCCESS`, `BTLERadarDevice` SHALL log the failure status, verify/initiate bonding if `status == BluetoothGatt.GATT_INSUFFICIENT_AUTHENTICATION`, and reconcile/roll back optimistic `mLastConfiguredLightMode` and `RadarLightController` state cleanly rather than silently masking write rejection until `6a4e2f14` snaps back to `OFF`.
  - **REQ-CON-031.2.7** (*Property-Aware Tail Light Mode Command Mapping, Write Status Propagation, StVZO Pruning & Gated Mutation — Clause 7*): Physical button press notifications and status frames on `6a4e2f14` formatted as 4-byte frames `01 [slot] ff [type]` SHALL be decoded primarily via the 0-based slot byte `data[1]` (`0x00` SOLID, `0x01` PELOTON, `0x02` NIGHT_FLASH, `0x03` DAY_FLASH, `0x04` OFF, never misinterpreting `data[3] == 0x01` as SOLID while rejecting 2-byte ACKs and 10/11-byte config blobs), logged unconditionally at `Log.i` with raw hex and disposition, and reconciled in thread-safe order via `RadarLightController.updateHardwareLightMode(mode)` while preserving confirmed or optimistic user selection during verified hardware transitions.
  - **REQ-CON-031.2.8** (*Property-Aware Tail Light Mode Command Mapping, Write Status Propagation, StVZO Pruning & Gated Mutation — Clause 8*): When connected to StVZO-certified hardware, flashing modes (`DAY_FLASH`, `NIGHT_FLASH`, `PELOTON`) SHALL be pruned automatically from user selection, exposing only legal steady modes (`SOLID`, `OFF`).
  - **REQ-CON-031.2.9** (*Property-Aware Tail Light Mode Command Mapping, Write Status Propagation, StVZO Pruning & Gated Mutation — Clause 9*): `RadarLightController.setLightMode()` SHALL mutate `_currentMode` and `RadarStateRepository` strictly when `dispatched == true` (or confirmed by GATT).
  - **REQ-CON-031.3.1** (*Cockpit Quick-Switch Bottom Sheet & Automatik Selection*): Tapping the radar status badge in `RadarEdgeOverlay` SHALL display a modal quick-switch bottom sheet (`RadarLightQuickSwitchSheet.kt`) presenting `Automatik` (`R.string.radar_light_control_mode_smart`) as the first selectable option followed by available physical light modes, with live active state indication for both the user selection (`isAutoMode`) and the live underlying mode (`currentMode`).
  - **REQ-CON-031.3.2** (*Cockpit Quick-Switch Bottom Sheet & Automatik Selection — Clause 2*): Selecting `Automatik` SHALL clear manual override, activate `SmartRadarLightEngine` evaluation, and persist `isAutoMode = true`.
  - **REQ-CON-031.3.3** (*Cockpit Quick-Switch Bottom Sheet & Automatik Selection — Clause 3*): Selecting an explicit physical mode SHALL set `isAutoMode = false`, persist the mode to `radarLightDefaultMode`, and dispatch the mode to hardware without permanently trapping the user in manual mode.
  - **REQ-CON-031.3.4** (*Cockpit Quick-Switch Bottom Sheet & Automatik Selection — Clause 4*): On radar devices without light control, the sheet SHALL present only audio snooze controls.
  - **REQ-CON-031.3.5** (*Cockpit Quick-Switch Bottom Sheet & Automatik Selection — Clause 5*): Inactive mode indicators SHALL use `MaterialTheme.colorScheme.outline`, accompanied by Light, Dark, and StVZO `@Preview` composables.
  - **REQ-CON-031.4.1** (*Workout Lifecycle Lighting Automation & Safety Pause Preservation*): `TrackerService` and `RadarLightController` SHALL govern tail light activation via persisted user selection (`isAutoMode` and `radarLightDefaultMode`); In pre-workout `READY` or active `TRACKING`, mode selections persist immediately to `TuningPreferencesDataStore`.
  - **REQ-CON-031.4.2** (*Workout Lifecycle Lighting Automation & Safety Pause Preservation — Clause 2*): On cycling workout start or resume (`onWorkoutStarted`, `onWorkoutResumed`) when `isAutoMode == true`, the system SHALL start `SmartRadarLightEngine` automatically without dispatching conflicting fixed modes.
  - **REQ-CON-031.4.3** (*Workout Lifecycle Lighting Automation & Safety Pause Preservation — Clause 3*): On cycling workout start or resume (`onWorkoutStarted`, `onWorkoutResumed`) when `isAutoMode == false`, the system SHALL command the persisted `radarLightDefaultMode` whenever it is not `OFF`.
  - **REQ-CON-031.4.4** (*Workout Lifecycle Lighting Automation & Safety Pause Preservation — Clause 4*): During workout **Pause**, the system SHALL strictly preserve active tail light illumination and NEVER extinguish the rear safety light.
  - **REQ-CON-031.4.5** (*Workout Lifecycle Lighting Automation & Safety Pause Preservation — Clause 5*): On explicit workout finish/stop (`onWorkoutStopped` / `handleActionStop`), the system SHALL command `RadarLightMode.OFF` synchronously *before* unbinding `BANALService`, stopping sensor listeners and disconnecting light **without overwriting** or erasing the user's persisted lighting preference for subsequent workouts.
  - **REQ-CON-031.4.6** (*Workout Lifecycle Lighting Automation & Safety Pause Preservation — Clause 6*): `RadarLightController` SHALL use synchronously cached preferences without spawning unstructured background coroutines or accessing `context.filesDir` (Coding Standards §5.5).
  - **REQ-CON-031.5.1** (*Unified Preference Persistence, Migration, Expert Settings Retirement & EditDeviceDialog UI Consistency*): `TuningPreferencesDataStore` SHALL persist radar tail light preference as a unified selection model: `isAutoMode: Boolean` (defaulting to `true` on fresh installations) and `radarLightDefaultMode: RadarLightMode` (defaulting to `DAY_FLASH`), with reactive flows `radarLightIsAutoFlow` and `radarLightDefaultModeFlow`.
  - **REQ-CON-031.5.2** (*Unified Preference Persistence, Migration, Expert Settings Retirement & EditDeviceDialog UI Consistency — Clause 2*): DataStore deserialization SHALL seamlessly migrate legacy preferences: legacy `SMART_AUTOMATION` maps to `isAutoMode = true`; legacy `FIXED_WORKOUT_MODE` maps to `isAutoMode = false` with existing `radarLightDefaultMode` preserved; legacy `MANUAL` maps to `isAutoMode = false` with `radarLightDefaultMode = OFF` (or last explicit mode).
  - **REQ-CON-031.5.3** (*Unified Preference Persistence, Migration, Expert Settings Retirement & EditDeviceDialog UI Consistency — Clause 3*): In compliance with Design Guidelines §3.2 (single unambiguous configuration surface), `RadarSettingsSection.kt` SHALL retire the redundant 3-way `Rücklicht-Steuerung` segmented button row and conditional `Lichtmodus` dropdown, while strictly retaining the `Bremslicht-Erkennung` (`radarBrakeLightEnabled`) toggle.
  - **REQ-CON-031.5.4** (*Unified Preference Persistence, Migration, Expert Settings Retirement & EditDeviceDialog UI Consistency — Clause 4*): `EditDeviceDialog.kt` (`RadarLightControlSection`) SHALL provide parity with `RadarLightQuickSwitchSheet.kt`, exposing `Automatik` as the first selectable option alongside physical modes with live active state indication bound consistently to `RadarLightController.isAutoMode` and `RadarLightController.currentMode` via `collectAsStateWithLifecycle()`, dispatching selection immediately to `RadarLightController` without dirtying device draft state and reflecting active hardware state upon dialog close and reopen.
  - **REQ-CON-031.6** (*BLE Peripheral Simulator Light State Fidelity*): `tools/ble_radar_simulator.py` (`RadarControlWriteCharacteristic` on `6a4e2f11`, and `tools/replay_workout.py`) SHALL faithfully expose GATT flags `['write', 'indicate']` (never `write-without-response`), enforce `6a4e2f11` CCCD subscription before accepting control writes, accept persistent 3-byte `07 01 <mode>` (`1..5`, indicating `[0x20, 0x07, 0x01]`) alongside legacy `06 09 01 TT`, and emit authentic 4-byte `6a4e2f14` slot notifications `[0x01, slot, 0xFF, rearvue_mode]` with 0-based `slot` (`0..4`) (in-app `RadarTrafficSimulator` retired in `ATT-8672`).
  - **REQ-CON-031.7** (*9-Language Localization Parity*): All light mode names, dialog titles, and settings strings in `strings_radar.xml` SHALL maintain 100% key and format parity across EN, DE, ES, FR, IT, JA, NL, PL, PT (zero inline emojis).
  - **REQ-CON-031.8.1** (*StVZO-Aware Debounced Hardware Mode Cycling & Reactive State Separation*): `RadarLightController` and `RadarState` SHALL expose two distinct observable state streams: `isAutoMode` (`Boolean`, indicating whether `Automatik` is the active user selection) and `currentMode` (`RadarLightMode`, representing the live physical operating mode on the tail light including `SmartRadarLightEngine` escalations and transient brake overrides).
  - **REQ-CON-031.8.2** (*StVZO-Aware Debounced Hardware Mode Cycling & Reactive State Separation — Clause 2*): `RadarLightController.cycleNextMode()` SHALL step through valid modes matching the quick-switch grid order (`ATT-8674`, refining `ATT-8456`): Non-StVZO `OFF` -> `AUTO` -> `PELOTON` -> `SOLID` -> `NIGHT_FLASH` -> `DAY_FLASH` -> `OFF`; StVZO (`isStvzo == true`) `OFF` -> `AUTO` -> `SOLID` -> `OFF`.
  - **REQ-CON-031.8.3** (*StVZO-Aware Debounced Hardware Mode Cycling & Reactive State Separation — Clause 3*): `cycleNextMode()` SHALL update UI-observable target state immediately on each invocation, while debouncing outbound hardware commands (BLE GATT / ANT+ `0x23`) over a ~400 ms window to coalesce rapid multi-tap sequences and protect the peripheral GATT queue.
  - **REQ-CON-031.9** (*Driver `isAutoMode` Preservation (consolidated from `REQ-CON-046`)*): All 6 `RadarState` emission sites in `BTLERadarDevice.java` (`mWatchdogRunnable`, `startSearching`, `notifyStopSearching`, `configureServices`, `processTargets`, `disconnectFromGatt`) and all 3 sites in `ANTBikeRadarDevice.kt` (`publishTargets`, `onWatchdogTimeout`, `shutDown`) SHALL propagate the current `isAutoMode` flag without resetting manual overrides to `true`.
  - **REQ-CON-031.10.1** (*Cross-Source Control-State Sync & Failover Continuity (consolidated from `REQ-CON-046`)*): `RadarStateRepository` SHALL preserve and synchronize `isAutoMode` (and `audioSnoozeState` per `REQ-CON-042.3`) across `sourceStates` entries during multi-source arbitration and failover (`BLE` <-> `ANT_PLUS`).
  - **REQ-CON-031.10.2** (*Cross-Source Control-State Sync & Failover Continuity (consolidated from `REQ-CON-046`) — Clause 2*): Explicit `RadarLightController.setAutoMode()` transitions SHALL restore `isAutoMode = true`, whereas manual mode overrides keep `SmartRadarLightEngine` automation suspended.
  - **REQ-CON-031.11** (*Repository Isolation & Reset Contract (consolidated from `REQ-CON-046`)*): `RadarStateRepository.reset()` SHALL remain cleanly decoupled from `RadarLightController`, clearing `sourceStates` and resetting `_radarState` to default `RadarState()` without leaking state across unit tests (`REQ-CON-042.3`).
  - **REQ-CON-031.12** (*Compact Non-Scrolling Quick-Switch Layout (consolidated from `REQ-CON-047`)*): `RadarLightQuickSwitchSheet` / `RadarLightQuickSwitchSheetContent` SHALL arrange all light modes (including `Automatik`) and all 4 audio snooze options (`SNOOZE_15M`, `SNOOZE_30M`, `FAST_ONLY`, `REST_OF_RIDE`, plus `Resume Audio` when snoozed) in a compact layout that fits completely within standard smartphone viewports (e.g. Pixel 10) without vertical scroll clipping, while retaining all `RadarLightMode_*` and `RadarSnooze_*` testTags and Light/Dark/StVZO `private` `@Preview`s.
  - **REQ-CON-031.13.1** (*Shared Stateless `RadarLightModeGrid` & Semantic Vector Icons (consolidated from `REQ-CON-047`)*): A single shared, stateless composable `RadarLightModeGrid` alongside `resolveLightVisuals` SHALL reside in `com.atrainingtracker.trainingtracker.ui.components.radar` (`RadarLightModeGrid.kt`) and be invoked identically by BOTH `RadarLightQuickSwitchSheetContent` (keeping Audio Snooze local) and `EditDeviceDialog`'s `RadarLightControlSection` / `RadarLightControlSectionContent` (`0` duplicated dot/segmented-row UI), using semantic vector icons and mode colors (`FlashlightOff`, `Groups`, `FlashlightOn`, `NightlightRound`, `WbSunny` via `TTColor.RadarLightContainer`) and Light/Dark `MaterialTheme.colorScheme` tokens.
  - **REQ-CON-031.13.2** (*Shared Stateless `RadarLightModeGrid` & Semantic Vector Icons (consolidated from `REQ-CON-047`) — Clause 2*): `RadarLightModeGrid` SHALL render the StVZO notice banner (`testTag("RadarLightStvzoNotice")`) when `isStvzo == true`, and a row-major 2-column grid placing `Off (Radar Only)` (`testTag("RadarLightMode_OFF")`) in the top-left slot and `Automatik` / `Smart Auto` (`testTag("RadarLightMode_AUTO")`, with active-mode subtitle gated by `showActiveModeSubtitle: Boolean`: `true` in `RadarLightQuickSwitchSheetContent`; `!isOffline` in `EditDeviceDialog`) in the top-right slot, followed by remaining ascending-intensity physical mode tiles (`testTag("RadarLightMode_${mode.name}")`, `Role.RadioButton`, merged selection semantics), while preserving `RadarLightQuickSwitchSheet*` and `RadarLightButton` (`resolveLightVisuals` delegation) reflection/IF-SWE signatures and adding zero new `internal`/`public` `@Preview`s.
  - **REQ-CON-031.14** (*Unified Quick-Switch & Cycle Mode Order (consolidated from `REQ-CON-047`)*): `RadarLightController.cycleNextMode()`, `RadarLightQuickSwitchSheet` (via `RadarLightModeGrid`), and `EditDeviceDialog` (via `RadarLightModeGrid`) SHALL share the identical canonical order (`Off (Radar Only)` top-left, `Smart Auto` top-right, followed by ascending-intensity light modes): Non-StVZO `OFF` (0 lm) -> `Automatik` -> `PELOTON` (~8 lm) -> `SOLID` (~25 lm) -> `NIGHT_FLASH` (~40 lm) -> `DAY_FLASH` (100 lm) (-> `OFF`); StVZO (`isStvzo == true`) `OFF` -> `Automatik` -> `SOLID` (-> `OFF`); `RadarLightMode.getAvailableModes(false)` retains `[OFF, PELOTON, SOLID, NIGHT_FLASH, DAY_FLASH]` (`getAvailableModes(true)` = `[OFF, SOLID]`).
  - **REQ-CON-031.15.1** (*Localization & Persistence Preservation (consolidated from `REQ-CON-047`)*): All quick-switch and light-mode UI labels SHALL reuse existing 9-locale string resources in `strings_radar.xml` with zero hardcoded string literals.
  - **REQ-CON-031.15.2** (*Localization & Persistence Preservation (consolidated from `REQ-CON-047`) — Clause 2*): `TuningPreferencesDataStore` `.name` persistence, `RadarLightMode.commandByte` wire bytes, and Workout Auto-Switch behavior SHALL remain unchanged across the quick-switch unification.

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

**Invariants**: Non-blocking serialized GATT writes (`6a4e2f11` CCCD before initial `setLightMode`); ~400 ms command debouncing (zero GATT queue flooding); legacy `6a4e3202` `WRITE_TYPE_NO_RESPONSE` preservation; StVZO regulatory compliance; safety illumination during pause stops; fail-safe degradation on radar-only hardware; zero UI layout changes in `EditDeviceDialog.kt` / `RadarSettingsSection.kt`; `ANTBikeLightDevice.kt` untouched; zero SQLite schema modifications; zero MockK crashes in unit tests; `DeadCodeEliminationContractTest` compliance for `private` `@Preview`s; 100% 9-language translation parity (`N/A - no UI strings` added/modified on quick-switch unification).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: `REQ-CON-031.1`, `REQ-CON-031.2`, `REQ-CON-031.3`, `REQ-CON-031.5`, `REQ-CON-031.6`, and `REQ-CON-031.8`, targeting `BTLERadarDevice.java`, `MyBTLEDevice.java`, `RadarLightController.kt`, `RadarLightMode.kt`, `RadarLightQuickSwitchSheet.kt`, `EditDeviceDialog.kt`, and `tools/ble_radar_simulator.py`.
2. *Historical Origin & Commit Trace*: Introduced in Sprint 2026-46.1 via `ATT-5102` (`c1d27049`), refined in `ATT-6707` (`fe09f672`), `ATT-7545` (`6bfac996`), `ATT-7540`, `ATT-7538` (`b645651f`), `ATT-7991` (`c422e1b6`), `ATT-7737` (`60e14c9b`), and `ATT-8456` (ascending intensity mode order).
3. *Root Reason for Existing Formulation*: `c1d27049` listed `RadarLightMode` enum values in arbitrary order (`OFF, DAY_FLASH, NIGHT_FLASH, SOLID, PELOTON`), and `c422e1b6` added `cycleNextMode()` with `DAY_FLASH -> SOLID -> PELOTON -> NIGHT_FLASH -> OFF`; unifying both to ascending intensity (`OFF -> PELOTON -> SOLID -> NIGHT_FLASH -> DAY_FLASH`) eliminates sheet-vs-tap cognitive dissonance. Meanwhile `60e14c9b` established `6a4e2f11` CCCD + `WRITE_TYPE_DEFAULT` + `onCharacteristicWrite()` reconciliation.
4. *Preservation of Core Invariants*: `Automatik` remains first; StVZO pruning strictly removes flashing modes (`OFF`, `SOLID` only); `TuningPreferencesDataStore` persists `.name` (never `.ordinal`); legacy `6a4e3202` `WRITE_TYPE_NO_RESPONSE`, ~400 ms debounce, `commandByte` wire mappings, `ANTBikeLightDevice.kt` path, and 9-language parity remain intact.

### REQ-CON-033: ANT+ Bike Lights Profile (Device Type 0x23) Companion Channel, Connect Handshake & Tail Light Mode Control [Verified]
- **Tests**: `TST-CON-033`
- **System Requirement(s)**: `SYSREQ-TRK-002`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit / Integration
- **Implementation**: `ANTBikeLightDevice.kt`, `AntChannelHelper.kt`, `ANTBikeRadarDevice.kt`, `RadarLightController.kt`, `RadarLightDeviceClient.kt`, `RadarLightMode.kt`
- **Rationale**: Cycling rearview radar tail lights (Garmin Varia RTL515, RTL516, RearVue 820, Magene L508, Bryton Gardia R300L) broadcast radar telemetry over the ANT+ Bike Radar profile (`0x28`), but expose light control and battery status exclusively via the standardized ANT+ Bike Lights profile (Device Type 35 / `0x23`). Cyclists require handlebar mode switching (Day Flash, Night Flash, Solid, Peloton, Off) and automated workout start/stop light control without discovering and pairing duplicate sensors in the database. The system must establish an automated companion channel bound to the paired radar, execute the mandatory 3-step handshake (Data Page `0x21` Connect Command assigning `Light Index = 1`, Data Page `0x22` Mode Command with sequence indexing, and Data Page `0x20` Disconnect Command), and integrate seamlessly into `RadarLightController` (ATT-5103, Parent Epic ATT-1286, extending `REQ-CON-001`, `REQ-CON-031`, and `REQ-CON-032`).
- **Description**:
  - **REQ-CON-033.1.1** (*ANT+ Bike Lights Channel Acquisition & Companion Lifecycle*): `AntChannelHelper` SHALL define Bike Lights constants (`BIKE_LIGHT_DEVICE_TYPE = 35` / `0x23`, `BIKE_LIGHT_CHANNEL_PERIOD = 4084` counts / ~8.02 Hz).
  - **REQ-CON-033.1.2** (*ANT+ Bike Lights Channel Acquisition & Companion Lifecycle — Clause 2*): When an `ANTBikeRadarDevice` connects, it SHALL automatically instantiate and bind an `ANTBikeLightDevice` companion channel on Predefined Network slot 1 (`ANT_PLUS`), RF frequency `57`, Channel Type `BIDIRECTIONAL_SLAVE`, matching the radar's device number.
  - **REQ-CON-033.1.3** (*ANT+ Bike Lights Channel Acquisition & Companion Lifecycle — Clause 3*): Fallback to wildcard search (`ChannelId(0, 35, 0)`) SHALL be triggered strictly upon `EventCode.RX_SEARCH_TIMEOUT` or `EventCode.CHANNEL_CLOSED` (never on non-timeout events), closing the active channel before reconfiguring the channel ID.
  - **REQ-CON-033.1.4** (*ANT+ Bike Lights Channel Acquisition & Companion Lifecycle — Clause 4*): During wildcard search, pairing and connection SHALL be restricted to matching the radar's `antDeviceNumber` and/or verified `manufacturerId` (Page `0x50`), preventing hijacking of third-party lights in group rides.
  - **REQ-CON-033.1.5** (*ANT+ Bike Lights Channel Acquisition & Companion Lifecycle — Clause 5*): The companion light channel SHALL NOT create a duplicate device entry in `DevicesDatabaseManager`.
  - **REQ-CON-033.1.6** (*ANT+ Bike Lights Channel Acquisition & Companion Lifecycle — Clause 6*): On radar teardown or disconnect, the companion channel SHALL release cleanly.
  - **REQ-CON-033.2.1** (*Broadcast Decoding: Page 0x01 (Main Light State) & Page 0x02 (Light Capabilities)*): `ANTBikeLightDevice` SHALL decode Data Page `0x01`: Light Index (`0` = unassociated, `1..63` = assigned index), Light Type (`2` = Tail Light), current Beam/Flash mode (`0x00`=Off, `0x01`=Solid High, `0x05`=Peloton/Solid Low, `0x06`=Night Flash/Slow Flash, `0x07`=Day Flash/Fast Flash), and battery status.
  - **REQ-CON-033.2.2** (*Broadcast Decoding: Page 0x01 (Main Light State) & Page 0x02 (Light Capabilities) — Clause 2*): `ANTBikeLightDevice` SHALL decode Data Page `0x02`: bitmask of supported light modes.
  - **REQ-CON-033.2.3** (*Broadcast Decoding: Page 0x01 (Main Light State) & Page 0x02 (Light Capabilities) — Clause 3*): Discovered capabilities SHALL update `RadarLightController` and `RadarStateRepository`.
  - **REQ-CON-033.3.1** (*Stateful 3-Step Handshake: Connect (Page 0x21), Mode Control (Page 0x22) & Disconnect (Page 0x20)*): *Step 1 (Connect Handshake, Page `0x21`)*: When Data Page `0x01` reports `Light Index == 0` (unassociated), `ANTBikeLightDevice` SHALL transmit an acknowledged Data Page `0x21` message assigning `Light Index = 1`, phone-derived Controller ID, and Light Type `2` (Tail Light).
  - **REQ-CON-033.3.2** (*Stateful 3-Step Handshake: Connect (Page 0x21), Mode Control (Page 0x22) & Disconnect (Page 0x20) — Clause 2*): Mode setting commands SHALL NOT be transmitted until Page `0x01` confirms `Light Index == 1`.
  - **REQ-CON-033.3.3** (*Stateful 3-Step Handshake: Connect (Page 0x21), Mode Control (Page 0x22) & Disconnect (Page 0x20) — Clause 3*): *Step 2 (Mode Settings Command, Page `0x22`)*: Upon receiving confirmation that `Light Index == 1`, `ANTBikeLightDevice` SHALL transmit acknowledged Data Page `0x22` containing `Light Index = 1`, incrementing sequence number, and the target mode byte mapped from `RadarLightMode` (`OFF = 0x00`, `SOLID = 0x01`, `PELOTON = 0x05`, `NIGHT_FLASH = 0x06`, `DAY_FLASH = 0x07`).
  - **REQ-CON-033.3.4** (*Stateful 3-Step Handshake: Connect (Page 0x21), Mode Control (Page 0x22) & Disconnect (Page 0x20) — Clause 4*): Applied mode state SHALL NOT update on initial queueing.
  - **REQ-CON-033.3.5** (*Stateful 3-Step Handshake: Connect (Page 0x21), Mode Control (Page 0x22) & Disconnect (Page 0x20) — Clause 5*): Mode confirmation SHALL be gated on radio ACK (`EventCode.TRANSFER_TX_COMPLETED`) or Data Page `0x01` broadcast.
  - **REQ-CON-033.3.6** (*Stateful 3-Step Handshake: Connect (Page 0x21), Mode Control (Page 0x22) & Disconnect (Page 0x20) — Clause 6*): *Step 3 (Disconnect Release, Page `0x20`)*: Upon sensor teardown or workout finalization, `ANTBikeLightDevice` SHALL transmit acknowledged Data Page `0x20` with `Light Index = 1` and Controller ID to release the peripheral back to unassociated state.
  - **REQ-CON-033.4.1** (*Unified `RadarLightController` Abstraction*): `RadarLightController` SHALL decouple from concrete `BTLERadarDevice` via a common interface (`RadarLightDeviceClient`).
  - **REQ-CON-033.4.2** (*Unified `RadarLightController` Abstraction — Clause 2*): Both BLE (`BTLERadarDevice`) and ANT+ (`ANTBikeLightDevice`) SHALL register as active light clients, ensuring identical operation for Cockpit quick-switch bottom sheets, workout auto-switch (`ATT-5102`), and traffic alerts.
  - **REQ-CON-033.5** (*Fail-Safe Channel Isolation & Radar Telemetry Non-Interference*): Acknowledged transmissions, retries, and companion channel unavailability (e.g. radar-only models such as Garmin Varia RVR315) SHALL execute asynchronously without blocking or degrading `ANTBikeRadarDevice` radar target parsing (Pages `0x30`/`0x31`) or the 3.5s starvation watchdog.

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
- **Rationale**: Cyclists need their radar tail light to adapt dynamically to lighting conditions (daylight, tunnels, dusk, night) and approaching traffic threats without manual distraction. At night, lights must alert drivers without blinding them (anti-glare cap preventing 100 lm flash), while tunnels demand rapid activation (< 2s) from daytime modes. Ambient sensors on smartphones in jersey pockets or with screens turned off experience total darkness and must not falsely trigger tunnel modes. The system must establish a robust smart lighting engine utilizing pocket/screen-off sensor gating, astronomical solar elevation fallback, 3-stage threat escalation, and $\ge 1.5\text{ s}$ command rate-limiting (ATT-5104, Parent Epic ATT-1286, extending `REQ-CON-031`, `REQ-CON-032`, and `REQ-CON-033`).
- **Description**:
  - **REQ-CON-034.1.1** (*Sensor Gating & Pocket/Screen-Off Protection*): Ambient illuminance from `Sensor.TYPE_LIGHT` SHALL be processed ONLY when `PowerManager.isInteractive` is `true` (screen ON) AND `Sensor.TYPE_PROXIMITY` indicates `FAR` (or unoccluded).
  - **REQ-CON-034.1.2** (*Sensor Gating & Pocket/Screen-Off Protection — Clause 2*): When the screen is OFF or proximity indicates `NEAR` (e.g. phone stowed in a jersey pocket or bag), the engine SHALL ignore ambient light values and fall back to astronomical solar elevation for environmental profile determination.
  - **REQ-CON-034.2.1** (*Astronomical Solar Elevation Fallback*): `SolarElevationCalculator` SHALL compute the solar elevation angle $\alpha$ based on current GPS coordinates (`LATITUDE`, `LONGITUDE`) and epoch timestamp.
  - **REQ-CON-034.2.2** (*Astronomical Solar Elevation Fallback — Clause 2*): The system SHALL classify solar elevation as `DAY` when $\alpha \ge -3.0^\circ$ and `DUSK_NIGHT` when $\alpha < -3.0^\circ$.
  - **REQ-CON-034.3.1** (*Fast Tunnel Detection & Illuminance Hysteresis*): When sensor gating permits, a sudden drop in illuminance from $> 1000\text{ lx}$ to $< 50\text{ lx}$ sustained for $\ge 1.5\text{ s}$ SHALL immediately trigger tunnel mode (`SOLID` or `NIGHT_FLASH`), activating within $2\text{ s}$.
  - **REQ-CON-034.3.2** (*Fast Tunnel Detection & Illuminance Hysteresis — Clause 2*): Recovery back to daytime profile SHALL require illuminance $> 300\text{ lx}$ sustained for a $10\text{ s}$ hysteresis window.
  - **REQ-CON-034.4.1** (*3-Stage Threat Escalation Matrix — Night/Dusk Anti-Glare Cap*): Under the Night/Dusk profile, `SmartRadarLightEngine` SHALL map threat stages to `PELOTON` (8 lm, non-dazzling) at Stage 0 (`NONE`), `SOLID` (25 lm) at Stage 1 (`APPROACHING`), and `NIGHT_FLASH` (40 lm, strictly capped with `DAY_FLASH` 100 lm prohibited at night to prevent blinding approaching motorists) at Stage 2 (`FAST_APPROACHING` or vehicle `IN_RIDER_LANE` with low clearance).
  - **REQ-CON-034.4.2** (*3-Stage Threat Escalation Matrix — Daytime Profile*): Under the Daytime profile, `SmartRadarLightEngine` SHALL map threat stages to `OFF` (or `PELOTON`) at Stage 0 (`NONE`), `SOLID` or `DAY_FLASH` at Stage 1 (`APPROACHING`), and `DAY_FLASH` (100 lm) at Stage 2 (`FAST_APPROACHING` or low-clearance in-lane threat).
  - **REQ-CON-034.5.1** (*Command Rate-Limiting & Post-Pass Cooldown Hysteresis*): Dispatched mode transitions via `RadarLightController` SHALL enforce a minimum interval of $\ge 1.5\text{ s}$ between hardware writes to protect BLE and ANT+ message queues.
  - **REQ-CON-034.5.2** (*Command Rate-Limiting & Post-Pass Cooldown Hysteresis — Clause 2*): Following threat de-escalation back to `NONE`, the engine SHALL enforce a $3\text{--}5\text{ s}$ cooldown hysteresis before stepping down to Stage 0.
  - **REQ-CON-034.6.1** (*Settings Preference, Mode Integration & 9-Language Localization Parity*): Smart light automation SHALL be integrated into the unified `RadarLightControlMode.SMART_AUTOMATION` setting in `TuningPreferencesDataStore`.
  - **REQ-CON-034.6.2** (*Settings Preference, Mode Integration & 9-Language Localization Parity — Clause 2*): Legacy preference `radarSmartLightAutomation` SHALL be migrated seamlessly and retained for downgrade compatibility.
  - **REQ-CON-034.6.3** (*Settings Preference, Mode Integration & 9-Language Localization Parity — Clause 3*): `RadarSettingsSection.kt` and mode descriptions SHALL maintain 100% localization parity across EN, DE, ES, FR, IT, JA, NL, PL, PT.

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
- **Implementation**: `BTLERadarDevice.java`, `SmartBrakeLightDetector.kt`, `RadarLightController.kt`, `RadarLightMode.kt`, `TuningPreferencesDataStore.kt`, `RadarSettingsSection.kt`, `strings_radar.xml`
- **Rationale**: Cycling radar tail lights lacking internal brake sensors (e.g. Garmin Varia RTL515, RTL516, RTL510, Bryton Gardia R300L, Magene L508) cannot warn approaching traffic or group ride partners during emergency or sudden braking. Smartphone devices mounted on handlebars or carried during rides feature high-frequency IMU sensors (`Sensor.TYPE_LINEAR_ACCELERATION`, `Sensor.TYPE_GRAVITY`) and GPS/wheel-speed telemetry. The system provides an automated software brake-light trigger that fuses linear deceleration and attitude compensation, rejects road shocks/potholes, immediately overrides tail light rate-limiting with high-visibility illumination (`SOLID` or `DAY_FLASH`), preserves a 2.0s hold window, and automatically bypasses when radar hardware with onboard brake sensing (Garmin Varia RearVue 820) is detected (ATT-5121, Parent Epic ATT-1286, extending `REQ-CON-031`, `REQ-CON-033`, and `REQ-CON-034`).
- **Description**:
  - **REQ-CON-035.1.1** (*Sensor Fusion Deceleration Trigger & Sustained Threshold*): `SmartBrakeLightDetector` SHALL process 3-axis linear acceleration from `Sensor.TYPE_LINEAR_ACCELERATION` ($\vec{a}_{\text{lin}}$) attitude-compensated using `Sensor.TYPE_GRAVITY` ($\hat{g}$), projecting forward longitudinal deceleration $a_{\text{long}} = \vec{a}_{\text{lin}} \cdot \hat{f}$ along the travel axis.
  - **REQ-CON-035.1.2** (*Sensor Fusion Deceleration Trigger & Sustained Threshold — Clause 2*): A Brake Event SHALL be triggered when forward deceleration $a \le -2.0\text{ m/s}^2$ is sustained continuously for $\ge 250\text{ ms}$ while current riding speed $v \ge 2.5\text{ m/s}$ ($9\text{ km/h}$) and speed derivative $dv/dt \le 0$.
  - **REQ-CON-035.2** (*Pothole & Vertical Shock Rejection*): High-frequency vertical acceleration spikes ($|a_v| = |\vec{a}_{\text{lin}} \cdot \hat{g}| > 4.0\text{ m/s}^2$) caused by road bumps, expansion joints, or potholes without sustained longitudinal deceleration ($a_{\text{long}} > -2.0\text{ m/s}^2$) SHALL NOT trigger a Brake Event.
  - **REQ-CON-035.3.1** (*Immediate Priority Override & 2.0s Post-Brake Hold Window*): Upon a confirmed Brake Event, `RadarLightController` SHALL immediately override `SmartRadarLightEngine` rate limits and command the active radar peripheral to brake mode (`DAY_FLASH` 100 lm in daytime, or `SOLID` 25 lm).
  - **REQ-CON-035.3.2** (*Immediate Priority Override & 2.0s Post-Brake Hold Window — Clause 2*): The brake illumination SHALL be held continuously throughout the deceleration duration plus a $2.0\text{ s}$ post-brake hold window after deceleration ceases ($a > -2.0\text{ m/s}^2$).
  - **REQ-CON-035.3.3** (*Immediate Priority Override & 2.0s Post-Brake Hold Window — Clause 3*): Upon expiration of the $2.0\text{ s}$ hold window, `RadarLightController` SHALL smoothly restore the tail light to its pre-brake mode (`preBrakeMode`), resuming background `SmartRadarLightEngine` evaluation.
  - **REQ-CON-035.4** (*StVZO & Night Anti-Glare Mode Clamping Invariant*): In strict compliance with `REQ-CON-031.2`, `REQ-CON-034.4`, and StVZO regulations, if connected hardware is StVZO-certified (`isStvzo == true`) OR the ambient environment is dark/night/tunnel (`SmartRadarLightEngine.isTunnelActive == true` or solar profile `DUSK_NIGHT`), the brake mode command SHALL be clamped to steady `RadarLightMode.SOLID` (25 lm), strictly prohibiting `DAY_FLASH` (100 lm) or any flashing mode at night to prevent blinding trailing motorists.
  - **REQ-CON-035.5.1** (*Hardware Brake Sensor Auto-Bypass*): When the connected radar peripheral is identified as having an onboard hardware brake sensor—specifically Garmin Varia RearVue 820 identified via BLE GSMS control characteristic `6a4e2f11` (`mRadarControlWriteChar != null` in `BTLERadarDevice.completeLightControlRegistration()` across initial connect, absent/`null`/timeout DIS `0x2A24`, late DIS resolution, and reconnect), BLE Model Number `0x2A24` matching `"010-03180"` or `"REARVUE"` case-insensitively (covering `"RearVue 820"`, `"RearVue820"`, `"RearVue8"`) via `RadarLightController.isRearVue820Model()`, or ANT+ Page `0x50` Product ID—software deceleration triggering SHALL be automatically bypassed (defaulted to disabled) to prevent redundant actuation, with manual override permitted in Settings.
  - **REQ-CON-035.5.2** (*Hardware Brake Sensor Auto-Bypass — Clause 2*): Auto-bypass status SHALL persist across sequential workout sessions while the hardware device remains connected.
  - **REQ-CON-035.5.3** (*Hardware Brake Sensor Auto-Bypass — Clause 3*): Stopping a workout SHALL reset transient motion state without resetting the hardware auto-bypass flag.
  - **REQ-CON-035.5.4** (*DIS `0x2A24` Model Registration Diagnostic*): `BTLERadarDevice` SHALL log the DIS `0x2A24` Model Number string at `Log.i` during registration without exposing MAC addresses.
  - **REQ-CON-035.6.1** (*Settings Preference & 9-Language Localization Parity*): `TuningPreferencesDataStore` SHALL persist preference `radarBrakeLightEnabled` (`Boolean`, default `true`, auto-bypassed for RearVue 820).
  - **REQ-CON-035.6.2** (*Settings Preference & 9-Language Localization Parity — Clause 2*): `RadarSettingsSection.kt` SHALL expose a dedicated toggle and status description with 100% localization parity across EN, DE, ES, FR, IT, JA, NL, PL, PT in `strings_radar.xml`.
  - **REQ-CON-035.7.1** (*Active Workout Lifecycle Management & Sensor Conservation*): `SmartBrakeLightDetector` SHALL register Android `SensorEventListener` (`Sensor.TYPE_LINEAR_ACCELERATION` and `Sensor.TYPE_GRAVITY`) exclusively during active cycling tracking sessions when radar light control is connected and enabled.
  - **REQ-CON-035.7.2** (*Active Workout Lifecycle Management & Sensor Conservation — Clause 2*): Sensor listeners SHALL be immediately unregistered, any active brake light immediately reverted to `preBrakeMode` (including restoring `OFF` when `preBrakeMode == RadarLightMode.OFF`), and any pending post-brake hold cancelled upon workout pause, stop, or service destruction to prevent battery drain and prevent tail light resuscitation.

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

### REQ-CON-043: Cockpit Radar Tail Light Button, Live Auto Status & Canonical Action Row [Verified]
- **Tests**: `TST-CON-043`
- **System Requirement(s)**: `SYSREQ-TRK-002`, `SYSREQ-TRK-007`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `TrackingViewsDatabaseManager.java`, `TrackingViewsRepository.kt`, `TrackingViewModel.kt`, `TrackingTabsViewModel.kt`, `TrackingTabsScreen.kt`, `SensorGridScreen.kt`, `RadarLightButton.kt`, `strings_radar.xml`
- **Rationale**: Cyclists operating in traffic require rapid handlebar control to cycle radar tail light modes directly from the Cockpit without taking a hand off the bars to reach the saddle or navigating multi-step settings menus. A dedicated Cockpit action button with live physical status, `AUTO` micro-badge, tap-to-cycle, long-press menu, and canonical integration into a responsive `[Licht, Lap, Klingel]` action row provides immediate situational lighting control while preserving Cockpit layout ergonomics (ATT-7972, Parent Epic ATT-1286, extending `REQ-CON-031` and `REQ-UI-421`).
- **Description**:
  - **REQ-CON-043.1.1** (*TrackingViewsDbHelper Version 21 Migration & Schema Parity*): `TrackingViewsDbHelper` SHALL increment `DB_VERSION` from 20 to 21, adding column `ShowRadarLight` (`INTEGER DEFAULT 0`, with default `1` for cycling sport views).
  - **REQ-CON-043.1.2** (*TrackingViewsDbHelper Version 21 Migration & Schema Parity — Clause 2*): Database migration `onUpgrade` from version 20 to 21 SHALL be idempotent, checking column existence via `PRAGMA table_info(tracking_views)` prior to executing `ALTER TABLE`.
  - **REQ-CON-043.1.3** (*TrackingViewsDbHelper Version 21 Migration & Schema Parity — Clause 3*): Fresh installation schema `onCreate()` and `DatabaseSchemaRegistry` SHALL include `ShowRadarLight` with 100% parity across fresh and upgraded databases.
  - **REQ-CON-043.1.4** (*TrackingViewsDbHelper Version 21 Migration & Schema Parity — Clause 4*): `TrackingViewsDatabaseManager` and `TrackingViewsRepository` SHALL map `ShowRadarLight` symmetrically across single and batch cursor extraction methods.
  - **REQ-CON-043.2.1** (*Cockpit RadarLightButton Live State, Micro-Badge & Tap/Long-Press Demuxing*): The system SHALL provide `RadarLightButton.kt` styled as a Material 3 `ElevatedButton` (`height = 72.dp`, `RoundedCornerShape(12.dp)`, `6.dp` elevation).
  - **REQ-CON-043.2.2** (*Cockpit RadarLightButton Live State, Micro-Badge & Tap/Long-Press Demuxing — Clause 2*): `RadarLightButton` SHALL display live semantic vector icons and container/content colors corresponding to the active physical `RadarLightMode` (`OFF`, `SOLID`, `DAY_FLASH`, `NIGHT_FLASH`, `PELOTON`).
  - **REQ-CON-043.2.3** (*Cockpit RadarLightButton Live State, Micro-Badge & Tap/Long-Press Demuxing — Clause 3*): When `isAutoMode == true`, the button SHALL continue rendering the live physical `RadarLightMode` icon and color while displaying a compact `AUTO` micro-badge at the bottom (`PlatformTextStyle(includeFontPadding = false)`, `lineHeight = fontSize`).
  - **REQ-CON-043.2.4** (*Cockpit RadarLightButton Live State, Micro-Badge & Tap/Long-Press Demuxing — Clause 4*): `RadarLightButton` SHALL track gestures via `MutableInteractionSource`: a short tap triggers `HapticFeedback` and `RadarLightController.cycleNextMode()`; a long press triggers `HapticFeedbackType.LongPress` and displays `RadarLightQuickSwitchSheet` without advancing the mode.
  - **REQ-CON-043.2.5** (*Cockpit RadarLightButton Live State, Micro-Badge & Tap/Long-Press Demuxing — Clause 5*): When `screenMode == ScreenMode.CONFIGURATION` or when no controllable light is connected (`isLightControlAvailable == false`), the button SHALL be completely hidden from the Cockpit.
  - **REQ-CON-043.3.1** (*Canonical Action Row Ordering & Responsive Width Budget*): `TrackingTabsScreen.kt` SHALL layout bottom action buttons in strict left-to-right order: `[RadarLightButton, LapButton, BikeBellButton]`.
  - **REQ-CON-043.3.2** (*Canonical Action Row Ordering & Responsive Width Budget — Clause 2*): When all three buttons are enabled simultaneously on a 360.dp wide portrait viewport at up to 130% font scale, the layout SHALL adapt horizontal padding and enforce single-line text (`maxLines = 1`, `softWrap = false`, `overflow = TextOverflow.Ellipsis`) on `LapButton` (`"Runde"`) so zero clipping or horizontal wrapping occurs.
  - **REQ-CON-043.4.1** (*SensorGridScreen Configuration Toggle & Floating Clearance*): In `SensorGridScreen.kt` (`ScreenMode.CONFIGURATION`), the bottom configuration panel SHALL expose a dedicated toggle for `ShowRadarLight` alongside Lap and Bike Bell toggles.
  - **REQ-CON-043.4.2** (*SensorGridScreen Configuration Toggle & Floating Clearance — Clause 2*): `ElevationProfile` and `LiveMmpCurveChart` SHALL dynamically adjust `fabBottomClearance` when `isRadarLightButtonVisible` is true, ensuring charts never overlap the floating button row.
  - **REQ-CON-043.5** (*9-Language Localization Parity*): All button content descriptions, tab configuration toggle titles, and accessibility labels SHALL maintain 100% key and format parity across EN, DE, ES, FR, IT, JA, NL, PL, PT in `strings_radar.xml` (zero inline emojis).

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

---

## 3. Rearview Radar Visual Overlays & Acoustic Alerts
*Live cockpit radar edge overlays, 2D lane-offset and vehicle sizing, acoustic/haptic alert engine, audio snooze, and 3D spatial audio.*

### REQ-TRK-062: Live Rearview Radar Vertical Edge Overlay Across Tracking Tabs [Verified]
- **Tests**: `TST-TRK-062`
- **System Requirement(s)**: `SYSREQ-TRK-006`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `RadarEdgeOverlay.kt`, `RadarOverlayMath.kt`, `RadarOverlaySessionState.kt`, `RadarStatusBadgePill.kt`, `TrackingTabsScreen.kt`, `BTLERadarDevice.java`, `TuningPreferencesDataStore.kt`, `RadarSettingsSection.kt`, `AdvancedTuningAccordion.kt`, `strings_radar.xml`
- **Rationale**: Cyclists operating in traffic require visual awareness of approaching vehicles across all workout tabs (Cockpit grids, Live Map, Elevation/Climb charts, Zone screens). `RadarEdgeOverlay` observes `RadarStateRepository.radarState` to render a high-contrast vertical edge rail or full-screen vehicle overlay with animated vehicle dots/badges (0–140m / 175m) and semantic threat colors. The overlay must preserve full gesture pass-through for `HorizontalPager` swipes and Map gestures, suppress all overlay and broken-link badge rendering whenever the radar is not actively `CONNECTED` (including `CONNECTING`, `DISCONNECTED`, and `DISCONNECTED_ERROR`, since sensor connection status is communicated via the top app bar sensor icons and mid-ride disconnects trigger acoustic/haptic alerts under `REQ-TRK-063.1.1`), permanently omit the green connected status circle (`RadarStatusBadgePill`) when road is clear across all tabs and edge modes, always auto-hide the Compact Strip `22.dp` clear-road green rail after `3000 ms` (`300 ms` fade-out) with immediate reappearance on the next threat, and integrate customizable overlay mode and edge placement in `TuningPreferencesDataStore` (ATT-5085, ATT-6703, ATT-7537, ATT-8679, ATT-9815, ATT-10428, ATT-10655, Parent Epic ATT-1286, extending `REQ-CON-028` and `REQ-CON-029`).
- **Description**:
  - **REQ-TRK-062.1.1** (*Vertical Edge Rail & Full-Screen Kinematics*): The system SHALL render a vertical rail (24–28 dp width) on the configured screen edge (`LEFT` or `RIGHT`), OR a full-screen Smart Overlay spanning the active Tracking screen (`FULL_SCREEN`/`SMART_OVERLAY`), displaying approaching vehicle dots/badges with smooth 60 fps position interpolation entering at the bottom of the screen/rail ($140\text{ m} / 175\text{ m} \to y = 1.0$) and moving upward toward the rider at the top ($0\text{ m} \to y = 0.0$) using a strictly distance-monotonic logarithmic curve $f(d) = \ln(1 + d / d_0) / \ln(1 + d_{\max} / d_0)$ with $d_0 = 25\text{ m}$ (`NaN`/negative/over-range clamped to `[0.0f, 1.0f]`, yielding `~0.28` at `20 m / 175 m` with `<= 0.04` delta vs `140 m`, never Time-to-Collision; `ATT-10550`), paired with normalized derivative-proportional magnification $u(d) = (\mathrm{raw}(d) - \mathrm{raw}(d_{\max})) / (1 - \mathrm{raw}(d_{\max})) \in [0.0, 1.0]$ where $\mathrm{raw}(d) = d_0 / (d_0 + d)$ (`0.0` at $d_{\max}$, `1.0` at `0 m`, strictly monotonically decreasing with distance and non-finite/negative/over-range safe; `ATT-10607`).
  - **REQ-TRK-062.1.2** (*Vertical Edge Rail & Full-Screen Kinematics — Clause 2*): In `FULL_SCREEN` mode, approaching vehicles SHALL be mapped laterally across screen width according to lateral offset / lane state and traffic orientation (`RIGHT_HAND` vs `LEFT_HAND`).
  - **REQ-TRK-062.2.1** (*Semantic Threat Level Visualization & Conditional Pulse*): Target dots and rail accents SHALL reflect semantic threat levels: translucent Green (`TTColor.RadarClearGreen.copy(alpha = 0.25f)`) for the `22.dp` vertical rail during the 3-second clear-road hold before auto-hiding (`ATT-10655`), Amber for `APPROACHING`, and pulsing Red for `FAST_APPROACHING`.
  - **REQ-TRK-062.2.2** (*Semantic Threat Level Visualization & Conditional Pulse — Clause 2*): The top `RadarStatusBadgePill` SHALL NOT render a green clear-state badge (`CONNECTED` + `!hasActiveThreats`, including `snoozeState.isSnoozed && isClear`).
  - **REQ-TRK-062.2.3** (*Semantic Threat Level Visualization & Conditional Pulse — Clause 3*): The pulsing red alert animation SHALL be evaluated and composed ONLY when `overallThreatLevel == ThreatLevel.FAST_APPROACHING`, halting all infinite animation frame scheduling and drawing when the road is clear or in standard approach to prevent battery drain.
  - **REQ-TRK-062.3.1** (*Clear-State Badge Suppression, Rail Alignment & Touch Pass-Through*): The vertical rail and full-screen overlay container SHALL NOT consume touch or scroll gestures, allowing unhindered `HorizontalPager` swiping, Google Map panning/zooming, and Android system edge gestures.
  - **REQ-TRK-062.3.2** (*Clear-State Badge Suppression, Rail Alignment & Touch Pass-Through — Clause 2*): Whenever the radar is not actively connected or has no active threats (`!isConnected || !hasActiveThreats`, regardless of `audioSnoozeState.isSnoozed`), `RadarStatusBadgePill` SHALL NOT be rendered across `RadarEdgeSide.LEFT`, `RadarEdgeSide.RIGHT`, or `RadarEdgeSide.FULL_SCREEN` on either the Start tab (`page == 0`) or live tracking tabs (`page > 0`), ensuring zero green connected status circles, zero clear-state snooze circles, and zero disconnected broken-link circles appear.
  - **REQ-TRK-062.3.3** (*Clear-State Badge Suppression, Rail Alignment & Touch Pass-Through — Clause 3*): In `LEFT`/`RIGHT` edge rail mode, the top `Spacer(8.dp)` and post-badge `Spacer(6.dp)` SHALL be guarded strictly on active-threat badge visibility (`hasActiveThreats`) so `RadarVerticalRail` does not shift downward by `14.dp` when no badge is shown.
  - **REQ-TRK-062.3.4** (*Clear-State Badge Suppression, Rail Alignment & Touch Pass-Through — Clause 4*): When `SMART_OVERLAY` / `FULL_SCREEN` is active and the road is clear, neither background rail nor `RadarStatusBadgePill` is rendered (zero touch-intercepting hit targets); in `COMPACT_STRIP` mode, the `22.dp` translucent green vertical rail SHALL remain visible for `3000 ms` when the road clears (`isClear == true`), then fade out smoothly over `300 ms` (`railAlpha -> 0f`) leaving zero clear-state badge or ghost hit targets, and reappear immediately (`alpha = 1f`) when a new threat arrives (`ATT-10655`).
  - **REQ-TRK-062.3.5** (*Clear-State Badge Suppression, Rail Alignment & Touch Pass-Through — Clause 5*): `RadarStatusBadgePill` SHALL render and consume tap events strictly when the radar is `CONNECTED` and `hasActiveThreats` is true, preventing non-interactive or invisible touch-intercepting hit targets.
  - **REQ-TRK-062.4.1** (*Connected-Only Overlay Gating, Disconnect Suppression & Active-Threat Badge*): `TrackingTabsScreen` SHALL render `RadarEdgeOverlay` strictly when `screenMode == ScreenMode.TRACKING` and `radarState.connectionState == RadarConnectionState.CONNECTED`.
  - **REQ-TRK-062.4.2** (*Connected-Only Overlay Gating, Disconnect Suppression & Active-Threat Badge — Clause 2*): The radar overlay SHALL remain hidden whenever the radar is not actively connected (`CONNECTING`, `DISCONNECTED`, or `DISCONNECTED_ERROR`), relying on the top app bar sensor icons to communicate sensor connection state.
  - **REQ-TRK-062.4.3** (*Connected-Only Overlay Gating, Disconnect Suppression & Active-Threat Badge — Clause 3*): When radar connection state is `DISCONNECTED_ERROR` (or any non-`CONNECTED` state), `RadarEdgeOverlay` SHALL render neither `RadarStatusBadgePill` (broken-link icon) nor `RadarVerticalRail` nor a green "All Clear" indicator across both `COMPACT_STRIP` (`LEFT`/`RIGHT`) and `SMART_OVERLAY` (`FULL_SCREEN`) modes.
  - **REQ-TRK-062.4.4** (*Connected-Only Overlay Gating, Disconnect Suppression & Active-Threat Badge — Clause 4*): When transitioning from `CONNECTED` to `DISCONNECTED_ERROR` (or any non-`CONNECTED` state), `RadarEdgeOverlay` SHALL reset its monotonic `140m`/`175m` range-latch session back to `140m` before suppressing output so subsequent reconnects start at baseline scale.
  - **REQ-TRK-062.4.5** (*Connected-Only Overlay Gating, Disconnect Suppression & Active-Threat Badge — Clause 5*): When `connectionState == RadarConnectionState.CONNECTED` and `hasActiveThreats` is true (`APPROACHING` or `FAST_APPROACHING`), `RadarStatusBadgePill` SHALL remain rendered with `targets.size` (plus muted-bell/countdown when `audioSnoozeState.isSnoozed` per `REQ-TRK-064.2`) and invoke `onBadgeClick` on tap.
  - **REQ-TRK-062.4.6** (*Connected-Only Overlay Gating, Disconnect Suppression & Active-Threat Badge — Clause 6*): `BTLERadarDevice.startSearching()` SHALL preserve `RadarConnectionState.DISCONNECTED_ERROR` across reconnection attempts rather than overwriting it with `CONNECTING`, maintaining protocol-layer disconnect state until data resumes or device disconnects (`ATT-7744`).
  - **REQ-TRK-062.5.1** (*User Customization, System Navigation Clearance & DataStore Integration*): `TuningPreferencesDataStore` SHALL persist orthogonal `radarOverlayMode` (`COMPACT_STRIP` / `SMART_OVERLAY`, default `COMPACT_STRIP`, key `tuning_radar_overlay_mode`) and `radarEdgeSide` (`LEFT` / `RIGHT`, default `RIGHT`, retaining `FULL_SCREEN` enum value strictly for lossless upgrade migration resolving legacy `KEY_RADAR_EDGE_SIDE = "FULL_SCREEN"` to `SMART_OVERLAY` + `RIGHT`, `ATT-9815`), while retiring both obsolete `RadarClearMode` (`ATT-10655`) and `RadarFullScreenMarkerStyle` (`ATT-10654`) preferences and cleanly ignoring/purging legacy persisted `tuning_radar_clear_mode` and `tuning_radar_full_screen_marker_style` keys during DataStore reads, upgrade migration, `saveTuningConfig()`, `.attbackup` restore, and `resetToDefaults()`.
  - **REQ-TRK-062.5.2** (*User Customization, System Navigation Clearance & DataStore Integration — Clause 2*): `RadarSettingsSection.kt` SHALL expose strictly two 2-option segmented selectors under *Radar Overlay*: **Overlay Mode** (`Compact Strip | Smart Overlay`; DE: `Kompakte Leiste | Smart-Overlay`) and **Screen Edge** (`Left Edge | Right Edge`; DE: `Linke Kante | Rechte Kante`, active in both modes for Compact Strip and 1D Smart Overlay alignment), displaying the localized `radar_overlay_edge_smart_overlay_desc` `helperText` on the **Screen Edge** `TuningSegmentedButtonRow` strictly when `effectiveOverlayMode == RadarOverlayMode.SMART_OVERLAY` (explaining 1D ANT+/V1 edge alignment and opposite-corner status pill placement vs. 2D V2 full-width lanes; omitted/`null` in `COMPACT_STRIP`, `ATT-10653`), and exposing NO Clear State Display (`RadarClearMode`, `ATT-10655`) selector and NO Smart Overlay Vehicle Style (`RadarFullScreenMarkerStyle`, `ATT-10654`) selector in either mode.
  - **REQ-TRK-062.5.3** (*User Customization, System Navigation Clearance & DataStore Integration — Clause 3*): `AdvancedTuningAccordion.kt` (`TuningSubtitleFormatter.formatCyclingRadarSubtitle`) SHALL format `Compact Strip (<Edge>)` and `Smart Overlay` consistently.
  - **REQ-TRK-062.5.4** (*User Customization, System Navigation Clearance & DataStore Integration — Clause 4*): The overlay layout SHALL apply `.navigationBarsPadding()` to guarantee bottom rail/overlay clearance above system 3-button or gesture navigation insets per Design Guidelines §5.6 Rule 41.
  - **REQ-TRK-062.6.1** (*9-Language Localization, Resource Hygiene & Accessibility Parity*): All overlay settings (including `radar_overlay_mode_title`, `radar_overlay_mode_compact_strip`, `radar_overlay_mode_fullscreen` renamed to `"Smart Overlay"` / `"Smart-Overlay"`, `radar_overlay_edge_smart_overlay_desc`, and helper descriptions), status labels, and screen-reader accessibility descriptions in `strings_radar.xml` SHALL maintain 100% parity across EN, DE, ES, FR, IT, JA, NL, PL, PT (zero inline emojis, zero legacy `"Full Screen"` / `"Vollbild"` labels, and zero untranslated string concatenations).
  - **REQ-TRK-062.6.2** (*9-Language Localization, Resource Hygiene & Accessibility Parity — Clause 2*): Orphaned badge and retired overlay-option resources (`R.drawable.ic_device_available`, `R.string.radar_overlay_clear`, `R.string.radar_overlay_connecting`, `R.string.radar_overlay_disconnected`, `R.string.radar_overlay_clear_mode*` [`ATT-10655`], and `R.string.radar_fullscreen_marker_style_*` [`ATT-10654`] across all 9 `values*/strings_radar.xml` locales) SHALL be removed cleanly so unused-resource and translation-parity checks remain 100% compliant.
  - **REQ-TRK-062.7.1** (*Dynamic 175m Rail Scaling with Monotonic Per-Approach Latch (consolidated from `REQ-TRK-073`)*): `RadarOverlayMath.resolveRailMaxRange(radarState)` SHALL dynamically resolve 175.0 m when any tracked target distance exceeds 140.0 m or carries V2 telemetry (`vehicleSizeCategory != UNKNOWN_OR_LIGHT` or `lateralOffsetMeters != null`), and 140.0 m otherwise.
  - **REQ-TRK-062.7.2** (*Dynamic 175m Rail Scaling with Monotonic Per-Approach Latch (consolidated from `REQ-TRK-073`) — Clause 2*): To prevent approaching V1/ANT+ targets spawned beyond 140.0 m from jumping backward toward the bottom of the rail when crossing `<= 140.0 m`, `RadarEdgeOverlay` SHALL apply a monotonic session latch (`RadarOverlayMath.resolveLatchedRailMaxRange`) shared across both `RadarVerticalRail` (`LEFT`/`RIGHT`) and `RadarFullScreenThreatOverlay` (unconditional `RadarTopDownVehicleMarker`, `ATT-10654`): expanding `140.0 m -> 175.0 m` immediately whenever triggered while targets are active, holding `175.0 m` across all subsequent active threat frames without shrinking mid-approach, and resetting to `140.0 m` strictly upon All Clear (`targets.isEmpty()`) or disconnect (`connectionState != RadarConnectionState.CONNECTED`).
  - **REQ-TRK-062.8** (*Vehicle Size Category Geometry (consolidated from `REQ-TRK-073`)*): `RadarEdgeOverlay.kt` SHALL render target indicators according to `VehicleSizeCategory`; `UNKNOWN_OR_LIGHT`: Compact circular dot (10.dp); `CAR`: Standard circular marker (14.dp); `TRUCK_OR_BUS`: Elongated pill badge (20.dp width x 12.dp height, rounded 6.dp) with high-contrast border and inner vehicle icon/glyph.
  - **REQ-TRK-062.9.1** (*Lateral Lane Offset Mapping (consolidated from `REQ-TRK-073`)*): The vertical rail track SHALL expand usable width (28.dp) and map `target.lateralOffsetMeters` (or `target.laneState`) to horizontal translation ($x \in [-6\text{dp}, +6\text{dp}]$), adjusted for `radarTrafficOrientation` (Right-Hand Traffic vs. Left-Hand Traffic).
  - **REQ-TRK-062.9.2** (*Lateral Lane Offset Mapping (consolidated from `REQ-TRK-073`) — Clause 2*): When vehicle has pulled into the passing lane, the target indicator SHALL visually shift away from the rider centerline.
  - **REQ-TRK-062.10** (*Configurable Close-Pass Safety Threshold (consolidated from `REQ-TRK-073`)*): `TuningPreferencesDataStore` SHALL persist `radarClosePassThresholdM` (Float, default `1.5f`), exposed in `RadarSettingsSection.kt` via `TuningSegmentedButtonRow` with selectable distance presets (`1.0 m (3.3 ft)`, `1.5 m (5.0 ft)`, `2.0 m (6.6 ft)`) that fit without ellipsizing, with `radar_close_pass_threshold_title` passed as title and `radar_close_pass_threshold_summary` passed as `helperText` (rendered as `bodySmall`); `1.0 m` (3 ft, UK/US standard); `1.5 m` (StVO § 5 Abs. 4 Innerorts / Urban standard); `2.0 m` (StVO § 5 Abs. 4 Außerorts / Rural standard)
  - **REQ-TRK-062.11.1** (*Post-Workout Close-Pass Hazard Map Layer (consolidated from `REQ-TRK-073`)*): `WorkoutRepository.getWorkoutMarkers()` SHALL inspect `sample.radarPassingDistanceM` and per-pass delta `sample.radarLargeVehicleCount` (`> prevLargeVehicles`) upon vehicle pass intervals ($\Delta \text{RADAR\_VEHICLE\_COUNT} > 0$).
  - **REQ-TRK-062.11.2** (*Post-Workout Close-Pass Hazard Map Layer (consolidated from `REQ-TRK-073`) — Clause 2*): If passing distance is less than the configured close-pass threshold, a dedicated compact centered Brown (`TTColor.RadarClosePassBrown`) Close-Pass car/truck `LocationMarker` (`REQ-RAD-006`, `ATT-8735`) SHALL be placed along the polyline on `TrackOnMapScreen.kt` with tooltip detailing clearance distance, accurate per-pass vehicle size, and speed.
  - **REQ-TRK-062.12** (*Aftermath Summary Card Clearance Metrics (consolidated from `REQ-TRK-073`)*): `RadarTrafficSummaryCard.kt` SHALL display Minimum Passing Distance, Close-Pass Count (with warning badge when $> 0$), and Large Vehicle Count / Share when V2 telemetry is present.
  - **REQ-TRK-062.13** (*FIT Protocol V2.0 Developer Fields (consolidated from `REQ-TRK-073`)*): `FitFileWriter.java` SHALL define and serialize developer fields for `passing_distance` (uint16, scale 100, "m") and `large_vehicle_count` (uint16, scale 1, "vehicles") on `RecordMesg`.
  - **REQ-TRK-062.14** (*9-Language Localization Parity (consolidated from `REQ-TRK-073`)*): All close-pass settings, map marker titles, and summary card labels SHALL maintain 100% parity across EN, DE, ES, FR, IT, JA, NL, PL, PT.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: `REQ-TRK-062` (Live Rearview Radar Vertical Edge Overlay Across Tracking Tabs), targeting `RadarEdgeOverlay.kt`, `RadarStatusBadgePill.kt`, `TrackingTabsScreen.kt`, `RadarOverlayMath`, `TuningPreferencesDataStore.kt`, `RadarSettingsSection.kt`, `AdvancedTuningAccordion.kt`, `BTLERadarDevice.java`, `ic_device_available.xml`, and `strings_radar.xml`.
2. *Historical Origin & Commit Trace*: Introduced in `ATT-5085` (commit `671c4c1a`); refined in `ATT-6703` (kinematics inversion, rail auto-hide scoping, nav bar insets); amended in `ATT-7537` to add 3-way position selection (`LEFT`, `FULL_SCREEN`, `RIGHT`), full-screen vehicle badges traversing directly over active tracking screen with 100% touch pass-through, and conditional `RadarClearMode` visibility; refined in `ATT-7744` to suppress overlay bar during initial unconnected sensor search and preserve mid-ride `DISCONNECTED_ERROR` state across BLE reconnect attempts; refined in `ATT-8679` (`49deebfb`) to permanently remove the green connected status circle (`RadarStatusBadgePill` during clear road, including snoozed clear road); refined in `ATT-9815` (`b25da008`) for orthogonal `COMPACT_STRIP`/`SMART_OVERLAY` modes; refined in `ATT-10428` per PO Pixel 10 review (2026-12-10) to remove the non-interactive disconnected-radar broken-link badge icon completely and suppress `RadarEdgeOverlay` for `DISCONNECTED_ERROR`; refined in `ATT-10655` (2026-12-20) to hardcode built-in 3-second auto-hide for Compact Strip clear road (`22.dp` green rail -> `300 ms` fade -> immediate reappear on next threat) and retire `RadarClearMode` / `SLIM_RAIL` / `BADGE_ONLY` and `radar_overlay_clear_mode*` strings; refined in `ATT-10654` (2026-12-20) to always render Smart Overlay vehicles via `RadarTopDownVehicleMarker` and retire `RadarFullScreenMarkerStyle` / `COMPACT_BADGE` and `radar_fullscreen_marker_style_*` strings.
3. *Root Reason for Existing Formulation*: Originally, `RadarClearMode` offered `SLIM_RAIL | BADGE_ONLY | AUTO_HIDE_3S` when `RadarStatusBadgePill` rendered a green clear-road indicator (`ATT-5085`). After `ATT-8679` permanently suppressed the clear-road badge and `ATT-9815` established `SMART_OVERLAY` as invisible when clear, `BADGE_ONLY` displayed no badge at all and `SLIM_RAIL` added redundant settings clutter. Hardcoding 3-second auto-hide simplifies Expert Settings and aligns Compact Strip with Smart Overlay and standard cycling computers.
4. *Preservation of Core Invariants*: Cyclist safety through physical rearview perspective (upward approach $140\text{ m}/175\text{ m} \to 0\text{ m}$); 100% gesture pass-through over MapView and HorizontalPager; zero false green "All Clear" indicator on disconnect (overlay completely hidden when not `CONNECTED`); monotonic `140m`/`175m` range-latch reset on disconnect (`REQ-TRK-062.7.2`); protocol-layer `DISCONNECTED_ERROR` retention in `BTLERadarDevice` & audio/haptic disconnect alerts (`REQ-TRK-063.1.1`); active-threat count & snooze indicator (`REQ-TRK-064.2`); `14.dp` top spacer guard on `LEFT`/`RIGHT` rail; system nav-bar clearance; 100% 9-language translation parity (`TranslationParityTest`).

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
• *Given* a radar packet starvation timeout (3.5s) or disconnect,
• *When* `connectionState` is `DISCONNECTED_ERROR`, `DISCONNECTED`, or `CONNECTING`,
• *Then* `isRadarOverlayVisible` returns `false`, `RadarEdgeOverlay` renders zero `RadarStatusBadge` broken-link icons, zero `RadarVerticalRail`, and zero green "All Clear" indicators across all overlay modes, while resetting any latched `175m` range back to `140m`.
• *Given* `COMPACT_STRIP` mode and 3 seconds of all-clear road (`isClear == true`),
• *When* the `3000 ms` hold timer elapses,
• *Then* the `22.dp` translucent green vertical rail fades out smoothly (`300 ms`) to `alpha = 0f` leaving zero clear-state `RadarStatusBadgePill` and zero phantom click interception, and immediately reappears on the next threat; meanwhile `RadarSettingsSection` displays no Clear State Display selector and legacy `tuning_radar_clear_mode` keys upgrade and factory-reset cleanly without exception.

**Invariants**: Upward vehicle approach kinematics; touch pass-through; zero green connected status circle (`isClear`); `14.dp` top spacer guard; built-in `3000 ms` hold + `300 ms` fade Compact Strip clear auto-hide; backwards-compatible DataStore/backup ignore & purge of legacy `tuning_radar_clear_mode`; zero broken-link badge or false green on disconnect; range-latch reset on disconnect; active-threat badge/snooze retained; zero SQLite schema modifications; 100% 9-language translation parity (`radar_overlay_clear*`, `radar_overlay_connecting`, `radar_overlay_disconnected`, & `ic_device_available` cleanly removed).

### REQ-TRK-063: Radar Audio Chime and Haptic Alert Engine [Verified]
- **Tests**: `TST-TRK-063`
- **System Requirement(s)**: `SYSREQ-TRK-005`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `RadarAlertManager.kt`, `RadarAudioFocusBoostController.kt`, `RadarAudioSynthesizer.kt`, `BikeBellAudioSynthesizer.kt`, `StaticAudioTrackValidator.kt`, `TrackerService.kt`, `TuningPreferencesDataStore.kt`, `RadarSettingsSection.kt`, `strings_radar.xml`
- **Rationale**: Cyclists operating in traffic require eyes-free situational awareness through audible and tactile cues that cut through outdoor wind and road noise. `RadarAlertManager` observes `RadarStateRepository.radarState` during active tracking in `TrackerService` (including foreground and screen-off execution), synthesizing distinct PCM audio chimes via `AudioTrack` (`USAGE_MEDIA`, `MODE_STATIC` warm replay) and triggering `VibrationEffect` patterns on threat level transitions (`APPROACHING`, `FAST_APPROACHING`, `ALL_CLEAR`, `DISCONNECTED_ERROR`). The alert engine must support independent radar alert volume, transient background media audio ducking (`AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`), temporary hardware phone-speaker volume boost with guaranteed auto-restore (`maxVol > 0` guarded), configurable audio routing to connected headphones or forced phone speaker output (`AudioTrack.setPreferredDevice()`) without switching `AudioManager` into telephony communication mode, AOSP-accurate `MODE_STATIC` (`STATE_NO_STATIC_DATA -> write() -> STATE_INITIALIZED`) validation with safe native handle release across both radar and bike-bell synthesizers, structured coroutine cancellation, and lock-free alert Binder IPC (ATT-5086, ATT-6705, ATT-6709, ATT-10218, ATT-10647, Parent Epic ATT-1286, extending `REQ-CON-028` and `REQ-TRK-062`).
- **Description**:
  - **REQ-TRK-063.1.1** (*Threat Transition Alerts, Target Selection & Debouncing*): The system SHALL emit distinct acoustic chimes and vibration patterns on threat transitions: double ascending chime for initial approach (`NONE -> APPROACHING`), urgent triple high-pitch chime for high-speed threat (`-> FAST_APPROACHING`), soft single chime for all-clear (`APPROACHING/FAST -> NONE`), and descending warning chime with long vibration for disconnect (`-> DISCONNECTED_ERROR`).
  - **REQ-TRK-063.1.2** (*Threat Transition Alerts, Target Selection & Debouncing — Clause 2*): When multiple approaching targets exist during high-speed threat escalation, the system SHALL select the `FAST_APPROACHING` target with highest approach speed to drive alert pitch and spatial panning.
  - **REQ-TRK-063.1.3** (*Threat Transition Alerts, Target Selection & Debouncing — Clause 3*): Routine state transitions SHALL be debounced to prevent alert spamming during continuous 4–8 Hz telemetry updates while never suppressing high-speed escalations (`-> FAST_APPROACHING`).
  - **REQ-TRK-063.1.4** (*Threat Transition Alerts, Target Selection & Debouncing — Clause 4*): Debounced telemetry frames SHALL NOT advance or mutate the tracked threat level unless the transition alert is actually emitted.
  - **REQ-TRK-063.1.5** (*Threat Transition Alerts, Target Selection & Debouncing — Clause 5*): Alert debounce cooldowns, chime playback intervals, and lane change cooldowns SHALL be tracked using a strictly monotonic time clock (`SystemClock.elapsedRealtime()`), ensuring wall-clock NTP adjustments or timezone jumps do not freeze or prematurely expire alert timers.
  - **REQ-TRK-063.2.1** (*AudioTrack USAGE_MEDIA Synthesis & Warm MODE_STATIC Replay*): `RadarAudioSynthesizer` SHALL synthesize low-latency multi-tone PCM audio (2.2–3.2 kHz harmonics) via `AudioTrack` configured with `AudioAttributes.USAGE_MEDIA` (never sonification).
  - **REQ-TRK-063.2.2** (*AudioTrack USAGE_MEDIA Synthesis & Warm MODE_STATIC Replay — Clause 2*): Persistent static tracks SHALL use warm replay (`pause()` + `playbackHeadPosition = 0` + `play()`), strictly prohibiting `track.stop()` prior to replay.
  - **REQ-TRK-063.2.3** (*AOSP MODE_STATIC Lifecycle Validation & Native Handle Release*): Static audio track creation in `RadarAudioSynthesizer` and `BikeBellAudioSynthesizer` (via shared `StaticAudioTrackValidator`) SHALL enforce the authentic AOSP `MODE_STATIC` lifecycle—rejecting `AudioTrack.STATE_UNINITIALIZED` (or any pre-write state other than `STATE_NO_STATIC_DATA`/`STATE_INITIALIZED`) prior to `write()`, requiring non-empty PCM with complete `write(pcmData, 0, pcmData.size) == pcmData.size`, and verifying post-write `AudioTrack.STATE_INITIALIZED`—immediately logging the actual state or write result, releasing any failed or throwing native handle, and returning `null` so playback calls degrade safely without handle leaks or illegal-state crashes.
  - **REQ-TRK-063.3.1** (*Independent Volume & Speaker Override Hardware Boost*): The system SHALL provide an independent alert volume (10–100%, default 90%).
  - **REQ-TRK-063.3.2** (*Independent Volume & Speaker Override Hardware Boost — Clause 2*): When routed to the built-in phone speaker (`FORCE_SPEAKER` or `SYSTEM_DEFAULT` when no external wired or Bluetooth headphones are connected) with "Boost Speaker Volume" enabled, the system SHALL temporarily save the current stream volume, boost hardware speaker volume to the target level without system UI popups (`flags = 0`) for the duration of the chime (~300 ms), and restore the saved volume immediately in `finally`, upon cancellation in `stop()`, and service `onDestroy()`.
  - **REQ-TRK-063.3.3** (*Zero-Max-Volume Speaker Boost Guard*): Before computing a boosted speaker volume for `AudioManager.STREAM_MUSIC`, `RadarAlertManager` SHALL verify `getStreamMaxVolume(STREAM_MUSIC) > 0` and skip hardware volume boosting safely whenever the reported maximum stream volume is non-positive.
  - **REQ-TRK-063.4** (*Transient Audio Ducking*): The system SHALL request transient audio focus (`AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`) immediately prior to chime playback and abandon focus immediately upon chime completion, allowing background media playback to duck briefly and restore automatically.
  - **REQ-TRK-063.5** (*Headphone vs. Forced Phone Speaker Routing*): The system SHALL configure `AudioTrack.setPreferredDevice(AudioDeviceInfo)`: `TYPE_BUILTIN_SPEAKER` when "Force Phone Speaker" is enabled, or `null` for system default / connected Bluetooth headphones, without placing `AudioManager` in `MODE_IN_COMMUNICATION`.
  - **REQ-TRK-063.6.1** (*User Customization & DataStore Integration*): `TuningPreferencesDataStore` SHALL persist `radarAudioAlertMode` (`ALL_ALERTS`, `APPROACH_AND_FAST`, `FAST_ONLY`, `MUTED`), `radarAlertVolume` (10..100), `radarSpeakerBoost` (Boolean), `radarAudioRoute` (`SYSTEM_DEFAULT`, `FORCE_SPEAKER`), and `radarHapticAlert` (Boolean), exposed in `RadarSettingsSection.kt`.
  - **REQ-TRK-063.6.2** (*User Customization & DataStore Integration — Clause 2*): `RadarAlertManager` SHALL collect `tuningConfigFlow` reactively to eliminate blocking synchronous DataStore queries on 8 Hz telemetry frames.
  - **REQ-TRK-063.6.3** (*User Customization & DataStore Integration — Clause 3*): `RadarAlertManager.stop()` SHALL remove pending `restoreRunnable` callbacks prior to restoring stream volume.
  - **REQ-TRK-063.6.4** (*Structured Cancellation & Lock-Free Alert IPC*): `RadarAlertManager` SHALL rethrow `CancellationException` during reactive configuration collection and release its telemetry state lock prior to executing `AudioManager`, `Vibrator`, `AudioTrack`, or `RadarSnoozeController` IPC so Main-thread restore and teardown callbacks cannot contend with 4–8 Hz radar alert IPC.
  - **REQ-TRK-063.7.1** (*9-Language Localization Parity & Compact Segmented Controls*): All audio and alert settings and labels in `strings_radar.xml` SHALL maintain 100% key and format parity across EN, DE, ES, FR, IT, JA, NL, PL, PT (zero inline emojis).
  - **REQ-TRK-063.7.2** (*9-Language Localization Parity & Compact Segmented Controls — Clause 2*): Audio alert mode `TuningSegmentedButtonRow` labels in `RadarSettingsSection.kt` SHALL use compact phrasing (`radar_alert_mode_all`, `radar_alert_mode_approach_fast`, `radar_alert_mode_fast_only`, `radar_alert_mode_muted`) fitting comfortably on 360–412dp viewports without ellipsizing, backed by dynamic helper text explaining the active alert mode.
  - **REQ-TRK-063.7.3** (*9-Language Localization Parity & Compact Segmented Controls — Clause 3*): Half-width audio route `SegmentedButton` labels in `RadarSettingsSection.kt` SHALL use compact phrasing and enforce single-line rendering (`maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis`) across all 9 locales (Design Guidelines §5.6 Rule 38).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: `REQ-TRK-063` (`REQ-TRK-063.2.3`, Radar Audio Chime and Haptic Alert Engine), targeting `RadarAlertManager.kt`, `RadarAudioSynthesizer.kt`, `BikeBellAudioSynthesizer.kt`, `StaticAudioTrackValidator.kt`, `RadarSettingsSection.kt`, and `strings_radar.xml`.
2. *Historical Origin & Commit Trace*: Introduced in `ATT-5086` (`85790a1b`), refined in `ATT-6709` (`1ad742ba`) and `ATT-6705` (`6f43d744`), hardened in `ATT-10218` (`68d5765c`), and corrected in `ATT-10647` after Pixel 10 field logs (`2026-12-17_060455`) exposed pre-write `STATE_NO_STATIC_DATA` rejection.
3. *Root Reason for Existing Formulation*: `ATT-10218` added `validateLoadedStaticTrack()` to prevent native `AudioTrack` leaks and `IllegalStateException` crashes on HAL allocation or `write()` failures, but checked `track.state != STATE_INITIALIZED` before `write()` because unit tests mocked `STATE_INITIALIZED` pre-write instead of AOSP's `STATE_NO_STATIC_DATA -> write() -> STATE_INITIALIZED` transition.
4. *Preservation of Core Invariants*: Full native handle release on every failure/exception path; full volume boost safety; high-speed escalation priority; 8 Hz non-blocking processing; §3.4 warm `MODE_STATIC` replay without `track.stop()`; zero SQLite schema modifications; 100% 9-language translation parity.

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
• *Given* `AudioManager.getStreamMaxVolume(STREAM_MUSIC)` returns `0`,
• *When* speaker boost is requested for a radar alert or preview chime,
• *Then* boosting is skipped safely without throwing `IllegalArgumentException` or corrupting restore state.
• *Given* a newly constructed `AudioTrack.MODE_STATIC` instance in `STATE_NO_STATIC_DATA` (`2`) in `RadarAudioSynthesizer` or `BikeBellAudioSynthesizer`,
• *When* `validateLoadedStaticTrack()` executes,
• *Then* `write(pcmData, 0, pcmData.size)` is called first, and once full-buffer `written == pcmData.size` succeeds and post-write `track.state == STATE_INITIALIZED` (`1`), the track is retained without releasing.
• *Given* a static `AudioTrack` in `STATE_UNINITIALIZED` (`0`) pre-write, an empty PCM buffer, a negative/partial `write()` result (`written != pcmData.size`), a non-`STATE_INITIALIZED` post-write state, or a thrown exception,
• *When* track initialization completes,
• *Then* the actual state or write code is logged, `track.release()` is called immediately without leaking, `null` is stored, and subsequent playback calls degrade safely without crashing.
• *Given* `RadarAlertManager` reactive config collection is cancelled,
• *When* `CancellationException` is thrown by `tuningConfigFlow.collect`,
• *Then* `CancellationException` propagates cleanly rather than being swallowed.
• *Given* active background media playback over Bluetooth headphones and "Force Phone Speaker" enabled,
• *When* an alert chime plays,
• *Then* background media ducks transiently and the chime routes to `TYPE_BUILTIN_SPEAKER` via `setPreferredDevice()`.
• *Given* active alert debouncing in `RadarAlertManager`,
• *When* the system wall clock jumps backwards or forwards by 1 hour (NTP sync / timezone change),
• *Then* debounce cooldowns remain strictly governed by monotonic elapsed time without freezing or sticking.

**Invariants**: Guaranteed volume restoration in `finally`/`onDestroy()`; §3.4 warm static replay (zero `track.stop()`); zero main-thread blocking; zero SQLite schema modifications; 100% 9-language translation parity.

### REQ-TRK-064: 1-Tap Radar Audio Snooze, Peloton-Mode Audio Sync & Smart Urban Alert Suppression [Verified]
- **Tests**: `TST-TRK-064`
- **System Requirement(s)**: `SYSREQ-TRK-005`, `SYSREQ-TRK-007`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `RadarSnoozeController.kt`, `RadarAlertManager.kt`, `RadarEdgeOverlay.kt`, `RadarStatusBadgePill.kt`, `RadarLightQuickSwitchSheet.kt`, `RadarState.kt`, `RadarStateRepository.kt`, `BTLERadarDevice.java`, `TuningPreferencesDataStore.kt`, `RadarSettingsSection.kt`, `strings_radar.xml`
- **Rationale**: Cyclists riding through city traffic, along busy parallel roads, or in group rides experience severe alert fatigue from continuous radar beeping. Navigating deeply buried menus mid-ride is hazardous, and following riders in peloton formations trigger constant spurious alerts. The system must provide 1-tap temporary audio snooze from the Cockpit (`RadarLightQuickSwitchSheet` via threat-state `RadarEdgeOverlay` badge or `RadarLightButton` long-press), automatic audio suppression coupled to tail light Peloton mode, and an automated smart urban convoy filter while preserving 100% active visual rail tracking, haptic feedback, and high-speed threat alerts (ATT-5119, ATT-6708, ATT-8679, ATT-9718, Parent Epic ATT-1286, extending `REQ-TRK-062`, `REQ-TRK-063`, and `REQ-CON-031`).
- **Description**:
  - **REQ-TRK-064.1.1** (*Lifecycle-Decoupled 1-Tap Cockpit Audio Snooze*): The system SHALL provide 1-tap quick snooze actions accessible from `RadarLightQuickSwitchSheet` (opened via active-threat `RadarEdgeOverlay` badge or `RadarLightButton` long-press): Snooze 15 minutes, Snooze 30 minutes, High-Threat Only, and Mute Rest of Ride.
  - **REQ-TRK-064.1.2** (*Lifecycle-Decoupled 1-Tap Cockpit Audio Snooze — Clause 2*): Snooze state, ticker countdown, and expiration SHALL be managed by a lifecycle-safe singleton (`RadarSnoozeController`) in `com.atrainingtracker.banalservice.devices.radar` using a strictly monotonic time clock (`SystemClock.elapsedRealtime()`), ensuring snooze and resume operate consistently across `READY`, `PAUSED`, and `TRACKING` states, survive transient BLE disconnects/reconnects without reset to `INACTIVE`, remain unaffected by wall-clock NTP adjustments or timezone jumps, and reset cleanly upon explicit workout finish.
  - **REQ-TRK-064.2.1** (*Mode-Aware Unclipped Approaching Vehicle Count Retention, Muted-Bell Vector Icon & Accessibility Localization*): While audio is snoozed and vehicles are approaching (`hasActiveThreats`), `RadarStatusBadgePill` SHALL render a dedicated muted-bell vector icon (`ic_radar_bell_muted`) and snooze indicator (`"P"`, `"15m"`, `"U"`, `"!"`, `"M"`) alongside (never replacing or clipping) the active approaching vehicle count (`targets.size`), using `PlatformTextStyle(includeFontPadding = false)`, explicit tight `lineHeight`, `maxLines = 1`, `softWrap = false`, and dynamic sizing across `1.0x` and `1.3x` system font scales.
  - **REQ-TRK-064.2.2** (*Mode-Aware Unclipped Approaching Vehicle Count Retention, Muted-Bell Vector Icon & Accessibility Localization — Clause 2*): In `RadarEdgeSide.FULL_SCREEN` mode, `RadarStatusBadgePill` SHALL render as a horizontal dual-rim stadium capsule (`TTColor.RadarFullScreenMarkerScrim`, `TTColor.RadarFullScreenMarkerInnerBorder`, elevation, solid opaque fill) matching full-screen vehicle capsules.
  - **REQ-TRK-064.2.3** (*Mode-Aware Unclipped Approaching Vehicle Count Retention, Muted-Bell Vector Icon & Accessibility Localization — Clause 3*): In `LEFT`/`RIGHT` Edge Rail mode, `RadarStatusBadgePill` SHALL preserve narrow rail compatibility without clipping vertically or horizontally (while remaining suppressed when `isClear` per `REQ-TRK-062.3`).
  - **REQ-TRK-064.2.4** (*Mode-Aware Unclipped Approaching Vehicle Count Retention, Muted-Bell Vector Icon & Accessibility Localization — Clause 4*): Audio snooze SHALL strictly preserve 100% active, un-dimmed visual vertical target rail tracking and threat animations.
  - **REQ-TRK-064.2.5** (*Mode-Aware Unclipped Approaching Vehicle Count Retention, Muted-Bell Vector Icon & Accessibility Localization — Clause 5*): All threat badge accessibility descriptions SHALL be localized across all 9 supported locales via `radar_overlay_threats_format` and `radar_overlay_threats_fast_format`.
  - **REQ-TRK-064.3.1** (*Acoustic Chime Gating, Haptics Preservation & Manual Resume Override*): Audio snooze, Peloton light mode sync, and Urban congestion mute SHALL gate only acoustic chime playback while strictly preserving haptic vibrations when `config.haptics` is enabled.
  - **REQ-TRK-064.3.2** (*Acoustic Chime Gating, Haptics Preservation & Manual Resume Override — Clause 2*): Tapping "Resume Audio" SHALL cancel active snooze and provide an explicit manual override of active Peloton sync and Urban congestion auto-mute until the next state transition.
  - **REQ-TRK-064.3.3** (*Acoustic Chime Gating, Haptics Preservation & Manual Resume Override — Clause 3*): `RadarSnoozeController` SHALL expose a static `toggleRadarAudioSnooze()` API to support remote handlebar/shifter button invocation (`ATT-1288`).
  - **REQ-TRK-064.4.1** (*Peloton Light Mode Audio Sync*): When `radarPelotonAudioSync` is enabled in `TuningPreferencesDataStore` (default `true`), switching the radar tail light to `PELOTON` mode (`ATT-5102`) SHALL automatically suppress routine `APPROACHING` and `ALL_CLEAR` chimes, retaining only `FAST_APPROACHING` threats and haptic alerts.
  - **REQ-TRK-064.4.2** (*Peloton Light Mode Audio Sync — Clause 2*): Reverting from `PELOTON` mode SHALL immediately restore configured audio alerts.
  - **REQ-TRK-064.5.1** (*Resilient Smart Urban Congestion Suppression*): When `radarSmartUrbanMute` is enabled (default `false`), `RadarAlertManager` SHALL suppress repetitive `APPROACHING` and `ALL_CLEAR` chimes when $\ge 3$ vehicles approach with relative speed $< 5.0\text{ m/s}$ ($< 18\text{ km/h}$) continuously for $\ge 30\text{ s}$.
  - **REQ-TRK-064.5.2** (*Resilient Smart Urban Congestion Suppression — Clause 2*): The 30s congestion accumulator SHALL remain intact when $\ge 3$ total vehicles are present and at least 2 are slow, even if a single faster vehicle ($\ge 5.0\text{ m/s}$) passes.
  - **REQ-TRK-064.5.3** (*Resilient Smart Urban Congestion Suppression — Clause 3*): The system SHALL exit urban suppression once clear or uncongested for $\ge 20\text{ s}$.
  - **REQ-TRK-064.5.4** (*Resilient Smart Urban Congestion Suppression — Clause 4*): Any `FAST_APPROACHING` vehicle SHALL immediately sound the urgent threat chime.
  - **REQ-TRK-064.6** (*Settings Configuration & DataStore Persistence*): `TuningPreferencesDataStore` SHALL persist `radarPelotonAudioSync` (Boolean, default `true`) and `radarSmartUrbanMute` (Boolean, default `false`), exposed in `RadarSettingsSection.kt`.
  - **REQ-TRK-064.7** (*9-Language Localization Parity*): All snooze options, badge text, dialog strings, accessibility threat strings, and settings toggles in `strings_radar.xml` SHALL maintain 100% key and format parity across EN, DE, ES, FR, IT, JA, NL, PL, PT (zero inline emojis).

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
- **Implementation**: `RadarSpatialAudioMath.kt`, `RadarAlertManager.kt`, `RadarAudioFocusBoostController.kt`, `RadarAudioSynthesizer.kt`, `TuningPreferencesDataStore.kt`, `RadarSettingsSection.kt`, `strings_radar.xml`
- **Rationale**: Standard mono radar beeps only signal vehicle proximity, requiring cyclists with headphones to divert their gaze from the roadway to assess whether an approaching vehicle is directly behind them or has pulled into the passing lane, and how rapidly it is closing. By decoding BLE V2 lateral lane offset $x$ and approach speed $v_{\text{rel}}$, the system delivers intuitive 3D spatial audio panning and speed-adaptive pitch modulation directly over stereo and bone-conduction headphones without compromising visual rail tracking, phone speaker output, Main-thread responsiveness, Activity lifecycle safety, or per-target lane-change cooldown integrity (ATT-5120, ATT-6709, ATT-10218, Parent Epic ATT-1286, extending `REQ-TRK-063` and `REQ-CON-030`).
- **Description**:
  - **REQ-TRK-065.1.1** (*Stereo Lateral-Offset Panning & Speaker Gain Collapsing*): When stereo audio output is active and `RadarTarget.lateralOffsetMeters` ($x$) is available from the BLE V2 stream (`6a4e3204`), the system SHALL compute left and right channel gains `(leftGain, rightGain)` according to lateral offset $x$ and configured traffic orientation; In-Lane ($|x| < 1.0\text{ m}$): Centered stereo `(1.0, 1.0)`; Passing Lane ($|x| \ge 1.5\text{ m}$): Panned toward the overtaking ear `(1.0, 0.20)` for Right-Hand Traffic (left ear) or `(0.20, 1.0)` for Left-Hand Traffic (right ear); Linear transition attenuation between $1.0\text{ m}$ and $1.5\text{ m}$.
  - **REQ-TRK-065.1.2** (*Stereo Lateral-Offset Panning & Speaker Gain Collapsing — Clause 2*): When `route == FORCE_SPEAKER`, or 3D spatial audio is disabled, or `route == SYSTEM_DEFAULT` when no external headphones/Bluetooth audio devices are connected, stereo gains SHALL collapse to centered `(1.0, 1.0)` to preserve maximum phone speaker loudness.
  - **REQ-TRK-065.1.3** (*Finite Spatial Gain & Playback Parameter Guard*): `RadarSpatialAudioMath.computeStereoGains()` and `RadarAudioSynthesizer` playback gain/volume clamping SHALL reject non-finite (`NaN`, `±Infinity`) inputs with safe centered/bounded defaults so corrupt telemetry never propagates `NaN` to `AudioTrack.setVolume()` or `setStereoVolume()`.
  - **REQ-TRK-065.2.1** (*Approach-Speed Pitch & Tempo Modulation*): When `radarSpeedPitchModulation` is enabled (default `true`), the system SHALL scale playback pitch and tempo linearly across relative approach speeds $3.0\text{ m/s} \le v_{\text{rel}} \le 30.0\text{ m/s}$ ($11\text{--}108\text{ km/h}$) to pitch range `0.95x .. 1.35x` using `AudioTrack.setPlaybackParams()` without rebuilding static PCM buffers.
  - **REQ-TRK-065.2.2** (*Finite Approach-Speed Pitch Guard*): `RadarSpatialAudioMath.computeSpeedPitch()` SHALL return neutral pitch `1.0f` whenever `approachSpeedMps` is `null` or non-finite (`!isFinite()`), preventing `NaN` or `±Infinity` from crashing `PlaybackParams`.
  - **REQ-TRK-065.3.1** (*Lane-Change Confirmation Spatial Cue & Multi-Target Hysteresis*): When `radarLaneChangeTickEnabled` is enabled (default `true`), transitioning a tracked vehicle from `IN_RIDER_LANE` ($|x| < 1.0\text{ m}$) to `CHANGING_LANE_SAFE` ($|x| \ge 1.5\text{ m}$) SHALL emit a subtle directional spatial tick cue in the overtaking ear.
  - **REQ-TRK-065.3.2** (*Lane-Change Confirmation Spatial Cue & Multi-Target Hysteresis — Clause 2*): `RadarAlertManager` SHALL track per-target `LaneTrackState` across multi-car convoys with spatial boundary hysteresis and a 3,000 ms per-target cooldown, pruning departed target IDs to prevent 8 Hz jitter fluttering.
  - **REQ-TRK-065.3.3** (*Chime-Restore Lane-State Preservation*): Post-chime audio focus and speaker-volume restoration SHALL preserve active `laneTrackStates` (clearing only on `stop()`/`release()` or departed-target pruning) so active target cooldowns and lateral tracking survive every chime.
  - **REQ-TRK-065.3.4** (*Finite Lateral-Offset Transition Guard*): `RadarSpatialAudioMath.isLaneChangeToSafePassing()` SHALL return `false` whenever either the prior or current lateral offset is non-finite (`NaN` or `±Infinity`).
  - **REQ-TRK-065.4** (*DataStore Persistence & Traffic Orientation Configuration*): `TuningPreferencesDataStore` SHALL persist `radarSpatialAudioEnabled` (Boolean, default `true`), `radarSpeedPitchModulation` (Boolean, default `true`), `radarTrafficOrientation` (String/enum `RIGHT_HAND`/`LEFT_HAND`, default `RIGHT_HAND`), and `radarLaneChangeTickEnabled` (Boolean, default `true`), exposed in `RadarSettingsSection.kt`.
  - **REQ-TRK-065.5.1** (*Interactive Audio Preview Controls & Lifecycle Management*): `RadarSettingsSection.kt` SHALL provide interactive audio preview controls (Centered In-Lane, Passing Lane, Slow Approach, Fast Approach, Lane Change Tick) rendered as `AssistChip` action buttons per Design Guidelines §1.2.
  - **REQ-TRK-065.5.2** (*Interactive Audio Preview Controls & Lifecycle Management — Clause 2*): `RadarAlertManager` SHALL expose `releasePreviewSynthesizer()` invoked via `DisposableEffect` on Settings disposal to release native `AudioTrack` resources.
  - **REQ-TRK-065.5.3** (*Interactive Audio Preview Controls & Lifecycle Management — Clause 3*): Subordinate settings nested under spatial audio SHALL render as `SubordinateTuningToggleItem` per Design Guidelines §3.3.
  - **REQ-TRK-065.5.4** (*Interactive Audio Preview Controls & Lifecycle Management — Clause 4*): Deprecated `setStereoVolume()` on mono tracks SHALL be replaced with non-deprecated `setVolume()`.
  - **REQ-TRK-065.5.5** (*Off-Main Preview Synthesis, Application Context & Focus/Boost Parity*): Standalone Settings audio preview (`RadarAlertManager.playAudioPreview()`) SHALL execute PCM synthesis and track creation off the UI thread, bind cached preview audio resources strictly to `applicationContext` (never retaining an `Activity`), apply transient audio focus ducking and speaker volume boost/restore parity when no active tracking manager exists, and restore/release preview audio state cleanly in `releasePreviewSynthesizer()`.
  - **REQ-TRK-065.6** (*9-Language Localization Parity*): All spatial audio toggles, traffic orientation labels, and audio preview buttons in `strings_radar.xml` SHALL maintain 100% key and format parity across EN, DE, ES, FR, IT, JA, NL, PL, PT (zero inline emojis).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: `REQ-TRK-063` (Radar Alert Engine) and `REQ-TRK-065` (Spatial Audio & Speed Pitch Modulation), extending `REQ-CON-028` and `REQ-CON-030`. Targets `RadarSpatialAudioMath.kt`, `RadarAlertManager.kt`, `RadarAudioSynthesizer.kt`, and `RadarSettingsSection.kt`.
2. *Historical Origin & Commit Trace*: `ATT-5120` introduced spatial audio panning and pitch modulation in commit `28fb9956`; `ATT-5086` introduced the core alert manager in commit `85790a1b`; `ATT-6709` (`1ad742ba`) refined speaker gain collapse, `FAST_APPROACHING` kinematics selection, and per-target lane tracking but erroneously duplicated `laneTrackStates.clear()` into the 350 ms `restoreRunnable`; `ATT-10218` removes that wipe, guards non-finite math, and brings standalone Settings preview to applicationContext/focus/boost/off-Main parity.
3. *Root Reason for Existing Formulation*: `laneTrackStates.clear()` was accidentally copied alongside `restoreSpeakerVolumeLocked()` in `restoreRunnable`, and standalone preview bypassed focus/boost/background dispatch assuming quick lightweight playback; KW50 review (`ATT-10179` `G-07`) surfaced the cooldown wipe, Activity leak, UI-thread synthesis, and `NaN` propagation.
4. *Preservation of Core Invariants*: Full phone speaker volume preserved; zero regression on headphone stereo panning; 100% 9-language translation parity; zero native `AudioTrack` resource leaks; zero visual/layout changes to Settings chips.

**Acceptance Criteria (Given-When-Then)**:
• *Given* 3D spatial audio enabled and Right-Hand Traffic configured,
• *When* an approaching vehicle shifts laterally from $x = 0.0\text{ m}$ to $x = -2.0\text{ m}$,
• *Then* the audio chime pans from centered `(1.0, 1.0)` toward the left ear `(1.0, 0.20)`.
• *Given* a tracked vehicle triggers a lane-change tick at $t = 0\text{ ms}$ and the 350 ms post-chime restore callback runs,
• *When* the vehicle jitters laterally within `3,000 ms`,
• *Then* `laneTrackStates` remains intact and zero duplicate lane-change ticks are emitted until the target returns to `IN_RIDER_LANE` and cooldown elapses.
• *Given* speed-adaptive pitch modulation enabled and `approachSpeedMps` is `NaN`, `+Infinity`, or `-Infinity`,
• *When* `RadarSpatialAudioMath.computeSpeedPitch()` runs,
• *Then* neutral `1.0f` is returned (and `isLaneChangeToSafePassing()` returns `false` on non-finite offsets).
• *Given* speed-adaptive pitch modulation enabled,
• *When* a vehicle approaches at $25.0\text{ m/s}$ ($90\text{ km/h}$) versus $5.0\text{ m/s}$ ($18\text{ km/h}$),
• *Then* the alert chime playback pitch scales from `~1.0x` to `~1.28x`.
• *Given* `route == FORCE_SPEAKER` or `route == SYSTEM_DEFAULT` without headphones connected,
• *When* a passing vehicle triggers an alert,
• *Then* stereo gains remain centered `(1.0, 1.0)` to preserve full phone speaker volume.
• *Given* multiple approaching targets including a slow trailing car and a fast approaching threat,
• *When* escalating to `FAST_APPROACHING`,
• *Then* `RadarAlertManager` selects the kinematics of the `FAST_APPROACHING` target to drive alert pitch and panning.
• *Given* `activeInstance == null` and a user taps a preview chip in `RadarSettingsSection`,
• *When* `RadarAlertManager.playAudioPreview()` executes,
• *Then* synthesis runs off the UI thread using `context.applicationContext`, transient audio focus and speaker boost/restore execute identically to active tracking, and `releasePreviewSynthesizer()` releases tracks and restores volume/focus cleanly on Settings disposal.

**Invariants**: Warm `MODE_STATIC` replay latency preserved without AudioFlinger port teardown; zero volume reduction on phone speaker; zero SQLite schema modifications; 100% 9-language translation parity; zero native resource leaks.

---

## 4. BLE, ANT+, Location & Sensor Pipeline Connectivity
*Mid-workout BLE/ANT+ reconnection, Polar IMU bridge, repository-only service persistence, sensor hierarchy, location gating, and pipeline hardening.*

### REQ-CON-036: Resilient Mid-Workout BLE Peripheral Reconnection, Scan-Quota Throttling & Hardware Auto-Connect Architecture [Verified]
- **Tests**: `TST-CON-036`
- **System Requirement(s)**: `SYSREQ-TRK-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `MyBTLEDevice.java`, `DeviceManager.java`
- **Rationale**: Mid-workout BLE disconnections caused by RF body-shadowing or momentary signal loss must not permanently abandon reconnection when a single search timeout expires. Peripheral drivers must persist retry chains with exponential backoff and hardware autoConnect while preserving battery bounding for never-seen offline sensors at startup (ATT-7755, Parent Epic ATT-5910, extending REQ-CON-020 and REQ-CON-023).
- **Description**:
  - **REQ-CON-036.1.1** (*Continuous Mid-Session Reconnection Invariant*): `MyBTLEDevice` SHALL track whether the device has successfully connected in the current session (`mHasConnectedInSession`) and/or whether workout tracking is active (`TrackingMode.TRACKING` / `PAUSED`).
  - **REQ-CON-036.1.2** (*Continuous Mid-Session Reconnection Invariant — Clause 2*): Initial startup search for never-seen offline sensors SHALL terminate after `mSearchTimeoutRunnable` and bounded `mMyRemoteDeviceTries` to conserve battery.
  - **REQ-CON-036.1.3** (*Continuous Mid-Session Reconnection Invariant — Clause 3*): A mid-session disconnect of a previously connected peripheral (`!mIsShutDown`) SHALL NEVER abandon reconnection upon search timeout expiration.
  - **REQ-CON-036.1.4** (*Continuous Mid-Session Reconnection Invariant — Clause 4*): Upon timeout expiration without data during mid-session recovery, `MyBTLEDevice` SHALL reschedule `mReconnectRunnable` with exponential backoff (1s up to 16s) until reconnected or shut down.
  - **REQ-CON-036.2** (*Hardware-Offloaded `autoConnect = true` & Direct Connection Resilience*): For reconnecting an already-known / session-connected BLE peripheral, `MyBTLEDevice` SHALL maintain a persistent controller-level GATT connection request (`connectGatt(mContext, /* autoConnect = */ true, mGattCallback, BluetoothDevice.TRANSPORT_LE)`) so the Bluetooth controller automatically establishes connection upon receiving the peripheral's advertisement without hammering active scanner windows.
  - **REQ-CON-036.3.1** (*Sliding-Window BLE Scan Quota Throttling & Safe Fallback*): `MyBTLEDevice` SHALL enforce sliding-window scan rate throttling (maximum 4 scans per 30 seconds) to comply with Android framework BLE scanner limits (preventing `BluetoothLeScanner` unregistration errors).
  - **REQ-CON-036.3.2** (*Sliding-Window BLE Scan Quota Throttling & Safe Fallback — Clause 2*): When scan assistance is throttled, unavailable, or encounters `onScanFailed`, `MyBTLEDevice` SHALL fall back immediately to direct/auto `connectGatt` without stranding the state machine.
  - **REQ-CON-036.4** (*Session Re-Registration & State Machine Hygiene*): Upon successful reconnection (`STATE_CONNECTED` -> `onServicesDiscovered`), `MyBTLEDevice` SHALL re-discover services, re-enable characteristic notifications (CCCD), re-register sensors with `MySensorManager`, and reset backoff delay to `INITIAL_RECONNECT_DELAY_MS`.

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

### REQ-CON-045: Polar Live IMU Streaming Bridge Search Timeout & GATT Contention Recovery [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-CON-045`, `TST-CON-050`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-002`, `SYSREQ-DEX-007`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `PolarOnlineStreamingBridge.kt`, `DeviceManager.java`
- **Rationale**: During sequential sensor discovery (`DeviceManager.mSearchQueue`), `PolarOnlineStreamingBridge.startSearching()` starts scanning without a search timeout watchdog. If the Polar sensor (H10 or Verity Sense) is turned off, out of range, or held in an open GATT connection by another application (e.g., Polar Flow suppressing connectable advertisements), Polar SDK's internal scan hangs indefinitely. Without `notifyStopSearching(false)`, the entire peripheral search queue deadlocks, blocking subsequent sensors (such as Garmin Varia Radar or powermeters). Furthermore, if `polarApi != null`, `connectPersistentSession()` exits silently after `notifyStartSearching()` has already been dispatched, permanently freezing the UI on repeated searches or after disconnect / Bluetooth adapter power cycles (`ATT-8451`, extending `REQ-SET-112.2` and `REQ-CON-004`).
- **Description**:
  - **REQ-CON-045.1.1** (*Deterministic Search Timeout & Queue Unblocking*): `PolarOnlineStreamingBridge.startSearching()` SHALL schedule a deterministic search timeout matching `TrainingApplication.getBtleSearchPeriodMs()` (analogous to `MyBTLEDevice`).
  - **REQ-CON-045.1.2** (*Deterministic Search Timeout & Queue Unblocking — Clause 2*): If the timeout expires before `deviceConnected` is received, the bridge SHALL abort the ongoing scan/connect attempt, invoke `notifyStopSearching(false)` to unblock `DeviceManager.mSearchQueue`, and (if `!isReceivingData()`) disconnect from the device via `polarApi.disconnectFromDevice(polarId)`.
  - **REQ-CON-045.2.1** (*Idempotent Search & Session State Recovery on Cached `polarApi`*): Calling `startSearching()` when `polarApi != null` SHALL NOT silently exit without attempting connection.
  - **REQ-CON-045.2.2** (*Idempotent Search & Session State Recovery on Cached `polarApi` — Clause 2*): If already connected and receiving data (`isReceivingData() == true`), `startSearching()` SHALL immediately invoke `notifyStopSearching(true)` without re-opening sessions.
  - **REQ-CON-045.2.3** (*Idempotent Search & Session State Recovery on Cached `polarApi` — Clause 3*): If disconnected (`isReceivingData() == false`), `startSearching()` SHALL re-initiate `api.connectToDevice(polarId)` (or re-instantiate `polarApi` if the SDK session is invalidated/closed) and schedule the search timeout watchdog.
  - **REQ-CON-045.3** (*Search Watchdog Cancellation on Connection*): When `deviceConnected(polarDeviceInfo)` callback is received during an active search, `PolarOnlineStreamingBridge` SHALL immediately cancel the active search timeout watchdog, invoke `notifyStopSearching(true)`, register sensors, and synchronize active streaming sessions.
  - **REQ-CON-045.4.1** (*Bluetooth Power Cycle & Lifecycle Teardown*): `PolarOnlineStreamingBridge.sdkCallback` SHALL implement `blePowerStateChanged(powered: Boolean)`.
  - **REQ-CON-045.4.2** (*Bluetooth Power Cycle & Lifecycle Teardown — Clause 2*): When `powered == false`, the bridge SHALL mark `isConnectedFlag = false`, cancel active streaming coroutines (`hrJob`, `accJob`, `gyroJob`), release the `ACC` ownership lock in `PolarOfflineGattCoordinator`, unregister sensors, and (if currently searching) cancel the search timeout watchdog and invoke `notifyStopSearching(false)`.
  - **REQ-CON-045.4.3** (*Bluetooth Power Cycle & Lifecycle Teardown — Clause 3*): `shutDown()` SHALL cancel the search timeout watchdog, disconnect/cleanup `polarApi`, unregister receivers, and cancel the coroutine scope, while strictly preserving `activeBridges` registry contracts (`ATT-8019`), API < 33 fallback, cadence/dynamics arbitration (`REQ-SET-112.4`), and offline GATT sharing (`REQ-SET-112.3`).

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
  - **REQ-TRK-066.1.1** (*TrackerService Persistence Decoupling*): `TrackerService.java` SHALL eliminate all direct calls to `WorkoutSummariesDatabaseManager`, `WorkoutSamplesDatabaseManager`, `LapsDatabaseManager`, `SportTypeDatabaseManager`, `ActiveDevicesDbHelper`, `WorkoutRrDatabaseManager`, and `KnownLocationsDatabaseManager`.
  - **REQ-TRK-066.1.2** (*TrackerService Persistence Decoupling — Clause 2*): All session initialization, crash-resume rehydration, lap persistence, 1-Hz sample recording, extrema updates, error logging, active device binding, and session finalization SHALL route through `WorkoutRepository`, `SportTypesRepository`, `DeviceDataRepository`, `KnownLocationsRepository`, and `WorkoutRrRepository`.
  - **REQ-TRK-066.2.1** (*BANALService Sport Type Decoupling*): `BANALService.java` SHALL eliminate all direct calls to `SportTypeDatabaseManager.getInstance(...)`.
  - **REQ-TRK-066.2.2** (*BANALService Sport Type Decoupling — Clause 2*): Sport type identifier resolution, UI names, default sport type lookups, and active sport type lists SHALL route through `SportTypesRepository`.
  - **REQ-TRK-066.3.1** (*DeviceManager Decoupling & PairedRemoteDeviceDto*): `DeviceManager.java` SHALL eliminate all direct calls to `DevicesDatabaseManager.getInstance(...)` and raw SQLite queries on `DevicesDbHelper.DEVICES`.
  - **REQ-TRK-066.3.2** (*DeviceManager Decoupling & PairedRemoteDeviceDto — Clause 2*): `DeviceDataRepository` SHALL expose `getPairedRemoteDevices(protocol)` returning a list of strongly-typed `PairedRemoteDeviceDto` instances, encapsulating device ID, protocol, device type, ANT device number, and Bluetooth MAC address with zero leaky Cursors or SQLite handles.
  - **REQ-TRK-066.4.1** (*High-Frequency Execution & Invariant Preservation*): High-frequency 1-Hz sample recording delegates in `WorkoutRepository` SHALL execute on `TrackerService.mDbExecutor` with zero thread contention or dropped samples.
  - **REQ-TRK-066.4.2** (*High-Frequency Execution & Invariant Preservation — Clause 2*): Core system invariants SHALL remain strictly preserved: unconditional `FINISHED = 1` commitment in a minimal transaction (`REQ-TRK-030.1`), mid-workout PRAGMA table info schema discovery (`REQ-TRK-026.4` / `REQ-TRK-051.1`), and bit-exact crash resume (`REQ-TRK-031.3`).
  - **REQ-TRK-066.5** (*Zero Backdoor Getters & Service Architecture Cleanliness*): Domain repositories SHALL NOT expose public or internal `get*DatabaseManager()`, `get*DbHelper()`, raw database-handle, or raw `Cursor` getters to service callers (adhering to coding standards §2.5).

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
  - **REQ-TRK-069.1.1** (*ANT+ estTimestamp UTC Epoch Conversion*): `ANTHeartRateDevice.java` SHALL convert `estTimestamp` from boot-relative monotonic time to UTC epoch milliseconds: `epochOffset = System.currentTimeMillis() - SystemClock.elapsedRealtime()`, setting `beatTimestampMs = (estTimestamp > 0) ? (epochOffset + estTimestamp) : System.currentTimeMillis()`.
  - **REQ-TRK-069.1.2** (*ANT+ estTimestamp UTC Epoch Conversion — Clause 2*): When `estTimestamp <= 0` or upon gap recovery / `DataState.ZERO_DETECTED`, `beatTimestampMs` SHALL fall back safely to `System.currentTimeMillis()`.
  - **REQ-TRK-069.1.3** (*ANT+ estTimestamp UTC Epoch Conversion — Clause 3*): ANT+ beats delivered to `HRVMetricsDevice` SHALL survive `pruneOldBeats(now)` evaluation over the 120s sliding window without spurious eviction.
  - **REQ-TRK-069.2.1** (*Driver Reconnection Sensor Re-Registration*): `ANTHeartRateDevice.unregisterSensors()` and `BTLEHeartRateDevice.unregisterSensors()` SHALL set `mRrIntervalSensor = null`.
  - **REQ-TRK-069.2.2** (*Driver Reconnection Sensor Re-Registration — Clause 2*): On sensor reconnection and subsequent `registerSensors()` execution, `mRrIntervalSensor` SHALL be newly instantiated and registered with `addAndRegisterSensor`, ensuring continuous RR beat streaming after reconnect.
  - **REQ-TRK-069.3.1** (*BLE Bundled RR Backward Anchoring & Sub-ms Drift Guard*): In `BTLEHeartRateDevice.java`, when receiving bundled RR packets ($K > 1$), the driver SHALL anchor the most recent beat ($K$) to `packetArrivalMs` and back-calculate prior beats ($1 \dots K-1$) in reverse as `t_{k-1} = t_k - RR_k`.
  - **REQ-TRK-069.3.2** (*BLE Bundled RR Backward Anchoring & Sub-ms Drift Guard — Clause 2*): Continuous timestamp accumulation SHALL maintain floating-point (`double`) precision to prevent integer round-off drift accumulation, guaranteeing that drift against phone arrival clock remains $< 2000\text{ ms}$ over $\ge 60\text{ min}$ of continuous streaming without packet loss.
  - **REQ-TRK-069.4.1** (*End-to-End ANT+ & BLE Integration Integrity*): Integration tests wiring `ANTHeartRateDevice` into `HRVMetricsDevice` SHALL verify that valid ANT+ beat streams compute non-zero `rMSSD` and valid `DFA a1` in real-time.
  - **REQ-TRK-069.4.2** (*End-to-End ANT+ & BLE Integration Integrity — Clause 2*): Core invariants (`deltaC == 1` continuity guard, `ARTIFACT_GAP` on packet drop, optical sensor fallback `flag = 0x00`) SHALL remain 100% preserved.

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
  - **REQ-TRK-070.1.1** (*Authoritative 6-Group Top-Level Category Taxonomy*): `com.atrainingtracker.banalservice.sensor.SensorCategory` SHALL define exactly 6 top-level categories: 1. `POWER_AND_PEDALING` (`R.string.sensor_category_power_and_pedaling`, `R.drawable.ic_power`) 2. `HEART_RATE_AND_ENERGY` (`R.string.sensor_category_heart_rate_and_energy`, `R.drawable.ic_heart_rate`): unifies all 5 HRV metrics (`HRV_DFA_A1`, `HRV_RMSSD`, `RR_INTERVAL`, `HRV_ARTIFACT_RATE`, `LIVE_HR_DRIFT`), heart rate (`HR`), and energy (`CALORIES`). 3. `SPEED_PACE_AND_DISTANCE` (`R.string.sensor_category_speed_pace_and_distance`, `R.drawable.ic_speed`): merges `CADENCE` and `STRIDES`, eliminating stranded cadence. 4. `TIME_AND_LAPS` (`R.string.sensor_category_time_and_laps`, `R.drawable.ic_time_active`) 5. `ELEVATION` (`R.string.sensor_category_elevation`, `R.drawable.ic_altitude`): renamed from `ELEVATION_AND_NAVIGATION`. 6. `SYSTEM_ENVIRONMENT_AND_DIAGNOSTICS` (`R.string.sensor_category_system_environment_and_diagnostics`, `R.drawable.ic_battery_full`): radar safety, battery, ambient temperature, and system diagnostics.
  - **REQ-TRK-070.1.2** (*Authoritative 6-Group Top-Level Category Taxonomy — Clause 2*): Legacy enums `CADENCE_AND_RUNNING` and `ELEVATION_AND_NAVIGATION` SHALL be eliminated.
  - **REQ-TRK-070.2.1** (*SensorSubCategory Hierarchy & SensorType Mapping*): `com.atrainingtracker.banalservice.sensor.SensorSubCategory` SHALL define 9 sub-categories with localized title resource IDs (`getTitleResId()`): 1. `POWER_LOAD` (`R.string.sensor_sub_category_power_load`): `NORMALIZED_POWER`, `POWER_TO_WEIGHT`, `INTENSITY_FACTOR`, `TSS`, `WORK_KJ` 2. `POWER_ROLLING` (`R.string.sensor_sub_category_power_rolling`): `POWER_5S`, `POWER_1M`, `POWER_5M`, `POWER_20M` 3. `POWER_PEAK` (`R.string.sensor_sub_category_power_peak`): `POWER_PEAK_5S`, `POWER_PEAK_1M`, `POWER_PEAK_5M`, `POWER_PEAK_20M` 4. `PEDALING_DYNAMICS` (`R.string.sensor_sub_category_pedaling_dynamics`): `TORQUE`, `PEDAL_POWER_BALANCE`, `PEDAL_SMOOTHNESS`, `PEDAL_SMOOTHNESS_L`, `PEDAL_SMOOTHNESS_R`, `TORQUE_EFFECTIVENESS_L`, `TORQUE_EFFECTIVENESS_R` 5. `HRV_AND_DRIFT` (`R.string.sensor_sub_category_hrv_and_drift`): `HRV_DFA_A1`, `HRV_RMSSD`, `RR_INTERVAL`, `HRV_ARTIFACT_RATE`, `LIVE_HR_DRIFT` 6. `LAP_METRICS` (`R.string.sensor_sub_category_lap_metrics`): `TIME_LAP`, `DISTANCE_m_LAP`, `LAP_NR` 7. `RADAR_SAFETY` (`R.string.sensor_sub_category_radar_safety`): `RADAR_THREAT_COUNT`, `RADAR_CLOSEST_RANGE_m`, `RADAR_APPROACH_SPEED_mps`, `RADAR_THREAT_SEVERITY`, `RADAR_PASSING_DISTANCE_m`, `RADAR_LARGE_VEHICLE_COUNT` 8. `AMBIENT_TEMPERATURE` (`R.string.sensor_sub_category_ambient_temperature`): `TEMPERATURE`, `TEMPERATURE_MIN`, `TEMPERATURE_MAX` 9. `PHONE_BATTERY_GROUP` (`R.string.sensor_sub_category_phone_battery`): `PHONE_BATTERY`, `BATTERY_REMAINING_TIME`
  - **REQ-TRK-070.2.2** (*SensorSubCategory Hierarchy & SensorType Mapping — Clause 2*): `SensorType` SHALL expose `@Nullable public SensorSubCategory getSubCategory()`.
  - **REQ-TRK-070.2.3** (*SensorSubCategory Hierarchy & SensorType Mapping — Clause 3*): Direct core metrics (`POWER`, `W_PRIME_BAL`, `HR`, `CALORIES`, `SPEED_mps`, `PACE_spm`, `DISTANCE_m`, `CADENCE`, `STRIDES`, `TIME_ACTIVE`, `TIME_TOTAL`, `TIME_OF_DAY`, `ALTITUDE`, `ASCENT`, `DESCENT`, `SLOPE`, `VERTICAL_SPEED`, `BEARING`, `LINE_DISTANCE_m`, `LATITUDE`, `LONGITUDE`, `ACCURACY`, `SENSORS`, `ACCUMULATED_SENSORS`) SHALL return `null` for `getSubCategory()`.
  - **REQ-TRK-070.2.4** (*SensorSubCategory Hierarchy & SensorType Mapping — Clause 4*): All 63 `SensorType` constants SHALL map to their designated `SensorCategory` and `@Nullable SensorSubCategory`.
  - **REQ-TRK-070.3.1** (*ActivityType Sensor Telemetry Wiring & Priority Athletic Ordering*): `ActivityType.getSensorTypeArray()` SHALL wire all 8 missing Power Duration metrics (`POWER_5S`, `POWER_1M`, `POWER_5M`, `POWER_20M`, `POWER_PEAK_5S`, `POWER_PEAK_1M`, `POWER_PEAK_5M`, `POWER_PEAK_20M`) into `BIKE_POWER`, achieving 100% parity with `CyclingPowerMetricsDevice.java`.
  - **REQ-TRK-070.3.2** (*ActivityType Sensor Telemetry Wiring & Priority Athletic Ordering — Clause 2*): `ActivityType.getSensorTypeArray()` SHALL wire both Radar V2 metrics (`RADAR_PASSING_DISTANCE_m`, `RADAR_LARGE_VEHICLE_COUNT`) into cycling profiles (`BSportType.BIKE`).
  - **REQ-TRK-070.3.3** (*ActivityType Sensor Telemetry Wiring & Priority Athletic Ordering — Clause 3*): Radar metrics SHALL NOT be included in running or non-cycling profiles.
  - **REQ-TRK-070.3.4** (*ActivityType Sensor Telemetry Wiring & Priority Athletic Ordering — Clause 4*): `CALORIES` SHALL be uncommented and enabled across all sports profiles where previously disabled.
  - **REQ-TRK-070.3.5** (*ActivityType Sensor Telemetry Wiring & Priority Athletic Ordering — Clause 5*): Metrics within `getSensorTypeArray()` SHALL be ordered by athletic priority: primary immediate telemetry (Power, HR, Speed, Cadence) precedes calculated load metrics, duration benchmarks, pedaling dynamics, and diagnostic metadata.
  - **REQ-TRK-070.4.1** (*2-Level Nested Accordion Selector & Capability Badging in EditSensorFieldDialog*): `EditSensorFieldDialog.kt` (`SensorTypeSelectorSection`) SHALL present a 2-level accordion hierarchy; 6 top-level `SensorCategory` accordion headers.
  - **REQ-TRK-070.4.2** (*2-Level Nested Accordion Selector & Capability Badging in EditSensorFieldDialog — Clause 2*): Inside each expanded category, direct core metrics (`subCategory == null`) SHALL be rendered immediately at the top for instant 1-tap selection.
  - **REQ-TRK-070.4.3** (*2-Level Nested Accordion Selector & Capability Badging in EditSensorFieldDialog — Clause 3*): Sub-category items SHALL be grouped into collapsible `SensorSubCategory` accordion cards.
  - **REQ-TRK-070.4.4** (*2-Level Nested Accordion Selector & Capability Badging in EditSensorFieldDialog — Clause 4*): Upon opening the dialog or changing selection, the active `SensorType`'s parent `SensorCategory` and child `SensorSubCategory` (if present) SHALL be automatically expanded.
  - **REQ-TRK-070.4.5** (*2-Level Nested Accordion Selector & Capability Badging in EditSensorFieldDialog — Clause 5*): When the athlete enters a search query, matching categories and sub-categories SHALL expand automatically.
  - **REQ-TRK-070.4.6** (*2-Level Nested Accordion Selector & Capability Badging in EditSensorFieldDialog — Clause 6*): Each sensor type item row SHALL display compact capability badges; A "Bar" badge if `TrackingViewsDbHelper.isBarSupported(sensorType, activityType)` is true; A "Graph" badge if `TrackingViewsDbHelper.isGraphSupported(sensorType)` is true.
  - **REQ-TRK-070.4.7** (*2-Level Nested Accordion Selector & Capability Badging in EditSensorFieldDialog — Clause 7*): Strict preservation of `AppModalBottomSheet` scroll safety (Section 5.8): all accordions and rows SHALL render within standard `Column` layouts without nested scroll containers.
  - **REQ-TRK-070.5.1** (*9-Language Localization Parity*): All category and sub-category title string resources (`sensor_category_*`, `sensor_sub_category_*`) SHALL achieve 100% parity across all 9 application locales: English (`values/`), German (`values-de/`), Spanish (`values-es/`), French (`values-fr/`), Italian (`values-it/`), Japanese (`values-ja/`), Dutch (`values-nl/`), Polish (`values-pl/`), and Portuguese (`values-pt/`).
  - **REQ-TRK-070.5.2** (*9-Language Localization Parity — Clause 2*): Capability badges SHALL provide localized accessibility descriptions and labels.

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
  - **REQ-TRK-071.1.1** (*Idempotent Registration Guard*): `SpeedAndLocationDevice_GoogleFused` SHALL maintain an internal registration flag `mUpdatesRegistered` (initially `false`).
  - **REQ-TRK-071.1.2** (*Idempotent Registration Guard — Clause 2*): In `onConnected()` and `checkOrReRegisterLocationUpdates()`, if `mUpdatesRegistered == true`, the device SHALL immediately return without invoking `LocationServices.FusedLocationApi.requestLocationUpdates(...)`.
  - **REQ-TRK-071.2** (*State Flag Transition on Registration*): Upon successfully requesting location updates via `LocationServices.FusedLocationApi.requestLocationUpdates(...)`, `SpeedAndLocationDevice_GoogleFused` SHALL set `mUpdatesRegistered = true`.
  - **REQ-TRK-071.3** (*Defensive Lifecycle Teardown & Clean Unregistration*): In `shutDown()`, if `mGoogleApiClient != null && mGoogleApiClient.isConnected()`, `SpeedAndLocationDevice_GoogleFused` SHALL invoke `LocationServices.FusedLocationApi.removeLocationUpdates(mGoogleApiClient, this)` within a defensive try-catch block, reset `mUpdatesRegistered = false`, and disconnect the client.
  - **REQ-TRK-071.4** (*Connection State Reset*): Upon `onConnectionSuspended()` or `onConnectionFailed()`, `SpeedAndLocationDevice_GoogleFused` SHALL reset `mUpdatesRegistered = false`.
  - **REQ-TRK-071.5** (*Registration State Observability*): `SpeedAndLocationDevice_GoogleFused` SHALL expose a thread-safe public `isLocationUpdatesRegistered()` query returning `mUpdatesRegistered` for contract verification and parity with `SpeedAndLocationDevice_GPS`.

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

### REQ-TRK-074: Duplicate Location Callback Filtering, Asymmetric Deadband Separation & Stationary Pinning Entry Hysteresis in `SpeedAndLocationDevice` [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-TRK-074`
- **System Requirement(s)**: `SYSREQ-TRK-004`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `app/src/main/java/com/atrainingtracker/banalservice/devices/SpeedAndLocationDevice.java`, `app/src/test/java/com/atrainingtracker/banalservice/devices/SpeedAndLocationDeviceStationaryJitterTest.kt`
- **Rationale**: During active athletic tracking (especially on devices using Google Fused Location Provider, `SpeedAndLocationDevice_GoogleFused`), sub-second duplicate/burst callbacks (e.g. 50–150 ms apart with identical coordinates and `speed == 0.0f` from resting phone IMUs) and low-speed movements (e.g. hill climbing $\le 15\text{--}21\text{ km/h}$ where 1-second displacement $\le \text{escapeRadius}$) erroneously triggered stationary anchor pinning (`mIsStationaryPinned = true`), repeatedly overwriting valid moving velocity with `0.0 km/h` and interrupting distance accumulation. The system SHALL ignore sub-interval and duplicate location callbacks, separate the stationary pinning entry threshold (`deadbandRadius`) from the exit escape threshold (`escapeRadius`), and enforce multi-tick entry hysteresis ($\ge 3$ consecutive 1 Hz updates) before transitioning from moving (`!mIsStationaryPinned`) into pinned (`mIsStationaryPinned = true`) state (ATT-6682, amending `REQ-TRK-048.1` and `REQ-TRK-056.1`).
- **Description**:
  - **REQ-TRK-074.1** (*Sub-Interval & Duplicate Callback Guard*): In `SpeedAndLocationDevice.onNewLocation()`, when `mPrevLocation != null`: If $\Delta t_{\text{ms}} = \text{location.getTime()} - \text{mPrevLocation.getTime()} < 250\text{ ms}$, OR if $(\text{rawDelta} == 0.0\text{ m} \land \Delta t_{\text{ms}} < 900\text{ ms})$: `SpeedAndLocationDevice` SHALL ignore the fix and return immediately without updating `mPrevLocation`, without mutating `mIsStationaryPinned`, without zeroing `mSpeed`, and without publishing spurious zero velocity to `mSpeedSensor`.
  - **REQ-TRK-074.2.1** (*Separation of Entry and Exit Pinning Thresholds*): The entry candidate condition to begin stationary pinning while moving (`!mIsStationaryPinned`) SHALL be evaluated against `deadbandRadius` ($\max(3.0\text{ m}, 0.6 \times \text{accuracy})$) and NOT against `escapeRadius` ($\max(3.0\text{ m}, 1.5 \times \text{accuracy})$).
  - **REQ-TRK-074.2.2** (*Separation of Entry and Exit Pinning Thresholds — Clause 2*): The exit condition to unpin while already pinned (`mIsStationaryPinned`) SHALL continue to require `distFromAnchor > deadbandRadius` (with positive Doppler speed or displacement exceeding `escapeRadius`).
  - **REQ-TRK-074.3.1** (*Stationary Pinning Entry Hysteresis*): `SpeedAndLocationDevice` SHALL maintain an entry hysteresis streak counter `mStationaryHysteresisCount` (initialized to `0`).
  - **REQ-TRK-074.3.2** (*Stationary Pinning Entry Hysteresis — Clause 2*): When `mIsStationaryPinned == true`: `mStationaryHysteresisCount` SHALL remain `0`.
  - **REQ-TRK-074.3.3** (*Stationary Pinning Entry Hysteresis — Clause 3*): When unpinning occurs, `mStationaryHysteresisCount` SHALL reset to `0`.
  - **REQ-TRK-074.3.4** (*Stationary Pinning Entry Hysteresis — Clause 4*): When `mIsStationaryPinned == false`, `mPrevLocation != null`, and candidate stationary conditions are met — $(\text{isDopplerStationary} \land \text{rawDelta} \le \text{deadbandRadius}) \lor (\neg \text{hasSpeed} \land \text{rawDelta} \le \text{deadbandRadius} \land mSpeed \le \text{SPEED\_ZERO\_THRESHOLD})$ — `mStationaryHysteresisCount` SHALL increment by `1`.
  - **REQ-TRK-074.3.5** (*Stationary Pinning Entry Hysteresis — Clause 5*): If `mStationaryHysteresisCount >= STATIONARY_PINNING_HYSTERESIS_TICKS` (constant $= 3$): The device SHALL transition to `mIsStationaryPinned = true`, set `mStationaryAnchor = location`, set `delta_distance = 0.0`, clamp `speed = 0.0`, and reset `mStationaryHysteresisCount = 0`.
  - **REQ-TRK-074.3.6** (*Stationary Pinning Entry Hysteresis — Clause 6*): Else (`mStationaryHysteresisCount < 3`): The device SHALL remain in `mIsStationaryPinned = false`, treat the tick as transient movement, compute `delta_distance = rawDelta`, calculate `calcSpeed`, and fall back to geometric speed (`REQ-TRK-056.2`), preventing single-sample zero-speed drops.
  - **REQ-TRK-074.3.7** (*Stationary Pinning Entry Hysteresis — Clause 7*): When `mIsStationaryPinned == false`, `mPrevLocation != null`, and $\text{rawDelta} > \text{deadbandRadius}$ or $\text{rawSpeed} > \text{SPEED\_ZERO\_THRESHOLD}$, `SpeedAndLocationDevice` SHALL reset `mStationaryHysteresisCount` to `0` and continue normal movement progression.
  - **REQ-TRK-074.4** (*Initial Fix Immediate Pinning Invariance*): When `mPrevLocation == null` (initial fix at session start): If $\text{isDopplerStationary}$ or $\neg \text{hasSpeed}$, `SpeedAndLocationDevice` SHALL immediately initialize `mStationaryAnchor = location` and `mIsStationaryPinned = true` with zero hysteresis delay, preserving start-line stationary jitter suppression (`REQ-TRK-048.1`).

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
- **Rationale**: Prior unit tests isolated tracking components using heavy mocking of databases and services, leaving the full tracking chain unverified as integrated software. In compliance with ASPICE SWE.5 (Remediation ID C-11), the system SHALL verify the integrated execution of TrackerService, sensor telemetry ingestion, active/pause/resume state transitions, and real SQLite persistence (workout_summaries, workout_samples, workout_rr_intervals, and laps) using Robolectric and authentic database engines (ATT-6185).
- **Description**:
  - **REQ-TRK-075.1** (*Start Tracking and Multi-Sensor Telemetry Persistence*): Upon starting a workout, TrackerService SHALL create a record in `workout_summaries`, dynamically create the `workout_samples_<baseFileName>` table, ingest simulated multi-sensor telemetry (Heart Rate, Speed, Cadence, Power, GPS coordinates, Altitude), persist sample rows to SQLite, and stream beat-to-beat RR intervals to `workout_rr_intervals`.
  - **REQ-TRK-075.2** (*Manual Pause Invariant*): When tracking is paused, TrackerService SHALL suspend sample row insertions into the dynamic samples table and freeze active time (`TIME_ACTIVE_s`), while continuing to update total elapsed time (`TIME_TOTAL_s`) in `workout_summaries`.
  - **REQ-TRK-075.3** (*Manual Resume Continuity*): Upon resuming from pause, TrackerService SHALL resume accumulating active time (`TIME_ACTIVE_s`) and resume inserting sample rows into the dynamic samples table.
  - **REQ-TRK-075.4.1** (*Auto-Pause State Transitions — Pause*): When speed drops below the configured auto-pause speed threshold, TrackerService and AutoPauseManager SHALL transition state to `AUTO_PAUSED` and emit the pause broadcast.
  - **REQ-TRK-075.4.2** (*Auto-Pause State Transitions — Resume*): When speed exceeds the configured auto-pause speed threshold, TrackerService and AutoPauseManager SHALL transition state to `TRACKING` and emit the resume broadcast.
  - **REQ-TRK-075.5** (*Finalization and Summary Persistence*): Upon calling `endWorkout()`, TrackerService SHALL close out the active lap in `laps`, flush pending RR intervals synchronously to SQLite, compute terminal summary statistics (total distance, active time, total time, average speed, average/max heart rate, ascent), and commit `FINISHED = 1` in `workout_summaries`.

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
- **Rationale**: When an athlete stops a workout and starts a new session immediately while asynchronous finalization (`finalizationTask`) is still running on `mDbExecutor`, `TrackerService` SHALL NOT throw `RejectedExecutionException`, SHALL NOT corrupt the finishing session's state, and SHALL NOT allow the finishing session's teardown callback to prematurely terminate the new session (ATT-7746, amending `REQ-TRK-034.2` and `REQ-TRK-034.3`).
- **Description**:
  - **REQ-TRK-076.1.1** (*Deferred Executor Teardown strictly to onDestroy*): `TrackerService.handleActionStop()` SHALL cancel periodic sampling via `cancelTrackerHandle()` without invoking `mDbExecutor.shutdown()`, `mScheduler.shutdownNow()`, or `mRrFlushExecutor.shutdown()`.
  - **REQ-TRK-076.1.2** (*Deferred Executor Teardown strictly to onDestroy — Clause 2*): Complete executor shutdown SHALL be deferred strictly to `onDestroy()`.
  - **REQ-TRK-076.1.3** (*Deferred Executor Teardown strictly to onDestroy — Clause 3*): In `onDestroy()`, `mDbExecutor.shutdown()` and `mScheduler.shutdownNow()` SHALL be invoked across all exit paths, including when `mIsStopping == true`.
  - **REQ-TRK-076.2.1** (*Session-Isolated Snapshot Parameters*): In `handleActionStop()`, `TrackerService` SHALL capture immutable local references to the active session parameters (`workoutId`, `baseFileName`, `liveSession`) before submitting `finalizationTask` to `mDbExecutor`.
  - **REQ-TRK-076.2.2** (*Session-Isolated Snapshot Parameters — Clause 2*): These parameters SHALL be passed explicitly to `endWorkout(...)` and `finalizeLiveSession(...)` so that subsequent mutations to `TrackerService` instance fields by `onStartCommand(START_NORMAL)` cannot cross-contaminate or corrupt the finalizing session.
  - **REQ-TRK-076.3.1** (*Monotonic Session Generation Gating for Teardown*): `TrackerService` SHALL maintain a monotonic `mSessionGeneration` counter incremented upon each `START_NORMAL` dispatch.
  - **REQ-TRK-076.3.2** (*Monotonic Session Generation Gating for Teardown — Clause 2*): In `finalizationTask`'s `finally` block, `performStopSelf()`, `performStopForeground()`, `safeUnbindBanalService()`, and `releaseWakeLock()` SHALL execute ONLY if `mSessionGeneration == stoppingGeneration` and `mIsStopping == true`.
  - **REQ-TRK-076.3.3** (*Monotonic Session Generation Gating for Teardown — Clause 3*): If a new session has started, the previous session's teardown callbacks SHALL NOT terminate or unbind resources for the active session.
  - **REQ-TRK-076.4** (*Service State Re-initialization & Receiver Re-registration on Restart*): When `onStartCommand` receives `START_NORMAL` while `mIsStopping == true`, `TrackerService` SHALL reset `mIsStopping = false`, reset `mTrackingInterrupted = false`, re-register transient broadcast receivers (`mSearchingFinishedReceiver`, `mAltitudeCorrectionReceiver`, `mLapSummaryReceiver`, `mUserSelectedSportTypeChangedReceiver`), and ensure foreground service state and wakelock are actively maintained.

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

### REQ-TRK-077: Indoor GPS Suppression, External Speed Sensor Coupling & IMU Rest-Variance Stationary Pinning [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-TRK-077`
- **System Requirement(s)**: `SYSREQ-TRK-010`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `SpeedAndLocationDevice.java`, `SpeedAndLocationDevice_GPS.java`, `SpeedAndLocationDevice_GoogleFused.java`, `MySensorManager.java`, `TuningConfig.kt`, `SettingsDataStoreJavaHelper.kt`
- **Rationale**: While GNSS Doppler and spatial displacement pinning (REQ-TRK-048, REQ-TRK-056, REQ-TRK-074) suppress stationary jitter during outdoor riding at open sky, indoor trainer workouts and café/rest stops suffer from severe multipath coordinate jumps (> 1.5 * accuracy) that break stationary pinning, recording tangled spiderweb polylines and accumulating spurious GPS distance. The system SHALL support indoor GPS suppression, couple stationary pinning to connected external wheel/footpod sensors reporting 0.0 m/s, and gate unpinning on low-power accelerometer rest variance (ATT-47, refining REQ-TRK-048, REQ-TRK-056, and REQ-TRK-074).
- **Description**:
  - **REQ-TRK-077.1.1** (*Indoor Workout GPS Drift & Distance Suppression*): `SpeedAndLocationDevice` SHALL maintain a thread-safe `mIsIndoorMode` state (default `false`, exposed via `setIndoorMode(boolean)` and `isIndoorMode()`).
  - **REQ-TRK-077.1.2** (*Indoor Workout GPS Drift & Distance Suppression — Clause 2*): When `mIsIndoorMode == true`, upon receiving the first valid location fix, `SpeedAndLocationDevice` SHALL initialize `mStationaryAnchor = location` and `mIsStationaryPinned = true`.
  - **REQ-TRK-077.1.3** (*Indoor Workout GPS Drift & Distance Suppression — Clause 3*): While `mIsIndoorMode == true`, `SpeedAndLocationDevice` SHALL keep `mIsStationaryPinned = true` unconditionally by evaluating `shouldUnpin = false` regardless of coordinate displacement or GPS speed.
  - **REQ-TRK-077.1.4** (*Indoor Workout GPS Drift & Distance Suppression — Clause 4*): GPS distance increments SHALL be suppressed (`delta_distance = 0.0`), preventing distance creep in `mDistanceSensor` and `mLapDistanceSensor`.
  - **REQ-TRK-077.1.5** (*Indoor Workout GPS Drift & Distance Suppression — Clause 5*): GPS speed SHALL be clamped to `0.0 m/s` (`mSpeed = 0.0`), ensuring paired external sensors (smart trainer, speed sensor, footpod) retain uninterrupted priority for speed and distance in `MySensorManager`.
  - **REQ-TRK-077.1.6** (*Indoor Workout GPS Drift & Distance Suppression — Clause 6*): Published coordinates SHALL remain pinned to `mStationaryAnchor`, eliminating indoor spiderweb polylines.
  - **REQ-TRK-077.2.1** (*External Wheel / Footpod Zero-Speed Pinning Coupling*): In `SpeedAndLocationDevice.onNewLocation()`, before evaluating coordinate displacement unpinning, the device SHALL inspect connected speed sensors via `mMySensorManager` to detect physical standstill whenever an active external speed sensor (`BIKE_SPEED`, `BIKE_SPEED_AND_CADENCE`, `RUN_SPEED`, or `BIKE_POWER`) updated within the last $5000\text{ ms}$ reports velocity $\le \text{SPEED\_ZERO\_THRESHOLD}$ ($0.1\text{ m/s}$).
  - **REQ-TRK-077.2.2** (*External Wheel / Footpod Zero-Speed Pinning Coupling — Clause 2*): When external wheel/footpod standstill is established, `SpeedAndLocationDevice` SHALL block unpinning (`shouldUnpin = false`) and evaluate `isCandidateStationary = true`.
  - **REQ-TRK-077.2.3** (*External Wheel / Footpod Zero-Speed Pinning Coupling — Clause 3*): The device SHALL remain pinned to `mStationaryAnchor` even if GNSS multipath displacement exceeds `escapeRadius` ($> 1.5 \times \text{accuracy}$).
  - **REQ-TRK-077.2.4** (*External Wheel / Footpod Zero-Speed Pinning Coupling — Clause 4*): Distance creep SHALL be suppressed (`delta_distance = 0.0`).
  - **REQ-TRK-077.2.5** (*External Wheel / Footpod Zero-Speed Pinning Coupling — Clause 5*): As soon as the external sensor reports physical motion ($v > 0.1\text{ m/s}$) or updates become stale ($> 5000\text{ ms}$), external standstill locking SHALL disengage immediately.
  - **REQ-TRK-077.3.1** (*Low-Power Accelerometer Rest-Variance Gating*): When a hardware accelerometer (`Sensor.TYPE_ACCELEROMETER`) is available, `SpeedAndLocationDevice` SHALL monitor 3D acceleration samples $(a_x, a_y, a_z)$ at low power (`SensorManager.SENSOR_DELAY_UI`).
  - **REQ-TRK-077.3.2** (*Low-Power Accelerometer Rest-Variance Gating — Clause 2*): The device SHALL compute the Euclidean acceleration norm $||a|| = \sqrt{a_x^2 + a_y^2 + a_z^2}$ over a $1.5\text{--}2.0\text{ s}$ rolling window and classify the phone/bike as physically motionless whenever rolling variance $\sigma^2 = \frac{1}{N}\sum (||a||_i - \mu)^2 \le 0.05\text{ (m/s}^2)^2$.
  - **REQ-TRK-077.3.3** (*Low-Power Accelerometer Rest-Variance Gating — Clause 3*): While physical motionlessness is confirmed by the accelerometer rest floor, `SpeedAndLocationDevice` SHALL reinforce stationary pinning by blocking unpinning (`shouldUnpin = false`) on single-fix GNSS multipath spikes or noisy Doppler velocity.
  - **REQ-TRK-077.3.4** (*Low-Power Accelerometer Rest-Variance Gating — Clause 4*): As soon as physical motion variance resumes ($\sigma^2 > 0.05\text{ (m/s}^2)^2$), the rest gate SHALL release within $\le 1.0\text{ s}$, restoring standard dynamic escape bounds.
  - **REQ-TRK-077.4** (*Mock & Sensorless Fallback Invariance*): When no external wheel/footpod sensor is connected and hardware accelerometer is absent (e.g. mock GPS replay via `tools/replay_workout.py`, headless emulators, or standard outdoor GPS-only tracking): `SpeedAndLocationDevice` SHALL operate with neutral fallback, preserving 100% mathematical and behavioral equivalence with baseline `REQ-TRK-048`, `REQ-TRK-056`, and `REQ-TRK-074`.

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
  - **REQ-TRK-102.1.1** (*Central Finite-Value Gate & Auto-Pause Isolation*): `MySensor.newValue(T)` SHALL drop non-finite `Number` inputs (`Double`/`Float`/`Number` where `!Double.isFinite`) with a rate-limited, plain-JVM-safe warning (without altering `mValue`/`mLastUpdateTimestamp` or notifying listeners) while continuing to accept `null` (disconnect/clear semantics) and non-floating-point values.
  - **REQ-TRK-102.1.2** (*Central Finite-Value Gate & Auto-Pause Isolation — Clause 2*): `MyAccumulatorSensor` SHALL reject `null` and non-finite inputs at entry of `accumulate(N)`, `increment(N, boolean)`, `setInitialValue(N)`, `resetTo(N)`, and constructor `registeredInitial` seeding, verifying that `diff` and `nextValue` remain finite before updating `mLastAbsoluteValue`, `mValue`, or `mInitialValue`.
  - **REQ-TRK-102.1.3** (*Central Finite-Value Gate & Auto-Pause Isolation — Clause 3*): `ExponentialSmoothingFilter`, `AverageFilter`, `MaxValueFilter`, `TimedMovingAverageFilter`, and `NumberedMovingAverageFilter` SHALL reject non-finite `Number` samples in `newValue()` (and non-finite `delta` in `shiftValues()` and non-finite `value` in `MyFilter.reseed()` / `TimedMovingAverageFilter.reseed()` before clearing history).
  - **REQ-TRK-102.1.4** (*Central Finite-Value Gate & Auto-Pause Isolation — Clause 4*): `AverageFilter.newValue()` and `MaxValueFilter.newValue()` SHALL gate on `!TrainingApplication.isRecordingSuspended()` (covering auto-pause and manual pause).
  - **REQ-TRK-102.1.5** (*Central Finite-Value Gate & Auto-Pause Isolation — Clause 5*): `SpeedAndLocationDevice.applyFusedDistanceOverride()` SHALL evaluate `Double.isFinite(fusedDelta)` (replacing `Double.isNaN(fusedDelta)`) and sanitize non-finite `fallbackDelta` to `0.0`.
  - **REQ-TRK-102.2** (*Injectable Monotonic Clock in `TimedMovingAverageFilter`*): `TimedMovingAverageFilter` SHALL replace `System.currentTimeMillis()` across `newValue()`, `reseed()`, and `trimValues()` with an injectable monotonic millisecond clock (`constructor(..., clockMs: () -> Long = ClockDevice::getMonotonicTimeMs)`, exposed via `protected fun nowMs(): Long`), preserving Java-callable 3-arg constructor overloads and plain-JVM fallback (`SystemClock.elapsedRealtime()` -> `System.nanoTime() / 1_000_000L`), immune to backward/forward wall-clock jumps while preserving Rule 50 post-trim `null` return (`REQ-FIL-014.2`).
  - **REQ-TRK-102.3.1** (*`NumberedMovingAverageFilter` Size Clamping*): `NumberedMovingAverageFilter` SHALL clamp `mSize = size.coerceAtLeast(1)`, preventing `ArithmeticException` and `IndexOutOfBoundsException`.
  - **REQ-TRK-102.3.2** (*`FilterManager` Filter Constant Sanitization*): `FilterManager.instantiateFilter()` SHALL sanitize non-finite or `<= 0` `filterConstant` values to `>= 1` (`MOVING_AVERAGE_NUMBER`) or `>= 1L` (`MOVING_AVERAGE_TIME`).
  - **REQ-TRK-102.3.3** (*Immutable `FilterData` Key Normalization*): `FilterData` SHALL expose immutable `@JvmField val` fields (preserving Java-callable default constructor overloads and `deviceId`/`hashKey` ABI) and a pure `normalized(): FilterData` method.
  - **REQ-TRK-102.3.4** (*`FilterManager` Non-Mutating Normalization*): `FilterManager.createFilter()`, `getFilteredSensorData()`, `shiftFilter()`, and `reseedFilter()` SHALL normalize via `filterData.normalized()` without mutating caller-owned instances.
  - **REQ-TRK-102.4** (*Per-Sensor Serialized Listener Notification Ordering in `MyAccumulatorSensor`*): `MyAccumulatorSensor` SHALL serialize state mutation and listener dispatch per sensor across `accumulate()`, `increment()`, `reset()`, `setInitialValue()`, and `resetTo()` using a dedicated private `mNotificationLock` ordered strictly `mNotificationLock -> this` (releasing `this` before invoking `SensorListener.newValue()`), guaranteeing exact mutation-order delivery (zero stale pre-reset totals after reset), `Thread.holdsLock(this) == false` inside callbacks (`REQ-FIL-031.2`), and deadlock freedom under re-entrant reads.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `MySensor`, `MyAccumulatorSensor`, numeric filters, or `SpeedAndLocationDevice`, *When* `NaN`/`±Infinity` arrive (or `AverageFilter`/`MaxValueFilter` receive samples during `isAutoPaused() == true`), *Then* non-finite values are rejected without freezing accumulators or poisoning outputs, `MySensor.newValue(null)` still clears, `AverageFilter`/`MaxValueFilter` skip auto-paused samples, and `SpeedAndLocationDevice` falls back safely.
• *Given* `TimedMovingAverageFilter` with an injectable monotonic clock, *When* monotonic time advances across simulated wall-clock backward/forward jumps, *Then* trimming expires strictly samples older than `mSeconds * 1000L` without unbounded growth or premature blanking and works on plain JVM.
• *Given* `NumberedMovingAverageFilter` with `size <= 0` and a caller-owned non-filterable `FilterData` held as a map/set key, *When* created, updated, and queried in `FilterManager`, *Then* zero exceptions occur, caller `FilterData` remains unmutated, and lookups remain symmetric.
• *Given* concurrent `increment()`/`accumulate()` and `reset()`/`resetTo()`/`setInitialValue()` on `MyAccumulatorSensor`, *When* executed under contention, *Then* listener notifications arrive strictly in state-mutation order with `Thread.holdsLock(this) == false` and zero deadlocks.

**Invariants**: Preserves `MySensor.newValue(null)` disconnect clearing (`REQ-FIL-038`), `MyAccumulatorSensor` `mZeroValue = 1` (`REQ-STB-025.1`) and lock-free `this` during callbacks (`REQ-FIL-031.2`), Rule 50 post-trim `null` (`REQ-FIL-014.2`), `ExponentialSmoothingFilter` `alpha` `IllegalArgumentException` (`REQ-FIL-015.2`), `@JvmOverloads` ABI (`REQ-UI-2800.3`), `<= 1,500` LoC per file budget, `InterfaceSignatureDriftContractTest` pass, SWE.3 `docs/architecture/detailed_design/banal_service.md` parity (`REQ-PRO-114`), and `0` UI/string/DB changes (`Localization Parity: N/A - 0 string changes`).

---

## 5. Kinematic Altitude, Odometry & Dual-Wheel Sensor Fusion
*Virtual fused odometry and altitude/slope devices, post-workout ERTS zero-phase smoothing, and dual-wheel circumference / iTPMS puncture detection.*

### REQ-SEN-028: Pairable Virtual Sensor Odometry Fused (Odometrie-Fusion) with Priority Routing, Virtual Manufacturer Attribution, and Input Source Guards [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SEN-028`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-003`, `SYSREQ-TRK-010`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `DeviceType.java`, `SpeedAndLocationDevice_ATTFused.kt`, `DeviceManager.java`, `MySensorManager.java`, `DevicesDatabaseManager.java`, `DevicesDatabaseMigrationV16Helper.kt`, `Manufacturer.java`, `DeviceData.kt`, `DatabaseSchemaRegistry.kt`, `SensorType.java`, `TrackerService.java`, `EditDeviceDialog.kt`, `strings_devices.xml`
- **Rationale**: Expose the 5-state unicycle odometry fusion engine (ATT-131) as an activatable/pairable virtual Smartphone device with MySensorManager priority routing, 1-Hz world yaw-rate persistence in WorkoutSamples.db for post-workout ERTS replay (ATT-7750), clean non-`'ATT'` sensor list titles & `'a Training Tracker'`/`'Google'` manufacturer attribution (ATT-8111), and guarded UI source configuration in EditDeviceDialog.kt (ATT-7751, extending REQ-TRK-024 and REQ-FIL-007..010).
- **Description**:
  - **REQ-SEN-028.1.1** (*Pairable Smartphone Virtual Device, Clean Titles, Manufacturer Attribution & Schema Migration*): `DeviceType.SPEED_AND_LOCATION_ATT_FUSED` SHALL be declared under `Protocol.SMARTPHONE`, providing `LATITUDE`, `LONGITUDE`, `SPEED_mps`, `PACE_spm`, `DISTANCE_m`, `DISTANCE_m_LAP`, `LINE_DISTANCE_m`, `BEARING`, and `ACCURACY`.
  - **REQ-SEN-028.1.2** (*Pairable Smartphone Virtual Device, Clean Titles, Manufacturer Attribution & Schema Migration — Clause 2*): `DevicesDbHelper.DB_VERSION` SHALL insert `SPEED_AND_LOCATION_ATT_FUSED` (`PAIRED = 0`) on v11 migration / fresh install, and at `DB_VERSION = 16` (`DevicesDatabaseMigrationV16Helper`) idempotently remove legacy `"ATT "` prefixes from default `SPEED_AND_LOCATION_ATT_FUSED` names across all 9 locales while preserving custom user renames (`ATT-8111`).
  - **REQ-SEN-028.1.3** (*Pairable Smartphone Virtual Device, Clean Titles, Manufacturer Attribution & Schema Migration — Clause 3*): `Manufacturer.getSmartphoneManufacturer` and `DeviceData.formatDeviceManufacturer` SHALL attribute virtual fused/derived smartphone sensors (`SPEED_AND_LOCATION_ATT_FUSED`, `ALTITUDE_AND_SLOPE_ATT_FUSED`, `ALTITUDE_FROM_POSITION`) to `"a Training Tracker"` (preserving lowercase `'a'`) and `SPEED_AND_LOCATION_GOOGLE_FUSED` to `"Google"`, while retaining `Build.BRAND` for physical phone hardware sensors (`SPEED_AND_LOCATION_GPS`, `ALTITUDE_FROM_PRESSURE`).
  - **REQ-SEN-028.1.4** (*Pairable Smartphone Virtual Device, Clean Titles, Manufacturer Attribution & Schema Migration — Clause 4*): Display name strings `devices_location_ATT_fused` SHALL be localized without any `'ATT '` prefix across all 9 supported languages ("Odometrie-Fusion" / "Odometry Fused").
  - **REQ-SEN-028.2.1** (*MySensorManager Priority Hierarchy Integration*): In `MySensorManager.java`, `SPEED_AND_LOCATION_ATT_FUSED` SHALL be placed at index 0 of `LOCATION_PRIORITY` (ahead of `SPEED_AND_LOCATION_GOOGLE_FUSED` and `SPEED_AND_LOCATION_GPS`).
  - **REQ-SEN-028.2.2** (*MySensorManager Priority Hierarchy Integration — Clause 2*): `SPEED_AND_LOCATION_ATT_FUSED` SHALL be integrated at index 0 of `SPEED_PRIORITY` when active and paired, ensuring fused speed and distance incorporating calibrated wheel revolutions take precedence over raw speed, and cleanly falling back to standard hardware/GNSS priority when unpaired.
  - **REQ-SEN-028.3.1** (*Device Driver Lifecycle & 1-Hz Yaw-Rate Persistence*): `SpeedAndLocationDevice_ATTFused` SHALL extend `SpeedAndLocationDevice`, driving `UnicycleOdometryEkf`, `QuaternionGyroProjector`, and `WheelCircumferenceCalibrator`.
  - **REQ-SEN-028.3.2** (*Device Driver Lifecycle & 1-Hz Yaw-Rate Persistence — Clause 2*): `DeviceManager` SHALL instantiate and manage `mSpeedAndLocationDevice_ATTFused` upon pairing activation and shut it down upon unpairing.
  - **REQ-SEN-028.3.3** (*Device Driver Lifecycle & 1-Hz Yaw-Rate Persistence — Clause 3*): `SensorType.WORLD_YAW_RATE_radps` SHALL be declared in `SensorType.java` (`SensorCategory.SYSTEM_ENVIRONMENT_AND_DIAGNOSTICS`).
  - **REQ-SEN-028.3.4** (*Device Driver Lifecycle & 1-Hz Yaw-Rate Persistence — Clause 4*): While `SPEED_AND_LOCATION_ATT_FUSED` is active with Gyro turn support enabled, the pipeline SHALL emit 1-Hz world yaw-rate $\omega_{ENU,z}$ and persist it via `TrackerService` into `WorkoutSamples.db` for post-workout ERTS replay (`ATT-7750`).
  - **REQ-SEN-028.4.1** (*EditDeviceDialog Educational Card & Paired-Source Guards*): In `EditDeviceDialog.kt`, opening configuration for `SPEED_AND_LOCATION_ATT_FUSED` SHALL display an educational "How It Works" card detailing multi-sensor fusion benefits and trade-offs.
  - **REQ-SEN-028.4.2** (*EditDeviceDialog Educational Card & Paired-Source Guards — Clause 2*): The dialog SHALL provide 4 configuration toggles with pairing and hardware availability guards: *Location Source (GNSS)* (default true; disabled with localized hint if neither GPS nor Google Fused is paired), *External Wheel/Footpod Sensors* (default true; disabled with localized hint if no external speed sensor is paired), *3D Gyro Turn Support* (default true; disabled with localized hint if hardware gyroscope / game rotation vector sensors are unavailable), and *Auto Wheel Circumference Calibration ($C_{wheel}$)* (default false; disabled with localized hint if no external wheel sensor is paired).
  - **REQ-SEN-028.4.3** (*EditDeviceDialog Educational Card & Paired-Source Guards — Clause 3*): The UI layout SHALL satisfy Rule 84 visual inspection with zero text clipping or ellipsizing across German and English.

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

### REQ-SEN-029: Front/Rear Wheel Speed Sensor Mounting Position Tracking, Selection Dialog & Dual-Sensor Guidance [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SEN-029`, `TST-SEN-031`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-003`, `SYSREQ-TRK-010`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `EquipmentDbHelper.java`, `WheelPosition.java`, `EquipmentRepository.kt`, `EquipmentViewModel.kt`, `EquipmentSensorMatrixScreen.kt`, `EditDeviceDialog.kt`, `strings_equipment.xml`, `docs/guide/`
- **Rationale**: Track FRONT vs. REAR wheel sensor mounting positions in SQLite and Compose UI to enable dual-wheel odometry fusion (ATT-131 / ATT-7751), per-wheel circumference history, and dual-wheel iTPMS slow-puncture detection (ATT-7753), while providing clear contextual guidance explaining the physical benefits of 1 vs. 2 wheel speed sensors alongside smartphone GPS (ATT-7752, extending REQ-UI-256 and REQ-DAT-031).
- **Description**:
  - **REQ-SEN-029.1.1** (*SQLite Schema Extension & Migration*): The system SHALL declare enum `WheelPosition` with values `FRONT`, `REAR`, `UNSPECIFIED`.
  - **REQ-SEN-029.1.2** (*SQLite Schema Extension & Migration — Clause 2*): In `EquipmentDbHelper.java`, `DB_VERSION` SHALL be incremented to `4`.
  - **REQ-SEN-029.1.3** (*SQLite Schema Extension & Migration — Clause 3*): On upgrade (`oldVersion < 4`), `onUpgrade` SHALL execute non-destructive migration: `ALTER TABLE Links ADD COLUMN wheel_position TEXT DEFAULT 'UNSPECIFIED'`.
  - **REQ-SEN-029.1.4** (*SQLite Schema Extension & Migration — Clause 4*): In fresh installations, `CREATE_LINKS_TABLE` SHALL include `wheel_position text default 'UNSPECIFIED'`.
  - **REQ-SEN-029.1.5** (*SQLite Schema Extension & Migration — Clause 5*): Existing links SHALL preserve 100% data integrity with `wheel_position = 'UNSPECIFIED'`.
  - **REQ-SEN-029.1.6** (*SQLite Schema Extension & Migration — Clause 6*): `EquipmentDbHelper` SHALL expose `getDeviceWheelPositionsForEquipment(equipmentId)`, `getWheelPosition(equipmentId, deviceId)`, and `setDeviceLink(equipmentId, deviceId, isLinked, wheelPosition)`.
  - **REQ-SEN-029.2.1** (*EquipmentRepository & ViewModel Synchronization with Bike Guardrail*): `EquipmentItem` SHALL encapsulate `linkedDeviceWheelPositions: Map<Long, WheelPosition>`.
  - **REQ-SEN-029.2.2** (*EquipmentRepository & ViewModel Synchronization with Bike Guardrail — Clause 2*): `EquipmentRepository` and `EquipmentViewModel` SHALL support updating wheel mounting positions and dispatching reactive notifications via `equipmentLinksChanged`.
  - **REQ-SEN-029.2.3** (*EquipmentRepository & ViewModel Synchronization with Bike Guardrail — Clause 3*): *Guardrail per bike*: When a bike already links a speed sensor with position `FRONT` and the user assigns `FRONT` to a second sensor on that bike, the system SHALL offer a clean swap or reassign the existing sensor to `REAR`/`UNSPECIFIED` so two sensors on the same bike are never accidentally both marked `FRONT` (and similarly for `REAR`).
  - **REQ-SEN-029.3.1** (*Interactive Wheel Position Selection Dialog & Badge Rendering*): In `EquipmentSensorMatrixScreen.kt`, tapping a wheel speed sensor (`BIKE_SPEED`, `BIKE_SPEED_AND_CADENCE`) cell SHALL display a compact Material 3 dialog prompting for mounting position: *Vorderrad (Front)*, *Hinterrad (Rear)*, or *Trennen (Unlink)* if already linked (refined by `REQ-SEN-032`).
  - **REQ-SEN-029.3.2** (*Interactive Wheel Position Selection Dialog & Badge Rendering — Clause 2*): Tapping a non-wheel sensor (HRM, Cadence, Power, Radar) SHALL retain standard 1-tap checkbox toggling.
  - **REQ-SEN-029.3.3** (*Interactive Wheel Position Selection Dialog & Badge Rendering — Clause 3*): Linked wheel speed sensor cells SHALL display a localized short badge (e.g. `V` / `H` in German, `F` / `R` in English) alongside the checkmark within `SENSOR_COLUMN_WIDTH` (88 dp) without text clipping (`Rule 84`).
  - **REQ-SEN-029.4.1** (*In-App Guidance Card & Living User Documentation*): `EquipmentSensorMatrixScreen.kt` and `EditDeviceDialog.kt` (for `BIKE_SPEED` and `SPEED_AND_LOCATION_ATT_FUSED`) SHALL provide a localized info card or dialog explaining the physical advantages of 1 vs. 2 wheel sensors: *1 Wheel Sensor + GPS* (instant speed responsiveness without GNSS filter lag, exact distance under canopy, mountain hairpins, and tunnels, sharper live slope %, and tire pressure baseline tracking) and *2 Wheel Sensors (Front + Rear) + GPS* (independent front/rear tire circumference history, GPS-free ABS-style dual-wheel slow-puncture detection within 150–250 m identifying front vs. rear pressure loss, and triple-redundant multi-sensor fusion).
  - **REQ-SEN-029.4.2** (*In-App Guidance Card & Living User Documentation — Clause 2*): `docs/guide/en/03-equipment-sensor-matrix.md` and `docs/guide/de/03-equipment-sensor-matrix.md` SHALL detail Section 3.3 ("Why 1 or 2 Wheel Sensors Alongside GPS?").
  - **REQ-SEN-029.4.3** (*In-App Guidance Card & Living User Documentation — Clause 3*): All user-facing UI strings SHALL be translated with 100% parity across all 9 supported locales.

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
- **Rationale**: Provide automotive ABS-style GPS-free dual-wheel slow-puncture detection within 150–250 m by tracking the revolution ratio $\rho_k = \frac{\Delta N_{rear,k}}{\Delta N_{front,k}} = \frac{C_{front}}{C_{rear}}$ with yaw-rate gating ($|\omega_{ENU,z}| < 5^\circ/\text{s}$), identifying whether the front or rear tire is deflating without requiring GPS signal, and persist post-workout circumference estimates into `Equipment.db` table `WheelCircumferenceHistory` to render longitudinal Front vs. Rear tire pressure/wear time-series charts per bike with pumped baseline reset (ATT-7753, extending REQ-TRK-050 and REQ-SEN-029).
- **Description**:
  - **REQ-SEN-030.1.1** (*GPS-Free Dual-Wheel Ratio CUSUM Detector*): When a bike has active `FRONT` and `REAR` wheel speed sensors, `DualWheelTpmsEstimator` SHALL monitor $\rho_k = \frac{\Delta N_{rear,k}}{\Delta N_{front,k}}$.
  - **REQ-SEN-030.1.2** (*GPS-Free Dual-Wheel Ratio CUSUM Detector — Clause 2*): Updates SHALL be gated on low yaw-rate ($|\omega_{ENU,z}| < 0.087\text{ rad/s} \approx 5^\circ/\text{s}$ or straight bearing rate $< 5^\circ/\text{s}$) and minimum forward speed ($v \ge 3.0\text{ m/s}$).
  - **REQ-SEN-030.1.3** (*GPS-Free Dual-Wheel Ratio CUSUM Detector — Clause 3*): The detector SHALL lock the baseline ratio $\rho_{start}$ after $300\text{ m}$ of qualified straight riding.
  - **REQ-SEN-030.1.4** (*GPS-Free Dual-Wheel Ratio CUSUM Detector — Clause 4*): A sliding-window CUSUM detector over 150–250 m SHALL compute deviation $\delta = \frac{\rho_k - \rho_{start}}{\rho_{start}}$.
  - **REQ-SEN-030.1.5** (*GPS-Free Dual-Wheel Ratio CUSUM Detector — Clause 5*): When $\delta \ge +0.008$ ($+0.8\%$), the system SHALL trigger a `CRITICAL` alert: *"Druckverlust am Hinterrad!"* (*Rear Wheel Pressure Loss!*).
  - **REQ-SEN-030.1.6** (*GPS-Free Dual-Wheel Ratio CUSUM Detector — Clause 6*): When $\delta \le -0.008$ ($-0.8\%$), the system SHALL trigger a `CRITICAL` alert: *"Druckverlust am Vorderrad!"* (*Front Wheel Pressure Loss!*).
  - **REQ-SEN-030.1.7** (*GPS-Free Dual-Wheel Ratio CUSUM Detector — Clause 7*): Sharp turns and hairpins ($|\omega_{ENU,z}| \ge 5^\circ/\text{s}$) SHALL be discarded with zero false alarms.
  - **REQ-SEN-030.2.1** (*Concurrent Multi-Sensor Telemetry Routing*): `BANALServiceRepository.kt` SHALL maintain an estimator instance per active wheel speed sensor (`Map<Long, IndirectTpmsEstimator>`).
  - **REQ-SEN-030.2.2** (*Concurrent Multi-Sensor Telemetry Routing — Clause 2*): Each active wheel speed sensor SHALL be evaluated against GNSS to monitor multi-day pressure loss relative to pumped baseline (`baselineCircumferenceMeters`), alerting if both tires deflated equally in storage.
  - **REQ-SEN-030.3.1** (*Longitudinal Wheel Circumference History Persistence*): `EquipmentDbHelper.java` (`DB_VERSION = 5`) SHALL declare table `WheelCircumferenceHistory` (`_id`, `workout_id`, `timestamp_ms`, `equipment_id`, `device_id`, `wheel_position`, `circumference_mm`, `std_error_mm`, `gated_distance_m`, `is_baseline`).
  - **REQ-SEN-030.3.2** (*Longitudinal Wheel Circumference History Persistence — Clause 2*): Upon workout finalization, converged circumference estimates from active wheel sensors SHALL be persisted into `WheelCircumferenceHistory`.
  - **REQ-SEN-030.3.3** (*Longitudinal Wheel Circumference History Persistence — Clause 3*): `EquipmentRepository` and `EquipmentViewModel` SHALL expose `getCircumferenceHistory(equipmentId)` and `setPumpedBaseline(equipmentId, deviceId)`.
  - **REQ-SEN-030.4.1** (*Bike Equipment UI Circumference History Chart*): In Bike Equipment details (and embedded wheel-sensor details), `WheelCircumferenceHistoryChart` SHALL render Front, Rear, and optional Unspecified circumference curves over a **shared chronological X-axis domain `[minTimestampMs, maxTimestampMs]`** mapping each point proportionally to `record.timestampMs` (centering cleanly at `w / 2f` with zero `NaN` when `minTimestampMs == maxTimestampMs`, `ATT-10036`).
  - **REQ-SEN-030.4.2** (*Bike Equipment UI Circumference History Chart — Clause 2*): The chart SHALL render clean, unique `mm` Y-axis tick labels alongside horizontal grid lines without clipping plotted strokes/dots, and localized short X-axis date ticks (start/end, plus centered mid tick when horizontal space allows; collapsing to a single centered date label when all records share one timestamp or calendar day, `ATT-10036`).
  - **REQ-SEN-030.4.3** (*Bike Equipment UI Circumference History Chart — Clause 3*): The UI SHALL offer a *"Reifen gerade aufgepumpt (Baseline setzen)"* button to reset the pumped baseline for the selected bike/wheel and preserve the empty-state card when `historyRecords` is empty.
  - **REQ-SEN-030.4.4** (*Bike Equipment UI Circumference History Chart — Clause 4*): Layout SHALL comply with `Rule 8.5` visual inspection with zero text clipping or overlap across Light, Dark, and AMOLED themes, `360 dp` compact viewports, `1.3x` font scaling, and all 9 languages.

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

### REQ-FIL-016: Kinematic Terrain-Slope Altitude Fusion Engine & Pairable Fused (Höhe und Steigung) Virtual Device [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-016`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-008`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `KinematicAltitudeSlopeEkf.kt`, `AltitudeAndSlopeDevice_ATTFused.kt`, `BarometricAltitudeFilter.kt`, `DeviceType.java`, `DeviceManager.java`, `MySensorManager.java`, `DevicesDatabaseManager.java`, `DevicesDatabaseMigrationV16Helper.kt`, `Manufacturer.java`, `DeviceData.kt`, `EditDeviceDialog.kt`, `strings_devices.xml`
- **Rationale**: Provide a coupled kinematic altitude and slope estimation engine ($dh = g \cdot ds$) with observability-aware 2-State $[h_k, g_k]^T$ and 3-State $[h_k, g_k, b_{baro,k}]^T$ filtering, standstill altitude clamping, clean non-`'ATT'` title & `'a Training Tracker'` manufacturer attribution (`ATT-8111`), and paired-source UI configuration guards, exposed as pairable virtual sensor Fused (Höhe und Steigung) (ATT-6279, extending REQ-FIL-012, REQ-SEN-025, and REQ-SEN-026).
- **Description**:
  - **REQ-FIL-016.1.1** (*Kinematic Terrain-Slope EKF & Observability Modes*): The system SHALL maintain state elevation $h$ (meters) and terrain slope grade $g$ (dimensionless, $\frac{dh}{ds}$) coupled to horizontal ground displacement $\Delta s_k = v_k \cdot \Delta t_k$ via $h_k = h_{k-1} + g_{k-1} \cdot \Delta s_k$.
  - **REQ-FIL-016.1.2** (*Kinematic Terrain-Slope EKF & Observability Modes — Clause 2*): When unanchored (Barometer + Speed only), the filter SHALL operate in *2-State mode $[h_k, g_k]^T$*, updating elevation via barometric measurements $z_{baro,k} = h_k$.
  - **REQ-FIL-016.1.3** (*Kinematic Terrain-Slope EKF & Observability Modes — Clause 3*): When anchored (DEM via `ALTITUDE_FROM_POSITION` or GPS altitude paired & enabled), the filter SHALL operate in *3-State mode $[h_k, g_k, b_{baro,k}]^T$*, where $z_{baro,k} = h_k + b_{baro,k}$ and $z_{ref,k} = h_k$, making barometric thermal and synoptic weather drift continuously observable and smoothly decoupling elevation from 1m DEM discrete grid staircase artifacts.
  - **REQ-FIL-016.2.1** (*Standstill Clamping & Double-EMA Prevention*): When horizontal speed $v = 0$ ($\Delta s_k = 0$), the EKF SHALL set slope process noise to zero ($Q_g = 0$) and clamp ground altitude ($dh = 0$), preventing stationary barometric weather/temperature drift from accumulating false climbing meters or oscillating slope.
  - **REQ-FIL-016.2.2** (*Standstill Clamping & Double-EMA Prevention — Clause 2*): In 3-State mode, standstill barometric drift SHALL update barometric bias $b_{baro,k}$ directly.
  - **REQ-FIL-016.2.3** (*Standstill Clamping & Double-EMA Prevention — Clause 3*): `BarometricAltitudeFilter.kt` SHALL expose `filterSlewOnly(rawAltitude, timestampMs)` (or equivalent) providing median-filtered and slew-rate clamped raw elevation.
  - **REQ-FIL-016.2.4** (*Standstill Clamping & Double-EMA Prevention — Clause 4*): `AltitudeAndSlopeDevice_ATTFused` SHALL ingest `filterSlewOnly(...)` output to prevent cascaded double-EMA phase lag.
  - **REQ-FIL-016.3.1** (*Pairable Virtual Device, Clean Titles, Manufacturer Attribution & Devices.db Schema Migration*): `DeviceType.ALTITUDE_AND_SLOPE_ATT_FUSED` SHALL be declared under `Protocol.SMARTPHONE`, providing `ALTITUDE`, `SLOPE`, `VERTICAL_SPEED`, `ASCENT`, and `DESCENT`.
  - **REQ-FIL-016.3.2** (*Pairable Virtual Device, Clean Titles, Manufacturer Attribution & Devices.db Schema Migration — Clause 2*): `DevicesDbHelper` SHALL insert `ALTITUDE_AND_SLOPE_ATT_FUSED` with default `PAIRED = 0` on v12 migration / fresh install, and at `DB_VERSION = 16` (`DevicesDatabaseMigrationV16Helper`) idempotently remove legacy `"ATT "` prefixes from default titles while preserving custom user renames and assigning manufacturer `"a Training Tracker"` (`ATT-8111`).
  - **REQ-FIL-016.3.3** (*Pairable Virtual Device, Clean Titles, Manufacturer Attribution & Devices.db Schema Migration — Clause 3*): Display name strings `devices_altitude_slope_ATT_fused` SHALL be localized without any `'ATT '` prefix across all 9 supported languages ("Fused (Höhe und Steigung)" / "Fused (Altitude & Slope)").
  - **REQ-FIL-016.4.1** (*MySensorManager Priority Hierarchy Integration*): When paired, `ALTITUDE_AND_SLOPE_ATT_FUSED` SHALL be placed at index 0 of `ALTITUDE_PRIORITY` (ahead of `ALTITUDE_FROM_POSITION` and `ALTITUDE_FROM_PRESSURE`).
  - **REQ-FIL-016.4.2** (*MySensorManager Priority Hierarchy Integration — Clause 2*): Dedicated priority arrays SHALL be established in `MySensorManager.java` for `SLOPE`, `VERTICAL_SPEED`, `ASCENT`, and `DESCENT` prioritizing `ALTITUDE_AND_SLOPE_ATT_FUSED` at index 0 over `VERTICAL_SPEED_AND_SLOPE`.
  - **REQ-FIL-016.4.3** (*MySensorManager Priority Hierarchy Integration — Clause 3*): Deactivating `ALTITUDE_AND_SLOPE_ATT_FUSED` SHALL cleanly fall back to `VerticalSpeedAndSlopeDevice` and standard altitude priority.
  - **REQ-FIL-016.5.1** (*EditDeviceDialog Educational Card & Source Guards*): In `EditDeviceDialog.kt`, opening configuration for `ALTITUDE_AND_SLOPE_ATT_FUSED` SHALL display an educational "How It Works" card detailing kinematic slope coupling, thermal drift decoupling, and battery considerations.
  - **REQ-FIL-016.5.2** (*EditDeviceDialog Educational Card & Source Guards — Clause 2*): The dialog SHALL provide 4 configuration toggles with pairing and hardware availability guards: *Höhe aus Luftdruck (Barometer)* (default true; disabled with localized hint if `ALTITUDE_FROM_PRESSURE` is not paired or pressure hardware is absent), *Topografische Höhe (DEM)* (default false, opt-in; disabled with localized hint if `ALTITUDE_FROM_POSITION` is not paired), *GPS-Höhe (Langzeit-Driftkorrektur)* (default false; disabled with localized hint if no location provider is paired), and *Geschwindigkeits-Kopplung (Stillstands-Fix & dh = g * ds)* (default true; uses active speed/distance sensor).
  - **REQ-FIL-016.5.3** (*EditDeviceDialog Educational Card & Source Guards — Clause 3*): The UI layout SHALL satisfy Rule 84 visual inspection with zero text clipping or ellipsizing across German and English.
  - **REQ-FIL-016.6.1** (*Strict Barometric Column Scope (consolidated from `REQ-FIL-018`)*): `WorkoutSamplesDatabaseManager.applyAltitudeDriftCorrection()` SHALL mutate exclusively barometric pressure altitude column(s) (`DeviceType.ALTITUDE_FROM_PRESSURE` names resolved from `DevicesDatabaseManager`, current `R.string.devices_altitude_from_pressure`, known 9-locale defaults, and legacy `ATT-5073` names) and canonical `ALTITUDE`.
  - **REQ-FIL-016.6.2** (*Strict Barometric Column Scope (consolidated from `REQ-FIL-018`) — Clause 2*): `WorkoutSamplesDatabaseManager.applyAltitudeDriftCorrection()` SHALL NEVER mutate `ALTITUDE (GPS)`, `ALTITUDE (Google Fused)`, `ALTITUDE (Topografische Höhe (DEM))`, `ALTITUDE (ATT Fused ...)`, or any other non-barometric `ALTITUDE (*)` / `ALTITUDE_*` column.
  - **REQ-FIL-016.6.3** (*Strict Barometric Column Scope (consolidated from `REQ-FIL-018`) — Clause 3*): Canonical `ALTITUDE` SHALL ONLY be shifted on rows where barometric pressure was the active canonical source (`baroCol IS NOT NULL AND ABS(ALTITUDE - baroCol) < 0.01`), evaluated atomically prior to shifting `baroCol`.
  - **REQ-FIL-016.7.1** (*Process-Epoch Lower Bound & Upper-Bound Case A Guard (consolidated from `REQ-FIL-018`)*): `TrackerService` SHALL record `mSessionEpochStartTimeMs` on `START_NORMAL`, `RESUME_SERVICE_RECREATION`, and process-recreation resumes (`mLiveSession == null`) and propagate it through `WorkoutRepository`, `WorkoutSamplesDatabaseManager`, and `LiveWorkoutSession`.
  - **REQ-FIL-016.7.2** (*Process-Epoch Lower Bound & Upper-Bound Case A Guard (consolidated from `REQ-FIL-018`) — Clause 2*): When Case A executes (`t0Ms <= 0 || t1Ms <= t0Ms`), `WorkoutSamplesDatabaseManager` SHALL restrict updates to `TIME >= floor(sessionEpochStartTimeMs / 1000)` (when `sessionEpochStartTimeMs > 0`) and `TIME <= t1Ms / 1000.0` (when `t1Ms > 0`), leaving pre-crash calibrated rows and post-calibration rows untouched.
  - **REQ-FIL-016.7.3** (*Process-Epoch Lower Bound & Upper-Bound Case A Guard (consolidated from `REQ-FIL-018`) — Clause 3*): `LiveWorkoutSession.rehydrateStreams()` SHALL align `sampledAltitudeTimestamps` (`0L` sentinels for pre-resume entries) and preserve pre-epoch `RunningStats` and `sampledAltitudes` across Case A post-crash calibration.
  - **REQ-FIL-016.7.4** (*Process-Epoch Lower Bound & Upper-Bound Case A Guard (consolidated from `REQ-FIL-018`) — Clause 4*): `TrackerService.mAltitudeCorrectionReceiver` SHALL only update `LiveWorkoutSession` and `WorkoutSummariesDatabaseManager` canonical altitude summary/streams when `DeviceType.ALTITUDE_FROM_PRESSURE` is the active canonical `ALTITUDE` source.
  - **REQ-FIL-016.8** (*Dimensionally Consistent Case B Average Altitude (consolidated from `REQ-FIL-018`)*): In `LiveWorkoutSession.applyRetroactiveAltitudeCorrection()` Case B (`t0Ms > 0 && t1Ms > t0Ms`), `altStats.sum` SHALL remain dimensionally consistent with 1-Hz `altStats.count` by adding `meanAppliedCorrection * altStats.count` rather than overwriting `altStats.sum` with the sum over 20-second `sampledAltitudes`.
  - **REQ-FIL-016.9.1** (*Reference Altitude Precedence & Geoid MSL Normalization (consolidated from `REQ-FIL-020`)*): In `AltitudeAndSlopeDevice_ATTFused`, when fresh orthometric MSL elevation from `AltitudeFromPositionDevice` (DEM) is available, it SHALL take strict precedence over GPS elevation as the absolute reference anchor for the Kalman filter.
  - **REQ-FIL-016.9.2** (*Reference Altitude Precedence & Geoid MSL Normalization (consolidated from `REQ-FIL-020`) — Clause 2*): When GPS elevation is utilized as reference anchor (e.g. DEM unavailable or stale), `AltitudeAndSlopeDevice_ATTFused` SHALL normalize ellipsoidal WGS84 altitude to orthometric Mean Sea Level (MSL) altitude via `LocationCompat.getMslAltitudeMeters(location)` when `LocationCompat.hasMslAltitude(location)` is true, preventing datum step-shifts.
  - **REQ-FIL-016.10.1** (*Anchor-Based Elevation Hysteresis Deadband (consolidated from `REQ-FIL-020`)*): `publishAltitudeAndMetrics()` SHALL NOT accumulate raw single-step delta differences at 5 Hz directly into ascent/descent accumulators.
  - **REQ-FIL-016.10.2** (*Anchor-Based Elevation Hysteresis Deadband (consolidated from `REQ-FIL-020`) — Clause 2*): `publishAltitudeAndMetrics()` SHALL implement an anchor-based elevation hysteresis deadband ($1.5\text{ m} \le \text{threshold} \le 2.0\text{ m}$, default $2.0\text{ m}$) that accumulates ascent only when smoothed altitude rises $\ge \text{threshold}$ above the lowest anchor.
  - **REQ-FIL-016.10.3** (*Anchor-Based Elevation Hysteresis Deadband (consolidated from `REQ-FIL-020`) — Clause 3*): `publishAltitudeAndMetrics()` SHALL accumulate descent only when smoothed altitude drops $\ge \text{threshold}$ below the highest anchor, rejecting barometric micro-ripples and sensor noise.
  - **REQ-FIL-016.11.1** (*Locale-Invariant Technical DB Identifier (consolidated from `REQ-FIL-020`)*): `AltitudeAndSlopeDevice_ATTFused.getName()` SHALL return the canonical, locale-invariant technical identifier `att_fused_altitude_slope` for SQLite column and device table persistence.
  - **REQ-FIL-016.11.2** (*Locale-Invariant Technical DB Identifier (consolidated from `REQ-FIL-020`) — Clause 2*): User-facing UI screens, dialogs, and settings SHALL continue to display the localized name via `DevicesDatabaseManager` and resource string `R.string.devices_altitude_slope_ATT_fused` across all 9 supported locales.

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
- **Rationale**: Provide a non-causal bidirectional Extended Rauch-Tung-Striebel (ERTS/RTS) smoother for 2D track odometry and 3D elevation profiles reusing ATT-131 and ATT-6279 kinematic models, strictly preserving raw device columns in `WorkoutSamples.db` while updating canonical columns and `WorkoutSummaries.db` streams, guarded by an expert settings opt-in toggle (ATT-7750, extending `REQ-FIL-007`, `REQ-FIL-008`, `REQ-FIL-009`, `REQ-FIL-010`, and `REQ-FIL-016`).
- **Description**:
  - **REQ-FIL-017.1.1** (*2D Trajectory & Speed Extended RTS Pass*): The system SHALL execute a forward EKF replay using the 5-state unicycle odometry model $[E, N, v, \psi, b_{\omega_z}]^T$, recording prior states $x_{k|k-1}$, prior covariances $P_{k|k-1}$, state-transition Jacobians $F_{k-1}$, posterior states $x_{k|k}$, and posterior covariances $P_{k|k}$ across discrete 1-Hz sample points $k = 0 \dots N$.
  - **REQ-FIL-017.1.2** (*2D Trajectory & Speed Extended RTS Pass — Clause 2*): The backward recursion SHALL execute: $$C_k = P_{k|k} F_k^T (P_{k+1|k})^{-1}$$ $$x_{k|N} = x_{k|k} + C_k \left(x_{k+1|N} - x_{k+1|k}\right)$$ $$P_{k|N} = P_{k|k} + C_k \left(P_{k+1|N} - P_{k+1|k}\right) C_k^T$$ for $k = N-1 \dots 0$, normalizing angular heading differences $\psi_{k+1|N} - \psi_{k+1|k}$ to $[-\pi, \pi)$ via `normalizeAngle`.
  - **REQ-FIL-017.1.3** (*2D Trajectory & Speed Extended RTS Pass — Clause 3*): Backward smoothing SHALL propagate post-outage GNSS position and Doppler speed fixes backward through outages (e.g. 45s curved tunnel or canopy dropout) to eliminate trajectory steps and speed dropouts without rounding genuine sharp turns or hairpins.
  - **REQ-FIL-017.1.4** (*2D Trajectory & Speed Extended RTS Pass — Clause 4*): The 5x5 matrix inversion $(P_{k+1|k})^{-1}$ and recursion across 14,400 samples (4-hour workout) SHALL execute in $< 100\text{ ms}$ with zero external matrix libraries.
  - **REQ-FIL-017.2.1** (*Kinematic Altitude & Slope Extended RTS Pass*): The system SHALL execute a forward-backward RTS pass over vertical elevation and terrain slope using the exact kinematic model $[h_k, g_k, b_{baro,k}]^T$ (or 2-State $[h_k, g_k]^T$ if DEM/GPS reference is absent), driven by smoothed horizontal displacements $\Delta s_{k|N} = v_{k|N} \cdot \Delta t_k$.
  - **REQ-FIL-017.2.2** (*Kinematic Altitude & Slope Extended RTS Pass — Clause 2*): Backward recursion SHALL eliminate causal startup transients and filter phase delay, yielding zero-phase altitude $h_{k|N}$, terrain slope $g_{k|N}$, vertical speed $v_{z,k|N} = \frac{h_{k|N} - h_{k-1|N}}{\Delta t_k}$, and cumulative ascent/descent.
  - **REQ-FIL-017.2.3** (*Kinematic Altitude & Slope Extended RTS Pass — Clause 3*): Standstill segments ($v < 0.3\text{ m/s}$) SHALL clamp slope process noise ($Q_g = 0$) and prevent false climb accumulation.
  - **REQ-FIL-017.3.1** (*Strict Column Scope Invariant*): In `WorkoutSamples.db`, the post-workout smoother SHALL update *exclusively* the canonical unsuffixed columns: `LATITUDE`, `LONGITUDE`, `SPEED_mps`, `PACE_spm`, `DISTANCE_m`, `BEARING`, `ALTITUDE`, `SLOPE`, `VERTICAL_SPEED`, `ASCENT`, and `DESCENT`.
  - **REQ-FIL-017.3.2** (*Strict Column Scope Invariant — Clause 2*): Every source-attributed per-device column (`<SensorType> (<SourceName>)`), explicitly including `LATITUDE (GPS)`, `SPEED_mps (GPS)`, `SPEED_mps (Google Fused)`, `SPEED_mps (att_fused)`, `ALTITUDE (Höhe aus Luftdruck)`, `ALTITUDE (Topografische Höhe (DEM))`, and `ALTITUDE (att_fused_altitude_slope)`, SHALL remain 100% byte-for-byte untouched.
  - **REQ-FIL-017.4** (*Workout Summaries & Stream Synchronization*): Upon successful ERTS smoothing of `WorkoutSamples.db`, the system SHALL update `WorkoutSummaries.db` via `WorkoutSummariesDatabaseManager.updateMapAndStreams` with the re-encoded smoothed polyline, altitude stream, and distance stream, and update summary metrics (total distance, total ascent/descent, max/avg speed).
  - **REQ-FIL-017.5.1** (*Expert Settings & Fused Sensor Dialog Opt-In Configuration*): The smoother SHALL be guarded by a preference `postWorkoutErtsSmoothingEnabled` in `TuningPreferencesDataStore.kt` (`KEY_POST_WORKOUT_ERTS_SMOOTHING`), defaulting to `false`, updated via `editAndSync` so `tuningConfigStateFlow`, `getTuningConfig()`, `postWorkoutErtsSmoothingFlow`, and `SettingsDataStoreJavaHelper` stay immediately consistent across screens and Java/Kotlin consumers.
  - **REQ-FIL-017.5.2** (*Expert Settings & Fused Sensor Dialog Opt-In Configuration — Clause 2*): In `SensorsGpsFilterSection.kt` and `AdvancedTuningScreen.kt`, a dedicated `TuningToggleItem` SHALL expose this setting ("Post-Workout-ERTS-Glättung" / "Post-Workout ERTS Smoothing"), localized across all 9 supported languages with zero text clipping.
  - **REQ-FIL-017.5.3** (*Expert Settings & Fused Sensor Dialog Opt-In Configuration — Clause 3*): In `EditDeviceDialog.kt`, a dedicated `PostWorkoutErtsSmoothingCard` (`shouldShowPostWorkoutErtsToggle`) SHALL expose the exact same setting exclusively for both virtual ATT Fused sensors (`DeviceType.SPEED_AND_LOCATION_ATT_FUSED` and `DeviceType.ALTITUDE_AND_SLOPE_ATT_FUSED`, hidden for all non-Fused devices), staged in `EditDeviceViewModel` per `REQ-UI-2799.2` (Save persists to `KEY_POST_WORKOUT_ERTS_SMOOTHING`, Cancel discards with zero writes, rotation preserves draft) so toggling and saving in either `EditDeviceDialog` or `AdvancedTuningScreen` immediately reflects in the other.
  - **REQ-FIL-017.5.4** (*Expert Settings & Fused Sensor Dialog Opt-In Configuration — Clause 4*): When the preference is disabled, post-workout finalization SHALL bypass ERTS smoothing with zero behavioral change from baseline.
  - **REQ-FIL-017.6.1** (*Preservation of Nullable GNSS Coordinates (consolidated from `REQ-FIL-019`)*): `RawOdometrySample` SHALL support nullable `latitude: Double?` and `longitude: Double?` (defaulting to `null`).
  - **REQ-FIL-017.6.2** (*Preservation of Nullable GNSS Coordinates (consolidated from `REQ-FIL-019`) — Clause 2*): `ErtsPostWorkoutRecomputer` SHALL preserve SQLite `NULL` coordinates when constructing `RawOdometrySample` objects without coercing `null` coordinates to `0.0`.
  - **REQ-FIL-017.6.3** (*Preservation of Nullable GNSS Coordinates (consolidated from `REQ-FIL-019`) — Clause 3*): In `WorkoutSamplesDatabaseManager`, queries retrieving coordinates for post-workout smoothing or spatial calculations SHALL guard column reads with `cursor.isNull(idx)`.
  - **REQ-FIL-017.7.1** (*First Valid GNSS Fix Reference Origin & Gated Measurement Ingestion (consolidated from `REQ-FIL-019`)*): `ExtendedRtsOdometrySmoother.smoothSamples()` SHALL select local tangent-plane reference coordinates `refLat` and `refLon` strictly from the **first valid GNSS sample** (`latitude != null && longitude != null && !latitude.isNaN() && !longitude.isNaN() && (abs(latitude) > 1e-6 || abs(longitude) > 1e-6)`).
  - **REQ-FIL-017.7.2** (*First Valid GNSS Fix Reference Origin & Gated Measurement Ingestion (consolidated from `REQ-FIL-019`) — Clause 2*): If no sample in the workout contains a valid GNSS fix, `smoothSamples()` SHALL bypass odometry smoothing and return an empty list (preserving raw live coordinates).
  - **REQ-FIL-017.7.3** (*First Valid GNSS Fix Reference Origin & Gated Measurement Ingestion (consolidated from `REQ-FIL-019`) — Clause 3*): In the forward EKF replay loop, `ekf.updateGnssPosition()` SHALL ONLY be invoked for samples with a valid GNSS fix.
  - **REQ-FIL-017.7.4** (*First Valid GNSS Fix Reference Origin & Gated Measurement Ingestion (consolidated from `REQ-FIL-019`) — Clause 4*): Samples lacking a valid GNSS fix SHALL execute EKF prediction and wheel-speed / yaw-rate updates only without pulling the state toward `(0.0, 0.0)`.
  - **REQ-FIL-017.8.1** (*Pre-Fix / Missing-Fix Column Integrity & Polyline Exclusion (consolidated from `REQ-FIL-019`)*): Leading and trailing workout rows lacking a valid GNSS fix SHALL NOT be populated with backward-smoothed coordinates or Null Island coordinates in `WorkoutSamples.db` (preserving SQLite `NULL` values).
  - **REQ-FIL-017.8.2** (*Pre-Fix / Missing-Fix Column Integrity & Polyline Exclusion (consolidated from `REQ-FIL-019`) — Clause 2*): `ErtsPostWorkoutRecomputer.updateWorkoutSummaries()` SHALL exclude samples lacking a valid GNSS fix (`(0.0, 0.0)` or `null`) from `mapPolyline` generation (`PolyUtil.encode`), start/end location extrema in `WorkoutSummaries.db`, and bounds calculation.
  - **REQ-FIL-017.9.1** (*Post-Workout ERTS Output Sanity Guard (consolidated from `REQ-FIL-019`)*): Before committing smoothed odometry or altitude streams to `WorkoutSamples.db` or `WorkoutSummaries.db`, `ErtsPostWorkoutRecomputer` SHALL run a sanity guard verifying that smoothed total distance does not exceed raw distance by an impossible factor ($|\text{smoothed} - \text{raw}| > 3\times$ or total distance $> 1,000\text{ km}$), maximum smoothed speed is physically plausible ($< 100\text{ m/s}$ for cycling/running), and coordinates are finite within geographic bounds ($\text{lat} \in [-90, 90], \text{lon} \in [-180, 180]$).
  - **REQ-FIL-017.9.2** (*Post-Workout ERTS Output Sanity Guard (consolidated from `REQ-FIL-019`) — Clause 2*): If the sanity check fails, the transaction SHALL be aborted, original live tracking data in SQLite preserved, and an error logged.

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

---

## 6. HRV Signal Quality & Guided DFA α1 Protocols
*Firmware-smoothed and quantized synthetic RR stream detection, presentation warnings, and guided DFA α1 step/ramp test protocol screens.*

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
  - **REQ-TRK-067.1.1** (*Stateless Signal Quality Classifier*): `HrvSignalQualityAnalyzer.kt` SHALL provide a pure, stateless evaluation function analyzing a window of RR intervals and returning structured `HrvSignalQualityResult` (`status: HrvSignalQualityStatus`, `tpr: Double`, `zeroDiffRate: Double`, `rmssdMs: Double`, `dfaAlpha1: Double`, `artifactRate: Double`).
  - **REQ-TRK-067.1.2** (*Stateless Signal Quality Classifier — Clause 2*): Supported status values SHALL include `VALID`, `INSUFFICIENT_DATA`, `HIGH_ARTIFACTS`, `SMOOTHED_STREAM`, and `QUANTIZED_SYNTHETIC`.
  - **REQ-TRK-067.2.1** (*Data Sufficiency & Artifact Pre-Gating*): If the beat sequence contains fewer than 30 beats ($N < 30$), the analyzer SHALL return status `INSUFFICIENT_DATA`.
  - **REQ-TRK-067.2.2** (*Data Sufficiency & Artifact Pre-Gating — Clause 2*): If the artifact rate exceeds 5.0% ($> 0.05$), the analyzer SHALL return status `HIGH_ARTIFACTS`.
  - **REQ-TRK-067.3** (*Smoothed Stream Detection via Discordance & Turning-Point Ratio*): The analyzer SHALL flag the window as `SMOOTHED_STREAM` if; Discordance: $rMSSD < 10.0\text{ ms}$ AND DFA $\alpha_1 > 1.35$ AND accompanied by either suppressed Turning-Point Ratio ($TPR < 0.28$) or extreme variance collapse ($rMSSD < 2.0\text{ ms}$); OR; Turning-Point Ratio ($TPR$) of consecutive non-zero differences $\Delta RR_i = RR_i - RR_{i-1}$ satisfies $TPR < 0.20$ alongside DFA $\alpha_1 > 1.30$.
  - **REQ-TRK-067.4** (*Quantized Synthetic RR Detection*): The analyzer SHALL flag the window as `QUANTIZED_SYNTHETIC` if more than 55% ($> 0.55$) of consecutive beat pairs satisfy $|\Delta RR_i| < 1.0\text{ ms}$ over $\ge 30$ beats.
  - **REQ-TRK-067.5.1** (*Preservation of Authentic Physiology Invariants*): Authentic resting ECG ($rMSSD \approx 42\text{ ms}$, $\alpha_1 \approx 1.12$, normal RSA turning points) SHALL evaluate to `VALID`.
  - **REQ-TRK-067.5.2** (*Preservation of Authentic Physiology Invariants — Clause 2*): Authentic high-intensity exercise ECG ($rMSSD \approx 4.5\text{ ms}$, $\alpha_1 \approx 0.48$) SHALL evaluate to `VALID` rather than `SMOOTHED_STREAM` or `QUANTIZED_SYNTHETIC`.
  - **REQ-TRK-067.5.3** (*Preservation of Authentic Physiology Invariants — Clause 3*): Authentic resting sinus rhythm under sympathetic/evening/orthostatic conditions with low vagal tone and baroreflex Mayer-wave drift ($rMSSD < 10.0\text{ ms}$, DFA $\alpha_1 > 1.35$, $TPR \ge 0.28$, e.g. Polar H10 with $rMSSD = 4.5\text{ ms}$, $\alpha_1 = 1.52$, $TPR = 0.38$) SHALL evaluate to `VALID`.
  - **REQ-TRK-067.6.1** (*Engine Telemetry & Service Wiring*): `HRVMetricsDevice.kt` SHALL expose `@Volatile var signalQualityResult: HrvSignalQualityResult` updated on each 5s evaluation tick, resetting to default state upon `resetSession()` (`Rule 51`/`52`).
  - **REQ-TRK-067.6.2** (*Engine Telemetry & Service Wiring — Clause 2*): `MorningHrvCheckViewModel.kt` SHALL evaluate signal quality at completion of 60s/120s measurements and hold the status in `MorningHrvUiState`.
  - **REQ-TRK-067.6.3** (*Engine Telemetry & Service Wiring — Clause 3*): `HrvPostWorkoutRecomputer.kt` SHALL expose helper evaluation for post-workout RR streams.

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
  - **REQ-TRK-068.1** (*HrvInfoBottomSheet Sensor Recommendation Modernization*): `HrvInfoBottomSheet.kt` and `strings_hrv.xml` (`hrv_info_sensor_recommendation_desc`) SHALL explicitly distinguish recommended unsmoothed ECG straps (Polar H10, Polar H9, Garmin HRM-Dual, HRM-Pro, HRM-Pro Plus) from unsuitable sensors (optical wrist sensors, Magene, CooSpo firmware-smoothed straps).
  - **REQ-TRK-068.2.1** (*Live Cockpit Smoothed Stream Warning & Zone Suppression*): `HrvInfoBottomSheet.kt` SHALL render a top warning banner when the active device `signalQualityStatus` is `SMOOTHED_STREAM` or `QUANTIZED_SYNTHETIC`.
  - **REQ-TRK-068.2.2** (*Live Cockpit Smoothed Stream Warning & Zone Suppression — Clause 2*): `HrvZoneIndicator.kt` and `TrackingViewModel.kt` SHALL suppress/caution the green aerobic Zone 2 indicator when `isSmoothedStream` is true, replacing misleading green feedback with a neutral warning state.
  - **REQ-TRK-068.3.1** (*Morning HRV Check Smoothed Warning Card & Dynamic Action Button Prominence*): `MorningHrvCheckScreen.kt` SHALL render a dedicated `SmoothedSignalWarningCard` when measurement completion yields `signalQualityStatus == SMOOTHED_STREAM` or `QUANTIZED_SYNTHETIC`, cautioning the athlete that firmware smoothing suppresses $rMSSD$ and advising against saving into longitudinal readiness baselines.
  - **REQ-TRK-068.3.2** (*Morning HRV Check Smoothed Warning Card & Dynamic Action Button Prominence — Clause 2*): When discard is recommended (`recommendDiscard == true`, due to `highArtifactWarning` or `signalQualityStatus` in `SMOOTHED_STREAM`, `QUANTIZED_SYNTHETIC`, `HIGH_ARTIFACTS`), the reading SHALL NOT be auto-saved (`isSaved == false`).
  - **REQ-TRK-068.3.3** (*Morning HRV Check Smoothed Warning Card & Dynamic Action Button Prominence — Clause 3*): When discard is recommended (`recommendDiscard == true`), the action bar directly beneath `ReadinessResultCard` (above the `HorizontalDivider` and `MorningWellnessInputCard`) SHALL emphasize *Verwerfen* (Discard) as the primary filled `Button` and *Speichern* (Save) as the secondary `OutlinedButton`.
  - **REQ-TRK-068.3.4** (*Morning HRV Check Smoothed Warning Card & Dynamic Action Button Prominence — Clause 4*): When a reading is already persisted (`isSaved == true`, e.g. auto-saved clean completion or manually saved reading), `ReadinessResultCard` SHALL display the saved confirmation indicator with *Verwerfen* (Discard) rendered as a secondary `OutlinedButton` in the action bar directly beneath it.
  - **REQ-TRK-068.3.5** (*Morning HRV Check Smoothed Warning Card & Dynamic Action Button Prominence — Clause 5*): Completion action buttons SHALL enforce `Modifier.heightIn(min = 52.dp)` with single-line labels (`maxLines = 1`, `softWrap = false`, `overflow = TextOverflow.Ellipsis`), preventing multi-line wrapping and vertical slicing/clipping.
  - **REQ-TRK-068.4** (*Post-Workout DFA Alpha 1 Scatter Warning Banner*): `HrvAlpha1ScatterCard.kt` SHALL render an inline warning banner when workout RR intervals were detected as firmware-smoothed or synthetic (`isSmoothedStream == true`), indicating that $\alpha_1 = 0.75$ ($HRVT_1$) and $\alpha_1 = 0.50$ ($HRVT_2$) threshold estimates are uncalibrated.
  - **REQ-TRK-068.5.1** (*9-Language Localization Parity & Copy Polish*): All user-facing strings across warnings and sensor recommendations SHALL maintain 100% parity across all 9 canonical locales (`values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/`).
  - **REQ-TRK-068.5.2** (*9-Language Localization Parity & Copy Polish — Clause 2*): `morning_hrv_subtitle` SHALL use natural resting guidance phrasing across all 9 locales (DE: *"Ruhemessung direkt nach dem Aufwachen"*; EN: *"Resting measurement right after waking"*).
  - **REQ-TRK-068.5.3** (*9-Language Localization Parity & Copy Polish — Clause 3*): `ReadinessResultCard` SHALL display dedicated title `morning_hrv_result_title` (DE: *"Messergebnis"*; EN: *"Measurement Result"*) rather than duplicating `morning_hrv_state_completed`.
  - **REQ-TRK-068.5.4** (*9-Language Localization Parity & Copy Polish — Clause 4*): `morning_hrv_btn_save` SHALL be shortened to a single-word verb (DE: *"Speichern"*; EN: *"Save"*) matching *"Verwerfen"* across all 9 locales.
  - **REQ-TRK-068.6.1** (*Presentation Invariants & Theme Parity*): Warning banners SHALL use centralized `TTColor.ArtifactWarning*` / `TTColor.Warning` theme tokens (Rule 71).
  - **REQ-TRK-068.6.2** (*Presentation Invariants & Theme Parity — Clause 2*): Standard zone pacing on valid unsmoothed streams and independent $> 5\%$ artifact warning cards SHALL continue to function without regression.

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
  - **REQ-TRK-072.1.1** (*Protocol Configuration, Pacing Presets & Dynamic Guidance*): The system SHALL provide configurable test protocols supporting both Cycling (`BIKE_POWER`, power in Watts) and Running (`RUNNING`, speed in km/h or pace in min/km): **Progressive Step Protocol (`GUIDED_STEP`)** defaulting to 4 min (240 s) steps (with selectable 3 min / 180 s minimum option), configurable starting target (e.g. 100 W or 45% FTP for cycling) and step increment (default +15 W or +20 W; +0.5 km/h for running); **Continuous Ramp Protocol (`GUIDED_RAMP`)** with gentle slope $s \in \{+10\text{ W/min}, +15\text{ W/min}\}$ starting at 100 W or 45% FTP and Mean Response Time $\tau_{\text{MRT}} = 45\text{ s}$; and **Standard Warm-up** defaulting to 10 minutes prior to protocol steps.
  - **REQ-TRK-072.1.2** (*Protocol Configuration, Pacing Presets & Dynamic Guidance — Clause 2*): **Segmented Control Layout**: All `SegmentedButton` rows (Sport, Protocol Type, Step Duration) SHALL render without checkmark icons (`icon = {}`) and enforce single-line text formatting (`maxLines = 1, overflow = TextOverflow.Ellipsis`).
  - **REQ-TRK-072.1.3** (*Protocol Configuration, Pacing Presets & Dynamic Guidance — Clause 3*): **Dynamic Protocol Information Box**: The configuration card SHALL render a structured protocol summary card containing a title and badge, 3 numbered procedural steps (*Ablauf & Durchführung*), and protocol-specific *+ Vorteil* / *– Nachteil* items dynamically updated when toggling sport, protocol type, or step duration.
  - **REQ-TRK-072.2.1** (*Per-Step Evaluation Window & Zero Bleed Contract*): For `GUIDED_STEP`, each completed step $j$ ending at $t_{\text{end},j}$ SHALL contribute exactly one $(\overline{P}_j, \overline{\text{HR}}_j, \alpha_{1,j})$ data point evaluated strictly on RR beats inside $[t_{\text{end},j} - 120\text{ s}, t_{\text{end},j}]$.
  - **REQ-TRK-072.2.2** (*Per-Step Evaluation Window & Zero Bleed Contract — Clause 2*): Step evaluation SHALL NOT use data points beyond $t_{\text{end},j} - 60\text{ s}$ for centered windows, guaranteeing zero bleed into subsequent step transitions and eliminating step settling transients.
  - **REQ-TRK-072.3.1** (*Inline Sensor Quality & Direct Test Launch*): The system SHALL immediately bind to sensor telemetry and begin evaluating heart rate and beat-to-beat RR intervals upon opening `HrvRampTestScreen`.
  - **REQ-TRK-072.3.2** (*Inline Sensor Quality & Direct Test Launch — Clause 2*): Sensor readiness and diagnostic advice SHALL be embedded inline directly on `ProtocolConfigurationCard` above the primary **`Test starten`** action button, eliminating the separate intermediate pre-flight screen.
  - **REQ-TRK-072.3.3** (*Inline Sensor Quality & Direct Test Launch — Clause 3*): The inline sensor card SHALL grade sensor readiness across quality tiers: **High Quality** (ECG chest strap connected, beat-to-beat RR streaming, artifact rate $\le 3.0\%$) and **Moderate Quality** (artifact rate between $3.0\%$ and $5.0\%$, displaying a warning that results will be capped at `Confidence.MEDIUM`).
  - **REQ-TRK-072.3.4** (*Inline Sensor Quality & Direct Test Launch — Clause 4*): **Unsuitable**: Artifact rate $> 5.0\%$, firmware-smoothed RR stream detected, or no RR interval stream available (e.g., optical wrist sensor). Test start SHALL be gated (`enabled = uiState.canStartTest`) with actionable user diagnostics.
  - **REQ-TRK-072.3.5** (*Inline Sensor Quality & Direct Test Launch — Clause 5*): User-visible status copy across all 9 supported locales SHALL use natural phrasing (*"Sensor- & Signalstatus"* / *"Sensor & Signal Status"*) replacing literal aviation translations (*"Vorflug-Sensorkontrolle"*).
  - **REQ-TRK-072.4.1** (*In-Workout Real-Time Guidance & Cockpit Overlay*): `HrvRampTestViewModel` SHALL collect `SensorType.SPEED_mps` and expose `currentSpeedKmh = speedMps * 3.6`.
  - **REQ-TRK-072.4.2** (*In-Workout Real-Time Guidance & Cockpit Overlay — Clause 2*): The protocol screen SHALL render current phase (`WARMUP`, `STEP`, `RAMP`, `COOLDOWN`), active target intensity (Watts or Pace), step countdown timer ($MM:SS$), live DFA $\alpha_1$, live artifact rate (%), and current HR.
  - **REQ-TRK-072.4.3** (*In-Workout Real-Time Guidance & Cockpit Overlay — Clause 3*): `ActivePacingGuidanceCard` SHALL display a prominent **Ziel** vs. **Aktuell (Ist)** pacing comparison block and show both live Power (`W`) and live Speed (`km/h`).
  - **REQ-TRK-072.4.4** (*In-Workout Real-Time Guidance & Cockpit Overlay — Clause 4*): Action buttons on `ActivePacingGuidanceCard` (*Abwärmen beginnen* / *Test beenden*) SHALL enforce uniform single-line height (`height(44.dp)`, `maxLines = 1, overflow = TextOverflow.Ellipsis`).
  - **REQ-TRK-072.5.1** (*Early Sub-Exhaustion Auto-Completion Detection*): During the test phase, when live DFA $\alpha_1$ drops sustainably below $(T_2 - 0.05f).\text{coerceAtLeast}(0.25f)$ (where $T_2$ is the athlete's anaerobic threshold from `TuningPreferencesDataStore.dfaA1ThresholdT2Flow`, defaulting to $0.50f$ yielding cutoff $0.45f$) for at least 60 consecutive seconds (confirming both $HRVT_1$ and $HRVT_2$ have been traversed), the system SHALL immediately notify the athlete via visual banner and audible tone that threshold determination is complete.
  - **REQ-TRK-072.5.2** (*Early Sub-Exhaustion Auto-Completion Detection — Clause 2*): The system SHALL offer a 1-tap transition into cool-down, terminating test loading without requiring maximal volitional exhaustion.
  - **REQ-TRK-072.6.1** (*Session Metadata Tagging & Decimated Grid Quality Governance*): Upon completion, the session SHALL be tagged with `hrvTestProtocol = GUIDED_STEP` or `GUIDED_RAMP` and associated protocol parameters (`stepDurationSec`, `rampSlopeWattsPerMin`).
  - **REQ-TRK-072.6.2** (*Session Metadata Tagging & Decimated Grid Quality Governance — Clause 2*): Downstream threshold estimation in `HrvThresholdEstimator` (`REQ-PER-036`) SHALL restrict regression analysis strictly to the post-warmup monotonic test window and enforce quality gates on the decimated grid ($R^2 \ge 0.70$, artifact rate $\le 3.0\%$, $\ge 5$ steps or $N_{\text{eff}} \ge 10$) for `Confidence.HIGH`.
  - **REQ-TRK-072.7.1** (*Consolidated Launcher Access & Ergonomic Entry Point Alignment*): The Guided DFA $\alpha_1$ Threshold Test launcher SHALL reside exclusively in **`ZoneSettingsScreen` -> `HRV (DFA a1)` tab** (`ZonesSettingsActivity.kt`) with leading icon `Icons.AutoMirrored.Filled.TrendingUp` and single-line label rendering (`maxLines = 1, overflow = TextOverflow.Ellipsis` for 31-char German `"Geführten Schwellentest starten"` at phone widths).
  - **REQ-TRK-072.7.2** (*Consolidated Launcher Access & Ergonomic Entry Point Alignment — Clause 2*): Inside `HrvDfaA1SettingsContent` (`ZonesSettingsActivity.kt`), when `onOpenHrvTest != null`, the CTA `OutlinedButton` (`R.string.hrv_start_guided_ramp_test`) SHALL be positioned immediately below the explanatory intro text (`R.string.hrv_zones_guidance_desc`) and above the physiological band cards (`HrvZoneBandCard`) and threshold controls (`HrvDfaA1RangeSlider`, `HrvThresholdControlRow`) with minimal vertical spacing (avoiding double `Spacer` padding on top of `Column` `Arrangement.spacedBy(8.dp)`) so the CTA appears above the fold without scrolling and `HrvDfaA1RangeSliderCard` stays visible within `680.dp` height (`ATT-8951`).
  - **REQ-TRK-072.7.3** (*Consolidated Launcher Access & Ergonomic Entry Point Alignment — Clause 3*): Redundant launcher CTA buttons in the Start Tracking screen (`TrackingTabsScreen.kt`, `hrv_test_cockpit_launcher`) and Athlete Profile HRV Readiness tab (`AthleteProfileScreen.kt`, `btn_guided_hrv_test`) SHALL be removed, preventing everyday workout clutter and separating resting morning readiness checks from exercise threshold testing.
  - **REQ-TRK-072.8.1** (*Lifecycle Automation: Auto-Naming, Lap Splits & Automated Stop*): **Phase Lap Splits**: Upon `WARMUP -> TESTING` countdown reaching 0, `HrvRampTestViewModel` SHALL broadcast `TrainingApplication.REQUEST_NEW_LAP`.
  - **REQ-TRK-072.8.2** (*Lifecycle Automation: Auto-Naming, Lap Splits & Automated Stop — Clause 2*): Upon transition into `COOLDOWN` (`transitionToCooldown()`), `HrvRampTestViewModel` SHALL broadcast `TrainingApplication.REQUEST_NEW_LAP`.
  - **REQ-TRK-072.8.3** (*Lifecycle Automation: Auto-Naming, Lap Splits & Automated Stop — Clause 3*): Intermediate laps between steps in `GUIDED_STEP` SHALL NOT be triggered, guaranteeing exactly 3 canonical laps (Warmup, Active Test, Cooldown).
  - **REQ-TRK-072.8.4** (*Lifecycle Automation: Auto-Naming, Lap Splits & Automated Stop — Clause 4*): **Descriptive Protocol Auto-Naming & Overwrite Guard**: In `tagActiveWorkoutWithProtocol()`, the system SHALL persist `WorkoutSummaries.WORKOUT_NAME` as a localized protocol title (`hrv_workout_name_step` / `hrv_workout_name_ramp` across all 9 supported locales).
  - **REQ-TRK-072.8.5** (*Lifecycle Automation: Auto-Naming, Lap Splits & Automated Stop — Clause 5*): In `TrackerService.finalizeLiveSession()`, whenever `method` is `"GUIDED_STEP"` or `"GUIDED_RAMP"`, the system SHALL preserve the pre-assigned protocol workout name and suppress route cluster and known-location auto-naming overwrites.
  - **REQ-TRK-072.8.6** (*Lifecycle Automation: Auto-Naming, Lap Splits & Automated Stop — Clause 6*): **Automated Stop on Test Completion**: When cooldown expires (`COOLDOWN -> FINISHED`) or `finishTest()` is invoked while tracking is active (`TrainingApplication.isTracking() == true`), `HrvRampTestViewModel` SHALL broadcast `TrainingApplication.REQUEST_STOP_TRACKING` to stop and finalize workout recording.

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

---

## 7. Tracking Cockpit Recovery, Lifecycle & Sparklines
*Mid-workout crash and process-restart recovery, preferences and offscreen map lifecycle hygiene, and configurable dynamic-zone cockpit sparklines.*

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
  - **REQ-TRK-078.1.1** (*Omission of Reset Accumulators Intent on Resume*): `TrackerService.mBanalConnection.onServiceConnected()` SHALL NOT broadcast `BANALService.RESET_ACCUMULATORS_INTENT` when resuming tracking (`mResumeTrackingWhenConnectedToBanalService` or `mResumeFromPausedWhenConnectedToBanalService`).
  - **REQ-TRK-078.1.2** (*Omission of Reset Accumulators Intent on Resume — Clause 2*): `BANALService.RESET_ACCUMULATORS_INTENT` SHALL strictly be reserved for fresh workout starts (`StartType.START_NORMAL` in `TrainingApplication.startTracking()`).
  - **REQ-TRK-078.2.1** (*Extended Resumed Workout State Rehydration*): `ResumedWorkoutState` SHALL encapsulate `ascent: Double`, `descent: Double`, `timeLap_s: Int`, and `distanceLap_m: Double` alongside `baseFileName`, `workoutId`, `timeTotal_s`, `timeActive_s`, `calories`, `lapNr`, and `distanceTotal_m`.
  - **REQ-TRK-078.2.2** (*Extended Resumed Workout State Rehydration — Clause 2*): `WorkoutRepository.getResumedWorkoutState(workoutId)` SHALL query `ASCENDING` and `DESCENDING` from `WorkoutSummaries.db`; For active lap metrics: when `lapNr > 1`, `timeLap_s = timeActive_s - sum(completedLapTime)` and `distanceLap_m = distanceTotal_m - sum(completedLapDistance)` derived from `LapsDatabaseManager.getLaps(workoutId)`; when `lapNr == 1`, `timeLap_s = timeActive_s` and `distanceLap_m = distanceTotal_m`.
  - **REQ-TRK-078.3** (*Full Sensor Baseline Seeding on Resume*): In `TrackerService.applyResumedState(@NonNull ResumedWorkoutState state)`, `TrackerService` SHALL invoke `BANALService.setInitialSensorValue` for `SensorType.ASCENT`, `SensorType.DESCENT`, `SensorType.TIME_LAP`, and `SensorType.DISTANCE_m_LAP` in addition to `TIME_TOTAL`, `TIME_ACTIVE`, `CALORIES`, `LAP_NR`, and `DISTANCE_m`.
  - **REQ-TRK-078.4** (*Late-Binding Sensor Initial Value Inheritance*): `MyAccumulatorSensor` constructor SHALL query `mMySensorManager.getInitialValue(sensorType)` and seed `mInitialValue` when an initial value has been registered in `MySensorManager`, ensuring sensors connecting after service restart inherit the pre-crash baseline rather than defaulting to zero.
  - **REQ-TRK-078.5.1** (*Asynchronous Rehydration Dispatch & State Gating (consolidated from `REQ-TRK-080`)*): When `BANALServiceRepository` observes `TrackingMode.TRACKING` or `TrackingMode.PAUSED` for an active workout session with a valid `baseFileName` / `workoutId` (via `WorkoutRepository.getResumedWorkoutState()` or `TrainingApplication.getActiveWorkoutID()`) while `_currentTrack.value.isEmpty()`: `BANALServiceRepository` SHALL dispatch an asynchronous rehydration task on a background I/O worker thread to load persisted coordinates and numeric sensor histories from `WorkoutSamples.db`.
  - **REQ-TRK-078.5.2** (*Asynchronous Rehydration Dispatch & State Gating (consolidated from `REQ-TRK-080`) — Clause 2*): Rehydration SHALL NOT execute during fresh workout starts (`StartType.START_NORMAL`), preserving clean initial states.
  - **REQ-TRK-078.5.3** (*Asynchronous Rehydration Dispatch & State Gating (consolidated from `REQ-TRK-080`) — Clause 3*): Telemetry emission to the UI layer SHALL preserve `Lifecycle.State.STARTED` gating per `REQ-TRK-079.3`.
  - **REQ-TRK-078.6.1** (*Live Map Track & PathPoint Rehydration (consolidated from `REQ-TRK-080`)*): Persisted GPS samples (`LATITUDE`, `LONGITUDE`, `DISTANCE_m`, and `ALTITUDE`) ordered chronologically by `TIME` SHALL be retrieved from `WorkoutSamples.db` and converted into `List<LatLng>` and `List<PathPoint>`.
  - **REQ-TRK-078.6.2** (*Live Map Track & PathPoint Rehydration (consolidated from `REQ-TRK-080`) — Clause 2*): `_currentTrack` and `_currentPathPoints` SHALL be atomically populated using `SnapshotChunkedList.from()`, preserving chunked memory bounds and immutability.
  - **REQ-TRK-078.6.3** (*Live Map Track & PathPoint Rehydration (consolidated from `REQ-TRK-080`) — Clause 3*): Any live GPS location updates received concurrently while the asynchronous query is executing SHALL be merged monotonically at the tail via `ElevationProfilePathSanitizer.mergeRehydratedPathPoints` (and live 1-Hz appends gated via `appendMonotonicLivePathPoint`), eliminating duplicate overlapping elevation curves and backward distance regressions (`ATT-9816`).
  - **REQ-TRK-078.7.1** (*LiveSparklineBuffer Horizon Historical Backfill (consolidated from `REQ-TRK-080`)*): For registered `sparklineBuffers`, `LiveSparklineBuffer` SHALL support `backfillHistoricalSamples(samples: List<Float>)` with thread-safe protection against concurrent live updates.
  - **REQ-TRK-078.7.2** (*LiveSparklineBuffer Horizon Historical Backfill (consolidated from `REQ-TRK-080`) — Clause 2*): Query results for the corresponding numeric sensor column (`HR`, `SPEED_mps`, `POWER_W`, `CADENCE`, `ALTITUDE`) across the past `horizonSeconds` window SHALL populate the buffer up to its configured `maxCapacity`.
  - **REQ-TRK-078.7.3** (*LiveSparklineBuffer Horizon Historical Backfill (consolidated from `REQ-TRK-080`) — Clause 3*): Live samples appended via `updateSparklineBuffers()` concurrently with the asynchronous fetch SHALL be preserved monotonically without buffer overrun or corruption.
  - **REQ-TRK-078.8.1** (*Non-Blocking Rehydration & Localization Neutrality (consolidated from `REQ-TRK-080`)*): Rehydration query execution SHALL operate exclusively within the data and repository layer without blocking the Android main thread (requiring zero new UI string resources or layout changes across all 9 supported locales).
  - **REQ-TRK-078.8.2** (*Bounded Memory Allocation (consolidated from `REQ-TRK-080`)*): Total in-memory rehydration allocations SHALL remain bounded by `SnapshotChunkedList` and `LiveSparklineBuffer` capacity limits.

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
  - **REQ-TRK-079.1.1** (*Application-Scoped TuningPreferencesDataStore Singleton Lifecycle*): `TuningPreferencesDataStore` primary constructor SHALL be scoped to `internal` / `@VisibleForTesting`.
  - **REQ-TRK-079.1.2** (*Application-Scoped TuningPreferencesDataStore Singleton Lifecycle — Clause 2*): Production callers SHALL obtain `TuningPreferencesDataStore` instances exclusively via `TuningPreferencesDataStore.getInstance(context)`.
  - **REQ-TRK-079.1.3** (*Application-Scoped TuningPreferencesDataStore Singleton Lifecycle — Clause 3*): `getInstance(context)` SHALL normalize any supplied `Context` to `context.applicationContext`, preventing retention of `Activity`, `View`, or Compose hierarchies.
  - **REQ-TRK-079.1.4** (*Application-Scoped TuningPreferencesDataStore Singleton Lifecycle — Clause 4*): `TuningPreferencesDataStore` internal startup maintenance (such as legacy map camera preference purging) SHALL run within `appScope` rather than spawning independent unmanaged background worker scopes.
  - **REQ-TRK-079.1.5** (*Application-Scoped TuningPreferencesDataStore Singleton Lifecycle — Clause 5*): All 19 existing production call sites SHALL be migrated to `TuningPreferencesDataStore.getInstance(context.applicationContext)`.
  - **REQ-TRK-079.2.1** (*Bounded Viewport Composition & Inactive Tab Map Disposal*): `TrackingTabsScreen` `HorizontalPager` SHALL NOT set `beyondViewportPageCount = trackingViews.size + 1`.
  - **REQ-TRK-079.2.2** (*Bounded Viewport Composition & Inactive Tab Map Disposal — Clause 2*): It SHALL set `beyondViewportPageCount = 0` (or default bounded window), ensuring offscreen Cockpit tabs are not actively composed.
  - **REQ-TRK-079.2.3** (*Bounded Viewport Composition & Inactive Tab Map Disposal — Clause 3*): When a Cockpit tab containing `TrackingMapContainer` is not the active visible page (`!isTabActive`), the underlying `GoogleMap` composable and view hierarchy SHALL be disposed, freeing native map renderer resources and bitmap textures.
  - **REQ-TRK-079.3.1** (*Lifecycle-Gated Cockpit Telemetry Collection*): In `TrackingViewModel`, live 1-Hz map telemetry and polyline state pipelines (`observeMapState`) and Compose collectors (`collectAsStateWithLifecycle`) SHALL gate emission on `Lifecycle.State.STARTED`.
  - **REQ-TRK-079.3.2** (*Lifecycle-Gated Cockpit Telemetry Collection — Clause 2*): When the athlete turns off the screen or moves the app to the background (`STOPPED`), UI map and polyline emissions SHALL pause completely, while `TrackerService` 1-Hz GPS tracking and SQLite database recording continue without interruption.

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
  - **REQ-TRK-081.1.1** (*Database Schema v22 Persistence & Migration*): SQLite `DB_VERSION` in `TrackingViewsDatabaseManager.java` SHALL increment to 22.
  - **REQ-TRK-081.1.2** (*Database Schema v22 Persistence & Migration — Clause 2*): `ROWS_TABLE` SHALL add column `GraphColor text DEFAULT 'GLOBAL_DEFAULT'`.
  - **REQ-TRK-081.1.3** (*Database Schema v22 Persistence & Migration — Clause 3*): `onUpgrade` for version 22 SHALL execute `ALTER TABLE LayoutRowsTable ADD COLUMN GraphColor text DEFAULT 'GLOBAL_DEFAULT'`, preserving all existing cockpit tile layouts without data loss.
  - **REQ-TRK-081.1.4** (*Database Schema v22 Persistence & Migration — Clause 4*): Backup/restore (.attbackup JSON serialization and deserialization) SHALL include `graphColor`.
  - **REQ-TRK-081.1.5** (*Database Schema v22 Persistence & Migration — Clause 5*): Missing or null `graphColor` keys during import SHALL default safely to `"GLOBAL_DEFAULT"`.
  - **REQ-TRK-081.2.1** (*Color Mode Model & Repository/State Threading*): The system SHALL support the following graph color tokens: `"GLOBAL_DEFAULT"`, `"THEME_DEFAULT"`, `"DYNAMIC_ZONE"`, and the 8 fixed telemetry palette color tokens (`"CRIMSON"`, `"VIOLET"`, `"EMERALD"`, `"AMBER"`, `"TEAL"`, `"MAGENTA"`, `"CYAN"`, `"CORAL"`).
  - **REQ-TRK-081.2.2** (*Color Mode Model & Repository/State Threading — Clause 2*): `SensorFieldConfig` and `SensorFieldState` SHALL include `val graphColor: String = "GLOBAL_DEFAULT"`.
  - **REQ-TRK-081.2.3** (*Color Mode Model & Repository/State Threading — Clause 3*): `TrackingViewsRepository` SHALL query and persist `graphColor` across insert, update, and fetch operations.
  - **REQ-TRK-081.2.4** (*Color Mode Model & Repository/State Threading — Clause 4*): In `SensorFieldView.kt`, live sparkline stroke color SHALL resolve deterministically; `"DYNAMIC_ZONE"`: resolves to `fieldState.zoneColor` when zone color is active (`zoneColor != Color.Transparent`), falling back to `MaterialTheme.colorScheme.primary`; `"THEME_DEFAULT"`: resolves to `MaterialTheme.colorScheme.primary`; `"GLOBAL_DEFAULT"`: resolves via `TelemetryGraphColorPreferences.getGraphColor(context, sensorType).resolveColor(colorScheme, isDarkTheme)`; Explicit palette name: resolves via `TelemetryGraphColor.valueOf(graphColor).resolveColor(colorScheme, isDarkTheme)`.
  - **REQ-TRK-081.3.1** (*Minimalist Color Editor UI & Scope Toggle*): When `isGraphSupported` and `showGraph` are true in `EditSensorFieldDialog.kt`, a minimalist color editor section SHALL be rendered directly below the time-horizon slider.
  - **REQ-TRK-081.3.2** (*Minimalist Color Editor UI & Scope Toggle — Clause 2*): The editor SHALL display a compact row containing circular swatches for the 8 fixed palette colors, a chip for `Theme Default`, and a chip for `Dynamic Zone` (gated strictly to `SensorType.HR`, `SensorType.POWER` family, and `SensorType.HRV_DFA_A1`).
  - **REQ-TRK-081.3.3** (*Minimalist Color Editor UI & Scope Toggle — Clause 3*): Below the swatches, a compact 2-segment scope toggle SHALL offer; `This tile`: applies color selection strictly to the current tile's local `graphColor`; `All <Metric>`: applies color selection globally to `TelemetryGraphColorPreferences.setGraphColor(context, sensorType, color)` and sets the current tile's `graphColor` to `"GLOBAL_DEFAULT"`.
  - **REQ-TRK-081.4** (*9-Language Localization Parity*): All user-facing strings for the scope toggle (`cockpit_graph_color_this_tile`, `cockpit_graph_color_all_metric`), chips (`cockpit_graph_color_theme_default`, `cockpit_graph_color_dynamic_zone`), and section header (`cockpit_graph_color_title`) SHALL maintain 100% translation parity across all 9 supported locales: `values/` (EN), `values-de/` (DE), `values-es/` (ES), `values-fr/` (FR), `values-it/` (IT), `values-ja/` (JA), `values-nl/` (NL), `values-pl/` (PL), and `values-pt/` (PT), verified by `TranslationParityTest`.
  - **REQ-TRK-081.5** (*Visual Compose Screenshot Verification*): Per Rule 8.5, visual self-inspection SHALL be conducted via a Robolectric Compose screenshot test generating `docs/engineering/walkthroughs/img/ATT-7760_color_picker.png` verifying the 4-point visual checklist (orientation & geometry, color mapping & M3 artifacts, typography & wrapping, touch ergonomics).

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
  - **REQ-TRK-082.1.1** (*Complete Decoupling from `showTextColor`*): `resolveSparklineLineColor` in `SensorSparklineView.kt` SHALL NOT read, accept, or depend on `zoneDisplayOptions.showTextColor` across any color resolution branch (including `"GLOBAL_DEFAULT"` when `sensorType == null`, `"THEME_DEFAULT"`, `"DYNAMIC_ZONE"`, and explicit palette tokens).
  - **REQ-TRK-082.1.2** (*Complete Decoupling from `showTextColor` — Clause 2*): Callers in `SensorFieldView.kt` and `EditSensorFieldDialog.kt` SHALL NOT pass `showTextColor` to sparkline color resolution.
  - **REQ-TRK-082.1.3** (*Complete Decoupling from `showTextColor` — Clause 3*): Numeric tile text coloring in `SensorFieldView.kt` SHALL remain governed exclusively by `fieldState.zoneDisplayOptions.showTextColor`, independent of `fieldState.graphColor`.
  - **REQ-TRK-082.2.1** (*Multi-Color Historical `Brush.verticalGradient` Zone Curve & Terminal Dot*): `SensorFieldState` SHALL carry an optional sparkline zone threshold specification (`sparklineZoneThresholds`) and optional fixed Y-axis bounds (`sparklineYAxisMin`, `sparklineYAxisMax`) derived from `TrackingViewModel` / `TrackingSparklineResolver` without modifying `List<Float>` sample ring buffers or allocating per-sample colors during 1 Hz updates.
  - **REQ-TRK-082.2.2** (*Multi-Color Historical `Brush.verticalGradient` Zone Curve & Terminal Dot — Clause 2*): When `graphColor == "DYNAMIC_ZONE"` and valid zone threshold stops are available, `SensorSparklineView.kt` SHALL render both the stroke path and subtle gradient fill via `Brush.verticalGradient` using monotonically non-decreasing normalized color stops in `[0f, 1f]` mapped onto the effective Y-axis range (`[yAxisMin, yAxisMax]` when explicit valid bounds are provided, otherwise `[minVal, maxVal]`) within `[verticalPaddingPx, height - verticalPaddingPx]` (`maxVal -> 0f` top, `minVal -> 1f` bottom for standard metrics).
  - **REQ-TRK-082.2.3** (*Multi-Color Historical `Brush.verticalGradient` Zone Curve & Terminal Dot — Clause 3*): When `graphColor == "DYNAMIC_ZONE"` and valid zone threshold stops are available, `SensorSparklineView.kt` SHALL render the terminal dot in the zone color corresponding to the latest sample (`samples.last()`).
  - **REQ-TRK-082.2.4** (*Multi-Color Historical `Brush.verticalGradient` Zone Curve & Terminal Dot — Clause 4*): `EditSensorFieldDialog.kt` / `EditSensorFieldViewModel.kt` SHALL expose `"DYNAMIC_ZONE"` strictly for `HR`, `POWER` family (excluding `POWER_TO_WEIGHT`), `HRV_DFA_A1`, and `W_PRIME_BAL` (`isDynamicZoneSupported`).
  - **REQ-TRK-082.2.5** (*Multi-Color Historical `Brush.verticalGradient` Zone Curve & Terminal Dot — Clause 5*): `EditSensorFieldDialog.kt` / `EditSensorFieldViewModel.kt` SHALL provide representative 5/7/3-zone stops via `resolvePreviewSparklineZoneThresholds` to its `SensorSparklineView` preview whenever `uiState.graphColor == "DYNAMIC_ZONE"`.
  - **REQ-TRK-082.2.6** (*Multi-Color Historical `Brush.verticalGradient` Zone Curve & Terminal Dot — Clause 6*): Dynamic-zone threshold mappings SHALL cover Heart Rate (`SensorType.HR`, 4 `HR_RUN`/`HR_BIKE` cutoffs mapping ascending values across `TTColor.Zone1`..`TTColor.Zone5`) and Power (`SensorType.POWER` family excluding `POWER_TO_WEIGHT`, 6 `PWR_BIKE` cutoffs mapping ascending values across `TTColor.Zone1`..`TTColor.Zone7`).
  - **REQ-TRK-082.2.7** (*Multi-Color Historical `Brush.verticalGradient` Zone Curve & Terminal Dot — Clause 7*): `SensorType.POWER_TO_WEIGHT` (W/kg) SHALL be guarded against raw Watt cutoffs and excluded from `PWR_BIKE` gradient stops.
  - **REQ-TRK-082.2.8** (*Multi-Color Historical `Brush.verticalGradient` Zone Curve & Terminal Dot — Clause 8*): For `HRV DFA α1` (`SensorType.HRV_DFA_A1`) or any thresholds with `invertedPolarity == true`, `SensorSparklineView.kt` SHALL invert the canvas Y-axis coordinate mapping (`currentY = verticalPaddingPx + ((value - minVal) / range) * usableHeight`) and map higher aerobic values (`alpha1 > t1`) to `TTColor.Zone2` (green, bottom / `stop = 1f`), middle values (`t2 <= alpha1 <= t1`) to `TTColor.Zone3` (orange), and lower anaerobic values (`alpha1 < t2`) to `TTColor.Zone4` (red, top / `stop = 0f`) across both dynamic-zone and fixed-color modes (`ATT-8436`).
  - **REQ-TRK-082.2.9** (*Multi-Color Historical `Brush.verticalGradient` Zone Curve & Terminal Dot — Clause 9*): `SensorSparklineView.kt` SHALL suppress dynamic zone coloring (falling back to solid `lineColor`) whenever `hrvSignalQualityStatus` is `SMOOTHED_STREAM` or `QUANTIZED_SYNTHETIC` (consistent with `HrvZoneIndicator`).
  - **REQ-TRK-082.2.10** (*Multi-Color Historical `Brush.verticalGradient` Zone Curve & Terminal Dot — Clause 10*): **W' Balance (`SensorType.W_PRIME_BAL`, `ATT-9726`)**: 4 ascending cutoffs `listOf(0.10f, 0.25f, 0.50f, 0.80f) * totalWPrimeKj` mapping ascending kJ values across `listOf(TTColor.Zone5, TTColor.Zone4, TTColor.Zone3, TTColor.Zone2, TTColor.Zone1)` with `invertedPolarity = false` (100% full tank at top in Lime, 0% empty tank at bottom in Violet) and `useThemeStrokeContrast = true` (`TTColor.Zone1StrokeLight..Zone5StrokeDark` for Light/Dark/AMOLED contrast); live `W_PRIME_BAL` sparklines SHALL pass fixed Y-axis bounds `yAxisMin = 0f, yAxisMax = totalWPrimeKj` (guarded against `totalWPrimeKj <= 0` or non-finite, and omitted on synthetic `DEFAULT_PREVIEW_SPARKLINE_SAMPLES` standby placeholders) so remaining tank height matches actual `0%–100%` fill level across both `"DYNAMIC_ZONE"` and fixed-color modes.
  - **REQ-TRK-082.3.1** (*Dark/AMOLED Zone 7 Contrast*): When `TTColor.Zone7` (`#000000`) appears on a dark or AMOLED surface (`TelemetryGraphColor.isDarkSurface(colorScheme) == true`), `SensorSparklineView.kt` SHALL substitute a high-contrast dark-surface zone color (e.g., `colorScheme.onSurface`) so Zone 7 segments and terminal dots remain legible.
  - **REQ-TRK-082.3.2** (*Theme Stroke Contrast Mapping*): When `useThemeStrokeContrast == true`, `SensorSparklineView.kt` SHALL map `Zone1..Zone5` via `TTColor.resolveZoneStrokeContrast` (`Zone1StrokeLight..Zone5StrokeDark`).
  - **REQ-TRK-082.3.3** (*Degenerate Input Solid-Line Fallback*): `SensorSparklineView.kt` SHALL fall back gracefully to solid `lineColor` (zero divide-by-zero or invalid gradient stop errors) whenever `samples.size == 1`, `range == 0f` (`minVal == maxVal`), `isPlaceholder == true`, invalid/non-positive explicit Y bounds, or zone threshold stops are null/empty.
  - **REQ-TRK-082.4** (*Visual Compose Screenshot Verification*): Robolectric Compose screenshot tests and live `emulator-5554` verification SHALL capture `docs/engineering/walkthroughs/img/ATT-7761_dynamic_zone_sparkline.png`, `docs/engineering/walkthroughs/img/ATT-9726_wprime_sparkline_preview.png`, and `docs/engineering/walkthroughs/img/ATT-9726_wprime_sparkline.png` verifying Light and Dark/AMOLED rendering across HR (5-zone), Power (7-zone including Zone 7 dark contrast), HRV DFA α1 (inverted polarity), W'bal (5-zone fixed `0–100%` Y-axis + `EditSensorFieldDialog` preview), decoupled fixed-color + `showTextColor = true`, and placeholder/flat-line fallbacks against the 4-point visual checklist.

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

### REQ-SEN-043: Cross-Session Sport-Lock Reset, Explicit Auto Unlock & Observed-Only Session `GCData` Hygiene (`ATT-10471`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SEN-043`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-003`, `SYSREQ-TRK-006`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `BANALService.java`, `MySensorManager.java`, `TrackerService.java`, `TrainingApplication.java`, `BANALServiceRepository.kt`, `ControlTrackingViewModel.kt`, `ControlTrackingScreen.kt`, `SportTypeSelector.kt`, `TrackingTabsScreen.kt`, `MorningHrvCheckViewModel.kt`, `values*/strings_cockpit.xml`
- **Localization Parity**: `1` new accessibility string (`sport_type_lock_tap_to_auto_cd`) across all `9` locales (`values*/strings_cockpit.xml`)
- **Rationale**: Retaining a manual sport lock indefinitely across the app process lifetime and never resetting accumulated sensor metadata between sessions allows a pre-HRV or prior-workout selection (such as `RUN` with a Polar Verity Sense HRM) to filter out cycling wheel sensors, misclassify subsequent workouts, disable bike auto-pause, trigger false vehicle alerts, and write phantom `'H'` flags into `WorkoutSummaries.GC_DATA` despite zero recorded HR samples (`ATT-10471`).
- **Description**:
  - **REQ-SEN-043.1** (*Workout-Boundary & Abort Sport-Lock Reset*): Upon workout completion or tracking abort, the tracking lifecycle SHALL clear any active manual sport lock (returning sport resolution to automatic detection, resetting stale peak activity-type state, refreshing indoor mode for the auto-resolved sport, and invalidating any in-flight asynchronous sport-metadata lookup) while preserving intentional pre-start and in-workout manual sport selections for the current workout.
  - **REQ-SEN-043.2** (*Morning HRV Check Exit Sport-Lock Release*): When a Morning HRV Check screen exits while no workout is active or paused, the system SHALL release any active manual sport lock so a pre-HRV sport selection cannot persist into a subsequent workout.
  - **REQ-SEN-043.3** (*Explicit Auto Sport Reset & Lock Indicator*): The system SHALL allow explicit unlocking of manual sport selection back to automatic detection without restarting the application—via direct service/repository unlock operations (including non-positive sport IDs or null sport type) and by re-tapping the currently locked sport item on the tracking control screen, which displays a visual lock indicator while manually locked—while preserving explicit `OTHER` selection as a locked Tier-1 sport choice.
  - **REQ-SEN-043.4** (*Session-Bounded Accumulated Sensor Metadata Reset*): Upon accumulator reset between sessions, the sensor manager SHALL reset its session-accumulated sensor set and accumulated `GCData` mask strictly to currently bound live sensors (dispatching value updates outside its monitor lock) so disconnected sensors from prior sessions cannot leak into subsequent sessions.
  - **REQ-SEN-043.5** (*Observed-Sample `GCData` Finalization Parity*): When finalizing a live workout session, the tracker SHALL derive the persisted `WorkoutSummaries.GC_DATA` 11-character mask strictly from sensor types that recorded at least one valid non-null telemetry sample during that workout (retaining the finalization snapshot or service mask fallback only when no live session is present), preventing phantom `'H'` or other sensor flags for sensors with zero recorded samples.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new `REQ-SEN-043` complementing `REQ-FIL-030`, `REQ-FIL-046`, `REQ-TRK-030.2`, `REQ-TRK-035.3`, and `REQ-TRK-084.1`.
2. *Historical Origin & Commit Trace*: `ATT-3986` (`0bf6fb05`), `ATT-4099` (`aa0e9097`), `ATT-8578` (`REQ-TRK-084`), `ATT-8891` (`REQ-FIL-030`), `ATT-9695` (`REQ-FIL-046`).
3. *Root Reason for Existing Formulation*: Bare `RESET_ACCUMULATORS_INTENT` executes at workout start and must preserve pre-start manual/route selection; locked `BSportType.UNKNOWN` distinguishes explicit `OTHER` (`SportContextHint.OTHER`); `liveSession == null` snapshot fallback supports legacy finalization tests.
4. *Preservation of Core Invariants*: Preserves pre-start/in-workout manual selection, Tier-1 explicit `OTHER` lock, outside-lock sensor dispatch (`REQ-SEN-021.3`), `FINISHED = 1` first-commit isolation (`REQ-TRK-030.1`), `getAccumulatedSensorTypeSet()` registration visibility (`REQ-TRK-030.2`), and `liveSession == null` snapshot fallback (`REQ-TRK-035.3`).

**Acceptance Criteria (Given-When-Then)**:
• *Given* manual sport lock `RUN` active during a workout, *When* the workout finishes or aborts, *Then* `isUserSportLocked()` returns `false` and bike sensor discovery is unfiltered, whereas selecting `RUN` pre-start and starting tracking preserves the lock for the current workout.
• *Given* manual sport lock `RUN` active before opening Morning HRV Check in `READY`, *When* Morning HRV Check exits, *Then* the sport lock resets to automatic detection while active/paused workouts remain unaffected.
• *Given* a manual sport lock active on the tracking control screen, *When* the user re-taps the locked sport item or invokes the unlock API, *Then* manual lock clears to automatic detection and the lock indicator hides without restarting the process, while tapping `Other` from Auto locks Tier-1 `OTHER`.
• *Given* an HRM connected during a prior HRV check and disconnected before a workout that records `0` HR samples, *When* accumulators reset and the workout finalizes, *Then* stale `'H'` is absent from both `MySensorManager` accumulated state and persisted `WorkoutSummaries.GC_DATA`.

### REQ-CON-076: HRM-Scoped Paired Device Search for Morning HRV Check & Active-Queue Reprioritization (`ATT-10470`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-CON-077`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-002`, `SYSREQ-TRK-012`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `MorningHrvCheckViewModel.kt`, `BANALServiceRepository.kt`, `BANALService.java`, `DeviceManager.java`, `PairedDeviceSearchQueuePlanner.kt`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Opening Morning HRV Check previously triggered an unscoped paired-device search across all paired cycling and running sensors, delaying Heart Rate Monitor (Polar H10 / Polar Verity Sense / generic BLE & ANT+ HRM) connection behind unreachable bike sensors and forcing athletes to manually lock `RUN` as a workaround (`ATT-10470`).
- **Description**:
  - **REQ-CON-076.1** (*HRM-Scoped Morning HRV Search Dispatch & Cold-Bind Delivery*): When Morning HRV Check initializes, the system SHALL request a paired-device search scoped strictly to `DeviceType.HRM` (via an optional device-type filter extra on `REQUEST_START_SEARCH_FOR_PAIRED_DEVICES`, with a cold-bind pending request replayed once upon service connection, cancelled by any subsequent unscoped search request, and cleared on unbind, force-unbind, disconnect, or late-unbind rejection) without mutating any global `BANALService` user-selected sport lock and without altering unscoped paired-device search for normal workouts or guided HRV ramp tests (`HrvRampTestViewModel`).
  - **REQ-CON-076.2** (*Idle Scoped Paired Device Creation, Free-Tier Quota & BLE Target Isolation*): When `DeviceManager` executes a device-type-scoped paired search while idle, it SHALL instantiate, enqueue, and open shared `BleScanCoordinator` paired-search targets strictly for paired BLE and ANT+ devices matching the requested `DeviceType` (filtering non-matching records before Free-tier quota evaluation and counting only matching or actively receiving devices toward Free-tier scoped quota so unreachable non-matching sensors cannot block paired HRM creation), regardless of any global workout sport selection, while leaving already-connected non-matching devices undisturbed.
  - **REQ-CON-076.3** (*Active-Search Reprioritization, Evicted Teardown & BLE Target Refresh*): When a device-type-scoped paired search arrives while a search is already active (e.g. immediately after app startup), `DeviceManager` SHALL instantiate any missing paired devices of the requested `DeviceType`, reprioritize `mSearchQueue` under its strict lock order (`mRemoteDeviceLifecycleLock -> mSearchQueue`) without tearing down an in-flight peripheral search—evicting queued never-connected non-matching devices (removing them from `mMyRemoteDevices`/`mMyRemoteDeviceTries` and shutting them down outside locks), clamping a non-matching currently searching device's remaining tries to `1`, seeding/refreshing remaining tries if the currently searching device already matches `filterDeviceType`, placing unconnected matching devices at the head of `mSearchQueue` in `TrackingMode.READY`/`IDLE` (or promoting matching devices without evicting active-workout sensors in `TRACKING`/`PAUSED`), and refreshing `BleScanCoordinator` paired-search targets outside locks without consuming scan quota when existing scan coverage already includes the active targets.
  - **REQ-CON-076.4** (*Unscoped Widening, Preservation & Safe Intent Extra Parsing*): When `REQUEST_START_SEARCH_FOR_PAIRED_DEVICES` omits the device-type filter extra or specifies `DeviceType.ALL` / an unrecognized token (parsed exception-free via `DeviceType.fromPersistedNameOrNull`), `BANALService` and `DeviceManager` SHALL execute standard unscoped multi-sensor paired search—preserving fast-path early return when an unscoped search is already active (`mActiveSearchDeviceTypeFilter == null`), while actively widening an in-progress scoped search (`mActiveSearchDeviceTypeFilter != null`) by clearing the active filter, instantiating and enqueueing missing paired sensors behind active matching devices, and refreshing `BleScanCoordinator` coverage.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new `REQ-CON-076` complementing `REQ-CON-051` (search-queue progression), `REQ-CON-070` (`BleScanCoordinator` paired sessions), `REQ-CON-075` (Main-Looper search dispatch), `REQ-SEN-043` (sport-lock non-mutation/reset), and `REQ-SET-084.7` (Free-tier clamping).
2. *Historical Origin & Commit Trace*: `ATT-10433` (`470b5360`), `ATT-10474` (`bc57b505`), `ATT-10471` (`8c71145f`).
3. *Root Reason for Existing Formulation*: Unscoped `startSearchForPairedDevices()` served general workout startup where all sport-compatible peripherals should connect, and early-returned while searching to avoid redundant DB queries.
4. *Preservation of Core Invariants*: Preserves unscoped workout and `HrvRampTestViewModel` multi-sensor discovery, `mRemoteDeviceLifecycleLock -> mSearchQueue` lock hierarchy with zero BLE/ANT+ IPC under locks, active connected devices (`isReceivingData() == true`), zero global sport-lock mutation, and `DeviceManagerSearchQueueTest` unscoped early-return semantics.

**Acceptance Criteria (Given-When-Then)**:
• *Given* paired bike sensors (`BIKE_SPEED`, `BIKE_POWER`, `BIKE_RADAR`) and paired HRM devices (BLE/ANT+), *When* Morning HRV Check opens while `DeviceManager` is idle (regardless of global sport `BIKE`, `RUN`, or Auto), *Then* only paired `DeviceType.HRM` devices are instantiated, enqueued, and passed to `BleScanCoordinator`, zero bike/run sensors are searched, and `isUserSportLocked()` remains unchanged.
• *Given* an unscoped startup search already running on a `BIKE_SPEED` sensor with `BIKE_POWER`, `BIKE_RADAR`, and `HRM` queued in `TrackingMode.READY`, *When* Morning HRV Check dispatches an HRM-scoped search, *Then* queued bike sensors are evicted, the in-flight `BIKE_SPEED` tries clamp to `1`, and paired `HRM` moves to the head of `mSearchQueue` (whereas in `TRACKING`/`PAUSED`, `HRM` is promoted to the head while workout sensors remain queued behind it).
• *Given* a Free-tier profile with a paired bike sensor ordered before a paired HRM in `Devices.db` and `0` active remote devices, *When* an HRM-scoped search executes, *Then* the bike sensor is skipped before quota evaluation and the paired HRM is instantiated and searched.
• *Given* normal `ControlTracking` or `HrvRampTestViewModel` search initiation without a device-type filter extra, *When* `REQUEST_START_SEARCH_FOR_PAIRED_DEVICES` is received, *Then* full unscoped paired-device discovery runs identically to prior behavior.

### REQ-SEN-044: Foot Pod Auto-Calibration (Online & Post-Workout ERTS), Per-Shoe Factor with Sensor Fallback & History Chart (`ATT-10477`, `ATT-10541`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SEN-044`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-004`, `SYSREQ-TRK-010`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `BANALService.java`, `FootPodCalibrator.kt`, `RawFootPodDistanceProvider.kt`, `ANTRunSpeedDevice.java`, `BTLERunSpeedDevice.java`, `FootPodCalibrationSessionCoordinator.kt`, `FootPodPostWorkoutCalibrator.kt`, `FootPodCalibrationRecord.kt`, `FootPodCalibrationStore.kt`, `ItpmsLocationBridge.kt`, `PostWorkoutFinalizer.kt`, `ErtsPostWorkoutRecomputer.kt`, `DevicesDatabaseManager.java`, `EquipmentDbHelper.java`, `EquipmentRepository.kt`, `EquipmentReconciliationHelper.kt`, `DeviceData.kt`, `RawDeviceDataProvider.kt`, `DeviceDataRepository.kt`, `EditDeviceViewModel.kt`, `EditDeviceDialog.kt`, `FootPodCalibrationSection.kt`, `FootPodCalibrationHistoryChart.kt`, `EquipmentViewModel.kt`, `EquipmentTabsScreen.kt`, `EditEquipmentDialog.kt`, `Color.kt`, `values*/strings_footpod.xml`
- **Localization Parity**: `14` new strings across all `9` locales (`values*/strings_footpod.xml`; `0` inline Unicode emojis; indexed format specifiers)
- **Rationale**: Uncalibrated ANT+ and BLE running Foot Pods (`DeviceType.RUN_SPEED`) exhibit shoe- and stride-dependent scale error (~2–5%) that varies across shoes and midsole wear. Extending the proven bike wheel auto-calibration, history persistence, and Compose visualization paradigm to Foot Pods provides drift-free pace/distance without manual track calibration while handling dense forest canopy via post-workout ERTS refinement (`ATT-10477`).
- **Description**:
  - **REQ-SEN-044.1** (*Gated Scalar Kalman Calibrator & Glitch-Free Raw Pod Distance*): The system SHALL estimate a dimensionless foot pod scale factor `k` clamped to `[0.75, 1.30]` (default `1.0`) from `z = Δs_3D / Δd_pod_raw` via a pure-Kotlin scalar Kalman filter (`FootPodCalibrator`) with GNSS-accuracy-scaled variance `R`, gating out walking (`cadence < 65 spm` or `speed < 1.5 m/s`), steep slopes (`|slope| > 3.5%`), turns (`|yawRate| >= 4.0 deg/s` or bearing rate `>= 4.0 deg/s`), short intervals (`< 45.0 m`), poor online GNSS (`> 15.0 m`), and ratio outliers (`z !in [0.65, 1.45]`), while integrating incremental raw pod distance independently of `mCalibrationFactor` in `ANTRunSpeedDevice` and `BTLERunSpeedDevice` so calibration never chases its own updates and mid-run `CALIBRATION_FACTOR_CHANGED` broadcasts never cause distance jumps or drops.
  - **REQ-SEN-044.2** (*Online Live Calibration & Post-Workout ERTS Refinement*): During outdoor running sessions (`TrackingMode.TRACKING`, non-indoor) and upon post-workout `ErtsPostWorkoutRecomputer` completion when Auto-Calibrate is enabled, the system SHALL execute online pre-EKF GNSS calibration (`ONLINE_GNSS`, emitting `BANALService.CALIBRATION_FACTOR_CHANGED` on convergence and flushing at workout finalization) and post-workout ERTS 3D-track refinement (`POST_WORKOUT_ERTS`, reconstructing raw pod deltas via the timestamped calibration timeline under identical running/cadence/slope/curvature gates).
  - **REQ-SEN-044.3** (*Per-Shoe `(deviceId, equipmentId)` Persistence, Sensor Fallback, Auto-Calibrate Guard & Atomic Reconciliation*): The persistence layer SHALL symmetrically migrate `Devices.db` (`DB_VERSION = 19`, adding `footPodAutoCalibrate int DEFAULT 1` whose `OFF` state blocks all online/post-workout overwrites and auto history) and `Equipment.db` (`DB_VERSION = 7`, adding `FootPodCalibrationFactors` and nullable-`equipment_id` `FootPodCalibrationHistory`), resolving and persisting `(deviceId, equipmentId)` with automatic `CALIBRATION_FACTOR_CHANGED` sync on running-shoe link/switch/run start, falling back to `Devices.db` `calibrationFactor` (`equipment_id = NULL` history) when unlinked, atomically migrating/merging shoe factors and history inside `EquipmentReconciliationHelper` Phase 2, and cascading cleanup on equipment or device deletion.
  - **REQ-SEN-044.4** (*Foot Pod Device Settings Controls*): In `EditDeviceDialog` for `DeviceType.RUN_SPEED`, `FootPodCalibrationSection` SHALL expose an Auto-Calibrate toggle (default `ON`), active calibration scope subtitle (linked shoe vs sensor fallback), locale-aware manual factor editor (`parseLocaleDecimal` + calculator), and Reset (`1.000`) action staged in `EditDeviceViewModel` draft and persisted strictly on Save (recording `MANUAL_OVERRIDE` / `MANUAL_RESET` and dispatching `CALIBRATION_FACTOR_CHANGED`, with zero writes on Cancel).
  - **REQ-SEN-044.5** (*Compose Calibration Factor History Chart & 9-Locale Parity*): `FootPodCalibrationHistoryChart` SHALL render chronological calibration factor progression with auto-scaled `%.3f` Y-axis ticks, a dashed `1.000` baseline reference line, current converged factor with `%` delta vs `1.000`, localized non-overlapping X-axis date ticks, and `TTColor`-tokenized source markers/legend across Light, Dark, and AMOLED themes in both `EditEquipmentDialog` (running shoes with recorded history) and `EditDeviceDialog` (`DeviceType.RUN_SPEED`), backed by 9-locale `values*/strings_footpod.xml` parity (`0` inline Unicode emojis, indexed format specifiers).
  - **REQ-SEN-044.6** (*Lifecycle-Safe Foot Pod Coordinator Startup, Reset & Teardown — `ATT-10541`*): During `BANALService` startup, session accumulator reset, and teardown (including when invoked on an unattached service context or when the foot pod calibration coordinator has not yet been initialized), `BANALService` SHALL complete sport-state clearing and receiver lifecycle operations without throwing uncaught exceptions or cold-instantiating an uninitialized coordinator, while stopping and resetting any already-initialized coordinator instance.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: `REQ-SEN-044` (amending `REQ-SEN-044` with `REQ-SEN-044.6` for `ATT-10541` per §5.14; originally extending bike wheel calibration & history `REQ-FIL-010`, `REQ-SEN-030`, `REQ-SEN-033`, `REQ-SEN-038`, `REQ-SEN-040`, `REQ-STB-048.3`, `REQ-UI-2799.2` to `DeviceType.RUN_SPEED`).
2. *Historical Origin & Commit Trace*: `ATT-10477` (`770c7987`, `BANALService` lifecycle ownership for `FootPodCalibrationSessionCoordinator`), `ATT-131` (`REQ-FIL-010`), `ATT-7753`/`ATT-8422`/`ATT-9951`/`ATT-10036` (`REQ-SEN-030`/`033`/`038`), `ATT-10034` (`REQ-SEN-040`), `ATT-10135` (`REQ-STB-048.3`), `ATT-8125` (`REQ-UI-2799.2`).
3. *Root Reason for Existing Formulation*: Service-level pre-EKF raw GNSS delivery and `BANALService` coordinator lifecycle ownership work when `MainActivity` is unbound and prevent coroutine leaks on destroy; single-tx `Equipment.db` Phase 2 reconciliation avoids cross-DB deadlocks; draft-only `EditDeviceDialog` Save/Cancel prevents partial persistence.
4. *Preservation of Core Invariants*: Preserves all `REQ-SEN-044.1`–`.5` calibration/persistence/UI behavior, normal attached `BANALService` `startObserving()`/`syncActiveFactorsAsync()`/`stopObservingAndReset()` execution, `REQ-SET-147.1` off-Main DB teardown guarantees, bike wheel/iTPMS workflows, `ErtsPostWorkoutRecomputer` immutability, `EditDeviceDialog` Cancel zero-write contract, `DatabaseSchemaRegistry` parity, and all monolith ceilings.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a paired ANT+ or BLE Foot Pod (`RUN_SPEED`) with Auto-Calibrate `ON` and a linked running shoe, *When* the athlete runs outdoors across qualified flat straight segments, *Then* `FootPodCalibrator` converges `k`, persists `(deviceId, shoeId)` with source `ONLINE_GNSS`, emits `CALIBRATION_FACTOR_CHANGED` without distance spikes, and appends a history entry.
• *Given* a finished outdoor run recorded with a Foot Pod (`RUN_SPEED`), *When* `ErtsPostWorkoutRecomputer` finishes, *Then* `FootPodPostWorkoutCalibrator` refines `k` against the ERTS-smoothed 3D track, persists with source `POST_WORKOUT_ERTS`, and appends a history entry.
• *Given* a Foot Pod with no linked shoe, *When* auto-calibration converges or a run starts, *Then* the factor is read/persisted in `Devices.db` `calibrationFactor` and history is stored with `equipment_id = NULL`.
• *Given* Auto-Calibrate toggled `OFF`, *When* an outdoor run finishes online and post-workout ERTS passes, *Then* neither pass modifies the manual `calibrationFactor` or writes auto history.
• *Given* a running shoe or Foot Pod with recorded history, *When* opening `EditEquipmentDialog` or `EditDeviceDialog`, *Then* `FootPodCalibrationHistoryChart` renders chronological progression with `%.3f` Y-axis, localized date X-axis, `1.000` baseline reference, and current value.
• *Given* steep uphill/downhill (`|slope| > 3.5%`), walking (`cadence < 65` or `speed < 1.5 m/s`), or sharp turns (`|yawRate| >= 4.0 deg/s`), *When* online or post-workout calibration runs, *Then* those intervals are gated out and do not corrupt `k`.
• *Given* a `BANALService` instance with an unattached base context (or uninitialized/throwing `FootPodCalibrationSessionCoordinator`), *When* `onDestroy()`, `onCreate()`, or session accumulator reset executes, *Then* no uncaught exception is thrown, no uninitialized coordinator singleton is cold-instantiated during teardown, any existing coordinator is stopped and reset, and sport-state clearing plus receiver registration/unregistration complete cleanly.

### REQ-SEN-045: Lazy Sensor-Presence Registration & Teardown for ANT+ Foot Pod Calories (`ATT-10482`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SEN-045`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-003`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `ANTRunSpeedDevice.java`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: ANT+ Stride Speed & Distance foot pods that do not emit calorie telemetry (such as the Garmin SDM Foot Pod observed in Workout `8486`) previously triggered unconditional registration of a `0 kcal` `MyIntegerAccumulatorSensor`, polluting `AccumulatedSensors`, 1-Hz sample tables, summaries, and exports with dead zeros and risking masking active calorie sources. Applying Rule 52 lazy sensor-presence registration and symmetric disconnect/shutdown teardown eliminates phantom `CALORIES = 0` streams while preserving full calorie tracking for SDM pods that emit positive calorie counts (`ATT-10482`).
- **Description**:
  - **REQ-SEN-045.1** (*Zero-Emission Suppression & Lazy Registration on Positive Calorie Data*): An ANT+ Stride Speed & Distance foot pod (`DeviceType.RUN_SPEED`) SHALL register `SensorType.CALORIES` into `MySensorManager` strictly upon receiving a valid positive cumulative calorie reading (`0 < cumulativeCalories <= Integer.MAX_VALUE`) rather than during initial sensor registration, ensuring foot pods emitting only zero or absent calorie pages never populate `CALORIES` in `MySensorManager`, `mAccumulatedSensorTypeSet`, workout samples, or summaries and never mask any other active calorie source.
  - **REQ-SEN-045.2** (*Baseline-Accurate Accumulation, Pause Gating & Resume Rehydration*): Upon dynamic registration of `SensorType.CALORIES`, the ANT+ foot pod SHALL accumulate strictly non-negative calorie deltas while respecting active tracking/pause state and preserving resumed `MySensorManager` initial calorie values—accounting for any prior observed zero baseline (`0 -> N` yields `+N` kcal when actively tracking) while anchoring directly on pre-populated non-zero hardware counters (`B -> B + d` yields `+d` kcal without a phantom `+B` jump) and rejecting negative or out-of-range (`> Integer.MAX_VALUE`) calorie payloads.
  - **REQ-SEN-045.3** (*Disconnect Teardown, Session Reset & Post-Shutdown Isolation*): The ANT+ foot pod SHALL enforce symmetric lifecycle teardown for `SensorType.CALORIES`: deactivating, unregistering from `MySensorManager`, removing any dynamically registered calorie sensor, clearing cached zero-baseline state, and rejecting late/buffered calorie callbacks while disconnected (`unregisterSensors()`) until reconnection (`registerSensors()`) so neither late disconnected packets nor reconnect can resurrect `CALORIES` without fresh positive data; clearing cached zero-baseline state on session accumulator reset (`onAccumulatorsReset()`); and ignoring subsequent late calorie callbacks after permanent teardown (`shutDown()`).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new `REQ-SEN-045` targeting `ANTRunSpeedDevice.java`, extending Rule 52 sensor-presence gating (`ATT-4368`), `ANTHeartRateDevice` lazy `RR_INTERVAL` registration (`REQ-CON-027`), and `REQ-SEN-043.4` (`ATT-10471` observed-only `AccumulatedSensors`).
2. *Historical Origin & Commit Trace*: Legacy `ANTRunSpeedDevice.addSensors()` pre-dates Rule 52; `ATT-10477` (`REQ-SEN-044`) updated `ANTRunSpeedDevice` distance calibration without changing `mCaloriesSensor`.
3. *Root Reason for Existing Formulation*: Early ANT+ SDM implementation eagerly registered all 7 `AntPlusStrideSdmPcc` sensors assuming every foot pod populated calorie pages.
4. *Preservation of Core Invariants*: Preserves all 6 core SDM sensors (`CADENCE`, `SPEED_mps`, `PACE_spm`, `DISTANCE_m`, `DISTANCE_m_LAP`, `STRIDES`), `ATT-10477` `RawFootPodDistanceProvider` incremental distance & `mDistanceLock`, `DeviceType.CALORIES -> {RUN_SPEED}`, `ActivityType` `CALORIES` visibility, `BTLERunSpeedDevice` parity, `TrackerService` resume `setInitialSensorValue(CALORIES, ...)`, and `0` DB/UI/string changes.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an `ANTRunSpeedDevice` connected to a Garmin Foot Pod emitting `cumulativeCalories == 0` or no calorie pages, *When* a workout is tracked, *Then* `SensorType.CALORIES` is never registered in `ANTRunSpeedDevice` or `MySensorManager`, `CALORIES` is absent from `getAccumulatedSensorTypeSet()`, and any other active calorie source remains unmasked.
• *Given* an `ANTRunSpeedDevice` connected to an SDM pod emitting valid `cumulativeCalories > 0`, *When* the first positive reading arrives, *Then* `mCaloriesSensor` is dynamically registered and accumulates accurate pause-gated deltas (including `0 -> N` zero-baseline capture, `B -> B + d` non-zero counter anchoring, and resumed `MySensorManager` initial values).
• *Given* a dynamically registered `mCaloriesSensor`, *When* the foot pod disconnects (`unregisterSensors()`) or shuts down (`shutDown()`), *Then* `mCaloriesSensor` is cleanly deactivated, unregistered from `MySensorManager`, and removed from `ANTRunSpeedDevice`, reconnect does not resurrect it until new positive data arrives, and post-shutdown callbacks are ignored.

### REQ-SEN-046: ANT+ HRM Page 4 (`previousHeartBeatEventTime`) Lossless RR Recovery for Single-Packet RF Drops (`ATT-10479`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SEN-046`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-012`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `ANTHeartRateDevice.java`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Real-world Polar H10 ANT+ vs BLE comparison (`2026-12-12_135458`, Workout `8486`) showed every single dropped ANT+ RF packet (`deltaC == 2`) emits `gapBeats = 1`, which `RrArtifactFilter` expands into `2` `ARTIFACT_GAP` beats—amplifying a normal ~5% RF drop rate into ~10% `HRV_ARTIFACT_RATE` and blanking out `HRV_DFA_A1` and `HRV_SDNN` for 96.2% of the workout. Subscribing to ANT+ HRM Page 4 `previousHeartBeatEventTime` enables lossless recovery of beat `N - 1` and beat `N` (`ATT-10479`, refining `REQ-CON-027.4`).
- **Description**:
  - **REQ-SEN-046.1** (*ANT+ Page 4 Subscription & Bidirectional Callback Correlation*): When connecting to an ANT+ heart rate monitor, the ANT+ heart rate driver SHALL subscribe to Page 4 additional data (`previousHeartBeatEventTime`) alongside main heart rate data and correlate both callbacks by exact packet event timestamp (`estTimestamp`) regardless of whether Page 4 arrives immediately before or after the corresponding heart rate data callback, without blocking legacy non-Page-4 monitors.
  - **REQ-SEN-046.2** (*Lossless `deltaC == 2` Two-Beat RR Recovery, Rollover Math & Physiological Bounds*): When a single ANT+ packet is dropped (`deltaC == 2`) and a correlated non-null Page 4 `previousHeartBeatEventTime` yields positive 64.0-second circular interval deltas (`rrPrevMs > 0`, `rrCurrMs > 0`) passing `|(rrPrevMs + rrCurrMs) - totalDeltaMs| <= 2.0 ms`, the ANT+ heart rate driver SHALL emit both recovered beats in chronological order (`(heartBeatCount - 1) & 0xFF` then `heartBeatCount & 0xFF`) with monotonic non-decreasing timestamps, per-beat `[250, 2500] ms` physiological validation, and `RR_INTERVAL` sensor updates from physiologically valid recovered intervals so a 5% single-packet Page 4 RF drop rate keeps rolling `HRV_ARTIFACT_RATE <= 5.0%` with `HRV_DFA_A1` and `HRV_SDNN` populated.
  - **REQ-SEN-046.3** (*Strict Gap Fallback for Absent/Inconsistent Page 4 & Multi-Packet Loss*): Whenever `deltaC == 2` lacks a correlated valid Page 4 timestamp (background Page 1/2/3, legacy monitor, null/stale/mismatched `estTimestamp`, or failed `<= 2.0 ms` sum reconciliation) or whenever `deltaC >= 3`, the ANT+ heart rate driver SHALL preserve `ARTIFACT_GAP` emission (`gapBeats = deltaC - 1`) without emitting fabricated RR intervals and without overwriting `RR_INTERVAL` with multi-beat summed durations.
  - **REQ-SEN-046.4** (*Lifecycle & Reset Hygiene for Cached Page 4 State*): Upon `ZERO_DETECTED`, `> 64 s` dropout re-anchoring, session accumulator reset, sensor unregistration, or device shutdown, the ANT+ heart rate driver SHALL clear all cached Page 4 timestamps and pending `deltaC == 2` state so stale pre-disconnect or pre-reset timestamps cannot trigger false recovery after reconnection or session restart.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines `REQ-CON-027.4` (*ANT+ Beat Count Continuity & Gap Emission*, `docs/requirements/req_tracking_cockpit_part1.md`) targeting `ANTHeartRateDevice.java`.
2. *Historical Origin & Commit Trace*: `ATT-3540` (`98df60c9`, initial beat-count continuity guard), `ATT-7530` (`c54768d2`, disconnect teardown), `ATT-8706` (`7dcca5e7`, monotonic drift guard & physiological `[250, 2500] ms` bounds).
3. *Root Reason for Existing Formulation*: Without Page 4 `previousHeartBeatEventTime`, any `deltaC >= 2` only exposed the summed duration across multiple beats; emitting that sum would inject false bradycardia spikes into `RR_INTERVAL` and corrupt HRV metrics.
4. *Preservation of Core Invariants*: Preserves `deltaC == 0` duplicate rejection, `deltaC == 1` continuity, `> 64 s` dropout reset, `ARTIFACT_GAP` fallback on `deltaC >= 3` or unvalidated `deltaC == 2`, zero summed-delta emission to `RR_INTERVAL`, and zero changes to `BTLEHeartRateDevice`, `DeviceManager` RR arbitration, or `RrArtifactFilter`.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an ANT+ HRM stream where 1 packet is dropped (`deltaC == 2`) and the next received packet is a Page 4 packet with valid `previousHeartBeatEventTime` (arriving either before or after `onNewHeartRateData` with matching `estTimestamp`, including across 64.0 s event-time and 8-bit `255 -> 0 -> 1` beat-counter rollovers), *When* `ANTHeartRateDevice` processes the packet, *Then* both `RR_{N-1}` and `RR_N` are emitted in chronological order as `ARTIFACT_NORMAL` beats with `gapBeats == 0`, monotonic timestamps, and `RR_INTERVAL` updated to `round(rrCurrMs)`.
• *Given* an ANT+ HRM stream with 5% single-packet RF drops on Page 4 packets feeding `PerDeviceHrvController` / `HrvRollingEngine`, *When* rolling HRV metrics evaluate, *Then* `HRV_ARTIFACT_RATE` remains `<= 5.0%` and `HRV_DFA_A1` and `HRV_SDNN` remain populated.
• *Given* `deltaC == 2` without Page 4 (legacy HRM or background Page 1/2/3), with null/stale/mismatched Page 4 timestamp, or `deltaC >= 3`, *When* `ANTHeartRateDevice` processes the packet, *Then* it emits `ARTIFACT_GAP` (`gapBeats = deltaC - 1`) and leaves `RR_INTERVAL` unchanged.
• *Given* cached Page 4 or pending `deltaC == 2` state followed by `ZERO_DETECTED`, `> 64 s` dropout, `onAccumulatorsReset()`, `unregisterSensors()`, or `shutDown()`, *When* subsequent packets arrive, *Then* no stale Page 4 state is reused.

### REQ-SEN-047: Carriage-Aware & Trajectory-Course Curvature Gating for Foot Pod Auto-Calibration (`ATT-10546`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SEN-047`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-003`, `SYSREQ-TRK-010`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `FootPodCalibrator.kt`, `PhoneCarriageMode.kt`, `ItpmsLocationBridge.kt`, `FootPodCalibrationSessionCoordinator.kt`, `FootPodPostWorkoutCalibrator.kt`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Real-world 9.0 km trail run `2026-12-14_164520` (Workout `8490`, Pixel 10, `RUN_WAIST_HIP` `94.8%`, Garmin ANT+ `Run Pod 1`, `Saucony Trail`) failed to converge or persist any foot-pod calibration factor (`0` rows in `FootPodCalibrationFactors` & `FootPodCalibrationHistory`, `3` updates / `139.9 m` vs `85` updates / `3,930.2 m` on ERTS bearing) because both online and post-workout passes fed raw body-mounted `WORLD_YAW_RATE_radps` (`31.0%` of steps `>= 4.0 deg/s` from pelvic counter-rotation) into `FootPodCalibrator`'s hard `4.0 deg/s` 45 m reset gate (`ATT-10546`, refining `REQ-SEN-044.1`/`.2`).
- **Description**:
  - **REQ-SEN-047.1** (*Multi-Second Unwrapped Trajectory Course-Change Rate & Low-Speed Noise Isolation*): When estimating foot-pod calibration curvature without a trusted chassis yaw-rate input, the foot-pod calibrator SHALL compute turn rate from an unwrapped multi-second trajectory bearing window (`>= 3.0 s` nominal span once warmed up, falling back to elapsed span on initial segment samples) that handles `±180°` and `0°/360°` wrap-around without discontinuity, rejects sustained curves `>= 4.0 deg/s` and fast `>= 180°` U-turns without aliasing, absorbs single-sample GNSS heading jitter on straight running segments without prematurely wiping the `45.0 m` accumulator, and clears bearing history on pauses, time gaps, or sub-running speeds (`< 1.5 m/s`) while preserving explicit chassis yaw-rate precedence when provided.
  - **REQ-SEN-047.2** (*Carriage-Aware Online Yaw Gating & Body-Mount Immunity*): During online outdoor tracking with an auto-calibrate-enabled `RUN_SPEED` foot pod, the online calibration pipeline SHALL resolve the active phone carriage regime (`ACTIVITY_AND_CARRIAGE_MODE`) and suppress raw 1-Hz body-mounted IMU `WORLD_YAW_RATE_radps` across all non-rigid carriage modes (`RUN_WAIST_HIP`, `RUN_BICEP_ARM`, `RUN_HANDHELD`, `BIKE_FRONT_POCKET`, `BIKE_JERSEY_BACK`, `WALKING_TRANSITION`, `STATIONARY`, and pre-convergence `UNKNOWN`) in favor of trajectory course-change gating so realistic running pelvic/body sway (`3–10 deg/s`) on straight segments converges (`>= 5` updates, `>= 400 m`) and persists to `FootPodCalibrationFactors` and `FootPodCalibrationHistory`, while forwarding IMU `WORLD_YAW_RATE_radps` strictly when rigidly chassis-mounted (`BIKE_HANDLEBAR`) and keeping cycling wheel/iTPMS calibration untouched.
  - **REQ-SEN-047.3** (*Post-Workout ERTS Trajectory-Only Curvature Gating, Pass-2 Parity & Field Diagnostics*): During post-workout ERTS foot-pod calibration and ERTS Pass-2 in-memory refinement (`REQ-FIL-086.3`), the post-workout calibrator SHALL gate turns strictly from the ERTS-smoothed trajectory course (`bearingDeg` / chord heading) rather than recorded body-frame `WORLD_YAW_RATE_radps` so trail runs exhibiting `2026-12-14_164520`-class body sway (`31%` of steps `>= 4.0 deg/s`) converge cleanly (`>= 5` updates, `>= 400 m`) and persist both `FootPodCalibrationFactors` and `FootPodCalibrationHistory` for the active running shoe, while emitting structured `Log.i` / `Log.d` diagnostic summaries reporting updates, qualified distance, estimated factor, and convergence status/reason.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines curvature/turn gating semantics of `REQ-SEN-044.1` & `REQ-SEN-044.2` (`FootPodCalibrator.kt`, `FootPodCalibrationSessionCoordinator.kt`, `FootPodPostWorkoutCalibrator.kt`, `ItpmsLocationBridge.kt`) without altering `REQ-SEN-044`'s core Kalman/persistence/UI clauses.
2. *Historical Origin & Commit Trace*: `770c7987` (`ATT-10477`, initial foot-pod auto-calibration modeled on `WheelCircumferenceCalibrator`), `2d95ab65` (`ATT-10478`, ERTS Pass-2 `estimateRefinedFactorInMemory`).
3. *Root Reason for Existing Formulation*: `WheelCircumferenceCalibrator` (`REQ-FIL-010`) relied on `WORLD_YAW_RATE_radps` because bike handlebar phones share rigid chassis yaw; `ATT-10477` reused that input path without distinguishing body-mounted running oscillation from vehicle turns.
4. *Preservation of Core Invariants*: Preserves `WheelCircumferenceCalibrator` & cycling `ItpmsLocationBridge` paths (`0` diff), `FootPodCalibrator` Kalman math & gates (`[0.75, 1.30]`, `>= 5` updates, `>= 400 m`, `var < 5e-4`, `speed >= 1.5 m/s`, `cadence >= 65 spm`, `|slope| <= 3.5%`, `|turnRate| < 4.0 deg/s`), rigid `BIKE_HANDLEBAR` IMU yaw support, `Auto-Calibrate OFF` / idempotency / staleness guards, and `0` DB/UI/string changes.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a runner carrying the phone on their body (`RUN_WAIST_HIP`, `RUN_BICEP_ARM`, `RUN_HANDHELD`, `BIKE_FRONT_POCKET`, or `UNKNOWN`) with an auto-calibrate-enabled `RUN_SPEED` foot pod and natural body yaw sway (`3–10 deg/s`) on straight segments (`>= 2 km`), *When* online calibration executes via `ItpmsLocationBridge` / `FootPodCalibrationSessionCoordinator`, *Then* body-mounted `WORLD_YAW_RATE_radps` is suppressed in favor of multi-second unwrapped GNSS course-change rate and calibration converges (`>= 5` updates, `>= 400 m`) and persists `ONLINE_GNSS` to `FootPodCalibrationFactors` & `FootPodCalibrationHistory`.
• *Given* a completed trail run matching `2026-12-14_164520` (`RUN_WAIST_HIP`, `31%` body `WORLD_YAW_RATE_radps >= 4 deg/s`, `Saucony Trail`, `ERTS/pod = 1.024`), *When* `FootPodPostWorkoutCalibrator` runs post-workout (and during ERTS Pass-2 `estimateRefinedFactorInMemory`), *Then* ERTS trajectory course gating converges cleanly (`>= 5` updates, `>= 400 m`), persists both `FootPodCalibrationFactors` and `FootPodCalibrationHistory` (`POST_WORKOUT_ERTS`), and logs a `Log.i` / `Log.d` diagnostic summary (updates, qualified distance, factor, converged/reason).
• *Given* straight running across `±180°` / `0°↔360°` bearing wrap-around, single-sample GNSS heading jitter, or a stop-and-turn pause followed by straight running, *When* `FootPodCalibrator` processes telemetry without chassis yaw rate, *Then* wrap-around and single-sample jitter do not wipe valid segments, stationary drift does not poison resumption, and sustained turns (`>= 4.0 deg/s`) or rigid `BIKE_HANDLEBAR` yaw (`>= 4.0 deg/s`) remain strictly rejected.

---

## 8. Retired & Superseded Requirements (Traceability Archive)
*Terminal archive preserving 100% `@Req`, `TST-*`, and `SYSREQ-*` traceability for excised capabilities (`[Retired]`) and bug-fix delta requirements consolidated into their owning feature specifications (`[Superseded]`) per `docs/coding_standards.md` §5.14 (`REQ-PRO-161`).*

### REQ-CON-029: Built-in Cycling Radar Traffic Simulator & Scenario Engine [Retired]
- **Retired By**: `ATT-8672`
- **Tests**: `TST-CON-029`
- **System Requirement(s)**: `SYSREQ-TRK-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `RadarState.kt`, `RadarStateRepository.kt`, `RadarLightController.kt`, `RadarSettingsSection.kt`, `AdvancedTuningAccordion.kt`, `AdvancedTuningScreen.kt`, `TrackingTabsScreen.kt`, `EditDeviceDialog.kt`, `BTLERadarDevice.java`, `ANTBikeRadarDevice.kt`, `TrackerService.java`, `TrainingApplication.java`, `strings_radar.xml`
- **Description**: In-app cycling radar traffic simulator (`RadarTrafficSimulator`, `SimulatedRadarDevice`, `RadarScenario`, `RadarSource.SIMULATOR`) permanently excised from production application code and UI in `ATT-8672` following physical hardware availability; developer simulation is served by external `tools/ble_radar_simulator.py`. Preserved in archive strictly for historical `@Req`/`TST-CON-029`/`SYSREQ-TRK-002` traceability.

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

### REQ-CON-037: ANT+ Bike Radar Cold-Start Channel Acquisition and UsbAntService Race Resilience [Superseded]
- **Superseded By**: `REQ-CON-032` (`ATT-9522` feature-structured consolidation)
- **Tests**: `TST-CON-037`
- **System Requirement(s)**: `SYSREQ-TRK-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `AntChannelHelper.kt`, `ANTBikeRadarDevice.kt`, `ANTSearchForNewDevicesEngineMultiDeviceSearch.java`
- **Description**: ANT+ Bike Radar cold-start asynchronous channel acquisition and backoff resilience consolidated into `REQ-CON-032`. Preserved in archive strictly for historical `@Req`, `TST-*`, and `SYSREQ-*` traceability.

### REQ-CON-038: ANT+ Bike Radar Continuous Discovery, Channel Event Re-Opening & ExtendedData SDK Parsing [Superseded]
- **Superseded By**: `REQ-CON-032` (`ATT-9522` feature-structured consolidation)
- **Tests**: `TST-CON-038`
- **System Requirement(s)**: `SYSREQ-TRK-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `AntChannelHelper.kt`, `ANTSearchForNewDevicesEngineMultiDeviceSearch.java`, `ANTBikeRadarDevice.kt`
- **Description**: ANT+ Bike Radar continuous discovery, channel re-opening, and ExtendedData RSSI extraction consolidated into `REQ-CON-032`. Preserved in archive strictly for historical `@Req`, `TST-*`, and `SYSREQ-*` traceability.

### REQ-CON-039: ANT+ Bike Radar Shutdown Cleanup, MainLooper Thread Serialization & Channel-Close Reconnect [Superseded]
- **Superseded By**: `REQ-CON-032` (`ATT-9522` feature-structured consolidation)
- **Tests**: `TST-CON-039`
- **System Requirement(s)**: `SYSREQ-TRK-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ANTBikeRadarDevice.kt`
- **Description**: ANT+ Bike Radar shutdown cleanup, UI-thread serialization, and channel-close reconnect consolidated into `REQ-CON-032`. Preserved in archive strictly for historical `@Req`, `TST-*`, and `SYSREQ-*` traceability.

### REQ-CON-040: ANT+ Radar Track Identity Continuity, 0-Bin Target Ingestion & Rolling Window Latch Preservation [Superseded]
- **Superseded By**: `REQ-CON-032` (`ATT-9522` feature-structured consolidation)
- **Tests**: `TST-CON-040`
- **System Requirement(s)**: `SYSREQ-TRK-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ANTBikeRadarDevice.kt`, `RadarWindowAggregator.kt`, `BTLERadarDevice.java`
- **Description**: ANT+ Radar track identity continuity, 0-bin target ingestion, and 1,000 ms passing-distance latch consolidated into `REQ-CON-032`. Preserved in archive strictly for historical `@Req`, `TST-*`, and `SYSREQ-*` traceability.

### REQ-CON-042: Radar Application State Preservation During Hardware Packet Ingestion [Superseded]
- **Superseded By**: `REQ-CON-028` (`ATT-9522` feature-structured consolidation)
- **Tests**: `TST-CON-042`
- **System Requirement(s)**: `SYSREQ-TRK-002`
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `BTLERadarDevice.java`, `ANTBikeRadarDevice.kt`, `RadarStateRepository.kt`
- **Description**: Application state preservation (`audioSnoozeState` and `lightMode`) during physical radar packet ingestion consolidated into `REQ-CON-028` (simulator preemption clauses previously retired in `ATT-8672`). Preserved in archive strictly for historical `@Req`, `TST-*`, and `SYSREQ-*` traceability.

### REQ-CON-044: Instance-Isolated Connection State & Multi-Device Gating for BLE & ANT+ Radar [Superseded]
- **Superseded By**: `REQ-CON-041` (`ATT-9522` feature-structured consolidation)
- **Target Release**: `V5.0.0`
- **Tests**: `TST-CON-044`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `BTLERadarDevice.java`, `ANTBikeRadarDevice.kt`, `MyBTLEDevice.java`
- **Description**: Per-instance BLE and ANT+ radar connection qualification and multi-device gating consolidated into `REQ-CON-041`. Preserved in archive strictly for historical `@Req`, `TST-*`, and `SYSREQ-*` traceability.

### REQ-CON-046: Radar `isAutoMode` Preservation Across Telemetry Frames, Simulator & Source Arbitration [Superseded]
- **Superseded By**: `REQ-CON-031` (`ATT-9522` feature-structured consolidation)
- **Target Release**: `V5.0.0`
- **Tests**: `TST-CON-046`
- **System Requirement(s)**: `SYSREQ-TRK-002`, `SYSREQ-TRK-007`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `RadarState.kt`, `RadarStateRepository.kt`, `BTLERadarDevice.java`, `ANTBikeRadarDevice.kt`, `RadarLightController.kt`
- **Description**: Radar `isAutoMode` preservation across telemetry emissions, multi-source failover, and repository reset isolation consolidated into `REQ-CON-031`. Preserved in archive strictly for historical `@Req`, `TST-*`, and `SYSREQ-*` traceability.

### REQ-CON-047: Compact Quick-Switch Sheet & Shared 2-Column RadarLightModeGrid, Button-Matching Icons & Ascending Mode Order [Superseded]
- **Superseded By**: `REQ-CON-031` (`ATT-9522` feature-structured consolidation)
- **Target Release**: `V5.0.0`
- **Tests**: `TST-CON-047`, `TST-CON-048`
- **System Requirement(s)**: `SYSREQ-TRK-002`, `SYSREQ-TRK-007`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `RadarLightModeGrid.kt`, `RadarLightQuickSwitchSheet.kt`, `RadarLightButton.kt`, `RadarLightMode.kt`, `RadarLightController.kt`, `EditDeviceDialog.kt`
- **Description**: Compact non-scrolling Quick-Switch sheet, shared 2-column `RadarLightModeGrid`, and canonical ascending mode cycle order consolidated into `REQ-CON-031`. Preserved in archive strictly for historical `@Req`, `TST-*`, and `SYSREQ-*` traceability.

### REQ-FIL-018: Epoch-Bounded Barometric Calibration & Non-Barometric Column Isolation [Superseded]
- **Superseded By**: `REQ-FIL-016` (`ATT-9522` feature-structured consolidation)
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-018`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-008`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutSamplesDatabaseManager.java`, `WorkoutSummariesDatabaseManager.java`, `WorkoutRepository.kt`, `LiveWorkoutSession.java`, `TrackerService.java`
- **Description**: Epoch-bounded barometric drift calibration, non-barometric column isolation, and Case B dimensional consistency consolidated into `REQ-FIL-016`. Preserved in archive strictly for historical `@Req`, `TST-*`, and `SYSREQ-*` traceability.

### REQ-FIL-019: Post-Workout ERTS Smoother GNSS Fix Gating, Origin Anchoring & Output Sanity Guard [Superseded]
- **Superseded By**: `REQ-FIL-017` (`ATT-9522` feature-structured consolidation)
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-019`, `TST-FIL-025`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-004`
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ErtsPostWorkoutRecomputer.kt`, `ExtendedRtsOdometrySmoother.kt`, `WorkoutSamplesDatabaseManager.java`, `WorkoutSummariesDatabaseManager.java`
- **Description**: Post-workout ERTS smoother nullable GNSS preservation, first-valid-fix origin anchoring, pre-fix polyline exclusion, and output sanity guard consolidated into `REQ-FIL-017`. Preserved in archive strictly for historical `@Req`, `TST-*`, and `SYSREQ-*` traceability.

### REQ-FIL-020: MSL Normalization, Reference Precedence, and Elevation Hysteresis for ATT Fused Altitude [Superseded]
- **Superseded By**: `REQ-FIL-016` (`ATT-9522` feature-structured consolidation)
- **Target Release**: `V5.0.0`
- **Tests**: `TST-FIL-020`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-008`
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `AltitudeAndSlopeDevice_ATTFused.kt`, `SpeedAndLocationDevice.java`
- **Description**: DEM-over-GPS MSL reference precedence, anchor-based elevation hysteresis deadband, and locale-invariant technical identifier consolidated into `REQ-FIL-016`. Preserved in archive strictly for historical `@Req`, `TST-*`, and `SYSREQ-*` traceability.

### REQ-TRK-073: Live 2D Lane-Offset & Vehicle Sizing Radar Edge Overlay [Superseded]
- **Superseded By**: `REQ-TRK-062` (`ATT-9522` feature-structured consolidation)
- **Target Release**: `V5.0.0`
- **Tests**: `TST-TRK-073`, `TST-RAD-006`
- **System Requirement(s)**: `SYSREQ-TRK-006`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `app/src/main/java/com/atrainingtracker/trainingtracker/ui/tracking/radar/RadarEdgeOverlay.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/settings/radar/RadarSettingsSection.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/aftermath/TrackOnMapScreen.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/aftermath/RadarTrafficSummaryCard.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/exporter/writer/FitFileWriter.java`
- **Description**: Live 2D lane-offset mapping, 175 m dynamic rail scaling, vehicle size geometry, close-pass thresholds, aftermath hazard markers, and FIT developer fields consolidated into `REQ-TRK-062`. Preserved in archive strictly for historical `@Req`, `TST-*`, and `SYSREQ-*` traceability.

### REQ-TRK-080: Mid-Workout Process Restart Cockpit Telemetry, Live Map Track & Sparkline Rehydration [Superseded]
- **Superseded By**: `REQ-TRK-078` (`ATT-9522` feature-structured consolidation)
- **Target Release**: `V5.0.0`
- **Tests**: `TST-TRK-080`
- **System Requirement(s)**: `SYSREQ-TRK-013`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `BANALServiceRepository.kt`, `LiveSparklineBuffer.kt`, `WorkoutSamplesDatabaseManager.java`, `WorkoutRepository.kt`
- **Description**: Mid-workout process-restart asynchronous live map track, path-point monotonic merge, and sparkline horizon rehydration consolidated into `REQ-TRK-078`. Preserved in archive strictly for historical `@Req`, `TST-*`, and `SYSREQ-*` traceability.

---

## Change History

| Version | Date | Author | Ticket | Summary |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.139` | 2026-12-15 | Lane 2 Author (`ATT-10541`, `--as agent1`) | `ATT-10541` | Promoted `REQ-SEN-044` (`.1`–`.6`) to `[Verified]` following Gate 3 (`ATT-10572`) PASS + all 4 guardrails (`BANALService.java` `1,457 / 1,500` LoC, `0` new `:app:pmdMain` findings, SWE.3 `banal_service.md` `v1.0.46`), `56/56` Tier-1 targeted & contract PASS across `7` suites (`BanalServiceOffMainDbTest 12/12`, `BANALServiceLifecycleTest 8/8`, `BANALServiceSportInferenceTest 6/6`, `FootPodCalibrationSessionCoordinatorTest 8/8`, `ArchitectureConformanceContractTest 16/16`, `DetailedDesignParityContractTest 3/3`, `InterfaceSignatureDriftContractTest 3/3`), and SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10541/`. |
| `1.0.138` | 2026-12-15 | Lane 2 Author (`ATT-10541`, `--as agent1`) | `ATT-10541` | Amended `REQ-SEN-044` (`[Planned]`, adding `REQ-SEN-044.6` with Chesterton's Fence audit per §5.14, linked to `TST-SEN-044.6`) for lifecycle-safe `BANALService` startup, session accumulator reset, and teardown guarding null base context, zero cold-instantiation on destroy, and fault containment (`N/A - 0 string changes`). |
| `1.0.137` | 2026-12-15 | Lane 2 Author (`ATT-10546`, `--as agent1`) | `ATT-10546` | Promoted `REQ-SEN-047` (`.1`–`.3`) to `[Verified]` following Gate 3 (`ATT-10570`) PASS + all 3 guardrails (`FootPodCalibrator.kt` `364/380`, `PhoneCarriageMode.kt` `262/268`, `ItpmsLocationBridge.kt` `266/275`, `FootPodCalibrationSessionCoordinator.kt` `356/370`, `FootPodPostWorkoutCalibrator.kt` `633/650`), `80/80` Tier-1 targeted & contract PASS across `9` suites (`FootPodCalibratorTest 7/7`, `FootPodCalibrationSessionCoordinatorTest 8/8`, `FootPodPostWorkoutCalibratorTest 5/5`, `ErtsFootPodOdometryHelperTest 2/2`, `ItpmsLocationBridgeAndSyncTest 4/4`, `ErtsPostWorkoutRecomputerTest 32/32`, `ArchitectureConformanceContractTest 16/16`, `DetailedDesignParityContractTest 3/3`, `InterfaceSignatureDriftContractTest 3/3`), SWE.3/SYS doc sync, static analysis baseline PASS, and SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10546/`. |
| `1.0.136` | 2026-12-15 | Lane 2 Author (`ATT-10546`, `--as agent1`) | `ATT-10546` | Added `[Planned]` `REQ-SEN-047` (`.1`–`.3`, linked to `TST-SEN-047` and `SYSREQ-TRK-001`, `SYSREQ-TRK-003`, `SYSREQ-TRK-010`, refining `REQ-SEN-044.1`/`.2` with Chesterton's Fence audit) for multi-second unwrapped trajectory course-change gating, carriage-aware online suppression of body-mounted `WORLD_YAW_RATE_radps`, post-workout ERTS trajectory-only yaw gating + Pass-2 parity, and `Log.i`/`Log.d` diagnostics (`N/A - 0 string changes`). |
| `1.0.135` | 2026-12-14 | Lane 1 Author (`ATT-10479`, `--as agent1`) | `ATT-10479` | Promoted `REQ-SEN-046` (`.1`–`.4`) to `[Verified]` following Gate 3 (`ATT-10542`) PASS, Stage 4 implementation (`ANTHeartRateDevice.java` `584/620` LoC with all 3 Gate 3 guardrails, SWE.3 `banal_service.md` `v1.0.41`), `45/45` Tier-1 targeted PASS across `5` suites (`ANTHeartRateDeviceTest 15/15`, `ANTHeartRateDeviceHrvIntegrationTest 2/2`, `DeviceManagerRrSourceTest 4/4`, `BTLEHeartRateDeviceTest 21/21`, `DetailedDesignParityContractTest 3/3`), `:app:pmdMain` (`0` on `ANTHeartRateDevice.java`), `:app:detekt` PASS, `0` compiler warnings, and SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10479/`. |
| `1.0.134` | 2026-12-14 | Lane 1 Author (`ATT-10479`, `--as agent1`) | `ATT-10479` | Added `[Planned]` `REQ-SEN-046` (`.1`–`.4`, linked to `TST-SEN-046` and `SYSREQ-TRK-001`, `SYSREQ-TRK-012`, refining `REQ-CON-027.4` with Chesterton's Fence audit, compliant with `REQ-PRO-161` `Q1`–`Q5`) for ANT+ HRM Page 4 (`previousHeartBeatEventTime`) lossless single-packet RF drop (`deltaC == 2`) RR recovery, bidirectional callback correlation, 64.0 s / 8-bit rollover math, physiological bounds, strict gap fallback, and lifecycle/reset state hygiene (`N/A - 0 string changes`). |
| `1.0.133` | 2026-12-14 | Lane 3 Author (`ATT-10482`, `--as agent1`) | `ATT-10482` | Promoted `REQ-SEN-045` (`.1`–`.3`) to `[Verified]` following `52/52` Tier-1 targeted unit/contract PASS (`ANTRunSpeedDeviceTest 7/7`, `BTLERunSpeedDeviceTest 5/5`, `FootPodCalibratorTest 5/5`, `DeviceTypeSensorMappingTest 5/5`, `ActivityTypeTest 7/7`, `BanalServiceOffMainDbTest` `ANTRunSpeedDevice` test `1/1`, `ArchitectureConformanceContractTest 16/16`, `DetailedDesignParityContractTest 3/3`, `InterfaceSignatureDriftContractTest 3/3`), `:app:detekt` `0` findings, SWE.3 `banal_service.md` `v1.0.41` parity, and SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10482/`. |
| `1.0.132` | 2026-12-14 | Lane 3 Author (`ATT-10482`, `--as agent1`) | `ATT-10482` | Gate 3 `ATT-10540` Rev 1 refinement of `[Planned]` `REQ-SEN-045.3`: explicitly specified rejecting late/buffered calorie callbacks while disconnected (`unregisterSensors()`) until reconnection (`registerSensors()`). |
| `1.0.131` | 2026-12-14 | Lane 3 Author (`ATT-10482`, `--as agent1`) | `ATT-10482` | Added `[Planned]` `REQ-SEN-045` (`.1`–`.3`, linked to `TST-SEN-045` and `SYSREQ-TRK-001`/`003`) for Rule 52 lazy `SensorType.CALORIES` registration, baseline-accurate pause/resume accumulation, and disconnect/reset/shutdown teardown on `ANTRunSpeedDevice` (`N/A - 0 string changes`). |
| `1.0.130` | 2026-12-13 | Lane 1 Author (`ATT-10477`, `--as agent1`) | `ATT-10477` | Promoted `REQ-SEN-044` (`.1`–`.5`) to `[Verified]` following `100%` targeted unit/migration/UI/contract PASS (`FootPodCalibratorTest`, `FootPodPostWorkoutCalibratorTest`, `FootPodCalibrationDbAndMigrationTest`, `FootPodCalibrationUiAndChartTest`, `BTLERunSpeedDeviceTest`, `DevicesDatabaseManagerMigrationV14..V18Test`, `EquipmentDeduplicationMigrationTest`, `ItpmsCalibrationCarryOverStoreTest`, `ItpmsLocationBridgeAndSyncTest`, `EditDeviceDialogDraftLocaleRotationTest`, `EditDeviceWheelCircumferenceTest`, `TranslationParityTest`, `DatabaseSchemaRegistryParityContractTest`, `SqliteSchemaParityContractTest`, `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`), `Rule 8.5` Light/Dark/AMOLED & `de` `360 dp` `1.3x` PNG inspection, SWE.2/3 doc parity, and SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10477/`. |
| `1.0.129` | 2026-12-13 | Lane 1 Author (`ATT-10477`, `--as agent1`) | `ATT-10477` | Added `[Planned]` `REQ-SEN-044` (`.1`–`.5`, linked to `TST-SEN-044` and `SYSREQ-TRK-001`/`004`/`010`) for dual-stage Foot Pod auto-calibration (online Kalman + post-workout ERTS), glitch-free incremental raw distance on `ANTRunSpeedDevice`/`BTLERunSpeedDevice`, `Devices.db` v19 `footPodAutoCalibrate` + `Equipment.db` v7 per-shoe factor/history & reconciliation migration, `FootPodCalibrationSection` draft controls, and `FootPodCalibrationHistoryChart` in both `EditEquipmentDialog` and `EditDeviceDialog` with 9-locale `strings_footpod.xml` parity. |
| `1.0.128` | 2026-12-13 | Lane 1 Author (`ATT-10470`, `--as agent1`) | `ATT-10470` | Promoted `REQ-CON-076` (`.1`–`.4`) to `[Verified]` following targeted unit/contract verification (`PairedDeviceSearchQueuePlannerTest`, `DeviceManagerSearchQueueTest`, `DeviceManagerQuotaClampingTest`, `BANALServiceLifecycleTest`, `BANALServiceSportInferenceTest`, `BanalServiceOffMainDbTest`, `MorningHrvCheckViewModelTest`, `HrvRampTestViewModelTest`, `ControlTrackingViewModelQuotaTest`, `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`), SWE.3 `banal_service.md` (`v1.0.38`) parity, and `auto_gate.py` SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10470/`. |
| `1.0.127` | 2026-12-13 | Lane 1 Author (`ATT-10470`, `--as agent1`) | `ATT-10470` | Added `[Planned]` `REQ-CON-076` (`.1`–`.4`, linked to `TST-CON-077`, `SYSREQ-TRK-001`/`002`/`012`) for HRM-scoped Morning HRV Check paired-device search, cold-bind delivery, idle BLE/ANT+ target isolation, active-search reprioritization (`READY` vs `TRACKING`/`PAUSED`), and unscoped workout/`HrvRampTestViewModel` preservation (`N/A - 0 string changes`). |
| `1.0.126` | 2026-12-12 | Lane 3 Author (`ATT-10471`, `--as agent1`) | `ATT-10471` | Promoted `REQ-SEN-043` (`.1`–`.5`) to `[Verified]` following `273/273` targeted PASS across `35` suites (incl. `BANALServiceSportInferenceTest`, `MySensorManagerGcDataResetTest`, `TrackerServiceFinalizationTest`, `MorningHrvCheckViewModelTest`, `ControlTrackingViewModelTest`, `SportTypeSelectorUiTest`, `TranslationParityTest`, `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`), Light EN + Dark DE `Rule 8.5` PNG inspection, and SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10471/`. |
| `1.0.125` | 2026-12-12 | Lane 3 Author (`ATT-10471`, `--as agent1`) | `ATT-10471` | Added `[Planned]` `REQ-SEN-043` (`.1`–`.5`, linked to `TST-SEN-043`, `SYSREQ-TRK-001`/`003`/`006`) for workout-boundary/abort & Morning HRV exit sport-lock reset, explicit Auto unlock + inline lock indicator, `MySensorManager` session-bounded accumulated sensor reset, and live-observed `GCData` finalization parity (`1` accessibility string across `9` locales). |
| `1.0.124` | 2026-12-10 | Lane 2 Author (`ATT-10428`, `--as agent1`) | `ATT-10428` | Amended & re-verified `REQ-TRK-062` (`REQ-TRK-062.3.2/.3/.5`, `REQ-TRK-062.4.1–.6`, `REQ-TRK-062.6.2`, `[Verified]`): suppressed `RadarEdgeOverlay` and removed non-interactive disconnected-radar broken-link `RadarStatusBadgePill` across `DISCONNECTED_ERROR`, cleaned orphaned 9-locale `radar_overlay_disconnected`, preserved range-latch reset, active-threat badges, and protocol/audio disconnect invariants (`163/163` targeted PASS across 7 suites + live `emulator-5554` verification & `Rule 8.5` PNGs; `docs/engineering/test_evidence/tickets/ATT-10428/`). |
| `1.0.123` | 2026-12-10 | Lane 2 Author (`ATT-9522`, `--as agent1`) | `ATT-9522` | Pilot feature-structured restructuring (`REQ-PRO-161.4`, Finding `C-08`): grouped all `50` REQs into `7` capability sections + `1` archive section, filled all `13` missing `- **Description**:` fields, split bundled multi-`SHALL` clauses into single-`SHALL` numbered sub-requirements, removed implementation-detail leakage from normative descriptions, formally retired `REQ-CON-029` (`[Retired]`), and consolidated `13` bug-fix delta REQs into owning feature specifications (`[Superseded]`) with `100%` preserved `REQ`/`TST`/`SYSREQ` traceability. |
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
| `1.0.140` | 2026-12-15 | Lane 1 Author (`ATT-10550`, `--as agent1`) | `ATT-10550` | Refined `REQ-TRK-062.1.1` (`[Planned]`, Stage 2): switched `RadarOverlayMath.normalizeRadarRange()` from linear `d / d_max` to strictly distance-monotonic logarithmic mapping $f(d) = \ln(1 + d / 25) / \ln(1 + d_{\max} / 25)$ across Smart Overlay and Compact Strip (`20 m / 175 m ~= 0.28`, `<= 0.04` V1/V2 delta, `NaN`/negative/over-range safe, zero TTC; `N/A - 0 string changes`). |
| `1.0.141` | 2026-12-15 | Lane 1 Author (`ATT-10550`, `--as agent1`) | `ATT-10550` | Promoted `REQ-TRK-062` (`REQ-TRK-062.1.1`) to `[Verified]` (`102/102` Tier-1 targeted & contract PASS across `6` suites: `RadarEdgeOverlayTest 55/55`, `RadarTopDownVehicleMarkerTest 11/11`, `RadarLightQuickSwitchSheetTest 13/13`, `TrackingTabsRadarSmartOverlayUiTest 4/4`, `TrackingTabsFallbackAndPurityUiTest 3/3`, `ArchitectureConformanceContractTest 16/16`; `RadarOverlayMath.kt 444/1,500`, `RadarEdgeOverlay.kt 1,210/1,500`; live `emulator-5554` `APP_PID=12315` `CRASH_LINES=0`; `Rule 8.5` 4 PNGs inspected via `read_file`; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10550/`). |
| `1.0.142` | 2026-12-16 | Lane 1 Author (`ATT-10551`, `--as agent1`) | `ATT-10551` | Refined `REQ-CON-030` (`.3.2`, `.3.3`, `.4.1`–`.4.4`, `[Planned]`, `REQ-PRO-161` `Q1`–`Q5` compliant, with Chesterton's Fence audit) for non-destructive V2 status-frame handling, 2-byte V2 header validation, `rawSpeedY == 0x80` sentinel & stationary/receding clutter exclusion, `1,200 ms` disappearance grace window, last-seen pass qualification, rider turn/roundabout guard, spike-resistant closing speed latching, and `<= 8.0 m` longitudinal / `<= 4.0 m` lateral passing clearance bounds (`N/A - 0 string changes`). |
| `1.0.143` | 2026-12-16 | Lane 1 Author (`ATT-10551`, `--as agent1`) | `ATT-10551` | Promoted `REQ-CON-030` (`.3.2`, `.3.3`, `.4.1`–`.4.4`) to `[Verified]` (`153/153` Tier-1 targeted PASS across `9` suites incl. `RadarV2PacketDecoderTest 3/3`, `BTLERadarDeviceTest 76/76`, `RadarPoseTrailBufferTest 5/5`, `RadarWindowAggregatorTest 8/8`, `RadarLateralStabilizerTest 3/3`, `ANTBikeRadarDeviceTest 25/25`, `RadarTrafficSummaryCalculatorTest 3/3`, `RadarTrafficSummaryTest 6/6`, `WorkoutRepositoryTelemetryTest 24/24`; `:app:detekt` `0` issues; SWE.3 docs synced; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10551/`; `N/A - 0 string changes`). |
| `1.0.144` | 2026-12-16 | Lane 2 Author (`ATT-10218`, `--as agent1`) | `ATT-10218` | Refined `REQ-TRK-063` (`.2.3`, `.3.3`, `.6.4`) and `REQ-TRK-065` (`.1.3`, `.2.2`, `.3.3`, `.3.4`, `.5.5`) (`[Planned]`, `REQ-PRO-161` `Q1`–`Q5` compliant, with Chesterton's Fence audit) for `AudioTrack.STATE_UNINITIALIZED` handle cleanup in both synthesizers, `maxVol > 0` speaker-boost guard, `CancellationException` rethrow & lock-free alert IPC, `laneTrackStates` preservation across chime restore, finite spatial math guards, and off-Main `applicationContext` Settings preview with focus/boost parity (`N/A - 0 string changes`). |
| `1.0.145` | 2026-12-16 | Lane 2 Author (`ATT-10218`, `--as agent1`) | `ATT-10218` | Promoted `REQ-TRK-063` (`.2.3`, `.3.3`, `.6.4`) and `REQ-TRK-065` (`.1.3`, `.2.2`, `.3.3`, `.3.4`, `.5.5`) to `[Verified]` (`100/100` Tier-1 targeted & contract PASS across `6` suites: `RadarAlertManagerTest 39/39`, `RadarAudioSynthesizerTest 8/8`, `RadarSpatialAudioMathTest 10/10`, `BikeBellAudioSynthesizerTest 15/15`, `RadarSettingsSectionTest 12/12`, `ArchitectureConformanceContractTest 16/16`; `:app:detekt` `0` issues; static baselines clean; `Rule 8.5` PNG `att10218_radar_settings_de.png` `84 KB` inspected via `read_file`; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10218/`; `N/A - 0 string changes`). |
| `1.0.146` | 2026-12-16 | Lane 2 Author (`ATT-10607`, `--as agent1`) | `ATT-10607` | Refined `REQ-TRK-062.1.1` (`[Planned]`, Stage 2): added derivative-proportional log-curve magnification factor $u(d) = (\mathrm{raw}(d) - \mathrm{raw}(d_{\max})) / (1 - \mathrm{raw}(d_{\max})) \in [0, 1]$ with $\mathrm{raw}(d) = d_0 / (d_0 + d)$, $d_0 = 25\text{ m}$ (`0.0` at $d_{\max}$, `1.0` at `0 m`, strictly monotonic, non-finite/negative/over-range safe; `N/A - 0 string changes`). |
| `1.0.147` | 2026-12-17 | Lane 2 Author (`ATT-10607`, `--as agent1`) | `ATT-10607` | Promoted `REQ-TRK-062` to `[Verified]` (`74/74` Tier-1 targeted PASS across `3` suites: `RadarEdgeOverlayTest 56/56`, `RadarTopDownVehicleMarkerTest 13/13`, `TrackingTabsRadarSmartOverlayUiTest 5/5`; `RadarOverlayMath.kt 601/1,500`, `RadarTopDownVehicleMarker.kt 776/1,500`, `RadarEdgeOverlay.kt 1,259/1,500`; `:app:detekt` `0` issues; live `emulator-5554` `APP_PID=9104` `CRASH_LINES=0`; `Rule 8.5` 3 optimized PNGs inspected via `read_file`; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10607/`; `N/A - 0 string changes`). |
| `1.0.148` | 2026-12-17 | Lane 2 Author (`ATT-10648`, `--as agent1`) | `ATT-10648` | Refined `REQ-CON-030` (`.4.1`, `.4.4`, added `.4.5`, `[Planned]`, `REQ-PRO-161` `Q1`–`Q5` compliant, with Chesterton's Fence audit) for post-pass `rangeMeters <= 0.0 m` `ThreatLevel.NONE` closing-speed preservation, strictly-positive `0.0 < |lat| <= 4.0 m` passing clearance rejection of masked `0x00 -> 0.0 m` frames, and dimension-weighted non-monotonic large-vehicle classification (`N/A - 0 string changes`). |
| `1.0.149` | 2026-12-17 | Lane 2 Author (`ATT-10648`, `--as agent1`) | `ATT-10648` | Promoted `REQ-CON-030` (`.4.1`, `.4.4`, `.4.5`) to `[Verified]` (`138/138` Tier-1 targeted & contract PASS across `6` suites: `RadarWindowAggregatorTest 12/12`, `RadarV2PacketDecoderTest 4/4`, `BTLERadarDeviceTest 78/78`, `ANTBikeRadarDeviceTest 25/25`, `ArchitectureConformanceContractTest 16/16`, `DetailedDesignParityContractTest 3/3`; `RadarWindowAggregator.kt 423/480` LoC; SWE.3 `my_btle_device.md` synced; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10648/`; `N/A - 0 string changes`). |
| `1.0.150` | 2026-12-17 | Lane 2 Author (`ATT-10629`, `--as agent1`) | `ATT-10629` | Refined `REQ-CON-028` (`.5.6`) and `REQ-CON-030` (`.3.3`, `.4.2`, added `.4.6`, `[Planned]`, `REQ-PRO-161` `Q1`–`Q5` compliant, with Chesterton's Fence audit) for 20-byte `0x00` multi-target continuation fragment decoding, `>= 3.5 m` turn-guard wide-edge boundary, and workout pause/auto-pause pass-counter & clearance gating across `DeviceManager`/`BTLERadarDevice`/`ANTBikeRadarDevice`/`RadarWindowAggregator` (`N/A - 0 string changes`). |
| `1.0.151` | 2026-12-17 | Lane 2 Author (`ATT-10629`, `--as agent1`) | `ATT-10629` | Promoted `REQ-CON-028` (`.5.6`) & `REQ-CON-030` (`.3.3`, `.4.2`, `.4.6`) to `[Verified]` (`161/161` Tier-1 targeted & contract PASS across `8` suites: `RadarWindowAggregatorTest 14/14`, `RadarV2PacketDecoderTest 5/5`, `BTLERadarDeviceTest 80/80`, `ANTBikeRadarDeviceTest 26/26`, `DeviceManagerSearchQueueTest 14/14`, `ArchitectureConformanceContractTest 16/16`, `DetailedDesignParityContractTest 3/3`, `InterfaceSignatureDriftContractTest 3/3`; `:app:detekt` `0` issues; SWE.3 `my_btle_device.md` & `banal_service.md` synced; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10629/`; `N/A - 0 string changes`). |
| `1.0.152` | 2026-12-18 | Lane 1 Author (`ATT-10628`, `--as agent1`) | `ATT-10628` | Refined `REQ-CON-030` (`.3.3`, added `.3.4`, `[Planned]`, `REQ-PRO-161` `Q1`–`Q5` compliant, with Chesterton's Fence audit) for `RadarV2PacketDecoder` fragment metadata (`sequenceByte`, `isContinuation`/`isFinal`) and `RadarV2ScanReassembler` / `BTLERadarDevice` sequence-keyed atomic `0x00` + `0x02` multi-fragment scan reassembly, bounded `80 ms` fail-safe flush, verbatim raw recording, and lifecycle reset replacing `ATT-10629` temporary overlay isolation (`N/A - 0 string changes`). |
| `1.0.153` | 2026-12-18 | Lane 1 Author (`ATT-10628`, `--as agent1`) | `ATT-10628` | Promoted `REQ-CON-030` (`.3.3`, `.3.4`) to `[Verified]` (`130/130` Tier-1 targeted & contract PASS across `8` suites: `BTLERadarDeviceTest 82/82`, `RadarV2PacketDecoderTest 6/6`, `RadarV2ScanReassemblerTest 3/3`, `RadarWindowAggregatorTest 14/14`, `RadarLateralStabilizerTest 3/3`, `ArchitectureConformanceContractTest 16/16`, `DetailedDesignParityContractTest 3/3`, `InterfaceSignatureDriftContractTest 3/3`; `:app:detekt` `0` issues; SWE.2 `docs/architecture.md` `v1.0.114` & SWE.3 `my_btle_device.md` `v1.0.43` synced; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10628/`; `N/A - 0 string changes`). |
| `1.0.154` | 2026-12-18 | Lane 1 Author (`ATT-10647`, `--as agent1`) | `ATT-10647` | Refined `REQ-TRK-063.2.3` (`[Planned]`, `REQ-PRO-161` `Q1`–`Q5` compliant, with 4-field Chesterton's Fence audit) to enforce authentic AOSP `MODE_STATIC` `AudioTrack` lifecycle (`STATE_NO_STATIC_DATA -> write(pcm) == pcm.size -> STATE_INITIALIZED`) via shared `StaticAudioTrackValidator`, rejecting pre-write `STATE_UNINITIALIZED`, empty PCM, negative/partial writes, and post-write non-`STATE_INITIALIZED` with actual-state logging and leak-free release (`N/A - 0 string changes`). |
| `1.0.155` | 2026-12-18 | Lane 1 Author (`ATT-10647`, `--as agent1`) | `ATT-10647` | Promoted `REQ-TRK-063` (`REQ-TRK-063.2.3`) to `[Verified]` following Gate 3 (`ATT-10722`) PASS + all 4 guardrails (`StaticAudioTrackValidator.kt 60/60`, `RadarAudioSynthesizer.kt 470/485`, `BikeBellAudioSynthesizer.kt 608/624`), `78/78` Tier-1 targeted & contract PASS across `4` suites (`RadarAudioSynthesizerTest 8/8`, `BikeBellAudioSynthesizerTest 15/15`, `RadarAlertManagerTest 39/39`, `ArchitectureConformanceContractTest 16/16`), `:app:detekt` `0` issues, live `emulator-5554` AOSP `AudioFlinger` proof (`7/7` static tracks loaded, 2x Bike Bell warm replay, 2x Radar preview, `0` warnings, `0` crashes), and SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10647/` (`N/A - 0 string changes`). |
| `1.0.156` | 2026-12-18 | Lane 1 Author (`ATT-10710`, `--as agent1`) | `ATT-10710` | Amended `REQ-CON-031` (`.2.2`, `.2.7`, `.6`, `[Planned]`, symmetric with `TST-CON-031` `v1.0.284` & `TST-CON-078` `v1.0.49`, Chesterton's Fence documented): switched RearVue 820 `6a4e2f11` writes to persistent 3-byte `07 01 <mode>` (`1..5`), aligned `6a4e2f14` decoding to slot byte `data[1]` (`0..4`, rejecting `data[3] == 0x01` SOLID misinterpretation while preserving 4-byte ACK/blob guards) with unconditional `Log.i` raw-hex diagnostics, and updated `tools/ble_radar_simulator.py` / `tools/replay_workout.py` (`Localization Parity: N/A - 0 string changes`). |
| `1.0.157` | 2026-12-18 | Lane 1 Author (`ATT-10710`, `--as agent1`) | `ATT-10710` | Promoted `REQ-CON-031` (`.2.2`, `.2.7`, `.6`, symmetric with `TST-CON-031` `v1.0.284` & `TST-CON-078` `v1.0.51`) to `[Verified]` following Gate 3 (`ATT-10727`) PASS, `RearVueLightModeCodec.kt` (`137` LoC) & `BTLERadarDevice.java` (`1,468/1,500` LoC), SWE.3 `my_btle_device.md` (`v1.0.46`), `174/174` Tier-1 targeted PASS (`BTLERadarDeviceTest 84/84`, `RadarLightControllerTest 49/49`, `ANTBikeLightDeviceTest 11/11`, `SmartRadarLightEngineTest 11/11`, `ArchitectureConformanceContractTest 16/16`, `DetailedDesignParityContractTest 3/3`), `87/87` Python simulator PASS (`test_ble_radar_simulator.py 13/13`, `test_replay_workout.py 74/74`), `:app:detekt` (`0`), `:app:pmdMain` (`0`), `docs/engineering/walkthroughs/ATT-10710_walkthrough.md`, and SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10710/` (`N/A - 0 string changes`). |
| `1.0.158` | 2026-12-19 | Lane 1 Author (`ATT-10716`, `--as agent1`) | `ATT-10716` | Amended `REQ-CON-035.5.1` (`[Planned]`, symmetric with `TST-CON-035` `v1.0.285`): derived `hasHardwareBrakeSensor = true` whenever RearVue 820 GSMS control characteristic `6a4e2f11` (`mRadarControlWriteChar != null`) is discovered in `BTLERadarDevice.completeLightControlRegistration()` (across initial connect, absent/null/timeout/late DIS `0x2A24`, and reconnect), broadened `RadarLightController.isRearVue820Model()` to match `"REARVUE"` case-insensitively, and required null-safe MAC-free `Log.i` of DIS `0x2A24` during registration (`N/A - 0 string changes`). |
| `1.0.159` | 2026-12-19 | Lane 1 Author (`ATT-10716`, `--as agent1`) | `ATT-10716` | Promoted `REQ-CON-035` (`REQ-CON-035.5.1`, `.5.4`, symmetric with `TST-CON-035` `v1.0.286`) to `[Verified]` following `154/154` Tier-1 targeted & contract PASS (`BTLERadarDeviceTest 85/85`, `RadarLightControllerTest 50/50`, `ArchitectureConformanceContractTest 16/16`, `DetailedDesignParityContractTest 3/3`), `BTLERadarDevice.java` (`1,473/1,500` LoC), `RadarLightController.kt` (`1,270/1,500` LoC), SWE.3 `my_btle_device.md` (`v1.0.50`), and SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10716/` (`N/A - 0 string changes`). |
| `1.0.160` | 2026-12-19 | Lane 1 Author (`ATT-10651`, `--as agent1`) | `ATT-10651` | Refined `REQ-CON-030` (`.3.3`, added `.3.5`, `[Planned]`, `REQ-PRO-161` `Q1`–`Q5` compliant, with 4-field Chesterton's Fence audit, symmetric with `TST-CON-030` `v1.0.287`, incl. Gate 3 `ATT-10769` Rev 1 hardening): decoded `byte[1]` per Garmin V2 threat-class enum (`36/26/23/16/13/4`), derived `VehicleSizeCategory` strictly from physical dimensions (`byte[5]`/`byte[6]`), added stateless + stateful `RadarV2PhantomTrackFilter` suppression (`2026-12-17` `tid=62` & `2026-12-19` snap-to-zero `0x24` `tid=96`/`tid=251`, `lastNonZeroLatMeters` anti-teleport/snap-unmask guard, bidirectional kinematic `tid`-reuse reset, strict `everInCorridor` gating, null/non-finite safety), and filtered `ThreatLevel.NONE` targets from live `RadarStateRepository` overlay while preserving active post-pass `<= 0 m` tails and verbatim `RadarRawTelemetryRecorder` logging (`N/A - 0 string changes`). |
| `1.0.161` | 2026-12-19 | Lane 1 Author (`ATT-10651`, `--as agent1`) | `ATT-10651` | Promoted `REQ-CON-030` (`.3.3`, `.3.5`, symmetric with `TST-CON-030` `v1.0.287`) to `[Verified]` following `145/145` Tier-1 Android unit & contract PASS across `8` suites (`BTLERadarDeviceTest 86/86`, `RadarV2PacketDecoderTest 9/9`, `RadarV2ScanReassemblerTest 3/3`, `RadarWindowAggregatorTest 14/14`, `RadarLateralStabilizerTest 5/5`, `RadarRawTelemetryRecorderTest 9/9`, `ArchitectureConformanceContractTest 16/16`, `DetailedDesignParityContractTest 3/3`), `87/87` Python simulator/replay PASS, `:app:detekt` `0` issues, `RadarV2PacketDecoder.kt` (`337/480` LoC), `BTLERadarDevice.java` (`1,484/1,500` LoC), SWE.3 `my_btle_device.md` (`v1.0.52`), and SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10651/` (`N/A - 0 string changes`). |
| `1.0.162` | 2026-12-20 | Lane 3 Author (`ATT-10655`, `--as agent1`) | `ATT-10655` | Refined & promoted `REQ-TRK-062` (`.2.1`, `.3.4`, `.5.1`, `.5.2`, `.6.2`, `[Verified]`, Chesterton's Fence updated, symmetric with `TST-TRK-062` `v1.0.288`): hardcoded Compact Strip 3s clear-road auto-hide (`22.dp` translucent green rail -> `300 ms` fade -> immediate reappear on threat), retired `RadarClearMode` / `SLIM_RAIL` / `BADGE_ONLY` & `RadarSettingsSection` selector, verified backwards-compatible DataStore/backup ignore & purge of legacy `tuning_radar_clear_mode`, removed 4 `radar_overlay_clear_mode*` keys across all 9 `strings_radar.xml` locales (`120/120` Tier-1 targeted PASS incl. `TranslationParityTest 12/12`, `:app:detekt` `0`, `detekt-baseline` `8168/8168`, `Rule 8.5` EN/DE/overlay PNGs inspected via `read_file`, SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10655/`). |
| `1.0.163` | 2026-12-20 | Lane 3 Author (`ATT-10654`, `--as agent1`) | `ATT-10654` | Refined & promoted `REQ-TRK-062` (`.5.1`, `.5.2`, `.6.1`, `.6.2`, `.7.2`, `[Verified]`, Chesterton's Fence updated, symmetric with `TST-TRK-062` `v1.0.290`): retired `RadarFullScreenMarkerStyle` selector from `RadarSettingsSection.kt` (leaving only Overlay Mode & Screen Edge), retired 5 `radar_fullscreen_marker_style_*` strings across all 9 locales, verified legacy `tuning_radar_full_screen_marker_style` ignore/purge across DataStore read, migration, save, `.attbackup` restore, and factory reset (`127/127` Tier-1 targeted PASS across `8` suites incl. `TranslationParityTest 12/12`, `detekt-baseline` `8168/8168`, `Rule 8.5` EN/DE/Top-Down PNGs inspected via `read_file`, SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10654/`). |
| `1.0.164` | 2026-12-20 | Lane 1 Author (`ATT-10653`, `--as agent1`) | `ATT-10653` | Updated `REQ-TRK-062` (`.5.2`, `.6.1`, `[Verified]`, symmetric with `TST-TRK-062` `v1.0.291`): added conditional `radar_overlay_edge_smart_overlay_desc` `helperText` to the Screen Edge `TuningSegmentedButtonRow` in `RadarSettingsSection.kt` strictly when `effectiveOverlayMode == RadarOverlayMode.SMART_OVERLAY` (`null` in `COMPACT_STRIP`), added 9-locale `strings_radar.xml` parity, verified with `RadarSettingsSectionTest` & `TranslationParityTest` + `Rule 8.5` EN/DE PNG inspection. |
