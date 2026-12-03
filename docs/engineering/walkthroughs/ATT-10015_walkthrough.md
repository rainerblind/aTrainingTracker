# Stage 5 Verification Walkthrough: `ATT-10015`

**Ticket**: `ATT-10015` (`2 SP`, `tier-a`, `severity-minor` Bug) | **Target Release**: `V5.0.0` | **Gate 3**: `ATT-10021` (`PASS`)
**Requirements**: `REQ-CON-067` (`[Verified]`) | **Tests**: `TST-CON-067` (`[Verified]`) | **Evidence Bundle**: `docs/engineering/test_evidence/tickets/ATT-10015/`

## 1. Delivered Changes & Final LoC Budgets
| File | Summary of Changes | Final LoC / Ceiling |
| :--- | :--- | :---: |
| `PolarBatteryRefreshHelper.kt` (`banalservice/.../polar/`) | New internal helper consolidating `REQ-CON-066` hydration (`hydrate()`, `collectBridgeIdentifiers()`) and `REQ-CON-067` periodic 5-minute (`300_000 ms`) active GATT `0x2A19` refresh (`OneShotTimer`, superclass-walking R8-resilient `BleDeviceListener` lookup, strictly read-only `deviceSessions()` with sibling isolation, `gattActionLock`-linearized PFTP quiescence, non-throwing error guards) | `164 / 165 (<= 1,500)` |
| `PolarOnlineStreamingBridge.kt` (`banalservice/.../polar/`) | Wired `batteryRefreshHelper` across `markBridgeConnected()` (`ensureStarted`), both connected branches of `resumeAfterOfflineSync()` (`ensureStarted`), `sdkCallback.batteryLevelReceived()` (`resetTimer`), `pauseForOfflineSync()` (`cancel` pre-`gattActionLock`), `detachBridgeSessionState()` (`cancel`), and `shutDown()` (`cancel`); delegated `bridgeSessionIdentifiers` / `hydrateBatteryLevel` (`-5` LoC net reduction) | `1,493 / 1,496 (<= 1,500)` |
| `PolarOfflineGattCoordinator.kt` (`banalservice/.../polar/`) | Untouched (`0` edits — `multiplexerCallback.batteryLevelReceived()` already caches into `PolarSessionBatteryCache` and routes updates to bridges) | `1,497 / 1,500` (untouched) |
| `app/proguard-rules.pro` | Added `-keepclassmembers class com.polar.sdk.impl.BDBleApiImpl { private com.polar.androidcommunications.api.ble.BleDeviceListener listener; }` for R8 Release builds | `66` |
| `docs/architecture/detailed_design/my_btle_device.md` | Updated SWE.3 living design (`v1.0.21`) with `PolarBatteryRefreshHelper`, 5-minute active GATT `0x2A19` refresh, R8 ProGuard keep rule, `gattActionLock` quiescence, and `REQ-CON-067`/`TST-CON-067` trace | Living SWE.3 doc |

## 2. Acceptance Criteria Verification (`AC-1`, `AC-2`)
- **AC-1 (Periodic 5-Minute GATT `0x2A19` Read During Active Streaming)**: Verified by `PolarBatteryRefreshHelperTest#testTriggerGattBatteryRead_resolvesExactSuperclassAndR8FieldAndIsolatesSiblings_TST_CON_067_1`, `PolarBatteryRefreshHelperTest#testTriggerGattBatteryRead_nonThrowingGuardsForClosedUndiscoveredDisconnectedAndExceptions_TST_CON_067_1`, `PolarBatteryRefreshHelperTest#testPeriodicPollingLoop_fiveMinuteCadenceTransientRecoveryUnsolicitedResetAndLockLinearizability_TST_CON_067_2`, and `PolarOnlineStreamingBridgeTest#testPeriodicBatteryRefresh_pollsEveryFiveMinutesUpdatesDbAndResetsOnUnsolicitedCallback_TST_CON_067_2` — virtual-time `StandardTestDispatcher` `advanceTimeBy(300_000L)` issues active GATT `0x2A19` reads strictly on the matching open session (`0` sibling reads, `0` mutating `sessionByAddress()` calls), updates `MyDevice.setBatteryPercentage()` and `Devices.db` (`65% -> 62% -> 58% -> 51%`), recovers after transient GATT failures, resets the 5-minute countdown on unsolicited `batteryLevelReceived`, and verifies real `BleBattClient.processServiceData(0x2A19, [73], 0, false)` emission plus `app/proguard-rules.pro` keep rule.
- **AC-2 (Clean Pause/Cancel on Yield, Disconnect, BT-Off, and Shutdown)**: Verified by `PolarOnlineStreamingBridgeTest#testPeriodicBatteryRefresh_pausesForOfflineYieldResumesAndCancelsOnDisconnectBtOffAndShutDown_TST_CON_067_3` — `pauseForOfflineSync()` (via `PolarOfflineGattCoordinator.withGattYieldAndPolarApi`) cancels the refresh job immediately (`0` reads over `10 min` virtual time during PFTP yield), `resumeAfterOfflineSync()` re-arms and resumes in both already-connected and post-`syncAlreadyOpenSessionIfReady` branches, and `deviceDisconnected()`, `blePowerStateChanged(false)`, and `shutDown()` cancel immediately with `currentJob() == null` and zero leaked coroutines.

## 3. Tier-1 Targeted Verification & Static Analysis Scope
- **Targeted Gradle Run (`--verify-warm`, `--rerun` on `0c14c5a7`, `190/190 PASS`, `0` fail/err/skip)**:
  - `PolarBatteryRefreshHelperTest`: `3/3`
  - `PolarOnlineStreamingBridgeTest`: `68/68`
  - `PolarSessionBatteryCacheTest`: `2/2`
  - `PolarOfflineGattCoordinatorCoexistenceTest`: `15/15`
  - `PolarPmdStreamCoordinatorTest`: `16/16`
  - `PolarH10OfflineControllerTest`: `27/27`
  - `PolarVeritySenseOfflineControllerTest`: `33/33`
  - `ArchitectureConformanceContractTest`: `14/14`
  - `InterfaceSignatureDriftContractTest`: `3/3`
  - `DetailedDesignParityContractTest`: `3/3`
  - `SourceTextReadingAuditContractTest`: `6/6`
- **Static Analysis & Governance**: `:app:detekt` **0 findings**; `python3 tools/verify_requirement_governance.py` **100% PASS**; `0` UI/Compose/string/DB/monolith edits (`Localization Parity: N/A - 0 string changes`; non-UI backend BLE lifecycle fix per `Rule 7.6` / Stage 5 non-UI skip policy).
- **Automated Gate & Evidence Bundle**: Verified via `tools/auto_gate.py --ticket ATT-10015 --tier tier-a --base-ref sprint/2026-12-02_03_Nacht --write-bundle --advance-jira` -> `docs/engineering/test_evidence/tickets/ATT-10015/`.
