# Stage 2: Requirement & Test Specification — ATT-9813 (PO-Rejection Follow-Up, Rev 1)

**Ticket**: [ATT-9813](https://issue-tracker/ATT-9813) | **Parent Epic**: [ATT-1286](https://issue-tracker/ATT-1286)  
**Target Release**: `V5.0.0` | **Branch**: `feature/ATT-9813` | **Risk Tier**: `tier-a` (`Rule 8.3`, 2 SP)  
**Author**: AI Agent 1 (Lane 1 Author) | **Date**: 2026-12-10 (Gate 3 Rev 1 Sync)

---

## 1. Formal Requirement Updates (`docs/requirements/req_tracking_cockpit_part3.md`, `v1.0.199`)
* **`REQ-CON-061` (`[Implemented]`, Priority: `Medium`, Type: `Functional`, Verification Method: `Unit`, System Requirement: `SYSREQ-TRK-002`)**:
  1. **`REQ-CON-061.1` (Multi-BLE-Radar Ownership, Light Isolation & Watchdog-Recovery Persistence)**:
     * `RadarStateRepository` (under leaf `threatLock`) SHALL track `activeBleOwnerKey`, **retaining it across `DISCONNECTED_ERROR`** and clearing it strictly on owner `DISCONNECTED`, `reset()`, or direct `updateThreatState(DISCONNECTED, BLE)`.
     * `updateBleDeviceThreatState(deviceAddress, newState)` SHALL claim `activeBleOwnerKey` on `CONNECTED` (clearing prior bonding & resetting `consumedBondingPromptKey` strictly AFTER updating `_threatState` on distinct-owner handoff — zero phantom re-emission) and reject non-owner `CONNECTING`/`DISCONNECTED`/`DISCONNECTED_ERROR` while BLE is `CONNECTED` or `DISCONNECTED_ERROR`; `clearBleConnectingState(deviceAddress)` clears strictly `CONNECTING -> DISCONNECTED`.
     * `setV2BondingRequired(false, deviceAddress)` SHALL ignore non-matching non-blank MACs (`null` remains wildcard).
     * `BTLERadarDevice` SHALL route threat/connection mutations through `publishBleState(...)` (`updateBleDeviceThreatState(mAddress, ...)`) — including `shutDown()` (closing `MyBTLEDevice.performShutDown()` 1-arg bypass) — guard `syncLightControlSupported()` and light-state resets on ownership, pass `mAddress` on all clears, and in `processTargets()` publish `CONNECTED` BEFORE re-asserting `setV2BondingRequiredState(true)` on watchdog recovery (`mWatchdogStarved && mUnbondedV2FallbackActive && !mIsV2Stream`, checking `!mIsShutDown && !mBondDeviceShutDown` and conservatively treating null-GATT/`SecurityException` as unbonded).
     * `RadarLightController.unregisterRadarDevice(device)` SHALL early-return when `!wasActive` without stopping `SmartBrakeLightDetector` or clearing `RadarStateRepository.lightState`.
  2. **`REQ-CON-061.2`**: `RadarBluetoothBondingHelper` SHALL pass `normalizedMac` to `setV2BondingRequired(false, normalizedMac)`.
  3. **`REQ-CON-061.3`**: `TrackingTabsScreen` SHALL widen `isAllowedToShow` to `READY || IDLE` (preserving strict non-burning `TRACKING`/`PAUSED` silence).

### Requirement Archaeology & Chesterton's Fence Audit
* **Original Requirement ID & Target**: `REQ-CON-061` (`.1`/`.2`/`.3`) in `docs/requirements/req_tracking_cockpit_part3.md`.
* **Historical Origin & Commit Trace**: `54813693` (`ATT-8731`), refined in `fbd7449c` (`ATT-9813`), rejected on Pixel 10 (`2026-11-28`, `bd4ea5ad`).
* **Root Reason for Existing Formulation**: SSoT repository prevented 4–8 Hz V1 frames from resurrecting `isV2BondingRequired` after `ALREADY_BONDED` clears.
* **Preservation of Core Invariants**: Single-radar `CONNECTING`/`DISCONNECTED`/`DISCONNECTED_ERROR` lifecycles, zero resurrection on normal 4–8 Hz V1 frames after external clear, `BLE > ANT_PLUS` arbitration, `v2Char == null` & `radar_v1_only_override` silence, and `TRACKING`/`PAUSED` non-burning suppression remain 100% preserved.

## 2. Test Specification (`docs/tests/tst_tracking_cockpit_part2.md`, `v1.0.217`)

| Test ID | Target Suite & Planned Method | Given-When-Then Verification |
| :--- | :--- | :--- |
| `TST-CON-061.1` | `RadarStateRepositoryTest#testMultiBleRadarOwnership_nonOwnerTransitionsAndMismatchedClearsIgnored_tstCon061_1` | Verify non-owner `MAC_1` `CONNECTING`/`DISCONNECTED`/`DISCONNECTED_ERROR` and mismatched `setV2BondingRequired(false, MAC_1)` are ignored while `MAC_2` is `CONNECTED` OR `DISCONNECTED_ERROR` (`activeBleOwnerKey` retained across `DISCONNECTED_ERROR`); distinct-owner `MAC_2 -> MAC_3` `CONNECTED` handoff does not leak bonding or emit phantom prompt; owner `MAC_2` `DISCONNECTED` clears state & owner. |
| `TST-CON-061.1` | `RadarLightControllerTest#testUnregisterNonActiveRadarDevice_preservesActiveLightStateAndBrakeDetector_tstCon061_1` | Given active `device2` registered with `lightSupported=true`, when offline `device1` calls `unregisterRadarDevice(device1)`, `RadarLightController` early-returns, leaving `RadarStateRepository.lightState` and `SmartBrakeLightDetector` untouched. |
| `TST-CON-061.1` | `BTLERadarDeviceTest#testSecondaryOfflineRadarLifecycle_neverClobbersConnectedUnbondedV2BondingOrLightState_tstCon061_1` | Online unbonded V2 `MAC_2` stays `CONNECTED`, `isV2BondingRequired==true`, `isLightControlSupported==true`, and pending prompt active across offline `MAC_1` `startSearching()`, `notifyStopSearching(false)`, `unregisterSensors()`, `disconnectFromGatt()`, and `shutDown()`; active-owner `MAC_2.shutDown()` cleanly clears `sourceStates[BLE]` to `DISCONNECTED` and releases `activeBleOwnerKey`. |
| `TST-CON-061.1` | `BTLERadarDeviceTest#testWatchdogStarvationRecovery_reAssertsV2BondingWhenStillUnbondedAndSkipsIfBonded_tstCon061_1` | Watchdog timeout (`DISCONNECTED_ERROR`) followed by V1 `processTargets()` restores `CONNECTED` before re-asserting `isV2BondingRequired=true` (both non-null unbonded GATT and null-GATT fallback), stays `false` when `BOND_BONDED` or shut down, and keeps normal 4–8 Hz zero-resurrection intact. |
| `TST-CON-061.3` | `EditDeviceDialogRadarBondingTest#testEndToEndLiveRearVue820FallbackWithOfflineSecondaryRadar_showsBothOverlayAndHintCard_tstCon061_3` | End-to-end `BTLERadarDevice(MAC_2)` unbonded RearVue 820 V2→V1 fallback + offline `BTLERadarDevice(MAC_1)` `startSearching`/`notifyStopSearching(false)`/`shutDown` + `MAC_2` V1 `processTargets()` renders BOTH `RadarV2BondingPromptOverlay` (`RadarV2BondingPromptBanner`) AND `EditDeviceDialog` (`RadarV2BondingHintCard`) with working CTAs. |
| `TST-CON-061.4` | `ArchitectureConformanceContractTest`, `ThemeColorCentralizationAuditTest`, `TranslationParityTest` | `BTLERadarDevice.java <= 1,490/1,500`, `RadarLightController.kt <= 1,500`, `TrackingTabsScreen.kt <= 1,500`, `0` hardcoded hex, `0` string edits (`N/A - 0 string changes`), `Rule 8.5` Light/Dark/`de` + live `emulator-5554` verification. |
