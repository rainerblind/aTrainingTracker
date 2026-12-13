# Living Test Specification: Tracking & Live Sensor Cockpit (Part 3 of 3)

**Document ID**: `DOC-TST-TRK-P3`  
**Version**: 1.0.1  
**Status**: Reviewed  
**Approver**: Pending PO Sign-Off  

**Domain**: `tracking_cockpit_part3`  
**Prefixes**: `CON`, `FIL`, `FUSION`, `SEN`, `TRK`, `WEA`  
**Scope**: Live sensor telemetry, Bluetooth/ANT+ connectivity, filtering, GPS/tracking lifecycle.  
**Total Tests**: 1

---

### TST-FIL-083: **Pocket Walking PDR, Self-Calibrated Speed Fusion & `WALKING_TRANSITION` Canopy Fallback Verification Suite (`ATT-10461`)** [Verified]
- **Target Release**: `V5.0.0` | **Jira**: `ATT-10461` | **Priority**: High | **Type**: Functional | **Verification Method**: Unit, Integration
- **Requirement(s)**: `REQ-FIL-083` (`REQ-FIL-083.1`–`REQ-FIL-083.4`)
- **Component**: `PocketWalkingPdrEstimator.kt`, `AttFusedHorizontalController.kt`, `AttFusedDevice.kt`, `CanopyHeadingRecoveryHelper.kt`, `SmartphoneImuCadenceEstimator.kt`, `VehicleDrivingDetector.kt`, `VehicleDrivingBridge.kt`, `BANALService.java`, `OfflineTelemetryReplayHarness.kt`
- **Test Methods (`@Tst("TST-FIL-083.*")`)**:
  - `PocketWalkingPdrEstimatorTest#testStrideZuptOutOfPocketMissingGyroCalibrationAndYawSmoothing_tstFil083_1`
  - `CanopyHeadingRecoveryHelperTest#testWalkingTransitionCanopyFallbackAndRestGating_tstFil083_2`
  - `AttFusedDeviceTest#testPocketWalkingPdrLiveWiringZuptBlackoutPublicationAndVehicleCyclingIsolation_tstFil083_2`
  - `SmartphoneImuCadenceEstimatorTest#testQuietStandingAndPreStationaryFidget_emitsZeroPhantomWaveformStrides_tstFil083_2`
  - `OfflineTelemetryReplayHarnessTest#replay_weihnachtsmarktPocketWalkingPdrAndCorpusBounds_tstFil083_3`
  - `PocketWalkingPdrEstimatorTest#testLifecycleZeroAllocationAndGovernanceContracts_tstFil083_4`
- **Test Description**:
  1. *Uniform-Grid (`50/100/200 Hz`) Pocket Walking Stride, Standstill ZUPT, Out-of-Pocket, Missing-Gyro, Bounded Speed Calibration & Stride-Window Yaw Smoothing (`TST-FIL-083.1` — `PocketWalkingPdrEstimatorTest`)*: Verify slow strolling (`30–50 strides/min`) & brisk walk detection without `STEP` across `50 Hz`, `100 Hz` ACC + `50 Hz` GYRO, and `200 Hz` IMU streams; strict standstill ZUPT (`hgyro_rms < 0.40 rad/s`, rejecting isolated fidgets); out-of-pocket handling (`|gravY| < 0.65`) suppressing thigh-swing false positives & calibration poisoning; missing-gyro ACC-only standstill/motion fallback; bounded online speed calibration strictly clamped `[0.15, 2.30] m/s` (rejecting noisy `acc > 10 m` chords); `50 Hz`-bucketed `1.25–1.50 s` stride-window yaw smoothing cancelling `±2.5 rad/s` wobble while preserving `90°` turns across `50–400 Hz`; cycling/vehicle suppression (incl. `0–18 s` pre-latch ramp-up); NaN/`onPauseResumed()`/`reset()`.
  2. *`WALKING_TRANSITION` Canopy Fallback, Live `AttFusedDevice` Blackout Tier-1 Publication, Lock-Free Vehicle Check & Quiet-Standing Stride Guard (`TST-FIL-083.2` — `CanopyHeadingRecoveryHelperTest`, `AttFusedDeviceTest`, `SmartphoneImuCadenceEstimatorTest`)*: Verify two-tier canopy fallback (Tier 1 `GNSS_FUSED` + Tier 2 `<= 50 m` + `>= 3 s` blackout Tier-1 consumption) activates in `WALKING_TRANSITION` strictly when pocket walking is confirmed and stays blocked when stationary/at-rest/indoor/wheel-stopped; verify live `AttFusedDevice.onFallbackFusedLocation()` publishes fused position/speed/distance via `onNewLocation(fusedCopy)` during `>= 3 s` raw-GNSS blackouts without re-recording `PhoneRawChannel.GNSS` or bypassing stationary/indoor pinning, while enforcing ZUPT pinning, degraded/outage PDR speed fusion, lock-free `VehicleDrivingBridge.isVehicleDrivingActive()` (both `BANALService` and non-`BANALService` contexts), cycling isolation, and `onPauseResumed()`/`reset()`; verify `SmartphoneImuCadenceEstimator` emits `0` phantom waveform strides during quiet standing AND pre-`STATIONARY` isolated fidget spikes with clean peak-history reset.
  3. *Weihnachtsmarkt Pocket PDR Corpus Benchmark & `#31`/`#47` Regression Guard (`TST-FIL-083.3` — `OfflineTelemetryReplayHarnessTest`)*: Verify always-on synthetic pocket walk + standstill drift + `90 s` underpass outage replay AND conditional `2026-12-11_164256.phone_raw.csv.gz` verification: standing drift `< 30 m`, Outage 1 `88..132 m` & Outage 3 `72..108 m` with `0` jumps `> 10 m`, Outage 2 `STATIONARY < 5.0 m`, workout total distance within `±8%` of `4,450–4,600 m` (`4,094..4,968 m`), plus `#31` (`2026-12-02_060348`) & `#47` (`2026-12-02_190618`) corpus bounds (`REQ-FIL-074.3`, `REQ-FIL-078`, `REQ-FIL-081`, `REQ-FIL-082`) green.
  4. *Lifecycle, Architecture, LoC, ABI & SWE.3 Contracts (`TST-FIL-083.4` — Unit & Build Contract Suites)*: Verify `PocketWalkingPdrEstimator.kt <= 450/1,500`, `AttFusedHorizontalController.kt <= 905/1,500`, `AttFusedDevice.kt <= 685/1,500`, `CanopyHeadingRecoveryHelper.kt <= 360/1,500`, `SmartphoneImuCadenceEstimator.kt <= 1,135/1,500`, `VehicleDrivingDetector.kt <= 605/700`, `VehicleDrivingBridge.kt <= 265/1,500`, `BANALService.java <= 1,330/1,500`, `OfflineTelemetryReplayHarness.kt <= 1,420`, `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`, `InterfaceSignatureDriftContractTest`, `:app:detekt` (`0` findings), `:app:pmdMain` (`0` new), and synced `fusion_ekf.md` (`Localization Parity: N/A - 0 string changes`).

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.0` | 2026-12-12 | Lane 2 Author (`ATT-10461`, `--as agent1`) | `ATT-10461` | Created continuation shard `tst_tracking_cockpit_part3.md` (keeping `part2` safely below 4,000-line cap) with Gate 3 Rev 1 `[Planned]` `TST-FIL-083` (`.1`–`.4`, symmetric with `REQ-FIL-083`, `6` planned `@Tst` methods incl. `SmartphoneImuCadenceEstimatorTest`). |
| `1.0.1` | 2026-12-13 | Lane 1 Author (`ATT-10461`, `--as agent1`) | `ATT-10461` | Promoted `TST-FIL-083` to `[Verified]` with 6 passing `@Tst("TST-FIL-083.*")` methods (`83/83 PASS` across 10 unit/contract/corpus suites) and evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10461/`). |
