# Stage 5 Walkthrough & Verification: ATT-10648

**Ticket**: `ATT-10648` (`tier-a`, `severity-major`, `3 SP`, Parent Epic `ATT-1286`)  
**Target Release**: `V5.0.0` (verified `ACTIVE/UNRELEASED`; parent `Lösungsversion` remains `None` per Core Rule 8)  
**Gate 3 Sub-Task**: `ATT-10680` (`GATE_PASSED` verified via `jira_util.py check-gate ATT-10680` prior to Stage 4)  
**Requirements & Tests Verified**: `REQ-CON-030` (`.4.1`, `.4.4`, `.4.5`), `TST-CON-030` (`.3`, `.4`) — promoted `[Planned]` -> `[Verified]`  
**Evidence Bundle**: `docs/engineering/test_evidence/tickets/ATT-10648/manifest.json`

## 1. Summary of Implemented Fixes & Gate 3 Guardrails
- **Defect 1 — Post-Pass `<= 0.0 m` `ThreatLevel.NONE` Speed Preservation (`RadarWindowAggregator.kt` `423 / 480` LoC)**:
  - In `updateTrackedNonApproachingTargetLocked()`, guarded `lastRangeMeters`/`minRangeMeters`/`appendRangeSample()` behind `target.rangeMeters.isFinite()` and skipped `pushSpeedAndRecompute(track, 0.0f)` strictly when `target.rangeMeters.isFinite() && target.rangeMeters <= 0.0f`.
  - Positive-range (`> 0.0f`) and non-finite `ThreatLevel.NONE` frames keep decaying `lastConfirmedSpeedMps` to `0.0f` (rejecting slowing/roundabout followers like `tid=233`), while `RadarV2PacketDecoder` keeps returning `ThreatLevel.NONE` at `<= 0.0 m` for clean live rear-alert clearing.
- **Defect 2 — Strictly-Positive Bounded Lateral Passing Clearance (`RadarWindowAggregator.kt`)**:
  - Added `MIN_PLAUSIBLE_PASSING_LATERAL_METERS = 0.0` and enforced `lat > MIN_PLAUSIBLE_PASSING_LATERAL_METERS && lat <= MAX_PLAUSIBLE_PASSING_LATERAL_METERS` in `captureBoundedPassingLateral()`.
  - Close-range RearVue 820 masked `0x00 -> 0.0 m` frames (`tid=62`) never latch `RADAR_PASSING_DISTANCE_m = 0.0 m` or overwrite prior valid clearance (`>= 0.1 m`, verified at `0.3 m` / `0.5 m` narrow boundaries per Gate 3 Guardrail #3), while `RadarV2PacketDecoder` preserves `0.0f` (`IN_RIDER_LANE`) for live centerline rendering.
- **Defect 3 — Dimension-Weighted Non-Monotonic Large-Vehicle Classification (`RadarWindowAggregator.kt`)**:
  - Replaced monotonic `TrackedTargetInfo.vehicleSizeCategory` with 5 zero-defaulted counters (`confirmedLargeDimFrames`, `confirmedNonLargeDimFrames`, `largeCategoryFrames`, `nonLargeCategoryFrames`, `lastCategoryWasLarge`) updated strictly once per approaching frame in `updateApproachingTargetLocked()` (Gate 3 Guardrail #2 — zero Frame-1 double counting).
  - In `updateVehicleSizeClassification()`, independently sanitized `vehicleWidthMeters` and `vehicleLengthMeters` via `?.takeIf { it.isFinite() && it > 0.0f } ?: 0.0f` (Gate 3 Guardrail #1), voting `confirmedLargeDimFrames` for `length >= 6.0f || width >= 2.25f`. `isConfirmedLargeVehicle()` resolves via strict dimension-confirmed majority when any positive dimensions exist, falling back to `lastCategoryWasLarge && largeCategoryFrames >= nonLargeCategoryFrames` when no dimensions are reported (preserving BLE V1 / ANT+ / dim-less `TRUCK_OR_BUS` tracks).
- **SWE.3 Living Detailed Design**: Synced `docs/architecture/detailed_design/my_btle_device.md` (`v1.0.41`, `RadarWindowAggregator.kt 423/480` LoC, `REQ-PRO-114`).
- **Scope Boundary**: Zero UI/string changes (`N/A - 0 string changes`), zero SQLite schema changes; auto-pause counting (`ATT-10629`) and `byte[1]` corridor/threat-class decoding (`ATT-10651`) remain cleanly out of scope.

## 2. Verification Evidence & Test Results
- **Tier-1 Targeted Unit & Contract Suite (`--rerun`, `138 / 138` PASS, `0` failed, `0` skipped)**:
  - `RadarWindowAggregatorTest` (`12/12`, incl. 3 new `@Tst("TST-CON-030.4")` tests covering `tid=169` 12-frame tail, `2026-12-16` `tid=250/251/10` tails, positive-range `tid=233` rejection, `tid=62` masked `0.0 m` + `1.6 m` preservation + `0.3 m`/`0.5 m` narrow passes, per-field `NaN`/`Infinity` sanitization, Frame-1 parity, real `2.25x15.0 m` truck, and dim-less `TRUCK_OR_BUS`).
  - `RadarV2PacketDecoderTest` (`4/4`, incl. `@Tst("TST-CON-030.3")` `testRearVue820RealCaptureWireSequences_postPassTailMaskedZeroLatAndTransientTruck` decoding verbatim `2026-12-17_060455.radar_raw.csv.gz` hex payloads for `tid=169` and `tid=62` end-to-end into `RadarWindowAggregator`).
  - `BTLERadarDeviceTest` (`78/78`), `ANTBikeRadarDeviceTest` (`25/25`), `ArchitectureConformanceContractTest` (`16/16`), `DetailedDesignParityContractTest` (`3/3`).
- **On-Device / Emulator Check**: Non-UI backend sensor aggregation ticket (`0` UI/Compose/Manifest/resource/Service changes) — emulator APK install skipped cleanly per `stage5-verification` §2 / `Rule 3.3`.
- **Automated Gate & Governance**: `verify_requirement_governance.py` (`--sync-indexes` + full quality/spec/link/header checks, `tst_tracking_cockpit_part2.md = 3,994/4,000` lines) and `tools/auto_gate.py --ticket ATT-10648 --tier tier-a --batch-size 8 --write-bundle --advance-jira` archived SHA-256 evidence bundle under `docs/engineering/test_evidence/tickets/ATT-10648/manifest.json`.
- **Branch Integrity**: Preserved `feature/ATT-10648` intact for Stage 6 Cold Review (`sprint/2026-12-17_02_Spät` untouched).

## 3. Acceptance Criteria Traceability
| AC | Requirement / Test | Verified Behavior |
| :--- | :--- | :--- |
| **AC 1** | `REQ-CON-030.4.1` / `TST-CON-030.4` | `tid=169` (`12` `NONE` tail frames `0.0..-4.6 m`) and `2026-12-16` `tid=250/251/10` (`3–4` `NONE` tails) count strictly once (`4/4`, clearances `3.6/2.1/3.1/3.4 m`), while positive-range `NONE` followers (`tid=233`) & turn-exits remain rejected (`0` false positives). |
| **AC 2** | `REQ-CON-030.4.4` / `TST-CON-030.4` | `tid=62` masked `0x00 -> 0.0 m` frames never latch `RADAR_PASSING_DISTANCE_m = 0.0 m` (`null`) and never overwrite prior valid `1.6 m` clearance, while narrow `0.3 m`/`0.5 m` close passes still latch cleanly. |
| **AC 3** | `REQ-CON-030.4.5` / `TST-CON-030.4` | `tid=62` far zero-dim `TRUCK_OR_BUS` -> car `1.75x4.0 m` (`0` large) and dim-less `TRUCK_OR_BUS` -> `CAR`/`UNKNOWN_OR_LIGHT` (`0` large); confirmed `>= 6.0 m`/`>= 2.25 m` trucks (incl. trailing zero-dim dropout & `NaN` field) and dim-less `TRUCK_OR_BUS` still count (`+1`). |
| **AC 4** | `REQ-CON-030.3.3`, `.4.1/.4.4/.4.5` / `TST-CON-030.3`, `.4` | Verbatim `2026-12-17_060455.radar_raw.csv.gz` wire payloads (`tid=169`, `tid=62`) decoded by `RadarV2PacketDecoder` and aggregated end-to-end by `RadarWindowAggregator` pass 100%. |
