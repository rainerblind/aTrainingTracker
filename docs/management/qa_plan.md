# Project Quality Assurance Strategy & Plan: aTrainingTracker

**Document ID**: `DOC-MGT-QA`  
**Document Identifier**: `QA-PLAN-ATT`  
**Standard**: ASPICE 4.0 `SUP.1` (Quality Assurance — PAM 4.0 `SUP.1.BP1`–`BP7`)  
**Target Release**: `V5.0.0` | **Version**: 1.3.8  
**Status**: Approved | **Approver**: Rainer Blind (PO) | **Date**: 2026-12-30  
**Last-Approved-Baseline**: 2026-KW52 @ 5c891d1c  
**Working-Tip-State**: Reviewed (delta since 5c891d1c)  
**Governing Tickets**: [ATT-8212](https://atrainingtracker.atlassian.net/browse/ATT-8212), [ATT-8213](https://atrainingtracker.atlassian.net/browse/ATT-8213), [ATT-8164](https://atrainingtracker.atlassian.net/browse/ATT-8164), [ATT-8169](https://atrainingtracker.atlassian.net/browse/ATT-8169), [ATT-8222](https://atrainingtracker.atlassian.net/browse/ATT-8222), [ATT-9494](https://atrainingtracker.atlassian.net/browse/ATT-9494), [ATT-9517](https://atrainingtracker.atlassian.net/browse/ATT-9517), [ATT-9546](https://atrainingtracker.atlassian.net/browse/ATT-9546), [ATT-9567](https://atrainingtracker.atlassian.net/browse/ATT-9567), [ATT-9743](https://atrainingtracker.atlassian.net/browse/ATT-9743), [ATT-9922](https://atrainingtracker.atlassian.net/browse/ATT-9922), [ATT-10061](https://atrainingtracker.atlassian.net/browse/ATT-10061), [ATT-10089](https://atrainingtracker.atlassian.net/browse/ATT-10089), [ATT-10106](https://atrainingtracker.atlassian.net/browse/ATT-10106), [ATT-10186](https://atrainingtracker.atlassian.net/browse/ATT-10186) | **Requirements**: `REQ-PRO-091`, `REQ-PRO-095`, `REQ-PRO-096`, `REQ-PRO-061`, `REQ-PRO-108`, `REQ-PRO-120`, `REQ-PRO-123`, `REQ-PRO-135`, `REQ-PRO-136`, `REQ-PRO-145`, `REQ-PRO-148`, `REQ-TST-005`  

---

## 1. Purpose, Quality Objectives & Independence Strategy (`GP 2.1.1`, `SUP.1.BP1`)

This Quality Assurance (QA) Plan defines the independent quality assurance strategy, organizational independence boundaries (`SUP.1.BP1`), verification levels, non-conformance resolution (`SUP.1.BP6`) and escalation (`SUP.1.BP7`) paths, and automated scheduling controls for **aTrainingTracker**. Its primary objective is to guarantee that work products, engineering processes, and releases satisfy ASPICE 4.0 Capability Level 2 (CL2) requirements, maintain verifiable evidence integrity, and eliminate single-agent or single-vendor blind spots.

> **PAM 4.0 Citation Note (`ATT-9517`)**: Earlier revisions (`1.1.0`–`1.2.6`) cited `GP 2.1.6` for QA independence and used PAM 3.1 `SUP.1.BP1`–`BP6` numbering. In ASPICE PAM 4.0, `GP 2.1.6` governs interface management (*Manage the interfaces between involved parties*), whereas QA independence is **`SUP.1.BP1`**, QA criteria is **`SUP.1.BP2`**, work product assurance is **`SUP.1.BP3`**, process assurance is **`SUP.1.BP4`**, summarizing/communicating QA activities & records is **`SUP.1.BP5`**, non-conformance resolution is **`SUP.1.BP6`**, and non-conformance escalation is **`SUP.1.BP7`**.

---

## 2. Five-Layer Quality Assurance Architecture & Role Independence (`SUP.1.BP1`)

To enforce organizational and technical role independence (`SUP.1.BP1`), aTrainingTracker organizes quality verification across five complementary defense layers:

| Layer | Verification Mechanism | Scope | Responsible Actor | Independence Level |
| :--- | :--- | :--- | :--- | :--- |
| **Layer 1: Automated Contract Gates** | CI, Detekt, PMD, Lint, Kover coverage floors, `auto_gate.py`, `verify_requirement_governance.py` | Per-commit / Per-PR automated regression & syntax gates | Automated Tooling | Tool-Enforced |
| **Layer 2: Stage 6 Cold Final Review** | Independent adversarial diff audit on intact `feature/<KEY>` + live `emulator-5554` / simulator verification & `read_file` screenshot critique prior to `--merge-ticket` (`Rule 3.3`) | Single-ticket `git diff sprint/<SPRINT>...feature/<KEY>` before atomic squash | Fresh Cold `Anthropic Claude` (`tier-a`, or tagged fallback), `Pro`/`Neon` (`tier-b` complex/UI), or `Flash` (`tier-c`) (`agent2`) | Fresh-Context & Second-Vendor Independence (`SUP.1.BP1`) |
| **Layer 3: Sprint Process QA Audits** | Sampled ASPICE process compliance audits recorded in `docs/engineering/qa_audits/sprint_<id>.md` with tier-aware deliverables/gates & controlled provenance | $\ge \max(2, \lceil 0.10 \times N \rceil)$ sampled merged sprint tickets per `Schicht` | Dedicated **`qa`** role (`jira_util.py --as qa qa-audit`; refuses `agent1`/`agent2`/`coordinator`; truthfully reports `Dedicated QA account` vs `Provisional fallback credential`) | Role-Isolated Process Independence (`SUP.1.BP1`) |
| **Layer 4: Human Acceptance & Device Ride Verification** | End-to-end on-device verification on Google Pixel (`REQ-TST-004`) & Weekly PO Decision Session (`po_weekly_session.py`, `ATT-9545`) | Physical BLE/ANT+ sensors, GPS, UI ergonomics, signed baseline | Human Product Owner | External Human Gate |
| **Layer 5: Weekly Dual-Vendor Holistic Reviews & QA Sample** | Whole-subsystem code audits, ASPICE process cross-audits, Multi-OS emulator sweeps, weekly full suite, and Weekly Second-Vendor / Human QA Sample (`weekly_qa_*.md`) | Existing codebase subsystems, delta commits & stratified $\ge 5\%$ (min 5 tickets across `tier-a`/`tier-b`/`tier-c`) + 1-process weekly sample | **Dual AI Vendors: Google Gemini + Anthropic Claude** (or Human PO) | **Cross-Vendor / External Independence (`SUP.1.BP1`)** |

---

## 3. Quality Criteria & Work Product Standards (`SUP.1.BP2`, `SUP.1.BP3`)

All engineering work products are evaluated against standardized objective quality criteria (`SUP.1.BP2`) and verified prior to integration (`SUP.1.BP3`):
1. **Source Code & Architecture**:
   - Zero new Detekt / PMD / Android Lint warnings; adherence to architectural invariants in `docs/coding_standards.md`.
   - Global coverage floors: $\ge 70\%$ line, $\ge 50\%$ branch coverage via Kover (`./gradlew koverVerifyDebug`).
   - Clean lifecycle management: try-with-resources for SQLite cursors, zero UI-thread blocking, zero Compose snapshot writes during composition.
   - Code-grounding: every symbol, class, and method in `docs/architecture.md` must correspond to authentic code in `app/src/main/`.
2. **User Interface & Localization**:
   - 100% translation parity across all 9 supported locales (`EN, DE, ES, FR, IT, JA, NL, PL, PT`) without raw emoji literals.
   - Ergonomic compliance: visual self-inspection checklist verified across orientation, M3 track artifacts, typography, and touch target size.
3. **Living Documentation & Traceability**:
   - 100% mathematical parity between master index tables and domain shards in `docs/requirements/` and `docs/tests/`.
   - Complete bidirectional traceability between requirements (`REQ-DOM-NNN`) and test cases (`TST-DOM-NNN`).

---

## 4. Assurance of Engineering Processes (`SUP.1.BP4`)

Adherence to defined engineering processes (`SUP.1.BP4`) is enforced through automated lifecycle tooling:
* **AAA Lifecycle Gates (Tier-Aware)**: `tier-a` retains `agent2` Gate 3 pre-implementation plan verification (`check-gate`) plus `tools/auto_gate.py` & Second-Vendor Stage 6; `tier-b` combines Stages 1–5 into `docs/engineering/tickets/<KEY>.md` + `auto_gate.py` + Stage 6; `tier-c` fast lane uses `submit-tier-c` + `auto_gate.py` + Stage 6 Flash (`ATT-9542`, `ATT-9543`). Role `qa` is strictly prohibited from authoring (`submit-stage`, `submit-tier-c`) and gate/Stage 6 verdicts (`gate-verdict`, `final-review-verdict`).
* **Code Lock (Gate 3)**: Modifying production source code on `tier-a` tickets is strictly blocked until Gate 3 (Implementation Plan) passes (`jira_util.py check-gate`).
* **One Commit per Ticket**: Completed tickets are merged post-Stage-6 `PASS` as strictly one squashed atomic commit with `REQ-PRO-108.3` trailers.
* **Sprint Process Audits**: Dedicated `qa` auditor (`jira_util.py --as qa qa-audit`, rejecting `agent1`/`agent2`/`coordinator`) dynamically samples $\ge \max(2, \lceil 0.10 \times N \rceil)$ merged tickets per sprint to verify process conformance with tier-aware assertions and truthful provenance fields (`Auditor Role`, `Account Provisioning`, `Account Isolation`, `Model`, `Vendor`, `Independence Status`).

---

## 5. Non-Conformance Resolution & Escalation (`SUP.1.BP6`, `SUP.1.BP7`)

Whenever non-conformances, gate escapes, or evidence integrity defects are detected:
1. **Classification (`SUP.1.BP2`)**:
   - **Critical**: Evidence fabrication, unverified claims, or severe security/data corruption risks.
   - **Major**: Process deviations, ungrounded requirements, missing test specifications, or role-separation breaches.
   - **Minor**: Documentation typos, formatting discrepancies, or minor metric calculation issues.
2. **Resolution Path (`SUP.1.BP6`)**:
   - In-sprint stage defect $\rightarrow$ `gate-verdict <KEY> REVISION` or `final-review-verdict <KEY> BOUNCE` (healing within lane on `feature/<KEY>`).
   - Systemic or sampled process non-conformance $\rightarrow$ File dedicated deduplicated CAPA ticket under Epic `ATT-8138` / `ATT-232` ranked at `rank-top` (`qa-audit`).
3. **Escalation Path (`SUP.1.BP7`)**:
   - Requirement/design ambiguity or Stage 6 escalation after 5 bounces $\rightarrow$ Assign to `human` with descriptive comment (Rule 6.1 / Rule 3.3).
   - Persistent QA non-conformance (`> 2` sprints open or recurring consecutive-sprint categories) $\rightarrow$ Explicit `⚠️ PO Escalation: Persistent QA Non-Conformance` alert in Ceremony 2 Retrospective and weekly rollup (`REQ-PRO-091.4`).
   - All non-conformances and corrective action resolutions are recorded in Jira comments and summarized in weekly retrospective and audit deliverables.

---

## 6. Quality Assurance Reporting & Records (`SUP.1.BP5`)

To summarize and communicate QA activities (`SUP.1.BP5`) and maintain verifiable audit trails (`SUP.8`), all quality records are formally version-controlled as Configuration Items (`cm_plan.md`):
* `docs/engineering/aspice_audits/`: Versioned weekly dual-vendor ASPICE cross-audit reports (`YYYY-MM-DD_dual_vendor_aspice_audit.md`).
* `docs/engineering/code_reviews/`: Versioned weekly dual-vendor code review reports and `coverage_matrix.md`.
* `docs/engineering/emulator_sweeps/`: Versioned weekly & pre-release serial Multi-OS & 9-language emulator sweep reports (`YYYY-MM-DD_sweep.md`) and per-locale screenshots (`REQ-PRO-135`, `ATT-8222`).
* `docs/engineering/test_evidence/`: Versioned weekly full test suite & Kover coverage snapshots (`weekly_YYYY_KWww.md` / `.json`, `REQ-PRO-136`, `ATT-9567`), per-`Schicht` test evidence, and per-ticket SHA-256 bundles (`tickets/<KEY>/`).
* `docs/engineering/qa_audits/`: Per-sprint QA process compliance audit reports (`sprint_<sprint_id>.md`) and Weekly Second-Vendor / Human QA Sample reports (`weekly_qa_YYYY_KWww.md`).
* `docs/engineering/community/`: Weekly read-only Reddit community & product-idea scan digests (`weekly_reddit_YYYY-KWww.md`, `REQ-PRO-145`, `ATT-10061`).
* `docs/engineering/gates/`: Sprint quality gate export records.
* `docs/engineering/metrics/process_metrics.jsonl`: PA 4.1 quantitative process metrics and PA 4.2 SPC control limits.

---

## 7. Mandatory Weekly Dual-Vendor Review & Verification Mandate (Layer 5)

Under `SWE.2`, `SWE.3.BP4`, `SWE.4.BP2`, and `SUP.1.BP1`/`BP3`/`BP4`/`BP5`, the project mandates regular weekly ("in der Regel wöchentlich", enforced with a **3-day overdue trigger** for Holistic Code Reviews to double matrix rotation velocity and a **5-day overdue trigger** for the remaining 6 pillars for reliable weekend planning visibility) independent reviews, QA sampling, and full-suite verification across **5 weekly pillars**:

### 7.1 Five Weekly Governance & Verification Pillars
1. **ASPICE 4.0 Process & Evidence Cross-Audits (`ATT-8212`, `REQ-PRO-096`)**:
   - Audits living documentation, gate verdicts, test integrity, and ASPICE BP evidence in `docs/engineering/aspice_audits/`.
2. **Holistic Codebase & Architecture Reviews (`ATT-8213`, `REQ-PRO-095`)**:
   - Broad codebase scope: reviews are **NOT** restricted to delta diffs (`<last_sha>..develop`).
   - Every weekly review inspects **full production & test subsystem slices** of the existing codebase alongside recent changes, systematically tracking progress via `docs/engineering/code_reviews/coverage_matrix.md` across all 9 package domains (`tracker/`, `banalservice/`, `database/`, `exporter/`, `ui/tracking/`, `ui/aftermath/`, `ui/settings/`, `tools/`, `test/`).
   - Reconciles findings into `docs/engineering/code_reviews/YYYY-MM-DD_dual_vendor_code_review.md` and files actionable Bug/Improvement tickets under Epic `ATT-232` / `ATT-8138`.
3. **Serial Multi-OS & 9-Language Emulator UI Verification Sweeps (`ATT-8222`, `ATT-9743`, `ATT-9922` / `REQ-PRO-135`, `REQ-TST-005`)**:
   - Executed serially across representative Android OS levels and all 9 app locales (`en`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`) via `python3 device_testing/run_multi_os_emulator_sweep.py` strictly on `emulator-*` instances (`REQ-TST-004`).
   - Explicitly scrolls scrollable screens (`MorningHrvCheckScreen`, `Settings`, `EditEquipmentDialog`, etc.) when inspecting stress locales (`de`, `pl`, `es`, `fr`, `pt`) so below-the-fold chip/button rows and mid-word orphan breaks (e.g., `"Ruheta / g"`) are never missed.
   - Executes the full on-device instrumented suite (`python3 device_testing/agent_emulator.py exec --ensure -- ./gradlew connectedDebugAndroidTest` per `Rule 9.3`) covering Golden E2E workout flows (`GoldenWorkoutE2eAndroidTest`), real Android config-change/background-foreground resilience (`ActivityLifecycleResilienceAndroidTest`), deep multi-locale Compose sub-screens/dialogs/landscape layouts (`DeepSubscreensMultiLocaleComposeAndroidTest`, `DialogsMultiLocaleComposeAndroidTest`), and SYS.4 interface tests (`SystemInterfaceIntegrationAndroidTest`) during weekly and pre-release verification — keeping daily `Schicht` loops fast (`Rule 7.5` Tier-1 targeted JVM tests + `:app:compileDebugAndroidTestKotlin` only when `androidTest/` changes).
   - Audits `logcat` (`FATAL EXCEPTION`, `ANR`, `StrictMode`, `IllegalFormat*`) and `uiautomator dump` bounds, archiving results under `docs/engineering/emulator_sweeps/YYYY-MM-DD_sweep.md`.
4. **Weekly Full Test Suite, Static Analysis & Kover Snapshot (`ATT-9567`, `ATT-9922` / `REQ-PRO-136`, `REQ-TST-005.4` / `Rule 7.5`)**:
   - Executes the full `:app:testDebugUnitTest --rerun`, `:app:lintDebug`, `:app:detekt`, `:app:koverXmlReportDebug`, `verify_requirement_governance.py`, Python `tools/test_*.py` + `device_testing/test_*.py`, safety linters, and full on-device `./gradlew connectedDebugAndroidTest` (wrapped inside `python3 device_testing/agent_emulator.py exec --ensure -- ...`) on `develop`.
   - Archives the unmodified full-suite and Kover evidence snapshot under `docs/engineering/test_evidence/weekly_YYYY_KWww.md` & `.json` before any targeted re-runs, fixes/triages discovered findings, and rolls up summary results to `Wochen Review & Retro`.
5. **Weekly Second-Vendor / Human QA Sample (`ATT-9546`, `ATT-9517`, `ATT-10186`, `Rule 3.5` / `SUP.1.BP1`)**:
   - At least once weekly (`>= 5` days trigger), an independent Anthropic Claude auditor (`claude-sonnet-5-5-high` / `claude-opus-5-5-high` with verified `planModel`, falling back to Google Gemini only when Claude weekly quota is exhausted with explicit `quota_probe` & deviation tag) or the Human PO conducts a forensic QA sample of a **stratified $\ge 5\%$ weekly ticket sample** ($\max(5, \lceil 0.05 \times N \rceil)$ completed tickets across `tier-a`, `tier-b`, and `tier-c`, or all $N$ tickets when $N < 5$) + **1 process check** (e.g., `Rule 2.7` allowlist, `close-retro` rollup integrity, `po_sessions.jsonl`).
   - Sample selection MUST use the reproducible seeded stratified algorithm (`select_stratified_weekly_qa_sample` in `tools/jira_util.py`, `stratified_proportional_min1_per_tier_seeded_v1`): tickets are sorted deterministically by key within each tier (`tier-a`, `tier-b`, `tier-c`, plus `unlabeled` if present), each non-empty tier receives at least 1 slot when target size permits, remaining slots are allocated proportionally via largest remainder, and tickets are drawn using `random.Random(seed).sample(...)`. The exact seed, algorithm name, tier population counts, per-tier allocations, and selected ticket keys MUST be visible in the Jira ticket brief and recorded in `docs/engineering/qa_audits/weekly_qa_YYYY_KWww.md` so the reviewer can independently reproduce the sample.
   - Verifies Jira changelog/provenance, git diffs, `auto_gate.py` SHA-256 bundles, JUnit summaries/XML totals, and `[STAGE6-PROVENANCE]` tags, archiving unedited findings, vendor, model, `conv_id`, `planModel`, and ticket links in `docs/engineering/qa_audits/weekly_qa_YYYY_KWww.md` (validated by `verify_requirement_governance.py --check-qa-audits`).

### 7.2 Automated Backlog Scheduling & Enforcement (`ensure-weekly-reviews`)
* To guarantee that all 7 weekly pillars (the 5 engineering/QA pillars above under `ATT-232`, plus the PO-gated Play Store Open Testing Beta pillar under `ATT-232` [`REQ-PRO-144`] and the strictly read-only Reddit community & product-idea scan pillar under `ATT-2273` [`REQ-PRO-145`]) cannot be overlooked or deprioritized during active sprints, `tools/jira_util.py ensure-weekly-reviews` runs during Ceremony 1 (Sprint Planning) and Ceremony 2 (Sprint Review) / `Schichtwechsel`.
* Each `ensure_weekly_*_ticket()` helper evaluates its local overdue check **first** (`>= 3` days elapsed since the latest Code Review; `>= 5` days elapsed since the latest completed artifact for the other 6 weekly pillars, with new `develop` commits for emulator sweeps and weekly full test suites); only when overdue does it query Jira (`status != "Erledigt"`, plus same-week deduplication for Play Store Beta and Reddit community scans) to reuse any open/current-week ticket or create a deduplicated `Verbesserung` ticket under Epic `ATT-232` (or `ATT-2273` for Reddit scans) ranked at the very top of the Product Backlog (`add_to_sprint=False`, `rank_top=True`).
* `release-manager/SKILL.md` verifies that the 5 mandatory technical/governance weekly gates (`is_weekly_review_overdue()`, `is_weekly_aspice_audit_overdue()`, `is_weekly_emulator_sweep_overdue()`, `is_weekly_full_test_suite_overdue()`, `is_weekly_qa_sample_overdue()`) are current (`< 3` days for Code Reviews; `< 5` days for the other 4 blocking pillars) prior to production release branch cutting (Play Store Beta and Reddit community scans do not block production releases).

---

## 8. Static Analysis Baseline Governance & Java Tooling Evaluation (SWE.4)

### 8.1 CI Safety Guards & Monotonic Baseline Ratchet (`REQ-PRO-123.1`, `REQ-PRO-123.2`)
* **Custom Safety Linters**: `.github/workflows/android-branch-build.yml` and `.github/workflows/android-release.yml` execute `tools/lint_cursor_safety.py`, `tools/lint_lifecycle_safety.py`, and `tools/lint_safe_enum.py` prior to `:app:assembleDebug` / `:app:assembleRelease`, failing the build on any non-zero exit code.
* **Baseline Ratchet**: `tools/check_static_analysis_baselines.py` verifies `app/detekt-baseline.xml` (starting `9,516` `<ID>` entries; burned down to `9,153` in `ATT-9503`), `app/lint-baseline.xml` (`216` `<issue>` entries, starting `238`, zero `Recycle` suppressions), and `app/pmd-baseline.xml` (`62` `<ID>` entries) never grow relative to the Git base ref or current ceiling (falling back cleanly to ceiling limits on shallow clones), while `tools/sprint_metrics.py` tracks counts and per-sprint deltas.

### 8.2 Java Static Analysis Evaluation & Active PMD Gating (`ADR-001`, `REQ-PRO-123.4`)
Per `docs/architecture/adr_001_java_core_services_migration.md` (`ADR-001` / `REQ-ARC-005`), **104** `.java` files currently remain (120 when evaluated) in `app/src/main/java` under **Gradle `9.6.0`**, **AGP `9.4.0`**, and **JDK `21`** (Java `17` `compileOptions`). Evaluation of dedicated Java analyzers:

| Tool | Build Stack Compatibility (AGP 9.4 / JDK 21) | Adoption Friction & Baseline Support | Determination |
| :--- | :--- | :--- | :--- |
| **PMD** | Source-only AST scan; independent of AGP variant bytecode wiring and JDK internals | Low friction; `id 'pmd'` (`toolVersion = "7.8.0"`) wired via `:app:pmdMain` with `config/pmd/ruleset.xml` & ratchetable `app/pmd-baseline.xml` (`62` entries) | **Active (`ATT-9503`)** on `app/src/main/java/**/*.java` |
| **SpotBugs** | Requires AGP `9.4.0` variant bytecode paths across mixed Java/Kotlin compilation | Medium-High friction; large XML exclude filter maintenance across legacy sensor/DB classes | **Deferred** (revisit only if bytecode-only dataflow checks are required) |
| **Error Prone** | Hooks `javac` internals; requires brittle JDK 21 `--add-exports` flags | High friction; compile-time failures across legacy Java patterns block builds without mass annotation | **Rejected** for legacy codebase |

### 8.3 Detekt, Android Lint & PMD Baseline Burn-Down Plan
* **Detekt (`app/detekt-baseline.xml`, starting baseline: `9,516` `<ID>` entries -> `9,153` in `ATT-9503`)**: Target reduction of **250 entries/sprint** via `ADR-001` Tier 1–2 migrations (`ATT-7903`, `ATT-7905`, `ATT-7906`), stale entry pruning, and boy-scout cleanup on touched Kotlin files (`ATT-9503`: `-356` entries from `9,509` to `9,153`).
* **Android Lint (`app/lint-baseline.xml`, starting baseline: `238` `<issue>` entries -> `216`)**: Target reduction of **20 entries/sprint** alongside `app/build.gradle` `Range` suppression burn-down (retaining `MissingTranslation` via `TranslationParityTest` and `DuplicatePlatformClasses`).
* **PMD (`app/pmd-baseline.xml`, initial baseline: `62` `<ID>` entries)**: Target reduction of **20 entries/sprint** focusing on `CloseResource`, `CompareObjectsWithEquals`, `EmptyCatchBlock`, `PreserveStackTrace`, and dead Java fields/locals.

### 8.4 Legacy `[Verified]` TST Ratchet Burn-Down Plan (`ATT-10106` / `Q49-05` / `REQ-PRO-148.3`)
* **Baseline & Progress (`tools/verified_tst_ratchet_baseline.json`)**: `ATT-9515` (`2026-11-30`) replaced inflated file/class-level string claims with strict `@Tst` / `@tst` method-level evidence correlation (`21.3%` initially linked), grandfathering **`1,093`** legacy comment-only `[Verified]` TSTs and **`22`** `doc_lint_only_excluded` SW TSTs (`STP`: 11, `UI`: 4, `ARC`: 3, `STR`: 3, `BLD`: 1). By `2026-12-06` (`04deb8fe`), organic ticket work burned down **`23`** legacy entries (`1,093 -> 1,070` remaining across `37` domain prefixes; top domains: `UI`: `408`, `PRO`: `99`, `TRK`: `72`, `SET`: `65`, `CON`: `48`, `FIL`: `48`, `MAP`: `46`, `DAT`: `41`, `MIG`: `30`, `STB`: `29`, `PER`: `27`, `REV`: `22`, `EXP`: `21`, `NAV`: `11`, `SEN`: `10`). Furthermore, `REQ-PRO-148.1`–`.2` enables `generate_test_evidence.py` to ingest Python `@tst` testcases into weekly baselines, unblocking `31` Python-linked `TST-PRO-*` entries from `method_linked_pending_weekly_rerun`.
* **Tracked Burn-Down Reference Slices — Boy-Scout Non-Regressing Ratchet Policy (`2026-KW50` PO Decision `ATT-10246` / `ATT-10514` Option C)** *(tracked in `tools/verified_tst_ratchet_baseline.json` `metadata.burn_down_milestones`, surfaced by `verify_requirement_governance.py --ratchet-burndown` and `tools/method_scorecard.py`; candidate slices below are NOT auto-created as Jira tickets per `Rule 5.1`)*: Per PO decision on `2026-12-14`, fixed calendar deadlines for bulk retro-annotating grandfathered legacy pre-`ATT-9515` tests are retired in favor of a **strictly monotonic Boy-Scout non-regressing ratchet** (`actual <= baseline`, never regresses; all new/modified tests strictly enforce `@Tst`/`@tst`, while legacy count shrinks organically whenever files are touched — `1,093 -> 1,043` as of `2026-KW50`). Domain slices `B1`–`B4` remain as reference groupings for post-`V5.0.0` cleanup without blocking `V5.0.0` GA (`2026-12-28`):

| Reference Slice | Cadence Mode | Domain-Sliced Candidate Remediation Slices | Legacy Count | Reference Remaining Ceiling |
| :--- | :--- | :--- | :---: | :---: |
| **`B1`** | Organic Boy-Scout *(no calendar deadline)* | Weekly Python baseline rerun (`31` pending `TST-PRO-*`) + Slice 1a (`PRO`: `99` in `tools/test_*.py`) + Slice 1b (`TOOL`/`ARC`/`BLD`/`TST`: `20`) | `119` | `<= 951` |
| **`B2`** | Organic Boy-Scout *(no calendar deadline)* | Slice 2a (`TRK`/`STB`: `101`) + Slice 2b (`FIL`/`SEN`/`FUSION`/`RAD`/`SIM`: `67`) + Slice 2c (`DAT`/`MIG`/`WKO`/`CLM`: `80`) | `248` | `<= 703` |
| **`B3`** | Organic Boy-Scout *(no calendar deadline)* | Slice 3a (`SET`/`NAV`: `76`) + Slice 3b (`MAP`/`CON`/`EXP`/`PER`/`REV`: `164`) + Slice 3c (remaining non-UI prefixes: `55`) | `295` | `<= 408` |
| **`B4`** | Organic Boy-Scout *(no calendar deadline)* | Slice 4a–4d (`UI`: `408` across Compose/View test batches, ~`100`/sprint) + Slice 4e (`doc_lint_only_excluded`: `22` reconciled to behavioral tests or `[Implemented]`) | `430` | `0` |

---

## 9. Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.1.0` | 2026-11-15 | AI Agent (`ATT-8212`, `ATT-8213`) | `ATT-8212`, `ATT-8213` | Established dual-vendor weekly QA review strategy (`SUP.1`, `GP 2.1.6`). |
| `1.2.0` | 2026-11-17 | AI Agent (`ATT-8164`) | `ATT-8164` | Standardized `DOC-MGT-QA` header, reset self-declared `Approved` to `Reviewed` (`Pending PO Sign-Off`), and added Change History. |
| `1.2.1` | 2026-11-17 | AI Agent (`ATT-8169`) | `ATT-8169` | Added Section 8 documenting CI safety guards, Detekt/Lint baseline ratchet & burn-down plan, and PMD vs SpotBugs vs Error Prone Java evaluation referencing `ADR-001`. |
| `1.2.2` | 2026-11-20 | Lane A Flash (`ATT-8222`, `--as agent1`) | `ATT-8222` | Added Pillar 3 (`Serial Multi-OS & 9-Language Emulator UI Verification Sweeps`) to §6 & §7 and `ensure-weekly-reviews` scheduling + pre-release gate integration (`REQ-PRO-135`). |
| `1.2.3` | 2026-11-21 | Independent ASPICE Auditor (Gemini) | `ATT-9494` | Reconciled §2 Layer 2–3 with `Rule 3.3`/`Rule 7.2` (pre-squash `feature/<KEY>` Stage 6 Cold Final Review with live `emulator-5554` verification & `Flash`/`Neon` routing; 3-`Schicht` cadence) and updated Jira URLs (`Finding m1`). |
| `1.2.4` | 2026-11-22 | Lane 2 Author (`ATT-9567`, `--as agent1`) | `ATT-9567` | Added Pillar 4 (`Weekly Full Test Suite, Static Analysis & Kover Snapshot`, `REQ-PRO-136`) to §6 & §7, unified all 4 weekly pillars on a 6-day overdue trigger with overdue-first Jira deduplication, and synced `release-manager` gate docs. |
| `1.2.5` | 2026-11-26 | Lane 2 Author (`ATT-9743`, `--as agent1`) | `ATT-9743` | Hardened Pillar 3 (`REQ-PRO-135`) Weekly 9-Language Emulator Sweep Protocol to explicitly scroll scrollable screens (`MorningHrvCheckScreen`, `Settings`, `EditEquipmentDialog`, etc.) when inspecting `de`/`pl`/`es`/`fr`/`pt` for below-the-fold chip/button rows and mid-word orphan breaks. |
| `1.2.6` | 2026-11-27 | Lane 2 Author (`ATT-9503`, `--as agent1`) | `ATT-9503` | Activated Gradle PMD (`:app:pmdMain`, `config/pmd/ruleset.xml`, `app/pmd-baseline.xml` at `62` entries) in §8.1–§8.3 and recorded Detekt baseline burn-down (`9,509` -> `9,153` `<ID>` entries). |
| `1.3.0` | 2026-11-30 | Lane 3 Author (`ATT-9517`, `--as agent1`) | `ATT-9517` | Migrated `DOC-MGT-QA` to authentic ASPICE PAM 4.0 `SUP.1.BP1`–`BP7` numbering (`SUP.1.BP1` QA independence, `SUP.1.BP5` QA reporting/records, `SUP.1.BP6` resolution, `SUP.1.BP7` escalation), replaced erroneous `GP 2.1.6` QA-independence citations with `SUP.1.BP1` (noting historical correction), enforced `--as qa qa-audit` with provisional fallback transparency, and documented Pillar 5 Weekly Second-Vendor / Human QA Sample (`weekly_qa_*.md`, `ATT-9546`, `Rule 3.5`). |
| `1.3.1` | 2026-11-30 | Lane 3 Author (`ATT-9922`, `--as agent1`) | `ATT-9922` | Wired full `./gradlew connectedDebugAndroidTest` execution (Golden E2E workout, lifecycle resilience, deep multi-locale Compose UI/dialogs/landscape) into Pillars 3 & 4 weekly and pre-release cadence via `agent_emulator.py exec --ensure` while keeping daily `Schicht` loops fast (`REQ-TST-005.4`). |
| `1.3.2` | 2026-12-04 | Lane 2 Author (`ATT-10061`, `--as agent1`) | `ATT-10061` | Registered `docs/engineering/community/` (`weekly_reddit_*.md`) and documented the 7th weekly read-only Reddit community & product-idea scan pillar (`REQ-PRO-145`, Epic `ATT-2273`, non-blocking for production releases) in §6 & §7.2. |
| `1.3.3` | 2026-12-05 | Lane 3 Author (`ATT-10089`, `--as agent1`) | `ATT-10089` | Lowered §7 / §7.2 overdue triggers from 6 days to `>= 3` days for Dual-Vendor Code Reviews and `>= 5` days for the other 6 weekly pillars. |
| `1.3.4` | 2026-12-06 | Lane 1 Author (`ATT-10106`, `--as agent1`) | `ATT-10106` | Added §8.4 Legacy `[Verified]` TST Ratchet Burn-Down Plan (`Q49-05`, `REQ-PRO-148.3`) with domain-sliced remediation slices and Milestones `B1`–`B4` (`1,093 -> 1,070 -> 0`). |
| `1.3.5` | 2026-12-06 | Lane 3 Author (`ATT-10186`, `--as agent1`) | `ATT-10186` | Upgraded §2 Layer 5 and §7.1 Pillar 5 Weekly Second-Vendor / Human QA Sample from 2 tickets (`tier-a`/`tier-b` only) to a stratified $\ge 5\%$ sample ($\max(5, \lceil 0.05 \times N \rceil)$ across `tier-a`, `tier-b`, and `tier-c`) selected by a reproducible seeded algorithm visible to the reviewer (`ATT-9548`, KW49 `R-04`). |
| `1.3.7` | 2026-12-14 | Rainer Blind (PO) (`ATT-10246`, `ATT-10514`) | `ATT-10246`, `ATT-10514` | Updated §8.4 legacy `[Verified]` TST ratchet to PO Option C (strictly monotonic Boy-Scout non-regressing ratchet retiring fixed `B1`–`B4` calendar deadlines while preserving `B1`–`B4` as reference domain slices and zero-regression enforcement for all new/modified tests). |
| `1.3.8` | 2026-12-30 | Lane 3 Author (`ATT-10407`, `--as agent1`) | `ATT-10407` | Updated emulator sweep and `agent_emulator.py` paths from `tools/` to `device_testing/` and added `device_testing/test_*.py` to Pillar 4 full-suite scope (`REQ-PRO-192`). |
