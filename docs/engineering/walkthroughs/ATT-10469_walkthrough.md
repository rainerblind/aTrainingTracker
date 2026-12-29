# Stage 5 Verification Walkthrough: ATT-10469 — Fix VehicleDrivingDetector One-Way RUN Ratchet & Single-Tick Footstrike Overwrite

**Ticket**: [ATT-10469](https://atrainingtracker.atlassian.net/browse/ATT-10469) (`3 SP`, `Bug`, `tier-a`, `severity-major`) | **Epic**: [ATT-166](https://atrainingtracker.atlassian.net/browse/ATT-166) | **Target Release**: `V5.0.0`  
**Branch**: `feature/ATT-10469` (off `sprint/2026-12-13_03_Nacht`, preserved intact for Stage 6 Cold Review) | **Gate 3**: `ATT-10530` (`Erledigt`)  
**Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-10469/`](../test_evidence/tickets/ATT-10469/) | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-13

---

## 1. Summary of Changes
1. **Footstrike-Latch Dwell & Cycling-Conflict Guard (`VehicleDrivingDetector.kt`, `REQ-FIL-059.6`)**:
   - Decoupled immediate candidate-dwell veto (`vetoed = true`, `clearCandidate()`, preserved on every footstrike tick for `TST-FIL-059.3`) from `establishedPreDriveSport = BSportType.RUN` mutation in `handleActiveHardwareOrFootstrikeVeto()` / `updateFootstrikeRunLatch()`.
   - Uses `-1L` inactive sentinel (`DWELL_INACTIVE_MS`) so the first qualifying non-cycling footstrike tick arms to `0L` without crediting any prior callback/Doze gap (`<= 5_000L` ms), requiring `>= 3_000L` ms continuous unpaused dwell normally (`>= 5_000L` ms when overriding `BIKE` in T2), skipping mutation on `isUserSportLocked == true` or cycling conflicts (`carriageMode.isCyclingMode()` or `establishedPreDriveSport == BIKE && sportContext == BIKE && !isRunningMode()`), and holding `bikeRecoveryFromRunMs` across cycling-conflicted footstrike blips.
   - Tightened `isActiveRunMotion()` so footstrike-free `RUN_*` carriage flickers while `sportContext == BSportType.BIKE` cannot overwrite `BIKE`.
2. **Bounded Corroborated `RUN -> BIKE` Recovery (`VehicleDrivingDetector.kt`, `REQ-FIL-059.7`)**:
   - Added `isCorroboratedBikeRecoveryTick()` + `advanceBikeRecoveryFromRun()` with `-1L -> 0L` first-tick arming and `RUN_TO_BIKE_RECOVERY_DWELL_MS = 30_000L` ms strictly gated on `establishedPreDriveSport == RUN`, `!isUserSportLocked`, `carriageMode.isCyclingMode()`, `sportContext == BSportType.BIKE`, `candidateStartAnchor == null`, and `speedMps in [1.5, computeRunSpeedCeilingMps())`. Pre-recovery ticks (`< 30 s`) delegate to `recordStopGapOrLowSpeed()` preserving exact pre-fix anchor/flag behavior; pause, `>= ceiling`, active candidate, or non-cycling ticks reset to `-1L`.
3. **Architecture, LoC & Non-Target Isolation (`REQ-PRO-114`, `REQ-PRO-129.2`)**:
   - `VehicleDrivingDetector.kt`: `687 / 690` LoC (cap `700 / 1,500`), `0` Detekt issues, `0` new compiler warnings, `0` public ABI / UI / string / DB changes.
   - Untouched (`0` diff): `PhoneCarriageClassifier.kt` (`1,434`, preserving `ATT-9855` T2), `KinematicSportTypeDiscriminator.kt` (`634`), `VehicleDrivingBridge.kt` (`268`), `PreDriveAnchorHistory.kt` (`287`), `BANALService.java` (`1,391`), `OfflineTelemetryReplayHarness.kt` (`1,415`).
   - Synced SWE.3 `docs/architecture/detailed_design/fusion_ekf.md` (`v1.0.39`), living specs `REQ-FIL-059` (`v1.0.236`) & `TST-FIL-059` (`v1.0.261`) -> `[Verified]`.

---

## 2. Verification Evidence (Tier-1 Targeted Scope — `87/87` PASS)
* **On-Device / Emulator Scope**: Non-UI pure-JVM odometry state-machine fix (`0` UI/Compose/Activity/Fragment/Manifest/resource/Service changes; APK install cleanly skipped per `stage5-verification/SKILL.md` §2).
* **Executed Command**: `./gradlew :app:testDebugUnitTest --rerun --tests "com.atrainingtracker.banalservice.odometry.VehicleDrivingDetectorTest" --tests "com.atrainingtracker.banalservice.VehicleDrivingBridgeAndServiceTest" --tests "com.atrainingtracker.banalservice.odometry.PhoneCarriageClassifierTest" --tests "com.atrainingtracker.banalservice.replay.OfflineTelemetryReplayHarnessTest.*tstFil059*" --tests "com.atrainingtracker.trainingtracker.build.ArchitectureConformanceContractTest" --tests "com.atrainingtracker.trainingtracker.build.DetailedDesignParityContractTest" --tests "com.atrainingtracker.trainingtracker.build.InterfaceSignatureDriftContractTest" :app:detekt`

| Verification Suite / Check | Result | Scope & Key Assertions Verified |
| :--- | :---: | :--- |
| `VehicleDrivingDetectorTest` | `17/17 PASS` | `TST-FIL-059.1`–`.3`, `.6`, `.7`, `TST-FIL-083.2`: single-tick & `5_000L`-ms-gap footstrike non-latch, T2 `5 s` latch, `30 s` post-arm `RUN -> BIKE` recovery (with cycling-conflicted blip hold), `< 30 s` pull-out & `11.1 m/s` coasting-flip `RUN_EXCEEDED_SPEED_CEILING` preservation, pause & user-lock resets. |
| `OfflineTelemetryReplayHarnessTest.*tstFil059*` | `3/3 PASS` | `TST-FIL-059.5` (run-to-car coasting flip + alpine `-6%` descent) & `TST-FIL-059.7` (synthetic `2026-12-12_083338` `0` events; real Pixel 10 `2026-12-12_083338.phone_raw.csv.gz` `STATE`-stripped `inferred=BIKE`, `BIKE_JERSEY_BACK=19.63%`, `0.0% RUN_*`, `vehicleDrivingDetectedCount=0`; real `2026-12-11_164256.phone_raw.csv.gz` walk-to-car `vehicleDrivingDetectedCount=1`). |
| `VehicleDrivingBridgeAndServiceTest` & `PhoneCarriageClassifierTest` | `3/3` & `42/42 PASS` | Bridge codec/service/dismissal parity (`TST-FIL-059.4`) & untouched classifier T2 / carriage parity. |
| `ArchitectureConformance` / `DetailedDesignParity` / `InterfaceSignatureDrift` | `16/16`, `3/3`, `3/3 PASS` | LoC ratchet (`687/690`), SWE.3 `fusion_ekf.md` parity, `0` public ABI drift. |
| `:app:detekt` & `tools/auto_gate.py --ticket ATT-10469 --tier tier-a --write-bundle --advance-jira` | `PASS` (`0` issues) | `0` Detekt violations, `0` compiler warnings on touched files, LoC budgets PASS, `verify_requirement_governance.py` (`REQ-PRO-161` `Q1`–`Q5`) PASS, SHA-256 evidence bundle archived in `docs/engineering/test_evidence/tickets/ATT-10469/`. |
