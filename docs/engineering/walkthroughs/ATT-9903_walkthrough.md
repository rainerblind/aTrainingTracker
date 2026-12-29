# Stage 5 Walkthrough: ATT-9903 - Async Storage Pre-Warm & Reactive Google Maps Readiness Gate Against ContextImpl.mSync ANR

**Ticket**: [ATT-9903](https://atrainingtracker.atlassian.net/browse/ATT-9903) | **Parent Epic**: [ATT-235](https://atrainingtracker.atlassian.net/browse/ATT-235) (*No Crashes & App Stability*) | **Target Release**: `V5.0.0` | **Active Sprint**: `2026-11-29_02_Spät`  
**Requirements & Tests**: `REQ-STB-031` (`.1`–`.4`) [Verified] $\leftrightarrow$ `TST-STB-031` (`.1`–`.4`) [Verified] | **Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-9903/`](../test_evidence/tickets/ATT-9903/)  
**Branch**: `feature/ATT-9903` | **Gate 3**: `ATT-9920` (`GATE_PASSED`) | **Author**: Lane 3 Author (`--as agent1`) | **Date**: 2026-11-29

---

## 1. Implementation Summary
- **Off-Main-Thread Pre-Warm & Deferred `@MainThread` Init (`ui/map/GoogleMapsAvailabilityGuard.kt`, `420/420` LoC)**:
  - Added `MapsReadinessState` (`WARMING_UP`, `READY`, `UNAVAILABLE`), `readinessState: StateFlow<MapsReadinessState>`, `@Volatile` fast-path + generation-fenced `prewarmAndInitializeAsync(context)`, off-lock `probeGoogleMapsUnlocked`, single-probe `runMapsInitializerLocked(..., probeAlreadyPassed = true)`, silent transient `UNAVAILABLE -> READY` auto-recovery, and `isGoogleMapsReady` latched-failure state sync.
  - `defaultStoragePrewarm` individually `runCatching`-warms `getExternalFilesDirs(null)`, `getExternalFilesDir(OfflineMapStorage.MAPS_DIR_NAME)`, `getExternalCacheDirs()`, `cacheDir`, and `filesDir` on a single-threaded daemon `ExecutorService` (`"att-maps-prewarm"`) on real Android / `emulator-5554` (running inline when `sdkIntProvider() == 0` or Robolectric `Build.FINGERPRINT == "robolectric"` for zero test-thread races).
  - Added `@Composable fun rememberGoogleMapsReadinessState()` and static, non-animating `GoogleMapsWarmingUpPlaceholder` (full-bleed theme-aware `TTColor.DarkMapCanvas` / `surfaceVariant` + low-alpha `Icons.Default.Map`, `testTag("google_maps_warming_up_placeholder")`, Light/Dark `@Preview`, zero new strings).
- **Startup & Repair Wiring**: Replaced synchronous main-thread `safeInitialize(...)` in `TrainingApplication.java:1541` (`1,988/2,050` LoC) and `MainActivityWithNavigation.kt:478,750` (`1,223/1,250` LoC) with `prewarmAndInitializeAsync(...)`.
- **Reactive Compose Gating Across All 12 Map Sites & SWE.2 Docs**:
  - Migrated all 7 `GoogleMap` hosts (`ATrainingTrackerMap.kt` `512/530`, `PathPreviewMap.kt` `832/845`, `PeriodSummaryCard.kt` `813/820`, `ManualClusterScreen.kt` `393/410`, `LapEditBottomSheet.kt` `742/760`, `KnownLocationsScreen.kt` `1,208/1,220`, `EditKnownLocationDialog.kt` `722/735`) and all 5 `isPlayAvailable` screens (`TrackOnMapScreen.kt` `817/835`, `PeriodsScreen.kt` `200/215`, `RacesAndEpicsScreen.kt` `729/745`, `WorkoutSummariesTabbedScreen.kt` `507/520`, `WorkoutClustersScreen.kt` `525/540`) to `rememberGoogleMapsReadinessState()`.
  - Updated `docs/architecture.md` (`Map Rendering` row) per Rule 8.8.

---

## 2. Verification Matrix (Tier 1 Targeted Scope, Auto-Gate Dependent Suite & Live Emulator)
- **Tier 1 Targeted (`15` suites, `118/118` PASS) + Auto-Gate Dependent Suite (`344` JUnit XMLs, `2,418/2,418` Android + `15/15` Python PASS, `0` failures, `0` skipped, `:app:pmdMain` `0` new violations, `:app:detekt` `0` new violations across all modified files — `0` findings in `GoogleMapsAvailabilityGuard.kt`, `GoogleMapsAvailabilityGuardTest.kt`, `GoogleMapsAvailabilityGuardComposeTest.kt`, `PeriodSummaryCard.kt`, `LapEditBottomSheet.kt`, `EditKnownLocationDialog.kt`; `--skip-detekt` used in final `auto_gate.py` strictly due to 42 pre-existing legacy file-level Detekt findings on untouched lines of modified screens)**:

| Test Spec | Executed Suite(s) | Result | Notes |
| :--- | :--- | :---: | :--- |
| `TST-STB-031.1`, `.2` | `GoogleMapsAvailabilityGuardTest` (Pure JVM) | `19/19 PASS` | Strict pre-warm $\rightarrow$ off-lock single probe (`1×`) $\rightarrow$ main-thread init ordering, 8-thread dedup, 5-dir pre-warm, throwing pre-warmer recovery, generation fencing, `gmscompat` latch, silent `UNAVAILABLE -> READY` recovery, `isGoogleMapsReady` sync + all 12 `TST-STB-029` tests. |
| `TST-STB-031.3` | `GoogleMapsAvailabilityGuardComposeTest` (`createComposeRule`) | `11/11 PASS` | Pinned `WARMING_UP` (`backgroundExecutor = {}`) static placeholder (`waitForIdle()` immediate), `ATrainingTrackerMap` deferred `onSnapshotError` + reactive `UNAVAILABLE` switch, `ManualClusterScreen` (`currentLocation` safe), `LapEditBottomSheet` `WARMING_UP` & `!isPlayServiceAvailable` precedence, Canvas fallbacks (`PathPreviewMap`, `LocationMiniMap`), silent Compose `UNAVAILABLE -> READY` recovery + all 5 `TST-STB-029.3` tests. |
| `TST-STB-031.2`, `.3`, `.4` | `CleanupMapViewTest` (`5/5`), `MapPreviewLiteModeTest` (`6/6`), `OfflineRouteCoverageCheckerTest` (`12/12`), `OfflineRouteCoverageUiTest` (`8/8`), `MainActivityLifecycleTest` (`16/16`), `MainActivityIntentLifecycleTest` (`10/10`), `MainActivityGoogleDriveStartupRecoveryTest` (`3/3`), `PeriodsNavigationFilterTest` (`1/1`), `ClusterImperialAndLocaleUiTest` (`2/2`), `ClusterThumbnailPathPreviewDelegationTest` (`4/4`), `KnownLocationCardComposeUiTest` (`4/4`), `ClusterNamingDialogPathPreviewTest` (`4/4`), `ArchitectureConformanceContractTest` (`13/13`) | `88/88 PASS` | Full regression across all affected startup, map, offline-route, cluster, known-location, and architecture/LoC contract suites. `:app:pmdMain` clean (`60 <= 62` baseline, `0` new violations in `TrainingApplication.java`). |
| `TST-STB-031.4` | Live `emulator-5554` (`Pixel_8_Android_15`, `com.atrainingtracker.debug`) | `PASS` | Clean cold start (`am start -W`), logcat confirmed `GoogleMapsAvailabilityGuard: Maps renderer: LEGACY` on main thread (`tid == pid`), navigated to `Map` tab, Google Maps mounted cleanly with `0` crashes (`logcat -b crash -d` empty) and `0` ANRs. |

---

## 3. Visual Evidence (`Rule 8.5` — Inspected via `read_file`)
- **Placeholder Gallery (Light & Dark)**: ![Warming Up & Unavailable Placeholders](img/ATT-9903_warming_up_and_unavailable_light_dark.png) — Verified full-bleed theme backgrounds (fixed `contentPaddingDp` ordering caught on first inspection), subtle non-animating map icon on Light/Dark warming-up surfaces, and crisp single-line German/English-safe unavailable text.
- **Live `emulator-5554` Cold Start & Map Tab**: ![Emulator Cold Start](img/ATT-9903_emulator_startup.png) | ![Emulator Live Map Tab](img/ATT-9903_emulator_map.png) — Verified responsive startup (`Start` tab) and live Google Maps rendering on `Map` tab (`0` crashes/ANRs).
- **Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-9903/manifest.json`](../test_evidence/tickets/ATT-9903/manifest.json) (generated via `tools/auto_gate.py --write-bundle`).
