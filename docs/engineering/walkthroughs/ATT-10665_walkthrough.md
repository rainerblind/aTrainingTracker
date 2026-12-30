# Stage 5 Verification Walkthrough: ATT-10665 — Async-First PO Governance, Explicit `PO_AWAY` Vacation Mode & Milestone-Scoped Baseline Stamping

**Ticket**: [ATT-10665](https://rainerblind.atlassian.net/browse/ATT-10665) | **Parent Epic**: [ATT-10406](https://rainerblind.atlassian.net/browse/ATT-10406) (Wave 1.3) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Gate 3 Subtask**: `ATT-11046` (`GATE_PASSED`) | **Requirements**: `REQ-PRO-190` (`.1`–`.4`) `[Verified]` | **Tests**: `TST-PRO-190` (`.1`–`.4`) `[Verified]`  
**Branch**: `feature/ATT-10665` (intact off `sprint/2026-12-30_01_Früh`) | **Author**: AI Agent 1 (Lane 3 Author) | **Date**: 2026-12-30

---

## 1. Summary of Implemented Changes (All 3 Gate 3 Advisories Incorporated)
1. **Async-First Weekly PO Oversight (`REQ-PRO-190.1`)**:
   * `tools/_governance/gate_and_audit_checks.py` (`collect_open_po_session_deviations`): accepts `async_active_weeks` and treats `ASYNC_ACTIVE` / `PLANNED_ABSENCE` rows as non-deviations while preserving `TST-PRO-141.3` alerts for uncovered `NOT_PERFORMED` / missing weeks.
   * `tools/po_weekly_session.py` (`record_async_po_oversight`, `ensure_weekly_session_truthfulness`, `generate_weekly_digest`): aligned truthfulness precedence strictly to `APPROVED > ASYNC_ACTIVE > PLANNED_ABSENCE > NOT_PERFORMED` (Advisory 1), blocked overwriting `APPROVED` with `ASYNC_ACTIVE`, and aligned digest Section 5 with `card['open_po_deviations']` when `--with-jira` is passed (Advisory 3).
   * `tools/method_scorecard.py` & `tools/sprint_metrics.py`: derive in-window `async_active_weeks` from `continuous_po_reviews.accepted_with_po_comment_count >= 1`, expose `sup10_oversight_active` / `sup10_oversight_mode` / `po_oversight_status`, and render `ASYNC_ACTIVE` / `PLANNED_ABSENCE` cleanly with zero `OPEN DEVIATION` noise.
2. **Explicit Append-Only `PO_AWAY` Planned Absence Mode (`REQ-PRO-190.2`)**:
   * `tools/_governance/work_products.py` (`verify_po_sessions_ledger`), `tools/_governance/gate_and_audit_checks.py` (`parse_po_absence_windows`, `is_iso_week_covered_by_po_away`), `tools/po_weekly_session.py` (`set_po_away_window`, `clear_po_away_window`, `get_active_po_absence`, `get_po_absence_for_iso_week`), and `tools/baseline_manager.py` (`po-away set|status|clear`): append-only `PLANNED_ABSENCE` / `PLANNED_ABSENCE_CLEARED` ledger events strictly forbidding non-null `approver`/`human_approved_trailer`/`baseline_sha`/`deviation`; early-return `clear` caps active `end_date` to `cleared_date - 1 day` preserving completed vacation weeks.
   * `tools/_jira/weekly_pillars_tail.py` (`ensure_weekly_po_session_ticket`) suppresses Monday PO-session routing when `PO_AWAY` is active (`force=False`); `tools/_jira/weekly_retro.py` (`post_schicht_handoff`) appends a truthful `PLANNED_ABSENCE` note (`<= 15` lines); `archive_po_acceptance` (`453`) & `pack_sprint` (`447`) remain 100% intact.
3. **Milestone-Scoped `Last-Approved-Baseline` Batch Stamping & Header Contract Parity (`REQ-PRO-190.3`)**:
   * `tools/_governance/work_products.py`, `tools/po_weekly_session.py`, and `tools/baseline_manager.py` (`stamp-baseline`): support `V<major>.<minor>.<patch>[-<pre>]` and `YYYY-KWww` anchors under unchanged fail-closed human-only authorization (`--confirm-human-po`, `_validate_human_po_authority`), bind `milestone` into `_po_session_row_signature()`, and preserve distinct weekly + milestone authentic anchors sharing the same `iso_week` in `load_authentic_po_sessions()` (Advisory 2).
   * Re-exported `is_valid_milestone_label`, `parse_po_absence_windows`, and `is_iso_week_covered_by_po_away` in `tools/verify_requirement_governance.py` (Advisory 3).
   * Fixed `tools/test_baseline_manager.py:2937` (`test_governance_skills_and_schichtbetrieb_streamlined_cadence_contracts`) to validate `docs/management/schichtbetrieb.md` headers structurally via `parse_work_product_header()` / `parse_last_approved_baseline()` / `parse_working_tip_state()`.
4. **Governing Rules & Management Docs Synchronization (`REQ-PRO-190.4`)**:
   * Updated `.agents/rules/aspice_governance.md` (`v1.0.62`), `docs/management/schichtbetrieb.md` (`v1.2.1`), and `docs/management/cm_plan.md` (`v1.2.8`) with valid `REQ-PRO-120` headers (`Working-Tip-State: Reviewed (delta since 5c891d1c)`), removed the pre-existing `3ba82c47` verbatim merge-duplicate `REQ-STB-062` block in `req_process_stability_part3.md`, and reconciled pre-GA `V5.0.0` `6/8 OPEN` assertion in `tools/test_generate_release_verification_summary.py:1085` to post-GA `8/8 PASS` (`SYS-VRF-001`..`008` + PO attestation).

---

## 2. Acceptance Criteria & Verification Evidence
* **Verification Scope**: Targeted Python tooling & governance suites (6 modules, `0` Android `app/src/main/` or `strings*.xml` edits; emulator/APK checks N/A — pure Python tooling & governance docs).
* **Evidence Bundle**: `docs/engineering/test_evidence/tickets/ATT-10665/` (`manifest.json`, `evidence_summary.json`, `python_junit_summary.json`).

| Verification Check | Result | Linked `@tst` / Scope |
| :--- | :--- | :--- |
| `python3 -m unittest tools/test_po_weekly_session.py tools/test_baseline_manager.py tools/test_method_scorecard.py tools/test_sprint_metrics.py tools/test_jira_util.py tools/test_verify_requirement_governance.py` | **PASS (`473/473`, `0` failed, `0` skipped)** | `@tst("TST-PRO-190.1"`–`.4")` + `TST-PRO-177.5` (`test_baseline_manager.py:2937`) |
| `python3 tools/verify_skills.py` | **PASS (`13/13` skills)** | All governance skill templates & contracts |
| `python3 tools/verify_requirement_governance.py --sync-indexes` | **PASS (`100%` parity)** | `REQ-PRO-190`/`TST-PRO-190` `[Verified]`, `Q1`–`Q5`, headers (`75` docs) |
| `python3 tools/auto_gate.py --ticket ATT-10665 --tier tier-a --base-ref sprint/2026-12-30_01_Früh --write-bundle --advance-jira` | **PASS** | Machine evidence bundle + Jira advance to `Final Review (Agent)` |

## 3. Invariants & LoC Audit
* `0` edits in `app/src/`, `values*/strings*.xml`, or `ANT-Android-SDKs`; `0` new standalone `tools/*.py` scripts (`Rule 8.10`).
* Human Decision Gate (`Erledigt` human-only, `Rule 3.1`) and fail-closed `APPROVED`-only authenticity preserved 100%; zero synthetic approvals on `ASYNC_ACTIVE` / `PLANNED_ABSENCE`.
* Non-monolith modified Python files remain well under `1,500` LoC (`work_products.py` `1,303`, `gate_and_audit_checks.py` `1,468`, `po_weekly_session.py` `1,153`, `weekly_pillars_tail.py` `1,028`, `weekly_retro.py` `949`); `baseline_manager.py` `4,452/4,470`, `method_scorecard.py` `3,283/3,300`, `sprint_metrics.py` `2,470/2,470`, docs `446/495` total.
