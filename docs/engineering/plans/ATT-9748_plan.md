# Stage 3: Implementation Plan - ATT-9748: Sport-Aware Legacy Carriage Fallback in `ErtsPostWorkoutRecomputer`

**Ticket**: [ATT-9748](https://rainerblind.atlassian.net/browse/ATT-9748) | **Parent Epic**: [ATT-166](https://rainerblind.atlassian.net/browse/ATT-166) (*Sensor Filtering & Fusion*) | **Target Release**: `V5.0.0` | **Active Sprint**: `2026-11-26_03_Nacht`  
**Requirements & Tests**: `REQ-FIL-055` (`.1`–`.3`) $\leftrightarrow$ `TST-FIL-055` (`.1`–`.3`) | **Branch**: `feature/ATT-9748` | **UI Consistency**: `No UI changes.`

---

## 1. Architecture, Signatures & Non-Negotiable Invariants
All production edits are strictly confined to `app/src/main/java/com/atrainingtracker/trainingtracker/database/ErtsPostWorkoutRecomputer.kt` (`1,252 -> ~1,335 / 1,500` LoC; `+~83` LoC, `>= 160` LoC headroom below the `1,500` LoC ceiling):

1. **Workout `BSportType` Resolution (`resolveWorkoutBSportType`)**:
   - Add `private const val MAX_CARRIAGE_BORROW_WINDOW_MS = 60_000L` and `internal fun parseBSportType(raw: String?): BSportType?` (trimmed uppercase `BSportType.valueOf`, returning `null` on blank/invalid).
   - Add `internal fun resolveWorkoutBSportType(context: Context, summariesDbManager: WorkoutSummariesDatabaseManager, workoutId: Long): BSportType`:
     - Read `summariesDbManager.getString(workoutId, WorkoutSummaries.B_SPORT)` -> `parsed`. If `parsed == BSportType.RUN || parsed == BSportType.BIKE`, return `parsed`.
     - Else read `summariesDbManager.getLong(workoutId, WorkoutSummaries.SPORT_ID)`: if `sportId != null && sportId > 0L`, query `runCatching { SportTypeDatabaseManager.getInstance(context).getBSportType(sportId) }.getOrNull()`. If `RUN` or `BIKE`, return it.
     - Else return `parsed ?: BSportType.UNKNOWN` (handles `OTHER`, `SWIM`, `CONFLICT`, empty, `null`, invalid strings, and absent `SportTypes.db` safely).
   - In `recomputeWorkout()` (`:150–171`), compute `val sportType = resolveWorkoutBSportType(context, summariesDbManager, workoutId)` and pass it into `readWorkoutSamples(samplesDb, tableName, sportType)`.
2. **Signature-Compatible Propagation**:
   - `private fun readWorkoutSamples(db: SQLiteDatabase, tableName: String, sportType: BSportType = BSportType.UNKNOWN): List<RawSampleRow>` -> forwards `sportType` to `resolveCarriageModesAndFilterBaro(result, sportType)`.
   - `internal fun resolveCarriageModesAndFilterBaro(rows: List<RawSampleRow>, sportType: BSportType = BSportType.UNKNOWN): List<RawSampleRow>` -> computes `val hasPersistedModes = rows.any { it.recordedCarriageMode != null && it.recordedCarriageMode != PhoneCarriageMode.UNKNOWN }` once and passes `(rows, i, sportType, hasPersistedModes)` to `inferLegacyCarriageModeAt(...)`.
   - `internal fun inferLegacyCarriageModeAt(rows: List<RawSampleRow>, idx: Int, sportType: BSportType = BSportType.UNKNOWN, hasPersistedModes: Boolean = true): PhoneCarriageMode` (default args preserve 100% source compatibility with existing callers/tests).
3. **Pause-Bounded Persisted-Mode Borrowing (`findNearestPersistedCarriageMode`)**:
   - `private fun isBorrowableCarriageMode(mode: PhoneCarriageMode, sportType: BSportType): Boolean`:
     - `BSportType.RUN` -> `mode.isRunningMode() || mode == PhoneCarriageMode.WALKING_TRANSITION`
     - `BSportType.BIKE` -> `mode.isCyclingMode()`
     - `BSportType.UNKNOWN`, `BSportType.CONFLICT` -> `mode.isRunningMode() || mode.isCyclingMode()`
   - `private fun findNearestPersistedCarriageMode(rows: List<RawSampleRow>, idx: Int, sportType: BSportType): PhoneCarriageMode?`:
     - Scans backward (`j = idx - 1 downTo 0`, stopping BEFORE crossing `isPauseBoundary(rows, j + 1)` or `rowTs - rows[j].timestampMs > MAX_CARRIAGE_BORROW_WINDOW_MS`) and forward (`j = idx + 1 until rows.size`, stopping BEFORE crossing `isPauseBoundary(rows, j)` or `rows[j].timestampMs - rowTs > MAX_CARRIAGE_BORROW_WINDOW_MS`) inspecting strictly `rows[j].recordedCarriageMode?.takeIf { it != PhoneCarriageMode.UNKNOWN && isBorrowableCarriageMode(it, sportType) }`.
     - Selects strictly closer timestamp distance (`|dt|`); on equal `dt`, prefers `isRunningMode()` over `WALKING_TRANSITION` for `BSportType.RUN`, otherwise prefers backward for continuity.
4. **Sport-Aware Fallback Decision Order in `inferLegacyCarriageModeAt`**:
   - Guard `if (idx !in rows.indices) return PhoneCarriageMode.UNKNOWN`.
   - Preserve exact `STATIONARY` (`speed != null && speed <= 0.05 && (wheel == null || wheel <= 0.05)`) and `WALKING_TRANSITION` (`wheel == null && speed != null && speed in 0.35..2.05 && yaw/baro bounds`) branches unchanged.
   - **`if (sportType == BSportType.RUN)`**:
     - If `speed != null && speed > 2.05`: return `(if (hasPersistedModes) findNearestPersistedCarriageMode(rows, idx, sportType) else null) ?: PhoneCarriageMode.RUN_WAIST_HIP`.
     - Else return `PhoneCarriageMode.UNKNOWN`. (Cycling branch is completely unreachable -> **0% `BIKE_*` guarantee**.)
   - **`else` (`BSportType.BIKE`, `UNKNOWN`, `CONFLICT`)**:
     - If `isMovingCycling`: first try `if (hasPersistedModes) findNearestPersistedCarriageMode(rows, idx, sportType) else null`; if non-null return it; else execute the exact existing `BIKE_FRONT_POCKET` / `BIKE_JERSEY_BACK` / `BIKE_HANDLEBAR` / `UNKNOWN` thresholds unchanged.
5. **Protected Boundaries & Code Lock (`Rule 4.1`)**: Zero edits to `WorkoutSummariesDatabaseManager.java`, `SportTypeDatabaseManager.java`, `PhoneCarriageClassifier.kt`, `ExtendedRts*.kt`, `TrackerService.java`, `WorkoutRepository.kt`, `docs/architecture.md`, `docs/architecture/detailed_design/`, or `res/values*/strings*.xml`. Zero edits under `app/src/` until `python3 tools/jira_util.py check-gate <IMPL_PLAN_SUBTASK_KEY>` exits `0`.

---

## 2. Atomic Stage 4 Implementation Sequence
| Step | Target File(s) | Exact Atomic Changes | Verifies |
| :---: | :--- | :--- | :--- |
| **1** | `ErtsPostWorkoutRecomputer.kt` (`1,252 -> ~1,335/1,500`) | Import `BSportType` & `SportTypeDatabaseManager`; add `MAX_CARRIAGE_BORROW_WINDOW_MS`, `parseBSportType()`, `resolveWorkoutBSportType()`, `isBorrowableCarriageMode()`, `findNearestPersistedCarriageMode()`; wire `sportType` from `recomputeWorkout()` -> `readWorkoutSamples()` -> `resolveCarriageModesAndFilterBaro()` -> `inferLegacyCarriageModeAt()`. | `REQ-FIL-055.1`–`.3` |
| **2** | `ErtsPostWorkoutRecomputerTest.kt` | Add `TST-FIL-055.1` (`B_SPORT`/`SPORT_ID`/`OTHER`/`SWIM`/`CONFLICT`/`null`/empty resolution), `TST-FIL-055.2` (Pixel 10 `2026-11-26_162202` `3.74 m/s` startup spike replay with `RUN_WAIST_HIP`/`RUN_BICEP_ARM`/`RUN_HANDHELD`/`WALKING_TRANSITION` borrow, legacy `RUN` fallback + rogue wheel guard, mid-workout gap + pause-boundary isolation + `> 60 s` cutoff, `UNKNOWN` with persisted `RUN_*` borrow, `NaN`/empty/OOB guards), and `TST-FIL-055.3` (legacy `BIKE`/`UNKNOWN` parity + raw column immutability). | `TST-FIL-055.1`–`.3` |
| **3** | Verification & Living Docs | Run Tier-1 targeted tests (`--rerun`) & `tools/auto_gate.py --ticket ATT-9748 --tier tier-a --write-bundle`, confirm `ErtsPostWorkoutRecomputer.kt <= 1,500` LoC and `0` new warnings, promote `REQ-FIL-055`/`TST-FIL-055` to `[Verified]`, author `ATT-9748_walkthrough.md`, and run `verify_requirement_governance.py`. | `REQ-FIL-055`, `TST-FIL-055` |

---

## 3. Verification Command & Rollback Plan
- **Tier-1 Verification**: `./gradlew :app:testDebugUnitTest --rerun --tests "com.atrainingtracker.trainingtracker.database.ErtsPostWorkoutRecomputerTest" --tests "com.atrainingtracker.trainingtracker.tracker.TrackerServiceErtsFinalizationTest" --tests "com.atrainingtracker.trainingtracker.build.ArchitectureConformanceContractTest" --tests "com.atrainingtracker.trainingtracker.build.InterfaceSignatureDriftContractTest"`
- **Rollback**: Isolated on `feature/ATT-9748`; single-branch revert restores `sprint/2026-11-26_03_Nacht` cleanly with zero DB schema or resource impact.
