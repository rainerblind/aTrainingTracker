# Walkthrough: ATT-9957 — Remove Standalone Barometer & Topographic DEM and Absorb Fully into `ATT Fused`

**Ticket**: `ATT-9957` (`tier-a`, `5 SP`, Epic `ATT-166`, Target Release `V5.0.0`, Gate 3 `ATT-10023` PASSED)  
**Requirements / Tests**: `REQ-FIL-072` (`.1`–`.4`) `[Verified]` / `TST-FIL-072` (`.1`–`.4`) `[Verified]`  
**Branch**: `feature/ATT-9957` (base `sprint/2026-12-03_01_Früh`)

---

## 1. Summary of Changes
1. **`Devices.db` v17 -> v18 Atomic Absorption & §5.6 Preference Carry-Over (`REQ-FIL-072.1`)**:
   - Created `DevicesDatabaseMigrationV18Helper.kt` (`227/260` LoC) and bumped `DevicesDbHelper.DB_VERSION` `17 -> 18` with explicit `case 18:` in `onCreate()` (`DevicesDatabaseManager.java`, `1,648/1,671` LoC).
   - Fresh `onCreate()` seeds strictly 3 Smartphone rows (`SPEED_AND_LOCATION_GPS`, `SPEED_AND_LOCATION_GOOGLE_FUSED`, `ATT_FUSED`).
   - `onUpgrade(<=17, >=18)` atomically ensures `ATT_FUSED`, sets `PAIRED = wasAttFusedPaired || baroPaired || demPaired`, carries over exact user intent into `AttFusedPreferences`/`AttFusedAltitudePreferences` (handling chained `v16 -> v18` `.attbackup` restores & paired position-only `ATT_FUSED` + DEM-only edge cases), deletes all `ALTITUDE_FROM_PRESSURE`/`ALTITUDE_FROM_POSITION` rows, and DRY-reuses `DevicesDatabaseMigrationV17Helper.remapCrossDatabaseDeviceIds()`.
2. **Runtime Standalone Removal & UI Cleanup (`REQ-FIL-072.2`)**:
   - Marked `DeviceType.ALTITUDE_FROM_PRESSURE`, `ALTITUDE_FROM_POSITION`, `AltitudeFromPressureDevice`, and `AltitudeFromPositionDevice` `@Deprecated` for historical ABI compatibility; removed both from `DeviceType.getDeviceTypeList(SensorType.ALTITUDE)`.
   - Removed standalone Baro/DEM fields, seeding, instantiation, pairing handlers, and getters from `DeviceManager.java` (`1,605/1,708` LoC), added `ATT_FUSED` self-healing in `createInternalDevices()`, simplified `BANALService.reanchorBarometricAltitudeOnResume()` (`1,195/1,500` LoC), added `ATT_FUSED` to `SensorSourceDialog.kt` (`611/1,500` LoC) `isInternalPossible`, and removed dead `AltitudeExplanationSection` from `EditDeviceDialog.kt` (`1,398/1,400` LoC).
3. **Full Altimeter Calibration, Canonical Drift & Eager DEM Seeding Parity (`REQ-FIL-072.3`)**:
   - Added `KinematicAltitudeSlopeEkf.calibrateReferenceAltitude()` (`829/1,500` LoC, `HIGH_PRECISION_ANCHOR_VAR = 0.25`, 2-State & 3-State before/after barometer, `[-500, 9000]` bounds).
   - Added UTC wall-clock `AttFusedVerticalController.calibrate(refAltM, wallClockMs)` (`565/1,500` LoC, `0.5 m` idempotency, zero phantom ascent/descent, `lastCalibrationWallTimeMs = -1L` reset in `onAccumulatorsReset()`/`reset()`), `isCalibrated()`, and silent `reanchorOnResume()` calibrated parity (`0` broadcasts).
   - Hosted canonical non-deprecated `ALTITUDE_CORRECTION_*` constants on `AttFusedDevice.Companion` (`563/565` LoC, ABI aliases on `AltitudeFromPressureDevice`), wired `AttFusedDevice.calibrateAltimeter()`/`isAltimeterCalibrated()` (broadcasting outside vertical lock) & eager `refreshPreferences()` -> `AttFusedDemResolver.triggerBackgroundSeedingAsync()` (`211/1,500` LoC, `AtomicBoolean` once-per-resolver).
   - Routed `DeviceManager.calibrateAltimeter()`/`isAltimeterCalibrated()` to `mAttFusedDevice`, hardened `TrackerService.isBarometricCanonicalAltitude()` (`3,120/3,220` LoC) against post-v18 `baroId == -1L`, and added `att_fused` / `ATT Fused` in `WorkoutSamplesDatabaseManager.resolveBarometricDeviceNames()` (`1,481/1,500` LoC).
4. **SWE.2/SWE.3 Living Documentation Sync (`REQ-FIL-072.4`)**:
   - Updated `docs/architecture.md` (`v1.0.79`), `persistence_managers.md` (`v1.0.7`), `banal_service.md` (`v1.0.20`), and `fusion_ekf.md` (`v1.0.13`).

---

## 2. Verification & Static Analysis Evidence
- **Static Analysis & Zero-Warning Hygiene**:
  - `:app:compileDebugKotlin` & `:app:compileDebugJavaWithJavac`: `0` new compiler/deprecation warnings across all modified/legacy files.
  - `:app:detekt`: **PASS** (`0` findings). `:app:pmdMain`: **PASS** (`0` new violations).
  - Localization: `0` UI strings modified; `TranslationParityTest` (`12/12`) & `SpecializedAltitudeDevicesLocalizationTest` (`3/3`) PASS.
- **Targeted Incremental Unit, Compose UI & Contract Suites (`--rerun`)**:
  - **Batch A (36 suites, `230/230` PASS, `0` fail, `0` skip)**: `DevicesDatabaseManagerMigrationV18Test` (`5/5`), `MigrationV17Test` (`7/7`), `MigrationV16Test` (`4/4`), `OrderingTest` (`5/5`), `DeviceManagerAttFusedLifecycleTest` (`5/5`), `BANALServiceLifecycleTest` (`3/3`), `PressureSensorRegistrationAndIconTest` (`3/3`), `AttFusedDeviceTest` (`13/13`), `AttFusedDemResolverTest` (`7/7`), `AttFusedMasterTogglesTest` (`5/5`), `KinematicAltitudeSlopeEkfTest` (`22/22`), `TrackerServiceResumeTest` (`21/21`), `WorkoutSamplesDatabaseManagerTest` (`12/12`), `*PriorityTest` (`24/24`), `DatabaseSchemaRegistryParityContractTest` (`2/2`), `SqliteSchemaParityContractTest` (`6/6`), `ArchitectureConformanceContractTest` (`14/14`), `DetailedDesignParityContractTest` (`3/3`), `InterfaceSignatureDriftContractTest` (`3/3`), `TranslationParityTest` (`12/12`), `SpecializedAltitudeDevicesLocalizationTest` (`3/3`), plus adjacent DB/fusion suites.
  - **Batch B (11 suites, `102/102` PASS, `0` fail, `0` skip)**: `EditDeviceFusedSourcesUiTest` (`9/9`), `EditDeviceViewModelTest` (`7/7`), `EditDeviceDialogAltitudeGuardsTest` (`4/4`), `EditDeviceDialogGuardsTest` (`4/4`), `EditDevicePolarLiveImuTest` (`12/12`), `SensorSourceDialogContractTest` (`16/16`), `SensorSourceDialogPriorityTest` (`8/8`), `SensorSourceDialogAltitudeCalibrationTest` (`4/4`), `TrackingTabsViewModelTest` (`19/19`), `TrackingTabsViewModelLocationTest` (`14/14`), `TrackingTabsViewModelInteropTest` (`5/5`).
  - **Total Unique Targeted Tests**: **`324/324` PASS** across `46` suites (`8` overlap in `SensorSourceDialogPriorityTest`).

---

## 3. Live `emulator-5554` & Visual Inspection (`Rule 8.5`)
- Clean `:app:assembleDebug` install + `pm clear` on `emulator-5554` inside `agent_emulator.py exec --ensure`:
  - Direct SQLite check confirmed `Devices.db` `user_version = 18` with strictly 3 `SMARTPHONE` rows (`SPEED_AND_LOCATION_GPS`, `SPEED_AND_LOCATION_GOOGLE_FUSED`, `ATT_FUSED`) and zero Barometer/DEM rows.
  - `logcat -b crash -d`: **0** crashes/exceptions/ANRs.
- **Visual Self-Inspection (`read_file` on all 6 PNGs under `docs/engineering/test_evidence/tickets/ATT-9957/screenshots/`)**:
  - `01_smartphone_devices_light.png` & `03_smartphone_devices_dark.png`: Strictly 3 smartphone cards (`ATT Fused`, `Google Location (Fused)`, `Phone GPS (Satellite)`); zero standalone Barometer or Topographic DEM cards; crisp Light/Dark contrast and zero truncation.
  - `02_att_fused_edit_vertical_light.png` & `04_att_fused_edit_vertical_dark.png`: `ATT Fused` `EditDeviceDialog` Vertical section exposes enabled `Barometric Altitude`, `Topographic Altitude (DEM)`, `GPS Altitude`, and `Speed Coupling` toggles + ERTS + Save/Cancel with zero pairing prerequisite banners and clean Light/Dark contrast.
  - `05_sensor_source_altitude_light.png`: `SensorSourceDialog(ALTITUDE)` shows `Calibrate Altitude`, `Google Location (Fused)`, `ATT Fused`, and `Phone GPS (Satellite)` with zero standalone Barometer/DEM entries.
  - `06_v17_to_v18_upgrade_vertical_only_att_fused.png` (Stage 6 Bounce 1/5 live in-place `v17 -> v18` upgrade): Seeded genuine `v17` `Devices.db` (`ALTITUDE_FROM_PRESSURE PAIRED=1`, `ATT_FUSED PAIRED=0`), launched app & waited `7 s` live `BANALServiceRepository` polling (`PID 4522` alive, `0` crashes); verified `user_version=18`, `ATT_FUSED PAIRED=1`, `pref_att_fused_position_enabled=false`/`altitude_enabled=true`/`baro=true`, and card rendering `ATT Fused` (`Altitude & Slope`, `0 m`, `100% (connected)`).
- **Stage 6 Bounce 1/5 Heals**:
  1. Overrode `AttFusedDevice.getMainSensor()` (`565/565` LoC) + null-safe `MyDevice.getMainSensorData()`/`getMainSensorStringValue()` (`315/1,500` LoC) eliminating vertical-only/both-off startup NPE (`AttFusedDeviceTest` 4-state coverage).
  2. Accepted `DeviceType.ATT_FUSED` in `VerticalSpeedAndSlopeDevice.mAltitudeCorrectionReceiver` (`554/1,500` LoC) with `>= 15 m` 1-Hz timer-race double-shift guard while preserving `TST-FIL-024` (`VerticalSpeedAndSlopeDeviceTest`).
  3. Moved `Build.VERSION.SDK_INT == 0` guard to `AttFusedDemResolver` `Context` ctor (`217/1,500` LoC) + guarded `Log.w`/`Log.d` (`AttFusedDemResolverTest`). Re-ran `169/169` Bounce 1/5 tests PASS + `:app:detekt` `0` findings.
- **Evidence Bundle**: `docs/engineering/test_evidence/tickets/ATT-9957/` (SHA-256 signed via `tools/auto_gate.py`).
