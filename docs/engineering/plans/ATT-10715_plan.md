# Stage 3 Implementation Plan: ATT-10715 — Damp Fast Left-to-Right Radar Car Wobble During Riding Sway

**Ticket**: [ATT-10715](https://atrainingtracker.atlassian.net/browse/ATT-10715) | **Parent Epic**: [ATT-1286](https://atrainingtracker.atlassian.net/browse/ATT-1286) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Requirements**: `REQ-TRK-105` (`.1`, `.2`, `.4` refined) | **Tests**: `TST-TRK-105` (`.1`–`.4`) | **Code Lock**: Active (`0` edits in `app/src/` or `tools/`)  
**Author**: AI Agent 1 (Lane 1 Author) | **Date**: 2026-12-18

---

## 1. SWE.2 / SWE.3 Architectural Design
* **1A. Sway-Tuned Lateral Kalman & Range-Adaptive Slew-Rate Limiter (`RadarLateralStabilizer.kt`, `REQ-TRK-105.2`)**:
  * Retune constants: `PROCESS_NOISE_Q = 0.25` (`m²/s`), `SIGMA_0_METERS = 0.30` (`m`), `SIGMA_THETA_RAD = 0.045` (`rad ≈ 2.58°`), `C_OMEGA_SEC2 = 0.50` (`s²`).
  * Add `@JvmStatic fun computeMaxLateralSlewMps(rangeMeters: Double): Double` with `SLEW_CLOSE_RANGE_METERS = 15.0`, `SLEW_FAR_RANGE_METERS = 40.0`, `MAX_LATERAL_SLEW_CLOSE_MPS = 2.0`, `MAX_LATERAL_SLEW_FAR_MPS = 0.70`: linearly interpolates `2.0 -> 0.70 m/s` over `[15, 40] m`, clamping below `15 m` to `2.0 m/s`, above `40 m` (and non-finite inputs) to `0.70 m/s`.
  * In `applyKalmanStep()`: compute `rawNextX = state.xHat + kGain * (z - state.xHat)`, `maxStep = computeMaxLateralSlewMps(rangeM.toDouble()) * dtSec`, `nextX = state.xHat + (rawNextX - state.xHat).coerceIn(-maxStep, maxStep)`, update `varianceP = (1.0 - kGain) * pPred`, and advance `stepLaneStateHysteresis(state.laneState, abs(nextX).toFloat())`.
  * **Zero Impact on Analytics**: `BTLERadarDevice.java:790` continues feeding raw unmodified `targets` to `RadarWindowAggregator.onTargetsUpdated()` and `RadarRawTelemetryRecorder` (`0` edits to `BTLERadarDevice.java` or `RadarWindowAggregator.kt`).
* **1B. Post-Turn Breadcrumb Divergence Guard (`RadarPoseTrailBuffer.kt`, `REQ-TRK-105.1`)**:
  * Add constants: `POST_TURN_HEADING_DIVERGENCE_RAD = Math.toRadians(35.0)`, `POST_TURN_DIVERGENT_LATERAL_MIN_M = 3.0`, `MAX_PROJECTION_EXPANSION_LATERAL_M = 5.0`, `MAX_PROJECTION_EXPANSION_DELTA_M = 3.0`.
  * Inside `computeBoundedSignedCrossTrackLocked()` (zero extra heap allocations — scalar local `bestSegHeading = atan2(dy, dx)` alongside `bestSigned`), keep `resolveBoundedResult()` at its existing 6 parameters (Detekt `LongParameterList` clean) and extract a 4-parameter private helper `isDivergentPostTurnProjection(bestSigned: Double, bestSegHeading: Double, frameHeadingRad: Double, rawLat: Double): Boolean` invoked after `resolveBoundedResult()` to reject (`return null`, causing `RadarLateralStabilizer` to fall back cleanly to `rawLat` while retaining live `omega`) if:
    1. **Heading-Divergent Expansion**: `abs(UnicycleOdometryEkf.normalizeAngle(frameHeadingRad - bestSegHeading)) >= POST_TURN_HEADING_DIVERGENCE_RAD && abs(bestSigned) > POST_TURN_DIVERGENT_LATERAL_MIN_M && abs(bestSigned) > abs(x)`, OR
    2. **Off-Road Vertex Expansion**: `abs(bestSigned) > MAX_PROJECTION_EXPANSION_LATERAL_M && abs(bestSigned) > abs(x) + MAX_PROJECTION_EXPANSION_DELTA_M`.
  * Preserves `< 0.30 m` curve projection (`R = 20–50 m`, S-bend, hairpin, physical weave) and `+1.41 m` interior `90°` vertex.
* **1C. Calm `380 ms` Horizontal Overlay & `> 50 m` Far-Range Excursion Attenuation (`RadarOverlayMath.kt` / `RadarEdgeOverlay.kt`, `REQ-TRK-105.4`)**:
  * Increase `HORIZONTAL_ANIMATION_DURATION_MS` from `180` to `380` (consumed directly by `RadarEdgeOverlay.kt` in `rememberSmartOverlayMarkerMotionState` for `TOP_DOWN_VEHICLES` & `COMPACT_BADGE`, and `RadarVerticalRailTargetDot` for `COMPACT_STRIP`).
  * Add `calculateFarRangeLateralGain(rangeMeters: Float): Float` (`FAR_RANGE_LATERAL_ATTEN_START_METERS = 50.0f`, `FAR_RANGE_LATERAL_ATTEN_END_METERS = 120.0f`, `FAR_RANGE_LATERAL_MIN_GAIN = 0.55f`): returns `1.0f` for non-finite or `<= 50 m`, linearly tapering to `0.55f` at `>= 120 m`. Apply to `offsetDelta` in `calculateFullScreenHorizontalFraction()` (keeping `<= 50 m` `1:1` identical, preserving `[0.15, 0.85]` margins, RHT/LHT symmetry, and true lane side).
* **1D. Living SWE.3 & UI Consistency (`docs/design_guidelines.md`, `REQ-PRO-114`)**:
  * Update `docs/architecture/detailed_design/fusion_ekf.md` & `my_btle_device.md` (`DetailedDesignParityContractTest`).
  * **UI Consistency**: Zero new buttons/chips/settings/strings (`0` locales); preserves `TTColor` tokens, 100% touch pass-through, 1D V1/ANT+ edge alignment, Light/Dark/AMOLED contrast; mandatory `Rule 8.5` PNG capture & `read_file` critique (Light EN, Dark DE stress locale, AMOLED) + live `emulator-5554` smoke.

---

## 2. Target LoC Budgets & File Plan (`REQ-PRO-129.2`)
*Exact `wc -l` verified on `feature/ATT-10715` (`0` edits in `app/src/` or `tools/` prior to Gate 3 PASS).*

| File | Current LoC | Target LoC Ceiling | Responsibility |
| :--- | ---: | :--- | :--- |
| `app/src/main/java/com/atrainingtracker/banalservice/devices/radar/RadarLateralStabilizer.kt` | `244` | `<= 310 / 1,500` | Retuned Kalman (`Q=0.25, σ_0=0.30, σ_θ=0.045, c_ω=0.50`) + range-adaptive slew cap (`2.0 -> 0.70 m/s`) |
| `app/src/main/java/com/atrainingtracker/banalservice/devices/radar/RadarPoseTrailBuffer.kt` | `514` | `<= 570 / 1,500` | Two-clause post-turn breadcrumb divergence & off-road expansion guard (zero extra allocations) |
| `app/src/main/java/com/atrainingtracker/trainingtracker/ui/tracking/radar/RadarOverlayMath.kt` | `707` | `<= 760 / 1,500` | `HORIZONTAL_ANIMATION_DURATION_MS = 380` + `calculateFarRangeLateralGain()` (`> 50 m` -> `0.55x`) |
| `app/src/main/java/com/atrainingtracker/trainingtracker/ui/tracking/radar/RadarEdgeOverlay.kt` | `1,370` | `<= 1,385 / 1,500` | KDoc sync verifying `380 ms` calm tween in Smart Overlay + Compact Strip (`Rule 8.5` verified) |
| `app/src/test/java/com/atrainingtracker/banalservice/devices/radar/{RadarPoseTrailBufferTest,RadarLateralStabilizerTest}.kt` | `623` / `321` | `<= 720` / `<= 520` | Post-turn guard tests, `2026-12-18_060947` (`tid=158/160/165/203/19`) replay, close-range pull-out tests |
| `app/src/test/java/com/atrainingtracker/trainingtracker/ui/tracking/radar/{RadarEdgeOverlayTest,RadarTopDownVehicleMarkerTest}.kt` | `4,396` / `1,291` | `<= 4,470` / `<= 1,310` | `> 50 m` far-range gain tests, `380 ms` mid-tween settle updates, `ATT-10715` `Rule 8.5` PNG evidence |
| `docs/architecture/detailed_design/{fusion_ekf.md,my_btle_device.md}` | existing | living update | SWE.3 (`REQ-PRO-114`) stabilizer, post-turn guard & LoC parity |

---

## 3. Atomic Implementation Sequence (Stage 4 — Strictly Post-Gate-3 `PASS`)
1. **Step 0 (`Rule 4.1` Code Lock)**: Run `python3 tools/jira_util.py check-gate <Impl-Plan-Subtask-Key>` (`GATE_PASSED`) before modifying any file in `app/src/`.
2. **Step 1 (`REQ-TRK-105.1`)**: Add `isDivergentPostTurnProjection(bestSigned, bestSegHeading, frameHeadingRad, rawLat)` (4 params, keeping `resolveBoundedResult` at 6 params, `0` hot-path allocations, `:app:detekt` `0`) in `RadarPoseTrailBuffer.kt`; add `@Tst("TST-TRK-105.1")` post-90°-turn test in `RadarPoseTrailBufferTest.kt`.
3. **Step 2 (`REQ-TRK-105.2`)**: Retune Kalman constants and add `computeMaxLateralSlewMps()` + slew-rate clamping in `RadarLateralStabilizer.kt`; apply Chesterton's Fence test alignment in `RadarLateralStabilizerTest.kt` on `L79-94` & `L296-310` (replace `0.33–0.50 s` instantaneous-step thresholds with realistic `<= 1.5 s` close-range pull-out bounds), `L146-150` (prove pocket `omega = 0` converges cleanly vs active-yaw suppression), and `L240` (`l12FlipsTotal <= l2OnlyFlipsTotal` & `< rawFlipsTotal / 5` on the `8`-flip Frame-0 floor, plus strictly lower post-settling L1+L2 lateral RMS/peak jitter than L2-only); add `@Tst("TST-TRK-105.2")` real `2026-12-18_060947` (`tid=158/160/165/203/19`) replay + close-range `<= 15 m` pull-out test.
4. **Step 3 (`REQ-TRK-105.4`)**: Set `HORIZONTAL_ANIMATION_DURATION_MS = 380` and add `calculateFarRangeLateralGain()` (`> 50 m` -> `0.55x @ >= 120 m`) in `RadarOverlayMath.kt` (KDoc sync in `RadarEdgeOverlay.kt`); in `RadarEdgeOverlayTest.kt`, align `L2678` `v2PassingTarget.rangeMeters` `80f -> 45f` (Chesterton's Fence: `TST-TRK-089.1` tests 1D edge-hugging vs 2D lane-guide centering at `1:1` close/mid range), raise settle windows (`L3244`/`3280` & `RadarTopDownVehicleMarkerTest.kt:642` `250L -> 350L`; `L3257` `300L -> 420L` past `380 ms`), add `@Tst("TST-TRK-105.4")` far-range attenuation (`50/80/120/175 m`) test, and capture `ATT-10715` Light/Dark/AMOLED/DE `Rule 8.5` PNGs (`read_file` verified).
5. **Step 4 (SWE.3 Sync, Verification & Evidence)**: Update `fusion_ekf.md` & `my_btle_device.md`, run targeted tests + contracts, `:app:detekt`, live `emulator-5554` verification (`agent_emulator.py exec --ensure`), `verify_requirement_governance.py`, and `tools/auto_gate.py --ticket ATT-10715 --tier tier-a --write-bundle`.

---

## 4. Pre-Submission Architectural Self-Check (`ATT-10186`)
* **Invariants**: `0` edits to `RadarWindowAggregator.kt`, `BTLERadarDevice.java`, `UnicycleOdometryEkf.kt`, `RadarAlertManager.kt`, strings (`0` locales), or SQLite schemas; raw `<= 3.0 m` `RADAR_PASSING_DISTANCE_m` and `.radar_raw.csv.gz` untouched; `<= 50 m` `1:1` horizontal fraction preserved; `R = 20–50 m` curves, S-bends, hairpins, weaves, and interior `90°` corners preserved; live production wiring via `RadarPoseTrailStore -> RadarLateralStabilizer -> BTLERadarDevice -> RadarStateRepository -> RadarEdgeOverlay` (`Rule 81`).
* **Concurrency & Dispatcher Ownership**: `AttFusedImu` `HandlerThread` (50 Hz) & Location callback (1 Hz) acquire strictly leaf `trailLock` (`0` allocations); `BTLERadarDevice` Main-Looper `mHandler` (4–8 Hz) acquires `RadarLateralStabilizer.lock` -> leaf `trailLock` (acyclic DAG); `RadarOverlayMath` is stateless pure math invoked on Compose Main/layout thread (`0` composition-phase snapshot writes).
* **Failure & Rollback Behavior**: All new math guards `isFinite()` (`NaN`/Inf range defaults to conservative `0.70 m/s` slew and `1.0f` overlay gain); post-turn guard returns `null` -> clean `rawLat` fallback; non-finite Kalman steps reset safely to `rawLat`; isolated 3-class + KDoc change on `feature/ATT-10715` for trivial revert.
* **Explicit Test Contract & `@Tst` Linkage (`TST-TRK-105.1`–`.4`)**:
  `./gradlew :app:testDebugUnitTest --rerun --tests "com.atrainingtracker.banalservice.devices.radar.RadarPoseTrailBufferTest" --tests "com.atrainingtracker.banalservice.devices.radar.RadarLateralStabilizerTest" --tests "com.atrainingtracker.banalservice.devices.radar.RadarWindowAggregatorTest" --tests "com.atrainingtracker.banalservice.devices.bluetooth_le.BTLERadarDeviceTest" --tests "com.atrainingtracker.trainingtracker.ui.tracking.radar.RadarEdgeOverlayTest" --tests "com.atrainingtracker.trainingtracker.ui.tracking.radar.RadarTopDownVehicleMarkerTest" --tests "com.atrainingtracker.trainingtracker.build.ArchitectureConformanceContractTest" --tests "com.atrainingtracker.trainingtracker.build.DetailedDesignParityContractTest"`
