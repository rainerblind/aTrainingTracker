# Stage 3 Implementation Plan: ATT-9786 - Guard `PhoneCarriageClassifier` Cycling Footstrike Suppression

**Ticket**: [ATT-9786](https://rainerblind.atlassian.net/browse/ATT-9786) | **Parent Epic**: [ATT-166](https://rainerblind.atlassian.net/browse/ATT-166)  
**Target Release**: `V5.0.0` | **Risk Tier**: `tier-a` (`1 SP`) | **Branch**: `feature/ATT-9786` | **Date**: 2026-11-27  
**Traceability**: `REQ-FIL-057` (`req_tracking_cockpit_part3.md` `v1.0.90`) $\leftrightarrow$ `TST-FIL-057` (`tst_tracking_cockpit_part2.md` `v1.0.97`)

---

## 1. Architecture & Exact Guard Design (`PhoneCarriageClassifier.kt` Only)
1. **Companion Constant (`+1` LoC)**:
   ```kotlin
   private const val ACCEL_ONLY_CYCLING_GUARD_SPEED_MPS = 4.5
   ```
2. **Single-Responsibility Pure Helper (`+10` LoC, complexity `<= 8`, max line `<= 112` chars)**:
   ```kotlin
   private fun isAccelOnlyFootstrikeBlocked(
       effectiveSpeed: Double?,
       bikeSpeedEvalMps: Double?
   ): Boolean {
       val runMaskSpeed = maxOf(RUN_CYCLING_MASK_SPEED_MPS, sportSpeedPriors.maxRunSpeedMps)
       if (stepDetectorRegistered && effectiveSpeed != null && effectiveSpeed >= runMaskSpeed) return true
       val cyclingGuard = committedMode.isCyclingMode() ||
           (sportHint == SportContextHint.CYCLING && !committedMode.isRunningMode() &&
               committedMode != PhoneCarriageMode.WALKING_TRANSITION)
       val speedEval = bikeSpeedEvalMps ?: effectiveSpeed
       val speedGuard = minOf(sportSpeedPriors.maxRunSpeedMps, ACCEL_ONLY_CYCLING_GUARD_SPEED_MPS)
       return cyclingGuard && (stepDetectorRegistered || (speedEval != null && speedEval >= speedGuard))
   }
   ```
3. **Call Site 1 — `evaluateRawCandidate(nowMs)` (`+3` LoC net before scoring condensation)**:
   - Compute `isEstablishedCycling`, `bikeLowSpeedFloorMps`, `runCyclingMaskSpeedMps`, `sustainedBikeSpeedMps`, and `bikeSpeedEvalMps` before `hasActiveRunningCadence` (exact existing formulas, reordered cleanly above line 711).
   - Compute `accelOnlyBlocked = stepFreqHz == null && isAccelOnlyFootstrikeBlocked(effectiveSpeed, bikeSpeedEvalMps)` and `admittedRunStepFreqHz = if (accelOnlyBlocked) null else effectiveRunStepFreqHz`.
   - Gate `hasActiveRunningCadence = admittedRunStepFreqHz != null && admittedRunStepFreqHz >= ACTIVE_FOOTSTRIKE_MIN_HZ` (which automatically gates `suppressCyclingForFootstrikes`, line 800 `runningPrior += 5.0`, and `allowHandheldGlanceBonus`) and pass `admittedRunStepFreqHz` to `scoreRunWaistHip(...)` and `scoreRunBicepArm(...)`.
   - Preserve `stepDetectorActiveAndZero` (`line 703`), `highRunningImpact` (`line 702`), `easyRunSuppressWalk`, `walkingSpeedBand`, and `quietImu` untouched (`REQ-FIL-034.1`/`.4`, `REQ-FIL-035.2`, `REQ-FIL-039.1`).
4. **Call Site 2 — `hasActiveRunFootstrike(nowMs)` (`+2` LoC)**:
   - Keep `if (stepFreqHz != null && stepFreqHz >= ACTIVE_FOOTSTRIKE_MIN_HZ) return true` first (hardware steps unconditionally authoritative).
   - Before `evaluateAccelFootstrike(effectiveNowMs)`: `val effSpd = effectiveSpeedMps(effectiveNowMs)` and `if (isAccelOnlyFootstrikeBlocked(effSpd, sustainedGnssSpeedMps(effectiveNowMs))) return false`.
5. **LoC Budget Invariant (`1,498 -> 1,496 / 1,500` LoC)**:
   - Condense the 6 `if (...) { Double.NEGATIVE_INFINITY } else { ... }` blocks in `evaluateRawCandidate` (`lines 831–869`, `-18` LoC, identical semantics, every line `<= 118` chars, `0` Detekt issues) to offset the `+16` added lines -> **net `-2` LoC (`1,496 / 1,500` LoC)**.

---

## 2. Atomic Implementation & Verification Steps (Post-Gate 3 PASS Only)
1. **Rule 4.1 Gate Check**: Run `python3 tools/jira_util.py check-gate <IMPL_PLAN_SUBTASK_KEY>` and confirm `GATE_PASSED` (exit `0`).
2. **Production Edit**: Apply Section 1 changes strictly to `PhoneCarriageClassifier.kt`; verify `wc -l <= 1500` and max added/modified line `<= 120` chars.
3. **Unit & Replay Tests**: Add `TST-FIL-057.1`/`.2` in `PhoneCarriageClassifierTest.kt` (using small private helpers `<= 45` lines, depth `<= 2`, `<= 120` chars/line) and `TST-FIL-057.3` in `OfflineTelemetryReplayHarnessTest.kt` (synthetic burst + `2026-11-26_202109.phone_raw.csv.gz` `Norma #10` `t=520..545 s` `0` `RUN_*` flips).
4. **Verification (via `parallel_sprint_lock.py --verify-warm`)**:
   - `:app:detekt` -> confirm `0` new findings on all 3 touched files (main + test).
   - `:app:testDebugUnitTest --rerun` across `PhoneCarriageClassifierTest`, `SmartphoneImuCadenceEstimatorTest`, `OfflineTelemetryReplayHarnessTest`, `SpeedAndLocationDevice_ATTFusedTest`, `KinematicSportTypeDiscriminatorTest`, `MultisportTransitionDetectorTest`, `ArchitectureConformanceContractTest`, `InterfaceSignatureDriftContractTest`.
   - `:app:replayRawTelemetry -PphoneRaw=/home/rainer/Dropbox/apps/Workouts/raw_sensor/2026-11-26_202109.phone_raw.csv.gz` confirming `0` `RUN_*` flips in `t=520..545 s`.
   - Check `agent_emulator.py check-install-required` -> if `true`, run `emulator-5554` smoke (`Rule 7.6` / `Rule 8.5`).
   - Run `tools/auto_gate.py --ticket ATT-9786 --tier tier-a --base-ref sprint/2026-11-27_02_Spät --write-bundle`, promote `REQ-FIL-057`/`TST-FIL-057` to `[Verified]`, run `verify_requirement_governance.py --sync-indexes`, author `ATT-9786_walkthrough.md`, and advance to `Final Review (Agent)` (leaving `feature/ATT-9786` unmerged for Stage 6 Cold Review).

---

## 3. Risks & Mitigations
- **Fast `5.6 m/s` permission-denied runner (`tstFil034_4` #2b)**: Protected because `cyclingGuard == false` (`UNKNOWN` hint & `UNKNOWN` mode) and `stepDetectorRegistered == false`.
- **Triathlon T2 dismount (`tstFil044_2`)**: Protected because `WALKING_TRANSITION`/`RUN_*` clears `cyclingGuard` and `2.0 m/s < 4.5 m/s`.
- **SensorHub trail step-batching gap (`tstFil039_1` #3)**: Protected because `stepDetectorActiveAndZero` & `highRunningImpact` are untouched and `committedMode == RUN_WAIST_HIP` (`cyclingGuard == false`, `3.0 < 5.5 m/s`).
