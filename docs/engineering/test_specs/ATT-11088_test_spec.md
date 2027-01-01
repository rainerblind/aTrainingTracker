# Stage 2 Requirement & Test Specification: ATT-11088 — Codify Lean Android Testing Pyramid & Anti-Fragmentation Policy

**Ticket**: [ATT-11088](https://rainerblind.atlassian.net/browse/ATT-11088) | **Parent Epic**: [ATT-10406](https://rainerblind.atlassian.net/browse/ATT-10406) (Wave 2.5) | **Target Release**: `V5.0.1` | **Risk Tier**: `tier-a`  
**Reserved IDs**: `REQ-PRO-195` (`.1`–`.2`), `TST-PRO-195` (`.1`–`.2`) | **Localization Parity**: `N/A - 0 UI/string changes`  
**Author**: AI Agent 1 (Lane 2 Author) | **Date**: 2027-01-01

---

## 1. Formal Requirement Specification (`REQ-PRO-195`)
- **Title**: Lean Android Testing Pyramid & Anti-Fragmentation Policy across Governance Rules, Coding Standards & Stage 2–6 Skills (`ATT-11088`, Epic `ATT-10406` Wave 2.5) `[Planned]`
- **Priority**: Medium | **Type**: Non-Functional | **Verification Method**: Unit, Review
- **Living Shards**: `docs/requirements/req_process_stability_part3.md` (`v1.0.184`), `docs/tests/tst_process_stability_part3.md` (`v1.0.12`)

### Normative Clauses (`REQ-PRO-161` `Q1`–`Q5` Single-`SHALL` Atomic)
1. **Core Governance Rulebook & Coding Standards Policy Codification (`REQ-PRO-195.1`, `.agents/rules/aspice_governance.md`, `docs/coding_standards.md`)**: `.agents/rules/aspice_governance.md` (`Rule 7.5` cross-reference + `Rule 8.10.4` Android Testing Policy, strictly `<= 15,360` bytes with `REQ-PRO-120` two-field header `v1.0.65`) and `docs/coding_standards.md` (`§5.4` clarification + dedicated `§5.4a`, `REQ-PRO-120` two-field header `v1.0.7`) SHALL codify three binding Android testing invariants: (a) **Pure-JVM First** (`~2 ms` vs `~2,000 ms` — ViewModels, state reducers, repositories, formatters, chart/geometry math, and parsers tested in pure-JVM JUnit with zero `RobolectricTestRunner`/`createComposeRule()`, preserving Robolectric for `createComposeRule()` UI, real SQLite/Android lifecycle tests, and `§5.1a` platform state-machine shadows), (b) **Extend Existing Canonical Suites** (add `@Test` methods to `<ClassUnderTest>Test.kt` or `<Screen>UiTest.kt` with at most **1** consolidated Robolectric `createComposeRule()` UI suite per screen/dialog, prohibiting net-new `1–3`-test per-ticket Robolectric micro-files when a component suite already exists), and (c) **Delete Signature-Only Reflection Stubs** (delete pure `Class.forName`/`declaredMethods` `*Kt` signature-existence stubs and repoint `@Tst` annotations to pure-JVM or consolidated screen tests rather than converting stubs 1-for-1 into new Robolectric classes, while preserving genuine `createComposeRule()` verification for created/modified `@Composable`s per `REQ-PRO-132`).
2. **Stage 2–6 Skill Alignment & Stage 6 Anti-Fragmentation Bounce Trigger (`REQ-PRO-195.2`, `.agents/skills/stage{2,3,4,5,6}*/SKILL.md`)**: `.agents/skills/stage2-req-test-spec/SKILL.md`, `.agents/skills/stage3-impl-plan/SKILL.md`, `.agents/skills/stage4-implementation/SKILL.md`, `.agents/skills/stage5-verification/SKILL.md`, and `.agents/skills/stage6-final-review/SKILL.md` SHALL enforce the three Lean Android Testing Pyramid & Anti-Fragmentation invariants end-to-end across specification (Stage 2), planning (Stage 3), implementation & verification (Stages 4–5, preserving `REQ-PRO-132` `createComposeRule()` & `ATT-11087` Daily Tier-2 slow-corpus deferral), and adversarial Stage 6 Cold Review (`BOUNCE` trigger in Section 6 whenever a diff introduces unnecessary net-new `<= 3`-test Robolectric micro-files for an existing component/screen, wraps pure-JVM-testable logic in Robolectric, or performs 1-for-1 Robolectric inflation of deleted reflection stubs), while keeping `tools/verify_skills.py` passing across all 13 skills.

### Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Net-new `REQ-PRO-195` (`.1`–`.2`), complementing `[Verified]` `REQ-PRO-191` (`ATT-10410`), `REQ-PRO-132` (`ATT-8198`/`ATT-9179`/`ATT-10285`), and `REQ-PRO-194` (`ATT-11087`).
2. **Historical Origin & Commit Trace**: `ATT-4028` (`REQ-TST-002`), `ATT-8198` (`REQ-PRO-132`), `ATT-10410` (`d824bc61`, `<= 15,360 B` cap & `Rule 8.10`), `ATT-10788` (`b89d126d`, `§5.1a`), and `ATT-11087` (`9ce1ff22`, slow-corpus & non-UI transitive UI cap).
3. **Root Reason for Existing Formulation**: `REQ-PRO-132` prevented fake reflection-only UI tests from masquerading as Compose verification, while `ATT-10410` kept `aspice_governance.md` token-compact (`<= 15 KB`).
4. **Preservation of Core Invariants**: Retains `aspice_governance.md <= 15,360 B` (`TST-PRO-191.1`) & all contract-checked tokens, genuine `createComposeRule()` verification for created/modified `@Composable`s (`REQ-PRO-132` / `TST-PRO-132.3`), `§5.1a` platform state-machine shadows (`ATT-10788`), `ATT-11087` Daily Tier-2 slow-corpus deferral (`REQ-PRO-194`), and `Rule 8.10.3` zero live-markdown assertions in `tools/test_*.py`.

---

## 2. 9-Language Localization Parity Audit
`N/A - 0 UI/string changes` (governance rulebook, coding standards, Stage 2–6 skills, living specs, and `@tst` decorator linkage only; zero `app/src/main/res/values*/strings*.xml` edits).

---

## 3. Acceptance Criteria (Given-When-Then) & Test Traceability Matrix (`TST-PRO-195`)
| Test ID | Target Suite | Given-When-Then Verification Scope (`@tst("TST-PRO-195.*")`, `Rule 8.10.3` compliant) | Maps To |
| :--- | :--- | :--- | :--- |
| `TST-PRO-195.1` | `tools/test_aspice_swe_audit.py`, `verify_requirement_governance.py`, `UiReflectionOnlyTestAuditContractTest.kt`, `ReleaseCiAndLintConfigContractTest.kt` | **AC-1 Governance & Coding Standards Alignment**: Given `.agents/rules/aspice_governance.md` (`v1.0.65`) and `docs/coding_standards.md` (`v1.0.7`, `§5.4`/`§5.4a`), When verified via `test_aspice_swe_audit.py` (`@tst("TST-PRO-191.1", "TST-PRO-195.1")`), `verify_requirement_governance.py`, Python contract suites, and Kotlin `UiReflectionOnlyTestAuditContractTest` + `ReleaseCiAndLintConfigContractTest`, Then all 3 invariants are codified, `aspice_governance.md <= 15,360 B`, two-field `REQ-PRO-120` headers pass, and zero brittle live-markdown assertions are added. | `REQ-PRO-195.1` |
| `TST-PRO-195.2` | `tools/test_verify_skills.py`, `tools/verify_skills.py`, `UiReflectionOnlyTestAuditContractTest.kt` | **AC-2 Stage 2–6 Skill Enforcement**: Given `.agents/skills/stage{2,3,4,5,6}*/SKILL.md`, When verified via `test_verify_skills.py` (`@tst("TST-PRO-187.4", "TST-PRO-195.2")`), `verify_skills.py` (`13/13`), `UiReflectionOnlyTestAuditContractTest`, and adversarial review, Then Stages 2–5 direct pure-JVM first, extending canonical suites, and deleting signature-only reflection stubs, Stage 6 mandates `BOUNCE` for unnecessary net-new `<= 3`-test Robolectric micro-files, and `verify_skills.py` exits `0`. | `REQ-PRO-195.2` |
