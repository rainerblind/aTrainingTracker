# Stage 5 Walkthrough — ATT-10167

**Ticket**: `ATT-10167` (`3 SP`, `Verbesserung`, `tier-a`) | **Epic**: `ATT-281` | **Target Release**: `V5.0.0` | **Sprint**: `2026-12-07_02_Spät` (carryover from `2026-12-07_01_Früh`) | **Branch**: `feature/ATT-10167` | **Date**: 2026-12-07  
**Traceability**: `[Verified]` `REQ-PRI-008` <-> `TST-PRI-007` (`.1`–`.2`); `[Verified]` `REQ-SET-100` (`REQ-SET-100.2`) <-> `TST-SET-100` (`.1`–`.5`)  
**Evidence Bundle**: [evidence_summary.json](../test_evidence/tickets/ATT-10167/evidence_summary.json) | **Screenshots**: [EN Rationale](../test_evidence/tickets/ATT-10167/screenshots/att10167_en_rationale.png), [DE Rationale](../test_evidence/tickets/ATT-10167/screenshots/att10167_de_rationale.png)

## 1. Summary of Changes
1. **V5.0.0 `privacy.md` Audit & Completeness (`REQ-PRI-008.1`)**: Updated [privacy.md](../../../privacy.md) (`91` lines) with all 12 declared Health Connect permissions (`9 WRITE_*`, `3 READ_*`), write/read purpose mapping, local-only guarantees, Google's verbatim Limited Use statement, optional Google Play Billing Supporter tiers (removing stale sole *"at no cost"* wording), Strava, Dropbox, Google Drive (`drive.file`), Google Play Services, standalone Firebase Crashlytics (explicitly zero `firebase-analytics`, `AD_ID`, or AdServices tracking), Open-Meteo & AWS Terrain Tiles (`skadi`), Mapsforge/Freizeitkarte offline maps, and zero-permission System Photo Picker local workout photos.
2. **9-Locale `url_privacy` Master Unification (`REQ-PRI-008.2`)**: Updated `url_privacy` in [values/strings.xml](../../../app/src/main/res/values/strings.xml) from `blob/develop/privacy.md` to `https://github.com/rainerblind/aTrainingTracker/blob/master/privacy.md`, unifying all 9 locales with zero residual `develop` links.
3. **Non-Overlapping Manifest Aliases & Cold/Warm Rationale Sheet (`REQ-SET-100.2`)**:
   - Split duplicate `<intent-filter>`s in [AndroidManifest.xml](../../../app/src/main/AndroidManifest.xml) (preserving 8 `<activity-alias>` entries): `.trainingtracker.HealthConnectRationaleActivity` strictly handles `androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE` (without `START_VIEW_PERMISSION_USAGE` for Android 13 safety); `ViewPermissionUsageActivity` strictly handles `android.intent.action.VIEW_PERMISSION_USAGE` + `android.intent.category.HEALTH_PERMISSIONS` guarded by `android.permission.START_VIEW_PERMISSION_USAGE` (Android 14+).
   - Added [HealthConnectRationaleSheet.kt](../../../app/src/main/java/com/atrainingtracker/trainingtracker/ui/settings/healthconnect/HealthConnectRationaleSheet.kt) (`196/220` LoC) using `AppModalBottomSheet`, `ic_health_connect` icon, `Rule 73` stacked full-width `Open Privacy Policy` (`ACTION_VIEW` wrapped in `try/catch` + `NEW_TASK` guard) & `Close` actions, Light/Dark `@Preview`s, and 9 localized keys across all 9 `values*/strings_health_connect.xml` files (`0` inline emojis).
   - Wired cold `onCreate`, warm `onNewIntent`, intent consumption, and `saveUiInstanceState`/`restoreSavedInstanceState` rotation survival in [MainActivityWithNavigation.kt](../../../app/src/main/java/com/atrainingtracker/trainingtracker/activities/MainActivityWithNavigation.kt) (`1,333/1,500` LoC), mounted as a non-unmounting sibling overlay (`Rule 47`) in [ATrainingTrackerApp.kt](../../../app/src/main/java/com/atrainingtracker/trainingtracker/ui/navigation/ATrainingTrackerApp.kt) (`1,175/1,500` LoC).

## 2. Verification Evidence (Tier-1 Targeted + Live Emulator + Auto Gate)
* **Tier-1 Targeted Unit, Contract & Behavioral Compose UI Suites (`61/61 PASS`, `0` fail, `0` err, `0` skip, `0` new compiler warnings)**:

| Test Suite | Result | Verified Scope |
| :--- | :---: | :--- |
| `PrivacyPolicyAndUrlContractTest` | **3/3 PASS** | `TST-PRI-007.1`, `.2`: 12 manifest HC perms, verbatim Limited Use, V5.0.0 services/billing, 9/9 `url_privacy` `master` XML DOM |
| `HealthConnectAvailabilityTest` | **4/4 PASS** | `TST-SET-100.1`, `.2`: SDK status, 12 HC manifest permissions, split non-overlapping alias filters & permission guard |
| `MainActivityIntentLifecycleTest` | **14/14 PASS** | `TST-SET-100.4`: cold/warm HC rationale intents, bare `VIEW_PERMISSION_USAGE` & `ACTION_MAIN` rejection, action/category consumption, save/restore round-trip |
| `HealthConnectRationaleSheetTest` (`createComposeRule()`) | **4/4 PASS** | `TST-SET-100.4`: Behavioral Compose UI (`GraphicsMode.NATIVE`) in `en` & `de-rDE-w360dp`, CTA `ACTION_VIEW` `url_privacy` + `ActivityNotFoundException` resilience, dismiss callback |
| `TranslationParityTest` | **12/12 PASS** | `TST-SET-100.5`: 9/9 locale parity across `strings.xml` & `strings_health_connect.xml`, `0` missing keys, `0` inline emojis |
| `ArchitectureConformanceContractTest` & `ManifestAndBuildConfigContractTest` | **24/24 PASS** | `TST-SET-100.2`: exact 8 `<activity-alias>` count, LoC ceilings (`<= 1,500`), manifest & BuildConfig contracts |

* **Live `emulator-5554` (`Pixel_8_Android_15`) Verification & 4-Point Visual Self-Inspection (`Rule 8.5`, `Rule 9.3`)**:
  - Deployed debug APK (`./gradlew :app:installDebug`) inside `agent_emulator.py exec --ensure`.
  - Verified cold launch via `HealthConnectRationaleActivity` (`ACTION_SHOW_PERMISSIONS_RATIONALE`) in `en-US` & `de-DE`, deterministic `Close` dismissal via `uiautomator dump` bounds `(540, 2179)`, `START_VIEW_PERMISSION_USAGE` enforcement on `ViewPermissionUsageActivity`, warm `onNewIntent` delivery of `VIEW_PERMISSION_USAGE + HEALTH_PERMISSIONS` to `MainActivityWithNavigation`, and `CRASH_LOGCAT_COUNT=0`.
  - Inspected both distinct PNG screenshots via `read_file`: (1) crisp drag handle, `ic_health_connect`, `navigationBarsPadding()`, and preserved host screen underneath; (2) accurate M3 Dark tokens with zero artifacts; (3) zero mid-word wraps, single-character orphan breaks, clipping, or ellipsizing across EN and DE (`Datenschutzerklärung öffnen` / `Schließen` fit single-line cleanly); (4) generous full-width stacked touch targets clearing the Android nav bar.
* **Living Docs & Automated Gate**: Promoted `REQ-PRI-008`, `REQ-SET-100`, `TST-PRI-007`, `TST-SET-100` to `[Verified]`; synced indexes via `verify_requirement_governance.py --sync-indexes` (`exit 0`); generated SHA-256 evidence bundle via `auto_gate.py --ticket ATT-10167 --tier tier-a --write-bundle --advance-jira`.

## 3. Acceptance Criteria Sign-Off
* **AC-1 (Complete & Truthful V5.0.0 `privacy.md`)**: **PASS** (`TST-PRI-007.1`).
* **AC-2 (Consistent `master` `url_privacy` Across 9 Locales)**: **PASS** (`TST-PRI-007.2`, `TranslationParityTest`).
* **AC-3 (Health Connect Rationale Cold/Warm Intent & 9-Locale M3 Sheet)**: **PASS** (`TST-SET-100.2`, `.4`, `.5`, live `emulator-5554` EN + DE).
