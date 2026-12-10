# Stage 2: Requirement & Test Specification - ATT-10359: Derive Live `GROUND_CONTACT_BALANCE` (% L / % R) from 200 Hz Polar H10 3D Sternum ACC

**Ticket**: `ATT-10359` (`3 SP`, `Feature`, `tier-a`) | **Parent Epic**: `ATT-8190` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-10_01_Früh` | **Branch**: `feature/ATT-10359` (base `22ec2928`)  
**Requirement Mapping**: `REQ-SET-149` (`REQ-SET-149.1`–`.4`, refining `REQ-SET-116`, `REQ-CON-057`, `REQ-CON-064`, `REQ-EXP-054.1`) | **Test Spec ID**: `TST-SET-149` (`TST-SET-149.1`–`.4`)  
**Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-10

---

## 1. Requirement Specification (`REQ-SET-149`)

### 1.1 Attributes
* **Priority**: High | **Type**: Functional | **Verification Method**: Unit, Integration
* **Implementation**: `PolarH10RunningDynamicsEstimator.kt`, `PolarOnlineStreamingBridge.kt`, `HrmSensorCapabilityHelper.kt`, `DeviceType.java` *(plus net-new `PolarH10GroundContactBalanceTracker.kt` deferred from living-doc `- **Implementation**:` until Stage 4 per `Rule 8.7`)*
* **Localization Parity**: `N/A - 0 string changes` (`0` edits to `res/values*/strings*.xml`; `R.string.ground_contact_balance`, `gct_balance_left_short`, `gct_balance_right_short` already localized across all 9 locales)

### 1.2 Normative Clauses
1. **SO(3)-Invariant 3D Axis Decomposition & Sub-Sample `IC`/`TO` GCT Parity (`REQ-SET-149.1`)**:
   * `PolarH10RunningDynamicsEstimator` **SHALL** maintain zero-allocation primitive 3D dynamic acceleration rings (`historyDynXMps2`, `historyDynYMps2`, `historyDynZMps2`, `DoubleArray(600)`) alongside vertical `historyDynMps2`, and **SHALL** consume sub-sample linearly interpolated `IC`/`TO` stance duration (`STANCE_BOUNDARY_FRACTION = 0.168`, preserving sibling `ATT-10361`) and `(icIdx, peakIdx, toIdx)` per completed running step.
   * Orthogonal to `0.25 Hz` low-pass `e_Up = g / |g|`, the tracker **SHALL** pair-average consecutive stance braking-to-propulsion vectors (`bp = post_mean - pre_mean`, cancelling alternating lateral acceleration in 2 steps) into an EMA `e_Fwd` re-orthogonalized against `e_Up`, compute anatomical Left as **`e_Left = e_Up x e_Fwd`** (100% SO(3) rotation- and inversion-invariant), classify step side via stance mediolateral dipole `ml_k = pre_ml - 0.5 * post_ml` (`ml_k < 0 -> Left`, `ml_k > 0 -> Right`), and accumulate alternating L/R stride pairs into rolling `8`-stride-pair primitive `DoubleArray(8)` Left/Right GCT windows (growing warm-up `3..8` stride pairs), emitting `GCT_L / (GCT_L + GCT_R) * 100` rounded to `0.1%` and bounded in `[35.0, 65.0]%` (`(0.0, 100.0]`).
2. **SNR/Orientation Hysteresis, Walking `< 130 spm` & Standstill/Gap Suppression (`REQ-SET-149.2`)**:
   * Balance publication **SHALL** require `fwdSteps >= 3`, `|fwd| >= 0.35 m/s²`, `mlAbsEma >= 0.35 m/s²` (hysteresis unlock `< 0.25 m/s²`), and `altConsistencyEma >= 0.70` (hysteresis unlock `< 0.55`), suppressing `GROUND_CONTACT_BALANCE` cleanly to `null` (while keeping VO/GCT intact) on 1D vertical waveforms, low lateral SNR, or ambiguous orientation.
   * Walking (`effectiveCadenceSpm < 130.0 spm`), standstill (`>= 2.5 s`), sample gaps (`> 500 ms`), low sample rates (`avgDtMs > 7.5 ms`), and `reset()` **SHALL** clear balance windows and emit `onGroundContactBalance(null)` at most once per active-to-suppressed transition (zero redundant `null` spam).
3. **Dynamic `PolarOnlineStreamingBridge` Registration & Teardown Hygiene (`REQ-SET-149.3`)**:
   * `PolarOnlineStreamingBridge` **SHALL** dynamically register `MySensor<Double>(this, SensorType.GROUND_CONTACT_BALANCE)` exclusively for Polar H10 (`!isVeritySense`) during `BSportType.RUN` under `sensorStateLock`, forward `runningDynamicsEstimator`'s `onGroundContactBalance` callback to `mGroundContactBalanceSensor?.newValue(balancePct)`, and unregister/null cleanly on sport switch away from `BSportType.RUN`, `unregisterSensors()`, and `shutDown()`, keeping `PolarOnlineStreamingBridge.kt <= 1,496 / 1,500` LoC and `BTLEHeartRateDevice.java` untouched.
4. **H10-Only Capability & `DeviceType` Gating (`REQ-SET-149.4`)**:
   * `HrmSensorCapabilityHelper.requiresPolarLiveImu(SensorType.GROUND_CONTACT_BALANCE)` **SHALL** return `true`; `HrmSensorCapabilityHelper.isSensorSupported(...)` **SHALL** restrict `GROUND_CONTACT_BALANCE` strictly to BLE Polar H10 with `polarLiveImuEnabled == true` on Android 13+ (`sdkInt == 0 || sdkInt >= TIRAMISU`).
   * `DeviceType.getDeviceTypeList(SensorType.GROUND_CONTACT_BALANCE)` **SHALL** include `DeviceType.HRM` while keeping `STEP_LENGTH` and `VERTICAL_RATIO` excluded from `DeviceType.HRM`.

---

## 2. Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Refines `REQ-SET-116` (`req_settings_profiles.md:2762`), `REQ-CON-057`/`REQ-CON-064` (`req_tracking_cockpit_part3.md:1606,1965`), and `REQ-EXP-054.1` (`RunningDynamicsFormattersAndMathTest.kt:88`) via net-new `REQ-SET-149` (skipping `148` for sibling `ATT-10361`).
2. **Historical Origin & Commit Trace**: `6be4eb31` (`ATT-8018`), `530b576f` (`ATT-10386`), `aed8c02d` (`ATT-8991`), `bdc89438` (`ATT-8446`), `085a2752`/`4fa294bf` (`ATT-8191`/`ATT-10011`).
3. **Root Reason for Existing Formulation**: `ATT-8018` only projected 1D vertical gravity, so `ATT-8191`/`ATT-8991` excluded `DeviceType.HRM` from `GROUND_CONTACT_BALANCE` to avoid exposing an unimplemented sensor.
4. **Preservation of Core Invariants**: Existing VO/GCT math, `ATT-10361` sub-sample `IC`/`TO` interpolation (`0.168`), `< 130 spm` & standstill suppression, Verity Sense/ANT+/non-opted-in exclusion, `STEP_LENGTH`/`VERTICAL_RATIO` HRM exclusion, `BTLEHeartRateDevice.java`, SQLite schemas, FIT codecs, and 9-locale strings remain 100% intact.

---

## 3. Acceptance Criteria (Given-When-Then)
* **AC-1 (Synthetic 3D L/R Accuracy & SO(3) Invariance)**: *Given* 200 Hz 3D sternum waveforms (`50/50`, `52/48`, `48/52`) in upright, `35°+25°` tilted, and `180°` upside-down orientations, *When* processed by `PolarH10RunningDynamicsEstimator`, *Then* `latestGroundContactBalancePct` converges within `±0.5%` of ground truth with `<= 0.1%` tilt/inversion delta and unchanged VO/GCT.
* **AC-2 (Suppression & Real Forest-Run Replay)**: *Given* 1D vertical / low lateral SNR (`< 0.25 m/s²`), `< 130.0 spm` walk, `>= 2.5 s` standstill, or `> 500 ms` gap, *Then* balance suppresses to `null` once without spam and recovers cleanly; *Given* archived `2026-12-07_173436.polar_raw.csv.gz` (`250FA637`), *Then* active running emits `> 8,000` samples (`mean` `48.0..52.0% L`, `stdev <= 2.0%`), `0` stop emissions (`2218..2260 s`), and `180°` flip delta `<= 0.05%`.
* **AC-3 (Bridge Lifecycle & Capability Gating)**: *Given* `PolarOnlineStreamingBridge`, `HrmSensorCapabilityHelper`, `DeviceType`, and `SensorSourceDialog`, *Then* only opted-in Android 13+ BLE Polar H10 registers/surfaces `GROUND_CONTACT_BALANCE` during `BSportType.RUN` (cleanly unregistered on sport switch/disconnect/shutdown), Verity Sense/ANT+/non-opted-in HRMs are excluded, and `PolarOnlineStreamingBridge.kt <= 1,496 / 1,500` LoC.

---

## 4. Test Specification & Traceability Matrix (`TST-SET-149`)
| Test Case | Scope & Concrete Assertions | Target Test Suite(s) | Requirement | Status |
| :--- | :--- | :--- | :---: | :---: |
| `TST-SET-149.1` | 200 Hz 3D synthetic `50/50`, `52/48`, `48/52`, `35°+25°` tilted, and `180°` upside-down waveforms converge within `±0.5%` (`<= 0.1%` orientation delta), preserving VO/GCT & `ATT-10361` sub-sample `IC`/`TO` | `PolarH10RunningDynamicsEstimatorTest` | `REQ-SET-149.1` | Planned |
| `TST-SET-149.2` | 1D vertical / low lateral SNR, `< 130.0 spm` walk, `>= 2.5 s` standstill, `> 500 ms` gap & `reset()` emit single-`null` non-spam & clean recovery; conditional `2026-12-07_173436.polar_raw.csv.gz` full 61-min replay + `180°` flip invariance | `PolarH10RunningDynamicsEstimatorTest` | `REQ-SET-149.2` | Planned |
| `TST-SET-149.3` | H10 `BSportType.RUN` dynamically registers/publishes `GROUND_CONTACT_BALANCE` & unregisters/resets on `RUN -> BIKE`, `unregisterSensors()`, `shutDown()`; Verity Sense & non-RUN never register; bounded heap stress PASS | `PolarOnlineStreamingBridgeTest`, `PolarDualImuBoundedHeapStressTest` | `REQ-SET-149.3` | Planned |
| `TST-SET-149.4` | `HrmSensorCapabilityHelper` H10-only opt-in + API 33+ gate, `DeviceType.getDeviceTypeList(GROUND_CONTACT_BALANCE)` HRM inclusion (`STEP_LENGTH`/`VERTICAL_RATIO` excluded), `SensorSourceDialog` filtering, LoC `<= 1,496/1,500`, `:app:detekt` `0` | `HrmSensorCapabilityHelperTest`, `DeviceTypeSensorMappingTest`, `RunningDynamicsFormattersAndMathTest`, `SensorSourceDialogPriorityTest`, Governance Contracts | `REQ-SET-149.4` | Planned |
