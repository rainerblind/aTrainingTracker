# Stage 5 Verification & Walkthrough: ATT-10479 — ANT+ HRM Page 4 Lossless RR Recovery (`deltaC == 2`)

**Ticket**: [ATT-10479](https://atrainingtracker.atlassian.net/browse/ATT-10479) | **Parent Epic**: [ATT-3539](https://atrainingtracker.atlassian.net/browse/ATT-3539) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Requirements**: `REQ-SEN-046` (`.1`–`.4`, `[Verified]`) | **Tests**: `TST-SEN-046` (`.1`–`.4`, `[Verified]`) | **Gate 3**: `ATT-10542` (`PASS`)  
**Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-10479/`](../test_evidence/tickets/ATT-10479/)  
**Author**: AI Agent 1 (Lane 1 Author) | **Date**: 2026-12-14

---

## 1. Summary of Changes
1. **`ANTHeartRateDevice.java` (`409` -> `584 / 620` LoC, cap `1,500`)**:
   - Subscribed `hrPcc.subscribePage4AddtDataEvent(...)` alongside `subscribeHeartRateDataEvent(...)` in `subscribeSpecificEvents()`, delegating to `parsePage4AddtData(long estTimestamp, @Nullable BigDecimal previousHeartBeatEventTime)`.
   - Implemented bidirectional `estTimestamp` correlation (`Page4 -> HR` synchronous recovery; `HR -> Page4` via a zero-timer `PendingDelta2Packet` slot learned from `mPage4SeenAfterHr`, preserving immediate `ARTIFACT_GAP` on legacy non-Page-4 monitors).
   - Implemented circular 64.0 s modular math (`positiveMod64Sec`) handling raw `[0, 64)` rollovers and unrolled SDK `BigDecimal` values with `<= 2.0 ms` sum reconciliation, 8-bit `255 -> 0 -> 1` beat counter wrap, `RrBeatNormalization`-consistent `> 2000 ms` drift back-projection, chronological 2-beat emission (`RR_{N-1}` then `RR_N`), and per-beat `[250, 2500] ms` physiological validation gating `mRrIntervalSensor`.
   - Incorporated all 3 Gate 3 guardrails: (1) `ZERO_DETECTED` and `> 64 s` dropout clear `mPendingDelta2` before any flush, and subsequent live `parseHeartRateData` flushes any remaining `mPendingDelta2` unconditionally; (2) `UNSET_EST_TIMESTAMP = Long.MIN_VALUE` with stale `T_old < mLastPage4EstTimestamp` / `T_old < mPendingDelta2.estTimestamp` rejection; (3) `volatile mRrIntervalSensor` captured into a local ref for outside-lock dispatch under leaf `mRrStateLock`.
2. **Unit & E2E HRV Tests**:
   - `ANTHeartRateDeviceTest.kt` (`446` -> `727 / 820` LoC): added `@Tst("TST-SEN-046.1")`–`("TST-SEN-046.4")` covering mock PCC subscription wiring, both callback orders, 64.0 s / 8-bit rollovers, drift back-projection, physiological `mRrIntervalSensor` gating, background Page 1/2/3 & stale/null/corrupted/`deltaC >= 3` fallbacks, duplicate 4-Hz suppression, and `ZERO_DETECTED`/`>64s`/reset/disconnect/shutdown clearing.
   - `ANTHeartRateDeviceHrvIntegrationTest.kt` (`164` -> `247 / 280` LoC): added `@Tst("TST-SEN-046.2")` proving a 5% single-packet RF drop stream keeps `HRV_ARTIFACT_RATE == 0.0% <= 5.0%` with `HRV_DFA_A1` & `HRV_SDNN` populated (vs `> 5.0%` blanking without Page 4).
3. **SWE.3 & Traceability**: Updated `docs/architecture/detailed_design/banal_service.md` (`v1.0.41`, `185 / 200` LoC), `docs/system/sysreq_live_tracking.md` (`v2.0.37`), and `docs/system/system_software_traceability.md` (`v2.0.41`). Zero edits to `BTLEHeartRateDevice`, `DeviceManager`, `RrArtifactFilter`, `HrvRollingEngine`, or strings (`0` UI changes).

---

## 2. Verification Evidence (Tier 1 Targeted Suites, Static Analysis & Governance)
*Non-UI ANT+ sensor-protocol ticket (`0` Compose/Activity/resource/Service/Manifest edits): emulator APK deploy skipped per Rule 3.3 / Stage 5 §2; verified via targeted JVM unit/E2E/contract suites, PMD, Detekt, and `auto_gate.py --write-bundle`.*

| Suite / Check | Scope / `@Tst` Coverage | Result |
| :--- | :--- | :--- |
| `ANTHeartRateDeviceTest` | `TST-SEN-046.1`, `TST-SEN-046.2`, `TST-SEN-046.3`, `TST-SEN-046.4` + all legacy `TST-CON-027.4`/`.6`, `TST-TRK-069`, `TST-TRK-085`, `TST-HRV-050.3`, `TST-FIL-038.2` | **15/15 PASS** |
| `ANTHeartRateDeviceHrvIntegrationTest` | `TST-SEN-046.2` (5% RF drop E2E HRV continuity vs unrecovered control) + `TST-TRK-069.4` | **2/2 PASS** |
| `DeviceManagerRrSourceTest` | RR source arbitration & monotonic clamping regression | **4/4 PASS** |
| `BTLEHeartRateDeviceTest` | BLE HRM isolation regression | **21/21 PASS** |
| `DetailedDesignParityContractTest` | SWE.3 `banal_service.md` code-grounding parity | **3/3 PASS** |
| **Tier 1 Targeted Total** | `./gradlew :app:testPlayDebugUnitTest --rerun --tests ...` (5 suites) | **45/45 PASS (0 fail, 0 skip)** |
| Static Analysis & Warnings | `:app:pmdMain` (`58 <= 62`, `0` on `ANTHeartRateDevice.java`), `:app:detekt` (`0` new), `0` compiler warnings on touched files | **PASS** |
| Governance & Evidence Bundle | `verify_requirement_governance.py` (`REQ-PRO-161` `Q1`–`Q5`, `SYS <-> SWE`, `--check-ticket-evidence ATT-10479`) + `auto_gate.py --write-bundle` | **PASS (exit 0)** |

---

## 3. Acceptance Criteria Verification (AC 1–4)
1. **AC-1 (Chronological 2-beat recovery on `deltaC == 2`)**: Verified by `ANTHeartRateDeviceTest#testPage4SubscriptionAndBidirectionalCorrelation_TST_SEN_046_1` (`Page4 -> HR` & `HR -> Page4`).
2. **AC-2 (64.0 s 16-bit & 8-bit rollover arithmetic)**: Verified by `ANTHeartRateDeviceTest#testPage4Delta2RolloverDriftAndPhysiologicalBounds_TST_SEN_046_2`.
3. **AC-3 (5% RF drops keep `HRV_ARTIFACT_RATE <= 5.0%` with `HRV_DFA_A1` & `HRV_SDNN` populated)**: Verified by `ANTHeartRateDeviceHrvIntegrationTest#testAntHeartRateDevice_page4RecoveryWith5PercentDropsKeepsHrvValid_TST_SEN_046_2` (`0.0%` recovered vs `> 5.0%` unrecovered).
4. **AC-4 (Absent/stale/corrupted Page 4 & `deltaC >= 3` `ARTIFACT_GAP` fallback + reset hygiene)**: Verified by `ANTHeartRateDeviceTest#testPage4FallbackOnMissingStaleCorruptedAndMultiDrop_TST_SEN_046_3` and `testPage4LifecycleAndResetClearsCachedAndPendingState_TST_SEN_046_4`.
