# Weekly PO Decision Session Digest — 2026-KW49

* **Window**: `2026-11-30` .. `2026-12-06`
* **Last Approved Baseline**: `15917fac1f1c4d7c7047aa647eda511ae91c1107`
* **Candidate Baseline**: `develop @ 01b17236`
* **Target PO Session Duration**: 30–60 minutes (`ATT-9545`)

## 1. New / Changed Requirements (`REQ-*` & `SYSREQ-*`)
* `REQ-CON-029: Built-in Cycling Radar Traffic Simulator & Scenario Engine (Retired in ATT-8672) [Verified]`
* `REQ-CON-042: Radar Application State Preservation During Hardware Packet Ingestion [Verified]`
* `REQ-CON-048: Offline & Unified EditDeviceDialog Radar Tail Light Configuration, Cold-Start Hydration & StVZO/Radar-Only Handling [Verified]`
* `REQ-CON-049: Hardware-Grounded Polar Detection & Canonical ID via BLE Service UUIDs (PMD/PFTP) and DIS (0x2A24/0x2A25) [Verified]`
* `REQ-CON-050: Live Polar-IMU Toggle Handoff, Shared-Session Recovery & Continuous HR/Raw-Telemetry Delivery [Verified]`
* `REQ-CON-051: Non-Blocking BLE Search-Queue Timeout Handoff & Decoupled Mid-Session Background Reconnect [Verified]`
* `REQ-CON-052: Lost/MIA-Only Extended Exponential Sensor Reconnect / Re-Search Backoff & `15s/30s/1m/2m` Search Settings [Verified]`
* `REQ-CON-053: PolarOnlineStreamingBridge Atomic Stream Start Guards, PMD ERROR_ALREADY_IN_STATE Recovery & Blocked-Stream Warning (`ATT-9161`) [Verified]`
* `REQ-CON-054: BLE HRM Silent-Connection Watchdog, Alias-Complete Unpair Teardown & Connected-GATT Rediscovery (`ATT-9155`) [Verified]`
* `REQ-CON-055: Radar Quick-Switch Required Action Callbacks & StVZO-Safe Deferred BLE GATT Registration (`ATT-8123`) [Verified]`
* `REQ-CON-056: Radar Subsystem & State-Cache Consolidation, 3-StateFlow Repository Split & AB-BA Deadlock Elimination (`ATT-8132`) [Verified]`
* `REQ-CON-057: Capability-Gated Polar Live-IMU HRM Source Selection & Removal of `BIKE_POWER` from Slope/VAM/Ascent/Descent (`ATT-8991`) [Verified]`
* `REQ-CON-058: Pre-Dereference Null Guard and Standstill `null` Pace in `ANTBikeSpeedDevice` and `ANTBikeSpeedAndCadenceDevice` (`ATT-9605`) [Verified]`
* `REQ-CON-059: Immediate & Debounce-Consistent Manual-to-Automatic Radar Tail Light Activation (`ATT-8673`) [Verified]`
* `REQ-CON-060: BLE GATT/DIS String NUL-Byte Sanitization & Persisted Device Metadata Hygiene (`ATT-8996`) [Verified]`
* `REQ-CON-061: User-Facing Bluetooth Bonding Hint & Pair Action on V2-Capable Radar V1 Fallback [Verified]`
* `REQ-CON-062: Universal `MyBTLEDevice` DIS (`0x2A29`/`0x2A24`/`0x2A25`) Reconnect Backfill & Deduplication (`ATT-8723`) [Verified]`
* `REQ-CON-063: FIT SDK-Backed `Manufacturer` Lookup with Sparse Map Overrides & Index-Shift Elimination (`ATT-8722`) [Verified]`
* `REQ-CON-064: Polar Live-IMU Opt-In & Android 13+ Gating for `SensorSourceDialog` and `DevicesDatabaseManager` (`ATT-8446`) [Verified]`
* `REQ-CON-065: Bind-Race-Safe Cycling Resolution, Resume/Mid-Ride Radar Light Self-Healing & BLE/ANT+ Radar Sport Readiness [Verified]`
* `REQ-CON-066: Polar Shared Session Battery Cache Hydration, Disconnect Cleanup & Unified Alias Matching (`ATT-10014`) [Verified]`
* `REQ-CON-067: Polar Live IMU Periodic 5-Minute GATT `0x2A19` Battery Polling (`ATT-10015`) [Verified]`
* `REQ-CON-068: Per-Device Discovery GATT Release & Resilient Auto-Pair Handoff for BLE Sensors (`ATT-9928`) [Verified]`
* `REQ-CON-069: Polar BLE Advertisement Pre-Scan & User-Configured Search Timeout Fidelity (`ATT-10056`) [Verified]`
* `REQ-DAT-033: High-Performance Batch Workout Mapping, Non-Blocking Cluster Equipment Resolution & Consolidated Samples DB Telemetry Loading [Verified]`
* `REQ-DAT-034: Database Performance Optimization, Missing Index Migrations, Routes N+1 Query Elimination & Synchronized Transactional Clustering Engine [Verified]`
* `REQ-DAT-035: Nullable Altitude Telemetry, Sea-Level Fidelity (0.0 m), Crop Stream Gap Resilience & Extrema Reconciliation Integrity [Verified]`
* `REQ-DAT-036: SQLite Schema Evolution, `onCreate`/`onUpgrade` Parity & Automated Migration Verification [Verified]`
* `REQ-DAT-037: Resilient Google Drive Background Upload Retry, Post-Restore Re-Auth Parity & Stuck Export Recovery [Verified]`
* `REQ-DAT-038: Workout Photo Storage, Symmetrical SQLite Schema v27, and EXIF/Trackpoint Interpolation [Verified]`
* *(+403 more — inspect `git diff 15917fac1f1c4d7c7047aa647eda511ae91c1107..develop -- docs/requirements/ docs/system/`)*

## 2. Governed Work-Product Working-Tip Deltas (`DOC-*`)
* `DOC-GOV-RULES` (`.agents/rules/aspice_governance.md`, v`1.0.41`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-ARC-MAIN` (`docs/architecture.md`, v`1.0.97`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-ARC-ADR003` (`docs/architecture/adr_003_banal_sensor_bus.md`, v`1.0.1`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-ARC-ADR006` (`docs/architecture/adr_006_incremental_compose_navigation.md`, v`1.0.1`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-ARC-ADR007` (`docs/architecture/adr_007_ble_ant_sensor_abstraction.md`, v`1.0.1`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-ARC-DD-BANAL` (`docs/architecture/detailed_design/banal_service.md`, v`1.0.25`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-ARC-DD-FUSION` (`docs/architecture/detailed_design/fusion_ekf.md`, v`1.0.21`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-ARC-DD-BTLE` (`docs/architecture/detailed_design/my_btle_device.md`, v`1.0.24`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-ARC-DD-PERSIST` (`docs/architecture/detailed_design/persistence_managers.md`, v`1.0.11`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-ARC-DD-TRK` (`docs/architecture/detailed_design/tracker_service.md`, v`1.0.27`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-ARC-DD-WKO` (`docs/architecture/detailed_design/workout_repository.md`, v`1.0.19`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-ARC-IF` (`docs/architecture/interfaces.md`, v`1.0.5`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-ARC-UNITS` (`docs/architecture/sensor_units.md`, v`1.0.4`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-STD-CODING` (`docs/coding_standards.md`, v`1.0.3`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-STD-DESIGN` (`docs/design_guidelines.md`, v`1.0.5`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-MGT-CM` (`docs/management/cm_plan.md`, v`1.2.5`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-MGT-LEAN-AAA-EVAL` (`docs/management/lean_aaa_v2_evaluation.md`, v`1.0.0`, Status: `Approved`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-MGT-QA` (`docs/management/qa_plan.md`, v`1.3.5`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-MGT-REL` (`docs/management/release_plan.md`, v`2.0.0`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-MGT-RISK` (`docs/management/risk_register.md`, v`1.3.44`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-MGT-INVENTORY` (`docs/management/tooling_and_doc_inventory.md`, v`1.0.3`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-GOV-PROTOCOL` (`docs/project_protocol.md`, v`1.0.4`, Status: `Approved`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-REQ-INDEX` (`docs/requirements.md`, v`1.0.331`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-REQ-PERIODS` (`docs/requirements/req_aftermath_periods.md`, v`1.0.95`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-REQ-REVIEWS` (`docs/requirements/req_aftermath_reviews.md`, v`1.0.31`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-REQ-MIG-P1` (`docs/requirements/req_data_migration_export_part1.md`, v`1.0.5`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-REQ-MIG-P2` (`docs/requirements/req_data_migration_export_part2.md`, v`1.0.86`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-REQ-MAPS` (`docs/requirements/req_maps_navigation.md`, v`1.0.56`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-REQ-PRO-P1` (`docs/requirements/req_process_stability_part1.md`, v`1.0.7`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-REQ-PRO-P2` (`docs/requirements/req_process_stability_part2.md`, v`1.0.119`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-REQ-PRO-P3` (`docs/requirements/req_process_stability_part3.md`, v`1.0.20`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-REQ-SET` (`docs/requirements/req_settings_profiles.md`, v`1.0.96`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-REQ-STP` (`docs/requirements/req_store_presence.md`, v`1.0.1`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-REQ-TRK-P1` (`docs/requirements/req_tracking_cockpit_part1.md`, v`1.0.33`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-REQ-TRK-P2` (`docs/requirements/req_tracking_cockpit_part2.md`, v`1.0.119`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-REQ-TRK-P3` (`docs/requirements/req_tracking_cockpit_part3.md`, v`1.0.185`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-REQ-UI-P1` (`docs/requirements/req_ui_design_system_part1.md`, v`1.0.3`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-REQ-UI-P2` (`docs/requirements/req_ui_design_system_part2.md`, v`1.0.7`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-REQ-UI-P3` (`docs/requirements/req_ui_design_system_part3.md`, v`1.0.6`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-REQ-UI-P4` (`docs/requirements/req_ui_design_system_part4.md`, v`1.0.8`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-REQ-UI-P5` (`docs/requirements/req_ui_design_system_part5.md`, v`1.0.40`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-REQ-UI-P6` (`docs/requirements/req_ui_design_system_part6.md`, v`1.0.51`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-SYS-STK` (`docs/system/stakeholder_requirements.md`, v`1.0.0`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-SYS-INT` (`docs/system/sys_integration_tests.md`, v`3.0.0`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-SYS-DEX` (`docs/system/sysreq_data_exchange.md`, v`2.0.0`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-SYS-TRK` (`docs/system/sysreq_live_tracking.md`, v`2.0.0`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-SYS-ARC` (`docs/system/system_architecture.md`, v`1.3.0`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-SYS-CTX` (`docs/system/system_context.md`, v`1.3.7`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-SYS-TRC` (`docs/system/system_software_traceability.md`, v`2.0.0`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-TST-INDEX` (`docs/tests.md`, v`1.0.333`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-TST-PERIODS` (`docs/tests/tst_aftermath_periods.md`, v`1.0.105`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-TST-REVIEWS` (`docs/tests/tst_aftermath_reviews.md`, v`1.0.33`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-TST-MIG` (`docs/tests/tst_data_migration_export.md`, v`1.0.85`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-TST-MAPS` (`docs/tests/tst_maps_navigation.md`, v`1.0.57`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-TST-PRO-P1` (`docs/tests/tst_process_stability_part1.md`, v`1.0.9`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-TST-PRO-P2` (`docs/tests/tst_process_stability_part2.md`, v`1.0.136`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-TST-SET` (`docs/tests/tst_settings_profiles.md`, v`1.0.97`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-TST-STP` (`docs/tests/tst_store_presence.md`, v`1.0.1`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-TST-TRK-P1` (`docs/tests/tst_tracking_cockpit_part1.md`, v`1.0.133`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-TST-TRK-P2` (`docs/tests/tst_tracking_cockpit_part2.md`, v`1.0.200`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-TST-UI-P1` (`docs/tests/tst_ui_design_system_part1.md`, v`1.0.5`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-TST-UI-P2` (`docs/tests/tst_ui_design_system_part2.md`, v`1.0.16`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)
* `DOC-TST-UI-P3` (`docs/tests/tst_ui_design_system_part3.md`, v`1.0.64`, Status: `Reviewed`, Baseline: `Unbaselined`, Working-Tip-State: `Modified since window base`)

## 3. Release Scope Changes (`docs/management/release_plan.md`)
```text
docs/management/release_plan.md | 159 +++++++++++++++++++++++++++-------------
 1 file changed, 109 insertions(+), 50 deletions(-)
```

## 4. Random Audit Sample (2 Accepted Tickets & Evidence)
* **ATT-9764** (`42b75147`): ATT-9764: Re-evaluate Morning Check CTA visibility on resume and across cutoff hour — Evidence: `docs/engineering/test_evidence/tickets/ATT-9764` | Doc: `docs/engineering/tickets/ATT-9764.md`
* **ATT-9883** (`7549e045`): chore(baseline): ATT-9883 record manifest for sprint/2026-11-28_03_Nacht — Evidence: *No per-ticket bundle yet* | Doc: *Legacy/Tier-C*

## 5. Open Deviations
* **2026-KW48**: `PO session not performed` — Weekly PO decision session did not take place; recorded truthfully with zero synthetic approval.
* **2026-KW49**: `PO session not performed` — Weekly PO decision session did not take place; recorded truthfully with zero synthetic approval.

## 6. Weekly Method Scorecard
### Weekly Method Scorecard — 2026-KW49 (`process_version: aaa-v2`)
Marker: `[method-scorecard:2026-KW49:aaa-v2]` | Window: `2026-11-30` .. `2026-12-06` | Baseline: `2026-KW47` | Git SHA: `01b17236f5f01752646eaacb4acc2d1d321a6f8c`

| Metric | Baseline (`KW47`) | Current | Delta |
| :--- | ---: | ---: | ---: |
| Prod code lines added (`app/src/main/`) | 18.6% | 28.1% | +9.5 pp |
| Tests lines added | 27.2% | 23.1% | -4.1 pp |
| Per-ticket docs lines added | 13.2% | 4.0% | -9.2 pp |
| Living specs lines added | 15.9% | 1.8% | -14.1 pp |
| Process tooling / other docs | 25.0% | 43.0% | +18.0 pp |
| Commits touching `app/src/main/` | 52.3% | 43.2% | -9.1 pp |
| Gate 3 (`Tier A` Impl-Plan; Gates 1/2/4/5 retired) revision rate | 6.16% | 84.38% | +78.22 pp |
| Stage 6 ticket bounce rate | 34.5% | 43.2% | +8.7 pp |
| Stage 6 second-vendor independence (`Tier A`) | n/a | 20.0% | n/a |
| `process-escape` bugs | 5 | 2 | -3.0 |
| Completed tickets / SP | 160 / 313.0 | 159 / 441.0 | -1.0 / +128.0 |
| Mean wall min / ticket | 43.9 min | 63.4 min | +19.5 min |
| Measured human PO minutes | n/a | n/a | n/a |

**Risk-Tier Mix**: `tier-a`: 46 tickets (167.0 SP), `tier-b`: 75 tickets (219.0 SP), `tier-c`: 41 tickets (66.0 SP), `unclassified`: 7 tickets (7.0 SP)
**Population Reconciliation (Tiers vs. Throughput)**: Jira `Final Review (Human)`/`Erledigt` updated in-window = 169 (459.0 SP) vs. Schicht throughput = 159 (441.0 SP) [delta: +10 tickets / +18.0 SP; cohorts: in-window Schicht=143, prior-week updated=14, non-Schicht/undated=12]
**Gate Denominator Note**: Under Lean AAA v2 (`Rule 3.2`), Gates 1/2/4/5 prose subtasks are retired (replaced by `auto_gate.py`); current revision rate reflects `Tier A` Gate 3 (`Impl-Plan`) only (54/64), not directly comparable to the 5-gate `KW47` baseline.
**Machine Evidence Bundles (excluded from H1 denominator)**: `docs/engineering/test_evidence/tickets/**`: 145259 lines added (30.5% of raw repo lines).
**PO Acceptance Split**: `clean`: 146 | `with_refinement`: 18 | `with_po_bug_followup` (`accepted_with_bug_escape`, pre-release PO Abnahme): 5 (total accepted: 169 | `po_comment_coverage`: 157/169 (92.9%))
**Escape Reconciliation**: `process-escape`: 2 | `field-escape` (post-release): 0 | `po_review_bug_followups` (pre-release PO Abnahme): 5
**Stage 6 Provenance (`Tier A`)**: `independent_stage6_rate`: 20.0% (9/45) | `fallback`: 36 (with `quota_probe`: 25) | `verified_plan_model`: 3/45
⚠️ **OPEN DEVIATION — Weekly PO Session (2026-KW49)**: `NOT_PERFORMED` (PO session not performed — no synthetic approval).
⚠️ **Open PO Review Deviations (`po_sessions.jsonl`)**: 2026-KW48 (NOT_PERFORMED), 2026-KW49 (NOT_PERFORMED)
**Flake Register (`flake_register.jsonl`)**: `weekly_events`: 8 (`total`: 8, `open`: 5) | **Repeat Offenders (`>=2`)**: `com.atrainingtracker.trainingtracker.repositories.WorkoutCropExtremaRecomputerTest.testCropWorkoutTailTrim_recomputesAllExtremaCaloriesLapsRrAndSkipsExport_tstWko041_3` (2x, fixed, ATT-9939)
**Legacy `[Verified]` TST Ratchet (`verified_tst_ratchet_baseline.json`)**: 1061/1093 remaining (-32 / 2.9% burned down; 22 doc-lint-only) | Top domains: `UI`: 406, `PRO`: 96, `TRK`: 70, `SET`: 65, `CON`: 48

## 7. PO Decision Record Command
```bash
python3 tools/po_weekly_session.py record-session --week 2026-KW49 --baseline-sha 01b17236 --minutes <MINUTES> --tag --post-jira --stamp-all --notes "<Decisions>"
```
