# Stage 1: Problem Domain & Root Cause Analysis — ATT-10462: Impact-Gated 50-Hz 3D Gyro Quaternion Integrator

**Ticket**: `ATT-10462` (`5 SP`, `Verbesserung`, `tier-a`) | **Epic**: `ATT-166` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-12_01_Früh` | **Branch**: `feature/ATT-10462` | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-12

---

## 1. Forensic Telemetry Evidence & Visual Diagnosis (`Rule 8.5`)
Inspected Jira attachment `plot5_yaw_smoking_gun.png` (`/tmp/plot5_yaw_smoking_gun.png` via `read_file`) and independently replayed `/home/rainer/.gemini/antigravity/brain/d425e6c5-760c-460f-b655-1fbf304c655f/scratch/2026-12-11_164256.phone_raw.csv.gz` (Pixel 10, 4.5 h Tübinger Weihnachtsmarkt walk, phone vertical upside-down in front trouser pocket; `1,615,124` `ACC`, `807,561` `GYRO`, `814,382` `ROTVEC` rows in `0..16,040 s`) plus archived cycling/running sessions (`#31` `2026-12-02_060348`, `#47` `2026-12-02_190618`, `2026-12-01_060535` HB, `2026-12-01_155709` JB, `2026-12-01_161214` FP):

| Method / Telemetry Session (`acc <= 6 m`, `net >= 5 m`, `straight >= 0.90`) | 30 s Med | 120 s Med | 600 s Med | Global Drift (4.5 h) |
| :--- | ---: | ---: | ---: | ---: |
| `ROTVEC` (`GAME_ROTATION_VECTOR` swing-twist, `164256`) | `25.86°` | `80.36°` | `74.29°` | `+2,904.4°` (`+11.58°/min`) |
| Naive `QuaternionGyroProjector(q_ig, ω)` ($\int (R(q)\omega)_z dt$, `164256`) | `58.51°` | `127.11°` | `74.89°` | `+6,673.5°` (`+26.56°/min`) |
| **`ImpactGatedAttitudeEstimator` (swing-twist $\Delta\psi/\Delta t$, `164256`)** | **`8.38°`** | **`8.32°`** | **`13.71°`** | **`-36.2°` (`-0.14°/min`)** |
| Cycling `#31` (`2026-12-02_060348`, 30 s vs `GNSS`) | **`21.08°`** vs `74.23°` (`ROTVEC`) | — | — | `3.5×` lower 30 s error |
| Front-Pocket Bike (`2026-12-01_161214`) / Handlebar (`060535`) / Run `#47` | **`28.71°`** vs `57.53°` / **`4.11°`** vs `4.10°` / **`14.22°`** vs `13.28°` | — | — | Parity on HB/Run; `2×` better FP |

* **Visual Diagnosis (`plot5_yaw_smoking_gun.png`)**: Blue `GAME_ROTATION_VECTOR` trace stays flat during stationary blocks (`65–170 min`, `200–243 min`) and plunges monotonically (`-35°` to `-50°/min`, reaching `-2,950°`) exclusively during walking segments, whereas orange impact-gated 3D gyro quaternion stays flat and nearly linear across all 265 minutes.

---

## 2. Independent Peer Review & Verification (4-Augen-Prinzip — Rules 69 & 70)
Audited `QuaternionGyroProjector.kt` (`157` LoC), `AttFusedHorizontalController.kt` (`869 / 875` LoC), `AttFusedDevice.kt` (`660` LoC), `AttFusedDeviceHardwareHelper.kt` (`543` LoC), `CanopyHeadingRecoveryHelper.kt` (`336` LoC), `PhoneCarriageClassifier.kt` (`1,434` LoC), and `OfflineTelemetryReplayHarness.kt` (`1,367 / 1,375` LoC):
1. **Verified Ticket RCA — Accelerometer Tilt Rectification**: `AttFusedHorizontalController.ingestGyroEvent()` (`:196-206`) and `OfflineTelemetryReplayHarness.kt` (`:715-718`) project body gyro through Android `TYPE_GAME_ROTATION_VECTOR`. Because `GAME_ROTATION_VECTOR` aggressively levels gravity during `±10–15 m/s²` leg-swing accelerations phase-locked to thigh pitch (`±3–4 rad/s`), it injects `-9.9..11.6°/min` false yaw drift.
2. **Independent Discovery #1 — SO(3) Geometric Holonomy (Berry Phase) in Naive `R_2 · ω` Integration**: Even with an exact impact-gated 3D quaternion `q_ig`, integrating `QuaternionGyroProjector.projectYawRate(q_ig, ω)` ($\int (R(q)\vec{\omega})_z\,dt$) **fails AC #1** (`58.5° / 127.1° / 74.9°`, `+26.6°/min` on `164256`; `72.9°` on `#31`) because cyclic pocket `(pitch, roll)` ellipses enclose non-zero solid angle $\Omega$ on $S^2$, making $\oint \omega_{\text{ENU},z}\,dt = \Omega \neq 0$ even when `q(T) == q(0)`. Extracting the **single-step swing-twist yaw delta** $\Delta\psi = \text{wrap}_\pi(2\operatorname{atan2}(q_{z,k}, q_{w,k}) - 2\operatorname{atan2}(q_{z,k-1}, q_{w,k-1}))$, $\dot{\psi} = \Delta\psi/\Delta t$ (with pole-safe fallback to `R_2 · (ω - b)` strictly within `~1°` of exact `180°` face-down, $q_z^2 + q_w^2 \le 10^{-4}$; zero hysteresis chart switching, which itself rectifies roll at switch boundaries) is an exact total differential on $SO(3)$: `0.0000°` drift on synthetic AC #2, `0.0000°` turn error across `0°/45°/90°/135°/180°` static tilts, and `8.38° / 8.32° / 13.71°` (`-0.14°/min`) on `164256`.
3. **Independent Discovery #2 — Standing Micro-Sway Poisoning of Fast Gyro Bias Adaptation**: Android `TYPE_GYROSCOPE` is already HAL-calibrated (`|b| < 0.0002 rad/s` on Pixel 10). Fast quiet-window learning (`quiet >= 1 s`, `tau = 5 s` on `||ω|| < 0.04`) absorbs slow standing body sway and degrades `600 s` error from `13.71°` to `28.32°`. Adding a sample-to-sample gyro-stillness gate (`||ω_k - ω_{k-1}|| < 0.008 rad/s`) with `quiet >= 3.0 s`, `tau = 30.0 s`, and `|b_i| <= 0.03 rad/s` rejects standing body sway (`13.71°` preserved) while converging genuine static MEMS bias cleanly.
4. **Independent Discovery #3 — Side Effects, Test Callers & LoC Ceilings**:
   - `AttFusedDeviceHardwareHelper.kt:213-229` already registers `TYPE_ACCELEROMETER`, `TYPE_GYROSCOPE`, and `TYPE_GAME_ROTATION_VECTOR` at `SENSOR_DELAY_GAME` (`0` new Android sensor registrations / `0` extra battery).
   - `ROTVEC` ingestion MUST stay intact for `CanopyHeadingRecoveryHelper.recordRotationVectorAndCheckShift()` (`>= 60°` pocket-shift unlock), `PhoneCarriageClassifier.ingestRotationVector()`, `AttFusedRunningDynamicsController`, and automatic fallback when `GYRO` or `ACC` is absent/stale (`abs(nowMs - lastAccMs) > 500 ms`).
   - Existing `AttFusedDeviceTest` suites invoke `ingestImuMeasurement(rotVec, gyro, dt, ts)` without `ingestAccelerometer()`; fallback returns `gyroProjector.projectYawRate(rotVec, gyro)` whenever `ACC` is absent/stale, guaranteeing `100%` backward test compatibility.
   - `AttFusedHorizontalController.kt` (`869/875` LoC) and `OfflineTelemetryReplayHarness.kt` (`1,367/1,375` LoC) have `6–8` LoC headroom -> house all math in a dedicated pure-Kotlin `ImpactGatedAttitudeEstimator.kt` in `banalservice/odometry/` (`<= 260 / 1,500` LoC) and keep controller/harness wiring `<= +6` LoC.

---

## 3. Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Net-new `REQ-FIL-082` (reserved in Stage 2) refining `REQ-FIL-008` (`docs/requirements/req_tracking_cockpit_part1.md:966-975`, `QuaternionGyroProjector.kt`), `AttFusedHorizontalController.kt`, and `OfflineTelemetryReplayHarness.kt`.
2. **Historical Origin & Commit Trace**: `ATT-131` (`REQ-FIL-008` magnetometer-free quaternion yaw-rate projection), `06990c88` (`ATT-4594`), `ed6acfee` (`ATT-7750`), `f55c9fee` (`ATT-8206`).
3. **Root Reason for Existing Formulation**: `REQ-FIL-008` selected magnetometer-free `TYPE_GAME_ROTATION_VECTOR` to avoid urban steel/bike-frame magnetic interference while remaining mounting-invariant up to `90°` pitch/roll and prohibiting linear accelerometer double-integration.
4. **Preservation of Core Invariants**: Remains `100%` magnetometer-free (`TYPE_MAGNETIC_FIELD` prohibited); preserves zero linear-accel double-integration; preserves `QuaternionGyroProjector` public API & `< 2°` static tilt turn accuracy (`0..180°`); preserves `ROTVEC` fallback when `GYRO`/`ACC` is missing/stale (`> 500 ms`); preserves `CanopyHeadingRecoveryHelper` pocket-shift unlock (`>= 60°`) & `PhoneCarriageClassifier` thresholds; preserves 3-level lock hierarchy (`REQ-FIL-064.2`) and `0` UI/string/DB edits.

---

## 4. Scope Bounding & Complexity Assessment (`ATT-1250`, `REQ-PRO-029`)
* **In Scope (`5 SP`, `tier-a`, no split)**: Dedicated zero-allocation pure-Kotlin `ImpactGatedAttitudeEstimator.kt` in `banalservice/odometry/`; lean wiring across all `PhoneCarriageMode`s in `AttFusedHorizontalController.kt` (live) and `OfflineTelemetryReplayHarness.kt` (replay); automatic `ROTVEC` fallback on missing/stale `ACC`/`GYRO`; unit & corpus tests (AC 1–4); SWE.3 `docs/architecture/detailed_design/fusion_ekf.md` sync.
* **Out of Scope**: Magnetometer fusion, pocket PDR step/speed model, `PhoneCarriageClassifier` threshold changes, `AttFusedDeviceHardwareHelper` sensor-registration changes, UI, strings, DB schema.

---

## Change-Request Impact Analysis
* **Affected Requirements**: Reserves `REQ-FIL-082` / `TST-FIL-082` in `docs/requirements/req_tracking_cockpit_part3.md` & `docs/tests/tst_tracking_cockpit_part2.md` (refining `REQ-FIL-008`). **SYS.2/SYS.3 Impact (`REQ-PRO-131.4`)**: Zero new Android permissions, HAL sensor registrations, RF/BLE profiles, or external APIs; linked under `SYSREQ-TRK-003` and `SYSREQ-TRK-010` (`Rule 8.7`: net-new `.kt` filename deferred from `sysreq_live_tracking.md` / `system_software_traceability.md` until Stage 4).
* **Affected Architecture Elements**: New `ImpactGatedAttitudeEstimator.kt` (`<= 260 / 1,500` LoC) in `banalservice/odometry/`; lean wiring in `AttFusedHorizontalController.kt` (`869 -> <= 875 / 1,500` LoC) and `OfflineTelemetryReplayHarness.kt` (`1,367 -> <= 1,375` LoC); `QuaternionGyroProjector.kt` (`157` LoC), `AttFusedDevice.kt` (`660` LoC), `CanopyHeadingRecoveryHelper.kt` (`336` LoC), `PhoneCarriageClassifier.kt` (`1,434` LoC) untouched; SWE.3 `docs/architecture/detailed_design/fusion_ekf.md` synced (`REQ-PRO-114`).
* **Verification Impact & Test Surface**: New `ImpactGatedAttitudeEstimatorTest.kt` (synthetic AC #2 pocket oscillation, static `0..180°` tilt parity, banked turn, bias calibration, pole/gap/NaN hygiene), `AttFusedDeviceTest.kt` (AC #3 missing/stale `ACC`/`GYRO` fallback + `CanopyHeadingRecoveryHelper` pocket-shift unlock preservation), `OfflineTelemetryReplayHarnessTest.kt` (AC #1 conditional `2026-12-11_164256.phone_raw.csv.gz` + always-on synthetic equivalent, AC #4 `#31`/`#47` corpus thresholds), plus `QuaternionGyroProjectorTest`, `CanopyHeadingRecoveryHelperTest`, and architecture/ABI/SWE.3 build contract suites.
* **Risk Assessment & Invariants**: **HIGH (`tier-a`)** — replaces primary 50-Hz EKF yaw-rate attitude source across all carriage modes. Mitigated by empirical 6-session verification (`164256`, `#31`, `#47`, HB/JB/FP), leaf `@Synchronized` lock discipline (`REQ-FIL-064.2`), zero hot-path allocations, deterministic `ROTVEC` fallback, and Gate 3 sign-off prior to any `app/src/` edits.
