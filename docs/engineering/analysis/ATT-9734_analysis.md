# Stage 1 Analysis — ATT-9734: Transient 70.3% Java Heap & 236 MB Native Spike

- **Jira**: `ATT-9734` | **Epic**: `ATT-235` (Crash-Free Resilience) | **Tier**: `tier-a` (`2 SP`, `severity-minor`) | **Target Release**: `V5.0.0` | **Author**: `agent1` (`gemini-4-neon-high`)
- **Primary Evidence**: `/tmp/att_attachments/ATT-9734/docs/attachments/2026-11-25_204623.heap.csv` (`203` rows, `6,157 s` = `1h 42m 37s`, Pixel 10 `5.0.0-dev-fef45f1e`, `javaMaxMb = 512.00`, `8 -> 9` active sensors).

## 1. Forensic Timeline (`2026-11-25_204623.heap.csv`)
| Phase | Elapsed (`s`) | Sensors | Java Heap (`MB` / `%`) | Native (`MB`) | Behavioral Signature |
| :--- | :---: | :---: | :---: | :---: | :--- |
| 1. Baseline | `1–944` | `8` | `100.0–137.7` (`19.5–26.9%`) | `164.4–181.7` | Steady; 1 bump `165.0 MB` (`397 s`). |
| 2. Sensor Join | `975–1187` | `8 -> 9` | `134.9–241.0` (`26.3–47.1%`) | `167.9 -> 207.5 -> 169.2` | Transient `+39.6 MB` native & brief Java bump on 9th sensor (`1066 s`). |
| 3. Steady 9-Sensor | `1217–2496` | `9` | `142.9–173.5` (`27.9–33.9%`) | `170.8–184.5` | Flat `~0.4–0.5 MB/s` sawtooth; native flat `171–173 MB` for 16 min. |
| 4. Pre-Spike | `2527–3596` | `9` | `132.1–202.7` (`25.8–39.6%`) | `179.3–191.1` | Mild `+10 MB` native step. |
| **5. Spike Window** | **`3627–4297`** | **`9`** | **`184.7 -> 359.7` (`70.3%` peak)** | **`179.1 -> 236.4` (`+57.3 MB`)** | **Sustained `8.1 min` plateau (`3810–4297 s`): native pinned `230–236.4 MB`; Java churn `3–4×` (`1.2–3.7 MB/s`), peaks `69.4%` (`4053 s`), `70.3%` (`4176 s`), `70.2%` (`4267 s`), ART GC troughs `45.9%`/`52.2%`/`52.9%`.** |
| 6. Teardown & Tail | `4328–6157` | `9` | `184.3–218.1` (`36.0–42.6%`) | `198.2–207.3` | Instant `-79.6 MB` Java & `-33.6 MB` native drop in 1 tick (`4297 -> 4328 s`); flat for 30.5 min (`+20–28 MB` retained native/Java floor). |

- **Zero Monotonic Leak**: Final 30.5 min are completely flat (`199.6–207.3 MB` native, `184.3–218.1 MB` Java), proving the spike was triggered by an active foreground view (Live Map Tab mounted at `3627 s`, unmounted at `4328 s` via `mapState.showMap && isTabActive` in `SensorGridScreen.kt:1344`), plus non-evicted tile/bitmap caches retained post-unmount.
- **Prior Clean Rides**: `2026-11-21_172909.heap.csv` (`2h 44m`, 6 sensors) stayed flat at `84–88 MB` Java / `78–80 MB` native; `5.0.0-dev-fef45f1e` added Mapsforge offline vector tiles (`ATT-8175`/`8174`/`8173`/`8172`) immediately prior to this ride.

## 2. Verified Production Root Causes
1. **RC-1 (Primary Java Churn + Native Spike) — 60–120 FPS Camera-Animation Recomposition Storm (`ATrainingTrackerMap.kt:248-255`, `MapContentScope.kt:278-293,409`, `MapLayers.kt:136-241`, `MapUtils.kt:398-437`)**:
   - In `FOLLOW_ME`, `followMeController` (`MapBehaviors.kt:415-425`) animates `cameraPositionState` for `400 ms` every `1 s` (~`48` VSync frames/s on Pixel 10).
   - `ATrainingTrackerMap.kt:250` reads `cameraPositionState.position.zoom` directly inside composition. Every animation frame recomposes `ATrainingTrackerMap`, calls `scope.collect(content)` (unconditionally incrementing `contentRevision`), clones 4 lists (`tracks`, `markers.toList()`, `segments`, `routes`), and defeats Compose Strong Skipping for `scope.Render(...)`.
   - Every frame therefore re-runs `ActiveRouteDecorations` (`route.path.windowed(2, step)`), `SegmentDecorations` (`segment.path.windowed(2, 20)` + `calculateOrthogonalLine`), `MarkerLayer`, and `LiveTrackLayer` ~`48×/s`, matching the `1.2–3.7 MB/s` Java churn and Skia/GL native allocation surge until the Map tab unmounts.
2. **RC-2 (1-Hz Native Marker Teardown/Recreation) — `ATrainingTrackerMap.kt:425-434`**:
   - `Marker(state = remember(loc) { MarkerState(position = loc) }, ...)` allocates a new `MarkerState` on every 1-Hz GPS fix instead of mutating position in-place via `rememberUpdatedMarkerState(position = loc)`, forcing Google Maps SDK native marker re-registration every second.
3. **RC-3 (Unreclaimed Tile/Bitmap Caches & Missing Memory-Pressure Callbacks) — `MapsforgeOfflineTileProvider.kt`, `OfflineMapTileProviderManager.kt`, `RadarPassMarkerMath.kt:351`, `MapUtils.kt`, `TrainingApplication.java`**:
   - Disassembly of `mapsforge-map-android:0.25.0` confirms `AndroidTileBitmap`/`AndroidBitmap.destroyBitmap()` pool bitmaps via `SoftReference`, while `OfflineMapTileProviderManager` retains a `16 MiB` PNG LRU (`ByteBoundedTileLruCache`) and `MapUtils`/`RadarPassMarkerIconCache` retain descriptors indefinitely with **0** `onTrimMemory`/`onLowMemory` handlers app-wide.
   - **Critical Mapsforge Safety Constraint**: Bytecode of `AndroidGraphicFactory.clearResourceMemoryCache()` shows it calls `Bitmap.recycle()` on `RESOURCE_BITMAPS` to which a live `RenderThemeFuture` (`Symbol.getBitmap()` / `Area.renderWay()`) holds strong references without `isRecycled()` checks. Therefore, live `trimMemory(level)` MUST evict ONLY `tileCache.evictAll()` (plus `MapUtils`/`RadarPassMarkerIconCache`), and `AndroidGraphicFactory.clearResourceMemoryCache()` MUST ONLY be called when no live `RenderThemeFuture` exists (`close()` under `stateLock.write` after `previous.close()`, or when `activeEngine == null && installedMapCount == 0`).
4. **RC-4 (Secondary 1-Hz Root Cockpit Recomposition) — `TrackingTabsScreen.kt:379,397-418` & `LiveSegmentsRepository.kt:461-475`**:
   - `TrackingTabsScreen` collects `trackingTabsViewModel.liveSegments.collectAsState()` at root scope solely to trigger `batterySaverController.onWakeupEvent()` (`:416`) on transitions to `APPROACHING`/`ON_SEGMENT`/`FINISHED`, recomposing the root cockpit at `1 Hz` (bypassing `REQ-UI-2800.4` isolation).
5. **RC-5 (Watchdog Sawtooth Blind Spot) — `DebugHeapWatchdog.kt:296-306`**:
   - Requiring 2 *consecutive* `>= 70%` ticks and resetting to `0` on any GC trough missed `69.4%` (`4053 s`) -> `45.9%` -> `70.3%` (`4176 s`) -> `52.2%` -> `70.2%` (`4267 s`), yielding `0` `.hprof` dumps.
- **Ruled Out (Verified Bounded)**: `UnicycleOdometryEkf`, `PolarOfflineGattCoordinator`, `Polar/SmartphoneRawTelemetryRecorder`, `HrvRollingEngine`, `LiveSparklineBuffer`, `CyclingPowerMetricsDevice`, `SnapshotChunkedList`, `TrackerService`.

## 3. Chesterton's Fence Audit
- **`REQ-STB-022.3` (`ATT-9352`)**: Adding a bounded 10-sample (`5 min`) sawtooth rule (`>= 3` samples `>= 68%` with triggering sample `>= 70%`, cleared on all 4 reset paths) preserves `TST-STB-022.3` (2-spike-with-trough stays `0` dumps) while catching GC-sawtooth spikes.
- **`REQ-MAP-051` / `REQ-MAP-071.2` / `REQ-UI-2793`**: Preserves singleton referential stability (`===`) of `MapsforgeOfflineTileProvider`, never recycles live `RenderThemeFuture` `RESOURCE_BITMAPS` or bitmaps passed to `BitmapDescriptorFactory.fromBitmap()`, and keeps `contentRevision` updates on genuine caller recompositions.
- **`REQ-UI-2800.4` (`ATT-8126`)**: Isolating `liveSegments` wakeup into `ObserveLiveSegmentWakeup` restores root Cockpit isolation while keeping `TrackingTabsScreen.kt <= 1,500` LoC (`1,476` current).

## Change-Request Impact Analysis
- **Requirements Impact**: Adds net-new `REQ-STB-027` (`REQ-STB-027.1`–`.5`) in `docs/requirements/req_process_stability_part2.md` & `TST-STB-027` in `docs/tests/tst_process_stability_part2.md`. **SYS.2/SYS.3 Impact**: None — `REQ-STB-027` is `Derived (SW-only)` enforcing `SYSREQ-TRK-001`, `SYSREQ-TRK-003`, `SYSREQ-TRK-010`. **Localization Parity**: `N/A - no UI strings`.
- **Architecture Impact**: No new module/layer boundaries. Adds Kotlin `MapMemoryTrimHelper` dispatched from `TrainingApplication.onTrimMemory`/`onLowMemory` -> `OfflineMapTileProviderManager` / `MapsforgeOfflineTileProvider` / `MapUtils` / `RadarPassMarkerIconCache` (`RadarPassMarkerMath.kt:351`), avoiding Java-to-Kotlin `internal` Release mangling. Updates `docs/architecture.md` memory-budget table in Stage 4/5. `TrackingTabsScreen.kt <= 1,500` and `TrainingApplication.java <= 2,050` LoC strictly preserved.
- **Verification Impact & Test Surface**: Adds behavioral JVM/Robolectric/Compose regression tests (`MapMemoryChurnAndZoomIsolationTest.kt`, `MapsforgeOfflineTileProviderTest.kt`, `MapMemoryTrimHelperTest.kt`, `TrackingTabsScreenWakeupIsolationTest.kt`, `DebugHeapWatchdogTest.kt`) plus `ArchitectureConformanceContractTest.kt`; zero source-text UI greps (`Coding Standards §5.4`).
- **Risks & Mitigations**: (1) Mapsforge `RESOURCE_BITMAPS` recycled while `RenderThemeFuture` is live -> strictly forbid `AndroidGraphicFactory.clearResourceMemoryCache()` when `activeEngine != null`; call ONLY after `previous.close()` in `close()` or when `activeEngine == null && installedMapCount == 0`. (2) Never recycle bitmaps passed to `BitmapDescriptorFactory.fromBitmap()`. (3) Java calling Kotlin `internal` methods -> route through Kotlin `MapMemoryTrimHelper` `@JvmStatic` facade.
