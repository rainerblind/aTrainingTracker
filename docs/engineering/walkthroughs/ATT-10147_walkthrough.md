# Stage 5: Verification Walkthrough - ATT-10147: ui/tracking/ Snapshot-State Purity, Non-Blocking Fallback Recovery & Numerical/Concurrency Hardening

**Ticket**: `ATT-10147` (`3 SP`, `Bug`, `tier-a`, `severity-critical`) | **Parent Epic**: `ATT-235` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-07_01_Früh` (Sprint 516) | **Branch**: `feature/ATT-10147` (Gate 3 `ATT-10257` PASS) | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-07  
**Requirements Verified**: `REQ-STB-041` (`REQ-STB-041.1`–`.4`) | **Tests Verified**: `TST-STB-041` (`TST-STB-041.1`–`.4`)  
**Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-10147/`](../test_evidence/tickets/ATT-10147/)

---

## 1. Summary of Implemented Changes & Machine-Verified LoC Budgets
1. **Compose Snapshot-State Composition Purity (`REQ-STB-041.1`, `§1.10`)**: Replaced the 3 `MutableState` mutations inside `remember(...)` in `TrackingTabsScreen.kt:421-425` with plain non-Compose `PagerTransitionHolder` + `PagerTransitionKey` + `rememberTrackingTabsInitialPage(...)` (`TrackingTabsPageResolver.kt`), reading committed state purely during `remember(...)` and committing key changes post-composition via `SideEffect`.
2. **Non-Blocking, Context-Safe Fallback Recovery Dialog (`REQ-STB-041.2`)**: Added injectable `killReasonResolver`, `fallbackRecoveryDiagnosis`, `loadFallbackRecoveryDiagnosis()` (off-Main on `ioDispatcher`, cached on rotation, job-cancelled on dismiss, `GENERIC_UNFINISHED` error fallback), `clearFallbackRecoveryDiagnosis()`, `chooseStartRecovery()`, and `chooseResumeRecovery()` (notification cancel, `isTracking()` & `AtomicBoolean` guard, off-Main `hasUnfinishedWorkout()` / `discardOrFinishUnfinishedWorkout()`, package-scoped `REQUEST_START_TRACKING`) in `ControlTrackingViewModel.kt`, wired via `FallbackRecoveryDialogOverlay(...)` in `TrackingTabsScreen.kt:1181-1186,1461-1489`.
3. **Narrow-Width & Non-Finite Hardening (`REQ-STB-041.3`)**: Added shared `calculateClampedNeedleCenterX()` and `LocalDensity.current` conversion in `ZoneGaugeBar.kt` & `PedalPowerBalanceBar.kt`, guarding narrow widths (`totalWidthPx < needleWidthPx`), unbounded constraints, non-finite fractions, `segmentWeights` (all 3 rows), and `thresholdMarkers` (centering at `size.width / 2f` when `size.width <= 2 * tickHalfHalo`). Guarded `isFinite()` across `RadarEdgeOverlay.kt` (including Gate 3 Note #1: `lateralOffsetMeters?.isFinite() == true` in `hasFullScreen2DLateralData`, `resolveRailMaxRange`, and `has2DData`), `RadarTopDownVehicleMarker.kt`, and `LocationCalibrationBadge.kt` (explicit `isFinite()` guard with `"--"` fallback preserving `ATT-10151` calibrated format parity).
4. **Non-Finite Rejection & Deadlock-Free `LiveSparklineBuffer` (`REQ-STB-041.4`)**: Rejected/filtered `NaN`/`±Infinity` in `addSample()` and `backfillHistoricalSamples()`, widened `decimateFullWorkout()` averaging to `Double`, added `previous === this` guard, and replaced `System.identityHashCode` lock ordering in `transferFrom()` with strictly monotonic `AtomicLong` `instanceId`.

| File (`app/src/main/java/com/atrainingtracker/trainingtracker/...`) | Final LoC | Gate 3 Cap | Status |
| :--- | :---: | :---: | :---: |
| `ui/tracking/trackingtabs/TrackingTabsPageResolver.kt` | 173 | <= 175 | PASS |
| `ui/tracking/trackingtabs/TrackingTabsScreen.kt` | 1,489 | <= 1,495 (< 1,500) | PASS |
| `ui/tracking/controltracking/ControlTrackingViewModel.kt` | 578 | <= 580 | PASS |
| `ui/tracking/ZoneGaugeBar.kt` | 471 | <= 485 | PASS |
| `ui/tracking/PedalPowerBalanceBar.kt` | 280 | <= 305 | PASS |
| `ui/tracking/radar/RadarEdgeOverlay.kt` | 1,405 | <= 1,430 | PASS |
| `ui/tracking/radar/RadarTopDownVehicleMarker.kt` | 721 | <= 730 | PASS |
| `ui/tracking/controltracking/LocationCalibrationBadge.kt` | 122 | <= 130 | PASS |
| `ui/tracking/LiveSparklineBuffer.kt` | 215 | <= 235 | PASS |

---

## 2. Verification Evidence (Tier 1 Targeted — 15 Suites, 174 / 174 PASS; Bounce 1/5 Healed)
* **Build & Static Analysis**: `:app:assembleDebug` **BUILD SUCCESSFUL**, `:app:compileDebugKotlin` **0 warnings on all `ATT-10147` touched files** (removed redundant `!isStale` checks in `PedalPowerBalanceBar.kt`), `:app:detekt` **0 findings**, `auto_gate.py --tier tier-a` **PASS** (full dependent JUnit suites + diff-scoped Detekt + LoC budgets), `verify_requirement_governance.py` **exit 0** (0 UI string changes).
* **Targeted JVM, Robolectric Compose (`createComposeRule()`), and Contract Tests (`174/174 PASS`, `0` failed, `0` skipped)**:
  * `TST-STB-041.1`: `TrackingTabsPageResolverTest` (`12/12`), `TrackingTabsFallbackAndPurityUiTest` (`3/3` — invokes real production `rememberTrackingTabsInitialPage` with `Snapshot.registerGlobalWriteObserver` proving `0` writes + real production `FallbackRecoveryDialogOverlay` for both `mainActivity == null` and `mainActivity != null`), `TrackingTabsScreenWakeupIsolationTest` (`1/1`).
  * `TST-STB-041.2`: `ControlTrackingViewModelTest` (`27/27`), `TrackingTabsFallbackAndPurityUiTest` (`FallbackRecoveryDialogOverlay` Start New & Resume recovery for both `mainActivity == null` and `mainActivity != null`).
  * `TST-STB-041.3`: `ZoneGaugeAndPedalBalanceResilienceUiTest` (`3/3` — `0.dp`/`1.dp`/`2.dp` @ 3x density + `NaN`/`±Inf`), `ZoneGaugeMathTest` (`10/10`), `PedalPowerBalanceMathTest` (`6/6`), `SensorFieldZoneGaugeTest` (`13/13`), `RadarEdgeOverlayTest` (`53/53`), `RadarTopDownVehicleMarkerTest` (`7/7`), `LocationCalibrationBadgeUiTest` (`1/1`), `LocationCalibrationBadgeTest` (`2/2`).
  * `TST-STB-041.4`: `LiveSparklineBufferTest` (`13/13` — incl. 4-thread concurrent bidirectional `transferFrom()` stress test), `LiveSparklineBufferSpanTest` (`9/9`).
  * Architecture Ratchet: `ArchitectureConformanceContractTest` (`14/14` — confirms `TrackingTabsScreen.kt` `< 1,500` LoC and zero upward/DB violations).

---

## 3. Live `emulator-5554` Verification & `Rule 8.5` Visual Self-Inspection
* Deployed `app-debug.apk` onto `emulator-5554` inside `python3 tools/agent_emulator.py exec --ensure` (`Status: ok`, `LaunchState: COLD`), navigated across `Start`, `Map`, and `default` cockpit tabs via deterministic `uiautomator dump` coordinates, and verified `adb logcat -b crash -d` is **100% empty** (`0` crashes/ANRs).
* Visually inspected all 3 distinct PNGs via `read_file` against the 4-point `Rule 8.5` checklist (Orientation/Geometry, AMOLED Color Mapping, Typography/No Orphan Wraps, Touch Ergonomics — all PASS):
  * [`ATT-10147_control_tracking.png`](img/ATT-10147_control_tracking.png) (`md5: 516beb7b3a9f6f5124133bd05343821e`) — Control tab (`Start Tracking`, sport selector, route selector).
  * [`ATT-10147_default_cockpit.png`](img/ATT-10147_default_cockpit.png) (`md5: 8f9d31bef5fbeaab086b9a348613bf9a`) — `default` cockpit tab (live `spd` & stale `HR` sparklines, `alt.`/`slope`/`ascent` row).
  * [`ATT-10147_tracking_cockpit.png`](img/ATT-10147_tracking_cockpit.png) (`md5: 613ae7c9312aac697aa1cac67dcb4d1f`) — `Map` cockpit tab (`spd`/`HR`/`ascent` tiles, live map & elevation bar).
