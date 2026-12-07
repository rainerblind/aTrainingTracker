# Stage 2: Requirement & Test Specification - ATT-10168: Minimize AndroidManifest.xml Media & Foreground Service Permissions

**Ticket**: `ATT-10168` (`5 SP`, `Verbesserung`, `tier-a`) | **Parent Epic**: `ATT-431` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-06_03_Nacht` | **Branch**: `feature/ATT-10168` (base `cc44dc88`)  
**Requirements**: `REQ-UI-455`, `REQ-UI-447.6`, `REQ-TRK-022`, `REQ-MAP-072.5`, `REQ-MAP-081.6`, `REQ-BLD-003.6`  
**Test Specs**: `TST-UI-455`, `TST-UI-447.6`, `TST-TRK-014`, `TST-MAP-075.5`, `TST-MAP-081.6`, `TST-BLD-003.4` | **Author**: `agent1` | **Date**: 2026-12-06

---

## 1. Requirement Specification Delta (Modified Existing Requirements `[Planned]`)

### 1.1 Attributes & Localization Parity
* **Priority**: High (`REQ-UI-455`, `REQ-TRK-022`, `REQ-BLD-003`) / Medium (`REQ-UI-447`, `REQ-MAP-072`, `REQ-MAP-081`) | **Type**: Functional & Non-Functional | **Verification Method**: Unit, Integration, On-Device Manual
* **System Requirement(s)**: `SYSREQ-TRK-004`, `SYSREQ-TRK-009` (`SYS-IF-04`, `SYS-IF-05`, `SYSREQ-TRK-005` synced in Stage 4 alongside manifest/Gradle edits)
* **9-Language Localization Parity (`values`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`)**: Remove 5 orphaned time-window picker keys (`share_photos_show_time_window`, `share_photos_show_attached`, `workout_photos_time_picker_title`, `workout_photos_time_picker_subtitle`, `workout_photos_add_count`) symmetrically across all 9 locales in `values*/strings.xml`; retain `workout_photos_show_all`, `share_photos_attached_subtitle`, and all `offline_maps_notification_*`/`offline_dem_notification_*` keys (`0` new strings, `0` emojis, 100% `TranslationParityTest` parity).

### 1.2 Normative Clauses
1. **Zero-Permission Direct System Photo Picker (`REQ-UI-455`, `REQ-UI-447.6`)**:
   * `AndroidManifest.xml` and merged debug/release manifests MUST NOT declare `READ_MEDIA_IMAGES`, `READ_MEDIA_VISUAL_USER_SELECTED`, or `READ_EXTERNAL_STORAGE`.
   * `WorkoutPhotoStrip.kt` SHALL directly launch `ActivityResultContracts.PickMultipleVisualMedia()` (`PickVisualMedia.ImageOnly`) on Add Photos tap with zero runtime storage permission requests.
   * `WorkoutShareBottomSheet.kt` SHALL use a zero-permission 2-tier cascade: Tier 1 (Attached Photos grid + single *"Show all photos"* CTA) when `attachedPhotos.isNotEmpty()`, else Tier 2 launching `ActivityResultContracts.PickVisualMedia(ImageOnly)` directly.
   * `WorkoutTimePhotoPickerSheet.kt`, `WorkoutPhotoManager.TimeFilteredPhoto`, `calculateWorkoutTimeWindow`, and `queryWorkoutTimePhotos` SHALL be deleted (preventing Rule 81 island composables).
2. **Single Play-Declarable FGS Permission (`REQ-TRK-022`)**:
   * `AndroidManifest.xml` and merged manifests SHALL retain `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_LOCATION` (and `WorkoutPostProcessingService` `shortService`) and MUST omit `FOREGROUND_SERVICE_HEALTH`, `FOREGROUND_SERVICE_DATA_SYNC`, and `FOREGROUND_SERVICE_CONNECTED_DEVICE`.
   * `TrackerService` SHALL declare `android:foregroundServiceType="location"` only; `BANALService` SHALL omit `android:foregroundServiceType`.
   * `TrackerService.determineForegroundServiceType()` SHALL return strictly `ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION` across API 26–37, and dead `hasHealthPermission()` SHALL be removed.
3. **Non-FGS Offline Map & DEM `WorkManager` Downloads (`REQ-MAP-072.5`, `REQ-MAP-081.6`)**:
   * `AndroidManifest.xml` MUST omit `FOREGROUND_SERVICE_DATA_SYNC` and the `androidx.work.impl.foreground.SystemForegroundService` `dataSync` merge block.
   * `OfflineMapDownloadWorker` and `OfflineDemDownloadWorker` SHALL execute without `setForeground()` / `getForegroundInfo()` / `createForegroundInfo()` / `FOREGROUND_SERVICE_TYPE_DATA_SYNC`, preserving RFC 9110 HTTP `Range` (`206`) `.part`/`.part.meta` resume, `.zip` extraction, Skadi SRTM1 atomic install, bounded retries, and cancellation cleanup.
   * Both workers SHALL post progress notifications directly via `NotificationManagerCompat.notify` (calling `ensureNotificationChannel`, guarded by `sdkInt != 0` and API 33+ `POST_NOTIFICATIONS`) and MUST cancel their notification ID (`8049` / `8051`) inside `finally`.
4. **Unused `firebase-analytics` & Transitive AdServices Purge (`REQ-BLD-003.6`)**:
   * `app/build.gradle` SHALL remove `com.google.firebase:firebase-analytics` while retaining `firebase-bom:34.18.0` and `com.google.firebase:firebase-crashlytics` standalone.
   * Merged debug/release manifests MUST omit `ACCESS_ADSERVICES_ATTRIBUTION`, `ACCESS_ADSERVICES_AD_ID`, `AppMeasurementReceiver`, `AppMeasurementService`, and `AppMeasurementJobService` (adding explicit `tools:node="remove"` guards in `AndroidManifest.xml` if any remaining dependency still contributes them).

---

## 2. Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Modifies `REQ-UI-455` (`ATT-5475`), `REQ-UI-447.6` (`ATT-5656`), `REQ-TRK-022` (`ATT-3567`), `REQ-MAP-072.5` (`ATT-9770`), `REQ-MAP-081.6` (`ATT-10047`), and `REQ-BLD-003` (`ATT-4027`).
2. **Historical Origin & Commit Trace**: `c82c8248`, `7aa6db71`, `852213f4`/`59bc32b7`, `86394c98`, `74b12de6`, `40ddd9f1`.
3. **Root Reason for Existing Formulation**: Broad media permissions existed solely for timestamp pre-filtering prior to Google Play's Photo/Video policy enforcement; `FOREGROUND_SERVICE_HEALTH` was defensively kept in `ATT-3567` despite missing `ACTIVITY_RECOGNITION`; `dataSync` FGS was added in `ATT-9770`/`ATT-10047` despite resumable `WorkManager` persistence.
4. **Preservation of Core Invariants**: Photo attachment & track-overlay share (`filesDir/workout_photos/`, EXIF, SQLite v27), `TrackerService` `FOREGROUND_SERVICE_TYPE_LOCATION` + `ACCESS_BACKGROUND_LOCATION` `START_STICKY` recovery (`REQ-TRK-015`), `WorkoutPostProcessingService` `shortService`, HTTP `Range` (`206`) & Skadi DEM reliability, `firebase-crashlytics`, and 9-locale parity remain 100% intact.

---

## 3. Acceptance Criteria (Given-When-Then)
* **AC-1 (Zero Media Permissions & Direct System Picker)**: *Given* merged debug/release manifests and `WorkoutPhotoStrip`/`WorkoutShareBottomSheet`, *When* tapping Add Photos or Option B, *Then* `READ_MEDIA_IMAGES`, `READ_MEDIA_VISUAL_USER_SELECTED`, and `READ_EXTERNAL_STORAGE` are absent, zero runtime permission dialogs appear, and `PickMultipleVisualMedia`/`PickVisualMedia` opens directly.
* **AC-2 (Single `location` FGS)**: *Given* merged manifests and `TrackerService` on API 26–37, *When* audited and started, *Then* `FOREGROUND_SERVICE_LOCATION` is the sole Play-declarable FGS permission (`HEALTH`/`DATA_SYNC`/`CONNECTED_DEVICE` absent), `BANALService` omits `foregroundServiceType`, `WorkoutPostProcessingService` retains `shortService`, and `determineForegroundServiceType()` returns `FOREGROUND_SERVICE_TYPE_LOCATION`.
* **AC-3 (Resumable Non-FGS Offline Map & DEM Downloads)**: *Given* `OfflineMapDownloadWorker` and `OfflineDemDownloadWorker`, *When* downloading, resuming via HTTP `206 Range`, retrying, failing, or cancelling, *Then* zero FGS exceptions occur, `.part`/`.part.meta`/`.zip`/`.hgt` semantics remain intact, progress notifications emit when permitted, and `finally` cancels IDs `8049`/`8051`.
* **AC-4 (`firebase-analytics` & AdServices Purged)**: *Given* `app/build.gradle` and merged debug/release manifests, *When* built and audited, *Then* `firebase-analytics`, `ACCESS_ADSERVICES_ATTRIBUTION`, `ACCESS_ADSERVICES_AD_ID`, and `AppMeasurement*` are absent while `firebase-crashlytics` compiles cleanly.

---

## 4. Test Specification & Traceability Matrix
| Test Case | Scope & Concrete Assertions (`@Tst` method-level targets) | Target Test Suite(s) | Requirement | Status |
| :--- | :--- | :--- | :---: | :---: |
| `TST-UI-455.1`–`.4` | Behavioral Compose `createComposeRule()` tap on `WorkoutPhotoStrip` launches `PickMultipleVisualMedia(ImageOnly)` with zero permission dialog; reflection verifies `WorkoutTimePhotoPickerSheetKt` & `queryWorkoutTimePhotos` excised; manifest omits media permissions; 5 orphaned strings removed across 9 locales | `WorkoutTimePhotoPickerContractTest`, `WorkoutPhotoManagerTest`, `ManifestAndBuildConfigContractTest`, `TranslationParityTest` | `REQ-UI-455` | Planned |
| `TST-UI-447.6` | Behavioral Compose UI test on `WorkoutShareBottomSheet`: Tier 1 Attached grid shows only `workout_photos_show_all` (no time-window button); empty attached launches `PickVisualMedia(ImageOnly)` directly with zero storage permission request | `WorkoutShareBottomSheetContractTest` | `REQ-UI-447.6` | Planned |
| `TST-TRK-014.1`–`.2` | XML-DOM audit of source + merged debug/release manifests: `FOREGROUND_SERVICE_LOCATION` present, `HEALTH`/`DATA_SYNC`/`CONNECTED_DEVICE` absent, `TrackerService`=`location`, `BANALService`=`""`, `WorkoutPostProcessingService`=`shortService`; `determineForegroundServiceType()` == `LOCATION` across API 26–37, `hasHealthPermission()` absent | `MergedManifestFgsAuditTest`, `TrackerServiceFGSTypeTest`, `TrackerServiceFinalizationTest`, `SystemContextContractTest` | `REQ-TRK-022` | Planned |
| `TST-MAP-075.5` | `OfflineMapDownloadWorker` HTTP `206` resume, `.zip` extraction, cancellation cleanup, direct `notifyProgressUpdate` (API 33+ `POST_NOTIFICATIONS` + `sdkInt==0` guards), unconditional `finally` notification cancel (`8049`), and absence of `setForeground()`/`createForegroundInfo()`/`SystemForegroundService` merge | `OfflineMapRepositoryAndWorkerTest`, `MergedManifestFgsAuditTest` | `REQ-MAP-072.5` | Planned |
| `TST-MAP-081.6` | `OfflineDemDownloadWorker` Skadi `.hgt.gz` batch download, ocean-404 tolerance, direct `notifyProgressUpdate`, unconditional `finally` cancel (`8051`), and absence of `setForeground()`/`createForegroundInfo()` | `OfflineDemDownloaderTest` | `REQ-MAP-081.6` | Planned |
| `TST-BLD-003.4` | `app/build.gradle` omits `firebase-analytics` & retains `firebase-crashlytics`; merged debug & release manifests omit `ACCESS_ADSERVICES_ATTRIBUTION`, `ACCESS_ADSERVICES_AD_ID`, `AppMeasurement*`, media permissions, and `HEALTH`/`DATA_SYNC`/`CONNECTED_DEVICE` FGS | `ManifestAndBuildConfigContractTest`, `MergedManifestFgsAuditTest` | `REQ-BLD-003.6` | Planned |
