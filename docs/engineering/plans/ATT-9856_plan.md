# Stage 3 Implementation Plan: `ATT-9856`

**Ticket**: `ATT-9856` (`2 SP`, `tier-a`) | **Requirements**: `REQ-FIL-061` | **Tests**: `TST-FIL-061` | **Base**: `sprint/2026-11-29_01_Früh` (`d3b3ca9a`) | **Target Release**: `V5.0.0`

## 1. SWE.2 Architectural Decomposition & LoC Budgets (`Rule 8.8`, `REQ-PRO-114`, `REQ-PRO-129.2`)
- **Pure-JVM Carriage Classifier (`PhoneCarriageClassifier.kt`)**: Recalibrate `scoreBikeJerseyBack()` and `scoreBikeFrontPocket()` around kinematics (`swingSdDeg`, `yawResidualRms`, `0.80–1.75 Hz` oscillation) rather than clothing barometric noise; consolidate repeated mode commits (`:517, :533, :555, :585`) into a private `commitMode(newMode, nowMs)` helper that tracks `cyclingRegimeSinceMs` strictly on non-`UNKNOWN`, non-cycling -> cycling transitions (`POST_MOUNT_REFINEMENT_WINDOW_MS = 15_000L`) and resets it on leaving cycling / `reset()`; raise `requiredDwellMs(BIKE_JERSEY_BACK, BIKE_FRONT_POCKET)` to `maxOf(mountHysteresisMs, JERSEY_TO_FRONT_POCKET_HYSTERESIS_MIN_MS)` (`6_000L` ms). Zero Android dependencies, unchanged `@JvmOverloads` ABI.
- **Centralized Filter Profile (`PhoneCarriageMode.kt`)**: Align `BIKE_JERSEY_BACK.profile` baro parameters (`baroMedianWindowSize = 7`, `baroMaxSlewRateMps = 0.85`, `rBaroM2 = 1.5`, `ertsBaroVarianceM2 = 1.5`) so live `AltitudeAndSlopeDevice_ATTFused` and post-workout `ErtsPostWorkoutRecomputer` / `ExtendedRtsAltitudeSlopeSmoother` inherit improved jacket-pocket baro robustness automatically via the single source of truth (`docs/coding_standards.md` §1.1).
- **SWE.3 Detailed Design Maintenance (`REQ-PRO-114`)**: Update `docs/architecture/detailed_design/fusion_ekf.md` (`v1.0.2 -> v1.0.3`) with `REQ-FIL-061` / `TST-FIL-061` traceability, per-leg post-mount refinement, and updated `BIKE_JERSEY_BACK` baro profile.

| Target Production File | Role / Key Symbols | Current -> Target LoC Budget |
| :--- | :--- | :---: |
| `PhoneCarriageClassifier.kt` (`banalservice/odometry/`) | `POST_MOUNT_REFINEMENT_WINDOW_MS = 15_000L`, `JERSEY_TO_FRONT_POCKET_HYSTERESIS_MIN_MS = 6_000L`, `cyclingRegimeSinceMs`, `commitMode()`, updated `inStartupRefinement`, `requiredDwellMs()`, kinematics-anchored `scoreBikeJerseyBack()` & `scoreBikeFrontPocket()` | `1,496 -> <= 1,498 / 1,500` |
| `PhoneCarriageMode.kt` (`banalservice/odometry/`) | `BIKE_JERSEY_BACK.profile` (`baroMedianWindowSize = 7`, `baroMaxSlewRateMps = 0.85`, `rBaroM2 = 1.5`, `ertsBaroVarianceM2 = 1.5`) | `256 -> 256 / 1,500` |

- **Explicitly Untouched**: `scoreBikeHandlebar()`, `SmartphoneImuCadenceEstimator.kt`, `AltitudeAndSlopeDevice_ATTFused.kt`, `SpeedAndLocationDevice_ATTFused.kt`, `ErtsPostWorkoutRecomputer.kt`, `ExtendedRtsAltitudeSlopeSmoother.kt`, `PhoneCarriageMode` codes `-1..7`, SQLite schemas, UI, and `strings*.xml` (`0` edits).

## 2. Atomic Implementation Steps (Execute Strictly After Gate 3 `PASS`)
1. **Step 1 — Verify Gate 3 Sign-Off (`Rule 4.1`)**: Run `python3 /home/rainer/AndroidStudioProjects/aTrainingTracker/tools/jira_util.py check-gate <IMPL_PLAN_SUBTASK_KEY>` and confirm exit `0` (`GATE_PASSED`) before modifying any file under `app/src/`.
2. **Step 2 — Recalibrate Scoring, Post-Mount Refinement & Bump Dwell in `PhoneCarriageClassifier.kt` (`REQ-FIL-061.1`, `REQ-FIL-061.2`)**:
   - Add `private const val POST_MOUNT_REFINEMENT_WINDOW_MS = 15_000L` and `private const val JERSEY_TO_FRONT_POCKET_HYSTERESIS_MIN_MS = 6_000L` in `companion object`, plus `private var cyclingRegimeSinceMs: Long = Long.MIN_VALUE` (cleared in `reset()`).
   - Extract `private fun commitMode(newMode: PhoneCarriageMode, nowMs: Long, seedCandidateSinceMs: Long = Long.MIN_VALUE)` consolidating the 4 commit sites (`:517, :533, :555, :585`) so entering `newMode.isCyclingMode()` from a non-`UNKNOWN`, non-cycling mode sets `cyclingRegimeSinceMs = nowMs` (leaving `Long.MIN_VALUE` on cold `UNKNOWN -> BIKE_*` so `coastClf` in `tstFil050_2` stays invariant), and leaving cycling clears `cyclingRegimeSinceMs = Long.MIN_VALUE`.
   - Extend `inStartupRefinement` (`:572`) with `|| (cyclingRegimeSinceMs > Long.MIN_VALUE && (candidateSinceMs - cyclingRegimeSinceMs) in 0L..POST_MOUNT_REFINEMENT_WINDOW_MS)`.
   - Add `from == PhoneCarriageMode.BIKE_JERSEY_BACK && to == PhoneCarriageMode.BIKE_FRONT_POCKET -> maxOf(mountHysteresisMs, JERSEY_TO_FRONT_POCKET_HYSTERESIS_MIN_MS)` in `requiredDwellMs()` (`:616-626`).
   - Update `scoreBikeJerseyBack()` (`:925-945`) and `scoreBikeFrontPocket()` (`:947-968`) per `REQ-FIL-061.1` using concise `when` blocks keeping `PhoneCarriageClassifier.kt <= 1,498 / 1,500` LoC and max line length `<= 120` chars.
3. **Step 3 — Align `BIKE_JERSEY_BACK.profile` Baro Parameters in `PhoneCarriageMode.kt` (`REQ-FIL-061.3`)**:
   - Update `BIKE_JERSEY_BACK.profile` (`:148-157`): `baroMedianWindowSize = 7`, `baroMaxSlewRateMps = 0.85`, `rBaroM2 = 1.5`, `ertsBaroVarianceM2 = 1.5`.
4. **Step 4 — Author `TST-FIL-061.1`–`.3` Unit & Replay Tests + SWE.3 Sync (`REQ-FIL-061.4`)**:
   - Update `fp_50` in `PhoneCarriageClassifierTest.kt:3109` (`pitchAmpDeg = 13.0`, `yawAmpRadPerSec = 0.52`, aligning `TST-FIL-056.2` to true thigh-coupled front-pocket kinematics per Chesterton's Fence).
   - Add `TST-FIL-061.1` & `TST-FIL-061.2` tests to `PhoneCarriageClassifierTest.kt` (jacket back pocket `baro = 1.7–3.5 m/s`, post-`WALKING_TRANSITION` remount refinement `FP -> JB`, `4 s` corner-bump immunity, `reset()` hygiene, true front pocket + `BIKE_JERSEY_BACK.profile` assertions) and baro-pumping stability check in `ExtendedRtsAltitudeSlopeSmootherTest.kt`.
   - Add `TST-FIL-061.3` synthetic + conditional Pixel 10 (`114905`, `090621`, `202109`, `081402`, `060307`) replay verification in `OfflineTelemetryReplayHarnessTest.kt`.
   - Synchronize `docs/architecture/detailed_design/fusion_ekf.md` (`v1.0.3`) and promote `REQ-FIL-061` / `TST-FIL-061` to `[Verified]` in Stage 5.

## 3. Invariants, Verification Commands & Rollback
- **Invariants**: `0` regression on `BIKE_HANDLEBAR` (`Zum Bäcker #63` `> 95%`, `0%` `JB`), `BIKE_FRONT_POCKET` coasting (`081402` `0%` `JB`, `>= 53%` `FP`), `Norma #10` (`0` `RUN_*` flips, `0%` `HB`), `RUN_*`/`WALKING_TRANSITION` separation, `@JvmOverloads` ABI, and `PhoneCarriageMode` codes `-1..7`; `PhoneCarriageClassifier.kt <= 1,498 / 1,500` LoC; `0` new Detekt/compiler warnings; `0` UI/string/DB changes (`non-UI` ticket).
- **Stage 4/5 Verification Commands** (`--verify-warm`, NEVER `--rerun-tasks`):
  - `python3 tools/parallel_sprint_lock.py --verify-warm --ref feature/ATT-9856 -- ./gradlew -Pkotlin.daemon.jvmargs=-Xmx3072m -Dorg.gradle.jvmargs=-Xmx4096m :app:testDebugUnitTest --rerun --tests "*PhoneCarriageClassifierTest*" --tests "*OfflineTelemetryReplayHarnessTest*" --tests "*SmartphoneImuCadenceEstimatorTest*" --tests "*ExtendedRtsAltitudeSlopeSmootherTest*" --tests "*ErtsPostWorkoutRecomputerTest*" --tests "*AltitudeAndSlopeDevice_ATTFusedTest*" --tests "*SpeedAndLocationDevice_ATTFusedTest*" --tests "*KinematicSportTypeDiscriminatorTest*" --tests "*MultisportTransitionDetectorTest*" --tests "*ArchitectureConformanceContractTest*" --tests "*InterfaceSignatureDriftContractTest*" --tests "*DetailedDesignParityContractTest*"`
  - `python3 tools/auto_gate.py --ticket ATT-9856 --tier tier-a --write-bundle --advance-jira`
- **Rollback**: Single atomic `git revert` on `feature/ATT-9856`; zero DB migration or UI rollback risk.
