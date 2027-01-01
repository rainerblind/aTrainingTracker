# Stage 3 Implementation Plan: ATT-11088 — Codify Lean Android Testing Pyramid & Anti-Fragmentation Policy

**Ticket**: [ATT-11088](https://rainerblind.atlassian.net/browse/ATT-11088) | **Parent Epic**: [ATT-10406](https://rainerblind.atlassian.net/browse/ATT-10406) (Wave 2.5) | **Target Release**: `V5.0.1` | **Risk Tier**: `tier-a`  
**Requirements**: `REQ-PRO-195` (`.1`–`.2`) | **Tests**: `TST-PRO-195` (`.1`–`.2`) | **Code Lock**: Active (`0` edits in `.agents/`, `docs/coding_standards.md`, `tools/`, `app/src/`)  
**Author**: AI Agent 1 (Lane 2 Author) | **Date**: 2027-01-01

---

## 1. Architectural Design & File-by-File Blueprint (`REQ-PRO-195.1`–`.2`)
* **1A. `.agents/rules/aspice_governance.md` (`v1.0.64 -> v1.0.65`, `15,110 B -> <= 15,280 B`, hard ceiling `<= 15,360 B`, `REQ-PRO-195.1`)**:
  * Preserve `REQ-PRO-120` two-field header (`Status: Approved`, `Approver: Rainer Blind (PO)`, `Last-Approved-Baseline: 2026-KW52 @ 5c891d1c`, `Working-Tip-State: Reviewed (delta since 5c891d1c)`) and bump `Version: 1.0.65`.
  * `Rule 7.5` (`L46`): Append concise cross-reference `Android tests obey Rule 8.10.4.` (`~+31 B`).
  * `Rule 8.10` (`L54–57`): Tighten non-contract wording of heading & items `1–3` (`~-184 B`) and verbose `1.0.63` Change History row (`L68`, `~-181 B`) while preserving **100%** of contract-asserted tokens (`DOC-GOV-RULES`, `Rule 1`–`9`, `Rule 2.7` allowlist/protected bijection untouched, `3-Strikes`, `<= 10`, `25,000`, `Testing Policy`, `rule_history_archive.md`, `REQ-PRO-144`/`Play Store Open Testing`/`stage-beta-bundle`, `kotlin.daemon.jvmargs=...`, `docs/engineering/community/`, `ATT-10665`/`ASYNC_ACTIVE`/`PO_AWAY`/`PLANNED_ABSENCE`/`po-away`/`stamp-baseline`, `post-schicht-handoff`/`record-tier2-pass`/`weekly/YYYY-KWww`/`risk_register_archive_2026.md`, `1-of-3 Process-Lane`, `CL1/CL2 Pragmatism Filter`, `Wochen Review & Retro`, `read_file`/`Documentation Code-Grounding`/`Architecture Maintenance`/`SWE.2`).
  * Add **`Rule 8.10.4 (Android Testing Policy)`** (`~+365 B`): Pure-JVM JUnit first (ViewModels/reducers/repos/formatters/math/parsers; Robolectric only for `createComposeRule()` UI, real SQLite/Android lifecycle, or `§5.1a` shadows); extend canonical `*Test.kt` (max 1 Robolectric UI suite/screen; S6 bounces unnecessary new `<= 3`-test Robolectric micro-files); delete signature-only `*Kt` reflection stubs & repoint `@Tst` (no 1:1 Robolectric inflation).
  * Append `v1.0.65` Change History row (`~+115 B`). Verified net delta `~+146 B` $\rightarrow$ **`~15,256 B <= 15,360 B`** (`>= 80 B` headroom).
* **1B. `docs/coding_standards.md` (`v1.0.6 -> v1.0.7`, `REQ-PRO-195.1`)**:
  * Update header (`Version: 1.0.7`, `Working-Tip-State: Reviewed (delta since 5c891d1c)`, keeping `Status: Approved`, `Approver: Rainer Blind (PO)`, `Last-Approved-Baseline: 2026-KW52 @ 5c891d1c`) and append `1.0.7` Change History row.
  * `§5.4` (`L257–258`): Add 1-line cross-reference to `§5.4a` clarifying that behavioral `createComposeRule()` tests extend the screen's single consolidated UI suite (never 1-for-1 Robolectric replacement of signature stubs), preserving verbatim tokens `createComposeRule()`, `UiReflectionOnlyTestAuditContractTest`, and `Excision/decoupling` (`TST-PRO-132.3`).
  * Insert **`### 5.4a Lean Android Testing Pyramid & Anti-Fragmentation Policy (ATT-11088 / REQ-PRO-195 / Rule 8.10.4)`**: Codify (1) **Pure-JVM First** (`~2 ms` vs `~2,000 ms`) with explicit carve-outs for `createComposeRule()` UI, real SQLite/Android lifecycle, and `§5.1a` platform shadows (`ShadowAudioTrack`/`ShadowBluetoothGatt`/`ShadowSensorManager`); (2) **Extend Existing Canonical Suites** (`<ClassUnderTest>Test.kt` / `<Screen>UiTest.kt`, max **1** consolidated Robolectric `createComposeRule()` UI suite per screen/dialog; net-new `1–3`-test per-ticket Robolectric micro-files prohibited & bounced at Stage 6); and (3) **Delete Signature-Only Reflection Stubs** (delete pure `Class.forName`/`declaredMethods` `*Kt` stubs & repoint `@Tst` to pure-JVM or consolidated screen suites rather than 1-for-1 Robolectric inflation).
* **1C. Stage 2–6 Skills (`.agents/skills/stage{2,3,4,5,6}*/SKILL.md`, `REQ-PRO-195.2`)**:
  * `stage2-req-test-spec/SKILL.md` (`L35–38`): Specify pure-JVM JUnit tests by default for ViewModels/reducers/repos/formatters/math/parsers; when specifying UI/Robolectric tests, target the existing canonical `<ClassUnderTest>Test.kt`/`<Screen>UiTest.kt` (`docs/coding_standards.md` §5.4a).
  * `stage3-impl-plan/SKILL.md` (`L46`): Require planned `@Tst` targets to name the existing canonical test suite to extend (max 1 Robolectric UI suite/screen; prohibit planning net-new `1–3`-test Robolectric micro-files) and schedule deletion + `@Tst` repointing for signature-only `*Kt` reflection stubs instead of 1-for-1 Robolectric replacement (`Rule 8.10.4`).
  * `stage4-implementation/SKILL.md` (`L33`): Extend the `REQ-PRO-132` bullet (preserving `createComposeRule()` verbatim) with the 3 Lean Android Testing Pyramid rules (`Rule 8.10.4`, `docs/coding_standards.md` §5.4a).
  * `stage5-verification/SKILL.md` (`L34`): Extend the `REQ-PRO-132` bullet (preserving `createComposeRule()` verbatim and keeping `L32` `ATT-11087` Daily Tier-2 slow-corpus guidance untouched) to confirm zero unnecessary net-new `<= 3`-test Robolectric micro-files and clean `@Tst` repointing for any deleted reflection stubs.
  * `stage6-final-review/SKILL.md` (`L107–112`, Section 6): Add **`Lean Android Testing Pyramid & Anti-Fragmentation Bounce Trigger (`ATT-11088`, `Rule 8.10.4`, `docs/coding_standards.md` §5.4a)`** mandating **`BOUNCE`** if `git diff` creates unnecessary net-new `<= 3`-test Robolectric micro-files for an already-covered component/screen (or > 1 Robolectric `createComposeRule()` UI suite per screen/dialog), wraps pure-JVM-testable logic in `RobolectricTestRunner` without Compose/SQLite/`§5.1a` shadow need, or converts deleted signature-only `*Kt` reflection stubs 1-for-1 into new Robolectric classes.
* **1D. Method-Level `@tst` Linkage Without Brittle Live-Markdown Assertions (`Rule 8.10.3`, `REQ-PRO-099.3`)**:
  * `tools/test_aspice_swe_audit.py:610`: `@tst("TST-PRO-191.1")` $\rightarrow$ `@tst("TST-PRO-191.1", "TST-PRO-195.1")` (`+0` LoC; enforces `<= 15,360 B` cap & 9 Core Rules).
  * `tools/test_verify_skills.py:23`: `@tst("TST-PRO-187.4")` $\rightarrow$ `@tst("TST-PRO-187.4", "TST-PRO-195.2")` (`+0` LoC; enforces `verify_skills(REPO_ROOT)` across all 13 skills). **UI Consistency**: `N/A — 0 UI/string changes`.

---

## 2. Target Byte & LoC Budgets (`REQ-PRO-129.2`, `REQ-PRO-191.1`, `Rule 8.10`)
*Zero `app/src/**` edits; zero `values*/strings*.xml` edits; zero new `tools/*.py` scripts (`+0`); zero brittle live-markdown assertions (`Rule 8.10.3`).*
* `.agents/rules/aspice_governance.md`: `15,110 B` $\rightarrow$ **`<= 15,280 B`** (hard ceiling `15,360 B`).
* `docs/coding_standards.md`: `367` $\rightarrow$ `<= 395` lines (`<= +28` lines).
* `.agents/skills/stage{2,3,4,5,6}*/SKILL.md`: `<= +8` lines each; `tools/test_aspice_swe_audit.py` & `tools/test_verify_skills.py`: `+0` LoC.

---

## 3. Atomic Implementation Sequence (Stage 4 — Strictly Post-Gate-3 `PASS`)
1. **Step 0 (`Rule 4.1` Code Lock)**: Run `python3 tools/jira_util.py check-gate <IMPL_PLAN_SUBTASK_KEY>` (`GATE_PASSED`) before modifying `.agents/`, `docs/coding_standards.md`, or `tools/`.
2. **Step 1 (`REQ-PRO-195.1`)**: Edit `.agents/rules/aspice_governance.md` (`v1.0.65`, verify `wc -c <= 15360`) and `docs/coding_standards.md` (`v1.0.7`, `§5.4` + `§5.4a`).
3. **Step 2 (`REQ-PRO-195.2`)**: Apply minimal surgical updates to `.agents/skills/stage{2,3,4,5,6}*/SKILL.md` preserving frontmatter and all contract markers.
4. **Step 3 (`@tst` Linkage — `Rule 8.10.3`)**: Add `"TST-PRO-195.1"` to `tools/test_aspice_swe_audit.py:610` and `"TST-PRO-195.2"` to `tools/test_verify_skills.py:23` (`+0` LoC).
5. **Step 4 (Stage 5 Verification)**: Run Python contract/skill suites, Kotlin `UiReflectionOnlyTestAuditContractTest` + `ReleaseCiAndLintConfigContractTest`, `verify_skills.py`, `verify_requirement_governance.py`, and `auto_gate.py --ticket ATT-11088 --tier tier-a --write-bundle`; promote `REQ-PRO-195`/`TST-PRO-195` to `[Verified]` and author `docs/engineering/walkthroughs/ATT-11088_walkthrough.md`.

---

## 4. Pre-Submission Architectural Self-Check (`ATT-10186`)
* **Invariants**: `os.path.getsize(".agents/rules/aspice_governance.md") <= 15360`; 100% preservation of `Rule 2.7` allowlist/protected bijection, `Rule 8.10` `3-Strikes`/`<= 10`/`25,000`/`Testing Policy`, `REQ-PRO-132` (`createComposeRule()`/`UiReflectionOnlyTestAuditContractTest`/`Excision/decoupling`), `§5.1a` platform shadows, and `ATT-11087` Daily Tier-2 slow-corpus deferral; valid `REQ-PRO-120` two-field headers; `0` `app/src/**` edits; `0` new `tools/*.py` scripts.
* **Concurrency & File-I/O Ownership**: Documentation/policy & 2-decorator edits only (no runtime threads, locks, or DB dispatchers); Gradle contract verification runs serialized under `python3 tools/parallel_sprint_lock.py` (`/tmp/att_build_merge.lock`).
* **Failure & Rollback Behavior**: Any byte-cap overflow (`> 15,360 B`), token regression, header error, or skill frontmatter failure fails deterministically in `test_aspice_swe_audit.py`, `verify_skills.py`, `verify_requirement_governance.py`, or `UiReflectionOnlyTestAuditContractTest`; all changes remain isolated on `feature/ATT-11088` until Stage 6 Cold Review `PASS`.
* **Explicit Test Contract & `@tst` Linkage (`TST-PRO-195.1`–`.2`)**:
  `python3 -m unittest tools/test_aspice_swe_audit.py tools/test_verify_skills.py tools/test_verify_requirement_governance.py tools/test_baseline_manager.py tools/test_jira_story_points.py tools/test_jira_util.py tools/test_parallel_sprint_lock.py && python3 tools/verify_skills.py && python3 tools/parallel_sprint_lock.py --timeout 1800 --cmd-timeout 600 -- ./gradlew :app:testDebugUnitTest --rerun --tests "com.atrainingtracker.trainingtracker.build.UiReflectionOnlyTestAuditContractTest" --tests "com.atrainingtracker.trainingtracker.build.ReleaseCiAndLintConfigContractTest"`
