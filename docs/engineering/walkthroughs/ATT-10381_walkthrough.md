# Stage 5: Verification Walkthrough — ATT-10381

**Ticket**: `ATT-10381` (`5 SP`, `Verbesserung`, `tier-a`) | **Epic**: `ATT-232` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-11_01_Früh` | **Branch**: `feature/ATT-10381` | **Gate 3**: `ATT-10443` (`GATE_PASSED`)  
**Traceability**: `REQ-PRO-163` (`REQ-PRO-163.1`–`.4`) `[Verified]` <-> `TST-PRO-163` (`TST-PRO-163.1`–`.4`) `[Verified]`  
**Machine Evidence Bundle**: `docs/engineering/test_evidence/tickets/ATT-10381/` (`evidence_summary.json`, `manifest.json`)

---

## 1. Summary of Changes (`0` new `tools/*.py` per `Rule 8.10`; `tools/jira_util.py` & `app/src/main/` untouched)
* **`tools/baseline_manager.py` (`2,614 -> 3,192 <= 3,200` LoC)**:
  * Added `prepare-release-approval` and `record-release-approval` CLI subcommands backed by pure/injectable helpers (`_resolve_release_dossier_dir`, `_resolve_strict_commit_sha`, `_evaluate_candidate_governance`, `_validate_approver_and_rationale`, `_classify_open_scope_tickets`, `_collect_included_acceptance_with_sp`, `_rank_cutline_at_top_strict`, `inspect_release_approval_gates`, `render_release_approval_markdown`, `prepare_release_approval`, `record_release_approval`).
  * **Candidate-SHA & Hard Gates**: Enforces fail-closed `git rev-parse --verify <ref>^{commit}`, single-segment path-traversal safety co-located via `normalize_release_tag` (`docs/releases/<dossier_tag>/`), `check-release-acceptance` with custom `customfield_10016` Story Points fetcher (leaving `tools/jira_util.py` untouched), candidate-SHA `verify_requirement_governance.py` inside a clean temporary detached worktree (`try/finally` removed) whenever `target_sha != HEAD` or dirty, optional `--require-sys5` / `--require-verification-summary` pre-tag hard blocks, and human-only `--approver` (`_is_human_approver` + blocklist) + non-placeholder `>= 15`-char `--rationale` (`TEXT` or `@FILE`).
  * **Waivable Residual Risks, `447` Continuity & Two-Phase Jira Truthfulness**: Snapshots open unmerged tickets across `447`/`453`/`454`/Active `Schicht` (excl. `<target_ref>`)/Product Backlog strictly above exact `--cutline-key` (`ATT-5314`, never dumping `V5.1+` when absent) grouped by queue/severity/priority/tier plus overdue 4-pillar weekly timers and open PO review deviations; leaves `447`/`453`/`454` 100% untouched; pre-flight guards `--advance-cutline` is in Product Backlog (`sprint is EMPTY`); executes strict error-raising `PUT /rest/agile/1.0/issue/rank` + deduplicated `add_comment` inside `except (Exception, SystemExit)` with two-phase atomic `.md`/`.json` rewrites.
* **Release Governance Documentation & Contract Parity**:
  * Updated `.agents/skills/release-manager/SKILL.md` (`417/465`), `docs/management/release_plan.md` (`v2.1.0`, `154/175`), `docs/management/cm_plan.md` (`v1.2.7`, `151/165`), `docs/releases/README.md` (`86/95`), and `docs/releases/TEMPLATE.md` (`61/75`).
* **Offline Unit Tests**: Added `TestSpl2ManagementReleaseApproval` (`@tst("TST-PRO-163.1"`–`.4")`) in `tools/test_baseline_manager.py` (`2,100/2,350` LoC).
* **Stage 6 Bounce 1/5 Healing**: (1) Computed `gate_failures` unconditionally in `record_release_approval()` so `hard_gates.all_required_passed` and `hard_gates.hard_failures` are truthful on `REJECTED` as well as `APPROVED`; (2) guarded `backlog_above_cutline` with `sp_obj is None and cutline_in_backlog` so non-protected future sprints and in-sprint cut-line markers never pollute Product Backlog slicing; (3) preserved `"error": msg` + `"hard_failures"` in `record-release-approval --json` failure output and validated explicit `--from-ref` via `_resolve_strict_commit_sha`.

---

## 2. Targeted Verification & Machine Evidence Scope (`Rule 7.5`, `Rule 8.4`)
* **Emulator / UI Scope**: `N/A — Non-UI Python tooling & release governance docs only (0 app/src/main/ or UI string changes)`.
* **Executed Verification Suites** *(targeted Tier 1 + contract verification; not full Android `testDebugUnitTest`)*:

| Suite / Check | Scope | Result | Linked Spec |
| :--- | :--- | :---: | :---: |
| `python3 -m unittest -v tools/test_baseline_manager.py tools/test_doc_and_system_contracts.py tools/test_jira_accounts.py` | SPL.2 approval unit tests, migrated `ReleaseManagerSystemEvidenceContractTest`, Jira skill contracts | **PASS (`190/190`, `0` fail/err)** | `TST-PRO-163.1`–`.4` |
| `./gradlew :app:testDebugUnitTest --rerun --tests "com.atrainingtracker.trainingtracker.build.ReleaseCiAndLintConfigContractTest"` | CM Plan, `release-manager/SKILL.md`, `docs/releases/README.md`, Phase 7 & baseline contracts | **PASS (`38/38`, `0` fail/err)** | `TST-PRO-163.4` |
| `python3 tools/verify_skills.py` | All 12 Antigravity skills + required templates | **PASS (`12/12`)** | `TST-PRO-163.4` |
| `python3 tools/verify_requirement_governance.py --check-req-quality --base-ref sprint/2026-12-11_01_Früh` | Full living-doc parity, Q1–Q5 req quality, work-product headers, SYS<->SWE traceability | **PASS (`exit 0`)** | `REQ-PRO-163` |
| `python3 tools/auto_gate.py --ticket ATT-10381 --tier tier-a --base-ref sprint/2026-12-11_01_Früh --write-bundle --advance-jira` | Machine-generated SHA-256 evidence bundle & Jira Stage 6 handoff | **PASS** (`docs/engineering/test_evidence/tickets/ATT-10381/`) | `TST-PRO-163` |

---

## 3. Acceptance Criteria Verification & Invariants
| Criterion | Verification Evidence | Verdict |
| :--- | :--- | :---: |
| **AC1 (Candidate-SHA & Hard Gates)** | `test_tst_pro_163_1_*` proves closed `<TARGET_REF>` passes `check-release-acceptance` (`accepted_sp=5.0`) + detached-worktree governance while `develop` `HEAD` holds unaccepted commit; `test_tst_pro_163_2_*` proves non-`Erledigt` in `<TARGET_REF>`, failed governance, missing `SYS.5`/`verification_summary`, non-human approver, and placeholder rationale hard-block (`exit 1`, `0` files written). | **MET** |
| **AC2 (Waivers, `447` Continuity & Cut-Line)** | `test_tst_pro_163_2_*` & `test_tst_pro_163_3_*` verify co-located `docs/releases/V5.0.0/management_release_approval.{md,json}`, full Deferred Known Issues + overdue timer snapshot, `0` mutations on `447`/`453`/`454`, strict `ATT-5314` backlog ranking, deduplicated commenting, and truthful two-phase failure rewrites. | **MET** |
| **AC3 (Governance & Contracts)** | `190/190` Python tests + `38/38` `ReleaseCiAndLintConfigContractTest` + `12/12` `verify_skills.py` + `verify_requirement_governance.py` `exit 0` + `0` new `tools/*.py` (`Rule 8.10`). | **MET** |
