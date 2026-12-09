# Stage 5 Walkthrough: `ATT-10111` — CyclingPowerMetrics Reset, ANTBikeRadar Registration & Shutdown, Android 8–11 BLE Gate & Scheduler Hardening

**Ticket**: `ATT-10111` (`3 SP`, `tier-a`, `severity-critical`, Bug) | **Target Release**: `V5.0.0` | **Branch**: `feature/ATT-10111` | **Requirements**: `REQ-STB-051` `[Verified]` | **Tests**: `TST-STB-051` `[Verified]`
**Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-10111/`](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/docs/engineering/test_evidence/tickets/ATT-10111/evidence_summary.json)

## 1. Summary of Verified Changes
1. **`CyclingPowerMetricsDevice` Cross-Workout Reset (`REQ-STB-051.1`, `G-14`)**:
   - Overrode `protected synchronized void onAccumulatorsReset()` calling `super.onAccumulatorsReset(); resetSession();` (`CyclingPowerMetricsDevice.java`, `982 / <= 990` LoC), clearing Workout #1 `NP`/`IF`/`TSS`/`Work kJ`/`W'bal`/MMP/pause/Live HR Drift & in-ride calibration state and all 15 `MySensor`s to `null` (preserving Rule 51/52 zero-phantom `W'bal`) upon `RESET_ACCUMULATORS_INTENT`.
2. **`ANTBikeRadarDevice` 6-Sensor Registration & Shutdown Channel Safety (`REQ-STB-051.2`, `G-15` / `G-08`)**:
   - Added idempotent `ensureSensorsRegistered()` (`setLastActive(); registerSensors()`) before 1-Hz `newValue()` writes in `publishTargets()` and in `ensureAntConnectedOnMetadataPage()`; called `unregisterSensors()` in `onWatchdogTimeout()` post-`resetSensorsToClear()` so reconnect cleanly re-registers and re-activates all 6 scalar `RADAR_*` sensors without 8-Hz broadcast spam (`ANTBikeRadarDevice.kt`, `702 / <= 715` LoC).
   - Annotated `@Volatile internal var isShutDown`, guarded `onServiceConnected` and `onChannelAcquired` on `isShutDown`, and extracted `closeAndReleaseChannel()` running `close()` in `try` and `release()` in `finally` so `release()` always executes and post-shutdown callbacks leak zero channels or `ANTBikeLightDevice` instances.
3. **Android 8–11 (API 26–30) BLE `BLUETOOTH_CONNECT` Gate (`REQ-STB-051.3`, `G-16`)**:
   - Added `BANALService.hasBluetoothConnectPermission(Context[, int])` (fail-closed on `null` context, `true` for `sdkInt < Build.VERSION_CODES.S`, `ContextCompat.checkSelfPermission(..., BLUETOOTH_CONNECT)` for `sdkInt >= 31`) and `isProtocolSupported(Context, Protocol[, int])` (`BANALService.java`, `1,228 / <= 1,235` LoC).
   - Delegated all 6 `MyBTLEDevice.java` sites (`triggerGattConnect`, `onScanResult`, `onConnectionStateChange`, `closeGattSafely`, `processNextGattOperation`, `readNextCharacteristic`) through `hasBluetoothConnectPermission()` + injectable `getBuildVersionSdkInt()`, removing unused `ActivityCompat` import and reducing `MyBTLEDevice.java` from `1,498` to **`1,493 / 1,500` LoC**.
4. **Periodic `ScheduledExecutorService` Hardening (`REQ-STB-051.4`, `G-09`)**:
   - Wrapped periodic ticks in `CyclingPowerMetricsDevice` (`"CyclingPowerMetrics-1Hz"`), `VerticalSpeedAndSlopeDevice` (`"VerticalSpeedAndSlope-1Hz"`, `576 / <= 585` LoC + `mScheduler.shutdownNow()`), `HRVMetricsDevice` (`"HRVMetrics-5s"`, `181 / <= 185` LoC), and `PerDeviceHrvController` (`"PerDeviceHrv-$deviceId"`, `351 / <= 355` LoC) with named daemon threads, top-level `Exception` containment, and `InterruptedException` flag restoration.
5. **SWE.3 Living Detailed Design Sync (`REQ-PRO-114`)**:
   - Updated `docs/architecture/detailed_design/banal_service.md` (v`1.0.28`) and `docs/architecture/detailed_design/my_btle_device.md` (v`1.0.27`).

## 2. Verification & Clean-Room Regression Scope (`Rule 7.5`)
- **Tier 1 Targeted & Contract Suites (`--verify-warm`, `--rerun`, ZERO `Thread.sleep`)**: **`188/188 PASS`** across `17` suites (`0` fail, `0` err, `0` skip):
  - `CyclingPowerMetricsDeviceTest` (`27/27`, `@Tst("TST-STB-051.1")`), `CyclingPowerMetricsDeviceMmpTest` (`4/4`), `CyclingPowerMetricsDeviceLiveHrDriftTest` (`13/13`)
  - `ANTBikeRadarDeviceTest` (`24/24`, `@Tst("TST-STB-051.2")`)
  - `BANALServiceLifecycleTest` (`6/6`, `@Tst("TST-STB-051.3")`), `MyBTLEDeviceLifecycleTest` (`17/17`, `@Tst("TST-STB-051.3")`), `MyBTLEDeviceAddressAndSearchTest` (`11/11`), `MyBTLEDeviceQueueTest` (`9/9`)
  - `ScheduledMetricsDeviceHardeningTest` (`1/1`, `@Tst("TST-STB-051.4")`), `VerticalSpeedAndSlopeDeviceTest` (`24/24`), `HRVMetricsDeviceTest` (`16/16`), `PerDeviceHrvControllerTest` (`8/8`)
  - `Api26To30PermissionBoundaryMatrixTest` (`3/3`), `ArchitectureConformanceContractTest` (`14/14`), `DetailedDesignParityContractTest` (`3/3`), `InterfaceSignatureDriftContractTest` (`3/3`), `SystemLiveTrackingRequirementsContractTest` (`5/5`)
- **Static Analysis & Governance**: `:app:detekt` (`0` issues), `:app:pmdMain` (`0` new violations on modified Java files), `verify_requirement_governance.py` (`exit 0`), `auto_gate.py --ticket ATT-10111 --tier tier-a --write-bundle --advance-jira` (`PASS`).
- **On-Device Policy (`Rule 7.6`)**: Pure `banalservice/` driver/permission/scheduler logic (`0` UI/Compose/resource/DB edits); verified via JVM/Robolectric unit & contract suites + `auto_gate.py`.
- **Feature Branch Integrity (`REQ-PRO-125`)**: All commits remain intact on `feature/ATT-10111` (not merged onto `sprint/2026-12-09_02_Spät`) for independent Stage 6 Cold Review.
