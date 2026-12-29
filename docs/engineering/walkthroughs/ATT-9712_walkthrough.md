# Stage 5 Walkthrough — ATT-9712: Prevent `KinematicSportTypeDiscriminator` Stationary `UNKNOWN -> BIKE` Flip on Coarse Indoor GNSS Glitches

- **Ticket**: `ATT-9712` (`1 SP`, Bug, `tier-a`, `severity-minor`, Epic `ATT-166`) | **Target Release**: `V5.0.0` | **Gate 3**: `ATT-9731` (`PASS`, all 3 watchpoints incorporated)
- **Traceability**: `REQ-FIL-049` (`.1`–`.3`, `[Verified]`, `SYSREQ-TRK-003`/`006`/`010`) <-> `TST-FIL-049` (`.1`–`.3`, `[Verified]`)
- **Evidence Bundle (`ATT-9544`)**: [`docs/engineering/test_evidence/tickets/ATT-9712/`](../test_evidence/tickets/ATT-9712/evidence_summary.json) (SHA-256 [`manifest.json`](../test_evidence/tickets/ATT-9712/manifest.json))
- **Localization / Schema / UI Impact**: `N/A - 0 string changes`; `0` SQLite schema migrations; `0` UI/resource edits (non-UI odometry/filter fix).

## 1. Summary of Implemented Changes

| File | LoC (Cap) | Key Changes |
|---|---|---|
| `app/src/main/java/com/atrainingtracker/banalservice/odometry/KinematicSportTypeDiscriminator.kt` | `611 / 1,500` | Extended `onSpeedSample` with `@JvmOverloads` `accuracyMeters: Double? = null` and `isExternalBikeHardware: Boolean = false`; rejects non-finite/`<= 0`/`> 20.0 m` GNSS fixes with zero state mutation; guards `onCarriageMode` on `timestampMs >= 0L`; tracks fresh external bike wheel speed via lag-tolerant `abs(nowMs - lastExternalBikeSpeedTimestampMs) <= SPEED_STALE_MS` (cleared in `reset()`, Stage 6 Bounce 1/5) and ignores lower-authority GNSS samples while active external wheel hardware is moving; freezes `STATIONARY` without active bike hardware across `onCarriageMode`/`onSpeedSample`/`evaluateIfDue`; clears `coastingStreakStartMs` on monotonic (`timestampMs >= lastSpeedTimestampMs`, Gate 3 Watchpoint 1) non-stationary `<= 3.0 m/s` samples. |
| `app/src/main/java/com/atrainingtracker/banalservice/devices/SpeedAndLocationDevice_ATTFused.kt` | `1,495 / 1,500` (`+0` net) | Moved `updateCarriageClassification(timestampMs, forceClassify = true)` ahead of `sportDiscriminator.onSpeedSample`, gated GNSS speed forwarding on `if (accValid)` passing `acc`, and tagged `onWheelMeasurement()` with `isExternalBikeHardware = true` (Gate 3 Watchpoint 3). |
| `app/src/test/java/com/atrainingtracker/banalservice/replay/OfflineTelemetryReplayHarness.kt` | Test harness | Mirrored carriage-first ordering, gated GNSS `sportDiscriminator.onSpeedSample` strictly on `accValid && acc <= UnicycleOdometryEkf.MAX_GNSS_ACCURACY_METERS` + `syncCadenceSportHint(tMs)` (Gate 3 Watchpoint 2), and tagged `PhoneRawChannel.WHEEL` with `isExternalBikeHardware = true`. |

## 2. Verification Results (`103 / 103` Bounce 1 targeted PASS; `130 / 130` combined across `11` suites, `0` new warnings)

| Test Suite | Result | Coverage Highlight |
|---|---|---|
| `KinematicSportTypeDiscriminatorTest` | `11/11 PASS` | `TST-FIL-049.1`: `>= 2 h` coarse/stationary spike immunity (`coastingSeconds == 0.0`, `UNKNOWN`, unpolluted `MovingSpeedSummary`, no `WALKING_TRANSITION` leak), interleaved `0.0 m/s` break, delayed-packet immunity (Watchpoint 1), external wheel bypass incl. `150 ms`-lagged `STATIONARY` carriage & valid `0.0 m/s` indoor GNSS (Stage 6 Bounce 1/5) vs `0.0 m/s`/stale/reset, plus all 8 existing tests. |
| `SpeedAndLocationDevice_ATTFusedTest` | `43/43 PASS` | `TST-FIL-049.2`: stationary coarse GNSS spikes (`acc = 45..78 m`, `4.2 m/s`) keep `inferredBSportType == UNKNOWN` & `coastingSeconds == 0.0`, while `onWheelMeasurement(5.5)` infers `BIKE` even under `150 ms`-lagged `STATIONARY` IMU & interleaved valid `0.0 m/s` indoor GNSS (Bounce 1/5). |
| `OfflineTelemetryReplayHarnessTest` | `14/14 PASS` | `TST-FIL-049.3`: synthetic `2 h` indoor-spike stream (`acc = 25..79 m`, Watchpoint 2) + archived Pixel 10 `2026-11-23_182416` (`Essen gehen`, `0` `BIKE` rows across full timeline incl. `t = 9,668 s`), `093732`/`171814` (`0` `BIKE` rows), and `2026-11-22_081402` (`Zum Bäcker #60`, `inferred == BIKE`, `established == BIKE`, `0` transitions). |
| Adjacent & Contract Suites (`7` suites) | `60/60 PASS` | `SpeedAndLocationDevice_ATTFusedBANALServiceIntegrationTest (4/4)`, `OfflineReplayCliTest (4/4)`, `PhoneCarriageClassifierTest (23/23)`, `MultisportTransitionDetectorTest (12/12)`, `BANALServiceSportInferenceTest (3/3)`, `ArchitectureConformanceContractTest (11/11)`, `InterfaceSignatureDriftContractTest (3/3)`. |

## 3. Governance & Evidence Confirmation

- `python3 tools/verify_requirement_governance.py` exited `0` (`REQ-FIL-049` / `TST-FIL-049` `[Verified]`, `req_tracking_cockpit_part3.md` `2,269/4,000` LoC, `tst_tracking_cockpit_part2.md` `2,562/4,000` LoC).
- `python3 tools/auto_gate.py --ticket ATT-9712 --tier tier-a --base-ref sprint/2026-11-25_03_Nacht --write-bundle --advance-jira --as agent1` passed `static_safety_linters`, `deliverable_lint`, `conflict_markers`, and all `5/5` in-scope Android suites (`81/81` PASS incl. `SportSpeedPriorsLoaderTest 2/2`, combined `129/129` PASS across `11` unique targeted/contract suites) and wrote SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9712/`. The sole failure inside `auto_gate.py` is the known unrelated pre-existing defect `ATT-9639` (`MeasuredNfrBenchmarkTest#testNfr014_cockpitTelemetryThrottling_measuredMaxOneHzOverFiveSeconds`, `BANALServiceRepository` off-main polling from `ATT-8126`; all `10/10` other NFR benchmarks incl. `REQ-NFR-001` EKF & `REQ-NFR-002` stationary pinning passed).
- `feature/ATT-9712` remains cleanly committed and unmerged pending Stage 6 Cold Final Review (`Final Review (Agent)`).
