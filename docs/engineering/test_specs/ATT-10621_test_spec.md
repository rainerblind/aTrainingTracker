# Stage 2: Requirement & Test Specification — ATT-10621: Front Waist-Belt `GROUND_CONTACT_BALANCE_att_fused` Euler Roll Lever-Arm Compensation (`2026-12-16_182445`)

**Ticket**: `ATT-10621` (`3 SP`, `Bug`, `tier-a`) | **Epic**: `ATT-166` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-18_01_Früh` (Sprint 581) | **Branch**: `feature/ATT-10621` | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-18

---

## 1. Formal Requirements (`REQ-FIL-089` — `docs/requirements/req_tracking_cockpit_part4.md` v1.0.37)
* **System Requirement(s) (`REQ-PRO-131.4`)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-003`, `SYSREQ-TRK-006`, `SYSREQ-TRK-010` — Zero new Android permissions, HAL sensor registrations, RF/BLE profiles, UI strings, or SQLite schema changes.
* **Attributes (`REQ-PRO-077`)**: `Priority = High` | `Type = Functional` | `Verification Method = Unit, Integration` | `Localization Parity = N/A - 0 string changes`.
* **`REQ-FIL-089.1` (Euler Rigid-Body Roll Lever-Arm Compensated `Mode B-Comp` Alongside Unchanged Mode A & `Mode B-Sym`)**:
  - Mode A (`omega_Up` + AP->ML coherence `apNorm >= 3.2/2.5`, `0.12`-relative `gctMs`) and primary centered `Mode B-Sym` (`apkAsym <= 0.22/0.26`, `ampAsym <= 0.15/0.19`, `offCenterCoupling <= 0.085/0.115`, `0.30`-relative `midFlankGctMs`) SHALL remain unchanged.
  - Strictly when `!modeALatched && !modeBSymLatched` on gyro-equipped phones (zero magnetometer), a zero-allocation `100 Hz` compensator SHALL low-pass filter body gyro at `8.0 Hz`, differentiate horizontal angular acceleration `alpha_horiz = alpha - (alpha · e_Up) * e_Up`, causally estimate the bounded horizontal lever arm `k` (`|k| <= 0.14 m`) via leaky (`decay = 0.98`, Ridge `reg = 1500.0`, closed-form `3×3` Cramer's rule) normal equations over consecutive opposite-foot stance differences (`Δa_st ≈ k · Δalpha_horiz`, `15` samples across `[-140..+140] ms`), and reconstruct `a_COM,z(t) = a_st(t) - k · alpha_horiz(t)` to extract `compPeakMps2`, `compAmplitudeMps2` (`>= 6.0 m/s²`), and sub-sample zero-crossing width `compZeroCrossMs` (`a_COM,z > 0`, `[80.0, 360.0] ms`).
  - Pairing `compZeroCrossMs` with causal 1-step-delayed opposite-foot `dtAfterMs` (`[240.0, 900.0] ms`) in `20`-step fixed rings and tracking growing-to-`167` signed cross-modal divergence EMA `crossBiasEma` (`alpha = max(0.006, 1 / (n + 1))` of `bal20(compZeroCrossMs) - bal20(dtAfterMs)`), `Mode B-Comp` SHALL enter when the shared yaw gate passes AND `updateCount >= 16 && crossBiasCount >= 30 && |k| >= 0.02 m && compApkAsym <= 0.42 && compAmpAsym <= 0.34 && |crossBiasEma| <= 1.15%`, exit when yaw fails OR `compApkAsym > 0.46 || compAmpAsym > 0.38 || |crossBiasEma| > 1.35%`, and emit clamped `[40.0, 60.0]%` (`0.1%` precision) `0.5 * (bal8(compZeroCrossMs) + bal8(dtAfterMs))` (`>= 3` steps/side).
  - Active-mode switches (`Mode A <-> Mode B-Sym <-> Mode B-Comp <-> Mode B-WorldLat`) MUST invoke `clearSideWindowsOnly()`.
* **`REQ-FIL-089.2` (Distortion Rejection, Walking/Stop Zero-Leak & Lifecycle Reset Invariants)**: MUST suppress to `null` (single-`null`, clearing compensator normal equations, `k`, rings, `crossBiasEma`, latches, and side buffers) on uncompensated non-rigid off-center distortion (`|crossBiasEma| > 1.15%`, e.g. `#55`), zero-roll asymmetric impact (`|k| < 0.02 m`), walking `< 130 spm`, slow `< 1.2 m/s`, stationary, non-`RUN_WAIST_HIP`, `> 500 ms` gaps, `LocationUnavailable()`, and `reset()`/`shutDown()`, preserving `VO`/`GCT`, `RUN_SPEED > HRM > ATT_FUSED`, leaf-lock `rdLock`, and zero-alloc `100 Hz` hotpath.
* **`REQ-FIL-089.3` (Multi-Carriage Paired Polar H10 Corpus Parity incl. `2026-12-16_182445`)**: `2026-12-16_182445` SHALL achieve `cov >= 70%`, `MAE <= 1.5%` vs Polar H10, and `0` spurious emissions during stop `18:43:52–18:44:05` & walk `18:51:49–18:53:53`; `12-12` (`cov >= 70%`, `|bias| <= 1.0%`, `MAE <= 1.2%`), `12-14` (`cov >= 60%`, `|bias| <= 1.0%`), `#9` (`cov >= 50%`, `|bias| <= 1.0%`), `#8` (`cov >= 50%`, `|bias| <= 1.0%`, `MAE <= 1.0%`, `r >= 0.55`), `#47` (`mean in [49.5, 52.0]%`), `#55` (`< 5%`), and `#46` (`0` leaks) MUST continue to pass.

---

### Requirement Archaeology & Chesterton's Fence Audit
1. **Original Requirement ID & Target**: `REQ-FIL-089` (`.1`–`.3`, `ATT-10483`), extending `REQ-FIL-080` (`ATT-10360`) under `REQ-FIL-008` / `REQ-FIL-082` / `REQ-FIL-087`.
2. **Historical Origin & Commit Trace**: `00b46afc` (`ATT-10360`), `13d931ee` (`ATT-10483`).
3. **Root Reason for Existing Formulation**: `ATT-10483` calibrated raw `apkAsym <= 0.22 / ampAsym <= 0.15 / offCpl <= 0.085` on centered front-belt runs (`12-12`, `12-14`, `#9`) to reject biased `#55`, without modeling Euler pelvic-roll lever-arm coupling (`k · alpha_horiz`), leaving shifted front-belt `2026-12-16_182445` at `0.15%` coverage and `-4.05%` raw bias.
4. **Preservation of Core Invariants**: Mode A (`#8`/`#47`) & Mode B-Sym (centered/zero-roll) untouched; `100%` magnetometer-free (`REQ-FIL-008`); zero-alloc `100 Hz` hotpath; untouched `VO`/`GCT`; strict `RUN_WAIST_HIP` + `>= 130 spm` + `>= 1.2 m/s` gating (`0` leaks); `#55 < 5%`; single-`null` suppression; `RUN_SPEED > HRM > ATT_FUSED`; `0` UI/string/DB edits.

---

## 3. Test Specification & Traceability Matrix (`TST-FIL-089` — `docs/tests/tst_tracking_cockpit_part3.md` v1.0.45)

| Test ID | Req ID | Test Class & Planned `@Tst` Method | Verification Scope & Acceptance Oracle |
| :--- | :--- | :--- | :--- |
| `TST-FIL-089.1` | `REQ-FIL-089.1` | `SmartphoneRunningDynamicsEstimatorTest#gctBalance_frontWaistBeltGyroGameRotVecModeB_latchesSymmetryGatedAndTracks52And48Pct_tstFil089_1` | Existing centered `Mode B-Sym` (`52%/48%` within `±0.8%`), arbitrary 3D tilt + `180°` flip, Mode A & no-gyro Case 3/5 preserved. |
| `TST-FIL-089.1` | `REQ-FIL-089.1` | `SmartphoneRunningDynamicsEstimatorTest#gctBalance_modeBCompEulerRollLeverArm_compensatesOffCenterFrontBeltAndTracks52And48Pct_tstFil089_1` | Roll-coupled shifted front belt (`|k| ~ 8 cm`, raw `apkAsym > 0.35`, `T_step = GCT + T_flight`, `52.0% L` & `48.0% L`): estimates `|k|`, latches `Mode B-Comp`, converges within `±0.8%`; `Mode B-Sym <-> Mode B-Comp` transition clears side windows cleanly. |
| `TST-FIL-089.2` | `REQ-FIL-089.2` | `SmartphoneRunningDynamicsEstimatorTest#gctBalance_modeBSymmetryRejectsOffCenterAsymmetryAndIsolatesModeASwitch_tstFil089_2` | Existing zero-roll asymmetric impact (`|k| < 0.02 m`) stays `null`; Mode A `<->` B switch clears side buffers; walking `< 130 spm` & non-waist `0` leaks. |
| `TST-FIL-089.2` | `REQ-FIL-089.2` | `SmartphoneRunningDynamicsEstimatorTest#gctBalance_modeBCompRejectsUncompensatedBiasAndResetsCleanlyOnInvalidation_tstFil089_2` | Non-rigidly biased off-center stream (`|crossBiasEma| > 1.15%`) stays `null`; heading invalidation / slow / stationary / `> 500 ms` gap clears compensator `G`/`b`/`k`/`crossBiasEma` requiring fresh warm-up (`>= 30` steps) with single-`null` emission. |
| `TST-FIL-089.2` | `REQ-FIL-089.2` | `AttFusedRunningDynamicsTest#attFusedDevice_gyroEquippedFrontBeltLatchesGctBalanceWithoutTypeRotationVector_tstFil089_2` | Gyro-equipped `AttFusedDevice` (`TYPE_GAME_ROTATION_VECTOR` + `GYRO`) lazy registration & teardown preserved. |
| `TST-FIL-089.3` | `REQ-FIL-089.3` | `OfflineTelemetryReplayHarnessTest#replay_frontWaistBeltPairedPolarH10AndCorpus_latchesGctBalanceAndSuppressesOffCenter_tstFil089_3` | Always-on synthetic centered + roll-coupled front-belt (`52% L`, `0` leaks) + conditional `2026-12-16_182445` (`cov >= 70%`, `MAE <= 1.5%`, `0` leaks on stop `18:43:52–18:44:05` & walk `18:51:49–18:53:53`), `12-12`, `12-14`, `#9`, `#8`, `#47`, `#55 < 5%`, `#46` (`0` leaks) + LoC/ABI/SWE.3 contracts. |

* **9-Language Localization Audit**: `N/A - 0 string changes` across `values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/`.
