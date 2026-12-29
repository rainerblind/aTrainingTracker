# Stage 3: Implementation Plan — ATT-10381 (Rev 1 — Gate 3 `ATT-10443` Hardening)

**Ticket**: `ATT-10381` (`5 SP`, `Verbesserung`, `tier-a`) | **Epic**: `ATT-232` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-11_01_Früh` | **Branch**: `feature/ATT-10381` | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-11  
**Traceability**: `REQ-PRO-163` (`.1`–`.4`) <-> `TST-PRO-163` (`.1`–`.4`) | **SWE.3 / `app/src/` Impact**: None (`0` new `tools/*.py` per `Rule 8.10`; `tools/jira_util.py` untouched)

---

## 1. Architecture, Exact CLI Signatures & Artifact Schema (`tools/baseline_manager.py`)
1. **CLI Signatures (extended in-place in `tools/baseline_manager.py`)**:
   * `python3 tools/baseline_manager.py prepare-release-approval --release <VERSION_OR_TAG> --target-ref <SHA_OR_TAG> [--from-ref <PREV_RELEASE_TAG>] [--cutline-key ATT-5314] [--out <PATH>] [--as coordinator] [--json]`
   * `python3 tools/baseline_manager.py record-release-approval --release <VERSION_OR_TAG> --target-ref <SHA_OR_TAG> --approver "<NAME>" --decision <APPROVED|REJECTED> --rationale "<TEXT_OR_@FILE>" [--from-ref <PREV_RELEASE_TAG>] [--cutline-key ATT-5314] [--release-ticket <KEY>] [--advance-cutline <MARKER_KEY>] [--require-sys5] [--require-verification-summary] [--out <PATH>] [--as coordinator] [--json]`
2. **Dossier Path Safety, Fail-Closed Ref Resolution & Candidate-SHA Hard Gates**:
   * **Release Tag & Path-Traversal Guard**: `_resolve_release_dossier_dir(release, repo_root)` validates single-segment safety (rejecting empty, `.`, `..`, `/`, `\`, and verifying `realpath` stays strictly under `docs/releases/`) and resolves canonical `<dossier_tag>` via `generate_release_verification_summary.normalize_release_tag(release, repo_root)` so `management_release_approval.{md,json}`, `sys_verification_record.md`, `verification_summary.md`, and `manifest.md` always co-locate in `docs/releases/<dossier_tag>/`.
   * **Fail-Closed `--target-ref`**: Explicitly runs `git rev-parse --verify <ref>^{commit}` and exits `1` on unknown/unresolvable refs in both subcommands.
   * **Strictly Non-Waivable Hard Gates (fail-closed `exit 1` before any disk write or Jira call)**:
     1. `release_acceptance` + `accepted_sp`: Calls `jira_util.check_release_acceptance(from_ref, to_ref=target_ref, issue_fetcher=_fetch_with_sp)` using a custom `issue_fetcher` in `baseline_manager.py` requesting `["summary", "status", "issuetype", "labels", "customfield_10016"]` in 50-key chunks (keeping `tools/jira_util.py` untouched) so `Erledigt`-only gating AND exact `included_scope.accepted_sp` come from one query.
     2. `governance_parity` on `<target_sha>`: `_evaluate_candidate_governance(repo_root, target_sha)` runs `verify_requirement_governance.py --base-ref <target_sha>` directly on `repo_root` ONLY when `HEAD == target_sha` and `git status --porcelain` is clean; otherwise attaches a temporary detached worktree (`git worktree add --detach <tmp> <target_sha>`, never creating `ANT-Android-SDKs` symlinks), runs `verify_requirement_governance.py --base-ref <target_sha>` inside `<tmp>`, and removes it unconditionally in `try/finally` (`git worktree remove --force` + `shutil.rmtree`); injectable seam for offline tests.
     3. `sys5_verification` & `verification_summary`: Always inspected via `collect_sys5_summary(repo_root, release)` and `check_release_gate(repo_root, release)`; hard-block (`exit 1`) when `--require-sys5` / `--require-verification-summary` are active (Phase 2.5/4), else transparently marked `PENDING`.
     4. **Human Approver & Rationale Integrity**: `--approver` delegates to `verify_requirement_governance._is_human_approver()` + case-insensitive blocklist (`agent1`/`agent2`/`coordinator`/`ai agent`/`gemini`/`claude`/`bot`/`qa`/`pending`/blank/placeholder tokens); `--rationale` (supports `@FILE`) requires `>= 15` chars with zero placeholder tokens; `prepare-release-approval` emits `PREVIEW ONLY — NOT APPROVED`.
3. **Waivable Residual Risks, Exact Jira v3 Query & Missing-Cutline Guard**:
   * **Open Issues Query**: `project = ATT AND issuetype not in subTaskIssueTypes() AND issuetype != Epic AND status != Erledigt ORDER BY rank ASC`, fields `["summary", "status", "issuetype", "priority", "labels", "customfield_10016", "customfield_10020", "customfield_10206"]`.
   * **Extraction & Partitioning**: Extracts `severity` from `severity-critical`/`severity-major`/`severity-minor` labels (else `"unspecified"`) and `tier` from `tier-a`/`tier-b`/`tier-c` labels or `customfield_10206` (else `"unclassified"`). Partitions into `447`, `453`, `454`, Active `Schicht` (excluding tickets in `<from_ref>..<target_ref>`), and Product Backlog ranked strictly above exact key `--cutline-key` (`ATT-5314`, skipping markers/retros). If `--cutline-key` is absent from open issues, records `cutline_found: false` + warning and NEVER dumps `V5.1+` backlog into `V5.0.0` Deferred Known Issues.
   * **Waivable Timers/Deviations**: `jira_util.is_weekly_{review,aspice_audit,emulator_sweep,full_test_suite}_overdue()`, `po_weekly_session.collect_open_review_deviations()`, and `_collect_latest_emulator_sweep_deviation()`.
4. **Strict Cut-Line Advancement (`447` Guard), Two-Phase Atomic Artifact Truthfulness & Schema**:
   * **Pre-Flight `--advance-cutline` Guard**: On `APPROVED`, validates `<MARKER_KEY>` exists in open issues with `sprint is EMPTY` (NOT in `447`/`453`/`454` per `Rule 9.1` tamper lock); exits `1` pre-write if missing or inside any sprint/queue. Zero sprint-move or `Erledigt` calls ever run.
   * **Two-Phase Atomic Write (`_atomic_write_text` + `_atomic_write_json`, `tmp.<pid>` + `os.replace`)**:
     - *Phase A*: Atomically writes `docs/releases/<dossier_tag>/management_release_approval.{md,json}` (`schema_version: "1.0"`, recording `release_tag`, `dossier_tag`, `target_commit_sha`, `included_scope`, `hard_gates`, `deferred_known_issues`, `waived_items`, `approver`, `rationale`, `recorded_at_utc`/`_local`) with truthful pre-Jira `jira_actions` (`cutline_advanced: false`, `commented_tickets: []`, `queue_447_mutated: false`).
     - *Phase B*: Inside `try ... except (Exception, SystemExit)`, runs strict `PUT /rest/agile/1.0/issue/rank` via `jira_util.jira_request` (raising on error — never calling silent-swallowing `rank_at_top_of_backlog()`, handling already-at-top cleanly) and deduplicated `jira_util.add_comment()` (`1` comment when `--release-ticket == --advance-cutline`, `2` when distinct; `REJECTED` never advances cut-line). Atomically rewrites `.md`/`.json` with verified post-Jira `jira_actions`; on any Jira failure, rewrites partial verified state and exits `1` naming the written artifact paths (never falsely recording `cutline_advanced: true`).
5. **Target File & Budget Summary (`0` `app/src/main/` changes; `0` new `tools/*.py`; `tools/jira_util.py` untouched)**:

| Target File | Action | Current -> Max LoC | Contract / Invariant Guard |
| :--- | :---: | :---: | :--- |
| `tools/baseline_manager.py` | Edit | `2,614 -> <= 3,200` | In-place (`Rule 8.10`); injectable seams for offline tests |
| `tools/test_baseline_manager.py` | Edit | `1,725 -> <= 2,350` | `@tst("TST-PRO-163.1".."TST-PRO-163.4")` offline unit tests |
| `.agents/skills/release-manager/SKILL.md` | Edit | `408 -> <= 465` | Candidate-SHA Phase 1 + SPL.2 gate; preserve all contract tokens |
| `docs/management/release_plan.md` | Edit | `149 -> <= 175` | `v2.0.1 -> v2.1.0`, preserve `Last-Approved-Baseline`/`Working-Tip-State` |
| `docs/management/cm_plan.md` | Edit | `150 -> <= 165` | `v1.2.6 -> v1.2.7`, preserve `REQ-STP-009`/`PRO-057`/`PRO-119`/`PRO-144` |
| `docs/releases/README.md` & `TEMPLATE.md` | Edit | `80/60 -> <= 95/75` | Document `management_release_approval.{md,json}`; preserve markers |

---

## 2. Concurrency, Failure/Rollback, Contract Preservation & Code Lock
* **Concurrency & Cleanup**: Synchronous single-process CLI; detached candidate worktrees always cleaned in `try/finally`; atomic `os.replace` writes prevent torn artifacts; pre-write hard-gate checks ensure `0` side effects on rejection.
* **Contract Preservation**: Preserves 100% of assertions in `tools/test_doc_and_system_contracts.py` (migrated `ReleaseManagerSystemEvidenceContractTest`), `ReleaseCiAndLintConfigContractTest.kt`, `tools/test_jira_accounts.py`, `tools/verify_skills.py`, and `tools/verify_requirement_governance.py`.
* **Strict Code Lock (`Rule 4.1`)**: Zero edits to `tools/`, `.agents/`, `docs/management/`, or `docs/releases/` until `python3 tools/jira_util.py check-gate ATT-10443` exits `0`.

---

## 3. Atomic Stage 4 Implementation & Verification Sequence
* **Step 0 — Gate 3 Check (`Rule 4.1`)**: Confirm `python3 tools/jira_util.py check-gate ATT-10443` exits `0`.
* **Step 1 — Implement SPL.2 Engine in `tools/baseline_manager.py` (`REQ-PRO-163.1`–`.3`)**: Add `_resolve_release_dossier_dir`, `_evaluate_candidate_governance` (detached worktree at `target_sha`), custom SP-fetching `issue_fetcher`, `_validate_approver_and_rationale` (`_is_human_approver`), `_classify_open_scope_tickets` (exact fields, severity/tier, missing-cutline guard), `_rank_cutline_at_top_strict` (`447`/`453`/`454` guard), two-phase atomic `prepare_release_approval` / `record_release_approval`, and CLI subcommands.
* **Step 2 — Synchronize Release Governance Docs (`REQ-PRO-163.4`)**: Update `release-manager/SKILL.md`, `release_plan.md`, `cm_plan.md`, `docs/releases/README.md`, and `docs/releases/TEMPLATE.md`.
* **Step 3 — Offline Unit Tests (`TST-PRO-163.1`–`.4`)**: Extend `tools/test_baseline_manager.py` covering candidate-SHA detached-worktree governance + `accepted_sp` sum, path-traversal & unknown `--target-ref` refusal, missing `--cutline-key` non-dump & in-sprint `--advance-cutline` refusal, `_is_human_approver` & placeholder rationale rejection, two-phase truthfulness on rank/comment `Exception`/`SystemExit`, `447` non-mutation, comment deduplication, `REJECTED` non-advancement, and doc contract parity.
* **Step 4 — Verification & Stage 5**: Run `python3 -m unittest tools/test_baseline_manager.py tools/test_doc_and_system_contracts.py tools/test_jira_accounts.py`, `./gradlew :app:testDebugUnitTest --rerun --tests "com.atrainingtracker.trainingtracker.build.ReleaseCiAndLintConfigContractTest"`, `tools/verify_skills.py`, `tools/verify_requirement_governance.py --check-req-quality`, `tools/auto_gate.py --ticket ATT-10381 --tier tier-a --write-bundle --advance-jira`, promote `REQ-PRO-163`/`TST-PRO-163` to `[Verified]`, and write `ATT-10381_walkthrough.md`.

---

## 4. Requirement-to-Step & Test Traceability Matrix
| Requirement | Plan Step(s) | Target File(s) | Test Case | `@tst` / Verification Suite(s) |
| :--- | :---: | :--- | :---: | :--- |
| `REQ-PRO-163.1` | Steps 1, 3 | `tools/baseline_manager.py` | `TST-PRO-163.1` | `tools/test_baseline_manager.py` (`@tst("TST-PRO-163.1")`) |
| `REQ-PRO-163.2` | Steps 1, 3 | `tools/baseline_manager.py` | `TST-PRO-163.2` | `tools/test_baseline_manager.py` (`@tst("TST-PRO-163.2")`) |
| `REQ-PRO-163.3` | Steps 1, 3 | `tools/baseline_manager.py` | `TST-PRO-163.3` | `tools/test_baseline_manager.py` (`@tst("TST-PRO-163.3")`) |
| `REQ-PRO-163.4` | Steps 2–4 | `release-manager/SKILL.md`, `release_plan.md`, `cm_plan.md`, `docs/releases/{README,TEMPLATE}.md` | `TST-PRO-163.4` | `test_baseline_manager.py`, `test_doc_and_system_contracts.py`, `test_jira_accounts.py`, `ReleaseCiAndLintConfigContractTest`, `verify_skills.py` |
