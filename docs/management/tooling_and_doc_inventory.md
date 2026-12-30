# Process Tooling & Engineering Documentation Inventory (Lean AAA v2 Diet)

**Document ID**: `DOC-MGT-INVENTORY`  
**Document Identifier**: `INV-TOOL-DOC-ATT`  
**Standard**: ASPICE 4.0 `MAN.3` / `SUP.8` (Process Infrastructure & Documentation Hygiene)  
**Target Release**: `V5.0.1` | **Version**: 1.0.6  
**Status**: Approved | **Approver**: Rainer Blind (PO) | **Last Review Date**: 2026-12-30  
**Last-Approved-Baseline**: 2026-KW52 @ 5c891d1c  
**Working-Tip-State**: Reviewed (delta since 5c891d1c)  
**Governing Ticket**: [ATT-9547](https://rainerblind.atlassian.net/browse/ATT-9547), [ATT-10061](https://rainerblind.atlassian.net/browse/ATT-10061), [ATT-10241](https://rainerblind.atlassian.net/browse/ATT-10241), [ATT-10282](https://rainerblind.atlassian.net/browse/ATT-10282), [ATT-10410](https://rainerblind.atlassian.net/browse/ATT-10410), [ATT-10407](https://rainerblind.atlassian.net/browse/ATT-10407) (Parent Epics [ATT-9537](https://rainerblind.atlassian.net/browse/ATT-9537), [ATT-10406](https://rainerblind.atlassian.net/browse/ATT-10406))  

---

## 1. Anti-Bloat Governance Rule (`Rule 8.10` / `ATT-10410`, Superseding `ATT-9547`)

> **3-Strikes & Rule-First Policy, Hard Cap & `tools/` Testing Policy**:
> 1. **3-Strikes & Rule-First**: Default response to a rare process slip is fixing the instance + clarifying a 1-line rule or Stage 6 checklist item. No new `tools/*.py` script or Python enforcement check is permitted unless the exact same failure occurs `>= 3` times after a clear rule exists AND cannot be covered by existing Gradle/Detekt/Lint/Stage 6.
> 2. **Hard Process Tooling Cap**: Post-`ATT-10406`, Höchstmaß process tooling in `tools/*.py` is hard-capped at **`<= 10` non-test scripts** and **`<= 25,000` LoC total** (scripts + behavioral smoke tests).
> 3. **`tools/` Testing Policy**: Python unit tests MUST NOT assert live repository markdown state, current PO approval status, or historical retros; limit `tools/test_*.py` to concise behavioral smoke tests covering genuinely risky logic (Jira role/gate guards, git flock/merge, traceability parser core, CI/release gates).

---

## 2. Inventory of Non-Test `tools/*.py` Scripts (24 Process Tools; 12 Product Tools Relocated to `device_testing/`)

| Tool (`tools/`) | LoC | Last Touch | Tests | Callers | Category / Owner | Decision | Rationale |
| :--- | ---: | :---: | :---: | ---: | :--- | :---: | :--- |
| `repair_requirement_shards.py` | 328 | 2026-12-27 | Y | 0 | One-off migration | **ARCHIVE** | Moved to `tools/archive/`; parent `tools/` path fixed (`ATT-10282`). |
| `resample_high_density_drawables.py` | 94 | 2026-12-27 | Y | 0 | One-off asset script | **ARCHIVE** | Moved to `tools/archive/`; `../../app/src/main/res` path fixed (`ATT-10282`). |
| `locked_build_merge.py` | 12 | 2026-11-08 | N | 1 | Legacy lock shim | **MERGE (later)** | Superseded by `parallel_sprint_lock.py`; retain until legacy caller/test removed. |
| `review_agent.py` | 116 | 2026-12-27 | Y | 4 | Legacy gate shim | **KEEP (deprecated shim)** | Deprecated pre-`gate-verdict` shim aligned to `Rule 7.1`/`Rule 7.2` (`ATT-10282`), still asserted by `test_jira_accounts.py`. |
| `lint_cursor_safety.py` | 208 | 2026-11-12 | N | 1 | Safety linter | **KEEP / MERGE** | Active safety gate (used by `auto_gate.py` & Tier-2); candidate to fold into unified linter post-experiment. |
| `lint_lifecycle_safety.py` | 67 | 2026-10-15 | N | 1 | Safety linter | **KEEP / MERGE** | Active safety gate (used by `auto_gate.py` & Tier-2). |
| `lint_safe_enum.py` | 68 | 2026-10-15 | N | 1 | Safety linter | **KEEP / MERGE** | Active safety gate (used by `auto_gate.py` & Tier-2). |
| `jira_util.py` + `tools/_jira/` | 1,585 + 13 modules | 2026-12-27 | Y | 25 | Core Jira CLI | **KEEP (modularized)** | Modularized behind 100% backward-compatible facade (`ATT-10282`, `<= 1,500` LoC/submodule, `0` silent `except: pass`, full `auto_gate.py` control-plane escalation). |
| `verify_requirement_governance.py` + `tools/_governance/` | 791 + 13 modules | 2026-12-27 | Y | 19 | Core governance | **KEEP (modularized)** | Modularized into stdlib-only `tools/_governance/` (`ATT-10282`, `<= 1,500` LoC/submodule, `0` silent `except: pass`, `O(log N)` bisect & single-pass file cache). |
| `parallel_sprint_lock.py` | 627 | 2026-11-18 | Y* | 9 | Merge/lock CLI | **KEEP** | POSIX flock mutual exclusion & `--merge-ticket` (`test_flock_serialization.py`). |
| `sprint_metrics.py` | 1,148 | 2026-11-21 | Y | 6 | Sprint KPI/SPC | **KEEP** | Per-Schicht metrics & SPC (`process_version: "aaa-v2"`). |
| `method_scorecard.py` | 544 | 2026-11-21 | Y | 2 | Lean AAA v2 | **KEEP** | Weekly effort/defect/PO-cost scorecard (`ATT-9539`). |
| `auto_gate.py` | 537 | 2026-11-21 | Y | 3 | Lean AAA v2 | **KEEP** | Automated quality gate + SHA-256 per-ticket evidence bundler (`ATT-9543`/`9544`). |
| `po_weekly_session.py` | 352 | 2026-11-21 | Y | 2 | Lean AAA v2 | **KEEP** | Weekly PO digest & signed baseline CLI (`ATT-9545`). |
| `baseline_manager.py` | 453 | 2026-11-17 | Y | 4 | SUP.8 baselines | **KEEP** | Immutable sprint/release tags & manifests. |
| `generate_test_evidence.py` | 765 | 2026-11-17 | Y | 3 | Tier-2 evidence | **KEEP** | Per-Schicht test evidence export; align with `auto_gate.py` post-experiment. |
| `generate_release_verification_summary.py` | 886 | 2026-11-18 | Y | 2 | Release gate | **KEEP** | Release verification summary (`release-manager`). |
| `check_secrets_hygiene.py` | 278 | 2026-11-18 | Y | 0 | Security gate | **KEEP** | Secrets leak guard (`release-manager` / CI). |
| `check_static_analysis_baselines.py` | 299 | 2026-11-19 | Y | 1 | Static analysis | **KEEP** | Lint/Detekt ratchet check. |
| `shard_living_docs.py` | 853 | 2026-11-18 | Y | 2 | Living docs | **KEEP** | Requirement/test shard splitter & index sync. |
| `verify_skills.py` | 124 | 2026-11-21 | Y* | 1 | Skill contract | **KEEP** | Validates `.agents/skills/` frontmatter & templates. |
| `archive_schicht_chats.py` | 944 | 2026-12-07 | Y | 1 | Schicht hygiene | **KEEP** | Auto-archives older closed `Schicht` (keep last 3 visible) & idle Stage 6 chats via `ConversationService` (`ATT-10062`), plus opt-in `--prune-archived-older-than-days` (`ATT-10241`). |
| `host_memory_hygiene.py` | 648 | 2026-12-07 | Y | 1 | Schicht hygiene | **KEEP** | **Rule 8.10 Measured Outage (`2026-12-06/07` `2026-12-06_03_Nacht` OOM kill: `10.35 GiB` `language_server` + `12.92 GiB` Gradle + `4.10 GiB` emulator)**: `IDLE`-boundary `language_server` `VmRSS+VmSwap` guard (`>= 4096 MiB`) & Master transcript rotation telemetry (`ATT-10241`). |
| `sprint_bisect.py` | 346 | 2026-11-08 | Y | 1 | Diagnostics | **KEEP** | Exponential regression bisection (`regression-bisect`). |
| `review_tool.py` | 375 | 2026-11-07 | Y | 1 | Human review UX | **KEEP** | Isolated `.reviews/` Emacs inline review staging. |

### 2.1 Standalone Generic Framework Boundary: `tools/hoechstmass/` (`ATT-8499`, `ATT-10414`, `ATT-10282`)
- **Non-Fork Boundary**: `tools/hoechstmass/` (`tools/hoechstmass/tools/{auto_gate,verify_requirement_governance,locked_build_merge,hoechstmass}.py`) is a **standalone, project-agnostic MIT open-source generic `AAA+` governance framework** (`ATT-8499` / `ATT-10414`), intentionally decoupled from aTrainingTracker's Android/Jira/ASPICE-specific `tools/` scripts (zero Android/Jira coupling). It must **not** be collapsed into or overwritten by aTrainingTracker's project-specific `tools/` scripts.
- **Automated Regression Wiring (`REQ-PRO-188.2`)**: `tools/auto_gate.py` unconditionally selects all `tools/hoechstmass/tools/test_*.py` suites (`64` tests across `test_auto_gate.py`, `test_hoechstmass.py`, `test_verify_requirement_governance.py`) whenever any file under `tools/hoechstmass/**` changes.

### 2.2 Relocated Product & Device Testing Tools (`device_testing/` — `ATT-10407`, `REQ-PRO-192`)
*Relocated out of `tools/` with 11 matching `test_*.py` suites + `sample_workout.tcx` (`24` files total, `0` behavioral cuts); discovered automatically by `verify_requirement_governance.py`, `auto_gate.py`, `generate_test_evidence.py`, and `python3 -m unittest discover -s device_testing -p 'test_*.py'`.*

| Tool (`device_testing/`) | LoC | Tests | Category / Owner | Decision | Rationale |
| :--- | ---: | :---: | :--- | :---: | :--- |
| `agent_emulator.py` | 2,199 | Y | Product testing | **RELOCATED** | `emulator-5554` bootstrap, golden DB seeding, locked `exec`, & Ceremony 2 `shutdown` (`ATT-10241`). |
| `ble_hr_simulator.py` | 704 | Y | Product testing | **RELOCATED** | BLE Heart Rate / HRV / Polar simulator. |
| `ble_power_simulator.py` | 622 | Y | Product testing | **RELOCATED** | BLE Cycling Power simulator. |
| `ble_radar_simulator.py` | 1,615 | Y | Product testing | **RELOCATED** | BLE Rearview Radar V1/V2 & RearVue 820 simulator. |
| `fake_gps.py` | 672 | Y | Product testing | **RELOCATED** | Mock GPS route injector. |
| `replay_workout.py` | 3,664 | Y | Product testing | **RELOCATED** | End-to-end TCX/FIT workout replay harness (`sample_workout.tcx`). |
| `simulate_kill.py` | 1,378 | Y | Product testing | **RELOCATED** | Process-death crash-recovery test harness. |
| `run_simulator_self_tests.py` | 458 | Y | Product testing | **RELOCATED** | Simulator self-test runner (`test_simulator_self_tests.py`). |
| `run_sys4_apk_integration.py` | 560 | Y | SYS.4 integration | **RELOCATED** | Real-APK SYS.4 `SystemInterfaceIntegrationAndroidTest` harness (`test_sys4_apk_integration.py`). |
| `run_multi_os_emulator_sweep.py` | 1,321 | Y | Product testing | **RELOCATED** | Multi-API & 9-locale Android emulator sweep (`test_run_multi_os_emulator_sweep.py`). |
| `extract_pixel_field_evidence.py` | 812 | Y | SYS.5 field QA | **RELOCATED** | Read-only Pixel 10 authentic telemetry extractor (`test_extract_pixel_field_evidence.py`). |
| `generate_promo_video.py` | 536 | N* | Store assets | **RELOCATED** | Play Store promo video generator (covered by `PromoVideoAssetsContractTest.kt`). |

---

## 3. Inventory of `docs/` Categories

| Category (`docs/`) | File Count | Decision | Rationale |
| :--- | ---: | :---: | :--- |
| `docs/engineering/{walkthroughs,plans,analysis,test_specs}` | 5,689 | **FROZEN / CAPPED** | Legacy 4-file docs kept read-only (no retroactive conversion); new `tier-b` uses 1 file (`tickets/`), `tier-c` uses 0 (`ATT-9541`/`9542`). |
| `docs/engineering/tickets/` | 1 | **KEEP (Lean v2)** | Single concise combined deliverable (~1–2 pages) for `tier-b` tickets (`ATT-9541`). |
| `docs/engineering/test_evidence/` | 39 | **KEEP (Lean v2)** | Machine-generated per-Schicht & per-ticket SHA-256 evidence bundles (`ATT-9544`). |
| `docs/engineering/{retros,gates,qa_audits,reviews,aspice_audits,code_reviews,metrics,emulator_sweeps,community}` | 178 | **KEEP** | Core SUP.1 / PA 4.1–5.2 evidence, weekly PO digest, & weekly read-only community scan (`ATT-10061`) records. |
| `docs/{requirements,tests,architecture,system}` | 49 | **KEEP** | Living SWE.1/SWE.2/SWE.4/SYS.2/SYS.3 specifications. |
| `docs/management/` | 7 | **KEEP** | Governance, risk register, release plan, experiment protocol & this inventory. |
| `docs/{guide,store_presence,presentations,releases,screenshots,attachments}` | 270 | **KEEP** | User manual, Play Store assets, Höchstmaß/Vorgehensmodell decks, release manifests. |

---

## 4. Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.0` | 2026-11-21 | Workflow Architect (`Interactive-PO`) | `ATT-9547` | Initial inventory of all 34 `tools/*.py` scripts and `docs/` categories with PO-approved `KEEP`/`MERGE`/`ARCHIVE` decisions; archived `repair_requirement_shards.py` and `resample_high_density_drawables.py` to `tools/archive/`; established `Rule 8.10` Measured-Problem Gate. |
| `1.0.1` | 2026-12-04 | Lane 1 Author (`ATT-10062`, `--as agent1`) | `ATT-10062` | Added `tools/archive_schicht_chats.py` (`35` tools total) for best-effort `Schichtwechsel` sidebar hygiene (keeping last 3 `Schicht` chats visible and archiving older idle `Schicht` + Stage 6 review chats via `ConversationService/UpdateConversation`). |
| `1.0.2` | 2026-12-04 | Lane 2 Author (`ATT-10061`, `--as agent1`) | `ATT-10061` | Registered `docs/engineering/community/` (`weekly_reddit_*.md`) for the 7th `ensure-weekly-reviews` pillar (`REQ-PRO-145`); zero new `tools/*.py` scripts added. |
| `1.0.3` | 2026-12-07 | Lane 2 Author (`ATT-10241`, `--as agent1`) | `ATT-10241` | Registered `tools/host_memory_hygiene.py` (`36` tools total) under `Rule 8.10` Measured-Problem Gate citing the `2026-12-06/07` `2026-12-06_03_Nacht` kernel OOM outage (`10.35 GiB` `language_server` + `12.92 GiB` Gradle + `4.10 GiB` emulator), and updated `archive_schicht_chats.py` & `agent_emulator.py` entries. |
| `1.0.4` | 2026-12-27 | Lane 1 Author (`ATT-10282`, `--as agent1`) | `ATT-10282` | Updated `jira_util.py` + `tools/_jira/` and `verify_requirement_governance.py` + `tools/_governance/` modularized inventory entries, recorded repaired `tools/archive/` paths and `review_agent.py` `Rule 7.1`/`Rule 7.2` alignment, and documented the standalone MIT non-fork boundary & `auto_gate.py` test wiring for `tools/hoechstmass/` in §2.1 (`REQ-PRO-188`). |
| `1.0.5` | 2026-12-30 | Lane 3 Author (`ATT-10410`, `--as agent1`) | `ATT-10410` | Replaced `Rule 8.10` Measured-Problem Gate with the 3-Strikes & Rule-First Policy (`>= 3` recurrences), post-`ATT-10406` hard cap (`<= 10` non-test scripts, `<= 25,000` LoC total), and `tools/` Testing Policy (`REQ-PRO-191.3`). |
| `1.0.6` | 2026-12-30 | Lane 3 Author (`ATT-10407`, `--as agent1`) | `ATT-10407` | Relocated all 12 Android device testing & sensor simulator scripts (including `run_sys4_apk_integration.py`), 11 matching `test_*.py` suites, and `sample_workout.tcx` out of `tools/` into `device_testing/` (§2.2, `REQ-PRO-192`). |
