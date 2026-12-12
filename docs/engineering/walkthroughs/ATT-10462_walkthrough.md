# Stage 5 Walkthrough: ATT-10462 — Impact-Gated 50-Hz 3D Gyro Quaternion Integrator

**Ticket**: [ATT-10462](https://atrainingtracker.atlassian.net/browse/ATT-10462) | **Parent Epic**: [ATT-166](https://atrainingtracker.atlassian.net/browse/ATT-166) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Requirements**: `REQ-FIL-082` (`.1`–`.4`, `[Verified]`) | **Tests**: `TST-FIL-082` (`.1`–`.4`, `[Verified]`) | **Gate 3**: `ATT-10467` (`PASS`)  
**Evidence Bundle**: `docs/engineering/test_evidence/tickets/ATT-10462/` | **Localization**: `N/A - 0 string changes`

---

## 1. Implementation Summary & LoC Budget
- **Added `ImpactGatedAttitudeEstimator.kt` (`290 / 1,500` LoC)** in `app/src/main/java/com/atrainingtracker/banalservice/odometry/`:
  - Pure-Kotlin, zero-allocation, magnetometer-free, leaf `@Synchronized` 50-Hz 3D body-to-ENU quaternion integrator (`q_next = normalize(q ⊗ exp(0.5 * ω_eff * dt))`) initialized from first valid `ACC` (`5.0 <= ||a|| <= 15.0 m/s²`) or cold-start `ROTVEC` prior to `ACC`.
  - Impact-gated tilt-only Mahony/complementary gravity leveling (`8.6 <= ||a|| <= 11.1 m/s²`, `kp = 0.04 rad/s`, `e = kp * (a_hat × v)`, zero world-Z yaw torque) and stillness-gated 3-axis gyro bias calibration (`||ω|| < 0.04`, `| ||a|| - g | < 0.3`, `||Δω|| < 0.008`, `>= 3.0 s`, `tau = 30.0 s`, clamped `±0.03 rad/s`) with internal `lastGyroTimestampMs` `> 500 ms` gap reset and deterministic `awaitAccAfterResume` post-pause `ACC`-first tilt snap preserving calibrated bias.
  - Wide-hysteresis (`CHART_HYSTERESIS_VZ = 0.707`, `45°/135°`) dual-chart swing-twist world yaw-rate extractor (`North: 2*atan2(qz, qw)` vs `South: 2*atan2(qy, qx)` with `1e-4` pole fallback to `R_2·(ω-b)`) eliminating both SO(3) Berry-phase holonomy and near-south-pole singularities, plus centralized `resolveSwingDampingTauSec(mode)` (`HIGH_SWING_GYRO_NOISE_SCALE_THRESHOLD = 25.0`, `HIGH_SWING_DAMPING_TAU_SEC = 0.50 s`) applying zero-bias Hopf-oscillation damping on high-swing limb-mounted modes (`RUN_HANDHELD`, `RUN_BICEP_ARM`, and `BIKE_FRONT_POCKET`, trading ~0.5 s transient turn lag for zero steady-state bias; `0.0` otherwise).
- **Wired `AttFusedHorizontalController.kt` (`875 / 875` LoC) & `OfflineTelemetryReplayHarness.kt` (`1,374 / 1,375` LoC)**:
  - Primary 50-Hz yaw source for `UnicycleOdometryEkf` & `WORLD_YAW_RATE_radps` with deterministic fallback to `QuaternionGyroProjector(ROTVEC, gyro)` / raw `wz` on missing/stale `ACC` (`> 500 ms`) or invalid `dt`, while preserving `ROTVEC`-projected yaw for `PhoneCarriageClassifier` and `ROTVEC` ingestion for `CanopyHeadingRecoveryHelper` (`0` edits to `AttFusedDevice.kt`, `AttFusedDeviceHardwareHelper.kt`, `QuaternionGyroProjector.kt`, `CanopyHeadingRecoveryHelper.kt`, `PhoneCarriageClassifier.kt`).
- **Architecture & Traceability Sync**: Updated `docs/architecture/detailed_design/fusion_ekf.md` (`v1.0.35`), `docs/architecture.md` (`v1.0.105`), `docs/system/sysreq_live_tracking.md` (`v2.0.25`), and `docs/system/system_software_traceability.md` (`v2.0.29`).

---

## 2. Stage 6 Cold Review Bounce 1/5 Heal
- **Finding 1 (Strict Pocket/Mount-Shift Unlock Test in `AttFusedDeviceTest#testImpactGatedAttitudeWiringFallbackAndPocketShiftPreservation_tstFil082_2`)**: Replaced the vacuous 100 ms `>=` check with an authentic shift-eligible `BIKE_HANDLEBAR` sequence tightly anchored via 8.0 m/s Doppler bearing (`P_psi < 0.2`, `hasAnchoredHeading == true`), a 6-sample constant identity `ROTVEC` (`600 ms` spacing) negative control asserting zero covariance jump and intact heading anchor, and a `90°` `ROTVEC` shift across both `[800..1500]` and `[1700..2600] ms` windows asserting strict `ekf.headingVariance > covBeforeShift + 1.0` (`>= PAUSE_RESUME_HEADING_VAR_RAD2`) and `hasAnchoredHeading == false`.
- **Finding 2 (DRY Swing-Damping Policy & `BIKE_FRONT_POCKET` Doc Parity)**: Centralized `HIGH_SWING_GYRO_NOISE_SCALE_THRESHOLD = 25.0` / `HIGH_SWING_DAMPING_TAU_SEC = 0.50` in `ImpactGatedAttitudeEstimator.resolveSwingDampingTauSec(mode)` consumed by both `AttFusedHorizontalController` (`875/875` LoC) and `OfflineTelemetryReplayHarness` (`1,374/1,375` LoC), added exhaustive `PhoneCarriageMode.entries` unit coverage in `ImpactGatedAttitudeEstimatorTest`, and aligned `REQ-FIL-082.2`, `TST-FIL-082.4`, `fusion_ekf.md`, and this walkthrough to list `BIKE_FRONT_POCKET` (~0.5 s transient turn lag, zero steady-state bias) alongside `RUN_HANDHELD` and `RUN_BICEP_ARM`.

---

## 3. Verification Results (AC 1–4, Static Analysis & Live Emulator Smoke)

| Verification Gate | Measured Result | Threshold / Status |
| :--- | :--- | :--- |
| **AC #1** (`2026-12-11_164256`, `573` clean GNSS chords) | `30 s = 8.58°`, `120 s = 9.08°`, `600 s = 19.75°`, global drift **`+0.017°/min`** | `<= 10° / <= 12° / <= 25° / <= 2.5°/min` (**PASS**) |
| **AC #2** (`120 s` synthetic pocket pitch `±3.5 rad/s` @ `0.7 Hz` + `±12 m/s²` accel) | Cumulative false drift `< 2.0°`, **`0`** chart switches; `0°..180°` static turns `< 0.5°`; near-south-pole (`2°`) & flip-down/`+90°`/flip-up `< 2.0°` | `< 2.0°` & bounded `\|yr\|` (**PASS**) |
| **AC #3** (Missing/stale `ACC`/`GYRO` fallback + `CanopyHeadingRecoveryHelper` & `PhoneCarriageClassifier`) | `AttFusedDeviceTest` `22/22` PASS; `180637` `HH=97.3%`, `WH=0.0%`, `vo=0`, `gct=0` | Zero NaN/exceptions, downstream intact (**PASS**) |
| **AC #4** (Existing corpus regression bounds) | `#47`: `5,347.5 m`, `spdSum=5,265.8 m`, `j45=0`; `#31`: `1,950.2 m`, `maxJ=7.54 m`; `180637`: `5,462.7 m`, `j45=0`; `164256` `REQ-FIL-081`: `outageTotal=6.2 m`, `o2Stat=0.0 m` | All `REQ-FIL-074.3`/`078`/`081` green (**PASS**) |
| **Targeted Unit & Contract Suites** (`8` suites) | **`95/95` PASS** (`ImpactGatedAttitudeEstimatorTest 2/2`, `QuaternionGyroProjectorTest 8/8`, `CanopyHeadingRecoveryHelperTest 3/3`, `AttFusedDeviceTest 22/22`, `OfflineTelemetryReplayHarnessTest 39/39`, `ArchitectureConformanceContractTest 15/15`, `DetailedDesignParityContractTest 3/3`, `InterfaceSignatureDriftContractTest 3/3`) | `0` failures, `0` skipped (**PASS**) |
| **Static Analysis & Build** | `:app:detekt` (`0` issues), `0` new Kotlin/Java compiler warnings, `:app:installDebug` PASS | `0` findings (**PASS**) |
| **Live `emulator-5554` Smoke (`Rule 8.5`)** | Pixel 8 Android 15 AVD cold start `MainActivityWithNavigation`: `APP_PID=20314`, `FATAL_CRASHES=0`; visually inspected screenshot confirms clean cockpit start tab, sensor bar, and route card | `0` crashes/ANRs (**PASS**) |

![ATT-10462 Live Emulator Smoke](img/ATT-10462_smoke.png)
