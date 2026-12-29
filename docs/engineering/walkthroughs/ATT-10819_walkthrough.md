# Stage 5 Walkthrough: ATT-10819 — GitHub Releases `opensource` APK CI Attachment & `playImplementation` Dependency Scoping

**Ticket**: [ATT-10819](https://rainerblind.atlassian.net/browse/ATT-10819) | **Parent Epic**: [ATT-232](https://rainerblind.atlassian.net/browse/ATT-232) | **Risk Tier**: `tier-a` (`5 SP`, `Bug`)  
**Target Release**: `V5.0.0` | **Active Sprint**: `2026-12-21_01_Früh` | **Branch**: `feature/ATT-10819` | **Author**: Lane 3 Author (`--as agent1`) | **Date**: 2026-12-21

---

## 1. Summary of Changes
1. **GitHub Releases CI (`REQ-BLD-004.1`) — `.github/workflows/android-release.yml`**:
   - Retained `./gradlew :app:assembleRelease :app:bundleRelease` (preserving all 4 existing `ReleaseCiAndLintConfigContractTest` assertions).
   - Added a fail-fast `Verify opensource release APK and generate SHA-256 checksum` step verifying `app/build/outputs/apk/opensource/release/*.apk` exists and generating `<apk>.sha256`.
   - Attached `app/build/outputs/apk/opensource/release/*.apk` and `*.apk.sha256` alongside Play release artifacts in both `actions/upload-artifact@v4` (`release-artifacts`) and `softprops/action-gh-release@v2`.
2. **Play-Only Proprietary SDK Isolation (`REQ-BLD-004.2`, `REQ-BLD-004.3`) — `app/build.gradle` & `app/src/{main,play,opensource}/`**:
   - Scoped 5 proprietary SDKs exclusively to `playImplementation`: `com.google.android.play:review-ktx:2.0.2`, `com.android.billingclient:billing-ktx:9.1.0`, `com.google.firebase:firebase-bom:34.18.0` + `firebase-crashlytics`, `com.google.android.gms:play-services-location:21.4.0`, and `com.google.android.gms:play-services-auth:21.3.0`.
   - Implemented flavor source-set adapters in `app/src/play/` (unchanged Play behavior) and `app/src/opensource/` (deterministic no-op / unavailable stubs with zero proprietary imports): `PlayInAppReviewLauncher.kt`, `FlavorCrashReporter.kt`, `SupporterBillingClient.kt` (with shared `SupporterBillingOfferProvider` + `Context.findActivity()` in `app/src/main/` and decoupled constants in `SupporterPurchaseProcessor.kt`), `SpeedAndLocationDevice_GoogleFused.java` (plus `+0` LoC `!BuildConfig.IS_OPEN_SOURCE_BUILD` guard in `DeviceManager.java` & `DevicesDatabaseManager.java`), and `GoogleDriveAuthManager.kt` / `GoogleDriveAuthErrorResolver.kt`.
   - Wired `GoogleDriveAuthManager.isSupported` across UI entry points (Stage 6 Bounce 1/5 fix): `AppNavigationDrawer.kt` omits `R.id.drawer_google_drive`, `NavRoutes.toBottomSheetType` returns `null`, `ATrainingTrackerApp.kt` guards `SettingsBottomSheetType.GOOGLE_DRIVE`, `ImportBackupTabsScreen.kt` / `AutoImportTabContent.kt` / `RestoreTabContent.kt` hide Google Drive in `opensource`, and `GoogleDriveSettingsDialog.kt` / `GoogleDriveAuthErrorResolver.kt` present a 9-language localized `google_drive_unavailable_opensource` notice instead of a generic sign-in error.
3. **Documented Deferred Maps SDK Blocker (`REQ-BLD-004.4`) — `app/build.gradle` & `docs/architecture.md` (`v1.0.127`)**:
   - Explicitly documented retention of `play-services-maps:20.0.0`, `maps-compose:8.6.0`, and `android-maps-utils:5.2.0` on `implementation` (439 files importing `gms.maps.model.LatLng`/`LatLngBounds` + 7 `GoogleMap`-hosted map surfaces incl. `MapsforgeOfflineTileProvider`), while preserving `GoogleMapsAvailabilityGuard` non-GMS runtime degradation (`REQ-STB-029`/`031`).
4. **Flavor-Partitioned Tooling & Governance (`REQ-BLD-004.3`) — `tools/verify_requirement_governance.py` & `tools/auto_gate.py`**:
   - Extended governance `@Tst`/orphan/diff scanners to `app/src/{play,opensource,testPlay,testOpensource}/` and added dual-task flavor partitioning in `tools/auto_gate.py` (`test`/`testPlay` -> `:app:testDebugUnitTest`, `testOpensource` -> `:app:testOpensourceDebugUnitTest` with merged JUnit XMLs in `junit_summary.json`).

## 2. Verification Evidence (`TST-BLD-004.1`–`.4`)
- **Machine Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-10819/manifest.json`](../test_evidence/tickets/ATT-10819/manifest.json) (`evidence_summary.json`, `junit_summary.json`, `python_junit_summary.json`).
- **Classpath Isolation (`TST-BLD-004.2`)**:
  - `./gradlew :app:dependencies --configuration opensourceReleaseRuntimeClasspath`: **0 matches** for `com.android.billingclient`, `com.google.android.play:review`, `com.google.firebase`, `com.google.android.gms:play-services-location`, `com.google.android.gms:play-services-auth`.
  - `./gradlew :app:dependencies --configuration playReleaseRuntimeClasspath`: **5/5 present**.
- **Opensource Debug & Release R8 Builds + Merged Manifest (`TST-BLD-004.2`, `.3`)**:
  - `./gradlew :app:assembleOpensourceDebug :app:assembleOpensourceRelease`: **BUILD SUCCESSFUL** (`app-opensource-release-unsigned.apk` = 18.2 MB; `lintVitalOpensourceRelease`: 0 errors/warnings; Opensource GoogleServices & Crashlytics tasks `SKIPPED`).
  - Merged manifest (`app/build/intermediates/merged_manifest/opensourceRelease/processOpensourceReleaseMainManifest/AndroidManifest.xml`): **PASS** (`com.android.vending.BILLING` absent).
- **Android Unit & Contract Suites (`TST-BLD-004.1`–`.3`)**:
  - `:app:testDebugUnitTest --rerun` (incl. `TranslationParityTest`, `PlayGoogleDriveUiGatingTest` `3/3`, `ReleaseCiAndLintConfigContractTest`, `ManifestAndBuildConfigContractTest`, `AppNavigationDrawerTest`, `NavigationDrawerStateTest`, `NavigationDrawerAndDialogContractTest`, `ProcessStabilityComposeUiTest`, `ImportBackupTabsCloudGatingAndUiTest`, `ImportBackupTabsNavBarInsetsComposeTest`, `ImportBackupTabsSealedStateComposeTest`, `GoogleDriveSettingsDialogTest`, `SupporterBillingClientTest`, `PlayInAppReviewLauncherTest`): **100% PASS**.
  - `:app:testOpensourceDebugUnitTest --rerun` (incl. `OpensourceFlavorIsolationTest` `6/6` + shared navigation/backup/build suites): **100% PASS**.
- **Static Analysis & Python Tooling (`TST-BLD-004.4`)**:
  - `:app:detekt`: **BUILD SUCCESSFUL** (`0` new findings); `check_static_analysis_baselines.py --require-pmd --base-ref sprint/2026-12-21_01_Früh`: **PASS** (`detekt=8168`, `lint=128`, `pmd=60 <= 62`).
  - Python unit tests: `tools/test_auto_gate.py`, `tools/test_verify_requirement_governance.py`, `tools/test_aspice_swe_audit.py` **100% PASS**; 9-language localization parity for `google_drive_unavailable_opensource` verified via `TranslationParityTest`.
- **Device/Emulator Check**: Live `emulator-5554` verification of `app-opensource-debug.apk` (`com.atrainingtracker.opensource.debug`, `MainActivityOpenSource`) confirmed clean launch, Smaragd Open Source emblem & Start Tracking cockpit rendered crisply (`read_file` Rule 8.5 inspected; archived in `docs/engineering/test_evidence/tickets/ATT-10819/screenshots/opensource_cockpit.png`), and `CRASH_LOGCAT_COUNT=0`.
- **Hygiene**: `ANT-Android-SDKs` verified `160000 commit 0e8cea714a231fb9565170d4ed01eafa868f9798`; `DeviceManager.java` (`1701` LoC, `+0`) & `DevicesDatabaseManager.java` (`1667` LoC, `+0`) strictly within monolith ceilings.
