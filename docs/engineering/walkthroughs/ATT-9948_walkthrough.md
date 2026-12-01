# Stage 5: Verification Walkthrough - ATT-9948: Suppress iTPMS Tire Pressure Warnings Until Wheel Circumference Is Calibrated

**Ticket**: `ATT-9948` (`5 SP`, `Verbesserung`, `tier-a`) | **Parent Epic**: `ATT-166` | **Target Release**: `V5.0.0`  
**Branch**: `feature/ATT-9948` (base `sprint/2026-12-01_01_Früh`) | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-01  
**Requirements / Tests**: `REQ-SEN-036` (`.1`–`.5`) [Verified] | `TST-SEN-036` (`.1`–`.5`) [Verified] | **Gate 3**: `ATT-9983` PASS  
**Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-9948/`](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/docs/engineering/test_evidence/tickets/ATT-9948/)

---

## 1. Summary of Changes & Final LoC Budgets
1. **Single- & Dual-Wheel Calibration Gating (`REQ-SEN-036.1`, `.2`)**:
   - `IndirectTpmsEstimator.kt` (`285 / <= 295` LoC): added `isBaselineCalibrated`; uncalibrated rides (`baseline <= 0.0` / non-finite) still execute Phase 1 to lock `startCircumferenceMeters` at `2.0 km` while suppressing `LowPressure` and skipping Phase 2 (`SlowPuncture`).
   - `DualWheelTpmsEstimator.kt` (`256 / <= 265` LoC): added `var isCalibrated: Boolean = true` (preserved across `resetSession()`) with early-return `null` in `processStep()` when `!isCalibrated`.
2. **`ItpmsSessionCoordinator` Extraction & Lifecycle Hardening (`REQ-SEN-036.2`, `.3`, `.4`)**:
   - `ItpmsSessionCoordinator.kt` (**NEW**, `379 / <= 380` LoC) + `BANALServiceRepository.kt` (`1,284 / <= 1,380` LoC, shrunk from `1,497`): owns `itpmsLock`, unconditional front+rear `ensureBaselineLoaded()` hydration (GPS-free `TST-SEN-034.2` preserved), `clearSession()` pending-persist snapshot buffer surviving `stopTracking()`'s duplicate `clearBreadcrumbs()` calls before async `PostWorkoutFinalizer`, `onTrackingStarted()` stale-buffer clear (`READY -> TRACKING`), explicit-event-gated reset wipe in `applyResolvedBaseline()` (preserving `-1.0` post-reset locks & snapshots across passive `refreshAllBaselines()` / sensor connect-disconnect), generation bump in `persistLearnedDeviceBaselines()` rejecting stale in-flight reads, one-time legacy `0.0` `SOURCE_GNSS_AUTO` backfill (`-1.0` never backfills), and workout-end persistence of finite `0.5..4.0 m` circumferences into `Devices.db` strictly when `<= 0.0` (never overwriting `> 0.0`).
3. **Silent-Learning Reset (`-1.0`), Wheel-Sensor Filtering & 9-Locale UI (`REQ-SEN-036.4`, `.5`)**:
   - `DevicesDatabaseManager.java` (`1,655 / <= 1,665` LoC): added `BASELINE_PENDING_RECALIBRATION = -1.0` (zero DB migration; `Devices.db` v17 unchanged) and updated `resetBaselineCircumference()`.
   - `DeviceDataRepository.kt` (`925 / <= 935` LoC): exposed `BASELINE_PENDING_RECALIBRATION`, persisted `-1.0` in `resetTirePressureBaseline()`, and added null-safe `notifyBaselineCircumferenceLearned()` updating only an existing `INSTANCE?._allDevices` (`§5.5`).
   - `EditDeviceViewModel.kt` (`681 / <= 700` LoC): stages `-1.0` on reset without writing nominal `SOURCE_MANUAL_RESET` history and prefers `finalState.wheelCircumference` on Save so post-reset circumference edits are never clobbered (`REQ-UI-2799.2` draft semantics preserved).
   - `EquipmentViewModel.kt` (`483 / <= 500` LoC): filters linked equipment sensors strictly to wheel-capable sensors (`isWheelSpeedSensor` + wheel-capable `BIKE_POWER`) before calling `resetTirePressureBaseline(deviceId, null)`.
   - `WheelCircumferenceSection.kt` (`178 / <= 195` LoC) + 9-locale `res/values*/strings_devices.xml`: guarded `baselineCircumferenceMeters?.takeIf { it.isFinite() && it > 0.0 }` and rendered `R.string.devices_wheel_baseline_pending` (`testTag("wheel_circumference_baseline_pending_label")`) otherwise.

---

## 2. Verification Results & Static Analysis
* **Unit, Compose UI, Localization & Contract Suites**: All targeted suites passed cleanly (100% PASS, `0` failures/errors; machine-generated JUnit XMLs & SHA-256 `manifest.json` archived in `docs/engineering/test_evidence/tickets/ATT-9948/`):
  - `IndirectTpmsEstimatorTest`, `DualWheelTpmsEstimatorTest`, `BANALServiceRepositoryItpmsWiringTest`, `BANALServiceRepositoryMultiWheelTpmsTest`, `DevicesDatabaseManagerTest`, `EditDeviceWheelCircumferenceTest`, `EditDeviceDialogDraftLocaleRotationTest`, `EditDeviceViewModelTest`, `EquipmentViewModelLifecycleTest`, `TranslationParityTest` (`9/9` locales), `ArchitectureConformanceContractTest`, `InterfaceSignatureDriftContractTest`, `DetailedDesignParityContractTest`, `SourceTextReadingAuditContractTest`, and `SystemLiveTrackingRequirementsContractTest`.
* **Static Analysis & Build**: `:app:detekt` **PASS** (`0` findings), `:app:pmdMain` **PASS** (`0` new findings), `:app:assembleDebug` **PASS**, `tools/auto_gate.py --ticket ATT-9948 --tier tier-a --write-bundle` **PASS**, `tools/verify_requirement_governance.py` **PASS**.
* **Living Docs Synchronized**: `REQ-SEN-036` (`req_tracking_cockpit_part3.md` v1.0.119) & `TST-SEN-036` (`tst_tracking_cockpit_part2.md` v1.0.128) promoted to `[Verified]`, master indexes synced, `docs/architecture/detailed_design/persistence_managers.md` (v1.0.5), `docs/system/sysreq_live_tracking.md` (v1.2.35), and `docs/system/system_software_traceability.md` (v1.2.33).

---

## 3. Visual & Live `emulator-5554` Verification (`Rule 8.5`, `Rule 9.3`)
All 3 captured PNGs in `docs/engineering/test_evidence/tickets/ATT-9948/screenshots/` were visually inspected via `read_file` against the 4-point `Rule 8.5` checklist:
1. **`ATT-9948_wheel_baseline_pending_en_light.png`** (`360dp`, Light EN): upright alignment, crisp M3 Light contrast, `"Tire pressure baseline: calibrates on next ride"` fits on one single line with zero truncation or mid-word breaks, generous touch targets.
2. **`ATT-9948_wheel_baseline_pending_de_dark.png`** (`360dp`, Dark DE stress locale): crisp M3 Dark contrast, `"Reifendruck-Basiswert: kalibriert sich bei nächster Fahrt"` fits cleanly on one line with zero overflow or orphan wraps; German headings/helper/button wrap cleanly at word boundaries.
3. **`ATT-9948_emulator_smoke.png`** (`emulator-5554`, `com.atrainingtracker.debug`): fresh debug APK installed and cold-launched cleanly (`Status: ok`, `uiautomator dump` verified, `logcat -b crash -d` `CRASH_CHECK_LEN=0`).
