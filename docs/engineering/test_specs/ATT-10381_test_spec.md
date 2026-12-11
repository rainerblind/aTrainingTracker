# Stage 2: Requirement & Test Specification — ATT-10381

**Ticket**: `ATT-10381` (`5 SP`, `Verbesserung`, `tier-a`) | **Epic**: `ATT-232` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-11_01_Früh` | **Branch**: `feature/ATT-10381`  
**Requirement Mapping**: `REQ-PRO-163` (`REQ-PRO-163.1`–`.4`) | **Test Spec ID**: `TST-PRO-163` (`TST-PRO-163.1`–`.4`)  
**Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-11

---

## 1. Requirement Specification (`REQ-PRO-163`)

### 1.1 Attributes
* **Priority**: High | **Type**: Non-Functional | **Verification Method**: Unit / Review
* **Implementation**: `tools/baseline_manager.py`, `tools/test_baseline_manager.py`, `.agents/skills/release-manager/SKILL.md`, `docs/management/release_plan.md`, `docs/management/cm_plan.md`, `docs/releases/README.md`, `docs/releases/TEMPLATE.md`
* **Localization Parity**: `N/A - Python tooling, tests & governance docs only (0 UI strings)`

### 1.2 Normative Clauses (`ATT-9522` §5.14 `Q1`–`Q5` Compliant)
1. **Candidate-SHA Release Approval Preparation (`REQ-PRO-163.1`)**:
   * `tools/baseline_manager.py` SHALL provide `prepare-release-approval` (`--release`, `--target-ref`, `--from-ref`, `--cutline-key`, `--out`, `--json`, `--as`) failing closed on unresolvable `--target-ref` or unsafe release path segments, verifying `check-release-acceptance` (with `customfield_10016` Story Points) on `<from_ref>..<target_ref>`, evaluating `verify_requirement_governance.py` on `<target_sha>` (via a clean detached worktree when `target_sha != HEAD` or dirty), inspecting `sys_verification_record.md` and `verification_summary.md` in normalized `docs/releases/<dossier_tag>/`, inspecting waivable weekly 4-pillar timers and open PO review deviations, querying Jira for open unmerged tickets across `447`, `453`, `454`, Active `Schicht` (excluding tickets in `<target_ref>`), and Product Backlog above exact `--cutline-key` (`ATT-5314`; never dumping `V5.1+` backlog when missing) grouped by severity/priority/tier/queue, and emitting a deterministic Markdown + JSON preview without fabricating PO approval.
2. **Fail-Closed Signed Management Release Approval (`REQ-PRO-163.2`)**:
   * `tools/baseline_manager.py` SHALL provide `record-release-approval` (`--release`, `--target-ref`, `--from-ref`, `--approver`, `--decision`, `--rationale`, `--release-ticket`, `--advance-cutline`, `--require-sys5`, `--require-verification-summary`, `--cutline-key`, `--out`, `--json`, `--as`) refusing (`exit 1`, zero files written) whenever any non-waivable hard gate fails (unresolvable `--target-ref`, unsafe release path segment, non-`Erledigt` product commit inside `<from_ref>..<target_ref>`, failed candidate-SHA living-doc governance parity, missing/unapproved `SYS.5` record when `--require-sys5` is active, failing `verification_summary.md` when `--require-verification-summary` is active, non-human `--approver`, invalid `--decision`, or empty/placeholder/`< 15`-char rationale) and otherwise atomically writing `docs/releases/<dossier_tag>/management_release_approval.md` and `.json` with target SHA, included `Erledigt` count/SP, Deferred Known Issues snapshot table, waived timers/deviations, approver, UTC/local timestamps, and rationale.
3. **Non-Disruptive `447` Continuity, Strict Cut-Line Advancement & Two-Phase Jira Audit (`REQ-PRO-163.3`)**:
   * `record-release-approval` SHALL leave every ticket in `Vom PO Freigegeben` (`447`), `Bereit für PO Abnahme` (`453`), and `Bereit für PO Systemtest` (`454`) untouched so autonomous `Schichten` continue uninterrupted on `develop`, and on `APPROVED` guard that `--advance-cutline <MARKER_KEY>` (`ATT-5314`) exists in open Product Backlog (`sprint is EMPTY`, never in `447`/`453`/`454`), perform strict error-raising backlog ranking plus one deduplicated signed Management Release Approval & cut-line summary comment onto `--release-ticket` / `--advance-cutline` (catching `Exception`/`SystemExit` and updating `management_release_approval.{md,json}` via two-phase atomic rewrites without transitioning any parent ticket to `Erledigt`).
4. **Release Governance Docs & Contract Test Synchronization (`REQ-PRO-163.4`)**:
   * `.agents/skills/release-manager/SKILL.md`, `docs/management/release_plan.md`, `docs/management/cm_plan.md`, `docs/releases/README.md`, and `docs/releases/TEMPLATE.md` SHALL codify candidate-SHA `release/*` branching and the `SPL.2` Management Release Approval workflow with zero new `tools/*.py` files (`Rule 8.10`) while preserving every existing contract assertion in `tools/test_doc_and_system_contracts.py`, `ReleaseCiAndLintConfigContractTest.kt`, `tools/test_jira_accounts.py`, `tools/verify_skills.py`, and `tools/verify_requirement_governance.py`.

---

## 2. Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: New `REQ-PRO-163`, refining `REQ-PRO-072`, `REQ-PRO-119`, and `REQ-PRO-142.1`.
2. **Historical Origin & Commit Trace**: `bf31bead` (`ATT-6169`) & `1750ab64` (`ATT-8157`, `REQ-PRO-072`/`REQ-PRO-112`), `ATT-8163` (`REQ-PRO-119`), `ATT-9516` (`REQ-PRO-142.1`), `ATT-9524` (`release_plan.md` v2.0.0).
3. **Root Reason for Existing Formulation**: Block unaccepted `Final Review (Human)` commits, unverified `SYS.5` hardware claims, or failing verification summaries from reaching `master` / `V*` releases.
4. **Preservation of Core Invariants**: `Erledigt`-only commits inside `<LAST_RELEASE_TAG>..<TARGET_REF>`, `SYS.5` attestation, `verification_summary.md`, and living-doc parity remain strictly non-waivable; `447`/`453`/`454` stay untouched; zero new `tools/*.py` files (`Rule 8.10`).

---

## 3. Acceptance Criteria (Given-When-Then)
* **AC1 (Candidate-SHA & Hard Gates)**: *Given* `develop` `HEAD` has newer `Final Review (Human)` commits while `<TARGET_REF>` contains exclusively `Erledigt` commits, *When* `prepare-release-approval` / `record-release-approval` run against `--target-ref <TARGET_REF>`, *Then* `<TARGET_REF>` passes without pausing `develop`, whereas any non-`Erledigt` commit inside `<LAST_RELEASE_TAG>..<TARGET_REF>` exits `1`.
* **AC2 (Waivers, `447` Continuity & Cut-Line)**: *Given* open unmerged `Critical`/`Major`/`Minor` tickets in `447` + Backlog > `ATT-5314` and an overdue 3-day code-review timer, *When* `record-release-approval` runs with valid `--rationale` and `--advance-cutline ATT-5314`, *Then* `docs/releases/<TAG>/management_release_approval.{md,json}` captures all Deferred Known Issues + waivers, `447` stays untouched, `ATT-5314` ranks at top of Backlog, and Jira receives the signed audit comment.
* **AC3 (Governance & Contracts)**: *Given* updated tooling, docs, and living specs, *When* `test_baseline_manager.py`, `test_doc_and_system_contracts.py`, `test_jira_accounts.py`, `ReleaseCiAndLintConfigContractTest`, `verify_skills.py`, and `verify_requirement_governance.py` execute, *Then* all pass with `0` errors and `0` new `tools/*.py` files.

---

## 4. Test Specification & Traceability Matrix (`TST-PRO-163`)
| Test Case | Scope & Concrete Assertions | Target Test Suite(s) | Requirement | Status |
| :--- | :--- | :--- | :---: | :---: |
| `TST-PRO-163.1` | Candidate-SHA `<TARGET_REF>` acceptance + exact `accepted_sp` while `develop` `HEAD` has newer unaccepted commit; candidate-SHA detached-worktree governance check; unknown `--target-ref` & path-traversal refusal; open unmerged ticket grouping (`447`, `453`, `454`, Active `Schicht` excl. merged, Backlog > exact `ATT-5314` without dumping `V5.1+` when missing) by severity/priority/tier/queue; overdue weekly timers & PO deviations; zero fabricated approval | `tools/test_baseline_manager.py` | `REQ-PRO-163.1` | Planned |
| `TST-PRO-163.2` | Fail-closed `exit 1` (no files written) on non-`Erledigt` commit in `<from_ref>..<target_ref>`, failed candidate-SHA governance, missing/unapproved `SYS.5` (`--require-sys5`), failing `verification_summary.md` (`--require-verification-summary`), non-human `--approver`, invalid decision, or blank/placeholder/`<15`-char rationale; atomic co-located `docs/releases/<dossier_tag>/management_release_approval.{md,json}` (incl. `@FILE` rationale) | `tools/test_baseline_manager.py` | `REQ-PRO-163.2` | Planned |
| `TST-PRO-163.3` | Zero sprint mutation calls on `447`/`453`/`454` and zero `Erledigt` transitions; `--advance-cutline` fails closed if missing or in `447`/`453`/`454`; strict `PUT /rest/agile/1.0/issue/rank` + deduplicated commenting (`1` when equal, `2` when distinct); two-phase truthful artifact rewrite on rank/comment `Exception`/`SystemExit`; `REJECTED` never advances cut-line | `tools/test_baseline_manager.py` | `REQ-PRO-163.3` | Planned |
| `TST-PRO-163.4` | Doc parity in `release-manager/SKILL.md`, `release_plan.md`, `cm_plan.md`, `docs/releases/README.md`, `TEMPLATE.md`; `0` new `tools/*.py`; full pass of `test_doc_and_system_contracts.py`, `test_jira_accounts.py`, `ReleaseCiAndLintConfigContractTest`, `verify_skills.py`, `verify_requirement_governance.py` | `tools/test_baseline_manager.py`, `test_doc_and_system_contracts.py`, `ReleaseCiAndLintConfigContractTest` | `REQ-PRO-163.4` | Planned |
