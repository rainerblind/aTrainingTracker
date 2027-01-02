# Stage 5 Verification Walkthrough: ATT-10999 — Fail-Closed `chore(weekly)` Per-Ticket Evidence Exemption & Offline Rolling-Retro Key Discovery

**Ticket**: [ATT-10999](https://rainerblind.atlassian.net/browse/ATT-10999) (`1 SP`, `Bug`, `tier-a`, `severity-major`) | **Epic**: `ATT-232` (Process) | **Target Release**: `V5.0.1`  
**Branch**: `feature/ATT-10999` (rebased onto `sprint/2027-01-01_03_Nacht` @ `a07ea4e6`) | **Gate 3**: `ATT-11151` (`PASS`)  
**Requirements / Tests**: `REQ-PRO-201` (`.1`–`.2`) / `TST-PRO-201` (`.1`–`.2`) `[Verified]` | **Author**: AI Agent 1 (Lane 2 Author) | **Date**: 2027-01-02

---

## 1. Implementation Summary (Gate 3 Plan + Guardrails G1–G3)
* **`tools/_governance/commit_hygiene.py`** (`1,242 -> 1,290` LoC, `<= 1,295` plan budget / `<= 1,500` `TST-PRO-188.1` cap):
  * Added `_WEEKLY_CHORE_SUBJECT_RE`, `_WEEKLY_PO_DEVIATION_FILE_RE`, `_WEEKLY_RETRO_MARKER_RE`, `_get_commit_changed_files_checked()` (logs via `_log_swallowed_exception` and returns `None` on error, `0` silent `except`), and `_is_non_code_weekly_chore_files()` (requires non-empty changed-file list strictly within `_is_retro_allowlisted_path()` and disjoint from `_is_gated_code_or_test_path()` & `_is_retro_protected_path()`).
  * Extended `_CEREMONY_SUBJECT_OUTER_LEAD_RE` & `_CEREMONY_SUBJECT_LEAD_KEY_RE` to support `weekly` alongside `ceremony[12]|baseline` while preserving product-classification negative lookaheads.
  * Extended `_collect_retro_ceremony_ticket_keys()` to discover rolling `Wochen Review & Retro` keys offline before `Sprint_Review_and_Retro_<KEY>.md` exists from: (a) explicit `Wochen Review & Retro` / `rolling weekly retro` markers strictly inside `docs/engineering/reviews/po_deviation_<YYYY>-KW<ww>.md` (excluding `po_deviation_ATT-*.md` and generic references such as `ATT-9545`), and (b) `chore(weekly)` git commits (excluding `_NON_RETRO_BASELINE_RE`) strictly when `gov._is_non_code_weekly_chore_files(gov._get_commit_changed_files_checked(...))` is `True`.
* **`tools/_governance/gate_and_audit_checks.py`** (`1,468 -> 1,462` LoC, **`-6` LoC**, `<= 1,480` plan budget / `<= 1,500` cap):
  * Deduplicated both inline `diff-tree` blocks through `gov._get_commit_changed_files_checked(cwd, sha)` and added fail-closed `is_weekly_chore` exemption (`gov._WEEKLY_CHORE_SUBJECT_RE` + `gov._is_non_code_weekly_chore_files`).
  * Added `failed_chore_path_guard` blocking keyless fallthrough (emits explicit `ERROR:`), `ceremony_keys` fallthrough (even on known rolling retro key `ATT-10812`), and `active_feature_ticket == key` skip (G2), while preserving `"manifest missing"` diagnostics (`ATT-10104` / `ATT-9958`).
* **`tools/verify_requirement_governance.py`** (`817 -> 822` LoC, `<= 825` budget): Re-exported `_WEEKLY_CHORE_SUBJECT_RE`, `_WEEKLY_PO_DEVIATION_FILE_RE`, `_WEEKLY_RETRO_MARKER_RE`, `_get_commit_changed_files_checked`, and `_is_non_code_weekly_chore_files` for `gov.*` dual-alias facade parity (`TST-PRO-188.1`).
* **`tools/test_verify_requirement_governance.py`** (`10,975 -> 11,085` LoC, `+110 <= +130` budget): Added `TestATT10999WeeklyChoreExemptionAndRetroDiscovery` (`@tst("TST-PRO-201.1")`, `@tst("TST-PRO-201.2")`, `Rule 8.10.3` synthetic tempdirs only, incl. G2 active-feature-branch & G3 mocked `diff-tree -> None` + `--allow-empty` fail-closed tests).

---

## 2. Verification & Evidence Matrix (Tier 1 Targeted Python + Governance Scope)
| Check / Suite | Scope & Command | Result | Evidence |
| :--- | :--- | :---: | :--- |
| **New `ATT-10999` Behavioral Tests** | `python3 -m unittest tools.test_verify_requirement_governance.TestATT10999WeeklyChoreExemptionAndRetroDiscovery -v` | **PASS (`2/2`)** | `@tst("TST-PRO-201.1"`–`.2")`, synthetic tempdirs |
| **Targeted Python Governance Suites** | `python3 -m unittest tools/test_verify_requirement_governance.py tools/test_po_weekly_session.py tools/test_auto_gate.py tools/test_baseline_manager.py` | **PASS (`372/372`)** | `0` failures, `0` errors, `0` skips (`136.87s`); includes `TST-PRO-188.1` (`<= 1,500` LoC & `0` silent `except`) |
| **Live Incident Commit Re-Verify** | `verify_post_cutoff_ticket_evidence_bundles(refs_to_check=["6c75ffdd"])` | **PASS** | `1` non-code `chore(weekly)` commit (`ATT-10812`) exempted |
| **Requirement Quality & Traceability** | `python3 tools/verify_requirement_governance.py --base-ref sprint/2027-01-01_03_Nacht --check-req-quality --offline` | **PASS** | `REQ-PRO-201` <-> `TST-PRO-201` `[Verified]`, `v1.0.201`/`v1.0.28`, indexes synced |
| **Automated Gate & SHA-256 Bundle** | `python3 tools/auto_gate.py --ticket ATT-10999 --tier tier-a --base-ref sprint/2027-01-01_03_Nacht --write-bundle --advance-jira --as agent1` | **PASS** | [`docs/engineering/test_evidence/tickets/ATT-10999/manifest.json`](../test_evidence/tickets/ATT-10999/manifest.json) |
| **Android / Emulator / UI** | `INSTALL_REQUIRED=false` (`0` `app/src/**`, `0` `strings*.xml`, `0` `.agents/**`, `0` new `tools/*.py`) | **N/A** | Python governance verifier & tests only |

---

## 3. LoC & Rule 8.10 Compliance Summary
* `tools/_governance/gate_and_audit_checks.py`: `1,468 -> 1,462` LoC (`<= 1,480` budget, `<= 1,500` `TST-PRO-188.1` cap).
* `tools/_governance/commit_hygiene.py`: `1,242 -> 1,290` LoC (`<= 1,295` budget, `<= 1,500` `TST-PRO-188.1` cap).
* `tools/verify_requirement_governance.py`: `817 -> 822` LoC (`<= 825` budget, `<= 2,500` cap).
* `tools/test_verify_requirement_governance.py`: `10,975 -> 11,085` LoC (`<= 11,105` budget; `Rule 8.10.3` synthetic tempdirs only).
* Net-new `tools/*.py` scripts: `0` (`Rule 8.10.2`); `app/src/**` edits: `0`; `strings*.xml` edits: `0`.
