# Stage 5: Verification Walkthrough - ATT-9931: External-Only Free Core Sensor Quota (All Smartphone Sensors + 1 External BLE/ANT+)

**Ticket**: [ATT-9931](https://atrainingtracker.atlassian.net/browse/ATT-9931) | **Parent Epic**: [ATT-5910](https://atrainingtracker.atlassian.net/browse/ATT-5910) | **Target Release**: `V5.0.0` | **Sprint Branch**: `sprint/2026-12-01_02_Spät`  
**Requirements & Tests**: `REQ-SET-083`, `REQ-SET-084` $\leftrightarrow$ `TST-SET-083`, `TST-SET-084`, `TST-LOC-001` (all `[Verified]`)  
**Feature Branch**: `feature/ATT-9931` | **Author**: Lane 1 Author (`--as agent1`) | **Date**: 2026-12-01  
**Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-9931/`](../test_evidence/tickets/ATT-9931/)

---

## 1. Summary of Implemented Changes
- **Single-Authority External Quota Policy**: Replaced `MAX_FREE_PAIRED_DEVICES = 2` with `MAX_FREE_EXTERNAL_PAIRED_DEVICES = 1` and canonical `@JvmStatic isExternalProtocol(Protocol?)` (`BLUETOOTH_LE || ANT_PLUS`) / `isExternalDevice(DeviceUiData)` in [SensorQuotaReconciliationManager.kt](../../../app/src/main/java/com/atrainingtracker/trainingtracker/monetization/SensorQuotaReconciliationManager.kt), mirrored in [DevicesDatabaseManager.java](../../../app/src/main/java/com/atrainingtracker/banalservice/database/DevicesDatabaseManager.java) (`1,657/1,671` LoC) and [ProFeatureManager.kt](../../../app/src/main/java/com/atrainingtracker/trainingtracker/monetization/ProFeatureManager.kt).
- **External-Only Repository Safety & Pre-Swap Ordering**: Added DRY `getPairedExternalDevices()` and guarded `reconcilePairedDevices()` strictly to `isExternalDevice(device) && device.id !in keepDeviceIds` in [DeviceDataRepository.kt](../../../app/src/main/java/com/atrainingtracker/banalservice/ui/devices/devicedata/DeviceDataRepository.kt) (`928/940` LoC) so internal smartphone sensors can never be unpaired. In [DeviceListViewModel.kt](../../../app/src/main/java/com/atrainingtracker/banalservice/ui/devices/devicelist/DeviceListViewModel.kt), `onPairedChanged()` intercepts strictly external pairing at `>= 1` paired external device, and `executeSwapAndPair()` invokes `reconcilePairedDevices(setOf(unpairDeviceId, candidateDeviceId))` **before** `swapPairedDevice()` on Free tier when `> 1` external sensors exist (eliminating the Gate 3 remote-clamping race).
- **Hardware Connection Clamping & Discovery Auto-Pair Gate**: In [DeviceManager.java](../../../app/src/main/java/com/atrainingtracker/banalservice/devices/DeviceManager.java) (`1,670/1,708` LoC), clamped Free-tier `createPairedRemoteDevices`, `startSearchForPairedDevices`, and remote `pairingChanged` to `MAX_FREE_EXTERNAL_PAIRED_DEVICES = 1` while leaving internal smartphone devices unclamped, and gated both ANT+ and BLE `onNewDeviceFound` callbacks via `shouldAutoPair = !isFreeTierQuotaRestricted() || !mDeviceDataRepository.hasPairedRemoteDevices()`.
- **UI Sheets, Global Mount & 9-Locale Copy**: Replaced `KeepTwoSensorsBottomSheet.kt` with single-select `RadioButton` [KeepExternalSensorBottomSheet.kt](../../../app/src/main/java/com/atrainingtracker/banalservice/ui/devices/devicelist/KeepExternalSensorBottomSheet.kt) (`265/295` LoC, `MAX_FREE_EXTERNAL_PAIRED_DEVICES` header count, `actions = null` top-right close icon, Rule 73 stacked full-width `Button` + `FilledTonalButton`, shared `QuotaSensorChoiceRow`/`QuotaFreeTrialHintBanner`, external BLE/ANT+ `@Preview`s), updated [SwapOrUpgradeDialog.kt](../../../app/src/main/java/com/atrainingtracker/banalservice/ui/devices/devicelist/SwapOrUpgradeDialog.kt) (`152/195` LoC), wired [ATrainingTrackerApp.kt](../../../app/src/main/java/com/atrainingtracker/trainingtracker/ui/navigation/ATrainingTrackerApp.kt) & [MainActivityWithNavigation.kt](../../../app/src/main/java/com/atrainingtracker/trainingtracker/activities/MainActivityWithNavigation.kt), and updated all 10 quota strings across all 9 `res/values*/strings.xml` locales (zero emojis, appreciative copy, `%1$s`/`%1$d/%2$d` parity).
- **Living Documentation**: Promoted `REQ-SET-083`/`REQ-SET-084` (`v1.0.82`) and `TST-SET-083`/`TST-SET-084` (`v1.0.82`) to `[Verified]`; synced [docs/architecture.md](../../architecture.md) §4.7, [docs/architecture/detailed_design/banal_service.md](../../architecture/detailed_design/banal_service.md) §3/§4.4, and stale citations in `REQ-SET-115`, `TST-SET-117`, and `REQ-UI-149`.

---

## 2. Automated Verification Results
- **Tier-1 Targeted Unit, Compose UI & Contract Suite (`118 / 118 PASS`, 0 failures, 0 errors, 0 skipped across 21 suites)**:
  - `SensorQuotaReconciliationManagerTest` (`10/10`), `ProFeatureManagerTest` (`8/8`), `DeviceDataRepositoryQuotaTest` (`2/2`), `DeviceListViewModelQuotaTest` (`11/11`, incl. `coVerifyOrder` pre-swap ordering), `DeviceListViewModelPairingTest` (`7/7`), `DeviceListViewModelPriorityTest` (`5/5`), `DeviceListViewModelFilterTest` (`1/1`), `DeviceFilterCriteriaTest` (`6/6`), `DeviceSortOrderTest` (`6/6`), `DeviceListScreenContractTest` (`1/1`), `DeviceManagementUiTest` (`2/2`).
  - `DeviceManagerQuotaClampingTest` (`3/3`), `DeviceManagerDiscoveryTest` (`7/7`, incl. Free 2nd-remote discovery gate & Pro auto-pair), `ControlTrackingViewModelQuotaTest` (`4/4`).
  - `QuotaDialogsUiTest` (`5/5`), `SwapOrUpgradeDialogContractTest` (`3/3`), `SupporterTrialUiTest` (`4/4`), `TranslationParityTest` (`12/12`), `ArchitectureConformanceContractTest` (`14/14`), `DetailedDesignParityContractTest` (`3/3`), `UiReflectionOnlyTestAuditContractTest` (`4/4`).
- **Governance & Automated Gate**: `python3 tools/verify_requirement_governance.py` and `python3 tools/auto_gate.py --ticket ATT-9931 --tier tier-a --base-ref sprint/2026-12-01_02_Spät --write-bundle` executed and passed (`1,480/1,480` dependent Android unit tests across `166` JUnit XML suites, `15/15` Python tests, `0` Detekt findings, `0` LoC cap violations, SHA-256 evidence bundle written).

---

## 3. Visual (`Rule 8.5`) & Live Emulator Verification
- **Robolectric Stress-Locale Compose Renders (`360.dp`, Light & Dark, visually inspected via `read_file`)**:
  - `ATT-9931_quota_dialogs_en_360dp.png`, `ATT-9931_quota_dialogs_de_360dp.png`, `ATT-9931_quota_dialogs_pl_360dp.png` (authentic `SwapOrUpgradeSheetBody` & `KeepExternalSensorSheetBody`): verified crisp Light/Dark contrast, single-select `RadioButton` rows, Rule 73 full-width stacked primary/secondary CTAs, top-right close `X` on `KeepExternalSensorBottomSheet`, zero mid-word wraps or single-character orphan breaks in `en`/`de`/`pl`, and zero clipping.
- **Live Target Verification (`emulator-5554` via `agent_emulator.py exec --ensure`)**:
  - Installed `:app:assembleDebug` (`app-debug.apk`), launched `MainActivityWithNavigation`, opened Drawer -> **Equipment -> Devices**, and toggled **ATT Fused** ON while **Altitude from Pressure** and **Google Location (Fused)** were already paired on Free tier.
  - Verified all 3 internal smartphone sensors paired & connected simultaneously without triggering `SwapOrUpgradeDialog` (`ATT-9931_emulator_devices.png`, visually inspected via `read_file`), with `adb -s emulator-5554 logcat -b crash -d` reporting `0` crash lines.

---

## 4. Rollback & Branch Hygiene
- All changes are isolated on `feature/ATT-9931` (intact, unmerged — ready for Stage 6 Cold Final Review & post-PASS atomic squash onto `sprint/2026-12-01_02_Spät`). Zero SQLite schema migrations (`Devices.db` unchanged).
