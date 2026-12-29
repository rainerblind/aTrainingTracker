# Stage 3 Implementation Plan: ATT-10545 — Foot Pod Multi-Second Saturation Spike Gating & ERTS Raw GNSS Isolation

**Ticket**: [ATT-10545](https://atrainingtracker.atlassian.net/browse/ATT-10545) | **Parent Epic**: [ATT-166](https://atrainingtracker.atlassian.net/browse/ATT-166) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Requirements**: `REQ-FIL-088` (`.1`–`.4`) | **Tests**: `TST-FIL-088` (`.1`–`.4`) | **Code Lock**: Active (`0` edits in `app/src/`)  
**Author**: AI Agent 1 (Lane 3 Author) | **Date**: 2026-12-15

---

## 1. SWE.2 / SWE.3 Architectural Decomposition & Mathematical Design
* **1A. Live Step-Length Plausibility, GNSS Innovation, Post-Burst Tail & Freshness Idle (`FootPodSpeedFreshnessTracker.kt`, `REQ-FIL-088.1`)**:
  * Add pure static helpers `normalizeCadenceStridesPerMin(cad)` (normalizing `> 140.0` steps/min to `cad / 2.0`), `computeStepLengthM(speedMps, stridesPerMin) = (speedMps * 30.0) / stridesPerMin`, and `maxPlausibleStepLengthM(stridesPerMin)` (`C^0`-continuous: `2.20 m/step` for `<= 105.0 strides/min`, ramping linearly `2.20 + min(0.35, (cad - 105.0) * 0.0175)` to `2.55 m/step` at `>= 125.0 strides/min`).
  * Extend `recordSpeed(..., gnssSpeedMps: Double = Double.NaN, fallbackCadenceSpm: Double = Double.NaN)` (trailing defaults preserving ABI):
    1. **Step-Length Gate**: Using fresh pod cadence (`<= 5 s`) or `fallbackCadenceSpm`, armed strictly when normalized `cad >= 45.0 strides/min`: reject (`IGNORE`, setting `slot.lastHardRejectedTsMs = tsMs`, clearing `pendingSpikeSpd`) whenever `computeStepLengthM(spd, cad) > maxPlausibleStepLengthM(cad)`. Rejects `6.57–9.03 m/s @ 82–84` (`2.35–3.26 m/step > 2.20`) while passing elite/sprint runs (`5.8 @ 95 -> 1.83`, `8.5 @ 112 -> 2.28 <= 2.32`, `10.0 @ 122 -> 2.46 <= 2.50`).
    2. **GNSS Innovation Gate**: Whenever `gnssSpeedMps.isFinite() && gnssSpeedMps >= 0.5`: hard-reject when `spd > max(gnssSpeedMps * 2.2, gnssSpeedMps + 3.0)`. Catches bursts even with missing/zero cadence (`5.1 m/s` limit at `gnss = 2.1`) while preserving `-30%` canopy under-reading (`3.0 vs 2.1`) and sprint starts (`5.0 vs 2.2`).
    3. **Post-Burst Tail Recovery Guard**: Within `2,500 ms` of `slot.lastHardRejectedTsMs`, resolve baseline `ref` (`gnssSpeedMps` if `>= 0.5`, else `slot.lastAcceptedSpd` if within `15 s`) and reject elevated ramp-down ticks (`spd > max(ref * 1.5, ref + 1.2)`, catching `4.40 / 4.36 m/s` tails at `idx 2673/2723` while accepting `2.20 m/s` immediately).
    4. **Burst-Idle Freshness & Indoor Distance Guard**: Update `classifySlotLocked()` so `SLOT_MOVING` requires fresh `slot.lastAcceptedTsMs` (`<= 5 s`) AND `!isWithinWindow(tsMs, slot.lastHardRejectedTsMs, 2_500L)` (yielding `SLOT_IDLE` during glitches so `directedBaselineEstimator` and GNSS+IMU resume cleanly). Guard `updateSlotDistanceLocked()` against implausible `delta / dt` during active hard-rejection or step-length violation.
* **1B. Live Wiring (`AttFusedFootPodCoordinator.kt`, `AttFusedHorizontalController.kt`, `REQ-FIL-088.1`)**:
  * Add trailing default `currentFreshGnssSpeedMps: (Long) -> Double = { Double.NaN }` to `AttFusedFootPodCoordinator`; pass `currentFreshGnssSpeedMps(monoMs)` and `host.currentImuCadenceStridesPerMin()` (already on `AttFusedDevice.kt:718`) into `tracker.recordSpeed(...)`.
  * In `AttFusedHorizontalController.kt`, pass a private lock-free lambda returning `lastTrustedGnssSpeedMps` when `!host.isIndoorMode() && (ts - lastTrustedGnssTimestampMs) in 0L..STALE_PACKET_TIMEOUT_MS`, else `Double.NaN` (`0` new non-private funcs, staying `28/30`).
* **1C. Non-Causal ERTS Multi-Second Burst & Tail Sanitization (`FootPodSpeedFreshnessTracker.kt`, `ExtendedRtsOdometrySmoother.kt`, `REQ-FIL-088.2`)**:
  * Upgrade `sanitizeErtsFootPodSeries()` per pause-free segment with 4 ordered passes tracking `burstMasked`: (A) step-length plausibility using `cads`; (B) GNSS innovation using local 3-sample median of `gnss`; (C) isolated 1-sample spike + discontinuous `2..20`-sample plateau burst flanked by clean anchors (only when uncorroborated by `gnss`, preserving smooth sprint ramps); (D) 2-step adjacent tail dilation (`> max(ref * 1.5, ref + 1.2)`).
  * Add trailing default `val footPodCadenceSpm: Double? = null` on `RawOdometrySample` and forward `segPodCad` in `ExtendedRtsOdometrySmoother.kt:585`.
* **1D. ERTS Raw GNSS Input Isolation (`ErtsFootPodOdometryHelper.kt`, `ErtsPostWorkoutRecomputer.kt`, `REQ-FIL-088.3`)**:
  * Add cohesive `RawGnssColumnsCapture` in `ErtsFootPodOdometryHelper.kt` mirroring `WorkoutMultiSourceSampleDiscovery` aliases (`GPS` preferred over `Google Fused`, supporting `"<SENSOR> (<alias>)"`, `"<SENSOR>_(gps|google_fused)"`, and localized GPS/Google-Fused aliases, excluding `att_fused`/`network`).
  * Activate raw GNSS override strictly when (a) `att_fused` columns exist (`*_att_fused`, `(att_fused)`, `(ATT Fused)`) -> prefer paired raw `(LAT, LON)` (requiring both columns & `> 0` valid fixes, per-row fallback `GPS -> Google Fused -> canonical`), raw `SPEED_mps`, `BEARING`, `ACCURACY`, and `DISTANCE_m` (`rawDistanceM` for sanity guard), OR (b) external speed columns (`footPod`/`wheel`) exist -> prefer raw GNSS `SPEED_mps` so `gnssSpds` fed into `sanitizeErtsFootPodSeries()` is never self-contaminated.
  * Store `hasCanonicalGnssFix: Boolean = false` on `RawSampleRow` (`ErtsPostWorkoutRecomputer.kt`) so `bindColumnValue()` / `updateWorkoutSummaries()` write ERTS coordinates on rows with valid raw OR canonical fixes while preserving `REQ-FIL-017.8` pre-fix `NULL`s and leaving non-`att_fused` test schemas (`TST-FIL-084.3`, `:2056`, `:2625`) 100% untouched.
* **1E. SWE.3 Sync**: Schedule update to `docs/architecture/detailed_design/fusion_ekf.md` (`REQ-FIL-088`, LoC ceilings, `TST-FIL-088` traceability). **UI Consistency**: `N/A - 0 UI/string/DB changes`.

---

## 2. Target LoC Budgets & Detekt Compliance (`REQ-PRO-129.2`, 1 File Per Row)
| File (`app/src/main/...`) | Current LoC | Target LoC Ceiling | Planned Responsibility & Detekt Margin |
| :--- | ---: | :--- | :--- |
| `banalservice/odometry/FootPodSpeedFreshnessTracker.kt` | `317` | `<= 460` (cap `800`) | Step-length ceiling, GNSS innovation, post-burst tail, burst-idle freshness & ERTS multi-second sanitizer |
| `banalservice/devices/AttFusedFootPodCoordinator.kt` | `141` | `<= 165` (cap `800`) | Forward lock-free fresh GNSS speed & fallback IMU cadence to `tracker.recordSpeed()` |
| `banalservice/devices/AttFusedHorizontalController.kt` | `1,013` *(post-`ATT-10548`)* | `<= 1,025` (cap `1,500`) | Supply private lock-free fresh GNSS speed lambda (`0` new non-private funcs, `28/30`) |
| `banalservice/odometry/ExtendedRtsOdometrySmoother.kt` | `1,262` | `<= 1,280` (cap `1,285`) | Trailing default `footPodCadenceSpm` on `RawOdometrySample`, forwarded to `sanitizeErtsFootPodSeries()` |
| `trainingtracker/database/ErtsFootPodOdometryHelper.kt` | `339` | `<= 480` (cap `800`) | `RawGnssColumnsCapture` raw `GPS` -> `Google Fused` column resolution & per-row fallback helper |
| `trainingtracker/database/ErtsPostWorkoutRecomputer.kt` | `1,441` | `<= 1,475` (cap `1,500`) | Delegate raw GNSS capture, feed clean GNSS into ERTS/sanitizer, preserve `hasCanonicalGnssFix` |
| `banalservice/devices/AttFusedDevice.kt` *(untouched)* | `757` *(post-`ATT-10548`)* | `<= 757` (strict `0` diff) | `currentImuCadenceStridesPerMin()` already wired (`:718`) |
| `banalservice/odometry/UnicycleOdometryEkf.kt` *(untouched)* | `998` | `<= 998` (strict `0` diff) | Preserves `30/30` Detekt funcs & core algebra |
| `banalservice/tpms/ItpmsLocationBridge.kt` *(untouched)* | `266` *(post-`ATT-10546`)* | `<= 266` (strict `0` diff) | Preserves 100% cycling iTPMS isolation |
| `banalservice/odometry/DirectedGnssBaselineEstimator.kt` *(untouched)* | `259` | `<= 259` (strict `0` diff) | Preserves `ATT-10481` canopy Doppler ramp |

---

## 3. Atomic Implementation Sequence (Stage 4 — Strictly Post-Gate-3 `PASS`)
1. **Step 0 (Gate 3 Lock Verification — `Rule 4.1`)**: Run `python3 tools/jira_util.py check-gate <IMPL_PLAN_SUBTASK_KEY>` (`GATE_PASSED`) before modifying any file under `app/src/`.
2. **Step 1 (Live & ERTS Spike/Burst Gating — `REQ-FIL-088.1`, `.2`)**: Update `FootPodSpeedFreshnessTracker.kt`, `AttFusedFootPodCoordinator.kt`, `AttFusedHorizontalController.kt`, and `ExtendedRtsOdometrySmoother.kt`; add `@Tst("TST-FIL-088.1")` and `@Tst("TST-FIL-088.2")` in `FootPodSpeedFreshnessTrackerTest.kt` and `ExtendedRtsOdometrySmootherTest.kt`.
3. **Step 2 (ERTS Raw GNSS Isolation — `REQ-FIL-088.3`)**: Implement `RawGnssColumnsCapture` in `ErtsFootPodOdometryHelper.kt` and wire into `ErtsPostWorkoutRecomputer.kt` (`hasCanonicalGnssFix`, clean `gnssSpds`, raw `GPS -> Google Fused -> canonical` fallback); add `@Tst("TST-FIL-088.3")` in `ErtsFootPodOdometryHelperTest.kt`.
4. **Step 3 (`2026-12-14_164520` `idx 2658–2730` Replay Regression — `REQ-FIL-088.4`)**: Add `@Tst("TST-FIL-088.4")` live replay in `AttFusedDeviceTest.kt` and end-to-end SQLite + ERTS + Running Dynamics + `ExtremumValues` replay in `ErtsPostWorkoutRecomputerTest.kt` (`MAX SPEED_mps < 3.5 m/s`, `MAX STEP_LENGTH < 1.35 m`, zero `35 m` snapback).
5. **Step 4 (SWE.3 Sync & Verification)**: Update `docs/architecture/detailed_design/fusion_ekf.md`; run Tier-1 `--rerun` unit & contract tests, `:app:detekt`, `verify_requirement_governance.py`, and `tools/auto_gate.py --ticket ATT-10545 --tier tier-a --write-bundle`.

---

## 4. Pre-Submission Architectural Self-Check (`ATT-10186`)
* **Invariants**: `ATT-10478` canopy tracking (`<= 3%`), grade scaling, indoor/treadmill mode, `ATT-10481` canopy reconciliation, `ATT-10480` GCT/VO/GCTB, `ATT-10463` ZUPT, cycling wheel/iTPMS (`ItpmsLocationBridge`, `isWheelDevice`), `UnicycleOdometryEkf.kt` (`0` diff), `AttFusedHorizontalController` (`28/30` non-private funcs, `0` new `@Suppress`), `ALLOWED_CANONICAL_COLUMNS` immutability, `REQ-FIL-017.8` pre-fix `NULL`s, non-`att_fused` schemas (`TST-FIL-084.3`), and public ABIs (`@JvmOverloads`/defaults) 100% preserved; `0` UI/string/DB edits; `0` island components (`Rule 81`).
* **Concurrency & Dispatcher Ownership**: Strict 3-level lock DAG (`AttFusedDevice -> horizontal [leaf FootPodSpeedFreshnessTracker / ekf] -> vertical`). Fresh GNSS speed (`@Volatile lastTrustedGnssSpeedMps` / `lastTrustedGnssTimestampMs`) and IMU cadence (`@Volatile latestCadence`) are read lock-free before acquiring `FootPodSpeedFreshnessTracker`'s leaf lock. `ErtsPostWorkoutRecomputer` / `ErtsFootPodOdometryHelper` execute statelessly on `Dispatchers.IO`.
* **Failure & Rollback Behavior**: Missing/zero/non-finite cadence or GNSS degrades safely to remaining active gates (never throwing or emitting `NaN` speeds); missing/partial raw GNSS columns fall back cleanly to paired `Google Fused` or canonical columns; ERTS commits remain atomic and gated by `isSmoothedOutputSane()`; isolated on `feature/ATT-10545` for single-commit revert.
* **Explicit Test Contract & `@Tst` Linkage (`6` `@Tst("TST-FIL-088.*")` methods + regressions + contracts)**:
  `./gradlew :app:testDebugUnitTest --rerun --tests "com.atrainingtracker.banalservice.odometry.FootPodSpeedFreshnessTrackerTest" --tests "com.atrainingtracker.banalservice.devices.AttFusedDeviceTest" --tests "com.atrainingtracker.banalservice.odometry.ExtendedRtsOdometrySmootherTest" --tests "com.atrainingtracker.trainingtracker.database.ErtsFootPodOdometryHelperTest" --tests "com.atrainingtracker.trainingtracker.database.ErtsPostWorkoutRecomputerTest" --tests "com.atrainingtracker.trainingtracker.build.ArchitectureConformanceContractTest" --tests "com.atrainingtracker.trainingtracker.build.DetailedDesignParityContractTest" --tests "com.atrainingtracker.trainingtracker.build.InterfaceSignatureDriftContractTest"`
