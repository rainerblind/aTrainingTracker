# Stage 5 Verification Walkthrough: `ATT-11049`

**Ticket**: `ATT-11049` (`3 SP`, `tier-a`, Target Release `V5.0.1`) | **Branch**: `feature/ATT-11049` | **Gate 3**: `ATT-11094` (`GATE_PASSED`)  
**Requirements**: `REQ-CON-084` (`.1`–`.5`, `[Verified]`) | **Tests**: `TST-CON-085` (`.1`–`.4`, `[Verified]`) | **SWE.3**: `docs/architecture/detailed_design/my_btle_device.md` (`v1.0.70`)

## 1. Summary of Changes & Gate 3 Invariants Enforced
- **Signal-Driven `1%` Decoder (`BlePowerBalanceDecoder.kt`, `260 / <= 270` LoC)**: Deleted `isKnownOnePercentDevice` and `ZW_NUMERIC_PREFIX_REGEX`. Preserved `V5.0.0` bits `16..17` storage codes (`STANDARD_HALF_PERCENT(0)`, `USER_OPTED_OUT_HALF_PERCENT(1)`, `AUTO_CORRECTED_ONE_PERCENT(2)`, `3 -> 0`, zero DB migration). Implemented leaf-`@Synchronized` 15-sample true sliding ring buffer (`powerWatts >= 25 W`, zero `> 100`, `mean in [35.0, 65.0]`, `>= 12/15` in `[25, 75]`) + session `raw > 100` veto + cumulative `>= 3` active `raw in 101..200` self-heal with atomic proof/counter/buffer reset, preserving `power == 0 && raw == 100 -> 50.0%` coasting neutral, `Bit 1` inversion, and `0..200` bounds.
- **Shared RMW Monitor, Off-Main Async Persistence & Cache Sync (`BikePowerSensorsHelper.java` `255 / <= 255`, `BTLEBikePowerDevice.java` `943 / <= 955`, `DeviceData.kt` `418 / <= 420`, `DeviceDataRepository.kt` `1,144 / <= 1,145`)**:
  - Synchronized all `getBikePowerSensorFlags -> merge -> putBikePowerSensorFlags` RMW sections across `BTLEBikePowerDevice.persistBalanceScaleModeAsync()` (with post-read `mIsShutDown || gen != expectedGen` guard inside monitor), `BTLEBikePowerDevice.onOtherCharacteristicUpdate()` (`0x2A65`), and `DeviceDataRepository.persistBlePowerBalanceScaleIfChanged()` on `BikePowerSensorsHelper.BIKE_POWER_SENSOR_FLAGS_LOCK`.
  - Removed DB name/manufacturer identity cache; lazily initialized daemon `"BTLEPowerBalance-DB-IO"` `ExecutorService` on first persistence dispatch (zero constructor thread allocation; `shutdownNow()` in `shutDown()`; injectable test `Executor`) and logged `deviceId` in bounded `Log.i` diagnostics.
  - Registered downward-safe `PowerBalanceScalePersistedListener` in `DeviceDataRepository.companion.init` updating both `powerFeaturesFlags` and `powerFeatures` strictly on existing `INSTANCE?._allDevices` without cold-creating singleton.
- **Conditional Explanatory Card & 9-Locale Parity (`PowerMeterBalanceScaleSection.kt` `154 / <= 165`, `EditDeviceDialog.kt` `1,295 / <= 1,295`, `EditDeviceViewModel.kt` `988 / <= 990`, 9× `strings.xml`)**:
  - Gated `PowerMeterBalanceScaleSection` via `shouldShowPowerBalanceScaleSection` so compliant BLE (`STANDARD_HALF_PERCENT`), balance-less BLE, and ANT+ meters render zero balance-scaling UI.
  - Rendered explanatory M3 `Card` (`Icons.Default.Info` + subtitle) + `AttFusedToggleRow(..., enabled = true, disabledHint = "", showDisabledHint = false)` toggling `AUTO_CORRECTED_ONE_PERCENT (ON)` <-> `USER_OPTED_OUT_HALF_PERCENT (OFF)` staged in draft (`REQ-UI-2799.2`).
  - Updated all 9 locales (`en, de, es, fr, it, ja, nl, pl, pt`) across 3 active `formatted="false"` keys (`_title`, `_subtitle`, `_toggle`, zero emojis) and pruned 3 unused 3-way keys (`_auto`, `_half_percent`, `_one_percent`).
- **Untouched Invariants**: `DevicesDatabaseManager.java` (`DB_VERSION = 21`), `BANALService.java`, `ANTBikePowerDevice.java`, `BTSearchForNewDevicesEngine.java`.

## 2. Automated Verification Results
- **Tier-1 Targeted Suite (`--verify-warm`, `:app:testPlayDebugUnitTest --rerun`)**: **140/140 PASS (0 fail, 0 err, 0 skip)** across 13 suites (`11/11` `@Tst("TST-CON-085.*")` methods):
  - `BlePowerBalanceDecoderTest` (`2/2`), `BTLEMeasurementParsingTest` (`30/30`), `BTSearchForNewDevicesEngineTest` (`29/29`), `BTLEBikePowerControlPointTest` (`4/4`), `BTLEBikePowerDeviceWatchdogTest` (`4/4`), `ANTBikePowerDeviceTest` (`10/10`)
  - `DeviceDataRepositoryPowerBalanceScaleTest` (`2/2`), `EditDeviceViewModelTest` (`9/9`), `EditDevicePowerBalanceScaleUiTest` (`3/3`), `EditDevicePowerMeterCalibrationUiTest` (`11/11`)
  - `TranslationParityTest` (`12/12`, 9/9 locales), `ArchitectureConformanceContractTest` (`21/21`), `DetailedDesignParityContractTest` (`3/3`)
- **Automated Quality Gate & SHA-256 Evidence Bundle**: `docs/engineering/test_evidence/tickets/ATT-11049/manifest.json` (`auto_gate.py --ticket ATT-11049 --tier tier-a --write-bundle`).

## 3. Live `emulator-5554` & `Rule 8.5` Visual Inspection Summary
All 5 PNGs were downscaled `<= 720 px` / `<= 250 KB` and visually inspected via `read_file`:
1. `docs/engineering/walkthroughs/img/ATT-11049_en_light_balance_card.png` (`656×1244`, `112 KB`): Robolectric Light EN composite confirming compliant BLE & ANT+ meters hide the section while affected BLE meters render the explanatory card + Switch ON cleanly.
2. `docs/engineering/walkthroughs/img/ATT-11049_de_light_130_balance_card.png` (`656×530`, `63 KB`): Robolectric Light DE at `130%` font scale (`360dp`); caught & fixed initial mid-word wrap (`"Abweich / ung"` -> `"1%-Balance:\nFirmware-Abweichung"` + `"1%-Balance-Korrektur\nanwenden"`), re-verified zero mid-word breaks.
3. `docs/engineering/walkthroughs/img/ATT-11049_pl_dark_130_balance_card.png` (`656×518`, `61 KB`): Robolectric Dark PL at `130%` font scale (`360dp`); clean wrapping (`"Wykryto odchylenie firmware\nbalansu 1%"`, `"Stosuj korektę balansu 1%"` + Switch OFF).
4. `docs/engineering/walkthroughs/img/ATT-11049_emulator_compliant_hidden.png` (`720×1600`, `143 KB`): Live `emulator-5554` `EditDeviceDialog` for seeded `Assioma Duo` (`flags = 5`, `STANDARD_HALF_PERCENT`) — shows `• Pedal Power Balance` with **zero** balance-scaling UI.
5. `docs/engineering/walkthroughs/img/ATT-11049_emulator_affected_card.png` (`720×1600`, `171 KB`): Live `emulator-5554` `EditDeviceDialog` for seeded `ZW73-59847` (`flags = 131077`, `AUTO_CORRECTED_ONE_PERCENT`) — displays explanatory M3 card + Switch ON; tapping Switch OFF (`true -> false`) + Save persisted `131077 -> 65541` (`USER_OPTED_OUT_HALF_PERCENT`, bits `0` & `2` preserved) in `Devices.db` while `Assioma Duo` remained `5` (`PID=10721`, `CRASH_LINES=0`).

## 4. Residual Field Verification (`Rule 7.6`)
- Physical BLE cycling power meter live pedaling stream (`ZW73-59847` 15-packet auto-detection from fresh `STANDARD_HALF_PERCENT` state & compliant `Assioma Duo` multi-minute ride non-false-positive check) remains for PO field verification on Pixel 10.
