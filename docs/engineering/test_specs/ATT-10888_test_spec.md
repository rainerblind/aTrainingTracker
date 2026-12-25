# Stage 2: Requirement & Test Specification — ATT-10888: Short-Window Hysteresis Rolling-Terrain Ascent/Descent & Asymmetric `[-8000, +3000] m/h` VAM Bounds

**Ticket**: `ATT-10888` (`3 SP`, `Bug`, `tier-a`, `severity-major`) | **Epic**: `ATT-166` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-24_03_Nacht` | **Requirements**: `REQ-FIL-102` (refining `REQ-FIL-012`, `REQ-FIL-021`, `REQ-FIL-092`) | **Test Specs**: `TST-FIL-102` (updating `TST-FIL-004`, `TST-FIL-021`, `TST-FIL-092`)  
**Branch**: `feature/ATT-10888` | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-24

---

## 1. Requirement Specification (`REQ-FIL-102`, `REQ-PRO-161` Q1–Q5 Compliant)
* **Attributes**: `Priority`: High | `Type`: Functional | `Verification Method`: Unit, Integration | `System Requirement(s)`: `SYSREQ-TRK-003`, `SYSREQ-TRK-004`, `SYSREQ-TRK-008` | `Localization Parity`: `N/A - 0 string changes`.
* **Normative Clauses (Atomic Single `SHALL` per Sub-Requirement)**:
  1. **`REQ-FIL-102.1` (Short-Window Filtered Altitude with Peak-Tracking Hysteresis)**: `VerticalSpeedAndSlopeDevice` SHALL compute cumulative `ASCENT` and `DESCENT` from its slew-guarded `21 s` filtered altitude using `2.5 m` peak-tracking hysteresis (retiring the legacy `300 s` boxcar filter and resetting active trend to neutral on moving-to-stationary transitions, pause/resume, source transitions, and accumulator resets) such that rolling 1–4 minute climbs totaling ~385 m remain within `±15%` of ground truth while suppressing stationary barometric/GPS jitter and pocket-pressure transients (`<= 1.0 m` per `REQ-FIL-092.4`).
  2. **`REQ-FIL-102.2` (Canonical Asymmetric Physical VAM Bounds `[-8000, +3000] m/h`)**: `SensorType`, `VerticalSpeedAndSlopeDevice`, `AttFusedVerticalController`, and `ErtsPostWorkoutRecomputer` SHALL enforce a single canonical asymmetric `VERTICAL_SPEED` bound of `[-8000, +3000] m/h` (`SensorType.MIN_VERTICAL_SPEED_MPH`, `SensorType.MAX_VERTICAL_SPEED_MPH`) so fast descents (`-3,200..-6,000 m/h` at `-8%..-12%` and `40–50 km/h`, up to `-8,000 m/h`) pass unclipped while preserving the `+3,000 m/h` climb ceiling and clamping extreme GPS multipath step glitches (`±20 m/s` / `±3.0 m/s` ERTS).
  3. **`REQ-FIL-102.3` (Unit Dictionary, SWE.3 Parity & Vertical Pipeline Non-Regression)**: `SensorType.java`, `docs/architecture/sensor_units.md`, and `docs/architecture/detailed_design/fusion_ekf.md` SHALL reflect the unified `[-8000, +3000] m/h` bounds (retaining `ATT-8577` provenance) while preserving `REQ-FIL-012` deadbands & calibration shift parity, `REQ-FIL-092` post-pause warm-up & spike guards, and ERTS raw-column immutability & `NULL` safety.
* **Q1–Q5 Quality Audit**: `Q1` Quantitative (`±15%` on ~385 m rolling 1–4 min hills, `21 s` window, `2.5 m` hysteresis, `<= 1.0 m` stationary transient, `[-8000, +3000] m/h`); `Q2` Complete boundaries (smooth & sharp rolling hills, 30-min flat baro/GPS, post-climb stop + pocket squeeze, `2026-12-21_195915` basement startup, slow indoor stairs, `-3,200..-8,000 m/h` descents, `±20 m/s` & `±3.0 m/s` glitches, `NaN`/`null`); `Q3` Consistent with `REQ-FIL-012`, `REQ-FIL-021`, `REQ-FIL-092` (Chesterton's Fence below); `Q4` Pure-JVM & Robolectric deterministic tests; `Q5` Bidirectional `SYSREQ-TRK-003/004/008 <-> REQ-FIL-102 <-> TST-FIL-102`.

### Requirement Archaeology & Chesterton's Fence Audit
1. **Original Requirement ID & Target**: Modifies `REQ-FIL-012` (`.4.2`, `.5`, `.6`), `REQ-FIL-021` (`.1`–`.2`), and `REQ-FIL-092` (`.1`, `.4`), adding `REQ-FIL-102` across `VerticalSpeedAndSlopeDevice.java`, `AttFusedVerticalController.kt`, `ErtsPostWorkoutRecomputer.kt`, `SensorType.java`, and `docs/architecture/sensor_units.md`.
2. **Historical Origin & Commit Trace**: `5ea15fa0` (`300 s` `cAltitudeSuperFilter`), `f91352e3` (`ATT-1621`, `[-3000, 3000] m/h`), `8d45376e` (`ATT-5373`), `243e0fbc` (`ATT-8577`, ERTS `[-3000, 3000]`), `c2417671` (`ATT-10650`), `c230aa03` (`ATT-10836`).
3. **Root Reason for Existing Formulation**: `5ea15fa0` damped un-hysteresized tick-by-tick elevation jitter via a `300 s` boxcar; `ATT-1621`/`ATT-8577` picked a symmetric `±3000 m/h` outlier ceiling that flat-clipped legitimate road cycling descents (`-3,200..-6,000 m/h`).
4. **Preservation of Core Invariants**: Preserves `N = 15` linear regression VAM, `> 20.0 m` GPS accuracy & `< 150`/`35 m/h` deadbands, `+3,000 m/h` climb cap, multipath clamping, `>= 15.0 m` source-switch/re-anchor reseeding, `ALTITUDE_CORRECTION_INTENT` shift parity, `ATT-10650` post-pause reset/5-sample slope gate/`[-35, 35]%` bounds, `ATT-10836` stationary basement suppression & slow stair ascent, ERTS raw-column immutability & `NULL` safety, and `0` UI/string/DB changes.

* **Acceptance Criteria (Given-When-Then)**:
  * **AC1 (Rolling-Terrain Ascent/Descent & Stationary Suppression)**: *Given* a rolling profile of 1–4 minute hills totaling `385 m`, *When* processed by `VerticalSpeedAndSlopeDevice` using `2.5 m` peak-tracking hysteresis on `21 s` slew-guarded altitude, *Then* `ASCENT` and `DESCENT` stay within `±15%` of `385 m` while stationary jitter (`2026-12-21_195915`) and post-climb pocket squeezes stay `<= 1.0 m` (`REQ-FIL-092.4`).
  * **AC2 (Asymmetric `[-8000, +3000] m/h` VAM Bounds)**: *Given* fast descents at `-8%..-12%` and `40–50 km/h` (true VAM `-3,200..-6,000 m/h`), *When* computed across `VerticalSpeedAndSlopeDevice`, `AttFusedVerticalController`, and `ErtsPostWorkoutRecomputer`, *Then* `VERTICAL_SPEED` is NOT clipped at `-3000 m/h` while extreme multipath glitches (`±20 m/s`, `±3.0 m/s` ERTS) clamp cleanly to `[-8000, +3000] m/h`.
  * **AC3 (Regression & Contract Parity)**: *Given* all vertical speed, slope, ascent/descent, ERTS, and unit-dictionary test suites plus new rolling-hill and fast-descent tests, *When* executed, *Then* 100% pass with zero regressions.

---

## 2. Test Specification (`TST-FIL-102`)
* **`TST-FIL-102.1`** (`VerticalSpeedAndSlopeDeviceTest#testRollingTerrain1To4MinHills_shortWindowHysteresisWithin15PctAndSuppressesJitter_tstFil102_1`):
  * Drive real `21 s` `TimedMovingAverageFilter` with 12 rolling hills (`60–240 s`, `385.0 m` up/down — both smooth+baro noise and worst-case sawtooth), asserting `ASCENT` and `DESCENT` within `[327.25, 442.75] m` (`±15%`); verify 30-min flat baro noise `<= 1.0 m`, post-climb stop + 2-tick `+18 m` pocket squeeze `0.0 m` phantom gain, and `2026-12-21_195915` basement transient `<= 1.0 m` (`TST-FIL-092.4`).
* **`TST-FIL-102.2`** (`VerticalSpeedAndSlopeDeviceTest#testFastDescentVamUnclippedToMinus8000AndMultipathGlitchClamped_tstFil102_2`, `AttFusedDeviceTest#testAttFusedFastDescentVamUnclippedToMinus8000AndGlitchClamped_tstFil102_2`, `ErtsPostWorkoutRecomputerTest#testErtsFastDescentVamUnclippedToMinus8000AndExtremeClamped_tstFil102_2`):
  * Assert `-3,200`, `-4,500`, and `-6,000 m/h` descents pass unclipped across all three pipelines (`VerticalSpeedAndSlopeDevice`, `AttFusedVerticalController` via `AttFusedDevice`, `ErtsPostWorkoutRecomputer`), while extreme `-20 m/s` / `-3.0 m/s` clamp to `-8000 m/h` and `+20 m/s` / `+3.0 m/s` clamp to `+3000 m/h` with `NaN`/`null` safety preserved.
* **`TST-FIL-102.3`** (`SensorTypeUnitsContractTest#verticalSpeedAsymmetricBounds_matchSensorTypeConstantsAndDocs_tstFil102_3` + Full Vertical/Contract Regression):
  * Assert `SensorType.MIN_VERTICAL_SPEED_MPH == -8000.0`, `SensorType.MAX_VERTICAL_SPEED_MPH == 3000.0`, `docs/architecture/sensor_units.md` documents `[-8000, 3000]` + `ATT-8577`, and all vertical/ERTS/architecture/detailed-design/interface-drift suites pass (`Localization Parity: N/A - 0 string changes`).

---

## 3. Traceability Matrix

| Requirement ID | Description | Test Case ID | Verification Method |
| :--- | :--- | :--- | :--- |
| `REQ-FIL-102.1` | `21 s` + `2.5 m` peak-tracking hysteresis rolling hills (`±15%`) & stationary jitter (`<= 1.0 m`) | `TST-FIL-102.1`, `TST-FIL-092` | Pure-JVM Unit |
| `REQ-FIL-102.2` | Canonical asymmetric `[-8000, +3000] m/h` VAM bounds across live + ERTS & glitch clamp | `TST-FIL-102.2`, `TST-FIL-004`, `TST-FIL-021` | Unit & Robolectric Integration |
| `REQ-FIL-102.3` | `SensorType` constant / `sensor_units.md` / `fusion_ekf.md` parity & non-regression | `TST-FIL-102.3` | Contract & Regression |
