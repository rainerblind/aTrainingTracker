# Stage 5 Walkthrough — ATT-10254 (`REQ-SET-157` / `TST-SET-157`)

**Ticket**: `ATT-10254` (Tier A, Bug, 3 SP, Epic `ATT-8119`) | **Branch**: `feature/ATT-10254` | **Base**: `sprint/2026-12-25_01_Früh` (`d58d7859`)

## 1. Delivered Changes (`ATT-10182` `G-07..G-09`)
- **G-07 Hydration Gate, Off-Main IO & Staged Persistence** (`AdvancedTuningScreen.kt` `914/920` LoC, `RadarSettingsSection.kt` `720/720` LoC, `WorkoutMasksAndCardsSection.kt` `414/415` LoC):
  - Gated Save on 7 hydration flags (`isAllHydrated && !isSaving`) and collected `persistedDetailTabs` with `initial = null` so Frame-0 defaults never clobber persisted settings; preserved untouched persisted fields (e.g. `autoPause*`, 5 radar light fields) via `baseConfig.copy(...)`.
  - Moved `isSwimSportTypeActivated`, `SensorSearchPreferences.load`, and `uploadStravaRadarSummary` hydration into `withContext(ioDispatcher)` (rethrowing `CancellationException`, never flipping hydration flags on cancellation), normalized `appContext = context.applicationContext ?: context`, and ran `SensorSearchPreferences.save/reset`, `setUploadStravaRadarSummary`, and conditional `ensureSwimSportTypeExists()` off Main thread.
  - Unified staged persistence in `AdvancedTuningScreen` for `RadarSettingsSection` (live audio preview via `rememberUpdatedState`, zero Main-thread DataStore/Strava reads in staged mode, staged accordion subtitle) and `WorkoutDetailTabsConfigSheet` (staged subtitle, edits, and sheet Reset routed to staged callbacks); standalone modes unchanged.
  - Extended confirmed `AdvancedTuningScreen` factory reset to wipe `workoutDetailTabs`, `SensorSearchPreferences`, and `uploadStravaRadarSummary = false` while reverting unsaved `isSwimActivated` draft state and retaining persisted Swimming DB rows (`REQ-SET-107.2`).
- **G-08 Canonical Red Destructive Reset Dialogs (`REQ-UI-2807`)** (`FactoryResetConfirmationDialog.kt` `119/120` LoC, `AutoPauseTabsScreen.kt` `492/505` LoC, `HrvDfaA1SettingsSection.kt` `888/900` LoC, `9/9` `values*/strings.xml`):
  - Added reusable `FactoryResetConfirmationDialog` (`surface`, `0.dp`, `AppDialogActions.DestructiveConfirmButton`, neutral Cancel) guarding all 3 destructive factory resets (`AdvancedTuningScreen`, `AutoPauseTabsScreen`, `HrvDfaA1SettingsContent`); added 7 localized keys across all 9 locales (0 emojis, positional `%1$s`) and registered `reset_defaults_dialog_confirm` in `GlobalDeleteContextMenuAuditTest`.
- **G-09 Formatter/Bounds, 14-Flag Parity, Yards, Locale & Scope Safety** (`TuningPaceCeilingFormatter.kt` `53/65` LoC, `AdvancedTuningAccordion.kt` `467/470` LoC, `AppLanguageSettingsHelper.kt` `103/105` LoC, `AmoledBatterySaverSection.kt`, `SensorsGpsFilterSection.kt`, `ZoneSettingsScreen.kt`, `SupporterComponents.kt` `815/825` LoC, `SupporterScreen.kt` `351/355` LoC):
  - Hardened `formatPaceCeiling` in `Double` against `NaN`/`±Infinity`/negative/`Int.MAX_VALUE` overflow (`"-- min/km"` / `"-- min/mi"`).
  - Extracted 14-flag `TuningSubtitleFormatter.countActiveWorkoutCardSections` (incl. `showHrv`) shared by `WorkoutMasksAndCardsSection` & subtitles; converted `PoolLengthUnit.YARDS` accurately (`(safeMeters / 0.9144).roundToInt()`) with non-finite/overflow guards.
  - Replaced all 3 `LocalConfiguration.current.locales[0]` reads with `AppLanguageSettingsHelper.resolvePrimaryLocale` (`ConfigurationCompat` + `Locale.getDefault()` fallback).
  - Replaced uncancelled `CoroutineScope(Dispatchers.Main)` in `SupporterComponents.handlePlanSelection` with lifecycle-bound `coroutineScope` / `(activity as? LifecycleOwner)?.lifecycleScope` (clean no-op if both null) using `applicationContext`.

## 2. Automated Test Verification (`157/157 PASS` across Play + OpenSource)
- **Play Debug (`149/149 PASS`, 0 failed/skipped across 15 suites)**:
  - `AdvancedTuningScreenBehaviorTest` (`4/4`): `frame0UnhydratedSaveIsDisabled_andLoadersExecuteOffMainThread_tstSet157_1`, `stagedRadarAndDetailTabs_cancelDiscardsAndSavePersistsAtomically_tstSet157_2`, `resetToDefaults_requiresConfirmation_andResetsDetailTabsRadarAndStravaSummary_tstSet157_3`, `factoryResetDialog_visualSnapshots_lightDarkAndGermanStress_rule85_tstSet157_3`.
  - `WorkoutMasksAndCardsBehaviorTest` (`3/3`): `activeCardCount_includesShowHrvMatchingAll14Sections_tstSet157_4`, `stagedDetailTabs_routesResetToStagedCallbackWithoutImmediatePersistence_tstSet157_2`.
  - `TuningPaceCeilingFormatterTest` (`2/2`): `formatPaceCeiling_handlesNaNInfinityOverflowAndNegativeWithoutThrowing_tstSet157_4`, `resolvePrimaryLocale_fallsBackToDefaultOnEmptyLocaleListAndReturnsFirstWhenPresent_tstSet157_4`.
  - `AutoPauseTabsScreenUiTest` (`8/8`, incl. `resetButton_showsConfirmationDialog_cancelPreservesAndConfirmResetsActiveSport_tstSet157_3`).
  - `HrvDfaA1ResetDialogUiTest` (`1/1`: `resetToDefaults_showsConfirmationDialog_cancelPreservesThresholdsAndConfirmResets_tstSet157_3`) + `HrvDfaA1SettingsContractTest` (`12/12`).
  - `SupporterPlanSelectionTest` (`2/2`: `handlePlanSelection_debugUsesCallerScopeAndRespectsCancellation_tstSet157_4`, `handlePlanSelection_debugWithNullScopeAndNonLifecycleContext_noOpsCleanly_tstSet157_4`) + `SupporterBillingClientTest` (`21/21`).
  - Regression & contract suites: `AdvancedTuningScreenTest` (`6/6`), `AdvancedTuningAccordionTest` (`16/16`), `RadarSettingsSectionTest` (`33/33`), `TuningPreferencesDataStorePaceCeilingTest` (`7/7`), `GlobalDeleteContextMenuAuditTest` (`6/6`), `TranslationParityTest` (`12/12`), `ArchitectureConformanceContractTest` (`16/16`).
- **OpenSource Debug (`8/8 PASS`, `:app:compileOpensourceDebugKotlin` PASS)**:
  - `OpensourceFlavorIsolationTest` (`6/6`), `SupporterPlanSelectionTest` (`2/2`).

## 3. Visual (`Rule 8.5`) & Live `emulator-5554` Verification
- **Robolectric Compose PNGs** (all `720x1280`, `47–60 KB`, inspected via `read_file`):
  - `docs/engineering/test_evidence/tickets/ATT-10254/screenshots/ATT-10254_factory_reset_en_light.png`
  - `docs/engineering/test_evidence/tickets/ATT-10254/screenshots/ATT-10254_factory_reset_en_dark.png`
  - `docs/engineering/test_evidence/tickets/ATT-10254/screenshots/ATT-10254_factory_reset_de_360dp_130pct.png` — verified clean M3 `surface` container, borderless red `Zurücksetzen` & blue `Abbrechen` on single lines with zero mid-word wrapping/clipping.
- **Live `emulator-5554` Verification** (`tools/agent_emulator.py exec --ensure`, `app-play-debug.apk`):
  - Verified live `FactoryResetConfirmationDialog` open + Cancel dismissal across all 3 screens: (1) `Expert Settings` (`Reset Expert Settings?`), (2) `Auto-Pause` (`Reset Auto-Pause Settings?`), (3) `Training Zones -> HRV (DFA α1)` (`Reset HRV Thresholds?`).
  - Live screenshot `docs/engineering/test_evidence/tickets/ATT-10254/screenshots/ATT-10254_emulator_live.png` (`720x1600`, `230 KB`) visually inspected via `read_file`; `adb -s emulator-5554 logcat -b crash -d`: `CRASH_LOGCAT_COUNT=0 ANR_COUNT=0`.
