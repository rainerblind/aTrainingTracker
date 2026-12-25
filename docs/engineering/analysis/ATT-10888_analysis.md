# Stage 1: Problem Domain & Root Cause Analysis — ATT-10888: Fix `VerticalSpeedAndSlopeDevice` 5-Minute Super-Filter 42% Ascent Undercount & Symmetric `-3000 m/h` Descent VAM Clipping

**Ticket**: `ATT-10888` (`3 SP`, `Bug`, `tier-a`, `severity-major`) | **Epic**: `ATT-166` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-24_03_Nacht` | **Branch**: `feature/ATT-10888` | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-24

---

## 1. Forensic Telemetry Evidence & Root Cause Analysis
* **Fixture Availability Disclosure**: Field capture `2026-12-23_144346` (*Schönbuch Runde #5*, `45.44 km`, Pixel 10, build `5.0.0-dev-2026-12-22_03_Nacht-0b86dee1`) is not stored in this repository (`*Attachments*: None`); root causes were verified directly against `sprint/2026-12-24_03_Nacht` source code and validated analytically + via deterministic synthetic 1–4 min rolling-terrain fixtures totaling `385 m`.
* **Root Cause A — 5-Minute (`300 s`) Boxcar Attenuation in `VerticalSpeedAndSlopeDevice.java` (`L78, L503–586`)**:
  1. `cAltitudeSuperFilter` (`L78`) configures `FilterType.MOVING_AVERAGE_TIME` with `5 * 60 = 300 s`, and `updateAscentAndDescent()` (`L554–586`) accumulates raw tick-by-tick deltas from `cAltitudeSuperFilter` (applying `2.0 m` hysteresis only when stationary).
  2. A 300 s rectangular boxcar has transfer gain $|H(f)| = |\text{sinc}(300 f)|$. On rolling hills lasting 1–4 minutes ($T = 120\text{--}480\text{ s}$), crests smear into adjacent troughs, destroying `42–72%` of true vertical gain/loss (`+222.2 m / -232.0 m` vs ERTS `+384.4 m / -386.3 m` and live `att_fused` `+429.6 m / -432.3 m`).
* **Root Cause B — Symmetric `[-3000, +3000] m/h` Descent VAM Clipping (`ATT-8577`)**:
  1. `[-3000, +3000] m/h` (`±0.833 m/s`) is duplicated across `VerticalSpeedAndSlopeDevice.java:367`, `AttFusedVerticalController.kt:90,629`, `ErtsPostWorkoutRecomputer.kt:1071`, and documented in `SensorType.java:383` and `docs/architecture/sensor_units.md:68,95`.
  2. While `+3,000 m/h` exceeds human climbing power, normal road descents (`-8%..-12%` at `40–50 km/h`) reach `-3,200..-6,000 m/h` and fast alpine/ski descents reach `-7,500 m/h`; all three streams flat-clipped at `-3,000 m/h` for `51–64 s`.

---

## 2. Independent Peer Review & Verification (4-Augen-Prinzip — Rules 69 & 70)
* **Downstream & Sibling Pipeline Audit**:
  * `KinematicAltitudeSlopeEkf.getVamMph()` (`L902`) returns unclamped `slope * speedMps * 3600.0` (`±35%` grade cap); clipping occurs exclusively at `AttFusedVerticalController.kt:629`.
  * `ExtendedRtsAltitudeSlopeSmoother.kt:702` bounds `verticalSpeedMps` to `[-3.0, +3.0] m/s` (`[-10,800, +10,800] m/h`); clipping occurs exclusively at `ErtsPostWorkoutRecomputer.kt:1071`.
  * `VerticalSpeedAndSlopeDevice.computeMaxVerticalStep()` (`L526–533`) uses `BarometricAltitudeFilter.computeSpeedCoupledSlewRateMps(1.6, absSpeed)` (`2.78–4.86 m/s` at `40–70 km/h`), already passing `-6,000..-8,000 m/h` descents unclipped.
  * `SensorType.VERTICAL_SPEED` binds `IntegerFormatter` (no range clamp); no UI chart or cockpit formatter hard-codes `-3000 m/h`; `VehicleDrivingDetector.kt:75` (`15.0 m/s`) is unrelated and untouched.
* **Chosen Asymmetric Bounds `[-8000, +3000] m/h` (Single Source of Truth on `SensorType`)**:
  * Declaring `SensorType.MIN_VERTICAL_SPEED_MPH = -8000.0` and `SensorType.MAX_VERTICAL_SPEED_MPH = 3000.0` covers road (`-3,200..-6,000 m/h`), alpine cycling (`-7,200 m/h`), and skiing (`-7,500 m/h`) without clipping; remains strictly inside `ExtendedRtsAltitudeSlopeSmoother`'s `±10,800 m/h` range so ERTS still clamps `±3.0 m/s` glitches to `[-8000, +3000]`; rejects `±20 m/s` (`±72,000 m/h`) multipath glitches; and incurs **`+0` net LoC** in `ErtsPostWorkoutRecomputer.kt` (`1,489 / 1,492` LoC ceiling!).
* **Chosen Short-Window Hysteresis Design (`21 s` `cAltitudeFilter` + `2.5 m` Peak-Tracking Hysteresis)**:
  * Removing `cAltitudeSuperFilter` (`300 s`) eliminates a redundant `FilterManager` entry and avoids a `FilterManager.myFilterMap` `hashKey` collision (which would double-shift if shortened to `21 s`).
  * Feeding `updateAscentAndDescent()` from the single slew-guarded `21 s` `cAltitudeFilter` output (`mLastHistoryAltitude`) with peak-tracking Schmitt hysteresis (`ASCENT_DESCENT_HYSTERESIS_METERS = 2.5 m`, resetting trend `0` on moving $\rightarrow$ stationary transition, `onAccumulatorsReset()`, `resetOnPauseResumeLocked()`, and `reseedAltitudeFilters()`) yields: `-0.8%` smooth / `-8.6%` worst-case sawtooth error on 1–4 min rolling hills (`385 m`, well within `±15%`); `0.0 m` on 30-min flat baro (`2.9 m` on raw GPS); `0.0 m` on `2026-12-21_195915` basement transients (direct, 21 s filtered, 2-tick plateau) and post-climb pocket squeezes; and exact `6.30 m` slow indoor stair ascent (`REQ-FIL-092.4`).

### Requirement Archaeology & Chesterton's Fence Audit
1. **Original Requirement ID & Target**: Modifies `REQ-FIL-012` (`REQ-FIL-012.4.2`, `REQ-FIL-012.5`, `REQ-FIL-012.6`), `REQ-FIL-021` (`REQ-FIL-021.1`–`.2`), and `REQ-FIL-092` (`REQ-FIL-092.4`), plus net-new `REQ-FIL-102` targeting `VerticalSpeedAndSlopeDevice.java`, `AttFusedVerticalController.kt`, `ErtsPostWorkoutRecomputer.kt`, `SensorType.java`, and `docs/architecture/sensor_units.md`.
2. **Historical Origin & Commit Trace**: `5ea15fa0` (2026-01-06: initial `cAltitudeSuperFilter` `5*60 s` boxcar), `f91352e3` (`ATT-1621`, `REQ-FIL-012`: `[-3000, +3000] m/h`), `8d45376e` (`ATT-5373`: source re-seeding & shift parity), `243e0fbc` (`ATT-8577`, `REQ-FIL-021`: ERTS `m/h` integer binding & `[-3000, +3000]` parity), `c2417671` (`ATT-10650`) & `c230aa03` (`ATT-10836`, `REQ-FIL-092`: pause reset, slew-clamping & stationary pocket-pressure suppression).
3. **Root Reason for Existing Formulation**: `5ea15fa0` lacked elevation hysteresis and used a 300 s boxcar to damp tick-by-tick GPS/baro jitter; `ATT-1621` / `ATT-8577` picked a symmetric `±3000 m/h` outlier ceiling without accounting for fast downhill cycling speeds (`-8%..-12%` at `40–50 km/h`).
4. **Preservation of Core Invariants**: Preserves `N = 15` VAM linear regression, `> 20.0 m` GPS accuracy gate, `< 150 m/h` stationary/low-speed & `< 35 m/h` flat-road deadbands, `+3,000 m/h` climb cap, `>= 15.0 m` source-switch/re-anchor reseeding, `ALTITUDE_CORRECTION_INTENT` shift parity (preserving active trend), `ATT-10650` post-pause reset / 5-sample slope gate / `[-35, 35]%` grade bounds, `ATT-10836` stationary basement transient suppression (`<= 1.0 m`, zero `+3000 m/h` spike), ERTS raw-column immutability & `NULL` safety, and `0` UI/string/DB changes.

---

## 3. Scope Bounding & Complexity Assessment (`ATT-1250`, `REQ-PRO-029`)
* **In Scope (`3 SP`, `tier-a`, no split)**: (1) `SensorType.java` (`MIN_VERTICAL_SPEED_MPH = -8000.0`, `MAX_VERTICAL_SPEED_MPH = 3000.0` + Javadoc); (2) `VerticalSpeedAndSlopeDevice.java` (remove 300 s `cAltitudeSuperFilter`, adopt `21 s` slew-guarded `cAltitudeFilter` + `2.5 m` peak-tracking hysteresis, use `SensorType` VAM bounds); (3) `AttFusedVerticalController.kt` & `ErtsPostWorkoutRecomputer.kt` (use `SensorType` VAM bounds); (4) unit/contract tests + `docs/architecture/sensor_units.md` & `docs/architecture/detailed_design/fusion_ekf.md`.
* **Out of Scope**: `KinematicAltitudeSlopeEkf.kt`, `ExtendedRtsAltitudeSlopeSmoother.kt`, `BarometricAltitudeFilter.kt`, `VehicleDrivingDetector.kt`, UI screens, strings, DB schema.
* **Call-Site Audit**: `cAltitudeSuperFilter` is `private` to `VerticalSpeedAndSlopeDevice`; `@VisibleForTesting` `getLastAltitudeSuperFiltered()`/`setLastAltitudeSuperFiltered()` preserved as anchor accessors; `MAX_VAM_MPH` is `private` to `AttFusedVerticalController`; `ErtsPostWorkoutRecomputer.bindColumnValue` is `internal` (1 prod caller `L1010`).

---

## Change-Request Impact Analysis
* **Affected Requirements**: Updates `REQ-FIL-012` (`.4.2`, `.5`, `.6`), `REQ-FIL-021` (`.1`–`.2`), `REQ-FIL-092` (`.4`) and reserves net-new `REQ-FIL-102` / `TST-FIL-102` (`Target Release: V5.0.0`). **SYS.2/SYS.3 Impact (`REQ-PRO-131.4`)**: Zero new permissions, external sensors, RF profiles, or cloud APIs; traces to existing `SYSREQ-TRK-003`, `SYSREQ-TRK-004`, `SYSREQ-TRK-008`.
* **Affected Architecture Elements**: `SensorType.java` (`656 -> <= 665 / 1,500` LoC), `VerticalSpeedAndSlopeDevice.java` (`817 -> <= 810 / 1,500` LoC), `AttFusedVerticalController.kt` (`654 -> <= 658 / 1,500` LoC), `ErtsPostWorkoutRecomputer.kt` (`1,489 -> <= 1,490 / 1,492` LoC), `docs/architecture/sensor_units.md`, and `docs/architecture/detailed_design/fusion_ekf.md` (`REQ-PRO-114`).
* **Verification Impact & Test Surface**: Update existing `-3000`/300 s assertions in `VerticalSpeedAndSlopeDeviceTest` and `ErtsPostWorkoutRecomputerTest`; add `@Tst("TST-FIL-102.*")` tests across `VerticalSpeedAndSlopeDeviceTest`, `AttFusedDeviceTest`, `ErtsPostWorkoutRecomputerTest`, and `SensorTypeUnitsContractTest` covering rolling 1–4 min hills (`±15%`), stationary jitter (`REQ-FIL-092.4`), `-3,200..-6,000 m/h` unclipped descents, and multipath glitch rejection.
* **Risk Assessment & Invariants**: **HIGH (`tier-a`)** — modifies live ascent/descent integration and cross-pipeline vertical speed bounds. Mitigated by mathematical proof & simulation, unified `SensorType` bounds (`+0` LoC on `ErtsPostWorkoutRecomputer`), preserved `REQ-FIL-092` safety guards, and Gate 3 review prior to any `app/src/` edits.
