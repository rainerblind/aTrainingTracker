# Stage 5 Walkthrough: ATT-10270

- **Ticket**: `ATT-10270` (`tier-a`, 3 SP, `severity-critical`, Epic `ATT-8119`)
- **Target Release**: `V5.0.0`
- **Branch**: `feature/ATT-10270` (rebased onto `sprint/2026-12-26_02_Spät` @ `4677b611`)
- **Requirements / Tests**: `REQ-SPT-011` (`.1`–`.3`) `[Verified]` ↔ `TST-SPT-015` (`.1`–`.3`) `[Verified]`
- **Gate 3**: `ATT-10960` (`GATE_PASSED`, all 5 review guardrails incorporated)
- **Evidence Bundle**: `docs/engineering/test_evidence/tickets/ATT-10270/`

## 1. Summary of Implemented Fixes (`ATT-10176` `G-06`..`G-08`)
1. **Standalone `RaceResults` Parity & Shared Ranking (`G-06`, `REQ-SPT-011.1`)**:
   - Rewrote `SportingJourneyBadgeQueries.queryRaceBadgeStats` with a `UNION ALL` spanning workout-linked/tagged races and standalone `RaceResults` (`r.workout_id IS NULL`) with active `horizon`/`sportFilter` parity, projected `sort_date` + `ORDER BY sort_date DESC`, dual `[year, year]` args for `UNION ALL` (preserving single `[year]` for `queryTaggedRacesFallback`), separate `"w:$wId"`/`"r:$rId"` dedup, and `if (raceCount == 1)` capture so a newest standalone race (`workoutId == null`) is never overwritten.
   - Deduplicated `RankedRacePlacement`, `evaluateRacePlacement`, and `isBetterRacePlacement` in `SportingJourneyInsightModels.kt` (shared by `SportingJourneyBadgeQueries` and `SportingJourneyInsightQueries`).
2. **Canvas `coerceIn` Safety, `.isFinite()` Math Guards & Dual EF Cohorts (`G-07`, `REQ-SPT-011.2`)**:
   - Guarded Canvas upper bounds with `.coerceAtLeast(min)` in `SportingJourneyPhysiologySection`, `SportingJourneyRhythmChart`, and `SportingJourneyElevationChart`, plus `pt.value.isFinite()` prior to `coerceIn`.
   - Added `.isFinite()` & overflow guards before rounding/formatting across `SportingJourneyCalculator`, `SportingJourneyTelemetryQueries`, `SportingJourneyPhysiologySection`, `SportingJourneyRhythmChart`, `SportingJourneyHeroSection`, `SportingJourneyTelemetrySection`, and `SportingJourneyWorldBadgeBuilder`.
   - Preserved both Power and Speed cohorts via `AerobicEfficiencyEvolution.secondaryCohort` and added 9-locale `EfCohortSegmentedRow` (`SingleChoiceSegmentedButtonRow`, `icon = {}`) syncing both the EF tile and `PhysiologyTrendSection`.
3. **Reactive Units, Canonical Formatters, Stable Gestures & Clamping (`G-08`, `REQ-SPT-011.3`)**:
   - Added reactive `SportingJourneyViewModel.isImperial: StateFlow<Boolean>` with strong `OnSharedPreferenceChangeListener` refs unregistered in `onCleared()` (reading `SP_UNITS` directly for Robolectric parity while honoring `TrainingApplication.setUnitForTesting`), live `loadData()` refresh, and `@Composable rememberIsImperial()` for standalone composables (`SportingJourneyHeroSection`, `SportingJourneyScreen`, `SportingJourneyComponents`, `SportingJourneyShareSheet`).
   - Delegated speed, pace, and rhythm-axis distance formatting to canonical `SpeedFormatter.formatMpsWithShortUnits`, `PaceFormatter.formatMpsWithShortUnits`, and `DistanceFormatter.metersToUserUnit`/`shortUnitSuffix`.
   - Refactored `PhysiologyTrendCanvas` to `pointerInput(Unit)` + `rememberUpdatedState` + per-gesture `plotW`, and clamped `ritualPercentage.coerceIn(0, 100)` in `ExplorerRitualGemCard`.
   - Added 9-locale parity for `sporting_journey_physiology_ef_cohort_power` & `sporting_journey_physiology_ef_cohort_speed` across all 9 `strings_sporting_journey.xml` files. All 19 production files remain within Stage 3 LoC budgets.

## 2. Verification & Static Analysis Results
- **Tier-1 Targeted Unit, Robolectric, Compose UI, Localization & Contract Tests**: **`211 / 211` PASS across `28` suites** (`0` fail, `0` err, `0` skip):
  - `SportingJourneyRepositoryTest` (`16/16`), `SportingJourneyCalculatorTest` (`28/28`), `SportingJourneyTelemetryRepositoryTest` (`4/4`), `SportingJourneyChartsUiTest` (`8/8`), `SportingJourneyTelemetryUiTest` (`7/7`), `SportingJourneyViewModelTest` (`6/6`), `SportingJourneyScreenUiTest` (`7/7`), `SportingJourneyInsightsRepositoryTest` (`9/9`), all remaining `ui.sportingjourney.*` suites (`98/98`), `SpeedFormatterTest` (`3/3`), `PaceFormatterTest` (`5/5`), `DistanceFormatterTest` (`3/3`), `TranslationParityTest` (`12/12`), `ArchitectureConformanceContractTest` (`17/17`).
- **Static Analysis**: `:app:detekt` **`0` issues**; `check_static_analysis_baselines.py --require-pmd --base-ref sprint/2026-12-26_02_Spät` **PASS** (`detekt=7387`, `lint=128` with `0` Recycle, `pmd=58`); `0` new Kotlin/Java compiler warnings.
- **Governance & Master Indexes**: `verify_requirement_governance.py` **PASS (`0` errors)**.

## 3. Visual (`Rule 8.5`) & Live Emulator (`Rule 9.3`) Verification
All 7 PNGs (`<= 720px`, `<= 250 KB`) under `docs/engineering/test_evidence/tickets/ATT-10270/screenshots/` were visually inspected via `read_file`:
- `01_physiology_ef_cohorts_light_en.png` (`720x1400`, `182 KB`): Light EN `EF · Power` selected; tile & 2022–2026 chart synced.
- `02_physiology_ef_cohorts_dark_speed.png` (`720x1392`, `184 KB`): Dark EN `EF · Speed` selected; tile (`1.38 m/min/bpm`) & 2024–2026 chart synced cleanly.
- `03_physiology_ef_cohorts_de_130pct.png` (`720x1600`, `217 KB`) & `03b_physiology_ef_cohorts_pl_amoled_imperial_130pct.png` (`720x1600`, `221 KB`): `EF · Leistung` / `EF · Tempo` and `EF · Moc` / `EF · Tempo` fit single-line at `360.dp @ 130%` across Light & AMOLED with zero wrapping/clipping.
- `04_compact_rhythm_elevation_de_130pct.png` (`720x1600`, `42 KB`): Ultra-compact (`24.dp`/`48.dp`) + normal Rhythm & Elevation cards render at `130%` with zero `coerceIn` crash and clean Everest pill spacing.
- `05_live_emulator_sporting_journey.png` (`540x1200`, `162 KB`) & `06_live_emulator_sporting_journey_scrolled.png` (`540x1200`, `175 KB`): Live `emulator-5554` (`app-play-debug.apk`, `3,107` workouts, `46,171.5 km`, `13/14` trophies, Races & Epics, Streaks, Gear, Commute, Climbs) scrolled smoothly with `APP_PID=31495`, `CRASH_LINES=0`, `FATAL_ERRS=0`.
