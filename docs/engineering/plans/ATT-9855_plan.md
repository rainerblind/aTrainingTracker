# Stage 3 Implementation Plan: `ATT-9855`

**Ticket**: `ATT-9855` (`1 SP`, `tier-a`, Bug, `severity-minor`) | **Requirements**: `REQ-FIL-062` | **Tests**: `TST-FIL-062` | **Base**: `sprint/2026-11-29_01_Früh` (`984490ae`) | **Target Release**: `V5.0.0`

## 1. SWE.2 / SWE.3 Architectural Decomposition & LoC Budgets (`Rule 8.8`, `REQ-PRO-114`, `REQ-PRO-129.2`)
- **Pure-JVM Carriage Classifier (`PhoneCarriageClassifier.kt`)**: Remove the overly broad `&& committedMode != PhoneCarriageMode.WALKING_TRANSITION` exclusion inside `isAccelOnlyFootstrikeBlocked(effectiveSpeed, bikeSpeedEvalMps)` (`PhoneCarriageClassifier.kt:891-900`):
  ```kotlin
  private fun isAccelOnlyFootstrikeBlocked(effectiveSpeed: Double?, bikeSpeedEvalMps: Double?): Boolean {
      val runMaskSpeed = maxOf(RUN_CYCLING_MASK_SPEED_MPS, sportSpeedPriors.maxRunSpeedMps)
      if (stepDetectorRegistered && effectiveSpeed != null && effectiveSpeed >= runMaskSpeed) return true
      val cyclingGuard = committedMode.isCyclingMode() ||
          (sportHint == SportContextHint.CYCLING && !committedMode.isRunningMode())
      val speedEval = bikeSpeedEvalMps ?: effectiveSpeed
      val speedGuard = minOf(sportSpeedPriors.maxRunSpeedMps, ACCEL_ONLY_CYCLING_GUARD_SPEED_MPS)
      return cyclingGuard && (stepDetectorRegistered || (speedEval != null && speedEval >= speedGuard))
  }
  ```
  Both callers (`hasActiveRunFootstrike()` at `:488`, after HW step short-circuit `:484`; `evaluateRawCandidate()` at `:740`, gated on `stepFreqHz == null`) inherit the fix automatically with zero new fields, zero allocations, and unchanged `@JvmOverloads` ABI.
- **SWE.3 Detailed Design Maintenance (`REQ-PRO-114`)**: Update `docs/architecture/detailed_design/fusion_ekf.md` (`v1.0.3 -> v1.0.4`) with `PhoneCarriageClassifier.kt` (`1,493 LOC`), `REQ-FIL-062` / `TST-FIL-062` traceability, and post-pause `WALKING_TRANSITION` cycling accel-ACF guard note.

| Target Production File | Role / Key Symbols | Current -> Target LoC Budget |
| :--- | :--- | :---: |
| `PhoneCarriageClassifier.kt` (`banalservice/odometry/`) | `isAccelOnlyFootstrikeBlocked()` (`:891-899`, removes `committedMode != PhoneCarriageMode.WALKING_TRANSITION` from `cyclingGuard`) | `1,494 -> 1,493 / 1,500` (`<= 1,498`) |

- **Explicitly Untouched**: `PhoneCarriageMode.kt`, `SmartphoneImuCadenceEstimator.kt`, `SpeedAndLocationDevice_ATTFused.kt`, `SportSpeedPriors.kt`, `MultisportTransitionDetector.kt`, `PhoneCarriageMode` codes `-1..7`, SQLite schemas, UI, and `strings*.xml` (`0` edits; non-UI ticket).

## 2. Atomic Implementation Steps (Execute Strictly After Gate 3 `PASS`)
1. **Step 1 — Verify Gate 3 Sign-Off (`Rule 4.1`)**: Run `python3 /home/rainer/AndroidStudioProjects/aTrainingTracker/tools/jira_util.py check-gate <IMPL_PLAN_SUBTASK_KEY>` and confirm exit `0` (`GATE_PASSED`) before modifying any file under `app/src/`.
2. **Step 2 — Update `isAccelOnlyFootstrikeBlocked()` in `PhoneCarriageClassifier.kt` (`REQ-FIL-062.1`, `REQ-FIL-062.2`)**:
   - Remove `&& committedMode != PhoneCarriageMode.WALKING_TRANSITION` at `PhoneCarriageClassifier.kt:895-896`.
   - Confirm `wc -l PhoneCarriageClassifier.kt == 1493` (`<= 1,498 / 1,500` LoC), max edited line `<= 120` chars, and `0` Detekt regressions.
3. **Step 3 — Author `TST-FIL-062.1` & `TST-FIL-062.2` Regression Tests in `PhoneCarriageClassifierTest.kt` (`REQ-FIL-062.1`–`.3`)**:
   - Add `TST-FIL-062.1` (`testPostPauseWalkingTransitionCyclingRemount_blocksRoadVibrationAccelAcf_tstFil062_1`): reproduce `2026-11-28_090621` `TT 636..644` -> `230 s` pause -> `TT 874..883` (`sportHint = CYCLING`, `committedMode = WALKING_TRANSITION`, bumpy `3.5–3.8 Hz` accel ACF, `0` HW steps) for both (a) `stepDetectorRegistered = true` (`3.4 -> 5.4 m/s`) and (b) `stepDetectorRegistered = false` (`4.65 -> 5.43 m/s >= 4.5 m/s`), asserting `hasActiveRunFootstrike() == false`, direct `WALKING_TRANSITION -> BIKE_*`, and `0` `RUN_WAIST_HIP` ticks (using concise helpers `<= 45` lines, max line `<= 120` chars, `0` new Detekt findings).
   - Add `TST-FIL-062.2` (`testWalkingTransitionToRun_preservedForRunningUnknownAndCyclingWithHardwareSteps_tstFil062_2`): verify `WALKING_TRANSITION -> RUN_*` (`2.8–4.0 m/s`) and `hasActiveRunFootstrike() == true` continue working for `RUNNING` (`stepReg = false/true`), `UNKNOWN` (`stepReg = false/true`), and `CYCLING` with genuine HW `TYPE_STEP_DETECTOR` events (`2.75 Hz >= 2.25 Hz`), while existing `TST_FIL_044_2` (`2.0 m/s`) and `tstFil057_2` (`2.8 m/s`) T2 dismount tests remain untouched and green.
   - Add `TST-FIL-062` to the header traceability comment of `PhoneCarriageClassifierTest.kt`.
4. **Step 4 — Synchronize SWE.3 Detailed Design & Verify (`REQ-FIL-062.3`)**:
   - Update `docs/architecture/detailed_design/fusion_ekf.md` (`v1.0.3 -> v1.0.4`, `1,493 LOC`, `REQ-FIL-062` / `TST-FIL-062`).
   - Run targeted verification tests, `:app:detekt`, `tools/auto_gate.py --ticket ATT-9855 --tier tier-a --base-ref sprint/2026-11-29_01_Früh --write-bundle`, promote `REQ-FIL-062`/`TST-FIL-062` to `[Verified]`, run `verify_requirement_governance.py --sync-indexes`, author `ATT-9855_walkthrough.md`, and advance to `Final Review (Agent)` (leaving `feature/ATT-9855` unmerged for Stage 6 Cold Review).

## 3. Invariants, Verification Commands & Rollback
- **Invariants**: Hardware `TYPE_STEP_DETECTOR` (`>= 2.25 Hz`) unconditionally authoritative; `RUNNING`/`UNKNOWN` `WALKING_TRANSITION -> RUN_*` preserved; Triathlon T2 denied-permission accel-only joggers (`2.0`/`2.8 m/s < 4.5 m/s`, `TST_FIL_044_2`, `tstFil057_2`) preserved; already-running `!committedMode.isRunningMode()` batching-gap immunity preserved; `Norma #10` / `Zum Bäcker #63` / jacket-pocket replays (`REQ-FIL-056`, `REQ-FIL-057`, `REQ-FIL-061`) preserved; `@JvmOverloads` ABI & `PhoneCarriageMode` codes `-1..7` unchanged; `PhoneCarriageClassifier.kt <= 1,498 / 1,500` LoC (`1,493`); `0` new Detekt/compiler warnings; `0` UI/string/DB edits.
- **Stage 4/5 Verification Commands** (`--verify-warm`, NEVER `--rerun-tasks`):
  - `python3 tools/parallel_sprint_lock.py --verify-warm --ref feature/ATT-9855 -- ./gradlew -Pkotlin.daemon.jvmargs=-Xmx3072m -Dorg.gradle.jvmargs=-Xmx4096m :app:testDebugUnitTest --rerun --tests "*PhoneCarriageClassifierTest*" --tests "*OfflineTelemetryReplayHarnessTest*" --tests "*SmartphoneImuCadenceEstimatorTest*" --tests "*SpeedAndLocationDevice_ATTFusedTest*" --tests "*KinematicSportTypeDiscriminatorTest*" --tests "*MultisportTransitionDetectorTest*" --tests "*ArchitectureConformanceContractTest*" --tests "*InterfaceSignatureDriftContractTest*" --tests "*DetailedDesignParityContractTest*"`
  - `python3 tools/auto_gate.py --ticket ATT-9855 --tier tier-a --base-ref sprint/2026-11-29_01_Früh --write-bundle --advance-jira`
- **Rollback**: Single atomic `git revert` on `feature/ATT-9855`; zero DB migration or UI rollback risk.
