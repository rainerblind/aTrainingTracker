# Stage 5 Walkthrough: ATT-10627 — Harmonize Smartphone Hip-Belt GCT Correlation & Calibrate Waist-vs-Chest VO Offset

**Ticket**: [ATT-10627](https://atrainingtracker.atlassian.net/browse/ATT-10627) | **Parent Epic**: [ATT-166](https://atrainingtracker.atlassian.net/browse/ATT-166) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Branch**: `feature/ATT-10627` *(intact; deferred merge post-Stage-6 PASS per Rule 3.3)* | **Gate 3**: `ATT-10670` (`Erledigt` / PASS)  
**Requirements**: `REQ-FIL-079` (`.1`–`.3`, `[Verified]`), `REQ-FIL-087` (`.1`–`.3`, `[Verified]`) | **Tests**: `TST-FIL-079` (`[Verified]`), `TST-FIL-087` (`[Verified]`)  
**Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-10627/manifest.json`](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/docs/engineering/test_evidence/tickets/ATT-10627/manifest.json) | **SWE.3**: `docs/architecture/detailed_design/fusion_ekf.md` (`v1.0.54`)

---

## 1. Summary of Changes & Gate 3 Guardrails Verified
* **`SmartphoneRunningDynamicsDsp.kt` (`562 / 1,500` LoC, `<= 565` target)**: Extracted zero-alloc `computeStepHarmonicRatio()` (`n = count - 1` Parseval DFT), `C^0` `computeWhipRegimeWeight()` (`[0.72, 0.84]`), and `calibrateWaistVoCm()` (`+7.0%` rigid pelvis-to-sternum gain blended smoothly into `0.94` whip damping). Harmonized `detectStanceDuration()` onto exact-`stepIntervalMs` Cavagna positive-impulse GCT (`0.84` flight scale, `0.53` whip excess, capped `0.80`/`1.0 m/s²` Gibbs guard, G3 sanitized `whipRegimeWeight`, clean `outResult.clear()` on non-finite/out-of-range `impGct`), preserving `computeStanceBoundaryThreshold()` and decoupled `outBalanceResult` (`0.12`-relative + `0.30` `midFlankGctMs`).
* **`SmartphoneRunningDynamicsEstimator.kt` (`547 / 1,500` LoC, `<= 560` target)**: Wired growing-to-150 clamped (`<= 1.35`) `hiRatioEma`, exact `stepIntervalMs.toDouble()`, and `whipRegimeWeight`; enforced G2 symmetric `hiRatioEma = 0.0; hiRatioCount = 0` reset inside `suppressOutputsOnly()`.
* **`PolarH10RunningDynamicsEstimator.kt` (`680 / 1,500` LoC, `<= 685` target)**: Added zero-alloc `8.0 Hz` `stanceLpf` + `historyStanceLpfMps2` (G1 reset in both `reset()` and `resetForGap()`, and `lastStanceIcIdx`/`lastStanceToIdx`/`lastBalanceGctMs` reset at `detectStanceDurationMs()` entry) computing harmonized Cavagna impulse GCT (`0.760`) while routing decoupled `0.168`-relative timing to `balanceTracker.onStance(...)`.
* **Replay Harness Alignment (`OfflineTelemetryReplayHarness.kt`, test-only)**: Fixed late-connecting BLE strap `elapsedMs` timeline alignment when `phoneRows` is present and recognized `"INW4J"` (52-Hz Polar Verity Sense) in `isVerityModel()`.
* **Untouched Invariants (`0` diff)**: `SmartphoneGroundContactBalanceEstimator.kt` (`402`), `PolarH10GroundContactBalanceTracker.kt` (`228`), `PhoneCarriageClassifier.kt` (`1,434`), UI/strings (`Localization Parity: N/A - 0 string changes`), DB schemas.

---

## 2. Authentic JVM Verification Results (Tier-1 Targeted + 6-Session Paired Corpus)
* **Test Scope (Explicit)**: Tier-1 targeted unit, 6-session paired raw-telemetry replay, and SWE.2/SWE.3 build contract suites (`:app:testPlayDebugUnitTest --rerun`), `:app:detekt` (`0` weighted issues), and `verify_requirement_governance.py` (`0` errors). Non-UI pure-Kotlin DSP ticket — on-device APK deployment skipped per `stage5-verification` §2.
* **Unit & Contract Suites**:
  * `SmartphoneRunningDynamicsEstimatorTest`: `14/14` PASS (`TST-FIL-067`, `079.1`–`.2`, `080.1`, `087.1`–`.2`, `089.1`–`.2`).
  * `PolarH10RunningDynamicsEstimatorTest`: `14/14` PASS (`TST-SET-118`, `124`, `149`, `TST-FIL-079.1` Cavagna uphill/downhill & gap reset).
  * `AttFusedRunningDynamicsTest`: `5/5` PASS (`TST-FIL-067.3`, `080.2`, `089.2`).
  * `OfflineTelemetryReplayHarnessTest` (`TST-FIL-067.4`, `079.3`, `080.3`, `087.3`, `089.3`): `4/4` PASS (`0` non-waist leaks; `#46` handheld `0` leaks; `#55` off-center GCTB `1.95% < 5%`; `#8` GCTB `r = 0.632`; `12-12`/`12-14`/`#9` GCTB `84.4%`/`66.7%`/`73.4%` intact).
  * Contract suites (`ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`, `InterfaceSignatureDriftContractTest`): verified via `auto_gate.py --write-bundle`.

| Paired Pixel 10 + Polar H10 Session | GCT Bias | GCT MAE | GCT `r(P,H)` | `rV / rSlp` | VO Bias | VO MAE | VO `r(P,H)` | Leaks |
| :--- | ---: | ---: | ---: | :---: | ---: | ---: | ---: | :---: |
| `2026-12-16_182445` *(primary front belt, `n=3,967`)* | `+4.25 ms` | `6.64 ms` | **`+0.910`** *(was `0.293`)* | `-0.710 / +0.542` | **`-0.066 cm`** *(was `-0.74`)* | **`0.382 cm`** | **`0.899`** | `0` |
| `2026-12-14_164520` *(held-out front belt, `n=3,961`)* | `+1.12 ms` | `4.61 ms` | **`+0.960`** | `-0.729 / +0.267` | **`-0.025 cm`** | **`0.352 cm`** | **`0.941`** | `0` |
| `2026-12-09_195501` *(`#9` front pocket, `n=3,428`)* | `+2.36 ms` | `4.48 ms` | **`+0.968`** | `-0.633 / +0.281` | — | — | **`0.958`** | `0` |
| `2026-12-07_173436` *(`#8` rear whip pocket, `n=3,500`)* | `-1.61 ms` | `5.81 ms` | **`+0.909`** | `-0.602 / -0.083` | `+0.528 cm` | `0.625 cm` | **`0.829`** | `0` |
| `2026-12-12_135458` *(`8486` front belt, `n=3,756`)* | `+7.21 ms` | `8.11 ms` | **`+0.891`** | `-0.652 / +0.520` | — | — | **`0.925`** | `0` |
| `2026-11-26_162202` *(`#55` vs static CSV, `n=2,301`)* | `+4.32 ms` | `12.38 ms` | `mean 257.2 ms` | `-0.642 / +0.303` | — | — | — | `0` |

---

## 3. Acceptance Criteria Verification
| AC | Requirement / Target | Measured Outcome | Verdict |
| :--- | :--- | :--- | :---: |
| AC 1 | `2026-12-16_182445` GCT `r >= 0.55`, `MAE <= 8.0 ms`, `|bias| <= 5.0 ms` | `r = 0.910`, `MAE = 6.64 ms`, `bias = +4.25 ms` | **PASS** |
| AC 2 | `2026-12-16_182445` VO `|bias| <= 0.40 cm`, `MAE <= 0.55 cm`, `r >= 0.89` | `bias = -0.066 cm`, `MAE = 0.382 cm`, `r = 0.899` | **PASS** |
| AC 3 | Zero regressions across `#8`, `#9`, `#55`, `12-12`, held-out `12-14`, synthetic suites | All 6 sessions & `37/37` unit/replay tests PASS (`r = 0.891..0.968`) | **PASS** |
| AC 4 | `0` spurious VO/GCT samples outside `RUN_WAIST_HIP >= 130 spm`; GCTB untouched | `0` non-waist/handheld/walking leaks; `0` diff on GCTB/Carriage | **PASS** |
