# Stage 3 Implementation Plan: ATT-10850 — Preserve RearVue 820 BLE V2 Close Pacing Tracks, Roundabout 0x10 Bridges & Post-Turn lat=0 Snap Guard

**Ticket**: [ATT-10850](https://atrainingtracker.atlassian.net/browse/ATT-10850) | **Parent Epic**: [ATT-1286](https://atrainingtracker.atlassian.net/browse/ATT-1286) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Requirements**: `REQ-CON-030` (`.3.3`, `.3.5`, new `.3.6`) | **Tests**: `TST-CON-030.3` | **Code Lock**: Active (`0` edits in `app/src/` or `tools/`)  
**Author**: AI Agent 1 (Lane 3 Author) | **Date**: 2026-12-22

---

## 1. SWE.2 / SWE.3 Architectural Design
* **1A. Optional Wire Metadata on `RadarTarget` (`RadarState.kt`, `RadarV2PacketDecoder.kt`, `REQ-CON-030.3.3`)**:
  * Add two trailing `@JvmOverloads` default-arg properties to `RadarTarget`: `val wireThreatClass: RadarV2ThreatClass? = null` and `val rawWireSpeedY: Int? = null` (backward-compatible with all existing Kotlin/Java callers, `RadarV2ScanReassembler`, and `RadarRawTelemetryRow`).
  * In `RadarV2PacketDecoder.decodeTarget()`: pass `wireThreatClass = threatClass` and `rawWireSpeedY = if (speedYUnknown) null else rawSpeedY.toInt()` while leaving `classifyThreatLevel()` (`rawSpeedY > 0` / `LOW` / `0x80` -> `ThreatLevel.NONE`) and `.radar_raw.csv.gz` 18-column output 100% untouched.
* **1B. Stateful Track Hysteresis, Roundabout `0x10` Bridge & Post-Turn Snap Guard (`RadarV2PhantomTrackFilter` in `RadarV2PacketDecoder.kt`, `REQ-CON-030.3.5`–`.3.6`)**:
  * Mirror `RadarWindowAggregator`'s injectable constructor: `class RadarV2PhantomTrackFilter @JvmOverloads constructor(private val turnStateProvider: (Long) -> RiderTurnSnapshot = { nowMs -> RadarPoseTrailStore.buffer.queryRecentTurnSnapshot(nowMs) })`. Existing `BTLERadarDevice.java:182` (`new RadarV2PhantomTrackFilter()`) automatically receives live pose turn snapshots with **0** edits to `BTLERadarDevice.java`.
  * Cache `RiderTurnSnapshot` lazily per `filterScan()` call (queried at most once per 4–8 Hz scan, strictly when a candidate needs turn context). Extend private `TrackState` with `everInCloseLane`, `activeFrameCount`, `postTurnSnapSuppressed`, `pacingRecedingStartMs`, `pacingRecedingAnchorRangeM`, `lowBridgeStartMs`, `lowBridgeLastTurnActiveMs`, `lowBridgeAnchorRangeM`.
  * **Close Pacing Hysteresis**: In `canBridgeClosePacingLocked()`, for `!suppressed && everActive && everInCorridor && 0 < range <= 30.0 m && wireThreatClass?.isActiveCorridorThreat == true && rawWireSpeedY in 1..2`, latch `pacingRecedingStartMs`/`pacingRecedingAnchorRangeM` on entry and emit `ThreatLevel.APPROACHING` strictly in `liveDisplayTargets` while `dt <= 2,000 ms` and `range <= anchor + 3.0 m` (`aggregatorTargets` remains `ThreatLevel.NONE`).
  * **Roundabout `0x10` Bridge**: In `canBridgeRoundaboutLowLocked()`, for `!suppressed && everActive && everInCorridor && everInCloseLane (|lat| <= 2.5 m) && activeFrameCount >= 16 && 0 < range <= 30.0 m && (finiteLat == null || |lat| <= 10.0 m) && wireThreatClass == LOW && rawWireSpeedY != null && rawWireSpeedY <= 0`, latch `lowBridgeStartMs` when `isRoundaboutTurnActive(turn)` (`|Δheading| >= 18° || |yaw| >= 0.22 rad/s`), refresh `lowBridgeLastTurnActiveMs` while turning, and emit `ThreatLevel.APPROACHING` strictly in `liveDisplayTargets` while `nowMs - lowBridgeStartMs <= 2,500 ms`, `nowMs - lowBridgeLastTurnActiveMs <= 1,000 ms`, and `range <= anchor + 5.0 m` (`aggregatorTargets` remains `ThreatLevel.NONE`).
  * **Post-Turn Masked-Zero Snap Guard**: In `shouldFlagPostTurnSnapLocked()`, when `range > 30.0 m && finiteLat != null && |lat| < 0.05 m && prevNonZero != null && |prevNonZero| >= 5.0 m && isSharpTurn(turn)` (`|Δheading| >= 25° || |yaw| >= 0.35 rad/s`), set `state.postTurnSnapSuppressed = true` (regardless of `everInCorridor`), suppressing to `ThreatLevel.NONE` in BOTH `liveDisplayTargets` and `aggregatorTargets` across all masked `0.0 m` frames; clear strictly on genuine non-zero in-corridor unmask once `!isSharpTurn(turn)` (without weakening `snapPhantom`/`wideFastOrigin` anti-teleport guards).
  * **Detekt Hygiene**: Keep every named constant in `companion object` (`0` `MagicNumber`) and decompose helpers (`<= 5` params, `<= 60` LoC, cyclomatic `< 15`, `ReturnCount <= 2`) so `:app:detekt` reports `0` issues.
* **1C. Living SWE.3 & UI Consistency (`REQ-PRO-114`)**:
  * Update `docs/architecture/detailed_design/my_btle_device.md` & `fusion_ekf.md` (`DetailedDesignParityContractTest`). **UI Consistency**: `N/A` — `0` Compose/UI/resource/string/DB changes (`0` locales).

---

## 2. Target LoC Budgets & File Plan (`REQ-PRO-129.2`)
*Exact `wc -l` verified on `feature/ATT-10850` (`0` edits in `app/src/` or `tools/` prior to Gate 3 PASS).*

| File | Current LoC | Target LoC Ceiling | Responsibility |
| :--- | ---: | :--- | :--- |
| `app/src/main/java/com/atrainingtracker/banalservice/devices/radar/RadarState.kt` | `148` | `<= 165 / 1,500` | Trailing `@JvmOverloads` optional `wireThreatClass` & `rawWireSpeedY` on `RadarTarget` |
| `app/src/main/java/com/atrainingtracker/banalservice/devices/radar/RadarV2PacketDecoder.kt` | `340` | `<= 480 / 1,500` | Populate wire metadata in `decodeTarget()`; stateful close pacing, roundabout `0x10` bridge & post-turn `lat=0` guard |
| `app/src/test/resources/fixtures/att10850_2026_12_22_radar_v2_raw.csv` | new | `<= 950` rows | Compact verbatim `2026-12-22_074337` replay slices (`tid=207`, `113`, `213`, `78`, `80`, `205`, `160`) + correlated turn snapshots |
| `app/src/test/java/com/atrainingtracker/banalservice/devices/radar/RadarV2PacketDecoderTest.kt` | `664` | `<= 940` | Verbatim `2026-12-22_074337` replays, synthetic boundary tests, `tid=203` Chesterton's Fence alignment |
| `app/src/test/java/com/atrainingtracker/banalservice/devices/bluetooth_le/BTLERadarDeviceTest.kt` | `4,076` | `<= 4,160` | End-to-end live `BTLERadarDevice` + `RadarPoseTrailStore` wiring & raw sidecar/aggregator isolation test |
| `docs/architecture/detailed_design/{my_btle_device.md,fusion_ekf.md}` | existing | living update | SWE.3 (`REQ-PRO-114`) `RadarV2PhantomTrackFilter` -> `RadarPoseTrailBuffer` leaf-lock DAG & LoC parity |

---

## 3. Atomic Implementation Sequence (Stage 4 — Strictly Post-Gate-3 `PASS`)
1. **Step 0 (`Rule 4.1` Code Lock)**: Run `python3 tools/jira_util.py check-gate <Impl-Plan-Subtask-Key>` (`GATE_PASSED`) before modifying any file in `app/src/`.
2. **Step 1 (`REQ-CON-030.3.3`)**: Add optional `wireThreatClass: RadarV2ThreatClass? = null` and `rawWireSpeedY: Int? = null` to `RadarTarget` in `RadarState.kt` and populate them in `RadarV2PacketDecoder.decodeTarget()` (leaving `classifyThreatLevel()` unchanged).
3. **Step 2 (`REQ-CON-030.3.5`–`.3.6`)**: Implement injectable `turnStateProvider` (defaulting to `RadarPoseTrailStore.buffer.queryRecentTurnSnapshot`), close pacing mild-receding hysteresis, active-turn `0x10` bridge, and post-turn masked-`0.0` snap guard in `RadarV2PhantomTrackFilter` (`RadarV2PacketDecoder.kt`), keeping `aggregatorTargets` unpromoted and `:app:detekt` at `0`.
4. **Step 3 (`TST-CON-030.3`)**: Create compact verbatim fixture `att10850_2026_12_22_radar_v2_raw.csv` from `/tmp/att10850_attachments/` (never committing raw `.gz` attachments), add verbatim `2026-12-22_074337` replay (`tid=207`/`113`/`213`/`78`/`80`/`205`/`160`) and synthetic boundary tests + `tid=203` Chesterton's Fence update in `RadarV2PacketDecoderTest.kt` (`RadarPoseTrailStore.clear()` in `@Before`/`@After`), and add end-to-end `BTLERadarDevice` + `RadarPoseTrailStore` isolation test in `BTLERadarDeviceTest.kt`.
5. **Step 4 (SWE.3 Sync, Verification & Evidence)**: Update `my_btle_device.md` & `fusion_ekf.md`, run targeted unit/contract suites, `:app:detekt`, `verify_requirement_governance.py`, and `tools/auto_gate.py --ticket ATT-10850 --tier tier-a --write-bundle`.

---

## 4. Pre-Submission Architectural Self-Check (`ATT-10186`)
* **Invariants**: `0` edits to `BTLERadarDevice.java` (`1,474/1,500`), `RadarWindowAggregator.kt` (`452/480`), `RadarPoseTrailBuffer.kt` (`556/570`), `RadarV2ScanReassembler.kt`, `RadarRawTelemetryRecorder.kt`, UI/strings (`0` locales), or SQLite schemas; verbatim `.radar_raw.csv.gz` & stateless `RadarV2PacketDecoder.classifyThreatLevel()` unchanged; `aggregatorTargets` unpromoted on bridged frames; live production reachability verified via `BTLERadarDevice.mV2PhantomTrackFilter.filterScan()` -> `RadarPoseTrailStore.buffer.queryRecentTurnSnapshot()` (`Rule 81`).
* **Concurrency & Dispatcher Ownership**: `AttFusedImu` `HandlerThread` (50 Hz) & Location (1 Hz) acquire strictly leaf `RadarPoseTrailBuffer.trailLock` (`0` allocations); `BTLERadarDevice` Main-Looper `mHandler` (4–8 Hz) acquires `RadarV2PhantomTrackFilter.lock` -> leaf `RadarPoseTrailBuffer.trailLock` (strict acyclic lock DAG, matching `RadarLateralStabilizer` & `RadarWindowAggregator`, zero reverse edges).
* **Failure & Rollback Behavior**: Non-finite `rangeMeters`/`lateralOffsetMeters` bypass bridges and sanitize to `ThreatLevel.NONE`; stale/empty `RadarPoseTrailBuffer` returns `RiderTurnSnapshot(0.0, 0.0)` failing closed (zero spurious `0x10` bridges or false snap suppressions when GNSS/pose is absent); `reset()` and `dtMs > 2,000 ms || < 0 ms` / range-jump reset clear all bridge/suppression timers; isolated 2-file production change on `feature/ATT-10850` for clean revert.
* **Explicit Test Contract & `@Tst` Linkage (`TST-CON-030.3`)**:
  `./gradlew :app:testDebugUnitTest --rerun --tests "com.atrainingtracker.banalservice.devices.radar.RadarV2PacketDecoderTest" --tests "com.atrainingtracker.banalservice.devices.radar.RadarV2ScanReassemblerTest" --tests "com.atrainingtracker.banalservice.devices.radar.RadarWindowAggregatorTest" --tests "com.atrainingtracker.banalservice.devices.radar.RadarPoseTrailBufferTest" --tests "com.atrainingtracker.banalservice.devices.bluetooth_le.BTLERadarDeviceTest" --tests "com.atrainingtracker.banalservice.devices.raw.RadarRawTelemetryRecorderTest" --tests "com.atrainingtracker.trainingtracker.build.ArchitectureConformanceContractTest" --tests "com.atrainingtracker.trainingtracker.build.DetailedDesignParityContractTest"`
