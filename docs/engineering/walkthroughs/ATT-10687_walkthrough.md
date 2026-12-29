# Stage 5 Walkthrough & Verification Report: `ATT-10687`

**Ticket**: `ATT-10687` (`3 SP`, `tier-a`, Bug) | **Target Release**: `V5.0.0` | **Gate 3**: `ATT-10885` (`GATE_PASSED`)
**Requirements**: `REQ-CON-061` (`.1`–`.4` `[Verified]`, `SYSREQ-TRK-002`) | **Tests**: `TST-CON-061` (`.1`–`.5` `[Verified]`)
**Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-10687/manifest.json`](../test_evidence/tickets/ATT-10687/manifest.json)

## 1. Summary of Implementation & Gate 3 Guardrails
- **BLE Bonding Failure Detection & Recovery (`BTLERadarDevice.java`, `1,486 / 1,500` LoC)**:
  - Reads `EXTRA_PREVIOUS_BOND_STATE` alongside `EXTRA_BOND_STATE` in `mBondStateReceiver.onReceive()`.
  - `handleBondStateChanged(addr, prevState, state)` reports `RadarStateRepository.reportV2BondingFailed(mAddress)` strictly on `!mIsShutDown && matchesDeviceAddress(mAddress, addr) && prevState == BOND_BONDING && state == BOND_NONE` (ignoring foreign/null MACs, manual unpair `BOND_BONDED -> BOND_NONE`, `BOND_NONE -> BOND_NONE`, `ERROR`, and post-`shutDown()` events).
  - Authoritative recovery calls `RadarStateRepository.markV2DeviceBonded(mAddress)` on `BOND_BONDED`, bonded `configureServices()`, watchdog `bondedNow`, and lock-free-gated first/required/failed V2 packet receipt (`!wasV2Stream || status.isRequired() || status.getHasBondingFailed()`, zero lock overhead on steady-state 4–8 Hz V2 frames — Gate 3 Guardrail 3).
- **Session-Scoped Reconnect-Loop Suppression & Failure State (`RadarState.kt` `165 / 1,500`, `RadarStateRepository.kt` `<= 660 / 1,500`)**:
  - Added `RadarV2BondingPromptMode { NONE, PAIR_REQUIRED, BONDING_FAILED }` and backward-compatible `@JvmOverloads` `RadarV2BondingStatus` defaults (`promptMode`, `hasBondingFailed` — Guardrail 5).
  - Replaced single per-connection latch with leaf `threatLock`-guarded `suppressedBondingPromptKeys`, `failedBondingKeys`, `activeFailureBannerKey`/`Address`, and atomic `_v2BondingStatus`.
  - Transient BLE ACL drop (`DISCONNECTED`/`CONNECTING`) clears `isV2BondingRequired` while preserving `suppressedBondingPromptKeys` (stopping endless *"Per Bluetooth koppeln"* loops on reconnect) and active `BONDING_FAILED` state across both `_pendingV2BondingPrompt` and `_v2BondingStatus` (Guardrail 2).
  - `applyBleConnectedLocked` clears stale prior-MAC failure banners whenever `callerKey != null && activeFailureBannerKey != null && activeFailureBannerKey != callerKey`, covering `MAC_A fail -> DISCONNECTED -> MAC_B CONNECTED` (Guardrail 1).
  - `dismissV2BondingFailure(mac)` returns `true` strictly once under `threatLock` for double-tap protection (Guardrail 4); `clearV2BondingFailureForRetry(mac)` resets failure state on manual Sensor Settings retry; `markV2DeviceBonded(mac)` clears bonding-required, failure feedback, and session suppression cleanly.
- **UI, Helper & 9-Language Parity (`RadarBluetoothBondingHelper.kt` `158`, `RadarV2BondingPromptOverlay.kt` `<= 400`, `RadarV2BondingHintCard.kt` `<= 280`, `EditDeviceDialog.kt` `1,419 / 2,004`, 9 `strings_radar.xml`)**:
  - Exposed public `RadarBluetoothBondingHelper.openBluetoothSettings()` and switched `ALREADY_BONDED` to `markV2DeviceBonded()`.
  - `RadarV2BondingPromptOverlay` renders `BONDING_FAILED` with Material 3 semantic error tokens (`errorContainer`/`onErrorContainer`/`error`/`onError`, 0 raw hex), `WarningAmber`/`Settings` icons, single-line `"Bluetooth-Einstellungen"` CTA, `READY`/`IDLE`-only `activeShownMode` tracking, and double-tap protection (Guardrail 4).
  - `RadarV2BondingHintCard` & `EditDeviceDialog` observe `hasBondingFailed` (surviving transient ACL drops via `isV2BondingRequired || hasBondingFailed`), suppress `BONDING_INITIATED` once failed, and stack retry `Button` + direct `OutlinedButton` (*Bluetooth Settings*) vertically (Guardrail 2).
  - Added 4 localized `radar_v2_bonding_*` keys (`10` total, 0 emojis) across all 9 locales (`en`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`) and synced SWE.3 `docs/architecture/detailed_design/my_btle_device.md` (`v1.0.62`).

## 2. Verification Results (Tier 1 Targeted & Contract — `161 / 161` PASS)
| Test Suite | Scope | Result |
| :--- | :--- | :---: |
| `BTLERadarDeviceTest` | `REQ-CON-061.1.3`/`.1.4` (`@Tst("TST-CON-061.5")`): `BOND_BONDING -> BOND_NONE`, spurious filter, `BOND_BONDED`/V2/bonded-reconnect recovery | `91/91 PASS` |
| `RadarStateRepositoryTest` | `REQ-CON-061.3.3`/`.1.4` (`@Tst("TST-CON-061.5")`): ACL-drop survival, reconnect-loop suppression, distinct-MAC-after-disconnect handoff, double-tap dismiss | `14/14 PASS` |
| `RadarBluetoothBondingHelperTest` | `REQ-CON-061.2`/`.1.4` (`@Tst("TST-CON-061.5")`): `openBluetoothSettings()` task flags & `ALREADY_BONDED` recovery clearing | `6/6 PASS` |
| `EditDeviceDialogRadarBondingTest` | `REQ-CON-061.3.3`/`.3.4` (`@Tst("TST-CON-061.5")`, §5.1a): Robolectric real `ACTION_BOND_STATE_CHANGED` intent delivery, overlay & card Compose UI, DE `360dp @ 130%` PNG | `12/12 PASS` |
| `TranslationParityTest` | `REQ-CON-061.4`: 9/9 locale parity (`10` `radar_v2_bonding_*` keys, 0 emojis) | `12/12 PASS` |
| `ThemeColorCentralizationAuditTest` | Zero raw hex colors in Compose UI | `7/7 PASS` |
| `ArchitectureConformanceContractTest` | Monolith LoC ceilings (`BTLERadarDevice 1,486 <= 1,500`, `EditDeviceDialog 1,419 <= 2,004`) | `16/16 PASS` |
| `DetailedDesignParityContractTest` | SWE.3 `docs/architecture/detailed_design/my_btle_device.md` (`v1.0.62`) code parity | `3/3 PASS` |

## 3. Live Emulator Verification & `Rule 8.5` Visual Inspection
- **Live `emulator-5554` (`Pixel_8_Android_15`)**: Deployed `app-play-debug.apk` via `agent_emulator.py exec --ensure` (`installPlayDebug` + cold launch `com.atrainingtracker.debug/.MainActivityWithNavigation`, `APP_PID=10078`, `CRASH_LINES=0`, zero spurious prompts).
- **`Rule 8.5` 4-Point Visual Self-Inspection (`read_file` verified)**: Inspected `ATT-10687_bonding_failed_de_360dp_themes.png` (archived in evidence bundle screenshots) and live emulator screenshot: (1) unclipped Light `360dp @ 130%`, Dark, and AMOLED layouts with uniform `12.dp` radii & borders; (2) Material 3 error palette WCAG AAA contrast across all 3 themes; (3) zero mid-word wrapping/clipping/ellipsizing — `"Bluetooth-Einstellungen"` and `"Per Bluetooth koppeln"` fit cleanly on 1 line (`<= 56.dp`) even at German `360dp @ 130%` font scale; (4) `>= 48.dp` dismiss target & stacked full-width card actions.
