# Stage 1 Analysis: ATT-9814 - Bike Radar Sport Inference & Cycling Light Activation

**Ticket**: [ATT-9814](https://atrainingtracker.atlassian.net/browse/ATT-9814) | **Parent Epic**: [ATT-1286](https://atrainingtracker.atlassian.net/browse/ATT-1286) (*Cycling Rearview Radar*)  
**Target Release**: `V5.0.0` | **Active Sprint**: `2026-11-28_01_Früh` (Sprint 489) | **Branch**: `feature/ATT-9814`  
**Risk Tier**: `tier-a` (High Risk) | **Author**: AI Agent 1 (Implementer) | **Date**: 2026-11-28

---

## 1. Problem Statement & Motivation
On Pixel 10 (`2026-11-27`, `replay_workout.py`), a connected BLE Bike Radar (`RadarLightController: Registered radar device (lightSupported=true, isStvzo=false, hasHardwareBrake=false)` at `19:51:15.171`) failed to escalate tail-light modes in `Smart Auto` when vehicles approached. Logcat showed:
- `20:01:48.354 D RadarLightController: Non-cycling workout started; skipping radar light and brake detection`
- `20:02:07.058 D RadarLightController: Non-cycling workout resumed; skipping radar light and brake detection`
PO confirmed `BSportType.BIKE` was active on Pixel 10 at workout start, proving both a start-time cycling classification failure and a stale `isCyclingSession = false` latch on resume.

## 2. Root Cause Analysis & Independent Hypothesis Verification
* **Independent Peer Review & Verification (`ATT-3534`)**: Audited `DeviceType.java`, `DeviceManager.java`, `BANALService.java`, `BTLERadarDevice.java`, `ANTBikeRadarDevice.kt`, `TrackerService.java`, `TrainingApplication.java`, `FilterManager.kt`, and `RadarLightController.kt`. `DeviceType.BIKE_RADAR` (`DeviceType.java:60`) ALREADY declares `BSportType.BIKE` and `DeviceManager.getSportType()` (`DeviceManager.java:1059-1073`) ALREADY ORs receiving radar devices into `BSportType.BIKE`. Four interlocking defects caused the observed failure:
  1. **Async `bindService()` Race (`TrackerService.java:1194-1214`)**: On fresh `START_NORMAL`, `mBanalService` is still `null` at line `1203`. Fallback `getSportTypesRepository().getBSportType(getSportTypeId())` hits `getDefaultSportTypeId()` (`1L` = `OTHER` -> `BSportType.UNKNOWN`) instead of live `BANALService.getActiveBSportType() == BSportType.BIKE`. Line `1210` evaluates `UNKNOWN` as `isCycling = false` -> `RadarLightController.onWorkoutStarted(this, false)`. Also note `BANALService.getBSportType()` (`BANALService.java:640-647`) maps `getAuthoritativeBSportType() == CONFLICT` (`RUN_SPEED + BIKE_RADAR`) to `mInferredBSportType` (`UNKNOWN`), so cycling guards MUST also check `BANALService.getAuthoritativeActiveBSportType()`.
  2. **Missing Post-Bind / Post-Search / Paused-Session & Mid-Ride Sync (`TrackerService.java`, `RadarLightController.kt`)**: `onWorkoutStarted(ctx, false)` returns early before storing session-open/active state and `appContext`, while `onWorkoutPaused()` clears `isWorkoutActive = false` without distinguishing paused workouts from idle `READY`. Neither `onServiceConnected()`, `onSearchingFinished()`, `mMultisportTransitionReceiver`, `updateActiveSessionDevices()`, nor late `registerRadarDevice()` promotes an active/paused session to cycling when `BSportType.BIKE` appears.
  3. **Stale `isCyclingSession = false` Latch on Resume (`RadarLightController.kt:741-746`, `TrainingApplication.java:1719, 1853`)**: 1-arg `onWorkoutResumed(this)` (`isCycling = null`) blindly reuses `isCyclingSession = false` without re-evaluating live `BANALService.getActiveBSportType()` / `getAuthoritativeActiveBSportType()`.
  4. **Radar Discovery Timing & Lock Nesting (`MyBTLEDevice.java:667-668`, `BTLERadarDevice.java:391-399, 542-575, 764-772`, `ANTBikeRadarDevice.kt:184-190, 305-324`)**: BLE `notifyStopSearching(true)` fires at `CONNECTED_TO_GATT` before `configureServices()` sets `CONNECTED` (where `TrackerService` latches `mSearching = false` and does NOT listen to `SENSORS_CHANGED`, which only reaches `FilterManager.kt:67`); `BTLERadarDevice.completeLightControlRegistration()` holds `mLightRegistrationLock` across `registerRadarDevice()` (risking cross-lock nesting and duplicate GATT writes); ANT+ calls `notifyStopSearching(true)` before `decodeBroadcastData()` and skips non-target pages `0x01`/`0x50`–`0x52` for initial `CONNECTED`.

## 3. User Scope Grounding (`ATT-1250`)
* **In-Scope**: Fix `TrackerService` start/bind/search/multisport/mid-ride-device cycling sync, fix `RadarLightController` session-open/paused/demotion state machine & `resolveIsCycling()`/`onWorkoutResumed()`/`registerRadarDevice()`, decouple `BTLERadarDevice.mLightRegistrationLock` + deduplicate GATT writes + `FilterManager` `notifySensorsChanged()`, fix `ANTBikeRadarDevice` first-packet ordering, and add regression unit tests.
* **Out-of-Scope**: UI/Compose changes, string edits, `BTLERadarDevice.isReceivingData()` multi-instance/watchdog contract (`ATT-8109`), or `SmartRadarLightEngine` threshold changes.

## 4. Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
Net-new requirement `REQ-CON-065` (refining `REQ-CON-031.4`, `REQ-CON-034`, `REQ-CON-055.2`, `REQ-CON-056.4`, `REQ-FIL-030.3`); no existing requirement text altered. Preserved Chesterton's Fences:
1. **Explicit Tier-1 User Lock & `CONFLICT` Safety (`REQ-FIL-030.3`, `ATT-8891`)**: User-locked `RUN`/`WALK`/`OTHER` and `RUN_SPEED + BIKE_RADAR` (`CONFLICT`) MUST never be overridden to cycling by Bike Radar presence.
2. **Non-Cycling Resume Guard (`RadarLightControllerTest#testRadarLightController_onWorkoutResumed_preservesNonCyclingSessionState`)**: When `BANALService` reports `UNKNOWN` (unlocked, non-`CONFLICT`), `onWorkoutResumed(ctx, null)` MUST preserve `isCyclingSession = false`.
3. **BLE Multi-Instance & Watchdog Isolation (`TST-CON-044.1`, `ATT-8109`) & StVZO Self-Heal (`REQ-CON-055.2`, `ATT-8123`)**: `BTLERadarDevice.isReceivingData()` stays unchanged; StVZO clamping of pre-existing non-`OFF` modes preserved with single GATT write.

## 5. Change-Request Impact Analysis (`SUP.10`, `REQ-PRO-064`, `REQ-PRO-131.4`)
* **Affected Requirements**: Net-new `REQ-CON-065` (`req_tracking_cockpit_part1.md`, zero overlap with `ATT-9815` in `part2`/`part3`), tracing to `SYSREQ-TRK-007` & `SYSREQ-TRK-001`. Zero external RF/HAL changes -> zero `SYS.2`/`SYS.3` edits.
* **Affected Architecture Elements**: `RadarLightController.kt`, `TrackerService.java` (`<= 3,220` LoC), `BTLERadarDevice.java` (`<= 1,500` LoC), `ANTBikeRadarDevice.kt`, plus SWE.3 `tracker_service.md` & `banal_service.md`.
* **Verification Impact & Test Surface**: `TST-CON-065` (`.1`–`.4`) across `RadarLightControllerTest`, `TrackerServiceRadarCyclingTest`, `BANALServiceSportInferenceTest`, `BTLERadarDeviceTest`, and `ANTBikeRadarDeviceTest`.
* **Risk Assessment & Invariants**: Leaf-only `controllerLock` & `mLightRegistrationLock`, `CONFLICT` safety, paused-session non-leakage, `BIKE -> RUN -> BIKE` demotion/promotion symmetry, monolith LoC ceilings.

## 6. Architectural Strategy & High-Level Solution
1. Centralize cycling resolution in `RadarLightController.resolveIsCycling(banalService)` checking `bSportType`, `BANALService.getActiveBSportType()`, `getAuthoritativeActiveBSportType()` (`!= CONFLICT && != RUN`), `isActiveUserSportLocked()`, and connected-radar fallback.
2. Add explicit `isWorkoutSessionOpen` in `RadarLightController` (cleared only on stop/reset) so paused sessions update `isCyclingSession` cleanly without starting sensors or corrupting idle `READY`, and define full `BIKE -> RUN` demotion preserving session state for `BIKE -> RUN -> BIKE`.
3. Route `TrackerService` (`onStartCommand`, `onServiceConnected`, `onSearchingFinished`, `mMultisportTransitionReceiver`, `onUserSelectedSportTypeChanged`, `updateActiveSessionDevices` on newly added remote device, `sampleAndWriteToDb`) through `resolveIsCycling()` + `onActiveSportTypeChanged()` — giving both `< 10 ms` light-capable promotion via `registerRadarDevice()` and `<= 1 s` post-discovery sync in `TrackerService` after `mSearching == false`.
4. Release `BTLERadarDevice.mLightRegistrationLock` (epoch-guarded) BEFORE `registerRadarDevice()`/`unregisterRadarDevice()`, snapshot `preRegisterMode` before registration to prevent duplicate GATT writes, emit `notifySensorsChanged()` for `FilterManager`, and decode ANT+ first packets before `notifyStopSearching(true)`.

## 7. System Invariants & Risk Assessment
* **Core Invariants**: (1) Pure leaf `controllerLock` and `mLightRegistrationLock` ($E(L_A \to L_B) = \emptyset$); (2) Tier-1 `RUN`/`OTHER` lock & `CONFLICT` strictly non-cycling; (3) Idle `READY` & paused workouts never register sensors; (4) `TrackerService.java <= 3,220` LoC & `BTLERadarDevice.java <= 1,500` LoC; (5) Human Decision Gate unchanged.
* **Risk Rating**: **HIGH (`tier-a`)** — Modifies foreground `TrackerService`, `BANALService` sport arbitration consumers, BLE/ANT+ radar drivers, and concurrent tail-light/brake-light safety state machine.
