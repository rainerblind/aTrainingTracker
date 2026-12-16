# Stage 5 Verification Walkthrough: ATT-10250 — LiveClimbsRepository & WorkoutClimbIngestionCoordinator Hardening

**Ticket**: [ATT-10250](https://atrainingtracker.atlassian.net/browse/ATT-10250) (`3 SP`, `Bug`, `tier-a`, `severity-critical`) | **Parent Epic**: [ATT-2565](https://atrainingtracker.atlassian.net/browse/ATT-2565) | **Target Release**: `V5.0.0`  
**Branch**: `feature/ATT-10250` (based on `sprint/2026-12-16_02_Spät` @ `2b3502c7`) | **Gate 3**: `ATT-10619` (`PASS`)  
**Requirements / Tests**: `REQ-CLM-012` (`.1`–`.6`) `[Verified]` / `TST-CLM-012` (`.1`–`.6`) `[Verified]`  
**Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-10250/manifest.json`](../test_evidence/tickets/ATT-10250/manifest.json)  
**Author**: AI Agent 1 (Lane 3 Author) | **Date**: 2026-12-16

---

## 1. Summary of Verified Changes (`G-11`–`G-12` + All 6 Gate 3 Hardening Notes)
1. **`G-11` DEM FIETS Categorization & Title Parity (`ClimbDetector.kt` `292 / 295` LoC, `WorkoutClimbIngestionCoordinator.kt` `270 / 270` LoC)**:
   - Extracted shared `ClimbDetector.formatClimbName(distanceMeters, avgGradePercent, context)` (`§1.1` DRY) and reused it after DEM calibration so `Climb.name` matches the calibrated DEM average grade.
   - Replaced legacy `ClimbCategory.fromScore(...)` with `ClimbCategory.fromFietsIndex(climb.distanceMeters, demGain, endDem)` (`ClimbDetector.kt:192` parity), replaced all duplicated raw literals with named constants (`INGEST_DEDUP_THRESHOLD_M`, `DEM_TOLERANCE_E5`, `MIN_DEM_GAIN_M`, `MIN_DEM_AVG_GRADE_PCT`, `DEM_GAIN_RATIO`, `DEM_GAIN_OFFSET_M`, `DEM_GAIN_ABS_MARGIN_M`, `PERCENT_SCALE`), and guarded `startDem.isFinite() && endDem.isFinite()`.
2. **`G-11` Memory-Bounded Corrupted-Climb Cleanup & Atomic Batch Delete (`ClimbsDatabaseManager.kt` `937 / 960` LoC, `WorkoutClimbIngestionCoordinator.kt`)**:
   - Added `getWorkoutClimbsMetadata()` (`WHERE route_id IS NULL`, all 12 non-polyline columns, `pathPoints = emptyList()`), single-row `getClimbPathPoints(climbId)` (`O(1)` polyline RAM), and single-transaction chunked `deleteClimbsByIds(ids)` (empty guard, `.distinct()`, `<= 500` args/chunk).
   - Refactored `cleanupCorruptedWorkoutClimbs()` to scan metadata + DEM first (flagging non-finite/non-positive metrics as corrupted), fetch single-row polylines lazily only for surviving rows, delete in one transaction, and guard DB exceptions across both `cleanupCorruptedWorkoutClimbs()` and `deduplicateHistoricalClimbs()` (leaving `prefKey` unset on failure while propagating `CancellationException` and JVM `Error`).
3. **`G-12` Finite Progress, Null-Island Guard, Strict `APPROACHING` State Machine, Concurrency & Monotonic Clock (`LiveClimbsRepository.kt` `575 / 580` LoC)**:
   - Added `isValidLocation()` rejecting Null-Island (`|lat| < 1e-5 && |lng| < 1e-5`), non-finite, and out-of-range coordinates without mutating `_activeLiveClimb`; added `safeProgressFraction()` / `safeNonNegative()` / `safeFinite()` across empty-path, single-point, polyline, and candidate-matching calculations so zero/negative/`NaN` metrics never bypass `.coerceIn(0.0, 1.0)`.
   - Reordered `evaluateClimbProgress()` to evaluate `APPROACHING` strictly before summit completion (`<= 35 m`), preventing direct `APPROACHING -> FINISHED` jumps.
   - Stored immutable `CandidateClimbsSnapshot(routeId, climbs)` atomically under non-reentrant `refreshMutex` alongside serialized `suspend fun applyFormula()` / `refreshClimbs()` (preserving free-ride `allClimbs === allStoredClimbs` sharing); updated `_activeLiveClimb` via atomic `.update` using `@Volatile activeFormula` in `applyFormula()`, `refreshClimbs()`, `setActiveLiveClimb()`, and `mergeHydratedClimb()` so concurrent formula updates & `lastSegmentIndex` are never clobbered.
   - Replaced non-`@Volatile` wall-clock `activeClimbStartTimeMs` with separate nullable `@Volatile` `activeClimbStartElapsedMs: Long?` and `finishedHoldStartElapsedMs: Long?` driven by plain-JVM-safe injectable `elapsedRealtimeMsProvider` (retaining exact 5-arg `@VisibleForTesting` constructor overload); replaced all 4 `catch (_: Throwable)` sites with `catch (e: Exception) { e.rethrowIfCancellation() }`.

---

## 2. Verification Scope & Automated Test Results
- **Test Scope**: Tier-1 incremental targeted unit & contract suite (`9` suites, **90/90 PASS**, `0` failures, `0` errors, `0` skipped, `0` new Kotlin compiler warnings), plus `tools/auto_gate.py --ticket ATT-10250 --tier tier-a --base-ref sprint/2026-12-16_02_Spät --write-bundle`.
- **On-Device Emulator Check**: `N/A` — pure backend/data-layer ticket (`0` UI/Compose/Activity/Fragment/Manifest/resource/Service files modified).

| Suite (`app/src/test/...`) | Result | Verified `@Tst` Coverage |
| :--- | :---: | :--- |
| `climbs/WorkoutClimbIngestionCoordinatorTest` | `4/4 PASS` | `TST-CLM-012.1`, `TST-CLM-012.2` (DEM FIETS+name, drift/miss, metadata+lazy cleanup, single batch delete, cancel/`Error`) |
| `climbs/LiveClimbsRepositoryTest` | `27/27 PASS` | `TST-CLM-012.3`–`.6` (`NaN`/0-dist, Null-Island, `APPROACHING` guard, atomic route snapshot, `refreshMutex` formula sync, nullable monotonic clock, `Error`/cancel) |
| `climbs/LiveClimbsBoundedOverviewTest` | `6/6 PASS` | `TST-CLM-012.5`, `TST-STB-028.3` (in-flight hydration + concurrent `applyFormula` category & `lastSegmentIndex` preservation) |
| `climbs/ClimbDetectorTest` | `9/9 PASS` | `TST-MAP-029`, `TST-CLM-009.1` (`formatClimbName` locale/unit parity) |
| `database/ClimbsDatabaseManagerTest` | `14/14 PASS` | `TST-CLM-012.2` (`getWorkoutClimbsMetadata` 12 cols, `getClimbPathPoints`, chunked single-tx `deleteClimbsByIds`) |
| `ui/aftermath/WorkoutClimbIngestionTest` | `4/4 PASS` | `TST-MAP-066.1`, `TST-CLM-009.2` (post-workout climb ingestion & DEM drift rejection) |
| `ui/aftermath/WorkoutHistoricalClimbBackfillTest` | `6/6 PASS` | `TST-MAP-068.1`, `TST-CLM-012.2` (migrated cleanup mocks verifying metadata+lazy polyline+batch delete) |
| `util/CoroutineSafetyAndCancellationTest` | `4/4 PASS` | `TST-STB-038.4` (`WorkoutRepository` 3-arg coordinator delegation & cancellation propagation) |
| `build/ArchitectureConformanceContractTest` | `16/16 PASS` | `REQ-PRO-129.2` LoC ceilings (`<= 1,500`), zero monolith regressions, repo encapsulation |

---

## 3. Governance & Handoff Status
- `python3 tools/verify_requirement_governance.py --sync-indexes` & `--base-ref sprint/2026-12-16_02_Spät` -> **PASS**.
- `feature/ATT-10250` preserved intact (not merged onto `sprint/2026-12-16_02_Spät`); advanced to `Final Review (Agent)` via `auto_gate.py --advance-jira` for Stage 6 Cold Final Review.
