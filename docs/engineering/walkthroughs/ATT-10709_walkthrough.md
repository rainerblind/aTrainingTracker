# Stage 5 Walkthrough: `ATT-10709` — RearVue 820 `STATUS_OK = 0x01` Fix & Unconditional Control-Frame Diagnostics

**Ticket**: `ATT-10709` (`3 SP`, `tier-a`, `severity-major`, `po-review-followup` to `ATT-10606`) | **Target Release**: `V5.0.0` | **Gate 3**: `ATT-10724` (`PASS`)
**Requirements**: `REQ-CON-077` (`.1` `[Verified]`, `v1.0.253`) | **Tests**: `TST-CON-078` (`.1` `[Verified]`, `v1.0.48`)
**Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-10709/manifest.json`](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/docs/engineering/test_evidence/tickets/ATT-10709/manifest.json) | **Localization Parity**: `N/A - 0 string changes`

## 1. Summary of Implemented Changes
- **[`RearVueSystemSettingsCodec.kt`](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/app/src/main/java/com/atrainingtracker/banalservice/devices/radar/RearVueSystemSettingsCodec.kt) (`137 / 145` LoC)**:
  - Changed `STATUS_OK` from `0x00` to `0x01` (standard BLE Control Point `SUCCESS` matching real RearVue 820 `20 04 01 <threatByte> <configByte>` indications) and updated `parseIndication()` KDoc. Non-`0x01` statuses (`0x00`/`0x02`/`0x03`/`0x04`) and `< 5`-byte frames cleanly return `null`.
  - Added allocation-minimal `@JvmStatic formatHex(payload: ByteArray?)` (static `HEX_CHARS` lookup + pre-sized `StringBuilder`, `"<null>"`/`"<empty>"`) and `@JvmStatic isLightModeSuccessAck(payload: ByteArray?)` (`len >= 3 && 20 06 01 ...`).
- **[`BTLERadarDevice.java`](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/app/src/main/java/com/atrainingtracker/banalservice/devices/bluetooth_le/BTLERadarDevice.java) (`1,485 / 1,500` LoC, `0` PMD violations)**:
  - Added low-volume unconditional `Log.i` (not gated behind `DEBUG = false`) for `6a4e2f11` `0x04` query/RMW write dispatch (`enqueueControlWrite`), decoded `20 04 01` indications (raw hex + `threatMode`/`brakeLight`/`orientation`), mode confirmations, benign `20 06 01` ACKs, and `6a4e2f14` physical light mode slot notifications (outside `ECHO_GUARD_WINDOW_MS`, preserving `mPendingLightMode` guard).
  - Added unconditional `Log.w` with exact raw hex for any rejected, non-`0x01`, truncated, empty, or null `6a4e2f11` indication.
- **Simulator, Tests & Living Docs**:
  - Updated [`tools/ble_radar_simulator.py`](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/tools/ble_radar_simulator.py#L483) (`get_system_settings_indication()`) and [`tools/test_ble_radar_simulator.py`](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/tools/test_ble_radar_simulator.py) to emit/assert `[0x20, 0x04, 0x01, ...]`.
  - Updated [`BTLERadarDeviceTest.kt`](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/app/src/test/java/com/atrainingtracker/banalservice/devices/bluetooth_le/BTLERadarDeviceTest.kt) (`testRearVue0x04SystemSettingsQueryRmwPreservationWriteIsolationAndGating_tstCon078_1` + new `testRearVue0x04NonSuccessAndTruncatedIndicationsRejectedWithRawHexWarning_tstCon078_1`).
  - Synced SWE.3 [`docs/architecture/detailed_design/my_btle_device.md`](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/docs/architecture/detailed_design/my_btle_device.md) (`v1.0.45`), `REQ-CON-077` (`[Verified]`), `TST-CON-078` (`[Verified]`), and master indexes.

## 2. Verification Results (Explicit Scope — Tier 1 Targeted + Simulator + Emulator Smoke)
| Suite / Check | Result | Verified Scope & Notes |
| :--- | :---: | :--- |
| `BTLERadarDeviceTest` (`:app:testDebugUnitTest --rerun`) | **83/83 PASS** | Both `@Tst("TST-CON-078.1")` methods: `20 04 01` decode + deferred `[0x04, 0x00, 0x04]` RMW, `0x00`/`0x02`/`0x03`/`0x04`/truncated/empty/null rejection + `Log.w` raw hex, 3B/4B `20 06 01` ACK `Log.i`, `6a4e2f14` `Log.i`, write isolation & StVZO/legacy gating. |
| `RadarLightControllerTest` (`:app:testDebugUnitTest --rerun`) | **48/48 PASS** | Per-category threat-flash policy, reconnect dedup reset, pause debounce flush regression. |
| `ArchitectureConformanceContractTest` | **16/16 PASS** | Layer boundaries & `BTLERadarDevice.java` (`1,485 / 1,500`) / `RearVueSystemSettingsCodec.kt` (`137 / 1,500`) LoC ceilings. |
| `DetailedDesignParityContractTest` | **3/3 PASS** | SWE.3 `my_btle_device.md` (`v1.0.45`) symbol & LoC parity. |
| `tools/test_ble_radar_simulator.py` (`unittest -v`) | **13/13 PASS** | Authentic `[0x20, 0x04, 0x01, ...]` query/RMW write & StVZO clamp. |
| `:app:detekt` & `:app:pmdMain` | **PASS** | `0` Detekt issues; `0` PMD violations in `BTLERadarDevice.java`. |
| `emulator-5554` Smoke (`installPlayDebug` + launch) | **PASS** | `INSTALL_REQUIRED=true` verified on `Pixel_8_Android_15`: `APP_PID=23899`, `CRASH_LINES=0`. |
| `tools/auto_gate.py --write-bundle --advance-jira` | **PASS** | Automated dependency-based suite, static lint, governance check & SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10709/manifest.json`). |

## 3. Acceptance Criteria Verification
- **AC-1 (`20 04 01` Parsed & Deferred RMW Dispatched)**: Met — verified by `BTLERadarDeviceTest#testRearVue0x04SystemSettingsQueryRmwPreservationWriteIsolationAndGating_tstCon078_1`.
- **AC-2 (Non-Success Statuses & Truncated Payloads Rejected + `Log.w` Raw Hex)**: Met — verified by `BTLERadarDeviceTest#testRearVue0x04NonSuccessAndTruncatedIndicationsRejectedWithRawHexWarning_tstCon078_1`.
- **AC-3 (Simulator, `6a4e2f14` Diagnostics & Docs Alignment)**: Met — verified by `tools/test_ble_radar_simulator.py`, `BTLERadarDeviceTest`, `DetailedDesignParityContractTest`, and `verify_requirement_governance.py`.
