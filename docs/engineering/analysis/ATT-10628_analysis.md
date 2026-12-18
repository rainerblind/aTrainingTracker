# Stage 1 Analysis: ATT-10628 — RearVue 820 BLE V2 Multi-Target `0x00` + `0x02` Atomic Scan Reassembly

**Ticket**: [ATT-10628](https://atrainingtracker.atlassian.net/browse/ATT-10628) (`3 SP`, `Bug`, `tier-a`, `severity-critical`) | **Epic**: `ATT-1286` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-17_03_Nacht` (`69ddf2ee`) | **Branch**: `feature/ATT-10628` | **Author**: Lane 1 Author (`--as agent1`) | **Date**: 2026-12-18

---

## 1. Forensic Problem Domain & Root Cause Analysis
Forensic replay of all `4,952` unique BLE V2 frames from Pixel 10 RearVue 820 ride `2026-12-16_060629.radar_raw.csv.gz` (*Zum Bäcker #40*) against `sprint/2026-12-17_03_Nacht` (`69ddf2ee`, which already includes `ATT-10629` @ `0160961c`) shows:
1. **Wire Protocol Reality (`seq=993..1038`, `22/22` `0x00` Continuation Pairs, `2.69 s`)**:
   - Whenever 3+ vehicles are tracked simultaneously (`tid=250`, `tid=251`, `tid=10`), RearVue 820 (`6a4e3204`) splits each scan across a 20-byte continuation fragment (`payload[0] == 0x00`, targets `[250, 251]`) and an 11-byte final fragment (`payload[0] == 0x02`, target `[10]`) sharing identical `payload[1]` sequence byte (`0xB4..0x0C`).
   - Inter-fragment arrival delta is `0–3 ms` on `21/22` pairs and **`33 ms` on `seq=1024 -> 1025` (`b1=0xA8`)** (1 BLE connection interval); two 6-byte status frames (`seq=1015` `06580500001D`, `seq=1032` `06D80500001C`) occur adjacent to pairs.
2. **Defect 1 — Live Overlay & Audio Blind Spot (`BTLERadarDevice.java:704-712, 738-751`)**:
   - `ATT-10629` (`0160961c`) added `RadarV2PacketDecoder.isV2ContinuationFrame()` to decode 20-byte `0x00` frames, but temporarily isolated them in `processV2ContinuationTargetsForAggregator()` (bypassing `RadarLateralStabilizer` and `RadarStateRepository`) to avoid torn-scan flicker prior to `ATT-10628`.
   - Consequently, for **`2.69 s` (`seq=993..1038`) right as `tid=250` overtakes from `10.8 m` to `-2.8 m` and `tid=251` closes from `44.7 m` to `37.1 m`**, `RadarStateRepository` receives ONLY `[10]` (`130.1 -> 115.5 m`): both closest vehicles vanish from `RadarEdgeOverlay` and `RadarAlertManager` (`primaryTarget`, `evaluateSmartUrbanMuteLocked` `targets.size >= 3`, `laneTrackStates`).
3. **Defect 2 — Unreassembled Split Scans in `RadarWindowAggregator` (`BTLERadarDevice.java:708-711`)**:
   - Feeding `0x00` (`[250, 251]`) and `0x02` (`[10]`) as two separate calls to `RadarWindowAggregator.onTargetsUpdated()` caps `frame.approachingCount` at `2` instead of `3` (`RADAR_THREAT_COUNT == 2` instead of `3`) and triggers `22` spurious `markAbsentTargetsLocked` churn cycles per track (`tid=10` marked absent on every `0x00`, `tid=250/251` marked absent on every `0x02`).
4. **Missing Fragment Metadata in `RadarV2PacketDecoder.kt`**:
   - `parseV2ThreatPacket()` returns only `List<RadarTarget>?` without exposing `sequenceByte` (`payload[1] & 0xFF`) or `isContinuation`/`isFinal`, preventing sequence-keyed atomic scan reassembly.

---

## 2. Independent Peer Review & Verification (4-Augen-Prinzip — Rules 69 & 70)
Cross-checked `RadarV2PacketDecoder.kt` (`155 / 480` LoC), `BTLERadarDevice.java` (`1,468 / 1,500` LoC — only `32` LoC headroom!), `RadarWindowAggregator.kt` (`446 / 480` LoC), `RadarLateralStabilizer.kt` (`244 / 1,500` LoC), `RadarRawTelemetryRecorder.kt` (`617` LoC), `RadarAlertManager.kt`, and `docs/tests/tst_tracking_cockpit_part2.md` (`3,996 / 4,000` LoC — only `4` lines headroom):
1. **Ticket Hypothesis Correction (`ATT-10629` Delta)**: `RadarV2PacketDecoder` no longer drops 20-byte `0x00` frames (already decoded by `ATT-10629`), but `BTLERadarDevice` still isolates `0x00` from the live overlay and feeds split half-scans to `RadarWindowAggregator`. Replacing `processV2ContinuationTargetsForAggregator()` with a pure-Kotlin `RadarV2ScanReassembler` solves BOTH defects while keeping `BTLERadarDevice.java <= 1,490 / 1,500` LoC.
2. **Subtle Edge Cases Verified**:
   - **BLE Interval Jitter vs. Timeout**: `seq=1024 -> 1025` had `+33 ms` split; `REASSEMBLY_TIMEOUT_MS = 80L` (`<= 100 ms` per AC-3) avoids premature split on 1–2 BLE intervals while bounding lost-`0x02` flush well below the `125 ms` scan cadence.
   - **Idle Heartbeat Sequence Collision (`02 00`)**: A 2-byte idle clear frame (`targets.isEmpty()`) can share `payload[1] == 0x00` with a dropped-final continuation frame; idle heartbeats MUST NEVER merge-swallow pending targets — flush buffered targets first, then emit `emptyList()`.
   - **5+ Target Multi-Continuation & Memory Cap**: Support chaining multiple `0x00` fragments with identical `payload[1]` (deduping `targetId` in arrival order, capped at `MAX_PENDING_FRAGMENTS = 4` / RearVue 8-target max) and preserving interleaved 5/6-byte status frames (`0x0004`) without disturbing pending fragments.
   - **Stale Timer & Watchdog Purity**: `flushIfExpired(nowMs)` checks elapsed `nowMs - pendingFirstArrivalMs >= REASSEMBLY_TIMEOUT_MS` (immune to stale timer callbacks racing with a newer scan) and emits buffered targets WITHOUT resetting the `3.5 s` hardware packet watchdog.
   - **Raw Telemetry Invariant (`REQ-EXP-056`)**: `RadarRawTelemetryRecorder.recordBleV2Frame(mAddress, payload, decoded.targets)` continues recording each wire frame (`0x00` and `0x02`) verbatim before reassembly.

### Requirement Archaeology & Chesterton's Fence Audit
1. **Original Requirement ID & Target**: `REQ-CON-030` (refining `.3.3`, adding `.3.4`) in `docs/requirements/req_tracking_cockpit_part2.md`, targeting `RadarV2PacketDecoder.kt`, new `RadarV2ScanReassembler.kt`, and `BTLERadarDevice.java`.
2. **Historical Origin & Commit Trace**: `2f93ceeb` (`ATT-5095`), `8995baed` (`ATT-10551`), `c97e062b` (`ATT-10648`), `0160961c` (`ATT-10629` — added 20-byte `0x00` decoding with temporary live-overlay isolation).
3. **Root Reason for Existing Formulation**: `ATT-10629` isolated `0x00` frames from `RadarStateRepository`/`RadarLateralStabilizer` strictly as a temporary anti-flicker guard pending `ATT-10628`'s sequence-keyed multi-fragment reassembly.
4. **Preservation of Core Invariants**: Preserves all `ATT-10629` & `ATT-10648` invariants (negative-range `<= 0 m` `NONE` tail pass-through, `>= 3.5 m` turn-guard, pause/auto-pause pass-counter gating, `vc==3`/`lvc==0`/`[3.4, 3.1, 2.1]`, invalid 11-byte `0x00` & status-bit `0x04` rejection, 5/6-byte non-destructive status frames, verbatim `RadarRawTelemetryRecorder` logging, `0` SQLite migrations, `0` string changes).

---

## 4. User Scope Grounding (`ATT-1250`) & Complexity Audit (`REQ-PRO-029`)
- **In Scope (`3 SP`, `tier-a`, cohesive — no split)**: Structured `RadarV2DecodedFrame` metadata in `RadarV2PacketDecoder.kt`, pure-Kotlin leaf-locked `RadarV2ScanReassembler.kt`, `BTLERadarDevice.java` wiring (replacing temporary isolation + bounded `80 ms` timeout flush + full lifecycle resets), `docs/architecture.md` & `my_btle_device.md` sync, and pure-JVM `seq=993..1038` replay + edge-case tests.
- **Out of Scope**: `RadarWindowAggregator` pass-qualification thresholds, `RadarLateralStabilizer` Kalman math, `byte[1]` corridor/threat-class decoding (`ATT-10651`), UI/string changes, SQLite schema changes.

---

## Change-Request Impact Analysis (`SUP.10` / `REQ-PRO-064`)
- **Affected Requirements**: Refines `REQ-CON-030.3.3` & adds `REQ-CON-030.3.4` (`[Planned]`, `REQ-PRO-161` compliant) in `docs/requirements/req_tracking_cockpit_part2.md`; refines `TST-CON-030.3` in-place in `docs/tests/tst_tracking_cockpit_part2.md` (`<= 4,000` lines). **`SYS.2`/`SYS.3` Impact (`REQ-PRO-131.4`)**: None (`SYSREQ-TRK-002` preserved; zero new hardware profiles, GATT UUIDs, or permissions).
- **Affected Architecture Elements**: `RadarV2PacketDecoder.kt` (`155 -> <= 185 / 480`), new `RadarV2ScanReassembler.kt` (`<= 160 / 480`), `BTLERadarDevice.java` (`1,468 -> <= 1,490 / 1,500`); SWE.2 `docs/architecture.md` §2 (`Rule 8.8`) & SWE.3 `docs/architecture/detailed_design/my_btle_device.md` (`REQ-PRO-114`).
- **Verification Impact & Test Surface**: `RadarV2PacketDecoderTest.kt`, new `RadarV2ScanReassemblerTest.kt`, `BTLERadarDeviceTest.kt`, `RadarWindowAggregatorTest.kt`, `RadarLateralStabilizerTest.kt`, `ArchitectureConformanceContractTest.kt`, `DetailedDesignParityContractTest.kt`.
- **Risk Assessment & Invariants**: **HIGH (`tier-a`, `severity-critical`)** — governs live multi-target threat visibility, alert accuracy, and BLE callback timer lifecycle. Mitigated by leaf-locked pure-JVM reassembler (`lock` never calling external code), monotonic `elapsedRealtime` timeout guard, verbatim `seq=993..1038` JVM replay, and strict `Rule 4.1` Code Lock until Gate 3 PASS.
