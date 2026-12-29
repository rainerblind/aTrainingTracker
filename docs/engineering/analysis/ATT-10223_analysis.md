# Stage 1: Problem Domain & Root Cause Analysis — ATT-10223: Turn-by-Turn Navigation Windowing, Concurrency, Audio Stream & Edge-Case Fixes

**Ticket**: `ATT-10223` (`5 SP`, `Bug`, `tier-a`, `severity-critical`) | **Epic**: `ATT-2564` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-16_01_Früh` | **Branch**: `feature/ATT-10223` | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-16

---

## 1. Domain Gap & Root Cause Analysis (RCA)
Originated from KW50 Code & Architecture Review `ATT-10180` (Finding **G-02 [Critical]**, `2026-12-06_dual_vendor_code_review_routes_domain_physiology_geo.md`):
1. **Unwindowed Projection, Unsafe `coerceIn` & Hardcoded `30 m` Hysteresis (`TurnByTurnNavigationEngine.kt:44-48, :104-119`)**:
   * `onLocationChanged()` calls unwindowed `GeoMath.projectOntoPolyline(path, locLat, locLng)` on every 1-Hz fix instead of stateful windowed `PolylineProgressTracker.projectLocation(..., lastSegmentIndex = ...)` (`docs/coding_standards.md §5.3`), causing random leg jumps on loops and out-and-back routes.
   * Line `:106` executes `coerceIn(0.0, totalDist)` without guarding `totalDist < 0.0` or non-finite (`NaN`/`Infinity`) distances, throwing `IllegalArgumentException`.
   * Line `:116` hardcodes `crossTrackDist <= 30.0` recovery regardless of `tuningConfig.offRouteCorridorThresholdMeters` (`20–200 m`). When threshold `> 30 m`, fixes in `(30 m, threshold]` never reset `consecutiveOffRouteFixes`, turning isolated GPS glitches minutes apart into false off-route alarms; when threshold `< 30 m` (e.g. `20 m`), recovery hysteresis disappears entirely.
2. **Unsynchronized Multi-Collector State, Missing `CoroutineExceptionHandler` & Suppressed Consecutive Turn Alerts (`TurnByTurnNavigationRepository.kt:46, :50-89, :99-116`)**:
   * Plain non-volatile `previousState` and `activeConfig` are mutated concurrently across 3 `Dispatchers.Default` collectors (`tuningConfigFlow`, `activeNavigatedRouteId`/`allRoutes`, `currentLocation`) with no lock and no `CoroutineExceptionHandler` on the default `SupervisorJob` scope (uncaught exceptions terminate the process).
   * `dispatchAlertsIfTriggered()` (`:99-106`) checks only `!prev.isApproaching && curr.isApproaching` (and `!prev.isTurnNow && curr.isTurnNow`), silently suppressing approach and turn-now chimes whenever passing Cue `N` advances directly to Cue `N+1` already inside the countdown (`<= 100–300 m`) or execution (`<= 25 m`) zone (`prev.upcomingCue?.id != curr.upcomingCue?.id`).
3. **Outdoor Audio Silence (`§3.4`) & `ToneGenerator` Thread Race (`NavigationAudioAlertManager.kt:38-47, :77-96`)**:
   * Instantiates `ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80)` which Android silences in Vibrate/Silent mode, violating `docs/coding_standards.md §3.4` (`STREAM_MUSIC` / `STREAM_ALARM` mandate).
   * Accesses non-volatile `toneGenerator` without synchronization between background `playTone()` (`Dispatchers.Default`) and `release()`, risking native use-after-free/`IllegalStateException`.
4. **`TurnCueDetector` & `WaypointDistanceCalculator` Edge Bugs (`TurnCueDetector.kt:226-296, :458-476`, `WaypointDistanceCalculator.kt:51-64`)**:
   * `classifyTurn(0f)` returns `SLIGHT_LEFT` and `classifyTurn(Float.NaN)` falls through to `SHARP_LEFT` (`±Infinity` -> `U_TURN`) instead of `STRAIGHT`.
   * All 4 chord-window boundary interpolations (`:228, :249, :271, :292`) compute `p0.longitude + t * (p1.longitude - p0.longitude)` without `[-180, 180]` antimeridian wrapping, projecting `±180°` segments onto `0°` longitude.
   * `WaypointDistanceCalculator.projectWaypoints()` (`:62`) calls `coerceIn(0.0, totalDist)` without guarding negative or non-finite `totalDist`/`originDist`.

---

## 2. Independent Peer Review & Verification (4-Augen-Prinzip — Rules 69 & 70)
Audited all 6 target files (`1,191` LoC total), `TurnCue.kt`, `GeoMath.kt`, `RouteAutoDetector.kt`, `TuningPreferencesDefaults.kt`, `VehicleDrivingAlertManager.kt`, `TrackingTabsScreen.kt:410`, `SensorGridScreen.kt:336`, `GpxRouteImporter.kt:175`, `TcxCourseParser.kt:190`, and 5 existing test suites. Verified all 4 G-02 claims plus **6 critical blind-spot guards**:
1. **Corridor-Aligned Window Tolerance**: `PolylineProgressTracker.projectLocation` defaults `maxCorridorMeters = 50.0`. Passing `maxCorridorMeters = offRouteCorridorMeters` prevents premature global fallback on wide corridors (`> 50 m`) while enabling global rejoin search once off-route (`lastSegmentIndex = null`).
2. **Single-Glitch Window Protection**: Updating `lastSegmentIndex = projection.segmentIndex` ONLY when `crossTrackDist <= offRouteCorridorMeters` (and clearing `lastSegmentIndex = null` upon `isCurrentlyOffRoute = true` or `setActiveRoute()`) prevents a 1–2 fix GPS outlier from poisoning `lastSegmentIndex` onto the opposite leg of an out-and-back route.
3. **Schmitt-Trigger Hysteresis (`0.6 × threshold`) + On-Route Counter Reset**: `recoveryHysteresisMeters = offRouteCorridorMeters * 0.6` reproduces the exact legacy `30.0 m` default at `50.0 m` (`12 m` at `20 m`, `60 m` at `100 m`, `120 m` at `200 m`). Resetting `consecutiveOffRouteFixes = 0` on ANY fix `<= offRouteCorridorMeters` while gating `isCurrentlyOffRoute = false` on `crossTrackDist <= recoveryHysteresisMeters` eliminates both false glitch accumulation and boundary chatter.
4. **Acyclic Lock Hierarchy & Outside-Lock Audio IPC**: Guarding `previousState`, `activeConfig`, and engine invocation under private `stateLock` while invoking `audioAlertManager.play*()` and `routesRepository.setActiveNavigatedRoute(null)` strictly **outside** `stateLock` yields an acyclic lock DAG (`stateLock -> navigationEngine`) with zero Binder IPC under repo lock (`REQ-STB-034.3`).
5. **Plain-JVM `android.util.Log` Safety (`§5.1`)**: Because `returnDefaultValues = false`, error-path `Log.w`/`Log.e` calls in `NavigationAudioAlertManager` and `TurnByTurnNavigationRepository` must be `runCatching`-guarded so JVM unit tests verifying exception paths never fail with `Method w/e not mocked`.
6. **Antimeridian & `0f`/`thresholdSlightDeg == 0f` Verification**: `RouteAutoDetector.computeDistanceMeters` and `computeBearing` use spherical trig (already `±180°`-periodic); fixing `TurnCueDetector` longitude interpolation removes its antimeridian distortion (while `GeoMath` segment projection across `±180°` belongs to `ATT-10228`). Guarding `if (!deltaDegrees.isFinite() || deltaDegrees == 0f)` before `absDelta < config.thresholdSlightDeg` ensures `0f` returns `STRAIGHT` even when `thresholdSlightDeg == 0f`.

---

### Requirement Archaeology & Chesterton's Fence Audit
- **Original Requirement ID & Target**: `REQ-MAP-028` (`TST-MAP-030`) Turn-by-Turn Navigation (`TurnByTurnNavigationEngine.kt`, `TurnByTurnNavigationRepository.kt`, `NavigationAudioAlertManager.kt`, `TurnCueDetector.kt`) and `REQ-MAP-026` (`TST-MAP-028`) Route Waypoints (`WaypointDistanceCalculator.kt`) in `docs/requirements/req_maps_navigation.md`.
- **Historical Origin & Commit Trace**: `ATT-1450`/`ATT-1759` introduced TBT navigation (`REQ-MAP-028`), `ATT-58` introduced waypoint projection (`REQ-MAP-026`), `0fa447f3` (`ATT-3326`) added auto-selected route off-route unselection, `7aabbd0c` (`ATT-3494`) & `8bbde3c6` (`ATT-4460`) refined `TurnCueDetector` continuous chord windows, `3346dda4` (`ATT-8133`) consolidated `GeoMath`, and `8e7c5866` (`ATT-10445`) restructured `req_maps_navigation.md` to Q1–Q5 format.
- **Root Reason for Existing Formulation**: `REQ-MAP-028` established 3-fix off-route debouncing, `<= 30 m` recovery hysteresis at the default `50 m` corridor, edge-triggered audio alerts to avoid 1-Hz chime spam, and geometric turn classification; `REQ-MAP-026` established monotonic `[0, totalDist]` waypoint projection.
- **Preservation of Core Invariants**: Preserves exact default `50 m` trigger / `30 m` recovery semantics, 3-fix debounce, 25 m `isTurnNow` & 20 m cue-pass offset, `turnAudioAlertsEnabled = false` mute, auto-selected route unselection (`ATT-3326`), `TurnNavigationState`/`TurnCue`/`TurnDirection` public APIs, and `NavigationAudioAlertManager { ... }` constructor compatibility.

---

## 4. Scope Bounding & Complexity Assessment (`ATT-1250`, `REQ-PRO-029`)
* **In Scope (`5 SP`, `tier-a`, no split)**: Fixes and unit tests across `TurnByTurnNavigationEngine.kt`, `TurnByTurnNavigationRepository.kt`, `NavigationAudioAlertManager.kt`, `TurnCueDetector.kt`, and `WaypointDistanceCalculator.kt`; living doc `[Planned]` refinement of `REQ-MAP-028`/`TST-MAP-030` & `REQ-MAP-026`/`TST-MAP-028`.
* **Out of Scope**: `GeoMath.kt`/`PolylineProgressTracker.kt` antimeridian/gate fixes (`ATT-10228`), `ReturnNavigationRepository`/`ForkNavigationRepository` (`ATT-10225`), Compose UI/`TrackingTabsScreen.kt`, SQLite schemas, and string resources (`0` UI/localization deltas).

---

## Change-Request Impact Analysis
* **Affected Requirements**: Refines `REQ-MAP-028` (adds atomic `REQ-MAP-028.4`–`.7`, `[Planned]`) & `REQ-MAP-026` (adds atomic `REQ-MAP-026.3`, `[Planned]`) in `docs/requirements/req_maps_navigation.md` and `TST-MAP-030` & `TST-MAP-028` (`[Planned]`) in `docs/tests/tst_maps_navigation.md`. **SYS.2/SYS.3 Impact (`REQ-PRO-131.4`)**: Zero new sensors, permissions, or external interfaces; existing `SYSREQ-TRK-006` and `SYSREQ-TRK-009` allocations in `docs/system/{sysreq_live_tracking.md, system_architecture.md, system_software_traceability.md}` already trace `REQ-MAP-028`, `REQ-MAP-026`, `TurnByTurnNavigationEngine.kt`, `TurnByTurnNavigationRepository.kt`, and `NavigationAudioAlertManager.kt` (`0` SYS doc edits needed).
* **Affected Architecture Elements**: `routes/TurnByTurnNavigationEngine.kt` (`150` LoC), `routes/TurnByTurnNavigationRepository.kt` (`148` LoC), `routes/NavigationAudioAlertManager.kt` (`97` LoC), `routes/TurnCueDetector.kt` (`477` LoC), `routes/WaypointDistanceCalculator.kt` (`68` LoC); reuses `geo/PolylineProgressTracker.kt` (`251` LoC, `0` edits). No SWE.3 `docs/architecture/detailed_design/` files cover `routes/` (`0` SWE.3 edits).
* **Verification Impact & Test Surface**: `TurnByTurnNavigationEngineTest.kt`, `TurnAlertTriggersTest.kt`, `NavigationAudioAlertManagerTest.kt`, `TurnCueDetectorTest.kt`, `WaypointDistanceCalculatorTest.kt`, `GeoMathTest.kt`, `ArchitectureConformanceContractTest.kt`, `SystemArchitectureDesignContractTest.kt`.
* **Risk Assessment & Invariants**: **HIGH (`tier-a`, `severity-critical`)** — governs live outdoor turn-by-turn guidance, multi-collector concurrency, and audible safety alerts. Mitigated by Schmitt-trigger hysteresis preserving `50 m -> 30 m` default, acyclic `stateLock -> navigationEngine` ordering, leaf-locked `ToneGenerator` lifecycle on `STREAM_MUSIC`, strict finite/range guards, and Gate 3 review before any `app/src/` edits.
