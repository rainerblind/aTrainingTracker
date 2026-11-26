# Stage 5 Walkthrough: `ATT-9710` — Asymmetric Handling-Gated Carriage Transition Priors in `PhoneCarriageClassifier`

**Ticket**: `ATT-9710` (`2 SP`, `tier-a`, Bug) | **Target Release**: `V5.0.0` | **Branch**: `feature/ATT-9710`
**Requirements**: `REQ-FIL-050` `[Verified]` | **Tests**: `TST-FIL-050` `[Verified]` | **Gate 3**: `ATT-9733` (`PASS`)
**Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-9710/`](../test_evidence/tickets/ATT-9710/)

## 1. Summary of Implemented Changes
1. **Direction-Agnostic Handling / Reorientation Detector (`PhoneCarriageClassifier.kt`, `REQ-FIL-050.1`)**:
   - Extracted shared `GravityShiftWindow` / `computeGravityShiftWindow(nowMs)` reused by both `detectGlanceShift()` (viewing-angle semantics 100% invariant) and new `detectHandlingShift()` — preserving early `deltaDeg < 15°` short-circuit before the second `acos` loop and calling `detectHandlingShift` in `ingestRotationVector` strictly when `shift != null` (Gate 3 Watchpoint 1).
   - Set `hasSeenRotVec`/`hasSeenGyro` strictly after finite-value and `timestampMs >= 0L` validation (Gate 3 Watchpoint 2), cleared all handling/capability state in `reset()`, and guarded `lastHandlingEventMs` against negative/backward timestamps (`700 ms` debounce).
   - Fires on gyro+gravity (`peakGyro >= 5.5 rad/s` within `4 s` AND non-cyclic `deltaDeg >= 40°`), rigid flat-mount placement (`deltaDeg >= 52°`, `recSdDeg <= 2.5°`, `recInclinationDeg <= 15°`), gyro-free settled gravity (`>= 45°`, `recSdDeg <= 8°`), or rotvec-free gyro-only (`>= 5.5 rad/s`, `>= 6` samples).
2. **Asymmetric Handling-Gated Transition Matrix & Post-Handling Settled Dwell (`PhoneCarriageClassifier.kt`, `REQ-FIL-050.2`, `REQ-FIL-050.3`)**:
   - Gated unlikely direct mid-motion swaps (`BIKE_FRONT_POCKET -> BIKE_JERSEY_BACK`, `BIKE_FRONT_POCKET <-> BIKE_HANDLEBAR`, `BIKE_JERSEY_BACK <-> BIKE_HANDLEBAR`, `RUN_WAIST_HIP <-> RUN_BICEP_ARM`): outside the `10 s` cold-warmup refinement window (`STARTUP_REFINEMENT_WINDOW_MS = 10_000L`), transitions require `effectiveNowMs - maxOf(candidateSinceMs, lastHandlingEventMs) >= baseDwellMs` (`4 s` bike / `6 s` run) when handling occurred within `15 s` (blocking pre-accumulated coasting + dismount flash), or `UNLIKELY_TRANSITION_FALLBACK_DWELL_MS = 60_000L` ms without handling.
   - Preserved fast asymmetric `BIKE_JERSEY_BACK -> BIKE_FRONT_POCKET` startup upgrade (`4 s`), `STATIONARY`/`WALKING`/glance/cross-sport transitions, unchanged `@JvmOverloads` ABI, `0` edits to `SpeedAndLocationDevice_ATTFused.kt`, and `PhoneCarriageClassifier.kt = 1,476/1,500` LoC (Gate 3 Watchpoint 3).

## 2. Verification Evidence (`111/111` Targeted PASS + Live `:app:replayRawTelemetry` PASS)
- **Targeted Unit & Contract Suites (`111/111` PASS, `0` fail, `0` err, `0` skip, `0` new compiler warnings)**:
  - `PhoneCarriageClassifierTest`: `25/25` PASS (`TST-FIL-050.1`, `TST-FIL-050.2`, plus `TST-FIL-039.3` cold-warmup recovery & all legacy suites)
  - `OfflineTelemetryReplayHarnessTest`: `18/18` PASS (`TST-FIL-050.3` synthetic coasting + all 4 archived Pixel 10 sidecars)
  - `SpeedAndLocationDevice_ATTFusedTest`: `43/43` PASS (incl. `TST-FIL-029.2` handlebar <-> pocket transitions)
  - `KinematicSportTypeDiscriminatorTest`: `11/11` PASS | `ArchitectureConformanceContractTest`: `11/11` PASS | `InterfaceSignatureDriftContractTest`: `3/3` PASS
- **Live `:app:replayRawTelemetry` (`2026-11-22_081402.phone_raw.csv.gz`, exit `0`)**:
  - `BIKE_JERSEY_BACK`: **`6.0%` (`35 s`) -> `0.0%` (`0 s`)**
  - `BIKE_FRONT_POCKET`: **`49.0%` -> `55.0%`** (transitions **`14 -> 11`**; `ERTS dist = 1,894.6 m`, `ERTS ascent = 21.2 m`)
  - Archived walks `2026-11-23_093732`, `_171814`, `_182416`: `0` regressions (verified in `TST-FIL-050.3`).
- **Governance & Scope Check**: `verify_requirement_governance.py --base sprint/2026-11-25_03_Nacht` PASS; `PhoneCarriageClassifier.kt` is a pure-Kotlin `app/src/main/` classifier (`0` UI/Compose/Activity/Manifest/resource/SQLite/`strings*.xml` edits; `check-install-required` reports `INSTALL_REQUIRED=true` due to `app/src/main/` runtime code).
