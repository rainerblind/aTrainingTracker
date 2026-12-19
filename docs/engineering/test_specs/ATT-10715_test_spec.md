# Stage 2 Requirement & Test Specification: ATT-10715 — Damp Fast Left-to-Right Radar Car Wobble During Riding Sway

**Ticket**: [ATT-10715](https://atrainingtracker.atlassian.net/browse/ATT-10715) | **Parent Epic**: [ATT-1286](https://atrainingtracker.atlassian.net/browse/ATT-1286) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Refined IDs**: `REQ-TRK-105` (`.1`, `.2`, `.4`), `TST-TRK-105` (`.1`, `.2`, `.4`) | **Localization Parity**: `N/A — 0 string changes`  
**Author**: AI Agent 1 (Lane 1 Author) | **Date**: 2026-12-18

---

## 1. Formal Requirement Refinement (`REQ-TRK-105`)
- **Title**: Continuous Radar Lateral Stabilization via Breadcrumb-Trail Projection, Adaptive Filtering & Smooth Overlay Animation (`ATT-10548`, `ATT-10579`, `ATT-10715`) `[Planned]`
- **System Requirement(s)**: `SYSREQ-TRK-006`, `SYSREQ-TRK-010` (no new `SYSREQ-*` or `SYS.3` external interfaces)
- **Priority**: High | **Type**: Functional | **Verification Method**: Unit, Integration, On-Device Manual
- **Living Shards**: `docs/requirements/req_tracking_cockpit_part4.md` (`v1.0.45`), `docs/tests/tst_tracking_cockpit_part3.md` (`v1.0.60`); `REQ-TRK-062`/`REQ-TRK-089` and `tst_tracking_cockpit_part2.md` (`4,000/4,000` line cap) require **0** edits.

### Refined Normative Clauses (`REQ-PRO-161` `Q1`–`Q5` Compliant — Single `SHALL` per Clause)
* **`REQ-TRK-105.1` (Post-Turn Breadcrumb Divergence Guard)**: Extends rear-frame trail-tangent road-frame projection so the pipeline SHALL reject cross-track breadcrumb matches whenever (a) matched segment heading diverges from rear-frame heading by `>= 35°` with `|x_road| > 3.0 m` and `|x_road| > |x_raw|`, OR (b) projection expands off-road beyond `|x_road| > 5.0 m` and `|x_road| > |x_raw| + 3.0 m`, degrading cleanly (`null` -> `rawLat` fallback) without affecting `R = 20–50 m` curves, S-bends, hairpins, weaves, or interior `90°` corners.
* **`REQ-TRK-105.2` (Sway-Tuned Kalman & Range-Adaptive Lateral Slew Cap)**: The per-target 1D lateral Kalman filter SHALL use real-sway parameters ($Q = 0.25\text{ m}^2/\text{s}$, $\sigma_0 = 0.30\text{ m}$, $\sigma_\theta = 0.045\text{ rad}$, $c_\omega = 0.50\text{ s}^2$) bounded by a linear range-adaptive slew-rate limiter (`<= 0.70 m/s` at `d >= 40 m` ramping to `<= 2.00 m/s` at `d <= 15 m`) with existing Schmitt lane hysteresis (`0.80/1.20 m`, `2.00/2.40 m`), bounding far-range (`>= 40 m`) lateral screen velocity to `<= 15 %W/s` and cutting lateral travel `>= 50%` on `2026-12-18_060947` (`tid=160`/`165`/`19`) while shifting close-range (`<= 15 m`) `0.0 -> -2.5 m` overtake pull-outs (`1.5–2.0 s`) into the passing lane within `<= 1.5 s`.
* **`REQ-TRK-105.3` (Analytics & Raw Telemetry Invariant)**: Preserved unchanged — `BTLERadarDevice` feeds unmodified raw targets to `RadarWindowAggregator` (`REQ-CON-030.4`) and `.radar_raw.csv.gz` (`REQ-EXP-056`).
* **`REQ-TRK-105.4` (Calm `380 ms` Horizontal Tween & `> 50 m` Far-Range Gain Attenuation)**: Live radar overlay markers SHALL animate horizontal `X` with `HORIZONTAL_ANIMATION_DURATION_MS = 380` (`FastOutSlowIn`) and apply `1:1` horizontal gain for `rangeMeters <= 50 m` (`[0.15, 0.85]`, RHT/LHT), linearly attenuating strictly beyond `50 m` (`1.00x` at `50 m` to `0.55x` at `>= 120 m`, non-finite range safe `1.00x`, preserving lane side and 1D V1/ANT+ edge alignment).

### Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: `REQ-TRK-105` (`.1`, `.2`, `.4`) in `docs/requirements/req_tracking_cockpit_part4.md` and `TST-TRK-105` in `docs/tests/tst_tracking_cockpit_part3.md`.
2. **Historical Origin & Commit Trace**: `a63fb34d` (`ATT-10548`), `18601e98` (`ATT-10579`), `8995baed` (`ATT-10551`).
3. **Root Reason for Existing Formulation**: `ATT-10548` targeted fast `0.3–0.5 s` instantaneous-step tracking (`Q = 1.8`, `σ_θ = 0.022`, unbounded slew, `180 ms` tween, uniform far gain, `20 m` projection bound) prior to `2026-12-18_060947` real-world evidence showing `55–236 %W/s` sway whipping and `+19 m` post-turn corner snaps.
4. **Preservation of Core Invariants**: Retains `R = 20–50 m` curve blowout suppression, S-bends, hairpins, interior `90°` corners, `tau` interpolation across `±π`, `0` 50-Hz allocations, leaf lock DAG, `<= 50 m` `1:1` horizontal mapping (`[0.15, 0.85]`, RHT/LHT), 1D V1/ANT+ edge alignment, 100% touch pass-through, raw `<= 3.0 m` `RADAR_PASSING_DISTANCE_m` in `RadarWindowAggregator`, raw `.radar_raw.csv.gz` recording, and `0` string/SQLite changes.

---

## 2. 9-Language Localization Parity Audit
`N/A — 0 string changes` (zero user-visible string additions or edits across all 9 canonical locales).

---

## 3. Acceptance Criteria (Given-When-Then) & Test Traceability Matrix (`TST-TRK-105`)
| Test ID | Target Suite (`app/src/test/...`) | Given-When-Then Verification Scope (`@Tst("TST-TRK-105.*")`) | Maps To |
| :--- | :--- | :--- | :--- |
| `TST-TRK-105.1` | `RadarPoseTrailBufferTest.kt` | **AC-2 (No Post-Turn Breadcrumb Spike) & Curve Preservation**: **Given** a `90°` turn onto a new straight road (`6–50 m` past corner) and cars at `40–85 m` (`rawLat ∈ ±3 m`), **When** `projectTargetToRoadFrame()` runs, **Then** perpendicular pre-turn matches return `null` (zero `> 10 m` snap, clean `rawLat` fallback) while `R = 20–50 m` curves, S-bends, hairpins, physical weaves, and interior `90°` corners preserve `< 0.30 m` (`+1.41 m` corner) projection. | `REQ-TRK-105.1` |
| `TST-TRK-105.2` | `RadarLateralStabilizerTest.kt` | **AC-1 (Real `2026-12-18_060947` Sway Damping) & AC-3 (Close-Range Pull-Out Responsiveness)**: **Given** authentic `2026-12-18_060947` tracks (`tid=158`, `160`, `165`, `203`, `19`) replayed through `RadarLateralStabilizer` + `RadarOverlayMath`, **Then** far-range (`>= 40 m`) lateral screen velocity stays `<= 15 %W/s`, total travel drops `>= 50%` on `tid=160`/`165`/`19`, and `> 8 %W` reversals drop significantly without losing true lane side. **Given** a car at `<= 15 m` pulling out smoothly `0.0 -> -2.5 m` over `1.5–2.0 s`, **Then** stabilized lateral offset enters `CHANGING_LANE` and visibly shifts into the passing lane within `<= 1.5 s`; on straightaway wobble, `l12FlipsTotal <= l2OnlyFlipsTotal` (`< rawFlipsTotal / 5`, hitting the `8`-flip Frame-0 floor vs `696` raw) with strictly lower post-settling L1+L2 lateral RMS/peak jitter than L2-only, while `R = 20 m` sharp curve suppression and pocket `omega = 0` vs turning responsiveness remain green. | `REQ-TRK-105.2` |
| `TST-TRK-105.3` | `BTLERadarDeviceTest.kt`, `RadarWindowAggregatorTest.kt`, `RadarSpatialAudioMathTest.kt`, `RadarAlertManagerTest.kt` | **AC-3 (Raw Analytics Isolation)**: **Given** BLE V2 close-pass frames (`<= 3.0 m`), **When** processed by `BTLERadarDevice`, **Then** `RadarWindowAggregator` passing-clearance metrics and `.radar_raw.csv.gz` receive unmodified raw targets with zero regression. | `REQ-TRK-105.3` |
| `TST-TRK-105.4` | `RadarEdgeOverlayTest.kt`, `RadarTopDownVehicleMarkerTest.kt`, Contract Suites | **AC-1/AC-3 (Calm `380 ms` Overlay & `> 50 m` Far-Range Gain) + `Rule 8.5` Visual Audit**: **Given** `RadarOverlayMath` and `RadarEdgeOverlay` Smart Overlay + Compact Strip, **Then** `HORIZONTAL_ANIMATION_DURATION_MS == 380`, `<= 50 m` keeps `1:1` mapping (`[0.15, 0.85]`, RHT/LHT; `L2678` 1D-vs-2D lane-guide centering aligned to `45 m`), `> 50 m` attenuates linearly to `0.55x` (`>= 120 m`, verified at `80/120/175 m`, non-finite safe `1.00x`), mid-tween horizontal gliding stays continuous (settle windows `>= 350/420 ms`), Light/Dark/AMOLED/DE screenshots (`ATT-10715_*.png`) pass `Rule 8.5`, live `emulator-5554` is crash-free, and LoC/SWE.3/`detekt` contracts pass. | `REQ-TRK-105.4` |
