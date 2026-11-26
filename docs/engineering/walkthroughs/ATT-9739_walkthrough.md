# Stage 5 Walkthrough & Verification: ATT-9739 - PolarOnlineStreamingBridge Resting Verity Sense PPI Recovery

**Ticket**: [ATT-9739](https://rainerblind.atlassian.net/browse/ATT-9739) | **Gate 3**: [ATT-9763](https://rainerblind.atlassian.net/browse/ATT-9763) (`Erledigt`) | **Parent Epic**: [ATT-3539](https://rainerblind.atlassian.net/browse/ATT-3539) (*HRV*)  
**Target Release**: `V5.0.0` | **Active Sprint**: `2026-11-26_02_Spät` | **Branch**: `feature/ATT-9739` | **Date**: 2026-11-26  
**Requirements & Tests**: `REQ-HRV-053` (`req_aftermath_periods.md` `v1.0.49`) $\leftrightarrow$ `TST-HRV-053` (`tst_aftermath_periods.md` `v1.0.55`) -> **`[Verified]`**  
**Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-9739/`](../test_evidence/tickets/ATT-9739/)

---

## 1. Implementation Summary
1. **`PolarPmdStreamCoordinator.kt` (`604 -> 718 / 1,500` LoC)**:
   - Hardened `OneShotTimer` with `CoroutineStart.LAZY` (starting outside `synchronized(lock)` after cancelling superseded jobs) and added `cancelAndReportActive(onLockedCancel): Boolean`.
   - Added reusable `YieldAwareDelayedRestart(scope)` with bounded Dekker retry (`MAX_YIELD_DEKKER_ATTEMPTS = 3`) closing concurrent offline-GATT-yield races on both `schedule()` and `onElapsed()`, plus `pauseForYield()`, `resumeAfterYield()`, `cancel()`, `currentJob()`, and `isDeferredForYield()`.
   - Added optional `shouldContinue: () -> Boolean = { true }` to `collectPmdWithAlreadyInStateRecovery(...)`, enforced at `while (true)` loop entry, pre-retry `stopStreaming`, and post-backoff `delayFn`.
2. **`PolarOnlineStreamingBridge.kt` (`1,472 -> 1,483 / 1,500` LoC, `0` public JVM signature drift, `0` new compiler warnings)**:
   - Tracked `onlineStreamingReady` (set in `bleSdkFeatureReady(FEATURE_POLAR_ONLINE_STREAMING)` strictly guarded on `!isShutDown && isConnectedFlag` alongside `startImuCollection()`, set in `syncAlreadyOpenSessionIfReady`, cleared in `detachBridgeSessionState` & `shutDown`).
   - Wired `verityPpiRecovery = PolarPmdStreamCoordinator.YieldAwareDelayedRestart(scope)` (`500 ms` default = `RETRY_BACKOFF_MS[0]`) into `recoverHrStream()` so resting (`READY`/`IDLE`) Verity Sense restarts `startPpiCollection(api)` on a sibling coroutine (surviving `StreamSlot.HR` self-cancellation from `processHrData()`).
   - Preserved `REQ-SET-126.1` workout isolation: cancelled `verityPpiRecovery` in `stopVerityPpiAndClearLatchedRr()`, `detachBridgeSessionState()`, `shutDown()`, and disconnected `resumeAfterOfflineSync()`; wired `pauseForYield()` / connected `resumeAfterYield()` for offline PFTP coexistence; strengthened `startPpiCollection()` `preAcquire`, post-probe, and `collectPmdWithAlreadyInStateRecovery(shouldContinue)` with `!isShutDown && isConnectedFlag && !isOfflineGattYielded() && shouldStreamVerityPpi`.
3. **Living Detailed Design (`docs/architecture/detailed_design/my_btle_device.md` `v1.0.17`, `REQ-PRO-114`)**:
   - Documented `YieldAwareDelayedRestart` resting Verity Sense PPI recovery, full acyclic lock DAG `gattActionLock -> {OneShotTimer.lock -> offlineYieldLock, ...}`, stale post-disconnect guard, and `REQ-HRV-053` / `TST-HRV-053` traceability.

---

## 2. Tier-1 Targeted Verification Matrix (`102/102` PASS, `0` failed, `0` skipped)
*Scope: Tier-1 incremental `--rerun` across all 6 Polar & architecture/signature/detailed-design contract suites (`-Pkotlin.daemon.jvmargs=-Xmx3072m`, `0` new compiler warnings; JUnit XMLs & SHA-256 manifest archived in `docs/engineering/test_evidence/tickets/ATT-9739/`).*

| Test Suite (`app/src/test/...`) | Count | Result | Verified `TST-HRV-053` Scope |
| :--- | :---: | :---: | :--- |
| `PolarOnlineStreamingBridgeTest` | `63/63` | **PASS** | `TST-HRV-053.1`/`.2` (5 new methods: `READY`/`IDLE` delayed PPI restart + `ERROR_ALREADY_IN_STATE` recovery; in-collector `processHrData` flatline self-cancel survival; `TRACKING`/`PAUSED`/H10/pre-PMD/stale post-disconnect callback suppression; mid-delay broadcast & silent `TRACKING`, disconnect, BT-off, `shutDown`, supersede cancellation; mid-delay offline yield deferral & post-yield resting/tracking/disconnected behavior) + `REQ-SET-126`/`REQ-HRV-051` regressions |
| `PolarPmdStreamCoordinatorTest` | `15/15` | **PASS** | `TST-HRV-053.2` (3 new methods: `OneShotTimer.cancelAndReportActive` + zero-delay unconfined `LAZY`; `YieldAwareDelayedRestart` bounded Dekker races, pause/resume/cancel; `collectPmdWithAlreadyInStateRecovery(shouldContinue)` loop-entry/pre-retry/post-backoff aborts) |
| `PolarHrStreamHealthMonitorTest` | `7/7` | **PASS** | `TST-HRV-053.3` (`REQ-SET-126.1`/`.2` health-monitor regression parity) |
| `ArchitectureConformanceContractTest` | `11/11` | **PASS** | `TST-HRV-053.3` (`PolarOnlineStreamingBridge.kt = 1,483/1,500`, `PolarPmdStreamCoordinator.kt = 718/1,500`) |
| `InterfaceSignatureDriftContractTest` | `3/3` | **PASS** | `TST-HRV-053.3` (zero public JVM signature drift on `PolarOnlineStreamingBridge`) |
| `DetailedDesignParityContractTest` | `3/3` | **PASS** | `TST-HRV-053.3` (`my_btle_device.md` `v1.0.17` SWE.3 parity) |

---

## 3. Emulator Smoke Verification (`emulator-5554`, `Pixel_8_Android_15`) & Invariants
- **Runtime Smoke**: Assembled debug APK (`:app:assembleDebug` PASS), installed onto `emulator-5554` (`Performing Streamed Install Success`), launched `com.atrainingtracker.debug/.MainActivityWithNavigation`, verified `adb logcat -b crash -d` clean (`CRASH_LOG_LEN=0`, `EMULATOR_SMOKE_CLEAN=PASS`), and visually inspected [`ATT-9739_emulator_smoke.png`](../test_evidence/tickets/ATT-9739/screenshots/ATT-9739_emulator_smoke.png) via `read_file` (cockpit Start screen rendered cleanly with sensor toolbar & `+ Pair Sensor`).
- **UI Consistency**: `No UI changes.` | **Localization Parity**: `N/A - 0 string changes`.
- **Invariants**: `PolarOnlineStreamingBridge.kt` `1,483 <= 1,490 / 1,500` LoC; `0` edits to `PolarHrStreamHealthMonitor.kt`, `DeviceManager.java`, `TrackerService.java`, `MyBTLEDevice.java`, `PolarVeritySenseOfflineController.kt`, and `res/values*/strings*.xml`; `feature/ATT-9739` kept intact for Stage 6 Cold Review (`Final Review (Agent)`).
