# Stage 5 Verification Walkthrough: `ATT-11025`

- **Ticket**: `ATT-11025` (`tier-a`, `5 SP`, Epic `ATT-166`) | **Branch**: `feature/ATT-11025` (from `sprint/2027-01-01_01_Früh`)
- **Gate 3**: `ATT-11100` (`PASS`) — all 4 guardrails (`G1`–`G4`) implemented verbatim.
- **Localization**: `N/A - 0 string changes` (`0` `strings*.xml` edits; `Rule 8.10.4` Lean Testing Pyramid: `0` net-new micro-test files).

## 1. Implementation Summary & LoC Ceilings
1. **`FootPodCalibrator.kt` (`523 / 1,500` LoC, pure-JVM `0` `android.*` deps)** — `REQ-SEN-044.1`, `REQ-SEN-047.1`:
   - Added `45 m` net-chord straightness (`chord2d / sumStep2d >= 0.985`), unwrapped heading span (`<= 25.0°`), and steady-speed gating (`|dv/dt| <= 0.45 m/s²` with `3.0 s` post-transient settle cooldown + within-window relative speed spread `<= 0.25`).
   - **G1**: Anchors `(pendingStartLat, pendingStartLon)` to `(pLat, pLon)` on the first accepted step (`!pendingHasStartPos`), accumulates `pendingSumStep2dMeters += dist2d` with `(pendingEndLat, pendingEndLon) = (lat, lon)`, guards `pendingMin/MaxUnwrappedBearingDeg` on `lastUnwrappedBearingDeg.isFinite()`, and clears `prevStepSpeedMps = Double.NaN` on `badDt`/stop/`breakSegment()`/`reset()` while updating `prevStepSpeedMps` on accel-rejected moving steps. Public `processStep()` and 10-field `DiagnosticsSnapshot` ABIs preserved.
2. **`FootPodPostWorkoutCalibrator.kt` (`759 / 1,500` LoC)** — `REQ-SEN-044.2`, `REQ-SEN-047.3`, `REQ-FIL-086.3`:
   - Added two-level Bayesian inter-session prior fusion (`resolveConvergedPrior`, `isConvergedAutoRecord`, `computeDeduplicatedPriorDistance`, `fuseSessionWithPrior`: `P_prior = max(2.5e-5, 1e-4 / max(1.0, D_prior / 2000.0)) + 2.5e-5`, `R_sess = P_within + 1e-4 * max(1.0, 2000.0 / D_sess)`, single-session `|Δk| <= 0.015` cap) across both Pass-2 (`estimateRefinedFactorInMemory`) and `POST_WORKOUT_ERTS` (`calibrateSingleDevice`) while preserving uncapped cold-start convergence (`DEFAULT_INITIAL_VARIANCE = 0.01`) on uncalibrated, `MANUAL_RESET`, and `MANUAL_OVERRIDE` shoes.
   - **G2**: `runCalibratorOnTrajectory()` executes `cal.breakSegment(); continue` on `!ExtendedRtsOdometrySmoother.hasValidGnssFix(row.latitude, row.longitude)` and passes `row.accuracyM` unclamped when `> 15.0 m`.
3. **`ErtsExternalDistanceConserver.kt` (`327 / 800` LoC, pure-JVM)** — `REQ-FIL-095.2`:
   - Added open-sky trajectory arc-length conservation guard (`OPEN_SKY_TRAJECTORY_GUARD_MAX_ACC_M = 10.0`, `MIN_TRAJECTORY_GUARD_SPAN_M = 100.0`, `MAX_FOOTPOD_TRAJECTORY_DIVERGENCE_RATIO = 0.008`) strictly for `SOURCE_FOOTPOD`, clamping only well-anchored open-sky spans within `±0.8%` of smoothed ENU arc length while scaling unanchored/canopy/tunnel/indoor spans independently to hardware foot-pod distance and leaving `SOURCE_WHEEL` 100% untouched.
   - **G3**: `isEligibleFootPodStep()` supports speed-only runs (`footPodDistancesM == null`) via `openSkyAnchored[k] && openSkyAnchored[k-1]` while preserving `isValidStepDelta(dist, k, MAX_FOOTPOD_STEP_MPS * dtSec)` whenever `footPodDistancesM != null`.
4. **`ExtendedRtsOdometrySmoother.kt` (`1,377 / 1,385` LoC — `-2` LoC vs `1,379` baseline; G4)** — `REQ-FIL-095.2`:
   - Populates `openSkyAnchoredMask[i] = gnssAnchoredMask[i] && acc <= 10.0` and passes it to `ExternalConservationInputs` when `segWheelDist != null || segPodDist != null || hasFootPod`.
5. **SWE.3 & Living Docs Synced**:
   - `docs/architecture/detailed_design/fusion_ekf.md` (`v1.0.76 -> v1.0.77`), `req_tracking_cockpit_part2.md` (`v1.0.185`), `req_tracking_cockpit_part4.md` (`v1.0.127`), `tst_tracking_cockpit_part1.md` (`v1.0.159`), `tst_tracking_cockpit_part3.md` (`v1.0.149`), and synced master indexes `docs/requirements.md` / `docs/tests.md` (`[Verified]`).

## 2. Verification Results (`144 / 144` PASS, `0` Detekt, `INSTALL_REQUIRED=false`)

| Verification Check / Suite | Result | Traceability / Scope |
| :--- | :--- | :--- |
| `FootPodCalibratorTest` | `8 / 8` PASS | `TST-SEN-044.1`, `TST-SEN-047.1` (pure-JVM: bends, `4 x 30` strides, straightness/heading/steady-speed gates) |
| `FootPodPostWorkoutCalibratorTest` | `6 / 6` PASS | `TST-SEN-044.2` (converged-prior stability, `2026-12-29_121601` model, cold/`MANUAL_RESET` fast convergence, dropout break) |
| `ErtsFootPodOdometryHelperTest` | `4 / 4` PASS | `TST-SEN-047.3` (Pass-2 converged prior + stride/bend rejection parity) |
| `ExtendedRtsOdometrySmootherTest` | `37 / 37` PASS | `TST-FIL-095.2` (pure-JVM: open-sky `±0.8%` guard, speed-only `null` dist, canopy/tunnel/indoor & `SOURCE_WHEEL` authority) |
| `ErtsPostWorkoutRecomputerTest` | `41 / 41` PASS | `TST-FIL-086.3` (end-to-end `2026-12-29_121601` run: prior preserved, distance reconciled to smoothed polyline) |
| Companion Odometry & Freshness Suites (`3`) | `20 / 20` PASS | `FootPodCalibrationSessionCoordinatorTest` (`8/8`), `FootPodSpeedFreshnessTrackerTest` (`4/4`), `WheelSpeedFreshnessTrackerTest` (`8/8`) |
| Architecture & Contract Suites (`3`) | `28 / 28` PASS | `ArchitectureConformanceContractTest` (`22/22`), `DetailedDesignParityContractTest` (`3/3`), `InterfaceSignatureDriftContractTest` (`3/3`) |
| Static Analysis & Governance | `PASS` | `:app:detekt` `0` issues; `verify_requirement_governance.py` & `check_static_analysis_baselines.py --require-pmd` PASS |
| On-Device Check (`agent_emulator.py`) | `INSTALL_REQUIRED=false` | Pure domain/odometry/fusion diff (`0` UI/Compose/Activity/Fragment/Manifest/Service/resource edits); emulator install skipped per Rule 7.6 |
| Automated Gate & Evidence Bundle | `PASS` | `docs/engineering/test_evidence/tickets/ATT-11025/` (`manifest.json`, `evidence_summary.json`, `junit_summary.json`) |
