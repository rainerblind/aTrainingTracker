# Weekly Dual-Vendor Code & Architecture Review: `routes, domain, physiology & geo` (`2026-KW50`)

**Document ID**: `DOC-REV-CODE-2026-12-06-RDPG`  
**Version**: `1.0.0`  
**Status**: Reviewed  
**Approver**: Pending PO Sign-Off  

- **Date**: `2026-12-06`
- **Governing Ticket**: [ATT-10180](https://rainerblind.atlassian.net/browse/ATT-10180) (*[Verbesserung] Dual-Vendor Gemini and Claude Code Review - routes, domain, physiology & geo (2026-KW50)*, Epic `ATT-232`, `tier-b`, `2 SP`)
- **Standard**: ASPICE 4.0 `SWE.2`, `SWE.3.BP4`, `SWE.4.BP2`, `SUP.1.BP1/BP3` | **Requirement**: `REQ-PRO-095`
- **Audited Subsystems**:
  - `app/src/main/java/com/atrainingtracker/trainingtracker/routes/` (**25 files, 4,570 LoC**, incl. `parsers/` 2 files, 490 LoC)
  - `app/src/main/java/com/atrainingtracker/trainingtracker/domain/` (**7 files, 1,361 LoC**: `crop/`, `laps/`, `pauses/`)
  - `app/src/main/java/com/atrainingtracker/trainingtracker/physiology/` (**4 files, 2,781 LoC**)
  - `app/src/main/java/com/atrainingtracker/trainingtracker/zones/` (**4 files, 1,009 LoC**)
  - `app/src/main/java/com/atrainingtracker/trainingtracker/elevation/` (**7 files, 1,774 LoC**)
  - `app/src/main/java/com/atrainingtracker/trainingtracker/geo/` (**2 files, 616 LoC**)
  - `app/src/main/java/com/atrainingtracker/trainingtracker/location/` (**2 files, 442 LoC**)
  - **Total Production Audited**: **51 / 51 files (`12,553 LoC`)** + **59 / 59 direct unit test files (`15,262 LoC`)** + recent 20 commits (`b9ba0eea..9788c5a2`)
- **Audited Commit SHA**: `659807d5` (`sprint/2026-12-06_03_Nacht`)
- **Gemini Model**: `Google Gemini 4 Neon (High)` (`gemini-4-neon-high`)
- **Claude Model**: `PENDING / EXTERNAL HANDOFF REQUIRED (Claude Sonnet 5.5 High probe 42580ee8-d2f2-4777-ad0a-1cfbdb121204 & Opus probe 5ccb7bb6 stalled at step_index=0 despite 100% quota)`
- **Review Status**: **`PENDING / EXTERNAL HANDOFF REQUIRED`** (`Rule 3.5` / `ATT-8426` / `ATT-10095`)

---

## 1. Dual-Vendor Provenance & Claude Non-Simulation Protocol (`Rule 3.5` / `ATT-8426` / `ATT-10095`)

| Pass | Vendor | Model | Status | Verifiable Provenance |
| :--- | :--- | :--- | :--- | :--- |
| **Pass A (Blind Audit)** | Google | **Gemini 4 Neon High** (`gemini-4-neon-high`) | `COMPLETED` | Lane 2 Author (`--as agent1`), conversation `518c8765-89c9-42d8-93ad-08ef3d15649d`. Complete 100% file-by-file blind audit of all **51 / 51** production files (`12,553 LoC`) and automated + targeted inspection of all **59 / 59** direct unit test files (`15,262 LoC`), yielding **10** code-grounded findings (`G-01`..`G-10`: `5 Critical`, `5 Major`, `0 Minor`). |
| **Pass B (Independent Audit)** | Anthropic | **Claude Sonnet 5.5 High** (`claude-sonnet-5-5-high` / `MODEL_PLACEHOLDER_M405`) & **Claude Opus 5.5 High** (`MODEL_PLACEHOLDER_M402`) | **`PENDING / EXTERNAL HANDOFF REQUIRED`** | Coordinator spawned an independent blind Anthropic Claude Sonnet 5.5 High probe (`42580ee8-d2f2-4777-ad0a-1cfbdb121204`) at `2026-12-06T21:56:19Z` (`22:56:19 CET`) writing to `scratch/claude_review_ATT-10180.md` (alongside earlier Claude Opus 5.5 High probe `5ccb7bb6-680d-4482-8825-4b57fb832ccb`). Verified at `23:07:46 CET` (`>= 11 min 20 s` elapsed): both transcripts remained at `1` line (`step_index=0`, zero assistant steps, no output file created) despite `100%` weekly quota (sustained upstream Anthropic backend outage `RISK-011`). Per `Rule 3.5`, `ATT-8426`, and `ATT-10095`, **zero** Claude findings were simulated or fabricated, and status is truthfully recorded as **`PENDING / EXTERNAL HANDOFF REQUIRED`** (NOT `AUDITED_GEMINI_ONLY`, which is reserved strictly for verified `0%` Claude quota exhaustion). |

> **Severity Conflict Adjudication (`C49-10` / `ATT-10131`)**: Zero cross-vendor severity conflicts occurred because Pass B (Anthropic Claude) did not produce findings due to the sustained `RISK-011` upstream outage (`PENDING / EXTERNAL HANDOFF REQUIRED`). All 10 Gemini findings (`5 Critical`, `5 Major`, `0 Minor`) carry explicit impact/severity rationales below and will be cross-adjudicated once an external Claude pass is attached.

---

## 2. Audited Scope, Static Analysis Baselines & Test Evidence (`2026-KW50`)

### 2.1 Audited Production File Inventory (`51` Production Files, `12,553 LoC`)
- **`routes/` (`25` files, `4,570 LoC`)**: `TurnCueDetector.kt` (477), `parsers/GpxTrackpointParser.kt` (373), `RouteSegmentMatcher.kt` (358), `GpxRouteImporter.kt` (312), `ReturnCorridorSnapper.kt` (287), `TcxCourseParser.kt` (245), `ForkNavigationRepository.kt` (244), `ReturnNavigationRepository.kt` (222), `ElevationAwareEtaCalculator.kt` (217), `RouteDivergenceDetector.kt` (209), `RouteAutoDetector.kt` (197), `ForkRouteMatcher.kt` (169), `TurnByTurnNavigationEngine.kt` (150), `TurnByTurnNavigationRepository.kt` (148), `RouteWaypoint.kt` (125), `parsers/TrackpointModels.kt` (117), `TurnCue.kt` (101), `StravaRoutesSyncWorker.kt` (99), `NavigationAudioAlertManager.kt` (97), `HomeLocationResolver.kt` (95), `GeoUtils.kt` (91), `ForkModels.kt` (68), `WaypointDistanceCalculator.kt` (68), `AndroidGeoDistance.kt` (52), `ReturnNavigationState.kt` (49).
- **`domain/` (`7` files, `1,361 LoC`)**: `laps/LapSplitAndMoveCalculator.kt` (451), `pauses/WorkoutPauseStatistics.kt` (236), `crop/CropWorkoutMath.kt` (211), `pauses/SampleGapPauseDetector.kt` (156), `pauses/WorkoutPauseModels.kt` (141), `crop/VehicleDrivingTrimMath.kt` (137), `crop/CropCoordinator.kt` (29).
- **`physiology/` (`4` files, `2,781 LoC`)**: `PowerPhysiologyCalculator.kt` (1,365), `MmpDensityCalculator.kt` (871), `PowerHrDynamicsCalculator.kt` (420), `SlidingWindowPowerAccumulator.kt` (125).
- **`zones/` (`4` files, `1,009 LoC`)**: `HrvZoneComparisonMath.kt` (447), `ZoneCalculationMath.kt` (318), `ZoneValidator.kt` (186), `ZoneNumberParser.kt` (58).
- **`elevation/` (`7` files, `1,774 LoC`)**: `OfflineDemImporter.kt` (468), `OfflineDemStorage.kt` (375), `OfflineDemTilePlanner.kt` (282), `HgtDemReader.kt` (260), `ElevationService.kt` (250), `ElevationResult.kt` (80), `ElevationSource.kt` (59).
- **`geo/` (`2` files, `616 LoC`)**: `GeoMath.kt` (365), `PolylineProgressTracker.kt` (251).
- **`location/` (`2` files, `442 LoC`)**: `RegionNameResolver.kt` (260), `LocationNameResolver.kt` (182).
- **Recent Delta Commits (`20` commits `b9ba0eea..9788c5a2`)**: `ATT-10153` (CropWorkoutViewModel / Null-Island crop), `ATT-10047` (Skadi SRTM1 `.hgt.gz` DEM downloader & planner), `ATT-10046` (Offline `.hgt` DEM reader & route enrichment), `ATT-9904` & `ATT-9895` (workout pause statistics & map markers), `ATT-9891` (Detekt burn-down), `ATT-9837` (`VehicleDrivingTrimMath`), `ATT-9817` (MMP PR ceilings), `ATT-9821` & `ATT-9819` (MMP density heatmaps), `ATT-9720` (MMP benchmark backfill), `ATT-9627` & `ATT-9628` (physiological thresholds), `ATT-8135` (streaming TCX/GPX parsers), `ATT-8133` (`GeoMath` consolidation), `ATT-6035` (`AndroidGeoDistance`), `ATT-9360` (ACWR/sRPE).

### 2.2 Static Analysis Baselines, Safety Linters & KW49/KW50 Test Evidence
- **Automated Safety Linters (`tools/lint_*.py`, `check_secrets_hygiene.py`)**:
  - `lint_cursor_safety.py`: **PASS**
  - `lint_lifecycle_safety.py`: **PASS**
  - `lint_safe_enum.py`: **PASS**
  - `check_secrets_hygiene.py`: **PASS** (`13,117` tracked files clean)
- **Static Analysis Baselines (Exact Slice Counts — Lock-Considerate Baseline Audit)**:
  - **`app/detekt-baseline.xml`**: **382 / 8,168** entries (`4.7%`) across Kotlin files (`MagicNumber`: 151, `MaxLineLength`: 61, `ReturnCount`: 51, `CyclomaticComplexMethod`: 32, `ComplexCondition`: 25, `LongMethod`: 20, `LoopWithTooManyJumpStatements`: 12, `NestedBlockDepth`: 12, `TooGenericExceptionCaught`: 10, `UnusedParameter`: 2, `UnusedPrivateProperty`: 2, `LargeClass`: 1, `LongParameterList`: 1, `NewLineAtEndOfFile`: 1, `SwallowedException`: 1). Top hotspots: `PowerPhysiologyCalculator.kt` (89), `MmpDensityCalculator.kt` (39), `TurnCueDetector.kt` (26), `PowerHrDynamicsCalculator.kt` (24), `ElevationService.kt` (15), `HrvZoneComparisonMath.kt` (14), `ZoneCalculationMath.kt` (14), `LapSplitAndMoveCalculator.kt` (13), `RouteDivergenceDetector.kt` (13), `RouteAutoDetector.kt` (11), `RouteSegmentMatcher.kt` (10).
  - **`app/lint-baseline.xml`**: **0 / 128** entries in this slice.
  - **`app/pmd-baseline.xml`**: **0 / 62** entries in this slice (all 51 files are Kotlin).
- **KW49 Global Test & Kover Baseline (`docs/engineering/test_evidence/weekly_2026_KW49.md` / `.json`, `2026-12-05`)**:
  - Global unit suite: **9,762 / 9,762 PASS** (`0` failures, `0` errors, `0` skipped); global Kover: **`89.34%` Line / `69.67%` Branch**.
  - **Kover Governance Blindspot (`G-10`)**: None of the 7 audited packages (`routes/`, `domain/`, `physiology/`, `zones/`, `elevation/`, `geo/`, `location/`) are gated in `critical_packages` in `weekly_2026_KW49.json` (only `tracker`, `filters`, `devices`/`sensor` are gated).
- **Direct Slice Verification (`--verify-warm` Targeted Unit Tests on `sprint/2026-12-06_03_Nacht` at `659807d5`)**:
  - Targeted unit tests (`python3 tools/parallel_sprint_lock.py --verify-warm --ref sprint/2026-12-06_03_Nacht -- ./gradlew :app:testDebugUnitTest --rerun --tests ... --max-workers=2` across all 7 slice packages): **PASS — 59 suites, 458 / 458 tests passed** (`0` failures, `0` errors, `0` skipped; `BUILD SUCCESSFUL in 1m 2s`: `routes` 26/191, `domain` 5/38, `physiology` 4/47, `zones` 17/124, `elevation` 3/19, `geo` 2/23, `location` 2/16).

---

## 3. Independent Vendor Findings Summary

### 3.1 Google Gemini Findings (`gemini-4-neon-high`) — **10 Findings (`5 Critical`, `5 Major`, `0 Minor`)**

#### `G-01` [Critical] — `GpxTrackpointParser` Multi-Chunk XML `TEXT` Truncation & Missing XXE Hardening, `stripBomAndLeadingWhitespace` 1-Byte `PushbackInputStream` Crash/Short Read, plus `GpxRouteImporter` & `TcxCourseParser` `CancellationException` Swallowing, Null-Island & Altitude Bugs
- **Files**: `routes/parsers/GpxTrackpointParser.kt:140-144, :255-301, :308-346, :369`, `routes/parsers/TrackpointModels.kt:90-108`, `routes/GpxRouteImporter.kt:79-80, :110-118, :160-168, :179-180, :192, :238`, `routes/TcxCourseParser.kt:95-100, :176-187, :196, :224`
- **Details**:
  1. `GpxTrackpointParser.parseStreaming()` (`:255-301`) overwrites element fields (`wptName`, `wptDesc`, `currentAlt`, `currentTime`) on every `XmlPullParser.TEXT` event instead of accumulating in a `StringBuilder` until `END_TAG`. Because XML entities (`&amp;`, `&#x27;`), CDATA, and 8 KB buffer boundaries split element text across consecutive `TEXT` events, waypoint names/descriptions (`"Bäckerei & Café"` -> `"Café"`) and numbers straddling buffer edges are silently truncated/corrupted.
  2. `XmlPullParserFactory.newInstance()` (`:140`) omits explicit `FEATURE_PROCESS_DOCDECL = false` (XXE/DOCTYPE hardening); `hr`/`cad`/`power` use `.toIntOrNull()` (dropping decimal values like `152.0` / `245.5`); trackpoint/waypoint coordinates omit `.isFinite()` and `[-90, 90]`/`[-180, 180]` validation.
  3. `stripBomAndLeadingWhitespace()` (`TrackpointModels.kt:90-108`) reuses any caller-provided `PushbackInputStream` even with default 1-byte buffer (throwing `IOException: Push back buffer is full` at `unread(bom, 0, 3)`) and relies on a single non-looped `read(bom, 0, 3)` which silently misses UTF-8 BOM on chunked streams.
  4. `GpxRouteImporter` swallows `CancellationException` inside `suspend` methods (`:192, :238`), calls `Location.distanceBetween` directly instead of `AndroidGeoDistance` (same in `TcxCourseParser.kt:183`), omits `§5.9` Null-Island `(0.0, 0.0)` guards, stores `null` altitudes as fake `0.0 m`, treats authentic sea-level `0.0 m` tracks as missing elevation, hardcodes `"Imported Route"`/`"TCX Course"`, ignores `OpenableColumns.DISPLAY_NAME` for SAF `.tcx` detection, and `TcxCourseParser.kt:224` drops `$uri` in its error string.
- **Remediation**: `ATT-10222` (`Bug`, `tier-a`, `5 SP`, Epic `ATT-281`; cross-ref `ATT-10204`).

#### `G-02` [Critical] — `TurnByTurnNavigationEngine` Unwindowed Loop/Out-and-Back Jumps & Hardcoded `30 m` Hysteresis, `TurnByTurnNavigationRepository` Race & Suppressed Back-to-Back Turn Alerts, plus `NavigationAudioAlertManager` `STREAM_NOTIFICATION` Outdoor Silence (`§3.4`)
- **Files**: `routes/TurnByTurnNavigationEngine.kt:104-119`, `routes/TurnByTurnNavigationRepository.kt:46, :50-89, :99-116`, `routes/NavigationAudioAlertManager.kt:38-47, :77-96`, `routes/TurnCueDetector.kt:226-296, :458-476`, `routes/WaypointDistanceCalculator.kt:52, :62`
- **Details**:
  1. `TurnByTurnNavigationEngine.onLocationChanged()` (`:104`) calls unwindowed `GeoMath.projectOntoPolyline(path, locLat, locLng)` on every 1-Hz fix instead of windowed `PolylineProgressTracker.projectLocation(..., lastSegmentIndex = ...)` (`§5.3` / `ATT-4015`), causing position jumps between outbound/return legs on loops and out-and-back routes. Line `:106` `coerceIn(0.0, totalDist)` throws on negative/`NaN` `totalDist`; line `:116` hardcodes `crossTrackDist <= 30.0` recovery regardless of `tuningConfig.offRouteCorridorThresholdMeters`, leaving `consecutiveOffRouteFixes` unreset across `(30 m, threshold]` and causing false off-route alarms from isolated glitches.
  2. `TurnByTurnNavigationRepository` (`:50-89`) mutates non-volatile `previousState` and `activeConfig` across 3 concurrent `Dispatchers.Default` collectors with no `CoroutineExceptionHandler`. `dispatchAlertsIfTriggered()` (`:99-106`) triggers strictly on `!prev.isApproaching && curr.isApproaching` (and `isTurnNow`), silently suppressing approach/turn-now alerts for consecutive cues spaced `< countdownThreshold` (`< 150 m`) or `< 25 m` apart when `prev.upcomingCue?.id != curr.upcomingCue?.id`.
  3. `NavigationAudioAlertManager` (`:42`) routes outdoor navigation chimes to `AudioManager.STREAM_NOTIFICATION`, which is completely silenced on Vibrate/Silent mode (violating `docs/coding_standards.md §3.4`), and accesses non-volatile `toneGenerator` unsynchronized between background `playTone()` and `release()`.
  4. `TurnCueDetector.classifyTurn(0f)` (`:458-476`) returns `SLIGHT_LEFT` (and `NaN` returns `SHARP_LEFT`) instead of `STRAIGHT`; `WaypointDistanceCalculator.kt:62` calls `coerceIn(0.0, totalDist)` without guarding `totalDist < 0.0`/`NaN`.
- **Remediation**: `ATT-10223` (`Bug`, `tier-a`, `5 SP`, Epic `ATT-2564`).

#### `G-03` [Critical] — `PowerPhysiologyCalculator` `sampleIntervalSec == 0`/`NaN` Crashes, Unfiltered `> 2500 W` NP/TSS/Work Spikes, Future-Timestamp PMC Wipe & Gap-Held PR Fabrication, plus `SlidingWindowPowerAccumulator` Permanent `NaN` Poisoning & `PowerHrDynamicsCalculator` Pause-Distorted `effectiveDt` / `Infinity` Latch
- **Files**: `physiology/PowerPhysiologyCalculator.kt:344-347, :374-390, :414, :500, :506, :784, :853-854, :984, :1010, :1092, :1103, :1310-1312`, `physiology/SlidingWindowPowerAccumulator.kt:59-81`, `physiology/PowerHrDynamicsCalculator.kt:88-95, :104, :115-125, :141, :158, :197, :238, :316, :343, :373, :402`, `physiology/MmpDensityCalculator.kt:115, :559-570, :783-796`
- **Details**:
  1. `PowerPhysiologyCalculator.calculateNormalizedPower()` (`:506`) throws `IllegalArgumentException` if `sampleIntervalSec <= 0.0` or non-finite; `stepWPrimeBalanceJoules()` (`:374`) and `computeWPrimeBalanceSeries()` (`:414`) omit `.isFinite()` (`coerceIn(0.0, Double.NaN)` crashes); `calculateNormalizedPower`/`calculateWorkKj`/`computePowerTrainingMetrics` admit `> 2500 W` (`65535 W`) spikes blowing up `NP^4`/`TSS`/`Work kJ`; `computeMmpPeakPowers()` ignores `maxPlausiblePrWatts(durationSec)` (`REQ-DAT-053.1`) and backward-holds `segP[k] * dt` across gaps up to `15 s` (fabricating PRs); `classifyTsbZone(NaN)` returns `HIGH_FATIGUE_RISK`; `computePerformanceManagementChart()` (`:1310-1312`) lets one future-dated workout shift the entire 3,650-day window forward, wiping current CTL/ATL/TSB to `0.0`.
  2. `SlidingWindowPowerAccumulator.addSample()` (`:59-81`) lacks `.isFinite()`, `>= 0.0`, and `<= 2500 W` guards; one `NaN`/`Infinity` sample permanently poisons `runningSum` and `peakAverage` for the entire workout.
  3. `PowerHrDynamicsCalculator.calculate()` (`:88-94, :141, :158`) collapses non-uniform `timestampsSec` (including coffee stops) into one average `effectiveDt` and ignores `timestampsSec` inside `fitWindow()` (doubling `tau` on rides with stops); `:115` latches `Double.POSITIVE_INFINITY` and `> 2500 W` spikes into `lastP`; `:104` fabricates `100.0 bpm` HR for leading missing samples; `dt = NaN` / `tau = NaN` bypasses guards in `calculate()`, `fitWindow()`, and all 4 `simulateTrajectory()` overloads.
  4. `MmpDensityCalculator` (`:793`) replicates post-gap spikes backwards across `dt - 1` missing seconds, keeps `max` on duplicate timestamps (`:784`), and risks `invTwoH2 = Infinity`/`NaN` on tiny `gaussianBandwidthBins` (`:570`).
- **Remediation**: `ATT-10224` (`Bug`, `tier-a`, `5 SP`, Epic `ATT-235`).

#### `G-04` [Critical] — `ReturnNavigationRepository` Main-Thread SQLite/Polyline Freeze, Unsynchronized State & Hardcoded `currentAltitude = 0.0` Phantom Climb ETA, plus `ForkNavigationRepository` Permanent `isDismissed` Latch & Unwired Filters, and `ElevationAwareEtaCalculator` OOB/`NaN` Crashes
- **Files**: `routes/ReturnNavigationRepository.kt:46, :53-59, :68-75, :93-132, :161`, `routes/ReturnCorridorSnapper.kt:92, :154, :168, :180, :190, :235, :261`, `routes/ReturnNavigationState.kt:41-45`, `routes/ForkNavigationRepository.kt:47, :54-58, :72, :98, :120, :204, :232-236`, `routes/ElevationAwareEtaCalculator.kt:68, :78, :89, :108, :119, :131, :152-186, :199-216`
- **Details**:
  1. `ReturnNavigationRepository.startTakeMeHome()` (`:93-98`) runs SQLite (`HomeLocationResolver.resolveHomeLocation`) and polyline snapping synchronously on the Main thread; mutable state fields are written outside `@Synchronized`; `:161` hardcodes `currentAltitude = 0.0`, injecting `+homeDestination.altitude` of phantom climb (up to +1 hour bogus ETA!) when riding downhill toward Home in geodesic fallback mode; `scope` lacks `CoroutineExceptionHandler`.
  2. `ReturnCorridorSnapper` calls `Location.distanceBetween` directly in 5 places instead of `AndroidGeoDistance` (`§1.1` / `ATT-6035`), throws at `:154` `coerceIn(0.0, totalDist)` on negative/`NaN` `totalDist`, and hardcodes `" (Start)"` (`:180`); `ReturnNavigationState` allocates new `DistanceFormatter()`/`AltitudeFormatter()` on every getter read.
  3. `ForkNavigationRepository.dismissPrompt()` (`:204`) latches `isDismissed = true` permanently for the entire app process lifetime (never reset per workout or after leaving the fork); mutable state is unsynchronized across threads; `currentLocation` collector (`:72`) omits `recentHistory` and `activeSportType` (disabling sport/heading filtering in production); `getInstance(routesRepository)` (`:232`) caches a half-wired singleton with null `banalRepository`; uses wall-clock `System.currentTimeMillis()`.
  4. `ElevationAwareEtaCalculator` omits `startIndex < 0` (`:68`) and `endIndex >= path.size` (`:108`) OOB guards, crashes in `.roundToLong()` (`:181, :200`) on `NaN`/`Infinity`, allocates `SimpleDateFormat` every tick ignoring 12h/24h preference, hardcodes English `"< 1 min"`/`"~h min"` (`§1.1`), and skips `GeoMath.calculateElevationGain` hysteresis.
- **Remediation**: `ATT-10225` (`Bug`, `tier-a`, `5 SP`, Epic `ATT-66`).

#### `G-05` [Critical] — `LapSplitAndMoveCalculator` Post-Split Custom Lap Name/Description Shift Corruption (`WorkoutRepository.kt:4110-4119`), Boundary-Interval Time/Distance Loss & `rowId`-as-`workoutId` Fallback, plus `CropWorkoutMath` `NaN` Shift & Null-Island Line Distance
- **Files**: `domain/laps/LapSplitAndMoveCalculator.kt:101-124, :162-216, :260-293, :411-419`, `domain/crop/CropWorkoutMath.kt:75-88, :112-123, :208-210`, `ui/aftermath/WorkoutRepository.kt:4110-4119` (caller)
- **Details**:
  1. When splitting Lap `k` into `k` and `k+1`, `WorkoutRepository.kt:4111` increments `lapNr` for all samples `>= splitSampleIndex` (shifting old Lap `k+1` to `k+2`). `LapSplitAndMoveCalculator.recalculateLapsAfterSplit()` (`:185`) matches metadata by `existingLaps.firstOrNull { it.lapNr == lapNr }`, causing the newly created second half of Lap `k` (now `k+1`) to steal old Lap `k+1`'s custom `name` and `description` while the final lap permanently loses its custom metadata.
  2. `validateSplit()`, `recalculateLapsAfterSplit()`, and `validateBoundaryMove()` compute Part 1 over `[startIndex, splitIndex - 1]` and Part 2 over `[splitIndex, endIndex]`, dropping the boundary interval `(splitIndex - 1) -> splitIndex` from both laps (`duration1 + duration2 < originalDuration` and `distance1 + distance2 < originalDistance`) and rejecting valid splits at `startIndex + 1`.
  3. Lines `:124` and `:293` fall back to `samples.first().rowId` (a sample row ID!) as `workoutId`; `recalculateLapsAfterMerge()` (`:417`) rejects non-contiguous lap numbers (`removedBoundaryLapNr >= existingLaps.size`) and ignores `updatedSamples`.
  4. `CropWorkoutMath.zeroAnchorAndShiftCumulative()` (`:75-88`) omits `.isFinite()` (writing `NaN` back to SQLite); `recalculateLineDistance()` (`:112-123`) omits `§5.9` Null-Island `(0.0, 0.0)` and `.isFinite()` checks.
- **Remediation**: `ATT-10226` (`Bug`, `tier-a`, `3 SP`, Epic `ATT-235`).

#### `G-06` [Major] — `OfflineDemImporter` Concurrent Fixed `.tmp` Race, Destructive Fallback Copy & `Throwable` Swallowing, `OfflineDemTilePlanner` Pre-Exclusion Truncation Stranding / Elongated-BBox Under-Sampling / Port Bypass, plus `ElevationService` Uncaught `NaN` Crash & Unchunked Batch URL
- **Files**: `elevation/OfflineDemImporter.kt:179, :206, :313, :327, :414-433, :463`, `elevation/OfflineDemTilePlanner.kt:139, :160-163, :200-209, :229-234, :253-281`, `elevation/OfflineDemStorage.kt:103-107, :340-348`, `elevation/ElevationService.kt:75-82, :103, :108-109, :128, :140-142, :162, :183, :188-190, :213, :223-225, :237`
- **Details**:
  1. `OfflineDemImporter.writeValidatedTileAtomically()` (`:327`) uses a fixed temp filename `.$canonicalName.tmp`, so concurrent WorkManager + SAF imports for the same tile overwrite and delete each other's temp files; `atomicReplaceFile()` (`:417`) deletes an existing valid target before `fallbackSyncedCopy()` (permanently destroying valid tiles on copy failure and exposing partial writes to `HgtDemReader`); 5 `catch (_: Throwable)` blocks swallow `CancellationException` and `Error`.
  2. `OfflineDemTilePlanner.planMissingTiles()` (`:200-209`) truncates oversized grids (`> 4096`) to `maxTiles` (`64`) center tiles *before* filtering `excluded` (`installedFileNames` + `unavailableTileIds`), permanently returning `tileIds = []` (`capped = true`) once the center 64 tiles are installed/404; `collectCenterOutward()` (`:265`) uses a square `windowRadius` that under-samples elongated bounding boxes (`1° × 80°` yields only 21 of 64 tiles); `endLat = ceil(maxLat) - 1` misses integer boundary tiles used by `HgtDemReader.tileNameFor()`; `isTrustedSkadiUrl()` (`:139`) omits `parsed.port == -1`.
  3. `ElevationService.formatQuantized()` (`:75-82`) calls `roundToLong()` outside `try/catch` (`:108-109, :188-189`), crashing uncaught on `NaN`/`Infinity`; `fetchBatchElevations()` sends unbounded coordinates in a single GET URL (HTTP 414/400 on long routes); `Retry-After` is unclamped on wall-clock `System.currentTimeMillis()`; `catch (e: Exception)` in `fetch*` swallows `CancellationException` inside `suspend` wrappers.
- **Remediation**: `ATT-10227` (`Bug`, `tier-a`, `5 SP`, Epic `ATT-66`).

#### `G-07` [Major] — `GeoUtils` Antipodal `sqrt(1 - a)` `NaN` Bug, `GeoMath` & `PolylineProgressTracker` Antimeridian (`±180°`) Wraparound, Degenerate Duplicate-Point Virtual Gates, Unchecked `segmentRange` OOB & `NaN` Gate Bypass
- **Files**: `routes/GeoUtils.kt:37-44`, `geo/GeoMath.kt:106-125, :234-260, :275-287`, `geo/PolylineProgressTracker.kt:74-82, :102-145, :156-170, :223-243`
- **Details**:
  1. `GeoUtils.haversineDistanceMeters()` (`:42`) computes `atan2(Math.sqrt(a), Math.sqrt(1 - a))` without clamping `a` to `[0.0, 1.0]`, returning `Double.NaN` for antipodal coordinates when IEEE-754 rounding yields `a > 1.0`, and omits `.isFinite()` input guards.
  2. `GeoMath.projectPointOntoSegment()` (`:109, :114, :123`) and `PolylineProgressTracker` (`:78, :80, :108, :129`) subtract raw longitudes without normalizing deltas to `[-180, 180]`, corrupting projections and virtual gates across the antimeridian (`±180°`).
  3. `PolylineProgressTracker.createGate()` (`:102-145`) builds a zero-length degenerate gate (`referenceCrossProduct == 0.0`) that can never trigger whenever start/end GPS points are duplicated (athlete stationary at start/finish); `checkGateCrossing()` (`:163`) omits `distanceToGate.isFinite()` (`NaN` bypasses proximity check); `calculateBlendedRemainingDistance()` and `getBearingDifference()` lack `.isFinite()` guards.
  4. `GeoMath.projectOntoPolyline()` (`:234-260`) indexes `path[i]`/`path[i+1]` with unchecked `segmentRange` (OOB risk) and omits `.isFinite()` checks on `p1.altitude`/`p2.altitude` (`:275-287`).
- **Remediation**: `ATT-10228` (`Bug`, `tier-b`, `3 SP`, Epic `ATT-66`).

#### `G-08` [Major] — `ZoneNumberParser` Thousands-Separator Truncation (`"1,200"` -> `1`) & `LocaleNumberParser` Duplication (`§1.1`), `HrvZoneComparisonMath` Duplicate Current-Session Double-Counting Unlock Bug, plus `ZoneValidator` Boundary Inconsistencies
- **Files**: `zones/ZoneNumberParser.kt:38-57`, `zones/HrvZoneComparisonMath.kt:137, :258-277, :352-373, :402-446`, `zones/ZoneValidator.kt:60, :160-185`
- **Details**:
  1. `ZoneNumberParser.parseIntOrNull()` (`:50-56`) uses `substringBefore(",")` / `substringBefore(".")`, turning `"1,200"` or `"1.200"` into **`1`** instead of `1200` (contradicting its own KDoc) and truncating decimal values instead of rounding; duplicates `LocaleNumberParser` (`§1.1 DRY`).
  2. `HrvZoneComparisonMath.evaluateConsensusGate()` (`:263`) and `evaluateHrConsensusGate()` (`:359`) append `currentSession` (`workoutId = 0L`) onto `recentSessions` without deduplicating by `workoutId` or timestamp, double-counting the current workout whenever `recentSessions` already contains it and unlocking the 3-session FTP/HR consensus gate with only 2 distinct workouts. `computeComparison()` also defaults `currentTimestampMs = System.currentTimeMillis()` when viewing historical workouts (`HrvThresholdSummaryCard.kt:186`).
  3. `ZoneValidator.validatePowerZoneStack()` (`:60`) permits `Z6 == 2500 W` (`<= 2500`), conflicting with `ZoneCalculationMath.calculateCogganPowerZones()` (`< 2500 W`); `validateHeartRateThresholds()` (`:178-183`) skips `MIN_KARVONEN_RESERVE = 20` enforced by `validateHrBaselines()`.
- **Remediation**: `ATT-10229` (`Bug`, `tier-b`, `3 SP`, Epic `ATT-9625`).

#### `G-09` [Major] — `LocationNameResolver` `CancellationException` Swallowing, Deprecated API 33+ Blocking `Geocoder` & Missing Coordinate Bounds, `RegionNameResolver` Uncaught `NaN` Crash, Unbounded Locale-Blind/Stale Cache & `5× catch (_: Throwable)`, plus `StravaRoutesSyncWorker` `CancellationException` Retry
- **Files**: `location/LocationNameResolver.kt:45-68, :129-136, :169-181`, `location/RegionNameResolver.kt:56, :67, :100-148, :162, :177, :203, :237, :247, :256`, `routes/StravaRoutesSyncWorker.kt:45, :54, :71-74`, `routes/HomeLocationResolver.kt:71-94`
- **Details**:
  1. `LocationNameResolver.resolveLocationName()` (`:64`) swallows `CancellationException`, invokes deprecated blocking `geocoder.getFromLocation()` on API 33+ with raw `context` instead of `applicationContext`, and omits `.isFinite()`/`[-90, 90]`/`[-180, 180]` coordinate guards.
  2. `RegionNameResolver.quantizeCoordinate()` (`:67`) throws uncaught `IllegalArgumentException` on `NaN`/`Infinity` before any `try/catch`; `memoryCache` is unbounded, both memory and `SharedPreferences` caches omit `locale` from keys and are never invalidated when Known Locations change; `resolveRegionName()` hardcodes English `"Region $index"`; 5 `catch (_: Throwable)` blocks swallow `CancellationException` & `Error`; directly queries `KnownLocationsDatabaseManager` (`§2.5`).
  3. `StravaRoutesSyncWorker.doWork()` (`:71-74`) catches `CancellationException` and returns `Result.retry()`, and runs `pruneExpiredRoutes()` + `StravaHelper.getRefreshedAccessToken()` outside `Dispatchers.IO` and `try/catch`; `HomeLocationResolver` directly takes `KnownLocationsDatabaseManager` (`§2.5`), hardcodes `"Home"`, and omits `GeoUtils.isValidGpsCoordinate()`.
- **Remediation**: `ATT-10230` (`Bug`, `tier-b`, `3 SP`, Epic `ATT-235`; cross-ref `ATT-10135`, `ATT-10142`).

#### `G-10` [Major] — `RouteDivergenceDetector` `O(N×M×K)` Inner Loop, `RouteAutoDetector` Unsynchronized Map & First-Match Bias, `RouteSegmentMatcher` Missing BBox & Duplicate-Vertex Bearing `0°`, `RouteWaypoint` Turkish Locale & Substring Collisions, plus Upward `ui.*` Inversions, Detekt Debt (`382` Entries), `§5.4` Source-Grep Tests & `@Tst` / Kover Coverage Gaps
- **Files**: `routes/RouteDivergenceDetector.kt:43, :51-64, :116-138`, `routes/RouteAutoDetector.kt:43, :79, :108-127, :164-188`, `routes/RouteSegmentMatcher.kt:112-156, :285-311`, `routes/RouteWaypoint.kt:65, :71-72, :87`, `geo/GeoMath.kt:22`, `geo/PolylineProgressTracker.kt:21`, `domain/crop/VehicleDrivingTrimMath.kt:23`, `domain/laps/LapSplitAndMoveCalculator.kt:22-23`, `zones/HrvZoneComparisonMath.kt:23-25`, `zones/ZoneCalculationMath.kt:21-22`, `location/RegionNameResolver.kt:28`, `physiology/PowerPhysiologyCalculator.kt` (1,365 LoC, 89 Detekt), `app/detekt-baseline.xml` (`382/8,168`), `app/src/test/...` (`59` files)
- **Details**:
  1. `RouteDivergenceDetector` (`:116-138`) performs full-polyline scans across every 10 m lookahead step (`60 × N × K` trig ops/tick), linear-scans in `pointAtDistance()`, and returns Null-Island `(0.0, 0.0)` on empty paths; `RouteAutoDetector` uses unsynchronized `dismissedRoutes`, breaks on the first segment `<= 50 m` (biasing ranking), and duplicates `GeoUtils`/`PolylineProgressTracker` math; `RouteSegmentMatcher` omits bounding-box pre-filtering, computes `0°` North on duplicate start/end vertices, and omits `% 360.0` in `normalizeBearingDiff()`; `RouteWaypoint` uses default-locale `.lowercase()` (Turkish locale bug) and naive substring collisions (`"Bypass"`/`"Passau"` -> `POI_SUMMIT`, `"Sparkasse/Volksbank"` -> `POI_BENCH`, `"Essen/Hessen"` -> `POI_FOOD`).
  2. 7 pure domain/geo/zones/location files import `ui.*` packages (`PathPoint`, `CropSamplePoint`, `LapData`, `HeartRateZoneThresholds`, `PowerZoneThresholds`, `SpatialRegionEngine`).
  3. `PowerPhysiologyCalculator.kt` (`1,365 LoC`) accounts for `89 / 382` slice Detekt baseline entries (`4.7%` of repo debt).
  4. Test governance: only **3 / 59 (`5.1%`)** direct test files carry `@Tst(...)` annotations; **10** direct test files contain `.readText()` source-grep assertions (`§5.4`); `CropCoordinator` has `0` direct unit tests; and none of the 7 packages are gated in KW49 Kover `critical_packages`.
- **Remediation**: `ATT-10231` (`Verbesserung`, `tier-b`, `5 SP`, Epic `ATT-6033`).

### 3.2 Anthropic Claude Findings
- **Status**: **`PENDING / EXTERNAL HANDOFF REQUIRED`** — Independent Anthropic Claude Sonnet 5.5 High probe (`42580ee8-d2f2-4777-ad0a-1cfbdb121204`, `MODEL_PLACEHOLDER_M405`, launched `22:56:19 CET`, alongside earlier Claude Opus 5.5 High probe `5ccb7bb6-680d-4482-8825-4b57fb832ccb`) remained stalled at `step_index=0` after `>= 11 min` with no `scratch/claude_review_ATT-10180.md` output despite `100%` weekly quota (`RISK-011`). Per `Rule 3.5` / `ATT-8426` / `ATT-10095`, zero Claude findings were simulated.

---

## 4. 100% Finding-to-Ticket Traceability Matrix (Zero Unmapped Findings)

All **10 / 10** findings (`5 Critical`, `5 Major`, `0 Minor`) are deduplicated against open Sprint/Backlog tickets and mapped **100%** to **10** Product Backlog tickets (`Rule 5.1`, `Relates`-linked to `ATT-10180`, canonical Fibonacci SP `<= 5 SP`, explicit `customfield_10206` risk tiers, `add_to_sprint=False`):

| Finding ID | Severity | Vendor | Adjudication (`C49-10`) | Remediation Ticket | Type | Tier | SP | Epic | Cross-Refs |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :---: | :--- | :--- |
| **`G-01`** | Critical | Gemini | Gemini-only (Pass B pending) | **`ATT-10222`** | Bug | `tier-a` | 5 | `ATT-281` | `ATT-10204` |
| **`G-02`** | Critical | Gemini | Gemini-only (Pass B pending) | **`ATT-10223`** | Bug | `tier-a` | 5 | `ATT-2564` | — |
| **`G-03`** | Critical | Gemini | Gemini-only (Pass B pending) | **`ATT-10224`** | Bug | `tier-a` | 5 | `ATT-235` | — |
| **`G-04`** | Critical | Gemini | Gemini-only (Pass B pending) | **`ATT-10225`** | Bug | `tier-a` | 5 | `ATT-66` | — |
| **`G-05`** | Critical | Gemini | Gemini-only (Pass B pending) | **`ATT-10226`** | Bug | `tier-a` | 3 | `ATT-235` | — |
| **`G-06`** | Major | Gemini | Gemini-only (Pass B pending) | **`ATT-10227`** | Bug | `tier-a` | 5 | `ATT-66` | — |
| **`G-07`** | Major | Gemini | Gemini-only (Pass B pending) | **`ATT-10228`** | Bug | `tier-b` | 3 | `ATT-66` | — |
| **`G-08`** | Major | Gemini | Gemini-only (Pass B pending) | **`ATT-10229`** | Bug | `tier-b` | 3 | `ATT-9625` | — |
| **`G-09`** | Major | Gemini | Gemini-only (Pass B pending) | **`ATT-10230`** | Bug | `tier-b` | 3 | `ATT-235` | `ATT-10135`, `ATT-10142` |
| **`G-10`** | Major | Gemini | Gemini-only (Pass B pending) | **`ATT-10231`** | Verbesserung | `tier-b` | 5 | `ATT-6033` | — |

**Unmapped Findings**: **0 / 10 (`100%` mapped)**.

---

## 5. Coverage Matrix Update
- Updated `routes, domain, physiology & geo` in `docs/engineering/code_reviews/coverage_matrix.md` (`v1.0.3` -> `v1.0.4`, `Status: Reviewed`) to `PENDING / EXTERNAL HANDOFF REQUIRED` (`2026-12-06`, SHA `659807d5`, `Gemini 4 Neon High`, `Claude Model: PENDING / EXTERNAL HANDOFF REQUIRED (Claude Sonnet 5.5 High probe 42580ee8-d2f2-4777-ad0a-1cfbdb121204 & Opus probe 5ccb7bb6 stalled at step_index=0 despite 100% quota)`).

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.0` | 2026-12-06 | Lane 2 Author (`--as agent1`, Gemini 4 Neon High) | `ATT-10180` | Initial KW50 Code & Architecture Review for `routes, domain, physiology & geo` (`51` production files / `12,553 LoC`, `59` direct test files / `15,262 LoC`), `10` Gemini findings (`5 Critical`, `5 Major`) mapped 100% to `ATT-10222`..`ATT-10231`, and truthful `PENDING / EXTERNAL HANDOFF REQUIRED` provenance for sustained `RISK-011` Anthropic Claude outage (`42580ee8-d2f2-4777-ad0a-1cfbdb121204` & `5ccb7bb6` stalled at `step_index=0` despite `100%` quota). |
