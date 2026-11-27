# Stage 5 Walkthrough & Verification: ATT-9750 - Gate `PhoneCarriageClassifier` GNSS Speed Admission on Trusted Accuracy

**Ticket**: [ATT-9750](https://rainerblind.atlassian.net/browse/ATT-9750) | **Gate 3**: [ATT-9779](https://rainerblind.atlassian.net/browse/ATT-9779) (`Erledigt`) | **Parent Epic**: [ATT-166](https://rainerblind.atlassian.net/browse/ATT-166) (*Sensor Filtering & Fusion*)  
**Target Release**: `V5.0.0` | **Active Sprint**: `2026-11-26_03_Nacht` | **Branch**: `feature/ATT-9750` | **Date**: 2026-11-27  
**Requirements & Tests**: `REQ-FIL-053` (`req_tracking_cockpit_part3.md` `v1.0.78`) $\leftrightarrow$ `TST-FIL-053` (`tst_tracking_cockpit_part2.md` `v1.0.85`) -> **`[Verified]`**  
**Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-9750/`](../test_evidence/tickets/ATT-9750/)

---

## 1. Implementation Summary
1. **`PhoneCarriageClassifier.kt` (`1,491 -> 1,496 / 1,500` LoC, `@JvmOverloads` ABI unchanged)**:
   - In `ingestGnssSpeed()` (`lines 372–385`): computed `accTrusted = isAccuracyTrusted(accuracyMeters)` once (reused for `positionSamples`), kept `lastGnssTimestampMs` and `lastGnssAccuracyMeters` updated monotonically (`poorGnssAccuracy` preserved), admitted `lastGnssSpeedMps` and `gnssSpeedSamples.addLast(...)` strictly when `accTrusted == true`, and on `!accTrusted` cleared `lastGnssSpeedMps = null` and pruned high-speed entries via `gnssSpeedSamples.removeIf { it.speedMps >= SportSpeedPriors.MIN_BIKE_SPEED_FLOOR_MPS }` (blocking stale `2.98 m/s` blending on `< 2 s` walk resumption while preserving authentic `< 1.8 m/s` walking baselines across interleaved legacy coarse fixes such as `2026-11-23_171814`).
   - In `classify()` (`line 504`): reset `candidateSinceMs = Long.MIN_VALUE` alongside `nonStationarySinceMs` on `rawCandidate == PhoneCarriageMode.UNKNOWN` so untrusted-GNSS dropout gaps cannot bridge a stale pre-gap candidate across the gap.
   - In `evaluateRawCandidate()` (`line 661`): widened the no-speed guard to `if (effectiveSpeed == null && (effectiveRunStepFreqHz == null || effectiveRunStepFreqHz < 1.15))` so active walkers WITH `TYPE_STEP_DETECTOR` taking slow indoor doorway steps (`0.40..<1.15 Hz`) under untrusted GNSS never fall through to Section 3 (`BIKE_*`/`RUN_*`), while keeping `>= 1.15 Hz` walking/running cadence intact.
2. **Unit & Replay Tests (`PhoneCarriageClassifierTest.kt`, `OfflineTelemetryReplayHarnessTest.kt`)**:
   - Added `testIndoorUntrustedGnssSpeedSpikes_excludedFromSpeedBufferAndHoldWalking_tstFil053_1` (zero-step walk, active slow doorway steps `~0.80 Hz`, `< 2 s` post-blip trusted `1.65 m/s` resumption, and interleaved cold-start `1.64 -> coarse -> 2.26 m/s` baseline preservation), `testUntrustedGnssUnknownGap_resetsCandidateDwellAndPreservesCanopyWheelAndNullAccuracy_tstFil053_2`, and `replay_indoorArrivalUntrustedGnssWalkAndArchivedPixel10Walk_zeroBikePocketFlips_tstFil053_3`.

---

## 2. Empirical Pixel 10 Replay Verification (`2026-11-25_223826.phone_raw.csv.gz`)
Executed `:app:replayRawTelemetry -PphoneRaw=/home/rainer/Dropbox/apps/Workouts/raw_sensor/2026-11-25_223826.phone_raw.csv.gz` (`1,670.4 s`, `361,454` events):
- **Indoor Arrival (`t = 1658–1669 s`)**: **`0 s` `BIKE_FRONT_POCKET`** (`0.0%` across entire walk) and **`0 s` `RUN_*`** during indoor arrival (`RUN_HANDHELD`: `0.2% -> 0.0%`; `RUN_WAIST_HIP`: `1.1% -> 0.6%`, purely from trusted `acc = 12.8–16.8 m` cold start at `t = 11–13 s`).
- **Dominant Mode & Stability**: **`WALKING_TRANSITION = 99.3%`** (up from `98.6%`), carriage transitions reduced **`6 -> 4`**, phone walking cadence continuous (`49.7 spm`, `n = 1,635`, `1,349` strides).

---

## 3. Tier-1 Targeted Verification Matrix (`118/118` PASS, `0` failed, `0` skipped)
*Scope: Tier-1 incremental `--rerun` across 6 dependent/contract suites (with SHA-256 manifest archived in `docs/engineering/test_evidence/tickets/ATT-9750/`); `0` new compiler warnings.*

| Test Suite (`app/src/test/...`) | Count | Result | Verified `TST-FIL-053` Scope |
| :--- | :---: | :---: | :--- |
| `PhoneCarriageClassifierTest` | `29/29` | **PASS** | `TST-FIL-053.1`/`.2` + `TST-FIL-043.3` multipath immunity, `TST-FIL-047.2` priors, `TST-FIL-050`/`052` |
| `OfflineTelemetryReplayHarnessTest` | `20/20` | **PASS** | `TST-FIL-053.3` synthetic + Pixel 10 `2026-11-25_223826` (`0 s` `BIKE_FRONT_POCKET`) + archived `2026-11-23_171814`/`093732`/`182416`/`2026-11-22_081402`/`2026-11-26_162202` |
| `SpeedAndLocationDevice_ATTFusedTest` | `43/43` | **PASS** | `TST-FIL-053.3` `onLocationChanged` / `triggerDecayTick` (`accuracy = null`) & EKF parity |
| `KinematicSportTypeDiscriminatorTest` | `11/11` | **PASS** | Running/cycling sport discriminator parity |
| `MultisportTransitionDetectorTest` | `12/12` | **PASS** | Multisport transition parity |
| `InterfaceSignatureDriftContractTest` | `3/3` | **PASS** | `TST-FIL-053.3` constructor & public `@JvmOverloads` ABI invariance |

---

## 4. Governance, Device & Scope Invariants
- **Device Policy (`Rule 7.6`)**: Non-UI pure-JVM algorithm change (`ui_touching = false`, `0` Compose/Activity/Fragment/Manifest/Service/resource edits); emulator install skipped cleanly per `stage5-verification/SKILL.md`.
- **UI Consistency**: `No UI changes.` | **Localization Parity**: `N/A - 0 string changes`.
- **Governance & Hygiene**: `verify_requirement_governance.py --sync-indexes` exit `0`; `PhoneCarriageClassifier.kt = 1,496 / 1,500` LoC; `SpeedAndLocationDevice_ATTFused.kt`, DB schemas, and strings untouched; `feature/ATT-9750` preserved intact for Stage 6 Cold Review.
