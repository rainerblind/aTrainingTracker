# Stage 5 Walkthrough: ATT-10886 — BLE CSC Cliff-Free Stalled Decay & ERTS Single-Tick Wheel Glitch Rejection

**Ticket**: [ATT-10886](https://rainerblind.atlassian.net/browse/ATT-10886) | **Parent Epic**: [ATT-5910](https://rainerblind.atlassian.net/browse/ATT-5910) | **Risk Tier**: `tier-a` (`3 SP`, `Bug`, `severity-major`)  
**Target Release**: `V5.0.0` | **Active Sprint**: `2026-12-24_02_Spät` | **Branch**: `feature/ATT-10886` | **Gate 3**: `ATT-10928` (`PASS`) | **Date**: 2026-12-24

---

## 1. Summary of Implemented Changes
1. **Cadence Grace & Cliff-Free Stalled Wheel Decay (`CscRevolutionTracker.kt`, `527 / 540` LoC)**:
   - Raised `MIN_STALLED_DECAY_GRACE_SEC` and `PACKET_CADENCE_JITTER_MULTIPLIER` from `1.35` to `1.60` (keeping `MAX_STALLED_DECAY_GRACE_SEC = 2.0`, `ZERO_TIMEOUT_SEC = 2.5`, `MIN_DECAYED_SPEED_MPS = 0.5`, `0` `android.*` deps), absorbing real-world CYCPLUS `1.44–1.48 s` periodic BLE beat gaps (`~989 ms` cadence) cleanly with `NO_UPDATE` (`nextWheelDecayDelayMs == 1_601 ms`).
   - Added `@Synchronized`-guarded `activeDecayHasZeroRevProof` (cleared on moving `COMPUTED`, `clearWheelDecayState()`, and `reset()`): pure stalled-timer evaluations (`usePacketCadenceGrace == true && !activeDecayHasZeroRevProof`) taper smoothly from `lastWheelSpeedMps` via `lastWheelSpeedMps * (1 - progress^2)` without cliffing to `calibrationFactor / dtElapsedSec` (`~5.67 km/h`), while arriving zero-revolution (`revDiff == 0`, `timeDiff == 0`) packets and subsequent stalled ticks after arriving zero-rev proof retain `min(lastWheelSpeedMps, calibrationFactor / dtElapsedSec) * (1 - progress^2)` (`REQ-SEN-048.1` `<= 2.1 m/s` @ `1.0 s`, `<= 1.1 m/s` @ `2.0 s`, `0.0 m/s` @ `2.5 s`).
   - Kept `BTLEBikeDevice.java`, `BTLEBikePowerDevice.java`, `MySensorManager.java`, `ANTBike*`, and `processCrank` `+0` LoC untouched.
2. **ERTS Dual-Wheel Single-Tick Flat-Distance Dip Rejection (`ErtsWheelSpeedSanitizer.kt`, `436 / 800` LoC)**:
   - Added pure single-return helpers `isSingleTickFlatDistanceDip()`, `isGnssCorroboratingDip()`, and `hasSteadyCompanionCorroboratingDip()` (`SINGLE_TICK_DIP_MAX_RATIO = 0.50`, `STEADY_COMPANION_MIN_RATIO = 0.75`), nested strictly inside `if (v.isFinite() && v > SPEED_ZERO_THRESHOLD_MPS)` in `aggregate()` (Gate 3 Reviewer Note: skipped dips never fall through to `confirmedStoppedMask`).
   - Rejects isolated interior non-pause 1-tick flat-distance (`|d[i] - d[i-1]| <= 1e-3 m`) `> 50%` speed dips (`v < 0.50 * vPrev` & `v < 0.50 * vNext`) corroborated by a steady companion wheel (`vOther >= 0.75 * vOtherPrev` & `v < 0.50 * vOther`) and steady finite GNSS (`g >= 0.75 * gPrev` & `v < 0.50 * g`; tunnel-safe when `g` is `null`/`NaN`).
   - Preserved `deadMask` and `aggregateDistanceSeries()` untouched so catch-up wheel revolutions on tick `i + 1` telescope to exact mean hardware distance (`REQ-FIL-095.2`).
3. **Living Documentation & SWE.3 Sync**:
   - Promoted `REQ-SEN-048` & `REQ-FIL-095` (`docs/requirements/req_tracking_cockpit_part4.md` `v1.0.106`) and `TST-SEN-048` & `TST-FIL-095` (`docs/tests/tst_tracking_cockpit_part3.md` `v1.0.124`) to `[Verified]` with synced `docs/requirements.md` and `docs/tests.md`.
   - Synced SWE.3 living detailed designs: `docs/architecture/detailed_design/my_btle_device.md` (`v1.0.65`) and `docs/architecture/detailed_design/fusion_ekf.md` (`v1.0.73`).

## 2. Acceptance Criteria & Verification Matrix
| Criterion / Requirement | Verification Method & Concrete Test Evidence | Status |
| :--- | :--- | :---: |
| **AC-1 (`REQ-SEN-048.3`)**: `40 km/h` (`cal = 2.136 m`) with `1.45–1.482 s` BLE gap -> `0` `DECAYED` cliff to `5.67 km/h`; smooth taper past `1.60 s` | `CscRevolutionTrackerTest#testWheel_40Kmh1_45sBleGapAndSmoothStalledTaper_noCliffAndZeroesAt2_5s_tstSen048_4` (`@Tst("TST-SEN-048.4")`) + `testWheel_steady1HzHighSpeedWithJitter_noMidIntervalDecayAndCadenceGraceAdapts_tstSen048_4` | **PASS** |
| **AC-2 (`REQ-SEN-048.1`, `.2`, `.3`)**: Standstill decay to `0.0 m/s` at `2.5 s` preserved (stalled & arriving `revDiff == 0` + mixed arriving-to-stalled monotonicity + `1.5 m/s` climbing intact) | `CscRevolutionTrackerTest` (`22/22` PASS, `@Tst("TST-SEN-048.1")`–`TST-SEN-048.4`) + `BTLEMeasurementParsingTest` (`28/28` PASS, `@Tst("TST-SEN-048.3")`, `@Tst("TST-SEN-048.5")`) | **PASS** |
| **AC-3 (`REQ-FIL-095.3`)**: Dual-wheel single-tick `Δdistance == 0` `> 50%` dip rejected (`40.38`/`5.67 km/h` row 4143, `20 km/h`, tunnel) while braking, advancing `Δd > 0`, 2-tick slowdowns, pause boundaries, dual-drop & `aggregatedDistancesM` preserved | `WheelSpeedFreshnessTrackerTest#testErtsWheelSanitizer_rejectsSingleTickFlatDistanceDipOutlierWhilePreservingBrakingAndDistance_tstFil095_3` (`@Tst("TST-FIL-095.3")`, `8/8` PASS) | **PASS** |
| **AC-4 (Regression & Contracts)**: All existing `CscRevolutionTracker`, `BTLEMeasurementParsing`, `WheelSpeedFreshnessTracker`, `AttFusedDevice`, ERTS, ANT+, and SWE.2/SWE.3/ABI contract tests pass | Tier-1 targeted suites (`211/211` PASS across `12` suites) + `tools/auto_gate.py` dependency-selected verification & SHA-256 bundle | **PASS** |

## 3. Execution Scope, Static Checks & Evidence Bundle
- **Targeted Tier-1 Verification (`--rerun`, incremental)**: `CscRevolutionTrackerTest` (`22/22`), `BTLEMeasurementParsingTest` (`28/28`), `WheelSpeedFreshnessTrackerTest` (`8/8`), `ArchitectureConformanceContractTest` (`16/16`), `DetailedDesignParityContractTest` (`3/3`), `InterfaceSignatureDriftContractTest` (`3/3`), plus adjacent `BTLEBikePowerDeviceWatchdogTest`, `AttFusedDeviceTest`, `ExtendedRtsOdometrySmootherTest`, `ErtsPostWorkoutRecomputerTest`, `ANTBikeSpeedDeviceTest`, `ANTBikeSpeedAndCadenceDeviceTest` (plus `auto_gate.py` dependency-selected suite).
- **On-Device / Emulator Scope**: Non-UI pure-JVM BLE sensor decay & post-workout ERTS sanitization bugfix (`0` UI/Compose/resource/localization edits); verified via targeted JVM unit, integration, and contract suites (`agent_emulator.py check-install-required` governs Stage 6 emulator smoke if `banalservice` runtime changes trigger it).
- **Static Analysis & Governance**: `tools/auto_gate.py --ticket ATT-10886 --tier tier-a --base-ref sprint/2026-12-24_02_Spät --write-bundle --advance-jira` (`detekt_diff`, `pmd`, `loc_budgets`, `verify_requirement_governance.py`, `ANT-Android-SDKs = 160000`, `Localization Parity: N/A - 0 string changes`).
- **Machine-Generated Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-10886/manifest.json`](../test_evidence/tickets/ATT-10886/manifest.json).
