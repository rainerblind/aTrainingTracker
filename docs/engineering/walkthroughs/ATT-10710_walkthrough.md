# Stage 5 Verification & Walkthrough: `ATT-10710`

**Ticket**: `ATT-10710` (`3 SP`, `tier-a`, `severity-major`, Bug) | **Target Release**: `V5.0.0` | **Branch**: `feature/ATT-10710` | **Epic**: `ATT-1286`
**Requirements**: `REQ-CON-031` (`.2.2`, `.2.7`, `.6`), `REQ-CON-077` (`.1`, `.2`) `[Verified]` | **Tests**: `TST-CON-031` (`.2`, `.6`), `TST-CON-078` (`.1`, `.2`) `[Verified]`
**Evidence Bundle**: `docs/engineering/test_evidence/tickets/ATT-10710/manifest.json` | **Localization Parity**: `N/A - 0 string changes`

## 1. Summary of Implemented Changes
1. **Pure-JVM RearVue 820 Light-Mode Codec (`RearVueLightModeCodec.kt`, `137` LoC)**:
   - Switches RearVue 820 `6a4e2f11` taillight commands from transient `06 09 01 TT` overrides to persistent 3-byte `07 01 <mode>` (`1=SOLID`, `2=PELOTON`, `3=NIGHT_FLASH`, `4=DAY_FLASH`, `5=OFF`).
   - Decodes 4-byte `6a4e2f14` `01 [slot] ff [type]` notifications primarily via 0-based slot byte `data[1]` (`0..4 -> LightMode(slot + 1)`), removing the ambiguous `0x01 -> SOLID` mapping so `01 04 FF 01` decodes as `OFF` while preserving `ATT-7545` rejection of 2-byte ACKs (`01 00`) and 10/11-byte config blobs.
2. **`0x04`-vs-`0x07` Write Isolation & Field Control Diagnostics (`RearVueSystemSettingsCodec.kt` `144` LoC, `BTLERadarDevice.java` `1,468 / 1,500` LoC)**:
   - Extended `isLightModePayload()` and `isLightModeSuccessAck()` to recognize both `0x07` (`20 07 01`) and `0x06` (`20 06 01`), preserving `RearVueSystemSettingsSession` byte-0 write isolation from `0x04` system-settings writes.
   - Added unconditional `Log.i` telemetry for outbound `0x07` writes and **every** received `6a4e2f14` notification (raw hex, decoded mode, disposition); gated `mConfirmedLightMode`/`mPendingLightMode` on accepted `updateHardwareLightMode(...) == true` across `6a4e2f14`, `6a4e2f11`, and legacy `6a4e3202`; added active `07 01 05` re-dispatch on reconnect in `completeLightControlRegistration()` when manual `OFF` is active. Legacy `6a4e3202` (`RTL515`/`RTL516`/`RCT715`) 1-byte writes stay untouched.
3. **Manual `OFF` Unsolicited-Reversion Guard (`RadarLightController.kt` `1,271 / 1,500` LoC, `ANTBikeLightDevice.kt` `507` LoC)**:
   - Tracks `manualOffOverrideActive` under leaf `controllerLock` (`@get:JvmStatic val isManualOffOverrideActive`): preserved across `unregisterRadarDevice()` disconnect/reconnect and transient software brake-light preemption (`!isBrakeActive` in `setLightMode()`, `updateHardwareLightMode()`, and `onHardwareLightModeWriteFailed()`), armed on manual `OFF` selection & cold-start `FIXED_WORKOUT_MODE + OFF`, cleared on `RadarLightControlMode.MANUAL` (keeping physical button presses unblocked), `onWorkoutStopped()`, `reset()`, and explicit transitions away from `OFF`.
   - Evolved `@JvmOverloads updateHardwareLightMode(mode, unsolicited = true): Boolean` to reject unsolicited non-`OFF` updates during manual `OFF`—keeping `_currentMode == OFF`, `effectiveHardwareThreatFlash == _threatFlashInOff` (`false`, `0` `0x04` re-arm writes), next `cycleNextMode()` stepping `OFF -> AUTO`, and logging every accepted transition or suppression at `Log.i`. Updated `ANTBikeLightDevice.kt` (`L170`, `L331-370`) for `unsolicited = !confirmedPending` parity, gating `RadarStateRepository`/`currentLightMode` on accepted updates, and actively re-dispatching Page `0x22` `OFF` on reconnect while manual `OFF` is active.
4. **BLE Simulators & SWE.3 Living Design (`tools/ble_radar_simulator.py`, `tools/replay_workout.py`, `my_btle_device.md` `v1.0.46`)**:
   - Both simulators accept `07 01 <1..5>` (`[0x20, 0x07, 0x01]` ACK) alongside legacy `06 09 01 TT` and emit authentic 0-based `slot` (`0..4`) in `6a4e2f14` `[0x01, slot, 0xFF, rearvue_mode]`.

## 2. Verification Evidence (`Tier 1 Targeted & Static Analysis`)
| Suite / Check | Scope & Command | Result |
| :--- | :--- | :---: |
| `BTLERadarDeviceTest` | Warm verify (`--verify-warm`, incl. `@Tst("TST-CON-078.1")` `0x07` round-trip, `01 04 FF 01 -> OFF`, `20 07 01` ACK, reconnect `07 01 05`, `6a4e2f11`/`6a4e3202` gating) | `84/84 PASS` |
| `RadarLightControllerTest` | Warm verify (incl. `@Tst("TST-CON-078.2")` bakery manual `OFF`, unsolicited `SOLID` suppression, `0` re-arm writes, reconnect, `MANUAL`, brake preemption) | `49/49 PASS` |
| `ANTBikeLightDeviceTest`, `SmartRadarLightEngineTest` | Warm verify (incl. `@Tst("TST-CON-078.2")` ANT+ `unsolicited` suppression, reconnect repo preservation & Page `0x22` `OFF` re-dispatch) | `12/12`, `11/11 PASS` |
| `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest` | Warm verify (LoC ceilings: `BTLERadarDevice 1,468/1,500`, `RadarLightController 1,271/1,500`, `RearVueLightModeCodec 137/140`, `my_btle_device.md` `v1.0.46`) | `16/16`, `3/3 PASS` |
| `tools/test_ble_radar_simulator.py`, `tools/test_replay_workout.py` | `python3 -m unittest -v tools/test_ble_radar_simulator.py tools/test_replay_workout.py` (`07 01 <1..5>` + authentic slots `0..4`) | `87/87 PASS` (`13` + `74`) |
| `:app:detekt` & `:app:pmdMain` | Warm verify static analysis | `0` issues (`PASS`) |
| `tools/verify_requirement_governance.py` | Living doc shards (`tst_tracking_cockpit_part2.md` `4,000/4,000`), Q1–Q5, Chesterton's Fence, indexes | `PASS` (`exit 0`) |
| `tools/auto_gate.py --ticket ATT-10710 --tier tier-a --write-bundle` | Automated quality gate & SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10710/manifest.json`) | `PASS` |
| On-Device / UI Note | Non-UI BLE protocol & controller state fix (`0` UI/Compose/resource edits); live APK smoke deferred to Stage 6 / Ceremony 2 | `N/A (non-UI)` |

## 3. Acceptance Criteria Verification
- **AC-1 (Manual `OFF` Persists Across Parked Passing Cars & Reconnects)**: Verified via `RadarLightControllerTest#testManualOffPersistsAcrossParkedUnsolicitedSolidWithoutRearmingThreatFlash_tstCon078_2` & `BTLERadarDeviceTest#testRearVue0x07PersistentModeRoundTripSlotDecodingAndDiagnostics_tstCon078_1`: `_currentMode` stays `OFF`, `effectiveHardwareThreatFlash` stays `false` (`0` re-arm writes), reconnect re-dispatches `07 01 05`, `MANUAL` physical button presses stay unblocked, and next tap steps `OFF -> AUTO`.
- **AC-2 (`07 01 <mode>` Command & `6a4e2f14` Slot Decoding)**: Verified across all 5 modes in `BTLERadarDeviceTest`, `tools/test_ble_radar_simulator.py`, and `tools/test_replay_workout.py` (`01 04 FF 01 -> OFF`, `20 07 01` ACK `Log.i`, `0x04`-vs-`0x07` isolation, legacy `6a4e3202` unchanged).
- **AC-3 (Telemetry & Living Docs)**: Verified unconditional `Log.i` diagnostics on outbound `0x07`, all `6a4e2f14` frames, and `updateHardwareLightMode()` transitions/suppressions; `REQ-CON-031`, `REQ-CON-077`, `TST-CON-031`, `TST-CON-078`, and `my_btle_device.md` synchronized (`0` string changes).
