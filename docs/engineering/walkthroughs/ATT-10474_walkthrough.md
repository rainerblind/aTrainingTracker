# Verification Walkthrough: ATT-10474

**Ticket**: `ATT-10474` (`tier-a`, `2 SP`, `Bug`, `severity-critical`, Epic `ATT-5910`) | **Target Release**: `V5.0.0` (Fix Version remains `None` until Joint Review/release)  
**Branch**: `feature/ATT-10474` (rebased cleanly on `sprint/2026-12-12_02_Spät` @ `8de92580`) | **Gate 3**: `ATT-10475` (`Erledigt` / `PASS`)  
**Requirements / Tests**: `REQ-CON-075` (`.1`–`.4`, `[Verified]`) / `TST-CON-076` (`.1`–`.4`, `[Verified]`)  
**Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-10474/`](../test_evidence/tickets/ATT-10474/)

---

## 1. Root Cause & Implemented Changes
`ATT-10115` (`f4fb4f32`) moved synchronous `DeviceManager` SQLite I/O onto a plain non-Looper worker (`DeviceManager-DB-IO`), leaving `searchForNextRemoteDevice()` invoking `deviceToStart.startSearching()` directly off-Looper. Inside `antpluginlib_3-9-0`, `AntPluginPcc.requestAccess(...)` constructs `RequestAccessResultHandler` via the no-arg `Handler()` constructor, throwing a fatal `RuntimeException: Can't create handler inside thread ... that has not called Looper.prepare()` for all `MyANTDevice` subclasses.

- **[`DeviceManager.java`](../../../app/src/main/java/com/atrainingtracker/banalservice/devices/DeviceManager.java)** (`1,688 / 1,708` LoC): In `searchForNextRemoteDevice()`, kept the atomic `cMyRemoteDeviceCurrentlySearchingFor = next` claim inside `synchronized (mSearchQueue)`. Immediately outside the lock, warmed `deviceToStart.getName()` off-Main (`REQ-SET-147.1`) and dispatched `deviceToStart.startSearching()` onto `mMainExecutor` via `runOnMainExecutor(...)` with a short `synchronized (mSearchQueue)` re-check (`if (mIsShutDown || cMyRemoteDeviceCurrentlySearchingFor != deviceToStart) return;`) released strictly before invoking `startSearching()` (`REQ-CON-070`, `REQ-CON-075.1`–`.2`).
- **[`MyANTDevice.java`](../../../app/src/main/java/com/atrainingtracker/banalservice/devices/ant_plus/MyANTDevice.java)** (`494 / 495` LoC): Added defense-in-depth `resolveMainLooperIfOffLooper()` in `startSearching()` so any off-Looper invocation when `Looper.getMainLooper() != null` re-posts `() -> { if (!mIsShutDown) startSearching(); }` onto the Main Looper while preserving inline execution on Looper threads and plain-JVM tests (`REQ-CON-075.3`, `REQ-CON-020.4`).
- **Tests**: Added `@Tst("TST-CON-076.1")`, `@Tst("TST-CON-076.2")`, and `@Tst("TST-CON-076.4")` in [`BanalServiceOffMainDbTest.kt`](../../../app/src/test/java/com/atrainingtracker/banalservice/BanalServiceOffMainDbTest.kt) and Robolectric `@Tst("TST-CON-076.3")` in [`MyANTDeviceMainLooperDispatchTest.kt`](../../../app/src/test/java/com/atrainingtracker/banalservice/devices/ant_plus/MyANTDeviceMainLooperDispatchTest.kt).
- **SWE.3 / Living Docs**: Synced [`banal_service.md`](../../architecture/detailed_design/banal_service.md) (`v1.0.36`, including `notifyStartSearching` parity), promoted `REQ-CON-075` (`v1.0.228`) & `TST-CON-076` (`v1.0.253`) to `[Verified]`, and synced `sysreq_live_tracking.md` (`v2.0.24`), `system_software_traceability.md` (`v2.0.28`), and master indexes (`docs/requirements.md`, `docs/tests.md`). Localization parity: `N/A - 0 string changes`.

---

## 2. Verification Matrix (Tier-1 Targeted & Contract Suites)
Executed via `parallel_sprint_lock.py -- ./gradlew :app:testDebugUnitTest --rerun --tests ... :app:pmdMain` on `feature/ATT-10474` (explicit targeted scope; zero `--rerun-tasks`):

| Suite / Check | Scope / Traceability | Result | Time |
| :--- | :--- | :---: | :---: |
| `BanalServiceOffMainDbTest` | `TST-CON-076.1`, `.2`, `.4` + `REQ-SET-147.1` off-Main DB | `10 / 10` PASS | `25.068 s` |
| `MyANTDeviceMainLooperDispatchTest` | `TST-CON-076.3` Robolectric off-Looper -> Main Looper + shutdown | `1 / 1` PASS | `0.765 s` |
| `DeviceManager*Test` (5 suites) | `SearchQueue (11)`, `Discovery (9)`, `Teardown (8)`, `Quota (4)`, `LocationInit (3)` | `35 / 35` PASS | `77.659 s` |
| `ANTDeviceLifecycleTest`, `ANTBikeSpeedAndCadenceDeviceTest` | Plain-JVM inline ANT+ lifecycle & dual-channel parity (`REQ-CON-020.4`, `.073.3`) | `13 / 13` PASS | `8.878 s` |
| Contract Suites (3 suites) | `ArchitectureConformance (15)`, `DetailedDesignParity (3)`, `SystemLiveTracking (5)` | `23 / 23` PASS | `6.424 s` |
| Static Analysis & Governance | `:app:pmdMain`, `check_static_analysis_baselines.py --require-pmd`, `verify_requirement_governance.py`, `auto_gate.py --tier tier-a` | PASS | `0` new issues (`pmd 60 <= 62`) |

**Total Tier-1 Targeted & Contract Android Unit Tests**: **`82 / 82` PASS** (`0` failures, `0` errors, `0` skipped; `118.794 s` combined JUnit time).

---

## 3. Acceptance Criteria Verification & Hardware Scope
- **AC-1 (Discovery & Auto-Pair — `TST-CON-076.1`, `.3`)**: Verified `pairingChanged(deviceId, true)` runs DB work on `dbExec` (`0` `startSearching()` calls) and invokes `startSearching()` on `mainExec` outside `mSearchQueue`; Robolectric confirms `MyANTDevice.startSearching()` off-Looper re-posts to Main Looper before `requestAccess()`.
- **AC-2 (Startup & Paired Search — `TST-CON-076.1`, `.3`)**: Verified `startSearchForPairedDevices()` and `requeueStrandedNewlyFoundDevices()` perform DB work on `dbExec` and dispatch `startSearching()` on `mainExec` with zero `Looper.prepare()` crashes.
- **AC-3 (Shutdown & Unpair Race Safety — `TST-CON-076.2`, `.3`)**: Verified `shutDown()` and `removeAndStopRemoteDevice(deviceId)` before `mainExec` drains skip stale `startSearching()` (`0` leaked `PccReleaseHandle`), while valid next queued devices still start cleanly.
- **AC-4 (Off-Main SQLite Preserved — `TST-CON-076.4`)**: Verified `deviceToStart.getName()` warms `mCachedDeviceName` on `dbExec`, causing `0` `getDeviceName` queries during `mainExec` `notifyStartSearching()`.
- **On-Device / Hardware Note**: Pure non-UI service/driver threading fix (`0` UI/layout/string edits). Physical ANT+ Run Pod pairing verification is deferred to PO physical device testing (`Pixel 10`, Rule 7.6); Stage 6 Cold Review independently validates runtime smoke on `emulator-5554`.
