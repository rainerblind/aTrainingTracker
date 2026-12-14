# Living Requirements: Store Presence

**Document ID**: `DOC-REQ-STP`  
**Version**: 1.0.1  
**Status**: Approved  
**Approver**: Rainer Blind (PO)  
**Last-Approved-Baseline**: 2026-KW50 @ 8589c9ef  
**Working-Tip-State**: Clean  

**Domain**: `store_presence`  
**Prefixes**: `STP`  
**Scope**: Store presence, Google Play listings, screenshots, store metadata contract testing, and release governance.  
**Total Requirements**: 11

---

### REQ-STP-001: 9-Language Google Play Store Presence Parity and Character Bound Invariants [Verified]
- **Tests**: `TST-STP-001`, `TST-STP-003`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `docs/store_presence/*.md`, `PlayStoreListingContractTest.kt`
- **Rationale**: Google Play Console enforces strict character limits on app store listings. Exceeding limits blocks updates and causes store listing rejections (ATT-490). All 9 supported locales must maintain 100% structural parity and stay strictly within character bounds.
- **Description**:
  1. The system SHALL maintain localized store listing files in `docs/store_presence/*.md` for all 9 supported languages: German (`de.md`), English (`en.md`), Spanish (`es.md`), French (`fr.md`), Italian (`it.md`), Japanese (`ja.md`), Dutch (`nl.md`), Polish (`pl.md`), and Portuguese (`pt.md`).
  2. Each store presence markdown file MUST strictly obey the Google Play Console character length limits:
     - **App Title**: $\le 30$ UTF-16 code units (characters).
     - **Short Description**: $\le 80$ UTF-16 code units (characters).
     - **Full Description**: $\le 4000$ UTF-16 code units (characters).
  3. Character count annotations in the markdown headers (e.g. `(29/30)`, `(65/80)`) SHALL reflect exact actual UTF-16 character counts.

### REQ-STP-002: Modernized V5.0 Feature Messaging, Privacy Sovereignty & Sports Science Accuracy [Verified]
- **Tests**: `TST-STP-002`, `TST-STP-003`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit / Review
- **Implementation**: `docs/store_presence/*.md`
- **Rationale**: The store presence was last updated in July 2026 and omitted major V5.0 innovations. Product descriptions must accurately highlight the state-of-the-art capabilities of *aTrainingTracker* to prospective athletes.
- **Description**:
  1. Store listing descriptions across all 9 languages SHALL highlight native `.FIT` file export/import (`ATT-1117`) alongside `.TCX`, `.GPX`, and `.CSV`.
  2. Descriptions SHALL feature the automatic cloud backup triad: Strava, Dropbox, and Google Drive.
  3. Descriptions SHALL highlight advanced sports science & physiology telemetry: Coggan Normalized Power ($\text{NP}$), Intensity Factor ($\text{IF}$), Training Stress Score ($\text{TSS}$), Variability Index ($\text{VI}$), Skiba Anaerobic Battery ($W'_{\text{bal}}$) with 2-point $\text{CP}/W'$ estimator, Efficiency Factor ($\text{EF}$), Aerobic Decoupling ($\text{Pw:Hr }\%$), and longitudinal Performance Management Chart ($\text{PMC}$: $\text{CTL}$, $\text{ATL}$, $\text{TSB}$, $\text{ACWR}$).
  4. Descriptions SHALL strictly refrain from claiming unimplemented backlog features (*Radar*, *Mader-Heck*, *glycogen depletion*) (Rule 71). 100% of marketed features MUST be backed by implemented, verified code in `app/src/main/`.
  5. Descriptions SHALL feature Periods 2.0 (`ATT-4474`) with multi-year analytics and Yearly Activity Contribution Grids.
  6. Descriptions SHALL feature Barometric altitude calibration with known locations (`ATT-508`) and the integrated Electronic Bike Bell.
  7. Descriptions SHALL emphasize our core values: 100% ad-free, no mandatory account/cloud, local SQLite data sovereignty, and unmonetized core tracking with optional Pay-What-You-Want Supporter tier (`ATT-51`).

### REQ-STP-003: Automated Play Store Listing Regression Contract Test [Verified]
- **Tests**: `TST-STP-003`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `PlayStoreListingContractTest.kt`
- **Rationale**: Manual verification of character counts across 9 languages is error-prone and caused the regression reported in ATT-490. An automated CI contract test is required to guarantee that no future copy edit exceeds Google Play limits.
- **Description**:
  1. The test suite SHALL provide an automated JUnit 4 contract test `PlayStoreListingContractTest.kt` located in `app/src/test/java/com/atrainingtracker/trainingtracker/build/`.
  2. The test SHALL load and parse each of the 9 markdown files in `docs/store_presence/` (`de.md`, `en.md`, `es.md`, `fr.md`, `it.md`, `ja.md`, `nl.md`, `pl.md`, `pt.md`).
  3. The test SHALL assert that App Title is non-empty and has length $\le 30$.
  4. The test SHALL assert that Short Description is non-empty and has length $\le 80$.
  5. The test SHALL assert that Full Description is non-empty and has length $\le 4000$.
  6. The test SHALL assert that all mandatory section headings are present and valid HTML formatting tags (e.g. `<b>`, `•`) are well-formed.
  7. The test SHALL assert that no store presence file in `docs/store_presence/*.md` contains references to unimplemented backlog features: 'Radar', 'Mader', 'Glykogen', or 'Glycogen' (case-insensitive) (Rule 71).

### REQ-STP-004: Modernized Jetpack Compose Material 3 & AMOLED Device Store Screenshots [Verified]
- **Tests**: `TST-STP-004`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `docs/store_presence/screenshots/`, `images/Screenshots/`
- **Rationale**: Existing screenshots depicted legacy pre-Compose views. Modern store presence requires high-resolution screenshots of the Jetpack Compose Material 3 and AMOLED Dark UI.
- **Description**:
  1. The project SHALL maintain high-resolution Play Store screenshots in `docs/store_presence/screenshots/` and update `images/Screenshots/`.
  2. Screenshots SHALL capture key app surfaces: Cockpit, Sensor Matrix, Live Map & Elevation Profile, Lieblingsstrecken, Physiology/PMC, and Periods 2.0. All 6 primary screenshots in `docs/store_presence/screenshots/` (`01_cockpit_tracking.png`, `02_sensor_management.png`, `03_live_map.png`, `04_lieblingsstrecken.png`, `05_physiology_zones.png`, `06_periods_analytics.png`) MUST be unique (distinct SHA-256 hashes, zero duplicate files) and visually verified via `read_file` to display their respective screens without mislabeling (Rule 71).
  3. Screenshots SHALL capture both Light and AMOLED Dark modes from connected Android hardware (Pixel 10, $1080 \times 2424$).
  4. Updating store listings and screenshots in the Google Play Console is designated as a Human Prerequisite (Rule 22).

### REQ-STP-005: Repository README Google Play Store Badge, Feature Accuracy & Screenshot Showcase [Verified]
- **Tests**: `TST-STP-005`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `README.md`, `.reviews/README.md`, `images/google-play-badge.svg`, `docs/guide/img/*.png`, `ReadmePlayStoreBadgeContractTest.kt`
- **Rationale**: The repository root `README.md` is the primary entry point on GitHub for athletes and developers. A prominent, brand-compliant Google Play Store badge with canonical application ID targeting (`id=com.atrainingtracker`), direct navigation to the bilingual Online User Guide (`ATT-2275`), verified modern Compose screenshot showcases, and strict trademark-free sports science terminology (`ATT-5678`) ensure installation conversion and accurate product perception without broken asset dependencies.
- **Description**:
1. *Hero Identity, Play Store Badge & User Guide Navigation (`REQ-STP-005.1`)*:
   • The repository root `README.md` (and its `.reviews/README.md` mirror) SHALL feature a centered hero section embedding the application logo (`images/logo_512.png`), application title, subtitle, and an official clickable Google Play Store badge.
   • The Google Play badge SHALL be hosted locally within the repository as a vector asset at `images/google-play-badge.svg` and SHALL link directly to the canonical store listing `https://play.google.com/store/apps/details?id=com.atrainingtracker`.
   • The hero section SHALL provide direct navigation links to the Online User Guide (`docs/index.md`) including both English (`docs/guide/en/index.md`) and German (`docs/guide/de/index.md`) editions.
2. *Modern Jetpack Compose Material 3 Screenshot Showcase (`REQ-STP-005.2`)*:
   • `README.md` SHALL feature a responsive 4-screenshot showcase row referencing authentic modern Compose UI screenshots from `docs/guide/img/`:
     - Live Cockpit (`docs/guide/img/01_cockpit_standard.png`)
     - Workout Details & Zones (`docs/guide/img/08_workout_detail.png`)
     - Favorite Routes / Lieblingsstrecken (`docs/guide/img/06_cluster_expanded.png`)
     - Athlete Profile / Training Load & Form (`docs/guide/img/07_telemetry_charts.png`)
   • All 4 embedded screenshot links MUST resolve to existing, verified image files under `docs/guide/img/` visually inspected via `read_file` (`Rule 71`).
3. *Trademark-Free Physiology Terminology (`REQ-STP-005.3`)*:
   • `README.md` SHALL strictly maintain 100% trademark-free physiology terminology per `ATT-5678`.
   • Peaksware/TrainingPeaks registered trademarks (`Normalized Power`, `NP`, `Intensity Factor`, `IF`, `Training Stress Score`, `TSS`, `PMC`, `CTL`, `ATL`, `TSB`) MUST NOT appear.
   • Terminology SHALL use: Weighted Power (`WP`), Relative Intensity (`RI`), Training Load (`Load`), Variability Index (`VI`), Skiba Anaerobic Work Capacity balance ($W'_{\text{bal}}$), Efficiency Factor (`EF`), Aerobic Decoupling (`Pw:Hr`), and Training Load & Form (`Fitness 42d`, `Fatigue 7d`, `Form`).
4. *Accurate Hardware Telemetry, File Formats & Cloud Synchronization (`REQ-STP-005.4`)*:
   • Bluetooth LE sensor capabilities SHALL explicitly list Cycling Power Meters (`0x1818`, including Pedal Power Balance).
   • Data import/export formats SHALL cite native `.FIT`, `.TCX`, `.GPX`, `.CSV`, Strava Bulk Archive (`.zip`), and Full-App ZIP Backup & Restore (`.attbackup`), and omit deprecated `.gc` format. External analysis platforms SHALL cite modern tools (*Intervals.icu*, *GoldenCheetah*) rather than legacy *WKO+*.
5. *Navigation, Live Segments, Climbs & Known Locations (`REQ-STP-005.5`)*:
   • Navigation SHALL describe on-device & imported Live Segments with interactive pacing, automatic Climb Detection, and Known Locations (*Lieblingsorte*) with geofenced workout auto-naming.
   • All linked asset and documentation targets referenced in `README.md` MUST resolve to valid existing local repository files or valid canonical external URLs.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines and amends `REQ-STP-005` (*Repository README Google Play Store Badge & User Guide Navigation Integration*). Targets `README.md`, `.reviews/README.md`, `images/google-play-badge.svg`, and `ReadmePlayStoreBadgeContractTest.kt`.
2. *Historical Origin & Commit Trace*: Sprint 2026-44.1 (`ATT-2371`, commit `0bcdf317`) established `REQ-STP-005` to enforce the official Play Store badge and User Guide links. `ATT-5678` purged trademarks across app strings and user guides but left root `README.md` untouched.
3. *Root Reason for Existing Formulation*: The original requirement focused strictly on install conversion (Google Play badge) and documentation discovery (User Guide links) after migrating to V5.0.0.
4. *Preservation of Core Invariants*: The centered hero section, `images/logo_512.png`, local SVG `images/google-play-badge.svg` linking to canonical package ID `com.atrainingtracker`, and links to `docs/index.md`, `docs/guide/en/index.md`, and `docs/guide/de/index.md` remain 100% intact and enforced by `ReadmePlayStoreBadgeContractTest`.

**Acceptance Criteria (Given-When-Then)**:
• *Given* the root `README.md` and `.reviews/README.md`,
• *When* inspecting the markdown text,
• *Then* zero occurrences of Peaksware/TrainingPeaks trademarks (`Normalized Power`, `NP`, `Intensity Factor`, `IF`, `Training Stress Score`, `TSS`, `PMC`, `CTL`, `ATL`, `TSB`) or removed `.gc` format claims are found.
• *Given* the sensor and format sections in `README.md`,
• *When* checking Bluetooth LE and import/export capabilities,
• *Then* BLE Power Meters (`0x1818`), Strava Bulk Archive (`.zip`), Full-App ZIP Backup & Restore (`.attbackup`), Known Locations (*Lieblingsorte*), and Climb Detection are accurately described.
• *Given* the screenshot showcase in `README.md`,
• *When* resolving the embedded image URLs,
• *Then* all 4 screenshots reference `docs/guide/img/` (`01_cockpit_standard.png`, `08_workout_detail.png`, `06_cluster_expanded.png`, `07_telemetry_charts.png`) and resolve to valid files on disk.

**Invariants**: Zero broken links; Google Play badge URL strictly `id=com.atrainingtracker`; 100% contract test pass rate in CI.

### REQ-STP-006: Google Play Store Promo Video Storyboard, Composite Generator & Showcase Pipeline [Verified]
- **Tests**: `TST-STP-006`
- **Priority**: Low
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `docs/store_presence/promo_video_storyboard.md`, `tools/generate_promo_video.py`, `docs/store_presence/video/`, `PromoVideoAssetsContractTest.kt`
- **Rationale**: A static Google Play Store listing cannot convey dynamic telemetry visualizations, live map scrubbing, or Strava segment elevation profiles. A modular promo video production pipeline combining a 5-scene storyboard, procedural bicycle handlebar compositing, and automated 1080p MP4 rendering enables continuous showcase generation and authentic visual marketing while respecting Rule 22 human publishing prerequisites (ATT-2274, Parent Epic ATT-2273):
- **Description**:
  1. The project SHALL provide a comprehensive, timestamped 5-scene promo video storyboard in `docs/store_presence/promo_video_storyboard.md` covering Hook & Cockpit (0:00–0:10), Dual-Protocol Sensors & Gear Matrix (0:10–0:25), Maps, Elevation & Live Segments (0:25–0:40), Route Clustering & Sports Science Analytics (0:40–0:50), and Privacy Sovereignty & Supporter Call to Action (0:50–1:00).
  2. The project SHALL maintain an automated offline composite generator in `tools/generate_promo_video.py` using Python/Pillow with dual video encoding support (ffmpeg with fallback to `gst-launch-1.0` and keyframe image export).
  3. The generator SHALL support an authentic handlebar/outdoor background layer with realistic carbon cockpit styling and out-front mount centered directly behind and beneath the smartphone at $X = 680$, with modular photo drop-in replacement, smartphone bezel framing, touch gesture ripples, visual-first English title overlays, and calibrated B-roll callout crop coordinates.
  4. The generator SHALL output a 1080p ($1920 \times 1080$) showcase MP4 video to `docs/store_presence/video/att_promo_showcase.mp4` and individual scene keyframe PNGs. All 5 rendered scene frames (`scene_01_cockpit.png`..`scene_05_privacy_export.png`) MUST have distinct SHA-256 hashes (zero duplicate files), display genuine verified screenshots from `ATT-4853`, and be visually verified via `read_file` (`Rule 71`).
  5. The generator pipeline, storyboard structure, video assets, and scene frame uniqueness SHALL be verified by an automated JUnit 4 contract test `PromoVideoAssetsContractTest.kt` in the build test suite.
  6. Final upload to YouTube and Google Play Store Console URL registration is designated as a Human Prerequisite (Rule 22).

### REQ-STP-007: Stale Process Artifact Elimination & Repository Hygiene Hardening [Verified]
- **Tests**: `TST-STP-007`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `.gitignore`, `ReleaseCiAndLintConfigContractTest.kt`, `AspiceSweAuditContractTest.kt`
- **Rationale**: Ephemeral task, plan, and walkthrough artifacts generated by legacy AI agents (`.active_task.json`, `implementation_plan.artifact.md`, and `.artifacts/`) were historically committed to git tracking, violating ASPICE SUP.8 (Finding B-08) configuration baseline purity. Controlled work products require removing stale leftovers, ignoring ephemeral patterns in `.gitignore`, and asserting repository cleanliness via automated contract tests.
- **Description**:
  1. The repository root SHALL contain only controlled project assets and configuration files; legacy transient agent task and plan files (`.active_task.json`, `implementation_plan.artifact.md`, and all subdirectories/files under `.artifacts/`) SHALL be permanently untracked and removed from git.
  2. The project `.gitignore` MUST explicitly ignore ephemeral agent artifacts and review directories, including `.active_task.json`, `.artifacts/`, `*.artifact.md`, and `.reviews/`, preventing accidental re-commitment.
  3. Non-canonical directory creation within `docs/engineering/` (such as `docs/engineering/archive`) SHALL remain strictly prohibited to preserve Rule 67 canonical directory integrity.
  4. An automated build contract test SHALL assert the absence of tracked or filesystem leftovers of `.active_task.json`, `implementation_plan.artifact.md`, and `.artifacts/` in the repository root, and SHALL verify the presence of the required ignore rules in `.gitignore`.

### REQ-STP-008: Externalized Secure Keystore Password Provider Chain [Verified]
- **Tests**: `TST-STP-008`
- **Priority**: Critical
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `app/build.gradle`, `.github/workflows/android-release.yml`, `docs/ci-secrets.md`, `.agents/skills/release-manager/SKILL.md`, `ReleaseCiAndLintConfigContractTest.kt`
- **Rationale**: Storing plaintext keystore and alias passwords inside the working tree (`release.properties`) violates ASPICE SUP.8 (Finding B-03) and poses an operational credential disclosure risk. Decoupling secrets into an externalized, prioritized resolution chain protects developer credentials and complies with repository security governance while keeping release automation intact.
- **Description**:
  1. The build system in `app/build.gradle` SHALL NOT read plaintext keystore passwords (`keyStorePassword`, `keyAliasPassword`) from any working-tree properties file (`release.properties`).
  2. Signing passwords SHALL be resolved dynamically via a prioritized secure provider chain:
     - Tier 1: Process environment variables (`KEYSTORE_PASSWORD` / `RELEASE_KEYSTORE_PASSWORD`, `KEY_ALIAS_PASSWORD` / `RELEASE_KEY_PASSWORD`).
     - Tier 2: OS Keyring retrieval via `secret-tool lookup service atrainingtracker account keyStorePassword` / `keyAliasPassword`.
     - Tier 3: External user configuration file `~/.config/atrainingtracker/release.properties` located strictly outside the project working tree with file permissions `0600`.
  3. Working-tree configuration (`release.properties`) SHALL be restricted strictly to non-secret metadata (`keyStore` file path, `keyAlias`).
  4. The CI release workflow (`.github/workflows/android-release.yml`) SHALL supply release signing passwords directly via environment variables to the Gradle execution step, with zero plaintext secret materialization into repository files.
  5. An automated build contract test SHALL enforce that `app/build.gradle` uses the secure provider chain, that `.github/workflows/android-release.yml` passes env vars rather than writing working-tree passwords, and that any existing workspace `release.properties` contains zero password keys.

### REQ-STP-009: Configuration Management Plan & Pinned Submodule Baseline [Verified]
- **Tests**: `TST-STP-009`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `docs/management/cm_plan.md`, `.gitmodules`, `ReleaseCiAndLintConfigContractTest.kt`
- **Rationale**: ASPICE SUP.8 (Finding B-07) requires a formal Configuration Management Plan (SUP.8.BP1–BP7) and deterministic baseline reproduction. Submodule configurations pointing to floating upstream branches introduce non-deterministic build drift. Authoring a version-controlled CM plan and pinning submodule configurations in `.gitmodules` guarantees baseline integrity and auditable configuration control.
- **Description**:
  1. The project SHALL maintain a formal Configuration Management Plan in `docs/management/cm_plan.md` defining:
     - Configuration Items (CIs) and repository scope (SUP.8.BP1).
     - GitFlow branching strategy, release tagging (`V<versionName>__<versionCode>`), and active sprint branch integration (SUP.8.BP2, BP3).
     - Baseline management, living documentation mathematical synchronization, and release package archiving (SUP.8.BP4, BP5).
     - Submodule change control and backup / disaster recovery procedures (SUP.8.BP6, BP7).
  2. The submodule `ANT-Android-SDKs` in `.gitmodules` SHALL NOT track a floating branch (`branch = ...`); it MUST resolve strictly to the committed gitlink revision to enforce immutable baseline reproducibility.
  3. The directory `docs/management/` SHALL reside outside `docs/engineering/` to preserve Rule 67 canonical directory boundaries.
  4. An automated build contract test in `ReleaseCiAndLintConfigContractTest.kt` SHALL verify the presence and core section headers of `docs/management/cm_plan.md` and SHALL assert that `.gitmodules` contains zero floating branch directives.

### REQ-STP-010: Project Risk Register, ASPICE MAN.5 & Per-Sprint Dual-Ceremony Review Governance [Verified]
- **Tests**: `TST-STP-010`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `docs/management/risk_register.md`, `.agents/skills/sprint-planner/SKILL.md`, `ReleaseCiAndLintConfigContractTest.kt`
- **Rationale**: ASPICE 4.0 MAN.5 (Risk Management, BP1–BP6) mandates a formal risk management process covering both technical product and operational process risks. The risk register must establish an objective 5x5 scoring matrix, track concrete mitigations for high-exposure risks, and be continuously monitored across sprint lifecycles. Integrating mandatory review checkpoints at both Ceremony 1 (Sprint-Start) and Ceremony 2 (Sprint-Review/Close) guarantees that emerging risks and mitigation progress are actively steered without open-loop drift.
- **Description**:
  1. The project SHALL maintain an authoritative Project Risk Register in `docs/management/risk_register.md` adhering to ASPICE 4.0 `MAN.5` (BP1–BP6), preserving `MAN.3.BP5` legacy reference for backward compatibility, and defining:
     - 5x5 Probability and Impact assessment scales ($P, I \in [1..5]$) and Risk Exposure tiers ($E = P \times I$: Low 1–6, Medium 8–12, High 15–25).
     - Cataloged product, technical, and process risks: Single Human Bottleneck (`RISK-001`), AI Model Drift & Context Regressions (`RISK-002`), Google Play Policy & FGS Limits (`RISK-003`), Sensor Fragmentation (`RISK-004`), Cloud API Throttling (`RISK-005`), SQLite Migrations (`RISK-006`), Subagent Co-location (`RISK-007`), Human PO Review Bottleneck (`RISK-008`), Gate Rubber-Stamping (`RISK-009`), Governance Rule Churn (`RISK-010`), and AI Provider Rate Limits & Model Shifts (`RISK-011`).
     - Empirical re-scoring of `RISK-002` ($P=4, I=4 \rightarrow E=16$, High Exposure), resolved concrete mitigation links, accurate `ATT-7902` tests-only framing, and closure of the historical `2026-46.6 (Close)` audit gap.
     - Clear ownership, last-reviewed date, mitigation strategy, and mandatory linked Jira remediation tickets for all High-exposure risks ($E \ge 15$).
  2. Ceremony 1 (Sprint-Start) and Ceremony 2 (Sprint-Review/Close) in `.agents/skills/sprint-planner/SKILL.md` SHALL incorporate mandatory risk review checkpoints:
     - Ceremony 1: Coordinator inspects `risk_register.md` and verifies baseline risks for the starting sprint.
     - Ceremony 2: Coordinator SHALL review `risk_register.md` and record either an updated risk evaluation (if new risks or mitigations surfaced) or an explicit 'No Change / Risks Monitored & Stable' row for the closing sprint.
  3. The directory `docs/management/` SHALL reside outside `docs/engineering/` to preserve Rule 67 canonical directory boundaries.
  4. An automated build contract test in `ReleaseCiAndLintConfigContractTest.kt` SHALL verify the presence, mandatory section headers (`MAN.5` and `MAN.3.BP5`), registered risks `RISK-001` through `RISK-011`, High-exposure mitigation tickets (`ATT-6148`, `ATT-6150`), and Ceremony 1 & 2 integration in `.agents/skills/sprint-planner/SKILL.md`.
  5. *Weekly Risk Re-Scoring & Named Human Ownership (`REQ-STP-010.5`, [Verified] ATT-9524)*: In addition to per-sprint Ceremony 1/2 monitoring, `docs/management/risk_register.md` SHALL enforce formal weekly quantitative re-scoring of all active risks (`RISK-001`..`RISK-012`) against live Jira mitigation statuses during `Wochen Review & Retro` (closing or re-linking completed mitigations so every remaining High-exposure risk $E \ge 15$ links to an OPEN Jira ticket) and assign a named accountable human owner (`Rainer Blind (PO)`) across all rows.

### REQ-STP-011: Risk Register Mitigation Citation Integrity & Anti-Regression Contract Guard [Verified]
- **Tests**: `TST-STP-011`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `docs/management/risk_register.md`, `ReleaseCiAndLintConfigContractTest.kt`
- **Rationale**: Refines `REQ-STP-010` after PO review of `ATT-8167` discovered that `RISK-003` (*Google Play Policy & Foreground Service Restrictions*) cited `ATT-8084` (which is actually an unrelated Garmin FIT Manufacturer ID feature ticket). All Jira keys cited in `docs/management/risk_register.md` must match authentic issues or be replaced with accurate non-misleading maintenance descriptors.
- **Description**:
  1. In `docs/management/risk_register.md`, `RISK-003` (*Google Play Policy & Foreground Service Restrictions*, Medium exposure $E=12$) SHALL replace the incorrect `Continuous Target SDK Maintenance (ATT-8084)` citation with accurate Target SDK maintenance tracking text (`Continuous Target SDK Maintenance (Rule 29 & ManifestSecurityContractTest)`), containing zero misleading Jira ticket keys.
  2. All `Mitigation Ticket` references across `RISK-001` through `RISK-011` SHALL remain verified against Jira, with all High-exposure risks ($E \ge 15$: `RISK-001`, `RISK-002`) linked to authentic Jira remediation tickets (`ATT-6148`/`ATT-6152`, `ATT-6150`/`ATT-6141`).
  3. `docs/management/risk_register.md` SHALL record the `Last Review Date` and `Sprint Review Log` update accurately.
  4. `ReleaseCiAndLintConfigContractTest.kt` (`testProjectRiskRegister_existsAndHighExposureMitigated`) SHALL retain all existing `REQ-STP-010` assertions and MUST assert `!riskContent.contains("ATT-8084")` as a regression guard.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* `docs/management/risk_register.md`, *When* `RISK-003` is inspected, *Then* `ATT-8084` is absent and `RISK-003` references `Continuous Target SDK Maintenance (Rule 29 & ManifestSecurityContractTest)`.
  - *Given* `RISK-001`..`RISK-011` in `docs/management/risk_register.md`, *When* audited against Jira, *Then* all cited Jira keys match authentic issues and all High-exposure risks ($E \ge 15$) remain linked.
  - *Given* `ReleaseCiAndLintConfigContractTest.testProjectRiskRegister_existsAndHighExposureMitigated`, *When* executed via Gradle, *Then* all `REQ-STP-010` assertions and the `!riskContent.contains("ATT-8084")` regression guard pass.
- **Chesterton's Fence Audit**:
  - **Original Requirement ID & Target**: Refines `REQ-STP-010` (`docs/requirements/req_store_presence.md` L181–198) without modifying `[Verified]` `REQ-STP-010` or `TST-STP-010`.
  - **Historical Origin & Commit Trace**: `REQ-STP-010` was established in `ATT-6151` and extended to ASPICE 4.0 `MAN.5` in `ec57013f` (`ATT-8167`), which inadvertently introduced `ATT-8084` into `RISK-003`.
  - **Root Reason for Existing Formulation**: `REQ-STP-010.1` mandates concrete linked remediation tickets strictly for High-exposure risks ($E \ge 15$) and non-placeholder maintenance tracking for Medium/Low risks (`RISK-003`, $E=12$).
  - **Preservation of Core Invariants**: Existing `[Verified]` `REQ-STP-010` contracts, `ATT-6148`/`ATT-6150` links, `MAN.5`/`MAN.3.BP5` headers, and `docs/management/` canonical placement remain strictly preserved.

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.0` | 2026-11-17 | AI Agent (`ATT-8164`) | `ATT-8164` | Added standardized `DOC-REQ-STP` work-product control header and Change History. |
| `1.0.1` | 2026-11-30 | Lane 3 Author (`ATT-9524`, `--as agent1`) | `ATT-9524` | Added `REQ-STP-010.5` (`ATT-9524` / Finding C-10): weekly live-Jira risk re-scoring cadence and named human owner (`Rainer Blind (PO)`) across `RISK-001`..`RISK-012`. |
