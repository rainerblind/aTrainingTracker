# Stage 3: Implementation Plan - ATT-10035: Persist Partial iTPMS Wheel Circumference Calibration Blocks Across Short Rides (Rev 1)

**Ticket**: `ATT-10035` (`3 SP`, `Verbesserung`, `tier-a`) | **Parent Epic**: `ATT-166` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-03_03_Nacht` | **Branch**: `feature/ATT-10035` (base `2d22067c`) | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-04  
**Requirement Mapping**: `REQ-SEN-041` (`REQ-SEN-041.1`–`.4`) | **Test Mapping**: `TST-SEN-041` (`TST-SEN-041.1`–`.4`) | **Gate 3 Subtask**: `ATT-10049`

---

## 1. Architecture, Thread-Safety, Lifecycle Ordering & LoC Budgets (`SWE.2` / `SWE.3`)
* **Locale-Safe Pure-JVM Codec + Exact-Key `SharedPreferences` Store (`ItpmsCalibrationCarryOverStore.kt`, `REQ-SEN-041.2`)**:
  * Dedicated `Context.MODE_PRIVATE` `SharedPreferences` (`"itpms_calibration_carryover"`), zero SQLite migrations (`Devices.db` v18 & `Equipment.db` v5 untouched), zero DataStore `filesDir` hazards (`§5.5`), zero `org.json` stubs (`§5.1`).
  * Key: `"carryover_${deviceId}_${equipmentId}"` (`deviceId > 0L && equipmentId > 0L`). `clearForDevice`/`clearForEquipment` parse exact 3-token keys (`split('_')`: `parts.size == 3 && parts[0] == "carryover"`, exact `Long` equality on `parts[1]`/`parts[2]` — zero `1` vs `10` or `3` vs `13` collisions) and delete in one atomic `Editor.apply()` batch.
  * Codec: `"v1|<updatedAtMs>|<c0>:<w0>,<c1>:<w1>,..."` serializing Doubles strictly via `Double.toString()` (never default-locale `String.format`, preventing `de_DE` decimal-comma collisions). `load()` enforces `updatedAtMs > 0L`, `nowMs - updatedAtMs <= TTL_MS` (`14 days` = `1_209_600_000L` ms), and finite ranges (`c in 0.5..4.0`, `w > 0.0`), removing stale/corrupt keys. `save()` removes the key when filtered valid blocks are empty. Thread-safe (`ioLock`) and `runCatching`-guarded.
* **Idempotent Export & Prepend-Safe Restore (`IndirectTpmsEstimator.kt`, `REQ-SEN-041.1`)**:
  * Adds nested `data class CalibrationBlock(val circumferenceMeters: Double, val weight: Double)` and `private var hasRestoredCarryOver: Boolean = false` (reset in `resetSession()`).
  * `exportPartialCalibrationBlocks()` returns completed `250 m` blocks with `ATT-10034` accuracy weights in chronological oldest->newest ring order when `!isStartLocked && calibrationBlockCount > 0`, dropping `< 250 m` in-progress tails.
  * `restorePartialCalibrationBlocks(blocks)` is strictly a **no-op when `isStartLocked || hasRestoredCarryOver`**, filters invalid entries, sets `hasRestoredCarryOver = true`, prepends valid carry-over chronologically before any current-ride blocks (`takeLast(MAX_CALIBRATION_BLOCKS)`), leaves `totalCalibrationBlocksCompleted` unchanged (current-ride new-block count only), and calls `evaluateCalibrationConfidence(allowLock = totalCalibrationBlocksCompleted > 0)` (preventing phantom instant locks at `0 m` of Ride #2).
* **Stop-Order Resilience, Deduped Async Restore & Scoped Resets (`ItpmsSessionCoordinator.kt`, `BANALServiceRepository.kt`, `REQ-SEN-041.3`)**:
  * `clearSession()` and `onTrackingStarted()` BOTH increment `sessionGeneration` and clear `restoredOrPendingCarryOverDevices` (also cleared in `configureForTesting()`, explicit reset/clear, and removed on IO failure/cancellation) so the 3 restore triggers (`onTrackingStarted`, `onActiveEquipmentResolved`, first GNSS tick) never double-load a device in one session. `onActiveEquipmentResolved(resolvedEqId)` is a strict no-op when `resolvedEqId == null || resolvedEqId <= 0L` or known/active device IDs are empty (`§5.5`).
  * `clearSession()` snapshots unlocked estimators with `totalCalibrationBlocksCompleted > 0` into `pendingPartialBlocksPerDevice` before `resetSession()` (idempotent across duplicate `clearBreadcrumbs()`; locked `deviceId` removed). `discardPendingPersist()` wipes both `pendingPersistPerDevice` and `pendingPartialBlocksPerDevice` on `onTrackingAborted()`, `resetTrackingStateOnAbort()`, `!TrackerService.isRunning()`, and fresh `startTracking()`.
  * `persistConvergedCircumferences()` (from `PostWorkoutFinalizer` Stage 7a): locked devices persist history + baseline & call `carryOverClearPair(devId, resolvedEqId)`; unlocked devices with new blocks call `carryOverSaver(devId, resolvedEqId, blocks, timestampMs)` (0 premature history/baseline; skipped if `resolvedEqId == null`).
  * Async IO restore checks **all three** generations under `itpmsLock`: `sessionGeneration`, `explicitResetGenerations[deviceId]`, and `explicitEquipmentResetGenerations[eqId]` (unaffected by routine initial baseline loads). Acyclic lock order: `itpmsLock` (in-memory only) -> IO & `emitTpmsAlert` strictly outside `itpmsLock`.
* **Cold-Safe, IO-Confined & Bike-Scoped Invalidation (`DeviceDataRepository.kt`, `EquipmentViewModel.kt`, `EquipmentRepository.kt`, `REQ-SEN-041.4`)**:
  * `DeviceDataRepository.resetTirePressureBaseline()` (on `ioDispatcher`), `updateDevice()` gated strictly on `(originalState.isPaired && !finalState.isPaired) || (originalState.baselineCircumference != finalState.baselineCircumference && (finalState.baselineCircumference ?: 0.0) <= 0.0)` (never wiping on unrelated device renames!), and `deleteDevice()` running `ItpmsCalibrationCarryOverStore.clearForDevice()` inside `withContext(ioDispatcher)` (never on `mainDispatcher`) call `BANALServiceRepository.getExistingInstanceOrNull()?.onItpmsDeviceUnpairedOrDeleted(deviceId)`.
  * `EquipmentViewModel.resetCircumferenceBaseline()` & `EquipmentRepository.deleteEquipment()` call `clearForEquipment(context, equipmentId)` + `BANALServiceRepository.getExistingInstanceOrNull()?.onItpmsEquipmentCarryOverCleared(equipmentId)`. Inside `ItpmsSessionCoordinator.onEquipmentCarryOverCleared(equipmentId)`: always bump `explicitEquipmentResetGenerations[equipmentId]`, and clear live in-memory estimators / pending carry-over **only when `activeEquipmentIdProvider() == equipmentId`** (isolating active Bike A rides from Bike B resets/deletes). SWE.3 `banal_service.md` updated in Stage 4 (`REQ-PRO-114`).

| Target Production File (`app/src/main/java/...`) | Current LoC | Target LoC Cap | Change Summary |
| :--- | :---: | :---: | :--- |
| `com/atrainingtracker/banalservice/tpms/ItpmsCalibrationCarryOverStore.kt` | 0 | <= 180 | SharedPreferences `(deviceId, equipmentId)` store, `Double.toString()` `v1` codec, exact 3-token key parse, 14-day TTL, empty-save delete |
| `com/atrainingtracker/banalservice/tpms/IndirectTpmsEstimator.kt` | 521 | <= 590 | `CalibrationBlock`, `hasRestoredCarryOver` idempotency guard, chronological export, prepend-safe restore with `allowLock = totalCalibrationBlocksCompleted > 0` |
| `com/atrainingtracker/trainingtracker/repositories/ItpmsSessionCoordinator.kt` | 465 | <= 615 | `pendingPartialBlocksPerDevice`, `restoredOrPendingCarryOverDevices`, 3 generation guards (`session`/`device`/`equipment`), bike-scoped `onEquipmentCarryOverCleared` |
| `com/atrainingtracker/trainingtracker/repositories/BANALServiceRepository.kt` | 1318 | <= 1355 | Wire `activeEquipmentIdProvider`, idle-safe `onActiveEquipmentResolved()`, `onItpmsDeviceUnpairedOrDeleted()`, `onItpmsEquipmentCarryOverCleared()`, test hook |
| `com/atrainingtracker/banalservice/ui/devices/devicedata/DeviceDataRepository.kt` | 928 | <= 955 | Clear device carry-over in `resetTirePressureBaseline()`, strictly gated `updateDevice()` (unpair / explicit reset), and `withContext(ioDispatcher)` in `deleteDevice()` |
| `com/atrainingtracker/trainingtracker/ui/equipment/EquipmentViewModel.kt` | 542 | <= 555 | Clear equipment carry-over in `resetCircumferenceBaseline()` + bike-scoped in-memory notify |
| `com/atrainingtracker/trainingtracker/repositories/EquipmentRepository.kt` | 379 | <= 395 | Clear equipment carry-over in `deleteEquipment()` + bike-scoped in-memory notify |

---

## 2. UI Consistency (`docs/design_guidelines.md`), Upgrade-Path (§5.6), Invariants & Rollback
* **UI / Upgrade / Rollback**: `0` UI/string changes (`Localization Parity: N/A`). Zero DB migrations (`Devices.db` v18, `Equipment.db` v5). Single atomic commit on `feature/ATT-10035` enables clean revert.
* **Preserved Invariants**: `Devices.db == 18`, `Equipment.db == 5`, `REQ-UI-2799.2` Cancel draft isolation, `REQ-SEN-036.4` silent `-1.0` reset, `REQ-SEN-038.2` abort/`!TrackerService.isRunning()` discard, 0-arg `clearBreadcrumbs()` & `IF-SWE-03` ABIs, Phase 2 `0.6%`/`1.0%` thresholds, `§5.5` isolation, and strict Code Lock (`Rule 4.1`: zero `app/src/` edits prior to `check-gate ATT-10049` returning `0`).

---

## 3. Atomic Stage 4 Implementation Sequence & Verification
* **Step 0 (`Rule 4.1`)**: Confirm `python3 tools/jira_util.py check-gate ATT-10049` returns `GATE_PASSED` (`exit 0`).
* **Step 1 (`REQ-SEN-041.1`)**: Update `IndirectTpmsEstimator.kt`: `CalibrationBlock`, `hasRestoredCarryOver`, chronological `exportPartialCalibrationBlocks()`, and idempotent prepend-safe `restorePartialCalibrationBlocks()` with `allowLock = totalCalibrationBlocksCompleted > 0`.
* **Step 2 (`REQ-SEN-041.2`)**: Create `ItpmsCalibrationCarryOverStore.kt`: `"itpms_calibration_carryover"` prefs, `Double.toString()` `v1` codec, exact 3-token key parser, `updatedAtMs > 0L` & `14-day` TTL auto-prune, empty-save removal, `ioLock` + `runCatching`.
* **Step 3 (`REQ-SEN-041.3`)**: Wire `ItpmsSessionCoordinator.kt` & `BANALServiceRepository.kt`: `pendingPartialBlocksPerDevice`, `restoredOrPendingCarryOverDevices`, 3-generation guards, `clearSession()`/`onTrackingStarted()` generation bumps, idle-safe `onActiveEquipmentResolved()`, abort discard, post-finalization persist/clear, and active-bike-scoped `onEquipmentCarryOverCleared()`.
* **Step 4 (`REQ-SEN-041.4`)**: Wire `DeviceDataRepository.kt` (strictly gated `updateDevice`, `withContext(ioDispatcher)` in `deleteDevice`, `resetTirePressureBaseline`), `EquipmentViewModel.kt`, and `EquipmentRepository.kt`; update SWE.3 `banal_service.md` & `docs/system/` filename grounding (`Rule 8.7`).
* **Step 5 (`TST-SEN-041.1`–`.4`)**: Add `ItpmsCalibrationCarryOverStoreTest.kt`, extend `IndirectTpmsEstimatorTest`, `BANALServiceRepositoryItpmsWiringTest`, `PostWorkoutFinalizerItpmsTest`, `EditDeviceWheelCircumferenceTest`, and `EquipmentViewModelTest` (incl. double-restore idempotency, unrelated device rename preservation, and Bike B reset/delete isolation during Bike A ride); run locked incremental Gradle (`Rule 7.5`):
  ```bash
  ./gradlew :app:testDebugUnitTest --rerun \
    --tests "com.atrainingtracker.banalservice.tpms.*" \
    --tests "com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository*Test" \
    --tests "com.atrainingtracker.trainingtracker.tracker.PostWorkoutFinalizer*Test" \
    --tests "com.atrainingtracker.banalservice.ui.devices.editdevice.EditDeviceWheelCircumferenceTest" \
    --tests "com.atrainingtracker.trainingtracker.ui.equipment.*" \
    --tests "*InterfaceSignatureDriftContractTest" --tests "*ArchitectureConformanceContractTest" \
    --tests "*DetailedDesignParityContractTest" --tests "*SystemLiveTrackingRequirementsContractTest" \
    :app:detekt :app:assembleDebug
  ```

---

## 4. Requirement-to-Step & Test Traceability Matrix
| Requirement | Plan Step(s) | Target File(s) | Test Case | Test Suite(s) |
| :--- | :---: | :--- | :---: | :--- |
| `REQ-SEN-041.1` | Steps 1, 5 | `IndirectTpmsEstimator.kt` | `TST-SEN-041.1` | `IndirectTpmsEstimatorTest` |
| `REQ-SEN-041.2` | Steps 2, 5 | `ItpmsCalibrationCarryOverStore.kt` | `TST-SEN-041.2` | `ItpmsCalibrationCarryOverStoreTest` |
| `REQ-SEN-041.3` | Steps 3, 5 | `ItpmsSessionCoordinator.kt`, `BANALServiceRepository.kt` | `TST-SEN-041.3` | `BANALServiceRepositoryItpmsWiringTest`, `PostWorkoutFinalizerItpmsTest` |
| `REQ-SEN-041.4` | Steps 4, 5 | `DeviceDataRepository.kt`, `EquipmentViewModel.kt`, `EquipmentRepository.kt`, `banal_service.md` | `TST-SEN-041.4` | `ItpmsCalibrationCarryOverStoreTest`, `BANALServiceRepositoryItpmsWiringTest`, `EditDeviceWheelCircumferenceTest`, `EquipmentViewModelTest`, Governance Contracts |
