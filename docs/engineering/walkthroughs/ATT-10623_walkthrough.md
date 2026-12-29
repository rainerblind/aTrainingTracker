# Stage 5 Walkthrough: ATT-10623 — ATT Fused Altitude Datum Bias & Closed-Loop Ascent/Descent Asymmetry

**Ticket**: [ATT-10623](https://atrainingtracker.atlassian.net/browse/ATT-10623) | **Parent Epic**: [ATT-166](https://atrainingtracker.atlassian.net/browse/ATT-166) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Requirements**: `REQ-FIL-094` (`.1`–`.4`, `[Verified]`) | **Tests**: `TST-FIL-094` (`.1`–`.4`, `[Verified]`) | **Gate 3**: `ATT-10749` (`PASSED`)  
**Evidence Bundle**: `docs/engineering/test_evidence/tickets/ATT-10623/manifest.json` | **Date**: 2026-12-19

---

## 1. Root Causes Resolved & Implemented Changes
1. **Live Calibrated-Anchor Covariance Tightening & Reference Variance Floors (`KinematicAltitudeSlopeEkf.kt`, `892 <= 895` LoC, `REQ-FIL-094.1`)**:
   - Added `DEFAULT_CALIBRATED_SLOPE_VAR = 0.0025`, `CALIBRATED_DEM_VAR_FLOOR_M2 = 150.0`, `CALIBRATED_GPS_VAR_FLOOR_M2 = 900.0`, `SPEEDLESS_Q_ALTITUDE = 0.25`, `@Volatile isExplicitlyCalibratedAnchor`, `@Volatile lastReferenceDatumShiftM`, and `markExplicitlyCalibratedAnchor()`.
   - In `applyExplicitAnchor()`, captured pre-calibration `anchorBaroVarM2 = lastBaroVarM2` before resetting `lastBaroVarM2 = rBaro`, preserved moving `slope` and tightened `p11 <= 0.0025` / `p22 = max(1.0, threeStateVarM2 + anchorBaroVarM2)` on baro-present calibrations (retaining `p22 = 100.0` when `!hasBarometerSample`, tightening `p22 = max(1.0, p00 + safeVarBaro)` on Ref-before-Baro first barometer arrival), floored post-anchor `varRef` to `150/900 m²` strictly when `is3StateMode && isExplicitlyCalibratedAnchor && enableStepGating && baroSlopeDecoupled`, added `allowStandstillClamping` to `predict()` (`SPEEDLESS_Q_ALTITUDE` vertical process noise when speed gating is disabled or slow-climbing `0.1..0.3 m/s`), and reported `lastReferenceDatumShiftM = k0 * yEff` on `baroSlopeDecoupled || !hasBarometerSample` updates (reset on entry / `reset()` / `setMode()` / `applyExplicitAnchor()`). Uncalibrated cold-start `TST-FIL-054.2` stays bit-exact.
2. **Bounded Opposing-Revert Absorption, Hysteresis-Conserving Calibration & Reference-Only Standstill Anchor Suppression (`AttFusedVerticalController.kt`, `609 <= 610` LoC, `REQ-FIL-094.2`)**:
   - Tracked bounded `uncountedCalibrationDeltaM` (`[-500, +500] m`, cleared in `reset()`, `onAccumulatorsReset()`, `reanchorOnResume()`), conserved pre-calibration partial hysteresis (`ascentDescentAnchorAltitude += deltaOffset`) on mid-workout `calibrate()`, activated `isExplicitlyCalibratedAnchor` on idempotent exact-match calibrations, and unified opposing-revert + standstill DEM/GPS jitter absorption strictly inside reference-only `absorbReferenceAnchorShift(dhRef, isStandstill)` across all 3 post-anchor reference sites (`handleReferenceAltitude()`, `tryConsumeDemReference()`, `tryConsumeGpsReference()`), gated on `isConfirmedStandstill` (`forceStationaryPinning || (isEffectiveSpeed && speed < 0.1 m/s)`).
   - *(Stage 6 Bounce 1/5 heal)*: Removed the blanket `publishAltitudeAndMetrics()` standstill `(currentAlt - lastAltitude)` anchor shift so barometric climbs with speed disabled (`pref_att_fused_alt_use_speed == false`) or slow steep climbs (`0.2 m/s`) accumulate ascent/descent faithfully while standstill DEM/GPS jitter emits `0.0 m` fake ascent/descent and preserves pre-stop partial climbs with zero double-shift.
3. **Post-Workout Offline `.hgt` & `SOURCE_DEM_CACHE` DEM Reference Resolution (`ErtsDemReferenceResolver.kt`, `124 <= 125` LoC; `ErtsPostWorkoutRecomputer.kt`, `1,485 <= 1,490` LoC, `REQ-FIL-094.3`)**:
   - Extracted `ErtsDemReferenceResolver` (`Build.VERSION.SDK_INT == 0` guarded): Pass 1 batch-reads local `.hgt` tiles (`(-500.0, 9000.0)` m incl. coastal `0.0 m`) and skips opening `ElevationCacheDatabaseManager` on 100% coverage; Pass 2 guards on upfront `getCacheCount() > 0L` and runs deduplicated `(latE5, lonE5)` `SOURCE_DEM_CACHE` queries rejecting `ROUTE_SEED`/`SEGMENT_SEED`/corrupt `0.0 m` (`|alt| < 1e-4`).
   - Wired in `ErtsPostWorkoutRecomputer.readWorkoutSamplesWithFootPodContext()` strictly after `rawGnssCapture.applyToRows(...)` and after closing the `WorkoutSamples.db` cursor when `!hasExplicitDemColumn`, preserving explicit DB DEM precedence, per-row GPS fallback, and `REQ-FIL-017.3` raw-column immutability. **PO Spot-Check Note**: Per `REQ-FIL-094.3`, post-workout ERTS resolves offline `.hgt` / `SOURCE_DEM_CACHE` DEM references whenever `WorkoutSamples.db` lacks an explicit legacy DEM column (`demIdx < 0`), regardless of live `pref_att_fused_alt_use_dem`.
4. **CI-Safe Compact Replay Fixture (Real `AttFusedVerticalController`) & SWE.2/SWE.3/SYSREQ Sync (`REQ-FIL-094.4`)**:
   - Committed `app/src/test/resources/fixtures/att10623_2026-12-16_182445_compact.csv.gz` (`54 KB`, all `4,213` 1-Hz rows of *Prinzessin Runde #28*, zero `/tmp` CI dependency) and wired `OfflineTelemetryReplayHarness.replayVerticalFixture()` (`1,490 <= 1,490` LoC) directly to the **real production `AttFusedVerticalController`** (`handlePressureMeasurement`, `bufferDirectDemReference`, `calculateMetrics`, `calibrate`, `VerticalHost` stub) per Stage 6 Bounce 1/5 Finding 2.
   - Grounded `ErtsDemReferenceResolver.kt` across `docs/architecture.md` (`v1.0.124`), `docs/architecture/detailed_design/fusion_ekf.md` (`v1.0.60`), `docs/system/sysreq_live_tracking.md` (`v2.0.72`), and `docs/system/system_software_traceability.md` (`v2.0.80`). **Localization Parity**: `N/A - 0 string changes`.

---

## 2. Quantitative Verification Results
| Suite / Check | Result | Key Verified Metrics / Coverage |
| :--- | :---: | :--- |
| `KinematicAltitudeSlopeEkfTest` (`@Tst("TST-FIL-094.1")`) | `24/24 PASS` | Pre-reset `anchorBaroVarM2`, Ref-before-Baro `p22`, `150/900 m²` floors, `TST-FIL-054.2`/`072.3` intact |
| `AttFusedDeviceTest` (`@Tst("TST-FIL-094.2")`) | `33/33 PASS` | All 3 ref paths, standstill + `-2.0 m` pull (`0.0 m`), speed-disabled `+10 m` & `0.2 m/s` slow climb (`>= 8.0 m`), partial-climb retention |
| `ErtsDemReferenceResolverTest` (`@Tst("TST-FIL-094.3")`) | `1/1 PASS` | `.hgt` coastal `0.0 m`, lazy DB skip, `getCacheCount() == 0L`, dedup, corrupt `0.0 m`/seed reject |
| `ErtsPostWorkoutRecomputerTest` (`@Tst("TST-FIL-094.3")`) | `36/36 PASS` | Offline DEM restores `437.99 m` over `-13 m` canopy GPS; explicit DB DEM `460.0 m` precedence |
| `OfflineTelemetryReplayHarnessTest` (`@Tst("TST-FIL-094.4")`) | `PASS` | Real `AttFusedVerticalController` `2026-12-16_182445`: `bias=-0.77 m`, `r=0.9954`, `asc=143.1 m`, `desc=141.8 m`, `asym=1.33 m`, `stopAsc=0.00 m` |
| `TrackingTabsViewModelLocationTest` + `ExtendedRtsAltitudeSlopeSmootherTest` + `TrackerServiceErtsFinalizationTest` | `50/50 PASS` | Known Location 1-arg `calibrateAltimeter()`, `ATT-10705` ERTS regressions, finalization green |
| `ArchitectureConformance` + `DetailedDesignParity` + `InterfaceSignatureDrift` Contract Tests | `22/22 PASS` | SWE.2/SWE.3/ABI contracts `100%` green (`0` drift) |
| `:app:detekt` & `verify_requirement_governance.py` | `PASS` | `0` Detekt findings, `0` new `@Suppress`, `0` governance violations |

---

## 3. Compliance & Scope Guardrails
- **Target LoC Ceilings**: All 5 files within approved Gate 3 ceilings (`892/895`, `609/610`, `124/125`, `1,485/1,490`, `1,490/1,490`); `HgtDemReader.kt`, `ElevationCacheDatabaseManager.kt`, `ExtendedRtsAltitudeSlopeSmoother.kt`, `TrackingTabsViewModel.kt`, `KnownLocationCalibrationPolicy.kt` strictly `0` diff.
- **UI / Device Scope**: Non-UI physics/DB change (`0` Compose/Activity/resource/schema changes); `ANT-Android-SDKs` untouched.
