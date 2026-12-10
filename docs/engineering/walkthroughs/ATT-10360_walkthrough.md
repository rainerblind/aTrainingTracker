# Stage 5 Verification & Walkthrough: ATT-10360 — Confidence-Gated Smartphone Waist-Belt `GROUND_CONTACT_BALANCE` (% L / % R)

**Ticket**: [ATT-10360](https://atrainingtracker.atlassian.net/browse/ATT-10360) | **Parent Epic**: [ATT-166](https://atrainingtracker.atlassian.net/browse/ATT-166) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Requirements**: `REQ-FIL-080` (`.1`–`.3`) `[Verified]` | **Tests**: `TST-FIL-080` (`.1`–`.3`) `[Verified]` | **Gate 3**: `ATT-10420` (`PASSED`, Rev 1)  
**Author**: AI Agent 1 (Lane 2 Author) | **Date**: 2026-12-10 | **UI / Localization**: `N/A - 0 UI/string changes`

---

## 1. Delivered Changes (`app/src/main/` & SWE.3 / SYS Parity)
| File | Final LoC / Cap | Summary of Verified Implementation |
| :--- | :--- | :--- |
| [SmartphoneGroundContactBalanceEstimator.kt](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/app/src/main/java/com/atrainingtracker/banalservice/odometry/SmartphoneGroundContactBalanceEstimator.kt) | `314 / 1,500` | Zero-alloc 100-Hz ring buffers, Mode A pelvic yaw + midline AP->ML Schmitt gate (`peakIdx > icIdx && toIdx > peakIdx` guard), Mode B raw-`a` magnetometer-referenced `TYPE_ROTATION_VECTOR` + heading fallback, active negative-`tsMs` suppression, full 6-ring clearing on invalidation, `[40.0, 60.0]` clamping & `0.1%` rounding. |
| [SmartphoneRunningDynamicsEstimator.kt](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/app/src/main/java/com/atrainingtracker/banalservice/odometry/SmartphoneRunningDynamicsEstimator.kt) | `524 / 1,500` | Added `onGroundContactBalance` default callback, `isWorldYawReferenced` default flag, `onGyroscope`/`onTravelHeading`/`onTravelHeadingInvalidated`, immediate `suppressBalanceOnly()` single-`null` suppression, and complete cache reset hygiene. |
| [SmartphoneRunningDynamicsDsp.kt](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/app/src/main/java/com/atrainingtracker/banalservice/odometry/SmartphoneRunningDynamicsDsp.kt) | `468 / 1,500` | Added zero-alloc `StanceDetectionResult`, `OrderedDoubleRing`, short-arc double-cover-safe `computeBodyAngularVelocity()`, and raw-`a` `projectWorldLeftRawAcc()` (preserving bit-identical VO & GCT calibration from `ATT-10361`). |
| [AttFusedRunningDynamicsController.kt](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/app/src/main/java/com/atrainingtracker/banalservice/devices/AttFusedRunningDynamicsController.kt) | `262 / 1,500` | Leaf-locked `device -> rdLock` drain inside `applyOutputsSynchronized`, race-free `reset()`, unconditional GCTB unregister in `onTravelHeadingInvalidated()`, and complete teardown in `unregisterAllSensors()` & `applyOutputsLocked(isShuttingDown)`. |
| [AttFusedDeviceHardwareHelper.kt](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/app/src/main/java/com/atrainingtracker/banalservice/devices/AttFusedDeviceHardwareHelper.kt) | `544 / 1,500` | Forwarded `isWorldYawReferenced = (event.sensor.type == Sensor.TYPE_ROTATION_VECTOR)` and `TYPE_GYROSCOPE` samples into `runningDynamics`. |
| [AttFusedDevice.kt](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/app/src/main/java/com/atrainingtracker/banalservice/devices/AttFusedDevice.kt) & [SpeedAndLocationDevice_ATTFused.kt](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/app/src/main/java/com/atrainingtracker/banalservice/devices/SpeedAndLocationDevice_ATTFused.kt) | `660 / 1,500`, `531 / 1,500` | Wired `mGroundContactBalanceSensor`, authoritative post-`onNewLocation` `min(mSpeed, fusedSpeed)` + ENU heading, and immediate heading invalidation on `LocationUnavailable`/`unregisterSensors()` (excluding GCTB from `preserved` while keeping VO/GCT alive), indoor mode, stationary pin, decay tick, and stationary zero-speed. |
| [DeviceType.java](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/app/src/main/java/com/atrainingtracker/banalservice/devices/DeviceType.java) | `321 / 1,500` | Registered `DeviceType.ATT_FUSED` under `SensorType.GROUND_CONTACT_BALANCE` (`Rule 81`); `MySensorManager.RUNNING_DYNAMICS_PRIORITY` strictly preserves `RUN_SPEED > HRM > ATT_FUSED`. |
| [fusion_ekf.md](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/docs/architecture/detailed_design/fusion_ekf.md) & [banal_service.md](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/docs/architecture/detailed_design/banal_service.md) | `v1.0.30`, `v1.0.30` | Synced SWE.3 detailed design units, `REQ-FIL-080` requirement trace, `IF-SWE-04`, and `SYSREQ-TRK-010` traceability (`sysreq_live_tracking.md` & `system_software_traceability.md` `v2.0.9`). |

---

## 2. Empirical Pixel 10 + Polar H10 Telemetry Verification (`OfflineTelemetryReplayHarnessTest`)
| Capture (`aTrainingTracker_raw_telemetry`) | Key Verified Metrics (`REQ-FIL-080.3`) | Acceptance Target | Result |
| :--- | :--- | :--- | :---: |
| **`2026-12-07_173436`** (`#8`, paired Phone + Polar H10, rear hip) | `cov = 94.5%` (`3,278 / 3,467`), `114` 30-s bins; phone `50.16%` vs Polar H10 `50.81%`, **`bias = -0.65%`**, **`MAE = 0.78%`**, **`r = 0.632`**, `0` `nonWaistLeaks` | `cov >= 50%`, `|bias| <= 1.0%`, `MAE <= 1.0%`, `r >= 0.55`, `0` leaks | **PASS** |
| **`2026-12-02_190618`** (`#47`, centered rear hip) | `n = 2,222` published seconds, **`mean = 50.61%`**, `0` leaks | `mean in [49.5%, 52.0%]`, `0` leaks | **PASS** |
| **`2026-11-26_162202`** (`#55`, off-center front hip belt) | **`pub = 0 / 2,314 (0.00%)`** cleanly suppressed | `< 5%` published (`0%` false `54%` asymmetry) | **PASS** |
| **`2026-11-30_180637`** (`#46`, handheld run) | **`pub = 0`** | Strictly `0` emissions | **PASS** |

---

## 3. Tier-1 Verification, Live Emulator Smoke & Evidence Bundle
- **Targeted Unit & Contract Suites (`Tier 1 targeted: 37/37 PASS`, `0` failures/errors/skips, `:app:detekt` `0` findings)**:
  - `SmartphoneRunningDynamicsEstimatorTest`: `10/10` (`TST-FIL-080.1` Mode A `GYRO` + `ROTVEC`-diff `q -> -q` double-cover & sub-5 ms burst, Mode B raw-`a` `±8°` pelvic roll, single-`null` suppression incl. active negative-`tsMs` & post-invalidation fresh 16-step warm-up; `TST-FIL-079.*`, `TST-FIL-067.*`)
  - `AttFusedRunningDynamicsTest`: `5/5` (`TST-FIL-080.2` Rule-52 lazy lifecycle, `LocationUnavailable` GCTB clear + VO/GCT preservation, indoor/decay/reset/shutdown teardown, deterministic `flushOutputs()`/`onTravelHeadingInvalidated()`/`reset()` preemption race & unconditional unregister, legacy shim, `DeviceType`/`MySensorManager` `RUN_SPEED > HRM > ATT_FUSED`; `TST-FIL-067.3`)
  - `OfflineTelemetryReplayHarnessTest#replay_pairedRauskommen8AndCorpus_tracksPolarH10GctBalanceAndSuppressesOffCenterAndHandheld_tstFil080_3`: `1/1` (`TST-FIL-080.3`, synthetic + `#8`/`#47`/`#55`/`#46`)
  - Governance Contracts: `ArchitectureConformanceContractTest` `15/15`, `DetailedDesignParityContractTest` `3/3`, `InterfaceSignatureDriftContractTest` `3/3`.
- **Stage 6 Bounce 1/5 Heal**: Drained `pending*` under `rdLock` inside `applyOutputsSynchronized`, wrapped `reset()`, and unconditionally unregistered GCTB in `onTravelHeadingInvalidated()`; folded `tsMs >= 0L` into `onTravelHeading()` active suppression; cleared all 6 detrend/confidence rings in `clearConfidenceAndSideWindows()`; added `REQ-FIL-080` to `fusion_ekf.md` `**Requirement Trace**` (`v1.0.30`).
- **Live Emulator Runtime Smoke (`check-install-required` -> `INSTALL_REQUIRED=true`, `8` runtime files, `0` UI/string edits)**:
  - Executed inside `python3 tools/agent_emulator.py exec --ensure`: `:app:installDebug` on `Pixel_8_Android_15(AVD) - 15` (`emulator-5554`), cold launch `com.atrainingtracker.debug/...MainActivityWithNavigation` (`APP_PID=3684`, `CRASHES=NONE`), screenshot verified via `read_file` ([ATT-10360_emulator_smoke.png](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/docs/engineering/walkthroughs/img/ATT-10360_emulator_smoke.png)).
- **Living Docs & Machine Evidence Bundle**:
  - `verify_requirement_governance.py --sync-indexes`: `REQ-FIL-080` & `TST-FIL-080` promoted `[Verified]` with 100% master-table parity.
  - SHA-256 evidence bundle (`tools/auto_gate.py --ticket ATT-10360 --tier tier-a --base-ref sprint/2026-12-10_02_Spät --write-bundle`): [docs/engineering/test_evidence/tickets/ATT-10360/](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/docs/engineering/test_evidence/tickets/ATT-10360/).
