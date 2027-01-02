# Stage 3 Implementation Plan: ATT-11011 — Release Dossier Freshness Guard (`> 7d` / Lagging SHA) & Non-JUnit `FAIL` Wording Fix

**Ticket**: [ATT-11011](https://rainerblind.atlassian.net/browse/ATT-11011) | **Parent Epic**: [ATT-232](https://rainerblind.atlassian.net/browse/ATT-232) (Process) | **Target Release**: `V5.0.1` | **Risk Tier**: `tier-a`  
**Requirements**: `REQ-PRO-200` (`.1`–`.4`) | **Tests**: `TST-PRO-200` (`.1`–`.4`) | **Code Lock**: Active (`0` edits in `tools/` or `app/src/`)  
**Author**: AI Agent 1 (Lane 2 Author) | **Date**: 2027-01-02

---

## 1. Architectural Design & File-by-File Blueprint (`REQ-PRO-200.1`–`.4`)
* **1A. Shared Stdlib Freshness Evaluator & Governance CLI (`REQ-PRO-200.1`, `tools/_governance/tripwires_and_sys.py`, `tools/_governance/cli.py`, `tools/verify_requirement_governance.py`)**:
  * In `tools/_governance/tripwires_and_sys.py`, define `DEFAULT_RELEASE_DOSSIER_MAX_AGE_DAYS = 7.0`, `check_release_dossier_freshness(repo_root=None, release_tag=None, target_ref=None, max_age_days=7.0, now=None, include_released=False)`, and `verify_release_dossier_freshness(..., fail_on_stale=False)`:
    1. **Dossier Discovery & Shipped-Tag Exemption**: Scan `docs/releases/V*` (`^V\d+\.\d+`), or normalize explicit `release_tag` (`V<ver>__<vc> -> V<ver>` unless raw dir exists). Check `git tag -l <tag> <tag>__*` (`timeout=15`); skip already-tagged shipped releases (`is_released=True`, e.g. `V5.0.0`) when `release_tag is None and not include_released`.
    2. **Artifact Parsing (3 Tracked Files)**:
       * `system_integration_results.json`: JSON `timestamp_utc` / `timestamp` and `git_commit`.
       * `verification_summary.md`: `**Generation Timestamp**:` (`YYYY-MM-DD HH:MM:SS UTC` or ISO-8601) and `**Baseline Commit**: \`<hex>\``.
       * `management_release_approval.md` (with companion `management_release_approval.json` fallback): `Recorded (UTC / Local)` / `recorded_at_utc` and `Candidate Target Ref` `-> \`<hex>\`` / `target_commit_sha`.
    3. **Age & SHA-Lag Evaluation**: Normalize timestamps to UTC (`age_days = (now_utc - ts_utc).total_seconds() / 86400.0`; stale when `age_days > max_age_days` or unparseable). Resolve `target_sha` (`target_ref` or `develop` if present else `HEAD`); treat `artifact_sha` as SHA-current if `>= 7`-char prefix-match OR ancestor of `target_sha` whose `git diff --name-only <artifact_sha>..<target_sha>` touches exclusively `docs/releases/` (`non_release_files_changed == 0`); otherwise mark `sha_lagging=True` (`commits_behind` or `diverged`). Treat missing `management_release_approval.md` neutrally (`status="missing"`, non-stale pre-preview); flag missing `system_integration_results.json` or `verification_summary.md` on active dossiers.
    4. **Governance Wiring**: Re-export `DEFAULT_RELEASE_DOSSIER_MAX_AGE_DAYS`, `check_release_dossier_freshness`, `verify_release_dossier_freshness` in `tools/verify_requirement_governance.py`; call `verify_release_dossier_freshness(repo_root=repo_root, fail_on_stale=False)` in `verify_governance()` (advisory `WARNING:`, exit `0`); add `--check-release-freshness [TAG]`, `--max-dossier-age-days` (`float`, default `7.0`), `--fail-on-stale-dossier`, and `"Release Dossier Freshness (ATT-11011)"` classification in `tools/_governance/cli.py`.
* **1B. `prepare-release-approval` Freshness Surface (`REQ-PRO-200.2`, `tools/baseline_manager.py`)**:
  * In `inspect_release_approval_gates()`: accept optional `max_dossier_age_days=7.0`, `dossier_freshness_checker=None`, `freshness_now=None`; call `verify_requirement_governance.check_release_dossier_freshness(..., release_tag=dir_info["dossier_tag"], target_ref=target_sha, max_age_days=max_dossier_age_days, now=freshness_now, include_released=True)` and attach `payload["dossier_freshness"]`.
  * In `render_release_approval_markdown()`: emit a concise `Release Dossier Freshness` row/summary highlighting `FRESH` vs. `STALE` (`> 7d` / lagging SHA) per artifact; wire `--max-dossier-age-days` on `prepare-release-approval` CLI without blocking preview generation or mutating Jira.
* **1C. `ensure-weekly-reviews` Auto-Refresh Trigger (`REQ-PRO-200.3`, `tools/_jira/weekly_pillars_tail.py`, `tools/jira_util.py`)**:
  * Add `ensure_weekly_release_dossier_refresh_ticket(role="coordinator", force=False, repo_root=None, max_age_days=7.0, now=None, freshness_checker=None)` scanning unreleased dossiers via the shared evaluator (`include_released=False`); return `None` (`0` Jira API calls) when none are stale and `not force`; otherwise deduplicate open `ATT-232` issues (`labels = "release-dossier-refresh" OR summary ~ "Refresh stale release dossier"`) or create one `Verbesserung` ticket (`tier-b`, `2.0 SP`, `add_to_sprint=False`, `rank_top=True`) detailing stale artifacts/ages/SHA lag and the 3-step refresh runbook. Re-export on `tools/jira_util.py` and dispatch in `ensure_weekly_reviews()` under key `"release_dossier_refresh"`.
* **1D. Non-JUnit `FAIL` Wording Fix (`REQ-PRO-200.4`, `tools/generate_release_verification_summary.py`)**:
  * In `collect_unit_test_summary()` (`L253-282`): extract non-JUnit failure causes from committed JSON (`lint_status == "FAIL"`, `lint_errors > 0`, `coverage.critical_floors_status == "FAIL"`, instrumented test failures); split `elif (failures + errors) > 0:` (unchanged `"Unit test failures: N test(s) failed out of M executed."`) from `elif json_overall_failed:` (emitting `"Committed test evidence reported overall_result='FAIL' despite 0 JUnit failures ({passed_tests}/{total_tests} unit tests passed) in {rel_path}{cause_suffix}."`), keeping `unit_gate = "FAIL"`.
* **1E. Unit Tests (`Rule 8.10.3` Synthetic Tempdirs Only, `TST-PRO-200.1`–`.4`)**:
  * Extend `tools/test_verify_requirement_governance.py` (`TestATT11011ReleaseDossierFreshness`), `tools/test_baseline_manager.py` (`TestATT11011PrepareReleaseApprovalFreshness`), `tools/test_jira_util.py` (`TestATT11011WeeklyReleaseDossierRefresh`), `tools/test_jira_accounts.py` (`L1928` 9-pillar assertion), and `tools/test_generate_release_verification_summary.py` (`TestATT11011NonJunitFailWording`). **UI Consistency**: `N/A — 0 UI/string changes`.

---

## 2. Target LoC Budgets (`REQ-PRO-129.2`, `REQ-PRO-188`, `Rule 8.10.2`–`.3`)
*Zero `app/src/**` edits; zero `values*/strings*.xml` edits; zero net-new `tools/*.py` scripts (`+0`); zero silent `except: pass`; synthetic tempdirs only.*
* `tools/_governance/tripwires_and_sys.py`: `819` $\rightarrow$ `<= 1,030` LoC (`<= 1,500` submodule ceiling).
* `tools/_governance/cli.py`: `973` $\rightarrow$ `<= 1,015` LoC (`<= 1,500` submodule ceiling).
* `tools/verify_requirement_governance.py`: `808` $\rightarrow$ `<= 825` LoC (`<= 2,500` facade ceiling).
* `tools/baseline_manager.py`: `4,719` $\rightarrow$ `<= 4,765` LoC (`<= +46` LoC).
* `tools/_jira/weekly_pillars_tail.py`: `1,094` $\rightarrow$ `<= 1,210` LoC (`<= 1,500` submodule ceiling).
* `tools/jira_util.py`: `1,592` $\rightarrow$ `<= 1,605` LoC (`<= 4,500` facade ceiling).
* `tools/generate_release_verification_summary.py`: `1,294` $\rightarrow$ `<= 1,330` LoC (`<= 1,500` ceiling).
* `tools/test_verify_requirement_governance.py`: `10,857` $\rightarrow$ `<= 11,010` LoC (`<= +153` LoC).
* `tools/test_baseline_manager.py`: `3,561` $\rightarrow$ `<= 3,660` LoC (`<= +99` LoC).
* `tools/test_jira_util.py`: `7,202` $\rightarrow$ `<= 7,315` LoC (`<= +113` LoC).
* `tools/test_jira_accounts.py`: `7,122` $\rightarrow$ `<= 7,135` LoC (`<= +13` LoC).
* `tools/test_generate_release_verification_summary.py`: `1,163` $\rightarrow$ `<= 1,245` LoC (`<= +82` LoC).

---

## 3. Atomic Implementation Sequence (Stage 4 — Strictly Post-Gate-3 `PASS`)
1. **Step 0 (`Rule 4.1` Code Lock)**: Run `python3 tools/jira_util.py check-gate <IMPL_PLAN_SUBTASK_KEY>` (`GATE_PASSED`) before editing any `tools/` file.
2. **Step 1 (`REQ-PRO-200.1`)**: Implement `check_release_dossier_freshness()` + `verify_release_dossier_freshness()` in `tools/_governance/tripwires_and_sys.py`; re-export & wire advisory check in `tools/verify_requirement_governance.py`; add `--check-release-freshness` / `--max-dossier-age-days` / `--fail-on-stale-dossier` in `tools/_governance/cli.py`.
3. **Step 2 (`REQ-PRO-200.2` & `.4`)**: Wire `dossier_freshness` into `inspect_release_approval_gates()`, `prepare_release_approval()`, `render_release_approval_markdown()`, and CLI in `tools/baseline_manager.py`; fix non-JUnit `FAIL` deviation wording in `tools/generate_release_verification_summary.py`.
4. **Step 3 (`REQ-PRO-200.3`)**: Implement `ensure_weekly_release_dossier_refresh_ticket()` and wire `"release_dossier_refresh"` into `ensure_weekly_reviews()` in `tools/_jira/weekly_pillars_tail.py` + `tools/jira_util.py`.
5. **Step 4 (`TST-PRO-200.1`–`.4` & Stage 5 Verification)**: Add synthetic-tempdir tests across all 5 `tools/test_*.py` suites; run targeted suites + `verify_requirement_governance.py --base-ref sprint/2027-01-01_03_Nacht --check-release-freshness`; promote `REQ-PRO-200`/`TST-PRO-200` to `[Verified]`; author `docs/engineering/walkthroughs/ATT-11011_walkthrough.md`; run `auto_gate.py --ticket ATT-11011 --tier tier-a --base-ref sprint/2027-01-01_03_Nacht --write-bundle --advance-jira`.

---

## 4. Pre-Submission Architectural Self-Check (`ATT-10186`)
* **Invariants**: Stdlib-only `_governance/` evaluator; `<= 1,500`-LoC submodule ceiling & zero silent `except: pass` (`TST-PRO-188.1`); shipped tagged dossiers (`V5.0.0`) exempt in auto-scans; `docs/releases/`-only ancestor commits SHA-current; `prepare-release-approval` non-mutating; fail-closed `unit_gate="FAIL"` preserved; zero `app/src/**` edits; zero new `tools/*.py` scripts (`Rule 8.10.2`); synthetic tempdirs only (`Rule 8.10.3`).
* **Concurrency & File-I/O Ownership**: Pure synchronous read-only git/file inspection (`subprocess.run(..., timeout=15)`) with zero shared mutable global state, threads, or locks; Jira refresh-ticket creation uses existing `jira_util` JQL deduplication.
* **Failure & Rollback Behavior**: Unreadable/corrupt JSON or unparseable timestamps/SHAs degrade explicitly into `stale=True` diagnostics without uncaught tracebacks (`_log_swallowed_exception` on non-fatal helper errors); invalid `--max-dossier-age-days <= 0` rejected cleanly; all changes stay isolated on `feature/ATT-11011` until Stage 6 Cold Review `PASS`.
* **Explicit Test Contract & `@tst` Linkage (`TST-PRO-200.1`–`.4`)**:
  `python3 -m unittest tools/test_verify_requirement_governance.py tools/test_baseline_manager.py tools/test_generate_release_verification_summary.py tools/test_jira_util.py tools/test_jira_accounts.py && python3 tools/verify_requirement_governance.py --base-ref sprint/2027-01-01_03_Nacht --check-release-freshness`
