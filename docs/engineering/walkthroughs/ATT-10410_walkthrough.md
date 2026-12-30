# Stage 5 Verification & Walkthrough — ATT-10410: Condense `aspice_governance.md` (`<= 15 KB`) & Install 3-Strikes Tooling Cap + `tools/` Testing Policy

**Ticket**: [ATT-10410](https://rainerblind.atlassian.net/browse/ATT-10410) (`2 SP`, `Verbesserung`, `tier-a`) | **Epic**: [ATT-10406](https://rainerblind.atlassian.net/browse/ATT-10406) (Wave 1.4) | **Target Release**: `V5.0.1`  
**Branch**: `feature/ATT-10410` (off `sprint/2026-12-30_01_Früh @ ad1c4f4f`) | **Gate 3**: `ATT-11047` (`GATE_PASSED`)  
**Requirements / Tests**: `REQ-PRO-191` (`.1`–`.4`) / `TST-PRO-191` (`.1`–`.4`) — `[Verified]`  
**Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-10410/manifest.json`](../test_evidence/tickets/ATT-10410/manifest.json) | **Date**: 2026-12-30

---

## 1. Summary of Implemented Changes
1. **Condensed Governance Rulebook (`REQ-PRO-191.1`)**: Reduced `.agents/rules/aspice_governance.md` (`DOC-GOV-RULES`, `v1.0.63`) from **`111,342` bytes (`189` lines)** to **`14,974` bytes (`68` lines, `14.62 KB`, `86.6%` reduction — strictly `<= 15,360 B`)**, retaining all **9 Core Rules**, ASPICE 4.0 CL1/CL2 invariants (Code Lock, Tier-A Gate 3, Stage 6 Cold Review + Claude second-vendor independence, Human Decision Gate `Erledigt`, 3-`Schicht` cadence, weekly dual-vendor audits, `REQ-PRO-117` Rule 2.7 allowlist bijection, `REQ-PRO-120` two-field header), Wave 1.1–1.3 rules (`1-of-3 Process-Lane` cap, `CL1/CL2 Pragmatism Filter`, `post-schicht-handoff`/`record-tier2-pass`/`weekly/YYYY-KWww`, `ASYNC_ACTIVE`/`PO_AWAY`/`PLANNED_ABSENCE`/`stamp-baseline`), and KW52 operational rules (`[PO-AGENDA]`, `G52-04`, `banalservice/` auto-escalation, Pixel 10 raw-sensor archival).
2. **Zero-Loss Historical Archival (`REQ-PRO-191.2`)**: Preserved Legacy Rules `1–85+` verbatim in `docs/engineering/rule_history_archive.md` (`170` lines) and appended `## DOC-GOV-RULES Change History Archive (v1.0.0–v1.0.62)` verbatim (`62` changelog rows) with skill pointers for CLI recipes.
3. **Rule 8.10 Anti-Bloat & `tools/` Testing Policy (`REQ-PRO-191.3`)**: Replaced the `ATT-9547` Measured-Problem Gate in `Rule 8.10` and synchronized `.agents/skills/brainstormer/SKILL.md`, `.agents/skills/sprint-planner/SKILL.md`, and `docs/management/tooling_and_doc_inventory.md` (`v1.0.5`, `Working-Tip-State: Reviewed (delta since 5c891d1c)`) with the **3-Strikes & Rule-First Policy** (`>= 3` recurrences), post-`ATT-10406` **Hard Cap** (`<= 10` non-test scripts, `<= 25,000` LoC total), and **`tools/` Testing Policy** (forbidding live-markdown, current PO-status, and historical-retro assertions).
4. **Gate 3 Advisories & Contract Test Hygiene (`REQ-PRO-191.4`)**:
   - **Advisory 1 (`Rule 2.7` anchors)**: Preserved verbatim `**Rule 2.7`, `writes are **strictly restricted** to evidence and log paths:`, and `Modifying protected governance/standard/tooling paths (...)` with exact 12-pattern allowlist & 9-path protected bijection (`test_verify_requirement_governance.py:5180` PASS).
   - **Advisory 2 (Inventory tokens)**: Preserved `host_memory_hygiene.py`, `2026-12-06/07`, and `community` in `docs/management/tooling_and_doc_inventory.md` (`test_host_memory_hygiene.py` & `test_verify_requirement_governance.py` PASS).
   - **Advisory 3 (Exact tally & concise structural tests)**: Audited **`12` test files (`11` Python + `1` Kotlin) / `22` methods (`14` Group A untouched + `8` Group B scoped across `6` Python files)** (`test_{agent_emulator,baseline_manager,flock_serialization,host_memory_hygiene,jira_story_points,jira_util}.py`) and added concise structural `@tst("TST-PRO-191.1"`–`.4")` checks in `tools/test_aspice_swe_audit.py`.

---

## 2. Acceptance Criteria & Verification Matrix
| AC / Test ID | Scope & Verification Result | Status |
| :--- | :--- | :---: |
| `TST-PRO-191.1` (AC-1) | `wc -c .agents/rules/aspice_governance.md` = **`14,974` bytes** (`<= 15,360 B`), all 9 Core Rules + CL1/CL2 + Wave 1.1–1.3 + KW52 verified in `test_aspice_swe_audit.py` | **PASS** |
| `TST-PRO-191.2` (Archive) | `docs/engineering/rule_history_archive.md` preserves Legacy Rules `1–85+` + verbatim `v1.0.0`–`v1.0.62` changelog (`test_aspice_swe_audit.py`) | **PASS** |
| `TST-PRO-191.3` (AC-2) | `Rule 8.10` 3-Strikes (`>= 3`), `<= 10` scripts / `<= 25,000` LoC cap & `tools/` Testing Policy verified across `aspice_governance.md`, `brainstormer`, `sprint-planner`, and `tooling_and_doc_inventory.md` | **PASS** |
| `TST-PRO-191.4` (Regression) | **Tier-1 Targeted Python Scope (`11` suites)**: `789/789` tests PASS (`140/140` Batch 1: `test_aspice_swe_audit` `19`, `test_agent_emulator`, `test_host_memory_hygiene`, `test_parallel_sprint_lock`, `test_jira_story_points`; `649/649` Batch 2: `test_auto_gate`, `test_baseline_manager`, `test_flock_serialization`, `test_jira_accounts`, `test_jira_util`, `test_verify_requirement_governance`); `verify_skills.py` `13/13` PASS. Zero `app/src/` edits; Kotlin `ReleaseCiAndLintConfigContractTest.kt:1369` tokens (`REQ-PRO-144`, `Play Store Open Testing`, `stage-beta-bundle`) verified verbatim in `TST-PRO-191.4` (`0` Kotlin compilation touched due to unrelated `ATT-11045` break). | **PASS** |

---

## 3. Living Docs, Localization & Hardware Scope
* **Living Docs**: `REQ-PRO-191` (`docs/requirements/req_process_stability_part3.md` `v1.0.164`) and `TST-PRO-191` (`docs/tests/tst_process_stability_part2.md` `v1.0.290`) promoted to `[Verified]`; `docs/requirements.md` & `docs/tests.md` synchronized via `--sync-indexes`.
* **Localization / UI / Device**: `N/A — 0 UI, string, or app/src/ changes` (non-UI governance & Python test contract scope; `0` new `tools/*.py` scripts; `0` `tools/hoechstmass/` edits; `ANT-Android-SDKs` untouched).
* **Branch State**: Committed cleanly on `feature/ATT-10410` (not merged to `sprint/2026-12-30_01_Früh`; ready for Stage 6 Cold Review).
