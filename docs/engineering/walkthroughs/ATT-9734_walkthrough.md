# Stage 5 Verification Walkthrough — ATT-9734

- **Jira**: `ATT-9734` | **Epic**: `ATT-235` (Crash-Free Resilience) | **Tier**: `tier-a` (`2 SP`, `severity-minor`) | **Target Release**: `V5.0.0` | **Gate 3 Subtask**: `ATT-9747` (`GATE_PASSED`)
- **Author**: `agent1` (`gemini-4-neon-high`) | **Branch**: `feature/ATT-9734` (intact for Stage 6 Cold Review)
- **Evidence Bundle**: `docs/engineering/test_evidence/tickets/ATT-9734/`

## 1. Root-Cause Fixes Implemented (`REQ-STB-027.1`–`.5`)
1. **Quantized Map Zoom Isolation & Decoration Memoization (`REQ-STB-027.1`)**:
   - `ATrainingTrackerMap.kt`: Added pure `quantizeMapZoomForLayers(zoom: Float)` (`0.25f` steps) behind `derivedStateOf` so 60–120 FPS `FOLLOW_ME` pan/bearing animations trigger `0` `ATrainingTrackerMap` recompositions at constant zoom; gated radar `visibleBounds` via `derivedStateOf`.
   - `MapLayers.kt`: Extracted & `remember`-memoized `computeDirectionArrows(path, step)` and `computeSegmentEndLines(path)` for `ActiveRouteDecorations` and `SegmentDecorations`.
   - `MapUtils.kt`: Recycled intermediate `iconBitmap` in `createTextMarkerBitmap` inside `try/finally` after `canvas.drawBitmap(...)` (never recycling bitmaps passed to `BitmapDescriptorFactory.fromBitmap()`).
2. **In-Place Live User-Location Marker Updates (`REQ-STB-027.2`)**:
   - `ATrainingTrackerMap.kt`: Replaced `remember(loc) { MarkerState(position = loc) }` with `rememberUpdatedMarkerState(position = loc)` so 1-Hz GPS ticks update position in place without native marker teardown/re-registration.
3. **Safe Non-Blocking Process Memory-Pressure Cache Trimming (`REQ-STB-027.3`)**:
   - `MapsforgeOfflineTileProvider.kt`: Added Main-Thread-safe `trimMemory()` calling `tileCache.evictAll()` immediately (O(1), non-blocking) and using non-blocking `stateLock.writeLock().tryLock()` for the idle check (`activeEngine == null && installedMapCount == 0`), strictly preserving live `RenderThemeFuture` `RESOURCE_BITMAPS` and avoiding Main-Thread ANRs during background `getTile()`/`reload()`.
   - `OfflineMapTileProviderManager.kt`: Added lock-free `trimMemory(level)` & `onLowMemory()` reading `@Volatile providerInstance` directly without blocking on `synchronized(this)` disk I/O.
   - `RadarPassMarkerMath.kt` (`:351`): Added public `RadarPassMarkerIconCache.clear()`.
   - `MapMemoryTrimHelper.kt` & `TrainingApplication.java` (`1,987/2,050` LoC): Added Kotlin `@JvmStatic` facade (avoiding Java-to-Kotlin `internal` Release mangling & encapsulating `@Suppress("DEPRECATION")` for `compileSdk = 37`) invoked from `TrainingApplication.onTrimMemory(int)` & `onLowMemory()`.
4. **Cockpit Live-Segment Wakeup Isolation (`REQ-STB-027.4`)**:
   - `TrackingTabsScreen.kt` (`1,489/1,500` LoC): Removed root `trackingTabsViewModel.liveSegments.collectAsState()` and moved segment wakeup observation (`batterySaverController.onWakeupEvent()` on transitions to `APPROACHING`/`ON_SEGMENT`/`FINISHED`) into `ObserveLiveSegmentWakeup` (`LaunchedEffect`).
5. **Sawtooth-Aware Heap Watchdog (`REQ-STB-027.5`)**:
   - `DebugHeapWatchdog.kt`: Retained `>= 2` consecutive `>= 70%` trigger (`REQ-STB-022.3`) and added bounded 10-sample (`5 min`) `ArrayDeque` triggering when current `>= 70%` and `>= 3` samples in window are `>= 68%`, clearing the deque on all 4 reset paths (`startSession`, `stopSession`, `shutdown`, and `activeFileBaseName != safeName` auto-rebind).
6. **SWE.2 Sync**: Updated `docs/architecture.md` (`v1.0.49`) §4.9 Map Rendering memory & recomposition budgets.

## 2. Targeted Verification Results (`70/70` PASS, `0` New Warnings)
| Suite | Result | Linked Spec(s) |
| :--- | :---: | :--- |
| `MapMemoryChurnAndZoomIsolationTest` (Robolectric Compose + JVM) | `4/4 PASS` | `TST-STB-027.1`, `TST-STB-027.2` |
| `MapMemoryTrimHelperTest` (Robolectric) | `3/3 PASS` | `TST-STB-027.3` |
| `MapsforgeOfflineTileProviderTest` (incl. non-blocking read-lock contention & concurrent stress) | `12/12 PASS` | `TST-STB-027.3`, `TST-MAP-071` |
| `TrackingTabsScreenWakeupIsolationTest` (Robolectric `createComposeRule()`) | `1/1 PASS` | `TST-STB-027.4` |
| `DebugHeapWatchdogTest` (incl. `2026-11-25_204623.heap.csv` sawtooth + 4-path reset) | `10/10 PASS` | `TST-STB-027.5`, `TST-STB-022` |
| `ATrainingTrackerMapOfflineModeTest`, `MapLayersStyleTest`, `MappablePathMemoizationTest`, `MapPolylineMemoryStabilityTest`, `RadarPassMarkerMathTest` | `19/19 PASS` | Map & Radar regression |
| `ArchitectureConformanceContractTest`, `SourceTextReadingAuditContractTest`, `UiReflectionOnlyTestAuditContractTest` | `21/21 PASS` | LoC (`1,489/1,500`, `1,987/2,050`), §5.4 |

- **Compiler Hygiene**: `0` new Kotlin/Java warnings in all touched production and test files.

## 3. Live On-Device Verification (`emulator-5554`, `Pixel_8_Android_15`)
- Installed `app-debug.apk` cleanly inside `agent_emulator.py exec --ensure`, cold-launched `MainActivityWithNavigation` (`Status: ok`, `LIVE_PID=17498`), dispatched live `am send-trim-memory com.atrainingtracker.debug RUNNING_LOW` and `RUNNING_CRITICAL` callbacks, navigated to the live `Map` tab (`ATrainingTrackerMap` + blue user-location arrow + layers switcher rendered cleanly on same PID `17498`), verified `ZERO_CRASHES` in `logcat`, and visually inspected both `docs/engineering/test_evidence/tickets/ATT-9734/screenshots/att_9734_emulator_smoke.png` and `att_9734_map_tab_smoke.png` (zero layout glitches or error dialogs).
