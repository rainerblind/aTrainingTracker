# Stage 3 Implementation Plan: ATT-10479 — ANT+ HRM Page 4 Lossless RR Recovery (`deltaC == 2`)

**Ticket**: [ATT-10479](https://atrainingtracker.atlassian.net/browse/ATT-10479) | **Parent Epic**: [ATT-3539](https://atrainingtracker.atlassian.net/browse/ATT-3539) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Requirements**: `REQ-SEN-046` (`.1`–`.4`, refining `REQ-CON-027.4`) | **Tests**: `TST-SEN-046` (`.1`–`.4`) | **Code Lock**: Active (`0` edits in `app/src/`)  
**Author**: AI Agent 1 (Lane 1 Author) | **Date**: 2026-12-14

---

## 1. SWE.2 / SWE.3 Architectural, Protocol & Mathematical Design (`ANTHeartRateDevice.java`)
* **1A. Page 4 Subscription & Bidirectional `estTimestamp` Correlation (`REQ-SEN-046.1`)**:
  * In `subscribeSpecificEvents()`, register `hrPcc.subscribePage4AddtDataEvent(IPage4AddtDataReceiver)` alongside `hrPcc.subscribeHeartRateDataEvent(IHeartRateDataReceiver)` delegating to `parsePage4AddtData(long estTimestamp, @Nullable BigDecimal previousHeartBeatEventTime)` (mirroring `parseHeartRateData(...)` for deterministic JVM testing without reflection).
  * **Dual Callback Ordering State Machine (`Page4 -> HR` and `HR -> Page4`, zero background timers/threads)**:
    * Cache `(mLastPage4EstTimestamp, mLastPage4PrevEventTime)` when `previousHeartBeatEventTime != null`. Track `mLastHrEstTimestamp` on each live `parseHeartRateData` and learn `mPage4SeenAfterHr = true` whenever `parsePage4AddtData(T, ...)` observes `T == mLastHrEstTimestamp` (established on normal 4-Hz `deltaC == 0/1` Page 4 packets).
    * **Order 1 (`Page4(T)` before `HR(T)`)**: `parseHeartRateData(T)` finds `mLastPage4EstTimestamp == T` and attempts immediate synchronous recovery (consuming the cached Page 4 entry so it cannot be reused).
    * **Order 2 (`HR(T)` before `Page4(T)`)**: When `deltaC == 2`, `mLastPage4EstTimestamp != T`, and `mPage4SeenAfterHr == true`, park a single immutable `PendingDelta2Packet` (`estTimestamp`, `prevEventTime`, `currHeartBeatCount`, `currEventTime`, `totalDeltaMs`, `packetArrivalUtcMs`) while advancing `mPrevHeartBeatCount`/`mPrevHeartBeatEventTime` (holding `mLastBeatTimestampMs`/`mLastNormalRrMs` unadvanced until resolution).
    * **Pending Resolution / Chronological Flush**: Matching `parsePage4AddtData(T, prevTime)` resolves `mPendingDelta2` immediately (either 2-beat recovery or `ARTIFACT_GAP` on null/invalid `prevTime`). Any subsequent `parseHeartRateData(T_next)` (`T_next != T`, including `deltaC == 0` 4-Hz duplicates) or newer `parsePage4AddtData(T_next)` (`T_next > T`) flushes `mPendingDelta2` as `ARTIFACT_GAP` (`gapBeats = 1`, original `packetArrivalUtcMs`) strictly **before** processing `T_next` (`<= 246 ms` bound at 4 Hz; stale out-of-order `parsePage4AddtData(T_old)` with `T_old < T` is ignored without flushing). Legacy non-Page-4 monitors (`!mPage4SeenAfterHr`) never park and emit `ARTIFACT_GAP` synchronously.
* **1B. Circular 64.0 s Rollover Math, Sum Reconciliation & 2-Beat Monotonic Reconstruction (`REQ-SEN-046.2`)**:
  * Define `PAGE4_SUM_TOLERANCE_MS = 2.0`, `EVENT_TIME_ROLLOVER_SEC = 64.0`, and `positiveMod64Sec(double diffSec)`: `double mod = diffSec % 64.0; return mod < 0.0 ? mod + 64.0 : mod;`.
  * Validate `totalDeltaSec > 0.0 && totalDeltaSec < 64.0`, `prevTime != null`, `rrPrevMs = positiveMod64Sec(prevTime.subtract(prevEventTime).doubleValue()) * 1000.0`, `rrCurrMs = positiveMod64Sec(currEventTime.subtract(prevTime).doubleValue()) * 1000.0`, requiring `rrPrevMs > 0.0`, `rrCurrMs > 0.0`, `rrPrevMs < 64_000.0`, `rrCurrMs < 64_000.0`, and `Math.abs((rrPrevMs + rrCurrMs) - totalDeltaMs) <= PAGE4_SUM_TOLERANCE_MS`. (On $S^1_{64}$, `d(mPrev, p) + d(p, curr) == d(mPrev, curr)` holds iff `p` lies strictly on the forward arc `(mPrev, curr)`, handling both raw `[0, 64)` rollovers and unrolled Plugin Service `BigDecimal` values while rejecting equal/before/after/corrupted timestamps.)
  * **Monotonic Chronological Emission**: Compute `candidateCurrTs = mLastBeatTimestampMs + rrPrevMs + rrCurrMs`. If `Math.abs(packetArrivalUtcMs - candidateCurrTs) > RrBeatNormalization.DRIFT_THRESHOLD_MS`, anchor `tsCurr = Math.max(packetArrivalUtcMs, mLastBeatTimestampMs)` and back-project `tsPrev = Math.max(tsCurr - rrCurrMs, mLastBeatTimestampMs)`, `tsCurr = Math.max(tsCurr, tsPrev)`; otherwise `tsPrev = Math.max(mLastBeatTimestampMs + rrPrevMs, mLastBeatTimestampMs)`, `tsCurr = Math.max(tsPrev + rrCurrMs, tsPrev)`. Update `mLastBeatTimestampMs = tsCurr`.
  * Apply `RrBeatNormalization.isOutOfPhysiologicalRange` & `estimatePhysiologicalGapBeats` independently to `rrPrevMs` (`rawCounter = (int) ((currCount - 1L) & 0xFFL)`) and `rrCurrMs` (`rawCounter = (int) (currCount & 0xFFL)`), updating `mLastNormalRrMs` strictly on physiologically valid beats. Emit `eventPrev` strictly before `eventCurr`, and update `mRrIntervalSensor` (lazily created/registered if null) to `(int) Math.round(rrCurrMs)` strictly when `!isOutOfPhysiologicalRange(rrCurrMs)`.
* **1C. Strict Fallback, Duplicate Guard & Lifecycle Hygiene (`REQ-SEN-046.3`, `.4`)**:
  * Preserve exact `deltaC == 0` duplicate discard, `deltaC == 1` path, and `deltaC >= 3` / failed-Page-4 `ARTIFACT_GAP` (`gapBeats = deltaC - 1`, `avgRrMs = totalDeltaMs / deltaC`, zero `mRrIntervalSensor` update).
  * Clear Page 4 cache, `mLastHrEstTimestamp`, `mPage4SeenAfterHr`, and `mPendingDelta2` via `clearPage4StateLocked()` in `DataState.ZERO_DETECTED`, `> 64 s` dropout reset, `onAccumulatorsReset()`, `unregisterSensors()`, and `shutDown()` (discarding any parked `mPendingDelta2` on `> 64 s` dropout / reset / disconnect so zero stale events leak).

---

## 2. Target LoC Budgets & File Plan (`REQ-PRO-129.2`)
*Exact `wc -l` verified on `feature/ATT-10479` (`0` edits to `app/src/` prior to Gate 3 PASS).*

| File | Current LoC | Target LoC Ceiling | Responsibility |
| :--- | ---: | :--- | :--- |
| `app/src/main/java/com/atrainingtracker/banalservice/devices/ant_plus/ANTHeartRateDevice.java` | `409` | `<= 620 / 1,500` | Page 4 subscription, `mRrStateLock`, bidirectional `estTimestamp` correlation, 64.0 s modular `deltaC == 2` recovery, gap fallback & reset hygiene |
| `app/src/test/java/com/atrainingtracker/banalservice/devices/ant_plus/ANTHeartRateDeviceTest.kt` | `446` | `<= 820 / 1,500` | Unit tests `@Tst("TST-SEN-046.1")`..`("TST-SEN-046.4")` (wiring, both callback orders, 64 s & 8-bit wrap, drift, phys bounds, fallback, `deltaC >= 3`, reset/disconnect) |
| `app/src/test/java/com/atrainingtracker/banalservice/devices/ant_plus/ANTHeartRateDeviceHrvIntegrationTest.kt` | `164` | `<= 280 / 1,500` | 5% single-packet Page 4 RF drop E2E test into `PerDeviceHrvController` / `HrvRollingEngine` & `HRVMetricsDevice` (`@Tst("TST-SEN-046.2")`) |
| `docs/architecture/detailed_design/banal_service.md` | `183` | `<= 200` | SWE.3 update documenting `ANTHeartRateDevice` Page 4 `deltaC == 2` recovery, `mRrStateLock`, and `TST-SEN-046` traceability (`REQ-PRO-114`) |
| *Untouched*: `BTLEHeartRateDevice.java`, `DeviceManager.java`, `RrArtifactFilter.kt`, `HrvRollingEngine.kt` | unchanged | strict `0` diff | BLE HRM isolation, RR arbitration & HRV engine untouched |

---

## 3. Atomic Implementation Sequence (Stage 4 — Strictly Post-Gate-3 `PASS`)
1. **Step 0 (`Rule 4.1` Code Lock)**: Run `python3 tools/jira_util.py check-gate <GATE3_SUBTASK_KEY>` (`GATE_PASSED`) before touching `app/src/`.
2. **Step 1 (`REQ-SEN-046.1`–`.4`)**: Implement Page 4 subscription, `mRrStateLock` outside-lock dispatch, bidirectional callback correlation (`Page4 -> HR` & `HR -> Page4`), 64.0 s circular modular recovery + monotonic 2-beat emission, gap fallback, and lifecycle reset hygiene in `ANTHeartRateDevice.java`.
3. **Step 2 (`TST-SEN-046.1`–`.4`)**: Add unit tests in `ANTHeartRateDeviceTest.kt` and 5% single-packet RF drop E2E test in `ANTHeartRateDeviceHrvIntegrationTest.kt` with explicit `@Tst("TST-SEN-046.1")`–`("TST-SEN-046.4")` annotations.
4. **Step 3 (SWE.3 & Verification)**: Update `docs/architecture/detailed_design/banal_service.md` (bump version, `ANTHeartRateDevice` §1/§4/§5 & Change History); run Tier-1 targeted tests, `DetailedDesignParityContractTest`, `:app:pmdMain`, `verify_requirement_governance.py`, and `tools/auto_gate.py --ticket ATT-10479 --tier tier-a --write-bundle`.

---

## 4. Pre-Submission Architectural Self-Check (`ATT-10186`)
* **Invariants**: Zero changes to `BTLEHeartRateDevice`, `PolarOnlineStreamingBridge`, `DeviceManager` arbitration, `RrArtifactFilter`, `HrvRollingEngine`, SQLite schemas, or strings (`0` UI changes). Never emits summed multi-beat deltas to `mRrIntervalSensor`; preserves `deltaC == 0` discard, `deltaC == 1` continuity, `> 64 s` dropout reset, and `deltaC >= 3` `ARTIFACT_GAP`. Live production wiring verified via `AntPlusHeartRatePcc` mock test (`Rule 81`).
* **Concurrency & Dispatcher Ownership**: `AntPluginPcc` delivers `onNewHeartRateData` and `onNewPage4AddtData` serially on `mPluginEventHandlerThread`; lifecycle resets (`onAccumulatorsReset`, `unregisterSensors`, `shutDown`) run on Main/Binder threads. Dedicated private leaf `mRrStateLock` guards all beat/Page-4 fields and releases strictly **before** invoking `mHeartRateSensor.newValue`, `addAndRegisterSensor`, `mRrIntervalSensor.newValue`, or `dispatchRrBeat` (zero nested locks, zero IPC/callback under lock, zero new threads/timers).
* **Failure & Rollback Behavior**: Any null/stale/mismatched/out-of-arc Page 4 data (`|sum - totalDeltaMs| > 2.0 ms`, `rrPrevMs <= 0`, `rrCurrMs <= 0`) falls back deterministically to the exact pre-existing `ARTIFACT_GAP` (`gapBeats = deltaC - 1`) path; `DataState.ZERO_DETECTED`, `> 64 s` dropout, `onAccumulatorsReset()`, `unregisterSensors()`, and `shutDown()` clear all cached/pending state; isolated cleanly on `feature/ATT-10479` for one-commit revert if needed.
* **Explicit Test Contract & `@Tst` Linkage (`TST-SEN-046.1`–`.4`)**:
  `./gradlew :app:testDebugUnitTest --rerun --tests "com.atrainingtracker.banalservice.devices.ant_plus.ANTHeartRateDeviceTest" --tests "com.atrainingtracker.banalservice.devices.ant_plus.ANTHeartRateDeviceHrvIntegrationTest" --tests "com.atrainingtracker.banalservice.devices.DeviceManagerRrSourceTest" --tests "com.atrainingtracker.banalservice.devices.bluetooth_le.BTLEHeartRateDeviceTest" --tests "com.atrainingtracker.trainingtracker.build.DetailedDesignParityContractTest"`
