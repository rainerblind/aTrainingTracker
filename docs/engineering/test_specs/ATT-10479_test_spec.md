# Stage 2 Requirement & Test Specification: ATT-10479 — ANT+ HRM Page 4 Lossless RR Recovery (`deltaC == 2`)

**Ticket**: [ATT-10479](https://atrainingtracker.atlassian.net/browse/ATT-10479) | **Parent Epic**: [ATT-3539](https://atrainingtracker.atlassian.net/browse/ATT-3539) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Reserved IDs**: `REQ-SEN-046` (`.1`–`.4`), `TST-SEN-046` (`.1`–`.4`) | **Localization Parity**: `N/A - 0 string changes`  
**Author**: AI Agent 1 (Lane 1 Author) | **Date**: 2026-12-14

---

## 1. Formal Requirement Specification (`REQ-SEN-046`)
- **Title**: ANT+ HRM Page 4 (`previousHeartBeatEventTime`) Lossless RR Recovery for Single-Packet RF Drops (`ATT-10479`) `[Planned]`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-012`
- **Priority**: High | **Type**: Functional | **Verification Method**: Unit, Integration
- **Implementation**: `ANTHeartRateDevice.java`

### Normative Clauses (`REQ-PRO-161` `Q1`–`Q5` Compliant)
1. **ANT+ Page 4 Subscription & Bidirectional Callback Correlation (`REQ-SEN-046.1`)**: When connecting to an ANT+ heart rate monitor, the ANT+ heart rate driver SHALL subscribe to Page 4 additional data (`previousHeartBeatEventTime`) alongside main heart rate data and correlate both callbacks by exact packet event timestamp (`estTimestamp`) regardless of whether Page 4 arrives immediately before or after the corresponding heart rate data callback, without blocking legacy non-Page-4 monitors.
2. **Lossless `deltaC == 2` Two-Beat RR Recovery, Rollover Math & Physiological Bounds (`REQ-SEN-046.2`)**: When a single ANT+ packet is dropped (`deltaC == 2`) and a correlated non-null Page 4 `previousHeartBeatEventTime` yields positive 64.0-second circular interval deltas (`rrPrevMs > 0`, `rrCurrMs > 0`) passing `|(rrPrevMs + rrCurrMs) - totalDeltaMs| <= 2.0 ms`, the ANT+ heart rate driver SHALL emit both recovered beats in chronological order (`(heartBeatCount - 1) & 0xFF` then `heartBeatCount & 0xFF`) with monotonic non-decreasing timestamps, per-beat `[250, 2500] ms` physiological validation, and `RR_INTERVAL` sensor updates from physiologically valid recovered intervals so a 5% single-packet Page 4 RF drop rate keeps rolling `HRV_ARTIFACT_RATE <= 5.0%` with `HRV_DFA_A1` and `HRV_SDNN` populated.
3. **Strict Gap Fallback for Absent/Inconsistent Page 4 & Multi-Packet Loss (`REQ-SEN-046.3`)**: Whenever `deltaC == 2` lacks a correlated valid Page 4 timestamp (background Page 1/2/3, legacy monitor, null/stale/mismatched `estTimestamp`, or failed `<= 2.0 ms` sum reconciliation) or whenever `deltaC >= 3`, the ANT+ heart rate driver SHALL preserve `ARTIFACT_GAP` emission (`gapBeats = deltaC - 1`) without emitting fabricated RR intervals and without overwriting `RR_INTERVAL` with multi-beat summed durations.
4. **Lifecycle & Reset Hygiene for Cached Page 4 State (`REQ-SEN-046.4`)**: Upon `ZERO_DETECTED`, `> 64 s` dropout re-anchoring, session accumulator reset, sensor unregistration, or device shutdown, the ANT+ heart rate driver SHALL clear all cached Page 4 timestamps and pending `deltaC == 2` state so stale pre-disconnect or pre-reset timestamps cannot trigger false recovery after reconnection or session restart.

### Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Refines `REQ-CON-027.4` (*ANT+ Beat Count Continuity & Gap Emission*, `docs/requirements/req_tracking_cockpit_part1.md`) targeting `ANTHeartRateDevice.java`.
2. **Historical Origin & Commit Trace**: `ATT-3540` (`98df60c9`), `ATT-7530` (`c54768d2`), `ATT-8706` (`7dcca5e7`).
3. **Root Reason for Existing Formulation**: Prior to subscribing to Page 4, any `deltaC >= 2` exposed only the summed multi-beat duration; emitting that sum would inject false bradycardia spikes into `RR_INTERVAL` and corrupt `rMSSD`/`DFA a1`.
4. **Preservation of Core Invariants**: Preserves `deltaC == 0` duplicate discard, `deltaC == 1` continuity, `> 64 s` dropout reset, `ARTIFACT_GAP` fallback on `deltaC >= 3` or unvalidated `deltaC == 2`, zero summed-delta updates to `RR_INTERVAL`, and zero edits to `BTLEHeartRateDevice`, `DeviceManager`, or `RrArtifactFilter`.

---

## 2. 9-Language Localization Parity Audit
`N/A — 0 string changes` (sensor-protocol driver refinement only; no UI strings added or modified across all 9 canonical locales).

---

## 3. Acceptance Criteria Mapping (AC 1–4) & Traceability Matrix (`TST-SEN-046`)
| Test ID | Target Suite (`app/src/test/...`) | Verification Scope (`@Tst` Methods & ACs) | Maps To |
| :--- | :--- | :--- | :--- |
| `TST-SEN-046.1` | `ANTHeartRateDeviceTest.kt` | Mock `AntPlusHeartRatePcc` verifies `subscribeSpecificEvents()` registers both `IHeartRateDataReceiver` & `IPage4AddtDataReceiver`; bidirectional `Page4 -> HR` and `HR -> Page4` correlation on matching `estTimestamp` (**AC-1**); immediate non-blocking fallback on legacy non-Page-4 HRM (**AC-4**). | `REQ-SEN-046.1` |
| `TST-SEN-046.2` | `ANTHeartRateDeviceTest.kt`, `ANTHeartRateDeviceHrvIntegrationTest.kt` | Lossless `deltaC == 2` chronological 2-beat emission (`RR_{N-1}`, `RR_N`, `gapBeats == 0`, `ARTIFACT_NORMAL`) across 64.0 s rollover (`mPrev->prev` & `prev->curr` + unrolled SDK values), 8-bit wrap (`255->0->1`), `> 2000 ms` drift back-projection, and `[250, 2500] ms` physiological bounds (**AC-1, AC-2**); 5% single-packet Page 4 RF drop E2E stream into `PerDeviceHrvController`/`HrvRollingEngine`/`HRVMetricsDevice` asserting `HRV_ARTIFACT_RATE <= 5.0%` with populated `HRV_DFA_A1` & `HRV_SDNN` (**AC-3**). | `REQ-SEN-046.2` |
| `TST-SEN-046.3` | `ANTHeartRateDeviceTest.kt` | Fallback to `ARTIFACT_GAP` (`gapBeats = deltaC - 1`, `mRrIntervalSensor` unchanged) on background Page 1/2/3 (both `Page4->HR` and `HR->Page4` pending flush on next packet incl. `deltaC == 0`), null/stale/mismatched `estTimestamp`, `prev == curr`/`prev == mPrev`/sum-error `> 2.0 ms`, duplicate 4-Hz retransmission (`deltaC == 0`), and `deltaC >= 3` (**AC-4**). | `REQ-SEN-046.3` |
| `TST-SEN-046.4` | `ANTHeartRateDeviceTest.kt`, `BTLEHeartRateDeviceTest.kt`, `DeviceManagerRrSourceTest.kt`, `DetailedDesignParityContractTest.kt` | Cached Page 4 & pending `deltaC == 2` state cleared on `ZERO_DETECTED`, `> 64 s` dropout, `onAccumulatorsReset()`, `unregisterSensors()`, and `shutDown()` with zero stale reuse; BLE HRM & RR arbitration regression isolation + SWE.3 `banal_service.md` parity. | `REQ-SEN-046.4` |
