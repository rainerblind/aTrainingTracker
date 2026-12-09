# Stage 1: Problem Domain & Root Cause Analysis — ATT-10293: Prevent ERTS Post-Workout Distance Freeze, ±35% Slope Spikes & Indoor-Stop Inflation

**Ticket**: `ATT-10293` (`3 SP`, `Bug`, `tier-a`, `severity-major`) | **Epic**: `ATT-166` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-09_01_Früh` (Sprint 522) | **Branch**: `feature/ATT-10293` | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-09

---

## 1. Reproduced Baselines & Forensic Root Cause Analysis
Replaying all 3 archived Pixel 10 raw telemetry sessions on `feature/ATT-10293` (`a0e7dcb0`) via `:app:replayRawTelemetry` reproduced every failure:

| Session (Truth Spec) | Forward EKF Baseline | Current ERTS Baseline | Ground Truth Verdict |
| :--- | :--- | :--- | :--- |
| `2026-12-07_173436` (`7,406±250 m`, `+80±25 m`) | `7,454.3 m`, `+92.9/-95.7 m`, `[-17.2%, +14.0%]` | `7,189.3 m`, `+230.0/-209.3 m`, `[-35.0%, +35.0%]`, `32` `0.0 m/s` plateaus (`cad > 70`, incl. `t=2267..2301 s`) | **FAIL** (`Ascent 230.0 m`) |
| `2026-12-05_090645` (`2,524±200 m`, `+18±10 m`) | `2,754.0 m`, `+37.3/-33.0 m`, `[-6.0%, +7.7%]` | `3,335.6 m` (`+605.3 m` on `STATIONARY` ticks!), `+25.3/-21.2 m` | **FAIL** (`Dist 3,335.6 m`) |
| `2026-12-06_094746` (`2,223±180 m`, `+16±12 m`) | `2,294.0 m`, `+33.9/-21.2 m`, `[-5.7%, +5.7%]` | `2,744.0 m` (`+409.3 m` on `STATIONARY` ticks!), `+22.9/-17.2 m` | **FAIL** (`Dist 2,744.0 m`) |

Forensic inspection of `ExtendedRtsOdometrySmoother.kt`, `ExtendedRtsAltitudeSlopeSmoother.kt`, `ErtsPostWorkoutRecomputer.kt`, and `OfflineTelemetryReplayHarness.kt` confirmed **four root causes**:

| Root Cause | Verified Location | Mechanism |
| :--- | :--- | :--- |
| **RC-1: Coupled `[E, N] <-> v` Backward Velocity Collapse under Canopy & Heading Turns** | `ExtendedRtsOdometrySmoother.kt:153-167,295-300,332-367,614-643,693-700` | During degraded canopy GNSS (`acc = 20–56 m`, `t = 517..567`, `2256..2306`, `3359..3379 s`) or post-stop ~150° turns, forward `[E, N]` dead-reckons along drifted heading while `P[0..1, 2]` and `P[2, 3..4]` grow. On re-acquisition (`acc <= 20 m`), `discontinuityMask` misses `> 5 s` outages (`:618`), and backward RTS `C_k` projects the `15–150 m` position correction along the linearized forward Jacobian into scalar speed `x[2]`, driving `x[2]` deeply negative (`-> 0.00 m/s` across `32` running plateaus, freezing distance & altitude) or spiking to `5.71 m/s` (`t = 3388 s`). |
| **RC-2: Unanchored Standstill `P[2][2]` Collapse, Delayed-Ref QNH Mismatch & Pocket Baro Jitter** | `ExtendedRtsAltitudeSlopeSmoother.kt:387-404,539-584` | (a) On Baro-before-Ref startups (`t = 0..70 s` before first GPS ref at `t = 71 s`, `+255 m` ISA offset), `:388-398` picks `rawAltitudeM` (`235.3 m`) with `x[2] = 0.0`. During `t = 5..39 s` unanchored standstill, `:546-558` updates `x[2]` with `hVec = [0, 0, 1]` (pretending `h` has zero variance), collapsing `p[2][2]` to `0.04 m²`, which then collapses `p[0][0]` to `0.14 m²` at `t = 40..70 s`. When `refAlt = 491 m` arrives at `t = 71 s`, `k0 = 0.009` paralyzes convergence for `17 min`, driving `ertsAlt` to `408 m`, slope to `±35.0%`, and ascent to `230.0 m`. (b) Missing adaptive cyclic baro jitter variance (present in live `KinematicAltitudeSlopeEkf:500-525`) & `±5 s` standstill-boundary pocket-extraction variance guard amplify waist-belt/extraction pressure bursts (`t = 2204..2208`, `2248..2260 s`). |
| **RC-3: Coarse Indoor Multipath Bypassing `STATIONARY` / `wheelStopped` & Doppler Gates** | `ExtendedRtsOdometrySmoother.kt:139-147,575-580,685-688` | `isStationarySample()` (`:143-145`) and `dismountOverride` (`:575-579`) let untrusted indoor multipath (`acc = 34–130 m`, `spd = 1.5–5.3 m/s`) override `carriageMode == STATIONARY` and `wheelStoppedConfirmed` (unlike live `AttFusedHorizontalController`, which requires `acc <= 20 m`), and `:685-688` ingests `> 50 m` / indoor-`WALKING_TRANSITION` multipath Doppler speeds, inflating `2026-12-05_090645` (`+605.3 m`) & `2026-12-06_094746` (`+409.3 m`). |
| **RC-4: Replay Harness Stale GNSS/Wheel Hold & Missing GPS Reference Tagging** | `OfflineTelemetryReplayHarness.kt:481-513` | `emitUpToSecond()` repeats stale `lastGnss*` across `30–117 s` indoor GNSS dropouts (`+358 m` on `090645`, `+373 m` on `094746`), omits `wheelStoppedConfirmed` & fresh-only `wheelSpeedMps` from `wheelEvalEmit`, and passes `referenceAltitudeM = lastGnssAlt` with default `referenceIsGps = false` / `referenceAccuracyMeters = null` (treating raw GPS altitude as `16 m²` DEM instead of accuracy-weighted GPS per `REQ-FIL-076.1`). |

---

## 2. Independent Peer Review & Verification (4-Augen-Prinzip — Rules 69 & 70)
Audited `ExtendedRtsOdometrySmoother.kt` (`1,139` LoC), `ExtendedRtsAltitudeSlopeSmoother.kt` (`1,096` LoC), `ErtsPostWorkoutRecomputer.kt` (`1,479` LoC), `UnicycleOdometryEkf.kt` (`970` LoC), `KinematicAltitudeSlopeEkf.kt` (`829` LoC), `ErtsWheelSpeedSanitizer.kt` (`222` LoC), `WheelSpeedFreshnessTracker.kt` (`285` LoC), and `OfflineTelemetryReplayHarness.kt` (`1,242` LoC):
1. **Verified Ticket Hypothesis + Deeper Altitude Discovery**: Ticket correctly identified the post-stop turn freeze (`t = 2267..2301 s`), `±35%` spikes, and indoor-stop inflation, AND forensic 1-Hz CSV tracing revealed **RC-2** (unanchored standstill `p[2][2]` collapse causing `309` `|slope| >= 20%` ticks and `+160 m` phantom ascent across `t = 40..1080 s`) plus **RC-4** (harness stale GNSS/wheel hold + untagged GPS reference).
2. **`ErtsPostWorkoutRecomputer.kt` Already Compliant (`0` Edits Needed)**: Verified `:844-856` & `:921-931` already populate `accuracyM`, `carriageMode`, `wheelStoppedConfirmed`, `isPauseGap`, `referenceIsGps`, and `referenceAccuracyMeters` (staying strictly at `1,479 / 1,500` LoC on `sprint/2026-12-09_01_Früh`).
3. **Python Numerical Pre-Validation**: Simulating RC-1..RC-4 fixes on all 3 raw datasets yields: `2026-12-07_173436` `7,233 m` (`0` zero-speed plateaus `>= 5 s`, `t = 2264..2308` smoothly `1.23–2.42 m/s`), `asc = 88.0 m / desc = 88.1 m`, `slope = [-14.2%, +11.5%]` (`t = 2195..2320`: `[-1.8%, +9.1%]`); `2026-12-05_090645` `~2,670–2,721 m` (`<= 2,724 m`); `2026-12-06_094746` `~2,330–2,357 m` (`<= 2,403 m`) — all `3/3` `GROUND TRUTH: PASS`.

---

## 3. Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Net-new `REQ-FIL-077` refining `REQ-FIL-017.1`/`.2`, `REQ-FIL-032.3`, `REQ-FIL-033.1`, `REQ-FIL-036.3`, `REQ-FIL-048.2`, `REQ-FIL-070.3`, `REQ-FIL-076.1`/`.2`, and `REQ-EXP-052`.
2. **Historical Origin & Commit Trace**: `ATT-7750` (`REQ-FIL-017`), `ATT-9064` (`REQ-FIL-032`), `ATT-9063` (`REQ-FIL-033`), `ATT-9158` (`REQ-FIL-036`), `ATT-9693` (`REQ-FIL-048`), `ATT-9955` (`REQ-FIL-070`), `ATT-10321` (`REQ-FIL-076`).
3. **Root Reason for Existing Formulation**: Standstill `hVec = [0, 0, 1]` bias updates assumed a converged reference datum; `[E, N] <-> v` decoupling was previously scoped only to stationary/discontinuity/wheel-active steps; `isStationarySample` omitted accuracy gating before indoor shop multipath traces were archived.
4. **Preservation of Core Invariants**: Preserves lat/lon-only (no-direct-speed) ERTS coupling, `TST-FIL-070.3` outdoor dismount walking (`acc <= 20 m`), `TST-FIL-017.2` delayed-anchor convergence, `TST-FIL-045`/`060`/`076` pause/weather/wheel/datum contracts, `REQ-FIL-017.3` device-column immutability, `< 100 ms` 14,400-sample performance, and `0` UI/string/DB changes.

---

## 4. Scope Bounding & Complexity Assessment (`ATT-1250`, `REQ-PRO-029`)
* **In Scope (`3 SP`, `tier-a`, no split)**: RC-1..RC-3 fixes in `ExtendedRtsOdometrySmoother.kt` & `ExtendedRtsAltitudeSlopeSmoother.kt`; RC-4 parity fixes in `OfflineTelemetryReplayHarness.kt`; unit & real-replay regression tests; SWE.3 `fusion_ekf.md` sync.
* **Out of Scope**: Live EKF (`UnicycleOdometryEkf`, `KinematicAltitudeSlopeEkf`), `PhoneCarriageClassifier`, `ErtsPostWorkoutRecomputer.kt`, DB schema, UI/strings, or `OfflineReplayGroundTruth` tolerances.

---

## Change-Request Impact Analysis
* **Affected Requirements**: Adds `REQ-FIL-077` (`.1`–`.3`) & `TST-FIL-077` (`.1`–`.3`) in `docs/requirements/req_tracking_cockpit_part3.md` / `docs/tests/tst_tracking_cockpit_part2.md`, refining `REQ-FIL-017.1`/`.2`, `REQ-FIL-036.3`, `REQ-FIL-048.2`, `REQ-FIL-070.3`, `REQ-FIL-076.1`/`.2`. **SYS.2/SYS.3 Impact (`REQ-PRO-131.4`)**: Zero external sensor/RF/Manifest/FGS/cloud API changes; satisfied under `SYSREQ-TRK-003`, `SYSREQ-TRK-008`, `SYSREQ-TRK-010`.
* **Affected Architecture Elements**: `ExtendedRtsOdometrySmoother.kt` (`1,139 -> <= 1,195 / 1,500` LoC), `ExtendedRtsAltitudeSlopeSmoother.kt` (`1,096 -> <= 1,175 / 1,500` LoC), `OfflineTelemetryReplayHarness.kt` (test-only, `1,242 -> <= 1,275`), SWE.3 `docs/architecture/detailed_design/fusion_ekf.md`. Zero monolith edits.
* **Verification Impact & Test Surface**: Extended `ExtendedRtsOdometrySmootherTest.kt`, `ExtendedRtsAltitudeSlopeSmootherTest.kt`, `OfflineTelemetryReplayHarnessTest.kt`; `:app:replayRawTelemetry` ground-truth PASS on all 3 archived sessions; `ErtsPostWorkoutRecomputerTest`, `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`, `InterfaceSignatureDriftContractTest`.
* **Risk Assessment & Invariants**: **HIGH (`tier-a`)** — modifies core post-workout ERTS odometry & altitude/slope smoothers. Mitigated by backward-compatible `@JvmOverloads` defaults, preserving `[E, N] <-> v` coupling on no-speed tracks, monotonic-climb-transparent jitter tracking, empirical validation on 3 field datasets + full ERTS regression suite, and Gate 3 review before any `app/src/` edits.
