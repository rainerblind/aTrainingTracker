# Weekly PO Decision Session Digest — 2026-KW51

* **Window**: `2026-12-14` .. `2026-12-20`
* **Last Approved Baseline**: `8589c9efd16e132714ba764792559c02d6ec4088`
* **Candidate Baseline**: `develop @ d05af810`
* **Target PO Session Duration**: 30–60 minutes (`ATT-9545`)

## 1. New / Changed Requirements (`REQ-*` & `SYSREQ-*`)
* `REQ-ARC-001: Safe Enum Deserialization, Observability & Crash Immunity Across External Boundaries [Verified]`
* `REQ-ARC-002: Exception Handling Hygiene, Fatal Error Propagation, Diagnostic Logging & Thread Interrupt Preservation [Verified]`
* `REQ-ARC-003: God Class Splitting, Dead Code Elimination, Thread-Safe Visibility & API Modernization [Verified]`
* `REQ-ARC-004: Android Framework Reflection Constructor Compatibility & Lifecycle ViewModel Factory Hygiene [Verified]`
* `REQ-ARC-005: Java Core Services Architecture Decision Record & Prioritized Migration Strategy [Verified]`
* `REQ-ARC-006: Java Core Migration: Pure Signal Filters Kotlin Migration & ADR-001 Contract Alignment [Verified]`
* `REQ-ARC-007: Java Core Migration: Leaf Sensor Formatters Kotlin Migration & Interoperability Parity [Verified]`
* `REQ-ARC-008: Java Core Migration: Golden Master Characterisation Test Scaffolding for TrackerService & BANALService [Verified]`
* `REQ-ARC-009: Java Core Migration: Modernize SQLite Database Managers via Repository Interfaces [Verified]`
* `REQ-ARC-010: Java Core Migration: Streaming File Writers (BaseFileWriter, TCXFileWriter, FitFileWriter) Kotlin Migration & Interoperability Parity [Verified]`
* `REQ-BLD-001: R8 Minification, Resource Shrinking and DEX Code Obfuscation with Safe ProGuard Keep Rules [Verified]`
* `REQ-BLD-002: Release CI Automated Test & Lint Gating with Baseline Hygiene [Verified]`
* `REQ-BLD-003: Manifest Component Security, Intent Filter Scoping & Permission Configuration Hygiene [Verified]`
* `REQ-CLM-012: Climb Ingestion DEM FIETS Calibration, Memory-Bounded Cleanup & Live Climb State-Machine/Concurrency Hardening [Verified]`
* `REQ-CON-006: Support barometric pressure sensors for altitude [Verified]`
* `REQ-CON-010: Internal Sensor Pairing [Verified]`
* `REQ-CON-012: Asynchronous BLE GATT Lifecycle, Thread-Safe Concurrency & Read Queue Null-Safety [Verified]`
* `REQ-CON-013: Barometric Altitude Sensor Initialization & Null-Safe Correction Dispatch [Verified]`
* `REQ-CON-014: BLE GATT Measurement Packet Parsing Resilience & Null-Safe Telemetry Extraction [Verified]`
* `REQ-CON-015: Smartphone Battery Level and Estimated Remaining Duration Telemetry Sensors (`PHONE_BATTERY` & `BATTERY_REMAINING_TIME`) [Verified]`
* `REQ-CON-016: Smartphone Battery Remaining Duration Continuous Countdown & Discrete Transition Drain Rate Architecture [Verified]`
* `REQ-CON-017: Barometric Altimeter Idempotent Calibration, Delta Shift Dispatch, Physical Sanity Limiting & Historical Workout Data Sanitization [Verified]`
* `REQ-CON-018: Robust Bluetooth LE Sensor Discovery: GATT Queue Deadlock Prevention and State Reset in BTSearchForNewDevicesEngine [Verified]`
* `REQ-CON-019: Robust Bluetooth LE Sensor Discovery & Direct LE Transport Connection Architecture [Verified]`
* `REQ-CON-020: Resilient Bluetooth LE & ANT+ Reconnection, Immutable Telemetry Dispatch, and Queue Integrity Architecture [Verified]`
* `REQ-CON-021: BLUETOOTH_ADMIN Manifest Declaration for Android 8–11 Compatibility and Defensive BLE Scan Exception Handling [Verified]`
* `REQ-CON-022: Automated BLE/ANT+ Pedal Power Balance Reference Normalization & Obsolete UI Checkbox Deprecation [Verified]`
* `REQ-CON-023: Paired BLE Random Static Address Resolution, Scan-Assisted Connection & Configurable Search Timeout [Verified]`
* `REQ-CON-024: BLE Crank Revolution 16-Bit Rollover, Precision & Disconnect State Reset [Verified]`
* `REQ-CON-025: ANT+ Device Driver Resource Cleanup & Telemetry Routing Safety [Verified]`
* *(+1052 more — inspect `git diff 8589c9efd16e132714ba764792559c02d6ec4088..develop -- docs/requirements/ docs/system/`)*

## 2. Governed Work-Product Working-Tip Deltas (`DOC-*`)
* `DOC-GOV-RULES` (`.agents/rules/aspice_governance.md`, v`1.0.53`, Status: `Reviewed`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Reviewed (delta since 8589c9ef)`)
* `DOC-ARC-MAIN` (`docs/architecture.md`, v`1.0.126`, Status: `Reviewed`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Reviewed (delta since 8589c9ef)`)
* `DOC-ARC-ADR001` (`docs/architecture/adr_001_java_core_services_migration.md`, v`1.2.0`, Status: `Approved`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Clean`)
* `DOC-ARC-ADR002` (`docs/architecture/adr_002_foreground_tracking_service.md`, v`1.0.0`, Status: `Approved`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Clean`)
* `DOC-ARC-ADR003` (`docs/architecture/adr_003_banal_sensor_bus.md`, v`1.0.1`, Status: `Approved`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Clean`)
* `DOC-ARC-ADR004` (`docs/architecture/adr_004_sqlite_managers_vs_room.md`, v`1.0.0`, Status: `Approved`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Clean`)
* `DOC-ARC-ADR005` (`docs/architecture/adr_005_hybrid_preferences_datastore.md`, v`1.0.0`, Status: `Approved`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Clean`)
* `DOC-ARC-ADR006` (`docs/architecture/adr_006_incremental_compose_navigation.md`, v`1.0.1`, Status: `Approved`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Clean`)
* `DOC-ARC-ADR007` (`docs/architecture/adr_007_ble_ant_sensor_abstraction.md`, v`1.0.1`, Status: `Approved`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Clean`)
* `DOC-ARC-DD-BANAL` (`docs/architecture/detailed_design/banal_service.md`, v`1.0.54`, Status: `Reviewed`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Reviewed (delta since 8589c9ef)`)
* `DOC-ARC-DD-FUSION` (`docs/architecture/detailed_design/fusion_ekf.md`, v`1.0.62`, Status: `Reviewed`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Reviewed (delta since 8589c9ef)`)
* `DOC-ARC-DD-BTLE` (`docs/architecture/detailed_design/my_btle_device.md`, v`1.0.56`, Status: `Reviewed`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Reviewed (delta since 8589c9ef)`)
* `DOC-ARC-DD-PERSIST` (`docs/architecture/detailed_design/persistence_managers.md`, v`1.0.22`, Status: `Reviewed`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Reviewed (delta since 8589c9ef)`)
* `DOC-ARC-DD-TRK` (`docs/architecture/detailed_design/tracker_service.md`, v`1.0.31`, Status: `Reviewed`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Reviewed (delta since 8589c9ef)`)
* `DOC-ARC-DD-WKO` (`docs/architecture/detailed_design/workout_repository.md`, v`1.0.26`, Status: `Reviewed`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Reviewed (delta since 8589c9ef)`)
* `DOC-ARC-INT` (`docs/architecture/integration_strategy.md`, v`1.0.1`, Status: `Approved`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Clean`)
* `DOC-ARC-IF` (`docs/architecture/interfaces.md`, v`1.0.5`, Status: `Approved`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Clean`)
* `DOC-ARC-UNITS` (`docs/architecture/sensor_units.md`, v`1.0.4`, Status: `Approved`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Clean`)
* `DOC-STD-CODING` (`docs/coding_standards.md`, v`1.0.5`, Status: `Reviewed`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Reviewed (delta since 8589c9ef)`)
* `DOC-STD-DESIGN` (`docs/design_guidelines.md`, v`1.0.5`, Status: `Approved`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Clean`)
* `DOC-MGT-CM` (`docs/management/cm_plan.md`, v`1.2.7`, Status: `Approved`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Clean`)
* `DOC-MGT-LEAN-AAA-EVAL` (`docs/management/lean_aaa_v2_evaluation.md`, v`1.0.1`, Status: `Approved`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Clean`)
* `DOC-MGT-LEAN-AAA` (`docs/management/lean_aaa_v2_experiment.md`, v`1.0.0`, Status: `Approved`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Clean`)
* `DOC-MGT-QA` (`docs/management/qa_plan.md`, v`1.3.7`, Status: `Approved`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Clean`)
* `DOC-MGT-REL` (`docs/management/release_plan.md`, v`2.2.1`, Status: `Reviewed`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Reviewed (delta since 8589c9ef)`)
* `DOC-MGT-RISK` (`docs/management/risk_register.md`, v`1.3.129`, Status: `Reviewed`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Reviewed (delta since 8589c9ef)`)
* `DOC-MGT-SCHICHT` (`docs/management/schichtbetrieb.md`, v`1.1.0`, Status: `Approved`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Clean`)
* `DOC-MGT-INVENTORY` (`docs/management/tooling_and_doc_inventory.md`, v`1.0.3`, Status: `Approved`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Clean`)
* `DOC-GOV-PROJECT` (`docs/project_governance.md`, v`1.0.1`, Status: `Approved`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Clean`)
* `DOC-GOV-PROTOCOL` (`docs/project_protocol.md`, v`1.0.7`, Status: `Approved`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Clean`)
* `DOC-REQ-INDEX` (`docs/requirements.md`, v`1.0.461`, Status: `Reviewed`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Reviewed (delta since 8589c9ef)`)
* `DOC-REQ-PERIODS` (`docs/requirements/req_aftermath_periods.md`, v`1.0.121`, Status: `Reviewed`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Reviewed (delta since 8589c9ef)`)
* `DOC-REQ-REVIEWS` (`docs/requirements/req_aftermath_reviews.md`, v`1.0.36`, Status: `Approved`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Reviewed (delta since 8589c9ef)`)
* `DOC-REQ-MIG-P1` (`docs/requirements/req_data_migration_export_part1.md`, v`1.0.9`, Status: `Approved`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Reviewed (delta since 8589c9ef)`)
* `DOC-REQ-MIG-P2` (`docs/requirements/req_data_migration_export_part2.md`, v`1.0.114`, Status: `Reviewed`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Reviewed (delta since 8589c9ef)`)
* `DOC-REQ-MAPS` (`docs/requirements/req_maps_navigation.md`, v`1.0.75`, Status: `Reviewed`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Reviewed (delta since 8589c9ef)`)
* `DOC-REQ-PRO-P1` (`docs/requirements/req_process_stability_part1.md`, v`1.0.10`, Status: `Reviewed`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Reviewed (delta since 8589c9ef)`)
* `DOC-REQ-PRO-P2` (`docs/requirements/req_process_stability_part2.md`, v`1.0.128`, Status: `Reviewed`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Reviewed (delta since 8589c9ef)`)
* `DOC-REQ-PRO-P3` (`docs/requirements/req_process_stability_part3.md`, v`1.0.102`, Status: `Reviewed`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Reviewed (delta since 8589c9ef)`)
* `DOC-REQ-SET` (`docs/requirements/req_settings_profiles.md`, v`1.0.144`, Status: `Reviewed`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Reviewed (delta since 8589c9ef)`)
* `DOC-REQ-STP` (`docs/requirements/req_store_presence.md`, v`1.0.2`, Status: `Approved`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Reviewed (delta since 8589c9ef)`)
* `DOC-REQ-TRK-P1` (`docs/requirements/req_tracking_cockpit_part1.md`, v`1.0.36`, Status: `Approved`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Reviewed (delta since 8589c9ef)`)
* `DOC-REQ-TRK-P2` (`docs/requirements/req_tracking_cockpit_part2.md`, v`1.0.167`, Status: `Reviewed`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Reviewed (delta since 8589c9ef)`)
* `DOC-REQ-TRK-P3` (`docs/requirements/req_tracking_cockpit_part3.md`, v`1.0.264`, Status: `Reviewed`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Reviewed (delta since 8589c9ef)`)
* `DOC-REQ-TRK-P4` (`docs/requirements/req_tracking_cockpit_part4.md`, v`1.0.76`, Status: `Reviewed`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Reviewed (delta since 8589c9ef)`)
* `DOC-REQ-UI-P1` (`docs/requirements/req_ui_design_system_part1.md`, v`1.0.5`, Status: `Reviewed`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Reviewed (delta since 8589c9ef)`)
* `DOC-REQ-UI-P2` (`docs/requirements/req_ui_design_system_part2.md`, v`1.0.8`, Status: `Reviewed`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Reviewed (delta since 8589c9ef)`)
* `DOC-REQ-UI-P3` (`docs/requirements/req_ui_design_system_part3.md`, v`1.0.8`, Status: `Reviewed`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Reviewed (delta since 8589c9ef)`)
* `DOC-REQ-UI-P4` (`docs/requirements/req_ui_design_system_part4.md`, v`1.0.12`, Status: `Reviewed`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Reviewed (delta since 8589c9ef)`)
* `DOC-REQ-UI-P5` (`docs/requirements/req_ui_design_system_part5.md`, v`1.0.48`, Status: `Reviewed`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Reviewed (delta since 8589c9ef)`)
* `DOC-REQ-UI-P6` (`docs/requirements/req_ui_design_system_part6.md`, v`1.0.58`, Status: `Reviewed`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Reviewed (delta since 8589c9ef)`)
* `DOC-SYS-STK` (`docs/system/stakeholder_requirements.md`, v`1.0.0`, Status: `Approved`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Clean`)
* `DOC-SYS-INT` (`docs/system/sys_integration_tests.md`, v`3.0.2`, Status: `Approved`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Clean`)
* `DOC-SYS-VER` (`docs/system/sys_verification_protocol.md`, v`1.2.2`, Status: `Approved`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Clean`)
* `DOC-SYS-DEX` (`docs/system/sysreq_data_exchange.md`, v`2.0.21`, Status: `Reviewed`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Reviewed (delta since 8589c9ef)`)
* `DOC-SYS-TRK` (`docs/system/sysreq_live_tracking.md`, v`2.0.78`, Status: `Reviewed`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Reviewed (delta since 8589c9ef)`)
* `DOC-SYS-ARC` (`docs/system/system_architecture.md`, v`1.3.3`, Status: `Approved`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Clean`)
* `DOC-SYS-CTX` (`docs/system/system_context.md`, v`1.3.9`, Status: `Approved`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Clean`)
* `DOC-SYS-TRC` (`docs/system/system_software_traceability.md`, v`2.0.86`, Status: `Reviewed`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Reviewed (delta since 8589c9ef)`)
* `DOC-TST-INDEX` (`docs/tests.md`, v`1.0.460`, Status: `Reviewed`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Reviewed (delta since 8589c9ef)`)
* `DOC-TST-PERIODS` (`docs/tests/tst_aftermath_periods.md`, v`1.0.132`, Status: `Reviewed`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Reviewed (delta since 8589c9ef)`)
* `DOC-TST-REVIEWS` (`docs/tests/tst_aftermath_reviews.md`, v`1.0.38`, Status: `Approved`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Clean`)
* `DOC-TST-MIG` (`docs/tests/tst_data_migration_export.md`, v`1.0.119`, Status: `Reviewed`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Reviewed (delta since 8589c9ef)`)
* `DOC-TST-MAPS` (`docs/tests/tst_maps_navigation.md`, v`1.0.75`, Status: `Reviewed`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Reviewed (delta since 8589c9ef)`)
* `DOC-TST-PRO-P1` (`docs/tests/tst_process_stability_part1.md`, v`1.0.11`, Status: `Reviewed`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Reviewed (delta since 8589c9ef)`)
* `DOC-TST-PRO-P2` (`docs/tests/tst_process_stability_part2.md`, v`1.0.224`, Status: `Reviewed`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Reviewed (delta since 8589c9ef)`)
* `DOC-TST-SET` (`docs/tests/tst_settings_profiles.md`, v`1.0.147`, Status: `Reviewed`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Reviewed (delta since 8589c9ef)`)
* `DOC-TST-STP` (`docs/tests/tst_store_presence.md`, v`1.0.1`, Status: `Approved`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Clean`)
* `DOC-TST-TRK-P1` (`docs/tests/tst_tracking_cockpit_part1.md`, v`1.0.151`, Status: `Reviewed`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Reviewed (delta since 8589c9ef)`)
* `DOC-TST-TRK-P2` (`docs/tests/tst_tracking_cockpit_part2.md`, v`1.0.294`, Status: `Reviewed`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Reviewed (delta since 8589c9ef)`)
* `DOC-TST-TRK-P3` (`docs/tests/tst_tracking_cockpit_part3.md`, v`1.0.91`, Status: `Reviewed`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Reviewed (delta since 8589c9ef)`)
* `DOC-TST-UI-P1` (`docs/tests/tst_ui_design_system_part1.md`, v`1.0.6`, Status: `Reviewed`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Reviewed (delta since 8589c9ef)`)
* `DOC-TST-UI-P2` (`docs/tests/tst_ui_design_system_part2.md`, v`1.0.19`, Status: `Reviewed`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Reviewed (delta since 8589c9ef)`)
* `DOC-TST-UI-P3` (`docs/tests/tst_ui_design_system_part3.md`, v`1.0.80`, Status: `Reviewed`, Baseline: `2026-KW50 @ 8589c9ef`, Working-Tip-State: `Reviewed (delta since 8589c9ef)`)

## 3. Release Scope Changes (`docs/management/release_plan.md`)
```text
docs/management/release_plan.md | 36 ++++++++++++++++++++----------------
 1 file changed, 20 insertions(+), 16 deletions(-)
```

## 4. Random Audit Sample (2 Accepted Tickets & Evidence)
* **ATT-10806** (`a27327dc`): chore(baseline): record manifest for sprint/2026-12-20_03_Nacht (ATT-10806) — Evidence: *No per-ticket bundle yet* | Doc: *Legacy/Tier-C*
* **ATT-10813** (`d05af810`): ATT-10813: Add Data Retention and Deletion section to privacy.md and contract test — Evidence: *No per-ticket bundle yet* | Doc: *Legacy/Tier-C*

## 5. Open Deviations
* **2026-KW51**: `PO session not performed` — Weekly PO decision session did not take place; recorded truthfully with zero synthetic approval.

## 6. Weekly Method Scorecard
### Weekly Method Scorecard — 2026-KW51 (`process_version: aaa-v2`)
Marker: `[method-scorecard:2026-KW51:aaa-v2]` | Window: `2026-12-14` .. `2026-12-20` | Baseline: `2026-KW47` | Git SHA: `d05af810a028fd6ca34cd1a35e770e935b51734e`

| Metric | Baseline (`KW47`) | Current | Delta |
| :--- | ---: | ---: | ---: |
| Prod code lines added (`app/src/main/`) | 18.6% | 19.5% | +0.9 pp |
| Tests lines added | 27.2% | 26.1% | -1.1 pp |
| Per-ticket docs lines added | 13.2% | 6.1% | -7.1 pp |
| Living specs lines added | 15.9% | 14.5% | -1.4 pp |
| Process tooling / other docs | 25.0% | 33.9% | +8.9 pp |
| Commits touching `app/src/main/` | 52.3% | 38.8% | -13.5 pp |
| Gates 1–5 revision rate | 6.16% | 52.5% | +46.34 pp |
| Stage 6 ticket bounce rate | 34.5% | 35.9% | +1.4 pp |
| Stage 6 second-vendor independence (`Tier A`) | n/a | 20.0% | n/a |
| `process-escape` bugs | 5 | 6 | +1.0 |
| Completed tickets / SP | 160 / 313.0 | 133 / 343.0 | -27.0 / +30.0 |
| Mean wall min / ticket | 43.9 min | 75.8 min | +31.9 min |
| Measured human PO minutes | n/a | n/a | n/a |

**Risk-Tier Mix**: `tier-a`: 56 tickets (182.0 SP), `tier-b`: 50 tickets (123.0 SP), `tier-c`: 50 tickets (64.0 SP), `unclassified`: 13 tickets (13.0 SP)
**Population Reconciliation (Tiers vs. Throughput)**: Jira `Final Review (Human)`/`Erledigt` updated in-window = 169 (382.0 SP) vs. Schicht throughput = 133 (343.0 SP) [delta: +36 tickets / +39.0 SP; cohorts: in-window Schicht=106, prior-week updated=17, non-Schicht/undated=46]
**Machine Evidence Bundles (excluded from H1 denominator)**: `docs/engineering/test_evidence/tickets/**`: 44047 lines added (17.1% of raw repo lines).
**PO Acceptance Split**: `clean`: 145 | `with_refinement`: 11 | `with_po_bug_followup` (`accepted_with_bug_escape`, pre-release PO Abnahme): 13 (total accepted: 169 | `po_comment_coverage`: 144/169 (85.2%))
**Escape Reconciliation**: `process-escape`: 6 | `field-escape` (post-release): 0 | `po_review_bug_followups` (pre-release PO Abnahme): 13
**Stage 6 Provenance (`Tier A`)**: `independent_stage6_rate`: 20.0% (11/55) | `fallback`: 44 (with `quota_probe`: 44) | `fallback_reasons`: quota=0, outage=44, other=0 | `circuit_breaker_<=60m`: 9 | `verified_plan_model`: 53/55
⚠️ **Stage 6 Second-Vendor Fallback Deviation (PO Visibility)**: `anthropic_upstream_outage`=44, `unsanctioned_other`=0 (track in `docs/engineering/qa_audits/post_hoc_claude_rereview_queue.md`).
⚠️ **Stage 6 Stale Probe Reuse Detected (`ATT-10105` / S-01)**: 1 probe ID(s) reused across multiple `tier-a` tickets (`ab7f6cd2`).
**Post-Hoc Claude Re-Review Queue (`docs/engineering/qa_audits/post_hoc_claude_rereview_queue.md`)**: 121/121 pending (`P0`: 31 [ATT-9939, ATT-9943, ATT-9940, ATT-9949, ATT-10052, ATT-10148, ATT-10153, ATT-10154, ATT-10147, ATT-10141, ATT-10142, ATT-10111, ATT-10134, ATT-10135, ATT-10323, ATT-10193, ATT-10198, ATT-10199, ATT-10212, ATT-10223, ATT-10225, ATT-10226, ATT-10235, ATT-10232, ATT-10247, ATT-10250, ATT-10234, ATT-10249, ATT-10628, ATT-10684, ATT-10647], `completed`: 0/121 (0.0%), `claude_defect_catch_rate`: n/a (0 completed))
⚠️ **OPEN DEVIATION — Weekly PO Session (2026-KW51)**: `NOT_PERFORMED` (PO session not performed — no synthetic approval).
⚠️ **Open PO Review Deviations (`po_sessions.jsonl`)**: 2026-KW51 (NOT_PERFORMED)
**Flake Register (`flake_register.jsonl`)**: `weekly_events`: 6 (`total`: 45, `open`: 42) | **Repeat Offenders (`>=2`)**: `com.atrainingtracker.trainingtracker.build.MeasuredNfrBenchmarkTest.testNfr003_periodicTickLatency_measuredBelow50Ms` (4x, open, ATT-10340, ATT-10577, ATT-10766, ATT-9813), `com.atrainingtracker.trainingtracker.ui.aftermath.workoutlist.WorkoutSummariesViewModelFilterTest.testWorkoutsCombine_runsFilterAndSortOnDefaultDispatcherNotMain` (2x, open, ATT-10326, ATT-10558), `com.atrainingtracker.trainingtracker.repositories.WorkoutCropExtremaRecomputerTest.testCropWorkoutTailTrim_recomputesAllExtremaCaloriesLapsRrAndSkipsExport_tstWko041_3` (2x, fixed, ATT-9939), `com.atrainingtracker.trainingtracker.ui.map.ElevationSmoothingMathTest.testHighDensityBenchmark_10000Points` (2x, open, ATT-10078, ATT-10088)
**Legacy `[Verified]` TST Ratchet (`verified_tst_ratchet_baseline.json`)**: 1021/1093 remaining (-72 / 6.6% burned down; 21 doc-lint-only) | Top domains: `UI`: 398, `PRO`: 91, `TRK`: 65, `SET`: 59, `CON`: 43
**Weekly Test Suite (`weekly_2026_KW51`)**: `PASS (reconciled)` (12,146/12,146 passed; 1 first-run failure(s) reconciled) | Drift: `440` main / `284` test

## 7. PO Decision Record Command
```bash
python3 tools/po_weekly_session.py record-session --week 2026-KW51 --baseline-sha d05af810 --minutes <MINUTES> --tag --post-jira --stamp-all --notes "<Decisions>"
```
