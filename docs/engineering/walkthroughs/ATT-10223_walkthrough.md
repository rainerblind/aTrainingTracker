# Stage 5 Verification Walkthrough: ATT-10223 — Turn-by-Turn Navigation Windowing, Concurrency, Audio Stream & Edge-Case Fixes

**Ticket**: `ATT-10223` (`5 SP`, `Bug`, `tier-a`, `severity-critical`) | **Epic**: `ATT-2564` | **Target Release**: `V5.0.0`  
**Branch**: `feature/ATT-10223` (preserved intact for Stage 6 Cold Review) | **Gate 3**: `ATT-10610` (`Erledigt`, PASS)  
**Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-10223/`](../test_evidence/tickets/ATT-10223/) | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-16

---

## 1. Summary of Changes (All 4 Defect Groups + Gate 3 Hardening Notes)
1. **Windowed Projection, Safe Distance Clamping & Scaled Hysteresis (`TurnByTurnNavigationEngine.kt`, `181 / 195` LoC, `REQ-MAP-028.4`)**:
   - Wired stateful `PolylineProgressTracker.projectLocation(..., lastSegmentIndex, maxCorridorMeters = offRouteCorridorMeters)` (`§5.3`), preserving `lastSegmentIndex` across isolated 1–2 fix GPS glitches, resetting to `null` on `setActiveRoute()` and off-route entry (`>= 3` fixes) for global rejoin, and allowing closed-loop Lap-2 restart recovery (`PolylineProgressTracker.kt` reused untouched).
   - Guarded non-finite `(locLat, locLng)`, `originDist`, `alongTrackDistance`, `rawCurrentDist`, `totalDist <= 0.0 / NaN`, and non-finite `TuningConfig` thresholds before `coerceIn(0.0, safeTotalDist)`.
   - Scaled off-route recovery hysteresis to `0.6 × offRouteCorridorThresholdMeters` (`30 m` at default `50 m`, `12 m` at `20 m`, `60 m` at `100 m`) and reset `consecutiveOffRouteFixes = 0` on any in-corridor fix to eliminate false alarms from isolated glitches.
2. **Thread-Safe State, Fault-Isolated Collection & Cue-ID Transition Alerts (`TurnByTurnNavigationRepository.kt`, `183 / 195` LoC, `REQ-MAP-028.5`)**:
   - Guarded `previousState`, `activeConfig`, and `navigationEngine` invocations under private `stateLock` across all 3 collectors while dispatching `NavigationAudioAlertManager` Binder IPC and `routesRepository.setActiveNavigatedRoute(null)` strictly outside `stateLock` (`REQ-STB-034.3`).
   - Added child `SupervisorJob(scope.coroutineContext[Job])` + plain-JVM-safe `CoroutineExceptionHandler` (`runCatching { Log.e }`) so an uncaught exception in one collector never crashes the process or cancels sibling collectors while preserving `CancellationException` propagation.
   - Updated `dispatchAlertsIfTriggered()` to fire `playApproachAlert()` and `playTurnNowAlert()` on cue identity transitions (`prevCue.id != currCue.id || prevCue.distanceFromStart != currCue.distanceFromStart`) even when `isApproaching` / `isTurnNow` remains `true` across consecutive cues.
3. **Outdoor-Audible `STREAM_MUSIC` (`§3.4`) & Thread-Safe `ToneGenerator` Lifecycle (`NavigationAudioAlertManager.kt`, `125 / 135` LoC, `REQ-MAP-028.6`)**:
   - Routed default `ToneGenerator` to `AudioManager.STREAM_MUSIC` (volume `80`) via an internal factory constructor preserving full `NavigationAudioAlertManager { ... }` source/binary compatibility.
   - Guarded single-attempt lazy init (`isInitialized`), `playTone()`, and idempotent `release()` (`isReleased`) under private leaf `lock` with plain-JVM-safe `runCatching { Log.w }` (`§5.1`).
4. **`TurnCueDetector` & `WaypointDistanceCalculator` Edge Guards (`TurnCueDetector.kt` `503 / 510` LoC, `WaypointDistanceCalculator.kt` `74 / 85` LoC, `REQ-MAP-028.7`, `REQ-MAP-026.3`)**:
   - Fixed `TurnCueDetector.classifyTurn()` so `0f`, `-0f`, sub-threshold (`|delta| < thresholdSlightDeg`), `NaN`, and `±Infinity` classify as `TurnDirection.STRAIGHT` (and `computeSignedAngleDelta()` returns `0f` on non-finite bearings).
   - Added `interpolateLongitude()` wrapping both `deltaLon` and output into `[-180.0, 180.0]` across all 4 chord-window interpolation sites (`±180°` antimeridian-safe).
   - Guarded `WaypointDistanceCalculator.projectWaypoints()` against negative/`NaN`/`Infinity` `originDist`, `alongTrackDistance`, and `totalDist` before `coerceIn(0.0, safeTotalDist)`.

---

## 2. Verification Evidence (Tier-1 Targeted Suites + `auto_gate.py --tier tier-a`)
* **Emulator Check**: `agent_emulator.py check-install-required --base sprint/2026-12-16_01_Früh --head feature/ATT-10223` -> `INSTALL_REQUIRED=false` (pure non-UI `routes/` logic; `0` UI/Compose/string/schema changes).
* **`auto_gate.py --tier tier-a` Verification (via `--verify-warm`)**: `234/234` dependent Android unit tests PASS across `35` suites (`0` fail/err/skip, `0` Kotlin warnings on modified files, diff-scoped `:app:detekt` `0` findings across `10` modified `.kt` files, LoC budgets & `REQ-PRO-161` `Q1`–`Q5` PASS).
* **Living Docs**: Promoted `REQ-MAP-028` (`.4`–`.7`), `REQ-MAP-026` (`.3`), `TST-MAP-030` (`.1`–`.4`), and `TST-MAP-028` (`.3`) to `[Verified]` (`v1.0.69`), synced `docs/requirements.md` & `docs/tests.md`, and archived SHA-256 evidence bundle under `docs/engineering/test_evidence/tickets/ATT-10223/`.

| Verification Suite / Check | Result | Scope & Key Assertions Verified (`TST-MAP-030.1`–`.4`, `TST-MAP-028.3`) |
| :--- | :---: | :--- |
| `TurnByTurnNavigationEngineTest` | `PASS` | `TST-MAP-030.2`: out-and-back windowed continuity, single-glitch non-poisoning, `setActiveRoute` & off-route rejoin reset, closed-loop Lap-2 restart recovery, scaled `0.6 × threshold` hysteresis (`20 m -> 12 m`, `50 m -> 30 m`, `100 m -> 60 m`), in-corridor counter reset, negative/`NaN`/`Infinity` clamping. |
| `TurnAlertTriggersTest` | `PASS` | `TST-MAP-030.3`: back-to-back cues inside countdown & turn-now zones fire on cue-ID transitions without same-cue duplicates; non-supervisor scope fault isolation via child `SupervisorJob` + `CoroutineExceptionHandler`; 3-thread `Dispatchers.Default` concurrency stress. |
| `NavigationAudioAlertManagerTest` | `PASS` | `TST-MAP-030.4`: behavioral `AudioManager.STREAM_MUSIC` (`!= STREAM_NOTIFICATION`, vol `80`), single-attempt lazy init on null/failing factory (`§5.1`), post-release no-op & idempotent `release()`, 4-thread concurrent `play*()`/`release()` stress. |
| `TurnCueDetectorTest` | `PASS` | `TST-MAP-030.1`: `classifyTurn(0f/-0f/NaN/±Infinity/±10f/threshold=0f) == STRAIGHT`, `interpolateLongitude` `±180°` wrapping, straight & `90°` right-turn antimeridian route detection. |
| `WaypointDistanceCalculatorTest` | `PASS` | `TST-MAP-028.3`: negative, `NaN`, and `Infinity` `originDist`/`totalDist` produce finite non-negative sorted `distanceFromStart` without `IllegalArgumentException`. |
| `GeoMathTest`, `ArchitectureConformanceContractTest`, `SystemArchitectureDesignContractTest` | `PASS` | Projection parity, LoC ceilings (`181/195`, `183/195`, `125/135`, `503/510`, `74/85` — all `<< 1,500`), and system architecture symbol contracts. |
| `verify_requirement_governance.py` & `auto_gate.py --tier tier-a` | `PASS` | `REQ-PRO-161` `Q1`–`Q5`, 100% shard/index/SYSREQ/Chesterton's Fence parity, diff-scoped `:app:detekt` `0` findings, dependent test fan-out, and SHA-256 evidence bundle archived. |
