# Stage 1 Analysis: `ATT-9710` — Asymmetric Handling-Gated Carriage Transition Priors in `PhoneCarriageClassifier`

**Ticket**: `ATT-9710` (`2 SP`, `tier-a`, `severity-minor`, Bug) | **Target Release**: `V5.0.0` | **Epic**: `ATT-166`

## 1. Root Cause & Forensic Evidence
- **Symptom (`2026-11-22_081402.phone_raw.csv.gz`, `Zum Bäcker #60`, jeans front pocket throughout)**:
  `PhoneCarriageClassifier` falsely flips `BIKE_FRONT_POCKET -> BIKE_JERSEY_BACK` during two `~18 s` downhill coasting windows (`t = 174..190 s` and `t = 486..503 s`, totaling `6.0%` / `35 s`), creating phantom mid-ride carriage transitions (`14` transitions) and flushing `SmartphoneImuCadenceEstimator` buffers.
- **Root Cause (`PhoneCarriageClassifier.kt:505-537`)**:
  - `requiredDwellMs(from, to)` applies `6–10 s` dwell to intra-`RUN` swaps, but all intra-`BIKE` swaps fall into `else -> mountHysteresisMs` (`4.0 s`) with zero physical transition-plausibility prior.
  - When a front-pocket cyclist stops pedaling and coasts downhill for `> 4 s`, thigh oscillation ceases (`swingSdDeg` drops to `0.2–3.4°`, `rawGyro` drops to `0.21–1.27 rad/s`), landing squarely in `scoreBikeJerseyBack()`'s envelope (`swingSdDeg in 1.2..8.5°`, `yawResidualRms in 0.06..0.28`).
  - Meanwhile, `detectGlanceShift()` (`lines 1269-1352`) only detects viewing-angle tilts (`recInclinationDeg <= 60°` and `prevInclinationDeg - recInclinationDeg >= 10°`), intentionally rejecting stow/relocation bursts where inclination increases or rotates laterally (`REQ-FIL-039.2`).

## 2. Independent Peer Review (4-Augen-Prinzip) Blind Spots
- **Post-Handling Settled Dwell Prevents Dismount Coasting Flash**: If a cyclist coasts for `14 s` (`candidateMode = BIKE_JERSEY_BACK`, `candidateSinceMs = 174 s`) and then grabs the phone to dismount at `t = 188 s`, gating solely on `effectiveNowMs - candidateSinceMs >= 4 s` would flash a bogus `BIKE_JERSEY_BACK` right at dismount. Measuring settled dwell strictly AFTER the handling burst (`effectiveNowMs - max(candidateSinceMs, lastHandlingEventMs) >= requiredDwellMs`) eliminates this race.
- **Cross-Device Portability (Gyro-Free & RotVec-Free Phones)**: Standard phones require BOTH peak `rawGyroMag >= 5.5 rad/s` (within trailing `4_000 ms`) AND direction-agnostic non-cyclic gravity shift `>= 40°` (rejecting cyclic thigh flexion & vertical belt chatter). Gyro-free phones (`!hasSeenGyro`) fall back to non-cyclic settled gravity shift `>= 45°` (`recSdDeg <= 8.0°`); rotvec-free phones (`!hasSeenRotVec`) fall back to `peakGyro >= 5.5 rad/s` (`gyroSamples.size >= 6`).
- **Event-Ordering & Monotonic Guards (`REQ-FIL-042.3`)**: Trigger `detectHandlingShift` from both `ingestRotationVector` and high-gyro `ingestGyro` (`>= 5.5 rad/s`) so `ROTVEC`/`GYRO` arrival order never misses a relocation burst; reject negative or backward (`nowMs < lastHandlingEventMs`) timestamps and clear `lastHandlingEventMs`, `hasSeenGyro`, `hasSeenRotVec` in `reset()`.
- **DRY & `1,500`-LoC Monolith Ceiling**: `PhoneCarriageClassifier.kt` is `1,388/1,500` LoC (`112` LoC headroom). Sharing a single `GravityShiftWindow` / `computeGravityShiftWindow(nowMs)` helper between `detectGlanceShift()` and `detectHandlingShift()` avoids duplicating ~55 lines of gravity-vector math and keeps `PhoneCarriageClassifier.kt <= 1,465/1,500` LoC.
- **No Regression on Existing Tests**: `BIKE_JERSEY_BACK -> BIKE_FRONT_POCKET` (asymmetric startup upgrade), `STATIONARY <-> *`, `WALKING_TRANSITION <-> *`, cross-sport `BIKE_* <-> RUN_*` (`Sport=RUN` override), and glance `RUN_* -> RUN_HANDHELD` remain fast (`0–4 s`).

## 3. Requirement Archaeology & Chesterton's Fence Audit
1. **Original Requirement ID & Target**: Refines `REQ-FIL-028.1` (`ATT-8890`), `REQ-FIL-034.2` (`ATT-9062`), `REQ-FIL-035.3` (`ATT-9157`), `REQ-FIL-039.2`/`.3` (`ATT-9347`), `REQ-FIL-042.3` (`ATT-9600`), and `REQ-FIL-043` (`ATT-9469`) in `PhoneCarriageClassifier.kt`.
2. **Historical Origin & Commit Trace**: `fee3e805` (`ATT-8890`), `0210b827` (`ATT-9062`), `6d80345c` (`ATT-9157`), `828309ce` (`ATT-9347`), `bac12cda` (`ATT-9600`), `18c199e7` (`ATT-9469`), `d27e519e` (`ATT-9467`), `4f9d06c4` (`ATT-9694`).
3. **Root Reason for Existing Formulation**: Initial classifier assumed uniform `4.0 s` intra-`BIKE` dwell was sufficient and only detected viewing-angle wrist glances (`detectGlanceShift()`).
4. **Preservation of Core Invariants**: Constructor `@JvmOverloads` ABI unchanged; `0` edits to `SpeedAndLocationDevice_ATTFused.kt` (`1,495/1,500`) or `OfflineTelemetryReplayHarness.kt`; `PhoneCarriageClassifier.kt <= 1,500` LoC; `detectGlanceShift()` semantics 100% invariant; pure-JVM (`0` Android runtime deps); all stop/start/glance/walk transitions preserved.

## 4. Change Impact Analysis
- **Functional & Behavioral**: Eliminates false downhill coasting `BIKE_FRONT_POCKET -> BIKE_JERSEY_BACK` swaps (`6.0% -> 0.0%` on `2026-11-22_081402`) while allowing `~4 s` post-handling relocation, `4 s` asymmetric `BIKE_JERSEY_BACK -> BIKE_FRONT_POCKET` startup upgrade, and `60 s` silent-relocation recovery.
- **Architectural & Coupling**: Isolated strictly to `PhoneCarriageClassifier.kt` (`0` caller edits, `0` `SYS.2`/`SYS.3` changes — refines `REQ-FIL-028` under `SYSREQ-TRK-003`/`006`/`010`).
- **Persistence / Migration / Serialization**: `0` SQLite/FIT/CSV/JSON or `strings*.xml` changes.
- **Testing / Performance / UX / Security**: Reuses existing `ArrayDeque` windows (`O(N)` over `<= 300` samples, zero per-tick GC spikes); verified via pure-JVM unit + archived Pixel 10 replay tests (`2026-11-22_081402`, `2026-11-23_093732`, `_171814`, `_182416`).
