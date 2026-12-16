# Stage 1 Analysis: ATT-10235 — `ui/map/` Telemetry Zone Bar Alignment, `NaN`/Infinite-Loop/OOM Math Hardening & `MapDetailLayout` State Safety

**Ticket**: [ATT-10235](https://rainerblind.atlassian.net/browse/ATT-10235) (`3 SP`, `Bug`, `severity-critical`, `tier-a`) | **Epic**: [ATT-235](https://rainerblind.atlassian.net/browse/ATT-235) | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-16_01_Früh` | **Branch**: `feature/ATT-10235` | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-16

---

## 1. Problem Statement & Motivation
KW50 Dual-Vendor Code Review of `ui/map/` (`ATT-10183`, `docs/engineering/code_reviews/2026-12-07_dual_vendor_code_review_ui_map.md`, base `dd3c4539`) identified 4 critical/major defect clusters (`G-15`–`G-18`) across 15 chart/map files:
1. **`G-15` [Critical]**: Marginal zone bars and landscape `Z1..Z5` labels in `TelemetryMetricGraph` shift into wrong vertical bands and drop upper zones (`Z4`/`Z5`) whenever `dataMin > z1Max`.
2. **`G-16` [Critical]**: `ElevationSmoothingMath` turns all altitudes to `NaN` when `sigma <= 0.0` and fails to reject `±Infinity`; `ElevationProfile.calculateElevationBounds` and `calculateElevationProfileHeight` let `NaN`/`±Infinity` bypass clamps.
3. **`G-17` [Critical]**: Chart lookup/math/tick helpers risk `IndexOutOfBoundsException`, Skia `Path` `NaN` poisoning, `OutOfMemoryError`, and IEEE-754 precision infinite loops on extreme or non-finite telemetry inputs.
4. **`G-18` [Major]**: `MapDetailLayout` ignores async-loaded historical zone thresholds (`remember` key omission), performs an unsafe `as Application` cast, mutates `MutableState` inside `drawWithContent`, and `TelemetryChartsConfigSheet` permanently latches `pendingOrder` on external order mismatch.

---

## 2. Forensic Root Cause Analysis & Independent Peer Review (`ATT-3534`)
Live verification against `sprint/2026-12-16_01_Früh` confirmed all 4 clusters and identified shifted line numbers plus additional edge hazards:

| Cluster | Live File & Verified Lines | Confirmed Root Cause & Independent Peer-Review Findings |
| :--- | :--- | :--- |
| **`G-15`** | `TelemetryMetricGraph.kt:810-811` (Portrait, was `:756`), `:1594-1595` (Landscape, was `:1510`) | `calculateHeartRateZoneBands`/`calculatePowerZoneBands` drop out-of-range bands via `mapNotNull`. Positional `zoneBands.getOrNull(entry.zoneIndex - 1)` shifts every bar/label upward and drops upper zones when `dataMin > z1Max`. Audited all repo `zoneIndex - 1` sites: no other chart shares this bug. |
| **`G-16`** | `ElevationSmoothingMath.kt:60,62,81,117,171-184`; `ElevationProfile.kt:134-139,164-185,208-216` | `sigma <= 0.0` yields `invTwoSigmaSq = Infinity` -> `0.0 * Infinity = NaN` across all points; `!isNaN()` admits `±Infinity`; `n==1` & `calculateGrade` omit `.isFinite()`. `calculateElevationBounds` omits `.isFinite()` on altitudes/overrides (where `NaN < x` is `false`, bypassing clamp); `NaN.coerceIn(0.0, 1000.0)` returns `NaN -> 0.dp` in `calculateElevationProfileHeight`. |
| **`G-17`** | `TelemetryMetricUtils.kt:56-94,99-137,150,207,215-234`; `TelemetryChartCacheHelpers.kt:268-278,447-526,604-667`; `TelemetryZoneMath.kt:82,118,402-418,714-747`; `TelemetryChartCanvasHelpers.kt:186-205,240-282`; `ElevationProfile.kt:830-850`; `RunningDynamicsChartMath.kt:602-625` (was `:326`); `ElevationProfileZoomMath.kt:29-96`; `MapDetailViewportMath.kt:36-57`; `FullScreenWorkoutScrubberModels.kt:193-216` (was `:147`); `ProfileDomainMath.kt:41,96`; `ActivityCarriageSyncBar.kt:101-183` | `findNearestPoint`/`nearestIndexByCoord` throw `IOOBE` on `NaN` target or non-monotonic data (`insertionPoint == 0 \|\| size`). `hasSpeedData`/`hasWPrimeBalData`/`hasHrv*Data` & `TelemetryChartCacheHelpers` (main curve, fresh HR, overlays, elevation runs) omit `.isFinite()`, poisoning Skia `Path`s. Unbounded `while` loops in `calculateNiceIntermediateTicks` (allocates before size check -> OOM), `computeXAxisTickValues`/`drawXAxisTicks`, `ElevationProfile` `Float` `altStep` loop (`currentA + altStep == currentA`), and `RunningDynamicsChartMath.snapPaddedBounds` (IEEE-754 ULP stall) can hang/OOM. `NaN` bypasses `coerceIn`/`coerceAtLeast` across all 6 math utilities (`resolveCursorDomainPosition` also omits `.isFinite()`). |
| **`G-18`** | `MapDetailLayout.kt:616-622,1157-1164,1390`; `TelemetryChartsConfigSheet.kt:205-223` (was `:207-217`) | `remember(bSportType, context)` / `remember(context)` omit `hrZoneThresholds`/`powerZoneThresholds`, discarding async historical thresholds. `:1390` casts `context.applicationContext as Application` unsafely. `:1161-1163` writes `MutableState` (`isHeaderLayerRecorded`) inside `drawWithContent` (violating `§1.10`). `SyncExternalChartOrder` holds `pendingOrder` indefinitely when external order differs or callback is a no-op; must preserve `ATT-9715` anti-flicker for normal async DataStore writes while clearing immediately on new external orders or bounded timeout. |

---

## 3. Scope Boundaries & Complexity Assessment (`REQ-PRO-029`, `Rule 8.3`)
* **Sizing & Tier Confirmation**: `3 SP` (Fibonacci `<= 5 SP`, no split needed), `Bug`, `tier-a` (`severity-critical` crash/hang/OOM & rendering accuracy across `ui/map/`).
* **In-Scope**: Strictly remediate `G-15`, `G-16`, `G-17`, and `G-18` across the 15 cited files with unit + behavioral Compose UI tests and `Rule 8.5` visual verification of marginal zone bar alignment.
* **Out-of-Scope**: `G-19`–`G-21` (`ATT-10236` perf/callbacks), `G-22`–`G-25` (`ATT-10237` design/i18n/touch targets), `G-26`–`G-27` (`ATT-10238` Detekt/reflection tests). Zero UI string/resource edits (`0` `strings*.xml` changes).

---

## 4. Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`, §5.14)
* **Target**: Net-new `REQ-STB-052` (`.1`–`.4`) / `TST-STB-052` in `docs/requirements/req_process_stability_part3.md` & `docs/tests/tst_process_stability_part2.md` (consistent with `REQ-STB-038`–`051`; zero overlap with `ATT-10447` on `req_ui_design_system_part1..6.md`).
* **Preserved Existing Fences**: `REQ-UI-251`/`REQ-UI-431` (Portrait/Landscape marginal zone bars & `Rule 69`/`70` histogram clamping), `REQ-UI-297` (Loess Gaussian smoothing & `ATT-5312` sea-level/inland 0m heuristic), `REQ-UI-2803` (cached `Path` geometry & `O(log N)` scrub parity), `REQ-REV-015` (`ATT-9168` frame-synchronized offscreen snapshot header capture), and `REQ-REV-021` (`ATT-9715` drag-reorder anti-flicker persistence).

---

## 5. Change-Request Impact Analysis (`REQ-PRO-064` / ASPICE SUP.10)
* **Affected Requirements**: Adds `REQ-STB-052` (`.1`–`.4`) & `TST-STB-052` (`[Planned]`). **SYS.2/SYS.3 Impact (`REQ-PRO-131.4`)**: Derived (SW-only) — zero new sensors, RF protocols, HALs, permissions, FGS, or external APIs (`SYSREQ-TRK-008`, `SYSREQ-TRK-009`).
* **Affected Architecture Elements**: 15 files in `ui/map/`. Critical LoC headroom: `TelemetryMetricGraph.kt` (`1,882 / 1,965` monolith cap), `MapDetailLayout.kt` (`1,433 / 1,500`), `ElevationProfile.kt` (`1,389 / 1,500`); remaining 12 files `76–763 / 1,500` LoC. Zero `docs/architecture/detailed_design/` core service/DB files affected.
* **Verification Impact & Test Surface**: Targeted JVM + Robolectric Compose tests across `TelemetryMetricGraph*`, `ElevationSmoothingMathTest`, `ElevationProfileBoundsTest`, `ElevationProfileZoomMathTest`, `TelemetryMetricUtilsTest`, `TelemetryZoneMathTest`, `TelemetryChartCanvasHelpersTest`, `TelemetryChartGesturesAndCacheTest`, `RunningDynamicsTelemetryChartsTest`, `FullScreenWorkoutScrubberModelsTest`, `ProfileDomainMathTest`, `ActivityCarriageSyncBarUiTest`, `MapDetailLayoutOffscreenHeaderUiTest`, `TelemetryChartOrderAndSheetTest`, plus new regression/behavioral tests and `Rule 8.5` PNG visual audit of `TelemetryMetricGraph` marginal zone bars (`dataMin > z1Max`).
* **Risk Assessment & Invariants**: **HIGH (`tier-a`)** — touches shared aftermath telemetry rendering & math hot paths. Strict Code Lock (`Rule 4.1`) enforced until Gate 3 `PASS`; `0` public API removals; `0` string edits; strict LoC ceilings enforced via `ArchitectureConformanceContractTest`.

---

## 6. Architectural Strategy & High-Level Solution
1. **`G-15`**: Match marginal bars/labels by `zoneBands.firstOrNull { it.zoneIndex == entry.zoneIndex }` via a shared helper in `TelemetryZoneMath.kt` (keeping `TelemetryMetricGraph.kt` net LoC neutral).
2. **`G-16`**: Guard `ElevationSmoothingMath` against non-finite inputs and `sigma <= 0` / `cutoff <= 0` (identity passthrough of sanitized finite altitudes); filter non-finite altitudes/overrides and guard `NaN` `coerceIn` in `ElevationProfile.kt`.
3. **`G-17`**: Harden binary searches (`NaN`/non-monotonic bounds), add `.isFinite()` predicates across `TelemetryMetricUtils` & `TelemetryChartCacheHelpers`, cap/scale tick loops against OOM/ULP stalls (`TelemetryZoneMath`, `TelemetryChartCanvasHelpers`, `ElevationProfile`, `RunningDynamicsChartMath`), and guard `NaN` inputs before `coerceIn`/`coerceAtLeast` across all 6 math utilities.
4. **`G-18`**: Add `hrZoneThresholds`/`powerZoneThresholds` to `MapDetailLayout` `remember` keys, replace `as Application` with safe `as? Application`, replace `drawWithContent` `MutableState` mutation with non-snapshot `AtomicBoolean` + conflated `Channel<Unit>` signal, and bound `TelemetryChartsConfigSheet` `pendingOrder` reconciliation to external-change detection + short grace timeout.
