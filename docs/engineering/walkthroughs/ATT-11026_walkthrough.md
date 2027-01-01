# Stage 5: Verification & Walkthrough — ATT-11026: Standalone Health Connect Resting HR & Overnight Sleep Import

**Ticket**: [ATT-11026](https://atrainingtracker.atlassian.net/browse/ATT-11026) | **Parent Epic**: [ATT-3539](https://atrainingtracker.atlassian.net/browse/ATT-3539) | **Target Release**: `V5.0.0` | **Active Sprint**: `2027-01-01_01_Früh`  
**Branch**: `feature/ATT-11026` (preserved intact for Stage 6 Cold Review) | **Gate 3**: `ATT-11098` (`Erledigt` / `PASS`) | **Author**: Lane 3 Author (`--as agent1`) | **Date**: 2027-01-01  
**Requirements & Tests Promoted to `[Verified]`**: `REQ-PER-031` (`.1`–`.4`) $\leftrightarrow$ `TST-PER-039`, `REQ-HRV-041.6` $\leftrightarrow$ `TST-HRV-041`, `REQ-SET-153.6` $\leftrightarrow$ `TST-SET-153.6`

---

## 1. Implementation Summary (Gate 3 Notes & Invariants)
- **Multi-Signal Health Connect Recovery Importer** (`app/src/main/java/com/atrainingtracker/trainingtracker/cloud/healthconnect/HealthConnectHrvImporter.kt`, `517 <= 520` LoC):
  - Inspects `client.permissionController.getGrantedPermissions()` once, aborts cleanly (`0` writes) on disabled opt-in / `0/3` permissions, and paginates strictly granted types under bounded `MAX_PAGINATION_PAGES = 100` + `visitedTokens` cycle guard (`Gate 3 Note 1`) + `rethrowIfCancellation()` + uniform own-package `dataOrigin` filtering across HRV, Resting HR, and Sleep (`REQ-SET-153.6`).
  - Iterates sorted union of waking `dateIso` across HRV, RHR (`beatsPerMinute > 0`), and DST/midnight-safe nocturnal `SleepSessionRecord` (longest session, daytime naps excluded), storing `rmssdMs = null` when HRV absent and `restingHrBpm = null` (never `0`) when RHR absent.
  - Non-destructively enriches existing Health Connect `OVERNIGHT_WEARABLE` rows with monotonic `timestampMs = maxOf(...)`, unioned `HealthConnect:<packages>` provenance, and legacy `restingHrBpm == 0` normalization (`Gate 3 Note 2`), while skipping non-HealthConnect user-pinned rows.
- **Waking Morning Check Isolation**: Excluded `HrvPosture.OVERNIGHT_WEARABLE` from `HrvReadinessDatabaseManager.hasCompletedMorningCheck()`, `MorningHrvCheckViewModel.selectLatestTodayWellnessEntry()` & `isStandaloneWellnessEntry()`, and `MorningHrvContextTagCoordinator.resolvePriorCarryOver()`.
- **Null-HRV UI & Trend Safety**: Tightened finite positive HRV checks in `HrvReadinessTrendMath.kt`, added multi-package `parseProvenanceBadge()` in `HrvReadinessTrendCard.kt`, guarded null/`> 0`/finite metrics in `MorningHrvHistoryEditDialog.kt`, and added waking-first same-day precedence in `MorningWellnessTrendModel.kt`.
- **Invariants & `SWE.2` Sync**: `0` `strings*.xml` edits (`N/A - 0 UI string changes`), `0` DB schema bumps (`HrvReadiness.db` `DB_VERSION = 4`), `0` new micro-test files (`Rule 8.10.4`), and `IF-SWE-08` synced in `docs/architecture.md` (`v1.0.140`) & `docs/architecture/interfaces.md` (`v1.0.8`).

---

## 2. Verification Matrix & Evidence Links
- **Automated Evidence Bundle**: `docs/engineering/test_evidence/tickets/ATT-11026/` (`evidence_summary.json`, `junit_summary.json`, `manifest.json` generated via `tools/auto_gate.py --write-bundle`).
- **Tier-1 Targeted Unit & Compose Scope (`218/218 PASS`, `0` fail, `0` err, `0` skip, `0` Kotlin warnings on modified files)**:
  - `HealthConnectHrvImporterTest` (`15/15 PASS`, re-run post-LoC tightening alongside `:app:assemblePlayDebug`): covers `0/3` perms, partial Sleep+RHR grant without HRV (`0` unauthorized reads), multi-page cycle guard, Polar Flow Sleep+RHR union-of-dates/DST/midnight/nap-exclusion/idempotency, incremental Sleep->RHR->HRV enrichment & partial-grant monotonicity, user-pinned protection, and own-package `SleepSessionRecord` echo-loop exclusion (`Gate 3 Note 3`).
  - `HrvReadinessDatabaseManagerTest` (`18/18 PASS`): `hasCompletedMorningCheck_excludesOvernightWearableImports_tstPer039_3` + schema/isolation regression.
  - `MorningHrvSleepViewModelTest` (`16/16 PASS`), `MorningHrvAutoSaveAndWellnessDecouplingTest` (`19/19 PASS`), `MorningHrvStructuredTagsViewModelTest` (`5/5 PASS`): `testTodayOvernightWearableRow_excludedFromHydrationAndPreservesExternalSleepPrefillEchoGuard_tstHrv041_tstSet153_6` + prior-day carry-over isolation.
  - `HrvReadinessCalculatorTest` (`7/7 PASS`), `HrvReadinessTrendMathTest` (`26/26 PASS`), `MorningWellnessTrendProjectorTest` (`9/9 PASS`), `AthleteProfileViewModelHrvTest` (`20/20 PASS`), `HealthConnectMorningCheckExporterTest` (`5/5 PASS`): null/`0.0`/`NaN` omission, multi-package provenance badge, waking-first wellness precedence, echo-loop export guard.
  - Canonical `createComposeRule()` UI suites: `MorningHrvHistoryEditDialogTest` (`14/14 PASS`, incl. `overnightWearableNullHrvAndLegacyZeroRhrRows_renderCleanlyWithoutZeroMsZeroBpmOrNan_tstPer039_4` + `de`/`pl` `360.dp @ 1.3x` checks), `HrvReadinessTrendCardTest` (`2/2 PASS`), plus `database.hrv.*` (`62/62 PASS` across remaining 6 DB/RR/codec suites).

---

## 3. Live `emulator-5554` & `Rule 8.5` Visual Verification (`read_file` Audited)
- Deployed `:app:assemblePlayDebug` (`app-play-debug.apk`) to `emulator-5554` (`Pixel_8_Android_15`, inside `device_testing/agent_emulator.py exec --ensure`), verified seeded Polar Flow `OVERNIGHT_WEARABLE` (`rmssdMs = null`, `restingHrBpm = 51`, `Sleep: 7h 30m (23:00 – 06:30)`) + waking `SUPINE` ECG row live across **Fitness & Physiology -> HRV & Readiness** and **Wellness** tabs (`CRASH_OUTPUT=[]`, original emulator DB restored on exit).
- **Screenshots Audited via `read_file` (all `<= 720px`, `<= 250 KB`, distinct MD5 hashes, zero `0 ms`/`0 bpm`/`NaN`/clipping)**:
  - [ATT-11026_overnight_null_hrv_history_en.png](img/ATT-11026_overnight_null_hrv_history_en.png) (`720x528`, `116 KB`): Compose render of RHR+Sleep, Sleep-only, legacy `0`/`NaN` `Overnight Wearable` rows & `Wellness-only entry` header.
  - [ATT-11026_emulator_athlete_profile_hrv.png](img/ATT-11026_emulator_athlete_profile_hrv.png) (`720x1600`, `199 KB`): Live `emulator-5554` HRV Readiness Trend (shows only `Supine`, omitting null-HRV `Overnight Wearable`) + Morning HRV History (`ln(rMSSD): -- | rMSSD: -- | HR: 51 bpm`, `Sleep: 7h 30m`).
  - [ATT-11026_emulator_athlete_profile_wellness.png](img/ATT-11026_emulator_athlete_profile_wellness.png) (`720x1600`, `141 KB`): Live `emulator-5554` Morning Wellness card plotting `Fri, 1 Jan` Polar Flow `7.5h` sleep bar alongside prior waking day.
