# Stage 2 Requirement & Test Specification: ATT-11005 — Honor Explicit `--base-ref` & Add `--week` / Monday Prior-Week Lookback in `verify_requirement_governance.py --weekly`

**Ticket**: [ATT-11005](https://rainerblind.atlassian.net/browse/ATT-11005) | **Parent Epic**: [ATT-232](https://rainerblind.atlassian.net/browse/ATT-232) (Process) | **Target Release**: `V5.0.1` | **Risk Tier**: `tier-a`  
**Reserved IDs**: `REQ-PRO-198` (`.1`–`.3`), `TST-PRO-198` (`.1`–`.3`) | **Localization Parity**: `N/A - 0 UI/string changes`  
**Author**: AI Agent 1 (Lane 2 Author) | **Date**: 2027-01-01

---

## 1. Formal Requirement Specification (`REQ-PRO-198`)
- **Title**: Explicit `--base-ref` Precedence, `--week <YYYY-KWww>` Selector & Monday Prior-Week Lookback for `verify_requirement_governance.py --weekly` (`ATT-11005`, `G52-01`) `[Planned]`
- **Priority**: High | **Type**: Non-Functional | **Verification Method**: Unit, Review
- **Living Shards**: `docs/requirements/req_process_stability_part3.md` (`v1.0.191`), `docs/tests/tst_process_stability_part3.md` (`v1.0.19`)

### Normative Clauses (`REQ-PRO-161` `Q1`–`Q5` Single-`SHALL` Atomic)
1. **Explicit `--base-ref` Precedence Over `--weekly` & `--week` (`REQ-PRO-198.1`, `tools/_governance/cli.py`)**: When `--base-ref <REF>` is explicitly provided alongside `--weekly` and/or `--week <YYYY-KWww>`, `verify_requirement_governance.py` SHALL honor the explicit `--base-ref` without overwriting it, preserve all `--weekly` multi-commit semantics (`weekly=True`, grouped summary table, archaeology skip, post-codification `Q1`–`Q5` scoping, pending-baseline tolerance), emit an `INFO:` diagnostic (unless `--coverage-json`), and still validate `--week` format when present.
2. **Strict `--week <YYYY-KWww>` ISO-Week Base Resolution (`REQ-PRO-198.2`, `tools/_governance/cli.py`, `tools/_governance/diff_archaeology.py`, `tools/verify_requirement_governance.py`)**: `verify_requirement_governance.py` SHALL expose a `--week <YYYY-KWww>` CLI option and `parse_iso_week()` / `resolve_weekly_base_ref(..., week=...)` API resolving `--base-ref` to the latest commit on `HEAD` strictly before Monday `00:00:00` of the requested ISO week without Monday lookback (using diff-scoped `--check-req-quality` when `--week` is supplied without `--all`), while rejecting malformed or non-existent ISO week strings (such as `2026-W52`, `2026-KW00`, `2026-KW54`, or `2025-KW53`) with a non-zero exit / `ValueError`.
3. **Monday 24-Hour Prior-Week Lookback & Timezone/Rollover Safety (`REQ-PRO-198.3`, `tools/_governance/diff_archaeology.py`)**: When `--weekly` resolves automatically without explicit `--base-ref` or `--week` within the first 24 hours of a new ISO week (Monday `00:00:00` through `23:59:59.999999`), `resolve_weekly_base_ref()` SHALL shift the target ISO week back by 7 days via ISO-calendar arithmetic (handling 52/53-week year rollovers such as `2027-KW01 -> 2026-KW53` and preserving naive local vs tz-aware UTC/offset cutoffs with strict `< Monday 00:00:00` `-1s` precision), whereas invocations at Tuesday `00:00:00` (`>= 24h`) or later resolve the current ISO week.

### Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Net-new `REQ-PRO-198` (`.1`–`.3`) refining `[Verified]` `REQ-PRO-154.2` (`ATT-10123`, `tools/_governance/cli.py`, `tools/_governance/diff_archaeology.py`, `tools/verify_requirement_governance.py`).
2. **Historical Origin & Commit Trace**: `357ff807` (`ATT-10123`, `2026-12-07`, `REQ-PRO-154.2`) introduced `--weekly`; `f6904a7b` (`ATT-10447`) added `base_ref_explicit` for `--check-req-quality`; `cd0936c7` (`ATT-10282`) extracted `_governance/cli.py` and `_governance/diff_archaeology.py`.
3. **Root Reason for Existing Formulation**: `ATT-10123` assumed `--weekly` always targeted the current ISO week and would never be paired with `--base-ref`; `ATT-10447` added `base_ref_explicit` only for `verify_requirement_quality()`.
4. **Preservation of Core Invariants**: Preserves `REQ-PRO-154.2` fallback chain (pre-week commit -> root commit -> `develop` -> `HEAD`), `REQ-PRO-164` `--weekly` summary table & multi-commit semantics, `REQ-PRO-171.2` pending-baseline tolerance, `REQ-PRO-161.5` default repo-wide `--check-req-quality`, stdlib-only imports, and `Rule 8.10.2`/`8.10.3` caps (`0` new `tools/*.py` scripts, synthetic tempdirs only).

---

## 2. 9-Language Localization Parity Audit
`N/A - 0 UI/string changes` (Python governance CLI, helper module, synthetic-fixture unit tests, and living specs only; zero `app/src/main/res/values*/strings*.xml` edits).

---

## 3. Acceptance Criteria (Given-When-Then) & Test Traceability Matrix (`TST-PRO-198`)
| Test ID | Target Suite (`Rule 8.10.3` Synthetic Tempdirs) | Given-When-Then Verification Scope (`@tst("TST-PRO-198.*")`) | Maps To |
| :--- | :--- | :--- | :--- |
| `TST-PRO-198.1` | `tools/test_verify_requirement_governance.py` (`TestATT11005WeeklyBaseRefAndWeekSelector`) | **AC-1 Explicit `--base-ref` Precedence**: Given a synthetic temp git repo with prior-week violations before `current_monday` and clean current-week commits, When `governance_cli_main(["--repo-root", tmp, "--weekly", "--base-ref", kw52_base, "--check-retro-allowlist"])` (and also with `--week` alongside `--base-ref`) executes, Then `kw52_base` is honored without overwriting, the prior-week violation is caught (exit `1`), weekly summary table prints, and `INFO:` reports explicit `--base-ref` precedence. | `REQ-PRO-198.1` |
| `TST-PRO-198.2` | `tools/test_verify_requirement_governance.py` (`TestATT11005WeeklyBaseRefAndWeekSelector`) | **AC-2 `--week <YYYY-KWww>` Resolution & Validation**: Given a multi-week synthetic temp git repo spanning KW51, KW52, and KW53, When `resolve_weekly_base_ref(repo_root=tmp, week="2026-KW52")` and `governance_cli_main(["--repo-root", tmp, "--weekly", "--week", "2026-KW52", "--check-retro-allowlist"])` execute (plus standalone `--week 2026-KW52 --check-req-quality`), Then the commit strictly before `2026-12-21 00:00:00` is resolved even when invoked on Monday, standalone `--week` stays diff-scoped, and invalid formats (`2026-W52`, `2026-KW00`, `2026-KW54`, `2025-KW53`, `bogus`) fail fast with `ValueError` / CLI exit `2`. | `REQ-PRO-198.2` |
| `TST-PRO-198.3` | `tools/test_verify_requirement_governance.py` (`TestATT11005WeeklyBaseRefAndWeekSelector`, updated `TST-PRO-154.2`) | **AC-3 Monday 24h Lookback, UTC/Local & Year-Rollover + Live KW52 Re-Verify**: Given synthetic multi-week temp repos across `2026-KW52`/`KW53` and `2026-KW53`/`2027-KW01` (naive local and tz-aware UTC `now` plus exact `00:00:00` boundary commits), When `resolve_weekly_base_ref()` runs on Monday `00:00:00`, Monday `14:00:00`, Monday `23:59:59` (`< 24h`), and Tuesday `00:00:00` (`== 24h`), Then all Monday invocations look back to the completed prior ISO week (`2026-KW52` / `2026-KW53`) while Tuesday `00:00:00` resolves the current ISO week; Stage 5 also re-verifies `--weekly --base-ref 4d948cba --offline` over full KW52 range and documents the outcome. | `REQ-PRO-198.3` |
