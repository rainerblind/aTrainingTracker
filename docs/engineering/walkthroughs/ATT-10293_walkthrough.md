# Stage 5 Verification Walkthrough: ATT-10293 — Prevent ERTS Post-Workout Distance Freeze, ±35% Slope Spikes & Indoor-Stop Inflation

**Ticket**: [ATT-10293](https://atrainingtracker.atlassian.net/browse/ATT-10293) (`3 SP`, `Bug`, `tier-a`, `severity-major`) | **Epic**: `ATT-166` | **Target Release**: `V5.0.0`  
**Branch**: `feature/ATT-10293` (rebased onto `sprint/2026-12-09_01_Früh` `030b59a0`) | **Gate 3**: `ATT-10342` (`PASS`)  
**Requirements / Tests**: `REQ-FIL-077` (`.1`–`.3`) `[Verified]` / `TST-FIL-077` (`.1`–`.3`) `[Verified]` | **Author**: AI Agent 1 (`--as agent1`) | **Date**: 2026-12-09

---

## 1. Summary of Verified Changes
1. **`ExtendedRtsOdometrySmoother.kt` (`1,175 / 1,500` LoC, `REQ-FIL-077.1`)**:
   - Unified `isDopplerSpeedTrusted(sample)` (using `validAccuracy(sample) > 0.0`, with `acc = validAccuracy(sample) ?: 10.0` at `:587`) across all 4 call sites: `ekf.updateSpeed`, `hasDirectSpeed`, `initialGatedSpeed`, and `updateDopplerHeading`/`updateOfflineHeading` (preserving `20–50 m` canopy running/cycling Doppler while rejecting `> 50 m` & indoor `STATIONARY`/`WALKING_TRANSITION`/`UNKNOWN` multipath).
   - Accuracy-gated `isStationarySample()` and `dismountOverride` (`accuracyMeters == null || accuracyMeters <= 20.0 m`), pinning indoor stops while preserving outdoor `TST-FIL-070.3` dismount walking (`acc <= 20 m`).
   - Direct-speed velocity decoupling: forward `ekf.updateGnssPosition(..., decoupleVelocity = isDiscontinuity || wheelActive || hasDirectSpeed)`, backward 1D decoupled velocity RTS (`velocityDecoupled = hasDirectSpeed`) on non-boundary moving epochs (preserving acceleration-compensated `[E, N]` smoothing for `TST-FIL-071.3`) + full SPD block-diagonal `[E, N, ψ, b_ωz] ⊕ [v]` decoupling (`P[i][2]=P[2][i]=0`, `i != 2`) on `stat || disc || wheel` boundaries, while keeping lat/lon-only and coarse-untrusted-GPS non-wheel segments coupled (`hasDirectSpeed == false`).
2. **`ExtendedRtsAltitudeSlopeSmoother.kt` (`1,174 / 1,500` LoC, `REQ-FIL-077.2`)**:
   - Baro-before-Ref initial QNH seeding (`initialAlt` from first finite `referenceAltitudeM`, `x[2] = firstSample.rawAltitudeM - initialAlt`).
   - Unanchored standstill protection: skips `hVec = [0, 0, 1]` bias update while `!hasSeenReference` WITHOUT setting `hasSeenBarometer = true` (preserving `isInitialBaroLock` when tick 0 is `NaN`), while keeping exact anchored `josephCovarianceUpdate3x3` cross-covariance correlation.
   - Top-level `O(N)` overflow-safe (`!exceedsWindowMs`) `±10 s` (`STANDSTILL_TRANSITION_GUARD_MS = 10_000L`) standstill-boundary pocket-extraction variance multiplier (`12.0×`) + 4-event-reset `AdaptiveBaroJitterTracker` (`MAX_ADAPTIVE_VAR_BARO = 25.0`, reset on `isStandstill`, `isBaroResetStep`, `isInitialBaroLock`, and `!rawAltitudeM.isFinite()`; strictly `0.0` on monotonic climbs).
3. **`OfflineTelemetryReplayHarness.kt` (`1,261` LoC, test-only, `REQ-FIL-077.3`) & SWE.3 `fusion_ekf.md` (`v1.0.23`)**:
   - Suppresses stale (`> 5 s`) GNSS fields, wires fresh-only `wheelSpeedMps` + `wheelStoppedConfirmed`, uses `freshRef` for baro-free `altInput` fallback, and populates `referenceIsGps = freshRef != null` + `referenceAccuracyMeters = lastGnssAltAcc`.
   - `ErtsPostWorkoutRecomputer.kt` untouched (`1,479 / 1,500` LoC); `0` UI/string/DB/monolith edits.

---

## 2. Archived Pixel 10 Field Ground-Truth Replay Results (`:app:replayRawTelemetry` on `d142eec8`)
| Session (Ground-Truth Spec) | Before (ERTS Baseline) | After (ERTS `d142eec8`) | Key Diagnostic Improvements | Verdict |
| :--- | :--- | :--- | :--- | :--- |
| `2026-12-07_173436` (`7,406±250 m`, `+80±25 m`) | `7,189.3 m`, `+230.0/-209.3 m`, `[-35.0%, +35.0%]` | **`7,234.0 m`**, **`+94.6/-93.7 m`**, **`[-16.2%, +11.6%]`** | `0.0 m/s` ticks (`cad>70`): `32 -> 0`; `t=2266..2306`: `[1.41, 2.35] m/s`; `t=2195..2320` slope: `[-7.0%, +6.6%]`; `\|slope\|>=20%`: `309 -> 0` | **GROUND TRUTH: PASS** |
| `2026-12-05_090645` (`2,524±200 m`, `+18±10 m`) | `3,335.6 m` (`+605.3 m` stationary), `+25.3/-21.2 m`, `[-9.8%, +17.6%]` | **`2,708.8 m`**, **`+25.6/-19.4 m`**, **`[-8.1%, +8.9%]`** | Stationary ERTS sum cut **-98.2%** (`605.3 -> 10.7 m`); closed-loop ascent/descent balanced | **GROUND TRUTH: PASS** |
| `2026-12-06_094746` (`2,223±180 m`, `+16±12 m`) | `2,744.0 m` (`+409.3 m` stationary), `+22.9/-17.2 m`, `[-10.4%, +6.4%]` | **`2,341.0 m`**, **`+22.9/-17.0 m`**, **`[-7.8%, +6.2%]`** | Stationary ERTS sum cut **-99.0%** (`409.3 -> 4.1 m`); slope range tightened cleanly | **GROUND TRUTH: PASS** |

---

## 3. Verification Evidence & Governance Checks
- **Targeted JVM & Contract Suites (`--verify-warm --ref feature/ATT-10293` on `d142eec8`)**: **`332/332` PASS (`0` fail, `0` skip)** across `com.atrainingtracker.banalservice.odometry.*`, `com.atrainingtracker.banalservice.replay.*`, `ErtsPostWorkoutRecomputerTest`, `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`, and `InterfaceSignatureDriftContractTest` (incl. all `9/9` `@Tst("TST-FIL-077.*")` methods).
- **Static Analysis & Compiler Hygiene**: `:app:detekt` **PASS (`0` findings)**; `0` new Kotlin compiler warnings.
- **Governance & Evidence Bundle**: `verify_requirement_governance.py` (`exit 0`, 100% REQ/TST/SYS/SWE parity); `tools/auto_gate.py --ticket ATT-10293 --tier tier-a --write-bundle --advance-jira` -> SHA-256 bundle committed under `docs/engineering/test_evidence/tickets/ATT-10293/`.
- **Emulator / Install Gate**: `agent_emulator.py check-install-required` -> `INSTALL_REQUIRED=true` (2 pure-Kotlin `banalservice/odometry` runtime files touched; `0` UI/layout/string changes; Stage 6 Cold Reviewer performs live emulator smoke check on `feature/ATT-10293`).
