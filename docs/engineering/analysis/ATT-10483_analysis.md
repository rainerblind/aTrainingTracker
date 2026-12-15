# Stage 1: Problem Domain & Root Cause Analysis — ATT-10483: Smartphone Waist-Belt `GROUND_CONTACT_BALANCE` Latching on Gyro-Equipped Phones

**Ticket**: `ATT-10483` (`3 SP`, `Bug`, `tier-a`, `severity-major`) | **Epic**: `ATT-166` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-15_01_Früh` | **Branch**: `feature/ATT-10483` | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-15

---

## 1. Forensic Telemetry Evidence & Root Cause Analysis
Replayed all 6 archived Pixel 10 waist/hip-belt running captures (`aTrainingTracker_raw_telemetry/`, incl. 4 paired with 200-Hz Polar H10 sternum truth) through the exact 100-Hz DSP of `SmartphoneRunningDynamicsEstimator`, `SmartphoneRunningDynamicsDsp`, and `SmartphoneGroundContactBalanceEstimator`:

| Session | Mount | `wR1` p50 | `wRms` p50 | `apNorm` p50 (`>=3.2`) | `lR1` p50 (`<=-0.35`) | `corr` p50 (`>=+0.50`) | Cur Mode A | `apkAsym` | `ampAsym` | `offCpl` | Step Polarity vs H10 |
| :--- | :--- | :---: | :---: | :---: | :---: | :---: | :---: | :---: | :---: | :---: | :---: |
| **`2026-12-12_135458`** (`ATT-10483`) | **Front belt** | `-0.890` | `0.362` | **`1.12` (`0.4%`)** | `-0.237` (`38%`) | `+0.458` (`46%`) | **`0.0%`** | `0.075` | `0.049` | **`0.003`** | **`96.5%` (`wDet>0 = L`)** |
| **`2026-12-14_164520`** (`#27`) | **Front belt** | `-0.924` | `0.555` | **`1.06` (`0.0%`)** | `-0.214` (`36%`) | `+0.323` (`31%`) | **`0.0%`** | `0.129` | `0.122` | **`0.038`** | **`98.2%` (`wDet>0 = L`)** |
| **`2026-12-09_195501`** (`#9`) | **Front hip** | `-0.906` | `0.439` | **`1.41` (`0.0%`)** | `-0.152` (`29%`) | `+0.148` (`17%`) | **`0.0%`** | `0.119` | `0.093` | **`0.047`** | **`94.9%` (`wDet>0 = L`)** |
| **`2026-12-07_173436`** (`#8`) | **Rear hip** | `-0.929` | `0.640` | `7.89` (`99.8%`) | `-0.822` (`96%`) | `+0.936` (`96%`) | `94.0%` | `0.291` | `0.242` | `0.000` | `98.5%` (`ATT-10360`) |
| **`2026-12-02_190618`** (`#47`) | **Rear hip** | `-0.928` | `0.762` | `9.67` (`100%`) | `-0.724` (`92%`) | `+0.893` (`95%`) | `90.3%` | `0.289` | `0.255` | `0.000` | — |
| **`2026-11-26_162202`** (`#55`) | **Off-center** | `-0.934` | `0.638` | `1.37` (`0.5%`) | `-0.221` (`35%`) | `+0.376` (`38%`) | `0.0%` | **`0.371`** | **`0.278`** | **`0.292`** | Biased `54.5% L` |

* **Root Cause 1 — Dead Mode B on All Gyro-Equipped Phones**: `AttFusedDeviceHardwareHelper.kt:224-229` prefers magnetometer-free `Sensor.TYPE_GAME_ROTATION_VECTOR` over `TYPE_ROTATION_VECTOR` (`REQ-FIL-008`, `ATT-10462`), setting `isWorldYawRef = (event.sensor.type == TYPE_ROTATION_VECTOR)` (`L296`, always `false`). Thus `SmartphoneGroundContactBalanceEstimator.kt:212` (`allowModeB = isWorldYawReferenced && useRotVecAligned`) is permanently unreachable dead code on every gyro-equipped Android phone.
* **Root Cause 2 — Mode A Calibrated Exclusively for Rear-Hip Geometry**: On rear hip (`#8`, `#47`), vertical peak arrives early (`t_ic ≈ 66 ms`, `t_to ≈ 184 ms`), creating a large `8–10 m/s²` sagittal `post - pre` vector (`apNorm >= 3.2`). On front waist belts (`135458`, `164520`, `#9`), vertical peak is mid-stance centered (`t_ic ≈ 110 ms`, `t_to ≈ 115 ms`), `cos(bp_L, bp_R) = -0.30..-0.38`, and `apNorm` collapses to `1.0–1.4 m/s²` (`0.0%–0.4%` pass rate) despite `95%–98.2%` accurate pelvic axial yaw `omega_Up` (`wDet > 0 = Left`).

---

## 2. Independent Peer Review & Verification (4-Augen-Prinzip — Rules 69 & 70)
Audited `SmartphoneGroundContactBalanceEstimator.kt` (`314` LoC), `SmartphoneRunningDynamicsDsp.kt` (`494` LoC), `SmartphoneRunningDynamicsEstimator.kt` (`523` LoC), `AttFusedRunningDynamicsController.kt` (`262` LoC), `AttFusedDeviceHardwareHelper.kt` (`556` LoC), `AttFusedDevice.kt` (`757` LoC), `AttFusedHorizontalController.kt` (`1,019` LoC), `ImpactGatedAttitudeEstimator.kt` (`290` LoC), and `OfflineTelemetryReplayHarness.kt` (`1,415` LoC):
1. **Why Magnetometer-Free `ImpactGatedAttitudeEstimator` + EKF `psi` Cannot Directly Project World-Left**: `q_ig` maps body to a gravity-leveled frame with an unknown constant azimuth offset `Δψ_0 + φ_mount` relative to ENU (because belt mounting angle `φ_mount` is arbitrary). Further, ablating `ImpactGatedAttitudeEstimator` `e_Up` vs `0.25 Hz` `gravLPF` `e_Up` on front belts showed `gravLPF` tracks belt tilt faster (`135458` `bias +0.09%` vs `-2.07%`; `164520` `+0.10%` vs `-2.72%`).
2. **Verified Magnetometer-Free Dual-Mode Solution (`REQ-FIL-008` & `ATT-10462` Aligned)**:
   - **Mode A (Rear/High-AP Midline Pelvic Yaw — unchanged)**: `omega_Up` (`wR1 <= -0.65/-0.50`, `wRms >= 0.15/0.12`) + AP->ML coherence (`apNorm >= 3.2/2.5`, `lR1 <= -0.35/-0.20`, `corr >= 0.50/0.35`) with `0.12`-relative stance duration (`balanceStanceResult`).
   - **Mode B (Magnetometer-Free Front/Centered Midline Symmetry-Gated Pelvic Yaw — primary on ALL gyro-equipped phones; with no-gyro `TYPE_ROTATION_VECTOR` world-lateral fallback when `!hasGyro && isWorldYawReferenced && useRotVecAligned`)**:
     * Gates on alternating pelvic yaw (`wR1 <= -0.65/-0.50`, `wRms >= 0.15/0.12`, `wAlt >= 0.80/0.70`) + bilateral vertical impact symmetry & dimensionless off-center coupling `offCenterCoupling = ampAsym * max(0, -corr(amplitude, gct))` (**enter**: `apkAsym <= 0.22`, `ampAsym <= 0.15`, `offCenterCoupling <= 0.085`; **exit**: `0.26`, `0.19`, `0.115`).
     * Uses scale-invariant **mid-flank `0.30`-relative stance width** (`midFlankGctMs` at `floor + 0.30 * amp`, exact `52.00%` on spring-mass, eliminating shallow front-belt flight-trough skirt bias), clearing side GCT windows on any active-mode switch (`Mode A <-> Mode B`) so `0.12` and `0.30` widths never mix.
   - **Empirical Validation (All 6 Real Captures)**: `135458` **`cov=85.2%`**, `mean=51.05%`, **`bias=+0.14%`, `MAE=0.96%`, `r=+0.183`** (`125` bins); `164520` **`cov=67.9%`**, `mean=51.47%`, **`bias=+0.31%`, `MAE=1.06%`** (`118` bins); `#9` **`cov=74.3%`**, `mean=50.05%`, **`bias=-0.56%`, `MAE=0.92%`** (`104` bins); `#8` **`cov=95.4%`**, **`bias=-0.68%`, `MAE=0.81%`, `r=+0.573`** (`116` bins); `#47` **`cov=92.6%`**, `mean=50.61%`; off-center `#55` **`cov=1.5%`** (`< 5%` suppressed); handheld `#46` & pocket walking `0` leaks.

---

## 3. Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Net-new `REQ-FIL-089` (reserved in Stage 2) extending `REQ-FIL-080` (`ATT-10360`) and aligning with `REQ-FIL-008` / `REQ-FIL-082` (`ATT-10462`) and `REQ-FIL-087` (`ATT-10480`).
2. **Historical Origin & Commit Trace**: `00b46afc` (`ATT-10360`, initial Mode A rear-hip + Mode B `TYPE_ROTATION_VECTOR`), `0bbbeaca` (`ATT-10462`, magnetometer-free `ImpactGatedAttitudeEstimator`), `22b86802` (`ATT-10480`, decoupled `balanceStanceResult`).
3. **Root Reason for Existing Formulation**: `ATT-10360` had only rear-hip paired truth (`#8`, `#47`) vs off-center front belt (`#55`), so `apNorm >= 3.2` was used as the sole proxy for midline placement while Mode B assumed `TYPE_ROTATION_VECTOR` fallback.
4. **Preservation of Core Invariants**: Strict `RUN_WAIST_HIP` + `>= 130 spm` double gate & `0` `nonWaistLeaks`; `100%` magnetometer-free (`REQ-FIL-008`, zero new Android HAL sensor registrations); zero-alloc 100-Hz hotpath; unchanged `VO` & `GCT` (`ATT-10480`); immediate single-`null` travel-heading invalidation & fresh `>= 16`-step warm-up; `RUN_SPEED > HRM > ATT_FUSED`; leaf-lock `rdLock`; `0` UI/string/DB changes.

---

## 4. Scope Bounding & Complexity Assessment (`ATT-1250`, `REQ-PRO-029`)
* **In Scope (`3 SP`, `tier-a`, no split)**: Zero-alloc `peakMps2`/`amplitudeMps2`/`midFlankGctMs` fields on `StanceDetectionResult` in `SmartphoneRunningDynamicsDsp.kt`; magnetometer-free Mode B symmetry-gated pelvic yaw + mode-switch side-window isolation in `SmartphoneGroundContactBalanceEstimator.kt`; KDoc sync in `SmartphoneRunningDynamicsEstimator.kt`; SWE.3 `fusion_ekf.md` update; synthetic + 6-capture corpus unit/replay tests.
* **Out of Scope**: `AttFusedDeviceHardwareHelper.kt` magnetometer registration, `AttFusedHorizontalController.kt` EKF, `ImpactGatedAttitudeEstimator.kt`, `PhoneCarriageClassifier.kt`, `PolarH10RunningDynamicsEstimator.kt`, `VO`/`GCT` formulas, UI/strings, DB schema.

---

## Change-Request Impact Analysis
* **Affected Requirements**: Reserves `REQ-FIL-089` / `TST-FIL-089` (`jira_util.py reserve-id`) in `docs/requirements/req_tracking_cockpit_part4.md` & `docs/tests/tst_tracking_cockpit_part3.md`, extending `REQ-FIL-080` under `REQ-FIL-008`/`082`/`087`. **SYS.2/SYS.3 Impact (`REQ-PRO-131.4`)**: Zero new Android permissions, HAL sensors, RF/BLE profiles, or external APIs; linked under `SYSREQ-TRK-001`, `SYSREQ-TRK-003`, `SYSREQ-TRK-006`, `SYSREQ-TRK-010`.
* **Affected Architecture Elements**: `SmartphoneRunningDynamicsDsp.kt` (`494 -> <= 520 / 1,500` LoC), `SmartphoneGroundContactBalanceEstimator.kt` (`314 -> <= 395 / 1,500` LoC), `SmartphoneRunningDynamicsEstimator.kt` (`523 -> <= 530 / 1,500` LoC, KDoc only); SWE.3 `docs/architecture/detailed_design/fusion_ekf.md`.
* **Verification Impact & Test Surface**: Extended `SmartphoneRunningDynamicsEstimatorTest.kt` (front-belt gyro/`GAME_ROTATION_VECTOR` Mode B latching `52%/48%`, off-center peak/coupling rejection, Mode A<->B switch side-window isolation, no-gyro `TYPE_ROTATION_VECTOR` fallback + all existing `TST-FIL-080.1` invariants), `AttFusedRunningDynamicsTest.kt` (gyro-equipped `AttFusedDevice` front-belt lazy registration & teardown), `OfflineTelemetryReplayHarnessTest.kt` (always-on synthetic front-belt + conditional `2026-12-12_135458`, `2026-12-14_164520`, `#9`, `#8`, `#47`, `#55`, `#46` corpus assertions), plus contract suites.
* **Risk Assessment & Invariants**: **HIGH (`tier-a`)** — alters bilateral balance gating and front-belt stance width selection on the 100-Hz IMU hotpath. Mitigated by zero-alloc fixed primitive rings, dimensionless `offCenterCoupling` invariant verified across 6 real captures (`#55` `1.5% < 5%`, `135458` `85.2%` / `bias +0.14%`), unchanged rear-hip Mode A (`#8` `r >= 0.55`), and Gate 3 independent review prior to any `app/src/` edits.
