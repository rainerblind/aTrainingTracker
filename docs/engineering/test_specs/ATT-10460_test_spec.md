# Stage 2 Requirement & Test Specification: ATT-10460 — Post-Workout Raw-Sidecar Pocket-PDR & Huber-IRLS RTS Refinement

**Ticket**: [ATT-10460](https://atrainingtracker.atlassian.net/browse/ATT-10460) | **Parent Epic**: [ATT-166](https://atrainingtracker.atlassian.net/browse/ATT-166) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Reserved IDs**: `REQ-FIL-084` (`.1`–`.4`, `req_tracking_cockpit_part4.md`), `TST-FIL-084` (`.1`–`.4`, `tst_tracking_cockpit_part3.md`) | **Localization Parity**: `N/A - 0 string changes` | **Revision**: `Rev 2` (Gate 3 `ATT-10526`)  
**Author**: AI Agent 1 (Lane 3 Author) | **Date**: 2026-12-13

---

## 1. Formal Requirement Specification (`REQ-FIL-084`)
- **Title**: Post-Workout Raw-Sidecar Pocket-PDR & Huber-IRLS RTS Trajectory Refinement (`ATT-10460`) `[Planned]`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-010`
- **Priority**: High | **Type**: Functional | **Verification Method**: Unit, Integration
- **Implementation**: `ErtsPostWorkoutRecomputer.kt`, `RawSensorSidecarFiles.kt`, `PhoneRawTelemetryReader.kt`, `ImpactGatedAttitudeEstimator.kt`, `PocketWalkingPdrEstimator.kt`, `ExtendedRtsOdometrySmoother.kt`, `RawSidecarPdrRtsRefiner.kt` *(planned Stage 4)*, `TridiagonalHuberRtsSolver.kt` *(planned Stage 4)*

### Normative Clauses
1. **Bounded Streaming Sidecar Ingestion & Timestamp Alignment (`REQ-FIL-084.1`)**:
   - Post-workout horizontal refinement SHALL stream `.phone_raw.csv.gz` records directly through 50-Hz impact-gated 3D attitude integration (`REQ-FIL-082`) and pocket thigh-swing stride/ZUPT estimation (`REQ-FIL-083`), including raw GNSS observations (leaving outage epochs without fresh raw GNSS unanchored) and wheel-channel detection, into compact 1-Hz primitive arrays occupying `< 2 MB` heap for 5-hour (`~18,000`-epoch) recordings without materializing raw rows in memory, halting stream inflation past the workout end and strictly aligning outputs 1:1 to persisted workout sample timestamps while excluding trimmed post-workout tails.
2. **Global Heading Alignment & Exact Tridiagonal Huber-IRLS RTS Smoothing (`REQ-FIL-084.2`)**:
   - For eligible walking segments with at least two clean straight raw GNSS chords (`acc <= 12.0 m`, `straightness >= 0.85`, `net >= 6.0 m`), the refiner SHALL self-calibrate bounded walking speeds (`[0.15, 2.30] m/s`, interpolating base speed across morphologically bridged 1–2 s ZUPT gaps), compute a phase-unwrapped smoothed non-causal heading offset `theta(t)` independently per pause-delimited active segment, and solve the exact $O(N)$ cancellation-free symmetric positive-definite tridiagonal Huber-IRLS RTS trajectory system (`n_irls = 6`, `huber_k = 2.0`, standstill ZUPT `sigma = 0.01 m`, pause decoupling across `dt > 5 s`) to emit finite, jump-free horizontal coordinates, speeds, bearings, and step distances.
3. **Automatic Post-Workout ERTS Composition, Immutability & Fallback (`REQ-FIL-084.3`)**:
   - During post-workout ERTS recomputation (requiring zero new UI, settings, or schema changes), the system SHALL automatically discover any non-empty finalized or crash-salvaged `.phone_raw.csv.gz` sidecar, compose raw-sidecar PDR refinement on walking segments with standard 1-Hz `ExtendedRtsOdometrySmoother` on cycling, wheel-sensor, running, or zero-chord indoor segments, apply a PDR-aware collapse sanity guard while preserving the `0.85` floor for standard 1-Hz ERTS, preserve all raw device-attributed columns byte-for-byte (`REQ-FIL-017.3`) plus leading/trailing `NULL` fixes (`REQ-FIL-017.8`), and fall back silently to standard 1-Hz ERTS whenever a sidecar is absent, truncated, corrupted, or missing `GYRO` or `ACC`.
4. **Empirical Corpus Fidelity & Non-Target Isolation (`REQ-FIL-084.4`)**:
   - Refining `2026-12-11_164256.phone_raw.csv.gz` over its `16,041` persisted walk epochs (`16:42:56–21:10:16`) SHALL yield total distance within `±5%` of `4,450 m` (`4,228..4,673 m`), standstill drift `< 10 m`, `0` track jumps `> 10 m/s`, clean-GPS (`acc <= 8 m`) median residual `<= 2.5 m`, and Outage 1 / 2 / 3 reconstructions within `< 15 m` endpoint or reference bounds while preserving `ExtendedRtsAltitudeSlopeSmoother` and all cycling (`#31`) and running (`#47`) corpus benchmarks with zero regressions.

### Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Net-new `REQ-FIL-084` (`req_tracking_cockpit_part4.md`) extending `REQ-FIL-017` (`ErtsPostWorkoutRecomputer.kt`) and refining `REQ-FIL-025.3` (`MIN_DISTANCE_DIVERGENCE_FACTOR = 0.85` strictly for PDR-refined trajectories).
2. **Historical Origin & Commit Trace**: `ATT-7750` (`REQ-FIL-017`), `ATT-8705` (`REQ-FIL-025.3`), `ATT-9348` (`REQ-EXP-045`), `ATT-10462` (`REQ-FIL-082`), `ATT-10461` (`REQ-FIL-083`).
3. **Root Reason for Existing Formulation**: `REQ-FIL-017` smoothed 1-Hz SQLite rows before high-rate `.phone_raw.csv.gz` sidecars existed; `0.85` prevented 1-Hz ERTS collapse on healthy GPS tracks without `+40%` standstill/indoor drift inflation.
4. **Preservation of Core Invariants**: Preserves `REQ-FIL-017.3` raw-column immutability, `REQ-FIL-017.5` `false` opt-in default & zero new UI/strings, `REQ-FIL-017.8` leading/trailing `NULL` integrity, `REQ-FIL-025.3` `0.85` floor for standard 1-Hz ERTS, `REQ-FIL-045.2` pause decoupling, `ExtendedRtsAltitudeSlopeSmoother`, and `0` SQLite schema changes.

---

## 2. Acceptance Criteria (Given-When-Then)
- **AC-1 (`REQ-FIL-084.2`, `REQ-FIL-084.4`)**: *Given* `2026-12-11_164256` (`16,041` samples + `.phone_raw.csv.gz`), *When* processed by `RawSidecarPdrRtsRefiner` over `16:42:56–21:10:16`, *Then* total distance is `4,228..4,673 m` (`4,450 m ± 5%`), standing drift `< 10 m`, jumps `> 10 m/s` equal `0`, clean-GPS (`acc <= 8 m`) median residual `<= 2.5 m`, and Outage 1/2/3 open-loop/RTS reconstructions stay `< 15 m`.
- **AC-2 (`REQ-FIL-084.1`, `REQ-FIL-084.3`)**: *Given* a 5-hour (`~140 MB`) sidecar with a trimmed car-drive tail, *When* post-workout ERTS invokes the refiner, *Then* gzip ingestion streams in bounded memory (`< 2 MB` 1-Hz arrays), strictly restricts output to persisted DB timestamps, preserves raw `(GPS)`/`(Google Fused)` columns unchanged (`REQ-FIL-017.3`), and requires zero UI interaction.
- **AC-3 (`REQ-FIL-084.3`)**: *Given* a workout without a sidecar, with a truncated/gyro-less sidecar, or 100% indoor (zero clean chords), *When* post-workout ERTS runs, *Then* it falls back transparently to standard 1-Hz `ExtendedRtsOdometrySmoother` with identical output and zero errors.
- **AC-4 (`REQ-FIL-084.3`, `REQ-FIL-084.4`)**: *Given* cycling (`#31`) and running (`#47`) corpus workouts with `.phone_raw.csv.gz` sidecars, *When* refined, *Then* zero regressions occur on existing distance, jump, and ERTS accuracy benchmarks.

---

## 3. Test Specification & Traceability Matrix (`TST-FIL-084`, `tst_tracking_cockpit_part3.md`)
| Test ID | Target Suite (`app/src/test/...`) | Verification Scope (`4` `@Tst` Methods + Contracts) | Maps To |
| :--- | :--- | :--- | :--- |
| `TST-FIL-084.1` | `RawSidecarPdrRtsRefinerTest.kt` | Cancellation-free Schur-complement Thomas SPD solver (`wOdom=1e4`/`wG=1e-5` 10k standing), `len==1` & zero-GNSS block unrefinable fallback, Huber-IRLS (`n_irls=6`, `huber_k=2.0`) outlier rejection, hard ZUPT (`0.01 m`) pinning, `dt > 5 s` pause decoupling, `< 20 ms` / `18,000` epochs. | `REQ-FIL-084.2` |
| `TST-FIL-084.2` | `RawSidecarPdrRtsRefinerTest.kt`, `PhoneRawTelemetryReaderTest.kt` | Early-stop `streamRowsWhile` halting GZIP past trimmed tail, raw `GNSS` outage `NaN` isolation + `WHEEL` detection, circular `1.5 s` yaw + `±π` unwrapped per-segment `theta(t)` + bridged-gap base speed interp, corrupt/truncated/gyro-less/zero-chord fallback, wheel/cycling/running/mixed-mode composition & `expectedComposedDistanceM`. | `REQ-FIL-084.1`, `REQ-FIL-084.3` |
| `TST-FIL-084.3` | `ErtsPostWorkoutRecomputerTest.kt` | Automatic sidecar resolution (finalized + `.tmp` salvage via `RawSensorSidecarFiles.resolvePhoneRawSidecar`), `REQ-FIL-017.3` raw-column byte-for-byte immutability, `REQ-FIL-017.8` leading/trailing `NULL` preservation, PDR `~0.73×` & mixed-mode sanity guard vs 1-Hz `0.85` preservation, missing/corrupt fallback. | `REQ-FIL-084.3` |
| `TST-FIL-084.4` | `RawSidecarPdrRtsRefinerTest.kt` & Contract Suites | Always-on synthetic multipath/standstill/outage benchmark + conditional `2026-12-11_164256.phone_raw.csv.gz` AC #1 & `#31`/`#47` AC #4 benchmarks; LoC budgets (`<= 220`, `<= 650`, `<= 230`, `<= 185`, `<= 1,489 / 1,500`), `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`, `:app:detekt`, `:app:pmdMain`, synced `fusion_ekf.md`. | `REQ-FIL-084.4` |
