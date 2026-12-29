# Stage 3 Implementation Plan: ATT-10541 — Guard `BANALService.onDestroy()` FootPodCalibrationSessionCoordinator Cleanup

**Ticket**: [ATT-10541](https://atrainingtracker.atlassian.net/browse/ATT-10541) | **Parent Epic**: [ATT-5910](https://atrainingtracker.atlassian.net/browse/ATT-5910) | **Risk Tier**: `tier-a` (`1 SP`)  
**Requirements**: `REQ-SEN-044` (`REQ-SEN-044.6`) | **Tests**: `TST-SEN-044` (`TST-SEN-044.6`), `TST-SET-147.1` | **Code Lock**: Active (`0` edits in `app/src/`)  
**Active Sprint**: `2026-12-15_01_Früh` | **Branch**: `feature/ATT-10541` | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-15

---

## 1. SWE.2 / SWE.3 Architectural Decomposition & Guard Design
* **Living Detailed Design Impact (`REQ-PRO-114`)**: `docs/architecture/detailed_design/banal_service.md` (update §3 `onCreate()` / `mResetAccumulatorsReceiver` / `onDestroy()`, §4.3 Safe Teardown, §5 verification table, version bump + Change History).
* **Component 1 — `BANALService.java` (3 coordinator lifecycle call sites)**:
  * Import `com.atrainingtracker.trainingtracker.repositories.FootPodCalibrationSessionCoordinator;` (consistent with existing `SportTypesRepository` import; zero upward `.ui.*` imports).
  * **`onDestroy()` (`:1151-1152`)**: Replace `FootPodCalibrationSessionCoordinator.getInstance(this).stopObservingAndReset()` with `FootPodCalibrationSessionCoordinator.getExistingInstanceOrNull()` guarded by `try { ... } catch (Throwable ignored) { }`. Never invokes `this.getApplicationContext()` (eliminating `mBase == null` NPE on unattached `BANALService` instances), never cold-instantiates a singleton when uninitialized (§5.5), still stops and resets any existing coordinator instance regardless of `mBase`, and guarantees lines `1153-1163` (`mUserSportLock`, `clearInferredSportTelemetry()`, and all three `LifecycleUtils.safeUnregisterReceiver(...)` calls) always run.
  * **`onCreate()` (`:1105-1106`)**: Guard with `if (getBaseContext() != null)` + non-null `Context appCtx = getApplicationContext()` inside `try { FootPodCalibrationSessionCoordinator.getInstance(appCtx).startObserving(); } catch (Throwable ignored) { }` so coordinator initialization faults never abort broadcast receiver registration (`:1108-1110`).
  * **`mResetAccumulatorsReceiver.onReceive(Context context, Intent intent)` (`:238-239`)**: Prefer `getExistingInstanceOrNull()`; only fall back to `getInstance(appCtx)` when `context != null` and `context.getApplicationContext() != null`, wrapped in `try { ... } catch (Throwable ignored) { }` so null/unattached contexts never throw or pin a `Service` instance in the static singleton.
* **Sibling Audit (`FootPodCalibrationSessionCoordinator.kt` & Other Callers)**:
  * `FootPodCalibrationSessionCoordinator.kt` (`0` diff): Already exposes `@JvmStatic getExistingInstanceOrNull()` (`:351`) and pure-Kotlin leaf-locked `stopObservingAndReset()` (`:100-109`). Explicitly preserve `context.applicationContext` in `getInstance(context)` (no `?: context` fallback) so unattached `Service` objects can never leak into the static singleton.
  * Verified already guarded (`0` diff): `ANTRunSpeedDevice.java:109-114`, `BTLERunSpeedDevice.java:223-229`, `ItpmsLocationBridge.kt:124,228`, `DeviceDataRepository.kt:590-593,771-774`, `PostWorkoutFinalizer.kt:317-330`, `ErtsFootPodOdometryHelper.kt:302`, `FootPodPostWorkoutCalibrator.kt:402`.
* **UI Consistency**: No UI changes (`0` string changes; `TranslationParityTest` unaffected).

---

## 2. Target LoC Budgets (`REQ-PRO-129.2`)
| File | Current LoC | Target LoC Cap | Action & Responsibility |
| :--- | ---: | :--- | :--- |
| `app/src/main/java/com/atrainingtracker/banalservice/BANALService.java` | `1,438` | `<= 1,465 / 1,500` | Update: guard `onDestroy()`, `onCreate()`, `mResetAccumulatorsReceiver` coordinator calls |
| `app/src/main/java/com/atrainingtracker/trainingtracker/repositories/FootPodCalibrationSessionCoordinator.kt` | `356` | `356` (`0` diff) | Untouched: reuse existing `@JvmStatic getExistingInstanceOrNull()` & `stopObservingAndReset()` |
| `app/src/test/java/com/atrainingtracker/banalservice/BanalServiceOffMainDbTest.kt` | `675` | `<= 760 / 1,500` | Update: reset coordinator in `@Before`/`@After`, verify `10/10` + add `@Tst("TST-SEN-044.6")` teardown/fault tests |
| `app/src/test/java/com/atrainingtracker/banalservice/BANALServiceLifecycleTest.kt` | `290` | `<= 360 / 1,500` | Update: add `@Tst("TST-SEN-044.6")` sibling `onCreate()` & `mResetAccumulatorsReceiver` guard tests |
| `docs/architecture/detailed_design/banal_service.md` | `192` | `<= 215` | Update: §3, §4.3, §5 + Change History for `REQ-SEN-044.6` / `TST-SEN-044.6` |

---

## 3. Atomic Implementation Sequence (Stage 4 — Strictly Post-Gate-3 `PASS`)
1. **Step 0 (`Rule 4.1` Code Lock Check)**: Run `python3 tools/jira_util.py check-gate <IMPL_PLAN_SUBTASK_KEY>` and verify exit `0` (`GATE_PASSED`) before editing any `app/src/` file.
2. **Step 1 (`BANALService.java`, `REQ-SEN-044.6`)**: Add `FootPodCalibrationSessionCoordinator` import and guard all 3 call sites (`onDestroy()` `:1151-1152` via `getExistingInstanceOrNull()` + `try/catch (Throwable ignored)`; `onCreate()` `:1105-1106` via `getBaseContext() != null` + non-null `getApplicationContext()` + `try/catch (Throwable ignored)`; `mResetAccumulatorsReceiver.onReceive()` `:238-239` via `getExistingInstanceOrNull()` fallback to non-null `context.getApplicationContext()` + `try/catch (Throwable ignored)`).
3. **Step 2 (Unit & Regression Tests, `TST-SEN-044.6`)**:
   * In `BanalServiceOffMainDbTest.kt`: call `FootPodCalibrationSessionCoordinator.resetForTesting()` in `@Before`/`@After`; confirm all `10/10` existing tests PASS (including `testBanalService_updateIndoorMode_bailsOutAfterDestroy` and `testBanalService_postDestroySubmission_noRejectedExecutionOrThreadLeak`); add `@Tst("TST-SEN-044.6")` tests covering (a) unattached `onDestroy()` skips cold init (`getExistingInstanceOrNull() == null`), clears sport state, and unregisters all 3 receivers, and (b) `onDestroy()` stops/resets an already-initialized coordinator even when unattached and absorbs a `Throwable` thrown by `stopObservingAndReset()` without skipping remaining cleanup.
   * In `BANALServiceLifecycleTest.kt`: add `@Tst("TST-SEN-044.6")` test verifying `onCreate()` registers all 3 receivers even if coordinator startup throws, and `mResetAccumulatorsReceiver.onReceive(null, ...)` / unattached `ContextWrapper(null)` clears sport telemetry cleanly without throwing or cold-instantiating.
4. **Step 3 (SWE.3 Docs, Verification & Auto-Gate)**: Update `docs/architecture/detailed_design/banal_service.md`; run Tier-1 targeted tests + `:app:pmdMain`; promote `REQ-SEN-044` / `TST-SEN-044` to `[Verified]` and sync `docs/requirements.md` / `docs/tests.md`; run `tools/verify_requirement_governance.py` and `tools/auto_gate.py --ticket ATT-10541 --tier tier-a --write-bundle`.

---

## 4. Pre-Submission Architectural Self-Check (`ATT-10186`)
* **Invariants**: Preserves normal attached `BANALService` coordinator lifecycle (`startObserving()`, `syncActiveFactorsAsync()`, `stopObservingAndReset()`), `REQ-SEN-044.1`–`.5`, `REQ-SET-147.1`, leak-free `ApplicationContext`-only singleton contract, `BANALService.java <= 1,500` LoC, `0` DB/UI/string changes, and `Rule 81` zero islands / zero public `*DatabaseManager`/`Cursor` getters.
* **Concurrency & Dispatcher Ownership**: `onCreate()`, `onDestroy()`, and `BroadcastReceiver.onReceive()` execute on Main/Binder thread; `getExistingInstanceOrNull()` performs a lock-free read of `@Volatile instance`; `stopObservingAndReset()` acquires leaf `stateLock` only and cancels `observerScope` (`SupervisorJob + Dispatchers.IO`) strictly outside `stateLock`; `mDbExecutorLock` / `mUserSportLock` lock ordering is unchanged.
* **Failure & Rollback Behavior**: `try/catch (Throwable ignored)` (matching `BANALService.java:279,808`, `ANTRunSpeedDevice.java:113`, `BTLERunSpeedDevice.java:227`, zero `android.util.Log` inside catch so plain-JVM tests never fail on unmocked `Log`) guarantees teardown (`mUserSportLock`, `clearInferredSportTelemetry()`, `LifecycleUtils.safeUnregisterReceiver`) and startup receiver registration always complete; isolated on `feature/ATT-10541` for trivial single-branch revert.
* **Explicit Test Contract & `@Tst` Linkage (`TST-SEN-044.6`, `TST-SET-147.1`)**:
  `./gradlew :app:testDebugUnitTest --rerun --tests "com.atrainingtracker.banalservice.BanalServiceOffMainDbTest" --tests "com.atrainingtracker.banalservice.BANALServiceLifecycleTest" --tests "com.atrainingtracker.banalservice.BANALServiceSportInferenceTest" --tests "com.atrainingtracker.trainingtracker.repositories.FootPodCalibrationSessionCoordinatorTest" --tests "com.atrainingtracker.trainingtracker.build.ArchitectureConformanceContractTest" --tests "com.atrainingtracker.trainingtracker.build.DetailedDesignParityContractTest" --tests "com.atrainingtracker.trainingtracker.build.InterfaceSignatureDriftContractTest"`
