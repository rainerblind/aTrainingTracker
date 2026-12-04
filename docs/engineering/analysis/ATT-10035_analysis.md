# Stage 1: Problem Domain & Root Cause Analysis - ATT-10035: Persist Partial iTPMS Wheel Circumference Calibration Blocks Across Short Rides

**Ticket**: `ATT-10035` (`3 SP`, `Verbesserung`, `tier-a`) | **Parent Epic**: `ATT-166` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-03_03_Nacht` | **Branch**: `feature/ATT-10035` (base `2d22067c`) | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-04

---

## 1. Problem Domain, Gap Analysis & Live Codebase Audit
Forensic audit of the freshly merged `ATT-10034` iTPMS pipeline on `sprint/2026-12-03_03_Nacht` confirmed why short rides (`< 2,000 m` gated straight distance) never complete Phase 1 calibration:
1. **Unconditional Session Wipe Before Lock (`IndirectTpmsEstimator.kt:176-185`, `ItpmsSessionCoordinator.kt:285-295`)**:
   * `IndirectTpmsEstimator` requires `>= 8` completed `250 m` accuracy-weighted blocks (`MIN_CALIBRATION_BLOCKS = 8`, Kish `n_eff >= 6.0`, two-sided 95% Student-t CI `r_95 <= 0.20%`) before setting `isStartLocked = true`.
   * On workout stop, `TrainingApplication.stopTracking()` (`:1908`) invokes `BANALServiceRepository.clearBreadcrumbs()` (`:815-826`) -> `ItpmsSessionCoordinator.clearSession()` (`:285-295`), which snapshots **only locked** estimators (`snapshotLockedEstimatorsLocked`) and calls `est.resetSession()`, discarding all `1..7` completed `250 m` blocks (`calibrationBlocks` + `calibrationBlockWeights`).
   * Across 6 real Pixel 10 commutes (`0.85 km`–`2.35 km`, ~11 km combined), short rides never accumulate `8` straight gated blocks in a single ride, leaving `WheelCircumferenceHistory` empty and `Devices.db.baselineCircumference == 0.0`.
2. **Existing Persistence & Invalidation Touchpoints Verified**:
   * **Normal Finalization**: `PostWorkoutFinalizer.kt:403-418` calls `BANALServiceRepository.persistConvergedCircumferences(targetEquipmentId, System.currentTimeMillis())` **after** Stage 5 clustering resolves `targetEquipmentId` (and after `clearBreadcrumbs()` ran on main thread during `stopTracking()`).
   * **Aborted / Idle Stops**: `TrainingApplication.onTrackingAborted()` (`:1931`), `resetTrackingStateOnAbort()` (`:1920`), `stopTracking()` when `!TrackerService.isRunning()` (`:1908`), and fresh `startTracking()` (`:1745`) all call `discardPendingItpmsSnapshot()` -> `ItpmsSessionCoordinator.discardPendingPersist()` without invoking `PostWorkoutFinalizer`.
   * **Baseline Resets**: `EditEquipmentDialog` -> `EquipmentTabsScreen:325` -> `EquipmentViewModel.resetCircumferenceBaseline(equipmentId)` (`:392-411`) calls `DeviceDataRepository.resetTirePressureBaseline(deviceId, null)`; `EditDeviceDialog` -> `EditDeviceViewModel.saveChanges()` (`:690`) calls `DeviceDataRepository.resetTirePressureBaseline(id, circumferenceMm)` (preserving `REQ-UI-2799.2` draft-cancel isolation); `DeviceDataRepository` (`:673`) emits `baselineCircumferenceChanged(deviceId)` collected by `BANALServiceRepository` (`:420`).
   * **Device/Equipment Deletion & Unpair**: `DeviceDataRepository.deleteDevice(deviceId)` (`:690`), `DeviceDataRepository.updateDevice()` on `isPaired: true -> false` (`:545-552`), and `EquipmentRepository.deleteEquipment(equipmentId)` (`:234`).

---

## 2. Independent Peer Review & Verification (4-Augen-Prinzip — Rules 69 & 70)
Independent audit against live `sprint/2026-12-03_03_Nacht` uncovered **5 critical subtleties** beyond the ticket summary:
1. **Must Persist `ATT-10034` Per-Block Accuracy Weights Alongside Block Values (`IndirectTpmsEstimator.kt:148-150, 337-390`)**:
   * `ATT-10034` (`REQ-SEN-040.1`) stores paired `(calibrationBlocks[i], calibrationBlockWeights[i])` where `w_i = 1 / max(meanAcc_i, 3.0)^2`. Carrying over values without weights would corrupt `ATT-10034` reliability-weighted `SE_w` and Kish `n_eff`. Both `(circumferenceMeters, weight)` pairs MUST be serialized in chronological ring order, strictly excluding any in-progress `< 250 m` segment (`currentBlockDistanceMeters`).
2. **Stop-Order Race (`clearBreadcrumbs()` Before `PostWorkoutFinalizer`) & Duplicate `READY` Broadcasts (`TrainingApplication.java:1884-1908, 1948`)**:
   * Because `clearBreadcrumbs()` runs *before* `PostWorkoutFinalizer` (and may fire 2–3× per stop), `clearSession()` MUST snapshot unlocked estimators' partial blocks into an in-memory `pendingPartialBlocksPerDevice` map (preserving across duplicate calls, just like `pendingPersistPerDevice`), `discardPendingPersist()` MUST wipe it on abort/`!TrackerService.isRunning()`, and ONLY `persistConvergedCircumferences()` (from `PostWorkoutFinalizer`) writes to SharedPreferences using the post-cluster `resolvedEqId`.
3. **Zero-New-Block Rides Must Not Refresh the 14-Day TTL Timestamp**:
   * `restorePartialCalibrationBlocks()` MUST NOT increment `totalCalibrationBlocksCompleted` (current-ride counter). A subsequent indoor or `< 250 m` ride (`totalCalibrationBlocksCompleted == 0`) MUST NOT overwrite `updatedAtMs`, ensuring the `14-day` TTL strictly measures age since the **last newly recorded block**.
4. **Cold-App Settings Reset/Delete Without `BANALServiceRepository` Instantiation & Async Restore Race (`§5.5`)**:
   * If a user resets baseline or deletes/unpairs a device/bike in Settings before `BANALServiceRepository` is instantiated, relying solely on `baselineCircumferenceChanged` collection would leave stale SharedPreferences behind. Clearing MUST execute directly in `DeviceDataRepository` / `EquipmentViewModel` / `EquipmentRepository` via `ItpmsCalibrationCarryOverStore` AND notify `BANALServiceRepository.getExistingInstanceOrNull()` (never cold-instantiating the singleton).
   * In `ItpmsSessionCoordinator`, async IO carry-over restore MUST prepend older carry-over blocks chronologically before any Ride #2 blocks already completed (`takeLast(32)`), gated on `sessionGeneration` + a dedicated `explicitResetGenerations[deviceId]` (NOT `baselineLoadGenerations`, which also bumps on normal initial baseline loads!).
5. **Pure-JVM Serialization Without `org.json` / DataStore Singleton Hazards (`Coding Standards §5.1, §5.5`)**:
   * Dedicated `Context.MODE_PRIVATE` `SharedPreferences` (`"itpms_calibration_carryover"`) with versioned pure-JVM string encoding (`"v1|<updatedAtMs>|<c0>:<w0>,..."`) avoids both `org.json` JVM stubs and Jetpack DataStore `filesDir` async `UncaughtExceptionsBeforeTest` crashes while keeping `Devices.db` (`v18`) and `Equipment.db` (`v5`) completely untouched.

---

## 3. Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Net-new `REQ-SEN-041`, refining `REQ-SEN-036.3`/`.4`, `REQ-SEN-038.2`, `REQ-SEN-039.2`, and `REQ-SEN-040.1`/`.4` (`docs/requirements/req_tracking_cockpit_part3.md`).
2. **Historical Origin & Commit Trace**: `164a2247` (`ATT-9948`), `a91132b3` (`ATT-9951`), `8d6b5e9e` (`ATT-9989`), `4cd4605c` (`ATT-10034`).
3. **Root Reason for Existing Formulation**: `ATT-9948`/`ATT-9951` intentionally cleared `IndirectTpmsEstimator` on every ride boundary to prevent stale pre-reset or aborted-ride state from leaking into subsequent rides before `ATT-9989`/`ATT-10034` introduced strict `>= 8`-block (`2,000 m`) Student-t CI gating.
4. **Preservation of Core Invariants**: Preserves `Devices.db` v18 & `Equipment.db` v5 (zero schema migrations), `REQ-SEN-036.4` silent `-1.0` reset, `REQ-UI-2799.2` `EditDeviceDialog` Cancel draft isolation, `REQ-SEN-038.2` abort/idle snapshot discard, `REQ-SEN-039`/`REQ-SEN-040` `250 m` block / accuracy-weighted `0.20%` CI / `0.6%` low-pressure / `1.0%` CUSUM thresholds, 0-arg `clearBreadcrumbs()` & `IF-SWE-03` `onGatedStep(Double, Double)` ABIs, and 9-locale UI strings (`0` changes).

---

## 4. Scope Bounding & Complexity Assessment (`ATT-1250`, `REQ-PRO-029`)
* **In Scope (`3 SP`, `tier-a` — cohesive, no split needed)**: `ItpmsCalibrationCarryOverStore.kt` (SharedPreferences keyed strictly by `(deviceId, equipmentId)`, 14-day TTL, versioned block+weight codec), `IndirectTpmsEstimator` chronological export/restore helpers, `ItpmsSessionCoordinator` & `BANALServiceRepository` carry-over snapshot/restore/persist/clear lifecycle with abort exclusion, and invalidation hooks on baseline reset (`EditEquipmentDialog`/`EditDeviceDialog`), device unpair/delete, and equipment delete.
* **Out of Scope**: SQLite schema migrations (`Devices.db` v18 / `Equipment.db` v5), Phase 2 CUSUM / `0.6%` threshold changes, and `WheelCircumferenceHistoryChart` UI redesign.

---

## Change Impact Analysis
* **Affected Requirements**: Adds `REQ-SEN-041` (`.1`–`.4`) & `TST-SEN-041` (`.1`–`.4`) in `req_tracking_cockpit_part3.md` / `tst_tracking_cockpit_part2.md`, refining `REQ-SEN-036`, `REQ-SEN-038`, `REQ-SEN-039`, `REQ-SEN-040`. **SYS.2/SYS.3 Impact (`REQ-PRO-131.4`)**: Zero new external sensors, RF profiles, HAL/FGS permissions, or cloud APIs; links `REQ-SEN-041` under `SYSREQ-TRK-004` & `SYSREQ-TRK-010` in `sysreq_live_tracking.md` and `system_software_traceability.md`.
* **Affected Architecture Elements**: New `ItpmsCalibrationCarryOverStore.kt` (`banalservice/tpms/`); updates to `IndirectTpmsEstimator.kt`, `ItpmsSessionCoordinator.kt`, `BANALServiceRepository.kt`, `DeviceDataRepository.kt`, `EquipmentViewModel.kt`, `EquipmentRepository.kt`, plus SWE.3 `docs/architecture/detailed_design/banal_service.md`. Zero edits to `PostWorkoutFinalizer.kt`, `TrackerService.java`, `DevicesDatabaseManager.java`, `EquipmentDbHelper.java`, `WorkoutRepository.kt`, UI composables, or `strings*.xml`.
* **Verification Impact & Test Surface**: New `ItpmsCalibrationCarryOverStoreTest` (Robolectric `SharedPreferences` + pure-JVM codec/TTL/corruption/prefix-suffix clear), extended `IndirectTpmsEstimatorTest`, `BANALServiceRepositoryItpmsWiringTest`, `PostWorkoutFinalizerItpmsTest`, `DeviceDataRepository` / `EquipmentViewModel` invalidation tests, plus ABI/LoC/SWE.3/governance contract suites.
* **Risk Assessment & Invariants**: **HIGH (`tier-a`)** — cross-ride persistent state feeding safety-adjacent tire pressure calibration with concurrent async IO and lifecycle races. Mitigated by `(deviceId, equipmentId)` isolation, `14-day` TTL, explicit-reset generation guards, aborted-ride exclusion via `discardPendingPersist()`, zero DB migrations, and mandatory Gate 3 review before any `app/src/` edits.
