# Stage 2 Requirement & Test Specification: ATT-10541 — Guard `BANALService.onDestroy()` FootPodCalibrationSessionCoordinator Cleanup

**Ticket**: [ATT-10541](https://atrainingtracker.atlassian.net/browse/ATT-10541) (`1 SP`, `Bug`, `severity-major`, `tier-a`) | **Epic**: [ATT-5910](https://atrainingtracker.atlassian.net/browse/ATT-5910)  
**Active Sprint**: `2026-12-15_01_Früh` | **Branch**: `feature/ATT-10541` | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-15  
**Requirement**: `REQ-SEN-044` (`REQ-SEN-044.6`, amending `docs/requirements/req_tracking_cockpit_part2.md` per §5.14) | **Test Spec**: `TST-SEN-044` (`TST-SEN-044.6`, `docs/tests/tst_tracking_cockpit_part1.md`)

---

## 1. Requirement Specification (`REQ-SEN-044.6`)
* **Attributes**: **Priority**: High | **Type**: Functional | **Verification Method**: Unit, Integration | **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-004`, `SYSREQ-TRK-010` | **Localization Parity**: `N/A - 0 string changes`
* **Normative Clause (`REQ-SEN-044.6`)**: During `BANALService` startup, session accumulator reset, and teardown (including when invoked on an unattached service context or when the foot pod calibration coordinator has not yet been initialized), `BANALService` SHALL complete sport-state clearing and receiver lifecycle operations without throwing uncaught exceptions or cold-instantiating an uninitialized coordinator, while stopping and resetting any already-initialized coordinator instance.
### Requirement Archaeology & Chesterton's Fence Audit
* **Original Requirement ID & Target**: Amends `REQ-SEN-044` (`docs/requirements/req_tracking_cockpit_part2.md`) targeting `BANALService.java` (per §5.14 `REQ-PRO-161`).
* **Historical Origin & Commit Trace**: `ATT-10477` (`770c7987`) added `BANALService` `onCreate`/`mResetAccumulatorsReceiver`/`onDestroy` coordinator calls without null-base-context or fault guards.
* **Root Reason for Existing Formulation**: `BANALService` owns the coordinator's observer lifecycle so calibration runs headless when `MainActivity` is unbound and releases coroutines on destroy.
* **Preservation of Core Invariants**: Preserves all `REQ-SEN-044.1`–`.5` behaviors, attached-service `startObserving()`/`syncActiveFactorsAsync()`/`stopObservingAndReset()` execution, `REQ-SET-147.1` off-Main DB teardown guarantees, and zero static `Service` context leaks.
* **Acceptance Criteria (Given-When-Then)**:
  * **AC-1 (Unattached `onDestroy()` & Zero Cold Instantiation)**: *Given* a directly instantiated `BANALService` (`getBaseContext() == null`) and `FootPodCalibrationSessionCoordinator.getExistingInstanceOrNull() == null`, *When* `onDestroy()` executes, *Then* `onDestroy()` completes without throwing `NullPointerException`, `FootPodCalibrationSessionCoordinator.getExistingInstanceOrNull()` remains `null`, sport state is cleared, and all 3 receivers are unregistered.
  * **AC-2 (Active Coordinator Teardown & Fault Isolation)**: *Given* an initialized `FootPodCalibrationSessionCoordinator` (normal or fault-injecting), *When* `BANALService.onDestroy()` executes (attached or unattached), *Then* `stopObservingAndReset()` is invoked on the existing instance and any thrown `Throwable` is absorbed so sport-lock reset and receiver unregistration still run.
  * **AC-3 (Sibling Guards in `onCreate()` & `mResetAccumulatorsReceiver`)**: *Given* null/unattached context or a throwing coordinator during `onCreate()` or `mResetAccumulatorsReceiver.onReceive()`, *When* invoked, *Then* no uncaught exception escapes, no unattached singleton is cold-instantiated, `onCreate()` still registers its 3 receivers, and `mResetAccumulatorsReceiver` still clears inferred/user sport telemetry.

---

## 2. Test Specification (`TST-SEN-044.6`)
| Case ID | Target File & Method (`@Tst("TST-SEN-044.6")`) | Scope | Precondition & Action | Expected Assertion |
| :--- | :--- | :--- | :--- | :--- |
| `TST-SEN-044.6a` | `BanalServiceOffMainDbTest`: existing `testBanalService_updateIndoorMode_bailsOutAfterDestroy` & `testBanalService_postDestroySubmission_noRejectedExecutionOrThreadLeak` (`10/10`) | Unit (Robolectric) | Reset `FootPodCalibrationSessionCoordinator.resetForTesting()` in `@Before`/`@After`; construct anonymous `BANALService()` (`getBaseContext() == null`); call `onDestroy()` | `10/10` PASS with zero `NullPointerException`; `mOwnedDbExecutor == null`; queued DB tasks bail out cleanly |
| `TST-SEN-044.6b` | `BanalServiceOffMainDbTest`: `testBanalService_onDestroy_unattachedSkipsColdInitAndCompletesCleanup_tstSen044_6` | Unit (Robolectric) | Unattached `BANALService()` with `getExistingInstanceOrNull() == null`, active inferred sport telemetry, tracking `unregisterReceiver` calls; invoke `onDestroy()` | Zero exception; `getExistingInstanceOrNull() == null` (no cold init); inferred/user sport state cleared; all 3 receivers (`mResetAccumulatorsReceiver`, `mNewLapReceiver`, `mStartSearchForPairedDevices`) unregistered |
| `TST-SEN-044.6c` | `BanalServiceOffMainDbTest`: `testBanalService_onDestroy_stopsExistingCoordinatorAndAbsorbsThrowable_tstSen044_6` | Unit (Robolectric) | (1) Pre-initialized coordinator -> unattached `onDestroy()`; (2) mocked `getExistingInstanceOrNull()` whose `stopObservingAndReset()` throws `RuntimeException` -> `onDestroy()` | (1) `stopObservingAndReset()` invoked without touching `mBase`; (2) `Throwable` absorbed and all 3 receivers + sport state still cleaned up |
| `TST-SEN-044.6d` | `BANALServiceLifecycleTest`: `serviceLifecycle_onCreateAndResetReceiver_guardCoordinatorFaultsAndNullContext_tstSen044_6` | Unit (Robolectric) | (1) Attached `onCreate()` when `FootPodCalibrationSessionCoordinator.getInstance(any())` throws `IllegalStateException`; (2) `mResetAccumulatorsReceiver.onReceive(null, intent)` and unattached `ContextWrapper(null)` with cold singleton | (1) `onCreate()` succeeds and registers all 3 receivers; (2) `onReceive()` clears inferred/user sport state without throwing and `getExistingInstanceOrNull() == null` |
| `TST-SEN-044.6e` | Tier-1 Regression & Contract Suites (`BANALServiceLifecycleTest`, `BANALServiceSportInferenceTest`, `FootPodCalibrationSessionCoordinatorTest`, `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`) | Unit / Contract | Execute targeted Gradle suites (`N/A - 0 string changes`) | `100%` PASS; `BANALService.java <= 1,500` LoC; SWE.3 `banal_service.md` parity PASS |

---

## 3. Traceability Matrix
| Test Case | Requirement | System Req | Status |
| :--- | :--- | :--- | :--- |
| `TST-SEN-044.6a`–`d` | `REQ-SEN-044.6`, `REQ-SET-147.1` | `SYSREQ-TRK-001`, `SYSREQ-TRK-004`, `SYSREQ-TRK-010` | Specified (`[Planned]`) |
| `TST-SEN-044.6e` | `REQ-SEN-044.2`, `REQ-PRO-114`, `REQ-PRO-129.2` | `SYSREQ-TRK-001` | Specified (`[Planned]`) |
