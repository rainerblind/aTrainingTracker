# Stage 5 Walkthrough: ATT-10294 — Unlock ATT Fused Live EKF Heading & Prevent Canopy Position Stall

**Ticket**: [ATT-10294](https://atrainingtracker.atlassian.net/browse/ATT-10294) | **Parent Epic**: [ATT-166](https://atrainingtracker.atlassian.net/browse/ATT-166) (*Sensor Filtering & Fusion*) | **Risk Tier**: `tier-a` (`3 SP`, `Bug`, `severity-major`)  
**Target Release**: `V5.0.0` | **Active Sprint**: `2026-12-09_03_Nacht` (Sprint 524; carried over from `2026-12-09_02_Spät` Sprint 523) | **Branch**: `feature/ATT-10294` | **Gate 3**: `ATT-10345` (`Erledigt`)  
**Requirements & Tests**: `REQ-FIL-078` (`.1`–`.3`) `[Verified]` $\leftrightarrow$ `TST-FIL-078` (`.1`–`.3`) `[Verified]` | **Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-10294/`](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/docs/engineering/test_evidence/tickets/ATT-10294/evidence_summary.json)

---

## 1. Delivered Changes & LoC Budget Verification
| File | Final LoC | Ceiling | Summary |
| :--- | :---: | :---: | :--- |
| `banalservice/odometry/CanopyHeadingRecoveryHelper.kt` | `336` | `<= 340 / 1,500` | Pure-Kotlin `@Synchronized` leaf-locked zero-alloc helper: `observeCarriageMode`, 3/4-elem antipodal-safe `ROTVEC` shift (`>= 60°`, `3 s` debounce), two-tier cadence-backed canopy fallback (`-500..2,500 ms` HAL skew window, dead `fusedBearingDeg` removed), pre-EKF measured-ENU `16`-slot canopy chord (`CANOPY_SPEED_SIGMA_SCALE = 0.25`), and split `clearCleanSkyChordAnchor()` |
| `banalservice/odometry/AttFusedTimestampNormalizer.kt` | `300` | `<= 300 / 1,500` | Side-effect-free non-clamping `resolveExternalLocationTimestampMs()` sharing `computeLocationCandidateMs()` so stale `GNSS_FUSED` fixes never clamp forward or mutate primary GPS clock |
| `banalservice/odometry/UnicycleOdometryEkf.kt` | `998` | `<= 1,005 / 1,500` | `@JvmOverloads unlockHeadingCovariance()` (zeroing `p[i][3]`/`p[3][i]` incl. `p[3][4]`, keeping `p[0..1]`, decoupling velocity) + moving-only `CANOPY_RELAXED_MAX_ACCURACY_METERS = 50.0` & non-finite guards |
| `banalservice/devices/AttFusedHorizontalController.kt` | `835` | `<= 835 / 850` | Unified all `7` carriage-classification sites via `@Synchronized observeCarriageMode()`, wired `ROTVEC` shift in both `ingestRotationVector()` & `ingestImuMeasurement()`, delegated chord/canopy recovery (net `-15` LoC vs `850`), gated Tier-1 `GNSS_FUSED` speed on `baselineEst == null` preserving `rawAcc` Doppler variance, extracted `isTrustedDopplerHeading()` & `applyOfflineHeading()` gating Doppler heading on `!isStationary && !isCanopyFallbackActive && rawAcc <= 20 m` (Detekt `0` findings), and propagated `effAcc` into `fusedAccuracy` |
| `banalservice/devices/AttFusedDevice.kt` | `641` | `<= 645 / 1,500` | Lock-free `currentImuCadenceStridesPerMin()` + `onFallbackFusedLocation(location)` via non-clamping external clock |
| `banalservice/devices/SpeedAndLocationDevice_ATTFused.kt` | `515` | `<= 520 / 1,500` | Mirrored lock-free `currentImuCadenceStridesPerMin()` + `onFallbackFusedLocation(location)` on legacy shim |
| `banalservice/devices/SpeedAndLocationDevice_GoogleFused.java` | `177` | `<= 186 / 1,500` | Forwards fresh `GNSS_FUSED` fixes outside locks via `BANALService.forwardGoogleFusedLocationToAttFused(location)` |
| `banalservice/BANALService.java` | `1,235` | `<= 1,500` | Static null-safe single-capture lock-free `forwardGoogleFusedLocationToAttFused(@Nullable Location)` reading `static volatile cDeviceManager` (no TOCTOU double-read; rebased onto `sprint/2026-12-09_03_Nacht`) |
| `test/.../replay/OfflineTelemetryReplayHarness.kt` & `OfflineReplayModels.kt` | `1,317` / `320` | Test-only | Reused production `CanopyHeadingRecoveryHelper` before `effAcc <= gnssMaxAccuracyM`; preserved `CSV_HEADER` (`17` cols) & open-sky `AUTO == GPS` parity; added non-CSV `ekfStepJumpM` |
| `docs/architecture/detailed_design/fusion_ekf.md` | — | `REQ-PRO-114` | Synced SWE.3 collaborators, leaf-lock threading, exact post-rebase LoC counts, `CanopyHeadingRecoveryHelperTest`, and Change History (`v1.0.25`) |

---

## 2. Verification Evidence (Tier-1 Targeted Suites, Archived Field Replays & Auto-Gate)
- **Stage 6 Bounce 1/5 Heal Verification (`22124ccf` rebased onto `sprint/2026-12-09_03_Nacht`)**:
  - Verified all `5` required Stage 6 Bounce 1/5 fixes: (1) `-500..2,500 ms` HAL delivery-skew window & dead `fusedBearingDeg` removal (`CanopyHeadingRecoveryHelper.kt`); (2) `!isStationary && !isCanopyFallbackActive && rawAcc <= 20 m` Doppler-heading gate in live & replay + split `clearCleanSkyChordAnchor()` preserving canopy chord ring (`AttFusedHorizontalController.kt` `835/850` LoC, `isTrustedDopplerHeading()`/`applyOfflineHeading()` Detekt `CyclomaticComplexMethod` clean); (3) replay `coldStartHelper.evaluateStep()` aligned to `accTrustedRaw` (`OfflineTelemetryReplayHarness.kt`); (4) single local `AttFusedDevice att` capture in `BANALService.forwardGoogleFusedLocationToAttFused()`; (5) targeted negative-skew (`-50 ms` accepted vs `-1,000 ms` rejected) and degraded `37 m` `> 3 m/s` bogus-bearing Doppler/chord-ring isolation tests (`CanopyHeadingRecoveryHelperTest`, `SpeedAndLocationDevice_ATTFusedTest`).
- **Tier-1 Dependent & Contract Gradle Suites (`741/741 Android PASS` across `73` suites + `25/25 Python PASS` across `2` suites, `0` fail, `0` err, `0` skip via `auto_gate.py` on `22124ccf`; core `10` suites `167/167 PASS`)**:
  - `AttFusedDeviceTest` (`18/18`, `@Tst("TST-FIL-078.2")`), `SpeedAndLocationDevice_ATTFusedTest` (`53/53`, `@Tst("TST-FIL-078.2")` incl. Stage-6 Bounce 1/5 `> 3 m/s` degraded canopy Doppler regression), `SpeedAndLocationDeviceGoogleFusedTest` (`8/8`)
  - `AttFusedTimestampNormalizerTest` (`4/4`, `@Tst("TST-FIL-078.2")`), `CanopyHeadingRecoveryHelperTest` (`3/3`, `@Tst("TST-FIL-078.1")`, `@Tst("TST-FIL-078.2")`), `UnicycleOdometryEkfTest` (`26/26`, `@Tst("TST-FIL-078.1")`, `@Tst("TST-FIL-078.2")`)
  - `OfflineTelemetryReplayHarnessTest` (`35/35`, `@Tst("TST-FIL-078.3")`, `@Tst("TST-FIL-074.3")`, `@Tst("TST-FIL-077.3")`)
  - `ArchitectureConformanceContractTest` (`14/14`), `DetailedDesignParityContractTest` (`3/3`), `InterfaceSignatureDriftContractTest` (`3/3`)
- **Archived Pixel 10 Field Telemetry Replays (`OfflineTelemetryReplayHarnessTest`)**:
  - `2026-12-07_173436` (`rauskommen #8` `150°` SE canopy turn): `AUTO` -> `GROUND TRUTH: PASS`, `ekfDist = 7,522.3 m`, `ertsDist = 7,234.0 m`, `minEkfSpd(2270..2308) = 2.19 m/s`, `maxExitJump(2306..2308) = 2.26 m`; pure `GPS` -> `GROUND TRUTH: PASS`, `ekfDist = 7,484.1 m`, `minEkfSpd = 1.79 m/s`, `maxExitJump = 3.02 m` (eliminating `0.00 m/s` stall and `108–131 m` snap).
  - `2026-12-02_190618` (shadowed rear-hip run, `TST-FIL-074.3`): `dist = 5,342.3 m`, `spdSum = 5,329.4 m` (within `5,203..5,416 m`), `maxJ = 3.26 m`, `0` jumps `> 4.5 m`.
  - `2026-12-05_090645` (`ekfDist = 2,753.2 m`) & `2026-12-06_094746` (`ekfDist = 2,294.4 m`): both `GROUND TRUTH: PASS` with zero indoor-stop fallback activation.
- **Governance & Auto-Gate**: `python3 tools/verify_requirement_governance.py` (`exit 0`, 100% parity), `tools/auto_gate.py --ticket ATT-10294 --tier tier-a --base-ref sprint/2026-12-09_03_Nacht --write-bundle --advance-jira` (`PASS`, `741` Android + `25` Python, diff-scoped Detekt `0` findings across `14` `.kt` files, SHA-256 manifest archived at `docs/engineering/test_evidence/tickets/ATT-10294/manifest.json`).
- **Runtime / Emulator Scope (`Rule 3.3`)**: `check-install-required` reports `INSTALL_REQUIRED=true` (`8` Android service/odometry runtime files, `0` UI/Compose/string/DB edits); live `emulator-5554` runtime verification runs in Stage 6 Cold Review.

---

## 3. Acceptance Criteria Sign-Off
| Criterion | Verification Method & Evidence | Verdict |
| :--- | :--- | :---: |
| **AC-1 (Post-Stop Heading Unlock & Smooth SE Canopy Trail Recovery on `2026-12-07_173436`)** | `UnicycleOdometryEkfTest`, `CanopyHeadingRecoveryHelperTest`, `SpeedAndLocationDevice_ATTFusedTest`, `AttFusedDeviceTest`, `OfflineTelemetryReplayHarnessTest` (`AUTO`: `minSpd = 2.19 m/s`, `maxExitJump = 2.26 m`; `GPS`: `minSpd = 1.79 m/s`, `maxExitJump = 3.02 m`; `GROUND TRUTH: PASS`) | **MET** |
| **AC-2 (Zero Indoor-Stop / Shadowed-Run / Unit Regression)** | `2026-12-05_090645`, `2026-12-06_094746`, `2026-12-02_190618` (`5,342.3 m`, `0` jumps), `AttFusedTimestampNormalizerTest` non-clamping clock, and `741/741` Android + `25/25` Python PASS (`167/167` across the `10` core targeted & contract suites) | **MET** |
