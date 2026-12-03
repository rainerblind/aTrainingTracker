# Stage 3 Implementation Plan: `ATT-10014`

**Ticket**: `ATT-10014` (`2 SP`, `tier-a`) | **Requirements**: `REQ-CON-066` | **Tests**: `TST-CON-066` | **Base**: `sprint/2026-12-02_03_Nacht` (`1dbfb8fd`) | **Target Release**: `V5.0.0`

## 1. SWE.2/SWE.3 Architectural Decomposition, Concurrency & LoC Budgets (`REQ-PRO-114`, `REQ-PRO-129.2`)
1. **Lock-Free Session Battery Cache & SDK Fallback Helper (`PolarSessionBatteryCache.kt` — new internal file)**:
   - `internal class PolarSessionBatteryCache`:
     * Backed by `ConcurrentHashMap<String, Entry>` (`private data class Entry(val level: Int, val seq: Long)`) and `AtomicLong(0L)` — **100% lock-free**, adding zero edges to the acyclic `gattActionLock -> {OneShotTimer.lock -> offlineYieldLock, apiLock, searchTimeoutLock, reconnectLock, cadenceEstimatorLock}` DAG (`my_btle_device.md` §4.1).
     * `fun record(aliases: Collection<String>, level: Int)`: returns immediately unless `level in 0..100`; assigns `seq = sequence.incrementAndGet()` and stores `Entry(level, seq)` for each non-blank normalized alias.
     * `fun getLatest(aliases: Collection<String>): Int?`: scans `aliases`, returning `entry.level` for the maximum `seq` (deterministic newest reading across late-merged `MAC <-> 8-hex` alias closures), or `null`.
     * `fun clear(aliases: Collection<String>)`: removes each alias in `aliases` (leaving unrelated sibling Polar sensors untouched).
     * `fun clearAll()`: clears all entries.
   - `internal fun resolveBatteryLevelFromSdk(api: PolarBleApi?, candidates: Collection<String>): Int?`:
     * Iterates distinct non-blank `candidates`, invoking `try { api.getBatteryLevel(id) } catch (_: Throwable) { -1 }` (guarding `PolarBleSdkInternalException` when PSFTP is unready and `PolarServiceNotAvailable`), returning the first `level in 0..100`, else `null`.
2. **Coordinator Cache Lifecycle Integration (`PolarOfflineGattCoordinator.kt`, `1,487 -> <= 1,499/1,500`)**:
   - Add `private val batteryCache = PolarSessionBatteryCache()`.
   - Record on `multiplexerCallback.batteryLevelReceived(identifier, level)` (before listener routing so pre-alias early events are never lost) and on legacy `awaitFeaturesViaCallback` `batteryLevelReceived(identifier, level)`: `batteryCache.record(collectAliasClosure(identifier), level)`.
   - Expose `@JvmStatic fun getLastBatteryLevel(vararg identifiers: String?): Int? = batteryCache.getLatest(collectAliasClosure(*identifiers))`.
   - Clear target alias closure on:
     * `multiplexerCallback.deviceDisconnected(polarDeviceInfo)` (after `registerDeviceAliases` expands closure),
     * `forceDisconnectDevice(...)` (`batteryCache.clear(aliases)`),
     * `withGattYieldAndPolarApi` disconnect-on-exit (`if (!isSharedPersistentSession && disconnectOnExit)`).
   - Clear globally on `blePowerStateChanged(false)`, `releasePolarApi()` (`apiToShutdown != null`), and `resetForTesting()`.
3. **Bridge Hydration, Unified Matching & Late Alias Replay (`PolarOnlineStreamingBridge.kt`, `1,489 -> <= 1,499/1,500`)**:
   - Factor shared `private fun bridgeSessionIdentifiers(extraId: String? = null): Set<String>` (DRY reuse across `findReadySessionIdentifier` and `hydrateBatteryLevel` — `Coding Standards §1.1`).
   - Add `private fun hydrateBatteryLevel(api: PolarBleApi?, extraId: String? = null, allowApiFallback: Boolean = false)`:
     * Guard `if (isShutDown.get()) return`.
     * Query `PolarOfflineGattCoordinator.getLastBatteryLevel(extraId, activeSdkStreamId, coordinatorSessionKey, polarId, macAddress)` first.
     * Strictly when `cached == null && allowApiFallback`, call `resolveBatteryLevelFromSdk(api, bridgeSessionIdentifiers(extraId))` (preventing premature PSFTP exceptions and preventing relaxed MockK tests from injecting bogus `0%` when `FEATURE_BATTERY_INFO` is unready).
     * When `level != null && level in 0..100 && level != getBatteryPercentage()`, invoke `setBatteryPercentage(level)` (updates `mBatteryPercentage` and persists to `Devices.db` via `MyDevice.setBatteryPercentage()`).
   - Unify `sdkCallback.batteryLevelReceived(identifier, level)`: `if (!isShutDown.get() && matchesBridgeIdentifier(identifier) && level in 0..100) setBatteryPercentage(level)`.
   - Wire hydration at all 4 lifecycle convergence points:
     * `syncAlreadyOpenSessionIfReady(api)`: query `batteryReadyId = findReadySessionIdentifier(api, FEATURE_BATTERY_INFO)`, include `batteryReadyId` in `resolvedReadyId`, and call `hydrateBatteryLevel(api, batteryReadyId, allowApiFallback = batteryReadyId != null)` after `markBridgeConnected(notifySearchSuccess = true)`.
     * `sdkCallback.bleSdkFeatureReady(identifier, feature)`: handle `FEATURE_BATTERY_INFO -> hydrateBatteryLevel(polarApi, identifier, allowApiFallback = true)`; also replay cached battery (`allowApiFallback = false`) when `sessionOpenPendingFeatures` transitions to connected.
     * `sdkCallback.deviceConnected(polarDeviceInfo)`: replay cached battery via `hydrateBatteryLevel(polarApi, polarDeviceInfo.deviceId)` after `markBridgeConnected(notifySearchSuccess = true)`.
     * `handleDisCharacteristic(key, value)`: if `getBatteryPercentage() < 0`, call `hydrateBatteryLevel(polarApi)` after `recordDisCharacteristic` (covers DIS `0x2A25` late serial discovery).

| Target Production File | Key Symbols / Changes | Current -> Target LoC |
| :--- | :--- | :---: |
| `PolarSessionBatteryCache.kt` (`banalservice/.../polar/`) | New lock-free `PolarSessionBatteryCache` (`ConcurrentHashMap` + `AtomicLong`) & `resolveBatteryLevelFromSdk()` | `0 -> <= 75 / 1,500` |
| `PolarOfflineGattCoordinator.kt` (`banalservice/.../polar/`) | `batteryCache`, `getLastBatteryLevel(vararg)`, multiplexer/legacy record, targeted & global disconnect/shutdown clears | `1,487 -> <= 1,499 / 1,500` |
| `PolarOnlineStreamingBridge.kt` (`banalservice/.../polar/`) | `bridgeSessionIdentifiers()`, `hydrateBatteryLevel()`, unified `batteryLevelReceived()`, `FEATURE_BATTERY_INFO`, `syncAlreadyOpenSessionIfReady`, `deviceConnected` & DIS replay | `1,489 -> <= 1,499 / 1,500` |

- **SWE.3 Living Design (`REQ-PRO-114`)**: Update `docs/architecture/detailed_design/my_btle_device.md` (`PolarSessionBatteryCache`, `PolarOfflineGattCoordinator.getLastBatteryLevel()`, `PolarOnlineStreamingBridge` `FEATURE_BATTERY_INFO` / `syncAlreadyOpenSessionIfReady` / `deviceConnected` battery hydration, `REQ-CON-066`/`TST-CON-066` trace).
- **Explicitly Untouched**: `MyDevice.java`, `DevicesDatabaseManager.java`, `GetMergedDevicesUseCase.kt`, `MyBTLEDevice.java`, `DeviceManager.java`, SQLite schemas, UI, and `strings*.xml` (`0` edits).

## 2. Atomic Implementation Steps (Execute Strictly After Gate 3 `PASS`)
1. **Step 1 — Verify Gate 3 Sign-Off (`Rule 4.1`)**: Run `python3 tools/jira_util.py check-gate ATT-10020` (`exit 0`, `GATE_PASSED`) before modifying `app/src/`.
2. **Step 2 — Add `PolarSessionBatteryCache.kt` (`REQ-CON-066.1`, `.2`)**: Implement lock-free `PolarSessionBatteryCache` (`record`, `getLatest`, `clear`, `clearAll`) and `resolveBatteryLevelFromSdk()` (`<= 75` LoC, `0` Detekt warnings).
3. **Step 3 — Wire `PolarOfflineGattCoordinator.kt` (`REQ-CON-066.1`)**: Integrate `batteryCache`, expose `@JvmStatic getLastBatteryLevel(vararg)`, record in `multiplexerCallback` & legacy `awaitFeaturesViaCallback`, clear on targeted disconnect/unpair/transient-yield-exit and global BT-off/shutdown/reset (`<= 1,499` LoC).
4. **Step 4 — Wire `PolarOnlineStreamingBridge.kt` (`REQ-CON-066.2`, `.3`)**: Add `bridgeSessionIdentifiers()` & `hydrateBatteryLevel()`, unify `batteryLevelReceived` on `matchesBridgeIdentifier` + `!isShutDown`, wire `syncAlreadyOpenSessionIfReady`, `bleSdkFeatureReady` (`FEATURE_BATTERY_INFO` + `sessionOpenPendingFeatures`), `deviceConnected`, and DIS `0x2A25` replay (`<= 1,499` LoC).
5. **Step 5 — Author `TST-CON-066.1`–`.3` Unit Tests**: Add `PolarSessionBatteryCacheTest.kt` and extend `PolarOfflineGattCoordinatorCoexistenceTest.kt` & `PolarOnlineStreamingBridgeTest.kt` covering AC-1, AC-2, AC-3, boundary `0`/`100`/`-1`/`101`, PSFTP exception fallback, relaxed-mock non-call when `FEATURE_BATTERY_INFO` unready, reused bridge `23 -> 85` update, sibling isolation, and post-`shutDown()` guard.
6. **Step 6 — SWE.3 Sync & Stage 5 Verification**: Update `docs/architecture/detailed_design/my_btle_device.md`, run Tier-1 tests (`--verify-warm`, `--rerun`) + `:app:detekt` + `tools/auto_gate.py --ticket ATT-10014 --tier tier-a --write-bundle --advance-jira`, promote `REQ-CON-066`/`TST-CON-066` to `[Verified]`, and author `ATT-10014_walkthrough.md`.

## 3. Invariants, Verification Commands & Rollback
- **Invariants**: `0` new locks (acyclic `gattActionLock` DAG intact); `level in 0..100` bounds; `!isShutDown` write guard; `FEATURE_BATTERY_INFO`-gated `try/catch` SDK fallback; sibling Polar isolation; `<= 1,500` LoC ceilings; `0` Detekt/compiler warnings; `0` UI/string/DB/monolith edits.
- **Stage 4/5 Verification**: `python3 tools/parallel_sprint_lock.py --verify-warm --ref feature/ATT-10014 -- ./gradlew -Pkotlin.daemon.jvmargs=-Xmx3072m -Dorg.gradle.jvmargs=-Xmx4096m :app:testDebugUnitTest --rerun --tests "*PolarSessionBatteryCacheTest*" --tests "*PolarOfflineGattCoordinatorCoexistenceTest*" --tests "*PolarOnlineStreamingBridgeTest*" --tests "*PolarPmdStreamCoordinatorTest*" --tests "*PolarH10OfflineControllerTest*" --tests "*PolarVeritySenseOfflineControllerTest*" --tests "*ArchitectureConformanceContractTest*" --tests "*InterfaceSignatureDriftContractTest*" --tests "*DetailedDesignParityContractTest*"` + `:app:detekt` + `tools/auto_gate.py --ticket ATT-10014 --tier tier-a --write-bundle --advance-jira`.
- **Rollback**: Single atomic `git revert` on `feature/ATT-10014`; zero DB migration, public API breaking change, or UI rollback risk.
