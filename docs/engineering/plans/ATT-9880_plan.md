# Stage 3: Implementation Plan - ATT-9880: Guard Google Maps Initialization & Runtime Mounting Against GrapheneOS gmscompat NPE (Rev 2)

**Ticket**: [ATT-9880](https://atrainingtracker.atlassian.net/browse/ATT-9880) | **Parent Epic**: [ATT-235](https://atrainingtracker.atlassian.net/browse/ATT-235) | **Target Release**: `V5.0.0` | **Active Sprint**: `2026-11-28_03_Nacht`  
**Requirements & Tests**: `REQ-STB-029` (`.1`–`.4`) $\leftrightarrow$ `TST-STB-029` (`.1`–`.4`) | **Branch**: `feature/ATT-9880`  
**SWE.2 / SWE.3 Docs**: Update `docs/architecture.md` (`Maps, Polylines & Navigation` + `Map Rendering` rows for `GoogleMapsAvailabilityGuard` in Stage 4/5 per Rule 8.8); `docs/architecture/detailed_design/` unchanged (`None` — no changes to `TrackerService`, `BANALService`, `MyBTLEDevice`, EKF, DB managers, or `WorkoutRepository`).

---

## 1. SWE.2 Architecture, Threading, Caching & UI Consistency (Gate 3 Rev 2 Hardened)
1. **Centralized `GoogleMapsAvailabilityGuard` (`ui/map/GoogleMapsAvailabilityGuard.kt`, NEW `<= 250` LoC)**:
   - Thread-safe `object` using `@Volatile private var cachedReady: Boolean? = null`, `@Volatile private var mapsInitialized: Boolean = false`, and `private val probeLock = Any()` (double-checked locking; lock-free O(1) reads post-probe).
   - Injectable `internal var` delegates (`playServicesStatusProvider`, `gmsResourcesProber`, `mapsInitializerInvoker`, `nonFatalReporter`, `mainThreadChecker`) restored to production defaults by `@VisibleForTesting @JvmStatic fun resetForTesting()` (plus `@VisibleForTesting internal fun setReadyForTesting(ready: Boolean?)` for deterministic Compose tests; zero cross-test contamination).
   - `@JvmStatic fun isGoogleMapsReady(context: Context): Boolean`: resolves `context.applicationContext ?: context`; checks `playServicesStatusProvider(appContext) == ConnectionResult.SUCCESS` (catches `Throwable` -> reports non-fatal & caches `false`; non-`SUCCESS` caches `false` without Crashlytics noise); probes `gmsResourcesProber(appContext)` (`packageManager.getResourcesForApplication("com.google.android.gms")`) inside `try/catch(Throwable)` (catches GrapheneOS `GmsCoreFileServerClientHooks` NPE, calls `nonFatalReporter`, caches `false`); caches `true` on success.
   - `@MainThread @JvmStatic fun safeInitialize(context: Context): Boolean`: when `Build.VERSION.SDK_INT != 0 && !mainThreadChecker()` (default `Looper.myLooper() == Looper.getMainLooper()`), logs a warning and returns `cachedReady ?: false` **without** invoking `MapsInitializer` and **without** poisoning `cachedReady = false`. Otherwise under `probeLock`: short-circuits on `cachedReady == false` or `mapsInitialized`, calls `isGoogleMapsReady(context)`, invokes `MapsInitializer.initialize(appContext, MapsInitializer.Renderer.LATEST) { ... }` inside `try/catch(Throwable)`, and marks `cachedReady = false` on throw or non-`SUCCESS`.
   - `@JvmStatic fun recordFailureAndMarkUnavailable(stage: String, throwable: Throwable)`: records via `nonFatalReporter(stage, throwable)` and sets `cachedReady = false; mapsInitialized = false` under `probeLock`. Called from `CleanupMapView.onStart()` `try { super.onStart() } catch (t: Throwable)` for defense-in-depth at the exact Crashlytics frame.
   - `@JvmStatic fun invalidateCache()`: clears `cachedReady` and `mapsInitialized` under `probeLock`; `MainActivityWithNavigation.onActivityResult(REQUEST_INSTALL_GOOGLE_PLAY_SERVICE)` calls `invalidateCache()` followed immediately by `safeInitialize(applicationContext)`.
   - `nonFatalReporter`: logs `Log.w(TAG, msg, t)` and calls `FirebaseCrashlytics.getInstance().apply { log("$TAG: $msg"); recordException(t) }` inside `runCatching`.
2. **Guard Ordering, Camera/Bitmap Safety & UI Consistency (`docs/design_guidelines.md` §4 & §5)**:
   - **Preview-First Ordering**: Check `LocalInspectionMode.current` FIRST, then `!isGoogleMapsReady`, across `ATrainingTrackerMap`, `PathPreviewMap`, `KnownLocationThumbnailMap` (`KnownLocationsScreen.kt`), and `LocationMiniMap` (`EditKnownLocationDialog.kt:560`). In `ATrainingTrackerMap`, place both guards **before** `BitmapDescriptorFactory` (`:241`), `MapBoundsController` (`:272`), and `OfflineMapTileProviderManager` (`:308`), invoking `LaunchedEffect(shouldTakeSnapshot) { if (shouldTakeSnapshot) onSnapshotError?.invoke() }` inside the unavailable branch.
   - **Pre-Map SDK Calls**: Gate `ManualClusterScreen.kt:94-100` `LaunchedEffect(currentLocation, isGoogleMapsReady)` on `isGoogleMapsReady` + `runCatching`; wrap `MapUtils.kt:357,361` `BitmapDescriptorFactory.defaultMarker(...)` in `runCatching { ... }.getOrNull()`.
   - **Decoupled Lap Card**: In `LapEditBottomSheet.kt:559-678`, check GPS track existence (`mapPolyline.isNotEmpty()` / `allPoints.isNotEmpty()`) independently from `canRenderGoogleMap = isPlayServiceAvailable && isGoogleMapsReady`; render `GoogleMapsUnavailablePlaceholder` inside the `200.dp` `OutlinedCard` when GPS exists and Maps is unavailable, reserving `NoGpsTrackCard()` strictly for missing GPS tracks.
   - **Shared `GoogleMapsUnavailablePlaceholder`** (in `GoogleMapsAvailabilityGuard.kt`, with Light & Dark `@Preview`): `TTColor.DarkMapCanvas` (dark) / `MaterialTheme.colorScheme.surfaceVariant` (light), `Icons.Default.Map` (`28.dp`, `onSurfaceVariant`), `MaterialTheme.typography.bodySmall`, `16.dp` padding, 9-language `R.string.google_maps_unavailable` (zero inline emojis). Reuses existing Canvas fallbacks in `PathPreviewMap`, `KnownLocationThumbnailMap`, and `LocationMiniMap`. Zero new one-off styles.
3. **Code Lock (`Rule 4.1`)**: **ZERO edits under `app/src/` until Gate 3 passes (`check-gate` exit `0`).**

---

## 2. Target LoC Budgets & Atomic Stage 4 Implementation Sequence
| File | Current LoC | Budget / Cap | Action |
| :--- | :---: | :---: | :--- |
| `ui/map/GoogleMapsAvailabilityGuard.kt` | `0` | `<= 250` | Create (`GoogleMapsAvailabilityGuard` + `GoogleMapsUnavailablePlaceholder`) |
| `TrainingApplication.java` | `1,987` | `<= 2,050` | Update (`:1541` -> `GoogleMapsAvailabilityGuard.safeInitialize(this)`) |
| `activities/MainActivityWithNavigation.kt` | `1,222` | `<= 1,250` | Update (`:478` `safeInitialize`, `:522` `runCatching`, `:750` `invalidateCache()` + `safeInitialize`) |
| `ui/map/CleanupMapView.kt` | `114` | `<= 140` | Update (defensive `onStart()` `try/catch(Throwable)` -> `recordFailureAndMarkUnavailable`) |
| `ui/map/MapUtils.kt` | `604` | `<= 615` | Update (`:357, :361` wrap `BitmapDescriptorFactory.defaultMarker(...)` in `runCatching`) |
| `ui/map/ATrainingTrackerMap.kt` | `499` | `<= 540` | Update (`LocalInspectionMode` then `!isGoogleMapsReady` before `:241/:272/:308`, fallback + `onSnapshotError`) |
| `ui/map/PathPreviewMap.kt` | `825` | `<= 840` | Update (`LocalInspectionMode.current || !isGoogleMapsReady` -> `PathPreviewInspectionCanvas`) |
| `ui/aftermath/TrackOnMapScreen.kt` | `819` | `<= 835` | Update (`:184` -> `GoogleMapsAvailabilityGuard.isGoogleMapsReady(context)`) |
| `ui/aftermath/periodlist/PeriodsScreen.kt` | `202` | `<= 210` | Update (`:101` -> `GoogleMapsAvailabilityGuard.isGoogleMapsReady(context)`) |
| `ui/aftermath/periodlist/PeriodSummaryCard.kt` | `794` | `<= 815` | Update (defense-in-depth `!isGoogleMapsReady` guard in `PeriodMultiWorkoutMap`) |
| `ui/aftermath/milestones/RacesAndEpicsScreen.kt` | `702` | `<= 715` | Update (`:125` -> `GoogleMapsAvailabilityGuard.isGoogleMapsReady(context)`) |
| `ui/aftermath/workoutlist/WorkoutSummariesTabbedScreen.kt` | `509` | `<= 520` | Update (`:103` -> `GoogleMapsAvailabilityGuard.isGoogleMapsReady(context)`) |
| `ui/clusters/WorkoutClustersScreen.kt` | `523` | `<= 535` | Update (`:285` replace hardcoded `true` with `GoogleMapsAvailabilityGuard.isGoogleMapsReady(context)`) |
| `ui/clusters/ManualClusterScreen.kt` | `372` | `<= 395` | Update (gate `:94-100` `LaunchedEffect` + `runCatching`; guard `:239` `GoogleMap` -> placeholder) |
| `ui/components/workoutlaps/LapEditBottomSheet.kt` | `732` | `<= 755` | Update (decouple GPS existence from Maps readiness; show placeholder in `200.dp` card) |
| `ui/knownlocations/KnownLocationsScreen.kt` | `1,200` | `<= 1,215` | Update (`KnownLocationThumbnailMap`: `LocalInspectionMode` then `!isGoogleMapsReady` pre-`:721`) |
| `ui/knownlocations/EditKnownLocationDialog.kt` | `714` | `<= 730` | Update (`LocationMiniMap`: `LocalInspectionMode` then `!isGoogleMapsReady` pre-`:612`) |

- **Step 1**: Add `google_maps_unavailable` to all 9 `app/src/main/res/values*/strings.xml` files.
- **Step 2**: Create `ui/map/GoogleMapsAvailabilityGuard.kt` (`GoogleMapsAvailabilityGuard` + `GoogleMapsUnavailablePlaceholder` + Light/Dark `@Preview`), add defensive `CleanupMapView.onStart()`, and wrap `MapUtils.kt:357,361` in `runCatching`.
- **Step 3**: Wire `safeInitialize` / `runCatching` / `invalidateCache() + safeInitialize` in `TrainingApplication.java` and `MainActivityWithNavigation.kt`.
- **Step 4**: Wire `isGoogleMapsReady` across all 7 `GoogleMap` mount sites and all 5 `isPlayAvailable` screen providers (`ATrainingTrackerMap`, `PathPreviewMap`, `PeriodSummaryCard`, `ManualClusterScreen`, `LapEditBottomSheet`, `KnownLocationsScreen`, `EditKnownLocationDialog`, `TrackOnMapScreen`, `PeriodsScreen`, `RacesAndEpicsScreen`, `WorkoutSummariesTabbedScreen`, `WorkoutClustersScreen`), preserving `CleanupMapView`, `liteMode(true)`, and Offline OSM `TileOverlay` on healthy devices.
- **Step 5**: Update `docs/architecture.md` (`Rule 8.8`), add `GoogleMapsAvailabilityGuardTest.kt` (JVM) & `GoogleMapsAvailabilityGuardComposeTest.kt` (Robolectric Compose covering `ATrainingTrackerMap`, `PathPreviewMap`, `ManualClusterScreen` w/ `currentLocation`, `LapEditBottomSheet` w/ GPS polyline, `LocationMiniMap`, `GoogleMapsUnavailablePlaceholder`), and verify targeted suites + `emulator-5554` smoke + `tools/auto_gate.py --write-bundle`.

---

## 3. Verification Command & Rollback Plan
- **Tier-1 Verification**: `./gradlew :app:testDebugUnitTest --rerun --tests "com.atrainingtracker.trainingtracker.ui.map.GoogleMapsAvailabilityGuardTest" --tests "com.atrainingtracker.trainingtracker.ui.map.GoogleMapsAvailabilityGuardComposeTest" --tests "com.atrainingtracker.trainingtracker.ui.map.CleanupMapViewTest" --tests "com.atrainingtracker.trainingtracker.ui.map.MapPreviewLiteModeTest" --tests "com.atrainingtracker.trainingtracker.activities.MainActivityLifecycleTest" --tests "com.atrainingtracker.trainingtracker.activities.MainActivityIntentLifecycleTest" --tests "com.atrainingtracker.trainingtracker.activities.MainActivityGoogleDriveStartupRecoveryTest" --tests "com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.PeriodsNavigationFilterTest" --tests "com.atrainingtracker.trainingtracker.ui.clusters.ClusterImperialAndLocaleUiTest" --tests "com.atrainingtracker.trainingtracker.ui.clusters.ClusterThumbnailPathPreviewDelegationTest" --tests "com.atrainingtracker.trainingtracker.ui.knownlocations.KnownLocationCardComposeUiTest" --tests "com.atrainingtracker.trainingtracker.migration.ClusterNamingDialogPathPreviewTest" --tests "com.atrainingtracker.trainingtracker.localization.TranslationParityTest" --tests "com.atrainingtracker.trainingtracker.build.ArchitectureConformanceContractTest"`
- **Rollback**: Isolated on `feature/ATT-9880`; zero DB schema migrations; single-branch revert restores `sprint/2026-11-28_03_Nacht` cleanly.
