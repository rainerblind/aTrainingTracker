# Stage 3: Implementation Plan — ATT-9813 (PO-Rejection Follow-Up, Gate 3 Rev 1)

**Ticket**: [ATT-9813](https://issue-tracker/ATT-9813) | **Parent Epic**: [ATT-1286](https://issue-tracker/ATT-1286) (*Cycling Rearview Radar*)  
**Target Release**: `V5.0.0` | **Active Sprint**: `2026-12-09_03_Nacht` (`524`) | **Branch**: `feature/ATT-9813`  
**Requirement Mapping**: `REQ-CON-061` (`.1`/`.2`/`.3`/`.4`) | **Test Mapping**: `TST-CON-061`  
**Author**: AI Agent 1 (Lane 1 Author) | **Date**: 2026-12-10 (Gate 3 Rev 1) | **Risk Tier**: `tier-a` (`Rule 8.3`)

---

## 1. Problem Description & Traceability
During Pixel 10 verification (`2026-11-28`, `5.0.0-dev-bd4ea5ad`), unbonded V2-capable RearVue 820 (`"ATT-Rdr v2"`) entered V2→V1 fallback without disconnecting, yet neither `RadarV2BondingPromptOverlay` nor `EditDeviceDialog`'s `RadarV2BondingHintCard` appeared. This plan implements **`REQ-CON-061.1`/`.2`/`.3`** (verified by **`TST-CON-061`**) via address-scoped BLE ownership in `RadarStateRepository`, `BTLERadarDevice`, and `RadarLightController`, watchdog-starvation V1 recovery, and `READY || IDLE` prompt allowance.

## 2. System Invariants, Concurrency & Target LoC Budgets
1. **Leaf Lock Hierarchy (Zero Nested Locks / Zero AB-BA Deadlock)**:
   * `RadarStateRepository.threatLock`: leaf lock guarding `sourceStates`, `activeBleOwnerKey`, `consumedBondingPromptKey`, `_threatState`, `_pendingV2BondingPrompt`. Never calls external callbacks under lock.
   * `BTLERadarDevice.mBondReceiverLock` & `RadarLightController.controllerLock`: leaf locks always released before calling `RadarStateRepository` or `SmartBrakeLightDetector`.
2. **BLE Owner Isolation, `DISCONNECTED_ERROR` Retention & Zero Phantom Re-Emission**:
   * `activeBleOwnerKey` is **retained across `DISCONNECTED_ERROR`** so offline `MAC_1` cannot overwrite `MAC_2`'s `DISCONNECTED_ERROR` with `DISCONNECTED`; cleared strictly on owner `DISCONNECTED`, `reset()`, or direct `updateThreatState(DISCONNECTED, BLE)`.
   * Distinct-owner `CONNECTED` handoff (`MAC_2 -> MAC_3`) clears `MAC_2`'s bonding flag and updates `_threatState` **BEFORE** clearing `consumedBondingPromptKey` + calling `refreshPendingV2BondingPromptLocked()` (zero torn-state phantom prompt re-emission).
   * Non-owner `RadarLightController.unregisterRadarDevice(offlineDevice)` returns immediately when `!wasActive` without stopping `SmartBrakeLightDetector` or clearing `RadarStateRepository.lightState`.
   * Normal 4–8 Hz V1 `processTargets()` frames (`mWatchdogStarved == false`) NEVER call `setV2BondingRequiredState(true)` (preserving zero resurrection after external `ALREADY_BONDED` clears).
3. **Target LoC Budgets (`REQ-PRO-129.2`, `ArchitectureConformanceContractTest`)**:

| File | Current LoC | Target Cap | Expected Delta |
| :--- | :---: | :---: | :--- |
| `BTLERadarDevice.java` | `1,497` | `<= 1,490` (cap `1,500`) | `~1,480` (`-17` via `publishBleState(...)`) |
| `RadarStateRepository.kt` | `447` | `<= 1,500` | `~515` (`+68`) |
| `RadarLightController.kt` | `1,080` | `<= 1,500` | `1,081` (`+1` early-return guard) |
| `RadarBluetoothBondingHelper.kt` | `158` | `<= 1,500` | `158` (`0`) |
| `TrackingTabsScreen.kt` | `1,489` | `<= 1,500` | `1,489` (`0`) |

* **SWE.2 / SWE.3 & Localization**: Zero new services, DB migrations, or strings (`Localization Parity: N/A - 0 string changes`). `MyBTLEDevice.java` & `DeviceManager.java` untouched.

## 3. UI Consistency (`docs/design_guidelines.md`)
* Preserves all `ATT-9813` visual tokens (`LightWarning*`/`DarkWarning*` WCAG AAA, `RoundedCornerShape(12.dp)`, `48.dp` Close `×`, single-line Pair CTA, `0` hardcoded hex, `0` emojis).
* `TrackingTabsScreen.kt:1190`: widen `isAllowedToShow` to `(trackingMode == TrackingMode.READY || trackingMode == TrackingMode.IDLE)` (preserving strict non-burning `TRACKING`/`PAUSED` suppression).

## 4. Proposed Components & Grounded Signatures
1. **`RadarStateRepository.kt`**:
   * Add `@GuardedBy("threatLock") private var activeBleOwnerKey: String? = null` (cleared strictly in `reset()` and when `updateThreatLocked` / `updateBleDeviceThreatState` applies `DISCONNECTED` for BLE).
   * Add `@JvmStatic fun updateBleDeviceThreatState(deviceAddress: String?, newState: RadarThreatState): RadarThreatState?` and `@JvmStatic fun clearBleConnectingState(deviceAddress: String?): RadarThreatState?`:
     * `CONNECTED`: sets `activeBleOwnerKey = callerKey ?: activeBleOwnerKey`; if `previousOwner != null && callerKey != null && previousOwner != callerKey`, clears stale `previousSourceState` bonding flag in `sourceStates[BLE]` **before** `updateThreatLocked(newState)` updates `_threatState`, then resets `consumedBondingPromptKey = null` and calls `refreshPendingV2BondingPromptLocked()` **after** `_threatState` updates.
     * `CONNECTING`: returns `null` if `currentBle?.connectionState` is `CONNECTED` or `DISCONNECTED_ERROR`.
     * `DISCONNECTED_ERROR`: returns `null` if `currentBle?.connectionState` is `CONNECTED` or `DISCONNECTED_ERROR` and `activeBleOwnerKey != null && callerKey != activeBleOwnerKey`; **retains `activeBleOwnerKey`** while applying `updateThreatLocked(newState)`.
     * `DISCONNECTED`: returns `null` if `currentBle?.connectionState` is `CONNECTED` or `DISCONNECTED_ERROR` and `activeBleOwnerKey != null && callerKey != activeBleOwnerKey`; otherwise clears `activeBleOwnerKey = null` and applies `updateThreatLocked(newState)`.
     * `clearBleConnectingState`: returns `null` if `currentBle?.connectionState != CONNECTING`; otherwise applies `DISCONNECTED`.
   * Harden `setV2BondingRequired(required, deviceAddress)`: on `false`, ignore when `callerKey != null && existingBondKey != null && callerKey != existingBondKey` (`null` remains wildcard); on `true`, ignore when `callerKey != null && activeBleOwnerKey != null && callerKey != activeBleOwnerKey` and backfill `activeBleOwnerKey` if null.
2. **`BTLERadarDevice.java`** (`<= 1,490 / 1,500` LoC):
   * Add `private volatile boolean mUnbondedV2FallbackActive = false;`, `private volatile boolean mWatchdogStarved = false;`, and compact private helper `publishBleState(RadarConnectionState, ThreatLevel, List<RadarTarget>)` delegating to `RadarStateRepository.updateBleDeviceThreatState(mAddress, createBleThreatState(...))` (replacing verbose multi-line blocks across `startSearching`, `configureServices`, `processTargets`, `mWatchdogRunnable`, `disconnectFromGatt`, and `shutDown` to recover `~17` LoC margin).
   * `notifyStopSearching(false)` calls `RadarStateRepository.clearBleConnectingState(mAddress)`.
   * `deactivateBondSession()` & `setV2BondingRequiredState()` pass `mAddress` on all `setV2BondingRequired(false, mAddress)` calls.
   * `mWatchdogRunnable`: sets `mWatchdogStarved = true;` (keeping `mUnbondedV2FallbackActive`), calls `deactivateBondSession(false)`, and guards `syncLightControlSupported()` on `if (publishBleState(DISCONNECTED_ERROR, ...) != null)`.
   * `disconnectFromGatt()` & **`shutDown()`** (closing the `MyBTLEDevice.performShutDown()` 1-arg bypass): call `if (publishBleState(DISCONNECTED, ...) != null)` to clear `sourceStates[BLE]` + `activeBleOwnerKey` and reset `RadarStateRepository.updateLightState(OFF, false)` strictly when this instance owned BLE.
   * `processTargets()` ordering: (1) call `publishBleState(CONNECTED, overallThreat, targets)` **FIRST**; (2) if `mWatchdogStarved`, clear `mWatchdogStarved = false` and invoke `recoverV2BondingAfterWatchdogIfNeeded()` — returns if `!mUnbondedV2FallbackActive || mIsV2Stream || mIsShutDown`, reads `mBluetoothGatt`/`getDevice()` outside locks, checks `getBondState()` inside `SecurityException` catch (treating `gatt == null`, `dev == null`, or `SecurityException` conservatively as unbonded), clears `mUnbondedV2FallbackActive` if `BOND_BONDED`, else re-arms `mBondSessionActive = true` under `mBondReceiverLock` strictly when `!mIsShutDown && !mBondDeviceShutDown` before calling `setV2BondingRequiredState(true)` outside lock.
   * Clear `mUnbondedV2FallbackActive = false; mWatchdogStarved = false;` at `configureServices()` entry (setting `mUnbondedV2FallbackActive = true` strictly on `v2Char != null && !isBonded && !isV1Override`), `resetConnectionState()`, `unregisterSensors()`, `handleBondStateChanged(BOND_BONDED)`, and V2 packet receipt.
3. **`RadarLightController.kt` (`L308–316`)**: Early-return `if (!wasActive) return` right after `synchronized(controllerLock)` in `unregisterRadarDevice(device)` so non-active offline devices never stop `SmartBrakeLightDetector` or wipe `RadarStateRepository.lightState`.
4. **`RadarBluetoothBondingHelper.kt` (`L97`)**: Pass `normalizedMac` to `RadarStateRepository.setV2BondingRequired(false, normalizedMac)`.
5. **`TrackingTabsScreen.kt` (`L1190`)**: Widen `isAllowedToShow` to `(trackingMode == TrackingMode.READY || trackingMode == TrackingMode.IDLE)`.

## 5. Step-by-Step Implementation & Verification Sequence (Stage 4 — Locked Until Gate 3 PASS)
1. Confirm Gate 3 `PASS` via `jira_util.py check-gate ATT-10395` (`Rule 4.1`).
2. Update `RadarStateRepository.kt`, `RadarLightController.kt`, `BTLERadarDevice.java`, `RadarBluetoothBondingHelper.kt`, and `TrackingTabsScreen.kt`; verify `BTLERadarDevice.java <= 1,490/1,500` LoC.
3. Add `TST-CON-061` regression tests across `RadarStateRepositoryTest.kt`, `RadarLightControllerTest.kt`, `BTLERadarDeviceTest.kt`, and `EditDeviceDialogRadarBondingTest.kt` (multi-radar isolation incl. `DISCONNECTED_ERROR` owner retention, active-owner `shutDown()`, `RadarLightController` non-owner `unregisterRadarDevice`, watchdog recovery incl. null-GATT/bonded/shutdown, and end-to-end RearVue 820 V2→V1 fallback rendering BOTH `RadarV2BondingPromptOverlay` & `EditDeviceDialog` `RadarV2BondingHintCard`).
4. Move live to `Test`, run targeted Gradle `--rerun` suites (no `--rerun-tasks`), run live `emulator-5554` verification inside `agent_emulator.py exec --ensure -- ...` + `Rule 8.5` `read_file` PNG inspection (Light/Dark/`de`), promote `REQ-CON-061`/`TST-CON-061` to `[Verified]`, author `docs/engineering/walkthroughs/ATT-9813_walkthrough.md`, and run `tools/auto_gate.py --ticket ATT-9813 --tier tier-a --base-ref sprint/2026-12-09_03_Nacht --write-bundle --screenshot ... --advance-jira`.
