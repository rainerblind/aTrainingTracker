# Stage 2 Requirement & Test Specification: ATT-10463 — Prevent `ATT Fused` Phantom Distance Ramp During GNSS Outages When `STATIONARY`

**Ticket**: [ATT-10463](https://atrainingtracker.atlassian.net/browse/ATT-10463) | **Parent Epic**: [ATT-166](https://atrainingtracker.atlassian.net/browse/ATT-166) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Reserved IDs**: `REQ-FIL-081` (`.1`–`.4`), `TST-FIL-081` (`.1`–`.4`) | **Localization Parity**: `N/A - 0 string changes` | **Revision**: `Rev 1` (Gate 3 `ATT-10465`)  
**Author**: AI Agent 1 (Lane 1 Author) | **Date**: 2026-12-12

---

## 1. Formal Requirement Specification (`REQ-FIL-081`)
- **Title**: `ATT Fused` GNSS-Outage Stationary ZUPT, Uncorroborated Stale-GNSS Zeroing & Offline Replay Parity (`ATT-10463`) `[Planned]`
- **System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-004`, `SYSREQ-TRK-010`
- **Priority**: High | **Type**: Functional | **Verification Method**: Unit, Integration
- **Implementation**: `KinematicDistanceIntegrator.kt`, `AttFusedHorizontalController.kt`, `AttFusedCarriageCoordinator.kt`

### Normative Clauses
1. **Stationary GNSS-Outage Zero-Velocity Pinning & Kinematic Distance Halt (`REQ-FIL-081.1`)**:
   - Whenever `ATT Fused` carriage classification is `STATIONARY`, no external wheel sensor is freshly moving, and no accepted moving GNSS fix has arrived within `4.0 s`, the horizontal fusion pipeline SHALL apply a Zero-Velocity Update (`0.0 m/s`) within `<= 5.0 s` of entering `STATIONARY`, freeze horizontal position prediction, suppress kinematic distance accumulation (`0.0 m` emitted), arm standstill-resume tracking for clean post-outage covariance re-inflation and catch-up suppression (`REQ-FIL-071.1`, `REQ-FIL-074.1`), and publish `0.0 m/s` speed and `null` pace once upon outage entry regardless of frozen pre-outage speed or rejected coarse (`> 20 m`) GNSS fixes.
2. **Uncorroborated Stale-GNSS Zeroing & Inactivity-Decay ZUPT (`REQ-FIL-081.2`)**:
   - Whenever raw GNSS remains silent beyond `10.0 s` without a freshly moving wheel sensor and without active foot locomotion corroboration (fresh hardware step rate or `<= 4 Hz` throttled accelerometer running footstrikes, explicitly excluding sticky `SmartphoneImuCadenceEstimator.latestCadence`), or when inactivity speed decay reaches `<= 0.1 m/s` without a freshly moving wheel sensor or fresh hardware step / accelerometer running footstrike corroboration, the horizontal fusion pipeline SHALL zero fused speed via ZUPT, halt kinematic distance integration, keep horizontal position prediction frozen through the remaining outage, and publish `0.0 m/s` speed (re-publishing whenever a rejected coarse fix temporarily lifts speed).
3. **Wheel-Tunnel, Brief-Glitch & Active-Locomotion Preservation (`REQ-FIL-081.3`)**:
   - During active wheel-sensor cycling in tunnels, brief `< 4.0 s` moving GNSS dropouts (including `>= 1.15 s` gap flushes), active walking or running underpasses with corroborated fresh hardware step rate or accelerometer running footstrikes, and cold-start states prior to initial motion, `ATT Fused` SHALL preserve uninterrupted kinematic speed and distance integration without spurious ZUPT pinning or premature post-standstill decoupling, while short-circuiting locomotion DSP evaluation whenever wheel motion, stationary pinning, or fresh `<= 10.0 s` GNSS already decides the outage-ZUPT outcome.
4. **Offline Replay Parity, Lock Discipline & Architecture Ceilings (`REQ-FIL-081.4`)**:
   - Pure-JVM offline telemetry replay and live horizontal fusion MUST share the same outage-ZUPT decision policy while preserving the 3-level non-nesting lock hierarchy (`REQ-FIL-064.2`), unit LoC ceilings, public ABIs, and corpus accuracy bounds (`STATIONARY` distance `< 50 m` and total distance `<= 15%` above polyline on `2026-12-11_164256`, plus zero regressions on `#31` and `#47` per `REQ-FIL-074.3`).

### Chesterton's Fence (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Net-new `REQ-FIL-081` refining `REQ-FIL-074.1` (`AttFusedHorizontalController.kt`, `KinematicDistanceIntegrator.kt`), `REQ-FIL-028.3` (`PhoneCarriageMode.STATIONARY`), and `REQ-FIL-071.1`.
2. **Historical Origin & Commit Trace**: `74fd64c7` (`ATT-10010`), `ATT-8890`, `1dbfb8fd` (`ATT-9956`), `ATT-9859`.
3. **Root Reason for Existing Formulation**: `REQ-FIL-074.1` guarded 50-Hz `statByClass` on `speedMps <= 0.25` to preserve `1–2 s` `STATIONARY -> WALKING` exit hysteresis while fresh moving GNSS arrived.
4. **Preservation of Core Invariants**: Preserves `< 4.0 s` fresh-GNSS startup/glitch carry-through and `1.15 s` gap flush (`TST-FIL-074.1`), wheel-active tunnel integration (`#31`), active walking/running underpass carry-through (`#47`), `REQ-FIL-071.1` post-outage covariance re-inflation, `REQ-FIL-064.2` lock ordering, public ABIs, and `0` UI/string/DB edits.

---

## 2. Acceptance Criteria (Given-When-Then)
- **AC-1 (`REQ-FIL-081.1`)**: *Given* `ATT Fused` is tracking with `ekf.speedMps = 1.33 m/s` and raw GNSS drops out while `PhoneCarriageClassifier` transitions to `STATIONARY` (no moving wheel sensor), *When* 50-Hz gyro events continue for `20+` minutes without any GNSS fix, *Then* `ekf.speedMps` is pulled to `0.0 m/s` via ZUPT within `<= 5 s` of entering `STATIONARY`, `onEmitKinematicDistance` emits `0.0 m` during the stationary outage, and no linear distance ramp occurs.
- **AC-2 (`REQ-FIL-081.3`)**: *Given* `2026-12-11_164256.phone_raw.csv.gz` (or an always-on synthetic equivalent) is replayed through `OfflineTelemetryReplayHarness`, *When* evaluating Outage 2 (`3800..5090 s`) and overall `STATIONARY` epochs, *Then* `ATT Fused` distance during `STATIONARY` epochs drops from `2,078 m` to `< 50 m`, and total distance does not exceed polyline distance by `> 15%`.
- **AC-3 (`REQ-FIL-081.2`, `REQ-FIL-081.3`)**: *Given* an active cycling workout with a moving wheel sensor (`#31`, `2026-12-02_060348`) or running workout (`#47`, `2026-12-02_190618`) with brief GNSS dropouts, *When* tested live or replayed, *Then* wheel/running distance integration is unaffected and `REQ-FIL-074.3` corpus accuracy bounds remain green with zero regressions.

---

## 3. Test Specification & Traceability Matrix (`TST-FIL-081`)
| Test ID | Target Suite (`app/src/test/...`) | Verification Scope (`4` `@Tst` Methods) | Maps To |
| :--- | :--- | :--- | :--- |
| `TST-FIL-081.1` | `KinematicDistanceIntegratorTest.kt`, `AttFusedDeviceTest.kt` | Pure-Kotlin `shouldForceOutageZupt()` matrix (both `Boolean` & lazy `inline () -> Boolean` short-circuiting: `4 s` stationary, `10 s` uncorroborated, wheel/locomotion immunity, backward-ts safety); live `AttFusedDevice` `20+` min stationary GNSS outage (`1.33 m/s` + pre/mid-outage coarse `38..95 m` `didZupt` zero-speed re-publish) -> ZUPT `<= 5 s`, `0.0 m` emitted, cold-start zero `postPauseCatchUpSkipFixes` leak, clean post-outage resume (`REQ-FIL-071.1`/`074.1`). | `REQ-FIL-081.1` |
| `TST-FIL-081.2` | `AttFusedDeviceTest.kt` | Uninterrupted `> 15 s` wheel-active tunnel AND `> 15 s` active-running underpass with fresh step/footstrike corroboration (both surviving `triggerDecayTick()` -> `onDecayZeroSpeed()`), `< 4 s` glitch / `1.15 s` gap flush (`TST-FIL-074.1`), vs `> 10 s` uncorroborated stale-GNSS & post-decay sustained `shouldFreezeEkf == true` freeze. | `REQ-FIL-081.2` |
| `TST-FIL-081.3` | `OfflineTelemetryReplayHarnessTest.kt` | Always-on synthetic 21.5-min stationary GNSS outage (`< 5 m` during `STATIONARY`, fresh step / `<= 4 Hz` throttled accelerometer footstrike corroboration explicitly excluding sticky `phoneCadenceEstimator.latestCadence`, `WHEEL` `outageZuptApplied` reset, `shouldFreezeEkf` parity), conditional replay of `2026-12-11_164256.phone_raw.csv.gz` (`STATIONARY < 50 m`, total `<= 1.15 * 4,610.9 m`), and zero regressions on `#31` & `#47`. | `REQ-FIL-081.3` |
| `TST-FIL-081.4` | Contract & Static Suites | LoC ceilings (`KinematicDistanceIntegrator <= 235`, `AttFusedHorizontalController <= 875`, `AttFusedCarriageCoordinator <= 1,500`, `AttFusedDevice` untouched), `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`, `InterfaceSignatureDriftContractTest`, `:app:detekt` (`0` findings), SWE.3 `fusion_ekf.md` sync. | `REQ-FIL-081.4` |
