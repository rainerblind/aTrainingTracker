# Stage 1: Problem Domain & Root Cause Analysis - ATT-10148: Live Cockpit Input & Telemetry Bugs

**Ticket**: `ATT-10148` (`3 SP`, `Bug`, `tier-a`, `severity-critical`) | **Parent Epic**: `ATT-5908` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-06_02_Spät` | **Branch**: `feature/ATT-10148` (base `1bf4e7ce`, post-`ATT-10151`) | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-06

---

## 1. Problem Domain, Root Cause Analysis & Codebase Audit
Forensic audit of `ATT-10091` Finding `G-03` on live `sprint/2026-12-06_02_Spät` (`1bf4e7ce`) confirms all four live cockpit defects with exact line numbers:
1. **1-Hz Live Altitude Calibration Input Wipe (`SensorSourceDialog.kt:145-151`)**:
   * `SensorStatus.kt:238-248` passes 1-Hz live `currentAltitude` (`BANALServiceRepository.currentAltitude`) and `matchedLocation` (`TrackingTabsViewModel.kt:223-308`, recomputed at 1 Hz from `currentLocation`, including `isCalibrated` flips and geofence-edge flicker).
   * `var altitudeInput by remember(currentAltitude, matchedLocation)` destroys and re-initializes the Compose `MutableState` on every 1-Hz barometer/GPS tick, erasing what the athlete is typing. Additionally, `:201` uses `KeyboardType.Number` instead of `KeyboardType.Decimal` (unlike `EditKnownLocationDialog.kt:198, :422`), hiding the locale decimal key on European IMEs.
2. **European Decimal-Comma Rejection & `ConfigureFilterDialog` Input UX Bugs (`SensorSourceDialog.kt:236, :251`; `ConfigureFilterDialog.kt:226-229, :244-255`)**:
   * `SensorSourceDialog.kt:236, :251` and `ConfigureFilterDialog.kt:251` call raw `.toDoubleOrNull()`, rejecting comma decimals (`"512,5"`, `"0,8"`) across 7 of 9 supported locales (`de`, `es`, `fr`, `it`, `nl`, `pl`, `pt`), accepting non-finite strings (`"NaN"`, `"Infinity"`, `"1e309"`) or Java suffixes (`"0.8d"`, `"0.8f"`), and omitting `isFinite()`. No shared decimal parser currently exists in `com.atrainingtracker.trainingtracker.util`.
   * `ConfigureFilterDialog.kt:226-229` binds `MOVING_AVERAGE_TIME` / `MOVING_AVERAGE_NUMBER` directly to `uiState.filterConstant.toInt().toString()` with `toIntOrNull() ?: 1`, so backspacing `"3"` to `""` immediately writes `1.0` (`"1"`), causing typing `"10"` to produce `"110"`.
   * `ConfigureFilterDialog.kt:244-255` keys `EXPONENTIAL_SMOOTHING` via `remember(uiState.filterConstant)`, so typing `"0,25"` commits `0.2` after `"0,2"`, immediately overwriting the text state with `"0.2"` (clobbering `,` and snapping cursor mid-edit). `AppDialogActions.SaveCancel` (`:123-127`) also leaves Save enabled when the active custom text field is empty/invalid.
3. **Null-Altitude Route Suppresses Recorded-Path Fallback (`TrackingElevationProfileResolver.kt:35-38`)**:
   * `PathPoint.altitude` is `Double?`. In Kotlin, `null != 0.0` and `Double.NaN != 0.0` both evaluate to **`true`**, so `activeNavigatedRoute.path.any { it.altitude != 0.0 }` falsely selects 2D GPX routes with all-`null` (or non-finite) altitudes and blocks fallback to `recordedPathPoints`. (`GpxRouteImporter.kt:110, :204` already guards `altitude != null && altitude != 0.0`; `TrackingElevationProfileResolver.kt:37` is the sole remaining unguarded site.)
4. **Dynamic Zone Capability Mismatch for `POWER_TO_WEIGHT` (`EditSensorFieldViewModel.kt:188` vs. `TrackingSparklineResolver.kt:122`)**:
   * `EditDialogUiState.isDynamicZoneSupported` (`EditSensorFieldViewModel.kt:175-192`) lists `SensorType.POWER_TO_WEIGHT` at `:188`, exposing the `"DYNAMIC_ZONE"` chip in `EditSensorFieldDialog.kt:419`. However, `TrackingSparklineResolver.kt:122` explicitly returns `null` for `POWER_TO_WEIGHT` (per `REQ-TRK-082.2`: W/kg must never receive raw Watt `PWR_BIKE` cutoffs), and `SensorSparklineView.kt:697-751` (`resolvePreviewSparklineZoneThresholds`) already returns `null`. Selecting `"DYNAMIC_ZONE"` for `POWER_TO_WEIGHT` is therefore a dead/broken UI option; furthermore, `onSensorTypeChanged()` (`:459-480`) does not clear `"DYNAMIC_ZONE"` if switching from `POWER` to an unsupported type.

---

## 2. Independent Peer Review & Verification (4-Augen-Prinzip — Rules 69 & 70)
1. **Verified Exact Post-`ATT-10151` Lines & Sibling Audit**: All 5 files verified at `1bf4e7ce` (line shifts from `ATT-10151` checked: `SensorSourceDialog.kt` 615 LoC, `ConfigureFilterDialog.kt` 402 LoC, `TrackingElevationProfileResolver.kt` 173 LoC, `EditSensorFieldViewModel.kt` 921 LoC, `TrackingSparklineResolver.kt` 256 LoC).
2. **Additional Blind Spots Identified Beyond Ticket Prompt**:
   * `SensorSourceDialog.kt:201` used `KeyboardType.Number` instead of `KeyboardType.Decimal`, blocking comma/dot entry on European soft keyboards.
   * `matchedLocation` in `TrackingTabsViewModel.kt:226-302` also emits on 1-Hz GPS updates (geofence edge jitter / `isCalibrated` flips); dirty-flag protection MUST guard against both `currentAltitude` AND `matchedLocation` churn once edited, while still allowing first-fix seeding when opened empty (`""`) and new `(locationId, referenceAltitude)` seeding while clean (`!isDirty`).
   * `ConfigureFilterDialog.kt:123-127` needs `saveEnabled` wired to active custom input validity so users cannot click Save on an empty/out-of-range field.
   * `TrackingElevationProfileResolver.slicePath()` (`:123-127, :155-159`) should also guard `isFinite()` on interpolated altitudes.
   * `EditSensorFieldViewModel.onSensorTypeChanged()` (`:459-480`) should normalize `graphColor = "GLOBAL_DEFAULT"` when switching from a dynamic-zone metric (`"DYNAMIC_ZONE"`) to an unsupported metric like `POWER_TO_WEIGHT`.
   * Zero snapshot state writes during composition (`coding_standards.md §1.10`): all text-field resyncs MUST live in `LaunchedEffect` / `onValueChange`.
3. **DRY Utility Extraction (`coding_standards.md §1.1`)**: Extract `LocaleNumberParser.parseFiniteDoubleOrNull(String): Double?` into `com.atrainingtracker.trainingtracker.util` with strict finite decimal regex (`^[+-]?(?:\d+(?:[.,]\d*)?|[.,]\d+)$`) rejecting `NaN`, `Infinity`, `1e309`, `0.8d`/`0.8f`, and multi-separator garbage while accepting both `.` and `,`.

---

## 3. Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Existing `[Verified]` contracts `REQ-TRK-047.1` (`req_tracking_cockpit_part1.md:2685`), `REQ-UI-167` (`req_ui_design_system_part1.md:2203`), `REQ-UI-355` (`req_ui_design_system_part3.md:3275`), and `REQ-TRK-082.2` (`req_tracking_cockpit_part2.md:2414-2417`) remain unchanged (`Rule 8.3` Bug taxonomy); net-new regression contract `REQ-TRK-101` codifies the four cockpit input & telemetry safety invariants.
2. **Historical Origin & Commit Trace**: `ATT-4845`/`ATT-5072` (`SensorSourceDialog` altitude calibration), `ATT-1276` (`ConfigureFilterDialog` presets/custom), `ATT-3199`/`ATT-3317` (`TrackingElevationProfileResolver`), `ATT-7761`/`ATT-9726` (`TrackingSparklineResolver` + `EditSensorFieldViewModel` dynamic zones).
3. **Root Reason for Existing Formulation**: `REQ-TRK-082.2` explicitly excluded `POWER_TO_WEIGHT` from `PWR_BIKE` Watt cutoffs (`TrackingViewModelDynamicZoneSparklineTest.kt:148-154`); `EditSensorFieldViewModel.kt:188` inadvertently retained it when the list was duplicated across two files.
4. **Preservation of Core Invariants**: Metric/imperial conversion (`BANALService.METER_PER_FOOT`), `KnownLocations.db` save/update semantics, filter preset round-tripping, `15%` rolling-window elevation centering, `HR`/`POWER` (Watt)/`HRV_DFA_A1`/`W_PRIME_BAL` dynamic zones, SQLite schemas, and 9-language strings remain 100% intact.

---

## 4. Scope Bounding & Complexity Assessment (`ATT-1250`, `REQ-PRO-029`)
* **In Scope (`3 SP`, `tier-a`, no split required)**: (1) Dirty-flag / open-keyed altitude input & `KeyboardType.Decimal` in `SensorSourceDialog.kt`; (2) `LocaleNumberParser` + backspace-safe / cursor-stable custom inputs & Save gating in `ConfigureFilterDialog.kt`; (3) `altitude != null && altitude.isFinite() && altitude != 0.0` guard in `TrackingElevationProfileResolver.kt`; (4) single shared `TrackingSparklineResolver.isDynamicZoneSupported(SensorType?)` predicate wired into `EditSensorFieldViewModel.kt`, `TrackingSparklineResolver.kt`, and `SensorSparklineView.kt`; (5) comprehensive JVM unit & Robolectric Compose behavioral tests (`Rule 8.5` / `REQ-PRO-132`).
* **Out of Scope**: `ATT-10149` (ViewModel leaks/concurrency), `ATT-10150` (1-Hz recomposition churn), `ATT-10152` (`TrackingViewsRepository` encapsulation), unrelated dialogs outside `ui/tracking/`, and new localized strings (zero string changes needed).

---

## Change-Request Impact Analysis
* **Affected Requirements**: Preserves `REQ-TRK-047`, `REQ-TRK-082`, `REQ-UI-167`, `REQ-UI-355`; adds net-new regression requirement `REQ-TRK-101` (`.1`–`.4`) & `TST-TRK-101` (`.1`–`.4`) in `req_tracking_cockpit_part3.md` / `tst_tracking_cockpit_part2.md`. **SYS.2/SYS.3 Impact (`REQ-PRO-131.4`)**: Zero external sensor/RF/HAL/FGS/cloud API changes; links `REQ-TRK-101` under `SYSREQ-TRK-006` and `SYSREQ-TRK-008` in `sysreq_live_tracking.md` and `system_software_traceability.md`.
* **Affected Architecture Elements**: New `util/LocaleNumberParser.kt` (`<= 60` LoC); targeted fixes in `SensorSourceDialog.kt`, `ConfigureFilterDialog.kt`, `TrackingElevationProfileResolver.kt`, `EditSensorFieldViewModel.kt`, `TrackingSparklineResolver.kt`, and `SensorSparklineView.kt` (all well under 1,500 LoC; zero DB/service/manifest/string changes).
* **Verification Impact & Test Surface**: Add unit tests for `LocaleNumberParser`, `TrackingElevationProfileResolver` (all-`null`/NaN/Infinity route fallback), `TrackingSparklineResolver.isDynamicZoneSupported` & `EditSensorFieldViewModel` parity across all `SensorType.entries`, plus Robolectric `createComposeRule()` behavioral tests for `SensorSourceDialog` (1-Hz altitude jitter survival, comma decimal calibration, non-finite rejection) and `ConfigureFilterDialog` (backspace-to-empty -> `"10"`, comma-decimal exponential smoothing `"0,25"` without cursor/comma reset, invalid Save disablement).
* **Risk Assessment & Invariants**: **HIGH (`tier-a`, `severity-critical`)** — directly governs live outdoor barometric calibration, telemetry smoothing, route elevation display, and sparkline zone correctness during active workouts. Mitigated by pure helpers, zero composition-body state writes (`§1.10`), behavioral Compose tests, emulator verification, and mandatory Gate 3 plan audit prior to coding.
