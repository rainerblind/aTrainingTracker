# Stage 5: Verification Walkthrough - ATT-10154: Fix ui/aftermath/ Main-Thread Blocking, Filter Race, Cancellation & Lifecycle Leaks

**Ticket**: [ATT-10154](https://atrainingtracker.atlassian.net/browse/ATT-10154) | **Gate 3**: [ATT-10164](https://atrainingtracker.atlassian.net/browse/ATT-10164) (`GATE_PASSED`) | **Epic**: [ATT-235](https://atrainingtracker.atlassian.net/browse/ATT-235)  
**Target Release**: `V5.0.0` | **Sprint**: `2026-12-06_01_Früh` | **Branch**: `feature/ATT-10154`  
**Requirements / Tests**: `REQ-STB-038` (`.1`–`.5`) $\leftrightarrow$ `TST-STB-038` (`.1`–`.5`) `[Verified]` | **Date**: 2026-12-06

---

## 1. Summary of Implemented Changes
Resolved all KW49 dual-vendor code-review findings (*G-03* & *G-04*, `ATT-10090`) plus all 5 Gate 3 Rev 2 hardening items across `ui/aftermath/`:
1. **Shared Cancellation Helper (`REQ-STB-038.4`)**: Created [`CoroutineSafety.kt`](../../../app/src/main/java/com/atrainingtracker/trainingtracker/util/CoroutineSafety.kt) (`43/60` LoC) providing `Throwable.rethrowIfCancellation()` and `runCatchingCancellable()`.
2. **`EditWorkoutViewModel.kt` (`REQ-STB-038.1`, `1,058/1,080` LoC)**: Injected `@JvmOverloads ioDispatcher = Dispatchers.IO`; coordinated initial equipment/sport snapshot hydration via `CompletableDeferred` (`ensureSnapshotsLoaded()`) awaited before equipment validation in `loadWorkoutData()` / unhydrated `updateEquipmentName()`; backed cached sport lookup with Compose `mutableStateOf` (written on Main post-IO); converted `fetchClusterSuggestions` to `private suspend fun` inside `.collectLatest` on `ioDispatcher`; offloaded all DB/polyline/cluster calls off Main while keeping hydrated `showAllBikes`/`showAllShoes` synchronous; subscribed to `EquipmentRepository.equipmentLinksChanged`.
3. **`WorkoutSummariesViewModel.kt` (`REQ-STB-038.2`, `379/395` LoC)**: Injected `@JvmOverloads defaultDispatcher = Dispatchers.Default`; added `.flowOn(defaultDispatcher)` on `workouts` and `getFilteredWorkouts`; serialized local filter persistence inside `Mutex` via `suspend prefManager.setWorkoutFilterCriteria(...)` + bounded `ArrayDeque` self-echo suppression preserving external clears; added `rethrowIfCancellation()` in `saveAsRoute()`.
4. **`SwimWorkoutAdjustCard.kt` (`REQ-STB-038.3`, `302/305` LoC)**: Confined strictly to `:58` & `:90-115` (zero overlap with concurrent `ATT-10156` `:217-277`) — rolls back `selectedPoolLength`/`selectedLengths` on `false`, non-cancellation exceptions, and `CancellationException` (prior to rethrow), resetting `isRecalculating = false` in `finally`.
5. **`WorkoutRepository.kt` (`5,038/5,115` LoC, ceiling `5,117`), `WorkoutClimbIngestionCoordinator.kt` (`218/240` LoC) & `TrackOnMapScreen.kt` (`1,435/1,445` LoC) (`REQ-STB-038.4`)**: Delegated climb cleanup/dedup bodies to `WorkoutClimbIngestionCoordinator` and extracted `defaultPrefs()` (-63 LoC net); applied `rethrowIfCancellation()`/`runCatchingCancellable` across all 21 `suspend` + 4 `launch` + `runCatching` catches and `TrackOnMapScreen` (`:394`, `:801`, `:830`); injected `ioDispatcher`/`defaultDispatcher`; isolated `init` receiver registration and added `unregisterReceivers()` called by `resetForTesting()`. Updated [`workout_repository.md`](../../architecture/detailed_design/workout_repository.md) (`v1.0.18`).
6. **`PeriodsRepository.kt` (`640/660` LoC) & `PeriodsViewModel.kt` (`429/445` LoC) (`REQ-STB-038.5`)**: Switched `groupedPeriods` and `filteredGroupedPeriods` (with `.flowOn(defaultDispatcher)`) to `SharingStarted.WhileSubscribed(5_000L)`; added `rethrowIfCancellation()` across all 7 `PeriodsRepository` catches.

## 2. Tier-1 Targeted Verification Evidence
* **Verification Scope**: Tier-1 Targeted Verification (28 targeted unit, Compose UI & architecture contract suites + `:app:detekt` + live `emulator-5554` Aftermath/Periods smoke + `auto_gate.py` bundle at [`docs/engineering/test_evidence/tickets/ATT-10154/`](../test_evidence/tickets/ATT-10154/)); full regression runs at Sprint Integration Gate.
* **Targeted Unit & Compose Suites (`--rerun`, 0 failures, 0 skipped)**:
  * `TST-STB-038.1`: `EditWorkoutThreadingAndCacheTest` (`@Tst("TST-STB-038.1")`), `EditWorkoutViewModelTest`, `EditWorkoutEquipmentTest`, `EditWorkoutClusteringTest`, `EditWorkoutViewModelRetiredEquipmentTest`, `EditWorkoutRaceResultViewModelTest`.
  * `TST-STB-038.2`: `WorkoutSummariesViewModelFilterTest` (`@Tst("TST-STB-038.2")`).
  * `TST-STB-038.3`: `SwimWorkoutAdjustCardRollbackUiTest` (`@Tst("TST-STB-038.3")`, real Robolectric `createComposeRule()`).
  * `TST-STB-038.4`: `CoroutineSafetyAndCancellationTest` (`@Tst("TST-STB-038.4")`), `WorkoutRepositoryConcurrencyTest`, `ArchitectureConformanceContractTest` (`14/14`), `DetailedDesignParityContractTest` (`3/3`).
  * `TST-STB-038.5`: `PeriodsRepositorySyncTest` (`@Tst("TST-STB-038.5")`), `PeriodsViewModelTest` (`@Tst("TST-STB-038.5")`), `PeriodReactiveProjectionTest`, `TcxImportPeriodAndClusterIntegrationTest`.
  * Total targeted verification run: **28 suites / 173 tests PASS** (`0` fail, `0` error, `0` skip); **0** new Kotlin compiler warnings on modified/new code.
* **Static Analysis & Governance**: `:app:detekt` (`0` unbaselined weighted issues), `verify_requirement_governance.py` (`exit 0`), `shard_living_docs.py --check-size --strict` (`exit 0`), `0` UI string changes.

## 3. On-Device Emulator Smoke & Visual Inspection (`Rule 8.5`)
* Deployed `com.atrainingtracker.debug` onto `emulator-5554` (`Pixel_8_Android_15`, cold launch `Status: ok`, `7,437 ms`, `adb logcat -b crash -d` clean — `0` crashes/ANRs).
* Verified live **Workouts** (`WorkoutSummariesViewModel` `.flowOn(defaultDispatcher)`) and **Periods** (`PeriodsRepository` + `PeriodsViewModel` `WhileSubscribed(5_000L)` instant `2026-W49` projection on enabling `Other` filter) via visual `read_file` inspection:
  * [Aftermath Workouts Smoke](img/ATT-10154_aftermath_smoke.png)
  * [Aftermath Periods Smoke](img/ATT-10154_periods_smoke.png)
