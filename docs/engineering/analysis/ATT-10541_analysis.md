# Stage 1 Analysis: ATT-10541 — Guard `BANALService.onDestroy()` FootPodCalibrationSessionCoordinator Cleanup Against Null Base Context

**Ticket**: [ATT-10541](https://atrainingtracker.atlassian.net/browse/ATT-10541) (`1 SP`, `Bug`, `severity-major`, `tier-a`) | **Epic**: [ATT-5910](https://atrainingtracker.atlassian.net/browse/ATT-5910)  
**Active Sprint**: `2026-12-15_01_Früh` | **Branch**: `feature/ATT-10541` | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-15

---

## 1. Problem Statement & Motivation
`BANALService.onDestroy()` (`BANALService.java:1151-1152`, introduced by `ATT-10477` @ `770c7987`) unconditionally invokes `FootPodCalibrationSessionCoordinator.getInstance(this).stopObservingAndReset()`. When `BANALService` is instantiated without an attached `ContextWrapper` base (`getBaseContext() == null`, as in Robolectric/JVM unit tests constructing an anonymous `BANALService` subclass directly, or defensive early teardown) and `FootPodCalibrationSessionCoordinator` has not yet been initialized (`instance == null`), `getInstance(this)` calls `context.applicationContext` -> `mBase.getApplicationContext()`, throwing an uncaught `NullPointerException`. This breaks `2/10` tests in `BanalServiceOffMainDbTest` (`testBanalService_updateIndoorMode_bailsOutAfterDestroy` and `testBanalService_postDestroySubmission_noRejectedExecutionOrThreadLeak`), aborts lines `1153-1163` (`mUserSportLock` reset, `clearInferredSportTelemetry()`, and `LifecycleUtils.safeUnregisterReceiver(...)`), and needlessly cold-instantiates a singleton during teardown when no coordinator was ever started.

---

## 2. Root Cause Analysis & Independent Peer Review (`ATT-3534`)
* **Root Cause Mechanism**:
  1. `BANALService` extends `android.app.Service` (`ContextWrapper`). Direct instantiation (`object : BANALService() { ... }`) leaves `mBase == null` (`getBaseContext() == null`).
  2. `FootPodCalibrationSessionCoordinator.getInstance(context)` (`FootPodCalibrationSessionCoordinator.kt:347-350`) evaluates `context.applicationContext` whenever `@Volatile private var instance == null`. On a `ContextWrapper` with `mBase == null`, `getApplicationContext()` throws `NullPointerException`.
  3. Throwing at `BANALService.java:1151-1152` aborts `onDestroy()` before `mUserSportLock` cleanup, `clearInferredSportTelemetry()`, and all three `LifecycleUtils.safeUnregisterReceiver(...)` calls (`:1153-1163`).
  4. Even when `getBaseContext() != null`, calling `getInstance(this)` during `onDestroy()` when `instance == null` violates §5.5 zero cold instantiation by constructing a singleton solely to reset an empty map.
* **Independent Peer Review & Sibling Audit**:
  * **`FootPodCalibrationSessionCoordinator.kt`**: Already exposes `@JvmStatic fun getExistingInstanceOrNull(): FootPodCalibrationSessionCoordinator? = instance` (`:351`). `stopObservingAndReset()` (`:100-109`) is pure Kotlin, leaf-locked (`stateLock` released before `scopeToCancel?.cancel()`), idempotent, and never touches `appContext`. **Non-leak invariant**: Do **not** change `getInstance(context)` to fall back `?: context` on unattached `Service` instances, because pinning a `Service` (or `mBase == null` wrapper) in a static singleton violates the leak-free `ApplicationContext` contract verified by `BANALServiceLifecycleTest`.
  * **Sibling Call Sites in `BANALService.java` (2 additional unguarded sites found)**:
    * `BANALService.java:1105-1106` (`onCreate()`): unguarded `getInstance(this).startObserving()` sits right before `ContextCompat.registerReceiver(...)` (`:1108-1110`); throwing aborts broadcast receiver registration.
    * `BANALService.java:238-239` (`mResetAccumulatorsReceiver.onReceive(context, intent)`): unguarded `getInstance(context).syncActiveFactorsAsync()` throws NPE if `context == null` or `context.getApplicationContext()` throws/returns `null`.
  * **Cross-Codebase Callers (all verified already guarded)**: `ANTRunSpeedDevice.java:109-114` (`mContext != null && mDeviceId > 0L` + `try/catch (Throwable ignored)`), `BTLERunSpeedDevice.java:223-229` (same), `ItpmsLocationBridge.kt:124` (`safeCall { getExistingInstanceOrNull()?.onNonTrackingMode(mode) }`) & `:228` (`safeCall { getInstance(ctx)... }`), `DeviceDataRepository.kt:590-593, 771-774` (`runCatching` with `Application`), `PostWorkoutFinalizer.kt:317-330` (`try/catch (Throwable)`), `ErtsFootPodOdometryHelper.kt:302` & `FootPodPostWorkoutCalibrator.kt:402` (`getExistingInstanceOrNull()`).

---

## 3. User Scope Grounding (`ATT-1250`) & Complexity (`REQ-PRO-029`)
* **In-Scope Goals (`1 SP`, `tier-a`, no split)**:
  1. Fix `BANALService.onDestroy()` (`:1151-1152`) to use `FootPodCalibrationSessionCoordinator.getExistingInstanceOrNull()` + `try/catch (Throwable ignored)` so unattached teardown never throws and never cold-instantiates a singleton while still stopping/resetting any initialized coordinator and guaranteeing lines `1153-1163` run.
  2. Guard sibling `BANALService.java` coordinator call sites (`onCreate()` `:1105-1106` and `mResetAccumulatorsReceiver.onReceive()` `:238-239`) with null-base-context / non-null `ApplicationContext` + `try/catch (Throwable ignored)`.
  3. Update living SWE.1/SWE.3/test specs (`REQ-SEN-044.6`, `TST-SEN-044.6`, `banal_service.md`) and verify `BanalServiceOffMainDbTest` (`10/10` PASS) plus targeted regression tests.
* **Out-of-Scope Non-Goals**: No changes to `ANTRunSpeedDevice.java`, `BTLERunSpeedDevice.java`, `ItpmsLocationBridge.kt`, `PostWorkoutFinalizer.kt`, `FootPodCalibrationSessionCoordinator.kt` public API, DB schemas, or UI/strings (`0` string changes).

---

## 4. Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`, §5.14)
* **Original Requirement ID & Target**: `REQ-SEN-044` (`REQ-SEN-044.2`, `docs/requirements/req_tracking_cockpit_part2.md`), amending the owning feature specification with `REQ-SEN-044.6` per `docs/coding_standards.md` §5.14 (`REQ-PRO-161`) rather than creating an orphan bug-fix REQ.
* **Historical Origin & Commit Trace**: `ATT-10477` @ `770c7987` (*Foot Pod Auto-Calibration, Per-Shoe Factor & History Chart*) added `BANALService` lifecycle ownership (`onCreate` / `mResetAccumulatorsReceiver` / `onDestroy`) for `FootPodCalibrationSessionCoordinator`.
* **Root Reason for Existing Formulation**: `BANALService` owns the coordinator's `SupervisorJob + Dispatchers.IO` observer lifecycle (`startObserving()` in `onCreate()`, `stopObservingAndReset()` in `onDestroy()`, `syncActiveFactorsAsync()` on accumulator reset) so live calibration works even when `MainActivity` is unbound and leaks zero coroutines on service destroy.
* **Preservation of Core Invariants**: Normal attached `BANALService` lifecycle (`onCreate()` -> `mResetAccumulatorsReceiver` -> `onDestroy()`) behaves 100% identically (`startObserving()`, `syncActiveFactorsAsync()`, and `stopObservingAndReset()` still run on the initialized singleton); only unattached/uninitialized/fault paths gain zero-cold-init and exception containment guards.

---

## 5. Change-Request Impact Analysis (`REQ-PRO-064` / ASPICE SUP.10)
* **Affected Requirements**: Amends `REQ-SEN-044` (`docs/requirements/req_tracking_cockpit_part2.md`) by adding `REQ-SEN-044.6` (`TST-SEN-044.6` in `docs/tests/tst_tracking_cockpit_part1.md`); verifies preservation of `REQ-SET-147.1` (`TST-SET-147.1`). **SYS.2/SYS.3 Impact (`REQ-PRO-131.4`)**: Zero new Android permissions, HAL/RF profiles, sensors, or external/cloud APIs; traces to existing `SYSREQ-TRK-001`, `SYSREQ-TRK-004`, `SYSREQ-TRK-010`.
* **Affected Architecture Elements**: `BANALService.java` (`1,438 / 1,500` LoC ceiling; `~+15` LoC); SWE.3 living detailed design `docs/architecture/detailed_design/banal_service.md` (§3 `onDestroy()` / `mResetAccumulatorsReceiver`, §4.3 Safe Teardown, §5 verification table).
* **Verification Impact & Test Surface**: `BanalServiceOffMainDbTest` (existing `10/10` + new `@Tst("TST-SEN-044.6")` cases), `BANALServiceLifecycleTest`, `BANALServiceSportInferenceTest`, `FootPodCalibrationSessionCoordinatorTest`, `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`.
* **Risk Assessment & Invariants**: **HIGH (`tier-a`)** — touches core `BANALService` lifecycle (`onCreate` / `onDestroy` / broadcast receiver). Mitigated by reusing existing `@JvmStatic getExistingInstanceOrNull()`, zero changes to lock ordering or `FootPodCalibrationSessionCoordinator` threading, strict `Code Lock` until Gate 3 `PASS`, and full regression verification.

---

## 6. Architectural Strategy & High-Level Solution
1. **`BANALService.onDestroy()` (`:1151-1152`)**: Replace `FootPodCalibrationSessionCoordinator.getInstance(this).stopObservingAndReset()` with `getExistingInstanceOrNull()` inside `try { ... } catch (Throwable ignored) { }` — stops/resets any active instance without touching `mBase`, avoids cold-instantiating an uninitialized singleton, and guarantees lines `1153-1163` always execute.
2. **`BANALService.onCreate()` (`:1105-1106`)**: Guard with `if (getBaseContext() != null)` + non-null `getApplicationContext()` inside `try { ... } catch (Throwable ignored) { }` so coordinator init errors never abort broadcast receiver registration (`:1108-1110`).
3. **`BANALService.mResetAccumulatorsReceiver.onReceive()` (`:238-239`)**: Prefer `getExistingInstanceOrNull()`, falling back to `getInstance(appCtx)` only when `context != null && context.getApplicationContext() != null`, wrapped in `try { ... } catch (Throwable ignored) { }`.
