# Stage 5: Verification & Walkthrough - ATT-9949: Fix DualWheelTpmsEstimator False-Positive Puncture Alerts

**Ticket**: `ATT-9949` (`3 SP`, `Bug`, `severity-major`, `tier-a`) | **Parent Epic**: `ATT-166` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-01_02_Spät` (carryover from `2026-12-01_01_Früh`) | **Branch**: `feature/ATT-9949` | **Gate 3**: `ATT-9986` (`Erledigt`)  
**Requirements Verified**: `REQ-SEN-037` (`REQ-SEN-037.1`–`.4`) | **Tests Verified**: `TST-SEN-037` (`TST-SEN-037.1`–`.4`)  
**Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-9949/manifest.json`](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/docs/engineering/test_evidence/tickets/ATT-9949/manifest.json)  
**Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-01

---

## 1. Summary of Changes & LoC Budget Compliance
* **`DualWheelTpmsEstimator.kt` (`358 / 380` LoC, `0` warnings, `0` Detekt issues)**:
  * Separated per-tick packet freshness (`lastObservedFrontMeters`, `lastObservedRearMeters`) from synchronized step anchors (`anchorFrontMeters`, `anchorRearMeters`), conserving cumulative revolutions across staggered/alternating 1 Hz `d == 0` stalls while flushing segments and clearing anchors/stalls on gate-out, backward jumps, prolonged single-wheel dropouts (`> 5` ticks — with combined non-fresh ticks incrementing both stall counters instead of resetting them), or non-finite inputs (never overwriting `lastObserved*` with `NaN`/`Infinity`, while finite gated-out ticks still update `lastObserved*`). Added `breakSegment()` clearing anchors, stalls, and `lastObserved*` across disconnect/pause gaps without wiping baseline lock.
  * Replaced short endpoint ratio + 1 Hz overlapping CUSUM + unconfirmed `0.8%` single-tick bypass with O(1) `PooledSymmetricSlope` Reduced Major Axis `sqrt(S_yy / S_xx)` (segment origin `(0.0, 0.0)`, active unflushed scatter inclusion, `sxx <= 1e-9 || syy <= 1e-9` fallback, `ratio.isFinite() && ratio > 0.0` guard), `LOCK_DISTANCE_METERS = 800.0` (`MIN_LOCK_SXX = 600_000.0`), disjoint `WINDOW_DISTANCE_METERS = 500.0` (`MIN_BLOCK_SXX = 300_000.0`), and disjoint-block CUSUM (`CUSUM_SLACK_RATIO = 0.008`, `CUSUM_THRESHOLD = 0.018`).
* **`ItpmsSessionCoordinator.kt` (`424 / 425` LoC, `0` Detekt issues) & `BANALServiceRepository.kt` (`1,296 / 1,300` LoC, `0` Detekt issues)**:
  * Removed silent `?: 0.0` coercion at `BANALServiceRepository.kt`, widened `processItpmsTelemetryTick` / `ItpmsTelemetryTick` / `DualWheelTpmsEstimator` `yawRateRadPerSec` to `Double?`, and propagated `bearingTimestampMs: Long?` from `binder.getBestSensorData(SensorType.BEARING)?.timestamp`.
  * Added `resolveEffectiveYawRateRadPerSecLocked(tick)` preferring finite `WORLD_YAW_RATE_radps` (preserving GPS-free `TST-SEN-034.2`), falling back to wrapped GNSS bearing rate strictly when `bearingTimestampMs > 0L`, age `in 0..5_000 ms`, `0 < dtBearing <= 5.0 s`, and `accuracyMeters != null && finite && in 0.0..12.0` (never fabricating `0.0 rad/s` on frozen/stale GNSS bearing during blackouts; preserving prior bearing anchor on `dtBearing == 0.0` within 5 s for `0.5 Hz` / phase-jitter fixes while clearing on `< 0.0` or expiry), and breaking dual-wheel segments + clearing bearing fallback on wheel disconnect (`wheelDevices.size < 2` / missing wheel / null `DISTANCE_m`) and `TrackingMode.PAUSED`.
* **Living Architecture & Documentation**: Synchronized `IF-SWE-03` (`docs/architecture/interfaces.md` `v1.0.5`), `SYSREQ-TRK-004`/`SYSREQ-TRK-010` (`sysreq_live_tracking.md` `v1.2.36`, `system_software_traceability.md` `v1.2.34`), and `REQ-SEN-037`/`TST-SEN-037` `[Verified]` (`req_tracking_cockpit_part3.md` `v1.0.124`, `tst_tracking_cockpit_part2.md` `v1.0.134`). Zero UI/string/DB edits.

---

## 2. Verification Matrix (Tier-1 Targeted Scope + Bounce 2/5 Heal)
**Explicit Scope**: Tier-1 targeted unit/wiring/contract suites (`9` suites, `79/79` PASS, `0` fail, `0` err, `0` skip, `0` Kotlin compiler warnings across all ATT-9949 files) + `:app:detekt` (`0` findings) + `tools/auto_gate.py --ticket ATT-9949 --tier tier-a --write-bundle`.

| Suite / Verification Target | Result | Requirement / Test Coverage |
| :--- | :---: | :--- |
| `DualWheelTpmsEstimatorTest` | **15 / 15 PASS** | `TST-SEN-037.1` (async/alternating stalls, dead-wheel + stagger stall limit, `breakSegment()`, dropout+turns, `NaN`/`Inf`), `TST-SEN-037.2` (`±2` rev jitter × 10 rides, `1.5%`/`2.0%` front & rear punctures, `syy <= 1e-9` fallback), `TST-SEN-037.3` (null/`NaN` yaw-rate pause), `TST-SEN-036.2` (`isCalibrated`/`resetSession`) |
| `IndirectTpmsEstimatorTest` | **11 / 11 PASS** | Regression guard on single-wheel iTPMS & `ATT-9948` `TST-SEN-036.1` |
| `BANALServiceRepositoryItpmsWiringTest` | **20 / 20 PASS** | `TST-SEN-037.1`/`.3` (`0.5 Hz` & phase-jitter `dt == 0` anchor preservation, frozen/stale/zero/null GNSS bearing timestamp blackout guard, wheel disconnect + null `DISTANCE_m` + `TRACKING -> PAUSED` segment break, wrapped `355°->10°` GNSS bearing-rate cornering rejection + straight detection, `acc == null`/`> 12 m`/missing bearing pause, lifecycle clear), preserved `TST-SEN-034.1`–`.3` & `TST-SEN-036.2`–`.4` |
| `BANALServiceRepositoryMultiWheelTpmsTest` | **3 / 3 PASS** | `TST-SEN-037.4` / `TST-SEN-030.2` repository reflection & wiring contract |
| `InterfaceSignatureDriftContractTest` | **3 / 3 PASS** | `IF-SWE-03` `DualWheelTpmsEstimator.processTelemetry(..., yawRateRadPerSec: Double?)` bytecode parity |
| `ArchitectureConformanceContractTest` | **14 / 14 PASS** | Monolith LoC ratchet & layering invariants |
| `DetailedDesignParityContractTest` | **3 / 3 PASS** | SWE.3 detailed design code-grounding parity |
| `SourceTextReadingAuditContractTest` | **6 / 6 PASS** | `0` prohibited `src/main` reads (`REQ-PRO-049.1`) |
| `SystemLiveTrackingRequirementsContractTest` | **4 / 4 PASS** | `SYSREQ-TRK-004` / `SYSREQ-TRK-010` traceability parity |
| `:app:assembleDebug` + `emulator-5554` smoke | **PASS (`0` crashes)** | Installed `app-debug.apk` inside `agent_emulator.py exec --ensure`; cold launch `MainActivityWithNavigation` `Status: ok`, `PID=17614`, `CRASH_LOG_LINES=0`, `0` fatal exceptions |

---

## 3. Acceptance Criteria Sign-Off
* **AC-1 (Async 1 Hz Polling Conservation & IEEE-754 Safety)**: **MET** — `testAsyncStaggeredAndAlternatingPollingStalls_*`, `testProlongedDropoutAndInterleavedTurns_*`, `testNonFiniteInputs_*` (`13 km` rides, `0` alerts).
* **AC-2 (Quantization & Cornering Immunity)**: **MET** — `testQuantizationJitterPlusMinusTwoRevsWithTurns_zeroFalsePositives_tstSen037_2` (`10 × 15 km` with `±2` rev jitter + turns, `0` false alerts) & `testDegenerateZeroSyySlope_*`.
* **AC-3 (Nullable Yaw-Rate & Strict GNSS Bearing-Rate Fallback)**: **MET** — `testNullYawRate_usesWrappedGnssBearingRate*`, `testNullYawRate_pausesWhenGnssAccuracyNullPoorOrBearingMissing*`, `testDualBearingFallback_clearsStateAcrossLifecycleAndTimestampBoundaries*`, plus preserved GPS-free `TST-SEN-034.2`.
* **AC-4 (Genuine Puncture Detection Preserved)**: **MET** — `testSustainedGenuinePuncture_1p5And2p0PercentFrontAndRear_detectedReliably_tstSen037_2` & `testDualWheelRatio_rearAndFrontPunctures_detectedReliably`.
