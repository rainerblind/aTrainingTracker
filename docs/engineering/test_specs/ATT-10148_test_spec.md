# Stage 2: Requirement & Test Specification - ATT-10148: Live Cockpit Input & Telemetry Bugs

**Ticket**: `ATT-10148` (`3 SP`, `Bug`, `tier-a`, `severity-critical`) | **Parent Epic**: `ATT-5908` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-06_02_Spät` | **Branch**: `feature/ATT-10148` (base `1bf4e7ce`, Gate 3 Rev 1)  
**Requirement Mapping**: `REQ-TRK-101` (`REQ-TRK-101.1`–`.4`) | **Test Spec ID**: `TST-TRK-101` (`TST-TRK-101.1`–`.4`)  
**Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-06

---

## 1. Requirement Specification (`REQ-TRK-101`)

### 1.1 Attributes
* **Priority**: Critical | **Type**: Functional | **Verification Method**: Unit, On-Device Manual
* **System Requirement(s)**: `SYSREQ-TRK-006`, `SYSREQ-TRK-008`
* **Implementation**: `LocaleNumberParser.kt`, `SensorSourceDialog.kt`, `ConfigureFilterDialog.kt`, `TrackingElevationProfileResolver.kt`, `EditSensorFieldViewModel.kt`, `TrackingSparklineResolver.kt`, `SensorSparklineView.kt`
* **Localization Parity**: `N/A - 0 string changes (existing 9-language resources preserved; European decimal comma ',' supported across de/es/fr/it/nl/pl/pt alongside '.')`

### 1.2 Normative Clauses
1. **Jitter-Safe Altitude Calibration Input (`REQ-TRK-101.1`)**:
   * `SensorSourceDialog.kt` **SHALL** initialize `altitudeInput` on dialog open (NOT keyed on live `currentAltitude` or full `matchedLocation`) with a dirty-flag guard (`isAltitudeDirty`) and `KeyboardType.Decimal`.
   * Once edited/cleared (`isAltitudeDirty == true`), 1-Hz `currentAltitude` ticks and `matchedLocation` emissions **MUST NOT** overwrite `altitudeInput`.
   * While clean (`!isAltitudeDirty`), `LaunchedEffect` **SHALL** seed strictly on new non-null `(locationId, referenceAltitude)` or first finite `currentAltitude` into `""` — geofence-edge `matchedLocation` `NonNull -> null` flicker **MUST NOT** overwrite `altitudeInput` with `currentAltitude` (zero composition-body snapshot writes, `§1.10`). One shared finite `parsedAltitudeMeters` (post-`METER_PER_FOOT`) **SHALL** govern both `Button(enabled = ...)` and `onClick`.
2. **Locale-Safe Finite Decimal Parsing & Ergonomic Custom Filter Inputs (`REQ-TRK-101.2`)**:
   * `LocaleNumberParser.parseFiniteDoubleOrNull(input: String): Double?` (`trainingtracker.util`) **SHALL** trim input, match explicit ASCII `[0-9]` with `.`/`,` (`^[+-]?(?:[0-9]+(?:[.,][0-9]*)?|[.,][0-9]+)$`), and reject `NaN`, `Infinity`, overflow, multi-separator, `d`/`f` suffixes, and non-ASCII digits.
   * `SensorSourceDialog.kt` and `ConfigureFilterDialog.kt` **MUST** parse via `LocaleNumberParser.parseFiniteDoubleOrNull`.
   * In `ConfigureFilterDialog.kt`: (a) `MOVING_AVERAGE_*` **SHALL** allow backspace-to-empty (`""`) without `"1"` snapping and commit integer `>= 1`; (b) `EXPONENTIAL_SMOOTHING` **SHALL** align validation/commit/`isError`/`saveEnabled` strictly to **`0.01..1.0`** (matching ViewModel clamping) and preserve `,`/cursor on pure `filterConstant` self-emits; (c) `selectedFilterType` / `isCustomFilterExpanded` transitions **SHALL** clear `lastEmitted*` and unconditionally resync text from `uiState.filterConstant`; (d) `saveEnabled` **MUST** be `false` with `isError = true` on invalid/empty custom numeric input and `true` whenever `!isCustomFilterExpanded` or for `INSTANTANEOUS`/`AVERAGE`/`MAX_VALUE`.
3. **Null- & Non-Finite-Altitude Route Fallback & `slicePath()` Endpoint Sanitization (`REQ-TRK-101.3`)**:
   * `TrackingElevationProfileResolver.resolve()` **SHALL** qualify `activeNavigatedRoute` strictly when `path.size >= 2` and `path.any { val alt = it.altitude; alt != null && alt.isFinite() && alt != 0.0 }`; all-`null`/`0.0`/`NaN`/`±Infinity` routes **MUST** fall back to sanitized `recordedPathPoints`.
   * `slicePath()` **MUST** pre-sanitize endpoints (`val alt1 = p1.altitude?.takeIf { it.isFinite() }; val alt2 = p2.altitude?.takeIf { it.isFinite() }; val alt = if (alt1 != null && alt2 != null) alt1 + ratio * (alt2 - alt1) else alt1 ?: alt2`) so neither branch can leak `NaN`/`±Infinity`.
4. **Single Shared Dynamic-Zone Predicate & Stale Token Normalization (`REQ-TRK-101.4`)**:
   * `TrackingSparklineResolver.isDynamicZoneSupported(sensorType: SensorType?): Boolean` **SHALL** be the single source of truth (`HR`, Watt `POWER` family excluding `POWER_TO_WEIGHT`, `HRV_DFA_A1`, `W_PRIME_BAL`), delegated by `EditDialogUiState`, `resolveSparklineZoneThresholds()`, and `resolvePreviewSparklineZoneThresholds()`.
   * `EditSensorFieldViewModel` **MUST** normalize `"DYNAMIC_ZONE"` -> `"GLOBAL_DEFAULT"` when `!isDynamicZoneSupported(sensorType)` in **both** `loadInitialState()` and `onSensorTypeChanged()`, with defensive guards in `onGraphColorChanged()` and `saveChanges()`.

---

## 2. Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Preserves `[Verified]` `REQ-TRK-047.1`, `REQ-UI-167`, `REQ-UI-355`, `REQ-TRK-082.2` unchanged (`Rule 8.3`); adds net-new `REQ-TRK-101`.
2. **Historical Origin & Commit Trace**: `ATT-4845`/`ATT-5072`, `ATT-1276`, `ATT-3199`/`ATT-3317`, `ATT-7761`/`ATT-9726`.
3. **Root Reason for Existing Formulation**: `REQ-TRK-082.2` excluded `POWER_TO_WEIGHT` from `PWR_BIKE` Watt cutoffs; `EditSensorFieldViewModel` duplicated the list and inadvertently kept `POWER_TO_WEIGHT`.
4. **Preservation of Core Invariants**: Metric/imperial conversion, `KnownLocations.db` semantics, filter presets, 15% rolling elevation window, `HR`/`POWER`/`HRV_DFA_A1`/`W_PRIME_BAL` dynamic zones, SQLite schemas, and 9-locale strings remain unchanged.

---

## 3. Acceptance Criteria (Given-When-Then)
* **AC-1 (`REQ-TRK-101.1`)**: *Given* `SensorSourceDialog(ALTITUDE)` open and edited to `"512,5"` or `""`, *When* 1-Hz `currentAltitude` ticks or `matchedLocation` flickers (`NonNull -> null`), *Then* typed text persists undisturbed (and clean `NonNull -> null` keeps seeded altitude), Calibrate uses shared finite `parsedAltitudeMeters`, and `"NaN"`/`"Infinity"`/`""` disable Calibrate.
* **AC-2 (`REQ-TRK-101.2`)**: *Given* `ConfigureFilterDialogContent`, *When* backspacing `"3"` to `""` -> `"10"`, typing `"0,25"` vs `"0,005"`/`"1,5"`, or switching Presets <-> Custom / `FilterType`, *Then* `""` stays empty (Save disabled), `"10"` commits `10.0`, `"0,25"` commits `0.25` in `0.01..1.0` without `,`/cursor snap, `"0,005"`/`"1,5"` disables Save without overwriting text, mode/type switches resync unconditionally, and Presets/non-numeric types keep Save enabled.
* **AC-3 (`REQ-TRK-101.3`)**: *Given* all-`null`/`0.0`/`NaN`/`Infinity` navigated routes, *When* `resolve()` runs, *Then* fallback returns sanitized `recordedPathPoints` (`isRouteElevation == false`); mixed `NaN` + finite endpoints in `slicePath()` return finite fallback altitude; negative `-20.0 m` routes still qualify.
* **AC-4 (`REQ-TRK-101.4`)**: *Given* all `SensorType.entries` and a legacy persisted `POWER_TO_WEIGHT` `"DYNAMIC_ZONE"` row, *When* queried or loaded/switched/edited/saved, *Then* all 3 surfaces agree (`POWER_TO_WEIGHT` -> `false`/`null`) and `"DYNAMIC_ZONE"` normalizes to `"GLOBAL_DEFAULT"` (keeping `ALL_METRIC` enabled and never persisting `"DYNAMIC_ZONE"`).

---

## 4. Test Specification & Traceability Matrix (`TST-TRK-101`)
| Test Case | Scope & Concrete Assertions | Target Test Suite(s) | Requirement | Status |
| :--- | :--- | :--- | :---: | :---: |
| `TST-TRK-101.1` | Robolectric Compose: 1-Hz `currentAltitude` + `matchedLocation` jitter never wipes typed/cleared text; clean `NonNull -> null` keeps altitude; first-fix & new-location seeding; shared finite `parsedAltitudeMeters` (`"512,5"`/`"512.5"` metric+imperial); invalid disabled | `SensorSourceDialogContractTest`, `SensorSourceDialogAltitudeCalibrationTest` | `REQ-TRK-101.1` | Planned |
| `TST-TRK-101.2` | JVM `LocaleNumberParserTest` (ASCII `[0-9]`, `.`/`,`, sign, `NaN`/`Infinity`/overflow/suffix/multi-sep/non-ASCII); Robolectric Compose `ConfigureFilterDialogComposeTest` (`""` -> `"10"`, `0.01..1.0` incl. `"0,005"` rejected, mode/type resync, Presets/non-numeric Save enabled) | `LocaleNumberParserTest`, `ConfigureFilterDialogComposeTest`, `ConfigureFilterDialogTest` | `REQ-TRK-101.2` | Planned |
| `TST-TRK-101.3` | All-`null`, mixed `null`/`0.0`, `NaN`, `Infinity` routes fall back to recorded path; `-20.0 m` route qualifies; `slicePath()` mixed `NaN`/`Infinity` + finite endpoints never emit non-finite | `TrackingElevationProfileResolutionTest` (both packages) | `REQ-TRK-101.3` | Planned |
| `TST-TRK-101.4` | Exhaustive `SensorType.entries` parity; `POWER_TO_WEIGHT == false/null`; `loadInitialState()`, `onSensorTypeChanged()`, `onGraphColorChanged()`, and `saveChanges()` normalize/guard stale `"DYNAMIC_ZONE"` -> `"GLOBAL_DEFAULT"` | `EditSensorFieldViewModelTest`, `TrackingViewModelDynamicZoneSparklineTest`, `EditSensorFieldDialogSparklineTest` | `REQ-TRK-101.4` | Planned |
