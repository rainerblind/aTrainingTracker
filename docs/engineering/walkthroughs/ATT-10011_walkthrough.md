# Stage 5 Verification & Walkthrough — ATT-10011

**Ticket**: `ATT-10011` (`3 SP`, `Feature`, `tier-a`) | **Epic**: `ATT-8190` | **Target Release**: `V5.0.0`  
**Branch**: `feature/ATT-10011` (rebased onto `sprint/2026-12-04_03_Nacht` `21140302`) | **Gate 3**: `ATT-10070` (`Erledigt` / `GATE_PASSED`)  
**Traceability**: `REQ-FIL-075` (`.1`–`.4`) <-> `TST-FIL-075` (`.1`–`.4`) | **Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-10011/`](../test_evidence/tickets/ATT-10011/)

---

## 1. Implementation Summary
* **Virtual `STEP_LENGTH` & `VERTICAL_RATIO` Core (`AttFusedStepLengthEstimator.kt` `171/180`, `AttFusedStepLengthController.kt` `203/210`)**: Zero-allocation 3-sample causal `DoubleArray(3)` estimator enforcing `STEPS_PER_STRIDE = 2.0`, `BSportType.RUN`, `!isStationary`, `speedMps >= 1.2 m/s`, `cadence >= 65.0 strides/min` (`130 spm`), and raw `SL in 0.40..2.50 m` with immediate ring reset on suppression and `RunningDynamicsMath.deriveVerticalRatioPct(...)`. Leaf-locked (`slLock`) Rule-52 controller reads best active `CADENCE`/`VO` via `(value as? Number)?.toDouble()` (supporting `MySensor<Integer>` & `MySensor<Double>`), reads higher-priority non-self `STEP_LENGTH` (`ProxySensor.sourceSensor`, `DeviceType.canonical() != ATT_FUSED`) so native `RUN_SPEED` footpod `STEP_LENGTH` governs derived virtual `VERTICAL_RATIO` without shadowing `TrackerService`, evaluates post-`onNewLocation` authoritative `(mSpeed, mIsStationaryPinned)`, and immediately unregisters on every suppression/loss/decay/indoor/GPS-loss/sport-change/reset/`shutDown` hook symmetrically across `AttFusedDevice.kt` (`629/630`) & `SpeedAndLocationDevice_ATTFused.kt` (`503/506`).
* **Hardware Priority Override (`MySensorManager.java` `818/822`, `DeviceType.java` `316/318`)**: Registered `RUNNING_DYNAMICS_PRIORITY` (`RUN_SPEED < HRM < ATT_FUSED`) for `STEP_LENGTH`, `VERTICAL_RATIO`, and `GROUND_CONTACT_BALANCE`; mapped `DeviceType.getDeviceTypeList(STEP_LENGTH/VERTICAL_RATIO) == { RUN_SPEED, ATT_FUSED }` while preserving `CALORIES = { RUN_SPEED }` and `TST-EXP-054.1` (`!HRM`).
* **Post-Workout ERTS Refresh & Race-Free `Laps.db` v4 Persistence (`ErtsRunningDynamicsRecomputer.kt` `278/280`, `ErtsPostWorkoutRecomputer.kt` `1,492/1,495`, `LiveWorkoutSession.java` `828/835`, `MultisportLapCoordinator.kt` `800/810`, `TrackerService.java` `3,130/3,155`, `WorkoutRepository.kt` `5,114/5,115`, `LapsDatabaseManager.java` `738/745`, `PostWorkoutFinalizer.kt` `609/618`)**: Zero-`.ui.*`-import `ErtsRunningDynamicsRecomputer` uses `SqliteSchemaUtils.getTableColumnNames` + explicit quoted projection (eliminating pre-`ALTER TABLE` `SELECT *` staleness), detects active hardware `"STEP_LENGTH ("` / `"VERTICAL_RATIO ("` columns (excluding `att_fused`), recomputes canonical `SL`/`VR` via `AttFusedStepLengthEstimator.recomputeBatch(...)` (creating missing canonical columns via `SqliteSchemaUtils.addColumnIfNotExistsLenient`, preserving device columns per `REQ-FIL-017.3`), updates `WorkoutSummaries` `MIN`/`MAX`/`AVG` (`count`, deleting stale extrema on `count == 0`) & `AccumulatedSensors`, and clears stale pre-ERTS `Laps.db` RD columns to `NULL` on single- and multi-lap ERTS suppression via 4-arg `LapsDatabaseManager.syncLapRunningDynamics(..., clearedLapNrs)` (preserving 3-arg ABI). Live laps accumulate RD O(1) in `LiveWorkoutSession`, capture synchronously post-phantom before `dbExecutor` enqueue, isolate `liveSession` explicitly in `createNewLap`, single-consume `saveFinalLap`, reset on multisport transitions, and persist via 9-arg `saveLapWithRunningDynamics` (preserving 8-arg `saveLap` ABI).
* **Untouched Monoliths & SWE.2/SWE.3 Sync**: `AttFusedHorizontalController.kt` (`846/850`), `WorkoutSummariesDatabaseManager.java` (`3,146/3,148`), `Laps.db` `DB_VERSION = 4`, UI/Compose, and `values*/strings*.xml` (`0` edits) remain untouched. Synced `docs/architecture.md` (`v1.0.90`) and SWE.3 docs (`banal_service.md`, `fusion_ekf.md` `v1.0.19`, `tracker_service.md`, `persistence_managers.md` `v1.0.10`, `workout_repository.md`).

---

## 2. Verification Results (Tier-1 Targeted Scope + Bounce 1/5 Heal)
Executed `./gradlew :app:testDebugUnitTest --rerun` across 21 targeted unit/integration/contract suites (+ 11 Bounce 1/5 re-run suites) + `:app:detekt` + `:app:pmdMain`:

| Verification Check / Suite | Result | Scope & Coverage |
| :--- | :---: | :--- |
| `AttFusedStepLengthEstimatorTest`, `AttFusedStepLengthControllerTest` | **7 / 7 PASS** | `TST-FIL-075.1`/`.2`: exact `strides/min * 2.0` math, 3-sample causal ring, pause reset, `Integer`/`Double` cadence coercion, higher-priority `RUN_SPEED` footpod `SL` -> `VR` non-shadowing, Rule-52 lazy registration, all suppression/loss hooks, dual-device parity |
| `MySensorManagerRunningDynamicsPriorityTest`, `DeviceTypeSensorMappingTest`, `RunningDynamicsFormattersAndMathTest` | **11 / 11 PASS** | `TST-FIL-075.2`: `RUN_SPEED < HRM < ATT_FUSED` live override & disconnect failover, `DeviceType` mapping (`!HRM`, `CALORIES` isolated) |
| `AttFusedDeviceTest`, `SpeedAndLocationDevice_ATTFusedTest` | **65 / 65 PASS** | Full ATT Fused regression across horizontal/vertical EKF, standstill pinning, decay, and lifecycle |
| `ErtsRunningDynamicsRecomputerTest`, `ErtsPostWorkoutRecomputerTest` | **36 / 36 PASS** | `TST-FIL-075.3`: multi-lap post-ERTS `SL`/`VR` refresh, single- & multi-lap ERTS suppression stale `Laps.db` clearing, explicit `PRAGMA` projection (no `SELECT *`), device-column immutability, hardware & `BIKE` non-overwrite, `AVG` `COUNT`, sync post-phantom capture, single-consume `saveFinalLap`, multisport reset |
| `LapsDatabaseManagerTest`, `LapsDbRunningDynamicsMigrationTest`, `FitRunningDynamicsRoundTripTest` | **20 / 20 PASS** | `TST-FIL-075.3`: `syncLapRunningDynamics` (`lapCount == 1` fallback, stale-channel & suppressed-lap nulling, non-RD no-op), v4 schema parity, end-to-end ERTS -> `Laps.db` -> `FitFileWriter` `LapMesg`/`SessionMesg` round-trip |
| `MultisportLapCoordinatorTest`, `TrackerServiceLapTest`, `TrackerServiceMainThreadSqlOffloadTest`, `PostWorkoutFinalizer*Test` | **41 / 41 PASS** | `TST-FIL-075.3`: live lap coordination, fault-isolated `syncLapRunningDynamicsFromSamples` in `PostWorkoutFinalizer`, main-thread SQL offload |
| Governance & Architecture Contracts (`SqliteSchemaParity`, `ArchitectureConformance`, `InterfaceSignatureDrift`, `DetailedDesignParity`) | **26 / 26 PASS** | `TST-FIL-075.4`: zero `.ui.*` imports in `database/`, LoC ceilings, ABI stability, `Laps.db` v4 parity, SWE.3 doc sync |
| **Tier-1 Targeted Total + Static Analysis** | **206 / 206 PASS** | `0` failures, `0` skipped; `0` new compiler warnings; `:app:detekt` **0 findings**; `:app:pmdMain` **PASS** |

---

## 3. Live Emulator Smoke Verification (`emulator-5554` — `Rule 7.6` / `Rule 8.5`)
* Deployed `:app:assembleDebug` from `feature/ATT-10011` onto `emulator-5554` (`Pixel_8_Android_15`) inside `python3 tools/agent_emulator.py exec --ensure`.
* Cold launch `com.atrainingtracker.debug/.activities.MainActivityWithNavigation`: `Status: ok`, `LaunchState: COLD`, `APP_PID=27045`, `CRASHES=NONE` (`logcat -b crash -d` clean).
* Screenshot visually inspected via `read_file`: ![ATT-10011 Emulator Smoke](img/ATT-10011_emulator_smoke.png) — Start cockpit tab, sensor bar, `+ Pair Sensor`, `Start Tracking`, sport selector, and `Select Route` render cleanly with zero crashes.

---

## 4. Acceptance Criteria & Governance Sign-Off
* **AC-1 (Live Virtual `STEP_LENGTH` / `VERTICAL_RATIO` & Non-Run Suppression)**: Met — accurate `0.40..2.50 m` causal output post-`onNewLocation` on `RUN` (`>= 1.2 m/s`, `>= 65 rpm`/`130 spm`), immediate zero-leak reset/unregistration on stops/walks/indoor/decay/GPS-loss/`BIKE`/`UNKNOWN`.
* **AC-2 (Hardware Priority Override)**: Met — `RUN_SPEED > HRM > ATT_FUSED` with seamless disconnect failover.
* **AC-3 (Post-Workout ERTS Refresh & `Laps.db` / FIT Parity)**: Met — ERTS updates canonical `SL`/`VR` (hardware/non-run immune), `WorkoutSummaries` extrema + `COUNT`, and `Laps.db` v4 synced across live laps, `PostWorkoutFinalizer`, ERTS, and `.fit` `LapMesg`/`SessionMesg`.
* **Living Docs & Governance**: `REQ-FIL-075` & `TST-FIL-075` promoted to `[Verified]` (`req_tracking_cockpit_part3.md` `v1.0.176`, `tst_tracking_cockpit_part2.md` `v1.0.191`); `verify_requirement_governance.py` exits `0`.
