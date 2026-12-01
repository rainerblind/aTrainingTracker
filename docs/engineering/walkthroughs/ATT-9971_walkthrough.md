# Stage 5 Walkthrough - ATT-9971: Morning Check Bedtime & Wake-up Sleep Input

**Ticket**: [ATT-9971](https://atrainingtracker.atlassian.net/browse/ATT-9971) | **Parent Epic**: [ATT-3539](https://atrainingtracker.atlassian.net/browse/ATT-3539) (*HRV Readiness & Analytics*)  
**Target Release**: `V5.0.0` | **Active Sprint**: `2026-12-01_01_Früh` | **Branch**: `feature/ATT-9971`  
**Requirement Mapping**: `REQ-HRV-055` (`[Verified]`) | **Test Mapping**: `TST-HRV-055` (`[Verified]`) | **Author**: AI Agent 1 | **Date**: 2026-12-01

---

## 1. Summary of Implemented Changes
1. **Sleep Math & Mode Enum**: Added `SleepInputMode.kt` (`BEDTIME_AND_WAKE` default, `DURATION_SLIDER` legacy) and pure-JVM `SleepScheduleMath.kt` (`Math.floorMod` wrap-around, `bed==wake -> 0` / `"0h 00m"`, `23:58 -> 00:00` rounding, smart-default cutoff & `1..840` min fallback, formatters).
2. **SQLite v4 Migration & Cursor Symmetry**: Upgraded `HrvReadinessDbHelper` (`DB_VERSION = 4`, nullable `sleep_bedtime_min`/`sleep_wake_min` symmetrically in `onCreate` & `onUpgrade`), updated `HrvReadinessEntry` (`toContentValues`/`fromCursor`/`fromCursorBatch`), `HrvReadinessRepository#getEntriesForDateIso`, and `DatabaseSchemaRegistryHrvTest` (v1..v4 supported, v5 rejected).
3. **Health Connect & DataStore**: Added `HealthConnectSleepSession` & `HealthConnectManager.getLastNightSleepSession()` (delegating `getLastNightSleepDurationMinutes()`). Persisted `sleepInputMode` in `TuningConfig` and independent `lastSleepTimesFlow`/`saveLastSleepTimes` unclobbered by `saveTuningConfig`.
4. **ViewModel Precedence & Decoupling**: Extracted `MorningHrvSleepCoordinator.kt` for Detekt hygiene and wired `MorningHrvCheckViewModel` (`@JvmOverloads`, injectable `ioDispatcher`, `localTimeProvider`, `localDateProvider`) enforcing `Manual Edit > Hydrated Entry > HC Prefill > Smart Default`, gating bedtime/wake smart defaults strictly on `SleepInputMode.BEDTIME_AND_WAKE` (preserving/restoring `SleepScheduleMath.DEFAULT_SLEEP_DURATION_MIN = 450` in `DURATION_SLIDER` mode across both flow emission orders), non-binding hydration on pre-existing HRV-bearing rows (`rmssdMs != null`), structured `withContext(ioDispatcher)` DataStore save outside `persistenceMutex` inside `withContext(NonCancellable)`, and explicit nulling of `sleepBedtimeMin`/`sleepWakeMin` when in `DURATION_SLIDER` or sleep disabled.
5. **Material 3 UI & 9-Locale Parity**: Built `MorningHrvSleepComponents.kt` (`-5m`/`[ HH:MM ]`/`+5m` steppers, Material 3 `TimePicker` inside `AppModalBottomSheet`, `HrvSleepSummaryRow`), wired unified clamped `180..720` header+slider fallback with `Locale.getDefault()` guard in `MorningHrvContextComponents.kt`, subordinate `TuningSegmentedButtonRow` in `MorningCheckSection.kt`, summary range display in `MorningHrvCheckScreen.kt` (`1,469` LoC <= `1,475`) and `AthleteProfileScreen.kt` (`1,858` LoC <= `1,860`), and 11 keys across all 9 `values*/strings_hrv.xml` locales.

## 2. Automated Verification (`160/160` Targeted + Bounce 1/5 Regression PASS, `0` Detekt Issues)
| Suite | Scope | Result |
| :--- | :--- | :---: |
| `SleepScheduleMathTest` | Wrap-around, `bed==wake->0`, `23:58->00:00`, cutoff/14h guard, formatters (`TST-HRV-055.1`) | **5/5 PASS** |
| `HrvReadinessDatabaseManagerTest` / `EntryTest` / `SchemaRegistry*` | v1/v2/v3→v4 migration parity, `Rule 20` cursor symmetry, registry v4/v5 (`TST-HRV-055.2`) | **28/28 PASS** |
| `HealthConnectSyncTest` / `MorningHrvSleepViewModelTest` (`7/7`) / `CheckVM` / `AutoSave` | HC prefill, precedence, `DURATION_SLIDER` `450m` guard (both flow orders), structured `saveStandaloneWellness` persistence, HRV-row non-binding (`TST-HRV-055.3`) | **54/54 PASS** |
| `MorningHrvSleepUiTest` / `CheckScreenTest` / `AutoSaveScreenTest` / `CutoffTest` | Steppers, `AppModalBottomSheet` `TimePicker`, clamped slider header+thumb (`3h 00m`), range summary, `360dp` `de`/`pl` @ `1.3x` (`TST-HRV-055.4`) | **43/43 PASS** |
| `TranslationParityTest` / `ArchitectureConformance` / `ChipRowWrappingAudit` | 9/9 l10n parity, LoC caps, zero `FilterChip`/wrapping regressions (`TST-HRV-055.5`) | **30/30 PASS** |
| `:app:detekt` | Zero unbaselined static analysis issues across all modified/new files | **PASS (0)** |

## 3. Live `emulator-5554` & `Rule 8.5` Visual Inspection Evidence
* **Live Emulator (`emulator-5554`, `com.atrainingtracker.debug`, `CRASH_LOG_LEN=0`)**: Installed debug APK, toggled *Morning Sleep & Wellness* in *Expert Settings → Morning Checks & Wellness*, verified live `03:28 → 03:30` smart default in scrolled *Morning HRV Check*, opened & confirmed `AppModalBottomSheet` 24h Material 3 `TimePicker`, stepped `+5m`, and saved Morning Wellness with zero crashes.
* **Visually Inspected PNGs (`read_file`, 4-point `Rule 8.5` checklist — zero overlap, zero clipping, zero mid-word wrapping)**:
  * Live emulator: `docs/engineering/walkthroughs/img/ATT-9971_emu_settings.png`, `docs/engineering/walkthroughs/img/ATT-9971_emu_morning_check.png`, `docs/engineering/walkthroughs/img/ATT-9971_emu_time_picker.png`
  * Robolectric Light/Dark & `360dp` `de`/`pl` @ `1.3x`: `docs/engineering/walkthroughs/img/ATT-9971_sleep_summary_light_dark.png`, `docs/engineering/walkthroughs/img/ATT-9971_stress_de_360dp.png`, `docs/engineering/walkthroughs/img/ATT-9971_stress_pl_360dp.png`

## 4. Living Docs, Evidence Bundle & Handoff
* Rebased onto `sprint/2026-12-01_01_Früh`, healed Stage 6 Bounce 1/5 (Findings 1 & 2), and synced `REQ-HRV-055` (`DOC-REQ-PERIODS` `v1.0.71`), `TST-HRV-055` (`DOC-TST-PERIODS` `v1.0.79`), `docs/architecture.md` (`v1.0.73`), and master indexes.
* Evidence bundle generated via `tools/auto_gate.py --ticket ATT-9971 --tier tier-a --base sprint/2026-12-01_01_Früh --write-bundle --advance-jira` under `docs/engineering/test_evidence/tickets/ATT-9971/`.
* Branch `feature/ATT-9971` preserved intact (not squash-merged) for Stage 6 Cold Final Review Pass 2 (`Final Review (Agent)`).
