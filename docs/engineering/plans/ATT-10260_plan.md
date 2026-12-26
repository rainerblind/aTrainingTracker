# Stage 3 Implementation Plan: ATT-10260 - Fix Workout Laps, Stats & Shared UI Component Defects

**Ticket**: [ATT-10260](https://atrainingtracker.atlassian.net/browse/ATT-10260) (`tier-a`, `3 SP`, `Critical`) | **Epic**: [ATT-8119](https://atrainingtracker.atlassian.net/browse/ATT-8119) | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-25_02_Spät` | **Requirement**: `REQ-UI-2816` | **Test Spec**: `TST-UI-2816` | **Branch**: `feature/ATT-10260` | **Date**: `2026-12-25`

---

## 1. Problem Description & Traceability
Remediates KW50 `ATT-10178` findings `G-07`, `G-08`, and `G-09` across 15 live production files (`SplitPaneMath` is an `object` inside `SplitPaneDivider.kt`; `StravaActivitySection.kt:76-78` & `BackgroundReliabilityPromptCard.kt:298-299` already fixed in `0dd7f0e1`/`8765cbc6` and covered by regression tests, while `StravaActivitySection.kt:141-147` and `BackgroundReliabilityPromptCard.kt:180` remain live). Maps 1:1: `REQ-UI-2816.1`–`.4` <-> `TST-UI-2816.1`–`.4`.

## 2. Architectural Invariants, Concurrency & Failure/Rollback
* **Invariants & Reachability (`Rule 81`)**: Zero DB/schema or `strings*.xml` changes; backwards-compatible public APIs (`calculateScrollProgress` 4-arg, `StatsData.fromDatabase`, all sheet/divider/scroll-connection signatures); canonical `TTColor.Zone1..Zone6` (`ATT-10831`) untouched; all 15 files are `grep`-verified live production hosts (`TrackOnMapScreen`, `WorkoutSummary`, `EquipmentViewModel`, `SportTypeViewModel`, `WorkoutDetails`, `*FilterBottomSheet`, `MapDetailLayout`, `WorkoutDetailTabbedContent`, `ControlTrackingScreen`); zero island components or new DB backdoors.
* **Concurrency & Dispatcher Ownership**: Compose UI state and gesture callbacks run strictly on `Dispatchers.Main` (`rememberCoroutineScope`/`LaunchedEffect`). `MoveLapBoundaryOnMapSheet`/`CreateLapOnMapSheet` await `repository.getCropSamplePoints` (runs on repository `ioDispatcher`) and mutate Compose state on `Dispatchers.Main`. `FastScrollbar` cancels any prior `dragScrollJob` before launching `state.scrollToItem(targetIndex)` on `Dispatchers.Main`. `StatsPeriodHelper` is pure/synchronous (called off-Main by ViewModels). `StravaActivitySection` `produceState` preserves `e.rethrowIfCancellation()`.
* **Failure & Rollback**: `getCropSamplePoints` wrapped in `try/catch(rethrowIfCancellation)/finally { isLoading = false }`; `isMoving`/`isSplitting` unlock on sync throw + `LaunchedEffect` `3000L` ms fail-safe timeout if parent fails without dismissing; `LapEditBottomSheet` rethrows `CancellationException` and discards `draftEdits` on Cancel; non-finite/negative/zero inputs fail closed (`"--"`, `""`, `null`, skip draw, clamped fractions). Rollback: isolated `feature/ATT-10260` branch (`git branch -D` leaves `sprint/2026-12-25_02_Spät` clean).
* **Living SWE.3 Impact (`REQ-PRO-114`)**: `None` (no `TrackerService`, `BANALService`, `MyBTLEDevice`, `fusion_ekf`, `persistence_managers`, or `WorkoutRepository` edits).

## 3. Target LoC Budgets & UI Consistency (`docs/design_guidelines.md`)
* **UI Consistency (Rule 23)**: Inherits enclosing `ATrainingTrackerTheme` (Light/Dark/AMOLED) without mutating host window bar colors (`LapEditBottomSheet`), restores `AppModalBottomSheet(scrollable = true)` (`MoveLapBoundaryOnMapSheet`, matching `CreateLapOnMapSheet`), routes ascent/pace via canonical `AltitudeFormatter`/`PaceFormatter` (`§1.1`), preserves `TTColor.Zone1..Zone6` (`§5.4`), `0` new styles, `0` new strings.

| Target Production File (`app/src/main/java/com/atrainingtracker/trainingtracker/...`) | Current LoC | Target Cap | Group |
| :--- | :---: | :---: | :---: |
| `ui/components/workoutlaps/DeleteLapConfirmationDialog.kt` | 248 | `<= 270` | G-07 |
| `ui/components/stats/StatsData.kt` / `StatsPeriodHelper.kt` | 92 / 142 | `<= 110` / `<= 185` | G-07 |
| `ui/components/workoutlaps/LapEditBottomSheet.kt` | 752 | `<= 790` | G-08 |
| `ui/components/workoutlaps/MoveLapBoundaryOnMapSheet.kt` / `CreateLapOnMapSheet.kt` | 491 / 405 | `<= 530` / `<= 440` | G-08 |
| `ui/common/filters/NumericIntervalFilterSection.kt` / `FilterFormattingUtils.kt` | 126 / 246 | `<= 160` / `<= 275` | G-09a |
| `ui/components/workoutdetails/CardioPowerDynamicsRow.kt` / `ui/components/WPrimeBatteryGaugeBar.kt` | 112 / 213 | `<= 145` / `<= 255` | G-09a |
| `ui/components/strava/StravaActivitySection.kt` | 610 | `<= 620` | G-09a |
| `ui/components/core/FastScrollbar.kt` / `SplitPaneDivider.kt` (incl. `SplitPaneMath`) | 279 / 115 | `<= 320` / `<= 150` | G-09b |
| `ui/util/CollapsingAppBarNestedScrollConnection.kt` / `ui/onboarding/permission/BackgroundReliabilityPromptCard.kt` | 100 / 799 | `<= 130` / `<= 820` | G-09b |

## 4. Atomic Implementation Sequence (Stage 4 — Locked Until Gate 3 PASS)
1. **Step 1 — G-07 (`REQ-UI-2816.1`)**:
   * `DeleteLapConfirmationDialog.kt:213-217`: Compute `if (previewLap.speedAverageMps > 0.001) formatters.pace.format_with_units(1.0 / previewLap.speedAverageMps) else "--"`.
   * `StatsData.kt:49,:57`: Replace `distanceFormater` with `AltitudeFormatter()` for `stats.totalAscentM`.
   * `StatsPeriodHelper.kt:51-73,:119-138`: Compute locale-independent ISO Monday-to-Sunday ranges (`daysSinceMonday = (get(Calendar.DAY_OF_WEEK) + 5) % 7`, injectable `nowMillis`/`timeZone` helper for tests) and clamp `startYear` to `[2000, currentYear]`.
2. **Step 2 — G-08 (`REQ-UI-2816.2`)**:
   * `LapEditBottomSheet.kt`: Remove redundant `ATrainingTrackerTheme` wrapper (`:148`); capture `currentAnimateDismiss by rememberUpdatedState(::animateDismiss)` for `pointerInput(Unit)` (`:227-231`); track per-lap `draftEdits` in memory so Previous/Next/Move never invoke `onSaveLap` (only explicit Save commits dirty drafts; Cancel/dismiss discards); add `e.rethrowIfCancellation()` in both map camera `catch` blocks (`:625-630`).
   * `MoveLapBoundaryOnMapSheet.kt` & `CreateLapOnMapSheet.kt`: Enable `scrollable = true` (`MoveLapBoundaryOnMapSheet:95`); set `isLoading = providedSamples == null && repository != null` and wrap `getCropSamplePoints` in `try/catch(rethrowIfCancellation)/finally { isLoading = false }`; recover `isMoving`/`isSplitting` on sync throw + `LaunchedEffect` `3000L` ms fail-safe unlock; make `computeBoundaryIndexBounds` `internal` and collapse degenerate `rawMin > rawMax` to non-inverted `anchor..anchor`.
3. **Step 3 — G-09a (`REQ-UI-2816.3`)**:
   * `NumericIntervalFilterSection.kt`: Add `internal fun parseNonNegativeLocalizedDecimal(input: String): Double?` (comma/dot normalization, finite `>= 0.0`) for both `minText` and `maxText`.
   * `FilterFormattingUtils.kt` & `StravaActivitySection.kt`: Remove unkeyed `remember {}` around `TrainingApplication.getUnit()`; guard `formatDistanceValue`/`formatElevationValue` against non-finite inputs and `multiplier <= 0.0` returning `""` (treated as absent in chip formatters); retain `StravaActivitySection.kt:77` `rethrowIfCancellation()`.
   * `CardioPowerDynamicsRow.kt` & `WPrimeBatteryGaugeBar.kt`: Add finite-safe `.safeRoundToIntOrNull()` (`"--"` / omitted subtitle on non-finite `hr200`/`tau`/`delta`/`slope`/`r2`); clamp `WPrimeBatteryGaugeBar` capsule `Size` to `>= 0f` via `internal fun computeWPrimeCapsuleGeometry(...)` and skip draw when `<= 0f`.
4. **Step 4 — G-09b (`REQ-UI-2816.4`)**:
   * `FastScrollbar.kt`: Derive visibility via `derivedStateOf`, keep outer `Box(...onGloballyPositioned)` always mounted (gating inner track/thumb on `trackHeightPx >= thumbHeightPx`), cancel previous `dragScrollJob` to coalesce drag scrolls, and compute bottom-reaching `1.0f` progress via `calculateNormalizedScrollProgress` while preserving 4-arg `calculateScrollProgress`.
   * `SplitPaneDivider.kt`, `CollapsingAppBarNestedScrollConnection.kt`, `BackgroundReliabilityPromptCard.kt`: Guard `SplitPaneMath` for `availableHeightPx <= 0f`/non-finite & inverted bounds and wrap `onReset`/`onDelta` with `rememberUpdatedState`; add custom `appBarMaxHeight` setter re-clamping `rawOffset`/`appBarOffset` on shrink; unwrap `context.findActivity()` in `openAppPermissionSettings` (`:175-188`).
5. **Step 5 — Dedicated `@Tst` Suites, `Rule 8.5` PNGs & Verification**:
   * Author `@Tst("TST-UI-2816.1".."TST-UI-2816.4")` unit & Robolectric `createComposeRule()` tests in `DeleteLapConfirmationDialogBehaviorTest`, `StatsDataAndPeriodHelperTest`, `LapSheetsResilienceUiTest`, `FilterAndMetricGuardsUiTest`, and `CoreUiPrimitivesResilienceTest`.
   * Run Tier-1 tests: `./gradlew :app:testDebugUnitTest --rerun --tests "com.atrainingtracker.trainingtracker.ui.components.workoutlaps.*" --tests "com.atrainingtracker.trainingtracker.ui.components.stats.*" --tests "com.atrainingtracker.trainingtracker.ui.common.filters.*" --tests "com.atrainingtracker.trainingtracker.ui.components.workoutdetails.*" --tests "com.atrainingtracker.trainingtracker.ui.components.WPrimeBattery*" --tests "com.atrainingtracker.trainingtracker.ui.components.FastScrollbar*" --tests "com.atrainingtracker.trainingtracker.ui.components.core.*" --tests "com.atrainingtracker.trainingtracker.ui.util.CollapsingAppBar*" --tests "com.atrainingtracker.trainingtracker.ui.components.strava.*" --tests "com.atrainingtracker.trainingtracker.ui.onboarding.permission.BackgroundReliability*"`.
   * Capture & inspect Light/Dark/AMOLED `Rule 8.5` PNGs (`<= 720px`, `<= 250 KB`) via `read_file` and verify on `emulator-5554` (`0` crashes in `logcat -b crash -d`), then run `tools/auto_gate.py --ticket ATT-10260 --tier tier-a --write-bundle`.
