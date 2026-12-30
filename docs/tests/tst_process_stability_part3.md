# Living Test Specification: Engineering Process, Stability & Architecture (Part 3 of 3)

**Document ID**: `DOC-TST-PRO-P3`  
**Version**: 1.0.0  
**Status**: Reviewed  
**Approver**: Pending PO Sign-Off  

**Domain**: `process_stability_part3`  
**Prefixes**: `ARC`, `BLD`, `BUG`, `INT`, `LIV`, `LOG`, `MAN`, `NFR`, `PRO`, `REG`, `SEC`, `STB`, `STR`, `TOOL`, `TST`  
**Scope**: ASPICE governance, infinite context, crash stability, build architecture, security, and developer tools.  
**Total Tests**: 1

---

### TST-PRO-193: **Stage 6 Resumed Bounce Outage-Probe Chronology, Isolated Heavy Replay `2400s` Timeout Floor & Parallel Lane Refill Verification Suite (`ATT-11028`)** [Verified]
- **Target Release**: `V5.0.1`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit, Review
- **Requirement(s)**: `REQ-PRO-193` (`REQ-PRO-193.1`, `REQ-PRO-193.2`, `REQ-PRO-193.3`)
- **Component**: `tools/test_jira_util.py`, `tools/test_auto_gate.py`, `tools/verify_skills.py`, `tools/verify_requirement_governance.py`
- **Jira**: `ATT-11028`
- **Test Description**:
  1. *Resumed Bounce Outage-Probe Chronology & First-Pass Guard Verification (`TST-PRO-193.1`, `tools/test_jira_util.py`)*:
     • Verify offline behavioral unit tests (`TestATT11028BounceOutageProbeChronology` with mocked Jira + `agentapi` resolver): (a) accept resumed reviewer `R` with prior `[FINAL REVIEW (AGENT) — BOUNCE 1/5]` (`conv_id=R`) when refreshed Sonnet `M405` + Opus `M402` probes (`0` steps) satisfy `p_dt > prior_bounce_dt` and `180s <= current_utc - p_dt <= 3600s` (including multi-bounce latest-timestamp matching and same-window pre-bounce circuit-breaker reuse); (b) reject first-time reviewer without prior bounce (`exit 1`), replacement reviewer `R2 != R` (`exit 1`), missing/unparseable bounce `created` (`exit 1`), pre-bounce probe `rev_dt < p_dt <= prior_bounce_dt` (`exit 1`), under-stalled refreshed probe (`current_utc - p_dt < 180s`, `exit 1`), future refreshed probe (`exit 1`), expired refreshed probe (`> 3600s`, `exit 1`), and asymmetric mixed probes where one probe violates chronology (`exit 1`). Tag `@tst("TST-PRO-193.1")`.
  2. *Isolated Heavy Replay `2400s` Timeout Floor & `TimeoutExpired` Handling Verification (`TST-PRO-193.2`, `tools/test_auto_gate.py`)*:
     • Verify offline behavioral unit tests (`TestATT11028IsolatedHeavySuiteTimeoutFloor` with mocked `_run_cmd`): (a) `resolve_android_batch_timeout()` raises default (`1800s`) and low `--cmd-timeout` (`1500s`) to `>= 2400s` exclusively for `ISOLATED_HEAVY_SUITES` (`OfflineTelemetryCorpusSlowReplayTest`) while retaining `1800s` / `1500s` for non-heavy batches; (b) higher `--cmd-timeout` (`3600s`) is preserved without capping down; (c) positive `ATT_ISOLATED_HEAVY_SUITE_MIN_TIMEOUT_SEC` overrides the heavy floor while malformed/non-positive env falls back safely to `2400s`; (d) `run_android_tests()` passes computed per-batch timeouts to `_run_cmd()`, converts `subprocess.TimeoutExpired` into a structured `rc = 124` failure, and CLI `--cmd-timeout` threads through `main()`/`run_automated_gates()` (rejecting `<= 0`). Tag `@tst("TST-PRO-193.2")`.
  3. *Skill & Governance Parity Verification (`TST-PRO-193.3`, `tools/verify_skills.py`, `tools/verify_requirement_governance.py`, `tools/test_jira_util.py`)*:
     • Verify `python3 tools/verify_skills.py`, `python3 tools/verify_requirement_governance.py`, and `python3 -m unittest tools/test_jira_util.py tools/test_auto_gate.py` pass `100%` (including `TestAtt10282JiraModularizationAndHygiene` enforcing `tools/_jira/stage_gates.py <= 1,500` LoC and zero silent `except: pass`), and review-verify parallel post-PASS `pack-sprint --lanes 3` + Author dispatch guidance across `.agents/skills/{sprint-planner,schicht-orchestrator,stage6-final-review}/SKILL.md` without adding brittle live-markdown assertions (`Rule 8.10` `tools/` Testing Policy). Tag `@tst("TST-PRO-193.3")`.

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.0` | 2026-12-30 | Lane 3 Author (`ATT-11028`, `--as agent1`) | `ATT-11028` | Created `tst_process_stability_part3.md` (since `tst_process_stability_part2.md` reached `3,999 / 4,000` lines) and added `[Verified]` `TST-PRO-193` (`TST-PRO-193.1`–`.3`, symmetric with `REQ-PRO-193` `v1.0.172`, `@tst`-linked in `tools/test_jira_util.py` & `tools/test_auto_gate.py`) after `215/215` targeted Python tests PASS (`0` failed, `0` skipped), `verify_skills.py` `13/13` PASS, and `auto_gate.py --write-bundle`. |
