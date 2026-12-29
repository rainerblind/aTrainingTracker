# Stage 2 Requirement & Test Specification: ATT-10293 — ERTS Canopy Velocity-Collapse Immunity, Unanchored-Standstill Altitude Protection & Indoor-Stop Parity

**Ticket**: [ATT-10293](https://atrainingtracker.atlassian.net/browse/ATT-10293) | **Parent Epic**: [ATT-166](https://atrainingtracker.atlassian.net/browse/ATT-166) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Reserved IDs**: `REQ-FIL-077` (`.1`–`.3`), `TST-FIL-077` (`.1`–`.3`) | **Localization Parity**: `N/A - 0 string changes`  
**Author**: AI Agent 1 (Lane 3 Author) | **Date**: 2026-12-09

---

## 1. Formal Requirement Specification (`REQ-FIL-077`)
- **Title**: ERTS Canopy Velocity-Collapse Immunity, Unanchored-Standstill Altitude Protection & Indoor-Stop Multipath Parity (`ATT-10293`) `[Planned]`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-008`, `SYSREQ-TRK-010`
- **Priority**: High | **Type**: Functional | **Verification Method**: Unit
- **Implementation**: `ExtendedRtsOdometrySmoother.kt`, `ExtendedRtsAltitudeSlopeSmoother.kt`, `OfflineTelemetryReplayHarness.kt`

### Normative Clauses
1. **Direct-Speed `[E, N, ψ, b_ωz] ⊕ [v]` Decoupling & Indoor-Stop Multipath Pinning (`REQ-FIL-077.1`)**:
   - `ExtendedRtsOdometrySmoother.isStationarySample()` and `dismountOverride` SHALL require trusted GNSS horizontal accuracy (`accuracyMeters == null || accuracyMeters <= 20.0 m`) before GNSS speed can override `carriageMode == STATIONARY` (`> 0.25 m/s`) or `wheelStoppedConfirmed` (`> 0.60 m/s`), preserving `TST-FIL-070.3` outdoor dismount walking (`acc <= 20 m`) and null-accuracy unit tests.
   - Forward GNSS Doppler updates (`validWheelSpeed == null`), `hasDirectSpeed`, `initialGatedSpeed`, and `updateDopplerHeading`/`updateOfflineHeading` SHALL share one `isDopplerSpeedTrusted(sample)` helper (using `validAccuracy(sample) > 0.0`): rejecting `acc > 50.0 m` (`MAX_DOPPLER_GNSS_ACCURACY_METERS`) OR `acc > 20.0 m` in non-running/non-cycling modes (`STATIONARY`, `WALKING_TRANSITION`, `UNKNOWN`), preventing velocity freeze, multipath `initialSpeed` seeding, and untrusted bearing ingestion.
   - Whenever a contiguous segment contains direct non-stationary speed observations (`wheelSpeedMps` or finite `trustedDopplerSpeed`), `ExtendedRtsOdometrySmoother` SHALL decouple `[E, N, ψ, b_ωz]` from `[v]` in forward `ekf.updateGnssPosition(..., decoupleVelocity = true)` and backward `smoothSnapshots(..., velocityDecoupled = true)` (zeroing row/col `2` cross-covariances `P[2][j] = P[j][2] = 0` for `j != 2` and `F[0..1][2] = 0`), while retaining coupled `[E, N] <-> v` estimation on no-direct-speed / coarse-untrusted-GPS segments.
2. **Unanchored-Standstill Covariance Protection, Delayed-Ref QNH & Pocket-Extraction Baro Guard (`REQ-FIL-077.2`)**:
   - On Baro-before-Ref segments (`hasReference && hasBaroData && firstSample.referenceAltitudeM == null`), `ExtendedRtsAltitudeSlopeSmoother` SHALL select `initialAlt` from the first finite `referenceAltitudeM` before falling back to `rawAltitudeM` and seed `x[2] = firstSample.rawAltitudeM - initialAlt` when `firstSample.rawAltitudeM.isFinite()`.
   - During `isStandstill` barometer updates, `ExtendedRtsAltitudeSlopeSmoother` SHALL skip `hVec = [0, 0, 1]` bias updates while `!hasSeenReference` WITHOUT setting `hasSeenBarometer = true` (preserving `isInitialBaroLock` for the first applied baro tick even when tick 0 is `NaN`), and SHALL enforce `p[2][2] = max(p[2][2], p[0][0])` after anchored standstill bias updates.
   - On moving barometer updates, `ExtendedRtsAltitudeSlopeSmoother` SHALL apply an `O(N)` overflow-safe (`!exceedsWindowMs`) `±5 s` standstill-boundary pocket-extraction variance multiplier (`6.0×`) and cyclic sign-reversing barometric jitter adaptive variance (`JITTER_D2_THRESHOLD_M = 0.20`, `MAX_ADAPTIVE_VAR_BARO = 25.0`, strictly `0.0` on monotonic climbs, reset on `isStandstill`, `isBaroResetStep`, `isInitialBaroLock`, and `!rawAltitudeM.isFinite()`).
3. **Offline Replay Harness Freshness & GPS Reference Tagging Parity (`REQ-FIL-077.3`)**:
   - `OfflineTelemetryReplayHarness.emitUpToSecond()` SHALL emit `null` GNSS fields when stale (`> 5 s`), emit fresh-only `wheelSpeedMps` + `wheelStoppedConfirmed` from `wheelEvalEmit`, use `freshRef` for baro-free `altInput` fallback, and populate `RawAltitudeSample` with fresh GNSS reference + `referenceIsGps = true` + `referenceAccuracyMeters = lastGnssAltAcc` (`REQ-FIL-076.1` parity).

### Chesterton's Fence (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Net-new `REQ-FIL-077` refining `REQ-FIL-017.1`/`.2`, `REQ-FIL-032.3`, `REQ-FIL-033.1`, `REQ-FIL-036.3`, `REQ-FIL-048.2`, `REQ-FIL-070.3`, `REQ-FIL-076.1`/`.2`, `REQ-EXP-052`.
2. **Historical Origin & Commit Trace**: `ATT-7750`, `ATT-9063`, `ATT-9064`, `ATT-9158`, `ATT-9693`, `ATT-9955`, `ATT-10321`.
3. **Root Reason for Existing Formulation**: Standstill `hVec = [0, 0, 1]` updates assumed a converged datum; `[E, N] <-> v` decoupling previously targeted stationary/discontinuity/wheel-active steps only; `isStationarySample` predated indoor-shop multipath logs.
4. **Preservation of Core Invariants**: Preserves lat/lon-only `[E, N] <-> v` coupling, `TST-FIL-070.3` outdoor dismount walking, `TST-FIL-017.2` delayed-anchor convergence, monotonic climb fidelity, `TST-FIL-045`/`060`/`076` pause/weather/wheel/datum contracts, `REQ-FIL-017.3` device-column immutability, `< 100 ms` 14,400-sample runtime, and `0` UI/string/DB edits.

## 2. Acceptance Criteria (Given-When-Then)
- **AC-1 (`REQ-FIL-077.1`, `REQ-FIL-077.2`)**: *Given* `2026-12-07_173436` (`48 s` stop + ~150° turn + canopy GNSS `acc = 20–56 m` at `t = 2264..2308 s` + `70 s` Baro-before-Ref cold start), *When* ERTS runs via `:app:replayRawTelemetry`, *Then* `t = 2266..2306 s` maintains non-zero running speed (zero `> 5 s` `0.0 m/s` plateaus while cadence `> 70` spm), distance lands within `7,406 ± 250 m`, ascent lands within `80 ± 25 m`, `t = 2195..2320 s` stays free of `±35%` slope spikes, and `GROUND TRUTH: PASS`.
- **AC-2 (`REQ-FIL-077.1`, `REQ-FIL-077.3`)**: *Given* indoor multi-stop errands `2026-12-05_090645` (`2,524 ± 200 m`) and `2026-12-06_094746` (`2,223 ± 180 m`), *When* replayed via `:app:replayRawTelemetry`, *Then* both pass `GROUND TRUTH: PASS` with zero indoor-stop inflation and `100%` pass rate across all existing ERTS and replay suites.

## 3. Test Specification & Traceability Matrix (`TST-FIL-077`)
| Test ID | Target Suite (`app/src/test/...`) | Verification Scope (`9` `@Tst` Methods) | Maps To |
| :--- | :--- | :--- | :--- |
| `TST-FIL-077.1` | `ExtendedRtsOdometrySmootherTest.kt` | Post-stop `150°` turn under `45 s` canopy GNSS (`acc = 35–47 m`, zero freeze/overshoot); indoor `STATIONARY`/`wheelStopped` + `WALKING_TRANSITION` multipath pinning vs outdoor `acc = 5 m` dismount walking; coarse-GPS (`acc = 25..120 m`) non-wheel velocity-freeze / multipath-seed / bearing-leak immunity & lat/lon-only `[E, N] <-> v` coupling preservation. | `REQ-FIL-077.1` |
| `TST-FIL-077.2` | `ExtendedRtsAltitudeSlopeSmootherTest.kt` | `70 s` Baro-before-Ref + `35 s` leading standstill (`+255 m` ISA offset, no `p[2][2]` collapse or `±35%` spikes) + tick-0-`NaN` unanchored-standstill `isInitialBaroLock` preservation; `±15 m` pocket-extraction bursts (`O(N)` overflow-safe `±5 s`) + cyclic stride jitter + `isInitialBaroLock`/NaN resets vs unattenuated `+8%`/`+12%` monotonic climbs. | `REQ-FIL-077.2` |
| `TST-FIL-077.3` | `OfflineTelemetryReplayHarnessTest.kt`, `ErtsPostWorkoutRecomputerTest.kt`, `ArchitectureConformanceContractTest.kt`, `DetailedDesignParityContractTest.kt`, `InterfaceSignatureDriftContractTest.kt` | Stale GNSS/wheel dropout null emission & fresh `referenceIsGps`/`referenceAccuracyMeters` parity; conditional archived Pixel 10 `2026-12-07_173436`, `2026-12-05_090645`, `2026-12-06_094746` `GROUND TRUTH: PASS`; LoC/ABI/SWE.3 parity. | `REQ-FIL-077.3` |
