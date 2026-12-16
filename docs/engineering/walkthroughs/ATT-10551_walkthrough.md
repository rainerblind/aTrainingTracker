# Stage 5 Walkthrough & Verification: ATT-10551

**Ticket**: `ATT-10551` (`tier-a`, `severity-major`, `5 SP`, Parent Epic `ATT-1286`)  
**Target Release**: `V5.0.0` (verified `ACTIVE/UNRELEASED`; parent `Lösungsversion` remains `None` per Core Rule 8)  
**Gate 3 Sub-Task**: `ATT-10603` (`GATE_PASSED` verified via `jira_util.py check-gate ATT-10603` prior to Stage 4)  
**Requirements & Tests Verified**: `REQ-CON-030` (`.3.2`, `.3.3`, `.4.1`–`.4.4`), `TST-CON-030` (`.3`, `.4`), `REQ-RAD-005` (`.1`, `.2.1`–`.2.3`, `.3`), `TST-RAD-005` (`.2`) — all promoted `[Planned]` -> `[Verified]`

## 1. Summary of Implemented Fixes & Gate 3 Safeguards
- **BLE V2 Status-Frame Preservation, Packet Hardening & BLE V1 Speed Carry (`RadarV2PacketDecoder.kt` `143` LoC, `BTLERadarDevice.java` `1,382` LoC)**:
  - Extracted pure-JVM `RadarV2PacketDecoder` validating 2-byte target headers (`(payload[0] & 0x0F) == 0x02 && (header & 0x0004) == 0`), mapping `rawSpeedY == 0x80` sentinel and stationary/receding/out-of-range (`<= 0` or `> 180 m`) clutter to `ThreatLevel.NONE`.
  - Intercepted 5/6-byte V2 device-status frames (`0x0004`) via `handleV2StatusFrame()` to record raw sidecar telemetry, reset the 3.5 s watchdog, prune stale tracks, recover `CONNECTED` (incl. `if (mIsLightControlSupported) syncLightControlSupported()`), and preserve active tracks in `RadarStateRepository` / `RadarWindowAggregator`.
  - **Bounce 1/5 Defect 2 Fix**: Preserved `lastRangeChangeMs` & `hasRangeTransition` on `TrackState` in `parseV1ThreatPacket()` so BLE V1 (`6a4e3203`) carries closing speed across identical-integer sub-second frames (`< 1,000 ms`), computes accurate `dr / dt` across integer-meter transitions (anchoring initial `< 250 ms` 1 m boundary crossings), and decays immediately to `0.0f` on `>= 1,000 ms` stall or `dr < 0`.
- **Rider Turn Snapshot (`RadarPoseTrailBuffer.kt` `514` LoC)**:
  - Added carriage-agnostic `queryRecentTurnSnapshot(nowMs, windowMs = 2_000L)` (fresh `<= 1.5 s`, `>= 1.5 m/s`, `>= 300 ms` span) returning net `|Δheading|` and time-weighted signed mean `|yawRate|` canceling handlebar wobble.
- **Dropout-Tolerant, Turn-Guarded, Spike-Filtered Aggregator (`RadarWindowAggregator.kt` `386` LoC)**:
  - Added `1,200 ms` disappearance grace window + `> 25 m` ID-jump finalization; strict pass qualification (`>= 3` frames, `>= 6.0 m` net approach, `>= 1.5 m/s` confirmed closing speed, `lastRange <= 10.0 m`).
  - Incorporated Gate 3 Safeguards #1–#3 & **Bounce 1/5 Defect 1 Fix**: already-tracked `ThreatLevel.NONE` targets clear `absentSinceMs`, update range/lateral, and push `0.0f` speed; `captureBoundedPassingLateral()` records closest-range lateral clearance (`<= 8.0 m` / `<= 4.0 m`) while `sampleAndResetWindow()` emits `passingDistanceMeters` **strictly from `latchedPassingDistance`** upon qualified pass completion in `evaluateAndCompletePassLocked()` (preventing premature `0.0 m` clearance from late-pullout, turn-suppressed, or 2-car convoy tracks); `Math.toRadians(25.0)` or `>= 0.35 rad/s` suppresses `lastRange > 5.5 m` (or `> 3.5 m && |lat| > 3.5 m`) turns; 2-of-3 / 3-frame median + `>= 0.4 s` kinematic `−Δrange/Δt` cap + `1,000 ms` post-pass speed & closest-range clearance latches.
- **Event-Based Aftermath Traffic Summary (`RadarTrafficSummaryCalculator.kt` `158` LoC, `WorkoutRepository.kt` `5,021` LoC)**:
  - Extracted pure-JVM `O(1)` 1-sample-lookahead `RadarTrafficSummaryCalculator` rejecting non-finite / `> 55 m/s` and isolated `>= 35 m/s` spikes (missing start/end boundary neighbors treated as `0.0` per Safeguard #3 for both speed maxima and `highThreatPassCount`), counting `highThreatPassCount` strictly per `radarVehicleCount` increment with `>= 15 m/s` (`4`-tick clear carry), and filtering passing clearances to `0.0..4.0 m`.

## 2. Verification Evidence & Test Results
- **Tier-1 Targeted Unit Suite (`--verify-warm`, 100% PASS, `0` failed, `0` skipped)**:
  - `RadarV2PacketDecoderTest` (`3/3`), `BTLERadarDeviceTest` (`77/77`, incl. `testBleV1_subSecondSpeedCarryCounts3MpsPassAndDecaysStalledTarget`), `RadarPoseTrailBufferTest` (`5/5`), `RadarWindowAggregatorTest` (`9/9`, incl. `testPassingDistance_deferredUntilQualifiedPass_guardsLatePulloutTurnSuppressedAndConvoy`), `RadarLateralStabilizerTest` (`3/3`), `ANTBikeRadarDeviceTest` (`25/25`), `RadarTrafficSummaryCalculatorTest` (`3/3`), `RadarTrafficSummaryTest` (`6/6`), `RadarTrafficSummaryCardTest` (`11/11`), `WorkoutRepositoryTelemetryTest` (`24/24`), and `WorkoutHistoricalClimbBackfillTest` (`6/6`).
  - **Test Isolation Fix**: Eliminated an asynchronous `Dispatchers.IO` `init` race in `WorkoutHistoricalClimbBackfillTest` and `WorkoutRepositoryTelemetryTest` (where `WorkoutRepository.init` launched `triggerHistoricalClimbBackfillIfPending()` on real `Dispatchers.IO` and raced against test pref overrides in `testDeduplicateHistoricalClimbs_purgesDuplicatesAndSetsFlag`) by injecting `UnconfinedTestDispatcher()` into `WorkoutRepository`'s `@VisibleForTesting` constructor and cancelling `repository` in `tearDown()`.
- **Visual Evidence & Rule 8.5 Audit (`720px`, `46–57 KB`, distinct MD5 hashes, inspected via `read_file`)**:
  - Before (`de`, Dark, `360.dp`): `docs/engineering/walkthroughs/img/ATT-10551_before_unfiltered_de_360dp.png` (unfiltered `145.8 km/h` / `174.6 km/h` spike & `10` high-threat passes).
  - After (`de`, Dark, `360.dp`): `docs/engineering/walkthroughs/img/ATT-10551_after_filtered_de_360dp.png` (`2` vehicles, `64.8 km/h` / `93.6 km/h`, `1` high-threat pass, `1,4 m` clearance).
  - After (`en`, Light, `360.dp`): `docs/engineering/walkthroughs/img/ATT-10551_after_filtered_en_light_360dp.png` (`2` vehicles, `64.8 km/h` / `93.6 km/h`, `1` high-threat pass, `1.4 m` clearance).
  - **4-Point Checklist**: Geometry/grid alignment PASS; Dark/Light M3 contrast PASS; Typography (`de` stress locale + `en`) zero mid-word breaks/ellipsizing PASS; static card ergonomics PASS.
- **Static Analysis, Auto-Gate & Governance**:
  - `tools/auto_gate.py --ticket ATT-10551 --tier tier-a --base-ref sprint/2026-12-16_01_Früh --write-bundle --advance-jira`: **100% PASS** (`:app:detekt` `0` issues, all 80 dependent Android suites + Python audit + safety linters + screenshots archived under `docs/engineering/test_evidence/tickets/ATT-10551/manifest.json`).
  - `verify_requirement_governance.py`: **PASS (`0` errors)**.
- **SWE.3 Living Architecture Parity**: Updated `my_btle_device.md` (`v1.0.39`), `fusion_ekf.md` (`v1.0.52`), and `workout_repository.md` (`v1.0.23`).
- **Branch Integrity**: Preserved `feature/ATT-10551` intact for Stage 6 Cold Review (`sprint/2026-12-16_01_Früh` untouched).

## 3. Acceptance Criteria Traceability
| AC | Requirement / Test | Verified Behavior |
| :--- | :--- | :--- |
| AC 1 | `REQ-CON-030.3.2`, `.4.1` / `TST-CON-030.3`, `.4` | 5/6-byte V2 status frames & 1–3 frame dropouts (`< 1,200 ms`) keep track alive -> `1` vehicle (not `2+`). |
| AC 2 | `REQ-CON-030.4.1`, `.4.2` / `TST-CON-030.4` | Slow follower (`< 1.5 m/s` / `ThreatLevel.NONE`), far disappearance (`> 10 m`), and rider turn/roundabout (`>= 25°` / `>= 0.35 rad/s`) -> `0` vehicles; straight & close (`<= 5.5 m`) overtakes still count. |
| AC 3 | `REQ-CON-030.3.3` / `TST-CON-030.3` | Stationary/receding (`speedY >= 0`) & out-of-range (`> 180 m`) -> `ThreatLevel.NONE`; never increments count/distance/speed. |
| AC 4 | `REQ-CON-030.3.3`, `.4.3`, `REQ-RAD-005.2.1` | `rawSpeedY == 0x80` sentinel, invalid V2 header, `> 55 m/s`, 1-frame & kinematic outliers rejected; `10 m/s` & sustained `35+ m/s` preserved. |
| AC 5 | `REQ-CON-030.4.4`, `REQ-RAD-005.2.2`–`.2.3` | Passing clearance bounded to `y <= 8.0 m`, `|x| <= 4.0 m` at closest range; `highThreatPassCount` event-based per fast (`>= 15 m/s`) overtake. |
