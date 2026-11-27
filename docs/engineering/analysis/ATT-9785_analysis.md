# Stage 1 Analysis: ATT-9785 - Defer GPS Reference Altitude Fallback During Startup DEM Grace Window

**Ticket**: [ATT-9785](https://rainerblind.atlassian.net/browse/ATT-9785) | **Parent Epic**: [ATT-166](https://rainerblind.atlassian.net/browse/ATT-166) (*Sensor Filtering & Fusion*)  
**Target Release**: `V5.0.0` | **Risk Tier**: `tier-a` (`1 SP`, `Bug`) | **Branch**: `feature/ATT-9785` | **Date**: 2026-11-27  
**Affected Requirement(s)**: Net-new `REQ-FIL-058` (refining `REQ-FIL-020.1` and `REQ-FIL-040.3`)

---

## 1. Independent Peer Review & Root Cause Verification
Audited `AltitudeAndSlopeDevice_ATTFused.kt` (`lines 100–219`, `284–321`, `375–545`), `KinematicAltitudeSlopeEkf.kt` (`lines 160–285`), and `AltitudeAndSlopeDevice_ATTFusedTest.kt` (`1,316` LoC). Root cause **confirmed and refined** with three critical edge-case findings:
1. **Unconditional GPS preemption during startup DEM grace (`lines 435–478`)**: When both `isEffectiveDem == true` and `isEffectiveGps == true`, `checkReferenceAltitudeFromSensors(nowMs)` checks DEM first (`demSensor.lastUpdateTimestamp > mLastDemUpdateTimestampMs`). While SRTM DEM has not yet delivered its first fix (`mLastDemUpdateTimestampMs == 0L`), `demConsumed` stays `false`, so line 457 (`if (isEffectiveGps && !demConsumed)`) immediately ingests cold GPS altitude (`DEFAULT_VAR_GPS = 64.0 m²`, e.g., `444.03 m` vs `438.0 m` DEM), setting `ekf.hasReferenceAnchor = true` and defeating `publishAltitudeAndMetrics()`'s `STARTUP_REFERENCE_GRACE_MS` (`5_000L`) deferral `1–3 s` before DEM arrives.
2. **GPS-before-barometer & barometer-free startup (`mFirstBaroTimestampMs == -1L`)**: Relying strictly on `mFirstBaroTimestampMs >= 0L` would fail to defer GPS if `calculateMetrics()` runs before the first `Sensor.TYPE_PRESSURE` event arrives (or on a barometer-free device where `isEffectiveDem && isEffectiveGps`). Tracking a unified `mStartupGraceStartTimestampMs` (seeded from `mFirstBaroTimestampMs` when available, otherwise `nowMs` on first unanchored DEM wait, keeping the earlier timestamp if baro arrives later, and reset to `-1L` in `shutDown()`) bounds total deferral strictly to `STARTUP_REFERENCE_GRACE_MS = 5_000L` across all sensor arrival orders.
3. **Latent `lastUpdateTimestamp == 0L` staleness bug (`line 451`)**: Line 451 checks `demSensor != null && (nowMs - demSensor.lastUpdateTimestamp) <= DEM_STALENESS_THRESHOLD_MS` without checking `demSensor.lastUpdateTimestamp > 0L`. Whenever an unpopulated `demSensor` (`lastUpdateTimestamp == 0L`) is evaluated at `nowMs <= 15_000L` (e.g., synthetic/test clocks), line 451 falsely sets `demConsumed = true`, blocking GPS fallback even after `STARTUP_REFERENCE_GRACE_MS` expires. Requiring `demSensor.lastUpdateTimestamp > 0L && (nowMs - demSensor.lastUpdateTimestamp) in 0L..DEM_STALENESS_THRESHOLD_MS` closes this defect cleanly.

---

## 2. Requirement Archaeology & Chesterton's Fence Audit
- **Origin & Intent**: `REQ-FIL-020.1` (`ATT-6279`/`ATT-8575`) established DEM reference precedence over unnormalized WGS84 GPS altitude (`DEFAULT_VAR_DEM = 25 m² < DEFAULT_VAR_GPS = 64 m²`, `testDemReferencePrecedence_overridesGpsAltitude_tstFil020_1`). `REQ-FIL-040.3` (`ATT-9602`) added `STARTUP_REFERENCE_GRACE_MS = 5_000L` in `publishAltitudeAndMetrics()` to defer unanchored 3-State publication until DEM/GPS lock (`testStartupReferenceGrace_eliminatesCliffAndPreservesOfflineFallback_TST_FIL_040_3`), while `testFinding4_gpsElevationIngestion_whenGpsActive` verifies immediate GPS anchoring when `isEffectiveDem == false`.
- **Preservation of Core Invariants**: Leaving `mLastGpsUpdateTimestampMs` unadvanced during grace deferral guarantees that if DEM never arrives within `5 s`, the already-cached GPS fix (`lastUpdateTimestamp > 0L`) is consumed immediately on the first post-grace tick (`nowMs - graceStart >= 5_000L`) without deadlocking publication. `isEffectiveDem == false` bypasses deferral immediately; `reanchorOnResume()` sets `ekf.hasReferenceAnchor = true` (zero post-resume delay); `shutDown()` resets `mStartupGraceStartTimestampMs = -1L` cleanly.

---

## 3. Change Impact Analysis
1. **Software & Hardware Architecture**: Strictly scoped to `AltitudeAndSlopeDevice_ATTFused.kt` (`571 -> ~585 / 1,500` LoC); zero new classes, zero `SWE.2` architectural component changes (`docs/architecture.md` unchanged), `@Synchronized` thread safety preserved.
2. **Functional & Non-Functional Requirements**: Adds `REQ-FIL-058` (`.1`–`.3`) refining `REQ-FIL-020.1` and `REQ-FIL-040.3`. Zero UI, layout, resource, or string changes (`Localization Parity: N/A - 0 string changes`). `O(1)` timestamp check on the 1-Hz scheduler path.
3. **Interface & Data Contracts**: Zero public ABI changes (`@JvmOverloads constructor`, `STARTUP_REFERENCE_GRACE_MS = 5_000L`, `DEM_STALENESS_THRESHOLD_MS = 15_000L`, `@VisibleForTesting` properties unchanged). Zero DB schema/persistence changes.
4. **Verification & Regression Impact**: Requires unit tests in `AltitudeAndSlopeDevice_ATTFusedTest` covering (a) GPS at `t=2 s` + DEM at `t=4 s` (baro-first & GPS-before-baro), (b) GPS at `t=2 s` + no DEM (`>= 5 s` fallback consumes cached GPS fix cleanly, even with unpopulated `demSensor.lastUpdateTimestamp == 0L`), (c) `isEffectiveDem == false` immediate GPS anchoring, and (d) `shutDown()` restart & `reanchorOnResume()` bypass, plus adjacent altitude/contract suites.

---

## 4. System Invariants
- `AltitudeAndSlopeDevice_ATTFused.kt <= 1,500` LoC (`ArchitectureConformanceContractTest`), `0` new Detekt findings across main & test.
- Zero edits to `KinematicAltitudeSlopeEkf.kt`, `AttFusedAltitudePreferences.kt`, `SpeedAndLocationDevice_ATTFused.kt`, UI, DB, or `strings*.xml`.
- Existing `REQ-FIL-020`, `REQ-FIL-022`, `REQ-FIL-023`, `REQ-FIL-026`, `REQ-FIL-037`, `REQ-FIL-040`, `REQ-FIL-054`, and `REQ-STB-025.3` tests remain 100% green.
