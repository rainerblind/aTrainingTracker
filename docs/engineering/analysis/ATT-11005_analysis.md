# Stage 1: Problem Domain & Root Cause Analysis — ATT-11005: Honor Explicit `--base-ref` & Add `--week` / Monday Prior-Week Lookback in `verify_requirement_governance.py --weekly`

**Ticket**: `ATT-11005` (`1 SP`, `Bug`, `tier-a`, `severity-major`) | **Epic**: `ATT-232` (Process) | **Target Release**: `V5.0.1`  
**Active Sprint**: `2027-01-01_01_Früh` | **Branch**: `feature/ATT-11005` | **Author**: AI Agent 1 (Lane 2 Author) | **Date**: 2027-01-01

---

## 1. Domain Problem & Forensic Root Cause Analysis (`G52-01` / `ATT-10933`)
During the 2026-KW52 Dual-Vendor ASPICE 4.0 Cross-Audit (`ATT-10933`, Finding `G52-01` independently confirmed by Claude `M405` in §3.3), executing weekly governance verification on Monday `2026-12-28` (`Rule 3.5` Pillar 8) silently skipped **95.7% (`243/254`)** of completed `2026-KW52` commits due to two coupled defects:
1. **Unconditional `--base-ref` Overwrite (`tools/_governance/cli.py:503-513`)**: Line `504` computes `base_ref_explicit = args.base_ref is not None`, then lines `508-510` unconditionally execute `if args.weekly: args.base_ref = weekly_ref`. Passing `verify_requirement_governance.py --weekly --base-ref 4d948cba` silently discards `4d948cba` and overwrites it with `resolve_weekly_base_ref()`, even though `--weekly` also controls multi-commit semantics (`req_quality` post-codification scoping at `cli.py:599-606`, pending-baseline tolerance at `cli.py:648-655`, single-deliverable archaeology skip at `verify_requirement_governance.py:779-784`, and grouped summary table at `cli.py:851, 943`).
2. **Monday Start-of-Week Truncation & Missing `--week` Selector (`tools/_governance/diff_archaeology.py:866-926`)**: `resolve_weekly_base_ref()` always resolves Monday `00:00:00` of `ref_dt.isocalendar()` with no `--week <YYYY-KWww>` override and no Monday prior-week lookback. On Monday `2026-12-28` (`2026-KW53` day 1), it resolves `pre-2026-12-28 commit 2c02bba5` (Sunday `2026-12-27 22:44:08 +0100`), auditing only `11` Monday-morning commits instead of completed `2026-KW52` (`0905dcb8` pre-`2026-12-21` / `4d948cba` KW51 baseline).

---

## 2. Independent Peer Review & Verification (4-Augen-Prinzip — Rules 69 & 70)
Independent codebase verification against `sprint/2027-01-01_01_Früh` (`d612fe7f`) confirmed the ticket RCA and uncovered **five additional edge cases**:
1. **Existing Test Uses Monday Date (`tools/test_verify_requirement_governance.py:7259-7264`)**: `test_tst_pro_154_2_weekly_mode_resolves_iso_week_start_and_fallback` passes `now=datetime.datetime(2026, 12, 7, 15, 0, 0)` — which IS a **Monday** (`2026-KW50`, `isoweekday() == 1`) — and asserts `"2026-KW50"` in `desc`. Enabling Monday `< 24h` prior-week lookback turns `2026-12-07 15:00` into `2026-KW49`, so `TST-PRO-154.2` mid-week verification MUST move to Tuesday `2026-12-08 15:00:00` while new tests cover Monday `2026-12-07` lookback and explicit `week="2026-KW50"`.
2. **Standalone `--week` Interaction with `--check-req-quality` (`tools/_governance/cli.py:599`)**: `run_all_quality = bool(args.all) or (diff_content is None and not base_ref_explicit and not args.weekly)` would fall back to repo-wide `--all` on `--week 2026-KW52 --check-req-quality` unless `not week_explicit` is included in the guard.
3. **UTC/Timezone-Aware `now`, Exact-Second Boundary & ISO Year Rollover (`diff_archaeology.py:876-886`)**:
   * `datetime.datetime.fromisocalendar(...)` returns a naive `datetime`; subtracting it from a tz-aware `now` raises `TypeError` unless `tzinfo=ref_dt.tzinfo` is preserved and `cutoff_dt.isoformat()` is passed to `git log --before=` for tz-aware `now` (retaining local naive `%Y-%m-%d %H:%M:%S` when `now` is naive/None).
   * `git log --before="YYYY-MM-DD 00:00:00"` is inclusive (`<=`) of `00:00:00`; subtracting `timedelta(seconds=1)` (`23:59:59` Sunday) enforces strict `< Monday 00:00:00`.
   * Prior-week lookback MUST compute `(cur_week_start - datetime.timedelta(days=7)).isocalendar()` (never `iso_week - 1`) to handle 52/53-week ISO year boundaries (`2027-KW01 -> 2026-KW53`, `2026-KW01 -> 2025-KW52`).
4. **`weekly/<YYYY-KWww>` Tag Semantics**: `weekly/*` tags (`baseline_manager.py`, `commit_hygiene.py:974`) mark **end-of-week** `SUP.8` baselines (and `0` `weekly/*` tags exist on HEAD pre-`ATT-11007`); therefore `--week <YYYY-KWww>` MUST resolve strictly via ISO-calendar Monday `00:00:00` (`git log --before=...`), while targeting a specific commit/tag (e.g. `4d948cba` or `weekly/2026-KW51`) uses `--weekly --base-ref <REF>`.
5. **Pre-Flight Check on `4d948cba..HEAD` (`373` commits)**: Running `--offline --base-ref 4d948cba --check-commit-hygiene --check-retro-allowlist --check-ticket-evidence` surfaces real historical findings (`1bc12e9f`, `d32d68c1`, `ATT-10139`, `ATT-5314`, `ATT-10434`, `508173c9`) hidden under Monday truncation; Stage 5 will run the full `--weekly --base-ref 4d948cba --offline` check and document the truthful result without rewriting history.

---

## 3. Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Net-new `REQ-PRO-198` (`.1`–`.3`) & `TST-PRO-198` (`.1`–`.3`) refining `[Verified]` `REQ-PRO-154.2` (`--weekly` ISO-week base resolution in `tools/_governance/cli.py`, `tools/_governance/diff_archaeology.py`, `tools/verify_requirement_governance.py`).
2. **Historical Origin & Commit Trace**: `357ff807` (`ATT-10123`, `2026-12-07`, `REQ-PRO-154.2`) introduced `--weekly` & `resolve_weekly_base_ref()`; `f6904a7b` (`ATT-10447`) added `base_ref_explicit` for `--check-req-quality`; `cd0936c7` (`ATT-10282`) extracted `_governance/cli.py` & `_governance/diff_archaeology.py`.
3. **Root Reason for Existing Formulation**: `ATT-10123` assumed `--weekly` always wanted the current ISO week's Monday `00:00:00` and would never be combined with `--base-ref`; `ATT-10447` later added `base_ref_explicit` only for `verify_requirement_quality()` without gating `if args.weekly:`.
4. **Preservation of Core Invariants**: Retains `REQ-PRO-154.2` fallback chain (pre-week commit -> root commit -> `develop` -> `HEAD`), `REQ-PRO-164` `--weekly` multi-commit semantics & summary table, `REQ-PRO-171.2` pending-baseline tolerance, `REQ-PRO-161.5` default repo-wide `--check-req-quality`, `verify_requirement_governance.py` stdlib-only imports, and `Rule 8.10.2`/`8.10.3` (`0` new `tools/*.py` scripts, synthetic tempdirs only).

---

## 4. Scope Bounding & Complexity Assessment (`ATT-1250`, `REQ-PRO-029`, `Rule 8.3`)
* **In Scope (`1 SP`, `tier-a`, no split)**: Precedence & `--week` CLI flag in `tools/_governance/cli.py`; `parse_iso_week()` + `week` param + Monday `< 24h` prior-week lookback in `tools/_governance/diff_archaeology.py`; facade re-export in `tools/verify_requirement_governance.py`; synthetic-fixture regression tests in `tools/test_verify_requirement_governance.py`; Stage 5 verification run & documented outcome over `4d948cba..HEAD`.
* **Out of Scope**: Rewriting or fixing pre-existing historical commits surfaced in `4d948cba..HEAD`; `app/src/**`, `values*/strings*.xml`, `.agents/**`, or net-new `tools/*.py` scripts.

---

## Change-Request Impact Analysis
* **Affected Requirements**: Reserves net-new `REQ-PRO-198` (`.1`–`.3`) in `docs/requirements/req_process_stability_part3.md` and `TST-PRO-198` (`.1`–`.3`) in `docs/tests/tst_process_stability_part3.md`, refining `REQ-PRO-154.2` (`ATT-10123`) while preserving `REQ-PRO-161.5` and `REQ-PRO-164`. **SYS.2/SYS.3 Impact (`REQ-PRO-131.4`)**: None — Python governance CLI & unit tests only; zero sensor, HAL, permission, cloud API, or `SYSREQ-*` changes.
* **Affected Architecture Elements**: `tools/_governance/cli.py`, `tools/_governance/diff_archaeology.py`, `tools/verify_requirement_governance.py`, `tools/test_verify_requirement_governance.py` (stdlib-only; `0` new `tools/*.py` scripts; `docs/architecture.md` unchanged).
* **Verification Impact & Test Surface**: `python3 -m unittest tools/test_verify_requirement_governance.py`, `python3 -m unittest tools/test_auto_gate.py tools/test_baseline_manager.py`, `python3 tools/verify_requirement_governance.py --base-ref sprint/2027-01-01_01_Früh`, and Stage 5 `--weekly --base-ref 4d948cba --offline` + `--weekly --week 2026-KW52 --offline` runs.
* **Risk Assessment & Invariants**: **HIGH (`tier-a`)** — control-plane governance script (`Rule 8.3`, `ATT-10509`). Mitigated by strict Gate 3 Code Lock (`Rule 4.1`), full 8-combination CLI precedence matrix, ISO year-rollover & UTC/local boundary unit tests, `Rule 8.10.3` synthetic tempdirs, and Stage 6 independent Cold Review.
