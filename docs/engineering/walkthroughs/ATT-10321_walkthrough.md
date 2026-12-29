# Stage 5 Verification Walkthrough: ATT-10321 — ERTS Cross-Pause Baro-Bias Coupling, Wheel Arc-Length Preservation & MSL Hygiene

**Ticket**: [ATT-10321](https://atrainingtracker.atlassian.net/browse/ATT-10321) | **Parent Epic**: [ATT-166](https://atrainingtracker.atlassian.net/browse/ATT-166) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Requirements / Tests**: `REQ-FIL-076` (`.1`–`.3`) `[Verified]` / `TST-FIL-076` (`.1`–`.3`) `[Verified]` | **Localization Parity**: `N/A - 0 string changes`  
**Evidence Bundle**: `docs/engineering/test_evidence/tickets/ATT-10321/` | **Author**: AI Agent 1 (Lane 3 Author) | **Date**: 2026-12-08

---

## 1. Delivered Changes & LoC Compliance
- **Cross-Pause Backward $b_{\text{baro}}$ RTS & Accuracy-Weighted GPS Variance (`REQ-FIL-076.1`)**:
  - `ExtendedRtsAltitudeSlopeSmoother.kt` (`1,096 / 1,105` LoC): Added defaulted `referenceIsGps` & `referenceAccuracyMeters` on `RawAltitudeSample`, accuracy-weighted GPS variance $\max(64.0, (1.5 \cdot \text{clamp}(\text{acc}, 5.0, 50.0))^2)$ (matched at tick-0 `p[0][0]`), `prevEndAltVarM2 <= 9.0` same-location forward-pin guard, standstill-safe `max(P_h, P_b)` datum-bias variance, `n == 1` early-return metadata, and Huber-gated (`3.0σ`) backward cross-pause $b_{\text{baro}}$ RTS pass (skipping `isSameLocationPause`, `postPauseEquilibrationActive`, `hasBaroResetStep`; preserving `slopePercent`, `verticalSpeedMps`, `ascentM`, `descentM`).
  - `ErtsPostWorkoutRecomputer.kt` (`1,495 / 1,497` LoC, `1,500` monolith cap): Propagated `referenceIsGps` (at end of `RawSampleRow`) and `referenceAccuracyMeters = row.accuracyM` into `RawAltitudeSample` without touching device-attributed columns (`REQ-FIL-017.3`).
- **Calibrated Wheel-Odometry Arc-Length Preservation (`REQ-FIL-076.2`)**:
  - `ExtendedRtsOdometrySmoother.kt` (`1,139 / 1,140` LoC): Aligned `WHEEL_SPEED_VARIANCE_MPS2 = 0.05` with live `ATT Fused`, added `isIsolatedWheelSpeedSpike()` (`ISOLATED_WHEEL_SPIKE_VARIANCE_MPS2 = 25.0`) damping uncorroborated 1-tick moderate (`+10 m/s` / `2×`) wheel-slip spikes, decoupled forward `[E, N] <-> v` on wheel-active GNSS updates, and extended `smoothSnapshots(..., wheelSpeedActiveMask)` to decouple `fNext`, `pNextPrior`, AND `pCurrPost` (`pCurrPostWork`) across wheel-active GNSS-dropout boundaries.
- **4-Tier MSL Geoid Reference Hygiene & API 26–33 Parity (`REQ-FIL-076.3`)**:
  - `Egm96GeoidModel.kt` (`137 / 140` LoC): Pure-Kotlin offline global `10°×10°` (`19×37`, `~1.4 KB` decimeter `Short`) bilinear EGM96 grid sampled from official NGA `egm96-15.pgm` (`0` Gradle deps, `0` I/O).
  - `MslAltitudeResolver.kt` (`159 / 160` LoC): `@JvmStatic` 4-tier MSL resolver checking `LocationCompat.hasMslAltitude` before `!hasAltitude()`, guarding missing/non-finite altitudes & Null-Island `(0.0, 0.0)`, isolating ONE shared `@RequiresApi(34)` `AltitudeConverter` with non-mutating `Location(loc)` copies & deduplicated off-main-thread warm-up (`0` threads on `SDK_INT == 0`), `50 km` regional cache, and offline `Egm96GeoidModel` fallback eliminating API 26–33 blackout.
  - Wired into `AttFusedDeviceHardwareHelper.kt` (`514 / 530` LoC, `@JvmOverloads`), `AttFusedDevice.kt` (`629 / 632` LoC), `AttFusedHorizontalController.kt` (`846 / 846` LoC, `0`-LoC delta, `850` cap), and `SpeedAndLocationDevice.java` (`910 / 920` LoC, skipping `mAltitudeSensor.newValue` on `null`).
- **Living Documentation Sync**: Promoted `REQ-FIL-076` (`req_tracking_cockpit_part3.md` `v1.0.190`), `TST-FIL-076` (`tst_tracking_cockpit_part2.md` `v1.0.205`), `docs/requirements.md`, `docs/tests.md`, `docs/system/system_software_traceability.md` & `sysreq_live_tracking.md` (`v2.0.2`), and SWE.3 `docs/architecture/detailed_design/fusion_ekf.md` (`v1.0.22`).

---

## 2. Verification Summary (`137 / 137` Tier-1 Targeted & Contract PASS)
All 12 targeted unit & contract suites ran clean via `parallel_sprint_lock.py --verify-warm --ref feature/ATT-10321 -- ./gradlew :app:testDebugUnitTest --rerun ...` (11 new `@Tst("TST-FIL-076.*")` methods; `0` failures, `0` skipped):

| Test Suite | Result | Verified ACs & Invariants |
| :--- | :--- | :--- |
| `ExtendedRtsAltitudeSlopeSmootherTest` | **26 / 26 PASS** | `TST-FIL-076.1` (`2026-12-08_060525` moving & standstill-ending `max(P_h, P_b)` cliff `<= 2.0 m`, unanchored baro + `n == 1` Segment 0 & trailing metadata, `isSameLocationPause` double-count skip, `TST-FIL-045.3` `610 s` `+12 m` weather shift, `TST-FIL-060` shop/relocated pauses) |
| `ErtsPostWorkoutRecomputerTest` | **30 / 30 PASS** | `TST-FIL-076.1` (`referenceIsGps`/`referenceAccuracyMeters` wiring, immutable device columns `REQ-FIL-017.3`) |
| `ExtendedRtsOdometrySmootherTest` | **23 / 23 PASS** | `TST-FIL-076.2` (90° turns + GNSS dropout `pCurrPost` decoupling `<= 0.8%` arc-length error, moderate `2×` & large slip gating, `REQ-FIL-070.3` `0.0 m` stops) |
| `MslAltitudeResolverTest` | **1 / 1 PASS** | `TST-FIL-076.3` (4-tier precedence, `hasMslAltitude` before `hasAltitude`, non-mutating copy, `50 km` cache, `sdkInt = 33` NGA EGM96 global benchmarks, Null-Island `null`, `0` threads on `SDK_INT == 0`) |
| `AttFusedDeviceTest`, `AttFusedDeviceHardwareHelperTest`, `AttFusedRunningDynamicsTest` | **20 / 20 PASS** | `TST-FIL-076.3` (MSL hygiene in vertical fusion, Null-Island rejection, pre-start/DEM grace & running dynamics parity) |
| `SpeedAndLocationDeviceGoogleFusedTest`, `SpeedAndLocationDeviceResilienceTest` | **17 / 17 PASS** | `TST-FIL-076.3` (`ALTITUDE (Google Fused)` EGM96/cache MSL conversion, Null-Island skip, raw `GNSS_FUSED` sidecar untouched) |
| `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`, `InterfaceSignatureDriftContractTest` | **20 / 20 PASS** | Monolith LoC caps, SWE.3 `fusion_ekf.md` parity, interface/ABI signature stability |

---

## 3. Governance & Handoff Status
- **Requirement Governance**: `python3 tools/verify_requirement_governance.py --sync-indexes` PASS (`0` errors).
- **Automated Gate & Evidence Bundle**: `tools/auto_gate.py --ticket ATT-10321 --tier tier-a --base-ref sprint/2026-12-08_02_Spät --write-bundle --advance-jira` — SHA-256 manifest committed under `docs/engineering/test_evidence/tickets/ATT-10321/`.
- **Branch Discipline (`REQ-PRO-125`)**: Committed cleanly on `feature/ATT-10321` (NOT merged to `sprint/2026-12-08_02_Spät`); ready for Stage 6 Second-Vendor Cold Review (`Final Review (Agent)`).
