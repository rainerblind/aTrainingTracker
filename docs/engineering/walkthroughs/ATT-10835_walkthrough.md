# Stage 5: Verification & Walkthrough — ATT-10835: Live ATT Fused `RUN_WAIST_HIP` Barometric Profile Regularization & Noise-Aware Calibrated Reference Taper

**Ticket**: `ATT-10835` (`2 SP`, `Bug`, `severity-major`, `tier-a`) | **Epic**: `ATT-166` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-22_02_Spät` | **Requirement**: `REQ-FIL-098` (`[Verified]`) | **Test Spec**: `TST-FIL-098` (`[Verified]`)  
**Branch**: `feature/ATT-10835` | **Gate 3**: `ATT-10856` (`PASS`) | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-22

---

## 1. Implementation Summary & LoC Compliance (`REQ-PRO-129.2`)
* **`PhoneCarriageMode.kt` (`262 / 1,500` LoC, `0` LoC growth)**: Regularized `RUN_WAIST_HIP` (`code = 5`) from `5 / 1.0 / 0.5 / 0.5` to `baroMedianWindowSize = 7`, `baroMaxSlewRateMps = 0.85`, `rBaroM2 = 2.0`, `ertsBaroVarianceM2 = 2.5` (4× live variance matching `BIKE_FRONT_POCKET`, 5× ERTS variance), and `RUN_BICEP_ARM` (`code = 6`) from `5 / 1.0 / 0.5 / 0.5` to `7 / 0.85 / 1.5 / 1.5` (matching `RUN_HANDHELD` / `BIKE_JERSEY_BACK`). Preserved `RUN_HANDHELD`, all cycling profiles (`BIKE_HANDLEBAR < BIKE_JERSEY_BACK < BIKE_FRONT_POCKET`), integer codes `-1..7`, and horizontal filter parameters.
* **`KinematicAltitudeSlopeEkf.kt` (`916 / 1,500` LoC, `<= 920` ceiling)**: Added `CALIBRATED_CLEAN_BARO_VAR_MAX_M2 = 3.0` and `CALIBRATED_NOISY_BARO_VAR_FULL_RELAX_M2 = 10.0` and upgraded `resolveCalibratedReferenceVariance()` with a $C^0$-continuous noise-aware taper over `effectiveNoiseVarM2 = lastBaroVarM2 + adaptiveBaroJitterVar` (with non-finite fail-safe to nominal `varRef` and Detekt-clean helper decomposition). Decoupled `rawVarRef` from baro-noise-tapered `effectiveBaseVarRef` in `computeStepGatedRefVariance()` (`computeBaroDiscrepancyStepVar` / `applySelfStepChatterGate`) so `isAccuracyUpgrade` and `lastRefVarM2` strictly compare/track raw source accuracy (`REQ-FIL-054.1` rough-DEM chatter protection preserved under oscillating `(3.0, 10.0) m²` baro noise).
* **SWE.3 Living Detailed Design (`REQ-PRO-114`)**: Synced `docs/architecture/detailed_design/fusion_ekf.md` (`v1.0.69`, incl. `TST-FIL-098.1` on `PhoneCarriageClassifierTest`). Zero UI, string, DB schema, or `BarometricBucketDispersion` / `BarometricAltitudeFilter` / `AttFusedVerticalController` / `ExtendedRtsAltitudeSlopeSmoother` edits (`Localization Parity: N/A - 0 string changes`).

---

## 2. Verification Results & Quantitative Evidence
* **Fixture Truthfulness**: `2026-12-21_195915.phone_raw.csv.gz` is absent locally (workspace, `aTrainingTracker_raw_telemetry/`, `/home/rainer`, `/tmp`, and Jira attachments). Verification exercised a deterministic `2,644 s` `σ ≈ 4.32 m` stride + `+11 m` waist-pocket drift replay, a flat sub-IQR pocket-wave test, BOTH archived real Pixel 10 `RUN_WAIST_HIP` captures calibrated via `calibrateReferenceAltitude()` (`2026-12-12_135458`, `n = 4,080`, `meanBias = 0.01 m`, `MAE = 1.08 m`, `RMSE = 1.36 m`; `2026-12-14_164520`, `n = 4,152`, `meanBias = 0.25 m`, `MAE = 2.00 m`, `RMSE = 2.58 m`), plus committed `2026-12-16_182445` (`ATT-10623`) and `2026-12-19_085437` (`ATT-10750`) fixtures.
* **Tier 1 Targeted Unit, Replay & Static Verification (`:app:testPlayDebugUnitTest --rerun` + `:app:detekt`)**: **198/198 PASS** across `7` vertical/replay suites (`0` failures, `0` errors, `0` skipped) + `:app:detekt` **0 findings** + `verify_requirement_governance.py` **exit 0**:

| Suite / Verification Gate | Result | Key Verified Metrics / Coverage |
| :--- | :---: | :--- |
| `PhoneCarriageClassifierTest` | `43/43 PASS` | `@Tst("TST-FIL-098.1")`: `RUN_WAIST_HIP` (`7/0.85/2.0/2.5`), `RUN_BICEP_ARM` (`7/0.85/1.5/1.5`), `RUN_HANDHELD`, cycling `hb < jb < fp` & `-1..7` codes |
| `KinematicAltitudeSlopeEkfTest` | `26/26 PASS` | `@Tst("TST-FIL-098.2")`: clean `<= 3.0 m²` bit-exact `150/900 m²`, mid-taper `6.5 m²`, noisy `>= 10 m²` `+11 m` drift correction, `1 Hz` cyclic jitter taper, oscillating `(3, 10) m²` rough-DEM chatter preservation (`REQ-FIL-054.1`) + GPS→DEM upgrade reset, non-finite & 3x3 SPD |
| `OfflineTelemetryReplayHarnessTest` | `48/48 PASS` | `@Tst("TST-FIL-098.3")`: **`maxErr = 2.09 m` (`<= 3.5 m`)**, **`asc = 61.0 m` / `desc = 60.9 m`** (`<= 5.0 m` of `63.3 m`), `subIqrMaxErr = 2.32 m` (`<= 3.0 m`); calibrated `2026-12-12_135458` (`meanBias=0.01`, `MAE=1.08`, `RMSE=1.36 m`) & `2026-12-14_164520` (`meanBias=0.25`, `MAE=2.00`, `RMSE=2.58 m`); `ATT-10623` (`r = 0.9966`, `asym = 2.07 m`, `stopAsc = 0.00`); `ATT-10750` (`loop = 0.71 m`, `rmse = 0.69 m`, `asym = 0.05 m`, `gustLegMinErr = -0.98 m`) |
| `AttFusedDeviceTest` | `34/34 PASS` | `TST-FIL-094.2` slow/speedless `+10 m` climb (`>= 8.0 m`), standstill jitter, `TST-FIL-097.2` auto-pause & CHRE skew |
| `BarometricBucketDispersionTest` / `BarometricAltitudeFilterTest` / `ExtendedRtsAltitudeSlopeSmootherTest` | `6/6`, `7/7`, `34/34 PASS` | Zero regression on asymmetric wind gusts, speed-coupled slew, and post-workout ERTS |
| `:app:detekt` / `verify_requirement_governance.py` / `auto_gate.py` | `PASS` | `0` Detekt issues; `100%` REQ/TST/SYSREQ governance parity; machine-verified SHA-256 bundle |

* **On-Device / Emulator Check**: Non-UI pure-Kotlin algorithm ticket (`0` UI/Compose/Activity/Fragment/Manifest/resource/Service edits); verified via JVM/Robolectric unit & replay suites per `stage5-verification/SKILL.md` §2.
* **Evidence Bundle**: `docs/engineering/test_evidence/tickets/ATT-10835/manifest.json` (generated by `tools/auto_gate.py --ticket ATT-10835 --tier tier-a --base-ref sprint/2026-12-22_02_Spät --write-bundle --advance-jira`).
