# Stage 5 Walkthrough: ATT-10153 - Fix ui/aftermath/ Stale CropWorkoutViewModel, Null-Island/§2.4 Crop Apex Divergence & Numerical NaN/OOM Hazards

**Ticket**: [ATT-10153](https://atrainingtracker.atlassian.net/browse/ATT-10153) | **Gate 3**: [ATT-10172](https://atrainingtracker.atlassian.net/browse/ATT-10172) (`PASS`) | **Epic**: [ATT-235](https://atrainingtracker.atlassian.net/browse/ATT-235)  
**Target Release**: `V5.0.0` | **Active Sprint**: `2026-12-06_02_Spät` | **Branch**: `feature/ATT-10153`  
**Requirement / Test Trace**: `REQ-STB-039` (`.1`–`.5`) $\leftrightarrow$ `TST-STB-039` (`.1`–`.5`) `[Verified]` | **Date**: 2026-12-06

---

## 1. Summary of Implemented Changes
1. **Fresh `CropWorkout` Reopen & Actual `BSportType` (`REQ-STB-039.1`)**: Added `bSportType: BSportType = BSportType.UNKNOWN` to `CropWorkoutUiState`; added `loadJob`, `needsReload`, `markStale()`, `reloadIfStale()`, and off-main-thread `bSportType` fallback to `CropWorkoutViewModel` (synchronously resetting `needsReload = false` and clearing stale points/bounds before suspension, cancelling `loadJob` on `markStale()` when `!isCropping`); wired `LaunchedEffect`/`DisposableEffect`, `remember(workoutId, uiState.bSportType, pathPoints)`, and defensive `isValidRetainedCoordinate` in `CropWorkoutScreen`.
2. **Null-Island Filtering, `§2.4` Crop Apex Parity & `JSONObject` Backup (`REQ-STB-039.2`)**: Filtered `(0.0, 0.0)` / non-finite / out-of-range coordinates in `WorkoutRepository.getCropSamplePoints()`; promoted `findApexFromPoints` to pure `WorkoutClusterEngine.Companion` (`AndroidGeoDistance`, `0` `.ui.*` imports) and delegated `WorkoutCropExtremaRecomputer.computeRetainedGeoExtrema()` apex/distances to `WorkoutClusterEngine` (`§2.4`); serialized `crop_backup_*.json` via `org.json.JSONObject` (`serializeCropBackupJson`); synced `docs/architecture/detailed_design/workout_repository.md` (`v1.0.19`).
3. **Bounded Histogram Allocation & Non-Finite Guards (`REQ-STB-039.3`)**: Added `MAX_HISTOGRAM_BINS = 1_000`, `.isFinite()`/`dt > 0L` filtering, `Long`-safe bin clamping, and widened-bin overflow guards across `TelemetryHistogramCalculator.calculateGradeHistogram`, `computeLinearMarginalHistogram`, `calculateHistogram`, and `calculateTailCutoff`.
4. **HRV Estimator, Comparison Math & Summary Card Safety (`REQ-STB-039.4`)**: Rejected non-finite `hrvDfaA1`/`hrvArtifactRate`/`intensity`/targets and regression scalars in `HrvThresholdEstimator`; guarded all `.roundToInt()`/`.toInt()`/`String.format()` sites in `HrvZoneComparisonMath` and `HrvThresholdSummaryCard` (omitting non-finite `%d` parenthetical `Text` at `:628`/`:652`).
5. **`CardioPowerDynamicsCard`, `PeriodBarGraph` & `AltitudeFormatter` Safety (`REQ-STB-039.5`)**: Added `.isFinite()` guards with `"--"` fallback & finite fatigued-window gating in `CardioPowerDynamicsCard`; guarded `formatMetricValue`, `calculateSportSegments`, `maxMetricValue`, `heightFraction`, and `Modifier.weight(...)` in `PeriodBarGraph`; guarded imperial feet overflow in `AltitudeFormatter.formatCompactWithUnits`.

## 2. Verification & Evidence
* **Machine Evidence Bundle (`ATT-9544`)**: [`docs/engineering/test_evidence/tickets/ATT-10153/`](../test_evidence/tickets/ATT-10153/evidence_summary.json) (SHA-256 `manifest.json`, JUnit XML summary, and live `emulator-5554` PNGs).
* **Tier 1 Targeted Unit, Robolectric Compose UI & Contract Scope (`50 suites`, `290/290 PASS`, `0 fail`, `0 skip`)**:

| Verification Scope | Suites / Classes | Result |
| :--- | :--- | :---: |
| `TST-STB-039.1` (Crop ViewModel & Behavioral Compose UI) | `CropWorkoutViewModelTest` (`3/3`), `CropWorkoutScreenUiTest` (`1/1`, `createComposeRule`), `CropWorkoutScreenContractTest` (`4/4`), `CropWorkoutLocalizationTest` (`1/1`), `CropLapsRecalculationTest` (`2/2`) | **11/11 PASS** |
| `TST-STB-039.2` (Null-Island, `§2.4` Apex, `JSONObject`, Cluster) | `WorkoutCropExtremaRecomputerTest` (`10/10`), `WorkoutRepositoryCropTest` (`8/8`), 32 `database.*Cluster*Test` suites (`168/168`) | **186/186 PASS** |
| `TST-STB-039.3` (Histograms) | `TelemetryHistogramCalculatorTest` (`14/14`) | **14/14 PASS** |
| `TST-STB-039.4` (HRV Estimator, Comparison & Compose UI) | `HrvThresholdEstimatorTest` (`11/11`), `HrvZoneComparisonMathTest` (`18/18`), `HrvThresholdSummaryCardTest` (`11/11`), `HrvThresholdSummaryCardNonFiniteUiTest` (`1/1`, `createComposeRule`) | **41/41 PASS** |
| `TST-STB-039.5` (CardioPower, PeriodBarGraph & Altitude) | `CardioPowerDynamicsCardTest` (`2/2`, `createComposeRule`), `PeriodBarGraphTest` (`15/15`), `PeriodBarGraphNonFiniteUiTest` (`1/1`, `createComposeRule`), `AltitudeFormatterTest` (`3/3`) | **21/21 PASS** |
| Architecture & SWE.3 Parity Contracts | `ArchitectureConformanceContractTest` (`14/14` — `WorkoutRepository.kt` `5,047/5,117` LoC, `WorkoutClusterEngine.kt` `1,581/1,635` LoC, `0` `.ui.*` imports), `DetailedDesignParityContractTest` (`3/3`) | **17/17 PASS** |

## 3. Live `emulator-5554` Smoke & `Rule 8.5` Visual Inspection
* Deployed debug build via `python3 tools/agent_emulator.py exec --ensure -- ...`, navigated via `uiautomator dump` coordinates across Workouts (Aftermath) and Periods (`PeriodBarGraph` active with `W49` `1m` bar), verified `adb -s emulator-5554 logcat -b crash -d` clean (`0` crashes).
* Visually inspected both PNGs via `read_file`: (1) Geometry & bars crisp with rounded top / sharp bottom corners; (2) M3 surface & `TTColor` sport bar colors intact; (3) Single-line segmented buttons & labels (`Duration`/`Distance`/`Ascent`, `All`/`Rides`/`Runs`/`Other`) with zero wrapping/truncation; (4) Clear touch targets.
* Screenshots: [`ATT-10153_aftermath_smoke.png`](img/ATT-10153_aftermath_smoke.png), [`ATT-10153_periods_smoke.png`](img/ATT-10153_periods_smoke.png).
