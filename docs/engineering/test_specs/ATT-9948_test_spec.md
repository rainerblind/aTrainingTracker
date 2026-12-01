# Stage 2: Requirement & Test Specification - ATT-9948: Suppress iTPMS Tire Pressure Warnings Until Wheel Circumference Is Calibrated

**Ticket**: `ATT-9948` (`5 SP`, `Verbesserung`, `Priority: Medium`, `tier-a`) | **Parent Epic**: `ATT-166` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-01_01_Früh` | **Branch**: `feature/ATT-9948` (base `5dda5806`)  
**Requirement Mapping**: `REQ-SEN-036` (`REQ-SEN-036.1`–`.5`) | **Test Spec ID**: `TST-SEN-036` (`TST-SEN-036.1`–`.5`)  
**Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-01

---

## 1. Requirement Specification (`REQ-SEN-036`)

### 1.1 Attributes
* **Priority**: High | **Type**: Functional | **Verification Method**: Unit
* **System Requirement(s)**: `SYSREQ-TRK-004`, `SYSREQ-TRK-010`
* **Implementation**: `IndirectTpmsEstimator.kt`, `DualWheelTpmsEstimator.kt`, `ItpmsSessionCoordinator.kt`, `BANALServiceRepository.kt`, `DevicesDatabaseManager.java`, `DeviceDataRepository.kt`, `EditDeviceViewModel.kt`, `EquipmentViewModel.kt`, `WheelCircumferenceSection.kt`, `res/values*/strings_devices.xml`

### 1.2 Normative Clauses
1. **Single-Wheel Calibration Gating & Background Learning (`REQ-SEN-036.1`)**:
   * `IndirectTpmsEstimator` **SHALL** expose `val isBaselineCalibrated: Boolean` (`baselineCircumferenceMeters.isFinite() && baselineCircumferenceMeters > 0.0`).
   * While `!isBaselineCalibrated`, `IndirectTpmsEstimator` **SHALL** still execute Phase 1 gated 3D accumulation to lock `isStartLocked = true` and `startCircumferenceMeters` after `2.0 km`, **MUST** suppress `TpmsAlertResult.LowPressure`, and **MUST** skip Phase 2 sliding-window/CUSUM accumulation so zero `TpmsAlertResult.SlowPuncture` alerts are emitted during uncalibrated rides.
2. **Dual-Wheel Calibration Gating & Mixed-Pair Isolation (`REQ-SEN-036.2`)**:
   * `DualWheelTpmsEstimator` **SHALL** expose `var isCalibrated: Boolean = true` (default `true` preserving standalone test/ABI compatibility, preserved across `resetSession()`). When `!isCalibrated`, `processStep()` **MUST** return `null` without accumulating ratio/CUSUM state or firing `FrontPuncture`/`RearPuncture`.
   * `ItpmsSessionCoordinator` (delegated from `BANALServiceRepository`) **SHALL** set `dualWheelTpmsEstimator.isCalibrated = isDeviceBaselineCalibrated(frontId) && isDeviceBaselineCalibrated(rearId)` using `ensureBaselineLoaded(devId)` without instantiating `perDeviceItpmsEstimators` when GNSS is absent (`REQ-SEN-034.2`). In a mixed pair (one calibrated, one uncalibrated), dual-wheel alerts **MUST** remain suppressed while the calibrated single wheel continues normal GNSS alerting and the uncalibrated wheel learns silently.
3. **Workout-End Calibrated Baseline Persistence, `clearBreadcrumbs()` Buffering & Non-Overwrite Invariant (`REQ-SEN-036.3`)**:
   * Because `TrainingApplication.stopTracking()` synchronously invokes `clearBreadcrumbs()` (and `trackingModeReceiver(READY)` invokes it a second time) *before* async `PostWorkoutFinalizer.finalizeLiveSession()` runs, `ItpmsSessionCoordinator.clearSession()` **SHALL** snapshot locked `(deviceId -> startCircumferenceMeters)` and fallback entries into a pending-persist buffer prior to calling `resetSession()` (preserving non-empty snapshots across duplicate `clearBreadcrumbs()` calls); `onTrackingStarted()` (`READY -> TRACKING`) **SHALL** discard any stale unconsumed buffer.
   * At workout completion, `persistConvergedCircumferences()` **SHALL** merge live locked estimators with the pending buffer, clear the buffer once consumed, and persist each converged `startCircumferenceMeters` (`0.5..4.0 m`, finite) into `Devices.db` **strictly when** persisted baseline `<= 0.0` (updating in-memory caches and notifying `DeviceDataRepository.notifyBaselineCircumferenceLearned()` without cold-creating `INSTANCE`, even when unlinked from equipment) while **NEVER** overwriting an existing calibrated baseline `> 0.0`.
4. **Silent-Learning Baseline Reset (`-1.0`), Mid-Ride Wipe, Wheel-Sensor Filtering & Legacy Backfill (`REQ-SEN-036.4`)**:
   * `DevicesDatabaseManager` **SHALL** define `BASELINE_PENDING_RECALIBRATION = -1.0` (zero DB migration; `Devices.db` v17 unchanged). `resetBaselineCircumference()` and `DeviceDataRepository.resetTirePressureBaseline()` **SHALL** write `-1.0` and emit `notifyBaselineCircumferenceChanged()`. `EditDeviceViewModel.resetTirePressureBaseline()` **SHALL** stage `-1.0` without writing nominal `SOURCE_MANUAL_RESET` history; `EquipmentViewModel.resetCircumferenceBaseline()` **SHALL** filter linked devices strictly to wheel-capable sensors (`isWheelSpeedSensor` + wheel-capable `BIKE_POWER`) before calling `resetTirePressureBaseline(devId, null)` so HRM/cadence/radar sensors stay untouched.
   * When `applyResolvedBaseline()` receives an explicit reset (`raw < 0.0`) or transitions calibrated (`> 0.0`) -> uncalibrated (`<= 0.0`) mid-ride, it **SHALL** call `perDeviceItpmsEstimators[devId]?.resetSession()`, remove `devId` from the pending-persist buffer, and reset `dualWheelTpmsEstimator` (`isCalibrated = false`) so pre-pump deflated circumferences can never be persisted.
   * **Backwards Compatibility**: For persisted `baselineCircumference == 0.0` (not `-1.0`), `ItpmsSessionCoordinator` **SHALL** auto-backfill once if the sensor's chronologically latest `WheelCircumferenceHistory` entry is `SOURCE_GNSS_AUTO` (`0.5..4.0 m`); `-1.0` **MUST NOT** backfill legacy history.
5. **Non-Finite Guarded 9-Locale Pending Baseline UI & Architecture Budgets (`REQ-SEN-036.5`)**:
   * `WheelCircumferenceSection` **SHALL** guard `baselineCircumferenceMeters?.takeIf { it.isFinite() && it > 0.0 }?.let { (it * 1000.0).roundToInt() }` (preventing `NaN`/`Infinity` crashes), rendering `R.string.devices_wheel_baseline_format` when valid `> 0` and `R.string.devices_wheel_baseline_pending` (`testTag("wheel_circumference_baseline_pending_label")`) otherwise across all 9 locales.
   * `BANALServiceRepository.kt <= 1,380` LoC, `ItpmsSessionCoordinator.kt <= 380` LoC, `DevicesDatabaseManager.java <= 1,665 / 1,671` LoC, `0` new `src/main` reads (`REQ-PRO-049.1`), and `0` ABI signature drift.

### 1.3 9-Language Localization Parity (`R.string.devices_wheel_baseline_pending` in `strings_devices.xml`)
| Locale | Translation |
| :--- | :--- |
| `values` (en) | `Tire pressure baseline: calibrates on next ride` |
| `values-de` | `Reifendruck-Basiswert: kalibriert sich bei nächster Fahrt` |
| `values-es` | `Referencia de presión: se calibra en la próxima salida` |
| `values-fr` | `Base de pression : calibrée lors de la prochaine sortie` |
| `values-it` | `Base pressione: si calibra alla prossima uscita` |
| `values-ja` | `空気圧基準値: 次回のライドで自動校正されます` |
| `values-nl` | `Bandenspanning-basiswaarde: kalibreert bij volgende rit` |
| `values-pl` | `Baza ciśnienia: skalibruje się podczas następnej jazdy` |
| `values-pt` | `Base de pressão: calibra no próximo treino` |

---

## 2. Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Net-new `REQ-SEN-036`, refining `REQ-TRK-050` (`ATT-4880`), `REQ-SEN-030` (`ATT-7753`), `REQ-SEN-033` (`ATT-8422`), and `REQ-SEN-034` (`ATT-8421`).
2. **Historical Origin & Commit Trace**: `e7cc0f39` (`ATT-4880`), `a5665f9a`/`d68b61ed` (`ATT-7753`), `00549967` (`ATT-8422`), `fd9ae6ea` (`ATT-8421`).
3. **Root Reason for Existing Formulation**: Early iTPMS copied nominal `CALIBRATION_FACTOR` on reset because workout-end `Devices.db` baseline learning did not exist yet; dual-wheel ratio alerting assumed wheels were already calibrated.
4. **Preservation of Core Invariants**: All gating/alert thresholds unchanged; `CALIBRATION_FACTOR` and hardware wheel accumulators unchanged; existing calibrated users (`baseline > 0` or latest `SOURCE_GNSS_AUTO`) experience zero re-calibration; `Devices.db` v17 & `Equipment.db` v5 schemas unchanged; `REQ-UI-2799.2` draft Save/Cancel/rotation preserved; `TST-SEN-034.2` GPS-free dual-wheel isolation preserved.

---

## 3. Acceptance Criteria (Given-When-Then)
* **AC-1 (Ride #1 Suppression & Persistence)**: *Given* 1 or 2 newly paired wheel sensors (`baselineCircumference == 0.0`, no `SOURCE_GNSS_AUTO` history), *When* recording Ride #1 (even with simulated >= 1% ratio/circumference drop), *Then* zero `LowPressure`/`SlowPuncture`/`FrontPuncture`/`RearPuncture` alerts fire, while locked `startCircumferenceMeters` is persisted to `Devices.db` (`baselineCircumference`) and `WheelCircumferenceHistory` (`SOURCE_GNSS_AUTO`) at workout completion.
* **AC-2 (Reset Arms Silent Learning)**: *Given* a new or calibrated wheel sensor with nominal `wheelCircumference = 2136 mm`, *When* tapping Reset Baseline in `EditDeviceDialog` (and saving) or `EditEquipmentDialog`, *Then* `Devices.db` stores `-1.0` (no nominal `SOURCE_MANUAL_RESET` spike), UI displays `devices_wheel_baseline_pending`, Ride #1 suppresses all alerts without backfilling old history, and workout end persists the true loaded GNSS rolling circumference.
* **AC-3 (Subsequent Rides, Mixed Pair & Legacy Upgrade)**: *Given* sensors with persisted `baselineCircumference > 0.0` (or legacy `0.0` + latest `SOURCE_GNSS_AUTO` history), *When* genuine low pressure (`>= 0.6%`) or puncture (`>= 1.0%` single / `>= 0.8%` dual) occurs, *Then* alerts fire normally without overwriting the calibrated baseline; and *Given* a mixed pair (Front calibrated, Rear uncalibrated), *Then* dual-wheel alerts stay suppressed while Front single-wheel GNSS alerts still fire.

---

## 4. Test Specification & Traceability Matrix (`TST-SEN-036`)
| Test Case | Scope & Concrete Assertions | Target Test Suite(s) | Requirement | Status |
| :--- | :--- | :--- | :--- | :--- |
| `TST-SEN-036.1` | `IndirectTpmsEstimator`: `baseline == 0.0` / `-1.0` / `NaN` still locks `isStartLocked` & `startCircumferenceMeters` at `2.0 km` while suppressing `LowPressure` & `SlowPuncture`; calibrated `> 0.0` fires both normally | `IndirectTpmsEstimatorTest` | `REQ-SEN-036.1` | Verified |
| `TST-SEN-036.2` | `DualWheelTpmsEstimator` (`isCalibrated = false` returns `null` with zero CUSUM drift; `resetSession()` preserves `isCalibrated`) + `BANALServiceRepositoryItpmsWiringTest` (uncalibrated pair & mixed pair suppress dual alerts while calibrated single wheel still alerts; GPS-free calibrated pair hydrates baselines without populating `perDeviceItpmsEstimators`) | `DualWheelTpmsEstimatorTest`, `BANALServiceRepositoryItpmsWiringTest` | `REQ-SEN-036.2` | Verified |
| `TST-SEN-036.3` | `stopTracking()` sequence (`lock -> clearBreadcrumbs() -> clearBreadcrumbs() -> persistConvergedCircumferences()`) persists learned `startCircumferenceMeters` (`0.5..4.0 m`) to `Devices.db` + notifies `DeviceDataRepository` without cold-creating `INSTANCE` (even unlinked); `READY -> TRACKING` clears unconsumed stale buffer; already-calibrated `> 0.0` baseline is NOT overwritten | `BANALServiceRepositoryItpmsWiringTest`, `BANALServiceRepositoryMultiWheelTpmsTest` | `REQ-SEN-036.3` | Verified |
| `TST-SEN-036.4` | Reset writes `-1.0` in `DevicesDatabaseManager`, `DeviceDataRepository`, `EditDeviceViewModel` (draft/rotation/Cancel/Save, zero nominal `SOURCE_MANUAL_RESET`), and `EquipmentViewModel` (wheel-capable sensors ONLY; HRM/cadence/radar untouched); mid-ride reset clears `isStartLocked`/pending-buffer/`dualWheelTpmsEstimator` so freshly pumped tire re-locks 2.0 km; legacy `0.0` + latest `SOURCE_GNSS_AUTO` backfills once while `-1.0` / latest `SOURCE_MANUAL_RESET` do NOT | `DevicesDatabaseManagerTest`, `BANALServiceRepositoryItpmsWiringTest`, `EditDeviceWheelCircumferenceTest`, `EditDeviceDialogDraftLocaleRotationTest`, `EquipmentViewModelLifecycleTest` | `REQ-SEN-036.4` | Verified |
| `TST-SEN-036.5` | `WheelCircumferenceSection` displays `devices_wheel_baseline_pending` for `null`/`0.0`/`-1.0`/`NaN`/`Infinity` (zero `IllegalArgumentException`) and `devices_wheel_baseline_format` for finite `> 0.0`, Light/Dark/`de` `Rule 8.5` PNG capture, 9-locale `TranslationParityTest`, and LoC/ABI/SWE.3/SYS.2 contracts | `EditDeviceWheelCircumferenceTest`, `TranslationParityTest`, `ArchitectureConformanceContractTest`, `InterfaceSignatureDriftContractTest`, `DetailedDesignParityContractTest`, `SourceTextReadingAuditContractTest`, `SystemLiveTrackingRequirementsContractTest` | `REQ-SEN-036.5` | Verified |
