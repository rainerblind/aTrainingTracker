# Stage 3 Implementation Plan: ATT-10579 — Rear-Frame Trail-Tangent Heading in `RadarPoseTrailBuffer`

**Ticket**: [ATT-10579](https://atrainingtracker.atlassian.net/browse/ATT-10579) | **Parent Epic**: [ATT-1286](https://atrainingtracker.atlassian.net/browse/ATT-1286) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Requirements**: `REQ-TRK-105` (`REQ-TRK-105.1` refined) | **Tests**: `TST-TRK-105` (`.1`, `.2`, regression `.3`/`.4`) | **Code Lock**: Active (`0` edits in `app/src/`)  
**Author**: AI Agent 1 (Lane 1 Author) | **Date**: 2026-12-15

---

## 1. SWE.2 / SWE.3 Architectural Design
* **1A. Multi-Scale Rear-Frame Trail-Tangent Boresight (`RadarPoseTrailBuffer.kt`, `REQ-TRK-105.1`)**:
  * Add three pre-allocated `DoubleArray(2)` scratch buffers (`scratchP1`, `scratchP2`, `scratchP4`) read/written strictly inside `synchronized(trailLock)` (**0** allocations on 50-Hz `recordPose()` and **0** extra allocations in 4–8 Hz `projectEligibleTargetLocked()`).
  * Add `sampleTrailPointAtArcLocked(targetArcM: Double, pose: InterpolatedPose, outXY: DoubleArray): Boolean` walking backward over breadcrumbs strictly older than `pose.arcLengthM` and anchoring the tip at the latency-compensated interpolated pose `(pose.eastM, pose.northM, pose.arcLengthM)` (preserving exact `tau in [0, 500] ms` latency alignment without reading post-`tau` breadcrumbs).
  * Add `resolveRearFrameHeadingLocked(pose: InterpolatedPose): Double` with step `L = 4.0 m` (`TANGENT_CHORD_STEP_M`), `MIN_TANGENT_SPAN_M = 2.0 m`, `MIN_CHORD_DISP_M = 0.5 m` (`1e-3 m` for short fallback), and `MAX_CHORD_TURN_RAD = PI / 2`:
    1. **Full Multi-Scale (`span >= 16.0 m`)**: Sample `P1(s-4)`, `P2(s-8)`, `P4(s-16)`; compute chords `p1 = atan2(P0-P1)`, `p2 = atan2(P1-P2)`, `pMid = atan2(P0-P2)`, `pBack = atan2(P2-P4)`, `pLong = atan2(P0-P4)`. Compute `dpsiShort = normalizeAngle(p1 - p2)`, `dpsiLong = normalizeAngle(pMid - pBack)`. If any chord displacement `< 0.5 m`, non-finite, or `|dpsiShort| > PI/2` / `|dpsiLong| > PI/2`, degrade cleanly to the 2-chord/single-chord/EKF fallback. Otherwise:
       - `kRaw = minmod(dpsiLong, 2.0 * dpsiShort)` (`0.0` whenever opposite signs -> zero wobble amplification; exact `8/R` on every circle).
       - `kGate = ((abs(kRaw) - 0.015) / 0.020).coerceIn(0.0, 1.0)` (suppresses sub-noise-floor ripple on straight roads while preserving `0.000°` error on all constant curves `R <= 230 m`).
       - `hBase = normalizeAngle(pLong + kGate * kRaw)` (collapses to rock-steady `16 m` chord `pLong` on straight-road wobble).
       - `hOsc = normalizeAngle(p1 + 0.5 * dpsiShort)` (fast `4 m` curve-entry tangent).
       - `w = ((abs(normalizeAngle(p1 - pLong)) - 0.045) / 0.060).coerceIn(0.0, 1.0)`; return `normalizeAngle(hBase + w * normalizeAngle(hOsc - hBase))`.
    2. **Medium Trail (`8.0 m <= span < 16.0 m`)**: 2-chord osculating `normalizeAngle(p1 + 0.5 * dpsiShort)` (guarded by `MIN_CHORD_DISP_M` & `MAX_CHORD_TURN_RAD`).
    3. **Short Trail (`2.0 m <= span < 8.0 m`)**: Single chord `atan2(pose.northM - crumbNorth[crumbHead], pose.eastM - crumbEast[crumbHead])`.
    4. **Bootstrap / Degenerate (`span < 2.0 m` or degenerate chord)**: Fall back cleanly to `pose.headingRad`.
* **1B. Deadband-Gated Steering-Excursion Yaw Weighting (`RadarPoseTrailBuffer.kt`, `REQ-TRK-105.1`)**:
  * Add `computeEffectiveYawRate(poseYawRateRadPs, poseHeadingRad, frameHeadingRad)`: compute `steerDelta = abs(normalizeAngle(poseHeadingRad - frameHeadingRad))`, `steerOmega = (steerDelta - 0.035).coerceAtLeast(0.0) / 0.50` (`0.035 rad ≈ 2.0°` deadband, `0.50 s` time constant), `mag = max(abs(poseYawRateRadPs), steerOmega).coerceAtMost(MAX_YAW_RATE_RADPS)`, preserving the sign of `poseYawRateRadPs`.
  * `projectEligibleTargetLocked()` projects `targetE/N` using `frameHeadingRad` (`cosH/sinH`) and returns `RoadFrameProjection(signedLateral.toFloat(), effectiveYawRate)`. Downstream `RadarLateralStabilizer` (`244` LoC) automatically consumes both without API changes.
* **1C. Living SWE.3 & UI Consistency**:
  * Update `docs/architecture/detailed_design/fusion_ekf.md` and `docs/architecture/detailed_design/my_btle_device.md` (`REQ-PRO-114`) with the rear-frame trail-tangent design and updated `RadarPoseTrailBuffer.kt` LoC ceiling (`<= 480 / 1,500` LoC).
  * **UI Consistency (`docs/design_guidelines.md`)**: `N/A` — zero UI, layout, Compose, or string changes (`0` localization deltas).

---

## 2. Target LoC Budgets & File Plan (`REQ-PRO-129.2`)
*Exact `wc -l` verified on `feature/ATT-10579` (`0` edits in `app/src/` prior to Gate 3 PASS).*

| File | Current LoC | Target LoC Ceiling | Responsibility |
| :--- | ---: | :--- | :--- |
| `app/src/main/java/com/atrainingtracker/banalservice/devices/radar/RadarPoseTrailBuffer.kt` | `363` | `<= 480 / 1,500` | Multi-scale `minmod` rear-frame trail-tangent heading, `tau`-tip arc sampler, deadband steering-excursion yaw rate |
| `app/src/test/java/com/atrainingtracker/banalservice/devices/radar/RadarPoseTrailBufferTest.kt` | `434` | `<= 590 / 1,500` | Split/ground Test #3 to physical curved weave; add `@Tst("TST-TRK-105.1")` wobble rejection, `R=20–50 m` curves, `±π` `tau`-tip, short-trail & degenerate-chord tests |
| `app/src/test/java/com/atrainingtracker/banalservice/devices/radar/RadarLateralStabilizerTest.kt` | `170` | `<= 350 / 1,500` | Add `@Tst("TST-TRK-105.2")` straightaway `80–125 m` wobble chatter (`< Raw` & `< L2-only`), sharp `R=20 m` curve preservation, close-range pull-out, optional `2026-12-15_060541` corpus hook |
| `docs/architecture/detailed_design/{fusion_ekf.md, my_btle_device.md}` | existing | living update | SWE.3 (`REQ-PRO-114`) rear-frame trail-tangent contract & LoC parity (`DetailedDesignParityContractTest`) |

---

## 3. Atomic Implementation Sequence (Stage 4 — Strictly Post-Gate-3 `PASS`)
1. **Step 0 (`Rule 4.1` Code Lock)**: Run `python3 tools/jira_util.py check-gate <Impl-Plan-Subtask-Key>` (`GATE_PASSED`) before modifying any file in `app/src/`.
2. **Step 1 (`REQ-TRK-105.1`)**: Implement `sampleTrailPointAtArcLocked()`, `resolveRearFrameHeadingLocked()`, `minmod()`, `chordHeadingOrNaN()`, and `computeEffectiveYawRate()` in `RadarPoseTrailBuffer.kt` (`<= 480 / 1,500` LoC, zero allocations in `recordPose()` and `projectEligibleTargetLocked()`, `:app:detekt` `0`).
3. **Step 2 (`TST-TRK-105.1`, `.2`)**: Update `RadarPoseTrailBufferTest.kt` (grounded physical curved weave + new `@Tst("TST-TRK-105.1")` method covering straight-road `±3–8°`/`24.8°` wobble at `80–125 m`, `R = 20/30/40/50 m` curves, `tau`-tip `±π` wrap, short-trail tiers, and degenerate chords) and `RadarLateralStabilizerTest.kt` (new `@Tst("TST-TRK-105.2")` method proving straightaway chatter `< Raw` & `< L2-only`, sharp `R = 20 m` curve preservation, close-range pull-out preservation, and conditional `2026-12-15_060541` archive replay if present).
4. **Step 3 (SWE.3 Sync & Verification)**: Update `fusion_ekf.md` & `my_btle_device.md`, run Tier-1 targeted tests + regression suites, `:app:detekt`, `:app:pmdMain`, `verify_requirement_governance.py`, and `tools/auto_gate.py --ticket ATT-10579 --tier tier-a --write-bundle`.

---

## 4. Pre-Submission Architectural Self-Check (`ATT-10186`)
* **Invariants**: `0` edits to `BTLERadarDevice.java` (`1,496/1,500`), `AttFusedHorizontalController.kt`, `RadarLateralStabilizer.kt`, `UnicycleOdometryEkf.kt`, UI/audio, strings (`0` locales), or SQLite schemas; raw `<= 3.0 m` `RADAR_PASSING_DISTANCE_m`, raw `parseV2ThreatPacket()`, and `.radar_raw.csv.gz` untouched; `0.3–0.5 s` close-range `15–30 m` overtake pull-out preserved (`<= 2.0°` steer deadband adds `0.0` variance); `tau` latency interpolation, `±π` wrap, hairpin window, `> 0.5 m` off-end overshoot guard, and `queryLatestEligibleYawRateAbs()` preserved; wired live via existing `RadarPoseTrailStore -> RadarLateralStabilizer -> BTLERadarDevice` production path (`Rule 81`).
* **Concurrency & Dispatcher Ownership**: `AttFusedImu` `HandlerThread` (50 Hz) & Location callback (1 Hz) call `recordPose()` acquiring solely leaf `trailLock` outside `ekf` (`0` allocations, untouched); `BTLERadarDevice` Main-Looper `mHandler` (4–8 Hz) calls `RadarLateralStabilizer.stabilizeTargets()` acquiring `RadarLateralStabilizer.lock` -> leaf `trailLock` strictly before `threatLock` (acyclic DAG); `scratchP1`/`scratchP2`/`scratchP4` are accessed exclusively under `synchronized(trailLock)`.
* **Failure & Rollback Behavior**: Every angle and chord checks `isFinite()`, `normalizeAngle()`, minimum displacement, and `<= PI/2` turn bound; short trails (`< 2 m`) or degenerate loops fall back cleanly to `pose.headingRad`; `< 1.5 m/s` / non-handlebar / stale `> 1.5 s` / trail `< d_euclid` / `> 0.5 m` off-end overshoot / `> 20 m` lateral / non-finite returns `null` (clean Layer 2 fallback); isolated single-class change on `feature/ATT-10579` for trivial revert.
* **Explicit Test Contract & `@Tst` Linkage (`TST-TRK-105.1`–`.4`)**:
  `./gradlew :app:testDebugUnitTest --rerun --tests "com.atrainingtracker.banalservice.devices.radar.RadarPoseTrailBufferTest" --tests "com.atrainingtracker.banalservice.devices.radar.RadarLateralStabilizerTest" --tests "com.atrainingtracker.banalservice.devices.bluetooth_le.BTLERadarDeviceTest" --tests "com.atrainingtracker.banalservice.devices.AttFusedDeviceTest" --tests "com.atrainingtracker.trainingtracker.build.ArchitectureConformanceContractTest" --tests "com.atrainingtracker.trainingtracker.build.DetailedDesignParityContractTest"`
