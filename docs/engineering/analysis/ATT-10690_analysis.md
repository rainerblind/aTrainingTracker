# Stage 1: Problem Domain & Root Cause Analysis - ATT-10690: Fix BTLEBikePowerDevice Silent-Stream Freeze

**Ticket**: `ATT-10690` (`3 SP`, `Bug`, `tier-a`, `severity-major`) | **Parent Epic**: `ATT-5910` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-17_03_Nacht` | **Branch**: `feature/ATT-10690` (base `sprint/2026-12-17_03_Nacht`) | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-18

---

## 1. Problem Domain, Root Cause Analysis & Codebase Audit
* **Observed Production Defect (Pixel 10, 2026-12-17, workout `_id=8500`)**: `BTLEBikePowerDevice` (`0x1818` / `0x2A63`) connected pre-bond (`bondState=10`) and received `205 W`. After LE LESC bonding/encryption (`encryptionChangeCallback: status=0, enabled=true`), the pre-bond `0x2A63` notification stream went permanently silent while GATT stayed `CONNECTED_WITH_SERVICE`. Although BlueZ continued emitting varying watts and `Leistung 3s Ø` (`cPowerFilter`) expired to `-- W`, `mPowerSensor.mValue` remained latched at `205`, poisoning all 649 workout samples (`MIN=MAX=AVG=205.0`), `W/kg`, `NP`, `IF`, `TSS`, `W'bal`, and `MMP` (`5s`/`1m`/`5m`/`20m`).
* **Forensic Codebase Root Causes**:
  1. **No Staleness Expiration on `BTLEBikePowerDevice` (`BTLEBikePowerDevice.java:80-89, 288-424`)**: `mPowerSensor`, `mPowerBalanceSensor`, `mCadenceSensor`, `mSpeedSensor`, and `mPaceSensor` only update inside `measurementCharacteristicUpdate()` and clear solely on `unregisterSensors()` (`MyDevice.java:235-237`). When `0x2A63` goes silent without a GATT disconnect, `MySensor.getValue()` returns the last wattage indefinitely.
  2. **Raw Fallback Amplification in `CyclingPowerMetricsDevice` (`CyclingPowerMetricsDevice.java:658-669, 760-773`)**: Once `cPowerFilter` (`3 s` moving average) expires to `null`, `calculateMetrics()` falls back to `mMySensorManager.getSensor(SensorType.POWER).getSensorData().getValue()`, feeding the frozen `205 W` back into `W/kg`, `Work kJ`, `NP`, `IF`, `TSS`, `W'bal`, and `MMP`. Clearing `mPowerSensor.newValue(null)` causes both `cPowerFilter` and the raw fallback to return `null` (gating line `:769` cleanly).
  3. **No Silent-Connection Watchdog or CCCD Write Retry**: Unlike `BTLEHeartRateDevice.java:77-87, 279-385`, `BTLEBikePowerDevice` neither overrides `configureServices()` to arm a silent-connection watchdog nor overrides `onDescriptorWriteCompleted()` to retry a failed `0x2A63` `0x2902` CCCD write once.

---

## 2. Independent Peer Review & Verification (4-Augen-Prinzip)
* **Critical Finding — Mid-Stream vs. Cold-Connect Silence (`BleHrmSilentConnectionWatchdog.kt:68-73`)**: `BleHrmSilentConnectionWatchdog.onHrPacketReceived()` transitions permanently to `State.DISARMED` on packet #1. In `BTLEHeartRateDevice`, mid-stream post-bond silence was rescued by `PolarHrStreamHealthMonitor.evaluateStaleness()` (`:148-150`, `:291-294`), NOT by `BleHrmSilentConnectionWatchdog` alone. In the 2026-12-17 incident, `ATT-Pwr` had *already* received `205 W` before bonding silenced `0x2A63`. Therefore, `BTLEBikePowerDevice` **MUST** arm the 2-stage watchdog on BOTH (a) initial `configureServices()` (cold silent connect) AND (b) mid-stream staleness expiration (re-arming `ARMED_INITIAL` so `12 s` total silence triggers `REENABLE_CCCD` and `+12 s` triggers `triggerSilentConnectionReconnect()`).
* **Accumulator & Tracker Preservation (`BTLEBikePowerDevice.java:79-89, 259-271`)**: `mDistanceSensor` and `mLapDistanceSensor` are `MyDoubleAccumulatorSensor`s (`REQ-SEN-042`) and MUST NOT be cleared to `null` on telemetry staleness (only instantaneous `mPowerSensor`, `mPowerBalanceSensor`, `mCadenceSensor`, `mSpeedSensor`, and `mPaceSensor`). `mCscRevolutionTracker` remains preserved across brief staleness so CCCD recovery retains wheel-distance continuity, while `unregisterSensors()` continues resetting it on disconnect/reconnect (well below the `32 s` 2048-Hz `UINT16` rollover).
* **Lifecycle Teardown & Thread-Safety (`MyBTLEDevice.java:748-789, 978-992, 1014-1044`)**: `unregisterSensors()` and `onDescriptorWriteCompleted()` can execute on BLE Binder threads while `measurementCharacteristicUpdate()` and `configureServices()` execute on Main Looper (`mHandler`). `pauseGattOperations()` skips `unregisterSensors()`/`onGattTeardownCleanup()` if called while already disconnected; overriding `unregisterSensors()`, `onGattTeardownCleanup()`, `pauseGattOperations()`, and `shutDown()` plus leaf-synchronized generation guards eliminates every `Handler` leak and cross-thread race.
* **Monotonic Clock & Plain-JVM Safety**: Using `SystemClock.elapsedRealtime()` (with `RuntimeException` fallback to `System.currentTimeMillis()` for unmocked plain-JVM tests like `BTLEMeasurementParsingTest`, plus an injectable clock) avoids wall-clock/NTP jumps without breaking `coding_standards.md §5.1`.
* **LoC & PMD Baselines**: `BTLEBikePowerDevice.java` is `425 / 1,500` LoC with `14` existing `UnusedPrivateField`/`UnusedPrivateMethod` entries in `app/pmd-baseline.xml` (do not disturb baseline entries; introduce `0` new PMD/Detekt findings). `BleHrmSilentConnectionWatchdog.kt` is `124` LoC and can be composed untouched without risking `BTLEHeartRateDevice`/`PolarOnlineStreamingBridge` regressions.

---

## 3. Scope Grounding, Non-Goals & Complexity Audit
* **In-Scope**: (1) Pure-JVM `BlePowerStreamWatchdog.kt` composing `BleHrmSilentConnectionWatchdog` + monotonic `6 s` staleness state + `1x` CCCD retry gate; (2) `BTLEBikePowerDevice.java` staleness clearing, `0x2A63` CCCD recovery + `1x` write retry, and strict disconnect/pause/teardown/shutdown cleanup; (3) deterministic unit tests covering AC 1–4; (4) `docs/architecture/detailed_design/my_btle_device.md` SWE.3 sync (`REQ-PRO-114`).
* **Out-of-Scope / Non-Goals**: Modifying `BTLEHeartRateDevice`, `PolarOnlineStreamingBridge`, `BleHrmSilentConnectionWatchdog`, `BTLEBikeDevice`, `CyclingPowerMetricsDevice`, `TrackerService`, or UI/strings (`0` `strings.xml` edits).
* **Sizing & Risk Tier**: `3 SP` confirmed (`<= 5 SP` Fibonacci ceiling); **`tier-a`** (`severity-major` BLE sensor protocol & concurrency lifecycle) confirmed per Rule 8.3 (Code Lock until Gate 3 PASS).

---

## 4. Chesterton's Fence & Preserved System Invariants
* **Requirement Archaeology**: Net-new `REQ-CON-*` / `TST-CON-*` IDs will be reserved via `tools/jira_util.py reserve-id` (zero existing requirements relaxed; Chesterton's Fence exempt per `stage2-req-test-spec`).
* **Preserved Invariants**: `REQ-CON-014` (truncated/malformed `0x2A63` packets safely rejected without disarming watchdog); `REQ-CON-022.1` (pedal balance reference normalization); `REQ-CON-024` / `REQ-SEN-042` (`CscRevolutionTracker` rollover & wheel distance accumulator continuity); `REQ-CON-054.3` (`BleHrmSilentConnectionWatchdog` HRM behavior untouched); genuine `0 W` coasting packets publish `0` and reset staleness.

---

## 5. Change-Request Impact Analysis (`REQ-PRO-064` / ASPICE `SUP.10`)
* **Affected Requirements & `SYS.2`/`SYS.3` Impact**: Net-new `REQ-CON-*` / `TST-CON-*` refining `SYSREQ-TRK-001` & `SYSREQ-TRK-002`. **SYS.2/SYS.3 Impact**: Traceability row updates in `docs/system/sysreq_live_tracking.md` and `docs/system/system_software_traceability.md`; zero changes to external BLE profile UUIDs, Android permissions/FGS types, or `SYS-EL-*`/`SYS-IF-*` boundaries.
* **Affected Architecture Elements**: `BTLEBikePowerDevice.java`, new pure-JVM `BlePowerStreamWatchdog.kt` (composing `BleHrmSilentConnectionWatchdog.kt`), and living SWE.3 doc `docs/architecture/detailed_design/my_btle_device.md`.
* **Verification Impact & Test Surface**: New `BlePowerStreamWatchdogTest.kt` & `BTLEBikePowerDeviceWatchdogTest.kt` plus regression runs on `BTLEMeasurementParsingTest`, `BleHrmSilentConnectionWatchdogTest`, `BTLEHeartRateDeviceTest`, `MyBTLEDeviceLifecycleTest`, `CyclingPowerMetricsDeviceTest`, `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`, `SystemLiveTrackingRequirementsContractTest`, `:app:pmdMain`, and `:app:detekt`.
* **Risk Assessment & Invariants**: **HIGH (`tier-a`)** — Binder-vs-Main-Looper concurrency races during disconnect/pause/shutdown and risk of falsely clearing legitimate `0 W` coasting. Mitigated by leaf-synchronized generation guards, monotonic clock validation, post-`postDelayed` race re-check, and Gate 3 + Stage 6 Claude Cold Review.
