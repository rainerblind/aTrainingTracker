# Stage 5 Walkthrough: ATT-9814 — Bind-Race-Safe Cycling Resolution, Resume/Mid-Ride Radar Light Self-Healing & BLE/ANT+ Sport Readiness

**Ticket**: `ATT-9814` (`tier-a`, 2 SP, Bug, Epic `ATT-1286`)  
**Target Release**: `V5.0.0` (Active/Unreleased)  
**Requirements / Tests**: `REQ-CON-065` (`.1`–`.4`, `[Verified]`) / `TST-CON-065` (`.1`–`.4`, `[Verified]`)  
**Gate 3 Plan Sign-Off**: `ATT-9831` (`GATE_PASSED` / `Erledigt`)  
**Machine Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-9814/`](../test_evidence/tickets/ATT-9814/)

---

## 1. Root Cause & Implemented Changes
- **`RadarLightController.kt` (`1,072 / 1,500` LoC)**:
  - Added `resolveIsCycling(banalService)` reading `banalService?.bSportType` with unbound fallback to `BANALService.getActiveBSportType()` and `BANALService.getAuthoritativeActiveBSportType()` strictly outside `controllerLock`, rejecting `RUN`, `CONFLICT` (even when `getBSportType()` maps `CONFLICT` to `UNKNOWN`), and Tier-1 user-locked `OTHER` (`isActiveUserSportLocked()`), while allowing unlocked non-`CONFLICT` `UNKNOWN` with connected Bike Radar.
  - Added `isWorkoutSessionOpen` (preserved across `onWorkoutPaused()`, cleared only on `onWorkoutStopped()`/`reset()`), `resolveCyclingForResume()`, `activateCyclingWorkout()`, and `onActiveSportTypeChanged(context, isCycling, isPaused)` (idle `READY` no-op; paused sync without starting sensors; `BIKE -> RUN` demotion preserving session/`appContext` for `BIKE -> RUN -> BIKE` and commanding `OFF` unless `MANUAL`).
  - Updated `registerRadarDevice()` to read `BANALService` sport outside `controllerLock` and promote open sessions on `BIKE && !CONFLICT`.
- **`TrackerService.java` (`3,210 / 3,220` LoC, `-3` net LoC)**:
  - Routed `onStartCommand()`, `mBanalConnection.onServiceConnected()`, `onSearchingFinished()`, `mMultisportTransitionReceiver`, `onUserSelectedSportTypeChanged()`, `updateActiveSessionDevices()` (when `mActiveSessionDeviceIds.add(...)` detects a newly connected remote device post-`mSearching == false`), and `sampleAndWriteToDb()` through `RadarLightController.resolveIsCycling()` & `syncRadarLightCyclingState()`.
- **`BTLERadarDevice.java` (`1,497 / 1,500` LoC)**:
  - Added monotonic `mLightRegistrationEpoch` under pure leaf `mLightRegistrationLock`; released `mLightRegistrationLock` BEFORE `RadarLightController.registerRadarDevice()`/`unregisterRadarDevice()` with post-registration re-check distinguishing disconnect/shutdown (unregisters outside lock) from newer connected registration supersession (never unregisters; re-applies authoritative `isStvzo`/`hasHardwareBrake` outside lock so stale fallback cannot overwrite newer StVZO registration — Stage 6 Bounce 1 fix).
  - Snapshotted `preRegisterMode` prior to `registerRadarDevice()` so mid-ride activation from `OFF` enqueues strictly 1 GATT write while preserving `REQ-CON-055.2` StVZO clamping; added `notifySensorsChanged()` on `CONNECTED` in `configureServices()` for `FilterManager`.
- **`ANTBikeRadarDevice.kt` (`672 / 1,500` LoC)**:
  - Decoded first broadcast packet before `notifyStopSearching(true)`, marked `ANT_PLUS` `CONNECTED` on valid non-fault metadata pages (`0x01` `state != 2`, `0x50`–`0x52`), and switched `isReceivingData()` to allocation-free `getThreatState(RadarSource.ANT_PLUS)`.
- **SWE.3 Detailed Design Parity**: Updated `docs/architecture/detailed_design/tracker_service.md` (`v1.0.17`) and `docs/architecture/detailed_design/banal_service.md` (`v1.0.15`). Localization: `N/A - 0 string changes`.

## 2. Verification Summary
- **Tier-1 Targeted Unit & Contract Suites (`--rerun`, `208 / 208` PASS, `0` fail, `0` err, `0` skip, `0` new compiler warnings)**:

| Suite | Scope / Linked Spec | Result |
| :--- | :--- | :---: |
| `RadarLightControllerTest` | `TST-CON-065.1` (`CONFLICT`, bind-race, resume heal, `BIKE <-> RUN`, paused sync) | `43 / 43` PASS |
| `SmartRadarLightEngineTest` | Threat escalation & ambient/solar regression | `10 / 10` PASS |
| `RadarBrakeLightConcurrencyStressTest` | Pure leaf-lock concurrency stress (`REQ-CON-056.4`) | `7 / 7` PASS |
| `BANALServiceSportInferenceTest` | `TST-CON-065.3` (`BIKE_RADAR` -> `BIKE`, Tier-1 lock, `CONFLICT`) | `4 / 4` PASS |
| `BTLERadarDeviceTest` | `TST-CON-065.3` (leaf-lock, single-write dedup, `SENSORS_CHANGED`, concurrent disconnect & StVZO epoch race) | `71 / 71` PASS |
| `ANTBikeRadarDeviceTest` | `TST-CON-065.3` (first-packet decode before search stop, metadata pages) | `22 / 22` PASS |
| `TrackerServiceRadarCyclingTest` | `TST-CON-065.2` (null-binder start, `onServiceConnected`, paused 1-Hz sync, brick) | `4 / 4` PASS |
| `TrackerServiceWorkoutStartTest` + `StateMachineCharacterisationTest` + `ResumeTest` | Existing `TrackerService` lifecycle regression | `31 / 31` PASS |
| `ArchitectureConformanceContractTest` + `DetailedDesignParityContractTest` | SWE.2/SWE.3 conformance & LoC ratchets | `16 / 16` PASS |

- **Emulator Target Smoke (`emulator-5554`, `agent_emulator.py exec --ensure`)**:
  - `:app:installDebug` `BUILD SUCCESSFUL`; cold start of `com.atrainingtracker.debug/.trainingtracker.activities.MainActivityWithNavigation` (`Status: ok`, PID `30571` alive after 5 s, `BANALService` active, `logcat -b crash -d` & `AndroidRuntime:E` empty — `0` crashes/exceptions/ANRs).
- **Requirement Governance**: `python3 tools/verify_requirement_governance.py --base-ref sprint/2026-11-28_01_Früh` exit `0`.
- **Feature Branch Preservation**: Kept intact on `feature/ATT-9814` (NOT merged into `sprint/2026-11-28_01_Früh`; ready for Stage 6 Cold Final Review).
