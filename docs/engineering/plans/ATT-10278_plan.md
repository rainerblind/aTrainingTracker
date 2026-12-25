# Stage 3: Implementation Plan - ATT-10278: Harden ASPICE Governance Gates in `tools/`

**Ticket**: [ATT-10278](https://atrainingtracker.atlassian.net/browse/ATT-10278) | **Parent Epic**: [ATT-232](https://atrainingtracker.atlassian.net/browse/ATT-232) (*Process*) | **Target Release**: `V5.0.0` | **Active Sprint**: `2026-12-25_01_Früh`  
**Requirements & Tests**: `REQ-PRO-180` (`.1`–`.4`) $\leftrightarrow$ `TST-PRO-180` (`.1`–`.4`) | **Branch**: `feature/ATT-10278` | **Author**: Lane 2 Author (`--as agent1`) | **Date**: 2026-12-25  
**Code Lock (`Rule 4.1`)**: ZERO edits under `tools/*.py` or `app/` until Gate 3 (`--as agent2`) passes and `python3 tools/jira_util.py check-gate <IMPL_PLAN_SUBTASK_KEY>` exits `0`.

---

## 1. SWE.2 Architecture, Exact Interfaces & LoC Strategy
Zero `app/src/`, UI, or `docs/architecture/detailed_design/` changes (`UI Consistency: N/A`); zero new non-test `tools/*.py` scripts (`Rule 8.10`).

1. **`tools/jira_util.py` (`REQ-PRO-180.1`, `.2`, `.4` — `13,518` $\rightarrow$ `<= 13,530 / 13,540` LoC ceiling)**:
   - **Shared Worktree `.env.jira*` Helper (`G-02`)**: Extract `resolve_jira_env_paths(repo_root=None, role=None)` replacing `:685-700` inside `get_config()`: checks local `repo_root/.env.jira{,.<role>}`, then resolves `git -C <repo_root> rev-parse --git-common-dir` parent (with `.git` file `gitdir:` fallback for non-git/mocked dirs) so linked `Workspace: "share"` worktrees discover primary-repo credentials cleanly (`+5` LoC).
   - **Strict `agent2` Role Guard (`G-01`)**: Add `_require_agent2_role(role, action_name)` rejecting any `(role or "").strip().lower() != "agent2"` with `sys.exit(1)`. Wire into `gate_verdict()` (`:3159`), `final_review_verdict()` (`:3913`), and CLI dispatch (`:12789-12797`, `:12861-12864`), passing `role=active_role` instead of hardcoded `role="agent2"` (`+6` LoC).
   - **Fail-Closed `transition_issue()` & `submit_stage()` Hardening (`G-01`)**:
     - `:1729`: Change silent `return` on missing transition to `sys.exit(1)` (`0` LoC).
     - `:1550, 1555, 1638, 12898`: Add explicit `force=False` parameter to `transition_issue()` & `cmd_move()`, pass `force=("--force" in remaining_argv)` from CLI, and remove `"--force" not in sys.argv` (`0` LoC).
     - `:1754-1755`: Generalize `Final Review (Human)` Stage 6 guard beyond Bugs: when `not is_subtask and target_name == "final review (human)" and not allow_direct_human_review and not is_per_schicht_retro_ceremony_ticket(issue_info) and not _has_non_fix_bug_resolution(fields_data)`, require `[FINAL REVIEW (AGENT) — PASS]` or `FINAL_REVIEW_ESCALATED_TAG` in comments (retaining `_verify_bug_ready_for_human_review` for Bugs and `allow_direct_human_review=True` for `resolve_bug` non-fix/unit tests; `+8` LoC).
     - `:2279, 12764`: In `submit_stage()`, reject `bypass_authorship=True` when `role in ("agent1", "agent2", "qa")` (allowing explicit `coordinator`/`human` override only) and remove `--force` as an alias for `--bypass-authorship` in CLI dispatch (`+4` LoC).
   - **76 `get_config(role=role)` Calls & 4 `except Exception:` Narrowings (`G-01`)**: Replace all 76 bare `get_config()` calls inside role-accepting functions with `get_config(role=role)` (or `get_config(role=auditor_role)`) restoring `ATT-6147` `strip_other_roles`, and narrow `except BaseException:` (`:2446, 3181, 10043, 10055`) to `except Exception:` (`0` LoC).
   - **Folded `ATT-10435` (`ensure_weekly_aspice_audit_ticket`, `:8749-8765`)**: Emit `python3 tools/verify_requirement_governance.py --weekly`, use `<YYYY-MM-DD>_dual_vendor_aspice_audit.md`, add `REQ-PRO-146` Monday PO Decision Session cadence note, and pass `tier="tier-c"` (`+2` LoC).
   - **Net-Negative LoC Deduplication (`-35` to `-45` LoC -> final `~13,500–13,515 <= 13,540` LoC)**: Deduplicate repeated `--flag=val` / `--flag val` `while idx < len(remaining_argv):` CLI parsing loops in `__main__` (`:12720-12885`) via a concise 12-line `_parse_cli_opts(args, val_flags, bool_flags)` helper, keeping behavior 100% identical while freeing ~40 LoC headroom under `REQ-PRO-179.4`.
2. **`tools/auto_gate.py` (`REQ-PRO-180.2`)**:
   - `resolve_jira_risk_tier()` (`:3861-3889`): Reuse `jira_util.resolve_jira_env_paths(repo_root=repo_root, role=role)` so linked worktrees find primary-repo `.env.jira*` (while still returning `(None, None, "skipped...")` cleanly offline when neither worktree nor primary repo has `.env.jira*`).
   - `run_automated_gates()` (`:4004`): Change `if advance_jira or jira_tier is not None:` to `if write_bundle or advance_jira or jira_tier is not None:`.
   - `run_automated_gates()` (`:4179-4193`): Detect `kt_changed = any(f.endswith(".kt") for f in files)`; when `(write_bundle or advance_jira) and not run_detekt and kt_changed`, fail closed (`detekt_res["passed"] = False`, `details="BLOCKED: --write-bundle/--advance-jira --skip-detekt is prohibited when Kotlin (.kt) files changed"`).
3. **`tools/verify_requirement_governance.py` (`REQ-PRO-180.2`)**:
   - `verify_governance()` (`:12480-12536`): Dedent lines `:12496-12536` out of `if not skip_tripwires:` so `--skip-tripwires` skips **only** the 3 Rule 81 tripwires (`verify_composable_islands`, `verify_repository_encapsulation`, `verify_architecture_and_system_specs`), while all 11 other governance gates always run. Preserve existing `repo_root=repo_root` propagation across all 29 sub-checks.
4. **`tools/baseline_manager.py` (`REQ-PRO-180.2`)**:
   - `_resolve_governance_details()` (`:801`) & `_resolve_governance_status()` (`:834`): Change default `base_ref: Optional[str] = "HEAD"` to `base_ref: Optional[str] = None` so omitting `base_ref` evaluates against `verify_requirement_governance.py`'s canonical `develop` base rather than vacuous `HEAD..HEAD`.
5. **`tools/extract_pixel_field_evidence.py` (`REQ-PRO-180.3`)**:
   - `parse_sqlite_database()` (`:168-295`): Manage `conn = sqlite3.connect(db_path)` inside `try ... finally: conn.close()` (no leak on exception).
   - `evaluate_verification_coverage()` & `update_sys_verification_record_markdown()` (`:464, 473, 506, 567`): Replace hardcoded `< 0.2%`, `zero NaN`, `HTTP 201`, and `Build: BP2A.250305.002` with factual measured strings (`drift unmeasured; PO review required`, `GNSS + barometer channels present`, `uploadToStrava=1 recorded in WorkoutSummaries.db (HTTP status unlogged)`, and ADB-queried `ro.build.display.id`/`ro.build.version.release` defaulting to `UNKNOWN`).
   - `main()` (`:700-756`): Remove silent `if not sessions: sessions = generate_mock_pixel10_workouts()` fallback (exit `1` on 0 ADB sessions); reject `--mock` unless `--dry-run` is also passed (exit `1` before any file write).
6. **`tools/po_weekly_session.py` (`REQ-PRO-180.3`)**:
   - Add `_validate_human_po_authority(role, approver, require_explicit_confirm=False, confirm_human_po=False)` called in `record_po_session(..., performed=True)` and `stamp_approved_baseline_in_docs()`: rejects `role in ("agent1", "agent2", "qa")`, rejects `JIRA_ACTOR` env var in `("agent1", "agent2", "qa")`, rejects generic placeholder approver `"Human PO"`, and in CLI `main()` (`record-session` when `not args.not_performed`, and `stamp-baseline`) requires `--confirm-human-po` or `ATT_HUMAN_PO_SESSION=1` (failing exit `1` otherwise; preserves `ATT-10506` atomic `os.replace` writes and finite positive `--minutes`).
7. **`tools/run_sys4_apk_integration.py` (`REQ-PRO-180.3`)**:
   - Add `_validate_emulator_serial(serial)` enforcing `serial.startswith("emulator-")` (rejecting physical serials with exit `1` in both `execute_live_emulator_sys4()` and `main()` per `Rule 7.6`).
   - In `--from-xml` mode (`:468-477`): Add `--commit-sha` and `--logcat-file` CLI flags; fail closed (exit `1`) if `--commit-sha` is missing/invalid (no silent `HEAD` stamping on stale XMLs), and evaluate `--logcat-file` via `check_logcat_clean()` (setting `logcat_clean=False` with finding `"--from-xml invoked without --logcat-file"` if omitted so unverified XMLs can never emit `PASS`).

---

## 2. Target LoC Budgets & Atomic Stage 4 Implementation Sequence
| File | Current LoC | Target Budget | Atomic Step & Action |
| :--- | :---: | :---: | :--- |
| `tools/jira_util.py` | `13,518` | `<= 13,530` (hard `<= 13,540`) | **Step 1**: G-01 role/transition/config/BaseException fixes, G-02 `resolve_jira_env_paths`, `ATT-10435` template, `__main__` CLI opt deduplication |
| `tools/auto_gate.py` | `5,359` | `<= 5,390` (`+<= 31`) | **Step 2**: Worktree `.env.jira*` reuse, `--write-bundle` tier check, `--skip-detekt` `.kt` block |
| `tools/verify_requirement_governance.py` | `13,515` | `<= 13,518` (`+<= 3`) | **Step 3**: Scope `--skip-tripwires` strictly to the 3 Rule 81 tripwires |
| `tools/baseline_manager.py` | `4,193` | `<= 4,195` (`+<= 2`) | **Step 4**: Default `base_ref=None` in `_resolve_governance_details`/`_resolve_governance_status` |
| `tools/extract_pixel_field_evidence.py` | `759` | `<= 795` (`+<= 36`) | **Step 5**: Fail-closed 0-session / `--mock --dry-run`, factual claims, SQLite `try/finally` |
| `tools/po_weekly_session.py` | `772` | `<= 815` (`+<= 43`) | **Step 6**: Human-PO authority guard (`--confirm-human-po`, block agents & `"Human PO"`) |
| `tools/run_sys4_apk_integration.py` | `505` | `<= 555` (`+<= 50`) | **Step 7**: `emulator-*` serial guard, `--from-xml` `--commit-sha` + `--logcat-file` binding |
| `tools/test_*.py` | existing | regression tests | **Step 8**: Add `@tst("TST-PRO-180.1"`–`.4")` suites & update explicitly outdated assertions |

---

## 3. Invariants, Concurrency/Resources, Backwards Compatibility & Test Contract
- **Invariants & Concurrency/Resource Safety**: POSIX `flock` locks (`/tmp/att_id_reservation.lock`, `/tmp/att_build_merge.lock`) untouched; `sqlite3.Connection` always closed in `try/finally`; `po_weekly_session.py` preserves `ATT-10506` atomic `tempfile`+`fsync`+`os.replace`; zero global `sys.argv` sniffing; `Rule 3.1` Human Gate, `ATT-10791` `cmd_move`/`close-retro`, and `tools/jira_util.py <= 13,540` LoC preserved.
- **Failure & Rollback**: All security/integrity violations fail closed with `sys.exit(1)` / `ValueError` before mutating Jira or disk evidence. Isolated on `feature/ATT-10278`; pre-merge revert restores `sprint/2026-12-25_01_Früh` cleanly.
- **Existing Python Test Compatibility Plan**:
  1. `test_jira_accounts.py:1810`: Update assertion from `--check-retro-allowlist --base-ref <week_start>` to `--weekly`, `<YYYY-MM-DD>_dual_vendor_aspice_audit.md`, `REQ-PRO-146` Monday PO note, and `tier="tier-c"` (explicitly required by folded `ATT-10435`).
  2. `test_jira_accounts.py:2373`: Direct call `submit_stage(..., role="agent2", bypass_authorship=True)` -> update test to use `role="coordinator"` for authorized bypass while adding explicit negative tests asserting `agent1`/`agent2`/`qa` fail closed.
  3. `test_po_weekly_session.py`: All existing Python tests pass real human names (`"Rainer"` / `"Rainer Blind (PO)"`) with `role="coordinator"` (not `agent1`/`agent2`/`qa` and not `"Human PO"`), so they remain green; add CLI & Python negative tests for `agent1`/`agent2`/`qa`, `JIRA_ACTOR`, `"Human PO"`, and missing `--confirm-human-po`.
  4. `test_auto_gate.py`: Audit any existing test combining `write_bundle=True` + `run_detekt=False` with `.kt` files (adjust fixture to non-`.kt` or `run_detekt=True` only where Detekt wasn't the subject) and add explicit `TST-PRO-180.2` tests.
  5. `test_sys4_apk_integration.py:173`: Update `test_cli_from_xml_exports_bound_json` to pass explicit `--commit-sha` and clean `--logcat-file` and add negative tests for omitted flags & physical serials.
  6. `test_verify_requirement_governance.py:8516`: Verify `skip_tripwires=True` fixture stays clean when the 11 non-tripwire gates run, and add explicit `TST-PRO-180.2` regression tests.
- **Explicit `@tst` Linkage & Verification Command**:
  - `@tst("TST-PRO-180.1")` in `tools/test_jira_accounts.py` / `tools/test_jira_util.py` / `tools/test_retro_rollup.py`
  - `@tst("TST-PRO-180.2")` in `tools/test_jira_accounts.py` / `tools/test_auto_gate.py` / `tools/test_verify_requirement_governance.py` / `tools/test_baseline_manager.py`
  - `@tst("TST-PRO-180.3")` in `tools/test_extract_pixel_field_evidence.py` / `tools/test_po_weekly_session.py` / `tools/test_sys4_apk_integration.py`
  - `@tst("TST-PRO-180.4")` in `tools/test_jira_accounts.py`
  - Full verification: `python3 -m unittest discover -s tools -p "test_*.py" && python3 tools/verify_requirement_governance.py --base-ref sprint/2026-12-25_01_Früh && wc -l tools/jira_util.py` (`<= 13,540`).
