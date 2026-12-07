# Weekly Dual-Vendor Code & Architecture Review: `ui/map/` (`2026-KW50`)

**Document ID**: `DOC-REV-CODE-2026-12-07-UIMAP`  
**Version**: `1.0.0`  
**Status**: Reviewed  
**Approver**: Pending PO Sign-Off  

- **Date**: `2026-12-07`
- **Governing Ticket**: [ATT-10183](https://rainerblind.atlassian.net/browse/ATT-10183) (*[Verbesserung] Dual-Vendor Gemini and Claude Code Review - ui/map/ (2026-KW50)*, Epic `ATT-232`, `tier-b`, `2 SP`)
- **Standard**: ASPICE 4.0 `SWE.2`, `SWE.3.BP4`, `SWE.4.BP2`, `SUP.1.BP1/BP3` | **Requirement**: `REQ-PRO-095`
- **Audited Subsystems**:
  - `app/src/main/java/com/atrainingtracker/trainingtracker/ui/map/` (top-level: **48 files, 24,107 LoC**)
  - `app/src/main/java/com/atrainingtracker/trainingtracker/ui/map/offline/` (**33 files, 18,859 LoC**)
  - **Total Production Audited**: **81 / 81 files (`42,966 LoC`)** + **146 / 146 direct unit test files (`43,534 LoC`)** + recent 20 commits (`aa50817e..164961b8`)
- **Audited Commit SHA**: `6d69ed70` (`sprint/2026-12-07_01_Früh`; zero `ui/map/` production/test diff vs. prior Schicht snapshot `dd3c4539`)
- **Gemini Model**: `Google Gemini 4 Neon (High)` (`gemini-4-neon-high`)
- **Claude Model**: `PENDING / EXTERNAL HANDOFF REQUIRED (claude-opus-5-5-high probe 9df38fd0-72b6-4270-b013-a98502107de8 stalled at step_index=0 >10m despite 100% quota)`
- **Review Status**: **`PENDING / EXTERNAL HANDOFF REQUIRED`** (`Rule 3.5` / `ATT-8426` / `ATT-10095`)

---

## 1. Dual-Vendor Provenance & Claude Non-Simulation Protocol (`Rule 3.5` / `ATT-8426` / `ATT-10095`)

| Pass | Vendor | Model | Status | Verifiable Provenance |
| :--- | :--- | :--- | :--- | :--- |
| **Pass A (Blind Audit)** | Google | **Gemini 4 Neon High** (`gemini-4-neon-high`) | `COMPLETED` | Lane 2 Author (`--as agent1`), carried over from Schicht `2026-12-06_03_Nacht` (`dd3c4539`) and verified against `sprint/2026-12-07_01_Früh` (`6d69ed70`, conversation `e3d5982f-bb31-4d48-a103-415aff0f217e`). Complete 100% file-by-file blind audit of all **81 / 81** production files (`42,966 LoC`) and automated + targeted inspection of all **146 / 146** direct unit test files (`43,534 LoC`), yielding **27** code-grounded findings (`G-01`..`G-27`: `10 Critical`, `15 Major`, `2 Minor`) grouped into **7** deduplicated Product Backlog tickets (`ATT-10232`..`ATT-10238`). |
| **Pass B (Independent Audit)** | Anthropic | **Claude Opus 5.5 High** (`claude-opus-5-5-high` / `MODEL_PLACEHOLDER_M402`) | **`PENDING / EXTERNAL HANDOFF REQUIRED`** | Coordinator spawned a fresh live blind Anthropic Claude Opus 5.5 High probe (`9df38fd0-72b6-4270-b013-a98502107de8`) at `2026-12-07T06:17:37Z` (`07:17:37 CET`) targeting `scratch/ATT-10183_claude_blind_review.md` (following prior Schicht-515 stalled probes `M402 5ccb7bb6` & `M405 42580ee8`). Verified at `07:28:47 CET` (`11 min 10 s` elapsed): `transcript.jsonl` remained at `1` line (`step_index=0`, zero assistant steps, target file absent) despite `100%` weekly quota (sustained upstream Anthropic outage `RISK-011`). Per `Rule 3.5`, `ATT-8426`, and `ATT-10095`, **zero** Claude findings were simulated or fabricated, and status is truthfully recorded as **`PENDING / EXTERNAL HANDOFF REQUIRED`** (NOT `AUDITED_GEMINI_ONLY`, which is reserved strictly for verified `0%` Claude quota exhaustion). |

> **Severity Conflict Adjudication (`C49-10` / `ATT-10131`)**: Zero cross-vendor severity conflicts occurred because Pass B (Anthropic Claude) did not produce findings due to the sustained `RISK-011` upstream outage (`PENDING / EXTERNAL HANDOFF REQUIRED`). All 27 Gemini findings (`10 Critical`, `15 Major`, `2 Minor`) carry explicit impact/severity rationales below and will be cross-adjudicated once an external Claude pass is attached.

---

## 2. Audited Scope, Static Analysis Baselines & Test Evidence (`2026-KW50`)

### 2.1 Audited Production File Inventory (`81` Production Files, `42,966 LoC`)
- **Top-level `ui/map/` (`48` files, `24,107 LoC`)**: `TelemetryMetricGraph.kt` (1,798), `MapDetailLayout.kt` (1,433), `ElevationProfile.kt` (1,368), `MapScreenWithTrack.kt` (1,034), `PathPreviewMap.kt` (1,001), `RadarPassMarkerMath.kt` (926), `WorkoutPhotoMapLayer.kt` (863), `MapLayers.kt` (845), `MapContentScope.kt` (759), `MapModels.kt` (755), `TelemetryZoneMath.kt` (754), `WorkoutShareBottomSheet.kt` (730), `TelemetryChartCacheHelpers.kt` (690), `ActivityCarriageSyncBar.kt` (662), `MapUtils.kt` (641), `TrackOnMapAftermathViewModel.kt` (616), `TelemetryOverlayComponents.kt` (600), `TelemetryChartStack.kt` (591), `WorkoutPauseMapLayer.kt` (572), `ATrainingTrackerMap.kt` (551), `TelemetryMetricUtils.kt` (542), `MapBehaviors.kt` (527), `PolylineHeatmapTileProvider.kt` (484), `TelemetryChartCanvasHelpers.kt` (461), `GoogleMapsAvailabilityGuard.kt` (420), `TelemetryChartGestures.kt` (380), `TelemetryChartsConfigSheet.kt` (344), `ElevationProfileZoomMath.kt` (338), `FullScreenWorkoutScrubberModels.kt` (338), `RunningDynamicsChartMath.kt` (331), `DarkMapStyle.kt` (259), `MapFragmentWithTrackViewModel.kt` (259), `ElevationProfilePathSanitizer.kt` (233), `WorkoutMapLayerModels.kt` (222), `ElevationProfileDrawHelpers.kt` (193), `ElevationSmoothingMath.kt` (185), `ElevationProfileOverlayComponents.kt` (174), `MapInitialLocationResolver.kt` (173), `MapCameraPersistence.kt` (170), `LapSegmentUtils.kt` (156), `CleanupMapView.kt` (134), `TelemetryChartOrder.kt` (118), `ThermalColorLut.kt` (112), `ProfileDomainMath.kt` (99), `MapMemoryTrimHelper.kt` (83), `MapDetailViewportMath.kt` (76), `ChartGestureDisambiguator.kt` (61), `GeneralMapLayer.kt` (46).
- **`ui/map/offline/` (`33` files, `18,859 LoC`)**: `OfflineRouteCoverageBanner.kt` (1,487), `OfflineMapCatalog.kt` (1,475), `OfflineMapDownloadWorker.kt` (1,469), `OfflineMapsScreen.kt` (1,190), `OfflineMapDirectoryBrowser.kt` (961), `OfflineMapsViewModel.kt` (898), `OfflineMapLayerSwitcher.kt` (897), `OfflineDemDownloadWorker.kt` (880), `OfflineMapTileIndexReader.kt` (869), `MapsforgeOfflineTileProvider.kt` (855), `OfflineRouteCoverageChecker.kt` (770), `OfflineMapsCatalogComponents.kt` (753), `OfflineMapZipExtractor.kt` (614), `OfflineMapTileProviderManager.kt` (593), `OfflineDemSection.kt` (591), `OfflineOsmPreviewCanvas.kt` (498), `OfflineBaseMapHelper.kt` (495), `OfflineMapPreferences.kt` (404), `OfflineMapDownloadQueue.kt` (398), `OfflineMapThemeResolver.kt` (313), `OfflineMapThemeManager.kt` (307), `OfflineMapPartialDownloadStore.kt` (304), `OfflineMapCatalogPolygons.kt` (269), `OfflineOsmPreviewProjection.kt` (258), `OfflineMapStorage.kt` (228), `OfflineMapHeaderParser.kt` (191), `OfflineMapRepository.kt` (189), `OfflineOsmPreviewTileCache.kt` (182), `OfflineHillshadingConfigFactory.kt` (168), `OfflineOsmAttributionBadge.kt` (110), `OfflineMapRenderTheme.kt` (101), `OfflineMapGraphicInitializer.kt` (94), `MapBaseSource.kt` (48).
- **Recent Delta Commits (`20` commits `aa50817e..164961b8`)**: `ATT-10074` (Stop and Trim map preview fix), `ATT-10120` (Bad Brambach / Kapellenberg border polygon), `ATT-10047` (Skadi SRTM1 `.hgt.gz` DEM downloads & 3D hillshading), `ATT-10118` (KW49 full test/static baseline), `ATT-10053` (sport-specific Offline OSM render theme hierarchy), `ATT-10013` (Running Dynamics 5-tier form band colors), `ATT-10043` (Offline Map Styles dropdown spacing), `ATT-10045` (Freizeitkarte contour `.map.zip` packs), `ATT-10046` (offline `.hgt` DEM packs), `ATT-10048` (manual `.map`/custom theme import removal), `ATT-10040` (catalog border z14 guard), `ATT-10033` (muted Mapsforge theme for period/heatmap maps), `ATT-10019` (Strava segment X-Ray z-index sandwich), `ATT-9905` (photo thumbnail markers on full-screen map), `ATT-9865` (bundled presets & `.zip` theme packages), `ATT-9864` (live WorkManager banner state), `ATT-9863` (Mapsforge `.map` tile-index coverage check), `ATT-9852` (Offline OSM previews in list cards).

### 2.2 Static Analysis Baselines, Safety Linters & KW49/KW50 Test Evidence
- **Automated Safety Linters (`tools/lint_*.py`, `check_secrets_hygiene.py`)**:
  - `lint_cursor_safety.py`: **PASS**
  - `lint_lifecycle_safety.py`: **PASS**
  - `lint_safe_enum.py`: **PASS**
  - `check_secrets_hygiene.py`: **PASS** (`13,131` tracked files clean)
- **Static Analysis Baselines (Exact Slice Counts — Lock-Considerate Baseline Audit)**:
  - **`app/detekt-baseline.xml`**: **875 / 8,168** entries (**`10.7%`** of repo-wide Detekt debt) across `ui/map/` Kotlin files (`MagicNumber`: 446, `MaxLineLength`: 150, `ReturnCount`: 80, `LongMethod`: 51, `CyclomaticComplexMethod`: 46, `ComplexCondition`: 27, `NestedBlockDepth`: 16, `TooGenericExceptionCaught`: 16, `LoopWithTooManyJumpStatements`: 11, `WildcardImport`: 10, `LongParameterList`: 9, `MatchingDeclarationName`: 4, `SwallowedException`: 4, `LargeClass`: 2, `ForbiddenComment`: 1, `ThrowsCount`: 1, `UnusedPrivateProperty`: 1). Top hotspots: `ElevationProfile.kt` (80), `TelemetryMetricGraph.kt` (63), `ElevationProfileZoomMath.kt` (60), `PolylineHeatmapTileProvider.kt` (57), `MapUtils.kt` (52), `MapBehaviors.kt` (36), `MapDetailLayout.kt` (35), `TelemetryZoneMath.kt` (32), `ActivityCarriageSyncBar.kt` (32), `OfflineMapDownloadWorker.kt` (31), `TelemetryChartCacheHelpers.kt` (30), `MapScreenWithTrack.kt` (26), `OfflineMapDirectoryBrowser.kt` (20), `MapContentScope.kt` (19), `MapLayers.kt` (19).
  - **`app/lint-baseline.xml`**: **0 / 128** entries in `ui/map/`.
  - **`app/pmd-baseline.xml`**: **0 / 62** entries in `ui/map/` (all 81 production files are Kotlin).
- **KW49 Global Test & Kover Baseline (`docs/engineering/test_evidence/weekly_2026_KW49.md` / `.json`, `2026-12-05`)**:
  - Global unit suite: **9,762 / 9,762 PASS** (`0` failures, `0` errors, `0` skipped); global Kover: **`89.34%` Line / `69.67%` Branch**.
  - **Kover Governance Blindspot (`G-26`)**: `ui/map/` is NOT gated in `critical_packages` in `weekly_2026_KW49.json` (only `tracker`, `filters`, `devices`/`sensor` are gated).
- **Direct Slice Verification (`--verify-warm` Targeted Unit Tests on `sprint/2026-12-07_01_Früh` at `6d69ed70`)**:
  - Command: `python3 tools/parallel_sprint_lock.py --verify-warm --ref sprint/2026-12-07_01_Früh -- ./gradlew :app:testDebugUnitTest --rerun --tests "com.atrainingtracker.trainingtracker.ui.map.*" --max-workers=2`
  - Result: **PASS — 146 suites, 974 / 974 tests passed** (`0` failures, `0` errors, `0` skipped; `BUILD SUCCESSFUL in 2m 30s`: top-level `ui/map/` `124` suites / `747` tests + `ui/map/offline/` `22` suites / `227` tests).

---

## 3. Independent Vendor Findings Summary

### 3.1 Google Gemini Findings (`gemini-4-neon-high`) — **27 Findings (`10 Critical`, `15 Major`, `2 Minor`)**

#### Cluster 1 — Offline Maps Storage Integrity, Download Reliability, Redirect Security & Mapsforge Resource Safety (`ATT-10232`)

- **`G-01` [Critical] — `OfflineMapPreferences` Cold-Write Hydration Wipe**:
  - **Files**: `offline/OfflineMapPreferences.kt:175-203, :253-265`
  - **Details**: `setBaseSource()`, `setWifiOnlyDownloads()`, and `setHillshadingEnabled()` set `hydratedFromDisk = true` without first calling `ensureHydratedLocked(context)`. When any setter runs before a read on cold process start, all other persisted offline-map preferences (`renderTheme`, `bSportRenderThemes`, `unavailableDemTiles`) silently remain at defaults for the entire process lifetime.
- **`G-02` [Critical] — `OfflineMapDownloadWorker` Chunked HTTP-200 Truncation & Deletion**:
  - **Files**: `offline/OfflineMapDownloadWorker.kt:1263-1265, :1366-1372`
  - **Details**: When an HTTP 200 mirror response omits `Content-Length` (chunked transfer encoding), `totalBytes` falls back to catalog `approxSizeMb * 1 MiB`. At EOF, the strict `bytesDownloaded != totalBytes` check fails with `ERR_TRUNCATED_DOWNLOAD` and deletes the legitimately completed `.map` download.
- **`G-03` [Critical] — Destructive Fallback File Replace, Completed `.part` Deletion, ZIP Trailing Drain DoS & Queue Lock IPC**:
  - **Files**: `offline/OfflineMapRepository.kt:128-154`, `offline/OfflineMapPartialDownloadStore.kt:158-169`, `offline/OfflineMapZipExtractor.kt:249-273, :524-530`, `offline/OfflineMapDownloadQueue.kt:256-271`
  - **Details**: `atomicReplaceFile()` and `writeMeta()` delete an existing valid `targetFile` before attempting fallback copy (causing permanent data loss on `ENOSPC`/`IOException`). `OfflineMapZipExtractor` deletes a completed ~1.7 GB `.part` file on transient `onAtomicInstall` failure and continues draining trailing ZIP entries after extracting the target `.map` (zip-bomb CPU/I/O DoS vector). `OfflineMapDownloadQueue.promoteNextLocked()` drops pending regions if `onStartNext` transiently returns `null` and holds `synchronized(this)` across WorkManager IPC.
- **`G-04` [Major / Security] — Redirect Host Allowlist Bypass on Offline Map & DEM Mirrors**:
  - **Files**: `offline/OfflineMapDownloadWorker.kt:425-431`, `offline/OfflineDemDownloadWorker.kt:279-293`, `offline/OfflineMapDirectoryBrowser.kt:718-720`
  - **Details**: Redirect chains validate `allHopsHttps`, but do not verify that intermediate/final redirect target hosts remain within the trusted mirror host allowlist (allowing a compromised mirror or open redirect to steer downloads to an arbitrary HTTPS host).
- **`G-05` [Major] — Swallowed `CancellationException` & `Throwable` in Offline Workers and ViewModel**:
  - **Files**: `offline/OfflineMapDownloadWorker.kt:1439-1455`, `offline/OfflineDemDownloadWorker.kt:688-696`, `offline/OfflineMapsViewModel.kt:416, :517, :569`
  - **Details**: Coroutine workers and `OfflineMapsViewModel` catch `CancellationException` or broad `Throwable` without rethrowing `CancellationException` or JVM `Error`, breaking structured concurrency cancellation semantics.
- **`G-06` [Major] — Mapsforge FD Leak on Init Error, Muted Dark-Mode Reload Drift, Polar Mercator IAE & Sticky Theme Fallback**:
  - **Files**: `offline/MapsforgeOfflineTileProvider.kt:220-236`, `offline/OfflineMapTileProviderManager.kt:188, :390-398`, `offline/OfflineMapTileIndexReader.kt:55-56, :739-740`, `offline/OfflineMapThemeResolver.kt:203-214`
  - **Details**: `MapsforgeOfflineTileProvider` leaks `multiStore` file descriptors if render-theme or graphic initialization throws before `createDatabaseRendererOrCleanup()`. `OfflineMapTileProviderManager` omits `isDark = lastObservedMutedDarkMode` on muted reload. `OfflineMapTileIndexReader` omits the `±85.05112878°` Web Mercator latitude clamp (throwing `IllegalArgumentException` on polar coordinates). `OfflineMapThemeResolver` permanently caches fallback `UNKNOWN`/`null` after a transient `SportTypesRepository` failure.
- **Remediation**: `ATT-10232` (`Bug`, `tier-a`, `3 SP`, Epic `ATT-8171`; cross-ref `ATT-10169`, `ATT-10054`, `ATT-10055`, `ATT-10166`, `ATT-10227`).

#### Cluster 2 — Main-Thread Blocking Disk / SQLite I/O & Lock Contention in Compose Entrypoints (`ATT-10233`)

- **`G-07` [Critical] — Synchronous Mapsforge Cold-Start File Scan, Header Parse & `stateLock.read` Contention on Main Thread**:
  - **Files**: `offline/OfflineBaseMapHelper.kt:322-329, :398, :421`, `offline/OfflineRouteCoverageBanner.kt:436-438`, `offline/OfflineMapTileProviderManager.kt:125-160`
  - **Details**: `OfflineBaseMapHelper` and `OfflineRouteCoverageBanner` invoke `OfflineMapTileProviderManager.getOrCreateProvider()`/`observeRevision()` synchronously inside Compose `remember {}` on the Main Thread. Cold-start `getOrCreateStandardProvider()` acquires `synchronized(this)`, scans all `.map` files, parses binary headers, scans DEM tiles, opens `MultiMapDataStore`, and parses XML render themes directly on the UI thread (jank/ANR risk violating `REQ-NFR-018`). `OfflineBaseMapHelper` further contends on `stateLock.read` inside `derivedStateOf` during background `reload()`.
- **`G-08` [Critical] — Synchronous SQLite Queries inside `ATrainingTrackerMap` Compose `remember {}`**:
  - **Files**: `ATrainingTrackerMap.kt:286-289`
  - **Details**: `MapInitialLocationResolver.resolveInitialLocation()` executes synchronously inside `remember(context, restoredCameraState)` on the Main Thread, triggering `KnownLocationsRepository` and `WorkoutRepository.allWorkoutStartLocations` SQLite queries on the UI thread during initial composition.
- **`G-09` [Major] — Main-Thread Disk Deletion, WorkManager IPC & Unobserved/One-Shot Offline Map Checks**:
  - **Files**: `offline/OfflineMapDownloadWorker.kt:1009-1017`, `offline/OfflineMapLayerSwitcher.kt:746-751`, `offline/OfflineMapsViewModel.kt:693-724`, `offline/OfflineRouteCoverageBanner.kt:405-407, :1299-1307`
  - **Details**: `observeDownloads()` invokes `reconcileQueueWithWorkInfos()` inside `Flow.combine` on the collector thread (Compose Main Thread), performing disk deletion and `WorkManager.enqueueUniqueWork()` on the UI thread. `OfflineMapLayerSwitcher` scans installed maps/DEMs synchronously in `remember` without observing revisions. `OfflineMapsViewModel` and `OfflineRouteCoverageBanner` call enqueue/cancel synchronously on Main Thread, and `OfflineRouteCoverageBanner` caches `isDeviceNetworkAvailable()` in a one-shot `remember` that never updates on connectivity changes.
- **`G-10` [Major] — Synchronous SQLite Queries in `WorkoutPauseMapLayer` & `WorkoutShareBottomSheet`**:
  - **Files**: `WorkoutPauseMapLayer.kt:517, :531-534`, `WorkoutShareBottomSheet.kt:316`
  - **Details**: `rememberWorkoutDetailPauses()` runs synchronous SQLite `WorkoutPauseRepository.getPausesForWorkout()` inside `produceState` without `withContext(Dispatchers.IO)` and swallows `CancellationException` via `runCatching`. `WorkoutShareBottomSheet` queries `WorkoutRepository.getRadarTrafficSummary()` directly on the Main Thread without `Dispatchers.IO` and omits `try/finally` around `isSharing = false`.
- **Remediation**: `ATT-10233` (`Bug`, `tier-a`, `3 SP`, Epic `ATT-235`; cross-ref `ATT-10155`).

#### Cluster 3 — Follow-Me Camera Hang, Null-Island / Antimeridian / NaN Crashes, Aftermath State Races & Native Bitmap Leaks (`ATT-10234`)

- **`G-11` [Critical] — `stepFollowMeSmoothing` Unbounded `while` Hang, Non-Finite Bearing/Speed `NaN` Poisoning & Swallowed `CancellationException`**:
  - **Files**: `MapBehaviors.kt:86, :195, :212-264, :303-316, :474`
  - **Details**: `stepFollowMeSmoothing()` runs unbounded `while (diff < -180f)` / `while (diff > 180f)` loops that hang the Main Thread indefinitely on large finite floats (e.g., `1e20f`). Non-finite `targetBearing`/`speedMps` poison `filteredBearing`/`activeZoom` with `NaN` (crashing `CameraPosition` or causing wild map spin). Three `LaunchedEffect` catch blocks (`:86`, `:195`, `:474`) swallow `CancellationException`.
- **`G-12` [Critical] — Missing `§5.9` Null-Island `(0.0, 0.0)`, `NaN`/`Infinity`, Antimeridian & `0x0` Layout Guards Across Map Rendering**:
  - **Files**: `MapBehaviors.kt:148-186, :504-516`, `ATrainingTrackerMap.kt:541-543`, `LapSegmentUtils.kt:51, :55, :124-144`, `MapInitialLocationResolver.kt:128-132`, `PathPreviewMap.kt:137-156`, `offline/OfflineOsmPreviewCanvas.kt:427-437`, `MapScreenWithTrack.kt:330, :840-854`, `PolylineHeatmapTileProvider.kt:99-103, :172-176, :303-306, :371-376, :413-416`, `MapUtils.kt:377, :401, :446-452, :499-502, :534-554`, `WorkoutPhotoMapLayer.kt:295-298, :312-316`
  - **Details**: Multiple map bounds, tile projection, and path utilities omit `§5.9` Null-Island `(0.0, 0.0)` and `.isFinite()` guards, invoke unguarded `moveCamera(newLatLngBounds)` before `0x0` layout completion, omit `try/finally` around `bitmap.recycle()` in `PolylineHeatmapTileProvider`, risk `Int` overflow/`NaN` tile coordinates, divide by zero at polar `lonDegreeInMeters == 0` / uncapped `densifyPath` OOM / unguarded `coerceAtLeast(1)` bitmap bounds in `MapUtils`, and linearly interpolate longitudes across the `±180°` antimeridian in `WorkoutPhotoMapLayer`.
- **`G-13` [Major] — Native-Heap `Bitmap` & Unbounded Cache Leaks**:
  - **Files**: `WorkoutShareBottomSheet.kt:144-156, :541-549, :601-614`, `WorkoutPauseMapLayer.kt:201-206`, `RadarPassMarkerMath.kt:886-894, :902-904`, `MapModels.kt:607`, `MapDetailLayout.kt:1419-1432`
  - **Details**: `WorkoutShareBottomSheet` never recycles decoded photos, overwritten/dismissed `composedBitmap`, or photo grid thumbnails, and `composePhoto` omits `try/finally` (stranding `isComposing = true` permanently on failure). `WorkoutPausePillIconCache` and `RadarPassMarkerIconCache` never recycle intermediate `Bitmap` instances after `BitmapDescriptorFactory.fromBitmap()`, and `RadarPassMarkerIconCache` has a TOCTOU density-change race. `MapModels.sClusterLatLngCache` is unbounded and omitted from `MapMemoryTrimHelper`. `MapDetailLayout.executeSnapshotCaptureAndShare()` leaks captured bitmaps on error/cancellation and catches `Throwable`.
- **`G-14` [Major] — `TrackOnMapAftermathViewModel` Swallowed `CancellationException`, Unguarded `PolyUtil.decode`, Lost State Updates & Duplicate-Coord Index Drop**:
  - **Files**: `TrackOnMapAftermathViewModel.kt:143, :246, :290, :313-323, :356, :412, :426, :458, :497, :568`
  - **Details**: Five `catch` blocks swallow `CancellationException`/`Throwable`. `PolyUtil.decode` at `:246` lacks malformed-polyline protection. Non-atomic `_uiState.value = _uiState.value.copy(...)` mutations at `:458`, `:497`, `:568` race and overwrite concurrent `climbs`/`knownLocations` updates (should use `_uiState.update { ... }`). `originalIdx` reconstruction (`:313-323`) drops duplicate coordinates along stationary/out-and-back segments.
- **Remediation**: `ATT-10234` (`Bug`, `tier-a`, `3 SP`, Epic `ATT-235`; cross-ref `ATT-10220`, `ATT-10078`).

#### Cluster 4 — Telemetry Chart Zone Misalignment, `NaN` / Infinite-Loop / OOM Math Hazards & Stale Thresholds (`ATT-10235`)

- **`G-15` [Critical] — `TelemetryMetricGraph` Marginal Zone Bar & Label Index Misalignment**:
  - **Files**: `TelemetryMetricGraph.kt:756-757, :1510-1511`
  - **Details**: Both Portrait (`:756-757`) and Landscape (`:1510-1511`) draw passes index `zoneBands.getOrNull(entry.zoneIndex - 1)`, even though `calculateHeartRateZoneBands`/`calculatePowerZoneBands` filter out bands below `dataMin` via `mapNotNull`. Whenever `dataMin > z1Max`, every marginal zone bar and landscape `Z1..Z5` label renders in the wrong vertical band and upper zones (`Z4`/`Z5`) silently disappear. Must match by `zoneBands.firstOrNull { it.zoneIndex == entry.zoneIndex }`.
- **`G-16` [Critical] — `ElevationSmoothingMath` `sigma <= 0` / `±Infinity` `NaN` Poisoning & `ElevationProfile` Bounds Bypass**:
  - **Files**: `ElevationSmoothingMath.kt:60, :62, :81, :117`, `ElevationProfile.kt:134, :136-138, :164-185, :212`
  - **Details**: `sigma <= 0.0` yields `invTwoSigmaSq = Infinity`, turning `0.0 * Infinity` into `NaN` so every smoothed altitude becomes `NaN`; `!it.isNaN()` fails to reject `±Infinity`. `ElevationProfile.calculateElevationBounds()` omits `.isFinite()` on altitudes and min/max overrides, allowing `NaN`/`±Infinity` to bypass clamping and poison axis bounds.
- **`G-17` [Critical] — Telemetry Chart `IndexOutOfBoundsException`, `NaN` Skia Path Poisoning & Unbounded `while` Infinite Loops / OOM**:
  - **Files**: `TelemetryMetricUtils.kt:53-91, :108-134, :149, :206, :222, :230`, `TelemetryChartCacheHelpers.kt:268-272`, `TelemetryZoneMath.kt:409-410, :721-729`, `TelemetryChartCanvasHelpers.kt:200-203, :267-281`, `ElevationProfile.kt:809-829`, `RunningDynamicsChartMath.kt:326-328`, `ElevationProfileZoomMath.kt:31-95`, `MapDetailViewportMath.kt:36-57`, `FullScreenWorkoutScrubberModels.kt:147-170`, `ProfileDomainMath.kt:41, :96`, `ActivityCarriageSyncBar.kt:109-160`
  - **Details**: `findNearestPoint()`/`nearestIndexByCoord()` throw `IndexOutOfBoundsException` on `NaN` target values or non-monotonic data. `hasSpeedData`/`hasWPrimeBalData`/`hasHrv*Data` and `TelemetryChartCacheHelpers` omit `.isFinite()`, poisoning Skia `Path` coordinates. Unbounded `while` loops in `calculateNiceIntermediateTicks` (OOM), `TelemetryChartCanvasHelpers`, `ElevationProfile` grid lines, and `RunningDynamicsChartMath` (`snappedMax - snappedMin < minSpan` IEEE-754 precision stall) can hang/OOM on extreme values. `NaN` bypasses `coerceIn`/`coerceAtLeast` across six chart math utilities.
- **`G-18` [Major] — `MapDetailLayout` Stale Threshold Keys, Unsafe `Application` Cast, Draw-Pass State Write & `TelemetryChartsConfigSheet` Latch**:
  - **Files**: `MapDetailLayout.kt:616-622, :1161-1163, :1390`, `TelemetryChartsConfigSheet.kt:207-217`
  - **Details**: `MapDetailLayout` `remember` keys (`:616-622`) omit `hrZoneThresholds`/`powerZoneThresholds`, silently ignoring async-loaded historical thresholds. Line `:1390` performs an unsafe `context.applicationContext as Application` cast. Lines `:1161-1163` mutate `MutableState` inside `drawWithContent`. `TelemetryChartsConfigSheet` permanently latches `pendingOrder` when external chart order mismatches.
- **Remediation**: `ATT-10235` (`Bug`, `tier-a`, `3 SP`, Epic `ATT-235`).

#### Cluster 5 — Compose Performance, Gesture Callback Stability & Frame-Rate Rendering (`ATT-10236`)

- **`G-19` [Major] — Stale `onInteractiveCanvasTouch` Callback Capture in `MapDetailLayout` `pointerInput(Unit)` Blocks**:
  - **Files**: `MapDetailLayout.kt:103, :512, :720, :804, :1007, :1303`
  - **Details**: Six `pointerInput(Unit)` / `chartInteractiveTouchDetector` blocks capture `onInteractiveCanvasTouch` directly without `rememberUpdatedState`, executing stale lambdas across recompositions (violating `docs/design_guidelines.md §2.2`).
- **`G-20` [Major] — Hot-Path Compose / Canvas / Map Allocation Churn & 60-FPS List Copies**:
  - **Files**: `MapLayers.kt:517, :604-614, :718-724`, `MapContentScope.kt:380-422, :596-598`, `TelemetryChartCacheHelpers.kt:491-541, :656-667`, `ElevationProfile.kt:403-406, :424-425`, `ActivityCarriageSyncBar.kt:400`, `TelemetryMetricGraph.kt:1606`, `TelemetryChartGestures.kt:285`
  - **Details**: `LiveTrackLayer` keys decimation on `remember(path.size)`, serving stale tracks when replacement tracks share point count; `MarkerLayer` spawns 3 `LaunchedEffect`/`snapshotFlow` coroutines per non-draggable marker; `ScrubMarkerLayer` copies full `activePath.drop()`/`take()` lists at 60 FPS; `MapContentScope` uses unkeyed `produceState` inside `heatmaps.map` (rebuilding `PolylineHeatmapTileProvider` on integer `steppedZoom`) and allocates duplicate heart glyph bitmaps per location ID; multi-sensor overlay curves build un-clipped, un-decimated 20k+ vertex `Path` objects on the Main Thread; `ElevationProfile` resets zoom on every 1-Hz live GPS tick (`remember(sanitizedPathPoints)`) and uses modulo downsampling that drops local peaks/valleys; `ActivityCarriageSyncBar` and `TelemetryMetricGraph` allocate `Path`/`PathEffect` inside the draw pass; `TelemetryChartGestures` lacks a minimum `prevSpan` guard before dividing `span / prevSpan`.
- **`G-21` [Minor] — Stale `remember { TrainingApplication.getUnit() }` & Unguarded `configuration.locales[0]`**:
  - **Files**: `MapScreenWithTrack.kt:418, :691`, `MapDetailLayout.kt:600`, `TelemetryChartStack.kt:191`, `TelemetryMetricGraph.kt:215`, `ElevationProfile.kt:563, :1124`
  - **Details**: Five map/chart composables cache `TrainingApplication.getUnit()` inside unkeyed `remember {}`, ignoring runtime metric/imperial setting switches until screen recreation; `ElevationProfile` indexes `configuration.locales[0]` without an empty-list fallback.
- **Remediation**: `ATT-10236` (`Verbesserung`, `tier-b`, `3 SP`, Epic `ATT-66`).

#### Cluster 6 — Design Guidelines, Accessibility, Theme Polarity & Localization Violations (`ATT-10237`)

- **`G-22` [Major] — Hardcoded Raw-Pixel Canvas Font Sizes & Offsets Ignoring `LocalDensity` / `fontScale`**:
  - **Files**: `ElevationProfile.kt:504, :511, :746, :757, :784, :825`, `TelemetryMetricGraph.kt:401, :409, :525, :1545, :1580`
  - **Details**: Chart axis labels and overlays hardcode raw pixel `textSize` (`32f`, `28f`, `24f`, `coerceIn(16f, 24f)`) and pixel offsets (`height + 45f`), breaking visual legibility across `mdpi`..`xxxhdpi` densities and accessibility font scaling (`docs/design_guidelines.md §4`).
- **`G-23` [Major] — Sub-48dp Interactive Touch Targets (`docs/design_guidelines.md §4`)**:
  - **Files**: `MapScreenWithTrack.kt:756` (`24.dp` edit `IconButton`), `TelemetryMetricGraph.kt:1272` (`28.dp` `FilterChip`), `MapDetailLayout.kt:670` (`32.dp` split-lap button) & `:829` (`44.dp` Share button), `OfflineRouteCoverageBanner.kt:674` (`32.dp`), `ActivityCarriageSyncBar.kt:380` (`34.dp` scrub bar), `OfflineMapsCatalogComponents.kt:410` (`36.dp`), `TelemetryOverlayComponents.kt:249` (`36.dp` header action buttons), `OfflineMapLayerSwitcher.kt:809` (`40.dp` cockpit Layers button)
  - **Details**: Eight interactive map/chart/offline controls fall below the mandatory `48.dp` outdoor touch-target ergonomic floor (especially hazardous on a vibrating bicycle handlebar).
- **`G-24` [Major] — Hardcoded Theme Colors, Dark-Surface Flags, Emoji Map Pins & Raw `MaterialTheme` Previews**:
  - **Files**: `ATrainingTrackerMap.kt:484`, `PathPreviewMap.kt:469`, `ElevationProfile.kt:618, :641`, `MapLayers.kt:392-407`, `TelemetryMetricGraph.kt:1475-1478, :1624-1701`, `ElevationProfileOverlayComponents.kt:134`
  - **Details**: `ATrainingTrackerMap` and `PathPreviewMap` hardcode `Color.White`; `ElevationProfile` hardcodes `isDarkSurface = false` for `MultiSensorMeanLegendRow` even in Dark/AMOLED mode; `MapLayers` renders uncached Unicode emoji markers (`🚩`/`🏁`) instead of vector icons (`§5.5`); `TelemetryMetricGraph` uses hardcoded `android.graphics.Color.WHITE`/`BLACK` and raw `MaterialTheme` previews instead of `ATrainingTrackerTheme`; `ElevationProfileOverlayComponents` renders a semi-transparent (`alpha = 0.95f`) legend surface.
- **`G-25` [Major] — Localization, Unit-Formatter & Stress-Locale Wrapping Gaps (`§1.1`, `§4`)**:
  - **Files**: `MapLayers.kt:824`, `offline/OfflineMapsScreen.kt:1057-1077`, `WorkoutShareBottomSheet.kt:339-494, :605`, `TelemetryMetricUtils.kt:464-522`, `FullScreenWorkoutScrubberModels.kt:201-335`, `TelemetryChartStack.kt:326, :342`
  - **Details**: `MapLayers` formats waypoint altitude manually (`"${waypoint.altitude.toInt()} m"`) bypassing `AltitudeFormatter`; `OfflineMapsScreen` uses `Locale.getDefault()`, per-recomposition `DateFormat`, and hardcoded `GB`/`MB`/`KB`/`B`; `WorkoutShareBottomSheet` hardcodes 24h `HH:mm`, omits `maxLines`/`overflow` on CTA buttons (risking `de`/`pl` stress-locale wrapping), and fixes `120.dp`/`240.dp` grid height; `TelemetryMetricUtils` hardcodes `Locale.US` ignoring its `locale` parameter and formats `NaN` as `0 bpm`/`0:00`; `FullScreenWorkoutScrubberModels` and `TelemetryChartStack` hardcode English unit suffixes (`bpm`, `kJ`, `ms`).
- **Remediation**: `ATT-10237` (`Verbesserung`, `tier-b`, `3 SP`, Epic `ATT-66`; cross-ref `ATT-10170`, `ATT-10168`).

#### Cluster 7 — Architecture Monoliths, Detekt Debt (`875` Entries), Reflection-Only Tests (`§5.4`) & Kover Coverage Gaps (`ATT-10238`)

- **`G-26` [Major] — Reflection-Only `§5.4`/`REQ-PRO-132` Test Debt, Low `@Tst` Tagging, Uncovered Files & Missing Kover Gate**:
  - **Files**: `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/` (`146` test files, `43,534 LoC`), `docs/engineering/test_evidence/weekly_2026_KW49.json`
  - **Details**: `35` pure reflection-only `Class.forName`/`declaredMethods` test files (`163` tests; `44` total files containing reflection hooks without `createComposeRule()`, e.g., `FollowMePaddingContractTest`, `ElevationProfileContractTest`, `MapDetailLayoutTest`, `WorkoutShareBottomSheetContractTest`) violate `docs/coding_standards.md §5.4` & `REQ-PRO-132`. Only **20 / 146 (`13.7%`)** direct test files carry `@Tst(...)` annotations. **8** production files lack any by-name test references (`WorkoutPauseMapLayer`, `WorkoutMapLayerModels`, `TelemetryChartCacheHelpers`, `ElevationProfileDrawHelpers`, `ElevationProfileOverlayComponents`, `TelemetryOverlayComponents`, `OfflineDemSection`, `OfflineMapsCatalogComponents`). `ui/map/` is omitted from Kover `critical_packages`.
- **`G-27` [Minor] — `875` Detekt Baseline Entries (`10.7%` of Repo), 9 Monoliths `> 1,000 LoC` & Unused Draw Helper**:
  - **Files**: `app/detekt-baseline.xml` (`875 / 8,168`), `TelemetryMetricGraph.kt` (1,798), `offline/OfflineRouteCoverageBanner.kt` (1,487), `offline/OfflineMapCatalog.kt` (1,475), `offline/OfflineMapDownloadWorker.kt` (1,469), `MapDetailLayout.kt` (1,433), `ElevationProfile.kt` (1,368), `offline/OfflineMapsScreen.kt` (1,190), `MapScreenWithTrack.kt` (1,034), `PathPreviewMap.kt` (1,001), `ElevationProfileDrawHelpers.kt:117`
  - **Details**: `ui/map/` accounts for `10.7%` of repo-wide Detekt debt (446 `MagicNumber`, 150 `MaxLineLength`, 80 `ReturnCount`, 51 `LongMethod`, 46 `CyclomaticComplexMethod`, 2 `LargeClass`) and concentrates 9 monoliths exceeding `1,000 LoC`. `ElevationProfileDrawHelpers.drawElevationSegmentsCoalesced` has zero production callers (referenced only in `ElevationProfilePerformanceComposeTest.kt`).
- **Remediation**: `ATT-10238` (`Verbesserung`, `tier-b`, `3 SP`, Epic `ATT-6033`).

### 3.2 Anthropic Claude Findings
- **Status**: **`PENDING / EXTERNAL HANDOFF REQUIRED`** — Independent live Anthropic Claude Opus 5.5 High probe (`9df38fd0-72b6-4270-b013-a98502107de8`, `MODEL_PLACEHOLDER_M402`, spawned `2026-12-07T06:17:37Z` / `07:17:37 CET`, targeting `scratch/ATT-10183_claude_blind_review.md`) remained stalled at `step_index=0` (1-line transcript, zero assistant steps, target file absent) when checked at `07:28:47 CET` (`11 min 10 s` elapsed) despite `100%` weekly quota (sustained upstream Anthropic outage `RISK-011`, continuing from Schicht-515 probes `M402 5ccb7bb6` & `M405 42580ee8`). Per `Rule 3.5` / `ATT-8426` / `ATT-10095`, zero Claude findings were simulated.

---

## 4. 100% Finding-to-Ticket Traceability Matrix (Zero Unmapped Findings)

All **27 / 27** findings (`10 Critical`, `15 Major`, `2 Minor`) are deduplicated against open Sprint/Backlog tickets (`ATT-10169`, `ATT-10054`, `ATT-10055`, `ATT-10166`, `ATT-10170`, `ATT-10078`, `ATT-10168`, `ATT-10227`, `ATT-10155`, `ATT-10220`) and mapped **100%** to **7** grouped Product Backlog tickets (`Rule 5.1`, `Relates`-linked to `ATT-10183`, canonical Fibonacci SP `<= 5 SP`, explicit `customfield_10206` risk tiers, `add_to_sprint=False`):

| Finding ID | Severity | Vendor | Adjudication (`C49-10`) | Remediation Ticket | Type | Tier | SP | Epic | Cross-Refs |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :---: | :--- | :--- |
| **`G-01`** | Critical | Gemini | Gemini-only (Pass B pending) | **`ATT-10232`** | Bug | `tier-a` | 3 | `ATT-8171` | `ATT-10054` |
| **`G-02`** | Critical | Gemini | Gemini-only (Pass B pending) | **`ATT-10232`** | Bug | `tier-a` | 3 | `ATT-8171` | — |
| **`G-03`** | Critical | Gemini | Gemini-only (Pass B pending) | **`ATT-10232`** | Bug | `tier-a` | 3 | `ATT-8171` | `ATT-10227` |
| **`G-04`** | Major (Security) | Gemini | Gemini-only (Pass B pending) | **`ATT-10232`** | Bug | `tier-a` | 3 | `ATT-8171` | `ATT-10227` |
| **`G-05`** | Major | Gemini | Gemini-only (Pass B pending) | **`ATT-10232`** | Bug | `tier-a` | 3 | `ATT-8171` | — |
| **`G-06`** | Major | Gemini | Gemini-only (Pass B pending) | **`ATT-10232`** | Bug | `tier-a` | 3 | `ATT-8171` | `ATT-10169`, `ATT-10055`, `ATT-10166` |
| **`G-07`** | Critical | Gemini | Gemini-only (Pass B pending) | **`ATT-10233`** | Bug | `tier-a` | 3 | `ATT-235` | — |
| **`G-08`** | Critical | Gemini | Gemini-only (Pass B pending) | **`ATT-10233`** | Bug | `tier-a` | 3 | `ATT-235` | — |
| **`G-09`** | Major | Gemini | Gemini-only (Pass B pending) | **`ATT-10233`** | Bug | `tier-a` | 3 | `ATT-235` | — |
| **`G-10`** | Major | Gemini | Gemini-only (Pass B pending) | **`ATT-10233`** | Bug | `tier-a` | 3 | `ATT-235` | `ATT-10155` |
| **`G-11`** | Critical | Gemini | Gemini-only (Pass B pending) | **`ATT-10234`** | Bug | `tier-a` | 3 | `ATT-235` | — |
| **`G-12`** | Critical | Gemini | Gemini-only (Pass B pending) | **`ATT-10234`** | Bug | `tier-a` | 3 | `ATT-235` | `ATT-10078` |
| **`G-13`** | Major | Gemini | Gemini-only (Pass B pending) | **`ATT-10234`** | Bug | `tier-a` | 3 | `ATT-235` | `ATT-10220` |
| **`G-14`** | Major | Gemini | Gemini-only (Pass B pending) | **`ATT-10234`** | Bug | `tier-a` | 3 | `ATT-235` | — |
| **`G-15`** | Critical | Gemini | Gemini-only (Pass B pending) | **`ATT-10235`** | Bug | `tier-a` | 3 | `ATT-235` | — |
| **`G-16`** | Critical | Gemini | Gemini-only (Pass B pending) | **`ATT-10235`** | Bug | `tier-a` | 3 | `ATT-235` | — |
| **`G-17`** | Critical | Gemini | Gemini-only (Pass B pending) | **`ATT-10235`** | Bug | `tier-a` | 3 | `ATT-235` | — |
| **`G-18`** | Major | Gemini | Gemini-only (Pass B pending) | **`ATT-10235`** | Bug | `tier-a` | 3 | `ATT-235` | — |
| **`G-19`** | Major | Gemini | Gemini-only (Pass B pending) | **`ATT-10236`** | Verbesserung | `tier-b` | 3 | `ATT-66` | — |
| **`G-20`** | Major | Gemini | Gemini-only (Pass B pending) | **`ATT-10236`** | Verbesserung | `tier-b` | 3 | `ATT-66` | — |
| **`G-21`** | Minor | Gemini | Gemini-only (Pass B pending) | **`ATT-10236`** | Verbesserung | `tier-b` | 3 | `ATT-66` | — |
| **`G-22`** | Major | Gemini | Gemini-only (Pass B pending) | **`ATT-10237`** | Verbesserung | `tier-b` | 3 | `ATT-66` | — |
| **`G-23`** | Major | Gemini | Gemini-only (Pass B pending) | **`ATT-10237`** | Verbesserung | `tier-b` | 3 | `ATT-66` | — |
| **`G-24`** | Major | Gemini | Gemini-only (Pass B pending) | **`ATT-10237`** | Verbesserung | `tier-b` | 3 | `ATT-66` | `ATT-10170` |
| **`G-25`** | Major | Gemini | Gemini-only (Pass B pending) | **`ATT-10237`** | Verbesserung | `tier-b` | 3 | `ATT-66` | `ATT-10168`, `ATT-10220` |
| **`G-26`** | Major | Gemini | Gemini-only (Pass B pending) | **`ATT-10238`** | Verbesserung | `tier-b` | 3 | `ATT-6033` | — |
| **`G-27`** | Minor | Gemini | Gemini-only (Pass B pending) | **`ATT-10238`** | Verbesserung | `tier-b` | 3 | `ATT-6033` | — |

**Unmapped Findings**: **0 / 27 (`100%` mapped)**.

---

## 5. Coverage Matrix Update
- Updated `ui/map/` in `docs/engineering/code_reviews/coverage_matrix.md` (`v1.0.4` -> `v1.0.5`, `Status: Reviewed`) to `PENDING / EXTERNAL HANDOFF REQUIRED` (`2026-12-07`, SHA `6d69ed70`, `Gemini 4 Neon High`, `Claude Model: PENDING / EXTERNAL HANDOFF REQUIRED (claude-opus-5-5-high probe 9df38fd0-72b6-4270-b013-a98502107de8 stalled at step_index=0 >10m despite 100% quota)`).

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.0` | 2026-12-07 | Lane 2 Author (`--as agent1`, Gemini 4 Neon High) | `ATT-10183` | Initial KW50 Code & Architecture Review for `ui/map/` (`81` production files / `42,966 LoC`, `146` direct unit test files / `43,534 LoC`, `974/974` targeted unit tests PASS), `27` Gemini findings (`10 Critical`, `15 Major`, `2 Minor`) mapped 100% to `ATT-10232`..`ATT-10238`, and truthful `PENDING / EXTERNAL HANDOFF REQUIRED` provenance for sustained `RISK-011` Anthropic Claude outage (`9df38fd0-72b6-4270-b013-a98502107de8` stalled at `step_index=0` `> 10m` despite `100%` quota). |
