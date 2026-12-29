# Stage 2 Requirement & Test Specification: ATT-10579 — Rear-Frame Trail-Tangent Heading in `RadarPoseTrailBuffer`

**Ticket**: [ATT-10579](https://atrainingtracker.atlassian.net/browse/ATT-10579) | **Parent Epic**: [ATT-1286](https://atrainingtracker.atlassian.net/browse/ATT-1286) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Refined IDs**: `REQ-TRK-105` (`.1`), `TST-TRK-105` (`.1`, `.2`) | **Localization Parity**: `N/A — 0 string changes`  
**Author**: AI Agent 1 (Lane 1 Author) | **Date**: 2026-12-15

---

## 1. Formal Requirement Refinement (`REQ-TRK-105`, `REQ-TRK-105.1`)
- **Title**: Continuous Radar Lateral Stabilization via Breadcrumb-Trail Projection, Adaptive Filtering & Smooth Overlay Animation (`ATT-10548`, `ATT-10579`) `[Implemented]`
- **System Requirement(s)**: `SYSREQ-TRK-006`, `SYSREQ-TRK-010` (no new `SYSREQ-*` or `SYS.3` external interfaces)
- **Priority**: High | **Type**: Functional | **Verification Method**: Unit, Integration, On-Device Manual
- **Living Shards**: `docs/requirements/req_tracking_cockpit_part4.md` (`v1.0.22`), `docs/tests/tst_tracking_cockpit_part3.md` (`v1.0.24`)

### Refined Normative Clause (`REQ-PRO-161` `Q1`–`Q5` Compliant — Single `SHALL`)
* **`REQ-TRK-105.1` (Rear-Frame Trail-Tangent Road-Frame Projection & Gated Degradation)**: The radar stabilization pipeline SHALL project each 2D radar target's range and lateral offset into local horizontal world coordinates using the rider position interpolated at `t_now - tau` ($\tau \in [0, 500]\text{ ms}$, default `150 ms`) and a rear-frame boresight heading derived from the recent spatial breadcrumb trail tangent anchored at that interpolated arc length (suppressing `1–2 Hz` handlebar micro-steering wobble at `60–140 m` via multi-scale curvature-consistent chords while preserving exact tangent tracking across `R = 20–50 m` turns and `±π` heading wraps, falling back to interpolated odometry heading when trail span is `< 2 m` or chord displacement is degenerate), expose an effective yaw rate incorporating both interpolated turn rate and deadband-gated handlebar-versus-trail steering excursion (`> 2.0°`) for downstream adaptive variance scaling, and compute signed road-relative cross-track distance against a bounded arc-length segment window (rejecting hairpin opposite branches and `> 0.5 m` off-end overshoots) whenever handlebar-mounted fused odometry is active (`speed >= 1.5 m/s`, handlebar carriage mode, fresh pose `<= 1.5 s`, trail span `>= target distance` up to `>= 180 m` at `~2 m` spacing), bypassing projection with zero crashes or non-finite outputs whenever speed `< 1.5 m/s`, carriage mode is non-handlebar, fused pose is absent/stale, trail span `< target distance`, or any input is non-finite.
* **`REQ-TRK-105.2`–`.4`**: Preserved unchanged (`Per-Target Range- & Yaw-Adaptive Filtering & Lane Hysteresis`, `Unbiased Close-Pass Clearance & Raw Telemetry Preservation`, `Smooth Continuous Horizontal Animation`).

### Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: `REQ-TRK-105.1` in `docs/requirements/req_tracking_cockpit_part4.md` (and `TST-TRK-105.1`/`.2` in `docs/tests/tst_tracking_cockpit_part3.md`).
2. **Historical Origin & Commit Trace**: `a63fb34d` (`ATT-10548`, initial Layer 1–3 lateral stabilization).
3. **Root Reason for Existing Formulation**: `ATT-10548` projected radar beams with instantaneous handlebar-derived `pose.headingRad`, assuming rigid phone-to-radar yaw alignment; real-world `2026-12-15_060541` telemetry revealed `14.7°/s` RMS / `5.5°` mean (`24.8°` peak) handlebar balance wobble rotating clean `80–125 m` seatpost beams off the road.
4. **Preservation of Core Invariants**: Retains `tau` latency interpolation across `±π`, hairpin bounded windowing, `> 0.5 m` off-end overshoot rejection, `<= 2 s` skew drop vs `> 2 s` rewind clear, `< 1.5 m/s`/non-handlebar/stale/short-trail/NaN bypass, `0` 50-Hz allocations, leaf-only lock discipline, raw `<= 3.0 m` close-pass clearance & `.radar_raw.csv.gz` fidelity, `0.3–0.5 s` close-range pull-out responsiveness, and `0` UI/string/DB edits.

---

## 2. 9-Language Localization Parity Audit
`N/A — 0 string changes` (no new or modified user-facing strings across any of the 9 canonical locales).

---

## 3. Acceptance Criteria (Given-When-Then) & Test Traceability Matrix (`TST-TRK-105`)
| Test ID | Target Suite (`app/src/test/...`) | Given-When-Then Verification Scope (`@Tst("TST-TRK-105.*")`) | Maps To |
| :--- | :--- | :--- | :--- |
| `TST-TRK-105.1` | `RadarPoseTrailBufferTest.kt` | **AC-1 (Straight-Road Wobble Rejection at `80–125 m`) & AC-2 (Curve Preservation `R = 20–50 m`)**: **Given** a straight breadcrumb trail with `±3–8°` `1–2 Hz` handlebar wobble and `24.8°` peak excursion (`r = 80–125 m`, seatpost radar `x ≈ 0`), **When** `projectTargetToRoadFrame()` runs, **Then** projected `|x_road| < 0.30 m` (rejecting the `8.7–41.9 m` handlebar swing) and `yawRateRadPs` reflects deadband-gated steering excursion even at $\dot{\delta}=0$ wobble peaks. **Given** `R = 20, 30, 40, 50 m` curves, `R = 45 m` S-bend, physical `4.5°` curved bike weave, `R = 10 m` hairpin, `90°` interior corner, and `tau = 200 ms` across `±π` wrap, **When** projected, **Then** `|x_road| < 0.30 m` (`-2.0 ± 0.30 m` passing) is preserved; short trails (`< 2 m`, `2–8 m`, `8–16 m`), degenerate zero-displacement chords, low speed `< 1.5 m/s`, non-handlebar, stale, and `NaN`/Inf degrade safely without crashes/`NaN`. | `REQ-TRK-105.1` |
| `TST-TRK-105.2` | `RadarLateralStabilizerTest.kt` | **AC-1 (End-to-End Straightaway Chatter < Raw & < `L2`-Only) & AC-2 (Sharp `R = 20–50 m` Turns & Close-Range Pull-Outs)**: **Given** realistic `80–125 m -> 25 m` straightaway encounters with `±3–8°` `1–2 Hz` handlebar wobble (`14.7°/s` RMS, `24.8°` excursion) and BLE V2 noise (synthetic `2026-12-15_060541` profile + conditional archive replay if present), **When** stabilized via Layer 1+2, **Then** lane flip count and peak lateral swing are strictly lower than both raw BLE V2 and `L2`-only (`omega = 0`). **Given** sharp `R = 20 m` curve entry + steady turn (`r = 25–40 m`, `tid=162`/`tid=198` profile) and close-range `15–30 m` pull-out (`0 -> -1.8 m`), **Then** curve blowout suppression (`< 3.5 m` vs `> 15 m` `L2`-only) and `0.3–0.5 s` overtake convergence are preserved without regressions. | `REQ-TRK-105.1`, `REQ-TRK-105.2` |
| `TST-TRK-105.3` / `.4` | `BTLERadarDeviceTest.kt`, `AttFusedDeviceTest.kt`, `ArchitectureConformanceContractTest.kt`, `DetailedDesignParityContractTest.kt` | **Regression & Contract Parity**: Existing `BTLERadarDevice` raw `<= 3.0 m` close-pass & sidecar isolation, `AttFusedDevice` pose trail lifecycle, LoC budgets (`RadarPoseTrailBuffer.kt <= 480 / 1,500`), SWE.3 parity (`fusion_ekf.md`, `my_btle_device.md`), and `:app:detekt` (`0`) remain 100% green. | `REQ-TRK-105.3`, `REQ-TRK-105.4` |
