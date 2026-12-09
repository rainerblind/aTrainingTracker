# Stage 5 Walkthrough — ATT-10114

**Ticket**: `ATT-10114` (`3 SP`, `Bug`, `tier-a`, `severity-major`) | **Epic**: `ATT-166` | **Target Release**: `V5.0.0` | **Sprint**: `2026-12-09_01_Früh` (carryover from `2026-12-08_03_Nacht`) | **Branch**: `feature/ATT-10114` | **Date**: 2026-12-09  
**Traceability**: `[Verified]` `REQ-TRK-102` (`.1`–`.4`) <-> `TST-TRK-102` (`.1`–`.4`); `SYSREQ-TRK-003`, `SYSREQ-TRK-004`, `SYSREQ-TRK-006` | **Localization Parity**: `N/A - 0 string changes`  
**Evidence Bundle**: [evidence_summary.json](../test_evidence/tickets/ATT-10114/evidence_summary.json) | [manifest.json](../test_evidence/tickets/ATT-10114/manifest.json) | [junit_summary.json](../test_evidence/tickets/ATT-10114/junit_summary.json)

## 1. Summary of Changes
1. **Central Finite-Value Gate & Auto-Pause Isolation (`ERR-02` / `G-19`, `REQ-TRK-102.1`)**:
   - [MySensor.java](../../../app/src/main/java/com/atrainingtracker/banalservice/sensor/MySensor.java) (`177/1,500` LoC): Added `isFiniteValue()`, rate-limited plain-JVM-safe `logNonFiniteDrop()`, and `newValue()` finite gate while preserving `null` disconnect/clear and integer/string semantics.
   - [MyAccumulatorSensor.java](../../../app/src/main/java/com/atrainingtracker/banalservice/sensor/MyAccumulatorSensor.java) (`282/1,500` LoC): Guarded constructor `registeredInitial`, `accumulate()`, `increment()`, `setInitialValue()`, `resetTo()`, deprecated `newValue()`, and post-arithmetic `diff`/`nextValue` overflow checks.
   - [MyFilter.kt](../../../app/src/main/java/com/atrainingtracker/banalservice/filters/MyFilter.kt) (`84`), [ExponentialSmoothingFilter.kt](../../../app/src/main/java/com/atrainingtracker/banalservice/filters/ExponentialSmoothingFilter.kt) (`83`), [AverageFilter.kt](../../../app/src/main/java/com/atrainingtracker/banalservice/filters/AverageFilter.kt) (`67`), [MaxValueFilter.kt](../../../app/src/main/java/com/atrainingtracker/banalservice/filters/MaxValueFilter.kt) (`81`), [TimedMovingAverageFilter.kt](../../../app/src/main/java/com/atrainingtracker/banalservice/filters/TimedMovingAverageFilter.kt) (`142`), [NumberedMovingAverageFilter.kt](../../../app/src/main/java/com/atrainingtracker/banalservice/filters/NumberedMovingAverageFilter.kt) (`81`): Rejected non-finite samples across `newValue()`, `reseed()` (before `reset()`), and `shiftValues()`; gated both `AverageFilter.newValue()` and `MaxValueFilter.newValue()` on `!TrainingApplication.isRecordingSuspended()` (manual pause + auto-pause, Stage 6 Bounce 1/5 parity heal).
   - [SpeedAndLocationDevice.java](../../../app/src/main/java/com/atrainingtracker/banalservice/devices/SpeedAndLocationDevice.java) (`911/1,500` LoC): Hardened `applyFusedDistanceOverride()` with `Double.isFinite` on both `fusedDelta` and `fallbackDelta`.
2. **Injectable Monotonic Filter Clock (`ERR-01` / `G-19`, `REQ-TRK-102.2`)**:
   - Added `@JvmOverloads` `clockMs: () -> Long = ClockDevice::getMonotonicTimeMs` and `protected fun nowMs()` in `TimedMovingAverageFilter.kt`, replacing all 3 `System.currentTimeMillis()` calls and clamping `mSeconds.coerceIn(1L, MAX_WINDOW_SECONDS)`. Aligned `FilterNullSafetyTest.TestableTimedMovingAverageFilter#addAgedSample` to `nowMs()`.
3. **Bounds Clamping & Immutable `FilterData` Keys (`ERR-03` / `ERR-05`, `REQ-TRK-102.3`)**:
   - Clamped `NumberedMovingAverageFilter.mSize = size.coerceAtLeast(1)` and sanitized non-finite/`<= 0` `filterConstant` in [FilterManager.kt](../../../app/src/main/java/com/atrainingtracker/banalservice/filters/FilterManager.kt) (`389/1,500` LoC).
   - Made [FilterData.kt](../../../app/src/main/java/com/atrainingtracker/banalservice/filters/FilterData.kt) (`43/1,500` LoC) fields immutable `@JvmField val` with `normalized(): FilterData`, applied symmetrically in `createFilter()`, `getFilteredSensorData()`, `shiftFilter()`, and `reseedFilter()`.
4. **Serialized Accumulator Notification Ordering & SWE.3 Sync (`CON-08`, `REQ-TRK-102.4`)**:
   - Added `mNotificationLock` (`mNotificationLock -> this`, releasing `this` before listener dispatch) across `accumulate()`, `increment()`, `reset()`, `setInitialValue()`, and `resetTo()` in `MyAccumulatorSensor.java`.
   - Synchronized SWE.3 [banal_service.md](../../architecture/detailed_design/banal_service.md) (`v1.0.27`); `docs/architecture.md` unchanged (no new subsystem/prefix).

## 2. Verification Evidence (Tier-1 Targeted JVM & Automated Gate)
* **Tier-1 Targeted JVM Unit & Contract Suites (`94/94 PASS`, `0` fail, `0` err, `0` skip; `0` compiler warnings on modified files)**:

| Test Suite | Result | Verified Scope |
| :--- | :---: | :--- |
| `SensorAndFilterHardeningTest` | **8/8 PASS** | `TST-TRK-102.1`–`.4`: finite gates, `AverageFilter`/`MaxValueFilter` auto-pause, monotonic clock, size clamping, immutable keys, barrier & stress ordering |
| `SpeedAndLocationDeviceResilienceTest` & `...DisplacementTest` | **14/14 PASS** | `TST-TRK-102.1`: `±Infinity`/`NaN` fused override & non-finite `fallbackDelta` fallback + GPS displacement regression |
| `FilterNullSafetyTest`, `FilterResetAndPreStartTest`, `FilterInitializationAndBoundsTest` | **20/20 PASS** | `TST-TRK-102.2` + Rule 50 post-trim `null`, reset/pre-start, alpha/bounds regressions |
| `FilterManagerRebindTest`, `FilterManagerAccumulatorResetTest`, `ProxySensorAndFilterManagerIdKeyTest` | **17/17 PASS** | `FilterManager` rebind, accumulator reset, and `deviceId`/`ProxySensor` key regressions |
| `MyAccumulatorSensorTest`, `MyAccumulatorSensorResetToTest`, `SensorAndDeviceConcurrencyStressTest` | **15/15 PASS** | `Thread.holdsLock(this) == false` (`REQ-FIL-031.2`), `mZeroValue = 1`, concurrency stress |
| `InterfaceSignatureDriftContractTest`, `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest` | **20/20 PASS** | Zero ABI drift, LoC ceilings (`<= 1,500`), SWE.3 `banal_service.md` parity |

* **Non-UI Backend Scope & Governance**: `0` UI/Compose/resource/DB changes (`agent_emulator.py check-install-required` reports `INSTALL_REQUIRED=true` due to `banalservice/` runtime package files for Stage 6 live smoke check). Promoted `REQ-TRK-102` & `TST-TRK-102` to `[Verified]`, synced master indexes (`verify_requirement_governance.py --sync-indexes` exit `0`), and generated SHA-256 evidence bundle via `auto_gate.py --ticket ATT-10114 --tier tier-a --base-ref sprint/2026-12-09_01_Früh --write-bundle --advance-jira`.

## 3. Acceptance Criteria Sign-Off
* **AC-1 (Finite-Value Gate & Auto-Pause Isolation)**: **PASS** (`TST-TRK-102.1`).
* **AC-2 (Monotonic Filter Clock Resilience)**: **PASS** (`TST-TRK-102.2`).
* **AC-3 (Filter Bounds & Map-Key Immutability)**: **PASS** (`TST-TRK-102.3`).
* **AC-4 (Accumulator Notification Ordering & Deadlock Freedom)**: **PASS** (`TST-TRK-102.4`).
