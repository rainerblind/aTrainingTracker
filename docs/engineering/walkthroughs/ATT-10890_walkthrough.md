# Stage 5 Walkthrough: ATT-10890 - Fix False iTPMS Slow Puncture Alerts (Disjoint Phase-2 CUSUM & Dual-Wheel Corroboration)

**Ticket**: [ATT-10890](https://atrainingtracker.atlassian.net/browse/ATT-10890) (`3 SP`, `Bug`, `severity-major`, `tier-a`) | **Parent Epic**: [ATT-5910](https://atrainingtracker.atlassian.net/browse/ATT-5910) | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-24_03_Nacht` | **Branch**: `feature/ATT-10890` (base `5b3dcac5`) | **Gate 3**: `ATT-10931` (`PASS`)  
**Requirements**: `REQ-SEN-040` (`.8`, `.9`) `[Verified]` | **Tests**: `TST-SEN-040` (`.8`, `.9`) `[Verified]` | **Localization Parity**: `N/A - 0 string changes`  
**Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-10890/manifest.json`](../test_evidence/tickets/ATT-10890/manifest.json)

---

## 1. Summary of Changes
1. **Disjoint `500.0 m` Block Phase-2 CUSUM (`IndirectTpmsEstimator.kt`, `729 / 730` LoC — `REQ-SEN-040.8`)**:
   * Replaced the 1-Hz overlapping `2,000 m` `ArrayDeque<GatedStep>` sliding-window CUSUM (`evaluateSlidingWindowPhase`) with zero-allocation primitive disjoint `500.0 m` block slicing (`PHASE2_BLOCK_DISTANCE_METERS = 500.0`, `evaluateDisjointBlockPhase`, `onCompletedPhase2Block`) bounded by `MAX_SLICES_PER_STEP` and strict progress guards.
   * Calibrated disjoint-block CUSUM to `CUSUM_SLACK = 0.006`, `CUSUM_THRESHOLD = 0.012`, and per-block step cap `MAX_CUSUM_STEP_INCREMENT = 0.009` (`< 0.012`, removing single-block raw-drop bypass so neither sustained `0.4–0.5%` benign GNSS fluctuations nor isolated single-block multipath/BLE-catch-up glitches can trigger false `SlowPuncture` alerts, while genuine sustained `1.2%` / `1.0%` / `0.85%` deflation triggers reliably within `<= 1.5 / 2.0 / 2.5 km`).
   * Added `resetPhase2Detector()` (called by `resetSession()` and on suppressed dual-wheel alerts; `breakSegment()` preserves partial Phase-2 block & CUSUM state).
2. **Locked Dual-Wheel Alert Corroboration & Fallback (`ItpmsSessionCoordinator.kt`, `742 / 745` LoC — `REQ-SEN-040.9`)**:
   * Tracked `(activeDualFrontId, activeDualRearId, lastDualActiveTimestampMs, lastDualFrontDistMeters, lastDualRearDistMeters, dualFrontStallTicks, dualRearStallTicks)` under `itpmsLock`, evaluating `processDualWheelTick()` before `processSingleWheelGnssTick()` in `processTelemetryTick()` and clearing state in `onTrackingStarted()`, `breakDualWheelSegmentLocked()`, `clearSession()`, `configureForTesting()`, and `applyResolvedBaseline` (`resetTriggered`).
   * Suppressed uncorroborated single-wheel GNSS `SlowPuncture` alerts (calling `est.resetPhase2Detector()` to avoid stale latching) when calibrated `FRONT`+`REAR` `DualWheelTpmsEstimator.isStartLocked == true`, fresh (`abs(tick.timestampMs - lastDualActiveTimestampMs) <= MAX_DUAL_SUPPRESSION_AGE_MS = 10_000L`, supporting `<= 4.5 s` buffered FIFO GNSS fixes), non-stalled (`<= 5` asymmetric stall ticks, immune to stationary stops and non-oscillating on prolonged single-wheel freeze), and both devices + finite overrides are present. Preserved pre-ride `LowPressure` reminders and GPS-free `DualWheelTpmsEstimator` `FrontPuncture`/`RearPuncture` alerts (`DualWheelTpmsEstimator.kt` untouched at `358` LoC).
3. **Living Docs & SWE.3 Parity**: Promoted `REQ-SEN-040` (`v1.0.272`) & `TST-SEN-040` (`v1.0.129`) to `[Verified]`, synchronized `docs/requirements.md` & `docs/tests.md` (`v1.0.495`), and updated SWE.3 `docs/architecture/detailed_design/banal_service.md` (`v1.0.61`, documenting the deliberate simultaneous identical-rate both-tire trade-off).

---

## 2. Verification Results (Tier 1 Targeted + Static Analysis + Live Emulator Smoke)

| Check / Suite | Scope | Result |
| :--- | :--- | :---: |
| `IndirectTpmsEstimatorTest` (`@Tst("TST-SEN-040.8")` ×2) | Disjoint `500 m` block CUSUM (`770` ticks = `5,005 m` -> `10` evals, `0.41–0.50%` drift, jitter, `2.0%` single-block spike, genuine `1.2%`/`1.0%`/`0.85%` punctures, `breakSegment`/`resetPhase2Detector`/`resetSession`) | `25/25 PASS` |
| `ItpmsSessionCoordinatorResilienceTest` (`@Tst("TST-SEN-040.9")` ×2) | Dual-wheel locked suppression (`<= 4.5 s` FIFO lag & `processTelemetryTick`), `LowPressure` & GPS-free `RearPuncture` preservation, disconnect/missing-override/asymmetric `> 5`-tick freeze/stale `> 10 s`/`onTrackingStarted` fallback | `9/9 PASS` |
| Adjacent iTPMS Suites (`DualWheelTpmsEstimatorTest`, `BANALServiceRepositoryItpmsWiringTest`, `BANALServiceRepositoryMultiWheelTpmsTest`, `ItpmsLocationBridgeAndSyncTest`, `ItpmsCalibrationCarryOverStoreTest`, `PostWorkoutFinalizerItpmsTest`) | Regression across `REQ-SEN-030`/`034`/`036`/`037`/`038`/`039`/`040`/`041`/`049` | `59/59 PASS` |
| Build & Architecture Contracts (`ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`, `InterfaceSignatureDriftContractTest`) | LoC ceilings, `banal_service.md` SWE.3 parity, `IF-SWE-03` ABI stability | `22/22 PASS` |
| **Tier-1 Total** | **11 targeted/contract unit suites** | **`115/115 PASS`** |
| `:app:detekt` & `check_static_analysis_baselines.py --require-pmd --base-ref sprint/2026-12-24_03_Nacht` | Detekt `0` issues (`8168/8168`), Lint (`128/128`, `0` Recycle), PMD (`60/60`) | `PASS` |
| Live `emulator-5554` Smoke (`Pixel_8_Android_15`) | `:app:installPlayDebug` + cold `MainActivityWithNavigation` launch (`APP_PID=5518`, `CRASH_LOG=NONE`) | `PASS` |
| `python3 tools/verify_requirement_governance.py` | Full governance, `Q1`–`Q5`, Chesterton's Fence, shard/index parity | `PASS` |
