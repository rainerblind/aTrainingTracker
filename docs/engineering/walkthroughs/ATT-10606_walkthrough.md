# Stage 5 Verification Walkthrough: ATT-10606 — RearVue 820 Hardware Threat-Flash Policy, Pause Debounce Flush & EditDeviceDialog Clarity

**Ticket**: [ATT-10606](https://atrainingtracker.atlassian.net/browse/ATT-10606) (`5 SP`, `Bug`, `tier-a`, `severity-major`) | **Epic**: [ATT-1286](https://atrainingtracker.atlassian.net/browse/ATT-1286) | **Target Release**: `V5.0.0`  
**Branch**: `feature/ATT-10606` (preserved intact for Stage 6 Cold Review) | **Gate 3**: `ATT-10645` (`Erledigt`, Rev 1 PASS)  
**Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-10606/`](../test_evidence/tickets/ATT-10606/) | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-17

---

## 1. Summary of Changes
1. **RearVue 820 BLE `0x04` System Settings RMW & Write-Kind Isolation (`REQ-CON-077.1`)**:
   - Added pure-JVM `RearVueSystemSettingsCodec.kt` (`108` LoC), leaf-locked `RearVueSystemSettingsSession.kt` (`122` LoC), `RadarLightAtomicSaveLatch.kt` (`86` LoC), and MAC-keyed `RadarHardwareCapabilityStore.kt` (`111` LoC); extended `RadarLightDeviceClient.kt` (`54` LoC) with default `supportsHardwareThreatFlash()` / `setHardwareThreatFlashEnabled()`.
   - Updated `BTLERadarDevice.java` (`1,438 / 1,500` LoC) to query `[0x04]` on `6a4e2f11` post-CCCD/DIS registration, cache `threatMode`/`brakeLight`/`orientation`/`reservedHigh`, defer pre-query writes until `20 04 00` arrives (zero default-0 clobber), isolate `0x04` vs `0x06` write completions via payload byte-0 primary discrimination with timeout FIFO drain, and gate strictly on non-StVZO `6a4e2f11` peripherals.
   - Updated `tools/ble_radar_simulator.py` (`6a4e2f11`) to handle `[0x04]` queries/writes with updated `20 04 00` indications and `--stvzo` clamping (`threat_mode = 0`).
2. **Per-Category Hardware Threat-Flash Policy & Pause Debounce Flush (`REQ-CON-077.2`, `.3`)**:
   - Added `radarHardwareThreatFlashInOff` (`false`), `radarHardwareThreatFlashInAuto` (`false`), `radarHardwareThreatFlashInFixed` (`true`), and atomic `updateRadarLightAndThreatFlashConfig()` across `TuningPreferencesDefaults.kt` (`329` LoC) and `TuningPreferencesDataStore.kt` (`2,326` LoC).
   - Updated `RadarLightController.kt` (`1,219` LoC) with outside-`controllerLock` capability reads, reconnect dedup reset, async `0x04` write-failure retry latch clearing (`onHardwareThreatFlashWriteFailed`), stale-policy echo suppression (`RadarLightAtomicSaveLatch.kt`), and `onWorkoutPaused()` debounce flush for pending `OFF` and `AUTO` taps while keeping `SmartRadarLightEngine` vehicle-approach escalation active during auto-pause.
3. **`EditDeviceDialog` Automatik Info, Capability-Gated Switches, Wrap Fix & 9-Locale Parity (`REQ-CON-077.4`, `.5`)**:
   - Added `RadarLightEditDeviceExtras.kt` (`265` LoC: `RadarLightAutomationInfoCard`, `RadarHardwareThreatFlashCard`, `shouldShowHardwareThreatFlashControls()`) wired into `EditDeviceDialog.kt` (`1,393` LoC) and atomic Save/Cancel draft handling in `EditDeviceViewModel.kt` (`891` LoC) with `persistedDeviceIdentity` live-rename stability and strict ANT+/StVZO/legacy exclusion.
   - Updated `RadarLightModeGrid.kt` (`344` LoC) to `labelMedium` + `Hyphens.Auto` (`8.dp` horizontal padding, `6.dp` spacer), eliminating DE `"Nacht-Blinken"` orphan wraps while keeping `RadarLightQuickSwitchSheet` non-scrolling (`<= 480 dp`).
   - Added 8 new keys across all 9 `app/src/main/res/values*/strings_radar.xml` locales (zero inline Unicode emojis, code-grounded against `SmartRadarLightEngine.computeTargetMode()`), updated SWE.3 `my_btle_device.md` (`v1.0.40`), SYS traceability (`v2.0.60`), and promoted `REQ-CON-077` (`v1.0.243`) / `TST-CON-078` (`v1.0.32`) to `[Verified]`.

---

## 2. Verification Evidence (`184/184` Tier-1 Targeted Android/Compose + `13/13` Python Simulator + Live `emulator-5554` + `Rule 8.5` Visual Inspection)
* **Visual Self-Inspection (`Rule 8.5`, all 3 PNGs inspected via `read_file`, `720px <= 720px`, `<= 250 KB`, distinct MD5)**:
  - [`ATT-10606_edit_device_de_light.png`](img/ATT-10606_edit_device_de_light.png) (`720x1258`, `51.4 KB`) & [`ATT-10606_edit_device_de_dark.png`](img/ATT-10606_edit_device_de_dark.png) (`720x1251`, `57.0 KB`): Verified Light & Dark M3 tokens, single-line `"Nacht-Blinken"` / `"Aktiv: Aus (Nur Radar)"` with zero mid-word orphan breaks, code-grounded `So funktioniert Automatik` copy (Day: `Aus` / `Dauerlicht (25 lm)` / `Tag-Blinken (100 lm)`; Night/Dusk/Tunnel: `Peloton (8 lm)` / `Dauerlicht (25 lm)` / `Nacht-Blinken (40 lm Blendschutz, nie Tag-Blinken)`), and clean touch ergonomics across the 3 hardware threat-flash switches.
  - [`ATT-10606_quick_switch_de_amoled.png`](img/ATT-10606_quick_switch_de_amoled.png) (`720x569`, `87.3 KB`): Verified true-black AMOLED rendering, single-line `"Nacht-Blinken"`, compact non-scrolling Quick-Switch layout (`<= 480 dp`), and zero hardware threat-flash switches in Quick-Switch.
* **Live `emulator-5554` Smoke Verification** (`python3 tools/agent_emulator.py exec --ensure -- ...`): Installed `app-play-debug.apk`, cold-launched `com.atrainingtracker.debug/...MainActivityWithNavigation` (`Status: ok`, `APP_PID=4369`), verified `CRASH_LOG=NONE` and `MAIN_LOG_ERRORS=NONE`.

| Verification Suite / Check (Explicit Tier-1 Scope) | Result | Key Assertions Verified (`TST-CON-078.1`–`.5`) |
| :--- | :---: | :--- |
| `BTLERadarDeviceTest` | `78/78 PASS` | `TST-CON-078.1`: Post-DIS `0x04` query, `20 04 00` parse, RMW `0x0A`/`0x04` preservation, deferred pre-query latch, byte-0-primary `0x04`-vs-`0x06` isolation & FIFO self-healing, StVZO/legacy gating. |
| `RadarLightControllerTest` & `SmartRadarLightEngineTest` | `48/48` & `11/11 PASS` | `TST-CON-078.2`/`.3`: `OFF`/`AUTO`/`FIXED` policy dispatch & dedup, reconnect reset, stale-policy echo suppression, `onWorkoutPaused()` debounce flush (`OFF` & `AUTO`) preserving auto-pause vehicle escalation. |
| `TuningPreferencesDataStoreRadarLightControlModeTest` | `6/6 PASS` | `TST-CON-078.2`: Fresh defaults (`false/false/true`), round-trip persistence, atomic combined `updateRadarLightAndThreatFlashConfig()`. |
| `EditDeviceDialogRadarLightTest` & `EditDeviceDialogDraftLocaleRotationTest` | `9/9` & `4/4 PASS` | `TST-CON-078.4`/`.5`: Automatik info card (`createComposeRule()`), RearVue/StVZO/`RTL515`/`RVR315`/ANT+ gating, live-rename stability, atomic Save/Cancel draft, DE `360 dp` `"Nacht-Blinken"` single-line height parity, `Rule 8.5` PNG export. |
| `RadarLightQuickSwitchSheetTest` & `TranslationParityTest` | `13/13` & `12/12 PASS` | `TST-CON-078.5`: Non-scrolling Quick-Switch (`<= 480 dp`, zero threat-flash switches) & 9-locale `strings_radar.xml` parity (0 inline emojis). |
| `DetailedDesignParityContractTest` & `tools/test_ble_radar_simulator.py` | `3/3` & `13/13 PASS` | `TST-CON-078.1`/`.5`: SWE.3 `my_btle_device.md` parity & simulator `0x04` query/write/StVZO clamp. |
| `verify_requirement_governance.py` & `tools/auto_gate.py --tier tier-a --write-bundle` | `PASS` | 100% shard/index/SYSREQ/PNG-cap/code-grounding parity, zero Detekt/compiler regressions, SHA-256 bundle archived in `docs/engineering/test_evidence/tickets/ATT-10606/`. |

### Stage 6 Bounce 1/5 Healing Notes
1. Wired `RadarLightController.onHardwareThreatFlashWriteFailed(this)` from `BTLERadarDevice.onCharacteristicWriteCompleted()` on non-zero `0x04` GATT status so same-polarity transitions retry cleanly (covered in `BTLERadarDeviceTest` & `RadarLightControllerTest`).
2. Removed dead `TextLayoutResult` stub in `EditDeviceDialogRadarLightTest`, added authentic `SemanticsActions.GetTextLayoutResult` overflow/orphan-wrap assertions on DE `"Nacht-Blinken"`, and added dedicated `nl-rNL-w360dp` Compose test `testRadarLightModeGrid_nlNachtknipperenZeroMidWordWrap_tstCon078_5` (`7/7` `@Tst("TST-CON-078.*")`).
3. Added `@OptIn(ExperimentalCoroutinesApi::class)` clearing all 3 `UnconfinedTestDispatcher` compiler warnings and removed unused `BTLERadarDevice.SYSTEM_SETTINGS_QUERY_TIMEOUT_MS` and `RearVueSystemSettingsSession.prepareQuery()`.
