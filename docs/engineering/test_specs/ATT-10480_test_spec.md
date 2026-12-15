# Stage 2 Requirement & Test Specification: ATT-10480 — Fix Smartphone Waist-Belt `GROUND_CONTACT_TIME` Uphill/Low-Amplitude Collapse & Inverted Speed/Slope Correlation

**Ticket**: [ATT-10480](https://atrainingtracker.atlassian.net/browse/ATT-10480) | **Parent Epic**: [ATT-166](https://atrainingtracker.atlassian.net/browse/ATT-166) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Reserved IDs**: `REQ-FIL-087` (`.1`–`.3`), `TST-FIL-087` (`.1`–`.3`) | **Localization Parity**: `N/A - 0 string changes` | **Revision**: `Rev 1` (Gate 3 `ATT-10543`)  
**Author**: AI Agent 1 (Lane 2 Author) | **Date**: 2026-12-14

---

## 1. Formal Requirement Specification (`REQ-FIL-087`)
- **Title**: Physically Anchored Free-Fall Waist-Belt Stance Boundary Threshold for Uphill/Low-Amplitude Resilience & Physiological Speed/Slope GCT Response (`ATT-10480`) `[Planned]`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-003`, `SYSREQ-TRK-006`, `SYSREQ-TRK-010`
- **Priority**: High | **Type**: Functional | **Verification Method**: Unit, Integration
- **Implementation**: `SmartphoneRunningDynamicsDsp.kt`, `SmartphoneRunningDynamicsEstimator.kt`

### Normative Clauses (`REQ-PRO-161` Q1–Q5 Compliant)
1. **Physically Anchored Free-Fall Stance Boundary Threshold & Finite/Reachability Guards (`REQ-FIL-087.1`)**:
   - In `SmartphoneRunningDynamicsDsp.detectStanceDuration()` (retaining the `8.0 Hz` 2nd-order Butterworth `stanceLpf`, zero-allocation 100-Hz hotpath, `MIN_STANCE_AMPLITUDE_MPS2 = 6.0`, `MIN_VALID_GCT_MS..MAX_VALID_GCT_MS = 140.0..400.0 ms`, and `StanceDetectionResult` `[icIdx..peakIdx..toIdx]` population), the IC/TO crossing threshold SHALL be computed by `computeStanceBoundaryThreshold(aPeak, floor)` strictly independent of peak-amplitude coupling (`+ 0.12 * aPeak`):
     - Anchor `effectiveFloor = -GRAVITY_MPS2` (`-9.80665 m/s²`) whenever `floor >= -GRAVITY_MPS2` (preventing shallow uphill/low-flight troughs from lifting the threshold and collapsing GCT), and `effectiveFloor = -GRAVITY_MPS2 + (1.0 - 0.62) * (floor + GRAVITY_MPS2)` whenever `floor < -GRAVITY_MPS2` (`C^0`-continuous at `-g`, attenuating sub-freefall elastic waist-belt snapback by `62%` so downhill/whip troughs do not inflate GCT).
     - Set `targetThreshold = 0.755 * effectiveFloor` and clamp strictly to `[floor + 0.060 * (aPeak - floor), aPeak - 0.5]` so every valid stance pulse crosses cleanly above its local valley and strictly below `aPeak`.
     - `computeStanceBoundaryThreshold(aPeak, floor)` SHALL return `Double.NaN` whenever `!aPeak.isFinite() || !floor.isFinite()`, `amplitude = aPeak - floor` overflows to non-finite, or `minReachable > maxReachable` (covering `aPeak <= floor` and degenerate `amplitude < 0.5 / 0.94 ≈ 0.5319 m/s²`), and `detectStanceDuration()` SHALL reject any step with non-finite `aPeak`, `floor`, `amplitude`, `threshold`, or `rawGctMs` cleanly (`return false`, `outResult.valid == false`).
2. **Uphill/Low-Amplitude GCT Resilience, Physiological Speed/Slope Sign & 180° Yaw Invariance (`REQ-FIL-087.2`)**:
   - Across hilly running waveforms transitioning between low-amplitude uphill minimal-flight steps (`VO ~ 6.0–7.1 cm`, `floor ~ -6.0..-7.5 m/s²`, `~82–84 strides/min`) and high-amplitude downhill steps (`VO ~ 7.6–9.0 cm`, `floor <= -9.8 m/s²`), `SmartphoneRunningDynamicsEstimator` SHALL keep uphill GCT within physiologically plausible bounds (`235..265 ms` without collapsing to `~190–208 ms`), exhibit negative GCT-vs-speed correlation (`r < 0`), positive GCT-vs-uphill-slope correlation (`r > 0`), and positive correlation with ground truth (`r > 0.80` on synthetic hilly trail; `<= ±15.0 ms` across `150/164/188 spm` `[290, 250, 200] ms` spring-mass regimes), while remaining invariant (`<= 0.5 ms` delta) to 180° yaw rotation around the vertical axis (waist-belt screen inward vs outward).
3. **Multi-Carriage Empirical Corpus Fidelity & Non-Target Invariant Preservation (`REQ-FIL-087.3`)**:
   - Replaying paired Pixel 10 + Polar H10 hilly running captures through `OfflineTelemetryReplayHarness` SHALL achieve:
     - `2026-12-09_195501` (`#9`, front hip pocket): `|GCT bias| <= 8.0 ms`, `GCT MAE <= 15.0 ms`, `r(Phone, H10) >= 0.25`, negative `r(GCT, speed) < -0.10`, and `r(GCT, slope) >= 0.0` (eliminating `-21.3 ms` bias and `+0.30 / -0.52` inversions);
     - `2026-12-07_173436` (`#8`, rear hip pocket): `|GCT bias| <= 3.0 ms` (`REQ-FIL-079.1`), `GCT MAE <= 8.0 ms`, `r(Phone, H10) >= 0.25`, `r(GCT, speed) < -0.05`, and GCTB `cov >= 50%`, `|bias| <= 1.0%`, `MAE <= 1.0%`, `r >= 0.55` (`REQ-FIL-080.3`);
     - `2026-11-26_162202` (`#55`, Salomon front belt): `|GCT bias| <= 15.0 ms`, `GCT MAE <= 25.0 ms`, mean GCT in `[235, 270] ms` (`REQ-FIL-067.4`), `r(GCT, speed) < 0.0`, `r(GCT, slope) > 0.0`, and GCTB suppressed `< 5%`;
     - Conditional `2026-12-12_135458` (when present): `r(GCT, speed) < 0.0`, `r(GCT, slope) > 0.0`, and `r(Phone, H10) > 0.0`.
   - `VERTICAL_OSCILLATION` (`integrateVerticalOscillationCm`), `SmartphoneGroundContactBalanceEstimator`, `PolarH10RunningDynamicsEstimator`, walking (`< 130 spm`), standstill (`>= 2.5 s`), non-`RUN_WAIST_HIP` `0`-leak gating, and all LoC/Detekt/SWE.3 `fusion_ekf.md` contracts MUST remain 100% preserved.

### Chesterton's Fence (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Net-new `REQ-FIL-087`, refining `REQ-FIL-067.1` (`ATT-9970`) and `REQ-FIL-079.1` (`ATT-10361`) stance threshold calculation in `SmartphoneRunningDynamicsDsp.kt`.
2. **Historical Origin & Commit Trace**: `3551f839` (`ATT-9970`, `0.10` relative threshold), `28d482eb` (`ATT-10361`, `0.12` relative threshold tuned on `#8`), `00b46afc` (`ATT-10360`, `StanceDetectionResult`).
3. **Root Reason for Existing Formulation**: `floor + 0.12 * amplitude` matched `#8` mean GCT only because rear-hip elastic whip (`floor = -14.8 m/s²`) coincidentally placed threshold near `-9.1 m/s²`, hiding uphill collapse and speed/slope inversion on rigid front waist belts (`#9`, `#55`, `2026-12-12_135458`).
4. **Preservation of Core Invariants**: Retains `STANCE_LPF_HZ = 8.0 Hz`, zero-alloc 100-Hz hotpath, `MIN_STANCE_AMPLITUDE_MPS2 = 6.0`, `140..400 ms` bounds, `StanceDetectionResult` contract, `VO` (`integrateVerticalOscillationCm`), `GCTB`, `PolarH10RunningDynamicsEstimator`, `RUN_WAIST_HIP` + `>= 130 spm` double gate, `0` `nonWaistLeaks`, and `0` UI/string/DB edits.

---

## 2. Acceptance Criteria (Given-When-Then)
- **AC-1 (`REQ-FIL-087.1`, `.2`)**: *Given* synchronized waist-belt phone IMU waveforms from hilly trail running (uphill, flat, downhill segments), *When* `SmartphoneRunningDynamicsEstimator` computes `GROUND_CONTACT_TIME`, *Then* GCT exhibits negative correlation with running speed, positive correlation with uphill slope, and positive correlation with Polar H10 ground truth.
- **AC-2 (`REQ-FIL-087.1`, `.2`)**: *Given* low-amplitude uphill running steps (`VO ~ 6–7 cm`, minimal flight phase, `floor ~ -6.0..-7.5 m/s²`), *When* `detectStanceDuration` computes IC and TO boundaries, *Then* estimated GCT does not collapse to `~190 ms` and stays within `235..265 ms` at `~1.8–2.2 m/s`, `~82–84 strides/min`.
- **AC-3 (`REQ-FIL-087.2`)**: *Given* a waist-belt phone rotated 180° around the vertical axis (screen inward vs outward), *When* running dynamics are estimated, *Then* GCT agrees within `<= 0.5 ms` (strict 180° yaw invariance).
- **AC-4 (`REQ-FIL-087.3`)**: *Given* existing `SmartphoneRunningDynamicsEstimatorTest`, `PolarH10RunningDynamicsEstimatorTest`, `AttFusedRunningDynamicsTest`, and `OfflineTelemetryReplayHarnessTest` suites, *When* executed after the fix, *Then* all VO, GCT, GCTB, walking/standstill/non-waist suppression, `#8`/`#9`/`#55`/`#47`/`#46` corpus, and zero-allocation invariants pass with `0` regressions.

---

## 3. Test Specification & Traceability Matrix (`TST-FIL-087`)
| Test ID | Target Suite (`app/src/test/...`) | Verification Scope (`3` `@Tst` Methods + Contract Suites) | Maps To |
| :--- | :--- | :--- | :--- |
| `TST-FIL-087.1` | `SmartphoneRunningDynamicsEstimatorTest.kt` | `computeStanceBoundaryThreshold_freeFallAnchorWhipDampingContinuityAndBounds_tstFil087_1`: verifies `C^0` continuity at `floor == -g`, uphill floor pinning (`floor > -g`), `62%` sub-freefall whip attenuation (`floor < -g`), peak-amplitude decoupling (increasing `aPeak` does not lift threshold when `targetThreshold` governs), reachability clamps `[floor + 0.060*amp, aPeak - 0.5]`, direct `Double.NaN` returns on non-finite inputs, `aPeak - floor` overflow, `aPeak <= floor`, and degenerate `amplitude < 0.5 / 0.94` (`minReachable > maxReachable`), and non-finite/low-amplitude (`< 6.0 m/s²`) rejection in `detectStanceDuration`. | `REQ-FIL-087.1` |
| `TST-FIL-087.2` | `SmartphoneRunningDynamicsEstimatorTest.kt` | `uphillLowAmplitudeVsDownhill_preservesPhysiologicalSpeedSlopeSignAnd180DegYawInvariance_tstFil087_2`: verifies synthetic 9-segment hilly trail run (uphill `VO ~ 6–7 cm` minimal-flight vs flat vs downhill `VO ~ 8–9 cm`) keeps uphill GCT in `235..265 ms` (no `~190 ms` collapse), achieves `r(GCT, speed) < -0.50`, `r(GCT, slope) > +0.50`, `r(GCT, truth) > +0.80`, and proves 180° yaw rotation (screen inward vs outward) yields `|ΔGCT| <= 0.5 ms` and `|ΔVO| <= 0.1 cm`. | `REQ-FIL-087.2` |
| `TST-FIL-087.3` | `OfflineTelemetryReplayHarnessTest.kt` + Contract Suites | `replay_pairedHillyRunsJosefshuetteRauskommenAndFrontBelt_eliminatesUphillGctCollapseAndSignInversion_tstFil087_3`: always-on synthetic hilly trail harness replay + conditional paired real-world verification on `2026-12-09_195501` (`#9`: `|bias| <= 8.0 ms`, `MAE <= 15.0 ms`, `rH10 >= 0.25`, `rV < -0.10`, `rSlp >= 0.0`), `2026-12-07_173436` (`#8`: `|bias| <= 3.0 ms`, `MAE <= 8.0 ms`, `rH10 >= 0.25`, `rV < -0.05`, GCTB intact), `2026-11-26_162202` (`#55`: `|bias| <= 15.0 ms`, `mean in [235, 270]`, `rV < 0.0`, `rSlp > 0.0`), and conditional `2026-12-12_135458` (`rV < 0`, `rSlp > 0`, `rH10 > 0`); plus `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`, `InterfaceSignatureDriftContractTest`, `:app:detekt` (`0`). | `REQ-FIL-087.3` |
