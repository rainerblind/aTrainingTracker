# Stage 2 Requirement & Test Specification: ATT-10630 — Braking-Stop Bike Distance Overshoot in ATT Fused & ERTS

**Ticket**: [ATT-10630](https://atrainingtracker.atlassian.net/browse/ATT-10630) | **Parent Epic**: [ATT-166](https://atrainingtracker.atlassian.net/browse/ATT-166) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Reserved IDs**: `REQ-FIL-091` (`.1`–`.4`), `TST-FIL-091` (`.1`–`.4`) | **Localization Parity**: `N/A - 0 string changes`  
**Author**: AI Agent 1 (Lane 3 Author) | **Date**: 2026-12-16

---

## 1. Formal Requirement Specification (`REQ-FIL-091`)
- **Title**: Live `ATT Fused` & Post-Workout ERTS Braking-Stop Wheel-Plateau Clamping and Distance Conservation (`ATT-10630`) `[Planned]`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-010`
- **Priority**: High | **Type**: Functional | **Verification Method**: Unit, Integration
- **Implementation**: `WheelSpeedFreshnessTracker.kt`, `ErtsWheelSpeedSanitizer.kt`, `AttFusedHorizontalController.kt`, `ExtendedRtsOdometrySmoother.kt`, `OfflineTelemetryReplayHarness.kt`

### Normative Clauses (`REQ-PRO-161` Q1–Q5 Compliant)
1. **Live GNSS-Corroborated Braking-Freeze Detection & Constant-Deceleration Upper Bound (`REQ-FIL-091.1`)**:
   - `WheelSpeedFreshnessTracker` SHALL accept an optional trailing `gnssSpeedMps` parameter defaulting to `Double.NaN` in `evaluateAt()` and `recordSpeed()` (retaining `REQ-FIL-070.1` thresholds bit-exact whenever `gnssSpeedMps` is non-finite or `< 0.0`), classify a distance-armed slot as braking-frozen whenever cumulative distance/revolutions have been unchanged for `elapsedSec >= 1.0 s` while `gnssSpeedMps < heldSpeedMps - 0.25 && gnssSpeedMps <= heldSpeedMps * 0.82`, exclude braking-frozen slots from freshly moving speed selection, expose `hasAnyBrakingFrozenWheel` on `WheelFreshnessState` for staggered dual-wheel freezes, and clamp `physicalUpperBoundSpeedMps` to `min(gnssSpeedMps, computeBrakingUpperBoundSpeed(elapsedSec, heldSpeedMps, cM))` where `computeBrakingUpperBoundSpeed = min(C / t, max(0.0, 2.0 * C / t - v_held))` snapped to `0.0 m/s` at `<= 0.50 m/s`, while preserving single-wheel dropout failover (`gnss ≈ healthy sibling wheel`) and `0.8 m/s` climbs.
2. **Live Post-GNSS Upper-Bound Ordering, 50-Hz Fresh-GNSS Clamping & Braking Responsiveness (`REQ-FIL-091.2`)**:
   - `AttFusedHorizontalController` (and `OfflineTelemetryReplayHarness` in parity) SHALL track fresh trusted GNSS speed (`age <= 2,000 ms`, `acc <= 20.0 m`) lock-free and supply it to `wheelFreshnessTracker.evaluateAt()` at both 1-Hz GNSS and 50-Hz gyro prediction steps, inflate lagging wheel speed variance (`0.80 (m/s)^2`) and apply Huber-bypassed open-sky GNSS braking (`0.16 (m/s)^2`) when `gpsSpeed < ekf.speedMps` during open-sky (`acc <= 10.0 m`, fresh `<= 2,000 ms`) corroborated sharp braking (`gnss < wheelSpeed - 0.80 && gnss <= 0.75 * wheelSpeed`, or `hasAnyBrakingFrozenWheel && gnss < wheelSpeed - 0.25 && gnss <= 0.82 * wheelSpeed`), and apply `ekf.applySpeedUpperBound(wheelState.physicalUpperBoundSpeedMps, ...)` strictly **after** `ekf.updateSpeed(gpsSpeed, ...)` in `applyMovingSpeedUpdatesLocked()` (guarded against `WALKING_TRANSITION`) so lagging GNSS cannot pull fused speed back above the physical `< 1 rev` bound.
3. **Post-Workout ERTS Whole-Run `atEnd` Zeroing, Pre-Stop Braking-Ramp Distance Conservation & Sustained-Dismount Guard (`REQ-FIL-091.3`)**:
   - Post-workout ERTS wheel sanitization (`ErtsWheelSpeedSanitizer.sanitize()` and `ExtendedRtsOdometrySmoother`) SHALL (a) evaluate `atEnd` flat-run stop confirmation once per flat run `[i, j)` at `j - 1` (`endElapsedSec > endThresholdSec`, OR trusted `endGnss <= 0.60 m/s`, OR `endElapsedSec >= 1.0 s` with `endGnss < heldSpeed - 0.25 && endGnss <= 0.82 * heldSpeed`) and zero all `k in i until j` with `stopped[k] = true` while preserving short moving-end runs, (b) for every confirmed stop transition (`stopped[idx] && !stopped[idx - 1]`), walk backwards across strictly decelerating pre-stop braking epochs (`<= 6,000 ms`) and, strictly when `integ > ddActual + 0.5 * C`, scale that braking ramp by `ddActual / integ` (GNSS-independent, preserving tunnels and steady riding), and (c) allow `dismountOverride` on `wheelStoppedConfirmed` epochs strictly when `carriageMode == PhoneCarriageMode.WALKING_TRANSITION` OR the epoch belongs to `>= 4` contiguous samples (`>= 3.0 s`) with trusted GNSS `> 0.60 m/s`.
4. **Stop-and-Go Dual-Wheel Parity, Steady-State & Tunnel Preservation (`REQ-FIL-091.4`)**:
   - Replaying the `2026-12-16_060629` dual-wheel + GNSS + IMU stop-and-go ride (`~1,916 m` wheel distance across 3 braking stops) SHALL keep both `DISTANCE_m_att_fused` and post-workout ERTS `DISTANCE_m` within `±0.5%` (`±10 m`, `1,906..1,926 m`), keep steady-state (`>= 30 s`) and GNSS-less tunnel dead-reckoning within `<= 0.3%` error, emit `0` non-finite values, and preserve archived `#31` & `#38` cycling and running/walking corpus bounds with synced SWE.3 `fusion_ekf.md`.

### Chesterton's Fence (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Net-new `REQ-FIL-091`, refining `REQ-FIL-070.1`, `REQ-FIL-070.2`, and `REQ-FIL-070.3` (`ATT-9955`) while keeping `REQ-FIL-076.2` and `REQ-FIL-081` intact.
2. **Historical Origin & Commit Trace**: `4da787be` (`ATT-9955`), `6962daba` (`ATT-10463`), `8385c64d` (`ATT-10321`), `74fd64c7` (`ATT-10010`).
3. **Root Reason for Existing Formulation**: `ATT-9955` set `1.15–5.0 s` thresholds to avoid 1-Hz BLE jitter and slow `0.8 m/s` climb false positives, and added `dismountOverride` (`> 0.60 m/s`) so parked-bike walking was not zeroed.
4. **Preservation of Core Invariants**: Preserves GNSS-absent (`NaN`) / tunnel / climb thresholds and `computeUpperBoundSpeed()` bit-exact, single-wheel dropout failover, `>= 4 s` / `WALKING_TRANSITION` dismount walking, `REQ-FIL-076.2` wheel arc authority, `REQ-FIL-081` outage ZUPT, 3-level lock DAG (`REQ-FIL-064.2`), `UnicycleOdometryEkf.kt` / `ErtsPostWorkoutRecomputer.kt` (`0` diff), backward-compatible public method signatures, and `0` UI/string/DB changes.

---

## 2. Acceptance Criteria (Given-When-Then)
- **AC-1 (`REQ-FIL-091.1`, `.2`)**: *Given* a bike braking from `4–6 m/s` to `0 m/s` while wheel distance freezes `>= 1.0 s` and GNSS decelerates toward `0 m/s`, *When* live `ATT Fused` processes 1-Hz GNSS and 50-Hz gyro ticks, *Then* stale held speed is capped post-GNSS by `min(decelBound, gnssSpeed)` and `DISTANCE_m_att_fused` avoids `+25 m` overshoot while `WALKING_TRANSITION` remains unclamped.
- **AC-2 (`REQ-FIL-091.3`, `.4`)**: *Given* the `2026-12-16_060629` dual-wheel + GNSS + IMU stop-and-go ride (`~1,916 m` cumulative wheel distance), *When* replayed through live `ATT Fused` and post-workout ERTS, *Then* both `DISTANCE_m_att_fused` and post-workout `DISTANCE_m` land within `±0.5%` (`±10 m`, `1,906..1,926 m`).
- **AC-3 (`REQ-FIL-091.1`, `.3`, `.4`)**: *Given* continuous steady riding (`>= 30 s`), a `0.8 m/s` climb, a 60 s GNSS-less tunnel, single-wheel dropout, and `>= 6 s` dismount walking, *When* live `ATT Fused` and ERTS run, *Then* steady & tunnel error stay `<= 0.3%`, climb/dropout/dismount behave identically, and `#31`/`#38` corpus bounds stay green.

---

## 3. Test Specification & Traceability Matrix (`TST-FIL-091`)
| Test ID | Target Suite (`app/src/test/...`) | Verification Scope (`5` `@Tst` Methods) | Maps To |
| :--- | :--- | :--- | :--- |
| `TST-FIL-091.1` | `WheelSpeedFreshnessTrackerTest.kt` | `computeBrakingUpperBoundSpeed()` (`min(C/t, max(0, 2C/t - v_held))`, `<= 0.50 m/s` snap, non-finite guards), `>= 1.0 s` GNSS-corroborated braking freeze, `hasAnyBrakingFrozenWheel` staggered dual-wheel visibility, single-wheel dropout & GNSS-absent (`NaN`) `TST-FIL-070.1` parity. | `REQ-FIL-091.1` |
| `TST-FIL-091.2` | `AttFusedDeviceTest.kt` | Post-GNSS `applySpeedUpperBound` ordering (lagging `1.29/1.02/0.67 m/s` GNSS cannot pull speed above `vMax`), 50-Hz fresh-GNSS clamping, corroborated braking wheel variance (`0.80`) & Huber-bypassed GNSS (`0.16`), `WALKING_TRANSITION` non-clamping, steady/tunnel `<= 0.3%`. | `REQ-FIL-091.2` |
| `TST-FIL-091.3` | `ExtendedRtsOdometrySmootherTest.kt` | `ErtsWheelSpeedSanitizer` whole-run `atEnd` zeroing (`rows 167/218/219` fixed; short moving-end preserved), pre-stop braking-ramp conservation (`integ > ddActual + 0.5*C`, GNSS-less tunnel `0.00%` drift), sustained-dismount `>= 4`-sample guard (`1–2 s` braking tails blocked; `>= 6 s` & `WALKING_TRANSITION` preserved). | `REQ-FIL-091.3` |
| `TST-FIL-091.4` | `ErtsPostWorkoutRecomputerTest.kt`, `OfflineTelemetryReplayHarnessTest.kt` + Contract Suites | Full `2026-12-16_060629` 3-stop dual-wheel live + ERTS replay (`1,906..1,926 m` `±0.5%`), steady/tunnel `<= 0.3%`, `#31` & `#38` corpus bounds, LoC/ABI/SWE.3 (`fusion_ekf.md`), and `:app:detekt` (`0`). | `REQ-FIL-091.4` |
