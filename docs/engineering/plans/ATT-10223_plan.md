# Stage 3 Implementation Plan: ATT-10223 — Turn-by-Turn Navigation Windowing, Concurrency, Audio Stream & Edge-Case Fixes

**Ticket**: `ATT-10223` (`5 SP`, `Bug`, `tier-a`, `severity-critical`) | **Epic**: `ATT-2564` | **Target Release**: `V5.0.0`  
**Requirements**: `REQ-MAP-028` (`.4`–`.7`), `REQ-MAP-026` (`.3`) | **Tests**: `TST-MAP-030` (`.1`–`.4`), `TST-MAP-028` (`.3`) | **Code Lock**: Active (`0` edits in `app/src/`)  
**Author**: AI Agent 1 (Lane 1 Author) | **Date**: 2026-12-16

---

## 1. SWE.2 Architectural Design
* **1A. Windowed Projection, Safe Clamping & Scaled Hysteresis (`TurnByTurnNavigationEngine.kt`, `REQ-MAP-028.4`)**:
  * Add `private var lastSegmentIndex: Int? = null`, reset to `null` in `setActiveRoute()` and whenever `isCurrentlyOffRoute` becomes `true` (so off-route rejoin uses global polyline search).
  * Reject non-finite `(locLat, locLng)` early (returning `_navigationState.value` unchanged). Sanitize `tuningConfig.offRouteCorridorThresholdMeters` (`> 0f && isFinite()`) and `turnCueCountdownDistanceMeters` (`>= 0f && isFinite()`) against `TuningPreferencesDefaults`.
  * Replace unwindowed `GeoMath.projectOntoPolyline` with `PolylineProgressTracker.projectLocation(path, LatLng(locLat, locLng), lastSegmentIndex = if (isCurrentlyOffRoute) null else lastSegmentIndex, maxCorridorMeters = offRouteCorridorMeters)` (`§5.3`; `PolylineProgressTracker.kt` reused untouched).
  * Guard `originDist` (`.isFinite()`) and `safeTotalDist = if (rawTotal.isFinite() && rawTotal > 0.0) rawTotal else 0.0` before finite-guarded `coerceIn(0.0, safeTotalDist)`.
  * Scale recovery hysteresis via `recoveryHysteresisMeters = offRouteCorridorMeters * 0.6` (`30 m` at default `50 m`, `12 m` at `20 m`, `60 m` at `100 m`, `120 m` at `200 m`). On `crossTrackDist > offRouteCorridorMeters`: increment `consecutiveOffRouteFixes` (leaving `lastSegmentIndex` untouched on fix 1–2 glitches to avoid opposite-leg poisoning) and enter `isCurrentlyOffRoute = true; lastSegmentIndex = null` at `>= 3`. On `crossTrackDist <= offRouteCorridorMeters`: reset `consecutiveOffRouteFixes = 0` unconditionally, and when `!isCurrentlyOffRoute || crossTrackDist <= recoveryHysteresisMeters`, set `isCurrentlyOffRoute = false` and lock `lastSegmentIndex = projection.segmentIndex`.
* **1B. Synchronized State, Fault-Contained Collectors & Cue-ID Transition Alerts (`TurnByTurnNavigationRepository.kt`, `REQ-MAP-028.5`)**:
  * Introduce private `stateLock = Any()` serializing all reads/writes of `previousState`, `activeConfig`, and `navigationEngine` calls across all 3 collectors (`tuningConfigFlow`, `activeNavigatedRouteId`/`allRoutes`, `currentLocation`).
  * Attach a plain-JVM-safe `CoroutineExceptionHandler` (`runCatching { Log.e(...) }`) to both the default `scope` (`SupervisorJob() + Dispatchers.Default + exceptionHandler`) and every `scope.launch(exceptionHandler)` collector so uncaught failures never crash the app or kill sibling collectors (preserving `CancellationException` propagation).
  * Snapshot `(prev, curr, configSnapshot, shouldAutoClear)` inside `synchronized(stateLock)`, then invoke `dispatchAlertsIfTriggered()` and `routesRepository.setActiveNavigatedRoute(null)` strictly **outside** `stateLock` (zero Binder IPC under repo lock per `REQ-STB-034.3`).
  * In `dispatchAlertsIfTriggered()`: compute `val cueChanged = curr.upcomingCue != null && (prev.upcomingCue?.id != curr.upcomingCue.id || prev.upcomingCue?.distanceFromStart != curr.upcomingCue.distanceFromStart)`; fire `playApproachAlert()` when `curr.isApproaching && (!prev.isApproaching || cueChanged)` and `playTurnNowAlert()` when `curr.isTurnNow && (!prev.isTurnNow || cueChanged)`.
* **1C. Outdoor-Audible `STREAM_MUSIC` & Thread-Safe `ToneGenerator` Lifecycle (`NavigationAudioAlertManager.kt`, `REQ-MAP-028.6`, `§3.4`)**:
  * Add `internal constructor(toneGeneratorFactory: (streamType: Int, volume: Int) -> ToneGenerator?)` with public secondary `constructor(toneGeneratorProvider: (() -> ToneGenerator?)? = null)` defaulting to `ToneGenerator(AudioManager.STREAM_MUSIC, 80)` (`AUDIO_STREAM_TYPE = AudioManager.STREAM_MUSIC`, `TONE_VOLUME = 80`), preserving 100% source/binary compatibility and enabling behavioral stream verification without source-grepping (`§5.4`).
  * Guard lazy `toneGenerator` creation, `playTone()`, and `release()` with private leaf `lock = Any()` + `isReleased: Boolean` flag: `playTone()` no-ops after `release()`; `release()` is idempotent and mutually exclusive with `startTone()`; `runCatching`-guard `Log.w` for plain-JVM safety (`§5.1`).
* **1D. Turn Classification, Antimeridian Wrapping & Waypoint Guard (`TurnCueDetector.kt`, `WaypointDistanceCalculator.kt`, `REQ-MAP-028.7`, `REQ-MAP-026.3`)**:
  * In `TurnCueDetector.classifyTurn()`: return `TurnDirection.STRAIGHT` when `!deltaDegrees.isFinite() || deltaDegrees == 0f || absDelta < config.thresholdSlightDeg`; guard `computeSignedAngleDelta()` returning `0f` on non-finite bearings.
  * Add `internal fun interpolateLongitude(lon0: Double, lon1: Double, t: Double): Double` wrapping `deltaLon` into `[-180.0, 180.0]` and normalizing output into `[-180.0, 180.0]`, replacing raw linear longitude interpolation at all 4 chord-boundary sites (`:228, :249, :271, :292`).
  * In `WaypointDistanceCalculator.projectWaypoints()`: guard `originDist` (`.isFinite()`) and `safeTotalDist = if (rawTotalDist.isFinite() && rawTotalDist > 0.0) rawTotalDist else 0.0` before finite-guarded `coerceIn(0.0, safeTotalDist)`.

---

## 2. Target LoC Budgets & File Plan (`REQ-PRO-129.2`)
*Exact `wc -l` verified on `feature/ATT-10223` (`0` edits to `app/src/` prior to Gate 3 PASS). No `docs/architecture/detailed_design/` files cover `routes/` (`0` SWE.3 edits); `0` UI/string changes.*

| File | Current LoC | Target LoC Ceiling | Responsibility |
| :--- | ---: | :--- | :--- |
| `routes/TurnByTurnNavigationEngine.kt` | `150` | `<= 195 / 1,500` | Windowed `PolylineProgressTracker.projectLocation`, `lastSegmentIndex` lifecycle, safe clamping, `0.6 × threshold` hysteresis |
| `routes/TurnByTurnNavigationRepository.kt` | `148` | `<= 195 / 1,500` | `stateLock` synchronization, `CoroutineExceptionHandler`, outside-lock alert dispatch, cue-ID transition triggers |
| `routes/NavigationAudioAlertManager.kt` | `97` | `<= 135 / 1,500` | `AudioManager.STREAM_MUSIC` (`§3.4`), behavioral factory constructor, leaf-locked lazy/release `ToneGenerator` lifecycle |
| `routes/TurnCueDetector.kt` | `477` | `<= 510 / 1,500` | `classifyTurn(0f/NaN/Infinity)` -> `STRAIGHT`, finite `computeSignedAngleDelta`, `±180°` `interpolateLongitude` |
| `routes/WaypointDistanceCalculator.kt` | `68` | `<= 85 / 1,500` | Safe finite/non-negative `originDist`/`totalDist` clamping guard |
| `geo/PolylineProgressTracker.kt` | `251` | `251` *(0 edits)* | Reused unmodified canonical windowed projection engine (`§1.1`, `§5.3`) |

---

## 3. Atomic Implementation Sequence (Stage 4 — Strictly Post-Gate-3 `PASS`)
1. **Step 0 (`Rule 4.1` Code Lock)**: Run `python3 tools/jira_util.py check-gate <GATE3_SUBTASK_KEY>` (`GATE_PASSED`) before editing `app/src/`.
2. **Step 1 (`REQ-MAP-028.4`)**: Update `TurnByTurnNavigationEngine.kt` (windowed projection, `lastSegmentIndex` tracking/reset, finite clamping, `0.6 × threshold` Schmitt hysteresis).
3. **Step 2 (`REQ-MAP-028.5`)**: Update `TurnByTurnNavigationRepository.kt` (`stateLock`, `CoroutineExceptionHandler`, outside-lock dispatch, cue-ID transition alerts).
4. **Step 3 (`REQ-MAP-028.6`)**: Update `NavigationAudioAlertManager.kt` (`STREAM_MUSIC` default, factory constructor, synchronized lazy/release lifecycle).
5. **Step 4 (`REQ-MAP-028.7`, `REQ-MAP-026.3`)**: Update `TurnCueDetector.kt` (`classifyTurn`/`computeSignedAngleDelta`/`interpolateLongitude`) and `WaypointDistanceCalculator.kt` (safe `coerceIn` guard).
6. **Step 5 (`TST-MAP-030.1`–`.4`, `TST-MAP-028.3` & Verification)**: Extend all 5 unit test suites with method-level `@Tst(...)` annotations; run Tier-1 tests, `:app:detekt`, `verify_requirement_governance.py`, and `tools/auto_gate.py --ticket ATT-10223 --tier tier-a --write-bundle`.

---

## 4. Pre-Submission Architectural Self-Check (`ATT-10186`)
* **Invariants**: Default `50 m -> 30 m` hysteresis exact parity; 3-fix off-route debounce; `25 m` `isTurnNow` & `20 m` cue-pass offset; `turnAudioAlertsEnabled = false` mute; auto-selected route unselection (`ATT-3326`); `0` SQLite/UI/string changes; live callers verified in `TrackingTabsScreen.kt:410`, `SensorGridScreen.kt:336`, `GpxRouteImporter.kt:175`, `TcxCourseParser.kt:190` (`Rule 81`).
* **Concurrency & Dispatcher Ownership**: All 3 `TurnByTurnNavigationRepository` collectors run on `Dispatchers.Default` under `SupervisorJob + CoroutineExceptionHandler`; lock hierarchy is strictly acyclic `TurnByTurnNavigationRepository.stateLock -> TurnByTurnNavigationEngine (monitor)`; `NavigationAudioAlertManager` uses an independent leaf `lock` strictly outside `stateLock` (zero Binder IPC under repo lock, `REQ-STB-034.3`).
* **Failure & Rollback Behavior**: Non-finite GPS/config/distance inputs degrade safely without throwing `IllegalArgumentException`; collector exceptions are logged via `runCatching { Log.e }` and isolated per collector; `ToneGenerator` construction/playback/release exceptions are contained and post-release playback no-ops; isolated on `feature/ATT-10223`.
* **Explicit Test Contract & `@Tst` Linkage (`TST-MAP-030.1`–`.4`, `TST-MAP-028.3`)**:
  `./gradlew :app:testDebugUnitTest --rerun --tests "com.atrainingtracker.trainingtracker.routes.TurnByTurnNavigationEngineTest" --tests "com.atrainingtracker.trainingtracker.routes.TurnAlertTriggersTest" --tests "com.atrainingtracker.trainingtracker.routes.NavigationAudioAlertManagerTest" --tests "com.atrainingtracker.trainingtracker.routes.TurnCueDetectorTest" --tests "com.atrainingtracker.trainingtracker.routes.WaypointDistanceCalculatorTest" --tests "com.atrainingtracker.trainingtracker.geo.GeoMathTest" --tests "com.atrainingtracker.trainingtracker.build.ArchitectureConformanceContractTest" --tests "com.atrainingtracker.trainingtracker.build.SystemArchitectureDesignContractTest"`
