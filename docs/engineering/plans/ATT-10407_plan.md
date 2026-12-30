# Stage 3 Implementation Plan: ATT-10407 — Move App Device Testing & Sensor Simulator Scripts from `tools/` to `device_testing/`

**Ticket**: [ATT-10407](https://rainerblind.atlassian.net/browse/ATT-10407) | **Parent Epic**: [ATT-10406](https://rainerblind.atlassian.net/browse/ATT-10406) (Wave 1.5) | **Target Release**: `V5.0.1` | **Risk Tier**: `tier-a`  
**Requirements**: `REQ-PRO-192` (`.1`–`.4`) | **Tests**: `TST-PRO-192` (`.1`–`.4`) | **Code Lock**: Active (`0` edits in `tools/*.py`, `device_testing/`, `.agents/**`, `.github/**`, `docs/management/**`, `app/src/**`)  
**Author**: AI Agent 1 (Lane 3 Author) | **Date**: 2026-12-30

---

## 1. Architectural Design & File-by-File Relocation Blueprint (`REQ-PRO-192.1`–`.4`)
* **1A. Atomic `git mv` (`24` files -> `device_testing/`) + Package Init (`REQ-PRO-192.1`)**:
  * Move `12` scripts (`agent_emulator.py`, `replay_workout.py`, `simulate_kill.py`, `ble_hr_simulator.py`, `ble_power_simulator.py`, `ble_radar_simulator.py`, `fake_gps.py`, `run_multi_os_emulator_sweep.py`, `run_sys4_apk_integration.py`, `run_simulator_self_tests.py`, `extract_pixel_field_evidence.py`, `generate_promo_video.py`), `11` test suites (`test_*.py`), and `sample_workout.tcx` via `git mv tools/<f> device_testing/<f>` (preserving executable bit on `generate_promo_video.py` and full git rename history).
  * Create minimal `device_testing/__init__.py` (docstring only, `<= 3` lines) so `from device_testing.<mod> import ...` works cleanly. Zero behavioral or feature changes to any simulator.
* **1B. Internal Cross-Import & Relative Path Repair inside `device_testing/` (`REQ-PRO-192.2`)**:
  * `device_testing/agent_emulator.py`: L1719 resolve `auto_gate.py` via `os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "tools", "auto_gate.py")`; update L273/L682 CLI hint strings to `device_testing/agent_emulator.py`.
  * `device_testing/replay_workout.py`: update fallback `from tools.*` (L72-73, L735, L2030) to `from device_testing.*`, default `tcx_file` (L3537) to `"device_testing/sample_workout.tcx"`, and module header usage examples.
  * `device_testing/simulate_kill.py` (L148) & `device_testing/fake_gps.py` (L239): update fallback `from tools.agent_emulator` to `from device_testing.agent_emulator` + header examples.
  * `device_testing/run_simulator_self_tests.py`: update docstring/scope header (L8-13, L365) from `tools/` to `device_testing/`.
  * `device_testing/test_{replay_workout,simulate_kill,ble_power_simulator,fake_gps}.py`: update `from tools.<sim>` to `from device_testing.<sim>` and `test_replay_workout.py:571,698,796` `sample_path = "device_testing/sample_workout.tcx"`; update `test_agent_emulator.py:459` fixture path strings.
  * `device_testing/test_{agent_emulator,run_multi_os_emulator_sweep,sys4_apk_integration,extract_pixel_field_evidence}.py`: add `os.path.join(REPO_ROOT, "tools")` to `sys.path` before `from verify_requirement_governance import tst` so `python3 -m unittest discover -s device_testing -p 'test_*.py'` passes with zero pre-set `PYTHONPATH`. Verify all 5 AST stdlib compliance tests pass cleanly.
* **1C. Governance, Auto-Gate, Evidence & Lock Discovery Parity (`REQ-PRO-192.3`)**:
  * `tools/_governance/tst_evidence_extract.py:92-99` (`_collect_test_files_for_scanning`): scan both `"tools"` and `"device_testing"` for `test_*.py` so all `@tst(...)` annotations in moved suites stay indexed.
  * `tools/_governance/tst_evidence_verify.py:908-920` (`_collect_test_file_index`): include `"device_testing"` alongside `"tools"` with `test_*.py` filter.
  * `tools/_governance/living_docs_and_orphans.py:1229-1263` (`find_code_traceability_orphans`): add `"device_testing"` to `search_dirs` and treat both `"tools"` & `"device_testing"` as Python tool roots.
  * `tools/_governance/commit_hygiene.py:108`, `tools/_governance/gate_and_audit_checks.py:141`, `tools/parallel_sprint_lock.py:1500`: extend gated-path prefix tuple to `("app/src/", "tools/", "device_testing/")`.
  * `tools/auto_gate.py`: extend `has_python_changes` (L123) and `select_dependent_tests` (L851) to `("tools/", "device_testing/")`; extend `_build_python_reverse_dep_graph` (L542-638) to walk both `tools/` and `device_testing/` (registering `device_testing.<mod>` + dir-local aliases); extend `_discover_python_reverse_dependencies` (L641-692) `root_cand` for `device_testing/`; add `os.path.join(cwd, "device_testing")` to `_PYTHON_UNITTEST_JSON_RUNNER` `sys.path` (L2002).
  * `tools/generate_test_evidence.py`: extend `discover_python_test_files` (L412-421) to scan `tools/test_*.py` + `device_testing/test_*.py`, and L2049 `"python"` domain prefix check to `("tools/", "device_testing/")`.
* **1D. Active Reference Sync, `<= 15 KB` Rulebook Budget & `app/src/` Coordination (`REQ-PRO-192.4`)**:
  * `.agents/rules/aspice_governance.md` (`v1.0.64`, `14,974 B` -> target `<= 15,200 B`, hard ceiling **`<= 15,360 B`**): update L47 `agent_emulator.py` -> `device_testing/agent_emulator.py` + concise `v1.0.64` Change History row.
  * `.agents/skills/{release-manager,schicht-orchestrator,sprint-planner,stage5-verification,stage6-final-review,ui-designer}/SKILL.md`: update `tools/<moved>` -> `device_testing/<moved>`.
  * `tools/_jira/weekly_reviews.py` (L1141,1143,1147,1307), `tools/generate_release_verification_summary.py` (L834), `tools/test_doc_and_system_contracts.py` (L439,446-454), `tools/test_verify_requirement_governance.py` (L10479,10481).
  * `docs/management/tooling_and_doc_inventory.md` (`v1.0.6`, relocate 12 simulator rows into `§2.2 Relocated Product & Device Testing Tools (device_testing/)`, update `tools/` non-test count `36 -> 24`), `docs/management/{qa_plan,schichtbetrieb,release_plan}.md`, and active `docs/` (`architecture.md`, `architecture/detailed_design/my_btle_device.md`, `architecture/integration_strategy.md`, `engineering/medtech/iec62304_profile.md`, `project_protocol.md`, `releases/README.md`, `releases/TEMPLATE.md`, `store_presence/promo_video_storyboard.md`, `system/sys_integration_tests.md`). Leave `tools/hoechstmass/` and immutable historical `docs/engineering/` records untouched.
  * **Kotlin `app/src/` Coordination (`ATT-11045`)**: `app/src/test/.../PromoVideoAssetsContractTest.kt:103-104` hard-asserts `tools/generate_promo_video.py` (and `SystemInterfaceIntegrationAndroidTest.kt` has 4 comments). Do NOT modify `app/src/` while `ATT-11045` blocks `:app:compilePlayDebugKotlin` on sprint base unless `ATT-11045` lands before Stage 4 or Coordinator directs otherwise. **UI Consistency**: `N/A — 0 UI/string changes`.

---

## 2. Target LoC & File-Size Budgets (`REQ-PRO-129.2`)
*Zero new `tools/*.py` scripts (net `-12` non-test scripts & `-11` test files in `tools/`); zero `app/src/main/` or `tools/hoechstmass/` edits.*
* `.agents/rules/aspice_governance.md`: `14,974 B` -> **`<= 15,360 B`** (target `<= 15,200 B`).
* `tools/_governance/{tst_evidence_extract,tst_evidence_verify,living_docs_and_orphans,commit_hygiene,gate_and_audit_checks}.py`: each `<= +15` LoC delta, all staying strictly `<= 1,500` LoC/module.
* `tools/auto_gate.py`: `<= +35` LoC delta; `tools/generate_test_evidence.py`: `<= +15` LoC delta; `tools/parallel_sprint_lock.py`: `<= +2` LoC delta; `device_testing/__init__.py`: `<= 3` LoC.
* Moved `device_testing/*.py` files (`23` files): `<= +6` LoC/file (import/`sys.path`/path-literal updates only).

---

## 3. Atomic Implementation Sequence (Stage 4 — Strictly Post-Gate-3 `PASS`)
1. **Step 0 (`Rule 4.1` Code Lock)**: Run `python3 tools/jira_util.py check-gate <IMPL_PLAN_SUBTASK_KEY>` (`GATE_PASSED`) before moving or editing any code, tool, skill, or management file.
2. **Step 1 (`REQ-PRO-192.1`)**: Create `device_testing/__init__.py` and run `git mv` for all 12 scripts, 11 test suites, and `sample_workout.tcx` from `tools/` to `device_testing/`.
3. **Step 2 (`REQ-PRO-192.2`)**: Update internal imports, `sys.path` (`REPO_ROOT/tools` for `@tst`), `../tools/auto_gate.py`, and `device_testing/sample_workout.tcx` inside moved files; run `python3 -m unittest discover -s device_testing -p 'test_*.py'` -> 100% PASS.
4. **Step 3 (`REQ-PRO-192.3`)**: Extend `tools/_governance/{tst_evidence_extract,tst_evidence_verify,living_docs_and_orphans,commit_hygiene,gate_and_audit_checks}.py`, `tools/auto_gate.py`, `tools/generate_test_evidence.py`, and `tools/parallel_sprint_lock.py` to discover and verify `device_testing/`.
5. **Step 4 (`REQ-PRO-192.4`)**: Update all active references across `.agents/` (verify `wc -c .agents/rules/aspice_governance.md <= 15360`), `tools/`, `docs/management/`, and active `docs/`; add `@tst("TST-PRO-192.1"`–`.4")` behavioral/contract assertions in `tools/test_doc_and_system_contracts.py`, `tools/test_auto_gate.py`, `tools/test_verify_requirement_governance.py`, and `tools/test_generate_test_evidence.py`.
6. **Step 5 (Verification & Stage 5)**: Run `python3 -m unittest discover -s device_testing -p 'test_*.py'`, all affected `tools/test_*.py` suites, stale-path `git grep`, `verify_skills.py`, `verify_requirement_governance.py`, and `auto_gate.py --ticket ATT-10407 --tier tier-a --write-bundle`; promote `REQ-PRO-192`/`TST-PRO-192` to `[Verified]` and author `docs/engineering/walkthroughs/ATT-10407_walkthrough.md`.

---

## 4. Pre-Submission Architectural Self-Check (`ATT-10186`)
* **Invariants**: Zero behavioral cuts to any simulator; zero `app/src/main/`, `values*/strings*.xml`, `tools/hoechstmass/`, or immutable historical `docs/engineering/` edits; `os.path.getsize(".agents/rules/aspice_governance.md") <= 15360`; `REQ-PRO-120` headers valid on `DOC-GOV-RULES` and `DOC-MGT-INVENTORY`; `Rule 81` live discovery callers (`verify_requirement_governance`, `auto_gate`, `generate_test_evidence`, `parallel_sprint_lock`) wired to `device_testing/`.
* **Concurrency & File-I/O Ownership**: Pure file relocation, static path updates, and deterministic Python AST/filesystem discovery; preserves existing `/tmp/att_emulator.lock` -> `/tmp/att_build_merge.lock` POSIX lock ordering and PID-bound `flock` semantics (`REQ-PRO-181.1`) verbatim.
* **Failure & Rollback Behavior**: Any missed import, broken `@tst` link, stale active `tools/<sim>.py` path, or `> 15,360 B` rulebook overflow fails deterministically in `unittest discover -s device_testing`, `test_doc_and_system_contracts.py`, `test_aspice_swe_audit.py`, or `verify_requirement_governance.py`; all changes stay isolated on `feature/ATT-10407` until Stage 6 Claude Cold Review `PASS`.
* **Explicit Test Contract & `@tst` Linkage (`TST-PRO-192.1`–`.4`)**:
  `python3 -m unittest discover -s device_testing -p 'test_*.py' && python3 -m unittest tools/test_auto_gate.py tools/test_verify_requirement_governance.py tools/test_generate_test_evidence.py tools/test_doc_and_system_contracts.py tools/test_aspice_swe_audit.py tools/test_flock_serialization.py tools/test_host_memory_hygiene.py tools/test_jira_accounts.py && python3 tools/verify_skills.py && python3 tools/verify_requirement_governance.py --base-ref sprint/2026-12-30_01_Früh`
