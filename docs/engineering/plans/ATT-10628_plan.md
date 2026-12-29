# Stage 3 Implementation Plan: ATT-10628 — RearVue 820 BLE V2 Atomic `0x00` + `0x02` Multi-Fragment Scan Reassembly

**Ticket**: [ATT-10628](https://atrainingtracker.atlassian.net/browse/ATT-10628) (`3 SP`, `Bug`, `tier-a`, `severity-critical`) | **Epic**: `ATT-1286` | **Target Release**: `V5.0.0`  
**Requirements**: `REQ-CON-030` (`.3.3`, `.3.4`) | **Tests**: `TST-CON-030.3`  
**Code Lock (`Rule 4.1`)**: Active (`0` edits in `app/src/` until `check-gate` exits `0`) | **Author**: Lane 1 Author (`--as agent1`) | **Date**: 2026-12-18

---

## 1. SWE.2 / SWE.3 Architectural Design
* **1A. Fragment Metadata in `RadarV2PacketDecoder.kt` (`REQ-CON-030.3.3`)**:
  * Add immutable `data class RadarV2DecodedFrame(val sequenceByte: Int, val isContinuation: Boolean, val targets: List<RadarTarget>)` with `val isFinal: Boolean get() = !isContinuation`.
  * Add `@JvmStatic fun decodeV2Packet(payload: ByteArray?): RadarV2DecodedFrame?`: returns `null` for null/`< 2` bytes/status frames (`isV2StatusFrame`)/invalid headers (still rejecting 11-byte `0x00 0x00`, `0x06`, `0xFF`, `0x01`); returns `isContinuation = false, targets = emptyList()` for 2-byte idle heartbeats; returns `sequenceByte = payload[1].toInt() and 0xFF`, `isContinuation = true` for valid 20+ byte `0x00` continuations, and `isContinuation = false` for valid `0x02` final frames.
  * Delegate `parseV2ThreatPacket(payload)` to `decodeV2Packet(payload)?.targets` (DRY, 100% existing API compatibility).
* **1B. Pure-Kotlin Leaf-Locked `RadarV2ScanReassembler.kt` (`devices/radar/`, `REQ-CON-030.3.4`)**:
  * Constants: `REASSEMBLY_TIMEOUT_MS = 80L` (`<= 100 ms` per AC-3; `> 33 ms` real BLE interval gap at `seq=1024->1025`; `< 125 ms` 8 Hz period), `MAX_PENDING_FRAGMENTS = 4` (8-target RearVue ceiling), `MAX_MERGE_AGE_MS = 500L`.
  * State guarded by private leaf `lock = Any()` (zero external calls inside `lock`): `pendingSequenceByte: Int?`, `pendingFirstArrivalMs: Long`, `pendingTargets: ArrayList<RadarTarget>`, `pendingFragmentCount: Int`.
  * `data class ReassemblyResult(val completedScans: List<List<RadarTarget>>, val hasPending: Boolean, val pendingRemainingMs: Long)`:
    * `onDecodedFrame(frame, nowMs)`:
      - *Continuation (`0x00`)*: If pending buffer exists with different `sequenceByte`, expired age (`>= 80 ms` or `< 0`), or `pendingFragmentCount >= 4`, flush pending scan first and start new buffer at `nowMs`; if matching active `sequenceByte`, append targets (deduping `targetId` in arrival order without extending `pendingFirstArrivalMs`).
      - *Final (`0x02`)*: Fast-path (`pending == null`) returns `[frame.targets]`. If `pendingSequenceByte == frame.sequenceByte && frame.targets.isNotEmpty() && age in 0..500 ms`, merge `pendingTargets + frame.targets` (deduping `targetId` in arrival order), clear pending, emit `[merged]` atomically. Otherwise (different `sequenceByte`, 2-byte idle heartbeat `targets.isEmpty()` even on `0x00` collision, or stale/backward clock), flush `[pendingTargets]` first, clear pending, then emit `frame.targets`.
    * `flushIfExpired(nowMs)`: If `pending == null`, no-op; if `elapsed >= 80 ms || elapsed < 0`, flush `[pendingTargets]` and clear pending; if `elapsed < 80 ms` (stale timer callback racing with fresher scan), return `hasPending = true, pendingRemainingMs = 80 - elapsed` without premature flush.
    * `reset()` & `hasPendingFragment()`: clears pending state atomically under `lock`.
* **1C. `BTLERadarDevice.java` Wiring & Lifecycle Resets (`REQ-CON-030.3.4`)**:
  * Add `mV2ScanReassembler`, `mV2ReassemblyTimeoutRunnable`, and `cancelV2ReassemblyState()` (`removeCallbacks` + `mV2ScanReassembler.reset()`); remove temporary `ATT-10629` `processV2ContinuationTargetsForAggregator()` (`-14` LoC).
  * In `measurementCharacteristicUpdate()` (`UUID_CHARACTERISTIC_RADAR_V2`): status frames remain isolated in `handleV2StatusFrame()` (never disturbing pending fragments); decode via `RadarV2PacketDecoder.decodeV2Packet(payload)` and record raw wire payload verbatim via `RadarRawTelemetryRecorder.recordBleV2Frame(mAddress, payload, targets)` (`REQ-EXP-056`); reset 3.5 s hardware watchdog on decoded V2 packets; feed `mV2ScanReassembler.onDecodedFrame(decoded, nowMs)`, arm/cancel `mV2ReassemblyTimeoutRunnable` using `pendingRemainingMs`, and forward each completed scan to `processTargets(scan, nowMs, false)` (atomic delivery to `RadarLateralStabilizer`, `RadarStateRepository`, and `RadarWindowAggregator` with `ATT-10629` pause-gating preserved).
  * In `onV2ReassemblyTimeout()`: guard `!mIsShutDown && mState == CONNECTED_WITH_SERVICE && mIsV2Stream`, call `mV2ScanReassembler.flushIfExpired(nowMs)`, reschedule if `hasPending`, else emit flushed targets via `processTargets(scan, nowMs, false)` (**without** resetting the 3.5 s hardware packet watchdog).
  * Invoke `cancelV2ReassemblyState()` across all 5 lifecycle resets: `configureServices()`, `fallbackToV1()`, `mWatchdogRunnable`, `onAccumulatorsReset()`, and `resetConnectionState()` (`onGattTeardownCleanup`, `disconnectFromGatt`, `shutDown`).
* **1D. SWE.2 / SWE.3 & UI Consistency**: Register `RadarV2ScanReassembler` in `docs/architecture.md` §2 (`Rule 8.8`) and sync `docs/architecture/detailed_design/my_btle_device.md` (`REQ-PRO-114`). **UI Consistency**: `N/A` — zero UI/string changes.

---

## 2. Target LoC Budgets & Atomic Implementation Sequence (`REQ-PRO-129.2`)
| File | Current LoC | Target LoC Cap | Responsibility |
| :--- | ---: | :--- | :--- |
| `banalservice/devices/radar/RadarV2PacketDecoder.kt` | `155` | `<= 185 / 480` | `RadarV2DecodedFrame` + `decodeV2Packet()` + DRY `parseV2ThreatPacket()` |
| `banalservice/devices/radar/RadarV2ScanReassembler.kt` | `0` (new) | `<= 160 / 480` | Pure-Kotlin leaf-locked `0x00`+`0x02` sequence-keyed reassembler & fail-safe flush |
| `banalservice/devices/bluetooth_le/BTLERadarDevice.java` | `1,468` | `<= 1,490 / 1,500` | Replace temporary isolation with `mV2ScanReassembler`, `80 ms` timeout & 5 lifecycle resets |
| `docs/architecture.md` & `docs/architecture/detailed_design/my_btle_device.md` | living | living sync | Register `RadarV2ScanReassembler` (§2 `Rule 8.8`) & sync SWE.3 LoC/reassembly (`REQ-PRO-114`) |

1. **Step 0 (`Rule 4.1` Code Lock)**: Run `python3 tools/jira_util.py check-gate <IMPL_PLAN_SUBTASK_KEY>` -> confirm exit `0` (`GATE_PASSED`).
2. **Step 1 (`REQ-CON-030.3.3`, `.3.4`)**: Add `RadarV2DecodedFrame` + `decodeV2Packet()` to `RadarV2PacketDecoder.kt` and create `RadarV2ScanReassembler.kt`.
3. **Step 2 (`REQ-CON-030.3.4`)**: Wire `mV2ScanReassembler`, `mV2ReassemblyTimeoutRunnable`, and `cancelV2ReassemblyState()` into `BTLERadarDevice.java` (removing temporary `processV2ContinuationTargetsForAggregator()`).
4. **Step 3 (`TST-CON-030.3`)**: Add/update `@Tst("TST-CON-030.3")`-annotated JVM tests:
   - `RadarV2PacketDecoderTest#testDecodeV2Packet_exposesSequenceByteAndContinuationFlags` (AC-1).
   - `RadarV2ScanReassemblerTest`: `#testReassembler_mergesMatchingContinuationAndFinalAtomically` (3-target, 5-target 3-fragment, `+33 ms` gap, dedupe), `#testReassembler_flushesOnSequenceChangeIdleHeartbeatAndTimeout` (sequence change, `02 00` collision, `80 ms` expiry, stale timer non-flush, `reset()`), `#testRide20261216_seq993To1038Replay_zeroDroppedFragmentsAndZeroSpuriousAbsences` (all `46` verbatim frames `seq=993..1038`).
   - `BTLERadarDeviceTest`: replace temporary-isolation test with `#testV2MultiFragmentReassembly_publishesAtomic3TargetScanAndRecordsRawFrames`, `#testV2ReassemblyTimeoutAndLifecycleResets_flushWithoutWatchdogResetAndClearState`, and `#testRide20261216_seq993To1038EndToEnd_continuousThreeTargetOverlayAndExactPassCounts` (verifying `RadarStateRepository`, `RadarLateralStabilizer`, `RadarWindowAggregator` `RADAR_THREAT_COUNT == 3`, `0` spurious absences, verbatim `RadarRawTelemetryRecorder`, and `ATT-10629` negative-range/pause parity).
5. **Step 4 (SWE.2/SWE.3 Sync & Tier-1 Verification)**: Update `docs/architecture.md` & `my_btle_device.md`, run Tier-1 targeted + contract suites + `:app:detekt` + `tools/auto_gate.py --ticket ATT-10628 --tier tier-a --write-bundle`.

---

## 3. Pre-Submission Architectural Self-Check (`ATT-10186`), Upgrade Path & Verification
* **Invariants**: `0` SQLite migrations; `0` UI/string changes; `0` binary fixtures; preserves `ATT-10629`/`ATT-10648` negative-range `<= 0 m` `NONE` tail pass-through, `>= 3.5 m` turn-guard, auto-pause/pause gating, `vc==3`/`[3.4, 3.1, 2.1]`, invalid 11-byte `0x00` & status-bit `0x04` rejection, non-destructive 5/6-byte status frames, verbatim `RadarRawTelemetryRecorder` raw logging (`REQ-EXP-056`), and `Rule 81` live caller reachability (`BTLERadarDevice`).
* **Concurrency & Dispatcher Ownership**: BLE notifications, `mV2ReassemblyTimeoutRunnable`, and `mWatchdogRunnable` execute on Main Looper (`mHandler`); `RadarV2ScanReassembler.lock` is a pure leaf lock executing zero external callbacks, maintaining the acyclic DAG (`BTLERadarDevice` -> `RadarV2ScanReassembler.lock` [released] -> `RadarLateralStabilizer.lock` -> `RadarPoseTrailBuffer.trailLock` -> `RadarStateRepository.threatLock` -> `RadarWindowAggregator.lock`). `cancelV2ReassemblyState()` removes `mHandler` callbacks and resets `mV2ScanReassembler` on disconnect/shutdown/reset threads safely.
* **Failure, Rollback & Upgrade-Path (`§5.6`)**: Dropped `0x02` flushes buffered threats on next sequence change, idle heartbeat, or `<= 80 ms` timer without resetting the 3.5 s watchdog; `MAX_PENDING_FRAGMENTS = 4` bounds memory; backward-clock jumps flush safely; live telemetry only (`0` persisted migrations); isolated on `feature/ATT-10628`.
* **Tier-1 Verification Command (`@Tst("TST-CON-030.3")`, `@Tst("TST-CON-030.4")`)**:
  `./gradlew :app:testDebugUnitTest --rerun --tests "com.atrainingtracker.banalservice.devices.radar.RadarV2PacketDecoderTest" --tests "com.atrainingtracker.banalservice.devices.radar.RadarV2ScanReassemblerTest" --tests "com.atrainingtracker.banalservice.devices.bluetooth_le.BTLERadarDeviceTest" --tests "com.atrainingtracker.banalservice.devices.radar.RadarWindowAggregatorTest" --tests "com.atrainingtracker.banalservice.devices.radar.RadarLateralStabilizerTest" --tests "com.atrainingtracker.trainingtracker.build.ArchitectureConformanceContractTest" --tests "com.atrainingtracker.trainingtracker.build.DetailedDesignParityContractTest"`
