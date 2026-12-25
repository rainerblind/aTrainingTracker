# Stage 5 Walkthrough: `ATT-10887`

**Ticket**: `ATT-10887` (`3 SP`, `Bug`, `tier-a`, `severity-major`, Epic `ATT-166`) | **Target Release**: `V5.0.0` | **Branch**: `feature/ATT-10887`  
**Requirements**: `REQ-FIL-101` (`.1`–`.3`, `[Verified]`) | **Tests**: `TST-FIL-101` (`.1`–`.3`, `[Verified]`)  
**Evidence Bundle**: `docs/engineering/test_evidence/tickets/ATT-10887/` | **Localization Parity**: `N/A - 0 string changes`

## 1. Summary of Implemented Changes
- **Unified Monotonic Nanosecond Normalizer (`REQ-FIL-101.1`, `AttFusedTimestampNormalizer.kt`, `345 / 360` LoC)**: Added `currentMonotonicNs()`, `resolveSensorEventTimestampNs()`, and `resolveLocationTimestampNs()` preserving sub-ms `CLOCK_BOOTTIME` nanosecond timestamps and divergent `> 5 s` OEM HAL offsets under leaf `lock`, with plain-JVM `!hasPlatformMono` synthetic `< UNIX_EPOCH_MS_FLOOR` timeline coherence (`usesSyntheticClockOnJvm`, including wall-clock `evalTime` protection in `resolveWheelTimestampMs()`).
- **Single Monotonic Watermark & Atomic Pause-Freeze Guard (`REQ-FIL-101.1`–`.2`, `KinematicDistanceIntegrator.kt`, `274 / 275` LoC)**: Replaced one-shot `lastStepWasLocationTail` with single monotonic nanosecond watermark `lastIntegratedEpochNs` and preserved `pauseFreezeEpochNs` (cleared only by `reset()`) plus atomic `@Synchronized` `wasPaused` resume-edge latch (`max(epochNs, resumeFloorNs)`), exact-equality `advanceToLocationEpochNs` post-resume anchor (preserving gyro-free 1st second), and backward-compatible millisecond overloads (`REQ-FIL-074`, `REQ-FIL-099`, `REQ-FIL-081` preserved).
- **Controller, Device, Replay & SWE.3 Wiring (`REQ-FIL-101.1`–`.3`, `REQ-PRO-114`)**: Wired single-lock `eventEpochNs` dispatch in `AttFusedDevice.kt` (`758 / 762` LoC) + `AttFusedDeviceHardwareHelper.kt` (`558 / 560` LoC), added `!isDistanceAccumulationPaused()` guard in `onEmitKinematicDistance()`, wired nanosecond epochs & pause-guarded `consumePendingKinematicDistance()` / `onTrackingModeChanged()` / `onPauseResumed()` in `AttFusedHorizontalController.kt` (`1,084 / 1,085` LoC), aligned `OfflineTelemetryReplayHarness.kt` to nanosecond `tRelNs`/`lastGyroNs`, and synced `docs/architecture/detailed_design/fusion_ekf.md` (`v1.0.73`).

## 2. Acceptance Criteria Verification Matrix
| AC | Requirement / Test | Verification Result |
| :--- | :--- | :--- |
| **AC1** (Single monotonic clock domain / zero tail overlap `±0.1%`) | `REQ-FIL-101.1` / `TST-FIL-101.1`, `TST-FIL-101.3` | **PASS** — `KinematicDistanceIntegratorTest` (`100 Hz` & `100.7 Hz` bursts `1..10`, `±20 ms` leading/lagging GNSS, duplicate burst rejection), `AttFusedTimestampNormalizerTest`, and end-to-end `AttFusedDeviceTest` verify `|integratedDist - v*T| / (v*T) < 0.001`. |
| **AC2** (Zero pause-boundary creep across auto-pause & manual pause) | `REQ-FIL-101.2` / `TST-FIL-101.2` | **PASS** — `KinematicDistanceIntegratorTest` (`7` consecutive pause/resume cycles, stale FIFO bursts, straddling clip, gyro-free exact-equality anchor) and `AttFusedDeviceTest` (async `TRACKING_STATE_CHANGED` lag + manual `PAUSED -> TRACKING`) verify `0.0 m` phantom creep. |
| **AC3** (Full regression & new deterministic burst/tail tests) | `REQ-FIL-101.3` / `TST-FIL-101.3` | **PASS** — `178/178` Tier-1 targeted tests PASS across `14` odometry, normalizer, device, replay corpus, and architecture contract suites (`0` failures, `0` new compiler warnings). |

## 3. Verification & Governance Evidence
- **Gate 3 Code Lock (`Rule 4.1`)**: `python3 tools/jira_util.py check-gate ATT-10913` -> `GATE_PASSED` (exit `0`).
- **Tier-1 Targeted Unit, Integration, Replay & Contract Suites (`178 / 178 PASS`, `0` failures; scope: modified & adjacent `banalservice.odometry`, `banalservice.devices`, `banalservice.replay`, `trainingtracker.build`)**:
  - `KinematicDistanceIntegratorTest` (`8/8`), `AttFusedTimestampNormalizerTest` (`5/5`), `AttFusedDeviceTest` (`39/39`), `AttFusedDeviceHardwareHelperTest` (`2/2`), `DeviceManagerAttFusedLifecycleTest` (`5/5`), `AttFusedColdStartHelperTest` (`5/5`)
  - `DirectedGnssBaselineEstimatorTest` (`5/5`), `UnicycleOdometryEkfTest` (`27/27`), `WheelSpeedFreshnessTrackerTest` (`7/7`), `FootPodSpeedFreshnessTrackerTest` (`4/4`), `OfflineTelemetryReplayHarnessTest` (`49/49`)
  - `ArchitectureConformanceContractTest` (`16/16`), `DetailedDesignParityContractTest` (`3/3`), `InterfaceSignatureDriftContractTest` (`3/3`)
- **Live Emulator Runtime Smoke (`agent_emulator.py check-install-required` -> `INSTALL_REQUIRED=true`, 5 `banalservice` runtime files)**: Deployed `:app:installPlayDebug` on `emulator-5554` (`Pixel_8_Android_15`) via `agent_emulator.py exec --ensure`, launched `com.atrainingtracker.debug/...MainActivityWithNavigation` (`APP_PID=4602`, `CRASH_LOG=NONE`; `0` UI/string changes).
- **Governance & Automated Gate**: `verify_requirement_governance.py --sync-indexes` & `verify_requirement_governance.py` EXIT `0`; `tools/auto_gate.py --ticket ATT-10887 --tier tier-a --base-ref sprint/2026-12-24_02_Spät --write-bundle --advance-jira` PASS (`Final Review (Agent)`).
