# Stage 5 Verification & Walkthrough — ATT-10056

**Ticket**: `ATT-10056` (`3 SP`, `Verbesserung`, `tier-a`) | **Epic**: `ATT-5910` | **Target Release**: `V5.0.0`  
**Branch**: `feature/ATT-10056` (rebased onto `sprint/2026-12-04_02_Spät` `e7604e49`) | **Gate 3**: `ATT-10068` (`Erledigt` / `GATE_PASSED`)  
**Traceability**: `REQ-CON-069` (`.1`–`.4`) <-> `TST-CON-069` (`.1`–`.4`) | **Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-10056/`](../test_evidence/tickets/ATT-10056/)

---

## 1. Implementation Summary
* **New `PolarSearchPreScanCoordinator.kt` (`319 / 320` LoC, `banalservice/devices/bluetooth_le/polar/`)**: Implements bounded `BluetoothLeScanner` advertisement pre-scanning (`SCAN_MODE_LOW_LATENCY`, non-empty hardware `ScanFilter`s using pure-JVM MAC regex + `BluetoothConstants.getServiceUUID(DeviceType.HRM)`), sanitized multi-token `findAll` Polar ID matching (`scanRecord?.deviceName` preferred over `BLUETOOTH_CONNECT`-guarded `device?.name`), API 31+ `BLUETOOTH_SCAN` permission guards, monotonic `SystemClock.elapsedRealtime()` process-wide `companion object` 4-in-30s scan quota with exception rollback, atomic `ScanRegistration` publication + stale-`attemptGen` pre-check + post-`startScan` concurrent-cancel leak guard (preserving fast synchronous `onScanResult`/`onScanFailed` via `handledByCallback`), re-entrant prior-scan cleanup, atomic `onScanFailed` clearing, outside-lock `stopScan()` strictly before `onTargetDetected` dispatch, and a consolidated generation-advancing search/handshake watchdog (`++searchAttemptGeneration` on `consumePreScanDetection()` & `extendForConnectingHandshakeIfEligible()`, in-memory `cancelWatchdogOnly()` vs outside-lock `cancelWatchdogAndStopScan()`).
* **Integrated `PolarOnlineStreamingBridge.kt` (`1,473 / 1,475` LoC, down from `1,493`)**: Delegates search watchdog & pre-scan to `PolarSearchPreScanCoordinator`, adds full `isAlreadyConnectedOnSharedApi()` fast-path (`bleEnabled`, all 4 IDs incl. `activeSdkStreamId`, and cold-bridge `PolarOfflineGattCoordinator.getActiveSession(polarId/macAddress)`), enforces `!shouldArm()` null-watchdog release and pre-`acquirePersistentSession` `canConnectNow(expectedWatchdogGen)` + outside-lock post-acquire release on concurrent `shutDown()` in `connectPersistentSession()` (with `gattActionLock`-synchronized `polarApi` detach in `shutDown()`), keeps `resetSessionConnectionState()` lock-DAG-clean (`cancelWatchdogOnly()` inside `gattActionLock` + `stopScan()` strictly outside), and preserves zero-scan `scheduleBackoffReconnect()`.
* **Untouched Monoliths & SWE.2/SWE.3 Sync**: `PolarOfflineGattCoordinator.kt` (`1,497`), `MyBTLEDevice.java` (`1,498`), `DeviceManager.java` (`1,657`), offline controllers, SQLite schemas, and `strings*.xml` (`0` edits) remain untouched. Rebased cleanly onto `sprint/2026-12-04_02_Spät` (`e7604e49`, preserving `ATT-6291` `v1.0.87`) and updated `docs/architecture.md` (`v1.0.88`) and `docs/architecture/detailed_design/my_btle_device.md` (`v1.0.22`).

---

## 2. Verification Results (Tier-1 Targeted Scope + Stage 6 Bounce 1/5 Heal)
* **Stage 6 Bounce 1/5 Heal Re-Run (`02a76b6f`)**: Executed `:app:detekt` (`0` findings, `0` new Kotlin compiler warnings) + targeted verification suites (`122 / 122 PASS`) on `feature/ATT-10056` after healing all 3 Bounce 1/5 findings (BLE scanner leak post-`startScan` guard, pre-`acquirePersistentSession` & post-acquire concurrent-`shutDown()` session release, monotonic `SystemClock.elapsedRealtime()` quota clock + exact LoC doc sync), on top of the initial full `269 / 269` `Polar*Test` sweep.

| Verification Check / Suite | Result | Details |
| :--- | :---: | :--- |
| `PolarSearchPreScanCoordinatorTest` | **4 / 4 PASS** | `TST-CON-069.1`, `TST-CON-069.2`: MAC regex, multi-token sanitized Polar ID, sibling rejection, HRM+MAC filters, permissions, process-wide quota & rollback, re-entrant & `onScanFailed` cleanup, stale-`attemptGen` pre-check, concurrent cancel during `startScan()` post-check `stopScan`, fast synchronous callback, `++searchAttemptGeneration` boundary-race `STALE` rejection |
| `PolarOnlineStreamingBridgeTest` | **74 / 74 PASS** | `TST-CON-069.2`, `TST-CON-069.3` (+ all existing `REQ-CON-045`/`050`/`053`/`054`/`066`/`067`/`REQ-SET-120`/`126`/`129`): exact `3 s`/`5 s` offline timeout (`0` `connectToDevice()`), `stopScan() -> connectToDevice()` ordering + late-detection `15 s` grace, stale/post-shutdown async callback zero-acquire & mid-acquire shutdown session release, cold-bridge `getActiveSession()` fast-path, yield/BT-off/reset/zero-scan reconnect |
| `DeviceManagerSearchQueueTest` | **9 / 9 PASS** | `TST-CON-069.2`: offline Polar timeout advances `DeviceManager.mSearchQueue` immediately to next reachable BLE bike speed sensor |
| `PolarOfflineGattCoordinatorCoexistenceTest` | **15 / 15 PASS** | Shared persistent session arbitration & offline PFTP yield coexistence |
| Remaining 17 `Polar*Test` Suites (Initial Sweep) | **149 / 149 PASS** | `PolarVeritySenseOfflineControllerTest` (33), `PolarH10OfflineControllerTest` (29), `PolarPmdStreamCoordinatorTest` (16), `PolarRawTelemetryRecorderTest` (15), `PolarOfflineCapabilityStoreTest` (9), `PolarHrStreamHealthMonitorTest` (7), `PolarRawTelemetryReaderTest` (7), `PolarRawTelemetryPrunerTest` (6), `PolarH10RunningDynamicsEstimatorTest` (5), `PolarLiveRunningCadenceEstimatorTest` (5), `PolarOfflineHrTimestampAlignerTest` (4), `PolarPpiStreamProcessorTest` (4), `PolarBatteryRefreshHelperTest` (3), `PolarRetrySyncCoordinatorTest` (3), `PolarSessionBatteryCacheTest` (2), `PolarDualImuBoundedHeapStressTest` (1) |
| Governance & Architecture Contracts | **20 / 20 PASS** | `ArchitectureConformanceContractTest` (14), `InterfaceSignatureDriftContractTest` (3), `DetailedDesignParityContractTest` (3) |
| **Bounce 1/5 Targeted Re-Run Total** | **122 / 122 PASS** | `0` failures, `0` skipped; `:app:detekt` **0 findings**; combined `271 / 271` across all 23 Polar/Queue/Contract suites |

---

## 3. Live Emulator Smoke Verification (`emulator-5554` — `Rule 7.6` / `Rule 8.5`)
* Deployed `:app:assembleDebug` built from `feature/ATT-10056` (`09889ec0`) onto `emulator-5554` (`Pixel_8_Android_15`) inside `python3 tools/agent_emulator.py exec --ensure`.
* Cold launch of `com.atrainingtracker.debug/.activities.MainActivityWithNavigation`: `Status: ok`, `LaunchState: COLD`, `APP_PID=21807`, `CRASHES=NONE` (`logcat -b crash -d` clean).
* Screenshot visually inspected via `read_file`: ![ATT-10056 Emulator Smoke](img/ATT-10056_emulator_smoke.png) — Start cockpit tab, sensor status bar, `+ Pair Sensor`, `Start Tracking`, sport selector, and `Select Route` render cleanly with zero crashes or visual artifacts.
* Physical Polar H10 / Verity Sense RF verification deferred to PO Ceremony 2 / physical Pixel 10 review per `Rule 7.6`.

---

## 4. Acceptance Criteria & Governance Sign-Off
* **AC1 (Respect User Search Timeout)**: Met — offline Polar sensors complete pre-scan at exact `searchTimeoutMsProvider()` (`3 s`/`5 s`, `0` `connectToDevice()`/`disconnectFromDevice()`, stray `deviceConnecting()` ignored).
* **AC2 (No 15 s Queue Stall)**: Met — `DeviceManager.mSearchQueue` advances immediately to subsequent ANT+/BLE sensors at user-configured timeout.
* **AC3 (Reliable Confirmed-Present Handshake & Shared Session Fast-Path)**: Met — advertising sensors execute `stopScan()` strictly before `connectToDevice()` with generation-safe single-shot `15 s` grace; already-connected sessions bypass pre-scan and sync immediately.
* **Living Docs & Governance**: `REQ-CON-069` & `TST-CON-069` promoted to `[Verified]` (`req_tracking_cockpit_part3.md` `v1.0.173`, `tst_tracking_cockpit_part2.md` `v1.0.187`); `verify_requirement_governance.py --sync-indexes` & full validation exit `0`.
