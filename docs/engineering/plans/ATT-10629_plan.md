# Stage 3 Implementation Plan: ATT-10629 — RearVue 820 Multi-Fragment Continuation, Turn-Guard Boundary & Auto-Pause Gating

**Ticket**: [ATT-10629](https://atrainingtracker.atlassian.net/browse/ATT-10629) (`3 SP`, `Bug`, `tier-a`, `severity-major`) | **Epic**: `ATT-1286` | **Target Release**: `V5.0.0`  
**Requirements**: `REQ-CON-028.5.6`, `REQ-CON-030` (`.3.3`, `.4.2`, `.4.6`) | **Tests**: `TST-CON-028.3`, `TST-CON-030` (`.3`, `.4`)  
**Code Lock (`Rule 4.1`)**: Active (`0` edits in `app/src/` until `check-gate` exits `0`) | **Author**: Lane 2 Author (`--as agent1`) | **Date**: 2026-12-17

---

## 1. SWE.2 / SWE.3 Architectural Design
* **1A. Pause / Auto-Pause Gating & Turn-Guard Boundary (`RadarWindowAggregator.kt`, `REQ-CON-028.5.6`, `REQ-CON-030.4.2`, `REQ-CON-030.4.6`)**:
  * Add `private var isTrackingPaused: Boolean = false` under existing `lock`, plus Java-callable `fun setPaused(paused: Boolean)` and `fun isPaused(): Boolean`.
  * **`setPaused(paused: Boolean)` Edge-Case Semantics**:
    * *Idempotent no-op*: Return immediately if `isTrackingPaused == paused` (safe for 8 Hz sync).
    * *Entering pause (`false -> true`)*: Set `isTrackingPaused = true` and clear `latchedPassingDistance` / `latchedPassApproachSpeed` so no pre-pause clearance freezes into pause; keep `frameBuffer` & `activeTargetInfo` active so live `threatCount`, `closestDistanceMeters`, and spike-filtered `approachSpeedMps` remain responsive.
    * *While paused (`isTrackingPaused == true`)*: In `evaluateAndCompletePassLocked(info, nowMs)`, return immediately (`if (isTrackingPaused) return`), suppressing `cumulativeVehicleCount`, `cumulativeLargeVehicleCount`, `latchedPassingDistance`, and `latchedPassApproachSpeed` for both in-flight pre-pause tracks and paused-only passes (`tid=150`).
    * *Resuming (`true -> false`)*: Set `isTrackingPaused = false`, clear `activeTargetInfo.clear()`, and clear pass latches—guaranteeing paused passes (`tid=150`) never leak across `DISAPPEARANCE_GRACE_MS` (`1,200 ms`), while distant approaching cars re-track cleanly 125 ms later.
    * *Rule 1.8 parity*: `resetSession()` resets `isTrackingPaused = false`.
  * **Turn-Guard Boundary (`REQ-CON-030.4.2`)**: In `isSuppressedByRiderTurn(info)`, change `lastRangeMeters > TURN_GUARD_LATERAL_EDGE_RANGE_METERS` to `>= TURN_GUARD_LATERAL_EDGE_RANGE_METERS` (`>= 3.5f`), suppressing `tid=90` (`3.5 m / -26.8 m`) during turns while preserving close passes (`< 3.5 m` or `|lat| <= 3.5 m`).
* **1B. 20-Byte Multi-Target Continuation Fragment Support & Overlay Isolation (`RadarV2PacketDecoder.kt`, `BTLERadarDevice.java`, `REQ-CON-030.3.3`)**:
  * Add `CONTINUATION_LOW_NIBBLE = 0x00`, `MIN_CONTINUATION_FRAME_LEN = HEADER_BYTES + 2 * TARGET_BYTES` (`20`), and `@JvmStatic fun isV2ContinuationFrame(payload: ByteArray?): Boolean` (`payload != null && payload.size >= 20 && (payload.size - 2) % 9 == 0 && (payload[0].toInt() and 0x0F) == 0x00 && (payload[0].toInt() and STATUS_BIT) == 0`).
  * In `parseV2ThreatPacket(payload)`: accept `(lowNibble == TARGET_LOW_NIBBLE) || isV2ContinuationFrame(payload)` (with `STATUS_BIT` clear), decoding all 22 RearVue 820 3-target continuation frames (`seq=993..1037`, restoring `tid=250` `lat=3.4 m`) while still rejecting invalid 11-byte `0x00 0x00` frames.
  * **Live-Overlay Isolation (`BTLERadarDevice.measurementCharacteristicUpdate()`)**: Keep `parseV2ThreatPacket(payload)` + `RadarRawTelemetryRecorder.recordBleV2Frame(mAddress, payload, targets)`. When `targets != null && RadarV2PacketDecoder.isV2ContinuationFrame(payload)`, route strictly to `processV2ContinuationTargetsForAggregator(targets)` (reset 3.5 s watchdog, sync `mWindowAggregator.setPaused(...)`, invoke `mWindowAggregator.onTargetsUpdated(targets, nowMs)` & 1 Hz scalar sample) **WITHOUT** calling `mLateralStabilizer` or `publishBleState()`. Eliminates 8 Hz torn-scan overlay flicker, phantom pass-out animations, and `RadarAlertManager.laneTrackStates` wipes prior to `ATT-10628` scan reassembly, while `DISAPPEARANCE_GRACE_MS = 1,200 ms >> 125 ms` bridges `0x00`/`0x02` seamlessly in `RadarWindowAggregator`.
* **1C. Push + Pull Pause Propagation (`MyRemoteDevice.java`, `DeviceManager.java`, `BTLERadarDevice.java`, `ANTBikeRadarDevice.kt`)**:
  * **Push**: Add no-op `public void onTrackingModeChanged(@NonNull TrackingMode mode, boolean isAutoPaused) {}` on `MyRemoteDevice`; in `DeviceManager.mTrackingStateChangedReceiver`, forward `(mode, TrainingApplication.isAutoPaused())` across `mMyRemoteDevices.values()` (`ConcurrentHashMap`, outside all locks; zero new `BroadcastReceiver`s; `BANALService.java` untouched).
  * **Drivers + Pull**: `isTrackingPausedNow() = (TrainingApplication.getTrackingMode() == TrackingMode.PAUSED || TrainingApplication.isAutoPaused())` (`false` in `TrackingMode.READY`, preserving `REQ-CON-028.5.5` pre-workout reset). Override `onTrackingModeChanged()` in `BTLERadarDevice` & `ANTBikeRadarDevice` to call `windowAggregator.setPaused(paused)` and publish `null` to `passingDistanceSensor` outside lock when paused. Before `onTargetsUpdated()` (and after `resetSession()`), sync `windowAggregator.setPaused(pauseStateProvider())` (default `isTrackingPausedNow()`, injectable for tests), closing broadcast-delivery races while keeping `RadarStateRepository` overlay ungated.
* **1D. Living SWE.3 & UI Consistency**: Sync `my_btle_device.md` & `banal_service.md` (`REQ-PRO-114`). **UI Consistency**: `N/A` — zero UI/string changes.

---

## 2. Target LoC Budgets & Atomic Implementation Sequence (`REQ-PRO-129.2`)
| File | Current LoC | Target LoC Cap | Responsibility |
| :--- | ---: | :--- | :--- |
| `banalservice/devices/radar/RadarWindowAggregator.kt` | `423` | `<= 455 / 480` | `setPaused`/`isPaused` gating, resume purge, `>= 3.5f` turn-guard boundary |
| `banalservice/devices/radar/RadarV2PacketDecoder.kt` | `143` | `<= 155 / 480` | `isV2ContinuationFrame()` + accept 20-byte `0x00` continuation; reject 11-byte `0x00` |
| `banalservice/devices/bluetooth_le/BTLERadarDevice.java` | `1,438` | `<= 1,470 / 1,500` | `onTrackingModeChanged` + pull `setPaused()` + `processV2ContinuationTargetsForAggregator()` |
| `banalservice/devices/ant_plus/ANTBikeRadarDevice.kt` | `720` | `<= 740 / 1,500` | Symmetric ANT+ radar pause/auto-pause propagation parity |
| `banalservice/devices/MyRemoteDevice.java` | `204` | `<= 215 / 1,500` | Default no-op `onTrackingModeChanged(TrackingMode, boolean)` hook |
| `banalservice/devices/DeviceManager.java` | `1,700` | `<= 1,706 / 1,708` | Forward `TRACKING_STATE_CHANGED` `(mode, isAutoPaused)` to `mMyRemoteDevices.values()` |
| `docs/architecture/detailed_design/{my_btle_device,banal_service}.md` | living | living sync | SWE.3 LoC, overlay-isolated continuation & pause-gating sync (`REQ-PRO-114`) |

1. **Step 0 (`Rule 4.1` Code Lock)**: Run `python3 tools/jira_util.py check-gate ATT-10688` -> confirm exit `0` (`GATE_PASSED`).
2. **Step 1 (`REQ-CON-030.3.3`, `.4.2`, `.4.6`)**: Update `RadarV2PacketDecoder.kt` (`isV2ContinuationFrame()` + 20-byte `0x00` decode) and `RadarWindowAggregator.kt` (`setPaused`/`isPaused` + `>= 3.5f` turn-guard boundary).
3. **Step 2 (`REQ-CON-028.5.6`, `REQ-CON-030.3.3`, `.4.6`)**: Wire `MyRemoteDevice.onTrackingModeChanged()`, `DeviceManager.mTrackingStateChangedReceiver`, `BTLERadarDevice` (push+pull pause + `processV2ContinuationTargetsForAggregator()`), and `ANTBikeRadarDevice`.
4. **Step 3 (`TST-CON-028.3`, `TST-CON-030.3`, `TST-CON-030.4`)**: Add `@Tst`-annotated unit tests:
   - `RadarV2PacketDecoderTest#testV2MultiFragmentContinuation_decodes20Byte0x00AndRejects11Byte0x00` (`@Tst("TST-CON-030.3")`).
   - `BTLERadarDeviceTest#testV2ContinuationFrame_updatesAggregatorAndWatchdogWithoutClobberingLiveOverlay` (`@Tst("TST-CON-030.3")`).
   - `RadarWindowAggregatorTest#testPauseGating_suppressesCountsAndClearanceWhilePausedAndPurgesOnResume` & `testRide20261216_full15TrackReplayWithAutoPauseAndTurnState_countsExactlyThreeOvertakes` (pure-JVM 15-track fixture, `vc==3`, `lvc==0`, clearances `[3.4, 3.1, 2.1]`, `@Tst("TST-CON-030.4")`).
   - `BTLERadarDeviceTest` & `ANTBikeRadarDeviceTest` `#testPauseAndAutoPauseGating_suppressesCountsAndClearanceWhilePreservingLiveOverlay`, plus `DeviceManagerSearchQueueTest#testTrackingStateChanged_propagatesPauseStateToRemoteDevices` (`@Tst("TST-CON-028.3")`).
5. **Step 4 (SWE.3 Sync & Tier-1 Verification)**: Sync `my_btle_device.md` & `banal_service.md`, run Tier-1 suites + `:app:detekt` + `tools/auto_gate.py --ticket ATT-10629 --tier tier-a --write-bundle`.

---

## 3. Pre-Submission Architectural Self-Check (`ATT-10186`), Upgrade Path & Verification
* **Invariants**: `0` SQLite migrations; `0` UI/string changes; `0` binaries in repo; preserves `ATT-10648` post-pass `<= 0 m` `NONE` preservation, positive-range `NONE` rejection (`tid=102`), invalid 11-byte `0x00` rejection, flicker-free live `RadarStateRepository` overlay during 3+ target scans & pause, `TrackingMode.READY` pre-workout reset, and live host reachability (`Rule 81`).
* **Concurrency & Lock DAG**: `DeviceManager.mTrackingStateChangedReceiver` iterates lock-free `ConcurrentHashMap.values()` on Main Looper outside all locks; `TrainingApplication.getTrackingMode()` (`volatile`) / `isAutoPaused()` (`AtomicBoolean`) are lock-free pure-JVM reads (`Rule 5.5`); `RadarWindowAggregator.setPaused()` releases `lock` before `MySensor.newValue(null)`; acyclic `RadarWindowAggregator.lock -> RadarPoseTrailBuffer.trailLock` outside `RadarStateRepository.threatLock`.
* **Test Isolation Guardrails (`Rule 5.5`)**: Stub `every { TrainingApplication.isAutoPaused() } returns false` in `DeviceManagerSearchQueueTest.setUp()`; reset `TrainingApplication.setTrackingModeForTesting(TrackingMode.READY)` + `TrainingApplication.setAutoPaused(false, null)` in `@Before`/`@After` of all new pause-gating tests.
* **Failure, Rollback & Upgrade-Path (`§5.6`)**: Repeated `setPaused()` calls are idempotent O(1) no-ops; `resetSession()` restores `isTrackingPaused = false`; live recording behavior only (`0` persisted migrations); cleanly isolated on `feature/ATT-10629`.
* **Tier-1 Verification Command (`@Tst("TST-CON-028.3")`, `@Tst("TST-CON-030.3")`, `@Tst("TST-CON-030.4")`)**:
  `./gradlew :app:testDebugUnitTest --rerun --tests "com.atrainingtracker.banalservice.devices.radar.RadarWindowAggregatorTest" --tests "com.atrainingtracker.banalservice.devices.radar.RadarV2PacketDecoderTest" --tests "com.atrainingtracker.banalservice.devices.bluetooth_le.BTLERadarDeviceTest" --tests "com.atrainingtracker.banalservice.devices.ant_plus.ANTBikeRadarDeviceTest" --tests "com.atrainingtracker.banalservice.devices.DeviceManagerSearchQueueTest" --tests "com.atrainingtracker.trainingtracker.build.ArchitectureConformanceContractTest" --tests "com.atrainingtracker.trainingtracker.build.DetailedDesignParityContractTest"`
