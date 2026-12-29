# Stage 5 Verification & Walkthrough: `ATT-10715`

**Ticket**: `ATT-10715` (`3 SP`, `tier-a`, `severity-major`, Bug) | **Target Release**: `V5.0.0` | **Branch**: `feature/ATT-10715` | **Epic**: `ATT-1286`  
**Requirements**: `REQ-TRK-105` (`.1`, `.2`, `.4` refined; `.3` invariant) `[Verified]` | **Tests**: `TST-TRK-105` (`.1`–`.4`) `[Verified]`  
**Evidence Bundle**: `docs/engineering/test_evidence/tickets/ATT-10715/manifest.json` | **Localization Parity**: `N/A - 0 string changes`

## 1. Summary of Implemented Changes
1. **Post-Turn Breadcrumb Divergence Guard (`RadarPoseTrailBuffer.kt`, `540 / 570` LoC, `REQ-TRK-105.1`)**:
   - Added zero-allocation `isDivergentPostTurnProjection(bestSigned, bestSegHeading, frameHeadingRad, rawLat)` rejecting cross-track breadcrumb matches after `90°` turns whenever (a) matched trail segment heading diverges `>= 35°` with `|x_road| > 3.0 m` and `|x_road| > |x_raw|`, OR (b) projection expands off-road (`|x_road| > 5.0 m` and `|x_road| > |x_raw| + 3.0 m`), returning `null` for clean `rawLat` fallback while preserving `R = 20–50 m` curves, S-bends, hairpins, weaves, and interior `90°` vertices (`< 0.30 m` / `+1.41 m`).
2. **Sway-Tuned Lateral Kalman & Range-Adaptive Slew Limiter (`RadarLateralStabilizer.kt`, `263 / 310` LoC, `REQ-TRK-105.2`)**:
   - Retuned Kalman parameters for real cycling sway (`PROCESS_NOISE_Q = 0.25`, `SIGMA_0_METERS = 0.30`, `SIGMA_THETA_RAD = 0.045`, `C_OMEGA_SEC2 = 0.50`) and added `@JvmStatic computeMaxLateralSlewMps(rangeMeters)` ramping linearly from `2.0 m/s` at `<= 15 m` down to `0.70 m/s` at `>= 40 m` (conservative `0.70 m/s` on non-finite input).
   - Preserved `BTLERadarDevice.java` (`1,468 / 1,500`) and `RadarWindowAggregator.kt` (`446 / 480`) completely untouched (`0` edits) so raw close-pass `<= 3.0 m` clearance metrics and `.radar_raw.csv.gz` remain invariant (`REQ-TRK-105.3`).
3. **Calm `380 ms` Horizontal Tween & `> 50 m` Far-Range Gain Attenuation (`RadarOverlayMath.kt` `725 / 760` LoC, `RadarEdgeOverlay.kt` `1,371 / 1,385` LoC, `REQ-TRK-105.4`)**:
   - Increased `HORIZONTAL_ANIMATION_DURATION_MS` from `180` to `380` ms across Smart Overlay (`TOP_DOWN_VEHICLES` & `COMPACT_BADGE`) and Compact Strip (`RadarVerticalRailTargetDot`).
   - Added `calculateFarRangeLateralGain(rangeMeters)` preserving exact `1:1` mapping for `<= 50 m` (`[0.15, 0.85]`, RHT/LHT) and linearly tapering to `0.55x` at `>= 120 m` (non-finite safe `1.00x`, preserving true lane side and 1D V1/ANT+ edge alignment).
4. **SWE.3 Living Design & Authentic Fixture (`fusion_ekf.md` `v1.0.56`, `my_btle_device.md` `v1.0.47`, `att10715_2026_12_18_radar_tracks.csv`)**:
   - Synced detailed design LoC & invariants and committed real `2026-12-18_060947` (`tid=158/160/165/203/19`) replay fixture.

## 2. Verification Evidence (`Tier 1 Targeted, Compose UI, Emulator & Static Analysis`)
| Suite / Check | Scope & Command | Result |
| :--- | :--- | :---: |
| `RadarPoseTrailBufferTest` | Targeted `--rerun` (incl. `@Tst("TST-TRK-105.1")` post-`90°`-turn guard + curve/S-bend/hairpin preservation) | `6/6 PASS` |
| `RadarLateralStabilizerTest` | Targeted `--rerun` (incl. `@Tst("TST-TRK-105.2")` `2026-12-18_060947` replay, close pull-out `<= 1.5 s`, frame-to-frame jitter RMS & slew cap) | `4/4 PASS` |
| `RadarWindowAggregatorTest`, `BTLERadarDeviceTest` | Targeted `--rerun` (incl. `@Tst("TST-TRK-105.3")` raw `<= 3.0 m` clearance & `.radar_raw.csv.gz` isolation) | `14/14`, `84/84 PASS` |
| `RadarEdgeOverlayTest`, `RadarTopDownVehicleMarkerTest` | Robolectric `createComposeRule()` UI + `@Tst("TST-TRK-105.4")` (`380 ms` tween, `> 50 m` attenuation, `Rule 8.5` PNG capture) | `61/61`, `13/13 PASS` |
| `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest` | Targeted `--rerun` (LoC ceilings & SWE.3 parity) | `16/16`, `3/3 PASS` |
| Live Emulator Smoke (`emulator-5554`) | `agent_emulator.py exec --ensure`: `install -r app-play-debug.apk`, cold start `MainActivityWithNavigation`, `logcat -b crash -d` clean (`0` crashes/ANRs) | `PASS` |
| Governance & `auto_gate.py` | `verify_requirement_governance.py` (`exit 0`) + `auto_gate.py --ticket ATT-10715 --tier tier-a --write-bundle --advance-jira` (incl. diff-scoped `:app:detekt` `0`) | `PASS` |

## 3. Visual Self-Inspection (`Rule 8.5` — 4-Point Checklist via `read_file`)
- **Screenshots**: [ATT-10715_smart_overlay_light.png](img/ATT-10715_smart_overlay_light.png) (`720x502`, `44 KB`), [ATT-10715_smart_overlay_dark_de.png](img/ATT-10715_smart_overlay_dark_de.png) (`720x502`, `39 KB`, `md5` distinct), [ATT-10715_emulator_cockpit.png](img/ATT-10715_emulator_cockpit.png) (`720x1600`, `156 KB`).
- **Checklist**: (1) **Geometry/Orientation**: `14 m` (`-2.3 m`) sits full `1:1` in left passing lane, `48 m` (`-1.2 m`) mid-lane, `120 m` truck (`-2.4 m`) calmly attenuated (`0.55x`) closer to center while remaining left of rider lane; lane guides and count badge (`3`) aligned. (2) **Color/Theme**: Crisp Light & true-black AMOLED contrast, red/amber threat fills, zero artifacts. (3) **Typography**: Zero mid-word wraps, clipping, or ellipsizing in EN (`Top-Down`/`Compact`, `14m`/`48m`/`120m`) and DE (`Kompakt`). (4) **Touch Ergonomics**: 100% pass-through overlay preserved; live emulator cockpit renders cleanly with zero crashes.

## 4. Acceptance Criteria Verification
- **AC-1 (Real Straight-Road Sway Damping)**: Verified on authentic `2026-12-18_060947` (`tid=158/160/165/203/19`) in `RadarLateralStabilizerTest`: far-range (`>= 40 m`) lateral screen velocity `<= 15 %W/s`, total travel cut `>= 50%` on `tid=160`/`165`/`19`, reversals cut sharply while preserving true lane side.
- **AC-2 (No Post-Turn Breadcrumb Spike)**: Verified in `RadarPoseTrailBufferTest`: `90°` post-turn targets (`40–85 m`, `rawLat ∈ ±3 m`) reject perpendicular pre-turn snaps (`null` -> `rawLat` fallback) while preserving `R = 20–50 m` curves, S-bends, hairpins, weaves, and interior corners.
- **AC-3 (Close-Range Pull-Out & Raw Analytics Untouched)**: Verified in `RadarLateralStabilizerTest` + `RadarEdgeOverlayTest` + `BTLERadarDeviceTest` + `RadarWindowAggregatorTest`: `<= 15 m` smooth `0 -> -2.5 m` pull-out enters passing lane within `<= 1.5 s`, and raw `<= 3.0 m` clearance metrics / `.radar_raw.csv.gz` are completely untouched.
