# Stage 2 Requirement & Test Specification: ATT-10235 — `ui/map/` Marginal Zone Bar Alignment, Non-Finite/Loop/OOM Chart Math Resilience & `MapDetailLayout` State Safety

**Ticket**: [ATT-10235](https://rainerblind.atlassian.net/browse/ATT-10235) (`3 SP`, `Bug`, `severity-critical`, `tier-a`) | **Epic**: [ATT-235](https://rainerblind.atlassian.net/browse/ATT-235) | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-16_01_Früh` | **Branch**: `feature/ATT-10235` | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-16  
**Living Spec**: `REQ-STB-052` (`docs/requirements/req_process_stability_part3.md`) | **Living Test Spec**: `TST-STB-052` (`docs/tests/tst_process_stability_part2.md`)

---

## 1. Formal Requirement Specification (`REQ-STB-052` [Planned])
* **Attributes**: **Priority**: Critical | **Type**: Functional | **Verification Method**: Unit / Integration / Review | **System Requirement(s)**: Derived (SW-only: `SYSREQ-TRK-008`, `SYSREQ-TRK-009`) | **Localization Parity**: `N/A - 0 UI string changes`
* **Normative Clauses (`Q1`–`Q5` Compliant, 1 `SHALL` per Atomic Sub-REQ)**:
  1. **`REQ-STB-052.1` (`G-15`)**: Portrait and landscape marginal zone bar and label renderings for telemetry graphs SHALL match each distribution entry to its visible zone band strictly by `zoneIndex` rather than positional list offset so filtered lower bands (`dataMin > z1Max`) never shift bars into wrong vertical bands or drop upper zones.
  2. **`REQ-STB-052.2` (`G-16`)**: Elevation smoothing, slope grade calculation, elevation bounds resolution, and adaptive profile height calculation SHALL reject non-finite (`NaN`, `±Infinity`) altitudes, overrides, and parameters, returning sanitized finite altitudes unchanged when `sigma <= 0` or `cutoff <= 0` and preserving finite minimum adaptive height (`>= 70.dp`) on non-finite ranges.
  3. **`REQ-STB-052.3.1` (`G-17a`)**: Nearest-point/source lookups, telemetry data-presence predicates, and cached telemetry/elevation curve geometry builders SHALL handle `NaN` targets, non-monotonic coordinates, and non-finite samples without throwing `IndexOutOfBoundsException` or emitting non-finite coordinates into rendered chart paths.
  4. **`REQ-STB-052.3.2` (`G-17b`)**: Intermediate Y-axis tick generation, X-axis tick generation, elevation altitude gridline generation, and running-dynamics padded axis-bound snapping SHALL enforce finite arithmetic, strictly advancing step increments, and bounded iteration counts so extreme or non-finite values never cause `OutOfMemoryError` or infinite loops.
  5. **`REQ-STB-052.3.3` (`G-17c`)**: Elevation zoom math, viewport fraction-domain mapping, full-screen scrub altitude interpolation, profile domain span calculation, activity carriage segment projection, and telemetry Y-axis value mapping SHALL sanitize non-finite inputs before range clamping so every returned numeric coordinate or span remains finite and within valid bounds.
  6. **`REQ-STB-052.4` (`G-18`)**: `MapDetailLayout` and `TelemetryChartsConfigSheet` SHALL apply asynchronously updated heart-rate and power zone thresholds, resolve `Application` context safely without throwing `ClassCastException`, avoid mutating observable UI state during canvas drawing while preserving frame-aligned offscreen snapshot capture, and reconcile external chart-order updates without permanently latching mismatched pending orders.
* **Chesterton's Fence Audit**: Net-new `REQ-STB-052`; preserves `REQ-UI-251`/`REQ-UI-431` (`Rule 69`/`70` histogram clamping), `REQ-UI-297` (`ATT-5312` 0m heuristic), `REQ-UI-2803` (`O(log N)` scrub parity), `REQ-REV-015` (offscreen header isolation), and `REQ-REV-021` (drag-reorder anti-flicker).
* **Acceptance Criteria (Given-When-Then)**:
  * **AC-1 (`G-15`)**: *Given* HR/Power telemetry with `dataMin > z1Max` (so `Z1` is omitted from `zoneBands`), *When* Portrait marginal bars and Landscape `AlignedMarginalZoneDistribution` render, *Then* `Z2..Z5`/`Z2..Z7` align 1:1 with their matching `band.zoneIndex`, `Z1` is not drawn in `Z2`'s slot, and upper zones remain visible.
  * **AC-2 (`G-16`)**: *Given* `sigma <= 0.0`, `cutoff <= 0.0`, `NaN`, or `±Infinity` altitudes/overrides/ranges, *When* `ElevationSmoothingMath` & `ElevationProfile` bounds/height helpers run, *Then* every output is finite, `sigma <= 0` returns sanitized finite altitudes, and `calculateElevationProfileHeight(NaN) == 70.dp`.
  * **AC-3 (`G-17`)**: *Given* `NaN` targets, non-monotonic coords, `±Infinity` samples, or `1e16`/`Double.MAX_VALUE` spans, *When* lookups, predicates, cache builders, tick/grid/bound loops, and the 6 chart math utilities run, *Then* zero `IOOBE`, zero `OOM`, zero infinite loops, and zero non-finite outputs occur.
  * **AC-4 (`G-18`)**: *Given* async `hrZoneThresholds`/`powerZoneThresholds`, a non-`Application` `ContextWrapper`, `showHeader = false` snapshot capture, or a mismatched/no-op external chart-order update, *When* composed/drawn, *Then* new thresholds apply immediately, photo load degrades to `emptyList()`, offscreen capture completes with zero draw-pass state writes, and external chart orders reconcile cleanly.

---

## 2. Test Specification (`TST-STB-052` [Planned])
| Case ID | Target Test Suites & `@Tst` Tag | Scope | Verification Scenarios & Assertions |
| :--- | :--- | :--- | :--- |
| `TST-STB-052.1` | `TelemetryZoneMathTest`, `TelemetryMetricGraphZoneColorUiTest` (`@Tst("TST-STB-052.1")`) | JVM + Robolectric Compose + `Rule 8.5` PNG | Lookup by `zoneIndex` on filtered HR/Power/DFA-a1 bands (`dataMin > z1Max`); behavioral Portrait + Landscape `AlignedMarginalZoneDistribution` pixel/band alignment & PNG visual audit. |
| `TST-STB-052.2` | `ElevationSmoothingMathTest`, `ElevationProfileBoundsTest` (`@Tst("TST-STB-052.2")`) | JVM Unit | `sigma <= 0`/`cutoff <= 0`/`NaN`/`±Infinity` smoothing & `calculateGrade`; `calculateElevationBounds` non-finite altitudes/overrides (empty & populated); `calculateElevationProfileHeight(NaN) == 70.dp`. |
| `TST-STB-052.3` | `TelemetryMetricUtilsTest`, `TelemetryChartGesturesAndCacheTest`, `TelemetryZoneMathTest`, `TelemetryChartCanvasHelpersTest`, `ElevationProfileBoundsTest`, `RunningDynamicsTelemetryChartsTest`, `ElevationProfileZoomMathTest`, `MapDetailLayoutCrossDomainPanTest`, `FullScreenWorkoutScrubberModelsTest`, `ProfileDomainMathTest`, `ActivityCarriageSyncBarUiTest` (`@Tst("TST-STB-052.3")`) | JVM Unit | `NaN`/non-monotonic `findNearestPoint`/`findNearestSourceValue`; `.isFinite()` predicates & cache paths; bounded ticks/gridlines/ULP-safe `snapPaddedBounds` on `1e16`/`Double.MAX_VALUE`; finite clamping across all 6 math utilities. |
| `TST-STB-052.4` | `MapDetailLayoutOffscreenHeaderUiTest`, `TelemetryChartOrderAndSheetTest`, `ArchitectureConformanceContractTest` (`@Tst("TST-STB-052.4")`) | Robolectric Compose + Contract | Async `hrZoneThresholds`/`powerZoneThresholds` update; non-`Application` `ContextWrapper` photo safety; offscreen header capture without draw-pass state mutation; `TelemetryChartsConfigSheet` mismatch/no-op external reconciliation + drag anti-flicker; LoC ceilings. |

---

## 3. Bidirectional Traceability Matrix
| Test Case | Requirement(s) | System Req(s) | Localization | Status |
| :--- | :--- | :--- | :--- | :--- |
| `TST-STB-052.1` | `REQ-STB-052.1`, `REQ-UI-251`, `REQ-UI-431` | `SYSREQ-TRK-009` | `N/A - 0 strings` | `[Planned]` |
| `TST-STB-052.2` | `REQ-STB-052.2`, `REQ-UI-297` | `SYSREQ-TRK-008` | `N/A - 0 strings` | `[Planned]` |
| `TST-STB-052.3` | `REQ-STB-052.3.1`, `.3.2`, `.3.3`, `REQ-UI-2803` | `SYSREQ-TRK-008`, `SYSREQ-TRK-009` | `N/A - 0 strings` | `[Planned]` |
| `TST-STB-052.4` | `REQ-STB-052.4`, `REQ-REV-015`, `REQ-REV-021` | `SYSREQ-TRK-009` | `N/A - 0 strings` | `[Planned]` |
