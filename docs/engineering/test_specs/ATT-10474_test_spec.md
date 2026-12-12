# Stage 2: Requirement & Test Specification - ATT-10474: Prevent ANT+ Sensor Crash from Non-Looper DB Executor Thread

**Ticket**: `ATT-10474` (`2 SP`, `Bug`, `tier-a`, `severity-critical`) | **Parent Epic**: `ATT-5910` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-12_01_Früh` | **Branch**: `feature/ATT-10474` | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-12

---

## 1. Formal Requirement Specification (`REQ-CON-075`, `[Planned]`)
Added to `docs/requirements/req_tracking_cockpit_part3.md` (`v1.0.227`, `DOC-REQ-TRK-P3`) and linked bidirectionally under `SYSREQ-TRK-001` & `SYSREQ-TRK-002` in `docs/system/sysreq_live_tracking.md` (`v2.0.23`) and `docs/system/system_software_traceability.md` (`v2.0.27`), with master indexes synchronized via `verify_requirement_governance.py --sync-indexes`. **Attributes (`REQ-PRO-077`)**: `Priority: Critical`, `Type: Non-Functional`, `Verification Method: Unit, Integration`, `Target Release: V5.0.0`, `Localization Parity: N/A - 0 string changes`.
* **`REQ-CON-075.1` (Main-Looper Remote Search Dispatch & Off-Main Metadata Warmup)**: Whenever device search management claims the next queued paired remote sensor across discovery auto-pairing, manual pairing, startup paired search, live-IMU replacement, device removal, stranded-device recovery, or search-completion callbacks, it SHALL pre-warm cached database-backed device metadata prior to leaving the background I/O thread and dispatch remote search initiation onto the Android Main Looper without holding the search-queue lock.
* **`REQ-CON-075.2` (Shutdown, Unpair & Stale-Claim Cancellation Guard)**: Before initiating remote sensor search on the Main Looper, device search management SHALL verify that the manager is not shut down and that the claimed device remains the active searching target, cleanly skipping stale dispatches whenever concurrent shutdown, unpairing, or Bluetooth adapter turn-off intervened so zero orphaned ANT+ release handles leak.
* **`REQ-CON-075.3` (Defense-in-Depth Non-Looper Guard for ANT+ Search Initiation)**: Whenever ANT+ device search initiation is invoked from a thread lacking a prepared Android Looper while the platform Main Looper is available, the ANT+ device driver SHALL re-dispatch search initiation onto the Main Looper while honoring shutdown state before and after handoff, preventing handler-creation crashes while preserving inline execution on Looper threads and in headless JVM test environments.
* **`REQ-CON-075.4` (Off-Main SQLite & Architectural Ceiling Preservation)**: Dispatching remote sensor search initiation onto the Main Looper SHALL preserve zero Main-Thread SQLite queries during device startup, pairing, and search (`REQ-SET-147.1`), preserve outside-lock search dispatch (`REQ-CON-070`), maintain unit LoC ceilings (`DeviceManager.java <= 1,708`, `MyANTDevice.java <= 495`) with zero new static-analysis violations, and maintain up-to-date SWE.3 detailed design documentation (`REQ-PRO-114`).

---

## 2. Acceptance Criteria (`Given-When-Then`) & Invariants
* **AC-1 (Discovery & Auto-Pair — `REQ-CON-075.1`, `REQ-CON-075.3`)**: *Given* `DeviceManager` uses its asynchronous `DeviceManager-DB-IO` executor and an ANT+ sensor (e.g., ANT+ Run Pod / Stride SDM) is discovered and auto-paired via `pairingChanged(deviceId, true)`, *When* `searchForNextRemoteDevice()` runs, *Then* DB lookup/insertion and `getName()` warmup run on `DeviceManager-DB-IO`, `startSearching()` / `AntPluginPcc.requestAccess()` runs on the Main Looper, and zero `RuntimeException` occurs.
* **AC-2 (Startup & Paired Search — `REQ-CON-075.1`, `REQ-CON-075.3`)**: *Given* paired ANT+ sensors exist in DB and `startSearchWhenAppStarts()`, `startSearchForPairedDevices()`, or `requeueStrandedNewlyFoundDevices()` triggers, *When* `DeviceManager` populates and starts the search queue, *Then* DB queries run off-Main on `DeviceManager-DB-IO`, `deviceToStart.startSearching()` runs on the Main Looper, and no `Looper.prepare()` crash occurs.
* **AC-3 (Shutdown & Unpair Race Safety — `REQ-CON-075.2`, `REQ-CON-075.3`)**: *Given* a remote device has been claimed in `searchForNextRemoteDevice()` on `DeviceManager-DB-IO` and posted to `mMainExecutor`, *When* `shutDown()` or `removeAndStopRemoteDevice(deviceId)` runs before `mMainExecutor` executes the posted task, *Then* the stale `startSearching()` invocation is skipped cleanly with zero leaked `PccReleaseHandle`.
* **AC-4 (Off-Main SQLite Preserved — `REQ-CON-075.1`, `REQ-CON-075.4`)**: *Given* `REQ-SET-147.1` forbids Main-Thread SQLite reads during device startup/pairing/search, *When* `searchForNextRemoteDevice()` dispatches `startSearching()` to Main, *Then* `getName()` is warmed off-Main before leaving `DeviceManager-DB-IO`, zero Main-Thread SQLite queries occur during `notifyStartSearching()`, and all `BanalServiceOffMainDbTest` checks pass.
* **Invariants**: `mSearchQueue` lock released prior to `deviceToStart.startSearching()` (`TST-CON-071.3`); `MyANTDevice` closes prior `PccReleaseHandle` before `requestAccess()` (`REQ-CON-020.4`) and releases late post-shutdown PCCs (`REQ-CON-073.3`); plain-JVM/Robolectric tests without async executors keep deterministic execution (`coding_standards.md §5.5`); LoC ceilings (`DeviceManager.java <= 1,708`, `MyANTDevice.java <= 495`); `0` `strings.xml` edits.

---

## 3. Bidirectional Traceability Matrix (`REQ-CON-075` <-> `TST-CON-076`) & Localization
| Requirement | Test Spec | Planned Automated Test Suites & `@Tst` Targets |
| :--- | :--- | :--- |
| `REQ-CON-075.1` | `TST-CON-076.1` | `BanalServiceOffMainDbTest#testDeviceManager_searchDispatchRunsDbOnDbExecutorAndStartSearchingOnMainExecutor_tstCon076_1` (`@Tst("TST-CON-076.1")`) |
| `REQ-CON-075.2` | `TST-CON-076.2` | `BanalServiceOffMainDbTest#testDeviceManager_shutdownOrUnpairBeforeMainDrainSkipsStaleStartSearching_tstCon076_2` (`@Tst("TST-CON-076.2")`), `DeviceManagerSearchQueueTest` |
| `REQ-CON-075.3` | `TST-CON-076.3` | `MyANTDeviceMainLooperDispatchTest#testMyAntDevice_offLooperStartSearchingDispatchesToMainLooperAndHonorsShutdown_tstCon076_3` (`@Tst("TST-CON-076.3")`), `ANTDeviceLifecycleTest` |
| `REQ-CON-075.4` | `TST-CON-076.4` | `BanalServiceOffMainDbTest#testDeviceManager_searchForNextRemoteDeviceWarmsNameOffMainWithZeroMainDbReads_tstCon076_4` (`@Tst("TST-CON-076.4")`), `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`, `:app:pmdMain` |

* **9-Language Localization Parity**: `N/A - 0 string changes` (`0` edits to `app/src/main/res/values*/strings*.xml`).
* **Chesterton's Fence Archaeology**: Exempt (net-new `REQ-CON-075` / `TST-CON-076`; zero existing requirements modified or weakened).
