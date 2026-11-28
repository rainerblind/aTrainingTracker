# Stage 3: Implementation Plan - ATT-9814: Bike Radar Sport Inference & Cycling Light Activation

**Ticket**: [ATT-9814](https://atrainingtracker.atlassian.net/browse/ATT-9814) | **Parent Epic**: [ATT-1286](https://atrainingtracker.atlassian.net/browse/ATT-1286) (*Cycling Rearview Radar*)  
**Target Release**: `V5.0.0` | **Active Sprint**: `2026-11-28_01_Früh` (Sprint 489) | **Branch**: `feature/ATT-9814`  
**Requirement Mapping**: `REQ-CON-065` | **Test Mapping**: `TST-CON-065` | **Author**: AI Agent 1 | **Date**: 2026-11-28

---

## 1. Problem Summary & Traceability
Fixes async `TrackerService` bind race, `CONFLICT`-as-`UNKNOWN` misclassification, stale `isCyclingSession = false` resume latch, paused/mid-ride sync gaps, `BTLERadarDevice` lock nesting + duplicate GATT writes, and BLE/ANT+ search-completion ordering (`REQ-CON-065.1`–`.4`, `TST-CON-065.1`–`.4`, `SYSREQ-TRK-007`, `SYSREQ-TRK-001`).

## 2. System Invariants & Preserved Behavior
1. **Pure Leaf Locks (`REQ-CON-056.4`)**: `RadarLightController.controllerLock` and `BTLERadarDevice.mLightRegistrationLock` are ALWAYS released before invoking `BANALService`, `RadarLightController`, `SmartRadarLightEngine`, `SmartBrakeLightDetector`, `RadarStateRepository`, or `RadarLightDeviceClient`.
2. **Tier-1 User Lock & `CONFLICT` Safety (`REQ-FIL-030.3`)**: Explicit `RUN`/`WALK`/`OTHER` lock AND `BANALService.getAuthoritativeActiveBSportType() == CONFLICT` (`RUN_SPEED + BIKE_RADAR`) strictly return `isCycling = false`.
3. **Idle `READY` & Paused Safety (`REQ-CON-059.1`)**: `isWorkoutSessionOpen` isolates idle `READY` from sport-sync mutations and prevents paused sessions from registering ambient/IMU sensors.
4. **BLE Isolation & StVZO Self-Heal (`TST-CON-044.1`, `REQ-CON-055.2`)**: `BTLERadarDevice.isReceivingData()` untouched; single GATT write deduplicated via `preRegisterMode`.
5. **Monolith LoC Ceilings (`REQ-PRO-129.2`)**: `TrackerService.java <= 3,220` LoC; `BTLERadarDevice.java <= 1,500` LoC; zero `app/src/` edits prior to Gate 3 PASS (`Rule 4.1`).

## 3. Proposed Architectural Changes & Target LoC Budgets
* **Living Detailed Design Impact (`REQ-PRO-114`)**: Update `docs/architecture/detailed_design/tracker_service.md` (radar cycling sync across `onStartCommand`/`onServiceConnected`/`onSearchingFinished`/`mMultisportTransitionReceiver`/`updateActiveSessionDevices`) and `docs/architecture/detailed_design/banal_service.md` (BLE/ANT+ radar readiness & `CONFLICT` traceability).
* **UI Consistency (`docs/design_guidelines.md`)**: No UI changes (`0` Compose / XML / string edits).

| File | Current LoC | Budget / Cap | Action |
| :--- | :---: | :---: | :--- |
| `app/src/main/java/com/atrainingtracker/banalservice/devices/radar/RadarLightController.kt` | `949` | `<= 1,140` (`< 1,500`) | Update |
| `app/src/main/java/com/atrainingtracker/trainingtracker/tracker/TrackerService.java` | `3,213` | `<= 3,220` | Update (net `<= 0` LoC) |
| `app/src/main/java/com/atrainingtracker/banalservice/devices/bluetooth_le/BTLERadarDevice.java` | `1,480` | `<= 1,496` (`<= 1,500`) | Update |
| `app/src/main/java/com/atrainingtracker/banalservice/devices/ant_plus/ANTBikeRadarDevice.kt` | `651` | `<= 685` (`< 1,500`) | Update |
| `app/src/test/java/com/atrainingtracker/trainingtracker/tracker/TrackerServiceRadarCyclingTest.kt` | `0` | `<= 280` | Create |
| `app/src/test/java/com/atrainingtracker/banalservice/devices/radar/RadarLightControllerTest.kt` | `1,208` | `<= 1,480` | Update |
| `app/src/test/java/com/atrainingtracker/banalservice/BANALServiceSportInferenceTest.kt` | `202` | `<= 330` | Update |
| `app/src/test/java/com/atrainingtracker/banalservice/devices/bluetooth_le/BTLERadarDeviceTest.kt` | `2,096` | `<= 2,180` | Update |
| `app/src/test/java/com/atrainingtracker/banalservice/devices/ant_plus/ANTBikeRadarDeviceTest.kt` | `822` | `<= 910` | Update |

## 4. Step-by-Step Implementation Sequence (Stage 4 — Strictly Post-Gate-3 PASS)
1. **Step 1 — `RadarLightController.kt` (`REQ-CON-065.1`, `.2`, `.4`)**:
   - Add `private var isWorkoutSessionOpen: Boolean = false` (set `true` on `onWorkoutStarted`/`onWorkoutResumed`, preserved on `onWorkoutPaused`, cleared strictly on `onWorkoutStopped`/`reset`).
   - Add `@JvmStatic fun resolveIsCycling(banalService: BANALService.BANALServiceComm?): Boolean` (strictly outside `controllerLock`): check `sport = banalService?.bSportType ?: BANALService.getActiveBSportType()`; `BIKE -> true`, `RUN`/`CONFLICT -> false`; check `authSport = BANALService.getAuthoritativeActiveBSportType()` (`CONFLICT`/`RUN -> false`); check `userLocked` (`banalService?.userSelectedBSportType != null || BANALService.isActiveUserSportLocked() -> false`); check `getEffectiveActiveBSportType()` (`BIKE -> true`, `RUN -> false`); else return `hasConnectedRadarDevice()`.
   - In `onWorkoutStarted(ctx, isCycling)`: set `isWorkoutSessionOpen = true`, `isWorkoutActive = true`, `isCyclingSession = isCycling`, `appContext`; return early if `!isCycling`; else call shared `activateCyclingWorkoutOutsideLock(ctx)`.
   - In `onWorkoutResumed(ctx, isCycling)`: outside `controllerLock`, when `isCycling == null` evaluate live `BANALService.getActiveBSportType()` + `getAuthoritativeActiveBSportType()` + `isActiveUserSportLocked()` (`BIKE -> true`, `RUN`/`CONFLICT`/locked -> `false`, unlocked non-`CONFLICT` `UNKNOWN` -> latched `isCyclingSession`); update `isWorkoutSessionOpen = true`, `isWorkoutActive = true`, `isCyclingSession = cycling`.
   - Add `@JvmStatic @JvmOverloads fun onActiveSportTypeChanged(context: Context?, isCycling: Boolean, isPaused: Boolean = false)`: no-op if `!isWorkoutSessionOpen`; update `isCyclingSession`; on `BIKE -> RUN` demotion clear brake hold, preserve `isWorkoutSessionOpen`/`isWorkoutActive`/`appContext`, stop `SmartBrakeLightDetector` & `SmartRadarLightEngine`, and dispatch `OFF` unless `MANUAL` (without `disconnectLight()`); on `!wasCycling && isCycling` activate only if `!(isPaused || !isWorkoutActive)`.
   - In `registerRadarDevice(...)`: read `BANALService.getActiveBSportType()` & `getAuthoritativeActiveBSportType()` outside `controllerLock`; under lock bind device & promote `isCyclingSession = true` if `isWorkoutSessionOpen && !isCyclingSession && liveSport == BIKE && authSport != CONFLICT`; outside lock activate cycling lighting/sensors only if `isWorkoutActive && isCyclingSession && lightSupported` (skipping fixed-mode dispatch if `_currentMode.value != OFF`).
2. **Step 2 — `TrackerService.java` (`REQ-CON-065.1`, `.2`, `.4`, net `<= 0` LoC)**:
   - Replace lines `1203-1214` in `onStartCommand()` with `RadarLightController.onWorkoutStarted(this, RadarLightController.resolveIsCycling(mBanalService));`.
   - Add `syncRadarLightCyclingState(@Nullable BANALServiceComm banal)` calling `RadarLightController.onActiveSportTypeChanged(this, RadarLightController.resolveIsCycling(banal), TrainingApplication.isPaused())`; invoke in `mBanalConnection.onServiceConnected()`, `onSearchingFinished()`, `mMultisportTransitionReceiver`, `onUserSelectedSportTypeChanged()`, and `updateActiveSessionDevices()` when `mActiveSessionDeviceIds.add(deviceDbId)` returns `true` (catching post-`mSearching == false` BLE/ANT+ radar connections on both active & paused 1-Hz ticks).
   - Route `sampleAndWriteToDb()` line `2637` through `RadarLightController.resolveIsCycling(banalService)`.
3. **Step 3 — `BTLERadarDevice.java` & `ANTBikeRadarDevice.kt` (`REQ-CON-065.3`, `.4`)**:
   - `BTLERadarDevice`: add `private long mLightRegistrationEpoch = 0L` under `mLightRegistrationLock`; release `mLightRegistrationLock` BEFORE `RadarLightController.registerRadarDevice()` (in `completeLightControlRegistration`) and `unregisterRadarDevice()` (in `resetConnectionState`), snapshotting `preRegisterMode` before `registerRadarDevice()` so `modeToApply` only dispatches for pre-existing non-`OFF` modes (zero duplicate GATT write; post-register epoch re-check unregisters on concurrent disconnect). Emit `notifySensorsChanged()` in `configureServices()` upon `CONNECTED` for `FilterManager`.
   - `ANTBikeRadarDevice`: call `decodeBroadcastData(payloadCopy)` before `notifyStopSearching(true)`, mark `ANT_PLUS` `CONNECTED` + arm watchdog on valid non-fault metadata pages (`0x01` `state != 2`, `0x50`–`0x52`), and use `getThreatState(RadarSource.ANT_PLUS)` in `isReceivingData()`.
4. **Step 4 — Tests, SWE.3 Docs & Verification (`TST-CON-065.1`–`.4`)**:
   - Create `TrackerServiceRadarCyclingTest.kt` and extend `RadarLightControllerTest.kt`, `BANALServiceSportInferenceTest.kt`, `BTLERadarDeviceTest.kt`, `ANTBikeRadarDeviceTest.kt`.
   - Run targeted `--rerun` unit/contract suites + `ArchitectureConformanceContractTest` + `DetailedDesignParityContractTest` + `emulator-5554` smoke test; update `tracker_service.md`, `banal_service.md`, promote `REQ-CON-065`/`TST-CON-065`, run `auto_gate.py --write-bundle`.

## 5. Verification & Rollback Plan
* **Verification**: Targeted JVM/Robolectric suites (`TST-CON-065.1`–`.4`), `verify_requirement_governance.py`, `tools/auto_gate.py`, and `emulator-5554` verification prior to Stage 6 Cold Review.
* **Rollback**: Isolated on `feature/ATT-9814`; full revert without affecting `sprint/2026-11-28_01_Früh` or `develop`.
