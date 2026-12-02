# Stage 3 Implementation Plan: `ATT-9851`

**Ticket**: `ATT-9851` (`5 SP`, `tier-a`) | **Requirements**: `REQ-MAP-078`, `REQ-MAP-071.5` | **Tests**: `TST-MAP-078` | **Base**: `sprint/2026-12-02_01_Früh` (`eb646911`) | **Target Release**: `V5.0.0`

## 1. SWE.2 Architectural Decomposition, Reusable `ATT-9852` API & LoC Budgets (`REQ-PRO-129.2`)
- **Pure-Kotlin Projection (`ui/map/offline/OfflineOsmPreviewProjection.kt`)**:
  - `data class OfflineOsmPreviewTilePlacement(val x: Int, val y: Int, val zoom: Int, val dstLeftPx: Int, val dstTopPx: Int, val dstWidthPx: Int, val dstHeightPx: Int)`
  - `@Immutable data class OfflineOsmPreviewViewport(val centerLat: Double, val centerLon: Double, val continuousZoom: Double, val tileZoom: Int, val widthPx: Int, val heightPx: Int, val density: Float, val tiles: List<OfflineOsmPreviewTilePlacement>)`: exposes `project(latLng: LatLng): Offset` (shortest antimeridian world-X delta) and `metersToCanvasRadiusPx(latDeg: Double, radiusMeters: Double): Float` (`ATT-9852` `KnownLocationsScreen` geofence circle!).
  - `object OfflineOsmPreviewProjection`: `latLngToWorldPixel(lat, lon, zoom, density)`, `computeViewportForBounds(bounds, widthPx, heightPx, paddingPx, density, minZoom = 1f, maxZoom = 17f)`, `computeViewportForCenterZoom(center, zoom, widthPx, heightPx, density)`. Uses `tileDisplayPx = 256.0 * safeDensity`, clamps lat to `±85.05112878°`, single-point `zoom = 15f`, gapless `floor(left)..floor(nextLeft)` tile rects, and hard-caps `tiles.size <= 16` via zoom step-down.
- **Generation-Fenced Decoded `RGB_565` Bitmap LRU (`ui/map/offline/OfflineOsmPreviewTileCache.kt`)**:
  - `internal class ByteBoundedDecodedTileLru<T>(val maxBytes: Int)` (pure-JVM `LinkedHashMap(accessOrder = true)`, `@Synchronized`, `activeRevision` fencing: bumping revision evicts stale entries atomically; entries tagged with `revision` cannot pollute a newer revision; NEVER calls `bitmap.recycle()`).
  - `object OfflineOsmPreviewTileCache`: `computeMaxBytes(memoryClassMb, isLowRamDevice)` -> `4 MiB` on low-RAM / `memoryClass < 256`, `8 MiB` on standard/HiDPI (`<= 8 MiB` hard ceiling); decodes PNG bytes via `BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }` (`128 KiB` at `256²`, `512 KiB` at `512²`). Wired into `MapMemoryTrimHelper.trimMemory(level)` / `onLowMemory()` AND `OfflineMapTileProviderManager.reload(...)` / `resetForTesting(...)`.
- **Reusable Zero-OpenGL Preview Composable (`ui/map/offline/OfflineOsmPreviewCanvas.kt`)**:
  - Public API directly reusable by `PathPreviewMap` AND `ATT-9852` (`PeriodSummaryCard`, `KnownLocationsScreen`):
    ```kotlin
    @Composable fun OfflineOsmPreviewCanvas(
        viewport: OfflineOsmPreviewViewport?,
        provider: MapsforgeOfflineTileProvider,
        providerRevision: Long,
        isDark: Boolean,
        modifier: Modifier = Modifier,
        polylines: List<PreviewPolyline> = emptyList(),
        markers: List<OfflineOsmPreviewMarker> = emptyList(),
        showAttribution: Boolean = true,
        onMapClick: (() -> Unit)? = null,
        onMapLongClick: (() -> Unit)? = null,
        onAllTilesUnsupported: (() -> Unit)? = null,
        tileDispatcher: CoroutineDispatcher = OFFLINE_PREVIEW_TILE_DISPATCHER,
        overlayContent: (DrawScope.(OfflineOsmPreviewViewport) -> Unit)? = null
    )
    ```
  - Concurrency: `OFFLINE_PREVIEW_TILE_DISPATCHER = Dispatchers.IO.limitedParallelism(2)`. Serves LRU hits synchronously on Frame 0; decodes misses inside `LaunchedEffect(viewport, provider, providerRevision, isDark)` checking `ensureActive()` before/after each `provider.supportsTile` + `provider.getTile` + `decodeByteArray`. If `viewport.tiles.isNotEmpty()` and `0` tiles report `supportsTile == true`, invokes `onAllTilesUnsupported?.invoke()`.
- **Shared Marker Bitmap Helper (`MapUtils.kt`) & `PathPreviewMap.kt` Wiring**:
  - Extract `createSensorMarkerBitmap(context, iconResId, pinColor, iconColor): Bitmap` in `MapUtils.kt` (reused by `createSensorMarker` + tiny bounded `ImageBitmap` marker cache in `OfflineOsmPreviewCanvas` so Start/End/Apex/Scissors/Move-Boundary pins match Google Lite Mode 1:1; vector circle fallback when drawables unavailable).
  - In `PathPreviewMap.kt` (outside `LocalInspectionMode`): observe `rememberOfflineBaseMapState` (`targetBounds = resolvedBounds`, sampled `targetPoints`, `checkTargetCoverage = true`, `coveredWhenNoTargetGeometry = false`). Track `borderFallbackKey = Pair(resolvedBounds, offlineState.providerRevision)` so if `onAllTilesUnsupported` fires on a rectangular `.map` overhang, `PathPreviewMap` falls back cleanly to `PathPreviewLiveMap` (`READY`) or `PathPreviewInspectionCanvas` (`UNAVAILABLE`/`WARMING_UP`). Zero signature changes across all 9 callers!

| Target Production File | Role / Key Symbols | Current -> Target LoC Budget |
| :--- | :--- | :---: |
| `OfflineOsmPreviewProjection.kt` *(new)* | `OfflineOsmPreviewViewport`, `OfflineOsmPreviewTilePlacement`, `OfflineOsmPreviewProjection` | `0 -> <= 260 / 1,500` |
| `OfflineOsmPreviewTileCache.kt` *(new)* | `ByteBoundedDecodedTileLru`, `OfflineOsmPreviewTileCache` (`4–8 MiB` `RGB_565` LRU) | `0 -> <= 180 / 1,500` |
| `OfflineOsmPreviewCanvas.kt` *(new)* | `OfflineOsmPreviewCanvas`, `OfflineOsmPreviewMarker`, bounded async stitching, `@Preview`s | `0 -> <= 380 / 1,500` |
| `MapsforgeOfflineTileProvider.kt` | Add public `supportsTile(x, y, zoom): Boolean` under `stateLock.read` | `729 -> <= 745 / 1,500` |
| `OfflineMapTileProviderManager.kt` | Evict `OfflineOsmPreviewTileCache` on `reload()` & `resetForTesting()` | `298 -> <= 310 / 1,500` |
| `MapMemoryTrimHelper.kt` | Evict `OfflineOsmPreviewTileCache` in `trimMemory(level)` & `onLowMemory()` | `75 -> <= 85 / 1,500` |
| `MapUtils.kt` | Extract `createSensorMarkerBitmap(...)` reused by `createSensorMarker` | `604 -> <= 620 / 1,500` |
| `PathPreviewMap.kt` | Route covered `OFFLINE_OSM` to `OfflineOsmPreviewCanvas` + border-miss fallback | `832 -> <= 920 / 1,500` |

## 2. UI Consistency (`docs/design_guidelines.md`)
- Uses strictly theme tokens (`TTColor.DarkMapCanvas`, `MaterialTheme.colorScheme.surfaceContainerLow`, `TTColor.StartPoint`, `TTColor.EndPoint`, `TTColor.ApexPoint` — `0` inline `Color(0x...)`). Reuses `OfflineOsmAttributionBadge` (`Alignment.BottomEnd`, `6.dp` padding, single-line ellipsis safe on narrow `WorkoutClusterComponents` thumbnails). Multi-state `@Preview`s cover Light, Dark, and AMOLED themes (`§4`). No new dialogs, buttons, or strings (`0` `strings*.xml` edits).

## 3. Atomic Implementation Steps (Execute Strictly After Gate 3 `PASS`)
1. **Step 1 — Gate 3 Verification (`Rule 4.1`)**: Run `python3 /home/rainer/AndroidStudioProjects/aTrainingTracker/tools/jira_util.py check-gate ATT-10000` and verify exit `0` (`GATE_PASSED`) before touching `app/src/`.
2. **Step 2 — Core Engine & Cache (`REQ-MAP-078.1`..`.3`)**: Add `MapsforgeOfflineTileProvider.supportsTile(...)`, create `OfflineOsmPreviewProjection.kt` and `OfflineOsmPreviewTileCache.kt`, and wire cache eviction into `OfflineMapTileProviderManager.kt` and `MapMemoryTrimHelper.kt`.
3. **Step 3 — Reusable Canvas & `PathPreviewMap` Reachability (`REQ-MAP-078.4`..`.5`, `Rule 81`)**: Extract `createSensorMarkerBitmap` in `MapUtils.kt`, create `OfflineOsmPreviewCanvas.kt` (with Light/Dark/AMOLED `@Preview`s), and wire `PathPreviewMap.kt` (automatically reaching all 9 production callers: Workout List, Races & Epics, Favorite Routes/Clusters, Cluster Split, Routes, Crop, Lap Create/Move, Import).
4. **Step 4 — Unit & Behavioral Compose Tests (`TST-MAP-078.1`..`.4`)**: Author `OfflineOsmPreviewProjectionAndCacheTest.kt` and `OfflineOsmPreviewCanvasComposeTest.kt`, and extend `PathPreviewMapOfflineInvariantTest.kt`, `MapMemoryTrimHelperTest.kt`, and `MapsforgeOfflineTileProviderTest.kt`.
5. **Step 5 — SWE.2 `docs/architecture.md` Sync, Tier-1 Tests, Emulator Visual Check & Stage 5 (`Rule 8.5`, `Rule 8.8`)**: Register `OfflineOsmPreviewProjection`, `OfflineOsmPreviewTileCache`, and `OfflineOsmPreviewCanvas` in `docs/architecture.md` §2 (`Maps, Polylines & Navigation`), run Tier-1 tests + `:app:detekt` + live `emulator-5554` Light & Dark screenshot inspection (`monaco.map` covered vs uncovered fallback), run `tools/auto_gate.py --ticket ATT-9851 --tier tier-a --write-bundle --advance-jira`, promote `REQ-MAP-078`/`TST-MAP-078` to `[Verified]`, and author `docs/engineering/walkthroughs/ATT-9851_walkthrough.md`.

## 4. Invariants, Verification Commands & Rollback
- **Invariants**: Zero OpenGL `GoogleMap` in `OFFLINE_OSM` covered previews; strict `liteMode(true)` on Google/uncovered fallbacks (`REQ-STB-010`, `REQ-MAP-071.5`); `[4, 8] MiB` `RGB_565` LRU with zero `.recycle()`; structured scroll cancellation; zero white flash; `WorkoutLapsIconContractTest` & `GoogleMapsAvailabilityGuardComposeTest` preserved; `0` Detekt/compiler warnings; `0` DB/`strings*.xml` edits.
- **Stage 4/5 Verification Commands** (`--verify-warm`, NEVER `--rerun-tasks`):
  - `python3 tools/parallel_sprint_lock.py --verify-warm --ref feature/ATT-9851 -- ./gradlew :app:testDebugUnitTest --rerun --tests "*OfflineOsmPreview*" --tests "*PathPreviewMap*" --tests "*MapsforgeOfflineTileProviderTest*" --tests "*MapMemoryTrimHelperTest*" --tests "*SecondaryInteractiveMapsOfflineOsmTest*" --tests "*GoogleMapsAvailabilityGuardComposeTest*" --tests "*WorkoutLapsIconContractTest*" --tests "*MapPreviewLiteModeTest*" --tests "*DarkMap*" --tests "*ThemeColorCentralizationAuditTest*" --tests "*ArchitectureConformanceContractTest*"`
  - `python3 tools/auto_gate.py --ticket ATT-9851 --tier tier-a --write-bundle --advance-jira`
- **Rollback**: Single atomic `git revert` on `feature/ATT-9851`; zero DB migration, API, or localization rollback risk.
