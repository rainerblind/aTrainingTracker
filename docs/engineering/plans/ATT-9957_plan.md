# Stage 3: Implementation Plan — ATT-9957 (Rev 1 — Gate 3 `ATT-10023` Hardening)

**Ticket**: `ATT-9957` (`5 SP`, `Verbesserung`, `tier-a`) | **Epic**: `ATT-166` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-03_01_Früh` (Sprint 504) | **Branch**: `feature/ATT-9957` (base `d1b3c8fd`) | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-03  
**Traceability**: `REQ-FIL-072` (`.1`–`.4`) <-> `TST-FIL-072` (`.1`–`.4`) | **SWE.2/SWE.3 Anchors (`REQ-PRO-114`)**: `docs/architecture.md`, `banal_service.md`, `persistence_managers.md`, `fusion_ekf.md`

---

## 1. Architecture Decomposition, Lock Discipline & Machine-Checkable LoC Budgets (`SWE.2` / `SWE.3`)
* **Strict 3-Level Lock & Clock Discipline (`REQ-FIL-064.2`)**: Preserves `AttFusedDevice (this) -> AttFusedHorizontalController -> AttFusedVerticalController`. `AttFusedDevice.calibrateAltimeter(refAltM)` passes wall-clock `currentTimeMillis()` (NOT monotonic ms, matching SQLite `strftime('%s', time)` in `WorkoutSamplesDatabaseManager.shiftAltitudeColumn()`) into `verticalController.calibrate(refAltM, wallClockMs)`, which returns a lightweight `CalibrationDispatch(deltaOffset, prevCalWallMs, currentCalWallMs)` payload so `AttFusedDevice` broadcasts `AttFusedDevice.ALTITUDE_CORRECTION_INTENT` strictly outside the vertical monitor. `lastCalibrationWallTimeMs` resets to `-1L` in both `onAccumulatorsReset()` and `reset()`. `reanchorOnResume()` sets `isExplicitlyCalibrated = true` (parity with `AltitudeFromPressureDevice.reanchorSilently():418`) while remaining strictly silent (`0` broadcasts, `REQ-STB-025.3`).
* **Eager Off-Thread DEM Seeding (`Rule 81` / `§1.12`)**: `AttFusedDevice.refreshPreferences()` (when `altEnabled && altState.isDemActive`) invokes `getOrCreateDemResolver()?.triggerBackgroundSeedingAsync()`, guarded by `AtomicBoolean` once-per-resolver idempotency, `!isShutDown`, and injectable `seedingAction = null` in the test constructor (`§5.5`) so seeding runs eagerly at startup off IMU/main threads without blocking live DEM lookups.
* **Non-Deprecated Intent Constants & DRY Migration**: Host the 4 canonical `ALTITUDE_CORRECTION_*` constants on `AttFusedDevice.Companion` (non-deprecated, identical string values) with ABI aliases on `@Deprecated AltitudeFromPressureDevice`; update `BANALServiceRepository.kt`, `TrackerService.java`, and `VerticalSpeedAndSlopeDevice.java` to reference `AttFusedDevice.ALTITUDE_CORRECTION_*`. `DevicesDatabaseMigrationV18Helper.kt` reuses `DevicesDatabaseMigrationV17Helper.remapCrossDatabaseDeviceIds()` directly (zero duplicated SQLite remap logic).

| Target Production File (`app/src/main/java/...`) | Action | Current LoC | Max LoC Cap | Change Summary |
| :--- | :---: | :---: | :---: | :--- |
| `banalservice/database/DevicesDatabaseMigrationV18Helper.kt` | **NEW** | — | `<= 260` | Atomic v17->v18 Baro/DEM deletion, §5.6 pref carry-over (unconditional overwrite on `!wasAttFusedPaired` or `!wasAltitudeFusionEnabled`), DRY cross-DB FK remap |
| `banalservice/database/DevicesDatabaseManager.java` | Edit | 1,657 | `<= 1,655` | `DB_VERSION = 18`, `case 18:`, remove Baro/DEM from `addLocationDevicesToDb()`, v18 hook, `@SuppressWarnings("deprecation")` (cap `1,671`) |
| `banalservice/devices/DeviceManager.java` | Edit | 1,670 | `<= 1,630` | Remove `mAltitudeFromPressureDevice`/`mAltitudeFromPositionDevice`; self-heal `ATT_FUSED`; route `calibrateAltimeter()`/`isAltimeterCalibrated()` -> `mAttFusedDevice` (cap `1,708`) |
| `banalservice/BANALService.java` | Edit | 1,199 | `<= 1,199` | Route `reanchorBarometricAltitudeOnResume()` exclusively to `dm.getAttFusedDevice()` |
| `banalservice/devices/DeviceType.java` | Edit | 310 | `<= 312` | `@Deprecated` on `ALTITUDE_FROM_PRESSURE`/`ALTITUDE_FROM_POSITION`; remove both from `getDeviceTypeList(ALTITUDE)` |
| `banalservice/odometry/KinematicAltitudeSlopeEkf.kt` | Edit | 811 | `<= 855` | Add `calibrateReferenceAltitude(refAltM)` sharing anchor logic with `reanchorOnResume` (`p00 = 0.25`, 2-State & 3-State) |
| `banalservice/devices/AttFusedVerticalController.kt` | Edit | 487 | `<= 580` | Add `calibrate(refAltM, wallClockMs)`, `isCalibrated()`, `CalibrationDispatch`, `lastCalibrationWallTimeMs = -1L` in `onAccumulatorsReset()` & `reset()`, `isExplicitlyCalibrated = true` in `reanchorOnResume()` |
| `banalservice/devices/AttFusedDevice.kt` | Edit | 531 | `<= 565` | Host canonical `ALTITUDE_CORRECTION_*` constants; wire `refreshPreferences()` -> `triggerBackgroundSeedingAsync()`; expose `calibrateAltimeter(refAltM)` (wall-clock + broadcast outside lock) & `isAltimeterCalibrated()` |
| `banalservice/devices/AttFusedDemResolver.kt` | Edit | 177 | `<= 225` | Absorb `triggerBackgroundSeedingAsync()` (`seedFromRoutes` + `seedFromSegments`, `AtomicBoolean` once-per-resolver, injectable `seedingAction = null` in test ctor) |
| `trainingtracker/tracker/TrackerService.java` | Edit | 3,116 | `<= 3,125` | Use `AttFusedDevice.ALTITUDE_CORRECTION_*`; fix post-v18 `-1L` guard in `isBarometricCanonicalAltitude()` via `(baroId > 0 \|\| attFusedId > 0)` returning `(baroId > 0 && best == baroId) \|\| (attFusedId > 0 && best == attFusedId)` (cap `3,220`) |
| `trainingtracker/database/WorkoutSamplesDatabaseManager.java` | Edit | 1,478 | `<= 1,490` | Include `AttFusedDevice.TECHNICAL_DEVICE_NAME` & `ATT_FUSED` DB row name(s) in `resolveBarometricDeviceNames()`; `@SuppressWarnings("deprecation")` (cap `1,500`) |
| `banalservice/ui/devices/editdevice/EditDeviceDialog.kt` | Edit | 1,487 | `<= 1,400` | Remove dead `AltitudeExplanationSection` branch & composable (cap `1,500`) |
| `trainingtracker/ui/tracking/controltracking/SensorSourceDialog.kt` | Edit | 609 | `<= 615` | Include `DeviceType.ATT_FUSED` in `isInternalPossible`; `@Suppress("DEPRECATION")` |
| `BANALServiceRepository.kt`, `VerticalSpeedAndSlopeDevice.java`, `AltitudeFromPressureDevice.java`, `AltitudeFromPositionDevice.java`, `AttFusedAltitudePreferences.kt`, `AltitudeAndSlopeDevice_ATTFused.kt`, `DevicesDatabaseMigrationV16Helper.kt`, `DeviceData.kt`, `DeviceDataRepository.kt`, `UIHelper.java`, `Manufacturer.java`, `MySensorManager.java` | Edit | — | `+4` max | Point intent refs to `AttFusedDevice.ALTITUDE_CORRECTION_*` (ABI aliases on `AltitudeFromPressureDevice`) + `@Deprecated`/`@Suppress("DEPRECATION")`/`@SuppressWarnings("deprecation")` (`0` new compiler warnings) |

---

## 2. UI Consistency (`docs/design_guidelines.md`) & Upgrade-Path Behaviour (`Coding Standards §5.6`)
* **UI Consistency**: Zero new screens, controls, or localized strings (`Localization Parity: N/A - 0 string edits`). *Devices → Smartphone* displays strictly 3 cards (`GPS`, `Google Fused`, `ATT Fused` with `ic_att_fused`, `"a Training Tracker"`, live `capabilitySubtitle`); `EditDeviceDialog` retains verified `ATT-9861` `AttFusedUnifiedConfigSection`.
* **Upgrade-Path Behaviour (`§5.6`) — Complete Matrix (Chained `v16 -> v18` & Position-Only `ATT_FUSED` Safe)**:
  * **Unpaired `ATT_FUSED` (`!wasAttFusedPaired`) + `baroPaired || demPaired`** (incl. chained `v16 -> v18` `.attbackup` where `v17` pre-wrote `KEY_POSITION_FUSION_ENABLED = true`): pair `ATT_FUSED` (`1`) and **unconditionally overwrite** `positionFusionEnabled = false`, `altitudeFusionEnabled = true`, `barometerEnabled = baroPaired`, `demEnabled = demPaired`, `gpsEnabled = false`.
  * **Paired Position-Only `ATT_FUSED` (`wasAttFusedPaired && !wasAltitudeFusionEnabled`) + `baroPaired || demPaired`** (e.g., `baro=0, dem=1`): preserve `positionFusionEnabled`, **unconditionally overwrite** `altitudeFusionEnabled = true`, `barometerEnabled = baroPaired`, `demEnabled = demPaired`, `gpsEnabled = false`.
  * **Paired `ATT_FUSED` with Altitude ON (`wasAttFusedPaired && wasAltitudeFusionEnabled`) + `baroPaired || demPaired`**: preserve `positionFusionEnabled` and already-enabled vertical toggles; enable `barometerEnabled = true` (if `baroPaired`) and/or `demEnabled = true` (if `demPaired`).
  * **Neither Baro nor DEM paired** (or idempotent re-run with `0` legacy rows): delete legacy rows if present, remap any FKs, mutate **zero** preferences.
  * **Fresh install (`onCreate` `case 18:`)**: seeds `GPS`, `Google Fused`, `ATT Fused` (`PAIRED = false`).

---

## 3. System Invariants & Strict Code Lock
1. **Code Lock (`Rule 4.1`)**: Zero `app/src/` edits in Stages 1–3; Stage 4 starts strictly after `python3 /home/rainer/AndroidStudioProjects/aTrainingTracker/tools/jira_util.py check-gate ATT-10023` exits `0`.
2. **Preserved Contracts**: `DatabaseSchemaRegistry` parity (`v18`), `onCreate == onUpgrade`, v16/v17 `.attbackup` restore safety, `REQ-STB-025.3` silent resume (`isExplicitlyCalibrated = true`, `0` broadcasts), `REQ-FIL-051` Known Location policy, `MySensorManager.ALTITUDE_PRIORITY` legacy tests, `0` IMU SQLite/network, `0` new compiler/deprecation/Detekt/PMD warnings.

---

## 4. Atomic Stage 4 Implementation Sequence
* **Step 0 — Gate 3 Check (`Rule 4.1`)**: Verify `python3 /home/rainer/AndroidStudioProjects/aTrainingTracker/tools/jira_util.py check-gate ATT-10023` exits `0`.
* **Step 1 — `Devices.db` v18 Migration, Enum & UI Cleanup (`REQ-FIL-072.1`, `REQ-FIL-072.2`)**: Create `DevicesDatabaseMigrationV18Helper.kt`; update `DevicesDatabaseManager.java` (`DB_VERSION = 18`, `case 18:`, remove Baro/DEM from `addLocationDevicesToDb()`, v18 hook), `DeviceType.java`, `SensorSourceDialog.kt`, `EditDeviceDialog.kt`, and all deprecation annotations/suppressions (`0` new warnings).
* **Step 2 — Absorb Altimeter Calibration, Canonical Drift & Eager DEM Seeding (`REQ-FIL-072.3`)**: Update `KinematicAltitudeSlopeEkf.kt`, `AttFusedVerticalController.kt` (wall-clock `calibrate()`, `lastCalibrationWallTimeMs = -1L` resets, `reanchorOnResume()` calibrated parity), `AttFusedDevice.kt` (canonical `ALTITUDE_CORRECTION_*`, `refreshPreferences()` -> `triggerBackgroundSeedingAsync()`, broadcast outside vertical lock), `AttFusedDemResolver.kt`, `BANALServiceRepository.kt`, `VerticalSpeedAndSlopeDevice.java`, `TrackerService.java` (post-v18 `-1L` guard), and `WorkoutSamplesDatabaseManager.java`.
* **Step 3 — `DeviceManager` & `BANALService` Cutover (`REQ-FIL-072.2`, `REQ-FIL-072.3`)**: Remove `mAltitudeFromPressureDevice`/`mAltitudeFromPositionDevice` from `DeviceManager.java`, add `ATT_FUSED` startup self-healing, delegate `calibrateAltimeter()`/`isAltimeterCalibrated()` -> `mAttFusedDevice`, and simplify `BANALService.reanchorBarometricAltitudeOnResume()`.
* **Step 4 — Unit/Contract Tests & SWE.2/SWE.3 Sync (`REQ-FIL-072.1`–`.4`)**: Create `DevicesDatabaseManagerMigrationV18Test.kt`; extend `KinematicAltitudeSlopeEkfTest`, `AttFusedDeviceTest`, `AttFusedDemResolverTest`, `DeviceManagerAttFusedLifecycleTest`, `TrackerServiceResumeTest`, `WorkoutSamplesDatabaseManagerTest`; update `DevicesDatabaseManagerOrderingTest`, `DevicesDatabaseManagerMigrationV16Test`, `DevicesDatabaseManagerMigrationV17Test`, `PressureSensorRegistrationAndIconTest`; sync `docs/architecture.md`, `banal_service.md`, `persistence_managers.md`, `fusion_ekf.md`. Run locked incremental Gradle (`Rule 7.5`, never `--rerun-tasks`):
  ```bash
  ./gradlew :app:pmdMain :app:detekt :app:testDebugUnitTest --rerun \
    --tests "*DevicesDatabaseManager*Test" --tests "*DeviceManagerAttFusedLifecycleTest" \
    --tests "*PressureSensorRegistrationAndIconTest" --tests "*AttFused*Test" \
    --tests "*KinematicAltitudeSlopeEkfTest" --tests "*EditDevice*Test" \
    --tests "*SensorSourceDialog*Test" --tests "*TrackerServiceResumeTest" \
    --tests "*WorkoutSamplesDatabaseManagerTest" --tests "*TrackingTabsViewModel*Test" \
    --tests "*PriorityTest" --tests "*DatabaseSchemaRegistryParityContractTest" \
    --tests "*SqliteSchemaParityContractTest" --tests "*TranslationParityTest" \
    --tests "*SpecializedAltitudeDevicesLocalizationTest" --tests "*ArchitectureConformanceContractTest" \
    --tests "*DetailedDesignParityContractTest" --tests "*InterfaceSignatureDriftContractTest" :app:assembleDebug
  ```
* **Step 5 — Live `emulator-5554` Verification, Evidence Bundle & Stage 5**: Inside `python3 tools/agent_emulator.py exec --ensure -- ...`, install debug APK, verify strictly 3 Smartphone cards (`GPS`, `Google Fused`, `ATT Fused`) + `ATT Fused` vertical toggles & Save + `Rule 8.5` PNG inspection (`0` crashes), run `tools/auto_gate.py --ticket ATT-9957 --tier tier-a --write-bundle --advance-jira`, promote `REQ-FIL-072`/`TST-FIL-072` to `[Verified]`, and author `docs/engineering/walkthroughs/ATT-9957_walkthrough.md`.

---

## 5. Requirement-to-Step & Test Traceability Matrix
| Requirement | Plan Step(s) | Target File(s) | Test Case | Test Suite(s) |
| :--- | :---: | :--- | :---: | :--- |
| `REQ-FIL-072.1` | Steps 1, 4 | `DevicesDatabaseMigrationV18Helper.kt`, `DevicesDatabaseManager.java` | `TST-FIL-072.1` | `DevicesDatabaseManagerMigrationV18Test`, `DevicesDatabaseManagerOrderingTest`, `MigrationV16/17Test`, `DatabaseSchemaRegistry/SqliteSchemaParityContractTest` |
| `REQ-FIL-072.2` | Steps 1, 3, 4 | `DeviceManager.java`, `BANALService.java`, `DeviceType.java`, `EditDeviceDialog.kt`, `SensorSourceDialog.kt` | `TST-FIL-072.2` | `DeviceManagerAttFusedLifecycleTest`, `PressureSensorRegistrationAndIconTest`, `EditDeviceFusedSourcesUiTest`, `SensorSourceDialogContractTest` |
| `REQ-FIL-072.3` | Steps 2, 3, 4 | `KinematicAltitudeSlopeEkf.kt`, `AttFusedVerticalController.kt`, `AttFusedDevice.kt`, `AttFusedDemResolver.kt`, `TrackerService.java`, `WorkoutSamplesDatabaseManager.java` | `TST-FIL-072.3` | `KinematicAltitudeSlopeEkfTest`, `AttFusedDeviceTest`, `AttFusedDemResolverTest`, `DeviceManagerAttFusedLifecycleTest`, `TrackerServiceResumeTest`, `WorkoutSamplesDatabaseManagerTest`, `TrackingTabsViewModel*` |
| `REQ-FIL-072.4` | Steps 4, 5 | Living Docs, SWE.2/SWE.3 Docs, `emulator-5554` | `TST-FIL-072.4` | Emulator UI Walkthrough (`Rule 8.5`), `TranslationParityTest`, `SpecializedAltitudeDevicesLocalizationTest`, Governance Contracts |
