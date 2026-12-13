# Stage 5 Verification Walkthrough - ATT-10506: Harden `_is_authentic_po_session_record` & Append-Only `po_sessions.jsonl`

**Ticket**: `ATT-10506` (`3 SP`, `Bug`, `tier-a`, `severity-major`) | **Parent Epic**: `ATT-232` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-13_02_Spät` | **Branch**: `feature/ATT-10506` (base `sprint/2026-12-13_02_Spät`) | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-13

---

## 1. Summary of Implemented Changes (`REQ-PRO-165.1`–`.4`)
* **`tools/verify_requirement_governance.py` (`11,649 / <= 11,650` LoC)**:
  1. *Syntactic & Git-Backed Authenticity (`REQ-PRO-165.1`)*: Split `_is_syntactic_po_session_record()` (requiring single-line `Human-Approved:` starting strictly with `Human-Approved:`, `rec["approver"]`, mandatory `baseline=<7-40 hex>` prefix-matching `baseline_sha`, and finite positive `minutes`) from `_validate_po_session_record()` / `_is_authentic_po_session_record()` (verifying real git commit resolution via `git rev-parse --verify <sha>^{commit}`, reachable session commit carrying exact trimmed trailer line, `git merge-base --is-ancestor`, per-week `po_sessions.jsonl` snapshot binding, and anti-agent-contamination rejecting `Agent-Role:`/`Agent-Model:`/`AI-Role:`/`Jira-Actor:` without human-verified `Interactive-PO:`).
  2. *Pinned Pre-Q50-07 Legacy Verification*: Narrowly pinned `2026-KW47` (`15917fac` -> `42075fc9`) and `2026-KW48` (`3d0dfa29` -> cumulative `9341a99f`) bound to `"Rainer Blind (PO)"` with live commit/ancestry/reachability/trailer checks; zero exemption for `2026-KW49+` or synthetic/modified records.
  3. *Full-Ledger & Diff-Guard Hardening (`REQ-PRO-165.1`, `.2`)*: Added `verify_po_sessions_ledger()` auditing every `APPROVED` row (rejecting hidden forged rows, malformed JSON, and cross-week session-commit replay outside pinned `KW48`/`KW49` on `9341a99f` while skipping git checks on `NOT_PERFORMED`). Hardened `verify_work_product_headers()` to catch `po_sessions.jsonl` deletion, enforce prefix append-only immutability (`PO_SESSION_APPEND_ONLY_CUTOFF_TS = 1796674671`) without premature `break`, and run ledger/diff checks even when `0` governed docs exist.
  4. *Signed-Commit Opt-In (`REQ-PRO-165.4`)*: Added `--require-signed-po-commits` / `ATT_REQUIRE_SIGNED_PO_COMMITS=1` (`%G? in ('G','U')`) forwarded across `--check-reviews`, `--check-doc-headers`, and `verify_governance()`, with transparent unsigned-commit advisories in default `--check-reviews`.
* **`tools/po_weekly_session.py` (`655 / <= 665` LoC)**: Rewrote `save_po_session_record()` for bare-path-safe atomic byte-preserving append-only writes (`supersedes_recorded_at`/`supersedes_status`), added real-commit `baseline_sha` & finite-minutes validation in `record_po_session(..., performed=True)` with `require_trailer_commit=False` pre-commit staging in `stamp_approved_baseline_in_docs()`, idempotent `ensure_weekly_session_truthfulness()`, and latest-row-per-week `get_last_approved_baseline_sha()`.
* **`tools/method_scorecard.py` (`2,323 / <= 2,325` LoC)**: Updated `read_po_minutes()` to `.strip()` `iso_week` and return finite positive minutes strictly from the latest `APPROVED` row per `iso_week` (no double-counting or non-`APPROVED` leakage).
* **Stage 6 Bounce 1/5 Heal (`91000ad0`)**: Bound `_validate_po_session_record()` snapshot validation via canonical `_po_session_row_signature()` (`baseline_sha`, `approver`, `human_approved_trailer`, `minutes`, `notes`, `recorded_at`) so forged same-week rows cannot piggyback on earlier PO commits; made `_inspect_git_path_signoff()` and the `verify_work_product_headers()` diff guard contamination-aware + exact-trailer-matched per new `APPROVED` row; hardened `read_po_minutes()`; added temp-git-repo regression tests for Findings 1–3 (`--weekly --check-doc-headers` = `0` errors).

---

## 2. Verification Evidence & Traceability (`TST-PRO-165.1`–`.4`)
| Check / Suite | Scope & `@tst` Coverage | Result |
| :--- | :--- | :---: |
| `python3 -m unittest discover -s tools -p 'test_*.py'` | Full Python suite incl. `TestPoSessionAuthenticityAndAppendOnlyLedger` (`@tst("TST-PRO-165.1")`–`.4`), `test_po_weekly_session.py` (`@tst("TST-PRO-165.2")`/`.3`), `test_method_scorecard.py` (`@tst("TST-PRO-165.3")`), `test_baseline_manager.py`, `test_sprint_metrics.py` | **996/996 PASS** (`618.8s`, `0` fail, `0` err) |
| `python3 tools/verify_requirement_governance.py --sync-indexes && --base-ref sprint/2026-12-13_02_Spät` | Living-doc parity, Q1–Q5 quality (`REQ-PRO-165`), 74 work-product headers, git hygiene | **PASS (exit 0)** |
| `python3 tools/verify_requirement_governance.py --check-reviews` | Live KW47/KW48/KW49 git-backed ledger audit + transparent unsigned-commit advisories | **PASS (exit 0)** |
| `python3 tools/auto_gate.py --ticket ATT-10506 --tier tier-a --base-ref sprint/2026-12-13_02_Spät --write-bundle --advance-jira` | Automated tier-a gate, LoC budgets, dependent tests, SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10506/`) | **PASS -> `Final Review (Agent)`** |

* **On-Device / Emulator Check**: `N/A — Non-UI Python governance tooling only` (`0` edits under `app/` or `values*/strings*.xml`).
* **Living Docs Promoted**: `REQ-PRO-165` (`req_process_stability_part3.md` v`1.0.82`) and `TST-PRO-165` (`tst_process_stability_part2.md` v`1.0.200`) promoted to `[Verified]`; master indexes synced cleanly.
