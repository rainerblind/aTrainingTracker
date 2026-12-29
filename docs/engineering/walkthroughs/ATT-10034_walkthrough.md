# Stage 5 Walkthrough: ATT-10034 — Fix iTPMS Wheel Circumference Calibration Failing to Lock on Real Rides

**Ticket**: `ATT-10034` (`5 SP`, `Bug`, `severity-major`, `tier-a`) | **Epic**: `ATT-166` | **Target Release**: `V5.0.0`  
**Sprint**: `2026-12-03_03_Nacht` | **Branch**: `feature/ATT-10034` | **Author**: AI Agent 1 (`--as agent1`) | **Date**: 2026-12-04  
**Requirements / Tests**: `REQ-SEN-040` (`.1`–`.5`) `[Verified]` / `TST-SEN-040` (`.1`–`.5`) `[Verified]` | **Gate 3**: `ATT-10044` (`PASSED`)  
**Machine Evidence Bundle**: `docs/engineering/test_evidence/tickets/ATT-10034/` (`evidence_summary.json` + SHA-256 `manifest.json`)

---

## 1. Root-Cause Remediation Summary
1. **Anchor-Holding, Gyro Straight-Line Gating & Reliability-Weighted CI (`REQ-SEN-040.1`, `IndirectTpmsEstimator.kt` `521/525` LoC)**:
   * Separated synchronized step anchor (`anchor*`) from per-tick freshness (`prevTick*`, `lastObservedWheelDistanceMeters`), holding across up to `MAX_STALL_TICKS = 3` (`dtAnchor <= 5.0 s`) single-stream slips to eliminate `-50% / +100%` async phase-slip spikes; added `breakSegment()` preserving completed `250 m` blocks.
   * Added `@JvmOverloads yawRateRadPerSec: Double? = null` (preferring gyro `|omega| < 3 deg/s` with circular-EMA smoothed GPS bearing fallback `alpha = 0.4` + instant `>= 8 deg/s` turn rejection), raised `MAX_GNSS_ACCURACY_METERS = 10.0` m, and added accuracy-weighted Kish `n_eff` Student-t CI (`w_i = 1 / max(meanAcc_i, 3.0)^2`, `n_eff >= 6.0`, exact `TST-SEN-039.2` parity).
2. **Monotonic Causal Event-Driven Raw Pre-EKF GNSS & `ClockDevice` Dual-Wheel Pipeline (`REQ-SEN-040.2`, `.3`)**:
   * Added `WheelDistanceSynchronizer.kt` (`148/150` LoC) and `ItpmsLocationBridge.kt` (`220/220` LoC) unifying GNSS (`elapsedRealtimeNanos`) and wheel arrivals onto `ClockDevice.getMonotonicTimeMs()`, deduplicating pre-EKF raw `Location` callbacks from `SpeedAndLocationDevice.java` (`890/900` LoC, `SPEED_AND_LOCATION_GPS` only) and `AttFusedHorizontalController.kt` (`845/855` LoC) with causal bracketed wheel-distance interpolation and backward-jump/lifecycle resets.
   * Registered/unregistered BOTH `mItpmsClockTickListener` and `mItpmsWheelMeasurementListener` in `BANALService.java` (`1,203/1,230` LoC) with `resetSessionState()` in `clearInferredSportTelemetry()` & `onDestroy()`; removed the UI-bound `delay(1000)` iTPMS loop from `BANALServiceRepository.kt` (`1,318/1,320` LoC), added `getExistingInstanceOrNull()` (`§5.5`), unbound `DeviceManager` active-device wheel cache refresh, `PAUSED -> breakAllSegments()`, and zero-SQLite in-memory `isItpmsWheelDevice()` including wheel-capable `BIKE_POWER` (`ItpmsSessionCoordinator.kt` `465/500` LoC).
3. **Multi-Bike Resolution & Strava `frameType == 0` Bike Chart Guard (`REQ-SEN-040.4`, `.5`)**:
   * Replaced `flatMap` union in `EquipmentAndSportTypeDiscoveryManager.kt` (`496/500` LoC) with non-empty per-device intersection + `bSportType` fallback; added post-cluster `repository.getWorkoutDataDirect(workoutId)?.equipmentId` lookup in `PostWorkoutFinalizer.kt` (`600/620` LoC) (`0` edits to `WorkoutRepository.kt`); added converged-wheel-ID intersection in `BANALServiceRepository.persistConvergedCircumferences()` (zero `firstOrNull()` fallback).
   * Added `EquipmentItem.sportType` / `isBike` in `EquipmentViewModel.kt` (`542/550` LoC) and replaced `frameType > 0` with `item.isBike` in `EquipmentTabsScreen.kt` (`827/835` LoC) and `EditEquipmentDialog.kt` (`598/605` LoC).

---

## 2. Verification & Evidence
* **Tier 1 Targeted Gradle Verification (`Rule 7.5`, `--rerun`, never `--rerun-tasks`)**:
  * **Unit, Replay, Lifecycle, Compose UI & Governance Contract Suites**: **`344 / 344` PASS** (`0` fail, `0` error, `0` skipped) across **48 test classes**: `com.atrainingtracker.banalservice.tpms.*` (incl. `ItpmsLocationBridgeAndSyncTest` Pixel 10 `2026-12-03_060509.csv` async GPS+BLE phase-jitter replay locking within `±0.20%`, `IndirectTpmsEstimatorTest` 19/19, `DualWheelTpmsEstimatorTest` 15/15), `BANALServiceLifecycleTest` (5/5), `SpeedAndLocationDevice*Test`, `BANALServiceRepository*Test` (incl. `BANALServiceRepositoryItpmsWiringTest` 25/25), `PostWorkoutFinalizer*Test`, `EquipmentAndSportTypeDiscoveryManagerMovingSpeedTest` (6/6), `com.atrainingtracker.trainingtracker.ui.equipment.*` (incl. `EditEquipmentDialogWheelPositionTest` 5/5 & `EquipmentTabsCircumferenceRefreshUiTest` 3/3), plus all 5 governance/architecture/detailed-design/SYSREQ contract suites.
  * **Static Analysis & Build**: `:app:detekt` **0 issues**, `:app:assembleDebug` **PASS**, `verify_requirement_governance.py --sync-indexes` **exit 0**.
* **On-Device Emulator UI Verification (`emulator-5554`, `Rule 7.6` & `Rule 8.5`)**:
  * Installed `app-debug.apk` on `emulator-5554`, seeded a Strava bike (`SportType=BIKE`, `FrameType=0`, 6 Front/Rear `WheelCircumferenceHistory` rows), navigated to *Bikes & Shoes -> Strava Frame0 Bike*, captured and visually inspected `docs/engineering/test_evidence/tickets/ATT-10034/screenshots/edit_equipment_strava_frame0_bike_chart.png` via `read_file`: cyclist header icon, `Select Bike Type` placeholder, and high-contrast Front/Rear `WheelCircumferenceHistoryChart` + `Tires Just Pumped (Set Baseline)` CTA render cleanly with zero clipping/truncation; `adb logcat -b crash -d` **CLEAN**.
* **Invariants & Living Documentation**:
  * Preserved 0-arg `clearBreadcrumbs()`, `REQ-SEN-036.4` silent `-1.0` reset, `REQ-SEN-034.2` GPS-free dual-wheel alerting, `IF-SWE-03` ABI, `Devices.db` v18 & `Equipment.db` v5 unchanged, `Localization Parity: N/A - 0 string edits`, and `§5.5` plain-JVM isolation.
  * Updated SWE.3 `docs/architecture/detailed_design/banal_service.md` (`v1.0.23`), SYS.2 `docs/system/sysreq_live_tracking.md` (`v1.2.41`), `docs/system/system_software_traceability.md` (`v1.2.38`), and synced `docs/requirements.md` & `docs/tests.md`.
