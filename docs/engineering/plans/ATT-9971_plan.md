# Stage 3: Implementation Plan - ATT-9971: Morning Check Bedtime & Wake-up Sleep Input

**Ticket**: [ATT-9971](https://atrainingtracker.atlassian.net/browse/ATT-9971) | **Parent Epic**: [ATT-3539](https://atrainingtracker.atlassian.net/browse/ATT-3539) (*HRV Readiness & Analytics*)  
**Target Release**: `V5.0.0` | **Active Sprint**: `2026-11-30_03_Nacht` | **Branch**: `feature/ATT-9971`  
**Requirement Mapping**: `REQ-HRV-055` | **Test Mapping**: `TST-HRV-055` | **Author**: AI Agent 1 | **Date**: 2026-12-01 (Rev 2)

---

## 1. Problem Description & Background
Replace mental sleep-duration subtraction in Morning Check with default **Bedtime & Wake-up** entry (`-5m`/`[ HH:MM ]`/`+5m` steppers + Material 3 `TimePicker` in `AppModalBottomSheet` + smart defaults + Health Connect prefill) persisted via non-destructive `HrvReadiness.db` v3→v4 migration, while preserving the 3h–12h **Duration Slider** via a subordinate toggle in *Settings → Morning Checks & Wellness*.  
**Upgrade-Path Behavior (`coding_standards.md §5.6`)**: Existing `HrvReadiness.db` rows upgrade transparently (`sleep_bedtime_min = NULL`, `sleep_wake_min = NULL`, `sleep_duration_min` intact). Existing users default to `BEDTIME_AND_WAKE` (ATT-9971 AC 1; initial bedtime `23:00` / fallback wake `06:30`) and can switch back to `DURATION_SLIDER` anytime in *Morning Checks & Wellness*.

## 2. Traceability & Requirements Mapping
* **Requirement**: `REQ-HRV-055` (`.1`–`.5`) — *Morning Check Sleep Duration via Bedtime & Wake-up Time with Smart Defaults & SQLite v4 Persistence*
* **Test Mapping**: `TST-HRV-055` (`.1`–`.5`) — *Sleep Math, SQLite v4 Migration & Cursor Symmetry, HC/ViewModel Precedence & Settings, Compose `AppModalBottomSheet`/Stress-Locale UI & 9-Locale Parity*

## 3. System Invariants & Preserved Behavior
1. **Backwards-Compatible SQLite v4 & `.attbackup` Parity**: Nullable `ALTER TABLE ADD COLUMN` preserves v1–v3 rows; `onCreate == onUpgrade`; `DatabaseSchemaRegistry` references `HrvReadinessDbHelper.DB_VERSION` directly (`Rule 62`).
2. **Symmetric DTO Mapping (`Rule 20`) & Canonical Duration**: `toContentValues()`, `fromCursor()`, `fromCursorBatch()` map `sleepBedtimeMin`/`sleepWakeMin` symmetrically; `sleepDurationMin` remains canonical.
3. **ViewModel Concurrency, Precedence & Legacy Test Safety**: Strict precedence **`Manual Edit > Hydrated Entry > HC Prefill > Smart Default`**; independent `tuningConfigFlow` collection (preserving `MorningHrvCheckViewModelTest:468` relaxed mock) + one-shot/guarded `lastSleepTimesFlow` (zero `saveLastSleepTimes` feedback loop); today-entry hydration NEVER binds `savedWellnessEntryId` to a pre-existing HRV-bearing row (`rmssdMs != null`, protecting `MorningHrvAutoSaveAndWellnessDecouplingTest` discard `size == 2`); `@JvmOverloads` preserves reflective `AndroidViewModelFactory` (`§3.5`).
4. **Monolith & Layering Ceilings**: Zero direct DB refs in UI; `MorningHrvCheckScreen.kt <= 1,500`, `TuningPreferencesDataStore.kt <= 2,410`, `AthleteProfileScreen.kt <= 1,975`.

## 4. Proposed Architectural Changes & Target LoC Budgets
* **Living Detailed Design Impact (`docs/architecture/detailed_design/`)**: `None` (`HrvReadinessDatabaseManager` is outside the 6 SWE.3 core docs; `docs/architecture.md` SWE.2 updated in Step 7).

| File | Current LoC | Budget / Cap | Action |
| :--- | :---: | :---: | :--- |
| `settings/SleepInputMode.kt` | `0` | `<= 40` | Create enum (`BEDTIME_AND_WAKE`, `DURATION_SLIDER`) |
| `ui/hrv/SleepScheduleMath.kt` | `0` | `<= 160` | Pure-JVM `Math.floorMod` wrap-around (`bed==wake → 0` / `"0h 00m"`), `23:58→00:00` rounding, smart fallback (`1..840`), formatters |
| `ui/hrv/MorningHrvSleepComponents.kt` | `0` | `<= 390` | Steppers, M3 `TimePicker` in `AppModalBottomSheet`, `HrvSleepSummaryRow`, Light/Dark/AMOLED previews |
| `database/hrv/HrvReadinessDatabaseManager.kt` | `607` | `<= 640` | Bump `DB_VERSION = 4`; add nullable `sleep_bedtime_min`/`sleep_wake_min` in `onCreate` & `onUpgrade` |
| `database/hrv/HrvReadinessEntry.kt` | `302` | `<= 340` | Add `sleepBedtimeMin`/`sleepWakeMin` + symmetric `toContentValues`/`fromCursor`/`fromCursorBatch` |
| `cloud/healthconnect/HealthConnectManager.kt` | `330` | `<= 370` | Add `HealthConnectSleepSession` + `getLastNightSleepSession()`; delegate `getLastNightSleepDurationMinutes()` |
| `settings/TuningPreferencesDefaults.kt` | `305` | `<= 320` | Add `DEFAULT_SLEEP_INPUT_MODE`, `DEFAULT_LAST_SLEEP_BEDTIME_MIN`, `DEFAULT_LAST_SLEEP_WAKE_MIN` |
| `settings/TuningPreferencesDataStore.kt` | `2,154` | `<= 2,210` (cap `2,410`) | Persist `sleepInputMode` in `TuningConfig`; add independent `lastSleepTimesFlow` & `saveLastSleepTimes` |
| `ui/settings/tuning/categories/MorningCheckSection.kt` | `163` | `<= 200` | Add subordinate `TuningSegmentedButtonRow` when `enableMorningSleepAndWellness && enableSleepDurationAndQuality` |
| `ui/settings/tuning/AdvancedTuningScreen.kt` | `738` | `<= 755` | Wire `sleepInputMode` state, `applyConfig`, `onSaveSettings`, and `MorningCheckSection` |
| `ui/hrv/MorningHrvCheckViewModel.kt` | `1,143` | `<= 1,300` | Injectable `ioDispatcher`/clock/date, precedence & hydration guards, independent flows, mode-aware save/nulling |
| `ui/hrv/MorningHrvContextComponents.kt` | `467` | `<= 505` | Switch between `SleepBedtimeWakeInputSection` and `Slider(value.toFloat().coerceIn(180f, 720f))` |
| `ui/hrv/MorningHrvCheckScreen.kt` | `1,457` | `<= 1,475` (cap `1,500`) | Wire bedtime/wake callbacks + render `HrvSleepSummaryRow(entry)` in `ReadinessMetricsSummary` |
| `ui/athleteprofile/AthleteProfileScreen.kt` | `1,849` | `<= 1,860` (cap `1,975`) | Render `HrvSleepSummaryRow(entry)` in `HrvHistoryEntryRow` |
| `res/values*/strings_hrv.xml` (×9) | — | 9/9 parity | Add 11 concise localized string keys across EN, DE, ES, FR, IT, JA, NL, PL, PT |

### UI Consistency (`docs/design_guidelines.md` §1, §2.8, §5.3, §5.8, §5.20, §5.21)
* **Reference / Reused Components**: `TuningSegmentedButtonRow` (`TuningFormControls.kt`, strictly NO `FilterChip`) in `MorningCheckSection`; `AppModalBottomSheet` hosting Material 3 `TimePicker` (never `AlertDialog`, overlay alongside host screen per §5.3/§5.8); `MorningWellnessInputCard`, `ReadinessResultCard`, `HrvHistoryEntryRow`.
* **Theme Tokens & Stress-Locale Layout**: `RoundedCornerShape(12.dp)`/`8.dp`, spacing `4/8/12/16.dp`, `MaterialTheme.colorScheme.*`. Each time control stacks its 1-line icon+label header above a full-width `-5m | [ HH:MM ] | +5m` row (`maxLines = 1, softWrap = false`, >= `48.dp` tap targets). Concise segmented labels (`"Bett- & Weckzeit"` / `"Dauer-Regler"`, Polish `"Pora snu"` / `"Suwak czasu"`). Zero emojis; zero one-off styles.

## 5. Step-by-Step Implementation Sequence (Stage 4 Construction)
1. **Step 1 (Pure Math & Enum)**: Create `SleepInputMode.kt` and `SleepScheduleMath.kt` (`Math.floorMod` normalization, `bed==wake → 0`, `23:58→00:00` rounding, cutoff/`1..840` fallback, formatters).
2. **Step 2 (SQLite v4 & Entry Symmetry)**: Upgrade `HrvReadinessDbHelper` (`DB_VERSION = 4`, `onCreate`/`onUpgrade` parity) and update `HrvReadinessEntry` (`toContentValues`/`fromCursor`/`fromCursorBatch`); update `DatabaseSchemaRegistryHrvTest` to v4/v5.
3. **Step 3 (Health Connect Sleep Session)**: Add `HealthConnectSleepSession` & `getLastNightSleepSession()` in `HealthConnectManager.kt` (delegating `getLastNightSleepDurationMinutes()`).
4. **Step 4 (Settings & DataStore Wiring)**: Update `TuningPreferencesDefaults`, `TuningPreferencesDataStore` (`sleepInputMode`, independent `lastSleepTimesFlow`/`saveLastSleepTimes`), `MorningCheckSection` (`TuningSegmentedButtonRow`), and `AdvancedTuningScreen`.
5. **Step 5 (ViewModel Concurrency, Precedence & Safe Save)**: Extend `MorningHrvUiState` & `MorningHrvCheckViewModel` (`@JvmOverloads` with `ioDispatcher = Dispatchers.IO`, `localTimeProvider`, `localDateProvider`); collect `tuningConfigFlow` independently of one-shot/guarded `lastSleepTimesFlow`; hydrate today's saved bedtime/wake without binding `savedWellnessEntryId` on HRV-bearing rows (`rmssdMs != null`); enforce `Manual Edit > Hydrated Entry > HC Prefill > Smart Default`; mark `hasUserEditedSleep = true` in `setSleepDurationMinutes`; persist `state.sleepDurationMinutes`, explicitly null `sleepBedtimeMin`/`sleepWakeMin` & skip `saveLastSleepTimes` when in `DURATION_SLIDER` or `!enableSleepDurationAndQuality`.
6. **Step 6 (Compose UI, `AppModalBottomSheet` TimePicker, Range Summary & 9-Locale Strings)**: Add 11 strings to all 9 `values*/strings_hrv.xml`; create `MorningHrvSleepComponents.kt` (`AppModalBottomSheet` M3 `TimePicker`, steppers, `HrvSleepSummaryRow`, Light/Dark/AMOLED previews); wire into `MorningHrvContextComponents` (with `Slider` `coerceIn(180f, 720f)`), `MorningHrvCheckScreen`, and `AthleteProfileScreen`.
7. **Step 7 (SWE.2 Docs & Tests)**: Update `docs/architecture.md`; author/update `SleepScheduleMathTest`, `HrvReadinessEntryTest`, `HrvReadinessDatabaseManagerTest`, `DatabaseSchemaRegistryHrvTest`, `HealthConnectSyncTest`, `MorningHrvCheckViewModelTest`, `MorningHrvAutoSaveAndWellnessDecouplingTest`, `MorningHrvCheckScreenTest`, `MorningCheckCutoffScreenshotTest`.
8. **Step 8 (Verification & `Rule 8.5` Visual Inspection)**: Run Tier 1 Gradle suites + `TranslationParityTest` + `ArchitectureConformanceContractTest` + `ChipRowWrappingAuditContractTest`; capture and `read_file`-audit PNGs covering (a) scrolled below-the-fold `MorningHrvCheckScreen` (Pure Wellness + scrolled Full HRV + `ReadinessResultCard`), (b) expanded `MorningCheckSection` (`TuningSegmentedButtonRow` in `360dp` `de`/`pl` @ `1.3x`), (c) opened `AppModalBottomSheet` M3 `TimePicker` (Light/Dark), and (d) `HrvHistoryEntryRow` range display; run live `emulator-5554` EN/DE verification.

## 6. Verification & Rollback Plan
* **Verification**: Tier 1 incremental `./gradlew :app:testDebugUnitTest --rerun --tests ...`, `python3 tools/verify_requirement_governance.py --base-ref sprint/2026-11-30_03_Nacht`, `tools/auto_gate.py --ticket ATT-9971 --tier tier-a --write-bundle`, and live `emulator-5554` EN/DE verification with `read_file` screenshot inspection.
* **Rollback**: Isolated on `feature/ATT-9971`; revertible before squash merge to `sprint/2026-11-30_03_Nacht` with zero impact on `develop`.
