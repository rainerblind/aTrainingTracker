# Stage 2 Requirement & Test Specification: ATT-10850 — Preserve RearVue 820 BLE V2 Close Pacing Tracks, Roundabout 0x10 Bridges & Post-Turn lat=0 Snap Guard

**Ticket**: [ATT-10850](https://atrainingtracker.atlassian.net/browse/ATT-10850) | **Parent Epic**: [ATT-1286](https://atrainingtracker.atlassian.net/browse/ATT-1286) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Refined IDs**: `REQ-CON-030` (`.3.3`, `.3.5`, new `.3.6`), `TST-CON-030.3` | **Localization Parity**: `N/A — 0 string changes`  
**Author**: AI Agent 1 (Lane 3 Author) | **Date**: 2026-12-22

---

## 1. Formal Requirement Refinement (`REQ-CON-030`)
- **Title**: Garmin Varia BLE V2 High-Resolution Radar Stream & Vehicle Classification (`ATT-5095`..`ATT-10850`) `[Planned]`
- **System Requirement(s)**: `SYSREQ-TRK-002` (no new `SYSREQ-*`, HAL sensors, RF profiles, or `SYS.3` external interfaces)
- **Priority**: High | **Type**: Functional | **Verification Method**: Unit
- **Living Shards**: `docs/requirements/req_tracking_cockpit_part2.md` (`v1.0.173`), `docs/tests/tst_tracking_cockpit_part2.md` (`v1.0.301`).

### Refined Normative Clauses (`REQ-PRO-161` `Q1`–`Q5` Compliant — Single `SHALL` per Clause)
* **`REQ-CON-030.3.3` (Wire Metadata Exposure & Stateless Fidelity)**: Extends V2 target decoding so `RadarV2PacketDecoder.decodeTarget()` SHALL retain optional decoded `wireThreatClass: RadarV2ThreatClass?` and signed `rawWireSpeedY: Int?` (`null` on `0x80`) on `RadarTarget` (`RadarState.kt`) while leaving stateless `ThreatLevel` (`rawSpeedY > 0` / `LOW` / `0x80` -> `ThreatLevel.NONE`) and 18-column `.radar_raw.csv.gz` output unchanged.
* **`REQ-CON-030.3.5` (Stateful Phantom Filter & Live Overlay Publication)**: Preserves existing wide-lateral/snap-to-zero phantom suppression, `lastNonZeroLatMeters` anti-teleport recovery, TTL/bidirectional range-jump resets, and post-pass `<= 0.0 m` tail retention while permitting live-display bridges defined in `REQ-CON-030.3.6`.
* **`REQ-CON-030.3.6` (Close Pacing Hysteresis, Active-Turn `0x10` Bridge & Post-Turn Masked-Zero Snap Guard)**: `RadarV2PhantomTrackFilter` (consuming `RadarPoseTrailBuffer.queryRecentTurnSnapshot(nowMs)` strictly as an acyclic leaf-lock dependency with zero 50-Hz allocations) SHALL:
  1. **Close Pacing Hysteresis**: Retain `ThreatLevel.APPROACHING` in `liveDisplayTargets` for established active in-corridor close tracks (`everActive && everInCorridor`, `!suppressed`, `0.0 < range <= 30.0 m`, active `wireThreatClass` in `{HIGH, NORMAL_STABLE, NORMAL}`) across mild receding blips (`rawWireSpeedY in 1..2`, `+0.5..+1.0 m/s`) for `<= 2,000 ms` while range grows `<= +3.0 m`, clearing immediately on `rawWireSpeedY >= 3`, `null`/`0x80`, distant `> 30.0 m`, or never-active targets.
  2. **Active-Turn `0x10` Bridge**: Bridge temporary `RadarV2ThreatClass.LOW` (`0x10`) non-receding (`rawWireSpeedY <= 0`) dips in `liveDisplayTargets` as `ThreatLevel.APPROACHING` strictly for mature close-lane tracks (`everActive && everInCorridor && everInCloseLane [|lat| <= 2.5 m]`, `activeFrameCount >= 16`, `0.0 < range <= 30.0 m`, `|lat| <= 10.0 m`) when an active rider turn (`|Δheading| >= 18° || |yawRate| >= 0.22 rad/s`) is present at dip entry, bounded to `<= 2,500 ms` total, `<= 1,000 ms` post-turn straight coast, and `<= +5.0 m` range growth; never bridge non-mature/never-active/distant/straight-road `0x10` clutter.
  3. **Post-Turn Masked-Zero Snap Guard**: Suppress distant (`range > 30.0 m`) targets snapping from off-axis `|lastNonZeroLatMeters| >= 5.0 m` to masked `|lat| < 0.05 m` during an active sharp rider turn (`|Δheading| >= 25° || |yawRate| >= 0.35 rad/s`) to `ThreatLevel.NONE` across both `liveDisplayTargets` and `aggregatorTargets` regardless of prior `everInCorridor` lock, recovering only on genuine post-turn non-zero in-corridor unmasks while leaving straight-road center-lane vehicles untouched.
  4. **Aggregator & Raw Isolation**: Emit unpromoted `ThreatLevel.NONE` in `aggregatorTargets` for mild-receding and `0x10`-bridged frames so `RadarWindowAggregator` 1-Hz metrics remain untouched.

### Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: `REQ-CON-030` (`.3.3`, `.3.5`, new `.3.6`) in `docs/requirements/req_tracking_cockpit_part2.md` and `TST-CON-030.3` in `docs/tests/tst_tracking_cockpit_part2.md`.
2. **Historical Origin & Commit Trace**: `2f93ceeb` (`ATT-5095`), `4cd2e345` (`ATT-10651`), `923bc30e` (`ATT-10704`).
3. **Root Reason for Existing Formulation**: `ATT-10651` / `ATT-10704` enforced stateless per-frame `rawSpeedY <= 0` and `isActiveCorridorThreat` gates and `!everInCorridor && |lat| >= 10 m && spd >= 15 m/s` snap-phantom rules prior to `2026-12-22_074337` evidence on RearVue 820 pacing quantization blips, roundabout `0x10` downgrades, and post-90°-turn masked `0.0 m` snaps on previously in-corridor cars.
4. **Preservation of Core Invariants**: Retains verbatim `.radar_raw.csv.gz` recording, unchanged stateless `RadarV2PacketDecoder` `ThreatLevel`, untouched `RadarWindowAggregator` 1-Hz pass/clearance/speed metrics (`tid=203` expires cleanly at `> 2,000 ms` / `rawSpeedY >= +3` with `0` passes), all `2026-12-17`/`2026-12-19` phantom/real guarantees, acyclic leaf-lock DAG, `0` 50-Hz allocs, V1/ANT+ parity, and `0` string/DB changes.

---

## 2. 9-Language Localization Parity Audit
`N/A — 0 string changes` (zero user-visible string additions or edits across all 9 canonical locales).

---

## 3. Acceptance Criteria (Given-When-Then) & Test Traceability Matrix (`TST-CON-030.3`)
| Test ID | Target Suite (`app/src/test/...`) | Given-When-Then Verification Scope (`@Tst("TST-CON-030.3")`) | Maps To |
| :--- | :--- | :--- | :--- |
| `TST-CON-030.3` | `RadarV2PacketDecoderTest.kt` | **AC-1 (Close Pacing Continuity & Bounds)**: **Given** verbatim `2026-12-22_074337` `tid=207` pacing frames (`07:47:00–07:47:07`, `16–21 m`, `cls=0x24`, `rawSpeedY ∈ {0,+1,+2}`), **When** decoded and filtered via `RadarV2PhantomTrackFilter`, **Then** raw decoder retains `NONE` on `rawSpeedY > 0` with `wireThreatClass`/`rawWireSpeedY`, `liveDisplayTargets` retains `tid=207` as `APPROACHING` with `0` drops, `aggregatorTargets` stays `NONE`, and strong (`rawSpeedY >= +3`), distant (`> 30 m`, `tid=92`), expired (`> 2,000 ms` / `> +3.0 m`, incl. `2026-12-18` `tid=203` at `+2,443 ms`/`+3,424 ms`), and never-active receding targets classify as `NONE`. | `REQ-CON-030.3.3`, `.3.6` |
| `TST-CON-030.3` | `RadarV2PacketDecoderTest.kt` | **AC-2 (Roundabout `0x10` Bridge vs. Clutter)**: **Given** verbatim `2026-12-22_074337` `tid=207` roundabout dip (`07:46:38.6–07:46:40.5`, `16` `0x10` frames, `17–20 m`, `lat=-6.7..-8.1 m`) with active turn (`dH >= 18°` / `|yaw| >= 0.22 rad/s`) plus clutter `tid=78`/`80`/`205`, **When** filtered, **Then** `tid=207` bridges `16/16` frames in `liveDisplayTargets` (`APPROACHING`, `0` clear-road gaps, `aggregatorTargets` `NONE`), straight-road or expired (`> 2.5 s` / `> 1.0 s` post-turn coast / `> +5 m` / `|lat| > 10 m`) `0x10` tracks drop cleanly, and `tid=78`/`80`/`205` emit `0` bridged `0x10` frames. | `REQ-CON-030.3.5`, `.3.6` |
| `TST-CON-030.3` | `RadarV2PacketDecoderTest.kt` | **AC-3 (Post-Turn Masked `lat = 0.0` Snap Guard)**: **Given** verbatim `tid=113` (`07:47:05–07:47:09`, prior `everInCorridor=true`, `-7.2 → 0.0 m` at `81→71 m`, `7.5 m/s`, sharp turn `61.5° / 0.464 rad/s`) and `tid=213` (`+26.3 → 0.0 m` at `43 m`, `6.0 m/s`, `47.4° / 0.354 rad/s`), **When** filtered, **Then** all post-snap masked `0.0 m` frames emit `0` live overlay frames (`ThreatLevel.NONE` in live & aggregator), while straight-road center-lane vehicles (`lat=0.0` without sharp turn / off-axis origin) and genuine post-turn non-zero recoveries remain unaffected. | `REQ-CON-030.3.5`, `.3.6` |
| `TST-CON-030.3` | `RadarV2PacketDecoderTest.kt`, `BTLERadarDeviceTest.kt`, `RadarWindowAggregatorTest.kt`, `RadarRawTelemetryRecorderTest.kt`, Contract Suites | **AC-4 (Leg 4 `tid=160`, Live Pose Store & Existing Invariants)**: **Given** verbatim `2026-12-22_074337` Leg 4 `tid=160` (`128` frames, authentic overtake), `2026-12-17` (`tid=62`/`169`/`209`/`216`/`233`), `2026-12-19` (`tid=96`/`251`), and `BTLERadarDevice` live V2 ingestion with `RadarPoseTrailStore`, **Then** `tid=160` counts strictly once (`vc == 1`), `.radar_raw.csv.gz` logs verbatim pre-filter targets, `BTLERadarDevice` queries live `RadarPoseTrailStore`, and all existing phantom, reassembly, aggregator, LoC, and SWE.3 contract tests pass (`:app:detekt` `0`). | `REQ-CON-030.3.3`–`.3.6` |
