# Stage 3: Implementation Plan (Rev 2) - ATT-9949: Fix DualWheelTpmsEstimator False-Positive Puncture Alerts

**Ticket**: `ATT-9949` (`3 SP`, `Bug`, `severity-major`, `tier-a`) | **Parent Epic**: `ATT-166` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-01_01_Früh` | **Branch**: `feature/ATT-9949` (base `a8e8f727`) | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-01  
**Requirement Mapping**: `REQ-SEN-037` (`REQ-SEN-037.1`–`.4`) | **Test Mapping**: `TST-SEN-037` (`TST-SEN-037.1`–`.4`) | **Gate 3**: Rev 2 addressing `ATT-9986`

---

## 1. Architecture, Threading & Machine-Checkable LoC Budgets (`SWE.2` / `SWE.3`)
* **Layering & Concurrency**: Pure-JVM stateful signal processing in `DualWheelTpmsEstimator` (O(1) memory, zero allocations per tick); `ItpmsSessionCoordinator` owns `itpmsLock`-protected `prevDualBearingDeg`/`prevDualBearingTimestampMs` state for GNSS bearing-rate fallback, reset across all 6 lifecycle boundaries (`clearSession()`, `configureForTesting()`, `onTrackingStarted()`, `applyResolvedBaseline(..., resetTriggered = true)`, finite gyro return / invalid bearing-or-accuracy / `dtSec <= 0.0`); `BANALServiceRepository` passes nullable finite `WORLD_YAW_RATE_radps` (`Double?`) with zero synthetic `?: 0.0`. Zero UI, string, or SQLite schema changes (`Devices.db` v17, `Equipment.db` v5 unchanged).
* **Living Architecture & Interface Parity (`REQ-PRO-114`, `REQ-PRO-115`)**: Step 3 updates `docs/architecture/interfaces.md` (`IF-SWE-03`) to match `yawRateRadPerSec: Double?` on `DualWheelTpmsEstimator.processTelemetry(...)` (verified via `InterfaceSignatureDriftContractTest`). `SYSREQ-TRK-004`/`SYSREQ-TRK-010` grounded in Stage 2 (`sysreq_live_tracking.md`, `system_software_traceability.md`).

| Target Production File (`app/src/main/java/...`) | Current LoC | Target LoC Cap | Change Summary |
| :--- | :---: | :---: | :--- |
| `com/atrainingtracker/banalservice/tpms/DualWheelTpmsEstimator.kt` | 256 | <= 380 | Both-fresh anchor conservation + finite-guarded gate/dropout resync; pooled symmetric RMA slope `sqrt(S_yy/S_xx)` with `sxx`/`syy` & `ratio > 0` guards; `800 m` lock / `500 m` disjoint-block CUSUM (`0.8%` slack / `1.8%` threshold); nullable `yawRateRadPerSec: Double?` |
| `com/atrainingtracker/trainingtracker/repositories/ItpmsSessionCoordinator.kt` | 379 | <= 425 | Nullable `ItpmsTelemetryTick.yawRateRadPerSec: Double?`; `resolveEffectiveYawRateRadPerSec(tick)` using finite gyro -> wrapped GNSS bearing rate (`accuracyMeters != null && finite && in 0.0..12.0`, `0 < dt <= 5 s`) -> `null` pause; 6-point bearing state reset |
| `com/atrainingtracker/trainingtracker/repositories/BANALServiceRepository.kt` | 1,284 | <= 1,300 | Remove `?: 0.0` at `:707` (`takeIf { it.isFinite() }`); widen `processItpmsTelemetryTick(..., yawRateRadPerSec: Double?)` |

---

## 2. UI Consistency (`docs/design_guidelines.md`) & Upgrade-Path Behaviour (§5.6)
* **UI Consistency**: `N/A` — zero Compose/View/resource/string modifications.
* **Upgrade-Path Behaviour**: Zero persisted data or preference changes. Existing cyclists with calibrated paired front/rear wheel sensors immediately receive false-positive immunity under async BLE/ANT+ polling, 1–2 rev quantization jitter, and gyro-less rides while genuine `>= 1.5–2.0%` punctures still trigger standard `FrontPuncture`/`RearPuncture` alerts.

---

## 3. System Invariants & Preserved Contracts
1. `ATT-9948` (`REQ-SEN-036.2`): `DualWheelTpmsEstimator.isCalibrated` defaults to `true`, is preserved across `resetSession()`, and suppresses all accumulation/alerts when `false`; mixed calibrated/uncalibrated pairs suppress dual-wheel alerts while calibrated single wheels still alert via GNSS.
2. `ATT-8421` (`REQ-SEN-034.2`): GPS-free dual-wheel alerting remains 100% active when `location`/`accuracy`/`bearing` are `null` and finite `WORLD_YAW_RATE_radps` IS available, without populating `perDeviceItpmsEstimators`.
3. `IndirectTpmsEstimator` math/thresholds, `Devices.db` v17, `Equipment.db` v5, `CALIBRATION_FACTOR` / wheel accumulators, and all 9-locale string resources remain untouched.
4. `DualWheelTpmsEstimator` public properties (`isStartLocked`, `startRatio`, `startGatedDistanceMeters`, `slidingDistanceMeters`, `currentRatio`, `rearAlertFired`, `frontAlertFired`, `isCalibrated`) remain ABI-compatible; `IF-SWE-03` updated symmetrically for `yawRateRadPerSec: Double?`.
5. **Strict Code Lock (`Rule 4.1`)**: Zero `app/src/` edits in Stages 1–3; Stage 4 begins strictly after `check-gate ATT-9986` exits `0`.

---

## 4. Atomic Stage 4 Implementation Sequence
* **Step 0 — Gate 3 Code Lock Verification (`Rule 4.1`)**: Execute `python3 /home/rainer/AndroidStudioProjects/aTrainingTracker/tools/jira_util.py check-gate ATT-9986` and confirm `GATE_PASSED` (`exit 0`) prior to modifying any file under `app/src/`.
* **Step 1 — Quantization-Safe, IEEE-754-Hardened `DualWheelTpmsEstimator.kt` (`REQ-SEN-037.1`, `.2`, `.4`)**:
  * Add private O(1) `PooledSymmetricSlope` helper accumulating within-segment `(segN, segX, segY, segSumX, segSumY, segSumXX, segSumYY)` into pooled `(totalSxx, totalSyy, totalRevsFront, totalRevsRear, totalDistanceMeters, totalSteps)`: (a) include anchor origin `(0.0, 0.0)` on first step (`if (segN == 0) segN = 1`) so 1-step segments retain `dx^2 / 2` variance; (b) `currentSxx()` / `estimateSlope()` MUST include the active unflushed segment (`totalSxx + activeSxx`, `totalSyy + activeSyy`, `.coerceAtLeast(0.0)`); (c) fall back to `totalRevsRear / totalRevsFront` whenever `sxx <= 1e-9 || syy <= 1e-9` (never `sqrt(0/sxx) = 0.0`), and require `ratio.isFinite() && ratio > 0.0` before locking `startRatio` or evaluating `delta`.
  * Update constants: `LOCK_DISTANCE_METERS = 800.0`, `WINDOW_DISTANCE_METERS = 500.0`, `MIN_WINDOW_DISTANCE_METERS = 500.0`, `MIN_LOCK_SXX = 600_000.0`, `MIN_BLOCK_SXX = 300_000.0`, `MIN_SXX_STEP_COUNT = 10`, `MAX_SINGLE_WHEEL_STALL_TICKS = 5`, `CUSUM_SLACK_RATIO = 0.008`, `CUSUM_THRESHOLD = 0.018`, `PUNCTURE_THRESHOLD_RATIO = 0.015` (no unconfirmed single-tick bypass).
  * Harden `processStep(..., yawRateRadPerSec: Double?, ...)` and `processTelemetry(..., yawRateRadPerSec: Double?, ...)`: (a) enforce `isFinite()` on ALL numeric inputs (`frontDist`, `rearDist`, `speedMps`, `frontCalib`, `rearCalib`, `deltaRevsFront`, `deltaRevsRear`, `stepDistanceMeters`, `yawRateRadPerSec`), flushing active segment & clearing anchors/stalls WITHOUT overwriting `lastObserved*` on non-finite distance inputs; (b) `processStep()` flushes active segment on gate-out; (c) finite gated-out ticks (`!isCalibrated`, speed `< 3.0`, null/non-finite/`>= 5°/s` yaw-rate) in `processTelemetry()` STILL update `lastObservedFrontMeters`/`lastObservedRearMeters` while clearing `anchorFrontMeters`/`anchorRearMeters` and stall counters (preventing stale pre-gate packets from looking fresh on corner exit); (d) hold anchors across single-wheel `d == 0` / alternating stalls, consume strictly when `frontFresh && rearFresh`, flush & clear anchors on backward jump or `max(frontStallTicks, rearStallTicks) > 5`, and run disjoint-block CUSUM once per `500 m` block.
* **Step 2 — Nullable Yaw-Rate & Strict GNSS Bearing-Rate Fallback (`REQ-SEN-037.3`)**:
  * In `BANALServiceRepository.kt:707`, replace `?: 0.0` with `?.takeIf { it.isFinite() }` and widen `processItpmsTelemetryTick(..., yawRateRadPerSec: Double?)`.
  * In `ItpmsSessionCoordinator.kt`, widen `ItpmsTelemetryTick.yawRateRadPerSec: Double?`, add `clearDualBearingFallbackLocked()` resetting `prevDualBearingDeg = null; prevDualBearingTimestampMs = null` in ALL 6 lifecycle sites: `clearSession()`, `configureForTesting()`, `onTrackingStarted()`, `applyResolvedBaseline(..., resetTriggered = true)`, AND inside `resolveEffectiveYawRateRadPerSec(tick)` whenever (a) finite gyro `tick.yawRateRadPerSec` is returned, (b) `bearing` is null/non-finite OR `accuracyMeters == null || !accuracyMeters.isFinite() || accuracyMeters !in 0.0..12.0`, or (c) `dtSec <= 0.0` (on `dtSec > 5.0`, re-anchor to `(bearing, timestampMs)` and return `null`); otherwise return wrapped `Math.toRadians(abs((((bearing - prev) % 360.0 + 540.0) % 360.0) - 180.0) / dtSec)`.
* **Step 3 — `IF-SWE-03` Documentation Parity (`REQ-SEN-037.4`)**: Update `docs/architecture/interfaces.md:79` (`IF-SWE-03`) to `yawRateRadPerSec: Double?` and bump `interfaces.md` version/Change History.
* **Step 4 — Targeted Unit, Wiring & Contract Tests (`TST-SEN-037.1`–`.4`)**:
  * Update & extend `DualWheelTpmsEstimatorTest.kt` (update `testBaselineLock_*`, `testDualWheelRatio_*`, `testProcessTelemetry_*`, and `testUncalibratedFlag_..._tstSen036_2` for `>= 800 m` lock & `>= 1.5–2.0%` disjoint `500 m` puncture while preserving all `isCalibrated`/`resetSession()` assertions; add async staggered/alternating stalls over `>= 10 km`, `±1–2` rev jitter with/without hairpins, dropout resync, `NaN`/`Infinity` input poisoning guards, `syy <= 1e-9` fallback, and null/NaN yaw-rate gating).
  * Update & extend `BANALServiceRepositoryItpmsWiringTest.kt` (update `TST-SEN-034.2` GPS-free lock/puncture tick counts; add null yaw-rate -> wrapped GNSS bearing-rate cornering rejection incl. `355°->10°` wrap + straight GNSS-only detection, null/poor-accuracy `null`/`> 12 m` pause, and cross-session `onTrackingStarted()`/gyro-handoff/`dtSec <= 0`/mid-ride reset bearing clear tests).
  * Execute locked incremental Gradle (`Rule 7.5`, never `--rerun-tasks`):
    ```bash
    ./gradlew :app:testDebugUnitTest --rerun \
      --tests "com.atrainingtracker.banalservice.tpms.*" \
      --tests "com.atrainingtracker.trainingtracker.repositories.BANALServiceRepositoryItpmsWiringTest" \
      --tests "com.atrainingtracker.trainingtracker.repositories.BANALServiceRepositoryMultiWheelTpmsTest" \
      --tests "*InterfaceSignatureDriftContractTest" --tests "*ArchitectureConformanceContractTest" \
      --tests "*DetailedDesignParityContractTest" --tests "*SourceTextReadingAuditContractTest" \
      --tests "*SystemLiveTrackingRequirementsContractTest" :app:assembleDebug
    ```
* **Step 5 — Evidence Bundle, Living Docs Promotion & Walkthrough**: Run `tools/auto_gate.py --ticket ATT-9949 --tier tier-a --write-bundle --advance-jira`, promote `REQ-SEN-037`/`TST-SEN-037` to `[Verified]`, sync indexes, and author `docs/engineering/walkthroughs/ATT-9949_walkthrough.md`.

---

## 5. Requirement-to-Step & Test Traceability Matrix
| Requirement | Plan Step(s) | Target File(s) | Test Case | Test Suite(s) |
| :--- | :---: | :--- | :---: | :--- |
| `REQ-SEN-037.1` | Step 1 | `DualWheelTpmsEstimator.kt` | `TST-SEN-037.1` | `DualWheelTpmsEstimatorTest` |
| `REQ-SEN-037.2` | Step 1 | `DualWheelTpmsEstimator.kt` | `TST-SEN-037.2` | `DualWheelTpmsEstimatorTest` |
| `REQ-SEN-037.3` | Steps 1, 2 | `DualWheelTpmsEstimator.kt`, `ItpmsSessionCoordinator.kt`, `BANALServiceRepository.kt` | `TST-SEN-037.3` | `BANALServiceRepositoryItpmsWiringTest`, `DualWheelTpmsEstimatorTest` |
| `REQ-SEN-037.4` | Steps 3, 4, 5 | `docs/architecture/interfaces.md`, Living Docs | `TST-SEN-037.4` | `DualWheelTpmsEstimatorTest`, `BANALServiceRepositoryMultiWheelTpmsTest`, Governance Contracts |
