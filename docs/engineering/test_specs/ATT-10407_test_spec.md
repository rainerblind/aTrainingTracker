# Stage 2 Requirement & Test Specification: ATT-10407 — Move App Device Testing & Sensor Simulator Scripts from `tools/` to `device_testing/`

**Ticket**: [ATT-10407](https://rainerblind.atlassian.net/browse/ATT-10407) | **Parent Epic**: [ATT-10406](https://rainerblind.atlassian.net/browse/ATT-10406) (Wave 1.5) | **Target Release**: `V5.0.1` | **Risk Tier**: `tier-a`  
**Reserved IDs**: `REQ-PRO-192` (`.1`–`.4`), `TST-PRO-192` (`.1`–`.4`) | **Localization Parity**: `N/A - 0 UI/string changes`  
**Author**: AI Agent 1 (Lane 3 Author) | **Date**: 2026-12-30

---

## 1. Formal Requirement Specification (`REQ-PRO-192`)
- **Title**: Isolation of App Device Testing & Sensor Simulator Scripts into `device_testing/` (`ATT-10407`, Epic `ATT-10406` Wave 1.5) `[Planned]`
- **Priority**: Medium | **Type**: Non-Functional | **Verification Method**: Unit, Review
- **Living Shards**: `docs/requirements/req_process_stability_part3.md` (`v1.0.165`), `docs/tests/tst_process_stability_part2.md` (`v1.0.291`)

### Normative Clauses (`REQ-PRO-161` `Q1`–`Q5` Compliant)
1. **24-File Relocation & Zero Behavioral Cuts (`REQ-PRO-192.1`)**: All 12 Android device/sensor simulator scripts (`agent_emulator.py`, `replay_workout.py`, `simulate_kill.py`, `ble_hr_simulator.py`, `ble_power_simulator.py`, `ble_radar_simulator.py`, `fake_gps.py`, `run_multi_os_emulator_sweep.py`, `run_sys4_apk_integration.py`, `run_simulator_self_tests.py`, `extract_pixel_field_evidence.py`, `generate_promo_video.py`), all 11 matching test suites (`test_*.py`), and `sample_workout.tcx` SHALL reside exclusively in `device_testing/` (with `device_testing/__init__.py` and zero copies remaining in `tools/`), preserving 100% of existing simulator behavior and test assertions unchanged.
2. **Self-Contained Imports & Relative Path Resolution (`REQ-PRO-192.2`)**: Cross-module imports (`device_testing.*`), cross-directory lookups (`../tools/auto_gate.py` in `device_testing/agent_emulator.py`, `tools/verify_requirement_governance.py` `@tst` imports), and fixture defaults (`device_testing/sample_workout.tcx`) inside `device_testing/` SHALL resolve cleanly so `python3 -m unittest discover -s device_testing -p 'test_*.py'` passes `100%` without pre-set `PYTHONPATH`.
3. **Governance, Auto-Gate & Evidence Discovery Parity (`REQ-PRO-192.3`)**: `tools/_governance/{tst_evidence_extract,tst_evidence_verify,living_docs_and_orphans,commit_hygiene,gate_and_audit_checks}.py`, `tools/auto_gate.py` (`has_python_changes`, `_build_python_reverse_dep_graph`, `_discover_python_reverse_dependencies`, `select_dependent_tests`, `_PYTHON_UNITTEST_JSON_RUNNER`), `tools/generate_test_evidence.py` (`discover_python_test_files`, Python domain detection), and `tools/parallel_sprint_lock.py` (merge-hygiene gated paths) SHALL discover, `@tst`-index, and select/run `device_testing/*.py` & `device_testing/test_*.py` with 100% parity alongside `tools/`.
4. **Active Reference Synchronization & `<= 15 KB` Rulebook Budget (`REQ-PRO-192.4`)**: All active references across `.agents/` (`7` files), non-moved `tools/` scripts/tests (`4` files), `.github/workflows/` (`0` hits verified), `docs/management/` (`4` files incl. `tooling_and_doc_inventory.md`), and active `docs/` (`9` files incl. `docs/system/sys_integration_tests.md`) SHALL point to `device_testing/<file>` with zero stale active `tools/<simulator>.py` references, while keeping `.agents/rules/aspice_governance.md <= 15,360` bytes (`REQ-PRO-191.1`) and preserving `tools/hoechstmass/` and historical `docs/engineering/` records untouched.

### Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Net-new `REQ-PRO-192` (`.1`–`.4`), preserving `[Verified]` `REQ-TST-004`, `REQ-PRO-068`, `REQ-PRO-098`, `REQ-PRO-112`, `REQ-PRO-135`, `REQ-PRO-140`, `REQ-PRO-181`, and `REQ-PRO-191`.
2. **Historical Origin & Commit Trace**: Simulators accumulated flat in `tools/` (`ATT-2467`, `ATT-3178`, `ATT-3678`, `ATT-6506`, `ATT-8157`, `ATT-8222`, `ATT-9520`) prior to `ATT-10406` Wave 1 (`ATT-10410`).
3. **Root Reason for Existing Formulation**: Single `tools/` folder simplified early test and `@tst` discovery before process-tooling caps (`Rule 8.10`) required separating product test harnesses from process scripts.
4. **Preservation of Core Invariants**: Zero behavioral cuts to any simulator; 100% `@tst` traceability, `auto_gate.py` reverse-dep test selection, `generate_test_evidence.py` Python discovery, and `.agents/rules/aspice_governance.md <= 15,360 B` preserved.

---

## 2. 9-Language Localization Parity Audit
`N/A - 0 UI/string changes` (Python simulator relocation, governance/auto-gate discovery, skills, and management/engineering documentation only; zero edits to `app/src/main/res/values*/strings*.xml`).

---

## 3. Acceptance Criteria (Given-When-Then) & Test Traceability Matrix (`TST-PRO-192`)
| Test ID | Target Suite | Given-When-Then Verification Scope (`@tst("TST-PRO-192.*")`) | Maps To |
| :--- | :--- | :--- | :--- |
| `TST-PRO-192.1` | `tools/test_doc_and_system_contracts.py` | **AC-1 Relocation & Isolation**: Given clean checkout, When listing `tools/` and `device_testing/`, Then 0 of the 24 moved files remain in `tools/` and all 24 files (+ `__init__.py`, executable `generate_promo_video.py`) exist in `device_testing/`. | `REQ-PRO-192.1` |
| `TST-PRO-192.2` | `device_testing/test_*.py` (all 11 suites) | **AC-3 Standalone Unittest Discovery**: Given moved simulator tests in `device_testing/`, When running `python3 -m unittest discover -s device_testing -p 'test_*.py'`, Then all 11 suites pass 100% with zero import/path/AST-stdlib failures. | `REQ-PRO-192.2` |
| `TST-PRO-192.3` | `tools/test_auto_gate.py`, `tools/test_verify_requirement_governance.py`, `tools/test_generate_test_evidence.py` | **Governance & Gate Discovery Parity**: Given `device_testing/*.py` / `test_*.py`, When running `_collect_test_files_for_scanning`, `_collect_test_file_index`, `find_code_traceability_orphans`, `_is_gated_code_or_test_path`, `auto_gate.select_dependent_tests`, and `discover_python_test_files`, Then all 100% discover and verify `device_testing/`. | `REQ-PRO-192.3` |
| `TST-PRO-192.4` | `tools/test_doc_and_system_contracts.py`, `tools/test_aspice_swe_audit.py`, `verify_skills.py`, `verify_requirement_governance.py` | **AC-2 Zero Stale Active Refs & Rulebook Cap**: Given updated `.agents/`, `tools/`, `docs/management/`, and active `docs/`, When grepping for old `tools/<simulator>.py` paths and checking `aspice_governance.md`, Then 0 stale active refs remain, `aspice_governance.md <= 15,360 B`, and all governance/skill/contract tests pass. | `REQ-PRO-192.4` |
