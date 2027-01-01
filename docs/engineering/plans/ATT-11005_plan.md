# Stage 3 Implementation Plan: ATT-11005 — Honor Explicit `--base-ref` & Add `--week` / Monday Prior-Week Lookback in `verify_requirement_governance.py --weekly`

**Ticket**: [ATT-11005](https://rainerblind.atlassian.net/browse/ATT-11005) | **Parent Epic**: [ATT-232](https://rainerblind.atlassian.net/browse/ATT-232) (Process) | **Target Release**: `V5.0.1` | **Risk Tier**: `tier-a`  
**Requirements**: `REQ-PRO-198` (`.1`–`.3`) | **Tests**: `TST-PRO-198` (`.1`–`.3`) | **Code Lock**: Active (`0` edits in `tools/` or `app/src/`)  
**Author**: AI Agent 1 (Lane 2 Author) | **Date**: 2027-01-01

---

## 1. Architectural Design & File-by-File Blueprint (`REQ-PRO-198.1`–`.3`)
* **1A. `tools/_governance/diff_archaeology.py` (`parse_iso_week` + `resolve_weekly_base_ref`, `REQ-PRO-198.2`–`.3`)**:
  * Add `_ISO_WEEK_RE = re.compile(r"^(\d{4})-KW(\d{2})$")` and `parse_iso_week(week_str) -> tuple[int, int]`: validates strict `YYYY-KWww` syntax and authentic ISO calendar week via `datetime.date.fromisocalendar(year, week, 1)` (rejecting `2026-W52`, `2026-KW00`, `2026-KW54`, `2025-KW53`, empty/malformed values with actionable `ValueError`).
  * Extend `resolve_weekly_base_ref(repo_root=None, now=None, week=None)` (100% backward-compatible with 0/1/2-arg callers):
    1. **Explicit `week`**: Calls `parse_iso_week(week)` (no Monday lookback); sets `week_start = datetime.datetime.fromisocalendar(iso_year, iso_week, 1).replace(hour=0, minute=0, second=0, microsecond=0, tzinfo=now.tzinfo if now is not None else None)`.
    2. **Automatic (`week is None`)**: Sets `ref_dt = now if now is not None else datetime.datetime.now()`, computes `cur_week_start = datetime.datetime.fromisocalendar(*ref_dt.isocalendar()[:2], 1).replace(hour=0, minute=0, second=0, microsecond=0, tzinfo=ref_dt.tzinfo)`. When `(ref_dt - cur_week_start) < datetime.timedelta(hours=24)` (Monday `00:00:00`–`23:59:59.999999`), shifts `week_start = cur_week_start - datetime.timedelta(days=7)` and derives `(iso_year, iso_week, _)` from `week_start.isocalendar()` (handles 52/53-week ISO year rollovers like `2027-KW01 -> 2026-KW53`); at Tuesday `00:00:00` (`>= 24h`) or later, keeps `cur_week_start`.
    3. **Strict `< Monday 00:00:00` & UTC/Local Boundary**: Computes `cutoff_dt = week_start - datetime.timedelta(seconds=1)` (`Sunday 23:59:59`) so `git log --before=` is strictly `< Monday 00:00:00`. Formats `cutoff_dt.isoformat()` when `week_start.tzinfo is not None` (preserving exact UTC/offset instant) and `cutoff_dt.strftime("%Y-%m-%d %H:%M:%S")` when naive (preserving host local midnight).
    4. **Fallback & Description**: Preserves existing fallback chain (`--before` pre-week commit -> root commit -> `develop` -> `HEAD`); annotates description with `"Monday lookback; "` when lookback shifted to the prior week.
* **1B. `tools/verify_requirement_governance.py` (`REQ-PRO-198.2`)**: Re-export `parse_iso_week` alongside `resolve_weekly_base_ref` from `_governance.diff_archaeology`.
* **1C. `tools/_governance/cli.py` (CLI `--week`, Precedence & `run_all_quality`, `REQ-PRO-198.1`–`.2`)**:
  * Add `--week` argument (`default=None`) targeting `YYYY-KWww`; validate immediately via `gov.parse_iso_week(args.week)` -> `parser.error(str(exc))` (exit `2`) whenever `args.week is not None` (even if `--base-ref` is also supplied).
  * Enforce strict precedence before running checks (`base_ref_explicit = args.base_ref is not None`, `week_explicit = args.week is not None`):

| `--base-ref` | `--weekly` | `--week` | Effective `args.base_ref` | `args.weekly` | `INFO:` Output (unless `--coverage-json`) |
| :---: | :---: | :---: | :--- | :---: | :--- |
| None | False | None | `"develop"` | False | *(none)* |
| `REF` | False | None | `REF` | False | *(none)* |
| None | True | None | `resolve_weekly_base_ref()` *(Monday `<24h` lookback)* | True | `--weekly resolved base-ref to ...` |
| `REF` | True | None | **`REF`** *(honored!)* | True | `--weekly honoring explicit --base-ref '<REF>'.` |
| None | True | `W` | `resolve_weekly_base_ref(week=W)` *(no lookback)* | True | `--weekly resolved base-ref to ...` |
| `REF` | True | `W` | **`REF`** *(precedence over `--week`/`--weekly`)* | True | `Explicit --base-ref '<REF>' takes precedence over --week '<W>'.` |
| None | False | `W` | `resolve_weekly_base_ref(week=W)` *(no lookback)* | False | `--week <W> resolved base-ref to ...` |
| `REF` | False | `W` | **`REF`** *(precedence over `--week`)* | False | `Explicit --base-ref '<REF>' takes precedence over --week '<W>'.` |

  * Update `cli.py:599` to `run_all_quality = bool(args.all) or (diff_content is None and not base_ref_explicit and not week_explicit and not args.weekly)` so standalone `--week <YYYY-KWww> --check-req-quality` stays diff-scoped rather than flipping to `--all`.
* **1D. `tools/test_verify_requirement_governance.py` (`Rule 8.10.3` Synthetic Tempdirs Only, `TST-PRO-198.1`–`.3`)**:
  * Update `test_tst_pro_154_2_weekly_mode_resolves_iso_week_start_and_fallback` (`L7261`): move mid-week date from Monday `2026-12-07 15:00` to Tuesday `2026-12-08 15:00` (keeping `2026-KW50` assertion valid post-lookback).
  * Add `TestATT11005WeeklyBaseRefAndWeekSelector` with `@tst("TST-PRO-198.1")`, `@tst("TST-PRO-198.2")`, `@tst("TST-PRO-198.3")` using exclusively isolated `tempfile.TemporaryDirectory()` git repos covering: explicit `--base-ref` precedence with `--weekly` & `--week` (plus `--coverage-json` silence), `--week <YYYY-KWww>` resolution & invalid format rejection (`2026-W52`, `2026-KW00`, `2026-KW54`, `2025-KW53`), standalone `--week --check-req-quality` diff-scoping, Monday `00:00:00`/`14:00:00`/`23:59:59` prior-week lookback vs Tuesday `00:00:00` boundary, exact `00:00:00` commit strict exclusion, tz-aware UTC `now`, and `2027-KW01 -> 2026-KW53` ISO year rollover. **UI Consistency**: `N/A — 0 UI/string changes`.

---

## 2. Target LoC Budgets (`REQ-PRO-129.2`, `Rule 8.10.2`–`.3`)
*Zero `app/src/**` edits; zero `values*/strings*.xml` edits; zero net-new `tools/*.py` scripts (`+0`); stdlib-only imports; synthetic tempdirs only.*
* `tools/_governance/diff_archaeology.py`: `927` $\rightarrow$ `<= 990` LoC (`<= 1,500` ceiling).
* `tools/_governance/cli.py`: `948` $\rightarrow$ `<= 980` LoC (`<= 1,500` ceiling).
* `tools/verify_requirement_governance.py`: `806` $\rightarrow$ `<= 815` LoC (`<= 1,500` ceiling).
* `tools/test_verify_requirement_governance.py`: `10,715` $\rightarrow$ `<= 10,880` LoC (`<= +165` LoC concise behavioral smoke tests).

---

## 3. Atomic Implementation Sequence (Stage 4 — Strictly Post-Gate-3 `PASS`)
1. **Step 0 (`Rule 4.1` Code Lock)**: Run `python3 tools/jira_util.py check-gate <IMPL_PLAN_SUBTASK_KEY>` (`GATE_PASSED`) before editing any `tools/` file.
2. **Step 1 (`REQ-PRO-198.2`–`.3`)**: Implement `parse_iso_week()` and update `resolve_weekly_base_ref(..., week=None)` in `tools/_governance/diff_archaeology.py`; re-export `parse_iso_week` in `tools/verify_requirement_governance.py`.
3. **Step 2 (`REQ-PRO-198.1`–`.2`)**: Add `--week` parsing/validation, explicit `--base-ref` precedence over `--weekly`/`--week`, and `not week_explicit` guard (`L599`) in `tools/_governance/cli.py`.
4. **Step 3 (`TST-PRO-198.1`–`.3`)**: Update `TST-PRO-154.2` (`L7261` -> Tuesday `2026-12-08`) and add `TestATT11005WeeklyBaseRefAndWeekSelector` in `tools/test_verify_requirement_governance.py` (`Rule 8.10.3`).
5. **Step 4 (Stage 5 Verification & Live KW52 Re-Verify)**: Run `test_verify_requirement_governance.py`, `test_auto_gate.py`, `test_baseline_manager.py`, `verify_requirement_governance.py --base-ref sprint/2027-01-01_01_Früh`, and live KW52 re-verification (`--weekly --base-ref 4d948cba --offline` & `--weekly --week 2026-KW52 --offline`); promote `REQ-PRO-198`/`TST-PRO-198` to `[Verified]`, author `docs/engineering/walkthroughs/ATT-11005_walkthrough.md` documenting full KW52 outcome, and run `auto_gate.py --ticket ATT-11005 --tier tier-a --base-ref sprint/2027-01-01_01_Früh --write-bundle --advance-jira`.

---

## 4. Pre-Submission Architectural Self-Check (`ATT-10186`)
* **Invariants**: Stdlib-only Python (`datetime`, `re`, `subprocess`); 0/1/2-arg `resolve_weekly_base_ref()` compatibility preserved; `REQ-PRO-154.2` fallback chain, `REQ-PRO-164` `--weekly` summary table/archaeology skip, `REQ-PRO-171.2` pending-baseline tolerance, and `REQ-PRO-161.5` default repo-wide `--check-req-quality` preserved; zero `app/src/**` edits; zero new `tools/*.py` scripts (`Rule 8.10.2`); zero live-markdown assertions (`Rule 8.10.3`).
* **Concurrency & File-I/O Ownership**: Pure synchronous CLI / read-only `git log` subprocess calls (`timeout=30`) with zero shared mutable global state, threads, or locks.
* **Failure & Rollback Behavior**: Malformed/impossible `--week` fails fast (`ValueError` / `parser.error` exit `2`) before any check runs; git lookup failures degrade through the existing `REQ-PRO-154.2` fallback chain (`root -> develop -> HEAD`); all changes remain isolated on `feature/ATT-11005` until Stage 6 Cold Review `PASS`.
* **Explicit Test Contract & `@tst` Linkage (`TST-PRO-198.1`–`.3`)**:
  `python3 -m unittest tools/test_verify_requirement_governance.py tools/test_auto_gate.py tools/test_baseline_manager.py && python3 tools/verify_requirement_governance.py --base-ref sprint/2027-01-01_01_Früh && python3 tools/verify_requirement_governance.py --weekly --base-ref 4d948cba --offline`
