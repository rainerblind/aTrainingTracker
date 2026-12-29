# Stage 5: Verification & Walkthrough - ATT-10383: Polar H10 Offline RR Backfill PMD Quiescence, Decoupled Fetch Budget & Bounded PFTP Error 303 Recovery

**Ticket**: `ATT-10383` (`5 SP`, `Bug`, `tier-a`, `severity-major`) | **Parent Epic**: `ATT-5910` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-10_02_Spät` (carryover from `2026-12-10_01_Früh`; rebased onto `ATT-10359` @ `440ed21a`) | **Branch**: `feature/ATT-10383` | **Gate 3**: `ATT-10418` (`PASS`)  
**Requirement Mapping**: `REQ-SET-148` (`REQ-SET-148.1`–`.4`, `[Verified]`) | **Test Mapping**: `TST-SET-148` (`TST-SET-148.1`–`.4`, `[Verified]`) | **Date**: 2026-12-10 (Bounce 2/5 Heal: removed redundant `?.` in `PolarPmdStreamCoordinator.isNonRecoverableError()`, `0` compiler warnings)  
**Evidence Bundle**: `docs/engineering/test_evidence/tickets/ATT-10383/`

---

## 1. Implementation Summary (incl. Stage 6 Bounce 1/5 Heal)
* **`PolarPmdStreamCoordinator.kt` (`829 / 835` LoC) & `PolarOnlineStreamingBridge.kt` (`1,488 / 1,490` LoC) — `REQ-SET-148.1`**:
  * Added `YieldPauseResult`, `launchYieldAwarePmdStream()`, `pausePmdSlotsForYield()`, `deferredForYieldSlots` (`slotLock L3`), `toPmdTypes()`, and `stopStreamingQuietly()` in `PolarPmdStreamCoordinator.kt`, keeping `PolarOnlineStreamingBridge.kt` at `1,488 / 1,490` LoC (preserving `ATT-10359` `mGroundContactBalanceSensor` 100%) with `0` edits to `PolarVeritySenseOfflineController.kt` or `PolarOfflineGattCoordinator.kt`.
  * `pauseForOfflineSync()` atomically cancels active PMD collectors (`ACC`, and Verity `GYRO`/`PPI`) and in-flight renegotiations, releases `ACC_OWNER_ONLINE` under `slotLock (L3) -> accLock (L4) -> aliasLock (L5)`, and calls `api.stopStreaming()` strictly outside all locks and strictly for `activeSlotsStopped` (preventing duplicate `stopStreaming()` deadlocks) without disturbing live 1 Hz `HR` (`0x2A37`) or sibling Polar sensors.
  * **Bounce 1/5 Finding 1 Heal**: Added explicit `isOfflineYielded: () -> Boolean = { false }` on `collectPmdWithAlreadyInStateRecovery()` (wired to `::isOfflineGattYielded` in `startAccCollection`, `startGyroCollection`, `startPpiCollection`) so returning on yield-exit after `streamFactory()` ran (e.g., `ERROR_ALREADY_IN_STATE` or post-start exit during the `acquireOfflineGattYieldLease -> pauseForOfflineSync` race) invokes `stopStreamingQuietly()` once outside locks while connected (`0` retries, `0` false `PolarPmdStreamWarning`), while non-yield `shouldContinue` aborts preserve `REQ-HRV-053` (`TST-HRV-053.2`).
  * Closed the mid-yield lost-resume race (`launchYieldAwarePmdStream` `finally` deferral), gated `forceStopFirmwarePpi` on `!isOfflineGattYielded()`, migrated `onAccRenegotiationAborted()`, and added demand-gated + rising-demand resume (`resumeAfterOfflineSync()`, `onLiveConsumerDemandChanged(true)`, and `onTrackingModeChangedForLifecycle()` ahead of `isBridgeInactiveForLifecycle()`).
* **`PolarSyncOutcome.kt` (`174 / 175` LoC) & `PolarH10OfflineController.kt` (`1,377 / 1,380` LoC) — `REQ-SET-148.2`–`.4`**:
  * Added `PFTP_ERROR_AIR_PACKET_LOST = 303` and `PolarSyncFailureClassifier.isRecoverablePftpSequenceError()` scanning cause chains (`<= 16` depth) for `PftpResponseError(303)` / `"Air packet lost"`.
  * Decoupled timeout budgets (`STOP_CONNECTION_TIMEOUT_MS = 5_000L`, `PENDING_CONNECTION_TIMEOUT_MS = 30_000L`, `FEATURE_READY_TIMEOUT_MS = 20_000L`, `FETCH_EXERCISE_TIMEOUT_MS = 120_000L`, `PFTP_CLEANUP_TIMEOUT_MS = 30_000L`, `PMD_STOP_SETTLE_DELAY_MS = 150L`, `PFTP_RECONNECT_SETTLE_DELAY_MS = 500L`) and separated Phase 1 (BLE/PFTP fetch inside yield lease), Phase 2 (atomic SQLite commit + `clearPolarSyncPending` outside BLE timeout & after yield release), Phase 3a (post-commit bounded `removeExercise()` reusing connected managed sessions), and Phase 3b (HRV/physiology recompute, `refreshWorkout`, `ExportManager` outside timeout/yield).
  * **Bounce 1/5 Findings 2 & 3 Heal**: Added `currentCoroutineContext().ensureActive()` in `cleanupCommittedExercisesOnStrap()` `catch (t: Throwable)` so `BDBleApiImpl`-wrapped parent `CancellationException` propagates cleanly; parameterized `connectTimeoutMs` on `cleanupCommittedExercisesOnStrap()` so `syncPendingWorkoutResult()` honors `minOf(pendingConnectionTimeoutMs, cleanupTimeoutMs)` for cold non-bridge Aftermath reconnects while `stopAndBackfillWorkoutResult()` keeps `stopConnectionTimeoutMs` (`5_000L`).
  * Added bounded `MAX_PFTP_RECOVERY_ATTEMPTS = 1` clean disconnect-reconnect recovery for `Error: 303` (`requestRecordingStatus`/`listExercises`/`fetchExercise`) and stalled `syncPendingWorkoutResult()` fetches without premature `removeExercise()`, wrapped `TimeoutCancellationException` + `ensureActive()` handling, armed-token safety, and unchanged zero-gap fast path (`needsBackfill == false`).
* **Living Docs & Contracts**: Updated `my_btle_device.md` (`v1.0.30`), `SYSREQ-DEX-007` (`docs/system/*.md`), `REQ-SET-148` (`v1.0.123`) & `TST-SET-148` (`v1.0.126`) `[Verified]`, and synchronized `docs/requirements.md` & `docs/tests.md`. Zero UI, `strings*.xml` (`N/A - 0 string changes`), or SQLite schema changes.

---

## 2. Verification & Evidence (`TST-SET-148.1`–`.4`)
* **Machine-Generated Evidence Bundle**: `docs/engineering/test_evidence/tickets/ATT-10383/` (generated via `python3 tools/auto_gate.py --ticket ATT-10383 --tier tier-a --base-ref sprint/2026-12-10_02_Spät --write-bundle --advance-jira`).
* **Tier 1 Targeted Polar Suites (Bounce 1/5 Re-Run: `148/148 PASS`, `0` failures/errors/skipped, `0` compiler warnings on all 4 modified Polar `.kt` files; full dependent suite JUnit summary archived in `docs/engineering/test_evidence/tickets/ATT-10383/junit_summary.json`)**:

| Suite / Check | Result | Verified Scope |
| :--- | :---: | :--- |
| `PolarPmdStreamCoordinatorTest` | `18/18 PASS` | `TST-SET-148.1`: `activeSlotsStopped`-only stop, lost-resume race, Bounce 1 yield-exit `stopStreaming()` on `ERROR_ALREADY_IN_STATE` & post-start exit (`0` retries/warnings), `TST-HRV-053.2` preserved |
| `PolarOnlineStreamingBridgeTest` | `84/84 PASS` | `TST-SET-148.1` & `ATT-10359`: H10 200 Hz `ACC` & Verity `ACC`/`GYRO`/`PPI` yield pause/demand-gated/rising-demand resume, `forceStopFirmwarePpi` skipped mid-yield, `TST-SET-124.2` aligned |
| `PolarH10OfflineControllerTest` | `38/38 PASS` | `TST-SET-148.2`–`.4`: decoupled `120 s` fetch / `30 s` cleanup, post-yield SQLite/HRV/export, Bounce 1 cold Aftermath Phase 3a `pendingConnectionTimeoutMs` vs `5 s` stop cap, bounded `Error: 303` / stalled-link reconnect, wrapped parent cancel propagation in `removeExercise()` & `fetchExercise()`, zero-gap fast path |
| `PolarRetrySyncCoordinatorTest` | `8/8 PASS` | `TST-SET-148.3`: `PolarSyncFailureClassifier.isRecoverablePftpSequenceError(303)` direct & wrapped cause chains |
| Contract, Detekt & Governance (`auto_gate.py`) | `PASS` | `ArchitectureConformance`, `InterfaceSignatureDrift`, `DetailedDesignParity`, `SystemArchitectureDesign`, `SystemDataExchangeRequirements`, `:app:detekt` (`0` issues), `verify_requirement_governance.py` |

* **Emulator Runtime Smoke Check (`Rule 9.3` / `Rule 8.5`, `INSTALL_REQUIRED=true` for `banalservice` runtime files)**:
  * Installed `:app:installDebug` on `emulator-5554` (`Pixel_8_Android_15`) inside `python3 tools/agent_emulator.py exec --ensure -- ...`, cold-launched `com.atrainingtracker.debug/com.atrainingtracker.trainingtracker.activities.MainActivityWithNavigation` (`Status: ok`, `APP_PID=4206`), verified empty crash buffer & `CLEAN_LOGCAT`, and visually inspected `/tmp/stage5_ATT-10383_smoke.png` via `read_file`.

---

## 3. Acceptance Criteria Sign-Off
* **AC-1 (`REQ-SET-148.1` / `TST-SET-148.1`)**: PASS — Live PMD `ACC`/`GYRO`/`PPI` cancelled & `stopStreaming()` invoked outside locks (incl. yield-exit race in `collectPmdWithAlreadyInStateRecovery`) with `0` false warnings; demand-gated & rising-demand resume verified.
* **AC-2 (`REQ-SET-148.2` / `TST-SET-148.2`)**: PASS — Dedicated `120_000L` ms `fetchExercise()` timeout & parameterized Phase 3a connect timeout (`pendingConnectionTimeoutMs` vs `5 s` stop cap); SQLite patching, HRV/physiology recompute, and `ExportManager` run outside BLE timeout after yield release.
* **AC-3 (`REQ-SET-148.3` / `TST-SET-148.3`)**: PASS — `Error: 303` and stalled pending fetches trigger `<= 1` clean disconnect-reconnect recovery without premature `removeExercise()`; flash cleanup executes strictly after SQLite commit & `clearPolarSyncPending`.
* **AC-4 (`REQ-SET-148.4` / `TST-SET-148.4`)**: PASS — Wrapped `TimeoutCancellationException` & wrapped parent `CancellationException` (incl. Phase 3a `removeExercise()`) handled via `ensureActive()`, `polarSyncPending = 1`, flash & armed token intact, and zero-gap fast path unchanged.
