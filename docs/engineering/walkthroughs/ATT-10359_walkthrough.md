# Stage 5 Verification & Walkthrough: ATT-10359 — Derive Live `GROUND_CONTACT_BALANCE` (% L / % R) from 200 Hz Polar H10 3D Sternum ACC

**Ticket**: [ATT-10359](https://atrainingtracker.atlassian.net/browse/ATT-10359) | **Parent Epic**: [ATT-8190](https://atrainingtracker.atlassian.net/browse/ATT-8190) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Requirements**: `REQ-SET-149` (`.1`–`.4`) `[Verified]` | **Tests**: `TST-SET-149` (`.1`–`.4`) `[Verified]` | **Gate 3**: `ATT-10419` (`PASSED`)  
**Author**: AI Agent 1 (Lane 1 Author) | **Date**: 2026-12-10 | **UI / Localization**: `N/A - 0 UI/string changes`

---

## 1. Delivered Changes (`app/src/main/` & SWE.2/SWE.3 Parity)
| File | Final LoC / Cap | Summary of Verified Implementation |
| :--- | :---: | :--- |
| [PolarH10GroundContactBalanceTracker.kt](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/app/src/main/java/com/atrainingtracker/banalservice/devices/bluetooth_le/polar/PolarH10GroundContactBalanceTracker.kt) | `228 / 230` | Pure-Kotlin zero-allocation SO(3)-invariant 3D sternum balance tracker: pair-averaged horizontal braking-to-propulsion `e_Fwd`, `e_Left = e_Up x e_Fwd`, mediolateral dipole `ml = pre_ml - 0.5 * post_ml`, SNR/alternation hysteresis (`0.35/0.25 m/s²`, `0.70/0.55`), rolling `8`-stride-pair L/R GCT window (`3..8` warm-up, clamped `[35.0, 65.0]%`), single-null non-spam suppression, and `clearPrevStep()` on sagittal/cross-norm unlock (preventing stale pre-unlock step pairing). |
| [PolarH10RunningDynamicsEstimator.kt](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/app/src/main/java/com/atrainingtracker/banalservice/devices/bluetooth_le/polar/PolarH10RunningDynamicsEstimator.kt) | `636 / 650` | Pre-allocated 3D dynamic rings (`3 x DoubleArray(600)`), optional `onGroundContactBalance` callback, preserved `ATT-10361` sub-sample linear `IC`/`TO` interpolation (`STANCE_BOUNDARY_FRACTION = 0.168`) writing `lastStanceIcIdx`/`lastStanceToIdx`, symmetrical single-null suppression (`suppressVo()`, `suppressGct()`, `balanceTracker.suppress()`) on walk (`< 130 spm`), standstill (`>= 2.5 s`), gaps (`> 500 ms`), low rate (`avgDtMs > 7.5 ms`), and `reset()`. |
| [PolarOnlineStreamingBridge.kt](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/app/src/main/java/com/atrainingtracker/banalservice/devices/bluetooth_le/polar/PolarOnlineStreamingBridge.kt) | `1,494 / 1,496` (`1,500` max) | `@Volatile mGroundContactBalanceSensor` dynamically registered exclusively for H10 (`!isVeritySense`) during `BSportType.RUN` under `sensorStateLock` via `ensureH10DynamicsLocked()`, wired to `runningDynamicsEstimator`, reset via `resetCadenceEstimators()` inside `onAccumulatorsReset()` (preventing cross-workout leakage), and unregistered/nulled on sport switch, `unregisterSensors()`, and `shutDown()` (non-short-circuiting `ensureStridesSensorRegisteredLocked()`). |
| [HrmSensorCapabilityHelper.kt](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/app/src/main/java/com/atrainingtracker/banalservice/devices/HrmSensorCapabilityHelper.kt) | `125 / 130` | Added `SensorType.GROUND_CONTACT_BALANCE` to `requiresPolarLiveImu()` and H10-only BLE + `polarLiveImuEnabled` + Android 13+ (`sdkInt == 0 || sdkInt >= TIRAMISU`) branch of `isSensorSupported()`. |
| [DeviceType.java](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/app/src/main/java/com/atrainingtracker/banalservice/devices/DeviceType.java) | `320 / 320` | Mapped `SensorType.GROUND_CONTACT_BALANCE` to `DeviceType.HRM` (capability-gated in `HrmSensorCapabilityHelper`; `STEP_LENGTH` and `VERTICAL_RATIO` remain excluded from `HRM`). |
| [architecture.md](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/docs/architecture.md) & [my_btle_device.md](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/docs/architecture/detailed_design/my_btle_device.md) | `v1.0.29` | Documented `PolarH10GroundContactBalanceTracker`, H10-only `mGroundContactBalanceSensor` under `sensorStateLock`, and `REQ-SET-149`/`TST-SET-149` parity (`DetailedDesignParityContractTest` `3/3` PASS). |

*Unchanged invariants*: `BTLEHeartRateDevice.java` untouched, Verity Sense (`52 Hz`, `0` RD sensors), `ATT-10361` `0.168` sub-sample `IC`/`TO` & `ATT-10386` `< 130 spm` VO suppression intact, `0` UI/Compose/string/DB/FIT schema edits.

---

## 2. Targeted Tier-1 Unit, Replay & Contract Verification (`141/141 PASS`)
Scope: Tier 1 targeted incremental unit & governance contract suites (`./gradlew :app:testDebugUnitTest --rerun --tests ...`, `0` failures, `0` errors, `0` skipped, `0` new Kotlin compiler warnings in modified files; incl. Stage 6 Bounce 1/5 heal):

| Test Suite | Result | Verified Requirements / Clauses |
| :--- | :---: | :--- |
| `PolarH10RunningDynamicsEstimatorTest` | **`13/13` PASS** | `TST-SET-149.1` (`50/50`, `52/48`, `48/52`, `35°+25°` tilted, `180°` upside-down within `±0.5%` / `<= 0.1%` orientation delta), `TST-SET-149.2` (1D/low-SNR, all 5 symmetrical single-null suppression paths incl. VO/GCT/Balance `reset()`, sagittal-dip unlock without stale pre-unlock step pairing, archived 61-min forest run `2026-12-07_173436.polar_raw.csv.gz` replay), `TST-FIL-079.1`, `TST-SET-118.*`, `TST-SET-124.*` |
| `PolarOnlineStreamingBridgeTest` | **`83/83` PASS** | `TST-SET-149.3` (H10 `RUN` dynamic registration & live 3D publication, `onAccumulatorsReset()` cross-workout stop/start clearing & 180° flip re-convergence without carryover, `RUN -> BIKE`, `unregisterSensors()`, `shutDown()` cleanup, Verity Sense exclusion) + all existing Polar lifecycle & session-stride tests |
| `PolarDualImuBoundedHeapStressTest` | **`1/1` PASS** | `TST-SET-149.3` (bounded heap under dual 200 Hz IMU streaming) |
| `HrmSensorCapabilityHelperTest` | **`5/5` PASS** | `TST-SET-149.4` (H10-only BLE opt-in + API 33+ gating; excludes Verity Sense/ANT+/non-Polar/API `< 33`) |
| `DeviceTypeSensorMappingTest` | **`5/5` PASS** | `TST-SET-149.4` (`GROUND_CONTACT_BALANCE -> HRM` only, excludes `ATT_FUSED`) |
| `RunningDynamicsFormattersAndMathTest` | **`5/5` PASS** | `TST-SET-149.4` (Chesterton's Fence updated `GROUND_CONTACT_BALANCE` HRM assertion; `STEP_LENGTH`/`VERTICAL_RATIO` excluded) |
| `SensorSourceDialogPriorityTest` | **`8/8` PASS** | `TST-SET-149.4` (API 34 lists only opted-in paired H10; API 32 lists empty) |
| `ArchitectureConformanceContractTest` | **`15/15` PASS** | `TST-SET-149.4` (`PolarOnlineStreamingBridge.kt` `1,494 / 1,500` LoC ceiling & layering) |
| `DetailedDesignParityContractTest` | **`3/3` PASS** | `TST-SET-149.4` (SWE.3 detailed design symbol/LoC parity) |
| `InterfaceSignatureDriftContractTest` | **`3/3` PASS** | `TST-SET-149.4` (public API & constructor binary-compatibility check) |

---

## 3. Emulator / On-Device Policy & Automated Evidence Bundle
- **Emulator Check (`check-install-required`)**: Reported `INSTALL_REQUIRED=true` solely on backend `banalservice/devices/...` files (`0` UI/Compose/Activity/Fragment/Manifest/resource edits). Live 200 Hz BLE Polar H10 streaming requires physical chest-strap hardware unavailable on `emulator-5554`; full end-to-end 3D telemetry was verified deterministically against the archived 61-min Polar H10 forest run (`2026-12-07_173436.polar_raw.csv.gz`) in `PolarH10RunningDynamicsEstimatorTest`.
- **Living Docs & Machine Evidence Bundle**:
  - `python3 tools/verify_requirement_governance.py --sync-indexes`: `REQ-SET-149` and `TST-SET-149` promoted to `[Verified]` and synced across `docs/requirements.md` and `docs/tests.md`.
  - Automated Gate & SHA-256 Evidence Bundle (`tools/auto_gate.py --ticket ATT-10359 --tier tier-a --base-ref sprint/2026-12-10_02_Spät --write-bundle --advance-jira`): [docs/engineering/test_evidence/tickets/ATT-10359/](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/docs/engineering/test_evidence/tickets/ATT-10359/).
