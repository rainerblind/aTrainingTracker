# Stage 5 Verification Walkthrough: ATT-11011 — Release Dossier Freshness Guard (`> 7d` / Lagging SHA) & Non-JUnit `FAIL` Wording Fix

**Ticket**: [ATT-11011](https://rainerblind.atlassian.net/browse/ATT-11011) (`2 SP`, `Verbesserung`, `tier-a`) | **Epic**: `ATT-232` (Process) | **Target Release**: `V5.0.1`  
**Branch**: `feature/ATT-11011` (base: `sprint/2027-01-01_03_Nacht`) | **Gate 3 Subtask**: `ATT-11150` (`GATE_PASSED`)  
**Requirements / Tests**: `REQ-PRO-200` (`.1`–`.4`) & `TST-PRO-200` (`.1`–`.4`) `[Verified]` | **Author**: AI Agent 1 (Lane 2 Author) | **Date**: 2027-01-02

---

## 1. Summary of Implemented Changes
1. **Shared Stdlib Freshness Evaluator & Governance CLI (`REQ-PRO-200.1`)**:
   * Added `DEFAULT_RELEASE_DOSSIER_MAX_AGE_DAYS = 7.0`, `check_release_dossier_freshness()`, and `verify_release_dossier_freshness()` in `tools/_governance/tripwires_and_sys.py` (re-exported in `tools/verify_requirement_governance.py`, advisory `fail_on_stale=False` hook wired into `verify_governance()`).
   * Enforces `^[0-9a-fA-F]{7,40}$` hex SHA validation before git calls, checks `git merge-base --is-ancestor` prior to `git diff --name-only` for `docs/releases/`-only delta tolerance (Guardrail 2), applies independent per-field fallback to `management_release_approval.json` (`recorded_at_utc` & `target_commit_sha`, Guardrail 1), and automatically exempts already-tagged shipped releases (`V5.0.0`) during auto-scans while inspecting explicit tags on demand.
   * Added `--check-release-freshness [TAG]`, `--max-dossier-age-days`, `--fail-on-stale-dossier`, and error class `"Release Dossier Freshness (ATT-11011)"` in `tools/_governance/cli.py`.
2. **`prepare-release-approval` Freshness Surface (`REQ-PRO-200.2`)**:
   * Wired `dossier_freshness` into `inspect_release_approval_gates()`, `prepare_release_approval()`, `render_release_approval_markdown()` (advisory `FRESH`/`STALE` row), and `--max-dossier-age-days` CLI flag in `tools/baseline_manager.py`.
3. **`ensure-weekly-reviews` Auto-Refresh Trigger (`REQ-PRO-200.3`)**:
   * Added `ensure_weekly_release_dossier_refresh_ticket()` in `tools/_jira/weekly_pillars_tail.py` (re-exported in `tools/jira_util.py`) and dispatched `ju.ensure_weekly_release_dossier_refresh_ticket(role=role, force=force)` under key `"release_dossier_refresh"` in `ensure_weekly_reviews()` (Guardrail 4).
4. **Non-JUnit `FAIL` Deviation Wording (`REQ-PRO-200.4`)**:
   * Updated `collect_unit_test_summary()` in `tools/generate_release_verification_summary.py` to split `(failures + errors) > 0` from `json_overall_failed`, extracting top-level and nested non-JUnit causes (`lint_status`, `lint_errors`, `critical_floors_status`, `instrumented_failures`/`instrumented_tests`, Guardrail 3) while keeping `unit_gate = "FAIL"`.

---

## 2. Verification Evidence & Test Scope (`Rule 7.5`, `Rule 8.10.3`)
* **Targeted Python Suites (`570/570` PASS, `0` failed, `0` errors, `80.5s` — synthetic tempdirs only)**:
  * `tools/test_verify_requirement_governance.py` (`@tst("TST-PRO-200.1")`, incl. `TST-PRO-188.1` `<= 1,500`-LoC, `0` silent `except: pass`, & unresolvable explicit `--base-ref` fail-closed test)
  * `tools/test_baseline_manager.py` (`@tst("TST-PRO-200.2")`)
  * `tools/test_jira_util.py` & `tools/test_jira_accounts.py` (`@tst("TST-PRO-200.3")`, incl. `TST-PRO-188.1`, exact `--release-copy` runbook flag assertion, & 9-pillar `ju.` facade dispatch)
  * `tools/test_generate_release_verification_summary.py` (`@tst("TST-PRO-200.4")`, incl. end-to-end `generate_release_verification_summary()` -> `render_markdown_summary()` `unit_gate="FAIL"` Markdown check)
* **Live Governance Freshness Verification**:
  * `python3 tools/verify_requirement_governance.py --base-ref sprint/2027-01-01_03_Nacht --check-release-freshness` -> `PASS` (`0` active stale dossiers; skipped shipped `V5.0.0`).
  * `python3 tools/verify_requirement_governance.py --base-ref sprint/2027-01-01_03_Nacht --check-release-freshness V5.0.0` -> `WARNING` reporting exact age (`11.5d > 7d`) and commit lag across all 3 artifacts (including `management_release_approval.md` per-field `.json` SHA fallback).
* **On-Device / Emulator Check**: `N/A — 0 app/src/** or UI changes`. **Localization Parity**: `N/A — 0 strings*.xml changes`.
* **Automated Gate & Evidence Bundle**: `docs/engineering/test_evidence/tickets/ATT-11011/` (`evidence_summary.json`, `python_junit_summary.json`, SHA-256 `manifest.json`).

---

## 3. Target LoC Budgets & `Rule 8.10` Compliance (`0` New `tools/*.py`)
| File | Baseline LoC | Actual LoC | Plan Budget | Status |
| :--- | ---: | ---: | ---: | :---: |
| `tools/_governance/tripwires_and_sys.py` | 819 | 1,024 | `<= 1,030` | PASS |
| `tools/_governance/cli.py` | 973 | 1,007 | `<= 1,015` | PASS |
| `tools/verify_requirement_governance.py` | 808 | 817 | `<= 825` | PASS |
| `tools/baseline_manager.py` | 4,719 | 4,738 | `<= 4,765` | PASS |
| `tools/generate_release_verification_summary.py` | 1,294 | 1,325 | `<= 1,330` | PASS |
| `tools/_jira/weekly_pillars_tail.py` | 1,094 | 1,172 | `<= 1,210` | PASS |
| `tools/jira_util.py` | 1,592 | 1,593 | `<= 1,605` | PASS |
| `tools/test_verify_requirement_governance.py` | 10,857 | 10,975 | `<= 11,010` | PASS |
| `tools/test_baseline_manager.py` | 3,561 | 3,617 | `<= 3,660` | PASS |
| `tools/test_generate_release_verification_summary.py` | 1,163 | 1,242 | `<= 1,245` | PASS |
| `tools/test_jira_util.py` | 7,202 | 7,275 | `<= 7,315` | PASS |
| `tools/test_jira_accounts.py` | 7,122 | 7,125 | `<= 7,135` | PASS |

---

## 4. Stage 6 Bounce 1/5 Remediation
* **Finding 1 (`tools/_jira/weekly_pillars_tail.py:1123`)**: Replaced nonexistent `--tag {primary_tag}` with `python3 device_testing/run_sys4_apk_integration.py --release-copy docs/releases/{primary_tag}/system_integration_results.json`; asserted exact `--release-copy` flag (and absence of `run_sys4_apk_integration.py --tag`) in `tools/test_jira_util.py`.
* **Finding 2 (`tools/_governance/tripwires_and_sys.py`)**: Explicit unresolvable `target_ref` / `--base-ref` now fails closed (`target_ref_error`, `sha_status="UNRESOLVED_TARGET_REF"`, `stale=True`, `ERROR:` exit `1`); covered by synthetic tempdir + CLI test in `tools/test_verify_requirement_governance.py`.
* **Finding 3 (`tools/test_generate_release_verification_summary.py`)**: Extended `TestATT11011NonJunitFailWording` with end-to-end `generate_release_verification_summary()` -> `render_markdown_summary()` assertions confirming `all_passed=False`, `| 12923/12923 passed (0 failed) | [ FAIL ] |` (`unit_gate="FAIL"`), and rendered non-JUnit deviation wording (`TST-PRO-200.4`).
