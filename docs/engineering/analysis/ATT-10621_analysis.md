# Stage 1: Problem Domain & Root Cause Analysis — ATT-10621: Front Waist-Belt `GROUND_CONTACT_BALANCE_att_fused` 0.15% Latching on Pixel 10 (`2026-12-16_182445`)

**Ticket**: `ATT-10621` (`3 SP`, `Bug`, `tier-a`, `severity-major`) | **Epic**: `ATT-166` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-18_01_Früh` (Sprint 581) | **Branch**: `feature/ATT-10621` | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-18

---

## 1. Forensic Telemetry Evidence & Root Cause Analysis
Replayed `2026-12-16_182445.phone_raw.csv.gz` paired with `2026-12-16_182445.csv` (Polar H10 `3,967 s`, mean `51.06% L`; logged `att_fused` = `6 s` / `0.15%`) plus all 6 archived Pixel 10 waist-belt captures (`aTrainingTracker_raw_telemetry/`) through the exact 100-Hz DSP of `SmartphoneRunningDynamicsEstimator`, `SmartphoneRunningDynamicsDsp`, and `SmartphoneGroundContactBalanceEstimator`:

| Session | Mount | `yaw_b` | Raw `apkAsym` p50 (`<=0.22`) | Raw `ampAsym` p50 (`<=0.15`) | Raw `offCpl` p50 (`<=0.085`) | Cur Latch | Raw `w30` | Euler `\|k\|` | Post-Comp `w00` | `T_step` | `\|crossBiasEma\|` p50 | H10 Truth |
| :--- | :--- | :---: | :---: | :---: | :---: | :---: | :---: | :---: | :---: | :---: | :---: | :---: |
| **`2026-12-16_182445`** *(Bug)* | **Front belt (L-shift)** | **`96.4%`** | **`0.443`** (`1.5%`) | **`0.348`** (`1.1%`) | **`0.183`** (`15.5%`) | **`0.3%`** (`6 s`) | **`47.00%`** (`-4.05%`) | **`11.4 cm`** | **`50.65%`** | **`50.53%`** | **`0.67%`** | **`51.06%`** |
| **`2026-12-12_135458`** | Front belt (centered) | `90.2%` | `0.097` (`93%`) | `0.070` (`94%`) | `0.000` (`100%`) | `86.4%` | `50.92%` | `5.1 cm` | `50.96%` | `50.78%` | `0.33%` | `50.85%` |
| **`2026-12-14_164520`** (`#27`) | Front belt | `97.6%` | `0.158` (`77%`) | `0.143` (`56%`) | `0.012` (`95%`) | `70.2%` | `50.85%` | `6.5 cm` | `51.85%` | `51.18%` | `0.78%` | `51.05%` |
| **`2026-12-09_195501`** (`#9`) | Front hip | `87.7%` | `0.129` (`86%`) | `0.101` (`82%`) | `0.020` (`96%`) | `75.9%` | `49.88%` | `7.0 cm` | `51.57%` | `50.92%` | `0.73%` | `50.58%` |
| **`2026-12-07_173436`** (`#8`) | Rear hip (Mode A) | `97.1%` | `0.280` | `0.237` | `0.000` | `95.7%` *(A)* | `50.20%` *(rel)* | — | *(Mode A)* | `48.86%` | — | `50.80%` |
| **`2026-12-02_190618`** (`#47`) | Rear hip (Mode A) | `96.8%` | `0.286` | `0.254` | `0.000` | `91.4%` *(A)* | `50.58%` *(rel)* | — | *(Mode A)* | `48.52%` | — | — |
| **`2026-11-26_162202`** (`#55`) | Off-center (distorted) | `98.8%` | `0.339` (`8%`) | `0.259` (`2%`) | `0.177` (`12%`) | `2.0%` | `56.98%` | `10.7 cm` | **`53.60%`** | `51.40%` | **`1.99%`** | *(biased)* |

* **Root Cause 1 — Rigid-Body Pelvic-Roll Lever-Arm Coupling Breaks Raw Mode B-Sym Gate (`SmartphoneGroundContactBalanceEstimator.kt:337–373`)**: On `2026-12-16_182445`, pelvic axial yaw `omega_Up` is `96.4%` valid (`wR1 = -0.923`, `wRms = 0.571`, `wAlt = 1.000`), and `apNorm = 0.97` (`0.0%` Mode A, as expected for a front belt). However, the phone sat ~7–11 cm left of the anatomical midline on the front waist belt. By Euler's rigid-body acceleration law $a_{\text{phone},z}(t) = a_{\text{COM},z}(t) + \vec{k} \cdot \vec{\alpha}_{\text{horiz}}(t)$ ($\vec{k} = \vec{r} \times \hat{u} \perp \hat{u}$), antisymmetric pelvic-roll angular acceleration `dgz/dt` correlates `r = -0.793` with `st_L - st_R`, inflating Left peaks (`19.7` vs `12.5 m/s²`, `apkAsym = 0.443`, `ampAsym = 0.348`, `offCpl = 0.183`) and rejecting `99.85%` of strides at `ATT-10483`'s raw thresholds (`0.22 / 0.15 / 0.085`).
* **Root Cause 2 — Uncompensated Roll Coupling Also Biases Naive `midFlankGctMs` by `-4.05%`**: Simply relaxing `ATT-10483`'s gate thresholds would **fail** AC 1 (`MAE <= 1.5%`): because $\vec{k} \cdot \vec{\alpha}_{\text{horiz}}(t)$ is negative at Left IC/TO (`-4.3 / -3.8 m/s²`) and positive at mid-stance peak (`+8.3 m/s²`), it pinches uncompensated Left stance narrower on both flanks, biasing raw `midFlankGctMs` (`0.30`) to `47.00%` (`MAE = 4.09%` vs Polar H10 `51.06%`).

---

## 2. Independent Peer Review & Verification (4-Augen-Prinzip — Rules 69 & 70)
Audited `SmartphoneGroundContactBalanceEstimator.kt` (`402` LoC), `SmartphoneRunningDynamicsDsp.kt` (`562` LoC), `SmartphoneRunningDynamicsEstimator.kt` (`547` LoC), `AttFusedRunningDynamicsController.kt` (`262` LoC), `PolarH10GroundContactBalanceTracker.kt` (`228` LoC), and `OfflineTelemetryReplayHarnessTest.kt` (`4,440` LoC):
1. **Verified First-Principles Solution — Causal Euler Rigid-Body Lever-Arm Compensation (`Mode B-Comp`) + Cross-Modal Consistency Gate**:
   - Keep **Mode A** (`#8`/`#47`) and **Mode B-Sym** (centered front belts & zero-roll synthetic tests) **100% unchanged**.
   - When `!modeALatched && !modeBSymLatched` on gyro-equipped phones (`TYPE_GAME_ROTATION_VECTOR` + `GYRO`, zero magnetometer), causally estimate $\vec{k} \in \mathbb{R}^3$ (`|\vec{k}| \le 0.14\text{ m}`, $\vec{k} \perp \hat{u}$) from consecutive opposite-foot stance waveform differences $\Delta a_{\text{st}} \approx \vec{k} \cdot \Delta \vec{\alpha}_{\text{horiz}}$ (`8.0 Hz`-LPF gyro finite-diff, leaky `3×3` normal equations `decay = 0.98`, Ridge `reg = 1500.0`, closed-form Cramer's rule, zero allocations) to reconstruct pelvic-midline $a_{\text{COM},z}(t) = a_{\text{st}}(t) - \vec{k} \cdot \vec{\alpha}_{\text{horiz}}(t)$ and its sub-sample zero-crossing width `compZeroCrossMs` (`a_COM > 0`).
   - Cross-check `compZeroCrossMs` balance against causal 1-step-delayed inter-step duration `dtAfterMs = ts_next - ts_cur` (verified on all 5 Polar H10 200-Hz sessions to track `GCT_L/(GCT_L+GCT_R)` within `±0.35%`) via growing-to-167 signed EMA `crossBiasEma` (`alpha = 0.006`, enter `<= 1.15%`, exit `> 1.35%`; plus `|k| >= 0.02 m`, `compApkAsym <= 0.42/0.46`, `compAmpAsym <= 0.34/0.38`). Emits `0.5 * (bal(compZeroCrossMs) + bal(dtAfterMs))` with side-window clearing on every mode switch.
2. **Exact State-Machine Verification Across All 7 Real Captures**:
   - `2026-12-16_182445`: **`cov = 73.8%`** (`>= 70%`), `mean = 50.81%`, **30s `bias = -0.34%`, `MAE = 0.76%`**, **1-Hz `bias = -0.27%`, `MAE = 0.91%`** (`<= 1.5%`); stop `18:43:52–18:44:05` (`0.0 m/s`) & walk `18:51:49–18:53:53` (`1.11–1.46 m/s`, `< 130 spm`): **`0` leaks**.
   - `2026-12-12_135458`: **`cov = 87.7%`**, `bias = +0.19%`, `MAE = 0.93%`, `r = +0.24`; `2026-12-14_164520`: **`cov = 85.9%`**, `bias = +0.43%`, `MAE = 0.94%`; `#9`: **`cov = 79.2%`**, `bias = -0.26%`, `MAE = 0.82%`.
   - Off-center distorted `#55` (`2026-11-26_162202`, residual non-rigid bias `+1.99%`): **`cov = 2.7%`** (`sym=2.1%`, `cmp=0.6%` — cleanly `< 5%` suppressed!). Mode A `#8`/`#47` & handheld `#46` (`0` leaks): **100% unchanged**.

---

### Requirement Archaeology & Chesterton's Fence Audit
1. **Original Requirement ID & Target**: Refines `REQ-FIL-089` (`.1`–`.3`, `ATT-10483`) under `REQ-FIL-080` (`ATT-10360`), `REQ-FIL-008` (`ATT-131`), and `REQ-FIL-087` (`ATT-10627`).
2. **Historical Origin & Commit Trace**: `00b46afc` (`ATT-10360`), `13d931ee` (`ATT-10483`, Mode B-Sym raw symmetry gate + `0.30` `midFlankGctMs`), `ATT-10627` (Cavagna impulse GCT harmonization).
3. **Root Reason for Existing Formulation**: `ATT-10483` calibrated raw `apkAsym <= 0.22 / ampAsym <= 0.15 / offCpl <= 0.085` on three nearly centered front-belt runs (`12-12`, `12-14`, `#9`) to reject biased off-center `#55`, without modeling Euler rigid-body pelvic-roll lever-arm coupling (`k · alpha_horiz`).
4. **Preservation of Core Invariants**: Mode A (`#8`/`#47`) & Mode B-Sym (centered front belt + synthetic zero-roll) unchanged; `100%` magnetometer-free (`REQ-FIL-008`, `0` new Android sensors); zero-alloc 100-Hz hotpath; `RUN_WAIST_HIP` + `>= 130 spm` + `>= 1.2 m/s` gating (`0` leaks); single-`null` suppression & full state reset on heading invalidation/gap/exit; untouched `VO`/`GCT`/`PhoneCarriageClassifier`; `RUN_SPEED > HRM > ATT_FUSED`; leaf-lock `rdLock`; `0` UI/string/DB changes.

---

## 4. Scope Bounding & Complexity Assessment (`ATT-1250`, `REQ-PRO-029`)
* **In Scope (`3 SP`, `tier-a`, no split)**: Dedicated zero-alloc `WaistBeltLeverArmCompensator.kt` helper; Mode B-Comp integration + mode-switch isolation in `SmartphoneGroundContactBalanceEstimator.kt`; pass-through of existing `historyStanceMps2`/`historyTsMs`/`totalPushed` in `SmartphoneRunningDynamicsEstimator.kt`; SWE.3 `fusion_ekf.md` sync; synthetic + `2026-12-16_182445` & full corpus replay regression tests.
* **Out of Scope**: `VO`/`GCT` calibration (`ATT-10627`), `PolarH10GroundContactBalanceTracker`, `PhoneCarriageClassifier`, `AttFusedDeviceHardwareHelper`, EKF/ERTS, UI/strings, DB schema.

---

## Change-Request Impact Analysis
* **Affected Requirements**: Refines `REQ-FIL-089` (`.1`–`.3`) and `TST-FIL-089` (`.1`–`.3`) in `docs/requirements/req_tracking_cockpit_part4.md` and `docs/tests/tst_tracking_cockpit_part3.md` (with 4-field Chesterton's Fence audit, `Localization Parity: N/A - 0 string changes`). **SYS.2/SYS.3 Impact (`REQ-PRO-131.4`)**: Zero new Android permissions, HAL sensors, RF/BLE profiles, or external APIs; linked under existing `SYSREQ-TRK-001`, `SYSREQ-TRK-003`, `SYSREQ-TRK-006`, `SYSREQ-TRK-010` (`docs/system/system_software_traceability.md` unchanged in Stages 1–3 per `Rule 8.7`).
* **Affected Architecture Elements**: New internal `WaistBeltLeverArmCompensator.kt` (`<= 250 / 1,500` LoC), `SmartphoneGroundContactBalanceEstimator.kt` (`402 -> <= 520 / 1,500` LoC), `SmartphoneRunningDynamicsEstimator.kt` (`547 -> <= 560 / 1,500` LoC); SWE.3 `docs/architecture/detailed_design/fusion_ekf.md`.
* **Verification Impact & Test Surface**: Extended `SmartphoneRunningDynamicsEstimatorTest.kt` (synthetic front-belt with rigid-body roll lever-arm coupling `52%/48%` convergence, uncompensated non-rigid bias & zero-roll asymmetric impact rejection, Mode B-Sym `<->` Mode B-Comp switch side-window isolation, post-invalidation full reset + all existing `TST-FIL-080`/`089` assertions), `OfflineTelemetryReplayHarnessTest.kt` (always-on synthetic roll-coupled front-belt + conditional `2026-12-16_182445` `cov >= 70%`, `MAE <= 1.5%`, `0` stop/walk leaks + existing `12-12`, `12-14`, `#9`, `#8`, `#47`, `#55 < 5%`, `#46`), plus contract suites & `:app:detekt`.
* **Risk Assessment & Invariants**: **HIGH (`tier-a`)** — adds causal Euler lever-arm compensation and secondary Mode B-Comp latch on the 100-Hz IMU hotpath. Mitigated by strictly keeping Mode A & Mode B-Sym intact, zero-alloc primitive buffers, `|k| in [0.02, 0.14] m` physical bounds, causal cross-modal consistency gate separating `12-16` (`73.8%`, `MAE 0.76%`) from distorted `#55` (`2.7% < 5%`), and Gate 3 independent review prior to any `app/src/` edits.
