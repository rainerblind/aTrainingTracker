# Configuration Management Plan: aTrainingTracker

**Document ID**: `DOC-MGT-CM`  
**Document Identifier**: `CM-PLAN-ATT`  
**Standard**: ASPICE 4.0 `SUP.8` (Configuration Management)  
**Target Release**: `V5.0.0` | **Version**: 1.2.8  
**Status**: Approved | **Approver**: Rainer Blind (PO) | **Date**: 2026-12-30  
**Last-Approved-Baseline**: 2026-KW52 @ 5c891d1c  
**Working-Tip-State**: Reviewed (delta since 5c891d1c)  
**Governing Ticket**: [ATT-6152](https://rainerblind.atlassian.net/browse/ATT-6152), [ATT-6733](https://rainerblind.atlassian.net/browse/ATT-6733), [ATT-8163](https://rainerblind.atlassian.net/browse/ATT-8163), [ATT-8164](https://rainerblind.atlassian.net/browse/ATT-8164), [ATT-9516](https://rainerblind.atlassian.net/browse/ATT-9516), [ATT-9982](https://rainerblind.atlassian.net/browse/ATT-9982), [ATT-10061](https://rainerblind.atlassian.net/browse/ATT-10061), [ATT-10162](https://rainerblind.atlassian.net/browse/ATT-10162), [ATT-10381](https://rainerblind.atlassian.net/browse/ATT-10381), [ATT-10665](https://rainerblind.atlassian.net/browse/ATT-10665) | **Requirement**: `REQ-STP-009`, `REQ-PRO-057`, `REQ-PRO-119`, `REQ-PRO-120`, `REQ-PRO-142`, `REQ-PRO-144`, `REQ-PRO-145`, `REQ-PRO-163`, `REQ-PRO-190`  

---

## 1. Purpose & Scope (SUP.8.BP1 - Configuration Management Strategy)

This Configuration Management (CM) Plan defines the authoritative strategy, responsibilities, tooling, and governance for identifying, versioning, controlling, baselining, and archiving all project artifacts across **aTrainingTracker**.

### Objectives
* Guarantee complete, auditable traceability across requirements, code, tests, and releases.
* Enforce deterministic, reproducible builds from version control at any historical milestone.
* Ensure strict separation of source code, configuration, ephemeral build outputs, and cryptographic credentials.

---

## 2. Configuration Items (CIs) (SUP.8.BP2 - Identify Configuration Items)

All work products subject to formal configuration control are classified as Configuration Items (CIs):

| CI Category | Target Artifacts | Storage / Tracking Mechanism |
| :--- | :--- | :--- |
| **Source Code** | `app/src/main/` (`.kt`, `.java`, `.xml`) | Git (`master`, `develop`, feature branches) |
| **Test Suites** | `app/src/test/`, `app/src/androidTest/` | Git (JUnit 4, MockK, Robolectric) |
| **Build Configuration** | `build.gradle`, `app/build.gradle`, `settings.gradle`, `gradle/` | Git |
| **System Architecture** | `docs/architecture.md`, `docs/architecture/*.md`, `docs/coding_standards.md`, `docs/design_guidelines.md` | Git (SWE.2 System Architecture models) |
| **Management & CM Plans** | `docs/management/*.md` (`cm_plan.md`, `qa_plan.md`, `risk_register.md`) | Git (ASPICE SUP.8 CM Plan & Policies) |
| **Project Release Plan** | `docs/management/release_plan.md` | Git (V5.0.0 milestone scope, 12h cadence, Pixel 10 verification per REQ-PRO-097) |
| **Living Requirements & Tests** | `docs/requirements/`, `docs/tests/`, `docs/requirements.md`, `docs/tests.md` | Git (9 domain shards, synchronized master indexes) |
| **Engineering Deliverables** | `docs/engineering/analysis/`, `plans/`, `test_specs/`, `walkthroughs/`, `retros/`, `gates/`, `qa_audits/`, `reviews/` (`po_sessions.jsonl`, `po_digest_*.md`, `po_deviation_*.md`), `code_reviews/`, `community/` (`weekly_reddit_*.md`), `aspice_audits/`, `emulator_sweeps/`, `test_evidence/` | Git (Canonical directories per Rule 8.4, `REQ-PRO-059`, `REQ-PRO-061`, `REQ-PRO-062`, `REQ-PRO-100`, `REQ-PRO-135`, `REQ-PRO-142`, `REQ-PRO-145`) |
| **Release & Baseline Dossiers** | `docs/releases/` (`manifest.md`, `management_release_approval.md`/`.json`, `sys_verification_record.md`, `verification_summary.md`, `release_dossier.md`) | Git (SUP.8 baseline manifests, SPL.2 release approvals & SYS.5/SWE.6 evidence per `REQ-PRO-072`, `REQ-PRO-119`, `REQ-PRO-163`) |
| **Code Review Coverage Matrix** | `docs/engineering/code_reviews/coverage_matrix.md`, review reports | Git (Weekly Dual-Vendor review evidence per REQ-PRO-095) |
| **ASPICE Audit Records** | `docs/engineering/aspice_audits/` (`YYYY-MM-DD_dual_vendor_aspice_audit.md`) | Git (Weekly Dual-Vendor ASPICE audits per REQ-PRO-096) |
| **Store & Visual Assets** | `docs/store_presence/`, `docs/guide/` | Git (Markdown, verified PNGs/SVGs) |
| **Code Quality & Linting** | `config/detekt/` | Git (Static analysis & Detekt configuration) |
| **Tooling & Automation** | `tools/` | Git (Python verification, build & merge locks) |
| **Governance Rules & Skills** | `.agents/` | Git (ASPICE workflow rules & AI subagent skills) |
| **Submodule Dependencies** | `ANT-Android-SDKs` | Git Submodule (pinned commit gitlink) |
| **Process Metrics** | `docs/engineering/metrics/process_metrics.jsonl` | Git (Quantitative PA 4.1/4.2 data) |
| **CI/CD Automation** | `.github/workflows/*.yml` | Git |

### Ephemeral & Excluded Artifacts
* Ephemeral agent task outputs (`.active_task.json`, `.artifacts/`, `*.artifact.md`), compilation caches (`.gradle/`, `build/`, `app/build/`), and secret keystore properties (`release.properties` with passwords) are strictly excluded from version control via `.gitignore`.

---

## 3. Branching, Tagging & Worktree Strategy (SUP.8.BP3 - Branching & Merging)

### GitFlow Branch Hierarchy & Merge Policy
1. **`master`**: **Human-accepted production release baseline** (`origin/master`). Integrated via `--no-ff` merge commits from `git flow release finish` or hotfix branches. Every release commit on `master` is tagged with immutable annotated tags (`V*`) and MAY ONLY contain product tickets in terminal Jira status **`Erledigt`** (`REQ-PRO-142.1`).
2. **`develop`**: **Unreleased integration baseline** (non-release). Contains all merged `sprint/<SPRINT_NAME>` increments (`--no-ff`) holding Stage-6-verified `Final Review (Human)` commits for continuous integration and PO physical-device verification (`Pixel 10`). Presence on `develop` does NOT imply human acceptance or release readiness.
3. **`sprint/<SPRINT_NAME>`** (e.g. `sprint/2026-46.1`): Active sprint baseline branched from `develop` at Sprint-Start (Ceremony 1). All sprint tickets merge into this branch.
4. **`feature/<KEY>` / `bugfix/<KEY>`**: Isolated ticket branches. Retained intact through Stage 5 verification and Stage 6 Cold Review (`git diff sprint/<SPRINT_NAME>...feature/<KEY>`), then merged into `sprint/<SPRINT_NAME>` as **strictly one squashed atomic commit** (`--merge-ticket` / `git merge --squash feature/<KEY>`) ONLY upon Stage 6 `PASS` approval (`REQ-PRO-125`).
5. **`release/<VERSION>`**: **Human-accepted release stabilization branch** for version bumping, signed APK/AAB generation, and Store deployment. May branch directly from an explicit PO-accepted candidate `<TARGET_REF>` (e.g. closed `sprint/<SCHICHT>` or signed weekly PO tag) without halting `Schichten` on `develop`, and is **hard-blocked** unless `python3 tools/jira_util.py check-release-acceptance --from-ref <BASE_TAG> --to-ref <TARGET_REF>` (or `tools/baseline_manager.py prepare-release-approval` / `record-release-approval`, emitting `docs/releases/<dossier_tag>/management_release_approval.{md,json}`) exits `0` confirming every product ticket in range (excluding ceremony `Review & Retro` tickets) is in status **`Erledigt`** (`REQ-PRO-142.1`, `REQ-PRO-163`).

### Parallel Worktree Isolation & POSIX Concurrency (`REQ-PRO-041`)
* Subagents operate in dedicated worktrees (`Workspace: "share"`).
* Heavy resource operations (compilation, unit tests, branch squashing) are serialized via POSIX `flock` (`/tmp/att_build_merge.lock` via `tools/parallel_sprint_lock.py`).

### Milestone & Release Tagging Nomenclature (Immutable Annotated Baselines)
* **Immutability & Collision Guard (`REQ-PRO-119.1`)**: All sprint and release baseline tags MUST be created as annotated Git tag objects (`git tag -a` via `tools/baseline_manager.py tag`). Force-overwriting existing tags (`git tag -f`) is strictly prohibited; tooling refuses with non-zero exit if `refs/tags/<baseline>` already exists or collides with `refs/heads/<baseline>` / `refs/remotes/origin/<baseline>`.
* **Sprint Milestone Tags**: At sprint close (Ceremony 2 Step 6), an immutable annotated milestone tag `sprint/<SPRINT_NAME>` (e.g. `sprint/2026-46.1`) is cut on the `--no-ff` merge commit in `develop`, accompanied by `docs/releases/sprint_<SPRINT_NAME>/manifest.md`.
* **Weekly Open Testing (Beta) Tags (`REQ-PRO-144`, `REQ-PRO-119.1`, `ATT-10162`)**: Weekly PO-approved `develop` $\rightarrow$ Play Store Open Testing (`beta`) Option A drops build and signature-verify the signed `.aab` locally via `python3 tools/baseline_manager.py stage-beta-bundle`, commit the monotonic `versionCode` bump + create an immutable annotated tag `beta/<YYYY-MM-DD>_<SCHICHT_SLUG>` via `python3 tools/baseline_manager.py tag` on local `develop`, stage artifacts under `~/.cache/att_beta_bundles/`, and hand off to `Bereit für PO Abnahme` (`453`) for PO Play Console upload (extensible to local Play Developer API Option B). These dogfooding drops remain clearly distinct from formal `master` production releases.
* **Production Release Tags**: Every production release commit on `master` follows the immutable annotated convention (never fabricated prior to SYS.5 sign-off):
  - Dual format: `V<versionName>__<versionCode>` (e.g. `V5.0.0__273`) alongside `V<versionName>` (e.g. `V5.0.0`), accompanied by `docs/releases/V<versionName>/manifest.md`.

### Branch & Tag Hygiene Policy (`REQ-PRO-119.5`)
* Local merged `feature/<KEY>` / `sprint/<SPRINT_NAME>` branches are deleted immediately after squash-merge or `--no-ff` sprint closure (`git branch -d`).
* Periodic repository hygiene runs `python3 tools/baseline_manager.py cleanup-audit` (dry-run by default), listing merged local branches, stale remote branches, and legacy lightweight tags without mutating refs.
* Destructive cleanup of merged local branches requires `--execute --confirm-po` (history-preserving `git branch -d` only); remote branch deletions and historical tag conversions require explicit Product Owner confirmation and MUST preserve commit history.

### Formal Release Deliverables Package (SUP.8.BP4 - Release Contents)
Every formal production release baseline on `master` comprises the following auditable deliverables:
1. **Signed Production APK**: Cryptographically signed release APK (`app-release.apk`) built against the production keystore.
2. **Google Play Android App Bundle (AAB)**: Production AAB (`app-release.aab`) verified for Google Play Store publishing.
3. **9-Language Localized Release Notes**: Multi-locale changelogs maintained under `docs/store_presence/` across all 9 supported languages (EN, DE, ES, FR, IT, JA, NL, PL, PT).
4. **Jira FixVersion Traceability**: Baseline release traceability in Jira (`FixVersion`) linking all implemented and verified user stories, bugs, and improvements.

---

## 4. Baseline Management & Audit Integrity (SUP.8.BP4, BP5 - Baselines & Integrity)

### Agile ASPICE Lifecycle Gates (AAA)
Changes must traverse 5 sequential verification gates plus independent Stage 6 Cold Review before sprint-branch baseline integration:
1. **Gate 1 (Analysis)**: Forensic investigation, scope grounding (`ATT-1250`), invariant definition.
2. **Gate 2 (Test Spec)**: Formal `REQ-XXX` and `TST-XXX` specification, 9-locale localization parity.
3. **Gate 3 (Plan)**: Architecture decomposition, atomic sequence, rollback plan. Code Lock enforced (`check-gate`).
4. **Gate 4 (Implementation)**: Verification of git diff against plan, KDoc compliance, zero `app/src/main/` test-grep violations.
5. **Gate 5 (Verification)**: Clean test execution, walkthrough documentation, living docs update to `[Verified]` while retaining `feature/<KEY>` intact for Stage 6.
6. **Stage 6 (Cold Final Review)**: Read-only audit of `git diff sprint/<SPRINT_NAME>...feature/<KEY>`; single atomic `--merge-ticket` squash onto `sprint/<SPRINT_NAME>` strictly post-`PASS` (`REQ-PRO-125`).

### Mathematical Parity & Verification Tooling
* `tools/verify_requirement_governance.py` enforces 100% mathematical parity between master index tables and individual domain shards in `docs/requirements/` and `docs/tests/`.
* **Automatic `[Verified]` $\rightarrow$ `[Implemented]` Revert on Rejection/Follow-Up Defect (`REQ-PRO-142.2`)**: When a `severity-major`/`severity-critical` `Bug` is filed with `--follow-up-of=<ORIG_KEY>` within `14` days of acceptance, or when the PO rejects a ticket back from `Final Review (Human)` / `Erledigt`, `revert_verified_specs_for_ticket()` automatically reverts linked `REQ-*`/`TST-*` entries from `[Verified]` back to `[Implemented] (Reverted: <BUG_KEY|PO Rejection>)` and syncs master indexes.
* **Async-First PO Governance, `PO_AWAY` Mode & Open Deviation Surfacing (`REQ-PRO-142.3`, `REQ-PRO-190`, `ATT-9545`, `ATT-10665`)**: Per-Schicht Layer-4 human sprint review is formally superseded by **async-first PO oversight** (continuous Jira `453` `Erledigt` acceptances with PO comments recognized as active `SUP.10` oversight `ASYNC_ACTIVE`) plus on-demand / milestone PO decision sessions recorded in `Wochen Review & Retro` and `docs/engineering/reviews/po_sessions.jsonl` (`tools/po_weekly_session.py`). Planned PO absences are declared append-only via `python3 tools/baseline_manager.py po-away set|status|clear` (`PLANNED_ABSENCE`, zero synthetic approval, suppressing `NOT_PERFORMED` alerts & Monday PO-session routing while preserving `453`/`454` delivery). Any uncovered `NOT_PERFORMED` / `SKIPPED` or unrecorded week lacking async PO acceptance and `PLANNED_ABSENCE` is surfaced as an explicit `OPEN DEVIATION` across `--check-reviews`, `po_weekly_session.py check-deviations`, `baseline_manager.py manifest`, `method_scorecard.py`, and `sprint_metrics.py`.
* Tier 1 targeted tests run per ticket; Tier 2 full suite (`testDebugUnitTest`) runs at the Sprint Integration Gate before Ceremony 2.

---

## 5. Submodule Change Control & Pinning (SUP.8.BP6 - Submodule Control)

* **Immutable Commit Pinning**: Submodule `ANT-Android-SDKs` is tracked as an exact gitlink SHA-1.
* **Prohibition of Floating Branches**: `.gitmodules` MUST NOT contain `branch = ...` directives. Submodule updates are executed explicitly via `git checkout <SHA>` and committed as attributed configuration changes.
* **Submodule Upgrade Procedure**:
  1. File dedicated Jira ticket under parent epic.
  2. Perform API compatibility audit in `ANT-Android-SDKs`.
  3. Update gitlink pointer in main repository and verify clean compilation via `./gradlew compileDebugSources`.

---

## 6. Storage, Archiving & Disaster Recovery (SUP.8.BP7 - Configuration Status & Recovery)

### Repository Hosting & Redundancy
* Primary repository is hosted on GitHub (`origin`), with local mirrors maintained in developer environments.
* In-sprint work products are checkpointed via detached worktrees and atomic feature branches.

### Credential & Key Security (`REQ-STP-008`)
* Plaintext signing passwords are decoupled from version control. Sourced via CI environment variables, local OS keyring (`secret-tool`), or external `~/.config/atrainingtracker/release.properties` (`0600`).

### Athlete Data Disaster Recovery
* Standalone Full-App Backup & Restore (`.attbackup`) ensures athlete data sovereignty and disaster recovery independent of cloud infrastructure.

### Configuration Status Accounting & Reporting (SUP.8.BP7)
* **Baseline Content Manifest (`docs/releases/<baseline>/manifest.md`)**: Generated deterministically at every sprint closure (Ceremony 2) and production release finish via `python3 tools/baseline_manager.py manifest <baseline>`. Records the baseline tag, resolved commit SHA, living-doc REQ/TST totals (`docs/requirements.md`, `docs/tests.md`), linked `docs/engineering/test_evidence/` verdict, active High/Medium risks (`docs/management/risk_register.md`) and open release deviations, and `tools/verify_requirement_governance.py` status.
* **Sprint Status Records**: Coupled with `docs/engineering/gates/<sprint>.md`, `qa_audits/<sprint>.md`, `reviews/<sprint>.md`, `test_evidence/<sprint>.md`, and `docs/engineering/metrics/process_metrics.jsonl` for end-to-end SUP.8 configuration status accounting.
* **Work-Product Control Header, Human-Only Approval & Milestone-Scoped Batch Stamping (`SUP.8.BP2`, `GP 2.2`, `REQ-PRO-120`, `REQ-PRO-190.3`)**: Every governed work product carries `Document ID` (`DOC-*`), semver `Version`, `Status` (`Draft` / `Reviewed` / `Approved`), `Approver`, `Last-Approved-Baseline` (`<V-milestone|YYYY-KWww> @ <SHA>`), `Working-Tip-State` (`Clean` or `Reviewed (delta since <SHA>)`), and `Change History` (`docs/coding_standards.md` §5.13). Agents default to `Reviewed`/`Draft` (or update `Working-Tip-State: Reviewed (delta since <SHA>)` on baseline-anchored docs); only the human Product Owner (via `Human-Approved:` / `Interactive-PO:` commit sign-off and `--confirm-human-po`) may grant or batch-stamp `Approved` / `Last-Approved-Baseline` (`po_weekly_session.py` or `baseline_manager.py stamp-baseline --milestone <V-TAG> --all --confirm-human-po`), scoped to release milestones (e.g. `V5.0.0-rc1`, GA) or explicit on-demand PO sessions rather than forced weekly ceremonies, strictly enforced by `tools/verify_requirement_governance.py`.

---

## 7. Change History (Revision History)

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.0` | 2026-11-11 | AI Agent / PO | `ATT-6152`, `ATT-6733` | Initial ASPICE `SUP.8` CM Plan, CI inventory, `master` grounding, and submodule pinning. |
| `1.1.0` | 2026-11-17 | AI Agent (`ATT-8163`) | `ATT-8163` | Aligned `--no-ff` sprint/release merge policy, added `gates/`/`qa_audits/`/`reviews/`/`docs/releases/` CIs, enforced immutable annotated tags (`baseline_manager.py`, zero `git tag -f`), added `SUP.8.BP7` Configuration Status Accounting (`manifest.md`), and defined dry-run/PO-gated branch & tag hygiene policy. |
| `1.2.0` | 2026-11-17 | AI Agent (`ATT-8164`) | `ATT-8164` | Standardized `DOC-MGT-CM` work-product header, reset self-declared `Approved` to `Reviewed` (`Pending PO Sign-Off`), and codified human-only approval governance (`REQ-PRO-120`). |
| `1.2.1` | 2026-11-18 | AI Agent (`ATT-8207`) | `ATT-8207` | Deferred atomic `--merge-ticket` squash onto `sprint/<SPRINT_NAME>` until post-Stage-6 `PASS` (`REQ-PRO-125`), keeping `feature/<KEY>` intact across Stage 6 bounces. |
| `1.2.2` | 2026-11-20 | Lane A Flash (`ATT-8222`, `--as agent1`) | `ATT-8222` | Registered `docs/engineering/emulator_sweeps/` as a governed CM configuration item for weekly and pre-release Multi-OS & 9-Language emulator UI verification sweeps (`REQ-PRO-135`). |
| `1.2.3` | 2026-11-30 | Lane 1 Author (`ATT-9516`, `--as agent1`) | `ATT-9516` | Defined `develop` as an unreleased integration baseline vs. `Erledigt`-only `release/*`/`V*` release baselines (`check-release-acceptance`), documented automatic `[Verified]`$\rightarrow$`[Implemented]` REQ/TST revert on PO rejection / major-critical follow-up defects, and formalized weekly PO decision session cadence + `NOT PERFORMED` open deviation surfacing (`REQ-PRO-142`; `Status: Reviewed` pending PO sign-off). |
| `1.2.4` | 2026-12-01 | Lane 3 Author (`ATT-9982`, `--as agent1`) | `ATT-9982` | Registered immutable annotated `beta/<YYYY-MM-DD>_<SCHICHT_SLUG>` tags (`tools/baseline_manager.py tag`, `REQ-PRO-119.1` alignment) for weekly PO-approved `develop` $\rightarrow$ Play Store Open Testing (`tracks: beta`) drops (`REQ-PRO-144`), strictly distinct from `Erledigt`-only `master` production tags. |
| `1.2.5` | 2026-12-04 | Lane 2 Author (`ATT-10061`, `--as agent1`) | `ATT-10061` | Registered `docs/engineering/community/` (`weekly_reddit_*.md`) as a canonical `Rule 8.4` configuration item for weekly read-only Reddit community & product-idea scans (`REQ-PRO-145`). |
| `1.2.6` | 2026-12-07 | Lane 3 Author (`ATT-10162`, `--as agent1`) | `ATT-10162` | Aligned `beta/<YYYY-MM-DD>_<SCHICHT_SLUG>` CM documentation with Option A local signed AAB staging (`~/.cache/att_beta_bundles/`) and PO upload handoff (`REQ-PRO-144`). |
| `1.2.7` | 2026-12-11 | Lane 1 Author (`ATT-10381`, `--as agent1`) | `ATT-10381` | Added `management_release_approval.md`/`.json` to Release & Baseline Dossiers CIs and documented candidate-SHA `release/*` branching with `SPL.2` approval (`REQ-PRO-163`). |
| `1.2.8` | 2026-12-30 | Lane 3 Author (`ATT-10665`, `--as agent1`) | `ATT-10665` | Codified async-first `SUP.10` PO oversight (`ASYNC_ACTIVE`), append-only `PO_AWAY` (`PLANNED_ABSENCE`) windows via `baseline_manager.py po-away`, and milestone-scoped (`V*` & `YYYY-KWww`) human-gated `Last-Approved-Baseline` batch stamping (`REQ-PRO-190`). |
