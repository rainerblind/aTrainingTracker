# Stage 5 Verification Walkthrough: `ATT-10014`

**Ticket**: `ATT-10014` (`2 SP`, `tier-a`, `severity-minor` Bug) | **Target Release**: `V5.0.0` | **Gate 3**: `ATT-10020` (`PASS`)
**Requirements**: `REQ-CON-066` (`[Verified]`) | **Tests**: `TST-CON-066` (`[Verified]`) | **Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-10014/`](../test_evidence/tickets/ATT-10014/evidence_summary.json)

## 1. Delivered Changes & Final LoC Budgets
| File | Summary of Changes | Final LoC / Ceiling |
| :--- | :--- | :---: |
| `PolarSessionBatteryCache.kt` (`banalservice/.../polar/`) | New lock-free `ConcurrentHashMap` + `AtomicLong` monotonic alias-aware battery cache (`record`/`getLatest`/`clear`/`clearAll` with `BleDisStringSanitizer` + uppercase normalization, `0..100` bounds) and `resolveBatteryLevelFromSdk()` `try/catch` SDK fallback | `75 / 75 (<= 1,500)` |
| `PolarOfflineGattCoordinator.kt` (`banalservice/.../polar/`) | Wired `batteryCache`, `@JvmStatic getLastBatteryLevel(vararg)`, pre-routing recording in `multiplexerCallback` & legacy `awaitFeaturesViaCallback`, sibling-isolated clears on `deviceDisconnected`/`forceDisconnectDevice`/non-shared `withGattYieldAndPolarApi` exit, and global clears on BT-off/`releasePolarApi` (`1->0`)/`resetForTesting()` | `1,497 / 1,499 (<= 1,500)` |
| `PolarOnlineStreamingBridge.kt` (`banalservice/.../polar/`) | Added `bridgeSessionIdentifiers(extraId)` (`extraId` first) and `hydrateBatteryLevel()` (coordinator cache first, `FEATURE_BATTERY_INFO`-gated SDK fallback, `!= getBatteryPercentage()` update); unified `batteryLevelReceived()` on `!isShutDown && matchesBridgeIdentifier && 0..100`; wired `syncAlreadyOpenSessionIfReady`, `bleSdkFeatureReady` (`FEATURE_BATTERY_INFO` + `sessionOpenPendingFeatures`), `deviceConnected`, and DIS `0x2A25` replay | `1,498 / 1,499 (<= 1,500)` |
| `docs/architecture/detailed_design/my_btle_device.md` | Updated SWE.3 living design (`v1.0.20`) with `PolarSessionBatteryCache`, `getLastBatteryLevel`, bridge hydration/unified alias matching, and `REQ-CON-066`/`TST-CON-066` trace | Living SWE.3 doc |

## 2. Acceptance Criteria Verification (`AC-1`..`AC-3`)
- **AC-1 (Already-Open Shared Session Hydrates Battery Immediately)**: Verified by `PolarOnlineStreamingBridgeTest#testAlreadyOpenSharedSession_hydratesBatteryFromCoordinatorAndSafeFeatureFallback_TST_CON_066_2` and `PolarSessionBatteryCacheTest#testResolveBatteryLevelFromSdk_queriesCandidatesInPriorityOrderAndGuardsExceptions_TST_CON_066_2` — attaching to an already-open session with cached `23%` updates `bridge.getBatteryPercentage()` from `-1` to `23` and persists `23` to `Devices.db` without touching `api.getBatteryLevel()`; unready `FEATURE_BATTERY_INFO` never invokes `api.getBatteryLevel()` on relaxed mocks; ready `FEATURE_BATTERY_INFO` tolerates `PolarBleSdkInternalException` and hydrates `67%` into memory & `Devices.db`.
- **AC-2 (Custom-Named Sensor Without 8-Hex Suffix Never Drops Early Callback)**: Verified by `PolarOnlineStreamingBridgeTest#testCustomNamedSensorWithoutHexSuffix_replaysEarlyBatteryAndUnifiesIdentifierMatching_TST_CON_066_3` — `"Polar Verity Sense"` (`mac = 24:AC:AC:24:82:56`, no cached `polar_id`) receiving `multiplexerCallback.batteryLevelReceived("24825632", 23)` prior to alias registration replays `23` on `deviceConnected` (and `"My Optical Strap"` replays `42` on DIS `0x2A25`), persists to `Devices.db`, matches via unified `matchesBridgeIdentifier()`, and rejects out-of-range & post-`shutDown()` updates.
- **AC-3 (Disconnect Clears Stale Cache Without Harming Siblings)**: Verified by `PolarOfflineGattCoordinatorCoexistenceTest#testSharedSessionBatteryCache_recordsAcrossAliasesAndClearsOnDisconnectWithoutHarmingSibling_TST_CON_066_1` and `PolarSessionBatteryCacheTest#testBatteryCache_normalizesKeysEnforcesBoundsAndResolvesMonotonicLatest_TST_CON_066_1` — `deviceDisconnected`, `forceDisconnectDevice`, and non-shared `withGattYieldAndPolarApi` clear target alias closures while sibling `CAFE1234` stays `90%`; BT-off and `releasePolarApi` (`1->0`) clear globally; post-charge reconnect updates reused bridge `23% -> 85%`.

## 3. Tier-1 Targeted Verification & Static Analysis Scope
- **Targeted Gradle Run (`--verify-warm`, `--rerun` on `6fe434c9`, `179/179 PASS`, `0` fail/err/skip)**:
  - `PolarSessionBatteryCacheTest`: `2/2`
  - `PolarOfflineGattCoordinatorCoexistenceTest`: `15/15`
  - `PolarOnlineStreamingBridgeTest`: `66/66`
  - `PolarPmdStreamCoordinatorTest`: `16/16`
  - `PolarH10OfflineControllerTest`: `27/27`
  - `PolarVeritySenseOfflineControllerTest`: `33/33`
  - `ArchitectureConformanceContractTest`: `14/14`
  - `DetailedDesignParityContractTest`: `3/3`
  - `InterfaceSignatureDriftContractTest`: `3/3`
- **Static Analysis & Governance**: `:app:detekt` **0 findings**; `python3 tools/verify_requirement_governance.py` **100% PASS**; `0` UI/Compose/string/DB/monolith edits (`Localization Parity: N/A - 0 string changes`; non-UI backend BLE lifecycle fix per `Rule 7.6` / Stage 5 non-UI skip policy).
- **Automated Gate & Evidence Bundle**: Verified via `tools/auto_gate.py --ticket ATT-10014 --tier tier-a --base-ref sprint/2026-12-02_03_Nacht --write-bundle --advance-jira` -> [`docs/engineering/test_evidence/tickets/ATT-10014/`](../test_evidence/tickets/ATT-10014/manifest.json).
