# Stage 5 Walkthrough: ATT-9880 - Guard Google Maps Initialization & Runtime Mounting Against GrapheneOS gmscompat NullPointerException

**Ticket**: [ATT-9880](https://atrainingtracker.atlassian.net/browse/ATT-9880) | **Parent Epic**: [ATT-235](https://atrainingtracker.atlassian.net/browse/ATT-235) (*No Crashes & App Stability*) | **Risk Tier**: `tier-a` (`2 SP`)  
**Target Release**: `V5.0.0` | **Active Sprint**: `2026-11-29_01_Früh` (Sprint 492, carryover from `2026-11-28_03_Nacht`) | **Branch**: `feature/ATT-9880`  
**Requirements & Tests**: `REQ-STB-029` (`.1`–`.4`) [Verified] $\leftrightarrow$ `TST-STB-029` (`.1`–`.4`) [Verified] | **Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-9880/`](../test_evidence/tickets/ATT-9880/)

---

## 1. Implemented Changes (100% Plan & Gate 3 Rev 2 Parity)
- **Centralized Guard & Fallback (`ui/map/GoogleMapsAvailabilityGuard.kt`, `248/250` LoC)**:
  - Thread-safe `@Volatile` + `synchronized` double-checked readiness probe (`isGoogleMapsReady(context)` verifying `GoogleApiAvailability` + `packageManager.getResourcesForApplication("com.google.android.gms")` inside `try/catch(Throwable)` with guarded `FirebaseCrashlytics` non-fatal reporting); transient non-`SUCCESS` Play Services / `MapsInitializer` statuses return `false` without permanently poisoning `cachedReady` (auto-recovering on `SUCCESS`), while `Throwable`-based failures latch `false`.
  - `@MainThread @JvmStatic safeInitialize(context)` with off-main-thread guard (`SDK_INT != 0` skips without poisoning `cachedReady`), single-shot `MapsInitializer.Renderer.LATEST` init, `recordFailureAndMarkUnavailable(stage, throwable)`, `invalidateCache()`, `@VisibleForTesting resetForTesting()`, and reusable `GoogleMapsUnavailablePlaceholder` (Light/Dark `@Preview`).
- **Startup, Defense-in-Depth & Pre-Map SDK Guards**:
  - `TrainingApplication.java` (`1,987/2,050` LoC) & `MainActivityWithNavigation.kt` (`1,223/1,250` LoC): unified `safeInitialize`, `runCatching` on `getErrorDialog`, and `invalidateCache() + safeInitialize` in `onActivityResult(REQUEST_INSTALL_GOOGLE_PLAY_SERVICE)`.
  - `CleanupMapView.kt` (`134/140` LoC): defensive `onStart()` `try/catch(Throwable)` -> `recordFailureAndMarkUnavailable("CleanupMapView.onStart", t)`.
  - `MapUtils.kt` (`604/615` LoC): wrapped `BitmapDescriptorFactory.defaultMarker(...)` (`:357, :361`) in `runCatching { ... }.getOrNull()`.
- **All 7 `GoogleMap` Mount Sites & All 5 `isPlayAvailable` Screen Providers**:
  - `ATrainingTrackerMap.kt` (`510/540` LoC, `LocalInspectionMode` first, then `!isGoogleMapsReady` pre-`BitmapDescriptorFactory`/`MapBoundsController`/`OfflineMapTileProviderManager` + `onSnapshotError`), `PathPreviewMap.kt` (`831/840` -> Canvas fallback), `PeriodSummaryCard.kt` (`805/815`), `ManualClusterScreen.kt` (`390/395`, gated `CameraUpdateFactory` + `runCatching`), `LapEditBottomSheet.kt` (`740/755`, decoupled GPS existence vs Maps readiness -> placeholder in `200.dp` card instead of `NoGpsTrackCard`), `KnownLocationsScreen.kt` (`1,205/1,215` -> Canvas fallback), `EditKnownLocationDialog.kt` (`719/730`, `LocationMiniMap` -> Canvas fallback).
  - `TrackOnMapScreen.kt` (`818/835`), `PeriodsScreen.kt` (`201/210`), `RacesAndEpicsScreen.kt` (`701/715`), `WorkoutSummariesTabbedScreen.kt` (`508/520`), `WorkoutClustersScreen.kt` (`527/535`, replaced hardcoded `true`).
- **9-Language Localization & SWE.2 Architecture**: Added `google_maps_unavailable` across all 9 `res/values*/strings.xml` locales (zero emojis) and registered `GoogleMapsAvailabilityGuard` in `docs/architecture.md` (`v1.0.64`, `Rule 8.8`).

---

## 2. Tier-1 Verification Results (`97/97 PASS`, `0` Failures, `0` Skipped)
| Test Suite | Scope | Result | Verifies |
| :--- | :--- | :---: | :--- |
| `GoogleMapsAvailabilityGuardTest` | Pure JVM (probe, GrapheneOS NPE, transient Play Services / `MapsInitializer` auto-recovery, concurrency, `@MainThread`, `vectorToBitmap`) | **12/12 PASS** | `TST-STB-029.1`, `.2` |
| `GoogleMapsAvailabilityGuardComposeTest` | Robolectric Compose (`ATrainingTrackerMap`, `ManualClusterScreen`, `LapEditBottomSheet`, `PathPreviewMap`, `LocationMiniMap`, Light/Dark/`de` PNG) | **5/5 PASS** | `TST-STB-029.3`, `.4` |
| `CleanupMapViewTest` | Robolectric (`onStartGuarded` NPE catch + `onDestroy` teardown) | **5/5 PASS** | `TST-STB-029.2`, `TST-STB-028.1` |
| `MainActivity{Lifecycle,IntentLifecycle,GoogleDriveStartupRecovery}Test` | Robolectric Activity startup & lifecycle | **29/29 PASS** | `TST-STB-029.2` |
| `MapPreviewLiteModeTest`, `PeriodsNavigationFilterTest`, `ClusterImperialAndLocaleUiTest`, `ClusterThumbnailPathPreviewDelegationTest`, `KnownLocationCardComposeUiTest`, `ClusterNamingDialogPathPreviewTest` | Adjacent map, preview, cluster & location suites | **21/21 PASS** | `TST-STB-029.3`, `.4` |
| `TranslationParityTest` & `ArchitectureConformanceContractTest` | 9-locale parity & LoC/layering contracts | **25/25 PASS** | `TST-STB-029.4`, `REQ-UI-106` |
| `auto_gate.py` Dependent Regression & Static Checks | Full dependent matrix (`343` JUnit XMLs + `15` Python tests), LoC budgets (`34` checks), safety linters, `:app:detekt` added-line audit (`0` new findings; `42` pre-existing untouched lines in legacy files) | **2,396 + 15 PASS** | `REQ-PRO-099`, `REQ-PRO-100` |

---

## 3. Visual (`Rule 8.5`) & Live Emulator (`emulator-5554`) Verification
- **Fallback Gallery (`ATT-9880_fallback_light_dark_de.png`)**: Inspected via `read_file` — Light (`en`), Dark (`en`), and German stress locale (`de`: `"Google Maps ist auf diesem Gerät nicht verfügbar."`) all render single-line centered copy below `Icons.Default.Map` with crisp contrast and zero mid-word wrapping/clipping.
- **Live `emulator-5554` (`Pixel_8_Android_15`, `com.atrainingtracker.debug`)**: Installed updated debug APK, replayed `tools/sample_workout.tcx` at `2x` speed with active tracking started (`Start Tracking` -> `Map` tab via `uiautomator dump` bounds), confirmed `D GoogleMapsAvailabilityGuard: Maps renderer: LEGACY` in logcat, verified live Google Maps tiles + blue track polyline + active metrics (`0:00:25`, `1.23 km`, `96.3 km/h`) + live elevation chart (`500–520 m`, `1.23 km | 510 m`) in `ATT-9880_emulator_map.png` (`read_file` inspected; zero `"Not Started"` idle state) and `0` crashes/ANRs in `logcat -b crash -d`.
- **Screenshots**: [`ATT-9880_fallback_light_dark_de.png`](img/ATT-9880_fallback_light_dark_de.png) | [`ATT-9880_emulator_map.png`](img/ATT-9880_emulator_map.png)

---

## 4. Stage 6 Bounce 1 Heal Summary (`2026-11-29_01_Früh`)
- **Finding 1 (Active-Workout Map Screenshot & Rule 8.5 Audit)**: Replaced idle screenshot with live active-workout capture (`ATT-9880_emulator_map.png`: `0:00:25`, `1.23 km`, `96.3 km/h`, real Google Maps tiles + blue polyline + live elevation chart `500–520 m`). Both PNGs re-inspected via `read_file` against all 4 `Rule 8.5` checkpoints (geometry, M3 contrast/zero artifacts, single-line typography across `en`/`de`, touch spacing).
- **Finding 2 (Transient Play Services Auto-Recovery)**: Verified `GoogleMapsAvailabilityGuard.kt` permanently latches `cachedReady = false` strictly on `Throwable`-based failures (gmscompat NPE, `MapsInitializer` exception, `CleanupMapView.onStart` crash), while transient non-`SUCCESS` status codes (`SERVICE_UPDATING`, `SERVICE_VERSION_UPDATE_REQUIRED`, `SERVICE_MISSING`) return `false` without poisoning `cachedReady` and auto-recover on `SUCCESS`.
- **Re-Verification vs `sprint/2026-11-29_01_Früh`**: Targeted unit tests `34/34 PASS` (`GoogleMapsAvailabilityGuardTest` 12, `GoogleMapsAvailabilityGuardComposeTest` 5, `CleanupMapViewTest` 5, `TranslationParityTest` 12), `:app:detekt` added-line audit `0` new findings across `20` modified `.kt` files, `verify_requirement_governance.py --base-ref sprint/2026-11-29_01_Früh` exit `0`, and refreshed SHA-256 evidence bundle generated via `tools/auto_gate.py --tier tier-a --write-bundle`.
