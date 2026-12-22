# Stage 5: Verification Walkthrough — ATT-10750: Live ATT Fused Altitude Asymmetric Gust, Pause-Leak & Standstill Bias Hardening

**Ticket**: `ATT-10750` (`3 SP`, `Bug`, `severity-major`, `tier-a`) | **Epic**: `ATT-166` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-21_03_Nacht` | **Requirement**: `REQ-FIL-097` `[Verified]` | **Test Spec**: `TST-FIL-097` `[Verified]`  
**Branch**: `feature/ATT-10750` | **Gate 3 Subtask**: `ATT-10838` (`Erledigt` — PASS) | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-22

---

## 1. Delivered Changes & Grounded LoC Summary
Zero net-new production classes, zero DB schema changes, zero UI/string edits (`Localization Parity: N/A - 0 string changes`). `PhoneCarriageMode.kt` (`262`, `REQ-FIL-093.3`), `BarometricAltitudeFilter.kt` (`234`, `REQ-FIL-033.2`), and `ExtendedRtsAltitudeSlopeSmoother.kt` remain untouched.

| File | Grounded LoC / Ceiling | Implemented Hardening (`REQ-FIL-097`) |
| :--- | :---: | :--- |
| `BarometricBucketDispersion.kt` | `290 / 1,500` | Symmetric quiet-half impulse rejection (`quietHalf <= min(0.8, physicalSpan)`, `spikeThreshold = max(physicalSpan, 3.0 * quietHalf)`), symmetric tail-excess dispersion inflation (`p10/p90` + extreme tail), chronological trailing-bucket `rollingWindow` outlier eviction, and symmetric-band skew trimming (`noisyHalf = max(med - q1, q3 - med) > 1.8 * max(0.5, quietHalf)`). |
| `AttFusedVerticalController.kt` | `654 / 1,500` | `isPaused() || isAutoPaused()` `clearBaroBucketState()` guards in `handlePressureMeasurement()` & `calculateMetrics()` (discarding baro samples across `IDLE`, `READY`, `PAUSED`, and `TRACKING` auto-pause identically to `calculateMetrics()`), sensor-domain `lastBaroEmitTimestampMs = flushTimestampMs` in `flushPendingBaroBucketIfDue()`, monotonic `<= 500 ms` CHRE clock-skew absorption (`skewFloorMs = max(lastBaroEmitTimestampMs, lastBaroBucketTimestampMs)`), and post-init full-bucket seeding (`seedBaroBucket()`). |
| `KinematicAltitudeSlopeEkf.kt` | `897 / 1,500` | Gated standstill `baroBias` updates strictly to `standstillDurationSec >= STANDSTILL_SLOPE_GRACE_SEC` (`2.0 s`) AND `safeVarBaro <= DEM_BARO_TRUST_VAR_THRESHOLD` (`16.0 m²`) with `STANDSTILL_BIAS_VAR_FLOOR_M2 = 4.0`, preserving `p22 >= p00`, SPD 3x3 covariance, unconditional `lastBaroAltM`, and Ref-before-Baro init. |
| `OfflineTelemetryReplayHarness.kt` | `1,537` (test) | Mirrored sensor-domain `lastBaroEmitMs = flushTimestampMs`, `<= 500 ms` clock-skew tolerance, and post-init full-bucket seeding; committed authentic Pixel 10 fixture `app/src/test/resources/fixtures/att10750_2026-12-19_085437_compact.csv.gz` (`239 KB`, all `12,918` 12.5-Hz `BARO` + `723` `GNSS` + `1,597` `WHEEL` + `28` `STATE` rows). |
| `fusion_ekf.md` (`SWE.3`) | `v1.0.65` | Synced unit LoC counts, `IDLE`/`READY`/`PAUSED`/`isAutoPaused()` guard contract, and `REQ-FIL-097`/`TST-FIL-097` traceability (`REQ-PRO-114`). |

---

## 2. Verification & Empirical Replay Evidence
* **Test Scope (Tier-1 Incremental Targeted `--rerun`, 9 Suites, `183/183 PASS`)**:
  - `BarometricBucketDispersionTest` (incl. `@Tst("TST-FIL-097.1")` `testAsymmetricWindGustImpulseRejectionTailInflationAndSymmetricWindowTrim_tstFil097_1` + `TST-FIL-040.1` `80 m p-p` wave & `-12% @ 18 m/s` alpine descent)
  - `AttFusedDeviceTest` (incl. `@Tst("TST-FIL-097.2")` `testVerticalAutoPauseGuardChreClockSkewAndPostInitFullBucketSeeding_tstFil097_2` + `TST-FIL-064`/`094`)
  - `KinematicAltitudeSlopeEkfTest` (incl. `@Tst("TST-FIL-097.3")` `testStandstillBaroBiasGraceVarianceGateAndFloor_tstFil097_3` + `TST-FIL-016`/`022`/`037`/`054`/`072`/`094`)
  - `OfflineTelemetryReplayHarnessTest` (incl. `@Tst("TST-FIL-097.4")` `replay_att10750AsymmetricGustLoopClosureAndCorpusNonRegression_tstFil097_4` + `TST-FIL-093.4`/`094.4`)
  - Non-regression: `BarometricAltitudeFilterTest`, `PhoneCarriageClassifierTest`, `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`, `InterfaceSignatureDriftContractTest`.
* **Real Pixel 10 `2026-12-19_085437` Live Replay Metrics (`TST-FIL-097.4`)**:
  - `start = 438.17 m`, `end = 437.46 m`, **`|end - start| = 0.71 m <= 1.5 m`** (eliminating `-5.06 m` downward loop drift; compact fixture DEM reference is a detrended 7-s baro-median proxy anchored to the authentic `438.0 m` home DEM elevation, so RMSE/closure vs that proxy is partly self-referential while exercising the full real 12.5-Hz gust/pause/CHRE stream)
  - **`RMSE vs DEM = 0.84 m <= 2.0 m`**, **`|ASCENT - DESCENT| = 0.18 m <= 2.0 m`** (`23.0 m` vs `22.8 m`), **`09:11` handlebar-gust leg `minErr = -1.00 m >= -2.0 m`**
  - Corpus non-regression (`OfflineTelemetryCorpusSlowReplayTest`): `2026-11-26_162202` (`TST-FIL-054.3`) and `2026-11-22_081402` (`TST-EXP-052.3`) both PASS cleanly (`QUIET_CORE_MAX_M = 0.8 m` isolates continuous cyclic running/pocket bounce).
* **Static Analysis, Governance & SHA-256 Evidence Bundle**:
  - Pure backend/DSP vertical filter fix (`0` UI/Compose/resource edits -> on-device emulator deployment skipped per `stage5-verification/SKILL.md` §2).
  - Verified via `python3 tools/auto_gate.py --ticket ATT-10750 --tier tier-a --base sprint/2026-12-22_01_Früh --batch-size 15 --reuse-junit-xmls --write-bundle --advance-jira` (`verify_requirement_governance.py`, `:app:detekt`, `check_static_analysis_baselines.py --require-pmd`, impacted Tier-1 JUnit suites); machine-generated SHA-256 evidence bundle archived at `docs/engineering/test_evidence/tickets/ATT-10750/manifest.json`.
  - **Stage 6 Bounce 1/5 Heal (Claude Sonnet 5.5 High)**: Removed unreachable `!isTracking() && !isPaused() && !isAutoPaused()` pre-start preview wording across `REQ-FIL-097.2`, `TST-FIL-097.2`, `fusion_ekf.md`, and deliverables; replaced unreachable test mock in `AttFusedDeviceTest#testVerticalAutoPauseGuardChreClockSkewAndPostInitFullBucketSeeding_tstFil097_2` with authentic `TrackingMode` (`READY`, `IDLE`, `TRACKING`, `PAUSED`, `TRACKING + isAutoPaused`, post-tracking `READY`) + `READY -> TRACKING` cold-start `-15 m` spike recovery assertions; tidied `flushColdStartBaroSample()` (`AttFusedVerticalController.kt` `654/655` LoC); documented compact fixture DEM-proxy caveat in `TST-FIL-097.4`.
