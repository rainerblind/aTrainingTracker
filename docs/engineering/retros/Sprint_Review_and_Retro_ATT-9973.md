# Sprint Review & Retrospective: Schicht 2026-11-30_03_Nacht (ATT-9973)

**Document ID**: `DOC-RETRO-497`  
**Version**: 1.0.0  
**Status**: Reviewed  
**Approver**: Pending PO Sign-Off  
**Sprint**: `2026-11-30_03_Nacht` (ID `497`, Window `22:00–05:00 CET`, `aaa-v2` Governance v1.0.27)  
**Date**: `2026-12-01`  
**Governing Ticket**: `ATT-9973` | **Rolling Weekly Retro**: `ATT-9947` (`2026-KW49`)

---

## 1. Delivered Scope & Story-Point Velocity (`REQ-PRO-029`)

| Status | Tickets | Story Points | Keys |
| :--- | :---: | :---: | :--- |
| **Delivered (`Final Review (Human)` -> `453`)** | **5** | **18.0 SP** | `ATT-9941` (3 SP, `tier-b`), `ATT-9944` (5 SP, `tier-b`), `ATT-9940` (3 SP, `tier-a`), `ATT-9943` (5 SP, `tier-a`), `ATT-9967` (2 SP, `tier-c`) |
| **Preserved Hot WIP Carryover** | **2** | **10.0 SP** | `ATT-9939` (5 SP, `tier-a`, `Final Review (Agent)`, `feature/ATT-9939` @ `b532c494`), `ATT-9971` (5 SP, `tier-a`, `Implementation` Bounce 1/5, `feature/ATT-9971` @ `19b35189`) |
| **Returned Untouched (`447`)** | **0** | **0.0 SP** | None |
| **Active Work Total** *(excl. `ATT-9973`)* | **7** | **28.0 SP** | **64.3% SP throughput (`18.0 / 28.0 SP`)** — 100% of remaining `10.0 SP` completed Stage 5 & `auto_gate` (`ATT-9939` Stage-6-ready; `ATT-9971` 2 concise Bounce-1 fixes) |

* **Architectural & Stability Impact**: Completed 4 of 5 `ATT-8313` `tracker/` remediation tickets (`ATT-9941`, `ATT-9944`, `ATT-9940`, `ATT-9943`, plus `ATT-9939` Stage-6-ready), shrinking `TrackerService.java` from `3,217` to **`3,020 / 3,220` LoC** (`-197` LoC), breaking the `tracker/` $\leftrightarrow$ `ui.aftermath` package cycle (`tracker.model`), eliminating Main-thread SQLite I/O, and codifying pre-`kill_all` WIP snapshotting + `pack-sprint` upstream dependency guarding (`ATT-9967`).
* **Lean Tier-2 Integration Gate (`bb220664`)**:
  * **Android Unit Tests (2-Batch Merged, `ATT-9900`)**: **`1,474 / 1,474` PASS (`0` failures across `261` merged JUnit XML suites)** (`docs/engineering/test_evidence/sprint_2026-11-30_03_Nacht.md`).
  * **Static Analysis & Linters**: `:app:assembleDebug` + `:app:compileDebugAndroidTestKotlin` + `:app:pmdMain` (`62/62` baseline, `0` new) + `:app:detekt` (`8,185/9,153` baseline, `0` unbaselined) + `5/5` Python safety linters PASS.
  * **Python Tooling & Governance**: **`777 / 777` PASS** (`tools/test_*.py`) + `verify_requirement_governance.py` EXIT `0`.
  * **Physical Device Deploy (`Rule 7.6`)**: Deployed commit-stamped APK **`5.0.0-dev-bb220664`** cleanly to physical **`Pixel 10` (`66020DLCR002FL`)**; debug heap hygiene verified clean (`0` HPROF, `0` CSV).

---

## 2. Quantitative Sprint Scorecard & PA 4.2 SPC Root-Cause Analysis (`REQ-PRO-038`, `REQ-PRO-060`)

| Metric | Value | SPC Control Band (`n=27`) | Status |
| :--- | :---: | :---: | :---: |
| **Velocity / Throughput** | `18.0 SP` (`5/8` incl. retro) | `6.57–36.77 SP` / `3.06–15.61` tickets | In Control |
| **Gate 3 FTPR (`tier-a`)** | `0.0%` (`0/4` 1st-pass; `4/4` passed Rev 2) | `Insufficient Sample (n=4)` | Informational |
| **Stage 6 Cold Review FTPR** | **`66.7%`** (`4/6` 1st-pass; `ATT-9943` healed B2, `ATT-9971` B1 carryover) | — | Healthy |
| **End-to-End FTPR (Gates 1–6)** | `40.0%` | `25.84%–79.50%` | In Control |
| **Bug Resolution Rate (SUP.9)** | `75.0%` (`3/4`; `ATT-9939` open in `Final Review (Agent)`, avg age `1.1d`, `>7d=0`) | — | Healthy |
| **Human Acceptance Rate** | `0.0%` (`0/8` terminal `Erledigt`) | LCL `80.58%` | **PA 4.2 Special Cause Variation** |

### PA 4.2 RCA: `HUMAN_ACCEPTANCE = 0.0%`
* **Root Cause**: Structural timing artifact of autonomous 3-Schicht cadence (`Rule 2.2` / `Rule 3.1.3`): all 5 delivered tickets complete at `Final Review (Human)` and are archived into `Bereit für PO Abnahme` (`453`) for asynchronous PO review & the weekly PO decision session (`ATT-9947`), so terminal `Erledigt` is deterministically `0.0%` at autonomous `05:00 CET` closeout.
* **Countermeasure**: Keep truthful `0.0%` measurement without synthetic approvals (`ATT-9516`); track open weekly PO deviation (`2026-KW48 NOT_PERFORMED`) transparently in `ATT-9947` for PO review.

---

## 3. Retrospective Insights & Process / Tooling Proposals (`Rule 2.7` Allowlist Compliant)

1. **`parallel_sprint_lock.py` `LOCK_NB` Starvation Under 3-Lane Load (`ATT-9966` — High Priority)**:
   * Observed repeatedly during `ATT-9941` merge (`task-66` 600s + `task-78` 1200s timeouts) and `ATT-9943` Stage 6 (`23m` wait while holding `/tmp/att_emulator.lock`): `parallel_sprint_lock.py`'s `LOCK_NB` + `sleep(1)` polling is starved by `./gradlew`'s kernel-blocking `flock -w 600`. Temporary coordinator workaround (`flock -w 600 /tmp/att_build_merge.lock true` before `parallel_sprint_lock.py`) worked cleanly. **Proposal**: Prioritize queued `ATT-9966` in `2026-12-01_01_Früh` (already top-ranked in `447` for `ATT-232`).
2. **Continued Anthropic Upstream Outage (`RISK-011`)**:
   * Authentic `claude-sonnet-5-5-high` (`efdf6cbf-a9c4-4717-baf0-82893ffca931`, `100%` quota) remained stuck at `0` assistant turns for 3+ hours. Transparently tagged Cold **Gemini 4 Neon High** fallback (`--fallback-reason=anthropic_upstream_unresponsive`) caught 5 genuine concurrency/state bugs on `ATT-9943` B1, 1 tautological test on `ATT-9943` B2, and 2 real mode/race bugs on `ATT-9971` B1. **Proposal**: Add a 5-minute zero-step probe timeout guideline before invoking the tagged fallback in `stage6-final-review/SKILL.md` (deferred to weekly PO review per `Rule 2.7`).
3. **Gate 3 Pre-Coding ROI**:
   * All 3 new `tier-a` tickets (`ATT-9940`, `ATT-9939`, `ATT-9971`) received 1st-pass Gate 3 `REVISION` catching 11 real architectural/concurrency/design defects before editing `app/src/` (generation clobbering, 4-arg `endWorkout` test override hooks, `AppModalBottomSheet` §5.3/§5.8), directly enabling 1st-pass Stage 6 PASS on `ATT-9940` and clean `auto_gate` on `ATT-9939`.
4. **Living Doc Shard Headroom Warning**:
   * `docs/requirements/req_process_stability_part2.md` is at ~`3,925 / 4,000` lines (`ATT-9939` pushes it to `3,952 / 4,000`). **Proposal**: Plan a `req_process_stability_part3.md` shard split ticket before adding >2 more `REQ-STB`/`REQ-PRO` specs.

---

## 4. QA Findings & Corrective Actions (`REQ-PRO-091.4`, `REQ-PRO-092.6`)

* **QA Process-Compliance Audit (`docs/engineering/qa_audits/sprint_2026-11-30_03_nacht.md`)**: **COMPLIANT (`2 / 2`, `0` CAs)** across dynamically sampled tickets `ATT-9940` (`tier-a`) and `ATT-9967` (`tier-c`) (`--as qa`, `gemini-4-neon-high`, provisional credential isolation disclosed).
* **Open CA / Multi-Sprint PO Escalation Check**: `0` new CAs created; `0` unresolved QA non-conformances > 2 sprints (prior Sprint 496 QA audit was also `2/2 COMPLIANT`).
* **Gate Verdict Spot-Check (`REQ-PRO-092.6`)**: Spot-checked `ATT-9974` (Gate 3 `ATT-9940`), `ATT-9943` Stage 6 B1/B2/PASS, and `ATT-9944` Stage 6 PASS against git commits (`3e2d66e2`, `a3c5af14`, `bdb6fa9e`): `0%` false-pass rate — every `REVISION`/`BOUNCE` cited exact `File:Line` evidence verified against production code, and every `PASS` matched fresh targeted test & emulator verification evidence.
