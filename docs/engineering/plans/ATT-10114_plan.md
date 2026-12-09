# Stage 3 Implementation Plan: `ATT-10114`

**Ticket**: `ATT-10114` (`3 SP`, `tier-a`) | **Requirements**: `REQ-TRK-102` | **Tests**: `TST-TRK-102` | **Base**: `sprint/2026-12-08_03_Nacht` (`99a4d6d0`) | **Target Release**: `V5.0.0`

## 1. SWE.2 Architectural Decomposition, Concurrency & LoC Budgets (`REQ-PRO-114`, `REQ-PRO-129.2`)
- **Sensor & Accumulator Layer (`banalservice/sensor/`)**:
  - `MySensor.java`: Add `public static boolean isFiniteValue(Object value)` (allows `null`, `String`, `Integer`/`Long`/`Short`/`Byte`; rejects `Double`/`Float`/other `Number` with `!Double.isFinite`) and `protected final void logNonFiniteDrop(String context, Object value)` (rate-limited via `AtomicInteger` on counts `1..3` and `% 60 == 0`, wrapped in `try/catch (Throwable)` for plain-JVM safety). Gate `newValue(T)` at entry before mutating `mValue`/`mLastUpdateTimestamp` or notifying `mSensorListeners`.
  - `MyAccumulatorSensor.java`: Add `private static boolean isFiniteNumber(Number value)` (`value != null && isFiniteValue(value)`) guarding constructor `registeredInitial`, `accumulate(N)`, `increment(N, boolean)`, `setInitialValue(N)`, `resetTo(N)`, plus post-arithmetic `diff`/`nextValue` overflow checks before mutating `mLastAbsoluteValue`/`mValue`/`mInitialValue`. Add `private final Object mNotificationLock = new Object()` with strict lock order **`mNotificationLock` (outer) -> `this` (inner, released before listener callbacks)** across `accumulate()`, `increment()`, `reset()`, `setInitialValue()`, and `resetTo()`. `getValue()` acquires `this` only; `addSensorListener()` never acquires `mNotificationLock` -> guarantees mutation-order notification delivery (`CON-08`), `Thread.holdsLock(this) == false` (`REQ-FIL-031.2`), and zero AB-BA deadlock with `ProxySensor`/`MySensorManager`.
- **Filter Pipeline (`banalservice/filters/`)**:
  - `MyFilter.kt`: Guard `reseed(value: Number?)` to ignore non-finite `value` (`value != null && !value.toDouble().isFinite()`) **before** calling `reset()` so bad input never wipes valid history.
  - `ExponentialSmoothingFilter.kt`, `AverageFilter.kt`, `MaxValueFilter.kt`, `NumberedMovingAverageFilter.kt`, `TimedMovingAverageFilter.kt`: Drop non-finite `Number` samples in `newValue()` (`!d.isFinite()`), non-finite `delta` in `TimedMovingAverageFilter.shiftValues()`, and non-finite `value` in `TimedMovingAverageFilter.reseed()` before clearing. Gate `AverageFilter.newValue()` on `!TrainingApplication.isRecordingSuspended()` (covering manual pause + auto-pause).
  - `TimedMovingAverageFilter.kt`: Add `@JvmOverloads constructor(deviceName: String?, sensorType: SensorType, seconds: Long, private val clockMs: () -> Long = ClockDevice::getMonotonicTimeMs)` (preserving 3-arg Java/Kotlin ABI and plain-JVM `System.nanoTime() / 1_000_000L` fallback via `ClockDevice.getMonotonicTimeMs()`, `mSeconds = seconds.coerceAtLeast(1L)`), expose `protected fun nowMs(): Long = clockMs()`, and replace all 3 `System.currentTimeMillis()` sites (`reseed`, `newValue`, `trimValues`) with `nowMs()`.
  - `NumberedMovingAverageFilter.kt`: Clamp `mSize = size.coerceAtLeast(1)` in initializer.
  - `FilterData.kt` & `FilterManager.kt`: Change `FilterData` fields to immutable `@JvmField val` (zero external mutators repo-wide; preserves `@JvmOverloads` 4/5-arg constructors & `hashKey` ABI) and add `fun normalized(): FilterData`. In `FilterManager`, normalize via `val normalized = filterData.normalized()` across `createFilter()`, `getFilteredSensorData()`, `shiftFilter()`, and `reseedFilter()`, and sanitize non-finite/`<= 0` `filterConstant` in `instantiateFilter()` (`MOVING_AVERAGE_NUMBER` -> `>= 1`, `MOVING_AVERAGE_TIME` -> `>= 1L`).
- **Location Override (`banalservice/devices/`)**:
  - `SpeedAndLocationDevice.java`: Change `applyFusedDistanceOverride()` (`:624-627`) to `double safeFallback = Double.isFinite(fallbackDelta) ? Math.max(0.0, fallbackDelta) : 0.0; return Double.isFinite(fusedDelta) ? Math.max(0.0, fusedDelta) : safeFallback;`.
- **SWE.3 Detailed Design Maintenance (`REQ-PRO-114`)**: Update `docs/architecture/detailed_design/banal_service.md` (monotonic patch version bump, `REQ-TRK-102`/`TST-TRK-102` trace, `mNotificationLock -> this`, monotonic filter clock, immutable `FilterData`, updated LoC).

| Target Production File | Role / Key Symbols | Current -> Target LoC |
| :--- | :--- | :---: |
| `MySensor.java` (`banalservice/sensor/`) | `isFiniteValue()`, `logNonFiniteDrop()`, `newValue()` finite gate | `142 -> <= 185 / 1,500` |
| `MyAccumulatorSensor.java` (`banalservice/sensor/`) | `isFiniteNumber()`, `mNotificationLock -> this`, `accumulate`/`increment`/`reset`/`setInitialValue`/`resetTo` | `235 -> <= 295 / 1,500` |
| `MyFilter.kt` (`banalservice/filters/`) | `reseed()` pre-reset finite guard | `81 -> <= 90 / 1,500` |
| `ExponentialSmoothingFilter.kt` (`banalservice/filters/`) | `newValue()` finite guard | `77 -> <= 85 / 1,500` |
| `AverageFilter.kt` (`banalservice/filters/`) | `newValue()` finite guard + `!TrainingApplication.isRecordingSuspended()` | `63 -> <= 70 / 1,500` |
| `MaxValueFilter.kt` (`banalservice/filters/`) | `newValue()` finite guard | `77 -> <= 85 / 1,500` |
| `TimedMovingAverageFilter.kt` (`banalservice/filters/`) | `@JvmOverloads` `clockMs = ClockDevice::getMonotonicTimeMs`, `nowMs()`, finite guards, `mSeconds >= 1L` | `124 -> <= 155 / 1,500` |
| `NumberedMovingAverageFilter.kt` (`banalservice/filters/`) | `mSize = size.coerceAtLeast(1)`, `newValue()` finite guard | `78 -> <= 92 / 1,500` |
| `FilterData.kt` (`banalservice/filters/`) | Immutable `@JvmField val`, `normalized(): FilterData` | `35 -> <= 45 / 1,500` |
| `FilterManager.kt` (`banalservice/filters/`) | `normalized()` across `createFilter`/`getFilteredSensorData`/`shiftFilter`/`reseedFilter`, `instantiateFilter()` bounds | `387 -> <= 410 / 1,500` |
| `SpeedAndLocationDevice.java` (`banalservice/devices/`) | `applyFusedDistanceOverride()` `Double.isFinite` guard | `910 -> <= 920 / 1,500` |

- **Explicitly Untouched**: `ProxySensor.java`, `MySensorManager.java`, `ClockDevice.java`, `UI/Compose`, `strings*.xml` (`0` edits), SQLite schemas (`0` edits), and `ANT-Android-SDKs`.

## 2. Atomic Implementation Steps (Execute Strictly After Gate 3 `PASS`)
1. **Step 1 — Verify Gate 3 Sign-Off (`Rule 4.1`)**: Run `python3 tools/jira_util.py check-gate <IMPL_PLAN_SUBTASK_KEY>` and confirm exit `0` (`GATE_PASSED`) before modifying any file under `app/src/`.
2. **Step 2 — Harden `MySensor.java` & `MyAccumulatorSensor.java` (`REQ-TRK-102.1`, `REQ-TRK-102.4`)**:
   - Implement `isFiniteValue()`, rate-limited plain-JVM-safe `logNonFiniteDrop()`, and `newValue()` gate in `MySensor.java`.
   - Implement `isFiniteNumber()`, overflow checks, and `mNotificationLock -> this` serialized dispatch across `accumulate()`, `increment()`, `reset()`, `setInitialValue()`, and `resetTo()` in `MyAccumulatorSensor.java` (keeping `Thread.holdsLock(this) == false` during callbacks).
3. **Step 3 — Harden Filters, `FilterData`, `FilterManager` & `SpeedAndLocationDevice` (`REQ-TRK-102.1`–`.3`)**:
   - Add finite guards to `MyFilter.reseed()`, `ExponentialSmoothingFilter`, `AverageFilter` (+ `isRecordingSuspended()`), `MaxValueFilter`, `NumberedMovingAverageFilter` (+ `mSize.coerceAtLeast(1)`), and `TimedMovingAverageFilter` (+ `@JvmOverloads` `clockMs = ClockDevice::getMonotonicTimeMs`, `nowMs()`, `mSeconds.coerceAtLeast(1L)`).
   - Make `FilterData` immutable (`@JvmField val`) with `normalized()`, update `FilterManager` (`createFilter`, `getFilteredSensorData`, `shiftFilter`, `reseedFilter`, `instantiateFilter` bounds), and harden `SpeedAndLocationDevice.applyFusedDistanceOverride()` with `Double.isFinite`.
4. **Step 4 — Author `TST-TRK-102.1`–`.4` Unit Tests & Align `FilterNullSafetyTest` (`REQ-TRK-102.1`–`.4`)**:
   - Update `FilterNullSafetyTest.TestableTimedMovingAverageFilter#addAgedSample` to stamp `nowMs() - ageMillis`.
   - Add `SensorAndFilterHardeningTest.kt` (`@Tst("TST-TRK-102.1")`–`@Tst("TST-TRK-102.4")`, 7 methods covering all non-finite/auto-pause/monotonic-clock/size-clamp/map-key-immutability/concurrent-barrier-ordering contracts) and add `SpeedAndLocationDeviceResilienceTest#applyFusedDistanceOverride_nonFiniteInfinityFallsBackSafely_tstTrk102_1` (`@Tst("TST-TRK-102.1")`).
5. **Step 5 — SWE.3 Sync, Tier-1 Verification & Stage 5 (`REQ-PRO-114`)**:
   - Update `docs/architecture/detailed_design/banal_service.md`, execute `--verify-warm` targeted tests + `tools/auto_gate.py --ticket ATT-10114 --tier tier-a --write-bundle --advance-jira`, promote `REQ-TRK-102`/`TST-TRK-102` to `[Verified]`, and author `docs/engineering/walkthroughs/ATT-10114_walkthrough.md`.

## 3. Invariants, Failure/Rollback & Verification Commands
- **Invariants & Live Reachability (`Rule 81`)**: All 11 modified classes are live production `BANALService` core components (`0` island classes); `MySensor.newValue(null)` disconnect semantics, `MyAccumulatorSensor` `mZeroValue = 1` & `Thread.holdsLock(this) == false`, Rule 50 post-trim `null`, `ExponentialSmoothingFilter` `alpha` `IllegalArgumentException`, `@JvmOverloads` ABI, `InterfaceSignatureDriftContractTest`, and `0` UI/DB/string edits are strictly preserved.
- **Failure & Rollback**: Bad inputs fail closed (drop + rate-limited plain-JVM-safe warning) without corrupting state; single atomic `git revert` on `feature/ATT-10114` with zero DB/API rollback risk.
- **Stage 4/5 Verification Commands** (`--verify-warm`, NEVER `--rerun-tasks`):
  - `python3 tools/parallel_sprint_lock.py --verify-warm --ref feature/ATT-10114 -- ./gradlew -Pkotlin.daemon.jvmargs=-Xmx3072m -Dorg.gradle.jvmargs=-Xmx4096m :app:testDebugUnitTest --rerun --tests "*SensorAndFilterHardeningTest*" --tests "*FilterNullSafetyTest*" --tests "*FilterResetAndPreStartTest*" --tests "*FilterInitializationAndBoundsTest*" --tests "*FilterManagerRebindTest*" --tests "*FilterManagerAccumulatorResetTest*" --tests "*ProxySensorAndFilterManagerIdKeyTest*" --tests "*MyAccumulatorSensorTest*" --tests "*MyAccumulatorSensorResetToTest*" --tests "*SensorAndDeviceConcurrencyStressTest*" --tests "*SpeedAndLocationDeviceResilienceTest*" --tests "*SpeedAndLocationDeviceDisplacementTest*" --tests "*InterfaceSignatureDriftContractTest*" --tests "*ArchitectureConformanceContractTest*" --tests "*DetailedDesignParityContractTest*"`
  - `python3 tools/auto_gate.py --ticket ATT-10114 --tier tier-a --write-bundle --advance-jira`
