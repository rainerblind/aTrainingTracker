# Stage 1: Problem Domain & Root Cause Analysis — ATT-10407: Relocate App Device Testing & Sensor Simulators from `tools/` to `device_testing/`

**Ticket**: `ATT-10407` (`2 SP`, `Verbesserung`, `tier-a`) | **Epic**: `ATT-10406` (Wave 1.5) | **Target Release**: `V5.0.1`  
**Active Sprint**: `2026-12-30_01_Früh` | **Branch**: `feature/ATT-10407` | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-30

---

## 1. Domain Problem & Forensic Root Cause Analysis
1. **Structural Conflation in `tools/`**: Twelve actively maintained Android device/emulator/BLE/GPS/workout simulator scripts (`13,738` LoC), eleven matching unit test suites (`7,402` LoC), and `sample_workout.tcx` (`377` lines) — **`24` files / `22,320` total lines** (`21,943` Python LoC vs. `21.4k` Dec-22 baseline) — sit flat inside `tools/` alongside Höchstmaß process-governance scripts. Isolating them into `device_testing/` establishes a clean product-testing vs. process-tooling boundary before Wave 2 (`ATT-10411`–`ATT-10413`) consolidates `tools/*.py` to `<= 10` scripts / `<= 25,000` LoC (`Rule 8.10`).
2. **Exact Relocation Set (`24` files)**:
   * **Scripts (`12`)**: `agent_emulator.py` (`2,199`), `replay_workout.py` (`3,664`), `simulate_kill.py` (`1,378`), `ble_hr_simulator.py` (`704`), `ble_power_simulator.py` (`622`), `ble_radar_simulator.py` (`1,615`), `fake_gps.py` (`672`), `run_multi_os_emulator_sweep.py` (`1,321`), `run_sys4_apk_integration.py` (`560`), `run_simulator_self_tests.py` (`458`), `extract_pixel_field_evidence.py` (`812`), `generate_promo_video.py` (`536`).
   * **Test suites (`11`)**: `test_agent_emulator.py` (`1,392`), `test_replay_workout.py` (`1,806`), `test_simulate_kill.py` (`269`), `test_ble_hr_simulator.py` (`294`), `test_ble_power_simulator.py` (`236`), `test_ble_radar_simulator.py` (`920`), `test_fake_gps.py` (`256`), `test_run_multi_os_emulator_sweep.py` (`1,378`), `test_sys4_apk_integration.py` (`281`), `test_simulator_self_tests.py` (`152`), `test_extract_pixel_field_evidence.py` (`418`).
   * **Fixture (`1`)**: `sample_workout.tcx` (`377` lines). Plus new `device_testing/__init__.py` for clean `from device_testing.<mod> import ...` imports.

---

## 2. Independent Peer Review & Verification (4-Augen-Prinzip — Rules 69 & 70)
Audited every internal import, relative path, discovery hook, and repo-wide `git grep` reference:
1. **Internal Cross-Imports & Relative Paths in Moved Files**:
   * `agent_emulator.py:1719` resolves sibling `auto_gate.py` via `os.path.dirname(os.path.abspath(__file__))` -> must resolve `../tools/auto_gate.py`; error messages at L273/L682 cite `tools/agent_emulator.py`. (`DEFAULT_GOLDEN_DIR` at L46 stays relative to `__file__`.)
   * `replay_workout.py:72-73,735,2030,3537`, `simulate_kill.py:148`, `fake_gps.py:239`: fallback `from tools.<mod>` imports -> `from device_testing.<mod>`; `replay_workout.py:3537` default `"tools/sample_workout.tcx"` -> `"device_testing/sample_workout.tcx"`.
   * Moved tests importing `tools.<mod>`: `test_replay_workout.py` (L16,34-35,44,1567 + L571,698,796 `sample_workout.tcx`), `test_simulate_kill.py` (L21,176,251), `test_ble_power_simulator.py` (L20), `test_fake_gps.py` (L17,247) -> update to `device_testing.<mod>` & `device_testing/sample_workout.tcx`.
   * Moved tests importing `from verify_requirement_governance import tst`: `test_agent_emulator.py:29`, `test_run_multi_os_emulator_sweep.py:20`, `test_sys4_apk_integration.py:28`, `test_extract_pixel_field_evidence.py:20` -> add `REPO_ROOT / "tools"` to `sys.path` so standalone `python3 -m unittest discover -s device_testing -p 'test_*.py'` passes without pre-setting `PYTHONPATH`.
   * AST stdlib compliance tests (`test_agent_emulator.py:309`, `test_ble_hr_simulator.py:267`, `test_ble_radar_simulator.py:612`, `test_simulator_self_tests.py:134`, `test_replay_workout.py:1789`): verified — sibling/repo paths stay stdlib-clean (add `"device_testing"` where fallback imports reference it).
2. **Governance, Auto-Gate & Evidence Discovery Hooks (`tools/`)**:
   * `tools/_governance/tst_evidence_extract.py:92-99` (`_collect_test_files_for_scanning`): currently scans `tools/test_*.py` only -> must also scan `device_testing/test_*.py` so `@tst(...)` decorators in the 5 annotated moved suites remain 100% indexed.
   * `tools/_governance/tst_evidence_verify.py:908-920` (`_collect_test_file_index`) & `tools/_governance/living_docs_and_orphans.py:1229-1263` (`find_code_traceability_orphans`): add `"device_testing"` alongside `"tools"`.
   * `tools/_governance/commit_hygiene.py:108`, `tools/_governance/gate_and_audit_checks.py:141`, `tools/parallel_sprint_lock.py:1500`: include `"device_testing/"` alongside `"tools/"` as gated code/test paths.
   * `tools/auto_gate.py`: extend `has_python_changes` (L123), `_build_python_reverse_dep_graph` (L542-638), `_discover_python_reverse_dependencies` (L641-692), `select_dependent_tests` (L851), and `_PYTHON_UNITTEST_JSON_RUNNER` `sys.path` (L2002) to discover and run `device_testing/*.py` -> `device_testing/test_*.py`.
   * `tools/generate_test_evidence.py`: extend `discover_python_test_files` (L412-421) and `"python"` domain detection (L2049) to include `device_testing/test_*.py`.
3. **Active Repo-Wide References**:
   * **`.agents/` (`7` files)**: `.agents/rules/aspice_governance.md` (`14,974 B`, headroom `386 B <= 15,360 B` — L47 `agent_emulator.py` -> `device_testing/agent_emulator.py`), `release-manager/SKILL.md`, `schicht-orchestrator/SKILL.md`, `sprint-planner/SKILL.md`, `stage5-verification/SKILL.md`, `stage6-final-review/SKILL.md`, `ui-designer/SKILL.md`.
   * **`tools/` (`4` active non-moved files)**: `tools/_jira/weekly_reviews.py` (4 hits), `tools/generate_release_verification_summary.py` (1 hit), `tools/test_doc_and_system_contracts.py` (10 hits), `tools/test_verify_requirement_governance.py` (2 hits L10479/10481). (`tools/hoechstmass/` is standalone MIT non-fork boundary — untouched.)
   * **`.github/workflows/` (`0` hits)**: Zero references in `android-branch-build.yml` or `android-release.yml`.
   * **`docs/management/` (`4` files)** & **Active `docs/` (`9` files)**: `tooling_and_doc_inventory.md`, `qa_plan.md`, `schichtbetrieb.md`, `release_plan.md`; `architecture.md`, `architecture/detailed_design/my_btle_device.md`, `architecture/integration_strategy.md`, `engineering/medtech/iec62304_profile.md`, `project_protocol.md`, `releases/README.md`, `releases/TEMPLATE.md`, `store_presence/promo_video_storyboard.md`, `system/sys_integration_tests.md`. Historical retros/walkthroughs/gates/audits/plans/analysis/test_specs/tickets/test_evidence (`426` files) are immutable and untouched.
   * **CRITICAL `app/src/` FINDING**: `app/src/test/java/com/atrainingtracker/trainingtracker/build/PromoVideoAssetsContractTest.kt:103-104` hard-asserts `findRepoRootFile("tools/generate_promo_video.py").exists() && canExecute()`. Additionally, `app/src/androidTest/java/com/atrainingtracker/trainingtracker/SystemInterfaceIntegrationAndroidTest.kt:197,209,246,404` has 4 comments citing `tools/<sim>.py`. Because `ATT-11045` currently blocks `:app:compilePlayDebugKotlin` on sprint base, `app/src/` must not be modified while blocked — report to Coordinator and coordinate updating `PromoVideoAssetsContractTest.kt` once `ATT-11045` lands (or via explicit Coordinator instruction).

---

## 3. Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Net-new `REQ-PRO-*` establishing `device_testing/` isolation while preserving `[Verified]` `REQ-TST-004` (`agent_emulator.py`), `REQ-PRO-068`/`REQ-PRO-112`/`REQ-PRO-140` (`run_simulator_self_tests.py`, `run_sys4_apk_integration.py`), `REQ-PRO-098` (`extract_pixel_field_evidence.py`), `REQ-PRO-135` (`run_multi_os_emulator_sweep.py`), `REQ-PRO-181` (lock/timeout audits), and `REQ-PRO-191` (`aspice_governance.md <= 15,360 B`).
2. **Historical Origin & Commit Trace**: Simulators accumulated organically in `tools/` (`ATT-2467`, `ATT-3178`, `ATT-3678`, `ATT-6506`, `ATT-8157`, `ATT-8222`, `ATT-9520`) prior to `ATT-10406` Wave 1 (`ATT-10410` `Rule 8.10`).
3. **Root Reason for Existing Formulation**: Single `tools/` folder simplified early discovery (`auto_gate.py`, `verify_requirement_governance.py`, `generate_test_evidence.py`).
4. **Preservation of Core Invariants**: Zero behavioral changes or feature cuts to any simulator; 100% `@tst` traceability, `auto_gate.py` reverse-dependency test selection, `generate_test_evidence.py` Python test discovery, and `os.path.getsize(".agents/rules/aspice_governance.md") <= 15360` preserved.

---

## 4. Scope Bounding & Complexity Assessment (`ATT-1250`, `REQ-PRO-029`, `Rule 8.3`)
* **In Scope (`2 SP`, `tier-a`, no split)**: `git mv` all 24 files from `tools/` to `device_testing/`, add `device_testing/__init__.py`, fix cross-imports & relative paths inside moved files, extend `verify_requirement_governance` / `auto_gate.py` / `generate_test_evidence.py` / `parallel_sprint_lock.py` discovery to `device_testing/`, and update all active references across `.agents/`, `tools/`, `docs/management/`, and active `docs/`.
* **Out of Scope**: Simulator feature/behavior edits, Wave 1.6 (`ATT-10409` host-hygiene move), Wave 2 (`ATT-10411`–`ATT-10413`), `tools/hoechstmass/`, immutable historical `docs/engineering/` records, `app/src/main/`, and `values*/strings*.xml`.

---

## Change-Request Impact Analysis
* **Affected Requirements**: Reserves net-new `REQ-PRO-*` (`.1`–`.4`) and `TST-PRO-*` (`.1`–`.4`) in `docs/requirements/req_process_stability_part3.md` and `docs/tests/tst_process_stability_part2.md`. **SYS.2/SYS.3 Impact (`REQ-PRO-131.4`)**: Path updates only in `docs/system/sys_integration_tests.md`; zero sensor, HAL, permission, cloud API, or `SYSREQ-*` functional changes.
* **Affected Architecture Elements**: `device_testing/` (24 moved files + `__init__.py`), `tools/{auto_gate,generate_test_evidence,generate_release_verification_summary,parallel_sprint_lock}.py`, `tools/_governance/{tst_evidence_extract,tst_evidence_verify,living_docs_and_orphans,commit_hygiene,gate_and_audit_checks}.py`, `tools/_jira/weekly_reviews.py`, `tools/test_{doc_and_system_contracts,verify_requirement_governance,auto_gate,generate_test_evidence}.py`, `.agents/` (7 files), `docs/management/` (4 files), and active `docs/` (9 files). Note `app/src/test/.../PromoVideoAssetsContractTest.kt:103-104` flagged for Coordinator decision due to `ATT-11045`.
* **Verification Impact & Test Surface**: `python3 -m unittest discover -s device_testing -p 'test_*.py'` (all 11 moved suites), affected `tools/test_*.py` suites (`test_auto_gate.py`, `test_verify_requirement_governance.py`, `test_generate_test_evidence.py`, `test_doc_and_system_contracts.py`, `test_aspice_swe_audit.py`, `test_flock_serialization.py`, `test_host_memory_hygiene.py`, `test_jira_accounts.py`), `verify_skills.py`, `verify_requirement_governance.py`, and stale-path `git grep`.
* **Risk Assessment & Invariants**: **HIGH (`tier-a`)** — touches control-plane files (`aspice_governance.md`, `auto_gate.py`, `_governance/`, `_jira/`). Mitigated by atomic `git mv`, explicit `device_testing/` discovery parity across governance/auto-gate/evidence tools, `<= 15,360 B` byte check on `aspice_governance.md`, and Gate 3 Code Lock (`Rule 4.1`).
