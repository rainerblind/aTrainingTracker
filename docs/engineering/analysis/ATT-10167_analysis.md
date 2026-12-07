# Stage 1: Problem Domain & Root Cause Analysis - ATT-10167: V5.0.0 Privacy Policy, `url_privacy` Unification & Health Connect Rationale Sheet

**Ticket**: `ATT-10167` (`3 SP`, `Verbesserung`, `tier-a`) | **Parent Epic**: `ATT-281` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-07_01_Früh` | **Branch**: `feature/ATT-10167` (base `b5c97905`) | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-07

---

## 1. Problem Domain, Root Cause Analysis & Codebase Audit
Google Play Console blocks V5.0.0 promotion with **Incomplete health apps declaration** (`Must fix`) due to three concrete repository gaps:
1. **Outdated Pre-5.0 `privacy.md` (`privacy.md:1-61`)**:
   - Claims the app is provided solely *"at no cost"* (`privacy.md:3`), omitting optional Google Play Billing Supporter tiers (`app/build.gradle:442`, `SupporterBillingClient.kt`).
   - Completely omits Android Health Connect's 12 declared permissions (`AndroidManifest.xml:53-65`: 9 `WRITE_*` workout/route/telemetry permissions + 3 `READ_*` HRV/Resting HR/Sleep permissions) and Google's mandatory affirmative *Health Connect Permissions & Limited Use* statement.
   - Omits V5.0.0 optional network/local features verified in `app/src/main/`: Google Drive (`https://www.googleapis.com/auth/drive.file`, `GoogleDriveAuthManager.kt:41`), Open-Meteo Elevation API (`https://api.open-meteo.com/v1/elevation`, `ElevationService.kt:50`), AWS Terrain Tiles `skadi` (`OfflineDemTilePlanner.kt:73`), Mapsforge/Freizeitkarte offline maps (`OfflineMapCatalog.kt:207`, `OfflineMapZipExtractor.kt:552`), local zero-permission System Photo Picker workout photos (`ATT-10168`, `WorkoutPhotoManager.kt`), and standalone Firebase Crashlytics without `firebase-analytics` or `AD_ID` (`AndroidManifest.xml:26`, `app/build.gradle:472`).
2. **`url_privacy` Locale Drift (`values/strings.xml:830`)**:
   - Default English `values/strings.xml:830` points `url_privacy` to `https://github.com/rainerblind/aTrainingTracker/blob/develop/privacy.md` (with a legacy XML comment noting to switch `develop` to `master`), whereas all 8 translated `values-{de,es,fr,it,ja,nl,pl,pt}/strings.xml` files already target `.../blob/master/privacy.md`.
3. **Unhandled Health Connect Rationale Intents (`MainActivityWithNavigation.kt:372-432`)**:
   - `AndroidManifest.xml:297-326` targets `MainActivityWithNavigation` (`singleTask`, line `128`) for `androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE` and `android.intent.action.VIEW_PERMISSION_USAGE` (`android.intent.category.HEALTH_PERMISSIONS`).
   - `MainActivityWithNavigation.handleIntent()` (`:372-432`) only inspects `EXTRA_RESUME_INTERRUPTED_WORKOUT`, `EXTRA_DRAWER_ITEM_ID`, `SELECTED_FRAGMENT`, and `EXTRA_FILTER_CRITICAL_BATTERY`; Health Connect rationale intents are silently ignored, dropping the user/Play reviewer into the Cockpit instead of a rationale UI.

---

## 2. Independent Peer Review & Verification (4-Augen-Prinzip — Rules 69 & 70)
1. **Blind Spot #1 — Duplicate Intent Filters & `START_VIEW_PERMISSION_USAGE` Guard on Both Manifest Aliases (`AndroidManifest.xml:297-326`)**:
   - Currently BOTH `.trainingtracker.HealthConnectRationaleActivity` and `ViewPermissionUsageActivity` declare BOTH `<intent-filter>` blocks AND BOTH require `android:permission="android.permission.START_VIEW_PERMISSION_USAGE"`.
   - On Android 13 (API 26–33), the standalone Health Connect APK (`com.google.android.apps.healthdata`) does NOT hold the signature-level `START_VIEW_PERMISSION_USAGE` permission when sending `ACTION_SHOW_PERMISSIONS_RATIONALE`. Furthermore, duplicating both filters across two exported aliases triggers an implicit `ResolverActivity` disambiguation chooser instead of launching directly.
   - **Fix**: Keep exact 8 `<activity-alias>` count (`ArchitectureConformanceContractTest.kt:555`), scoping `.trainingtracker.HealthConnectRationaleActivity` strictly to `androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE` (no `START_VIEW_PERMISSION_USAGE` permission) and `ViewPermissionUsageActivity` strictly to `android.intent.action.VIEW_PERMISSION_USAGE` + `HEALTH_PERMISSIONS` with `android:permission="android.permission.START_VIEW_PERMISSION_USAGE"`.
2. **Blind Spot #2 — `minSdk = 26` API Safety & Configuration-Change / Replay Guards (`MainActivityWithNavigation.kt:491-513,801-805`)**:
   - `Intent.ACTION_VIEW_PERMISSION_USAGE` requires API 29 (`minSdk = 26`); use explicit string constants `"androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE"`, `"android.intent.action.VIEW_PERMISSION_USAGE"`, and `"android.intent.category.HEALTH_PERMISSIONS"` to avoid `NewApi` lint failures.
   - Persist `showHealthConnectRationaleSheet` in `savedInstanceState` (matching `STATE_SHOW_START_OR_RESUME_DIALOG` / `STATE_SHOW_GPS_DISABLED_DIALOG`) and clear/consume the handled rationale action on `intent` so rotation preserves the sheet while dismissing never re-triggers it.
3. **Blind Spot #3 — Outdated Cadence Permission Names in `REQ-SET-100.2` (`req_settings_profiles.md:2177`)**:
   - `HealthConnectManager.kt:78-89` (`HealthConnectAvailabilityTest.kt:103`) maps `CyclingPedalingCadenceRecord` -> `WRITE_EXERCISE` and `StepsCadenceRecord` -> `WRITE_STEPS`; `AndroidManifest.xml:53-65` declares 9 `WRITE_*` + 3 `READ_*` = 12 permissions. `REQ-SET-100.2` must be reconciled to match the exact 12 manifest permissions.
4. **Blind Spot #4 — Safe Browser Launch & Rule 73 German CTA Ergonomics**:
   - `MainActivityWithNavigation.kt:896` launches `ACTION_VIEW` for `url_privacy` without a `try/catch`; in the new `HealthConnectRationaleSheet`, wrap `ACTION_VIEW` in `runCatching` to prevent `ActivityNotFoundException` on minimal emulators, and stack full-width CTAs per Design Guidelines §5.3 (`Rule 73`) so German `"Datenschutzerklärung öffnen"` never wraps or overflows on `360dp`.

---

## 3. Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Amends `REQ-SET-100` (`REQ-SET-100.2`, `AndroidManifest.xml`, `MainActivityWithNavigation.kt`, `ATrainingTrackerApp.kt`, `HealthConnectRationaleSheet.kt`, `values*/strings_health_connect.xml`) and adds net-new `REQ-PRI-008` (`privacy.md`, `values*/strings.xml`) alongside existing `REQ-PRI-002` (leaving shared 23-REQ manual `TST-MAN-001` untouched).
2. **Historical Origin & Commit Trace**: `8a09a58f` (`ATT-3052` initial Health Connect integration), `8abca7ef` (`ATT-6711` Android 14+ `VIEW_PERMISSION_USAGE` alias + `WRITE_ELEVATION_GAINED`/`WRITE_STEPS` hardening).
3. **Root Reason for Existing Formulation**: `ATT-6711` added the manifest aliases required by Play static inspection before an in-app Compose rationale sheet was built, duplicating both filters under `START_VIEW_PERMISSION_USAGE` as a defensive manifest stub.
4. **Preservation of Core Invariants**: All 12 Health Connect manifest permissions, `HealthConnectManager` sync/HRV/sleep contracts, `HealthConnectSettingsDialog`, 8 `<activity-alias>` manifest count, existing `MainActivityWithNavigation` intent extras (`EXTRA_RESUME_INTERRUPTED_WORKOUT`, `EXTRA_DRAWER_ITEM_ID`, `SELECTED_FRAGMENT`, `EXTRA_FILTER_CRITICAL_BATTERY`), zero-popup cold start (`REQ-PRI-007`), and `ATrainingTrackerApp` overlay retention (`Rule 47`) remain 100% intact.

---

## 4. Scope Bounding & Complexity Assessment (`ATT-1250`, `REQ-PRO-029`)
* **In Scope (`3 SP`, `tier-a` — Play Health/Privacy compliance & manifest/Activity lifecycle, no split needed)**: Comprehensive V5.0.0 `privacy.md` update; `values/strings.xml` `url_privacy` switch to `master`; clean split of the 2 Health Connect `<activity-alias>` filters in `AndroidManifest.xml`; cold/warm (`onCreate`/`onNewIntent`) intent handling in `MainActivityWithNavigation.kt`; `HealthConnectRationaleSheet.kt` (`AppModalBottomSheet` mounted in `ATrainingTrackerApp.kt`); 9-locale strings in `strings_health_connect.xml`; automated unit/contract/behavioral Compose UI tests & `emulator-5554` verification.
* **Out of Scope**: Health Connect data-sync record mapping (`REQ-SET-101`–`103`), `HealthConnectSettingsDialog` toggles, `TrackerService`/FGS permissions (completed in `ATT-10168`), Play Console web-form submission (human-only).

---

## Change-Request Impact Analysis
* **Affected Requirements**: Refines `REQ-SET-100` (`REQ-SET-100.2` -> `[Planned]`) & `TST-SET-100` (`TST-SET-100.2`, adds `TST-SET-100.4`); adds net-new `REQ-PRI-008` & `TST-PRI-007` in `docs/requirements/req_settings_profiles.md` and `docs/tests/tst_settings_profiles.md`. **SYS.2/SYS.3 Impact (`REQ-PRO-131.4`)**: Zero new external sensors, RF protocols, HALs, or cloud APIs introduced (`SYSREQ-DEX-006` Health Connect consent gating & `SYS-IF-05` already cover existing interfaces -> no `docs/system/` schema change needed).
* **Affected Architecture Elements**: `privacy.md`, `app/src/main/AndroidManifest.xml`, `app/src/main/res/values/strings.xml`, `app/src/main/res/values*/strings_health_connect.xml` (9 locales), `MainActivityWithNavigation.kt` (`1,307 -> <= 1,340 / 1,500` LoC), `ATrainingTrackerApp.kt` (`1,165 -> <= 1,185 / 1,500` LoC), and new `HealthConnectRationaleSheet.kt` (`<= 220 / 1,500` LoC, `ui/settings/healthconnect/`). No new subsystem/service/DB/repository -> `docs/architecture.md` unchanged.
* **Verification Impact & Test Surface**: `PrivacyPolicyAndUrlContractTest` (new, `privacy.md` 12-permission + Limited Use + V5.0.0 services contract + 9-locale `url_privacy` XML parity), `HealthConnectRationaleSheetTest` (new, Robolectric `createComposeRule()` behavioral UI + German stress-locale + `ACTION_VIEW` safe launch + intent classifier), `MainActivityIntentLifecycleTest` (extended for cold/warm/recreation Health Connect intents), `HealthConnectAvailabilityTest` (updated for split aliases + 12 manifest permissions), `TranslationParityTest`, `ArchitectureConformanceContractTest`, `:app:detekt`, `:app:lintDebug`, and live `emulator-5554` `am start` verification (`en` + `de`).
* **Risk Assessment & Invariants**: **HIGH (`tier-a`)** — modifies `AndroidManifest.xml` exported `<activity-alias>` filters, `MainActivityWithNavigation` `onCreate`/`onNewIntent` routing, and Google Play policy-critical `privacy.md`. Mitigated by XML-DOM manifest contract tests, Robolectric lifecycle + behavioral Compose tests, 9-locale parity tests, and Gate 3 plan audit (`Rule 4.1`).
