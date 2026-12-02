# Stage 3: Implementation Plan (Rev 2) - ATT-9951: Wheel Circumference Persistence Lifecycle, Reactive Chart Refresh & High-Contrast Palette

**Ticket**: `ATT-9951` (`3 SP`, `Bug`, `severity-major`, `tier-a`) | **Parent Epic**: `ATT-166` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-01_02_Spät` | **Branch**: `feature/ATT-9951` (base `7b9aea59`) | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-01  
**Requirement Mapping**: `REQ-SEN-038` (`REQ-SEN-038.1`–`.4`) | **Test Mapping**: `TST-SEN-038` (`TST-SEN-038.1`–`.4`) | **Gate 3**: Rev 2 addressing `ATT-9991`

---

## 1. Architecture, Threading & Machine-Checkable LoC Budgets (`SWE.2` / `SWE.3`)
* **Layering & Concurrency**: `ItpmsSessionCoordinator` owns `itpmsLock`-guarded pending snapshot state (`pendingPersistPerDevice`, `pendingPersistFallbackMeters`), adding `discardPendingPersist()` and wrapped (`<= 120` chars/line) `liveLockedFallbackMeters()` (`<= 425` LoC). `BANALServiceRepository` (`<= 1,300` LoC) keeps 0-arg `clearBreadcrumbs()` intact, exposes 1-line `discardPendingItpmsSnapshot()`, and replaces async `_trackingMode.value` reads with synchronous `@Volatile private var lastObservedTrackingMode = TrainingApplication.getTrackingMode()` + two 2-clause locals (`wasIdle` / `isActive`, zero Detekt `ComplexCondition`). `TrainingApplication` discards pending snapshots strictly on abort, `!TrackerService.isRunning()` stop, and `!cResumeFromCrash` start. `EquipmentRepository` emits buffered `circumferenceHistoryChanged` keyed by `equipmentId` (or `null` for multi-bike); `EquipmentViewModel` & `EditDeviceViewModel` load/refresh history off-main-thread (`ioDispatcher`) with cancellation & stale-bike clearing. Zero DB schema bumps (`Devices.db` v17, `Equipment.db` v5), zero `IF-SWE-*` drift, zero `PostWorkoutFinalizer.kt`/`TrackerService.java` edits.

| Target Production File (`app/src/main/java/...`) | Current LoC | Target LoC Cap | Change Summary |
| :--- | :---: | :---: | :--- |
| `com/atrainingtracker/trainingtracker/repositories/ItpmsSessionCoordinator.kt` | 424 | <= 425 | Add `discardPendingPersist()` under `itpmsLock`; DRY `liveLockedFallbackMeters()` wrapped `<= 120` chars/line (`0` Detekt `MaxLineLength`) |
| `com/atrainingtracker/trainingtracker/repositories/BANALServiceRepository.kt` | 1,296 | <= 1,300 | Add synchronous `@Volatile lastObservedTrackingMode`; split `wasIdle`/`isActive` locals; add `discardPendingItpmsSnapshot()`; trim redundant blank lines (`:352-353, 1235-1236`) |
| `com/atrainingtracker/trainingtracker/TrainingApplication.java` | 1,986 | <= 2,000 | Call `discardPendingItpmsSnapshot()` after `clearBreadcrumbs()` on abort, `!TrackerService.isRunning()` stop, and `!cResumeFromCrash` start (`2,050` monolith cap) |
| `com/atrainingtracker/trainingtracker/repositories/EquipmentRepository.kt` | 332 | <= 380 | Add buffered `circumferenceHistoryChanged: SharedFlow<Long?>`, `notifyCircumferenceHistoryChanged(equipmentId)`, `resetForTesting()` reset; emit `equipmentId` (or `null` for multi-bike, never `deviceId`) |
| `com/atrainingtracker/trainingtracker/ui/equipment/EquipmentViewModel.kt` | 483 | <= 540 | Add `selectedCircumferenceHistory: StateFlow`, `observeCircumferenceHistory(id)` (clears immediately on bike switch/dismiss), `circumferenceHistoryChanged` collector, and post-reset refresh |
| `com/atrainingtracker/trainingtracker/ui/equipment/EquipmentTabsScreen.kt` | 821 | <= 850 | Collect `viewModel.selectedCircumferenceHistory`, drive via `LaunchedEffect(itemToConfigure?.id, itemToConfigure?.frameType)`, remove main-thread `remember(item.id)` read |
| `com/atrainingtracker/banalservice/ui/devices/editdevice/EditDeviceViewModel.kt` | 682 | <= 710 | Track & cancel `historyLoadJob` alongside `historyObserverJob` (`collectLatest` on `circumferenceHistoryChanged`) in `loadInitialDeviceData()` / `discardDraft()` |
| `com/atrainingtracker/trainingtracker/ui/theme/Color.kt` | 1,013 | <= 1,070 | Add `TpmsFrontWheel*`/`TpmsRearWheel*`/`TpmsUnspecifiedWheel*` Light (`#1565C0`, `#BF360C`, `#00796B`) & Dark (`#64B5F6`, `#FF8A65`, `#4DB6AC`), `WheelCircumferenceChartPalette`, `wheelCircumferenceChartPalette()` via `TelemetryGraphColor.isDarkSurface(MaterialTheme.colorScheme)` (baseline rebased post-`ATT-9835`, `+49` LoC delta) |
| `com/atrainingtracker/trainingtracker/ui/equipment/WheelCircumferenceHistoryChart.kt` | 299 | <= 360 | Bind Legend dots & Canvas curves/points to `TTColor.wheelCircumferenceChartPalette()`; add Light/Dark/AMOLED `@Preview`s in `ATrainingTrackerTheme` |

---

## 2. UI Consistency (`docs/design_guidelines.md`) & Upgrade-Path Behaviour (§5.6)
* **UI Consistency (§4, §5.4)**: All new chart colors live in `TTColor` (`Color.kt`) using `TelemetryGraphColor.isDarkSurface(MaterialTheme.colorScheme)` (DRY, zero inline `0.5` magic numbers, `0` hex literals outside `Color.kt`, `ThemeColorCentralizationAuditTest` compliant). Light (`#1565C0` Royal Blue `5.75:1`, `#BF360C` Deep Orange 900 `5.60:1` on White / `4.97:1` on `#F0F1F6`, `#00796B` Deep Teal `5.32:1` / `4.72:1`) and Dark/AMOLED (`#64B5F6` `8.15:1`/`9.48:1`, `#FF8A65` `7.80:1`/`9.08:1`, `#4DB6AC` `7.39:1`/`8.60:1`) exceed WCAG 2.1 AA `>= 4.5:1` with Okabe-Ito-inspired colorblind-safe separation. Zero new UI strings.
* **Upgrade-Path Behaviour**: Zero DB schema or preference changes. Existing cyclists immediately receive persisted Front/Rear circumference history, live in-place chart updates, and high-contrast Front vs. Rear curves across Light, Dark, and AMOLED themes.

---

## 3. System Invariants & Preserved Contracts
1. `BANALServiceRepository.clearBreadcrumbs()` preserves its exact 0-arg signature and call sites (`BANALServiceRepositoryTest.kt:60, 98`; `TrainingApplicationTrackingTest.kt:436-530`).
2. `ATT-9948` (`REQ-SEN-036.4`): `EquipmentViewModel.resetCircumferenceBaseline()` keeps writing `-1.0` strictly to wheel-capable sensors with zero fake `2105 mm` history writes; `EditDeviceViewModel` preserves `REQ-UI-2799.2` draft Save/Cancel/rotation semantics.
3. `ATT-9949` (`REQ-SEN-037`) & `ATT-8421` (`REQ-SEN-034.2`): Dual-wheel math, GPS-free isolation, and `IF-SWE-03` signatures remain untouched.
4. `Devices.db` v17, `Equipment.db` v5, `PostWorkoutFinalizer.kt`, `TrackerService.java`, and all 9-locale `strings*.xml` remain untouched.
5. **Strict Code Lock (`Rule 4.1`)**: Zero `app/src/` edits in Stages 1–3; Stage 4 begins strictly after `check-gate ATT-9991` exits `0`.

---

## 4. Atomic Stage 4 Implementation Sequence
* **Step 0 — Gate 3 Code Lock Verification (`Rule 4.1`)**: Run `python3 /home/rainer/AndroidStudioProjects/aTrainingTracker/tools/jira_util.py check-gate ATT-9991` and confirm `GATE_PASSED` (`exit 0`) before touching `app/src/`.
* **Step 1 — iTPMS Snapshot Discard & Synchronous Mode Tracking (`REQ-SEN-038.1`, `.2`)**:
  * In `ItpmsSessionCoordinator.kt`, add `internal fun discardPendingPersist() = synchronized(itpmsLock) { clearPendingPersistLocked() }` and wrapped (`<= 120` chars/line) `liveLockedFallbackMeters()` keeping file `<= 425` LoC (`0` Detekt findings).
  * In `BANALServiceRepository.kt`, add `@Volatile private var lastObservedTrackingMode = TrainingApplication.getTrackingMode()` initialized synchronously in `init` and updated synchronously in `trackingModeReceiver.onReceive()`, split start check into `val wasIdle = previousMode == TrackingMode.READY` and `val isActive = newTrackingMode == TrackingMode.TRACKING || newTrackingMode == TrackingMode.PAUSED` (`if (wasIdle && isActive)`), add `fun discardPendingItpmsSnapshot() = itpmsCoordinator.discardPendingPersist()`, and trim redundant blank lines (`:352-353, 1235-1236`) staying `<= 1,300` LoC.
  * In `TrainingApplication.java`, update `resetActiveTrackingState(Context, boolean, boolean discardPendingItpmsSnapshot)` (still calling `clearBreadcrumbs()`, then `discardPendingItpmsSnapshot()` when `true`), pass `!trackerWasRunning` from `stopTracking()`, `true` from `resetTrackingStateOnAbort()` & `onTrackingAborted()`, and call `discardPendingItpmsSnapshot()` after `clearBreadcrumbs()` in `!cResumeFromCrash` `startTracking()`.
* **Step 2 — Reactive `WheelCircumferenceHistory` Plumbing (`REQ-SEN-038.3`)**:
  * In `EquipmentRepository.kt`, add `circumferenceHistoryChanged: SharedFlow<Long?>` + `notifyCircumferenceHistoryChanged(equipmentId: Long? = null)` (reset in `resetForTesting()`), emitted with `equipmentId` in `addCircumferenceHistory()` (`rowId > 0L`) & `clearCircumferenceHistory()` (`deleted > 0`), and with `mutatedEquipmentIds.singleOrNull()` (never `deviceId`) in `recordManualBaselineResetForDevice()` when `insertedIds.isNotEmpty()`.
  * In `EquipmentViewModel.kt`, add `_selectedCircumferenceHistory` / `selectedCircumferenceHistory: StateFlow`, `observeCircumferenceHistory(equipmentId: Long?)` on `ioDispatcher` clearing `_selectedCircumferenceHistory.value = emptyList()` immediately when switching bikes or dismissing (`historyLoadJob` cancellation + ID guard), `init` collector on `circumferenceHistoryChanged`, and post-reset refresh in `resetCircumferenceBaseline()`.
  * In `EquipmentTabsScreen.kt`, replace `remember(item.id) { viewModel.getCircumferenceHistory(item.id) }` with `selectedCircumferenceHistory` + `LaunchedEffect(itemToConfigure?.id, itemToConfigure?.frameType)`.
  * In `EditDeviceViewModel.kt`, track and cancel `historyLoadJob` alongside `historyObserverJob` (`collectLatest` on `EquipmentRepository.circumferenceHistoryChanged`) in `loadInitialDeviceData()` and `discardDraft()` preventing out-of-order IO completion.
* **Step 3 — Centralized High-Contrast Chart Palette & Compose Previews (`REQ-SEN-038.4`)**:
  * In `Color.kt`, add `TpmsFrontWheelLight/Dark` (`#1565C0`/`#64B5F6`), `TpmsRearWheelLight/Dark` (`#BF360C`/`#FF8A65`), `TpmsUnspecifiedWheelLight/Dark` (`#00796B`/`#4DB6AC`), `WheelCircumferenceChartPalette`, `resolveWheelCircumferenceChartPalette(isDarkTheme)`, and `@Composable fun wheelCircumferenceChartPalette()` delegating to `TelemetryGraphColor.isDarkSurface(MaterialTheme.colorScheme)`.
  * In `WheelCircumferenceHistoryChart.kt`, bind `LegendItem` and `drawSeries` to `TTColor.wheelCircumferenceChartPalette()` and add Light, Dark, and AMOLED `@Preview` composables wrapped in `ATrainingTrackerTheme`.
* **Step 4 — Targeted Unit, Behavioral Compose UI, `Rule 8.5` Visual & Contract Tests (`TST-SEN-038.1`–`.4`)**:
  * Extend `BANALServiceRepositoryItpmsWiringTest`, `BANALServiceRepositoryMultiWheelTpmsTest`, `TrainingApplicationTrackingTest`, `EquipmentViewModelLifecycleTest`, `EditDeviceWheelCircumferenceTest`, and `ThemeColorCentralizationAuditTest`; add `PostWorkoutFinalizerItpmsTest`, `EquipmentTabsCircumferenceRefreshUiTest`, and `WheelCircumferenceHistoryChartUiTest` (including Light/Dark/AMOLED & `de` stress-locale `Rule 8.5` PNG captures; `0` new `src/main` reads per `REQ-PRO-049.1`).
  * Run locked incremental Gradle (`Rule 7.5`, never `--rerun-tasks`) + `:app:detekt`:
    ```bash
    ./gradlew :app:testDebugUnitTest --rerun --tests "*BANALServiceRepositoryItpmsWiringTest" --tests "*BANALServiceRepositoryMultiWheelTpmsTest" --tests "*BANALServiceRepositoryTest" --tests "*TrainingApplicationTrackingTest" --tests "*PostWorkoutFinalizer*" --tests "com.atrainingtracker.trainingtracker.ui.equipment.*" --tests "*EditDeviceWheelCircumferenceTest" --tests "*ThemeColorCentralizationAuditTest" --tests "*ArchitectureConformanceContractTest" --tests "*InterfaceSignatureDriftContractTest" --tests "*DetailedDesignParityContractTest" --tests "*SourceTextReadingAuditContractTest" --tests "*SystemLiveTrackingRequirementsContractTest" :app:assembleDebug :app:detekt
    ```
* **Step 5 — Live Emulator Smoke, `Rule 8.5` PNG Audit, Evidence Bundle & Walkthrough**: Verify on `emulator-5554` (`agent_emulator.py exec --ensure`), inspect all Light/Dark/AMOLED/`de` + emulator PNGs via `read_file`, run `tools/auto_gate.py --ticket ATT-9951 --tier tier-a --write-bundle --advance-jira`, promote `REQ-SEN-038`/`TST-SEN-038` to `[Verified]`, sync indexes, and author `docs/engineering/walkthroughs/ATT-9951_walkthrough.md`.

---

## 5. Requirement-to-Step & Test Traceability Matrix
| Requirement | Plan Step(s) | Target File(s) | Test Case | Test Suite(s) |
| :--- | :---: | :--- | :---: | :--- |
| `REQ-SEN-038.1` | Step 1 | `ItpmsSessionCoordinator.kt`, `BANALServiceRepository.kt`, `TrainingApplication.java` | `TST-SEN-038.1` | `BANALServiceRepositoryItpmsWiringTest`, `BANALServiceRepositoryMultiWheelTpmsTest`, `PostWorkoutFinalizerItpmsTest` |
| `REQ-SEN-038.2` | Step 1 | `ItpmsSessionCoordinator.kt`, `BANALServiceRepository.kt`, `TrainingApplication.java` | `TST-SEN-038.2` | `TrainingApplicationTrackingTest`, `BANALServiceRepositoryItpmsWiringTest`, `BANALServiceRepositoryTest` |
| `REQ-SEN-038.3` | Step 2 | `EquipmentRepository.kt`, `EquipmentViewModel.kt`, `EquipmentTabsScreen.kt`, `EditDeviceViewModel.kt` | `TST-SEN-038.3` | `EquipmentViewModelLifecycleTest`, `EquipmentTabsCircumferenceRefreshUiTest`, `EditDeviceWheelCircumferenceTest` |
| `REQ-SEN-038.4` | Steps 3–5 | `Color.kt`, `WheelCircumferenceHistoryChart.kt`, Living Docs | `TST-SEN-038.4` | `ThemeColorCentralizationAuditTest`, `WheelCircumferenceHistoryChartUiTest`, `WheelCircumferenceHistoryChartTest`, Governance Contracts |
