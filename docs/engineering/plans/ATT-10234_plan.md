# Stage 3 Implementation Plan: ATT-10234 — `ui/map/` Follow-Me Camera Hang/NaN, Null-Island/Antimeridian/0x0 Resilience, Native Bitmap/Cache Reclamation & Aftermath ViewModel State Safety

**Ticket**: [ATT-10234](https://rainerblind.atlassian.net/browse/ATT-10234) | **Parent Epic**: [ATT-235](https://rainerblind.atlassian.net/browse/ATT-235) | **Risk Tier**: `tier-a` (`3 SP`) | **Target Release**: `V5.0.0`  
**Requirements**: `REQ-STB-053` (`.1`, `.2.1`, `.2.2`, `.3`, `.4`) | **Tests**: `TST-STB-053` (`.1`–`.4`) | **Code Lock**: Active (`0` edits in `app/src/`)  
**Active Sprint**: `2026-12-16_02_Spät` | **Branch**: `feature/ATT-10234` | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-16

---

## 1. SWE.2 Architectural Design & Guard Specifications
* **Living Architecture / Detailed Design (`REQ-PRO-114`)**: Scoped strictly to `ui/map/` camera controllers, bounds/geometry/tile utilities, native bitmap/cache lifecycles, and `TrackOnMapAftermathViewModel`; zero changes to core services/DBs (`docs/architecture/detailed_design/*.md` and `docs/architecture.md` unaffected).
* **Cluster `G-11` (`REQ-STB-053.1` — `MapBehaviors.kt`)**:
  * Add `O(1)` pure helpers `normalizeBearingDegrees(deg: Float): Float` and `wrapAngleDeltaDegrees(delta: Float): Float` using `Double` modulo (`((d + 180.0) % 360.0 + 360.0) % 360.0 - 180.0`, returning `0f` if non-finite), replacing both `while (diff < -180f)` / `while (diff > 180f)` loops (`:305-306`, `:314-315`).
  * Sanitize all non-finite inputs (`speedMps`, `targetBearing`, `currentFilteredBearing`, `currentFilteredSpeed`, `currentActiveZoom`, `baseZoom`, `cruisingZoom`, `minZoom`, `maxZoom`, `alphas`, `tiltAngle`, `lookaheadPaddingPercent`, `viewportHeightDp`, `currentLocation`) across `calculateFollowMeTargetZoom`, `calculateFollowMeCameraTarget`, `stepFollowMeSmoothing`, and `followMeController` (finite fallback + convergence on non-finite targets).
  * Rethrow `CancellationException` (`if (e is CancellationException) throw e`) in all 3 `LaunchedEffect` catch blocks (`:86`, `:195`, `:474`).
* **Cluster `G-12` (`REQ-STB-053.2.1`–`.2.2` — 10 files)**:
  * `MapBehaviors.kt`: Apply `GeoUtils.isValidGpsCoordinate` to `isLocal`, `FIT_PRIMARY` `segments`/`routes`, `LOCAL_SEGMENTS`/`LOCAL_ROUTES`, `userPos`, and `ScrubberController` (`:108-199`, `:504-524`); extract `internal fun isPointWithinSafeViewport(point, visibleBounds, marginFraction = 0.2)` with antimeridian-aware `lngSpan` & wrapped longitude containment.
  * `ATrainingTrackerMap.kt` (`:535-544`): Validate `state.initialBounds` via `validateBounds` and guard `map.moveCamera(newLatLngBounds)` against `IllegalStateException`/`IllegalArgumentException` (`0x0` pre-layout) without catching `CancellationException`.
  * `LapSegmentUtils.kt`: Guard `lap.distanceTotalM.isFinite()` (`:51`, `:55`), finite `startDistM`/`endDistM`/`dists[i]` in `sliceLapSegment`, and `GeoUtils.isValidGpsCoordinate` + polar-clamped/longitude-normalized single-point expansion in `calculateLapBounds` (`:124-144`).
  * `MapInitialLocationResolver.kt`: Delegate `isValidCoordinate(lat, lng)` (`:128-132`) and `getSystemLastKnownLocation` (`:161`) to `GeoUtils.isValidGpsCoordinate`; narrow `catch (_: Throwable)` -> `catch (_: Exception)`.
  * `PathPreviewMap.kt` (`:162-204`): Delegate `isValidCoordinate` to `GeoUtils.isValidGpsCoordinate` and reject Null-Island corners in `buildValidatedBounds`.
  * `offline/OfflineOsmPreviewCanvas.kt` (`:575-647`): In `buildPreparedPath`/`preparePreviewMarkers`, skip non-finite & Null-Island (`GeoUtils.isValidGpsCoordinate`) points, verify finite projected `Offset`, start a new `moveTo` after skipped points or antimeridian world-wrap jumps (`abs(o.x - prev.x) > viewport.widthPx` with `abs(dLng) > 180.0`), and return `null` when `< 2` valid vertices remain (preserving `OfflineOsmPreviewProjection` pure Mercator `(0,0)` math).
  * `MapScreenWithTrack.kt` (`:343-354`, `:867-925`): Extract `resolveKnownLocationInitialBounds` & `resolveClusterMapBounds` enforcing `GeoUtils.isValidGpsCoordinate`, polar latitude clamping `[-90, 90]`, `minLat <= maxLat`, and Null-Island marker skipping in `ClusterOnMapSheet`.
  * `PolylineHeatmapTileProvider.kt`: Filter paths via `GeoUtils.isValidGpsCoordinate` in `pathBounds` (`:91-106`) & `estimateMaxCorridorPassCount` (`:156-250`, clamping `coarseGridSize` to `1..512`); wrap `bitmap.compress` in `try/finally { bitmap.recycle() }` (`:303-308`); guard `tileSize > 0`, skip antimeridian segments (`abs(dLng) > 180.0`), reject non-finite coords/radius and clamp AABB to `[0f, tileSize - 1f]` BEFORE `.toInt()` using `Double` vector math in `rasterizeSegment` (`:367-471`).
  * `MapUtils.kt`: Sanitize positive finite `density` and add `.coerceAtLeast(1)` to `createHeartPinMarker` (`:197`), `bitmapDescriptorFromVectorInternal` (`:454`), `vectorToBitmap` (`:478`), and `createTextMarkerBitmap` (`:509-529`); guard finite coords and `latDegreeInMeters > 1e-6 && lonDegreeInMeters > 1e-6` in `calculateOrthogonalLine` (`:560-581`); cap `densifyPath` (`:611-631`) on non-finite/`<= 0` `maxDistanceMeters`, per-segment cap `500`, and total cap `50_000` points.
  * `WorkoutPhotoMapLayer.kt` (`:295-334`): Update `lerpLatLng` to shortest-arc wrapped longitude delta (`[-180, 180]`) with finite `fraction`; update `MutablePhotoCluster` to circular-mean longitude (`atan2(sumSin, sumCos)`).
* **Cluster `G-13` (`REQ-STB-053.3` — 6 files)**:
  * `WorkoutShareBottomSheet.kt`: Wrap `composePhoto` (`:113-130`) in `try/finally { isComposing = false }` with `try/finally { if (!photo.isRecycled) photo.recycle() }` around `composeOverlay`; cancel prior `composeJob` on rapid re-selection and recycle orphaned results if cancelled. Attach `DisposableEffect(composedBitmap)` recycling replaced/dismissed `composedBitmap` ONLY when not in `inFlightShareBitmaps` (deferred to share coroutine's `finally` if user dismisses mid-share; also guard `isSharing = false` in `finally` and `!bitmap.isRecycled` before `Image`). Attach `DisposableEffect(bitmap)` + cancellation recycle in `UriThumbnailGridItem` (`:339-396`).
  * `WorkoutPauseMapLayer.kt` (`:201-206`) & `RadarPassMarkerMath.kt` (`:886-905`): Recycle intermediate `bitmap` in `try/finally { if (!bitmap.isRecycled) bitmap.recycle() }` after synchronous Binder-IPC `fromBitmap()` (matching `WorkoutPhotoMapLayer:800-804`); in `RadarPassMarkerIconCache.getOrCreate`, re-verify `cachedDensityDpi == densityDpi` inside `synchronized(this)` before inserting into `cache` (closing TOCTOU race).
  * `MapModels.kt` (`:651-670`) & `MapMemoryTrimHelper.kt` (`:58-82`): Replace unbounded `sClusterLatLngCache` with bounded synchronized LRU `ClusterLatLngCache` (`MAX_ENTRIES = 128`), keeping `WorkoutCluster.toMapCluster(cache: ConcurrentMap? = null, stats = null)` signature backward-compatible, exposing `clearClusterLatLngCache()`, and calling it from `MapMemoryTrimHelper.trimMemory` and `onLowMemory`.
  * `MapDetailLayout.kt` (`:1412-1441`): In `executeSnapshotCaptureAndShare`, narrow `catch (t: Throwable)` -> `catch (e: Exception)` (letting JVM `Error` propagate while preserving `ATT-7316` `CancellationException` handling) and recycle all non-null distinct bitmaps (`hBmp`, `eBmp`, `aBmp`, `mapBitmap`) in `finally` (`if (!bmp.isRecycled) bmp.recycle()`).
* **Cluster `G-14` (`REQ-STB-053.4` — `TrackOnMapAftermathViewModel.kt`)**:
  * Rethrow `CancellationException` and narrow `Throwable` -> `Exception` at all 6 catch sites (`:148`, `:174`, `:295`, `:384`, `:460`, `:474`, plus `:503`).
  * Wrap Phase 2 `PolyUtil.decode` & `NumericalEncodingUtils.decodeDoubles` (`:251-260`) in `try/catch (_: Exception)` returning `emptyList()` so malformed polylines never abort Phases 3–8.
  * Convert all non-atomic `_uiState.value = _uiState.value.copy(...)` (`:506`, `:545`, `:616`, and atomic ID-check at `:178`) to `_uiState.update { ... }`.
  * Replace greedy `originalIdx` reconstruction (`:307-334`) with iterative index-based Douglas-Peucker `internal fun simplifyPathPoints(fullPath: List<PathPoint>, toleranceMeters: Double): List<PathPoint>` using `PolyUtil.distanceToLine` / `SphericalUtil.computeDistanceBetween` + explicit stack, preserving exact `PathPoint`s on duplicate/stationary/loop coords.
* **UI Consistency (`docs/design_guidelines.md`)**: Zero new UI controls, layouts, or strings (`0` `strings*.xml` edits).

---

## 2. Target LoC Budgets (`REQ-PRO-129.2`)
| File (`app/src/main/java/.../ui/map/`) | Current LoC | Target Cap | Responsibility |
| :--- | ---: | :--- | :--- |
| `MapDetailLayout.kt` | `1,441` | `<= 1,465 / 1,500` | `executeSnapshotCaptureAndShare` bitmap recycle + `Exception` catch |
| `PathPreviewMap.kt` | `1,237` | `<= 1,250 / 1,500` | `§5.9` Null-Island `isValidCoordinate` / `buildValidatedBounds` |
| `MapScreenWithTrack.kt` | `1,062` | `<= 1,105 / 1,500` | Safe known-location & `ClusterOnMapSheet` bounds/marker guards |
| `RadarPassMarkerMath.kt` | `926` | `<= 950 / 1,500` | Post-`fromBitmap` recycle + locked density re-check |
| `WorkoutPhotoMapLayer.kt` | `863` | `<= 895 / 1,500` | Antimeridian `lerpLatLng` & circular-mean `MutablePhotoCluster` |
| `MapModels.kt` | `799` | `<= 835 / 1,500` | Bounded LRU `ClusterLatLngCache` (`<= 128`) + clear helper |
| `MapUtils.kt` | `718` | `<= 755 / 1,500` | `>= 1 px` bitmap clamps, polar guard, capped `densifyPath` |
| `offline/OfflineOsmPreviewCanvas.kt` | `696` | `<= 730 / 1,500` | `§5.9`/finite/antimeridian-break path & marker preparation |
| `TrackOnMapAftermathViewModel.kt` | `664` | `<= 730 / 1,500` | Cancellation/Error, safe decode, atomic `_uiState.update`, `simplifyPathPoints` |
| `WorkoutPauseMapLayer.kt` | `572` | `<= 585 / 1,500` | `try/finally` `bitmap.recycle()` in `WorkoutPausePillIconCache` |
| `ATrainingTrackerMap.kt` | `551` | `<= 570 / 1,500` | Guarded `MapSnapshotAndBoundsEffect` `moveCamera` + bounds check |
| `MapBehaviors.kt` | `527` | `<= 595 / 1,500` | `O(1)` modulo wrap, finite Follow-Me, cancel rethrow, `§5.9`/antimeridian |
| `PolylineHeatmapTileProvider.kt` | `484` | `<= 535 / 1,500` | `§5.9` filter, `try/finally` recycle, pre-`toInt()` AABB & antimeridian |
| `WorkoutShareBottomSheet.kt` | `451` | `<= 510 / 1,500` | `try/finally` & `DisposableEffect` safe bitmap reclamation |
| `MapInitialLocationResolver.kt` | `173` | `<= 180 / 1,500` | `GeoUtils.isValidGpsCoordinate` delegation + `Exception` catch |
| `LapSegmentUtils.kt` | `156` | `<= 185 / 1,500` | Finite distance/slice guards + `§5.9`/polar `calculateLapBounds` |
| `MapMemoryTrimHelper.kt` | `83` | `<= 95 / 1,500` | Wire `clearClusterLatLngCache()` in `trimMemory` & `onLowMemory` |

---

## 3. Atomic Implementation Sequence (Stage 4 — Strictly Post-Gate-3 `PASS`)
1. **Step 0 (`Rule 4.1` Code Lock Check)**: Run `python3 tools/jira_util.py check-gate <IMPL_PLAN_SUBTASK_KEY>` and verify exit `0` (`GATE_PASSED`).
2. **Step 1 (`G-11`, `REQ-STB-053.1`)**: Harden `MapBehaviors.kt` (`O(1)` wrapping, finite sanitization, `CancellationException` rethrow); add `@Tst("TST-STB-053.1")` tests.
3. **Step 2 (`G-12`, `REQ-STB-053.2.1`–`.2.2`)**: Harden `MapBehaviors.kt` (bounds/scrubber), `ATrainingTrackerMap.kt`, `LapSegmentUtils.kt`, `MapInitialLocationResolver.kt`, `PathPreviewMap.kt`, `OfflineOsmPreviewCanvas.kt`, `MapScreenWithTrack.kt`, `PolylineHeatmapTileProvider.kt`, `MapUtils.kt`, `WorkoutPhotoMapLayer.kt`; add `@Tst("TST-STB-053.2")` tests.
4. **Step 3 (`G-13`, `REQ-STB-053.3`)**: Harden `WorkoutShareBottomSheet.kt`, `WorkoutPauseMapLayer.kt`, `RadarPassMarkerMath.kt`, `MapModels.kt`, `MapMemoryTrimHelper.kt`, `MapDetailLayout.kt`; add `@Tst("TST-STB-053.3")` tests.
5. **Step 4 (`G-14`, `REQ-STB-053.4`)**: Harden `TrackOnMapAftermathViewModel.kt`; add `@Tst("TST-STB-053.4")` tests.
6. **Step 5 (Verification & Auto-Gate)**: Run Tier-1 targeted tests + `ArchitectureConformanceContractTest`, verify live `emulator-5554` map/aftermath smoke (`0` crashes/recycled-bitmap errors), promote `REQ-STB-053`/`TST-STB-053` to `[Verified]`, and run `verify_requirement_governance.py` + `auto_gate.py --ticket ATT-10234 --tier tier-a --write-bundle`.

---

## 4. Pre-Submission Architectural Self-Check (`ATT-10186`)
* **Invariants**: Preserves all public signatures, `REQ-MAP-049`/`050`/`052` normal smoothing, `REQ-STB-027` trim/caching, `REQ-MAP-051.2` referential identity, `ATT-7316` share cancellation UX, `ATT-10351` pre-simplification HRV durability, `OfflineOsmPreviewProjection` pure `(0,0)` math, `Rule 81` zero islands, all 17 files `<= 1,500` LoC, and `0` string edits.
* **Concurrency & Dispatcher Ownership**: Compose effects/disposals run on `Dispatchers.Main`; `WorkoutShareBottomSheet` decodes on `Dispatchers.IO`, composes on `Dispatchers.Default`, mutates `composedBitmap` & `inFlightShareBitmaps` strictly on `Dispatchers.Main`; `RadarPassMarkerIconCache` serializes density check + cache insert under `synchronized(this)`; `ClusterLatLngCache` uses a synchronized LRU lock; `TrackOnMapAftermathViewModel` loads on `ioDispatcher` and mutates `_uiState` atomically via `_uiState.update { ... }` on `Dispatchers.Main`.
* **Failure & Rollback Behavior**: `CancellationException` and JVM `Error` propagate uncaught everywhere (except intentional `ATT-7316` `CancellationException` toast suppression in `executeSnapshotCaptureAndShare`, which still recycles bitmaps in `finally`); malformed polylines/non-finite coords degrade to empty/finite defaults without crashing; `try/finally` & `DisposableEffect` guarantee bitmap reclamation on all exit paths; isolated on `feature/ATT-10234` for atomic revert.
* **Explicit Test Contract & `@Tst` Linkage (`TST-STB-053.1`–`.4`)**:
  `./gradlew :app:testDebugUnitTest --rerun --tests "com.atrainingtracker.trainingtracker.ui.map.FollowMeSmoothingTest" --tests "com.atrainingtracker.trainingtracker.ui.map.FollowMeCameraTargetTest" --tests "com.atrainingtracker.trainingtracker.ui.map.MapBehaviorsTest" --tests "com.atrainingtracker.trainingtracker.ui.map.LapSegmentUtilsTest" --tests "com.atrainingtracker.trainingtracker.ui.map.MapInitialLocationResolverTest" --tests "com.atrainingtracker.trainingtracker.ui.map.PathPreviewMapBoundsTest" --tests "com.atrainingtracker.trainingtracker.ui.map.offline.OfflineOsmPreviewCanvasComposeTest" --tests "com.atrainingtracker.trainingtracker.ui.map.offline.OfflineOsmPreviewProjectionAndCacheTest" --tests "com.atrainingtracker.trainingtracker.ui.map.PolylineHeatmapTileProviderTest" --tests "com.atrainingtracker.trainingtracker.ui.map.WorkoutPhotoMapLayerTest" --tests "com.atrainingtracker.trainingtracker.ui.map.MapStabilityAndGeometryResilienceTest" --tests "com.atrainingtracker.trainingtracker.ui.map.WorkoutShareBottomSheetContractTest" --tests "com.atrainingtracker.trainingtracker.ui.map.WorkoutPauseMapUiTest" --tests "com.atrainingtracker.trainingtracker.ui.map.RadarPassMarkerMathTest" --tests "com.atrainingtracker.trainingtracker.ui.map.MapModelsTest" --tests "com.atrainingtracker.trainingtracker.ui.map.MapMemoryTrimHelperTest" --tests "com.atrainingtracker.trainingtracker.ui.map.MapDetailLayoutSnapshotContractTest" --tests "com.atrainingtracker.trainingtracker.ui.map.TrackOnMapAftermathViewModelTest" --tests "com.atrainingtracker.trainingtracker.build.ArchitectureConformanceContractTest"`
