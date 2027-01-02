# Stage 3 Implementation Plan: ATT-10999 — Fail-Closed `chore(weekly)` Per-Ticket Evidence Exemption & Offline Rolling-Retro Key Discovery

**Ticket**: [ATT-10999](https://rainerblind.atlassian.net/browse/ATT-10999) | **Parent Epic**: [ATT-232](https://rainerblind.atlassian.net/browse/ATT-232) (Process) | **Target Release**: `V5.0.1` | **Risk Tier**: `tier-a`  
**Requirements**: `REQ-PRO-201` (`.1`–`.2`) | **Tests**: `TST-PRO-201` (`.1`–`.2`) | **Code Lock**: Active (`0` edits in `tools/` or `app/src/`)  
**Author**: AI Agent 1 (Lane 2 Author) | **Date**: 2027-01-02

---

## 1. Architectural Design & File-by-File Blueprint (`REQ-PRO-201.1`–`.2`)
* **1A. `tools/_governance/commit_hygiene.py` (`REQ-PRO-201.1`–`.2`, stdlib-only)**:
  * Add `_WEEKLY_CHORE_SUBJECT_RE = re.compile(r"^(?:ATT-\d+\s*:\s*)?chore\s*\(\s*weekly\s*\)(?:\s*:|\s|$)", re.IGNORECASE)` and extend `_CEREMONY_SUBJECT_OUTER_LEAD_RE` & `_CEREMONY_SUBJECT_LEAD_KEY_RE` from `ceremony[12]|baseline` to `ceremony[12]|baseline|weekly` so `_extract_ceremony_subject_ticket_keys()` resolves `(ATT-N)`, `ATT-N: chore(weekly): ...`, and `chore(weekly): ATT-N ...` while preserving negative lookaheads against product classification lists.
  * Add `_get_commit_changed_files_checked(repo_root, sha)` (returns normalized `list[str]` or `None` on subprocess error, logging via `_log_swallowed_exception` with `0` silent `except: pass/continue`) and `_is_non_code_weekly_chore_files(changed_files)` returning `bool(changed_files) and all(_is_retro_allowlisted_path(p) and not _is_gated_code_or_test_path(p) and not _is_retro_protected_path(p) for p in changed_files)`.
  * Extend `_collect_retro_ceremony_ticket_keys(repo_root=None, ceremony_ticket_keys=None)`:
    1. Scan `docs/engineering/reviews/` strictly for weekly files matching `^po_deviation_\d{4}-KW\d{2}\.md$` (excluding `po_deviation_ATT-*.md`, `po_digest_*.md`, `po_sessions.jsonl`) and extract keys ONLY from explicit rolling-retro markers (`(?:Wochen\s+Review\s*&\s*Retro|rolling\s+weekly\s+retro)[^\n]*?\b(ATT-\d+)\b`, `re.IGNORECASE`) — never scraping generic references like `ATT-9545`.
    2. Upgrade the `git log -n 250` scan to `--format=%H%x1f%s`: preserve existing `_CEREMONY_RETRO_SUBJECT_RE` / `_BASELINE_SUBJECT_RE` logic unchanged, and for `_WEEKLY_CHORE_SUBJECT_RE` commits (excluding `_NON_RETRO_BASELINE_RE`), call `_get_commit_changed_files_checked(root, sha)` and extract `_extract_ceremony_subject_ticket_keys(s)` strictly when `_is_non_code_weekly_chore_files(changed)` is `True`.
* **1B. `tools/_governance/gate_and_audit_checks.py` (`REQ-PRO-201.1`, LoC-neutral via shared helper)**:
  * Replace the two duplicate `diff-tree` subprocess blocks (`L134-140` & `L155-161`) with `gov._get_commit_changed_files_checked(cwd, sha)` (reclaiming ~14 LoC to keep total LoC strictly `<= 1,480 <= 1,500` per `TST-PRO-188.1`).
  * Evaluate `is_metrics_chore_subj` & `is_weekly_chore_subj = bool(gov._WEEKLY_CHORE_SUBJECT_RE.match(first_line))`; exempt `chore(metrics)` only when `changed_norm is not None` and no path matches `app/src/`, `tools/`, `device_testing/` (or `_is_gated_code_or_test_path`); exempt `chore(weekly)` strictly when `gov._is_non_code_weekly_chore_files(changed_norm)` is `True`.
  * Set `failed_chore_path_guard = (is_metrics_chore_subj and not is_metrics_chore) or (is_weekly_chore_subj and not is_weekly_chore)`. When `failed_chore_path_guard` is `True`: (a) do NOT silently exempt keyless commits at `L170` (emit explicit `ERROR:`), and (b) block the `key.upper() in ceremony_keys` exemption at `L174` so spoofed code/tool/protected edits fail closed even if reusing a known rolling retro key (`ATT-10812`).
* **1C. `tools/verify_requirement_governance.py` (`TST-PRO-188.1` dual-alias facade)**: Re-export `_WEEKLY_CHORE_SUBJECT_RE`, `_get_commit_changed_files_checked`, and `_is_non_code_weekly_chore_files` from `_governance.commit_hygiene` so `gov.*` resolves cleanly.
* **1D. `tools/test_verify_requirement_governance.py` (`Rule 8.10.3` Synthetic Tempdirs Only, `TST-PRO-201.1`–`.2`)**:
  * Add `TestATT10999WeeklyChoreExemptionAndRetroDiscovery` (`@tst("TST-PRO-201.1")`, `@tst("TST-PRO-201.2")`) using isolated `tempfile.TemporaryDirectory()` git repos covering: valid non-code `chore(weekly)` commits (`(ATT-10812)`, outer/inner lead) touching `po_deviation_2026-KW52.md` & `po_sessions.jsonl`; fail-closed rejection for spoofed `chore(weekly)` touching `app/src/**`, `tools/**`, `device_testing/**`, `app/build.gradle`, `.agents/rules/**`, `README.md` (with unknown key, known ceremony key `ATT-10812`, and zero key); product commits citing `chore(weekly)` without `manifest.json`; offline discovery via `chore(weekly)` & explicit rolling-retro marker in `po_deviation_2026-KW52.md` before `Sprint_Review_and_Retro_<KEY>.md` exists; and zero pollution of `ATT-9545`, `ATT-9882`, `ATT-10795`, product classification keys, or spoofed keys. **UI Consistency**: `N/A — 0 UI/string changes`.

---

## 2. Target LoC Budgets (`REQ-PRO-129.2`, `TST-PRO-188.1`, `Rule 8.10.2`–`.3`)
*Zero `app/src/**` edits; zero `values*/strings*.xml` edits; zero `.agents/**` edits; zero net-new `tools/*.py` scripts (`+0`); stdlib-only imports; synthetic tempdirs only.*
* `tools/_governance/gate_and_audit_checks.py`: `1,468` $\rightarrow$ **`<= 1,480` LoC** (hard ceiling `<= 1,500` per `TST-PRO-188.1`).
* `tools/_governance/commit_hygiene.py`: `1,242` $\rightarrow$ **`<= 1,295` LoC** (hard ceiling `<= 1,500` per `TST-PRO-188.1`).
* `tools/verify_requirement_governance.py`: `808` $\rightarrow$ `<= 816` LoC (hard ceiling `<= 2,500`).
* `tools/test_verify_requirement_governance.py`: `10,857` $\rightarrow$ `<= 10,985` LoC (`<= +128` LoC concise synthetic behavioral smoke tests).

---

## 3. Atomic Implementation Sequence (Stage 4 — Strictly Post-Gate-3 `PASS`)
1. **Step 0 (`Rule 4.1` Code Lock)**: Run `python3 tools/jira_util.py check-gate <IMPL_PLAN_SUBTASK_KEY>` (`GATE_PASSED`) before modifying any `tools/` file.
2. **Step 1 (`REQ-PRO-201.1`–`.2`)**: Implement `_WEEKLY_CHORE_SUBJECT_RE`, `_get_commit_changed_files_checked`, `_is_non_code_weekly_chore_files`, and safe `chore(weekly)` / `po_deviation_<YYYY>-KW<ww>.md` rolling-retro discovery in `tools/_governance/commit_hygiene.py`; re-export in `tools/verify_requirement_governance.py`.
3. **Step 2 (`REQ-PRO-201.1`)**: Deduplicate `diff-tree` helpers, add fail-closed `chore(weekly)` exemption, and add `failed_chore_path_guard` blocking `ceremony_keys` & keyless bypass in `tools/_governance/gate_and_audit_checks.py` (`<= 1,480` LoC).
4. **Step 3 (`TST-PRO-201.1`–`.2`)**: Add `TestATT10999WeeklyChoreExemptionAndRetroDiscovery` in `tools/test_verify_requirement_governance.py` (`Rule 8.10.3`).
5. **Step 4 (Stage 5 Verification)**: Run Python unit suites (`test_verify_requirement_governance.py`, `test_po_weekly_session.py`, `test_auto_gate.py`, `test_baseline_manager.py`), confirm `TST-PRO-188.1` (`<= 1,500` LoC & `0` silent `except`), verify `verify_requirement_governance.py --base-ref sprint/2027-01-01_03_Nacht`, promote `REQ-PRO-201`/`TST-PRO-201` to `[Verified]`, author `docs/engineering/walkthroughs/ATT-10999_walkthrough.md`, and run `auto_gate.py --ticket ATT-10999 --tier tier-a --base-ref sprint/2027-01-01_03_Nacht --write-bundle --advance-jira`.

---

## 4. Pre-Submission Architectural Self-Check (`ATT-10186`)
* **Invariants**: Fail-closed rejection on any `chore(weekly)`/`chore(metrics)` touching `app/src/**`, `tools/**`, `device_testing/**`, `_GATED_BUILD_FILES`, `*Test.kt`/`test_*.py`, `_is_retro_protected_path`, non-allowlisted paths, empty diff, or `diff-tree` error — even when referencing a known ceremony key; zero product-key pollution (`ATT-10521`/`ATT-10104`, `ATT-9545`/`ATT-9882`/`ATT-10795` excluded); `gate_and_audit_checks.py <= 1,500` & `commit_hygiene.py <= 1,500` LoC (`TST-PRO-188.1`); stdlib-only; `0` net-new `tools/*.py`; `0` `app/src/**` edits.
* **Concurrency & File-I/O Ownership**: Pure synchronous read-only `os.listdir`/`open` and `git diff-tree`/`git log` subprocess calls (`timeout=30`); zero threads, background tasks, or lock acquisition; existing `_log_swallowed_exception` diagnostics only.
* **Failure & Rollback Behavior**: Any `git diff-tree` failure returns `None` and fails closed (`is_weekly_chore = False`, `is_metrics_chore = False`, no `ceremony_keys` extraction); malformed/unreadable `po_deviation_*.md` logs a warning and skips without crashing; all edits stay isolated on `feature/ATT-10999` until Stage 6 Cold Review `PASS`.
* **Explicit Test Contract & `@tst` Linkage (`TST-PRO-201.1`–`.2`)**:
  `python3 -m unittest tools/test_verify_requirement_governance.py tools/test_po_weekly_session.py tools/test_auto_gate.py tools/test_baseline_manager.py && python3 tools/verify_requirement_governance.py --base-ref sprint/2027-01-01_03_Nacht`
