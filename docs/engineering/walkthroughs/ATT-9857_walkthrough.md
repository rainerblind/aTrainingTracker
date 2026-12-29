# Stage 5 Walkthrough & Verification: ATT-9857 — ERTS Cross-Pause Altitude Continuity & Bias Equilibration

**Ticket**: [ATT-9857](https://rainerblind.atlassian.net/browse/ATT-9857) (`tier-a`, `2 SP`, Bug) | **Gate 3**: [ATT-9887](https://rainerblind.atlassian.net/browse/ATT-9887) (`Erledigt`) | **Epic**: [ATT-166](https://rainerblind.atlassian.net/browse/ATT-166)  
**Target Release**: `V5.0.0` | **Sprint**: `2026-11-29_01_Früh` (`492`) | **Branch**: `feature/ATT-9857` | **Date**: 2026-11-29  
**Requirements & Tests**: `REQ-FIL-060` (`req_tracking_cockpit_part3.md` `v1.0.101`) $\leftrightarrow$ `TST-FIL-060` (`tst_tracking_cockpit_part2.md` `v1.0.110`) -> **`[Verified]`**  
**Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-9857/`](../test_evidence/tickets/ATT-9857/)

---

## 1. Implementation Summary & LoC Budgets
- **`ExtendedRtsAltitudeSlopeSmoother.kt` (`975 / 980` target, `<= 1,500` cap, `0` added-line Detekt findings)**:
  - Appended defaulted `pauseDisplacementMeters: Double? = null` to `RawAltitudeSample` and threaded `SegmentContinuityPrior` (`hasPriorSegment`, `fallbackInitialAlt`, `inheritedBaroBias`, `prevEndRefAltM`, `prevEndAnchorAltM`) across pause segments (`segIndex == 0` stays bit-identical).
  - Implemented symmetric `10 s` boundary reference scans (`resolveInitialSegmentReference()`, `resolveTrailingSegmentReference()` returning `Double.NaN` after `> 10 s` DEM outages) and `isSameLocationPauseSegment()` (`<= 100 m` horizontal displacement, `<= 10 m` elevation diff), seeding tight `x[0] = fallbackInitialAlt` (`p[0][0] = 0.25 m²`, `p[2][2] = 400.0`, `hasSeenReference = true`).
  - Added `computePostPauseBaroBiasDriftM()` strictly within `POST_PAUSE_DRIFT_WINDOW_MS = 180_000L` (`180 s = 4 * tau_qBias`) using a 5-sample sliding median over paired `dBaro - dRef`, excluding urban DEM cliffs (`REQ-FIL-048.2`) and isolating barometer reset steps via `sawResetSinceLastPair` even on `referenceAltitudeM == null` (`REQ-STB-025.4`).
  - Applied decaying `qBias(t)` (`tau = 45 s`) and `varBaro` scaling (`tau = 25 s`) strictly when `biasDriftSpanM > 2.0 m` symmetrically across **both** `isStandstill` and moving branches, plus continuous `anchorAlt` carryover (`REQ-FIL-060.3`) with `0.0 m` ascent/descent at `k == 0`.
- **`ErtsPostWorkoutRecomputer.kt` (`1,428 / 1,430` target, `<= 1,500` cap, `0` added-line Detekt findings)**:
  - Added DRY `computePauseDisplacementMeters()` reusing `GeoUtils.haversineDistanceMeters()` + `ExtendedRtsOdometrySmoother.hasValidGnssFix()` (Null-Island `(0.0, 0.0)` safe, bounded by adjacent `isPauseBoundary()` limits & `<= 10 s` forward cap, preferring `smoothedOdometry` only on valid raw fixes) and wired it into `runAltitudeSmoothing()`.
- **SWE.3 & Scope Invariants**: Updated `docs/architecture/detailed_design/fusion_ekf.md` (`v1.0.2`). Zero edits to live `KinematicAltitudeSlopeEkf`, `AltitudeAndSlopeDevice_ATTFused`, `ExtendedRtsOdometrySmoother`, `PhoneCarriageMode`, `GeoUtils`, SQLite schemas, UI, `strings*.xml` (`N/A - 0 string changes`), or `ANT-Android-SDKs`.

---

## 2. Tier-1 Targeted Verification Matrix (`159/159` PASS)
*Scope: Tier-1 incremental `--rerun` across `10` modified, adjacent, and contract suites via `--verify-warm` (`159/159` PASS, `0` failed, `0` errors, `0` skipped, `0` new Kotlin compiler warnings, `0` added-line Detekt findings across all 4 modified `.kt` files).*

| Test Suite (`app/src/test/...`) | Count | Result | Verified `TST-FIL-060` Scope |
| :--- | :---: | :---: | :--- |
| `ExtendedRtsAltitudeSlopeSmootherTest` | `20/20` | **PASS** | `TST-FIL-060.1`–`.3`: `114905` (`3` cycling modes + sharp `+6.5 m` + standstill resume), `090621`, `4`-pause closed loop, ski-lift & `500 m` XY relocation, `> 10 s` trailing DEM outage, delayed DEM / Ref-before-Baro, `180 s` late-ride weather drift + early `+12 m` cycling & walking urban DEM plateaus, unpaired & paired resets, `1–2` tick spikes, real `+20 m` climb, single-segment parity |
| `ErtsPostWorkoutRecomputerTest` | `27/27` | **PASS** | `TST-FIL-060.4`: `computePauseDisplacementMeters()` (stationary, `500 m` transport, Null-Island/NaN rejection, adjacent-pause & `10 s` forward caps) + end-to-end `114905` SQLite recomputation with untouched device columns |
| `ExtendedRtsOdometrySmootherTest`, `KinematicAltitudeSlopeEkfTest`, `AltitudeAndSlopeDevice_ATTFusedTest`, `TrackerServiceErtsFinalizationTest` | `67/67` | **PASS** | Adjacent odometry, live EKF/device, and finalization non-regression |
| `OfflineTelemetryReplayHarnessTest` | `26/26` | **PASS** | Archived Pixel 10 replay non-regression |
| `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`, `InterfaceSignatureDriftContractTest` | `19/19` | **PASS** | LoC ceilings, `fusion_ekf.md` SWE.3 symbol parity, public ABI stability |

---

## 3. Governance, Non-UI Scope & Stage 6 Readiness
- **UI / Emulator / Localization**: Non-UI pure-JVM algorithm & post-workout recomputer fix (`0` UI/resource/string changes, `N/A - 0 string changes`); per `stage5-verification/SKILL.md` §2, APK emulator deployment is skipped.
- **Governance & Evidence**: `verify_requirement_governance.py --sync-indexes` and `--base-ref sprint/2026-11-29_01_Früh` PASS; machine-generated JUnit XML + SHA-256 manifest archived under [`docs/engineering/test_evidence/tickets/ATT-9857/`](../test_evidence/tickets/ATT-9857/).
- **Branch State**: `feature/ATT-9857` preserved intact (not merged onto `sprint/2026-11-29_01_Früh`) ready for independent Stage 6 Cold Review.
