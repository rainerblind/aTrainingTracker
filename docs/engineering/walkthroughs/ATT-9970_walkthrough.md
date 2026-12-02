# Stage 5 Walkthrough: ATT-9970 - Smartphone Hip-Belt Running Dynamics (VO & GCT)

**Ticket**: [ATT-9970](https://atrainingtracker.atlassian.net/browse/ATT-9970) | **Parent Epic**: [ATT-8190](https://atrainingtracker.atlassian.net/browse/ATT-8190) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a` (`3 SP`)  
**Requirements**: `REQ-FIL-067` (`.1`–`.4`) `[Verified]` | **Tests**: `TST-FIL-067` (`.1`–`.4`) `[Verified]` | **Localization Parity**: `N/A - 0 string changes`  
**Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-9970/`](../test_evidence/tickets/ATT-9970/) (`evidence_summary.json` + SHA-256 `manifest.json`)  
**Author**: AI Agent 1 (Lane 2 Author) | **Date**: 2026-12-02

---

## 1. Implementation Summary & LoC Compliance (`REQ-FIL-067`)
| File (`app/src/main/java/com/atrainingtracker/...`) | Final LoC | Plan Budget | Implemented Responsibility |
| :--- | ---: | :--- | :--- |
| `banalservice/odometry/SmartphoneRunningDynamicsEstimator.kt` | `419` | `<= 420` | Pure-Kotlin zero-alloc `100 Hz` `ACC+ROTVEC` VO/GCT estimator (4-/3-elem `ROTVEC` with `abs(gridTs - lastRotVecTs) <= 2 s` & monotonic `ROTVEC` guard + gravity-LPF fallback, pre-resample `> 500 ms` gap & `< 40 Hz` rate guard, `RUN_WAIST_HIP` + `>= 130 spm` double gate, VO co-validity guard for GCT) |
| `banalservice/odometry/SmartphoneRunningDynamicsDsp.kt` | `317` | helper | Stateless quaternion world-Z projection, detrended double-integration VO (`[5.0, 13.0] cm`), `8.0 Hz` stance LPF `0.10`-threshold sub-sample GCT (`MIN_STANCE_AMPLITUDE_MPS2 = 6.0 m/s²`, `140..400 ms`), `FixedRollingMean` |
| `banalservice/devices/AttFusedRunningDynamicsController.kt` | `198` | `<= 220` | Strict leaf lock (`rdLock`) + out-of-lock `applyOutputsSynchronized` Rule-52 dynamic `VERTICAL_OSCILLATION`/`GROUND_CONTACT_TIME` sensor lifecycle |
| `banalservice/odometry/SmartphoneImuCadenceEstimator.kt` | `1,121` | `<= 1,125` | `@Volatile latestCadence` for race-free cross-thread reads from `100 Hz` RD hotpath |
| `banalservice/devices/AttFusedDeviceHardwareHelper.kt` | `499` | `<= 540` | Optional `runningDynamics` parameter on `dispatchHorizontalImuEvent` forwarding `ACC` & `ROTVEC` |
| `banalservice/devices/AttFusedDevice.kt` | `508` | `<= 530` | Composes `runningDynamicsController`; preserves across `LocationUnavailable()`; wires `onCarriageModeChanged`, `handleSportTypeChanged`, `removeAndUnregisterHorizontalSensors`, `onAccumulatorsReset`, `shutDown` |
| `banalservice/devices/SpeedAndLocationDevice_ATTFused.kt` | `425` | `<= 440` | Legacy shim parity wiring `runningDynamicsController` across all lifecycle hooks |
| `banalservice/sensor/MySensorManager.java` | `757` | `<= 765` | `RUNNING_DYNAMICS_PRIORITY = { RUN_SPEED, HRM, ATT_FUSED }` registered & returned by `getPriorityArray()` |
| `banalservice/devices/DeviceType.java` | `310` | `<= 315` | Exposes `ATT_FUSED` alongside `HRM` for `VERTICAL_OSCILLATION` & `GROUND_CONTACT_TIME` |

* **Non-UI / Zero-String Impact**: `0` XML/Compose/string changes; `PolarH10RunningDynamicsEstimator` untouched; `docs/architecture.md`, `fusion_ekf.md`, `banal_service.md`, and `sysreq_live_tracking.md` synchronized.

## 2. Verification Matrix (Tier 1 Targeted Scope + Static Analysis + Emulator)
* **Explicit Scope**: Tier 1 targeted Gradle unit, corpus replay, and architecture contract suites (`11` suites, **`95/95 PASS`**, `0` failures/errors/skipped, `--rerun`) + `:app:detekt` (**`0` findings**, `0` compiler warnings on all ATT-9970 files):

| Suite (`com.atrainingtracker...`) | Result | Coverage (`TST-FIL-067`) |
| :--- | :---: | :--- |
| `banalservice.odometry.SmartphoneRunningDynamicsEstimatorTest` | `5/5 PASS` | `TST-FIL-067.1`/`.2`: 4-/3-elem `ROTVEC`, 50 Hz `ROTVEC`-before-`ACC` & `+2..+10 ms` lead under ±25° belt sway, monotonic `ROTVEC` guard, stale fallback, `50/100/200 Hz`, spring-mass VO/GCT, gap/rate/standstill/`NaN`, all non-waist modes, `< 130 spm`, bike bumps |
| `banalservice.devices.AttFusedRunningDynamicsTest` | `2/2 PASS` | `TST-FIL-067.3`: Rule-52 registration, `LocationUnavailable()` survival, `handleSportTypeChanged`, fusion toggle reset, `onAccumulatorsReset`, `shutDown`, legacy shim parity |
| `banalservice.devices.AttFusedDeviceTest` | `9/9 PASS` | Unified `AttFusedDevice` horizontal/vertical/lifecycle regression |
| `banalservice.sensor.MySensorManagerRunningDynamicsPriorityTest` | `1/1 PASS` | `TST-FIL-067.4`: `RUN_SPEED > HRM > ATT_FUSED` live `ProxySensor` precedence & disconnect failover |
| `banalservice.devices.DeviceTypeSensorMappingTest` | `3/3 PASS` | `TST-FIL-067.4`: `VERTICAL_OSCILLATION`/`GROUND_CONTACT_TIME` -> `HRM + ATT_FUSED` |
| `banalservice.database.DevicesDatabaseManagerTest` | `18/18 PASS` | `TST-FIL-067.4`: device-list parity (`listOf(1L, 8L)`) |
| `trainingtracker.ui.tracking.controltracking.SensorSourceDialogPriorityTest` | `8/8 PASS` | `TST-FIL-067.4`: picker ranking (`HRM < ATT_FUSED`) |
| `banalservice.replay.OfflineTelemetryReplayHarnessTest` | `29/29 PASS` | `TST-FIL-067.4`: 17-col CSV, synthetic & Pixel 10 corpus benchmarks + 100% suppression across all 14 walking/cycling sessions (incl. `2026-11-23_182416`) |
| `trainingtracker.build.ArchitectureConformanceContractTest` | `14/14 PASS` | SWE.2/LoC/package contracts |
| `trainingtracker.build.DetailedDesignParityContractTest` | `3/3 PASS` | SWE.3 detailed design symbol parity |
| `trainingtracker.build.InterfaceSignatureDriftContractTest` | `3/3 PASS` | Public ABI contract guard |

## 3. Real-World Pixel 10 Corpus Metrics (`OfflineTelemetryReplayHarnessTest`)
* **`2026-11-26_162202` (`RUN_WAIST_HIP`, vs simultaneous Polar H10 ground truth)**:
  * **Vertical Oscillation**: `n = 2,305` paired s, **bias `-0.413 cm`** (`|bias| <= 1.0`), **MAE `0.476 cm`** (`<= 1.0`), **Pearson `r = 0.933`** (`>= 0.85`).
  * **Ground Contact Time**: `n = 2,285` paired s, **bias `+0.82 ms`** (`|bias| <= 15`), **MAE `13.34 ms`** (`<= 25`).
  * **Non-waist-hip leaks** (including walking breaks): **`0`**.
* **100% Suppression Corpus**: `2026-11-30_180637` (`RUN_HANDHELD`, `0` non-waist leaks & `0` direct emissions) and all **14 archived walking/cycling sessions** (including `2026-11-28_090621` after bike-bump amplitude + VO co-validity hardening) emitted strictly **`0` VO and `0` GCT samples**.

## 4. Emulator Verification & Governance
* **Live Emulator (`emulator-5554`, `Pixel_8_Android_15`)**: `agent_emulator.py exec --ensure` ran `:app:installDebug` (`BUILD SUCCESSFUL`), cold-launched `com.atrainingtracker.debug/...MainActivityWithNavigation` (`Status: ok`, `PID=5778`), and confirmed `0` crashes / `0` fatal exceptions in `logcat`.
* **Governance & Auto-Gate**: `verify_requirement_governance.py` (`0` errors) and `auto_gate.py --ticket ATT-9970 --tier tier-a --write-bundle --advance-jira` (`PASS`) archived the verified bundle and transitioned `ATT-9970` to `Final Review (Agent)` on preserved `feature/ATT-9970`.
