# Stage 5 Walkthrough: `ATT-10387` — Lower ATT Fused Step Length `MIN_SPEED_MPS` from `1.2` to `1.0 m/s`

**Ticket**: `ATT-10387` (`1 SP`, `tier-a`, Verbesserung) | **Target Release**: `V5.0.0` | **Gate 3 Subtask**: `ATT-10416` (`GATE_PASSED`)
**Requirements**: `REQ-FIL-075` (`REQ-FIL-075.1` `[Verified]`) | **Tests**: `TST-FIL-075` (`TST-FIL-075.1`, `TST-FIL-075.3`, `TST-FIL-075.4` `[Verified]`)
**Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-10387/`](../test_evidence/tickets/ATT-10387/evidence_summary.json)

## 1. Summary of Changes
- **Single Source of Truth Threshold (`AttFusedStepLengthEstimator.kt`, `171 / 1,500` LoC)**: Lowered `AttFusedStepLengthEstimator.MIN_SPEED_MPS` (`:60`) from `1.2` to `1.0` m/s (`3.6 km/h`) while preserving all orthogonal guards (`BSportType.RUN`, `!isStationary`, `STEPS_PER_STRIDE = 2.0`, `MIN_CADENCE_STRIDES_PER_MIN = 65.0` / `130.0 spm`, `MIN_STEP_LENGTH_M = 0.40`, `MAX_STEP_LENGTH_M = 2.50`, `SMOOTHING_WINDOW_SIZE = 3`, immediate ring reset on suppression).
- **Automatic Live & Post-Workout ERTS Parity**: Live `AttFusedStepLengthController` (`AttFusedDevice` & legacy `SpeedAndLocationDevice_ATTFused`) and post-workout `ErtsRunningDynamicsRecomputer.kt:139` both delegate directly to `AttFusedStepLengthEstimator.MIN_SPEED_MPS` (`0` duplicated literals, `0` edits required in callers or unrelated `1.2 m/s` thresholds).
- **SWE.3 Living Detailed Design & Living Specs**: Synced [`fusion_ekf.md`](../../architecture/detailed_design/fusion_ekf.md) (`v1.0.27`), promoted `REQ-FIL-075` ([`req_tracking_cockpit_part3.md`](../../requirements/req_tracking_cockpit_part3.md) `v1.0.202`) & `TST-FIL-075` ([`tst_tracking_cockpit_part2.md`](../../tests/tst_tracking_cockpit_part2.md) `v1.0.220`) to `[Verified]`, and synchronized master indexes (`docs/requirements.md`, `docs/tests.md`). Zero UI, string (`values*/strings*.xml`), or SQLite schema changes.

## 2. Verification Results (Tier 1 Targeted & Contract Scope)
- **Gradle Tier 1 Targeted & Contract Suites (`--rerun`, `139/139` PASS across `9` suites, `0` failures, `0` errors, `0` skipped, `0` compiler warnings on modified files)**:
  | Test Class | Passed | Verified Coverage (`@Tst`) |
  | :--- | :---: | :--- |
  | `AttFusedStepLengthEstimatorTest` | `4/4` | `TST-FIL-075.1`: `1.08 m/s @ 77.5 rpm` (`0.4181 m` + `VR`), exact `1.00 m/s @ 75.0 rpm` (`0.4000 m`), `1.00 m/s @ 77.5 rpm` (`0.387 m < 0.40 m -> null`), `0.99 m/s @ 70.0 rpm` (`raw SL = 0.424 m` isolating `MIN_SPEED_MPS`) & `0.95 m/s` suppression + ring reset, live vs `recomputeBatch` parity |
  | `AttFusedStepLengthControllerTest` | `5/5` | `TST-FIL-075.1`/`.2`: live `AttFusedDevice.stepLengthController` emits `SL`/`VR` across `1.06–1.19 m/s` matching `recomputeBatch` 1:1 and unregisters cleanly at `0.99` / `0.95 m/s` |
  | `ErtsRunningDynamicsRecomputerTest` | `8/8` | `TST-FIL-075.3`: post-workout ERTS `1.08 m/s @ 77.5 rpm` uphill lap matches live estimator 1:1 across `WorkoutSamples.db`/`WorkoutSummaries.db`/`Laps.db`; `0.90 m/s @ 66.0 rpm` slow lap suppresses & clears stale `Laps.db` RD |
  | `AttFusedDeviceTest` | `18/18` | Unified 3D `AttFusedDevice` lifecycle & horizontal/vertical regression |
  | `SpeedAndLocationDevice_ATTFusedTest` | `53/53` | Legacy `ATT_FUSED` shim & odometry regression |
  | `ErtsPostWorkoutRecomputerTest` | `30/30` | End-to-end ERTS recomputation & summary persistence regression |
  | `ArchitectureConformanceContractTest` | `15/15` | LoC budgets, package boundaries, zero `.ui.*` in `database/` |
  | `InterfaceSignatureDriftContractTest` | `3/3` | Public API / ABI contract stability |
  | `DetailedDesignParityContractTest` | `3/3` | SWE.3 `fusion_ekf.md` `v1.0.27` parity (`REQ-PRO-114`) |
- **Static Analysis & Governance**:
  - `:app:detekt`: `PASS` (`0` findings on modified Kotlin files).
  - `python3 tools/verify_requirement_governance.py`: `PASS` (`100%` index parity, Chesterton's Fence audit `PASS`).
  - `python3 tools/auto_gate.py --ticket ATT-10387 --tier tier-a --base-ref sprint/2026-12-10_01_Früh --write-bundle --advance-jira --as agent1`: `PASS` (`docs/engineering/test_evidence/tickets/ATT-10387/manifest.json`).
  - On-device emulator check: `agent_emulator.py check-install-required` reported `INSTALL_REQUIRED=true` (`AttFusedStepLengthEstimator.kt [android_ui_or_runtime_package]`); pure-Kotlin estimator constant change with zero UI/Compose/resource edits (Stage 5 backend verification via Tier 1 unit/integration/contract suites; Stage 6 Cold Review handles live `emulator-5554` smoke per `Rule 3.3`).

## 3. Acceptance Criteria Sign-Off
| Criterion | Verdict | Evidence |
| :--- | :---: | :--- |
| AC-1: Steep uphill jogging continuity (`1.00..1.19 m/s`, `>= 130 spm`) | `PASS` | `AttFusedStepLengthEstimatorTest#testSteepUphillJoggingBoundary_*`, `AttFusedStepLengthControllerTest#testSteepUphillJoggingLiveController_*` |
| AC-2: Low-speed `< 1.0 m/s`, walking `< 65 rpm`, stationary & `< 0.40 m` guards + ring reset | `PASS` | `AttFusedStepLengthEstimatorTest#testNonRunWalkStopOutOfRangeGuards_*` (`0.99 m/s @ 70.0 rpm` isolates `MIN_SPEED_MPS`), `testSteepUphillJoggingBoundary_*` |
| AC-3: Live + post-workout ERTS parity | `PASS` | `AttFusedStepLengthControllerTest#testSteepUphillJoggingLiveController_*`, `ErtsRunningDynamicsRecomputerTest#testErtsSteepUphillJoggingParity_*` |
