# Stage 2: Requirement & Test Specification - ATT-9814: Bike Radar Sport Inference & Cycling Light Activation

**Ticket**: [ATT-9814](https://atrainingtracker.atlassian.net/browse/ATT-9814) | **Parent Epic**: [ATT-1286](https://atrainingtracker.atlassian.net/browse/ATT-1286) (*Cycling Rearview Radar*)  
**Target Release**: `V5.0.0` | **Active Sprint**: `2026-11-28_01_Früh` (Sprint 489) | **Branch**: `feature/ATT-9814`  
**Requirement Mapping**: `REQ-CON-065` | **Test Spec ID**: `TST-CON-065` | **System Requirements**: `SYSREQ-TRK-007`, `SYSREQ-TRK-001`  
**Author**: AI Agent 1 (Implementer) | **Date**: 2026-11-28

---

## 1. Requirement Specification (`REQ-CON-065`)

### 1.1 Rationale & Attributes
- **Priority**: High | **Type**: Functional | **Verification Method**: Unit
- **System Requirement(s)**: `SYSREQ-TRK-007`, `SYSREQ-TRK-001`
- **Rationale**: Eliminates the async `TrackerService` bind race, `CONFLICT`-to-`UNKNOWN` misclassification, stale `isCyclingSession = false` resume latch, paused/mid-ride sync gaps, `BTLERadarDevice` lock-nesting/duplicate-write hazards, and BLE/ANT+ discovery races (`ATT-9814`, refining `REQ-CON-031.4`, `REQ-CON-034`, `REQ-CON-055.2`, `REQ-CON-056.4`, `REQ-FIL-030.3`).

### 1.2 Functional & Architectural Requirements
1. *Bind-Race-Safe & `CONFLICT`-Aware Cycling Resolution (`REQ-CON-065.1`)*: `RadarLightController.resolveIsCycling(banalService)` SHALL read `banalService?.bSportType` falling back to `BANALService.getActiveBSportType()` when unbound (never `getDefaultSportTypeId()`), and SHALL check `BANALService.getAuthoritativeActiveBSportType()` strictly outside `controllerLock`. It SHALL return `true` for `BSportType.BIKE`, `false` for `BSportType.RUN` or `BSportType.CONFLICT` (including when `getBSportType()` maps `CONFLICT` to `UNKNOWN`), `false` when Tier-1 user-locked to `OTHER`/`UNKNOWN` (`isActiveUserSportLocked()`), and `true` when unlocked, non-`CONFLICT` `UNKNOWN` with `getEffectiveActiveBSportType() == BIKE` or an actively registered/connected Bike Radar.
2. *Session-Open/Paused State Machine, Resume Healing & `BIKE <-> RUN` Sync (`REQ-CON-065.2`)*:
   - `RadarLightController` MUST track `isWorkoutSessionOpen` (set `true` on start/resume, preserved across `onWorkoutPaused()`, cleared only on `onWorkoutStopped()`/`reset()`) alongside `isWorkoutActive` and `appContext` even when `isCycling == false`.
   - `onWorkoutResumed(ctx, isCycling = null)` SHALL query live `BANALService.getActiveBSportType()` and `getAuthoritativeActiveBSportType()` outside `controllerLock`: `BIKE -> true`, `RUN`/`CONFLICT`/user-locked -> `false`, unlocked non-`CONFLICT` `UNKNOWN` -> preserve latched `isCyclingSession`.
   - `onActiveSportTypeChanged(ctx, isCycling, isPaused)` SHALL be a no-op when `!isWorkoutSessionOpen` (protecting idle `READY`); when paused (`isPaused || !isWorkoutActive`), it SHALL update `isCyclingSession` without starting sensors; on `BIKE -> RUN` demotion, it SHALL clear `isCyclingSession` and brake hold while preserving `isWorkoutSessionOpen`/`isWorkoutActive`/`appContext` (for `BIKE -> RUN -> BIKE`), stop `SmartBrakeLightDetector` & `SmartRadarLightEngine`, and dispatch `OFF` unless `MANUAL` (without `disconnectLight()`).
   - `registerRadarDevice()` SHALL read `BANALService` sport outside `controllerLock`, promote `isCyclingSession` when `isWorkoutSessionOpen && liveSport == BIKE && authSport != CONFLICT` (activating sensors/lights only if `isWorkoutActive`), and activate cycling lighting when `isWorkoutActive && isCyclingSession && lightSupported`.
   - `TrackerService` SHALL sync cycling state in `onStartCommand()`, `mBanalConnection.onServiceConnected()`, `onSearchingFinished()`, `mMultisportTransitionReceiver`, `onUserSelectedSportTypeChanged()`, `updateActiveSessionDevices()` (when `mActiveSessionDeviceIds.add(id)` detects a newly connected remote device post-`mSearching == false`), and `sampleAndWriteToDb()`.
3. *Leaf-Lock BLE Registration, Single-Write Deduplication & ANT+ Discovery Readiness (`REQ-CON-065.3`)*:
   - `BTLERadarDevice.completeLightControlRegistration()` and `resetConnectionState()` MUST release `mLightRegistrationLock` (guarded by monotonic `mLightRegistrationEpoch` + disconnect/GATT checks) BEFORE calling `RadarLightController.registerRadarDevice()`/`unregisterRadarDevice()`, snapshotting `preRegisterMode` beforehand so cycling activation from `OFF` never emits a duplicate GATT write while preserving `REQ-CON-055.2` StVZO clamping for pre-existing non-`OFF` modes. `configureServices()` SHALL invoke `notifySensorsChanged()` upon `CONNECTED` for `FilterManager` (`FilterManager.kt:67`).
   - `ANTBikeRadarDevice` SHALL execute `decodeBroadcastData()` before `notifyStopSearching(true)` on the first packet, mark `ANT_PLUS` `CONNECTED` (arming watchdog) on valid non-fault pages (`0x30`, `0x31`, `0x01` `state != 2`, `0x50`–`0x52`), and read `getThreatState(RadarSource.ANT_PLUS)` in `isReceivingData()`.
4. *Lock-Ordering & LoC Invariants (`REQ-CON-065.4`)*: `controllerLock` and `mLightRegistrationLock` MUST remain pure leaf locks ($E(L_A \to L_B) = \emptyset$); `TrackerService.java <= 3,220` LoC; `BTLERadarDevice.java <= 1,500` LoC; `0` string edits (`N/A - 0 string changes`).

### 1.3 Acceptance Criteria (Given-When-Then)
- **AC-1 (Cold Start Async Bind & `CONFLICT` Safety)**: *Given* `BANALService` has `BSportType.BIKE` and `TrackerService.mBanalService == null`, *When* `onStartCommand(START_NORMAL)` runs, *Then* `resolveIsCycling(null) == true` and `SmartRadarLightEngine` starts; *Given* `RUN_SPEED + BIKE_RADAR` (`authoritative == CONFLICT`, `getBSportType() == UNKNOWN`), *Then* `resolveIsCycling(...) == false` and `onWorkoutResumed(ctx)` stays non-cycling.
- **AC-2 (Paused Session & `BIKE -> RUN -> BIKE` Demotion/Promotion)**: *Given* an active cycling workout, *When* `onActiveSportTypeChanged(ctx, false)` runs (`BIKE -> RUN`), *Then* brake hold clears, sensors/engine stop, light commands `OFF` (unless `MANUAL`), and session remains open so a subsequent `onActiveSportTypeChanged(ctx, true)` reactivates cycling; *Given* a paused workout, sport sync updates `isCyclingSession` with zero sensor registration until `onWorkoutResumed()`; *Given* idle `READY`, `onActiveSportTypeChanged()` is a no-op.
- **AC-3 (Post-Discovery BLE/ANT+ Sync & Single GATT Write)**: *Given* `TrackerService.mSearching == false` when a BLE radar finishes `configureServices()`, *Then* `registerRadarDevice()` promotes immediately (outside `mLightRegistrationLock`, emitting strictly 1 GATT write) and `updateActiveSessionDevices()` syncs `TrackerService` within 1 s; ANT+ first packet (`0x30`/`0x50`) sets `isReceivingData() == true` before `notifyStopSearching(true)`.

---

## 2. Test Specification (`TST-CON-065`)

| Test ID | Target Suite (`app/src/test/...`) | Verified Scenarios & Assertions |
| :--- | :--- | :--- |
| `TST-CON-065.1` | `RadarLightControllerTest.kt` | `resolveIsCycling()` matrix (`null` binder + live `BIKE`/`RUN`/`CONFLICT`-swallowed-as-`UNKNOWN`/`OTHER`-locked/radar-registered); `onWorkoutResumed(ctx)` healing stale `isCyclingSession=false` on `BIKE` while preserving `false` on `UNKNOWN`/`RUN`/`CONFLICT`; `isWorkoutSessionOpen` across `READY` no-op, paused promotion (zero sensor leak), `BIKE -> RUN -> BIKE` demotion/re-promotion (incl. `MANUAL` preserve), and `SmartRadarLightEngine` threat escalation. |
| `TST-CON-065.2` | `TrackerServiceRadarCyclingTest.kt` | `onStartCommand(START_NORMAL)` with `mBanalService == null` & live `BANALService == BIKE`; `onServiceConnected()`, `onSearchingFinished()`, `mMultisportTransitionReceiver` (`BIKE <-> RUN`), and post-`mSearching == false` `updateActiveSessionDevices()` newly added radar ID syncing `RadarLightController` (active & paused); Tier-1 `RUN`/`OTHER` & `CONFLICT` stay non-cycling. |
| `TST-CON-065.3` | `BANALServiceSportInferenceTest.kt`, `BTLERadarDeviceTest.kt`, `ANTBikeRadarDeviceTest.kt` | `DeviceManager.getSportType()` / `BANALService` BLE+ANT+ radar -> `BIKE` & `RUN_SPEED + BIKE_RADAR` -> `authoritative == CONFLICT`; `BTLERadarDevice.completeLightControlRegistration()` single GATT write (no duplicate on mid-ride cycling activation), StVZO pre-existing mode clamp, concurrent disconnect epoch abort, and `FilterManager` `SENSORS_CHANGED`; `ANTBikeRadarDevice` decodes `0x30`/`0x50` before `notifyStopSearching(true)`. |
| `TST-CON-065.4` | Tier 1 Targeted Regression (`--rerun`) | Targeted radar, BANAL, `TrackerService`, `ArchitectureConformanceContractTest`, and `DetailedDesignParityContractTest` suites (`100%` pass; `0` string edits -> `TranslationParityTest` N/A). |

## 3. Traceability Matrix

| Test Case | Scope | Method / Class Under Test | Requirement | Status |
| :--- | :--- | :--- | :--- | :--- |
| `TST-CON-065.1` | Unit | `RadarLightController.resolveIsCycling`, `onWorkoutStarted`, `onWorkoutResumed`, `onActiveSportTypeChanged`, `registerRadarDevice` | `REQ-CON-065.1`, `.2`, `.4` | Specified |
| `TST-CON-065.2` | Unit | `TrackerService.onStartCommand`, `onServiceConnected`, `onSearchingFinished`, `mMultisportTransitionReceiver`, `updateActiveSessionDevices` | `REQ-CON-065.1`, `.2`, `.4` | Specified |
| `TST-CON-065.3` | Unit / Robolectric | `DeviceManager.getSportType`, `BANALService`, `BTLERadarDevice.completeLightControlRegistration`, `ANTBikeRadarDevice` | `REQ-CON-065.1`, `.3`, `.4` | Specified |
| `TST-CON-065.4` | Regression (Tier 1) | Targeted radar, BANAL, TrackerService & architecture/DD contract suites | `REQ-CON-065.4`, `REQ-PRO-001` | Specified |
