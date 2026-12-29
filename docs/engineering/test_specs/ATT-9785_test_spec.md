# Stage 2 Test Specification: ATT-9785 - Startup DEM Grace Window for GPS Reference Altitude Fallback

**Ticket**: [ATT-9785](https://rainerblind.atlassian.net/browse/ATT-9785) | **Parent Epic**: [ATT-166](https://rainerblind.atlassian.net/browse/ATT-166)  
**Target Release**: `V5.0.0` | **Risk Tier**: `tier-a` (`1 SP`) | **Date**: 2026-11-27  
**Traceability**: `REQ-FIL-058` (`docs/requirements/req_tracking_cockpit_part3.md` `v1.0.92`) $\leftrightarrow$ `TST-FIL-058` (`docs/tests/tst_tracking_cockpit_part2.md` `v1.0.99`) | **SYSREQs**: `SYSREQ-TRK-003`, `SYSREQ-TRK-004`, `SYSREQ-TRK-008`  
**Localization Parity**: `N/A - 0 string changes`

---

## 1. Formal Requirements Summary (`REQ-FIL-058` `[Planned]`)
- **`REQ-FIL-058.1` (Startup DEM Grace Deferral of GPS Fallback)**: In `AltitudeAndSlopeDevice_ATTFused.checkReferenceAltitudeFromSensors(nowMs)`, when `isEffectiveDem == true`, `!ekf.hasReferenceAnchor`, and `mLastDemUpdateTimestampMs == 0L`, GPS reference altitude ingestion SHALL be deferred while `(nowMs - mStartupGraceStartTimestampMs) in 0L until STARTUP_REFERENCE_GRACE_MS` (`5_000L`), where `mStartupGraceStartTimestampMs` is seeded from the earlier of `mFirstBaroTimestampMs` (if `>= 0L`) or `nowMs` on first unanchored DEM wait, and `mLastGpsUpdateTimestampMs` MUST remain unadvanced during deferral.
- **`REQ-FIL-058.2` (Deterministic Post-Grace Fallback, Unpopulated-DEM Guard & Lifecycle Parity)**:
  - `checkReferenceAltitudeFromSensors()` line 451 fresh-DEM check SHALL require `demSensor.lastUpdateTimestamp > 0L && (nowMs - demSensor.lastUpdateTimestamp) in 0L..DEM_STALENESS_THRESHOLD_MS` so an unpopulated `demSensor` (`0L`) never starves post-grace GPS fallback.
  - Once `nowMs - mStartupGraceStartTimestampMs >= STARTUP_REFERENCE_GRACE_MS`, any already-available GPS fix (`lastUpdateTimestamp > mLastGpsUpdateTimestampMs`) SHALL anchor the EKF immediately without waiting for a new GPS tick.
  - When `isEffectiveDem == false` (GPS-only) or after `reanchorOnResume()` (`ekf.hasReferenceAnchor == true`), GPS anchoring SHALL proceed immediately with zero grace delay; `shutDown()` SHALL reset `mStartupGraceStartTimestampMs = -1L` cleanly for subsequent restarts.
- **`REQ-FIL-058.3` (LoC, Detekt & ABI Invariants)**: `AltitudeAndSlopeDevice_ATTFused.kt` SHALL remain strictly `<= 1,500` LoC with unchanged public ABI, `0` new Detekt findings across main & test, and `100%` pass across all existing altitude/EKF/contract suites.

---

## 2. Verification Test Cases (`TST-FIL-058` `[Planned]`)

| ID | Test Class & Method | Scenario & Assertions (Given-When-Then) |
| :--- | :--- | :--- |
| **`TST-FIL-058.1`** | `AltitudeAndSlopeDevice_ATTFusedTest#testStartupDemGrace_defersGpsUntilDemAnchorsWithoutPhantomDescent_tstFil058_1` | **Given** `isEffectiveDem = true` & `isEffectiveGps = true` with baro at `t=10 s` (`470 m`) and noisy cold GPS (`444.03 m`) at `t=12 s` before DEM (`438.0 m`) arrives at `t=14 s` (AND second case: GPS arrives at `t=10 s` BEFORE any baro tick, DEM at `t=12 s`), **When** `calculateMetrics()` runs across both ticks, **Then** GPS is deferred (`lastGpsUpdateTimestampMs == 0L`, `ekf.hasReferenceAnchor == false`, `mAltitudeSensor?.value == null` at `t=12 s`), DEM anchors cleanly at `438.0 m` (`lastDemUpdateTimestampMs == 14_000L`), and `ASCENT`/`DESCENT` remain `0.0 m`. |
| **`TST-FIL-058.2`** | `AltitudeAndSlopeDevice_ATTFusedTest#testStartupDemGrace_fallsBackToGpsAfterGraceAndAnchorsImmediatelyWhenDemDisabled_tstFil058_2` | **Given** (a) `isEffectiveDem = true`, `isEffectiveGps = true`, unpopulated `demSensor` (`lastUpdateTimestamp == 0L`), baro at `t=10 s`, GPS (`444.03 m`) at `t=12 s` with NO subsequent GPS or DEM updates, **When** `calculateMetrics(14_000L)` then `calculateMetrics(15_000L)` run, **Then** GPS stays deferred at `t=14 s` and is immediately consumed at `t=15 s` (`lastGpsUpdateTimestampMs == 12_000L`, `mAltitudeSensor` publishes `444.03 m`); (b) **Given** `isEffectiveDem = false`, `isEffectiveGps = true`, GPS at `t=2 s`, **Then** anchors immediately at `t=2 s`; (c) **Given** `shutDown()` + restart, **Then** fresh `5 s` startup grace applies cleanly. |
| **`TST-FIL-058.3`** | `ArchitectureConformanceContractTest` + `InterfaceSignatureDriftContractTest` + `:app:detekt` | Verify `AltitudeAndSlopeDevice_ATTFused.kt <= 1,500` LoC, `@JvmOverloads` ABI invariance, `0` new Detekt findings across main & test, and `100%` pass on `KinematicAltitudeSlopeEkfTest` & `BarometricBucketDispersionTest`. |
