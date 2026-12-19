# Stage 1 Analysis: ATT-10651 — RearVue 820 BLE V2 `byte[1]` Threat Decoding, Dimension-Based Size & Phantom Suppression

**Ticket**: [ATT-10651](https://atrainingtracker.atlassian.net/browse/ATT-10651) (`3 SP`, `Bug`, `tier-a`, `severity-major`) | **Epic**: `ATT-1286` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-19_02_Spät` | **Branch**: `feature/ATT-10651` | **Author**: Lane 1 Author (`--as agent1`) | **Date**: 2026-12-19

---

## 1. Forensic Problem Domain & Root Cause Analysis
Forensic audit of `RadarV2PacketDecoder.kt` (`178` LoC), `BTLERadarDevice.java` (`1,473` LoC), `RadarWindowAggregator.kt` (`446` LoC), `RadarOverlaySessionState.kt`, `RadarRawTelemetryRecorder.kt`, `tools/ble_radar_simulator.py`, and `tools/replay_workout.py` against all `5,366` rows of attached Pixel 10 RearVue 820 capture `2026-12-17_060455.radar_raw.csv.gz` (`8` V2 tracks: phantom `tid=62` vs. real `tid=85, 109, 167, 169, 209, 216, 233`) plus `2026-12-19_085437` field evidence (`tid=96`, `tid=251`) identifies four coupled root causes:
1. **`byte[1]` Misinterpreted as Vehicle Size Instead of Threat Class (`RadarV2PacketDecoder.kt:55, 125-129`)**:
   - `decodeTarget()` maps `byte[1]` (`36 -> TRUCK_OR_BUS`, `23|26 -> CAR`, else `UNKNOWN_OR_LIGHT`), ignoring physical dimensions `byte[5]` (`length = raw * 0.25 m`) and `byte[6]` (`width = raw * 0.25 m`).
   - Empirical proof: light `2.0 x 1.0 m` vehicle `tid=233` (`cls=23`) was misclassified `CAR`; `4.0 x 1.75 m` cars carry `26`/`23`; phantom `tid=62` frames 0–3 (`len=0, wid=0`, `spd=39.0 m/s`) carried `byte[1]=0x24 (36 = HIGH)` and was falsely classified `TRUCK_OR_BUS`.
2. **`LOW`/`LOW_STABLE`/`UNKNOWN` Threat Downgrades Ignored (`RadarV2PacketDecoder.kt:164-171`)**:
   - `classifyThreatLevel()` derives `ThreatLevel` purely from `rangeMeters` and `approachSpeedMps`, ignoring `byte[1]`: `36=HIGH`, `26=NORMAL_STABLE`, `23=NORMAL` (active corridor threats) vs. `16=LOW`, `13=LOW_STABLE`, `4=UNKNOWN` (low-threat / off-corridor).
   - Phantom `tid=62` downgraded to `byte[1]=16 (LOW)` on frames 4–18 (`rng=59.4 -> -2.6 m`, `spd=37.0 m/s`, snapping to masked `lat=0.0 m` at `rng=12.2..-2.6 m`), yet flashed red (`FAST_APPROACHING`); diverging turn exits `tid=209` (`lat=7.0..43.4 m`, `16.5 m/s`), `tid=216` (`lat=16.7..37.7 m`), and `tid=167` (`lat=7.1..27.4 m`) likewise remained active threats after downgrading to `16 (LOW)`.
3. **Wide-Lateral High-Speed Birth & Snap-to-Zero Phantoms Persisting in `byte[1]=0x24` (`2026-12-17` `tid=62` & `2026-12-19` `tid=96, tid=251`)**:
   - All three field phantoms originate far off-axis (`|lat| > 15 m`: `tid=62` `-23.6..-21.9 m @ 39 m/s`; `tid=96` `-25.1..-23.8 m @ 40.5 m/s`; `tid=251` `-28.6..-27.8 m @ 29.0 m/s`) with `len=0, wid=0` and `byte[1]=0x24`.
   - Crucially, `tid=96` (parked, 19 frames) and `tid=251` (active, 13 frames) **remained `byte[1]=0x24`** after snapping abruptly from `|lat| = 23.8..27.8 m` directly to masked `0x00` (`lat = 0.0 m`)—with `tid=251` also populating `4.0 x 1.75 m` (`025CFB2400A00E1007C680`), polluting `ExtremumValues` with `MAX RADAR_APPROACH_SPEED_mps = 29.0 m/s`. A purely stateless per-frame decoder check cannot suppress post-snap frames.
4. **Live Overlay Exposure of `ThreatLevel.NONE` Targets & Simulator Mis-Encoding**:
   - `RadarOverlaySessionState.kt:108` and `RadarStatusBadgePill.kt:170` treat `targets.isNotEmpty()` as `hasActiveThreats`, and `BTLERadarDevice.processTargets()` publishes all decoded targets (including `ThreatLevel.NONE` phantoms/`LOW` clutter) into `RadarStateRepository`.
   - `tools/ble_radar_simulator.py:370-375` (`RadarPayloadBuilder.build_v2_payload`, also used by `tools/replay_workout.py:1223`) encodes `size_category` (`TRUCK_OR_BUS -> 36`, `CAR -> 23`, `UNKNOWN_OR_LIGHT -> 16`) into `byte[1]` instead of authentic Garmin threat-class values (`36/26/23/16/13/4`).

---

## 2. Independent Peer Review & Verification (4-Augen-Prinzip — Rules 69 & 70)
Verified against live `sprint/2026-12-19_02_Spät` code, existing tests, and Python replay of all `5,366` rows of `2026-12-17_060455.radar_raw.csv.gz` + `2026-12-19_085437` packets:
1. **Two-Layer Suppression Required**: Stateless `RadarV2PacketDecoder` (`RadarV2ThreatClass` + dimension-based `VehicleSizeCategory` + unconfirmed wide-lateral high-speed guard `len == 0 && wid == 0 && |lat| > 15 m && spd >= 15 m/s`) eliminates `tid=62` completely, while a pure-JVM leaf-locked stateful `RadarV2PhantomTrackFilter` (inside `RadarV2PacketDecoder.kt`, `<= 330/480` LoC) tracks per-`targetId` origin & lateral continuity so tracks born as unconfirmed wide-lateral high-speed phantoms or snapping from `|lastLat| >= 10 m` to `lat == 0.0 m` without prior in-corridor lock (`0.05 <= |lat| <= 8.0 m`) stay suppressed across all subsequent `0x24` / `lat=0.0` frames (`tid=96`, `tid=251`).
2. **Real-Vehicle & Existing-Test Parity Verified**:
   - `2026-12-17_060455` replay: `tid=62` yields `0` live frames, `0` aggregator active frames, never `TRUCK_OR_BUS`; real overtaking car `tid=169` (`16 -> 26` promotion) preserves `69` approaching + `12` post-pass tail frames (`vc=1`, `passingDistance=3.6 m`); `tid=209`/`tid=216`/`tid=167` retain all `198`/`295`/`53` in-corridor frames while dropping diverging `16 (LOW)` exits; `tid=233` (`2.0 x 1.0 m`) decodes `UNKNOWN_OR_LIGHT`; `tid=85`/`tid=109` untouched.
   - `2026-12-16_060629` real passes (`tid=250`, `tid=251`, `tid=10`): `tid=250` promotes `16 -> 26` cleanly (`vc=3`, `[3.4, 3.1, 2.1]`). Post-pass `range <= 0 m` `ThreatLevel.NONE` tails of previously active in-corridor tracks (`|lat| <= 8.0 m`) remain preserved for `RadarPassOutExitSession` and `RadarWindowAggregator` (`ATT-10648`/`ATT-10628`).
   - `BTLERadarDeviceTest` bus capture `tid=181` (`byte[1]=36`, `15.0 x 2.25 m`, `lat=5.9 m`, `spd=1.5 m/s`) remains `TRUCK_OR_BUS` + `APPROACHING` (`FAST_APPROACHING` stays gated on `spd >= 15.0 m/s`).
   - `RadarTarget` data-class constructor stays unchanged (`0` MockK `$default` arity churn, `0` `.radar_raw.csv.gz` schema changes). `RadarRawTelemetryRecorder.recordBleV2Frame()` remains pre-filter/verbatim (`REQ-EXP-056`).

### Requirement Archaeology & Chesterton's Fence Audit
1. **Original Requirement ID & Target**: `REQ-CON-030.3.3` (`docs/requirements/req_tracking_cockpit_part2.md`) and `REQ-SIM-002` (`docs/requirements/req_process_stability_part2.md`), targeting `RadarV2PacketDecoder.kt`, `BTLERadarDevice.java`, and `tools/ble_radar_simulator.py`.
2. **Historical Origin & Commit Trace**: `REQ-CON-030.3.3` introduced in `ATT-5095` (`2f93ceeb`), refined in `ATT-9522` (`307d0c55`), `ATT-10551`, `ATT-10648`, `ATT-10629`, `ATT-10628`; `REQ-SIM-002` introduced in `ATT-6676`, refined in `ATT-7541`, `ATT-7737`, `ATT-10427` (`0418457d`).
3. **Root Reason for Existing Formulation**: Early BLE V2 reverse-engineering (`ATT-5095`) observed `byte[1]=36` on a bus capture (`tid=181`) and `23`/`26` on cars, mistaking Garmin's threat-class enum (`36/26/23/16/13/4`) for vehicle size before multi-ride RearVue 820 captures (`3,343` frames) exposed `tid=62`, `tid=96`, and `tid=251`.
4. **Preservation of Core Invariants**: Preserves 2-byte idle heartbeats, non-destructive 5/6-byte status frames, atomic `0x00`+`0x02` reassembly (`ATT-10628`), `rawSpeedY == 0x80` sentinel, post-pass `range <= 0 m` tail closing-speed preservation (`ATT-10648`), pause/turn-guard pass gating (`ATT-10629`), verbatim `RadarRawTelemetryRecorder` logging, V1/ANT+ parity, `0` SQLite migrations, `0` string changes, and simulator Python stdlib compliance.

---

## 3. User Scope Grounding (`ATT-1250`) & Complexity Audit (`REQ-PRO-029`)
- **In Scope (`3 SP`, `tier-a`, cohesive — no split)**: `RadarV2ThreatClass` enum, dimension-based `VehicleSizeCategory`, stateless + stateful (`RadarV2PhantomTrackFilter`) phantom/low-threat suppression in `RadarV2PacketDecoder.kt` & `BTLERadarDevice.java`, authentic `byte[1]` encoding + phantom preset in `tools/ble_radar_simulator.py` (with `tools/replay_workout.py` verification), living docs (`REQ-CON-030`, `TST-CON-030`, `REQ-SIM-002`, `TST-SIM-002`, `TST-SIM-003`, `my_btle_device.md`), and real-capture replay unit tests.
- **Out of Scope**: `RadarWindowAggregator` pass thresholds, `RadarLateralStabilizer` Kalman tuning, `RadarEdgeOverlay` Compose UI layout, `RadarTarget` schema changes, SQLite/strings changes.

---

## Change-Request Impact Analysis (`SUP.10` / `REQ-PRO-064`)
- **Affected Requirements**: Refines `REQ-CON-030.3.3` & adds `REQ-CON-030.3.5` (`[Planned]`, `req_tracking_cockpit_part2.md`), refines `TST-CON-030.3` & `TST-CON-030.6` in-place (`tst_tracking_cockpit_part2.md`, `<= 4,000` lines), adds `REQ-SIM-002.5` (`req_process_stability_part2.md`), updates `TST-SIM-002` & `TST-SIM-003` (`tst_process_stability_part2.md`). **`SYS.2`/`SYS.3` Impact (`REQ-PRO-131.4`)**: None (`SYSREQ-TRK-002` preserved; zero new GATT UUIDs, hardware profiles, or permissions).
- **Affected Architecture Elements**: `RadarV2PacketDecoder.kt` (`178 -> <= 330 / 480` LoC), `BTLERadarDevice.java` (`1,473 -> <= 1,490 / 1,500` LoC), `tools/ble_radar_simulator.py`; SWE.3 `docs/architecture/detailed_design/my_btle_device.md` (`REQ-PRO-114`).
- **Verification Impact & Test Surface**: `RadarV2PacketDecoderTest.kt`, `BTLERadarDeviceTest.kt`, `RadarRawTelemetryRecorderTest.kt`, `RadarWindowAggregatorTest.kt`, `RadarV2ScanReassemblerTest.kt`, `tools/test_ble_radar_simulator.py`, `tools/test_replay_workout.py`, `ArchitectureConformanceContractTest.kt`, `DetailedDesignParityContractTest.kt`.
- **Risk Assessment & Invariants**: **HIGH (`tier-a`, `severity-major`)** — governs live threat alerting, false-negative safety on fast overtaking vehicles, and BLE V2 wire decoding. Mitigated by real-capture replays (`2026-12-17_060455`, `2026-12-16_060629`, `2026-12-19_085437`), smooth in-corridor recovery path, zero delay on in-corridor fast vehicles, and strict `Rule 4.1` Code Lock until Gate 3 PASS.
