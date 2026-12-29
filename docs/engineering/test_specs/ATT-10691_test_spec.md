# Stage 2 Requirement & Test Specification: `ATT-10691` (Rev 1)

**Ticket**: `ATT-10691` (`3 SP`, `tier-a`, `severity-major`, Bug) | **Target Release**: `V5.0.0` | **Requirements**: `REQ-CON-082` (`.1`–`.3` `[Planned]`, in `req_tracking_cockpit_part4.md` `v1.0.68`) | **Tests**: `TST-CON-083` (`.1`–`.3` `[Planned]`, in `tst_tracking_cockpit_part3.md` `v1.0.83`)
**System Requirement(s)**: `SYSREQ-TRK-002`, `SYSREQ-TRK-006` (no external RF/HAL/API boundary changes; zero `SYS.2`/`SYS.3` edits required)
**Localization Parity**: `N/A - 0 string changes` (signal processing, light state machine, overlay session wiring & tests only)

## 1. Formal Requirements (`REQ-CON-082` `[Planned]`, `REQ-PRO-161` Q1–Q4 Compliant)
- **Attributes**: `Priority: High` | `Type: Functional` | `Verification Method: Unit, Integration`
- **`REQ-CON-082.1`** (*Windowed BLE V1 Closing-Speed Estimation & Schmitt-Trigger Fast-Threat Classification*): BLE V1 target tracking SHALL derive closing speed over a monotonic sliding range-transition window (`900 ms` target baseline, growing `2..899 ms` warm-up after the initial quantization-edge guard, resetting cleanly to `0.0 m/s` when all carried anchors exceed `2,000 ms`) and classify `FAST_APPROACHING` via a Schmitt trigger entering at `>= 15.0 m/s` once baseline age reaches `>= 800 ms` (immediate sub-`800 ms` escalation strictly when `(dr - 1.0 m) / max(dt, 0.25 s) >= 16.0 m/s`, i.e., `>= 20 m/s` vehicles, rejecting `10–13 m/s` `±50 ms` BLE jitter spikes) and exiting strictly below `12.5 m/s`, preserving exact `1 Hz` chords, `1,000 ms` same-range carry/decay, immediate receding zeroing, and `2,000 ms` stale reset.
- **`REQ-CON-082.2`** (*AUTO Tail-Light Stage 2 De-Escalation Hysteresis & Cooldown Recovery*): Automatic tail-light stage resolution SHALL enforce a `3,500 ms` Stage 2 de-escalation hold window so transient dips to `APPROACHING` or brief `NONE` gaps before a second `FAST_APPROACHING` car hold Stage 2 (`NIGHT_FLASH` / `DAY_FLASH`) steadily without bouncing to `SOLID`, stepping cleanly to Stage 1 after `>= 3,500 ms` of sustained `APPROACHING` or to baseline Stage 0 (`PELOTON` / `OFF`) once `NONE` persists past `3,500 ms`, while preserving immediate escalation, `1,500 ms` rate limiting, night anti-glare caps, StVZO clamping, manual override, and brake-light preemption.
- **`REQ-CON-082.3`** (*Compact Strip Threat Hysteresis & Clear Auto-Hide Parity*): Connected active radar overlay sessions SHALL apply per-target display threat hysteresis (`3` escalate / `4` de-escalate, `0`-frame initial lag, immediate clear/disconnect reset) identically to both `COMPACT_STRIP` (`LEFT`/`RIGHT` rail, dots, pulse, badge pill) and `SMART_OVERLAY` without altering `ATT-10655` `3,000 ms` clear-road green-rail hold + `300 ms` fade-out.

### Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Refines `REQ-CON-028.4.6` (`BTLERadarDevice.java`), `REQ-CON-034.5.2` (`SmartRadarLightEngine.kt`), `REQ-TRK-062.2` & `REQ-TRK-089.2` (`RadarOverlaySessionState.kt`, `RadarEdgeOverlay.kt`).
2. **Historical Origin & Commit Trace**: `ATT-7543` (`REQ-CON-028`), `88ed2667` (`ATT-5104`), `1515bd59` (`ATT-8673`), `ATT-8958` (`REQ-TRK-089`), `23f44fc5` (`ATT-10608`), `8e293bbf` (`ATT-10655`).
3. **Root Reason for Existing Formulation**: Single-step V1 `dr/dt` lacked quantization smoothing; `ATT-5104` only held cooldown on `NONE` (dropping Stage 2 to Stage 1); `ATT-8958` restricted `RadarThreatHysteresisSession` to `SMART_OVERLAY` to leave legacy rail unchanged.
4. **Preservation of Core Invariants**: Retains `15.0 m/s` fast-threat entry, immediate `>= 20 m/s` escalation, `1,000 ms` stall decay, receding zeroing, night anti-glare cap, StVZO clamping, manual override, brake preemption, `1.5 s` rate limit, `ATT-10655` `3,000 ms` clear auto-hide, `tst_tracking_cockpit_part2.md <= 4,000` lines, and `0` string/DB changes.

## 2. Acceptance Criteria (Given-When-Then)
- **AC-1 (Stable AUTO Light Mode on Quantized Steady-Speed V1 Approach — Night & Day)**:
  - *Given* `SmartRadarLightEngine` is active in `AUTO` mode (Night/Tunnel and Daytime) and a BLE V1 vehicle approaches steadily at `14–16 m/s` at `4 Hz` (`dr` alternating `3 m` / `4 m`, or with `±50 ms` BLE jitter),
  - *When* packets arrive continuously over `10+ s`,
  - *Then* the tail light performs at most one monotonic escalation and NEVER oscillates between `SOLID` and `NIGHT_FLASH` (or `SOLID` and `DAY_FLASH`).
- **AC-2 (Stable Compact Strip Rail Color — No Red/Orange Flicker)**:
  - *Given* `RadarEdgeOverlay` is in `COMPACT_STRIP` mode (`LEFT` or `RIGHT`) and incoming raw frames jitter between `FAST_APPROACHING` and `APPROACHING`,
  - *When* rendered via `RadarOverlaySessionState` / `CompactStripRadarEdgeOverlayContent`,
  - *Then* the vertical edge bar and badge pill apply `RadarThreatHysteresisSession` without red ↔ orange flicker while preserving `3,000 ms` clear-road auto-hide.
- **AC-3 (Stage 2 De-Escalation Hysteresis & Cooldown Recovery Preserved)**:
  - *Given* `SmartRadarLightEngine` is in Stage 2 (`NIGHT_FLASH` at night / `DAY_FLASH` in daytime),
  - *When* a brief `1–2` frame dip to `APPROACHING` or a brief clear gap before a second `FAST_APPROACHING` car occurs within `3,500 ms`, and then the road stays clear past `3,500 ms`,
  - *Then* the light holds Stage 2 steadily without premature `SOLID` toggling and returns cleanly to baseline (`PELOTON` / `OFF`) once clear, preserving StVZO, manual override, and brake-light preemption.
- **AC-4 (Targeted Regression & Contract Tests)**:
  - *Given* unit/UI tests across `BTLERadarDeviceTest`, `SmartRadarLightEngineTest`, and `RadarEdgeOverlayTest`,
  - *When* targeted suites and static/architecture checks run,
  - *Then* all tests pass with `0` oscillation or safety regressions and `BTLERadarDevice.java <= 1,500` LoC.

## 3. Verification & Traceability Matrix (`TST-CON-083` `[Planned]`)
| Test ID | Target Suite & `@Tst` Methods | Verified Criteria & Invariants |
| :--- | :--- | :--- |
| `TST-CON-083.1` | `BTLERadarDeviceTest#testV1SlidingWindowAndSchmittTrigger_eliminates4HzQuantizationAndJitterOscillation_tstCon083_1` | AC-1, AC-4: 4 Hz `14/15/16 m/s` (`dr` `3/4 m`) + `±50 ms` jitter -> `<= 1` monotonic escalation, `0` oscillations; `10–13 m/s` jitter -> `0` false Frame-1 or `< 800 ms` warm-up spikes. |
| `TST-CON-083.1` | `BTLERadarDeviceTest#testV1ClosingSpeed_preservesImmediateFastEscalationDecelerationStallRecedingAndStaleReset_tstCon083_1` | AC-1, AC-4: `>= 20 m/s` Frame-1 immediate escalation (4 Hz & `<= 250 ms` 8 Hz), `20 -> 8 m/s` de-escalation (`< 12.5 m/s`), `1 Hz` chords, `8 Hz` `3 m/s` overtake, `1 s` stall decay, `> 2 s` stalled-then-`dr>0` expired-anchor reset, receding zero, `2 s` stale reset. |
| `TST-CON-083.2` | `SmartRadarLightEngineTest#testStage2DeescalationHysteresis_preventsSolidFlappingAndPreservesCooldownRecovery_tstCon083_2` | AC-3, AC-4: Stage 2 brief `APPROACHING` hold, sustained `>= 3.5 s` Stage 2 → 1 step-down, brief `NONE` + second fast car hold (`0` `SOLID` toggle), Stage 1 → `NONE` Stage 1 hold, `>= 3.5 s` clear baseline recovery (`PELOTON`/`OFF`), `previewTargetMode()` purity, `stop()`/`reset()` clear. |
| `TST-CON-083.2` | `SmartRadarLightEngineTest#testV1QuantizedApproachEndToEnd_nightAndDayAutoLightZeroOscillationAndSafetyInvariants_tstCon083_2` | AC-1, AC-3, AC-4: End-to-end 10+ s 4 Hz quantized V1 stream into `SmartRadarLightEngine` (Night & Day), `<= 1` escalation, `0` toggles; night anti-glare (never `DAY_FLASH`), StVZO clamp, manual override, brake preemption. |
| `TST-CON-083.3` | `RadarEdgeOverlayTest#testCompactStripEdgeBar_stabilizesJitteringThreatFramesAndPreserves3sAutoHide_tstCon083_3` | AC-2, AC-4: `COMPACT_STRIP` `LEFT` & `RIGHT` rail/badge stabilize alternating `FAST`/`APPROACHING` frames (`3`/`4` hysteresis, `0` Frame-1 lag), reset on clear/disconnect, preserve `ATT-10655` 3 s clear auto-hide; plus `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`, `:app:detekt`, `:app:pmdMain`. |
