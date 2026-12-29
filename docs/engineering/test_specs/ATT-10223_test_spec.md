# Stage 2 Requirement & Test Specification: ATT-10223 — Turn-by-Turn Navigation Windowing, Concurrency, Audio Stream & Edge-Case Fixes

**Ticket**: `ATT-10223` (`5 SP`, `Bug`, `tier-a`, `severity-critical`) | **Epic**: `ATT-2564` | **Target Release**: `V5.0.0`  
**Refined IDs**: `REQ-MAP-028` (`.4`–`.7`), `REQ-MAP-026` (`.3`) | `TST-MAP-030` (`.1`–`.4`), `TST-MAP-028` (`.3`)  
**Localization Parity**: `N/A — 0 string changes` | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-16

---

## 1. Formal Requirement Refinements (`REQ-PRO-161` Q1–Q5 Compliant)

### `REQ-MAP-028` (`[Planned]`, `SYSREQ-TRK-009`, `SYSREQ-TRK-006`) — *Priority*: High | *Type*: Functional | *Verification*: Unit, Integration, On-Device Manual
1. **Windowed Route Projection, Safe Clamping & Scaled Off-Route Hysteresis (`REQ-MAP-028.4`)**: `TurnByTurnNavigationEngine` SHALL maintain stateful windowed segment progress (`PolylineProgressTracker.projectLocation`) reset on route change or off-route rejoin, guard cumulative route distance clamping against negative or non-finite bounds, reset consecutive off-route fix counts on any in-corridor fix, and scale off-route recovery hysteresis proportionally (`0.6 × offRouteCorridorThresholdMeters`) so loops and out-and-back routes do not jump legs and isolated glitches do not trigger false alarms.
2. **Thread-Safe Navigation State, Fault-Isolated Collection & Cue-ID Transition Alerts (`REQ-MAP-028.5`)**: `TurnByTurnNavigationRepository` SHALL serialize navigation state and configuration updates safely across concurrent observation streams with uncaught-exception fault containment and trigger approach and turn-now audio alerts both on rising state edges and whenever the active upcoming cue identity transitions while already inside the countdown or execution zone.
3. **Outdoor-Audible Audio Stream & Thread-Safe Tone Lifecycle (`REQ-MAP-028.6`)**: `NavigationAudioAlertManager` SHALL route navigation chimes through the outdoor-audible media audio stream (`AudioManager.STREAM_MUSIC`, avoiding ringer/notification stream muting on Vibrate/Silent mode) and guard tone playback and hardware release under mutually exclusive lifecycle control so post-release or concurrent playback calls never fail.
4. **Neutral/Non-Finite Turn Classification & Antimeridian Chord Wrapping (`REQ-MAP-028.7`)**: `TurnCueDetector` SHALL classify `0°`, sub-threshold (`|delta| < thresholdSlightDeg`), and non-finite (`NaN`/`Infinity`) heading deltas as `TurnDirection.STRAIGHT` and wrap chord-window longitude interpolation across the `±180°` antimeridian so routes crossing the International Date Line produce accurate turn bearings.

### `REQ-MAP-026` (`[Planned]`, `SYSREQ-TRK-009`) — *Priority*: Medium | *Type*: Functional | *Verification*: Unit, Integration
1. **Finite Non-Negative Waypoint Distance Clamping (`REQ-MAP-026.3`)**: `WaypointDistanceCalculator` SHALL guard cumulative origin and total route distances against negative or non-finite values before clamping projected waypoint distances to valid non-negative bounds and sorting waypoints in ascending distance order.

### Requirement Archaeology & Chesterton's Fence Audit
- **Original Requirement ID & Target**: `REQ-MAP-028` (`TST-MAP-030`) & `REQ-MAP-026` (`TST-MAP-028`) in `docs/requirements/req_maps_navigation.md` (`TurnByTurnNavigationEngine.kt`, `TurnByTurnNavigationRepository.kt`, `NavigationAudioAlertManager.kt`, `TurnCueDetector.kt`, `WaypointDistanceCalculator.kt`).
- **Historical Origin & Commit Trace**: `ATT-1450`/`ATT-1759` (`REQ-MAP-028`), `ATT-58` (`REQ-MAP-026`), `0fa447f3` (`ATT-3326` auto-unselect), `7aabbd0c`/`8bbde3c6` (`ATT-3494`/`ATT-4460` chord windowing), `3346dda4` (`ATT-8133` `GeoMath`), `8e7c5866` (`ATT-10445` Q1–Q5 restructuring).
- **Root Reason for Existing Formulation**: 3-fix off-route debounce with `30 m` recovery at default `50 m` corridor, edge-triggered audio chimes to avoid 1-Hz spam, geometric curvature classification, and monotonic `[0, totalDist]` waypoint projection.
- **Preservation of Core Invariants**: Default `50 m -> 30 m` hysteresis exact parity, 3-fix debounce, 25 m `isTurnNow` & 20 m cue-pass window, `turnAudioAlertsEnabled = false` mute, auto-selected route unselection, public `TurnNavigationState`/`TurnCue`/`TurnDirection` contracts, and `NavigationAudioAlertManager { ... }` constructor compatibility.

---

## 2. 9-Language Localization Parity Audit
`N/A — 0 string changes` (pure navigation engine, repository, audio stream, and geometry fixes; zero XML string or Compose UI modifications across all 9 canonical locales).

---

## 3. Acceptance Criteria Mapping & Traceability Matrix (`TST-MAP-030`, `TST-MAP-028`)
| Test ID | Target Suite (`app/src/test/...`) | Verification Scope (`@Tst` Methods & Given-When-Then ACs) | Maps To |
| :--- | :--- | :--- | :--- |
| `TST-MAP-030.1` | `TurnCueDetectorTest.kt` | `classifyTurn(0f / -0f / NaN / ±Infinity / ±10f / 0f with thresholdSlightDeg=0f)` -> `STRAIGHT`; `interpolateLongitude` & `detectGeometricCues` on `±180°` antimeridian-crossing routes wrap cleanly in `[-180, 180]` without bogus turns. | `REQ-MAP-028.7` |
| `TST-MAP-030.2` | `TurnByTurnNavigationEngineTest.kt`, `GeoMathTest.kt` | Out-and-back / overlapping loop windowed `lastSegmentIndex` continuity (incl. isolated 1–2 fix outlier non-poisoning), reset on `setActiveRoute()` & off-route rejoin; negative/`NaN` `totalDist` & non-finite coord safety; scaled `0.6 × threshold` recovery at `20 m -> 12 m`, `50 m -> 30 m`, `100 m -> 60 m` & in-corridor `consecutiveOffRouteFixes` reset preventing false off-route alarms. | `REQ-MAP-028.4` |
| `TST-MAP-030.3` | `TurnAlertTriggersTest.kt` | Back-to-back cues spaced `< countdown` (e.g. `60 m`) and `< 25 m` (`40 m` chicane) fire `playApproachAlert()` & `playTurnNowAlert()` on cue-ID transitions with zero duplicate firing on same-cue ticks; multi-threaded config/route/location stress race-free; `CoroutineExceptionHandler` contains collector failure without killing sibling collectors. | `REQ-MAP-028.5` |
| `TST-MAP-030.4` | `NavigationAudioAlertManagerTest.kt`, `SystemArchitectureDesignContractTest.kt` | Behavioral factory verification asserting `AudioManager.STREAM_MUSIC` (`§3.4`, never `STREAM_NOTIFICATION`) & volume `80`; null/throwing `ToneGenerator` plain-JVM safety (`§5.1`); post-release no-op & idempotent `release()`; concurrent `play*()`/`release()` thread-safety stress test. | `REQ-MAP-028.6` |
| `TST-MAP-028.3` | `WaypointDistanceCalculatorTest.kt` | Negative `totalDist`, `NaN`/`Infinity` `totalDist` & `originDist` never throw `IllegalArgumentException` and produce finite non-negative sorted `distanceFromStart` values. | `REQ-MAP-026.3` |
