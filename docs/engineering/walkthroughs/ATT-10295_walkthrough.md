# Stage 5 Verification Walkthrough: `ATT-10295`

**Ticket**: `ATT-10295` (`2 SP`, `tier-a`, `severity-major`, Bug) | **Target Release**: `V5.0.0` | **Requirements**: `REQ-SET-145` (`[Verified]`) | **Tests**: `TST-SET-146` (`[Verified]`) | **Gate 3**: `ATT-10343` (`GATE_PASSED`)
**Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-10295/`](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/docs/engineering/test_evidence/tickets/ATT-10295/evidence_summary.json)

## 1. Summary of Changes
1. **Sensor-Local DSP Spike Suppression in [`PolarLiveRunningCadenceEstimator.kt`](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/app/src/main/java/com/atrainingtracker/banalservice/devices/bluetooth_le/polar/PolarLiveRunningCadenceEstimator.kt)** (`494 -> 575 / 575` LoC, `<= 1,500` ceiling, `0` lines `> 120` chars, `0` new compiler/Detekt warnings):
   - **Stream-Fresh `GYRO` Helpers & `useAccSteps` Gate (`REQ-SET-145.1`)**: Added `isGyroStreamPresent(evalTsMs)` and `isGyroAbsentForFallback(evalTsMs)` (with `VERITY_STREAM_LEAD_GRACE_MS = 1,500 ms` startup grace), wired `evalTsMs` into `isGyroActive(evalTsMs)` and `estimateVerityCadenceFromAcf(evalTsMs)` so mid-run `GYRO` dropouts ignore stale `gyroVecRing` and fall back cleanly to live `ACC`, gated `useAccSteps` on `mode == Mode.H10_CHEST || isGyroAbsentForFallback(tMs)` (preventing stationary ACC taps under active quiet `GYRO` from leaking strides), and guarded `estimateH10CadenceFromAcf()` on `h10Ring.recentRms(MOTION_RMS_WINDOW) >= H10_MOTION_RMS_MG` (`30.0 mG`).
   - **Multi-Cycle `R(2T)` Periodicity & Verity Cold-Start Confirmation (`REQ-SET-145.2`)**: Added `hasSecondCyclePeriodicity()` validating `R(2T) >= 0.25` (within `±2` lags, `>= 20` overlap) via shared `findFundamentalLagResult` (`ImuCadenceDsp.kt` untouched), plus 2-window cold-start confirmation (`<= 8.0 spm`) when unlocking from `0.0` in `Mode.VERITY_SENSE_ARM`.
   - **Bounded Hold, Standstill Step Reset & Pending Startup Stride Buffering (`REQ-SET-145.3`)**: Capped consecutive ACF-miss hold at `MAX_ACF_HOLD_MISSES = 2` (bridging `<= 1.4 s` watch glances, dropping post-run fidgeting on 3rd miss), buffered unconfirmed startup Verity stride peaks (`<= 6`) in `pendingVerityStrides` with sequential `+1` flush on confirmation, and unified `reset()`/`triggerStandstillZero()` via `clearWindowAndCadenceState()` (resetting `h10StepCount`, peak timestamps, and pending state).
   - **Treadmill Invariance**: Pure sensor-local DSP with zero GPS speed or `PhoneCarriageMode` coupling (`REQ-SET-114` treadmill running with stationary smartphone preserved); `PolarOnlineStreamingBridge.kt` (`1,494 / 1,500` LoC) & `ImuCadenceDsp.kt` untouched.
2. **Comprehensive Unit & Real-Run Replay Tests in [`PolarLiveRunningCadenceEstimatorTest.kt`](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/app/src/test/java/com/atrainingtracker/banalservice/devices/bluetooth_le/polar/PolarLiveRunningCadenceEstimatorTest.kt)** (`+4` `@Tst("TST-SET-146", "TST-SET-146.x")` tests, all `5` `TST-SET-116` tests preserved).
3. **Living Docs & SWE.2 Sync**: Promoted `REQ-SET-145` (`docs/requirements/req_settings_profiles.md` v1.0.110) and `TST-SET-146` (`docs/tests/tst_settings_profiles.md` v1.0.111) to `[Verified]`, updated `docs/architecture.md` §3.4 (`v1.0.99`), and synchronized master indexes.

## 2. Real-Run Replay Evidence (`2026-12-07_173436.polar_raw.csv.gz`, `INW4J` `24825632` vs Polar H10 `250FA637`)
| Metric | Baseline (`ATT-8017`) | Fixed (`ATT-10295`) | Target (`REQ-SET-145`) | Verdict |
| :--- | :---: | :---: | :---: | :---: |
| Stop window `t = 2214..2260 s` non-zero Verity samples (`> 90 spm`) | `16` (`13`) | **`0`** (`0`) | `0` (`0`) | PASS |
| Stop window `t = 2214..2260 s` phantom Verity strides | `11` | **`0`** | `0` | PASS |
| Verity session max cadence (vs H10 true max `85.3 spm`) | `101.3 spm` | **`85.4 spm`** | `<= 88.0 spm` | PASS |
| Active-running Verity vs H10 agreement (`MAE` / `n`) | `0.390 spm` (`3,557`) | **`0.266 spm`** (`3,533`) | `<= 0.50 spm` (`n > 3,400`) | PASS |

## 3. Tier-1 Targeted Verification Matrix (`--verify-warm` @ `e26618da`, Non-UI Backend DSP)
- **Test Scope** (`Tier 1 targeted: 6 JVM & Contract suites + :app:detekt`, `0` fail, `0` err, `0` skip):
  - `PolarLiveRunningCadenceEstimatorTest`: **`9/9 PASS`** (5 existing `TST-SET-116` + 4 new `@Tst("TST-SET-146", "TST-SET-146.1..4")` incl. real `2026-12-07_173436` replay)
  - `PolarOnlineStreamingBridgeTest`: **`81/81 PASS`** | `PolarDualImuBoundedHeapStressTest`: **`1/1 PASS`**
  - `ArchitectureConformanceContractTest`: **`14/14 PASS`** | `DetailedDesignParityContractTest`: **`3/3 PASS`** | `InterfaceSignatureDriftContractTest`: **`3/3 PASS`**
  - **Total**: **`111/111 PASS`** + **`:app:detekt` PASS (`0` issues)** + **`verify_requirement_governance.py` PASS**.
- **Localization Parity**: `N/A - 0 string changes` (`0` edits to `res/values*/strings*.xml`).
- **On-Device / Emulator Check**: Non-UI pure-JVM DSP change (verified via `agent_emulator.py check-install-required`); Stage 5 emulator install skipped per `stage5-verification/SKILL.md` §2.
- **Branch State**: Committed cleanly on `feature/ATT-10295` (NOT merged onto `sprint/2026-12-09_01_Früh` prior to Stage 6 Cold Review `PASS`).
