# Stage 2: Requirement & Test Specification - ATT-10154: ui/aftermath/ Main-Thread Offloading, Filter Race, Cancellation & Lifecycle Hardening (Rev 2)

**Ticket**: [ATT-10154](https://atrainingtracker.atlassian.net/browse/ATT-10154) | **Parent Epic**: [ATT-235](https://atrainingtracker.atlassian.net/browse/ATT-235) (*Crash-Free Resilience*)  
**Target Release**: `V5.0.0` | **Active Sprint**: `2026-12-06_01_Früh` | **Branch**: `feature/ATT-10154`  
**Requirement Mapping**: `REQ-STB-038` | **Test Spec ID**: `TST-STB-038` | **Author**: AI Agent 1 | **Date**: 2026-12-06

---

## 1. Requirement Specification (`REQ-STB-038`)

### 1.1 Attributes
- **Priority**: Critical | **Type**: Non-Functional | **Verification Method**: Unit / Integration / Review
- **System Requirement(s)**: Derived (SW-only) — Hardens `ui/aftermath/` responsiveness, structured coroutine cancellation, and receiver/scope lifecycle safety.
- **Localization Parity**: N/A - 0 UI string changes (no `values*/strings*.xml` modifications).

### 1.2 Functional & Architectural Requirements
1. **`REQ-STB-038.1` (`EditWorkoutViewModel.kt` Off-Main-Thread Queries, Coordinated Snapshots & Cancellable Spatial Scoring)**: `EditWorkoutViewModel` SHALL NOT execute synchronous SQLite queries (`equipmentRepository.equipmentList`, `sportTypesRepository.*`, `discoveryManager.*`), polyline decoding (`decodePolylineOrNull`), or `WorkoutClusterEngine.getClusterScores(...)` on `Dispatchers.Main`. It MUST inject `@JvmOverloads` `ioDispatcher = Dispatchers.IO`, coordinate initial equipment/sport snapshot hydration via `CompletableDeferred` (`ensureSnapshotsLoaded()`) awaited before equipment validation in `loadWorkoutData()` / unhydrated `updateEquipmentName()`, expose Compose-observable `mutableStateOf` sport lookup state for `getSportName`/`getBSportType`, keep `showAllBikes`/`showAllShoes` synchronous once hydrated, and execute `private suspend fun fetchClusterSuggestions` directly inside `.collectLatest` on `ioDispatcher`.
2. **`REQ-STB-038.2` (`WorkoutSummariesViewModel.kt` Off-Main-Thread Filter/Sort, Race-Free DataStore Sync & Cancellation)**: `WorkoutSummariesViewModel` MUST apply `.flowOn(defaultDispatcher)` (`@JvmOverloads` defaulting to `Dispatchers.Default`) to `workouts` and `getFilteredWorkouts(...)`, MUST rethrow `CancellationException` in `saveAsRoute()`, and SHALL serialize local filter persistence via `suspend prefManager.setWorkoutFilterCriteria(...)` (including empty criteria) with a bounded unacknowledged-write `ArrayDeque` so delayed/stale self-echoes never clobber newer user edits while external clears (`MainActivityWithNavigation:860`, `ATrainingTrackerApp:279`) still propagate when idle.
3. **`REQ-STB-038.3` (`SwimWorkoutAdjustCard.kt` Optimistic Rollback & Cancellation Safety)**: `SwimWorkoutAdjustCard.triggerRecalculate()` (`:84-101` only) SHALL capture prior `selectedPoolLength`/`selectedLengths` before optimistic update, revert both states on `onAdjust(...) == false`, non-cancellation exception, AND inside `catch (ce: CancellationException)` before rethrowing `ce`, and reset `isRecalculating = false` in `finally`.
4. **`REQ-STB-038.4` (`WorkoutRepository.kt`, `WorkoutClimbIngestionCoordinator.kt` & `TrackOnMapScreen.kt` Cancellation Safety, Receiver Teardown & Injectable Dispatchers)**: Shared `util/CoroutineSafety.kt` (`runCatchingCancellable`, `Throwable.rethrowIfCancellation`) MUST be used so all 21 `suspend` + 4 `launch` catch sites and `runCatching` blocks in `WorkoutRepository.kt` and `TrackOnMapScreen.kt` (`:394`, `:801`, `:830`) rethrow `CancellationException`. `WorkoutRepository` SHALL isolate `init` receiver registration, expose `unregisterReceivers()` invoked by `resetForTesting()`, delegate `:3298-3405` climb maintenance bodies to `WorkoutClimbIngestionCoordinator` (keeping `WorkoutRepository.kt <= 5,115` LoC & Detekt-clean), and inject `ioDispatcher`/`defaultDispatcher`.
5. **`REQ-STB-038.5` (`PeriodsRepository.kt` & `PeriodsViewModel.kt` Demand-Driven Sharing & Cancellation Safety)**: Both `PeriodsRepository.groupedPeriods` and `PeriodsViewModel.filteredGroupedPeriods` (with `.flowOn(defaultDispatcher)`) SHALL use `SharingStarted.WhileSubscribed(5_000L)` (zero recomputations when Periods is unsubscribed/closed) and all 7 `catch` blocks in `PeriodsRepository.kt` SHALL rethrow `CancellationException`.

### 1.3 Acceptance Criteria (Given-When-Then)
* *Given* `EditWorkoutViewModel` loads a workout with valid equipment before or after snapshot hydration, edits sport/equipment, or debounces cluster suggestions, *When* lookups run, *Then* zero DB/scoring calls execute on Main, valid equipment is never wiped, Compose sport resolvers update reactively, and superseded cluster scoring cancels via `collectLatest`.
* *Given* `WorkoutSummariesViewModel` persists sequential edits A $\to$ B while DataStore emits stale echo A, *When* emissions arrive, *Then* filter/sort runs on `defaultDispatcher`, stale echo A is dropped, external clears apply when idle, and `saveAsRoute` propagates `CancellationException`.
* *Given* `SwimWorkoutAdjustCard` triggers `onAdjust` returning `false`, throwing, or cancelling, *When* it exits, *Then* `selectedPoolLength`/`selectedLengths` revert to prior values, `CancellationException` propagates, and `isRecalculating == false`.
* *Given* cancellation in `WorkoutRepository` (21 `suspend` + 4 `launch` sites + `runCatching`), `TrackOnMapScreen`, or `PeriodsRepository`, *When* `CancellationException` is thrown, *Then* it propagates unswallowed; `WorkoutRepository.resetForTesting()` cleanly unregisters both receivers.
* *Given* `PeriodsRepository.groupedPeriods` and `PeriodsViewModel.filteredGroupedPeriods` have zero subscribers (including after closing `PeriodsScreen`), *When* `allWorkouts` emits, *Then* `buildGroupedPeriods` executes 0 times; subscribing immediately projects all 4 granularities.

### 1.4 System Invariants
* `WorkoutRepository.kt <= 5,117` LoC (budget `<= 5,115`, Detekt `MaxLineLength <= 120`); non-monolith files `<= 1,500` LoC; `@JvmOverloads` framework compatibility; `SwimWorkoutAdjustCard.kt` edits confined to `:84-101`; `0` UI string changes.

---

## 2. Test Specification (`TST-STB-038`)

| Test ID | Target Suite & `@Tst` Method Coverage | Verified Requirement |
| :--- | :--- | :--- |
| `TST-STB-038.1` | `EditWorkoutThreadingAndCacheTest.kt` (`@Tst("TST-STB-038.1")`) + `EditWorkout*Test.kt`: verify zero Main-thread DB/spatial calls, `ensureSnapshotsLoaded()` preserves valid equipment under delayed IO hydration, `mutableStateOf` sport resolver updates, `collectLatest` cancels superseded scoring, hydrated `showAllBikes`/`showAllShoes` stay synchronous, and equipment snapshots refresh. | `REQ-STB-038.1` |
| `TST-STB-038.2` | `WorkoutSummariesViewModelFilterTest.kt` (`@Tst("TST-STB-038.2")`, injecting `defaultDispatcher = testDispatcher`): verify `workouts` filter/sort runs on `defaultDispatcher`, stale DataStore self-echoes (A after B) and delayed initial restores never clobber user edits, empty clear uses `setWorkoutFilterCriteria`, external clears propagate when idle, and `saveAsRoute()` rethrows `CancellationException`. | `REQ-STB-038.2` |
| `TST-STB-038.3` | `SwimWorkoutAdjustCardRollbackUiTest.kt` (`@Tst("TST-STB-038.3")`, Robolectric `createComposeRule()`): verify rollback on `onAdjust == false`, non-cancellation exception, and `CancellationException` (with rethrow), spinner reset, and persistence on `true`. | `REQ-STB-038.3` |
| `TST-STB-038.4` | `CoroutineSafetyAndCancellationTest.kt` & `WorkoutRepositoryConcurrencyTest.kt` (`@Tst("TST-STB-038.4")`): verify cancellation propagation across `WorkoutRepository` (`suspend` + `launch` + `runCatching`) and `TrackOnMapScreen` (`:394`, `:801`, `:830`), `resetForTesting()` receiver unregistration + `init` partial-failure safety, `WorkoutClimbIngestionCoordinator` delegation, and `ArchitectureConformanceContractTest` + `DetailedDesignParityContractTest` + `:app:detekt`. | `REQ-STB-038.4` |
| `TST-STB-038.5` | `PeriodsRepositorySyncTest.kt`, `PeriodReactiveProjectionTest.kt`, `TcxImportPeriodAndClusterIntegrationTest.kt`, `PeriodsViewModelTest.kt` (`@Tst("TST-STB-038.5")`): verify 0 `buildGroupedPeriods` invocations while `groupedPeriods` and `filteredGroupedPeriods` are unsubscribed (and after unsubscribing past timeout), immediate 4-granularity projection upon subscription, and `CancellationException` propagation. | `REQ-STB-038.5` |
