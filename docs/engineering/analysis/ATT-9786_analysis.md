# Stage 1 Analysis: ATT-9786 - Guard `PhoneCarriageClassifier` Cycling Footstrike Suppression Against Road-Vibration Accel ACF Spikes

**Ticket**: [ATT-9786](https://rainerblind.atlassian.net/browse/ATT-9786) | **Parent Epic**: [ATT-166](https://rainerblind.atlassian.net/browse/ATT-166) (*Sensor Filtering & Fusion*)  
**Target Release**: `V5.0.0` | **Risk Tier**: `tier-a` (`1 SP`, `Bug`) | **Branch**: `feature/ATT-9786` | **Date**: 2026-11-27  
**Affected Requirement(s)**: Net-new `REQ-FIL-057` (refining `REQ-FIL-034.4`, `REQ-FIL-035.1`, `REQ-FIL-039.1`, `REQ-FIL-044.2`)

---

## 1. Independent Peer Review & Empirical Forensic Verification
Audited `PhoneCarriageClassifier.kt` (`lines 470–482`, `640–745`, `794–894`, `1281–1312`), `SportSpeedPriors.kt`, `OfflineTelemetryReplayHarness.kt`, and Pixel 10 raw sidecar `/home/rainer/Dropbox/apps/Workouts/raw_sensor/2026-11-26_202109.phone_raw.csv.gz` (`Norma #10`). Root cause **confirmed and refined** with three critical findings beyond the ticket hypothesis:
1. **Unconditional accel-only admission (`lines 641, 711–712, 732, 800, 480–481`)**: `evaluateAccelFootstrike()` matches `3.33–3.85 Hz` road-bump / pedaling-harmonic vibration above `ACCEL_IMPACT_MIN_RMS_MPS2 = 1.2` and `ACCEL_ACF_MIN_CORRELATION = 0.42`, setting `effectiveRunStepFreqHz` even when `stepFreqHz == null`. This sets **both** `suppressCyclingForFootstrikes = true` (forcing all `BIKE_*` scores to `-Infinity`) **and** `hasActiveRunningCadence = true` (awarding `runningPrior += 5.0` at line 800, skipping `cyclingPrior`, and feeding `scoreRunWaistHip` `+0.8` and `hasActiveRunFootstrike() == true`). Gating `suppressCyclingForFootstrikes` alone is insufficient because line 800 (`runningPrior += 5.0` vs `cyclingPrior = 0.0`) would still flip `BIKE_FRONT_POCKET -> RUN_WAIST_HIP`.
2. **Full-ride forensic scan of `Norma #10` (`2026-11-26_202109.phone_raw.csv.gz`)**: Found **`0` hardware `STEP` events** across the entire workout and **`39` seconds** of accel-ACF spikes (`rms 1.21–2.28 m/s²`, `acf 0.46–0.75`, `2.27–3.85 Hz`) across 7 riding clusters (`t=43..45`, `103..106`, `197..200`, `500..503`, `513..520`, `526..530`, `552..558 s`) — every cluster occurred while `committedMode.isCyclingMode()` was already `true`, with instantaneous GNSS speeds dipping to **`4.54–5.46 m/s`** (`< 5.5 m/s` `RUN_CYCLING_MASK_SPEED_MPS`!). On `t=526..530 s`, GNSS speeds were `5.08, 5.46, 5.65, 5.63, 5.16 m/s` (3-s median `>= 5.19 m/s`), flipping `STATE` from `4 (BIKE_FRONT_POCKET)` to `5 (RUN_WAIST_HIP)` at `529.7 s` and then `3 (BIKE_JERSEY_BACK)` at `534.4 s` for `31.8 s`.
3. **Replay & denied-permission parity (`OfflineTelemetryReplayHarness.kt:612-616`)**: Because `Norma #10` has `0` `STEP` rows, `OfflineTelemetryReplayHarness` never calls `setStepDetectorRegistered(true)` (`stepDetectorRegistered == false`), mirroring Android devices with denied `ACTIVITY_RECOGNITION`. A guard relying solely on `stepDetectorRegistered == true` or `>= 5.5 m/s` would fail replay and `5.08–5.46 m/s` commuter rides.

---

## 2. Requirement Archaeology & Chesterton's Fence Audit
- **Origin & Intent**: `REQ-FIL-034.4` (`ATT-9062`) added permission-free accel-ACF footstrike detection for barometer-free/denied-permission runners (`3.2 m/s`, `tstFil034_4` #1) and fast `5.6 m/s` interval runners under `UNKNOWN` sport hint with `stepDetectorRegistered in [true, false]` (`tstFil034_4` #2). `REQ-FIL-039.1` (`ATT-9347`) added `suppressCyclingForFootstrikes` for `UNKNOWN` post-crash runners (`3.1 m/s`) and `RUNNING` `5.8 m/s` GNSS spikes with hardware steps, plus `highRunningImpact >= 1.8` step-batching protection (`tstFil039_1` #1–#3). `REQ-FIL-044.2` (`ATT-9514`) exposed `hasActiveRunFootstrike()` for Triathlon T2 slow joggers (`2.0 m/s`, `hint in [UNKNOWN, CYCLING]`, `committedMode = WALKING_TRANSITION -> RUN_HANDHELD`, `useHardwareSteps in [true, false]`, `tstFil044_2`).
- **Critical Fence Preservation**: An unconditional `effectiveSpeed >= 5.5` block on accel-only footstrikes would **break `tstFil034_4` #2b** (`5.6 m/s` interval runner with `sportHint = UNKNOWN`, `committedMode = UNKNOWN`, `stepDetectorRegistered = false`). Scoping the speed guard (`>= minOf(sportSpeedPriors.maxRunSpeedMps, 4.5)`) to active cycling context (`committedMode.isCyclingMode() || (sportHint == CYCLING && !committedMode.isRunningMode() && committedMode != WALKING_TRANSITION)`), plus blocking accel-only when `stepDetectorRegistered == true` during active cycling or `>= runMaskSpeed` (`5.5 m/s`), preserves **100%** of `tstFil034_4`, `tstFil039_1`, and `tstFil044_2` while blocking all 7 `Norma #10` road-bump clusters both live (`stepDetectorRegistered = true`) and in replay/permission-denied mode (`stepDetectorRegistered = false`).

---

## 3. Change Impact Analysis
1. **Software & Hardware Architecture**: Strictly scoped to `PhoneCarriageClassifier.kt` (`banalservice/odometry`); pure-JVM, zero Android framework calls, zero new classes, zero `SWE.2` architectural component changes (`docs/architecture.md` unchanged). `PhoneCarriageClassifier.kt` remains strictly `<= 1,500` LoC (`1,498 -> 1,496` LoC).
2. **Functional & Non-Functional Requirements**: Adds `REQ-FIL-057` (`.1`–`.3`) refining `REQ-FIL-034.4`, `REQ-FIL-035.1`, `REQ-FIL-039.1`, and `REQ-FIL-044.2`. Zero UI, layout, resource, or string changes (`Localization Parity: N/A - 0 string changes`). Zero heap allocation increase on the 50-Hz/1-Hz hot path (`O(1)` boolean guard).
3. **Interface & Data Contracts**: Zero public ABI changes (`@JvmOverloads constructor`, `PhoneCarriageMode` codes `-1..7`, `SportSpeedPriors`, `hasActiveRunFootstrike(nowMs)` signature unchanged). Zero DB schema/persistence changes. `MultisportTransitionBridge` benefits automatically from guarded `hasActiveRunFootstrike()`.
4. **Verification & Regression Impact**: Requires unit regression tests covering `Norma #10` road-bump envelope (both `stepDetectorRegistered = true` and `false`), cold-start fast cyclist (`stepDetectorRegistered = true`, `>= 5.5 m/s`), preserved permission-denied / `5.6 m/s` interval / T2 / batching-gap runners, and archived Pixel 10 `2026-11-26_202109` (`Norma #10`) replay asserting `0` `RUN_WAIST_HIP` flips in `t=520..545 s` (and `0.0%` `RUN_*` during riding legs) + `Zum Bäcker #63` (`2026-11-27_060307`) parity.

---

## 4. System Invariants
- `PhoneCarriageClassifier.kt <= 1,500` LoC (`ArchitectureConformanceContractTest`), `0` new Detekt findings across main & test.
- Zero edits to `SmartphoneImuCadenceEstimator.kt`, `SpeedAndLocationDevice_ATTFused.kt`, `SportSpeedPriors.kt`, `MultisportTransitionDetector.kt`, UI, DB, or `strings*.xml`.
- Hardware `TYPE_STEP_DETECTOR` footstrikes (`stepFreqHz >= 2.25 Hz`) remain unconditionally authoritative across all speeds and contexts.
