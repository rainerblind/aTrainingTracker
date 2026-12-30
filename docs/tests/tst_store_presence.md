# Living Test Specification: Store Presence

**Document ID**: `DOC-TST-STP`  
**Version**: 1.0.2  
**Status**: Approved  
**Approver**: Rainer Blind (PO)  
**Last-Approved-Baseline**: 2026-KW52 @ 5c891d1c  
**Working-Tip-State**: Reviewed (delta since 5c891d1c)  

**Domain**: `store_presence`  
**Prefixes**: `STP`  
**Scope**: Store presence, Google Play listings, screenshots, store metadata contract testing, and release governance.  
**Total Tests**: 11

---

### TST-STP-001: 9-Locale Store Presence Character Bound & Formatting Parity [Verified]
- **Requirement(s)**: `REQ-STP-001`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `docs/store_presence/*.md`
- **Jira**: `ATT-4853`, `ATT-490`
- **Test Description**:
  1. Inspect all 9 markdown files in `docs/store_presence/` (`de.md`, `en.md`, `es.md`, `fr.md`, `it.md`, `ja.md`, `nl.md`, `pl.md`, `pt.md`).
  2. Verify that Title length $\le 30$ UTF-16 characters across all files.
  3. Verify that Short Description length $\le 80$ UTF-16 characters across all files.
  4. Verify that Full Description length $\le 4000$ UTF-16 characters across all files.
  5. Verify that character count annotations in headers match actual string lengths.

### TST-STP-002: V5.0 Feature Messaging, Privacy & Sports Science Completeness Audit [Verified]
- **Requirement(s)**: `REQ-STP-002`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit / Review
- **Component**: `docs/store_presence/*.md`, `PlayStoreListingContractTest.kt`
- **Jira**: `ATT-4853`, `ATT-8977`, `ATT-10554`
- **Test Description**:
  1. Verify each language file highlights: `.FIT` export/import, Google Drive/Dropbox/Strava sync, BLE & ANT+ Rearview Bike Radar, Polar H10 & Verity Sense, trademark-free sports science (Weighted Power, Relative Intensity, Training Load, $W'_{\text{bal}}$, DFA-a1 & rMSSD, Health Connect, Fitness/Fatigue/Form), Google Maps & sport-specific Offline OpenStreetMap styles, Periods 2.0 heatmaps, Barometer calibration & Electronic Bike Bell, and beginner-to-Ironman accessibility.
  2. Verify zero occurrences of unimplemented features (Mader-Heck, glycogen depletion) or Peaksware trademarks (`NP`, `IF`, `TSS`, `PMC`, `CTL`, `ATL`, `TSB`), and confirm `Made in Germany` appears strictly in `de.md` only.
  3. Verify privacy sovereignty and factual Free Core (1 external BLE/ANT+ sensor) vs. Pay-What-You-Want Supporter disclosures without permanence promises (`ATT-10564`) across all 9 translations.

### TST-STP-003: Automated Play Store Listing Regression Contract Test [Verified]
- **Requirement(s)**: `REQ-STP-001`, `REQ-STP-002`, `REQ-STP-003`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Component**: `app/src/test/java/com/atrainingtracker/trainingtracker/build/PlayStoreListingContractTest.kt`
- **Jira**: `ATT-4853`, `ATT-490`, `ATT-10554`
- **Test Description**:
  1. Execute `./gradlew testPlayDebugUnitTest --tests "com.atrainingtracker.trainingtracker.build.PlayStoreListingContractTest"`.
  2. Test asserts existence of all 9 files, parses App Title ($\le 30$), Short Description ($\le 80$), and Full Description ($\le 4000$), validates balanced HTML formatting tags (`<b>`, `<i>`), and confirms every single-line break inside sections ends with `<br>`.
  3. Test asserts negative checks: zero occurrences of `'Mader'`, `'Glykogen'`, `'Glycogen'`, Peaksware trademarks, or permanent-free promises across all 9 files (`Rule 71`, `ATT-10564`).
  4. Ensure 100% pass rate in CI.

### TST-STP-004: Jetpack Compose Material 3, Map Styles & AMOLED Store Showcase Cards [Verified]
- **Requirement(s)**: `REQ-STP-004`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `docs/store_presence/screenshots/`, `PlayStoreListingContractTest.kt`, `PlayStoreCockpitScreenshotTest.kt`
- **Jira**: `ATT-4853`, `ATT-8977`, `ATT-10554`
- **Test Description**:
  1. Capture and frame $1080 \times 2400$ localized (`de` and `en`) 8-card panoramic showcase sets combining real Pixel 10 captures and Jetpack Compose renders.
  2. Verify the 8 cards cover Control Tracking (`01_control_tracking.png`), daytime AMOLED Black Zone-2 Custom Cockpit with 3 closer radar cars & `Z1`–`Z5` 1-Hz sparklines (`02_cockpit_radar_z2.png`), BLE/ANT+ Sensor Management (`03_sensor_management.png`), Offline OSM Bike Map (`04_live_map.png`), Google Maps Terrain Segment (`05_alpe_dhuez.png`), Offline OSM Run Favorite Route (`06_prinzessin_runde.png`), AMOLED Zone Histograms (`07_amoled_zones.png`), and Periods 2.0 Heatmaps (`08_periods_analytics.png`).
  3. Confirm all 8 screenshot files in root, `de/`, and `en/` have distinct SHA-256 hashes, `de/` and `en/` hashes differ for every card, and visually verify via `read_file` that each displays its intended screen cleanly (`Rule 71`).
  4. Execute `PlayStoreCockpitScreenshotTest` and `PlayStoreListingContractTest.storeScreenshotsAreUniqueAndValid` asserting 100% pass rate.

### TST-STP-005: README Play Store Badge Asset, Link Integrity, Trademark-Free & Screenshot Showcase Contract Test [Verified]
- **Requirement(s)**: `REQ-STP-005`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `README.md`, `.reviews/README.md`, `images/google-play-badge.svg`, `docs/guide/img/*.png`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ReadmePlayStoreBadgeContractTest.kt`
- **Jira**: `ATT-2371`, `ATT-6096`
- **Test Description**:
  1. *Play Store Badge & Logo Integrity (`TST-STP-005.1`)*:
     • Verify root `README.md` and `.reviews/README.md` exist and contain a markdown/HTML image link referencing `images/google-play-badge.svg`.
     • Verify Play Store badge links directly to canonical `https://play.google.com/store/apps/details?id=com.atrainingtracker` without `.trainingtracker` suffix.
     • Verify `images/google-play-badge.svg` exists and contains valid SVG structure and branding.
     • Verify `images/logo_512.png` is embedded and exists on disk.
  2. *User Guide Navigation & Disk Resolution (`TST-STP-005.2`)*:
     • Verify `README.md` links to `docs/index.md`, `docs/guide/en/index.md`, and `docs/guide/de/index.md`, and all target files exist on disk.
  3. *Modern Screenshot Showcase Verification (`TST-STP-005.3`)*:
     • Verify `README.md` embeds the 4 modern Compose screenshots (`01_cockpit_standard.png`, `08_workout_detail.png`, `06_cluster_expanded.png`, `07_telemetry_charts.png`) referencing `docs/guide/img/`, and all 4 files exist on disk with valid PNG headers.
  4. *Trademark-Free & Capability Accuracy Audit (`TST-STP-005.4`)*:
     • Verify zero occurrences of Peaksware trademarks (`Normalized Power`, `NP`, `Intensity Factor`, `IF`, `Training Stress Score`, `TSS`, `PMC`, `CTL`, `ATL`, `TSB`) in `README.md`.
     • Verify presence of BLE Power Meter (`0x1818`), Strava `.zip` import, Full-App ZIP backup, Known Locations (*Lieblingsorte*), and Climb Detection mentions.
  5. *CI Contract Test Execution (`TST-STP-005.5`)*:
     • Execute `./gradlew testDebugUnitTest --tests "com.atrainingtracker.trainingtracker.build.ReadmePlayStoreBadgeContractTest"` asserting 100% pass rate.

### TST-STP-006: Play Store Promo Video Assets, Storyboard & Generator Contract Test [Verified]
- **Requirement(s)**: `REQ-STP-006`
- **Priority**: Low
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `docs/store_presence/promo_video_storyboard.md`, `tools/generate_promo_video.py`, `docs/store_presence/video/att_promo_showcase.mp4`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/PromoVideoAssetsContractTest.kt`
- **Jira**: `ATT-2274`
- **Test Description**:
  1. *Storyboard Structure & Scene Timing Audit (`TST-STP-006.1`)*:
  • Verify `docs/store_presence/promo_video_storyboard.md` exists and defines all 5 mandatory scenes spanning 0:00 to 1:00.
  2. *Composite Generator Script & Cockpit Alignment (`TST-STP-006.2`)*:
  • Execute `python3 tools/generate_promo_video.py` and verify exit code 0.
  • Verify carbon stem and out-front mount are centered at $X = 680$ directly under the smartphone, with calibrated B-roll callout crop coordinates.
  • Verify generator supports dual encoding backends (`ffmpeg` with `gst-launch-1.0` / keyframe export fallback).
  3. *Video Asset & Frame Uniqueness Contract (`TST-STP-006.3`)*:
  • Verify existence of `docs/store_presence/video/att_promo_showcase.mp4` with size $> 100\text{ KB}$.
  • Verify scene keyframes exist under `docs/store_presence/video/keyframes/` at $1920 \times 1080$ resolution.
  • Confirm all 5 rendered scene frames (`scene_01_cockpit.png`..`scene_05_privacy_export.png`) have distinct SHA-256 hashes (zero duplicate files), display genuine verified screenshots from `ATT-4853`, and are visually verified via `read_file` (`Rule 71`).
  4. *JUnit 4 Build Contract Suite (`TST-STP-006.4`)*:
  • Execute `./gradlew testDebugUnitTest --tests "com.atrainingtracker.trainingtracker.build.PromoVideoAssetsContractTest"` asserting 100% pass rate in CI.

### TST-STP-007: Stale Process Artifacts Excision & Gitignore Hygiene Contract Test [Verified]
- **Requirement(s)**: `REQ-STP-007`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Component**: `.gitignore`, `ReleaseCiAndLintConfigContractTest.kt`, `AspiceSweAuditContractTest.kt`
- **Jira**: `ATT-6153`
- **Test Description**:
  1. *Stale Artifact Absence Audit (`TST-STP-007.1`)*:
     • Verify that `.active_task.json`, `implementation_plan.artifact.md`, and `.artifacts/` do not exist in the repository root or on disk.
     • Verify that git tracking contains zero entries for `.active_task.json`, `implementation_plan.artifact.md`, or `.artifacts/`.
  2. *.gitignore Pattern Enforcement (`TST-STP-007.2`)*:
     • Inspect `.gitignore` at repository root.
     • Assert presence of ignore rules for `.active_task.json`, `.artifacts/`, `*.artifact.md`, and `.reviews/`.
  3. *Canonical Directory Governance Verification (`TST-STP-007.3`)*:
     • Execute `python3 tools/verify_requirement_governance.py` and verify exit code 0, confirming zero non-canonical directories under `docs/engineering/`.
  4. *Build Contract Suite Execution (`TST-STP-007.4`)*:
     • Execute `./gradlew testDebugUnitTest --tests "com.atrainingtracker.trainingtracker.build.*"` asserting 100% pass rate in CI.

### TST-STP-008: Keystore Password Decoupling & Secure Provider Chain Contract Test [Verified]
- **Requirement(s)**: `REQ-STP-008`
- **Priority**: Critical
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `app/build.gradle`, `.github/workflows/android-release.yml`, `ReleaseCiAndLintConfigContractTest.kt`
- **Jira**: `ATT-6148`
- **Test Description**:
  1. *Build Signing Configuration Provider Audit (`TST-STP-008.1`)*:
     • Inspect `app/build.gradle` signing configs.
     • Assert that keystore and key alias passwords resolve via environment variables, `secret-tool` keyring lookup, and `~/.config/atrainingtracker/release.properties`.
     • Assert absence of `props.keyStorePassword` and `props.keyAliasPassword` workspace lookups.
  2. *CI Workflow Secret Exposure Audit (`TST-STP-008.2`)*:
     • Inspect `.github/workflows/android-release.yml`.
     • Verify that release signing step injects secrets via environment variables (`KEYSTORE_PASSWORD`, `KEY_ALIAS_PASSWORD`).
     • Verify zero workflow steps write keystore passwords to a repository `release.properties` file.
  3. *Workspace Property Hygiene Guard (`TST-STP-008.3`)*:
     • Inspect repository root `release.properties` if present.
     • Assert that neither `keyStorePassword` nor `keyAliasPassword` is present in any working-tree properties file.
  4. *Build Contract Suite Execution (`TST-STP-008.4`)*:
     • Execute `./gradlew testDebugUnitTest --tests "com.atrainingtracker.trainingtracker.build.*"` asserting 100% pass rate in CI.

### TST-STP-009: CM Plan Integrity & Submodule Pinning Contract Test [Verified]
- **Requirement(s)**: `REQ-STP-009`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `docs/management/cm_plan.md`, `.gitmodules`, `ReleaseCiAndLintConfigContractTest.kt`
- **Jira**: `ATT-6152`
- **Test Description**:
  1. *CM Plan Documentation & Section Audit (`TST-STP-009.1`)*:
     • Verify existence of `docs/management/cm_plan.md`.
     • Assert presence of mandatory ASPICE SUP.8 sections: Scope & Configuration Items, Branching & Release Strategy, Baseline Management & Traceability, Submodule Governance, and Disaster Recovery.
  2. *Submodule Pinning Audit (`TST-STP-009.2`)*:
     • Inspect `.gitmodules`.
     • Verify that `[submodule "ANT-Android-SDKs"]` does not contain a `branch =` entry.
     • Verify submodule URL points to canonical repository and gitlink resolves to committed SHA-1.
  3. *Rule 67 Canonical Engineering Boundary Guard (`TST-STP-009.3`)*:
     • Execute `python3 tools/verify_requirement_governance.py` and verify exit code 0, confirming zero non-canonical entries in `docs/engineering/`.
  4. *Build Contract Suite Execution (`TST-STP-009.4`)*:
     • Execute `./gradlew testDebugUnitTest --tests "com.atrainingtracker.trainingtracker.build.*"` asserting 100% pass rate in CI.

### TST-STP-010: Project Risk Register, ASPICE MAN.5 & Dual-Ceremony Governance Contract Test [Verified]
- **Requirement(s)**: `REQ-STP-010`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `docs/management/risk_register.md`, `.agents/skills/sprint-planner/SKILL.md`, `ReleaseCiAndLintConfigContractTest.kt`
- **Jira**: `ATT-6151`, `ATT-8167`
- **Test Description**:
  1. *Risk Register Documentation & ASPICE 4.0 MAN.5 Structure Audit (`TST-STP-010.1`)*:
     • Verify existence of `docs/management/risk_register.md`.
     • Assert presence of mandatory sections: ASPICE 4.0 `MAN.5` (BP1–BP6), legacy `MAN.3.BP5` reference, Scoring Rubric ($P \times I$), Exposure Thresholds (Low/Medium/High), and Registered Risks Table.
     • Assert presence of all registered risks: `RISK-001` through `RISK-011` (covering technical, platform, data, security, and process risks).
     • Assert all High-exposure risks ($E \ge 15$, including `RISK-001` and `RISK-002`) link to active/completed mitigation tickets (`ATT-6148`, `ATT-6150`).
     • Assert `RISK-003` references concrete backlog maintenance without unlinked placeholders, and `ATT-7902` is properly framed as tests-only scaffolding.
     • Assert Sprint Review Log contains continuous historical baseline entries including `2026-46.6 (Close)` SKIPPED review documentation.
  2. *Dual-Ceremony Sprint Governance Integration Audit (`TST-STP-010.2`)*:
     • Inspect `.agents/skills/sprint-planner/SKILL.md`.
     • Verify Ceremony 1 includes an explicit Sprint-Start risk register review checkpoint.
     • Verify Ceremony 2 includes an explicit Sprint-Close risk register review checkpoint mandating either a delta update or an explicit 'No Change / Risks Monitored & Stable' entry.
  3. *Rule 67 Canonical Engineering Boundary Guard (`TST-STP-010.3`)*:
     • Execute `python3 tools/verify_requirement_governance.py` and verify exit code 0, confirming zero non-canonical entries in `docs/engineering/`.
  4. *Build Contract Suite Execution (`TST-STP-010.4`)*:
     • Execute `./gradlew testDebugUnitTest --tests "com.atrainingtracker.trainingtracker.build.ReleaseCiAndLintConfigContractTest.testProjectRiskRegister_existsAndHighExposureMitigated"` asserting 100% pass rate in CI.
  5. *Weekly Re-Scoring & Human Ownership Verification (`TST-STP-010.5`, [Verified] ATT-9524)*:
     • Inspect `docs/management/risk_register.md` confirming `RISK-001`..`RISK-012` are re-scored against live Jira statuses, all 12 rows name `Rainer Blind (PO)` as owner, every remaining `E >= 15` risk (`RISK-012`) links to open Jira tickets (`ATT-9526`, `ATT-8883`), weekly re-scoring is codified in §1/§3, and `ReleaseCiAndLintConfigContractTest.testProjectRiskRegister_existsAndHighExposureMitigated` + `verify_requirement_governance.py` pass 100%.

### TST-STP-011: Risk Register Mitigation Citation Integrity & Anti-Regression Contract Test [Verified]
- **Requirement(s)**: `REQ-STP-011`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `docs/management/risk_register.md`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ReleaseCiAndLintConfigContractTest.kt`
- **Jira**: `ATT-8586`
- **Localization Parity**: N/A - no UI strings
- **Test Description**:
  1. *RISK-003 Mitigation Citation Inspection (`TST-STP-011.1`)*:
     • Inspect `docs/management/risk_register.md` (`RISK-003` row) and confirm `ATT-8084` is removed and replaced with `Continuous Target SDK Maintenance (Rule 29 & ManifestSecurityContractTest)`.
     • Confirm `Last Review Date` / `Sprint Review Log` reflects the update without altering historical `2026-46.1` or `2026-46.6` `SKIPPED` entries.
  2. *RISK-001..011 Mitigation Ticket Audit (`TST-STP-011.2`)*:
     • Verify all `Mitigation Ticket` keys across `RISK-001`..`RISK-011` resolve to authentic Jira issues and High-exposure risks ($E \ge 15$: `RISK-001`, `RISK-002`) remain linked to `ATT-6148`/`ATT-6152` and `ATT-6150`/`ATT-6141`.
  3. *Automated Anti-Regression Contract Execution (`TST-STP-011.3`)*:
     • Execute `./gradlew :app:testDebugUnitTest --tests "com.atrainingtracker.trainingtracker.build.ReleaseCiAndLintConfigContractTest.testProjectRiskRegister_existsAndHighExposureMitigated"` and assert `testProjectRiskRegister_existsAndHighExposureMitigated` passes, including the `!riskContent.contains("ATT-8084")` guard and all `REQ-STP-010` assertions.
  4. *Governance Parity Check (`TST-STP-011.4`)*:
     • Execute `python3 tools/verify_requirement_governance.py` and verify exit code `0`.

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.0` | 2026-11-17 | AI Agent (`ATT-8164`) | `ATT-8164` | Added standardized `DOC-TST-STP` work-product control header and Change History. |
| `1.0.1` | 2026-11-30 | Lane 3 Author (`ATT-9524`, `--as agent1`) | `ATT-9524` | Added `TST-STP-010.5` (`ATT-9524` / Finding C-10): verification of weekly live-Jira re-scoring, `Rainer Blind (PO)` ownership across `RISK-001`..`RISK-012`, and `ReleaseCiAndLintConfigContractTest` compatibility. |
| `1.0.2` | 2026-12-31 | Interactive PO Session (`ATT-10554`, Rainer Blind) | `ATT-10554` | Updated `TST-STP-002`..`TST-STP-004` for trademark-free physiology, `<br>` HTML newline preservation, DE-only `Made in Germany`, and the 8-card EN/DE panoramic screenshot showcase (`01_control_tracking.png`..`08_periods_analytics.png`). |
