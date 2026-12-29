# Stage 3 Implementation Plan: `ATT-9854`

**Ticket**: `ATT-9854` (`1 SP`, `tier-a`, Bug, `severity-minor`) | **Requirements**: `REQ-FIL-063` | **Tests**: `TST-FIL-063` | **Base**: `sprint/2026-11-29_01_Früh` (`cb555328`) | **Target Release**: `V5.0.0`

## 1. SWE.2 / SWE.3 Architectural Decomposition & LoC Budgets (`Rule 8.8`, `REQ-PRO-114`, `REQ-PRO-129.2`)
All production edits are strictly confined to `AltitudeAndSlopeDevice_ATTFused.kt` under existing `@Synchronized` lock discipline (`0` new classes, `0` public ABI changes):
1. **Tracking-Gated Grace Clock Seeding (`handlePressureMeasurement`, `:292-297`)**: Wrap `mFirstBaroTimestampMs` / `mStartupGraceStartTimestampMs` updates in `if (TrainingApplication.isTracking())` so indoor `READY` waits never burn `STARTUP_REFERENCE_GRACE_MS` (`5_000L`).
2. **Pre-Publish Reference Anchoring (`ingestFilteredBaroAltitude`, `:376-377`, & `checkReferenceAltitudeFromSensors`, `:440-486`)**:
   - Add `maxRefTimestampMs: Long = Long.MAX_VALUE` to `private fun checkReferenceAltitudeFromSensors(nowMs: Long, maxRefTimestampMs: Long = Long.MAX_VALUE)` and guard DEM (`:447`) and GPS (`:476`) reads with `&& sensor.lastUpdateTimestamp <= maxRefTimestampMs`.
   - In `ingestFilteredBaroAltitude()`, right after `ekf.updateBarometer(...)` and before `publishAltitudeAndMetrics()`:
     ```kotlin
     if (ekf.is3StateMode && !ekf.hasReferenceAnchor) {
         checkReferenceAltitudeFromSensors(timestampMs, maxRefTimestampMs = timestampMs)
     }
     ```
3. **Pre-Tracking Suppression Helpers (`shouldDeferGpsForStartupDemGrace` `:488-494` & new `shouldDeferUnanchoredPublication` replacing `:534-540`)**:
   - In `shouldDeferGpsForStartupDemGrace(nowMs)`: add `if (!TrainingApplication.isTracking()) return true` after `!isEffectiveDem || ekf.hasReferenceAnchor || mLastDemUpdateTimestampMs > 0L`.
   - Extract `private fun shouldDeferUnanchoredPublication(nowMs: Long): Boolean`:
     ```kotlin
     private fun shouldDeferUnanchoredPublication(nowMs: Long): Boolean {
         if (!ekf.is3StateMode || ekf.hasReferenceAnchor) return false
         if (!TrainingApplication.isTracking()) return true
         if (mFirstBaroTimestampMs < 0L) {
             mFirstBaroTimestampMs = if (mStartupGraceStartTimestampMs >= 0L) mStartupGraceStartTimestampMs else nowMs
         }
         if (mStartupGraceStartTimestampMs < 0L) mStartupGraceStartTimestampMs = mFirstBaroTimestampMs
         return (nowMs - mFirstBaroTimestampMs) in 0L until STARTUP_REFERENCE_GRACE_MS
     }
     ```
4. **Workout Boundary Reset (`onAccumulatorsReset()`, `MyDevice.java:74`)**: Override `@Synchronized protected override fun onAccumulatorsReset()` (+ `@VisibleForTesting internal fun resetAccumulatorsForTest()`) to call `resetAscentDescentAnchor()` and, if `ekf.is3StateMode && !ekf.hasReferenceAnchor`, reset `mFirstBaroTimestampMs = -1L`, `mStartupGraceStartTimestampMs = -1L`, and clear non-null `mAltitudeSensor?.newValue(null)`.
5. **SWE.3 Detailed Design Maintenance (`REQ-PRO-114`)**: Update `docs/architecture/detailed_design/fusion_ekf.md` (`v1.0.4 -> v1.0.5`) with updated `AltitudeAndSlopeDevice_ATTFused.kt` LoC, pre-tracking suppression + pre-publish reference anchoring, and `REQ-FIL-063` / `TST-FIL-063` traceability.

| Target Production File | Role / Key Symbols | Current -> Target LoC Budget |
| :--- | :--- | :---: |
| `AltitudeAndSlopeDevice_ATTFused.kt` (`banalservice/devices/`) | `handlePressureMeasurement()`, `ingestFilteredBaroAltitude()`, `checkReferenceAltitudeFromSensors()`, `shouldDeferGpsForStartupDemGrace()`, `shouldDeferUnanchoredPublication()`, `onAccumulatorsReset()` | `587 -> <= 630 / 1,500` |

- **Explicitly Untouched**: `KinematicAltitudeSlopeEkf.kt`, `MySensorManager.java`, `AttFusedAltitudePreferences.kt`, `OfflineTelemetryReplayHarness.kt`, `TrackerService.java`, SQLite schemas, UI, and `strings*.xml` (`0` edits; non-UI ticket).

## 2. Atomic Implementation Steps (Execute Strictly After Gate 3 `PASS`)
1. **Step 1 — Verify Gate 3 Sign-Off (`Rule 4.1`)**: Run `python3 /home/rainer/AndroidStudioProjects/aTrainingTracker/tools/jira_util.py check-gate <IMPL_PLAN_SUBTASK_KEY>` and confirm exit `0` (`GATE_PASSED`) before modifying any file under `app/src/`.
2. **Step 2 — Apply Surgical Guardrails in `AltitudeAndSlopeDevice_ATTFused.kt` (`REQ-FIL-063.1`–`.3`)**:
   - Implement Sections 1.1–1.4 cleanly (`<= 120` chars/line, low cyclomatic complexity, `wc -l <= 630 / 1,500`).
3. **Step 3 — Author `TST-FIL-063.1` & `TST-FIL-063.2` Unit Tests in `AltitudeAndSlopeDevice_ATTFusedTest.kt`**:
   - Add `testIndoorPreStartWait_suppressesRawIsaPreservesFreshTrackingGraceAndReset_tstFil063_1` (covers `> 10 s` indoor `READY` `312.94 m` suppression, DEM `438.0 m` anchor before Start surviving `onAccumulatorsReset()`, fresh `5 s` tracking grace & offline fallback when starting before DEM, and post-offline `onAccumulatorsReset()` cleanup).
   - Add `testPrePublishDemAnchoringInBaroCallbackAndTwoStateParity_tstFil063_2` (covers pre-populated DEM anchoring directly inside `handlePressureMeasurement()` before `calculateMetrics()`, `READY` `DEM+GPS` cold GPS deferral, and 2-State immediate publication in both `READY` & `TRACKING`), keeping helper methods `<= 45` lines and lines `<= 120` chars.
4. **Step 4 — Synchronize SWE.3 Detailed Design & Verify (`REQ-FIL-063.3`)**:
   - Update `docs/architecture/detailed_design/fusion_ekf.md` (`v1.0.4 -> v1.0.5`).
   - Run targeted tests, `:app:detekt`, `tools/auto_gate.py --ticket ATT-9854 --tier tier-a --base-ref sprint/2026-11-29_01_Früh --write-bundle`, promote `REQ-FIL-063`/`TST-FIL-063` to `[Verified]`, run `verify_requirement_governance.py --sync-indexes`, author `ATT-9854_walkthrough.md`, and advance to `Final Review (Agent)` (leaving `feature/ATT-9854` unmerged for Stage 6 Cold Review).

## 3. Invariants, Verification Commands & Rollback
- **Invariants**: 2-State immediate `0 ms` publication (`READY` & `TRACKING`); active-tracking `>= 5 s` offline 3-State fallback (`tstFil040_3`); `5 s` startup DEM-over-GPS grace & cached GPS fallback (`tstFil058_1`/`2`); `0 ms` `reanchorOnResume()` (`TST_STB_025_3`); `0.0 m` bogus descent (`tstFil022_3`); unchanged public `@JvmOverloads` ABI & `@Synchronized` lock discipline; `AltitudeAndSlopeDevice_ATTFused.kt <= 630 / 1,500` LoC; `0` new Detekt/compiler warnings; `0` UI/string/DB edits.
- **Stage 4/5 Verification Commands** (`--verify-warm`, NEVER `--rerun-tasks`):
  - `python3 tools/parallel_sprint_lock.py --verify-warm --ref feature/ATT-9854 -- ./gradlew -Pkotlin.daemon.jvmargs=-Xmx3072m -Dorg.gradle.jvmargs=-Xmx4096m :app:testDebugUnitTest --rerun --tests "*AltitudeAndSlopeDevice_ATTFusedTest*" --tests "*KinematicAltitudeSlopeEkfTest*" --tests "*BarometricBucketDispersionTest*" --tests "*OfflineTelemetryReplayHarnessTest*" --tests "*ArchitectureConformanceContractTest*" --tests "*InterfaceSignatureDriftContractTest*" --tests "*DetailedDesignParityContractTest*"`
  - `python3 tools/auto_gate.py --ticket ATT-9854 --tier tier-a --base-ref sprint/2026-11-29_01_Früh --write-bundle --advance-jira`
- **Rollback**: Single atomic `git revert` on `feature/ATT-9854`; zero DB migration or UI rollback risk.
