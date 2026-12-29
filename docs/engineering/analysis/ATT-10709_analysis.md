# Stage 1 Analysis: `ATT-10709` — RearVue 820 `6a4e2f11` `STATUS_OK = 0x01` Fix & Unconditional Control-Frame Diagnostics

**Ticket**: `ATT-10709` (`3 SP`, `tier-a`, `severity-major`, `po-review-followup` to `ATT-10606`) | **Target Release**: `V5.0.0` | **Epic**: `ATT-1286`

## 1. Problem Domain & Code-Grounded Forensic Root Cause Analysis
Field testing `ATT-10606` (`8f138d66`) on a physical Garmin Varia RearVue 820 (`F6:15:E5:D2:64:21`, Pixel 10, workout `2026-12-18_060947`, *Zum Bäcker #42*) showed that selecting `OFF` (`Aus (Nur Radar)`) still allowed onboard threat flashing when vehicles passed, despite `tuning_radar_hw_threat_flash_in_off = false`, cached capability `rv_F6:15:E5:D2:64:21 = true` / `stvzo = false`, and `Manual override active: OFF` flushing cleanly before backgrounding. Codebase inspection confirms **three causes**:
1. **Wrong Control Point `STATUS_OK` Byte (`RearVueSystemSettingsCodec.kt:37,65`)**:
   - `const val STATUS_OK: Int = 0x00` rejects every real RearVue 820 indication `[0x20, 0x04, 0x01, threatByte, configByte]` because Garmin's `6a4e2f11` GSMS Control Point uses standard BLE Control Point `resultCode = 0x01` (`SUCCESS`).
   - `parseIndication()` returned `null`, `RearVueSystemSettingsSession.cached` stayed `null` for the entire ride, and zero 3-byte `[0x04, 0x00, configByte]` RMW writes were ever dispatched.
2. **Zero Field Logcat Visibility on `6a4e2f11` / `6a4e2f14` (`BTLERadarDevice.java:88,996-1006,1050-1084`)**:
   - `DEBUG = BANALService.getDebug(false)` is `false` in dev/release builds, silencing `6a4e2f11` `0x04` query/write dispatch, `0x20 0x04` indication decode/rejection, and `6a4e2f14` physical light-mode notifications in field logcat.
3. **Mirrored `0x00` Status in Simulator & Unit Tests (`tools/ble_radar_simulator.py:483`, `tools/test_ble_radar_simulator.py:424-449`, `BTLERadarDeviceTest.kt:2943,3003`)**:
   - Simulator `get_system_settings_indication()` emitted `[0x20, 0x04, 0x00, ...]` and `BTLERadarDeviceTest` asserted the same `0x00` byte, masking the defect in CI.

## 2. Independent Peer Review, Sibling `6a4e2f11`/`6a4e2f14` Audit & Constraints
Audited **all** `6a4e2f11`, `6a4e2f14`, and sibling radar control handlers across `app/src/main/` and `tools/`:
| Location | Handler / Opcode | Status Check Audit | Finding |
| :--- | :--- | :--- | :--- |
| `RearVueSystemSettingsCodec.kt:37,60-78` | `6a4e2f11` `0x20 0x04` indication | Checks `payload[2] == STATUS_OK (0x00)` | **DEFECT**: Must be `0x01` (`SUCCESS`), rejecting `0x00`/`0x02`/`0x03`/`0x04` & truncated frames. |
| `RearVueSystemSettingsSession.kt:40-99` | `0x04` query/RMW latch & FIFO | Delegates header parsing to codec | Clean; leaf-locked, `3,000 ms` query retry prevents storm on rejected indication. |
| `BTLERadarDevice.java:504-523,957-968` | `6a4e2f00` discovery & `0x06 0x09 0x01 TT` write | Outbound only; no `STATUS_OK` check | Clean; add unconditional `Log.i` on `0x04` query/RMW write dispatch. |
| `BTLERadarDevice.java:1050-1065,1147-1156` | `6a4e2f11` indication & `parseControlIndicationMode` | Checks `01 [slot] ff [type]` / `06 09 01 [type]` (no `0x00` status check); opcode `0x07` absent (`0` hits) | **GAP**: Unconditional `Log.i` for decoded `20 04 01` (raw hex + fields) & benign `20 06 01` / mode confirmations; unconditional `Log.w` with raw hex on rejected/truncated indications. |
| `BTLERadarDevice.java:1066-1084,1206-1208` | `6a4e2f14` slot notification (`01 [slot] ff [type]`) | No `STATUS_OK` check | **GAP**: Unconditional `Log.i` (raw hex + decoded mode) so physical mode updates appear in field logcat. |
| `BTLERadarDevice.java:1094-1129` | `onCharacteristicWriteCompleted` | Uses `BluetoothGatt.GATT_SUCCESS` (`0`) + byte-0 discriminator | Clean; GATT transport status `0` is distinct from BLE Control Point `0x01`. |
| `RadarLightDeviceClient.kt` / `RadarLightController.kt` | Policy dispatch & retry latch | Pure boolean API; `0` byte-level checks | Clean; no defect. |
| `tools/ble_radar_simulator.py:475-500,937-980` | `6a4e2f11` `0x04` / `0x06` & `6a4e2f14` | Line `483` emits `[0x20, 0x04, 0x00, ...]` | **DEFECT**: Update byte 2 to `0x01`. |

- **LoC Ceiling & Plain-JVM Safety**: `BTLERadarDevice.java` sits at `1,475 / 1,500` LoC (`25`-line headroom). Placing `formatHex(ByteArray?)` and `isLightModeSuccessAck(ByteArray?)` in `RearVueSystemSettingsCodec.kt` (`108 -> <= 145` LoC) keeps `BTLERadarDevice.java` at `<= 1,490 / 1,500` LoC and PMD-clean. All `BTLERadarDevice` JVM test suites (`BTLERadarDeviceTest`, `RadarLightControllerTest`, `HardwareHalIngestionIntegrationTest`, `BleDisReconnectBackfillHelperTest`) mock `android.util.Log`.

## 3. Scope Boundaries, Sizing & Chesterton's Fence (`REQ-PRO-022`)
- **In Scope**: `RearVueSystemSettingsCodec.kt` (`STATUS_OK = 0x01`, `formatHex`, ACK predicate), `BTLERadarDevice.java` (low-volume unconditional `Log.i`/`Log.w` on `6a4e2f11` `0x04` & `6a4e2f14`), `tools/ble_radar_simulator.py`, `tools/test_ble_radar_simulator.py`, `BTLERadarDeviceTest.kt`, `REQ-CON-077` / `TST-CON-078`, `docs/architecture/detailed_design/my_btle_device.md`.
- **Out of Scope**: `RadarLightController.kt`, `EditDeviceDialog.kt`, `TuningPreferencesDataStore.kt`, `strings_radar.xml` (`0` string changes), ANT+ `0x23`, SQLite schemas.
- **Sizing & Risk Tier**: `3 SP` (Fibonacci `<= 5 SP`, no split needed) | `tier-a` confirmed (BLE GATT safety tail-light control protocol).
### Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: `REQ-CON-077.1` (`docs/requirements/req_tracking_cockpit_part3.md:510`, currently `[Implemented] (Reverted: ATT-10709)`).
2. **Historical Origin & Commit Trace**: Introduced in `8f138d66` (`ATT-10606`, 2026-12-17); auto-reverted by `ATT-10709` upon PO field-test defect escape.
3. **Root Reason for Existing Formulation**: `ATT-10606` specified `20 04 00` assuming `0x00 == OK` (C/GATT convention) instead of BLE Control Point `0x01 == SUCCESS` (`rale/radarble` & real RearVue 820 firmware).
4. **Preservation of Core Invariants**: Updating `STATUS_OK` to `0x01` and adding unconditional low-volume `Log.i`/`Log.w` preserves zero-clobber RMW (`brakeLight`, `orientation`, `reservedHigh`), `0x04`-vs-`0x06` write-completion isolation, StVZO/legacy `6a4e3202` gating, leaf locks, and `<= 1,500` LoC ceiling.

## 4. Change-Request Impact Analysis (`REQ-PRO-064` / ASPICE SUP.10)
- **Affected Requirements & `SYS.2`/`SYS.3` Impact**: Refines `REQ-CON-077.1` (and symmetric `TST-CON-078.1`) under existing `SYSREQ-TRK-002`, `SYSREQ-TRK-006`, `SYSREQ-TRK-007` (no new external RF interface or `SYS.2`/`SYS.3` boundary change; `sysreq_live_tracking.md` & `system_software_traceability.md` already trace `REQ-CON-077`).
- **Affected Architecture Elements**: `RearVueSystemSettingsCodec.kt`, `BTLERadarDevice.java`, `tools/ble_radar_simulator.py`, SWE.3 `docs/architecture/detailed_design/my_btle_device.md`.
- **Verification Impact & Test Surface**: `TST-CON-078.1` (`BTLERadarDeviceTest` for `20 04 01` decode + deferred RMW, rejection & `Log.w` raw-hex verification for `0x00`/`0x02`/`0x03`/`0x04`/truncated payloads, unconditional `Log.i` on query/write/`20 04 01`/`6a4e2f14`), `tools/test_ble_radar_simulator.py` (`20 04 01` parity), `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`, `:app:detekt`, `:app:pmdMain`.
- **Risk Assessment & Invariants**: `HIGH` (`tier-a`, safety-critical BLE radar light control). Non-negotiable invariants: reject non-`0x01` status codes without clobbering settings, never log on high-rate V1/V2 radar target frames (strictly low-volume `6a4e2f11`/`6a4e2f14` control frames), preserve `BTLERadarDevice.java <= 1,500` LoC, and `0` string changes.
