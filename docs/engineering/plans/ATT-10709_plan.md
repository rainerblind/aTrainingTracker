# Stage 3 Implementation Plan: `ATT-10709`

**Ticket**: `ATT-10709` (`3 SP`, `tier-a`, `severity-major`) | **Requirements**: `REQ-CON-077.1` | **Tests**: `TST-CON-078.1` | **Base**: `sprint/2026-12-18_01_Früh` (`7d1e024e`) | **Target Release**: `V5.0.0`

## 1. SWE.2 Architectural Decomposition, Protocol & LoC Budgets (`REQ-PRO-114`, `REQ-PRO-129.2`)
- **Layering & Codec Ownership**: Keep all byte-level parsing, hex formatting, and control-point frame predicates in stateless pure-JVM `RearVueSystemSettingsCodec.kt` (`banalservice/devices/radar/`) so `BTLERadarDevice.java` stays well under its `1,500` LoC ceiling (`1,475 -> <= 1,490` LoC) and PMD-clean.
- **Protocol Correction (`STATUS_OK = 0x01`)**:
  - Change `RearVueSystemSettingsCodec.STATUS_OK` from `0x00` to `0x01` (standard BLE Control Point `SUCCESS` matching Garmin RearVue 820 `20 04 01 <threatByte> <configByte>`).
  - `parseIndication(payload)` strictly requires `payload != null && payload.size >= 5 && payload[0] == 0x20 && payload[1] == 0x04 && payload[2] == 0x01`, rejecting `0x00`, `0x02`, `0x03`, `0x04`, and truncated frames as `null`.
  - Add `@JvmStatic fun formatHex(payload: ByteArray?): String` (returns `"<null>"`, `"<empty>"`, or uppercase space-separated bytes e.g. `"20 04 01 10 04"`) and `@JvmStatic fun isLightModeSuccessAck(payload: ByteArray?): Boolean` (`len >= 3 && payload[0] == 0x20 && payload[1] == 0x06 && payload[2] == 0x01`).
- **Low-Volume Unconditional Field Diagnostics (`BTLERadarDevice.java`, NOT gated behind `DEBUG = false`)**:
  - `enqueueControlWrite()` when `isSystemSettings == true`: log `Log.i(TAG, "RearVue 6a4e2f11 0x04 " + (cmd.length == 1 ? "query" : "RMW write") + " [" + RearVueSystemSettingsCodec.formatHex(cmd) + "]")`.
  - `onOtherCharacteristicUpdate()` on `6a4e2f11`:
    - Decoded `sysSettings != null`: `Log.i(TAG, "RearVue 6a4e2f11 0x04 indication [" + RearVueSystemSettingsCodec.formatHex(val) + "] -> threatMode=" + sysSettings.getThreatMode() + ", brakeLight=" + sysSettings.getBrakeLight() + ", orientation=" + sysSettings.getOrientation())` then `handleSystemSettingsIndication(sysSettings)`.
    - `confirmed = parseControlIndicationMode(val) != null`: `Log.i(TAG, "RearVue 6a4e2f11 mode indication [" + RearVueSystemSettingsCodec.formatHex(val) + "] -> " + confirmed)`.
    - `RearVueSystemSettingsCodec.isLightModeSuccessAck(val)`: `Log.i(TAG, "RearVue 6a4e2f11 0x06 ACK [" + RearVueSystemSettingsCodec.formatHex(val) + "]")`.
    - Otherwise (rejected `20 04 00`/`02`/`03`/`04`, truncated `< 5`-byte, empty/null, or unknown `6a4e2f11` frame): `Log.w(TAG, "RearVue 6a4e2f11 rejected indication [" + RearVueSystemSettingsCodec.formatHex(val) + "]")`.
  - `onOtherCharacteristicUpdate()` on `6a4e2f14`: when `isControlSlotNotification(val)` resolves `mode != null` outside `ECHO_GUARD_WINDOW_MS`, log unconditionally `Log.i(TAG, "RearVue 6a4e2f14 physical light mode [" + RearVueSystemSettingsCodec.formatHex(val) + "] -> " + mode)` (and keep echo-guard/non-slot behavior unchanged).
- **Sibling Handler Audit Result**: Verified `0` other `0x00`-vs-`0x01` bugs across `BTLERadarDevice` (`0x06` outbound, `parseControlIndicationMode`, `6a4e2f14`, `onCharacteristicWriteCompleted` GATT status `0`), `RearVueSystemSettingsSession`, `RadarLightDeviceClient`, and `RadarLightController` (`0x07` unused).
- **SWE.3 Living Design Sync (`REQ-PRO-114`)**: Update `docs/architecture/detailed_design/my_btle_device.md` (`v1.0.44 -> v1.0.45`) with `STATUS_OK = 0x01`, unconditional `6a4e2f11`/`6a4e2f14` diagnostics, and exact post-edit LoC for `RearVueSystemSettingsCodec.kt` & `BTLERadarDevice.java`.

| Target File | Planned Change / Key Symbols | Target LoC Budget |
| :--- | :--- | :---: |
| `RearVueSystemSettingsCodec.kt` (`banalservice/devices/radar/`) | `STATUS_OK = 0x01`, `@JvmStatic formatHex()`, `@JvmStatic isLightModeSuccessAck()`, KDoc update | `<= 145` |
| `BTLERadarDevice.java` (`banalservice/devices/bluetooth_le/`) | Unconditional low-volume `Log.i`/`Log.w` on `6a4e2f11` `0x04` query/write/indication & `6a4e2f14` physical mode | `<= 1,490` (`< 1,500`) |
| `tools/ble_radar_simulator.py` | `get_system_settings_indication()` returns `[0x20, 0x04, 0x01, threat_byte, config_byte]` | `<= 1,540` |
| `BTLERadarDeviceTest.kt` (`app/src/test/...`) | Update `TST-CON-078.1` to `20 04 01` + add dedicated negative/diagnostic `@Tst("TST-CON-078.1")` method | test file |
| `tools/test_ble_radar_simulator.py` | Update `TST-CON-078.1` assertions to `[0x20, 0x04, 0x01, ...]` | test file |
| `docs/architecture/detailed_design/my_btle_device.md` | Bump `v1.0.44 -> v1.0.45` with `STATUS_OK = 0x01`, raw-hex diagnostics, exact LoCs | living doc |

- **Explicitly Untouched**: `RearVueSystemSettingsSession.kt`, `RadarLightController.kt`, `RadarLightDeviceClient.kt`, `EditDeviceDialog.kt`, `TuningPreferencesDataStore.kt`, `strings_radar.xml` (`0` strings), SQLite schemas (`0` migrations). **UI Consistency**: `N/A - 0 UI changes`.

## 2. Concurrency, Invariants, Failure & Rollback (`ATT-10186`)
- **Concurrency & Dispatcher Ownership**: `RearVueSystemSettingsCodec` is pure-JVM stateless (lock-free). `RearVueSystemSettingsSession` keeps its leaf `synchronized(lock)` with zero GATT/logging callbacks held under lock. `BTLERadarDevice` GATT callbacks & `enqueueControlWrite()` run serialized on Main `mHandler` / `MyBTLEDevice.mGattQueue`; `formatHex()` operates on immutable snapshot `byte[]` outside locks.
- **Invariants & `Rule 81` Reachability**: Zero clobbering of `brakeLight`/`orientation`/`reservedHigh`; `0x04`-vs-`0x06` write-completion isolation untouched; StVZO & legacy `6a4e3202` gating untouched; zero logging on 4–8 Hz V1/V2 target frames; `BTLERadarDevice` is live-wired in `DeviceManager`/`RadarLightController` (`0` island components, `0` DB backdoors).
- **Failure & Rollback Behavior**: Any non-`0x01` (`0x00`/`0x02`/`0x03`/`0x04`) or truncated `< 5`-byte `6a4e2f11` frame returns `null`, emits `Log.w` with exact raw hex, enqueues `0` RMW writes, and leaves `queryInFlight` subject to existing `3,000 ms` timeout (no retry storm). `formatHex(null)`/`formatHex(empty)` are null/empty-safe. Rollback is a single clean `git revert` with zero schema/preference impact.

## 3. Atomic Implementation Steps (Strictly After Gate 3 `PASS` — `Rule 4.1`)
1. **Step 1 — Verify Gate 3 (`Rule 4.1`)**: Run `python3 tools/jira_util.py check-gate <IMPL_PLAN_SUBTASK_KEY>` and confirm exit `0` (`GATE_PASSED`).
2. **Step 2 — Codec & `BTLERadarDevice` Fix (`REQ-CON-077.1`)**: Update `RearVueSystemSettingsCodec.kt` (`STATUS_OK = 0x01`, `formatHex()`, `isLightModeSuccessAck()`) and add unconditional low-volume `Log.i`/`Log.w` diagnostics in `BTLERadarDevice.java` (`enqueueControlWrite`, `onOtherCharacteristicUpdate` `6a4e2f11` & `6a4e2f14`); confirm `BTLERadarDevice.java <= 1,490` LoC.
3. **Step 3 — Simulator & Unit Tests (`TST-CON-078.1`)**: Update `tools/ble_radar_simulator.py:483` to `0x01`, update `tools/test_ble_radar_simulator.py`, update `BTLERadarDeviceTest#testRearVue0x04SystemSettingsQueryRmwPreservationWriteIsolationAndGating_tstCon078_1` to `20 04 01` + `Log.i` assertions, and add `BTLERadarDeviceTest#testRearVue0x04NonSuccessAndTruncatedIndicationsRejectedWithRawHexWarning_tstCon078_1` covering `0x00`/`0x02`/`0x03`/`0x04`/truncated rejection + `Log.w` raw hex + benign `20 06 01` `Log.i` + `formatHex()`.
4. **Step 4 — Living Docs, SWE.3 Sync & Verification**: Update `docs/architecture/detailed_design/my_btle_device.md` (`v1.0.45`), promote `REQ-CON-077` & `TST-CON-078` to `[Verified]` with index sync, run targeted Gradle/Python/Detekt/PMD checks, and execute `tools/auto_gate.py --ticket ATT-10709 --tier tier-a --write-bundle --advance-jira`.

## 4. Verification Commands (`--verify-warm`, NEVER `--rerun-tasks`)
- `python3 tools/parallel_sprint_lock.py --verify-warm --ref feature/ATT-10709 -- ./gradlew :app:testDebugUnitTest --rerun --tests "*BTLERadarDeviceTest*" --tests "*RadarLightControllerTest*" --tests "*ArchitectureConformanceContractTest*" --tests "*DetailedDesignParityContractTest*"`
- `python3 tools/parallel_sprint_lock.py --verify-warm --ref feature/ATT-10709 -- ./gradlew :app:detekt :app:pmdMain`
- `python3 -m unittest discover -s tools -p "test_ble_radar_simulator.py" -v`
- `python3 tools/auto_gate.py --ticket ATT-10709 --tier tier-a --write-bundle --advance-jira`
