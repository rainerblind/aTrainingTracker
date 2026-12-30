# Stage 3: Implementation Plan — ATT-11028

**Ticket**: [ATT-11028](https://atrainingtracker.atlassian.net/browse/ATT-11028) | **Parent Epic**: [ATT-232](https://atrainingtracker.atlassian.net/browse/ATT-232) (*Process*) | **Risk Tier**: `tier-a`  
**Target Release**: `V5.0.1` | **Active Sprint**: `2026-12-30_02_Spät` | **Branch**: `feature/ATT-11028` | **Author**: Lane 3 (`agent1`) | **Date**: 2026-12-30  
**Requirement Mapping**: `REQ-PRO-193` (`.1`–`.3`) | **Test Mapping**: `TST-PRO-193` (`.1`–`.3`)

## 1. Problem & Traceability Summary
Eliminates three non-merge Schicht throughput bottlenecks identified in `ATT-11028`: (1) Stage 6 `final_review_verdict()` rejecting resumed bounced reviewers citing fresh post-bounce Sonnet+Opus outage probes (`REQ-PRO-193.1` <-> `TST-PRO-193.1`), (2) `OfflineTelemetryCorpusSlowReplayTest` timing out below `2400s` in `tools/auto_gate.py` (`REQ-PRO-193.2` <-> `TST-PRO-193.2`), and (3) sequential lane-refill stalls behind `--merge-ticket` across orchestration skills (`REQ-PRO-193.3` <-> `TST-PRO-193.3`).

## 2. Architectural Invariants, Concurrency & Failure/Rollback
* **Invariants**:
  1. **First-Pass `ATT-10790` / `ATT-10789` Intact**: First-time reviewers (no prior bounce by same `conv_id`), replacement reviewers (`conv_id != R`), unparseable bounce timestamps, and pre-bounce probes (`p_dt <= prior_bounce_dt`) remain bound by strict `rev_dt - p_dt >= 180s`; `M405`/`M402` `0`-step checks, `<= 60m` probe age, `> 5m` `--circuit-breaker`, and same-ticket stale reuse guards stay unmodified.
  2. **`Rule 8.10` Anti-Bloat & `tools/` Testing Policy**: Zero new `tools/*.py` scripts; `tools/_jira/stage_gates.py <= 1,500` LoC with zero silent `except: pass` (`tools/test_jira_util.py:6579`); all new unit tests are pure offline behavioral tests (zero live-markdown/PO-status/retro assertions).
  3. **Live Reachability (`Rule 81`) & Scope**: `_find_latest_prior_bounce_dt_for_reviewer` invoked directly by `stage_gates.final_review_verdict()`; `resolve_android_batch_timeout` invoked directly by `auto_gate.run_android_tests()` wired from `--cmd-timeout` CLI/API; zero `app/src/**`, `values*/strings*.xml`, or `tools/parallel_sprint_lock.py` edits.
* **Concurrency & Dispatcher Ownership**: Single-threaded synchronous Python CLIs (`stage_gates.py`, `auto_gate.py`); zero background threads or mutable global state. `auto_gate.run_android_tests()` runs `./gradlew` synchronously inside caller's `/tmp/att_build_merge.lock`. Skill guidance overlaps lock-free Stages 1–3 Author work (`Workspace: "share"`) with background `--merge-ticket` while preserving `pack-barrier` fences (`ATT-10901`) and lock order `/tmp/att_emulator.lock -> /tmp/att_build_merge.lock`.
* **Failure & Rollback Behavior**:
  * `stage_gates.py`: Fail-closed (`_die_stage6` -> `sys.exit(1)`) on missing/unparseable bounce `created`, mismatched `conv_id`, pre-bounce probe, `< 180s` stall, future `p_dt`, or `> 3600s` expiry; preserves offline fail-open when `agentapi` `created_at` is absent.
  * `auto_gate.py`: Invalid/non-positive `ATT_ISOLATED_HEAVY_SUITE_MIN_TIMEOUT_SEC` warns to `stderr` and falls back to `2400`; CLI `--cmd-timeout <= 0` fails via `parser.error()`; `subprocess.TimeoutExpired` in `run_android_tests()` maps cleanly to `rc = 124` + structured batch failure message (no unhandled crash).
  * **Rollback**: Branch-isolated (`feature/ATT-11028`); single `git revert` restores prior behavior with zero schema/state migration side effects.

## 3. Target LoC Budgets & Component Design
* **Living Detailed Design Impact (`docs/architecture/detailed_design/`)**: `None` (Python tooling/skills only). **UI Consistency**: `No UI changes.`

| File | Current LoC | Budget / Cap | Action |
| :--- | :---: | :---: | :--- |
| `tools/_jira/stage_gates.py` | `1,450` | `<= 1,490` (hard `<= 1,500`) | Update (`+~25` LoC) |
| `tools/auto_gate.py` | `6,315` | `<= 6,380` | Update (`+~50` LoC) |
| `.agents/skills/sprint-planner/SKILL.md` | `332` | `<= 340` | Update (`+~5` LoC) |
| `.agents/skills/schicht-orchestrator/SKILL.md` | `180` | `<= 185` | Update (`+~3` LoC) |
| `.agents/skills/stage6-final-review/SKILL.md` | `160` | `<= 172` | Update (`+~8` LoC) |
| `tools/test_jira_util.py` | `6,762` | `<= 6,900` | Update (`+~110` LoC) |
| `tools/test_auto_gate.py` | `6,367` | `<= 6,490` | Update (`+~100` LoC) |

## 4. Atomic Implementation Sequence (Stage 4 — Post-Gate-3 `PASS`)
1. **Step 1 — Resumed Bounce Probe Chronology (`tools/_jira/stage_gates.py`, `REQ-PRO-193.1`)**:
   * Add `_find_latest_prior_bounce_dt_for_reviewer(comments, norm_conv_id)` scanning `comments` for `ju.FINAL_REVIEW_BOUNCE_RE.search(body)` + `[STAGE6-PROVENANCE ...]` exact case-insensitive sanitized `conv_id == norm_conv_id` + parseable `comment.created`, returning `max(bounce_dts)` or `None`.
   * In `final_review_verdict()` (`:1221–1245`), compute `prior_bounce_dt = _find_latest_prior_bounce_dt_for_reviewer(comments, norm_conv_id)`. Per probe (`M405`, `M402`), when `prior_bounce_dt is not None and p_dt is not None and p_dt > prior_bounce_dt`, validate `0 <= stall_sec <= 3600` and `stall_sec >= STAGE6_OUTAGE_STALL_THRESHOLD_SECONDS` where `stall_sec = (current_utc - p_dt).total_seconds()`; otherwise keep exact `ATT-10790` `rev_dt - p_dt` checks. Verify `wc -l tools/_jira/stage_gates.py <= 1500`.
2. **Step 2 — Heavy Replay `2400s` Timeout Floor (`tools/auto_gate.py`, `REQ-PRO-193.2`)**:
   * Define `DEFAULT_ANDROID_BATCH_TIMEOUT_SEC = 1800`, `ISOLATED_HEAVY_SUITE_MIN_TIMEOUT_SEC = 2400`, `ISOLATED_HEAVY_SUITE_MIN_TIMEOUT_ENV = "ATT_ISOLATED_HEAVY_SUITE_MIN_TIMEOUT_SEC"`.
   * Add `resolve_isolated_heavy_suite_min_timeout(env=None)` and `resolve_android_batch_timeout(batch, cmd_timeout=None, env=None)`.
   * Add optional `--cmd-timeout` CLI flag (`type=int`, `>= 1`) threaded through `main()` -> `run_automated_gates(..., cmd_timeout=None)` -> `run_android_tests(..., cmd_timeout=None)`; apply `batch_timeout` to `_run_cmd()` at `:3787`, catch `subprocess.TimeoutExpired` as `rc = 124`, and record `batch_timeouts_sec` in result dict.
3. **Step 3 — Parallel Lock-Free Lane Refill Skills (`REQ-PRO-193.3`)**:
   * Update `.agents/skills/sprint-planner/SKILL.md` (`:122`), `.agents/skills/schicht-orchestrator/SKILL.md` (`:179`), and `.agents/skills/stage6-final-review/SKILL.md` (`:17–21,157–160`) to instruct immediate post-Stage-6-`PASS` `pack-sprint <SPRINT_ID> --lanes 3` + disjoint-Epic Author dispatch (`Workspace: "share"`, honoring `pack-barrier`) concurrently with background `--merge-ticket`, and document resumed-bounce refreshed probe citation.
4. **Step 4 — Offline Behavioral Unit Tests & Living Doc Promotion (`TST-PRO-193.1`–`.3`)**:
   * Add `TestATT11028BounceOutageProbeChronology` (`@tst("TST-PRO-193.1")`) to `tools/test_jira_util.py` covering positive/negative/boundary/multi-bounce/asymmetric-probe cases.
   * Add `TestATT11028IsolatedHeavySuiteTimeoutFloor` (`@tst("TST-PRO-193.2")`) to `tools/test_auto_gate.py` covering default/low/high `--cmd-timeout`, env override/fallback, `TimeoutExpired -> rc = 124`, and CLI validation.
   * Tag `@tst("TST-PRO-193.3")` on `TestATT11028BounceOutageProbeChronology` or dedicated governance/skill smoke call (pure behavioral, zero live-markdown assertions per `Rule 8.10`), run full verification, and promote `REQ-PRO-193` / `TST-PRO-193` to `[Verified]` in Stage 5.

## 5. Verification Contract
* **Offline Unit Tests**: `python3 -m unittest tools/test_jira_util.py tools/test_auto_gate.py` (zero live Jira/Gradle calls).
* **Skill & Governance Gates**: `python3 tools/verify_skills.py && python3 tools/verify_requirement_governance.py` + `tools/auto_gate.py --ticket ATT-11028 --tier tier-a --base-ref sprint/2026-12-30_02_Spät --write-bundle`.
