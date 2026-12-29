# Stage 2 Test Specification — ATT-9749: DEM Tile-Edge Jump Gating, Rough-DEM Chatter Memory & Trimmed-Mean Dispersion Scaling

- **Ticket**: `ATT-9749` (`2 SP`, `Bug`, `tier-a`, Epic `ATT-166`) | **Target Release**: `V5.0.0`
- **Traceability**: `REQ-FIL-054` (`.1`–`.3`) `[Planned]` <-> `TST-FIL-054` (`.1`–`.3`) `[Planned]` (`SYSREQ-TRK-003`, `SYSREQ-TRK-004`, `SYSREQ-TRK-008`)
- **Attributes**: **Priority**: `High` | **Type**: `Functional` | **Verification Method**: `Unit, Integration`
- **Localization Parity**: `N/A - 0 string changes` (pure-JVM odometry/altitude EKF bugfix)

## 1. Requirements & Test Case Traceability Matrix

| REQ ID | TST ID | Verification Scope | Primary Test Suites |
|---|---|---|---|
| `REQ-FIL-054.1` | `TST-FIL-054.1` | Baro-independent physical DEM self-step gate (`3.0 + 0.35 * distSinceLastRefM`), repeated-jump rough-DEM chatter memory (`demJumpScore >= 1.3`, `decay = 0.96`, `max = 2,500 m²`) with single-jump / higher-accuracy source-upgrade (`varRef < lastRefVarM2`) / high-precision (`varRef <= 1.0`) reset, unconditional `k1Eff = 0` & datum-invariant `k2` blend whenever `hasBarometerSample == true`, `3×3` Joseph SPD, and `!hasBarometerSample` slope preservation | `KinematicAltitudeSlopeEkfTest` |
| `REQ-FIL-054.2` | `TST-FIL-054.2` | Trimmed-mean EKF variance scaling (`BarometricBucketDispersion.TRIMMED_MEAN_VAR_SCALE = 0.15`, `ekfEffectiveDispersionVarM2`) in `AltitudeAndSlopeDevice_ATTFused` & `OfflineTelemetryReplayHarness`, raw `dispersionVarM2` contract preservation (`TST-FIL-040.1` flat+loop & `TST-FIL-040.2`), `10–30 m` weather/anchor offset convergence to `< 3.0 m` over `30–60 s`, and `TST-FIL-022` `gpsBeforeDem` (`<= 1.0 m`) | `BarometricBucketDispersionTest`, `KinematicAltitudeSlopeEkfTest`, `AltitudeAndSlopeDevice_ATTFusedTest` |
| `REQ-FIL-054.3` | `TST-FIL-054.3` | Synthetic & conditional archived Pixel 10 replay (`2026-11-26_162202` + CSV DEM stream: ascent/descent within `±20%` of `~70 m` = `56..84 m`, `0` `+29–31%` DEM-chatter spikes, `< 3 m` loop closure) + zero regressions on `2026-11-26_060303`, `2026-11-25_223826`, `2026-11-22_081402`, `2026-11-23_*`, `<= 1,500` LoC & `@JvmOverloads` ABI | `AltitudeAndSlopeDevice_ATTFusedTest`, `OfflineTelemetryReplayHarnessTest`, `ArchitectureConformanceContractTest`, `InterfaceSignatureDriftContractTest` |

## 2. Detailed Given-When-Then Acceptance Criteria

### `TST-FIL-054.1`: Physical DEM Self-Step Gate, Repeated-Jump Chatter Memory & Barometer-Present Slope Decoupling (`REQ-FIL-054.1`)
- **Given** a 3-State `KinematicAltitudeSlopeEkf` with an active running barometer experiencing elevated dispersion (`varBaro = 64.0 m² > 16.0`) and repeated single-second DEM tile-edge jumps (`437 -> 422 -> 437 -> 426 m`, `413 -> 434 m` plateau, `434 -> 442 -> 434 -> 442 m`) at `v = 2.0–2.5 m/s`,
- **When** 1-Hz `predict()`, `updateBarometer()`, and `updateReferenceAltitude()` execute,
- **Then** (a) each `|Δref| > 3.0 + 0.35 * distSinceLastRefM` jump inflates `stepVarRef` quadratically even when `lastBaroVarM2 > 16.0`, (b) `>= 2` jumps within the decay window activate `demChatterVarM2 > 0.0` (capped at `2,500 m²`, decaying by `0.96`/clean tick), (c) `k1Eff == 0.0` and datum-invariant `k2` blending keep `|slopePercent| < 5.0%` on flat baro (zero `+29–31%` spikes and zero `-35%` tug-of-war), (d) `assertSymmetricSpd3x3(ekf)` holds on every tick, (e) `reset()`, `setMode()`, `reanchorOnResume()`, `varRef <= 1.0`, and `isAccuracyUpgrade` (`varRef < lastRefVarM2`) clear `demJumpScore`/`demChatterVarM2` cleanly while barometer-free (`!hasBarometerSample`) climbs preserve `k1 > 0`, (f) `Baro-before-Ref` after `500 m` pre-anchor travel -> initial DEM lock resets `distSinceLastRefM = 0.0` so an immediate `-15 m` jump on the next tick is gated, and (g) an initial coarse GPS anchor (`varRef = 64.0`) upgraded by DEM (`varRef = 25.0`, `-15 m` correction) preserves single-tick step protection while leaving `demJumpScore == 0.0` and `demChatterVarM2 == 0.0`.

### `TST-FIL-054.2`: Trimmed-Mean Dispersion Scaling, Pocket-Wave Immunity & `10–30 m` Offset Convergence (`REQ-FIL-054.2`)
- **Given** (a) `BarometricBucketDispersion` fed calm handlebar climbs (`0.0 m²`), waist-belt running swings (`IQR ~ 7–9 m`, raw `dispersionVarM2 ~ 40–90 m²`), and 80 m p-p 0.92 Hz jeans-pocket waves (`raw dispersionVarM2 >= 500 m²`), and (b) a 3-State EKF starting with a `10–30 m` barometric/coarse-GPS offset relative to consistent true DEM over `30–60 s`,
- **When** `ekfEffectiveDispersionVarM2()` scales EKF baro variance by `0.15` (guarding `NaN`/`<= 0.0 -> 0.0`) inside `AltitudeAndSlopeDevice_ATTFused` and `OfflineTelemetryReplayHarness`,
- **Then** raw `dispersionVarM2` / `baroDispersionVarForTest()` remain unchanged (`TST-FIL-040.1` `> 100 m²`, flat `<= 2.0 m`, loop `48..72 m`), waist-belt running keeps `ekf` `varBaro <= 16.0 m²` (`baroTrusted == true`), `TST-FIL-040.2` corrupted baro (`varBaro = 1,000 m²`) stays within `<= 1.5 m` of flat DEM, `10–30 m` offsets converge `baroBias` and `altitude` to `< 3.0 m` within `30–60 s`, and `TST-FIL-022` `gpsBeforeDem` stays `<= 1.0 m`.

### `TST-FIL-054.3`: Pixel 10 Running Replay (`2026-11-26_162202`) & Cross-Sport Zero-Regression Suite (`REQ-FIL-054.3`)
- **Given** (a) a deterministic synthetic `2026-11-26_162202`-style `RUN_WAIST_HIP` replay combining 12.6 Hz `~7 m` IQR waist-belt footstrike pressure waves with repeated `±8..21 m` DEM tile-edge jumps & `15–30 s` plateaus over a `~70 m` loop, and (b) conditional archived Pixel 10 logs on disk (`2026-11-26_162202`, `2026-11-26_060303`, `2026-11-25_223826`, `2026-11-22_081402`, `2026-11-23_*`),
- **When** processed through `AltitudeAndSlopeDevice_ATTFused` / `OfflineTelemetryReplayHarness`,
- **Then** `2026-11-26_162202` live ascent/descent stays within `±20%` of `~70 m` (`56..84 m`, down from `156.5 m`), spurious `+29–31%` DEM-chatter slope spikes are eliminated (`|slope| < 15%`), closed-loop altitude error is `< 3.0 m`, all walking/cycling replays & existing tests pass with `0` regressions, and `BarometricBucketDispersion.kt`, `KinematicAltitudeSlopeEkf.kt`, and `AltitudeAndSlopeDevice_ATTFused.kt` stay `<= 1,500` LoC with unchanged `@JvmOverloads` ABI.
