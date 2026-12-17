# Stage 1: Problem Domain & Root Cause Analysis — ATT-10627: Improve Smartphone Hip-Belt GCT Step-to-Step Correlation & Calibrate Waist-vs-Chest VO Offset

**Ticket**: `ATT-10627` (`3 SP`, `Verbesserung`, `tier-a`) | **Epic**: `ATT-166` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-17_02_Spät` | **Branch**: `feature/ATT-10627` | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-17

---

## 1. Forensic Telemetry Evidence & Root Cause Analysis
Authentic paired Pixel 10 front waist-belt + Polar H10 chest-strap telemetry from `2026-12-16_182445` (*Prinzessin Runde #28*, read-only extraction, `n = 2,756 s` paired) plus all 5 archived paired runs in `aTrainingTracker_raw_telemetry` (`2026-12-14_164520`, `2026-12-12_135458`, `2026-12-09_195501` `#9`, `2026-12-07_173436` `#8`, `2026-11-26_162202` `#55`) reproduced both reported defects bit-for-bit (`<= 0.01 cm` / `<= 0.01 ms` parity with live `2026-12-16_182445.csv`):

1. **VO Negative Bias (`−0.74 cm`, `MAE = 0.75 cm`, `r = 0.8902` on `2026-12-16_182445`) — Two Compounding Causes**:
   * **Pelvis-vs-sternum biomechanical attenuation (`~7.0%`)**: Across all 5 rigid front waist-belt runs, undamped `VO_raw / H10_VO` sits tightly in `0.888–0.953` (mean `0.927`, bias `−0.38..−0.92 cm`; `12-16`: `7.56` vs `8.11 cm`, `bias = −0.541 cm`, `r = 0.9221`).
   * **Premature `VO_HARMONIC_EXCESS_THRESHOLD = 0.60` (`SmartphoneRunningDynamicsDsp.kt:65`)**: Rigid front waist-belt steps naturally exhibit `hiRatio` `p50 = 0.49–0.55`, `p90 = 0.64–0.71`, causing `15%–31%` of normal rigid steps (`28.7%` on `12-16`) to trigger elastic-whip damping (`−0.12..−0.20 cm` extra bias and `r` drop `0.9221 -> 0.8875`), whereas true loose elastic rear-hip whip (`#8`, `2026-12-07_173436`) sits at `p25 = 0.836`, `p50 = 0.972`, `VO_raw = 11.40` vs `8.03 cm` (`+41.9%`).
2. **GCT Low Step-to-Step Correlation (`r = 0.2926`, `MAE = 10.7 ms`, `bias = −3.4 ms` on `2026-12-16_182445`) — Dual-Side Root Cause**:
   * **Primary Root Cause (`PolarH10RunningDynamicsEstimator.kt:417`)**: While `ATT-10480` (`REQ-FIL-087`) replaced amplitude-coupled threshold slicing on the smartphone with physical Cavagna positive-impulse / `-g` GCT, `PolarH10RunningDynamicsEstimator.detectStanceDurationMs()` still uses legacy `floor + 0.168 * (aPeak - floor)`. On `2026-12-16_182445`, legacy H10 reports **`241.7 ms` on steep `+11.9%` uphill (`1.17 m/s`, Min 26)** vs **`259.0 ms` on steep `−8.3%` downhill (`2.18 m/s`, Min 40)** — inverted slope correlation `r(GCT, slope) < 0` on 4 of 5 hilly Polar H10 runs (`−0.031`, `−0.078`, `−0.078`, `−0.073`).
   * **Secondary Root Causes (`SmartphoneRunningDynamicsDsp.kt:377-395`)**: (a) Asymmetric `0.95/0.42` switching between `impGct` and high-variance `thrGct` (`SD = 19.4 ms` on `12-16`, `18.3 ms` on `12-12`) injects `~7–9 Hz` belt-recoil jitter, dragging phone-vs-H10 physical GCT correlation down from `0.90 -> 0.69` (`12-16`) and `0.87 -> 0.39` (`12-12`); (b) `gWhip = g + 1.06 * max(0, -floor - g)` couples `#8` rear-pocket flight scaling to downhill impact shock, flattening `#8` `r(P_imp, H_imp)` to `0.101`; (c) `approxStepSamples * 10.0` quantizes step period to `10 ms` instead of exact `stepIntervalMs`.

---

## 2. Independent Peer Review & Verification (4-Augen-Prinzip — Rules 69 & 70)
Audited `SmartphoneRunningDynamicsDsp.kt` (`525` LoC, `24/30` funcs), `SmartphoneRunningDynamicsEstimator.kt` (`526` LoC, `12/30` funcs), `PolarH10RunningDynamicsEstimator.kt` (`636` LoC, `3/30` funcs), `SmartphoneRunningDynamicsEstimatorTest.kt` (`1,296` LoC), `PolarH10RunningDynamicsEstimatorTest.kt` (`840` LoC), and `OfflineTelemetryReplayHarnessTest.kt`:
1. **Impossibility Proof Against Unmodified Legacy Polar H10 `0.168`-Relative GCT**:
   * Zero phase lag (`peak r = 0.2926` at `lag = 0 s`; 30–60 s smoothing barely lifts `r` to `0.33`; raw 100-Hz vertical waveform phone-vs-H10 `r = 0.83–0.90`).
   * Feeding **Polar H10's own 100-Hz vertical waveform** into `SmartphoneRunningDynamicsDsp` yields `r = +0.0065` (fused) / `+0.1151` (thr) / `−0.0456` (imp) against legacy `H_pub`.
   * Even a 30-feature Ridge regression on smartphone `ACC+GYRO+ROTVEC` caps at `r = 0.529` in-sample and **`r = 0.3101` Leave-One-Session-Out** against legacy `H_pub`; LPF sweeps (`5–25 Hz`), zero-phase Gaussian, AP/pitch/3D features, and Fourier harmonics all cap at `r <= 0.42` vs `H_pub`.
   * Matching legacy `H_pub` would require re-introducing the exact uphill-collapse bug fixed by `ATT-10480` (`REQ-FIL-087`).
2. **Verified Harmonized Physics Solution (Mirroring `ATT-10361` / `REQ-FIL-079.1`)**:
   * **Harmonized Cavagna Positive-Impulse GCT (`SmartphoneRunningDynamicsDsp` + `PolarH10RunningDynamicsEstimator`)**: Add zero-alloc `8.0 Hz` `BiquadSection` stance LPF to `PolarH10RunningDynamicsEstimator` (`STANCE_IMPULSE_FLIGHT_SCALE = 0.745`, keeping `lastStanceIcIdx`/`lastStanceToIdx` & `0.168`-relative `rawBalanceGctMs` decoupled for `PolarH10GroundContactBalanceTracker`). On smartphone, use exact `stepIntervalMs`, `STANCE_IMPULSE_FLIGHT_SCALE = 0.83` (reflecting the same `~11%` pelvis-vs-sternum impulse attenuation) + capped sub-freefall Gibbs guard + carriage-rigidity whip divisor (`w_base = 1.55`), keeping `outBalanceResult` (`0.12`-relative & `0.30` mid-flank) 100% untouched for `SmartphoneGroundContactBalanceEstimator`.
   * **Carriage-Rigidity Waist-to-Sternum VO Calibration (`SmartphoneRunningDynamicsDsp` + `SmartphoneRunningDynamicsEstimator`)**: Track growing-to-150-step clamped (`<= 1.35`) `hiRatio` EMA (reset on standstill/walking/mode exit). In rigid front-belt regime (`hiEma <= 0.72`), apply `+7.0%` pelvis-to-sternum gain (`1.070`) with zero whip clipping; in loose elastic regime (`hiEma >= 0.84`), smoothly blend (`C^0`) to `ATT-10361`'s gentle instantaneous whip damping (`1 / (1 + 0.94 * max(0, hiRatio - 0.60))`).
   * **Offline Replay Proof Across ALL 6 Paired Sessions**:
     * `2026-12-16_182445`: **GCT** `bias = +0.6..+1.1 ms`, `MAE = 5.9–6.0 ms`, **`r = +0.908..+0.910`** (target `>= 0.55`, `MAE <= 8.0`, `|bias| <= 5.0`), `P rV/rS = −0.577/+0.409`, `H rV/rS = −0.592/+0.579`; **VO** `bias = −0.06 cm`, `MAE = 0.38 cm`, **`r = 0.899`** (target `|bias| <= 0.40`, `MAE <= 0.55`, `r >= 0.89`).
     * `2026-12-14_164520` (held-out): GCT `bias = −1.7 ms`, `MAE = 4.8 ms`, `r = +0.960`; VO `bias = −0.02 cm`, `MAE = 0.35 cm`, `r = 0.941`.
     * `2026-12-12_135458` (`8486`): GCT `bias = +5.5 ms`, `MAE = 6.6 ms`, `r = +0.901`, `rV/rS = −0.556/+0.416`; VO `bias = −0.44 cm` (from `−1.04 cm`), `MAE = 0.50 cm`, `r = 0.923`.
     * `2026-12-09_195501` (`#9`): GCT `bias = −0.5 ms`, `MAE = 3.9 ms`, `r = +0.972`, `rV/rS = −0.475/+0.530`; VO `bias = −0.06 cm`, `MAE = 0.28 cm`, `r = 0.957`.
     * `2026-12-07_173436` (`#8` rear whip): GCT `bias = −0.6..−2.1 ms` (`<= 3.0`), `MAE = 6.5–6.7 ms` (`<= 8.0`), `r = +0.855..+0.861`; VO `bias = +0.52 cm` (`<= 0.60`), `MAE = 0.61 cm` (`<= 0.80`), `r = 0.835` (`>= 0.80`).
     * `2026-11-26_162202` (`#55` static CSV): GCT `mean = 256 ms` (`in [235, 270]`), `bias = +3.1..+4.4 ms`, `MAE = 13.9 ms`, `rV/rS = −0.550/+0.496`; VO `bias = +0.13 cm`, `MAE = 0.32 cm`, `r = 0.942`.
   * **Synthetic Unit-Test Parity**: Spring-mass `[290, 250, 200] ms` (`<= ±15 ms`), 9-segment hilly trail (`uphill in 235..265 ms`, `rV < −0.50`, `rSlp > +0.50`, `rT > +0.80`), Polar H10 `236..248 ms` 2-ms sweep (`[247..253] ms`, monotonic, `6/7` non-5-ms-quantized), `TST-FIL-079.2` whip (`scaled − whip >= 1.5 cm`, `cleanVo <= ±0.8 cm`), and `0` non-waist leaks.

---

### Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Amends owning feature requirements `REQ-FIL-079` (`.1` harmonized Phone/H10 GCT parity & `.2` waist-belt VO calibration/whip damping) and `REQ-FIL-087` (`.1`–`.3` Cavagna impulse GCT & multi-session corpus fidelity) per `REQ-PRO-161` (`Verbesserung`).
2. **Historical Origin & Commit Trace**: `3551f839` (`ATT-9970`, `REQ-FIL-067`), `28d482eb` (`ATT-10361`, `REQ-FIL-079` Phone + H10 harmonization), `00b46afc` (`ATT-10360`, `REQ-FIL-080` GCTB), `22b86802` (`ATT-10480`, `REQ-FIL-087` physical GCT on Phone only), `13d931ee` (`ATT-10483`, `REQ-FIL-089` front-belt GCTB).
3. **Root Reason for Existing Formulation**: `ATT-10361` tuned `VO_HARMONIC_EXCESS_THRESHOLD = 0.60` without rigid-pelvis gain on `#8` (rear pocket) and left H10 on `0.168`-relative GCT; `ATT-10480` kept `PolarH10RunningDynamicsEstimator` out of scope and retained asymmetric `0.95/0.42` threshold blending to match legacy `#8`/`#9` `H_pub` means.
4. **Preservation of Core Invariants**: Retains `STANCE_LPF_HZ = 8.0 Hz`, zero-alloc `100 Hz` / `200 Hz` hotpaths, `MIN_STANCE_AMPLITUDE_MPS2 = 6.0`, `140..400 ms` GCT / `5.0..13.0 cm` VO bounds, `RUN_WAIST_HIP` + `>= 130 spm` double gate (`0` non-waist leaks), decoupled `outBalanceResult` & `PolarH10GroundContactBalanceTracker` (`lastStanceIcIdx`/`lastStanceToIdx`, `TST-SET-149`, `TST-FIL-080`, `TST-FIL-089`), `PhoneCarriageClassifier` untouched, and `0` UI/string/DB changes.

---

## 4. Scope Bounding & Complexity Assessment (`ATT-1250`, `REQ-PRO-029`)
* **In Scope (`3 SP`, `tier-a`, no split)**: Harmonized Cavagna positive-impulse GCT in `SmartphoneRunningDynamicsDsp.kt`, `SmartphoneRunningDynamicsEstimator.kt`, and `PolarH10RunningDynamicsEstimator.kt`; carriage-rigidity waist-to-sternum VO calibration & whip damping in `SmartphoneRunningDynamicsDsp.kt` / `SmartphoneRunningDynamicsEstimator.kt`; SWE.3 `fusion_ekf.md` sync; synthetic + multi-session corpus replay verification (`2026-12-16_182445` + existing corpus).
* **Out of Scope**: Front waist-belt `GROUND_CONTACT_BALANCE_att_fused` latch coverage (separate follow-up to `ATT-10483`), `SmartphoneGroundContactBalanceEstimator`, `PolarH10GroundContactBalanceTracker`, `PhoneCarriageClassifier`, `AttFusedRunningDynamicsController`, UI/strings, DB schemas.

---

## Change-Request Impact Analysis
* **Affected Requirements**: Refines `REQ-FIL-079` (`.1`–`.2`) in `docs/requirements/req_tracking_cockpit_part3.md` and `REQ-FIL-087` (`.1`, `.3`) in `docs/requirements/req_tracking_cockpit_part4.md` (with `TST-FIL-079` & `TST-FIL-087` updated in `docs/tests/tst_tracking_cockpit_part3.md` + `REQ-PRO-161` Q1–Q5 compliance). **SYS.2/SYS.3 Impact (`REQ-PRO-131.4`)**: Zero new Android permissions, hardware sensors, RF/BLE profiles, or external APIs; satisfied under existing `SYSREQ-TRK-001`, `SYSREQ-TRK-003`, `SYSREQ-TRK-006`, `SYSREQ-TRK-010`.
* **Affected Architecture Elements**: `SmartphoneRunningDynamicsDsp.kt` (`525 -> <= 565 / 1,500`, `<= 26/30` funcs), `SmartphoneRunningDynamicsEstimator.kt` (`526 -> <= 560 / 1,500`, `<= 13/30` funcs), `PolarH10RunningDynamicsEstimator.kt` (`636 -> <= 685 / 1,500`, `<= 4/30` funcs); SWE.3 `docs/architecture/detailed_design/fusion_ekf.md`.
* **Verification Impact & Test Surface**: Extended `SmartphoneRunningDynamicsEstimatorTest.kt`, `PolarH10RunningDynamicsEstimatorTest.kt` (adding uphill/downhill Cavagna impulse resilience & 2-ms sweep parity), and `OfflineTelemetryReplayHarnessTest.kt` (adding conditional `2026-12-16_182445` & `2026-12-14_164520` alongside `#8`, `#9`, `#55`, `12-12`, `#47`, `#46` + suppression invariants).
* **Risk Assessment & Invariants**: **HIGH (`tier-a`)** — modifies live smartphone & Polar H10 GCT and smartphone VO DSP. Mitigated by zero-alloc `C^0`-continuous transfer math, empirical validation across all 6 paired Pixel 10 + Polar H10 sessions + full synthetic suites, decoupled GCTB paths (`0` regression), and Gate 3 independent review prior to any `app/src/` edits.
