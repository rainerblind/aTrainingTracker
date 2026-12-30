---
name: release-manager
description: Orchestrates the production release lifecycle based on GitFlow, ATT-170, and ATT-1191. Handles release branch creation, version bumping, signed APK/AAB builds via Gradle, Play Store preparation, GitFlow finish, branch pushes, version incrementation, and continuous Jira release ticket checklist maintenance and audit commenting.
---

# Skill: release-manager

## Overview
This skill governs the end-to-end production release process for aTrainingTracker. It standardizes the workflow defined in template ticket **ATT-170**, active release tickets (e.g. **ATT-1191**), and ASPICE CL2 release governance requirements (**REQ-PRO-072**).

The lifecycle bridges GitFlow branch management, Gradle build automation, signed artifact verification, mandatory software integration (`INT-SWE-01..08`, `AppSmokeAndroidTest.kt`) and hardware-in-the-loop system verification evidence gating under `docs/releases/<tag>/` (**ASPICE SWE.5, SWE.6 & SYS.5**), Google Play Store distribution, real-time Jira release ticket checklist maintenance, structured audit commenting, and version incrementation for the next development cycle.

---

## Jira Release Ticket Governance: Real-Time Checklist & Audit Comments

A central mandate of this skill is that **the release ticket in Jira must always reflect the exact live state of the release**:

### 1. Checklist Maintenance in Ticket Description
The release ticket description follows the canonical 10-step checklist from ATT-170. Whenever an agent completes one or more steps, the agent **MUST immediately update the ticket description** in Jira, prepending completed items with the Jira green checkmark `(/)`:

```markdown
* (/) Gitflow: new Release
* (/) Gradle: Version: Remove -dev
* (/) Build: Signed APK
* (/) Build: Signed APP Bundle
* (/) Jira: Finish Release & Create new one
* (/) Play Store: Upload as Testing
* Gitflow: Finish Release
* Git: Push Develop & Master
* GitHub: Create new Release
* Gradle: Increment Version; add -dev to name
```

Update command:
```bash
python3 tools/jira_util.py update-desc <RELEASE_TICKET_KEY> "<UPDATED_CHECKLIST>"
```

### 2. Milestone Audit Comments
Whenever an agent executes release actions, the agent **MUST leave a structured progress comment** on the release ticket documenting:
* Executed step names
* Git branch and commit SHAs
* Output artifact file paths, file sizes, and verification outputs (e.g. `apksigner` results)
* Any manual human actions required (e.g. Play Store upload, test flight)

Comment command:
```bash
python3 tools/jira_util.py comment <RELEASE_TICKET_KEY> "h4. Release Progress: Step X completed\n..."
```

---

## The 10-Step Release Checklist (ATT-170 Specification) & System Verification Gate

1. `Gitflow: new Release` (Start `release/V<versionName>__<versionCode>`)
2. `Gradle: Version: Remove -dev` (Set clean production `versionName`)
3. `Build: Signed Open Source APK` (`:app:assembleOpensourceRelease` -> `aTrainingTracker-v<versionName>-opensource.apk` + `.sha256` for GitHub Releases)
4. `Build: Signed Play APP Bundle` (`:app:bundlePlayRelease` -> `app-play-release.aab` + `mapping.txt` for Google Play)
* **[MANDATORY SYSTEM & GOVERNANCE EVIDENCE GATES - ASPICE SYS.5 & SWE.2/SWE.3/SWE.5/SWE.6/SUP.1]**: `develop` is an **unreleased integration baseline** (holding Stage-6-verified `Final Review (Human)` commits for PO testing), whereas `release/*` and `V*` release tags may **only** contain human-accepted (`Erledigt`) product tickets (`REQ-PRO-142.1`). Release branch initiation (Step 1) and production release tag creation (Step 7) / Play Store distribution (Step 6) are **STRICTLY BLOCKED** if any product ticket in the release range is not `Erledigt` (`check-release-acceptance`), if mandatory weekly 4-pillar governance/verification gates are overdue (`is_weekly_review_overdue()`, `is_weekly_aspice_audit_overdue()`, `is_weekly_emulator_sweep_overdue()`, or `is_weekly_full_test_suite_overdue()`), or unless verified software and hardware-in-the-loop system evidence artifacts pass all criteria:
  - Automated Unit & Software Integration: `./gradlew :app:testDebugUnitTest` (including `INT-SWE-01..08`) + CI `AppSmokeAndroidTest.kt`
  - SYS.5: `docs/releases/<tag>/sys_verification_record.md` (per `docs/system/sys_verification_protocol.md`)
  - Verification Summary: `docs/releases/<tag>/verification_summary.md` (from `tools/generate_release_verification_summary.py`)
  - Release Plan & Governance: `docs/management/release_plan.md` exit criteria verified and `FixVersion` stamped on all completed parent issues per Core Rule 8.3 (`REQ-PRO-097`)
  - *(Note: `device_testing/run_simulator_self_tests.py` runs optional pure-Python developer simulator self-tests only — NOT an Android integration test or release gate per `REQ-PRO-112`.)*
5. `Jira: Finish Release & Create new one` (Release current version, create next FixVersion)
6. `Play Store: Upload as Testing` (Upload `.aab` to Internal/Closed Testing track — blocked if system evidence missing/failing)
7. `Gitflow: Finish Release` (Merge into `master` with tags, merge back into `develop` — tag creation blocked if system evidence missing/failing)
8. `Git: Push Develop & Master` (`git push origin master develop --tags`)
9. `GitHub: Create new Release` (Create GitHub release and attach `.apk`)
10. `Gradle: Increment Version; add -dev to name` (Bump `versionName` to `<next>-dev` & `versionCode` on `develop`)

---

## Detailed Step-by-Step Procedure

### Phase 1: Preparation & GitFlow Initiation

1. **Select PO-Accepted Candidate `<TARGET_REF>` Without Freezing `develop` (`REQ-PRO-163.1` / `ATT-10381`)**:
   Under continuous 3-`Schicht` autonomous delivery, `develop` `HEAD` continuously receives Stage-6-verified `Final Review (Human)` commits every 7–10 h. You do **NOT** need to halt `Schichten` on `develop`: pick an explicit PO-accepted candidate `<TARGET_REF>` (e.g. a signed weekly PO baseline tag or closed `sprint/<SCHICHT>` tag where every product commit in `<LAST_RELEASE_TAG>..<TARGET_REF>` is `Erledigt`), defaulting to `develop` `HEAD` only when `develop` itself is 100% `Erledigt`:
   ```bash
   git fetch origin
   TARGET_REF="<PO_ACCEPTED_TAG_OR_SHA>"   # e.g. weekly PO baseline tag or closed sprint/<SCHICHT>
   ```

   * **Mandatory Non-Waivable Human-Acceptance Release Gate (`REQ-PRO-142.1`, `REQ-PRO-163.1`)**:
     Every product ticket merged inside `<LAST_RELEASE_TAG>..<TARGET_REF>` (excluding ceremony `Review & Retro` / `Wochen Review & Retro` tickets) **MUST** be in terminal human-accepted Jira status **`Erledigt`** (strictly non-waivable):
     ```bash
     python3 tools/jira_util.py check-release-acceptance --to-ref "${TARGET_REF}"
     # (Or explicitly: python3 tools/baseline_manager.py check-release-acceptance --from-ref <LAST_RELEASE_TAG> --to-ref "${TARGET_REF}")
     ```
     If any product ticket *inside* `<LAST_RELEASE_TAG>..<TARGET_REF>` is not `Erledigt`, release branch creation and approval are **STRICTLY BLOCKED**.

   * **SPL.2 Management Release Approval & Waivable Residual-Risk Cut-Off Gate (`REQ-PRO-163`, `ATT-10381`)**:
     Inspect hard gates (`check-release-acceptance`, candidate-SHA `verify_requirement_governance.py`, `SYS.5`, `verification_summary.md`), open unmerged tickets across `447`/`453`/`454`/Active `Schicht`/Backlog > `ATT-5314`, and weekly 4-pillar currency (`is_weekly_review_overdue()`, `is_weekly_aspice_audit_overdue()`, `is_weekly_emulator_sweep_overdue()`, `is_weekly_full_test_suite_overdue()` — `< 3` d Code Reviews, `< 5` d ASPICE Audits / Emulator Sweeps / Full Test Suites):
     ```bash
     python3 tools/baseline_manager.py prepare-release-approval \
       --release "V${VERSION_NAME}__${VERSION_CODE}" --target-ref "${TARGET_REF}" --cutline-key ATT-5314
     ```
     If open unmerged backlog items (e.g. in `447` or above `ATT-5314`) or overdue weekly timers exist, they may ONLY be waived by an explicit signed PO **Management Release Approval** (leaving `Vom PO Freigegeben` `447` 100% untouched for ongoing `Schichten` on `develop` and advancing `ATT-5314` cleanly):
     ```bash
     python3 tools/baseline_manager.py record-release-approval \
       --release "V${VERSION_NAME}__${VERSION_CODE}" --target-ref "${TARGET_REF}" \
       --approver "Rainer Blind (PO)" --decision APPROVED --rationale "<SIGNED_PO_RATIONALE>" \
       --release-ticket ATT-5314 --advance-cutline ATT-5314
     ```
     *(Hard non-waivable invariants — `Erledigt`-only commits inside `<TARGET_REF>`, candidate-SHA governance parity, and prior to Phase 3/4 tagging `SYS.5` + `verification_summary.md` via `--require-sys5 --require-verification-summary` — can NEVER be waived.)*

2. **Inspect Current Version in `app/build.gradle`**:
   Read `versionName` and `versionCode` from the `defaultConfig` block in `app/build.gradle`:
   * Example: `versionName = "4.9.38-dev"`, `versionCode = 262`.
   * Target production version: `VERSION_NAME="4.9.38"`
   * Target version code: `VERSION_CODE=262`
   * Release tag name: `RELEASE_TAG="V4.9.38__262"`

3. **Start Release Branch From Candidate `<TARGET_REF>`**:
   ```bash
   git checkout -b "release/V${VERSION_NAME}__${VERSION_CODE}" "${TARGET_REF}"
   # (Or `git flow release start V${VERSION_NAME}__${VERSION_CODE} "${TARGET_REF}"`)
   ```
   *Result*: Switches to new branch `release/V<versionName>__<versionCode>` anchored on `${TARGET_REF}` without pausing `develop`.

4. **Update `app/build.gradle` to Production Version**:
   Remove the `-dev` suffix:
   ```groovy
   defaultConfig {
       minSdkVersion 26
       targetSdkVersion 37
       multiDexEnabled = true
       versionName = "4.9.38"
       versionCode = 262
   }
   ```

5. **Commit Version Update on Release Branch**:
   ```bash
   git add app/build.gradle
   git commit -m "Release: Update version to ${VERSION_NAME}"
   ```

6. **Update Jira Release Ticket**:
   * Mark steps 1 and 2 as completed `(/)` in description.
   * Post audit comment:
     ```bash
     python3 tools/jira_util.py comment <KEY> "h4. Release Branch Initialized\n* Branch: release/V${VERSION_NAME}__${VERSION_CODE}\n* Commit: $(git rev-parse --short HEAD)\n* Production Version: ${VERSION_NAME} (code: ${VERSION_CODE})"
     ```

---

### Phase 2: Building & Verifying Signed Release Artifacts

1. **Keystore Configuration & Verification (REQ-STP-008)**:
   Workspace `release.properties` must contain strictly non-secret keys (must be ignored by `.gitignore`):
   ```properties
   keyStore=/home/rainer/Dropbox/workspace/keystore
   keyAlias=atrainingtracker
   ```
   Signing passwords are resolved via the prioritized provider chain (never stored in workspace `release.properties`):
   - **Tier 1 (Env Vars)**: `KEYSTORE_PASSWORD` and `KEY_ALIAS_PASSWORD`
   - **Tier 2 (OS Keyring)**:
     ```bash
     secret-tool store --label="aTrainingTracker Keystore Password" service atrainingtracker account keyStorePassword
     secret-tool store --label="aTrainingTracker Key Alias Password" service atrainingtracker account keyAliasPassword
     ```
   - **Tier 3 (User Config)**: `~/.config/atrainingtracker/release.properties` (`chmod 600`):
     ```properties
     keyStorePassword=...
     keyAliasPassword=...
     ```
   *Security Invariant*: Never store or commit passwords in the workspace working tree.

2. **Compile & Verify Dual Release Artifacts (`playRelease` AAB + `opensourceRelease` APK)**:
   Run the flavor-qualified dual release staging tool (or run `./gradlew :app:bundlePlayRelease :app:assembleOpensourceRelease` directly):
   ```bash
   python3 tools/baseline_manager.py stage-release-artifacts \
     --version "${VERSION_NAME}" --tag "${RELEASE_TAG}" --json
   ```
   *(Direct Gradle invocation: `./gradlew :app:bundlePlayRelease :app:assembleOpensourceRelease`.)*

3. **Verify Generated Artifacts**:
   * **Google Play App Bundle (`playRelease` `.aab` + R8 `mapping.txt`)**: `app/build/outputs/bundle/playRelease/app-play-release.aab` (mirrored to `app/build/outputs/bundle/release/app-release.aab`) and `app/build/outputs/mapping/playRelease/mapping.txt`.
     Verify signing via jar signature:
     ```bash
     unzip -l app/build/outputs/bundle/playRelease/app-play-release.aab | grep -E "ATRAININ\.(RSA|SF)"
     ```
   * **GitHub Open Source APK (`opensourceRelease` `.apk` + `.sha256`)**: `app/build/outputs/apk/opensource/release/app-opensource-release.apk`, staged as `build-evidence/releases/${RELEASE_TAG}/aTrainingTracker-v${VERSION_NAME}-opensource.apk` + `.sha256`.
     Verify signature, `applicationId == com.atrainingtracker.opensource`, and `IS_OPEN_SOURCE_BUILD == true`:
     ```bash
     ~/Android/Sdk/build-tools/36.0.0/apksigner verify --verbose app/build/outputs/apk/opensource/release/app-opensource-release.apk
     ~/Android/Sdk/build-tools/36.0.0/aapt2 dump badging app/build/outputs/apk/opensource/release/app-opensource-release.apk | grep "package: name='com.atrainingtracker.opensource'"
     ```
     Ensure `Verified using v2 scheme: true` and `Number of signers: 1`.

4. **Update Jira Release Ticket**:
   * Mark steps 3 and 4 as completed `(/)` in description.
   * Post audit comment:
     ```bash
     python3 tools/jira_util.py comment <KEY> "h4. Dual-Flavor Signed Release Artifacts Generated\n* Play AAB (playRelease): app/build/outputs/bundle/playRelease/app-play-release.aab (ATRAININ.RSA/SF verified) + mapping.txt\n* GitHub Open Source APK (opensourceRelease): build-evidence/releases/${RELEASE_TAG}/aTrainingTracker-v${VERSION_NAME}-opensource.apk + .sha256 (apksigner v2 verified, applicationId=com.atrainingtracker.opensource, IS_OPEN_SOURCE_BUILD=true)"
     ```

---

### Phase 2.5: Mandatory System Verification Evidence Gate (ASPICE SYS.5, SWE.6, SUP.8, REQ-PRO-072, REQ-PRO-112)

Before proceeding to Jira release finalization, Play Store distribution, or GitFlow production release tag creation, the release manager **MUST verify and commit release verification evidence** under `docs/releases/<tag>/` (where `<tag>` is `V${VERSION_NAME}__${VERSION_CODE}` or `V${VERSION_NAME}`):

```
docs/releases/<tag>/
├── management_release_approval.md    # SPL.2 / REQ-PRO-163: Signed PO Management Release Approval & Deferred Known Issues
├── sys_verification_record.md        # SYS.5 Hardware-in-the-Loop System Verification Sign-Off
└── verification_summary.md           # SWE.6 BP5 / REQ-PRO-074 Release Verification Summary per Tag
```

#### 1. Optional Developer Simulator Self-Tests (Non-Gating)
Developer Python sensor simulators (`ble_hr_simulator.py`, `ble_power_simulator.py`, `ble_radar_simulator.py`, `fake_gps.py`, `replay_workout.py`) may be sanity-checked using:
```bash
python3 device_testing/run_simulator_self_tests.py --output /tmp/simulator_self_tests.json
```
*Scope Note*: This runner checks Python simulator tools only (zero Android APK/emulator execution) and is **NOT** a blocking release gate. Automated Android integration is verified via `INT-SWE-01..08` (`./gradlew :app:testDebugUnitTest`) and CI `AppSmokeAndroidTest.kt`.

#### 2. SYS.5: System Verification Protocol Sign-Off Verification
Verify that real-hardware system verification has been executed across the hardware reference matrix and target environmental scenarios per `docs/system/sys_verification_protocol.md`:
```bash
test -f docs/releases/V${VERSION_NAME}__${VERSION_CODE}/sys_verification_record.md
```
*Verification Checklist*:
* Document follows `docs/system/sys_verification_protocol.md` Section 6 template and `docs/releases/TEMPLATE.md`.
* All 8 system verification cases (`SYS-VRF-001` through `SYS-VRF-008`) are marked `PASS`.
* Objective criteria met: sample loss $\le 1.0\%$, RF reconnection latency $\le 10.0\text{ s}$, battery drain rate $\le 8.0\%/\text{hr}$, FIT/TCX integrity valid with zero CRC errors.
* Formal sign-off signatures and approval dates from System Verification Engineer and Quality Gatekeeper are present.

#### 3. Release Verification Summary Generation & Test Evidence (ASPICE SWE.6 BP5, REQ-PRO-074, REQ-PRO-100)
Generate the consolidated release verification summary markdown document aggregating unit/integration tests, traceability coverage, and SYS.5 verification results, verify the release gate (`--check-release-gate`), and export persistent test & coverage evidence:
```bash
python3 tools/generate_release_verification_summary.py --tag V${VERSION_NAME}__${VERSION_CODE}
python3 tools/generate_release_verification_summary.py --tag V${VERSION_NAME}__${VERSION_CODE} --check-release-gate
python3 tools/jira_util.py export-test-evidence --release V${VERSION_NAME}__${VERSION_CODE}
python3 tools/verify_requirement_governance.py --check-test-evidence V${VERSION_NAME}__${VERSION_CODE}
```
*Verification Checklist*:
* Output file `docs/releases/V${VERSION_NAME}/verification_summary.md` (or `docs/releases/V${VERSION_NAME}__${VERSION_CODE}/verification_summary.md`) generated and committed.
* Test evidence files `docs/engineering/test_evidence/V${VERSION_NAME}__${VERSION_CODE}.md` and `.json` generated.
* `--check-release-gate` exits `0`: overall status is `PASS (READY FOR RELEASE)` with zero open deviations under `Deviations Requiring Human Approval`, OR every deviation item is explicitly checked `[x]` with completed Section 7 human Quality Gatekeeper + second approver sign-offs.
* Link to versioned JUnit archive `build-evidence/junit-test-results-<tag>.zip` verified.

#### 4. Blocking Gate Enforcement (REQ-PRO-072.2, REQ-PRO-074.5)
> [!CAUTION]
> **TAGGING & DISTRIBUTION BLOCKED ON MISSING/FAILING SYSTEM EVIDENCE**:
> Creating the production release tag (`V${VERSION_NAME}__${VERSION_CODE}` in Phase 4 `git flow release finish`) and uploading artifacts to the Google Play Store (Phase 3) are **STRICTLY BLOCKED** if:
> 1. `docs/releases/<tag>/sys_verification_record.md` is missing, incomplete, or contains `REVISION` / `FAIL` verdicts.
> 2. `docs/releases/<tag>/verification_summary.md` is missing or fails `tools/generate_release_verification_summary.py --tag <tag> --check-release-gate` (not `PASS` and lacking explicit human-signed deviation approval).
>
> If either check fails, the release manager MUST halt the release immediately and post a blocking issue comment on the Jira release ticket.

#### 5. Update Jira Release Ticket:
Post audit comment documenting verified system evidence:
```bash
python3 tools/jira_util.py comment <KEY> "h4. Mandatory System Verification Evidence Verified (ASPICE SYS.5 & SWE.6)\n* SYS.5 Verification Protocol: docs/releases/V${VERSION_NAME}__${VERSION_CODE}/sys_verification_record.md (8/8 PASS, QA Signed-off)\n* Verification Summary: docs/releases/V${VERSION_NAME}__${VERSION_CODE}/verification_summary.md (PASS)\n* Production release tag creation APPROVED."
```

---

### Phase 3: Human Gate – Testing & Play Store Distribution

1. **Jira Release Lifecycle**:
   * Inspect existing Jira project versions:
     ```bash
     python3 tools/jira_util.py versions
     ```
   * Mark current release version (e.g. `V4.9.38`) as **Released** in Jira.
   * Create next FixVersion (e.g. `V4.9.39`) for upcoming sprint cycles.
   * Mark step 5 as completed `(/)` in description.

2. **Google Play Console Upload**:
   * The human user (or CI) uploads `app/build/outputs/bundle/playRelease/app-play-release.aab` (staged at `build-evidence/releases/${RELEASE_TAG}/app-play-release.aab`) and `mapping.txt` to the **Google Play Console**.
   * Deploy to **Internal Testing** or **Closed Testing** track.
   * Human verifies the build on target physical test devices.
   * Mark step 6 as completed `(/)` in description.
   * Post audit comment:
     ```bash
     python3 tools/jira_util.py comment <KEY> "h4. Play Store Upload Complete\n* Track: Internal / Closed Testing\n* Artifact: app-play-release.aab (V${VERSION_NAME})\n* Awaiting human verification on test devices."
     ```

---

### Phase 4: GitFlow Finalization & Branch Synchronization

1. **Pre-Tagging System Evidence, SPL.2 Approval & Human-Acceptance Verification**:
   Verify that every product ticket in `<LAST_RELEASE_TAG>..HEAD` is human-accepted (`Erledigt`), that SYS.5 verification evidence and `verification_summary.md` pass `--check-release-gate`, and that final SPL.2 Management Release Approval (`--require-sys5 --require-verification-summary`) is recorded in `docs/releases/<dossier_tag>/management_release_approval.md` before allowing production release tags:
   ```bash
   python3 tools/jira_util.py check-release-acceptance --to-ref HEAD
   if [ ! -f "docs/releases/V${VERSION_NAME}/sys_verification_record.md" ] && [ ! -f "docs/releases/V${VERSION_NAME}__${VERSION_CODE}/sys_verification_record.md" ]; then
       echo "FATAL: Production release tag creation BLOCKED. Missing mandatory SYS.5 verification record (REQ-PRO-072)." >&2
       exit 1
   fi
   python3 tools/generate_release_verification_summary.py --tag "V${VERSION_NAME}__${VERSION_CODE}" --check-release-gate
   ```

2. **Finish GitFlow Release**:
   Once the build is approved and system evidence is verified, first confirm neither release tag (`V${VERSION_NAME}__${VERSION_CODE}` nor `V${VERSION_NAME}`) already exists (immutable tag invariant — `REQ-PRO-119.1`), then finish the release branch:
   ```bash
   if git rev-parse -q --verify "refs/tags/V${VERSION_NAME}__${VERSION_CODE}" >/dev/null || git rev-parse -q --verify "refs/tags/V${VERSION_NAME}" >/dev/null; then
       echo "FATAL: Release tag already exists. Overwriting immutable baseline tags is prohibited (REQ-PRO-119.1)." >&2
       exit 1
   fi
   git flow release finish -m "Release V${VERSION_NAME}__${VERSION_CODE}" V${VERSION_NAME}__${VERSION_CODE}
   ```
   *Actions performed by git-flow*:
   * Merges `release/V...` into `master` (`--no-ff`).
   * Creates annotated tag `V${VERSION_NAME}__${VERSION_CODE}` on `master`.
   * Merges `release/V...` back into `develop` (`--no-ff`).
   * Deletes local branch `release/V...`.

3. **Add Clean Major Tag & Generate Baseline Content Manifest (Repository Invariant)**:
   Historically, the repository tags both `V<Version>__<Code>` and clean `V<Version>` on the release commit. Create the clean annotated tag via `tools/baseline_manager.py` (refusing overwrites/collisions) and emit `docs/releases/V${VERSION_NAME}/manifest.md` (`REQ-PRO-119.2`):
   ```bash
   git checkout master
   python3 tools/baseline_manager.py tag "V${VERSION_NAME}" --target HEAD -m "Release V${VERSION_NAME}"
   python3 tools/baseline_manager.py manifest "V${VERSION_NAME}" --target "V${VERSION_NAME}"
   git add "docs/releases/V${VERSION_NAME}/manifest.md" && git commit -m "chore(release): record baseline manifest for V${VERSION_NAME}"
   ```

4. **Push Master, Develop, and Tags to Remote**:
   ```bash
   git push origin master develop --tags
   ```

5. **Update Jira Release Ticket**:
   * Mark steps 7 and 8 as completed `(/)` in description.
   * Post audit comment:
     ```bash
     python3 tools/jira_util.py comment <KEY> "h4. GitFlow Release Finalized & Pushed\n* Master Commit: $(git rev-parse --short master)\n* Tags: V${VERSION_NAME}__${VERSION_CODE}, V${VERSION_NAME}\n* Branches pushed: master, develop, --tags"
     ```

---

### Phase 5: GitHub Release & Next Development Cycle

1. **GitHub Release**:
   * Open GitHub repository release page (`https://github.com/rainerblind/aTrainingTracker/releases/new`).
   * Select tag `V${VERSION_NAME}__${VERSION_CODE}`.
   * Title: `Release V${VERSION_NAME}`.
   * Attach `build-evidence/releases/${RELEASE_TAG}/aTrainingTracker-v${VERSION_NAME}-opensource.apk` and `aTrainingTracker-v${VERSION_NAME}-opensource.apk.sha256` (`opensourceRelease` flavor) for direct download.
   * Add release notes summarizing completed sprint features and bug fixes.
   * Mark step 9 as completed `(/)` in description.

2. **Increment Version on develop**:
   Switch to `develop` and increment for the next sprint cycle:
   ```bash
   git checkout develop
   ```
   In `app/build.gradle`:
   ```groovy
   defaultConfig {
       minSdkVersion 26
       targetSdkVersion 37
       multiDexEnabled = true
       versionName = "4.9.39-dev"  // Next minor/patch version with -dev
       versionCode = 263           // Next sequential build integer
   }
   ```
   Commit and push:
   ```bash
   git add app/build.gradle
   git commit -m "Release: Increment versions."
   git push origin develop
   ```

3. **Update & Close Jira Release Ticket**:
   * Mark step 10 as completed `(/)` in description.
   * Post final audit comment:
     ```bash
     python3 tools/jira_util.py comment <KEY> "h4. Release 4.9.38 Cycle Complete\n* Develop incremented to 4.9.39-dev (code 263)\n* All 10 release gates verified and completed."
     ```
   * Transition ticket to `Final Review (Human)` for human closure to `Erledigt`.

---

## Phase 6: Formal GitFlow Hotfix & Dual-Branch Protocol

When an emergency production regression or fatal crash occurs in a deployed release:
1. **Hotfix Branching**: Branch directly from `master` (or the affected release tag): `hotfix/V<VERSION>__<BUILD>`.
2. **Streamlined ASPICE Governance**: Hotfixes strictly execute Stages 1 through 5 (Analysis, Test-Spec, Impl-Plan, Implementation, Verification), producing targeted engineering deliverables in `docs/engineering/`.
3. **Dual GitFlow Integration**: Upon Gate 5 sign-off and production APK release, merge the hotfix back into `master` (with a version tag) and back-merge into `develop`.
4. **Active Sprint Rebase / Merge**: If an active sprint branch (`sprint/<ID>`) is in flight during the hotfix, immediately merge the hotfix changes into `sprint/<ID>` so in-flight sprint feature branches build upon the hotfix baseline.
5. **Dual Branch Cherry-Picking for In-Sprint Hotfixes**: When an in-sprint ticket has a `FixVersion` targeting an active hotfix release, backport/cherry-pick the verified code, resources, and deliverables onto the active hotfix branch immediately following Stage 5 verification on the sprint branch.

---

## Phase 7: Weekly PO-Approved Open Testing (Beta) Release Workflow (`develop` → `beta`, `REQ-PRO-144` / `ATT-9982` / `ATT-10162` Option A)

### Strict Governance Separation vs. Formal Production Releases
| Dimension | Weekly Open Testing (`develop` → `beta`, Option A) | Formal Production Release (`release/*` → `master`) |
| :--- | :--- | :--- |
| **Source Branch** | `develop` (unreleased integration baseline) | `release/V<ver>__<code>` → `master` |
| **PO Approval Gate** | Weekly ticket `Play Store Open Testing Release (<YYYY>-KW<ww>)` explicitly moved by PO from Product Backlog into `Vom PO Freigegeben` (`447`; no premature `human-execution` label so `pack-sprint` pulls it) | Every product ticket in range in terminal `Erledigt` (`check-release-acceptance`, `REQ-PRO-142.1`) + 4-pillar weekly currency + `SYS.5` `sys_verification_record.md` + `verification_summary.md` (`REQ-PRO-072`) |
| **Build & Handoff** | Local signed `:app:bundlePlayRelease` (`playRelease` AAB + `mapping.txt`) staged to `~/.cache/att_beta_bundles/<BETA_TAG_DIR>/` (`latest` symlink) + `route-po-action` to `Bereit für PO Abnahme` (`453`) for PO Play Console `beta` upload (extensible to local Play Developer API Option B) | Production (`playRelease` AAB + `opensourceRelease` APK) / Internal-to-Production per `ATT-170` |
| **Versioning & Tag** | Monotonic `versionCode` bump committed on local `develop`; `-PbetaVersionName=<base>-beta.<YYYY-MM-DD>` (keeps `-dev` on `develop`); immutable annotated `beta/<YYYY-MM-DD>_<SCHICHT_SLUG>` via `baseline_manager.py tag` | Clean `versionName` on `release/*`; dual `V<ver>__<code>` & `V<ver>` tags on `master` |

### Executing Schicht Agent Runbook (Option A — No `gh` CLI or GitHub Secrets)
1. **Stage Signed Beta Bundle & Tag Locally on Clean `develop`** (only after PO moved the weekly ticket into `Vom PO Freigegeben` `447` and `pack-sprint` pulled it):
   ```bash
   python3 tools/baseline_manager.py stage-beta-bundle \
     --schicht "<SCHICHT_NAME>" \
     --ticket "<TICKET_KEY>" \
     --json
   ```
   This verifies clean `develop` + `check_secrets_hygiene.py`, plans metadata (`beta-release-plan`), bumps `versionCode` in `app/build.gradle`, runs `./gradlew :app:bundlePlayRelease -PbetaVersionName=<BETA_VERSION_NAME>`, verifies `ATRAININ.(RSA|SF)` bundle signature on `app/build/outputs/bundle/playRelease/app-play-release.aab`, generates `<= 500`-char `whatsnew-en-US`, commits `<TICKET_KEY>: bump versionCode to <VC> for <BETA_TAG>`, creates annotated `beta/<YYYY-MM-DD>_<SCHICHT_SLUG>` tag on local `develop`, and archives `app-release.aab`, `mapping.txt`, `whatsnew-en-US`, and `beta_release_evidence.json` under `~/.cache/att_beta_bundles/` with atomic `latest` symlink.
2. **Post Structured Jira Handoff Comment**:
   Read `beta_release_evidence.json` (using `jira_handoff_comment` or formatting exact local paths `app-release.aab`/`mapping.txt`, `versionName`/`versionCode`, `beta_tag`, Play Store release name, and copy-pasteable What's New text) and post onto `<TICKET_KEY>`:
   ```bash
   python3 tools/jira_util.py --as agent1 comment <TICKET_KEY> "<structured handoff comment>"
   ```
3. **Route to `Bereit für PO Abnahme` (`453`) for Manual PO Upload**:
   ```bash
   python3 tools/jira_util.py --as coordinator route-po-action <TICKET_KEY>
   ```
   This applies `human-execution`, assigns `human`, and places the ticket in `Bereit für PO Abnahme` (`453`) so the PO can drag-and-drop `app-release.aab` + `mapping.txt` into Google Play Console (**Testing → Open testing**, never touching `production` or global Store Listing).
4. **Future Option B Extensibility**: Once a local Play Developer API credential (`0600`) is desired, an optional local upload step can plug cleanly onto `~/.cache/att_beta_bundles/latest/` without changing Jira ticket lifecycle or local signing (`docs/ci-secrets.md`).

