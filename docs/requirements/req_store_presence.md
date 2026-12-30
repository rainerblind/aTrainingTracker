# Living Requirements: Store Presence

**Document ID**: `DOC-REQ-STP`  
**Version**: 1.0.3  
**Status**: Approved  
**Approver**: Rainer Blind (PO)  
**Last-Approved-Baseline**: 2026-KW52 @ 5c891d1c  
**Working-Tip-State**: Reviewed (delta since 5c891d1c)  

**Domain**: `store_presence`  
**Prefixes**: `STP`  
**Scope**: Store presence, Google Play listings, screenshots, store metadata contract testing, and release governance (Feature-Structured Q1–Q5 Spec — `ATT-10444`).  
**Total Requirements**: 11

---

## 1. Google Play Store Listing Copy, Screenshots & Promo Media
*9-language Play Store metadata bounds, feature-accuracy messaging, README showcase assets, device screenshots, and promo video generation.*

### REQ-STP-001: 9-Language Google Play Store Presence Parity and Character Bound Invariants [Verified]
- **Tests**: `TST-STP-001`, `TST-STP-003`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `docs/store_presence/*.md`, `PlayStoreListingContractTest.kt`
- **Rationale**: Google Play Console enforces strict character limits on app store listings. Exceeding limits blocks updates and causes store listing rejections (`ATT-490`). All 9 supported locales must maintain 100% structural parity and stay strictly within character bounds.
- **Description**:
  - **REQ-STP-001.1** (*9-Language Listing Files*): The system SHALL maintain localized store listing files in `docs/store_presence/*.md` for all 9 supported languages: German (`de.md`), English (`en.md`), Spanish (`es.md`), French (`fr.md`), Italian (`it.md`), Japanese (`ja.md`), Dutch (`nl.md`), Polish (`pl.md`), and Portuguese (`pt.md`).
  - **REQ-STP-001.2** (*Google Play Character Bounds*): Each store presence markdown file SHALL obey Google Play Console UTF-16 code-unit limits: App Title $\le 30$, Short Description $\le 80$, and Full Description $\le 4000$.
  - **REQ-STP-001.3** (*Exact Count Annotations*): Character count annotations in the markdown headers (e.g. `(29/30)`, `(65/80)`) SHALL reflect exact actual UTF-16 character counts.

### REQ-STP-002: Modernized V5.0 Feature Messaging, Privacy Sovereignty & Sports Science Accuracy [Verified]
- **Tests**: `TST-STP-002`, `TST-STP-003`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit / Review
- **Implementation**: `docs/store_presence/*.md`
- **Rationale**: The store presence was last updated in July 2026 and omitted major V5.0 innovations. Product descriptions must accurately highlight the state-of-the-art capabilities of *aTrainingTracker* to prospective athletes.
- **Description**:
  - **REQ-STP-002.1** (*File Format Messaging*): Store listing descriptions across all 9 languages SHALL highlight native `.FIT` file export/import (`ATT-1117`) alongside `.TCX`, `.GPX`, and `.CSV`.
  - **REQ-STP-002.2** (*Cloud Backup Messaging*): Descriptions SHALL feature the automatic cloud backup triad: Strava, Dropbox, and Google Drive.
  - **REQ-STP-002.3** (*Sports Science Telemetry Messaging*): Descriptions SHALL highlight trademark-free sports science and physiology telemetry (`ATT-5678`, `ATT-10554`): Weighted Power, Relative Intensity, multi-sport Training Load, Skiba Anaerobic Battery ($W'_{\text{bal}}$), Power Curve, Efficiency Factor, beat-to-beat HRV with live DFA-a1 and rMSSD guidance, Morning HRV Readiness, Health Connect sync, and Fitness, Fatigue & Form trends.
  - **REQ-STP-002.4** (*Unimplemented Feature & Trademark Exclusion*): Descriptions SHALL omit unimplemented backlog features (*Mader-Heck*, *glycogen depletion*) (`Rule 71`) and Peaksware registered trademarks (`Normalized Power`, `NP`, `Intensity Factor`, `IF`, `Training Stress Score`, `TSS`, `PMC`, `CTL`, `ATL`, `TSB`).
  - **REQ-STP-002.5** (*Verified Implementation Backing*): Store listing descriptions SHALL market exclusively features backed by implemented, verified code in `app/src/main/`, including BLE & ANT+ Rearview Bike Radar (`ATT-1286`), Polar H10 & Verity Sense memory/dynamics (`ATT-5910`), Google Maps plus sport-specific Offline OpenStreetMap vector styles, and beginner-to-Ironman accessibility (`ATT-10554`).
  - **REQ-STP-002.6** (*Periods 2.0 Messaging*): Descriptions SHALL feature Periods 2.0 (`ATT-4474`) with multi-year analytics and Yearly Activity Contribution Grids.
  - **REQ-STP-002.7** (*Altitude Calibration & Bike Bell Messaging*): Descriptions SHALL feature Barometric altitude calibration with known locations (`ATT-508`) and the integrated Electronic Bike Bell.
  - **REQ-STP-002.8** (*Privacy Sovereignty & Supporter Disclosure*): Descriptions SHALL emphasize 100% ad-free local data privacy, no mandatory account/cloud, transparent Free Core (including 1 external BLE/ANT+ sensor) vs. Pay-What-You-Want Supporter disclosure without permanence promises (`ATT-10564`), and restrict `Made in Germany` strictly to `de.md` (`ATT-10554`).

### REQ-STP-003: Automated Play Store Listing Regression Contract Test [Verified]
- **Tests**: `TST-STP-003`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `PlayStoreListingContractTest.kt`
- **Rationale**: Manual verification of character counts across 9 languages is error-prone and caused the regression reported in `ATT-490`. An automated CI contract test is required to guarantee that no future copy edit exceeds Google Play limits.
- **Description**:
  - **REQ-STP-003.1** (*Contract Test Location*): The test suite SHALL provide an automated JUnit 4 contract test `PlayStoreListingContractTest.kt` located in `app/src/test/java/com/atrainingtracker/trainingtracker/build/`.
  - **REQ-STP-003.2** (*9-Locale File Parsing*): The test SHALL load and parse each of the 9 markdown files in `docs/store_presence/` (`de.md`, `en.md`, `es.md`, `fr.md`, `it.md`, `ja.md`, `nl.md`, `pl.md`, `pt.md`).
  - **REQ-STP-003.3** (*App Title Bound Assertion*): The test SHALL assert that App Title is non-empty and has length $\le 30$.
  - **REQ-STP-003.4** (*Short Description Bound Assertion*): The test SHALL assert that Short Description is non-empty and has length $\le 80$.
  - **REQ-STP-003.5** (*Full Description Bound Assertion*): The test SHALL assert that Full Description is non-empty and has length $\le 4000$.
  - **REQ-STP-003.6** (*Formatting & Explicit Line-Break Assertion*): The test SHALL assert that valid HTML formatting tags (`<b>`, `<i>`) are balanced and every single-line break inside sections ends with an explicit `<br>` tag so Google Play's HTML parser preserves line breaks (`ATT-10554`).
  - **REQ-STP-003.7** (*Unimplemented Term Guard*): The test SHALL assert that no store presence file in `docs/store_presence/*.md` contains references to unimplemented backlog features: `'Mader'`, `'Glykogen'`, or `'Glycogen'` (case-insensitive) (`Rule 71`).

### REQ-STP-004: Modernized Jetpack Compose Material 3 & AMOLED Device Store Screenshots [Verified]
- **Tests**: `TST-STP-004`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `docs/store_presence/screenshots/`, `images/Screenshots/`
- **Rationale**: Existing screenshots depicted legacy pre-Compose views. Modern store presence requires high-resolution screenshots of the Jetpack Compose Material 3 and AMOLED Dark UI.
- **Description**:
  - **REQ-STP-004.1** (*Store Screenshot Directories*): The project SHALL maintain high-resolution localized Play Store showcase cards ($1080 \times 2400$) in `docs/store_presence/screenshots/`, `docs/store_presence/screenshots/de/`, and `docs/store_presence/screenshots/en/` (`ATT-8977`, `ATT-10554`).
  - **REQ-STP-004.2** (*Primary App Surface & Map Style Coverage*): Store screenshots SHALL showcase 8 key surfaces across a continuous panoramic header: Clean Control Tracking (`Start` & paired sensors), AMOLED Black Zone-2 Custom Cockpit with 3-car Live Radar & `Z1`–`Z5` dynamic sparklines, BLE & ANT+ Sensor Management, Offline OSM Bike Map & Elevation Profile, Google Maps Terrain Segment (`Alpe d'Huez`), Offline OSM Run Favorite Route (`Prinzessin Runde`), AMOLED Zone Histograms, and Periods 2.0 Heatmaps (`ATT-10554`).
  - **REQ-STP-004.3** (*Screenshot Uniqueness & Localization Fidelity*): All 8 primary screenshots (`01_control_tracking.png`, `02_cockpit_radar_z2.png`, `03_sensor_management.png`, `04_live_map.png`, `05_alpe_dhuez.png`, `06_prinzessin_runde.png`, `07_amoled_zones.png`, `08_periods_analytics.png`) SHALL have distinct SHA-256 hashes with genuinely localized `de/` vs `en/` renders verified via `read_file` (`Rule 71`).
  - **REQ-STP-004.4** (*Light & AMOLED Dark Hardware Capture*): Screenshots SHALL capture both Light and AMOLED Dark modes from connected Android hardware (Pixel 10, $1080 \times 2424$).
  - **REQ-STP-004.5** (*Human Console Upload Prerequisite*): Updating store listings and screenshots in the Google Play Console SHALL remain designated as a Human Prerequisite (`Rule 22`).

### REQ-STP-005: Repository README Google Play Store Badge, Feature Accuracy & Screenshot Showcase [Verified]
- **Tests**: `TST-STP-005`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `README.md`, `.reviews/README.md`, `images/google-play-badge.svg`, `docs/guide/img/*.png`, `ReadmePlayStoreBadgeContractTest.kt`
- **Rationale**: The repository root `README.md` is the primary entry point on GitHub for athletes and developers. A prominent, brand-compliant Google Play Store badge with canonical application ID targeting (`id=com.atrainingtracker`), direct navigation to the bilingual Online User Guide (`ATT-2275`), verified modern Compose screenshot showcases, and strict trademark-free sports science terminology (`ATT-5678`) ensure installation conversion and accurate product perception without broken asset dependencies.
- **Description**:
  - **REQ-STP-005.1.1** (*Hero Identity & Play Store Badge*): The repository root `README.md` (and its `.reviews/README.md` mirror) SHALL feature a centered hero section embedding the application logo (`images/logo_512.png`), application title, subtitle, and an official clickable Google Play Store badge.
  - **REQ-STP-005.1.2** (*Canonical Badge Asset & Target URL*): The Google Play badge SHALL be hosted locally within the repository as a vector asset at `images/google-play-badge.svg` linking directly to the canonical store listing `https://play.google.com/store/apps/details?id=com.atrainingtracker`.
  - **REQ-STP-005.1.3** (*User Guide Hero Navigation*): The hero section SHALL provide direct navigation links to the Online User Guide (`docs/index.md`) including both English (`docs/guide/en/index.md`) and German (`docs/guide/de/index.md`) editions.
  - **REQ-STP-005.2.1** (*Modern Jetpack Compose Material 3 Screenshot Showcase*): `README.md` SHALL feature a responsive 4-screenshot showcase row referencing authentic modern Compose UI screenshots from `docs/guide/img/`: Live Cockpit (`01_cockpit_standard.png`), Workout Details & Zones (`08_workout_detail.png`), Favorite Routes / Lieblingsstrecken (`06_cluster_expanded.png`), and Athlete Profile / Training Load & Form (`07_telemetry_charts.png`).
  - **REQ-STP-005.2.2** (*Showcase Asset Resolution & Visual Inspection*): All 4 embedded screenshot links in `README.md` SHALL resolve to existing, verified image files under `docs/guide/img/` visually inspected via `read_file` (`Rule 71`).
  - **REQ-STP-005.3.1** (*Trademark-Free Physiology Terminology*): `README.md` SHALL maintain 100% trademark-free physiology terminology per `ATT-5678`.
  - **REQ-STP-005.3.2** (*Peaksware Trademark Exclusion*): `README.md` SHALL NOT include Peaksware/TrainingPeaks registered trademarks (`Normalized Power`, `NP`, `Intensity Factor`, `IF`, `Training Stress Score`, `TSS`, `PMC`, `CTL`, `ATL`, `TSB`).
  - **REQ-STP-005.3.3** (*Canonical Trademark-Free Terms*): Physiology terminology in `README.md` SHALL use Weighted Power (`WP`), Relative Intensity (`RI`), Training Load (`Load`), Variability Index (`VI`), Skiba Anaerobic Work Capacity balance ($W'_{\text{bal}}$), Efficiency Factor (`EF`), Aerobic Decoupling (`Pw:Hr`), and Training Load & Form (`Fitness 42d`, `Fatigue 7d`, `Form`).
  - **REQ-STP-005.4.1** (*BLE Cycling Power Documentation*): `README.md` Bluetooth LE sensor capabilities SHALL explicitly list Cycling Power Meters (`0x1818`, including Pedal Power Balance).
  - **REQ-STP-005.4.2** (*Data Formats & Analysis Platform Accuracy*): `README.md` data import/export documentation SHALL cite native `.FIT`, `.TCX`, `.GPX`, `.CSV`, Strava Bulk Archive (`.zip`), and Full-App ZIP Backup & Restore (`.attbackup`) while omitting deprecated `.gc` format, and cite modern external platforms (*Intervals.icu*, *GoldenCheetah*) rather than legacy *WKO+*.
  - **REQ-STP-005.5.1** (*Navigation, Live Segments & Known Locations*): `README.md` navigation documentation SHALL describe on-device & imported Live Segments with interactive pacing, automatic Climb Detection, and Known Locations (*Lieblingsorte*) with geofenced workout auto-naming.
  - **REQ-STP-005.5.2** (*Zero Broken README Links*): All linked asset and documentation targets referenced in `README.md` SHALL resolve to valid existing local repository files or valid canonical external URLs.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines and amends `REQ-STP-005` (*Repository README Google Play Store Badge & User Guide Navigation Integration*). Targets `README.md`, `.reviews/README.md`, `images/google-play-badge.svg`, and `ReadmePlayStoreBadgeContractTest.kt`.
2. *Historical Origin & Commit Trace*: Sprint 2026-44.1 (`ATT-2371`, commit `0bcdf317`) established `REQ-STP-005` to enforce the official Play Store badge and User Guide links. `ATT-5678` purged trademarks across app strings and user guides but left root `README.md` untouched.
3. *Root Reason for Existing Formulation*: The original requirement focused strictly on install conversion (Google Play badge) and documentation discovery (User Guide links) after migrating to V5.0.0.
4. *Preservation of Core Invariants*: The centered hero section, `images/logo_512.png`, local SVG `images/google-play-badge.svg` linking to canonical package ID `com.atrainingtracker`, and links to `docs/index.md`, `docs/guide/en/index.md`, and `docs/guide/de/index.md` remain 100% intact and enforced by `ReadmePlayStoreBadgeContractTest`.

**Acceptance Criteria (Given-When-Then)**:
• *Given* the root `README.md` and `.reviews/README.md`, *When* inspecting the markdown text, *Then* zero occurrences of Peaksware/TrainingPeaks trademarks (`Normalized Power`, `NP`, `Intensity Factor`, `IF`, `Training Stress Score`, `TSS`, `PMC`, `CTL`, `ATL`, `TSB`) or removed `.gc` format claims are found.
• *Given* the sensor and format sections in `README.md`, *When* checking Bluetooth LE and import/export capabilities, *Then* BLE Power Meters (`0x1818`), Strava Bulk Archive (`.zip`), Full-App ZIP Backup & Restore (`.attbackup`), Known Locations (*Lieblingsorte*), and Climb Detection are accurately described.
• *Given* the screenshot showcase in `README.md`, *When* resolving the embedded image URLs, *Then* all 4 screenshots reference `docs/guide/img/` (`01_cockpit_standard.png`, `08_workout_detail.png`, `06_cluster_expanded.png`, `07_telemetry_charts.png`) and resolve to valid files on disk.

**Invariants**: Zero broken links; Google Play badge URL strictly `id=com.atrainingtracker`; 100% contract test pass rate in CI.

### REQ-STP-006: Google Play Store Promo Video Storyboard, Composite Generator & Showcase Pipeline [Verified]
- **Tests**: `TST-STP-006`
- **Priority**: Low
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `docs/store_presence/promo_video_storyboard.md`, `tools/generate_promo_video.py`, `docs/store_presence/video/`, `PromoVideoAssetsContractTest.kt`
- **Rationale**: A static Google Play Store listing cannot convey dynamic telemetry visualizations, live map scrubbing, or Strava segment elevation profiles. A modular promo video production pipeline combining a 5-scene storyboard, procedural bicycle handlebar compositing, and automated 1080p MP4 rendering enables continuous showcase generation and authentic visual marketing while respecting `Rule 22` human publishing prerequisites (`ATT-2274`, Parent Epic `ATT-2273`).
- **Description**:
  - **REQ-STP-006.1** (*5-Scene Promo Video Storyboard*): The project SHALL provide a timestamped 5-scene promo video storyboard in `docs/store_presence/promo_video_storyboard.md` covering Hook & Cockpit (`0:00–0:10`), Dual-Protocol Sensors & Gear Matrix (`0:10–0:25`), Maps, Elevation & Live Segments (`0:25–0:40`), Route Clustering & Sports Science Analytics (`0:40–0:50`), and Privacy Sovereignty & Supporter Call to Action (`0:50–1:00`).
  - **REQ-STP-006.2** (*Automated Offline Composite Generator*): The project SHALL maintain an automated offline composite generator in `tools/generate_promo_video.py` using Python/Pillow with dual video encoding support (`ffmpeg` with fallback to `gst-launch-1.0` and keyframe image export).
  - **REQ-STP-006.3** (*Handlebar Mount Compositing & Visual Overlays*): The generator SHALL support an authentic handlebar/outdoor background layer with carbon cockpit styling and out-front mount centered directly behind and beneath the smartphone at $X = 680$, with modular photo drop-in replacement, smartphone bezel framing, touch gesture ripples, visual-first English title overlays, and calibrated B-roll callout crop coordinates.
  - **REQ-STP-006.4** (*1080p Showcase MP4 Output*): The generator SHALL output a 1080p ($1920 \times 1080$) showcase MP4 video to `docs/store_presence/video/att_promo_showcase.mp4` and individual scene keyframe PNGs.
  - **REQ-STP-006.5** (*Scene Frame Uniqueness & Visual Verification*): All 5 rendered scene frames (`scene_01_cockpit.png`..`scene_05_privacy_export.png`) SHALL have distinct SHA-256 hashes (zero duplicate files), display verified screenshots from `ATT-4853`, and be visually verified via `read_file` (`Rule 71`).
  - **REQ-STP-006.6** (*Promo Video Contract Test*): The generator pipeline, storyboard structure, video assets, and scene frame uniqueness SHALL be verified by an automated JUnit 4 contract test `PromoVideoAssetsContractTest.kt` in the build test suite.
  - **REQ-STP-006.7** (*Human Upload Prerequisite*): Final upload to YouTube and Google Play Store Console URL registration SHALL remain designated as a Human Prerequisite (`Rule 22`).

---

## 2. Repository Hygiene, Build Security & Configuration Management
*ASPICE SUP.8 baseline purity, externalized signing secrets resolution, and pinned submodule configuration.*

### REQ-STP-007: Stale Process Artifact Elimination & Repository Hygiene Hardening [Verified]
- **Tests**: `TST-STP-007`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `.gitignore`, `ReleaseCiAndLintConfigContractTest.kt`, `AspiceSweAuditContractTest.kt`
- **Rationale**: Ephemeral task, plan, and walkthrough artifacts generated by legacy AI agents (`.active_task.json`, `implementation_plan.artifact.md`, and `.artifacts/`) were historically committed to git tracking, violating ASPICE SUP.8 (Finding B-08) configuration baseline purity. Controlled work products require removing stale leftovers, ignoring ephemeral patterns in `.gitignore`, and asserting repository cleanliness via automated contract tests.
- **Description**:
  - **REQ-STP-007.1** (*Clean Controlled Repository Root*): The repository root SHALL contain only controlled project assets and configuration files, with legacy transient agent task and plan files (`.active_task.json`, `implementation_plan.artifact.md`, and all files under `.artifacts/`) permanently untracked and removed from git.
  - **REQ-STP-007.2** (`.gitignore` Ephemeral Pattern Guards): The project `.gitignore` SHALL explicitly ignore ephemeral agent artifacts and review directories, including `.active_task.json`, `.artifacts/`, `*.artifact.md`, and `.reviews/`, preventing accidental re-commitment.
  - **REQ-STP-007.3** (*Canonical `docs/engineering/` Layout*): Non-canonical directory creation within `docs/engineering/` (such as `docs/engineering/archive`) SHALL remain strictly prohibited to preserve `Rule 67` canonical directory integrity.
  - **REQ-STP-007.4** (*Automated Hygiene Contract Verification*): An automated build contract test SHALL assert the absence of tracked or filesystem leftovers of `.active_task.json`, `implementation_plan.artifact.md`, and `.artifacts/` in the repository root, and verify the presence of the required ignore rules in `.gitignore`.

### REQ-STP-008: Externalized Secure Keystore Password Provider Chain [Verified]
- **Tests**: `TST-STP-008`
- **Priority**: Critical
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `app/build.gradle`, `.github/workflows/android-release.yml`, `docs/ci-secrets.md`, `.agents/skills/release-manager/SKILL.md`, `ReleaseCiAndLintConfigContractTest.kt`
- **Rationale**: Storing plaintext keystore and alias passwords inside the working tree (`release.properties`) violates ASPICE SUP.8 (Finding B-03) and poses an operational credential disclosure risk. Decoupling secrets into an externalized, prioritized resolution chain protects developer credentials and complies with repository security governance while keeping release automation intact.
- **Description**:
  - **REQ-STP-008.1** (*No Working-Tree Plaintext Passwords*): The build system in `app/build.gradle` SHALL NOT read plaintext keystore passwords (`keyStorePassword`, `keyAliasPassword`) from any working-tree properties file (`release.properties`).
  - **REQ-STP-008.2** (*Prioritized External Secret Provider Chain*): Signing passwords SHALL be resolved dynamically via a prioritized secure provider chain: Tier 1 process environment variables (`KEYSTORE_PASSWORD` / `RELEASE_KEYSTORE_PASSWORD`, `KEY_ALIAS_PASSWORD` / `RELEASE_KEY_PASSWORD`), Tier 2 OS Keyring retrieval via `secret-tool lookup service atrainingtracker account keyStorePassword` / `keyAliasPassword`, and Tier 3 external user configuration file `~/.config/atrainingtracker/release.properties` outside the project working tree with file permissions `0600`.
  - **REQ-STP-008.3** (*Non-Secret Working-Tree Metadata & CI Environment Injection*): Working-tree `release.properties` SHALL contain strictly non-secret metadata (`keyStore`, `keyAlias`) while the CI release workflow (`.github/workflows/android-release.yml`) supplies release signing passwords directly via environment variables without materializing plaintext secrets into repository files.
  - **REQ-STP-008.4** (*Automated Secret-Hygiene Contract Verification*): An automated build contract test SHALL enforce that `app/build.gradle` uses the secure provider chain, `.github/workflows/android-release.yml` passes env vars rather than writing working-tree passwords, and any existing workspace `release.properties` contains zero password keys.

### REQ-STP-009: Configuration Management Plan & Pinned Submodule Baseline [Verified]
- **Tests**: `TST-STP-009`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `docs/management/cm_plan.md`, `.gitmodules`, `ReleaseCiAndLintConfigContractTest.kt`
- **Rationale**: ASPICE SUP.8 (Finding B-07) requires a formal Configuration Management Plan (SUP.8.BP1–BP7) and deterministic baseline reproduction. Submodule configurations pointing to floating upstream branches introduce non-deterministic build drift. Authoring a version-controlled CM plan and pinning submodule configurations in `.gitmodules` guarantees baseline integrity and auditable configuration control.
- **Description**:
  - **REQ-STP-009.1** (*Formal Configuration Management Plan*): The project SHALL maintain a formal Configuration Management Plan in `docs/management/cm_plan.md` defining Configuration Items and repository scope (SUP.8.BP1), GitFlow branching, release tagging (`V<versionName>__<versionCode>`), and sprint branch integration (SUP.8.BP2–BP3), baseline management and living doc sync (SUP.8.BP4–BP5), and submodule change control and disaster recovery (SUP.8.BP6–BP7).
  - **REQ-STP-009.2** (*Immutable Submodule Revision Pinning*): The submodule `ANT-Android-SDKs` in `.gitmodules` SHALL NOT track a floating branch (`branch = ...`), resolving strictly to the committed gitlink revision to enforce immutable baseline reproducibility.
  - **REQ-STP-009.3** (*Canonical `docs/management/` Boundary*): The directory `docs/management/` SHALL reside outside `docs/engineering/` to preserve `Rule 67` canonical directory boundaries.
  - **REQ-STP-009.4** (*Automated CM Contract Verification*): An automated build contract test in `ReleaseCiAndLintConfigContractTest.kt` SHALL verify the presence and core section headers of `docs/management/cm_plan.md` and assert that `.gitmodules` contains zero floating branch directives.

---

## 3. Project Risk Management & Mitigation Integrity
*ASPICE MAN.5 risk register, 5x5 scoring matrix, dual-ceremony and weekly monitoring, and Jira mitigation citation accuracy.*

### REQ-STP-010: Project Risk Register, ASPICE MAN.5 & Per-Sprint Dual-Ceremony Review Governance [Verified]
- **Tests**: `TST-STP-010`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `docs/management/risk_register.md`, `.agents/skills/sprint-planner/SKILL.md`, `ReleaseCiAndLintConfigContractTest.kt`
- **Rationale**: ASPICE 4.0 MAN.5 (Risk Management, BP1–BP6) mandates a formal risk management process covering both technical product and operational process risks. The risk register must establish an objective 5x5 scoring matrix, track concrete mitigations for high-exposure risks, and be continuously monitored across sprint lifecycles. Integrating mandatory review checkpoints at both Ceremony 1 (Sprint-Start) and Ceremony 2 (Sprint-Review/Close) guarantees that emerging risks and mitigation progress are actively steered without open-loop drift.
- **Description**:
  - **REQ-STP-010.1** (*Authoritative Project Risk Register*): The project SHALL maintain an authoritative Project Risk Register in `docs/management/risk_register.md` adhering to ASPICE 4.0 `MAN.5` (BP1–BP6, preserving `MAN.3.BP5` compatibility), defining 5x5 Probability/Impact scales ($P, I \in [1..5]$), Risk Exposure tiers ($E = P \times I$: Low 1–6, Medium 8–12, High 15–25), cataloged risks (`RISK-001`..`RISK-011` with `RISK-002` at $P=4, I=4 \rightarrow E=16$), ownership, last-reviewed dates, and linked Jira remediation tickets for all High-exposure risks ($E \ge 15$).
  - **REQ-STP-010.2.1** (*Ceremony 1 Sprint-Start Risk Verification*): Ceremony 1 (Sprint-Start) in `.agents/skills/sprint-planner/SKILL.md` SHALL require the Coordinator to inspect `docs/management/risk_register.md` and verify baseline risks for the starting sprint.
  - **REQ-STP-010.2.2** (*Ceremony 2 Sprint-Close Risk Evaluation*): Ceremony 2 (Sprint-Review/Close) in `.agents/skills/sprint-planner/SKILL.md` SHALL require the Coordinator to review `docs/management/risk_register.md` and record either an updated risk evaluation or an explicit `'No Change / Risks Monitored & Stable'` row for the closing sprint.
  - **REQ-STP-010.3** (*Canonical `docs/management/` Boundary*): The directory `docs/management/` SHALL reside outside `docs/engineering/` to preserve `Rule 67` canonical directory boundaries.
  - **REQ-STP-010.4** (*Automated Risk Register Contract Verification*): An automated build contract test in `ReleaseCiAndLintConfigContractTest.kt` SHALL verify the presence, mandatory section headers (`MAN.5` and `MAN.3.BP5`), registered risks `RISK-001` through `RISK-011`, High-exposure mitigation tickets (`ATT-6148`, `ATT-6150`), and Ceremony 1 & 2 integration in `.agents/skills/sprint-planner/SKILL.md`.
  - **REQ-STP-010.5** (*Weekly Risk Re-Scoring & Named Human Ownership (`ATT-9524`)*): During `Wochen Review & Retro`, `docs/management/risk_register.md` SHALL enforce weekly quantitative re-scoring of all active risks (`RISK-001`..`RISK-012`) against live Jira mitigation statuses (re-linking completed mitigations so every High-exposure risk $E \ge 15$ links to an OPEN Jira ticket) and assign a named accountable human owner (`Rainer Blind (PO)`) across all rows.

### REQ-STP-011: Risk Register Mitigation Citation Integrity & Anti-Regression Contract Guard [Verified]
- **Tests**: `TST-STP-011`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `docs/management/risk_register.md`, `ReleaseCiAndLintConfigContractTest.kt`
- **Rationale**: Refines `REQ-STP-010` after PO review of `ATT-8167` discovered that `RISK-003` (*Google Play Policy & Foreground Service Restrictions*) cited `ATT-8084` (which is actually an unrelated Garmin FIT Manufacturer ID feature ticket). All Jira keys cited in `docs/management/risk_register.md` must match authentic issues or be replaced with accurate non-misleading maintenance descriptors.
- **Description**:
  - **REQ-STP-011.1** (*`RISK-003` Citation Correction*): In `docs/management/risk_register.md`, `RISK-003` (*Google Play Policy & Foreground Service Restrictions*, Medium exposure $E=12$) SHALL replace the incorrect `ATT-8084` citation with `Continuous Target SDK Maintenance (Rule 29 & ManifestSecurityContractTest)`, containing zero misleading Jira ticket keys.
  - **REQ-STP-011.2** (*Mitigation Ticket Authenticity*): All `Mitigation Ticket` references across `RISK-001` through `RISK-011` in `docs/management/risk_register.md` SHALL match authentic Jira issues, with all High-exposure risks ($E \ge 15$: `RISK-001`, `RISK-002`) linked to authentic remediation tickets (`ATT-6148`/`ATT-6152`, `ATT-6150`/`ATT-6141`).
  - **REQ-STP-011.3** (*Review Timestamp Accuracy*): `docs/management/risk_register.md` SHALL record accurate `Last Review Date` and `Sprint Review Log` updates.
  - **REQ-STP-011.4** (*Anti-Regression Citation Guard*): `ReleaseCiAndLintConfigContractTest.kt` (`testProjectRiskRegister_existsAndHighExposureMitigated`) SHALL retain all existing `REQ-STP-010` assertions and assert `!riskContent.contains("ATT-8084")` as a regression guard.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `docs/management/risk_register.md`, *When* `RISK-003` is inspected, *Then* `ATT-8084` is absent and `RISK-003` references `Continuous Target SDK Maintenance (Rule 29 & ManifestSecurityContractTest)`.
• *Given* `RISK-001`..`RISK-011` in `docs/management/risk_register.md`, *When* audited against Jira, *Then* all cited Jira keys match authentic issues and all High-exposure risks ($E \ge 15$) remain linked.
• *Given* `ReleaseCiAndLintConfigContractTest.testProjectRiskRegister_existsAndHighExposureMitigated`, *When* executed via Gradle, *Then* all `REQ-STP-010` assertions and the `!riskContent.contains("ATT-8084")` regression guard pass.

**Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines `REQ-STP-010` without modifying `[Verified]` `REQ-STP-010` or `TST-STP-010`.
2. *Historical Origin & Commit Trace*: `REQ-STP-010` was established in `ATT-6151` and extended to ASPICE 4.0 `MAN.5` in `ec57013f` (`ATT-8167`), which inadvertently introduced `ATT-8084` into `RISK-003`.
3. *Root Reason for Existing Formulation*: `REQ-STP-010.1` mandates concrete linked remediation tickets strictly for High-exposure risks ($E \ge 15$) and non-placeholder maintenance tracking for Medium/Low risks (`RISK-003`, $E=12$).
4. *Preservation of Core Invariants*: Existing `[Verified]` `REQ-STP-010` contracts, `ATT-6148`/`ATT-6150` links, `MAN.5`/`MAN.3.BP5` headers, and `docs/management/` canonical placement remain strictly preserved.

---

## 4. Retired & Superseded Requirements (Traceability Archive)
*Terminal archive preserving 100% `@Req`, `TST-*`, and `SYSREQ-*` traceability for excised capabilities (`[Retired]`) and consolidated bug-fix delta requirements (`[Superseded]`) per `docs/coding_standards.md` §5.14 (`REQ-PRO-161`). Currently no `STP` requirements are retired or superseded.*

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.0` | 2026-11-17 | AI Agent (`ATT-8164`) | `ATT-8164` | Added standardized `DOC-REQ-STP` work-product control header and Change History. |
| `1.0.1` | 2026-11-30 | Lane 3 Author (`ATT-9524`, `--as agent1`) | `ATT-9524` | Added `REQ-STP-010.5` (`ATT-9524` / Finding C-10): weekly live-Jira risk re-scoring cadence and named human owner (`Rainer Blind (PO)`) across `RISK-001`..`RISK-012`. |
| `1.0.2` | 2026-12-16 | Lane 3 Author (`ATT-10444`, `--as agent1`) | `ATT-10444` | Wave 1 feature-structured `Q1`–`Q5` restructuring (`REQ-PRO-161` / `ATT-9522`): grouped `11` REQs into `3` functional capability sections + `1` archive section, decomposed all `15` bundled multi-`SHALL`/`MUST` clauses into atomic single-`SHALL` numbered sub-requirements (`0` violations), and preserved 100% of `REQ-STP-*` and `TST-STP-*` traceability links. |
| `1.0.3` | 2026-12-31 | Interactive PO Session (`ATT-10554`, Rainer Blind) | `ATT-10554` | Refined V5.0.0 store presence (`aTrainingTracker (ANT+ & BLE)` title, beginner-to-Ironman messaging, easy cockpit configuration, trademark-free physiology, `<br>` HTML newline preservation, DE-only `Made in Germany`, honest 2011 independent athlete origin) and expanded `REQ-STP-004` to the 8-card panoramic EN/DE showcase covering Google Maps, Offline OSM Bike, and Offline OSM Run styles plus AMOLED Zone-2 3-car radar cockpit. |
