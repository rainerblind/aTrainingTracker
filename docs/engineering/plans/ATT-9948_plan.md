# Stage 3: Implementation Plan (Rev 2) - ATT-9948: Suppress iTPMS Tire Pressure Warnings Until Wheel Circumference Is Calibrated

**Ticket**: `ATT-9948` (`5 SP`, `Verbesserung`, `Priority: Medium`, `tier-a`) | **Parent Epic**: `ATT-166` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-01_01_Früh` | **Branch**: `feature/ATT-9948` | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-01  
**Requirement Mapping**: `REQ-SEN-036` (`REQ-SEN-036.1`–`.5`) | **Test Mapping**: `TST-SEN-036` (`TST-SEN-036.1`–`.5`) | **Gate 3**: Rev 2 addressing `ATT-9983`

---

## 1. Architecture, Threading & Machine-Checkable LoC Budgets (`SWE.2` / `SWE.3`)
* **Layering & Lifecycle Safety**: Pure-JVM gating in `IndirectTpmsEstimator` / `DualWheelTpmsEstimator`; internal `ItpmsSessionCoordinator` in `trainingtracker/repositories/` owns `itpmsLock`, injectable `baselineCircumferenceLoader`/`baselineCircumferenceWriter`/`circumferenceHistoryReader` seams (with `runCatching` plain-JVM fallbacks, `§5.5`), pending-persist snapshot buffer surviving `stopTracking()`'s duplicate `clearBreadcrumbs()` calls before `PostWorkoutFinalizer`, mid-ride reset session clearing, and workout-end persistence. `BANALServiceRepository` retains all reflected fields & public/internal signatures. Zero DB schema bumps (`Devices.db` v17, `Equipment.db` v5).
* **Living Detailed Design (`REQ-PRO-114`)**: Step 6 updates `docs/architecture/detailed_design/persistence_managers.md` (`BASELINE_PENDING_RECALIBRATION = -1.0`) and grounds `ItpmsSessionCoordinator.kt` in `docs/system/sysreq_live_tracking.md` & `system_software_traceability.md`.

| Target Production File (`app/src/main/java/...`) | Current LoC | Target LoC Cap | Change Summary |
| :--- | :---: | :---: | :--- |
| `com/atrainingtracker/banalservice/tpms/IndirectTpmsEstimator.kt` | 273 | <= 295 | `isBaselineCalibrated` property; gate Phase 2 (`SlowPuncture`) on calibrated baseline while keeping Phase 1 lock active |
| `com/atrainingtracker/banalservice/tpms/DualWheelTpmsEstimator.kt` | 248 | <= 265 | `var isCalibrated: Boolean = true`; early-return `null` in `processStep()` when `!isCalibrated`; preserved by `resetSession()` |
| `com/atrainingtracker/trainingtracker/repositories/ItpmsSessionCoordinator.kt` | 0 (new) | <= 380 | iTPMS tick, async baseline cache/backfill, `clearSession()` pending-persist buffer, mid-ride reset wipe, dual-wheel gate & persistence |
| `com/atrainingtracker/trainingtracker/repositories/BANALServiceRepository.kt` | 1,497 | <= 1,380 | Delegate iTPMS logic to `ItpmsSessionCoordinator`; clear stale pending buffer on `READY -> TRACKING`; pre-warm baselines on active-device change |
| `com/atrainingtracker/banalservice/database/DevicesDatabaseManager.java` | 1,649 | <= 1,665 | Add `BASELINE_PENDING_RECALIBRATION = -1.0`; `resetBaselineCircumference` writes `-1.0` instead of copying `CALIBRATION_FACTOR` |
| `com/atrainingtracker/banalservice/ui/devices/devicedata/DeviceDataRepository.kt` | 903 | <= 935 | Write `-1.0` on `resetTirePressureBaseline`; `notifyBaselineCircumferenceLearned()` updates existing `INSTANCE?._allDevices` only + `SharedFlow` |
| `com/atrainingtracker/banalservice/ui/devices/editdevice/EditDeviceViewModel.kt` | 683 | <= 700 | Stage `-1.0` on `resetTirePressureBaseline()`; stop writing nominal `SOURCE_MANUAL_RESET` into `WheelCircumferenceHistory` |
| `com/atrainingtracker/trainingtracker/ui/equipment/EquipmentViewModel.kt` | 463 | <= 500 | `resetCircumferenceBaseline(equipmentId)` filters strictly to wheel-capable linked sensors & calls `resetTirePressureBaseline(id, null)` |
| `com/atrainingtracker/banalservice/ui/devices/editdevice/WheelCircumferenceSection.kt` | 169 | <= 195 | Guard `baselineCircumferenceMeters?.takeIf { it.isFinite() && it > 0.0 }`; render 9-locale `devices_wheel_baseline_pending` otherwise |

---

## 2. UI Consistency (`docs/design_guidelines.md`) & Upgrade-Path Behaviour (§5.6)
* **UI Consistency**: Single Material 3 `Text` (`labelSmall`, `onSurfaceVariant`, `testTag("wheel_circumference_baseline_pending_label")`) in the `else` branch of `WheelCircumferenceSection.kt:132` (`devices_wheel_baseline_pending` across all 9 locales), with explicit `.takeIf { it.isFinite() && it > 0.0 }` guard before `roundToInt()`. Verified via `Rule 8.5` Light/Dark + German (`de`) PNG capture & `TranslationParityTest`.
* **Upgrade-Path Behaviour**: (1) Sensors with `Devices.db.baselineCircumference > 0.0` alert immediately with zero re-calibration. (2) Legacy sensors at `0.0` whose chronologically latest `WheelCircumferenceHistory` row is `SOURCE_GNSS_AUTO` (`0.5..4.0 m`) auto-backfill once into `Devices.db` and alert immediately. (3) Newly paired (`0.0`, no `SOURCE_GNSS_AUTO`) and user-reset (`-1.0`) sensors suppress all alerts on Ride #1 and persist true loaded rolling circumference at workout completion.

---

## 3. System Invariants & Preserved Contracts
1. `IndirectTpmsEstimator` / `DualWheelTpmsEstimator` thresholds, `IF-SWE-03` signatures, and `CALIBRATION_FACTOR` / wheel accumulators unchanged.
2. Existing calibrated `baselineCircumference > 0.0` is **never** overwritten by `persistConvergedCircumferences()`.
3. `stopTracking()` -> synchronous `clearBreadcrumbs()` + `trackingModeReceiver(READY)` -> `clearBreadcrumbs()` **must** preserve locked circumferences in a pending-persist buffer until `PostWorkoutFinalizer` consumes them; `READY -> TRACKING` clears any unconsumed stale buffer.
4. Mid-ride explicit reset (`raw < 0.0`) or calibrated -> uncalibrated transition resets `perDeviceItpmsEstimators[devId]`, drops its pending-persist entry, and resets `dualWheelTpmsEstimator` (`isCalibrated = false`) so pre-pump deflated circumferences can never be persisted.
5. `BANALServiceRepository` retains reflected fields & API; GPS-free `DualWheelTpmsEstimator` never populates `perDeviceItpmsEstimators` (`TST-SEN-034.2`); `DeviceDataRepository.notifyBaselineCircumferenceLearned()` never cold-instantiates `INSTANCE` (`§5.5`); `Devices.db` v17 & `Equipment.db` v5 unchanged; Gate 3 **Code Lock** (`0` `app/src/` edits in Stages 1–3).

---

## 4. Atomic Stage 4 Implementation Sequence
* **Step 0 — Gate 3 Code Lock Verification (`Rule 4.1`)**: Run `python3 /home/rainer/AndroidStudioProjects/aTrainingTracker/tools/jira_util.py check-gate ATT-9983` and confirm `GATE_PASSED` (`exit 0`) before touching `app/src/`.
* **Step 1 — Estimator Calibration Gating (`REQ-SEN-036.1`, `.2`)**: Add `val isBaselineCalibrated: Boolean` and Phase-2 `if (!isBaselineCalibrated) return null` guard in `IndirectTpmsEstimator.kt`; add `var isCalibrated: Boolean = true` and early `if (!isCalibrated) return null` guard in `DualWheelTpmsEstimator.kt`.
* **Step 2 — Extract `ItpmsSessionCoordinator` & Slim `BANALServiceRepository` (`REQ-SEN-036.2`, `.3`, `.4`)**: Create `ItpmsSessionCoordinator.kt` with injectable `baselineCircumferenceLoader`, `baselineCircumferenceWriter`, and `circumferenceHistoryReader` seams (plain-JVM safe `runCatching` fallbacks). Implement: (a) `clearSession()` snapshotting locked `(deviceId -> startCircumferenceMeters)` and fallback into `pendingPersistPerDevice` / `pendingPersistFallbackMeters` *before* calling `resetSession()`, preserving non-empty snapshots across duplicate `clearBreadcrumbs()` calls; (b) `onTrackingStarted()` clearing stale unconsumed pending snapshots on `READY -> TRACKING`; (c) `applyResolvedBaseline(deviceId, raw)` resetting `perDeviceItpmsEstimators[deviceId]`, dropping `pendingPersistPerDevice[deviceId]`, and resetting `dualWheelTpmsEstimator` (`isCalibrated = false`) whenever `raw < 0.0` or transitioning `previousResolved > 0.0 -> resolved <= 0.0`; (d) `0.0` legacy `SOURCE_GNSS_AUTO` one-time backfill (`-1.0` never backfills); (e) `ensureBaselineLoaded` + dual-wheel `isCalibrated = frontCal && rearCal`; (f) `persistConvergedCircumferences` merging live locked + pending buffer, clearing buffer once consumed, persisting `0.5..4.0 m` to `Devices.db` strictly when persisted baseline `<= 0.0` (even when unlinked), and calling `DeviceDataRepository.notifyBaselineCircumferenceLearned()`. Delegate from `BANALServiceRepository.kt` (`<= 1,380` LoC) and pre-warm baselines on `_activeRemoteDevicesIds` change.
* **Step 3 — Silent-Learning Reset & Wheel-Capable Filtering (`REQ-SEN-036.4`)**: Add `BASELINE_PENDING_RECALIBRATION = -1.0` in `DevicesDatabaseManager.java`; update `DeviceDataRepository.resetTirePressureBaseline()` to write `-1.0` and add `notifyBaselineCircumferenceLearned(deviceId, meters)` updating ONLY non-null `INSTANCE?._allDevices` + emitting `_baselineCircumferenceChanged`; update `EditDeviceViewModel` to stage `-1.0` without writing nominal `SOURCE_MANUAL_RESET`; update `EquipmentViewModel.resetCircumferenceBaseline(equipmentId)` to filter `getDeviceIdsForEquipment(equipmentId)` strictly to wheel-capable sensors (`isWheelSpeedSensor(deviceType)` + `BIKE_POWER` with wheel speed/rev/dist support via `getDeviceSnapshotById` with `allRemoteSensors` / `getDeviceWheelPositionsForEquipment` fallback) before calling `resetTirePressureBaseline(devId, null)` so HRM/cadence/radar sensors are untouched.
* **Step 4 — Non-Finite Guarded Pending Baseline UI & 9-Locale Parity (`REQ-SEN-036.5`)**: Add `devices_wheel_baseline_pending` to all 9 `res/values*/strings_devices.xml` files; guard `baselineCircumferenceMeters?.takeIf { it.isFinite() && it > 0.0 }?.let { (it * 1000.0).roundToInt() }` in `WheelCircumferenceSection.kt` and render `devices_wheel_baseline_pending` in the `else` branch.
* **Step 5 — Targeted Behavioral Unit, Compose UI & Contract Tests (`TST-SEN-036.1`–`.5`)**: Extend `IndirectTpmsEstimatorTest`, `DualWheelTpmsEstimatorTest`, `BANALServiceRepositoryItpmsWiringTest` (incl. `lock -> clearBreadcrumbs() -> clearBreadcrumbs() -> persistConvergedCircumferences()`, `READY -> TRACKING` stale-buffer clear, and mid-ride pump-and-reset re-lock tests), `BANALServiceRepositoryMultiWheelTpmsTest`, `DevicesDatabaseManagerTest`, `EditDeviceWheelCircumferenceTest` (incl. `NaN`/`Infinity` guard & `Rule 8.5` Light/Dark + `de` PNG), `EditDeviceDialogDraftLocaleRotationTest`, `EquipmentViewModelLifecycleTest` (proving non-wheel HRM/cadence/radar sensors are untouched). Run locked incremental Gradle (`Rule 7.5`, never `--rerun-tasks`):
  ```bash
  ./gradlew :app:testDebugUnitTest --rerun \
    --tests "com.atrainingtracker.banalservice.tpms.*" \
    --tests "com.atrainingtracker.trainingtracker.repositories.BANALServiceRepositoryItpmsWiringTest" \
    --tests "com.atrainingtracker.trainingtracker.repositories.BANALServiceRepositoryMultiWheelTpmsTest" \
    --tests "com.atrainingtracker.banalservice.database.DevicesDatabaseManagerTest" \
    --tests "com.atrainingtracker.banalservice.ui.devices.editdevice.EditDeviceWheelCircumferenceTest" \
    --tests "com.atrainingtracker.banalservice.ui.devices.editdevice.EditDeviceDialogDraftLocaleRotationTest" \
    --tests "com.atrainingtracker.trainingtracker.ui.equipment.EquipmentViewModelLifecycleTest" \
    --tests "com.atrainingtracker.trainingtracker.localization.TranslationParityTest" \
    --tests "*ArchitectureConformanceContractTest" --tests "*InterfaceSignatureDriftContractTest" \
    --tests "*DetailedDesignParityContractTest" --tests "*SourceTextReadingAuditContractTest" \
    --tests "*SystemLiveTrackingRequirementsContractTest" :app:assembleDebug
  ```
* **Step 6 — SWE.3 / SYS.2 Living Docs, Evidence Bundle & Walkthrough**: Update `docs/architecture/detailed_design/persistence_managers.md`, ground `ItpmsSessionCoordinator.kt` in `docs/system/sysreq_live_tracking.md` & `system_software_traceability.md`, promote `REQ-SEN-036`/`TST-SEN-036` to `[Verified]`, run `tools/auto_gate.py --ticket ATT-9948 --tier tier-a --write-bundle --advance-jira`, verify on `emulator-5554`, and author `docs/engineering/walkthroughs/ATT-9948_walkthrough.md`.

---

## 5. Requirement-to-Step & Test Traceability Matrix
| Requirement | Plan Step(s) | Target File(s) | Test Case | Test Suite(s) |
| :--- | :---: | :--- | :---: | :--- |
| `REQ-SEN-036.1` | Step 1 | `IndirectTpmsEstimator.kt` | `TST-SEN-036.1` | `IndirectTpmsEstimatorTest` |
| `REQ-SEN-036.2` | Steps 1, 2 | `DualWheelTpmsEstimator.kt`, `ItpmsSessionCoordinator.kt`, `BANALServiceRepository.kt` | `TST-SEN-036.2` | `DualWheelTpmsEstimatorTest`, `BANALServiceRepositoryItpmsWiringTest` |
| `REQ-SEN-036.3` | Step 2 | `ItpmsSessionCoordinator.kt`, `BANALServiceRepository.kt`, `DeviceDataRepository.kt` | `TST-SEN-036.3` | `BANALServiceRepositoryItpmsWiringTest`, `BANALServiceRepositoryMultiWheelTpmsTest` |
| `REQ-SEN-036.4` | Steps 2, 3 | `DevicesDatabaseManager.java`, `DeviceDataRepository.kt`, `EditDeviceViewModel.kt`, `EquipmentViewModel.kt`, `ItpmsSessionCoordinator.kt` | `TST-SEN-036.4` | `DevicesDatabaseManagerTest`, `BANALServiceRepositoryItpmsWiringTest`, `EditDeviceWheelCircumferenceTest`, `EditDeviceDialogDraftLocaleRotationTest`, `EquipmentViewModelLifecycleTest` |
| `REQ-SEN-036.5` | Steps 4, 5, 6 | `WheelCircumferenceSection.kt`, `res/values*/strings_devices.xml`, `persistence_managers.md` | `TST-SEN-036.5` | `EditDeviceWheelCircumferenceTest`, `TranslationParityTest`, Governance Contracts |
