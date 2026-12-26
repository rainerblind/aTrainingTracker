# Stage 2: Requirement & Test Specification - ATT-10260: Fix Workout Laps, Stats & Shared UI Component Defects

**Ticket**: [ATT-10260](https://atrainingtracker.atlassian.net/browse/ATT-10260) (`tier-a`, `3 SP`, `Critical`) | **Epic**: [ATT-8119](https://atrainingtracker.atlassian.net/browse/ATT-8119) | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-25_02_Spät` | **Requirement**: `REQ-UI-2816` | **Test Spec**: `TST-UI-2816` | **Branch**: `feature/ATT-10260` | **Date**: `2026-12-25`

---

## 1. Requirement Specification (`REQ-UI-2816`)

### 1.1 Attributes
- **Priority**: Critical | **Type**: Functional | **Verification Method**: Unit, On-Device Manual

### 1.2 Functional & Architectural Requirements (`REQ-PRO-161` Compliant)
1. **Lap Pace Preview, Stats Ascent Formatting & Bounded ISO Period Ranges (`REQ-UI-2816.1`)**: `DeleteLapConfirmationDialog`, `StatsData.fromDatabase`, and `StatsPeriodHelper.getDetailedStats` SHALL convert running lap preview speeds (`> 0.001 m/s`) via reciprocal `1.0 / speedAverageMps` before `PaceFormatter` (rendering `"--"` when `<= 0.001`), format `totalAscentM` with `AltitudeFormatter`, compute locale-independent ISO Monday-to-Sunday week ranges, and clamp `startYear` to `[2000, currentYear]`.
2. **Lap Edit Sheet Theme/Cancel Safety & Map Lap Sheet Resilience (`REQ-UI-2816.2`)**: `LapEditBottomSheet`, `MoveLapBoundaryOnMapSheet`, and `CreateLapOnMapSheet` SHALL inherit the enclosing `MaterialTheme` without mutating host window bar colors, dispatch backdrop dismiss via `rememberUpdatedState`, retain unsaved multi-lap edits in memory without calling `onSaveLap` until explicit Save, rethrow `CancellationException` in map camera effects, guard `getCropSamplePoints` with `try/catch/finally` and `repository == null` handling, reset `isMoving`/`isSplitting` on failure, enable vertical scrolling in `MoveLapBoundaryOnMapSheet`, and return non-inverted `minIndex <= maxIndex` bounds on degenerate 1-sample adjacent laps.
3. **Localized Filter Decimals, Finite Metric Guards, Reactive Units & Non-Negative Gauge Geometry (`REQ-UI-2816.3`)**: `NumericIntervalFilterSection`, `FilterFormattingUtils`, `CardioPowerDynamicsRow`, `WPrimeBatteryGaugeBar`, and `StravaActivitySection` SHALL parse comma and dot non-negative finite decimals while rejecting negative or non-finite input, guard `.roundToInt()` and formatting against `NaN`/`Infinity`/`multiplier <= 0.0`, read `TrainingApplication.getUnit()` reactively without unkeyed `remember {}`, clamp `WPrimeBatteryGaugeBar` capsule `Size` dimensions to `>= 0f` (skipping draw when `<= 0f`), and propagate `CancellationException` in `StravaActivitySection`.
4. **FastScrollbar Resize/Drag/Range, SplitPane Math/Reset, CollapsingAppBar Re-Clamp & Activity Unwrapping (`REQ-UI-2816.4`)**: `FastScrollbar`, `SplitPaneDivider`/`SplitPaneMath`, `CollapsingAppBarNestedScrollConnection`, and `BackgroundReliabilityPromptCard` SHALL keep the `FastScrollbar` measurement box mounted across transient height shrinks while deriving visibility via `derivedStateOf`, coalescing drag scroll jobs, and reaching `1.0f` at list bottom (preserving 4-arg `calculateScrollProgress`), guard `SplitPaneMath` against `availableHeightPx <= 0f` or non-finite inputs while updating `onReset` via `rememberUpdatedState`, re-clamp `rawOffset`/`appBarOffset` when `appBarMaxHeight` shrinks, and unwrap `Context` via `context.findActivity()` in `shouldShowPermissionRationaleSafe` and `openAppPermissionSettings`.

### 1.3 Acceptance Criteria (Given-When-Then)
* **AC-1 (`G-07`)**: *Given* a running lap merge preview at `3.333 m/s` (`5:00 min/km`), `StatsData` with `totalAscentM = 15400.0`, and `StatsPeriodHelper` called on a Sunday in `Locale.US` with `firstUsageDate = "0001-01-01"`, *When* rendered/computed, *Then* preview pace shows `"5:00 min/km"`, ascent formats in `m`/`ft` via `AltitudeFormatter`, week boundaries start on Monday `00:00:00`, and yearly queries are bounded to `[2000, currentYear]`.
* **AC-2 (`G-08`)**: *Given* `LapEditBottomSheet` hosted under AMOLED `ATrainingTrackerTheme`, *When* the user edits Lap 1, navigates Next to Lap 2, and taps Cancel (or taps backdrop), *Then* `onSaveLap` is called `0` times, AMOLED colors remain intact without window mutation, and `CancellationException` in camera effects is rethrown. *Given* `MoveLapBoundaryOnMapSheet`/`CreateLapOnMapSheet` with a failing `repository.getCropSamplePoints` or 1-sample adjacent laps, *When* rendered, *Then* loading spinner clears, sheet scrolls vertically, `minIndex <= maxIndex`, and `isMoving`/`isSplitting` unlocks on failure.
* **AC-3 (`G-09`)**: *Given* `"12,5"`, `"-3"`, `"NaN"` filter inputs, `NaN`/`Infinity` in `CardioPowerDynamicsRow`/`FilterFormattingUtils`, `0.dp`/`2.dp` width on `WPrimeBatteryGaugeBar`, transient `trackHeightPx < thumbHeightPx` resize + bottom scroll on `FastScrollbar`, `availableHeightPx = 0f` on `SplitPaneMath`, updated `onReset` on `SplitPaneDivider`, shrinking `appBarMaxHeight` on `CollapsingAppBarNestedScrollConnection`, runtime unit toggle on `FilterFormattingUtils`/`StravaActivitySection`, and a `ContextThemeWrapper` on `BackgroundReliabilityPromptCard`, *Then* zero crashes occur, comma decimals parse (`12.5 * multiplier`), `FastScrollbar` recovers and reaches `1.0f`, `appBarOffset` re-clamps, updated lambdas/units take effect, and `findActivity()` unwraps the host `Activity`.

### 1.4 System Invariants
1. Existing public APIs (`calculateScrollProgress` 4-arg, `StatsData.fromDatabase`, sheet signatures) remain 100% backwards-compatible.
2. Canonical `TTColor.Zone1..Zone6` palette (`ATT-10831`) and `ArchitectureConformanceContractTest` baselines remain untouched.
3. Zero `strings*.xml` modifications required (`N/A - 0 new or modified UI strings`; existing 9-locale parity preserved).

---

## 2. Test Specification (`TST-UI-2816`)

* **TC-1 (`TST-UI-2816.1`) — G-07 Unit & Behavioral Compose UI**: Dedicated `@Tst("TST-UI-2816.1")` tests in `DeleteLapConfirmationDialogBehaviorTest` (Robolectric `createComposeRule()` verifying `3.333 m/s -> 5:00 min/km`, `0.0 m/s -> --`, cycling speed unaffected) and `StatsDataAndPeriodHelperTest` (`AltitudeFormatter` Metric/Imperial ascent, ISO Monday-to-Sunday across `Locale.US`/`Locale.GERMANY` on Sunday, bounded `startYear` for `"0001-01-01"` / `"1900-01-01"` / `"9999-01-01"` / `null`).
* **TC-2 (`TST-UI-2816.2`) — G-08 Behavioral Compose UI & Bounds**: Dedicated `@Tst("TST-UI-2816.2")` tests in `LapSheetsResilienceUiTest` (Robolectric `createComposeRule()`): AMOLED surface preservation in `LapEditBottomSheet`, updated backdrop dismiss callback, edit-Lap-1 -> Next -> Cancel (`0` `onSaveLap` calls) vs explicit Save (persists edited drafts), `MoveLapBoundaryOnMapSheet`/`CreateLapOnMapSheet` error-clearing `isLoading`, `isMoving`/`isSplitting` recovery, vertical scrollability, and `computeBoundaryIndexBounds` 1-sample non-inverted bounds.
* **TC-3 (`TST-UI-2816.3`) — G-09a Parsers, Finite Guards, Units & Gauge**: Dedicated `@Tst("TST-UI-2816.3")` tests in `FilterAndMetricGuardsUiTest` (`parseNonNegativeLocalizedDecimal` `"12,5"`, `"12.5"`, `"-1"`, `"NaN"`, `NumericIntervalFilterSection` Compose input, `FilterFormattingUtils` `NaN`/`Infinity`/`<= 0` & reactive unit switch, `CardioPowerDynamicsRow` `NaN`/`Infinity` Compose render, `WPrimeBatteryGaugeBar` `0.dp`/`2.dp` narrow-width Compose render + geometry helper, `StravaActivitySection` `CancellationException` & reactive unit toggle).
* **TC-4 (`TST-UI-2816.4`) — G-09b Scrollbar, SplitPane, CollapsingAppBar, Activity Unwrap & `Rule 8.5` Evidence**: Dedicated `@Tst("TST-UI-2816.4")` tests in `CoreUiPrimitivesResilienceTest` (`FastScrollbar` transient shrink recovery, coalesced drag, `1.0f` bottom progress, 4-arg legacy compatibility; `SplitPaneMath` `<= 0f`/`NaN` + `SplitPaneDivider` updated `onReset`; `CollapsingAppBarNestedScrollConnection` shrink re-clamp; `BackgroundReliabilityPromptCard` `ContextThemeWrapper` `findActivity()` in `shouldShowPermissionRationaleSafe` & `openAppPermissionSettings`) + compressed Light/Dark/AMOLED `Rule 8.5` PNGs (`<= 720px`, `<= 250 KB`) inspected via `read_file` & live `emulator-5554` verification.

---

## 3. Traceability Matrix

| Test Case | Scope | Planned Target Suite (`@Tst`) | Requirement | Status |
| :--- | :--- | :--- | :--- | :--- |
| `TST-UI-2816.1` | Unit + Compose UI | `DeleteLapConfirmationDialogBehaviorTest`, `StatsDataAndPeriodHelperTest` | `REQ-UI-2816.1` | Planned |
| `TST-UI-2816.2` | Compose UI + Unit | `LapSheetsResilienceUiTest` | `REQ-UI-2816.2` | Planned |
| `TST-UI-2816.3` | Unit + Compose UI | `FilterAndMetricGuardsUiTest` | `REQ-UI-2816.3` | Planned |
| `TST-UI-2816.4` | Unit + Compose UI + Emulator | `CoreUiPrimitivesResilienceTest`, `Rule 8.5` PNGs, `emulator-5554` | `REQ-UI-2816.4` | Planned |
