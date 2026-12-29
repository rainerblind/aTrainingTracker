# Stage 2 Requirement & Test Specification: ATT-10705 — Post-Workout ERTS Altitude Drift & Handlebar Wind Baro Turbulence

**Ticket**: [ATT-10705](https://atrainingtracker.atlassian.net/browse/ATT-10705) | **Parent Epic**: [ATT-166](https://atrainingtracker.atlassian.net/browse/ATT-166) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Reserved IDs**: `REQ-FIL-093` (`.1`–`.4`), `TST-FIL-093` (`.1`–`.4`) | **Localization Parity**: `N/A - 0 string changes`  
**Author**: AI Agent 1 (Lane 2 Author) | **Date**: 2026-12-18

---

## 1. Formal Requirement Specification (`REQ-FIL-093`)
- **Title**: Post-Workout ERTS GPS-Immune Cross-Pause Altitude Continuity, Sidecar Raw Barometer Fallback & Handlebar Wind-Turbulence Pre-Filtering (`ATT-10705`) `[Planned]`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-008`
- **Priority**: High | **Type**: Functional | **Verification Method**: Unit, Integration
- **Implementation**: `ExtendedRtsAltitudeSlopeSmoother.kt`, `ErtsPostWorkoutRecomputer.kt`, `PhoneCarriageMode.kt`, `KinematicAltitudeSlopeEkf.kt`, `BarometricAltitudeFilter.kt`, `OfflineTelemetryReplayHarness.kt` *(pure-Kotlin sidecar baro helper grounded in Stage 4 per `Rule 8.7`)*

### Normative Clauses (`REQ-PRO-161` Q1–Q5 Compliant)
1. **DEM-Only Post-Pause Thermal Equilibration & Bidirectional Same-Location RTS Datum Continuity (`REQ-FIL-093.1`)**:
   - `ExtendedRtsAltitudeSlopeSmoother` SHALL restrict `computePostPauseBaroBiasDriftM()` paired `dBaro - dRef` accumulation strictly to non-GPS (DEM) reference samples (`!sample.referenceIsGps`, preventing noisy/lagging GPS references from activating `postPauseEquilibrationActive`), seed baro-equipped same-location pauses when `!postPauseEquilibrationActive` with `p[0][0] = max(SAME_LOCATION_PAUSE_ALT_VAR, prior.prevEndAltVarM2)` (retaining `0.25 m²` pinning when DEM equilibration is active), and propagate the boundary datum update `Δh = next.startAlt - curr.endAlt` rigidly back into `curr` via exact bounded RTS gain `C = min(1.0, curr.endAltVarM2 / next.priorAltVarM2)` (shifting `altitudeM` by `+C * Δh`, shifting finite `b_baro` bounds by `-C * Δh`, and propagating posterior variance reduction to both `curr.endAltVarM2` and `curr.startAltVarM2` across multi-pause chains while preserving slopes, `verticalSpeedMps`, ascent/descent, relocation resets, and weather-front resistance).
2. **Streaming `.phone_raw.csv.gz` 1-Hz Median Raw Barometer Fallback (`REQ-FIL-093.2`)**:
   - In `ErtsPostWorkoutRecomputer`, whenever `WorkoutSamples.db` has no raw barometer device column (`baroAltColName == null`), the recomputer SHALL resolve any intact finalized or crash-salvaged `.phone_raw.csv.gz` sidecar (`RawSensorSidecarFiles.resolvePhoneRawSidecar()`), stream `PhoneRawChannel.BARO` rows in $O(N)$ memory via `PhoneRawTelemetryReader.streamRowsWhile()` (early-halting on `BARO`/`ACC`/`GYRO` `epochMs` past workout end with overflow-safe bounds while ignoring stale `GNSS`/`GNSS_FUSED`/`STATE`), compute centered 1-second intra-bucket median ISA altitude aligned to reconstructed row timestamps (requiring `>= 50%` coverage `validBuckets >= 2 && validBuckets * 2 >= timestampsMs.size` and pure-helper `v1`-to-`v0` ISA conversion without modifying `PhoneRawTelemetryRow.fromCsvLine()`), and feed the raw series through `detectAndCompensateBaroResetSteps()`, `BarometricAltitudeFilter.filterSlewOnly()`, and `inferLegacyCarriageModeAt()` without mixing MSL `ALTITUDE_att_fused` into isolated missing-baro gap rows—preserving explicit DB barometer column precedence, raw device-column immutability (`REQ-FIL-017.3`), and transparent fallback when the sidecar is absent, empty, severely truncated (`< 50%`), corrupt, or BARO-free.
3. **Handlebar Wind-Turbulence Pre-Filtering & Variance Calibration (`REQ-FIL-093.3`)**:
   - `PhoneCarriageMode.BIKE_HANDLEBAR` SHALL configure `baroMedianWindowSize = 5`, `rBaroM2 = 0.75`, and `ertsBaroVarianceM2 = 0.75` (retaining `baroMaxSlewRateMps = 1.2` and `BIKE_HANDLEBAR < BIKE_JERSEY_BACK (1.5) < BIKE_FRONT_POCKET (2.0)` variance ordering) so `1–2 s` `10–20 m` aerodynamic wind gusts are rejected before live EKF and post-workout ERTS updates without lagging genuine climbs.
4. **Closed-Loop Closure, Post-Pause Climb Fidelity & Non-Regression (`REQ-FIL-093.4`)**:
   - Replaying `2026-12-18_060947` across its 277 s bakery auto-pause and return climb SHALL achieve closed-loop ERTS drift `|ALT_end - ALT_start| <= 2.5 m`, `|ASCENT - DESCENT| <= 3.0 m`, and `>= 75%` preservation of the `~+4.1 m` post-bakery barometric climb (`06:17:21–06:18:14`), while keeping `10–20 m` 1-s handlebar wind gusts free of `b_baro` corruption or spurious slope spikes across live EKF and ERTS and keeping all existing ERTS/EKF/carriage/replay suites and SWE.3 `fusion_ekf.md` parity regression-free.

### Chesterton's Fence (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Net-new `REQ-FIL-093`, refining `REQ-FIL-060.1`/`.2` (`ATT-9857`), `REQ-FIL-076.1` (`ATT-10321`), and `REQ-FIL-028.3`/`.4` (`ATT-8890`).
2. **Historical Origin & Commit Trace**: `ATT-8890` (`REQ-FIL-028`), `ATT-9857` (`REQ-FIL-060`), `ATT-10321` (`REQ-FIL-076`), `ATT-10460` (`REQ-FIL-084`).
3. **Root Reason for Existing Formulation**: `ATT-9857` calibrated `POST_PAUSE_DRIFT_ACTIVATION_M = 2.0 m` and `p[0][0] = 0.25 m²` against clean `±2 m` DEM references for indoor thermal shop pauses; `ATT-8890` assigned `BIKE_HANDLEBAR` minimal baro filtering (`3 / 0.25`) assuming clean handlebar ambient pressure.
4. **Preservation of Core Invariants**: Retains DEM-referenced shop-pause equilibration (`TST-FIL-060.1`/`.3`), relocation resets (`TST-FIL-060.2`), coarse-GPS cold-start backward coupling & `+12 m` weather fronts (`TST-FIL-076.1`), Baro-before-Ref / pocket-extraction guards (`TST-FIL-077.2`), `hb < jb < fp` baro variance ordering (`TST-FIL-028.4`, `TST-FIL-061.2`), explicit DB baro column precedence, raw column immutability (`REQ-FIL-017.3`), and `0` UI/string/DB changes.

---

## 2. Acceptance Criteria (Given-When-Then)
- **AC-1 (`REQ-FIL-093.1`, `.2`, `.4`)**: *Given* `2026-12-18_060947` replayed through `ExtendedRtsAltitudeSlopeSmoother` / `ErtsPostWorkoutRecomputer` across its 277 s auto-pause and return climb, *When* post-workout smoothing completes, *Then* `|ALT_end - ALT_start| <= 2.5 m` (down from `-9.22 m`) and `|ASCENT - DESCENT| <= 3.0 m` (down from `6.2 m`).
- **AC-2 (`REQ-FIL-093.1`, `.4`)**: *Given* the post-bakery climb (`06:17:21–06:18:14`, `~+4.1 m` baro climb) with lagging GPS altitude reference, *When* smoothed by ERTS, *Then* ERTS preserves `>= 75%` of the barometric climb rather than flattening it to `+0.77 m`.
- **AC-3 (`REQ-FIL-093.3`, `.4`)**: *Given* 1 s wind-induced baro spikes up to `10–20 m` in `BIKE_HANDLEBAR` mode and all existing `ExtendedRtsAltitudeSlopeSmootherTest` / `KinematicAltitudeSlopeEkfTest` suites, *When* processed by both live EKF and post-workout ERTS, *Then* wind gusts do not corrupt `b_baro` or create spurious slope spikes, and all existing tests pass.

---

## 3. Test Specification & Traceability Matrix (`TST-FIL-093`)
| Test ID | Target Suite (`app/src/test/...`) | Verification Scope (`5` `@Tst` Methods) | Maps To |
| :--- | :--- | :--- | :--- |
| `TST-FIL-093.1` | `ExtendedRtsAltitudeSlopeSmootherTest.kt` | `computePostPauseBaroBiasDriftM()` returns `0.0` on `referenceIsGps == true` lagging climb/swing while retaining DEM shop-pause activation (`TST-FIL-060.1`); bidirectional same-location RTS eliminates GPS cross-pause cliff (`<= 0.5 m`) across 2- & 3-segment chains (propagating both `endAltVarM2` & `startAltVarM2`, non-finite guards), preserving slopes, relocations, & weather fronts. | `REQ-FIL-093.1` |
| `TST-FIL-093.2` | `ErtsPostWorkoutRecomputerTest.kt` | Streaming `.phone_raw.csv.gz` `PhoneRawChannel.BARO` 1-Hz centered median fallback when DB baro col absent and coverage `>= 50%` (sub-second `10–20 m` spike rejection, `BARO`/`ACC`/`GYRO` overflow-safe early halt ignoring stale `GNSS`/`STATE`, pure-helper `v0` ISA fallback keeping `PhoneRawTelemetryRow.fromCsvLine()` intact, gap-safe `null` without MSL mixing in filter & `inferLegacyCarriageModeAt()`, DB baro precedence, `< 50%`/corrupt/absent fallback, `REQ-FIL-017.3`). | `REQ-FIL-093.2` |
| `TST-FIL-093.3` | `KinematicAltitudeSlopeEkfTest.kt`, `ExtendedRtsAltitudeSlopeSmootherTest.kt`, `PhoneCarriageClassifierTest.kt` | `BIKE_HANDLEBAR` profile (`window = 5`, `rBaroM2 = ertsBaroVarianceM2 = 0.75`, `slew = 1.2`, `hb < jb < fp`); `10–20 m` 1-s wind spikes on flat & climbing rides cause no `b_baro` corruption or spurious slope spikes in live EKF or ERTS while climbs stay unattenuated. | `REQ-FIL-093.3` |
| `TST-FIL-093.4` | `ExtendedRtsAltitudeSlopeSmootherTest.kt`, `ErtsPostWorkoutRecomputerTest.kt`, `OfflineTelemetryReplayHarnessTest.kt` + Contract Suites | Compact `2026-12-18_060947` closed-loop ride replay (`|ALT_end - ALT_start| <= 2.5 m`, `|ASC - DESC| <= 3.0 m`, post-bakery climb `>= 75%`), full `TST-FIL-028/033/045/048/060/061/076/077` non-regression, LoC/ABI/SWE.3 (`fusion_ekf.md`), and `:app:detekt` (`0`). | `REQ-FIL-093.4` |
