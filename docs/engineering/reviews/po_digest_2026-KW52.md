# Weekly PO Decision Session Digest — 2026-KW52

* **Window**: `2026-12-21` .. `2026-12-27`
* **Last Approved Baseline**: `d05af810a028fd6ca34cd1a35e770e935b51734e`
* **Candidate Baseline**: `develop @ 5c891d1c`
* **Target PO Session Duration**: 30–60 minutes (`ATT-9545`)

## 1. New / Changed Requirements (`REQ-*` & `SYSREQ-*`)
* `REQ-BLD-004: GitHub Releases `opensource` APK CI Attachment & `playImplementation` Proprietary Dependency Scoping (`ATT-10819`) [Verified]`
* `REQ-CON-050: Live Polar-IMU & Optical-PPI Toggle Handoff & Shared-Session HR/Raw Telemetry Continuity (`ATT-8714`, refined `ATT-10903`) [Verified]`
* `REQ-CON-083: ANT+ & BLE (`0x2A66`) Power Meter Zero-Offset Calibration, Crank Length Control & Service Bridge (`ATT-6077`, `ATT-10992`) [Verified]`
* `REQ-CON-084: BLE Cycling Power (`0x2A63`) 1%-Resolution Quirk Handling, Per-Device Scaling Selector & Diagnostics (`ATT-10989`) [Verified]`
* `REQ-CON-085: BLE GATT `0x2A19` Read-Status Gating, Bluetooth SIG `0..100` Validation, Persistence/NULL Healing & Battery UI Parity (`ATT-10991`) [Verified]`
* `REQ-EXP-059: Single Finalized Polar Raw Header with Negotiated Hz and Unambiguous Dual-Sidecar Sport Metadata (`ATT-10625`, `ATT-10753`) [Verified]`
* `REQ-EXP-060: Typed Export Status Details, Functional Failed-Export Retry, Google Drive & API 28–32 Notification Resilience, and Off-Main-Thread Bounded Export Status Repository (`ATT-10258`) [Verified]`
* `REQ-FIL-092: Post-Pause Altitude Ring-Buffer Reset, Warm-Up Slope Gating & Barometric/Stationary Glitch Rejection (`ATT-10650`, `ATT-10836`, `ATT-10888`) [Verified]`
* `REQ-FIL-095: Post-Workout ERTS External Hardware Distance Conservation, Cold-Start Doppler Gating & Authoritative `workout_pauses` Synchronization (`ATT-10624`, `ATT-10886`) [Verified]`
* `REQ-FIL-096: Post-Workout ERTS Widened `ElevationCache` & `KnownLocations` Reference Anchoring, Trouser-Pocket Wave Rejection & Exact Same-Location Auto-Pause Continuity (`ATT-10751`) [Verified]`
* `REQ-FIL-097: Live ATT Fused Asymmetric Wind-Gust & Trouser-Pocket Barometric Spike Rejection, Auto-Pause & CHRE Clock-Skew Guard, and Standstill `baroBias` Hardening (`ATT-10750`) [Verified]`
* `REQ-FIL-098: Live ATT Fused `RUN_WAIST_HIP` / `RUN_BICEP_ARM` Barometric Profile Regularization & Noise-Aware Calibrated Reference Taper (`ATT-10835`) [Verified]`
* `REQ-FIL-099: ATT Fused Bounded Open-Sky & $C^0$ Part-6B Longitudinal Innovation Reservoir Catch-Up (`ATT-10862`) [Verified]`
* `REQ-FIL-100: Indoor/Cellar Cold-Start Fallback Speed-Spike Suppression & Strictly Monotonic `DISTANCE_m` Takeover (`ATT-10861`) [Verified]`
* `REQ-FIL-101: Unified Monotonic Clock-Domain Kinematic Distance Integration & Zero Pause-Boundary Creep (`ATT-10887`) [Verified]`
* `REQ-FIL-102: Short-Window Hysteresis Rolling-Terrain Ascent/Descent & Asymmetric `[-8000, +3000] m/h` VAM Bounds (`ATT-10888`) [Verified]`
* `REQ-GEO-004: Route Matching Performance & Correctness, Pure Layer Decoupling, Physiology Monolith/Detekt Burn-Down & Test/Kover Governance (`ATT-10231`) [Verified]`
* `REQ-GEO-005: Climb Math Hardening, GeoMath Consolidation, Segment Repository Encapsulation & Test/Static-Analysis Governance (`ATT-10251`) [Verified]`
* `REQ-HRV-041: Decoupled Morning Wellness Save, Explicit Edit Tracking & In-Place HRV Record Merge / History Editing (`ATT-7034`, `ATT-9833`, refined in `ATT-10003`, `ATT-10005`, `ATT-10902`) [Verified]`
* `REQ-HRV-051: Polar Verity Sense Optical PPI Streaming & Workout DFA alpha 1 Isolation (`ATT-9176`, refined `ATT-10903`) [Verified]`
* `REQ-HRV-055: Morning Check Sleep Duration Input via Bedtime & Wake-up Time with Smart Defaults & SQLite v4 Persistence (`ATT-9971`, refined in `ATT-10003`, `ATT-10902`) [Verified]`
* `REQ-HRV-060: Morning HRV Coroutine Cancellation Hygiene, Lossless Wellness Merge, Bounded Incremental Beat Processing, Non-Fabricating History Edit & Wellness `Injured` Tag Chart Parity (`ATT-10264`) [Verified]`
* `REQ-MAP-088: Off-Main Route/Segment Matching & 1-Hz Sorting, Reactive Background Routes & Strava State, TurnPromptBanner Re-Arming, Blank-Screen BackHandler Elimination & GPX/Sync Coroutine Hardening [Verified]`
* `REQ-MAP-089: Single Repository-Level Offline Download Reload Observer, Offline Module Decomposition, Static Analysis Hygiene & Direct Offline UI Behavioral Coverage [Verified]`
* `REQ-MIG-066: Atomic, Clobber-Free Full Restore, Non-Destructive Rollback, Durable `RestoreJournalManager`, Fail-Closed Schema Registry & ZIP Ratio/Duplicate Hardening (`ATT-10199`, `ATT-10990`) [Verified]`
* `REQ-MIG-069: App-Owned Database Allowlist in `.attbackup` Creation & Backward-Compatible Third-Party SDK Database Discard on Restore (`ATT-10678`) [Verified]`
* `REQ-MIG-070: Truly Incremental, Newest-First & Foreground-Triggered Cloud Auto-Import (Live Sync) (`ATT-10859`) [Verified]`
* `REQ-MIG-071: Guided Strava Bulk Export Request Sheet & Browser-Only Account Settings Launcher (`ATT-10637`, `ATT-10904`) [Verified]`
* `REQ-MIG-072: Separated Multi-GB `.attbackup` Extraction Ceilings, Dynamic Storage Headroom Bounding & Tight Workout `.zip` Retention (`ATT-10677`) [Verified]`
* `REQ-MIG-073: Zero-Basing Non-Zero Initial Distance Offsets on TCX/GPX/FIT Import & Idempotent Local DB Backfill (`ATT-10735`) [Verified]`
* *(+70 more — inspect `git diff d05af810a028fd6ca34cd1a35e770e935b51734e..develop -- docs/requirements/ docs/system/`)*

## 2. Governed Work-Product Working-Tip Deltas (`DOC-*`)
* `DOC-GOV-RULES` (`.agents/rules/aspice_governance.md`, v`1.0.60`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-ARC-MAIN` (`docs/architecture.md`, v`1.0.135`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-ARC-ADR001` (`docs/architecture/adr_001_java_core_services_migration.md`, v`1.2.0`, Status: `Approved`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Clean`)
* `DOC-ARC-ADR002` (`docs/architecture/adr_002_foreground_tracking_service.md`, v`1.0.0`, Status: `Approved`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Clean`)
* `DOC-ARC-ADR003` (`docs/architecture/adr_003_banal_sensor_bus.md`, v`1.0.1`, Status: `Approved`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Clean`)
* `DOC-ARC-ADR004` (`docs/architecture/adr_004_sqlite_managers_vs_room.md`, v`1.0.0`, Status: `Approved`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Clean`)
* `DOC-ARC-ADR005` (`docs/architecture/adr_005_hybrid_preferences_datastore.md`, v`1.0.0`, Status: `Approved`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Clean`)
* `DOC-ARC-ADR006` (`docs/architecture/adr_006_incremental_compose_navigation.md`, v`1.0.1`, Status: `Approved`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Clean`)
* `DOC-ARC-ADR007` (`docs/architecture/adr_007_ble_ant_sensor_abstraction.md`, v`1.0.1`, Status: `Approved`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Clean`)
* `DOC-ARC-DD-BANAL` (`docs/architecture/detailed_design/banal_service.md`, v`1.0.61`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-ARC-DD-FUSION` (`docs/architecture/detailed_design/fusion_ekf.md`, v`1.0.75`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-ARC-DD-BTLE` (`docs/architecture/detailed_design/my_btle_device.md`, v`1.0.67`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-ARC-DD-PERSIST` (`docs/architecture/detailed_design/persistence_managers.md`, v`1.0.30`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-ARC-DD-TRK` (`docs/architecture/detailed_design/tracker_service.md`, v`1.0.32`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-ARC-DD-WKO` (`docs/architecture/detailed_design/workout_repository.md`, v`1.0.29`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-ARC-INT` (`docs/architecture/integration_strategy.md`, v`1.0.1`, Status: `Approved`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Clean`)
* `DOC-ARC-IF` (`docs/architecture/interfaces.md`, v`1.0.6`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-ARC-UNITS` (`docs/architecture/sensor_units.md`, v`1.0.5`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-STD-CODING` (`docs/coding_standards.md`, v`1.0.6`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Clean`)
* `DOC-STD-DESIGN` (`docs/design_guidelines.md`, v`1.0.7`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-MGT-CM` (`docs/management/cm_plan.md`, v`1.2.7`, Status: `Approved`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Clean`)
* `DOC-MGT-LEAN-AAA-EVAL` (`docs/management/lean_aaa_v2_evaluation.md`, v`1.0.1`, Status: `Approved`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Clean`)
* `DOC-MGT-LEAN-AAA` (`docs/management/lean_aaa_v2_experiment.md`, v`1.0.0`, Status: `Approved`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Clean`)
* `DOC-MGT-QA` (`docs/management/qa_plan.md`, v`1.3.7`, Status: `Approved`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Clean`)
* `DOC-MGT-REL` (`docs/management/release_plan.md`, v`2.2.3`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-MGT-RISK` (`docs/management/risk_register.md`, v`1.4.1`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-MGT-SCHICHT` (`docs/management/schichtbetrieb.md`, v`1.2.0`, Status: `Approved`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-MGT-INVENTORY` (`docs/management/tooling_and_doc_inventory.md`, v`1.0.4`, Status: `Approved`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-GOV-PROJECT` (`docs/project_governance.md`, v`1.0.1`, Status: `Approved`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Clean`)
* `DOC-GOV-PROTOCOL` (`docs/project_protocol.md`, v`1.0.7`, Status: `Approved`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Clean`)
* `DOC-REQ-INDEX` (`docs/requirements.md`, v`1.0.538`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-REQ-PERIODS` (`docs/requirements/req_aftermath_periods.md`, v`1.0.146`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-REQ-REVIEWS` (`docs/requirements/req_aftermath_reviews.md`, v`1.0.46`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-REQ-MIG-P1` (`docs/requirements/req_data_migration_export_part1.md`, v`1.0.10`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-REQ-MIG-P2` (`docs/requirements/req_data_migration_export_part2.md`, v`1.0.131`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-REQ-MAPS` (`docs/requirements/req_maps_navigation.md`, v`1.0.85`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-REQ-PRO-P1` (`docs/requirements/req_process_stability_part1.md`, v`1.0.11`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-REQ-PRO-P2` (`docs/requirements/req_process_stability_part2.md`, v`1.0.131`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-REQ-PRO-P3` (`docs/requirements/req_process_stability_part3.md`, v`1.0.148`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-REQ-SET` (`docs/requirements/req_settings_profiles.md`, v`1.0.163`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-REQ-STP` (`docs/requirements/req_store_presence.md`, v`1.0.2`, Status: `Approved`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Clean`)
* `DOC-REQ-TRK-P1` (`docs/requirements/req_tracking_cockpit_part1.md`, v`1.0.41`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-REQ-TRK-P2` (`docs/requirements/req_tracking_cockpit_part2.md`, v`1.0.181`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-REQ-TRK-P3` (`docs/requirements/req_tracking_cockpit_part3.md`, v`1.0.274`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-REQ-TRK-P4` (`docs/requirements/req_tracking_cockpit_part4.md`, v`1.0.121`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-REQ-UI-P1` (`docs/requirements/req_ui_design_system_part1.md`, v`1.0.7`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-REQ-UI-P2` (`docs/requirements/req_ui_design_system_part2.md`, v`1.0.10`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-REQ-UI-P3` (`docs/requirements/req_ui_design_system_part3.md`, v`1.0.8`, Status: `Approved`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Clean`)
* `DOC-REQ-UI-P4` (`docs/requirements/req_ui_design_system_part4.md`, v`1.0.16`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-REQ-UI-P5` (`docs/requirements/req_ui_design_system_part5.md`, v`1.0.50`, Status: `Approved`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-REQ-UI-P6` (`docs/requirements/req_ui_design_system_part6.md`, v`1.0.96`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-SYS-STK` (`docs/system/stakeholder_requirements.md`, v`1.0.0`, Status: `Approved`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Clean`)
* `DOC-SYS-INT` (`docs/system/sys_integration_tests.md`, v`3.0.2`, Status: `Approved`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Clean`)
* `DOC-SYS-VER` (`docs/system/sys_verification_protocol.md`, v`1.2.2`, Status: `Approved`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Clean`)
* `DOC-SYS-DEX` (`docs/system/sysreq_data_exchange.md`, v`2.0.29`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-SYS-TRK` (`docs/system/sysreq_live_tracking.md`, v`2.0.99`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-SYS-ARC` (`docs/system/system_architecture.md`, v`1.3.3`, Status: `Approved`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Clean`)
* `DOC-SYS-CTX` (`docs/system/system_context.md`, v`1.3.11`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-SYS-TRC` (`docs/system/system_software_traceability.md`, v`2.0.115`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-TST-INDEX` (`docs/tests.md`, v`1.0.538`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-TST-PERIODS` (`docs/tests/tst_aftermath_periods.md`, v`1.0.156`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-TST-REVIEWS` (`docs/tests/tst_aftermath_reviews.md`, v`1.0.49`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-TST-MIG` (`docs/tests/tst_data_migration_export.md`, v`1.0.139`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-TST-MAPS` (`docs/tests/tst_maps_navigation.md`, v`1.0.85`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-TST-PRO-P1` (`docs/tests/tst_process_stability_part1.md`, v`1.0.12`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-TST-PRO-P2` (`docs/tests/tst_process_stability_part2.md`, v`1.0.273`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-TST-SET` (`docs/tests/tst_settings_profiles.md`, v`1.0.166`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-TST-STP` (`docs/tests/tst_store_presence.md`, v`1.0.1`, Status: `Approved`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Clean`)
* `DOC-TST-TRK-P1` (`docs/tests/tst_tracking_cockpit_part1.md`, v`1.0.155`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-TST-TRK-P2` (`docs/tests/tst_tracking_cockpit_part2.md`, v`1.0.314`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-TST-TRK-P3` (`docs/tests/tst_tracking_cockpit_part3.md`, v`1.0.143`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-TST-UI-P1` (`docs/tests/tst_ui_design_system_part1.md`, v`1.0.10`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-TST-UI-P2` (`docs/tests/tst_ui_design_system_part2.md`, v`1.0.22`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)
* `DOC-TST-UI-P3` (`docs/tests/tst_ui_design_system_part3.md`, v`1.0.121`, Status: `Reviewed`, Baseline: `2026-KW51 @ d05af810`, Working-Tip-State: `Reviewed (delta since d05af810)`)

## 3. Release Scope Changes (`docs/management/release_plan.md`)
```text
docs/management/release_plan.md | 40 +++++++++++++++++++++-------------------
 1 file changed, 21 insertions(+), 19 deletions(-)
```

## 4. Random Audit Sample (2 Accepted Tickets & Evidence)
* **ATT-10796** (`e87a7fee`): ATT-10796: Refresh V5.0.0 release dossier with live APK SYS.4, KW51 unit-test summary, and SPL.2 approval preview — Evidence: `docs/engineering/test_evidence/tickets/ATT-10796` | Doc: `docs/engineering/tickets/ATT-10796.md`
* **ATT-10274** (`2aa361e0`): ATT-10274: Harden ui/clusters marker caching, off-Main metadata, loading/split concurrency & reactive state — Evidence: `docs/engineering/test_evidence/tickets/ATT-10274` | Doc: *Legacy/Tier-C*

## 5. Open Deviations
* **2026-KW52**: `PO session not performed` — Weekly PO decision session did not take place; recorded truthfully with zero synthetic approval.

## 6. Weekly Method Scorecard
### Weekly Method Scorecard — 2026-KW52 (`process_version: aaa-v2`)
Marker: `[method-scorecard:2026-KW52:aaa-v2]` | Window: `2026-12-21` .. `2026-12-27` | Baseline: `2026-KW47` | Git SHA: `5c891d1cbb0144daaffc0e1e7c6f6a0bc153d261`

| Metric | Baseline (`KW47`) | Current | Delta |
| :--- | ---: | ---: | ---: |
| Prod code lines added (`app/src/main/`) | 18.6% | 31.2% | +12.6 pp |
| Tests lines added | 27.2% | 28.1% | +0.9 pp |
| Per-ticket docs lines added | 13.2% | 5.0% | -8.2 pp |
| Living specs lines added | 15.9% | 2.8% | -13.1 pp |
| Process tooling / other docs | 25.0% | 32.9% | +7.9 pp |
| Commits touching `app/src/main/` | 52.3% | 39.5% | -12.8 pp |
| Gate 3 (`Tier A` Impl-Plan; Gates 1/2/4/5 retired) revision rate | 6.16% | 56.82% | +50.66 pp |
| Stage 6 ticket bounce rate | 34.5% | 29.8% | -4.7 pp |
| Stage 6 second-vendor independence (`Tier A`) | n/a | n/a | n/a |
| `process-escape` bugs | 5 | n/a | n/a |
| Completed tickets / SP | 160 / 313.0 | 91 / 217.0 | -69.0 / -96.0 |
| Mean wall min / ticket | 43.9 min | 69.9 min | +26.0 min |
| Weekly PO Decision Session minutes (`po_sessions.jsonl`) | n/a | n/a | n/a |

**Risk-Tier Mix**: `tier-a`: 0 tickets (0.0 SP), `tier-b`: 0 tickets (0.0 SP), `tier-c`: 0 tickets (0.0 SP), `unclassified`: 0 tickets (0.0 SP)
**Population Reconciliation (Tiers vs. Throughput)**: Jira `Final Review (Human)`/`Erledigt` updated in-window = 0 (0.0 SP) vs. Schicht throughput = 91 (217.0 SP) [delta: -91 tickets / -217.0 SP]
**Gate Denominator Note**: Under Lean AAA v2 (`Rule 3.2`), Gates 1/2/4/5 prose subtasks are retired (replaced by `auto_gate.py`); current revision rate reflects `Tier A` Gate 3 (`Impl-Plan`) only (25/44), not directly comparable to the 5-gate `KW47` baseline.
**Machine Evidence Bundles (excluded from H1 denominator)**: `docs/engineering/test_evidence/tickets/**`: 49348 lines added (16.7% of raw repo lines).
**PO Effort & Continuous Review Cadence Note**: `Weekly PO Decision Session minutes` (`po_sessions.jsonl`: n/a) measures only the weekly baseline decision session; it excludes continuous individual per-ticket PO reviews conducted across the week (n/a (Jira query skipped)).
**Post-Hoc Claude Re-Review Queue (`docs/engineering/qa_audits/post_hoc_claude_rereview_queue.md`)**: 152/152 pending (`P0`: 46 [ATT-9939, ATT-9943, ATT-9940, ATT-9949, ATT-10052, ATT-10148, ATT-10153, ATT-10154, ATT-10147, ATT-10141, ATT-10142, ATT-10111, ATT-10134, ATT-10135, ATT-10323, ATT-10167, ATT-10193, ATT-10198, ATT-10199, ATT-10212, ATT-10478, ATT-10483, ATT-10551, ATT-10218, ATT-10223, ATT-10225, ATT-10226, ATT-10235, ATT-10232, ATT-10247, ATT-10250, ATT-10234, ATT-10249, ATT-10606, ATT-10628, ATT-10684, ATT-10647, ATT-10705, ATT-10252, ATT-10254, ATT-10258, ATT-10259, ATT-10260, ATT-10268, ATT-10269, ATT-10270], `completed`: 0/152 (0.0%), `claude_defect_catch_rate`: n/a (0 completed))
⚠️ **OPEN DEVIATION — Weekly PO Session (2026-KW52)**: `NOT_PERFORMED` (PO session not performed — no synthetic approval).
⚠️ **Open PO Review Deviations (`po_sessions.jsonl`)**: 2026-KW52 (NOT_PERFORMED)
**Flake Register (`flake_register.jsonl`)**: `weekly_events`: 18 (`total`: 64, `open`: 61) | **Repeat Offenders (`>=2`)**: `com.atrainingtracker.trainingtracker.ui.aftermath.workoutlist.WorkoutListScrollBehaviorUiTest.prependAtTop_underDateSort_keepsFirstVisibleItemIndexZeroAcrossTabs` (6x, open, ATT-10259, ATT-10274, ATT-10896, ATT-10906, ATT-10915, ATT-10998), `tools/test_verify_requirement_governance.py::TestRequirementGovernance.test_scenario_11_verify_governance_full_integration` (4x, open, ATT-10054, ATT-10231, ATT-10251), `tools/test_verify_requirement_governance.py::TestRequirementGovernance.test_scenario_3_net_new_requirement_invariance` (4x, open, ATT-10054, ATT-10231, ATT-10251), `tools/test_verify_requirement_governance.py::TestRequirementGovernance.test_scenario_4_diff_hunk_detection_modified_vs_added` (4x, open, ATT-10054, ATT-10231, ATT-10251), `com.atrainingtracker.trainingtracker.build.MeasuredNfrBenchmarkTest.testNfr003_periodicTickLatency_measuredBelow50Ms` (4x, open, ATT-10340, ATT-10577, ATT-10766, ATT-9813)
**Legacy `[Verified]` TST Ratchet (`verified_tst_ratchet_baseline.json`)**: 849/1093 remaining (-244 / 22.3% burned down; 21 doc-lint-only) | Top domains: `UI`: 289, `PRO`: 87, `TRK`: 61, `SET`: 45, `FIL`: 41
**Weekly Test Suite (`weekly_2026_KW52`)**: `PASS (reconciled)` (12,923/12,923 passed [11,684 Android + 1,239 Python]; 1 first-run failure(s) reconciled) | Drift: `712` main / `558` test
**KPI Population & Snapshot (`population_query`)**: Snapshot `2026-12-28T20:19:20.701237+00:00` | Window `[2026-12-21, 2026-12-27]` (`updated < 2026-12-28`) | `independent_stage6_rate` (`Tier A`): `project = ATT AND issuetype not in subTaskIssueTypes() AND status in ('Final Review (Human)', 'Erledigt') AND updated >= '2026-12-21' AND updated < '2026-12-28'` (`updated_in_iso_week_point_in_time_snapshot`)
⚠️ **Advisory Efficiency Warning (Non-Blocking): Weekly `CommitProd%` is 39.5% (< 65.0% target; 92/233 commits touched `app/src/main/`).**
⚠️ **Advisory Efficiency Warning (Non-Blocking): Tier-A Gate 3 first-pass revision rate is 56.82% (>= 35.0% target; 25/44 revisions).**

## 7. PO Decision Record Command
```bash
python3 tools/po_weekly_session.py record-session --week 2026-KW52 --baseline-sha 5c891d1c --minutes <MINUTES> --tag --post-jira --stamp-all --notes "<Decisions>"
```
