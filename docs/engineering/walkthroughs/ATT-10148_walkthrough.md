# Stage 5: Verification Walkthrough - ATT-10148: Live Cockpit Input & Telemetry Bugs

**Ticket**: `ATT-10148` (`3 SP`, `Bug`, `tier-a`, `severity-critical`) | **Parent Epic**: `ATT-5908` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-06_02_Spät` | **Branch**: `feature/ATT-10148` | **Gate 3**: `ATT-10187` (`PASS`)  
**Requirements**: `REQ-TRK-101` (`REQ-TRK-101.1`–`.4`) `[Verified]` | **Test Specs**: `TST-TRK-101` (`TST-TRK-101.1`–`.4`) `[Verified]`  
**Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-10148/`](../test_evidence/tickets/ATT-10148/) | **Date**: 2026-12-06

---

## 1. Implementation Summary & LoC Budget Compliance
All 7 production files satisfy Gate 3 (`ATT-10187`) LoC ceilings with `0` Detekt findings and `0` production compiler warnings (`Localization Parity: N/A - 0 string changes`; zero DB/DataStore migrations):

| File (`app/src/main/java/com/atrainingtracker/trainingtracker/...`) | LoC / Cap | Summary |
| :--- | :---: | :--- |
| `util/LocaleNumberParser.kt` | `45 / 60` | Pure finite decimal parser (`^[+-]?(?:[0-9]+(?:[.,][0-9]*)?|[.,][0-9]+)$`, `.`/`,`, `isFinite()`) |
| `ui/tracking/controltracking/SensorSourceDialog.kt` | `648 / 655` | Open-keyed `altitudeInput` + `isAltitudeDirty`, clean seeding (no `NonNull -> null` overwrite), `KeyboardType.Decimal`, shared finite `parsedAltitudeMeters` |
| `ui/tracking/editsensorfield/ConfigureFilterDialog.kt` | `468 / 470` | Unkeyed `maTextValue`/`expTextValue`, `0.01..1.0` alpha alignment, split mode/type resync vs. pure `filterConstant` self-emit suppression, backspace-to-empty, `isError` + `saveEnabled` |
| `ui/tracking/tracking/TrackingElevationProfileResolver.kt` | `182 / 190` | `hasValidRouteElevation()` (`alt != null && alt.isFinite() && alt != 0.0`) + pre-sanitized `interpolateAltitude()` in `slicePath()` |
| `ui/tracking/editsensorfield/EditSensorFieldViewModel.kt` | `917 / 930` | Delegated `isDynamicZoneSupported`; normalized `"DYNAMIC_ZONE"` -> `"GLOBAL_DEFAULT"` across `loadInitialState()`, `onSensorTypeChanged()`, `onGraphColorChanged()`, `saveChanges()` |
| `ui/tracking/tracking/TrackingSparklineResolver.kt` | `279 / 285` | Authoritative `isDynamicZoneSupported(SensorType?)` excluding `POWER_TO_WEIGHT` |
| `ui/tracking/SensorSparklineView.kt` | `753 / 755` | Guarded `resolvePreviewSparklineZoneThresholds()` with `TrackingSparklineResolver.isDynamicZoneSupported` |

---

## 2. Verification Results (Tier 1 Targeted Scope)
* **Automated JVM + Robolectric Compose Unit/Contract Tests**: **`168 / 168 PASS` (`0` failures, `0` errors, `0` skipped)** across `18` targeted suites (`LocaleNumberParserTest` 2, `ConfigureFilterDialogComposeTest` 4, `ConfigureFilterDialogTest` 8, `SensorSourceDialogContractTest` 20, `SensorSourceDialogAltitudeCalibrationTest` 4, `SensorSourceDialogPriorityTest` 8, `EditSensorFieldViewModelTest` 30, `EditSensorFieldDialogSparklineTest` 8, `EditSensorFieldDialogOrderTest` 4, `EditSensorFieldDialogScreenshotTest` 2, `EditSensorFieldZoneDisplayTest` 6, `TrackingElevationProfileResolutionTest` 10 + 10, `TrackingViewModelDynamicZoneSparklineTest` 8, `SensorSparklineViewTest` 15, `TrackingDesignGuidelineComplianceUiTest` 11, `ArchitectureConformanceContractTest` 14, `SystemLiveTrackingRequirementsContractTest` 4) including `16` `@Tst("TST-TRK-101.*")` methods.
* **Static Analysis & Build**: `:app:detekt` **PASS (`0` findings)**; `:app:assembleDebug` **PASS**; `verify_requirement_governance.py` **PASS (`0` errors, 100% REQ-TST & SYSREQ parity)**; `LocaleNumberParser.kt` grounded in `docs/system/sysreq_live_tracking.md` (`v1.2.45`) and `docs/system/system_software_traceability.md` (`v1.2.42`).
* **Live `emulator-5554` Verification (`Rule 7.6`, `Rule 9.3`)**: Deployed `app-debug.apk` under `/tmp/att_emulator.lock` (`wait=0.000s`), launched `com.atrainingtracker.debug/MainActivityWithNavigation` (`APP_PID=21252`, `CRASHES=NONE`), resolved exact `altitude` icon bounds (`[357, 196]`) via `uiautomator dump`, tapped live, and verified `SensorSourceDialog` rendered `Calibrate Altitude` (`Matched Known Location: Marienplatz, München`, `526 m`, `Calibrate` enabled) with `0` crashes.

---

## 3. Visual Self-Inspection Checklist (`Rule 8.5` — Inspected via `read_file`)
* [`ATT-10148_altitude_calibration_de.png`](img/ATT-10148_altitude_calibration_de.png) (`15 KB`, `de-rDE-w360dp`, Robolectric Compose): `Höhe kalibrieren`, `Referenzhöhe: 512,5 m`, `Als Lieblingsort speichern`, enabled `Kalibrieren` CTA, clean divider to `Quelle: ATT Fused` — zero wrapping/clipping/color artifacts.
* [`ATT-10148_configure_filter_de.png`](img/ATT-10148_configure_filter_de.png) (`33 KB`, `de-rDE-w360dp`, Robolectric Compose): `Glättung anpassen`, `Schnellauswahl` / `✓ Manuell / Experte`, `Exponentielle Glättung`, `Wert: 0,25`, updated live summary `Exponentielle Glättung (α=0,25)`, `Abbrechen` / enabled `Speichern` — zero overflow/orphan breaks.
* [`ATT-10148_emulator_live.png`](img/ATT-10148_emulator_live.png) (`155 KB`, `emulator-5554` Pixel 8 API 35): Live `SensorSourceDialog` (`altitude`, `Marienplatz, München`, `526 m`, `Calibrate` + `Google Location (Fused)` + `Not Connected` + `OK`) — clean M3 geometry, typography, and contrast.

---

## 4. Acceptance Criteria Traceability
| Requirement / AC | Status | Verification Evidence |
| :--- | :---: | :--- |
| `REQ-TRK-101.1` (1-Hz altitude input resilience & clean seeding) | **Verified** | `SensorSourceDialogContractTest` (4 `@Tst("TST-TRK-101.1")` Compose tests) + `ATT-10148_altitude_calibration_de.png` + `ATT-10148_emulator_live.png` |
| `REQ-TRK-101.2` (Locale decimal parser & `ConfigureFilterDialog` UX) | **Verified** | `LocaleNumberParserTest` (2 tests) + `ConfigureFilterDialogComposeTest` (4 Compose tests) + `ATT-10148_configure_filter_de.png` |
| `REQ-TRK-101.3` (Null/non-finite route fallback & `slicePath()` safety) | **Verified** | `TrackingElevationProfileResolutionTest` (3 `@Tst("TST-TRK-101.3")` tests + 17 existing tests) |
| `REQ-TRK-101.4` (`POWER_TO_WEIGHT` predicate parity & stale token normalization) | **Verified** | `EditSensorFieldViewModelTest` + `TrackingViewModelDynamicZoneSparklineTest` (3 `@Tst("TST-TRK-101.4")` tests across all `SensorType.entries`) |
