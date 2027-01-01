# Living Test Specification: Persistence, Migration & Cloud Export

**Document ID**: `DOC-TST-MIG`  
**Version**: 1.0.150  
**Status**: Reviewed  
**Approver**: Pending PO Sign-Off  
**Last-Approved-Baseline**: 2026-KW52 @ 5c891d1c  
**Working-Tip-State**: Reviewed (delta since 5c891d1c)  

**Domain**: `data_migration_export`  
**Prefixes**: `DAT`, `EXP`, `EXT`, `MIG`  
**Scope**: Database schema, backup/restore, migration pipelines, Strava/cloud upload, FIT/GPX export.  
**Total Tests**: 173

---

### TST-EXP-004: **TCX Schema Compliance Audit** [Verified]
- **Requirement(s)**: `REQ-EXP-001`
- **Component**: **TCX Schema Compliance Audit**
- **Jira**: ``ATT-517``
- **Test Description**: 1. Perform a TCX export of a workout containing Cadence and Power data. 2. Inspect the raw XML content. 3. Verify that `<Cadence>`, `<Watts>`, and `<RunCadence>` tags contain ONLY integer values (no decimal points).

### TST-EXP-005: **Smart Asymmetric Strava Naming & Pre-Upload Discovery Test** [Verified]
- **Requirement(s)**: `REQ-EXP-008`
- **Component**: **Smart Asymmetric Strava Naming & Pre-Upload Discovery Test**
- **Jira**: ``ATT-902`, `ATT-1105``
- **Test Description**:
  1. Unit test pre-upload duplicate discovery (`findExistingStravaActivityForWorkout`): verify when Strava API returns an activity matching the workout's start time, TCX file upload (`POST /api/v3/uploads`) is bypassed, avoiding duplicate activity creation on Strava, and `doUpdate(isDuplicate = true)` is invoked.
  2. Unit test pre-upload duplicate discovery when no matching activity exists: verify `findExistingStravaActivityForWorkout` returns null and normal TCX upload proceeds.
  3. Unit test duplicate upload handling (`isDuplicate = true`) where Strava title is a default time-of-day name (e.g. `"Radfahrt am Morgen"`, `"Lauf am Abend ⛅"`, `"Morning Ride"`): verify Strava update request omits `name` (preserving Strava title) and local SQLite `WorkoutSummaries.WORKOUT_NAME` preserves local app workout name (not overwritten by default Strava title).
  4. Unit test duplicate upload handling where Strava title is custom (e.g. `"Sunday Club Ride"`, `"Schwarzwald Tour"`): verify Strava update request omits `name` (preserving Strava title) and local SQLite `WorkoutSummaries.WORKOUT_NAME` is enriched with the custom Strava title.
  5. Unit test `isDefaultStravaName()` regex evaluator across German and English time-of-day templates, with and without weather emojis (`⛅`, `🌧️`, `☀️`), and assert custom titles return `false`.
  6. Unit test duplicate upload detection resilience: verify `checkAndUpdateDuplicate` identifies duplicate activity IDs when returned in `error` or `status` fields across varied phrasings (`"duplicate of activity <id>"`, `"duplicate of <id>"`).
  7. Unit test fresh upload (`isDuplicate = false`) where workout name equals `fileBaseName`: verify Strava update request omits `name` parameter.
  8. Unit test fresh upload where workout name is custom: verify Strava update request contains `name`.
  9. Verify other metadata (`sportName`, `gearId`, `description`, `trainer`, `commute`) continue to be updated in both paths.
  10. Unit test reactive in-memory cache update in `WorkoutRepository`: verify `reloadExportStatusesFor` refreshes `workoutName` in memory when updated in SQLite.

### TST-EXP-006: **Strava Duplicate Reconciliation Equipment, Retired Gear & Detailed Sport Type Enrichment Test** [Verified]
- **Requirement(s)**: `REQ-EXP-009`
- **Component**: **Strava Duplicate Reconciliation Equipment, Retired Gear & Detailed Sport Type Enrichment Test**
- **Jira**: ``ATT-1114``
- **Test Description**:
  1. Unit test `EquipmentDbHelper.getIdFromStravaId`: verify returns matching local equipment `_ID` when present, or `-1` when absent.
  2. Unit test `EquipmentDbHelper` database upgrade to version 2: verify `Retired` column is safely added via `ALTER TABLE` without dropping existing data and defaults to 0.
  3. Unit test `SportTypeDatabaseManager.getSportTypeIdFromStravaName`: verify Strava sport type names (e.g. `"MountainBikeRide"`) map to the correct local `sport_id` (e.g. MTB).
  4. Unit test `StravaUploader.doUpdate(isDuplicate = true)` with known local equipment: verify update payload sent to Strava omits `sport_type`/`type` and `gear_id` (preserving Strava cloud metadata), while local SQLite `WorkoutSummaries.EQUIPMENT_ID` is updated to the matching equipment ID.
  5. Unit test `StravaUploader.doUpdate(isDuplicate = true)` with missing/retired gear: mock Strava `GET /api/v3/gear/{id}` returning `DetailedGear` with `retired = true`; verify new equipment record is created in `Equipment.db` using original Strava name with `Retired = 1`, and local `WorkoutSummaries.EQUIPMENT_ID` is updated.
  6. Unit test `StravaUploader.doUpdate(isDuplicate = true)` with detailed sport type: verify local `WorkoutSummaries.SPORT_ID` is updated to MTB and Strava cloud sport type is not overwritten.
  7. Unit test `WorkoutRepository.reloadExportStatusesFor`: verify `sportId`, `sportName`, `bSportType`, and `equipmentId` are reloaded from cursor into the in-memory cache.
  8. Verify fresh upload (`isDuplicate = false`) continues to send local sport type and equipment to Strava.

### TST-EXP-007: **Strava Segment PB Feedback Ingestion, Database Update & UI Celebration Test** [Verified]
- **Requirement(s)**: `REQ-EXP-010`
- **Component**: **Strava Segment PB Feedback Ingestion, Database Update & UI Celebration Test**
- **Jira**: ``ATT-912``
- **Test Description**:
  1. Unit Test `SegmentsDatabaseManager.updateSegmentPrTime`: verify returns `true` and updates `pr_time` when `newPrTime < currentPrTime` or `currentPrTime <= 0`; verify returns `false` and leaves row untouched when `newPrTime >= currentPrTime`; verify returns `false` when segment does not exist in `StarredSegmentsTable`.
  2. Unit Test `SegmentsRepository.updateSegmentPr`: verify `allSegmentsWithPath` StateFlow updates the matching segment's `prTime_raw` and formatted `prTime` string reactively.
  3. Unit Test `StravaUploader.doUpdate` with PR feedback: mock `getStravaActivity` returning JSON with segment effort having `pr_rank = 1`; verify `SegmentsDatabaseManager.updateSegmentPrTime` and `SegmentsRepository.updateSegmentPr` are called with correct segment ID and elapsed time.
  4. Unit Test `StravaUploader.doUpdate` without PR feedback (`pr_rank = 2`, `pr_rank = null`): verify neither database nor repository PR methods are invoked.
  5. Unit Test `StravaActivitySection` celebration banner: verify celebration banner renders at the top of the section when $\ge 1$ segment efforts have `prRank == 1` or `komRank == 1`; verify banner is omitted when zero rank-1 efforts are present.
  6. Unit Test Localization Parity: verify celebration banner strings exist and pass translation tests across all 9 supported application locales (EN, DE, ES, FR, IT, JA, NL, PL, PT).
  7. Invariants: verify `REQ-EXP-008` (smart naming), `REQ-EXP-009` (duplicate reconciliation), `REQ-UI-131` (segment accordion), and `REQ-UI-144` (best efforts) continue to pass without regression.
  8. Clean-Room Regression: execute `./gradlew testDebugUnitTest`.

### TST-EXP-008: **Strava Segments Mandatory Daily Automated Synchronization Test** [Verified]
- **Requirement(s)**: `REQ-EXP-011`
- **Component**: **Strava Segments Mandatory Daily Automated Synchronization Test**
- **Jira**: ``ATT-913`, `ATT-1178``
- **Test Description**:
  1. Unit Test `StravaSegmentsSyncWorker.schedule`: verify when Strava is connected (`getStravaAccessToken() != null`), `enqueueUniquePeriodicWork` is called with fixed 1-day periodic request (`1, TimeUnit.DAYS`), `NetworkType.CONNECTED`, and `requiresBatteryNotLow(true)`; verify when Strava is disconnected, `cancelUniqueWork` is called on WorkManager.
  2. Unit Test `StravaSegmentsSyncWorker.doWork`: verify when Strava is disconnected, worker returns `Result.success()` without network calls; verify when connected, worker invokes `SegmentsRepository.syncStarredSegments(BSportType.UNKNOWN)` and updates `SP_LAST_UPDATE_TIME_OF_STRAVA_SEGMENTS` with formatted timestamp upon success; verify worker returns `Result.retry()` on network/API exception.
  3. Unit Test `StravaSettingsDialog` UI state: verify automated segments sync toggle and interval dropdown are omitted; verify manual update card displays formatted timestamp and triggers sync.
  4. Invariants: verify `REQ-EXP-008`, `REQ-EXP-009`, `REQ-EXP-010`, `REQ-LIV-001` - `REQ-LIV-004` remain preserved with 0 regressions.

### TST-EXP-009: **Strava Routes Mandatory Daily Automated Synchronization Test** [Verified]
- **Requirement(s)**: `REQ-EXP-012`
- **Component**: **Strava Routes Mandatory Daily Automated Synchronization Test**
- **Jira**: ``ATT-914`, `ATT-1178``
- **Test Description**:
  1. Unit Test `StravaRoutesSyncWorker.schedule`: verify when Strava is connected (`getStravaAccessToken() != null`), `enqueueUniquePeriodicWork` is called with fixed 1-day periodic request (`1, TimeUnit.DAYS`), `NetworkType.CONNECTED`, and `requiresBatteryNotLow(true)`; verify when Strava is disconnected, `cancelUniqueWork` is called on WorkManager.
  2. Unit Test `StravaRoutesSyncWorker.doWork`: verify when Strava is disconnected, worker returns `Result.success()` without network calls; verify when connected, worker invokes `RoutesRepository.syncRoutesFromStrava()` and returns `Result.success()` when sync succeeds; verify worker returns `Result.retry()` on network/API exception or when sync returns false.
  3. Unit Test `StravaSettingsDialog` UI state: verify automated routes sync toggle and interval dropdown are omitted; verify manual update card displays formatted timestamp and triggers sync.
  4. Invariants: verify `REQ-EXP-008` (smart naming), `REQ-EXP-009` (duplicate reconciliation), `REQ-EXP-010` (segment PB), `REQ-EXP-011` (segment periodic sync), and `REQ-ROU-001` (route clustering) remain preserved with 0 regressions.

### TST-EXP-010: **Minimized Strava Activity Feedback Persistence & Backward-Compatible Rendering Verification** [Verified]
- **Requirement(s)**: `REQ-EXP-013`
- **Component**: **Minimized Strava Activity Feedback Persistence & Backward-Compatible Rendering Verification**
- **Jira**: ``ATT-1190` / `ATT-1214`, `ATT-1215``
- **Test Description**:
  1. *Unit Test `StravaActivityParser.minimize` Data Stripping*:
  • Provide a realistic raw Strava activity JSON containing athlete profile, kudos, comments, external map polyline URLs, photos, segment efforts, and best efforts.
  • Verify the minimized JSON payload includes `"v": 2` and strictly preserves `id`, `segment_efforts`, and `best_efforts`.
  • Verify all transient social fields (`kudos_count`, `comment_count`, `athlete`, `photos`, `map`) are 100% stripped.
  2. *Unit Test Null & Default Value Omission*:
  • Provide segment efforts and best efforts with null PR/KOM ranks and zero distances.
  • Verify that null ranks and non-positive distances are omitted from the serialized JSON rather than serialized as explicit nulls.
  3. *Unit Test Parser Backward Compatibility & UI Parity*:
  • Parse both legacy full JSON (v1) and minimized JSON (v2) through `StravaActivityParser.parse()`.
  • Verify returned `StravaActivity` models are identical in segment effort counts, PR ranks, starred flags, and best efforts.
  • Verify `SegmentPrCelebrationBanner` renders identical celebration state.
  4. *Unit Test Defensive Exception Handling & Truncation Resilience*:
  • Feed truncated, malformed, and empty JSON strings to `StravaActivityParser.parse()`; verify it returns `null` safely without throwing runtime exceptions.
  5. *Unit Test Strict CQS Invariance*:
  • Verify `StravaUploadDbHelper.getStravaActivityData()` executes zero SQLite write operations or row updates.
  6. *Unit Test SQLite Migration to DB_VERSION 6*:
  • Initialize `StravaUploadDbHelper` at version 5 with legacy uncompacted JSON rows and malformed JSON rows.
  • Trigger `onUpgrade` to version 6; verify legacy rows are migrated in-place to `"v": 2` schema, malformed rows safely become null/tombstone without halting migration, and unhandled disk errors roll back cleanly.
  7. *Unit Test Disconnect Data Purge & WAL Checkpoint*:
  • Verify `StravaDataPurgeManager.purgeAllStravaData()` clears `StravaUploads` table completely and triggers WAL checkpoint.
  8. *Regression Suite*:
  • Execute `./gradlew testDebugUnitTest` across all modules with zero regressions.

### TST-EXP-011: **Reactive Strava Segment Synchronization Progress & Transient Decoupling Verification** [Verified]
- **Requirement(s)**: `REQ-EXP-014`
- **Component**: **Reactive Strava Segment Synchronization Progress & Transient Decoupling Verification**
- **Jira**: ``ATT-1219` / `ATT-1226``
- **Test Description**:
  1. *Unit Test `SegmentsRepository.isSyncing` Lifecycle*:
  • Verify `isSyncing` initial value is `false`.
  • Trigger `syncStarredSegments(BSportType.UNKNOWN)` with mocked delay or suspended network fetch; verify `isSyncing` emits `true` during active execution across both Bike and Run worker phases.
  • Verify `isSyncing` emits `false` immediately upon successful completion.
  • Mock network/JSON parsing exception during `syncStarredSegments`; verify `isSyncing` resets cleanly to `false` in `finally`.
  2. *Unit Test `syncStarredSegmentsWorker` Defensive Cleanup*:
  • Mock an unhandled exception inside `syncStarredSegmentsWorker(BSportType.BIKE)`; verify `_refreshingSports` set does NOT retain `BSportType.BIKE` post-exception.
  3. *Unit Test Persistence Invariant & Separation of Concerns*:
  • Verify that during active synchronization (`isSyncing == true`), `TrainingApplication.getLastUpdateTimeOfStravaSegments()` is NOT mutated with `"now"` or any transient UI text.
  • Verify `TrainingApplication.setLastUpdateTimeOfStravaSegments` is called ONLY at the conclusion of successful sync with a formatted date string.
  • Verify if sync fails with an exception, `TrainingApplication.getLastUpdateTimeOfStravaSegments()` remains unchanged from its initial value.
  4. *Unit Test / Compose Verification of `StravaSettingsDialog` UI Binding*:
  • In `StravaSettingsDialog`, simulate `isSegmentsSyncing = true`; verify the rendered secondary text equals `stringResource(R.string.lastUpdateOfSegmentsNow)`.
  • Simulate `isSegmentsSyncing = false`; verify the rendered secondary text equals `segmentsLastUpdate`.
  • Simulate user clicks while `isSegmentsSyncing = true`; verify `syncSegmentsAsync` is not invoked (debounced).
  5. *Unit Test 9-Language Resource Parity*:
  • Verify string resource `lastUpdateOfSegmentsNow` is defined with valid non-empty translation across all 9 locales: `values` ("now"), `values-de` ("jetzt"), `values-es` ("ahora"), `values-fr` ("maintenant"), `values-it` ("adesso"), `values-ja` ("今"), `values-nl` ("nu"), `values-pl` ("teraz"), `values-pt` ("agora").
  6. *Clean-Room Regression Suite*:
  • Execute `./gradlew testDebugUnitTest` across all modules with zero regressions.

### TST-EXP-012: **Reactive Strava Route Synchronization Progress & Transient Decoupling Verification** [Verified]
- **Requirement(s)**: `REQ-EXP-015`
- **Component**: **Reactive Strava Route Synchronization Progress & Transient Decoupling Verification**
- **Jira**: ``ATT-1230` / `ATT-1233``
- **Test Description**:
  1. *Unit Test `RoutesRepository.isSyncing` Lifecycle*:
  • Verify `isSyncing` initial value is `false`.
  • Trigger `syncRoutesFromStrava()` with suspended network fetch; verify `isSyncing` emits `true` during active execution.
  • Verify `isSyncing` emits `false` immediately upon successful completion.
  • Mock network/JSON decoding exception during `syncRoutesFromStrava()`; verify `isSyncing` resets cleanly to `false` in `finally`.
  2. *Unit Test Persistence Invariant & Separation of Concerns*:
  • Verify that during active synchronization (`isSyncing == true`), `TrainingApplication.getLastUpdateTimeOfStravaRoutes()` is NOT mutated with `"now"` or any transient UI text.
  • Verify `TrainingApplication.setLastUpdateTimeOfStravaRoutes` is called ONLY at the conclusion of successful sync with a formatted date string.
  • Verify if sync fails with an exception, `TrainingApplication.getLastUpdateTimeOfStravaRoutes()` remains unchanged from its initial value.
  3. *Unit Test / Compose Verification of `StravaSettingsDialog` UI Binding*:
  • In `StravaSettingsDialog`, simulate `isRoutesSyncing = true`; verify the rendered secondary text equals `stringResource(R.string.lastUpdateOfRoutesNow)`.
  • Simulate `isRoutesSyncing = false`; verify the rendered secondary text equals `routesLastUpdate`.
  • Simulate user clicks while `isRoutesSyncing = true`; verify `syncRoutesFromStravaAsync` is not invoked (debounced).
  4. *Unit Test 9-Language Resource Parity*:
  • Verify string resource `lastUpdateOfRoutesNow` is defined with valid non-empty translation across all 9 locales: `values` ("now"), `values-de` ("jetzt"), `values-es` ("ahora"), `values-fr` ("maintenant"), `values-it` ("adesso"), `values-ja` ("今"), `values-nl` ("nu"), `values-pl` ("teraz"), `values-pt` ("agora").
  5. *Clean-Room Regression Suite*:
  • Execute `./gradlew testDebugUnitTest` across all modules with zero regressions.

### TST-EXP-013: **Reactive Strava Equipment Synchronization Progress & Transient Decoupling Verification** [Verified]
- **Requirement(s)**: `REQ-EXP-016`
- **Component**: **Reactive Strava Equipment Synchronization Progress & Transient Decoupling Verification**
- **Jira**: ``ATT-1231` / `ATT-1238``
- **Test Description**:
  1. *Unit Test `EquipmentRepository.isSyncing` Lifecycle*:
  • Verify `isSyncing` initial value is `false`.
  • Call `EquipmentRepository.setSyncing(true)`; verify `isSyncing` emits `true`.
  • Call `EquipmentRepository.setSyncing(false)`; verify `isSyncing` emits `false`.
  • Simulate `StravaEquipmentSynchronizeThread` execution: verify `isSyncing` transitions to `true` during active execution and reliably resets to `false` in `finally`.
  • Mock an unhandled exception or `Throwable` inside `getStravaEquipment()`; verify `isSyncing` resets cleanly to `false` in `finally`.
  2. *Unit Test Two-Tier Debounce Guard*:
  • While `EquipmentRepository.isSyncing` is `true`, execute `StravaEquipmentSynchronizeThread.run()`; verify early return without network or DB calls.
  3. *Unit Test Persistence Invariant & Separation of Concerns*:
  • Verify that during active synchronization (`isSyncing == true`), `TrainingApplication.getLastUpdateTimeOfStravaEquipment()` is NOT mutated with `"now"` or any transient UI text.
  • Verify `TrainingApplication.setLastUpdateTimeOfStravaEquipment` is called ONLY at the conclusion of sync with a formatted date string or error result.
  • Verify if sync fails, `SharedPreferences` is never polluted with `"now"`.
  4. *Unit Test / Compose Verification of `StravaSettingsDialog` UI Binding*:
  • In `StravaSettingsDialog`, simulate `isEquipmentSyncing = true`; verify the rendered secondary text equals `stringResource(R.string.lastUpdateOfEquipmentNow)`.
  • Simulate `isEquipmentSyncing = false`; verify the rendered secondary text equals `equipmentLastUpdate`.
  • Simulate user clicks while `isEquipmentSyncing = true`; verify `StravaEquipmentSynchronizeThread` is not launched (debounced).
  5. *Unit Test 9-Language Resource Parity*:
  • Verify string resource `lastUpdateOfEquipmentNow` is defined with valid non-empty translation across all 9 locales: `values` ("now"), `values-de` ("jetzt"), `values-es` ("ahora"), `values-fr` ("maintenant"), `values-it` ("adesso"), `values-ja` ("今"), `values-nl` ("nu"), `values-pl` ("teraz"), `values-pt` ("agora").
  6. *Clean-Room Regression Suite*:
  • Execute `./gradlew testDebugUnitTest` across all modules with zero regressions.

### TST-EXP-014: **Non-Blocking Strava Equipment Background Synchronization & Dialog Elimination Verification** [Verified]
- **Requirement(s)**: `REQ-EXP-017`
- **Component**: **Non-Blocking Strava Equipment Background Synchronization & Dialog Elimination Verification**
- **Jira**: ``ATT-1242` / `ATT-1249``
- **Test Description**:
  1. *Unit Test Non-Blocking Dialog-Free Execution*:
  • Verify `StravaEquipmentSynchronizeThread` executes on a background thread without creating, showing, or referencing `ProgressDialog`.
  • Verify `StravaEquipmentSynchronizeThread` constructor accepts a mocked or generic `Context` without requiring an `Activity` or throwing window/token exceptions.
  2. *Unit Test JSON Parsing Without Progress Posting*:
  • Verify `fillDbFromJsonObject` processes `shoes` and `bikes` JSON arrays and updates `EquipmentDbHelper` without invoking progress callbacks or attempting to update dialog messages.
  3. *Unit Test Broadcast and Timestamp Invariants*:
  • Verify `mContext.sendBroadcast` is invoked with `SYNCHRONIZE_EQUIPMENT_STRAVA_FINISHED` and correct package name upon thread completion.
  • Verify `TrainingApplication.setLastUpdateTimeOfStravaEquipment` is called with the formatted timestamp string upon completion.
  4. *Unit Test Lifecycle & Concurrency Debounce*:
  • Verify `EquipmentRepository.isSyncing` transitions to `true` and resets to `false` in `finally`.
  • Verify thread-level debounce exits immediately if `isSyncing` is already `true`.
  5. *Clean-Room Regression Suite*:
  • Execute `./gradlew testDebugUnitTest` across all modules with zero regressions.

### TST-EXP-016: **Automated Background Synchronization for Strava Segments, Routes, and Equipment Verification** [Verified]
- **Requirement(s)**: `REQ-EXP-019`
- **Component**: **Automated Background Synchronization for Strava Segments, Routes, and Equipment Verification**
- **Jira**: ``ATT-3478``
- **Test Description**:
  1. *Startup Non-Cancellation Contract Tests (`TrainingApplicationTest.kt`)*:
  • Verify `PreferenceManager.setDefaultValues()` and `cSharedPreferences` initialization execute before `initWorkManager()` and worker scheduling in `TrainingApplication.onCreate()`.
  • Verify `TrainingApplication.getStravaAccessToken()` does not return null due to uninitialized preferences on cold start, preserving scheduled WorkManager jobs without accidental cancellation.
  2. *Preference Reading & Setting Parity Tests (`TrainingApplicationTest.kt`)*:
  • Verify `isAutomatedStravaSegmentsSyncEnabled()` reads `cSharedPreferences.getBoolean(SP_AUTOMATED_STRAVA_SEGMENTS_SYNC, true)` instead of hardcoded true.
  • Verify `getStravaSegmentsSyncIntervalDays()` reads `cSharedPreferences.getString(SP_STRAVA_SEGMENTS_SYNC_INTERVAL_DAYS, "1")`.
  • Verify `isAutomatedStravaRoutesSyncEnabled()` reads `cSharedPreferences.getBoolean(SP_AUTOMATED_STRAVA_ROUTES_SYNC, true)`.
  • Verify `getStravaRoutesSyncIntervalDays()` reads `cSharedPreferences.getString(SP_STRAVA_ROUTES_SYNC_INTERVAL_DAYS, "1")`.
  • Verify `isAutomatedStravaEquipmentSyncEnabled()` and interval getters/setters operate on `SP_AUTOMATED_STRAVA_EQUIPMENT_SYNC` and `SP_STRAVA_EQUIPMENT_SYNC_INTERVAL_DAYS`.
  3. *Strava Equipment Sync Worker Unit Tests (`StravaEquipmentSyncWorkerTest.kt`)*:
  • Verify `schedule(context)` enqueues unique periodic work for `automated_strava_equipment_sync_work` with `ExistingPeriodicWorkPolicy.UPDATE`, connected network constraints, and user-configured interval.
  • Verify `schedule(context)` cancels unique work when disconnected or when automated equipment sync is disabled.
  • Verify `doWork()` refreshes access token via `StravaHelper.getRefreshedAccessToken()`, executes equipment sync via `StravaEquipmentSynchronizeThread`, and returns `Result.success()`.
  • Verify `doWork()` returns `Result.success()` without network calls when disconnected or disabled.
  • Verify `doWork()` returns `Result.retry()` when sync fails with an unhandled exception.
  4. *Segments and Routes Worker Preference Honoring Tests (`StravaSegmentsSyncWorkerTest.kt`, `StravaRoutesSyncWorkerTest.kt`)*:
  • Verify `schedule()` configures interval matching user preference (e.g. 3 days) and cancels work when toggled off.
  • Verify `doWork()` checks refreshed access token via `StravaHelper.getRefreshedAccessToken()` and returns `Result.success()` if disabled.
  5. *Data Purge Invariant Tests (`StravaDataPurgeManagerTest.kt`)*:
  • Verify `executeLocalDataPurge` cancels `automated_strava_equipment_sync_work`.
  6. *9-Language Localization Audit (`TranslationParityTest.kt`)*:
  • Verify new equipment sync strings are defined with valid non-empty translations across all 9 locales (EN, DE, ES, FR, IT, JA, NL, PL, PT).
  7. *Clean-Room Full Suite Regression Execution*:
  • Execute `./gradlew testDebugUnitTest` across all modules asserting 100% test pass rate with zero regressions.

### TST-EXP-017: **Decommission Obsolete Runkeeper and TrainingPeaks Legacy Exporters, Activities, and Unused Apache HttpClient Dependencies Verification** [Verified]
- **Requirement(s)**: `REQ-EXP-020`
- **Component**: **Decommission Obsolete Runkeeper and TrainingPeaks Legacy Exporters, Activities, and Unused Apache HttpClient Dependencies Verification**
- **Jira**: `ATT-3551`, `ATT-5561`
- **Test Description**:
  1. *Static Contract Tests (`LegacyHttpClientPurgeContractTest.kt`)*:
  • Verify 0 occurrences of `org.apache.http` across all `.kt` and `.java` source files in `app/src/main/java/`.
  • Verify 0 occurrences of `org.apache.httpcomponents` dependencies in `app/build.gradle`.
  • Verify presence of `<uses-library android:name="org.apache.http.legacy" android:required="false" />` in `app/src/main/AndroidManifest.xml` preceding Google Maps API key declaration.
  • Verify `<activity>` declarations for `RunkeeperGetAccessTokenActivity` and `TrainingpeaksGetAccessTokenActivity` are absent from `AndroidManifest.xml`.
  • Verify deleted legacy classes (`RunkeeperGetAccessTokenActivity.java`, `RunkeeperTestActivity.java`, `TrainingpeaksGetAccessTokenActivity.java`, `BaseGetAccessTokenActivity.java`, `RunkeeperUploader.java`, `TrainingPeaksUploader.java`, `RunkeeperFileWriter.java`) do not exist on disk.
  • Verify `SportTypeDatabaseManager.SportType.RUNKEEPER_NAME` remains present to preserve SQLite database table schema backward compatibility.
  2. *Clean-Room Full Suite Regression Execution*:
  • Execute `./gradlew testDebugUnitTest` across all modules asserting 100% test pass rate with zero regressions.

### TST-EXP-018: **Strava Upload Transient Error Resilient Retry, Polling Fault Tolerance & Pre-Upload Duplicate False-Start Protection Verification** [Verified]
- **Requirement(s)**: `REQ-EXP-021`
- **Component**: **Strava Upload Transient Error Resilient Retry, Polling Fault Tolerance & Pre-Upload Duplicate False-Start Protection Verification**
- **Jira**: ``ATT-4012``
- **Test Description**:
  1. *HTTP Error Classification Unit Tests (`StravaUploaderTest.kt`)*:
  • Mock upload response returning HTTP 429 Too Many Requests with headers `X-RateLimit-Limit: 100,1000` and `X-RateLimit-Usage: 100,500`. Verify `uploadToStrava` returns `ExportResult(false, true, ...)`.
  • Mock upload response returning HTTP 500, 502, 503, and 504. Verify all return `ExportResult(false, true, ...)`.
  • Mock upload response returning HTTP 400, 403, 404, and 422. Verify all return `ExportResult(false, false, ...)`.
  • Mock upload response returning HTTP 401 Unauthorized; verify token refresh attempt and clean failure without infinite loop.
  2. *Polling Fault Tolerance Unit Tests (`StravaUploaderTest.kt`)*:
  • Simulate upload status polling where attempt 1 returns `null` (simulating transient network drop) and attempt 2 returns `status = ready`. Verify the loop continues after attempt 1 and completes successfully.
  • Simulate polling where all attempts return `null` or `processing`. Verify after `MAX_REQUESTS` it returns `ExportResult(false, true, "Timeout waiting for Strava processing")`.
  3. *Pre-Upload Duplicate Discovery Unit Tests (`StravaUploaderNamingTest.kt`)*:
  • Verify that when candidate Strava activity has an unparseable `start_date` (`"invalid-date"`), `findExistingStravaActivity` skips the activity and does NOT match with `diff = 0`.
  • Verify that when candidate Strava activity is a 2-minute false start (`elapsed_time = 120`) and local workout is 2 hours (`TIME_TOTAL = 7200`), `findExistingStravaActivityForWorkout` rejects the candidate and proceeds to file upload.
  • Verify that when candidate Strava activity is a `Run` and local workout is `BIKE`, `findExistingStravaActivityForWorkout` rejects the candidate and proceeds to file upload.
  • Verify that when candidate Strava activity is a `Ride` with matching timestamp and duration ($\pm 10\%$), `findExistingStravaActivityForWorkout` discovers the duplicate and bypasses TCX file upload.
  4. *Safe Response Body Handling Unit Tests*:
  • Verify empty or null response bodies in OkHttp calls do not throw `NullPointerException`.
  5. *Database Parameterization Unit Tests (`StravaUploadDbHelperTest.kt`)*:
  • Verify `getStravaActivityDataForWorkouts` executes using parameterized SQL queries.
  • Verify `updateOrInsert` correctly handles duplicate inserts using `CONFLICT_REPLACE`.
  6. *Clean-Room Full Suite Regression Execution*:
  • Execute `./gradlew testDebugUnitTest` across all modules asserting 100% test pass rate with zero regressions.

### TST-EXP-019: **GPX/TCX Export XML Well-Formedness, Garmin Schema Compliance, Downloads MIME Type & Privacy Verification** [Verified]
- **Requirement(s)**: `REQ-EXP-022`
- **Component**: **GPX/TCX Export XML Well-Formedness, Garmin Schema Compliance, Downloads MIME Type & Privacy Verification**
- **Jira**: ``ATT-4013``
- **Test Description**:
  1. *GPX Segment State Machine Unit Tests (`GPXFileWriterTest.kt`)*:
  • Export workout where initial lap 0 is cropped (samples begin at lap 1). Verify XML does not begin with orphan `</trkseg>` tag, opens with `<trkseg>`, and parses cleanly via XML DOM parser without errors.
  • Export workout with 0 samples. Verify file parses cleanly as valid XML with zero orphan `</trkseg>` tags.
  • Export multi-lap workout (laps 0, 1, 2). Verify matching opening `<trkseg>` and closing `</trkseg>` tags for each lap.
  2. *TCX Garmin v2 Schema Compliance Unit Tests (`TCXFileWriterTest.kt`)*:
  • Export sample workout to TCX. Verify XML is well-formed.
  • Verify `<Creator xsi:type="Device_t">` is serialized as a child of `<Activity>`, following `<Notes>` and preceding `<Extensions>`.
  • Verify `<Creator>` contains required children: `<Name>`, `<UnitId>`, `<ProductID>`, and `<Version>`.
  • Verify `<Author xsi:type="Application_t">` is serialized under `<TrainingCenterDatabase>` with required children: `<Name>`, `<Build>`, `<LangID>`, and `<PartNumber>`.
  • Validate output TCX XML against official Garmin `TrainingCenterDatabasev2.xsd` schema.
  3. *Thread Safety & UTC Formatting Unit Tests*:
  • Concurrently format timestamps across multiple threads and verify deterministic, thread-safe UTC ISO-8601 formatting without race condition corruption or local timezone DST shifts.
  4. *Public Downloads Copying, MIME Types & Privacy Unit Tests (`BaseExporterDownloadsTest.kt`)*:
  • Verify `FileFormat.getMimeType()` returns expected MIME types for GPX, TCX, STRAVA, FIT, CSV, and GC.
  • Verify `copyFileToDownloads` sets MediaStore `MIME_TYPE` corresponding to `exportInfo.getFileFormat()`.
  • Verify internal community uploads (`FileFormat.STRAVA` or `ExportType.COMMUNITY`) do NOT invoke `copyFileToDownloads` or create files in public storage.
  • Verify explicit file exports (`ExportType.FILE`) continue to invoke `copyFileToDownloads`.
  • Verify that if `resolver.insert()` returns null, `copyFileToDownloads` logs a warning and completes gracefully without throwing `NullPointerException`.
  5. *Clean-Room Full Suite Regression Execution*:
  • Execute `./gradlew testDebugUnitTest` across all modules asserting 100% test pass rate with zero regressions.

### TST-MIG-001: **Full Migration Cycle** [Verified]
- **Requirement(s)**: `REQ-MIG-001`, `REQ-MIG-002`, `REQ-MIG-004`, `REQ-MIG-006`
- **Component**: **Full Migration Cycle**
- **Jira**: ``ATT-117``
- **Test Description**: 1. Generate local backup. 2. Wipe app data. 3. Restore from backup.

### TST-MIG-002: **Deduplication Verification** [Verified]
- **Requirement(s)**: `REQ-MIG-005`
- **Component**: **Deduplication Verification**
- **Jira**: ``ATT-117``
- **Test Description**: 1. Import a backup containing already existing workouts.

### TST-MIG-003: **Automated Dropbox Backup** [Verified]
- **Requirement(s)**: `REQ-MIG-003`
- **Component**: **Automated Dropbox Backup**
- **Jira**: ``ATT-93``
- **Test Description**: 1. Enable regular backups. 2. Verify archive exists in Dropbox after background task runs.

### TST-MIG-004: **Full Restore Confirmation (Dropbox)** [Verified]
- **Requirement(s)**: `REQ-MIG-007`
- **Component**: **Full Restore Confirmation (Dropbox)**
- **Jira**: ``ATT-290``
- **Test Description**: 1. Render `ImportBackupTabsScreen` on the Restore tab with Dropbox connected. 2. Tap 'Restore from Dropbox' (`R.string.restore_from_dropbox`) and verify confirmation `AlertDialog` (`R.string.restore_warning_title` / `R.string.restore_warning_message`) prevents `restoreFromDropbox()` until confirmed.

### TST-MIG-005: **Informative Labels Audit** [Verified]
- **Requirement(s)**: `REQ-MIG-008`
- **Component**: **Informative Labels Audit**
- **Jira**: ``ATT-295``
- **Test Description**: 1. Render `BackupTabContentLayout` and `RestoreTabContent`. 2. Verify `backup_now` and provider-aware cloud backup button labels (`REQ-MIG-036`). 3. Verify descriptive subtitles in Restore and Import sections (`incremental_import_description`, `restore_warning_message`).

### TST-MIG-006: **Default Backup Interval Verification** [Verified]
- **Requirement(s)**: `REQ-MIG-009`
- **Component**: **Default Backup Interval Verification**
- **Jira**: ``ATT-321``
- **Test Description**: 1. Clear application data. 2. Navigate to 'Dropbox' settings. 3. Inspect 'Backup Interval'.

### TST-MIG-007: **Enable Backups by Default Verification** [Verified]
- **Requirement(s)**: `REQ-MIG-010`
- **Component**: **Enable Backups by Default Verification**
- **Jira**: ``ATT-322``
- **Test Description**: 1. Clear application data. 2. Navigate to 'Dropbox' settings. 3. Inspect 'Automated Backups' switch.

### TST-MIG-008: **Tabbed UI Navigation** [Verified]
- **Requirement(s)**: `REQ-MIG-011`
- **Component**: **Tabbed UI Navigation**
- **Jira**: ``ATT-323``
- **Test Description**: 1. Verify 'Import & Backup' label. 2. Render `ImportBackupTabsScreen` and verify 4 tabs (`Import`, `Auto-Import`, `Backup`, `Restore`) in `HorizontalPager`. 3. Switch between tabs.

### TST-MIG-009: **Pre-Import Workout Cluster Tuning Bottom Sheet & Info Action Verification** [Verified]
- **Requirement(s)**: `REQ-MIG-012`
- **Component**: **Pre-Import Workout Cluster Tuning Bottom Sheet & Info Action Verification**
- **Jira**: ``ATT-793``
- **Test Description**:
  1. Navigate to 'Import & Backup' -> 'Import' tab.
  2. Select a single legacy TCX file or trigger bulk TCX scan to launch pre-import tuning.
  3. Verify interface renders as a Material 3 `ModalBottomSheet` spanning full device width with drag handle, header title, and Info button.
  4. Tap Info button (`Icons.Outlined.Info`) and verify `ClusterInfoDialog` appears with educational content, and dismisses cleanly back to bottom sheet.
  5. Verify smooth scrolling and spacious layout of `ClusterTuningContent` (master slider, detailed tolerance sliders, sport type switch, altitude switch).
  6. Adjust parameters, tap OK, and verify tolerances persist to `SharedPreferences` and import commences.
  7. Re-open sheet, tap Cancel or dismiss sheet via drag, and verify no import commences and unconfirmed edits are discarded.

### TST-MIG-010: **Idempotent TCX Import** [Verified]
- **Requirement(s)**: `REQ-MIG-013`
- **Component**: **Idempotent TCX Import**
- **Jira**: ``ATT-331``
- **Test Description**: 1. Import a TCX file. 2. Re-run 'Scan TCX' for the same file.

### TST-MIG-011: **Legacy Recovery Performance Audit** [Verified]
- **Requirement(s)**: `REQ-MIG-015`
- **Component**: **Legacy Recovery Performance Audit**
- **Jira**: ``ATT-337``
- **Test Description**: 1. Ensure several legacy workouts exist in the local database. 2. Run 'Scan TCX' with those same files present in Dropbox.

### TST-MIG-012: **Paginated Cloud Scan Verification** [Verified]
- **Requirement(s)**: `REQ-MIG-016`
- **Component**: **Paginated Cloud Scan Verification**
- **Jira**: ``ATT-339``
- **Test Description**: 1. Use a Dropbox account with > 1000 TCX files in the target folder. 2. Trigger 'Scan TCX'.

### TST-MIG-013: **Interaction Queue Size Limiting** [Verified]
- **Requirement(s)**: `REQ-MIG-017`
- **Component**: **Interaction Queue Size Limiting**
- **Jira**: ``ATT-401``
- **Test Description**: 1. Enqueue > 3 unclustered workout interaction requests in `BackupRestoreViewModel`. 2. Verify `interactionSemaphore(3)` limits active `_interactionQueue` size to <= 3 pending items and resumes admission as items resolve.

### TST-MIG-014: **Sparse Data Import** [Verified]
- **Requirement(s)**: `REQ-MIG-018`, `REQ-MIG-051`
- **Component**: **Sparse Data Import**
- **Jira**: ``ATT-403``
- **Test Description**: 1. Import a TCX file missing HR/Power. 2. Inspect summary and DB schema.

### TST-MIG-015: **Dropbox Wait Feedback** [Verified]
- **Requirement(s)**: `REQ-MIG-019`
- **Component**: **Dropbox Wait Feedback**
- **Jira**: ``ATT-405``
- **Test Description**: 1. Trigger 'Scan TCX' from Dropbox. 2. Verify explicit progress status messages (`Scanning ...`, `Downloading [File] from Dropbox...`) are emitted during network operations.

### TST-MIG-016: **Positive Import UI Alignment** [Verified]
- **Requirement(s)**: `REQ-MIG-020`
- **Component**: **Positive Import UI Alignment**
- **Jira**: ``ATT-435``
- **Test Description**: 1. Navigate to 'Import & Backup'. 2. Inspect the 'Import' tab content.

### TST-MIG-017: **Concurrent TCX Import Background Queuing & Throttling** [Verified]
- **Requirement(s)**: `REQ-MIG-014`, `REQ-MIG-017`
- **Component**: **Concurrent TCX Import Background Queuing & Throttling**
- **Jira**: ``ATT-549``
- **Test Description**: 1. Start bulk import of multiple TCX files requiring route cluster naming. 2. Leave the first cluster naming dialog open without confirming immediately. 3. Monitor background progress indicators.

### TST-MIG-018: **Recursive Cloud Folder Scanning & Informative Import Summary** [Verified]
- **Requirement(s)**: `REQ-MIG-016`, `REQ-MIG-021`
- **Component**: **Recursive Cloud Folder Scanning & Informative Import Summary**
- **Jira**: ``ATT-560``
- **Test Description**: 1. Set up a Dropbox folder structure containing TCX files in multiple paths and subdirectories (e.g., `/TCX/2025/` and `/apps/Workouts/TCX/`). 2. Trigger bulk recovery. 3. Inspect final success message.

### TST-MIG-019: **Workout Name Filename Integrity** [Verified]
- **Requirement(s)**: `REQ-MIG-022`
- **Component**: **Workout Name Filename Integrity**
- **Jira**: ``ATT-571``
- **Test Description**: 1. Import a TCX file named `2026-08-01_10-00-00.tcx`. 2. Inspect the workout list and database entry for `FILE_BASE_NAME` and `WORKOUT_NAME`.

### TST-MIG-020: **Unlinked Dropbox Import Deactivation & Null Safety** [Verified]
- **Requirement(s)**: `REQ-MIG-023`
- **Component**: **Unlinked Dropbox Import Deactivation & Null Safety**
- **Jira**: ``ATT-491``
- **Test Description**: 1. Ensure Dropbox is not linked in settings. 2. Open 'Import & Backup' -> 'Import' tab. 3. Verify 'Scan Dropbox' is styled in grey. 4. Click 'Scan Dropbox' and verify informational dialog appears without crashing. 5. Run automated unit test suite.

### TST-MIG-021: **High-Fidelity TCX Telemetry & Multi-Lap Structure Import** [Verified]
- **Requirement(s)**: `REQ-MIG-024`
- **Component**: **High-Fidelity TCX Telemetry & Multi-Lap Structure Import**
- **Jira**: ``ATT-618``
- **Test Description**: 1. Construct a multi-lap TCX test fixture containing: 2 distinct `<Lap>` elements with explicit `<TotalTimeSeconds>`, `<DistanceMeters>`, `<Calories>`, and `<MaximumSpeed>`; trackpoints inside `<Extensions><TPX>` containing `<Speed>` and `<RunCadence>`; an activity `<Notes>` field; and a 5-minute pause gap between Lap 1 end and Lap 2 start. 2. Execute `LegacyImportEngine.importFromTcx()` on the fixture. 3. Query `LapsDatabaseManager.getLaps(workoutId)`: Verify 2 distinct lap records exist with matching durations, distances, and metrics. 4. Query `WorkoutSamplesDatabaseManager`: Verify samples have `SensorType.SPEED` and `SensorType.CADENCE` values from the TPX stream, and `SensorType.LAP_NR` values corresponding to 0 and 1. 5. Query `WorkoutSummariesDatabaseManager.getWorkoutSummary(workoutId)`: Verify active duration equals the sum of `<TotalTimeSeconds>` (excluding the 5-minute pause gap), calories are populated, and notes match.

### TST-MIG-022: **TCX Import Leave Unclustered Integrity Verification** [Verified]
- **Requirement(s)**: `REQ-MIG-025`
- **Component**: **TCX Import Leave Unclustered Integrity Verification**
- **Jira**: ``ATT-741``
- **Test Description**: 1. Construct a spatial workout fixture where `suggestCluster()` finds no existing cluster match. 2. Simulate user selection of "Leave Unclustered" (`ClusterDecision(null, null, customWorkoutName)`). 3. Verify `LegacyImportEngine` leaves `WorkoutSummaries.CLUSTER_ID = -1L`. 4. Trigger `WorkoutRepository.reloadWorkoutData()`. 5. Verify `WorkoutClusterEngine.onWorkoutFinished()` does NOT create an auto-generated fallback cluster, does NOT assign any cluster, and does NOT mutate `WorkoutSummaries.CLUSTER_ID` (it remains `-1L`). 6. Verify the workout name does NOT become "Workout at [date]" / "Einheit bei [date]". 7. Verify the workout is queryable under the Unclustered tab (`clusterId == -1L`). 8. Verify that when `ClusterNamingDialog` resolves an unclustered or clustered workout with an edited `customWorkoutName`, `LegacyImportEngine` persists `customWorkoutName` to `WorkoutSummaries.WORKOUT_NAME` (ATT-5560).

### TST-MIG-023: **TCX Import Periods Aggregation & Self-Healing Sync** [Verified]
- **Requirement(s)**: `REQ-MIG-026`
- **Component**: **TCX Import Periods Aggregation & Self-Healing Sync**
- **Jira**: ``ATT-909``
- **Test Description**:
  1. Clear in-memory `WorkoutRepository` instance to simulate cold repository state during import.
  2. Import a historical TCX workout file via `LegacyImportEngine.importFromTcx()`.
  3. Verify that `WorkoutRepository.reloadWorkoutData(workoutId)` and `PeriodsRepository.onWorkoutFinished()` are invoked directly.
  4. Query `PeriodSummariesDatabaseManager`: verify Day, Week, Month, and Year periods exist for the workout timestamp and contain updated statistics (`total_distance`, `total_duration`, `total_workouts`).
  5. Simulate an out-of-sync state by inserting a finished workout into `WorkoutSummaries` without updating `PeriodSummaries.db`.
  6. Trigger `PeriodsRepository.loadPeriods()`.
  7. Verify that the self-healing count check detects the discrepancy and executes `performHierarchicalMigration()` to reconcile all missing periods.

### TST-MIG-024: **TCX Import Cluster Heuristics & Reactive UI Cache Refresh** [Verified]
- **Requirement(s)**: `REQ-MIG-027`
- **Component**: **TCX Import Cluster Heuristics & Reactive UI Cache Refresh**
- **Jira**: ``ATT-909``
- **Test Description**:
  1. Construct a TCX workout fixture with sport type `UNKNOWN` (e.g. unmapped activity) and average speed typical of cycling/running.
  2. Ensure an existing cluster exists with matching route geometry.
  3. Execute `LegacyImportEngine.importFromTcx()`.
  4. Verify that `suggestCluster()` does NOT pass `setOf(BSportType.UNKNOWN)` and is not penalized with `+5.0` distance penalty.
  5. Verify that extracted workout name is passed to `suggestCluster()` enabling the 50% name-match similarity discount.
  6. Verify `WorkoutSummaries.B_SPORT` is populated with the inferred `BSportType` name.
  7. Verify `WorkoutClusterRepository.refreshClusters()` is invoked and in-memory caches (`allClusters`, `clusterStats`, `unclusteredWorkouts`) immediately update with the newly imported session.

### TST-MIG-025: **TCX Import Optional Strava Upload & UI Switch Verification** [Verified]
- **Requirement(s)**: `REQ-MIG-028`
- **Component**: **TCX Import Optional Strava Upload & UI Switch Verification**
- **Jira**: ``ATT-911``
- **Test Description**:
  1. Configure Strava as connected (`TrainingApplication.uploadToCommunity(STRAVA) == true`).
  2. Call `LegacyImportEngine.importFromTcx()` with `uploadToStrava = false`. Verify `WorkoutSummaries.UPLOAD_TO_STRAVA` is saved as `0`, and verify zero Strava export tasks are scheduled in `ExportManager`.
  3. Call `LegacyImportEngine.importFromTcx()` with `uploadToStrava = true`. Verify `WorkoutSummaries.UPLOAD_TO_STRAVA` is saved as `1`, and verify Strava export task is scheduled via `ExportManager.exportWorkoutTo(workoutId, STRAVA)`.
  4. Call `LegacyImportEngine.bulkRecoverFromDropbox()` with `uploadToStrava = false` and verify that the flag is forwarded to individual TCX imports, resulting in `UPLOAD_TO_STRAVA = 0`.
  5. Render `PreImportTuningBottomSheet` when Strava is connected: verify that the Strava upload toggle switch is visible and accurately reflects `BackupRestoreViewModel.uploadToStravaOnImport`. Toggle the switch and verify `TrainingApplication.uploadImportedWorkoutsToStrava()` updates immediately.
  6. Render `PreImportTuningBottomSheet` when Strava is disconnected: verify that the Strava toggle switch is not visible.
  7. Execute `TranslationParityTest` to verify that `import_upload_to_strava_label` and `import_upload_to_strava_summary` exist across all 9 localized `strings.xml` resource files.

### TST-MIG-026: **TCX Import Route Cluster Auto-Matching Parity & Lossless Candidate Discovery** [Verified]
- **Requirement(s)**: `REQ-MIG-029`
- **Component**: **TCX Import Route Cluster Auto-Matching Parity & Lossless Candidate Discovery**
- **Jira**: ``ATT-1133``
- **Test Description**:
  1. Create an existing cluster in `WorkoutClusterDatabaseManager` with start point $P_{start}$, end point $P_{end}$, apex $P_{apex}$, distance 10,000m, and name "River Loop".
  2. Construct an imported workout fixture whose start point is displaced by 350m north from $P_{start}$ (exceeding default 200m endpoint tolerance by 1.75x), while end point, apex, and distance match tightly within tolerance, yielding a composite similarity score $\approx 0.55$ (< 1.0).
  3. Invoke `WorkoutClusterEngine.suggestCluster()` with the workout's spatial signature. Verify that the cluster is returned as the matching suggestion without premature SQLite pruning.
  4. Simulate `LegacyImportEngine.importFromTcx()` with this workout: Verify that `suggestCluster()` auto-assigns the workout to the cluster without invoking `listener.onNewClusterCandidate()`.
  5. Construct a workout with 3D altitude extrema points and distinct name: verify that `ClusterInteraction` in `BackupRestoreViewModel` receives and holds `workoutName`, `candidateSportTypes`, `minAltPos`, and `maxAltPos`.
  6. Verify that `ClusterNamingDialog` passes these parameters to `clusterEngine.scoreClusters()`, resulting in 100% numerical parity with `suggestCluster()`.
  7. Construct a workout that genuinely diverges from all existing clusters (composite similarity $\ge 1.0$): verify that `suggestCluster()` returns `null`, `onNewClusterCandidate()` is called, and all candidate scores in `scoreClusters()` are $\ge 1.0$.

### TST-MIG-027: **High-Fidelity GPX Workout Import & Full Telemetry Ingestion Parity** [Verified]
- **Requirement(s)**: `REQ-MIG-030`
- **Component**: **High-Fidelity GPX Workout Import & Full Telemetry Ingestion Parity**
- **Jira**: ``ATT-1116``
- **Test Description**:
  1. Construct a multi-segment GPX test fixture containing: metadata title and description; multiple `<trkseg>` elements representing laps; trackpoints with latitude, longitude, elevation (`<ele>`), and UTC timestamps (`<time>`); Garmin TrackPointExtension (`gpxtpx:TrackPointExtension`) containing heart rate (`<gpxtpx:hr>`), cadence (`<gpxtpx:cad>`), speed (`<gpxtpx:speed>`), and temperature (`<gpxtpx:atemp>`); power extension (`<power>`); and sport type `<type>running</type>`.
  2. Execute `LegacyImportEngine.importFromGpx()` on the fixture.
  3. Verify that `WorkoutSummaries` records the workout with matching start time, workout name, notes, sport (`BSportType.RUN`), and total distance calculated from cumulative coordinates.
  4. Query `LapsDatabaseManager`: verify multiple distinct lap records are saved corresponding to the `<trkseg>` segments, each with valid duration, distance, and average speed.
  5. Query `WorkoutSamplesDatabaseManager`: verify sample rows contain `LATITUDE`, `LONGITUDE`, `ALTITUDE`, `DISTANCE_m`, `SPEED_mps`, `HR`, `CADENCE`, `POWER`, `TEMPERATURE_c`, and corresponding `LAP_NR` values.
  6. Verify deduplication: attempting to re-import the same file skips insertion (`isWorkoutExisting` returns true).
  7. Verify cluster routing and period integration: verify `suggestCluster()` and `PeriodsRepository.onWorkoutFinished()` are called.
  8. Verify `BackupRestoreViewModel.importLegacyFile()` detects `.gpx` files and executes `importFromGpx()` successfully.

### TST-MIG-028: **Multi-Dimensional Workout Deduplication & Concurrent Worker Race Condition Guard Verification (Revision 2: Option 2)** [Verified]
- **Requirement(s)**: `REQ-MIG-031`
- **Component**: **Multi-Dimensional Workout Deduplication & Concurrent Worker Race Condition Guard Verification (Revision 2: Option 2)**
- **Jira**: ``ATT-2023``
- **Test Description**:
  1. *Multi-Dimensional Deduplication Unit Tests (`LegacyImportEngineDeduplicationTest.kt`)*:
  • Verify that when `fileBaseName` matches an existing record, `isWorkoutExisting` returns `true`.
  • Verify that when `fileBaseName` differs (e.g. `activity_12345`) but `timeStart` matches an existing workout's `TIME_START`, `isWorkoutExisting` returns `true`.
  • Verify that when `timeStart` falls within $\pm 180$ seconds (3 minutes) of an existing workout of the same sport, `isWorkoutExisting` returns `true`.
  • Verify that dual-phone recording offsets (65 seconds) evaluate as duplicates.
  • Verify that workouts of different sports within the 3-minute window do not match the sport clause.
  2. *Multi-Folder Scan Base Name Deduplication Tests*:
  • Verify that files discovered in multiple scanned Dropbox folders are deduplicated by base name before worker channel queuing.
  3. *Concurrent Worker Race Condition Tests*:
  • Verify that multiple concurrent coroutine workers attempting to import identical streams under `importMutex` are synchronized.
  4. *Clean-Room Full Suite Regression Execution*:
  • Execute `./gradlew testDebugUnitTest` across all modules to verify 100% test pass rate with 0 regressions.

### TST-MIG-029: **Post-Import Workout Navigation & Decoupled List Auto-Focus Verification** [Success banner displays `[View]` and `[OK]` upon import. Tapping `[View]` fires `WorkoutNavigationEvents` and auto-scrolls to the imported workout in the list. Tapping `[OK]` dismisses without navigation. Legacy return types and deduplication remain intact.] [Verified]
- **Requirement(s)**: `REQ-MIG-032`
- **Component**: **Post-Import Workout Navigation & Decoupled List Auto-Focus Verification**
- **Jira**: ``ATT-2337``
- **Test Description**:
  1. *Import Engine Result Unit Tests (`LegacyImportEngineResultTest.kt`)*:
  • Verify `importFromTcxResult` returns `ImportResult(status = SUCCESS, workoutId = ...)` with valid rowId.
  • Verify `importFromGpxResult` returns `ImportResult(status = SUCCESS, workoutId = ...)`.
  • Verify `importFromFitResult` returns `ImportResult(status = SUCCESS, workoutId = ...)`.
  • Verify non-breaking delegate methods `importFromTcx(...)` and `importFromGpx(...)` continue returning boolean `true` on success.
  2. *ViewModel Success State Tests (`BackupRestoreViewModelNavigationTest.kt`)*:
  • Verify single-file import emits `UiState.Success(message, importedWorkoutId = 42L)`.
  • Verify batch FIT import with successful files emits `UiState.Success` with latest workout ID.
  • Verify batch import with 0 successful files emits `UiState.Success` with null workout ID.
  3. *Decoupled Bus Tests (`WorkoutNavigationEventsTest.kt`)*:
  • Verify `triggerNavigateToWorkout(id)` emits `id` and `resetNavigateToWorkout()` resets to null.
  4. *9-Language Localization Audit (`ImportNavigationLocalizationTest.kt`)*:
  • Verify all 9 `strings.xml` contain non-empty `action_view_workout`.
  5. *Clean-Room Full Suite Regression Execution*:
  • Execute `./gradlew testDebugUnitTest` across all modules to verify 100% test pass rate with 0 regressions.

### TST-MIG-030: **FIT Enhanced Altitude & Speed Ingestion Verification** [Verified]
- **Requirement(s)**: `REQ-MIG-033`
- **Component**: **FIT Enhanced Altitude & Speed Ingestion Verification**
- **Jira**: ``ATT-2338``
- **Test Description**:
  1. *Enhanced Altitude Unit Tests (`LegacyImportEngineFitAltitudeTest.kt`)*:
  • Verify `RecordMesg` with only `enhancedAltitude` populates `ALTITUDE` samples and computes ascent.
  • Verify `RecordMesg` with only `altitude` correctly falls back.
  • Verify `RecordMesg` with both prioritizes `enhancedAltitude`.
  • Verify out-of-range sentinel altitudes are filtered.
  2. *Enhanced Speed Unit Tests*:
  • Verify `RecordMesg` with `enhancedSpeed` populates `SPEED_mps`.
  • Verify `LapMesg` with `enhancedMaxSpeed` populates `maxSpeed`.
  3. *Clean-Room Full Suite Regression Execution*:
  • Execute `./gradlew testDebugUnitTest` across all modules.

### TST-MIG-031: **Google Drive Historical Workout File Discovery, Top-Level Candidates & Zero-Result Diagnostic Verification** [Verified]
- **Requirement(s)**: `REQ-MIG-034`
- **Component**: **Google Drive Historical Workout File Discovery, Top-Level Candidates & Zero-Result Diagnostic Verification**
- **Jira**: ``ATT-2346` / `ATT-3315``
- **Test Description**:
  1. *Google Drive Client Unit Tests (`GoogleDriveClientRecursiveListingTest.kt`)*:
  • Verify `listFilesRecursively` queries children of folderId.
  • Verify pagination handling with `nextPageToken`.
  • Verify filtering by extensions (`.fit`, `.tcx`, `.gpx`).
  • Verify `downloadFileById` downloads to destination file.
  2. *Bulk Recovery Contract Tests (`GoogleDriveBulkRecoveryContractTest.kt`)*:
  • Verify `bulkRecoverFromGoogleDrive` probes top-level folder candidates (`listOf("TCX")`, `listOf("FIT")`, etc.) in addition to nested paths.
  • Verify `bulkRecoverFromGoogleDrive` skips already existing workouts prior to download.
  • Verify multi-format routing (`.fit` -> `importFromFitInternal`, `.tcx` -> `importFromTcxInternal`, `.gpx` -> `importFromGpxInternal`).
  • Verify cross-folder base name deduplication.
  3. *ViewModel Google Drive Tests (`BackupRestoreViewModelGoogleDriveTest.kt`)*:
  • Verify disconnected Google Drive sets error message and aborts recovery.
  • Verify zero-result scan (`totalScanned == 0`) emits descriptive diagnostic `google_drive_scan_empty_diagnostic`.
  • Verify successful recovery triggers repository reloads (`loadAllWorkouts`, `syncPeriodsIfDiscrepancy`, `refreshClusters`).
  4. *9-Language Localization Audit (`TranslationParityTest.kt`)*:
  • Verify `scan_google_drive`, `legacy_import__downloading_google_drive`, and `google_drive_scan_empty_diagnostic` across EN, DE, ES, FR, IT, JA, NL, PL, PT.
  5. *Clean-Room Full Suite Regression Execution*:
  • Execute `./gradlew testDebugUnitTest` verifying 100% pass rate with zero regressions.

### TST-MIG-032: **Dropbox Historical Workout File Discovery & Bulk Recovery for FIT Verification** [Verified]
- **Requirement(s)**: `REQ-MIG-035`
- **Component**: **Dropbox Historical Workout File Discovery & Bulk Recovery for FIT Verification**
- **Jira**: ``ATT-2341``
- **Test Description**:
  1. *Contract Tests (`DropboxBulkRecoveryFitContractTest.kt`)*:
  • Verify `possiblePaths` contains `/FIT`, `/apps/Workouts/FIT`, and `/Workouts/FIT` and `targetExtensions` contains `".fit"` when `format = "fit"`.
  • Verify multi-format `format = "all"` scans TCX, GPX, and FIT directories and aggregates `.tcx`, `.gpx`, and `.fit` extensions.
  • Verify base name deduplication when `.fit` files reside across multiple candidate folders.
  • Verify pre-download duplicate skipping when base filename already exists in `WorkoutSummariesDatabase`.
  2. *Worker Routing Integration*:
  • Verify worker channel dispatches `.fit` files to `importFromFitInternal`.
  • Verify `importedCount` increments on success, `skippedCount` on duplicate.
  3. *Clean-Room Full Suite Regression Execution*:
  • Execute `./gradlew testDebugUnitTest` across all modules to verify 100% test pass rate with 0 regressions.

### TST-MIG-033: **Automated Background Backup WorkManager Scheduling, Conditional Constraints, Status Diagnostics and Local UI Restore Verification** [Verified]
- **Requirement(s)**: `REQ-MIG-036`
- **Component**: **Automated Background Backup WorkManager Scheduling, Conditional Constraints, Status Diagnostics and Local UI Restore Verification**
- **Jira**: ``ATT-3472` / `ATT-4458``
- **Test Description**:
  1. *WorkManager Scheduling & Constraint Tests (`BackupWorkerTest.kt`)*:
  • Verify `BackupWorker.Companion.schedule` enqueues unique periodic work using `ExistingPeriodicWorkPolicy.UPDATE` for `"automated_backup_work"` (preventing 24h reset storms on cold starts).
  • Verify dynamic network constraints: `NetworkType.NOT_REQUIRED` built when no cloud provider is enabled; `NetworkType.UNMETERED` built when Dropbox or Google Drive is enabled.
  • Verify `schedule` catches and logs exceptions without crashing when WorkManager is unavailable.
  2. *Preference Fallback Default Unit Tests (`BackupWorkerTest.kt`)*:
  • Verify `doWork()` defaults `"automated_backups"` to `true` when unset in SharedPreferences (matching `schedule()` and `prefs_dropbox.xml`).
  3. *Bounded Local Backup Creation & Target Persistence Tests (`BackupWorkerTest.kt`)*:
  • Verify `doWork()` calls `BackupManager.createBackup(context)` and returns `Result.success()` with `last_backup_status = "LOCAL_SUCCESS"` and `last_backup_targets = "local:SUCCESS"` when no cloud provider is connected.
  • Verify `PARTIAL_SUCCESS` and upload failures record per-target outcomes (`local:SUCCESS;dropbox:FAILED;...`) in SharedPreferences.
  • Verify local backup creation is bounded to $O(1)$ disk space via canonical single-file maintenance.
  4. *Co-Located Atomic Move & Stale Temp Cleanup (`BackupManagerTest.kt`)*:
  • Verify staging is written to `cacheDir/aTrainingTracker_backup.tmp` and moved to `aTrainingTracker_backup.attbackup` using `StandardCopyOption.ATOMIC_MOVE`.
  • Verify stale `.tmp` files from previous crashes are deleted before bundling.
  5. *Concurrency Synchronization & Lock Contention Tests (`BackupWorkerTest.kt`)*:
  • Verify lock contention with concurrent manual backup causes worker to yield and return `Result.retry()` with backoff.
  6. *ViewModel Diagnostics & Automatic Local Restore Tests (`BackupRestoreViewModelTest.kt`)*:
  • Verify `LastBackupInfo` parses `last_backup_targets` into a structured map `targets: Map<String, Boolean>`.
  • Verify `getAutomaticBackupTimestamp(context)` returns `file.lastModified()` when `aTrainingTracker_backup.attbackup` exists, and null when absent.
  • Verify `restoreFromLocalBackup(context)` triggers `MigrationEngine.performFullRestore` on the local rolling backup file and propagates progress/completion into `_uiState`.
  7. *Decoupled Cloud Upload & Controlled Retry Tests (`BackupWorkerTest.kt`)*:
  • Verify failed cloud upload returns `Result.retry()` with exponential backoff while preserving local backup.
  8. *9-Language Localization Audit (`TranslationParityTest.kt`)*:
  • Verify `last_backup_local_success`, `last_backup_partial_success`, `last_backup_failed_format`, `restore_automatic_local_backup`, `restore_automatic_local_backup_format`, `restore_automatic_backup_not_found`, `restore_from_file`, `restore_from_dropbox`, `backup_target_local`, `backup_target_dropbox`, `backup_target_google_drive` across EN, DE, ES, FR, IT, JA, NL, PL, PT with 100% translation parity and indexed positional specifiers.
  9. *Clean-Room Full Suite Regression Execution*:
  • Execute `./gradlew testDebugUnitTest` across all modules to verify 100% test pass rate with 0 regressions.

### TST-MIG-036: **Unified Provider-Aware Manual Cloud Backup, Concurrency Lock & Status Parity, and Dynamic Subtitle Verification Suite** [Verified]
- **Requirement(s)**: `REQ-MIG-036`
- **Component**: **Unified Provider-Aware Manual Cloud Backup, Concurrency Lock & Status Parity, and Dynamic Subtitle Verification Suite**
- **Jira**: ``ATT-4518` / `ATT-4587``
- **Test Description**:
  1. *Provider-Aware Manual Cloud Backup Label & State Tests (`BackupTabContentTest.kt`)*:
  • Verify button label displays `create_and_upload_to_both` when both Dropbox and Google Drive are enabled.
  • Verify button label displays `create_and_upload_to_both` with centered text alignment (`textAlign = TextAlign.Center`) when both Dropbox and Google Drive are enabled [ATT-4587].
  • Verify button label displays `create_and_upload_to_dropbox` when only Dropbox is enabled.
  • Verify button label displays `create_and_upload_to_google_drive` when only Google Drive is enabled.
  • Verify button label displays `create_and_upload_to_cloud` with muted colors (surfaceVariant, 38% alpha) when neither provider is enabled.
  • Verify tapping button when neither provider is enabled triggers informational dialog (`cloud_backup_no_provider_dialog_message`).
  2. *ViewModel uploadToCloud Concurrency & Parity Tests (`BackupRestoreViewModelCloudBackupTest.kt`)*:
  • Verify `uploadToCloud()` acquires `BackupManager.acquireLock()` before creating backup.
  • Verify lock contention with concurrent operation aborts/yields safely.
  • Verify `uploadToCloud()` uploads to all enabled providers (Dropbox, Google Drive, or both) and updates `last_backup_timestamp`, `last_backup_status`, and `last_backup_targets` in SharedPreferences matching `BackupWorker` schema.
  3. *Dynamic Automated Backup Subtitle Tests (`BackupTabContentTest.kt`)*:
  • Verify subtitle displays `automated_backups_summary_both` when both cloud providers are connected.
  • Verify subtitle displays `automated_backups_summary` when only Dropbox is connected.
  • Verify subtitle displays `automated_backups_summary_google_drive` when only Google Drive is connected.
  • Verify subtitle displays `automated_backups_summary_local_only` when neither cloud provider is connected.
  4. *9-Language Localization Parity Audit (`TranslationParityTest.kt`)*:
  • Verify `create_and_upload_to_both`, `create_and_upload_to_google_drive`, `create_and_upload_to_cloud`, `cloud_backup_no_provider_dialog_title`, `cloud_backup_no_provider_dialog_message`, `automated_backups_summary_both`, `automated_backups_summary_google_drive`, `automated_backups_summary_local_only` across EN, DE, ES, FR, IT, JA, NL, PL, PT with 100% translation parity.
  • Verify `create_and_upload_to_both` contains an explicit literal newline preceding `(Dropbox & Google Drive)` across all 9 locales with 100% translation parity [ATT-4587].
  5. *Clean-Room Full Suite Regression Execution*:
  • Execute `./gradlew testDebugUnitTest` verifying 100% test pass rate with zero regressions.

### TST-DAT-001: **Automated Altitude Discovery** [Verified]
- **Requirement(s)**: `REQ-DAT-007`
- **Component**: **Automated Altitude Discovery**
- **Jira**: ``ATT-423``
- **Test Description**: 1. Record/Import a workout starting at Location A (Alt=100m). 2. Record/Import another workout starting at Location A (Alt=110m). 3. Verify the 'Known Locations' database entry for Location A.

### TST-DAT-002: **Precise Altitude Learning** [Verified]
- **Requirement(s)**: `REQ-DAT-007`
- **Component**: **Precise Altitude Learning**
- **Jira**: ``ATT-482``
- **Test Description**: 1. Start workout at Location A (200m). 2. Descend to 100m. 3. Stop workout. 4. Inspect 'Known Locations' DB.

### TST-EXT-001: **Strava Custom Tabs** [Verified]
- **Requirement(s)**: `REQ-EXT-004`
- **Component**: **Strava Custom Tabs**
- **Test Description**: 1. Click "Connect to Strava". 2. Verify that a Custom Tab opens.

### TST-EXT-002: **Strava OAuth Flow** [Verified]
- **Requirement(s)**: `REQ-EXT-005`
- **Component**: **Strava OAuth Flow**
- **Test Description**: 1. Complete Strava authorization. 2. Observe the loading state.

### TST-EXT-003: **Strava Profile Scope & Equipment Synchronization Flow** [Verified]
- **Requirement(s)**: `REQ-EXT-006`
- **Component**: **Strava Profile Scope & Equipment Synchronization Flow**
- **Jira**: ``ATT-588``
- **Test Description**: 1. Verify `StravaHelper.getAuthorizationUrl()` includes `profile:read_all` in the OAuth scope. 2. Provide simulated Strava `/athlete` responses with shoes and bikes. 3. Execute synchronization. 4. Verify equipment is populated in `EquipmentDbHelper` and unlinked duplicate records are avoided. 5. Verify null access token handling.

### TST-EXT-004: **Strava Route Synchronization & Connection Trigger Flow** [Verified]
- **Requirement(s)**: `REQ-EXT-007`
- **Component**: **Strava Route Synchronization & Connection Trigger Flow**
- **Jira**: ``ATT-497` (`ATT-607`)`
- **Test Description**: 1. Simulate Strava connection success (`StravaAuthState.Success`) in `StravaUploadFragment` and verify route synchronization is initiated. 2. Trigger on-demand sync via `updateStravaRoutes` in Strava settings. 3. Provide mock Strava routes payload (`GET /athletes/{id}/routes`) and stream responses (`GET /routes/{id}/streams`). 4. Verify routes are parsed, streams are converted to `PathPoint`s, and records are stored in `RoutesDatabaseManager` with `RouteSource.STRAVA`. 5. Verify timestamp updates in `TrainingApplication`. 6. Verify missing token/athlete ID handling.

### TST-EXT-005: **Automated Strava Upload for Imported TCX Workouts** [Verified]
- **Requirement(s)**: `REQ-EXT-008`
- **Component**: **Automated Strava Upload for Imported TCX Workouts**
- **Jira**: ``ATT-602``
- **Test Description**: 1. Configure Strava upload as enabled (`TrainingApplication.uploadToCommunity(FileFormat.STRAVA)` returns true). 2. Import a valid TCX workout file via `LegacyImportEngine.importFromTcx()`. 3. Verify that an asynchronous upload task is scheduled with `ExportManager`. 4. Verify that `ExportStatusDatabaseManager` records the pending export status for the imported workout. 5. Verify that when Strava upload is disabled, no upload is scheduled. 6. Verify that local database records and statistics remain intact regardless of network status.

### TST-EXT-006: **Strava Data Purge on Deauthorization & Revocation, and Reauthorization Integrity Flow** [Verified]
- **Requirement(s)**: `REQ-EXT-009`
- **Component**: **Strava Data Purge on Deauthorization & Revocation, and Reauthorization Integrity Flow**
- **Jira**: ``ATT-1078``
- **Test Description**: 1. Populate mock Strava tokens, athlete ID, and upload preferences in `SharedPreferences`. 2. Insert mock Strava activity JSON and Strava ID in `StravaUploadDbHelper`. 3. Insert mock starred segments in `SegmentsDatabaseManager`. 4. Insert mock Strava route in `RoutesDatabaseManager`. 5. Insert mock equipment in `EquipmentDbHelper` with `StravaId` and `StravaName`, linked to an ANT+ sensor in `LINKS`. 6. Insert mock native workout in `WorkoutSummariesDatabaseManager` with samples and laps. 7. Execute data purge (simulating user disconnect or refresh token rejection). 8. Verify: tokens and athlete ID removed from `SharedPreferences`; `StravaUploadDbHelper` contains zero Strava activity data or Strava IDs; `SegmentsDatabaseManager` contains zero starred segments; `RoutesDatabaseManager` contains zero Strava routes; `EquipmentDbHelper` equipment row still exists with preserved `_id`, `Name`, and sensor links, but `StravaId` and `StravaName` are `NULL`; native workouts in `WorkoutSummariesDatabaseManager`, samples, and laps remain 100% intact; `WorkManager` has canceled sync workers. 9. Simulate reauthorization: set new mock token, execute `StravaEquipmentSynchronizeThread` with matching bike/shoe names, verify equipment row has `StravaId` re-attached without creating new duplicate rows. 10. In `StravaSettingsDialog`, verify tapping 'Disconnect' triggers the confirmation dialog detailing consequences; verify tapping 'Cancel' dismisses without side effects; verify tapping 'Disconnect' executes deauthorization and purge.

### TST-EXT-007: **Strava Route & Segment 7-Day TTL Cache Retention, Orphan Pruning & Route Preservation Flow** [Verified]
- **Requirement(s)**: `REQ-EXT-010`
- **Component**: **Strava Route & Segment 7-Day TTL Cache Retention, Orphan Pruning & Route Preservation Flow**
- **Jira**: ``ATT-1177``
- **Test Description**: 1. Insert mock Strava route (`RouteSource.STRAVA`) with `synced_at = now - 8 days` and another with `synced_at = now - 1 day` in `RoutesDatabaseManager`. 2. Insert mock local route (`RouteSource.LOCAL_GPX`) with `synced_at = 0` / legacy timestamp. 3. Insert mock starred segment and streams with `synced_at = now - 8 days` and another with `synced_at = now - 2 days` in `SegmentsDatabaseManager`. 4. Execute TTL pruning routine. 5. Verify: expired Strava route (> 7 days) is deleted; fresh Strava route (< 7 days) is retained; expired starred segment and its coordinate streams are deleted; fresh segment is retained; local GPX route is completely untouched. 6. Simulate remote sync with orphan detection: populate active Strava route IDs set excluding a currently cached fresh Strava route; execute orphan pruning; verify missing route is deleted. 7. Test route preservation: take an existing Strava route, invoke `duplicateRouteAsLocal`, verify new route is created with `RouteSource.LOCAL_GPX` and identical geometry/bounds; advance simulated time past 7 days and execute TTL pruning; verify duplicated local route survives while original Strava route is evicted. 8. Verify native workout databases (`WorkoutSummaries.db`, `WorkoutSamples.db`, `Laps.db`) and `Equipment.db` are completely untouched throughout all pruning operations.

### TST-EXT-008: **Strava Token Refresh Concurrency, Expiry Margin, Precise Revocation Discrimination & Header Verification Suite** [Verified]
- **Requirement(s)**: `REQ-EXT-011`
- **Component**: **Strava Token Refresh Concurrency, Expiry Margin, Precise Revocation Discrimination & Header Verification Suite**
- **Jira**: ``ATT-3996``
- **Test Description**:
  1. *Invalid Client Secret Never Purges Data (`TST-EXT-008.1`, `StravaHelperTest.kt`)*:
  • Mock Strava `/oauth/token` endpoint returning HTTP 400 with `client_secret` invalid JSON.
  • Call `StravaHelper.getRefreshedAccessToken()`.
  • Verify result is `null` and `StravaDataPurgeManager.purgeAllStravaData` is NEVER called.
  2. *True Refresh Token Revocation Triggers Data Purge (`TST-EXT-008.2`, `StravaHelperTest.kt`)*:
  • Mock Strava `/oauth/token` returning HTTP 400 with `refresh_token` invalid JSON.
  • Call `StravaHelper.getRefreshedAccessToken()`.
  • Verify result is `null` and `StravaDataPurgeManager.purgeAllStravaData` is invoked.
  3. *Concurrent Token Refresh Serialized & Deduplicated (`TST-EXT-008.3`, `StravaHelperTest.kt`)*:
  • Set token as expired.
  • Launch 10 concurrent threads invoking `StravaHelper.getRefreshedAccessToken()`.
  • Verify exactly 1 network HTTP POST request is executed, and all 10 threads receive the valid token without starvation or ANR.
  4. *5-Minute (300s) Expiry Margin Refreshes Eagerly (`TST-EXT-008.4`, `StravaHelperTest.kt`)*:
  • Set token expiring in 200s (within 300s margin).
  • Call `StravaHelper.getRefreshedAccessToken()`.
  • Verify refresh request is executed.
  5. *Valid Unexpired Token Returns Immediately Without Network (`TST-EXT-008.5`, `StravaHelperTest.kt`)*:
  • Set token expiring in 3600s.
  • Call `StravaHelper.getRefreshedAccessToken()`.
  • Verify cached token is returned and zero network calls are made.
  6. *StravaUploader Aborts Cleanly on Null Token & Avoids Bearer null (`TST-EXT-008.6`, `StravaUploaderTest.kt`)*:
  • Mock `StravaHelper.getRefreshedAccessToken()` returning `null`.
  • Call `updateStravaActivity`, `getStravaJson`, `getStravaJsonArray`.
  • Verify all return `null` immediately and no HTTP request is dispatched with `Authorization: Bearer null`.
  7. *Non-JSON / Malformed Response Defaults to DO NOT PURGE (`TST-EXT-008.7`, `StravaHelperTest.kt`)*:
  • Mock Strava `/oauth/token` returning HTTP 400/502 with HTML content `<html><body>Cloudflare Error</body></html>`.
  • Call `StravaHelper.getRefreshedAccessToken()`.
  • Verify result is `null` and `StravaDataPurgeManager.purgeAllStravaData` is NEVER called.
  8. *Network Timeout Handling Cleanly Returns Null (`TST-EXT-008.8`, `StravaHelperTest.kt`)*:
  • Mock `httpClient` throwing `SocketTimeoutException`.
  • Call `StravaHelper.getRefreshedAccessToken()`.
  • Verify result is `null` and no exceptions escape or purge data.
  9. *Clean-Room Regression Suite Execution (`TST-EXT-008.9`)*:
  • Execute `./gradlew testDebugUnitTest` verifying 100% pass rate.

### TST-EXT-009: **Strava OAuth 2.0 State Parameter CSRF Protection, Structured Repository Scope Exchange, and Legacy Callback Deletion Verification Suite** [Verified]
- **Requirement(s)**: `REQ-EXT-012`
- **Component**: **Strava OAuth 2.0 State Parameter CSRF Protection, Structured Repository Scope Exchange, and Legacy Callback Deletion Verification Suite**
- **Jira**: ``ATT-4022``
- **Test Description**:
  1. *OAuth State Cryptographic Generation Test (`TST-EXT-009.1`, `StravaOAuthStateManagerTest.kt`)*:
  • Call `StravaOAuthStateManager.generateAndSaveState()`.
  • Verify state is a 32-character hexadecimal string, cryptographically random, and persisted in preferences with timestamp.
  2. *Authorization URL State Inclusion Test (`TST-EXT-009.2`, `StravaHelperTest.kt`)*:
  • Call `StravaHelper.getAuthorizationUrl(state)` with test state.
  • Assert `state` query parameter is present and matches the supplied state.
  3. *Valid State Validation & Consumption Test (`TST-EXT-009.3`, `StravaOAuthStateManagerTest.kt`)*:
  • Save state token.
  • Assert `validateAndConsumeState(token)` returns `true`, and immediate retry returns `false` (single-use).
  4. *Mismatched State Rejection Test (`TST-EXT-009.4`, `StravaOAuthStateManagerTest.kt`)*:
  • Save state token A.
  • Assert `validateAndConsumeState("token_B")` returns `false` and clears storage.
  5. *Null / Missing State Rejection Test (`TST-EXT-009.5`, `StravaOAuthStateManagerTest.kt`)*:
  • Save state token.
  • Assert `validateAndConsumeState(null)` and `validateAndConsumeState("")` return `false`.
  6. *Expired State (> 10m) Rejection Test (`TST-EXT-009.6`, `StravaOAuthStateManagerTest.kt`)*:
  • Save state with timestamp $t_{\text{now}} - 601\text{s}$.
  • Assert `validateAndConsumeState(token)` returns `false` due to expiration.
  7. *Uninitiated Flow Rejection Test (`TST-EXT-009.7`, `StravaOAuthStateManagerTest.kt`)*:
  • Ensure no state in storage; assert `validateAndConsumeState("random")` returns `false`.
  8. *Callback Activity Missing State Rejects Exchange Test (`TST-EXT-009.8`, `StravaOAuthCallbackActivityTest.kt`)*:
  • Invoke `StravaOAuthCallbackActivity` with URI `strava://rainerblind.github.io?code=attack_code` (no state).
  • Verify auth state transitions to `StravaAuthState.Error` and zero token exchange is executed.
  9. *Callback Activity Mismatched State Rejects Exchange Test (`TST-EXT-009.9`, `StravaOAuthCallbackActivityTest.kt`)*:
  • Save state A; invoke callback activity with URI `strava://rainerblind.github.io?state=state_B&code=attack_code`.
  • Verify rejection: `StravaAuthState.Error` and zero token exchange executed.
  10. *Callback Activity Valid State Dispatches Repository Scope Exchange Test (`TST-EXT-009.10`, `StravaOAuthCallbackActivityTest.kt`)*:
  • Save state A; invoke callback activity with URI `strava://rainerblind.github.io?state=state_A&code=valid_code`.
  • Verify state consumed, `exchangeCodeForTokenAsync(valid_code)` dispatched in repository scope without `GlobalScope`.
  11. *Callback Activity User Cancellation Error Handling Test (`TST-EXT-009.11`, `StravaOAuthCallbackActivityTest.kt`)*:
  • Invoke callback activity with URI `strava://rainerblind.github.io?error=access_denied`.
  • Verify pending state cleared, error handled cleanly, activity finishes.
  12. *Legacy Class Deletion Contract Test (`TST-EXT-009.12`)*:
  • Verify `BaseOAuthCallbackActivity.java` is absent from repo and project compiles cleanly.
  13. *Clean-Room Regression Suite Execution (`TST-EXT-009.13`)*:
  • Execute `./gradlew testDebugUnitTest` verifying 100% pass rate.

### TST-EXT-012: **Strava OAuth Callback Application ID Scheme Scoping & Intent Disambiguation Test Suite** [Verified]
- **Requirement(s)**: `REQ-EXT-012`
- **Component**: **Strava OAuth Callback Application ID Scheme Scoping & Intent Disambiguation Test Suite**
- **Jira**: ``ATT-4668, ATT-4706``
- **Test Description**:
  1. *Authorization URL Scheme Scoping Test (`TST-EXT-012.1`, `StravaHelperTest.kt`, `StravaOAuthSecurityTest.kt`)*:
  • Call `StravaHelper.getAuthorizationUrl(state)`.
  • Verify `redirect_uri` parameter contains `strava.${BuildConfig.APPLICATION_ID}://rainerblind.github.io`.
  2. *Callback Activity Application ID Scheme Match Test (`TST-EXT-012.2`, `StravaOAuthCallbackActivityTest.kt`, `StravaOAuthSecurityTest.kt`)*:
  • Invoke `StravaOAuthCallbackActivity` with URI `strava.${BuildConfig.APPLICATION_ID}://rainerblind.github.io?state=$validState&code=$validCode`.
  • Verify state is consumed and token exchange is dispatched in repository scope.
  3. *Callback Activity Mismatched Application ID Scheme Rejection Test (`TST-EXT-012.3`, `StravaOAuthCallbackActivityTest.kt`, `StravaOAuthSecurityTest.kt`)*:
  • Invoke `StravaOAuthCallbackActivity` with URI targeting opposite variant (e.g. `strava.com.other.variant://rainerblind.github.io?state=$validState&code=$validCode`).
  • Verify callback is rejected/ignored and activity finishes without consuming state or triggering token exchange.
  4. *Callback Activity Legacy Un-Scoped Scheme Rejection Test (`TST-EXT-012.4`, `StravaOAuthCallbackActivityTest.kt`, `StravaOAuthSecurityTest.kt`)*:
  • Invoke `StravaOAuthCallbackActivity` with legacy un-scoped URI `strava://rainerblind.github.io?state=$validState&code=$validCode`.
  • Verify callback is rejected/ignored and activity finishes without consuming state or triggering token exchange.
  5. *Manifest Intent Filter Scheme Scoping Contract Test (`TST-EXT-012.5`, `StravaOAuthSecurityTest.kt`)*:
  • Verify `AndroidManifest.xml` intent filter for `StravaOAuthCallbackActivity` declares `<data android:scheme="strava.${applicationId}" android:host="rainerblind.github.io" />` without `android:path`.
  6. *Clean-Room Regression Suite (`TST-EXT-012.6`)*:
  • Run `./gradlew testDebugUnitTest` verifying 100% pass rate.

### TST-DAT-003: **Authoritative Altitude Extrema Reconciliation & Self-Healing Verification** [Verified]
- **Requirement(s)**: `REQ-DAT-009`
- **Component**: **Authoritative Altitude Extrema Reconciliation & Self-Healing Verification**
- **Jira**: ``ATT-508``
- **Test Description**:
  1. Construct a workout summary record with decoded altitude stream (e.g., [0.0, 1.0, 2.0, 1.5, 0.5]) and corrupted SQLite extrema (Min = -63.0, Max = 60.0).
  2. Construct a workout summary where stored min is higher than stream min (e.g. stored min = 368.0, stream min = 360.0); verify `reconcileAltitudeExtrema` reconciles min to 360.0 and updates SQLite.
  3. Construct a workout summary where stored max is lower than stream max (e.g. stored max = 375.0, stream max = 385.0); verify `reconcileAltitudeExtrema` reconciles max to 385.0 and updates SQLite.
  4. Verify legitimate workouts matching their stream are not altered.
  5. Execute unit tests in `WorkoutDataMapperAltitudeTest.kt`.

### TST-DAT-004: **Bulk Workout Deletion & Relational Storage Purge Verification** [Verified]
- **Requirement(s)**: `REQ-DAT-010`
- **Component**: **Bulk Workout Deletion & Relational Storage Purge Verification**
- **Jira**: ``ATT-296``
- **Test Description**:
  1. Insert mock workouts into SQLite: Workout A (400 days old), Workout B (370 days old), and Workout C (30 days old) with associated laps, extrema, and sample tables (`workout_samples_<fileBaseName>`).
  2. Execute `WorkoutDeletionHelper.deleteOldWorkouts(daysToKeep = 365, callback)`.
  3. Verify `getBaseFileName` is queried prior to summary deletion so `workout_samples_<fileBaseName>` tables for Workouts A and B are dropped.
  4. Verify all rows in `WorkoutSummaries`, `accumulated_sensors`, `extrema_values`, and `laps` for Workouts A and B are completely deleted.
  5. Verify Workout C (30 days old) is completely preserved with its sample table intact.
  6. Verify progress callback is triggered for each deleted workout ID.
  7. Verify `WorkoutRepository.deleteOldWorkouts` invokes `PeriodsRepository.resyncAllPeriods()` and `WorkoutClusterRepository.refreshClusters(forceCheckIntegrity = true)` post-deletion.
  8. Verify surviving workout clusters keep their lifetime `hitCount` untouched, while unlinked zero-workout orphan clusters are purged.
  9. Execute automated unit tests in `WorkoutDeletionHelperTest.kt` and `WorkoutClusterRepositoryTest.kt`.

### TST-DAT-005: **Period Cache Synchronization on Bulk Deletion Verification** [Verified]
- **Requirement(s)**: `REQ-DAT-011`
- **Component**: **Period Cache Synchronization on Bulk Deletion Verification**
- **Jira**: ``ATT-296``
- **Test Description**:
  1. Populate `WorkoutSummaries` and pre-populate `PeriodSummaries.db` with periods spanning beyond 365 days.
  2. Execute `WorkoutRepository.deleteOldWorkouts(daysToKeep = 365)`.
  3. Verify `PeriodsRepository.resyncAllPeriods()` is executed.
  4. Verify `PeriodSummaries.db` contains 0 records for periods whose underlying workouts were completely purged.
  5. Verify boundary periods have updated metrics matching surviving workouts.
  6. Verify all `longest_workout_id` values point to surviving workouts or are `-1`.
  7. Execute automated unit tests.

### TST-DAT-006: **TCX Lap Serialization, Parsing, Round-Trip & Escaping Verification** [Verified]
- **Requirement(s)**: `REQ-DAT-012`
- **Component**: **TCX Lap Serialization, Parsing, Round-Trip & Escaping Verification**
- **Jira**: ``ATT-892`, `ATT-915`, `ATT-921``
- **Test Description**:
  1. *TCX Export Formatting & Schema Conformance Unit Test (`TCXFileWriterLapTest.kt`)*:
  • Create a mock workout with annotated laps (Lap 1: Name="Warm-up", Desc="10 min easy"; Lap 2: Name="Interval & Hill", Desc="Zone 4 <hard>"; workout description="Morning ride").
  • Execute `TCXFileWriter.doExport(exportInfo)`.
  • Verify generated XML conforms to `TrainingCenterDatabasev2.xsd` with `<Notes>` and `<Extensions>` strictly placed after `</Track>` and before `</Lap>`.
  • Verify Lap 1 contains `<Notes>[Warm-up] 10 min easy</Notes>`.
  • Verify Lap 2 contains XML-escaped `<Notes>[Interval &amp; Hill] Zone 4 &lt;hard&gt;</Notes>`.
  • Verify structured `<Extensions>` contains `<att:LapExtension>` with `<att:Name>` and `<att:Description>` verbatim.
  • Verify `<Activity>` contains `<Notes>Morning ride</Notes>` before `<Creator>`.
  2. *TCX Import Parsing Unit Test (`LegacyImportEngineLapTest.kt`)*:
  • Verify bracket format parsing: `<Notes>[Recovery] Easy spin</Notes>` extracts `name = "Recovery"`, `description = "Easy spin"`.
  • Verify name-only format: `<Notes>[Warm-up]</Notes>` extracts `name = "Warm-up"`, `description = null`.
  • Verify multiline format: extracts line 1 as name and remaining lines as description.
  • Verify structured extension extraction: `<att:Name>` and `<att:Description>` directly populate `ParsedLap`.
  • Verify XML escaping round-trip: characters like `&`, `<`, `>`, `"`, `'` are restored identically.
  • Verify legacy file compatibility: TCX without lap notes imports safely with null name and description.
  3. *Database Insertion & Round-Trip Verification*:
  • Export a workout with custom laps and re-import it via `LegacyImportEngine.importFromTcx`.
  • Query `LapsDatabaseManager.getLaps(importedWorkoutId)` and verify exact equality of lap names and descriptions.
  4. *Regression Verification*:
  • Execute full clean-room unit test suite (`./gradlew testDebugUnitTest`) to ensure zero regressions across all modules.

### TST-DAT-007: **TCX Workout Name & Description Bidirectional Export, Import, Round-Trip & Cluster Protection Verification** [Verified]
- **Requirement(s)**: `REQ-DAT-013`
- **Component**: **TCX Workout Name & Description Bidirectional Export, Import, Round-Trip & Cluster Protection Verification**
- **Jira**: ``ATT-922`, `ATT-924``
- **Test Description**:
  1. *TCX Export Serialization Unit Test (`TCXFileWriterWorkoutNameTest.kt`)*:
  • Create mock workout with custom name (`"Tempo Run & Hills"`), description (`"Zone 3-4 <hard>"`), and laps.
  • Verify `BaseFileWriter.getHeaderData()` populates `workoutName` from `WorkoutSummaries.WORKOUT_NAME`.
  • Execute `TCXFileWriter.doExport(exportInfo)`.
  • Verify XML schema compliance: `<Activity Sport="...">` contains `<Notes>[Tempo Run &amp; Hills] Zone 3-4 &lt;hard&gt;</Notes>` before `<Creator>`.
  • Verify structured `<Extensions>` contains `<att:ActivityExtension>` with `<att:Name>Tempo Run &amp; Hills</att:Name>` and `<att:Description>Zone 3-4 &lt;hard&gt;</att:Description>`.
  • Verify export with name only (`[Name]`) and description only (`Description`).
  2. *TCX Import Deserialization Unit Test (`LegacyImportEngineWorkoutNameTest.kt`)*:
  • Parse TCX with `<att:ActivityExtension>`: verify `workoutName` and `description` are correctly extracted.
  • Parse TCX with standard bracket `<Notes>[Morning Ride] Easy pace</Notes>`: verify name="Morning Ride", desc="Easy pace".
  • Parse TCX with `<Training><Plan><Name>Speed Session</Name></Training>`: verify name="Speed Session".
  • Verify XML character unescaping (`&`, `<`, `>`, `"`, `'`).
  • Verify legacy TCX without workout name gracefully falls back to `fileBaseName`.
  3. *Round-Trip & Cluster Overwrite Immunity Test*:
  • Export workout with custom name `"Interval Session"`.
  • Import exported TCX file via `LegacyImportEngine`.
  • Verify `WorkoutSummaries.WORKOUT_NAME` equals `"Interval Session"`.
  • Run `WorkoutClusterEngine.assignClusterToWorkout()` on the imported workout: verify `WORKOUT_NAME` remains `"Interval Session"` and is NOT overwritten by the cluster name.
  4. *Clean-Room Regression Verification*:
  • Execute full unit test suite (`./gradlew testDebugUnitTest`) to ensure zero regressions across all modules.

### TST-DAT-008: **Internet Digital Elevation Model (DEM) Reference Altitude Retrieval, Schema V5, Healing & Resilience Test** [Verified]
- **Requirement(s)**: `REQ-DAT-014`
- **Component**: **Internet Digital Elevation Model (DEM) Reference Altitude Retrieval, Schema V5, Healing & Resilience Test**
- **Jira**: ``ATT-1278``
- **Test Description**:
  1. *Nominal DEM API Retrieval Unit Test (`ElevationServiceTest.kt`)*:
  • Mock Open-Meteo 200 OK response with `{"elevation": [312.5]}`.
  • Invoke `ElevationService.fetchElevation(48.13715, 11.57612)`.
  • Verify returned elevation is 312.5m, coordinates are quantized to 5 decimal places, and result encapsulates `ElevationResult.Success`.
  2. *Spatial Geofence Caching & Quantization Test (`KnownLocationsDatabaseManagerTest.kt`)*:
  • Insert a location at coordinate $C_1$ with radius 200m and altitude 312.5m.
  • Query `getMyLocation` with coordinate $C_2$ located 50m away ($< 200\text{m}$).
  • Verify cache hit returns the existing location with 312.5m.
  • Verify that coordinates with floating-point jitter ($52.5200001$ vs $52.5200004$) quantize to identical 5-decimal representations.
  3. *HTTP Rate-Limit (429) & Backoff Test (`ElevationServiceTest.kt`)*:
  • Mock 429 Too Many Requests response.
  • Verify `ElevationService` handles error cleanly, returns `ElevationResult.RateLimited`, and activates exponential backoff.
  4. *Server Error (503/5xx) & Circuit Breaker Test (`ElevationServiceTest.kt`)*:
  • Mock 503 Service Unavailable response.
  • Verify `ElevationService` returns `ElevationResult.ServerError`, trips the circuit breaker for 5 minutes, and prevents subsequent outbound queries during cooldown.
  5. *Timeout & Offline Fallback Test (`ElevationServiceTest.kt`)*:
  • Simulate socket timeout exceeding 5 seconds / IOException.
  • Verify `ElevationResult.NetworkError` is returned and `AltitudeFromPressureDevice` falls back to GPS altitude with `source = GPS_FALLBACK`.
  6. *Database Schema V4 to V5 Atomic Upgrade Test (`KnownLocationsDatabaseManagerTest.kt`)*:
  • Create a V4 database table with legacy schema.
  • Trigger `onUpgrade(db, 4, 5)`.
  • Verify `is_locked` (default 0) and `source` (default 'LEGACY_RAW') columns are added without data loss or table recreation.
  • Verify adherence to `REQ-DAT-008` (framework automatic transaction wrapper).
  7. *Locked Location Immutability Test (`KnownLocationsDatabaseManagerTest.kt`)*:
  • Set `is_locked = 1` on an existing location.
  • Invoke `learnLocation` with a differing altitude.
  • Verify the stored altitude and hitCount remain strictly unchanged.
  8. *Legacy Location Batch Healing Test (`KnownLocationsDatabaseManagerTest.kt`)*:
  • Trigger batch healing for unlocked `LEGACY_RAW` locations.
  • Verify Open-Meteo multi-coordinate query returns DEM elevations, updates SQLite rows to `source = INTERNET_DEM`, and leaves locked locations untouched.
  9. *Clean-Room Regression Suite*:
  • Execute full unit test suite (`./gradlew testDebugUnitTest`) to ensure zero regressions across all modules.

### TST-DAT-009: **Stable Reference Altitude Preservation, Hit Count Tracking & Concurrency Test** [Verified]
- **Requirement(s)**: `REQ-DAT-007`
- **Component**: **Stable Reference Altitude Preservation, Hit Count Tracking & Concurrency Test**
- **Jira**: ``ATT-1366``
- **Test Description**:
  1. *Zero Altitude Mutation Unit Test (`KnownLocationsDatabaseManagerTest.kt`)*:
  • Insert an existing location with reference altitude 520.0m, `hitCount = 1`, and `source = INTERNET_DEM`.
  • Invoke `learnLocation(pos, 480.0, ExtremaType.START)`.
  • Verify that the stored altitude remains strictly 520.0m and `hitCount` increments to 2.
  2. *Locked Location Immutability Test (`KnownLocationsDatabaseManagerTest.kt`)*:
  • Verify that for locked locations (`is_locked = 1`), `learnLocation()` strictly preserves altitude and metadata.
  3. *Multi-Threaded Concurrency Test (`KnownLocationsDatabaseManagerTest.kt`)*:
  • Concurrently trigger `learnLocation()` and `upsertLocationByGeofence()` across multiple worker threads using `CountDownLatch`.
  • Verify that SQLite transaction boundaries prevent TOCTOU race conditions and guarantee exactly one spatial record exists without duplicate rows.
  4. *Sensor Initialization Race Elimination Test (`AltitudeFromPressureDeviceTest.kt`)*:
  • Trigger `initPressureSensor()` with `myLocation == null`.
  • Verify `fetchDemOrFallbackAsync()` is queued without synchronously calling `learnLocation()` to insert an uncalibrated `AUTO_LEARNED` entry.
  5. *Clean-Room Regression Suite*:
  • Execute `./gradlew testDebugUnitTest` to ensure zero regressions across all modules.

### TST-DAT-010: **Decoupled Altimeter Calibration and Authoritative Workout Start Counting Verification** [Verified]
- **Requirement(s)**: `REQ-DAT-015`
- **Component**: **Decoupled Altimeter Calibration and Authoritative Workout Start Counting Verification**
- **Jira**: ``ATT-1447`, `ATT-1468`, `ATT-1469`, `ATT-1474``
- **Test Description**:
  1. *Sensor Warmup Read-Only Isolation Unit Test (`AltitudeFromPressureDeviceTest.kt`)*:
  • Configure mock `KnownLocationsDatabaseManager` with a known location.
  • Trigger `initPressureSensor()` with valid GPS coordinates and raw pressure.
  • Verify that `knownLocationsDb.getMyLocation(pos)` is invoked and `setAltitudeCorrection(refAlt)` is applied.
  • Verify that `knownLocationsDb.learnLocation(...)` is NEVER invoked (invocation count = 0).
  2. *Dedicated Workout Start Recording Unit Tests (`KnownLocationsDatabaseManagerTest.kt`)*:
  • Existing location match: Insert location with `hitCount = 3`. Call `recordWorkoutStart(pos, alt)`. Verify `hitCount` increments to 4 and altitude/coordinates remain intact.
  • Locked location match: Insert location with `is_locked = 1, altitude = 520.0, hitCount = 2`. Call `recordWorkoutStart(pos, 480.0)`. Verify `hitCount` increments to 3 and stored altitude remains 520.0m.
  • Novel location discovery: Call `recordWorkoutStart(novelPos, alt)` for position $> 200\text{m}$ from all known locations. Verify a new row is created with `hitCount = 1`, geocoded name, and reference elevation.
  • Null coordinate resilience: Call `recordWorkoutStart(null, alt)`. Verify method returns cleanly without error.
  • Transaction serialization: Verify all database operations execute within SQLite transaction boundaries.
  3. *TrackerService Workout Start Lifecycle Unit Tests (`TrackerServiceWorkoutStartTest.kt`)*:
  • Normal workout start: Trigger `sampleAndWriteToDb()` with `mStartType == START_NORMAL` and valid GPS coordinates. Verify `recordWorkoutStart` is dispatched once on `mDbExecutor` and subsequent GPS samples do NOT dispatch additional calls.
  • Resume neutrality: Initialize workout with `RESUME_BY_USER` or `RESUME_SERVICE_RECREATION`. Trigger `sampleAndWriteToDb()` with GPS coordinates. Verify `recordWorkoutStart` is NEVER invoked.
  4. *On-Device Pixel 10 End-to-End Verification*:
  • Note the start count of the current location in "Lieblingsorte".
  • Force-stop and re-open the app multiple times without starting a workout; verify start count remains strictly unchanged.
  • Start a real workout session, wait for GPS fix, and end session; verify start count increments by exactly 1.
  5. *Clean-Room Full Suite Regression Execution*:
  • Execute `./gradlew testDebugUnitTest` across all modules to verify 100% test pass rate with 0 regressions.

### TST-DAT-011: **Authoritative Workout Start Count Self-Healing Reconciliation & Reactive Presentation Verification** [Verified]
- **Requirement(s)**: `REQ-DAT-016`
- **Component**: `KnownLocationsDatabaseManager.java`, `KnownLocationsRepository.kt`, `WorkoutSummariesDatabaseManager.java`, `RoutesDatabaseManager.kt`, `RoutesRepository.kt`, `WorkoutDeletionCoordinator.kt`, `KnownLocationsViewModel.kt`
- **Jira**: ``ATT-1734``, ``ATT-1780``, ``ATT-1781``, ``ATT-10487``
- **Test Description**:
  1. *Database Self-Healing Reconciliation, Orphan Pruning & Route Start-Point Exemption Unit Tests (`KnownLocationsDatabaseManagerTest.kt`, `KnownLocationsRepositoryTest.kt`, `RoutesDatabaseManagerOptimizationTest.kt`)*:
  • Reconcile bloated count: Insert location with historical `hitCount = 625` and provide 5 matching start locations within its 200m radius. Verify `hitCount` updates to 5.
  • Unmatched start locations: Verify coordinates $>200\text{m}$ do not increment or match the location.
  • DEM upsert non-mutation: Call `upsertLocationByGeofence()` on existing location with `hitCount = 10`. Verify altitude updates but `hitCount` remains 10.
  • Orphan pruning & exemptions: Verify non-manual, unlocked, non-home location with `0` matching workout starts and no Route starting within `d <= loc.radius` is deleted from `StartLocation2Altitude.db`, while `MANUAL_USER`, `isLocked`, `isHome`, and Route-anchored (`d <= loc.radius`) locations are preserved.
  • Fail-safe guard: Verify `0` rows are pruned when `WorkoutSummariesDatabaseManager` or `RoutesDatabaseManager` is unavailable (`null`) or throws during reconciliation.
  • `RoutesDatabaseManager.getAllRouteStartLocations()`: Verify lightweight query returns strictly the first point (`MIN(id)`) per stored route in `Routes.db`.
  2. *Workout Start Extraction & Post-Deletion Trigger Unit Tests (`WorkoutSummariesDatabaseManagerTest.kt`, `WorkoutDeletionCoordinatorTest.kt`, `RoutesRepositorySyncTest.kt`, `RoutesRepositoryActiveNavigationTest.kt`)*:
  • Insert workout extrema records (`TABLE_EXTREMA_VALUES` with `SENSOR_TYPE == LATITUDE` and `EXTREMA_TYPE == START`). Call `getAllWorkoutStartLocations()`. Verify returned list matches non-null start coordinates and propagates errors instead of returning empty on closed/broken DB.
  • Verify `WorkoutDeletionCoordinator` and `RoutesRepository` invoke `KnownLocationsRepository.reconcileHitCounts()` after workout/route deletion.
  3. *Manual Creation Initial Start Count & Reactive ViewModel Starts Counting Unit Tests (`KnownLocationsManualCalibrationTest.kt`, `KnownLocationsRepositoryTest.kt`, `KnownLocationsViewModelTest.kt`)*:
  • Verify manual creation via `+` FAB (`KnownLocationsRepository.addLocation`) and Cockpit manual calibration (`upsertLocationByGeofence` with `MANUAL_USER`) initialize `HIT_COUNT = 0` and immediately reconcile against existing workout starts (`0 Starts` when 0 workouts started there, never transient `1 Start`).
  • Verify `uiState.value.startsByLocationId` computes matching workout counts for each location, sort order `STARTS` orders descending by actual starts count, and workout deletion from `WorkoutRepository` immediately updates `startsByLocationId` reactively.
  4. *9-Language Localization & Plurals Parity Audit*:
  • Verify `R.plurals.known_locations_starts` across all 9 locales (EN, DE, ES, FR, IT, JA, NL, PL, PT).
  5. *Clean-Room Full Suite Regression Execution*:
  • Execute `./gradlew testDebugUnitTest` across all modules verifying 0 test failures.

### TST-DAT-012: **Workout Origin Source Provenance Verification** [Verified]
- **Requirement(s)**: `REQ-DAT-017`
- **Component**: **Workout Origin Source Provenance Verification**
- **Jira**: ``ATT-2186``
- **Test Description**:
  1. *Database Schema Evolution & Historical Default Unit Test (`WorkoutSummariesDatabaseSourceMigrationTest.kt`)*:
  • Initialize SQLite database at schema version 23 containing workouts without `source` column.
  • Execute `dbHelper.onUpgrade(db, 23, 24)`.
  • Verify column `source` exists and all historical workouts return `"TRACKED"`.
  • Verify new insert with `source = "TCX"` persists and queries successfully.
  2. *Domain Mapping & Parser Robustness Unit Test (`WorkoutDataSourceMappingTest.kt`)*:
  • Mock Cursor with various `source` values (`"TRACKED"`, `"TCX"`, `"GPX"`, `"FIT"`, `null`, `"INVALID"`).
  • Verify `WorkoutDataMapper.fromCursor` maps valid strings to enum and falls back safely to `TRACKED` for null/invalid.
  • Verify `workoutData.headerData.source` strictly matches `workoutData.source`.
  3. *Ingestion Tagging Unit Test (`WorkoutIngestionSourceTaggingTest.kt`)*:
  • Import TCX stream via `LegacyImportEngine` -> verify `source = 'TCX'`.
  • Import GPX stream via `LegacyImportEngine` -> verify `source = 'GPX'`.
  4. *Visual Contract & Badge Visibility Unit Test (`WorkoutHeaderSourceBadgeVisualContractTest.kt`)*:
  • Render `WorkoutHeader` with `source = TRACKED`: verify origin badge is absent.
  • Render with `source = TCX`, `GPX`, `FIT`: verify badge is displayed with correct localized label and tonal container.
  5. *9-Language Localization Parity Audit (`TranslationParityTest.kt`)*:
  • Verify `workout_source_tracked`, `workout_source_tcx`, `workout_source_gpx`, `workout_source_fit` across EN, DE, ES, FR, IT, JA, NL, PL, PT.
  6. *Clean-Room Full Suite Regression Execution*:
  • Execute `./gradlew testDebugUnitTest` verifying 0 test failures.

### TST-DAT-013: **Full-Telemetry FIT Workout Exporter via Garmin FIT SDK Verification** [Verified]
- **Requirement(s)**: `REQ-DAT-018`
- **Component**: **Full-Telemetry FIT Workout Exporter via Garmin FIT SDK Verification**
- **Jira**: ``ATT-1827``, ``ATT-10079``
- **Test Description**:
  1. *Binary FIT File Structure & Header Unit Tests (`FitFileWriterTest.kt`)*:
  • Initialize mock workout database with full sensor stream (GPS, altitude, HR, speed, distance, cadence, power, temperature).
  • Execute `FitFileWriter.writeFile()`.
  • Verify file exists in export directory, starts with valid 14-byte FIT header, contains ".FIT" signature, and valid 2-byte CRC.
  • Decode file via official `com.garmin.fit.Decode` parser verifying 0 decoding errors.
  2. *FIT Message Hierarchy, Telemetry & Sport/SubSport Mapping Unit Tests (`FitFileWriterTest.kt`, `ExportSportMapperTest.kt`)*:
  • `FileIdMesg`: Verify `type == File.ACTIVITY`, `manufacturer == Manufacturer.DEVELOPMENT`, `product == 1`, `serialNumber == 1L`.
  • `ActivityMesg`: Verify `timestamp` matches workout end time, `totalTimerTime` matches elapsed active seconds, `numSessions == 1`.
  • `SessionMesg` & `LapMesg`: Verify `startTime`, `totalElapsedTime`, `totalDistance`, canonical `sport`/`subSport` (`Sport.CYCLING` + `SubSport.GRAVEL_CYCLING` for Gravel, `SubSport.MOUNTAIN` for MTB, `SubSport.INDOOR_CYCLING` for indoor cycling, `SubSport.GENERIC` for Bike; `Sport.HIKING` + `SubSport.GENERIC` for Hike; `Sport.WALKING` + `SubSport.GENERIC`/`INDOOR_WALKING` for Walk; `Sport.RUNNING` + `SubSport.TREADMILL`/`GENERIC` for Run; `Sport.SWIMMING` + `SubSport.LAP_SWIMMING`/`GENERIC` for Swim), summary averages and extrema match workout summary.
  • `LapMesg`: Verify sequential laps match `Laps.db` entries with correct start times, durations, distances, and averages.
  • `RecordMesg`: Verify sequential records match `samplesTable` entries. Verify latitude/longitude are accurately converted to semicircles ($\text{round}(\text{deg} \times 2^{31} / 180)$).
  • Indoor / Missing GPS Fallback: Verify that for indoor workouts or records with NaN/missing coordinates, `positionLat` and `positionLong` fields are omitted while HR, cadence, and power are encoded without interruption.
  3. *Export Subsystem & UI Integration Unit Tests (`ExportManagerFitTest.kt`, `ExportSettingsDialogTest.kt`)*:
  • Verify `ExportManager.getExporter(FileFormat.FIT)` instantiates `FitFileWriter`.
  • Verify `FileFormat.FIT` in `STANDARD_FILE_FORMATS` and `ExportType.DROPBOX`.
  • Verify `TrainingApplication.exportToFIT()` / `setExportToFIT()` correctly manipulates `SP_EXPORT_FIT` preference.
  • Verify `ExportSettingsDialog` renders FIT toggle and persists state on save.
  4. *9-Language Localization Audit (`TranslationParityTest.kt`)*:
  • Verify string resource `FIT` (`<string name="FIT" translatable="false">FIT</string>`) is defined.
  5. *Clean-Room Full Suite Regression Execution*:
  • Execute `./gradlew testDebugUnitTest` verifying 100% pass rate with 0 regressions.

### TST-DAT-014: **External FIT Workout Importer with Duplicate Detection & Sport Mapping Verification** [Verified]
- **Requirement(s)**: `REQ-DAT-019`
- **Component**: **External FIT Workout Importer with Duplicate Detection & Sport Mapping Verification**
- **Jira**: ``ATT-1828``, ``ATT-10079``
- **Test Description**:
  1. *Binary FIT Decoding & Telemetry Ingestion Unit Tests (`LegacyImportEngineFitTest.kt`)*:
  • Initialize mock binary FIT file with `FileEncoder` containing `FileIdMesg`, `SessionMesg` (`Sport.CYCLING`), 2 `LapMesg` intervals, and 10 `RecordMesg` trackpoints with GPS, barometric altitude, speed, distance, HR, cadence, power, and temperature.
  • Execute `LegacyImportEngine.importFromFit(context, fitFile)`.
  • Verify return value is `true` (`ImportStatus.SUCCESS`).
  • Verify `WorkoutSummaries` row is created with matching `TIME_START`, `FINISHED = 1`, and `SOURCE == 'FIT'`.
  • Verify dynamic sample table in `WorkoutSamplesDatabaseManager` contains 10 rows with accurate telemetry.
  • Verify semicircles coordinates scale accurately back to degrees within $10^{-6}$ precision.
  • Verify laps in `LapsDatabaseManager` contain 2 intervals matching lap timestamps and distances.
  2. *Indoor / Missing GPS Null-Safety Unit Tests (`LegacyImportEngineFitTest.kt`)*:
  • Generate binary FIT file with trackpoints omitting `positionLat` and `positionLong` (indoor trainer session).
  • Verify import succeeds (`ImportStatus.SUCCESS`) without throwing SQLite constraint errors; verify HR, cadence, and power are persisted.
  3. *Sport & Subsport Mapping Unit Tests (`FitSportMappingTest.kt`)*:
  • Verify `Sport.CYCLING` -> `BSportType.BIKE`.
  • Verify `Sport.RUNNING` / `WALKING` / `HIKING` -> `BSportType.RUN`.
  • Verify `Sport.FITNESS_EQUIPMENT` with `SubSport.INDOOR_CYCLING` -> `BSportType.BIKE`, `INDOOR_RUNNING` -> `BSportType.RUN`.
  • Verify `Sport.SWIMMING` / other -> `BSportType.OTHER` or `UNKNOWN`.
  4. *Multi-Dimensional Deduplication Unit Tests (`LegacyImportEngineFitTest.kt`)*:
  • Import FIT workout -> verify `ImportStatus.SUCCESS`.
  • Import identical file again -> verify `ImportStatus.DUPLICATE_SKIPPED`.
  • Rename file with identical start time -> verify `ImportStatus.DUPLICATE_SKIPPED`.
  • Import file with start time shifted by 60s (within 180s threshold) for same sport -> verify `ImportStatus.DUPLICATE_SKIPPED`.
  • Import file with start time shifted by 600s -> verify `ImportStatus.SUCCESS`.
  5. *Batch Processing & UI Integration Unit Tests (`BackupRestoreViewModelFitTest.kt`)*:
  • Invoke `viewModel.importFitFiles(context, uris)` with a batch of 4 URIs (2 new, 1 duplicate, 1 corrupted).
  • Verify `UiState.Success` contains summary counting 2 imported, 1 skipped duplicate, and 1 failed.
  • Verify reactive post-import sync (`WorkoutRepository.loadAllWorkouts`, `refreshClusters`).
  6. *9-Language Localization Audit (`TranslationParityTest.kt`)*:
  • Verify all newly added strings (`import_fit_files_title`, `import_fit_files_description`, `import_fit_button`, `fit_import_summary`, etc.) exist across all 9 supported locales (EN, DE, ES, FR, IT, JA, NL, PL, PT).
  7. *Clean-Room Full Suite Regression Execution*:
  • Execute `./gradlew testDebugUnitTest` verifying 100% pass rate with 0 regressions.

### TST-DAT-015: **Google Drive Workout Export and Database Backup Integration Verification** [Verified]
- **Requirement(s)**: `REQ-DAT-020`
- **Component**: **Google Drive Workout Export and Database Backup Integration Verification**
- **Jira**: ``ATT-1306``
- **Test Description**:
  1. *Native Google Sign-In & Verified Token Exchange Unit Tests (`GoogleDriveAuthSafetyTest.kt`, `GoogleDriveAuthManagerTest.kt`)*:
  • Verify `GoogleDriveAuthManager.getSignInOptions()` configures `GoogleSignInOptions` requesting `Scope("https://www.googleapis.com/auth/drive.file")` and email.
  • Verify `GoogleDriveAuthManager.acquireBearerToken()` executes `GoogleAuthUtil.getToken` on `Dispatchers.IO` and returns verified Bearer token.
  • Verify strict prohibition of mock/manual text dialog inputs: credentials persist IF AND ONLY IF Google Play Services authentication succeeds.
  • Test unlinked credential handling: verify `TrainingApplication.getGoogleDriveAuthToken()` returns `null` safely without `NullPointerException`.
  • Test disconnect flow: verify `signOut()`, `revokeAccess()`, `GoogleAuthUtil.clearToken()`, and credential deletion clear all state and suspend sync.
  2. *Google Drive Client & REST API Unit Tests (`GoogleDriveClientTest.kt`)*:
  • Mock OkHttpClient and enqueue responses for root folder lookup, folder creation (`aTrainingTracker`, `Workouts`, `Backups`), and multipart file upload.
  • Verify Bearer authorization token header injection on all requests.
  • Verify folder hierarchy resolution idempotency: existing folder ID reused; new folder created with parent ID.
  • Verify multipart upload body contains metadata JSON and binary stream.
  • Verify file download stream writing directly to destination file.
  3. *Google Drive Uploader Unit Tests (`GoogleDriveUploaderTest.kt`)*:
  • Initialize `GoogleDriveUploader` with mock context.
  • Test unlinked credential handling: verify returns `ExportResult(false, false, ...)` without throwing exceptions.
  • Test file existence guard: verify missing local file returns failure.
  • Test successful upload: verify file is read and uploaded to `aTrainingTracker/Workouts/` and `ExportResult(true, ...)` is returned.
  4. *Google Drive Backup Manager Unit Tests (`GoogleDriveBackupManagerTest.kt`)*:
  • Test `uploadBackup`: verify `.attbackup` file is uploaded to `aTrainingTracker/Backups/` returning `true`.
  • Test `downloadBackup`: verify destination file is populated and returns `true`.
  • Test unlinked / error resilience: verify returns `false` safely.
  5. *Export Subsystem & WorkManager Integration Unit Tests (`ExportManagerGoogleDriveTest.kt`)*:
  • Verify `ExportType.GOOGLE_DRIVE` supported formats include `CSV`, `GC`, `GPX`, `TCX`, `FIT`.
  • Verify `ExportManager.getExporter` instantiates `GoogleDriveUploader` for `ExportType.GOOGLE_DRIVE`.
  • Verify Wi-Fi constraint: when `googleDriveOnlyWifi == true`, work request constraint enforces `NetworkType.UNMETERED`.
  6. *Backup Worker & ViewModel Integration Unit Tests (`BackupWorkerGoogleDriveTest.kt`, `BackupRestoreViewModelGoogleDriveTest.kt`)*:
  • Verify `BackupWorker.doWork` initiates backup when Google Drive backup is enabled.
  • Verify independent cloud service execution: failure in Dropbox does not prevent Google Drive backup upload.
  • In `BackupRestoreViewModel`, verify `uploadToGoogleDrive` and `restoreFromGoogleDrive` dispatch appropriate states (`Loading`, `Success`, `Error`).
  7. *Settings & Navigation Bottom Sheet Contract & Error Mapping Tests (`ModalBottomSheetDialogsIntegrityTest.kt`, `GoogleDriveAuthErrorMappingTest.kt`)*:
  • Verify `GoogleDriveSettingsDialogKt` exists and exposes `@Composable fun GoogleDriveSettingsDialog(onDismiss: () -> Unit)` with native sign-in launcher integration.
  • Verify `GoogleDriveSettingsDialogFragment` extends `AppBottomSheetDialogFragment`.
  • Verify `R.id.drawer_google_drive` maps to `SettingsBottomSheetType.GOOGLE_DRIVE`.
  • Verify `GoogleDriveAuthErrorMapping`: status 10 (`DEVELOPER_ERROR`) maps to localized developer setup string; network errors map to localized network message; unknown status codes map to localized generic failure.
  • Verify disconnected UI state: when `isConnected == false`, sync toggles are conditionally suppressed/inactive and onboarding connect prompt is shown.
  8. *9-Language Localization & Plurals Parity Audit (`TranslationParityTest.kt`)*:
  • Verify string resources (`google_drive`, `google_drive_connect`, `google_drive_disconnect`, `google_drive_connected_status`, `google_drive_disconnected_status`, `google_drive_error_developer_config`, `google_drive_error_network`, `google_drive_error_generic`, `google_drive_connect_prompt`, `upload_workouts_to_google_drive`, `upload_backup_to_google_drive`, `google_drive_only_wifi`, etc.) and plurals (`export_notification__detail__GoogleDrive_waiting`, `ongoing`, `success`, `failed`) exist across EN, DE, ES, FR, IT, JA, NL, PL, PT.
  9. *Clean-Room Full Suite Regression Execution*:
  • Execute `./gradlew testDebugUnitTest` verifying 100% pass rate with 0 regressions.

### TST-DAT-016: **Workout Origin Source Batch Mapping Symmetry Verification** [Verified]
- **Requirement(s)**: `REQ-DAT-021`
- **Component**: **Workout Origin Source Batch Mapping Symmetry Verification**
- **Jira**: ``ATT-2387``
- **Test Description**:
  1. *Batch & Snapshot Symmetrical Mapping Unit Tests (`WorkoutDataSourceMappingTest.kt`)*:
  • Initialize mock cursors for all source types (`TCX`, `GPX`, `FIT`, `TRACKED`, `null`, `'INVALID'`).
  • Verify `WorkoutDataMapper.readCursorSnapshot(cursor)` extracts `source` into `RawCursorSnapshot.source`.
  • Verify `WorkoutDataMapper.fromSnapshot(snapshot, batch)` propagates `snapshot.source` to `WorkoutData.source` and `WorkoutData.headerData.source`.
  • Verify `WorkoutDataMapper.fromCursor(cursor, batch)` yields `WorkoutData.source` identically to single-item `fromCursor(cursor)`.
  • Verify default fallback to `WorkoutSource.TRACKED` for null, blank, or invalid strings across all mapping methods.
  2. *Architectural Mapping Symmetry Contract Test (`WorkoutDataMappingSymmetryTest.kt`)*:
  • Verify adherence to ASPICE Rule 20.
  • Inspect all column extraction operations in `fromCursor(cursor)` and verify corresponding fields are declared in `RawCursorSnapshot`, extracted in `readCursorSnapshot`, and mapped in `fromSnapshot`.
  3. *Clean-Room Full Suite Regression Execution*:
  • Execute `./gradlew testDebugUnitTest` verifying 100% pass rate with 0 regressions.

### TST-DAT-017: **Google Drive Background Token Refresh, 401 Re-Authentication, Folder Concurrency Synchronization & Diagnostics Verification** [Verified]
- **Requirement(s)**: `REQ-DAT-022`
- **Component**: **Google Drive Background Token Refresh, 401 Re-Authentication, Folder Concurrency Synchronization & Diagnostics Verification**
- **Jira**: ``ATT-2631``
- **Test Description**:
  1. *Automatic 401 Token Refresh & Request Retry Unit Tests (`GoogleDriveClientTest.kt`)*:
  • Mock OkHttpClient returning HTTP 401 on initial request and HTTP 200 on retry.
  • Verify `GoogleDriveClient` detects 401, invokes `tokenRefresher()`, updates Authorization header, and transparently retries request.
  • Verify `lastHttpCode` and `lastErrorMessage` capture failure diagnostics when refresh fails.
  2. *Process-Wide Concurrency & Shared Cache Unit Tests (`GoogleDriveClientTest.kt`)*:
  • Execute concurrent/sequential `ensureFolderHierarchy` calls across separate `GoogleDriveClient` instances (`testEnsureFolderHierarchy_concurrentCalls_sharesGlobalCacheWithoutDuplicateCreations`).
  • Verify `globalFolderIdCache` and `hierarchyLock` prevent duplicate folder creation requests, creating the folder exactly once in Google Drive.
  3. *Canonical Root Folder Creation Unit Tests (`GoogleDriveClientTest.kt`)*:
  • Verify `createFolder` with `parentId == "root"` or blank omits `parents` array in request body.
  • Verify child folder creation passes `parents: [parentId]`.
  4. *Database Backup Manager Token Refresher Unit Tests (`GoogleDriveBackupManagerTest.kt`)*:
  • Verify `clientProvider(context)` wires `tokenRefresher` using `GoogleDriveAuthManager.refreshTokenSync`.
  5. *Actionable Localized Error Reporting Unit Tests (`GoogleDriveUploaderTest.kt`)*:
  • Verify `GoogleDriveUploader` returns localized string `R.string.google_drive_error_auth_expired` on HTTP 401.
  • Verify `GoogleDriveUploader` returns localized string `R.string.google_drive_error_api_disabled` on HTTP 403 with `SERVICE_DISABLED` or `accessNotConfigured`.
  • Verify generic folder errors return `R.string.google_drive_error_folder_hierarchy` with HTTP status suffix.
  6. *9-Language Localization Audit (`TranslationParityTest.kt`)*:
  • Verify `google_drive_error_auth_expired`, `google_drive_error_api_disabled`, and `google_drive_error_folder_hierarchy` exist across all 9 supported locales (EN, DE, ES, FR, IT, JA, NL, PL, PT).
  7. *On-Device Live Verification*: Completed on physical Google Pixel 10 (`66020DLCR002FL`) verifying successful FIT and TCX export uploads to `aTrainingTracker/Workouts`.
  8. *Clean-Room Full Suite Regression Execution*:
  • Execute `./gradlew testDebugUnitTest` verifying 100% pass rate with 0 regressions.

### TST-DAT-018: **Raw GPS Track Douglas-Peucker Simplification and Scalar Stream Downsampling Verification** [Verified]
- **Requirement(s)**: `REQ-DAT-023`
- **Component**: **Raw GPS Track Douglas-Peucker Simplification and Scalar Stream Downsampling Verification**
- **Jira**: ``ATT-2667``
- **Test Description**:
  1. *Import Engine Polyline Simplification Unit Test (`LegacyImportEngineSimplificationTest.kt`)*:
  • Construct a synthetic GPS route of 7,200 points with straight segments and curves.
  • Run `recalculateStats()` via `LegacyImportEngine`.
  • Verify `WorkoutSummaries.MAP_POLYLINE` decodes to ~150–350 points, demonstrating >90% point reduction.
  • Verify start and end points and apex curve vertices are preserved within 10.0m tolerance.
  2. *Scalar Stream Downsampling Unit Test (`LegacyImportEngineSimplificationTest.kt`)*:
  • Provide 7,200 altitude and distance samples to `recalculateStats()`.
  • Verify `ALTITUDE_STREAM` and `DISTANCE_STREAM` contain exactly $7200 / 20 = 360$ samples.
  • Verify delta encoding matches `NumericalEncodingUtils`.
  • Verify short workouts (< 20 points) retain at least 1 sample without crashing.
  3. *Live Tracking Raw Point Collection Unit Test (`LiveWorkoutSessionTest.kt`)*:
  • Feed 100 sequential 1 Hz `LatLng` fixes to `LiveWorkoutSession.recordStreamPoint()`.
  • Verify `getRawLatLngs()` contains all 100 raw fixes.
  • Verify `getSampledLatLngs()` contains exactly 5 points (1 point per 20 seconds).
  4. *TrackerService Finalization Unit Test (`TrackerServiceFinalizePolylineTest.kt`)*:
  • Mock active `LiveWorkoutSession` with 500 raw points on a straight-and-turn course.
  • Invoke `finalizeLiveSession()`.
  • Verify the simplified polyline written to `WorkoutSummaries.MAP_POLYLINE` uses `PolyUtil.simplify(rawLatLngs, 10.0)` and contains significantly fewer points than raw points while retaining curve fidelity.
  5. *Clean-Room Regression Suite*:
  • Run `./gradlew testDebugUnitTest` verifying 0 test failures.

### TST-DAT-019: **Google Drive Format-Specific Directory Organization for Workout Exports and Imports Verification** [Verified]
- **Requirement(s)**: `REQ-DAT-024`
- **Component**: **Google Drive Format-Specific Directory Organization for Workout Exports and Imports Verification**
- **Jira**: ``ATT-3168``
- **Test Description**:
  1. *Format-Specific Destination Resolution Unit Tests (`GoogleDriveUploaderTest.kt`)*:
  • Mock `GoogleDriveClient.ensureFolderHierarchy` and invoke `uploader.doExport(exportInfo)` for `FileFormat.FIT`, `FileFormat.TCX`, `FileFormat.GPX`, and `FileFormat.CSV`.
  • Verify `ensureFolderHierarchy` is called with `listOf("aTrainingTracker", format.dirName)` (e.g. `["aTrainingTracker", "FIT"]`, `["aTrainingTracker", "TCX"]`, `["aTrainingTracker", "GPX"]`).
  • Verify `uploadOrOverwriteFile` targets the resolved format folder ID.
  2. *Format-Scoped Candidate Folder Hierarchy Unit Tests (`LegacyImportEngineGoogleDriveFolderResolutionTest.kt`)*:
  • Verify candidate folder hierarchies generated for format `"fit"` scan `["aTrainingTracker", "FIT"]` then `["aTrainingTracker", "Workouts"]` and `["aTrainingTracker"]`.
  • Verify candidate folder hierarchies generated for format `"tcx"` scan `["aTrainingTracker", "TCX"]` then `["aTrainingTracker", "Workouts"]` and `["aTrainingTracker"]`.
  • Verify candidate folder hierarchies generated for format `"gpx"` scan `["aTrainingTracker", "GPX"]` then `["aTrainingTracker", "Workouts"]` and `["aTrainingTracker"]`.
  • Verify candidate folder hierarchies generated for format `"all"` scan `FIT`, `TCX`, `GPX`, then legacy `Workouts`.
  • Verify entries from format folders and legacy `Workouts` folder are deduplicated by base filename without duplicates.
  3. *Clean-Room Regression Suite*:
  • Run `./gradlew testDebugUnitTest` verifying 0 test failures.

### TST-DAT-020: **Authoritative Database Cursor Row and Batch Mappers Verification** [Verified]
- **Requirement(s)**: `REQ-DAT-025`
- **Component**: **Authoritative Database Cursor Row and Batch Mappers Verification**
- **Jira**: ``ATT-3366``
- **Test Description**:
  1. *RoutesDatabaseManager Cursor Mapper Unit Tests (`RoutesDatabaseManagerMapperTest.kt`)*:
  • Verify `mapCursorToRouteWaypoint(cursor)` correctly extracts all 9 fields with valid coordinates, altitude, distance, and type.
  • Verify fallback to `WaypointType.GENERIC` when `type` column is corrupted, invalid, or null.
  • Verify fallback to `altitude = 0.0` when elevation column is null.
  • Verify `mapCursorToPathPoint(cursor)` extracts `latLng`, `distance`, and `altitude`.
  • Verify `mapCursorToRouteSummary(cursor)` extracts all route summary columns correctly.
  • Verify `mapCursorToRouteWaypoints(cursor)` and `mapCursorToPathPoints(cursor)` return complete lists with identical elements to row-by-row mapping.
  2. *Index Caching Performance & Lifecycle Parity Unit Tests (`RoutesDatabaseManagerMapperTest.kt`)*:
  • Verify row mapper does not mutate cursor position (cursor stays on the same row).
  • Verify cursor is not closed by mapper functions.
  • Verify batch mappers instantiate `WaypointIndices` / `PathPointIndices` once and yield identical entities to un-indexed `fromCursor(cursor)`.
  3. *WorkoutCluster Database Manager & Repository Mapping Tests (`WorkoutClusterMapperTest.kt`)*:
  • Verify `WorkoutClusterDatabaseManager.fromCursor(cursor)` and `fromCursorBatch(cursor)` correctly map cluster rows.
  • Verify `WorkoutClusterRepository.fromCursorBatchKeys(cursor)` gathers all IDs, filenames, and cluster IDs with pre-cached indices, matching raw row values.
  • Verify `WorkoutBatchKey.fromCursor(cursor)` single-row extraction symmetry.
  4. *Clean-Room Full Suite Regression Execution*:
  • Run `./gradlew testDebugUnitTest` verifying 0 test failures across the full suite.

### TST-EXP-015: **FIT Format Detailed Export Report, Safe Database Upsert & Workout Header Menu Verification** [Verified]
- **Requirement(s)**: `REQ-EXP-018`
- **Component**: **FIT Format Detailed Export Report, Safe Database Upsert & Workout Header Menu Verification**
- **Jira**: ``ATT-2310``
- **Test Description**:
  1. *Database Upsert Unit Tests (`ExportStatusDatabaseManagerTest.kt`)*:
  • Verify `updateExportStatus` performs safe `insert` (upsert) when row for `(fileBaseName, exportType, fileFormat)` does not exist.
  • Verify `updateExportStatus` updates existing rows in-place without duplicating rows.
  • Verify `exportType == null` updates all matching format rows and inserts missing rows without `NullPointerException`.
  2. *UI Provider Synthesis Unit Tests (`ExportStatusDataProviderTest.kt`)*:
  • Verify `createGroupData` synthesizes `ExportRow` for `FileFormat.FIT` with status `UNWANTED` when given legacy rows missing `FIT`.
  • Verify `createGroupData` reflects active database status for `FIT` when a row for `FIT` is present in SQLite.
  • Verify rendered `details` are ordered consistently according to `exportType.exportToFileFormats`.
  3. *Workout Header Export Menu Contract Test (`WorkoutHeaderExportMenuContractTest.kt`)*:
  • Verify `WorkoutHeader.kt` defines `FileFormat.FIT to R.string.fitWrite` in `standardFormats`.
  4. *9-Language Localization Audit*:
  • Verify `fitWrite` exists with non-empty translation across all 9 supported application locales (EN, DE, ES, FR, IT, JA, NL, PL, PT).
  5. *Clean-Room Full Suite Regression*:
  • Execute `./gradlew testDebugUnitTest` asserting 100% pass rate.

### TST-MIG-034: **Unified Streaming TCX and GPX XML Trackpoint Parsing Engine Verification** [Verified]
- **Requirement(s)**: `REQ-MIG-037`
- **Component**: **Unified Streaming TCX and GPX XML Trackpoint Parsing Engine Verification**
- **Jira**: ``ATT-3362``
- **Test Description**:
  1. *Dedicated Unit Tests (`TrackpointXmlParserTest.kt`)*:
  • Verify streaming TCX activity and course parsing, position extraction, altitude, cumulative distance, cadence, watts, speed, and course points.
  • Verify streaming GPX track and route parsing, multi-segment laps (`<trkseg>`), coordinates, elevation, timestamp, Garmin TPX extensions (`hr`, `cad`, `speed`, `atemp`), and waypoints (`<wpt>`).
  • Verify handling of malformed XML, empty documents, missing optional telemetry, and mixed namespaces.
  2. *Workout Ingestion Regression Tests (`LegacyImportEngineGpxTest.kt`, `TcxHighFidelityImportTest.kt`)*:
  • Verify high-fidelity workout ingestion from GPX and TCX files, ensuring identical ContentValues, lap splits, cluster suggestions, and sensor presence.
  3. *Route Import Regression Tests (`TcxCourseParserTest.kt`, `GpxRouteImporterWaypointTest.kt`, `GpxRouteImporterElevationTest.kt`)*:
  • Verify TCX course point projection and distance accumulation.
  • Verify GPX waypoint extraction, classification, and DEM elevation enrichment.
  4. *Clean-Room Full Suite Regression Execution*:
  • Execute `./gradlew testDebugUnitTest` asserting 100% test pass rate with zero regressions.

### TST-MIG-035: **Modular Workout Format Parsers for TCX, GPX, and FIT Ingestion & LegacyImportEngine Architectural Facade Verification** [Verified]
- **Requirement(s)**: `REQ-MIG-038`
- **Component**: **Modular Workout Format Parsers for TCX, GPX, and FIT Ingestion & LegacyImportEngine Architectural Facade Verification**
- **Jira**: ``ATT-3552``
- **Test Description**:
  1. *Dedicated Format Parser Unit Tests (`TcxWorkoutParserTest.kt`, `GpxWorkoutParserTest.kt`, `FitWorkoutParserTest.kt`)*:
  • Verify `TcxWorkoutParser.parse()` correctly parses sample TCX data into `ParsedWorkoutData`, extracting ISO-8601 timestamps, laps, trackpoints, altitude extrema, and sensor types.
  • Verify `GpxWorkoutParser.parse()` correctly parses sample GPX data into `ParsedWorkoutData`, extracting waypoints, multi-segment laps, coordinates, and cumulative distance.
  • Verify `FitWorkoutParser.parse()` correctly parses sample FIT binary data into `ParsedWorkoutData`, validating message decoding, sport mapping, and sample generation.
  2. *Unified Persistence Pipeline & Concurrency Tests (`LegacyImportEngineResultTest.kt`)*:
  • Verify `persistParsedWorkout` safely handles duplicate workouts, returning `ImportStatus.DUPLICATE_SKIPPED` under `importMutex`.
  • Verify sample table creation, bulk insertion, lap metadata persistence, and cluster candidate notification.
  3. *Facade API Invariant & Regression Tests (`LegacyImportEngineFitTest.kt`, `LegacyImportEngineGpxTest.kt`, `TcxHighFidelityImportTest.kt`, `LegacyImportEngineDeduplicationTest.kt`)*:
  • Verify 100% backward compatibility of all existing public and internal entry points.
  4. *Clean-Room Full Suite Regression Execution*:
  • Execute `./gradlew testDebugUnitTest` asserting 100% test pass rate with zero regressions.

### TST-DAT-039: **Deterministic Resource Management via Try-With-Resources and Bounds Checking on SQLite Cursors Verification Suite** [Verified]
- **Requirement(s)**: `REQ-DAT-043`
- **Component**: **Deterministic Resource Management via Try-With-Resources and Bounds Checking on SQLite Cursors Verification Suite**
- **Jira**: ``ATT-3550``
- **Test Description**:
  1. *Checked Cursor Navigation Unit Tests*:
  • Verify queries against empty database tables return appropriate type-specific sentinels (`emptyList()`, `null`, `-1L`, `0`, `false`) without throwing `CursorIndexOutOfBoundsException`.
  • Verify iterative cursor loops (`while (cursor.moveToNext())` and `moveToFirst()`) safely terminate on empty cursors.
  • Verify non-empty query results successfully parse and populate data models.
  2. *Static Architecture Audit Guard (`TryWithResourcesCursorAuditTest.kt`)*:
  • Scan all Java database managers in `app/src/main`.
  • Verify that zero local `Cursor` allocations exist without `try-with-resources`.
  • Enforce whitelist-based exclusion for public/protected provider methods returning `Cursor` to prevent false positives.
  3. *CLI Linter Verification (`tools/lint_cursor_safety.py`)*:
  • Execute python linter script asserting zero unshielded cursor allocations with provider method exclusion.
  4. *Clean-Room Full Suite Regression Execution*:
  • Execute `./gradlew testDebugUnitTest` asserting 100% test pass rate with zero regressions across all 2932+ tests.

### TST-DAT-021: **Targeted Crash-Resume Single-Row Query & Bounds Safety Verification Suite** [Verified]
- **Requirement(s)**: `REQ-DAT-026`
- **Component**: **Targeted Crash-Resume Single-Row Query & Bounds Safety Verification Suite**
- **Jira**: ``ATT-3549``
- **Test Description**:
  1. *Targeted Resume Query & Data Reconstruction Unit Tests*:
  • Verify `recreateValuesWhenResuming()` queries `WorkoutSummaries.TABLE` using an explicit column projection and `ORDER BY _id DESC LIMIT 1`.
  • Verify active session fields (`mBaseFileName`, `mWorkoutID`, `mTimeTotal_s`, `mTimeActive_s`, `calories`, `lapNr`, `mDistanceTotal_m`) and `BANALService` accumulators are accurately populated from the single latest row.
  2. *Empty Database Bounds Resilience Unit Tests*:
  • Verify calling `recreateValuesWhenResuming()` against an empty `WorkoutSummaries` table logs a warning and returns cleanly without throwing `CursorIndexOutOfBoundsException`.
  3. *Behavioral Query Contract Verification*:
  • Assert via `SQLiteDatabase`/`Cursor` invocation verification that `recreateValuesWhenResuming()` issues bounded single-row `LIMIT 1` query (`ORDER BY _id DESC`) rather than unbounded full-table scan (compliant with `SourceTextReadingAuditContractTest`).
  4. *Clean-Room Full Suite Regression Execution*:
  • Execute `./gradlew testDebugUnitTest` asserting 100% test pass rate with zero regressions.

### TST-DAT-040: **Workout Cluster Engine, Repository, and Equipment Data Provider Cursor Mapper Verification Suite** [Verified]
- **Requirement(s)**: `REQ-DAT-044`
- **Component**: **Workout Cluster Engine, Repository, and Equipment Data Provider Cursor Mapper Verification Suite**
- **Jira**: ``ATT-3577``
- **Test Description**:
  1. *Source Code Contract Audit (`WorkoutClusterMapperTest.kt`)*:
  • Recursively scan `WorkoutClusterEngine.kt`, `WorkoutClusterRepository.kt`, and `EquipmentDataProvider.kt` and assert strictly 0 occurrences of `getColumnIndex(` or `getColumnIndexOrThrow(`.
  2. *Workout Bounds DTO Mapper Unit Tests (`WorkoutClusterMapperTest.kt`)*:
  • Verify `WorkoutBoundsDto.fromCursor(cursor)` extracts valid min/max lat/lng coordinates and computes `hasPoints == true`.
  • Verify null coordinate columns map to `null` and `hasPoints == false`.
  • Verify cursor is not advanced or closed.
  3. *Cluster Workout Candidate DTO Mapper Unit Tests (`WorkoutClusterMapperTest.kt`)*:
  • Verify `ClusterWorkoutCandidateDto.fromCursor(cursor)` extracts `workoutId`, `workoutName`, `fileBaseName`, `sportId`, and `distance`.
  • Verify nullable name and file strings are handled safely.
  • Verify cursor is not advanced or closed.
  4. *Workout Equipment DTO Mapper Unit Tests (`WorkoutClusterMapperTest.kt`)*:
  • Verify `WorkoutEquipmentDto.fromCursor(cursor)` extracts `sportId` and `equipmentId`.
  • Verify `EquipmentDataProvider.getEquipmentData(cursor)` resolves equipment data using `WorkoutEquipmentDto`.
  5. *Clean-Room Full Suite Regression Execution*:
  • Execute `./gradlew testDebugUnitTest` asserting 100% test pass rate with zero regressions across all unit tests.

### TST-MIG-049: **Offline Power Training Metrics Math, Historical Threshold Resolution & FIT/TCX/GPX Import Persistence Verification Suite** [Verified]
- **Requirement(s)**: `REQ-MIG-039`
- **Component**: **Offline Power Training Metrics Math, Historical Threshold Resolution & FIT/TCX/GPX Import Persistence Verification Suite**
- **Jira**: ``ATT-3860``
- **Test Description**:
  1. *Pure Domain Power Training Metrics Unit Tests (`PowerPhysiologyCalculatorTest.kt`)*:
  • Verify `calculateIntensityFactor`, `calculateTss`, `calculateWorkKj`, `calculatePowerToWeight`, `calculateVariabilityIndex`, and `computePowerTrainingMetrics` across steady power (`250 W` for `3600 s` at `FTP = 250 W`, `weight = 75 kg` -> `NP = 250 W`, `IF = 1.0`, `TSS = 100.0`, `Work = 900.0 kJ`, `VI = 1.0`, `W/kg = 3.333`), variable intervals (`NP > Avg Power`, `VI > 1.0`), FIT session summary fallback seeds, and degenerate/empty streams.
  2. *Historical Athlete Profile Lookup & Import/Finalization Source Contract Tests (`PowerPhysiologyCalculatorTest.kt`)*:
  • Verify `AthleteMetricsDatabaseManager.kt` defines `getEntryEffectiveAt` and `SettingsDataStoreJavaHelper.kt` defines `resolveEffectiveFtpAt` and `resolveEffectiveWeightKgAt`.
  • Verify `FitWorkoutParser.kt` populates `foundSensors` (including `SensorType.POWER`) and extracts optional FIT `SessionMesg` power summary fields into `ParsedWorkoutData`.
  • Verify `LegacyImportEngine.kt` and `TrackerService.java` persist `NORMALIZED_POWER`, `INTENSITY_FACTOR`, `TSS`, `WORK_KJ`, and `POWER_TO_WEIGHT` extrema via `updateExtremaValue`.
  3. *Clean-Room Full Suite Regression Execution*:
  • Execute `./gradlew testDebugUnitTest` asserting 100% test pass rate with zero regressions.

### TST-DAT-022: **GoldenCheetah JSON File Export Format and Data Integrity Verification Suite** [Verified]
- **Requirement(s)**: `REQ-DAT-027`
- **Component**: **GoldenCheetah JSON File Export Format and Data Integrity Verification Suite**
- **Jira**: ``ATT-2169``, ``ATT-10079``
- **Test Description**:
  1. *Valid JSON Syntax & Numeric Primitives Unit Test (`TST-DAT-022.1`, `GCFileWriterTest.kt`)*:
  • Verify that `GCFileWriter.doExport` generates syntactically valid JSON parseable by `org.json.JSONObject`.
  • Verify that `SAMPLES` array entries contain raw numeric literals (`Number` instances for `KM`, `KPH`, `WATTS`, `CAD`, `NM`, `ALT`, `LAT`, `LON`) and integers for `SECS` and `HR`, without string quotes.
  2. *Locale Independence & Comma Elimination Test (`TST-DAT-022.2`, `GCFileWriterTest.kt`)*:
  • Execute export with default system locale set to `Locale.GERMANY` and assert zero decimal commas appear in numeric sample values or metadata fields.
  3. *Complete GPS Coordinate Validation & Double Precision Test (`TST-DAT-022.3`, `GCFileWriterTest.kt`)*:
  • Verify that both `SensorType.LATITUDE` and `SensorType.LONGITUDE` validity are verified via `dataValid(...)`.
  • Verify that longitude coordinate extraction uses 64-bit IEEE 754 double precision without float truncation jitter.
  4. *Workout Laps & `INTERVALS` Array Generation Test (`TST-DAT-022.4`, `GCFileWriterTest.kt`)*:
  • Configure mock `LapsDatabaseManager` with multiple recorded laps; verify `GCFileWriter` serializes an `"INTERVALS"` array with exact `START` (elapsed seconds), `STOP` (elapsed seconds), and `NAME` attributes.
  5. *Metadata & Canonical Sport/SubSport Tags Alignment Test (`TST-DAT-022.5`, `GCFileWriterTest.kt`, `ExportSportMapperTest.kt`)*:
  • Verify `"TAGS"` object correctly populates canonical `"Sport"` (`"Bike"`, `"Run"`, `"Walk"`, `"Swim"`, custom `gcName`, or `""` for `OTHER`), conditional `"SubSport"` (`"Mountain"`, `"Gravel Cycling"`, `"Hiking"`, `"Indoor Cycling"`, `"Treadmill"`, `"Indoor Walking"`, `"Lap Swimming"`), `"Workout Title"`, `"Notes"`, `"Workout Code"`, `"Device"`, and `"Data"`.
  6. *Resource & Stream Safety Test (`TST-DAT-022.6`, `GCFileWriterTest.kt`)*:
  • Verify that SQLite `Cursor` and `BufferedWriter` are safely closed via `try-with-resources` under both successful completion and exceptions.
  7. *9-Language Localization & Clean-Room Full Suite Regression (`TST-DAT-022.7`, `TST-DAT-022.8`)*:
  • Execute `TranslationParityTest` and `./gradlew testDebugUnitTest` asserting 100% test pass rate with zero regressions.

### TST-MIG-037: **Zip-Slip Path Traversal Protection, Top-Level Whitelist, Symlink Rejection & Resource Exhaustion Defense Verification Suite** [Verified]
- **Requirement(s)**: `REQ-MIG-040`, `REQ-MIG-004`, `REQ-MIG-036`
- **Component**: **Zip-Slip Path Traversal Protection, Top-Level Whitelist, Symlink Rejection & Resource Exhaustion Defense Verification Suite**
- **Jira**: ``ATT-3982``
- **Test Description**:
  1. *Zip-Slip Path Traversal Rejection in `MigrationEngine` Test (`TST-MIG-037.1`, `BackupImportSecurityTest.kt`)*:
  • Craft a zip archive containing relative traversal entries (`../../databases/evil.db` and `../../shared_prefs/secret.xml`).
  • Invoke `MigrationEngine.performFullRestore()`.
  • Verify that restore returns `false`, no files outside `restore_temp` are created or modified, and `restore_temp` is purged.
  2. *Zip-Slip Path Traversal Rejection in `ImportEngine.analyzeBackup` Test (`TST-MIG-037.2`, `BackupImportSecurityTest.kt`)*:
  • Craft a zip archive with relative traversal entries.
  • Invoke `ImportEngine.analyzeBackup()`.
  • Verify that `SecurityException` is thrown, zero files are created outside the temporary analysis directory, and temporary files are cleaned up.
  3. *Zip-Slip Path Traversal Rejection in `ImportEngine.performIncrementalImport` Test (`TST-MIG-037.3`, `BackupImportSecurityTest.kt`)*:
  • Craft a zip archive with relative traversal entries.
  • Invoke `ImportEngine.performIncrementalImport()`.
  • Verify that import returns `0`, zero workouts are imported, and zero external files are written.
  4. *Top-Level Directory Whitelist Enforcement Test (`TST-MIG-037.4`, `BackupImportSecurityTest.kt`)*:
  • Craft a zip archive with entries outside the whitelist (`lib/libevil.so`, `malicious.sh`, `root_file.txt`).
  • Verify extraction rejects entries outside `databases/`, `shared_prefs/`, and `datastore/` with `SecurityException`.
  5. *Zip Bomb & Resource Cap Protection Test (`TST-MIG-037.5`, `BackupImportSecurityTest.kt`)*:
  • Simulate an archive exceeding entry count (> 10,000) or total uncompressed size (> 1 GB) using streaming counting.
  • Verify extraction terminates immediately with `SecurityException` without disk exhaustion.
  6. *Remote Google Drive Filename Traversal Sanitization Test (`TST-MIG-037.6`, `BackupImportSecurityTest.kt`)*:
  • In `LegacyImportEngine`, pass an entry with name `../../escaped.fit`.
  • Verify the local file is constructed strictly as `workerDir/escaped.fit` without escaping `workerDir`, rejecting path separators.
  7. *Valid Archive Integrity & Extraction Verification (`TST-MIG-037.7`, `BackupImportSecurityTest.kt`)*:
  • Create a canonical `.attbackup` archive containing valid `databases/`, `shared_prefs/`, and `datastore/` structures.
  • Verify extraction succeeds cleanly, preserving all files and subdirectory hierarchies.
  8. *Archive Symbolic Link Rejection Test (`TST-MIG-037.8`, `BackupImportSecurityTest.kt`)*:
  • Craft or simulate a zip archive containing symbolic link entries pointing within or outside the sandbox.
  • Verify extraction strictly rejects symlinks with `SecurityException` (`REQ-MIG-040.2`).
  9. *Clean-Room Full Suite Regression Execution (`TST-MIG-037.9`)*:
  • Execute `./gradlew testDebugUnitTest` asserting 100% test pass rate with zero regressions.

### TST-MIG-038: **Pre-Restore Validation, Schema Version Bounds, Integrity Checking & Atomic Rollback Verification Suite** [Verified]
- **Requirement(s)**: `REQ-MIG-041`, `REQ-MIG-040`
- **Component**: **Pre-Restore Validation, Schema Version Bounds, Integrity Checking & Atomic Rollback Verification Suite**
- **Jira**: ``ATT-3989``
- **Test Description**:
  1. *Missing Databases Directory Rejection Test (`TST-MIG-038.1`, `FullRestoreValidationSecurityTest.kt`)*:
  • Craft an archive missing `databases/` directory (only `shared_prefs/` or empty).
  • Invoke `MigrationEngine.performFullRestore()`.
  • Verify restore returns `false`, zero local database files are deleted or modified, and `restore_temp` is purged.
  2. *Corrupted SQLite File Rejection Test (`TST-MIG-038.2`, `FullRestoreValidationSecurityTest.kt`)*:
  • Craft an archive with `databases/WorkoutSummaries.db` containing truncated or corrupted bytes failing `PRAGMA quick_check`.
  • Invoke `performFullRestore()`.
  • Verify restore returns `false` and local data is preserved.
  3. *Forward Schema Version Downgrade Prevention Test (`TST-MIG-038.3`, `FullRestoreValidationSecurityTest.kt`)*:
  • Craft an archive where `WorkoutSummaries.db` has `PRAGMA user_version = 99` (exceeding current `DB_VERSION = 25`).
  • Invoke `performFullRestore()`.
  • Verify restore returns `false` and existing databases are untouched.
  4. *Atomic Rollback on Mid-Restore I/O Failure Test (`TST-MIG-038.4`, `FullRestoreValidationSecurityTest.kt`)*:
  • Simulate an I/O failure (or mock exception) during directory installation.
  • Verify that `performFullRestore` restores all original databases and preferences from the rollback snapshot.
  5. *Valid Archive Full Restore & Restart Test (`TST-MIG-038.5`, `FullRestoreValidationSecurityTest.kt`)*:
  • Provide a valid backup archive matching current schema.
  • Verify restore succeeds, files are moved into place, rollback directory is deleted, and restart is triggered.
  6. *Clean-Room Full Suite Regression Execution (`TST-MIG-038.6`)*:
  • Execute `./gradlew testDebugUnitTest` asserting 100% test pass rate with zero regressions.

### TST-MIG-039: **Samples Table Identifier Escaping, Case-Insensitive Collision Disambiguation & Structural DDL Verification** [Verified]
- **Requirement(s)**: `REQ-MIG-042`
- **Component**: **Samples Table Identifier Escaping, Case-Insensitive Collision Disambiguation & Structural DDL Verification**
- **Jira**: ``ATT-3991``
- **Test Description**:
  1. *Embedded Double Quote Escaping Unit Test*:
  • Call `WorkoutSamplesDatabaseManager.getTableName("My \"Fast\" Ride")`.
  • Assert result equals `"\"My \"\"Fast\"\" Ride\""`.
  • Verify table creation, sample insertion, and query succeed in SQLite without syntax error.
  2. *Case-Insensitive Collision Disambiguation Unit Test*:
  • Insert existing workout `morning_ride` with samples into database.
  • Import workout `Morning_Ride` with distinct timestamp.
  • Assert that existing table `"morning_ride"` is NOT dropped and retains all original samples.
  • Assert that new workout is inserted with disambiguated name and its samples table created successfully.
  3. *Sub-Second Collision Disambiguation Test*:
  • Simulate two imports sharing identical file base names and identical timestamps.
  • Assert that the second import deterministically advances its suffix (`_1`) and avoids collision.
  4. *True Duplicate Case-Insensitive Skip Test*:
  • Provide workout with same name (differing only in case) and same timestamp.
  • Verify import skips without creating duplicate tables or modifying database.
  5. *Structural DDL Construction & Injection Immunity Test*:
  • Provide archive with crafted/malicious DDL in `sqlite_master` (e.g. multi-statement with `DROP TABLE`, invalid types, or comments).
  • Verify `ImportEngine` ignores raw DDL, inspects schema via `PRAGMA table_info`, whitelists types, and constructs clean table without executing injected commands.
  6. *Clean-Room Regression Suite*:
  • Run `./gradlew testDebugUnitTest` verifying 100% pass rate.

### TST-MIG-040: **Atomic Cross-Database Import via SQLite ATTACH, insertOrThrow Enforcement, Schema Intersection & Cooperative Coroutine Responsiveness Verification Suite** [Verified]
- **Requirement(s)**: `REQ-MIG-043`
- **Component**: **Atomic Cross-Database Import via SQLite ATTACH, insertOrThrow Enforcement, Schema Intersection & Cooperative Coroutine Responsiveness Verification Suite**
- **Jira**: ``ATT-3992``
- **Test Description**:
  1. *Atomic Cross-Database Rollback via SQLite ATTACH Test (`TST-MIG-040.1`, `WorkoutImportAtomicityTest.kt`)*:
  • Simulate a failure during samples table population or lap copy on an attached database connection.
  • Verify that SQLite automatically rolls back all mutations across `main` (`tblWorkoutSummaries`, `extrema_values`, `accumulated_sensors`), `lapsDb` (`tblLaps`), and `samplesDb` (no orphan table created).
  2. *Partial Failure during ATTACH Resilience Test (`TST-MIG-040.2`, `WorkoutImportAtomicityTest.kt`)*:
  • Provide an invalid or missing database path during `ATTACH DATABASE`.
  • Verify exception is caught, outer `finally` executes safe detach/close, and connection leaves zero dangling transactions.
  3. *Shared Dual Concurrency Lock Serialization Test (`TST-MIG-040.3`, `WorkoutImportAtomicityTest.kt`)*:
  • Simulate concurrent `BackupManager` and `ImportEngine` execution.
  • Verify `BackupManager.acquireLock` serializes access cleanly across threads and processes without `SQLiteDatabaseLockedException`.
  4. *Non-Destructive Diagnostic Orphan Detection Test (`TST-MIG-040.4`, `WorkoutImportAtomicityTest.kt`)*:
  • Populate unreferenced tables in `WorkoutSamples.db` and rows with `workout_id = -1` in child tables.
  • Verify `OrphanDataDiagnosticHelper` detects and logs findings without automated silent deletion.
  5. *Strict `insertOrThrow` & Non-Positive ID Assertion Test (`TST-MIG-040.5`, `WorkoutImportAtomicityTest.kt`)*:
  • Simulate constraint violation on summary insert.
  • Verify `insertOrThrow` throws `SQLiteConstraintException` immediately, preventing invocation of child copy routines with `workout_id = -1`.
  6. *Static Schema Mapping & NOT NULL Defaults Test (`TST-MIG-040.6`, `WorkoutImportAtomicityTest.kt`)*:
  • Import backup containing unexpected source columns and missing required `NOT NULL` columns.
  • Verify surplus columns are safely discarded, required `NOT NULL` columns receive documented default values, and import succeeds without error.
  7. *Inverted Legacy Import Preconditions & Staging Test (`TST-MIG-040.7`, `WorkoutImportAtomicityTest.kt`)*:
  • Call `LegacyImportEngine` with `firstTime = null` or simulate failure in statistical recalculation.
  • Verify zero orphan samples tables are created or left behind.
  8. *Cooperative Coroutine Cancellation & Non-Blocking Delay Test (`TST-MIG-040.8`, `WorkoutImportAtomicityTest.kt`)*:
  • Cancel a running import job while waiting in retry backoff.
  • Verify worker immediately rethrows `CancellationException` and terminates without thread blocking.
  9. *Clean-Room Full Suite Regression Execution (`TST-MIG-040.9`)*:
  • Run `./gradlew testDebugUnitTest` asserting 100% pass rate.

### TST-MIG-041: **Non-Destructive SportType Schema Upgrade, Custom Sport Preservation, Corrupted State Healing & Downgrade Safety Verification Suite** [Verified]
- **Requirement(s)**: `REQ-MIG-044`
- **Component**: **Non-Destructive SportType Schema Upgrade, Custom Sport Preservation, Corrupted State Healing & Downgrade Safety Verification Suite**
- **Jira**: ``ATT-3993``
- **Test Description**:
  1. *Clean v1 -> v3 Migration & Invariant Preservation Test (`TST-MIG-041.1`, `SportTypeDatabaseUpgradeTest.kt`)*:
  • Create a fixture database with Schema v1 containing default sports (1..5) with `WALK` having `baseSportType = 'UNKNOWN'`, plus user-defined custom sports `_id = 6` ("Skating") and `_id = 7` ("Rowing").
  • Execute `onUpgrade` to Schema v3.
  • Assert that `SportTypes` table is NOT dropped, custom sports 6 and 7 are fully preserved with identical IDs and attributes, `WALK` is updated to `baseSportType = 'RUN'`, and column `is_placeholder` is added with default `0`.
  2. *Corrupted Post-v2 State Healing & Placeholder Flagging Test (`TST-MIG-041.2`, `SportTypeDatabaseUpgradeTest.kt`)*:
  • Create a database simulating the post-v2 dropped state where custom sports are missing from `SportTypes`, but `WorkoutSummaries` references `sportId = 6` and `sportId = 8`.
  • Execute data healing reconciliation.
  • Assert that placeholder rows are created with `_id = 6` and `_id = 8`, `is_placeholder = 1`, and `UIName` formatted properly.
  • Assert that workouts resolve to these entities instead of falling back to `OTHER`.
  3. *Atomic Transactionality & `sqlite_sequence` Protection Test (`TST-MIG-041.3`, `SportTypeDatabaseUpgradeTest.kt`)*:
  • Following migration and reconciliation, query `sqlite_sequence` for table `SportTypes`.
  • Assert that `seq >= 8`.
  • Insert a new custom sport type and assert that its auto-generated ID is $\ge 9$, eliminating collision with historical workouts.
  4. *UI Isolation & Active Picker Filtering Test (`TST-MIG-041.4`, `SportTypeDatabaseUpgradeTest.kt`)*:
  • Query available sport types through active tracking picker selection.
  • Assert that resurrected sport types with `is_placeholder == 1` are excluded from new workout selection, while non-placeholder sports remain available.
  5. *Strict Downgrade Guard Rejection Test (`TST-MIG-041.5`, `SportTypeDatabaseUpgradeTest.kt`)*:
  • Invoke `onDowngrade(db, 3, 2)`.
  • Assert that `SQLiteException` is thrown, the table is not dropped, and all data remains intact.
  6. *Clean-Room Full Suite Regression Execution (`TST-MIG-041.6`)*:
  • Execute `./gradlew testDebugUnitTest` asserting 100% test pass rate with zero regressions.

### TST-DAT-023: **UTC-Compliant Binary FIT Export, Transient Lap Synthesis, Fail-Fast Error Propagation, Pause Handling & File Cleanup Verification Suite** [Verified]
- **Requirement(s)**: `REQ-DAT-028`
- **Component**: **UTC-Compliant Binary FIT Export, Transient Lap Synthesis, Fail-Fast Error Propagation, Pause Handling & File Cleanup Verification Suite**
- **Jira**: ``ATT-3994``
- **Test Description**:
  1. *UTC Timezone Invariant & Offset Independence Test with DateTimeFormatter (`TST-DAT-023.1`, `FitFileWriterTest.kt`)*:
  • Execute FIT export under simulated non-UTC default timezones (`GMT+2`, `GMT+9`, `GMT-5`).
  • Verify via Garmin FIT SDK `Decode` that `FileIdMesg.timeCreated`, `RecordMesg.timestamp`, `LapMesg.startTime`, and `SessionMesg.startTime` exactly equal the database UTC timestamp without timezone offset shifting using thread-safe `DateTimeFormatter`.
  2. *Transient Lap Synthesis for Lap-Less Workouts & Timer Consistency Test (`TST-DAT-023.2`, `FitFileWriterTest.kt`)*:
  • Configure mock workout with 0 laps in `LapsDatabaseManager`.
  • Execute FIT export.
  • Verify `lapMesgs.size == 1`, start time matches `startDate`, duration matches `totalTimerSec`, distance matches `distTotal`, `sessionMesg.numLaps == 1`, and `total_timer_time` / `total_elapsed_time` align per FIT SDK 2.0.
  • Verify zero writes or mutations to `Laps.db`.
  3. *Fail-Fast on Corrupted / Missing StartTime Test (`TST-DAT-023.3`, `FitFileWriterTest.kt`)*:
  • Provide summary with null, blank, or unparseable `timeStart`.
  • Execute FIT export.
  • Verify export returns `success == false` and does not fall back to `new Date()`.
  4. *Fail-Fast on Sample Loop Read Exception Test (`TST-DAT-023.4`, `FitFileWriterTest.kt`)*:
  • Simulate an SQLite cursor exception mid-traversal in `samplesDb.query`.
  • Execute FIT export.
  • Verify export returns `success == false` with error message, preventing truncated file publication.
  5. *Historical Workout Re-Export Ground Truth Test (`TST-DAT-023.5`, `FitFileWriterTest.kt`)*:
  • Re-export a workout recorded prior to the fix.
  • Verify exported FIT timestamps match ground truth UTC database records and database state remains unchanged.
  6. *Partial File Cleanup on Export Failure Test (`TST-DAT-023.6`, `FitFileWriterTest.kt`)*:
  • Simulate export failure mid-stream or during validation.
  • Verify that any partially written `.fit` file is completely deleted from the output directory (`outputFile.exists() == false`), and failure to delete is surfaced in the error message.
  7. *Negative Integration Test on Inconsistent Metrics (`TST-DAT-023.7`, `FitFileWriterTest.kt`)*:
  • Provide summary with negative `totalTime` or corrupted summary metrics.
  • Verify export fails fast with a specific error without synthesizing an invalid lap.
  8. *Workout with Significant Pauses Verification Test (`TST-DAT-023.8`, `FitFileWriterTest.kt`)*:
  • Simulate workout containing substantial pause duration (e.g. 10 minutes) where active `totalTimerTime` < wall-clock `totalElapsedTime`.
  • Verify export succeeds and encodes `totalTimerTime` and `totalElapsedTime` correctly without rejection.
  9. *Clean-Room Full Suite Regression Execution (`TST-DAT-023.9`)*:
  • Run `./gradlew testDebugUnitTest` asserting 100% test pass rate with zero regressions.

### TST-DAT-024: **Resilient Export Pipeline, Attempt Capping, Cooperative Cancellation, Transactional Upload Remediation & Stuck State Recovery Verification Suite** [Verified]
- **Requirement(s)**: `REQ-DAT-029`
- **Component**: **Resilient Export Pipeline, Attempt Capping, Cooperative Cancellation, Transactional Upload Remediation & Stuck State Recovery Verification Suite**
- **Jira**: ``ATT-3995``
- **Test Description**:
  1. *Deterministic Errors Non-Retryable Unit Test (`TST-DAT-024.1`, `BaseExporterTest.kt`)*:
  • Configure `BaseExporter` with mocked `doExport` throwing `ParseException`, `JSONException`, and `IllegalArgumentException`.
  • Verify `export(exportInfo)` returns `ExportResult(success=false, shallRetry=false)`.
  2. *Transient IOException Retryable Unit Test (`TST-DAT-024.2`, `BaseExporterTest.kt`)*:
  • Configure `BaseExporter` with `doExport` throwing transient `IOException("Connection reset")`.
  • Verify `export(exportInfo)` returns `ExportResult(success=false, shallRetry=true)`.
  3. *ExportWorker Max Retries Enforcement Test (`TST-DAT-024.3`, `ExportWorkerTest.kt`)*:
  • Instantiate `ExportWorker` with `runAttemptCount = 3` and exporter returning `shallRetry = true`.
  • Execute `doWork()`.
  • Verify worker returns `Result.failure()`, sets `FINISHED_FAILED` in database, and halts retry loops.
  4. *ExportWorker Uncaught RuntimeException Fail-Safe Test (`TST-DAT-024.4`, `ExportWorkerTest.kt`)*:
  • Simulate an uncaught `RuntimeException` or `IllegalStateException` during exporter execution.
  • Execute `doWork()`.
  • Verify exception is caught, database status transitions to `FINISHED_FAILED`, and `Result.failure()` is returned.
  5. *Transactional Dependent Upload Remediation Test (`TST-DAT-024.5`, `ExportStatusDatabaseManagerTest.kt`)*:
  • Populate `ExportStatus.db` with `FILE` row and dependent `DROPBOX` / `GOOGLE_DRIVE` rows in `WAITING`.
  • Call `markDependentUploadsFailed(fileBaseName, fileFormat, errorMsg)`.
  • Verify dependent upload rows are atomically updated to `FINISHED_FAILED` inside SQLite transaction.
  6. *Cooperative Cancellation & Partial File Deletion Test (`TST-DAT-024.6`, `BaseExporterTest.kt`)*:
  • Set `CancellationSignal` returning `true` during file writing.
  • Verify sample loop aborts with `CancellationException` at start of loop iteration, partial output file is deleted, and `ExportResult(false, false, "Export cancelled")` is returned.
  7. *ExportManager Unique Work & Tagged Invalidation Test (`TST-DAT-024.7`, `ExportManagerTest.kt`)*:
  • Verify `ExportManager.startFullExportProcess` enqueues unique work `getUniqueWorkName(fileBaseName, fileFormat)` with `REPLACE` policy and tags `fileBaseName` and `exportInfo.toString()`.
  • Verify `invalidateWorkoutExport` cancels all matching tags and unique names before resetting DB.
  8. *WorkoutDeletionHelper Safe Deletion Test (`TST-DAT-024.8`, `WorkoutDeletionHelperTest.kt`)*:
  • Delete workout with blank or `"null"` base file name.
  • Verify deletion succeeds without `IllegalArgumentException` and cancels pending WorkManager tasks.
  9. *9-Language Localization & Specifier Audit (`TST-DAT-024.9`)*:
  • Verify string presence and format specifier consistency across all 9 locales.
  10. *Clean-Room Full Suite Regression Execution (`TST-DAT-024.10`)*:
  • Run `./gradlew testDebugUnitTest` asserting 100% test pass rate with zero regressions.
  11. *Stuck State Self-Healing Recovery Test (`TST-DAT-024.11`, `ExportStatusDatabaseManagerTest.kt`)*:
  • Insert export row in `PROCESSING` with `last_updated` older than 15 minutes of silence.
  • Assert row is lazily transitioned to `FINISHED_FAILED` on query while recent rows are untouched.
  12. *Active Long-Running Export Heartbeat Preservation Test (`TST-DAT-024.12`, `ExportStatusDatabaseManagerTest.kt`)*:
  • Assert export running for > 15 minutes with active periodic heartbeat updates remains in `PROCESSING`.
  13. *Input Sanitization at Entry Test (`TST-DAT-024.13`, `ExportManagerTest.kt`)*:
  • Call `exportWorkoutTo` or `newWorkout` with blank or `"null"` `fileBaseName`.
  • Verify input is rejected and zero invalid rows are written to `ExportStatus.db`.
  14. *Late-Start & Concurrent Heartbeat Race Resilience Test (`TST-DAT-024.14`, `ExportStatusDatabaseManagerTest.kt`)*:
  • Simulate concurrent worker heartbeat update while WorkManager liveness check is in flight.
  • Verify recovery check detects updated heartbeat on re-verification and aborts failure transition, keeping `PROCESSING` state.
  15. *Active Export with Recent Heartbeat Not Transitioned Test (`TST-DAT-024.15`, `ExportStatusDatabaseManagerTest.kt`)*:
  • Verify that an ongoing export with a recent heartbeat is NOT transitioned to FAILED by the recovery logic, even if total duration exceeds the threshold.
  16. *Worker I/O In-Flight Grace Period & Attempt ID Match Test (`TST-DAT-024.16`, `ExportStatusDatabaseManagerTest.kt`)*:
  • Verify that recovery logic does not terminate a worker currently performing I/O within the grace period or when attempt count has progressed.

### TST-MIG-042: **Real SQLite Robolectric Database Migration & Data Preservation Verification Suite** [Verified]
- **Requirement(s)**: `REQ-MIG-045`
- **Component**: **Real SQLite Robolectric Database Migration & Data Preservation Verification Suite**
- **Jira**: ``ATT-4005``
- **Test Description**:
  1. *WorkoutSummaries Real SQLite Upgrade Chain & Data Preservation Test (`TST-MIG-042.1`, `WorkoutSummariesRealSqliteMigrationTest.kt`)*:
  • Initialize real SQLite database with v22 schema and insert pre-existing workout rows.
  • Upgrade through `WorkoutSummariesDbHelper.onUpgrade(db, 22, 25)`.
  • Verify via `PRAGMA table_info` that `race`, `source`, and `count` columns exist.
  • Verify pre-existing workouts retain ID, name, timestamps, and receive `race = 0`, `source = 'TRACKED'`.
  • Verify new rows can be inserted and queried with all v25 columns.
  2. *SportType Real SQLite Non-Destructive Upgrade & Custom Sport Preservation Test (`TST-MIG-042.2`, `SportTypeRealSqliteMigrationTest.kt`)*:
  • Initialize real SQLite database with v1 schema containing default sports 1..5 (`WALK` with `baseSportType = 'UNKNOWN'`) and custom user sport (`_id = 6`, `UIName = 'Rollerblading'`).
  • Execute `SportTypeDbHelper.onUpgrade(db, 1, 3)`.
  • Assert `SportTypes` table was NOT dropped.
  • Assert custom sport `_id = 6` remains present with exact ID and name.
  • Assert `WALK` (`_id = 4`) has `baseSportType = 'RUN'`.
  • Assert `is_placeholder` column is added and defaults to `0`.
  3. *Equipment Real SQLite Upgrade & Retired Column Addition Test (`TST-MIG-042.3`, `EquipmentRealSqliteMigrationTest.kt`)*:
  • Initialize real SQLite database with v1 schema containing bikes, shoes, and links.
  • Execute `EquipmentDbHelper.onUpgrade(db, 1, 2)`.
  • Assert `Retired` column exists via `PRAGMA table_info`.
  • Assert existing equipment entries remain intact with `Retired = 0`.
  4. *Routes Real SQLite Upgrade & Waypoints Table Creation Test (`TST-MIG-042.4`, `RoutesRealSqliteMigrationTest.kt`)*:
  • Initialize real SQLite database with v5 schema containing routes and route points.
  • Execute `RoutesDbHelper.onUpgrade(db, 5, 10)`.
  • Assert `route_waypoints` table and spatial bounds columns exist.
  • Assert pre-existing routes remain intact and accessible.
  5. *TrackingViews Real SQLite Upgrade & SectionDividers Table Creation Test (`TST-MIG-042.5`, `TrackingViewsRealSqliteMigrationTest.kt`)*:
  • Initialize real SQLite database with v13 schema containing cockpits and rows.
  • Execute `TrackingViewsDbHelper.onUpgrade(db, 13, 14)`.
  • Assert `SectionDividersTable` exists in SQLite.
  • Assert existing cockpit tabs and rows are preserved.
  6. *Clean-Room Full Suite Regression Execution (`TST-MIG-042.6`)*:
  • Execute `./gradlew testDebugUnitTest` verifying 100% pass rate across all unit and Robolectric tests.

### TST-MIG-043: **Legacy SQLite Migration Hardening, Fast onUpgrade DDL, Background Backfill Convergence, and DAL Guard Verification Suite** [Verified]
- **Requirement(s)**: `REQ-MIG-046`
- **Component**: **Legacy SQLite Migration Hardening, Fast onUpgrade DDL, Background Backfill Convergence, and DAL Guard Verification Suite**
- **Jira**: ``ATT-4009``
- **Test Description**:
  1. *Legacy v3 -> v25 Real SQLite Migration Test (`TST-MIG-043.1`, `WorkoutSummariesRealSqliteMigrationTest.kt`)*:
  • Initialize real SQLite database at schema version 3 with baseline workout summaries.
  • Upgrade database via `onUpgrade(db, 3, 25)`.
  • Assert DDL completes without exception, all version 25 columns exist, and legacy rows are preserved.
  2. *Legacy v10 -> v25 Syntax & Column Guard Test (`TST-MIG-043.2`, `WorkoutSummariesRealSqliteMigrationTest.kt`)*:
  • Initialize real SQLite database at schema version 10 containing `WorkoutNamePatterns` table (`sportId int`).
  • Upgrade database via `onUpgrade(db, 10, 25)`.
  • Assert `DEFAULT '???'` and `WorkoutNamePatterns` checks execute without `sqlite3.OperationalError` or `SQLiteException`.
  3. *Cluster Migration v6 -> v11 Deterministic Column Test (`TST-MIG-043.3`, `WorkoutClusterRealSqliteMigrationTest.kt`)*:
  • Initialize real SQLite database at cluster schema version 6.
  • Upgrade database via `onUpgrade(db, 6, 11)`.
  • Assert all spatial bounds, altitude extrema, and counter columns are added via `addColumnIfNotExists` without swallowed exceptions.
  4. *Non-Blocking Fast Database Open Test (`TST-MIG-043.4`, `WorkoutSummariesRealSqliteMigrationTest.kt`)*:
  • Initialize real SQLite database at v16 with 200 mock workouts.
  • Trigger `onUpgrade(db, 16, 25)`.
  • Assert `onUpgrade` completes in $< 50\text{ ms}$ on the calling thread without opening `WorkoutSamples.db` or decoding polylines.
  5. *Idempotent Background Backfill Execution & Interruption Test (`TST-MIG-043.5`, `DatabaseBackfillManagerTest.kt`)*:
  • Populate database with workouts having unpopulated spatial bounds and extrema without coordinates.
  • Execute backfill routine, simulate interruption, resume to completion, asserting 100% convergence with zero duplicates.
  6. *DAL Graceful Degradation & On-Demand Fallback Test (`TST-MIG-043.6`, `WorkoutSummariesDatabaseManagerTest.kt`)*:
  • Query unmigrated workouts with `boundMinLat = NULL` and empty stream strings, asserting safe fallback and zero crashes.
  7. *9-Language Localization Audit (`TST-MIG-043.7`)*:
  • Audit `res/values*/strings.xml` confirming zero string modifications.
  8. *Clean-Room Full Suite Regression Execution (`TST-MIG-043.8`)*:
  • Execute `./gradlew testDebugUnitTest` asserting 100% pass rate.

### TST-DAT-025: **Google Drive Query Escaping, Account Cache Isolation, Atomic Download Staging & Transparent Scan Results Verification Suite** [Verified]
- **Requirement(s)**: `REQ-DAT-030`
- **Component**: **Google Drive Query Escaping, Account Cache Isolation, Atomic Download Staging & Transparent Scan Results Verification Suite**
- **Jira**: ``ATT-4014``
- **Test Description**:
  1. *Query Builder Escaping Unit Test (`TST-DAT-025.1`, `GoogleDriveClientTest.kt`)*:
  • Verify `GoogleDriveQueryBuilder.escapeQueryValue` escapes single quotes (`\'`) and backslashes (`\\`) correctly.
  2. *Query URL Encoding Unit Test (`TST-DAT-025.2`, `GoogleDriveClientTest.kt`)*:
  • Verify `ensureFolderHierarchy` encodes escaped queries in network calls when folder names contain quotes/backslashes.
  3. *Account Cache Isolation Unit Test (`TST-DAT-025.3`, `GoogleDriveClientTest.kt`)*:
  • Verify separate `GoogleDriveClient` instances with different account identifiers maintain isolated folder IDs without cache collision.
  4. *Atomic Eviction Unit Test (`TST-DAT-025.4`, `GoogleDriveClientTest.kt`)*:
  • Verify `client.evictFolder(folderId)` removes matching hierarchy entries from the encapsulated cache.
  5. *Bounded Self-Healing 404 Re-creation Unit Test (`TST-DAT-025.5`, `GoogleDriveUploaderTest.kt`)*:
  • Verify `GoogleDriveUploader` handles HTTP 404 by evicting stale folder ID, calling `ensureFolderHierarchy`, and retrying upload once.
  6. *Atomic Staging & Interruption Cleanup Unit Test (`TST-DAT-025.6`, `GoogleDriveClientTest.kt`)*:
  • Verify `downloadFileById` aborts on stream error, deletes the temporary `.part_*` file, and leaves destination file untouched.
  7. *Atomic Move & Durability Flush Unit Test (`TST-DAT-025.7`, `GoogleDriveClientTest.kt`)*:
  • Verify successful download durably writes and renames temporary file to destination file without leaving `.part_*` files.
  8. *Stale Part File 24h Purge Unit Test (`TST-DAT-025.8`, `GoogleDriveClientTest.kt`)*:
  • Verify `downloadFileById` purges `.part_*` files older than 24 hours while keeping recent ones.
  9. *Incomplete Recursive Listing Surface Unit Test (`TST-DAT-025.9`, `GoogleDriveClientRecursiveListingTest.kt`)*:
  • Verify `listFilesRecursivelyResult` returns `RecursiveScanResult` with `isComplete = false` and descriptive error on network/HTTP failure.
  10. *Successful Recursive Listing Unit Test (`TST-DAT-025.10`, `GoogleDriveClientRecursiveListingTest.kt`)*:
  • Verify `listFilesRecursivelyResult` returns all files with `isComplete = true` and `error = null`.
  11. *9-Language Localization & Specifier Audit (`TST-DAT-025.11`, `TranslationParityTest.kt`)*:
  • Verify 100% parity across all 9 locales for Google Drive error strings.
  12. *Clean-Room Full Regression Suite (`TST-DAT-025.12`)*:
  • Run `./gradlew testDebugUnitTest` verifying 100% pass rate with zero regressions.

### TST-DAT-026: **Atomic Concurrent-Safe Database Backup Snapshots, Storage Verification, and Singleton Helper Lifecycle Verification Suite** [Verified]
- **Requirement(s)**: `REQ-DAT-031`
- **Component**: **Atomic Concurrent-Safe Database Backup Snapshots, Storage Verification, and Singleton Helper Lifecycle Verification Suite**
- **Jira**: ``ATT-4011``
- **Test Description**:
  1. *Storage Space Verification & Guard Test (`TST-DAT-026.1`, `BackupManagerTest.kt`)*:
  • Mock context with `filesDir.usableSpace` less than 1.5x active database sizes.
  • Invoke `BackupManager.createBackup(context)`.
  • Verify method returns `null` and zero staging or temp files remain.
  2. *API 30+ VACUUM INTO Real SQLite Snapshot Test (`TST-DAT-026.2`, `BackupManagerRealSqliteTest.kt`)*:
  • Create real SQLite database in WAL mode with uncheckpointed write transactions.
  • Execute snapshot via `VACUUM INTO`.
  • Verify snapshot passes `PRAGMA integrity_check` returning `"ok"` and all committed rows exist without `-wal` file.
  3. *API 26–29 Fallback Checkpoint & Retry on BUSY Test (`TST-DAT-026.3`, `BackupManagerTest.kt`)*:
  • Configure database returning `BUSY` on initial checkpoint, succeeding on retry.
  • Verify checkpoint retries with exponential backoff and staging captures clean database files.
  4. *Concurrent Writer Non-Interference & Integrity Test (`TST-DAT-026.4`, `BackupManagerConcurrencyTest.kt`)*:
  • Backing `WorkoutSamples.db` with active background writes while `createBackup()` executes.
  • Verify writer completes without locking errors and snapshot passes `PRAGMA integrity_check`.
  5. *Singleton Helper Instance Identity & Reset Test (`TST-DAT-026.5`, `DbHelperSingletonTest.kt`)*:
  • Call `getInstance(context)` on `StravaUploadDbHelper`, `EquipmentDbHelper`, and `ActiveDevicesDbHelper` across threads.
  • Verify identical reference returned, and `resetForTesting()` allows clean recreation.
  6. *Zero Leaked Helpers in DatabaseConnectionManager Test (`TST-DAT-026.6`, `DatabaseConnectionManagerTest.kt`)*:
  • Track helper allocations before and after calling `quiesceAllDatabases(context, closeConnections = false)`.
  • Verify zero new `SQLiteOpenHelper` instances instantiated and no open connections leaked.
  7. *9-Language Localization & Specifier Audit (`TST-DAT-026.7`)*:
  • Verify zero string modifications across all 9 application locales.
  8. *Clean-Room Full Suite Regression Execution (`TST-DAT-026.8`)*:
  • Execute `./gradlew testDebugUnitTest` asserting 100% test pass rate with zero regressions.

### TST-DAT-027: **OAuth Credential Isolation, Android Auto Backup & Device Transfer Rules, and .attbackup Credential Exclusion Verification Suite** [Verified]
- **Requirement(s)**: `REQ-DAT-032`
- **Component**: **OAuth Credential Isolation, Android Auto Backup & Device Transfer Rules, and .attbackup Credential Exclusion Verification Suite**
- **Jira**: ``ATT-4023`, `ATT-4459``
- **Test Description**:
  1. *Legacy Credential Migration Test (`TST-DAT-027.1`, `AuthCredentialsStoreTest.kt`)*:
  • Populate default `SharedPreferences` with Strava tokens, athlete ID, OAuth state, Google Drive email/token, and Dropbox credential.
  • Execute `AuthCredentialsStore.migrateLegacyCredentials(context)`.
  • Verify all credentials exist in `auth_credentials_prefs` and are completely purged from default `SharedPreferences`.
  2. *Credential Read & Write Delegation Test (`TST-DAT-027.2`, `AuthCredentialsStoreTest.kt`)*:
  • Verify `TrainingApplication` getters/setters for Strava, Google Drive, and Dropbox credentials read and write from `AuthCredentialsStore` without writing to default `SharedPreferences`.
  3. *Android Auto Backup XML Rules Validation Test (`TST-DAT-027.3`, `BackupRulesXmlValidationTest.kt`)*:
  • Parse `data_extraction_rules.xml` and `full_backup_content.xml`.
  • Verify `auth_credentials_prefs.xml` is excluded from cloud backup, device transfer, and full backup domains.
  4. *Backup Archive Bundling Exclusion Test (`TST-DAT-027.4`, `BackupManagerCredentialExclusionTest.kt`)*:
  • Create mock storage with `auth_credentials_prefs.xml` populated with tokens.
  • Run `BackupManager.createBackup(context)`.
  • Assert `shared_prefs/auth_credentials_prefs.xml` is absent from the `.attbackup` archive, and zero tokens exist in the zip.
  5. *Restore Engine Sanitization & Re-Auth Test (`TST-DAT-027.5`, `MigrationEngineCredentialSanitizationTest.kt`)*:
  • Restore an archive containing legacy tokens in default preferences and a mock `auth_credentials_prefs.xml`.
  • Assert `auth_credentials_prefs.xml` was discarded, legacy token keys were stripped from default preferences, and cloud status requires re-authentication.
  6. *FileProvider Hardening Contract Test (`TST-DAT-027.6`, `FileProviderHardeningContractTest.kt`)*:
  • Verify `GenericFileProvider` and `provider_paths.xml` do not exist, and `file_paths.xml` contains zero `path="."` root exposure.
  7. *Clean-Room Regression Suite Execution (`TST-DAT-027.7`)*:
  • Run `./gradlew testDebugUnitTest` verifying 100% pass rate.
  8. *Legacy Key Normalization & Dual-Key Migration Test (`TST-DAT-027.8`, `AuthCredentialsStoreTest.kt`)*:
  • Populate default `SharedPreferences` with legacy keys `"dropboxCredential"`, `"googleDriveAccountEmail"`, `"SP_STRAVA_OAUTH_STATE"`, `"SP_STRAVA_OAUTH_STATE_TIMESTAMP"`.
  • Execute `AuthCredentialsStore.migrateLegacyCredentials(context)`.
  • Verify legacy keys are mapped to canonical keys in `auth_credentials_prefs` (`KEY_DROPBOX_CREDENTIAL`, `KEY_GOOGLE_DRIVE_ACCOUNT_EMAIL`, `KEY_STRAVA_OAUTH_STATE`, `KEY_STRAVA_OAUTH_STATE_TIMESTAMP`) and purged from default `SharedPreferences`.
  • Verify `readDropboxCredential()` successfully reads legacy or canonical keys.
  9. *Guarded BackupWorker Cloud Provider Check Test (`TST-DAT-027.9`, `BackupWorkerTest.kt`)*:
  • Set `uploadToDropbox = true` with missing Dropbox credential (`readDropboxCredential() == null`).
  • Execute `BackupWorker.doWork()`.
  • Verify Dropbox upload is skipped and backup completes as `LOCAL_SUCCESS` (or `SUCCESS` if Google Drive succeeds) rather than `PARTIAL_SUCCESS`.
  10. *Defensive Self-Healing Preferences Test (`TST-DAT-027.10`, `MainActivityWithNavigationTest.kt`)*:
  • Configure `uploadToDropbox = true` with null Dropbox credential.
  • Invoke `checkPreferences()`.
  • Verify `uploadToDropbox` is automatically reset to `false`.

### TST-DAT-028: **High-Performance Batch Workout Mapping, Non-Blocking Cluster Equipment Resolution & Consolidated Samples DB Telemetry Loading Verification Suite** [Verified]
- **Requirement(s)**: `REQ-DAT-033`, `REQ-DAT-009`
- **Component**: **High-Performance Batch Workout Mapping, Non-Blocking Cluster Equipment Resolution & Consolidated Samples DB Telemetry Loading Verification Suite**
- **Jira**: ``ATT-4003, ATT-4707``
- **Test Description**:
  1. *Batch Workout Mapping & Symmetry Contract Tests (`TST-DAT-028.1`, `WorkoutDataMappingSymmetryTest.kt`, `PeriodsRepositorySyncTest.kt`)*:
  • Verify `PeriodsRepository.getWorkoutsForRange` maps workouts via `RawCursorSnapshot` + `BatchMetadata` + `fromSnapshot` without invoking single-row `fromCursor` loop.
  • Verify `fromSnapshot` with expanded `BatchMetadata` (sport types, equipment names, locations, athlete metrics) produces identical `WorkoutData` fields to `fromCursor` (Rule 20).
  • Verify zero SQLite writes occur during batch cursor iteration over corrupted/legacy extrema.
  2. *Cluster Equipment Non-Blocking In-Memory Filter Tests (`TST-DAT-028.2`, `WorkoutClustersViewModelTest.kt`)*:
  • Verify `WorkoutClustersViewModel` precomputes/caches sport equipment maps on `Dispatchers.IO`.
  • Verify cluster filtering with active criteria executes without blocking the Main thread or invoking SQLite queries during layout/recomposition.
  • Verify identical filtering results between precomputed and direct lookup.
  3. *Consolidated Projected Samples DB Telemetry & Quoted Column Identifiers Tests (`TST-DAT-028.3`, `WorkoutRepositoryTelemetryTest.kt`, `WorkoutRepositoryStreamTest.kt`, `WorkoutRepositoryProjectionTest.kt`)*:
  • Verify `getWorkoutTrackPoints`, `getHeartRateZoneDistribution`, and `getPowerZoneDistribution` use explicit column projections with double-quoted SQL identifiers (`"\"${col.replace("\"", "\"\"")}\""`).
  • Verify in `WorkoutRepositoryProjectionTest` that querying workout samples tables containing source-qualified location columns (`LATITUDE (Google Fused)`, `LATITUDE (GPS)`, `LATITUDE (Network)`, and matching `LONGITUDE` columns) executes cleanly without `SQLiteException` across all `TrackType` entries (`BEST`, `GPS`, `FUSED`, `NETWORK`) and returns populated `PathPoint` lists.
  • Verify consolidated sample queries return identical track coordinates, bounds, and zone distribution percentages to multi-pass queries.
  4. *Clean-Room Regression Suite Execution (`TST-DAT-028.4`)*:
  • Execute `./gradlew testDebugUnitTest` verifying 100% pass rate.

### TST-DAT-029: **Database Schema Migrations, Index Verification, Routes N+1 Query Batching & Synchronized Transactional Clustering Engine Verification Suite** [Verified]
- **Requirement(s)**: `REQ-DAT-034`
- **Component**: **Database Schema Migrations, Index Verification, Routes N+1 Query Batching & Synchronized Transactional Clustering Engine Verification Suite**
- **Jira**: ``ATT-4008``
- **Test Description**:
  1. *Database Schema Migration & Index Verification Unit Tests (`TST-DAT-029.1`, `DatabaseMigrationIndexTest.kt`)*:
  • Verify `RoutesDbHelper.DB_VERSION == 11`, `WorkoutSummariesDbHelper.DB_VERSION == 26`, and `LapsDbHelper.DB_VERSION == 3`.
  • Verify that on fresh `onCreate`, all target indexes exist: `idx_route_points_route_id` on `route_points(route_id_fk)`, `idx_extrema_workout_sensor_extrema` on `ExtremumValues(workoutId, sensorType, extremaType)`, `idx_summaries_cluster_id` on `WorkoutSummaries(clusterId)`, `idx_summaries_file_base_name_nocase` on `WorkoutSummaries(fileBaseName COLLATE NOCASE)`, and `idx_laps_workout_id` on `Laps(workoutID)`.
  • Verify that upgrading from versions 10 -> 11 (`Routes.db`), 25 -> 26 (`WorkoutSummaries.db`), and 2 -> 3 (`Laps.db`) creates all target indexes idempotently.
  • Verify `EXPLAIN QUERY PLAN` confirms index usage for `route_points` foreign key queries, `ExtremumValues` lookup by workoutId/sensorType/extremaType, and `WorkoutSummaries` clusterId / fileBaseName lookups.
  2. *Routes N+1 Query Elimination & Batch Loading Unit Tests (`TST-DAT-029.2`, `RoutesDatabaseManagerOptimizationTest.kt`)*:
  • Verify `getAllRouteSummaries()` returns route summaries without loading coordinates into memory.
  • Verify `getAllRoutes()` returns identical `RouteWithPath` results with batched queries compared to legacy per-route loading.
  3. *Transactional Batching & In-Memory Cluster Caching Unit Tests (`TST-DAT-029.3`, `WorkoutClusterEngineOptimizationTest.kt`)*:
  • Verify `migrateHistory()` executes within an enclosing SQLite transaction without per-row journal syncs.
  • Verify `migrateHistory()` caches clusters in memory and avoids repetitive `getAllClusters()` database queries during candidate evaluation.
  4. *Concurrent Mutation Synchronization Unit Tests (`TST-DAT-029.4`, `WorkoutClusterEngineOptimizationTest.kt`)*:
  • Verify concurrent invocations of `migrateHistory`, `learnFromWorkout`, and `assignClusterToWorkout` across parallel threads execute serially without data races, deadlocks, or duplicate cluster creation.
  5. *Clean-Room Regression Suite Execution (`TST-DAT-029.5`)*:
  • Execute targeted database tests and verify 100% test pass rate across the full project test suite.

### TST-DAT-030: **Nullable Altitude Telemetry, Sea-Level Fidelity (0.0 m), Crop Stream Gap Resilience & Extrema Reconciliation Integrity Verification Suite** [Verified]
- **Requirement(s)**: `REQ-DAT-035`
- **Component**: **Nullable Altitude Telemetry, Sea-Level Fidelity (0.0 m), Crop Stream Gap Resilience & Extrema Reconciliation Integrity Verification Suite**
- **Jira**: ``ATT-4017``
- **Test Description**:
  1. *Repository Nullable Altitude Extraction & Telemetry Filter Unit Tests (`TST-DAT-030.1`, `WorkoutRepositoryTelemetryTest.kt`)*:
  • Verify `getWorkoutTrackPoints` and `getWorkoutTelemetryPoints` return `PathPoint.altitude == null` when cursor altitude is null.
  • Verify `getWorkoutTelemetryPoints` retains samples with sea-level altitude (`0.0 m`) even when HR, power, and speed are null.
  • Verify samples with null altitude and null other metrics are excluded.
  2. *Crop Workout Downsampling & Canyon Plunge Prevention Unit Tests (`TST-DAT-030.2`, `WorkoutRepositoryCropTest.kt` / `WorkoutRepositoryStreamTest.kt`)*:
  • Verify `cropWorkout` downsamples altitudes without injecting `0.0` for missing samples.
  • Verify cropped workout with missing altitude does not produce 0 m plunge artifacts in `ALTITUDE_STREAM`.
  • Verify workouts entirely lacking altitude omit `ALTITUDE_STREAM` (`encodedAltitudes == null`).
  3. *Authoritative Extrema Reconciliation Guard Unit Tests (`TST-DAT-030.3`, `WorkoutDataMapperAltitudeTest.kt`)*:
  • Verify `reconcileAltitudeExtrema` does not overwrite positive `recordedMin` (e.g. 450 m) with 0.0 when stream contains zero-gap artifacts.
  • Verify genuine sea-level workouts (`streamMin == 0.0` across contiguous samples) reconcile correctly to 0.0 m.
  • Verify healing of historical GPS startup spikes (`recordedMin < streamMin - 15.0`) remains 100% functional.
  4. *Trackless Aftermath Elevation Visibility Contract Tests (`TST-DAT-030.4`, `TracklessAftermathVisualContractTest.kt`)*:
  • Verify `TrackOnMapScreen` displays elevation profile for trackless workouts with genuine sea-level altitude (`0.0 m`).
  • Verify `TrackOnMapScreen` suppresses elevation profile when all altitude samples are `null`.
  5. *Elevation Smoothing & Bounds Gap Handling Unit Tests (`TST-DAT-030.5`, `ElevationSmoothingMathTest.kt`, `ElevationProfileBoundsTest.kt`)*:
  • Verify `smoothAltitudes` and `calculateElevationBounds` ignore or interpolate `null`/`NaN` points without collapsing minimum bounds to 0.0 m.
  6. *Clean-Room Regression Suite Execution (`TST-DAT-030.6`)*:
  • Execute `./gradlew testDebugUnitTest` verifying 100% test pass rate across the full test suite.

### TST-DAT-031: **Granular Dropbox Sync Preferences, Wi-Fi Network Constraints & Sync Timestamp Verification Suite** [Verified]
- **Requirement(s)**: `REQ-DAT-032`, `REQ-MIG-036`
- **Component**: **Granular Dropbox Sync Preferences, Wi-Fi Network Constraints & Sync Timestamp Verification Suite**
- **Jira**: ``ATT-4665``
- **Test Description**:
  1. *TrainingApplication Dropbox Preferences Unit Tests (`TST-DAT-031.1`, `TrainingApplicationDropboxPreferencesTest.kt`)*:
  • Verify default values: `uploadWorkoutsToDropbox() == true`, `uploadBackupToDropbox() == true`, `uploadToDropboxOnlyOnWifi() == true`, `getDropboxLastSyncTimestamp() == 0L`.
  • Verify getters and setters persist changes to `cSharedPreferences`.
  • Verify `getDropboxAccountEmail()` and `setDropboxAccountEmail()` store email in `AuthCredentialsStore.KEY_DROPBOX_ACCOUNT_EMAIL` (`auth_credentials_prefs.xml`) and purge on `deleteDropboxCredential()`.
  2. *ExportManager Dropbox Gating & Wi-Fi Constraints Unit Tests (`TST-DAT-031.2`, `ExportManagerDropboxGatingTest.kt`)*:
  • Verify Dropbox export work request is created when `uploadToDropbox() == true && uploadWorkoutsToDropbox() == true`.
  • Verify Dropbox export work request is skipped when `uploadWorkoutsToDropbox() == false`.
  • Verify `ExportManager.createWorkRequest()` sets `NetworkType.UNMETERED` when `uploadToDropboxOnlyOnWifi() == true` and `NetworkType.CONNECTED` when `false`.
  3. *BackupWorker & BackupRestoreViewModel Dropbox Gating & Constraints Unit Tests (`TST-DAT-031.3`, `BackupWorkerDropboxGatingTest.kt`)*:
  • Verify `BackupWorker.doWork()` and `BackupRestoreViewModel.uploadToCloud()` evaluate `dropboxConnected = uploadToDropbox() && uploadBackupToDropbox() && readDropboxCredential() != null`.
  • Verify `BackupWorker.buildConstraints()` sets `NetworkType.UNMETERED` when any active cloud backup provider requires Wi-Fi only, `NetworkType.CONNECTED` when cloud backup is enabled without Wi-Fi requirement, and `NetworkType.NOT_REQUIRED` when no cloud backup is enabled.
  4. *Dropbox Sync Timestamp & Defensive Account Profile Unit Tests (`TST-DAT-031.4`, `DropboxSyncTimestampTest.kt`)*:
  • Verify `DropboxUploader.uploadFile()` and `DropboxBackupManager.uploadBackup()` update `setDropboxLastSyncTimestamp(System.currentTimeMillis())` upon successful upload.
  • Verify `DbxClientV2.users().currentAccount` failure throws are caught defensively, returning `null` without crashing or failing authentication.
  5. *Clean-Room Regression Suite & Translation Parity Execution (`TST-DAT-031.5`)*:
  • Execute targeted tests, `TranslationParityTest`, and `./gradlew testDebugUnitTest` verifying 100% pass rate.

### TST-MIG-044: **SecureZipExtractor Symlinked Parent Directory Extraction & Symlink Rejection Boundary Verification Suite** [Verified]
- **Requirement(s)**: `REQ-MIG-047`, `REQ-MIG-040`
- **Component**: **SecureZipExtractor Symlinked Parent Directory Extraction & Symlink Rejection Boundary Verification Suite**
- **Jira**: ``ATT-4592``
- **Test Description**:
  1. *Symlinked Parent Directory Valid Archive Extraction Test (`TST-MIG-044.1`, `BackupImportSecurityTest.kt`)*:
  • Create a physical destination directory `real_dest` and a parent symlink `symlink_parent -> physical_parent`.
  • Pass `destDir = File(symlink_parent, "restore_staging")` to `SecureZipExtractor.extractBackupArchive()` with a valid backup archive.
  • Verify extraction succeeds cleanly, all entries are extracted without `SecurityException`, and files are present at the expected real destination.
  2. *Symlinked Parent Directory Traversal & Internal Symlink Rejection Test (`TST-MIG-044.2`, `BackupImportSecurityTest.kt`)*:
  • Using the symlinked parent destination fixture, attempt extraction of an archive containing a relative traversal entry (`../../evil.db`).
  • Verify extraction fails immediately with `SecurityException("Zip-slip path traversal attempt detected")` and destination staging is purged.
  • Attempt extraction of an archive containing an internal symlink entry.
  • Verify extraction fails with `SecurityException("Symbolic links are strictly prohibited in backup archives")`.
  3. *Top-Level Directory Whitelist with Symlinked Parent Test (`TST-MIG-044.3`, `BackupImportSecurityTest.kt`)*:
  • Using the symlinked parent destination fixture, attempt extraction of an archive containing unwhitelisted top-level entries (`malicious/exploit.bin`).
  • Verify extraction throws `SecurityException` indicating invalid backup entry outside whitelisted directories.
  4. *Full Restore & Incremental Import End-to-End Simulation Test (`TST-MIG-044.4`, `BackupImportSecurityTest.kt`)*:
  • Simulate `MigrationEngine.performFullRestore` and `ImportEngine.performIncrementalImport` unpacking into temporary staging paths rooted under a symlinked parent.
  • Verify both engines complete staging extraction without `SecurityException`.
  5. *9-Language Localization Audit (`TST-MIG-044.5`, `TranslationParityTest.kt`)*:
  • Audit `res/values*/strings.xml` verifying 100% parity across all 9 locales (0 new user-facing strings).
  6. *Clean-Room Full Suite Regression Execution (`TST-MIG-044.6`)*:
  • Execute `./gradlew testDebugUnitTest` verifying 100% pass rate across the full test suite.

### TST-MIG-045: **Restore Backup Card Button Labels, Icons & Disconnected Visibility Verification Suite** [Verified]
- **Requirement(s)**: `REQ-MIG-036`
- **Component**: **Restore Backup Card Button Labels, Icons & Disconnected Visibility Verification Suite**
- **Jira**: ``ATT-4664``
- **Test Description**:
  1. *9-Language Localization Parity (`TST-MIG-045.1`, `RestoreCardContractTest.kt` / `TranslationParityTest.kt`)*:
  • Verify all 4 restore button string resources (`restore_automatic_local_backup`, `restore_from_file`, `restore_from_dropbox`, `restore_from_google_drive`) exist across all 9 application locales (`values`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`) with zero missing entries.
  • Verify adherence to the standardized "Restore from ..." / "Aus ... wiederherstellen" nomenclature pattern across all locales.
  2. *RestoreTabContent Layout, Icon & Unconditional Visibility Contract Tests (`TST-MIG-045.2`, `RestoreCardContractTest.kt`)*:
  • Verify Dropbox restore button renders `Icons.Default.CloudDownload` instead of `Icons.Default.CloudUpload`.
  • Verify Google Drive restore button renders unconditionally without `if (isGoogleDriveConnected)` gating.
  • Verify Google Drive restore button applies `googleDriveRestoreColors` and `googleDriveRestoreBorder` (dimmed styling) when `isGoogleDriveConnected == false`.
  3. *ImportBackupTabsScreen Disconnected Google Drive Dialog Trigger Contract Tests (`TST-MIG-045.3`, `RestoreCardContractTest.kt`)*:
  • Verify tapping Google Drive restore when `isGoogleDriveConnected == false` triggers `showGoogleDriveDisconnectedDialog = true` and does NOT launch `showGoogleDriveRestoreConfirm`.
  • Verify tapping Google Drive restore when `isGoogleDriveConnected == true` triggers `showGoogleDriveRestoreConfirm = true`.
  • Verify `showGoogleDriveDisconnectedDialog` renders `AlertDialog` displaying `R.string.google_drive` and `R.string.google_drive_disconnected_status`.
  4. *Clean-Room Regression Suite Execution (`TST-MIG-045.4`)*:
  • Execute targeted migration unit tests and `TranslationParityTest` asserting 100% pass rate.

### TST-DAT-032: **SQLite Schema Evolution, onCreate/onUpgrade Parity & Automated Migration Verification Standard Audit** [Verified]
- **Requirement(s)**: `REQ-DAT-036`
- **Component**: **SQLite Schema Evolution, `onCreate`/`onUpgrade` Parity & Automated Migration Verification Standard Audit**
- **Jira**: ``ATT-3534``
- **Test Description**:
  1. *Coding Standards Section 2.3 Verification*:
  • Verify `docs/coding_standards.md` defines §2.3 mandating `onCreate()` and `onUpgrade()` parity for every database version increment.
  2. *Non-Null Safe Default Constraint Specification*:
  • Verify explicit rule requiring safe `DEFAULT` values for new `NOT NULL` columns during `ALTER TABLE` upgrades.
  3. *Automated Migration Unit Test Requirement*:
  • Verify mandated automated schema equivalence unit tests asserting fresh `onCreate()` vs upgraded `onUpgrade()` schema identity.

### TST-DAT-033: **Resilient Google Drive Background Upload Retry, Post-Restore Re-Auth Parity & Stuck Export Recovery Verification Suite** [Verified]
- **Requirement(s)**: `REQ-DAT-037`
- **Component**: **Resilient Google Drive Background Upload Retry, Post-Restore Re-Auth Parity & Stuck Export Recovery Verification Suite**
- **Jira**: ``ATT-4922``, ``ATT-5081``
- **Test Description**:
  1. *Silent Token Refresh Fallback on Null Cached Token (`TST-DAT-033.1`, `GoogleDriveUploaderTest.kt`, `GoogleDriveBackupManagerTest.kt`)*:
  • Configure `uploadToGoogleDrive = true` and `getGoogleDriveAuthToken() = null` with mocked `GoogleDriveAuthManager.refreshTokenSync()` returning a valid token.
  • Execute `GoogleDriveUploader.doExport()` and `GoogleDriveBackupManager.uploadBackup()`.
  • Verify `refreshTokenSync` is called, the fresh token is stored and used, and the export/backup succeeds.
  2. *Post-Restore Preference Sanitization & Connected State Evaluation (`TST-DAT-033.2`, `AuthCredentialsStoreTest.kt`, `GoogleDriveSettingsDialogTest.kt`)*:
  • Populate default preferences with `uploadToGoogleDrive = true` and `uploadToDropbox = true` with empty `auth_credentials_prefs.xml` and no Google Sign-In account.
  • Execute `AuthCredentialsStore.sanitizeAfterRestore(context)`.
  • Verify `uploadToGoogleDrive` and `uploadToDropbox` are set to `false`.
  • Verify `GoogleDriveSettingsDialog` computes `isConnected == false` when token is null and no Google account is signed in.
  3. *Transient Error Classification & Retry Contract in Cloud Uploaders (`TST-DAT-033.3`, `GoogleDriveUploaderTest.kt`, `DropboxUploaderTest.kt`)*:
  • In `GoogleDriveUploaderTest`, mock `IOException`, HTTP 408, HTTP 429, and HTTP 500/503 during folder resolution and file upload.
  • Verify `doExport` returns `ExportResult(false, true, ...)`.
  • In `DropboxUploaderTest`, mock `IOException`, `NetworkIOException`, `RetryException`, and `ServerException`.
  • Verify `doExport` returns `ExportResult(false, true, ...)`.
  4. *Stuck Credential Failure Export Recovery & Re-Queueing (`TST-DAT-033.4`, `MainActivityGoogleDriveStartupRecoveryTest.kt`, `ExportManagerTest.kt`, `ExportStatusDatabaseManagerTest.kt`)*:
  • Insert export rows in `ExportStatus.db` with `FINISHED_FAILED` and answer `"Google Drive credential is null or not linked"`.
  • Invoke stuck export recovery on re-authentication and on application startup (`MainActivityWithNavigation.checkPreferences()`).
  • Verify status of matching rows transitions to `WAITING` with answer cleared, ready for WorkManager re-queueing.
  • Verify silent token refresh executes if cached token is null but an active Google account is signed in.
  5. *Invariant & Non-Retryable Failure Preservation (`TST-DAT-033.5`, `GoogleDriveUploaderTest.kt`, `DropboxUploaderTest.kt`)*:
  • Simulate non-retryable failures: missing local file (`!file.exists()`), permanent unrecoverable HTTP 401/403 authorization failure, unlinked account without recovery.
  • Verify `doExport` returns `shallRetry = false`, preventing unbounded WorkManager retry loops.
  6. *9-Language Localization Audit (`TST-DAT-033.6`, `TranslationParityTest.kt`)*:
  • Verify 100% parity across all 9 application locales with zero missing string entries.
  7. *Clean-Room Regression Suite Execution (`TST-DAT-033.7`)*:
  • Run targeted package unit tests (`exporter.*`, `cloud.*`, `migration.*`, `security.*`) and verify 100% pass rate.

### TST-MIG-046: **Strava Bulk Export Archive Ingestion Pipeline, Bilingual CSV Metadata Enrichment, Transparent GZIP Decompression, Tolerant XML Deserialization, Equipment Sync, and Duplicate Re-Upload Prevention Verification Suite** [Verified]
- **Requirement(s)**: `REQ-MIG-048`
- **Component**: `StravaBulkExportImporter.kt`, `StravaCsvParser.kt`, `LegacyImportEngine.kt`, `ImportBackupTabsScreen.kt`, `TrackpointModels.kt`, `EquipmentDbHelper.java`, `StravaUploadDbHelper.java`
- **Jira**: `ATT-4957`, `ATT-5471`
- **Test Description**:
  1. *Language-Independent & Multi-Line RFC 4180 CSV Metadata Parser (`TST-MIG-046.1`, `StravaCsvParserTest.kt`)*:
  • Verify parsing of `activities.csv` across German, English, and non-DE/EN Strava exports (French, Spanish, Japanese) via hybrid resolution (header aliases, filename pattern detection `^activities/.*`, and canonical fixed column indices).
  • Verify gear extraction from `bikes.csv` and `shoes.csv` using fixed canonical column fallbacks (Col 0 Name, Col 1 Brand, Col 2 Model).
  • Verify pruning of dead summary metric columns from `StravaActivityRow`.
  • Verify correct handling of multiline quoted descriptions containing commas, newlines, and escaped quotes (`""`).
  • Verify indexing and mapping of relative filenames (`activities/*.tcx.gz`, `*.fit.gz`, `*.gpx.gz`).
  2. *XML Leading Whitespace Sanitization & Trackpoint Models (`TST-MIG-046.2`, `TcxLeadingWhitespaceSanitizationTest.kt`)*:
  • Construct TCX stream fixture with leading ASCII whitespace (` `, `\t`, `\r`, `\n`) before `<?xml`.
  • Verify `stripBomAndLeadingWhitespace` (or equivalent stream sanitizer) cleanly skips whitespace and `TcxWorkoutParser` / `XmlPullParser` parses document without `XmlPullParserException`.
  3. *Streaming ZIP Decompression & In-Memory GZIP Handling (`TST-MIG-046.3`, `StravaZipImportEngineTest.kt`)*:
  • Verify `StravaZipImportEngine` processes `.fit.gz`, `.tcx.gz`, `.gpx.gz`, and uncompressed `.gpx` entries from a ZIP archive via streaming without staging uncompressed files to disk.
  • Verify Zip-Slip path traversal attempts are detected and rejected with `SecurityException`.
  4. *Metadata Enrichment, Equipment Matching & Deduplication (`TST-MIG-046.4`, `StravaZipImportEngineTest.kt`)*:
  • Verify imported workout records `WORKOUT_NAME`, `DESCRIPTION`, `GOAL`, `COMMUTE`, and mapped `BSportType` from CSV row.
  • Verify `bikes.csv` and `shoes.csv` match or insert into `EquipmentDbHelper` and assign valid `EQUIPMENT_ID`.
  • Verify pre-existing workouts are skipped (`DUPLICATE_SKIPPED`) without data modification.
  5. *Strava Activity ID Registration & Re-Upload Suppression (`TST-MIG-046.5`, `StravaZipImportEngineTest.kt`)*:
  • Verify imported workouts have their Strava `Activity ID` registered in `StravaUploadDbHelper` with status `Uploaded`.
  • Verify `WorkoutSummaries.UPLOAD_TO_STRAVA` is set to `0`, preventing automated re-upload.
  6. *9-Language Localization Parity (`TST-MIG-046.6`, `TranslationParityTest.kt`)*:
  • Verify all Strava bulk export string resources exist across all 9 locales (`values`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`) with zero missing keys and matching `%d` format tokens.
  7. *Clean-Room Regression Suite Execution (`TST-MIG-046.7`)*:
  • Execute targeted package unit tests (`com.atrainingtracker.trainingtracker.migration.*`) asserting 100% pass rate.
  8. *Strava Bulk Export Media & Caption Parsing (`TST-MIG-046.8`, `StravaBulkExportMediaTest.kt`)*:
  • Parse `activities.csv` containing pipe-separated `Medien` / `Media` filenames and `media.csv` with `Medien-Dateiname,Medienunterschrift`.
  • Verify `StravaBulkExportImporter` extracts `media/*` files to `filesDir/workout_photos/<workout_id>/` and persists photo rows with matched captions.
  • Verify Zip-Slip path traversal attempts in media filenames are rejected with `SecurityException`.

### TST-DAT-034: **Workout Photo Storage, Symmetrical Schema Migration v27, and EXIF/Trackpoint Interpolation Verification Suite** [Verified]
- **Requirement(s)**: `REQ-DAT-038`
- **Component**: `WorkoutSummariesDatabaseManager.java`, `DatabaseSchemaRegistry.kt`, `WorkoutPhotoManager.kt`, `WorkoutDeletionHelper.java`
- **Jira**: `ATT-43`
- **Test Description**:
  1. *Symmetrical SQLite Schema v27 Migration & Index Contract Test (`TST-DAT-034.1`, `WorkoutSummariesMigrationV27Test.kt`)*:
  • Verify `WorkoutSummariesDbHelper.DB_VERSION == 27` and `DatabaseSchemaRegistry.getMaxSupportedVersion("WorkoutSummaries.db") == 27`.
  • Create database at version 26 and execute `onUpgrade(db, 26, 27)`.
  • Create fresh database at version 27 via `onCreate(db)`.
  • Assert both schemas contain identical columns, types, and defaults for `workout_photos`, and index `idx_workout_photos_workout_id` exists.
  2. *EXIF Extraction & GPS Trackpoint Interpolation (`TST-DAT-034.2`, `WorkoutPhotoManagerTest.kt`)*:
  • Provide sample image with EXIF timestamp and GPS tags; verify exact extraction.
  • Provide sample image with EXIF timestamp but without GPS tags; mock `WorkoutSamples.db` trackpoints surrounding `taken_at_ms`.
  • Verify linear interpolation calculates matching latitude and longitude within the workout window.
  • Verify timestamps outside workout window leave coordinates as null.
  3. *Cascading Deletion & File Cleanup (`TST-DAT-034.3`, `WorkoutPhotoManagerTest.kt`, `WorkoutDeletionHelperTest.kt`)*:
  • Attach test photos creating records in `workout_photos` and files in `filesDir/workout_photos/<id>/`.
  • Delete single photo; verify DB row removed and file deleted.
  • Delete workout; verify all photo rows removed and workout photo folder purged.
  4. *Clean-Room Regression Suite Execution (`TST-DAT-034.4`)*:
  • Run targeted package tests (`com.atrainingtracker.trainingtracker.database.*`) with 100% pass rate.

### TST-MIG-047: **Bulk Import Chronological Ascending Ingestion Order Verification Suite** [Verified]
- **Requirement(s)**: `REQ-MIG-049`
- **Component**: `StravaBulkExportImporter.kt`, `SafDirectoryScanner.kt`, `BackupRestoreViewModel.kt`, `LegacyImportEngine.kt`
- **Jira**: `ATT-6039`
- **Test Description**:
  1. *Strava Bulk Export Ascending Order Processing (`TST-MIG-047.1`, `StravaBulkExportImporterTest.kt`)*:
  • Verify `StravaBulkExportImporter` sorts parsed CSV activities ascending by numeric `activityId.toLongOrNull() ?: Long.MAX_VALUE` (falling back to `reversed()` when non-numeric) prior to processing.
  • Assert that progress listener receives activities in ascending chronological order and earlier workouts are inserted first.
  2. *SAF Directory Scanner Ascending Filename Sorting (`TST-MIG-047.2`, `SafDirectoryScannerTest.kt`)*:
  • Verify `SafDirectoryScanner.scanDocumentFile` sorts discovered URIs ascending by document filename using `String.CASE_INSENSITIVE_ORDER`.
  • Assert that directories with arbitrary filesystem order return URIs strictly sorted by filename.
  3. *Cloud Recovery & Multi-URI Sorting (`TST-MIG-047.3`, `LegacyImportEngineDeduplicationTest.kt`)*:
  • Verify `bulkRecoverFromDropbox` and `bulkRecoverFromGoogleDrive` sort deduplicated cloud entries ascending by filename using `String.CASE_INSENSITIVE_ORDER` prior to channel dispatch.
  • Verify `BackupRestoreViewModel.importWorkoutFilesInternal` pre-sorts input URIs ascending by resolved filename.
  4. *9-Language Localization & Specifier Parity (`TST-MIG-047.4`, `TranslationParityTest.kt`)*:
  • Verify all import progress and status strings across all 9 locales (`values`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`) maintain 100% parity with zero missing keys or broken specifiers.
  5. *Clean-Room Regression Suite Execution (`TST-MIG-047.5`)*:
  • Execute targeted package tests (`com.atrainingtracker.trainingtracker.migration.*`) asserting 100% pass rate.

### TST-MIG-048: **In-Memory Existing Workout Deduplication Snapshot & Zero-I/O Fast-Forward Verification Suite** [Verified]
- **Requirement(s)**: `REQ-MIG-050`
- **Component**: `ExistingWorkoutsSnapshot.kt`, `StravaBulkExportImporter.kt`, `BackupRestoreViewModel.kt`, `LegacyImportEngine.kt`
- **Jira**: `ATT-5902`
- **Test Description**:
  1. *ExistingWorkoutsSnapshot Creation & Case-Insensitive Matching (`TST-MIG-048.1`, `ExistingWorkoutsSnapshotTest.kt`)*:
  • Verify snapshot loads `FILE_BASE_NAME` set from `WorkoutSummaries` and `ActivityId` set from `StravaUploadDbHelper` in a single pass.
  • Assert `containsFileBaseName` matches case-insensitively (`"Track_01"` matches `"track_01"`).
  • Assert `containsStravaActivityId` correctly identifies registered Strava IDs.
  2. *Strava Bulk Export Zero-I/O Fast-Forward Verification (`TST-MIG-048.2`, `StravaBulkExportImporterTest.kt`)*:
  • Given a Strava export ZIP containing duplicate activities whose base name or activity ID exists in the snapshot.
  • Verify `zip.getInputStream` is never invoked for duplicates, GZIP streams are not decompressed, and FIT/TCX/GPX parsers are never called.
  • Assert `skippedCount` is incremented and import finishes in memory.
  3. *BackupRestoreViewModel Zero-Copy Duplicate Elimination (`TST-MIG-048.3`, `BackupRestoreViewModelImportTest.kt`)*:
  • Given SAF URIs for files whose resolved display names exist in the snapshot.
  • Verify `contentResolver.openInputStream` is never called and temporary files are not written into `cacheDir`.
  • Assert `skippedCount` matches duplicate count.
  4. *Cloud Recovery In-Memory Deduplication (`TST-MIG-048.4`, `LegacyImportEngineDeduplicationTest.kt`)*:
  • Verify `bulkRecoverFromDropbox` and `bulkRecoverFromGoogleDrive` filter duplicate entries in memory using `ExistingWorkoutsSnapshot` without executing per-entry SQLite `SELECT` queries.
  5. *Clean-Room Regression Suite Execution (`TST-MIG-048.5`)*:
  • Execute targeted package tests (`com.atrainingtracker.trainingtracker.migration.*`) asserting 100% pass rate.

### TST-DAT-035: **Point-to-Point Route Apex Migration, Import Unification & Mapper Parity Suite** [Verified]
- **Target Release**: `V5.0.0`
- **Requirement(s)**: `REQ-DAT-039`
- **Component**: `WorkoutClusterEngine.kt`, `WorkoutClusterRepository.kt`, `LegacyImportEngine.kt`, `WorkoutDataMapper.kt`, `WorkoutClusterApexMigrationTest.kt`
- **Jira**: `ATT-6319`, `ATT-6686`
- **Test Description**:
  1. *Database Self-Healing Apex Migration v2 Contract Test (`TST-DAT-035.1`, `WorkoutClusterApexMigrationTest.kt`)*:
  • Verify in `WorkoutClusterApexMigrationTest.kt` that `healLegacyPointToPointApexes()` recomputes degenerated apex coordinates ($P_{\text{apex}} \approx P_{\text{end}}$ or delta > 25m) for point-to-point routes ($d \ge 150\text{ m}$) while leaving closed-loop routes ($d < 150\text{ m}$) unmodified.
  • Verify that workouts with terminal overshoots $\ge 50\text{ m}$ are no longer skipped.
  • Verify that `SP_KEY_LAST_APEX_REPAIR = "last_apex_repair_v2"` executes when stored value `< 2` and persists `2`.
  • Verify that cluster centroids (`maxDispLat`, `maxDispLng`) are updated to reflect the healed member workout apexes.
  2. *Legacy Import Pipeline Unification Test (`TST-DAT-035.2`)*:
  • Verify in `LegacyImportEngineTest` / `WorkoutClusterApexMigrationTest` that `LegacyImportEngine` calculates apex coordinates via `findApexFromPoints(start, points, end)` and passes `workoutPolyline` to `suggestCluster`.
  3. *WorkoutDataMapper Authoritative Apex Resolution Test (`TST-DAT-035.3`)*:
  • Verify in `WorkoutDataMapperTest` / `WorkoutClusterApexMigrationTest` that `resolveAuthoritativeApex` delegates to `findApexFromPoints` when `endLatLng` is provided.
  4. *Tier 1 Targeted Unit Test Regression (`TST-DAT-035.4`)*:
  • Execute targeted test suite (`database.WorkoutCluster*`, `migration.*`, `ui.aftermath.*`, `build.*`) asserting 100% pass rate.

### TST-DAT-036: **TCX Structured DTO Serialization, Parsing Decoupling & Round-Trip Verification Suite** [Verified]
- **Target Release**: `V5.0.0`
- **Requirement(s)**: `REQ-DAT-040`
- **Component**: `TcxDocument.kt`, `TcxSerializer.kt`, `TcxParser.kt`, `TCXFileWriter.java`, `TcxWorkoutParser.kt`, `TCXRoundTripTest.kt`, `TcxTrackpointParser.kt`
- **Jira**: `ATT-938`, `ATT-6693`, `ATT-6694`
- **Test Description**:
  1. *TCX DTO Serialization & Schema Compliance Contract Test (`TST-DAT-036.1`, `TcxSerializerTest.kt`)*:
  • Serialize a complete synthetic `TcxDocument` containing multi-lap data, TPX sensor extensions, and XML special characters (`&`, `<`, `>`, `"`, `'`).
  • Verify XML structure against Garmin TCX v2 sequence rules (`Id` -> `Lap`* -> `Notes`? -> `Creator`? -> `Extensions`? -> `Author`?).
  • Verify incremental streaming writer API (`startDocument`, `startActivity`, `startLap`, `writeTrackpoint`, `endLap`, `endActivity`, `endDocument`) yields identical schema-compliant XML without buffering samples in memory.
  • Verify `<Cadence>`, `<Watts>`, and `<RunCadence>` contain integer values only.
  2. *TCX DTO Streaming Parser Decoupling Test (`TST-DAT-036.2`, `TcxParserTest.kt`)*:
  • Parse valid Garmin TCX v2 and legacy `aTrainingTracker` TCX streams into `TcxDocument`.
  • Verify parsing of `<Courses>`, `<Course>`, and `<CoursePoint>` blocks into strongly typed DTOs.
  • Verify correct extraction of `att:ActivityExtension`, `att:LapExtension`, and bracketed workout name/description fallbacks.
  • Assert graceful handling of missing optional elements (no HR, no cadence, no GPS).
  3. *Bidirectional TCX Export-Import Round-Trip Verification (`TST-DAT-036.3`, `TCXRoundTripTest.kt`, `TrackpointXmlParserTest.kt`)*:
  • Export synthetic workouts across sport types (Running, Biking) with multiple laps and dense trackpoints to TCX via `TcxSerializer` and `TCXFileWriter`.
  • Re-parse the generated TCX via `TcxWorkoutParser` / `TcxParser`.
  • Assert 1:1 parity for workout name, notes, lap split timestamps, lap statistics, trackpoint streams, courses, and waypoints.
  • Specifically verify that workouts with custom name and empty description round-trip with workoutNotes as null (no leaking raw bracketed [WorkoutName]), description-only workouts round-trip correctly, laps with custom names preserve empty notes, and short unbracketed third-party notes parse into notes without leaking into name.
  • Verify `TcxTrackpointParser` backward compatibility when delegating to `TcxParser` across existing course and activity tests (`TrackpointXmlParserTest.kt`).
  4. *Existing Exporter & Parser Regression Suite (`TST-DAT-036.4`)*:
  • Run `TCXFileWriterWorkoutNameTest`, `TCXFileWriterLapTest`, and `TcxWorkoutParserTest`.
  • Verify 100% backward compatibility with existing tests.
  5. *Tier 1 Targeted Unit Test Regression (`TST-DAT-036.5`)*:
  • Execute targeted test suite (`--tests "com.atrainingtracker.trainingtracker.tcx.*" --tests "com.atrainingtracker.trainingtracker.exporter.*" --tests "com.atrainingtracker.trainingtracker.migration.*" --tests "com.atrainingtracker.trainingtracker.routes.*"`).
  • Assert 100% pass rate.

### TST-DAT-037: **Repository-Only Engine, Exporter & Migration Layer Verification Suite** [Verified]
- **Target Release**: `V5.0.0`
- **Requirement(s)**: `REQ-DAT-041`
- **Component**: `WorkoutClusterEngine.kt`, `LegacyImportEngine.kt`, `StravaUploader.kt`, `FitFileWriter.java`, `TCXFileWriter.java`, `WorkoutDeletionHelper.java`, `RepositoryEngineCleanlinessContractTest.kt`
- **Jira**: `ATT-6426`
- **Test Description**:
  1. *AST DatabaseManager Prohibition Contract Test (`TST-DAT-037.1`, `RepositoryEngineCleanlinessContractTest.kt`)*:
  • Verify via automated contract test that `WorkoutClusterEngine.kt`, `LegacyImportEngine.kt`, `StravaUploader.kt`, `FitFileWriter.java`, `TCXFileWriter.java`, and `WorkoutDeletionHelper.java` contain zero occurrences of `*DatabaseManager.getInstance(...)`.
  2. *Workout Clustering & Migration Engine Delegation Test (`TST-DAT-037.2`)*:
  • Run `WorkoutClusterEngineTest` and `LegacyImportEngineTest`.
  • Assert that cluster centroid heuristic calculations, recurring route identification, and TCX/GPX backup import execute with 100% functional and numeric parity via domain repository delegates.
  3. *FIT/TCX Exporter & Deletion Cascade Parity Test (`TST-DAT-037.3`)*:
  • Run `FitFileWriterTest`, `TCXRoundTripTest`, and `WorkoutDeletionHelperTest`.
  • Assert that binary FIT telemetry records, TCX XML documents, and database deletion cascade workflows maintain 100% bit-exact and transactional parity.
  4. *Tier 1 Targeted Unit Test Regression (`TST-DAT-037.4`)*:
  • Execute targeted test suite (`--tests "com.atrainingtracker.trainingtracker.database.*" --tests "com.atrainingtracker.trainingtracker.exporter.*" --tests "com.atrainingtracker.trainingtracker.migration.*" --tests "com.atrainingtracker.trainingtracker.tcx.*"`).
  • Assert 100% pass rate.

### TST-DAT-038: **True Repository Encapsulation & SQLite Decoupling Verification Suite** [Verified]
- **Target Release**: `V5.0.0`
- **Requirement(s)**: `REQ-DAT-042`
- **Component**: `WorkoutRepository.kt`, `WorkoutClusterRepository.kt`, `ExportStatusRepository.kt`, `RoutesRepository.kt`, `FitFileWriter.java`, `TCXFileWriter.java`, `BaseFileWriter.java`, `LegacyImportEngine.kt`, `WorkoutDeletionHelper.java`, `StravaUploader.kt`, `WorkoutClusterEngine.kt`, `RepositoryEngineCleanlinessContractTest.kt`
- **Jira**: `ATT-6698`
- **Test Description**:
  1. *Repository Reflection Encapsulation Test (`TST-DAT-038.1`, `RepositoryEngineCleanlinessContractTest.kt`)*:
  • Reflectively inspect all public and internal methods of `WorkoutRepository`, `WorkoutClusterRepository`, `ExportStatusRepository`, and `RoutesRepository`.
  • Assert that zero public methods return `android.database.Cursor`, `android.database.sqlite.SQLiteDatabase`, or any `*DatabaseManager` class.
  2. *Phase B AST Cleanliness & Cursor Import Prohibition Test (`TST-DAT-038.2`, `RepositoryEngineCleanlinessContractTest.kt`)*:
  • Inspect source AST / import statements of `FitFileWriter.java`, `TCXFileWriter.java`, `BaseFileWriter.java`, `LegacyImportEngine.kt`, `WorkoutDeletionHelper.java`, `StravaUploader.kt`, and `WorkoutClusterEngine.kt`.
  • Assert zero occurrences of `*DatabaseManager.getInstance(...)` and zero imports of `android.database.Cursor` or `*DatabaseManager`.
  3. *Memory-Bounded Sample Streaming Exporter Test (`TST-DAT-038.3`)*:
  • Run `FitFileWriterTest` and `TCXRoundTripTest` on synthetic workouts.
  • Verify that samples are streamed row-by-row via domain callbacks and that output FIT and TCX files match expected binary/XML outputs bit-for-bit.
  4. *Transactional Legacy Import Atomicity Test (`TST-DAT-038.4`)*:
  • Run `LegacyImportEngineTest`.
  • Verify multi-table atomic persistence of workout summaries, samples, and laps via repository methods, and verify compensatory rollback on simulated I/O errors.
  5. *Encapsulated Cascade Deletion Parity Test (`TST-DAT-038.5`)*:
  • Run `WorkoutDeletionHelperTest` and repository deletion tests.
  • Verify complete cascade deletion (sample table dropped, laps deleted, export status wiped, summaries removed) with identical order and WorkManager cancellation.
  6. *Tier 1 Targeted Unit Test Regression (`TST-DAT-038.6`)*:
  • Execute targeted test suite (`--tests "com.atrainingtracker.trainingtracker.ui.RepositoryEngineCleanlinessContractTest" --tests "com.atrainingtracker.trainingtracker.database.*" --tests "com.atrainingtracker.trainingtracker.exporter.*" --tests "com.atrainingtracker.trainingtracker.migration.*" --tests "com.atrainingtracker.trainingtracker.tcx.*"`).
  • Assert 100% pass rate.

### TST-EXP-042: **Garmin FIT Radar Threat Event & Developer Field Encoding Test** [Verified]
- **Requirement(s)**: `REQ-EXP-042`
- **Component**: `FitFileWriter.java`, `FitFileWriterRadarTest.kt`
- **Jira**: `ATT-5088`
- **Test Description**:
  1. *Native FIT Radar Threat Event Test*: Export synthetic workout containing overtaking vehicle passes ($\Delta \text{RADAR\_VEHICLE\_COUNT} > 0$); decode output using Garmin FIT SDK `FitDecoder`; assert emission of `EventMesg` (`Event.RADAR_THREAT_ALERT`, `EventType.MARKER`) with matching threat count, threat level, and approach speed.
  2. *MyBikeTraffic Developer Field Encoding Test*: Assert that `FitFileWriter` defines and serializes developer fields (`radar_current`, `radar_total`, `passing_speed`, `passing_speed_abs`) on `RecordMesg` according to FIT Protocol V2.0 specifications.
  3. *Non-Radar Invariant Test*: Verify workouts without radar data export standard FIT files without developer fields or radar event overhead.

### TST-RAD-007: **Radar Traffic & Close-Pass Strava Description & Share Summary Test** [Verified]
- **Requirement(s)**: `REQ-RAD-007`
- **Component**: `RadarTrafficSummaryFormatter.kt`, `StravaUploader.kt`, `ShareUtils.kt`, `RadarTrafficSummaryFormatterTest.kt`, `StravaUploaderRadarSummaryTest.kt`
- **Jira**: `ATT-5122`
- **Test Description**:
  1. *Standard Radar Summary Formatter Test (`RadarTrafficSummaryFormatterTest.kt`)*: Verify that given a `RadarTrafficSummary` with vehicle count, density, and approach speed, `RadarTrafficSummaryFormatter.format()` outputs the standardized single-line string with expected emoji badges and locale number formats across all 9 supported app languages.
  2. *High-Resolution V2 Close-Pass & Heavy Vehicle Summary Test (`RadarTrafficSummaryFormatterTest.kt`)*: Verify formatting with close-pass counts (`closePassCount > 0`, minimum distance) and heavy vehicle counts (`heavyVehicleCount > 0`), including singular and plural localization rules.
  3. *Zero-Vehicle & Disabled Preference Suppression Test (`RadarTrafficSummaryFormatterTest.kt`)*: Verify null return when total vehicles is 0 or summary is null.
  4. *Strava Uploader Description Append & Non-Destructive Update Test (`StravaUploaderRadarSummaryTest.kt`)*: Verify that `StravaUploader.doUpdate()` correctly appends the formatted summary line when `uploadStravaRadarSummary` is enabled, preserves existing user notes without overwriting, and avoids double-appending if the summary line is already present.
  5. *Workout Share Intent Text Test (`ShareUtilsTest.kt`)*: Verify that `Intent.EXTRA_TEXT` is populated with the formatted radar summary line when sharing a workout.
  6. *9-Language Translation Parity Audit (`TranslationParityTest.kt`)*: Verify 100% presence and argument-specifier parity for all `radar_summary_*` and `radar_strava_*` strings across all 9 localized `strings_radar.xml` files.

### TST-EXP-020: **Health Connect Export Status Tracking & Community Display Test** [Verified]
- **Requirement(s)**: `REQ-EXP-023`
- **Component**: `FileFormat.java`, `ExportType.java`, `TrainingApplication.java`, `HealthConnectManager.kt`, `ExportStatusDataProvider.kt`, `ExportStatusRepository.kt`, `ExportStatusDataProviderTest.kt`, `HealthConnectSyncTest.kt`, `ExportManagerFitTest.kt`
- **Jira**: `ATT-7670`
- **Test Description**:
  1. *FileFormat & Community Target Registration Test*: Verify `FileFormat.HEALTH_CONNECT` is defined under `FileFormat.ONLINE_COMMUNITIES` with UI title `R.string.health_connect_title` and included in `ExportType.COMMUNITY.getExportToFileFormats()`.
  2. *Application Setting Gate Test*: Verify `TrainingApplication.uploadToCommunity(FileFormat.HEALTH_CONNECT)` routes to `TrainingApplication.syncToHealthConnect()`.
  3. *Workout Initialization Lifecycle Test*: Verify `ExportManager.newWorkout(fileBaseName)` initializes `(ExportType.COMMUNITY, FileFormat.HEALTH_CONNECT)` as `TRACKING` when `syncToHealthConnect()` is enabled, and as `UNWANTED` when disabled.
  4. *Health Connect Status Recording & Broadcast Test*: Verify `HealthConnectManager.syncWorkout()` updates `(ExportType.COMMUNITY, FileFormat.HEALTH_CONNECT)` status to `FINISHED_SUCCESS` on success or `FINISHED_FAILED` with the error message in `ANSWER` on failure, and broadcasts `ExportStatusChangedBroadcaster.broadcastExportStatusChanged(context, fileBaseName)`.
  5. *Legacy Workout Synthesis & UI Display Test*: Verify `ExportStatusDataProvider.createGroupData` and `ExportStatusRepository.createGroupData` synthesize `HEALTH_CONNECT` as `UNWANTED` on historical workouts where the row is absent, format plural Community headers ("Strava and Health Connect") when both are active, and populate `details` with individual status entries.
  6. *Localization Parity Audit*: Verify `R.string.health_connect_title` and Community plural resources exist across all 9 supported language configurations.

### TST-MIG-050: **Multi-Device Incremental Cloud Auto-Import, Health Connect Relay Worker & Auto-Import Tab Interface Verification Suite** [Verified]
- **Requirement(s)**: `REQ-MIG-052`
- **Component**: `AutoImportManager.kt`, `HealthConnectWorkoutSyncWorker.kt`, `ImportBackupTabsScreen.kt`, `BackupRestoreViewModel.kt`, `LegacyImportEngine.kt`, `AutoImportContractTest.kt`, `AutoImportManagerTest.kt`, `HealthConnectWorkoutSyncWorkerTest.kt`, `TranslationParityTest.kt`
- **Jira**: `ATT-7748`
- **Test Description**:
  1. *Auto-Import Tab & Tab Navigation Index Contract Test (`AutoImportContractTest.kt`)*:
     - Verify `ImportBackupTabsScreen` renders 4 tabs with exact order: index 0 (`tab_import`), index 1 (`tab_auto_import`), index 2 (`tab_backup`), index 3 (`tab_restore`).
     - Verify Material 3 controls for master switch, Dropbox & Google Drive toggles, format selector (default `.fit`), Health Connect & Strava relay toggles, and Sync Now action.
  2. *AutoImportManager Incremental Delta & Pre-Download Deduplication Test (`AutoImportManagerTest.kt`)*:
     - Verify remote cloud entries are pre-filtered against `ExistingWorkoutsSnapshot` before downloading.
     - Verify non-interactive execution (cluster routes matched automatically without blocking dialogs).
     - Verify cooldown guard prevents redundant cloud polling within cooldown threshold.
  3. *HealthConnectWorkoutSyncWorker & Export Status Lifecycle Test (`HealthConnectWorkoutSyncWorkerTest.kt`)*:
     - Verify `HealthConnectWorkoutSyncWorker.enqueue(context, workoutId)` executes `HealthConnectManager.syncWorkout(..., force = true)` and tracks `(ExportType.COMMUNITY, FileFormat.HEALTH_CONNECT)` status.
  4. *9-Language Localization Parity (`TranslationParityTest.kt` / `AutoImportLocalizationTest.kt`)*:
     - Verify presence and non-empty content of all `auto_import_*` and `tab_auto_import` strings across all 9 locales (EN, DE, ES, FR, IT, JA, NL, PL, PT).
  5. *Clean-Room Regression Suite Execution*:
     - Verify `./gradlew testDebugUnitTest --tests "com.atrainingtracker.trainingtracker.migration.*" --tests "com.atrainingtracker.trainingtracker.cloud.healthconnect.*"`.

### TST-MIG-051: **Lossless FIT Workout Metadata, HRV Protocol & Bike Radar Round-Trip Verification Suite** [Verified]
- **Requirement(s)**: `REQ-MIG-053`
- **Component**: `FitFileWriter.java`, `FitWorkoutParser.kt`, `ParsedWorkoutData.kt`, `LegacyImportEngine.kt`, `FitLosslessRoundTripTest.kt`
- **Jira**: `ATT-7747`
- **Test Description**:
  1. *FIT Session Metadata Developer Fields Round-Trip Test (`FitLosslessRoundTripTest.kt`)*:
     - Verify `FitFileWriter` writes developer fields for `workout_name`, `notes`, `equipment_name`, `method`, `goal`, `is_commute`, `is_trainer`, and `is_race` onto `SessionMesg`.
     - Verify `FitWorkoutParser` decodes these developer fields from `SessionMesg` into `ParsedWorkoutData` with 100% value parity.
  2. *Standard FIT Session Metrics Serialization Test (`FitLosslessRoundTripTest.kt`)*:
     - Verify `normalizedPower`, `intensityFactor`, `trainingStressScore`, and `totalWork` are serialized onto `SessionMesg` by `FitFileWriter` and parsed into `ParsedWorkoutData` by `FitWorkoutParser`.
  3. *Bike Radar Developer Fields Import Test (`FitLosslessRoundTripTest.kt`)*:
     - Verify `FitWorkoutParser` decodes developer fields on `RecordMesg` into `bufferedSamples` and `foundSensors` for threat count, vehicle count, passing speed, passing distance, and large vehicle count.
  4. *Equipment Matching & Ingestion Test (`FitLosslessRoundTripTest.kt`)*:
     - Verify `LegacyImportEngine.importFromFitResult` matches `equipmentName` to existing equipment database records and sets `equipmentId`.
  5. *Third-Party FIT Backward Compatibility Test (`FitLosslessRoundTripTest.kt`)*:
     - Verify parsing standard FIT files lacking developer fields produces null metadata without crashing or throwing exceptions.

### TST-EXP-043: **Garmin FIT Pedal Dynamics Export, Online Aggregation & Lossless Round-Trip Test** [Verified]
- **Requirement(s)**: `REQ-EXP-043`
- **Component**: `FitFileWriter.java`, `FitWorkoutParser.kt`, `WorkoutExportHeader.kt`, `WorkoutRepository.kt`, `FitFileWriterTest.kt`, `FitLosslessRoundTripTest.kt`
- **Jira**: `ATT-8196`
- **Test Description**:
  1. *Per-Record Trackpoint Encoding Test (`FitFileWriterTest.kt`)*:
     - Verify `FitFileWriter` serializes `LeftRightBalance` on `RecordMesg` with `0x80` Right bitmask (`(Math.round(rightPct) & 0x7F) | 0x80`), `leftTorqueEffectiveness`, `rightTorqueEffectiveness`, `leftPedalSmoothness`, `rightPedalSmoothness`, and `combinedPedalSmoothness`.
  2. *Session & Lap Online Summary Aggregation Test (`FitFileWriterTest.kt`)*:
     - Verify `LapMesg` and `SessionMesg` serialize `LeftRightBalance100` with `0x8000` Right bitmask (`0.01%` resolution) and write average TE and PS values across recorded samples.
     - Verify workouts without pedal dynamics omit all balance, TE, and PS fields from `RecordMesg`, `LapMesg`, and `SessionMesg` without writing 0% defaults.
  3. *Lossless FIT Round-Trip Test (`FitLosslessRoundTripTest.kt`)*:
     - Verify `FitWorkoutParser` decodes balance, TE, and PS from `RecordMesg` into `bufferedSamples` and registers `SensorType` entries in `foundSensors`, maintaining exact bilateral values without inversion.
  4. *Clean-Room Regression Suite Execution*:
     - Verify `./gradlew testDebugUnitTest --tests "com.atrainingtracker.trainingtracker.exporter.*" --tests "com.atrainingtracker.trainingtracker.migration.*"`.

---

### TST-EXP-044: **Polar Raw Sensor Sidecar Export & Aftermath Diagnostic Bundle Share Test Suite (`ATT-8020`)** [Verified]
- **Requirement(s)**: `REQ-EXP-044` (`REQ-EXP-044.1`..`REQ-EXP-044.4`)
- **Component**: `FileFormat.java`, `ExportType.java`, `ExportManager.java`, `RawSensorFileExporter.kt`, `DropboxUploader.java`, `GoogleDriveUploader.kt`, `SensorDiagnosticBundlePackager.kt`, `SensorDiagnosticShareSheet.kt`, `ExportSettingsDialog.kt`, `TranslationParityTest.kt`
- **Jira**: `ATT-8020`
- **Test Description**:
  1. *Raw Sensor Sidecar File Export & Absent File Graceful Skip (`TST-EXP-044.1`)*:
     - Verify `RawSensorFileExporter` copies existing `.polar_raw.csv.gz` sidecars to public downloads via `copyFileToDownloads()`.
     - Verify when the sidecar does not exist on disk, `RawSensorFileExporter`, `DropboxUploader`, and `GoogleDriveUploader` return a clean success/skip result without failing standard exports.
  2. *Cloud Uploader Integration (Dropbox & Google Drive) (`TST-EXP-044.2`)*:
     - Verify `DropboxUploader` and `GoogleDriveUploader` upload `raw_sensor/<fileBaseName>.polar_raw.csv.gz` to their respective cloud workout folders when present.
  3. *Diagnostic ZIP Bundle Assembly & Structure Integrity (`TST-EXP-044.3`)*:
     - Verify `SensorDiagnosticBundlePackager` creates a valid, uncorrupted `.zip` file containing `raw_telemetry.polar_raw.csv.gz`, `workout_summary.json`, `laps.json`, `samples_1hz.csv`, and `diagnostic_metadata.json` with user notes.
  4. *Privacy-Preserving GPS Stripping Verification (`TST-EXP-044.4`)*:
     - Verify when `includeGps = false`, `SensorDiagnosticBundlePackager` strictly omits latitude and longitude from `samples_1hz.csv` and `summary.json`.
     - Verify when `includeGps = true`, coordinates are preserved.
  5. *FileProvider Authority, 9-Locale Strings Parity & Rule 8.5 UI Verification (`TST-EXP-044.5`)*:
     - Verify `file_paths.xml` allows sharing from `cache/diagnostics/` via `FileProvider`.
     - Run `TranslationParityTest` verifying all 9 locales (`EN`, `DE`, `ES`, `FR`, `IT`, `JA`, `NL`, `PL`, `PT`) define all diagnostic bundle and raw sensor export labels without emojis (`Rule 38`).
     - Verify Stage 4 generates and inspects `docs/engineering/walkthroughs/img/ATT-8020_diagnostic_share_sheet.png` (`Rule 8.5`).

---

### TST-MIG-052: **Explicit `UPLOAD_TO_STRAVA = 0` Opt-Out Preservation & Tri-State Identity Inference Verification** [Verified]
- **Requirement(s)**: `REQ-MIG-054`
- **Component**: `WorkoutSummariesDatabaseManager.java`, `TcxImportStravaToggleTest.kt`, `WorkoutSummariesDatabaseManagerApplyIdentityTest.kt`
- **Jira**: `ATT-9150`
- **Test Description**:
  1. *Empty-DB TCX Import Opt-Out Preservation (`TcxImportStravaToggleTest.kt`)*: Remove the non-empty cluster seed workaround; import a TCX workout with `uploadToStrava = false` into an empty `RouteClusters.db` so `refreshClusters()` triggers self-healing `migrateHistory()` -> `assignClusterToWorkout()` -> `applyInferredIdentity()`. Verify `UPLOAD_TO_STRAVA == 0` and zero `ExportManager.exportWorkoutTo(..., STRAVA)` invocations.
  2. *Live `DEFAULT -1` Inference (`WorkoutSummariesDatabaseManagerApplyIdentityTest.kt`)*: Insert a workout row with `UPLOAD_TO_STRAVA = -1`, invoke `applyInferredIdentity()` with `uploadToStrava = 1` (and separately `0` for `REQ-EXP-006`), and verify `UPLOAD_TO_STRAVA` updates accordingly alongside `SPORT_ID`, `B_SPORT`, and `EQUIPMENT_ID`.
  3. *SQL `NULL` Inference (`WorkoutSummariesDatabaseManagerApplyIdentityTest.kt`)*: Insert a workout row with SQL `NULL` `UPLOAD_TO_STRAVA`, invoke `applyInferredIdentity()` with `uploadToStrava = 1`, and verify `cursor.isNull(0)` detection promotes it to `1`.
  4. *Explicit `0` and `1` Preservation & Non-Existent ID Safety (`WorkoutSummariesDatabaseManagerApplyIdentityTest.kt`)*: Verify explicit `0` stays `0` when identity proposes `1`, explicit `1` stays `1` when identity proposes `0`, and `applyInferredIdentity(999999L, identity)` completes cleanly without throwing.
- **Verification Evidence**: Verified (`ATT-9150`, SHA `aa9a407c`, Gate 4 `46/46` PASS across 7 suites): `TcxImportStravaToggleTest.kt` (`TcxImportStravaToggleTest.testImportFromTcx_uploadToStravaFalseVsTrue_persistsFlagAndSchedulesExport_TST_MIG_025`); `WorkoutSummariesDatabaseManagerApplyIdentityTest.kt` (`WorkoutSummariesDatabaseManagerApplyIdentityTest.applyInferredIdentity_populatesUploadToStrava_whenSchemaDefaultMinusOne_REQ_MIG_054_TST_MIG_052`, `WorkoutSummariesDatabaseManagerApplyIdentityTest.applyInferredIdentity_populatesUploadToStrava_whenSqlNull_REQ_MIG_054_TST_MIG_052`, `WorkoutSummariesDatabaseManagerApplyIdentityTest.applyInferredIdentity_preservesExplicitOptOutZero_REQ_MIG_054_TST_MIG_052`, `WorkoutSummariesDatabaseManagerApplyIdentityTest.applyInferredIdentity_preservesExplicitOptInOne_REQ_MIG_054_TST_MIG_052`, `WorkoutSummariesDatabaseManagerApplyIdentityTest.applyInferredIdentity_nonExistentWorkoutId_isSafeNoOp_REQ_MIG_054_TST_MIG_052`)

---

### TST-MIG-055: **Thread- & DST-Safe `java.time` GPX/TCX Timestamp Parsing & `BaseExporter` Column Index-0 Verification Suite (`ATT-6045`)** [Verified]
- **Target Release**: `V5.0.0`
- **Requirement(s)**: `REQ-MIG-055` (`REQ-MIG-055.1`, `REQ-MIG-055.2`)
- **Component**: `WorkoutTimestampParser.kt`, `GpxWorkoutParser.kt`, `TcxWorkoutParser.kt`, `LegacyImportEngine.kt`, `BaseExporter.java`, `WorkoutTimestampParserTest.kt`, `GpxWorkoutParserTest.kt`, `TcxWorkoutParserTest.kt`, `BaseExporterTest.kt`
- **Jira**: `ATT-6045`
- **Test Type**: Unit
- **Verification Method**: Unit
- **Implemented Unit Tests**:
  - `app/src/test/java/com/atrainingtracker/trainingtracker/migration/parsers/WorkoutTimestampParserTest.kt`: `formatIsoToUtcDbString_handlesOffsetsFractionalBareIsoAndDstGaps`, `computeDurationSeconds_handlesValidBoundsAndMalformedInputs`, `formatIsoToUtcDbString_concurrentContentionRemainsDeterministic` (`TST-MIG-055.1`, `TST-MIG-055.2`)
  - `app/src/test/java/com/atrainingtracker/trainingtracker/migration/parsers/GpxWorkoutParserTest.kt`: `testConcurrentMultiThreadGpxParsing_isDeterministic_TST_MIG_055_1`, `testParseDstBoundariesOffsetsAndFractionalSeconds_TST_MIG_055_2` (`TST-MIG-055.1`, `TST-MIG-055.2`)
  - `app/src/test/java/com/atrainingtracker/trainingtracker/migration/parsers/TcxWorkoutParserTest.kt`: `testConcurrentMultiThreadTcxParsing_isDeterministic_TST_MIG_055_1`, `testParseDstBoundariesOffsetsAndMalformedFallback_TST_MIG_055_2` (`TST-MIG-055.1`, `TST-MIG-055.2`)
  - `app/src/test/java/com/atrainingtracker/trainingtracker/exporter/BaseExporterTest.kt`: `testCursorHelpers_allowColumnIndexZeroAndRejectNegative_TST_MIG_055_3` (`TST-MIG-055.3`)
- **Test Description**:
  1. *Concurrent Multi-Thread Parsing (`TST-MIG-055.1` — `GpxWorkoutParserTest.kt`, `TcxWorkoutParserTest.kt`)*:
     - Invoke `GpxWorkoutParser.parse` and `TcxWorkoutParser.parse` concurrently from >= 3 worker threads across repeated iterations with distinct UTC dates; assert zero exceptions, deterministic `firstTime`/`lastTime`/`parsedLaps.startTime`, and intact lap duration calculation.
  2. *DST Boundaries & ISO-8601 Variants (`TST-MIG-055.2` — `GpxWorkoutParserTest.kt`, `TcxWorkoutParserTest.kt`)*:
     - Under `TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))`, verify spring-forward gap (`2026-03-29T02:30:00Z` -> `"2026-03-29 02:30:00"`, zero `+1h` shift), fall-back boundary (`2026-10-25T02:30:00Z` -> `"2026-10-25 02:30:00"`), fractional seconds (`.123Z`), explicit numeric offsets (`2026-10-15T16:00:00+02:00` -> `"2026-10-15 14:00:00"`, `-05:00`), bare local ISO (`2026-10-15T14:00:00` -> `"2026-10-15 14:00:00"`), and malformed fallback returning raw text cleanly.
  3. *`BaseExporter` Column Index `0` & Regression Contract (`TST-MIG-055.3` — `BaseExporterTest.kt`, `ArchitectureConformanceContractTest`)*:
     - Verify `BaseExporter.myGetStringFromCursor` and `myGetBooleanFromCursor` read valid values at column index `0` (while mapping `"" -> null` and `-1 -> null/false`).
     - Run `./gradlew :app:testDebugUnitTest --rerun --tests "com.atrainingtracker.trainingtracker.migration.*" --tests "com.atrainingtracker.trainingtracker.exporter.*" --tests "com.atrainingtracker.trainingtracker.build.ArchitectureConformanceContractTest"`.

---

### TST-DAT-041: **BatchMetadataLoader, Chunked Export-Status & Strava Batch Queries, and Lossless `fromCursor` Delegation Verification Suite (`ATT-6038`)** [Verified]
- **Target Release**: `V5.0.0`
- **Requirement(s)**: `REQ-DAT-045` (`REQ-DAT-045.1`..`REQ-DAT-045.4`)
- **Component**: `BatchMetadataLoader.kt`, `ExportStatusDatabaseManager.java`, `ExportStatusRepository.kt`, `ExportStatusDataProvider.kt`, `StravaUploadDbHelper.java`, `WorkoutDataMapper.kt`, `WorkoutRepository.kt`, `PeriodsRepository.kt`, `WorkoutClusterRepository.kt`
- **Jira**: `ATT-6038`
- **Test Type**: Unit / Integration
- **Verification Method**: Unit
- **Implemented Unit Tests**:
  - `app/src/test/java/com/atrainingtracker/trainingtracker/exporter/db/ExportStatusBatchQueryTest.kt`: `testGetExportRowsForWorkouts_chunksOver999BindArgsAndHealsOnce_TST_DAT_041_1`, `testStravaUploadDbHelper_getStravaActivityDataForWorkouts_chunksOver999BindArgs_TST_DAT_041_2` (`TST-DAT-041.1`, `TST-DAT-041.2`)
  - `app/src/test/java/com/atrainingtracker/trainingtracker/ui/components/export/ExportStatusDataProviderTest.kt`: `testCreateGroupDataFromRows_preloadedRows_matchesCreateGroupDataWithoutDbCall_TST_DAT_041_1` (`TST-DAT-041.1`)
  - `app/src/test/java/com/atrainingtracker/trainingtracker/repositories/BatchMetadataLoaderTest.kt`: `testLoadForSnapshots_populatesAllNineBatchMetadataMapsAndAthleteMetricsParity_TST_DAT_041_3`, `testLoadForSnapshots_emptyList_returnsEmptyBatchWithoutQueryingDbs_TST_DAT_041_3`, `testLoadForSingleWorkout_populatesSingleWorkoutBatchMapsAndSetsCardioFlag_TST_DAT_041_3` (`TST-DAT-041.3`)
  - `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/WorkoutRepositoryBatchLoadTest.kt`: `testLoadAllWorkouts_50WorkoutChunk_executesBoundedBatchQueriesAndZeroPerWorkoutFallbacks_TST_DAT_041_4` (`TST-DAT-041.4`)
  - `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/WorkoutDataMappingSymmetryTest.kt`: `testFromCursor_delegatesToFromSnapshotWithReconcileAndFullBatchMetadata_TST_DAT_041_5` (`TST-DAT-041.5`)
- **Test Description**:
  1. *Chunked Batch Export-Status & Dead Overload Removal (`TST-DAT-041.1` — `ExportStatusBatchQueryTest.kt`, `ExportStatusDataProviderTest.kt`)*:
     - Seed `> 999` (`1,200`) workout export rows in real SQLite and invoke `getExportRowsForWorkouts(fileBaseNames)`. Verify `<= 500` bind-arg chunking executes without `SQLiteException`, `healStaleProcessingRows()` executes at most **once** per batch call (`healStaleProcessingRows(null)` once, non-null `0`), returned rows match `getExportRows(fileBaseName)`, and preloaded `ExportStatusDataProvider.createGroupDataFromRows` / `createGroupDataFromEntries` yield identical `ExportStatusGroupData` with `0` extra DB calls; verify `getExportStatusMap` overloads are absent via reflection.
  2. *Chunked Strava Batch Query Parity (`TST-DAT-041.2` — `ExportStatusBatchQueryTest.kt`)*:
     - Seed `> 999` (`1,200`) Strava upload entries in real SQLite; invoke `StravaUploadDbHelper.getStravaActivityDataForWorkouts(fileNames)` and verify `<= 500` chunked queries return identical `Map<String, String>` values without `SQLiteException`.
  3. *`BatchMetadataLoader` Empty-List, Single-Workout & Full Metadata Parity (`TST-DAT-041.3` — `BatchMetadataLoaderTest.kt`)*:
     - Verify `BatchMetadataLoader` (in `repositories/`) populates all 9 `BatchMetadata` fields (`extrema`, `stravaData`, `clusterNames`, `laps`, `sportTypes`, `equipmentNames`, `locationNames`, `cardioPowerDynamics`, and `athleteMetrics`), verify `athleteMetrics` resolution matches `SettingsDataStoreJavaHelper.resolveEffectiveFtpAt` / `resolveEffectiveWeightKgAt` across historical entries (`timestamp_ms <= startTimeMs`), pre-history fallback (`getLatestEntry`), and `SettingsDataStore` defaults, and verify `loadForSnapshots(emptyList())` (zero DB queries) and `loadForSingleWorkout(snapshot)` (`5` single-workout maps + `hasCardioPowerDynamics = true`).
  4. *`loadAllWorkouts` Bounded Query Count & Repository Integration (`TST-DAT-041.4` — `WorkoutRepositoryBatchLoadTest.kt`)*:
     - Load a 50-workout page via `WorkoutRepository.loadAllWorkouts` (and verify `PeriodsRepository` / `WorkoutClusterRepository` batch loads); assert total auxiliary DB/loader calls stay `O(1)` per batch (`<= 12` vs `~750` N+1) with `0` per-workout `getExportRows` / `fromSnapshot` DB fallbacks and preserved `exportStatuses` + `WorkoutData` values.
  5. *Lossless `fromCursor` Delegation & Architecture Compliance (`TST-DAT-041.5` — `WorkoutDataMappingSymmetryTest.kt`, `ArchitectureConformanceContractTest`)*:
     - Verify `WorkoutDataMapper.fromCursor(Cursor)` delegates to `fromSnapshot(..., reconcile = true)` via `loadForSingleWorkout` (preserving `extrema`, `stravaData`, `clusterNames`, `laps`, `cardioPowerDynamics`, single-item `sportTypes`/`equipmentNames`/`locationNames`/`athleteMetrics`, and `reconcileAltitudeExtrema`/`resolveAuthoritativeApex` self-healing) and yields identical `WorkoutData` without breaking `ATT-6170` `loadWorkout` boundaries; verify `ArchitectureConformanceContractTest` (`0` net-new `ui/*` DB callers, `WorkoutRepository.kt <= 5,117` LoC) and `python3 tools/lint_cursor_safety.py` exit `0`.

---

### TST-EXP-045: **Bounded Crash-Safe Smartphone Raw Sensor Sidecar, Pure-JVM Replay & Multi-File Cloud Export Verification** [Verified]
- **Requirement(s)**: `REQ-EXP-045`
- **Component**: `SmartphoneRawTelemetryRecorder.kt`, `SmartphoneRawSensorCapture.kt`, `PhoneRawSidecarRecovery.kt`, `PhoneRawTelemetryReader.kt`, `RawSensorSidecarFiles.kt`, `SpeedAndLocationDevice.java`, `SpeedAndLocationDevice_ATTFused.kt`, `RawSensorFileExporter.kt`, `DropboxUploader.java`, `GoogleDriveUploader.kt`, `PolarRawTelemetryPruner.kt`, `SensorDiagnosticBundlePackager.kt`, `SensorsGpsFilterSection.kt`, `BackupRulesXmlValidationTest.kt`
- **Jira**: `ATT-9348`
- **Verification Evidence**: Verified (`ATT-9348`, SHA `94e7f204`, Gate 4 Bounce 1 `ATT-9471` `141/141` PASS across 21 suites, `0` fail, `0` skip, `Rule 7.5`):
  - `app/src/test/java/com/atrainingtracker/banalservice/devices/raw/SmartphoneRawTelemetryRecorderTest.kt`: `disabledByDefault_andMockContextWithoutFilesDir_neverThrowsAndCreatesZeroFiles_TST_EXP_045_1`, `plainJvmRelaxedMockContext_withoutFilesDirStub_returnsFalseWithoutInitializingDataStore_TST_EXP_045_1`, `emptySession_discardsWithoutCreatingArchiveOrTmp_TST_EXP_045_1`, `boundedDropOldestBackpressure_tracksExactDroppedFrameCountAndKeepsNewest_TST_EXP_045_1`, `rotationVector_threeFloatArray_derivesUnitQuaternionQw_TST_EXP_045_1`, `sensorCapture_registersAndRecordsWithoutAttFusedPaired_TST_EXP_045_1`, `sensorCapture_whenZeroSensorsRegistered_cleansUpHandlerThreadAndReturnsFalse_TST_EXP_045_1`, `stateLifecycleAndClockDomain_emitsInitialSportSwitchCarriageWithElapsedRealtimeNanos_TST_EXP_045_1`, `stopBlocking_isTimeoutBoundedWhenWriterStalls_TST_EXP_045_2`, `recordLocation_rejectsNonFiniteLatLonAndSanitizesNonFiniteOptionalFloats_TST_EXP_045_1` (`TST-EXP-045.1`, `TST-EXP-045.2`)
  - `app/src/test/java/com/atrainingtracker/banalservice/devices/SpeedAndLocationDevice_ATTFusedTest.kt`: `wheelAndGnssRawTap_recordsBeforeFeatureGuardsWithElapsedRealtimeClock_TST_EXP_045_1`, `onLocationChanged_whenGnssActive_recordsPreEkfRawFixExactlyOnceIncludingRejectedFixes_TST_EXP_045_1` (`TST-EXP-045.1`)
  - `app/src/test/java/com/atrainingtracker/banalservice/devices/raw/PhoneRawSidecarRecoveryTest.kt`: `recoverAbandonedTmpToFinal_salvagesIntactPreCrashRowsAndDropsPartialTail_TST_EXP_045_2`, `resumeRecorder_salvagesTruncatedTmpAndAppendsPostCrashRows_TST_EXP_045_2`, `truncatedNonNewlineTrailingGnssRow_isStrictlyDroppedByRecoveryAndReader_TST_EXP_045_2` (`TST-EXP-045.2`)
  - `app/src/test/java/com/atrainingtracker/banalservice/devices/raw/PhoneRawTelemetryReaderTest.kt`: `roundTripAllEightChannelsAndMetadata_pureJvm_TST_EXP_045_2`, `truncatedGzipEof_isHandledGracefullyWithIntactRowsPreserved_TST_EXP_045_2` (`TST-EXP-045.2`)
  - `app/src/test/java/com/atrainingtracker/trainingtracker/exporter/RawSensorFileExporterTest.kt`: `testDoExport_phoneOnlyAndBothSidecarsAndPhoneTmpSalvage_TST_EXP_045_3` (`TST-EXP-045.3`)
  - `app/src/test/java/com/atrainingtracker/trainingtracker/exporter/uploader/DropboxUploaderRawSensorTest.kt`: `testDoExport_multiFileRawSensorAndPartialFailure_TST_EXP_045_3` (`TST-EXP-045.3`)
  - `app/src/test/java/com/atrainingtracker/trainingtracker/exporter/uploader/GoogleDriveUploaderRawSensorTest.kt`: `testDoExport_multiFileRawSensorAndPartialFailure_TST_EXP_045_3` (`TST-EXP-045.3`)
  - `app/src/test/java/com/atrainingtracker/banalservice/devices/bluetooth_le/polar/PolarRawTelemetryPrunerTest.kt`: `smartphoneRawSidecar_hasSidecarDeleteAndRetentionPrune_TST_EXP_045_4` (`TST-EXP-045.4`)
  - `app/src/test/java/com/atrainingtracker/trainingtracker/ui/dialogs/SensorDiagnosticBundlePrivacyTest.kt`: `testPhoneRawSidecar_omittedWhenIncludeGpsFalseAndIncludedWhenTrue_TST_EXP_045_4` (`TST-EXP-045.4`)
  - `app/src/test/java/com/atrainingtracker/trainingtracker/security/BackupRulesXmlValidationTest.kt`: `testBackupRules_excludeDebugHeapAndHprofDirectories` (`TST-EXP-045.4`)
  - `app/src/test/java/com/atrainingtracker/trainingtracker/ui/settings/tuning/categories/SensorsGpsFilterSectionTest.kt`: `smartphoneRawTelemetryToggle_rendersAndInvokesCallback_TST_EXP_045_5`, `tuningPreferencesDataStore_persistsAndResetsSmartphoneRawTelemetryFlag_TST_EXP_045_5`, `coldStartFreshInstance_isEnabledImmediatelyReturnsTrueAfterPersistedOptIn_TST_EXP_045_1` (`TST-EXP-045.1`, `TST-EXP-045.5`)
- **Test Description**:
  1. *Opt-In Guard, Cold-Start Persistence, Bounded `DROP_OLDEST` Backpressure & Sensor Tap (`TST-EXP-045.1` — `SmartphoneRawTelemetryRecorderTest.kt`, `SensorsGpsFilterSectionTest.kt`, `SpeedAndLocationDevice_ATTFusedTest.kt`)*:
     - Verify default `recordSmartphoneRawTelemetryEnabled == false` produces `0` `.phone_raw.csv.gz*` files and `0` writers, plain-JVM relaxed MockK `Context` (with or without `filesDir` stub) returns `false` without initializing `TuningPreferencesDataStore`, and a cold-start fresh instance (`setInstanceForTesting(null)`) immediately returns `true` after persisted opt-in.
     - Flood `SmartphoneRawTelemetryRecorder` beyond `8,192` rows under a paused/slow writer; verify `DROP_OLDEST` retains newest rows, `getDroppedFrameCount()` matches exact drop count, empty sessions discard cleanly (`0` files), and `stop()` cancels its `CoroutineScope`.
     - Verify `SpeedAndLocationDevice_ATTFused` forwards `ROTVEC` with `values.size == 3` (deriving `qw`) and `size == 4`, and records raw `GYRO` when `isEffectiveGyroActive == false` without altering EKF gyro gating.
  2. *Self-Describing Schema, `.tmp` Crash Salvage & Pure-JVM `ATT-9349` Reader (`TST-EXP-045.2` — `PhoneRawSidecarRecoveryTest.kt`, `PhoneRawTelemetryReaderTest.kt`)*:
     - Record and round-trip `# metadata` JSON plus all 8 channels (`ACC`, `GYRO`, `ROTVEC`, `BARO`, `STEP`, `GNSS`, `WHEEL`, `STATE`) through pure-JVM `PhoneRawTelemetryReader`.
     - Truncate a flushed `.phone_raw.csv.gz.tmp` archive mid-stream; verify `PhoneRawSidecarRecovery` salvages intact pre-crash rows via `.salvage`, drops partial trailing lines cleanly, resumes/appends without corruption, and produces a valid RFC-1952 `.phone_raw.csv.gz`.
  3. *Multi-File `FileFormat.RAW_SENSOR` Export & Cloud Upload Matrix (`TST-EXP-045.3` — `RawSensorFileExporterTest.kt`, `DropboxUploaderRawSensorTest.kt`, `GoogleDriveUploaderRawSensorTest.kt`)*:
     - Verify `RawSensorSidecarFiles.resolveExportableSidecars()` salvages `.tmp` and resolves `(Polar-only, Phone-only, Both, Neither)` across Local Downloads (`RawSensorFileExporter`), Dropbox (`DropboxUploader`), and Google Drive (`GoogleDriveUploader`) without impacting FIT/TCX/GPX/CSV exports.
  4. *Retention, Cascade Deletion, Diagnostic Bundle Privacy & Auto-Backup Rules (`TST-EXP-045.4` — `PolarRawTelemetryPrunerTest.kt`, `SensorDiagnosticBundlePrivacyTest.kt`, `BackupRulesXmlValidationTest.kt`)*:
     - Verify `PolarRawTelemetryPruner.hasSidecar()`, `deleteSidecar()`, and `pruneExpiredSidecars()` cover `.phone_raw.csv.gz*` identically to `.polar_raw.csv.gz*`.
     - Verify `SensorDiagnosticBundlePackager` omits `.phone_raw.csv.gz` when `includeGps == false` (`0` lat/lon leakage) and includes it when `includeGps == true`.
     - Verify `BackupRulesXmlValidationTest` asserts `<exclude domain="file" path="raw_sensor" />` in `full_backup_content.xml` and `data_extraction_rules.xml` (`cloud-backup` & `device-transfer`).
  5. *Dual-Host Tuning UI, 9-Locale Parity & Architecture Contracts (`TST-EXP-045.5` — `SensorsGpsFilterSectionTest.kt`, `TranslationParityTest`, `TuningDesignGuidelinesContractTest`, `ArchitectureConformanceContractTest`)*:
     - Verify `TuningToggleItem` persistence and `initial = null` async form hydration (`Rule 82`) in both `AdvancedTuningScreen` and `AdvancedTuningDialog`.
     - Verify all 9 locales (`EN`, `DE`, `ES`, `FR`, `IT`, `JA`, `NL`, `PL`, `PT`) define `tuning_record_smartphone_raw_title` and `tuning_record_smartphone_raw_desc` in `strings_devices.xml` with `0` emojis, and monolith LoC ceilings (`SpeedAndLocationDevice_ATTFused.kt <= 1,500`, `TrackerService.java <= 3,559`, `TuningPreferencesDataStore.kt <= 2,410`, `TrainingApplication.java` untouched) pass.

---

### TST-EXP-046: **Pure-JVM Offline Simulation Replay Harness & Pure-JVM Polar Reader Verification** [Verified]
- **Requirement(s)**: `REQ-EXP-046`
- **Component**: `PolarRawMetadata.kt`, `PolarRawTelemetryReader.kt`, `OfflineReplayModels.kt`, `OfflineTelemetryReplayHarness.kt`, `OfflineReplayGroundTruth.kt`, `OfflineReplayCli.kt`, `app/build.gradle`
- **Jira**: `ATT-9349`
- **Implemented Tests**:
  - `app/src/test/java/com/atrainingtracker/banalservice/devices/bluetooth_le/polar/PolarRawTelemetryReaderTest.kt`: `readFile_emptyOrMissingFile_returnsEmptySession`, `readFile_validGzipSidecar_parsesMetadataAndRowsCorrectly`, `readFile_corruptGzip_handledGracefullyWithoutException`, `metadata_roundTripWithEscapedCharactersAndUnicode_pureJvm`, `metadata_malformedJson_fallsBackToDefaultsWithoutException`, `readFile_truncatedGzip_salvagesCompleteLinesAndDropsPartialTrailingRow` (`TST-EXP-046.1`, pure JVM without Robolectric)
  - `app/src/test/java/com/atrainingtracker/banalservice/replay/OfflineTelemetryReplayHarnessTest.kt`: `polarMetadataAndReader_executeOnPureJvmWithoutRobolectric`, `replay_syntheticRunningWorkout_phoneOnly_computesCarriageCadenceEkfAndErtsMetrics`, `replay_syntheticRunningWorkout_polarOnly_computesH10AndVerityCadenceAndDynamics`, `replay_veritySenseGyroOnlySidecar_preservesUnscaledDegPerSecAndRoutesSenseModel`, `replay_syntheticRunningWorkout_pairedPhoneAndPolar_isBitExactDeterministicAcrossRuns`, `diff_compareBaselineAndCandidate_computesExactQuantitativeDeltas`, `writeCsv_emitsDotDecimalOneHzRowsWithCanonicalHeader`, `groundTruth_verify_passesWithinBoundsAndReportsExplicitViolationsOnRegression` (`TST-EXP-046.1`, `TST-EXP-046.2`, `TST-EXP-046.3`)
  - `app/src/test/java/com/atrainingtracker/banalservice/replay/OfflineReplayCliTest.kt`: `cli_validInputsWithPassingTruth_printsScorecardWritesCsvAndJsonAndReturnsZero`, `cli_failingGroundTruth_printsViolationsAndReturnsNonZero`, `cli_missingOrInvalidArguments_returnsUsageErrorCode` (`TST-EXP-046.4`)
- **Test Description**:
  1. *Pure-JVM Polar Metadata & Chunked Reader (`TST-EXP-046.1` — `PolarRawTelemetryReaderTest.kt`, `OfflineTelemetryReplayHarnessTest.kt`)*:
     - Run on plain JVM (zero Robolectric) verifying `PolarRawMetadata` round-trip (including escaped quotes, `poolLength_m`, and malformed-JSON default fallback) and `PolarRawTelemetryReader.readFile()` small-chunk truncated-GZIP EOF recovery + strict non-newline trailing-row drop without `android.util.Log` or `org.json` errors.
  2. *Deterministic Multi-Sidecar Replay Across Production Estimators (`TST-EXP-046.2` — `OfflineTelemetryReplayHarnessTest.kt`)*:
     - Generate realistic synthetic `.phone_raw.csv.gz` (all 8 channels: running belt/pocket motion, baro climb, GNSS track, wheel/state) + `.polar_raw.csv.gz` (H10 200-Hz ACC + Verity Sense 52-Hz GYRO+ACC); replay phone-only, Polar-only, and paired archives twice and assert bit-exact identical `OfflineReplayScorecard` outputs (carriage mode %, transition count, Phone/H10/Verity cadence + pairwise MAE/bias, H10 VO/GCT, live EKF + ERTS distance/ascent/descent/min-max slope, cold-start time-to-motion latency).
  3. *Before-vs-After Diff, 1-Hz CSV Export & Ground-Truth Assertions (`TST-EXP-046.3` — `OfflineTelemetryReplayHarnessTest.kt`)*:
     - Verify `OfflineReplayDiff.compare(baseline, candidate)` computes exact metric deltas; verify `--csv` writes valid dot-decimal 1-Hz rows; verify `OfflineReplayGroundTruth` passes compliant replays (`violations.isEmpty()`) and fails out-of-tolerance replays with explicit violation messages.
  4. *Live Pure-JVM Gradle CLI Execution & Contract Verification (`TST-EXP-046.4` — `OfflineReplayCliTest.kt`, `./gradlew :app:replayRawTelemetry`, `ArchitectureConformanceContractTest`)*:
     - Verify `OfflineReplayCli` argument parsing, scorecard formatting, JSON/CSV emission, and non-zero exit status on ground-truth failure; execute `./gradlew :app:replayRawTelemetry -PphoneRaw=... -PpolarRaw=...` end-to-end on plain JVM confirming exit `0` and scorecard output; verify `ArchitectureConformanceContractTest` and `SystemArchitectureDesignContractTest` pass.

---

### TST-DAT-042: **`WorkoutRepository.loadWorkout` In-Memory Merge & Export-Status Preservation Verification (`ATT-6170`)** [Verified]
- **Target Release**: `V5.0.0`
- **Requirement(s)**: `REQ-DAT-046` (`REQ-DAT-046.1`..`REQ-DAT-046.3`)
- **Component**: `WorkoutRepository.kt`
- **Jira**: `ATT-6170`
- **Test Type**: Unit
- **Verification Method**: Unit
- **Verification Evidence**: Verified (`ATT-6170`, SHA `36609fff`, Gate 4 `ATT-9533` `25/25` PASS across 4 suites, `0` fail, `0` skip, `Rule 7.5`):
- **Implemented Unit Tests**:
  - `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/WorkoutRepositoryExportStatusTest.kt`: `testLoadWorkout_cachedWorkout_preservesExportStatusesAndTransientFieldsWhileUpdatingDbFields_TST_DAT_042_1`, `testLoadWorkout_uncachedWorkout_insertsSortedDescendingAndEmitsInitialWorkout_TST_DAT_042_2` (`TST-DAT-042.1`, `TST-DAT-042.2`)
  - `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/WorkoutRepositoryBatchLoadTest.kt` (`1/1` PASS), `WorkoutDataMappingSymmetryTest.kt` (`10/10` PASS), `ArchitectureConformanceContractTest.kt` (`11/11` PASS) (`TST-DAT-042.3`)
- **Test Description**:
  1. *Cached Workout Merge & Export-Status / Transient Field Preservation (`TST-DAT-042.1` — `WorkoutRepositoryExportStatusTest.kt`)*:
     - Seed `_allWorkouts` with a cached `WorkoutData` entry having populated `exportStatuses` (e.g., Strava, Dropbox, Google Drive chips), `mapPolyline`, `encodedAltitudes`, `encodedDistances`, and `extremaRows` with non-null `minLatLng`/`maxLatLng`.
     - Stub cursor mapping for `loadWorkout(id)` returning updated DB fields (`clusterId`, `clusterName`, `workoutName`, `sportId`, `sportName`, `equipmentId`, `equipmentName`) with empty `exportStatuses`, empty track/elevation strings, and null `minLatLng`/`maxLatLng` in `extremaRows`.
     - Invoke `loadWorkout(id)` and assert `_allWorkouts` preserves all cached `exportStatuses`, `mapPolyline`, `encodedAltitudes`, `encodedDistances`, and `extremaRows` (`minLatLng`/`maxLatLng`), updates the refreshed DB fields (`clusterId`, `clusterName`, `workoutName`, `sportId`, `equipmentId`), and posts the refreshed `WorkoutData` to `_initialWorkoutLoaded`.
  2. *Uncached Workout Insertion & Descending Sort (`TST-DAT-042.2` — `WorkoutRepositoryExportStatusTest.kt`)*:
     - Seed `_allWorkouts` with workouts at newer and older `startTimeS` values excluding target `id`; invoke `loadWorkout(id)` and assert the newly loaded workout is inserted at its descending `headerData.startTimeS` position and posted to `_initialWorkoutLoaded`.
  3. *Batch/Symmetry/Architecture Regression Parity (`TST-DAT-042.3` — `WorkoutRepositoryBatchLoadTest.kt`, `WorkoutDataMappingSymmetryTest.kt`, `ArchitectureConformanceContractTest.kt`)*:
     - Run `./gradlew :app:testDebugUnitTest --rerun --tests "com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepositoryExportStatusTest" --tests "com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepositoryBatchLoadTest" --tests "com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDataMappingSymmetryTest" --tests "com.atrainingtracker.trainingtracker.build.ArchitectureConformanceContractTest"` (`WorkoutRepository.kt <= 5,117` LoC); confirm `0` string edits (`Localization Parity: N/A`).

---

### TST-MIG-056: **`LegacyImportEngine` Dropbox Filename Sanitization & `SecureZipExtractor.sanitizeDriveFileName` Edge-Case Verification (`ATT-6174`)** [Verified]
- **Target Release**: `V5.0.0`
- **Requirement(s)**: `REQ-MIG-056` (`REQ-MIG-056.1`, `REQ-MIG-056.2`)
- **Component**: `LegacyImportEngine.kt`, `SecureZipExtractor.kt`
- **Jira**: `ATT-6174`
- **Test Type**: Unit
- **Verification Method**: Unit
- **Verification Evidence**: Verified (`ATT-6174`, SHA `993be8d5`, Gate 4 `ATT-9555` `30/30` PASS across 4 suites, `0` fail, `0` skip, `Rule 7.5`):
- **Implemented Unit Tests**:
  - `app/src/test/java/com/atrainingtracker/trainingtracker/migration/LegacyImportEngineCloudRecoveryTest.kt`: `testBulkRecoverFromDropbox_rejectsTraversalAndUnsafeNamesWhileRecoveringValidSibling_TST_MIG_056` (`TST-MIG-056.1`)
  - `app/src/test/java/com/atrainingtracker/trainingtracker/migration/BackupImportSecurityTest.kt`: `testSanitizeDriveFileName_rejectsTraversalAndSeparators` (`TST-MIG-056.2`)
  - `app/src/test/java/com/atrainingtracker/trainingtracker/ui/RepositoryEngineCleanlinessContractTest.kt` (`testLegacyImportEngine_zeroDatabaseManagerInstantiation` `1/1` PASS), `app/src/test/java/com/atrainingtracker/trainingtracker/build/ArchitectureConformanceContractTest.kt` (`11/11` PASS) (`TST-MIG-056.3`)
- **Test Description**:
  1. *Dropbox Bulk Recovery Traversal & Malformed Name Rejection (`TST-MIG-056.1` — `LegacyImportEngineCloudRecoveryTest.kt`)*:
     - Mock `DbxClientV2` to return remote Dropbox metadata entries including traversal (`../../evil_1.tcx`), POSIX/Windows separators (`sub/evil_2.gpx`, `sub\evil_3.fit`), `..` substring (`ride..fit`), null byte (`bad\u0000.fit`), and a benign entry (`valid_ride.tcx`).
     - Invoke `LegacyImportEngine.bulkRecoverFromDropbox` and assert `failedCount == 5`, `importedCount == 1`, `dbxClient.files().download(...)` is invoked ONLY for `valid_ride.tcx`, empty `workerDir` directories are cleaned up, and zero files are created outside `workerDir`.
  2. *`SecureZipExtractor.sanitizeDriveFileName` Null-Byte & Single-Dot Hardening (`TST-MIG-056.2` — `BackupImportSecurityTest.kt`)*:
     - Invoke `SecureZipExtractor.sanitizeDriveFileName` with `"evil\u0000.tcx"`, `"."`, `"../../escaped.fit"`, `"sub/dir/workout.fit"`, `"sub\\workout.fit"`, `"   "`, and `"2026-10-18-run.fit"`; assert `SecurityException` on all 6 invalid inputs and strict `workerDir` resolution on the valid filename.
  3. *Cleanliness & Architecture Contract Regression (`TST-MIG-056.3` — `RepositoryEngineCleanlinessContractTest.kt`, `ArchitectureConformanceContractTest.kt`)*:
     - Run `./gradlew :app:testDebugUnitTest --rerun --tests "com.atrainingtracker.trainingtracker.migration.LegacyImportEngineCloudRecoveryTest" --tests "com.atrainingtracker.trainingtracker.migration.BackupImportSecurityTest" --tests "com.atrainingtracker.trainingtracker.ui.RepositoryEngineCleanlinessContractTest" --tests "com.atrainingtracker.trainingtracker.build.ArchitectureConformanceContractTest"`; confirm `0` string edits (`Localization Parity: N/A`).

---

### TST-DAT-043: **Consolidated Database Lifecycle, Schema Introspection, Functional Combinators & Parameterized Stream Summary Parity Verification (`ATT-6036`)** [Verified]
- **Target Release**: `V5.0.0`
- **Requirement(s)**: `REQ-DAT-047` (`REQ-DAT-047.1`..`REQ-DAT-047.4`)
- **Component**: `BaseDatabaseManager.kt`, `SqliteSchemaUtils.kt`, `DatabaseExtensions.kt`, `StreamSummaryCalculator.kt`, `TrackingViewsRepository.kt`, 10 Java `*DatabaseManager.java` classes, 10 `PRAGMA table_info` callers, stream/bounds callers
- **Jira**: `ATT-6036`
- **Test Type**: Unit / Integration
- **Verification Method**: Unit / Integration
- **Verification Evidence**: Verified (`ATT-6036` Bounce 1, Stage 4 Bounce 1 `173/173` PASS across 30 suites, Gate 4 Bounce 1 `ATT-9592` `107/107` PASS across 16 suites, Stage 5 Bounce 1 Kotlin-first `BaseDatabaseManager.kt` verification `416/416` targeted Tier-1 PASS across 40+ suites incl. `JavaCoreMigrationStrategyContractTest` `5/5` PASS + `SqliteSchemaUtilsTest` `6/6` PASS; `3/3` safety linters PASS; `auto_gate.py` `PASS` SHA-256 bundle at `docs/engineering/test_evidence/tickets/ATT-6036/` & `att6036_emulator_smoke.png` live `emulator-5554` boot smoke `0` crashes):
- **Implemented Unit Tests**:
  - `app/src/test/java/com/atrainingtracker/database/BaseDatabaseManagerTest.kt` (`5/5` PASS), `SqliteSchemaUtilsTest.kt` (`6/6` PASS incl. strict fail-fast & lenient `addColumnIfNotExists`), `DatabaseExtensionsTest.kt` (`4/4` PASS) (`TST-DAT-043.1`, `TST-DAT-043.2`, `TST-DAT-043.3`)
  - `app/src/test/java/com/atrainingtracker/trainingtracker/util/StreamSummaryCalculatorTest.kt` (`5/5` Golden-Value PASS) (`TST-DAT-043.4`)
  - `app/src/test/java/com/atrainingtracker/trainingtracker/ui/tracking/TrackingViewsRepositoryTest.kt` (`mutateViewConfig_incrementsTriggerAndPreservesReturnValuesForMoveAndCopy`), 12 migrated `mDatabase` reflection test suites, `TryWithResourcesCursorAuditTest.kt`, `ArchitectureConformanceContractTest.kt` (`ErtsPostWorkoutRecomputer.kt` `10 -> 9`, `WorkoutSamplesDatabaseManager.java` `15 -> 14`) (`TST-DAT-043.1`, `TST-DAT-043.3`, `TST-DAT-043.5`)
- **Test Description**:
  1. *`BaseDatabaseManager<H>` Thread-Safety, `ATT-289` Reopen & Backup Quiescence (`TST-DAT-043.1` — `BaseDatabaseManagerTest.kt`, `DatabaseConnectionManagerTest.kt`, 12 migrated reflection tests)*:
     - Verify `BaseDatabaseManager.getDatabase()` opens lazily, returns the cached open `SQLiteDatabase` across concurrent threads (`volatile` DCL), closes the helper and reopens cleanly when `mDatabase.isOpen == false` (`ATT-289`), `closeDatabase()` / `isDatabaseOpen()` manage lifecycle state, and `setDatabaseForTesting()` injects test databases without reflection failure.
     - Verify `DatabaseConnectionManager.getActiveDatabases()` resolves all managers (`REQ-MIG-041.3`) and all 12 previously `mDatabase`-reflecting unit/NFR test suites pass cleanly.
  2. *`SqliteSchemaUtils` Quoted-Table Safety & Idempotent Column Migrations (`TST-DAT-043.2` — `SqliteSchemaUtilsTest.kt`, `TrackerService*Test`, DB migration suites)*:
     - Verify `getTableColumnNames()` returns case-insensitive `Set<String>` for plain and quoted/special-character table names (`ATT-4968` / `REQ-TRK-051.1`), handles missing tables without crashing, `hasColumn()` matches case-insensitively, `addColumnIfNotExists()` is idempotent with and without `DEFAULT` and throws fail-fast (`SQLiteException`) on `ALTER TABLE` failure for missing tables, `addColumnIfNotExistsLenient()` returns `false` on `ALTER TABLE` failure while remaining idempotent on valid tables, and `getTableColumnInfos()` parses `name`, `type`, `notNull`, `defaultValue`, and `isPrimaryKey` accurately for `ImportEngine`.
     - Verify `TrackerService.getTableColumnNames()` facade parity and all existing SQLite migration tests (`DevicesDatabaseManagerMigration*Test`, `SportTypeDatabaseUpgradeTest`, `TrackingViewsRealSqliteMigrationTest`, `WorkoutSummariesDatabase*Migration*Test`).
  3. *Functional Combinators (`DatabaseExtensions` & `TrackingViewsRepository.mutateViewConfig`) (`TST-DAT-043.3` — `DatabaseExtensionsTest.kt`, `TrackingViewsRepositoryTest.kt`)*:
     - Verify `Cursor.mapRows` maps all rows, returns empty list on empty cursor, and always closes the cursor (including on mapper exception); verify `SQLiteDatabase.inTransaction` commits and returns the block result on success and rolls back (`endTransaction()` without `setTransactionSuccessful()`) on exception.
     - Verify `TrackingViewsRepository` mutations execute DB writes on `Dispatchers.IO`, increment `configUpdateTrigger` on `Dispatchers.Main`, and preserve return values on `moveTabView()` and `copyTabView()`.
  4. *Parameterized `StreamSummaryCalculator` Pre-Refactor Golden-Value Parity (`TST-DAT-043.4` — `StreamSummaryCalculatorTest.kt`, `WorkoutSummariesAltitudeShiftTest.kt`, `WorkoutRepositoryCropTest.kt`, `LegacyImportEngine*Test`, `ErtsPostWorkoutRecomputerTest.kt`)*:
     - Establish Golden-Value fixtures per caller variant before refactoring: (a) `GeoBounds` from `LatLng` list & encoded polyline (`updateMapAndStreams`, `migrateSpatialBoundsStatic`, `cropWorkout`, `LegacyImportEngine`, `RoutesDatabaseManager`, `SegmentsDatabaseManager`), (b) `RAW_DELTA` non-null ascent/descent (`shiftAltitudeData` Case A & B) and nullable-gap-preserving `RAW_DELTA` (`cropWorkout`), (c) `MOVING_AVERAGE` 300-sample `ATT-301` ascent/descent (`LegacyImportEngine`), (d) downsampling variants (`stepSize = 20` with last-index retention, 5-sample legacy stride, distance-weighted missing-altitude interpolation) + `NumericalEncodingUtils` round-trip, and (e) `PolyUtil.simplify(10.0)` + `encode` (`TrackerService`, `LegacyImportEngine`, `ErtsPostWorkoutRecomputer`) vs un-simplified `encode` (`cropWorkout`). Assert exact bit-for-bit equality against pre-refactor reference outputs.
  5. *Architectural Governance, Cursor Leak & Layering Ratchet Contracts (`TST-DAT-043.5` — `TryWithResourcesCursorAuditTest.kt`, `ArchitectureConformanceContractTest.kt`)*:
     - Run `TryWithResourcesCursorAuditTest` (`REQ-DAT-043`), `ArchitectureConformanceContractTest` (`0` net-new `database -> ui.*` imports, downward ratchets locked in, monolith LoC ceilings respected), and `python3 tools/verify_requirement_governance.py`; confirm `0` `strings*.xml` changes (`Localization Parity: N/A`).

---

### TST-MIG-057: **Authoritative `DatabaseSchemaRegistry` Classpath Parity, Non-Eager Quiescence & Full `.attbackup` Restore Verification (`ATT-8122`)** [Verified]
- **Requirement(s)**: `REQ-MIG-057` (`REQ-MIG-057.1`–`REQ-MIG-057.4`)
- **Component**: `DatabaseSchemaRegistry.kt`, `DatabaseConnectionManager.kt`, `MigrationEngine.kt`, `BaseDatabaseManager.kt`, `TrackingSQLiteOpenHelper.kt`, `DatabaseSchemaRegistryParityContractTest.kt`, `BackupMigrationCycleTest.kt`, `DatabaseConnectionManagerTest.kt`, `ClimbsDatabaseRegistryTest.kt`, `DatabaseSchemaRegistryHrvTest.kt`
- **Jira**: `ATT-8122` | **Priority**: High | **Type**: Functional | **Verification Method**: Unit, Integration
- **Implemented Unit Tests**:
  - `app/src/test/java/com/atrainingtracker/trainingtracker/migration/DatabaseSchemaRegistryParityContractTest.kt`: `testAllProductionSqliteOpenHelpers_registeredWithExactVersionInDatabaseSchemaRegistry_TST_MIG_057_1`, `testDatabaseConnectionManager_tracksOnlyOpenedDatabasesWithoutEagerOpening_TST_MIG_057_2` (`2/2` PASS)
  - `app/src/test/java/com/atrainingtracker/trainingtracker/migration/BackupMigrationCycleTest.kt`: `testFullBackupWipeAndRestoreCycle_bundlesAndRestoresState_TST_MIG_001` (`3/3` PASS; unmodified `.attbackup` restore + `ATT-289` reopen)
  - `DatabaseConnectionManagerTest` (`5/5`), `ClimbsDatabaseRegistryTest` (`3/3`), `DatabaseSchemaRegistryHrvTest` (`3/3`), `BaseDatabaseManagerTest` (`5/5`), `BackupManagerRealSqliteTest` (`2/2`), `MigrationEngineClimbsRestoreTest` (`2/2`), `FullRestoreValidationSecurityTest` (`8/8`), `MigrationEngineCredentialSanitizationTest` (`2/2`), `BackupImportSecurityTest` (`14/14`), `PeriodSummariesDbTest` (`7/7`), `TrackingViewsDbMigrationV19Test` (`1/1`), `TrackingViewsDbMigrationV22Test` (`3/3`), `AthleteMetricsRealSqliteMigrationTest` (`3/3`), `ElevationCacheDatabaseManagerTest` (`14/14`), `WorkoutClusterDatabaseConnectionTest` (`1/1`), `ArchitectureConformanceContractTest` (`11/11`), `JavaCoreMigrationStrategyContractTest` (`5/5`)
- **Test Description**:
  1. *Classpath `SQLiteOpenHelper` $\leftrightarrow$ `DatabaseSchemaRegistry` Parity (`TST-MIG-057.1`, `DatabaseSchemaRegistryParityContractTest`)*:
     • Discover all concrete production `SQLiteOpenHelper` subclasses from compiled debug classes (`>= 22`), verify every helper's live `databaseName` and `DB_VERSION` equal `DatabaseSchemaRegistry.getMaxSupportedVersion(dbName)` exactly, verify `isVersionSupported(dbName, version)` is `true` and `version + 1` is `false`, verify typos `"KnownLocations.db"` and `"Pebble.db"` are removed, and verify legacy alias `"TrackingViews.db"` equals `TrackingViewsDbHelper.DB_VERSION`.
  2. *Non-Eager `DatabaseConnectionManager` Coverage & Reopen Recovery (`TST-MIG-057.2`, `DatabaseSchemaRegistryParityContractTest`, `DatabaseConnectionManagerTest`, `ClimbsDatabaseRegistryTest`, `DatabaseSchemaRegistryHrvTest`)*:
     • Assert `getActiveDatabases(context)` returns empty on a clean context without creating `.db` files on disk; open a subset including `PeriodSummaries.db`, `ElevationCache.db`, `AthleteMetrics.db`, `PebbleView.db`, `ExportStatus.db`, and `WorkoutSummaries.db` and assert strictly those opened DBs are returned, checkpointed, closed by `quiesceAllDatabases(context, closeConnections = true)`, and cleanly reopened afterward while unopened DB files remain absent on disk.
  3. *Unmodified `.attbackup` Full Backup-Wipe-Restore Cycle (`TST-MIG-057.3`, `BackupMigrationCycleTest`)*:
     • Seed `WorkoutSummaries.db`, `Laps.db` (v3), `Routes.db` (v11), `ExportStatus.db` (v2), `StartLocation2Altitude.db`, `RouteClusters.db`, and `SportTypeLinks.db`; create backup via `BackupManager.createBackup(context)` and pass the unmodified archive directly to `MigrationEngine.performFullRestore(context, backupFile)` without excluding any DB, asserting restore success and data survival.
  4. *Architecture & `ADR-001` Governance Contracts (`TST-MIG-057.4`)*:
     • Run `BaseDatabaseManagerTest`, `BackupManagerRealSqliteTest`, `MigrationEngineClimbsRestoreTest`, `PeriodSummariesDbTest`, `TrackingViewsDbMigrationV19Test`, `TrackingViewsDbMigrationV22Test`, `AthleteMetricsRealSqliteMigrationTest`, `ArchitectureConformanceContractTest`, and `JavaCoreMigrationStrategyContractTest`.
- **Verification Evidence**: Verified (`ATT-8122`, Gate 3 `ATT-9598` PASSED; `94/94` targeted unit/contract tests PASS across 19 suites via `./gradlew :app:testDebugUnitTest --rerun`, `0` fail, `0` err, `0` skip, `0` new compiler warnings; `WorkoutSamplesDatabaseManager.java` `1,498/1,500` LoC untouched; live `emulator-5554` boot smoke `CRASH_LOGCAT_CLEAN` + `docs/engineering/test_evidence/tickets/ATT-8122/screenshots/att8122_emulator_smoke.png`; `auto_gate.py` SHA-256 evidence bundle at `docs/engineering/test_evidence/tickets/ATT-8122/manifest.json`).

---

### TST-MIG-058: **FIT Epoch/APP_ID Scoping, HRV `java.time` Timestamps, GPX Peak `maxSpeed`/XML Escaping & Numeric Health Connect Calories Verification (`ATT-8127`)** [Verified]
- **Requirement(s)**: `REQ-MIG-058` (`REQ-MIG-058.1`–`REQ-MIG-058.5`)
- **Component**: `FitWorkoutParser.kt`, `FitFileWriter.kt`, `HrvPostWorkoutRecomputer.kt`, `WorkoutTimestampParser.kt`, `GpxWorkoutParser.kt`, `GPXFileWriter.java`, `HealthConnectRecordMapper.kt`
- **Jira**: `ATT-8127` | **Priority**: High | **Type**: Functional | **Verification Method**: Unit, Integration
- **Implemented Unit Tests**:
  - `app/src/test/java/com/atrainingtracker/trainingtracker/migration/parsers/FitWorkoutParserTest.kt`: `testResolveLapIndex_handlesSortedDuplicateNullAndUnsortedLaps_TST_MIG_058_1`, `testParseMultiLapFit_assignsExactLapNrFromEpochBounds_TST_MIG_058_1`, `testParseFit_ignoresForeignConnectIqDeveloperFieldsAndAcceptsOwnAppIds_TST_MIG_058_1`, `testParseFit_mixedForeignAndOwnDeveloperFieldsInSameFile_isolatesCleanly_TST_MIG_058_1`, `testParseFit_legacySignedByteRadarAppIdRemainsBackwardCompatible_TST_MIG_058_1`, `testParseFit_redefinedDeveloperDataIndexUsesMesgDefBoundAppId_TST_MIG_058_1` (`7/7` PASS)
  - `app/src/test/java/com/atrainingtracker/trainingtracker/exporter/writer/FitFileWriterRadarTest.kt` (`2/2` PASS, asserting exact 16-byte MyBikeTraffic UUID bytes without `0xFF` clamping), `FitLosslessRoundTripTest.kt` (`6/6` PASS), `FitFileWriterTest.kt` (`16/16` PASS), `LegacyImportEngineFitHrvTest.kt` (`3/3` PASS)
  - `app/src/test/java/com/atrainingtracker/trainingtracker/database/hrv/HrvPostWorkoutRecomputerTest.kt`: `parseTimestampMs_supportsAllUtcFormatsTrimFractionalAndDstWithoutShift_TST_MIG_058_2` (`14/14` PASS)
  - `app/src/test/java/com/atrainingtracker/trainingtracker/migration/parsers/GpxWorkoutParserTest.kt`: `testParseGpx_maxSpeedUsesPeakExplicitSpeedAndIgnoresOutliers_TST_MIG_058_3`, `testParseGpx_maxSpeedFallsBackToPeakIntraLapSegmentSpeedAndGuardsDt_TST_MIG_058_3`, `testParseGpx_subSecondHighFrequencyTrackpointsComputeExactMaxSpeed_TST_MIG_058_3` (`6/6` PASS) & `WorkoutTimestampParserTest.kt`: `parseIsoToEpochMillis_preservesSubSecondPrecisionOffsetsAndDstGaps_TST_MIG_058_3` (`4/4` PASS)
  - `app/src/test/java/com/atrainingtracker/trainingtracker/exporter/writer/GPXFileWriterTest.kt`: `testGpxExport_escapesXmlSpecialCharsInCreatorNameAndDescAndSkipsLapsDb_TST_MIG_058_4`, `testGpxExport_blankWorkoutNameFallsBackToStartTimeAndOmitsBlankDesc_TST_MIG_058_4` (`5/5` PASS), `FileExportersIntegrationTest.kt` (`3/3` PASS)
  - `app/src/test/java/com/atrainingtracker/trainingtracker/cloud/healthconnect/HealthConnectRecordMapperTest.kt`: `testCaloriesExtraction_underGermanLocaleUsesNumericPrimitiveAndIgnoresLocalizedStrings_TST_MIG_058_5` (`10/10` PASS)
  - `PowerPhysiologyCalculatorTest` (`18/18` PASS), `ArchitectureConformanceContractTest` (`11/11` PASS), `JavaCoreMigrationStrategyContractTest.testClassInventoryAndDecisionCoverage_TST_ARC_005_2` (`1/1` PASS)
- **Test Description**:
  1. *FIT Epoch Lap Matching & `APP_ID`-Scoped Developer Fields (`TST-MIG-058.1` — `FitWorkoutParserTest.kt`, `FitLosslessRoundTripTest.kt`, `FitFileWriterRadarTest.kt`)*:
     • Verify multi-lap FIT parsing assigns exact `LAP_NR` via numeric `Long` epoch lookup (including before-first-lap, exact-boundary, mid-lap, duplicate equal timestamps rightmost match, `Long.MIN_VALUE` null-lap sentinel, and unsorted-lap fallback) with zero `SimpleDateFormat.parse` calls.
     • Verify foreign Connect-IQ `DeveloperDataIdMesg` + `RecordMesg` fields (`num = 0..5`) and `SessionMesg` fields (`num = 0..7`) are ignored both standalone and in mixed foreign+own FIT files, verify legacy signed-byte `LEGACY_RADAR_DEVELOPER_DATA_APP_ID` backward compatibility, and verify redefined `developerDataIndex` chained FIT files use per-`MESG_DEF`-bound `devField.appId` precedence without retroactive spoofing.
  2. *Allocation-Free `HrvPostWorkoutRecomputer` UTC Timestamps (`TST-MIG-058.2` — `HrvPostWorkoutRecomputerTest.kt`)*:
     • Verify `HrvPostWorkoutRecomputer.parseTimestampMs()` across `"yyyy-MM-dd HH:mm:ss"`, trimmed space-fractional, `"yyyy-MM-dd'T'HH:mm:ss"`, `"yyyy-MM-dd'T'HH:mm:ss'Z'"`, ISO offsets, `"yyyy-MM-dd_HHmmss"`, blank/malformed inputs (`null`), and DST spring-forward (`2026-03-29 02:30:00`) under `Europe/Berlin`, plus full `recomputeWorkout` parity.
  3. *True Peak `maxSpeed` & Sub-Second Precision in `GpxWorkoutParser` (`TST-MIG-058.3` — `GpxWorkoutParserTest.kt`, `WorkoutTimestampParserTest.kt`)*:
     • Verify `ParsedLap.maxSpeed` equals peak explicit `<speed>` (rejecting `< 0` / `> 100 m/s` outliers) when present, equals peak intra-lap GPS segment speed (`segDistM / (dtMs / 1000.0)`, guarding `dt == 0`, `dt < 0`, and `> 100 m/s` spikes) when `<speed>` is absent, preserves exact millisecond `dtMs` on >1 Hz sub-second GPX trackpoints (`.000Z`/`.500Z`/`1.000Z`), and isolates cross-lap pauses.
  4. *XML-Escaped GPX Export & Zero Lap SQL Queries (`TST-MIG-058.4` — `GPXFileWriterTest.kt`, `FileExportersIntegrationTest.kt`)*:
     • Export workout with `&`, `<`, `>`, `"`, `'` in `creator`, `workoutName`, and `description` across multiple laps; verify DOM XML well-formedness and exact unescaped `<name>` / `<desc>` values, blank `workoutName` fallback to `startTime` without `<desc>`, and `verify(exactly = 0) { LapsDatabaseManager.getInstance(any()) }`.
  5. *Locale-Independent Numeric Calories in `HealthConnectRecordMapper` (`TST-MIG-058.5` — `HealthConnectRecordMapperTest.kt`)*:
     • Under `Locale.GERMANY` (`de_DE`), assert `calories = 1250` produces exact `1250.0` kcal even alongside German `"1.250"` extrema rows, and `calories = null` with `"1.250"` / `"1.250 kcal"` extrema rows emits zero `TotalCaloriesBurnedRecord` (never `1.25` kcal).
- **Verification Evidence**: Verified (`ATT-8127` Bounce 1/5 healed, Gate 3 `ATT-9644` PASSED; `106/106` targeted Tier-1 unit & contract tests PASS across 14 suites via `./gradlew :app:testDebugUnitTest --rerun`, `0` fail, `0` err, `0` skip, `0` new compiler warnings; `INSTALL_REQUIRED=true` live `emulator-5554` boot smoke `installDebug` + `MainActivityWithNavigation` `CRASH_LOGCAT_CLEAN` + `Rule 8.5` inspected `docs/engineering/test_evidence/tickets/ATT-8127/screenshots/att8127_emulator_smoke.png`; SHA-256 machine evidence bundle at `docs/engineering/test_evidence/tickets/ATT-8127/manifest.json`).

---

### TST-DAT-044: **SQLite Null-Safety, `LIMIT 1`/Single-PRAGMA Samples, Cursor-Safe/UTC Devices, `paired = 1` Filtering, Routes Hygiene & Locale-Independent Extrema Verification (`ATT-8128`, refined `ATT-10134`)** [Verified]
- **Requirement(s)**: `REQ-DAT-048` (`REQ-DAT-048.1`–`REQ-DAT-048.5`)
- **Component**: `WorkoutSummariesDatabaseManager.java`, `WorkoutSamplesDatabaseManager.java`, `DevicesDatabaseManager.java`, `LastActiveDateFormatter.kt`, `DeviceStatusRow.kt`, `DeviceSortOrder.kt`, `SensorQuotaReconciliationManager.kt`, `DeviceDataRepository.kt`, `RoutesDatabaseManager.kt`, `ExtremaData.kt`, `WorkoutDataMapper.kt`, `LiveWorkoutCardStateStore.kt`, `WorkoutRepository.kt`
- **Jira**: `ATT-8128` | **Priority**: Medium | **Type**: Functional | **Verification Method**: Unit, Integration
- **Implemented Unit Tests**:
  - `WorkoutSummariesDatabaseManagerTest.kt`: `testNullableGetters_returnNullOnSqlNullAndPreserveNonNullValues_TST_DAT_044_1` (`8/8` PASS) + adjacent summaries suites (`14/14`)
  - `WorkoutSamplesDatabaseManagerTest.kt`: `testCalcExtremaValue_startEndUseSingleColumnLimit1AndPaceAvgZeroGuards_TST_DAT_044_2`, `testPruneAndShiftSamples_readsTableSchemaViaSinglePragmaCall_TST_DAT_044_2` (`11/11` PASS) + `WorkoutSamplesDatabaseManagerEscapingTest` (`6/6`)
  - `DevicesDatabaseManagerTest.kt` (`16/16` PASS), `DevicesDatabaseManagerLastActiveTest.kt` (`4/4` PASS), `DeviceSortOrderTest.kt` (`6/6` PASS), `SensorQuotaReconciliationManagerTest.kt`: `testParseLastSeenTimestamp_underNonUtcTimezoneRanksUtcIsoStrictlyAboveOlderLegacyLocal_TST_DAT_044_3` (`13/13` PASS), `DeviceDataRepositoryPairedRemoteTest.kt` (`1/1` PASS) + adjacent device/migration suites (`34/34` PASS)
  - `RoutesDatabaseManagerTTLTest.kt`: single-query `duplicateRouteAsLocal` & `testOnUpgradeFromVersion2_callsOnCreateAndReturnsWithoutRedundantAlterTable_TST_DAT_044_4` (refined from v4 to incompatible v2 under `ATT-10134`; v3/v4 non-destructive path verified in `TST-STB-049.4`) + adjacent route suites (`16/16` PASS)
  - `WorkoutDataMapperExtremaTest.kt` (`2/2` PASS) + adjacent mapper suites (`23/23` PASS); `LiveWorkoutCardStateStoreTest.kt`: `applyLiveSnapshot_matchesExistingRowsBySensorTypeAcrossLocaleSwitchAndSetsSensorTypeOnNewRows_TST_DAT_044_5` (`6/6` PASS); `WorkoutRepositoryExtremaAndClusterTest.kt` (`5/5` PASS, incl. guarded `finally` cleanup & `pendingNotifyInitialLoadedIds` coalescing) + `WorkoutRepositoryConcurrencyTest` (`6/6`), `ExportStatusTest` (`3/3`), `SaveClusteringTest` (`5/5`), `EditWorkoutViewModelTest` (`16/16`), `EditWorkoutClusteringTest` (`6/6`)
  - Contract suites: `ArchitectureConformanceContractTest` (`11/11` PASS), `TryWithResourcesCursorAuditTest` (`5/5` PASS), `DetailedDesignParityContractTest` (`3/3` PASS), `DatabaseSchemaRegistryParityContractTest` (`2/2` PASS)
- **Test Description**:
  1. *Null-Safe Summary Getters (`TST-DAT-044.1`)*: Assert all 5 nullable getters in `WorkoutSummariesDatabaseManager` preserve SQL `NULL` as `null` (never `0`/`0.0`) and handle `baseFileName == null` without NPE.
  2. *`LIMIT 1` Extrema & Single-PRAGMA Crop (`TST-DAT-044.2`)*: Assert `calcExtremaValue(START/END)` passes 1-column projection, `IS NOT NULL` selection, `_id ASC`/`DESC`, and `limit = "1"`, `PACE_spm`/`AVG SPEED_mps` guard division by zero, and `pruneAndShiftSamples` calls `SqliteSchemaUtils.getTableColumnNames` once.
  3. *Devices Cursor Safety, `setInt` Allowlist, UTC `lastActive` & `paired = 1` (`TST-DAT-044.3`)*: Assert both cursors close on `getCalibrationFactor` empty/NULL fallback, `setInt` rejects unknown column with `IllegalArgumentException`, `LastActiveDateFormatter` round-trips UTC ISO-8601 across `de_DE -> en_US` and parses legacy `DateFormat` rows, and `getPairedRemoteDevices` filters `protocol=? AND paired=1` in SQL.
  4. *Routes Upgrade & Duplication Hygiene (`TST-DAT-044.4`, refined `ATT-10134`)*: Assert `onUpgrade(db, 2, 11)` (`oldVersion < 3`) stops immediately after `onCreate(db)` without `ALTER TABLE` statements (while `v3`/`v4` non-destructive upgrades are verified in `TST-STB-049.4`) and `duplicateRouteAsLocal` queries `TABLE_ROUTE_POINTS` and `TABLE_ROUTE_WAYPOINTS` once.
  5. *Numeric `isMinRelevant`, `SensorType` Extrema Matching & Single Cluster Reload (`TST-DAT-044.5`)*: Assert `isMinRelevant` evaluates numeric `rawMinVal`/`speedMax` across `de_DE`/`en_US`, `updateExtremaValueInMemory` & `addOrUpdateWorkout` match by `SensorType` across runtime language change with lazy label fallback when `sensorType == null`, and `assignClusterToWorkout`/`unassignClusterFromWorkout` execute `getWorkoutCursor` once while guaranteeing `_initialWorkoutLoaded` notification even under concurrent reload coalescing.
- **Verification Evidence**: Verified (`ATT-8128` Bounce 1/5 healed, Gate 3 `ATT-9646` PASSED; `215/215` Pass 1 across 41 suites + `163/163` Bounce 1/5 targeted tests PASS across 30 suites incl. `SensorQuotaReconciliationManagerTest` `13/13`, `LiveWorkoutCardStateStoreTest` `6/6`, `WorkoutRepositoryExtremaAndClusterTest` `5/5`, `0` fail, `0` err, `0` skip, `0` new compiler warnings; `INSTALL_REQUIRED=true` live `emulator-5554` boot smoke `CRASH_LOGCAT_CLEAN` + `Rule 8.5` inspected `docs/engineering/test_evidence/tickets/ATT-8128/screenshots/att8128_emulator_smoke.png`; refreshed SHA-256 machine evidence bundle at `docs/engineering/test_evidence/tickets/ATT-8128/manifest.json`).

---

### TST-EXP-047: **Per-Channel GNSS Deduplication, `GNSS` vs `GNSS_FUSED` Provider Tagging & Backwards-Compatible Replay Verification (`ATT-9604`)** [Verified]
- **Requirement(s)**: `REQ-EXP-047` (`REQ-EXP-047.1`–`REQ-EXP-047.3`)
- **Component**: `PhoneRawTelemetryRow.kt`, `SmartphoneRawTelemetryRecorder.kt`, `SpeedAndLocationDevice.java`, `SpeedAndLocationDevice_ATTFused.kt`, `OfflineReplayModels.kt`, `OfflineTelemetryReplayHarness.kt`, `OfflineReplayCli.kt`, `app/build.gradle`
- **Jira**: `ATT-9604` | **Priority**: Medium | **Type**: Functional | **Verification Method**: Unit
- **Implemented Unit Tests**:
  - `PhoneRawTelemetryReaderTest.kt`: `roundTripAllNineChannelsIncludingGnssFusedAndRejectsNonFinite_TST_EXP_047_1` (`3/3` PASS)
  - `PhoneRawSidecarRecoveryTest.kt`: `recoverAbandonedTmpToFinal_salvagesGnssAndGnssFusedRowsAndDropsTruncatedTail_TST_EXP_047_1` (`4/4` PASS)
  - `SmartphoneRawTelemetryRecorderTest.kt`: `recordLocation_deduplicatesPerChannelAcrossInterleavedProvidersAndResetsPerSession_TST_EXP_047_2` (`11/11` PASS)
  - `SpeedAndLocationDevice_ATTFusedTest.kt`: `concurrentGpsAndAttFused_deduplicatesIdenticalGpsFixAcrossInterleavedFusedUpdate_TST_EXP_047_2` (`37/37` PASS)
  - `SpeedAndLocationDeviceGoogleFusedTest.kt`: `testOnLocationChanged_tagsGoogleFusedFixAsGnssFusedEvenWithNullProvider_TST_EXP_047_1` (`7/7` PASS)
  - `OfflineTelemetryReplayHarnessTest.kt`: `replay_mixedGnssAndDivergentGnssFused_autoAndGpsIsolateRawGpsWhileFusedSelectsFused_TST_EXP_047_3`, `replay_gnssFusedOnlySidecar_autoFallsBackToGnssFused_TST_EXP_047_3`, `replay_legacyV1DuplicateGnssRowsWithInterleavedImu_deduplicatesCleanlyAndMatchesCleanReplay_TST_EXP_047_3` (`11/11` PASS)
  - `OfflineReplayCliTest.kt`: `cli_gnssProviderFlag_selectsAutoGpsFusedAndRejectsInvalidValue_TST_EXP_047_3` (`4/4` PASS)
  - `ArchitectureConformanceContractTest.kt` (`11/11` PASS, `SpeedAndLocationDevice_ATTFused.kt` `1,495/1,500` LoC verified)
- **Verification Evidence**: Verified (`ATT-9604`, Gate 3 `ATT-9649` PASSED; `88/88` targeted Tier-1 unit & contract tests PASS across 8 suites via `./gradlew :app:testDebugUnitTest --rerun`, `0` fail, `0` err, `0` skip, `0` new compiler warnings; live `./gradlew :app:replayRawTelemetry -PphoneRaw=... -PgnssProvider=gps` PASS in 4s; SHA-256 machine evidence bundle at `docs/engineering/test_evidence/tickets/ATT-9604/manifest.json`).
- **Test Description**:
  1. *Provider Channel Disambiguation & 9-Channel Round-Trip (`TST-EXP-047.1` — `PhoneRawTelemetryReaderTest.kt`, `PhoneRawSidecarRecoveryTest.kt`, `SmartphoneRawTelemetryRecorderTest.kt`)*:
     • Verify `PhoneRawTelemetryRow` serializes, validates (rejecting non-finite `v0..v5`), and round-trips all 9 channels (`ACC`, `GYRO`, `ROTVEC`, `BARO`, `STEP`, `GNSS`, `GNSS_FUSED`, `WHEEL`, `STATE`) under exact 9-column `CSV_HEADER` and `schemaVersion = 1`, including `.tmp` crash salvage of `GNSS_FUSED` rows.
     • Verify `recordLocation` maps `"fused"`/`"FUSED"` to `GNSS_FUSED` and `"gps"`/`null` to `GNSS`, while `SpeedAndLocationDevice_GoogleFused` always emits `GNSS_FUSED` (even when `location.provider` is `null`/unmocked), and `SpeedAndLocationDevice_GPS` and `SpeedAndLocationDevice_ATTFused` emit `GNSS`.
  2. *Per-Channel Zero-Allocation GNSS Deduplication (`TST-EXP-047.2` — `SmartphoneRawTelemetryRecorderTest.kt`, `SpeedAndLocationDevice_ATTFusedTest.kt`)*:
     • Simulate concurrent `SpeedAndLocationDevice_GPS` + `SpeedAndLocationDevice_ATTFused` delivery of identical 1-Hz GPS fixes (including with interleaved `SpeedAndLocationDevice_GoogleFused` updates sharing the same or different `elapsedRealtimeNanos` and with `location.time == 0L`); verify exactly **1** `GNSS` row and **1** `GNSS_FUSED` row are written per fix, `droppedFrameCount == 0`, distinct timestamps are preserved, fallback `elapsedRealtimeNanos == 0L` deduplicates by `(elapsedNs, epochMs)` without dropping advancing `epochMs`, and new sessions start with clean dedup state.
  3. *Backwards-Compatible v1 Replay, Provider Selection & Contract Checks (`TST-EXP-047.3` — `OfflineTelemetryReplayHarnessTest.kt`, `OfflineReplayCliTest.kt`, `ArchitectureConformanceContractTest.kt`, `DataStoreHotPathContractTest.kt`)*:
     • Replay (a) a mixed `GNSS` + `GNSS_FUSED` sidecar (with intentionally divergent Google Fused WGS84 altitude `+20 m` / speed) under `AUTO`, `GPS`, and `FUSED` verifying `AUTO` and `GPS` match clean raw-GPS replay with zero Google Fused contamination while `FUSED` replays the fused stream; (b) a `GNSS_FUSED`-only sidecar under `AUTO` verifying automatic fallback; (c) a legacy `v1` sidecar with consecutive duplicate `GNSS` rows verifying lossless parsing and exact duplicate suppression; (d) `OfflineReplayCli` `--gnss-provider auto|gps|fused` and invalid-value exit code `2`; and verify `ArchitectureConformanceContractTest` (`SpeedAndLocationDevice_ATTFused.kt <= 1,500`) and `DataStoreHotPathContractTest` pass.

---

### TST-EXP-048: Raw Sensor Sidecar Preservation During `ExportManager.invalidateWorkoutExport` & Post-Invalidation Re-Export Verification (`ATT-9613`) [Verified]
- **Requirement(s)**: `REQ-EXP-048`
- **Component**: `FileFormat.java`, `ExportManager.java`, `RawSensorFileExporter.kt`
- **Jira**: `ATT-9613`
- **Test Code**:
  - `ExportManagerTest.kt`: `testInvalidateWorkoutExport_deletesDerivedCachesOnlyAndPreservesRawSensorSidecars_TST_EXP_048_1` (`4/4` PASS)
  - `RawSensorFileExporterTest.kt`: `testInvalidateWorkoutExport_followedByRawSensorExport_preservesAndExportsBothSidecars_TST_EXP_048_2` (`6/6` PASS)
  - `ExportManagerFitTest.kt` (`8/8` PASS), `ExportManagerGoogleDriveTest.kt` (`2/2` PASS), `ExportManagerDropboxGatingTest.kt` (`3/3` PASS), `BaseExporterDownloadsTest.kt` (`5/5` PASS), `PolarRawTelemetryPrunerTest.kt` (`6/6` PASS), `ArchitectureConformanceContractTest.kt` (`11/11` PASS)
- **Verification Evidence**: Verified (`ATT-9613`, Gate 3 `ATT-9658` PASSED; `45/45` targeted Tier-1 unit & contract tests PASS across 8 suites via `./gradlew :app:testDebugUnitTest --rerun`, `0` fail, `0` err, `0` skip, `0` new compiler warnings; SHA-256 machine evidence bundle at `docs/engineering/test_evidence/tickets/ATT-9613/manifest.json`).
- **Test Description**:
  1. *Format Classification & Selective Derived-Cache Deletion (`TST-EXP-048.1` — `ExportManagerTest.kt`)*:
     • Verify `FileFormat.isDerivedExportFile()` returns `true` for `CSV`, `GC`, `TCX`, `GPX`, `FIT`, `STRAVA` and `false` for `RAW_SENSOR` and `HEALTH_CONNECT`.
     • Populate a real temporary `filesDir` with all 6 derived export cache files (`CSV/.csv`, `GC/.json`, `TCX/.tcx`, `GPX/.gpx`, `FIT/.fit`, `Strava/.tcx`), all raw sensor sidecar variants (`raw_sensor/<base>.polar_raw.csv.gz`, `<base>.phone_raw.csv.gz`, `<base>.polar_raw.csv.gz.tmp`, `<base>.phone_raw.csv.gz.tmp`), and a `HealthConnect/<base>` sentinel; invoke `ExportManager.invalidateWorkoutExport(fileBaseName)` and verify all 6 derived files are deleted, all `raw_sensor/*` files and the `HealthConnect` sentinel survive intact with identical byte contents, and WorkManager cancellation + `ExportStatus.WAITING` DB reset + status broadcast execute cleanly.
  2. *End-to-End Post-Invalidation Raw Sensor Re-Export (`TST-EXP-048.2` — `RawSensorFileExporterTest.kt`)*:
     • Seed both `<fileBaseName>.polar_raw.csv.gz` and `<fileBaseName>.phone_raw.csv.gz` alongside derived `FIT`/`TCX` files in Robolectric `context.filesDir`, invoke `ExportManager(context).invalidateWorkoutExport(fileBaseName)` (reproducing Polar deferred retry sync / crop / swim recalculation), assert derived files are purged while both sidecars remain intact, then invoke `RawSensorFileExporter(context).export(ExportInfo(fileBaseName, FileFormat.RAW_SENSOR, ExportType.FILE))` and assert `result.success() == true` with `"Successfully exported 2 raw sensor sidecars"`.

---

### TST-EXP-049: `CSVFileWriter` Metadata Short-Circuit and Nested-Parentheses `SensorType` Parsing Verification (`ATT-9245`) [Verified]
- **Requirement(s)**: `REQ-EXP-049`
- **Component**: `CSVFileWriter.java`
- **Jira**: `ATT-9245`
- **Test Code**:
  - `CSVFileWriterTest.kt`: `testCSVFileWriter_metadataAndNestedParenthesesDeviceNames_noEnumWarnings_TST_EXP_049`, `testCSVFileWriter_extractSourcedSensorTypeName_handlesNestedParensAndSuffixes` (`6/6` PASS)
  - `TrackerServiceDeviceNameQuotingTest.kt` (`3/3` PASS)
- **Verification Evidence**: Verified (`ATT-9245`, `tier-b`; `9/9` targeted Tier-1 unit tests PASS across 2 suites via `./gradlew :app:testDebugUnitTest --rerun --tests "com.atrainingtracker.trainingtracker.exporter.writer.CSVFileWriterTest" --tests "com.atrainingtracker.trainingtracker.tracker.TrackerServiceDeviceNameQuotingTest"`, `0` fail, `0` err, `0` skip, `0` new compiler warnings).
- **Test Description**:
  1. *Metadata Columns & Nested-Parentheses Resolution (`TST-EXP-049.1` — `CSVFileWriterTest.kt`)*:
     • Supply a mocked `WorkoutSamples.db` cursor containing `_id`, `time`, `TIME_TOTAL`, `ALTITUDE (Topografische Höhe (DEM))`, `HR (Polar H10 (BLE) (Chest))`, `ALTITUDE (Device_gps)`, `LATITUDE_gps`, `LONGITUDE_network`, `BEARING_google_fused`, and `SPEED_mps_att_fused`.
     • Execute `CSVFileWriter.doExport()` and verify: (a) unsourced/metadata columns (`_id`, `time`, `TIME_TOTAL`) appear first in cursor encounter order, (b) sourced columns appear alphabetically afterward, (c) `DOUBLE` (`ALTITUDE (Topografische Höhe (DEM))`, `SPEED_mps_att_fused`, `LATITUDE_gps`) and `INTEGER` (`HR (Polar H10 (BLE) (Chest))`) columns use exact `Double.toString` / `Integer.toString` formatting rather than falling back to `STRING`, and (d) `Log.w(any(), any(), any())` and `Log.w(any(), any())` receive **0** invocations (`verify(exactly = 0)`), confirming zero `IllegalArgumentException` stack traces.
  2. *Existing CSV Export Regression Suite (`TST-EXP-049.2` — `CSVFileWriterTest.kt`, `TrackerServiceDeviceNameQuotingTest.kt`)*:
     • Verify existing header/sorting, null-handling, cancellation, and empty-cursor tests plus `TrackerServiceDeviceNameQuotingTest` pass without regression.

---

### TST-MIG-059: Integrated Export Tab 0, Drawer Consolidation & 9-Locale Parity Verification (`ATT-8103`) [Verified]
- **Requirement(s)**: `REQ-MIG-059`
- **Component**: `ExportTabContent.kt`, `ImportBackupTabsScreen.kt`, `AppNavigationDrawer.kt`, `NavRoutes.kt`, `ATrainingTrackerApp.kt`, `TrainingApplication.java`, `res/values*/strings.xml`
- **Jira**: `ATT-8103`
- **Test Code**:
  - `ExportTabContentTest.kt` (`4/4` PASS): behavioral Robolectric Compose UI tests verifying all 6 export toggles render, persist immediately via `TrainingApplication`, Tab 0 default + `initialTab` routing, and `drawer_export` alias to `NavRoutes.BACKUP_RESTORE` with zero `SettingsBottomSheetType.EXPORT` sheet.
  - `ImportBackupTabsUiContractTest.kt` (`4/4` PASS), `ImportBackupTabsSealedStateComposeTest.kt` (`4/4` PASS), `AutoImportContractTest.kt` (`3/3` PASS), `RestoreCardContractTest.kt` (`5/5` PASS).
  - `NavigationDrawerStateTest.kt` (`5/5` PASS), `NavigationDrawerAndDialogContractTest.kt` (`5/5` PASS), `SingleActivityNavigationTest.kt` (`16/16` PASS), `SecondaryTabbedHeadersContractTest.kt` (`8/8` PASS), `AppNavigationDrawerContractTest.kt` (`6/6` PASS), `ProcessStabilityComposeUiTest.kt` (`10/10` PASS), `ModalBottomSheetDialogsIntegrityTest.kt` (`20/20` PASS), `TranslationParityTest.kt` (`11/11` PASS), `HardcodedStringsAndUnitsContractTest.kt` (`8/8` PASS), `ArchitectureConformanceContractTest.kt` (`11/11` PASS), `UiReflectionOnlyTestAuditContractTest.kt` (`4/4` PASS).
- **Verification Evidence**: Verified (`ATT-8103`, `tier-b`; `124/124` targeted Tier-1 tests PASS across 16 suites + `:app:compileDebugAndroidTestKotlin`, `0` fail/err/skip, `0` new compiler warnings; live `emulator-5554` verification `CRASH_LOGCAT_CLEAN` with `Rule 8.5` inspected screenshots `docs/engineering/walkthroughs/img/ATT-8103_drawer.png` and `docs/engineering/walkthroughs/img/ATT-8103_export_tab.png`; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-8103/`).
- **Test Description**:
  1. *Export Tab 0 Behavioral UI & Immediate Persistence (`TST-MIG-059.1` — `ExportTabContentTest.kt`, `ImportBackupTabsUiContractTest.kt`)*: Render `ImportBackupTabsScreen` and `ExportTabContent` via `createComposeRule()`, verify all 5 tabs appear in exact order (`Export | Import | Auto-Import | Backup | Restore`), verify Tab 0 renders all 6 format toggles (`TCX`, `GPX`, `Golden Cheetah JSON`, `CSV`, `FIT`, `Raw Sensor Data`), toggle formats and assert immediate persistence in `TrainingApplication.exportTo*()`, and verify switching to Import, Auto-Import, Backup, and Restore tabs works cleanly.
  2. *Drawer Consolidation, Deep-Link Alias & Dead Island Removal (`TST-MIG-059.2` — `NavigationDrawerStateTest.kt`, `NavigationDrawerAndDialogContractTest.kt`, `SingleActivityNavigationTest.kt`, `ModalBottomSheetDialogsIntegrityTest.kt`)*: Verify `R.id.drawer_export` is absent from `createDrawerGroups()`, `isDrawerItemSelected(R.id.drawer_backup_restore, R.id.drawer_export) == true`, `NavRoutes.fromDrawerItemId(R.id.drawer_export) == NavRoutes.BACKUP_RESTORE`, `NavRoutes.toBottomSheetType(R.id.drawer_export) == null`, `SettingsBottomSheetType` omits `EXPORT`, and `ExportSettingsDialogKt` is removed from classpath.
  3. *9-Locale Parity & Live Emulator Visual Check (`TST-MIG-059.3` — `TranslationParityTest.kt`, `AutoImportContractTest.kt`, live `emulator-5554`)*: Verify `import_backup`, `import_backup_summary`, and `tab_export` across all 9 locales and visually inspect `ATT-8103_drawer.png` and `ATT-8103_export_tab.png` against the 4-point Visual Self-Inspection Checklist.

---

### TST-MIG-060: Silent Default Route Cluster Creation & Opt-In Import Prompting Verification (`ATT-9013`) [Verified]
- **Requirement(s)**: `REQ-MIG-060`
- **Component**: `TuningPreferencesDataStore.kt`, `TrainingApplication.java`, `ClusterTuningContent.kt`, `ClusterTuningSection.kt`, `AdvancedTuningScreen.kt`, `BackupRestoreViewModel.kt`, `ImportBackupTabsScreen.kt`, `WorkoutClusterEngine.kt`, `LegacyImportEngine.kt`, `AutoImportManager.kt`, `res/values*/strings_auto_import.xml`
- **Jira**: `ATT-9013`
- **Test Code**:
  - `SilentImportClusterCreationTest.kt` (`4/4` PASS): Robolectric SQLite & Compose tests covering silent cluster seeding named after first workout (`#N` stripped), spatial collision naming (`findUniqueClusterName`) without corrupting existing centroids, `KnownLocations`/date fallback for untitled workouts, `ensureStartingLocationAnchor(start)`, title preservation (`forceIdentity = false`) vs untitled auto-naming (`#2`), `BulkImportBatchContext` SQLite visibility without per-workout `refreshClusters()`, and opt-in `askOnNewClusterDuringImport = true` invoking `onNewClusterCandidate` (and non-blocking `listener = null`).
  - `TuningPreferencesDataStoreClusterTest.kt` (`4/4` PASS), `TuningPreferencesDataStoreRoundTripTest.kt` (`3/3` PASS), `ClusterTuningUiBehaviorTest.kt` (`1/1` PASS), `ClusterTuningContractTest.kt` (`10/10` PASS), `ClusterImperialAndLocaleUiTest.kt` (`2/2` PASS), `LegacyImportEngineWorkoutNameTest.kt` (`9/9` PASS), `AutoImportManagerTest.kt` (`4/4` PASS), `TranslationParityTest.kt` (`11/11` PASS).
- **Verification Evidence**: Verified (`ATT-9013`, `tier-b`; `132/132` targeted Tier-1 unit, Compose UI & contract tests PASS across 27 focused suites — `select_dependent_tests` = 332 > 80 classes — `0` fail, `0` err, `0` skip; `3/3` safety linters PASS; live `emulator-5554` verification `CRASH_LOGCAT_CLEAN` with visually inspected PNG screenshots `docs/engineering/walkthroughs/img/ATT-9013_cluster_tuning.png` & `docs/engineering/walkthroughs/img/ATT-9013_cluster_tuning_enabled.png`; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9013/`).
- **Test Description**:
  1. *Preference Default & Round-Trip (`TST-MIG-060.1` — `TuningPreferencesDataStoreClusterTest.kt`)*: Verify `CLUSTER_ASK_ON_NEW_DURING_IMPORT == false`, `KEY_CLUSTER_ASK_ON_NEW_DURING_IMPORT` in `ALL_KEYS`, `TuningConfig` round-trip, and `TrainingApplication.askOnNewClusterDuringImport()` null-safe default.
  2. *Silent Cluster Seeding, Collision Safety & Title Preservation (`TST-MIG-060.2` — `SilentImportClusterCreationTest.kt`, `LegacyImportEngineWorkoutNameTest.kt`, `AutoImportManagerTest.kt`)*: Verify default silent import bypasses `onNewClusterCandidate`, seeds distinct clusters for spatially distant identically named workouts without centroid corruption, falls back to `Lieblingsort`/date only when untitled, triggers `ensureStartingLocationAnchor`, preserves custom workout titles while numbering untitled matches `#2`, and invokes silent creation in `AutoImportManager` (staying non-blocking if opted in).
  3. *Shared Compose UI Toggle, 9-Locale Parity & Emulator Verification (`TST-MIG-060.3` — `ClusterTuningUiBehaviorTest.kt`, `TranslationParityTest.kt`, live `emulator-5554`)*: Render `PreImportTuningBottomSheet` and `ClusterTuningSection` via `createComposeRule()`, toggle `askOnNewClusterDuringImport`, verify 9-locale parity for `strings_auto_import.xml`, and inspect live `emulator-5554` screenshots.

---

### TST-MIG-061: Streaming TCX/GPX/FIT Parser Consolidation, HRV rMSSD Single Source of Truth, Zip-Slip-Hardened Auto-Import & Single-Unzip `.attbackup` Staging Verification (`ATT-8135`) [Verified]
- **Requirement(s)**: `REQ-MIG-061`
- **Component**: `TcxParser.kt`, `GpxTrackpointParser.kt`, `TCXFileWriter.kt`, `WorkoutParser.kt`, `FitWorkoutParser.kt`, `TcxWorkoutParser.kt`, `GpxWorkoutParser.kt`, `TcxCourseParser.kt`, `GpxRouteImporter.kt`, `StravaBulkExportImporter.kt`, `HrvRmssdCalculator.kt`, `HrvRollingEngine.kt`, `HrvPostWorkoutRecomputer.kt`, `MorningHrvCheckViewModel.kt`, `HrvSignalQualityAnalyzer.kt`, `SecureZipExtractor.kt`, `CloudWorkoutSourceScanner.kt`, `AutoImportManager.kt`, `LegacyImportEngine.kt`, `BackupOrchestrator.kt`, `BackupWorker.kt`, `ImportEngine.kt`, `BackupRestoreViewModel.kt`
- **Jira**: `ATT-8135`
- **Test Code**:
  - `TrackpointXmlParserTest.kt`, `TcxLeadingWhitespaceSanitizationTest.kt`, `TcxCourseParserTest.kt`, `TcxWorkoutParserTest.kt`, `GpxWorkoutParserTest.kt`, `FitWorkoutParserTest.kt`, `GpxRouteImporterElevationTest.kt`, `GpxRouteImporterWaypointTest.kt`, `TCXRoundTripTest.kt`, `TcxParserTest.kt`, `TCXFileWriterLapTest.kt`, `TCXFileWriterSchemaComplianceTest.kt`, `TCXFileWriterWorkoutNameTest.kt` (streaming TCX/GPX fidelity, `WorkoutParser.forFormat`, classpath absence of `TcxTrackpointParser` and `TCXFileWriter.buildLap`)
  - `HrvRmssdCalculatorTest.kt` (`10`/`3`/`1` thresholds, `minValidPairs <= 0` NaN guard, raw rMSSD) + `HrvRollingEngineTest.kt`, `HrvPostWorkoutRecomputerTest.kt`, `HrvSignalQualityAnalyzerTest.kt`, `MorningHrvCheckViewModelTest.kt`
  - `AutoImportManagerTest.kt`, `AutoImportContractTest.kt`, `BackupImportSecurityTest.kt`, `LegacyImportEngineCloudRecoveryTest.kt`, `BackupRestoreViewModelGoogleDriveTest.kt`, `DropboxBulkRecoveryFitContractTest.kt`, `GoogleDriveBulkRecoveryContractTest.kt` (Zip-Slip `../` & Windows `\` & root-entry `.` & zip-bomb rejection in `AutoImportManager` & `SecureZipExtractor.extractWorkoutArchive`, `RateLimitException` retry backoff, `executeBulkCloudRecovery` dedupe/skip/fail/cancellation counts, Drive token precheck & `totalScanned == 0` diagnostic)
  - `BackupStagingReuseTest.kt`, `BackupOrchestratorTest.kt`, `BackupWorkerTest.kt`, `BackupWorkerDropboxGatingTest.kt`, `BackupWorkerGoogleDriveTest.kt`, `BackupCloudProviderUnificationTest.kt`, `BackupMigrationCycleTest.kt`, `ArchitectureConformanceContractTest.kt`, `AndroidViewModelReflectionContractTest.kt` (single-unzip `SecureZipExtractor.extractBackupArchive` count == 1 across `analyzeImport` -> `performIncrementalImport`, URI + streaming SHA-256 verification, temp `.attbackup` & staging cleanup on finish/error/`clearState()`/`onCleared()`, mismatch fallback, `BackupOrchestrator` parity)
- **Verification Evidence**: Verified (`ATT-8135`, `tier-a`, Gate 3 `ATT-9660` PASSED; `386/386` focused Tier-1 unit & contract tests PASS across 70 suites — `select_dependent_tests` = 85 > 80 classes — `0` fail, `0` err, `0` skip, `0` new compiler warnings; `3/3` safety linters PASS; live `emulator-5554` atomic install & boot smoke `CRASH_LOGCAT_CLEAN` with `Rule 8.5`-inspected screenshot `docs/engineering/walkthroughs/img/ATT-8135_emulator_smoke.png`; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-8135/`).
- **Test Description**:
  1. *Direct Streaming TCX/GPX Parsing, Dead-Code Excision & `WorkoutParser` (`TST-MIG-061.1`)*: Verify `Class.forName("...TcxTrackpointParser")` throws `ClassNotFoundException` and `TCXFileWriter` declares no `buildLap` method; verify `TcxParser.parseStreaming` and `GpxTrackpointParser.parseStreaming` stream trackpoints/laps/course-points/waypoints/BOM/leading-whitespace with exact telemetry fidelity across `TcxCourseParser`, `GpxRouteImporter`, `TcxWorkoutParser`, `GpxWorkoutParser`, and `TCXRoundTripTest`; verify `WorkoutParser.forFormat` dispatches FIT/TCX/GPX cleanly.
  2. *Canonical `HrvRmssdCalculator` Parity (`TST-MIG-061.2`)*: Verify `HrvRmssdCalculator.computeBiasFreeRmssd` excludes artifact-adjacent pairs and enforces `minValidPairs = 10`, `3`, and `1`, and `computeRawRmssd` matches `HrvSignalQualityAnalyzer` across all 4 HRV suites.
  3. *Zip-Slip & Zip-Bomb Hardening + Backoff in `AutoImportManager` & `CloudWorkoutSourceScanner` (`TST-MIG-061.3`)*: Execute `AutoImportManager.syncIncremental` and `SecureZipExtractor.extractWorkoutArchive` against malicious remote names (`../../evil.fit`, `sub/evil.tcx`, `bad\u0000.gpx`) and crafted `.zip` archives with `../escape.fit` traversal and zip-bomb payloads; assert `SecurityException`/failure counts, zero files outside staging, valid sibling import, and `RateLimitException` backoff retry.
  4. *Consolidated Bulk Cloud Recovery Counts & Cancellation (`TST-MIG-061.4`)*: Verify `LegacyImportEngine.executeBulkCloudRecovery` and `BackupRestoreViewModel` shared cloud recovery helper report exact `importedCount`, `skippedCount`, `failedCount`, `totalScanned`, propagate `CancellationException` with zero leftover temp dirs, and preserve Google Drive token refresh precheck + `totalScanned == 0` diagnostic.
  5. *Single-Unzip `.attbackup` Staging Reuse & `BackupOrchestrator` Parity (`TST-MIG-061.5`)*: Spy on `SecureZipExtractor.extractBackupArchive` across `BackupRestoreViewModel.analyzeImport` -> `performIncrementalImport` and assert exactly **1** extraction, immediate deletion of temp `.attbackup`, guaranteed staging deletion after import/error/`clearState()`/`onCleared()`, safe fallback on URI mismatch, and full `BackupOrchestrator` lock/upload/prefs parity across `BackupWorker` and `BackupRestoreViewModel.uploadToCloud`.

---

### TST-DAT-045: Authoritative Workout Deletion Cascade, Post-Commit `WorkoutMutationEvent` & Reactive ViewModel Cache Verification (`ATT-9607`) [Verified]
- **Requirement(s)**: `REQ-DAT-049`
- **Component**: `WorkoutMutationEvent.kt`, `WorkoutDeletionCoordinator.kt`, `WorkoutRepository.kt`, `WorkoutSummariesDatabaseManager.java`, `ActiveDevicesDbHelper.java`, `RawSensorSidecarFiles.kt`, `WorkoutClusterRepository.kt`, `AthleteProfileViewModel.kt`, `TrackingViewModel.kt`, `EquipmentViewModel.kt`, `SportTypeViewModel.kt`, `SportingJourneyViewModel.kt`
- **Jira**: `ATT-9607`
- **Test Code**:
  - `WorkoutDeletionCascadeIntegrationTest.kt`, `WorkoutDeletionHelperTest.kt`, `PolarRawTelemetryPrunerTest.kt`, `ExportManagerTest.kt`, `RawSensorFileExporterTest.kt`, `WorkoutRepositoryDeleteTest.kt`, `WorkoutRepositoryConcurrencyTest.kt`, `WorkoutRepositoryHrvConsensusTest.kt`, `WorkoutClusterRepositoryTest.kt`
  - `AthleteProfileViewModelPmcDeletionTest.kt`, `AthleteProfileViewModelCardioPowerTest.kt`, `AthleteProfileTabFlowIsolationTest.kt`, `AthleteProfileViewModelHrvTest.kt`, `TrackingViewModelMmpTest.kt`, `EquipmentViewModelLifecycleTest.kt`, `EquipmentViewModelMatrixTest.kt`, `EquipmentViewModelRetiredTest.kt`, `EquipmentViewModelSyncTest.kt`, `SportTypeViewModelRetiredTest.kt`, `SportingJourneyViewModelTest.kt`, `LiveWorkoutCardStateStoreTest.kt`
  - `ArchitectureConformanceContractTest.kt`, `DetailedDesignParityContractTest.kt`, `AndroidViewModelReflectionContractTest.kt`, `RepositoryUiCleanlinessContractTest.kt`, `RepositoryEngineCleanlinessContractTest.kt`, `SourceTextReadingAuditContractTest.kt`
- **Verification Evidence**: Verified (`ATT-9607`, `tier-a`, Gate 3 `ATT-9666` PASSED; `250/250` targeted Tier-1 unit, Robolectric SQLite integration & contract tests PASS across 54 suites — `0` fail, `0` err, `0` skip, `0` new compiler warnings; `3/3` safety linters PASS; live `emulator-5554` install & boot smoke `CRASH_LOGCAT_CLEAN` with `Rule 8.5`-inspected `docs/engineering/walkthroughs/img/ATT-9607_emulator_smoke.png`; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9607/`).
- **Test Description**:
  1. *End-to-End 7-DB + Sidecar Single Delete & Cold-Start Snapshot (`TST-DAT-045.1`)*: In Robolectric SQLite, seed a finished clustered workout across `WorkoutSummaries.db` (all 5 tables), `Laps.db`, `WorkoutRR.db`, `ActiveDevices.db`, `WorkoutSamples.db`, `ExportStatus.db`, `StravaUpload.db`, `WorkoutClusters.db`, `workout_photos/<id>/`, and `.polar_raw`/`.phone_raw` `.gz`/`.tmp`/`.tmp.salvage` files; invoke `deleteWorkoutCascade` / `deleteWorkout` with empty/unhydrated `_allWorkouts`; assert 0 remaining rows/tables/files across all 7 stores, transactional summary purge, pre-delete DB snapshot cluster decrement, `_allWorkouts` removal, and `PeriodsRepository` reactive update (while verifying `ExportManager.invalidateWorkoutExport` still preserves all raw sidecar files per `ATT-9613`).
  2. *Synchronous Awaited Bulk Deletion & Rule 74 Ordering (`TST-DAT-045.2`)*: Seed 3 old workouts and 1 recent workout; invoke `deleteOldWorkoutsCascade(daysToKeep, progressCallback)`; assert all 3 old workouts are completely removed from SQLite and sidecars *immediately upon return* (zero async race), progress reports `(1,3)`..`(3,3)`, recent workout survives, exactly 1 `WorkoutMutationEvent.BulkDeleted(3 ids)` is emitted, and `WorkoutRepositoryConcurrencyTest` confirms `DeletionProgress.Idle` precedes `deleteFinishedEvent` (`REQ-STB-018.4`).
  3. *Cluster In-Memory Sync on Delete (`TST-DAT-045.3`)*: Verify single deletion of a clustered workout updates `WorkoutClusterRepository._allClusters` (`hitCount` decremented) and `_clusterStats` in-place via `syncClusterAfterWorkoutDeletion(clusterId)` and emits exactly 1 `WorkoutMutationEvent.Deleted`.
  4. *Reactive Downstream ViewModel Refresh & 1-Hz Isolation (`TST-DAT-045.4`)*: Verify `AthleteProfileViewModel` with empty `_allWorkouts` recalculates `pmcUiState` (`CTL`/`ATL`/`TSB`), `cardioUiState`, and `hrvUiState` (daily loads) upon `WorkoutMutationEvent.Deleted` / `BulkDeleted`; verify `TrackingViewModel` refreshes `cachedPowerBenchmarks`; verify `EquipmentViewModel`, `SportTypeViewModel`, and `SportingJourneyViewModel` reload derived stats; verify 1-Hz unfinished live workout updates emit `0` mutation events and `0` historical SQLite re-queries (`REQ-STB-020.4`).
  5. *Architecture, Reflection & Detailed-Design Contracts (`TST-DAT-045.5`)*: Verify `ArchitectureConformanceContractTest` (LoC ceilings & layering), `DetailedDesignParityContractTest`, `AndroidViewModelReflectionContractTest`, and `Repository*CleanlinessContractTest` pass 100%.

### TST-DAT-050: Epic Workout Flag SQLite v32 Migration, Symmetric Mapping & FIT 2.0 Round-Trip Verification (`ATT-9021`) [Verified]
- **Requirement(s)**: `REQ-DAT-050`
- **Component**: `WorkoutSummariesDatabaseManager.java`, `WorkoutData.kt`, `WorkoutExportHeader.kt`, `WorkoutDataMapper.kt`, `WorkoutRepository.kt`, `EditWorkoutViewModel.kt`, `FitFileWriter.kt`, `ParsedWorkoutData.kt`, `FitWorkoutParser.kt`, `LegacyImportEngine.kt`
- **Jira**: `ATT-9021`
- **Test Code**:
  - `WorkoutSummariesEpicMigrationTest.kt`, `WorkoutSummariesRealSqliteMigrationTest.kt`, `SqliteSchemaParityContractTest.kt`, `DatabaseMigrationIndexTest.kt`, `WorkoutSummariesDatabaseManagerMigrationV31Test.kt`, `DatabaseSchemaRegistryParityContractTest.kt`, `WorkoutRpeFeelTest.kt`
  - `WorkoutDataMappingSymmetryTest.kt`, `EditWorkoutViewModelTest.kt`, `FitLosslessRoundTripTest.kt`, `TcxImportPeriodAndClusterIntegrationTest.kt`, `FitFileWriterTest.kt`, `ArchitectureConformanceContractTest.kt`
- **Verification Evidence**: Verified (`ATT-9021`, `tier-a`, Gate 3 `ATT-9672` PASSED; `120/120` targeted Tier-1 unit, Robolectric SQLite integration & contract tests PASS across 14 suites — `0` fail, `0` err, `0` skip, `0` new compiler warnings; `3/3` safety linters PASS; live `emulator-5554` installDebug & cold boot smoke `CRASH_LOGCAT_CLEAN` confirming live `WorkoutSummaries.db` `user_version = 32` & `epic` column with `Rule 8.5`-inspected `docs/engineering/walkthroughs/img/ATT-9021_emulator_smoke.png`; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9021/`).
- **Test Description**:
  1. *SQLite v31->v32 Real Migration, `onCreate`/`onUpgrade` Parity & Persistence (`TST-DAT-050.1`)*: Verify `WorkoutSummaries.EPIC == "epic"`, `DB_VERSION == 32`, and `DatabaseSchemaRegistry.getMaxSupportedVersion("WorkoutSummaries.db") == 32`; seed a real Robolectric SQLite v31 `WorkoutSummaries` table lacking `epic`, execute `onUpgrade(db, 31, 32)`, assert `epic` column exists with `DEFAULT 0`, pre-existing rows read `0`, writing `1` persists, re-running `onUpgrade` is idempotent, `onCreate` vs. upgraded schema parity passes 100%, and `updateWorkoutData` writes `1`/`0`.
  2. *Domain Model, Cursor Symmetry & `EditWorkoutViewModel.updateIsEpic` (`TST-DAT-050.2`)*: Verify single-item `WorkoutDataMapper.fromCursor` and batch `fromSnapshot`/`fromCursor(cursor, batch)` symmetrically map `epic = true`/`false` (defaulting to `false` when column absent or NULL); verify `WorkoutRepository.getWorkoutExportHeader` and `saveWorkout` preserve `epic`; verify `EditWorkoutViewModel.updateIsEpic(true/false)` combines freely with `race`, `commute`, and `trainer` (preserving `commute`/`trainer` mutual exclusion) and `mergeTelemetryPreservingUserEdits` retains `epic`.
  3. *Garmin FIT 2.0 `is_epic` (Field 8) Export/Import Round-Trip & Third-Party Compatibility (`TST-DAT-050.3`)*: Export FIT via `FitFileWriter` with `epic = true` (combined with `race = true`) and `epic = false`; parse via `FitWorkoutParser` verifying `ParsedWorkoutData.isEpic` matches (`true`/`false`) while fields `0..7` remain intact; verify third-party/foreign-`APP_ID` FIT files yield `isEpic == false`; verify `LegacyImportEngine.persistParsedWorkout` passes `isEpic` to `WorkoutRepository.insertImportedWorkout` and persists `EPIC = 1` in SQLite.
  4. *Architecture & Registry Contract Verification (`TST-DAT-050.4`)*: Verify `ArchitectureConformanceContractTest` (LoC ceilings & layering) and `DatabaseSchemaRegistryParityContractTest` pass 100%.

---

### TST-MIG-062: `ClusterNamingDialog` `PathPreviewMap` Migration, Marker Cache Reuse & `WorkoutClusterEngine` Hoisted/Memoized Station Sampling Verification (`ATT-9019`) [Verified]
- **Requirement(s)**: `REQ-MIG-062`
- **Component**: `ImportBackupTabsScreen.kt`, `MapUtils.kt`, `PathPreviewMap.kt`, `WorkoutClusterCorridorDetector.kt`, `WorkoutClusterEngine.kt`, `WorkoutClusterRepository.kt`
- **Jira**: `ATT-9019`
- **Test Code**:
  - `ClusterNamingDialogPathPreviewTest.kt` (`4/4` PASS: Robolectric Compose UI `PathPreviewMap` rendering across consecutive queue items, bounded `createSensorMarker` reuse = `3` allocations across 5 presentations, null non-caching, `tryApplyPreviewBounds` resilience)
  - `WorkoutClusterCorridorScoringTest.kt` (`7/7` PASS: single-pass `samplePolylineStations(workoutPolyline)` count == `1` across 25 clusters & `0` when previews empty, `10` total `PolyUtil.decode` calls across 3 workouts, explicit & in-memory mutation invalidation, unsaved cluster caching, bit-identical similarity scores, 6-thread concurrent scoring + invalidation)
  - `ClusterNamingDialogEscapeContractTest.kt` (`4/4`), `ClusterNamingDialogLabelsVisualContractTest.kt` (`5/5`), `ImportBackupMapResilienceTest.kt` (`6/6`), `ImportBackupTabsUiContractTest.kt` (`6/6`), `ImportBackupTabsSealedStateComposeTest.kt` (`4/4`), `PathPreviewMapBoundsTest.kt` (`8/8`), `UnifiedSpatialMarkersTest.kt` (`1/1`), `DarkMapStyleResolutionTest.kt` (`8/8`), `WorkoutLapsIconContractTest.kt` (`5/5`), `WorkoutClusterSplitMapPreviewTest.kt` (`4/4`), `WorkoutClusterCorridorDetectorTest.kt` (`4/4`), `WorkoutClusterEngineOptimizationTest.kt` (`4/4`), `WorkoutClusterRepositoryTest.kt` (`14/14`), `ArchitectureConformanceContractTest.kt` (`11/11`)
- **Verification Evidence**: Verified (`ATT-9019`, `tier-b`; `95/95` targeted Tier-1 unit, Compose UI & contract tests PASS across 16 suites — `0` fail, `0` err, `0` skip, `0` new compiler warnings; live `emulator-5554` verification `CRASH_LOGCAT_CLEAN` with `Rule 8.5`-inspected screenshot `docs/engineering/test_evidence/tickets/ATT-9019/screenshots/ATT-9019_import_backup_screen.png`; SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-9019/`).
- **Test Description**:
  1. *`ClusterNamingDialog` `PathPreviewMap` & Marker Cache Verification (`TST-MIG-062.1` — `ClusterNamingDialogPathPreviewTest.kt`)*: Render `ClusterNamingDialog` via `createComposeRule()` across consecutive unmatched workout queue items (`state1` -> `state2`), verifying `PathPreviewMap` (`CLUSTER_NAMING_PREVIEW_MAP_TAG`) is displayed with start/end/apex markers and updated bounds; verify `createSensorMarker` invokes `BitmapDescriptorFactory.fromBitmap` once per distinct `(iconResId, pinColor, iconColor, density)` key across repeated calls/remounts and never caches `null`.
  2. *Single-Pass Sampling, Cache Reuse/Invalidation, Score Parity & Concurrency (`TST-MIG-062.2` — `WorkoutClusterCorridorScoringTest.kt`)*: Spy on `WorkoutClusterCorridorDetector.samplePolylineStations` and `PolyUtil.decode` across `K = 25` clusters and repeated `scoreClusters`/`suggestCluster` calls; assert `workoutPolyline` is sampled at most once per call (`0×` when previews empty), cluster previews are decoded once and reused across workouts, cluster mutation/invalidation recomputes updated scores without staleness, scores are 100% identical to uncached evaluation, and multi-threaded scoring + invalidation completes with zero exceptions.
  3. *Regression, Architecture & Live Emulator Smoke (`TST-MIG-062.3`)*: Verify existing `ClusterNamingDialog*`, `PathPreviewMapBoundsTest`, `UnifiedSpatialMarkersTest`, `WorkoutCluster*`, and `ArchitectureConformanceContractTest` suites pass 100% with zero compiler warnings, plus live `emulator-5554` verification of Import & Backup screen with `0` crash logcat and `Rule 8.5`-inspected screenshot.

---

### TST-EXP-050: Strava API v3 Activity Photo Download, Settings Toggle & Local Deduplication Verification (`ATT-8100`) [Verified]
- **Requirement(s)**: `REQ-EXP-050`
- **Component**: `StravaPhotoPreferences.kt`, `StravaSettingsDialog.kt`, `prefs_strava.xml`, `StravaActivityData.kt`, `WorkoutPhotoManager.kt`, `StravaUploader.kt`, `WorkoutDetailTabbedContent.kt`, `WorkoutSummary.kt`, `strings_export.xml`
- **Jira**: `ATT-8100`
- **Test Code**:
  - `StravaPhotoDownloadTest.kt` (`8/8` PASS: preference default/null-safety, `/photos` + `photos_summary` parsing, Null-Island rejection, disabled privacy guard, API download + EXIF + track interpolation + repeat-sync pre-download dedup, bulk-import/camera-timestamp/SHA-256 dedup, multi-photo preservation, `/photos` 500 -> `photos_summary` non-fatal fallback)
  - `StravaSettingsDialogComposeTest.kt` (`2/2` PASS: Robolectric Compose UI toggle displayed, persisted on Save, discarded on Cancel)
  - `StravaSettingsDialogContractTest.kt` (`3/3` PASS)
  - `WorkoutPhotoManagerTest.kt` (`11/11` PASS)
  - `StravaUploaderTest.kt` (`8/8`), `StravaUploaderNamingTest.kt` (`32/32`), `StravaUploaderRaceWorkoutTypeTest.kt` (`3/3`), `StravaUploaderRadarSummaryTest.kt` (`5/5`), `StravaActivitySectionTest.kt` (`25/25`)
  - `TranslationParityTest.kt` (`11/11` PASS across all 9 locales)
- **Verification Evidence**: Verified (`ATT-8100`, `tier-b`; `108/108` targeted Tier-1 unit, Compose UI & localization tests PASS across 10 suites — `0` fail, `0` err, `0` skip; live `emulator-5554` verification `CRASH_LOGCAT_CLEAN` with `Rule 8.5`-inspected screenshot `docs/engineering/test_evidence/tickets/ATT-8100/screenshots/att8100_strava_settings.png`; SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-8100/`).
- **Test Description**:
  1. *Settings Preference & Compose UI Toggle (`TST-EXP-050.1` — `StravaSettingsDialogContractTest.kt`, `StravaPhotoDownloadTest.kt`)*: Verify `StravaPhotoPreferences.isDownloadEnabled(context)` defaults to `false` (including null-safe `context == null` check), persists via `setDownloadEnabled`, and `StravaSettingsDialog` renders the localized photo download toggle in connected state and persists changes on Save without saving on Cancel.
  2. *API Fetch, Metadata Parsing, Security Guards, Storage & Fallback Coordinates (`TST-EXP-050.2` — `StravaPhotoDownloadTest.kt`, `WorkoutPhotoManagerTest.kt`)*: Mock Strava API v3 `/activities/{id}/photos` (and `photos_summary` fallback) + CDN image bytes via `OkHttpClient` interceptor; verify highest-resolution `https://` URL selection, cleartext `http://`/non-HTTPS scheme rejection, unsafe `uniqueId`/path-traversal rejection, non-image `Content-Type` rejection with temp-file cleanup, zero `Authorization` header leaked to CDN requests, storage inside `WorkoutPhotoManager.getWorkoutPhotosDir(context, workoutId)`, `workout_photos` DB registration, EXIF/timestamp/coordinate fallback & trackpoint interpolation, and `(0.0, 0.0)` Null-Island rejection.
  3. *Deduplication & Disabled Privacy Guard (`TST-EXP-050.3` — `StravaPhotoDownloadTest.kt`, `WorkoutPhotoManagerTest.kt`)*: Verify duplicate skipping for (a) previously downloaded `strava_<uniqueId>.*` photos (zero CDN download), (b) bulk-imported `<uniqueId>.*` photos, (c) local camera/gallery photos matching `takenAtMs` within `2,000 ms` or matching SHA-256 content digest, and (d) distinct multi-photo activities without EXIF are all preserved. Verify when `downloadStravaPhotos() == false`, zero `/photos` or CDN requests are issued and `StravaActivityParser.minimize()` continues stripping all photo fields.
  4. *9-Language Localization Parity & Live Emulator UI Check (`TST-EXP-050.4` — `TranslationParityTest.kt`)*: Verify `TranslationParityTest` passes 100% for new `strings_export.xml` keys and verify `StravaSettingsDialog` visually on `emulator-5554`.

---

### TST-EXP-051: Native Binary FIT Strava Upload Pipeline, Creator Metadata & Legacy TCX Fallback Verification (`ATT-8082`) [Verified]
- **Requirement(s)**: `REQ-EXP-051`
- **Component**: `FileFormat.java`, `ExportManager.java`, `FitFileWriter.kt`, `StravaUploader.kt`
- **Jira**: `ATT-8082`
- **Test Code**:
  - `BaseExporterDownloadsTest.kt` (`5/5` PASS: `FileFormat.STRAVA.mimeType == "application/vnd.ant.fit"`, public `Downloads/` exclusion)
  - `ExportManagerFitTest.kt` (`9/9` PASS: `FileFormat.STRAVA` `.fit`/MIME, `ExportManager.getExporter(FILE, STRAVA) is FitFileWriter`, `FileFormat.TCX` unchanged)
  - `ExportManagerTest.kt` (`4/4` PASS: `invalidateWorkoutExport` deletes both `Strava/<base>.fit` and residual `Strava/<base>.tcx` while preserving `files/raw_sensor/*`)
  - `FitFileWriterTest.kt` (`19/19` PASS: Garmin FIT SDK `Decode` verification of `FileIdMesg.productName`, creator `DeviceInfoMesg` & `parseSoftwareVersion` bounds, `RecordMesg.altitude`, and Strava selective-upload opt-out omission for `HrvMesg`, pedal dynamics, and `SessionMesg` summaries)
  - `StravaUploaderTest.kt` (`11/11` PASS: OkHttp `MultipartBody` `data_type="fit"` vs `"tcx"`, `resolveUploadFile` primary `.fit` preference, pre-upgrade `.tcx` queue fallback, and 0-byte file guards)
  - `CloudHealthConnectIntegrationTest.kt` (`3/3` PASS: end-to-end Robolectric `StravaUploader` multipart `.fit` upload + polling + `PUT` + SQLite ID persistence), `FitLosslessRoundTripTest.kt` (`7/7`), `FitSportMappingTest.kt` (`6/6`), `StravaPhotoDownloadTest.kt` (`12/12`), `StravaUploaderNamingTest.kt` (`32/32`)
- **Verification Evidence**: Verified (`ATT-8082`, `tier-a`; `251/251` targeted Tier-1 unit, integration & contract tests PASS across `39` suites — `0` fail, `0` err, `0` skip, `0` new compiler warnings; SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-8082/`; Human PO live Strava barometric altitude check under `Manufacturer.DEVELOPMENT (255)` documented as on-device field verification focus per `Rule 7.6`).
- **Test Description**:
  1. *`FileFormat`, `ExportManager` Routing & Derived Invalidation (`TST-EXP-051.1` — `BaseExporterDownloadsTest.kt`, `ExportManagerFitTest.kt`, `ExportManagerTest.kt`)*: Verify `FileFormat.STRAVA.fileEnding == ".fit"`, `FileFormat.STRAVA.mimeType == "application/vnd.ant.fit"`, `FileFormat.TCX` unchanged, `ExportManager.getExporter(FILE, STRAVA) is FitFileWriter`, `BaseFileWriter.onFinished()` skips public `Downloads/` for `STRAVA`, and `ExportManager.invalidateWorkoutExport()` deletes both `Strava/<base>.fit` and residual legacy `Strava/<base>.tcx` while preserving `files/raw_sensor/*`.
  2. *Garmin FIT SDK Creator Decode & Selective-Upload Privacy (`TST-EXP-051.2` — `FitFileWriterTest.kt`)*: Decode generated `.fit` via Garmin FIT SDK `Decode` + `MesgBroadcaster`; verify `FileIdMesg.productName == "aTrainingTracker"`, creator `DeviceInfoMesg` (`DeviceIndex.CREATOR`, `Manufacturer.DEVELOPMENT`, `product = 1`, `serialNumber = 1L`, `productName == "aTrainingTracker"`, bounded `softwareVersion` via `parseSoftwareVersion` across `"5.0.0-dev"`, `"5.12.3"`, `"999.99"` clamp, malformed fallback), `RecordMesg.altitude` preservation, and `FileFormat.STRAVA` selective-upload opt-out omission for HR/HRV, Power/pedal dynamics, Cadence, and Altitude.
  3. *Strava Multipart `data_type` & Legacy `.tcx` Fallback (`TST-EXP-051.3` — `StravaUploaderTest.kt`)*: Capture OkHttp `MultipartBody` on `POST /api/v3/uploads`; verify `data_type = "fit"` for `.fit` upload, `data_type = "tcx"` for `.tcx` upload, primary `.fit` precedence over stale `.tcx` in `doExport()`, and seamless fallback to existing non-empty `Strava/<base>.tcx` when `.fit` is absent.
  4. *End-to-End Integration & FIT Round-Trip (`TST-EXP-051.4` — `CloudHealthConnectIntegrationTest.kt`, `FitLosslessRoundTripTest.kt`, `FitWorkoutParserTest.kt`)*: Verify Robolectric `StravaUploader` multipart `.fit` upload + polling + `PUT /api/v3/activities/{id}` + SQLite persistence, and lossless FIT export-to-import round-trip compatibility with `DeviceInfoMesg` present.
  5. *Tier-1 Targeted Regression & Human PO Live Strava Barometric Elevation Check (`TST-EXP-051.5`, `TST-EXP-051.6`)*: Execute targeted Tier-1 Gradle suites across `exporter.*`, `migration.Fit*`, `CloudHealthConnectIntegrationTest`, and build contracts; Human PO verifies live Strava upload attribution and barometric altitude handling under `Manufacturer.DEVELOPMENT (255)`.

---

### TST-DAT-051: Official Race Results SQLite v33 Migration, Cascade Delete, CRUD & Backup/FIT 2.0 Persistence Verification (`ATT-9025`) [Verified]
- **Requirement(s)**: `REQ-DAT-051`
- **Component**: `RaceResultsSchema.kt`, `WorkoutSummariesDatabaseManager.java`, `RaceResult.kt`, `RaceResultsStore.kt`, `WorkoutRepository.kt`, `ImportEngine.kt`, `FitRaceResultCodec.kt`, `FitFileWriter.kt`, `ParsedWorkoutData.kt`, `FitWorkoutParser.kt`, `LegacyImportEngine.kt`
- **Jira**: `ATT-9025`
- **Test Code**:
  - `WorkoutSummariesRaceResultsMigrationTest.kt` (`4/4` PASS), `SqliteSchemaParityContractTest.kt` (`6/6` PASS), `DatabaseMigrationIndexTest.kt` (`7/7` PASS), `WorkoutSummariesEpicMigrationTest.kt` (`4/4` PASS), `WorkoutSummariesRealSqliteMigrationTest.kt` (`12/12` PASS), `DatabaseSchemaRegistryParityContractTest.kt` (`2/2` PASS), `WorkoutDeletionCascadeIntegrationTest.kt` (`6/6` PASS)
  - `BackupMigrationCycleTest.kt` (`4/4` PASS), `FitLosslessRoundTripTest.kt` (`8/8` PASS), `FitFileWriterTest.kt` (`19/19` PASS), `FitFileWriterRadarTest.kt` (`2/2` PASS), `FitFileWriterHrvTest.kt` (`2/2` PASS), `FitWorkoutParserTest.kt` (`7/7` PASS), `RepositoryEngineCleanlinessContractTest.kt` (`9/9` PASS), `ArchitectureConformanceContractTest.kt` (`11/11` PASS), `DetailedDesignParityContractTest.kt` (`3/3` PASS)
- **Verification Evidence**: Verified (`ATT-9025`, `tier-a`, Gate 3 `ATT-9709` PASSED; `106/106` targeted Tier-1 unit, Robolectric SQLite integration & contract tests PASS across `16` suites — `0` fail, `0` err, `0` skip, `0` new compiler warnings; SHA-256 machine evidence bundle `docs/engineering/test_evidence/tickets/ATT-9025/`).
- **Test Description**:
  1. *SQLite v32->v33 Real Migration, `onCreate`/`onUpgrade` Parity & Cascade Delete (`TST-DAT-051.1`)*: Seed a genuine Robolectric SQLite v32 DB without `RaceResults`, execute `onUpgrade(db, 32, 33)`, assert `RaceResults` table (18 columns + `workout_id UNIQUE`) and `idx_race_results_date` match fresh `onCreate(v33)` 100%, verify idempotency and zero impact on existing `WorkoutSummaries` rows, verify `DatabaseSchemaRegistry` returns `33`, and verify `WorkoutDeletionCoordinator.deleteWorkoutCascade` & `deleteOldWorkoutsCascade` delete linked `RaceResults` rows while leaving standalone `workout_id IS NULL` rows intact.
  2. *`WorkoutRepository` CRUD & Nullability (`TST-DAT-051.2`)*: Verify `upsertRaceResult`, `getRaceResultForWorkout`, `deleteRaceResultForWorkout`, and `getAllRaceResults` round-trip all 18 fields accurately, preserve SQL `NULL` for unset optionals, update in-place preserving `_id` on linked upserts, allow multiple standalone `workoutId == null` rows, and return results ordered `race_date DESC, _id DESC`.
  3. *`.attbackup` Full/Incremental Restore & Garmin FIT 2.0 Fields `9..19` Round-Trip (`TST-DAT-051.3`)*: Verify full `.attbackup` backup/restore and incremental `ImportEngine` merge preserve `RaceResults` (and pre-v33 backup merges skip cleanly); export FIT via `FitFileWriter` with full and partial `RaceResult`, decode via `FitWorkoutParser` asserting populated fields `9..19` round-trip accurately with unset optionals `null` and fields `0..8` intact; verify non-race FIT emits zero `9..19` fields and foreign-`APP_ID` FIT yields `raceResult == null`; verify `LegacyImportEngine` persists imported `RaceResult`.
  4. *Architecture, Cleanliness & Detailed-Design Contracts (`TST-DAT-051.4`)*: Verify `ArchitectureConformanceContractTest` (LoC ceilings & zero upward `.ui.*` imports in `database/`), `RepositoryEngineCleanlinessContractTest`, and `DetailedDesignParityContractTest` pass 100%.

---

### TST-EXP-052: `:app:replayRawTelemetry` Runtime Jar Dependency & Live-EKF Barometer Bucketing / Ascent Hysteresis Parity Verification (`ATT-9711`) [Verified]
- **Requirement(s)**: `REQ-EXP-052`
- **Component**: `app/build.gradle`, `OfflineReplayModels.kt`, `OfflineTelemetryReplayHarness.kt`
- **Jira**: `ATT-9711`
- **Test Code**:
  - `OfflineReplayCliTest.kt` (`5/5` PASS: `TST-EXP-052.1` Gradle `replayRawTelemetry` `bundleDebugClassesToRuntimeJar` task dependency contract + exclusion of `testDebugUnitTest`)
  - `OfflineTelemetryReplayHarnessTest.kt` (`17/17` PASS: `TST-EXP-052.2` 13-Hz pocket-jitter bucketing, slew limiting, adaptive `rBaroM2`, discriminative `ReplayConfig.altitudeRBaro` `0.05` vs `25.0` sweep, standstill pinning, `>3 s` gap reset, climb BARO-dropout monotonic `lastAltStepMs` regression, coarse `>20 m` GNSS altitude spike rejection across EKF & ERTS; `TST-EXP-052.3` `2.0 m` anchor hysteresis, `reanchored` reset, `5 s` startup grace, and all 4 archived Pixel 10 sessions verified against `.truth.json`)
  - `AltitudeAndSlopeDevice_ATTFusedTest.kt` (`26/26` PASS), `KinematicAltitudeSlopeEkfTest.kt` (`19/19` PASS), `ExtendedRtsAltitudeSlopeSmootherTest.kt` (`14/14` PASS), `BarometricAltitudeFilterTest.kt` (`7/7` PASS), `BarometricBucketDispersionTest.kt` (`4/4` PASS)
- **Verification Evidence**: Verified (`ATT-9711`, `tier-a`, Gate 3 `ATT-9732` PASSED + Stage 6 Bounce 1/5 healed; `92/92` targeted Tier-1 pure-JVM & Robolectric tests PASS across `7` suites — `0` fail, `0` err, `0` skip, `0` new compiler warnings; live `:app:replayRawTelemetry` verified across all 4 archived Pixel 10 sessions with `:app:bundleDebugClassesToRuntimeJar` in task graph and exit `0`: `2026-11-22_081402` EKF `31.0 m` / ERTS `21.4 m`, `2026-11-23_093732` EKF `4.0 m` / ERTS `2.0 m`, `2026-11-23_171814` EKF `12.0 m` / ERTS `4.2 m`, `2026-11-23_182416` EKF `14.2 m` / ERTS `4.3 m`; SHA-256 machine evidence bundle `docs/engineering/test_evidence/tickets/ATT-9711/`).
- **Test Description**:
  1. *Gradle Runtime Jar Task Dependency & Live CLI Smoke (`TST-EXP-052.1` — `OfflineReplayCliTest.kt`)*: Verify `app/build.gradle` `replayRawTelemetry` `dependsOn` includes `bundleDebugClassesToRuntimeJar` and never depends on `testDebugUnitTest`; execute live `./gradlew :app:replayRawTelemetry` against all 4 archived Pixel 10 sidecars confirming `:app:bundleDebugClassesToRuntimeJar` executes and CLI exits `0`.
  2. *13-Hz Barometric Bucketing, Slew Clamping, Standstill Pinning & Coarse-GNSS Gate (`TST-EXP-052.2` — `OfflineTelemetryReplayHarnessTest.kt`)*: Replay synthetic 13-Hz pocket-compression flat walk (±1.2 m jitter), stationary indoor stop, `>3 s` baro gap, custom `ReplayConfig.altitudeRBaro`, and coarse `acc > 20 m` GNSS altitude spikes on pure JVM; assert `0.0 m` phantom EKF/ERTS ascent, slew clamping, zero coarse-altitude leak into ERTS, and bit-exact determinism.
  3. *2.0 m Hysteresis, Startup Re-Anchor Reset & Archived Pixel 10 Ground-Truth Bounds (`TST-EXP-052.3` — `OfflineTelemetryReplayHarnessTest.kt`, `OfflineTelemetryCorpusSlowReplayTest.kt`)*: Replay synthetic startup `+25 m` QNH offset + `t = 3 s` GNSS re-anchor + ±0.8 m ripples + `+12 m` climb asserting `0.0 m` startup/ripple ascent and accurate climb accumulation; conditionally replay all 4 archived Pixel 10 sessions (`2026-11-22_081402`, `2026-11-23_093732`, `2026-11-23_171814`, `2026-11-23_182416`) verifying `ertsAscentM` within `.truth.json` bounds and causal `ekfAscentM` free of micro-delta inflation.

---

### TST-DAT-052: Historical MMP PR Benchmarks Extraction, Live/Import Persistence, Idempotent Backfill & Outlier Query Guard Verification (`ATT-9720`) [Verified]
- **Requirement(s)**: `REQ-DAT-052`
- **Component**: `PowerPhysiologyCalculator.kt`, `WorkoutExportHeader.kt`, `PostWorkoutFinalizer.kt`, `LegacyImportEngine.kt`, `DatabaseBackfillManager.kt`, `SettingsDataStore.kt`, `MigrationEngine.kt`, `ImportEngine.kt`, `WorkoutRepository.kt`, `MainActivityWithNavigation.kt`, `WorkoutSummariesDatabaseManager.java`, `TrackingViewModel.kt`, `WorkoutMmpBenchmarkQueries.kt`, `AthleteMmpBenchmarkQueries.kt`, `WorkoutTimestampParser.kt`, `WorkoutCropExtremaRecomputer.kt`, `WorkoutSensorMergeEngine.kt`, `AthleteProfileViewModel.kt`
- **Jira**: `ATT-9720`, `ATT-9911`
- **Test Code**:
  - `PowerPhysiologyCalculatorTest.kt` (`TST-DAT-052.1`: pure-JVM `computeMmpPeakPowers` full-window completeness, early-sprint isolation, `0 W` coasting, no gap-stitching across `null`/spike dropouts, variable-interval Smart Recording 3–9 s, auto-pause gaps `dt > 15 s`, corrupt non-monotonic/20-yr timestamp jump O(N) safety, `2500.0 W` boundary)
  - `PostWorkoutFinalizerTest.kt` & `TrackerServiceFinalizationTest.kt` (`TST-DAT-052.2`: 25-min, 10-min, and non-power workout finalization persistence + `AccumulatedSensors` + static MockK stub sync)
  - `LegacyImportEnginePowerPeakTest.kt` & `WorkoutCropExtremaRecomputerTest.kt` (`TST-DAT-052.3`: FIT/TCX import with `15000 W` glitch + `300 W` pedaling spike rejection, `POWER_PEAK_*` `MAX` + `AccumulatedSensors` persistence & refresh notification, and ISO `'Z'`/`.SSS`/offset `parseUtcMillis` parity)
  - `DatabaseBackfillManagerTest.kt`, `WorkoutMmpBenchmarkQueriesTest.kt`, `AthleteMmpBenchmarkQueriesTest.kt`, `WorkoutRepositoryTimestampFallbackTest.kt`, `AthleteProfileViewModelPmcDeletionTest.kt`, `BackupMigrationCycleTest.kt`, `WorkoutSensorMergeIntegrationTest.kt` & `TrackingViewModelMmpTest.kt` (`TST-DAT-052.4`: real Robolectric SQLite + DataStore V2 backfill across partial-peak, missing-`POWER`-extremum, `finished = 0`, `> 64`-char `fileBaseName` isolation, case-insensitive sample table lookup, V1->V2 upgrade re-run, read-path self-healing parity, ISO `'Z'`/`.SSS` Smart Recording `parseTimestampOffset`, `CAST(value AS REAL)`/`TRIM(timeStart)` longitudinal parity, and `excludeFromPrs` ViewModel sync)
  - `WorkoutSummariesDatabaseManagerTest.kt`, `ArchitectureConformanceContractTest.kt`, `AndroidViewModelReflectionContractTest.kt`, `TryWithResourcesCursorAuditTest.kt` (`TST-DAT-052.5`: SQL `extremumType = 'MAX' AND value > 0 AND value <= 2500` non-shadowing outlier filter, layering, pure-JVM isolation, cursor `.use {}`, and LoC ceilings incl. `TrackingViewModel.kt <= 1,500`, `SettingsDataStore.kt <= 1,500`, `WorkoutRepository.kt <= 5,117`)
- **Verification Evidence**: `ATT-9720` (`139/139` across 15 suites) + `ATT-9911` (`71/71` targeted tests PASS across 10 suites: `DatabaseBackfillManagerTest` `9/9`, `WorkoutMmpBenchmarkQueriesTest` `8/8`, `AthleteMmpBenchmarkQueriesTest` `7/7`, `WorkoutRepositoryTimestampFallbackTest` `6/6`, `WorkoutCropExtremaRecomputerTest` `5/5`, `AthleteProfileViewModelPmcDeletionTest` `7/7`, `WorkoutSensorMergeIntegrationTest` `7/7`, `BackupMigrationCycleTest` `6/6`, `ArchitectureConformanceContractTest` `14/14`, `AndroidViewModelReflectionContractTest` `2/2`; `0` fail/err/skip); live `emulator-5554` boot smoke `CRASH_LOGCAT_CLEAN` (`docs/engineering/walkthroughs/img/ATT-9911_emulator_verify.png`); SHA-256 evidence bundles (`docs/engineering/test_evidence/tickets/ATT-9720/`, `docs/engineering/test_evidence/tickets/ATT-9911/`).
- **Test Description**:
  1. *Pure-JVM Gap-Safe & Timestamp-Aware Full-Window MMP Peak Extractor (`TST-DAT-052.1` — `PowerPhysiologyCalculatorTest.kt`)*: Verify `computeMmpPeakPowers` omits windows exceeding sample/segment duration (`4s` -> empty, `600s` -> 5s/1m/5m only, `1500s` -> all 4), never inflates 20m peak from a 1s sprint, retains `0 W` coasting, preserves slots across `null`/`-10 W`/`2500.1 W`/`15000 W` dropouts without stitching sprints, accurately integrates variable-interval Garmin Smart Recording (`3–9 s` timestamps), splits on auto-pause gaps (`dt > 15 s`) and corrupt non-monotonic/multi-year timestamps in $O(N)$ memory, accepts `2500.0 W`, and returns empty for all-zero streams.
  2. *Live Finalization Persistence & Static MockK Parity (`TST-DAT-052.2` — `PostWorkoutFinalizerTest.kt`, `TrackerServiceFinalizationTest.kt`)*: Verify 25-min cycling power session persists `POWER_PEAK_5S/1M/5M/20M` (`ExtremaType.MAX`) and registers them in `AccumulatedSensors`; verify 10-min session omits `POWER_PEAK_20M`, non-power session persists zero `POWER_PEAK_*`, and static MockK stubs in both suites stay clean.
  3. *Import Persistence, Spike Rejection & `AccumulatedSensors` Parity (`TST-DAT-052.3` — `LegacyImportEnginePowerPeakTest.kt`)*: Import workout containing a `15000 W` single-sample glitch alongside steady `300 W` pedaling via `LegacyImportEngine`; assert glitch is ignored, plausible `POWER_PEAK_*` (`MAX`) rows and `AccumulatedSensors` are persisted, and `notifyHistoricalPowerBenchmarksUpdated` fires.
  4. *Idempotent Crash-Safe Batched Backfill, Restore Reset & Reactive UI Update (`TST-DAT-052.4` — `DatabaseBackfillManagerTest.kt`, `BackupMigrationCycleTest.kt`, `TrackingViewModelMmpTest.kt`)*: Seed real Robolectric SQLite with `> 25` historical power workouts (including short `< 20 m` rides, non-power rides, and a missing samples table); verify batched persistence + `AccumulatedSensors` parity, crash-resume skipping already-backfilled rows via `NOT EXISTS`, completion flag O(1) bypass on re-run with zero duplicates, `.attbackup` restore flag reset, `CancellationException` propagation, `onBenchmarksUpdated` -> `workoutMutationEvents`, and immediate `TrackingViewModel.uiState.value.mmpReferencePoints` refresh.
  5. *SQL Outlier Filter & Architectural Contracts (`TST-DAT-052.5` — `WorkoutSummariesDatabaseManagerTest.kt`, `ArchitectureConformanceContractTest.kt`, `TryWithResourcesCursorAuditTest.kt`)*: Seed `ExtremumValues` with `15126.0 W` (`MAX`), `1100.0 W` (`MIN`), and `920.0 W` (`MAX`) for `POWER_PEAK_5S` and assert `getHistoricalPowerBenchmarks()[5] == 920.0`; verify layering (`database -> ui` forbidden), pure-JVM `physiology/`, cursor `.use {}`, and LoC ceilings (`TrackingViewModel.kt <= 1,500`).

---

### TST-EXP-053: Multi-Device Polar Raw Telemetry Stream Isolation, Hardware Clock-Jump Re-Anchoring & Metadata Enrichment Verification (`ATT-9752`) [Verified]
- **Requirement(s)**: `REQ-EXP-053`
- **Component**: `PolarRawMetadata.kt`, `RawTelemetryRow.kt`, `PolarRawTelemetryRecorder.kt`, `PolarRawTelemetryReader.kt`, `PolarRawSidecarRecovery.kt`, `PolarOnlineStreamingBridge.kt`, `PolarPmdStreamCoordinator.kt`, `PolarOfflineCapabilityStore.kt`, `BluetoothConstants.java`, `DropboxUploader.java`, `OfflineTelemetryReplayHarness.kt`
- **Jira**: `ATT-9752`
- **Test Code**:
  - `PolarRawTelemetryRecorderTest.kt` (`TST-EXP-053.1`–`.4`: clock-jump re-anchoring across instant/72-step interpolated `setLocalTime` jumps, backward resets, `+1 h` jumps, `> 15 s` stall gaps, normal BLE bursts; concurrent H10 CET + Verity Sense UTC isolation & `ImuFrameListener.onRrSample` attribution; lazy open + live-enriched multi-device `# metadata:` updates; v1/v2 `.tmp` salvage normalization & monotonicity floor)
  - `PolarRawTelemetryReaderTest.kt` (`TST-EXP-053.2`, `TST-EXP-053.3`: pure-JVM v1 11-column & v2 12-column round-trip, `devices[]` JSON escaping/omission parity, latest inline `# metadata:` update precedence)
  - `PolarOnlineStreamingBridgeTest.kt`, `PolarPmdStreamCoordinatorTest.kt` (`TST-EXP-053.2`, `TST-EXP-053.3`: DIS `0x2A26` firmware persistence, `activeGyroSampleRateHz` tracking, `onRrSample(polarId, event)` dispatch, and active-recorder metadata push)
  - `OfflineTelemetryReplayHarnessTest.kt`, `DropboxUploaderRawSensorTest.kt` (`TST-EXP-053.4`: single-file v2 dual-sensor H10 + Verity Sense replay routing; `DropboxUploader` multi-sidecar uploaded-path summary parity)
  - `PolarDualImuBoundedHeapStressTest.kt`, `RawSensorFileExporterTest.kt`, `GoogleDriveUploaderRawSensorTest.kt`, `PolarRawTelemetryPrunerTest.kt`, `ArchitectureConformanceContractTest.kt`, `InterfaceSignatureDriftContractTest.kt`, `DetailedDesignParityContractTest.kt` (`TST-EXP-053.5`: 60-min bounded heap `< 32 MB`, exporter/pruner regression, `PolarOnlineStreamingBridge.kt <= 1,490/1,500` LoC, zero pinned signature drift, and SWE.3 parity)
- **Verification Evidence**: `273/273` targeted Tier-1 unit & contract tests PASS across `24` suites + Bounce 1/5 `146/146` targeted re-run & `auto_gate.py` `487/487` across `45` suites (`0` fail/err/skip; incl. `PolarRawTelemetryRecorderTest` `15/15`, `PolarRawTelemetryReaderTest` `7/7`, `PolarDualImuBoundedHeapStressTest` `1/1`, `PolarOnlineStreamingBridgeTest` `64/64`, `PolarPmdStreamCoordinatorTest` `16/16`, `PolarOfflineCapabilityStoreTest` `9/9`, `PolarRawTelemetryPrunerTest` `6/6`, `OfflineTelemetryReplayHarnessTest` `19/19`, `DropboxUploaderRawSensorTest` `4/4`, `GoogleDriveUploaderRawSensorTest` `4/4`, `RawSensorFileExporterTest` `6/6`, `ArchitectureConformanceContractTest` `11/11`, `InterfaceSignatureDriftContractTest` `3/3`, `DetailedDesignParityContractTest` `3/3`; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9752/`).
- **Test Description**:
  1. *Hardware Clock-Jump & Stall Re-Anchoring (`TST-EXP-053.1` — `PolarRawTelemetryRecorderTest.kt`)*: Drive `PolarRawTelemetryRecorder` with deterministic `wallClockMsProvider` through instant `+7.9 yr` `setLocalTime` jump, 72-sample `+6.56e15 ns` interpolated ramp, backward clock reset, `+1 h` jump, `> 15 s` stalled-clock gap, normal BLE packet jitter, and `highVolumeBurst` fast-forward; assert strictly monotonic `elapsedMs` within session bounds, zero multi-year leaps, and smooth post-sync hardware deltas.
  2. *Multi-Device Isolation, Schema v2 & Pure-JVM v1/v2 Reader (`TST-EXP-053.2` — `PolarRawTelemetryRecorderTest.kt`, `PolarRawTelemetryReaderTest.kt`, `PolarOnlineStreamingBridgeTest.kt`)*: Stream concurrent H10 (CET) + Verity Sense (UTC, `-1 h` offset) `ACC`/`GYRO`/`HR`/`RR` frames; assert 12-column `CSV_HEADER_V2` rows with exact sanitized `deviceId` (including `onRrSample`), zero cross-device backward jumps, 11-column `appendCsvLine` parity when `deviceId == ""`, and lossless pure-JVM v1/v2 parsing.
  3. *DIS `0x2A26` Firmware, Lazy Open & Live-Enriched Multi-Device Metadata (`TST-EXP-053.3` — `PolarRawTelemetryRecorderTest.kt`, `PolarRawTelemetryReaderTest.kt`, `PolarPmdStreamCoordinatorTest.kt`)*: Verify DIS `0x2A26` firmware storage, pre-connected & mid-workout bridge metadata population on line 1 (lazy open), late second-device inline `# metadata:` emission parsed by `PolarRawTelemetryReader`, and pure-JVM `devices[]` JSON round-trip / v1 empty omission.
  4. *Crash-Recovery v1/v2 Salvage, Replay Routing & Dropbox Parity (`TST-EXP-053.4` — `PolarRawTelemetryRecorderTest.kt`, `OfflineTelemetryReplayHarnessTest.kt`, `DropboxUploaderRawSensorTest.kt`)*: Salvage crash-truncated v1 and v2 `.tmp` files asserting uniform 12-column v2 output, preserved mid-stream `# metadata:`, and non-decreasing resumed `elapsedMs`; replay a single v2 H10 + Verity Sense sidecar asserting both estimators receive isolated streams; verify `DropboxUploader` multi-file result message joins all uploaded paths with `", "`.
  5. *Bounded-Heap Stress, Exporter/Pruner & Governance Contracts (`TST-EXP-053.5`)*: Verify `PolarDualImuBoundedHeapStressTest` (`< 32 MB` growth), `RawSensorFileExporterTest`, `GoogleDriveUploaderRawSensorTest`, `PolarRawTelemetryPrunerTest`, `PolarOnlineStreamingBridge.kt <= 1,490/1,500` LoC, `InterfaceSignatureDriftContractTest`, and `DetailedDesignParityContractTest`.

### TST-MIG-063: **Duplicate Workout Missing Sensor Stream & RR Interval Merge Verification** [Verified]
- **Requirement(s)**: `REQ-MIG-063`
- **Component**: `FitWorkoutParser`, `WorkoutSensorMergeEngine`, `WorkoutSensorMergeRepository`, `ExistingWorkoutsSnapshot`, `LegacyImportEngine`, `BackupRestoreViewModel`, `StravaBulkExportImporter`, `AutoImportManager`
- **Jira**: `ATT-9778`
- **Test Description**:
  1. *UTC FIT Parity, Format-Aware Fast-Skip & Finished-Workout Resolution (`TST-MIG-063.1` — `ExistingWorkoutsSnapshotTest.kt`, `LegacyImportEngineFitTest.kt`, `StravaBulkExportImporterTest.kt`, `AutoImportManagerTest.kt`, `LegacyImportEngineCloudRecoveryTest.kt`)*: Verify `FitWorkoutParser` UTC formatting & `Europe/Berlin` cross-format merge; verify `canFastSkip` (cross-DB Strava join, pre-stream `forFormat`, `< 50 ms` same-format fast-skip, cross-format `.fit` over `TCX`/`GPX`/`TRACKED` pass-through, legacy constructor parity); verify `findMatchingWorkout` filters `FINISHED = 1` (`REQ-STB-020.4`) and resolves `fileBaseName`, exact `timeStart`, and `±180 s` same-sport matches.
  2. *Pure-JVM `±2 s` UTC Alignment & Stream Eligibility (`TST-MIG-063.2` — `WorkoutSensorMergeEngineTest.kt`)*: Verify `±2,000 ms` nearest-row UTC binary-search alignment (`2,000 ms` match vs `2,001 ms` reject), equidistant tie-breaking, Null-Island `(0.0, 0.0)` rejection, atomic `LATITUDE`+`LONGITUDE` pair gating, structural/timeline column exclusion, partial-stream protection, and zero-overlap no-op detection.
  3. *Real SQLite Atomic Merge, HRV Column Provisioning, RR/HRV Merge & Rollback (`TST-MIG-063.3` — `WorkoutSensorMergeIntegrationTest.kt`)*: Execute end-to-end Robolectric SQLite tests verifying `ALTER TABLE ADD COLUMN` (without double-quoting `getTableName`) for missing `POWER`/`CADENCE`/`PEDAL_*`/`TORQUE*`/`RADAR_*`, `±2 s` row updates preserving `HR` and row count, `HRV_DFA_A1`/`HRV_RMSSD`/`HRV_ARTIFACT_RATE` auto-provisioning + `WorkoutRr.db` RR insertion + `HrvPostWorkoutRecomputer`, compensatory `NULL` rollback on RR failure, and zero-write no-op returning `ImportStatus.DUPLICATE_SKIPPED`.
  4. *Metadata, Export Status & Partial-Stream Immutability + Persisted-Row Resync (`TST-MIG-063.4` — `WorkoutSensorMergeIntegrationTest.kt`)*: Verify all user metadata (`workoutName`, `description`, `equipmentId`, `sportId`, `bSport`, `goal`, `commute`, `rpe`, `feel`, `method`, `trainer`, `race`, `epic`, `source`, `StravaUploadDb`), `STRAVA`/`UNWANTED`/`RAW_SENSOR` export statuses, and partial-HR `NULL` gaps remain strictly unchanged while derived local `ExportType.FILE` caches invalidate; verify cycling-dynamics + core/power/HR extrema/`GC_DATA`/`AccumulatedSensors`; verify persisted-row GPS rebuild (`MAP_POLYLINE`/bounds/`KnownLocationsRepository.recordWorkoutStart`+`reconcileHitCounts`/metadata-preserving cluster); verify `WorkoutMutationEvent.Finalized` & batch reconciliation.
  5. *`ImportStatus.MERGED` & 9-Language Reporting (`TST-MIG-063.5` — `BackupRestoreViewModelMergeTest.kt`, `AutoImportManagerTest.kt`, `AutoImportLocalizationTest.kt`, `TranslationParityTest.kt`)*: Verify single-file (`totalFiles == 1 && mergedCount == 1`) FIT/TCX/GPX merge emits `import_single_merged_success` + `lastMergedWorkoutId`, multi-file/Strava/cloud/localized `AutoImportManager` report distinct merged counts (no Health Connect re-enqueue on `MERGED`), all 8 new keys pass 9-locale parity, and `mergedCount == 0` preserves existing strings.
  6. *Architecture, Cleanliness & Cursor Hygiene Contracts (`TST-MIG-063.6` — `ArchitectureConformanceContractTest.kt`, `RepositoryEngineCleanlinessContractTest.kt`, `TryWithResourcesCursorAuditTest.kt`)*: Verify LoC ceilings (`<= 1,500` new files, `+0` on all 4 monoliths incl. `WorkoutClusterEngine.kt`), zero public DB/Cursor getters on repositories, zero `*DatabaseManager`/`*DbHelper` imports in `LegacyImportEngine`/`WorkoutSensorMergeEngine`, cursor try-with-resources hygiene, and `docs/architecture.md` sync.

---

### TST-MIG-064: **GPX / Workout Import Cold-Start Timestamp Outlier Sanitization & Gap-Bounded `timeActive_s` Verification** [Verified]
- **Requirement(s)**: `REQ-MIG-064`
- **Component**: `WorkoutTimestampSanitizer`, `ParsedWorkoutData`, `GpxWorkoutParser`, `TcxWorkoutParser`, `FitWorkoutParser`, `LegacyImportEngine`
- **Jira**: `ATT-9820`
- **Test Code**:
  - `WorkoutTimestampSanitizerTest.kt` (`6/6` PASS): pure-JVM tests verifying 760-day (`2011-02-04 -> 2013-03-05`) cold-start stripping, multi-point (`1970 -> 2011 -> 2013`) & backward opening cold-start stripping, overnight/multi-hour break exclusion while preserving real Day-1 segments, continuous 14-hour ultra ride (`50,400 s`), mid-ride & trailing backward timestamp jitter immunity, and single-point/empty/malformed inputs.
  - `GpxWorkoutParserTest.kt` (`8/8` PASS): `testParseGpx_strips760DayColdStartTimestampAndPreservesSportInference_TST_MIG_064_2` (`2011-02-04 -> 2013-03-05` + `BSportType.BIKE` inference), `testParseGpx_excludesLargeMidRideGapAndFoldsAllOutlierOpeningSegment_TST_MIG_064_2`, plus all 6 existing `TST-MIG-035`/`TST-MIG-055`/`TST-MIG-058.3` tests.
  - `TcxWorkoutParserTest.kt` (`5/5` PASS): `testParseTcx_withoutExplicitLapTime_stripsColdStartAndExcludesLargeGap_TST_MIG_064_3` + all 4 existing TCX tests.
  - `FitWorkoutParserTest.kt` (`8/8` PASS): `testParseFit_withoutLapMetadata_stripsColdStartAndExcludesLargeGap_TST_MIG_064_3` + all 7 existing FIT tests.
  - `LegacyImportEngineGpxTest.kt` (`6/6` PASS): `importFromGpx_760DayColdStartTimestamp_producesAuthenticStartActiveTotalAndSpeed_TST_MIG_064_4` (`TIME_START = 2013-03-05 09:00:00`, `TIME_ACTIVE_s = 14400`, `TIME_TOTAL_s = 14400`, `SPEED_AVERAGE_mps ~= 6.47`, `0` `2011-02-04` samples), `importFromGpx_midRideMultiHourPauseAndContinuousUltraRide_distinguishActiveVsTotalTime_TST_MIG_064_4` (`7200/14400` pause ride & `43200/43200` 12h ultra ride).
  - Regression & cleanliness suites (`55/55` PASS): `WorkoutTimestampParserTest` (`4/4`), `LegacyImportEngineResultTest` (`4/4`), `LegacyImportEngineSparseDataTest` (`1/1`), `LegacyImportEngineFitTest` (`4/4`), `LegacyImportEngineLapTest` (`7/7`), `LegacyImportEnginePowerPeakTest` (`1/1`), `WorkoutImportAtomicityTest` (`10/10`), `FitLosslessRoundTripTest` (`9/9`), `StravaBulkExportImporterTest` (`6/6`), `RepositoryEngineCleanlinessContractTest` (`9/9`).
- **Verification Evidence**: Verified (`ATT-9820`, `tier-b`; `88/88` targeted unit, integration & contract tests PASS across `15` suites via incremental `./gradlew :app:testDebugUnitTest --rerun`, `0` fail, `0` err, `0` skip, `0` new compiler warnings; SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-9820/`).
- **Test Description**:
  1. *Pure-JVM Cold-Start & Gap-Bounded Timeline Sanitization (`TST-MIG-064.1` — `WorkoutTimestampSanitizerTest.kt`)*: Verify 760-day (`2011-02-04 -> 2013-03-05`), multi-point, and backward opening outlier prefixes are stripped; verify multi-hour/overnight breaks are excluded from `activeTimeSeconds` without dropping legitimate Day-1 tracks; verify continuous 14-hour ultra rides and `<= 300 s` pauses are preserved; verify mid-ride/trailing backward jitter, single-point, empty, and malformed inputs.
  2. *`GpxWorkoutParser` Cold-Start, Mid-Ride Gap, Multi-Segment Fold & Sport Inference (`TST-MIG-064.2` — `GpxWorkoutParserTest.kt`)*: Verify opening `2011-02-04` sample removal, authentic `firstTime`/`lastTime`/`activeTimeSeconds`/`parsedLaps`, `BSportType.BIKE` speed inference, mid-ride 3h gap exclusion, all-outlier opening `<trkseg>` folding, and preservation of all `TST-MIG-055.2`/`TST-MIG-058.3` contracts.
  3. *Timer-Less TCX & FIT Parity (`TST-MIG-064.3` — `TcxWorkoutParserTest.kt`, `FitWorkoutParserTest.kt`)*: Verify TCX lacking `<TotalTimeSeconds>` and FIT lacking `LapMesg` strip cold-start outliers and exclude multi-hour gaps from `activeTimeSeconds` while explicit TCX/FIT lap timer metadata remains unchanged.
  4. *End-to-End `LegacyImportEngine` GPX Import & Regression (`TST-MIG-064.4` — `LegacyImportEngineGpxTest.kt`, sibling `migration.*` & `RepositoryEngineCleanlinessContractTest`)*: Verify exact Pixel 10 `43265684` (`93,174 m`) reproduction yields authentic `TIME_START`, `TIME_ACTIVE_s`, `TIME_TOTAL_s`, `SPEED_AVERAGE_mps`, `Laps`, and zero `2011-02-04` sample rows; verify mid-ride pause (`7200/14400`) vs continuous 12h ultra (`43200/43200`); verify zero regressions across all `migration.*` and cleanliness contract suites.

---

### TST-DAT-053: MMP PR Benchmark Protection — Duration Ceilings, Workout-Level Outlier Detection, SQLite v39 Override Persistence, Backfill & 9-Locale Compose UI Verification (`ATT-9817`, `ATT-10641`) [Verified]
- **Requirement(s)**: `REQ-DAT-053`
- **Component**: `PowerPhysiologyCalculator`, `PowerOutlierClassifier`, `WorkoutSummariesDatabaseManager`, `WorkoutSummariesSchemaAndAltitudeHelper`, `WorkoutMmpBenchmarkQueries`, `WorkoutPowerOutlierQueries`, `PowerOutlierBackfillHelper`, `DatabaseBackfillManager`, `AthleteMmpBenchmarkQueries`, `PostWorkoutFinalizer`, `LegacyImportEngine`, `WorkoutSensorMergeEngine`, `WorkoutCropExtremaRecomputer`, `MigrationEngine`, `ImportEngine`, `WorkoutData`, `WorkoutDataMapper`, `WorkoutMmpRepositoryHelper`, `WorkoutRepository`, `SettingsDataStore`, `TrackingViewModel`, `LiveMmpCurveChart`, `SensorGridScreen`, `TrackingTabGridContent`, `WorkoutMmpCurveModels`, `WorkoutMmpCurveCard`, `PowerOutlierBanner`, `TrackOnMapAftermathViewModel`, `TrackOnMapScreen`, `WorkoutDetailTabbedContent`, `EditWorkoutViewModel`, `EditWorkoutScreen`
- **Jira**: `ATT-9817`, `ATT-10641`
- **Test Code**: `PowerPhysiologyCalculatorTest.kt`, `PowerOutlierClassifierTest.kt`, `WorkoutSummariesPowerOutlierMigrationTest.kt`, `PowerOutlierBackfillTest.kt`, `PowerOutlierBannerUiTest.kt`, `WorkoutSummariesExcludePrMigrationTest.kt`, `WorkoutSummariesRaceResultsMigrationTest.kt`, `WorkoutSummariesEpicMigrationTest.kt`, `WorkoutSummariesRealSqliteMigrationTest.kt`, `SqliteSchemaParityContractTest.kt`, `DatabaseMigrationIndexTest.kt`, `DatabaseSchemaRegistryParityContractTest.kt`, `WorkoutSummariesDatabaseManagerTest.kt`, `WorkoutMmpBenchmarkQueriesTest.kt`, `AthleteMmpBenchmarkQueriesTest.kt`, `WorkoutDataMappingSymmetryTest.kt`, `SettingsDataStoreMmpWindowTest.kt`, `EditWorkoutViewModelTest.kt`, `TrackOnMapAftermathViewModelTest.kt`, `TrackingViewModelMmpTest.kt`, `LiveMmpCurveChartTest.kt`, `WorkoutMmpCurveModelsTest.kt`, `WorkoutMmpCurveCardUiTest.kt`, `AthleteMmpCurveCardTest.kt`, `TranslationParityTest.kt`, `ArchitectureConformanceContractTest.kt`, `DetailedDesignParityContractTest.kt`, `TryWithResourcesCursorAuditTest.kt`
- **Verification Evidence**: `136/136` Tier-1 targeted unit/migration/Compose/stress-locale/contract tests PASS (`44/44` Bounce 1/5 touched suites incl. auto-pause `timestampsSec` & all-null fallback regression tests, `0` fail/err/skip, `0` Kotlin compiler warnings), `auto_gate.py --tier tier-a` dependent fan-out (`463/463` Android + `15/15` Python) + diff-scoped `:app:detekt` (`0` findings) + static baselines PASS, live `emulator-5554` v38->v39 migration + `power_outlier_backfill_v1.done` (`CRASH_LOGCAT_CLEAN`), Light/Dark EN & DE `1.3x` banner screenshots visually verified via `read_file` (`Rule 8.5`), SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10641/`.
- **Test Description**:
  1. *Duration-Dependent Physiological PR Ceilings & Live-Spike Guard (`TST-DAT-053.1` — `PowerPhysiologyCalculatorTest`, `WorkoutMmpBenchmarkQueriesTest`, `AthleteMmpBenchmarkQueriesTest`, `WorkoutSummariesDatabaseManagerTest`, `LiveMmpCurveChartTest`)*: Verify exact boundary acceptance/rejection (`5s: 2500.0` vs `2500.1`, `1m: 1200.0` vs `1200.1`, `5m: 700.0` vs `700.1`, `20m: 600.0` vs `600.1`) in pure-JVM math, SQLite PR + longitudinal peak-distribution queries, and `LiveMmpCurveData.getBreakthroughs()`.
  2. *SQLite v34 Migration, Genuine Pre-v34 Parity & Mapping Symmetry (`TST-DAT-053.2` — `WorkoutSummariesExcludePrMigrationTest`, `SqliteSchemaParityContractTest`, `DatabaseMigrationIndexTest`, `WorkoutSummariesRaceResultsMigrationTest`, `WorkoutSummariesEpicMigrationTest`, `WorkoutSummariesRealSqliteMigrationTest`, `DatabaseSchemaRegistryParityContractTest`, `WorkoutDataMappingSymmetryTest`)*: Verify real Robolectric genuine pre-v34 (lacking `excludeFromPrs`) -> v34 upgrade idempotency (`DEFAULT 0`), exact `onCreate`/`onUpgrade` DDL parity (`Rule 64`), `DatabaseSchemaRegistry` parity (`Rule 62`), `updateWorkoutData` & `setWorkoutExcludedFromPrs` persistence, `COALESCE(w.excludeFromPrs, 0) = 0` filtering, and single/batch `WorkoutDataMapper` symmetry (`Rule 20`).
  3. *Exclude-from-PRs UI, Badge Suppression & Reactive Refresh (`TST-DAT-053.3` — `WorkoutMmpCurveModelsTest`, `WorkoutMmpCurveCardUiTest`, `EditWorkoutViewModelTest`, `AthleteMmpCurveCardTest`)*: Verify toggling `excludeFromPrs` via `TrackOnMapAftermathViewModel` (`WorkoutMmpCurveCard`) and `EditWorkoutScreen` persists non-destructively, displays the excluded indicator, suppresses Gold PR badges for excluded/implausible peaks, preserves `excludeFromPrs` in `mergeTelemetryPreservingUserEdits`, and triggers reactive `TrackingViewModel`/`AthleteProfileViewModel` refresh via `WorkoutMutationEvent`.
  4. *Rolling PR Reference Windows & `Rule 82` Hydration (`TST-DAT-053.4` — `SettingsDataStoreMmpWindowTest`, `WorkoutMmpBenchmarkQueriesTest`, `TrackingViewModelMmpTest`, `LiveMmpCurveChartTest`, `WorkoutMmpCurveCardUiTest`)*: Verify `MmpPrReferenceWindow` (`42d`/`90d`/`12m`/`All-Time`, default `ALL_TIME` & defensive unknown-string fallback) round-trip in `SettingsDataStore`, window-filtered SQLite PR queries, mock-safe `TrackingViewModel` reactive reload + 0-arg overload parity (`Rule 75`), `LiveMmpCurveChart` window badge, `Rule 82` nullable override hydration, and 4-option segmented switching on `WorkoutMmpCurveCard` (`28.dp`) & `SensorGridScreen` Tab Config (`36.dp`) via `TrackingTabGridContent`.
  5. *9-Locale Parity, Compact-Width Overflow, Governance & Live Emulator Verification (`TST-DAT-053.5` — `TranslationParityTest`, `StressLocaleComposeTestHelper`, `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`, `TryWithResourcesCursorAuditTest`)*: Verify `9/9` locale parity (`0` emojis, indexed specifiers), `de`/`pl` (`Całość`) `360.dp`/`1.3x` zero-overflow rendering, all monolith LoC ceilings, zero `database -> ui` imports, SWE.3 detailed-design parity, cursor `.use {}` hygiene, and live `emulator-5554` Light/Dark/`de` screenshots inspected via `read_file` (`Rule 8.5`).
  6. *Pure-JVM Tier 1 Hard Outlier & Tier 2 Soft Personal-Baseline Classifier (`TST-DAT-053.6` — `PowerOutlierClassifierTest`)*: Verify all Tier 1 thresholds (`1m > 1200 W`, `5m > 700 W`, `20m > 600 W`, `avgPower > 600 W` at `duration >= 600 s`, raw contamination `>= 5` AND `> 0.5%` of non-zero samples `> 2500 W`, `EF > 5.0 W/bpm` at `duration >= 600 s` & `avgHr >= 100 bpm`), 10x corrupted TCX fixture (`#bike2home #38` with `5s = 2480 W` tainted across all durations), elite track sprinter (`2350/950/480/360 W`, `EF 2.6`) and World-Tour climber (`1200/780/580/490 W`, `EF 3.1`) non-false-positive safety, isolated spike immunity (`1` sample `3000 W` or `65535 W` out of `3600` normal `200 W` samples; `4` samples `> 2500 W`; exact `5/1000 = 0.5%` boundary vs `5/999 > 0.5%`), low-HR `< 100 bpm` & short `< 600 s` EF guards, and Tier 2 median-EF baseline (`< 5` baseline rides -> not flagged; `>= 5` rides median `1.5`, ride `3.6 = 2.4x` -> `SOFT_ANOMALY` without auto-exclusion; `3.3 = 2.2x` boundary -> not flagged).
  7. *SQLite v38->v39 Migration, Override Persistence & Ingestion Parity (`TST-DAT-053.7` — `WorkoutSummariesPowerOutlierMigrationTest`, `SqliteSchemaParityContractTest`, `DatabaseMigrationIndexTest`, `DatabaseSchemaRegistryParityContractTest`, `WorkoutDataMappingSymmetryTest`, `EditWorkoutViewModelTest`)*: Verify genuine pre-v39 -> v39 upgrade idempotency (`powerOutlierState int DEFAULT 0`), `onCreate == onUpgrade` parity (`Rule 64`), `DatabaseSchemaRegistry == 39` (`Rule 62`), single/batch `WorkoutDataMapper` symmetry (`Rule 20`), `PostWorkoutFinalizer`/`LegacyImportEngine`/`WorkoutSensorMergeEngine`/`WorkoutCropExtremaRecomputer` Tier 1 auto-exclusion (`excludeFromPrs = 1`, `AUTO_EXCLUDED_HARD`) with zero raw sample mutation and zero `5s` PR leakage, `"Include anyway"` (`USER_INCLUDED`) & `"Dismiss"` (`USER_DISMISSED_SOFT`) persistence, and preservation of `AUTO_EXCLUDED_HARD` on unrelated `EditWorkoutScreen` metadata saves.
  8. *Idempotent `Dispatchers.IO` Historical Outlier Backfill & MMP Cache Refresh (`TST-DAT-053.8` — `PowerOutlierBackfillTest`, `WorkoutMmpBenchmarkQueriesTest`)*: Verify real Robolectric SQLite historical backfill scans existing imported workouts off the Main Thread (even when `KEY_HISTORICAL_POWER_PEAK_BACKFILL_V2 == true`), auto-excludes Tier 1 hard outliers (`excludeFromPrs = 1`, `AUTO_EXCLUDED_HARD`) removing their `5s..20m` peaks from All-Time & rolling MMP PR queries, strictly preserves `USER_INCLUDED` workouts across forced & post-restore backfill reruns, leaves raw `WorkoutSamples` untouched, writes durable completion marker strictly on clean completion, honors post-restore re-trigger markers, and notifies MMP benchmark refresh callbacks only when `>= 1` workout changed.
  9. *Workout Detail Tier 1 & Tier 2 Compose Banners, 9-Locale Parity & Stress-Locale Verification (`TST-DAT-053.9` — `PowerOutlierBannerUiTest`, `TrackOnMapAftermathViewModelTest`, `TranslationParityTest`, `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`)*: Verify `createComposeRule()` rendering of Tier 1 banner (`"Include anyway"` -> calls override callback & hides banner without pager reset, including on 100%-above-2500W rides with `hasSessionPeaks == false`), Tier 2 soft-anomaly banner (`"Exclude from PRs"` -> excludes & refreshes MMP; `"Dismiss"` -> persists dismissal & hides banner), 9/9 app locale string parity (`en, de, es, fr, it, ja, nl, pl, pt`, `0` inline emojis), `de`/`pl` `360.dp`/`1.3x` zero mid-word wrap checks, LoC ceilings (`PowerPhysiologyCalculator <= 1,500`, `WorkoutDetailTabbedContent <= 1,500`, `TrackOnMapScreen <= 1,500`, `SettingsDataStore <= 1,500`, `WorkoutSummariesDatabaseManager <= 3,148`, `WorkoutRepository <= 5,117`), SWE.2/SWE.3 doc parity, and live `emulator-5554` verification (`Rule 8.5`).

---

### TST-DAT-054: Proactive `WorkoutSamples` In-Memory Column Cache & Pre-Insert DDL Provisioning Verification (`ATT-10720`) [Verified]
- **Requirement(s)**: `REQ-DAT-054`
- **Component**: `WorkoutSamplesDatabaseManager`, `WorkoutSamplesColumnCache`, `WorkoutRepository`, `SqliteSchemaUtils`, `MultisportLapSamplesRepositoryHelper`
- **Jira**: `ATT-10720`
- **Test Code**: `WorkoutSamplesColumnCacheTest.kt`, `WorkoutSamplesDatabaseManagerTest.kt`, `WorkoutSamplesDatabaseManagerEscapingTest.kt`, `TrackerServiceDeviceNameQuotingTest.kt`, `TrackerServiceResumeTest.kt`, `TrackerServiceDecoupledSummaryTest.kt`, `TrackerServicePragmaSchemaTest.kt`, `MeasuredNfrBenchmarkTest.kt`, `ArchitectureConformanceContractTest.kt`, `DetailedDesignParityContractTest.kt`
- **Verification Evidence**: `99/99` Tier-1 targeted unit, real-SQLite Robolectric, NFR, and contract tests PASS across `15` suites (`WorkoutSamplesColumnCacheTest` `6/6`, `WorkoutSamplesDatabaseManagerTest` `12/12`, `WorkoutSamplesDatabaseManagerEscapingTest` `6/6`, `TrackerServiceDeviceNameQuotingTest` `3/3`, `TrackerServiceResumeTest` `21/21`, `TrackerServiceDecoupledSummaryTest` `4/4`, `TrackerServicePragmaSchemaTest` `4/4`, `SqliteSchemaUtilsTest` `6/6`, `PersistenceSqliteIntegrationTest` `6/6`, `WorkoutRepositoryStreamTest` `3/3`, `TryWithResourcesCursorAuditTest` `5/5`, `MeasuredNfrBenchmarkTest.testNfr010_databaseSampleWriteLatency_measuredOffMainThreadBelow30Ms` `1/1`, `ArchitectureConformanceContractTest` `16/16`, `DetailedDesignParityContractTest` `3/3`, `InterfaceSignatureDriftContractTest` `3/3`; `0` fail/err/skip, `0` warnings on modified files); SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10720/`.
- **Test Description**:
  1. *Eager Creation Cache & Proactive Pre-Insert Provisioning (`TST-DAT-054.1` — `WorkoutSamplesColumnCacheTest`)*: Create a real SQLite workout sample table via `WorkoutSamplesDatabaseManager.createNewTable(...)`, then persist 1-Hz sample rows via `WorkoutRepository.recordLiveSample(...)` introducing dynamic fused (`ALTITUDE_att_fused`) and device-qualified (`"VERTICAL_SPEED (Vertical speed and slope)"`, `"RADAR_CLOSEST_DISTANCE_m (RearVue8)"`, apostrophe/double-quote device names) columns across consecutive ticks; spy on `SQLiteDatabase.insertOrThrow` and assert zero missing-column `SQLException` throws on `insertOrThrow`, `ALTER TABLE ADD COLUMN` executes strictly once per new column, subsequent steady-state ticks execute zero `PRAGMA table_info` queries and zero `ALTER TABLE` statements, and all inserted values round-trip cleanly. Tag `@Tst("TST-DAT-054.1")`.
  2. *Crash-Recovery `PRAGMA table_info` Hydration & Missing-Table Non-Poisoning (`TST-DAT-054.2` — `WorkoutSamplesColumnCacheTest`, `TrackerServiceResumeTest`)*: Pre-create a workout table directly in real SQLite, reset/clear the in-memory `WorkoutSamplesDatabaseManager` cache (simulating process death + crash-recovery resume), and persist a sample containing both existing and net-new columns via `recordLiveSample(...)`; assert the cache hydrates via `PRAGMA table_info`, adds only truly missing columns without `duplicate column name` errors, skips empty `PRAGMA` results for non-existent tables so `handleMissingColumns()` self-heals via `createNewTable()`, and matches column names case-insensitively. Tag `@Tst("TST-DAT-054.2")`.
  3. *Rollback Invalidation, Defensive Fallback, Concurrent Safety & Lifecycle Eviction (`TST-DAT-054.3` — `WorkoutSamplesColumnCacheTest`, `TrackerServiceDecoupledSummaryTest`, `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`)*: Simulate a failed/rolled-back `samplesDb` transaction after proactive `ALTER TABLE` and assert the table's cache entry is invalidated so the next tick re-hydrates and re-adds the rolled-back column; verify `deleteWorkout()`, `closeDatabase()`, and `setDatabaseForTesting()` clear/evict cached entries cleanly; verify `incrementLapNumbersFromSample()`, `updateLapNumberForSampleRange()`, and `patchSwimKinematics()` keep cached columns synchronized; verify multi-threaded concurrent calls across threads never throw `ConcurrentModificationException` or duplicate DDL; verify `WorkoutSamplesDatabaseManager.java <= 1,500` LoC, `WorkoutRepository.kt <= 5,117` LoC, and SWE.3 parity. Tag `@Tst("TST-DAT-054.3")`.

---

### TST-DAT-055: Database Layer Isolation, Repository Encapsulation, Monolith Decomposition & Persistence DTO Integrity Verification (`ATT-10139`) [Verified]
- **Requirement(s)**: `REQ-DAT-055`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `ArchitectureConformanceContractTest`, `InterfaceSignatureDriftContractTest`, `DetailedDesignParityContractTest`, `RepositoryEngineCleanlinessContractTest`, `WorkoutClusterRepository`, `HrvReadinessRepository`, `WorkoutDeletionHelper`, `KnownLocationsGeometryMath`, `WorkoutSummariesDatabaseManager`, `TrackingViewsDatabaseManager`, `WorkoutClusterEngine`, `ErtsPostWorkoutRecomputer`, `WorkoutSamplesDatabaseManager`, `ExtremaType`, `WorkoutAutoNamingHelper`, `DistanceFormatter`, `WorkoutClusterStats`, `WorkoutClusterRecencyFormatter`, `HrvReadinessCalculator`, `AthleteMetricsDatabaseManager`, `WorkoutRrRepository`, `RrBeatTimestampReconstructor`
- **Jira**: `ATT-10139`
- **Test Code**: `ArchitectureConformanceContractTest.kt`, `InterfaceSignatureDriftContractTest.kt`, `DetailedDesignParityContractTest.kt`, `RepositoryEngineCleanlinessContractTest.kt`, `TryWithResourcesCursorAuditTest.kt`, `DatabaseSchemaRegistryParityContractTest.kt`, `SqliteSchemaParityContractTest.kt`, `TrackingViewsRealSqliteMigrationTest.kt`, `ExtremaTypeAndNamingDecouplingTest.kt`, `WorkoutClusterRecencyFormatterTest.kt`, `HrvReadinessCalculatorTest.kt`, `HrvReadinessRepositoryTest.kt`, `AthleteMetricsDtoAndMathTest.kt`, `WorkoutRrRepositoryTest.kt`, `RrBeatTimestampReconstructorTest.kt`, `WorkoutClusterRepositoryTest.kt`, `WorkoutClusterEngineTest.kt`, `WorkoutAutoNamingHelperTest.kt`, `ErtsPostWorkoutRecomputerTest.kt`
- **Verification Evidence**: `184/184` Tier-1 targeted & contract `:app:testDebugUnitTest --rerun` PASS across `19` suites (`0` fail/err/skip), `:app:detekt` PASS (`0` unbaselined issues; `app/detekt-baseline.xml` burned down `5,746 -> 5,643`, `-103` `database/` entries), `check_static_analysis_baselines.py --require-pmd` PASS (`app/pmd-baseline.xml` `58 -> 50`, all `8` `database/` entries removed; `app/lint-baseline.xml` `0` `database/` entries), and SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10139/`.
- **Test Description**:
  1. *Zero Upward `database/` Dependencies & Negative Tripwire Contract (`TST-DAT-055.1` — `ArchitectureConformanceContractTest`)*: Scan all `.kt` and `.java` files under `trainingtracker/database/` and `banalservice/database/` (stripping `//` and `/* ... */` comments) for imports and FQCN references to `androidx.compose.*`, `com.atrainingtracker.*.ui.*`, `com.atrainingtracker.*.repositories.*`, `com.atrainingtracker.*.exporter.*`, and `com.atrainingtracker.*.cloud.*`; assert strictly `0` violations across both database packages (`BASELINE_ALLOWED_DATABASE_UPWARD_UI_IMPORTS` emptied, ceiling `0`) and assert negative tripwire fixtures catch `.ui.*`, `.repositories.*`, `.exporter.*`, `.cloud.*`, and FQCN bypasses deterministically. Tag `@Tst("TST-DAT-055.1")`.
  2. *Repository Relocation, `@CursorProvider` Retirement & External `.getDatabase()` Ratchet (`TST-DAT-055.2` — `ArchitectureConformanceContractTest`, `TryWithResourcesCursorAuditTest`, `InterfaceSignatureDriftContractTest`, `DetailedDesignParityContractTest`, `WorkoutClusterRepositoryTest`, `HrvReadinessRepositoryTest`)*: Verify `WorkoutClusterRepository`, `HrvReadinessRepository`, `WorkoutDeletionHelper`, and `KnownLocationsGeometryMath` reside in `com.atrainingtracker.trainingtracker.repositories`; verify `0` `@CursorProvider` annotations remain in `trainingtracker/database/` and all replacement `WorkoutSummariesDatabaseManager` query methods close cursors internally (`TryWithResourcesCursorAuditTest` PASS); verify `BASELINE_ALLOWED_UI_DB_CALLERS` and the external `.getDatabase()`/`.database` baseline strictly decrease; verify `InterfaceSignatureDriftContractTest` and `DetailedDesignParityContractTest` pass `100%`. Tag `@Tst("TST-DAT-055.2")`.
  3. *Decoupled DB Models, Canonical `DistanceFormatter` DRY & Calendar-Day Recency (`TST-DAT-055.3` — `ExtremaTypeAndNamingDecouplingTest`, `WorkoutAutoNamingHelperTest`, `WorkoutClusterRecencyFormatterTest`, `HrvReadinessCalculatorTest`)*: Verify `ExtremaType.toString()` returns `name()` in pure JVM without initializing `TrainingApplication` while `getDisplayName(context)` resolves `getNameId()`; verify `WorkoutAutoNamingHelper.formatSessionDistance` delegates to `DistanceFormatter.formatSessionDistance` preserving `< 10.0` 1-decimal and `>= 10.0` integer/1-decimal Metric & Imperial outputs; verify `WorkoutClusterStats` has zero Android `Context` coupling and `WorkoutClusterRecencyFormatter` renders a 23:00-yesterday timestamp evaluated at 08:00-today as `"Yesterday"` using injectable `ZoneId`; verify `HrvReadinessCalculator` emits structured `CalibrationProgressState` without hardcoded English calibration strings. Tag `@Tst("TST-DAT-055.3")`.
  4. *Monolith Decomposition, Dead Code Removal & Baseline Burn-Down (`TST-DAT-055.4` — `ArchitectureConformanceContractTest`, `SqliteSchemaParityContractTest`, `TrackingViewsRealSqliteMigrationTest`, `check_static_analysis_baselines.py`)*: Verify `WorkoutSummariesDatabaseManager.java <= 2,200` LoC (removed from `MAX_MONOLITH_FILE_LOC_BASELINE`, baseline count `3 -> 2`), `TrackingViewsDatabaseManager.java <= 1,480` LoC, `WorkoutClusterEngine.kt <= 1,100` LoC, `ErtsPostWorkoutRecomputer.kt <= 950` LoC, `WorkoutSamplesDatabaseManager.java <= 1,200` LoC, and all extracted collaborators `<= 1,500` LoC; verify `sanitizeCorruptedAltitudeWorkouts` and all `16` unused production `CREATE_*_V*` constants are absent from `app/src/main/` while all migration parity tests pass using test-only DDL fixtures; verify `app/pmd-baseline.xml` removes all `8` `database/` entries, `app/lint-baseline.xml` remains at `0` `database/` entries, and `app/detekt-baseline.xml` burns down `database/` entries cleanly with `:app:detekt`, `:app:pmdMain`, and `check_static_analysis_baselines.py --require-pmd` PASS. Tag `@Tst("TST-DAT-055.4")`.
  5. *Symmetric Unknown-Enum Cursor Mapping, Injectable RR Dispatcher & Overflow-Safe Dropout Gaps (`TST-DAT-055.5` — `AthleteMetricsDtoAndMathTest`, `WorkoutRrRepositoryTest`, `RrBeatTimestampReconstructorTest`)*: Verify `AthleteMetricEntry` and `ZoneSnapshotEntry` single-row (`fromCursorOrNull` / `fromCursor`) and batch (`fromCursorBatch`) mappers handle unknown enum strings identically (returning `null`/skipping without coercing unknown `ZoneType` to `HR_RUN`); verify `WorkoutRrRepository` executes suspend operations on an injected `CoroutineDispatcher` (`TestDispatcher`) and narrows `getInstance(context)` exception handling without catching `Throwable`/`Error`; verify `RrBeatTimestampReconstructor` estimates dropout `gapBeats` via `lastNormalRrMs` when `rrMs <= 0.0` or `NaN` across a wall-clock drift jump and clamps extreme epoch jumps (`Long.MAX_VALUE / 2`) safely to `Int.MAX_VALUE` without 32-bit overflow. Tag `@Tst("TST-DAT-055.5")`.

---

### TST-EXP-054: Unified Running Dynamics Domain, `Laps.db` v4 Migration & Lossless Garmin FIT Round-Trip Verification (`ATT-8191`) [Verified]
- **Requirement(s)**: `REQ-EXP-054`
- **Component**: `SensorType`, `SensorSubCategory`, `ActivityType`, `DeviceType`, `MyHelper`, `RunningDynamicsMath`, `VerticalOscillationFormatter`, `GroundContactBalanceFormatter`, `StepLengthFormatter`, `VerticalRatioFormatter`, `LapRunningDynamics`, `LapsDatabaseManager`, `LapData`, `ImportEngine`, `WorkoutRepository`, `WorkoutDataMapper`, `TrackerService`, `FitRunningDynamicsCodec`, `FitFileWriter`, `FitWorkoutParser`, `LegacyImportEngine`
- **Jira**: `ATT-8191`
- **Test Code**: `RunningDynamicsFormattersAndMathTest.kt`, `LapsDbRunningDynamicsMigrationTest.kt`, `FitRunningDynamicsRoundTripTest.kt`, `TCXFileWriterLapTest.kt`, `TrackerServiceMultiSensorSummaryTest.kt`, `LapsDatabaseManagerTest.kt`, `DatabaseMigrationIndexTest.kt`, `SqliteSchemaParityContractTest.kt`, `TrackerServiceLapTest.kt`, `TrackerServiceMainThreadSqlOffloadTest.kt`, `SensorCategoryAndSelectorContractTest.kt`, `SensorTypeUnitsContractTest.kt`, `ActivityTypeTest.kt`, `FitFileWriterTest.kt`, `FitWorkoutParserTest.kt`, `FitLosslessRoundTripTest.kt`, `WorkoutRepositoryProjectionTest.kt`, `DatabaseSchemaRegistryParityContractTest.kt`, `BackupMigrationCycleTest.kt`, `TranslationParityTest.kt`, `ArchitectureConformanceContractTest.kt`, `DetailedDesignParityContractTest.kt`, `InterfaceSignatureDriftContractTest.kt`, `TryWithResourcesCursorAuditTest.kt`
- **Verification Evidence**: `3,110/3,110` dependent Android unit tests PASS across `415` suites (`auto_gate.py` + `15/15` Python tests, `0` fail/err/skip), `:app:detekt` `0` unbaselined findings, `:app:pmdMain` `0` new findings, `verify_requirement_governance.py` exit `0`, live `emulator-5554` boot smoke `CRASH_LOGCAT_CLEAN` (`docs/engineering/walkthroughs/img/ATT-8191_emulator_smoke.png`), SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-8191/`.
- **Test Description**:
  1. *Taxonomy, Metric/Imperial Formatters, `MyHelper`, `ActivityType` & 9-Locale Parity (`TST-EXP-054.1` — `RunningDynamicsFormattersAndMathTest`, `SensorCategoryAndSelectorContractTest`, `SensorTypeUnitsContractTest`, `ActivityTypeTest`, `TranslationParityTest`)*: Verify `SensorSubCategory` (`10` groups including `RUNNING_DYNAMICS` with all 5 RD sensors), `71` `SensorType`s with ordinals `0..67` unchanged, `getIconResId() == ic_cadence`, & `docs/architecture/sensor_units.md` bijection, metric/imperial formatting (`VO` `cm`/`in` 1dp, `GCT` `ms` integer, `GCTB` `49.8% L / 50.2% R` rejecting `< 0.0` & `> 100.0` + `formatDominant(leftPct)` `>=50% L` / `<50% R`, `SL` `m`/`ft` 2dp, `VR` `%` 1dp, null/NaN/negative -> `"--"`), `MyHelper.getUnitsId`/`getShortUnitsId`, `RUN_SPEED_AND_CADENCE`-only scoping (`BSportType.RUN`), `DeviceType.RUN_SPEED` mapping, and `9/9` locale string parity.
  2. *Automatic `VERTICAL_RATIO` Derivation (`TST-EXP-054.2` — `RunningDynamicsFormattersAndMathTest`, `FitRunningDynamicsRoundTripTest`, `TrackerServiceMultiSensorSummaryTest`)*: Verify `RunningDynamicsMath.deriveVerticalRatioPct(voCm, stepLengthM)` exact arithmetic (`8.5 cm / 1.00 m = 8.5%`), boundary/zero/NaN/out-of-range rejection (`null`), explicit-VR precedence over derived VR, and safe fallback from invalid/non-finite explicit VR across `FitWorkoutParser`, `FitFileWriter`, and `TrackerService`.
  3. *Real SQLite `Laps.db` v3->v4 Migration, Extrema & `.attbackup` Symmetry (`TST-EXP-054.3` — `LapsDbRunningDynamicsMigrationTest`, `LapsDatabaseManagerTest`, `DatabaseMigrationIndexTest`, `SqliteSchemaParityContractTest`, `DatabaseSchemaRegistryParityContractTest`, `BackupMigrationCycleTest`, `WorkoutRepositoryProjectionTest`, `TrackerServiceLapTest`, `TrackerServiceMainThreadSqlOffloadTest`)*: Verify genuine v3 -> v4 Robolectric SQLite upgrade preserves pre-existing lap rows with `NULL` RD columns, exact `onCreate == onUpgrade` DDL parity (`Rule 64`), `DatabaseSchemaRegistry == 4` (`Rule 62`), updated v4 assertions & stubbed `AVG_*` cursor indices in `LapsDatabaseManagerTest`, single `getLaps` == batch `getLapsForWorkouts` symmetry (`Rule 20`), `replaceCroppedLaps` & `.attbackup` merge preservation, untouched 8-arg `WorkoutRepository.saveLap` MockK compatibility (`Rule 75`), and `WorkoutRepository.streamSamples()`/`calculateAndSaveExtrema()` across all 5 RD sensors (plus legacy table missing-column safety).
  4. *Lossless Garmin FIT Export, Multi-Lap Isolation & TCX 0-Based Lap Parity (`TST-EXP-054.4` — `FitRunningDynamicsRoundTripTest`, `TCXFileWriterLapTest`, `FitFileWriterTest`, `FitWorkoutParserTest`, `FitLosslessRoundTripTest`)*: Export recorded & imported multi-lap running workouts with 1-Hz samples, **distinct 0-based (`lap 0`, `lap 1`, `lap 2`) and 1-based lap averages**, and session averages across all 5 RD metrics via `FitFileWriter` -> inspect raw FIT SDK binary messages (`mm`/`ms`/`%` exact scaling) -> re-import via `FitWorkoutParser` + `LegacyImportEngine` -> verify zero Lap 0/1 collision, zero `sessionRdAcc` fabrication/cross-contamination on non-RD walking laps and partial-RD laps, zero off-by-one `lapSeq` accumulator stealing on empty-sample middle laps (both null and persisted `Laps.db` v4 RD), 1-Hz samples, `Laps.db` v4 lap averages, `TABLE_EXTREMA_VALUES` session averages, auto-derived VR when omitted, summary-only FIT lap/session fallback round-trip within FIT quantization tolerances (`<= 0.02 cm`, `<= 0.2 ms`, `<= 0.02 %`, `<= 0.002 m`), and schema-valid TCX `<Lap>`/`<Track>` export for 0-based single-lap and multi-lap FIT-imported workouts.
  5. *LoC Ceilings, Detailed Design & Governance Contracts (`TST-EXP-054.5` — `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`, `InterfaceSignatureDriftContractTest`, `TryWithResourcesCursorAuditTest`, `verify_requirement_governance.py`)*: Verify all file LoC ceilings (`+0` on `WorkoutSummariesDatabaseManager` & `WorkoutSamplesDatabaseManager`, `WorkoutRepository <= 5,110`, `TrackerService <= 3,220`), zero `.ui.*` imports in `LapsDatabaseManager.java`, cursor try-with-resources hygiene, `docs/architecture.md`/`sensor_units.md`/`persistence_managers.md`/`workout_repository.md`/`tracker_service.md` sync, and `verify_requirement_governance.py` exit `0`.

---

### TST-EXP-055: StravaUploader Non-Destructive Error Classification & Cancellable Polling, and StravaEquipmentSync Hardening Verification (`ATT-10193`) [Verified]
- **Requirement(s)**: `REQ-EXP-055`
- **Component**: `StravaUploader`, `StravaApiHttpSupport`, `StravaEquipmentSynchronizeThread`, `EquipmentRepository`, `StravaEquipmentSyncWorker`
- **Jira**: `ATT-10193`
- **Test Code**: `StravaUploaderTest.kt`, `StravaUploaderNamingTest.kt`, `StravaUploaderRadarSummaryTest.kt`, `StravaUploaderRaceWorkoutTypeTest.kt`, `StravaPhotoDownloadTest.kt`, `StravaEquipmentSyncTest.kt`, `StravaEquipmentSyncWorkerTest.kt`, `EquipmentRepositorySyncTest.kt`, `AppHttpClientPoolSharingTest.kt`, `ExceptionHandlingHygieneTest.kt`, `InterfaceSignatureDriftContractTest.kt`, `ArchitectureConformanceContractTest.kt`
- **Verification Evidence**: `132/132` targeted Tier-1 Android unit & contract tests PASS across `12` suites (`StravaUploaderTest` `15/15`, `StravaUploaderNamingTest` `33/33`, `StravaUploaderRadarSummaryTest` `7/7`, `StravaUploaderRaceWorkoutTypeTest` `3/3`, `StravaPhotoDownloadTest` `12/12`, `StravaEquipmentSyncTest` `6/6`, `StravaEquipmentSyncWorkerTest` `16/16`, `EquipmentRepositorySyncTest` `12/12`, `AppHttpClientPoolSharingTest` `2/2`, `ExceptionHandlingHygieneTest` `8/8`, `InterfaceSignatureDriftContractTest` `3/3`, `ArchitectureConformanceContractTest` `15/15`; `0` fail/err/skip), `:app:pmdMain` PASS, `check_static_analysis_baselines.py --require-pmd` PASS (`app/pmd-baseline.xml` `62 -> 60`), `verify_requirement_governance.py` exit `0`, SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10193/`.
- **Test Description**:
  1. *Non-Destructive HTTP Error Classification (`TST-EXP-055.1` — `StravaUploaderTest`, `StravaUploaderNamingTest`)*: Verify `doExport()` rejects blank tokens (`isNullOrBlank()`), preserves local Strava record (`0` `deleteStravaWorkout()` calls, `0` `uploadToStrava()` calls), and returns `shallRetry = true` on `429`/`503`/`IOException` (`false` on `401`/`400`), while confirmed HTTP `404` deletes the stale record and recovers via duplicate discovery / upload; verify initial `!isDuplicate` sport-type PUT failure (`404`/`429`/`503`/`401`/`400`) short-circuits immediately without entering polling.
  2. *Cooperative Cancellation, Poll Error Matrix & Non-Null JSON Guard (`TST-EXP-055.2` — `StravaUploaderTest`, `ExceptionHandlingHygieneTest`)*: Verify `uploadToStrava()` and `doUpdate()` polling loops abort immediately on `isCancelled() == true` or thread interruption (`<= 1` sleep, `0` zero-backoff HTTP burst), preserve `sleepStrategy` non-throwing interrupt restoration, abort `uploadToStrava()` polling immediately on `AuthError`/`NotFound`/`ClientError` (`shallRetry = false`) while continuing resiliently on `TransientError`, abort `doUpdate()` polling immediately on `AuthError`/`NotFound`/`Cancelled`, and never invoke `updateStravaActivityData(fileBaseName, null)` when a transient poll fails.
  3. *Minimized Duplicate JSON, 9-Locale Radar Dedup & Duplicate Cloud Flag Preservation (`TST-EXP-055.3` — `StravaUploaderNamingTest`, `StravaUploaderRadarSummaryTest`)*: Verify pre-upload discovery and `checkAndUpdateDuplicate()` write strictly v2 minimized JSON (`"v":2`, zero kudos/athlete/error blobs); verify `StravaApiHttpSupport.containsRadarSummary()` prevents duplication across EN (`"📡 Radar:"`), FR (`"📡 Radar :"`), and JA (`"📡 レーダー:"`) while appending on plain notes or stray emoji; verify `isDuplicate = true` omits `trainer` and `commute` while `isDuplicate = false` sends both.
  4. *`StravaEquipmentSynchronizeThread` & `EquipmentRepository` Hardening (`TST-EXP-055.4` — `StravaEquipmentSyncTest`, `EquipmentRepositorySyncTest`, `AppHttpClientPoolSharingTest`)*: Verify `OkHttpClient` shares `AppHttpClient.shared` pool/dispatcher with bounded timeouts (`15s`/`15s`/`20s`); verify `401`/`429`/`503` without `"errors"` are accurately classified without misreporting `profile:read_all` or overwriting timestamps; verify 1-arg `fillDbFromJsonObject(JSONObject)` strict-mock & `!isNull` compatibility; verify `retired = true` is persisted for bikes and shoes; verify cached/inline `frame_type` skips redundant `/gear/{id}` calls and stops on `429`; verify parse/SQLite failures and uncaught `Throwable` set `RETRYABLE_FAILURE` without fake timestamp; verify concurrent `tryAcquireSync()`/`releaseSync()` ordering never clobbers an active winner's `isSyncing == true`; verify `applicationContext` is retained and receives completion broadcast.
  5. *`StravaEquipmentSyncWorker` Dispatcher, Retry Cap & Cancellation (`TST-EXP-055.5` — `StravaEquipmentSyncWorkerTest`, `InterfaceSignatureDriftContractTest`, `ArchitectureConformanceContractTest`)*: Verify `StravaHelper.getRefreshedAccessToken()` executes inside `withContext(ioDispatcher)` (never on caller dispatcher); verify blank token skips safely; verify `RETRYABLE_FAILURE` (including `Throwable` in `StravaEquipmentSynchronizeThread.run()`) returns `Result.retry()` for `runAttemptCount < 3` and `Result.failure()` at `>= 3` (never stale-timestamp `Result.success()`); verify `PERMANENT_FAILURE` returns `Result.failure()`; verify `CancellationException` is rethrown (not swallowed); verify `IF-SWE-08` signatures, pruned `app/pmd-baseline.xml` / Detekt baselines, and LoC caps (`<= 1,500`).

---

### TST-MIG-065: Coroutine-Safe Backup Lock Coordination, WAL Snapshot Integrity, Cloud Cancellation/Atomicity & Bounded `BackupWorker` Retries (`ATT-10198`) [Verified]
- **Requirement(s)**: `REQ-MIG-065`
- **Component**: `BackupManager`, `BackupOrchestrator`, `DropboxBackupManager`, `GoogleDriveBackupManager`, `BackupWorker`
- **Jira**: `ATT-10198`
- **Test Code**: `BackupOrchestratorLockHandoffTest.kt`, `BackupManagerWalAndIntegrityTest.kt`, `CloudBackupResilienceTest.kt`, `BackupOrchestratorTest.kt`, `BackupManagerTest.kt`, `BackupManagerRealSqliteTest.kt`, `BackupManagerConcurrencyTest.kt`, `BackupManagerCredentialExclusionTest.kt`, `GoogleDriveBackupManagerTest.kt`, `BackupWorkerTest.kt`, `BackupWorkerDropboxGatingTest.kt`, `BackupWorkerGoogleDriveTest.kt`, `BackupCloudProviderUnificationTest.kt`, `BackupMigrationCycleTest.kt`, `SportTypeDatabaseUpgradeTest.kt`, `TryWithResourcesCursorAuditTest.kt`, `ExceptionHandlingHygieneTest.kt`, `ArchitectureConformanceContractTest.kt`, `InterfaceSignatureDriftContractTest.kt`
- **Verification Evidence**: `112/112` Tier-1 targeted & contract unit tests PASS across `19` suites (`0` fail/err/skip; incl. `BackupOrchestratorLockHandoffTest` `3/3`, `BackupManagerWalAndIntegrityTest` `4/4`, `CloudBackupResilienceTest` `5/5`, `TryWithResourcesCursorAuditTest` `5/5`, `ExceptionHandlingHygieneTest` `8/8`, `ArchitectureConformanceContractTest` `15/15`, `InterfaceSignatureDriftContractTest` `3/3`), `check_static_analysis_baselines.py --require-pmd` PASS, `verify_requirement_governance.py` exit `0`, SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10198/`.
- **Test Description**:
  1. *Multi-Dispatcher Lock Handoff, Idempotent Close & Contention (`TST-MIG-065.1` — `BackupOrchestratorLockHandoffTest`, `BackupOrchestratorTest`, `BackupManagerTest`)*: Verify `BackupOrchestrator.executeBackupAndUpload()` with a real `BackupManager.BackupLock` acquired on executor $T_A$ while cloud upload suspends onto distinct executor $T_B \neq T_A$: `createBackup()` succeeds under held lock, concurrent/duplicate `acquireLock()` returns `null` (`LOCK_CONTENTION`), both normal completion and mid-upload `CancellationException` release lock cleanly on $T_B$, repeated `close()` is idempotent, and subsequent backups succeed immediately.
  2. *WAL-Consistent Fallback & Unmanaged DB Snapshotting (`TST-MIG-065.2` — `BackupManagerWalAndIntegrityTest`, `BackupManagerRealSqliteTest`, `BackupManagerConcurrencyTest`)*: Verify via real Robolectric SQLite that when `VACUUM INTO` fails and `checkpointWithRetry` returns `false`, companion `-wal` is copied under write lock and all uncheckpointed WAL rows survive into the `.attbackup` archive, and that unmanaged `.db` + `-wal` files preserve all WAL rows.
  3. *Strict `PRAGMA integrity_check` & Isolated Prefs/DataStore Staging (`TST-MIG-065.3` — `BackupManagerWalAndIntegrityTest`, `BackupManagerRealSqliteTest`, `BackupManagerCredentialExclusionTest`, `BackupMigrationCycleTest`)*: Verify `verifySnapshotIntegrity()` returns `false` on empty cursor (`moveToFirst == false`), non-`"ok"`, and multi-row cursor (while validating WAL-accompanied staged copies cleanly), and that `shared_prefs/` and `datastore/` are staged to isolated temp directories skipping `auth_credentials_prefs*` and transient `*.bak`/`*.tmp`/`*.lock` files with full `finally` cleanup.
  4. *Cloud `CancellationException` Propagation (`TST-MIG-065.4` — `CloudBackupResilienceTest`)*: Verify all 5 cloud `suspend` functions (`DropboxBackupManager.uploadBackup`/`downloadBackup`/`fetchAccountEmail`, `GoogleDriveBackupManager.uploadBackup`/`downloadBackup`) rethrow `CancellationException` without swallowing it or writing `"FAILED"` Drive sync status.
  5. *Atomic Dropbox Download, Refreshed Credential Persistence & Read-Only Drive Restore (`TST-MIG-065.5` — `CloudBackupResilienceTest`, `GoogleDriveBackupManagerTest`)*: Verify `DropboxBackupManager.downloadBackup` streams to a co-located `.part_*` temp file, atomically replaces `destinationFile` on success, and cleans up temp files without corrupting `destinationFile` on failure/cancellation; verify refreshed `DbxCredential` (`accessToken`/`expiresAt` mutation) is persisted via `TrainingApplication.storeDropboxCredential` across all 3 Dropbox methods; verify `GoogleDriveBackupManager.downloadBackup` calls `resolveFolderHierarchy` and never `ensureFolderHierarchy`.
  6. *Bounded `BackupWorker` Retries & `backup_interval_days` Clamping (`TST-MIG-065.6` — `CloudBackupResilienceTest`, `BackupWorkerTest`, `BackupWorkerDropboxGatingTest`, `BackupWorkerGoogleDriveTest`)*: Verify `BackupWorker.doWork()` returns `Result.retry()` for `runAttemptCount < 3` and `Result.failure()` for `runAttemptCount >= 3` on `LOCK_CONTENTION`, `LOCAL_FAILED`, and `CLOUD_FAILED`, and that `BackupWorker.parseIntervalDays()` maps `"7" -> 7L`, `"0" -> 1L`, `"-3" -> 1L`, and `"" / "abc" / null -> 1L`.

---

### TST-MIG-066: Atomic Clobber-Free Full Restore, Rollback Retention, Durable Journal, Fail-Closed Schema Registry & ZIP Hardening Verification (`ATT-10199`, `ATT-10990`) [Verified]
- **Requirement(s)**: `REQ-MIG-066`
- **Component**: `MigrationEngine`, `RestoreJournalManager`, `DatabaseSchemaRegistry`, `SecureZipExtractor`, `AuthCredentialsStore`, `DatabaseBackfillManager`, `PeriodsRepository`, `WorkoutRepository`, `WorkoutClimbIngestionCoordinator`
- **Jira**: `ATT-10199`, `ATT-10990`
- **Test Code**: `MigrationEnginePostRestorePrefsPreservationTest.kt`, `MigrationEngineLockSpaceRollbackTest.kt`, `RestoreJournalAndSecurityHardeningTest.kt`, `MigrationEngineCredentialSanitizationTest.kt`, `MigrationEngineClimbsRestoreTest.kt`, `FullRestoreValidationSecurityTest.kt`, `BackupImportSecurityTest.kt`, `BackupMigrationCycleTest.kt`, `DatabaseSchemaRegistryParityContractTest.kt`, `PeriodReactiveProjectionTest.kt`, `AuthCredentialsStoreTest.kt`, `AthleteThresholdsBackupRoundTripTest.kt`, `WorkoutHistoricalClimbBackfillTest.kt`, `WorkoutClimbIngestionTest.kt`, `CoroutineSafetyAndCancellationTest.kt`, `ArchitectureConformanceContractTest.kt`, `DetailedDesignParityContractTest.kt`, `InterfaceSignatureDriftContractTest.kt`, `TryWithResourcesCursorAuditTest.kt`, `ExceptionHandlingHygieneTest.kt`, `BackupOrchestratorLockHandoffTest.kt`, `BackupManagerTest.kt`, `BackupManagerWalAndIntegrityTest.kt`, `BackupManagerConcurrencyTest.kt`, `GoogleDriveBackupManagerTest.kt`, `XmlParserLibcoreCompatAndroidTest.kt`
- **Verification Evidence**: `ATT-10199`: `134/134` Tier-1 targeted & contract unit tests PASS across `25` suites (`0` fail/err/skip), `docs/engineering/test_evidence/tickets/ATT-10199/`. `ATT-10990` (`TST-MIG-066.7`): `32/32` targeted JVM unit tests PASS across `5` suites (incl. `@Tst("TST-MIG-066.7")` `MigrationEnginePostRestorePrefsPreservationTest.sanitizeStagedPreferencesDirectory_toleratesLibcoreUnsupportedXInclude_andPreservesXxeProtection`) + `2/2` real Android ART `libcore` instrumented tests PASS on `emulator-5554` (`@Tst("TST-MIG-066.7")` `XmlParserLibcoreCompatAndroidTest.authCredentialsStore_sanitizesAndSerializesStagedXmlOnRealAndroidLibcore`, `0` crash logcat), `:app:compileOpensourceDebugKotlin` PASS, SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10990/`.
- **Test Description**:
  1. *Zero Post-Swap `SharedPreferences` Clobber & Android Harmony XXE-Safe XML / `*.xml.bak` Sanitization (`TST-MIG-066.1` — `MigrationEnginePostRestorePrefsPreservationTest`, `MigrationEngineCredentialSanitizationTest`, `PeriodReactiveProjectionTest`, `AuthCredentialsStoreTest`)*: Pre-populate stale in-memory default `SharedPreferences` (`athlete_name="Stale"`, `preferred_units="imperial"`, `climbs_workout_backfill_v1=true`) and restore an `.attbackup` containing single-line & multi-line XML (`athlete_name="Restored"`, `preferred_units="metric"`, legacy `stravaToken`, `uploadToDropbox="true"`, `uploadToGoogleDrive="true"`), `auth_credentials_prefs.xml`, orphan/stale `*.xml.bak`, and `PeriodSummaries.db`; assert on-disk XML preserves `athlete_name="Restored"` & `preferred_units="metric"`, promotes & sanitizes orphan `*.xml.bak`, deletes all `*.xml.bak` & `auth_credentials_prefs*`, strips credentials, resets cloud flags, leaves unmodified XML byte-identical, rejects `<!DOCTYPE`/`<!ENTITY` (`SecurityException`) & malformed XML (`IOException`) pre-swap without touching live data, purges `PeriodSummaries.db`, and executes zero post-swap `SharedPreferences` writes.
  2. *Durable Climbs Backfill Marker File & `WorkoutRepository` `hadFailure` Guard (`TST-MIG-066.2` — `MigrationEngineClimbsRestoreTest`, `MigrationEnginePostRestorePrefsPreservationTest`, `WorkoutHistoricalClimbBackfillTest`)*: Restore legacy archive without `Climbs.db` (and modern archive with `Climbs.db`); assert `climbs_backfill_after_restore.flag` is created when `Climbs.db` is absent (and cleared when present), staged XML strips `climbs_workout_backfill_v1`, `WorkoutRepository.backfillHistoricalClimbs()` runs backfill even when `PREF_CLIMBS_WORKOUT_BACKFILL_V1 == true`, clears the marker when `!hadFailure`, and retains the marker when an extraction/query failure occurs.
  3. *Backup Lock Contention, Write-Lock Ordering, `swapStarted` Guard & Usable Disk-Space Guard (`TST-MIG-066.3` — `MigrationEngineLockSpaceRollbackTest`, `BackupMigrationCycleTest`)*: Hold `BackupManager.acquireLock(context)` concurrently and assert `performFullRestore()` returns `false` without mutating live data; inject `usableSpaceProvider` returning `< backupFile.length()` (pre-extract) and `< 1.5x liveBytes` (pre-rollback) and assert `performFullRestore()` returns `false`, purges `tempDir`, and preserves live DBs/prefs/datastore untouched; simulate pre-swap snapshot or `recordPhaseOrThrow()` failure (`swapStarted == false`) asserting untouched live data is never wiped by partial rollback; verify both locks are released strictly before `appRestarter` executes.
  4. *Non-Destructive `executeEmergencyRollback()`, Primary/Cache Selection & Failed-Rollback Retention (`TST-MIG-066.4` — `MigrationEngineLockSpaceRollbackTest`, `FullRestoreValidationSecurityTest`)*: Verify `executeEmergencyRollback()` falls back to `cacheRollbackDir` when `primaryRollbackDir/databases` is empty, closes open SQLite handles prior to wiping `databasesDir`, restores snapshot & deletes `rollbackDir` on success, and when target copy fails (unwritable destination / fault injection), returns `false`, **retains `rollbackDir` intact**, and `RestoreJournalManager.recoverInterruptedRestoreIfNecessary()` retains active journal & `backup_rollback` for retry on next startup.
  5. *Atomic `fsync`-Backed `RestoreJournalManager`, `recordPhaseOrThrow()` & Dual-File Cleanup (`TST-MIG-066.5` — `RestoreJournalAndSecurityHardeningTest`, `FullRestoreValidationSecurityTest`)*: Verify `recordPhaseOrThrow()` writes atomically to `primaryFile` leaving zero stray `.tmp` files, deletes any stale `legacyCacheFile` on primary write, throws `IOException` on unwritable target, reads `legacyCacheFile` when `primaryFile` is absent, and `clearJournal()` / `recordPhase(IDLE)` deletes **both** `primaryFile` and `legacyCacheFile` so no phantom rollback triggers on subsequent startup.
  6. *Fail-Closed `DatabaseSchemaRegistry` & `SecureZipExtractor` Duplicate / `10 MB` Ratio Bomb Tests (`TST-MIG-066.6` — `RestoreJournalAndSecurityHardeningTest`, `DatabaseSchemaRegistryParityContractTest`, `BackupImportSecurityTest`, `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`)*: Verify `DatabaseSchemaRegistry.isVersionSupported()` rejects unknown/future `.db` (`"FutureFeature.db"`, v1) and negative versions while accepting retired `PeriodSummaries.db`, `PeriodSummaries_v25.db`, and `PebbleView.db` without listing them in `getSupportedDatabases()`/`getMaxSupportedVersion()`, and `validateBackupArchive()` rejects multi-row `PRAGMA integrity_check`; verify `SecureZipExtractor` rejects duplicate normalized regular-file entries (`databases/a.db` twice, `sub/./x.fit` + `sub/x.fit`) while allowing repeated directory entries, enforces `MAX_COMPRESSION_RATIO = 100.0` at `MIN_BYTES_FOR_RATIO_CHECK = 10 MB` via `ZipInputStream(CountingInputStream(BufferedInputStream(...)))` (`512L` streaming tolerance + post-`closeEntry()` exact check) throwing `SecurityException` and purging `destDir` on zip bombs while allowing sparse `< 10 MB` SQLite files; verify LoC budgets (`WorkoutRepository.kt <= 5,117`) and `workout_repository.md` parity.
  7. *Android `libcore` `setXIncludeAware` `UnsupportedOperationException` Resilience & Real-ART Verification (`TST-MIG-066.7`, `ATT-10990` — `MigrationEnginePostRestorePrefsPreservationTest`, `XmlParserLibcoreCompatAndroidTest`)*: Inject a delegating `DocumentBuilderFactory` whose `setXIncludeAware(false)` throws `UnsupportedOperationException` and verify `AuthCredentialsStore.sanitizeStagedPreferencesDirectory()` completes XML sanitization without throwing, still applies all 4 XXE `setFeature(...)` flags, rejects `<!DOCTYPE`/`<!ENTITY` with `SecurityException`, and still invokes `setXIncludeAware(false)` when supported; run instrumented `XmlParserLibcoreCompatAndroidTest` on `emulator-5554` verifying real Android `libcore` `DocumentBuilderFactory` and `TransformerFactory` parse, sanitize, serialize, and reject XXE payloads cleanly.

---

### TST-MIG-067: SAF `DISPLAY_NAME` Path-Traversal Hardening, `interactionSemaphore` Cancellation, Turkish `.FIT` Parity, Cloud Tab Gating, Off-Main UI I/O & 9-Locale Strings Verification (`ATT-10200`) [Verified]
- **Requirement(s)**: `REQ-MIG-067`
- **Component**: `BackupRestoreViewModel`, `SafDirectoryScanner`, `ImportBackupTabsScreen`, `ImportMappingDialog`, `AutoImportTabContent`, `BackupTabContent`, `SecureZipExtractor`
- **Jira**: `ATT-10200`
- **Test Code**: `BackupRestoreSecurityAndResilienceTest.kt`, `ImportBackupTabsCloudGatingAndUiTest.kt`, `BackupRestoreInteractionQueueTest.kt`, `SafDirectoryScannerTest.kt`, `BackupImportSecurityTest.kt`, `BackupStagingReuseTest.kt`, `BackupCloudProviderUnificationTest.kt`, `BackupRestoreViewModelFitTest.kt`, `BackupRestoreViewModelGoogleDriveTest.kt`, `BackupRestoreViewModelLocalRestoreTest.kt`, `BackupRestoreViewModelMergeTest.kt`, `BackupRestoreViewModelNavigationTest.kt`, `ImportBackupTabsUiContractTest.kt`, `ImportBackupTabsSealedStateComposeTest.kt`, `AutoImportLocalizationTest.kt`, `HardcodedStringsAndUnitsContractTest.kt`, `TranslationParityTest.kt`, `AndroidViewModelReflectionContractTest.kt`, `ArchitectureConformanceContractTest.kt`
- **Verification Evidence**: `docs/engineering/test_evidence/tickets/ATT-10200/` (`auto_gate.py` Tier-A SHA-256 bundle + `:app:detekt` `0` findings + `emulator-5554` 4-tab visual verification `CRASH_LOGCAT_CLEAN` + `docs/engineering/walkthroughs/ATT-10200_walkthrough.md`)
- **Test Description**:
  1. *SAF `DISPLAY_NAME` Path-Traversal Rejection & Temp-File Cleanup (`TST-MIG-067.1` — `BackupRestoreSecurityAndResilienceTest`, `BackupImportSecurityTest`)*: Supply SAF URIs returning `"../databases/WorkoutSummaries.db"`, `"../../escape.fit"`, `"sub\\x.fit"`, `"bad\u0000.fit"`, control chars (`"bad\n.fit"`, `"bad\r.fit"`, `"bad\t.fit"`), Windows drive prefix (`"C:evil.fit"`), and existing/dangling symlinks (while accepting ISO timestamp `"2026-12-12T10:30:00.fit"`); verify `SecurityException` is caught inside per-file `try`, prevents writes/deletions outside `cacheDir/import_temp/`, increments failure count without aborting valid sibling files, derives `fileExt` from `tempFile.name`, and deletes the per-import directory in `finally`; verify `restoreFromDropbox`, `restoreFromGoogleDrive`, and `performFullRestore` delete `.attbackup` temp files in `finally` on failure and cancellation.
  2. *`interactionSemaphore` Cancellation Cleanup & Atomic Queue Updates (`TST-MIG-067.2` — `BackupRestoreInteractionQueueTest`)*: Cancel 5 consecutive `onNewClusterCandidate` coroutines mid-`deferred.await()` and verify `_interactionQueue` is empty and all 3 semaphore permits remain available for subsequent candidates without deadlock; concurrently enqueue interactions and call `provideClusterDecision()` (`getAndUpdate`) verifying zero lost queue entries; verify `createBackup`, `restoreFromDropbox`, and `restoreFromGoogleDrive` surface exceptions as localized `UiState.Error` while preserving `Unit` return types.
  3. *Turkish (`Locale("tr", "TR")`) `.FIT` Parity & `CancellationException` Propagation (`TST-MIG-067.3` — `BackupRestoreSecurityAndResilienceTest`, `SafDirectoryScannerTest`, `ImportBackupTabsCloudGatingAndUiTest`)*: Under `Locale.setDefault(Locale("tr", "TR"))`, verify `BackupRestoreViewModel.importWorkoutFiles` / `importWorkoutDirectory` with `"RIDE.FIT"` / `"FIT"`, `SafDirectoryScanner.scanDocumentFile` / `isMatchingFormat`, and `AutoImportTabContentLayout` `"FIT"` segmented button all match cleanly; verify `CancellationException` propagates out of `SafDirectoryScanner` (including flat-directory cancellation via `ensureActive()`, while `cancelSignal` still returns early) and all `BackupRestoreViewModel` loops/catch blocks.
  4. *Decoupled Cloud Tab Gating, Main-Thread `onBackupReady`, NaN-Safe Progress & Non-1970 Timestamp (`TST-MIG-067.4` — `ImportBackupTabsCloudGatingAndUiTest`, `BackupRestoreSecurityAndResilienceTest`)*: Verify Dropbox/Google Drive connected with `uploadBackupTo* == false` keeps Restore, Dropbox Legacy Import, and Auto-Import active while gating Backup tab uploads; verify `createBackup()` invokes `onBackupReady(uri)` on `Dispatchers.Main` after resetting `UiState.Idle` while `BackupManager.createBackup` runs on `ioDispatcher`; verify `StateOverlaySection` renders both `UiState.Progress(0, 0, "file.fit")` and `UiState.Progress(1, 0, "file.fit")` as `0f` without NaN crash or false `100%`; verify `BackupTabContentLayout` with `LastBackupInfo(timestamp = 0L, status = "SUCCESS")` omits `"1970"`.
  5. *Off-Main Compose/SAF I/O, Nullable Async `ImportMappingDialog` & 9-Locale String Parity (`TST-MIG-067.5` — `ImportBackupTabsCloudGatingAndUiTest`, `TranslationParityTest`, `AutoImportLocalizationTest`, `AndroidViewModelReflectionContractTest`, `ArchitectureConformanceContractTest`)*: Verify `ImportMappingDialog` disables `OK` while async sport/equipment lists are `null`, resets `sportMapping`/`equipMapping` when `analysis` changes, and hydrates defaults without clobbering user edits; verify `AutoImportTabContentLayout` displays localized connected status (no `"Connected (Connected)"`); verify `TranslationParityTest` passes `9/9` locales for all `33` keys in `values*/strings_migration.xml` (`0` emojis, indexed specifiers); verify `@JvmOverloads` reflective constructor & all modified/extracted files `<= 1,500` LoC; verify live `emulator-5554` UI & `read_file` screenshot inspection (`Rule 8.5`).

---

### TST-EXP-056: Opt-In Synchronized Raw Cycling Radar Telemetry Sidecar, Multi-Transport Capture, Crash Salvage & Lifecycle Parity Verification (`ATT-10547`) [Verified]
- **Requirement(s)**: `REQ-EXP-056`
- **Component**: `RadarRawTelemetryRecorder`, `RadarRawSidecarRecovery`, `RadarRawTelemetryRow`, `RawSensorSidecarFiles`, `BTLERadarDevice`, `ANTBikeRadarDevice`, `TrackerService`, `SensorDiagnosticBundlePackager`
- **Jira**: `ATT-10547`
- **Test Code**: `RadarRawTelemetryRecorderTest.kt`, `RadarRawSidecarRecoveryTest.kt`, `RawSensorSidecarFilesTest.kt`, `BTLERadarDeviceTest.kt`, `ANTBikeRadarDeviceTest.kt`, `PolarRawTelemetryPrunerTest.kt`, `RawSensorFileExporterTest.kt`, `SensorDiagnosticBundlePackagerTest.kt`, `ArchitectureConformanceContractTest.kt`, `DetailedDesignParityContractTest.kt`
- **Verification Evidence**: `docs/engineering/test_evidence/tickets/ATT-10547/` (`auto_gate.py` Tier-A SHA-256 bundle + `150/150` Tier-1 targeted & contract tests PASS across `10` suites + live `emulator-5554` boot smoke `CRASH_LOGCAT_CLEAN` & `ATT-10547_emulator_smoke.png` + `docs/engineering/walkthroughs/ATT-10547_walkthrough.md`)
- **Test Description**:
  1. *Zero-Overhead Opt-In Guard, Lazy Open, Bounded Backpressure & Atomic Finalization (`TST-EXP-056.1` — `RadarRawTelemetryRecorderTest`)*: Verify `startActiveSession` / `resumeOrStartActiveSession` return `null` and create zero files/coroutines when `recordSmartphoneRawTelemetryEnabled == false`; verify enabled session with zero radar frames discards cleanly without creating `.radar_raw.csv.gz` or `.tmp`; verify small bounded channel (`capacity = 4`) under burst load drops oldest without blocking caller and increments `getDroppedFrameCount()`; verify periodic `GZIPOutputStream(..., syncFlush = true)` flushing, atomic `.tmp -> .radar_raw.csv.gz` move via `RawSidecarAtomicFileMover`, private `CoroutineScope` cancellation on `stop()` / bounded `stopBlocking()`, and concurrent stop-start `CountDownLatch`/`sessionGeneration` race safety.
  2. *Multi-Transport Capture (`BLE V2 6a4e3204`, `BLE V1 6a4e3203`, `ANT+ 0x30/0x31`) & 18-Column Schema Round-Trip (`TST-EXP-056.2` — `RadarRawTelemetryRecorderTest`, `BTLERadarDeviceTest`, `ANTBikeRadarDeviceTest`)*: Verify `RadarRawTelemetryRow` zero-`String.format` hex/CSV serialization (`frameSeqOverride`) and strict `fromCsvLine` round-trip (rejecting truncated/malformed/non-finite rows) plus `RadarRawMetadata` header round-trip; verify `BTLERadarDevice` records BLE V2 multi-target (`2+9*N`), 2B heartbeat, and 5/6B status frames and BLE V1 threat, 1B heartbeat, 6B sector, and unparsed frames with exact wire hex, `elapsedRealtimeNs`, `epochMs`, `frameSeq`, and decoded target attributes (`targetId`, `rangeMeters`, `lateralOffsetMeters`, `approachSpeedMps`, `lateralSpeedMps`, `widthMeters`, `lengthMeters`, `vehicleSizeCategory`, `threatLevel`, `laneState`); verify `ANTBikeRadarDevice` gates timestamp/`pageTargets` allocation on `isRecordingActive()` when disabled (`@JvmOverloads decodeBroadcastData` backward compatibility) and records ANT+ `0x30`/`0x31` multi-target and clear pages with page-scoped targets and zero impact on live alerts or 1-Hz scalar sensors.
  3. *Crash-Truncated `.tmp` Salvage, Active/Draining Guard, `RAW_SENSOR` Export, Retention Pruning (`.salvage`/`.recovered.tmp`), Cascade Deletion & Diagnostic Bundle Parity (`TST-EXP-056.3` — `RadarRawSidecarRecoveryTest`, `RawSensorSidecarFilesTest`, `PolarRawTelemetryPrunerTest`, `RawSensorFileExporterTest`, `SensorDiagnosticBundlePackagerTest`)*: Truncate a sync-flushed `.radar_raw.csv.gz.tmp` mid-stream and verify `RadarRawSidecarRecovery` recovers all intact newline-terminated rows, discards partial trailing bytes, preserves metadata, and applies IO-thread `salvagedFrameSeqOffset` on resume (`resumeExisting = true`) even when early frames enqueue concurrently during salvage so `frameSeq` stays strictly monotonic with zero duplicates; verify `recoverAbandonedTmpToFinal(context, fileBaseName)` and `RawSensorSidecarFiles.resolveRadarRawSidecar` refuse to touch `.tmp` while `RadarRawTelemetryRecorder.isSessionActiveOrDraining(fileBaseName)` is `true`; verify `RawSensorSidecarFiles.resolveExportableSidecars` salvages abandoned `.radar_raw.csv.gz.tmp` and returns deterministic `[.polar_raw.csv.gz, .phone_raw.csv.gz, .radar_raw.csv.gz]`, `hasAnySidecar` detects radar-only sidecars, `getAllSidecarAndTmpFiles` returns all 15 sidecar/tmp/salvage/`.recovered.tmp` paths for cascade deletion, `isManagedSidecarFile`/`extractFileBaseName` match and parse timestamps for `.radar_raw.csv.gz`, `.tmp`, `.salvage`, and `.recovered.tmp` in `PolarRawTelemetryPruner`, `RawSensorFileExporter` exports radar sidecars, and `SensorDiagnosticBundlePackager` bundles `.radar_raw.csv.gz` via `resolveRadarRawSidecar` without leaking GPS when `includeGps == false`.
  4. *Mid-Workout Disconnect/Reconnect, BLE $\leftrightarrow$ ANT+ Transport Switch & Architecture/SWE.3 Contracts (`TST-EXP-056.4` — `RadarRawTelemetryRecorderTest`, `BTLERadarDeviceTest`, `ANTBikeRadarDeviceTest`, `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`)*: Simulate `BTLERadarDevice` disconnect/watchdog/reconnect and mid-workout switch from `BTLERadarDevice` (BLE V2/V1) to `ANTBikeRadarDevice` (ANT+ `0x30`/`0x31`) during one active `RadarRawTelemetryRecorder` session; verify zero crashes/dropped writers, uninterrupted monotonic `frameSeq`, valid RFC-1952 gzip decompression containing rows from both transports; verify `ArchitectureConformanceContractTest` (`BTLERadarDevice.java <= 1,500`, `TrackerService.java <= 3,220`, all new files `<= 1,500` LoC) and `DetailedDesignParityContractTest` pass 100%.

---

### TST-EXP-057: **`SegmentsRepository` Non-Destructive Strava Sync, Off-Main-Thread Lifecycle, Safe Stream Parsing, Cancellation & Cache Serialization Suite (`ATT-10247`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-EXP-057` (`REQ-EXP-057.1.1`–`REQ-EXP-057.4.2`)
- **Component**: `SegmentsRepository.kt`, `StravaSegmentsSyncWorker.kt`, `StravaActivitySection.kt`, `StravaUploader.kt`, `SegmentsRepositorySyncTest.kt`, `SegmentsRepositoryHardeningTest.kt`, `StravaSegmentsSyncWorkerTest.kt`, `SegmentListViewModelTest.kt`, `StravaUploaderNamingTest.kt`
- **Jira**: `ATT-10247`
- **Verification Evidence**: `docs/engineering/test_evidence/tickets/ATT-10247/` (`auto_gate.py` Tier-A SHA-256 bundle + `122/122` Tier-1 targeted & contract tests PASS across `15` suites + `docs/engineering/walkthroughs/ATT-10247_walkthrough.md`)
- **Test Description**:
  1. *Non-Destructive Strava Sync Error Preservation & Single-Pass `BSportType.UNKNOWN` Sync (`TST-EXP-057.1`, `SegmentsRepositorySyncTest.kt`, `SegmentsRepositoryHardeningTest.kt`)*:
     • Seed cached local starred segments (`BIKE`, `RUN`, `UNKNOWN`) and invoke `syncStarredSegments()` under null/blank OAuth token, HTTP `401` (with failed/identical refresh), HTTP `429`, HTTP `500`, `IOException`, malformed JSON, mid-pagination page-2 failure, and `MAX_STRAVA_SEGMENT_PAGES` cap; verify `syncStarredSegments()` returns `false`, `deleteSegment()` is called `0` times, `_allSegmentsWithPath` retains all local segments, and `TrainingApplication.setLastUpdateTimeOfStravaSegments()` is called `0` times.
     • Verify HTTP `401` with a distinct refreshed token retries once and succeeds; verify authentic `2xx` `[]` and complete `BSportType.UNKNOWN` sync fetch each `/segments/starred?page=N&per_page=30` page strictly once (halving requests vs. prior `BIKE`+`RUN` double fetch), emit `BIKE`+`RUN`+`UNKNOWN` in `refreshingSports` during sync (clearing in `finally`), prune unstarred `BIKE`, `RUN`, and `UNKNOWN` segments cleanly, and persist a formatted timestamp strictly once on success. Tag `@Tst("TST-EXP-057.1")`.
  2. *Zero Synchronous Caller-Thread SQLite I/O & `StravaSegmentsSyncWorker` Offload/Retry/Dedup (`TST-EXP-057.2`, `SegmentsRepositoryHardeningTest.kt`, `StravaSegmentsSyncWorkerTest.kt`)*:
     • Construct `SegmentsRepository` with a paused `StandardTestDispatcher` `ioDispatcher` and assert `0` synchronous calls to `segmentsDb.pruneExpiredSegments()`, `getAllSegmentSummaries()`, or `getSegmentPath()` on the caller thread during `init` and during `allSegmentSummaries` snapshot access; advance `ioDispatcher` and verify startup prune -> initial refresh execute sequentially on `ioDispatcher`.
     • Verify `getAllSegmentSummaries()`, `pruneExpiredSegments()`, `syncStarredSegments()`, and `updateSegmentPrTime()` execute DB work strictly on injected `ioDispatcher` (zero blocking on caller thread).
     • In `StravaSegmentsSyncWorkerTest.kt`, verify `doWork()` executes `StravaHelper.getRefreshedAccessToken()` on `ioDispatcher`, returns `Result.retry()` (NOT `Result.success()`) with `1` `pruneExpiredSegments()` call when token refresh returns `null`/blank, throws a transient exception, or `syncStarredSegments()` returns `false`, and on connected sync calls `syncStarredSegments(BSportType.UNKNOWN)` once with `0` duplicate worker-level `pruneExpiredSegments()` or `setLastUpdateTimeOfStravaSegments()` calls. Tag `@Tst("TST-EXP-057.2")`.
  3. *Validated Stream Parsing, Nullable Altitude & `CancellationException` Propagation (`TST-EXP-057.3`, `SegmentsRepositoryHardeningTest.kt`, `StravaSegmentsSyncWorkerTest.kt`)*:
     • Verify `fetchAndInsertStream()` rejects non-2xx HTTP (`404`/`500`) without decoding or inserting streams and passes `haveTime = false` without any `"time"` key in stream rows; verify pure-JVM `parseStravaSegmentStreams()` safely handles missing `latlng` stream (returns `null`, zero NPE), shorter/unequal `distance`/`altitude`/`time` streams (zero `IOOBE`), `JsonNull`, non-array or `< 2`-element coords, `NaN`/`Infinity`, out-of-range lat/lng, and Null-Island `(0.0, 0.0)` coordinates (skipped safely), computes missing distance via `GeoUtils.haversineDistanceMeters`, and yields `PathPoint.altitude == null` (NEVER `0.0`) when altitude is absent or malformed.
     • Verify cancelling coroutines suspended inside `fetchStarredSegmentsPage`, `fetchDetailedSegment`, `fetchAndInsertStream`, `refreshSegments`, `syncStarredSegments`, and `StravaSegmentsSyncWorker.doWork()` propagates `CancellationException` unswallowed (never returning `Result.retry()` or logging spurious errors). Tag `@Tst("TST-EXP-057.3")`.
  4. *Serialized Cache Publication, Purge Non-Resurrection & `resetForTesting()` Scope Cancellation (`TST-EXP-057.4`, `SegmentsRepositoryHardeningTest.kt`)*:
     • Block `refreshSegments()` or `syncStarredSegments()` mid-flight and invoke `clearSegmentsCache()`; verify `_allSegmentsWithPath` clears immediately and stays empty after the in-flight DB read / network call completes (zero resurrection, zero timestamp write).
     • Invoke `clearSegmentsCache()` immediately followed by a fresh `syncStarredSegments()` / `refreshSegments()` and verify the earlier queued clear coroutine never wipes the newer sync's segments; verify `SegmentsRepository.resetForTesting(null)` cancels the replaced instance's `repositoryScope` (`isActive == false`) without leaking coroutines across tests. Tag `@Tst("TST-EXP-057.4")`.

---

### TST-EXP-058: **Synchronized Dropbox OAuth Token Refresh, Credential Persistence & `DbxOAuthException` Classification Suite (`ATT-10626`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Requirement(s)**: `REQ-EXP-058` (`REQ-EXP-058.1`–`REQ-EXP-058.4`)
- **Component**: `DropboxUploader.java`, `DropboxUploaderTest.kt`, `DropboxUploaderRawSensorTest.kt`, `DropboxSyncTimestampTest.kt`
- **Jira**: `ATT-10626`
- **Verification Evidence**: `35/35` targeted Tier-1 Android unit & contract tests PASS across `6` suites (`DropboxUploaderTest` `14/14`, `DropboxUploaderRawSensorTest` `4/4`, `DropboxSyncTimestampTest` `4/4`, `DropboxCredentialSafetyTest` `5/5`, `ExportWorkerTest` `5/5`, `InterfaceSignatureDriftContractTest` `3/3`; `0` fail/err/skip; `0` compiler warnings on modified files) + `auto_gate.py` SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10626/`).
- **Test Description**:
  1. *Concurrent Multi-Thread Refresh Serialization (`TST-EXP-058.1`, `DropboxUploaderTest.kt`)*: Launch `6` concurrent `DropboxUploader.doExport()` worker threads synchronized at a `CountDownLatch` start barrier against an expired short-lived `DbxCredential` with a valid refresh token and a shared thread-safe in-memory credential backing store; assert token refresh executes strictly once (`refreshCount == 1`), all `6` workers succeed using the refreshed access token without racing, and file upload I/O runs concurrently after the refresh lock is released. Tag `@Tst("TST-EXP-058.1")`.
  2. *Refreshed Credential Persistence (`TST-EXP-058.2`, `DropboxUploaderTest.kt`)*: Verify `TrainingApplication.storeDropboxCredential()` is invoked with the updated token and expiry when proactive pre-upload refresh succeeds and when `DbxClientV2` lazily refreshes the credential during upload; verify `storeDropboxCredential()` is not called when a non-expiring or still-fresh token does not refresh, when Dropbox is disconnected mid-refresh (aborting upload without resurrection), when the user switches accounts mid-proactive or mid-lazy refresh (`refreshToken` mismatch), or when `candidateExp` is null / older than stored `expiresAt`. Tag `@Tst("TST-EXP-058.2")`.
  3. *Transient vs Permanent `DbxOAuthException` Classification (`TST-EXP-058.3`, `DropboxUploaderTest.kt`)*: Verify `DbxOAuthException` carrying transient/unknown OAuth errors (`DbxOAuthError.UNKNOWN`, or `null` `DbxOAuthError`) returns `success = false` and `shallRetry = true` during both proactive refresh and upload, while permanent revocation/non-refreshable errors (`DbxOAuthError.INVALID_GRANT`, `DbxOAuthError.UNSUPPORTED_GRANT_TYPE`, and `DbxOAuthError.INVALID_REQUEST` lacking a refresh token) return `success = false` and `shallRetry = false`. Tag `@Tst("TST-EXP-058.3")`.
  4. *Non-Null Diagnostic Error Formatting (`TST-EXP-058.4`, `DropboxUploaderTest.kt`)*: Verify `DbxOAuthException` with `errorDescription == null` (`getMessage() == null`) and generic `DbxException` / `IOException` with null/blank messages return non-null, non-blank `ExportResult.answer()` strings containing the exception simple class name and `DbxOAuthError.getError()` code (and description/requestId when present), never emitting `"DropboxException: null"`. Tag `@Tst("TST-EXP-058.4")`.

---

### TST-EXP-059: **Single Finalized Raw Metadata Header, Negotiated Hz, Tri-Sidecar Sport IDs & Legacy Compatibility Suite (`ATT-10625`, `ATT-10753`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Requirement(s)**: `REQ-EXP-059` (`REQ-EXP-059.1`–`REQ-EXP-059.5`)
- **Component**: `PolarRawMetadata.kt`, `PolarRawTelemetryRecorder.kt`, `PolarRawSidecarRecovery.kt`, `PolarRawTelemetryReader.kt`, `PhoneRawMetadata.kt`, `SmartphoneRawTelemetryRecorder.kt`, `PhoneRawSidecarRecovery.kt`, `PhoneRawTelemetryReader.kt`, `RadarRawTelemetryRecorder.kt`, `RawSensorSidecarFiles.kt`, `PostTrimMetadataRecomputer.kt`, `TrackerService.java`
- **Jira**: `ATT-10625`, `ATT-10753`
- **Verification Evidence**: `224/224` targeted `:app:testPlayDebugUnitTest --rerun` unit & contract tests PASS across `15` suites (`RadarRawTelemetryRecorderTest` `12/12`, `SmartphoneRawTelemetryRecorderTest` `15/15`, `RawSensorSidecarFilesTest` `3/3`, `RawTelemetryRecorderConcurrencyTest` `7/7`, `RadarRawSidecarRecoveryTest` `3/3`, `PhoneRawSidecarRecoveryTest` `4/4`, `PhoneRawTelemetryReaderTest` `5/5`, `PolarRawTelemetryRecorderTest` `19/19`, `PolarRawTelemetryPrunerTest` `8/8`, `OfflineTelemetryReplayHarnessTest` `46/46`, `TrackerServiceFinalizationTest` `48/48`, `WorkoutPostProcessingCoordinatorTest` `13/13`, `PostWorkoutFinalizerTest` `22/22`, `ArchitectureConformanceContractTest` `16/16`, `DetailedDesignParityContractTest` `3/3`; `0` fail, `0` error, `0` skip); `docs/engineering/test_evidence/tickets/ATT-10753/`.
- **Test Description**:
  1. *Single Finalized Polar Header & Zero Mid-Body Metadata Lines (`TST-EXP-059.1`, `PolarRawTelemetryRecorderTest.kt`)*: Simulate a multi-device Polar session (Verity Sense + H10) where streams start at `0 Hz`, negotiate `52 Hz` ACC/GYRO and `200 Hz` ACC asynchronously after initial frames drain, and receive late firmware/sport updates before `stop()`. Decompress the finalized `.polar_raw.csv.gz` line-by-line and assert line 1 is the sole `# metadata:` JSON line with final negotiated top-level & per-device `accRateHz`/`gyroRateHz`, line 2 is `CSV_HEADER_V2`, and zero `# metadata:` lines exist in the remaining CSV body (also verified across `.tmp` crash recovery via `PolarRawSidecarRecovery.recoverAbandonedTmpToFinal()`). Tag `@Tst("TST-EXP-059.1")`.
  2. *Bounded-Memory Streaming Rewrite (`TST-EXP-059.2`, `PolarRawTelemetryRecorderTest.kt`, `SmartphoneRawTelemetryRecorderTest.kt`, `RadarRawTelemetryRecorderTest.kt`)*: Stream a large multi-thousand-row session with post-open metadata updates through `PolarRawTelemetryRecorder`, `SmartphoneRawTelemetryRecorder`, and `RadarRawTelemetryRecorder`, verifying all CSV rows are preserved losslessly in exact order with a single finalized line-1 header and zero leftover `.finalize.tmp` / `.recovered.tmp` / `.tmp` staging artifacts. Tag `@Tst("TST-EXP-059.2")`.
  3. *Preserved `sportId` + `bSportType` & `sportDbId` Across All Three Sidecars (`TST-EXP-059.3`, `PolarRawTelemetryRecorderTest.kt`, `PolarRawTelemetryReaderTest.kt`, `SmartphoneRawTelemetryRecorderTest.kt`, `PhoneRawTelemetryReaderTest.kt`, `RadarRawTelemetryRecorderTest.kt`, `TrackerServiceFinalizationTest.kt`)*: Verify `.polar_raw.csv.gz`, `.phone_raw.csv.gz`, and `.radar_raw.csv.gz` metadata JSONs serialize the resolved workout `"sportId"` (and `"bSportType"` / `"sportDbId"` on Polar and phone sidecars), including mid-workout (`1 -> 9`), `TrackerService.endWorkout()`, and post-trim finalized sport updates reflected on line 1. Tag `@Tst("TST-EXP-059.3")`.
  4. *Backwards-Compatible Legacy Multi-Header & Missing-Field Parsing (`TST-EXP-059.4`, `PolarRawTelemetryReaderTest.kt`, `PhoneRawTelemetryReaderTest.kt`)*: Parse legacy multi-header `.polar_raw.csv.gz` and `.phone_raw.csv.gz` archives lacking `"bSportType"` and `"sportDbId"`, verifying clean parsing with zero exceptions, `sportId` preserved, `bSportType == ""` and `sportDbId == null` defaults, and latest valid `# metadata:` honored. Tag `@Tst("TST-EXP-059.4")`.
  5. *Teardown Non-Reversion & No Spurious `STATE` Reset (`TST-EXP-059.5`, `SmartphoneRawTelemetryRecorderTest.kt`, `RadarRawTelemetryRecorderTest.kt`, `TrackerServiceFinalizationTest.kt`)*: Verify stop/teardown, detached/stopped carriage updates, `sportId <= 0` calls, and post-stop `enqueueSportMetadataSync` / null-snapshot `endWorkout` paths neither emit a spurious teardown `STATE` row nor revert `sportId` from `9` back to `3` or `1`. Tag `@Tst("TST-EXP-059.5")`.

---

### TST-MIG-068: **Streaming Legacy TCX Missing `<Lap><Track>` Header Repair & Strava Bulk Import Verification Suite (`ATT-10640`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Requirement(s)**: `REQ-MIG-068` (`REQ-MIG-068.1`–`REQ-MIG-068.4`)
- **Component**: `LegacyTcxLapRepairInputStream.kt`, `TcxParser.kt`, `TcxWorkoutParser.kt`, `TcxCourseParser.kt`, `StravaBulkExportImporter.kt`, `TCXFileWriter.kt`
- **Test Code**: `TcxParserTest.kt`, `TcxCourseParserTest.kt`, `TcxWorkoutParserTest.kt`, `StravaBulkExportImporterTest.kt`, `TCXFileWriterLapTest.kt`, `TcxLeadingWhitespaceSanitizationTest.kt`, `TrackpointXmlParserTest.kt`, `TCXRoundTripTest.kt`, `ArchitectureConformanceContractTest.kt`
- **Jira**: `ATT-10640`
- **Verification Evidence**: `114/114` targeted unit & contract tests PASS across `33` suites (`TcxParserTest` `8/8`, `TcxWorkoutParserTest` `8/8`, `TcxCourseParserTest` `6/6`, `StravaBulkExportImporterTest` `7/7`, `TCXFileWriterLapTest` `5/5`, `TcxLeadingWhitespaceSanitizationTest` `5/5`, `TrackpointXmlParserTest` `4/4`, `TCXRoundTripTest` `3/3`, `ArchitectureConformanceContractTest` `16/16`, plus `24` adjacent `*Tcx*`/`*StravaBulk*` suites; `0` fail, `0` err, `0` skip); `:app:detekt` PASS (`0` findings); `0` compiler warnings on modified files; `INSTALL_REQUIRED=false`; SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10640/`.
- **Test Description**:
  1. *Legacy Single-Lap & Multi-Lap Header Repair (`TST-MIG-068.1`, `TcxParserTest.kt`)*: Parse legacy aTrainingTracker TCX streams where `<Activity><Id>...</Id>` is immediately followed by `<Trackpoint>` and closed by `</Track></Lap>` (single-lap, multi-lap with valid lap 1+, missing/blank `<Id>`, `<Id>` containing XML special chars `&<>"'`, XML comments/CDATA/whitespace/namespace prefixes before `<Trackpoint>`, `<Trackpoints>` non-match, and multi-`<Activity>` stream); verify zero `XmlPullParserException`, synthesized lap 0 `startTime`, preserved trailing `<Notes>`, `<Creator>`, `<Author>`, and `<att:ActivityExtension>`, and bounded O(1) memory on a large 50,000-trackpoint legacy stream. Tag `@Tst("TST-MIG-068.1")`.
  2. *Valid TCX & Course Non-Interference (`TST-MIG-068.2`, `TcxParserTest.kt`, `TcxCourseParserTest.kt`)*: Parse standard valid `<Lap><Track>` workouts and `<Courses><Course>` streams; verify identical lap/course counts, trackpoints, course points, and notes without spurious tag injection. Tag `@Tst("TST-MIG-068.2")`.
  3. *`TcxWorkoutParser` Telemetry, Sanitized Active Time & Strava Bulk `.tcx.gz` Import (`TST-MIG-068.3`, `TcxWorkoutParserTest.kt`, `StravaBulkExportImporterTest.kt`)*: Parse single-lap and multi-lap legacy TCX streams via `TcxWorkoutParser` and import a Strava bulk export `.zip` containing legacy `.tcx.gz` entries via `StravaBulkExportImporter.importArchive`; verify `inLap == true` telemetry ingestion (position, altitude, distance, HR, cadence, power), `WorkoutTimestampSanitizer` active-time computation when `<TotalTimeSeconds>` is absent, and `failedCount == 0` / `importedCount > 0`. Tag `@Tst("TST-MIG-068.3")`.
  4. *`TCXFileWriter` Lap-0 Opening Tags Regression (`TST-MIG-068.4`, `TCXFileWriterLapTest.kt`)*: Export a workout whose `WorkoutSamples` rows start at `lap_nr = 0` via `TCXFileWriter`; verify generated XML emits `<Lap StartTime="...">` and `<Track>` before `<Trackpoint>` and closes cleanly with `</Track>` and `</Lap>`. Tag `@Tst("TST-MIG-068.4")`.

---

### TST-MIG-069: **`.attbackup` App-Owned Database Allowlist, Legacy Third-Party SDK Discard & Fail-Closed Security Verification Suite (`ATT-10678`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Requirement(s)**: `REQ-MIG-069` (`REQ-MIG-069.1`–`REQ-MIG-069.3`)
- **Component**: `DatabaseSchemaRegistry.kt`, `BackupManager.kt`, `MigrationEngine.kt`
- **Test Code**: `BackupAndRestoreSdkDbFilteringTest.kt`, `BackupManagerWalAndIntegrityTest.kt`, `DatabaseSchemaRegistryParityContractTest.kt`, `FullRestoreValidationSecurityTest.kt`, `RestoreJournalAndSecurityHardeningTest.kt`, `BackupManagerTest.kt`, `BackupMigrationCycleTest.kt`
- **Jira**: `ATT-10678`
- **Verification Evidence**: `98/98` Tier-1 targeted unit & contract tests PASS across `23` suites (`BackupAndRestoreSdkDbFilteringTest` `4/4`, `BackupManagerWalAndIntegrityTest` `4/4`, `BackupManagerTest` `7/7`, `BackupManagerCredentialExclusionTest` `2/2`, `DatabaseSchemaRegistryParityContractTest` `2/2`, `DatabaseSchemaRegistryHrvTest` `3/3`, `BackupMigrationCycleTest` `8/8`, `FullRestoreValidationSecurityTest` `8/8`, `RestoreJournalAndSecurityHardeningTest` `4/4`, `MigrationEngineClimbsRestoreTest` `2/2`, `MigrationEngineCredentialSanitizationTest` `2/2`, `MigrationEngineLockSpaceRollbackTest` `5/5`, `MigrationEnginePostRestorePrefsPreservationTest` `4/4`, `PeriodReactiveProjectionTest` `7/7`, `ExceptionHandlingHygieneTest` `8/8`, `ArchitectureConformanceContractTest` `16/16`, `DetailedDesignParityContractTest` `3/3`, plus `6` adjacent suites; `0` fail, `0` err, `0` skip); `0` compiler warnings on modified files; `check_static_analysis_baselines.py --require-pmd` PASS; SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10678/`.
- **Test Description**:
  1. *Backup Creation App-Owned Allowlist & SDK Sidecar Exclusion (`TST-MIG-069.1`, `BackupAndRestoreSdkDbFilteringTest.kt`, `BackupManagerWalAndIntegrityTest.kt`)*: Seed `dataDir/databases/` with registered app DBs (`WorkoutSummaries.db`, `Climbs.db`, `ElevationCache.db`) alongside third-party SDK files (`google_app_measurement_local.db`, `google_app_measurement_local.db-wal`, `google_app_measurement_local.db-shm`, `ue3.db`, `ue3.db-journal`, `androidx.work.workdb`, `androidx.work.workdb-wal`, `com.google.android.datatransport.events`, `com.google.android.datatransport.events-wal`) and an unknown `stray_unknown.db`. Execute `BackupManager.createBackup()`, `snapshotDatabasesViaFallback()` (API 26–29 path), and `calculateTotalDatabaseSize()`; assert all registered app DBs (with preserved uncheckpointed WAL rows) are bundled while zero third-party SDK DBs, SDK sidecars, or unknown DBs are included or counted. Tag `@Tst("TST-MIG-069.1")`.
  2. *Legacy `.attbackup` Restore with Third-Party SDK DBs & Sidecars (`TST-MIG-069.2`, `BackupAndRestoreSdkDbFilteringTest.kt`)*: Build authentic legacy `.attbackup` archives containing valid `WorkoutSummaries.db` (plus secondary app DBs) alongside `databases/google_app_measurement_local.db`, `databases/google_app_measurement_local.db-wal`, `databases/google_app_measurement_local.db-shm`, `databases/google_app_measurement_local.db-journal`, `databases/ue3.db`, `databases/ue3.db-wal`, `databases/androidx.work.workdb-wal`, and `databases/com.google.android.datatransport.events-wal` (including a corrupt/unreadable legacy SDK DB case). Verify `MigrationEngine.validateBackupArchive()` returns `ValidationResult.Valid` without mutating the staging dir, and `MigrationEngine.performFullRestore()` succeeds, restores all app DBs cleanly, and purges every SDK DB and sidecar before atomic swap so live `databases/` contains zero SDK artifacts. Tag `@Tst("TST-MIG-069.2")`.
  3. *Fail-Closed Rejection of Unknown DBs, SDK-Only Archives & Forward-Version App DBs (`TST-MIG-069.3`, `BackupAndRestoreSdkDbFilteringTest.kt`, `DatabaseSchemaRegistryParityContractTest.kt`, `RestoreJournalAndSecurityHardeningTest.kt`)*: Assert `DatabaseSchemaRegistry.isVersionSupported()` returns `false` for `google_app_measurement_local.db`, `ue3.db`, `malicious.db`, negative versions, and `DB_VERSION + 1`, while `getSupportedDatabases()` remains strictly equal to `discoveredDbNames + "TrackingViews.db"`; assert `MigrationEngine.validateBackupArchive()` and `performFullRestore()` reject fail-closed (leaving live `databases/` untouched) when an archive contains `malicious.db`, contains only SDK DBs without `WorkoutSummaries.db`, or contains `WorkoutSummaries.db` with `user_version > DB_VERSION`. Tag `@Tst("TST-MIG-069.3")`.

---

### TST-MIG-070: **Incremental, Newest-First & Foreground-Triggered Cloud Auto-Import (Live Sync) Verification Suite (`ATT-10859`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Requirement(s)**: `REQ-MIG-070` (`REQ-MIG-070.1`–`REQ-MIG-070.5`)
- **Component**: `AutoImportManager.kt`, `AutoImportSyncStateStore.kt`, `AutoImportForegroundObserver.kt`, `CloudWorkoutSourceScanner.kt`, `GoogleDriveClient.kt`, `GoogleDriveQueryBuilder.kt`, `TrainingApplication.java`
- **Test Code**: `GoogleDriveClientRecursiveListingTest.kt`, `AutoImportSyncStateStoreTest.kt`, `AutoImportIncrementalSyncTest.kt`, `AutoImportForegroundObserverTest.kt`, `AutoImportManagerTest.kt`, `AutoImportContractTest.kt`, `LegacyImportEngineCloudRecoveryTest.kt`, `ArchitectureConformanceContractTest.kt`
- **Jira**: `ATT-10859`
- **Test Description**:
  1. *Google Drive Incremental `modifiedTime` Watermark & Folder-Preserving Query (`TST-MIG-070.1`, `GoogleDriveClientRecursiveListingTest.kt`, `AutoImportIncrementalSyncTest.kt`)*: Verify `GoogleDriveQueryBuilder.buildChildrenQuery(folderId, modifiedAfterIso)` emits `(mimeType = 'application/vnd.google-apps.folder' or modifiedTime > '<iso>')`, requests `fields=nextPageToken,files(id,name,size,mimeType,modifiedTime)` and `orderBy=modifiedTime desc`, traverses nested subfolders whose own `modifiedTime` predates the watermark, falls back to full scan when no watermark exists, applies `10 min` safety overlap on steady-state scans, and withholds watermark advancement whenever any folder scan is incomplete or a download/import fails. Tag `@Tst("TST-MIG-070.1")`.
  2. *Dropbox Per-Path `listFolderContinue` Cursor, `DeletedMetadata` Filtering & `reset` Fallback (`TST-MIG-070.2`, `AutoImportIncrementalSyncTest.kt`)*: Verify initial sync calls `listFolderBuilder(path).withRecursive(true).start()` and persists per-path cursors only after zero-failure processing; steady-state sync calls `listFolderContinue(savedCursor)`, ignores `DeletedMetadata`/`FolderMetadata`, handles `ListFolderContinueErrorException` (`reset`) by clearing the cursor and falling back cleanly to full `listFolder`, and withholds cursor commit when a download/import fails. Tag `@Tst("TST-MIG-070.2")`.
  3. *Persisted Processed Ledger, Cross-Format/ZIP Zero-Re-Download, Remote Update Re-Evaluation & Invalidation (`TST-MIG-070.3`, `AutoImportSyncStateStoreTest.kt`, `AutoImportIncrementalSyncTest.kt`)*: Verify `(source, remoteFileId) -> versionToken` skips unchanged cross-format `TRACKED`-vs-`.fit` files and `.zip` archives on subsequent syncs with `0` downloads (AC-1), re-downloads and re-evaluates entries whose `modifiedTime` (Drive) or `rev` (Dropbox) changes (AC-4), does not record failed downloads/imports, enforces bounded `5,000`-entry retention and atomic persistence across restarts, and clears source ledger + watermark/cursor on Google Drive disconnect, Dropbox disconnect, account switch, or `setAutoImportFormat` change. Tag `@Tst("TST-MIG-070.3")`.
  4. *Newest-First Live Sync Ordering vs Oldest-First Bulk Import Preservation (`TST-MIG-070.4`, `AutoImportIncrementalSyncTest.kt`, `LegacyImportEngineCloudRecoveryTest.kt`)*: Verify `CloudWorkoutSourceScanner.deduplicateAndSortNewestFirst()` and `AutoImportManager.syncIncremental()` download and import newest entries first (`modifiedTimeMillis` desc, tie-breaking filename desc) across both Google Drive and Dropbox, while `CloudWorkoutSourceScanner.deduplicateAndSort()` and `LegacyImportEngine` Bulk Import strictly preserve ascending oldest-first ordering and cross-format merge (AC-2). Tag `@Tst("TST-MIG-070.4")`.
  5. *Foreground-Resume `ON_START` Trigger, 15-Minute Cooldown & Single-Flight Serialization (`TST-MIG-070.5`, `AutoImportForegroundObserverTest.kt`, `AutoImportManagerTest.kt`)*: Verify `AutoImportForegroundObserver` fires `triggerSyncIfNeeded` on `Lifecycle.Event.ON_START` when enabled/connected and `> 15 min` elapsed, suppresses repeat triggers within `COOLDOWN_MILLIS` (AC-5), does not schedule periodic `WorkManager` jobs, stays safe when `Build.VERSION.SDK_INT == 0`, and serializes overlapping manual + foreground `syncIncremental` invocations without `auto_import_temp` races. Tag `@Tst("TST-MIG-070.5")`.

---

### TST-MIG-071: **Guided Strava Bulk Export Request Sheet & Browser-Only Launcher Verification Suite (`ATT-10637`, `ATT-10904`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Requirement(s)**: `REQ-MIG-071` (`REQ-MIG-071.1`–`REQ-MIG-071.5`)
- **Component**: `ImportBackupTabsScreen.kt`, `StravaBulkExportGuideBottomSheet.kt`, `StravaBulkExportBrowserLauncher.kt`, `AndroidManifest.xml`, `strings_migration.xml`
- **Test Code**: `StravaBulkExportGuideUiAndLauncherTest.kt`, `ImportFormatCardsContractTest.kt`, `ImportBackupTabsUiContractTest.kt`, `ImportBackupTabsSealedStateComposeTest.kt`, `TranslationParityTest.kt`, `ManifestAndBuildConfigContractTest.kt`, `ArchitectureConformanceContractTest.kt`
- **Jira**: `ATT-10637`, `ATT-10904`
- **Test Description**:
  1. *Import Card Secondary Action & Busy-State Availability (`TST-MIG-071.1`, `StravaBulkExportGuideUiAndLauncherTest.kt`)*: Render `ImportTabContent` via Robolectric Compose UI test; assert `StravaArchiveImportCard` displays both *Select Strava Archive (ZIP)* and the secondary guidance button, tapping the guidance button opens `StravaBulkExportGuideBottomSheet`, and the guidance action remains enabled while `isBusy == true` without unmounting the underlying screen. Tag `@Tst("TST-MIG-071.1")`.
  2. *Guidance Sheet Content, Non-Deletion Note & CTA Callbacks (`TST-MIG-071.2`, `StravaBulkExportGuideUiAndLauncherTest.kt`)*: Assert the opened `AppModalBottomSheet` renders all 3 numbered steps referencing `strava.com/account` and *Download or Delete Your Account → Get Started → Request Your Archive*, the explicit non-deletion reassurance notice, the *Open Strava in Browser* Primary CTA invoking the browser launch callback, and the *Close* Secondary CTA dismissing cleanly. Tag `@Tst("TST-MIG-071.2")`.
  3. *Browser-Only Intent Construction Excluding `com.strava` (`TST-MIG-071.3`, `StravaBulkExportGuideUiAndLauncherTest.kt`)*: With a Robolectric `PackageManager` containing both `com.strava` and a web browser (`com.android.chrome` / Custom Tabs provider), verify `StravaBulkExportBrowserLauncher` resolves a non-Strava browser package, targets `https://www.strava.com/account` (never `/settings/account`), never sets package `com.strava`, and falls back to browser selector intent when no explicit browser package is returned. Tag `@Tst("TST-MIG-071.3")`.
  4. *Crash-Safe `ActivityNotFoundException` & `SecurityException` Fallback Toast (`TST-MIG-071.4`, `StravaBulkExportGuideUiAndLauncherTest.kt`)*: Simulate `ActivityNotFoundException` and `SecurityException` on all browser launch attempts; verify zero uncaught exceptions and verify `ShadowToast` shows the localized fallback Toast message (`import_strava_archive_guide_no_browser_toast` referencing `https://www.strava.com/account`). Tag `@Tst("TST-MIG-071.4")`.
  5. *9-Locale Parity, Rule 8.5 `en`/`de` Visual Inspection & Live Emulator Verification (`TST-MIG-071.5`, `StravaBulkExportGuideUiAndLauncherTest.kt`, `TranslationParityTest.kt`)*: Assert all new string keys exist and are non-blank without inline emojis across all 9 locales (`en, de, es, fr, it, ja, nl, pl, pt`), verify `step1` and `no_browser_toast` across all 9 locales reference `strava.com/account` and not `strava.com/settings/account`, and pass `TranslationParityTest`. Tag `@Tst("TST-MIG-071.5")`.

---

### TST-MIG-072: **Separated Multi-GB `.attbackup` Extraction Ceilings, Dynamic Storage Headroom & Zip-Bomb Defense Verification Suite (`ATT-10677`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit, Integration
- **Requirement(s)**: `REQ-MIG-072` (`REQ-MIG-072.1`–`REQ-MIG-072.3`)
- **Component**: `SecureZipExtractor.kt`, `MigrationEngine.kt`, `ImportEngine.kt`, `CloudWorkoutSourceScanner.kt`
- **Test Code**: `SecureZipExtractorBackupLimitsTest.kt`, `BackupImportSecurityTest.kt`, `RestoreJournalAndSecurityHardeningTest.kt`, `BackupStagingReuseTest.kt`, `BackupAndRestoreSdkDbFilteringTest.kt`, `FullRestoreValidationSecurityTest.kt`, `MigrationEngineLockSpaceRollbackTest.kt`
- **Jira**: `ATT-10677`
- **Verification Evidence**: `174/174` Tier-1 targeted & contract `:app:testPlayDebugUnitTest --rerun` PASS across `32` suites (`SecureZipExtractorBackupLimitsTest` `3/3` tagged `@Tst("TST-MIG-072.1")`..`.3`, `BackupImportSecurityTest` `15/15`, `RestoreJournalAndSecurityHardeningTest` `4/4`, `BackupStagingReuseTest` `4/4`, `BackupAndRestoreSdkDbFilteringTest` `4/4`, `FullRestoreValidationSecurityTest` `8/8`, `MigrationEngineLockSpaceRollbackTest` `5/5`, `MigrationEngine*Test` `8/8`, `BackupRestoreSecurityAndResilienceTest` `5/5`, `BackupMigrationCycleTest` `8/8`, `AutoImport*Test` `32/32`, `LegacyImportEngine*Test` `59/59`, `ArchitectureConformanceContractTest` `16/16`, `DetailedDesignParityContractTest` `3/3`; `0` fail, `0` err, `0` skip); `0` compiler warnings on modified files; `INSTALL_REQUIRED=false`; SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10677/`.
- **Test Description**:
  1. *Separated `.attbackup` vs Workout `.zip` Ceilings & Pixel 10 Multi-GB Budget Verification (`TST-MIG-072.1`, `SecureZipExtractorBackupLimitsTest.kt`, `BackupImportSecurityTest.kt`)*: Assert `MAX_BACKUP_SINGLE_FILE_BYTES == 4 GiB`, `MAX_BACKUP_TOTAL_UNCOMPRESSED_BYTES == 8 GiB`, `MAX_SINGLE_FILE_BYTES == 512 MiB`, and `MAX_TOTAL_UNCOMPRESSED_BYTES == 1 GiB`; verify production `resolveBackupLimits()` + `validateStreamingLimits()` accept the exact observed Pixel 10 `.attbackup` dimensions (`1,258,962,944` B `WorkoutSamples.db` single entry, `1,314,237,286` B total uncompressed, `318,923,449` B compressed, `~4.12:1` ratio) while production `resolveWorkoutLimits()` + `validateStreamingLimits()` reject the identical `> 512 MiB` / `> 1 GiB` payload with `SecurityException`; verify real `extractBackupArchive()` cleanly extracts a synthetic `~12 MiB` `~4:1` archive above `MIN_BYTES_FOR_RATIO_CHECK` (`10 MiB`) without allocating multi-GB heap. Tag `@Tst("TST-MIG-072.1")`.
  2. *Dynamic Usable-Storage Headroom Cap & Staging Purge (`TST-MIG-072.2`, `SecureZipExtractorBackupLimitsTest.kt`, `MigrationEngineLockSpaceRollbackTest.kt`)*: Inject constrained `SecureZipExtractor.usableSpaceProvider` values (e.g., `1 GiB` free for a `1.26 GiB` payload and small-budget real ZIP I/O) and assert `resolveBackupLimits()` / `extractBackupArchive()` cap the effective uncompressed budget to `usableSpace - min(64 MiB, usableSpace / 10)`, throw `SecurityException`, and recursively purge `destDir` before disk exhaustion; verify `usableSpace <= 0L` safely falls back to the static ceiling and `MigrationEngineLockSpaceRollbackTest` 2-call space contract remains green. Tag `@Tst("TST-MIG-072.2")`.
  3. *Preserved Zip-Bomb, Raised-Ceiling, Entry-Count, Zip-Slip, Whitelist, Symlink & Duplicate Invariants (`TST-MIG-072.3`, `SecureZipExtractorBackupLimitsTest.kt`, `BackupImportSecurityTest.kt`, `RestoreJournalAndSecurityHardeningTest.kt`, `BackupStagingReuseTest.kt`)*: Verify `extractBackupArchive()` rejects `4 GiB + 1 B` single file, `8 GiB + 1 B` total uncompressed, custom single/total byte caps on real ZIPs, `11 MiB` `~1000:1` Zip-Bomb (`> 100.0:1`), `> 10,000` entries, Zip-Slip traversal, non-whitelisted directories, symlinks, and duplicate regular files with `SecurityException` + full `destDir` deletion, while keeping `BackupStagingReuseTest` single-unzip `verify(exactly = 1)` green. Tag `@Tst("TST-MIG-072.3")`.

---

### TST-MIG-073: **TCX/GPX/FIT Initial Distance Offset Zero-Basing & Idempotent Local DB Backfill Verification Suite (`ATT-10735`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Requirement(s)**: `REQ-MIG-073` (`REQ-MIG-073.1`–`REQ-MIG-073.4`)
- **Component**: `WorkoutDistanceNormalizer.kt`, `TcxWorkoutParser.kt`, `GpxWorkoutParser.kt`, `FitWorkoutParser.kt`, `GpxTrackpointParser.kt`, `WorkoutTimestampSanitizer.kt`, `LegacyImportEngine.kt`, `WorkoutSensorMergeRepository.kt`, `DistanceOffsetBackfillHelper.kt`, `DatabaseBackfillManager.kt`, `WorkoutMmpRepositoryHelper.kt`, `MigrationEngine.kt`, `ImportEngine.kt`
- **Test Code**: `WorkoutDistanceNormalizerTest.kt`, `TcxWorkoutParserTest.kt`, `GpxWorkoutParserTest.kt`, `FitWorkoutParserTest.kt`, `StravaBulkExportImporterTest.kt`, `DistanceOffsetBackfillHelperTest.kt`, `DatabaseBackfillManagerTest.kt`, `BackupMigrationCycleTest.kt`
- **Jira**: `ATT-10735`
- **Test Description**:
  1. *Shared Pure-JVM Zero-Basing, Genuine First-Sample Step & Zero-Origin Invariance (`TST-MIG-073.1`, `WorkoutDistanceNormalizerTest.kt`)*: Verify `WorkoutDistanceNormalizer` subtracts a non-zero initial offset (`203,467.2 m -> 210,809.5 m` => `0.0 m -> 7,342.3 m`), clamps any backward dip to `>= 0.0 m`, preserves exact `0.0 m`-origin tracks and lap-only empty-distance tracks as strict no-ops, preserves a genuine `< 50.0 m` (e.g., `3.2 m`) first non-null step following a null `t = 0` trackpoint while zero-basing a `>= 50.0 m` post-null offset, and handles `15,780.0 m -> 15,780.0 m` 2-second stubs cleanly to `0.0 m`. Tag `@Tst("TST-MIG-073.1")`.
  2. *Cross-Format TCX/GPX/FIT Import, Multi-Lap Monotonic Partition & End-to-End Persistence (`TST-MIG-073.2`, `TcxWorkoutParserTest.kt`, `GpxWorkoutParserTest.kt`, `FitWorkoutParserTest.kt`, `StravaBulkExportImporterTest.kt`)*: Verify `TcxWorkoutParser`, `GpxWorkoutParser` (both explicit `<distance>`/`<gpxdata:distance>` and cold-start dropped prefix), `FitWorkoutParser`, and `StravaBulkExportImporter` / `LegacyImportEngine` zero-base `Laufen@home #2` (`203,467.2 -> 210,809.5 m`, `<Lap><DistanceMeters>210810</DistanceMeters>`) to `distanceTotal_m == 7342.3`, `speedAverage_mps == 7342.3 / timeActive_s`, matching `ExtremumValues` `SPEED_mps` `AVG`, anchor-preserving `distanceStream` starting at `0.0 m` and ending at `7,342.3 m`, monotonic multi-lap TCX/FIT lap boundaries (`21,110 m -> 25,000 m -> 29,590 m` => `lap0 = 3,890 m`, `lap1 = 4,590 m`, `total = 8,480 m`), and zero regression on normal `0.0 m`-origin files. Tag `@Tst("TST-MIG-073.2")`.
  3. *Robolectric SQLite Idempotent Historical DB Backfill, Crash Safety & Post-Restore Re-Trigger (`TST-MIG-073.3`, `DistanceOffsetBackfillHelperTest.kt`, `DatabaseBackfillManagerTest.kt`, `BackupMigrationCycleTest.kt`)*: Seed real Robolectric SQLite `WorkoutSummaries.db`, `WorkoutSamples.db`, and `Laps.db` with `Laufen@home #2` (`203.47 km -> 210.81 km`), a multi-lap TCX ride (`21.11 km -> 29.59 km`, both with and without `LAP_NR` column), a summary-only legacy row, and a device-attributed `DISTANCE_m (GPS)` column alongside `DISTANCE_m_LAP` and `LINE_DISTANCE_m`; verify `DistanceOffsetBackfillHelper` repairs `WorkoutSummaries` (`distanceTotal_m`, `speedAverage_mps`, `distanceStream` starting at `0.0 m`), `ExtremumValues` (`SPEED_mps` `AVG` & existing `PACE_spm` `AVG`), `Laps`, and qualifying `WorkoutSamples` columns (`DISTANCE_m` & `DISTANCE_m (...)` using each column's own offset while leaving `DISTANCE_m_LAP` and `LINE_DISTANCE_m` untouched), verify simulated mid-crash recovery (post-`Laps.db` pre-`WorkoutSamples.db` on `LAP_NR`-absent multi-lap where `true_lap0 > offsetM`, and post-`Laps.db` pre-`WorkoutSummaries.db` on summary-only fallback) converges idempotently with zero double-subtraction, writes `distance_offset_backfill_v1.done`, executes as a strict `0`-mutation no-op on re-run, and re-triggers cleanly after `MigrationEngine` full restore and `ImportEngine` incremental merge. Tag `@Tst("TST-MIG-073.3")`.
  4. *Non-Destructive Zero-Distance Stub & Live-Workout / Stride-5 Protection (`TST-MIG-073.4`, `DistanceOffsetBackfillHelperTest.kt`)*: Verify 2-second stubs (`15,780 m -> 15,780 m`, `_id=8435` fixture) remain present in `WorkoutSummaries`, `Laps`, and `WorkoutSamples` with `distanceTotal_m = 0.0`, `speedAverage_mps = 0.0`, and `DISTANCE_m = 0.0` (zero deletions), while healthy live workouts starting at `0.0 m` or a `12.0 m` initial GPS step and healthy previously imported workouts whose legacy stride-5 `distanceStream[0]` is `65.0 m` (while `WorkoutSamples.DISTANCE_m[0] == 0.0`) remain 100% untouched. Tag `@Tst("TST-MIG-073.4")`.

---

### TST-EXP-060: **Typed Export Details Retry, Google Drive / API 28–32 Notification Resilience & Off-Main-Thread Bounded Export Status Repository Verification Suite (`ATT-10258`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Requirement(s)**: `REQ-EXP-060` (`REQ-EXP-060.1`–`REQ-EXP-060.4`)
- **Component**: `ExportStatusGroupData.kt`, `ExportStatusGroup.kt`, `ExportStatusDataProvider.kt`, `ExportStatusRepository.kt`, `ExportNotificationManager.kt`, `ExportManager.java`, `WorkoutSummary.kt`, `WorkoutDetailTabbedContent.kt`
- **Test Code**: `ExportStatusGroupDialogTest.kt`, `ExportNotificationManagerTest.kt`, `ExportStatusRepositoryTest.kt`, `ExportStatusDataProviderTest.kt`, `ExportStatusCollapseTest.kt`, `ExportManagerTest.kt`, `NotificationIconContractTest.kt`, `RepositoryUiCleanlinessContractTest.kt`, `RepositoryEngineCleanlinessContractTest.kt`, `ArchitectureConformanceContractTest.kt`
- **Jira**: `ATT-10258`
- **Verification Evidence**: `71/71` Tier-1 targeted & contract `:app:testPlayDebugUnitTest --rerun` PASS across `11` suites (`ExportStatusGroupDialogTest` `5/5`, `ExportNotificationManagerTest` `6/6`, `ExportStatusRepositoryTest` `4/4`, `ExportManagerTest` `5/5`, `ExportWorkerTest` `5/5`, `ExportStatusDataProviderTest` `6/6`, `ExportStatusCollapseTest` `3/3`, `NotificationIconContractTest` `3/3`, `RepositoryUiCleanlinessContractTest` `9/9`, `RepositoryEngineCleanlinessContractTest` `9/9`, `ArchitectureConformanceContractTest` `16/16`; `0` fail/err/skip), `:app:compileOpensourceDebugKotlin` PASS, `:app:detekt` `0` unbaselined findings, `Rule 8.5` EN Light & DE Dark 130% Compose PNGs + live `emulator-5554` smoke (`CRASH_LOGCAT_CLEAN`), and SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10258/`.
- **Test Description**:
  1. *Typed `ExportDetail` Failure Detection, Compose Retry CTA & Scoped Multi-Type `ExportManager` Retry (`TST-EXP-060.1`, `ExportStatusGroupDialogTest.kt`, `ExportManagerTest.kt`, `ExportStatusDataProviderTest.kt`)*: Render `ExportDetailsDialog` via Robolectric `createComposeRule()` with localized `"Fehlgeschlagen"` + `exportStatus = ExportStatus.FINISHED_FAILED`; verify the localized text renders, `"Force Re-Export"` appears strictly when `onRetryFailedExports != null`, tapping invokes `onRetryFailedExports` with the failed `ExportDetail` entries and dismisses, and omitting `onRetryFailedExports` or supplying only succeeded items hides the button. Verify `ExportManager.retryFailedExports` / `retryFailedExportsAsync` deduplicates formats, enqueues genuine retries for `FILE`, `DROPBOX`, `GOOGLE_DRIVE`, `COMMUNITY(STRAVA)`, and `COMMUNITY(HEALTH_CONNECT)` off the Main Thread under `exportType`-scoped `getRetryUniqueWorkName` (preventing sibling `ExportType` queue collision while retaining `fileBaseName` tag cancellation), skips redundant `(FILE, format)` status reset when `(FILE, format)` is already `FINISHED_SUCCESS` and the derived file exists, and scopes unavailable-`WorkManager`/error fallbacks strictly to `(exportType, format)` (never `exportType = null`). Capture Light/Dark + `de-rDE-w360dp @ 130%` Compose PNGs (`Rule 8.5`). Tag `@Tst("TST-EXP-060.1")`.
  2. *Google Drive Notification Ordering, Android 9–12 `POST_NOTIFICATIONS` Gate & Layer Purity (`TST-EXP-060.2`, `ExportNotificationManagerTest.kt`, `NotificationIconContractTest.kt`, `ArchitectureConformanceContractTest.kt`)*: Verify `ExportNotificationManager` renders `ExportType.GOOGLE_DRIVE` in canonical order (`FILE`, `DROPBOX`, `GOOGLE_DRIVE`, `COMMUNITY`) in both expanded group views and active summary text; verify `isMissingPermission(sdkInt)` returns `false` across API `28..32` even when `checkSelfPermission(POST_NOTIFICATIONS)` returns `PERMISSION_DENIED`, and enforces runtime grant strictly for `sdkInt >= 33` (`TIRAMISU`); verify zero `ExportStatusDatabaseManager` references in `ExportNotificationManager.kt` (`ArchitectureConformanceContractTest`) and strictly `1×` `ic_stat_notify_logo`. Tag `@Tst("TST-EXP-060.2")`.
  3. *`activeExports` Eviction, Out-of-Order Anti-Overwrite Sequence Guard, Lock-Free Snapshot I/O/IPC & `DEBUG` Log Gate (`TST-EXP-060.3`, `ExportNotificationManagerTest.kt`, `ExportWorkerTest.kt`)*: Verify starting and finishing exports evicts empty `ExportType` and `fileBaseName` keys (`activeExportCount() == 0`, `sequenceStateCount() == 0`) while still formatting `export_notification__summary__finished` (`setOngoing(false)`, `setAutoCancel(true)`); verify an out-of-order concurrent test (slower `seq 1` `isFinished = false` stalled via latch while faster `seq 2` `isFinished = true` completes) never overwrites the finished notification with a stuck `setOngoing(true)` state; verify `getExportRows` is called strictly once per notification via `ExportStatusDataProvider` outside `stateLock` (`!Thread.holdsLock`); verify `logActiveExports` emits zero `Log.d` calls when `debugEnabled = false`. Tag `@Tst("TST-EXP-060.3")`.
  4. *Off-Main-Thread `ExportStatusRepository` SQLite Dispatch, Startup Broadcast Ordering, Race-Free Bounded `statusFlows` & DRY Consolidation (`TST-EXP-060.4`, `ExportStatusRepositoryTest.kt`, `ExportStatusDataProviderTest.kt`, `RepositoryUiCleanlinessContractTest.kt`, `RepositoryEngineCleanlinessContractTest.kt`, `ArchitectureConformanceContractTest.kt`)*: Verify `BroadcastReceiver` registration precedes initial `Channel.CONFLATED` signaling (zero missed startup broadcasts); verify initial fetch and `onReceive` coalesced broadcasts execute `dbManager.getExportRows` strictly on injected `ioDispatcher` with zero Main-thread SQLite calls; verify `awaitClose` evicts `statusFlows` strictly when `activeUpstreams == 0` (preserving concurrent re-subscriptions), `deleteExportWorkout` evicts the key, and `> 64` uncollected keys stay bounded `<= 64`; verify `ExportStatusRepository.createGroupData` delegates 1:1 to `ExportStatusDataProvider` with localized `status` and typed `exportStatus` and zero dead `getRunningLine` helpers remain. Tag `@Tst("TST-EXP-060.4")`.

---

### TST-DAT-056: **Cross-Variant Default `SharedPreferences` Remapping, Stale Cleanup, Sanitization Parity & Real-ART Restore Verification Suite (`ATT-11014`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Requirement(s)**: `REQ-DAT-056` (`REQ-DAT-056.1`–`REQ-DAT-056.3`)
- **Component**: `MigrationEngine.kt`, `AuthCredentialsStore.kt`
- **Test Code**: `MigrationEngineCrossVariantPrefsRemapTest.kt`, `MigrationEnginePostRestorePrefsPreservationTest.kt`, `MigrationEngineCredentialSanitizationTest.kt`, `MigrationEngineLockSpaceRollbackTest.kt`, `BackupMigrationCycleTest.kt`, `DetailedDesignParityContractTest.kt`, `XmlParserLibcoreCompatAndroidTest.kt`
- **Jira**: `ATT-11014`
- **Verification Evidence**: `27/27` targeted JVM & contract unit tests PASS across `6` suites (`MigrationEngineCrossVariantPrefsRemapTest` `4/4`, `MigrationEnginePostRestorePrefsPreservationTest` `5/5`, `MigrationEngineCredentialSanitizationTest` `2/2`, `MigrationEngineLockSpaceRollbackTest` `5/5`, `BackupMigrationCycleTest` `8/8`, `DetailedDesignParityContractTest` `3/3`; `0` fail/err/skip) + `3/3` real Android ART `libcore` instrumented tests PASS on `emulator-5554` (`Pixel_8_Android_15(AVD) - 15`, `XmlParserLibcoreCompatAndroidTest` incl. `@Tst("TST-DAT-056.3")` `migrationEngine_remapsCrossVariantDefaultPrefsAndSanitizesOnRealAndroidLibcore`, `0` crash logcat, `G52-04`) + `:app:compileOpensourceDebugKotlin` & `:app:compilePlayDebugAndroidTestKotlin` PASS (`0` compiler warnings on touched files) + SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-11014/`.
- **Test Description**:
  1. *Cross-Variant Remapping Matrix, Priority Determinism & Orphan `.xml.bak` Promotion (`TST-DAT-056.1`, `MigrationEngineCrossVariantPrefsRemapTest.kt`)*: Verify `MigrationEngine.remapCrossVariantDefaultPreferences()` and full `MigrationEngine.performFullRestore()` across `.debug -> play`, `play -> opensource`, `opensource -> play`, and `opensource.debug -> play`: assert user preferences and `migration_workout_clusters_v2=true` land in `${targetPackageName}_preferences.xml`, assert deterministic canonical priority when multiple other-variant files coexist in the archive, and assert orphan other-variant `.xml.bak` (and 0-byte `.xml` + non-empty `.xml.bak`) promotes to `${targetPackageName}_preferences.xml` with zero resurrected stale files. Tag `@Tst("TST-DAT-056.1")`.
  2. *Same-Variant No-Op Preservation, Stale Other-Variant Removal & Non-Canonical File Protection (`TST-DAT-056.2`, `MigrationEngineCrossVariantPrefsRemapTest.kt`)*: Verify same-variant restores leave `${targetPackageName}_preferences.xml` (and same-variant `.xml.bak` promotion) intact with byte-for-byte preservation when clean, delete any stale other-variant canonical `.xml` and `.xml.bak` files, and leave non-canonical preference files (e.g., `offline_map_prefs.xml`, `com.other.app_preferences.xml`) untouched. Tag `@Tst("TST-DAT-056.2")`.
  3. *Post-Remap Credential Sanitization, Fail-Closed XXE/I/O Abort & Real-Emulator ART Verification (`TST-DAT-056.3`, `MigrationEngineCrossVariantPrefsRemapTest.kt`, `XmlParserLibcoreCompatAndroidTest.kt`)*: Verify `AuthCredentialsStore.sanitizeStagedPreferencesDirectory()` runs on the remapped target XML (stripping `stravaToken`, `auth_credentials_prefs*`, resetting `uploadToDropbox`/`uploadToGoogleDrive`, stripping `climbs_workout_backfill_v1` when `Climbs.db` absent) and rejects XXE `<!DOCTYPE`/`<!ENTITY` or malformed XML pre-swap without modifying live `shared_prefs/`; run instrumented `androidTest` on `emulator-5554` (`G52-04`) restoring a cross-variant `com.atrainingtracker_preferences.xml` archive into `com.atrainingtracker.debug` on real Android ART `libcore` and verifying both credential sanitization and on-disk `${appContext.packageName}_preferences.xml` persistence with `0` crashes. Tag `@Tst("TST-DAT-056.3")`.

---

### TST-DAT-057: Workout & Period Repository Relocation, Domain Decomposition, `§2.5` Encapsulation & `SettingsDataStore` Migration Verification (`ATT-10157`) [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-DAT-057` (`REQ-DAT-057.1`–`REQ-DAT-057.5`)
- **Component**: `WorkoutRepository`, `WorkoutLiveIngestionService`, `WorkoutTelemetryStreamService`, `WorkoutCropTransactionService`, `WorkoutLapMutationService`, `WorkoutBackfillAndRaceService`, `PeriodsRepository`, `WorkoutDataMapper`, `WorkoutMmpRepositoryHelper`, `WorkoutMultiSourceSampleDiscovery`, `EquipmentDataProvider`, `SportDataProvider`, `WorkoutClusterRepository`, `WorkoutSummariesRepositoryDao`, `WorkoutSamplesRepositoryDao`, `SettingsDataStore`
- **Test Code**: `WorkoutRepositoryDecompositionContractTest.kt`, `ArchitectureConformanceContractTest.kt`, `DetailedDesignParityContractTest.kt`, `WorkoutRepositoryConcurrencyTest.kt`, `WorkoutRepositoryCropTest.kt`, `WorkoutRepositoryDeleteTest.kt`, `WorkoutDeletionCascadeIntegrationTest.kt`, `WorkoutRepositoryCardioPowerBackfillTest.kt`, `WorkoutRepositoryTimestampFallbackTest.kt`, `WorkoutHistoricalClimbBackfillTest.kt`, `PeriodReactiveProjectionTest.kt`, `WorkoutClusterRepositoryTest.kt`, `WorkoutClusterMapperTest.kt`, `EquipmentDbHelperResilienceTest.kt`
- **Jira**: `ATT-10157`
- **Test Description**:
  1. *Relocation, Facade Parity & `UI -> DB` Ratchet (`TST-DAT-057.1`, `ArchitectureConformanceContractTest.kt`, `DetailedDesignParityContractTest.kt`, `WorkoutRepositoryDecompositionContractTest.kt`)*: Verify `WorkoutRepository`, `PeriodsRepository`, `WorkoutDataMapper`, `WorkoutMmpRepositoryHelper`, `WorkoutMultiSourceSampleDiscovery`, `EquipmentDataProvider`, and `SportDataProvider` resolve under `com.atrainingtracker.trainingtracker.repositories.*`, Kotlin `ui/aftermath/` `typealias` shims contain zero DB references, Java callers compile against `repositories.*`, `BASELINE_ALLOWED_UI_DB_CALLERS` ratchets down to `<= 5`, and `DetailedDesignParityContractTest` passes all bytecode symbol assertions. Tag `@Tst("TST-DAT-057.1")`.
  2. *Domain Collaborator Decomposition & `< 1,000` LoC Budget (`TST-DAT-057.2`, `WorkoutRepositoryDecompositionContractTest.kt`, `ArchitectureConformanceContractTest.kt`)*: Verify `repositories/WorkoutRepository.kt` and all 5 extracted collaborators (`WorkoutLiveIngestionService`, `WorkoutTelemetryStreamService`, `WorkoutCropTransactionService`, `WorkoutLapMutationService`, `WorkoutBackfillAndRaceService`) plus `PeriodsRepository` and `WorkoutDataMapper` are each `< 1,000` LoC with injectable `CoroutineDispatcher` constructors, and `WorkoutRepository.kt` is removed from `MAX_MONOLITH_FILE_LOC_BASELINE`. Tag `@Tst("TST-DAT-057.2")`.
  3. *`§2.5` Zero Raw SQLite/`Cursor`/`.database` & Zero Upward `database/` Imports (`TST-DAT-057.3`, `ArchitectureConformanceContractTest.kt`, `WorkoutRepositoryDecompositionContractTest.kt`)*: Verify zero `SQLiteDatabase`, raw `Cursor`, `.database`/`.getDatabase()`, or `fun col(` occurrences across the relocated `repositories/` files and extracted collaborators; verify `database/WorkoutSummariesRepositoryDao.kt` and `database/WorkoutSamplesRepositoryDao.kt` have `0` upward `ui.*`/`repositories.*` imports; verify `BASELINE_ALLOWED_EXTERNAL_GET_DATABASE_CALLERS` ratchets down to `<= 13`. Tag `@Tst("TST-DAT-057.3")`.
  4. *`SettingsDataStore` Backfill Flags & Legacy Upgrade Carry-Over (`TST-DAT-057.4`, `WorkoutRepositoryDecompositionContractTest.kt`, `WorkoutHistoricalClimbBackfillTest.kt`, `PeriodReactiveProjectionTest.kt`)*: Verify zero `PreferenceManager.getDefaultSharedPreferences` occurrences in `WorkoutRepository`, `WorkoutBackfillAndRaceService`, and `PeriodsRepository`; verify legacy `SharedPreferences` flags (`climbs_workout_backfill_v1`, `climbs_workout_cleanup_v2`, `climbs_workout_deduplication_v3`, `period_summaries_db_decommissioned_cleaned`) carry over once into `SettingsDataStore` without re-triggering completed backfills/cleanups, while post-restore durable markers still force re-backfill and plain-JVM mocked contexts remain free of async `DataStore` crashes (`§5.5`). Tag `@Tst("TST-DAT-057.4")`.
  5. *Workaround Removal, Shared Timestamp Resolver, Single-Reload Cluster Sync & Detekt Burn-Down (`TST-DAT-057.5`, `WorkoutRepositoryDecompositionContractTest.kt`, `WorkoutRepositoryCardioPowerBackfillTest.kt`, `WorkoutDeletionCascadeIntegrationTest.kt`, `WorkoutClusterRepositoryTest.kt`)*: Verify `getOrComputeCardioPowerDynamics` uses shared `parseTimestampOffset` (not `cursor.position`) on non-1-Hz ISO timestamps; verify `pendingDeleteCascadeFlag` `ThreadLocal` is absent while mocked `WorkoutDeletionHelper` reconciliation still succeeds; verify `WorkoutClusterRepository` cluster mutations trigger at most 1 `WorkoutRepository` reload (zero double SQLite reads); verify `:app:detekt` passes with `0` unbaselined findings and `0` remaining `app/detekt-baseline.xml` entries for the 8 targeted files. Tag `@Tst("TST-DAT-057.5")`.

---

### TST-DAT-058: `TrackingViewsRepository` Relocation, `§2.5` Encapsulation, Singleton/Concurrency & Batch Device-Name Verification (`ATT-10152`) [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-DAT-058` (`REQ-DAT-058.1`–`REQ-DAT-058.4`)
- **Component**: `TrackingViewsRepository`, `TrackingViewsModels`, `TrackingViewsDatabaseManager`, `TrackingViewsQueryHelper`
- **Test Code**: `TrackingViewsRepositoryTest.kt`, `TrackingViewsDatabaseManagerTest.kt`, `TrackingTabLocaleSwitchRobolectricTest.kt`, `ArchitectureConformanceContractTest.kt`, `InterfaceSignatureDriftContractTest.kt`, `RepositoryUiCleanlinessContractTest.kt`, `TryWithResourcesCursorAuditTest.kt`
- **Jira**: `ATT-10152`
- **Test Description**:
  1. *Relocation, `UI -> DB` Ratchet & Detekt Burn-Down (`TST-DAT-058.1`, `ArchitectureConformanceContractTest.kt`, `InterfaceSignatureDriftContractTest.kt`, `TrackingViewsRepositoryTest.kt`)*: Verify `TrackingViewsRepository` resolves under `com.atrainingtracker.trainingtracker.repositories.TrackingViewsRepository`, `ScreenMode` stays under `com.atrainingtracker.trainingtracker.ui.tracking.ScreenMode`, `BASELINE_ALLOWED_UI_DB_CALLERS` ratchets `5 -> 4`, and `:app:detekt` passes with `0` unbaselined findings and `0` remaining `TrackingViewsRepository.kt` baseline entries. Tag `@Tst("TST-DAT-058.1")`.
  2. *`§2.5` Zero Raw Cursor/SQLite Delegation & `§2.1` Single/Batch Symmetry (`TST-DAT-058.2`, `TrackingViewsDatabaseManagerTest.kt`, `TrackingViewsRepositoryTest.kt`, `ArchitectureConformanceContractTest.kt`, `TryWithResourcesCursorAuditTest.kt`)*: Verify `TrackingViewsRepository` delegates all 5 read pathways (`getTrackingView`, `getTrackingViews`, `getSensorFieldRecordsForView`, `getSensorFieldRecord`, `hasAnyViewWithMmpCurve`) with zero `Cursor`/`.database` usage, `BASELINE_ALLOWED_EXTERNAL_GET_DATABASE_CALLERS` ratchets `12 -> 11`, `TrackingViewsDatabaseManager` and `TrackingViewsQueryHelper` have `0` upward imports, and single vs. batch cursor mappers yield identical `TrackingViewRecord`/`SensorFieldRecord` values for identical rows (including null/invalid enum resilience). Tag `@Tst("TST-DAT-058.2")`.
  3. *Singleton Activity-Leak Prevention, Concurrency, Injected Dispatchers & Atomic Trigger (`TST-DAT-058.3`, `TrackingViewsRepositoryTest.kt`)*: Verify `getInstance(activityContext)` retains `applicationContext` (not the Activity) and returns the identical singleton across concurrent threads; verify injected `ioDispatcher` and `mainDispatcher` execute DB queries/mutations and trigger updates deterministically; verify concurrent `mutateViewConfig` calls increment `configUpdateTrigger` atomically with zero lost updates. Tag `@Tst("TST-DAT-058.3")`.
  4. *Batch Device-Name Resolution & `newSourceDeviceName` Round-Trip Persistence (`TST-DAT-058.4`, `TrackingViewsRepositoryTest.kt`)*: Verify `getSensorFieldConfigsForView` resolves multiple device-pinned tiles via a single `DevicesDatabaseManager.getAllDeviceNames()` batch query (`0` per-row `getDeviceName()` calls; `0` device queries when all tiles are Best Sensor); verify `insertSensorFieldConfig` and `updateSensorFieldConfig` resolve non-blank `newSourceDeviceName` to its device ID when `newSourceDeviceId` is null/non-positive and round-trip `sourceDeviceId` + `sourceDeviceName` cleanly. Tag `@Tst("TST-DAT-058.4")`.

---

### TST-MIG-074: **Chunked Dropbox Upload Sessions for `.attbackup` Files > 150 MB Verification Suite (`ATT-11023`)** [Verified]
- **Target Release**: `V5.0.x`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Requirement(s)**: `REQ-MIG-074` (`REQ-MIG-074.1`–`REQ-MIG-074.4`)
- **Component**: `DropboxBackupManager.kt`
- **Test Code**: `CloudBackupResilienceTest.kt`, `DropboxSyncTimestampTest.kt`
- **Jira**: `ATT-11023`
- **Verification Evidence**: `53/53` Tier-1 targeted `:app:testDebugUnitTest --rerun` PASS across `8` suites (`CloudBackupResilienceTest` `9/9`, `DropboxSyncTimestampTest` `4/4`, `BackupCloudProviderUnificationTest` `13/13`, `BackupOrchestratorLockHandoffTest` `3/3`, `BackupOrchestratorTest` `3/3`, `BackupWorkerDropboxGatingTest` `5/5`, `BackupWorkerGoogleDriveTest` `2/2`, `BackupWorkerTest` `14/14`; `0` fail/err/skip, `0` compiler warnings on modified files) and `auto_gate.py` SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-11023/`).
- **Test Description**:
  1. *Small & Empty Archive Single-Shot Fast-Path (`TST-MIG-074.1`, `CloudBackupResilienceTest.kt`, `DropboxSyncTimestampTest.kt`)*: Upload `0`-byte and `<= uploadChunkSizeBytes` files via `DropboxBackupManager.uploadBackup()`; verify single-shot `uploadBuilder(DROPBOX_BACKUP_PATH).withMode(WriteMode.OVERWRITE).uploadAndFinish(inputStream)` is called once, zero `uploadSessionStart` calls occur, `setDropboxLastSyncTimestamp` updates once, and `true` is returned. Tag `@Tst("TST-MIG-074.1")`.
  2. *Multi-Chunk, Exact-Multiple & `> 150 MB` Streaming Upload Session (`TST-MIG-074.2`, `CloudBackupResilienceTest.kt`)*: Upload multi-chunk (`2.5 * chunkSize`) and exact-multiple (`2 * chunkSize`) real files with small injected `uploadChunkSizeBytes` plus verify `computeUploadChunkSizes` for `> 150 MB` (`318 MB`) archives; assert exact byte-for-byte reassembled payload parity, `uploadSessionStart` -> N × `uploadSessionAppendV2` with exact cumulative `UploadSessionCursor` offsets -> `uploadSessionFinish` with `CommitInfo(DROPBOX_BACKUP_PATH, WriteMode.OVERWRITE)`, zero `0`-byte chunks, `0` chunks `> chunkSize`, and `setDropboxLastSyncTimestamp` updated strictly once on finish. Tag `@Tst("TST-MIG-074.2")`.
  3. *Mid-Session Failure Sync-Timestamp Protection (`TST-MIG-074.3`, `CloudBackupResilienceTest.kt`)*: Throw `NetworkIOException` / `IOException` during `uploadSessionAppendV2` and `uploadSessionFinish`; verify `uploadBackup()` returns `false`, `uploadSessionFinish` is skipped on append failure, and `TrainingApplication.setDropboxLastSyncTimestamp` is invoked `0` times. Tag `@Tst("TST-MIG-074.3")`.
  4. *Inter-Chunk Cancellation & Credential Persistence (`TST-MIG-074.4`, `CloudBackupResilienceTest.kt`)*: Cancel coroutine between chunks in a multi-chunk session with a credential whose `accessToken`/`expiresAt` refreshes mid-session; verify `CancellationException` propagates unswallowed, subsequent chunks/finish do not run, `setDropboxLastSyncTimestamp` is never called, and `TrainingApplication.storeDropboxCredential(credential)` executes once in `finally`. Tag `@Tst("TST-MIG-074.4")`.

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.151` | 2027-01-01 | Lane 1 Author (`ATT-11023`, `--as agent1`) | `ATT-11023` | Promoted `TST-MIG-074` (`TST-MIG-074.1`–`.4`, `@Tst`-tagged in `CloudBackupResilienceTest.kt` `9/9`) to `[Verified]` (`53/53` Tier-1 targeted `:app:testDebugUnitTest --rerun` PASS across `8` suites, `0` fail/err/skip, `0` compiler warnings on modified files, SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-11023/`). |
| `1.0.150` | 2027-01-01 | Lane 1 Author (`ATT-11023`, `--as agent1`) | `ATT-11023` | Added `[Planned]` `TST-MIG-074` (`TST-MIG-074.1`–`.4`, `@Tst`-tagged in `CloudBackupResilienceTest.kt`, symmetric with `REQ-MIG-074`) covering small/empty single-shot fast-path, multi-chunk / exact-multiple / `> 150 MB` chunked `uploadSessionStart` -> `uploadSessionAppendV2` -> `uploadSessionFinish` streaming, mid-session failure timestamp protection, and inter-chunk `CancellationException` + credential refresh persistence. |
| `1.0.149` | 2026-12-31 | Lane 2 Author (`ATT-10152`, `--as agent1`) | `ATT-10152` | Stage 6 Bounce 1/5 heal: removed `repoFile.readText()` from `TrackingViewsRepositoryTest.kt` (`§5.4` / `SourceTextReadingAuditContractTest` `0` violations), added `TrackingViewsQueryHelper` to `TST-DAT-058` `Component:`, and synced `TST-DAT-058.2` `BASELINE_ALLOWED_EXTERNAL_GET_DATABASE_CALLERS` ratchet (`12 -> 11`). |
| `1.0.148` | 2026-12-31 | Lane 2 Author (`ATT-10152`, `--as agent1`) | `ATT-10152` | Promoted `TST-DAT-058` (`TST-DAT-058.1`–`.4`, `@Tst`-tagged across `repositories/TrackingViewsRepositoryTest.kt` `14/14` and `database/TrackingViewsDatabaseManagerTest.kt` `36/36`) to `[Verified]` (`171/171` Tier-1 targeted & contract `:app:testPlayDebugUnitTest --rerun` PASS across `11` suites, `0` fail/err/skip, `:app:detekt` `0` issues with `app/detekt-baseline.xml` `5,028 -> 4,989`, live `emulator-5554` smoke `CRASH_LOG_LEN=0`, SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10152/`). |
| `1.0.147` | 2026-12-31 | Lane 2 Author (`ATT-10152`, `--as agent1`) | `ATT-10152` | Added `[Planned]` `TST-DAT-058` (`TST-DAT-058.1`–`.4`, `@Tst`-tagged, symmetric with `REQ-DAT-058`) covering `TrackingViewsRepository` relocation & `UI->DB`/`External->getDatabase` ratchets, `§2.5` typed `TrackingViewsDatabaseManager` delegation & `§2.1` single/batch mapper symmetry, Activity-leak-free `@Volatile` DCL singleton + injected dispatchers + CAS atomic `configUpdateTrigger`, single-query batch `getAllDeviceNames()` resolution, `newSourceDeviceName` round-trip persistence, and `39`-entry Detekt burn-down. |
| `1.0.146` | 2026-12-30 | Lane 2 Author (`ATT-10157`, `--as agent1`) | `ATT-10157` | Promoted `TST-DAT-057` (`TST-DAT-057.1`–`.5`, `@Tst`-tagged in `WorkoutRepositoryDecompositionContractTest.kt`) to `[Verified]` after rebase onto `sprint/2026-12-30_02_Spät` (`DatabaseFinalizationCropAndIntegrityHardeningTest` PASS), targeted unit & contract suites PASS (`0` compiler warnings in touched files), Detekt baseline burn-down (`-327`, `5,377 -> 5,050`), and live `emulator-5554` smoke verification (`CRASH_LOG_LEN=0`, `ATT-10157_emulator_smoke.png`, SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10157/`). |
| `1.0.144` | 2026-12-30 | Lane 2 Author (`ATT-10157`, `--as agent1`) | `ATT-10157` | Added `[Planned]` `TST-DAT-057` (`TST-DAT-057.1`–`.5`, `@Tst`-tagged, symmetric with `REQ-DAT-057`) covering `repositories/` relocation & `UI -> DB` ratchet, `< 1,000`-LoC domain collaborator decomposition, `§2.5` raw SQLite/`Cursor` encapsulation via `database/` DAOs, `SettingsDataStore` migration with legacy upgrade carry-over, shared timestamp-offset resolution in cardio-power dynamics, `pendingDeleteCascadeFlag` removal, `WorkoutClusterRepository` single-reload deduplication, and `327`-entry Detekt baseline burn-down. |
| `1.0.143` | 2026-12-29 | Lane 3 Author (`ATT-10139`, `--as agent1`) | `ATT-10139` | Promoted `TST-DAT-055` (`TST-DAT-055.1`–`.5`) to `[Verified]` (`184/184` Tier-1 targeted & contract `:app:testDebugUnitTest --rerun` PASS across `19` suites, `:app:detekt` `0` unbaselined issues with `app/detekt-baseline.xml` `5,746 -> 5,643`, `app/pmd-baseline.xml` `58 -> 50` with `0` `trainingtracker/database/` violations, `app/lint-baseline.xml` `0` `database/` entries, SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10139/`). |
| `1.0.142` | 2026-12-28 | Lane 3 Author (`ATT-10139`, `--as agent1`) | `ATT-10139` | Added `[Planned]` `TST-DAT-055` (`TST-DAT-055.1`–`.5`, `@Tst`-tagged, symmetric with `REQ-DAT-055.1`–`.8`) covering zero-upward `database/` dependency guard & tripwires, repository relocation / `@CursorProvider` retirement / `.getDatabase()` ratchet, UI-decoupled persistence models & calendar-day recency, 5-monolith decomposition & dead-code/baseline burn-down, and `AthleteMetrics`/`WorkoutRrRepository`/`RrBeatTimestampReconstructor` edge contracts. |
| `1.0.141` | 2026-12-29 | Lane 1 Author (`ATT-11014`, `--as agent1`) | `ATT-11014` | Promoted `TST-DAT-056` (`TST-DAT-056.1`–`.3`, `@Tst`-tagged across `MigrationEngineCrossVariantPrefsRemapTest.kt` `4/4` + real-ART `XmlParserLibcoreCompatAndroidTest.kt` `3/3` on `emulator-5554`) to `[Verified]` (`27/27` JVM + `3/3` ART PASS, `0` fail/err/skip, `0` crash logcat, SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-11014/`). |
| `1.0.140` | 2026-12-29 | Lane 1 Author (`ATT-11014`, `--as agent1`) | `ATT-11014` | Added `[Planned]` `TST-DAT-056` (`TST-DAT-056.1`–`.3`, `@Tst`-tagged, symmetric with `REQ-DAT-056`) covering `.debug -> play`, `play -> opensource`, `opensource -> play`, `opensource.debug -> play`, orphan `.xml.bak` promotion, same-variant no-op, stale other-variant cleanup, post-remap credential/XXE sanitization, and `G52-04` real-emulator `androidTest` verification on `emulator-5554`. |
| `1.0.139` | 2026-12-28 | Lane 1 Author (`ATT-10990`, `--as agent1`) | `ATT-10990` | Promoted `TST-MIG-066` (`TST-MIG-066.7`) to `[Verified]` with method-level `@Tst("TST-MIG-066.7")` coverage (`MigrationEnginePostRestorePrefsPreservationTest.sanitizeStagedPreferencesDirectory_toleratesLibcoreUnsupportedXInclude_andPreservesXxeProtection` + real-ART `XmlParserLibcoreCompatAndroidTest.authCredentialsStore_sanitizesAndSerializesStagedXmlOnRealAndroidLibcore` on `emulator-5554`, `32/32` JVM + `2/2` ART PASS, `0` crash logcat, bundle `docs/engineering/test_evidence/tickets/ATT-10990/`). |
| `1.0.138` | 2026-12-28 | Lane 1 Author (`ATT-10990`, `--as agent1`) | `ATT-10990` | Amended `TST-MIG-066` (`[Planned]`, added `TST-MIG-066.7`) specifying unit simulation of Android `libcore` `setXIncludeAware` `UnsupportedOperationException` plus real-ART `XmlParserLibcoreCompatAndroidTest` verification on `emulator-5554`. |
| `1.0.137` | 2026-12-25 | Lane 1 Author (`ATT-10258`, `--as agent1`) | `ATT-10258` | Promoted `TST-EXP-060` (`TST-EXP-060.1`–`.4`, `@Tst`-tagged across `ExportStatusGroupDialogTest.kt` `5/5`, `ExportNotificationManagerTest.kt` `6/6`, `ExportStatusRepositoryTest.kt` `4/4`, `ExportManagerTest.kt` `5/5`) to `[Verified]` (`71/71` Tier-1 targeted & contract `:app:testPlayDebugUnitTest --rerun` PASS across `11` suites, `0` fail/err/skip, `:app:compileOpensourceDebugKotlin` PASS, `:app:detekt` `0` unbaselined issues, `Rule 8.5` EN/DE-130% Compose PNGs + live `emulator-5554` smoke `CRASH_LOGCAT_CLEAN`, SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10258/`). |
| `1.0.136` | 2026-12-25 | Lane 1 Author (`ATT-10258`, `--as agent1`) | `ATT-10258` | Gate 3 (`ATT-10940`) Rev 1 alignment on `[Planned]` `TST-EXP-060`: added out-of-order concurrent notification overwrite-prevention test (`TST-EXP-060.3`), `exportType`-scoped retry unique work name / deduplication / non-redundant file-reset / scoped failure-fallback checks (`TST-EXP-060.1`), `ExportNotificationManager` zero-`ExportStatusDatabaseManager` contract check (`TST-EXP-060.2`), and receiver-before-initial-signal + `activeUpstreams`-guarded `awaitClose` re-subscription safety (`TST-EXP-060.4`). |
| `1.0.135` | 2026-12-25 | Lane 1 Author (`ATT-10258`, `--as agent1`) | `ATT-10258` | Added `[Planned]` `TST-EXP-060` (`TST-EXP-060.1`–`.4`, `@Tst`-tagged, symmetric with `REQ-EXP-060`) covering Robolectric Compose `ExportDetailsDialog` typed failure detection & multi-type `ExportManager` retry, `ExportNotificationManager` Google Drive ordering / API 28–32 gate / `activeExports` eviction / lock-free single-query I/O / `DEBUG` log gate, and `ExportStatusRepository` `Dispatchers.IO` SQLite offload / evicted bounded `statusFlows` / DRY consolidation (`ATT-10178` `G-01..G-03`). |
| `1.0.134` | 2026-12-24 | Lane 3 Author (`ATT-10904`, `--as agent1`) | `ATT-10904` | Refined and promoted `TST-MIG-071` (`TST-MIG-071.2`–`.5`) to `[Verified]` (`StravaBulkExportGuideUiAndLauncherTest` `9/9` + `TranslationParityTest` `12/12` PASS, `0` fail/err/skip; asserts `https://www.strava.com/account` and 9-locale `strava.com/account` parity with zero `/settings/account` occurrences). |
| `1.0.133` | 2026-12-23 | Lane 3 Author (`ATT-10735`, `--as agent1`) | `ATT-10735` | Promoted `TST-MIG-073` (`TST-MIG-073.1`–`.4`, `@Tst`-tagged across `WorkoutDistanceNormalizerTest.kt` `5/5`, `TcxWorkoutParserTest.kt` `9/9`, `GpxWorkoutParserTest.kt` `9/9`, `FitWorkoutParserTest.kt` `11/11`, `StravaBulkExportImporterTest.kt` `8/8`, `DistanceOffsetBackfillHelperTest.kt` `3/3`) to `[Verified]` (`175/175` Tier-1 targeted & contract `:app:testPlayDebugUnitTest --rerun` PASS across `27` suites incl. `DatabaseBackfillManagerTest` `9/9`, `BackupMigrationCycleTest` `8/8`, `StreamSummaryCalculatorTest` `5/5`, `TrackpointXmlParserTest` `9/9`, `ArchitectureConformanceContractTest` `16/16`, `DetailedDesignParityContractTest` `3/3`; `0` fail/err/skip; `:app:detekt` `0` findings; SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10735/`). |
| `1.0.132` | 2026-12-23 | Lane 3 Author (`ATT-10735`, `--as agent1`) | `ATT-10735` | Gate 3 (`ATT-10874`) revision alignment on `[Planned]` `TST-MIG-073.3`: added explicit crash-recovery idempotency verification (`LAP_NR`-absent multi-lap `excess`-guarded repair + summary-only `Laps -> Summaries` ordering) and strict per-column `DISTANCE_m (...)` offset verification excluding `DISTANCE_m_LAP` and `LINE_DISTANCE_m`. |
| `1.0.131` | 2026-12-23 | Lane 3 Author (`ATT-10735`, `--as agent1`) | `ATT-10735` | Added `[Planned]` `TST-MIG-073` (`TST-MIG-073.1`–`.4`, `@Tst`-tagged, symmetric with `REQ-MIG-073`) verifying shared pure-JVM TCX/GPX/FIT distance zero-basing, monotonic multi-lap partitioning, anchor-preserving `distanceStream`, Robolectric SQLite idempotent non-destructive backfill + post-restore re-trigger, 2-second stub preservation, and healthy live/stride-5 workout protection. |
| `1.0.130` | 2026-12-23 | Lane 3 Author (`ATT-10677`, `--as agent1`) | `ATT-10677` | Promoted `TST-MIG-072` (`TST-MIG-072.1`–`.3`, `@Tst`-tagged in `SecureZipExtractorBackupLimitsTest.kt` `3/3` + `BackupImportSecurityTest.kt` `15/15`) to `[Verified]` (`174/174` Tier-1 targeted & contract `:app:testPlayDebugUnitTest --rerun` PASS across `32` suites, `0` fail/err/skip, `0` compiler warnings on modified files, SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10677/`). |
| `1.0.129` | 2026-12-23 | Lane 3 Author (`ATT-10677`, `--as agent1`) | `ATT-10677` | Added `[Planned]` `TST-MIG-072` (`TST-MIG-072.1`–`.3`, `@Tst`-tagged, symmetric with `REQ-MIG-072`) verifying separated `4 GiB`/`8 GiB` `.attbackup` vs `512 MiB`/`1 GiB` workout `.zip` extraction ceilings (including exact Pixel 10 `1.26 GB` / `1.31 GB` budgets and real `~12 MiB` `~4:1` extraction past the `10 MiB` ratio floor), dynamic destination usable-space headroom bounding + staging purge, and preserved Zip-Bomb/Zip-Slip/whitelist/symlink/duplicate/entry-count defenses. |
| `1.0.128` | 2026-12-23 | Lane 3 Author (`ATT-10637`, `--as agent1`) | `ATT-10637` | Promoted `TST-MIG-071` (`TST-MIG-071.1`–`.5`, `@Tst`-tagged in `StravaBulkExportGuideUiAndLauncherTest.kt` `9/9`) to `[Verified]` (`63/63` Tier-1 targeted & contract tests PASS across `7` suites, `0` fail/err/skip, `:app:detekt` `0` findings, `4` `Rule 8.5`-inspected PNGs incl. `de` `1.3x` stress locale and live `emulator-5554` `CRASH_LOGCAT_CLEAN`, SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10637/`). |
| `1.0.127` | 2026-12-23 | Lane 3 Author (`ATT-10637`, `--as agent1`) | `ATT-10637` | Added `[Planned]` `TST-MIG-071` (`TST-MIG-071.1`–`.5`, `@Tst`-tagged, symmetric with `REQ-MIG-071`) covering `StravaArchiveImportCard` guidance button & busy-state availability, 3-step `AppModalBottomSheet` content + non-deletion copy, browser-only intent construction excluding `com.strava`, `ActivityNotFoundException`/`SecurityException` fallback Toast, 9-locale parity, `en`/`de` `Rule 8.5` PNG capture, and live `emulator-5554` verification. |
| `1.0.126` | 2026-12-23 | Lane 3 Author (`ATT-10859`, `--as agent1`) | `ATT-10859` | Promoted `TST-MIG-070` (`TST-MIG-070.1`–`.5`, `@Tst`-tagged across `GoogleDriveClientRecursiveListingTest.kt`, `AutoImportSyncStateStoreTest.kt`, `AutoImportIncrementalSyncTest.kt`, `AutoImportForegroundObserverTest.kt`) to `[Verified]` (`95/95` Tier-1 targeted & contract `:app:testPlayDebugUnitTest --rerun` PASS across `15` suites, `0` fail/err/skip; `:app:compileOpensourceDebugKotlin` PASS; `docs/engineering/test_evidence/tickets/ATT-10859/`). |
| `1.0.125` | 2026-12-22 | Lane 3 Author (`ATT-10859`, `--as agent1`) | `ATT-10859` | Added `[Planned]` `TST-MIG-070` (`TST-MIG-070.1`–`.5`, `@Tst`-tagged, symmetric with `REQ-MIG-070`) covering Google Drive incremental `modifiedTime` watermark + folder-preserving queries, Dropbox `listFolderContinue` cursors + `DeletedMetadata` ignore + `reset` fallback, bounded persisted `(source, remoteFileId)` processed ledger + disconnect/format invalidation, newest-first Live Sync vs oldest-first Bulk Import ordering, and foreground-resume `ON_START` `15 min` cooldown & single-flight sync serialization. |
| `1.0.124` | 2026-12-22 | Lane 3 Author (`ATT-10753`, `--as agent1`) | `ATT-10753` | Stage 6 Bounce 1/5 heal alignment on `TST-EXP-059` (`[Verified]`): added 3-sidecar post-trim + `.recovered.tmp` suffix + `bSportType` preservation test (`SmartphoneRawTelemetryRecorderTest`), radar cold-resume crash-salvage metadata & anti-downgrade test (`RadarRawTelemetryRecorderTest`), and `enqueueSportMetadataSync` `mIsStopping == true` guard test (`TrackerServiceFinalizationTest`) (`224/224` targeted `:app:testPlayDebugUnitTest --rerun` PASS across `15` suites, `0` fail/error/skip). |
| `1.0.123` | 2026-12-21 | Lane 3 Author (`ATT-10753`, `--as agent1`) | `ATT-10753` | Promoted `TST-EXP-059` (`TST-EXP-059.1`–`.5`, `@Tst`-tagged across `RadarRawTelemetryRecorderTest.kt`, `SmartphoneRawTelemetryRecorderTest.kt`, `TrackerServiceFinalizationTest.kt`) to `[Verified]` (`194/194` `:app:testPlayDebugUnitTest --rerun` PASS across `13` suites, `0` fail/err/skip; `docs/engineering/test_evidence/tickets/ATT-10753/`). |
| `1.0.122` | 2026-12-21 | Lane 2 Author (`ATT-10797`, `--as agent1`) | `ATT-10797` | Documented `OfflineTelemetryCorpusSlowReplayTest.kt` alongside `OfflineTelemetryReplayHarnessTest.kt` for `TST-EXP-052.3` archived Pixel 10 corpus assertions after partitioning slow multi-hour gzip corpus replays into `OfflineTelemetryCorpusSlowReplayTest`. |
| `1.0.121` | 2026-12-21 | Lane 2 Author (`ATT-10678`, `--as agent1`) | `ATT-10678` | Promoted `TST-MIG-069` (`TST-MIG-069.1`–`.3`, `@Tst`-tagged in `BackupAndRestoreSdkDbFilteringTest.kt` `4/4` + aligned `BackupManagerWalAndIntegrityTest.kt` `4/4`) to `[Verified]` (`98/98` Tier-1 targeted & contract tests PASS across `23` suites, `0` fail/err/skip, `0` warnings on modified files, SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10678/`). |
| `1.0.120` | 2026-12-21 | Lane 2 Author (`ATT-10678`, `--as agent1`) | `ATT-10678` | Added `[Planned]` `TST-MIG-069` (`TST-MIG-069.1`–`.3`, `@Tst`-tagged, symmetric with `REQ-MIG-069`) covering app-owned `.attbackup` database allowlist & SDK sidecar exclusion (primary + API 26–29 fallback + size check), backward-compatible legacy SDK DB + sidecar ignore/purge on full restore, and preserved fail-closed rejection of unknown/SDK-only/forward-version archives. |
| `1.0.119` | 2026-12-19 | Lane 3 Author (`ATT-10720`, `--as agent1`) | `ATT-10720` | Added and promoted `TST-DAT-054` (`TST-DAT-054.1`–`.3`, symmetric with `REQ-DAT-054`, `@Tst`-tagged in `WorkoutSamplesColumnCacheTest.kt` `6/6`) to `[Verified]` (`99/99` Tier-1 targeted & contract tests PASS across `15` suites, `0` fail/err/skip, `0` compiler warnings on modified files; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10720/`). |
| `1.0.118` | 2026-12-18 | Lane 3 Author (`ATT-10641`, `--as agent1`) | `ATT-10641` | Stage 6 Bounce 1/5 heal alignment on `[Verified]` `TST-DAT-053`: read `TIME` alongside `POWER` in `PowerOutlierBackfillHelper` passing `timestampsSec` into `computeMmpPeakPowers` (auto-pause gap non-stitching regression test in `PowerOutlierBackfillTest` `3/3`), gated `PowerOutlierClassifier` & `computePlausiblePowerEf` on `hasAnyValidPowerSample` (all-null summary/EF fallback regression test in `PowerOutlierClassifierTest` `6/6`), removed 2 redundant `!!` assertions in `WorkoutPowerOutlierQueries` (`0` Kotlin compiler warnings, `0` diff-scoped Detekt findings), and refreshed SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10641/`). |
| `1.0.117` | 2026-12-18 | Lane 3 Author (`ATT-10641`, `--as agent1`) | `ATT-10641` | Promoted `TST-DAT-053` (`.6`–`.9`) to `[Verified]` (`134/134` Tier-1 targeted unit/migration/Compose/stress-locale/contract tests PASS across `14` suites, `0` fail/err/skip, live `emulator-5554` v38->v39 migration & `power_outlier_backfill_v1.done` + Light/Dark EN & DE `1.3x` PNG inspection via `read_file`, `CRASH_LOGCAT_CLEAN`, SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10641/`). |
| `1.0.116` | 2026-12-18 | Lane 3 Author (`ATT-10641`, `--as agent1`) | `ATT-10641` | Refined `TST-DAT-053` (`[Planned]`, added `TST-DAT-053.6`–`TST-DAT-053.9` symmetric with `REQ-DAT-053.5`–`.8`) covering pure-JVM Tier 1/Tier 2 power outlier classification, SQLite v38->v39 `powerOutlierState` migration & override preservation, idempotent `Dispatchers.IO` historical outlier backfill + MMP cache refresh, and 9-locale (`en, de, es, fr, it, ja, nl, pl, pt`) workout detail banners. |
| `1.0.115` | 2026-12-18 | Lane 2 Author (`ATT-10640`, `--as agent1`) | `ATT-10640` | Promoted `TST-MIG-068` (`TST-MIG-068.1`–`.4`, `@Tst`-tagged across `TcxParserTest.kt`, `TcxCourseParserTest.kt`, `TcxWorkoutParserTest.kt`, `StravaBulkExportImporterTest.kt`, `TCXFileWriterLapTest.kt`) to `[Verified]` (`114/114` targeted unit & contract tests PASS across `33` suites, `0` fail/err/skip; `:app:detekt` `0` findings; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10640/`). |
| `1.0.114` | 2026-12-18 | Lane 2 Author (`ATT-10640`, `--as agent1`) | `ATT-10640` | Added `[Planned]` `TST-MIG-068` (`TST-MIG-068.1`–`.4`, `@Tst`-tagged, symmetric with `REQ-MIG-068`) covering legacy single/multi-lap TCX header repair, XML edge cases, valid TCX/Course non-interference, `TcxWorkoutParser`/`StravaBulkExportImporter` `.tcx.gz` ingestion, and `TCXFileWriter` lap-0 regression test. |
| `1.0.113` | 2026-12-17 | Lane 1 Author (`ATT-10625`, `--as agent1`) | `ATT-10625` | Promoted `TST-EXP-059` (`TST-EXP-059.1`–`.4`) to `[Verified]` (`109/109` targeted unit tests PASS across `9` suites, `0` fail/err/skip; `:app:detekt` `0` findings; SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10625/`). |
| `1.0.112` | 2026-12-17 | Lane 1 Author (`ATT-10625`, `--as agent1`) | `ATT-10625` | Promoted `TST-EXP-059` (`TST-EXP-059.1`–`.4`, `@Tst`-tagged across `PolarRawTelemetryRecorderTest.kt`, `PolarRawTelemetryReaderTest.kt`, `SmartphoneRawTelemetryRecorderTest.kt`, `PhoneRawTelemetryReaderTest.kt`, `TrackerServiceFinalizationTest.kt`) to `[Implemented]`. |
| `1.0.111` | 2026-12-17 | Lane 1 Author (`ATT-10625`, `--as agent1`) | `ATT-10625` | Added `[Planned]` `TST-EXP-059` (`TST-EXP-059.1`–`.4`, `@Tst`-tagged, symmetric with `REQ-EXP-059`) covering single finalized `polar_raw.csv.gz` header with negotiated Hz & zero mid-body metadata lines, bounded-memory streaming rewrite, `sportId` + `bSportType` + `sportDbId` in both Polar and phone sidecars, and backwards-compatible legacy multi-header parsing. |
| `1.0.110` | 2026-12-17 | Lane 1 Author (`ATT-10626`, `--as agent1`) | `ATT-10626` | Stage 6 Bounce 1/5 heal alignment on `[Verified]` `TST-EXP-058`: added mid-proactive-refresh disconnect non-resurrection, mid-proactive/mid-lazy cross-account switch, and null-expiry `shouldPersistOver()` regression tests (`DropboxUploaderTest` `14/14`, `35/35` Tier-1 targeted PASS across `6` suites). |
| `1.0.109` | 2026-12-17 | Lane 1 Author (`ATT-10626`, `--as agent1`) | `ATT-10626` | Promoted `TST-EXP-058` (`TST-EXP-058.1`–`.4`, `@Tst`-tagged in `DropboxUploaderTest.kt`) to `[Verified]` (`33/33` targeted Tier-1 unit & contract tests PASS across `6` suites, `0` fail/err/skip, SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10626/`). |
| `1.0.108` | 2026-12-17 | Lane 1 Author (`ATT-10626`, `--as agent1`) | `ATT-10626` | Added `[Planned]` `TST-EXP-058` (`TST-EXP-058.1`–`.4`, `@Tst`-tagged, symmetric with `REQ-EXP-058`) covering 6-thread concurrent refresh serialization, refreshed credential persistence, transient vs permanent `DbxOAuthException` retry classification, and non-null diagnostic error formatting. |
| `1.0.107` | 2026-12-16 | Lane 1 Author (`ATT-10247`, `--as agent1`) | `ATT-10247` | Stage 6 Bounce 1/5 heal alignment on `[Verified]` `TST-EXP-057`: added `CountDownLatch` post-purge stream DB-write race regression test (`testClearSegmentsCacheMidStreamFetchPreventsPostPurgeStreamDbWrite`, `@Tst("TST-EXP-057.4")`), wired `StravaActivitySection.kt` to `getAllSegmentSummaries()` + `rethrowIfCancellation()`, and captured live `emulator-5554` verification screenshot (`ATT-10247_emulator_smoke.png`). |
| `1.0.106` | 2026-12-16 | Lane 1 Author (`ATT-10247`, `--as agent1`) | `ATT-10247` | Promoted `TST-EXP-057` (`TST-EXP-057.1`–`.4`, `@Tst`-linked across `SegmentsRepositoryHardeningTest.kt`, `SegmentsRepositorySyncTest.kt`, and `StravaSegmentsSyncWorkerTest.kt`) to `[Verified]` (`122/122` Tier-1 targeted & contract tests PASS across `15` suites, `0` fail/err/skip, SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10247/`). |
| `1.0.105` | 2026-12-16 | Lane 1 Author (`ATT-10247`, `--as agent1`) | `ATT-10247` | Added `[Planned]` `TST-EXP-057` (`TST-EXP-057.1`–`.4`, re-homed from `STB` to `EXP`) covering `SegmentsRepository` non-destructive Strava error preservation & single-pass `UNKNOWN` sync, off-Main-thread `init`/persistence & `StravaSegmentsSyncWorker` offload/retry/dedup, validated stream parsing with nullable altitude & `CancellationException` propagation, and serialized cache/purge non-resurrection & `resetForTesting()` scope cancellation (`ATT-10184` *G-01*..*G-04*). |
| `1.0.104` | 2026-12-15 | Lane 3 Author (`ATT-10547`, `--as agent1`) | `ATT-10547` | Stage 6 Bounce 1/5 heal alignment on `[Verified]` `TST-EXP-056`: added enabled `resumeOrStartActiveSession` (reuse + crash `.tmp` salvage) and concurrent stop/start `CountDownLatch`/`sessionGeneration` fencing tests in `RadarRawTelemetryRecorderTest` (`8/8`), added BLE V2 5/6-byte status frame capture assertions in `BTLERadarDeviceTest` (`75/75`), added `resetClockProvidersForTest()` cleanup in `@After`/`finally` across radar raw tests, and included `.recovered.tmp` in `RawSensorSidecarFiles.getAllSidecarAndTmpFiles()` (`15` cascade paths, `150/150` Tier-1 PASS across `10` suites). |
| `1.0.103` | 2026-12-14 | Lane 3 Author (`ATT-10547`, `--as agent1`) | `ATT-10547` | Promoted `TST-EXP-056` (`.1`–`.4`) to `[Verified]` (`148/148` Tier-1 targeted & contract tests PASS across `10` suites: `RadarRawTelemetryRecorderTest` `6/6`, `RadarRawSidecarRecoveryTest` `3/3`, `RawSensorSidecarFilesTest` `3/3`, `BTLERadarDeviceTest` `75/75`, `ANTBikeRadarDeviceTest` `25/25`, `PolarRawTelemetryPrunerTest` `8/8`, `RawSensorFileExporterTest` `7/7`, `SensorDiagnosticBundlePackagerTest` `2/2`, `ArchitectureConformanceContractTest` `16/16`, `DetailedDesignParityContractTest` `3/3`; `0` fail/err/skip; live `emulator-5554` boot smoke `CRASH_LOGCAT_CLEAN` + `ATT-10547_emulator_smoke.png`; `docs/engineering/test_evidence/tickets/ATT-10547/`). |
| `1.0.102` | 2026-12-14 | Lane 1 Author (`ATT-10547`, `--as agent1`) | `ATT-10547` | Gate 3 (`ATT-10556`) Rev 1 test-spec alignment on `[Planned]` `TST-EXP-056`: added concurrent mid-salvage `salvagedFrameSeqOffset` monotonicity test, `isSessionActiveOrDraining` active `.tmp` export/bundle salvage guard, `ANTBikeRadarDevice` `isRecordingActive()` zero-overhead opt-out + `@JvmOverloads` checks, `.salvage`/`.recovered.tmp` pruning/baseName parity, and unparsed BLE V1 hex capture. |
| `1.0.101` | 2026-12-14 | Lane 1 Author (`ATT-10547`, `--as agent1`) | `ATT-10547` | Added `[Planned]` `TST-EXP-056` (`.1`–`.4`, symmetric with `REQ-EXP-056`) covering opt-in zero-overhead guard, bounded backpressure & atomic finalization, BLE V2/V1 & ANT+ `0x30`/`0x31` 18-col capture, `.tmp` crash salvage, `RawSensorSidecarFiles` export/pruning/cascade-deletion/diagnostic-ZIP parity, disconnect/transport-switch resilience, and LoC/SWE.3 contract tests. |
| `1.0.100` | 2026-12-14 | Lane 1 Author (`ATT-10487`, `--as agent1`) | `ATT-10487` | Promoted `TST-DAT-011` to `[Verified]` (`139/139` PASS across 15 targeted unit & Compose UI suites incl. `KnownLocationsDatabaseManagerTest` `21/21`, `KnownLocationsRepositoryTest` `15/15`, `KnownLocationsManualCalibrationTest` `2/2`, `RoutesDatabaseManagerOptimizationTest` `4/4`, `WorkoutSummariesDatabaseManagerTest` `10/10`, `WorkoutDeletionCoordinatorTest` `6/6`, `RoutesRepositorySyncTest` `13/13`, `RoutesRepositoryActiveNavigationTest` `5/5`, `PersistenceSqliteIntegrationTest` `6/6`; `0` fail/err/skip; `:app:detekt` `0` findings; `0` compiler warnings on modified files; `docs/engineering/test_evidence/tickets/ATT-10487/`). |
| `1.0.99` | 2026-12-14 | Lane 1 Author (`ATT-10487`, `--as agent1`) | `ATT-10487` | Updated `TST-DAT-011` (`[Planned]`, `.1`–`.3`) for `ATT-10487`: verify `RoutesDatabaseManager.getAllRouteStartLocations()`, 0-start orphan pruning, Route start-point exemption, fail-safe DB unavailability/throw guard, post-workout/route deletion reconciliation triggers, and `0 Starts` on manual creation (`+` FAB / Cockpit calibration). |
| `1.0.98` | 2026-12-12 | Lane 2 Author (`ATT-10200`, `--as agent1`) | `ATT-10200` | Promoted `TST-MIG-067` (`.1`–`.5`) to `[Verified]` (`BackupRestoreSecurityAndResilienceTest`, `ImportBackupTabsCloudGatingAndUiTest`, `BackupRestoreInteractionQueueTest`, `SafDirectoryScannerTest`, `HardcodedStringsAndUnitsContractTest`, `TranslationParityTest` `9/9` locales, `AutoImportLocalizationTest`, `AndroidViewModelReflectionContractTest`, `ArchitectureConformanceContractTest`, and dependent migration suites PASS, `0` fail/err/skip; `:app:detekt` `0` findings; `0` production compiler warnings; live `emulator-5554` 4-tab verification `CRASH_LOGCAT_CLEAN` + `Rule 8.5`-inspected screenshots; `auto_gate.py` SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10200/`). |
| `1.0.97` | 2026-12-12 | Lane 2 Author (`ATT-10200`, `--as agent1`) | `ATT-10200` | Gate 3 (`ATT-10468`) Rev 1 alignment on `[Planned]` `TST-MIG-067`: added control-char, `C:evil.fit` vs ISO-timestamp, and dangling-symlink tests, flat-dir `SafDirectoryScanner` `ensureActive()` cancellation test, `UiState.Progress(1, 0, ...) -> 0f` assertion, `createBackup`/`restoreFrom*` error-state & `Unit`-return tests, and `ImportMappingDialog` disabled-`OK`-until-loaded assertion. |
| `1.0.96` | 2026-12-12 | Lane 2 Author (`ATT-10200`, `--as agent1`) | `ATT-10200` | Added `[Planned]` `TST-MIG-067` (`.1`–`.5`, symmetric with `REQ-MIG-067`) covering SAF path-traversal rejection & temp cleanup, `interactionSemaphore` cancellation & atomic queue CAS, Turkish `.FIT` parity & `CancellationException` propagation, decoupled cloud tab gating, Main-thread `onBackupReady`, NaN-safe progress, non-1970 timestamp, off-Main Compose/SAF I/O, keyed `ImportMappingDialog`, and 9-locale `strings_migration.xml` parity. |
| `1.0.95` | 2026-12-11 | Lane 1 Author (`ATT-10199`, `--as agent1`) | `ATT-10199` | Promoted `TST-MIG-066` (`.1`–`.6`) to `[Verified]` (`134/134` Tier-1 targeted & contract tests PASS across `25` suites, `0` fail/err/skip, live `emulator-5554` boot smoke `0` crashes, `verify_requirement_governance.py` exit `0`, SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10199/`). |
| `1.0.94` | 2026-12-11 | Lane 1 Author (`ATT-10199`, `--as agent1`) | `ATT-10199` | Gate 3 (`ATT-10455`) Rev 1 test-spec alignment on `[Planned]` `TST-MIG-066`: added `*.xml.bak`/XXE/malformed-XML/modify-only rewrite checks, `swapStarted` pre-swap guard & `recordPhaseOrThrow()` failure tests, primary-vs-cache rollback selection, `10 MB` `CountingInputStream` ratio floor & regular-file duplicate checks, and `WorkoutRepository` `hadFailure` marker retention check. |
| `1.0.93` | 2026-12-11 | Lane 1 Author (`ATT-10199`, `--as agent1`) | `ATT-10199` | Added `[Planned]` `TST-MIG-066` (`.1`–`.6`, symmetric with `REQ-MIG-066`) covering clobber-free XML sanitization, durable climbs backfill marker, lock/space-guarded full restore, non-destructive emergency rollback retention, atomic `RestoreJournalManager`, fail-closed `DatabaseSchemaRegistry`, and `SecureZipExtractor` duplicate/ratio bomb checks. |
| `1.0.92` | 2026-12-11 | Lane 2 Author (`ATT-10198`, `--as agent1`) | `ATT-10198` | Added and promoted `TST-MIG-065` (`.1`–`.6`) to `[Verified]` (`112/112` Tier-1 targeted & contract tests PASS across `19` suites, `0` fail/err/skip, `check_static_analysis_baselines.py --require-pmd` PASS, SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10198/`). |
| `1.0.91` | 2026-12-11 | Lane 1 Author (`ATT-10193`, `--as agent1`) | `ATT-10193` | Promoted `TST-EXP-055` (`.1`–`.5`) to `[Verified]` after `132/132` targeted Tier-1 tests PASS across `12` suites (`0` fail/err/skip), `:app:pmdMain` PASS (`app/pmd-baseline.xml` `62 -> 60`), `verify_requirement_governance.py` exit `0`, and SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10193/`. |
| `1.0.90` | 2026-12-11 | Lane 1 Author (`ATT-10193`, `--as agent1`) | `ATT-10193` | Gate 3 (`ATT-10453`) Rev 1 test-spec alignment on `[Planned]` `TST-EXP-055`: added initial sport-type PUT failure short-circuit, upload-status & mid-poll `AuthError`/`NotFound`/`ClientError` abort matrix, concurrent `tryAcquireSync`/`releaseSync` ordering, `Throwable -> RETRYABLE_FAILURE` non-stale-success check, 1-arg `fillDbFromJsonObject` compat, and `app/pmd-baseline.xml` pruning check. |
| `1.0.89` | 2026-12-11 | Lane 1 Author (`ATT-10193`, `--as agent1`) | `ATT-10193` | Added `[Planned]` `TST-EXP-055` (`.1`–`.5`) covering `StravaUploader` non-destructive error classification/cancellable polling/v2 duplicate persistence/localized radar dedup/duplicate flags and `StravaEquipmentSynchronizeThread`/`EquipmentRepository`/`StravaEquipmentSyncWorker` hardening (`G-03`, `G-09`). |
| `1.0.88` | 2026-12-09 | Lane 1 Author (`ATT-10134`, `--as agent1`) | `ATT-10134` | Re-promoted `TST-DAT-044` (`TST-DAT-044.4` refined) to `[Verified]` after `RoutesDatabaseManagerTTLTest` (`6/6` PASS incl. `testOnUpgradeFromVersion2_callsOnCreateAndReturnsWithoutRedundantAlterTable_TST_DAT_044_4`) and `159/159` Tier-1 tests PASS across `23` suites (`docs/engineering/test_evidence/tickets/ATT-10134/`). |
| `1.0.87` | 2026-12-09 | Lane 1 Author (`ATT-10134`, `--as agent1`) | `ATT-10134` | Refined `TST-DAT-044.4` (`[Planned]`, Gate 3 `ATT-10341` Chesterton's Fence): narrowed `RoutesDatabaseManagerTTLTest` destructive early-return test from `v4->11` to incompatible `v2->11` (`oldVersion < 3`), while `v3`/`v4` non-destructive upgrade is verified under `TST-STB-049.4`. |
| `1.0.86` | 2026-12-08 | Lane 3 Author (`ATT-10079`, `--as agent1`) | `ATT-10079` | Updated and verified `TST-DAT-022`, `TST-DAT-013`, and `TST-DAT-014` (`[Verified]`) for canonical GoldenCheetah `Sport`/`SubSport` tags, FIT Gravel/MTB/Hike/Walk sport/subsport mapping, `Sport.HIKING` FIT import symmetry, 9-locale aliases, and `VirtualRide`/`VirtualRun` indoor precedence (`ExportSportMapperTest` `6/6`, `GCFileWriterTest` `6/6`, `FitFileWriterTest` `21/21`, `FitSportMappingTest` `6/6`, `RepositoryEngineCleanlinessContractTest` `9/9` = `48/48` targeted PASS; `:app:detekt` `0` findings; `auto_gate.py` dependent regression gate & SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10079/`). |
| `1.0.83` | 2026-12-01 | Lane 3 Author (`ATT-8191`, `--as agent1`) | `ATT-8191` | Stage 6 Bounce 1/5 & 2/5 heal on `TST-EXP-054`: added `TCXFileWriterLapTest.kt` (`5/5`, 0-based single/multi-lap TCX XML) and `TrackerServiceMultiSensorSummaryTest.kt` (`4/4`, derived/explicit/invalid VR fallback) to `Test Code`, added 3-lap empty-middle-lap non-stealing + multi-lap walking/partial-RD isolation regression tests in `FitRunningDynamicsRoundTripTest.kt` (`5/5`), and refreshed SHA-256 `auto_gate.py` bundle (`3,110/3,110` Android tests across `415` suites + `15/15` Python tests PASS). |
| `1.0.82` | 2026-12-01 | Lane 1 Author (`ATT-8191`, `--as agent1`) | `ATT-8191` | Promoted `TST-EXP-054` (`.1`–`.5`) to `[Verified]` (`148/148` PASS across `22` suites incl. `RunningDynamicsFormattersAndMathTest` `5/5`, `LapsDbRunningDynamicsMigrationTest` `3/3`, `FitRunningDynamicsRoundTripTest` `3/3`, `LapsDatabaseManagerTest` `11/11`, `DatabaseMigrationIndexTest` `7/7`, `SqliteSchemaParityContractTest` `6/6`, `SensorCategoryAndSelectorContractTest` `4/4`, `SensorTypeUnitsContractTest` `2/2`, `ActivityTypeTest` `7/7`, `FitFileWriterTest` `20/20`, `FitWorkoutParserTest` `10/10`, `FitLosslessRoundTripTest` `9/9`, `WorkoutRepositoryProjectionTest` `5/5`, `TrackerServiceLapTest` `7/7`, `TrackerServiceMainThreadSqlOffloadTest` `5/5`, `DatabaseSchemaRegistryParityContractTest` `2/2`, `BackupMigrationCycleTest` `5/5`, `TranslationParityTest` `12/12`, `ArchitectureConformanceContractTest` `14/14`, `DetailedDesignParityContractTest` `3/3`, `InterfaceSignatureDriftContractTest` `3/3`, `TryWithResourcesCursorAuditTest` `5/5`; `0` fail/err/skip; `:app:detekt` `0` unbaselined findings; `:app:pmdMain` `0` new findings; live `emulator-5554` boot smoke `CRASH_LOGCAT_CLEAN` + `Rule 8.5` PNG inspected; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-8191/`). |
| `1.0.81` | 2026-12-01 | Lane 1 Author (`ATT-8191`, `--as agent1`) | `ATT-8191` | Gate 3 (`ATT-9985`) Rev 2 test-spec alignment on `[Planned]` `TST-EXP-054`: added `DatabaseMigrationIndexTest`, `LapsDatabaseManagerTest` (v4 + stubbed `AVG_*` cols), `SqliteSchemaParityContractTest`, `TrackerServiceLapTest`, `TrackerServiceMainThreadSqlOffloadTest`, distinct 0-based multi-lap (`lap 0` vs `lap 1`) FIT round-trip assertion, `GCTB` `> 100.0` rejection & `formatDominant` checks, `SensorType.getIconResId()` check, zero `.ui.*` import contract on `LapsDatabaseManager.java`, and `tracker_service.md` sync. |
| `1.0.80` | 2026-12-01 | Lane 1 Author (`ATT-8191`, `--as agent1`) | `ATT-8191` | Added `[Planned]` `TST-EXP-054` (`TST-EXP-054.1`–`TST-EXP-054.5`, symmetric with `REQ-EXP-054`) covering 5-metric Running Dynamics taxonomy/formatters/9-locale parity, automatic `VERTICAL_RATIO` derivation, real Robolectric `Laps.db` v3->v4 migration & `.attbackup`/extrema symmetry, lossless Garmin FIT SDK `RecordMesg`/`LapMesg`/`SessionMesg` export/import round-trip, and LoC/SWE.3/governance contracts. |
| `1.0.79` | 2026-11-28 | Lane 2 Author (`ATT-9817`, `--as agent1`) | `ATT-9817` | Promoted `TST-DAT-053` (`.1`–`.5`) to `[Verified]` (`21/21` targeted unit/migration/Compose/stress-locale/contract suites PASS, live `emulator-5554` v33→v34 migration & Light/Excluded+90d/Dark/`de` PNG inspection via `read_file`, `0` crashes/ANRs, SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9817/`). |
| `1.0.85` | 2026-12-04 | Lane 1 Author (`ATT-9911`, `--as agent1`) | `ATT-9911` | Stage 6 Bounce 1/5 heal: added `WorkoutMmpBenchmarkQueriesTest` (`8/8`) failed extremum insert (`-1L`) orphan/refresh-loop guard test and `WorkoutCropExtremaRecomputerTest` (`5/5`) space-separated `.SSS`/`+01:00` `parseUtcMillis` assertions (`71/71` targeted PASS, `0` fail/err/skip). |
| `1.0.84` | 2026-12-03 | Lane 1 Author (`ATT-9911`, `--as agent1`) | `ATT-9911` | Extended `TST-DAT-052` (`[Verified]`) with `ATT-9911` 20m MMP parity regression tests across `DatabaseBackfillManagerTest` (`9/9`), `WorkoutMmpBenchmarkQueriesTest` (`7/7`), `AthleteMmpBenchmarkQueriesTest` (`7/7`), `WorkoutRepositoryTimestampFallbackTest` (`6/6`), `WorkoutCropExtremaRecomputerTest` (`5/5`), and `AthleteProfileViewModelPmcDeletionTest` (`7/7`), plus `WorkoutSensorMergeIntegrationTest` (`7/7`), `BackupMigrationCycleTest` (`6/6`), `ArchitectureConformanceContractTest` (`14/14`), `AndroidViewModelReflectionContractTest` (`2/2`) (`70/70` PASS, `0` fail/err/skip, `emulator-5554` `CRASH_LOGCAT_CLEAN`, SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9911/`). |
| `1.0.78` | 2026-11-28 | Lane 2 Author (`ATT-9817`, `--as agent1`) | `ATT-9817` | Gate 3 (`ATT-9832`) Rev 2 test-spec alignment on `[Planned]` `TST-DAT-053`: added genuine pre-v34 `SqliteSchemaParityContractTest` + `WorkoutSummariesRaceResultsMigrationTest` + `WorkoutSummariesEpicMigrationTest` coverage, `LiveMmpCurveData.getBreakthroughs()` live-spike guard, `TrackingTabGridContent`/`TrackOnMapAftermathViewModel` wiring, `Rule 82` async hydration, and `pl` compact `360.dp`/`1.3x` checks. |
| `1.0.77` | 2026-11-28 | Lane 2 Author (`ATT-9817`, `--as agent1`) | `ATT-9817` | Added `[Planned]` `TST-DAT-053` (`TST-DAT-053.1`–`TST-DAT-053.5`, symmetric with `REQ-DAT-053`) covering duration-aware PR ceilings (`2500/1200/700/600 W`), real Robolectric SQLite v33->v34 `excludeFromPrs` migration & `onCreate`/`onUpgrade` parity, `WorkoutDataMapper` symmetry, `WorkoutMmpCurveCard`/`EditWorkoutScreen` toggle & reactive refresh, rolling `42d`/`90d`/`12m`/`All-Time` PR windows in `SettingsDataStore`/`LiveMmpCurveChart`/`WorkoutMmpCurveCard`, 9-locale parity, `de`/`pl` overflow guards, and live `emulator-5554` verification. |
| `1.0.76` | 2026-11-28 | Lane 1 Author (`ATT-9820`, `--as agent1`) | `ATT-9820` | Added and verified `TST-MIG-064` (`TST-MIG-064.1`–`TST-MIG-064.4`, symmetric with `REQ-MIG-064`): `88/88` targeted unit, integration & contract tests PASS across `15` suites (`WorkoutTimestampSanitizerTest` `6/6`, `WorkoutTimestampParserTest` `4/4`, `GpxWorkoutParserTest` `8/8`, `TcxWorkoutParserTest` `5/5`, `FitWorkoutParserTest` `8/8`, `LegacyImportEngineGpxTest` `6/6`, `LegacyImportEngineResultTest` `4/4`, `LegacyImportEngineSparseDataTest` `1/1`, `LegacyImportEngineFitTest` `4/4`, `LegacyImportEngineLapTest` `7/7`, `LegacyImportEnginePowerPeakTest` `1/1`, `WorkoutImportAtomicityTest` `10/10`, `FitLosslessRoundTripTest` `9/9`, `StravaBulkExportImporterTest` `6/6`, `RepositoryEngineCleanlinessContractTest` `9/9`; `0` fail/err/skip, `0` new compiler warnings). |
| `1.0.75` | 2026-11-27 | Lane 1 Author (`ATT-9778`, `--as agent1`) | `ATT-9778` | Stage 6 Bounce 1/5 heal: added 2 pure-JVM tests in `WorkoutSensorMergeEngineTest` (`8/8`: sparse missing-sensor non-shadowing & duplicate-timestamp split-record coalescing with atomic GPS) and 2 Robolectric SQLite tests in `WorkoutSensorMergeIntegrationTest` (`7/7`: `< 32`-beat RR merge without phantom `HRV_DFA_A1` and GPS-only merge onto `0 m` workout deriving geodesic distance & matching pre-existing cluster); `auto_gate.py` `296/296` PASS across `57` suites (`0` fail/err/skip) and refreshed SHA-256 bundle (`docs/engineering/test_evidence/tickets/ATT-9778/`). |
| `1.0.74` | 2026-11-27 | Lane 1 Author (`ATT-9778`, `--as agent1`) | `ATT-9778` | Promoted `TST-MIG-063` to `[Verified]` (`73/73` Tier-1 targeted unit, Robolectric SQLite integration & localization tests PASS across `12` suites: `WorkoutSensorMergeEngineTest` `6/6`, `WorkoutSensorMergeIntegrationTest` `5/5`, `BackupRestoreViewModelMergeTest` `4/4`, `BackupRestoreViewModelFitTest` `6/6`, `ExistingWorkoutsSnapshotTest` `6/6`, `LegacyImportEngineFitTest` `4/4`, `LegacyImportEngineDeduplicationTest` `9/9`, `LegacyImportEngineCloudRecoveryTest` `5/5`, `StravaBulkExportImporterTest` `6/6`, `AutoImportManagerTest` `8/8`, `AutoImportLocalizationTest` `2/2`, `TranslationParityTest` `12/12`; plus `ArchitectureConformanceContractTest` `11/11` & `RepositoryEngineCleanlinessContractTest` `9/9`; `3/3` safety linters PASS; live `emulator-5554` boot smoke `CRASH_LOGCAT_CLEAN` + `ATT-9778_emulator_boot.png`; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9778/`). |
| `1.0.73` | 2026-11-27 | Lane 2 Author (`ATT-9778`, `--as agent1`) | `ATT-9778` | Gate 3 (`ATT-9781`) Rev 2 test-spec alignment: added `Europe/Berlin` UTC FIT cross-format merge, HRV sample-column auto-provisioning, `STRAVA`/`UNWANTED`/`RAW_SENSOR` export status preservation, cycling-dynamics extrema, metadata-preserving cluster + `KnownLocationsRepository.recordWorkoutStart`, all-format single-file merge summary, Health Connect non-duplication on `MERGED`, and `WorkoutClusterEngine.kt` `+0 LoC` ratchet checks. |
| `1.0.72` | 2026-11-27 | Lane 2 Author (`ATT-9778`, `--as agent1`) | `ATT-9778` | Added `[Planned]` `TST-MIG-063` (`TST-MIG-063.1`–`TST-MIG-063.6`, symmetric with `REQ-MIG-063`) covering format-aware fast-skip & `FINISHED = 1` lookup, pure-JVM `±2 s` UTC alignment & Null-Island/partial-stream guards, real-SQLite atomic `ALTER TABLE`/sample/`WorkoutRr.db` merge & rollback, metadata immutability & analytics/GPS/cluster/cache resync, 9-locale `ImportStatus.MERGED` UX, and architecture/cleanliness/cursor contracts. |
| `1.0.71` | 2026-11-26 | Lane 2 Author (`ATT-9752`, `--as agent1`) | `ATT-9752` | Stage 6 Bounce 1/5 heal: added 3 regression tests in `PolarRawTelemetryRecorderTest` (`15/15`) covering pre-salvage initialized `ChannelClockAnchor` smooth progression, legacy v1 wildcard floor propagation to named devices, and trailing dirty `# metadata:` flush on `stop()` (`146/146` targeted core re-run, `auto_gate.py` `487/487` across `45` suites; refreshed SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9752/`). |
| `1.0.70` | 2026-11-26 | Lane 2 Author (`ATT-9752`, `--as agent1`) | `ATT-9752` | Promoted `TST-EXP-053` to `[Verified]` (`270/270` targeted Tier-1 unit & contract tests PASS across `24` suites incl. `PolarRawTelemetryRecorderTest` `12/12`, `PolarRawTelemetryReaderTest` `7/7`, `PolarDualImuBoundedHeapStressTest` `1/1`, `PolarOnlineStreamingBridgeTest` `64/64`, `PolarPmdStreamCoordinatorTest` `16/16`, `PolarOfflineCapabilityStoreTest` `9/9`, `PolarRawTelemetryPrunerTest` `6/6`, `OfflineTelemetryReplayHarnessTest` `19/19`, `DropboxUploaderRawSensorTest` `4/4`, `GoogleDriveUploaderRawSensorTest` `4/4`, `RawSensorFileExporterTest` `6/6`, `ArchitectureConformanceContractTest` `11/11`, `InterfaceSignatureDriftContractTest` `3/3`, `DetailedDesignParityContractTest` `3/3`; `0` fail/err/skip; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9752/`). |
| `1.0.69` | 2026-11-26 | Lane 3 Author (`ATT-9752`, `--as agent1`) | `ATT-9752` | Added `[Planned]` `TST-EXP-053` (`TST-EXP-053.1`–`TST-EXP-053.5`, symmetric with `REQ-EXP-053`) covering per-device `ChannelClockAnchor` discontinuity re-anchoring, concurrent H10/Verity Schema v2 `deviceId` isolation & pure-JVM v1/v2 reader, DIS `0x2A26` firmware + lazy/inline `# metadata:` enrichment, v1/v2 `.tmp` salvage & replay routing, `DropboxUploader` parity, and 60-min heap/LoC/signature/detailed-design contracts. |
| `1.0.68` | 2026-11-26 | Lane 1 Author (`ATT-9720`, `--as agent1`) | `ATT-9720` | Stage 6 Bounce 1/5 heal: added dedicated synchronous `filesDir` marker-file XML-preservation & rollback-accounting tests (`DatabaseBackfillManagerTest`) and full-restore marker + in-session incremental merge backfill test (`BackupMigrationCycleTest`), eliminated all 5 Kotlin warnings, and regenerated full `auto_gate.py` JUnit XML SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-9720/`). |
| `1.0.67` | 2026-11-26 | Lane 1 Author (`ATT-9720`, `--as agent1`) | `ATT-9720` | Promoted `TST-DAT-052` to `[Verified]` (`139/139` targeted Tier-1 unit, Robolectric SQLite/DataStore integration & contract tests PASS across `15` suites incl. `PowerPhysiologyCalculatorTest` `21/21`, `PostWorkoutFinalizerTest` `7/7`, `TrackerServiceFinalizationTest` `36/36`, `LegacyImportEnginePowerPeakTest` `1/1`, `LegacyImportEngineFitTest` `4/4`, `DatabaseBackfillManagerTest` `6/6`, `BackupMigrationCycleTest` `4/4`, `WorkoutSummariesDatabaseManagerTest` `9/9`, `TrackingViewModelMmpTest` `5/5`, `MainActivityLifecycleTest` `16/16`, `SlidingWindowPowerAccumulatorTest` `5/5`, `CyclingPowerMetricsDeviceMmpTest` `4/4`, `LiveMmpCurveChartTest` `5/5`, `ArchitectureConformanceContractTest` `11/11`, `TryWithResourcesCursorAuditTest` `5/5`; `0` fail/err/skip, `0` new warnings; live `emulator-5554` boot smoke `CRASH_LOGCAT_CLEAN` + `ATT-9720_startup_verify.png`; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9720/`). |
| `1.0.66` | 2026-11-26 | Lane 1 Author (`ATT-9720`, `--as agent1`) | `ATT-9720` | Added `[Planned]` `TST-DAT-052` (`TST-DAT-052.1`–`TST-DAT-052.5`, symmetric with `REQ-DAT-052`) covering pure-JVM spike-filtered full-window `computeMmpPeakPowers`, `PostWorkoutFinalizer` & `LegacyImportEngine` persistence, real Robolectric SQLite/DataStore batched crash-resumable `DatabaseBackfillManager` + `TrackingViewModel` reactive refresh, SQL `0 < value <= 2500` outlier guard, and architecture/cursor contracts. |
| `1.0.65` | 2026-11-26 | Lane 1 Author (`ATT-9711`, `--as agent1`) | `ATT-9711` | Stage 6 Bounce 1/5 heal: guarded monotonic `lastAltStepMs` in `advanceAltitudePredict`, added climb BARO-dropout tail-flush regression test & discriminative `ReplayConfig.altitudeRBaro` (`0.05` vs `25.0`) assertion (`92/92` targeted PASS across `7` suites incl. `OfflineTelemetryReplayHarnessTest` `17/17`; refreshed SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9711/`). |
| `1.0.64` | 2026-11-26 | Lane 1 Author (`ATT-9711`, `--as agent1`) | `ATT-9711` | Promoted `TST-EXP-052` to `[Verified]` (`91/91` targeted Tier-1 tests PASS across `7` suites incl. `OfflineTelemetryReplayHarnessTest` `16/16`, `OfflineReplayCliTest` `5/5`, `AltitudeAndSlopeDevice_ATTFusedTest` `26/26`, `KinematicAltitudeSlopeEkfTest` `19/19`, `ExtendedRtsAltitudeSlopeSmootherTest` `14/14`, `BarometricAltitudeFilterTest` `7/7`, `BarometricBucketDispersionTest` `4/4`; `0` fail/err/skip, `0` new warnings; live `:app:replayRawTelemetry` PASS on all 4 Pixel 10 sessions; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9711/`). |
| `1.0.63` | 2026-11-26 | Lane 1 Author (`ATT-9711`, `--as agent1`) | `ATT-9711` | Added `[Planned]` `TST-EXP-052` (`TST-EXP-052.1`–`TST-EXP-052.3`, symmetric with `REQ-EXP-052`) covering `:app:replayRawTelemetry` `bundleDebugClassesToRuntimeJar` dependency, 13-Hz barometric bucketing/slew/adaptive variance/standstill pinning/coarse-GNSS altitude gate, and `2.0 m` ascent/descent hysteresis + re-anchor reset + archived Pixel 10 `.truth.json` verification. |
| `1.0.62` | 2026-11-25 | Lane 3 Author (`ATT-9025`, `--as agent1`) | `ATT-9025` | Promoted `TST-DAT-051` to `[Verified]` (`106/106` targeted Tier-1 unit, Robolectric SQLite integration & contract tests PASS across `16` suites incl. `WorkoutSummariesRaceResultsMigrationTest` `4/4`, `WorkoutDeletionCascadeIntegrationTest` `6/6`, `BackupMigrationCycleTest` `4/4`, `FitLosslessRoundTripTest` `8/8`, `SqliteSchemaParityContractTest` `6/6`, `DatabaseMigrationIndexTest` `7/7`, `WorkoutSummariesEpicMigrationTest` `4/4`, `DatabaseSchemaRegistryParityContractTest` `2/2`, `RepositoryEngineCleanlinessContractTest` `9/9`, `ArchitectureConformanceContractTest` `11/11`, `DetailedDesignParityContractTest` `3/3`; `0` fail/err/skip, `0` new compiler warnings; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9025/`). |
| `1.0.61` | 2026-11-25 | Lane 3 Author (`ATT-9025`, `--as agent1`) | `ATT-9025` | Added `[Planned]` `TST-DAT-051` (`TST-DAT-051.1`–`TST-DAT-051.4`, symmetric with `REQ-DAT-051`) covering real Robolectric SQLite v32->v33 migration & `onCreate`/`onUpgrade` parity, `WorkoutDeletionCoordinator` single/bulk cascade delete, `WorkoutRepository` CRUD & nullability, full/incremental `.attbackup` preservation, Garmin FIT 2.0 developer fields `9..19` export/parse/import round-trip, and architecture/detailed-design contracts. |
| `1.0.60` | 2026-11-25 | Lane 3 Author (`ATT-8082`, `--as agent1`) | `ATT-8082` | Promoted `TST-EXP-051` to `[Verified]` (`251/251` targeted Tier-1 unit, Robolectric integration & contract tests PASS across `39` suites incl. `BaseExporterDownloadsTest` `5/5`, `ExportManagerFitTest` `9/9`, `ExportManagerTest` `4/4`, `FitFileWriterTest` `19/19`, `StravaUploaderTest` `11/11`, `StravaPhotoDownloadTest` `12/12`, `StravaUploaderNamingTest` `32/32`, `CloudHealthConnectIntegrationTest` `3/3`, `FitLosslessRoundTripTest` `7/7`; `0` fail/err/skip, `0` new compiler warnings; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-8082/`). |
| `1.0.59` | 2026-11-25 | Lane 3 Author (`ATT-8082`, `--as agent1`) | `ATT-8082` | Added `[Planned]` `TST-EXP-051` (`TST-EXP-051.1`–`TST-EXP-051.6`, symmetric with `REQ-EXP-051`) covering `FileFormat.STRAVA`/`.fit` MIME & `ExportManager` routing/invalidation, Garmin FIT SDK `FileIdMesg`/`DeviceInfoMesg` creator decode & Strava selective-upload privacy, `StravaUploader` `data_type="fit"` + legacy `.tcx` queue fallback, end-to-end integration/round-trip, and Human PO live barometric elevation verification. |
| `1.0.58` | 2026-11-25 | Lane 3 Author (`ATT-8100`, `--as agent1`) | `ATT-8100` | Promoted `TST-EXP-050` to `[Verified]` (`112/112` targeted Tier-1 unit, Compose UI & localization tests PASS across 10 suites incl. `StravaPhotoDownloadTest` `12/12` — with Bounce 1/5 `http://`, path-traversal, and non-image `Content-Type` rejection tests, `StravaSettingsDialogComposeTest` `2/2`, `StravaSettingsDialogContractTest` `3/3`, `WorkoutPhotoManagerTest` `11/11`, `StravaUploader*` `48/48`, `StravaActivitySectionTest` `25/25`, `TranslationParityTest` `11/11`; `0` fail/err/skip, `0` new warnings; live `emulator-5554` verification `CRASH_LOGCAT_CLEAN` + `Rule 8.5`-inspected screenshot; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-8100/`). |
| `1.0.57` | 2026-11-25 | Lane 3 Author (`ATT-8100`, `--as agent1`) | `ATT-8100` | Added `[Planned]` `TST-EXP-050` (`TST-EXP-050.1`–`TST-EXP-050.4`, symmetric with `REQ-EXP-050`) covering `StravaPhotoPreferences` & `StravaSettingsDialog` Compose UI toggle, Strava API v3 `/photos` + `photos_summary` parsing/storage/EXIF/coordinates, pre-/post-download deduplication, disabled privacy guard, and 9-locale parity. |
| `1.0.56` | 2026-11-25 | Lane 1 Author (`ATT-9019`, `--as agent1`) | `ATT-9019` | Promoted `TST-MIG-062` to `[Verified]` (`95/95` targeted Tier-1 unit, Compose UI & contract tests PASS across 16 suites incl. `WorkoutClusterCorridorScoringTest` `7/7`, `ClusterNamingDialogPathPreviewTest` `4/4`, `ClusterNamingDialogEscapeContractTest` `4/4`, `ClusterNamingDialogLabelsVisualContractTest` `5/5`, `PathPreviewMapBoundsTest` `8/8`, `UnifiedSpatialMarkersTest` `1/1`, `ArchitectureConformanceContractTest` `11/11`; `0` fail/err/skip, `0` new warnings; live `emulator-5554` verification `CRASH_LOGCAT_CLEAN` + `ATT-9019_import_backup_screen.png`; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9019/`). |
| `1.0.55` | 2026-11-25 | Lane 1 Author (`ATT-9019`, `--as agent1`) | `ATT-9019` | Added `[Planned]` `TST-MIG-062` (`TST-MIG-062.1`–`TST-MIG-062.3`, symmetric with `REQ-MIG-062`) covering `ClusterNamingDialog` `PathPreviewMap` + bounded `createSensorMarker` reuse, single-pass `samplePolylineStations` hoisting + `ClusterPreviewStationCache` reuse/invalidation/concurrency/parity, and live emulator smoke. |
| `1.0.54` | 2026-11-23 | Lane 1 Author (`ATT-9021`, `--as agent1`) | `ATT-9021` | Promoted `TST-DAT-050` to `[Verified]` (`120/120` targeted Tier-1 unit, Robolectric SQLite migration & contract tests PASS across 14 suites incl. `WorkoutSummariesEpicMigrationTest` `4/4`, `FitLosslessRoundTripTest` `7/7`, `WorkoutDataMappingSymmetryTest` `11/11`, `EditWorkoutViewModelTest` `18/18`, `SqliteSchemaParityContractTest` `6/6`, `DatabaseSchemaRegistryParityContractTest` `2/2`, `ArchitectureConformanceContractTest` `11/11`; `0` fail/err/skip, `0` new warnings; `3/3` safety linters PASS; live `emulator-5554` boot smoke `CRASH_LOGCAT_CLEAN` + `user_version = 32` + `ATT-9021_emulator_smoke.png`; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9021/`). |
| `1.0.53` | 2026-11-23 | Lane 1 Author (`ATT-9021`, `--as agent1`) | `ATT-9021` | Added `[Planned]` `TST-DAT-050` (`TST-DAT-050.1`–`TST-DAT-050.4`, symmetric with `REQ-DAT-050`) covering real Robolectric SQLite v31->v32 migration & `onCreate`/`onUpgrade` parity, `DatabaseSchemaRegistry` v32 sync, `WorkoutDataMapper` single/batch symmetry, `WorkoutRepository` + `EditWorkoutViewModel.updateIsEpic`/`mergeTelemetryPreservingUserEdits`, Garmin FIT 2.0 field 8 (`is_epic`) export/parse/import round-trip + third-party compatibility, and architecture/registry contracts. |
| `1.0.52` | 2026-11-23 | Lane 1 Author (`ATT-9607`, `--as agent1`) | `ATT-9607` | Promoted `TST-DAT-045` to `[Verified]` (`250/250` targeted Tier-1 unit, Robolectric SQLite integration & contract tests PASS across 54 suites incl. `WorkoutDeletionCascadeIntegrationTest` `4/4`, `AthleteProfileViewModelPmcDeletionTest` `5/5`, `TrackingViewModelMmpTest` `4/4`, `SportTypeViewModelRetiredTest` `3/3`, `WorkoutRepositoryConcurrencyTest`, `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`, `AndroidViewModelReflectionContractTest`, `SourceTextReadingAuditContractTest`; `0` fail/err/skip, `0` new warnings; `3/3` safety linters PASS; live `emulator-5554` boot smoke `CRASH_LOGCAT_CLEAN` + `ATT-9607_emulator_smoke.png`; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9607/`). |
| `1.0.51` | 2026-11-23 | Lane 1 Author (`ATT-9607`, `--as agent1`) | `ATT-9607` | Added `[Planned]` `TST-DAT-045` (`TST-DAT-045.1`–`TST-DAT-045.5`, strictly symmetric with `REQ-DAT-049`) covering end-to-end 7-DB + `.salvage` sidecar cascade, cold-start DB snapshot lookup, synchronous awaited bulk `deleteOldWorkoutsCascade`, `WorkoutClusterRepository` in-memory sync, unhydrated `AthleteProfileViewModel` PMC/Cardio/HRV recalculation, `TrackingViewModel`/`EquipmentViewModel`/`SportTypeViewModel`/`SportingJourneyViewModel` reactive cache invalidation, `REQ-STB-020.4` 1-Hz isolation, and architecture/reflection/detailed-design contracts. |
| `1.0.50` | 2026-11-23 | Lane 1 Author (`ATT-8135`, `--as agent1`) | `ATT-8135` | Promoted `TST-MIG-061` to `[Verified]` (`386/386` focused Tier-1 unit & contract tests PASS across 70 suites incl. `HrvRmssdCalculatorTest`, `BackupOrchestratorTest`, `BackupStagingReuseTest`, `AutoImportManagerTest`, `BackupImportSecurityTest`, `LegacyImportEngineCloudRecoveryTest`, `TrackpointXmlParserTest`, `TcxLeadingWhitespaceSanitizationTest`, `ArchitectureConformanceContractTest`; `0` fail/err/skip, `0` new warnings; `3/3` safety linters PASS; live `emulator-5554` boot smoke `CRASH_LOGCAT_CLEAN` + `ATT-8135_emulator_smoke.png`; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-8135/`). |
| `1.0.49` | 2026-11-23 | Lane 1 Author (`ATT-8135`, `--as agent1`) | `ATT-8135` | Added `[Planned]` `TST-MIG-061` (`TST-MIG-061.1`–`TST-MIG-061.5`, strictly symmetric with `REQ-MIG-061`) covering streaming TCX/GPX & `WorkoutParser` fidelity, `TcxTrackpointParser`/`TCXFileWriter.buildLap` removal, `HrvRmssdCalculator`, `AutoImportManager` Zip-Slip/zip-bomb rejection & rate-limit backoff, `executeBulkCloudRecovery` dedupe/skip/fail/cancellation counts, `BackupOrchestrator` parity, and single-unzip `.attbackup` staging reuse & cleanup. |
| `1.0.48` | 2026-11-23 | Lane 2 Author (`ATT-9013`, `--as agent1`) | `ATT-9013` | Promoted `TST-MIG-060` to `[Verified]` (`132/132` targeted Tier-1 tests PASS across 27 focused suites incl. `SilentImportClusterCreationTest` `4/4`, `TuningPreferencesDataStoreRoundTripTest` `3/3`, `ClusterTuningUiBehaviorTest` `1/1`, `TranslationParityTest` `11/11`; `0` fail, `0` err, `0` skip; `3/3` safety linters PASS; live `emulator-5554` verification `CRASH_LOGCAT_CLEAN` with `ATT-9013_cluster_tuning.png` & `ATT-9013_cluster_tuning_enabled.png`; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9013/`). |
| `1.0.47` | 2026-11-23 | Lane 2 Author (`ATT-9013`, `--as agent1`) | `ATT-9013` | Added `[Planned]` `TST-MIG-060` (`TST-MIG-060.1`–`TST-MIG-060.3`, symmetric with `REQ-MIG-060`) covering default preference & `ALL_KEYS` registration, silent SQLite cluster seeding/collision/title preservation/`AutoImportManager` behavior, Compose UI toggle in `PreImportTuningBottomSheet` & `ClusterTuningSection`, 9-locale parity, and live `emulator-5554` check. |
| `1.0.46` | 2026-11-23 | Lane 2 Author (`ATT-8103`, `--as agent1`) | `ATT-8103` | Promoted `TST-MIG-059` to `[Verified]` (`124/124` targeted Tier-1 unit, Compose UI & contract tests PASS across 16 suites incl. `ExportTabContentTest` `4/4`, `TranslationParityTest` `11/11`; `:app:compileDebugAndroidTestKotlin` PASS; live `emulator-5554` verification `CRASH_LOGCAT_CLEAN` + `Rule 8.5` PNG screenshots `ATT-8103_drawer.png` & `ATT-8103_export_tab.png`; SHA-256 evidence bundle). |
| `1.0.45` | 2026-11-23 | Lane 2 Author (`ATT-8103`, `--as agent1`) | `ATT-8103` | Added `[Planned]` `TST-MIG-059` (`TST-MIG-059.1`–`TST-MIG-059.3`, symmetric with `REQ-MIG-059`) covering 5-tab `ExportTabContent` Compose UI & immediate persistence, drawer consolidation / deep-link alias / dead-island removal, 9-locale parity, and live `emulator-5554` verification. |
| `1.0.44` | 2026-11-23 | Lane 2 Author (`ATT-9245`, `--as agent1`) | `ATT-9245` | Promoted `TST-EXP-049` to `[Verified]` (`9/9` targeted Tier-1 unit tests PASS across 2 suites: `CSVFileWriterTest` `6/6`, `TrackerServiceDeviceNameQuotingTest` `3/3`; `0` fail/err/skip, `0` new warnings). |
| `1.0.43` | 2026-11-23 | Lane 2 Author (`ATT-9245`, `--as agent1`) | `ATT-9245` | Added `[Planned]` `TST-EXP-049` (`TST-EXP-049.1`–`TST-EXP-049.2`, symmetric with `REQ-EXP-049`) verifying `_id`/`time` metadata export, `ALTITUDE (Topografische Höhe (DEM))` & nested-parentheses `INTEGER`/`DOUBLE` resolution, location suffixes, and zero `Log.w` `IllegalArgumentException` stack traces in `CSVFileWriterTest.kt`. |
| `1.0.42` | 2026-11-23 | Lane 2 Author (`ATT-9613`, `--as agent1`) | `ATT-9613` | Promoted `TST-EXP-048` to `[Verified]` (`45/45` targeted Tier-1 unit & contract tests PASS across 8 suites incl. `ExportManagerTest` `4/4`, `RawSensorFileExporterTest` `6/6`, `ExportManagerFitTest` `8/8`, `ExportManagerGoogleDriveTest` `2/2`, `ExportManagerDropboxGatingTest` `3/3`, `BaseExporterDownloadsTest` `5/5`, `PolarRawTelemetryPrunerTest` `6/6`, `ArchitectureConformanceContractTest` `11/11`; `0` new warnings; SHA-256 evidence bundle). |
| `1.0.41` | 2026-11-23 | Lane 2 Author (`ATT-9613`, `--as agent1`) | `ATT-9613` | Added `[Planned]` `TST-EXP-048` (`TST-EXP-048.1`–`TST-EXP-048.2`, strictly symmetric with `REQ-EXP-048`) verifying `FileFormat.isDerivedExportFile()`, selective derived-cache purge with byte-identical preservation of `.polar_raw.csv.gz`/`.phone_raw.csv.gz`/`.tmp` sidecars in `ExportManagerTest.kt`, and post-invalidation multi-sidecar export in `RawSensorFileExporterTest.kt`. |
| `1.0.40` | 2026-11-23 | Lane 2 Author (`ATT-9604`, `--as agent1`) | `ATT-9604` | Promoted `TST-EXP-047` to `[Verified]` (`88/88` targeted unit & contract tests PASS across 8 suites incl. `PhoneRawTelemetryReaderTest` `3/3`, `PhoneRawSidecarRecoveryTest` `4/4`, `SmartphoneRawTelemetryRecorderTest` `11/11`, `SpeedAndLocationDevice_ATTFusedTest` `37/37`, `SpeedAndLocationDeviceGoogleFusedTest` `7/7`, `OfflineTelemetryReplayHarnessTest` `11/11`, `OfflineReplayCliTest` `4/4`, `ArchitectureConformanceContractTest` `11/11`; live `:app:replayRawTelemetry` PASS; SHA-256 evidence bundle). |
| `1.0.39` | 2026-11-22 | Lane 2 Author (`ATT-9604`, `--as agent1`) | `ATT-9604` | Added `[Planned]` `TST-EXP-047` (`TST-EXP-047.1`–`TST-EXP-047.3`, strictly symmetric with `REQ-EXP-047`) covering 9-channel `GNSS`/`GNSS_FUSED` round-trip & salvage, concurrent GPS+ATTFused per-channel deduplication with interleaved Google Fused fixes, and backwards-compatible v1/provider-selectable offline replay + CLI tests. |
| `1.0.38` | 2026-11-22 | Lane 2 Author (`ATT-8128`, `--as agent1`) | `ATT-8128` | Stage 6 Bounce 1/5 heal: added non-UTC timezone ranking test in `SensorQuotaReconciliationManagerTest` (`13/13`), guarded `finally` cleanup test in `WorkoutRepositoryExtremaAndClusterTest` (`5/5`), and cross-locale `SensorType` test in `LiveWorkoutCardStateStoreTest` (`6/6`); `163/163` targeted tests PASS across 30 suites (`0` new warnings) + refreshed SHA-256 evidence bundle. |
| `1.0.98` | 2026-11-22 | Lane 2 Author (`ATT-8128`, `--as agent1`) | `ATT-8128` | Promoted `TST-DAT-044` to `[Verified]` (`215/215` PASS across 41 targeted unit & contract suites, `0` fail, `0` err, `0` skip, `0` new compiler warnings; `INSTALL_REQUIRED=true` live `emulator-5554` boot smoke `CRASH_LOGCAT_CLEAN` + `Rule 8.5` PNG bundled; SHA-256 evidence bundle). |
| `1.0.36` | 2026-11-22 | Lane 2 Author (`ATT-8128`, `--as agent1`) | `ATT-8128` | Added `[Planned]` `TST-DAT-044` (`TST-DAT-044.1`–`TST-DAT-044.5`, strictly symmetric `REQ-DAT-048`) covering SQLite null-safe summary getters, `LIMIT 1`/single-PRAGMA sample queries, cursor-safe `getCalibrationFactor` + fail-fast `setInt` + cross-locale UTC `LastActiveDateFormatter`, `paired = 1` SQL filtering, `RoutesDbHelper.onUpgrade` early return & single-read `duplicateRouteAsLocal`, numeric `isMinRelevant`, `SensorType`-keyed `ExtremaDataRow`, and single-reload cluster mutations. |
| `1.0.35` | 2026-11-22 | Lane 2 Author (`ATT-8127`, `--as agent1`) | `ATT-8127` | Stage 6 Bounce 1/5 heal: added mixed foreign+own, legacy signed-byte radar, and redefined `developerDataIndex` FIT tests (`FitWorkoutParserTest` `7/7`), >1 Hz sub-second GPX & `parseIsoToEpochMillis` tests (`GpxWorkoutParserTest` `6/6`, `WorkoutTimestampParserTest` `4/4`), `106/106` PASS across 14 suites, and `INSTALL_REQUIRED=true` live `emulator-5554` boot smoke (`0` crashes, `Rule 8.5` PNG bundled). |
| `1.0.34` | 2026-11-22 | Lane 2 Author (`ATT-8127`, `--as agent1`) | `ATT-8127` | Promoted `TST-MIG-058` to `[Verified]` (`98/98` targeted unit & contract tests PASS across 13 suites incl. `FitWorkoutParserTest` `4/4`, `FitLosslessRoundTripTest` `6/6`, `FitFileWriterRadarTest` `2/2`, `HrvPostWorkoutRecomputerTest` `14/14`, `GpxWorkoutParserTest` `5/5`, `GPXFileWriterTest` `5/5`, `HealthConnectRecordMapperTest` `10/10`, `ArchitectureConformanceContractTest` `11/11`; `0` new warnings; SHA-256 evidence bundle). |
| `1.0.33` | 2026-11-22 | Lane 2 Author (`ATT-8127`, `--as agent1`) | `ATT-8127` | Added `[Planned]` `TST-MIG-058` (`TST-MIG-058.1`–`TST-MIG-058.5`, strictly symmetric `REQ-MIG-058`) covering FIT epoch lap matching & `APP_ID` scoping, `HrvPostWorkoutRecomputer` `java.time` UTC parsing, `GpxWorkoutParser` peak `maxSpeed`, `GPXFileWriter` XML escaping & zero Lap DB queries, and `Locale.GERMANY` numeric calories in `HealthConnectRecordMapper`. |
| `1.0.31` | 2026-11-22 | Lane 3 Author (`ATT-8122`, `--as agent1`) | `ATT-8122` | Promoted `TST-MIG-057` to `[Verified]` (`94/94` targeted unit/contract tests PASS across 19 suites incl. `DatabaseSchemaRegistryParityContractTest` `2/2`, `BackupMigrationCycleTest` `3/3`, `ArchitectureConformanceContractTest` `11/11`, `JavaCoreMigrationStrategyContractTest` `5/5`; live `emulator-5554` boot smoke `0` crashes). |
| `1.0.30` | 2026-11-22 | Lane 3 Author (`ATT-8122`, `--as agent1`) | `ATT-8122` | Added `[Planned]` `TST-MIG-057` (`TST-MIG-057.1`–`TST-MIG-057.4`, strictly symmetric `REQ-MIG-057`) covering classpath-discovered 22-DB `DatabaseSchemaRegistry` parity, non-eager `DatabaseConnectionManager` quiescence, unmodified `.attbackup` restore cycle, and `ADR-001`/monolith contracts. |
| `1.0.29` | 2026-11-22 | Lane 1 Author (`ATT-6036`, `--as agent1`) | `ATT-6036` | Promoted `TST-DAT-043` to `[Verified]` in Stage 5 Bounce 1 after Gate 4 Bounce 1 (`ATT-9592`, `107/107` PASS) + Kotlin-first `BaseDatabaseManager.kt` conversion (`JavaCoreMigrationStrategyContractTest` `5/5` PASS, `416/416` targeted Tier-1 PASS across 40+ suites, `SqliteSchemaUtilsTest` `6/6` PASS, `auto_gate.py` `PASS` bundle `docs/engineering/test_evidence/tickets/ATT-6036/`, live `emulator-5554` boot smoke `0` crashes). |
| `1.0.28` | 2026-11-22 | Lane 1 Author (`ATT-6036`, `--as agent1`) | `ATT-6036` | Stage 6 Bounce 1 heal (`[Implemented]`): extended `SqliteSchemaUtilsTest` (`6/6` tests) with fail-fast strict `addColumnIfNotExists` (`SQLiteException` on missing table) and explicit `addColumnIfNotExistsLenient` tests. |
| `1.0.27` | 2026-11-22 | Lane 1 Author (`ATT-6036`, `--as agent1`) | `ATT-6036` | Promoted `TST-DAT-043` to `[Verified]` in Rule 7.5 Stage 5 reusing Gate 4 (`ATT-9588`) independently verified `262/262` PASS across 36 suites (`0` fail, `0` skip), `auto_gate.py` `PASS` bundle (`docs/engineering/test_evidence/tickets/ATT-6036/`), live `emulator-5554` boot smoke (`0` crashes), and `docs/engineering/walkthroughs/ATT-6036_walkthrough.md`. |
| `1.0.26` | 2026-11-22 | Lane 1 Author (`ATT-6036`, `--as agent1`) | `ATT-6036` | Promoted `TST-DAT-043` to `[Implemented]` with unit tests (`BaseDatabaseManagerTest`, `SqliteSchemaUtilsTest`, `DatabaseExtensionsTest`, `StreamSummaryCalculatorTest`, extended `TrackingViewsRepositoryTest`, 12 migrated reflection tests, and `ArchitectureConformanceContractTest` ratchets). |
| `1.0.25` | 2026-11-22 | Lane 1 Author (`ATT-6036`, `--as agent1`) | `ATT-6036` | Added `[Planned]` `TST-DAT-043` (`TST-DAT-043.1`..`TST-DAT-043.5`) for `REQ-DAT-047` verifying `BaseDatabaseManager<H>`, `SqliteSchemaUtils`, `DatabaseExtensions` + `mutateViewConfig`, per-caller Golden-Value `StreamSummaryCalculator` parity, and `TryWithResourcesCursorAuditTest` / `ArchitectureConformanceContractTest` contracts. |
| `1.0.24` | 2026-11-21 | Lane 2 Author (`ATT-6174`, `--as agent1`) | `ATT-6174` | Promoted `TST-MIG-056` to `[Verified]` in Rule 7.5 doc-only Stage 5 reusing Gate 4 (`ATT-9555`) independently verified `30/30` PASS across 4 suites (`0` fail, `0` skip) @ `993be8d5` and `docs/engineering/walkthroughs/ATT-6174_walkthrough.md`. |
| `1.0.23` | 2026-11-21 | Lane 2 Author (`ATT-6174`, `--as agent1`) | `ATT-6174` | Promoted `TST-MIG-056` to `[Implemented]` with unit tests (`LegacyImportEngineCloudRecoveryTest.testBulkRecoverFromDropbox_rejectsTraversalAndUnsafeNamesWhileRecoveringValidSibling_TST_MIG_056`, `BackupImportSecurityTest.testSanitizeDriveFileName_rejectsTraversalAndSeparators`). |
| `1.0.22` | 2026-11-21 | Lane 2 Author (`ATT-6174`, `--as agent1`) | `ATT-6174` | Added `[Planned]` `TST-MIG-056` (`TST-MIG-056.1`..`TST-MIG-056.3`) for `REQ-MIG-056` verifying mocked `DbxClientV2` Dropbox traversal rejection, `SecureZipExtractor.sanitizeDriveFileName` `\u0000`/`"."` hardening, and cleanliness/architecture contract parity. |
| `1.0.21` | 2026-11-21 | Lane 2 Author (`ATT-6170`, `--as agent1`) | `ATT-6170` | Promoted `TST-DAT-042` to `[Verified]` in Rule 7.5 doc-only Stage 5 reusing Gate 4 (`ATT-9533`) independently verified `25/25` PASS across 4 suites (`0` fail, `0` skip) @ `36609fff` and `docs/engineering/walkthroughs/ATT-6170_walkthrough.md`. |
| `1.0.20` | 2026-11-21 | Lane 2 Author (`ATT-6170`, `--as agent1`) | `ATT-6170` | Promoted `TST-DAT-042` to `[Implemented]` with unit tests in `WorkoutRepositoryExportStatusTest.kt` (`testLoadWorkout_cachedWorkout_preservesExportStatusesAndTransientFieldsWhileUpdatingDbFields_TST_DAT_042_1`, `testLoadWorkout_uncachedWorkout_insertsSortedDescendingAndEmitsInitialWorkout_TST_DAT_042_2`). |
| `1.0.19` | 2026-11-21 | Lane 2 Author (`ATT-6170`, `--as agent1`) | `ATT-6170` | Added `[Planned]` `TST-DAT-042` (`TST-DAT-042.1`..`TST-DAT-042.3`) for `REQ-DAT-046` verifying `WorkoutRepository.loadWorkout` preservation of `exportStatuses` and transient fields, `_initialWorkoutLoaded` emission, uncached descending insertion, and `WorkoutRepositoryBatchLoadTest` / `WorkoutDataMappingSymmetryTest` / `ArchitectureConformanceContractTest` parity. |
| `1.0.18` | 2026-11-21 | Lane B Author (`ATT-9349`, `--as agent1`) | `ATT-9349` | Promoted `TST-EXP-046` to `[Verified]` in Rule 7.5 doc-only Stage 5 reusing Gate 4 (`ATT-9476`) independently verified `56/56` PASS across 9 suites (`0` warnings) @ `d889e9ca` + live `:app:replayRawTelemetry` PASS (`9s`) / FAIL (`4s`), `--check-verified-evidence` EXIT `0`, and `docs/engineering/walkthroughs/ATT-9349_walkthrough.md`. |
| `1.0.17` | 2026-11-21 | Lane B Author (`ATT-9349`, `--as agent1`) | `ATT-9349` | Gate 4 (`ATT-9476`) revision: added `replay_veritySenseGyroOnlySidecar_preservesUnscaledDegPerSecAndRoutesSenseModel` verifying unscaled Verity gyro deg/s, `"Polar Sense ..."` model routing, and H10 external cadence wiring parity. |
| `1.0.16` | 2026-11-21 | Lane B Author (`ATT-9349`, `--as agent1`) | `ATT-9349` | Promoted `TST-EXP-046` to `[Implemented]` with pure-JVM suites (`PolarRawTelemetryReaderTest`, `OfflineTelemetryReplayHarnessTest`, `OfflineReplayCliTest`: `55/55` PASS across 9 suites + live `:app:replayRawTelemetry` PASS `exit 0` and FAIL `exit 1`). |
| `1.0.15` | 2026-11-21 | Lane B Author (`ATT-9349`, `--as agent1`) | `ATT-9349` | Added `[Planned]` `TST-EXP-046` (`TST-EXP-046.1`..`TST-EXP-046.4`) verifying pure-JVM Polar reader, deterministic multi-sidecar replay across all 9 production estimators, scorecard/diff/CSV/ground-truth assertions, and live `:app:replayRawTelemetry` Gradle CLI execution. |
| `1.0.14` | 2026-11-21 | Lane B Author (`ATT-9348`, `--as agent1`) | `ATT-9348` | Added & verified `TST-EXP-045` (`TST-EXP-045.1`..`TST-EXP-045.5`) for `REQ-EXP-045` (`141/141` PASS across 21 suites @ `94e7f204`, `3/3` linters PASS, live `emulator-5554` default-config `.phone_raw.csv.gz` verified). |
| `1.0.9` | 2026-11-21 | Lane C Author (`ATT-6038`, `--as agent1`) | `ATT-6038` | Added `[Planned]` `TST-DAT-041` (`TST-DAT-041.1`..`TST-DAT-041.5`) for `REQ-DAT-045` (`BatchMetadataLoader`, `<= 500`-chunked export/Strava queries, query-count contract, `fromCursor` delegation parity, and `ArchitectureConformanceContractTest`). |
| `1.0.10` | 2026-11-21 | Lane C Author (`ATT-6038`, `--as agent1`) | `ATT-6038` | Promoted `TST-DAT-041` to `[Implemented]` with unit tests (`ExportStatusBatchQueryTest.kt`, `ExportStatusDataProviderTest.kt`, `BatchMetadataLoaderTest.kt`, `WorkoutRepositoryBatchLoadTest.kt`, `WorkoutDataMappingSymmetryTest.kt`). |
| `1.0.11` | 2026-11-21 | Lane C Author (`ATT-6038`, `--as agent1`) | `ATT-6038` | Promoted `TST-DAT-041` to `[Verified]` in Rule 7.5 doc-only Stage 5 reusing Gate 4 (`ATT-9452`) `99/99` PASS across 18 suites @ `df4b48ee`, `--check-verified-evidence` `exit 0`, and `docs/engineering/walkthroughs/ATT-6038_walkthrough.md`. |
| `1.0.12` | 2026-11-21 | Lane C Author (`ATT-6038`, `--as agent1`) | `ATT-6038` | Stage 6 Bounce 1 remediation: aligned `TST-DAT-041` descriptions with `ExportStatusBatchQueryTest.kt`, `createGroupDataFromRows`/`createGroupDataFromEntries`, and added `BatchMetadataLoaderTest` empty-list/single-workout cases (`[Implemented]` for Gate 4 Bounce 1). |
| `1.0.13` | 2026-11-21 | Lane C Author (`ATT-6038`, `--as agent1`) | `ATT-6038` | Promoted `TST-DAT-041` to `[Verified]` in Rule 7.5 doc-only Stage 5 Bounce 1 reusing Gate 4 (`ATT-9463`) `33/33` PASS (`0` warnings) @ `34ef13d5` + `99/99` PASS @ `df4b48ee`. |
| `1.0.8` | 2026-11-21 | Lane B Flash (`ATT-6045`, `--as agent1`) | `ATT-6045` | Promoted `TST-MIG-055` to `[Verified]` in Rule 7.5 doc-only Stage 5 reusing Gate 4 (`ATT-9420`) `89/89` PASS across 20 suites + `4/4` linters PASS @ `529a9ee8`, `--check-verified-evidence` `exit 0`, and `docs/engineering/walkthroughs/ATT-6045_walkthrough.md`. |
| `1.0.7` | 2026-11-21 | Lane B Flash (`ATT-6045`, `--as agent1`) | `ATT-6045` | Promoted `TST-MIG-055` to `[Implemented]` following Stage 4 implementation and test additions (`WorkoutTimestampParserTest.kt`, `GpxWorkoutParserTest.kt`, `TcxWorkoutParserTest.kt`, `BaseExporterTest.kt`). |
| `1.0.6` | 2026-11-21 | Lane B Flash (`ATT-6045`, `--as agent1`) | `ATT-6045` | Added `[Planned]` `TST-MIG-055` verification suite (`TST-MIG-055.1`..`TST-MIG-055.3`) for `REQ-MIG-055` (multi-threaded GPX/TCX `java.time` parsing, DST/offset/fractional-second edge cases, and `BaseExporter` index-0 reads). |
| `1.0.5` | 2026-11-20 | Lane A Flash (`ATT-9150`, `--as agent1`) | `ATT-9150` | Promoted `TST-MIG-052` to `[Verified]` reusing Gate 4 verified SHA `aa9a407c` (`46/46` PASS across 7 suites, `Rule 7.5`). |
| `1.0.4` | 2026-11-20 | Lane A Flash (`ATT-9150`, `--as agent1`) | `ATT-9150` | Promoted `TST-MIG-052` to `[Implemented]` (`TcxImportStravaToggleTest`, `WorkoutSummariesDatabaseManagerApplyIdentityTest`). |
| `1.0.3` | 2026-11-20 | Lane A Flash (`ATT-9150`, `--as agent1`) | `ATT-9150` | Added `TST-MIG-052` (`[Planned]`) verifying empty-DB TCX opt-out preservation (`0`), `-1`/SQL `NULL` inference, `1` protection, and non-existent ID safety. |
| `1.0.2` | 2026-11-19 | AI Agent (`ATT-8325`) | `ATT-8325` | Promoted all 25 Stage 4 verified Data Migration & Export test specs (`TST-EXP-004`, `TST-MIG-001..008`, `TST-MIG-010..019`, `TST-MIG-025`, `TST-DAT-001`, `TST-EXT-001..002`, `TST-DAT-021`, `TST-DAT-032`) to `[Verified]` following deterministic 159/159 test execution. |
| `1.0.1` | 2026-11-19 | AI Agent (`ATT-8325`) | `ATT-8325` | Aligned `TST-MIG-004`, `TST-MIG-005`, `TST-MIG-008`, `TST-MIG-013`, `TST-MIG-015`, and `TST-DAT-021` with live implementation and `SourceTextReadingAuditContractTest` while keeping `[Implemented]` status pending Stage 5 evidence. |
| `1.0.0` | 2026-11-17 | AI Agent (`ATT-8164`) | `ATT-8164` | Added standardized `DOC-TST-MIG` work-product control header and Change History. |
