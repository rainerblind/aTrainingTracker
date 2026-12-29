# Stage 2 Requirement & Test Specification: `ATT-9990`

**Ticket**: `ATT-9990` (`2 SP`, `tier-a`, Verbesserung) | **Target Release**: `V5.0.0` | **Requirements**: `REQ-FIL-068` | **Tests**: `TST-FIL-068`
**System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-006`, `SYSREQ-TRK-010` (`SYS.2`/`SYS.3` unchanged; refines `REQ-FIL-061.1`/`.4`, `REQ-FIL-028.1`, `REQ-FIL-056.2` `fp_50`, `REQ-FIL-057.1` `feedFrontPocketStep`, `REQ-FIL-057.3` `buildFrontPocketCyclingRoadBumpRows`)
**Localization Parity**: `N/A - 0 string changes`

## 1. Formal Requirements (`REQ-FIL-068` `[Planned]`)
- **Attributes**: `Priority: High` | `Type: Functional` | `Verification Method: Unit, Integration`
- **`REQ-FIL-068.1` (3D `rawGyroRms` Integration & Recalibrated `BIKE_JERSEY_BACK` vs `BIKE_FRONT_POCKET` Scoring)**:
  - `PhoneCarriageClassifier.evaluateRawCandidate()` SHALL pass the existing zero-allocation 6-second 3D gyroscope magnitude RMS (`rawGyroRms = if (hasGyro) computeGyroRms { it.rawMagRadPerSec } else null`, fed 3D Euclidean norm $\sqrt{\omega_x^2+\omega_y^2+\omega_z^2}$ via `ingestGyro()`) into `scoreBikeJerseyBack()` and `scoreBikeFrontPocket()` with graceful gyro-free degradation (`rawGyroRms == null` contributes `0.0`).
  - `scoreBikeJerseyBack(o, yawResidualRms, rawGyroRms, baroStepRms)` SHALL score:
    - `meanInclinationDeg`: `28.0..75.0 -> +2.2`, `20.0..<28.0 -> +0.4`, `< 18.0 -> -4.5` (flat-handlebar corner guard), else `0.0`.
    - `swingSdDeg` (monotonic `if/else if`): `< 1.2 -> +0.4`, `<= 7.5 -> +2.8`, `<= 11.5 -> +1.4` (softened torso-sway/bump band), `<= 13.5 -> -1.2`, else `-3.5`.
    - `yawResidualRms` (monotonic `if/else if`): `< 0.06 -> +0.4`, `<= 0.35 -> +2.4`, `<= 0.50 -> +1.0`, else `-1.5`.
    - `rawGyroRms` (when non-null): `>= 1.45 -> -3.2`, `>= 1.15 -> -1.2`, `< 1.15 -> 0.0` (zero ceiling inflation relative to `scoreBikeHandlebar()`).
    - `baroStepRms`: unchanged (`>= 0.15 -> +0.8`, else `+0.2`).
  - `scoreBikeFrontPocket(o, yawResidualRms, rawGyroRms, baroStepRms, dominantFreqHz)` SHALL score:
    - `swingSdDeg`: `>= 15.0 -> +4.6`, `>= 12.5 -> +3.0`, `>= 11.0 -> +0.8`, `>= 9.0 -> -1.2`, `< 9.0 -> -2.8`; `meanInclinationDeg < 18.0 && swingSdDeg < 8.5 -> -2.5`.
    - `yawResidualRms`: `>= 0.50 -> +2.8`, `>= 0.38 -> +1.8`, `>= 0.28 -> +0.6`, `< 0.28 -> -2.0`.
    - `rawGyroRms` (when non-null): `>= 1.45 -> +2.8`, `>= 1.15 -> +1.2`, `< 1.00 -> -2.8`, else (`1.00..<1.15`) -> `-1.0`.
    - `baroStepRms`: unchanged (`>= 0.35 -> +1.0`, `>= 0.26 -> +0.4`, else `-0.8`).
    - `dominantFreqHz in 0.80..1.75`: `+1.0` when `o == null || o.swingSdDeg >= 11.0`, else `+0.2`.
  - `scoreBikeHandlebar()` and `scoreRun*()` SHALL remain unmodified (`REQ-FIL-056.1`).
- **`REQ-FIL-068.2` (Graceful Gyro-Free Fallback & Cross-Mode Invariant Preservation)**:
  - When `TYPE_GYROSCOPE` is absent or stale (`gyroSamples.size < 3`, `yawResidualRms == null`, `rawGyroRms == null`), `scoreBikeJerseyBack()` and `scoreBikeFrontPocket()` SHALL cleanly separate torso back-pocket bumps (`swingSdDeg <= 11.3°`) from trouser front-pocket pedaling (`swingSdDeg >= 15.0°`) via the raised `swingSdDeg` boundary alone without NaN/crash or regression.
  - Downhill coasting `60 s` immunity & `JB -> FP` no-handling upgrade (`REQ-FIL-050.2`/`.3`), `15 s` post-mount refinement & `6 s` bump dwell (`REQ-FIL-061.2`), flat/angled handlebar separation (`REQ-FIL-056`), cycling accel-ACF guard (`REQ-FIL-057`/`REQ-FIL-062`), and `RUN_*`/`WALKING_TRANSITION`/`STATIONARY` regimes SHALL suffer zero regressions.
- **`REQ-FIL-068.3` (16-Session Archived Corpus Parity & LoC/ABI/SWE.3 Contracts)**:
  - `2026-12-01_155709` (*zum Metzger*) SHALL classify `>= 90%` of cycling ticks as `BIKE_JERSEY_BACK` with `0` mid-ride `BIKE_JERSEY_BACK -> BIKE_FRONT_POCKET` swaps (`0.0%` `BIKE_HANDLEBAR`).
  - `2026-12-01_161214` (*Zum andern Metzger*) and `2026-11-22_081402` (*Zum Bäcker #60*) SHALL preserve `BIKE_FRONT_POCKET` dominance (`0.0%` `BIKE_JERSEY_BACK`; `2026-12-01_161214 >= 85%` cycling `FP`, `2026-11-22_081402 >= 53%` overall / `>= 90%` cycling `FP`).
  - All remaining 13 archived sessions (`11-26_202109`, `11-28_090621`, `11-28_114905` `>= 75%` cycling `JB`; `11-27_060307`, `11-29_092819`, `11-30_060556`, `12-01_060535` `> 95%` cycling `HB`; `11-26_162202` `RUN_WH`; `11-30_180637` `RUN_HH`; `11-23_093732`, `11-23_171814`, `11-25_223826` `WALK`; `11-23_182416` `STAT`) SHALL pass with zero regressions.
  - `PhoneCarriageClassifier.kt` SHALL remain strictly `<= 1,500` LoC (`<= 1,499` LoC, max line length `<= 120` chars), preserve `@JvmOverloads` constructor/public ABI (`InterfaceSignatureDriftContractTest`), introduce `0` new Detekt/compiler warnings, and synchronize SWE.3 `docs/architecture/detailed_design/fusion_ekf.md` (`REQ-PRO-114`).

## 2. Acceptance Criteria (Given-When-Then)
- **AC-1 (Jersey back pocket bumps/turns at `8–11.3°` & low 3D gyro)**: *Given* cycling back-pocket telemetry (`inc = 49°–58°`, `swingSdDeg = 8.0–11.3°`, `yawRes = 0.42–0.59 rad/s`, 3D `rawGyroRms = 0.35–0.89 rad/s`, `baro = 2.0–9.5 m/s`) sustained for `>= 10 s`, *When* evaluated by `PhoneCarriageClassifier`, *Then* `BIKE_JERSEY_BACK` wins and stays locked with `0` swaps to `BIKE_FRONT_POCKET`.
- **AC-2 (True trouser front pocket pedaling & gyro-free fallback)**: *Given* front-pocket pedaling (`swingSdDeg = 16°–26°`, `rawGyroRms = 1.7–2.6 rad/s`, `yawRes = 0.45–1.0 rad/s`, `1.1–1.5 Hz`) AND gyro-free mode (`includeGyro = false`, `rawGyroRms == null`), *When* evaluated for both `BIKE_JERSEY_BACK` (`sd <= 11.0°`) and `BIKE_FRONT_POCKET` (`sd >= 16.0°`), *Then* both modes classify accurately in both 3D-gyro and gyro-free modes while downhill coasting `60 s` immunity and `JB -> FP` upgrade remain intact.
- **AC-3 (Flat/angled handlebar & non-cycling immunity)**: *Given* flat/angled handlebar turns (`inc < 18°`, `sd = 6–10°`, `yaw = 0.45–0.50`, `raw3D = 0.50–0.65`) and running/walking/stationary suites, *When* evaluated, *Then* `BIKE_HANDLEBAR` stays locked (`0%` `JB`) and all `RUN_*`/`WALK`/`STAT` modes suffer zero regressions.
- **AC-4 (All 16 archived corpus replays & architecture contracts)**: *Given* archived Pixel 10 telemetry in `/home/rainer/AndroidStudioProjects/aTrainingTracker_raw_telemetry/` and build contract suites, *When* executed, *Then* `2026-12-01_155709 >= 90%` cycling `JB` (`0` `JB -> FP` swaps), `2026-12-01_161214` & `2026-11-22_081402` preserve `FP` dominance (`0%` `JB`), all other 13 sessions pass with zero regressions, and LoC/ABI/SWE.3 contracts pass `100%`.

## 3. Verification Matrix (`TST-FIL-068` `[Planned]`)
| Test ID | Target Suite | Scope & Assertions |
| :--- | :--- | :--- |
| `TST-FIL-068.1` | `PhoneCarriageClassifierTest.kt` (`*_tstFil068_1`) | AC-1 & AC-3: Sustained `10 s` jersey-back torso sway/climb/turn (`sd = 8.5–11.3°`, `yaw = 0.45–0.59`, `raw3D = 0.40–0.89`, `baro = 2.5–9.0 m/s`) commits & holds `BIKE_JERSEY_BACK` (`0` swaps to `FP`); flat-handlebar hard turn (`inc = 5–9°`, `sd = 7–10°`, `yaw = 0.48`, `raw3D = 0.55`) stays `BIKE_HANDLEBAR`; physically consistent 3D `hypot(pitchRate, yawRate)` in `feedWindow50Hz` + aligned `fp_50` & `feedFrontPocketStep`. |
| `TST-FIL-068.2` | `PhoneCarriageClassifierTest.kt` (`*_tstFil068_2`) | AC-2: True trouser front pocket (`161214`/`081402` envelopes: `sd = 16–26°`, `raw3D = 1.71–2.64`, `yaw = 0.45–1.02`), gyro-free fallback (`includeGyro = false`, `rawGyroRms == null`: `JB` at `sd = 10.5°` vs `FP` at `sd = 16.5°`), `tstFil050_2` coasting & `JB -> FP` upgrade, and non-finite `rawGyroMag` guard. |
| `TST-FIL-068.3` | `OfflineTelemetryReplayHarnessTest.kt` (`*_tstFil068_3`) + Regression & Contract Suites | AC-4: Aligned `buildFrontPocketCyclingRoadBumpRows()` (`pitchAmpDeg = 16.0`, 3D `gx` pitch rate -> `rawGyroRms = 1.509 rad/s`, preserving all `tstFil057_3` accel-ACF assertions) + synthetic & conditional archived Pixel 10 corpus replays (`2026-12-01_155709 >= 90%` cycling `JB` & `0` `JB -> FP` swaps, `2026-12-01_161214 >= 85%` cycling `FP` & `0%` `JB`, `2026-11-22_081402` `FP` dominance & `0%` `JB`, plus all other 13 archived sessions zero regressions) + `SpeedAndLocationDevice_ATTFusedTest`, `ArchitectureConformanceContractTest`, `InterfaceSignatureDriftContractTest`, `DetailedDesignParityContractTest`. |
