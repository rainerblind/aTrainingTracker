# Stage 5 Walkthrough & Verification: ATT-9751 - Harden `PhoneCarriageClassifier.detectGlanceShift` Against Waist-Belt Tilt Drift

**Ticket**: [ATT-9751](https://rainerblind.atlassian.net/browse/ATT-9751) | **Gate 3**: [ATT-9769](https://rainerblind.atlassian.net/browse/ATT-9769) (`Erledigt`) | **Parent Epic**: [ATT-166](https://rainerblind.atlassian.net/browse/ATT-166) (*Sensor Filtering & Fusion*)  
**Target Release**: `V5.0.0` | **Active Sprint**: `2026-11-26_03_Nacht` | **Branch**: `feature/ATT-9751` | **Date**: 2026-11-26  
**Requirements & Tests**: `REQ-FIL-052` (`req_tracking_cockpit_part3.md` `v1.0.75`) $\leftrightarrow$ `TST-FIL-052` (`tst_tracking_cockpit_part2.md` `v1.0.82`) -> **`[Verified]`**  
**Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-9751/`](../test_evidence/tickets/ATT-9751/)

---

## 1. Implementation Summary
1. **`PhoneCarriageClassifier.kt` (`1,476 -> 1,491 / 1,500` LoC, `@JvmOverloads` ABI unchanged)**:
   - Hardened `detectGlanceShift()` base viewing geometry (`GLANCE_SHIFT_THRESHOLD_DEG = 24.0`, `GLANCE_MAX_VIEWING_INCLINATION_DEG = 45.0`, `GLANCE_MIN_INCLINATION_DROP_DEG = 20.0`, `!shift.isCyclicOscillation`) and added monotonic non-negative timestamp guards (`nowMs < 0L`, `nowMs < lastGlanceEventMs`, `GLANCE_DEBOUNCE_MS = 700L`).
   - Added dual-path deliberate-viewing corroboration: Path A wrist-rotation gyro burst (`hasSeenGyro && maxRecentRawGyroMag(nowMs, 2_500L) >= 4.5 rad/s`) OR Path B settled flat viewing hold / gyro-free fallback (`recInclinationDeg <= 36.0° && recSdDeg <= 3.5°`), reusing parameterized `maxRecentRawGyroMag(nowMs, windowMs = HANDLING_BURST_WINDOW_MS)` so `detectHandlingShift()` (`REQ-FIL-050.1`) remains invariant.
   - Aligned `scoreRunWaistHip` and `scoreRunBicepArm` glance terms with `scoreRunHandheld`'s `allowHandheldGlanceBonus` flag and guarded the `2.2..4.6 m/s` running speed prior with `sportHint != SportContextHint.CYCLING`, preventing zero-glance cycling segments from receiving a spurious `+1.4` running waist-hip bonus (`TST-FIL-052.3` cross-sport parity).
2. **Unit & Replay Tests (`PhoneCarriageClassifierTest.kt`, `OfflineTelemetryReplayHarnessTest.kt`)**:
   - Added `testWaistBeltTiltDriftRejectedAndMonotonicGlanceGuard_tstFil052_1`, `testGenuineWristGlances_gyroBurstAndSettledHoldPathsPreserved_tstFil052_2`, and `replay_waistBeltTiltDriftAndArchivedPixel10Run_eliminatesPhantomRunHandheldBursts_tstFil052_3` (probing both Dropbox & archive paths for `2026-11-26_162202.phone_raw.csv.gz`).

---

## 2. Empirical Pixel 10 Replay Verification (`2026-11-26_162202.phone_raw.csv.gz`)
Executed `:app:replayRawTelemetry -PphoneRaw=/home/rainer/Dropbox/apps/Workouts/raw_sensor/2026-11-26_162202.phone_raw.csv.gz` (`2,587.3 s`, `560,448` events):
- **False `RUN_HANDHELD`**: **`29.5%` (`762 s`) -> `1.3%`** (`< 3%` AC-1 met; zero periodic `21 s` belt-sag bursts).
- **Dominant Mode & Stability**: **`RUN_WAIST_HIP = 91.0%`**, carriage transitions reduced **`66 -> 19` (`-71.2%`)**.
- **Walking Preservation**: **`WALKING_TRANSITION = 6.8%`** preserved across `t = 1375–1623 s` and `t = 2540–2586 s`.

---

## 3. Tier-1 Targeted Verification Matrix (`115/115` PASS, `0` failed, `0` skipped)
*Scope: Tier-1 incremental `--rerun` across 5 `auto_gate.py`-bundled dependent suites (`112/112`, archived with SHA-256 manifest in `docs/engineering/test_evidence/tickets/ATT-9751/`) plus `InterfaceSignatureDriftContractTest` (`3/3`); `0` new compiler warnings.*

| Test Suite (`app/src/test/...`) | Count | Result | Verified `TST-FIL-052` Scope |
| :--- | :---: | :---: | :--- |
| `PhoneCarriageClassifierTest` | `27/27` | **PASS** | `TST-FIL-052.1`/`.2` + all 7 legacy glance tests (`TST-FIL-028/034/035/039/044`) & `detectHandlingShift` (`TST-FIL-050`) |
| `OfflineTelemetryReplayHarnessTest` | `19/19` | **PASS** | `TST-FIL-052.3` synthetic + Pixel 10 `2026-11-26_162202` (`RUN_HANDHELD = 1.3%`) + archived cycling/walking replays (`2026-11-22_081402`, `2026-11-23_*`) |
| `SpeedAndLocationDevice_ATTFusedTest` | `43/43` | **PASS** | `TST-FIL-052.3` yaw-spike gating (`isGlanceActive`) & EKF fusion regression parity |
| `KinematicSportTypeDiscriminatorTest` | `11/11` | **PASS** | Running/cycling sport discriminator parity |
| `MultisportTransitionDetectorTest` | `12/12` | **PASS** | Multisport transition parity |
| `InterfaceSignatureDriftContractTest` | `3/3` | **PASS** | `TST-FIL-052.3` constructor & public ABI invariance |

---

## 4. Governance, Device & Scope Invariants
- **Device Policy (`Rule 7.6`)**: Non-UI pure-JVM algorithm change (`ui_touching = false`, `0` Compose/Activity/Fragment/Manifest/Service/resource edits); emulator install skipped cleanly per `stage5-verification/SKILL.md`.
- **UI Consistency**: `No UI changes.` | **Localization Parity**: `N/A - 0 string changes`.
- **Governance & Hygiene**: `verify_requirement_governance.py --sync-indexes` exit `0`; `PhoneCarriageClassifier.kt = 1,491 / 1,500` LoC; `SpeedAndLocationDevice_ATTFused.kt`, `PolarRawTelemetryRecorder.kt`, DB schemas, and strings untouched; `feature/ATT-9751` preserved intact for Stage 6 Cold Review.
