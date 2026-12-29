# Stage 5 Walkthrough: ATT-10423 — UID-Wide BLE Scan Priority Quota, Interactive Fence & Polar Connect-Scan Accounting

**Ticket**: `ATT-10423` (`tier-a`, `severity-major`, `3 SP`, Epic `ATT-5910`, Target Release `V5.0.0`)  
**Branch**: `feature/ATT-10423` (off `sprint/2026-12-11_01_Früh`, Gate 3 `ATT-10450` `GATE_PASSED`)  
**Requirements / Tests**: `REQ-CON-073` (`.1`–`.4`) `[Verified]` $\leftrightarrow$ `TST-CON-074` (`.1`–`.4`) `[Verified]` (`SYSREQ-TRK-001`, `SYSREQ-TRK-002`, `SYSREQ-DEX-007`)  
**Evidence Bundle**: `docs/engineering/test_evidence/tickets/ATT-10423/` | **Localization**: `N/A - 0 string changes`

---

## 1. Summary of Implemented Changes

1. **Two-Tier Priority Quota, Owner-Scoped Interactive Fence & Pre-Quota Coalescing (`BleScanCoordinator.kt`, `599 / 600` LoC)**:
   - Partitioned the UID-wide 30 s scan window (`MAX_SCANS_IN_WINDOW = 4` < Android's 5-scans/30 s `BtScan.ScanController` limit) into `ScanPriority.BACKGROUND` (`<= 3`) and `ScanPriority.INTERACTIVE` (`<= 4`, `INTERACTIVE_RESERVED_SLOTS = 1`).
   - Added owner-scoped `InteractiveDiscoveryToken` (`beginInteractiveDiscovery()` / `endInteractiveDiscovery(token)`, backed by `MutableSet<Long>` under leaf `quotaLock`, cleared on BT-off/reset) with post-release waiting-subscriber coalesced `BACKGROUND` resumption and `suspendForNewDeviceDiscovery()` ABI alias.
   - Added `SubscribeStatus.THROTTLED`, pre-quota compatible-session coalescing (`collectCoverage(targets)` before `tryAcquireQuotaSlot`), concurrent preemption rollback (`THROTTLED`), exact `+ 1L` / `size == 4` `index 1` / bounded `1,000 ms` fenced yield `nextAvailableSlotDelayMs()`, `recordExternalScanStart()`, and `5s -> 10s -> 20s -> 30s` background platform-rejection backoff on `{2, 5, 6}` without blocking `INTERACTIVE`.
2. **Interactive Discovery Reserved Slot & Probe-Preserving Deferred Launch (`BTSearchForNewDevicesEngine.java`, `900 / 905` LoC)**:
   - Wired `volatile boolean scanning`, `mBluetoothAdapter` null-guard, owner-scoped `mInteractiveToken` (released on early returns and inside `stopAsyncSearch()` `finally` strictly after `scanner.stopScan()`), probe-preserving `launchInteractiveScanAttempt()` + cancellable `mDeferredScanRetryRunnable` (never invoking `resetTrackingState()` on deferred retry so `mBTGatts`/`mInformedDevices` remain intact), and rejection/state cleanup in `mScanCallback.onScanFailed(errorCode)`.
3. **Unconditional Shared Pre-Scan Routing & Polar SDK Connect-Scan Accounting (`PolarSearchPreScanCoordinator.kt` `416 / 450`, `PolarOnlineStreamingBridge.kt` `1,497 / 1,499`, `PolarOfflineGattCoordinator.kt` `1,480 / 1,485`)**:
   - Routed standalone production pre-scans (`scannerProvider == null && hasScanPermission()`) unconditionally through `BleScanCoordinator.subscribe()`, unified `clockMsProvider` onto `BleScanCoordinator.clockMsProvider`, and added `StartResult.THROTTLED` + connect-quota helpers.
   - Suppressed Polar `connectToDevice()` fallback on `THROTTLED` and rejection errors `{2, 5, 6}`, gated `UNAVAILABLE` fallback through `BACKGROUND` quota with abort/yield/throw rollback, recorded confirmed-present post-pre-scan connects strictly on dispatch, and deferred MIA reconnects preserving the backoff ladder.
   - Charged managed `PolarOfflineGattCoordinator.connectWithinTimeout()` attempts against `BACKGROUND` quota with throw/`CancellationException` rollback and event-aware `withTimeoutOrNull(waitMs) { events.receive() }` wakeup (`MyBTLEDevice.java` & `DeviceManager.java` untouched, `0` diff).
4. **SWE.3 Living Documentation**: Updated `docs/architecture/detailed_design/my_btle_device.md` (`v1.0.33`) and `docs/architecture/detailed_design/banal_service.md` (`v1.0.33`).

---

## 2. Verification Results (Tier-1 Targeted Scope & Static Quality)

| Verification Check | Result | Details |
| :--- | :---: | :--- |
| **Targeted Unit & Contract Suites (`14` suites, `--rerun`)** | **PASS (`229/229`)** | `BleScanCoordinatorTest (5/5)`, `BleAddressTypeStoreTest (1/1)`, `BluetoothAdapterStateMonitorTest (2/2)`, `MyBTLEDeviceAddressAndSearchTest (14/14)`, `MyBTLEDeviceLifecycleTest (18/18)`, `BLEReconnectRobustnessTest (19/19)`, `PolarSearchPreScanCoordinatorTest (6/6)`, `PolarOnlineStreamingBridgeTest (86/86)`, `PolarOfflineGattCoordinatorCoexistenceTest (21/21)`, `BTSearchForNewDevicesEngineTest (26/26)`, `DeviceManagerSearchQueueTest (10/10)`, `ArchitectureConformanceContractTest (15/15)`, `DetailedDesignParityContractTest (3/3)`, `InterfaceSignatureDriftContractTest (3/3)` |
| **New `@Tst("TST-CON-074.*")` Coverage** | **PASS (`6/6`)** | Covers `.1` two-tier priority/interactive fence/deferred launch, `.2` Polar connect-scan accounting/rollback/event-aware offline wait, `.3` unconditional shared routing/pre-quota coalescing/rejection backoff, `.4` full non-regression |
| **Static Analysis (`:app:detekt`, `:app:pmdMain`)** | **PASS (`0` new)** | `:app:detekt` `0` issues (`8168 <= 8168`); `:app:pmdMain` `0` new violations (`62 <= 62`, `0` in `BTSearchForNewDevicesEngine.java`) |
| **LoC Budgets (`auto_gate.check_loc_budgets`)** | **PASS (`5/5`)** | `599/600`, `416/450`, `1,497/1,499`, `1,480/1,485`, `900/905` |
| **Build & Submodule Integrity** | **PASS** | `:app:assembleDebug` PASS; `git ls-tree HEAD ANT-Android-SDKs` = `160000` |
| **Live `emulator-5554` Smoke (`agent_emulator.py exec`)** | **PASS** | Cold launch `MainActivityWithNavigation`: `EMULATOR_APP_PID=5783`, `CRASH_LOG_LINES=0`; visually verified via `read_file` |

### Stage 6 Bounce 1/5 Fixes Healed
- **Finding 1 (Double-counted rejection backoff)**: Removed duplicate `recordPlatformScanRejection()` in `PolarSearchPreScanCoordinator.tryAcquirePreScanFailedFallback()`; asserted exact `5_000 ms` initial cooldown on single Polar `onScanFailed(6)`.
- **Finding 2 (Fence leak & stop-before-resume)**: `BleScanCoordinator.suspendForNewDeviceDiscovery()` stops active scan & clears session without inserting an unreleasable token; `BTSearchForNewDevicesEngine` releases `mInteractiveToken` on early returns and in `stopAsyncSearch()` `finally` strictly after `scanner.stopScan()`.
- **Finding 3 (Pre-cache interactive fence)**: `BleScanCoordinator.subscribe()` checks `interactiveDiscoveryTokens.isNotEmpty()` before replaying `recentResults` cache (`THROTTLED`, `0` Polar `connectToDevice()`).
- **Finding 4 (Stale-resume orphan scan)**: `BleScanCoordinator.publishAndLaunchScan()` aborts with quota rollback if `!req.setSession && req.subscriberEntry == null && (subscribers.isEmpty() || activeScan != null)`.
- **Finding 5 (Zero compiler warnings & SWE.3 LoC parity)**: Removed unnecessary `!!` in `BleScanCoordinator.verifyLaunchedScan()` and synchronized exact SWE.3 LoC figures.

### Stage 6 Bounce 2/5 Fixes Healed
- **Finding 1 (Async `startScan()` backoff preservation)**: Removed synchronous `clearPlatformRejectionBackoff()` after `startScan()` in `BleScanCoordinator`, `PolarSearchPreScanCoordinator`, and `BTSearchForNewDevicesEngine`; backoff now clears strictly on confirmed `onScanResult`/`handleScanResult`/`handleCandidate` receipt and decays streak after `> 30,000 ms` quiet window (`lastPlatformRejectionMs`). Verified end-to-end `5s -> 10s -> 20s -> 30s` async `subscribe() -> startScan() -> onScanFailed(6)` escalation, decay, `onScanResult` reset, and interactive cooldown preservation.
- **Finding 2 (Interactive `onScanFailed()` ordering)**: Reordered `BTSearchForNewDevicesEngine.mScanCallback.onScanFailed()` to call `BleScanCoordinator.recordPlatformScanRejection(errorCode)` strictly BEFORE `releaseInteractiveDiscoveryToken()` so waiting background subscribers launch `0` resumed OS scans on rejection.

### Emulator Smoke Verification (`emulator-5554`)

![ATT-10423 Emulator Smoke](img/ATT-10423_emulator_smoke.png)
