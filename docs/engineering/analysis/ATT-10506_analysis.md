# Stage 1: Problem Domain & Root Cause Analysis - ATT-10506: Harden `_is_authentic_po_session_record` & Append-Only `po_sessions.jsonl`

**Ticket**: `ATT-10506` (`3 SP`, `Bug`, `tier-a`, `severity-major`) | **Parent Epic**: `ATT-232` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-13_02_Spät` | **Branch**: `feature/ATT-10506` (base `sprint/2026-12-13_02_Spät`) | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-13

---

## 1. Problem Domain, Root Cause Analysis & Historical Git Audit
* **Root Cause (Finding `Q50-07`, `docs/engineering/qa_audits/weekly_qa_2026_KW50.md:154,170`)**:
  1. *Syntactic-Only Authenticity Validator*: `_is_authentic_po_session_record(rec)` (`tools/verify_requirement_governance.py:8393-8414`) validates only dict shape, `iso_week`/`baseline_sha` hex regex, `_is_human_approver()`, `_HUMAN_TRAILER_RE`, and `minutes > 0`. Feeding a synthetic `APPROVED` row with nonexistent SHA `deadbeefdeadbeef` returns `True`. `load_authentic_po_sessions()` (`:8416-8439`) never passes `repo_root` to git verification, and `verify_independent_reviews()` (`:2190-2322`) never audits `APPROVED` rows in `po_sessions.jsonl` for git backing.
  2. *In-Place Ledger Overwrite*: `save_po_session_record()` (`tools/po_weekly_session.py:49-59`) filters out `[r for r in rows if r.get("iso_week") != week]` and rewrites the file, causing commit `9341a99f` (`2026-12-07 21:17:51 +0100`, `ts=1796674671`) to erase historical `NOT_PERFORMED` rows for `2026-KW48` and `2026-KW49` in place instead of appending superseding rows. `verify_work_product_headers()` (`:9012-9032`) checks `Human-Approved:` trailers on newly added `APPROVED` rows but does not enforce prefix append-only immutability.
  3. *Shared Author Identity & Unsigned Commits*: Host `git config` sets `Rainer Blind <rainer.blind@gmail.com>` with no signing key (`%G? == N` on `42075fc9` and `9341a99f`); autonomous agent commits share the same git author, so plain trailer text cannot cryptographically prove human authorship without commit signing or distinct identities.
* **Live Historical Git Compatibility Audit (`docs/engineering/reviews/po_sessions.jsonl` on `sprint/2026-12-13_02_Spät`)**:

| Week | `baseline_sha` | Real Commit & Ancestry | Backing Git Commit & Trailer Evidence | Compatibility Treatment |
| :--- | :--- | :--- | :--- | :--- |
| `2026-KW47` | `15917fac...` | Real; `15917fac -> 42075fc9 -> HEAD` | `42075fc9` (`ts=1795342761`) has `Human-Approved: Rainer Blind (PO)`; tag `po-approved/2026-KW47` has full `baseline=15917fac...` | Pinned pre-Q50-07 legacy entry (`_PRE_CUTOFF_LEGACY_PO_SESSIONS`); live git commit + ancestry + `Human-Approved:` verified |
| `2026-KW48` | `3d0dfa29...` | Real; `3d0dfa29 -> 01b17236 -> 9341a99f -> HEAD` | Cumulative catch-up commit `9341a99f` (`ts=1796674671`) carries `Human-Approved: ... baseline=01b17236...` (no commit carries `baseline=3d0dfa29...`) | Pinned pre-Q50-07 cumulative entry; live git commit + `is-ancestor(3d0dfa29, 9341a99f)` + `Human-Approved:` verified |
| `2026-KW49` | `01b17236...` | Real; `01b17236 -> 9341a99f -> HEAD` | `9341a99f` carries exact `Human-Approved: Rainer Blind (PO) 2026-12-07 baseline=01b17236f5f01752646eaacb4acc2d1d321a6f8c`; all 72 governed docs point here | **100% strict verification (zero exemption)**; all `2026-KW49+` and any modified/new/synthetic records strictly verified |

---

## 2. Independent Peer Review & Verification (4-Augen-Prinzip)
* **Distinct Scope vs. `ATT-10278` (G-03)**: `ATT-10278` G-03 guards unguarded agent invocations of `record-session --approver` / non-finite `--minutes` / atomic file writes. `ATT-10506` independently hardens authenticity verification (`_is_authentic_po_session_record`, `verify_po_sessions_ledger`, `verify_work_product_headers`, `verify_independent_reviews`), append-only ledger semantics across writers/readers/verifiers, and signed-commit / distinct-PO-trailer evaluation.
* **4 Subtle Edge Cases Uncovered by Codebase Audit**:
  1. *Pre-Commit Staging Flow (`po_weekly_session.py:438-448`)*: `record_po_session(..., stamp_all=True)` writes `po_sessions.jsonl` and calls `stamp_approved_baseline_in_docs()` **before** the PO runs `git commit` with `Human-Approved:`. Thus `record_po_session()` must verify `baseline_sha` resolves to a real git commit (`rev-parse --verify <sha>^{commit}`) and pass `require_trailer_commit=False` during staging, whereas `_is_authentic_po_session_record()` / `load_authentic_po_sessions()` / verifiers default to `require_trailer_commit=True` (fail-closed on uncommitted/synthetic rows).
  2. *Diff Guard Bypass Trap (`verify_requirement_governance.py:8888-8909`)*: `_approved_session_keys()` detects forged `APPROVED` rows in `po_sessions.jsonl` diffs. It must keep using syntactic `_is_syntactic_po_session_record()` so fake-SHA forged rows (`1111222233334444`) are still caught as newly added `APPROVED` rows and blocked.
  3. *Append-Only Reader Side-Effects (`Rule 68`)*: `collect_open_po_session_deviations()` (`:2100`) and `read_po_session_status_and_deviations()` (`method_scorecard.py:357`) already resolve latest row per `iso_week`, **but** `method_scorecard.read_po_minutes()` (`:327-342`) sums all rows (double-counting superseded `APPROVED` rows), `po_weekly_session.get_last_approved_baseline_sha()` (`:62-67`) scans all rows, and `ensure_weekly_session_truthfulness()` (`:491-502`) must be idempotent when latest status is already `NOT_PERFORMED`. All readers must use latest-row-per-week resolution.
  4. *KW50 `--weekly` Cutoff Trap*: Commit `9341a99f` (`ts=1796674671`, `2026-12-07`) lies inside KW50 `--weekly`. Pinning `PO_SESSION_APPEND_ONLY_CUTOFF_TS = 1796674671` prevents a retroactive KW50 `--weekly` false positive while enforcing strict prefix append-only on every post-cutoff commit and dirty tree (`cutoff_ts=0` in tests).
* **Signed Commits & Distinct PO Trailer Evaluation (AC 3)**:
  * *Cryptographic signing (`%G? in ('G','U')`)* provides true non-repudiation even when agent and PO share OS/git identity, but cannot be hard-required by default today (`0` signed commits, no signing key configured). Implementation: add opt-in `require_signed=False` / `--require-signed-po-commits` / `ATT_REQUIRE_SIGNED_PO_COMMITS=1` verifying `%G? in ('G','U')`, and surface unsigned-commit advisories in `--check-reviews`.
  * *Distinct PO trailer & anti-agent-contamination (enforced by default)*: require the session commit's exact `Human-Approved:` line to match `rec["human_approved_trailer"]` (approver + `baseline=<sha>`), reject synthetic approvers, and reject session commits carrying autonomous agent trailers (`Agent-Role:`, `AI-Role:`, `Jira-Actor:`) without explicit `Interactive-PO:`.

---

## 3. Scope Grounding, Non-Goals & Complexity Audit
* **In-Scope**: Hardening `_is_authentic_po_session_record()`, `load_authentic_po_sessions()`, `verify_po_sessions_ledger()`, `verify_work_product_headers()`, `verify_independent_reviews()`, `po_weekly_session.py` append-only writer + latest-row readers, `method_scorecard.read_po_minutes()` latest-row resolution, and comprehensive offline unit tests (`tools/test_verify_requirement_governance.py`, `tools/test_po_weekly_session.py`, `tools/test_method_scorecard.py`).
* **Out-of-Scope**: Modifying host `~/.gitconfig` or generating GPG/SSH keys; altering historical git commits or `po_sessions.jsonl` history; `ATT-10278` G-01/G-02/G-03 `jira_util`/`extract_pixel_field_evidence`/`run_sys4_apk_integration` fixes; Android `app/` source or UI strings (`N/A - 0 string changes`).
* **Sizing & Tier**: `3 SP` confirmed (`<= 5 SP` Fibonacci ceiling); **`tier-a`** (`severity-major` governance honesty control) confirmed per Rule 8.3 (strict Code Lock until Gate 3 PASS).

---

## 4. Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
* **Original Requirement ID & Target**: Net-new `REQ-PRO-*` refining `REQ-PRO-120.2` (work-product & `po_sessions.jsonl` human-only approval verifier) and `REQ-PRO-142.3` (weekly PO review truthfulness & open deviation surfacing).
* **Historical Origin & Commit Trace**: `ATT-8164` (`REQ-PRO-120.2`), `ATT-9516` (`REQ-PRO-142.3`), `ATT-9901` (`93c2717a`, introduced `_is_authentic_po_session_record()`), `ATT-10513` (`REQ-PRO-164.1`, commit-attributed sign-off).
* **Root Reason for Existing Formulation**: Lightweight syntactic checks enabled fast unit-testing of header mechanics without git fixtures while `save_po_session_record()` deduplicated weeks by rewriting `po_sessions.jsonl` to keep one row per week.
* **Preservation of Core Invariants**: Preserves all 72 governed docs' `2026-KW49 @ 01b17236` anchors, `REQ-PRO-120.2` anti-tampering diff checks, `REQ-PRO-142.3` truthful `NOT_PERFORMED` deviation surfacing (`test_baseline_manager.py`, `test_sprint_metrics.py`, `test_method_scorecard.py`), stdlib-only `tools/`, zero new `tools/*.py` files (`Rule 8.10`), and clean `sprint/2026-12-13_02_Spät` governance passes.

---

## 5. Change-Request Impact Analysis (`REQ-PRO-064` / ASPICE `SUP.10`)
* **Affected Requirements & `SYS.2`/`SYS.3` Impact**: Net-new `REQ-PRO-*` / `TST-PRO-*` in `docs/requirements/req_process_stability_part3.md` and `docs/tests/tst_process_stability_part2.md` (refining `REQ-PRO-120.2`, `REQ-PRO-142.3`). **SYS.2/SYS.3 Impact**: `N/A` — Python governance tooling only; zero changes to external hardware/BLE/ANT+/cloud interfaces or `SYSREQ-*`.
* **Affected Architecture Elements**: `tools/verify_requirement_governance.py`, `tools/po_weekly_session.py`, `tools/method_scorecard.py` (`read_po_minutes`), and unit test suites (`test_verify_requirement_governance.py`, `test_po_weekly_session.py`, `test_method_scorecard.py`).
* **Verification Impact & Test Surface**: Isolated temp-git-repo unit tests proving nonexistent SHAs (`deadbeefdeadbeef`), non-ancestor SHAs, missing/mismatched `Human-Approved:` commit trailers, agent-contaminated session commits, unsigned commits under `--require-signed-po-commits`, and in-place `po_sessions.jsonl` rewrites all FAIL while valid git-backed/appended superseding sessions and live `sprint/2026-12-13_02_Spät` checks PASS.
* **Risk Assessment & Invariants**: **HIGH (`tier-a`)** — false-positive risk on historical KW47/KW48 rows, KW50 `--weekly` (`9341a99f`), or existing temp-dir tests using fake SHAs. Mitigated by narrowly pinned live-git-verified legacy records (`KW47`/`KW48`), `PO_SESSION_APPEND_ONLY_CUTOFF_TS`, staged `require_trailer_commit=False` in `record_po_session --stamp-all`, updating temp-repo test fixtures to real git SHAs, Gate 3 audit, and Stage 6 Claude Cold Review.
