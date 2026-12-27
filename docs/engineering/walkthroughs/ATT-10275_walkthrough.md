# Stage 5 Walkthrough — ATT-10275 (`REQ-STB-058`, `TST-STB-058`)

**Ticket**: `ATT-10275` (`tier-a`, 3 SP, Epic `ATT-8119`, Gate 3 `ATT-10974` PASSED)  
**Branch**: `feature/ATT-10275` (base: `sprint/2026-12-27_01_Früh`)  
**Evidence Bundle**: `docs/engineering/test_evidence/tickets/ATT-10275/`

## 1. Summary of Changes
- **KnownLocations Unit & Filter Hardening (`REQ-STB-058.1`)**:
  - `KnownLocationsUnitConversions.kt`: converts imperial feet to meters *before* validating `[-500.0, 9000.0]` m (unblocking valid elevations `9001..29527` ft and `-1640..0` ft); returns `"--"` / `""` / `0L` for non-finite inputs using `toLong()` to prevent 32-bit overflow.
  - `KnownLocationsFilterBottomSheet.kt` (already fixed by `ATT-10333`): locked via `@Tst("TST-STB-058.1")` regression test asserting Clear All resets `minStarts = null`.
- **KnownLocations State, Null-Island & Localized Editor (`REQ-STB-058.2`)**:
  - `KnownLocationsViewModel.kt`: replaced fragmented `MutableStateFlow` updates with linearizable `UiInputs` under `stateLock` (zero dual-write clobbering/tearing), reactive `SP_UNITS` preference listener (`safeDefaultSharedPreferences`, `initialIsMetric` precedence), `showMap = true` & finite `defaultAltitude` guard on `openCreateDialog()`, Null-Island rejection across `createLocation`/`updateLocation`/`updateEditingCoordinates`, and `suspend fun loadCandidateLocationsForMerge` on `defaultDispatcher` (preserving `CancellationException`).
  - `KnownLocationsScreen.kt`, `KnownLocationMergeDialogs.kt`, `EditKnownLocationDialog.kt`: Frame-0 loading indicator when `isLoading && locations.isEmpty()`; async `produceState` merge candidate discovery with loading spinner; keyed `EditKnownLocationFormState` (`location.id`, `isMetric`, `location.latLng`), Save disabled until valid GPS coordinate is picked on interactive mini-map, `emptyList()` offline targets when coordinates invalid, and 9-locale strings (`known_location_invalid_altitude_error`, `known_location_coordinates_required_error`) across all 9 `values*/strings_filters.xml`.
- **Shared Validated `LatLngBounds` (`REQ-STB-058.3`)**:
  - Added `ui/map/SafeLatLngBounds.kt` (`buildValidatedLatLngBounds` overloads: rejects inverted latitudes, Null-Island, out-of-range, and non-finite coords; preserves antimeridian wraps; validates `zeroAreaPadDeg`; clamps lat `[-90, 90]` & wraps lng `[-180, 180)`). Wired strictly to the 6 in-scope builders (`RouteOnMapScreen`, `WorkoutClusterHeatmapScreen`, `WorkoutClusterMapThumbnail`, `WorkoutClusterSplitSheet`, `SegmentOnMapScreen`, `ClimbDetailSheet`) with box-to-points fallback; **zero edits** to Lane-2-owned `PathPreviewMap.kt` / `MapScreenWithTrack.kt`.
- **Non-Finite Math & Telemetry Safety (`REQ-STB-058.4`, `REQ-STB-058.5`)**:
  - Added `util/NumericSafety.kt` (`safeRoundToInt`, `safeNonNegativeRoundToInt`, `safeCoerceIn` guarding non-finite/inverted bounds).
  - Hardened `KnownLocationZoomMath`, `WorkoutClusterTrendMath` (overflow-safe `finiteSafeMean`, `normalizeDirect`/`normalizeInverted`, `findNearestPoint`), `LiveClimbSheet` (`resolveLiveClimbCurrentDistance`), `RouteProximityRanker`, `ManualClusterScreen` (`LocaleNumberParser` + non-Null-Island validation), `ClusterTuningContent`, `ForkDecisionCard`, `TurnPromptBanner`, `RouteSegmentsBreakdownSection`, `SegmentRoutesSection` (caught and fixed `Infinity km` formatting leak via new test!), and `ClimbOnMapScreen`.

## 2. Verification Results
- **Stage 6 Bounce 1–2/5 Healing**: Resolved all 3 Claude (`de5a4b29`) Bounce 1 findings + minor test gap (snapshot-safe `LaunchedEffect` in `EditKnownLocationDialog.kt`, create-only coordinate Save gating keeping legacy Null-Island favorites editable without dead-end, `LiveClimbSheet.kt` KDoc ordering, and E2E Compose + VM tests) plus Claude (`bd316732`) Bounce 2 finding (replaced deprecated `DEFAULT_NAVIGATION_CUE_TRANSPARENCY` fallback in `TurnPromptBanner.kt` with file-private `SOLID_CUE_ALPHA = 1f`, zero new compiler warnings). Rebased cleanly onto `sprint/2026-12-27_01_Früh`.
- **Targeted Unit / Compose / Contract Suites**: `385/385 PASS` across `76` suites (`:app:testPlayDebugUnitTest --rerun` covering `ui.knownlocations.*`, `SafeLatLngBoundsAndNumericSafetyTest`, `ui.clusters.*`, `ui.routes.*`, `TranslationParityTest`), including:
  - New suites (`@Tst("TST-STB-058.1"`–`.5")`): `SafeLatLngBoundsAndNumericSafetyTest` (`3/3`), `ManualClusterValidationTest` (`3/3`), `TurnPromptAndLiveClimbSafetyTest` (`2/2`).
  - Extended & key regression suites: `KnownLocationsUnitConversionTest` (`6/6`), `KnownLocationsFilterUiTest` (`6/6`), `KnownLocationsViewModelTest` (`23/23`), `KnownLocationsScreenTest` (`7/7`), `EditKnownLocationSheetComposeTest` (`7/7`), `KnownLocationZoomMathTest` (`8/8`), `WorkoutClusterTrendMathTest` (`10/10`), `RouteProximityRankerTest` (`9/9`), `TranslationParityTest` (`12/12`), plus 64 sibling cluster/route/known-location suites.
- **Static Analysis & Build**: `:app:detekt` **0 issues**; `:app:assemblePlayDebug` **PASS**; all modified files strictly within Gate-3 LoC budgets (`EditKnownLocationDialog.kt` 549/685 via extracted `LocationMiniMap.kt` 219, `KnownLocationsScreen.kt` 533/550, `KnownLocationMergeDialogs.kt` 253/270, `KnownLocationsViewModel.kt` 787/820, `SafeLatLngBounds.kt` 92/100, `NumericSafety.kt` 42/55).
- **Live `emulator-5554` Smoke & Visual Inspection (`Rule 8.5`)**:
  - Installed `app-play-debug.apk` under `/tmp/att_emulator.lock`, navigated Drawer -> Favorite Locations -> `Clear all` (verified `≥ 5 starts` chip cleared live) -> Add FAB (`New Favorite Location` sheet) -> tapped live interactive Google Map to pick a shifted coordinate -> entered `ATT10275_Smoke` -> Saved -> opened `Edit Favorite Location` sheet verifying persisted picked coordinate; `logcat -b crash` = `0` bytes, `0` FATAL/ANR lines.
  - Visually inspected all three `<= 720px` / `<= 250 KB` PNGs via `read_file`: clean M3 typography, zero clipping/overlap/mid-word wrapping, crisp map & geofence circle rendering.

![Favorite Locations List](img/ATT-10275_known_locations_list.png)
![New Favorite Location Sheet with Interactive Mini-Map](img/ATT-10275_known_locations_create.png)
![Edit Favorite Location Sheet](img/ATT-10275_known_locations_edit.png)
