# Stage 5 Verification & Walkthrough: ATT-10541 — Guard `BANALService.onDestroy()` FootPodCalibrationSessionCoordinator Cleanup

**Ticket**: [ATT-10541](https://atrainingtracker.atlassian.net/browse/ATT-10541) (`1 SP`, `Bug`, `severity-major`, `tier-a`) | **Epic**: [ATT-5910](https://atrainingtracker.atlassian.net/browse/ATT-5910) | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-15_01_Früh` | **Branch**: `feature/ATT-10541` | **Gate 3**: [ATT-10572](https://atrainingtracker.atlassian.net/browse/ATT-10572) (`PASS`)  
**Requirements**: `REQ-SEN-044` (`REQ-SEN-044.6`, `[Verified]`), `REQ-SET-147.1` | **Tests**: `TST-SEN-044` (`TST-SEN-044.6`, `[Verified]`), `TST-SET-147.1`  
**Evidence Bundle**: [manifest.json](../test_evidence/tickets/ATT-10541/manifest.json) | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-15

---

## 1. Implemented Changes & Gate 3 (`ATT-10572`) Guardrails
* **`BANALService.java` (`1,457 / 1,465` target / `1,500` ceiling; `0` new `:app:pmdMain` findings; `0` new compiler warnings)**:
  * **`onDestroy()`**: Replaced unconditional `FootPodCalibrationSessionCoordinator.getInstance(this).stopObservingAndReset()` with `FootPodCalibrationSessionCoordinator.getExistingInstanceOrNull()` inside a PMD-commented `try/catch (Throwable ignored)` block (`Guardrail 1`). Eliminates `mBase == null` `NullPointerException` on unattached service teardown, avoids cold-instantiating an uninitialized singleton (§5.5), still stops/resets any active coordinator regardless of `mBase`, and guarantees trailing `mUserSportLock`, `clearInferredSportTelemetry()`, and all three `LifecycleUtils.safeUnregisterReceiver(...)` calls always execute.
  * **`onCreate()`**: Guarded coordinator startup with `if (getBaseContext() != null)` and non-null `Context appCtx = getApplicationContext()` inside a PMD-commented `try/catch (Throwable ignored)` so startup faults never abort broadcast receiver registration.
  * **`mResetAccumulatorsReceiver.onReceive()`**: Preferred `getExistingInstanceOrNull()` with `context.getApplicationContext()` strictly **inside** the `try` block (`Guardrail 2`) so `null` or unattached `ContextWrapper(null)` cannot throw before entering `try` and never cold-instantiates a broken singleton.
* **Sibling Audit (`0` diff)**: `FootPodCalibrationSessionCoordinator.kt` (`356` LoC) reused directly without adding an unsafe `?: context` fallback; all external callers (`ANTRunSpeedDevice`, `BTLERunSpeedDevice`, `ItpmsLocationBridge`, `DeviceDataRepository`, `PostWorkoutFinalizer`, `ErtsFootPodOdometryHelper`, `FootPodPostWorkoutCalibrator`) verified already guarded.
* **SWE.3 Detailed Design (`Guardrail 4`)**: Updated `docs/architecture/detailed_design/banal_service.md` (`v1.0.46`) — added `REQ-SEN-044` to header `Requirement Trace`, updated `BANALService.java` LoC (`1,457 / 1,500`), documented guarded `onCreate()`/`mResetAccumulatorsReceiver`/`onDestroy()` transitions and safe teardown, and linked `TST-SEN-044.6`.
* **Unit Tests (`Guardrail 3`)**: Added `FootPodCalibrationSessionCoordinator.resetForTesting()` isolation (strictly post-`unmockkAll()` in `@After`) and `@Tst("TST-SEN-044.6")` regression tests in `BanalServiceOffMainDbTest.kt` (`760 / 760` target LoC) and `BANALServiceLifecycleTest.kt` (`335 / 360` target LoC) using `mockkObject(FootPodCalibrationSessionCoordinator.Companion)`.

---

## 2. Verification Summary (Tier 1 Targeted Unit & Contract Suites)
* **Scope**: Tier 1 incremental targeted Gradle unit & contract suites (`7` suites, `56/56` PASS, `0` failures, `0` errors, `0` skipped) + `:app:pmdMain` baseline (`58 <= 60`, `0` new findings on `BANALService.java`) + `verify_requirement_governance.py` (`PASS`). *Non-UI backend service lifecycle fix (`0` UI/Compose/resource/string changes; emulator APK deployment skipped per Stage 5 non-UI policy).*

| Suite | Result | Verified Scope |
| :--- | :---: | :--- |
| `BanalServiceOffMainDbTest` | `12/12` PASS | All `10/10` existing tests (incl. `testBanalService_updateIndoorMode_bailsOutAfterDestroy` & `testBanalService_postDestroySubmission_noRejectedExecutionOrThreadLeak`) + `2` new `@Tst("TST-SEN-044.6")` tests (unattached `onDestroy()` zero-cold-init & trailing cleanup; active-coordinator stop & `Throwable` absorption) |
| `BANALServiceLifecycleTest` | `8/8` PASS | Existing lifecycle + new `@Tst("TST-SEN-044.6")` `onCreate()` fault containment & `mResetAccumulatorsReceiver` `null` / `ContextWrapper(null)` safety |
| `BANALServiceSportInferenceTest` | `6/6` PASS | 4-tier sport precedence, `RESET_ACCUMULATORS_INTENT`, and `onDestroy()` cleanup regression |
| `FootPodCalibrationSessionCoordinatorTest` | `8/8` PASS | Online calibration, `onNonTrackingMode`, and `flushConvergedOnWorkoutEnd` regression |
| `ArchitectureConformanceContractTest` | `16/16` PASS | Monolith LoC ratchets (`BANALService.java 1,457 / 1,500`) & layer decoupling (`0` `.ui.*` imports) |
| `DetailedDesignParityContractTest` | `3/3` PASS | SWE.3 `docs/architecture/detailed_design/banal_service.md` (`v1.0.46`) code parity |
| `InterfaceSignatureDriftContractTest` | `3/3` PASS | Zero unintended public/ABI signature drift |
| **Total (Tier 1 Targeted)** | **`56/56` PASS** | **100% PASS** (`0` failures, `0` errors, `0` skipped) |

---

## 3. Acceptance Criteria Verification & Governance
* **AC-1 (Unattached `onDestroy()` & Zero Cold Init)**: Verified (`BanalServiceOffMainDbTest`: `12/12` PASS; `getExistingInstanceOrNull() == null`; all `3` receivers unregistered).
* **AC-2 (Active Coordinator Teardown & Fault Isolation)**: Verified (`testBanalService_onDestroy_stopsExistingCoordinatorAndAbsorbsThrowable_tstSen044_6`: `observerScope` cancelled on unattached destroy; `RuntimeException` absorbed without skipping sport-state or receiver cleanup).
* **AC-3 (Sibling Guards in `onCreate()` & `mResetAccumulatorsReceiver`)**: Verified (`serviceLifecycle_onCreateAndResetReceiver_guardCoordinatorFaultsAndNullContext_tstSen044_6`: all `3` receivers registered despite init throw; `null` and `ContextWrapper(null)` handled without exception or cold init).
* **Governance & Living Docs**: `REQ-SEN-044` (`v1.0.139`) & `TST-SEN-044` (`v1.0.149`) promoted to `[Verified]`; master indexes synchronized; `check_static_analysis_baselines.py --require-pmd` PASS; `verify_requirement_governance.py` PASS; `auto_gate.py --write-bundle` archived under `docs/engineering/test_evidence/tickets/ATT-10541/`.
