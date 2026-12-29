# Stage 3 Implementation Plan: ATT-10235 — `ui/map/` Marginal Zone Bar Alignment, Non-Finite/Loop/OOM Chart Math Resilience & `MapDetailLayout` State Safety

**Ticket**: [ATT-10235](https://rainerblind.atlassian.net/browse/ATT-10235) | **Parent Epic**: [ATT-235](https://rainerblind.atlassian.net/browse/ATT-235) | **Risk Tier**: `tier-a` (`3 SP`) | **Target Release**: `V5.0.0`  
**Requirements**: `REQ-STB-052` (`.1`, `.2`, `.3.1`–`.3.3`, `.4`) | **Tests**: `TST-STB-052` (`.1`–`.4`) | **Code Lock**: Active (`0` edits in `app/src/`)  
**Active Sprint**: `2026-12-16_01_Früh` | **Branch**: `feature/ATT-10235` | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-16

---

## 1. SWE.2 Architectural Design & Guard Specifications
* **Living Architecture / Detailed Design (`REQ-PRO-114`)**: Scoped strictly to `ui/map/` rendering, pure math, and Compose state helpers; zero changes to core services/DBs (`docs/architecture/detailed_design/*.md` and `docs/architecture.md` unaffected).
* **Cluster `G-15` (`REQ-STB-052.1`)**: Add `internal fun findZoneBandForEntry(zoneBands: List<TelemetryZoneBand>, zoneIndex: Int): TelemetryZoneBand? = zoneBands.firstOrNull { it.zoneIndex == zoneIndex }` in `TelemetryZoneMath.kt`; replace `zoneBands.getOrNull(entry.zoneIndex - 1)` at `TelemetryMetricGraph.kt:811` (Portrait) and `:1595` (Landscape `AlignedMarginalZoneDistribution`).
* **Cluster `G-16` (`REQ-STB-052.2`)**:
  * `ElevationSmoothingMath.kt`: Sanitize `n == 1` (`:60`) via `.takeIf { it.isFinite() } ?: 0.0`; switch `!isNaN()` to `.isFinite()` (`:62, :81`); guard `dSpan.isFinite() && dSpan > 1e-6` and finite `distances[i]`; return sanitized `altitudes` directly when `!sigma.isFinite() || sigma <= 0.0 || !cutoff.isFinite() || cutoff <= 0.0` (eliminating `invTwoSigmaSq = Infinity -> 0*Inf = NaN`); fall back to `altitudes[i]` if regression yields non-finite; guard `calculateGrade` (`:171-184`) for finite inputs/output.
  * `ElevationProfile.kt`: Filter `it.altitude != null && it.altitude.isFinite()` (`:134`); sanitize `minAltitudeOverride`/`maxAltitudeOverride`/`minSpanMeters`/`outlierToleranceMeters` via `.isFinite()` (guaranteeing `fallbackMax >= fallbackMin` when stream is empty); guard `calculateElevationProfileHeight` (`:208-216`) with `if (range.isFinite()) range.coerceIn(0.0, threshold) else 0.0` (so `NaN -> 70.dp`).
* **Cluster `G-17` (`REQ-STB-052.3.1`–`.3.3`)**:
  * `TelemetryMetricUtils.kt`: In `findNearestPoint` (`:56-94`) & `findNearestSourceValue`/`nearestIndexByCoord` (`:99-137`), return `null` on `targetValue.isNaN()` (clamp `-Inf -> first`, `+Inf -> last`), guard non-monotonic `insertionPoint <= 0` / `>= size`, and coerce `low`/`high` inside `[0, size - 1]`. Add `.isFinite()` to `hasSpeedData`, `hasWPrimeBalData`, `hasHrvData`, `hasHrvDfaA1Data`, `hasHrvRmssdData` (`>= 0.0`), `formatPaceMinutes`, and `formatValue`.
  * `TelemetryChartCacheHelpers.kt`: Require `v.isFinite() && x.isFinite() && y.isFinite()` across main curve (`:268-284`), fresh-HR/drift (`:447-478`), multi-sensor overlays (`:503-526`), and `buildCachedElevationCurveGeometry` (`:604-667`).
  * Bounded tick/grid/bound loops: `TelemetryZoneMath.calculateNiceIntermediateTicks` (`:714-747`) checks `(dataMax - dataMin) / step` pre-allocation, scales up on a `1-2-5` power-of-10 ladder if `candidateSteps.last()` exceeds `maxTickCount`, and breaks on `nextV <= v || !nextV.isFinite()`. `TelemetryChartCanvasHelpers.computeXAxisTickValues` (`:186-205`) & `drawXAxisTicks` (`:240-282`) verify `endValue.isFinite()`, cap iterations at `MAX_X_AXIS_TICKS = 512`, and break on `next <= current`. Extract `computeElevationGridAltitudes(minAlt, maxAlt, altStep, maxTicks = 64)` in `TelemetryChartCanvasHelpers.kt` (Double arithmetic, dynamic step scaling + stagnation break) replacing `ElevationProfile.kt:830-850` `Float` loop. `RunningDynamicsChartMath.snapPaddedBounds` (`:602-625`) validates finite `step > 0.0`, bounds `while` (`guard < 16` + `next <= snappedMax` ULP break), and guarantees finite `snappedMax > snappedMin`.
  * Non-finite clamping guards: Sanitize `NaN`/`±Infinity` before `coerceIn`/`coerceAtLeast` in `ElevationProfileZoomMath.kt:29-96`, `MapDetailViewportMath.kt:36-57`, `FullScreenWorkoutScrubberModels.kt:193-216`, `ProfileDomainMath.kt:41,96` (`!totalDistance.isFinite()` treated as trackless when `totalTimeSec > 0L`), `ActivityCarriageSyncBar.kt:101-183`, and `TelemetryZoneMath.kt:82,118,402-418`.
* **Cluster `G-18` (`REQ-STB-052.4`)**:
  * `MapDetailLayout.kt`: Add `hrZoneThresholds` / `powerZoneThresholds` to `remember` keys (`:616-622`); replace `context.applicationContext as Application` (`:1390`) with `val app = context.applicationContext as? Application ?: return@withContext emptyList()`; replace `MutableState` write inside `drawWithContent` (`:1157-1164`) with non-snapshot `AtomicBoolean` + `Channel<Unit>(Channel.CONFLATED)` signaling `LaunchedEffect(isSharing, externalSnapshotTrigger, showHeader)` (`trySend(Unit)` on first record; `receive()` when `!showHeader && !flag.get()`, followed by `withFrameNanos { }`).
  * `TelemetryChartsConfigSheet.kt`: Track `pendingBaseExternalOrder` alongside `pendingOrder` in `SyncExternalChartOrder` (`:205-223`, `LaunchedEffect(normalizedChartOrder, isDragging, pendingOrder)`); clear `pendingOrder` immediately on `normalizedChartOrder == pendingOrder` OR `normalizedChartOrder != pendingBaseExternalOrder`, and after a `300 ms` grace delay if still stuck on `pendingBaseExternalOrder` (eliminating permanent latch while preserving `ATT-9715` anti-flicker).
* **UI Consistency & Visual Verification (`docs/design_guidelines.md`, `Rule 8.5`)**: Zero new UI controls or string edits (`0` `strings*.xml` changes). Stage 4/5 captures Robolectric/emulator PNGs of `TelemetryMetricGraph` (Portrait + Landscape `AlignedMarginalZoneDistribution`, `dataMin > z1Max`) and inspects via `read_file` verifying 4-point checklist (1:1 `Z2..Z5` vertical alignment, upper zones visible, zero overlap/wrapping).

---

## 2. Target LoC Budgets (`REQ-PRO-129.2`)
| File (`app/src/main/java/.../ui/map/`) | Current LoC | Target Cap | Responsibility |
| :--- | ---: | :--- | :--- |
| `TelemetryMetricGraph.kt` *(monolith baseline `1,965`)* | `1,882` | `<= 1,885 / 1,965` | Replace 2 positional lookups with `findZoneBandForEntry` (net `~0` LoC) |
| `MapDetailLayout.kt` | `1,433` | `<= 1,455 / 1,500` | Threshold keys, safe `as? Application`, `AtomicBoolean`+`Channel` signal |
| `ElevationProfile.kt` | `1,389` | `<= 1,405 / 1,500` | Finite bounds/height guards; delegate grid altitudes to helper |
| `TelemetryZoneMath.kt` | `763` | `<= 820 / 1,500` | `findZoneBandForEntry`, finite bands/Y-map, bounded nice-tick scaling |
| `TelemetryChartCacheHelpers.kt` | `690` | `<= 725 / 1,500` | Finite coordinate/value guards on all curve/overlay/elevation paths |
| `ActivityCarriageSyncBar.kt` | `662` | `<= 685 / 1,500` | Finite `totalSpan`/`timelineDist`/`seg.distanceMeters`/cursor guards |
| `TelemetryMetricUtils.kt` | `645` | `<= 680 / 1,500` | Safe `NaN`/non-monotonic searches, `.isFinite()` predicates & formatters |
| `RunningDynamicsChartMath.kt` | `626` | `<= 650 / 1,500` | Finite/ULP-safe bounded `snapPaddedBounds` |
| `FullScreenWorkoutScrubberModels.kt` | `510` | `<= 525 / 1,500` | Finite `distanceMeters`/endpoint guards in `interpolateScrubAltitude` |
| `TelemetryChartCanvasHelpers.kt` | `461` | `<= 520 / 1,500` | Bounded X-axis tick loops + extracted `computeElevationGridAltitudes` |
| `TelemetryChartsConfigSheet.kt` | `353` | `<= 380 / 1,500` | Non-latching `SyncExternalChartOrder` with external-change + grace clear |
| `ElevationProfileZoomMath.kt` | `338` | `<= 365 / 1,500` | Finite input guards across zoom/pan/clamp/projection methods |
| `ElevationSmoothingMath.kt` | `185` | `<= 215 / 1,500` | `sigma <= 0`/`cutoff <= 0` passthrough, `.isFinite()` smoothing & grade |
| `ProfileDomainMath.kt` | `99` | `<= 115 / 1,500` | Non-finite `totalDistance` trackless/span guards |
| `MapDetailViewportMath.kt` | `76` | `<= 95 / 1,500` | Finite `fraction`/`domainVal`/`totalSpan`/`zoomScale` guards |

---

## 3. Atomic Implementation Sequence (Stage 4 — Strictly Post-Gate-3 `PASS`)
1. **Step 0 (`Rule 4.1` Code Lock Check)**: Run `python3 tools/jira_util.py check-gate <IMPL_PLAN_SUBTASK_KEY>` and verify exit `0` (`GATE_PASSED`).
2. **Step 1 (`G-15`, `REQ-STB-052.1`)**: Add `TelemetryZoneMath.findZoneBandForEntry` and update `TelemetryMetricGraph.kt:811, :1595`; add `@Tst("TST-STB-052.1")` unit + Compose UI tests & `Rule 8.5` PNG capture.
3. **Step 2 (`G-16`, `REQ-STB-052.2`)**: Harden `ElevationSmoothingMath.kt` and `ElevationProfile.kt` (`calculateElevationBounds`, `calculateElevationProfileHeight`); add `@Tst("TST-STB-052.2")` tests.
4. **Step 3 (`G-17`, `REQ-STB-052.3.1`–`.3.3`)**: Harden `TelemetryMetricUtils.kt`, `TelemetryChartCacheHelpers.kt`, `TelemetryZoneMath.kt`, `TelemetryChartCanvasHelpers.kt` (+ `ElevationProfile.kt:830-850` delegation), `RunningDynamicsChartMath.kt`, `ElevationProfileZoomMath.kt`, `MapDetailViewportMath.kt`, `FullScreenWorkoutScrubberModels.kt`, `ProfileDomainMath.kt`, `ActivityCarriageSyncBar.kt`; add `@Tst("TST-STB-052.3")` tests.
5. **Step 4 (`G-18`, `REQ-STB-052.4`)**: Harden `MapDetailLayout.kt` (`remember` keys, `as? Application`, `AtomicBoolean`+`Channel` offscreen header signal) and `TelemetryChartsConfigSheet.kt` (non-latching `SyncExternalChartOrder`); add `@Tst("TST-STB-052.4")` Compose UI tests.
6. **Step 5 (Verification & Auto-Gate)**: Run Tier-1 targeted tests + `ArchitectureConformanceContractTest`, verify `emulator-5554` + `Rule 8.5` PNG inspection via `read_file`, promote `REQ-STB-052`/`TST-STB-052` to `[Verified]`, and run `verify_requirement_governance.py` + `auto_gate.py --ticket ATT-10235 --tier tier-a --write-bundle`.

---

## 4. Pre-Submission Architectural Self-Check (`ATT-10186`)
* **Invariants**: Preserves all public signatures, normal finite chart behavior, `Rule 69`/`70` histogram clamping, `ATT-5312` altitude outlier heuristic, `ATT-9168` offscreen header isolation, `ATT-9715` drag-reorder anti-flicker, `Rule 81` zero islands/backdoors, LoC budgets (`TelemetryMetricGraph.kt <= 1,965`, all others `<= 1,500`), and `0` string edits.
* **Concurrency & Dispatcher Ownership**: Compose draw/composition executes on `Dispatchers.Main`; `MapDetailLayout` photo query runs under `withContext(Dispatchers.IO)` (`:1389`); `drawWithContent` writes only a lock-free `AtomicBoolean` + conflated `Channel.trySend(Unit)` (zero snapshot state mutation) consumed by `LaunchedEffect` on `Dispatchers.Main`; all chart math utilities are pure/stateless.
* **Failure & Rollback Behavior**: Non-finite/extreme inputs degrade cleanly to finite bounds/empty lists (`0` crashes/OOM/hangs); non-`Application` contexts return `emptyList()`; coroutine cancellation unwinds `Channel.receive()` and `delay(300L)` cleanly; isolated on `feature/ATT-10235` for atomic revert.
* **Explicit Test Contract & `@Tst` Linkage (`TST-STB-052.1`–`.4`)**:
  `./gradlew :app:testDebugUnitTest --rerun --tests "com.atrainingtracker.trainingtracker.ui.map.TelemetryZoneMathTest" --tests "com.atrainingtracker.trainingtracker.ui.map.TelemetryMetricGraphZoneColorUiTest" --tests "com.atrainingtracker.trainingtracker.ui.map.TelemetryMetricGraphMarginalBarsContractTest" --tests "com.atrainingtracker.trainingtracker.ui.map.ElevationSmoothingMathTest" --tests "com.atrainingtracker.trainingtracker.ui.map.ElevationProfileBoundsTest" --tests "com.atrainingtracker.trainingtracker.ui.map.ElevationProfileZoomMathTest" --tests "com.atrainingtracker.trainingtracker.ui.map.TelemetryMetricUtilsTest" --tests "com.atrainingtracker.trainingtracker.ui.map.TelemetryChartCanvasHelpersTest" --tests "com.atrainingtracker.trainingtracker.ui.map.TelemetryChartGesturesAndCacheTest" --tests "com.atrainingtracker.trainingtracker.ui.map.RunningDynamicsTelemetryChartsTest" --tests "com.atrainingtracker.trainingtracker.ui.map.FullScreenWorkoutScrubberModelsTest" --tests "com.atrainingtracker.trainingtracker.ui.map.ProfileDomainMathTest" --tests "com.atrainingtracker.trainingtracker.ui.map.ActivityCarriageSyncBarUiTest" --tests "com.atrainingtracker.trainingtracker.ui.map.MapDetailLayoutCrossDomainPanTest" --tests "com.atrainingtracker.trainingtracker.ui.map.MapDetailLayoutOffscreenHeaderUiTest" --tests "com.atrainingtracker.trainingtracker.ui.map.TelemetryChartOrderAndSheetTest" --tests "com.atrainingtracker.trainingtracker.build.ArchitectureConformanceContractTest"`
