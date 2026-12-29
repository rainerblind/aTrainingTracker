# Stage 2: Requirement & Test Specification - ATT-10167: V5.0.0 Privacy Policy, `url_privacy` Unification & Health Connect Rationale Sheet

**Ticket**: `ATT-10167` (`3 SP`, `Verbesserung`, `tier-a`) | **Parent Epic**: `ATT-281` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-07_01_Früh` | **Branch**: `feature/ATT-10167` (base `b5c97905`)  
**Requirements**: `REQ-PRI-008`, `REQ-SET-100` (`REQ-SET-100.2`) | **Test Specs**: `TST-PRI-007`, `TST-SET-100` (`TST-SET-100.2`, `.4`, `.5`) | **Author**: `agent1` | **Date**: 2026-12-07

---

## 1. Requirement Specification Delta (`[Planned]`)

### 1.1 Attributes & 9-Language Localization Parity
* **Priority**: Critical (`REQ-PRI-008`, `REQ-SET-100`) | **Type**: Functional & Non-Functional | **Verification Method**: Unit, Integration, On-Device Manual
* **System Requirement(s)**: Aligns with `SYSREQ-DEX-006` (Health Connect consent gating) & `SYS-IF-05` (no `docs/system/` change required; `PRI`/`SET` are not `SYSTEM_REFINED_PREFIXES`).
* **9-Language Localization Parity (`values`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`)**:
  - Update `url_privacy` in `values/strings.xml` from `.../blob/develop/privacy.md` to `https://github.com/rainerblind/aTrainingTracker/blob/master/privacy.md` (matching all 8 translated locales).
  - Add 9 rationale keys (`health_connect_rationale_title`, `_intro`, `_write_heading`, `_write_body`, `_read_heading`, `_read_body`, `_limited_use_heading`, `_limited_use_body`, `_open_privacy_policy`) across all 9 `values*/strings_health_connect.xml` files (`0` inline emojis, literal `\n` only if used, reusing existing `R.string.close`; 100% `TranslationParityTest` parity).

### 1.2 Normative Clauses
1. **V5.0.0 Privacy Policy Disclosures & Master URL Unification (`REQ-PRI-008` — Net-New)**:
   * `privacy.md` SHALL accurately document all 12 declared Health Connect permissions (`WRITE_EXERCISE`, `WRITE_EXERCISE_ROUTE`, `WRITE_HEART_RATE`, `WRITE_POWER`, `WRITE_SPEED`, `WRITE_DISTANCE`, `WRITE_ELEVATION_GAINED`, `WRITE_TOTAL_CALORIES_BURNED`, `WRITE_STEPS`, `READ_HEART_RATE_VARIABILITY`, `READ_RESTING_HEART_RATE`, `READ_SLEEP`) with explicit write (optional workout/route export) vs. read (optional local-only recovery/readiness import) purpose mapping and local-only storage guarantees.
   * `privacy.md` MUST include Google's mandatory affirmative Limited Use compliance statement verbatim: *"The use of information received from Health Connect will adhere to the Health Connect Permissions policy, including the Limited Use requirements."*
   * `privacy.md` SHALL disclose optional Google Play Billing Supporter tiers/subscriptions (replacing sole *"at no cost"* wording) and all code-grounded V5.0.0 integrations: Strava, Dropbox, Google Drive (`https://www.googleapis.com/auth/drive.file`), Google Play Services (Maps/Location/Auth/Review), standalone Firebase Crashlytics (explicitly zero `firebase-analytics`, Advertising ID/`AD_ID`, or AdServices tracking), Open-Meteo & AWS Terrain Tiles (`skadi`) DEM elevation lookups, Mapsforge/Freizeitkarte offline vector maps, and local zero-permission System Photo Picker workout photos.
   * `url_privacy` MUST resolve identically to `https://github.com/rainerblind/aTrainingTracker/blob/master/privacy.md` across all 9 `values*/strings.xml` files with zero `blob/develop/privacy.md` references.
2. **Health Connect Permissions, Non-Overlapping Manifest Aliases & Rationale Sheet (`REQ-SET-100.2` — Refined)**:
   * `AndroidManifest.xml` SHALL declare all 12 Health Connect permissions (`9 WRITE_*` + `3 READ_*`) and retain 8 `<activity-alias>` entries total, scoping `.trainingtracker.HealthConnectRationaleActivity` exclusively to `androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE` (without `START_VIEW_PERMISSION_USAGE` so Android 13 standalone Health Connect launches cleanly) and `ViewPermissionUsageActivity` exclusively to `android.intent.action.VIEW_PERMISSION_USAGE` + `android.intent.category.HEALTH_PERMISSIONS` with `android:permission="android.permission.START_VIEW_PERMISSION_USAGE"` (Android 14+ system Privacy UI), eliminating duplicate `ResolverActivity` collisions.
   * `MainActivityWithNavigation` SHALL handle both `androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE` and `android.intent.action.VIEW_PERMISSION_USAGE` (with category `android.intent.category.HEALTH_PERMISSIONS`) on cold launch (`onCreate` when `savedInstanceState == null`) and warm `singleTask` launch (`onNewIntent`), preserve sheet visibility across configuration changes (`savedInstanceState`), and consume the handled rationale action so dismissal never replays it.
   * `ATrainingTrackerApp` SHALL mount `HealthConnectRationaleSheet` as a non-unmounting Material 3 `AppModalBottomSheet` overlay (`navigationBarsPadding()` + `imePadding()`, Rule 47 composition retention, Rule 73 stacked full-width primary `Open Privacy Policy` CTA + full-width `Close` dismiss button, `ic_health_connect` vector icon, `runCatching` `ACTION_VIEW` launch of `url_privacy`).

---

## 2. Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Amends `REQ-SET-100` (`REQ-SET-100.2`) in `docs/requirements/req_settings_profiles.md` (`AndroidManifest.xml`, `MainActivityWithNavigation.kt`, `ATrainingTrackerApp.kt`, `HealthConnectRationaleSheet.kt`, `values*/strings_health_connect.xml`); net-new `REQ-PRI-008` leaves shared `TST-MAN-001` untouched.
2. **Historical Origin & Commit Trace**: `8a09a58f` (`ATT-3052` initial Health Connect), `8abca7ef` (`ATT-6711` Android 14+ `VIEW_PERMISSION_USAGE` alias + `WRITE_ELEVATION_GAINED`/`WRITE_STEPS`).
3. **Root Reason for Existing Formulation**: `ATT-6711` added defensive manifest alias stubs before an in-app Compose rationale UI existed, duplicating both intent filters under `START_VIEW_PERMISSION_USAGE` and retaining legacy cadence permission prose (`WRITE_STEPS_CADENCE`/`WRITE_CYCLING_PEDALING_CADENCE`).
4. **Preservation of Core Invariants**: All 12 Health Connect permissions, `HealthConnectManager` sync/HRV/sleep contracts, `HealthConnectSettingsDialog`, 8 `<activity-alias>` manifest count, existing `MainActivityWithNavigation` intent extras, zero-popup cold start (`REQ-PRI-007`), and `ATrainingTrackerApp` host-screen state retention remain 100% intact.

---

## 3. Acceptance Criteria (Given-When-Then)
* **AC-1 (Complete & Truthful V5.0.0 `privacy.md`)**: *Given* `privacy.md`, *When* audited against `AndroidManifest.xml`, `app/build.gradle`, and Google Play Health Connect policy, *Then* all 12 permissions, the verbatim Limited Use compliance statement, optional Google Play Billing Supporter tiers, Strava, Dropbox, Google Drive `drive.file`, Google Play Services, standalone Crashlytics (zero analytics/AdServices), Open-Meteo/Skadi DEM, Mapsforge/Freizeitkarte, and local System Photo Picker photos are accurately documented.
* **AC-2 (Consistent `master` `url_privacy` Across All 9 Locales)**: *Given* all 9 `values*/strings.xml` files, *When* parsed via XML DOM contract tests, *Then* every locale resolves `url_privacy` to `https://github.com/rainerblind/aTrainingTracker/blob/master/privacy.md` with zero `blob/develop/privacy.md` references.
* **AC-3 (Health Connect Rationale Intent Handling & M3 Sheet on Cold/Warm Launch)**: *Given* Android Health Connect launches `androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE` or `android.intent.action.VIEW_PERMISSION_USAGE` (`HEALTH_PERMISSIONS`), *When* `MainActivityWithNavigation` receives it via `onCreate` or `onNewIntent`, *Then* `HealthConnectRationaleSheet` immediately displays in the active locale explaining write/read purposes and Limited Use, opens `url_privacy` safely on CTA tap, dismisses cleanly without replay, and survives configuration rotation.

---

## 4. Test Specification & Traceability Matrix
| Test Case | Scope & Concrete Assertions (`@Tst` method-level targets) | Target Test Suite(s) | Requirement | Status |
| :--- | :--- | :--- | :---: | :---: |
| `TST-PRI-007.1` | `privacy.md` contract: all 12 manifest `android.permission.health.*` names disclosed, verbatim Limited Use statement present, Supporter Billing + Strava/Dropbox/Google Drive `drive.file`/Open-Meteo/Skadi/Mapsforge/Freizeitkarte/Crashlytics/zero-analytics/Photo Picker disclosed, stale sole *"at no cost"* claim removed | `PrivacyPolicyAndUrlContractTest` | `REQ-PRI-008` | Planned |
| `TST-PRI-007.2` | 9-locale XML DOM audit of `values*/strings.xml`: every locale defines `url_privacy == "https://github.com/rainerblind/aTrainingTracker/blob/master/privacy.md"` and zero `blob/develop/privacy.md` references remain | `PrivacyPolicyAndUrlContractTest`, `TranslationParityTest` | `REQ-PRI-008` | Planned |
| `TST-SET-100.2` | XML-DOM manifest audit: 12 Health Connect permissions declared, 8 `<activity-alias>` total, `HealthConnectRationaleActivity` has `ACTION_SHOW_PERMISSIONS_RATIONALE` only (no `START_VIEW_PERMISSION_USAGE`), `ViewPermissionUsageActivity` has `VIEW_PERMISSION_USAGE` + `HEALTH_PERMISSIONS` + `START_VIEW_PERMISSION_USAGE` | `HealthConnectAvailabilityTest`, `ArchitectureConformanceContractTest` | `REQ-SET-100` | Planned |
| `TST-SET-100.4` | Cold `onCreate` + warm `onNewIntent` intent routing for both Health Connect actions (and rejection of `VIEW_PERMISSION_USAGE` without `HEALTH_PERMISSIONS` category), `savedInstanceState` preservation, intent consumption; Robolectric `createComposeRule()` behavioral test on `HealthConnectRationaleSheet` (EN + `de` `360dp`, CTA `ACTION_VIEW` `url_privacy`, safe `ActivityNotFoundException` handling, dismiss callback) | `MainActivityIntentLifecycleTest`, `HealthConnectRationaleSheetTest` | `REQ-SET-100` | Planned |
| `TST-SET-100.5` | 9-locale `strings_health_connect.xml` parity (`0` missing keys, `0` inline emojis) + live `emulator-5554` `am start -a androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE` & `VIEW_PERMISSION_USAGE` (`en` + `de` stress-locale PNG screenshots inspected via `read_file`, `0` crashes in `logcat`) | `TranslationParityTest`, `emulator-5554` | `REQ-SET-100` | Planned |
