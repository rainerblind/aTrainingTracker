# Stage 5: Verification Walkthrough - ATT-10168: Minimize AndroidManifest.xml Media & Foreground Service Permissions

**Ticket**: `ATT-10168` (`5 SP`, `Verbesserung`, `tier-a`) | **Parent Epic**: `ATT-431` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-07_01_Früh` (Sprint 516) | **Branch**: `feature/ATT-10168` (base `sprint/2026-12-07_01_Früh`, Gate 3 `ATT-10211` PASS)  
**Requirement Mapping**: `REQ-UI-455`, `REQ-UI-447.6`, `REQ-TRK-022`, `REQ-MAP-072.5`, `REQ-MAP-081.6`, `REQ-BLD-003.6` [Verified]  
**Test Mapping**: `TST-UI-455`, `TST-UI-447.6`, `TST-TRK-014`, `TST-MAP-075.5`, `TST-MAP-081.6`, `TST-BLD-003.4` [Verified]  
**Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-07 | **Evidence Bundle**: `docs/engineering/test_evidence/tickets/ATT-10168/`

---

## 1. Implementation Summary
* **Manifest & Gradle Minimization (`AndroidManifest.xml`, `app/build.gradle`)**: Removed `READ_MEDIA_IMAGES`, `READ_MEDIA_VISUAL_USER_SELECTED`, `READ_EXTERNAL_STORAGE`, `FOREGROUND_SERVICE_HEALTH`, `FOREGROUND_SERVICE_DATA_SYNC`, `SystemForegroundService` `dataSync` merge, `BANALService` `foregroundServiceType`, `TrackerService` `|health` & `tools:ignore`, and unused `com.google.firebase:firebase-analytics` (retaining `firebase-bom:34.18.0`, `firebase-crashlytics`, `FOREGROUND_SERVICE_LOCATION`, `ACCESS_BACKGROUND_LOCATION`, and `WorkoutPostProcessingService` `shortService`; promoted direct `documentfile`/`localbroadcastmanager`/`guava` dependencies). Both merged debug and release manifests (`processDebugMainManifest`, `processReleaseMainManifest`) contain **0** forbidden media/FGS/AdServices/`AD_ID` permissions and **0** `AppMeasurement*` components.
* **Zero-Permission Photo Picker & 9-Locale Hygiene (`WorkoutPhotoStrip.kt`, `WorkoutShareBottomSheet.kt`, `WorkoutPhotoManager.kt`, `WorkoutDetailTabbedContent.kt`, `WorkoutSummary.kt`)**: Deleted dead `WorkoutTimePhotoPickerSheet.kt` (Rule 81 zero island composables) and `WorkoutPhotoManager` MediaStore time-window APIs; wired `WorkoutPhotoStrip` directly to `PickMultipleVisualMedia(ImageOnly)` (extracted `WorkoutPhotoStripHeader` for `:app:detekt` `LongMethod` compliance); simplified `WorkoutShareBottomSheet` to a 2-tier cascade (Attached grid + single Rule 73 `workout_photos_show_all` CTA -> `PickVisualMedia(ImageOnly)`); pruned 5 orphaned strings symmetrically across all 9 locales (`values*/strings.xml`).
* **`TrackerService` & Non-FGS Offline Map/DEM Workers (`TrackerService.java`, `OfflineMapDownloadWorker.kt`, `OfflineDemDownloadWorker.kt`)**: Removed unreachable `hasHealthPermission()`, returned `ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION` unconditionally in `determineForegroundServiceType()`, and refactored both download workers off `dataSync` FGS (`setForeground()`/`createForegroundInfo()` removed) to direct `NotificationManagerCompat` progress notifications (`ensureNotificationChannel`, API 33+ `POST_NOTIFICATIONS` + `sdkInt != 0` guards) with guaranteed `finally` cancellation (`8049`/`8051`), preserving HTTP `206 Range` resume and Skadi DEM atomic install.
* **SWE.2 / SWE.3 / SYS.2 / SYS.3 Sync**: Updated `docs/architecture.md` (`v1.0.97`), `docs/architecture/detailed_design/tracker_service.md`, `docs/system/system_context.md`, `docs/system/system_architecture.md`, and `docs/system/sysreq_live_tracking.md`.

---

## 2. Targeted Tier-1 Verification Results (174/174 PASS across 16 Suites)
Executed incrementally (`--rerun`, zero `--rerun-tasks`) + archived SHA-256 evidence bundle under `docs/engineering/test_evidence/tickets/ATT-10168/`:

| Test Suite | Scope | Result |
| :--- | :--- | :---: |
| `MergedManifestFgsAuditTest` | Source + merged debug/release XML-DOM audit (`TST-TRK-014.1`, `TST-BLD-003.4`, `TST-MAP-075.5`) | **8/8 PASS** |
| `ManifestAndBuildConfigContractTest` | Zero media/FGS-health/dataSync permissions + `firebase-analytics` excision (`TST-BLD-003.4`, `TST-UI-455.3`) | **10/10 PASS** |
| `TrackerServiceFGSTypeTest` & `TrackerServiceFinalizationTest` | `LOCATION`-only FGS across API 26–37, `hasHealthPermission` excision, finalization (`TST-TRK-014.2`) | **44/44 PASS** |
| `WorkoutTimePhotoPickerContractTest` & `WorkoutPhotoUiContractTest` | Behavioral Compose `createComposeRule()` direct `PickMultipleVisualMedia` + excision (`TST-UI-455.1`–`.2`) | **10/10 PASS** |
| `WorkoutShareBottomSheetContractTest` | Behavioral Compose `createComposeRule()` 2-tier cascade & zero storage permission (`TST-UI-447.6`) | **14/14 PASS** |
| `WorkoutPhotoManagerTest` | App-private photo CRUD, EXIF coordinates & deletion after MediaStore query removal | **7/7 PASS** |
| `OfflineMapRepositoryAndWorkerTest` & `OfflineDemDownloaderTest` | Non-FGS execution, HTTP `206` resume, Skadi DEM, direct notify & `finally` cancel (`TST-MAP-075.5`, `.081.6`) | **33/33 PASS** |
| `TranslationParityTest` | 9-locale symmetry after removing 5 orphaned keys (`TST-UI-455.4`) | **12/12 PASS** |
| `ArchitectureConformance`, `SystemContext`, `SystemArchitectureDesign`, `SystemLiveTrackingRequirements`, `DetailedDesignParity` | SWE.2 / SWE.3 / SYS.2 / SYS.3 symbol & ID parity | **36/36 PASS** |
| **Build & Static Analysis** | `:app:processDebugMainManifest`, `:app:processReleaseMainManifest`, `:app:assembleDebug`, `:app:detekt` (`0` issues), `:app:pmdMain` (`0` new issues), `verify_requirement_governance.py` | **PASS** |

---

## 3. Live `emulator-5554` Verification & Rule 8.5 Visual Self-Inspection
Deployed `app-debug.apk` onto `emulator-5554` (`Pixel_8_Android_15`) atomically via `tools/agent_emulator.py exec --ensure`. `dumpsys package com.atrainingtracker.debug` confirmed strictly `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_LOCATION` (zero media, health, dataSync, AdServices, or `AD_ID` permissions). Both `WorkoutPhotoStrip` (`Add Photos`) and `WorkoutShareBottomSheet` (Option B -> `"Show all photos"` / `"Alle Bilder anzeigen"`) launched Android's privacy-preserving System Photo Picker (`com.google.android.providers.media.module`: *"This app can only access the photos you select"*) directly with **0** runtime permission dialogs and **0** crashes in `logcat -b crash`.

All 5 distinct PNGs inspected via `read_file` against the 4-point Rule 8.5 Visual Self-Inspection Checklist (Orientation & Geometry, Color Mapping & M3 Tokens, Typography & Wrapping/Ellipsizing including German stress locale `de`, Touch Ergonomics):
* `docs/engineering/walkthroughs/img/ATT-10168_workout_detail_photo_strip_en.png` — `Photos (1)` header, `48.dp` `Add Photos` button, crisp dark-theme thumbnail card.
* `docs/engineering/walkthroughs/img/ATT-10168_share_sheet_modes_en.png` — `Share Workout` bottom sheet with Option A & Option B cards, clean alignment above nav bar.
* `docs/engineering/walkthroughs/img/ATT-10168_share_sheet_attached_en.png` — Tier 1 `Photos` sheet with attached grid and single full-width `"Show all photos"` CTA (no time-window button).
* `docs/engineering/walkthroughs/img/ATT-10168_system_photo_picker_en.png` — Native Android 15 System Photo Picker launched directly without permission dialog.
* `docs/engineering/walkthroughs/img/ATT-10168_share_sheet_attached_de.png` — German stress locale (`de`): `"Fotos"`, `"Der Einheit hinzugefügte Fotos"`, single-line full-width `"Alle Bilder anzeigen"` with zero wrapping or truncation.

---

## 4. Governance & Branch State
* Promoted `REQ-UI-455`, `REQ-UI-447`, `REQ-TRK-022`, `REQ-MAP-072`, `REQ-MAP-081`, `REQ-BLD-003` and `TST-UI-455`, `TST-UI-447`, `TST-TRK-014`, `TST-MAP-075`, `TST-MAP-081`, `TST-BLD-003` to `[Verified]`, synced master indexes (`docs/requirements.md`, `docs/tests.md`), and ran `tools/verify_requirement_governance.py` + `tools/auto_gate.py --ticket ATT-10168 --tier tier-a --base-ref sprint/2026-12-07_01_Früh --write-bundle --advance-jira`.
* Feature branch `feature/ATT-10168` remains intact (NOT merged to `sprint/2026-12-07_01_Früh`) awaiting Stage 6 Cold Final Review (`REQ-PRO-125`).
