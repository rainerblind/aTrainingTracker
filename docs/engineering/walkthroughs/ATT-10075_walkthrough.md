# Stage 5 Verification & Walkthrough: `ATT-10075`

**Ticket**: `ATT-10075` (`3 SP`, `tier-a`, `Verbesserung`) | **Target Release**: `V5.0.0` | **Epic**: `ATT-166` | **Branch**: `feature/ATT-10075` (base `sprint/2026-12-06_01_Früh` `d3958bd7`, Stage 6 Bounce 1/5 healed)
**Gate 3 Subtask**: `ATT-10160` (`Erledigt`, Rev 1 PASS) | **Requirements**: `REQ-FIL-059` (`REQ-FIL-059.3` refined, `[Verified]`) | **Tests**: `TST-FIL-059` (`TST-FIL-059.6` added, `[Verified]`)
**Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-10075/`](../test_evidence/tickets/ATT-10075/) (SHA-256 `manifest.json`, `evidence_summary.json`, `junit_summary.json`)

## 1. Summary of Changes
- **`VehicleDrivingDetector.kt`** (`518 -> 597 / 700` LoC, `<= 1,500` ceiling; main class `< 800` Detekt `LargeClass`) & **`PreDriveAnchorHistory.kt`** (`287 / 1,500` LoC, internal pure-JVM helper):
  1. Added bounded O(1) 300-slot `PreDriveAnchorHistory` circular ring buffer (`HISTORY_RING_CAPACITY = 300`, ~22 KB fixed heap, duplicate-ms dedup, cleared on `!isTracking`/`reset()`, populated across active, hardware/footstrike-vetoed, and paused ticks) with paired monotonic anchor timestamps (`candidateStartMonotonicMs`, `lastActiveSportMonotonicMs`, `preDriveExitMonotonicMs`).
  2. Added walking-aware pedestrian activity tracking (`isActiveWalkMotion()`, `MIN_ACTIVE_WALK_SPEED_MPS = 0.5`..`sportSpeedPriors.maxWalkSpeedMps`, excluding bike contexts & `STATIONARY`/cycling carriage; `RUN`-only latching; `handlePausedTick()` `normalSportResumeMs = 0L` reset). **Bounce 1/5 Finding 2 heal**: guarded post-stop uncorroborated `UNKNOWN`-carriage ticks (`sawNonUnknownCarriage` hard block + `UNCORROBORATED_RESUME_DWELL_MS = 30_000L` on pure GPS-only sessions) so `12 s` `1.0 m/s` car-park creep after boarding never clears or poisons `preDriveExitAnchor`.
  3. Added backward inflection lookup (`PreDriveAnchorHistory.resolveExitAnchor()`): bridges `<= 20 s` pre-candidate ramp/warmup ticks (`bridgedActiveMs < 8 s`, immediate stop on corroborated human sport), walks the continuous stationary/boarding dwell with an isolated-blip guard (`runSinceBlip >= 2` + `>= 2` preceding stationary ticks, reset to `0` on bridge so alternating `0.4 / 0.6 m/s` GPS-only strolls are never consumed), **rejects mid-drive stop signs / traffic lights before 18 s confirmation via `findEarliestMotorizedIdxBefore()` (Bounce 1/5 Finding 1 heal — covering non-active non-cycling `>= 5.0 m/s` across `RUN`, `UNKNOWN`, and `BIKE` contexts excluding steep downhill) and `rewindPostBoardingStopIfNeeded()` (rewinding post-creep / parking-lot exit-gate stops to the earlier `>= 3 s` boarding dwell)**, and preserves `fallbackExitAnchor` across `> 300 s` horizon wraparound and `> 20 s` parking-lot exit ramps (while trimming full ring on `startIdx == 0 && fallbackMs > sampleAt(0).ts`).
- **`VehicleDrivingDetectorTest.kt`** (`403 -> 1,016` LoC): Added 7 `@Tst("TST-FIL-059.6")` pure-JVM test methods (4 initial + 3 Bounce 1/5 regressions: mid-drive stop sign across `RUN` w/ & w/o braking + `UNKNOWN` + `BIKE` silent-HW, `12 s` car-park creep across `RUN`/`UNKNOWN` direct ramp & exit-gate stop, and ring-wrapped late-fallback re-latch).
- **SWE.3 & Living Docs**: Synced `docs/architecture/detailed_design/fusion_ekf.md` (`v1.0.21`), `REQ-FIL-059` (`v1.0.181`), `TST-FIL-059` (`v1.0.197`), `docs/requirements.md`, and `docs/tests.md`.

## 2. Verification Results (Tier 1 Targeted, Replay & Contract Scope — Non-UI Backend Algorithm)
- **On-Device / Emulator Check**: Skipped cleanly per `stage5-verification/SKILL.md` §2 (non-UI pure-JVM odometry state machine; `0` UI/Compose/Activity/Fragment/Manifest/resource/Service/DB edits).
- **Static Analysis & Governance**: `:app:detekt` **PASS (`0` findings)**; Kotlin compilation **0 new warnings**; `python3 tools/verify_requirement_governance.py --base-ref sprint/2026-12-06_01_Früh` **PASS**.

| Suite (`Tier 1 Targeted + TST-FIL-059 Replay + Contracts`) | Result | Coverage |
| :--- | :---: | :--- |
| `VehicleDrivingDetectorTest` | **14/14 PASS** | `TST-FIL-059.1`–`.3` regressions + all 7 `TST-FIL-059.6` tests (market stroll, GPS-only walk, alternating `0.4/0.6 m/s`, `120 s` unpaused/auto-paused idle, `25 s` parking-lot ramp, `400 s` wraparound, isolated blip, `< 8 s` crosswalk, pause reset, cyclist garage-walk, direct start-driving, **mid-drive stop sign (`RUN`/`UNKNOWN`/`BIKE`)**, **`12 s` car-park creep (ramp & exit-gate stop)**, **ring-wrapped late-fallback re-latch**) |
| `VehicleDrivingBridgeAndServiceTest` | **3/3 PASS** | `TST-FIL-059.4` Intent codec, default GPS-only detection, dismissal latch |
| `VehicleDrivingTrimMathTest` | **5/5 PASS** | `REQ-WKO-041.1` live trim eligibility & tail-index invariants |
| `VehicleDrivingStopTrimCoordinatorTest` | **9/9 PASS** | `REQ-WKO-041.2` Stop & Trim handoff invariants |
| `OfflineTelemetryReplayHarnessTest.*tstFil059*` | **2/2 PASS** | `TST-FIL-059.5` run-to-car coasting flip & alpine cycling descent immunity |
| `ArchitectureConformanceContractTest` | **14/14 PASS** | Monolith & `1,500`-LoC ratchet (`VehicleDrivingDetector.kt 597/700`, `PreDriveAnchorHistory.kt 287/1,500`) |
| `DetailedDesignParityContractTest` | **3/3 PASS** | SWE.3 `fusion_ekf.md` symbol & doc parity (`REQ-PRO-114`) |
| `InterfaceSignatureDriftContractTest` | **3/3 PASS** | Public JVM/Kotlin ABI stability |
| **Total Verified Scope** | **53/53 PASS** | **0 failures, 0 regressions** (full suite deferred to Tier-2 / Weekly per `Rule 7.5`) |

## 3. Acceptance Criteria & Bounce 1/5 Verification
- **AC-1 (Slow Walking / Market Stroll & Alternating `0.4/0.6 m/s` Preserved)**: **MET** (`t = 1799` market/GPS-only stroll; `t = 119` alternating `0.4/0.6 m/s`).
- **AC-2 (2-Min Car Idle, `> 20 s` Parking-Lot Ramp, Mid-Drive Stop Sign & `12 s` Car-Park Creep Trimmed)**: **MET** (`t = 119` across all scenarios including Claude Bounce 1/5 mid-drive stop sign across `RUN`/`UNKNOWN`/`BIKE` & `12 s` car-park creep direct ramp + exit-gate stop regressions).
- **AC-3 (Wraparound > 300 s, Ring-Wrapped Late-Fallback Re-Latch, Direct Accel & Cyclist Garage-Walk Isolation)**: **MET** (`t = 119` wraparound, `<= 125 s` ring-horizon trim on late-fallback re-latch, `UNKNOWN` garage-walk -> `BIKE` `0` events, direct start-driving `t = 4`).
- **AC-4 (Zero Regression on Existing Vetoes, Detection & Replay Corpus)**: **MET** (`53/53 PASS`).
