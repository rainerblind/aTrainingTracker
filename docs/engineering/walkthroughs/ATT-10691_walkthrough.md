# Walkthrough: Stop AUTO Radar Tail Light & Compact Strip Bar Oscillation (`ATT-10691`)

- **Ticket**: `ATT-10691` (Epic `ATT-1286`, `tier-a`, `3 SP`, Target Release `V5.0.0`, Gate 3 `ATT-10774` PASSED)
- **Branch**: `feature/ATT-10691` (branched off `sprint/2026-12-20_01_Früh` @ `8e293bbf`)
- **Requirements / Tests**: `REQ-CON-082` (`.1`–`.3`) `[Verified]` ↔ `TST-CON-083` (`.1`–`.3`) `[Verified]` (`SYSREQ-TRK-002`, `SYSREQ-TRK-006`)
- **Localization Parity**: `N/A - 0 string changes`

## 1. Implemented Changes (RC-1, RC-2, RC-3)
1. **RC-1 — Pure-JVM BLE V1 Sliding-Chord Speed Estimator & Schmitt Trigger**:
   - Created [`RadarV1SpeedEstimator.kt`](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/app/src/main/java/com/atrainingtracker/banalservice/devices/radar/RadarV1SpeedEstimator.kt) (`159 / 160` LoC, `0` `android.*` dependencies) with bounded `<= 16` monotonic range-change anchor history (`V1RangeAnchorHistory`), `900 ms` target baseline (with `2..899 ms` growing warm-up after the initial quantization-edge guard), `> 2,000 ms` expired-anchor reset on live stalled tracks, `15.0 / 12.5 m/s` Schmitt trigger, `800 ms` fast-entry baseline floor, and `(chordDr - 1.0f) / (max(chordDtMs, 250L) / 1000f) >= 16.0f` immediate sub-baseline guard (zero `10–13 m/s` jitter spikes across 500 Monte Carlo seeds while escalating `>= 20 m/s` on Frame 1).
   - Delegated [`BTLERadarDevice.java`](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/app/src/main/java/com/atrainingtracker/banalservice/devices/bluetooth_le/BTLERadarDevice.java) (`1,474 / 1,500` LoC) `parseV1ThreatPacket()` per-track speed/threat computation to `RadarV1SpeedEstimator.stepTrack()` while preserving both 4-arg and 6-arg `TrackState` constructors and adding `@Nullable rangeAnchors` + 7-arg constructor.
2. **RC-2 — AUTO Tail-Light Stage 2 De-Escalation Hysteresis**:
   - Updated [`SmartRadarLightEngine.kt`](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/app/src/main/java/com/atrainingtracker/banalservice/devices/radar/SmartRadarLightEngine.kt) (`720 / 725` LoC) with leaf-`engineLock`-guarded `stage2HoldUntilRealtimeMs` (`STAGE2_HOLD_HYSTERESIS_MS = 3,500 ms`), cleared in both `stop()` and `reset()`. Holds Stage 2 (`NIGHT_FLASH` / `DAY_FLASH`) steadily across transient `APPROACHING` dips and brief clear gaps before a second fast car, while preserving sustained de-escalation, Stage 1 cooldown recovery, night anti-glare caps, StVZO clamping, manual override suspension, and brake-light preemption.
3. **RC-3 — Compact Strip Display Threat Hysteresis**:
   - Updated [`RadarOverlaySessionState.kt`](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/app/src/main/java/com/atrainingtracker/trainingtracker/ui/tracking/radar/RadarOverlaySessionState.kt) (`598 / 600` LoC) `rememberLatchedAndHysteresisState()` to apply `RadarThreatHysteresisSession.stabilize(heldRadarState)` unconditionally when `isConnectedAndActive` (removing the `&& isSmartOverlay` gate), leaving `RadarEdgeOverlay.kt` untouched so `ATT-10655`'s 3,000 ms clear-road auto-hide remains intact.
4. **SWE.3 & Traceability Sync**:
   - Updated [`my_btle_device.md`](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/docs/architecture/detailed_design/my_btle_device.md) (`v1.0.54`), [`req_tracking_cockpit_part4.md`](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/docs/requirements/req_tracking_cockpit_part4.md) (`v1.0.69`), [`tst_tracking_cockpit_part3.md`](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/docs/tests/tst_tracking_cockpit_part3.md) (`v1.0.84`), [`sysreq_live_tracking.md`](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/docs/system/sysreq_live_tracking.md) (`v2.0.75`), and [`system_software_traceability.md`](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/docs/system/system_software_traceability.md) (`v2.0.83`). Kept `docs/tests/tst_tracking_cockpit_part2.md` completely untouched (`3,999 / 4,000` lines).

## 2. Verification Summary
- **Targeted Unit, Compose UI & Contract Suites (`285/285 PASS`, `0` failures, `0` skipped)**:
  - `BTLERadarDeviceTest`: **88/88** (incl. 2 `@Tst("TST-CON-083.1")` suites with 500-seed `±50 ms` BLE jitter Monte Carlo checks)
  - `SmartRadarLightEngineTest`: **13/13** (incl. updated `tstCon034_5` Stage 2 hold & 2 `@Tst("TST-CON-083.2")` end-to-end/hysteresis/invariant suites)
  - `RadarLightControllerTest`: **50/50** | `RadarAlertManagerTest`: **39/39**
  - `RadarEdgeOverlayTest`: **67/67** (incl. 2 `@Tst("TST-CON-083.3")` LEFT/RIGHT stabilization + `ATT-10655` 3 s clear auto-hide + composite PNG export)
  - `RadarDisplayDropoutHoldTest`: **4/4** | `TrackingTabsRadarSmartOverlayUiTest`: **5/5**
  - `ArchitectureConformanceContractTest`: **16/16** | `DetailedDesignParityContractTest`: **3/3**
- **Static Analysis & Governance**:
  - `check_static_analysis_baselines.py --require-pmd --base-ref sprint/2026-12-20_01_Früh`: **PASS** (Detekt `8168/8168`, Lint `128/128` with `0` Recycle, PMD `60/60`)
  - `verify_requirement_governance.py`: **PASS** (`0` errors, `0` broken links)
  - `auto_gate.py --ticket ATT-10691 --tier tier-a --base-ref sprint/2026-12-20_01_Früh --batch-size 15 --write-bundle --advance-jira`: **PASS** (`docs/engineering/test_evidence/tickets/ATT-10691/`)
- **Rule 8.5 Visual Inspection**:
  - Visually inspected [`att10691_compact_strip_stabilized.png`](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/docs/engineering/test_evidence/tickets/ATT-10691/screenshots/att10691_compact_strip_stabilized.png) (`720x360`, `10 KB`, Light Stabilized Amber / Dark Sustained Fast / AMOLED Clear Left 3 s) via `read_file`: clean 22dp translucent rails, crisp target dots and badges, true `#000000` AMOLED panel, zero clipping or overlap.
