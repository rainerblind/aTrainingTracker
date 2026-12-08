# Stage 5: Verification Walkthrough - ATT-10322: Preserve BLE Wheel Distance Accumulation Across Mid-Workout GATT Disconnects

**Ticket**: `ATT-10322` (`2 SP`, `Bug`, `tier-a`, `severity-major`) | **Parent Epic**: `ATT-5910` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-08_02_Spät` (Sprint 520) | **Branch**: `feature/ATT-10322` (rebased onto `sprint/2026-12-08_02_Spät` `7620cfdb`) | **Gate 3**: `ATT-10327` (`PASS` / `Erledigt`)  
**Requirements**: `REQ-SEN-042` (`REQ-SEN-042.1`–`.4`) `[Verified]` | **Test Specs**: `TST-SEN-042` (`TST-SEN-042.1`–`.4`) `[Verified]`  
**Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-10322/`](../test_evidence/tickets/ATT-10322/) (`manifest.json`, `evidence_summary.json`, `junit_summary.json`) | **Date**: 2026-12-08

---

## 1. Implementation Summary & LoC Budget Compliance
All production changes meet Gate 3 (`ATT-10327`) LoC ceilings with zero UI/Compose/resource/DB changes (`Localization Parity: N/A - 0 string changes`) and zero edits to `BTLEBikePowerDevice.java` (`425` LoC, inherits shared `BTLEBikeDevice.applyWheelSample()`), `MyAccumulatorSensor.java` (`235` LoC), or `MyBTLEDevice.java` (`1,498` LoC):

| File (`app/src/main/java/com/atrainingtracker/banalservice/devices/bluetooth_le/...`) | LoC / Cap | Summary |
| :--- | :---: | :--- |
| `CscRevolutionTracker.kt` | `251 / 260` | Added `WheelStatus.IGNORED_OUT_OF_RANGE`, `WheelUpdate.deltaDistanceMeters` & `timeDiff`, `MAX_PLAUSIBLE_WHEEL_SPEED_MPS = 70.0` & `MAX_PLAUSIBLE_WHEEL_REV_DIFF = 10_000L` plausibility guard with `initWheelRevolutions` re-anchoring, and leaf-only `@Synchronized` on `processWheel()`/`processCrank()`/`reset()`. |
| `BTLEBikeDevice.java` | `266 / 275` | Switched `applyWheelSample()` (shared by `BTLEBikeSpeedDevice`, `BTLEBikeSpeedAndCadenceDevice`, and `BTLEBikePowerDevice`) from `accumulate(update.getDistanceMeters())` to `increment(deltaDistanceMeters)` on `mDistanceSensor` & `mLapDistanceSensor` (guarded finite `>= 0.0`), and added `IGNORED_OUT_OF_RANGE` warning branch skipping sensor & `notifyWheelRevolutions` updates. |

* **Living SWE.3 & Traceability Docs**: Synced `docs/architecture/detailed_design/my_btle_device.md` (`v1.0.25`), `docs/system/sysreq_live_tracking.md` (`v2.0.1`), `docs/system/system_software_traceability.md` (`v2.0.1`), `REQ-SEN-042` (`v1.0.187`), `TST-SEN-042` (`v1.0.202`), `docs/requirements.md`, and `docs/tests.md`.

---

## 2. Verification Results (Tier 1 Targeted Unit, Integration & Contract Scope)
* **On-Device / Emulator Check**: Skipped cleanly per `stage5-verification/SKILL.md` §2 (non-UI pure BLE telemetry driver & revolution tracker fix; `0` UI/Compose/Activity/Fragment/Manifest/resource/DB edits).
* **Governance & Static Analysis**: `python3 tools/verify_requirement_governance.py --sync-indexes` **PASS (`exit 0`)**; `tools/auto_gate.py --ticket ATT-10322 --tier tier-a --base-ref sprint/2026-12-08_02_Spät --write-bundle --advance-jira` verifies diff-scoped Detekt, safety linters, deliverable integrity, and dependent unit tests.

| Suite (`Tier 1 Targeted + Integration + Governance Contracts`) | Result | Verified Scope |
| :--- | :---: | :--- |
| `BTLEMeasurementParsingTest` | **25/25 PASS** | `6` `@Tst("TST-SEN-042.*")` tests (mid-workout disconnect/reconnect across `BTLEBikeSpeedDevice`, `BTLEBikeSpeedAndCadenceDevice`, `BTLEBikePowerDevice`; `> 64 s` CSC / `> 32 s` CPS aliased rollover; battery-pull reset `0` across disconnect & mid-connection; `UINT32` wrap across reconnect; paused/not-tracking/auto-paused gating; `newLap()` before/after disconnect) + `TST-SET-126.2` initial-packet continuity (`2.096 * 3`) |
| `CscRevolutionTrackerTest` | **16/16 PASS** | `5` `@Tst("TST-SEN-042.2")` tests (`deltaDistanceMeters` & `UINT32` wrap `0xFFFFFFFE -> 2`, battery-pull rollback `444 -> 0` / `1 -> 0` / `calibrationFactor = 0.0`, `70.0 m/s` inclusive boundary vs `72.0 m/s` spike, negative/NaN/Inf `calibrationFactor`, `timeDiff == 0` burst safety) + all legacy CSC/CPS regressions |
| `MyAccumulatorSensorTest` | **7/7 PASS** | Accumulator `increment()`, pause gating, silent `deactivateSensor()`, `reset()`/`resetTo()` contracts |
| `AccumulatorTest` | **5/5 PASS** | Core accumulator math and listener notification contracts |
| `HardwareHalIngestionIntegrationTest` | **5/5 PASS** | End-to-end hardware HAL telemetry ingestion parity |
| `ArchitectureConformanceContractTest` | **14/14 PASS** | Monolith & `1,500`-LoC ratchet compliance |
| `DetailedDesignParityContractTest` | **3/3 PASS** | SWE.3 `my_btle_device.md` symbol & doc parity (`REQ-PRO-114`) |
| `InterfaceSignatureDriftContractTest` | **3/3 PASS** | Public JVM/Kotlin ABI stability |
| **Total Verified Tier-1 Scope** | **78/78 PASS** | **0 failures, 0 errors, 0 skipped** (full suite deferred to Tier-2 / Weekly per `Rule 7.5`) |

---

## 3. Acceptance Criteria Traceability
| Requirement / AC | Status | Verification Evidence |
| :--- | :---: | :--- |
| `REQ-SEN-042.1` / AC-1 (Zero negative-increment drops across all 3 BLE wheel drivers + `mLapDistanceSensor` parity) | **Verified** | `BTLEMeasurementParsingTest#testAllThreeBleWheelDrivers_midWorkoutDisconnectReconnect_preservesDistanceAndLapWithoutNegativeIncrementWarning_tstSen042_1` (`948.384 -> 954.792 m`, `0` `Log.w("MyAccumulatorSensor", ...)`, `mLapDistanceSensor` exact match) |
| `REQ-SEN-042.2` / AC-2 (`> 64 s` CSC / `> 32 s` CPS timer rollover disconnect safety without aliased speed spike) | **Verified** | `BTLEMeasurementParsingTest#testBleWheelDrivers_over64sCscAnd32sCpsDisconnect_reanchorsWithoutAliasedSpeedSpikeAndPreservesDistance_tstSen042_2` |
| `REQ-SEN-042.3` / AC-2 (Battery-pull counter reset to `0`, `> 70 m/s` spike rejection, `UINT32` wrap preservation) | **Verified** | `CscRevolutionTrackerTest` (5 `@Tst("TST-SEN-042.2")` tests) + `BTLEMeasurementParsingTest` (`batteryPullCounterResetToZero` & `uint32RevolutionWrapAcrossReconnect`) |
| `REQ-SEN-042.4` / AC-3 (Paused / auto-paused / not-tracking gating, `newLap()` parity, untouched contracts & LoC caps) | **Verified** | `BTLEMeasurementParsingTest` (2 `@Tst("TST-SEN-042.3")` tests) + `MyAccumulatorSensorTest`, `AccumulatorTest`, `HardwareHalIngestionIntegrationTest`, Governance Contracts |
