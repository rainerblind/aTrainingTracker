# Stage 3: Implementation Plan - ATT-10148: Live Cockpit Input & Telemetry Bugs

**Ticket**: `ATT-10148` (`3 SP`, `Bug`, `tier-a`, `severity-critical`) | **Parent Epic**: `ATT-5908` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-06_02_Spät` | **Branch**: `feature/ATT-10148` (base `1bf4e7ce`, Gate 3 Rev 1) | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-06  
**Requirement Mapping**: `REQ-TRK-101` (`REQ-TRK-101.1`–`.4`) | **Test Mapping**: `TST-TRK-101` (`TST-TRK-101.1`–`.4`)

---

## 1. Architecture, Design & Machine-Checkable LoC Budgets (`SWE.2` / `SWE.3`)
* **Layering & DRY (`coding_standards.md §1.1`, `§1.10`)**: Introduce pure-Kotlin `LocaleNumberParser` in `trainingtracker/util/` reused by `SensorSourceDialog` and `ConfigureFilterDialog`. Centralize dynamic-zone capability in `TrackingSparklineResolver.isDynamicZoneSupported(SensorType?)` delegated by `EditDialogUiState`, `TrackingSparklineResolver.resolveSparklineZoneThresholds`, and `SensorSparklineView.resolvePreviewSparklineZoneThresholds`. Keep all Compose text resyncs inside `LaunchedEffect`/`onValueChange` (zero snapshot writes during composition).
* **Living SWE.2/SWE.3 Impact (`REQ-PRO-114`)**: Zero changes to `TrackerService`, `BANALService`, `MyBTLEDevice`, fusion/EKF, SQLite schemas, or `WorkoutRepository`; no `docs/architecture/detailed_design/` edits needed. In Stage 4, ground `LocaleNumberParser.kt` in `docs/system/sysreq_live_tracking.md` & `system_software_traceability.md` (`Rule 8.7`).

| Target Production File (`app/src/main/java/com/atrainingtracker/trainingtracker/...`) | Current LoC | Target LoC Cap | Change Summary |
| :--- | :---: | :---: | :--- |
| `util/LocaleNumberParser.kt` | 0 (New) | <= 60 | Pure finite locale decimal parser (`^[+-]?(?:[0-9]+(?:[.,][0-9]*)?|[.,][0-9]+)$`, `.`/`,`, `isFinite()`) |
| `ui/tracking/controltracking/SensorSourceDialog.kt` | 615 | <= 655 | Open-keyed `altitudeInput` + `isAltitudeDirty`, clean seeding (no `NonNull -> null` overwrite), `KeyboardType.Decimal`, shared finite `parsedAltitudeMeters` |
| `ui/tracking/editsensorfield/ConfigureFilterDialog.kt` | 402 | <= 470 | Local `maTextValue`/`expTextValue`, `0.01..1.0` alpha alignment, split mode/type resync vs. self-emit suppression, backspace-to-empty, `isError` + `saveEnabled` |
| `ui/tracking/tracking/TrackingElevationProfileResolver.kt` | 173 | <= 190 | Guard `alt != null && alt.isFinite() && alt != 0.0` in `resolve()`; pre-sanitize finite endpoints (`takeIf { it.isFinite() }`) in `slicePath()` |
| `ui/tracking/editsensorfield/EditSensorFieldViewModel.kt` | 921 | <= 930 | Delegate `isDynamicZoneSupported`; normalize `"DYNAMIC_ZONE"` -> `"GLOBAL_DEFAULT"` in `loadInitialState()`, `onSensorTypeChanged()`, `onGraphColorChanged()`, `saveChanges()` |
| `ui/tracking/tracking/TrackingSparklineResolver.kt` | 256 | <= 285 | Add `isDynamicZoneSupported(SensorType?): Boolean` (excludes `POWER_TO_WEIGHT`) & guard `resolveSparklineZoneThresholds()` |
| `ui/tracking/SensorSparklineView.kt` | 752 | <= 755 | Guard `resolvePreviewSparklineZoneThresholds()` with `TrackingSparklineResolver.isDynamicZoneSupported(sensorType)` |

---

## 2. UI Consistency (`docs/design_guidelines.md`) & Upgrade-Path Behaviour (§5.6)
* **UI Consistency**: Preserves existing `AppModalBottomSheet`, `SingleChoiceSegmentedButtonRow`, `AppDialogActions.SaveCancel(saveEnabled = ...)`, and `OutlinedTextField` (`singleLine = true`, `isError`, `KeyboardType.Decimal`) across Light/Dark/AMOLED; adds zero string keys (`Localization Parity: N/A - 0 string changes`) and zero legacy `FilterChip` or nested-card anti-patterns.
* **Upgrade-Path Behaviour**: Zero DB/DataStore migrations. Existing persisted `POWER_TO_WEIGHT` tiles with `"DYNAMIC_ZONE"` fall back to solid `lineColor` at runtime AND normalize `"DYNAMIC_ZONE"` -> `"GLOBAL_DEFAULT"` on `loadInitialState()` (`:435`), `onSensorTypeChanged()`, `onGraphColorChanged()`, and `saveChanges()`, keeping the `ALL_METRIC` scope segmented button enabled and never re-persisting `"DYNAMIC_ZONE"`.

---

## 3. System Invariants & Preserved Contracts
1. **Strict Code Lock (`Rule 4.1`)**: ZERO `app/src/` edits in Stages 1–3; Stage 4 begins strictly after `check-gate ATT-10187` exits `0`.
2. **Altitude Calibration Invariants (`REQ-TRK-047.1`)**: Metric/imperial (`BANALService.METER_PER_FOOT`), `KnownLocations.db` save/update semantics, and `AltitudeFormatter` initial formatting remain intact; user edits/clears never wipe on 1-Hz `currentAltitude` or `matchedLocation` churn; clean `NonNull -> null` geofence-edge flicker never overwrites `altitudeInput` with `currentAltitude`.
3. **Filter, Elevation & Dynamic-Zone Invariants**: All 6 quick presets, `0.01..1.0` alpha domain, `15%` rolling-window elevation centering, valid negative route altitudes (`-20.0 m`), and `HR`/`POWER` (Watt)/`HRV_DFA_A1`/`W_PRIME_BAL` dynamic zones remain 100% preserved.

---

## 4. Atomic Stage 4 Implementation Sequence
* **Step 0 — Gate 3 Code Lock Check (`Rule 4.1`)**: Run `python3 tools/jira_util.py check-gate ATT-10187` and confirm `GATE_PASSED` (`exit 0`) before any `app/src/` edit.
* **Step 1 — Shared `LocaleNumberParser.kt` (`REQ-TRK-101.2`)**: Create `com.atrainingtracker.trainingtracker.util.LocaleNumberParser` with `parseFiniteDoubleOrNull(input: String): Double?` using explicit ASCII `[0-9]` regex `^[+-]?(?:[0-9]+(?:[.,][0-9]*)?|[.,][0-9]+)$`, `replace(',', '.')`, and `toDoubleOrNull()?.takeIf { it.isFinite() }`.
* **Step 2 — Fix `SensorSourceDialog.kt` (`REQ-TRK-101.1`, `REQ-TRK-101.2`)**:
  * Extract `internal fun formatInitialCalibrationAltitude(referenceAltitude: Double?, currentAltitude: Double?): String`.
  * Replace `remember(currentAltitude, matchedLocation)` (`:145-151`) with open-keyed `remember` for `altitudeInput`, `isAltitudeDirty`, and `lastSeededLocationKey`; set `isAltitudeDirty = true` in `onValueChange`. In `LaunchedEffect(matchedLocation?.locationId, matchedLocation?.referenceAltitude, currentAltitude)`: while `!isAltitudeDirty`, seed strictly on new non-null `(locationId, referenceAltitude) != lastSeededLocationKey` OR first finite `currentAltitude` into empty `""` (never overwriting on `NonNull -> null` flicker).
  * Switch `:201` to `KeyboardType.Decimal`. Compute one shared `parsedAltitudeMeters = LocaleNumberParser.parseFiniteDoubleOrNull(altitudeInput)?.let { if (TrainingApplication.getUnit() == MyUnits.IMPERIAL) it * BANALService.METER_PER_FOOT else it }?.takeIf { it.isFinite() }` powering both `Button(enabled = parsedAltitudeMeters != null)` and `onClick`.
* **Step 3 — Fix `ConfigureFilterDialog.kt` (`REQ-TRK-101.2`)**:
  * Hoist local `maTextValue`, `expTextValue`, `lastEmittedMaConstant`, and `lastEmittedExpConstant` (unkeyed on `uiState.filterConstant`). Split sync into two `LaunchedEffect`s: (1) `LaunchedEffect(uiState.selectedFilterType, uiState.isCustomFilterExpanded)` clears `lastEmitted* = null` and unconditionally resyncs text from `uiState.filterConstant`; (2) `LaunchedEffect(uiState.filterConstant)` suppresses self-emits ONLY on pure `filterConstant` updates.
  * Moving Average: filter digits, allow `""` without `"1"` snap, commit integer `>= 1` only. Exponential Smoothing: parse via `LocaleNumberParser`, align validation/commit/`isError`/`saveEnabled` strictly to **`0.01..1.0`** (preventing `"0,005"` clamp overwrite). Set `singleLine = true`, `isError`, and `isCustomInputValid = !uiState.isCustomFilterExpanded || when (finalFilterType) { MOVING_AVERAGE_TIME, MOVING_AVERAGE_NUMBER -> ...; EXPONENTIAL_SMOOTHING -> ... in 0.01..1.0; else -> true }` -> `AppDialogActions.SaveCancel(saveEnabled = isCustomInputValid)`.
* **Step 4 — Fix `TrackingElevationProfileResolver.kt` (`REQ-TRK-101.3`)**: Guard `:37` with `activeNavigatedRoute.path.any { val alt = it.altitude; alt != null && alt.isFinite() && alt != 0.0 }`; in `slicePath()` (`:123, :155`), pre-sanitize `val alt1 = p1.altitude?.takeIf { it.isFinite() }; val alt2 = p2.altitude?.takeIf { it.isFinite() }; val alt = if (alt1 != null && alt2 != null) alt1 + ratio * (alt2 - alt1) else alt1 ?: alt2`.
* **Step 5 — Unify Dynamic-Zone Predicate & Normalize Stale Tokens (`REQ-TRK-101.4`)**: Add `TrackingSparklineResolver.isDynamicZoneSupported(SensorType?): Boolean` (excluding `POWER_TO_WEIGHT`), delegate from `resolveSparklineZoneThresholds`, `EditDialogUiState.isDynamicZoneSupported`, and `resolvePreviewSparklineZoneThresholds`. In `EditSensorFieldViewModel`, normalize `"DYNAMIC_ZONE"` -> `"GLOBAL_DEFAULT"` when `!isDynamicZoneSupported(sensorType)` in `loadInitialState()` (`:435`), `onSensorTypeChanged()`, `onGraphColorChanged()`, and `saveChanges()`.
* **Step 6 — Targeted JVM + Robolectric Compose Tests, Visual Audit & Evidence Bundle (`TST-TRK-101.1`–`.4`)**:
  * Add `LocaleNumberParserTest.kt`, `ConfigureFilterDialogComposeTest.kt`, and extend `SensorSourceDialogContractTest.kt`, `SensorSourceDialogAltitudeCalibrationTest.kt`, `TrackingElevationProfileResolutionTest.kt` (both packages, incl. mixed `NaN`/finite `slicePath()`), `EditSensorFieldViewModelTest.kt` (incl. `loadInitialState()`/`onGraphColorChanged()`/`saveChanges()` stale `"DYNAMIC_ZONE"` normalization), `TrackingViewModelDynamicZoneSparklineTest.kt`, and `EditSensorFieldDialogSparklineTest.kt` with `@Tst("TST-TRK-101.*")`.
  * Run locked incremental Gradle (`Rule 7.5`, `--rerun --tests ...`, `:app:detekt`, `:app:assembleDebug`), capture & `read_file`-inspect Light/Dark/`de` PNGs (`Rule 8.5`), run `agent_emulator.py exec --ensure` live smoke (`0` crashes), run `tools/auto_gate.py --ticket ATT-10148 --tier tier-a --write-bundle --advance-jira`, promote `REQ-TRK-101`/`TST-TRK-101` to `[Verified]`, ground `LocaleNumberParser.kt` in `docs/system/`, and author `docs/engineering/walkthroughs/ATT-10148_walkthrough.md`.

---

## 5. Requirement-to-Step & Test Traceability Matrix
| Requirement | Plan Step(s) | Target File(s) | Test Case | Test Suite(s) |
| :--- | :---: | :--- | :---: | :--- |
| `REQ-TRK-101.1` | Steps 2, 6 | `SensorSourceDialog.kt` | `TST-TRK-101.1` | `SensorSourceDialogContractTest`, `SensorSourceDialogAltitudeCalibrationTest` |
| `REQ-TRK-101.2` | Steps 1, 2, 3, 6 | `LocaleNumberParser.kt`, `SensorSourceDialog.kt`, `ConfigureFilterDialog.kt` | `TST-TRK-101.2` | `LocaleNumberParserTest`, `ConfigureFilterDialogComposeTest`, `ConfigureFilterDialogTest` |
| `REQ-TRK-101.3` | Steps 4, 6 | `TrackingElevationProfileResolver.kt` | `TST-TRK-101.3` | `TrackingElevationProfileResolutionTest` (both packages) |
| `REQ-TRK-101.4` | Steps 5, 6 | `TrackingSparklineResolver.kt`, `EditSensorFieldViewModel.kt`, `SensorSparklineView.kt` | `TST-TRK-101.4` | `EditSensorFieldViewModelTest`, `TrackingViewModelDynamicZoneSparklineTest`, `EditSensorFieldDialogSparklineTest` |
