# Stage 1: Problem Domain & Root Cause Analysis — ATT-11011: Release Dossier Freshness Guard (`> 7d` / Lagging SHA) & Non-JUnit `FAIL` Wording Fix

**Ticket**: `ATT-11011` (`2 SP`, `Verbesserung`, `tier-a`) | **Epic**: `ATT-232` (Process) | **Target Release**: `V5.0.1`  
**Active Sprint**: `2027-01-01_03_Nacht` | **Branch**: `feature/ATT-11011` | **Author**: AI Agent 1 (Lane 2 Author) | **Date**: 2027-01-02

---

## 1. Domain Problem & Forensic Root Cause Analysis (`ATT-10796` / `ATT-10812` PO Follow-Up)
During PO Review of `ATT-10796` (`2026-KW52` PO Session `ATT-10812`), the `V5.0.0` release dossier (`docs/releases/V5.0.0/`) sat frozen for **23 days** ahead of GA because no control-plane check validates dossier freshness or triggers refresh tickets:
1. **No Freshness Guard Across Release & Governance Tooling**:
   * `tools/baseline_manager.py` (`inspect_release_approval_gates` L3368, `prepare_release_approval` L3485, `render_release_approval_markdown` L3420) inspects `sys_verification_record.md` and `verification_summary.md` pass/fail state, but never checks age (`> 7 days`) or commit-SHA lag against `--target-ref` across `system_integration_results.json`, `verification_summary.md`, and `management_release_approval.md`.
   * `tools/verify_requirement_governance.py` (`verify_governance` L557, `tools/_governance/cli.py`) verifies `sys_verification_record.md` Jira sync (`ATT-10792`) but performs zero freshness checks on active release dossiers.
   * `tools/_jira/weekly_pillars_tail.py` (`ensure_weekly_reviews` L1060) orchestrates 8 weekly pillars but never checks for stale unreleased release dossiers or opens a deduplicated refresh ticket.
2. **Misleading Non-JUnit `FAIL` Deviation Message (`tools/generate_release_verification_summary.py:279-282`)**:
   * `collect_unit_test_summary()` groups `(failures + errors) > 0 or json_overall_failed` into one branch emitting `"Unit test failures: {failures + errors} test(s) failed out of {total_tests} executed."`.
   * When committed weekly JSON reports `overall_result == "FAIL"` with `0` JUnit failures (e.g., `weekly_2026_KW52.json`: `12,923/12,923` unit tests passed, `FAIL` caused by lint/critical floors), it emits the nonsensical string `"Unit test failures: 0 test(s) failed out of 12923 executed."`.

---

## 2. Independent Peer Review & Verification (4-Augen-Prinzip — Rules 69 & 70)
Independent codebase audit against `sprint/2027-01-01_03_Nacht` uncovered **five critical architectural constraints**:
1. **Shipped Historical Releases (`V5.0.0`) Must Be Exempt From Auto-Scans**: `git tag -l "V5*"` confirms `V5.0.0` and `V5.0.0__277` are already tagged (`2026-12-29`), and `docs/releases/V5.0.0/system_integration_results.json` is already `12` days old (`2026-12-21`) and lags `develop`. Automatic scans (`verify_governance()`, `--check-release-freshness` with no tag, `ensure-weekly-reviews`) MUST skip any `docs/releases/<tag>/` whose immutable Git release tag (`refs/tags/<tag>` or `refs/tags/<tag>__*`) already exists; explicit targeting (`prepare-release-approval --release <TAG>` or `--check-release-freshness <TAG>`) still inspects that specific dossier on demand.
2. **`docs/releases/`-Only Commits Must Not Self-Invalidate SHA Freshness**: Committing a newly generated `verification_summary.md` advances `HEAD` 1 commit past `Baseline Commit`. Mirroring `_verify_commit_binding()` (`generate_release_verification_summary.py:1034`), an ancestor `artifact_sha` whose `git diff --name-only <artifact_sha>..<target_sha>` touches exclusively `docs/releases/` MUST evaluate as SHA-current; any non-`docs/releases/` change or non-ancestor/unparseable SHA evaluates as `LAGGING`.
3. **Submodule `<= 1,500` LoC Cap (`REQ-PRO-188` / `TST-PRO-188.1`)**: `tools/_governance/gate_and_audit_checks.py` is `1,468` LoC (`32` LoC headroom). Placing the shared stdlib freshness evaluator in `tools/_governance/tripwires_and_sys.py` (`819` LoC) and re-exporting from `tools/verify_requirement_governance.py` keeps DRY single-source-of-truth across all 3 consumers, zero new `tools/*.py` scripts (`Rule 8.10.2`), zero silent `except: pass`, and all submodules well below `1,500` LoC.
4. **Advisory Default Governance vs. Strict Opt-In & Pre-Preview `management_release_approval.md`**: Default `verify_governance()` runs per-ticket/Ceremony 2 and MUST emit advisory `WARNING:` (exit `0`) for stale unreleased dossiers so active development is not blocked mid-sprint; `--check-release-freshness --fail-on-stale-dossier` enforces strict `ERROR:` (exit `1`). In `prepare-release-approval`, absent `management_release_approval.md` is reported neutrally (`missing`, non-stale pre-preview), whereas stale `> 7d`/lagging-SHA artifacts or missing `verification_summary.md`/`system_integration_results.json` surface prominently.
5. **`ensure_weekly_reviews()` Contract & Non-JUnit Failure Causes**: `tools/test_jira_accounts.py:1928` asserts the exact dict returned by `ensure_weekly_reviews()`; adding `"release_dossier_refresh"` requires updating that test alongside new deduplication/fresh/stale unit tests. In `generate_release_verification_summary.py`, `management_release_approval.md` SHA/timestamp parsing should also fall back to companion `management_release_approval.json` (`target_commit_sha`, `recorded_at_utc`) for hand-finalized markdown headers.

---

## 3. Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Net-new `REQ-PRO-200` (`.1`–`.4`) & `TST-PRO-200` (`.1`–`.4`) refining `[Verified]` `REQ-PRO-074.3` (`generate_release_verification_summary.py`), `REQ-PRO-163.1` (`baseline_manager.py prepare-release-approval`), and `REQ-PRO-095`/`096`/`144`/`145`/`146` (`jira_util.py ensure-weekly-reviews`).
2. **Historical Origin & Commit Trace**: `ATT-10381` (`REQ-PRO-163.1`) introduced `prepare-release-approval`; `e87a7fee` (`ATT-10796`, `2026-12-21`) added committed weekly JSON fallback (`json_overall_failed`) in `generate_release_verification_summary.py`; `ATT-10792` added `verify_sys_verification_record_sync()`.
3. **Root Reason for Existing Formulation**: `ATT-10381` focused on hard-gate acceptance and deferred-scope cutlines, while `ATT-10796` added `or json_overall_failed` directly onto the existing JUnit-failure branch without separating zero-JUnit-failure wording.
4. **Preservation of Core Invariants**: Preserves fail-closed `unit_gate = "FAIL"` when `overall_result == "FAIL"`, preserves exact `"Unit test failures: N test(s) failed..."` wording when `failures + errors > 0`, keeps `prepare-release-approval` non-mutating preview-only, keeps `verify_requirement_governance.py` stdlib-only, preserves `Rule 8.10.2`/`8.10.3` (`0` new `tools/*.py` scripts, synthetic tempdirs only), and keeps shipped `V5.0.0` untouched/exempt.

---

## 4. Scope Bounding & Complexity Assessment (`ATT-1250`, `REQ-PRO-029`, `Rule 8.3`)
* **In Scope (`2 SP`, `tier-a`, no split)**: Shared stdlib freshness evaluator (`> 7d` / lagging SHA with `docs/releases/`-only tolerance and shipped-tag exemption) in `tools/_governance/tripwires_and_sys.py` + `tools/_governance/cli.py` + `tools/verify_requirement_governance.py`; `prepare-release-approval` integration in `tools/baseline_manager.py`; `ensure-weekly-reviews` refresh-ticket trigger in `tools/_jira/weekly_pillars_tail.py` + `tools/jira_util.py`; non-JUnit `FAIL` wording fix in `tools/generate_release_verification_summary.py`; synthetic-tempdir unit tests in `tools/test_*.py`.
* **Out of Scope**: Modifying historical `docs/releases/V5.0.0/*`, `app/src/**`, `values*/strings*.xml`, `.agents/**`, or creating net-new `tools/*.py` scripts.

---

## Change-Request Impact Analysis
* **Affected Requirements**: Reserves net-new `REQ-PRO-200` (`.1`–`.4`) in `docs/requirements/req_process_stability_part3.md` and `TST-PRO-200` (`.1`–`.4`) in `docs/tests/tst_process_stability_part3.md`, refining `REQ-PRO-074.3`, `REQ-PRO-163.1`, and `ensure-weekly-reviews`. **SYS.2/SYS.3 Impact (`REQ-PRO-131.4`)**: None — Python control-plane tooling & synthetic unit tests only; zero sensor, HAL, permission, cloud API, or `SYSREQ-*` changes.
* **Affected Architecture Elements**: `tools/_governance/tripwires_and_sys.py`, `tools/_governance/cli.py`, `tools/verify_requirement_governance.py`, `tools/baseline_manager.py`, `tools/generate_release_verification_summary.py`, `tools/_jira/weekly_pillars_tail.py`, `tools/jira_util.py`, plus existing `tools/test_*.py` suites (`0` new `tools/*.py` scripts; `docs/architecture.md` unchanged).
* **Verification Impact & Test Surface**: `tools/test_verify_requirement_governance.py`, `tools/test_baseline_manager.py`, `tools/test_generate_release_verification_summary.py`, `tools/test_jira_util.py`, `tools/test_jira_accounts.py`, and live `verify_requirement_governance.py --base-ref sprint/2027-01-01_03_Nacht --check-release-freshness`.
* **Risk Assessment & Invariants**: **HIGH (`tier-a`)** — modifies control-plane governance/release/Jira scripts (`Rule 8.3`). Mitigated by strict Gate 3 Code Lock (`Rule 4.1`), shipped-tag auto-scan exemption (`V5.0.0` safe), `docs/releases/`-only delta tolerance, `<= 1,500`-LoC submodule compliance, synthetic-tempdir tests (`Rule 8.10.3`), and Stage 6 independent Cold Review.
