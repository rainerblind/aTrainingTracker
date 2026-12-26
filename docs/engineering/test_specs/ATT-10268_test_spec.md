# Stage 2: Requirement & Test Specification - ATT-10268: `ui/equipment/` Off-Main-Thread Queries, Concurrency Safety, Baseline Reset Confirmation, Name Validation & Matrix Conflict Hints

**Ticket**: [ATT-10268](https://atrainingtracker.atlassian.net/browse/ATT-10268) (`3 SP`, `Bug`, `severity-critical`, `tier-a`) | **Parent Epic**: [ATT-8119](https://atrainingtracker.atlassian.net/browse/ATT-8119) | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-26_01_Früh` | **Requirement Mapping**: `REQ-UI-2817` (`.1`–`.4`) | **Test Mapping**: `TST-UI-2817` (`.1`–`.4`)  
**Branch**: `feature/ATT-10268` | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-26 | **Localization Parity**: `9/9 locales (3 new keys in strings_equipment.xml)`

---

## 1. Requirement Specification (`REQ-UI-2817`)
* **Attributes (`REQ-PRO-077`)**: **Priority**: `Critical` | **Type**: `Functional` | **Verification Method**: `Unit`, `On-Device Manual` | **System Requirement(s)**: Derived SW UI/ViewModel reliability (`0` SYS.2/SYS.3 deltas).
* **Normative Clauses** (added to [`req_ui_design_system_part6.md`](../../requirements/req_ui_design_system_part6.md) `v1.0.72` & [`tst_ui_design_system_part3.md`](../../tests/tst_ui_design_system_part3.md) `v1.0.96`):
  1. **`REQ-UI-2817.1`** (*Off-Main-Thread Stats & Cached Sport-Type Hydration*): `EquipmentViewModel` and `EquipmentTabsScreen` SHALL offload `loadDetailedStats`/`dismissDetailedStats` (`detailedStatsSheet`, cancelling on disposal) and `bikeSportTypes`/`runSportTypes` hydration (removing synchronous SQLite fallbacks in `bikeSensorsList`/`runSensorsList`) onto `ioDispatcher` via cached reactive observable state so zero SQLite queries run on the Main Thread.
  2. **`REQ-UI-2817.2`** (*Synchronized History Jobs, Injected `ioDispatcher` & `CancellationException` Rethrow*): `EquipmentViewModel` SHALL synchronize `observedHistoryEquipmentId`/`historyLoadJob` and `observedFootPodEquipmentId`/`footPodHistoryLoadJob` (including post-reset refresh) under dedicated leaf-only locks with monotonic generation checks and off-lock SQLite reads, while dispatching `deleteEquipment()` on injected `ioDispatcher` and catching `Exception` with `e.rethrowIfCancellation()` in `checkGarageNudge()`.
  3. **`REQ-UI-2817.3`** (*Canonical Baseline Reset Confirmation & Unsaved-Bike Chart Guard*): `WheelCircumferenceHistoryChart` and `EditEquipmentDialog` SHALL gate `WheelChartResetBaselineButton` behind a canonical M3 `AlertDialog` (`surface`, `tonalElevation = 0.dp`, `AppDialogActions.DestructiveConfirmButton` with `reset_defaults_dialog_confirm`, neutral `Cancel`) while hiding the wheel circumference chart/reset section whenever `item.id <= 0L` or `onResetBaseline == null`.
  4. **`REQ-UI-2817.4`** (*Non-Blank Trimmed Names & Matrix Wheel `conflictHints`*): `EditEquipmentDialog`, `EquipmentViewModel`, `EquipmentSensorMatrixScreen`, and `EquipmentSportSensorMatrix` SHALL disable Save (`saveEnabled = name.trim().isNotEmpty()`), show `equipment_name_required` on touched blank input, trim names on Save (with defensive ViewModel guards), and compute/pass `conflictHints` via `computeWheelPositionConflictHints` into `WheelPositionSelectionDialog`.

### Requirement Archaeology & Chesterton's Fence Audit
* **Original Requirement ID & Target**: New `REQ-UI-2817`, refining `REQ-UI-160`, `REQ-SET-134`, `REQ-SEN-030.4`/`035`/`038.3`, `REQ-UI-2807`, and `REQ-NFR-018`.
* **Historical Origin & Commit Trace**: `ATT-1309` (`REQ-UI-160`), `ATT-8445` (`REQ-SET-134`), `ATT-9320` (`REQ-SEN-035`), `ATT-9951` (`REQ-SEN-038.3`), `ATT-9799`/`ATT-9809` (`REQ-UI-2807`).
* **Root Reason for Existing Formulation**: Early synchronous getters and single-tap baseline reset predated Compose recomposition profiling and `§1.4`/`§5.3` confirmation standards; `computeWheelPositionConflictHints` was added in `EditEquipmentDialog` without wiring `EquipmentSensorMatrixScreen.kt`.
* **Preservation of Core Invariants**: Keeps `@JvmOverloads` `Application` constructor, `REQ-SET-134` sport-type reactivity, `REQ-SEN-036.4`/`038.3` silent `-1.0` reset with `0` fake `2105 mm` writes, `REQ-SEN-040.5` `item.isBike` guard, `REQ-UI-2808` smartphone/HRM exclusion, `WheelCircumferenceHistoryChart` signature parity, and `0` DB schema migrations.

### Acceptance Criteria (Given-When-Then) & System Invariants
* **AC-1 (`G-01`)**: *Given* `EquipmentTabsScreen` with bikes/shoes, *When* tapping stats or recomposing an open `EditEquipmentDialog`, *Then* `0` synchronous SQLite queries run on Main Thread, `RichStatsSheet` opens via `detailedStatsSheet` after `ioDispatcher` finishes, and rapid re-tap/dismiss never displays stale stats.
* **AC-2 (`G-02a/b`)**: *Given* concurrent Main-Thread bike/shoe switches and `ioDispatcher` change events, *When* a slow prior load completes late, *Then* stale records are discarded; `deleteEquipment` runs on injected `ioDispatcher`; `CancellationException` propagates from `checkGarageNudge`.
* **AC-3 (`G-02c`)**: *Given* a persisted bike/sensor vs. unsaved new bike (`id = -1`), *When* viewing `EditEquipmentDialog` or tapping Reset Baseline, *Then* unsaved bikes omit the chart/reset section, while persisted bikes/sensors open the canonical M3 confirmation dialog (`0` resets on Cancel, `1` reset on Confirm).
* **AC-4 (`G-02d`)**: *Given* blank/whitespace names in `EditEquipmentDialog` or an occupied Front/Rear wheel sensor in `EquipmentSportSensorMatrix`/`EquipmentSensorMatrixScreen`, *When* editing or tapping a second wheel sensor, *Then* Save is disabled until non-blank text is entered (trimmed on Save) and `WheelPositionSelectionDialog` renders the localized conflict-swap hint.

---

## 2. 9-Language Localization Plan (`app/src/main/res/values*/strings_equipment.xml`)
Zero emojis (`ATT-5400`), zero unindexed format specifiers, zero `&#10;`. Reuses existing 9-locale `R.string.reset_defaults_dialog_confirm` & `R.string.Cancel`:

| Locale | `equipment_tpms_reset_baseline_confirm_title` | `equipment_tpms_reset_baseline_confirm_message` | `equipment_name_required` |
| :--- | :--- | :--- | :--- |
| `values` (EN) | Reset Tire Pressure Baseline? | This clears the saved tire pressure baseline for linked wheel sensors. New baseline values will be learned automatically on your next ride. | Please enter a name |
| `values-de` (DE) | Reifendruck-Baseline zurücksetzen? | Dadurch wird die gespeicherte Reifendruck-Referenz gekoppelter Laufradsensoren gelöscht. Neue Werte werden auf der nächsten Fahrt automatisch eingelernt. | Bitte einen Namen eingeben |
| `values-es` (ES) | ¿Restablecer base de presión? | Esto borra la referencia de presión guardada para los sensores de rueda vinculados. Los nuevos valores se calibrarán automáticamente en tu próxima salida. | Introduce un nombre |
| `values-fr` (FR) | Réinitialiser la base de pression ? | Cela efface la référence de pression enregistrée pour les capteurs de roue associés. De nouvelles valeurs seront apprises automatiquement lors de votre prochaine sortie. | Veuillez saisir un nom |
| `values-it` (IT) | Ripristinare base pressione pneumatici? | Questa azione cancella il riferimento di pressione salvato per i sensori ruota associati. I nuovi valori verranno appresi automaticamente alla prossima uscita. | Inserisci un nome |
| `values-ja` (JA) | タイヤ空気圧の基準値をリセットしますか？ | 連携されたホイールセンサーの保存済み空気圧基準値を消去します。新しい基準値は次回のライドで自動的に学習されます。 | 名前を入力してください |
| `values-nl` (NL) | Bandenspanning-basis herstellen? | Hiermee wordt de opgeslagen bandenspanning-referentie voor gekoppelde wielsensoren gewist. Nieuwe waarden worden bij je volgende rit automatisch opnieuw ingeleerd. | Voer een naam in |
| `values-pl` (PL) | Zresetować bazę ciśnienia opon? | Spowoduje to usunięcie zapisanej bazy ciśnienia dla powiązanych czujników koła. Nowe wartości bazowe zostaną automatycznie wyznaczone podczas następnej jazdy. | Wprowadź nazwę |
| `values-pt` (PT) | Restaurar base de pressão dos pneus? | Isto limpa a referência de pressão guardada para os sensores de roda associados. Novos valores serão aprendidos automaticamente no próximo treino. | Introduza um nome |

---

## 3. Test Specification & Traceability Matrix (`TST-UI-2817`)

| `@Tst` ID | Target Test Class & Method | Scope | Verifies |
| :--- | :--- | :--- | :--- |
| `TST-UI-2817.1` | `EquipmentViewModelResilienceTest#loadDetailedStats_offloadsToIoCancelsSupersededAndClearsOnDismiss_tstUi2817_1` | Unit | Zero main-thread calls before dispatcher advance, stale-generation suppression, dismiss cleanup (`REQ-UI-2817.1`). |
| `TST-UI-2817.1` | `EquipmentViewModelResilienceTest#sportTypesStateFlows_hydrateOnIoAndStayCachedAcrossReads_tstUi2817_1` | Unit | `bikeSportTypes`/`runSportTypes` `StateFlow` hydrated once per `loadEquipment()`, refreshed on `sportTypesChanged`, `0` synchronous reads (`REQ-UI-2817.1`). |
| `TST-UI-2817.2` | `EquipmentViewModelResilienceTest#historyObservers_synchronizeSwitchAndLateRefreshWithoutStaleOverwrite_tstUi2817_2` | Unit | Circumference & foot-pod observers discard late superseded loads on switch/dismiss/reset (`REQ-UI-2817.2`). |
| `TST-UI-2817.2` | `EquipmentViewModelResilienceTest#deleteEquipment_usesInjectedIoDispatcherAndCheckGarageNudgeRethrowsCancellation_tstUi2817_2` | Unit | `deleteEquipment` runs on injected `ioDispatcher`; `checkGarageNudge` propagates `CancellationException` & catches `RuntimeException` (`REQ-UI-2817.2`). |
| `TST-UI-2817.3` | `EquipmentUiHardeningComposeTest#wheelChartResetButton_requiresConfirmationAndCancelSkipsReset_tstUi2817_3` | Robolectric UI | Canonical M3 `AlertDialog` opens, Cancel fires `0` resets, Confirm fires `1` reset; captures `Rule 8.5` Light/Dark/AMOLED + `de`/`pl` `360 dp` `130%` PNGs (`REQ-UI-2817.3`). |
| `TST-UI-2817.3` | `EquipmentUiHardeningComposeTest#editEquipmentDialog_hidesWheelChartForUnsavedNewBikeOrNullCallback_tstUi2817_3` | Robolectric UI | Unsaved bike (`id = -1`) & `onResetBaseline = null` hide `WheelCircumferenceHistoryChart` while saved bike renders it (`REQ-UI-2817.3`). |
| `TST-UI-2817.4` | `EquipmentUiHardeningComposeTest#editEquipmentDialog_disablesSaveForBlankNamesAndTrimsOnConfirm_tstUi2817_4` | Robolectric UI | Blank/whitespace disables Save + shows `equipment_name_required`; `"  Gravel  "` trims to `"Gravel"` on Save (`REQ-UI-2817.4`). |
| `TST-UI-2817.4` | `EquipmentUiHardeningComposeTest#equipmentMatrixScreens_passConflictHintsToWheelPositionDialog_tstUi2817_4` | Robolectric UI | Both `EquipmentSportSensorMatrix` & `EquipmentSensorMatrixScreen` render `wheel_position_*_conflict` swap hint (`REQ-UI-2817.4`). |
| `TST-UI-2817.1`–`.4` | Regression & Contracts (`EquipmentViewModelLifecycleTest`, `EquipmentTabsCircumferenceRefreshUiTest`, `EditEquipmentDialogWheelPositionTest`, `WheelCircumferenceHistoryChartUiTest`, `EditDeviceWheelCircumferenceTest`, `EquipmentSensorMatrixExclusionTest`, `GlobalDeleteContextMenuAuditTest`, `TranslationParityTest`, `AndroidViewModelReflectionContractTest`, live `emulator-5554` smoke) | Regression / Manual | Preserves existing equipment/TPMS/matrix behavior, `REQ-UI-2807` dialog audit, 9-locale parity, reflection constructor, and `0`-crash live UI (`REQ-PRO-001`). |
