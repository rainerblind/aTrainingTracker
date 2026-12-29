# Walkthrough: ATT-10651 — BLE V2 `byte[1]` Threat-Class Enum, Dimension Size Classification & Phantom Suppression

- **Jira Ticket**: `ATT-10651` (`3 SP`, `tier-a`, `severity-major`, Epic `ATT-1286`, Target Release `V5.0.0`)
- **Gate 3**: `ATT-10769` (`PASSED`)
- **Requirements / Tests Promoted to `[Verified]`**: `REQ-CON-030` (`.3.3`, `.3.5`), `TST-CON-030` (`.3`, `.6`), `REQ-SIM-002` (`.5`), `TST-SIM-002`, `TST-SIM-003`, SWE.3 `docs/architecture/detailed_design/my_btle_device.md` (`v1.0.52`)
- **Localization**: `N/A` (`0` string resource changes)
- **SHA-256 Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-10651/`](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/docs/engineering/test_evidence/tickets/ATT-10651/manifest.json)

## 1. Summary of Changes
1. **Authentic Garmin V2 `byte[1]` & Dimension-Based Vehicle Size (`RadarV2PacketDecoder.kt`, `337 / 480` LoC)**:
   - Added `RadarV2ThreatClass` (`HIGH=36`, `NORMAL_STABLE=26`, `NORMAL=23`, `LOW=16`, `LOW_STABLE=13`, `UNKNOWN=4`); `LOW`/`LOW_STABLE`/`UNKNOWN` decode to `ThreatLevel.NONE`.
   - Replaced erroneous `byte[1]` size mapping with `classifyVehicleSize(lengthMeters, widthMeters)` strictly from `byte[5]`/`byte[6]` (`>= 6.0 m || >= 2.25 m -> TRUCK_OR_BUS`, `>= 3.0 m || >= 1.5 m -> CAR`, else `UNKNOWN_OR_LIGHT`).
   - Added stateless unconfirmed wide-lateral high-speed phantom check (`len == 0 && wid == 0 && |lat| > 15.0 m && spd >= 15.0 m/s -> ThreatLevel.NONE`).
2. **Stateful Phantom-Track Filter & Live Overlay Separation (`RadarV2PacketDecoder.kt` + `BTLERadarDevice.java`, `1,484 / 1,500` LoC)**:
   - Added leaf-locked `RadarV2PhantomTrackFilter` tracking `lastNonZeroLatMeters` (never overwritten by `< 0.05 m` or null/non-finite frames; advances while suppressed only on `|Δlat| < 10.0 m` so smooth curves `-16 -> -13 -> -10 -> -7.5 m` recover while snap-unmask `-28 -> 0.0 -> -7.9 m` and direct teleports `-25 -> -7.5 -> -7.4 m` stay suppressed), bidirectional kinematic `tid`-reuse reset (`range - lastRange > 25.0 m || lastRange - range > max(25.0, 50.0 * dtSec + 10.0)` + `2_000 ms` TTL), strict `everInCorridor` gating (`!suppressed && effThreat != NONE && |lat| in 0.05..8.0 m`), null/non-finite range/lateral safety, and live-overlay `ThreatLevel.NONE` exclusion preserving active post-pass `range <= 0 m` tails.
   - Wired `mV2PhantomTrackFilter` in `BTLERadarDevice.processTargets()` (for `mIsV2Stream`) and `cancelV2ReassemblyState()` (all 5 lifecycle resets), preserving verbatim pre-filter `RadarRawTelemetryRecorder.recordBleV2Frame()` sidecar logging.
3. **Simulator & Replay Tooling (`tools/ble_radar_simulator.py`, `1,615` LoC)**:
   - Added `V2TargetClass`, authentic `byte[1]` threat-class encoding in `RadarPayloadBuilder.build_v2_payload(authentic=True)` (shared with `tools/replay_workout.py`), `v2_target_class` & `is_phantom_preset` propagation in `RadarTargetState.copy()`, and off-corridor phantom preset `'g'` (`tid=62`, `80 m`, `38 m/s`, `lat=-24 m`, `0x0 m`, `< 60 m` `HIGH -> LOW` downgrade scoped strictly to `is_phantom_preset`).

## 2. Verification & Replay Evidence
- **Real Capture Replay (`att10651_2026_12_17_radar_v2_raw.csv`, `1,005` frames from Pixel 10 `2026-12-17_060455.radar_raw.csv.gz`)**:
  - Phantom `tid=62` (`19` frames, `0x24 -> 0x10`, `lat=-23.6 m` ending in `4` masked `0.0 m` tail frames, `39.0 m/s`): **`0` live overlay frames**, **`0` `FAST_APPROACHING` alerts**, **`0` pass counts**, **`0` extrema pollution**.
  - Real vehicles (`tid=169, 209, 216, 233`): **`100%` preserved** (`tid=169` `CAR` passing clearance `3.6 m`, `tid=216` & `tid=233` active in-corridor threats).
  - Verbatim `2026-12-19_085437` snap-to-zero `0x24` bursts (`tid=96` `40.5 m/s` & `tid=251` `29.0 m/s` with `4.0x1.75 m` dims): **`0` live overlay targets**, **`0` alerts**, **`0` pass counts**, **`0.0 m/s` approach-speed extrema**, verbatim raw sidecar logging confirmed.
- **Targeted Android Tier-1 & Contract Tests (`145/145 PASS`, `:app:detekt` `0` issues)**:
  - `BTLERadarDeviceTest` (`86/86`, incl. all 3 `00B4` reassembly tests), `RadarV2PacketDecoderTest` (`9/9`), `RadarV2ScanReassemblerTest` (`3/3`), `RadarWindowAggregatorTest` (`14/14`), `RadarLateralStabilizerTest` (`5/5`), `RadarRawTelemetryRecorderTest` (`9/9`), `ArchitectureConformanceContractTest` (`16/16`), `DetailedDesignParityContractTest` (`3/3`).
- **Python Simulator & Replay Tests (`87/87 PASS`)**:
  - `python3 -m unittest -v tools/test_ble_radar_simulator.py tools/test_replay_workout.py`.
- **On-Device / Emulator Scope**: Pure BLE V2 packet decoder + service filter + Python CLI simulator (`0` Compose/Activity/XML/Manifest changes); verified end-to-end against authentic Pixel 10 RearVue 820 BLE V2 wire captures and full `BTLERadarDevice` GATT notification pipeline.
