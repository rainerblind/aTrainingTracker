# Stage 2: Requirement & Test Specification — ATT-10483: Magnetometer-Free Waist-Belt `GROUND_CONTACT_BALANCE` Latching on Gyro-Equipped Phones

**Ticket**: `ATT-10483` (`3 SP`, `Bug`, `tier-a`) | **Epic**: `ATT-166` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-15_01_Früh` | **Branch**: `feature/ATT-10483` | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-15

---

## 1. Formal Requirements (`REQ-FIL-089` — `docs/requirements/req_tracking_cockpit_part4.md` v1.0.20)
* **System Requirement(s) (`REQ-PRO-131.4`)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-003`, `SYSREQ-TRK-006`, `SYSREQ-TRK-010` — Zero new Android permissions, HAL sensor registrations, RF/BLE profiles, UI strings, or SQLite schema changes.
* **Attributes (`REQ-PRO-077`)**: `Priority = High` | `Type = Functional` | `Verification Method = Unit, Integration` | `Localization Parity = N/A - 0 string changes`.
* **`REQ-FIL-089.1` (Magnetometer-Free Mode B Symmetry Gate & Mid-Flank `0.30` Width)**:
  - `SmartphoneRunningDynamicsDsp.StanceDetectionResult` SHALL expose zero-allocation defaults `peakMps2`, `amplitudeMps2`, and `midFlankGctMs` (sub-sample crossing width at `floor + 0.30 * amplitude`) populated on `outBalanceResult` inside `detectStanceDuration()`.
  - `SmartphoneGroundContactBalanceEstimator` SHALL keep Mode A (`omega_Up` + AP->ML coherence `apNorm >= 3.2/2.5`, `lR1 <= -0.35/-0.20`, `corr >= 0.50/0.35`, `0.12`-relative `gctMs`) primary for rear/high-AP mounts; when `!modeALatched`, Mode B SHALL evaluate its primary **magnetometer-free front/centered midline symmetry gate** (reachable on all gyro-equipped phones under `TYPE_GAME_ROTATION_VECTOR` + `GYRO`) using fixed-capacity primitive rings (`apkRing`, `ampRing`, `gctRing`, `20`-step window, `>= 16` warm-up, cleared in `clearConfidenceAndSideWindows()`):
    * **Enter**: `wR1 <= -0.65 && wRms >= 0.15 && wAlt >= 0.80 && apkAsym <= 0.22 && ampAsym <= 0.15 && offCenterCoupling <= 0.085` (requiring `>= 4` steps/side, `offCenterCoupling = ampAsym * max(0.0, -corr(amplitude, gct))`).
    * **Exit**: `wR1 > -0.50 || wRms < 0.12 || wAlt < 0.70 || apkAsym > 0.26 || ampAsym > 0.19 || offCenterCoupling > 0.115`.
    * Classifies `wDet > 0.0` as Left and `wDet <= 0.0` as Right, using `midFlankGctMs` (`[80.0, 360.0] ms`, fallback `gctMs`), while retaining the no-gyro `isWorldYawReferenced && useRotVecAligned` raw-`a` world-lateral fallback strictly when `!modeALatched && !modeBSymLatched && isWorldYawReferenced && useRotVecAligned`.
  - Any active-mode transition (`Mode A <-> Mode B-Sym <-> Mode B-WorldLat`) MUST invoke `clearSideWindowsOnly()` so `0.12`-relative and `0.30`-relative widths are never mixed.
* **`REQ-FIL-089.2` (Off-Center, Pocket, Handheld, Walking & Lifecycle Invariants)**: MUST suppress to `null` (single-`null` non-spam, fresh `>= 16`-step post-invalidation warm-up) on off-center side-hip mounts, pocket/handheld/non-`RUN_WAIST_HIP` (`0` leaks), walking `< 130 spm`, `TYPE_GAME_ROTATION_VECTOR` without gyro, invalid/stale/slow/stationary/negative-ts heading, `> 500 ms` gaps, `LocationUnavailable()`, and `reset()`/`shutDown()`, preserving `VO`/`GCT`, `RUN_SPEED > HRM > ATT_FUSED`, leaf-lock `rdLock`, and zero-alloc 100-Hz hotpath.
* **`REQ-FIL-089.3` (Multi-Carriage Paired Polar H10 Corpus Parity)**: Under `TYPE_GAME_ROTATION_VECTOR` + `GYRO`, `2026-12-12_135458` SHALL achieve `cov >= 70%`, `|bias| <= 1.0%`, `MAE <= 1.2%`; `2026-12-14_164520` `cov >= 60%`, `|bias| <= 1.0%`; `#9` `cov >= 50%`, `|bias| <= 1.0%`; `#8` preserves `cov >= 50%`, `|bias| <= 1.0%`, `MAE <= 1.0%`, `r >= 0.55`; `#47` `mean in [49.5, 52.0]%`; off-center `#55` `< 5%`; handheld `#46` `0` leaks.

---

## 2. Chesterton's Fence Archaeology (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Net-new `REQ-FIL-089`, extending `REQ-FIL-080` (`ATT-10360`) under `REQ-FIL-008` (`ATT-131`), `REQ-FIL-082` (`ATT-10462`), and `REQ-FIL-087` (`ATT-10480`).
2. **Historical Origin & Commit Trace**: `00b46afc` (`ATT-10360`), `0bbbeaca` (`ATT-10462`), `22b86802` (`ATT-10480`).
3. **Root Reason for Existing Formulation**: `ATT-10360` had only rear-hip truth (`#8`, `#47`) vs off-center `#55`, using `apNorm >= 3.2` as sole midline proxy and `TYPE_ROTATION_VECTOR` for Mode B.
4. **Preservation of Core Invariants**: `100%` magnetometer-free on gyro phones (`REQ-FIL-008`), zero-alloc 100-Hz hotpath, unchanged Mode A rear-hip coherence (`#8`/`#47`), untouched `VO`/`GCT`, strict `RUN_WAIST_HIP` + `>= 130 spm` double gate, `0` `nonWaistLeaks`, single-`null` suppression, `RUN_SPEED > HRM > ATT_FUSED`, `0` UI/string/DB edits.

---

## 3. Test Specification & Traceability Matrix (`TST-FIL-089` — `docs/tests/tst_tracking_cockpit_part3.md` v1.0.22)

| Test ID | Req ID | Test Class & Planned `@Tst` Method | Verification Scope & Acceptance Oracle |
| :--- | :--- | :--- | :--- |
| `TST-FIL-089.1` | `REQ-FIL-089.1` | `SmartphoneRunningDynamicsEstimatorTest#gctBalance_frontWaistBeltGyroGameRotVecModeB_latchesSymmetryGatedAndTracks52And48Pct_tstFil089_1` | `StanceDetectionResult` `peakMps2`/`amplitudeMps2`/`midFlankGctMs` (`0.30`); front-belt `TYPE_GAME_ROTATION_VECTOR` + `GYRO` (`52.0%` & `48.0%`, arbitrary 3D tilt + `180°` flip) latches Mode B within `±0.8%`; preserves Mode A & no-gyro `TYPE_ROTATION_VECTOR` Case 3 + Case 5. |
| `TST-FIL-089.2` | `REQ-FIL-089.2` | `SmartphoneRunningDynamicsEstimatorTest#gctBalance_modeBSymmetryRejectsOffCenterAsymmetryAndIsolatesModeASwitch_tstFil089_2` | Off-center asymmetric impact (`apkAsym > 0.22` / `offCenterCoupling > 0.085`) stays `null`; Mode A `<->` Mode B switch clears side windows cleanly; post-invalidation clears `apkRing`/`ampRing`/`gctRing` requiring `>= 16` fresh steps; walking `< 130 spm` & non-waist `0` leaks. |
| `TST-FIL-089.2` | `REQ-FIL-089.2` | `AttFusedRunningDynamicsTest#attFusedDevice_gyroEquippedFrontBeltLatchesGctBalanceWithoutTypeRotationVector_tstFil089_2` | Gyro-equipped `AttFusedDevice` (`TYPE_GAME_ROTATION_VECTOR` + `TYPE_GYROSCOPE`, zero `TYPE_ROTATION_VECTOR`) lazily registers & publishes `GROUND_CONTACT_BALANCE` on front waist-belt burst and unregisters cleanly on `LocationUnavailable()`, indoor, decay, and `shutDown()`. |
| `TST-FIL-089.3` | `REQ-FIL-089.3` | `OfflineTelemetryReplayHarnessTest#replay_frontWaistBeltPairedPolarH10AndCorpus_latchesGctBalanceAndSuppressesOffCenter_tstFil089_3` | Always-on synthetic front waist-belt replay (`52% L`, `0` leaks) + conditional `2026-12-12_135458` (`cov >= 70%`, `|bias| <= 1.0%`, `MAE <= 1.2%`), `2026-12-14_164520` (`cov >= 60%`, `|bias| <= 1.0%`), `#9` (`cov >= 50%`, `|bias| <= 1.0%`), `#8`, `#47`, `#55` (`< 5%`), `#46` (`0` leaks) + LoC/ABI/SWE.3 contracts. |

* **9-Language Localization Audit**: `N/A - 0 string changes` across `values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/`.
