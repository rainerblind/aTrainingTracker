# Stage 5 Walkthrough: ATT-10833 — BLE CSC Packet-Cadence-Gated Wheel Decay & ATT Fused Isolation

**Ticket**: [ATT-10833](https://rainerblind.atlassian.net/browse/ATT-10833) | **Parent Epic**: [ATT-5910](https://rainerblind.atlassian.net/browse/ATT-5910) | **Risk Tier**: `tier-a` (`3 SP`, `Bug`, `severity-major`)  
**Target Release**: `V5.0.0` | **Active Sprint**: `2026-12-22_02_Spät` | **Branch**: `feature/ATT-10833` | **Gate 3**: `ATT-10852` (`PASS`) | **Date**: 2026-12-22

---

## 1. Summary of Implemented Changes
1. **Packet-Cadence-Gated Stalled Wheel Decay (`CscRevolutionTracker.kt`, `515 / 525` LoC)**:
   - Added pure-JVM (`0` `android.*` deps) leaf-`@Synchronized` packet-interval EWMA (`expectedPacketIntervalSec`, default `1.0 s`, `alpha = 0.25`, observed `0.10..2.0 s`, clamped `[1.0, 1.5] s`), `lastWheelPacketTimestampMs` (advancing across long pauses so EWMA resumes tracking immediately), and `activeDecayStartSec` (latched on first `DECAYED` tick for a C1-continuous quadratic taper across the ramp).
   - Preserved `prevPeriod * 1.25` decay start on arriving `deltaRevs == 0` packets (`REQ-SEN-048.1` `<= 2.1 m/s` @ `1.0 s`, `<= 1.1 m/s` @ `2.0 s`, `0.0 m/s` @ `2.5 s`), while gating stalled-notification `evaluateWheelDecay()` and `nextWheelDecayDelayMs()` (`ceil` ms rounding) on `max(prevPeriod * 1.25, clamp(expectedPacketIntervalSec * 1.35, 1.35 s, 2.0 s))`.
   - Reset cadence cleanly on `reset()`, `INITIAL_BASELINE`, and `IGNORED_OUT_OF_RANGE` (without mutating EWMA first).
2. **Synthetic `WheelStatus.DECAYED` Isolation From `AttFused` `var = 0.05` Fusion (`MySensorManager.java` `986 / 990` LoC, `BTLEBikeDevice.java` `474 / 485` LoC, `BTLEBikePowerDevice.java` `+0` LoC)**:
   - Added lock-free `ThreadLocal<Long> mSyntheticWheelDecaySensorId` (`beginSyntheticWheelDecay()` / `endSyntheticWheelDecay()`, cleared in `finally` & `shutDown()`) in `MySensorManager.java`; `attachWheelListenerToSensor()` suppresses `notifyWheelMeasurement(sensorId, speed, 0.05, now)` strictly when `mSyntheticWheelDecaySensorId` matches `sensorId`.
   - Updated `BTLEBikeDevice.applyWheelDecayUpdate()` to receive `@Nullable MySensorManager wheelEventTarget` from both `onWheelDecayTimerFired()` and `applyWheelSample()` (automatically covering both BLE CSC and `BTLEBikePowerDevice` CPS while keeping `0` `notifyWheelRevolutions` per `REQ-SEN-042.4`), wrapping `WheelStatus.DECAYED` `speedSensor.newValue()` in `try/finally` suppression while keeping smooth cockpit `mSpeedSensor`/`mPaceSensor` decay and keeping `IDENTICAL_TICK_ZEROED` (`0.0 m/s`) forwarded to `AttFusedDevice` / `WheelSpeedFreshnessTracker` (`REQ-FIL-070.1`).
   - Kept `ANTBikeSpeedDevice`, `ANTBikeSpeedAndCadenceDevice`, `AttFusedDevice`, `AttFusedHorizontalController`, and `WheelSpeedFreshnessTracker` `+0` LoC untouched.
3. **Living Documentation & SWE.3 Sync**:
   - Promoted `REQ-SEN-048` (`.1`–`.4`, `req_tracking_cockpit_part4.md` `v1.0.88`, 100% `REQ-PRO-161` Q1–Q5 & 4-field Chesterton's Fence compliant) and `TST-SEN-048` (`.1`–`.5`, `tst_tracking_cockpit_part3.md` `v1.0.105`) to `[Verified]` with synced `docs/requirements.md` and `docs/tests.md`.
   - Synced SWE.3 living detailed designs: `docs/architecture/detailed_design/my_btle_device.md` (`v1.0.59`) and `docs/architecture/detailed_design/banal_service.md` (`v1.0.57`).

## 2. Acceptance Criteria & Verification Matrix
| Criterion / Requirement | Verification Method & Concrete Test Evidence | Status |
| :--- | :--- | :---: |
| **AC-1 (`REQ-SEN-048.3`)**: `60 s` steady `1 Hz` `5.7`/`10.0 m/s` + `±150 ms` jitter -> `0` mid-interval `DECAYED` fires, speed `±0.1 m/s`, `0` `4.24 m/s` dips | `CscRevolutionTrackerTest#testWheel_steady1HzHighSpeedWithJitter_noMidIntervalDecayAndCadenceGraceAdapts_tstSen048_4` (`@Tst("TST-SEN-048.4")`) + `AttFusedDeviceTest#testBleCsc1HzSteadyAndUrbanReplay_noSyntheticDecayPollutionAndDistanceWithin2Percent_tstSen048_5` | **PASS** |
| **AC-2 (`REQ-SEN-048.1`, `.2`, `.3`)**: Braking decay & standstill zeroing (`<= 2.1` @ `1.0 s` arriving, `NO_UPDATE` @ `1.0 s` + post-grace `DECAYED` >= `1,351 ms` stalled, `<= 1.1` @ `2.0 s`, `0.0` @ `<= 2.5 s`, `1.5 m/s` climbing intact) | `CscRevolutionTrackerTest` (`@Tst("TST-SEN-048.1")`–`TST-SEN-048.3`, `21/21` PASS) + `BTLEMeasurementParsingTest#testBleCscWheelDecay_brakingNotificationsAndStalledTimeout_decaysToZeroWithoutDistanceDrift_tstSen048_3` (`28/28` PASS) | **PASS** |
| **AC-3 (`REQ-SEN-048.4`)**: `0` `DECAYED` ticks into `WheelMeasurementListener(..., 0.05)` (CSC & CPS, `try/finally` + `shutDown`), `IDENTICAL_TICK_ZEROED` `0.0 m/s` forwarded, `DISTANCE_m_att_fused` within `<= 2%` of front wheel / GPS | `BTLEMeasurementParsingTest#testBleCscAndCps_decayedUpdatesIsolatedFromWheelMeasurementListenerWhileComputedAndZeroForward_tstSen048_5` + `AttFusedDeviceTest#testBleCsc1HzSteadyAndUrbanReplay_noSyntheticDecayPollutionAndDistanceWithin2Percent_tstSen048_5` (`35/35` PASS, incl. `att10630` dual-wheel replay) | **PASS** |

## 3. Execution Scope, Static Checks & Evidence Bundle
- **Targeted Tier-1 Verification (`--rerun`, incremental)**: `CscRevolutionTrackerTest` (`21/21`), `BTLEMeasurementParsingTest` (`28/28`), `AttFusedDeviceTest` (`35/35`), plus full `auto_gate.py` dependency-selected suite (including `BTLEBikePowerDeviceWatchdogTest`, `WheelSpeedFreshnessTrackerTest`, `ANTBikeSpeedDeviceTest`, `ANTBikeSpeedAndCadenceDeviceTest`, `MySensorManagerPriorityTest`, `SensorAndDeviceConcurrencyStressTest`, `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`, `InterfaceSignatureDriftContractTest`).
- **On-Device / Emulator Scope**: Non-UI BLE sensor / fusion runtime bugfix (`0` UI/Compose/resource/localization edits); verified in Stage 5 via targeted unit, integration, and dual-wheel `AttFusedDevice` replay suites (`agent_emulator.py check-install-required` reports `INSTALL_REQUIRED=true` for `banalservice` runtime files for Stage 6 emulator smoke verification).
- **Static Analysis & Governance**: `tools/auto_gate.py --ticket ATT-10833 --tier tier-a --base sprint/2026-12-22_02_Spät --write-bundle --advance-jira` (`detekt_diff`, `pmd`, `loc_budgets`, `verify_requirement_governance.py`, `ANT-Android-SDKs = 160000`).
- **Machine-Generated Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-10833/manifest.json`](../test_evidence/tickets/ATT-10833/manifest.json).
