# Stage 5: Verification & Walkthrough - ATT-9951: Wheel Circumference Persistence Lifecycle, Reactive Chart Refresh & High-Contrast Palette

**Ticket**: `ATT-9951` (`3 SP`, `Bug`, `severity-major`, `tier-a`) | **Parent Epic**: `ATT-166` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-01_03_Nacht` (carryover from `2026-12-01_02_Spät`) | **Branch**: `feature/ATT-9951` | **Gate 3**: `ATT-9991` (`Erledigt`)  
**Requirements Verified**: `REQ-SEN-038` (`REQ-SEN-038.1`–`.4`) | **Tests Verified**: `TST-SEN-038` (`TST-SEN-038.1`–`.4`)  
**Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-9951/manifest.json`](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/docs/engineering/test_evidence/tickets/ATT-9951/manifest.json)  
**Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-01

---

## 1. Summary of Changes & LoC Budget Compliance
* **iTPMS Snapshot Discard & Synchronous Mode Tracking (`REQ-SEN-038.1`, `.2`)**:
  * `ItpmsSessionCoordinator.kt` (`424 / 425` LoC): Added `discardPendingPersist()` under `itpmsLock` and DRY `liveLockedFallbackMeters()` (`<= 120` chars/line, `0` Detekt issues).
  * `BANALServiceRepository.kt` (`1,294 / 1,300` LoC): Replaced async `_trackingMode.value` reads with synchronous `@Volatile lastObservedTrackingMode`, split `wasIdle`/`isActive` locals so Auto-Pause starts (`READY -> PAUSED -> TRACKING`) trigger `onTrackingStarted()` once while late-init `TRACKING -> PAUSED` never wipes sparklines, and added `discardPendingItpmsSnapshot()` preserving 0-arg `clearBreadcrumbs()`.
  * `TrainingApplication.java` (`1,994 / 2,000` LoC): Calls `discardPendingItpmsSnapshot()` after `clearBreadcrumbs()` on `resetTrackingStateOnAbort()`, `onTrackingAborted()`, `!TrackerService.isRunning()` stops, and `!cResumeFromCrash` `startTracking()`, while preserving pending snapshots across active running `stopTracking()` for async `PostWorkoutFinalizer`.
* **Reactive Circumference History Observation (`REQ-SEN-038.3`)**:
  * `EquipmentRepository.kt` (`379 / 380` LoC): Added buffered `circumferenceHistoryChanged: SharedFlow<Long?>` + `notifyCircumferenceHistoryChanged(equipmentId)` emitted with `equipmentId` (or `null` for multi-bike resets, never `deviceId`) and reset in `resetForTesting()`.
  * `EquipmentViewModel.kt` (`538 / 540` LoC) & `EquipmentTabsScreen.kt` (`829 / 850` LoC): Replaced main-thread `remember(item.id)` with off-main-thread `selectedCircumferenceHistory: StateFlow`, `observeCircumferenceHistory(id)` (clearing Bike A immediately on switch/dismiss), live `circumferenceHistoryChanged` collector, `DisposableEffect(viewModel)` cleanup on screen disposal (`observeCircumferenceHistory(null)`), and post-reset refresh preserving `REQ-SEN-036.4` (`0` fake `2105 mm` writes).
  * `EditDeviceViewModel.kt` (`704 / 710` LoC): Extracted `cancelObservers()` cancelling `ertsObserverJob`, `historyLoadJob`, and `historyObserverJob` (`collectLatest` on `circumferenceHistoryChanged`) in `loadInitialDeviceData()`, `discardDraft()`, and `saveChanges()`.
* **Centralized High-Contrast Palette & Previews (`REQ-SEN-038.4`)**:
  * `Color.kt` (`1,062 / 1,070` LoC post-`ATT-9835` rebase, `+49` delta) & `WheelCircumferenceHistoryChart.kt` (`328 / 360` LoC): Added `TTColor.WheelCircumferenceChartPalette` Light (`#1565C0`, `#BF360C`, `#00796B`) and Dark/AMOLED (`#64B5F6`, `#FF8A65`, `#4DB6AC`) tokens via `TelemetryGraphColor.isDarkSurface(MaterialTheme.colorScheme)`, bound both legend dots and Canvas curves, and added Light/Dark/AMOLED `@Preview`s. Zero DB schema or string changes.

---

## 2. Verification Matrix (Tier-1 Targeted + Visual & Live Emulator)
**Explicit Scope**: Tier-1 targeted unit, behavioral Compose UI, and governance contract suites (`17` suites, `133/133` PASS, `0` failures, `0` errors, `0` skipped) + `:app:detekt` (`0` findings) + `:app:assembleDebug` + `Rule 8.5` PNG audit + live `emulator-5554` verification + `tools/auto_gate.py --ticket ATT-9951 --tier tier-a --write-bundle`.

| Suite / Verification Target | Result | Coverage (`TST-SEN-038.1`–`.4`) |
| :--- | :---: | :--- |
| `BANALServiceRepositoryItpmsWiringTest` | **22 / 22 PASS** | `TST-SEN-038.1` (Front/Rear + fallback across `clearBreadcrumbs()` ×2, 0 dupes), `TST-SEN-038.2` (Auto-Pause `READY->PAUSED->TRACKING`, late-init `TRACKING->PAUSED`, `discardPendingItpmsSnapshot()`) |
| `PostWorkoutFinalizerItpmsTest` & `PostWorkoutFinalizerTest` | **13 / 13 PASS** | `TST-SEN-038.1` end-to-end `PostWorkoutFinalizer.finalizeLiveSession()` Front/Rear `SOURCE_GNSS_AUTO` persistence after duplicate `clearBreadcrumbs()` + idempotency |
| `TrainingApplicationTrackingTest` | **23 / 23 PASS** | `TST-SEN-038.2` `discardPendingItpmsSnapshot()` on abort, idle-stop, fresh start, NOT on running stop |
| `BANALServiceRepositoryTest` & `MultiWheelTpmsTest` | **11 / 11 PASS** | Preserved 0-arg `clearBreadcrumbs()` ABI & dual-wheel iTPMS wiring |
| `EquipmentViewModelLifecycleTest` & `EquipmentTabsCircumferenceRefreshUiTest` | **9 / 9 PASS** | `TST-SEN-038.3` behavioral Compose (`createComposeRule()`) in-place chart refresh, bike-switch immediate clear, zero fake `2105 mm` writes |
| `EditDeviceWheelCircumferenceTest` | **14 / 14 PASS** | `TST-SEN-038.3` `equipmentId`/`null`-keyed emits (never `deviceId`), `collectLatest`/`historyLoadJob` cancellation & `discardDraft()` cleanup |
| `ThemeColorCentralizationAuditTest` | **6 / 6 PASS** | `TST-SEN-038.4` WCAG 2.1 AA `>= 4.5:1` on White/`#F0F1F6`/Dark/AMOLED, `0` inline hex colors outside `Color.kt` |
| `WheelCircumferenceHistoryChartUiTest` & `WheelCircumferenceHistoryChartTest` | **5 / 5 PASS** | `TST-SEN-038.4` pixel verification + `Rule 8.5` Light/Dark/AMOLED & `de` 360dp PNGs (`ATT-9951_chart_light_dark_amoled.png`, `ATT-9951_chart_de_360dp.png`) |
| 5 Governance & Architecture Contract Suites | **30 / 30 PASS** | `ArchitectureConformanceContractTest` (14), `DetailedDesignParityContractTest` (3), `InterfaceSignatureDriftContractTest` (3), `SourceTextReadingAuditContractTest` (6), `SystemLiveTrackingRequirementsContractTest` (4) |
| `:app:detekt` + `:app:assembleDebug` + `emulator-5554` | **PASS (`0` crashes)** | `0` Detekt issues; deployed `app-debug.apk` on `emulator-5554` (`agent_emulator.py exec --ensure`), opened `Bikes & Shoes` -> `EditEquipmentDialog` -> `WheelCircumferenceHistoryChart`, tapped `"Tires Just Pumped (Set Baseline)"`, `CRASH_LOG_LEN=0`, verified `ATT-9951_emulator_edit_bike_chart.png` via `read_file` |

---

## 3. Rule 8.5 Visual Inspection & Acceptance Criteria Sign-Off
* **4-Point Visual Self-Inspection (`read_file` on all 3 PNGs)**: (1) *Geometry*: clean card margins, gridlines, vertices, and action bar insets; (2) *Color Mapping*: unmistakable Royal Blue `#1565C0` vs. Deep Orange `#BF360C` (Light) and Sky Blue `#64B5F6` vs. Coral-Orange `#FF8A65` (Dark/AMOLED) matching legend dots 1:1; (3) *Typography*: all EN and 360dp DE labels (`Abrollumfang- & Reifendruckverlauf`, `Vorderrad`, `Hinterrad`, `Radsensor`, `Reifen gerade aufgepumpt (Baseline setzen)`) fit without mid-word breaks or clipping; (4) *Touch Ergonomics*: full-width Reset Baseline CTA `>= 48dp` cleanly separated below plot.
* **AC-1 (End-to-End Front & Rear History Persistence Across Stop Race)**: **MET** (`BANALServiceRepositoryItpmsWiringTest`, `PostWorkoutFinalizerItpmsTest`).
* **AC-2 (Zero Duplicate/Stale Persistence Across Aborts & Auto-Pause Starts)**: **MET** (`TrainingApplicationTrackingTest`, `BANALServiceRepositoryItpmsWiringTest`).
* **AC-3 (Immediate Reactive Chart Refresh in `EditEquipmentDialog` & `EditDeviceDialog`)**: **MET** (`EquipmentViewModelLifecycleTest`, `EquipmentTabsCircumferenceRefreshUiTest`, `EditDeviceWheelCircumferenceTest`, live `emulator-5554`).
* **AC-4 (High-Contrast Distinct Front vs. Rear Chart Colors Across Light, Dark & AMOLED)**: **MET** (`ThemeColorCentralizationAuditTest`, `WheelCircumferenceHistoryChartUiTest`, 3 `Rule 8.5` PNGs).
* **Stage 6 Bounce 1/5 Heal (Rebased onto `sprint/2026-12-01_03_Nacht` `8d11a6f5`)**: Extracted `EditDeviceViewModel.cancelObservers()` invoked from `saveChanges()` (in addition to `loadInitialDeviceData()`/`discardDraft()`) so saved dialogs never leak `historyObserverJob`, added `DisposableEffect(viewModel)` cleanup in `EquipmentTabsScreen.kt` releasing `observedHistoryEquipmentId` on screen disposal, and added regression assertions in `EditDeviceWheelCircumferenceTest` and `EquipmentTabsCircumferenceRefreshUiTest#testEquipmentTabsScreen_disposalClearsActiveCircumferenceObserver_tstSen038_3` (**85 / 85 PASS** across 9 targeted Bounce 1/5 suites + `:app:detekt` `0` findings + refreshed SHA-256 evidence bundle).
