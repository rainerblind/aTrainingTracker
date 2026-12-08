# Stage 3 Implementation Plan: ATT-10321 — ERTS Cross-Pause Baro-Bias Coupling, Wheel Arc-Length Preservation & MSL Hygiene

**Ticket**: [ATT-10321](https://atrainingtracker.atlassian.net/browse/ATT-10321) | **Parent Epic**: [ATT-166](https://atrainingtracker.atlassian.net/browse/ATT-166) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Requirements**: `REQ-FIL-076` (`.1`–`.3`) | **Tests**: `TST-FIL-076` (`.1`–`.3`) | **Code Lock**: Active (`0` edits in `app/src/` until Gate 3 `PASS`)  
**Author**: AI Agent 1 (Lane 3 Author) | **Date**: 2026-12-08 (Rev 1 — addressing Gate 3 `ATT-10330` findings 1–4)

---

## 1. SWE.2 / SWE.3 Architectural Decomposition & Mathematical Design
* **1A. Cross-Pause $b_{\text{baro}}$ RTS Coupling & Standstill-Safe Datum Variance (`ExtendedRtsAltitudeSlopeSmoother.kt`, `ErtsPostWorkoutRecomputer.kt`)**:
  * Add backward-compatible defaults `referenceIsGps: Boolean = false`, `referenceAccuracyMeters: Double? = null` to `RawAltitudeSample`; populate in `ErtsPostWorkoutRecomputer` (`<= +3` LoC net; extract small helper if needed post-`ATT-10138` rebase to stay strictly `<= 1,497 / 1,500` LoC).
  * `referenceVarianceM2(sample, hasBaroData)`: `!referenceIsGps` -> existing `16.0` / `4.0 m²`; `referenceIsGps` -> $\max(64.0,\ (1.5 \cdot \text{clamp}(\text{acc} ?: 8.0,\ 5.0,\ 50.0))^2)$ (matched symmetrically at tick-0 `p[0][0]`).
  * Add `prevEndAltVarM2` to `SegmentContinuityPrior` and gate `isSameLocationPauseSegment()` on `prevEndAltVarM2 <= 9.0` (`SAME_LOCATION_PRIOR_MAX_ALT_VAR_M2`).
  * Record per-segment metadata for BOTH `n > 1` AND `n == 1` (`TST-FIL-045.3` `pauseTrailingSingle`):
    * **Standstill `P_b` collapse fix**: define effective cross-pause datum-bias variance at `idx = 0` (`startBiasVarM2`) and `idx = lastIdx` (`endBiasVarM2`) as `if (!hasReference) UNANCHORED_BIAS_VAR_M2 (1e4) else max(smoothedCovs[idx][0][0], smoothedCovs[idx][2][2])` (so standstill `hVec = [0, 0, 1]` `p[2][2]` collapse never hides `68–150 m²` `p[0][0]` datum uncertainty, cutting residual to `~0.05 m`).
    * For `n == 1`: compute `hasBaroData`, `hasReference`, `biasM = if (hasBaroData && hasReference) s0.rawAltitudeM - alt else inheritedBaroBias`, `altVarM2 = if (hasReference) referenceVarianceM2(s0, hasBaroData) else 400.0`, `biasVarM2 = if (hasBaroData && hasReference) altVarM2 else 1e4`, `isSameLocationPause = false`, `startTsMs = endTsMs = s0.timestampMs`.
  * Backward cross-pause pass ($m = M - 2 \text{ downTo } 0$): require both baro, finite `endBiasM`/`startBiasM`/`endBiasVarM2`/`startBiasVarM2`, `seg[m+1].startBiasVarM2 < 1e4`, `!seg[m+1].isSameLocationPause` (no circular double-counting of forward `0.25 m²` prior in `TST-FIL-060.2` `delayedSamples`), `!seg[m+1].postPauseEquilibrationActive`, and `!seg[m].hasBaroResetStep`. Compute $Q_{b,\text{pause}} = \text{clamp}(\Delta t_{\text{pause}} \cdot 10^{-3},\ 10^{-3},\ 100.0)$, $y_b = b_{m+1,\text{start}} - b_{m,\text{end}}$, $S_{\text{base}} = P_{b,m,\text{end}} + Q_{b,\text{pause}} + P_{b,m+1,\text{start}}$, `3.0σ` Huber $Q_{\text{eff}}$, $K_b = P_{b,m,\text{end}} / (P_{b,m,\text{end}} + Q_{\text{eff}} + P_{b,m+1,\text{start}})$, translate segment `m` `altitudeM -= K_b * y_b` (slope/`v_z`/ascent/descent invariant), and update $b_{m,\text{start}} \mathrel{+}= K_b y_b$, $P_{b,m,\text{start}} \leftarrow (1 - K_b) P_{b,m,\text{start}}$.
* **1B. Calibrated Wheel-Odometry Arc-Length Preservation (`ExtendedRtsOdometrySmoother.kt`)**:
  * Use `WHEEL_SPEED_VARIANCE_MPS2 = 0.05` (preserving `2.5σ` Huber slip rejection) & `decoupleVelocity = isDiscontinuity || wheelSpeedActiveMask[i]` in forward `ekf.updateGnssPosition(...)`.
  * Extend `smoothSnapshots()` with `@JvmOverloads wheelSpeedActiveMask: BooleanArray? = null` and pre-allocated `pCurrPostWork` scratch buffer: when `isDecoupledBoundary` (`stationary || discontinuity || wheelActive`), apply `copyAndDecoupleVelocityPosition()` to `fNext`, `pNextPrior`, AND `pCurrPost` (`curr.covariancePosterior`, sealing GNSS-dropout `enuCoords == null` cross-covariance leaks).
* **1C. 4-Tier MSL Geoid Reference Hygiene (`MslAltitudeResolver.kt`, `Egm96GeoidModel.kt`, `AttFusedDeviceHardwareHelper.kt`, `SpeedAndLocationDevice.java`)**:
  * Pure-Kotlin `Egm96GeoidModel.kt` (`<= 140` LoC): compact `10°×10°` (`19×37 = 703` decimeter `Short`, `~1.4 KB`) global offline bilinear EGM96 geoid undulation table (`~1–2 m` accuracy, `0` Gradle deps, `0` I/O, longitude wrap-around).
  * Pure-Kotlin `@JvmStatic MslAltitudeResolver.kt` (`<= 160` LoC): (1) check `LocationCompat.hasMslAltitude(loc)` **before** `!loc.hasAltitude()`, returning finite `getMslAltitudeMeters` & caching `@Volatile GeoidUndulationSample(lat, lon, h_WGS84 - msl)` when `hasAltitude()` & valid non-Null-Island & `N in -120..+100 m`; (2) return `null` if `!loc.hasAltitude()`, non-finite, or invalid/Null-Island `(0.0, 0.0)`; (3) isolate ONE shared stateful `AltitudeConverter` in `@RequiresApi(34) private object Api34AltitudeConverterHelper`, passing defensive `Location(loc)` copies (zero caller mutation) to API 35+ `tryAddMslAltitudeToLocation(copy)` and `AtomicBoolean`-deduped off-main-thread API 34+ `addMslAltitudeToLocation(appContext, copy)` warm-up (strictly gated `sdkInt >= 34 && context != null`, `0` threads on `SDK_INT == 0`); (4) Tier 3a `50 km` co-located cache (`h_WGS84 - N`); (5) Tier 3b offline `Egm96GeoidModel` (`h_WGS84 - N_EGM96`) guaranteeing full API 26–33 & cold/offline API 34+ MSL parity (`0` blackout, `0` raw WGS84 leak).
  * Wire into `AttFusedDeviceHardwareHelper.extractRawAltitudeMeters(location, context = null)` (`@JvmOverloads`; `AttFusedDevice.kt:495`, `AttFusedHorizontalController.kt:289` `0` LoC delta) and `SpeedAndLocationDevice.java:879-884` (`skip newValue` on `null`).
* **Living SWE.3 Sync (`REQ-PRO-114`)**: Update `docs/architecture/detailed_design/fusion_ekf.md` in Stage 4/5. **UI Consistency**: `N/A` (`0` UI/string edits).

## 2. Target LoC Budgets & File Plan (`REQ-PRO-129.2`)
| File (`app/src/main/java/com/atrainingtracker/...`) | Current LoC | Target LoC Ceiling | Planned Responsibility |
| :--- | ---: | :--- | :--- |
| `banalservice/devices/Egm96GeoidModel.kt` | `new` | `<= 140` (cap `1,500`) | Offline `10°×10°` bilinear global EGM96 geoid undulation model (`~1.4 KB`, `0` I/O/deps) for API 26–33 & cold starts |
| `banalservice/devices/MslAltitudeResolver.kt` | `new` | `<= 160` (cap `1,500`) | 4-tier `@JvmStatic` MSL resolver, `@RequiresApi(34)` shared `AltitudeConverter` (non-mutating copy), `50 km` cache |
| `banalservice/odometry/ExtendedRtsAltitudeSlopeSmoother.kt` | `975` | `<= 1,105` (cap `1,500`) | Accuracy-weighted GPS var, `max(P_h, P_b)` datum var, `n == 1` metadata, `isSameLocationPause` & Huber cross-pause RTS |
| `banalservice/odometry/ExtendedRtsOdometrySmoother.kt` | `1,095` | `<= 1,140` (cap `1,500`) | `WHEEL_SPEED_VARIANCE_MPS2 = 0.05`, forward `decoupleVelocity`, backward `fNext`/`pNextPrior`/`pCurrPost` decoupling |
| `trainingtracker/database/ErtsPostWorkoutRecomputer.kt` | `1,492` | `<= 1,497` (cap `1,500`) | Propagate `referenceIsGps` & `accuracyM` (+3 LoC; rebase after `ATT-10138`, extract helper if `> 1,497`) |
| `banalservice/devices/AttFusedDeviceHardwareHelper.kt` | `525` | `<= 530` (cap `1,500`) | Delegate `@JvmOverloads extractRawAltitudeMeters(location, context = null)` to `MslAltitudeResolver` |
| `banalservice/devices/AttFusedDevice.kt` | `629` | `<= 632` (cap `1,500`) | Pass `mContext` to `extractRawAltitudeMeters(location, mContext)` in `handleLocationVerticalOnly` |
| `banalservice/devices/AttFusedHorizontalController.kt` | `846` | `<= 846` (cap `850`) | Pass `context` to `extractRawAltitudeMeters(location, context)` (`0` LoC added) |
| `banalservice/devices/SpeedAndLocationDevice.java` | `912` | `<= 920` (cap `1,500`) | Publish `mAltitudeSensor` via `MslAltitudeResolver.resolveMslAltitudeMeters(location, mContext)`; skip when `null` |

## 3. Atomic Implementation Sequence (Stage 4 — Strictly Post-Gate-3 `PASS` & Rebase)
1. **Step 0 (Pre-Stage-4 Rebase)**: Rebase `feature/ATT-10321` onto `sprint/2026-12-08_02_Spät` once Lane 1 (`ATT-10138`) merges; verify `check-gate ATT-10330` returns `GATE_PASSED` and confirm `ErtsPostWorkoutRecomputer.kt` LoC headroom.
2. **Step 1 (Cross-Pause $b_{\text{baro}}$ RTS — `REQ-FIL-076.1`)**: Update `ExtendedRtsAltitudeSlopeSmoother.kt` (`max(P_h, P_b)`, `n == 1` metadata, `prevEndAltVarM2 <= 9.0`, `!isSameLocationPause`, Huber backward RTS) and `ErtsPostWorkoutRecomputer.kt`. Add `5` `@Tst("TST-FIL-076.1")` tests (incl. standstill-ending Segment 0).
3. **Step 2 (Calibrated Wheel Arc-Length — `REQ-FIL-076.2`)**: Update `ExtendedRtsOdometrySmoother.kt` (`0.05` variance, forward `decoupleVelocity`, backward `fNext`/`pNextPrior`/`pCurrPost` decoupling). Add `2` `@Tst("TST-FIL-076.2")` tests (curves + GNSS dropout + moderate `+10 m/s` / `2×` slip spike).
4. **Step 3 (4-Tier MSL Hygiene — `REQ-FIL-076.3`)**: Create `Egm96GeoidModel.kt` & `MslAltitudeResolver.kt`; wire `AttFusedDeviceHardwareHelper.kt`, `AttFusedDevice.kt`, `AttFusedHorizontalController.kt`, and `SpeedAndLocationDevice.java`. Add `MslAltitudeResolverTest.kt` (incl. `sdkInt = 33` & global NGA benchmarks & non-mutation) and `@Tst("TST-FIL-076.3")` tests in `AttFusedDeviceTest.kt` & `SpeedAndLocationDeviceGoogleFusedTest.kt`.
5. **Step 4 (SWE.3 Sync & Tier-1 Verification)**: Update `docs/architecture/detailed_design/fusion_ekf.md`, run Tier-1 targeted tests (`--rerun`), `:app:detekt`, `:app:pmdMain`, `verify_requirement_governance.py`, and `tools/auto_gate.py --ticket ATT-10321 --tier tier-a --write-bundle`.

## 4. Invariants, Concurrency, Failure/Rollback & Test Contract (`ATT-10186`)
* **Concurrency & Dispatcher Ownership**: ERTS smoothers are stateless pure-Kotlin `object`s on `Dispatchers.IO`; `Egm96GeoidModel` is immutable read-only; `MslAltitudeResolver` uses lock-free `@Volatile cachedGeoid` + `@RequiresApi(34)` shared `AltitudeConverter` + `AtomicBoolean`-deduped daemon executor gated strictly on `sdkInt >= 34 && context != null` (`0` threads on JVM `SDK_INT == 0` per `coding_standards.md §5.5/§5.9`; zero `AttFusedDevice` locks; non-mutating `Location(loc)` copies).
* **Failure & Rollback**: Non-finite/invalid/Null-Island inputs skip bias shift or return `null` cleanly; `ErtsPostWorkoutRecomputer.isSmoothedOutputSane()` guards SQLite transactions; isolated on `feature/ATT-10321` until Stage 6 `PASS`.
* **Non-Negotiable Invariants**: Zero API 26–33 altitude blackout; preserves `REQ-FIL-045.3` (`610 s` `+12 m` weather shift, `pauseTrailingSingle`, `0` pause `deltaDist`/`v_z`/slope bleed), `REQ-FIL-060` (`delayedSamples`, shop equilibration, relocated re-anchoring), `REQ-FIL-070.3` (stale/dismount stops), `REQ-FIL-017.3` (immutable device columns), raw `SmartphoneRawTelemetryRecorder` sidecar, `Rule 81` live reachability, `0` DB/UI/string/Gradle dep changes.
* **Verification Command (`10` `@Tst("TST-FIL-076.*")` methods + contracts)**:
  ```bash
  ./gradlew :app:testDebugUnitTest --rerun \
    --tests "com.atrainingtracker.banalservice.odometry.ExtendedRtsAltitudeSlopeSmootherTest" \
    --tests "com.atrainingtracker.banalservice.odometry.ExtendedRtsOdometrySmootherTest" \
    --tests "com.atrainingtracker.trainingtracker.database.ErtsPostWorkoutRecomputerTest" \
    --tests "com.atrainingtracker.banalservice.devices.MslAltitudeResolverTest" \
    --tests "com.atrainingtracker.banalservice.devices.AttFusedDeviceTest" \
    --tests "com.atrainingtracker.banalservice.devices.AttFusedDeviceHardwareHelperTest" \
    --tests "com.atrainingtracker.banalservice.devices.AttFusedRunningDynamicsTest" \
    --tests "com.atrainingtracker.banalservice.devices.SpeedAndLocationDeviceGoogleFusedTest" \
    --tests "com.atrainingtracker.trainingtracker.build.ArchitectureConformanceContractTest" \
    --tests "com.atrainingtracker.trainingtracker.build.DetailedDesignParityContractTest" \
    --tests "com.atrainingtracker.trainingtracker.build.InterfaceSignatureDriftContractTest"
  ```
