# Weekly PO Decision Session Digest — 2026-KW50

* **Window**: `2026-12-07` .. `2026-12-13`
* **Last Approved Baseline**: `01b17236f5f01752646eaacb4acc2d1d321a6f8c`
* **Candidate Baseline**: `develop @ 8589c9ef`
* **Target PO Session Duration**: 30–60 minutes (`ATT-9545`)

## 1. New / Changed Requirements (`REQ-*` & `SYSREQ-*`)
* `REQ-CON-029: Built-in Cycling Radar Traffic Simulator & Scenario Engine [Retired]`
* `REQ-CON-032: ANT+ Cycling Rearview Radar Profile (Device Type 0x28) Acquisition & Target Demuxing [Verified]`
* `REQ-CON-036: Resilient Mid-Workout BLE Peripheral Reconnection, Scan-Quota Throttling & Hardware Auto-Connect Architecture [Verified]`
* `REQ-CON-037: ANT+ Bike Radar Cold-Start Channel Acquisition and UsbAntService Race Resilience [Superseded]`
* `REQ-CON-038: ANT+ Bike Radar Continuous Discovery, Channel Event Re-Opening & ExtendedData SDK Parsing [Superseded]`
* `REQ-CON-039: ANT+ Bike Radar Shutdown Cleanup, MainLooper Thread Serialization & Channel-Close Reconnect [Superseded]`
* `REQ-CON-040: ANT+ Radar Track Identity Continuity, 0-Bin Target Ingestion & Rolling Window Latch Preservation [Superseded]`
* `REQ-CON-041: Concurrent Radar Source Arbitration & Multi-Transport State Decoupling [Verified]`
* `REQ-CON-042: Radar Application State Preservation During Hardware Packet Ingestion [Superseded]`
* `REQ-CON-043: Cockpit Radar Tail Light Button, Live Auto Status & Canonical Action Row [Verified]`
* `REQ-CON-044: Instance-Isolated Connection State & Multi-Device Gating for BLE & ANT+ Radar [Superseded]`
* `REQ-CON-045: Polar Live IMU Streaming Bridge Search Timeout & GATT Contention Recovery [Verified]`
* `REQ-CON-046: Radar `isAutoMode` Preservation Across Telemetry Frames, Simulator & Source Arbitration [Superseded]`
* `REQ-CON-047: Compact Quick-Switch Sheet & Shared 2-Column RadarLightModeGrid, Button-Matching Icons & Ascending Mode Order [Superseded]`
* `REQ-CON-070: Unified BLE Scan Coordinator, Cross-Stack 30s Scan Quota, Learned Public/Random Address Resolution & `ACTION_STATE_CHANGED` Recovery (`ATT-10433`) [Verified]`
* `REQ-CON-071: Per-GATT BLE Service Configuration, Idempotent Reconnect & Clean Bluetooth-Toggle / Replacement Teardown (`ATT-10425`) [Verified]`
* `REQ-CON-072: BLE GATT Teardown Drain, Stale-Callback & HR Staleness Hardening, ANT+ Search Broadcast Idempotency, `DeviceManager` Lifecycle Synchronization & Radar Coroutine Cancellation (`ATT-10112`) [Verified]`
* `REQ-CON-073: UID-Wide BLE Scan Priority Reservation, Interactive Discovery Fence, Polar SDK Connect-Scan Accounting & Background Rejection Backoff (`ATT-10423`) [Verified]`
* `REQ-CON-074: Paired BLE Target GATT Service Validation, Mismatched-Link Teardown & Deferred Search-Match Signaling (`ATT-10422`) [Verified]`
* `REQ-CON-075: Main-Looper Remote Search Dispatch & Non-Looper ANT+ Defense-in-Depth (`ATT-10474`) [Verified]`
* `REQ-CON-076: HRM-Scoped Paired Device Search for Morning HRV Check & Active-Queue Reprioritization (`ATT-10470`) [Verified]`
* `REQ-DAT-048: SQLite Null-Safe Summary Getters, `LIMIT 1`/Single-Pragma Sample Queries, Cursor-Safe/UTC `DevicesDatabaseManager`, `paired = 1` Remote Device Filtering, Route Upgrade/Duplication Hygiene & Locale-Independent Extrema Mapping (`ATT-8128`, refined `ATT-10134`) [Verified]`
* `REQ-EXP-055: StravaUploader Non-Destructive Error Classification & Cancellable Polling, and StravaEquipmentSync Hardening (`ATT-10193`) [Verified]`
* `REQ-FIL-018: Epoch-Bounded Barometric Calibration & Non-Barometric Column Isolation [Superseded]`
* `REQ-FIL-019: Post-Workout ERTS Smoother GNSS Fix Gating, Origin Anchoring & Output Sanity Guard [Superseded]`
* `REQ-FIL-020: MSL Normalization, Reference Precedence, and Elevation Hysteresis for ATT Fused Altitude [Superseded]`
* `REQ-FIL-059: On-Device Motorized Vehicle Driving Detection via GNSS, IMU, Grade & Sensor Fusion (`ATT-9834`, `ATT-10075`, `ATT-10469`) [Verified]`
* `REQ-FIL-075: Virtual `STEP_LENGTH` & `VERTICAL_RATIO` on `ATT_FUSED`, Post-Workout ERTS Refresh & `Laps.db` Running Dynamics Persistence (`ATT-10011`, `ATT-10387`) [Verified]`
* `REQ-FIL-076: ERTS Cross-Pause Barometric-Bias Coupling, Calibrated Wheel Arc-Length Preservation & MSL Geoid Reference Hygiene (`ATT-10321`) [Verified]`
* `REQ-FIL-077: ERTS Canopy Velocity-Collapse Immunity, Unanchored-Standstill Altitude Protection & Indoor-Stop Multipath Parity (`ATT-10293`) [Verified]`
* *(+93 more — inspect `git diff 01b17236f5f01752646eaacb4acc2d1d321a6f8c..develop -- docs/requirements/ docs/system/`)*

## 2. Governed Work-Product Working-Tip Deltas (`DOC-*`)
* `DOC-GOV-RULES` (`.agents/rules/aspice_governance.md`, v`1.0.50`, Status: `Reviewed`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Reviewed (delta since 01b17236)`)
* `DOC-ARC-MAIN` (`docs/architecture.md`, v`1.0.110`, Status: `Reviewed`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Reviewed (delta since 01b17236)`)
* `DOC-ARC-ADR001` (`docs/architecture/adr_001_java_core_services_migration.md`, v`1.2.0`, Status: `Approved`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Clean`)
* `DOC-ARC-ADR002` (`docs/architecture/adr_002_foreground_tracking_service.md`, v`1.0.0`, Status: `Approved`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Clean`)
* `DOC-ARC-ADR003` (`docs/architecture/adr_003_banal_sensor_bus.md`, v`1.0.1`, Status: `Approved`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Clean`)
* `DOC-ARC-ADR004` (`docs/architecture/adr_004_sqlite_managers_vs_room.md`, v`1.0.0`, Status: `Approved`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Clean`)
* `DOC-ARC-ADR005` (`docs/architecture/adr_005_hybrid_preferences_datastore.md`, v`1.0.0`, Status: `Approved`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Clean`)
* `DOC-ARC-ADR006` (`docs/architecture/adr_006_incremental_compose_navigation.md`, v`1.0.1`, Status: `Approved`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Clean`)
* `DOC-ARC-ADR007` (`docs/architecture/adr_007_ble_ant_sensor_abstraction.md`, v`1.0.1`, Status: `Approved`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Clean`)
* `DOC-ARC-DD-BANAL` (`docs/architecture/detailed_design/banal_service.md`, v`1.0.42`, Status: `Reviewed`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Reviewed (delta since 01b17236)`)
* `DOC-ARC-DD-FUSION` (`docs/architecture/detailed_design/fusion_ekf.md`, v`1.0.41`, Status: `Reviewed`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Reviewed (delta since 01b17236)`)
* `DOC-ARC-DD-BTLE` (`docs/architecture/detailed_design/my_btle_device.md`, v`1.0.35`, Status: `Reviewed`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Reviewed (delta since 01b17236)`)
* `DOC-ARC-DD-PERSIST` (`docs/architecture/detailed_design/persistence_managers.md`, v`1.0.16`, Status: `Reviewed`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Reviewed (delta since 01b17236)`)
* `DOC-ARC-DD-TRK` (`docs/architecture/detailed_design/tracker_service.md`, v`1.0.29`, Status: `Reviewed`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Reviewed (delta since 01b17236)`)
* `DOC-ARC-DD-WKO` (`docs/architecture/detailed_design/workout_repository.md`, v`1.0.22`, Status: `Reviewed`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Reviewed (delta since 01b17236)`)
* `DOC-ARC-INT` (`docs/architecture/integration_strategy.md`, v`1.0.1`, Status: `Approved`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Reviewed (delta since 01b17236)`)
* `DOC-ARC-IF` (`docs/architecture/interfaces.md`, v`1.0.5`, Status: `Approved`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Clean`)
* `DOC-ARC-UNITS` (`docs/architecture/sensor_units.md`, v`1.0.4`, Status: `Approved`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Clean`)
* `DOC-STD-CODING` (`docs/coding_standards.md`, v`1.0.4`, Status: `Reviewed`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Reviewed (delta since 01b17236)`)
* `DOC-STD-DESIGN` (`docs/design_guidelines.md`, v`1.0.5`, Status: `Approved`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Clean`)
* `DOC-MGT-CM` (`docs/management/cm_plan.md`, v`1.2.7`, Status: `Reviewed`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Reviewed (delta since 01b17236)`)
* `DOC-MGT-LEAN-AAA-EVAL` (`docs/management/lean_aaa_v2_evaluation.md`, v`1.0.1`, Status: `Approved`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Reviewed (delta since 01b17236)`)
* `DOC-MGT-LEAN-AAA` (`docs/management/lean_aaa_v2_experiment.md`, v`1.0.0`, Status: `Approved`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Clean`)
* `DOC-MGT-QA` (`docs/management/qa_plan.md`, v`1.3.6`, Status: `Approved`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Reviewed (delta since 01b17236)`)
* `DOC-MGT-REL` (`docs/management/release_plan.md`, v`2.1.0`, Status: `Approved`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Reviewed (delta since 01b17236)`)
* `DOC-MGT-RISK` (`docs/management/risk_register.md`, v`1.3.87`, Status: `Reviewed`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Reviewed (delta since 01b17236)`)
* `DOC-MGT-SCHICHT` (`docs/management/schichtbetrieb.md`, v`1.1.0`, Status: `Reviewed`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Reviewed (delta since 01b17236)`)
* `DOC-MGT-INVENTORY` (`docs/management/tooling_and_doc_inventory.md`, v`1.0.3`, Status: `Approved`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Clean`)
* `DOC-GOV-PROJECT` (`docs/project_governance.md`, v`1.0.1`, Status: `Approved`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Clean`)
* `DOC-GOV-PROTOCOL` (`docs/project_protocol.md`, v`1.0.7`, Status: `Reviewed`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Reviewed (delta since 01b17236)`)
* `DOC-REQ-INDEX` (`docs/requirements.md`, v`1.0.410`, Status: `Reviewed`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Reviewed (delta since 01b17236)`)
* `DOC-REQ-PERIODS` (`docs/requirements/req_aftermath_periods.md`, v`1.0.109`, Status: `Reviewed`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Reviewed (delta since 01b17236)`)
* `DOC-REQ-REVIEWS` (`docs/requirements/req_aftermath_reviews.md`, v`1.0.35`, Status: `Reviewed`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Reviewed (delta since 01b17236)`)
* `DOC-REQ-MIG-P1` (`docs/requirements/req_data_migration_export_part1.md`, v`1.0.8`, Status: `Reviewed`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Clean`)
* `DOC-REQ-MIG-P2` (`docs/requirements/req_data_migration_export_part2.md`, v`1.0.97`, Status: `Reviewed`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Reviewed (delta since 01b17236)`)
* `DOC-REQ-MAPS` (`docs/requirements/req_maps_navigation.md`, v`1.0.66`, Status: `Reviewed`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Reviewed (delta since 01b17236)`)
* `DOC-REQ-PRO-P1` (`docs/requirements/req_process_stability_part1.md`, v`1.0.8`, Status: `Reviewed`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Reviewed (delta since 01b17236)`)
* `DOC-REQ-PRO-P2` (`docs/requirements/req_process_stability_part2.md`, v`1.0.124`, Status: `Reviewed`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Reviewed (delta since 01b17236)`)
* `DOC-REQ-PRO-P3` (`docs/requirements/req_process_stability_part3.md`, v`1.0.89`, Status: `Reviewed`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Reviewed (delta since 01b17236)`)
* `DOC-REQ-SET` (`docs/requirements/req_settings_profiles.md`, v`1.0.130`, Status: `Reviewed`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Reviewed (delta since 01b17236)`)
* `DOC-REQ-STP` (`docs/requirements/req_store_presence.md`, v`1.0.1`, Status: `Approved`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Clean`)
* `DOC-REQ-TRK-P1` (`docs/requirements/req_tracking_cockpit_part1.md`, v`1.0.33`, Status: `Approved`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Clean`)
* `DOC-REQ-TRK-P2` (`docs/requirements/req_tracking_cockpit_part2.md`, v`1.0.133`, Status: `Reviewed`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Reviewed (delta since 01b17236)`)
* `DOC-REQ-TRK-P3` (`docs/requirements/req_tracking_cockpit_part3.md`, v`1.0.236`, Status: `Reviewed`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Reviewed (delta since 01b17236)`)
* `DOC-REQ-TRK-P4` (`docs/requirements/req_tracking_cockpit_part4.md`, v`1.0.11`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-REQ-UI-P1` (`docs/requirements/req_ui_design_system_part1.md`, v`1.0.3`, Status: `Approved`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Clean`)
* `DOC-REQ-UI-P2` (`docs/requirements/req_ui_design_system_part2.md`, v`1.0.7`, Status: `Approved`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Clean`)
* `DOC-REQ-UI-P3` (`docs/requirements/req_ui_design_system_part3.md`, v`1.0.7`, Status: `Reviewed`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Reviewed (delta since 01b17236)`)
* `DOC-REQ-UI-P4` (`docs/requirements/req_ui_design_system_part4.md`, v`1.0.9`, Status: `Reviewed`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Reviewed (delta since 01b17236)`)
* `DOC-REQ-UI-P5` (`docs/requirements/req_ui_design_system_part5.md`, v`1.0.44`, Status: `Reviewed`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Clean`)
* `DOC-REQ-UI-P6` (`docs/requirements/req_ui_design_system_part6.md`, v`1.0.55`, Status: `Reviewed`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Reviewed (delta since 01b17236)`)
* `DOC-SYS-STK` (`docs/system/stakeholder_requirements.md`, v`1.0.0`, Status: `Approved`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Clean`)
* `DOC-SYS-INT` (`docs/system/sys_integration_tests.md`, v`3.0.2`, Status: `Reviewed`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Reviewed (delta since 01b17236)`)
* `DOC-SYS-VER` (`docs/system/sys_verification_protocol.md`, v`1.2.2`, Status: `Reviewed`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Reviewed (delta since 01b17236)`)
* `DOC-SYS-DEX` (`docs/system/sysreq_data_exchange.md`, v`2.0.8`, Status: `Reviewed`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Reviewed (delta since 01b17236)`)
* `DOC-SYS-TRK` (`docs/system/sysreq_live_tracking.md`, v`2.0.39`, Status: `Reviewed`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Reviewed (delta since 01b17236)`)
* `DOC-SYS-ARC` (`docs/system/system_architecture.md`, v`1.3.3`, Status: `Reviewed`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Clean`)
* `DOC-SYS-CTX` (`docs/system/system_context.md`, v`1.3.9`, Status: `Reviewed`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Clean`)
* `DOC-SYS-TRC` (`docs/system/system_software_traceability.md`, v`2.0.42`, Status: `Reviewed`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Reviewed (delta since 01b17236)`)
* `DOC-TST-INDEX` (`docs/tests.md`, v`1.0.411`, Status: `Reviewed`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Reviewed (delta since 01b17236)`)
* `DOC-TST-PERIODS` (`docs/tests/tst_aftermath_periods.md`, v`1.0.119`, Status: `Reviewed`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Reviewed (delta since 01b17236)`)
* `DOC-TST-REVIEWS` (`docs/tests/tst_aftermath_reviews.md`, v`1.0.38`, Status: `Reviewed`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Reviewed (delta since 01b17236)`)
* `DOC-TST-MIG` (`docs/tests/tst_data_migration_export.md`, v`1.0.100`, Status: `Reviewed`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Clean`)
* `DOC-TST-MAPS` (`docs/tests/tst_maps_navigation.md`, v`1.0.67`, Status: `Reviewed`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Reviewed (delta since 01b17236)`)
* `DOC-TST-PRO-P1` (`docs/tests/tst_process_stability_part1.md`, v`1.0.10`, Status: `Approved`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Reviewed (delta since 01b17236)`)
* `DOC-TST-PRO-P2` (`docs/tests/tst_process_stability_part2.md`, v`1.0.207`, Status: `Reviewed`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Reviewed (delta since 01b17236)`)
* `DOC-TST-SET` (`docs/tests/tst_settings_profiles.md`, v`1.0.133`, Status: `Reviewed`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Reviewed (delta since 01b17236)`)
* `DOC-TST-STP` (`docs/tests/tst_store_presence.md`, v`1.0.1`, Status: `Approved`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Clean`)
* `DOC-TST-TRK-P1` (`docs/tests/tst_tracking_cockpit_part1.md`, v`1.0.143`, Status: `Reviewed`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Reviewed (delta since 01b17236)`)
* `DOC-TST-TRK-P2` (`docs/tests/tst_tracking_cockpit_part2.md`, v`1.0.261`, Status: `Reviewed`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Reviewed (delta since 01b17236)`)
* `DOC-TST-TRK-P3` (`docs/tests/tst_tracking_cockpit_part3.md`, v`1.0.12`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-TST-UI-P1` (`docs/tests/tst_ui_design_system_part1.md`, v`1.0.5`, Status: `Approved`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Clean`)
* `DOC-TST-UI-P2` (`docs/tests/tst_ui_design_system_part2.md`, v`1.0.17`, Status: `Reviewed`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Reviewed (delta since 01b17236)`)
* `DOC-TST-UI-P3` (`docs/tests/tst_ui_design_system_part3.md`, v`1.0.72`, Status: `Reviewed`, Baseline: `2026-KW49 @ 01b17236`, Working-Tip-State: `Clean`)

## 3. Release Scope Changes (`docs/management/release_plan.md`)
```text
docs/management/release_plan.md | 37 ++++++++++++++++++++++---------------
 1 file changed, 22 insertions(+), 15 deletions(-)
```

## 4. Random Audit Sample (2 Accepted Tickets & Evidence)
* **ATT-10428** (`add6ace6`): ATT-10428: Remove non-interactive disconnected radar broken-link badge icon from RadarEdgeOverlay — Evidence: `docs/engineering/test_evidence/tickets/ATT-10428` | Doc: `docs/engineering/tickets/ATT-10428.md`
* **ATT-10111** (`2f53441f`): ATT-10111: Fix CyclingPowerMetricsDevice reset, ANTBikeRadarDevice scalar sensors/shutdown, API 26-30 BLE gate and scheduler hardening — Evidence: `docs/engineering/test_evidence/tickets/ATT-10111` | Doc: *Legacy/Tier-C*

## 5. Open Deviations
* **2026-KW50**: `PO session not performed` — Weekly PO decision session did not take place; recorded truthfully with zero synthetic approval.

## 6. Weekly Method Scorecard
### Weekly Method Scorecard — 2026-KW50 (`process_version: aaa-v2`)
Marker: `[method-scorecard:2026-KW50:aaa-v2]` | Window: `2026-12-07` .. `2026-12-13` | Baseline: `2026-KW47` | Git SHA: `8589c9efd16e132714ba764792559c02d6ec4088`

| Metric | Baseline (`KW47`) | Current | Delta |
| :--- | ---: | ---: | ---: |
| Prod code lines added (`app/src/main/`) | 18.6% | 19.6% | +1.0 pp |
| Tests lines added | 27.2% | 25.3% | -1.9 pp |
| Per-ticket docs lines added | 13.2% | 6.6% | -6.6 pp |
| Living specs lines added | 15.9% | 4.2% | -11.7 pp |
| Process tooling / other docs | 25.0% | 44.4% | +19.4 pp |
| Commits touching `app/src/main/` | 52.3% | 34.2% | -18.1 pp |
| Gate 3 (`Tier A` Impl-Plan; Gates 1/2/4/5 retired) revision rate | 6.16% | 79.52% | +73.36 pp |
| Stage 6 ticket bounce rate | 34.5% | 45.0% | +10.5 pp |
| Stage 6 second-vendor independence (`Tier A`) | n/a | 13.7% | n/a |
| `process-escape` bugs | 5 | 13 | +8.0 |
| Completed tickets / SP | 160 / 313.0 | 137 / 364.0 | -23.0 / +51.0 |
| Mean wall min / ticket | 43.9 min | 73.6 min | +29.7 min |
| Measured human PO minutes | n/a | n/a | n/a |

**Risk-Tier Mix**: `tier-a`: 52 tickets (187.0 SP), `tier-b`: 64 tickets (155.0 SP), `tier-c`: 32 tickets (46.0 SP), `unclassified`: 19 tickets (6.0 SP)
**Population Reconciliation (Tiers vs. Throughput)**: Jira `Final Review (Human)`/`Erledigt` updated in-window = 167 (394.0 SP) vs. Schicht throughput = 137 (364.0 SP) [delta: +30 tickets / +30.0 SP; cohorts: in-window Schicht=97, prior-week updated=16, non-Schicht/undated=54]
**Gate Denominator Note**: Under Lean AAA v2 (`Rule 3.2`), Gates 1/2/4/5 prose subtasks are retired (replaced by `auto_gate.py`); current revision rate reflects `Tier A` Gate 3 (`Impl-Plan`) only (66/83), not directly comparable to the 5-gate `KW47` baseline.
**Machine Evidence Bundles (excluded from H1 denominator)**: `docs/engineering/test_evidence/tickets/**`: 28531 lines added (12.3% of raw repo lines).
**PO Acceptance Split**: `clean`: 149 | `with_refinement`: 12 | `with_po_bug_followup` (`accepted_with_bug_escape`, pre-release PO Abnahme): 3 (total accepted: 164 | `po_comment_coverage`: 144/164 (87.8%))
**Escape Reconciliation**: `process-escape`: 13 | `field-escape` (post-release): 0 | `po_review_bug_followups` (pre-release PO Abnahme): 3
**Stage 6 Provenance (`Tier A`)**: `independent_stage6_rate`: 13.7% (7/51) | `fallback`: 44 (with `quota_probe`: 34) | `fallback_reasons`: quota=0, outage=16, other=28 | `verified_plan_model`: 24/51
⚠️ **Stage 6 Second-Vendor Fallback Deviation (PO Visibility)**: `anthropic_upstream_outage`=16, `unsanctioned_other`=28 (track in `docs/engineering/qa_audits/post_hoc_claude_rereview_queue.md`).
⚠️ **Stage 6 Stale Probe Reuse Detected (`ATT-10105` / S-01)**: 12 probe ID(s) reused across multiple `tier-a` tickets (`025bfdb5`, `14963674`, `1b9f3a97`, `2ee9c317`, `3e975186`).
**Post-Hoc Claude Re-Review Queue (`docs/engineering/qa_audits/post_hoc_claude_rereview_queue.md`)**: 83/83 pending (`P0`: 19 [ATT-9939, ATT-9943, ATT-9940, ATT-9949, ATT-10052, ATT-10148, ATT-10153, ATT-10154, ATT-10147, ATT-10141, ATT-10142, ATT-10111, ATT-10134, ATT-10135, ATT-10323, ATT-10193, ATT-10198, ATT-10199, ATT-10212], `completed`: 0/83 (0.0%), `claude_defect_catch_rate`: n/a (0 completed))
⚠️ **OPEN DEVIATION — Weekly PO Session (2026-KW50)**: `NOT_PERFORMED` (PO session not performed — no synthetic approval).
⚠️ **Open PO Review Deviations (`po_sessions.jsonl`)**: 2026-KW50 (NOT_PERFORMED)
**Flake Register (`flake_register.jsonl`)**: `weekly_events`: 53 (`total`: 69, `open`: 66) | **Repeat Offenders (`>=2`)**: `Gradle :app:testDebugUnitTest batch 1/2 exited non-zero (rc=1; check compilation/test logs)` (10x, open, ATT-10115, ATT-10383, ATT-10384, ATT-10438, ATT-10471, ATT-10474, ATT-10485, ATT-10490), `Gradle :app:testDebugUnitTest batch 1/1 exited non-zero (rc=1; check compilation/test logs)` (5x, open, ATT-10169, ATT-10188, ATT-10387, ATT-10388, ATT-10429), `Gradle :app:testDebugUnitTest batch 2/2 exited non-zero (rc=1; check compilation/test logs)` (4x, open, ATT-10054, ATT-10115, ATT-10359, ATT-10397), `com.atrainingtracker.trainingtracker.build.MeasuredNfrBenchmarkTest.testNfr003_periodicTickLatency_measuredBelow50Ms` (2x, open, ATT-10340, ATT-9813), `com.atrainingtracker.trainingtracker.ui.map.ElevationSmoothingMathTest.testHighDensityBenchmark_10000Points` (2x, open, ATT-10078, ATT-10088)
**Legacy `[Verified]` TST Ratchet (`verified_tst_ratchet_baseline.json`)**: 1043/1093 remaining (-50 / 4.6% burned down; 21 doc-lint-only) | Top domains: `UI`: 404, `PRO`: 92, `TRK`: 70, `SET`: 61, `CON`: 46
**Weekly Test Suite (`weekly_2026_KW50`)**: `PASS (reconciled)` (11,373/11,373 passed; 9 first-run failure(s) reconciled)

## 7. PO Decision Record Command
```bash
python3 tools/po_weekly_session.py record-session --week 2026-KW50 --baseline-sha 8589c9ef --minutes <MINUTES> --tag --post-jira --stamp-all --notes "<Decisions>"
```
