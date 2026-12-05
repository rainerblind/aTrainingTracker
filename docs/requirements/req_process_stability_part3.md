# Living Requirements: Engineering Process, Stability & Architecture (Part 3 of 3)

**Document ID**: `DOC-REQ-PRO-P3`  
**Version**: 1.0.0  
**Status**: Reviewed  
**Approver**: Pending PO Sign-Off  

**Domain**: `process_stability_part3`  
**Prefixes**: `ARC`, `BLD`, `BUG`, `INT`, `LIV`, `LOG`, `MAN`, `NFR`, `PRO`, `REG`, `SEC`, `STB`, `STR`, `TOOL`, `TST`  
**Scope**: ASPICE governance, infinite context, crash stability, build architecture, security, and developer tools.  
**Total Requirements**: 1

---

### REQ-PRO-146: Weekly PO Decision Session as Automated 8th Pillar in `ensure-weekly-reviews` (`ATT-10137`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-PRO-145`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit / Review
- **Implementation**: `tools/jira_util.py`, `.agents/rules/aspice_governance.md`, `.agents/skills/sprint-planner/SKILL.md`
- **Localization Parity**: `N/A - Python tooling & governance docs only`
- **Rationale**: While `REQ-PRO-142.3` (`ATT-9516` / `ATT-9545`) formally superseded per-Schicht Layer-4 reviews with the weekly PO decision session (`tools/po_weekly_session.py`, `docs/engineering/reviews/po_sessions.jsonl`), `ensure-weekly-reviews` only tracked 7 pillars and did not automatically create or queue a Weekly PO Decision Session ticket in `Bereit für PO Abnahme` (`453`) when overdue (`ATT-10137`, aligned to the `ATT-10089` 5-day threshold).
- **Description**:
  1. *5-Day Overdue Detection on `po_sessions.jsonl` (`REQ-PRO-146.1`, `tools/jira_util.py`)*: `is_weekly_po_session_overdue(sessions_path=None, days_threshold=5, repo_root=None, now=None)` SHALL inspect `docs/engineering/reviews/po_sessions.jsonl` for the latest recorded `APPROVED` or `NOT_PERFORMED` ISO timestamp (`recorded_at`), returning `True` when the file is missing/empty/unparseable or when elapsed days `>= days_threshold` (`5` days default aligned with Pillars 2–7 under `ATT-10089`), and `False` otherwise (`< days_threshold`).
  2. *Deduplicated Ticket Creation & Direct PO-Abnahme Routing (`REQ-PRO-146.2`, `tools/jira_util.py`)*: `ensure_weekly_po_session_ticket(role="coordinator", force=False)` SHALL evaluate `is_weekly_po_session_overdue()` first (unless `force=True`), deduplicate against open tickets in project `ATT` matching `(labels = "weekly-po-session" OR summary ~ "Weekly PO Decision Session") AND status != "Erledigt"` (ignoring implementation meta-tickets lacking `weekly-po-session` and canonical `Weekly PO Decision Session (...)` prefix), create a `Verbesserung` ticket under Epic `ATT-232` titled `Weekly PO Decision Session (<YYYY>-KW<ww>)` with labels `["process", "weekly-review", "weekly-po-session", "human-execution", "tier-c"]`, `tier="tier-c"`, `add_to_sprint=False`, `rank_top=True`, `points=1.0`, and description instructions for `po_weekly_session.py generate-digest` and `record-session`, route it directly into `Bereit für PO Abnahme` (`453`) assigned to `human` (`route_to_po_action_queue`), and wire `"po_session"` as the 8th pillar in `ensure_weekly_reviews()`.
  3. *Hard Non-Goals (`REQ-PRO-146.3`)*: `ensure-weekly-reviews` SHALL NOT auto-execute `po_weekly_session.py generate-digest` and `release-manager` SHALL NOT add a release-blocking gate on `is_weekly_po_session_overdue()`.
- **Requirement Archaeology & Chesterton's Fence Audit**: Net-new `REQ-PRO-146` (`.1`–`.3`) extending `REQ-PRO-142.3` (`ATT-9545` / `ATT-9516`) and matching Pillars 2–7 `days_threshold=5` (`ATT-10089`) without adding any `release-manager` release gate or synthetic approval.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `po_sessions.jsonl` is missing/empty or has no `APPROVED`/`NOT_PERFORMED` session within `< 5` days and no open `Weekly PO Decision Session` ticket exists, *When* `ensure-weekly-reviews` runs, *Then* `Weekly PO Decision Session (<YYYY>-KW<ww>)` is created under `ATT-232`, labeled `weekly-po-session` + `weekly-review` + `human-execution` + `tier-c`, assigned to `human`, and routed to `Bereit für PO Abnahme` (`453`) without invoking `generate-digest`.
  • *Given* a session `< 5` days ago in `po_sessions.jsonl` OR an existing open `Weekly PO Decision Session` ticket, *When* `ensure-weekly-reviews` runs with `force=False`, *Then* no duplicate ticket is created.
- **Invariants**: Zero `app/src/main/` changes; zero auto-execution of `generate-digest`; non-blocking for `release-manager`; `Localization Parity: N/A - Python tooling & governance docs only`.

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.0` | 2026-12-05 | Lane 1 Author (`ATT-10137`, `--as agent1`) | `ATT-10137` | Created `req_process_stability_part3.md` (since `part2.md` reached `3,998 / 4,000` lines) and added `[Verified]` `REQ-PRO-146` (`REQ-PRO-146.1`–`.3`) for the 8th weekly pillar: Weekly PO Decision Session in `ensure-weekly-reviews`. |
