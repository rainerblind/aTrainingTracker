# Stage 2 Requirement & Test Specification: `ATT-10709`

**Ticket**: `ATT-10709` (`3 SP`, `tier-a`, `severity-major`, `po-review-followup` to `ATT-10606`) | **Target Release**: `V5.0.0` | **Requirements**: `REQ-CON-077` (`.1` amended) | **Tests**: `TST-CON-078` (`.1` amended)
**System Requirement(s)**: `SYSREQ-TRK-002`, `SYSREQ-TRK-006`, `SYSREQ-TRK-007` (already traced in `sysreq_live_tracking.md` & `system_software_traceability.md`; no `SYS.2`/`SYS.3` boundary change)
**Localization Parity**: `N/A - 0 string changes` (protocol codec, diagnostic logcat, simulator & tests only)

## 1. Amended Formal Requirement (`REQ-CON-077.1` `[Planned]`)
- **Attributes**: `Priority: High` | `Type: Functional` | `Verification Method: Unit, Integration`
- **`REQ-CON-077.1` (RearVue 820 `0x04` System Settings `STATUS_OK = 0x01`, Safe RMW, Write Isolation & Field Control Diagnostics)**:
  - `RearVueSystemSettingsCodec.STATUS_OK` MUST equal `0x01` (standard Bluetooth SIG Control Point `SUCCESS`). `parseIndication(payload)` SHALL accept `[0x20, 0x04, 0x01, threatByte, configByte]` (`len >= 5`), decoding `threatMode = (threatByte >>> 4) & 0x0F`, `brakeLight = (configByte >>> 2) & 0x03`, `orientation = configByte & 0x03`, and `reservedHigh = configByte & 0xF0`, and SHALL return `null` for any non-`0x01` status (`0x00`, `0x02`, `0x03`, `0x04`, etc.), non-`20 04` header, or truncated `< 5`-byte payload.
  - `RearVueSystemSettingsCodec.formatHex(payload)` SHALL provide deterministic uppercase space-separated hex formatting (`"20 04 01 10 04"`, or `"<null>"`/`"<empty>"`) for low-volume field diagnostics without duplicating formatting loops in `BTLERadarDevice`.
  - `BTLERadarDevice` SHALL emit concise, low-volume unconditional `Log.i` / `Log.w` diagnostics (NOT gated behind `DEBUG = false`) for:
    1. `6a4e2f11` `0x04` query (`[0x04]`) and 3-byte RMW write (`[0x04, threatByte, configByte]`) dispatch (raw hex);
    2. Received `6a4e2f11` `20 04 01` indications (`Log.i` with raw hex + decoded `threatMode`, `brakeLight`, `orientation`), benign `20 06 01` / light-mode confirmations (`Log.i`), and rejected/non-`0x01`/truncated `6a4e2f11` indications (`Log.w` containing exact raw hex bytes, issuing zero RMW writes);
    3. Received `6a4e2f14` physical light mode slot notifications (`Log.i` with raw hex + decoded `RadarLightMode`).
  - `tools/ble_radar_simulator.py` (`RadarKinematicsEngine.get_system_settings_indication()`) SHALL emit authentic `[0x20, 0x04, 0x01, threat_byte, config_byte]` on `0x04` queries and writes while preserving StVZO `threat_mode = 0` clamping.
  - Existing `REQ-CON-077.1`–`.5` invariants (deferred pre-query latch with zero default-0 clobber, byte-0-primary `0x04`-vs-`0x06` write-completion isolation, StVZO/legacy `6a4e3202` gating, per-category policy, pause debounce flush, and UI/9-locale parity) SHALL remain unchanged.

### Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: `REQ-CON-077.1` (`docs/requirements/req_tracking_cockpit_part3.md:510`).
2. **Historical Origin & Commit Trace**: Introduced in `8f138d66` (`ATT-10606`, 2026-12-17); auto-reverted by `ATT-10709` (`2026-12-18`) after physical RearVue 820 field test (`2026-12-18_060947`).
3. **Root Reason for Existing Formulation**: `ATT-10606` specified `20 04 00` assuming `0x00 == OK` instead of Bluetooth SIG Control Point `0x01 == SUCCESS` (`20 04 01`).
4. **Preservation of Core Invariants**: Changing `STATUS_OK` from `0x00` to `0x01` and logging low-volume control frames preserves zero-clobber RMW, `0x04`/`0x06` write isolation, StVZO/legacy gating, leaf locks, and `<= 1,500` LoC ceiling.

## 3. Acceptance Criteria (Given-When-Then)
- **AC-1 (`20 04 01` Parsed, Logged & Deferred RMW Dispatched)**: *Given* `BTLERadarDevice` queries `[0x04]` after `setHardwareThreatFlashEnabled(false)` and receives `[0x20, 0x04, 0x01, 0x10, 0x04]` (`status=0x01`, `threatMode=1`, `brakeLight=SOLID(1)`, `orientation=DYNAMIC(0)`), *When* `onOtherCharacteristicUpdate()` processes `6a4e2f11`, *Then* `parseIndication()` returns `RearVueSystemSettings(1, 1, 0, 0)`, caches it, logs unconditional `Log.i` (raw hex + decoded fields), and immediately enqueues `[0x04, 0x00, 0x04]` (also logged via `Log.i`).
- **AC-2 (Non-Success Statuses & Truncated Payloads Rejected + `Log.w` Raw Hex)**: *Given* `6a4e2f11` receives `[0x20, 0x04, 0x00, 0x10, 0x04]`, `[0x20, 0x04, 0x02, 0x10, 0x04]`, `[0x20, 0x04, 0x03, 0x10, 0x04]`, `[0x20, 0x04, 0x04, 0x10, 0x04]`, or truncated `[0x20, 0x04, 0x01]` / `[0x20, 0x04]` / `[]`, *When* processed by `BTLERadarDevice`, *Then* `parseIndication()` returns `null`, `0` RMW writes are queued, `cached` stays `null`, and `Log.w` is emitted containing the exact raw hex string.
- **AC-3 (Unconditional `6a4e2f14` Log & Simulator/Governance Parity)**: *Given* `6a4e2f14` receives `[0x01, 0x00, 0xFF, 0x1F]` outside echo guard, *When* processed by `BTLERadarDevice`, *Then* `Log.i` logs the raw hex & `OFF` mode; and `tools/ble_radar_simulator.py` responds to `0x04` query/write with `[0x20, 0x04, 0x01, ...]`, passing all targeted Gradle, Python, and living-doc governance checks.

## 4. Verification & Traceability Matrix (`TST-CON-078` `[Planned]`)
| Test ID | Target Suite & `@Tst` Methods | Verified Criteria & Invariants |
| :--- | :--- | :--- |
| `TST-CON-078.1` | `BTLERadarDeviceTest#testRearVue0x04SystemSettingsQueryRmwPreservationWriteIsolationAndGating_tstCon078_1` | AC-1, AC-3 (`REQ-CON-077.1`): `20 04 01 10 0A` & `20 04 01 10 04` decode, deferred RMW `[0x04, 0x00, 0x04]` preserving `brakeLight`/`orientation`/`reservedHigh`, `Log.i` on query/indication/RMW write & `6a4e2f14`, `0x04`/`0x06` write-completion isolation, StVZO & legacy gating. |
| `TST-CON-078.1` | `BTLERadarDeviceTest#testRearVue0x04NonSuccessAndTruncatedIndicationsRejectedWithRawHexWarning_tstCon078_1` | AC-2, AC-3 (`REQ-CON-077.1`): Rejects `status = 0x00`, `0x02`, `0x03`, `0x04` & truncated payloads (`[0x20, 0x04, 0x01]`, `[0x20, 0x04]`, `[]`, `null`) with `null` decode, `0` RMW writes, and unconditional `Log.w` raw-hex verification; benign `20 06 01` logs `Log.i` (not `Log.w`); `formatHex()` round-trip. |
| `TST-CON-078.1` | `tools/test_ble_radar_simulator.py::test_rearvue_0x04_system_settings_query_write_and_stvzo_clamp` | AC-3 (`REQ-CON-077.1`): Simulator emits `[0x20, 0x04, 0x01, ...]` for `[0x04]` query, `[0x04, 0x00, 0x09]` write, and StVZO clamp. |
| `TST-CON-078.2`–`.5` | `RadarLightControllerTest`, `EditDeviceDialogRadarLightTest`, `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest` | Regression & contract invariants (`BTLERadarDevice <= 1,500` LoC, `my_btle_device.md` parity, `:app:detekt`, `:app:pmdMain`). |
