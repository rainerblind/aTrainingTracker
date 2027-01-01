# Stage 5 Verification Walkthrough: ATT-11088 — Codify Lean Android Testing Pyramid & Anti-Fragmentation Policy

**Ticket**: [ATT-11088](https://rainerblind.atlassian.net/browse/ATT-11088) (`2 SP`, `Verbesserung`, `tier-a`) | **Epic**: [ATT-10406](https://rainerblind.atlassian.net/browse/ATT-10406) (Wave 2.5) | **Target Release**: `V5.0.1`  
**Active Sprint**: `2026-12-31_03_Nacht` | **Branch**: `feature/ATT-11088` | **Gate 3**: `ATT-11095` (`GATE_PASSED`)  
**Requirements / Tests**: `REQ-PRO-195` (`.1`–`.2`) / `TST-PRO-195` (`.1`–`.2`) `[Verified]` | **Author**: AI Agent 1 (Lane 2 Author) | **Date**: 2027-01-01

---

## 1. Summary of Implemented Changes
1. **`.agents/rules/aspice_governance.md` (`v1.0.64 -> v1.0.65`, `15,243 B <= 15,280 B` target / `<= 15,360 B` hard ceiling, `REQ-PRO-195.1`)**:
   * Added `Rule 7.5` cross-reference (`Android tests obey Rule 8.10.4.`) and **`Rule 8.10.4` (Android Testing Policy)**: pure-JVM first (`createComposeRule()` UI, SQLite, `§5.1a` shadows only for Robolectric), extend canonical `*Test.kt` (max 1 Robolectric UI suite/screen; S6 bounces new `<= 3`-test Robolectric micro-files), and delete signature-only `*Kt` reflection stubs + repoint `@Tst` (no 1:1 Robolectric inflation).
   * Tightened adjacent non-contract prose (`Rule 8.10.1–.3` & `1.0.63`–`1.0.64` changelog rows) while keeping `DOC-GOV-RULES` two-field header (`Status: Approved`, `Approver: Rainer Blind (PO)`, `Last-Approved-Baseline: 2026-KW52 @ 5c891d1c`, `Working-Tip-State: Reviewed (delta since 5c891d1c)`) and **100%** of contract-checked tokens intact.
2. **`docs/coding_standards.md` (`v1.0.6 -> v1.0.7`, `380 <= 395` lines, `REQ-PRO-195.1`)**:
   * Updated `REQ-PRO-120` two-field header (`Working-Tip-State: Reviewed (delta since 5c891d1c)`) and Change History.
   * Clarified `§5.4` (preserving `createComposeRule()`, `UiReflectionOnlyTestAuditContractTest`, and `Excision/decoupling` verbatim per `TST-PRO-132.3`) and added **`§5.4a Lean Android Testing Pyramid & Anti-Fragmentation Policy`** codifying pure-JVM first (`~2 ms` vs `~2,000 ms`) with `createComposeRule()`/SQLite/`§5.1a` carve-outs, canonical suite extension (max 1 Robolectric UI suite/screen), and signature-only reflection stub deletion without 1-for-1 Robolectric inflation.
3. **Stage 2–6 Skills (`.agents/skills/stage{2,3,4,5,6}*/SKILL.md`, `REQ-PRO-195.2`)**:
   * Aligned `stage2-req-test-spec`, `stage3-impl-plan`, `stage4-implementation`, and `stage5-verification` (retaining `createComposeRule()` in Stages 4–5 and `ATT-11087` Daily Tier-2 slow-corpus deferral in `stage5-verification/SKILL.md` `L32`) to enforce pure-JVM first, canonical suite extension, and reflection-stub deletion.
   * Added explicit **`Lean Android Testing Pyramid & Anti-Fragmentation Bounce Trigger`** in `stage6-final-review/SKILL.md` Section 6 mandating `BOUNCE` for unnecessary net-new `<= 3`-test Robolectric micro-files, pure-JVM-testable logic wrapped in Robolectric, or 1-for-1 Robolectric inflation of retired reflection stubs.
4. **Method-Level `@tst` Linkage (`Rule 8.10.3` Compliant, `+0` LoC)**:
   * Added `"TST-PRO-195.1"` to `tools/test_aspice_swe_audit.py:610` (`@tst("TST-PRO-191.1", "TST-PRO-195.1")`) and `"TST-PRO-195.2"` to `tools/test_verify_skills.py:23` (`@tst("TST-PRO-187.4", "TST-PRO-195.2")`) with **zero** brittle live-markdown assertions and **zero** new `tools/*.py` scripts.

---

## 2. Verification Results & Explicit Test Scope
*Scope: Targeted Python governance/skill/contract suites + `tools/verify_skills.py` + `tools/auto_gate.py --write-bundle` + Kotlin contract token checks (zero `app/src/**` edits; zero Gradle compilation changes).*

| Check / Suite | Scope & Result | Maps To |
| :--- | :--- | :--- |
| `wc -c .agents/rules/aspice_governance.md` | **`15,243 B`** (`<= 15,280 B` plan target; `<= 15,360 B` `TST-PRO-191.1` hard ceiling; `117 B` headroom) | `REQ-PRO-195.1`, `TST-PRO-195.1` |
| `python3 tools/verify_skills.py` | **PASS (`13/13` skills & required templates valid)** | `REQ-PRO-195.2`, `TST-PRO-195.2` |
| `python3 -m unittest` (11 governance-reader suites: `test_aspice_swe_audit`, `test_verify_skills`, `test_doc_and_system_contracts`, `test_host_memory_hygiene`, `test_jira_accounts`, `test_flock_serialization`, `test_verify_requirement_governance`, `test_baseline_manager`, `test_jira_story_points`, `test_jira_util`, `test_parallel_sprint_lock`) | **PASS (`677/677` tests, `0` failed, `0` skipped)**; post-trim re-run `test_aspice_swe_audit` + `test_verify_skills` **PASS (`22/22`)** | `TST-PRO-195.1`, `TST-PRO-195.2` |
| Kotlin Contract Token Audit (`UiReflectionOnlyTestAuditContractTest` `TST-PRO-132.3` + `ReleaseCiAndLintConfigContractTest` `REQ-PRO-144` + `ATT-11087` `stage5` `L32`) | **PASS** — `createComposeRule()`, `UiReflectionOnlyTestAuditContractTest`, `Excision/decoupling`, `REQ-PRO-144`, `Play Store Open Testing`, `stage-beta-bundle`, `OfflineTelemetryCorpusSlowReplayTest`, `--cmd-timeout 2400` all verified intact | `REQ-PRO-195.1`, `REQ-PRO-195.2` |
| `tools/auto_gate.py --ticket ATT-11088 --tier tier-a --base-ref sprint/2026-12-31_03_Nacht --write-bundle` | **PASS** — SHA-256 evidence bundle archived in [`docs/engineering/test_evidence/tickets/ATT-11088/`](../test_evidence/tickets/ATT-11088/manifest.json) | `REQ-PRO-195`, `TST-PRO-195` |

---

## 3. Acceptance Criteria & Governance Invariants Checklist
- **AC-1 (Governance & Coding Standards Alignment)**: **MET** — `.agents/rules/aspice_governance.md` (`v1.0.65`, `15,243 B`) & `docs/coding_standards.md` (`v1.0.7`, `§5.4`/`§5.4a`) codify all 3 invariants with valid `REQ-PRO-120` two-field headers.
- **AC-2 (Stage 2–6 Skill Enforcement)**: **MET** — `.agents/skills/stage{2,3,4,5,6}*/SKILL.md` align end-to-end including Stage 6 Section 6 `BOUNCE` trigger; `verify_skills.py` exits `0` (`13/13`).
- **Invariants**: `0` `app/src/**` edits; `0` `values*/strings*.xml` edits (`Localization Parity: N/A`); `0` new `tools/*.py` scripts (`Rule 8.10.2`); `0` brittle live-markdown assertions added (`Rule 8.10.3`); `feature/ATT-11088` preserved intact for Stage 6 Cold Review (`REQ-PRO-125`); `Lösungsversion` `None` in-sprint (Target `V5.0.1`).
