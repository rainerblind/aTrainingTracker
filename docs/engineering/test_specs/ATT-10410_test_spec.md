# Stage 2 Requirement & Test Specification: ATT-10410 — Condense `aspice_governance.md` (`<= 15 KB`) & Install 3-Strikes Tooling Cap + `tools/` Testing Policy

**Ticket**: [ATT-10410](https://rainerblind.atlassian.net/browse/ATT-10410) | **Parent Epic**: [ATT-10406](https://rainerblind.atlassian.net/browse/ATT-10406) (Wave 1.4) | **Target Release**: `V5.0.1` | **Risk Tier**: `tier-a`  
**Reserved IDs**: `REQ-PRO-191` (`.1`–`.4`), `TST-PRO-191` (`.1`–`.4`) | **Localization Parity**: `N/A - 0 UI/string changes`  
**Author**: AI Agent 1 (Lane 3 Author) | **Date**: 2026-12-30

---

## 1. Formal Requirement Specification (`REQ-PRO-191`)
- **Title**: Condensed Governance Rulebook (`<= 15 KB`), 3-Strikes Tooling Cap & `tools/` Testing Policy (`ATT-10410`, Epic `ATT-10406` Wave 1.4) `[Planned]`
- **Priority**: High | **Type**: Non-Functional | **Verification Method**: Unit, Review
- **Living Shards**: `docs/requirements/req_process_stability_part3.md` (`v1.0.163`), `docs/tests/tst_process_stability_part2.md` (`v1.0.289`)

### Normative Clauses (`REQ-PRO-161` `Q1`–`Q5` Compliant)
1. **15 KB Condensed Rulebook & ASPICE CL1/CL2 Invariant Preservation (`REQ-PRO-191.1`)**: `.agents/rules/aspice_governance.md` SHALL stay at or below `15,360` bytes (`15 KB`) on disk while retaining a valid `REQ-PRO-120` two-field `DOC-GOV-RULES` header (`Version >= 1.0.63`, `Status: Approved`, `Approver: Rainer Blind (PO)`, `Last-Approved-Baseline`, `Working-Tip-State`, `## Change History`), all 9 Core Rules (`Rule 1`–`Rule 9`), all ASPICE CL1/CL2 invariants (Code Lock `Rule 4.1`, Tier-A Gate 3, Stage 6 Cold Review + Claude second-vendor independence, Human Decision Gate `Erledigt`, 3-`Schicht` cadence, weekly dual-vendor audits, `REQ-PRO-117` Rule 2.7 allowlist/protected-path bijection), Wave 1.1–1.3 rules (`1-of-3 Process-Lane` cap, `CL1/CL2 Pragmatism Filter`, weekly formal ceremony / `post-schicht-handoff` / `record-tier2-pass` / `weekly/YYYY-KWww`, async-first `ASYNC_ACTIVE` & `PO_AWAY` / `PLANNED_ABSENCE` / `stamp-baseline`), and KW52 operational rules (`[PO-AGENDA]`, `banalservice/` auto-escalation, `G52-04` XML/crypto/backup/migration emulator `androidTest`, Pixel 10 raw-sensor archival).
2. **Zero-Loss Historical Archival (`REQ-PRO-191.2`)**: `docs/engineering/rule_history_archive.md` SHALL preserve all existing Legacy Rules `1–85+` rows verbatim AND archive the complete `v1.0.0`–`v1.0.62` `DOC-GOV-RULES` Change History table and condensed historical `ATT-*` rationales moved out of `.agents/rules/aspice_governance.md`.
3. **3-Strikes & Rule-First Policy, Hard Tooling Cap & `tools/` Testing Policy (`REQ-PRO-191.3`)**: `Rule 8.10` in `.agents/rules/aspice_governance.md` (and synchronized references in `.agents/skills/brainstormer/SKILL.md`, `.agents/skills/sprint-planner/SKILL.md`, and `docs/management/tooling_and_doc_inventory.md`) SHALL supersede the `ATT-9547` Measured-Problem Gate with: (a) **3-Strikes & Rule-First Policy** (default response to a rare process slip is fixing the instance + clarifying a 1-line rule or Stage 6 checklist item; no new script or Python check unless the exact same failure occurs `>= 3` times after a clear rule exists AND cannot be covered by existing Gradle/Detekt/Lint/Stage 6), (b) **Hard Process Tooling Cap** (`<= 10` non-test scripts and `<= 25,000` LoC total including behavioral smoke tests in `tools/*.py` post-`ATT-10406`), and (c) **`tools/` Testing Policy** (prohibiting Python unit tests asserting live repository markdown state, current PO approval status, or historical retros, and limiting `tools/test_*.py` to concise behavioral smoke tests for risky logic: Jira role/gate guards, git flock/merge, traceability parser core, CI/release gates).
4. **Contract Test Hygiene & Full Regression Parity (`REQ-PRO-191.4`)**: Brittle live-markdown assertions checking historical `ATT-*` tags or skill-owned CLI recipes inside `.agents/rules/aspice_governance.md` (`test_agent_emulator.py:280,294`, `test_baseline_manager.py:2018,2624`, `test_flock_serialization.py:1821`, `test_host_memory_hygiene.py:742`, `test_jira_story_points.py:753`, `test_jira_util.py:3728`) SHALL be scoped to their authoritative `.agents/skills/*/SKILL.md` / `rule_history_archive.md` files while keeping 100% of Group A Python & Kotlin (`ReleaseCiAndLintConfigContractTest`) checks, `verify_skills.py`, and `verify_requirement_governance.py` passing.

### Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Net-new `REQ-PRO-191` (`.1`–`.4`), refining `[Verified]` `REQ-PRO-141` (`ATT-9547` `Rule 8.10`) and `REQ-PRO-120` (`ATT-8164` `DOC-GOV-RULES`).
2. **Historical Origin & Commit Trace**: `ATT-8164`, `ATT-9547`, incremental `v1.0.0`–`v1.0.62` updates through `ATT-10665` (`ad1c4f4f`).
3. **Root Reason for Existing Formulation**: Kept binding rules and CLI recipes inline to prevent context drift and deterred unbacked tooling proposals.
4. **Preservation of Core Invariants**: All 9 Core Rules, ASPICE CL1/CL2 invariants, Wave 1.1–1.3 rules, and KW52 hardening stay binding; exact CLI recipes remain authoritative in `.agents/skills/*/SKILL.md`; `v1.0.0`–`v1.0.62` history is archived verbatim in `docs/engineering/rule_history_archive.md`.

---

## 2. 9-Language Localization Parity Audit
`N/A - 0 UI/string changes` (governance rules, archive, skills, management inventory, and Python test contracts only; zero edits to `app/src/main/res/values*/strings*.xml`).

---

## 3. Acceptance Criteria (Given-When-Then) & Test Traceability Matrix (`TST-PRO-191`)
| Test ID | Target Suite | Given-When-Then Verification Scope (`@tst("TST-PRO-191.*")`) | Maps To |
| :--- | :--- | :--- | :--- |
| `TST-PRO-191.1` | `tools/test_aspice_swe_audit.py` | **AC-1 15 KB Rulebook & Core Invariants**: Given condensed `.agents/rules/aspice_governance.md`, When measuring byte size and validating structure, Then size is `<= 15,360` bytes (`15 KB`), `DOC-GOV-RULES` header (`v>=1.0.63`) is valid, and all 9 Core Rules + ASPICE CL1/CL2 + Wave 1.1–1.3 + KW52 invariants are present. | `REQ-PRO-191.1` |
| `TST-PRO-191.2` | `tools/test_aspice_swe_audit.py` | **AC-1/Archive Zero-Loss History**: Given updated `docs/engineering/rule_history_archive.md`, When inspecting sections, Then Legacy Rules `1–85+` and archived `v1.0.0`–`v1.0.62` `DOC-GOV-RULES` Change History rows are preserved intact. | `REQ-PRO-191.2` |
| `TST-PRO-191.3` | `tools/test_aspice_swe_audit.py` | **AC-2 Rule 8.10 Policies**: Given updated `Rule 8.10` in `.agents/rules/aspice_governance.md` and synced `brainstormer`/`sprint-planner` skills + `tooling_and_doc_inventory.md`, When reviewed/asserted, Then 3-Strikes (`>= 3`), `<= 10` scripts / `<= 25,000` LoC cap, and `tools/` Testing Policy are explicitly specified. | `REQ-PRO-191.3` |
| `TST-PRO-191.4` | `tools/test_*.py` (11 suites), `ReleaseCiAndLintConfigContractTest.kt`, `verify_skills.py`, `verify_requirement_governance.py` | **Regression Parity**: Given condensed `aspice_governance.md` and Group B test scoping, When all 11 Python test suites, Kotlin `ReleaseCiAndLintConfigContractTest`, `verify_skills.py`, and `verify_requirement_governance.py` execute, Then 100% pass with `0` regressions and `0` new `tools/*.py` scripts. | `REQ-PRO-191.4` |
