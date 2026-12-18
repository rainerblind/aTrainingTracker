# Stage 1 Analysis: ATT-10629 — RearVue 820 Negative-Range Tails, Multi-Fragment Drop & Auto-Pause Vehicle-Count Gating

**Ticket**: [ATT-10629](https://atrainingtracker.atlassian.net/browse/ATT-10629) (`3 SP`, `Bug`, `tier-a`, `severity-major`) | **Epic**: `ATT-1286` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-17_02_Spät` | **Branch**: `feature/ATT-10629` | **Author**: Lane 2 Author (`--as agent1`) | **Date**: 2026-12-17

---

## 1. Forensic Problem Domain & Root Cause Analysis
Empirically replayed all `4,952` unique frames (`581.9 s`, `3,736` idle2 / `309` status / `907` target frames across all `15` target IDs: `250, 251, 10, 62, 72, 142, 227, 104, 150, 90, 92, 102, 135, 140, 146`) from authentic Pixel 10 RearVue 820 BLE V2 capture `2026-12-16_060629.radar_raw.csv.gz` (*Zum Bäcker #40*, bakery auto-pause `06:09:50–06:13:03`) against `sprint/2026-12-17_02_Spät` (`352db3ca`, which already includes `ATT-10648` `c97e062b`):
1. **Predecessor Audit (`ATT-10648` `c97e062b` — Post-Pass `<= 0 m` `ThreatLevel.NONE` Tail Fix)**:
   - `ATT-10648` already preserves `lastConfirmedSpeedMps` in `RadarWindowAggregator.updateTrackedNonApproachingTargetLocked()` when `target.rangeMeters.isFinite() && target.rangeMeters <= 0.0f`, restoring `tid=251` (`lat=3.1 m`) and `tid=10` (`lat=2.1 m`) while keeping positive-range receding/following `tid=102` (`17.0 -> 12.2 -> 28.4 m`, `spd=0.0 m/s`) rejected.
2. **Remaining Defect 1 — Auto-Pause / Pause Vehicle Counting (`RadarWindowAggregator.kt`, `BTLERadarDevice.java`, `ANTBikeRadarDevice.kt`, `DeviceManager.java`)**:
   - Neither `RadarWindowAggregator` nor the BLE/ANT+ radar drivers track `TrackingMode.PAUSED` / `TrainingApplication.isAutoPaused()`.
   - During the bakery auto-pause (`06:09:50–06:13:03`), `tid=150` (`06:12:47..06:12:50`, `6.5 -> -0.2 m`, `spd=3.5 m/s`, `lat=3.8..4.7 m`) passes the parked bike and falsely increments `cumulativeVehicleCount` (`+1`) and latches `RADAR_PASSING_DISTANCE_m = 3.8 m`.
3. **Remaining Defect 2 — `RadarV2PacketDecoder` Drops 20-Byte `0x00` Multi-Target Continuation Fragments (`RadarV2PacketDecoder.kt:74`)**:
   - During 3-target overlap (`seq=993..1037`, `tid=250 + 251 + 10`), RearVue 820 splits each scan across a 20-byte continuation fragment (`payload[0] == 0x00`, targets `250, 251`) plus an 11-byte final fragment (`payload[0] == 0x02`, target `10`, matching `payload[1]` sequence byte).
   - `RadarV2PacketDecoder.kt:74` enforces `(payload[0] & 0x0F) == 0x02`, rejecting all `22` `0x00` frames and terminating `tid=250` at `11.2 m` (`seq=992`) so `tid=250` is **still dropped** (`vc=2` instead of `3`) on raw wire replay! Accepting `(lowNibble == 0x00 && payload.size >= 20)` restores `tid=250` (`lat=3.4 m`) while continuing to reject invalid 11-byte `0x00 0x00` packets.
4. **Remaining Defect 3 — Turn-Guard Off-by-One Boundary at `3.5 m` (`RadarWindowAggregator.kt:375`)**:
   - `tid=90` (`06:14:02..06:14:05`, `20.6 -> 3.5 m`, `lat=-0.3 -> -26.8 m`, `spd=9.0 m/s`) exits during the rider turn leaving the bakery at **exact `lastRangeMeters == 3.5f`** (`35 * 0.1f`) and `26.8 m` off-corridor. Strict `>` (`3.5f > 3.5f == false`) bypasses `isSuppressedByRiderTurn()`, falsely counting `tid=90` (`vc=4`). Inclusive `>= TURN_GUARD_LATERAL_EDGE_RANGE_METERS` (`>= 3.5f`) suppresses `tid=90` while preserving all genuine close passes (`< 3.5 m` or `|lat| <= 3.5 m`).

---

## 2. Independent Peer Review & Verification (4-Augen-Prinzip — Rules 69 & 70)
Cross-checked `RadarWindowAggregator.kt` (`423 / 480` LoC), `RadarV2PacketDecoder.kt` (`143 / 480` LoC), `BTLERadarDevice.java` (`1,438 / 1,500` LoC), `ANTBikeRadarDevice.kt` (`720 / 1,500` LoC), `MyRemoteDevice.java` (`204 / 1,500` LoC), `DeviceManager.java` (`1,700 / 1,708` LoC), `BANALService.java` (`1,462 / 1,500` LoC), `TrainingApplication.java`, and `docs/tests/tst_tracking_cockpit_part2.md` (`3,994 / 4,000` LoC — only `6` lines headroom):
1. **Pause Definition (`PAUSED || isAutoPaused` vs. `READY`)**: `TrainingApplication.isPaused()` returns `true` in `TrackingMode.READY` (pre-workout), which would break `REQ-CON-028.5.5` (pre-workout connected radar counts then resets to `0` on `RESET_ACCUMULATORS_INTENT`, asserted by `BTLERadarDeviceTest:478` & `ANTBikeRadarDeviceTest:607,648`). Gating strictly on `TrainingApplication.getTrackingMode() == TrackingMode.PAUSED || TrainingApplication.isAutoPaused()` matches AC-3 without regressing pre-workout live testing or existing tests.
2. **Pause/Resume Edge Cases & Belt-and-Suspenders Propagation**:
   - **Push**: Reuse `DeviceManager.mTrackingStateChangedReceiver` (already Main-Looper, outside locks, iterating lock-free `ConcurrentHashMap` `mMyRemoteDevices`) -> `MyRemoteDevice.onTrackingModeChanged(mode, isAutoPaused)` overridden in `BTLERadarDevice` & `ANTBikeRadarDevice` (zero new `BroadcastReceiver`s).
   - **Pull**: Sync `windowAggregator.setPaused(pauseStateProvider())` right before `onTargetsUpdated()` (eliminating broadcast delivery latency using lock-free volatile `cTrackingMode` / `AtomicBoolean mIsAutoPaused`).
   - **Resume Purge**: Clearing `activeTargetInfo` on `true -> false` transition guarantees a track that passed during pause (`tid=150`) can NEVER leak into post-resume counts if resume occurs within `1,200 ms`, while a distant car still approaching after resume re-tracks cleanly 125 ms later; live `RadarStateRepository` overlay & threat alerts stay 100% functional while paused.
3. **Full Empirical Replay Proof**: Replaying all `4,952` raw frames of `2026-12-16_060629.radar_raw.csv.gz` with all 3 fixes yields **`vc == 3`** (`tid=250`, `tid=251`, `tid=10`), **`lvc == 0`**, clearances **`[3.4 m, 3.1 m, 2.1 m]`**, and **`126` live approaching frames preserved during auto-pause**.

---

### Requirement Archaeology & Chesterton's Fence Audit
1. **Original Requirement ID & Target**: `REQ-CON-028` (`.5`), `REQ-CON-030` (`.3.3`, `.4.1`, `.4.2`, `.4.4`, adding `.4.6`) in `docs/requirements/req_tracking_cockpit_part2.md`, targeting `RadarWindowAggregator.kt`, `RadarV2PacketDecoder.kt`, `BTLERadarDevice.java`, `ANTBikeRadarDevice.kt`, `MyRemoteDevice.java`, and `DeviceManager.java`.
2. **Historical Origin & Commit Trace**: `2f93ceeb` (`ATT-5095`), `8c3f535c` (`ATT-6700`), `8995baed` (`ATT-10551` — strict `0x02` header check & `> 3.5 m` turn-guard wide-edge threshold), `c97e062b` (`ATT-10648` — post-pass `<= 0 m` `NONE` speed preservation).
3. **Root Reason for Existing Formulation**: `ATT-10551` validated `(payload[0] & 0x0F) == 0x02` on 1–2 target captures before observing 3-target 20-byte `0x00` continuation fragments, used `> 3.5 m` in the turn guard before `tid=90` exited at exact `3.5 m / -26.8 m`, and never gated pass counters on workout pause/auto-pause.
4. **Preservation of Core Invariants**: Preserves `ATT-10648` post-pass `<= 0 m` `NONE` preservation, positive-range `NONE` deceleration rejection (`tid=102`), invalid 11-byte `0x00 0x00` rejection, live `RadarStateRepository` overlay/alerts while paused, `READY` pre-workout counting + `RESET_ACCUMULATORS_INTENT` reset, `0` SQLite migrations, and `0` string changes.

---

## 4. User Scope Grounding (`ATT-1250`) & Complexity Audit (`REQ-PRO-029`)
- **In Scope (`3 SP`, `tier-a`, cohesive — no split)**: Auto-pause/pause gating across `RadarWindowAggregator`, `BTLERadarDevice`, `ANTBikeRadarDevice`, `MyRemoteDevice`, and `DeviceManager`; 20-byte `0x00` continuation fragment support in `RadarV2PacketDecoder`; `>= 3.5f` turn-guard boundary fix in `RadarWindowAggregator`; full 15-track `2026-12-16_060629` JVM regression test (embedded fixture, zero binaries in repo); living `REQ`/`TST`/SWE.3 sync.
- **Out of Scope**: Multi-fragment live overlay reassembly buffer, `byte[1]` corridor/threat-class decoding (`ATT-10651`), UI/string changes (`0` strings), SQLite schema migrations.

---

## Change-Request Impact Analysis (`SUP.10` / `REQ-PRO-064`)
- **Affected Requirements**: Refines `REQ-CON-028` (`.5.6` pause-gating invariant) and `REQ-CON-030` (`.3.3`, `.4.2`, new `.4.6` pause/auto-pause gating) in `docs/requirements/req_tracking_cockpit_part2.md`, plus in-place `TST-CON-030` (`.3`, `.4`) in `docs/tests/tst_tracking_cockpit_part2.md` (`<= 4,000` lines). **`SYS.2`/`SYS.3` Impact (`REQ-PRO-131.4`)**: None — zero new external sensors, GATT UUIDs, permissions, or `SYSREQ-*` changes (`SYSREQ-TRK-002` preserved).
- **Affected Architecture Elements**: `RadarWindowAggregator.kt` (`423 -> <= 450 / 480`), `RadarV2PacketDecoder.kt` (`143 -> <= 150 / 480`), `BTLERadarDevice.java` (`1,438 -> <= 1,455 / 1,500`), `ANTBikeRadarDevice.kt` (`720 -> <= 735 / 1,500`), `MyRemoteDevice.java` (`204 -> <= 215 / 1,500`), `DeviceManager.java` (`1,700 -> <= 1,705 / 1,708`); SWE.3 `my_btle_device.md` & `banal_service.md` sync in Stage 4 (`REQ-PRO-114`).
- **Verification Impact & Test Surface**: `RadarWindowAggregatorTest.kt`, `RadarV2PacketDecoderTest.kt`, `BTLERadarDeviceTest.kt`, `ANTBikeRadarDeviceTest.kt`, `DeviceManagerSearchQueueTest.kt`, `ArchitectureConformanceContractTest.kt`, `DetailedDesignParityContractTest.kt`.
- **Risk Assessment & Invariants**: **HIGH (`tier-a`)** — modifies live BLE V2 packet decoding, shared BLE/ANT+ pass-counting state machine, and `DeviceManager` `TrackingMode` dispatch. Mitigated by pure-JVM 15-track replay tests, lock-free `ConcurrentHashMap` dispatch preserving acyclic `RadarWindowAggregator.lock -> RadarPoseTrailBuffer.trailLock` DAG, and strict `Rule 4.1` Code Lock until Gate 3 PASS.
