# Stage 1: Problem Domain & Root Cause Analysis — ATT-10381

**Ticket**: `ATT-10381` (`5 SP`, `Verbesserung`, `tier-a`) | **Epic**: `ATT-232` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-11_01_Früh` | **Branch**: `feature/ATT-10381` | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-11

---

## 1. Problem Domain, Gap Analysis & Codebase Audit
Under continuous 3-`Schicht` autonomous delivery (`Rule 2.2`, `Rule 3.5`), 3-day Dual-Vendor Code Reviews (`ATT-10089`), weekly audits, and PO sessions continuously enqueue defects into `Vom PO Freigegeben` (`447`) and Product Backlog (`66` open tickets / `186 SP` in `447` + `13` above `ATT-5314` on `2026-12-09` despite burning `167` tickets / `440 SP` in 21 `Schichten`, satisfying `Rule 8.10` Measured-Problem Gate). Four concrete release-governance gaps exist:

| Gap | Verified Codebase Location | Concrete Impact |
| :--- | :--- | :--- |
| **1. `develop` `HEAD` Coupling** | `.agents/skills/release-manager/SKILL.md:79-113`; `docs/management/cm_plan.md:62` | Phase 1 assumes `git checkout develop` + `check-release-acceptance --to-ref HEAD` + `git flow release start`, forcing a `Schicht` freeze because newer `Final Review (Human)` commits land every 7–10 h. |
| **2. No Hard vs. Waivable Gate Split** | `docs/management/release_plan.md:132-140`; `release-manager/SKILL.md:95-100` | `release_plan.md` §6.1 demands *"Zero open issues with Priority Critical or High in V5.0.0 scope"* and Phase 1 hard-blocks on `< 3`/`< 5` d weekly timers with no formal ASPICE `SPL.2` / `SUP.9` CCB waiver record. |
| **3. Missing Two-Step Approval CLI** | `tools/baseline_manager.py:2297-2614` | Exposes `tag`, `manifest`, `check-release-acceptance`, `stage-beta-bundle`, etc., but lacks `prepare-release-approval` / `record-release-approval` to snapshot Deferred Known Issues and emit `management_release_approval.{md,json}`. |
| **4. No Cut-Line Advancement & `447` Preservation** | `tools/method_scorecard.py:1368-1533`; `tools/jira_util.py:3976-4016` | After cutting `V5.0.0`, no automated workflow advances `-- Release V5.0.0 --` (`ATT-5314`) while leaving `Vom PO Freigegeben` (`447`) 100% intact for ongoing `V5.0.1`/`V5.1.0` `Schichten`. |

---

## 2. Independent Peer Review & Verification (4-Augen-Prinzip — Rules 69 & 70)
1. **Contract Test Location Correction**: The ticket cites `ReleaseManagerSystemEvidenceContractTest.kt`, which was migrated in `7b225dee` (`ATT-8136`) to `tools/test_doc_and_system_contracts.py::TestSystemAndReleaseDocContracts.test_release_manager_system_evidence_contracts` (L287–310), complemented by `app/src/test/java/com/atrainingtracker/trainingtracker/build/ReleaseCiAndLintConfigContractTest.kt` (L697–760, L1116–1153, L1334–1358) and `tools/test_jira_accounts.py` (L4498–4503). All marker invariants across all three suites MUST be preserved.
2. **`ATT-5314` Dual Role Verified Live**: `jira_util.py show ATT-5314` confirms `ATT-5314` (`-- Release V5.0.0 --`, `Zu erledigen`) is both the authoritative backlog cut-line marker (`method_scorecard.parse_release_scope_from_issues`) and the V5.0.0 `ATT-170` release checklist ticket. Ranking `ATT-5314` at top of Product Backlog (`rank_at_top_of_backlog`) moves all remaining open Product Backlog items below `-- Release V5.0.0 --` (`0` left above) while keeping `447` untouched and deduplicating comments when `--release-ticket == --advance-cutline`.
3. **DRY Reuse of Authoritative Helpers (`coding_standards.md` §1.1)**: `jira_util.check_release_acceptance(from_ref, to_ref)` already accepts arbitrary candidate `<TARGET_REF>` and ignores ceremony retros + `ATT-232`; `generate_release_verification_summary.collect_sys5_summary()`, `check_release_gate()`, and `normalize_release_tag()` already validate `SYS.5` and `verification_summary.md`; `po_weekly_session.collect_open_review_deviations()` and `jira_util.is_weekly_*_overdue()` already compute deviations/timers; `baseline_manager._resolve_governance_status()` already runs `verify_requirement_governance.py`.
4. **Non-Empty Rationale & Anti-Fabrication Guard**: `record-release-approval` MUST reject blank, placeholder-token (`_APPROVAL_RATIONALE_PLACEHOLDER_RE`, angle/bracket stubs), or `< 15`-char rationales, reject non-`APPROVED`/`REJECTED` decisions, and never fabricate PO approval during `prepare-release-approval`.

---

## 3. Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: New `REQ-PRO-*` (reserved in Stage 2) refining `REQ-PRO-072` (`release-manager/SKILL.md`, `docs/releases/`), `REQ-PRO-119` (`tools/baseline_manager.py`, `docs/management/cm_plan.md`), and `REQ-PRO-142.1` (`check-release-acceptance`, `develop` vs. `release/*`).
2. **Historical Origin & Commit Trace**: `bf31bead` (`ATT-6169`) & `1750ab64` (`ATT-8157`, `REQ-PRO-072`/`REQ-PRO-112`) established mandatory `SYS.5` + `verification_summary.md` gating; `ATT-8163` (`REQ-PRO-119`) introduced `baseline_manager.py` immutable tags & manifests; `ATT-9516` (`REQ-PRO-142.1`) separated unreleased `develop` from `Erledigt`-only `release/*`; `ATT-9524` (`docs/management/release_plan.md` v2.0.0) formalized `ATT-5314` cut-line governance.
3. **Root Reason for Existing Formulation**: Prevent unaccepted `Final Review (Human)` commits, missing `SYS.5` physical `Pixel 10` evidence, or unverified test suites from silently entering production `master` / `V*` releases.
4. **Preservation of Core Invariants**: Every product commit inside `<LAST_RELEASE_TAG>..<TARGET_REF>` remains strictly non-waivably `Erledigt`; `SYS.5` PO attestation, `verification_summary.md` gate, and `verify_requirement_governance.py` parity remain non-waivable hard blocks; `447` (`Vom PO Freigegeben`), `453`, and `454` are never mutated; `Rule 8.10` (`0` new `tools/*.py`, `0` new `docs/engineering/*` categories) is strictly preserved.

---

## 4. Scope Bounding & Complexity Assessment (`ATT-1250`, `REQ-PRO-029`)
* **In Scope (`5 SP`, `tier-a`, no split needed)**: (1) `prepare-release-approval` & `record-release-approval` subcommands + reusable pure functions in `tools/baseline_manager.py`; (2) `docs/releases/<SANITIZED_RELEASE_TAG>/management_release_approval.{md,json}` artifact schema; (3) `--advance-cutline` (`ATT-5314`) + `--release-ticket` Jira commenting without touching `447`; (4) doc sync in `release-manager/SKILL.md`, `release_plan.md`, `cm_plan.md`, `docs/releases/README.md`, `docs/releases/TEMPLATE.md`; (5) offline unit tests in `tools/test_baseline_manager.py` and living `REQ-PRO-*`/`TST-PRO-*` specs.
* **Out of Scope**: `app/src/main/` code or UI string changes (`0` strings), creating new `tools/*.py` scripts, modifying `Vom PO Freigegeben` (`447`) tickets, or executing an actual `V5.0.0` production release tag.

---

## Change-Request Impact Analysis
* **Affected Requirements**: Adds net-new `[Planned]` `REQ-PRO-*` & `TST-PRO-*` in `docs/requirements/req_process_stability_part3.md` / `docs/tests/tst_process_stability_part2.md` refining `REQ-PRO-072`, `REQ-PRO-119`, and `REQ-PRO-142.1`. **SYS.2/SYS.3 Impact (`REQ-PRO-131.4`)**: Zero external hardware, RF, manifest, FGS, or cloud API changes (`Derived (SW-only)` process governance).
* **Affected Architecture Elements**: `tools/baseline_manager.py` (extended in-place; zero new `tools/*.py`), `.agents/skills/release-manager/SKILL.md`, `docs/management/release_plan.md`, `docs/management/cm_plan.md`, `docs/releases/README.md`, `docs/releases/TEMPLATE.md`.
* **Verification Impact & Test Surface**: Extended `tools/test_baseline_manager.py` (`@tst`-linked offline tests using temp git repos & mocked Jira/governance seams); regression across `tools/test_doc_and_system_contracts.py`, `tools/test_jira_accounts.py`, `ReleaseCiAndLintConfigContractTest`, `tools/verify_skills.py`, and `tools/verify_requirement_governance.py`.
* **Risk Assessment & Invariants**: **HIGH (`tier-a`)** — release-gating logic could accidentally weaken `Erledigt`-only or `SYS.5` hard blocks, mutate `447`, or break contract assertions on `SKILL.md`/`cm_plan.md`. Mitigated by fail-closed hard-gate checks, explicit unit tests for rejection & `447` non-mutation, and Gate 3 Code Lock (`Rule 4.1`).
