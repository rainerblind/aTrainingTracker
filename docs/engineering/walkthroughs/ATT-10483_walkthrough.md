# Stage 5 Walkthrough: ATT-10483 — Magnetometer-Free Waist-Belt `GROUND_CONTACT_BALANCE` Latching on Gyro-Equipped Phones

**Ticket**: [ATT-10483](https://atrainingtracker.atlassian.net/browse/ATT-10483) | **Parent Epic**: [ATT-166](https://atrainingtracker.atlassian.net/browse/ATT-166) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Requirements**: `REQ-FIL-089` (`.1`–`.3`, `[Verified]`) | **Tests**: `TST-FIL-089` (`.1`–`.3`, `[Verified]`) | **Gate 3**: `ATT-10574` (`PASS`)  
**Branch**: `feature/ATT-10483` *(intact, unmerged pending Stage 6 Cold Review)* | **Date**: 2026-12-15 | **Author**: AI Agent 1 (`--as agent1`)

---

## 1. Summary of Changes & LoC Budget Compliance
* **`SmartphoneRunningDynamicsDsp.kt`** (`525 / 525` plan ceiling, cap `1,500`): Added `STANCE_MID_FLANK_FRACTION = 0.30`, backward-compatible zero-allocation defaults `peakMps2`, `amplitudeMps2`, and `midFlankGctMs` (reset in `clear()`) on `StanceDetectionResult`, and private zero-alloc helpers `computeMidFlankWidthMs()` / `populateBalanceStanceResult()` populating both `outResult` and `outBalanceResult` without altering `VO` or `GCT` (`ATT-10480` preserved).
* **`SmartphoneGroundContactBalanceEstimator.kt`** (`402 / 405` plan ceiling, cap `1,500`): Replaced unreachable magnetometer-only Mode B on gyro-equipped phones with reachable **Mode B-Sym** (magnetometer-free front/centered midline symmetry-gated pelvic yaw over `20`-step `apkRing`/`ampRing`/`gctRing`, enter `wR1 <= -0.65`, `wRms >= 0.15`, `wAlt >= 0.80`, `apkAsym <= 0.22`, `ampAsym <= 0.15`, `offCenterCoupling = ampAsym * max(0, -corr(amp, gct)) <= 0.085`, `>= 4`/side, `meanAmp >= 6.0`, using scale-invariant `0.30`-relative `midFlankGctMs` in `[80, 360] ms`) alongside unchanged rear-hip **Mode A** (`0.12`-relative) and no-gyro `TYPE_ROTATION_VECTOR` **Mode B-WorldLat** fallback; active-mode switches invoke `clearSideWindowsOnly()`.
* **`SmartphoneRunningDynamicsEstimator.kt`** (`526 / 528` plan ceiling, cap `1,500`): Synced class KDoc and added read-only `isBalanceModeBSymLatchedForTest()` (`0` hotpath logic diff).
* **Strict `0`-Diff Invariants**: `AttFusedRunningDynamicsController.kt` (`262`), `AttFusedDeviceHardwareHelper.kt` (`556`), `AttFusedDevice.kt` (`757`), `ImpactGatedAttitudeEstimator.kt` (`290`), `PhoneCarriageClassifier.kt` (`1,434`); `100%` magnetometer-free (`REQ-FIL-008`), `0` UI/string/DB schema changes (`N/A - 0 string changes`).
* **Living Docs & SWE.2/SWE.3 Sync**: Promoted `REQ-FIL-089` (`req_tracking_cockpit_part4.md` `v1.0.21`) & `TST-FIL-089` (`tst_tracking_cockpit_part3.md` `v1.0.23`) to `[Verified]`; synced `docs/architecture.md` (`v1.0.113`, registering `SmartphoneGroundContactBalanceEstimator` in §2) & `docs/architecture/detailed_design/fusion_ekf.md` (`v1.0.49`) and master indexes.

---

## 2. Acceptance Criteria & Guardrail Verification
* **AC 1 (Front Waist-Belt Gyro Latching & Polar H10 Accuracy)**: Synthetic front-belt `TYPE_GAME_ROTATION_VECTOR` + `GYRO` (`52%/48%`, 3D tilt & `180°` flip) converges within `±0.8%`; real paired Polar H10 corpus achieves:
  * `2026-12-12_135458` (`ATT-10483` front belt): **`cov = 84.4%`** (`3166/3749`, `>= 70%`), `117` 30 s bins, `phone = 51.02%` vs `polar = 50.88%`, **`bias = +0.14%`**, **`MAE = 0.94%`**, `leaks = 0`.
  * `2026-12-14_164520` (`#27` front belt): **`cov = 66.7%`** (`2632/3948`, `>= 60%`), `108` bins, `phone = 51.44%` vs `polar = 51.09%`, **`bias = +0.35%`**, `MAE = 1.05%`, `leaks = 0`.
  * `2026-12-09_195501` (`#9` front hip): **`cov = 73.4%`** (`2507/3417`, `>= 50%`), `99` bins, `phone = 50.05%` vs `polar = 50.67%`, **`bias = -0.61%`**, `MAE = 0.88%`, `leaks = 0`.
* **AC 2 (Zero Unreachable Dead Balance Mode under `REQ-FIL-008`)**: `AttFusedRunningDynamicsTest#attFusedDevice_gyroEquippedFrontBeltLatchesGctBalanceWithoutTypeRotationVector_tstFil089_2` proves live `AttFusedDevice` (`TYPE_GAME_ROTATION_VECTOR` + `TYPE_GYROSCOPE`, zero `TYPE_ROTATION_VECTOR`) lazily registers & publishes `GROUND_CONTACT_BALANCE` and tears down cleanly on `LocationUnavailable()`, indoor mode, decay, and `shutDown()`.
* **AC 3 (Off-Center, Pocket, Handheld & Walking Suppression)**: Synthetic asymmetric impact (`apkAsym`/`offCenterCoupling`), zero-amplitude/NaN stance, walking `< 130 spm`, and `RUN_HANDHELD` remain `null`; real off-center `#55` (`2026-11-26_162202`) suppressed to **`1.94%`** (`45/2314 < 5%`) and handheld `#46` emits **`0`** samples.
* **AC 4 (Regression & Rear-Hip Invariants)**: Rear-hip Mode A `#8` (`cov = 95.1%`, `bias = -0.66%`, `MAE = 0.79%`, **`r = 0.633`**) & `#47` (`n = 2257`, `mean = 50.62%`, `leaks = 0`), Mode A `<->` Mode B-Sym side-window isolation, post-invalidation `>= 16`-step warm-up, and no-gyro `TYPE_ROTATION_VECTOR` Case 3 / Case 5 all pass.

---

## 3. Verification Scope, Test Results & Evidence Bundle
* **Targeted Tier 1 Unit, Corpus Replay & Contract Verification (`./gradlew :app:testDebugUnitTest --rerun --tests ...`, `95/95 PASS` across 13 Android suites + `25/25 PASS` Python governance/contract suites, `0` fail, `0` error, `0` skip)**:
  * `SmartphoneRunningDynamicsEstimatorTest` (`14/14`), `AttFusedRunningDynamicsTest` (`5/5`), `PolarH10RunningDynamicsEstimatorTest` (`13/13`), `OfflineTelemetryReplayHarnessTest` (`5/5` targeted RD/GCTB corpus methods)
  * `ArchitectureConformanceContractTest` (`16/16`), `DetailedDesignParityContractTest` (`3/3`), `InterfaceSignatureDriftContractTest` (`3/3`), `AdrCompletenessContractTest` (`2/2`), `SystemArchitectureDesignContractTest` (`10/10`), `SystemContextContractTest` (`7/7`), `SystemDataExchangeRequirementsContractTest` (`5/5`), `SystemLiveTrackingRequirementsContractTest` (`5/5`), `SystemVerificationProtocolContractTest` (`7/7`)
  * `tools/test_aspice_swe_audit.py` + `tools/test_doc_and_system_contracts.py` (`25/25` PASS); `:app:detekt` (`0` violations in diff)
* **Governance & Machine Evidence Bundle**: Verified via `python3 tools/verify_requirement_governance.py` (`PASS`) and `python3 tools/auto_gate.py --ticket ATT-10483 --tier tier-a --write-bundle --advance-jira` -> [`docs/engineering/test_evidence/tickets/ATT-10483/manifest.json`](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/docs/engineering/test_evidence/tickets/ATT-10483/manifest.json).
* **Device Check**: `N/A — Pure-Kotlin IMU running-dynamics DSP (0 UI/Compose/resource/manifest changes)`; verified deterministically on JVM against 6 real Pixel 10 + Polar H10 captures (`Rule 7.6`).
