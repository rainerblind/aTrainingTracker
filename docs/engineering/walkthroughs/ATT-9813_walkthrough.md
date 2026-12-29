# Stage 5 Walkthrough: ATT-9813 — Fix Multi-BLE-Radar V2 Bonding Clobbering, Light Isolation & Watchdog Recovery

* **Ticket**: `ATT-9813` (`tier-a`, escalated per `Rule 8.3`, Gate 3 `ATT-10395` **PASS**) | **Parent Epic**: `ATT-1286` | **Target Release**: `V5.0.0`
* **Requirements & Tests**: `REQ-CON-061` (`docs/requirements/req_tracking_cockpit_part3.md` `v1.0.200`, `[Verified]`) ↔ `TST-CON-061` (`docs/tests/tst_tracking_cockpit_part2.md` `v1.0.218`, `[Verified]`)
* **Deliverables**: [`ATT-9813_analysis.md`](../analysis/ATT-9813_analysis.md) | [`ATT-9813_test_spec.md`](../test_specs/ATT-9813_test_spec.md) | [`ATT-9813_plan.md`](../plans/ATT-9813_plan.md) | [`ATT-9813.md`](../tickets/ATT-9813.md)

## 1. Root Cause Resolved (2026-11-28 Pixel 10 PO Rejection `n.i.O.`)
With `>= 2` paired BLE radars (`"ATT-Rdr v2"` online unbonded RearVue 820 + an offline paired BLE radar), `DeviceManager`'s search queue ran `startSearching()`, `notifyStopSearching(false)`, `unregisterSensors()`, `disconnectFromGatt()`, and `shutDown()` on the offline radar immediately after `"ATT-Rdr v2"` connected in V2→V1 fallback. Those lifecycle calls unconditionally overwrote `RadarStateRepository`'s shared `RadarSource.BLE` slot (`CONNECTING`/`DISCONNECTED`), wildcard-cleared `setV2BondingRequired(false, null)`, and wiped `RadarLightController` / `RadarStateRepository.lightState`. Subsequent 7 Hz V1 packets restored `CONNECTED` with `isV2BondingRequired == false` permanently, hiding **both** `RadarV2BondingPromptOverlay` and `EditDeviceDialog`'s `RadarV2BondingHintCard`. Secondary gaps: transient 3.5 s `mWatchdogRunnable` expiry cleared bonding without re-asserting on V1 recovery, and `TrackingTabsScreen` restricted `isAllowedToShow` strictly to `READY`.

## 2. Production Changes & LoC Ceilings
| File | Key Change | Verified LoC / Cap |
| :--- | :--- | :---: |
| `app/src/main/java/com/atrainingtracker/banalservice/devices/radar/RadarStateRepository.kt` | Leaf-locked `activeBleOwnerKey` (retained across `DISCONNECTED_ERROR`, cleared on owner `DISCONNECTED`/`reset()`/direct `updateThreatLocked`), `updateBleDeviceThreatState` (rejects non-owner non-`CONNECTED`; post-`_threatState` distinct-owner handoff prompt reset), `clearBleConnectingState`, address-scoped `setV2BondingRequired(false, deviceAddress)`. | `574 / 1,500` |
| `app/src/main/java/com/atrainingtracker/banalservice/devices/radar/RadarLightController.kt` | Early-return `if (!wasActive) return` in `unregisterRadarDevice(device)` so offline non-owner radars never stop `SmartBrakeLightDetector` or clear `RadarStateRepository.lightState`. | `1,081 / 1,500` |
| `app/src/main/java/com/atrainingtracker/banalservice/devices/bluetooth_le/BTLERadarDevice.java` | Routed all BLE threat mutations (incl. `shutDown()`) through `publishBleState(...)` & `clearBleConnectingState(mAddress)`; address-scoped `setV2BondingRequired(false, mAddress)`; ownership-gated watchdog/disconnect light resets; `processTargets()` `CONNECTED`-before-reassert watchdog recovery (`!mIsShutDown && !mBondDeviceShutDown`, conservative null-GATT/`SecurityException` unbonded fallback). | `1,482 / 1,490` *(hard cap `1,500`)* |
| `app/src/main/java/com/atrainingtracker/banalservice/devices/radar/RadarBluetoothBondingHelper.kt` | Scopes `ALREADY_BONDED` clear to `setV2BondingRequired(false, normalizedMac)`. | `158 / 1,500` |
| `app/src/main/java/com/atrainingtracker/trainingtracker/ui/tracking/trackingtabs/TrackingTabsScreen.kt` | Widens `RadarV2BondingPromptOverlay` `isAllowedToShow` to `READY || IDLE` (preserving `TRACKING`/`PAUSED` non-burning suppression). | `1,489 / 1,500` |

## 3. Targeted Unit, Compose UI & Contract Verification (`164 / 164 PASS`, `0` warnings)
| Suite | Result | New / Key `ATT-9813` Regressions |
| :--- | :---: | :--- |
| `BTLERadarDeviceTest` | `73 / 73 PASS` | `testSecondaryOfflineRadarLifecycle_neverClobbersConnectedUnbondedV2BondingOrLightState_tstCon061_1`, `testWatchdogStarvationRecovery_reAssertsV2BondingWhenStillUnbondedAndSkipsIfBonded_tstCon061_1` |
| `RadarLightControllerTest` | `45 / 45 PASS` | `testUnregisterNonActiveRadarDevice_preservesActiveLightStateAndBrakeDetector_tstCon061_1` |
| `RadarStateRepositoryTest` | `13 / 13 PASS` | `testMultiBleRadarOwnership_nonOwnerTransitionsAndMismatchedClearsIgnored_tstCon061_1` |
| `EditDeviceDialogRadarBondingTest` | `9 / 9 PASS` | `testEndToEndLiveRearVue820FallbackWithOfflineSecondaryRadar_showsBothOverlayAndHintCard_tstCon061_3` (live `BTLERadarDevice` → `RadarStateRepository` → BOTH `RadarV2BondingPromptOverlay` & `EditDeviceDialog` `RadarV2BondingHintCard`) |
| `RadarBluetoothBondingHelperTest` | `4 / 4 PASS` | Address-scoped `ALREADY_BONDED` clear + API 33+/fallback matrix |
| `ArchitectureConformanceContractTest` | `14 / 14 PASS` | All LoC ceilings & clean-architecture invariants verified |
| `ThemeColorCentralizationAuditTest` | `6 / 6 PASS` | `0` hardcoded hex `Color(0x...)` literals outside `Color.kt` |

## 4. Live `emulator-5554` Verification & `Rule 8.5` Visual Inspection
* **Live Emulator (`Pixel_8_Android_15`, `emulator-5554`)**: Installed and launched `com.atrainingtracker.debug` (`MainActivityWithNavigation`) inside `agent_emulator.py exec --ensure` across Light and Dark UI modes (`APP_PID_LIGHT=6539`, `APP_PID_DARK=6539`, `CRASHES=NONE`, `0` `FATAL EXCEPTION`/`AndroidRuntime` errors).
* **4-Point Visual Self-Inspection (`read_file` verified on all 5 PNGs)**:
  1. `ATT-9813_bonding_prompt_light_dark_amoled.png`: Warm amber Light (`#FFE082`/`#FFA000`), Dark, and AMOLED (`#4E2C00`/`#FFB74D` on `#000000`) banners achieve WCAG 2.1 AAA contrast with balanced `12.dp` geometry, `48.dp` top-right `×`, and single-line Pair CTA.
  2. `ATT-9813_bonding_prompt_de_360dp.png`: Narrow `360dp` German (`de`) stress locale wraps cleanly on word boundaries (`"Bluetooth-Kopplung für V2\nerforderlich"`), keeps `"Per Bluetooth koppeln"` single-line (`<= 56.dp`), with zero clipping or overlap.
  3. `ATT-8731_radar_v2_bonding_card_light_dark.png`: `EditDeviceDialog` `RadarV2BondingHintCard` matches Light/Dark amber palette and typography cleanly.
  4. `ATT-9813_emulator_tracking_light.png` & `ATT-9813_emulator_tracking_dark.png`: Fully rendered Start Tracking cockpit in Light and Dark modes with crisp typography, icons, and contrast (`0` runtime/layout regressions).
* **Machine-Generated SHA-256 Evidence Bundle**: `docs/engineering/test_evidence/tickets/ATT-9813/` (populated by `tools/auto_gate.py --ticket ATT-9813 --tier tier-a --write-bundle`).
