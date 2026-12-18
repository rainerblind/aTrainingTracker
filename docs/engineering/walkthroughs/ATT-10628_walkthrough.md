# Stage 5 Verification & Walkthrough: ATT-10628 — RearVue 820 BLE V2 Multi-Target `0x00` + `0x02` Atomic Scan Reassembly

**Ticket**: [ATT-10628](https://atrainingtracker.atlassian.net/browse/ATT-10628) (`3 SP`, `Bug`, `tier-a`, `severity-critical`) | **Epic**: `ATT-1286` | **Target Release**: `V5.0.0`  
**Branch**: `feature/ATT-10628` | **Gate 3 Subtask**: `ATT-10696` (`Erledigt`) | **Author**: Lane 1 Author (`--as agent1`) | **Date**: 2026-12-18

---

## 1. Summary of Implemented Changes
1. **Fragment Metadata in `RadarV2PacketDecoder.kt` (`178 / 480` LoC, `REQ-CON-030.3.3`)**:
   - Added immutable `RadarV2DecodedFrame(sequenceByte, isContinuation, targets)` (`isFinal = !isContinuation`) and `@JvmStatic fun decodeV2Packet(payload: ByteArray?)`, exposing `payload[1] & 0xFF` and continuation/final classification while delegating `parseV2ThreatPacket()` to `decodeV2Packet()?.targets` (preserving rejection of invalid 11-byte `0x00 0x00`, status-bit `0x04`, and 5/6-byte device-status frames).
2. **Pure-Kotlin Leaf-Locked `RadarV2ScanReassembler.kt` (`143 / 480` LoC, `REQ-CON-030.3.4`)**:
   - Buffers decoded 20+ byte `0x00` continuation fragments keyed by `sequenceByte` (up to `MAX_PENDING_FRAGMENTS = 4` / 8-target RearVue hardware cap, deduplicating `targetId` in closest-first order) and emits one atomic merged `List<RadarTarget>` upon arrival of the matching non-empty `0x02` final fragment (handling the `+33 ms` real BLE interval gap observed at `seq=1024 -> 1025`).
   - Fail-safe flushes buffered close-range threats without silent drops on sequence-byte change, 2-byte idle heartbeat (`02 xx`, even on `0x00` sequence collision — never merge-swallowing), backward clock jump, or bounded `REASSEMBLY_TIMEOUT_MS = 80L` (`<= 100 ms`) expiry via stale-timer-safe `flushIfExpired(nowMs)`.
3. **`BTLERadarDevice.java` Atomic Pipeline & Lifecycle Wiring (`1,475 / 1,500` LoC, `REQ-CON-030.3.4`)**:
   - Marked `mIsV2Stream` `volatile` (Gate 3 note #1) and replaced `ATT-10629`'s temporary `processV2ContinuationTargetsForAggregator()` overlay isolation with `mV2ScanReassembler` + `mHandler`-guarded `mV2ReassemblyTimeoutRunnable` (Gate 3 note #2).
   - Emits one atomic merged multi-target scan to `RadarLateralStabilizer`, `RadarStateRepository`, and `RadarWindowAggregator` (eliminating the `2.69 s` live overlay/audio blind spot on `tid=250`/`tid=251`, restoring `RADAR_THREAT_COUNT == 3`, and eliminating `22` spurious absence churn cycles per track) while preserving verbatim `RadarRawTelemetryRecorder.recordBleV2Frame()` logging for both `0x00` and `0x02`, non-destructive 5/6-byte status-frame isolation, non-reset of the 3.5 s hardware watchdog on timeout flush, `ATT-10629` negative-range/pause invariants, and `cancelV2ReassemblyState()` across all 5 lifecycle resets (`configureServices`, `fallbackToV1`, `mWatchdogRunnable`, `onAccumulatorsReset`, `resetConnectionState`).
4. **Living Docs & SWE.2/SWE.3 Sync**: Promoted `REQ-CON-030` (`v1.0.153`) & `TST-CON-030` (`v1.0.282`, `3,998 / 4,000` lines) to `[Verified]`, synced `docs/requirements.md` & `docs/tests.md`, registered `RadarV2ScanReassembler` in `docs/architecture.md` (`v1.0.114`, `Rule 8.8`), and synced `docs/architecture/detailed_design/my_btle_device.md` (`v1.0.43`, `REQ-PRO-114`). `0` SQLite migrations; `0` UI/string changes; `0` binary fixtures.

---

## 2. Verification Evidence (`130/130` Tier-1 Targeted & Contract PASS + `:app:detekt` `0` Issues)
| Verification Suite | Result | Verified Scope & `@Tst` Coverage |
| :--- | :---: | :--- |
| `RadarV2PacketDecoderTest` | **6/6 PASS** | `TST-CON-030.3`: `decodeV2Packet()` `sequenceByte`, `isContinuation`/`isFinal`, 2-byte idle `02 00`/`02 90`, status & 11-byte `0x00` rejection |
| `RadarV2ScanReassemblerTest` | **3/3 PASS** | `TST-CON-030.3`: 3-target & 5-target merging, `+33 ms` gap, `MAX_PENDING_FRAGMENTS = 4`, sequence-change / `02 00` idle collision / `80 ms` timeout / stale-timer / backward-clock / `reset()`, and full 46-frame verbatim `2026-12-16_060629` `seq=993..1038` replay (`22/22` atomic `[250, 251, 10]` scans, `RADAR_THREAT_COUNT == 3`, `0` dropped `0x00`, `0` spurious absences) |
| `BTLERadarDeviceTest` | **82/82 PASS** | `TST-CON-030.3` & `TST-CON-028.3`: atomic 3-target overlay/stabilizer/aggregator publish, 6-byte status-frame preservation, verbatim `RadarRawTelemetryRecorder` CSV logging for `00B4` & `02B4`, `80 ms` timeout flush without watchdog reset, 5 lifecycle resets, end-to-end 46-frame `seq=993..1038` replay (`vc == 1`, `3.4 m` clearance), and `ATT-10629` pause-gating parity |
| `RadarWindowAggregatorTest`, `RadarLateralStabilizerTest` | **17/17 PASS** | `14 + 3`: Full 15-track `2026-12-16_060629` regression (`vc==3`, `lvc==0`, `[3.4, 3.1, 2.1]`), negative-range tail & lateral stabilization regression |
| `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`, `InterfaceSignatureDriftContractTest` | **22/22 PASS** | `16 + 3 + 3`: Monolith LoC ceilings (`BTLERadarDevice 1,475/1,500`), SWE.2/SWE.3 symbol/LoC parity, and public interface stability |
| `:app:detekt` | **PASS (0 issues)** | Zero style, line-length, complexity, or return-count findings across modified Kotlin files |
| `verify_requirement_governance.py` | **PASS (exit 0)** | Full-repo `REQ-PRO-161` Q1–Q5, Chesterton's Fence, attributes, links, doc headers, shard ceiling (`tst_tracking_cockpit_part2.md`: `3,998/4,000`) |
| `tools/auto_gate.py --ticket ATT-10628 --tier tier-a --base-ref sprint/2026-12-17_03_Nacht --write-bundle --advance-jira` | **PASS** | SHA-256 evidence bundle in `docs/engineering/test_evidence/tickets/ATT-10628/manifest.json` |

## 3. On-Device / Emulator Check & Branch State
- Pure BLE radar decoder/driver ticket (`0` UI/Compose/Activity/Fragment/Manifest/resource changes); `Rule 8.5` screenshots `N/A`.
- All changes + SHA-256 evidence bundle committed cleanly on intact `feature/ATT-10628` (NOT merged onto `sprint/2026-12-17_03_Nacht`); `ATT-10628` advanced to `Final Review (Agent)` for Stage 6 Cold Review.
