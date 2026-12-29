# Stage 1 Analysis: `ATT-9857` — Prevent ERTS Multi-Meter Altitude Cliffs Across Pause Boundaries

**Ticket**: `ATT-9857` (`2 SP`, `tier-a`, Bug) | **Target Release**: `V5.0.0` | **Epic**: `ATT-166` | **Rev**: 2 (Gate 3 `ATT-9887` Revisions)

## 1. Problem Domain & Code-Grounded Forensic Root Cause Analysis
On Pixel 10 closed-loop cycling rides (`2026-11-28_114905` and `2026-11-28_090621`, `438 -> 449 -> 438 m`), live `AltitudeAndSlopeDevice_ATTFused` / `KinematicAltitudeSlopeEkf` stays continuous across mid-workout shop pauses (`±0.04` to `±0.16 m`, `asc/desc = 12.42/12.78 m` and `14.42/14.64 m`), whereas post-workout `ErtsPostWorkoutRecomputer` / `ExtendedRtsAltitudeSlopeSmoother` introduces `-6.52 m` to `-8.01 m` cliffs across the same pause, fabricates `+2.66 m` uphill ascent while riding downhill, and breaks closed-loop ascent/descent symmetry (`14.27/8.51 m` and `16.34/6.12 m`).

### Verified Failure Chain (`Rule 8.7`)
| Stage / File | Verified Location | Exact Mechanism |
| :--- | :--- | :--- |
| Pause Segmentation | `ExtendedRtsAltitudeSlopeSmoother.kt:183-207` | Partitions every `> 5 s` pause into an independent `smoothContiguousSegment()` call (`REQ-FIL-045.3`), forwarding `fallbackInitialAlt` & `inheritedBaroBias` but never time-bounded pre-pause `referenceAltitudeM`, `anchorAlt`, or horizontal pause displacement. |
| Discarded Prior Continuity | `ExtendedRtsAltitudeSlopeSmoother.kt:256-288` | Whenever `hasReference == true`, `inheritedBaroBias` and `fallbackInitialAlt` are discarded (`x[0] = DEM_0`, `p[0][0] = 16.0`, `p[2][2] = 400.0`). |
| Rigid Post-Pause Bias Model | `ExtendedRtsAltitudeSlopeSmoother.kt:93, 369, 389` | `DEFAULT_Q_BIAS = 1e-5 m²/s` constrains `b_baro` drift to `3σ = 0.095 m` over `100 s`. When pocket/thermal pressure rebounds `+6..+8 m` over `10–40 s` after resume (`440.46 -> 443.73 -> 440.7 m` vs `DEM 449 -> 445 -> 441 m`), backward RTS solves for segment-mean constant `b_baro ≈ -0.5 m`, pulls `h(0)` down `-6.5..-8.0 m` below `DEM` / pre-pause `h`, and maps the upward `+3.3 m` baro rebound into fake uphill climb on a descent. |
| Hysteresis Anchor Reset | `ExtendedRtsAltitudeSlopeSmoother.kt:571, 601` | `anchorAlt = Double.NaN` resets at every segment start; cross-pause cliff vanishes from `DESCENT` and multi-pause shop stops drop `< 2.0 m` unbanked hysteresis progress. |
| Missing Pause Displacement | `ErtsPostWorkoutRecomputer.kt:815-832` | `runAltitudeSmoothing()` omits horizontal GNSS displacement across pause gaps, leaving `ExtendedRtsAltitudeSlopeSmoother` unable to distinguish same-location shop pauses from horizontal transport to equal-DEM terrain. |

## 2. Independent Peer Review & Gate 3 Hardening (4-Augen-Prinzip)
Numerical verification and Gate 3 (`ATT-9887`) review identified four mandatory mathematical & DRY safeguards:
1. **Tight `p[0][0]` Alone Is Insufficient & Window-Bounded Equilibration**: Anchoring `x[0] = fallbackInitialAlt` (`p[0][0] = 0.25 m²`) without post-pause bias equilibration still dives over `k = 1..5`, while unconditionally raising `q_bias` degrades post-pause `+12 m` urban DEM plateaus (`1.03% -> 10.59%`). Non-causally measuring **5-sample-median DEM-cliff-gated, reset-step-excluded cumulative baro-vs-ref bias drift** strictly within **`POST_PAUSE_DRIFT_WINDOW_MS = 180_000L`** (`180 s = 4 * tau_qBias`) activates equilibration only for genuine post-pause rebounds (`> 2.0 m`) without late-ride weather drift (`t = 1200..2400 s`) polluting early urban DEM plateaus.
2. **Unpaired Barometer Reset Isolation (`REQ-STB-025.4`)**: Tracking `sawResetSinceLastPair` across every sample in the `180 s` window guarantees a reset step (`sample.baroResetStep || directResetSteps.contains(k)`) landing on a `referenceAltitudeM == null` row clears `lastRef`/`lastBaro` and never leaks into the next paired epoch.
3. **Symmetric `endRefAltM` Staleness Guard & Standstill Parity**: Bounding `endRefAltM` symmetrically to the final `SAME_LOCATION_REF_LOOKAHEAD_MS = 10_000L` ms of the prior segment prevents stale pre-outage DEM values from vetoing same-location pauses; applying decaying `qBias(t)` and `varBaro` scaling in **both** `isStandstill` (`:369, :420`) and moving (`:389, :442`) branches preserves standstill-resume parity.
4. **DRY Geodesics & Relocation Isolation**: Reusing existing pure-JVM `GeoUtils.haversineDistanceMeters()` (`routes/GeoUtils.kt:30`) with `ExtendedRtsOdometrySmoother.hasValidGnssFix()` and segment-bounded `isPauseBoundary()` scans (`<= 10_000L` ms forward) enforces DRY (`docs/coding_standards.md` §1.1), Null-Island safety, `100%` single-segment parity (`segIndex == 0`), and clean ski-lift/transport re-anchoring.

## 3. Scope Boundaries & Chesterton's Fence (`REQ-PRO-022`)
- **In Scope**: `ExtendedRtsAltitudeSlopeSmoother.kt`, `ErtsPostWorkoutRecomputer.kt` (reusing `GeoUtils.haversineDistanceMeters`), targeted tests, and SWE.3 `docs/architecture/detailed_design/fusion_ekf.md` sync.
- **Out of Scope**: Live `KinematicAltitudeSlopeEkf` / `AltitudeAndSlopeDevice_ATTFused`, `ExtendedRtsOdometrySmoother`, `PhoneCarriageMode`, `GeoUtils`, SQLite schemas, UI, and localized strings (`0` edits).
- **Chesterton's Fence (`REQ-PRO-022`)**:
  1. *Original Requirement ID & Target*: Refines `REQ-FIL-045.3` (`ExtendedRtsAltitudeSlopeSmoother.kt`, `ErtsPostWorkoutRecomputer.kt`) via net-new `REQ-FIL-060` alongside `REQ-FIL-017.2`, `REQ-FIL-048.2`, and `REQ-STB-025.4`.
  2. *Historical Origin & Commit Trace*: `ATT-7750` (`REQ-FIL-017.2`), `ATT-9242` (`REQ-FIL-045.3`), `ATT-9693` (`REQ-FIL-048.2`), `REQ-STB-025.4`.
  3. *Root Reason for Existing Formulation*: `REQ-FIL-045.3` decoupled segments to eliminate `g * v * dt_pause` phantom jumps and cross-pause slope bleed by resetting `x`/`p`/`anchorAlt` independently per segment.
  4. *Preservation of Core Invariants*: Retains independent per-segment forward/backward RTS (`deltaDist = 0`, `verticalSpeedMps = 0` at resume, zero slope bleed), baro-only `inheritedBaroBias` & `n == 1` / all-`NaN` fallbacks (`REQ-FIL-045.3`), mid-segment baro reset isolation (`REQ-STB-025.4`), urban DEM cliff immunity (`REQ-FIL-048.2`), relocated-pause re-anchoring, and bit-identical single-segment output.

## 4. Change Impact Analysis (`REQ-PRO-064` / ASPICE SUP.10)
- **Affected Requirements**: Adds `REQ-FIL-060` (`.1`–`.4`) under `SYSREQ-TRK-003`, `SYSREQ-TRK-004`, `SYSREQ-TRK-005` (`0` external sensor/HAL/RF/cloud changes -> `SYS.2`/`SYS.3` unchanged).
- **Affected Architecture Elements**: `ExtendedRtsAltitudeSlopeSmoother.kt` (`825 -> <= 980/1,500` LoC), `ErtsPostWorkoutRecomputer.kt` (`1,372 -> <= 1,430/1,500` LoC, importing `GeoUtils`), SWE.3 `docs/architecture/detailed_design/fusion_ekf.md` (`REQ-PRO-114`).
- **Verification Impact & Test Surface**: `TST-FIL-060.1`–`.4` in `ExtendedRtsAltitudeSlopeSmootherTest.kt` & `ErtsPostWorkoutRecomputerTest.kt` (incl. `180 s` late-ride weather drift, unpaired baro-reset, stale `endRefAltM`, standstill resume, Null-Island & segment-bound checks) + regression/contract suites.
- **Risk Assessment & Invariants**: `HIGH` (`tier-a`, core post-workout ERTS altitude/slope fusion & canonical DB recomputation); `2 SP` (Fibonacci) confirmed. Invariants: pure-JVM math, `0` DB schema / live EKF / `PhoneCarriageMode` / `strings*.xml` edits, `ALLOWED_CANONICAL_COLUMNS` preserved, `<= 1,500` LoC caps, `0` new Detekt/compiler warnings.
