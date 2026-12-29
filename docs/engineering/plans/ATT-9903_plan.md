# Stage 3: Implementation Plan - ATT-9903: Async Storage Pre-Warm & Reactive Google Maps Readiness Gate Against ContextImpl.mSync ANR (Rev 2)

**Ticket**: [ATT-9903](https://atrainingtracker.atlassian.net/browse/ATT-9903) | **Parent Epic**: [ATT-235](https://atrainingtracker.atlassian.net/browse/ATT-235) | **Target Release**: `V5.0.0` | **Active Sprint**: `2026-11-29_02_Spät`  
**Requirements & Tests**: `REQ-STB-031` (`.1`–`.4`) $\leftrightarrow$ `TST-STB-031` (`.1`–`.4`) | **Branch**: `feature/ATT-9903`  
**SWE.2 / SWE.3 Docs**: Update `docs/architecture.md` (`Map Rendering` row for async pre-warm & `MapsReadinessState` in Stage 4/5 per Rule 8.8); `docs/architecture/detailed_design/` unchanged (`None` — no changes to `TrackerService`, `BANALService`, `MyBTLEDevice`, EKF, DB managers, or `WorkoutRepository`).

---

## 1. SWE.2 Architecture, Concurrency, State Machine & UI Consistency (Gate 3 Rev 2 Hardened)
1. **Reactive State Machine & Lock-Free Async Pre-Warm (`ui/map/GoogleMapsAvailabilityGuard.kt`, `<= 420` LoC)**:
   - Add `enum class MapsReadinessState { WARMING_UP, READY, UNAVAILABLE }` and `private val _readinessState = MutableStateFlow(MapsReadinessState.WARMING_UP)` exposed as `val readinessState: StateFlow<MapsReadinessState> = _readinessState.asStateFlow()`.
   - Track `@Volatile private var prewarmInFlight: Boolean = false` and `private var stateGeneration: Long = 0L` (guarded by `probeLock` on write).
   - Injectable test delegates (restored by `resetForTesting()`):
     - `internal var storagePrewarmer: (Context) -> Unit = ::defaultStoragePrewarm`: individually `runCatching`-wrapped `getExternalFilesDirs(null)`, `getExternalFilesDir(OfflineMapStorage.MAPS_DIR_NAME)`, `getExternalCacheDirs()`, `cacheDir`, `filesDir`.
     - `internal var fingerprintProvider: () -> String = { Build.FINGERPRINT ?: "" }` and `internal var backgroundExecutor: (Runnable) -> Unit = ::defaultBackgroundExecutor`: runs inline when `sdkIntProvider() == 0` or `fingerprintProvider().equals("robolectric", ignoreCase = true)` (zero Robolectric/JVM thread races across 213+ tests); uses single-threaded daemon `ExecutorService` (`"att-maps-prewarm"`) on real Android / `emulator-5554`.
     - `internal var mainThreadPoster: (Runnable) -> Unit = ::defaultMainThreadPoster`: direct `run()` when `sdkIntProvider() == 0`; `Handler(Looper.getMainLooper()).post(r)` on Android/Robolectric.
   - `@JvmStatic fun prewarmAndInitializeAsync(context: Context)`:
     - **O(1) `@Volatile` fast-path (no `probeLock`)**: if `cachedReady == false || (mapsInitialized && cachedReady == true) || prewarmInFlight` return immediately.
     - Under `probeLock`: re-check terminal/in-flight conditions (`cachedReady == false` $\rightarrow$ ensure `UNAVAILABLE`; `mapsInitialized && cachedReady == true` $\rightarrow$ ensure `READY`; `prewarmInFlight` $\rightarrow$ return). Set `prewarmInFlight = true`, preserve `_readinessState == UNAVAILABLE` during silent retries from prior transient non-`SUCCESS` (otherwise keep `WARMING_UP`), capture `capturedGen = stateGeneration` and `appContext = context.applicationContext ?: context`, then enqueue on `backgroundExecutor`:
     - **Step 1 (off `probeLock`)**: `try { storagePrewarmer(appContext) } catch (t: Throwable) { runCatching { Log.w(TAG, "Storage pre-warm failed; continuing", t) } }`.
     - **Step 2 (off `probeLock`, single probe)**: run `val probeOk = probeGoogleMapsUnlocked(appContext)` outside `probeLock`; then under `probeLock`, abort if `stateGeneration != capturedGen`; if `probeOk == false` (latched `Throwable`), set `cachedReady = false`, `prewarmInFlight = false`, `_readinessState.value = UNAVAILABLE`, return; if `probeOk == null` (transient non-`SUCCESS`), keep `cachedReady = null`, set `prewarmInFlight = false`, `_readinessState.value = UNAVAILABLE`, return.
     - **Step 3 (`mainThreadPoster`)**: under `probeLock`, if `stateGeneration != capturedGen` return; call `runMapsInitializerLocked(appContext, probeAlreadyPassed = true)` inside `try/finally { if (stateGeneration == capturedGen) prewarmInFlight = false }`, setting `_readinessState.value = if (ok) READY else UNAVAILABLE` (strictly `1×` GMS probe total).
   - Sync `_readinessState` + `stateGeneration`: `isGoogleMapsReady` sets `_readinessState.value = UNAVAILABLE` whenever it latches `cachedReady = false`; `safeInitialize` updates `_readinessState` on main-thread execution; `recordFailureAndMarkUnavailable`, `invalidateCache`, `setReadyForTesting`, and `resetForTesting` bump `stateGeneration`, clear `prewarmInFlight`, and sync `_readinessState`.
2. **Compose Readiness Hook & Static Non-Animating UI (`docs/design_guidelines.md` §4 & §5)**:
   - `@Composable fun rememberGoogleMapsReadinessState(): MapsReadinessState`: returns `UNAVAILABLE` immediately when `LocalInspectionMode.current`, collects `readinessState.collectAsState()`, and unconditionally calls `GoogleMapsAvailabilityGuard.prewarmAndInitializeAsync(context)` in `LaunchedEffect(context)` (enabling silent transient recovery while `@Volatile` fast-path short-circuits terminal/in-flight states).
   - `GoogleMapsWarmingUpPlaceholder(modifier, onClick)`: static non-animating theme-aware canvas (`TTColor.DarkMapCanvas` in dark / `MaterialTheme.colorScheme.surfaceVariant` in light), optional `.clickable(onClick = onClick)`, `Modifier.testTag("google_maps_warming_up_placeholder")`, subtle `Icons.Default.Map` (`28.dp`, `onSurfaceVariant.copy(alpha = 0.35f)`), Light & Dark `@Preview`, zero infinite animations (`waitForIdle()` safe), zero new strings/emojis.
   - **Call-Site Matrix**: `TrainingApplication.java:1541` & `MainActivityWithNavigation.kt:478,750` call `prewarmAndInitializeAsync(...)`; full-map hosts (`ATrainingTrackerMap`, `PeriodSummaryCard`, `ManualClusterScreen`, `LapEditBottomSheet`) render `GoogleMapsWarmingUpPlaceholder` on `WARMING_UP` (suppressing `ATrainingTrackerMap.onSnapshotError` & `ManualClusterScreen` `CameraUpdateFactory`), `GoogleMapsUnavailablePlaceholder` on `UNAVAILABLE` (`LapEditBottomSheet`: `!isPlayServiceAvailable || readinessState == UNAVAILABLE`), `GoogleMap` on `READY`; preview hosts (`PathPreviewMap`, `KnownLocationsScreen`, `EditKnownLocationDialog`) check `LocalInspectionMode` first and reuse Canvas fallback for `!= READY`; 5 screen providers set `isPlayAvailable = rememberGoogleMapsReadinessState() != MapsReadinessState.UNAVAILABLE`.
3. **Code Lock (`Rule 4.1`)**: **ZERO edits under `app/src/` until Gate 3 passes (`check-gate` exit `0`).**

---

## 2. Target LoC Budgets & Atomic Stage 4 Implementation Sequence
| File | Current LoC | Budget / Cap | Action |
| :--- | :---: | :---: | :--- |
| `ui/map/GoogleMapsAvailabilityGuard.kt` | `248` | `<= 420` | Add `MapsReadinessState`, off-lock `prewarmAndInitializeAsync`, `rememberGoogleMapsReadinessState`, static `GoogleMapsWarmingUpPlaceholder` |
| `TrainingApplication.java` | `1,987` | `<= 2,050` | Update `:1541` -> `GoogleMapsAvailabilityGuard.prewarmAndInitializeAsync(this)` |
| `activities/MainActivityWithNavigation.kt` | `1,223` | `<= 1,250` | Update `:478` & `:750` -> `GoogleMapsAvailabilityGuard.prewarmAndInitializeAsync(applicationContext)` |
| `ui/map/ATrainingTrackerMap.kt` | `510` | `<= 530` | Reactive `rememberGoogleMapsReadinessState()` (`WARMING_UP` static placeholder w/o `onSnapshotError`; `UNAVAILABLE` + `onSnapshotError`) |
| `ui/map/PathPreviewMap.kt` | `831` | `<= 845` | Reactive `rememberGoogleMapsReadinessState()` (`!= READY` -> `PathPreviewInspectionCanvas`) |
| `ui/aftermath/periodlist/PeriodSummaryCard.kt` | `805` | `<= 820` | Reactive `rememberGoogleMapsReadinessState()` (`WARMING_UP` / `UNAVAILABLE` placeholders w/ `onClick`) |
| `ui/clusters/ManualClusterScreen.kt` | `390` | `<= 410` | Reactive `rememberGoogleMapsReadinessState()` (gate `LaunchedEffect` + `GoogleMap` on `READY`; `WARMING_UP` / `UNAVAILABLE` placeholders) |
| `ui/components/workoutlaps/LapEditBottomSheet.kt` | `740` | `<= 760` | Reactive `rememberGoogleMapsReadinessState()` (`!isPlayServiceAvailable || UNAVAILABLE` -> unavailable; `WARMING_UP` -> warming-up; `READY` -> `GoogleMap`) |
| `ui/knownlocations/KnownLocationsScreen.kt` | `1,205` | `<= 1,220` | Reactive `rememberGoogleMapsReadinessState()` (`!= READY` -> Canvas fallback) |
| `ui/knownlocations/EditKnownLocationDialog.kt` | `719` | `<= 735` | Reactive `rememberGoogleMapsReadinessState()` (`!= READY` -> Canvas fallback) |
| `ui/aftermath/TrackOnMapScreen.kt` | `818` | `<= 835` | Replace `:187` static `remember` with `rememberGoogleMapsReadinessState() != MapsReadinessState.UNAVAILABLE` |
| `ui/aftermath/periodlist/PeriodsScreen.kt` | `201` | `<= 215` | Replace `:100` static `remember` with `rememberGoogleMapsReadinessState() != MapsReadinessState.UNAVAILABLE` |
| `ui/aftermath/milestones/RacesAndEpicsScreen.kt` | `730` | `<= 745` | Replace `:125` static `remember` with `rememberGoogleMapsReadinessState() != MapsReadinessState.UNAVAILABLE` |
| `ui/aftermath/workoutlist/WorkoutSummariesTabbedScreen.kt` | `508` | `<= 520` | Replace `:102` static `remember` with `rememberGoogleMapsReadinessState() != MapsReadinessState.UNAVAILABLE` |
| `ui/clusters/WorkoutClustersScreen.kt` | `527` | `<= 540` | Replace `:289` static `remember` with `rememberGoogleMapsReadinessState() != MapsReadinessState.UNAVAILABLE` |

- **Step 1**: Extend `ui/map/GoogleMapsAvailabilityGuard.kt` (`MapsReadinessState`, `@Volatile` fast-path + off-lock `prewarmAndInitializeAsync`, `OfflineMapStorage.MAPS_DIR_NAME` pre-warm, Robolectric/JVM inline executor, `rememberGoogleMapsReadinessState()`, static `GoogleMapsWarmingUpPlaceholder` + Light/Dark `@Preview`).
- **Step 2**: Replace synchronous startup/recovery `safeInitialize` calls in `TrainingApplication.java:1541` and `MainActivityWithNavigation.kt:478,750` with `prewarmAndInitializeAsync(...)`.
- **Step 3**: Migrate all 7 `GoogleMap` hosts and all 5 `isPlayAvailable` screen providers to reactive `rememberGoogleMapsReadinessState()`.
- **Step 4**: Update `docs/architecture.md` (`Rule 8.8`) and add JVM (`GoogleMapsAvailabilityGuardTest.kt`) + Robolectric Compose (`GoogleMapsAvailabilityGuardComposeTest.kt`) tests covering `TST-STB-031.1`–`.4`.
- **Step 5**: Run Tier-1 Gradle verification, capture/inspect Light & Dark warming-up/unavailable PNGs + live `emulator-5554` smoke PNG (`Rule 8.5`), run `tools/auto_gate.py --write-bundle`, and promote living docs to `[Verified]` in Stage 5.

---

## 3. Verification Command & Rollback Plan
- **Tier-1 Verification**: `./gradlew :app:testDebugUnitTest --rerun --tests "com.atrainingtracker.trainingtracker.ui.map.GoogleMapsAvailabilityGuardTest" --tests "com.atrainingtracker.trainingtracker.ui.map.GoogleMapsAvailabilityGuardComposeTest" --tests "com.atrainingtracker.trainingtracker.ui.map.CleanupMapViewTest" --tests "com.atrainingtracker.trainingtracker.ui.map.MapPreviewLiteModeTest" --tests "com.atrainingtracker.trainingtracker.activities.MainActivityLifecycleTest" --tests "com.atrainingtracker.trainingtracker.activities.MainActivityIntentLifecycleTest" --tests "com.atrainingtracker.trainingtracker.activities.MainActivityGoogleDriveStartupRecoveryTest" --tests "com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.PeriodsNavigationFilterTest" --tests "com.atrainingtracker.trainingtracker.ui.clusters.ClusterImperialAndLocaleUiTest" --tests "com.atrainingtracker.trainingtracker.ui.clusters.ClusterThumbnailPathPreviewDelegationTest" --tests "com.atrainingtracker.trainingtracker.ui.knownlocations.KnownLocationCardComposeUiTest" --tests "com.atrainingtracker.trainingtracker.migration.ClusterNamingDialogPathPreviewTest" --tests "com.atrainingtracker.trainingtracker.build.ArchitectureConformanceContractTest"`
- **Rollback**: Isolated on `feature/ATT-9903`; zero DB schema migrations or string changes; single-branch revert restores `sprint/2026-11-29_02_Spät` cleanly.
