# Stage 1 Analysis: `ATT-9750` — Gate `PhoneCarriageClassifier` GNSS Speed Admission on Trusted Accuracy

**Ticket**: `ATT-9750` (`1 SP`, `tier-a`, `severity-minor`, Bug) | **Target Release**: `V5.0.0` | **Epic**: `ATT-166`

## 1. Root Cause & Forensic Evidence
- **Symptom (`2026-11-25_223826.phone_raw.csv.gz`, `Kurzer Spaziergang`, Pixel 10, `Total STEP = 0`)**:
  - Live recording (`5.0.0-dev-fef45f1e`) held `WALKING_TRANSITION (1)` until `t = 1659.85 s` (`STATE` row `1659.85: [4.0, 1.0, 4.0]`), then falsely flipped to **`BIKE_FRONT_POCKET (4)`** for the final `~9 s` while walking indoors (dropping walking cadence).
  - Raw sidecar inspection confirms exactly `4` untrusted indoor multipath `GNSS` fixes (`acc > 20.0 m`) in the entire 1,669 s walk:
    - `t = 1658.56 s`: `spd = 2.18 m/s`, `acc = 29.1 m`
    - `t = 1659.56 s`: `spd = 3.66 m/s`, `acc = 39.8 m`
    - `t = 1660.56 s`: `spd = 4.31 m/s`, `acc = 65.3 m`
    - `t = 1661.56 s`: `spd = 4.45 m/s`, `acc = 55.1 m`
  - Concurrent `GNSS_FUSED` stayed accurate (`acc = 4.6–5.4 m`, `spd = 0.32–0.58 m/s`); IMU remained actively walking (`swingSd = 11.4–15.7°`, `rawGyroRms = 1.28–1.41 rad/s`, i.e., `quietImu == false`).
- **Root Cause (`PhoneCarriageClassifier.kt:372–389, 497–500, 716–728, 1079–1114`)**:
  - In `ingestGnssSpeed()`, `positionSamples` (`line 379`) is gated on `isAccuracyTrusted(accuracyMeters)` (`null || (finite && > 0.0 && <= 20.0)`), and `estimatedGnssYawRateRadPerSec` (`line 392`) is gated on `<= 25.0 m`, **but both `lastGnssSpeedMps` and `gnssSpeedSamples.addLast(SpeedSample(timestampMs, speedMps))` (`lines 374–377`) are completely ungated**.
  - On live `SpeedAndLocationDevice_ATTFused.onLocationChanged()` (`lines 499–509`), when `!accValid` (`acc > 20 m`), `speedForClassifier` falls back to stale `ekf.speedMps` (`~2.95 m/s` from `t = 1657.56 s`) and still calls `carriageClassifier.ingestGnssSpeed(speedForClassifier, validBearing, acc, timestampMs, ...)` with raw `acc = 29.1–65.3 m`.

## 2. Independent Peer Review & Verification (4-Augen-Prinzip)
- **Blind Spot 1 — Gating ONLY `gnssSpeedSamples.addLast()` Is Insufficient**:
  1. Once `> 3.0 s` (`BIKE_SPEED_FLOOR_WINDOW_MS`) elapses without trusted fixes (`t = 1661.56 s`), `sustainedGnssSpeedMps()` returns `null` and `line 716` (`sustainedGnssSpeedMps(nowMs) ?: effectiveSpeed`) falls back directly to ungated `lastGnssSpeedMps` (`4.45 m/s`).
  2. Even if `lastGnssSpeedMps` retained the last pre-indoor trusted fix (`t = 1657.56 s`: `2.98 m/s`, `acc = 19.9 m`), aging out earlier `1.32–1.33 m/s` samples shrinks the 3-s `gnssSpeedSamples` mean to `2.13 -> 2.53 -> 2.98 m/s` across `t = 1658.56..1660.56 s`, crossing `dismountHysteresisMs (2.0 s)` and STILL flipping `WALKING_TRANSITION -> BIKE_FRONT_POCKET` while live `poorGnssAccuracy == true` (`acc = 65.3 m`).
- **Blind Spot 2 — Baseline Replay on `HEAD` (`5c34ce1e`) Exposes `RUN_WAIST_HIP` Indoor Escape**:
  - Baseline `:app:replayRawTelemetry` on `2026-11-25_223826.phone_raw.csv.gz` (`5c34ce1e`, with `ATT-9694`/`ATT-9695`) emits `WALKING_TRANSITION = 98.6%`, `RUN_WAIST_HIP = 1.1%`, `RUN_HANDHELD = 0.2%`, `transitions = 6`: `suppressCyclingForRun` blocks `BIKE_FRONT_POCKET` once `STATE(4, RUN)` sets `sportHint = RUNNING`, but the same ungated `3.66–4.45 m/s` untrusted spikes still bypass `WALK_MAX_SPEED_MPS (2.50 m/s)` and flip `WALKING_TRANSITION -> RUN_WAIST_HIP`!
- **Unified Clean Fix**:
  - In `ingestGnssSpeed()`, under `isNewerOrEqualGnss && speedMps.isFinite() && speedMps >= 0.0`, always update `lastGnssTimestampMs` and `lastGnssAccuracyMeters` (preserving `poorGnssAccuracy`), and branch on `accTrusted = isAccuracyTrusted(accuracyMeters)`: when `true`, update `lastGnssSpeedMps = speedMps` and `gnssSpeedSamples.addLast(...)`; when `false`, set `lastGnssSpeedMps = null` and skip `gnssSpeedSamples`.
  - In `classify()` (`line 497`), clear `candidateSinceMs = Long.MIN_VALUE` alongside `nonStationarySinceMs` when `rawCandidate == PhoneCarriageMode.UNKNOWN` so an untrusted-GNSS dropout gap cannot bridge a stale pre-gap candidate across the outage into a `0 ms` commit.
  - Result: While untrusted GNSS holds without a wheel sensor or running cadence, `effectiveSpeed == null` resolves to `UNKNOWN` when moving (holding `WALKING_TRANSITION` or `BIKE_*` with `0` flips to `BIKE_FRONT_POCKET` or `RUN_WAIST_HIP`) and `STATIONARY` once `quietImu == true`. Active wheel sensors (`wheelActiveMoving`), active running/walking steps (`effectiveRunStepFreqHz != null`), and `accuracyMeters == null` (`triggerDecayTick` / legacy callers) remain 100% preserved.
- **Cold Start Audit (`t = 0..15 s` on `2026-11-25_223826`)**:
  - `t = 0.74 s` (`5.94 m/s`, `acc = 17.9 m`) and `t = 10.5–13.5 s` (`2.11–3.92 m/s`, `acc = 12.8–16.8 m`) all report trusted `acc <= 20.0 m`; gating on `isAccuracyTrusted(<= 20.0 m)` correctly leaves trusted fixes untouched without scope creep.
- **LoC Ceiling & Caller Audit**: `SpeedAndLocationDevice_ATTFused.kt` (`1,495/1,500` LoC) already passes raw `acc` (`:506`) and `null` on `triggerDecayTick` (`:1477`), needing `0` edits. `PhoneCarriageClassifier.kt` (`1,491 -> 1,495 / 1,500` LoC) stays strictly `<= 1,500` LoC.

## 3. Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Refines `REQ-FIL-043.2`/`.3` (`PhoneCarriageClassifier.ingestGnssSpeed()` / `isAccuracyTrusted()`) and `REQ-FIL-047.2` (`gnssSpeedSamples` / `sustainedGnssSpeedMps()`).
2. **Historical Origin & Commit Trace**: `18c199e7` (`ATT-9469`, introduced `isAccuracyTrusted(<= 20.0 m)`, `poorGnssAccuracy`, and `positionSamples` gating) and `4f9d06c4` (`ATT-9694`, introduced `gnssSpeedSamples` and `sustainedGnssSpeedMps()`).
3. **Root Reason for Existing Formulation**: `ATT-9469` persisted `lastGnssSpeedMps` unconditionally because `poorGnssAccuracy` only guarded `quietImu == true` `STATIONARY` immunity; `ATT-9694` appended to `gnssSpeedSamples` inside that same block before indoor walking telemetry (`2026-11-25_223826`) exposed active-walk (`quietImu == false`) `29–65 m` multipath spikes.
4. **Preservation of Core Invariants**: Preserves `isAccuracyTrusted(null) == true` (`triggerDecayTick` & legacy tests), `lastGnssAccuracyMeters` / `poorGnssAccuracy` stationary immunity (`TST-FIL-043.3`), active wheel bypass (`TST-FIL-043.2`), running/walking step continuity under canopy, `1,500`-LoC monolith cap, and `@JvmOverloads` ABI.

## 4. Change-Request Impact Analysis (`REQ-PRO-064` / ASPICE SUP.10)
- **Affected Requirements**: Adds `REQ-FIL-053` (`.1`–`.3`) refining `REQ-FIL-043.3` & `REQ-FIL-047.2` under `SYSREQ-TRK-003`, `SYSREQ-TRK-006`, `SYSREQ-TRK-010` (`0` `SYS.2`/`SYS.3` external interface or HAL changes).
- **Affected Architecture Elements**: Strictly `1` production file (`PhoneCarriageClassifier.kt`); `0` edits to `SpeedAndLocationDevice_ATTFused.kt`, `OfflineTelemetryReplayHarness.kt`, UI, DB, or strings.
- **Verification Impact & Test Surface**: Add `TST-FIL-053.1`–`.3` in `PhoneCarriageClassifierTest.kt` and `OfflineTelemetryReplayHarnessTest.kt` (including conditional Pixel 10 `2026-11-25_223826` + archived `2026-11-22_081402`/`2026-11-23_*`/`2026-11-26_162202` replays), plus `SpeedAndLocationDevice_ATTFusedTest`, `ArchitectureConformanceContractTest`, and `InterfaceSignatureDriftContractTest`.
- **Risk Assessment & Invariants**: `HIGH` (`tier-a`, core sensor-fusion carriage classifier); complexity confirmed `1 SP` (Fibonacci). Mitigated by surgical 1-file change (`+4` net LoC), zero caller/ABI changes, full regression coverage on existing stationary/cycling/running suites, and single-commit rollback.
