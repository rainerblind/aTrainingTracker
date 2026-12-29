# Stage 1 Analysis: ATT-10648 — Fix BLE V2 RadarWindowAggregator Post-Pass Tail Drops, 0.0 m Masked Lateral Offset & Transient TRUCK_OR_BUS Latching

**Ticket**: [ATT-10648](https://atrainingtracker.atlassian.net/browse/ATT-10648) (`3 SP`, `Bug`, `tier-a`, `severity-major`) | **Epic**: `ATT-1286` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-17_02_Spät` | **Branch**: `feature/ATT-10648` | **Author**: Lane 2 Author (`--as agent1`) | **Date**: 2026-12-17

---

## 1. Forensic Problem Domain & Root Cause Analysis
Replayed authentic Pixel 10 RearVue 820 BLE V2 capture `2026-12-17_060455.radar_raw.csv.gz` (`5,347` unique frames, `633.13 s`, `4,058` idle2 / `298` status / `991` target frames across `8` tracks: `tid=209, 85, 109, 169, 216, 62, 167, 233`) plus `2026-12-16_060629` passing-car tails (`tid=250, 251, 10`) against `ATT-10551` (`8995baed`):
1. **Defect 1 — Post-Pass `ThreatLevel.NONE` Tail Zeroes `lastConfirmedSpeedMps` (`RadarWindowAggregator.kt:124-130, 209-216, 313`; `RadarV2PacketDecoder.kt:129-136`)**:
   - Once an overtaking vehicle crosses `rangeMeters <= 0.0f` alongside/past the rider, `RadarV2PacketDecoder.classifyThreatLevel()` returns `ThreatLevel.NONE` (rightly clearing live rear-threat alerts while keeping decoded `approachSpeedMps > 0`).
   - `RadarWindowAggregator.updateTrackedNonApproachingTargetLocked()` unconditionally invokes `pushSpeedAndRecompute(track, 0.0f)` on every `NONE` frame. After just 2 post-pass frames (~`0.25 s`), the 3-sample median `lastConfirmedSpeedMps` drops to `0.0f`, failing `lastConfirmedSpeedMps >= 1.5f` in `evaluateAndCompletePassLocked()`.
   - **Empirical evidence**: `tid=169` (`t=431.89..449.31 s`, `140` frames, `39.2 -> 0.3 m` `APPROACHING` at `2.0..8.5 m/s`, `lat=3.6 m` at `0.3 m`, followed by `12` post-pass `NONE` frames `0.0..-4.6 m` at `3.0 m/s`) is silently dropped (`vc=0` for `tid=169`). Likewise `2026-12-16` passes `tid=250` (`3` `NONE` frames to `-2.8 m`), `tid=251` (`4` `NONE` frames to `-3.0 m`), and `tid=10` (`4` `NONE` frames to `-3.0 m`) drop `0/3` -> fixed restores `3/3` (`lat = 2.1, 3.1, 3.4 m`) plus `tid=169` (`lat = 3.6 m`), while non-passing tracks (`tid=209, 85, 109, 216, 233`) remain rejected (`0` new false positives).
2. **Defect 2 — Close-Range Masked Lateral Offset (`0x00 -> 0.0 m`) Latched as Passing Clearance (`RadarWindowAggregator.kt:254-274`)**:
   - On `tid=62` (`seq=4065..4085`, `t=485.69..487.95 s`), lateral offset ran `-23.6..-7.9 m` down to `rng=16.0 m`, then RearVue 820 emitted raw `latBits=0x000` (`0.0 m`, unavailable/masked at close range) on final 4 frames `rng=12.2, 8.5, 1.8, -2.6 m`.
   - `captureBoundedPassingLateral()` checks `lat <= 4.0` without rejecting `lat <= 0.0`, latching `RADAR_PASSING_DISTANCE_m = 0.0 m` (`ExtremumValues` `MIN=0.0, MAX=0.0`). Requiring `lat > 0.0 && lat <= 4.0` eliminates `0.0 m` corruption (`tid=62` yields `null`, preserving any prior valid non-zero close clearance).
3. **Defect 3 — Transient Far-Range `TRUCK_OR_BUS` (`w=0, l=0`) Permanently Latched (`RadarWindowAggregator.kt:190-202, 318`)**:
   - On `tid=62`, frames 1–4 (`rng=74.9..63.1 m`, `w=0.0, l=0.0`) decoded `TRUCK_OR_BUS`, while frames 5–18 (`rng=59.4..1.8 m`) reported `UNKNOWN_OR_LIGHT` and frames 9–19 (`rng=44.5..-2.6 m`) resolved passenger-car dimensions `w=1.75 m, l=4.0 m`.
   - `updateApproachingTargetLocked()` latches any non-`UNKNOWN_OR_LIGHT` category monotonically (`if (cat != UNKNOWN_OR_LIGHT) track.vehicleSizeCategory = cat`) and never downgrades or weights resolved dimensions, falsely incrementing `RADAR_LARGE_VEHICLE_COUNT = 1`.

---

## 2. Independent Peer Review & Verification (4-Augen-Prinzip — Rules 69 & 70)
Cross-checked `RadarWindowAggregator.kt` (`386 / 480` LoC), `RadarV2PacketDecoder.kt` (`143 / 480` LoC), `BTLERadarDevice.java` (`1,438 / 1,500` LoC), `ANTBikeRadarDevice.kt` (`720` LoC), `RadarLateralStabilizer.kt` (`244` LoC), `RadarState.kt` (`148` LoC), `RadarTrafficSummaryCalculator.kt` (`158` LoC), and `docs/tests/tst_tracking_cockpit_part2.md` (`3,992 / 4,000` LoC — only `8` lines headroom; edits MUST stay in-place `<= 4,000` LoC):
1. **Keep `RadarV2PacketDecoder` Semantics Intact**: `classifyThreatLevel()` MUST keep returning `ThreatLevel.NONE` for `rangeMeters <= 0.0f` (otherwise already-passed cars trigger live alerts and negative `RADAR_CLOSEST_DISTANCE_m`), and `latBits == 0` MUST keep decoding to `0.0f` (`IN_RIDER_LANE`) because genuine centerline approaches (`tid=109`, `tid=167`) cross `0.0 m` at mid-range. Both Defect 1 and Defect 2 belong cleanly in `RadarWindowAggregator`.
2. **Defect 1 Guard Precision (No Turn/Roundabout Regressions)**: Preserving `lastConfirmedSpeedMps` strictly when `target.rangeMeters.isFinite() && target.rangeMeters <= 0.0f` keeps `pushSpeedAndRecompute(track, 0.0f)` active for all positive-range (`> 0.0f`) `NONE` deceleration/roundabout followers (`tid=233`, `RadarWindowAggregatorTest` case `(c)`). Brand-new `NONE` clutter at `<= 0.0f` is still ignored (`activeTargetInfo[id] == null`), and ID-reuse jumps (`> 25.0 m`) still finalize immediately.
3. **Defect 3 Two-Tier Evidence & Dimension Compatibility**: Track dimension-confirmed counts (`w >= 2.25f || l >= 6.0f` matching RearVue 820 bus/truck `15.0x2.25 m` vs car `4.0x1.75 m` vs moto `2.0x1.0 m` and `ATT-10651`) plus frame category counts & `lastCategoryWasLarge`. When any positive dimensions are observed, `confirmedLargeDimFrames > confirmedNonLargeDimFrames` decides (immune to far-range zero-dim glitches AND close-range zero-dim dropouts on real trucks); when no positive dimensions exist (BLE V1 / ANT+ / unit tests with `null` dims), `lastCategoryWasLarge && largeCategoryFrames >= nonLargeCategoryFrames` preserves existing `RadarWindowAggregatorTest` (`TRUCK_OR_BUS`, `w=null, l=null`) while rejecting transient far-range `TRUCK_OR_BUS` resolving to `CAR`/`UNKNOWN_OR_LIGHT`.
4. **Clean Replay Verification**: On `2026-12-17_060455.radar_raw.csv.gz`, baseline yields `vc=2, lvc=1, passLat=[(tid=62, 0.0)]` (dropping `tid=169`); fixed yields `vc=3, lvc=0, passLat=[(tid=169, 3.6)]` (`tid=169` counted, `0` false `lvc`, `0` `0.0 m` clearance).

---

### Requirement Archaeology & Chesterton's Fence Audit
1. **Original Requirement ID & Target**: `REQ-CON-030` (`.4.1`, `.4.4` in `docs/requirements/req_tracking_cockpit_part2.md`), targeting `RadarWindowAggregator.kt` (verified alongside `RadarV2PacketDecoder.kt`).
2. **Historical Origin & Commit Trace**: `2f93ceeb` (`ATT-5095`), `af548382` (`ATT-7542`), `8995baed` (`ATT-10551` — added `updateTrackedNonApproachingTargetLocked` `0.0f` push for roundabout followers, `<= 4.0 m` passing clearance, and monotonic `vehicleSizeCategory` latch).
3. **Root Reason for Existing Formulation**: `ATT-10551` pushed `0.0f` on `ThreatLevel.NONE` to reject cars slowing to `0 m/s` behind the rider (`range > 0 m`), used `lat <= 4.0` assuming close-range lateral offsets were always valid, and latched `TRUCK_OR_BUS` to prevent single-frame `UNKNOWN_OR_LIGHT` loss—before real RearVue 820 captures revealed post-pass `<= 0 m` `NONE` tails, `0x00` close-range lateral masking, and transient far-range zero-dimension `TRUCK_OR_BUS` frames.
4. **Preservation of Core Invariants**: Preserves `1,200 ms` grace window, positive-range `NONE` deceleration rejection, rider turn/roundabout guard, speed-spike median + kinematic cap, pass-completion-deferred clearance & `1,000 ms` latch decay, ANT+ `0.0 m` 0-bin (`ThreatLevel.APPROACHING`, `lat=1.5 m`), BLE V2 `0.0f` centerline decoding for live overlay, `0` SQLite migrations, and `0` string changes.

---

## 4. User Scope Grounding (`ATT-1250`) & Complexity Audit (`REQ-PRO-029`)
- **In Scope (`3 SP`, `tier-a`, cohesive — no split)**: Fixing all 3 `RadarWindowAggregator` defects (post-pass `<= 0.0f` `NONE` speed preservation, `lat > 0.0` passing clearance lower bound, dimension-weighted / non-monotonic `TRUCK_OR_BUS` resolution), updating `REQ-CON-030` / `TST-CON-030` + SWE.3 `my_btle_device.md`, and adding RearVue 820 sequence unit tests in `RadarWindowAggregatorTest` and `RadarV2PacketDecoderTest`.
- **Out of Scope**: Auto-pause vehicle-count gating (`ATT-10629`), BLE V2 `byte[1]` corridor/threat-class decoding & phantom `tid=62` overlay suppression (`ATT-10651`), `RadarTrafficSummaryCalculator` / Aftermath DB changes, UI/string edits (`0` strings).

---

## Change-Request Impact Analysis (`SUP.10` / `REQ-PRO-064`)
- **Affected Requirements**: Refines `REQ-CON-030` (`.4.1`, `.4.4`, plus new `.4.5` or sub-clause in `.4.1` in `docs/requirements/req_tracking_cockpit_part2.md`) and `TST-CON-030` (`.3`, `.4` in `docs/tests/tst_tracking_cockpit_part2.md`) as `[Planned]` (`REQ-PRO-161` Q1–Q5 compliant). **`SYS.2`/`SYS.3` Impact (`REQ-PRO-131.4`)**: None — zero new hardware sensors, GATT UUIDs, permissions, or `SYSREQ-*` changes (`SYSREQ-TRK-002` preserved).
- **Affected Architecture Elements**: `RadarWindowAggregator.kt` (`386 -> <= 430 / 480` LoC); `RadarV2PacketDecoder.kt` (read-only verification, `143 / 480` LoC); SWE.3 `docs/architecture/detailed_design/my_btle_device.md` sync in Stage 4 (`REQ-PRO-114`).
- **Verification Impact & Test Surface**: `RadarWindowAggregatorTest.kt`, `RadarV2PacketDecoderTest.kt`, `BTLERadarDeviceTest.kt`, `ANTBikeRadarDeviceTest.kt`, `ArchitectureConformanceContractTest.kt`, `DetailedDesignParityContractTest.kt`.
- **Risk Assessment & Invariants**: **HIGH (`tier-a`)** — modifies shared BLE V1/V2 + ANT+ overtaking counter and safety-clearance state machine. Mitigated by pure-JVM deterministic unit tests replicating exact RearVue 820 captures (`2026-12-17` `tid=169`/`tid=62` & `2026-12-16` `tid=250`/`251`/`10`), zero lock-order changes (`RadarWindowAggregator.lock -> RadarPoseTrailBuffer.trailLock`), and strict `Rule 4.1` Code Lock until Gate 3 PASS.
