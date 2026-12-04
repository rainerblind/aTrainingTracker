# Stage 1: Problem Domain & Root Cause Analysis - ATT-10034: Fix iTPMS Wheel Circumference Calibration Failing to Lock on Real Rides

**Ticket**: `ATT-10034` (`5 SP`, `Bug`, `severity-major`, `tier-a`) | **Parent Epic**: `ATT-166` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-03_03_Nacht` | **Branch**: `feature/ATT-10034` (base `181dc832`) | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-03

---

## 1. Problem Domain, Root Cause Analysis & Live Codebase Audit
Forensic audit of live `sprint/2026-12-03_03_Nacht` independently confirmed all 6 root causes explaining why `WheelCircumferenceHistory` had `0` `GNSS_AUTO` rows and `Devices.db.baselineCircumference == 0.0` across 6 real Pixel 10 rides (`8450`–`8463`, `Endurance` bike #13, dual BLE CYCPLUS wheel sensors #31/#30, `ATT Fused` #26 active):
1. **RC-1 — Async 1-Hz Polling & Anchor-Drop Bug (`IndirectTpmsEstimator.kt:168-225`, `BANALServiceRepository.kt:623-736`)**:
   * `BANALServiceRepository.startObservingBANALService()` polls `binder` via `delay(1000)` using wall-clock `System.currentTimeMillis()`, reading unsynchronized ~1-Hz `Location` and BLE/ANT+ `DISTANCE_m`.
   * `IndirectTpmsEstimator.processTelemetry()` unconditionally overwrites `prevLat/prevLon/prevWheelDistanceMeters` (lines 194–197) even when `wheelDistDelta == 0.0` (late BLE packet) or `dist3d == 0.0` (slipped GNSS fix), pairing 1 s of one stream against 2 s of the other (`-50% / +100%` spikes) and blowing up 250 m block variance far past `ATT-9989`'s `0.20%` 95% Student-t CI lock gate.
   * Fixed `MAX_GNSS_ACCURACY_METERS = 6.0` rejects `37–38%` of ticks (Pixel 10 median `5.61 m`), and raw 1-Hz GPS bearing difference `< 3.0 deg/s` rejects `28%` of straight ticks due to heading jitter even when `WORLD_YAW_RATE_radps` is available.
2. **RC-2 — Circular `ATT_FUSED` Feedback & Accuracy Inflation (`MySensorManager.java:136-141`, `AttFusedHorizontalController.kt:508-514`)**:
   * `BANALServiceRepository` feeds `getBestSensorData(LATITUDE/LONGITUDE/ACCURACY/BEARING)` into iTPMS. Because `ATT_FUSED` sits at the top of `LOCATION_PRIORITY`, iTPMS compares wheel revolutions against EKF positions that **already fused the wheel sensor** and receives inflated `fusedAccuracy = max(acc, sqrt(snap.fusedPosVar))`.
3. **RC-3 — UI-Bound `delay(1000)` Loop Fragility (`BANALServiceRepository.kt:560-740`)**:
   * Polling inside `BANALServiceRepository` only runs while a UI consumer binds `BANALService` and suffers Doze timer coalescing (`dt > 5 s`) when the screen is off or tracking starts via widget/notification.
4. **RC-4 — Multi-Bike Shared-Sensor & Post-Cluster Bike Resolution (`EquipmentAndSportTypeDiscoveryManager.kt:154-160, 386-411`, `PostWorkoutFinalizer.kt:333, 403-412`, `BANALServiceRepository.kt:845-855, 896-912`)**:
   * `getLinkedEquipmentIds()` unions (`flatMap`) all active devices; a shared HRM/radar linked to Bike A + Bike B forces `linkedEquipmentIds.size == 2` (`identity.equipmentId = -1L`). `BANALServiceRepository` then falls back to `activeEquipments.firstOrNull()?.id` or `cachedScopedWheelPositions.keys.firstOrNull()?.first`, persisting under the **wrong bike**.
   * `PostWorkoutFinalizer.kt:333` calls `engine.assignClusterToWorkout(...)` (which updates `WorkoutSummaries.db`), yet Stage 7a (`:404-412`) reads only the stale pre-cluster `identity.equipmentId`.
5. **RC-5 — `BIKE_POWER` Wheel-Speed Sensors Excluded (`BANALServiceRepository.kt:710-712`)**:
   * Device filter checks only `BIKE_SPEED` and `BIKE_SPEED_AND_CADENCE`, omitting wheel-capable `BIKE_POWER` meters even though `MySensorManager.isWheelDevice()`, `EditDeviceDialog`, and `EquipmentViewModel` support them.
6. **RC-6 — Strava Bikes with `frameType == 0` Hide Chart (`EquipmentTabsScreen.kt:95-96, 314-320`, `EditEquipmentDialog.kt:169, 173`, `StravaEquipmentSynchronizeThread.java:247`)**:
   * `EquipmentItem` lacks `sportType: BSportType` (already present on `EquipmentDbHelper.EquipmentData`), so UI checks `item.frameType > 0`, hiding `WheelCircumferenceHistoryChart` (and assigning `shoeSensors`/`runSportTypes`) whenever Strava omits or fails to fetch `frame_type`.

---

## 2. Independent Peer Review & Verification (4-Augen-Prinzip — Rules 69 & 70)
Independent audit of live `sprint/2026-12-03_03_Nacht` uncovered **5 critical architectural subtleties** not enumerated in the ticket hypotheses:
1. **Raw GPS Delivery When Only `ATT_FUSED` Is Paired vs. Both `GPS` + `ATT_FUSED` Paired (`DeviceManager.java:396-436`, `SpeedAndLocationDevice.java:620-629, 843-852`, `AttFusedHorizontalController.kt:293-307`)**:
   * `SpeedAndLocationDevice_GPS`'s published `mLatitudeSensor`/`mLongitudeSensor` are alpha-smoothed (`mFilteredLatitude`, `:843-848`), AND if the user unpaired raw Phone GPS and paired only `ATT_FUSED`, `mSpeedAndLocationDevice_GPS` is `null` while `AttFusedDevice` receives raw `LocationManager.GPS_PROVIDER` fixes before EKF mutation.
   * **Fix**: Tap raw pre-EKF `Location` in both `SpeedAndLocationDevice.onNewLocation` (strictly `DeviceType.SPEED_AND_LOCATION_GPS`) and `AttFusedHorizontalController.processLocation` (strictly raw pre-EKF `Location`), deduplicating identical fixes by GNSS fix timestamp in a new `ItpmsLocationBridge` (mirroring `VehicleDrivingBridge`).
2. **GPS-Free `DualWheelTpmsEstimator` Preservation (`REQ-SEN-034.2`, `Rule 68` Side-Effect)**:
   * Moving *all* iTPMS ticks onto raw GPS callbacks would break GPS-free dual-wheel puncture detection in tunnels/indoors. **Fix**: Drive single-wheel GNSS iTPMS event-driven on raw GPS fixes AND drive GPS-free `DualWheelTpmsEstimator` inside `BANALService` via the existing 1-Hz monotonic `ClockDevice` `ClockTickListener`, removing the UI-bound `delay(1000)` iTPMS block entirely.
3. **250 m Block Boundary Phase Jitter Under `±100–500 ms` Async Streams**:
   * Anchor-holding eliminates 100% of `-50% / +100%` spikes, but raw `±300 ms` phase offset at `7 m/s` still adds `±2.1 m` (`~0.68%` std) to individual 250 m block boundaries, which can prevent a `2,351 m` ride (`9` blocks) from narrowing Student-t `r_95 <= 0.20%`. **Fix**: Combine **exact 1-tick bracketed wheel-distance timestamp interpolation** (`WheelDistanceSynchronizer` driven by `MySensorManager.WheelMeasurementListener.onWheelDistance`) with `IndirectTpmsEstimator` anchor-holding + accuracy-aware inverse-variance block weighting (`w_i = 1 / max(meanAcc_i, 3.0)^2`, Kish `n_eff`, reducing identically to unweighted `ATT-9989` Student-t math under uniform accuracy).
4. **Plain-JVM Test Isolation (`Coding Standards §5.5`)**:
   * Static bridge hooks in `SpeedAndLocationDevice` / `AttFusedHorizontalController` MUST guard on active `BANALService.getDeviceManager() != null` and `TrackingMode.TRACKING` inside `runCatching` so plain-JVM unit tests with mocked `Context` never cold-instantiate `BANALServiceRepository` or spawn background coroutines.
5. **Monolith & Call-Site Preservation**:
   * `WorkoutRepository.kt` (`5,087 / 5,117` LoC monolith) already exposes `getWorkoutDataDirect(workoutId)?.equipmentId` (`:1904`) — `0` LoC added to `WorkoutRepository.kt`. `BikeTypeSelector.kt:59` already handles `frameType == 0` gracefully with `equipment_select_bike_type` — `0` UI string changes.

---

## 3. Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Net-new `REQ-SEN-040`, refining `REQ-TRK-050.1`/`.2` (`req_tracking_cockpit_part1.md:2893-2900`), `REQ-SEN-030.3`/`.4`, `REQ-SEN-034.2`, `REQ-SEN-036.3`, `REQ-SEN-038.3`, and `REQ-SEN-039.1`/`.2` (`req_tracking_cockpit_part3.md`).
2. **Historical Origin & Commit Trace**: `e7cc0f39` (`ATT-4880`), `a5665f9a` (`ATT-7753`), `fd9ae6ea` (`ATT-8421`), `164a2247` (`ATT-9948`), `cf7c2238` (`ATT-9949`), `a91132b3` (`ATT-9951`), `8d6b5e9e` (`ATT-9989`).
3. **Root Reason for Existing Formulation**: `ATT-4880` wired iTPMS inside `BANALServiceRepository`'s 1-Hz loop before `ATT_FUSED` (`ATT-7751`) topped `LOCATION_PRIORITY`, before `ATT-9989` added `0.20%` CI gating (which exposed anchor-drop variance), and before multi-bike shared-sensor setups were exercised.
4. **Preservation of Core Invariants**: Preserves 0-arg `clearBreadcrumbs()` ABI, `REQ-SEN-036.4` silent `-1.0` reset (zero fake `2105 mm`), `REQ-SEN-034.2` GPS-free dual-wheel alerting, `REQ-SEN-039` `250 m` block / `0.20%` Student-t CI lock & `0.6%` low-pressure false-alarm protection, `IF-SWE-03` `onGatedStep(Double, Double)` ABI, `Devices.db` v18 & `Equipment.db` v5 unchanged, and 9-locale UI strings unchanged.

---

## 4. Scope Bounding & Complexity Assessment (`ATT-1250`, `REQ-PRO-029`)
* **In Scope (`5 SP`, `tier-a` — cohesive end-to-end iTPMS bugfix, no split needed)**: Raw pre-EKF GPS event-driven ingestion + `ClockDevice` dual-wheel ingestion in `BANALService`, `WheelDistanceSynchronizer`, `IndirectTpmsEstimator` anchor-holding / gyro-preferred straight gating / `<= 10 m` accuracy-weighted Student-t CI, wheel-capable `BIKE_POWER` inclusion, intersected wheel-sensor + post-cluster bike resolution, `BSportType.BIKE` chart guard, and real-ride async replay unit tests.
* **Out of Scope**: Cross-ride partial block persistence, `WheelCircumferenceHistoryChart` axis/tick redesign, and any SQLite schema migrations.

---

## Change Impact Analysis
* **Affected Requirements**: Adds `REQ-SEN-040` (`.1`–`.5`) and `TST-SEN-040` (`.1`–`.5`) in `req_tracking_cockpit_part3.md` / `tst_tracking_cockpit_part2.md`, refining `REQ-TRK-050`, `REQ-SEN-030`, `REQ-SEN-034`, `REQ-SEN-036`, `REQ-SEN-038`, and `REQ-SEN-039`. **SYS.2/SYS.3 Impact (`REQ-PRO-131.4`)**: Zero new external sensors, RF protocols, HAL/FGS permissions, or cloud APIs; links `REQ-SEN-040` under `SYSREQ-TRK-004` & `SYSREQ-TRK-010` in `sysreq_live_tracking.md` and `system_software_traceability.md`.
* **Affected Architecture Elements**: New `ItpmsLocationBridge.kt` & `WheelDistanceSynchronizer.kt` (`banalservice/tpms/`), updates to `IndirectTpmsEstimator.kt`, `ItpmsSessionCoordinator.kt`, `BANALServiceRepository.kt`, `BANALService.java`, `SpeedAndLocationDevice.java`, `AttFusedHorizontalController.kt`, `EquipmentAndSportTypeDiscoveryManager.kt`, `PostWorkoutFinalizer.kt`, `EquipmentViewModel.kt`, `EquipmentTabsScreen.kt`, `EditEquipmentDialog.kt`, plus SWE.3 `docs/architecture/detailed_design/banal_service.md`. Zero edits to `WorkoutRepository.kt`, DB helpers/schemas, or `strings*.xml`.
* **Verification Impact & Test Surface**: Extend `IndirectTpmsEstimatorTest`, `BANALServiceRepositoryItpmsWiringTest`, `PostWorkoutFinalizerItpmsTest`, `EquipmentAndSportTypeDiscoveryManager` tests, `EditEquipmentDialog`/`EquipmentTabsScreen` Compose tests, plus new `ItpmsLocationBridgeAndSyncTest` (including real-ride async GPS + BLE phase jitter replay modeled on Pixel 10 `2026-12-03_060509.csv`) and governance/ABI/LoC contract suites.
* **Risk Assessment & Invariants**: **HIGH (`tier-a`)** — touches live `BANALService` / `SpeedAndLocationDevice` / `AttFusedHorizontalController` hotpaths and safety-adjacent tire pressure calibration. Mitigated by non-blocking lock discipline, plain-JVM `runCatching` guards, exact unweighted-CI backwards compatibility, strict LoC budgets, and mandatory Gate 3 plan audit prior to any `app/src/` edits.
