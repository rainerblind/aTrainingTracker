# Stage 2 Requirement & Test Specification: `ATT-9751`

**Ticket**: `ATT-9751` (`2 SP`, `tier-a`) | **Target Release**: `V5.0.0` | **Requirements**: `REQ-FIL-052` | **Tests**: `TST-FIL-052`
**System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-006`, `SYSREQ-TRK-010` (`SYS.2`/`SYS.3` unchanged; refines `REQ-FIL-039.2`)
**Localization Parity**: `N/A - 0 string changes`

## 1. Formal Requirements (`REQ-FIL-052` `[Planned]`)
- **`REQ-FIL-052.1` (Hardened Viewing-Geometry & Dual-Path Corroborated `detectGlanceShift()` Guard)**:
  `PhoneCarriageClassifier.detectGlanceShift()` (sharing `GravityShiftWindow` with `detectHandlingShift()` via `GLANCE_SHIFT_THRESHOLD_DEG = 24.0` early exit) SHALL enforce monotonic non-negative timestamps (ignoring `nowMs < 0L`, `nowMs == Long.MIN_VALUE`, `nowMs < lastGlanceEventMs`, and `< GLANCE_DEBOUNCE_MS = 700L`) and SHALL fire a glance event (`lastGlanceEventMs = nowMs`, appending to `glanceTimestampsMs`) strictly when ALL base viewing-geometry predicates hold:
  1. `shift.deltaDeg >= GLANCE_SHIFT_THRESHOLD_DEG` (`24.0°`),
  2. `shift.recInclinationDeg <= GLANCE_MAX_VIEWING_INCLINATION_DEG` (`45.0°`),
  3. `(shift.prevInclinationDeg - shift.recInclinationDeg) >= GLANCE_MIN_INCLINATION_DROP_DEG` (`20.0°`),
  4. `!shift.isCyclicOscillation`,
  **AND** at least one deliberate-viewing corroboration path holds:
  - *Path A (Wrist-Rotation Gyro Burst)*: `hasSeenGyro && maxRecentRawGyroMag(nowMs, GLANCE_GYRO_WINDOW_MS) >= GLANCE_MIN_GYRO_PEAK_RAD_PER_SEC` (`GLANCE_GYRO_WINDOW_MS = 2_500L`, `GLANCE_MIN_GYRO_PEAK_RAD_PER_SEC = 4.5` rad/s), OR
  - *Path B (Settled Flat Viewing Hold / Gyro-Free Fallback)*: `shift.recInclinationDeg <= GLANCE_SETTLED_VIEWING_INCLINATION_DEG` (`36.0°`) AND `shift.recSdDeg <= GLANCE_SETTLED_MAX_SD_DEG` (`3.5°`).
- **`REQ-FIL-052.2` (Waist-Belt Tilt-Drift Immunity & Genuine Glance Preservation)**:
  Slow waist-belt / hip-pocket tilt drift across `37°–60°` (including `15°–23°` belt sags and `~32°` uphill torso leans at `recIncl >= 41°`, `recSd >= 4.4°`, `maxGyro < 4.5 rad/s`) SHALL trigger `0` false glances and MUST NOT induce phantom `21 s` `RUN_HANDHELD` bursts. Genuine handheld wrist glances — both dynamic wrist-rotation pull-outs (`<= 45°` with `>= 4.5 rad/s` gyro burst, even with running arm-bounce `recSd > 3.5°`) and calm settled viewing holds (`<= 36°`, `recSd <= 3.5°`, with or without gyroscope) — SHALL continue transitioning immediately (`0 ms` dwell) to `RUN_HANDHELD` and activating `isGlanceActive()` yaw-spike gating.
- **`REQ-FIL-052.3` (Replay Accuracy, Zero Cross-Sport Regression & Monolith/ABI Invariants)**:
  Replaying Pixel 10 running session `2026-11-26_162202.phone_raw.csv.gz` SHALL reduce false `RUN_HANDHELD` time from `29.5%` (`762 s`, `66` transitions) to `< 3%` with zero periodic `21 s` belt-sag ping-ponging while preserving `WALKING_TRANSITION` during `t = 1375–1623 s` and `t = 2540–2586 s`. Existing `PhoneCarriageClassifierTest`, `SpeedAndLocationDevice_ATTFusedTest`, and archived Pixel 10 cycling/walking replays (`2026-11-22_081402`, `2026-11-23_093732`, `_171814`, `_182416`) MUST pass unchanged. `PhoneCarriageClassifier.kt` SHALL remain `<= 1,500` LoC with unchanged `@JvmOverloads` constructor ABI and zero edits to `SpeedAndLocationDevice_ATTFused.kt`.

## 2. Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Refines `REQ-FIL-039.2` (`PhoneCarriageClassifier.detectGlanceShift()`), preserving `REQ-FIL-028.1`, `REQ-FIL-034.2`, `REQ-FIL-035.3`, and `REQ-FIL-050.1`.
2. **Historical Origin & Commit Trace**: `fee3e805` (`ATT-8890`), `0210b827` (`ATT-9062`), `828309ce` (`ATT-9347`), `fb010da7` (`ATT-9710`).
3. **Root Reason for Existing Formulation**: `REQ-FIL-039.2` (`<= 60°`, `drop >= 10°`) targeted vertical lateral belt rolls and stow transitions prior to waist-belt sag telemetry (`2026-11-26_162202`).
4. **Preservation of Core Invariants**: All `7` legacy glance tests (`18°–35°`, `55° -> 30°`, gyro-free `70° -> 35°`), `0 ms` genuine glance transition, `isGlanceActive()` yaw gating, `detectHandlingShift()` (`>= 40° >= 24°`), `@JvmOverloads` ABI, and `<= 1,500` LoC ceiling remain intact.

## 3. Acceptance Criteria (Given-When-Then)
- **AC-1 (`REQ-FIL-052.1`/`052.2`/`052.3`)**: *Given* Pixel 10 waist-belt running replay `2026-11-26_162202.phone_raw.csv.gz` (and a synthetic waist-belt tilt-drift test covering `80° -> 55°`, `68° -> 48°`, and `75° -> 42°` with `recSd ~ 5°` and `gyro = 3.2 rad/s`), *When* classified by `PhoneCarriageClassifier`, *Then* false `RUN_HANDHELD` time drops from `29.5%` (`762 s`, `66` transitions) to `< 3%` with `0` periodic `21 s` belt-sag bursts while `t = 1375–1623 s` and `t = 2540–2586 s` remain `WALKING_TRANSITION`.
- **AC-2 (`REQ-FIL-052.1`/`052.2`)**: *Given* a runner performing either (a) a dynamic wrist glance (`75° -> 40°`, `recSd = 8°`, `gyro = 5.2 rad/s`) or (b) a calm settled flat viewing hold (`70° -> 30°`, `recSd <= 2°`, with or without gyroscope), *When* `detectGlanceShift()` evaluates the window, *Then* `isGlanceActive()` fires and `classify()` immediately transitions `RUN_WAIST_HIP -> RUN_HANDHELD` (`0 ms` dwell).
- **AC-3 (`REQ-FIL-052.1`/`052.3`)**: *Given* negative/backward timestamps, existing `PhoneCarriageClassifierTest` / `SpeedAndLocationDevice_ATTFusedTest`, and archived cycling/walking replays (`2026-11-22_081402`, `2026-11-23_093732`, `_171814`, `_182416`), *When* executed, *Then* out-of-order timestamps are ignored, all existing assertions pass unchanged, and `PhoneCarriageClassifier.kt <= 1,500` LoC.

## 4. Verification Matrix (`TST-FIL-052` `[Planned]`)
| Test ID | Target Suite | Scope & Assertions |
| :--- | :--- | :--- |
| `TST-FIL-052.1` | `PhoneCarriageClassifierTest.kt` | Waist-belt tilt-drift rejection (`80°->55°`, `68°->48°`, `75°->42°` w/ `recSd ~5°` & `gyro = 3.2 rad/s` -> `0` glances, steady `RUN_WAIST_HIP`, `0` `21 s` bursts) + monotonic/negative timestamp guards on `detectGlanceShift()`. |
| `TST-FIL-052.2` | `PhoneCarriageClassifierTest.kt` | Genuine glance preservation across BOTH paths: Path A dynamic wrist-rotation burst (`75°->40°`, `recSd ~7°`, `gyro = 5.2 rad/s` -> `0 ms` `RUN_HANDHELD`) and Path B settled flat viewing hold (`70°->30°`, `recSd <= 2°`, both gyro-equipped and gyro-free -> `0 ms` `RUN_HANDHELD`), plus `55°->30°` (`TST-FIL-039.2`) regression. |
| `TST-FIL-052.3` | `OfflineTelemetryReplayHarnessTest.kt` + `SpeedAndLocationDevice_ATTFusedTest.kt` + `ArchitectureConformanceContractTest.kt` + `InterfaceSignatureDriftContractTest.kt` | Synthetic waist-belt drift replay + conditional Pixel 10 `2026-11-26_162202` (`RUN_HANDHELD < 3%`, `WALKING_TRANSITION` preserved in `1375–1623 s` & `2540–2586 s`) + archived `2026-11-22_081402` / `2026-11-23_*` zero regressions + `PhoneCarriageClassifier.kt <= 1,500` LoC & constructor ABI parity. |
