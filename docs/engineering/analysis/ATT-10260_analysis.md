# Stage 1 Analysis: ATT-10260 - Fix Workout Laps, Stats & Shared UI Component Defects (G-07/G-08/G-09)

**Ticket**: [ATT-10260](https://atrainingtracker.atlassian.net/browse/ATT-10260) (`tier-a`, `3 SP`, `Critical`) | **Epic**: [ATT-8119](https://atrainingtracker.atlassian.net/browse/ATT-8119) | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-25_02_Spät` (ID `603`) | **Branch**: `feature/ATT-10260` | **Author**: Lane 1 Author (`--as agent1`) | **Date**: `2026-12-25`

---

## 1. Problem Statement & Motivation
KW50 holistic review `ATT-10178` (`d202c297`) identified three clusters of functional/stability defects across shared UI components (`G-07`, `G-08`, `G-09`): ~10x corrupted running pace previews in lap deletion, ascent formatted as distance, locale-dependent/unbounded stats period loops, lap sheet theme/window clobbering and silent save-on-cancel, stuck loading/submit locks and unscrollable clipping on map lap sheets, broken comma-decimal filter parsing across 7/9 locales, unchecked `NaN`/`Infinity` `.roundToInt()` crashes, negative Canvas `Size`, permanently hidden `FastScrollbar`, stale gesture callbacks, div-by-zero split math, and unclamped collapsing header shrink.

## 2. Root Cause Analysis & Independent Hypothesis Verification
* **Independent Peer Review & Verification (4-Augen-Prinzip against live `sprint/2026-12-25_02_Spät`)**:
  * **G-07 — All 3 Confirmed Live**:
    1. `DeleteLapConfirmationDialog.kt:214` passes `previewLap.speedAverageMps` (m/s) directly to `formatters.pace.format_with_units(...)`, whereas `PaceFormatter` expects s/m (`1.0 / speedAverageMps` guarded by `> 0.001`, matching `LapEditBottomSheet.kt:454`).
    2. `StatsData.kt:49,:57` formats `stats.totalAscentM` with `DistanceFormatter()` instead of `AltitudeFormatter()` (`coding_standards.md §1.1`).
    3. `StatsPeriodHelper.kt:52,:65,:119` uses locale-dependent `Calendar.DAY_OF_WEEK = firstDayOfWeek` (breaks ISO Monday weeks / Sunday wraparound) and unvalidated `startYear` from `firstUsageDate` allowing unbounded SQLite query loops on corrupt dates.
  * **G-08 — All Confirmed Live (exact line shifts noted)**:
    1. `LapEditBottomSheet.kt:148` wraps `Dialog` in default `ATrainingTrackerTheme` (`setWindowColors = true`, `isSystemInDarkTheme()`), clobbering AMOLED/app theme & host window bars; `:227-231` captures stale `animateDismiss()` in `pointerInput(Unit)`; `:377,:398,:415` call `saveCurrentLap()` on Previous/Next/Move even if user cancels; `:625-630` catches `Exception` without rethrowing `CancellationException`.
    2. `MoveLapBoundaryOnMapSheet.kt:95` sets `scrollable = false` (clips 200dp map + slider + cards on compact screens; sheet has only horizontal `LazyRow`, no vertical `LazyColumn`); `:128-135` (`rememberMoveLapSamples`) lacks `try/catch/finally` & `repository == null` guard (stuck spinner); `:104` never resets `isMoving` on failure; `:194-195` (`computeBoundaryIndexBounds`) inverts `minBoundaryIndex`/`maxBoundaryIndex` on 1-sample adjacent laps (`startK=0, endKPlus1=1` yields `min=0, max=1`). `CreateLapOnMapSheet.kt:70-79,:107` has identical missing `try/catch/finally` and `isSplitting` lock.
  * **G-09 — 8 Confirmed Live, 2 Partially/Already Fixed (`SplitPaneMath` lives in `SplitPaneDivider.kt`)**:
    1. `NumericIntervalFilterSection.kt:105,:116`: `str.toDoubleOrNull()` rejects comma decimals (`"12,5"`) in 7/9 locales and allows negative/`NaN`.
    2. `CardioPowerDynamicsRow.kt:50-86` & `FilterFormattingUtils.kt:74-95`: unchecked `.roundToInt()` crashes on `NaN`/`Infinity`; `FilterFormattingUtils.kt:41-43` & `StravaActivitySection.kt:141-147` cache `TrainingApplication.getUnit()` in unkeyed `remember {}` (stale after unit switch).
    3. `WPrimeBatteryGaugeBar.kt:146,:173`: `Size(bodyWidth - strokeWidthPx, bodyHeight - strokeWidthPx)` goes negative on narrow/zero width.
    4. `FastScrollbar.kt:114-118,:161,:191-215,:241`: reads `layoutInfo` in composition body; early-returns on `trackHeightPx < thumbHeightPx` unmounting `onGloballyPositioned` (permanent hide after transient shrink); launches uncoalesced `scrollToItem` coroutines per drag frame; bottom progress caps `< 1.0f` (must preserve 4-arg `calculateScrollProgress` API for `FastScrollbarTest`).
    5. `SplitPaneDivider.kt:57-72,:93-97` (`SplitPaneMath` is an `object` inside `SplitPaneDivider.kt`, no separate `SplitPaneMath.kt`): divides by unguarded `availableHeightPx` and captures stale `onReset` in `pointerInput(Unit)`.
    6. `CollapsingAppBarNestedScrollConnection.kt:51-57`: shrinking `appBarMaxHeight` fails to re-clamp `rawOffset`/`appBarOffset`.
    7. **Already Fixed (`ATT-10247`, `0dd7f0e1`)**: `StravaActivitySection.kt:76-78` already calls `e.rethrowIfCancellation()` — verified live; add regression test + fix stale `:141-147` `isMetric`.
    8. **Partially Already Fixed (`ATT-10636`, `8765cbc6`)**: `BackgroundReliabilityPromptCard.kt:298-299` (`shouldShowPermissionRationaleSafe`) already uses `context.findActivity()`, **but** `openAppPermissionSettings` (`:180`) still checks `context !is Activity` without `context.findActivity()` — fix `:175-188` and regression-test both.

## 3. User Scope Grounding (ATT-1250)
* **In-Scope**: Fix every live defect in G-07, G-08, G-09 across the 15 target production files, add dedicated `@Tst` unit/Compose regression tests and `Rule 8.5` PNG evidence.
* **Out-of-Scope**: `ATT-10261` (M3 polish/i18n/emojis/touch targets), `ATT-10262` (monolith splits/Detekt debt), `ATT-10226` (backend `LapSplitAndMoveCalculator` already merged), `ATT-10247` (`SegmentsRepository`).

## 4. Requirement Archaeology & Chesterton's Fence Audit
Net-new requirement (`REQ-UI-*`, reserved in Stage 2) codifying UI component calculation, state-safety, and gesture invariants across G-07/G-08/G-09. Existing requirements (`REQ-UI-148`, `REQ-UI-223`, `REQ-UI-254`, `REQ-UI-416`, `REQ-UI-449`, `REQ-UI-450`, `REQ-UI-454`, `REQ-UI-508`, `REQ-UI-509`, `REQ-REV-010`, `REQ-PRI-007`) remain intact; 4-arg `calculateScrollProgress(...)` and `StatsData.fromDatabase(..., Stats)` signatures are preserved for backwards compatibility.

## 5. Change-Request Impact Analysis (SUP.10)
* **Affected Requirements**: Net-new `REQ-UI-*` (Stage 2); reinforces `REQ-UI-148/223/254/416/449/450/454/508/509`, `REQ-REV-010`, `REQ-PRI-007`. `SYS.2`/`SYS.3` impact: **None** (pure UI/formatting/gesture scope; no sensors, RF, HAL, FGS, or external API changes).
* **Affected Architecture Elements**: 15 files across `ui/components/{workoutlaps,stats,workoutdetails,strava,core}`, `ui/components/WPrimeBatteryGaugeBar.kt`, `ui/common/filters/`, `ui/util/`, `ui/onboarding/permission/`. Living SWE.3 `docs/architecture/detailed_design/` impact: **None**.
* **Verification Impact & Test Surface**: Dedicated `@Tst` JVM & Robolectric Compose test suites covering all 15 files + existing package tests (`FastScrollbarTest`, `SplitPaneMathTest`, `CollapsingAppBarNestedScrollConnectionTest`, `FilterFormattingUtilsTest`, `NumericIntervalFilterSectionTest`, `DeleteLapConfirmationDialogTest`, `MoveLapBoundaryOnMapSheetTest`, `CreateLapOnMapSheetTest`, `WPrimeBatteryGaugeBarLayoutTest`, `WorkoutDetailsCardioPowerRowTest`, `BackgroundReliabilityPromptTest`) + `Rule 8.5` Light/Dark/AMOLED PNGs & `emulator-5554` verification.
* **Risk Assessment & Invariants**: **MEDIUM–HIGH (`tier-a`)** — touches shared core composables (`FastScrollbar`, `SplitPaneDivider`, `CollapsingAppBarNestedScrollConnection`, `LapEditBottomSheet`) used across multiple tabs. Mitigated by preserving all public APIs, zero `strings.xml` churn, and strict behavioral tests.

## 6. Architectural Strategy & High-Level Solution
Apply minimal, targeted fixes in-place across the 15 files (max file LoC `799 <= 1,500`): canonical formatters (`1.0 / speed`, `AltitudeFormatter`), locale-independent ISO Monday math & bounded year window (`2000..currentYear`), draft-map cancel semantics & `Dialog` theme inheritance in `LapEditBottomSheet`, `try/catch/finally` + submit-lock recovery + `scrollable = true` + non-inverted bounds in map lap sheets, localized non-negative decimal parser, `.isFinite()` guards, non-negative Canvas `Size`, always-mounted `FastScrollbar` measurement box with coalesced drag scrolling & full-range progress, `rememberUpdatedState` in `pointerInput(Unit)`, safe `SplitPaneMath` guards, re-clamping `appBarMaxHeight` setter, reactive unit reads, and `context.findActivity()` in `openAppPermissionSettings`.

## 7. System Invariants & Risk Assessment
* **Core Invariants**: (1) Backwards-compatible public signatures (`calculateScrollProgress`, `StatsData.fromDatabase`, `LapEditBottomSheet`, `MoveLapBoundaryOnMapSheet`, `CreateLapOnMapSheet`, `SplitPaneDivider`, `CollapsingAppBarNestedScrollConnection`); (2) Canonical `TTColor.Zone1..Zone6` palette (`ATT-10831`) untouched in `WPrimeBatteryGaugeBar`; (3) Zero `strings.xml` regressions / zero `app/src/` edits prior to Gate 3 `PASS`; (4) Human Decision Gate preserved.
* **Risk Rating**: **HIGH (`tier-a`)** — critical athlete-facing calculation errors, crashes, and shared UI primitives across multiple screens.
