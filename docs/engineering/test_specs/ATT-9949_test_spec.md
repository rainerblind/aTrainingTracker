# Stage 2: Requirement & Test Specification (Rev 2) - ATT-9949: Fix DualWheelTpmsEstimator False-Positive Puncture Alerts

**Ticket**: `ATT-9949` (`3 SP`, `Bug`, `severity-major`, `tier-a`) | **Parent Epic**: `ATT-166` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-01_01_Früh` | **Branch**: `feature/ATT-9949` (base `a8e8f727`)  
**Requirement Mapping**: `REQ-SEN-037` (`REQ-SEN-037.1`–`.4`) | **Test Spec ID**: `TST-SEN-037` (`TST-SEN-037.1`–`.4`)  
**Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-01

---

## 1. Requirement Specification (`REQ-SEN-037`)

### 1.1 Attributes
* **Priority**: High | **Type**: Functional | **Verification Method**: Unit
* **System Requirement(s)**: `SYSREQ-TRK-004`, `SYSREQ-TRK-010`
* **Implementation**: `DualWheelTpmsEstimator.kt`, `ItpmsSessionCoordinator.kt`, `BANALServiceRepository.kt`
* **Localization Parity**: `N/A - 0 UI or string changes (pure dual-wheel iTPMS algorithm & telemetry gating fix)`

### 1.2 Normative Clauses
1. **Synchronized Both-Fresh Delta Conservation, IEEE-754 Guards & Gate/Dropout Resync (`REQ-SEN-037.1`)**:
   * `DualWheelTpmsEstimator.processTelemetry()` **SHALL** separate per-tick freshness (`lastObservedFrontMeters`, `lastObservedRearMeters`) from the synchronized step anchor (`anchorFrontMeters`, `anchorRearMeters`), and BOTH `processTelemetry()` and `processStep()` **MUST** reject non-finite (`NaN`/`Infinity`) numeric inputs by flushing the active segment and clearing anchors/stalls without overwriting `lastObserved*` with non-finite values.
   * While straight, moving (`speedMps >= 3.0`), calibrated (`isCalibrated == true`), and yaw-gated (`yawRateRadPerSec != null && finite && abs(yawRateRadPerSec) < 5°/s`), `processTelemetry()` **MUST NOT** advance anchors when only one wheel updates (`frontFresh xor rearFresh`); it **SHALL** consume `(frontDist - anchorFront, rearDist - anchorRear)` strictly when **both** wheels freshly advance (`frontFresh && rearFresh`), conserving exact cumulative revolutions across staggered 1 Hz polls and alternating stalls.
   * On any finite gated-out tick (`!isCalibrated`, `speedMps < 3.0`, null/non-finite/`>= 5°/s` yaw-rate), backward distance jump (`< 0`), or prolonged single-wheel dropout (`> 5` consecutive stalls on the same wheel), `DualWheelTpmsEstimator` **SHALL** flush the active segment, clear anchors/stalls, and still update finite `lastObservedFrontMeters`/`lastObservedRearMeters` (in `processTelemetry()`) so post-gate accumulation resumes only after **both** wheels emit fresh post-gate packets; `processStep()` **SHALL** likewise flush the active segment on gate-out.
2. **Quantization-Safe Pooled Symmetric Slope & Disjoint-Block CUSUM (`REQ-SEN-037.2`)**:
   * `DualWheelTpmsEstimator` **SHALL** compute baseline `startRatio` and live block ratios via **pooled within-segment Reduced Major Axis (symmetric) slope** `sqrt(S_yy / S_xx)` including the anchor origin `(0.0, 0.0)` per segment and the active unflushed segment (`totalSxx + activeSxx`, `totalSyy + activeSyy`, `.coerceAtLeast(0.0)`), falling back to `totalRevsRear / totalRevsFront` whenever `sxx <= 1e-9 || syy <= 1e-9`, and requiring `ratio.isFinite() && ratio > 0.0` before locking `startRatio` or evaluating `delta`.
   * Baseline lock **SHALL** require `LOCK_DISTANCE_METERS = 800.0` (`S_xx >= 600_000.0` when `stepCount >= 10`), and live evaluation **SHALL** use non-overlapping disjoint blocks of `WINDOW_DISTANCE_METERS = 500.0` (`S_xx >= 300_000.0` when `stepCount >= 10`) feeding a disjoint-block one-sided CUSUM (`CUSUM_SLACK_RATIO = 0.008`, `CUSUM_THRESHOLD = 0.018`, no unconfirmed single-tick bypass), guaranteeing zero false alerts under `±1–2` rev jitter while reliably detecting sustained `>= 1.5–2.0%` front or rear punctures.
3. **Nullable Yaw-Rate Gating & Strict GNSS Bearing-Rate Fallback (`REQ-SEN-037.3`)**:
   * `BANALServiceRepository.kt` **MUST NOT** coalesce missing `SensorType.WORLD_YAW_RATE_radps` to `0.0`; it **SHALL** pass nullable finite `Double?` through `processItpmsTelemetryTick` and `ItpmsTelemetryTick`.
   * `ItpmsSessionCoordinator` **SHALL** resolve effective yaw-rate as: (a) finite `tick.yawRateRadPerSec` when present (preserving GPS-free `REQ-SEN-034.2` while clearing cached bearing state), (b) wrapped GNSS bearing rate `|Δbearing| / Δt` (`0 < Δt <= 5.0 s`) strictly when `bearing` is finite AND `accuracyMeters != null && accuracyMeters.isFinite() && accuracyMeters in 0.0..12.0` (aligning with `REQ-SEN-034.2`; re-anchoring and returning `null` on `dtSec > 5.0`), or (c) `null` (pausing dual-wheel evaluation) otherwise. Cached bearing state **MUST** clear on `clearSession()`, `configureForTesting()`, `onTrackingStarted()`, `applyResolvedBaseline(..., resetTriggered = true)`, finite gyro ticks, invalid bearing/accuracy, and `dtSec <= 0.0`.
4. **Preserved Invariants, `IF-SWE-03` Parity & LoC Budgets (`REQ-SEN-037.4`)**:
   * `ATT-9948` (`isCalibrated` default `true`, preserved by `resetSession()`, mixed-pair suppression) and `ATT-8421` (`TST-SEN-034.2` GPS-free isolation without populating `perDeviceItpmsEstimators`) **MUST** remain 100% intact.
   * `docs/architecture/interfaces.md` (`IF-SWE-03`) **SHALL** reflect `yawRateRadPerSec: Double?` (`InterfaceSignatureDriftContractTest` PASS); `DualWheelTpmsEstimator.kt <= 380` LoC, `ItpmsSessionCoordinator.kt <= 425` LoC, `BANALServiceRepository.kt <= 1,300` LoC, and `0` new `src/main` reads (`REQ-PRO-049.1`).

---

## 2. Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Net-new `REQ-SEN-037`, refining `REQ-SEN-030.1` (`req_tracking_cockpit_part2.md:2035`) while preserving `REQ-SEN-034.2` and `REQ-SEN-036.2`.
2. **Historical Origin & Commit Trace**: `a5665f9a` (`ATT-7753`), `fd9ae6ea` (`ATT-8421`), `a8e8f727` (`ATT-9948`).
3. **Root Reason for Existing Formulation**: `REQ-SEN-030.1` originally specified `300 m` lock / `150–250 m` window / `0.8%` single-tick threshold assuming continuous fractional revolutions and always-present gyro yaw-rate, which physically conflicts with integer BLE/ANT+ revolution quantization (`1/71 = 1.41% > 0.8%`) and gyro-less rides.
4. **Preservation of Core Invariants**: `REQ-SEN-030.1` zero-false-positive cornering invariant is now enforced; `REQ-SEN-034.2` GPS-free dual-wheel alerting (with gyro) and `REQ-SEN-036.2` calibration gating remain 100% intact; `IndirectTpmsEstimator`, SQLite schemas, and 9-locale UI strings are untouched.

---

## 3. Acceptance Criteria (Given-When-Then)
* **AC-1 (Staggered / Async 1 Hz Polling Conservation & IEEE-754 Safety)**: *Given* paired wheel sensors with constant equal circumferences whose BLE/ANT+ updates arrive asynchronously (including periodic 1-tick & alternating stalls, plus injected `NaN`/`Infinity` ticks), *When* simulated over a multi-kilometer ride, *Then* `DualWheelTpmsEstimator` conserves cumulative revolutions without dropping either wheel's revolutions or poisoning state and fires zero puncture alerts.
* **AC-2 (Quantization & Cornering Immunity)**: *Given* straight and cornering riding with `±1–2` revolution packet-boundary jitter across both baseline lock and live evaluation phases, *When* evaluated by `DualWheelTpmsEstimator`, *Then* neither `FrontPuncture` nor `RearPuncture` fires.
* **AC-3 (Safe Nullable Yaw-Rate & Strict GNSS Bearing-Rate Fallback)**: *Given* `WORLD_YAW_RATE_radps` is `null`/non-finite during cornering, *When* `BANALServiceRepository` ticks `processItpmsTelemetryTick`, *Then* `ItpmsSessionCoordinator` gates turns via GNSS bearing rate strictly when `accuracyMeters` is finite in `0.0..12.0` (clearing stale bearing state across sessions, gyro handoffs, resets, and gaps) or pauses evaluation when bearing/accuracy is missing—never substituting `0.0`—while preserving GPS-free alerting when finite gyro yaw-rate IS provided.
* **AC-4 (Genuine Puncture Detection Preserved)**: *Given* a sustained `>= 1.5–2.0%` circumference drop on either the front or rear wheel during straight riding, *When* evaluated by `DualWheelTpmsEstimator`, *Then* the matching `FrontPuncture` or `RearPuncture` alert fires reliably.

---

## 4. Test Specification & Traceability Matrix (`TST-SEN-037`)
| Test Case | Scope & Concrete Assertions | Target Test Suite(s) | Requirement | Status |
| :--- | :--- | :--- | :---: | :---: |
| `TST-SEN-037.1` | Staggered/alternating async 1 Hz stalls over `>= 10 km` conserve exact cumulative revolutions with `0` alerts; post-turn finite `lastObserved` resync, prolonged dropout (`> 5` ticks), and `NaN`/`Infinity` inputs flush segment & clear anchors without poisoning state | `DualWheelTpmsEstimatorTest` | `REQ-SEN-037.1` | Verified |
| `TST-SEN-037.2` | Multi-km rides with `±1–2` rev jitter (with/without hairpins) emit `0` false alerts; `syy <= 1e-9` fallback & `ratio > 0` guards prevent `0.0`/`NaN` false alerts; sustained `1.5%` & `2.0%` front/rear punctures reliably emit `FrontPuncture`/`RearPuncture` | `DualWheelTpmsEstimatorTest` | `REQ-SEN-037.2` | Verified |
| `TST-SEN-037.3` | Null/non-finite `WORLD_YAW_RATE_radps`: (a) wrapped GNSS bearing rate (`355°->10°`, `acc in 0..12 m`) rejects turns & allows straight GNSS-only detection, (b) `acc == null`/`> 12 m`/missing bearing pauses evaluation, (c) 6-point bearing clear (`onTrackingStarted`, gyro handoff, mid-ride reset, `dtSec <= 0`, gap `> 5 s`), (d) GPS-free `TST-SEN-034.2` preserved | `BANALServiceRepositoryItpmsWiringTest`, `DualWheelTpmsEstimatorTest` | `REQ-SEN-037.3` | Verified |
| `TST-SEN-037.4` | `ATT-9948` (`testUncalibratedFlag_..._tstSen036_2` updated to `>= 800 m` lock / `>= 1.5%` disjoint block preserving `isCalibrated`/`resetSession()`, mixed-pair) & `BANALServiceRepositoryMultiWheelTpmsTest` preserved; `IF-SWE-03` parity, LoC ceilings, and governance contracts PASS | `DualWheelTpmsEstimatorTest`, `BANALServiceRepositoryMultiWheelTpmsTest`, `InterfaceSignatureDriftContractTest`, `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`, `SourceTextReadingAuditContractTest`, `SystemLiveTrackingRequirementsContractTest` | `REQ-SEN-037.4` | Verified |
