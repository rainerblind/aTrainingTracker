# Living Requirements: Engineering Process, Stability & Architecture (Part 3 of 3)

**Document ID**: `DOC-REQ-PRO-P3`  
**Version**: 1.0.4  
**Status**: Reviewed  
**Approver**: Pending PO Sign-Off  

**Domain**: `process_stability_part3`  
**Prefixes**: `ARC`, `BLD`, `BUG`, `INT`, `LIV`, `LOG`, `MAN`, `NFR`, `PRO`, `REG`, `SEC`, `STB`, `STR`, `TOOL`, `TST`  
**Scope**: ASPICE governance, infinite context, crash stability, build architecture, security, and developer tools.  
**Total Requirements**: 3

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

### REQ-PRO-147: Flake Register Logging on Same-Commit `auto_gate` `FAIL->PASS` Transitions & Repeat-Offender Scorecard Surfacing (`ATT-10107`, Finding `Q49-06`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-PRO-147`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit / Review
- **Implementation**: `tools/auto_gate.py`, `tools/method_scorecard.py`, `tools/verify_requirement_governance.py`, `.agents/rules/aspice_governance.md`, `docs/engineering/metrics/flake_register.jsonl`
- **Localization Parity**: `N/A - Python tooling, metrics & test isolation only`
- **Rationale**: Weekly QA Audit 2026-KW49 Finding `Q49-06` (`docs/engineering/qa_audits/weekly_qa_2026_KW49.md`) and ASPICE Cross-Audit `ATT-10050` Scope Extension `S-02` identified that `auto_gate.py`'s XML reuse and failing-class reruns silently turn intermittent `FAIL->PASS` flips on the same commit (`ATT-9939` `ce02ec97`, `ATT-9515` `d4ee8436`) into `PASS` without persistent tracking or scorecard visibility.
- **Description**:
  1. *Same-Commit `FAIL->PASS` Detection & Idempotent `flake_register.jsonl` Logging (`REQ-PRO-147.1`, `tools/auto_gate.py`)*: `tools/auto_gate.py` SHALL record `FAIL` runs with failing tests in gitignored `app/build/auto_gate_runs.jsonl` and inspect pre-existing failing JUnit XMLs in `app/build/test-results/testDebugUnitTest/` before batch clearing (`_clear_batch_junit_xmls`). Whenever a subsequent `PASS` run (`run_tests=True`) observes a prior recorded `FAIL` on the same `(ticket_key, commit_sha)` OR overrides a prior-run failing XML from the same commit/source state, `auto_gate.py` SHALL idempotently append structured JSONL records to `docs/engineering/metrics/flake_register.jsonl` (capturing `schema_version`, `ticket_key`, `commit_sha`, `domain`, `test_id`, `test_class`, `test_method`, `tst_id`, `transition`, `detection_mode`, `failed_at_utc`, `passed_at_utc`, `iso_week`, `root_cause_status`, `notes`), keep the gate verdict as `PASS`, and surface a visible notice in CLI stdout and `render_gate_report_markdown()`.
  2. *Repeat-Offender Weekly Scorecard Surfacing (`REQ-PRO-147.2`, `tools/method_scorecard.py`)*: `tools/method_scorecard.py` SHALL expose `summarize_flake_register()`, attach `card["flakes"]` in `compute_scorecard()`, and render weekly/total flake counts plus repeat offenders (`occurrences >= 2`) in `render_scorecard_markdown()`.
  3. *Governance & Rule 2.7 Allowlisting (`REQ-PRO-147.3`, `tools/verify_requirement_governance.py`, `.agents/rules/aspice_governance.md`)*: `docs/engineering/metrics/flake_register.jsonl` SHALL be seeded with authentic historical Q49-06 (`ATT-9939`, `ATT-9515`) and `ATT-10050` S-02 (`TrackerServiceErtsFinalizationTest`, `ElevationSmoothingMathTest.testHighDensityBenchmark_10000Points`, `ControlTrackingViewModelTest` `ATT-10118`) entries and allowlisted in `RETRO_ALLOWLIST_PATTERNS` and `Rule 2.7`.
- **Requirement Archaeology & Chesterton's Fence Audit**: Net-new `REQ-PRO-147` (`.1`–`.3`) extending `REQ-PRO-137` (`tools/auto_gate.py`) and `REQ-PRO-097` (`tools/method_scorecard.py`) without blocking `PASS` reruns on non-flaky fixes or modifying `Rule 2.7` protected-path guardrails.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* a `FAIL` run on `(ticket, commit_sha)` (or an overridden failing JUnit XML from the same commit) followed by a `PASS` run on the same `(ticket, commit_sha)`, *When* `auto_gate.py` completes with `PASS`, *Then* a structured entry is appended idempotently to `docs/engineering/metrics/flake_register.jsonl`, `verdict` remains `PASS`, and a visible flake notice is rendered.
  • *Given* `docs/engineering/metrics/flake_register.jsonl` contains repeat offenders (`>= 2` occurrences), *When* `method_scorecard.py` computes and renders the weekly scorecard, *Then* weekly/total flake counts and repeat-offender test identifiers are surfaced in `card["flakes"]` and markdown output.
- **Invariants**: Zero false-positive flake logging for stale XMLs older than `max(min_source_mtime, head_commit_ts)` or across different commit SHAs; `Localization Parity: N/A - Python tooling, metrics & test isolation only`.

---

### REQ-PRO-148: Structured Python `unittest` TestResult Evidence, SHA-256 `python_junit_summary.json` Bundles, Weekly Python Baseline Correlation & Legacy `[Verified]` TST Ratchet Burn-Down (`ATT-10106`, Findings `Q49-04`/`Q49-05`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-PRO-148`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit / Review
- **Implementation**: `tools/auto_gate.py`, `tools/generate_test_evidence.py`, `tools/verify_requirement_governance.py`, `tools/method_scorecard.py`, `tools/verified_tst_ratchet_baseline.json`, `docs/management/qa_plan.md`
- **Localization Parity**: `N/A - Python tooling & QA governance docs only`
- **Rationale**: Weekly QA Audit 2026-KW49 Findings `Q49-04` & `Q49-05` (`docs/engineering/qa_audits/weekly_qa_2026_KW49.md`) identified that (1) `auto_gate.run_python_tests()` parsed `^(?:FAIL|ERROR):` over raw stdout/stderr causing log lines emitted by code-under-test to become bogus failed test names, (2) Python testcases had no SHA-256 hashed per-test artifact in `manifest.json` or `weekly_YYYY_KWww.json` (leaving `31` Python `TST-PRO-*` specs stranded in `method_linked_pending_weekly_rerun`), and (3) `tools/verified_tst_ratchet_baseline.json` grandfathered `1,093` legacy comment-only (`1,070` live) and `22` doc-lint-only `[Verified]` TSTs with no tracked domain-sliced burn-down plan.
- **Description**:
  1. *Structured `unittest.TestResult` Runner & SHA-256 `python_junit_summary.json` (`REQ-PRO-148.1`, `tools/auto_gate.py`, `tools/verify_requirement_governance.py`)*: `auto_gate.run_python_tests()` SHALL execute Python `unittest` files via a structured `unittest.TestResult` JSON runner capturing exact `test_id`, `source_file`, `classname` (`<mod_stem>.<ClassName>`), `name`, `status` (`PASS`/`FAIL`/`ERROR`/`SKIP`), `duration_s`, and `message` without grepping `ERROR:` over raw stdout/stderr. Whenever Python tests run in `auto_gate.py --write-bundle`, `build_evidence_bundle()` SHALL emit `python_junit_summary.json` (with `generated_by` provenance, `totals`, `suites`, and `testcases`) and hash it in `manifest.json`, while preserving `ATT-10107` flake detection; `verify_ticket_evidence_bundle()` SHALL validate `python_junit_summary.json` integrity, provenance, and `ran` cross-check.
  2. *Weekly Baseline Python Test Ingestion (`REQ-PRO-148.2`, `tools/generate_test_evidence.py`)*: `tools/generate_test_evidence.py` SHALL support `--python-results-json` (plus staged `app/build/test-results/python/python_junit_summary.json` discovery and automatic Python test execution on `weekly_*` / `release` targets when `tools/test_*.py` exist and no JSON was supplied) to correlate Python `@tst(...)` / `tst_*` methods into `tst_results` and `passed_methods` so Python-linked `[Verified]` TSTs satisfy `C-01` AC 2.
  3. *Tracked Legacy `[Verified]` TST Ratchet Burn-Down (`REQ-PRO-148.3`, `tools/verified_tst_ratchet_baseline.json`, `tools/verify_requirement_governance.py`, `tools/method_scorecard.py`, `docs/management/qa_plan.md`)*: `tools/verified_tst_ratchet_baseline.json` SHALL monotonically prune already-migrated entries (`1,093 -> 1,070`) and record `burn_down_milestones` + domain breakdown metadata without breaking existing schema keys; `verify_requirement_governance.py` (`compute_verified_tst_ratchet_burndown()` / `--ratchet-burndown` / `--rebaseline-report`) and `method_scorecard.py` SHALL report per-domain burn-down progress, and `docs/management/qa_plan.md` §8.4 SHALL document concrete domain-sliced remediation slices without auto-creating Jira tickets (`Rule 5.1`).
- **Requirement Archaeology & Chesterton's Fence Audit**: Net-new `REQ-PRO-148` (`.1`–`.3`) extending `REQ-PRO-099`, `REQ-PRO-100`, `REQ-PRO-137`, and `REQ-PRO-147` while preserving pre-`ATT-10106` evidence bundle compatibility, `verified_tst_ratchet_baseline.json` schema keys, and `Rule 5.1`.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* code under test emits `ERROR: ...` to stdout/stderr during a Python unittest failure or pass, *When* `auto_gate.run_python_tests()` runs, *Then* bogus log tokens are ignored and only genuine `unittest.TestResult` failures/errors appear in `failing_tests` and `python_junit_summary.json` (SHA-256 hashed in `manifest.json`).
  • *Given* structured Python testcases exist for `@tst`-linked Python methods, *When* `generate_test_evidence.py` builds a weekly baseline and `verify_verified_test_evidence()` runs, *Then* Python-linked `[Verified]` TSTs resolve as passing in `tst_results` / `passed_methods` instead of staying stuck in `method_linked_pending_weekly_rerun`.
  • *Given* `tools/verified_tst_ratchet_baseline.json` and living docs, *When* `compute_verified_tst_ratchet_burndown()` or `method_scorecard.py` runs, *Then* accurate per-domain counts, burned-down delta, and milestone targets are reported.
- **Invariants**: Zero `app/src/main/` production changes; zero automated Jira ticket creation (`Rule 5.1`); `Localization Parity: N/A - Python tooling & QA governance docs only`.

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.1` | 2026-12-05 | Lane 1 Author (`ATT-10107`, `--as agent1`) | `ATT-10107` | Added `[Planned]` `REQ-PRO-147` (`REQ-PRO-147.1`–`.3`) for same-commit `auto_gate` `FAIL->PASS` flake logging in `flake_register.jsonl`, repeat-offender scorecard surfacing, and `Rule 2.7` allowlisting (`Q49-06`, `ATT-10050` S-02). |
| `1.0.2` | 2026-12-06 | Lane 1 Author (`ATT-10107`, `--as agent1`) | `ATT-10107` | Promoted `REQ-PRO-147` (`REQ-PRO-147.1`–`.3`) to `[Verified]` after `182/182` Python tests (`test_auto_gate.py`, `test_method_scorecard.py`, `test_verify_requirement_governance.py`), `118/118` Android `repositories.*` tests (`WorkoutCropExtremaRecomputerTest` `5/5` with `@Tst("TST-WKO-041.3")`), `4/4` linters, and `verify_requirement_governance.py` PASS. |
| `1.0.0` | 2026-12-05 | Lane 1 Author (`ATT-10137`, `--as agent1`) | `ATT-10137` | Created `req_process_stability_part3.md` (since `part2.md` reached `3,998 / 4,000` lines) and added `[Verified]` `REQ-PRO-146` (`REQ-PRO-146.1`–`.3`) for the 8th weekly pillar: Weekly PO Decision Session in `ensure-weekly-reviews`. |
| `1.0.3` | 2026-12-06 | Lane 1 Author (`ATT-10106`, `--as agent1`) | `ATT-10106` | Added `[Planned]` `REQ-PRO-148` (`REQ-PRO-148.1`–`.3`) for structured Python `unittest.TestResult` evidence, SHA-256 `python_junit_summary.json` bundles, weekly Python baseline correlation, and tracked legacy `[Verified]` TST ratchet burn-down (`Q49-04`/`Q49-05`). |
| `1.0.4` | 2026-12-06 | Lane 1 Author (`ATT-10106`, `--as agent1`) | `ATT-10106` | Promoted `REQ-PRO-148` (`REQ-PRO-148.1`–`.3`) to `[Verified]` after `64/64` Python tests (`test_auto_gate.py`, `test_generate_test_evidence.py`, `test_method_scorecard.py`), `139/139` `test_verify_requirement_governance.py` (`203/203` total), `32/32` shard size `--strict`, `check_secrets_hygiene.py`, and `--ratchet-burndown` PASS. |
