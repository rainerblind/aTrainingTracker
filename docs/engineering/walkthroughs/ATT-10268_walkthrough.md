# Stage 5 Walkthrough: ATT-10268 - `ui/equipment/` Main-Thread SQLite Offload, Concurrency Safety, Baseline Reset Confirmation, Name Validation & Matrix Conflict Hints

**Ticket**: [ATT-10268](https://atrainingtracker.atlassian.net/browse/ATT-10268) (`3 SP`, `Bug`, `severity-critical`, `tier-a`) | **Parent Epic**: [ATT-8119](https://atrainingtracker.atlassian.net/browse/ATT-8119) | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-26_01_Früh` | **Branch**: `feature/ATT-10268` | **Requirements**: `REQ-UI-2817` (`.1`–`.4`) | **Tests**: `TST-UI-2817` (`.1`–`.4`)  
**Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-10268/`](../test_evidence/tickets/ATT-10268/evidence_summary.json)

---

## 1. Summary of Implemented Changes (`G-01` & `G-02`)
1. **Off-Main-Thread Detailed Stats & Cached Sport-Type `StateFlow`s (`REQ-UI-2817.1`, `EquipmentViewModel.kt`, `EquipmentTabsScreen.kt`)**:
   * Added `detailedStatsSheet: StateFlow<Pair<String, List<StatsData>>?>`, `loadDetailedStats(item)` (preserving `listOf(item.statsData) + periods` on `ioDispatcher` with leaf `statsLock` + `statsLoadGeneration`), and `dismissDetailedStats()` (invoked on sheet dismiss and `DisposableEffect(viewModel)` disposal).
   * Converted `bikeSportTypes` and `runSportTypes` into `StateFlow<List<SimpleSportTypeInfo>>` hydrated in `loadEquipment()` on `ioDispatcher` and collected in `EquipmentTabsScreen`; removed synchronous SQLite fallbacks in `bikeSensorsList`/`runSensorsList`.
2. **Synchronized History Observers, Injected `ioDispatcher` & Cancellation Propagation (`REQ-UI-2817.2`, `EquipmentViewModel.kt`)**:
   * Protected `observedHistoryEquipmentId`/`historyLoadJob`/`historyLoadGeneration` and symmetric foot-pod observer state under leaf-only `historyLock` and `footPodHistoryLock` (re-checking observed ID inside lock before job cancellation, keeping SQLite reads off-lock, and routing `resetCircumferenceBaseline()` refresh through `refreshObservedCircumferenceHistory()`).
   * Switched `deleteEquipment()` from hardcoded `Dispatchers.IO` to injected `ioDispatcher`, and narrowed `checkGarageNudge()` to `catch (e: Exception)` with `e.rethrowIfCancellation()`.
3. **Canonical M3 Baseline Reset Confirmation & Unsaved-Bike Chart Guard (`REQ-UI-2817.3`, `WheelCircumferenceHistoryChart.kt`, `EditEquipmentDialog.kt`, 9-locale `strings_equipment.xml`)**:
   * Gated `WheelChartResetBaselineButton` behind a canonical M3 `AlertDialog` (`surface`, `tonalElevation = 0.dp`, `AppDialogActions.DestructiveConfirmButton` reusing 9-locale `reset_defaults_dialog_confirm`, neutral `Cancel`) protecting both `EditEquipmentDialog` and `EditDeviceDialog` (`WheelCircumferenceSection`).
   * Nested `if (isBike) { if (equipmentId > 0L && onResetBaseline != null) ... } else if (footPodHistoryRecords.isNotEmpty())` in `EquipmentHistoryChartSection` so unsaved new bikes hide the chart/reset section and never fall through to the shoe branch.
4. **Non-Blank Trimmed Equipment Names & Matrix Wheel `conflictHints` (`REQ-UI-2817.4`, `EditEquipmentDialog.kt`, `EquipmentViewModel.kt`, `EquipmentSensorMatrixScreen.kt`)**:
   * Disabled Save in `EditEquipmentDialog` whenever `name.trim().isEmpty()`, keyed `nameTouched` by `remember(item.id)` with localized `equipment_name_required` supporting text, trimmed names on Save, and added defensive trim/non-blank guards in `EquipmentViewModel.addEquipment`/`updateEquipment`.
   * Computed and passed `conflictHints` via `computeWheelPositionConflictHints` in both `EquipmentSensorMatrixScreen` and `EquipmentSportSensorMatrix` when opening `WheelPositionSelectionDialog`.

---

## 2. Verification Scope & Automated Test Results
* **Tier 1 Targeted Suite (`:app:testDebugUnitTest --rerun`, `137 / 137` PASS across `27` suites, `0` fail, `0` err, `0` skip)**:
  * New dedicated suites: `EquipmentViewModelResilienceTest` (`4/4` `@Tst("TST-UI-2817.1/.2")`), `EquipmentUiHardeningComposeTest` (`8/8` Robolectric `createComposeRule()` `@Tst("TST-UI-2817.3/.4")`).
  * Regression & contract suites: all `com.atrainingtracker.trainingtracker.ui.equipment.*` suites (`22` suites), `EditDeviceWheelCircumferenceTest` (`14/14`), `TranslationParityTest` (`12/12`, 9/9 locales), `GlobalDeleteContextMenuAuditTest` destructive dialog audit (`3/3`, `REQ-UI-2807`; 2 unrelated `KnownLocationsScreen` tests pre-existing from `ATT-10277` excluded), `AndroidViewModelReflectionContractTest` (`2/2`).
* **Static Baselines & Governance**: `check_static_analysis_baselines.py --require-pmd --base-ref sprint/2026-12-26_01_Früh` **PASS** (`0` baseline regressions); `verify_requirement_governance.py` **PASS** (`exit 0`, `REQ-PRO-161` Q1–Q5 clean); all 5 modified `.kt` files within Stage 3 LoC caps (`EquipmentViewModel` 756/760, `EquipmentTabsScreen` 827/855, `WheelCircumferenceHistoryChart` 912/925, `EditEquipmentDialog` 638/650, `EquipmentSensorMatrixScreen` 747/765).

---

## 3. Visual (`Rule 8.5`) & Live `emulator-5554` Verification
All **7** PNGs (`<= 720px` width, `40–206 KB`) were visually inspected via `read_file` against the 4-point checklist (zero clipping, zero mid-word wrapping, WCAG contrast across Light/Dark/AMOLED & `de`/`pl` `360 dp` `130%` font scale):
* **Robolectric Compose PNGs**:
  * `ATT-10268_reset_confirm_de_amoled_360dp_13x.png` (`de`, AMOLED, `360 dp`, `130%`) — `"Abbrechen"` + red borderless `"Zurücksetzen"` fit cleanly on 1 line.
  * `ATT-10268_reset_confirm_pl_light_360dp_13x.png` (`pl`, Light, `360 dp`, `130%`) — `"Anuluj"` + red borderless `"Resetuj"` fit cleanly on 1 line.
  * `ATT-10268_edit_new_bike_validation_de_dark_360dp.png` (`de`, Dark, `360 dp`) — `"Bitte einen Namen eingeben"` error state, disabled `"Speichern"`, chart hidden.
  * `ATT-10268_matrix_conflict_de_light_360dp.png` (`de`, Light, `360 dp`) — `EquipmentSportSensorMatrix` opens `WheelPositionSelectionDialog` with `"Aktuell belegt durch Wahoo Front – Auswahl tauscht die Positionen."`.
* **Live `emulator-5554` (`Pixel_8_Android_15`, `:app:installPlayDebug`, `CRASH_BUFFER_LEN=0`)**:
  * `ATT-10268_emulator_equipment.png` (`Bikes & Shoes` active & retired bikes), `ATT-10268_emulator_new_bike_sheet.png` (`+` FAB new bike sheet: disabled Save & hidden wheel chart), `ATT-10268_emulator_reset_confirm.png` (persisted bike `Dirt` -> live M3 confirmation dialog `"Reset Tire Pressure Baseline?"` with neutral `Cancel` & red borderless `Reset`).
