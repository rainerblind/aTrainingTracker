# Stage 3 Implementation Plan: ATT-9785 - Defer GPS Reference Altitude Fallback During Startup DEM Grace

**Ticket**: [ATT-9785](https://rainerblind.atlassian.net/browse/ATT-9785) | **Parent Epic**: [ATT-166](https://rainerblind.atlassian.net/browse/ATT-166)  
**Target Release**: `V5.0.0` | **Risk Tier**: `tier-a` (`1 SP`) | **Branch**: `feature/ATT-9785` | **Date**: 2026-11-27  
**Traceability**: `REQ-FIL-058` (`req_tracking_cockpit_part3.md` `v1.0.92`) $\leftrightarrow$ `TST-FIL-058` (`tst_tracking_cockpit_part2.md` `v1.0.99`)

---

## 1. Architecture & Exact Guard Design (`AltitudeAndSlopeDevice_ATTFused.kt` Only)
1. **State Field (`+1` LoC, reset in `shutDown()` `+1` LoC)**:
   - Add `private var mStartupGraceStartTimestampMs: Long = -1L` beside `mFirstBaroTimestampMs` (`line 106`).
   - Reset `mStartupGraceStartTimestampMs = -1L` in `shutDown()` (`line 214`).
   - In `handlePressureMeasurement()` (`line 290`), when updating `mFirstBaroTimestampMs`, also keep `mStartupGraceStartTimestampMs` synced to the earlier startup timestamp:
     ```kotlin
     if (mStartupGraceStartTimestampMs < 0L || timestampMs < mStartupGraceStartTimestampMs) {
         mStartupGraceStartTimestampMs = timestampMs
     }
     ```
2. **Pure Single-Responsibility Helper (`+7` LoC, complexity `7 <= 15`, max line `108 <= 120` chars)**:
   ```kotlin
   private fun shouldDeferGpsForStartupDemGrace(nowMs: Long): Boolean {
       if (!isEffectiveDem || ekf.hasReferenceAnchor || mLastDemUpdateTimestampMs > 0L) return false
       if (mStartupGraceStartTimestampMs < 0L) {
           mStartupGraceStartTimestampMs = if (mFirstBaroTimestampMs >= 0L) mFirstBaroTimestampMs else nowMs
       }
       return (nowMs - mStartupGraceStartTimestampMs) in 0L until STARTUP_REFERENCE_GRACE_MS
   }
   ```
3. **`checkReferenceAltitudeFromSensors(nowMs)` Updates (`lines 451, 457`, `+2` LoC)**:
   - Fix line 451 unpopulated-DEM guard (`<= 120` chars):
     ```kotlin
     } else if (demSensor != null &&
         demSensor.lastUpdateTimestamp > 0L &&
         (nowMs - demSensor.lastUpdateTimestamp) in 0L..DEM_STALENESS_THRESHOLD_MS
     ) {
     ```
   - Guard line 457 GPS fallback (`<= 120` chars):
     ```kotlin
     if (isEffectiveGps && !demConsumed && !shouldDeferGpsForStartupDemGrace(nowMs)) {
     ```
   - Because `mLastGpsUpdateTimestampMs` is untouched while deferred, the first tick at `nowMs - mStartupGraceStartTimestampMs >= STARTUP_REFERENCE_GRACE_MS` immediately ingests any cached GPS fix (`lastUpdateTimestamp > 0L`).
4. **LoC & Detekt Accounting**:
   - `AltitudeAndSlopeDevice_ATTFused.kt`: `571 -> ~585 / 1,500` LoC (`+14` LoC; `checkReferenceAltitudeFromSensors` `46 <= 60` lines, complexity `12 <= 15`, every added/modified line `<= 120` chars, `0` new Detekt findings).

---

## 2. Atomic Implementation & Verification Steps (Post-Gate 3 PASS Only)
1. **Rule 4.1 Gate Check**: Run `python3 tools/jira_util.py check-gate <IMPL_PLAN_SUBTASK_KEY>` and confirm `GATE_PASSED` (`exit 0`).
2. **Production Edit**: Apply Section 1 edits strictly to `AltitudeAndSlopeDevice_ATTFused.kt`; confirm `wc -l <= 1,500` and all diff lines `<= 120` chars.
3. **Unit Tests (`AltitudeAndSlopeDevice_ATTFusedTest.kt`)**: Add `TST-FIL-058.1` and `TST-FIL-058.2` using concise private helpers (`<= 45` lines/method, complexity `<= 10`, nesting `<= 2`, `0` destructuring `> 3`, every line `<= 120` chars).
4. **Verification (via `parallel_sprint_lock.py --verify-warm`)**:
   - `:app:testDebugUnitTest --rerun` across `AltitudeAndSlopeDevice_ATTFusedTest`, `KinematicAltitudeSlopeEkfTest`, `BarometricBucketDispersionTest`, `OfflineTelemetryReplayHarnessTest`, `ArchitectureConformanceContractTest`, `InterfaceSignatureDriftContractTest`.
   - `:app:detekt` diff audit confirming `0` new Detekt findings across both touched files (main + test).
   - `:app:assembleDebug` + live `emulator-5554` smoke (`agent_emulator.py exec --ensure`, `0` crashes, screenshot `ATT-9785_emulator_smoke.png` verified via `read_file`).
   - Promote `REQ-FIL-058`/`TST-FIL-058` to `[Verified]`, run `verify_requirement_governance.py --sync-indexes`, author `ATT-9785_walkthrough.md` (`<= 60` lines), run `auto_gate.py --ticket ATT-9785 --tier tier-a --base-ref sprint/2026-11-27_02_Spät --write-bundle`, commit evidence bundle, post gate report, and advance to `Final Review (Agent)` (leaving `feature/ATT-9785` unmerged for Stage 6 Cold Review).

---

## 3. Risks & Mitigations
- **Backward wall-clock jump (NTP)**: `in 0L until STARTUP_REFERENCE_GRACE_MS` returns `false` if `nowMs < mStartupGraceStartTimestampMs`, preventing infinite deferral.
- **Mid-workout stale DEM (`> 15 s`)**: Both `ekf.hasReferenceAnchor == true` and `mLastDemUpdateTimestampMs > 0L` short-circuit `shouldDeferGpsForStartupDemGrace()` to `false`, preserving mid-workout GPS fallback unchanged.
- **Mid-workout crash recovery (`reanchorOnResume()`)**: Sets `ekf.hasReferenceAnchor = true`, bypassing startup grace immediately.
