# Stage 2 Requirement & Test Specification: ATT-10481 — Fix Forest-Canopy GNSS Doppler Speed Under-Reading & ERTS Position-vs-Distance Shortfall

**Ticket**: [ATT-10481](https://atrainingtracker.atlassian.net/browse/ATT-10481) | **Parent Epic**: [ATT-166](https://atrainingtracker.atlassian.net/browse/ATT-166) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Reserved IDs**: `REQ-FIL-085` (`.1`–`.4`), `TST-FIL-085` (`.1`–`.4`) | **Localization Parity**: `N/A - 0 string changes` | **Revision**: `Rev 1` (Gate 3 `ATT-10531`)  
**Author**: AI Agent 1 (Lane 2 Author) | **Date**: 2026-12-14

---

## 1. Formal Requirement Specification (`REQ-FIL-085`)
- **Title**: Forest-Canopy GNSS Doppler Speed Variance Inflation & ERTS Trajectory-to-Distance Reconciliation (`ATT-10481`) `[Planned]`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-010`
- **Priority**: High | **Type**: Functional | **Verification Method**: Unit, Integration
- **Implementation**: `DirectedGnssBaselineEstimator.kt`, `ExtendedRtsOdometrySmoother.kt`

### Normative Clauses (`REQ-PRO-161` Q1–Q5 Compliant)
1. **Live Canopy GNSS Doppler Speed Noise Inflation (`REQ-FIL-085.1`)**:
   - Whenever live coupled horizontal odometry encounters degraded GNSS accuracy beyond `10.0 m` (`acc > 10.0 m`) without an active or stale-held authoritative external speed sensor, live Doppler speed variance SHALL follow a `C^0`-continuous canopy inflation ramp anchored at `0.64 (m/s)^2` (`sigma = 0.80 m/s` at `10.0 m`, rising to `23.04` at `12.0 m`, `77.44` at `14.0 m`, and capped at `144.0 (m/s)^2` across `15.6–48.0 m` with exact `C^0` handoff to `(acc * 0.25)^2` at `48.0 m`) so biased low canopy Doppler readings cannot drag live fused speed below steadily advancing GNSS position kinematics (within `<= 5%` without baseline and `< 1%` with directed baseline), while leaving open-sky (`acc <= 10.0 m`), external-speed-governed updates, and decoupled forward post-workout smoothing unchanged.
2. **ERTS Trajectory-Consistent Non-Wheel Speed & Distance Reconciliation (`REQ-FIL-085.2`)**:
   - When post-workout odometry smoothing completes on a contiguous segment without an authoritative external speed sensor anchoring velocity, the smoother SHALL reconcile smoothed speed and per-step distance increments with the smoothed horizontal trajectory chord (`hypot(dE, dN) / dt`) on consecutive GNSS-anchored (`acc <= 20.0 m`), non-stationary, non-pause, non-discontinuity, non-external-speed moving epochs—unconditionally bounded by the local transition speed envelope and `<= max(1.5 * v_rts, v_rts + 1.25 m/s)` for every non-negative finite `v_rts` (including near-zero speeds)—so cumulative smoothed distance agrees with the smoothed trajectory's 5-second Haversine arc length within `<= 2.0%`.
3. **Stationary ZUPT, Canopy-Outage Turn, Pause & External-Odometry Preservation (`REQ-FIL-085.3`)**:
   - Post-workout trajectory reconciliation and live canopy Doppler inflation SHALL preserve `0.0 m/s` speed and `0.0 m` displacement across all stationary and pause-boundary epochs (`ATT-10463`), preserve tight `(E, N)` smoothing and non-zero running speed without catch-up spikes across unanchored (`acc > 20.0 m`) canopy-outage turns and post-standstill/teleport transitions (`ATT-10293`), and leave external speed-sensor (`wheelSpeedMps` / `suppressForWheel`) governed segments anchored strictly to authoritative external odometry (`<= 0.8%` calibrated arc length; live/ERTS `DeviceType.RUN_SPEED` foot-pod ingestion is delivered by companion `ATT-10478`).
4. **Empirical Forest-Canopy & Multi-Session Corpus Fidelity (`REQ-FIL-085.4`)**:
   - Replaying sensor-free forest runs exhibiting `10–18 m` GNSS accuracy and `10–14%` negative Doppler bias (including synthetic `2026-12-12_135458`-calibrated and archived forest-run recordings) SHALL eliminate the `−5.6%` ERTS position-vs-distance shortfall (reconciling cumulative distance within `<= 2.0%` of smoothed 5-s Haversine arc length and within ground-truth tolerance) with zero regression on stationary-outage walks or wheel-equipped cycling rides.

### Chesterton's Fence (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Net-new `REQ-FIL-085`, refining `REQ-FIL-074.2` (live canopy Doppler variance ramp above `10.0 m` without wheel) and `REQ-FIL-077.1` (post-RTS non-wheel trajectory-speed reconciliation).
2. **Historical Origin & Commit Trace**: `74fd64c7` (`ATT-10010`), `82caaa95` (`ATT-10293`), `8385c64d` (`ATT-10321`), `6962daba` (`ATT-10463`).
3. **Root Reason for Existing Formulation**: `ATT-10010` used mild `((acc - 8.0) * 0.30)^2` inflation (`1.44` at `12 m`), leaving Doppler dominant on `10–14 m` canopy trails; `ATT-10293` decoupled `[E, N] <-> v` in forward/backward ERTS to prevent 150° canopy-outage position snaps from projecting into `0.0 m/s` plateaus (so forward ERTS MUST retain `calibratedDopplerSpeedVariance(acc)` to avoid `P[2][2]`/`P[0][0]` inflation).
4. **Preservation of Core Invariants**: Retains `acc <= 10.0 m` and `suppressForWheel = true` Doppler variance bit-exact (`REQ-FIL-070.2`, `REQ-FIL-074.2`), preserves `C^0` continuity at `10.0 m` and `48.0 m`, keeps forward ERTS `L721` & decoupled backward RTS intact (`REQ-FIL-077.1`), unconditionally bounds reconciled speed (`no +Infinity` bypass), preserves `ATT-10463` `0.0 m` stationary clamping, `TST-FIL-032.3` `+35.66 m` exit-jump immunity, `TST-FIL-076.2` `<= 0.8%` wheel arc fidelity, direct `smoothSnapshots()` ABI, `REQ-FIL-064.2` lock ordering, and `0` UI/string/DB edits.

---

## 2. Acceptance Criteria (Given-When-Then)
- **AC-1 (`REQ-FIL-085.2`, `REQ-FIL-085.4`)**: *Given* a sensor-free forest running track where GNSS horizontal accuracy is `10–18 m` and `Location.getSpeed()` under-reads actual ground velocity by `10–14%`, *When* `ExtendedRtsOdometrySmoother` smooths the workout, *Then* cumulative `deltaDistanceMeters` agrees with the smoothed trajectory's 5-s Haversine arc length within `<= 2%` (eliminating the `−5.6%` / `−505 m` shortfall).
- **AC-2 (`REQ-FIL-085.1`)**: *Given* live `ATT Fused` tracking under degraded GNSS accuracy (`acc > 10 m`) without an external speed sensor, *When* biased low `Location.getSpeed()` readings arrive alongside steadily advancing GNSS positions, *Then* `UnicycleOdometryEkf` down-weights GNSS Doppler speed via the `C^0` ramp so live `SPEED_mps_att_fused` tracks true ground speed rather than lagging `~10%` low.
- **AC-3 (`REQ-FIL-085.3`)**: *Given* a stationary athlete during a GNSS outage or poor canopy fix (`ATT-10463`), *When* live EKF and ERTS smoothing run, *Then* stationary clamping continues to emit `0.0 m` displacement with zero phantom distance creep.
- **AC-4 (`REQ-FIL-085.3`)**: *Given* a workout with an authoritative calibrated external speed sensor (`wheelSpeedMps` / `suppressForWheel`, covering wheel sensors and future `ATT-10478` foot pods), *When* ERTS smoothing runs, *Then* authoritative external odometry continues to govern speed and distance cleanly.

---

## 3. Test Specification & Traceability Matrix (`TST-FIL-085`)
| Test ID | Target Suite (`app/src/test/...`) | Verification Scope (`6` `@Tst` Methods) | Maps To |
| :--- | :--- | :--- | :--- |
| `TST-FIL-085.1` | `DirectedGnssBaselineEstimatorTest.kt`, `UnicycleOdometryEkfTest.kt`, `AttFusedDeviceTest.kt` | `C^0`-continuous canopy Doppler variance curve (`acc <= 10 m` & `suppressForWheel = true` unchanged; `10.0->0.64`, `10.5->3.24`, `12.0->23.04`, `14.0->77.44`, `15.6..48.0->144.0`, `60.0->225.0`); live `UnicycleOdometryEkf` & `AttFusedDevice` sensor-free degraded canopy (`acc = 12–18 m`, `-12..-14%` Doppler bias) tracks true ground speed (`<= 5%` without baseline, `< 1%` with baseline) instead of lagging `~10–12%` low, with zero stationary creep. | `REQ-FIL-085.1` |
| `TST-FIL-085.2` | `ExtendedRtsOdometrySmootherTest.kt` | Sensor-free 68-min `2026-12-12_135458`-calibrated winding forest run (`acc = 6..18 m`, monotonic `-3.6%..-14.4%` Doppler bias, ~`8.98 km`): ERTS `sum(deltaDistanceMeters)` agrees with smoothed 5-s Haversine arc length within `<= 2%` (target `<= 1%`), smoothed `(E, N)` RMSE remains tight, smoothed `speedMps` matches ground speed, and `14,400`-sample runtime stays `< 100 ms`. | `REQ-FIL-085.2` |
| `TST-FIL-085.3` | `ExtendedRtsOdometrySmootherTest.kt` | Invariant matrix: stationary ZUPT + poor canopy fixes emit strictly `0.0 m/s` & `0.0 m` (`ATT-10463` / `TST-FIL-032.3`); near-zero non-stationary multipath (`v_rts <= 0.05`) stays capped at `<= 1.25 m/s` (zero `+Infinity` bypass); `+35.66 m` exit jump, teleport discontinuity, and `acc = 38–46 m` 150° canopy-turn (`TST-FIL-077.1`) stay spike/plateau-free; external `wheelSpeedMps` curved workout stays governed by external odometry (`<= 0.8%`, `TST-FIL-076.2`); direct `smoothSnapshots()` unchanged. | `REQ-FIL-085.3` |
| `TST-FIL-085.4` | `OfflineTelemetryReplayHarnessTest.kt` + Contract Suites | Always-on synthetic forest canopy replay + conditional `2026-12-12_135458` archive + archived `2026-12-07_173436` (`7,406 ± 250 m`, zero live `acc > 10 m` speed drops), `2026-12-02_190618` (`#47`, `5,310 ± 250 m`), `2026-12-02_060348` (`#31`, wheel), & `2026-12-11_164256` (`ATT-10463` stationary); plus LoC/ABI/SWE.3 (`fusion_ekf.md`) & `:app:detekt` (`0` findings). | `REQ-FIL-085.4` |
