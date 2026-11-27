# Stage 5 Walkthrough & Verification: ATT-9785 - Defer GPS Reference Altitude Fallback During Startup DEM Grace

**Ticket**: [ATT-9785](https://rainerblind.atlassian.net/browse/ATT-9785) | **Gate 3**: [ATT-9823](https://rainerblind.atlassian.net/browse/ATT-9823) (`Erledigt`) | **Parent Epic**: [ATT-166](https://rainerblind.atlassian.net/browse/ATT-166) (*Sensor Filtering & Fusion*)  
**Target Release**: `V5.0.0` | **Active Sprint**: `2026-11-27_02_Spät` | **Branch**: `feature/ATT-9785` | **Date**: 2026-11-27  
**Requirements & Tests**: `REQ-FIL-058` (`req_tracking_cockpit_part3.md` `v1.0.93`) $\leftrightarrow$ `TST-FIL-058` (`tst_tracking_cockpit_part2.md` `v1.0.100`) -> **`[Verified]`**  
**Code Commit**: `7fcd3156` | **Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-9785/`](../test_evidence/tickets/ATT-9785/)

---

## 1. Implementation Summary
1. **`AltitudeAndSlopeDevice_ATTFused.kt` (`571 -> 587 / 1,500` LoC, max edited line `<= 118 <= 120`, `@JvmOverloads` ABI unchanged, `0` new Detekt findings across main & test)**:
   - Added `mStartupGraceStartTimestampMs: Long = -1L` (synced to earlier of `mFirstBaroTimestampMs` or first unanchored DEM wait `nowMs`, reset to `-1L` in `shutDown()`).
   - Added pure single-responsibility helper `shouldDeferGpsForStartupDemGrace(nowMs)` returning `true` while `isEffectiveDem && !ekf.hasReferenceAnchor && mLastDemUpdateTimestampMs == 0L && (nowMs - mStartupGraceStartTimestampMs) in 0L until STARTUP_REFERENCE_GRACE_MS` (`5_000L`), leaving `mLastGpsUpdateTimestampMs` unadvanced during deferral so any cached GPS fix is consumed immediately upon grace expiry.
   - Hardened `checkReferenceAltitudeFromSensors()` line 451 fresh-DEM staleness check with `demSensor.lastUpdateTimestamp > 0L && (nowMs - demSensor.lastUpdateTimestamp) in 0L..DEM_STALENESS_THRESHOLD_MS` so unpopulated `0L` DEM sensors cannot starve post-grace GPS fallback.
   - Zero edits to `KinematicAltitudeSlopeEkf.kt`, `AttFusedAltitudePreferences.kt`, `SpeedAndLocationDevice_ATTFused.kt`, UI, DB, or `strings*.xml`.
2. **Unit Tests (`AltitudeAndSlopeDevice_ATTFusedTest.kt`, `0` new Detekt findings)**:
   - Added `TST-FIL-058.1` (`testStartupDemGrace_defersGpsUntilDemAnchorsWithoutPhantomDescent_tstFil058_1` — both baro-first and GPS-before-baro) and `TST-FIL-058.2` (`testStartupDemGrace_fallsBackToGpsAfterGraceAndAnchorsImmediatelyWhenDemDisabled_tstFil058_2` — post-grace cached GPS fallback with unpopulated `0L` DEM, `shutDown()` restart parity, Gate 3 `reanchorOnResume(438.0)` `0 ms` watchpoint, and GPS-only immediate anchoring).

---

## 2. Tier-1 Targeted Verification Matrix (`93/93` PASS, `0` failed, `0` skipped)
*Scope: Tier-1 incremental `--rerun` across 6 dependent/contract suites (SHA-256 manifest in `docs/engineering/test_evidence/tickets/ATT-9785/`); `:app:detekt` confirmed **`0` new findings** across both touched files (`AltitudeAndSlopeDevice_ATTFused.kt`, `AltitudeAndSlopeDevice_ATTFusedTest.kt`).*

| Test Suite (`app/src/test/...`) | Count | Result | Verified `TST-FIL-058` Scope |
| :--- | :---: | :---: | :--- |
| `AltitudeAndSlopeDevice_ATTFusedTest` | `29/29` | **PASS** | `TST-FIL-058.1`/`.2` startup DEM grace, GPS fallback, `0L` DEM guard, `shutDown()`, `reanchorOnResume()`, GPS-only + all legacy suites |
| `KinematicAltitudeSlopeEkfTest` | `21/21` | **PASS** | 2-state / 3-state anchoring & DEM/GPS variance parity |
| `BarometricBucketDispersionTest` | `5/5` | **PASS** | 1-Hz barometric bucketing & dispersion variance parity |
| `OfflineTelemetryReplayHarnessTest` | `24/24` | **PASS** | Archived Pixel 10 end-to-end replay parity |
| `ArchitectureConformanceContractTest` | `11/11` | **PASS** | `AltitudeAndSlopeDevice_ATTFused.kt = 587 / 1,500` LoC ceiling |
| `InterfaceSignatureDriftContractTest` | `3/3` | **PASS** | `@JvmOverloads` constructor & public ABI invariance |

---

## 3. Emulator Smoke, Governance & Scope Invariants
- **Emulator Verification (`Rule 7.6` / `Rule 8.5`)**: Installed `:app:assembleDebug` APK on `emulator-5554` inside `agent_emulator.py exec --ensure`, cold-launched `com.atrainingtracker.debug/...MainActivityWithNavigation` (`0` crashes in `logcat -b crash -d`), and visually verified [`img/ATT-9785_emulator_smoke.png`](img/ATT-9785_emulator_smoke.png) via `read_file`.
- **UI Consistency**: `No UI changes.` | **Localization Parity**: `N/A - 0 string changes`.
- **Governance & Hygiene**: `verify_requirement_governance.py --sync-indexes` exit `0`; `feature/ATT-9785` preserved intact for Stage 6 Cold Review (no premature `--merge-ticket`).
