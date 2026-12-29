# Stage 5 Walkthrough — ATT-9749: Guard Live `AltitudeAndSlopeDevice_ATTFused` EKF Against Single-Second DEM Tile-Edge Elevation Jumps

- **Ticket**: `ATT-9749` (`2 SP`, `Bug`, `tier-a`, Epic `ATT-166`) | **Target Release**: `V5.0.0` | **Branch**: `feature/ATT-9749` (off `sprint/2026-11-26_03_Nacht` `a756a133`)
- **Gate 3 Sign-Off**: `ATT-9780` (`Erledigt` / `GATE_PASSED`) | **Traceability**: `REQ-FIL-054` (`.1`–`.3`) `[Verified]` <-> `TST-FIL-054` (`.1`–`.3`) `[Verified]` (`SYSREQ-TRK-003`, `SYSREQ-TRK-004`, `SYSREQ-TRK-008`)
- **Machine Evidence Bundle (`ATT-9544`)**: [`docs/engineering/test_evidence/tickets/ATT-9749/`](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/docs/engineering/test_evidence/tickets/ATT-9749/evidence_summary.json) (`manifest.json` SHA-256 verified)

## 1. Root Cause & Implemented Fix
1. **Trimmed-Mean EKF Barometer Dispersion Scaling (`BarometricBucketDispersion.kt`, `AltitudeAndSlopeDevice_ATTFused.kt`, `OfflineTelemetryReplayHarness.kt`)**:
   - Added `TRIMMED_MEAN_VAR_SCALE = 0.15` and `@JvmStatic fun ekfEffectiveDispersionVarM2(rawDispersionVarM2: Double)` on `BarometricBucketDispersion` (`216 / 1,500` LoC), preserving raw `dispersionVarM2` and `FlushResult` unchanged (`TST-FIL-040.1`).
   - Wired `AltitudeAndSlopeDevice_ATTFused.ingestFilteredBaroAltitude()` (`571 / 1,500` LoC, `+0` net) and `OfflineTelemetryReplayHarness.ingestFilteredBaro()` to pass `mEffectiveRBaro + ekfEffectiveDispersionVarM2(dispersionVarM2)`: waist-belt running swings (`med 63.4 -> 9.51 m²`, `varBaro ~ 10.0 <= 16.0`) remain trusted while 80 m jeans-pocket compression waves (`2,500 -> 375 m² >> 16.0`) remain heavily down-weighted.
2. **Physical DEM Self-Step Gate, Repeated-Jump Chatter Memory & Unified Barometer-Present Slope Decoupling (`KinematicAltitudeSlopeEkf.kt`, `812 / 1,500` LoC)**:
   - Added finite horizontal travel tracking `distSinceLastRefM` (`if (deltaDist.isFinite())`, capped `10,000 m`), initialized `lastRefVarM2`/`distSinceLastRefM`/`demJumpScore`/`demChatterVarM2` in `reset()`, `setMode()`, `reanchorOnResume()`, and BOTH early-return anchor branches (`!isInitialized`, `is3StateMode && !hasReferenceAnchor`).
   - Added baro-independent physical self-step bound `maxPhysicalDelta = 3.0 + MAX_PHYSICAL_SLOPE * distSinceLastRefM` (`1 + 4 * excess²` inflation) and repeated-jump rough-DEM chatter memory (`demJumpScore >= 1.3`, `decay = 0.96`, `max = 2,500 m²`) gated on `!isAccuracyUpgrade` (`varRef < lastRefVarM2` / `!enableStepGating` clear chatter cleanly so single GPS->DEM upgrades & weather offsets converge fast).
   - Unified `k1Eff = 0.0` and datum-invariant `k2` blend (`DEM_DATUM_BLEND_THRESHOLD_M = 1.5`) on `baroSlopeDecoupled = hasBarometerSample && lastBaroVarM2 <= 100.0` (`DEM_DATUM_BLEND_MAX_BARO_VAR`) with exact `3×3` Joseph SPD covariance updates.

## 2. Verification Summary (`Tier 1 Targeted + Real Pixel 10 Replays`)
- **Targeted Incremental Gradle Run (`--verify-warm`, `a8e67722`, `0` new compiler warnings)**: **89/89 PASS** (`0` fail, `0` err, `0` skip):
  - `BarometricBucketDispersionTest`: **5/5 PASS** (incl. `ekfEffectiveDispersionVarM2_scalesPositiveFiniteAndGuardsNonFinite_tstFil054_2`)
  - `KinematicAltitudeSlopeEkfTest`: **21/21 PASS** (incl. `testPhysicalDemSelfStepGateChatterMemoryAndAnchorUpgrades_tstFil054_1`, `testWeatherOffset10To30m_convergesBaroBiasUnder3mWithin30To60s_tstFil054_2`)
  - `AltitudeAndSlopeDevice_ATTFusedTest`: **27/27 PASS** (incl. `testWaistBeltRunningWithDemTileEdgeJumps_suppressesAscentInflationAndSlopeSpikes_tstFil054_3`, `TST-FIL-040.1` flat+loop)
  - `OfflineTelemetryReplayHarnessTest`: **22/22 PASS** (incl. `replay_pixel10Run20261126DemJumpsAndCrossSportReplays_suppressesAscentInflationAndSlopeSpikes_tstFil054_3` + all archived Pixel 10 truth bounds)
  - `ArchitectureConformanceContractTest`: **11/11 PASS** | `InterfaceSignatureDriftContractTest`: **3/3 PASS**
- **Empirical Pixel 10 Replay Outcomes**:
  - `2026-11-26_162202` (run, `86` DEM jumps `>= 5 m` up to `21 m`): live ascent/descent **`156.5 / 154.4 m` -> `78.8 / 79.8 m`** (within `±20%` of `70.2 / 74.5 m` ERTS), live slope **`[-22%, +31%]` (`189` s `>= 15%`) -> `[-14.3%, +10.1%]` (`0` s `>= 15%`)**, loop closure `< 1.0 m`.
  - `2026-11-22_081402` (GNSS cycling `30.7 m <= 33.0 m`), `2026-11-26_060303` (`0` spikes), `2026-11-25_223826` (`0` spikes), `2026-11-23_093732`/`_171814`/`_182416`: zero regressions (`171814` improved `24 -> 0` spikes).
- **On-Device / UI / Localization**: Non-UI pure-Kotlin odometry/EKF bugfix (`0` UI, Compose, Activity/Fragment, Manifest, resource, or `strings*.xml` edits; `Localization Parity: N/A - 0 string changes`; APK install cleanly skipped per Rule 3.3 / Stage 5 §2).
- **Governance**: `verify_requirement_governance.py --sync-indexes` and `--base-ref sprint/2026-11-26_03_Nacht` 100% PASS; `auto_gate.py --ticket ATT-9749 --tier tier-a --base-ref sprint/2026-11-26_03_Nacht --write-bundle --advance-jira` PASS.
