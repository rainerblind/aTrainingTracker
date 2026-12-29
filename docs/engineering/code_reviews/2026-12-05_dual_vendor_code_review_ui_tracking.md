# Dual-Vendor Code & Architecture Review — `ui/tracking/` (`2026-KW49`)

- **Jira Ticket**: `ATT-10091` (*Dual-Vendor Gemini and Claude Code Review - ui/tracking/ (2026-KW49)*, Epic `ATT-232`, `tier-b`, 2 SP)
- **Date**: `2026-12-05`
- **Target Package**: `app/src/main/java/com/atrainingtracker/trainingtracker/ui/tracking/` (**63 production Kotlin files, 24,571 LoC**) + `app/src/test/java/com/atrainingtracker/trainingtracker/ui/tracking/` (**110 unit/UI test files, 29,751 LoC**)
- **Audited Commit SHA**: `6bd2029e` (`sprint/2026-12-05_02_Spät`, post-`d1525000` KW49 remediation; `0` commits in `ui/tracking/` since `d1525000`)
- **Governance Standard**: **ASPICE 4.0 SUP.1** (Quality Assurance — Independent Verification & Joint Code Review), `.agents/rules/aspice_governance.md` (`v1.0.34`), `docs/coding_standards.md` (`v1.0.3`), `docs/design_guidelines.md` (`v1.0.5`)
- **Review Status**: **`AUDITED_GEMINI_ONLY`** (`Rule 3.5` / `ATT-10095` / `ATT-8426`)

---

## 1. Dual-Vendor Provenance & Quota Transparency (`Rule 3.5` / `ATT-10095`)

| Pass | Vendor | Model | Status | Verifiable Provenance |
| :--- | :--- | :--- | :--- | :--- |
| **Pass A (Blind Audit)** | Google | **Gemini 4 Neon High** | `COMPLETED` | Lane 3 Author (`--as agent1`), conversation `1d164d29-e902-4d9a-819d-198a451cd756`. Full 100% file-by-file audit of all **63/63** production files (`24,571 LoC`) and automated + targeted inspection of all **110/110** test files (`29,751 LoC`). Findings (`G-01`..`G-10`) frozen prior to Pass B probe inspection. |
| **Pass B (Independent Audit)** | Anthropic | **SKIPPED (`claude_quota_exhausted`)** | `SKIPPED (claude_quota_exhausted)` | Live read-only probe spawned at `2026-12-05T19:58:56Z` via `agentapi new-conversation --model=claude-opus-5-5-high` (`conv_id = 001618df-9630-491f-a8f6-17159ea36fe1`, `planModel = MODEL_PLACEHOLDER_M402`): `0` agent steps produced and `/tmp/att10091_claude_probe.txt` not created after `>7 min`, confirming active Anthropic third-party quota exhaustion. Corroborated by verified `HTTP 429 RESOURCE_EXHAUSTED` (`"Third-party quota reached... Resets in 4h16m50s"`, reset `~23:34Z`) captured at `19:17:14Z` in `34a7208d-8b05-453f-9ade-4ad47eaa112c/.system_generated/tasks/task-17.log` and prior `ATT-10092` probe `9569db15-5ca7-493c-9874-d3b34d9e7365` (`19:41:31Z`). Per `ATT-8426`, zero Claude findings were simulated or fabricated. |

> **Governance Follow-Up**: Because Anthropic Claude quota was exhausted (`~23:34Z` reset), `coverage_matrix.md` marks `ui/tracking/` as `AUDITED_GEMINI_ONLY` so a future cycle with active Anthropic quota can backfill Pass B without hiding single-vendor provenance.

---

## 2. Scope, Quantitative Baseline & Static Analysis Evidence (`2026-KW49`)

### 2.1 Audited File Inventory (`63` Production Files, `24,571 LoC`)
- Root `ui/tracking/` (**21 files**): `TrackingViewsRepository.kt` (725), `SensorFieldView.kt` (927), `LiveMmpCurveChart.kt` (574), `ZoneGaugeBar.kt` (492), `SensorSparklineView.kt` (482), `PedalPowerBalanceBar.kt` (280), `LiveSparklineBuffer.kt` (255), `WPrimeBatteryView.kt` (252), `SensorFieldState.kt` (212), `HrvInfoBottomSheet.kt` (178), `ZoneGaugeState.kt` (92), `WPrimeBatteryState.kt` (74), `PedalBalanceState.kt` (56), plus helper/resolver/badge files.
- `tracking/` (**10 files**): `SensorGridScreen.kt` (1,873), `TrackingViewModel.kt` (1,407), `TrackingTabGridContent.kt`, `TrackingMapStateFlowBuilder.kt`, `TrackingElevationProfileResolver.kt`, `TrackingElevationProfileSection.kt`, `TrackingSparklineResolver.kt`, `TpmsAlertBanner.kt`, etc.
- `trackingtabs/` (**12 files**): `TrackingTabsScreen.kt` (1,487), `TrackingTabsViewModel.kt` (744), `TrackingTabConfigHeader.kt`, `BikeBellButton.kt`, `LapButton.kt`, `RadarLightButton.kt`, `LapSummaryDialog.kt`, `StopTrackingCoachmarkBanner.kt`, `VehicleDrivingAlertBanner.kt`, etc.
- `controltracking/` (**12 files**): `ControlTrackingScreen.kt`, `ControlTrackingViewModel.kt`, `SensorSourceDialog.kt`, `SensorStatus.kt`, `PermissionRationaleSheet.kt`, `BatteryOptimizationWarningBanner.kt`, `LocationCalibrationBadge.kt`, `ControlTrackingButton.kt`, `ResearchButton.kt`, `SportTypeSelector.kt`, `RemoteDevices.kt`, etc.
- `editsensorfield/` (**3 files**): `EditSensorFieldDialog.kt` (1,299), `EditSensorFieldViewModel.kt` (737), `ConfigureFilterDialog.kt` (394).
- `radar/` (**4 files**): `RadarEdgeOverlay.kt` (1,391), `RadarTopDownVehicleMarker.kt`, `RadarStatusBadgePill.kt`, `RadarLightQuickSwitchSheet.kt`.
- `typography/` (**1 file**): Cockpit typography font helpers.

### 2.2 KW49 Unit Tests, Kover Coverage & Safety Linters
- **KW49 Unit Test Evidence (`docs/engineering/test_evidence/weekly_2026_KW49.json`)**:
  - Global suite: **9,762 / 9,762 PASS** (`0` failures, `0` errors, `0` skipped).
  - `com.atrainingtracker.trainingtracker.ui.tracking.*` slice: **110 test classes, 729 / 729 passed test methods** (`0` failures, `0` errors, `0` skipped).
- **KW49 Global Kover Coverage**: **`89.34%` Line / `69.67%` Branch**.
  - **Governance Blindspot (`G-09`)**: `com.atrainingtracker.trainingtracker.ui.tracking` is **excluded** from `critical_packages` in `weekly_2026_KW49.json` (only `tracker`, `filters`, `devices`/`sensor` are tracked), leaving the 24.5k-LoC live cockpit without a dedicated coverage floor.
- **Automated Safety Linters (`tools/lint_*.py`)**:
  - `lint_cursor_safety.py`: **PASS**
  - `lint_lifecycle_safety.py`: **PASS**
  - `lint_safe_enum.py`: **PASS**
- **Static Analysis Baselines (`ui/tracking/` slice)**:
  - `app/detekt-baseline.xml`: **697 baselined entries** across the 63 production files (`MagicNumber`: 275, `MaxLineLength`: 249, `LongMethod`: 43, `CyclomaticComplexMethod`: 28, `ReturnCount`: 19, `WildcardImport`: 15, `NewLineAtEndOfFile`: 15, `ComplexCondition`: 11, `TooGenericExceptionCaught`: 10, `SwallowedException`: 5, `ForbiddenComment`: 4, `UnusedParameter`: 4, `NestedBlockDepth`: 3, `UnusedPrivateProperty`: 3, `TooManyFunctions`: 3, `MatchingDeclarationName`: 2, `LongParameterList`: 2, plus 6 single-count rules). Top offenders: `RadarTopDownVehicleMarker.kt` (58), `TrackingTabsScreen.kt` (54), `SensorGridScreen.kt` (53), `TrackingViewModel.kt` (53), `SensorSparklineView.kt` (42), `ZoneGaugeBar.kt` (42), `TrackingViewsRepository.kt` (39), `RadarEdgeOverlay.kt` (37), `LiveMmpCurveChart.kt` (29), `EditSensorFieldViewModel.kt` (27).
  - `app/lint-baseline.xml`: **0** entries for `ui/tracking/`.
  - `app/pmd-baseline.xml`: **0** entries for `ui/tracking/`.

---

## 3. Reconciled Findings (`G-01` – `G-10`)

### `G-01` [Critical] — Compose Snapshot State Writes During Composition (`§1.10`), Broken Fallback Recovery Dialog (`null` No-Op) & Main-Thread `ProcessExitReasonHelper` in Composition
- **Files**: `trackingtabs/TrackingTabsScreen.kt:421-438, :879-883, :1196-1214`
- **Details**:
  1. `TrackingTabsScreen.kt:421-438` directly mutates 3 Compose `MutableState` variables (`previousScreenMode`, `previousActivityType`, `lastKnownPage`) synchronously inside `remember(activityType, trackingViews.size, screenMode) { ... }` during composition — a direct `docs/coding_standards.md §1.10` (Rule 66) violation that causes non-deterministic recomposition loops and snapshot corruption.
  2. `TrackingTabsScreen.kt:879-883, :1196-1214`: `showFallbackRecoveryDialog` is only set `true` when `mainActivity == null`, yet its `onStartNew` (`:1203`) and `onResume` (`:1207`) callbacks invoke `mainActivity?.chooseStart()` and `mainActivity?.chooseResume()`, rendering both crash-recovery actions permanent silent no-ops. Furthermore, `:1197` calls `ProcessExitReasonHelper.resolveKillReason(context)` synchronously on the Main thread during composition.
- **Remediation**: `ATT-10147` (`Bug`, `tier-a`, 3 SP, Epic `ATT-235`).

### `G-02` [Critical] — Numerical Crash Risks (`NaN` / `Infinity` / Narrow Width) in Radar, Zone Gauges, Pedal Balance, Sparklines & Altitude Badge
- **Files**: `ZoneGaugeBar.kt:263-265`, `PedalPowerBalanceBar.kt:170-172`, `radar/RadarEdgeOverlay.kt:235, :276, :317, :344, :822, :1013, :1034`, `radar/RadarTopDownVehicleMarker.kt:152`, `controltracking/LocationCalibrationBadge.kt:76, :79`, `LiveSparklineBuffer.kt:46, :69, :109, :179`
- **Details**:
  1. `ZoneGaugeBar.kt:263-265` and `PedalPowerBalanceBar.kt:170-172` invoke `.coerceIn(halfNeedleWidth, totalWidthPx - halfNeedleWidth)`, throwing `IllegalArgumentException` whenever `totalWidthPx < needleWidthPx` on narrow split-screen or compact grid tiles; both also compute px via `4.dp.value * (totalHeightPx / totalBarHeight.value)` instead of `LocalDensity.current`.
  2. `RadarEdgeOverlay.kt` (7 sites), `RadarTopDownVehicleMarker.kt:152`, and `LocationCalibrationBadge.kt:76, :79` pass un-guarded `rangeMeters`, `lateralOffsetMeters`, and `referenceAltitude` into `.roundToInt()`, which crashes with `IllegalArgumentException` if a malformed sensor/radar/location packet delivers `NaN`.
  3. `LiveSparklineBuffer.kt:46, :69, :109, :179` admits `NaN`/`Infinity` into `addSample()` and `backfillHistoricalSamples()`, poisoning `decimateFullWorkout()` min/max envelopes; `transferFrom()` uses `System.identityHashCode` lock ordering with hash-collision deadlock risk and omits a `previous === this` self-transfer guard.
- **Remediation**: `ATT-10147` (`Bug`, `tier-a`, 3 SP, Epic `ATT-235`).

### `G-03` [Critical] — Live Cockpit Input & Telemetry Bugs: 1-Hz Altitude Input Wipe, European Decimal-Comma Rejection, Null-Altitude Route Fallback & `POWER_TO_WEIGHT` Dynamic Zone Mismatch
- **Files**: `controltracking/SensorSourceDialog.kt:145-151, :236, :251`, `editsensorfield/ConfigureFilterDialog.kt:226-229, :244, :251`, `tracking/TrackingElevationProfileResolver.kt:37`, `editsensorfield/EditSensorFieldViewModel.kt:188`, `tracking/TrackingSparklineResolver.kt:122`
- **Details**:
  1. `SensorSourceDialog.kt:145-151` keys `var altitudeInput by remember(currentAltitude, matchedLocation)` — because `currentAltitude` ticks at 1 Hz from barometer/GPS jitter, every tick **erases what the user is typing** during manual altitude calibration.
  2. `SensorSourceDialog.kt:236, :251` and `ConfigureFilterDialog.kt:251` parse numeric text via `.toDoubleOrNull()`, rejecting comma decimals (`"512,5"`, `"0,8"`) across European locales (`de`, `fr`, `es`, `it`, `nl`, `pl`, `pt`) and omitting `isFinite()`. `ConfigureFilterDialog.kt:226-229, :244` also forces an empty string back to `"1"` on backspace (`"110"` bug) and snaps the text cursor via `remember(uiState.filterConstant)`.
  3. `TrackingElevationProfileResolver.kt:37` checks `activeNavigatedRoute.path.any { it.altitude != 0.0 }` — because `it.altitude` is `Double?`, `null != 0.0` evaluates to **`true`**, causing routes with all-`null` altitudes to falsely suppress recorded-path fallback.
  4. `EditSensorFieldViewModel.kt:188` (`isDynamicZoneSupported`) returns `true` for `SensorType.POWER_TO_WEIGHT`, letting users select `"DYNAMIC_ZONE"`, whereas `TrackingSparklineResolver.kt:122` explicitly returns `null` for `POWER_TO_WEIGHT`.
- **Remediation**: `ATT-10148` (`Bug`, `tier-a`, 3 SP, Epic `ATT-5908`).

### `G-04` [Major] — Cockpit ViewModel Memory Leaks, Off-Screen 1-Hz Processing, `EditSensorFieldViewModel` Dirty Cache & Concurrency Hazards
- **Files**: `tracking/TrackingViewModel.kt:150, :255-273, :297, :318-335, :357-482, :530-533, :556-745, :760-882, :951-966, :1002, :1097-1104, :1358`, `tracking/TrackingTabGridContent.kt:202-242`, `editsensorfield/EditSensorFieldViewModel.kt:237-288, :310-315, :380-443, :703`, `trackingtabs/TrackingTabsViewModel.kt:93, :219-303, :670-717`
- **Details**:
  1. `TrackingViewModel.kt:530-533, :627-641` registers sparkline buffers in singleton `BANALServiceRepository` but `onCleared()` never unregisters them, permanently leaking removed fields/tabs for process lifetime.
  2. `TrackingViewModel.kt:556-745, :760-854`: Unlike `TrackingMapStateFlowBuilder`, `loadSensorFieldStates()`, `observeSparklineUpdates()`, `observeWPrimeFreshness()`, and `observeElevationPathPoints()` are not gated by `_isUiActive` — all off-screen tab ViewModels execute 1-Hz `applySensorData` + sparkline list allocations on `Dispatchers.Main` even when off-screen/backgrounded.
  3. `TrackingViewModel.kt` additionally reads `banalServiceRepository.activityType.value` statically inside `combine(...)` (`§1.5`, `:563-572`), performs non-atomic `_uiState.value = newState` (`:743`), matches sensors solely on 32-bit `Objects.hash(...)` without field equality (`:872-882`; cross-ref `ATT-10141`), runs O(N²) `updatedFields.indexOf()` (`:1002`), swallows `CancellationException` in 4 `catch (_: Throwable)` blocks (`:357, :383, :438, :482`), hardcodes `Dispatchers.IO` despite unused injected `defaultDispatcher`/`sharedPreferences`, launches 3 unserialized benchmark loads (`:330-335`), calls static `BANALService.getDeviceManager()` up to 3× per tick per HRV field, and mutates unsynchronized maps (`:260-273`).
  4. `TrackingTabGridContent.kt:202-242` & `EditSensorFieldViewModel.kt:237-288, :310-315, :380-443, :703`: `EditSensorFieldViewModel` is cached in Activity's `ViewModelStore` (`key = "edit_field_..."`) and never cleared on dismiss (leaking `SharingStarted.Eagerly` collectors); `discardZoneDisplayChanges()` only resets `zoneDisplayDraft`, leaving dirty `sensorType`/`viewSize`/`filter`/`showGraph` state on reopen; `lateinit var initialConfig` (`:245`) throws `UninitializedPropertyAccessException` if `onFilterConfigDismissed()` (`:703`) fires before async `loadInitialState()` completes.
  5. `TrackingTabsViewModel.kt:93, :219-303, :670-717`: Executes hardware `calibrateAltimeter` side-effect and mutates 3 non-`@Volatile` vars inside `combine(...)` while statically reading `.value` (`§1.5`); `calibrateAltitude()` hardcodes `Dispatchers.IO` without `try/catch` or `isFinite()`; `getOrCreateBikeBellSynthesizer()` (`:93`) can synthesize audio synchronously on Main thread if tapped before prewarm finishes.
- **Remediation**: `ATT-10149` (`Bug`, `tier-a`, 5 SP, Epic `ATT-235`; cross-refs `ATT-10141`).

### `G-05` [Major] — 1-Hz Recomposition Churn, Non-Lifecycle Flow Collection, Canvas Draw-Path Allocations & Stale Callbacks
- **Files**: `trackingtabs/TrackingTabsScreen.kt:316, :346-347, :402, :694-698, :742-746, :1070, :1330, :1338, :1429-1444`, `tracking/SensorGridScreen.kt:250-272, :315-338, :1475-1527`, `tracking/TrackingElevationProfileSection.kt:56, :66`, `radar/RadarEdgeOverlay.kt:595`, `radar/RadarStatusBadgePill.kt:116-126`, `radar/RadarTopDownVehicleMarker.kt:342`, `SensorSparklineView.kt:294-295`, `LiveMmpCurveChart.kt:385, :415, :425, :486`, `SensorFieldView.kt:469-475`, `controltracking/ControlTrackingScreen.kt:297-325`, `trackingtabs/BikeBellButton.kt:104-164`, `trackingtabs/RadarLightButton.kt:91-110`, `trackingtabs/LapSummaryDialog.kt:66-69`, `editsensorfield/EditSensorFieldDialog.kt:599-610`
- **Details**:
  1. Over 30 top-level non-lifecycle `.collectAsState()` calls on 1-Hz radar/nav/telemetry/segment/climb flows across `TrackingTabsScreen`, `SensorGridScreen`, and `TrackingElevationProfileSection` force root recompositions when backgrounded or overlays are disabled; `SensorGridScreen.kt:250-268` duplicates `TuningPreferencesDataStore` collection (Frame-0 flicker) and registers a duplicate `TRACKING_STATE_CHANGED` `BroadcastReceiver` per tab; `TrackingTabsScreen.kt:1429-1444` runs a 10-call `getZoneMax()` loop every 1 s on `Dispatchers.Main`.
  2. `RadarEdgeOverlay.kt:595` reads `pulseAlphaState.value` in composition instead of passing a lambda provider (60-FPS full-rail recomposition on `FAST_APPROACHING`); `RadarStatusBadgePill.kt:116-126` ticks every 1 s for minute-granularity snooze text; `RadarTopDownVehicleMarker.kt:342`, `SensorSparklineView.kt:294-295`, and `LiveMmpCurveChart.kt:385, :415, :425, :486` allocate `Path()`/`Brush` every draw frame; `SensorFieldView.kt:469-475` reads `SharedPreferences` (`TelemetryGraphColorPreferences.getGraphColor`) on every 1-Hz sparkline recomposition.
  3. Stale effect/gesture callbacks lacking `rememberUpdatedState` in `ControlTrackingScreen.kt:297-325`, `SensorGridScreen.kt:1475-1527`, `BikeBellButton.kt:104-164`, `RadarLightButton.kt:91-110`, and `LapSummaryDialog.kt:66-69`; improper `CancellationException` handling (`TrackingTabsScreen.kt:316, :1330, :1338`); `EditSensorFieldDialog.kt:599-610` saves athlete weight in dialog `coroutineScope` (cancelled on immediate dismiss).
- **Remediation**: `ATT-10150` (`Verbesserung`, `tier-b`, 3 SP, Epic `ATT-5908`).

### `G-06` [Major] — Main-Thread Synchronous SQLite, Deprecated `PreferenceManager`, Unsafe Force Unwraps (`!!`), Static Service Backdoors & Dead Code
- **Files**: `controltracking/ControlTrackingViewModel.kt:128-142, :171, :186, :209, :227, :310, :466`, `controltracking/ControlTrackingScreen.kt:196, :198, :232, :239, :242, :307, :519`, `tracking/SensorGridScreen.kt:417, :568, :595, :1031, :1702-1705`, `tracking/TrackingTabGridContent.kt:208`, `editsensorfield/EditSensorFieldDialog.kt:620, :972`
- **Details**:
  1. `ControlTrackingViewModel.kt:171, :186, :209, :227` execute 4 synchronous SQLite queries in constructor property initializers on the Main thread, and `:466` invokes synchronous `workoutRepository.hasUnfinishedWorkout()` (`WorkoutRepository.kt:1964`) on the Main thread. `:310` `runCatching` swallows `CancellationException`. `:128-142` (`vehicleDrivingAlertState` and 3 delegate methods) is 100% dead duplicated code (`§1.12`; `TrackingTabsScreen.kt:257` uses `TrackingTabsViewModel`).
  2. `ControlTrackingScreen.kt` uses deprecated `android.preference.PreferenceManager` (`:196, :232, :519`), unsafe `context as? Activity` (`:198, :242`) instead of `findActivity()`, and calls static `BANALService.checkOrInitializeLocationDevices()` (`:239, :307`) directly from Compose.
  3. Unsafe `!!` force unwraps in live UI paths: `SensorGridScreen.kt:417` (`activeLiveClimb!!` inside async sheet lambda), `:568, :595, :1031`, `TrackingTabGridContent.kt:208`, `EditSensorFieldDialog.kt:620, :972`; public mutable test globals `dummyLocationFlow`/`dummySegmentsFlow` shipped in production source (`SensorGridScreen.kt:1702-1705`).
- **Remediation**: `ATT-10149` (`Bug`, `tier-a`, 5 SP, Epic `ATT-235`).

### `G-07` [Major] — `§2.5` Repository Encapsulation Violation, Singleton Activity Leak & N+1 Queries (`TrackingViewsRepository.kt`)
- **Files**: `TrackingViewsRepository.kt:1-725` (`:257, :424, :457, :713`)
- **Details**:
  - `TrackingViewsRepository.kt` (725 LoC) is misplaced inside `ui/tracking/` instead of `repositories/`.
  - Directly executes raw `viewsDbManager.database.query(...)` and `Cursor` parsing (`§2.5`, 5 sites; cross-ref `ATT-10139`), retains raw `context` in a singleton without `applicationContext` (Activity leak) and without double-checked locking (`:713`), duplicates a 60-line cursor mapper (`§2.1`), hardcodes `Dispatchers.IO`/`Main`, triggers 15+ full-grid SQLite re-queries + N+1 `devicesDbManager.getDeviceName()` (`:257`) via non-atomic `configUpdateTrigger.value++` on every toggle edit, and silently ignores `newSourceDeviceName` (`:424, :457`).
- **Remediation**: `ATT-10152` (`Verbesserung`, `tier-b`, 5 SP, Epic `ATT-6033`; cross-refs `ATT-10139`).

### `G-08` [Major] — Design Guidelines (`docs/design_guidelines.md`), Destructive Tab Delete Without Confirmation, Hardcoded Strings/Units (`§4`) & Accessibility Violations
- **Files**: `trackingtabs/TrackingTabConfigHeader.kt:164`, `database/TrackingViewsDatabaseManager.java:853`, `trackingtabs/TrackingTabsScreen.kt:286`, `tracking/SensorGridScreen.kt:454, :823-840, :936, :941, :1172-1193, :1606, :1628`, `editsensorfield/ConfigureFilterDialog.kt:327`, `controltracking/LocationCalibrationBadge.kt:75-81`, `editsensorfield/EditSensorFieldDialog.kt:446, :465, :578-581, :621, :639`, `radar/RadarEdgeOverlay.kt:910, :1031`, `radar/RadarTopDownVehicleMarker.kt:245`, `controltracking/SensorStatus.kt:115, :129, :177, :200`, `controltracking/PermissionRationaleSheet.kt:85, :241-268`, `controltracking/ControlTrackingButton.kt:149, :157`, `controltracking/ResearchButton.kt:63, :69`, `controltracking/SportTypeSelector.kt:115, :122`, `controltracking/SensorSourceDialog.kt:437`, `PedalPowerBalanceBar.kt:159, :195`, `trackingtabs/BikeBellButton.kt`, `trackingtabs/LapButton.kt`, `trackingtabs/RadarLightButton.kt`, `controltracking/BatteryOptimizationWarningBanner.kt:116`, `SensorFieldView.kt:533, :544`, `radar/RadarStatusBadgePill.kt:336-338`
- **Details**:
  1. **Destructive Action (`§1.4`)**: `TrackingTabConfigHeader.kt:164` deletes a cockpit tab immediately with no confirmation dialog, and `TrackingViewsDatabaseManager.deleteTabView` (`:853`) has no last-tab guard — deleting the only tab leaves 0 tabs.
  2. **Hardcoded Unlocalized Strings & Unit Math (`§4` / `§1.1`)**: `"Loading tabs..."`, `"Presets"`, `listOf("sec", "min", "samples")`, `"500m".."10km"`, `"$feet ft"`/`"$meters m"` + manual `/ 0.3048` math, `"lbs"`/`"kg"` + `"FTP: $ftpStr"` / `"$storedFtp W"`, `"${distanceMeters}m"`, raw `SensorType.name` contentDescriptions, and `contentDescription = null` on Drawer menu icons.
  3. **M3 / BottomSheet / Insets / `Rule 8.5` Overflow**: Binary `FilterChip` pair instead of `SingleChoiceSegmentedButtonRow` (`SensorGridScreen.kt:823-833`); centered `AlertDialog` with ad-hoc red `TextButton` instead of `AppModalBottomSheet` + `AppDialogActions.DestructiveConfirmButton` (`EditSectionDividerDialog`, `:1606`); raw `ModalBottomSheet` missing `navigationBarsPadding()` and responsive wrapping for German `"Einstellungen öffnen"` (`PermissionRationaleSheet.kt:85, :241-268`); missing `navigationBarsPadding()` on scrollable grids (`SensorGridScreen.kt:454, :936, :941`); `NonRecordingStatusBanner` (`:1172-1193`) missing `weight(1f)` + `maxLines = 1, softWrap = false`.
  4. **Theme Centralization (`§5.4`) & `>= 48.dp` Touch Targets**: Raw `Color.White`/`Color.Gray`/`Color.LightGray`/`Color.Black` in 7 files + legacy `colorResource(R.color.lap_button_disabled_*)` in 3 files; sub-48.dp touch targets (`24.dp`/`30.dp`) in `BatteryOptimizationWarningBanner`, `SensorFieldView`, `RadarStatusBadgePill`, and `EditSensorFieldDialog`.
- **Remediation**: `ATT-10151` (`Verbesserung`, `tier-b`, 3 SP, Epic `ATT-5908`).

### `G-09` [Major] — Test Suite Validity (`§5.4` / `REQ-PRO-132`), Flaky `Thread.sleep`, Missing Compose Coverage & Kover `critical_packages` Blindspot
- **Files**: `app/src/test/java/com/atrainingtracker/trainingtracker/ui/tracking/**` (`110` test files, `29,751 LoC`)
- **Details**:
  1. **`REQ-PRO-132` Reflection-Only UI Stubs**: **40 / 110** test files rely on `Class.forName("...Kt")` method-signature reflection without `createComposeRule()` (only **20 / 110** exercise Compose UI behavior).
  2. **`§5.4` Source-Text Grep Violation**: `controltracking/SensorSourceDialogContractTest.kt:187-193` reads production `SensorSourceDialog.kt` via `File.readText()`.
  3. **Flaky Real-Time Synchronization**: `tracking/TrackingViewModelMmpTest.kt` uses **4 `Thread.sleep(15L)`** calls.
  4. **Traceability & Coverage Governance**: Only **2 / 110** test files carry `@Tst(...)` annotations (`TpmsAlertBannerUiTest.kt`, `TrackingTabsBackNavigationTest.kt`), `TrackingTabGridContent.kt` has zero direct unit tests, and `com.atrainingtracker.trainingtracker.ui.tracking` is excluded from Kover `critical_packages`.
- **Remediation**: `ATT-10152` (`Verbesserung`, `tier-b`, 5 SP, Epic `ATT-6033`).

### `G-10` [Minor] — Monolithic Screen/ViewModel Sizes (`> 1,000 LoC`) & Detekt Baseline Debt (`697` Entries)
- **Files**: `tracking/SensorGridScreen.kt` (1,873 LoC), `trackingtabs/TrackingTabsScreen.kt` (1,487 LoC), `tracking/TrackingViewModel.kt` (1,407 LoC), `radar/RadarEdgeOverlay.kt` (1,391 LoC), `editsensorfield/EditSensorFieldDialog.kt` (1,299 LoC), `app/detekt-baseline.xml` (697 `ui/tracking/` entries)
- **Details**:
  - Five core cockpit files exceed 1,000 LoC, concentrating unrelated responsibilities (overlay subscriptions, dialog sheets, telemetry aggregation, drawing math).
  - `app/detekt-baseline.xml` suppresses **697** violations in `ui/tracking/`, including 43 `LongMethod`, 28 `CyclomaticComplexMethod`, 10 `TooGenericExceptionCaught`, 5 `SwallowedException`, and 4 `ForbiddenComment`.
- **Remediation**: `ATT-10152` (`Verbesserung`, `tier-b`, 5 SP, Epic `ATT-6033`).

---

## 4. 100% Finding-to-Ticket Traceability Matrix (Zero Unmapped Findings)

All **10 / 10** findings (`3 Critical`, `6 Major`, `1 Minor`) are deduplicated against open Sprint/Backlog tickets (`ATT-10111`..`ATT-10116`, `ATT-10134`..`ATT-10145`) and mapped **100%** to **6** Product Backlog tickets (`Rule 5.1`, Follow-up linked to `ATT-10091`, canonical Fibonacci SP, explicit `customfield_10206` risk tiers):

| Finding ID | Severity | Vendor | Remediation Ticket | Type | Tier | SP | Epic | Cross-Refs |
| :--- | :--- | :--- | :--- | :--- | :--- | :---: | :--- | :--- |
| **`G-01`** | Critical | Gemini | **`ATT-10147`** | Bug | `tier-a` | 3 | `ATT-235` | — |
| **`G-02`** | Critical | Gemini | **`ATT-10147`** | Bug | `tier-a` | 3 | `ATT-235` | — |
| **`G-03`** | Critical | Gemini | **`ATT-10148`** | Bug | `tier-a` | 3 | `ATT-5908` | — |
| **`G-04`** | Major | Gemini | **`ATT-10149`** | Bug | `tier-a` | 5 | `ATT-235` | `ATT-10141` |
| **`G-05`** | Major | Gemini | **`ATT-10150`** | Verbesserung | `tier-b` | 3 | `ATT-5908` | — |
| **`G-06`** | Major | Gemini | **`ATT-10149`** | Bug | `tier-a` | 5 | `ATT-235` | — |
| **`G-07`** | Major | Gemini | **`ATT-10152`** | Verbesserung | `tier-b` | 5 | `ATT-6033` | `ATT-10139` |
| **`G-08`** | Major | Gemini | **`ATT-10151`** | Verbesserung | `tier-b` | 3 | `ATT-5908` | `ATT-10134` |
| **`G-09`** | Major | Gemini | **`ATT-10152`** | Verbesserung | `tier-b` | 5 | `ATT-6033` | — |
| **`G-10`** | Minor | Gemini | **`ATT-10152`** | Verbesserung | `tier-b` | 5 | `ATT-6033` | — |

**Unmapped Findings**: **0 / 10 (`100%` mapped)**.
