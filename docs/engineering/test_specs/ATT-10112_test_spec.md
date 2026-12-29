# Stage 2: Requirement & Test Specification — ATT-10112

**Ticket**: `ATT-10112` (`5 SP`, `Bug`, `tier-a`, `severity-major`) | **Epic**: `ATT-235` | **Target Release**: `V5.0.0`  
**Branch**: `feature/ATT-10112` | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-11  
**Living Docs Synced**: `docs/requirements/req_tracking_cockpit_part3.md` (`v1.0.214`), `docs/tests/tst_tracking_cockpit_part2.md` (`v1.0.237`), `docs/system/sysreq_live_tracking.md` (`v2.0.14`), `docs/system/system_software_traceability.md` (`v2.0.14`), `docs/requirements.md`, `docs/tests.md`

---

## 1. Requirement Summary (`REQ-CON-072`, `[Planned]`)
* **Attributes**: `Priority`: Critical | `Type`: Functional | `Verification Method`: Unit, Integration | `System Requirement(s)`: `SYSREQ-TRK-001`, `SYSREQ-TRK-002`, `SYSREQ-TRK-007` | `Localization Parity`: `N/A - 0 string changes`.
* **`REQ-CON-072.1` (BLE GATT Shutdown Drain, Safe Close & Permission Guard)**: Drain and close every active and queued superseded `BluetoothGatt` handle on `MyBTLEDevice.shutDown()` before invoking all registered `shutDown(Runnable)` callbacks; execute `gatt.close()` in guaranteed `finally` with exception containment even if `disconnect()` throws or `BLUETOOTH_CONNECT` is revoked (while keeping `disconnect()` gated on `hasBluetoothConnectPermission()`); guard `onServicesDiscovered()` `setCharacteristicNotification()` against `SecurityException`.
* **`REQ-CON-072.2` (Stale BLE Callback Isolation, Multi-Stage HR Staleness & Discovery Hardening)**: Reject and close late `STATE_CONNECTED` when `mBluetoothGatt == null`; ignore superseded `gatt != mBluetoothGatt` `onCharacteristicRead`/`onDescriptorWrite`/`onCharacteristicWrite`/`onMtuChanged` without calling `onGattOperationCompleted()`; reschedule `BTLEHeartRateDevice` staleness checks via `nextCheckDelayMs()` and honor `shouldTriggerRecovery`; ensure `BTSearchForNewDevicesEngine.stopAsyncSearch()` clears `volatile scanning` and calls `resetTrackingState()` even without `BLUETOOTH_SCAN` or with null `mBluetoothAdapter`, clones `characteristic.getValue()` synchronously in `onCharacteristicRead`, and accepts `UUID_SERVICE_GARMIN_MEMBER` symmetrically for `BIKE_RADAR`.
* **`REQ-CON-072.3` (ANT+ Single-Broadcast `DEAD` & Synchronized PCC Shutdown)**: Make `MyRemoteDevice.notifyStopSearching(boolean)` idempotent (preserving `hasConnectedInSession()` on `success == true`), remove duplicate `DEAD` call in `MyANTDevice`, and guard `pccReleaseHandle`/`mCommonPcc`/`mLegacyCommonPcc` with `mIsShutDown` + `mPccLock`.
* **`REQ-CON-072.4` (`DeviceManager` Shutdown, Location Sync, Queue Lock & Instance Isolation)**: Gate creation/pairing/discovery/search entry points on `!mIsShutDown`, synchronize location-device mutations with `shutDown()`, hold `mSearchQueue` across paired-search queue/tries composition with deduplication while executing `startSearching()`/`shutDown()` outside locks, make `cMyRemoteDeviceCurrentlySearchingFor` and `isSearchingForARemoteDevice()` instance-scoped (`BANALService.isSearching()` delegating to `cDeviceManager`), and remove dead `mLiveImuHandoffGenerations`.
* **`REQ-CON-072.5` (`RadarLightController` Active Isolation & Coroutine Cancellation)**: Preserve live radar light & `SmartBrakeLightDetector` state on non-active `unregisterRadarDevice()` (`REQ-CON-061.1`), and rethrow `CancellationException` in `hydrateFromPreferencesAsync()`.

---

## 2. Chesterton's Fence Audit (`REQ-PRO-022`)
* **Original Requirement ID & Target**: `REQ-STB-051.3` (`MyBTLEDevice.closeGattSafely` API 31+ `BLUETOOTH_CONNECT` gate) and `MyBTLEDeviceLifecycleTest` TC-6 (`testOnConnectionStateChange_connected_guardsDiscoverServicesWhenGattNull`).
* **Historical Origin & Commit Trace**: `ATT-10111` (`2f53441f`) added `BANALService.hasBluetoothConnectPermission(context, sdkInt)` to unblock Android 8–11 BLE while guarding API 31+ GATT calls.
* **Root Reason for Existing Formulation**: Blocked `SecurityException` on API 31+ when `BLUETOOTH_CONNECT` is absent; TC-6 guarded against NPE on null `mBluetoothGatt`.
* **Preservation of Core Invariants**: API 26–30 BLE and API 31+ permission enforcement on `connectGatt`/`discoverServices`/`configureServices`/`readCharacteristic`/`disconnect` remain intact; `gatt.close()` executes in `finally` with `SecurityException`/`RuntimeException` containment to stop native `client_if` exhaustion, and null-GATT `STATE_CONNECTED` closes stale `gatt` cleanly without wedging `CONNECTED_TO_GATT`.

---

## 3. Bidirectional Traceability Matrix (`REQ-CON-072` $\leftrightarrow$ `TST-CON-073`)
| Requirement | Test ID | Target Test Class & Planned `@Tst` Method | Key Assertion |
| :--- | :---: | :--- | :--- |
| `REQ-CON-072.1` | `TST-CON-073.1` | `MyBTLEDeviceLifecycleTest#queuedGattClosesDrainOnShutDown_tryFinallyCloseAndMultiCallbackOrdering_tstCon073_1` | Queued + active GATTs close once before `cb1`/`cb2` (re-entrant `shutDown` preserves teardown runnable); `try/finally` close on throwing `disconnect()` & revoked API 31 perm |
| `REQ-CON-072.2` | `TST-CON-073.2` | `MyBTLEDeviceLifecycleTest#nullGattStateConnected_closesStaleGattWithoutWedgingAndGuardedServicesNotification_tstCon073_2` | Null-GATT `STATE_CONNECTED` rejects & closes stale GATT before `stopScanAssistance()` (preserving `pauseInsideStopScan`); `onServicesDiscovered` catches `SecurityException` |
| `REQ-CON-072.2` | `TST-CON-073.2` | `MyBTLEDeviceQueueTest#staleGattCallbacks_doNotAdvanceActiveQueueOrMutateState_tstCon073_2` | Stale `gatt1` read/write/desc/MTU callbacks never clear `mGattOperationPending` or start `gatt2` op #2 |
| `REQ-CON-072.2` | `TST-CON-073.2` | `BTLEHeartRateDeviceTest#stalenessTimer_reschedulesMultiStageChecksAndTriggersRecovery_tstCon073_2` | Multi-stage rescheduling (`10 s -> 15 s -> cooldown`) via injectable clock, `thisTask` identity check & `!isGattPaused()`-gated `reenableHrCccdNotifications()` |
| `REQ-CON-072.2` | `TST-CON-073.2` | `BTSearchForNewDevicesEngineTest#stopWithoutScanPermissionNullAdapterClonedReadAndRadarGarminMemberParity_tstCon073_2` | `stopAsyncSearch()` clears `volatile scanning` & closes probes w/o perm/adapter; sync byte clone; Garmin Member radar parity |
| `REQ-CON-072.3` | `TST-CON-073.3` | `ANTDeviceLifecycleTest#deadStateDuringSearch_emitsSingleStoppedBroadcastAndGuardsPostShutdownPcc_tstCon073_3` | `DEAD` during search emits strictly `1` `SEARCHING_STOPPED_FOR_ONE`; late post-shutdown PCC released without subscribe |
| `REQ-CON-072.4` | `TST-CON-073.4` | `DeviceManagerTeardownTest#lateCallbacksAfterShutDown_instantiateZeroDevicesAndSynchronizeLocationTeardown_tstCon073_4` | Late post-shutdown pairing/discovery/search callbacks create `0` devices & `0` searches; location teardown synchronized |
| `REQ-CON-072.4` | `TST-CON-073.4` | `DeviceManagerSearchQueueTest#pairedSearchQueueLockingDeduplicationPostLockShutdownAndInstanceIsolation_tstCon073_4` | Deduped queue/tries under `mSearchQueue`; post-lock `shutDown()`; 2 `DeviceManager` instances isolated; dead field removed |
| `REQ-CON-072.5` | `TST-CON-073.5` | `RadarLightControllerTest#nonActiveUnregisterPreservesLiveLightAndHydrateAsyncRethrowsCancellation_tstCon073_5` | Non-active unregister preserves live radar light/brake; cancelled `hydrateFromPreferencesAsync` rethrows `CancellationException` |

---

## 4. Localization & Non-Regression Notes
* **9-Language Localization Parity**: `N/A - 0 UI strings modified` across `values*/strings*.xml`.
* **Existing Tests Updated in Stage 4**: `MyBTLEDeviceLifecycleTest` (TC-6 `L344` + `TST-STB-051.3` `L920`), `DeviceSearchPeriodicRetryCoordinatorTest` (`L197-283` post-lock give-up contract), and 4 static `DeviceManager.cMyRemoteDeviceCurrentlySearchingFor`/`isSearchingForARemoteDevice()` test call sites (`DeviceManagerDiscoveryTest`, `DeviceManagerSearchQueueTest`, `DeviceManagerQuotaClampingTest:132-135`, `BANALServiceLifecycleTest`).
