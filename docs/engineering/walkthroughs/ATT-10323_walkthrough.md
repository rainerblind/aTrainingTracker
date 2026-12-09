# Stage 5 Walkthrough: ATT-10323 - Prevent Auto-Pause Split-Brain Deadlock & Immediate Moving-Wheel Startup Unpinning

**Ticket**: [ATT-10323](https://atrainingtracker.atlassian.net/browse/ATT-10323) | **Parent Epic**: [ATT-235](https://atrainingtracker.atlassian.net/browse/ATT-235) (*Crash-Free Resilience*) | **Risk Tier**: `tier-a` (`3 SP`, `Bug`, `severity-critical`)  
**Target Release**: `V5.0.0` | **Active Sprint**: `2026-12-09_01_Früh` (Sprint 522) | **Branch**: `feature/ATT-10323` | **Gate 3**: `ATT-10344` (`Erledigt`)  
**Requirements & Tests**: `REQ-STB-050` (`.1`–`.3`) `[Verified]` $\leftrightarrow$ `TST-STB-050` (`.1`–`.3`) `[Verified]` | **Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-10323/`](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/docs/engineering/test_evidence/tickets/ATT-10323/evidence_summary.json)

---

## 1. Delivered Changes & LoC Budget Verification
| File | Final LoC | Gate 3 Cap | Summary |
| :--- | :---: | :---: | :--- |
| `tracker/autopause/AutoPauseBroadcastCoordinator.kt` | `100` | `<= 100 / 1,500` | New pure-JVM single-leaf-lock generation coordinator (`onPauseBroadcastQueued`, `tryAcquirePauseBroadcastDispatch`, `onPauseBroadcastFailed`, `onAutoResumeTriggered`, `reconcileBeforeTick`, `invalidatePendingPause`) |
| `tracker/TrackerService.java` | `3,178` | `<= 3,180 / 3,220` | Wired `mAutoPauseCoordinator` across `evaluateAutoPauseTick`, hoisted `triggerResume` dispatch, `!mIsStopping`-guarded `mDbExecutor` `REQUEST_PAUSE_TRACKING` dispatch + failure callback, `notifyManualResume`, `onStartCommand`, and `stopTrackingControllersAndTransientState` |
| `banalservice/odometry/WheelSpeedFreshnessTracker.kt` | `289` | `<= 295 / 1,500` | Exposed `maxFreshWheelSpeedMps` in `WheelFreshnessState` across all active freshly moving wheel slots |
| `banalservice/odometry/AttFusedColdStartHelper.kt` | `315` | `<= 320 / 1,500` | Added `MIN_IMMEDIATE_WHEEL_RELEASE_SPEED_MPS = 1.5` & `@JvmOverloads freshWheelSpeedMps` for Tick-1 pin release on `>= 1.5 m/s` wheel motion while preserving `>= 2`-fix nudge & indoor anti-oscillation guards |
| `banalservice/devices/AttFusedHorizontalController.kt` | `850` | `<= 850 / 850` | Forwarded `maxFreshWheelSpeedMps` into `coldStartHelper.evaluateStep(...)` and exposed `isFreshWheelMovingFast` on `LocationFusionResult` |
| `banalservice/devices/AttFusedDevice.kt` | `634` | `<= 640 / 1,500` | Wired `@Volatile mHasFreshMovingWheel` + `hasFreshMovingExternalWheel()` override + reset on `onAccumulatorsReset()` / `shutDown()` |
| `banalservice/devices/SpeedAndLocationDevice_ATTFused.kt` | `508` | `<= 515 / 1,500` | Mirrored `@Volatile mHasFreshMovingWheel` + `hasFreshMovingExternalWheel()` + lifecycle reset for legacy shim parity |
| `banalservice/devices/SpeedAndLocationDevice.java` | `921` | `<= 930 / 1,500` | Added `hasFreshMovingExternalWheel()` hook (`effectiveAccelAtRest`), kept `mIsIndoorMode`/`extStationary`/no-wheel `accelAtRest` unbypassable, and exempted `wasPinned && trustsFusedLocationSpeed()` from `(0 + speed) / 2` unpin halving |
| `docs/architecture/detailed_design/tracker_service.md` & `fusion_ekf.md` | — | `REQ-PRO-114` | Updated SWE.3 collaborators, threading/resource sections, LoC counts, test traceability, and Change History (`v1.0.28` / `v1.0.23`) |

---

## 2. Verification Evidence (Tier-1 Targeted Suites + Static Analysis)
- **Tier-1 Targeted Gradle Suites (`161/161 PASS`, `0` fail, `0` err, `0` skip, `--rerun` via `--verify-warm`)**:
  - `AutoPauseBroadcastCoordinatorTest` (`2/2`, `@Tst("TST-STB-050.1")`, `@Tst("TST-STB-050.2")`)
  - `TrackerServiceStateMachineCharacterisationTest` (`11/11`, `@Tst("TST-STB-050.1")`, `@Tst("TST-STB-050.2")`)
  - `AutoPauseManagerTest` (`31/31`), `ClockTrackerSynchronizationTest` (`8/8`)
  - `WheelSpeedFreshnessTrackerTest` (`4/4`, `@Tst("TST-STB-050.3")`), `AttFusedColdStartHelperTest` (`5/5`, `@Tst("TST-STB-050.3")`)
  - `AttFusedDeviceTest` (`17/17`, `@Tst("TST-STB-050.3")`), `SpeedAndLocationDevice_ATTFusedTest` (`51/51`, `@Tst("TST-STB-050.3")`)
  - `SpeedAndLocationDeviceIndoorAndRestCouplingTest` (`12/12`, `@Tst("TST-STB-050.3")`)
  - `ArchitectureConformanceContractTest` (`14/14`), `DetailedDesignParityContractTest` (`3/3`), `InterfaceSignatureDriftContractTest` (`3/3`)
- **Static Analysis & Governance**: `:app:pmdMain` (`0` new violations), `:app:detekt` (`0` findings across touched files), `verify_requirement_governance.py` (`exit 0`, 100% parity), `tools/auto_gate.py --ticket ATT-10323 --tier tier-a --write-bundle` (`PASS`, SHA-256 manifest verified).
- **Runtime / Emulator Scope (`Rule 3.3`)**: `check-install-required` reports `INSTALL_REQUIRED=true` (8 Android service/odometry runtime files, `0` UI/string changes); live `emulator-5554` verification runs during Stage 6 Cold Review.

---

## 3. Acceptance Criteria Sign-Off
| Criterion | Verification Method & Evidence | Verdict |
| :--- | :--- | :---: |
| **AC-1 (Zero Split-Brain Under Delayed `mDbExecutor`)** | `AutoPauseBroadcastCoordinatorTest.delayedPauseBroadcast_suppressesFalseManualResumeAndCancelsWhenStale`, `TrackerServiceStateMachineCharacterisationTest.testDelayedDbExecutorAutoPauseBroadcast_preventsSplitBrainAndCancelsStalePause` | **MET** |
| **AC-2 (Bidirectional Self-Healing & Symmetric Resume Grace)** | `AutoPauseBroadcastCoordinatorTest.externalDesyncSelfHeals_symmetricResumeGraceAvoidsDuplicate_andIdleManualResumePreserved`, `TrackerServiceStateMachineCharacterisationTest.testExternalAutoPauseDesync_selfHealsAndEmitsResume_withSymmetricResumeGrace` | **MET** |
| **AC-3 (Immediate Moving-Wheel Cold-Start Unpinning & Preserved Vetoes)** | `WheelSpeedFreshnessTrackerTest`, `AttFusedColdStartHelperTest`, `AttFusedDeviceTest.freshBleWheelSpeed_unpinsColdStartOnTick1WithUnhalvedSpeed_evenUnder23mAccAndAccelRest`, `SpeedAndLocationDevice_ATTFusedTest.legacyShim_freshBleWheelSpeed_unpinsColdStartOnTick1WithUnhalvedSpeed`, `SpeedAndLocationDeviceIndoorAndRestCouplingTest` | **MET** |
