# Stage 3: Implementation Plan - ATT-10359: Derive Live `GROUND_CONTACT_BALANCE` (% L / % R) from 200 Hz Polar H10 3D Sternum ACC

**Ticket**: `ATT-10359` (`3 SP`, `Feature`, `tier-a`) | **Parent Epic**: `ATT-8190` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-10_01_Früh` | **Branch**: `feature/ATT-10359` (base `22ec2928`) | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-10  
**Requirement Mapping**: `REQ-SET-149` (`REQ-SET-149.1`–`.4`) | **Test Mapping**: `TST-SET-149` (`TST-SET-149.1`–`.4`)

---

## 1. Architecture, Zero-Allocation DSP Design & LoC Budgets (`SWE.2` / `SWE.3`)
* **Modular DSP Separation & Sibling `ATT-10361` Composition**: Isolate the 3D orientation, mediolateral parity, and rolling L/R GCT balance state machine in a focused pure-Kotlin internal class `PolarH10GroundContactBalanceTracker.kt` (`<= 230` LoC) inside `com.atrainingtracker.banalservice.devices.bluetooth_le.polar`. Before Stage 4 coding, rebase `feature/ATT-10359` onto `sprint/2026-12-10_01_Früh` post-`ATT-10361` so `PolarH10RunningDynamicsEstimator.detectStanceDurationMs()` preserves `ATT-10361`'s `STANCE_BOUNDARY_FRACTION = 0.168` sub-sample linear `IC`/`TO` interpolation verbatim and writes `lastIcIdx`/`lastToIdx` into primitive `Int` fields (zero per-step allocations).
* **Zero-Allocation 200 Hz Ring Buffers & SO(3) Math**:
  * `PolarH10RunningDynamicsEstimator` pre-allocates `historyDynXMps2`, `historyDynYMps2`, `historyDynZMps2` (`3 × DoubleArray(600) = 14.4 KB`, `O(1)` memory, zero per-sample allocations) storing `((rawMg - gravMg) / 1000.0) * 9.80665` alongside `historyDynMps2`.
  * `PolarH10GroundContactBalanceTracker.onStance(...)`: given `e_Up = grav / |grav|`, computes horizontal pre-peak (`icIdx until peakIdx`) and post-peak (`peakIdx..toIdx`) dynamic means, forms `bp = post - pre`, pair-averages consecutive `0.5 * (prevBp + bp)` (cancelling alternating ML in 2 steps) into EMA `e_Fwd` (`alpha = 0.08`, re-orthogonalized against `e_Up`), derives **`e_Left = e_Up x e_Fwd`**, projects dipole `ml = pre_ml - 0.5 * post_ml` (`ml < 0 -> Left`, `ml > 0 -> Right`), tracks `mlAbsEma` (`0.85/0.15`) & `altConsistencyEma` (`0.85/0.15`), and pushes alternating L/R pairs into `leftGctWindow`/`rightGctWindow` (`2 × DoubleArray(8)` = 128 B). Publishes `round((sumL / (sumL + sumR)) * 1000) / 10.0` clamped to `[35.0, 65.0]%` when `fwdSteps >= 3`, `|fwd| >= 0.35`, `balCount >= 3` (growing `3..8` stride pairs), `mlAbsEma >= 0.35`, `altConsistencyEma >= 0.70`; unlocks cleanly to `null` (single-null non-spam) when `mlAbsEma < 0.25 || altConsistencyEma < 0.55 || |fwd| < 0.35`.
* **Living SWE.2 / SWE.3 Maintenance (`REQ-PRO-114`)**: Update `docs/architecture.md` (§2/§3.4) and `docs/architecture/detailed_design/my_btle_device.md` (§4.4/§5) alongside Stage 4 code, verified via `DetailedDesignParityContractTest`.

| Target Production File (`app/src/main/java/...`) | Current LoC | Target LoC Cap | Change Summary |
| :--- | :---: | :---: | :--- |
| `.../polar/PolarH10GroundContactBalanceTracker.kt` | 0 (new) | <= 230 | Pure-Kotlin zero-allocation SO(3) 3D orientation (`e_Up x e_Fwd`), ML dipole parity, SNR/alternation hysteresis, `8`-stride-pair L/R GCT balance window |
| `.../polar/PolarH10RunningDynamicsEstimator.kt` | 566 | <= 650 | Optional `onGroundContactBalance: (Double?) -> Unit = {}` ctor param, 3D dynamic rings, `lastIcIdx`/`lastToIdx` handoff atop `ATT-10361` sub-sample `IC`/`TO`, single-null walk/standstill/gap/reset suppression |
| `.../polar/PolarOnlineStreamingBridge.kt` | 1,494 | <= 1,496 / 1,500 | `@Volatile mGroundContactBalanceSensor`, callback wiring, H10 `BSportType.RUN` registration/teardown under `sensorStateLock` (compact single-line `ensureDynLocked` calls keep net delta `<= +2` LoC) |
| `.../devices/HrmSensorCapabilityHelper.kt` | 121 | <= 130 | Add `SensorType.GROUND_CONTACT_BALANCE` to `requiresPolarLiveImu()` and H10-only `isSensorSupported()` branch |
| `.../devices/DeviceType.java` | 316 | <= 320 | Map `case GROUND_CONTACT_BALANCE:` -> `DeviceType.HRM` (capability-gated via `HrmSensorCapabilityHelper`) |

---

## 2. Pre-Submission Architectural Self-Check (`ATT-10186` — 4 Mandatory Dimensions)
1. **Invariants & `Rule 81` Live Reachability**: Preserves VO (`5.0..13.0 cm`), GCT (`140..400 ms`), `ATT-10361` `0.168` sub-sample `IC`/`TO`, Verity Sense (`52 Hz`, `0` RD sensors), `BTLEHeartRateDevice.java` (`0` edits), `STEP_LENGTH`/`VERTICAL_RATIO` HRM exclusion, SQLite schemas, FIT codecs, and 9-locale strings. Live production path verified end-to-end: `PolarOnlineStreamingBridge` -> `MySensorManager` (`RUNNING_DYNAMICS_PRIORITY`) -> `TrackerService`/`LiveWorkoutSession`/`WorkoutSamples.db`/`FitFileWriter` + `DeviceType.HRM` -> `HrmSensorCapabilityHelper` -> `DevicesDatabaseManager`/`SensorSourceDialog` (zero island components or DB backdoors).
2. **Concurrency & Dispatcher Ownership**: `PolarH10RunningDynamicsEstimator` and `PolarH10GroundContactBalanceTracker` are mutated exclusively under `PolarOnlineStreamingBridge.cadenceEstimatorLock` (`processAccData()` on `Dispatchers.IO` PMD collector, `resetCadenceEstimators()`, `maybeRenegotiateAccRate()`). `@Volatile mGroundContactBalanceSensor` registration/deactivation/nulling is serialized strictly under `sensorStateLock` (`REQ-SET-144.1`), with `notifySensorsChanged()` and `mGroundContactBalanceSensor?.newValue(...)` invoked strictly outside `sensorStateLock` (preserving the 5-level lock DAG in `my_btle_device.md`).
3. **Failure & Rollback Behavior**: Degenerate gravity (`|g| < 300 mG`), non-finite inputs, ambiguous orientation (`|fwd| < 0.35`), low lateral SNR (`< 0.25`), broken alternation (`< 0.55`), `< 130.0 spm` walk, `>= 2.5 s` standstill, `> 500 ms` gap, or `avgDtMs > 7.5 ms` suppress balance gracefully to `null` (single-null non-spam) with zero impact on VO/GCT and zero exceptions; `unregisterSensors()`/`shutDown()` clear and unregister unconditionally. Single-commit `git revert` rollback on `sprint/2026-12-10_01_Früh` with zero DB/pref migration.
4. **Explicit Test Contract & `@Tst` Linkage**: Every `REQ-SET-149.1`–`.4` clause maps 1:1 to `@Tst("TST-SET-149.1")`..`@Tst("TST-SET-149.4")` methods in `PolarH10RunningDynamicsEstimatorTest`, `PolarOnlineStreamingBridgeTest`, `HrmSensorCapabilityHelperTest`, `DeviceTypeSensorMappingTest`, `RunningDynamicsFormattersAndMathTest`, `SensorSourceDialogPriorityTest`, `PolarDualImuBoundedHeapStressTest`, and governance contract suites.

---

## 3. UI Consistency (`docs/design_guidelines.md`) & Upgrade-Path Behaviour (§5.6)
* **UI Consistency**: `N/A` — zero Compose, View, drawable, or `strings*.xml` edits (`Localization Parity: N/A - 0 string changes`).
* **Upgrade-Path Behaviour**: Zero DB schema or preference migrations; existing opted-in Android 13+ Polar H10 runners automatically gain live `GROUND_CONTACT_BALANCE` on `BSportType.RUN` while non-opted-in, ANT+, Verity Sense, and non-Polar HRMs see zero behavioral change.

---

## 4. Atomic Stage 4 Implementation Sequence
* **Step 0 — Gate 3 Code Lock Verification (`Rule 4.1`) & Post-`ATT-10361` Rebase**: Verify `python3 /home/rainer/AndroidStudioProjects/aTrainingTracker/tools/jira_util.py check-gate <IMPL_PLAN_SUBTASK_KEY>` exits `0` (`GATE_PASSED`) and rebase `feature/ATT-10359` onto latest `sprint/2026-12-10_01_Früh` (absorbing `ATT-10361`'s `STANCE_BOUNDARY_FRACTION = 0.168` sub-sample `IC`/`TO` interpolation) before any `app/src/` edit.
* **Step 1 — Create `PolarH10GroundContactBalanceTracker.kt` & Wire 3D Balance into `PolarH10RunningDynamicsEstimator.kt` (`REQ-SET-149.1`, `REQ-SET-149.2`)**: Implement zero-allocation SO(3) `e_Up x e_Fwd` tracker, add optional `onGroundContactBalance: (Double?) -> Unit = {}` + `latestGroundContactBalancePct` + 3D dynamic rings + `lastIcIdx`/`lastToIdx` handoff + single-null suppression on walk/standstill/gap/reset (`PolarH10GroundContactBalanceTracker.kt <= 230` LoC, `PolarH10RunningDynamicsEstimator.kt <= 650` LoC).
* **Step 2 — Wire Dynamic Sensor Lifecycle & H10-Only Capability Gating (`REQ-SET-149.3`, `REQ-SET-149.4`)**: Add `mGroundContactBalanceSensor` registration/callback/teardown in `PolarOnlineStreamingBridge.kt` (compacting the 3 RD `ensureDynLocked` lines to keep `<= 1,496 / 1,500` LoC), extend `HrmSensorCapabilityHelper.kt`, and map `GROUND_CONTACT_BALANCE -> DeviceType.HRM` in `DeviceType.java`.
* **Step 3 — Author Targeted Unit Tests, Living SWE.2/SWE.3 Docs & Tier-1 Verification (`TST-SET-149.1`–`.4`)**:
  * Add `@Tst("TST-SET-149.1")`–`@Tst("TST-SET-149.4")` tests across `PolarH10RunningDynamicsEstimatorTest` (synthetic `50/50`, `52/48`, `48/52`, `35°+25°` tilted, `180°` upside-down, 1D/low-SNR, `< 130 spm` walk, standstill/gap, plus conditional archived `2026-12-07_173436.polar_raw.csv.gz` full replay & `180°` flip invariance), `PolarOnlineStreamingBridgeTest`, `HrmSensorCapabilityHelperTest`, `DeviceTypeSensorMappingTest`, `SensorSourceDialogPriorityTest`, and update `RunningDynamicsFormattersAndMathTest.kt:88` (per Chesterton's Fence).
  * Update `docs/architecture.md` (§2/§3.4), `docs/architecture/detailed_design/my_btle_device.md` (§4.4/§5), and add `PolarH10GroundContactBalanceTracker.kt` to `REQ-SET-149`/`TST-SET-149` (`Rule 8.7`).
  * Execute locked incremental Gradle (`Rule 7.5`, never `--rerun-tasks`):
    ```bash
    ./gradlew :app:testDebugUnitTest --rerun \
      --tests "com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarH10RunningDynamicsEstimatorTest" \
      --tests "com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarOnlineStreamingBridgeTest" \
      --tests "com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarDualImuBoundedHeapStressTest" \
      --tests "com.atrainingtracker.banalservice.devices.HrmSensorCapabilityHelperTest" \
      --tests "com.atrainingtracker.banalservice.devices.DeviceTypeSensorMappingTest" \
      --tests "com.atrainingtracker.banalservice.sensor.RunningDynamicsFormattersAndMathTest" \
      --tests "com.atrainingtracker.trainingtracker.ui.tracking.controltracking.SensorSourceDialogPriorityTest" \
      --tests "*ArchitectureConformanceContractTest" --tests "*DetailedDesignParityContractTest" \
      --tests "*InterfaceSignatureDriftContractTest" :app:detekt :app:assembleDebug
    ```
* **Step 4 — Evidence Bundle, Living Docs Promotion & Walkthrough**: Run `tools/auto_gate.py --ticket ATT-10359 --tier tier-a --write-bundle --advance-jira`, promote `REQ-SET-149`/`TST-SET-149` to `[Verified]`, sync indexes, and author `docs/engineering/walkthroughs/ATT-10359_walkthrough.md`.

---

## 5. Requirement-to-Step & Test Traceability Matrix
| Requirement | Plan Step(s) | Target File(s) | Test Case | Test Suite(s) |
| :--- | :---: | :--- | :---: | :--- |
| `REQ-SET-149.1` | Step 1 | `PolarH10GroundContactBalanceTracker.kt`, `PolarH10RunningDynamicsEstimator.kt` | `TST-SET-149.1` | `PolarH10RunningDynamicsEstimatorTest` |
| `REQ-SET-149.2` | Step 1 | `PolarH10GroundContactBalanceTracker.kt`, `PolarH10RunningDynamicsEstimator.kt` | `TST-SET-149.2` | `PolarH10RunningDynamicsEstimatorTest` |
| `REQ-SET-149.3` | Steps 2, 3 | `PolarOnlineStreamingBridge.kt`, `my_btle_device.md`, `architecture.md` | `TST-SET-149.3` | `PolarOnlineStreamingBridgeTest`, `PolarDualImuBoundedHeapStressTest` |
| `REQ-SET-149.4` | Steps 2, 3 | `HrmSensorCapabilityHelper.kt`, `DeviceType.java` | `TST-SET-149.4` | `HrmSensorCapabilityHelperTest`, `DeviceTypeSensorMappingTest`, `RunningDynamicsFormattersAndMathTest`, `SensorSourceDialogPriorityTest`, Governance Contracts |
