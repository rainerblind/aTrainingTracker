# Stage 5 Walkthrough & Verification: ATT-9834 — On-Device Motorized Vehicle Driving Detection

**Ticket**: [ATT-9834](https://rainerblind.atlassian.net/browse/ATT-9834) | **Gate 3**: [ATT-9885](https://rainerblind.atlassian.net/browse/ATT-9885) (`Erledigt`) | **Parent Epic**: [ATT-166](https://rainerblind.atlassian.net/browse/ATT-166) (*Sensor Filtering & Fusion*)  
**Target Release**: `V5.0.0` | **Active Sprint**: `2026-11-28_03_Nacht` | **Branch**: `feature/ATT-9834` | **Date**: 2026-11-29  
**Requirements & Tests**: `REQ-FIL-059` (`req_tracking_cockpit_part3.md` `v1.0.98`) $\leftrightarrow$ `TST-FIL-059` (`tst_tracking_cockpit_part2.md` `v1.0.107`) -> **`[Verified]`**  
**Code Commit**: `f028f519` | **Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-9834/`](../test_evidence/tickets/ATT-9834/)

---

## 1. Implementation Summary & LoC Budgets (`11/11` Checks PASS)
- **`VehicleDrivingDetector.kt` (`518 / 520` LoC, `0` Detekt findings)**: Pure-JVM `@Synchronized` 1-Hz state machine fusing trusted GNSS (`acc <= 25 m`, `speed <= 70 m/s`, `age <= 5 s` in consistent monotonic domain), `establishedPreDriveSport` latch (immune to mid-dwell `RUN -> BIKE` coasting flips), datum-tagged `AltitudeSource` sliding-window `dh/ds` grade ring (`|dh/dt| <= 15 m/s`, clears on datum switch & pause), fast-descent immunity (`grade <= -3.5%` blocked `< 25 m/s`), active bike HW / active footstrike vetoes, drop-to-silent bike HW boost (`<= 60 s` recency, `15 s` corroborated / `18 s` default unpaused dwell), pre-drive stop anchor (`preDriveExitAnchor`), and single-fire per-session dismissal latch.
- **`VehicleDrivingBridge.kt` (`257 / 260` LoC, `0` Detekt findings)**: Package-scoped (`setPackage`) intent codec (`toIntent`/`fromIntent`), async `SportSpeedPriors` refresh, MSL-preferring raw-GNSS forwarding (`LocationCompat.getMslAltitudeMeters` fallback to `GNSS_WGS84`), and O(1) `ClockTickListener` evaluation pulling optional `ATT_FUSED` cues via `DeviceManager.getSpeedAndLocationDevice_ATTFused()` with graceful degradation when unpaired.
- **`BANALService.java` (`1,199 / 1,240` LoC), `SpeedAndLocationDevice.java` (`869 / 890`), `SpeedAndLocationDevice_ATTFused.kt` (`1,498 / 1,500`), `KinematicSportTypeDiscriminator.kt` (`634 / 660`)**: Owns `mVehicleDrivingDetector`, drives it via `cDeviceManager.addClockTickListener(...)` (`+0` LoC to `DeviceManager.java`), ingests raw GNSS from both default `GPS`/`GoogleFused` (`onNewLocation`) and pre-EKF `ATT_FUSED` (`onLocationChanged` before `updateCarriageClassification()`), exposes synchronized `dismissVehicleDrivingAlertForCurrentWorkout()` / `isVehicleDrivingAlertDismissed()`, and resets on `clearInferredSportTelemetry()` & `onDestroy()`.
- **`OfflineTelemetryReplayHarness.kt` / `OfflineReplayModels.kt`**: Wired 1-Hz `VehicleDrivingDetector` and exported `vehicleDrivingDetectedCount` & `vehicleDrivingEvents` on `OfflineReplayScorecard`.
- **SWE.2 / SWE.3 & Scope Invariants**: Updated `docs/architecture.md` (`v1.0.63`), `fusion_ekf.md` (`v1.0.1`), and `banal_service.md` (`v1.0.16`). Zero edits to `PhoneCarriageClassifier.kt`, `DeviceManager.java`, `TrackerService.java`, `ANT-Android-SDKs`, UI, DB (`WorkoutSamples.db`), `PhoneCarriageMode` codes `-1..7`, or `strings*.xml` (`N/A - 0 string changes`).

---

## 2. Tier-1 Targeted Verification Matrix
*Scope: Tier-1 incremental `--rerun` across `32` dependent/contract suites (`252/252` PASS, `0` failed, `0` errors, `0` skipped) on `3cc353f0`, followed by `f028f519` post-Detekt-fix re-run (`36/36` PASS across the 3 `VehicleDriving` / `OfflineTelemetryReplay` suites) and full `auto_gate.py --write-bundle` dependent-suite SHA-256 verification.*

| Test Suite (`app/src/test/...`) | Count | Result | Verified `TST-FIL-059` Scope |
| :--- | :---: | :---: | :--- |
| `VehicleDrivingDetectorTest` | `7/7` | **PASS** | `TST-FIL-059.1`–`.3`: run-to-car + `RUN->BIKE` latch, bike drop-to-silent, bakery-stop reset, alpine descent + datum switch + `\|dh/dt\|>15 m/s` spike, ski/highway thresholds, HW/footstrike vetoes, staleness/pause/reset |
| `VehicleDrivingBridgeAndServiceTest` | `3/3` | **PASS** | `TST-FIL-059.4`: `toIntent`/`fromIntent` `setPackage`, default GPS-only (`ATT_FUSED == null`) via `BANALService` `ClockTickListener`, synchronized dismissal & `RESET_ACCUMULATORS`/`onDestroy` reset |
| `OfflineTelemetryReplayHarnessTest` | `26/26` | **PASS** | `TST-FIL-059.5`: live run-to-car surviving `RUN->BIKE` coasting flip, `-6%` alpine cycling descent (`0` events), plus all archived Pixel 10 regressions |
| `KinematicSportTypeDiscriminatorTest`, `Multisport*` (`3` suites) | `24/24` | **PASS** | Read-only IMU RMS accessors & multisport transition non-regression |
| `SpeedAndLocationDevice*` (`7` suites) + `BANALService*` (`14` suites) | `164/164` | **PASS** | Dual raw-GNSS forwarding (`GPS`/`GoogleFused`/`ATT_FUSED`), lifecycle & package-scoped broadcast hygiene |
| `ArchitectureConformance*`, `DetailedDesignParity*`, `InterfaceSignatureDrift*` (`3` suites) + `2` adjacent suites (`SportSpeedPriors*`) | `28/28` | **PASS** | Monolith LoC ceilings, SWE.2/SWE.3 parity, public ABI stability, `SportSpeedPriors` loading |

---

## 3. Static Analysis (Detekt), Governance & Stage 6 Readiness
- **Detekt Diff Audit (`f028f519`)**: Ran `:app:detekt` and audited `app/build/reports/detekt/detekt.xml` against `git diff -U0 sprint/2026-11-28_03_Nacht...HEAD -- *.kt` -> **`ADDED_LINE_DETEKT_FINDINGS = 0`**; all 4 new Kotlin files (`VehicleDrivingDetector.kt`, `VehicleDrivingBridge.kt`, `VehicleDrivingDetectorTest.kt`, `VehicleDrivingBridgeAndServiceTest.kt`) report **`0` findings file-wide**. Pre-existing untouched lines in the 5 modified legacy `.kt` files account for all remaining legacy Detekt findings.
- **UI / Emulator / Localization**: Non-UI backend fusion ticket (`No UI changes`, `N/A - 0 string changes`); per `stage5-verification/SKILL.md` §2, APK emulator deployment is skipped in favor of targeted JVM/Robolectric/contract tests.
- **Governance & Branch State**: `verify_requirement_governance.py --base sprint/2026-11-28_03_Nacht` exit `0`; SHA-256 evidence bundle archived under `docs/engineering/test_evidence/tickets/ATT-9834/`; `feature/ATT-9834` kept intact (not merged onto `sprint/2026-11-28_03_Nacht`) for independent Stage 6 Cold Review.
