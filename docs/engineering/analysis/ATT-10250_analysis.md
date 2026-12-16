# Stage 1: Problem Domain & Gap Analysis — ATT-10250: LiveClimbsRepository & WorkoutClimbIngestionCoordinator Hardening

**Ticket**: `ATT-10250` (`3 SP`, `Bug`, `tier-a`, `severity-critical`) | **Epic**: `ATT-2565` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-16_02_Spät` | **Branch**: `feature/ATT-10250` (from `2b3502c7`) | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-16

---

## 1. Domain Problem & Root Cause Analysis
KW50 Dual-Vendor Code Review of `segments & climbs` (`ATT-10184`) identified two critical defect clusters (`G-11`..`G-12`) across climb ingestion and live climb tracking:
1. **`G-11` `WorkoutClimbIngestionCoordinator` Wrong DEM Formula, Stale `Climb.name`, OOM Cleanup & Magic Literals (`WorkoutClimbIngestionCoordinator.kt:43-55, 79, 100-127, 134-163, 199-219`)**:
   - After DEM ground-truth calibration (`:106-120`), `validateClimbsAgainstDem()` assigns `category = ClimbCategory.fromScore(climb.distanceMeters * demAvgGrade)` (`:118`, legacy `Strava/Garmin` instead of default `FIETS` via `ClimbCategory.fromFietsIndex(climb.distanceMeters, demGain, endDem)` used in `ClimbDetector.kt:192`) and leaves `climb.name` with the pre-DEM barometric average grade.
   - `cleanupCorruptedWorkoutClimbs()` (`:148-153`) loads all stored climbs with full 1-Hz `pathPoints` via `climbsDb.getAllClimbs()` (reintroducing the OOM vector fixed in `ATT-9018`/`ATT-9827`), deletes rows in `N` separate `climbsDb.deleteClimb(climb.id)` transactions, lacks DB error handling around `climbsDb`/`elevationCache`, and leaves constants `:48-55` duplicated as raw literals in `:79, :104-111`.
2. **`G-12` `LiveClimbsRepository` Zero-Distance `NaN` Bypass, `APPROACHING -> FINISHED` Jump, StateFlow/Route-Index Races & Wall-Clock Hold (`LiveClimbsRepository.kt:54, 68, 106, 116-135, 153, 157-176, 208, 225-250, 270-354, 356-453`)**:
   - **Zero-distance `NaN` bypass (`:402, :443`)**: `evaluateClimbProgress()` divides by `climb.distanceMeters` without guarding `> 0.0 && isFinite()`, producing `NaN` that bypasses Kotlin `.coerceIn(0.0, 1.0)` and poisons `currentProgressFraction` and `remainingElevationGain`.
   - **Premature `APPROACHING -> FINISHED` jump (`:367` vs `:384`)**: `distToSummit <= 35m` is checked *before* `current.status == LiveClimbStatus.APPROACHING`, letting loop or short approaches near a summit jump directly `APPROACHING -> FINISHED` without ever crossing the start gate into `ON_CLIMB`.
   - **StateFlow, hydration & route-index races (`:116-135, :157-176, :225-250, :271, :309`)**: `applyFormula()` mutates `_allStoredClimbs`/`_allClimbs`/`_activeLiveClimb` without `refreshMutex` or `.update`, racing with `refreshClimbs()`; `setActiveLiveClimb()` (`:165-169`) reverts concurrent `applyFormula()` category changes and clobbers `lastSegmentIndex` on races with hydration; `updateTracking()` reads `_allClimbs.value` (`:271`) and `routesRepository.activeNavigatedRouteId.value` (`:309`) separately, risking stale `"Climb X of N"` route indices during route transitions.
   - **Wall-clock hold, `Throwable` catches & Null-Island (`:54, :68, :106, :153, :208, :270, :291, :347, :369, :386`)**: Non-`@Volatile` wall-clock `activeClimbStartTimeMs` is overloaded for climb start and the `5 s` `FINISHED` hold; four blocks catch `Throwable` (swallowing JVM `Error`); `updateTracking()` omits Null-Island `(0.0, 0.0)` and `.isFinite()` guards (`docs/coding_standards.md` §5.9).

---

## 2. Independent Peer Review & Verification (4-Augen-Prinzip — Rules 69 & 70)
Forensically verified live `sprint/2026-12-16_02_Spät` (`2b3502c7`) across `WorkoutClimbIngestionCoordinator.kt` (`220` LoC), `LiveClimbsRepository.kt` (`483` LoC), `ClimbsDatabaseManager.kt` (`874` LoC), `ClimbDetector.kt` (`279` LoC), `Climb.kt` (`259` LoC), and `WorkoutRepository.kt` (`5,026` LoC):
1. **Sister Defects Found**: (a) `deduplicateHistoricalClimbs()` (`WorkoutClimbIngestionCoordinator.kt:209-210`) also calls `climbsDb.deduplicateExistingClimbs()` outside `try/catch` (DB error crashes coroutine instead of safely skipping preference mark); (b) `maybeHydrateActiveClimb()` (`LiveClimbsRepository.kt:192-201`) resolves category via `getFullClimbById()` before DB I/O returns, allowing a concurrent `applyFormula()` during SQLite I/O to be overwritten by `mergeHydratedClimb()`; (c) `WorkoutClimbIngestionCoordinator.kt:139, 204` use `runCatchingCancellable` (which catches `Throwable` / `Error`).
2. **Test & Plain-JVM Constraints (`§5.5`, `§5.9`)**: `LiveClimbsRepositoryTest.kt` is a plain-JVM suite (`Build.VERSION.SDK_INT == 0`, no Robolectric), so the default monotonic clock provider MUST fall back to `System.nanoTime() / 1_000_000L` when `SDK_INT == 0` instead of calling unmocked `SystemClock.elapsedRealtime()`. Both `LiveClimbsRepositoryTest.kt:125` and `LiveClimbsBoundedOverviewTest.kt:238` reflect on the 5-arg constructor, and `CoroutineSafetyAndCancellationTest.kt:161` stubs the 3-arg `cleanupCorruptedWorkoutClimbs` / `deduplicateHistoricalClimbs` signatures — preserving those arities avoids brittle test breakage.
3. **LoC Headroom Verified (`REQ-PRO-129.2`)**: All four target production files are well below the `1,500` LoC cap (`220`, `279`, `483`, `874` LoC); `WorkoutRepository.kt` requires `0` edits.

---

## 3. Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Net-new `REQ-CLM-012` hardening invariants across `REQ-CLM-008` (`ATT-7131`), `REQ-CLM-009` (`ATT-7133`/`ATT-7135`), `REQ-CLM-010` (`ATT-7134`), `REQ-CLM-011` (`ATT-7136`), `REQ-MAP-027`, `REQ-STB-021` (`ATT-9018`), `REQ-STB-028.3` (`ATT-9827`), and `REQ-STB-038.4` (`ATT-10154`).
2. **Historical Origin & Commit Trace**: `07744f1a` (`ATT-9018` lazy metadata dedup & `WorkoutClimbIngestionCoordinator`), `d940faed` (`ATT-9827` bounded 24-pt overview & active hydration), `e7ece674` (`ATT-10154` cleanup/dedup extraction from `WorkoutRepository`).
3. **Root Reason for Existing Formulation**: Incremental climb ingestion and live-tracking fixes kept legacy `fromScore`, eager `getAllClimbs()` cleanup, `System.currentTimeMillis()`, and `Throwable` catches for JVM test compatibility while introducing `FIETS`, 24-pt overview downsampling, and `CoroutineSafety`.
4. **Preservation of Core Invariants**: Retains free-ride `allClimbs === allStoredClimbs` reference sharing (`TST-STB-021.2`), `getAllClimbsOverview()` 24-pt cap & lazy 1-Hz active hydration (`TST-STB-028.3`), `50 m` ingest / `100 m` cleanup dedup thresholds, 1-Hz vertical discontinuity detection accuracy, `Climbs.db` schema v1 (zero DB migration), and `0` string/UI changes.

---

## 4. Scope Bounding & Complexity Assessment (`ATT-1250`, `REQ-PRO-029`)
* **In Scope (`3 SP`, `tier-a`, no split)**: Remediate `G-11` and `G-12` (including verified sister sites) across `WorkoutClimbIngestionCoordinator.kt`, `ClimbsDatabaseManager.kt`, `ClimbDetector.kt`, and `LiveClimbsRepository.kt`, plus comprehensive direct unit tests.
* **Out of Scope**: `G-13`..`G-16` (`ATT-10251`: `ClimbDetector` `NaN`/sub-climb trimming, `ClimbCategory.calculateFietsIndex` negative gain, `ClimbDeduplicator` antimeridian, `SegmentHelper`, Detekt baseline burn-down), `LiveClimbSheet` UI (`ATT-10275`), SQLite schema changes, or string changes.

---

## Change-Request Impact Analysis
* **Affected Requirements**: Reserves net-new `REQ-CLM-012` (`.1`–`.6`) & `TST-CLM-012` (`.1`–`.6`) in `docs/requirements/req_maps_navigation.md` (`1,433` LoC) & `docs/tests/tst_maps_navigation.md` (`1,719` LoC) — zero edits to `STB`/`EXP` shards. **SYS.2/SYS.3 Impact (`REQ-PRO-131.4`)**: Zero new sensors, permissions, or external APIs; traces to existing `SYSREQ-TRK-008` and `SYSREQ-DEX-008` in `docs/system/sysreq_live_tracking.md`, `docs/system/sysreq_data_exchange.md`, and `docs/system/system_software_traceability.md`.
* **Affected Architecture Elements**: `WorkoutClimbIngestionCoordinator.kt`, `LiveClimbsRepository.kt`, `ClimbsDatabaseManager.kt`, `ClimbDetector.kt` (shared `formatClimbName`). Zero core `docs/architecture/detailed_design/` monoliths modified (`WorkoutRepository.kt` untouched).
* **Verification Impact & Test Surface**: New direct suite `WorkoutClimbIngestionCoordinatorTest.kt` plus regression tests in `LiveClimbsRepositoryTest.kt`, `LiveClimbsBoundedOverviewTest.kt`, `ClimbsDatabaseManagerTest.kt`, `WorkoutClimbIngestionTest.kt`, `WorkoutHistoricalClimbBackfillTest.kt`, `CoroutineSafetyAndCancellationTest.kt`, and `ArchitectureConformanceContractTest.kt`.
* **Risk Assessment & Invariants**: **HIGH (`tier-a`)** — touches concurrent `StateFlow`/hydration/mutex synchronization, live state-machine transitions, and SQLite bulk deletion. Mitigated by strict `Rule 4.1` Code Lock until Gate 3 `PASS`, non-reentrant `refreshMutex` + atomic `.update` CAS, single-transaction chunked deletion, and full `@Tst` regression coverage.
