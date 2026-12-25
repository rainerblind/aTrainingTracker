# Stage 5 Walkthrough: ATT-10278 - Harden ASPICE Governance Gates in `tools/`

**Ticket**: [ATT-10278](https://atrainingtracker.atlassian.net/browse/ATT-10278) | **Parent Epic**: [ATT-232](https://atrainingtracker.atlassian.net/browse/ATT-232) | **Risk Tier**: `tier-a` (`3 SP`, `Bug`, `severity-major`)  
**Target Release**: `V5.0.0` | **Active Sprint**: `2026-12-25_02_Spät` (ID `603`, carryover from `2026-12-25_01_Früh`) | **Branch**: `feature/ATT-10278` | **Gate 3**: `ATT-10941` (`GATE_PASSED`)  
**Requirements & Tests**: `REQ-PRO-180` (`.1`–`.4`) $\leftrightarrow$ `TST-PRO-180` (`.1`–`.4`) `[Verified]` | **Author**: Lane 2 / Lane 3 Author (`--as agent1`) | **Date**: 2026-12-25

---

## 1. Summary of Changes & Gate 3 Guardrail Compliance
All 7 target Python governance scripts were hardened per [`ATT-10278_plan.md`](../plans/ATT-10278_plan.md) with zero `app/src/` edits and zero new non-test `tools/*.py` scripts (`Rule 8.10`):
1. **G-01 & Folded `ATT-10435` (`tools/jira_util.py`: `13,518` $\rightarrow$ `13,434 <= 13,540` LoC, `-84` LoC net)**:
   - Added `_require_agent2_role()` (delegating first to `_reject_qa_role_for_non_audit()`) enforced in `gate_verdict()`, `final_review_verdict()`, and their CLI dispatch handlers (passing `role=active_role`).
   - Hardened `transition_issue()` / `cmd_move()`: `sys.exit(1)` on unavailable transitions, explicit `force=False` forwarded across multi-hop recursion (alongside `repo_root=repo_root`), and Stage 6 PASS/ESCALATED guard for all non-ceremony product issue types moving to `Final Review (Human)` (exempting `is_epic`, `is_per_schicht_retro_ceremony_ticket`, `is_weekly_retro_ticket`, `_has_non_fix_bug_resolution`, and preserving `_verify_bug_ready_for_human_review` + `final_review_verdict()` signature).
   - Blocked `submit_stage()` `bypass_authorship=True` for `agent1`/`agent2`/`qa` and removed `--force` CLI alias; replaced all **74** remaining bare `get_config()` calls in role-accepting functions with `get_config(role=role)` (plus removed dead fallback in `qa_audit` -> **0** bare calls AST-verified); narrowed all 4 `except BaseException:` handlers to `except (Exception, SystemExit):` (Gate 3 Guardrail 1).
   - Applied all 4 folded `ATT-10435` fixes to `ensure_weekly_aspice_audit_ticket()` (`--weekly`, `<YYYY-MM-DD>_dual_vendor_aspice_audit.md`, `REQ-PRO-146` Monday PO cadence note, `tier="tier-c"`) and deduplicated `__main__` CLI option loops via `_parse_cli_opts()` (`-84` LoC net).
2. **G-02 (`tools/jira_util.py`, `tools/auto_gate.py`, `tools/verify_requirement_governance.py`, `tools/baseline_manager.py`)**:
   - Added `resolve_jira_env_paths(repo_root, role)` using normalized `os.path.realpath` `--git-common-dir` parent fallback (plus `.git` file fallback) and `get_config(..., repo_root=None)`, reused by `auto_gate.resolve_jira_risk_tier()` (Gate 3 Guardrail 4).
   - Enabled `check_tier_against_jira()` on `--write-bundle` and blocked `--write-bundle`/`--advance-jira` + `--skip-detekt` when `.kt` files changed in `tools/auto_gate.py`.
   - Scoped `if not skip_tripwires:` in `tools/verify_requirement_governance.py` strictly to the 3 Rule 81 tripwires (`verify_composable_islands`, `verify_repository_encapsulation`, `verify_architecture_and_system_specs`), keeping all 11 other governance gates active and all 29 sub-checks propagating `repo_root`.
   - Changed `_resolve_governance_details()` / `_resolve_governance_status()` default `base_ref` in `tools/baseline_manager.py` from `"HEAD"` to `None`.
3. **G-03 (`tools/extract_pixel_field_evidence.py`, `tools/po_weekly_session.py`, `tools/run_sys4_apk_integration.py`)**:
   - Removed silent mock fallback on 0 ADB sessions (exits `1`), rejected `--mock` without `--dry-run`, replaced hardcoded `< 0.2%`/`zero NaN`/`HTTP 201`/`BP2A.250305.002` claims, and wrapped `sqlite3.Connection` in `try/finally`.
   - Added `_validate_human_po_authority()` blocking `agent1`/`agent2`/`qa`, `JIRA_ACTOR`, case-insensitive generic approvers (`"human po"`, `"po"`, `"product owner"`), and unconfirmed CLI `record-session` (`performed=True`) & `stamp-baseline` without `--confirm-human-po`/`ATT_HUMAN_PO_SESSION=1` (catching `ValueError` -> exit `1`; `--not-performed` / `ensure-truthfulness` ungated).
   - Added `validate_emulator_serial()` enforcing `emulator-*` (`Rule 7.6`) and required explicit 7–40 hex `--commit-sha` + `--logcat-file` verification in `run_sys4_apk_integration.py --from-xml`.

---

## 2. Verification Evidence & Traceability
- **Machine Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-10278/manifest.json`](../test_evidence/tickets/ATT-10278/manifest.json)
- **Targeted Python Unit Suites (`616/616` PASS, `0` fail, `0` err)**:
  - `test_jira_accounts.py` + `test_jira_epics.py` + `test_retro_rollup.py`: `175/175` PASS (`@tst("TST-PRO-180.1")`, `.2`, `.4`)
  - `test_jira_util.py` + `test_extract_pixel_field_evidence.py` + `test_po_weekly_session.py` + `test_sys4_apk_integration.py`: `128/128` PASS (`@tst("TST-PRO-180.3")`)
  - `test_auto_gate.py` + `test_baseline_manager.py` + `test_verify_requirement_governance.py`: `313/313` PASS (`@tst("TST-PRO-180.2")`)
- **Governance & LoC Baselines**:
  - `wc -l tools/jira_util.py` = **`13,434 <= 13,540` LoC** (`-84` LoC vs. `ecb6be8f` `13,518` LoC)
  - `python3 tools/check_static_analysis_baselines.py --base-ref sprint/2026-12-25_02_Spät`: **PASS (exit `0`)**
  - `python3 tools/verify_requirement_governance.py --base-ref sprint/2026-12-25_02_Spät`: **PASS (exit `0`)**
  - `python3 tools/auto_gate.py --ticket ATT-10278 --tier tier-a --base-ref sprint/2026-12-25_02_Spät --write-bundle --advance-jira`: **PASS (exit `0`)**
- **Device / Emulator Check**: `N/A` (non-UI Python governance tooling only; zero `app/src/` edits). `feature/ATT-10278` kept intact for Stage 6 Cold Review (`Rule 3.3`).
