# Stage 2: Requirement & Test Specification - ATT-10690: Fix BTLEBikePowerDevice Silent-Stream Freeze

**Ticket**: `ATT-10690` (`3 SP`, `Bug`, `tier-a`, `severity-major`) | **Parent Epic**: `ATT-5910` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-17_03_Nacht` | **Branch**: `feature/ATT-10690` | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-18

---

## 1. Formal Requirement Specification (`REQ-CON-078`, `[Planned]`)
Added to `docs/requirements/req_tracking_cockpit_part3.md` (`v1.0.249`, `DOC-REQ-TRK-P3`) and linked bidirectionally under `SYSREQ-TRK-001` & `SYSREQ-TRK-002` in `docs/system/sysreq_live_tracking.md` (`v2.0.58`) and `docs/system/system_software_traceability.md` (`v2.0.64`), with master indexes synchronized via `verify_requirement_governance.py --sync-indexes`. **Attributes (`REQ-PRO-077`, `REQ-PRO-161` Q1–Q5)**: `Priority: High`, `Type: Functional`, `Verification Method: Unit, Integration`, `Target Release: V5.0.0`, `Localization Parity: N/A - 0 string changes`.
* **`REQ-CON-078.1` (Stale Cycling-Power Telemetry Expiration & Accumulator Preservation)**: While connected to the BLE Cycling Power service (`0x1818` / `0x2A63`) without paused GATT operations, the BLE cycling power device SHALL clear instantaneous power and any supported pedal power balance, crank cadence, wheel speed, and pace sensors to `null` once `6 s` elapse without a valid `0x2A63` measurement notification, while leaving cumulative total and lap wheel distance accumulators unchanged.
* **`REQ-CON-078.2` (Legitimate `0 W` Coasting Preservation & Malformed-Packet Rejection)**: Whenever a valid `0x2A63` measurement packet arrives—including `0 W` coasting packets—the BLE cycling power device SHALL publish the measured wattage, reset the staleness timeout, and disarm any pending silent-connection recovery, while ignoring truncated or malformed packets without clearing active recovery timers.
* **`REQ-CON-078.3` (Two-Stage `0x2A63` Silent-Connection Watchdog & Single CCCD Write Retry)**: When zero valid `0x2A63` measurement packets arrive for `12 s` after initial service configuration or after mid-stream telemetry silence while GATT remains connected and unpaused, the BLE cycling power device SHALL first re-enable `0x2A63` notifications with a `0x2902` CCCD write (retrying an active-handle failed `0x2A63` CCCD write at most once) and trigger a clean disconnect-and-reconnect cycle if silence persists across a second `12 s` interval.
* **`REQ-CON-078.4` (Lifecycle Teardown Cleanup & Pause Suppression)**: Upon GATT disconnect, GATT pause, teardown cleanup, or device shutdown, the BLE cycling power device SHALL cancel all pending staleness and silent-connection recovery timers so no stale callback mutates sensor values, re-enables notifications, or initiates reconnection after teardown or while GATT operations are paused.

---

## 2. Acceptance Criteria (`Given-When-Then`) & Invariants
* **AC-1 (Stale Power Clearing — `REQ-CON-078.1`)**: *Given* `BTLEBikePowerDevice` is `CONNECTED_WITH_SERVICE` and received `205 W` (plus optional balance/cadence/speed/pace/distance), *When* `>= 6 s` elapse without another valid `0x2A63` notification, *Then* `mPowerSensor` (and supported balance/cadence/speed/pace sensors) clear to `null`, cumulative `mDistanceSensor`/`mLapDistanceSensor` stay intact, and downstream `CyclingPowerMetricsDevice` stops ingesting frozen `205 W`.
* **AC-2 (Legitimate `0 W` Coasting — `REQ-CON-078.2`)**: *Given* `BTLEBikePowerDevice` continuously receives `0 W` `0x2A63` packets at `1 Hz`, *When* virtual time advances beyond `6 s` and `12 s`, *Then* `mPowerSensor.getValue()` stays `0`, the silent watchdog stays `DISARMED`, and zero CCCD re-enables or reconnects occur.
* **AC-3 (Automatic Silent-Connection Recovery & `1x` CCCD Retry — `REQ-CON-078.3`)**: *Given* `0x2A63` notifications stop arriving (either immediately after `configureServices` or mid-stream after `205 W` during LESC bonding) while GATT stays connected, *When* the `12 s` silent window elapses, *Then* `BTLEBikePowerDevice` re-enables `0x2A63` (`setCharacteristicNotification` + `0x2902` CCCD write), disarms if packets resume, or triggers `triggerSilentConnectionReconnect()` if silence persists across a second `12 s` window; a failed `0x2A63` CCCD write on the active GATT retries strictly once.
* **AC-4 (Lifecycle Cleanup — `REQ-CON-078.4`)**: *Given* armed staleness and/or silent-connection watchdogs on `BTLEBikePowerDevice`, *When* `unregisterSensors()`, `onGattTeardownCleanup()`, `pauseGattOperations()`, or `shutDown()` executes, *Then* all pending runnables are cancelled, watchdog state resets to `IDLE`, and any previously captured runnable is a strict no-op.
* **Invariants**: `REQ-CON-014` truncated/malformed packet resilience; `REQ-CON-022.1` pedal balance reference normalization; `REQ-CON-024` / `REQ-SEN-042` `CscRevolutionTracker` rollover & distance accumulator continuity; `REQ-CON-054.3` `BleHrmSilentConnectionWatchdog` / `BTLEHeartRateDevice` behavior untouched; `0` `strings.xml` edits.

---

## 3. Bidirectional Traceability Matrix (`REQ-CON-078` <-> `TST-CON-079`) & Localization
| Requirement | Test Spec | Planned Automated Test Suites & `@Tst` Targets |
| :--- | :--- | :--- |
| `REQ-CON-078.1` | `TST-CON-079.1` | `BlePowerStreamWatchdogTest#testMonotonicStalenessAndTwoStageWatchdogTransitions_tstCon079_1`, `BTLEBikePowerDeviceWatchdogTest#testStalePowerClearsInstantaneousSensorsPreservingAccumulatorsAndMetrics_tstCon079_1` |
| `REQ-CON-078.2` | `TST-CON-079.2` | `BTLEBikePowerDeviceWatchdogTest#testZeroWattCoastingPreservedAndTruncatedPacketsDoNotDisarmWatchdog_tstCon079_2`, `BTLEMeasurementParsingTest` |
| `REQ-CON-078.3` | `TST-CON-079.3` | `BTLEBikePowerDeviceWatchdogTest#testSilentConnectionWatchdogReenablesCccdThenReconnectsAndRetriesFailedCccdOnce_tstCon079_3`, `BleHrmSilentConnectionWatchdogTest` |
| `REQ-CON-078.4` | `TST-CON-079.4` | `BTLEBikePowerDeviceWatchdogTest#testDisconnectPauseTeardownAndShutdownCancelPendingTimers_tstCon079_4`, `MyBTLEDeviceLifecycleTest`, `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest` |

* **9-Language Localization Parity**: `N/A - 0 string changes` (`0` edits to `app/src/main/res/values*/strings*.xml`).
* **Chesterton's Fence Archaeology**: Exempt (net-new `REQ-CON-078` / `TST-CON-079`; zero existing requirements modified or weakened).
