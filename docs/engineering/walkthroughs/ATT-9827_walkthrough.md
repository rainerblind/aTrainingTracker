# Stage 5: Walkthrough & Verification - ATT-9827: Bounded MapView Teardown, Viewport-Culled Overlays, Climb Overview Bounding & 3-Mode Map Gating

**Ticket**: [ATT-9827](https://atrainingtracker.atlassian.net/browse/ATT-9827) | **Gate 3**: [ATT-9868](https://atrainingtracker.atlassian.net/browse/ATT-9868) (`PASSED`) | **Parent Epic**: [ATT-235](https://atrainingtracker.atlassian.net/browse/ATT-235) (*Crash-Free Resilience*)  
**Target Release**: `V5.0.0` | **Active Sprint**: `2026-11-28_03_Nacht` (carryover from `2026-11-28_02_Spät`) | **Requirements & Tests**: `REQ-STB-028` (`.1`–`.5`) $\leftrightarrow$ `TST-STB-028` (`.1`–`.5`) `[Verified]`  
**Branch**: `feature/ATT-9827` | **Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-9827/`](../test_evidence/tickets/ATT-9827/) | **Date**: `2026-11-28`

---

## 1. Executive Summary
Forensic parsing of the authentic 533 MiB Pixel 10 HPROF dump (`2026-11-27_200148_401MB.hprof`, `401.00 MB / 78.3%` Java heap, `197 MB` native growth) isolated 5 compounding memory retainers/churn sources and resolved all 5 per the Gate 3 Rev 2 approved blueprint (plus Stage 6 Bounce 1 hardening):
1. **Pre-Destroy `CleanupMapView` (`REQ-STB-028.1`)**: Added `CleanupMapView.kt` (`114/1,500` LoC) + `MapViewTeardownCoordinator` and wired `mapViewFactory = ::CleanupMapView` across all 7 `GoogleMap(...)` call sites (`ATrainingTrackerMap`, `PathPreviewMap`, `KnownLocationsScreen`, `PeriodSummaryCard`, `ManualClusterScreen`, `LapEditBottomSheet`, `EditKnownLocationDialog`), strictly preserving `GoogleMapOptions().liteMode(true)`.
2. **Viewport-Culled Overlays & Keyed Arrows (`REQ-STB-028.2`)**: Added antimeridian-safe `MapViewportBounds.intersects(...)`, Null-Island-validated `MappablePath.resolveViewportBounds()`, O(1) `SegmentSummary` bounds population on `MapSegment`, `0.25`-hysteresis `visibleBounds` in `ATrainingTrackerMap`, off-screen culling for segments/non-active routes/climbs in `MapContentScope`, and `filterVisibleDirectionArrows` (`<= 30`/path) with `key(arrow.position)` in `MapLayers`.
3. **Bounded Climb Overview & Lazy Hydration (`REQ-STB-028.3`)**: Added extrema- and switchback-preserving `ClimbsDatabaseManager.downsampleClimbPathForOverview(maxPoints = 24)` + `getAllClimbsOverview()`, wired `LiveClimbsRepository.refreshClimbs()` to overview climbs with `getFullClimbById(id)`, atomic CAS `MutableStateFlow.update` in `setActiveLiveClimb`/`maybeHydrateActiveClimb` (`hydratedClimbId` updated strictly after CAS swap, preventing concurrent `updateTracking()` clobbering — Bounce 1 Finding 2), and `lastSegmentIndex = null` + formula re-resolve on active hydration, plus exception-guarded `loadFullClimb` / `hydrateClimbForDetailSafely` (`produceState` in `MapScreenWithTrack.kt`, rethrowing `CancellationException` and falling back to overview climb on transient DB errors — Bounce 1 Finding 3).
4. **3-Mode `TrackingMapStateFlowBuilder` (`REQ-STB-028.4`)**: Extracted `observeMapState()` into `TrackingMapStateFlowBuilder.kt` (`232/1,500` LoC; shrunk `TrackingViewModel.kt` `1,486 -> 1,386/1,500` LoC) gating via `flatMapLatest` on `(showMap, showElevationProfile, isUiActive)` so inactive/non-map tabs hold `0` upstream flows while `showElevationProfile && !showMap` emits only `activeNavigatedRoute`.
5. **Pre-Compiled Cluster Regex (`REQ-STB-028.5`)**: Hoisted shared `WorkoutClusterSimilarityMath.TRAILING_VARIANT_REGEX` across `WorkoutClusterSimilarityMath.kt` and `WorkoutClusterCorridorDetector.kt`.

---

## 2. Requirement & Verification Traceability Matrix
| Requirement | Test Spec | Verified Test Suites (Tier-1 `--rerun`) | Result | Living Docs |
| :--- | :--- | :--- | :---: | :---: |
| `REQ-STB-028.1` | `TST-STB-028.1` | `CleanupMapViewTest` (`4/4`), `MapPreviewLiteModeTest` (`6/6`) | **PASS** | `[Verified]` |
| `REQ-STB-028.2` | `TST-STB-028.2` | `MapOverlayViewportCullingTest` (`5/5`, incl. `createComposeRule()` `key` slot-stability), `MapMemoryChurnAndZoomIsolationTest` (`4/4`) | **PASS** | `[Verified]` |
| `REQ-STB-028.3` | `TST-STB-028.3` | `LiveClimbsBoundedOverviewTest` (`5/5`, incl. concurrent CAS & DB-error fallback/cancellation tests), `LiveClimbsRepositoryTest` (`20/20`), `ClimbsDatabaseManagerTest` (`10/10`), `RouteClimbsRepositoryTest` (`4/4`) | **PASS** | `[Verified]` |
| `REQ-STB-028.4` | `TST-STB-028.4` | `TrackingViewModelMapLifecycleTest` (`2/2`), `TrackingViewModelMapStateTest` (`6/6`), `SensorGridMapDecouplingComposeTest` (`2/2`) | **PASS** | `[Verified]` |
| `REQ-STB-028.5` | `TST-STB-028.5` | `WorkoutClusterSimilarityMathTest` (`1/1`), `ArchitectureConformanceContractTest` (`13/13`), `MapPeekSelectionSaverAndUiComposeTest` | **PASS** | `[Verified]` |

- **Tier-1 & Auto-Gate Scope Executed**: Targeted Bounce 1 verification suites (`LiveClimbsBoundedOverviewTest` `5/5`, `LiveClimbsRepositoryTest`, `CleanupMapViewTest`, `MapOverlayViewportCullingTest`, `MapPeekSelectionSaverAndUiComposeTest`) all `PASS` (`--rerun`), plus `tools/auto_gate.py --ticket ATT-9827 --tier tier-a --base-ref sprint/2026-11-28_03_Nacht --write-bundle --advance-jira` (full dependent Android test fan-out + SHA-256 manifest + 3 live-session screenshots).

---

## 3. Live Emulator Verification (`emulator-5554`, `Rule 7.6` / `Rule 8.5` — Bounce 1 Finding 1 Healed)
Installed `com.atrainingtracker.debug` inside one exclusive `python3 tools/agent_emulator.py exec --ensure` lock, seeded `Routes.db` (`Munich Olympiapark Loop (BIKE)` + offscreen Berlin route) & `Climbs.db` (`ATT-9827 Olympiaberg Climb`, 60-pt dense climb), ran `tools/replay_workout.py --headless --no-ble --agent --speed 1.0 tools/sample_workout.tcx`, selected the route, tapped `Start Tracking`, navigated across `Tracking` -> `default` (non-map telemetry tab) -> `Map` (`CleanupMapView` live vector tiles + live track + Royal Blue route overlay + `Cat 4` elevation profile), ran 3x `default <-> Map` teardown switches (`adb logcat -b crash -d` & `FATAL EXCEPTION`/`ANR` = `0`), and visually inspected all 3 PNGs via `read_file`:

| Active Tracking Tab (`Tracking`) | Non-Map Live Telemetry (`default`) | Live Map + Route + Climb (`Map`) |
| :---: | :---: | :---: |
| ![cockpit](img/ATT-9827_cockpit.png) | ![tab2](img/ATT-9827_tab2.png) | ![tab3](img/ATT-9827_tab3.png) |

- **Visual Check (`docs/design_guidelines.md` §5, `Rule 8.5`)**: Non-idle active tracking confirmed (`Pause Tracking`, ticking `active` timer & `dist.`, live speed sparkline on `default`, live `spd` + dark-blue track + Royal Blue active navigated route + `Cat 4` climb elevation profile on `Map`; emulator has no physical BLE HR sensor so `HR` stays `-- bpm`). All 3 MD5 hashes distinct; zero crashes/clipping/regressions (`0` UI string/layout changes).
- **Physical Pixel 10 (`66020DLCR002FL`)**: Untouched during Phase 2 per `Rule 7.6`; long-ride heap telemetry confirmation occurs naturally on PO's next outdoor ride after release/Ceremony 2 deploy.

---

## 4. Invariants & Governance
- Zero SQLite schema changes (`DB_VERSION` unchanged); zero UI string edits; `GoogleMapOptions().liteMode(true)` preserved; `TrackingViewModel.kt = 1,386/1,500` LoC; `verify_requirement_governance.py` exit `0`; `feature/ATT-9827` preserved intact for Stage 6 Cold Review (`Final Review (Agent)`).
