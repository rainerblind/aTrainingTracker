# Stage 2: Requirement & Test Specification - ATT-10035: Persist Partial iTPMS Wheel Circumference Calibration Blocks Across Short Rides (Rev 1)

**Ticket**: `ATT-10035` (`3 SP`, `Verbesserung`, `tier-a`) | **Parent Epic**: `ATT-166` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-03_03_Nacht` | **Branch**: `feature/ATT-10035` (base `2d22067c`)  
**Requirement Mapping**: `REQ-SEN-041` (`REQ-SEN-041.1`–`.4`) | **Test Spec ID**: `TST-SEN-041` (`TST-SEN-041.1`–`.4`)  
**Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-04

---

## 1. Requirement Specification (`REQ-SEN-041`)

### 1.1 Attributes
* **Priority**: High | **Type**: Functional | **Verification Method**: Unit, Integration
* **System Requirement(s)**: `SYSREQ-TRK-004`, `SYSREQ-TRK-010`
* **Implementation**: `ItpmsCalibrationCarryOverStore.kt`, `IndirectTpmsEstimator.kt`, `ItpmsSessionCoordinator.kt`, `BANALServiceRepository.kt`, `DeviceDataRepository.kt`, `EquipmentViewModel.kt`, `EquipmentRepository.kt`
* **Localization Parity**: `N/A - 0 UI string additions or edits across all 9 locales (values, de, es, fr, it, ja, nl, pl, pt)`

### 1.2 Normative Clauses
1. **Chronological Accuracy-Weighted Block Export & Idempotent Prepend-Safe Restore (`REQ-SEN-041.1`)**:
   * `IndirectTpmsEstimator` **SHALL** expose `CalibrationBlock(circumferenceMeters: Double, weight: Double)`, `exportPartialCalibrationBlocks(): List<CalibrationBlock>`, and `restorePartialCalibrationBlocks(blocks: List<CalibrationBlock>): TpmsAlertResult?` backed by per-session `hasRestoredCarryOver: Boolean` (reset in `resetSession()`).
   * `exportPartialCalibrationBlocks()` **SHALL** return completed `250 m` blocks with `ATT-10034` accuracy weights `w_i` in chronological oldest-to-newest ring order strictly when `!isStartLocked && calibrationBlockCount > 0`, excluding any in-progress `< 250 m` tail.
   * `restorePartialCalibrationBlocks(blocks)` **SHALL** be a no-op when `isStartLocked || hasRestoredCarryOver`, filter invalid entries (`c !in 0.5..4.0 || w <= 0.0`), set `hasRestoredCarryOver = true`, prepend valid carry-over chronologically before any current-ride blocks (capped to newest `MAX_CALIBRATION_BLOCKS = 32`), preserve `totalCalibrationBlocksCompleted` strictly as the current-session new-block count (zero-new-block rides never refresh TTL), and evaluate confidence with `allowLock = totalCalibrationBlocksCompleted > 0` (preventing phantom instant lock at `0 m` of Ride #2).
2. **Locale-Safe Keyed `(deviceId, equipmentId)` Carry-Over Store & 14-Day TTL (`REQ-SEN-041.2`)**:
   * `ItpmsCalibrationCarryOverStore` **SHALL** persist carry-over blocks in dedicated `Context.MODE_PRIVATE` `SharedPreferences` (`"itpms_calibration_carryover"`, zero SQLite migrations to `Devices.db` v18 or `Equipment.db` v5) keyed strictly by `"carryover_<deviceId>_<equipmentId>"` (`deviceId > 0 && equipmentId > 0`).
   * Serialization **SHALL** use versioned pure-JVM encoding (`"v1|<updatedAtMs>|<c0>:<w0>,..."`) with `Double.toString()` (never default-locale `String.format`), `clearForDevice`/`clearForEquipment` **SHALL** parse exact 3-token keys (`split('_')`, exact `Long` match — zero `1` vs `10` or `3` vs `13` collisions), `load()` **SHALL** reject `updatedAtMs <= 0L`, age `> TTL_MS` (`14 days` = `1_209_600_000L` ms), or corrupt payloads (deleting invalid keys), and `save()` **SHALL** remove the key when filtered valid blocks are empty. All operations **MUST** be `ioLock`-synchronized and `runCatching`-guarded (`§5.1`, `§5.5`).
3. **Stop-Order Snapshot, Deduped Async Restore, Abort Exclusion & Post-Finalization Persist (`REQ-SEN-041.3`)**:
   * `ItpmsSessionCoordinator` **SHALL** increment `sessionGeneration` and clear `restoredOrPendingCarryOverDevices` in BOTH `clearSession()` and `onTrackingStarted()` (plus `configureForTesting()` and explicit resets; removed on IO failure/cancellation) so the 3 restore triggers never double-load the same device in one session. `onActiveEquipmentResolved(resolvedEqId)` **SHALL** be a no-op when `resolvedEqId == null || resolvedEqId <= 0L` or known/active device IDs are empty (`§5.5`).
   * `clearSession()` **SHALL** snapshot unlocked estimators with `totalCalibrationBlocksCompleted > 0` into `pendingPartialBlocksPerDevice` before `resetSession()` (preserving across duplicate `clearBreadcrumbs()` calls; removing locked devices). `discardPendingPersist()` (on `onTrackingAborted()`, `resetTrackingStateOnAbort()`, `!TrackerService.isRunning()`, and fresh `startTracking()`) **SHALL** discard `pendingPartialBlocksPerDevice` without disk writes.
   * During `PostWorkoutFinalizer` Stage 7a (`persistConvergedCircumferences()`): locked sensors persist `WheelCircumferenceHistory` (`SOURCE_GNSS_AUTO`) & `Devices.db.baselineCircumference` and clear `(deviceId, resolvedEqId)`; unlocked sensors with new blocks save under `(deviceId, resolvedEqId)` with `timestampMs` (zero premature history/baseline; skipped if `resolvedEqId == null`). Async IO restore **SHALL** validate `sessionGeneration`, `explicitResetGenerations[deviceId]`, and `explicitEquipmentResetGenerations[eqId]` under `itpmsLock`, emitting any alert outside `itpmsLock`.
4. **Cold-Safe, IO-Confined & Bike-Scoped Invalidation + Invariants (`REQ-SEN-041.4`)**:
   * Baseline reset via `EquipmentViewModel.resetCircumferenceBaseline()` or `DeviceDataRepository.resetTirePressureBaseline()` (preserving `REQ-UI-2799.2` `EditDeviceDialog` Cancel isolation), `DeviceDataRepository.updateDevice()` gated strictly on `(originalState.isPaired && !finalState.isPaired) || (originalState.baselineCircumference != finalState.baselineCircumference && (finalState.baselineCircumference ?: 0.0) <= 0.0)` (never wiping on unrelated device renames), `DeviceDataRepository.deleteDevice()` (running `clearForDevice` inside `withContext(ioDispatcher)`), and `EquipmentRepository.deleteEquipment()` **SHALL** immediately wipe persisted carry-over and notify `BANALServiceRepository.getExistingInstanceOrNull()` (zero cold instantiation).
   * `onEquipmentCarryOverCleared(equipmentId)` **SHALL** bump `explicitEquipmentResetGenerations[equipmentId]` and clear live in-memory estimators/pending carry-over strictly when `activeEquipmentIdProvider() == equipmentId` (never wiping active Bike A rides when Bike B is reset/deleted). Preserves `Devices.db` v18 & `Equipment.db` v5, Phase 2 thresholds, ABIs, SWE.3 `banal_service.md`, and LoC caps.

---

## 2. Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Net-new `REQ-SEN-041`, refining `REQ-SEN-036.3`/`.4`, `REQ-SEN-038.2`, `REQ-SEN-039.2`, and `REQ-SEN-040.1`/`.4`.
2. **Historical Origin & Commit Trace**: `164a2247` (`ATT-9948`), `a91132b3` (`ATT-9951`), `8d6b5e9e` (`ATT-9989`), `4cd4605c` (`ATT-10034`).
3. **Root Reason for Existing Formulation**: Unconditional `resetSession()` prevented cross-ride stale/aborted contamination prior to `ATT-9989`/`ATT-10034` introducing strict `8`-block Student-t CI gating.
4. **Preservation of Core Invariants**: `Devices.db` v18 & `Equipment.db` v5 unchanged, abort/`!TrackerService.isRunning()` discard preserved, `REQ-UI-2799.2` Cancel isolation preserved, Phase 2 thresholds & ABIs intact, `0` UI string changes.

---

## 3. Acceptance Criteria (Given-When-Then)
* **AC-1 (Short Ride #1 Persistence)**: *Given* an uncalibrated sensor accumulating `4` completed `250 m` blocks (`+ < 250 m` tail) during Ride #1 and stopping normally, *When* Ride #1 finalizes, *Then* exactly the `4` completed blocks (with accuracy weights) persist under `(deviceId, equipmentId)` with timestamp, `< 250 m` tail is dropped, and `0` premature history/baseline rows are written.
* **AC-2 (Ride #2 Accumulation, Lock & Clear)**: *Given* `4` carry-over blocks (`< 14 days` old) for `(deviceId, equipmentId)`, *When* Ride #2 starts on the same bike and accumulates `4` more clean `250 m` blocks (`<= 0.20%` CI), *Then* `IndirectTpmsEstimator` locks `startCircumferenceMeters`, persists `SOURCE_GNSS_AUTO` history & `Devices.db.baselineCircumference`, and clears carry-over (Bike A isolated from Bike B; repeated restore calls never duplicate blocks or trigger phantom `0 m` locks).
* **AC-3 (Baseline Reset & Bike-Scoped Invalidation)**: *Given* carry-over blocks, *When* resetting baseline in `EditEquipmentDialog` or saving reset in `EditDeviceDialog`, *Then* persisted & matching in-memory carry-over wipe immediately; unrelated device renames preserve carry-over; resetting/deleting Bike B never wipes an active Bike A ride.
* **AC-4 (14-Day TTL, Unpair/Delete & Abort Exclusion)**: *Given* carry-over `> 14 days` old, OR aborted/`!TrackerService.isRunning()` rides, OR unpaired/deleted devices or deleted bikes, *When* triggered or starting next ride, *Then* stale/aborted/orphaned carry-over is discarded/wiped (and zero-new-block rides never refresh TTL).
* **AC-5 (Zero SQLite Migrations)**: *Given* `Devices.db` v18 and `Equipment.db` v5, *When* deployed, *Then* `DB_VERSION` remains `18` and `5` with `0` migrations.

---

## 4. Test Specification & Traceability Matrix (`TST-SEN-041`)
| Test Case | Scope & Concrete Assertions | Target Test Suite(s) | Requirement | Status |
| :--- | :--- | :--- | :---: | :---: |
| `TST-SEN-041.1` | Chronological ring export (wrap-around, weights, `< 250 m` tail drop), **double-restore idempotency** (`hasRestoredCarryOver`, no phantom `0 m` lock), prepend-safe restore without bumping `totalCalibrationBlocksCompleted`, locked guard, and `4 + 4` cross-ride CI convergence | `IndirectTpmsEstimatorTest` | `REQ-SEN-041.1` | Planned |
| `TST-SEN-041.2` | `ItpmsCalibrationCarryOverStore` Robolectric `SharedPreferences` round-trip (`de_DE` locale-safe `Double.toString()`, `(deviceId, equipmentId)` Bike A/B isolation, exact 3-token key clear `1` vs `10` / `3` vs `13`), `14-day` TTL & `updatedAtMs <= 0L` expiry, corrupt payload & empty-save removal | `ItpmsCalibrationCarryOverStoreTest` | `REQ-SEN-041.2` | Planned |
| `TST-SEN-041.3` | End-to-end 2-ride flow (duplicate `clearBreadcrumbs()` -> save 4 -> Ride #2 deduped async restore + 4 -> lock, persist history + baseline, clear), **double-restore trigger dedup**, zero-new-block TTL non-refresh, abort/`!TrackerService.isRunning()` discard, idle `onActiveEquipmentResolved` no-op, and 3-generation race guards | `BANALServiceRepositoryItpmsWiringTest`, `PostWorkoutFinalizerItpmsTest` | `REQ-SEN-041.3` | Planned |
| `TST-SEN-041.4` | Baseline reset in `EquipmentViewModel` & `DeviceDataRepository` (Cancel isolation preserved), **unrelated device rename preserves carry-over**, **Bike B reset/delete isolation while riding Bike A**, `ioDispatcher` `deleteDevice` & unpair/delete wipe (zero cold-instantiation), `Devices.db == 18` / `Equipment.db == 5`, and governance contracts | `ItpmsCalibrationCarryOverStoreTest`, `BANALServiceRepositoryItpmsWiringTest`, `EditDeviceWheelCircumferenceTest`, `EquipmentViewModelTest`, Governance Contracts | `REQ-SEN-041.4` | Planned |
