# Weekly Dual-Vendor Code & Architecture Review: `exporter, cloud & onlinecommunities` (`2026-KW50`)

**Document ID**: `DOC-REV-CODE-2026-12-06`  
**Version**: `1.0.0`  
**Status**: Reviewed  
**Approver**: Pending PO Sign-Off  

- **Date**: `2026-12-06`
- **Governing Ticket**: [ATT-10185](https://rainerblind.atlassian.net/browse/ATT-10185) (*[Verbesserung] Dual-Vendor Gemini and Claude Code Review - exporter, cloud & onlinecommunities (2026-KW50)*, Epic `ATT-232`, `tier-b`, `2 SP`)
- **Standard**: ASPICE 4.0 `SWE.2`, `SWE.3.BP4`, `SWE.4.BP2`, `SUP.1.BP1/BP3` | **Requirement**: `REQ-PRO-095`
- **Audited Subsystems**:
  - `app/src/main/java/com/atrainingtracker/trainingtracker/exporter/` (**26 production files, 7,354 LoC**)
  - `app/src/main/java/com/atrainingtracker/trainingtracker/cloud/` (**9 production files, 2,108 LoC**)
  - `app/src/main/java/com/atrainingtracker/trainingtracker/onlinecommunities/` (**14 production files, 1,699 LoC**)
  - **Total Production Audited**: **49 / 49 files (`11,161 LoC`)** + **55 / 55 direct unit test files (`17,388 LoC`)** + recent 15 commits (`b22f95be..6c859c1b`)
- **Audited Commit SHA**: `3241b367` (`sprint/2026-12-06_02_Spät`)
- **Gemini Model**: `Google Gemini 4 Neon (High)` (`gemini-4-neon-high`)
- **Claude Model**: `PENDING / EXTERNAL HANDOFF REQUIRED (claude-opus-5-5-high conv 025bfdb5 stalled at step_index=0 despite 100% quota)`
- **Review Status**: **`PENDING / EXTERNAL HANDOFF REQUIRED`** (`Rule 3.5` / `ATT-8426` / `ATT-10095`)

---

## 1. Dual-Vendor Provenance & Claude Non-Simulation Protocol (`Rule 3.5` / `ATT-8426` / `ATT-10095`)

| Pass | Vendor | Model | Status | Verifiable Provenance |
| :--- | :--- | :--- | :--- | :--- |
| **Pass A (Blind Audit)** | Google | **Gemini 4 Neon High** (`gemini-4-neon-high`) | `COMPLETED` | Lane 3 Author (`--as agent1`), conversation `ed77d1c8-2e92-4b32-8f5c-5f2568b692b0`. Complete 100% file-by-file blind audit of all **49/49** production files (`11,161 LoC`) and automated + targeted inspection of all **55/55** direct unit test files (`17,388 LoC`). All **13** findings (`G-01`..`G-13`) were frozen in `scratch/gemini_blind_notes.md` at `2026-12-06T20:22 CET` strictly prior to inspecting Pass B status or `/tmp/att10185_claude_blind_review.md`. |
| **Pass B (Independent Audit)** | Anthropic | **Claude Opus 5.5 High** (`claude-opus-5-5-high`) | **`PENDING / EXTERNAL HANDOFF REQUIRED`** | Independent blind audit conversation `025bfdb5-c41f-4c82-8837-3f82740a61e7` was spawned by the Coordinator at `2026-12-06T19:14:03Z` (`20:14:03 CET`) with active Anthropic quota (`100%`), instructed to write its blind report to `/tmp/att10185_claude_blind_review.md`. Verified at `2026-12-06T19:30:47Z` (`20:30:47 CET`, **`16m 44s`** elapsed): `/tmp/att10185_claude_blind_review.md` was not created and `transcript.jsonl` remained at **`1` line (`step_index=0`, `USER_INPUT` only)** due to an upstream Anthropic backend stall. Per `ATT-8426` and `ATT-10095`, **zero** Claude findings were simulated or fabricated, and status is truthfully recorded as **`PENDING / EXTERNAL HANDOFF REQUIRED`** (NOT `AUDITED_GEMINI_ONLY`, which is reserved strictly for verified `0%` Claude quota exhaustion). |

> **Severity Conflict Adjudication (`C49-10` / `ATT-10131`)**: Zero cross-vendor severity conflicts occurred because Pass B (`claude-opus-5-5-high`, `025bfdb5`) did not produce findings (`PENDING / EXTERNAL HANDOFF REQUIRED`). All 13 Gemini findings (`3 Critical`, `10 Major`, `0 Minor`) carry explicit severity rationales below and will be cross-adjudicated if an external Claude pass is later attached.

---

## 2. Audited Scope, Static Analysis Baselines & Test Evidence (`2026-KW50`)

### 2.1 Audited Production File Inventory (`49` Production Files, `11,161 LoC`)
- **`exporter/` root** (**11 files, 1,712 LoC**): `ExportManager.java` (530), `BaseExporter.java` (362), `SensorDiagnosticBundlePackager.kt` (230), `ExportWorker.kt` (186), `FileFormat.java` (107), `ExportInfo.kt` (85), `ExportType.java` (56), `ExportStatus.java` (43), `ExportStatusChangedBroadcaster.java` (39), `ExportConfig.kt` (37), `NotYetImplementedExporter.java` (37).
- **`exporter/db/`** (**2 files, 1,120 LoC**): `ExportStatusDatabaseManager.java` (741), `StravaUploadDbHelper.java` (379).
- **`exporter/uploader/`** (**3 files, 1,317 LoC**): `StravaUploader.kt` (1,029), `GoogleDriveUploader.kt` (170), `DropboxUploader.java` (118).
- **`exporter/writer/`** (**10 files, 3,205 LoC**): `FitFileWriter.kt` (1,216), `FitRaceResultCodec.kt` (391), `TCXFileWriter.kt` (378), `GCFileWriter.java` (279), `FitRunningDynamicsCodec.kt` (233), `BaseFileWriter.kt` (205), `CSVFileWriter.java` (199), `GPXFileWriter.java` (182), `Rfc4180CsvWriter.kt` (71), `RawSensorFileExporter.kt` (51).
- **`cloud/googledrive/`** (**5 files, 976 LoC**): `GoogleDriveClient.kt` (621), `GoogleDriveAuthManager.kt` (168), `GoogleDriveFolderCache.kt` (70), `GoogleDriveQueryBuilder.kt` (61), `GoogleDriveAuthErrorResolver.kt` (56).
- **`cloud/healthconnect/`** (**4 files, 1,132 LoC**): `HealthConnectRecordMapper.kt` (387), `HealthConnectManager.kt` (366), `HealthConnectHrvImporter.kt` (278), `HealthConnectWorkoutSyncWorker.kt` (101).
- **`onlinecommunities/strava/`** (**14 files, 1,699 LoC**): `StravaHelper.kt` (385), `StravaEquipmentSynchronizeThread.java` (270), `StravaDataPurgeManager.kt` (182), `StravaAuthRepository.kt` (140), `StravaOAuthStateManager.kt` (137), `StravaEquipmentSyncWorker.kt` (98), `StravaOAuthCallbackActivity.kt` (86), `StravaSyncScheduler.kt` (84), `StravaModels.kt` (71), `StravaDeauthorizationThread.java` (62), `StravaPhotoPreferences.kt` (53), `StravaSecurityMigration.kt` (49), `StreamType.java` (42), `StravaAuthViewModel.kt` (40).
- **Recent Delta Commits (`15` commits `b22f95be..6c859c1b`)**: `ATT-10032` (Triathlon FIT splits), `ATT-8191` (Running Dynamics FIT codec), `ATT-9971` (Health Connect sleep session), `ATT-9891` (Detekt ratchet), `ATT-9752` (raw sensor sidecars), `ATT-9025` (RaceResult FIT codec), `ATT-8082` (Strava FIT migration), `ATT-8100` (Strava photo download), `ATT-9021` (Epic FIT flag), `ATT-8135` (parsers), `ATT-9245` (CSV nested parens), `ATT-9613` (preserve `raw_sensor` on invalidation), `ATT-8130` (OpenCSV/legacy purge), `ATT-8127` (FIT epoch/APP_ID), `ATT-6034` (`StravaSyncScheduler`).

### 2.2 Static Analysis Baselines, Safety Linters & KW49/KW50 Test Evidence
- **Automated Safety Linters (`tools/lint_*.py`, `check_secrets_hygiene.py`)**:
  - `lint_cursor_safety.py`: **PASS**
  - `lint_lifecycle_safety.py`: **PASS**
  - `lint_safe_enum.py`: **PASS**
  - `check_secrets_hygiene.py`: **PASS** (`13,062` tracked files clean)
- **Static Analysis Baselines (Exact Slice Counts)**:
  - **`app/detekt-baseline.xml`**: **285 / 8,168** entries (`3.5%`) across 25 Kotlin files (`MaxLineLength`: 95, `MagicNumber`: 73, `ReturnCount`: 29, `TooGenericExceptionCaught`: 22, `CyclomaticComplexMethod`: 20, `NestedBlockDepth`: 14, `LongMethod`: 13, `ComplexCondition`: 7, `SwallowedException`: 5, `LoopWithTooManyJumpStatements`: 2, `NewLineAtEndOfFile`: 2, `ForbiddenComment`: 1, `UnusedParameter`: 1, `UnusedPrivateProperty`: 1). Top hotspots: `StravaUploader.kt` (76), `FitFileWriter.kt` (46), `GoogleDriveClient.kt` (29), `StravaHelper.kt` (22), `GoogleDriveUploader.kt` (18), `HealthConnectRecordMapper.kt` (16), `ExportWorker.kt` (11), `HealthConnectManager.kt` (10), `SensorDiagnosticBundlePackager.kt` (9), `HealthConnectHrvImporter.kt` (9).
  - **`app/lint-baseline.xml`**: **0 / 128** entries in this slice.
  - **`app/pmd-baseline.xml`**: **12 / 62 (`19.4%` of entire repo!)** entries in this slice (`CloseResource`: 2, `CompareObjectsWithEquals`: 1, `PreserveStackTrace`: 1, `UnusedLocalVariable`: 5, `UnusedPrivateField`: 2, `UnusedPrivateMethod`: 1).
- **KW49 Global Test & Kover Baseline (`docs/engineering/test_evidence/weekly_2026_KW49.md` / `.json`, `2026-12-05`)**:
  - Global unit suite: **9,762 / 9,762 PASS** (`0` failures, `0` errors, `0` skipped); global Kover: **`89.34%` Line / `69.67%` Branch**.
  - **Kover Governance Blindspot (`G-13`)**: `exporter/`, `cloud/`, and `onlinecommunities/` are omitted from `critical_packages` in `weekly_2026_KW49.json` (only `tracker`, `filters`, `devices`/`sensor` are gated).
- **Direct Slice Verification (`:app:detekt` + Targeted Slice Unit Tests on `3241b367`)**:
  - `:app:detekt`: **PASS** (`0` unbaselined code smells above `app/detekt-baseline.xml`).
  - Targeted unit tests (`./gradlew :app:testDebugUnitTest --rerun --tests "com.atrainingtracker.trainingtracker.exporter.*" --tests "com.atrainingtracker.trainingtracker.cloud.*" --tests "com.atrainingtracker.trainingtracker.onlinecommunities.*" --max-workers=2` via `--verify-warm`): **PASS — 54 suites, 359 / 359 tests passed** (`0` failures, `0` errors, `0` skipped; `exporter`: 34 suites / 223 tests, `cloud`: 10 suites / 75 tests, `onlinecommunities`: 10 suites / 61 tests).

---

## 3. Independent Vendor Findings Summary

### 3.1 Google Gemini Findings (`gemini-4-neon-high`) — **13 Findings (`3 Critical`, `10 Major`, `0 Minor`)**

#### `G-01` [Critical] — `ExportWorker` Cancellation Swallowing (`FINISHED_FAILED` Overwrite), Global `CropCoordinator.mutex` Cloud Lock Contention & Unstructured Heartbeat Scope
- **Files**: `exporter/ExportWorker.kt:94-101, :104-112, :114-117, :134-140`
- **Details**:
  1. `catch (t: Throwable)` (`:134`) catches `CancellationException`, writes `FINISHED_FAILED` to `ExportStatusDatabaseManager`, and cascades `markDependentUploadsFailed(...)`. When WorkManager cancels an in-flight job on `ExistingWorkPolicy.REPLACE` (crop/re-export) or preemption, the cancelled worker can overwrite the replacement job's `WAITING` status with `FINISHED_FAILED`.
  2. `CropCoordinator.mutex.withLock` (`:104`) wraps the entire `mExporter.export(mExportInfo)`, including multi-minute cloud/Strava network uploads and polling (`StravaUploader` up to ~2.8 min), blocking all concurrent exports and UI workout crops globally.
  3. Line `94` creates an unstructured `CoroutineScope(Dispatchers.IO).launch` heartbeat instead of a structured child coroutine; `isStopped` (`:114-117`) returns `Result.failure()` leaving the DB row stranded in `PROCESSING` until the 15-min stale healer runs.
- **Remediation**: `ATT-10191` (`Bug`, `tier-a`, `5 SP`, Epic `ATT-235`).

#### `G-02` [Critical] — `FitFileWriter` Swallowed `FileEncoder.close()` CRC/Header Exceptions & `BaseExporter.onFinished()` Triggering on Failed Exports
- **Files**: `exporter/writer/FitFileWriter.kt:84-107, :1133-1144, :1160-1163`, `exporter/BaseExporter.java:107-108, :205-217`, `exporter/writer/BaseFileWriter.kt:143-149`, `exporter/writer/CSVFileWriter.java:59-64`
- **Details**:
  1. `FitFileWriter.kt:1138-1144` catches and swallows exceptions from `encoder.close()` — where Garmin FIT SDK rewrites the header data length and appends the 2-byte CRC checksum — while keeping `success = true` and returning `ExportResult(true, false, ...)` for a corrupt `.fit` file (even though `FileEncoder.use` at `:84-107` was written specifically to propagate close errors and is never called!).
  2. `FitFileWriter.kt:1133-1136` catches all `Exception`s including `IOException` and forces `shallRetry = false`, breaking transient I/O retry semantics.
  3. `BaseExporter.java:107-108` invokes `onFinished(exportInfo)` unconditionally even when `doExport()` returns `ExportResult(false, ...)`, copying broken/stale files to Downloads; `BaseExporter.java:206-211` does not null-check `resolver.openOutputStream(targetUri)` (uncaught NPE leaves orphaned MediaStore entry); `CSVFileWriter.java:59-64` overrides `onFinished` bypassing `BaseFileWriter.isDownloadsCopySupported()` and privacy guards.
- **Remediation**: `ATT-10192` (`Bug`, `tier-a`, `5 SP`, Epic `ATT-281`).

#### `G-03` [Critical] — `StravaUploader` Destructive Local Record Deletion on Transient 429/5xx/Network Errors, Non-Cancellable Backoff Loops & Unminimized JSON Persistence
- **Files**: `exporter/uploader/StravaUploader.kt:54-61, :228-240, :249-255, :348-403, :431-437, :488-510, :605, :615-616, :645-673, :738-764`
- **Details**:
  1. `getStravaActivity()` / `updateStravaActivity()` collapse HTTP 404, 429, 5xx, 401, and `IOException` into `null` (`doUpdate` returns `shallRetry = false`). Then `doExport()` (`:238-239`) **blindly deletes the valid local Strava record (`deleteStravaWorkout`)** on ANY `doUpdate` failure (not just 404!) and falls through to `uploadToStrava()`, wiping local Strava links/achievements and risking duplicate uploads during transient outages.
  2. Polling loops (`:348-403`, `:492-504`) ignore `isCancelled()`, and `sleepStrategy` (`:54-61`) restores the interrupt flag without aborting — causing tight zero-backoff HTTP bursts on interruption; if `getStravaActivity()` returns `null` after `:503`, `:509-510` overwrites persisted Strava JSON in DB with `null`.
  3. Duplicate discovery (`:249-255`, `:431-437`) writes raw unminimized JSON before `doUpdate` (`REQ-EXP-013`), `:605` matches hardcoded `"📡 Radar:"` sentinel, and `:615-616` overwrites Strava `trainer`/`commute` flags even when `isDuplicate = true`.
- **Remediation**: `ATT-10193` (`Bug`, `tier-a`, `5 SP`, Epic `ATT-597`).

#### `G-04` [Major] — `ExportManager.invalidateWorkoutExport` Flipping `UNWANTED`/`RAW_SENSOR` to `WAITING`, Non-Atomic `ExportStatusDatabaseManager` Upserts, Missing Indexes & Blocking Unbounded `WorkManager.get()`
- **Files**: `exporter/ExportManager.java:125-173, :267-292, :353-364, :449`, `exporter/db/ExportStatusDatabaseManager.java:150-187, :400-424, :490-512, :599, :629, :671-682`, `exporter/ExportStatusChangedBroadcaster.java:29-38`
- **Details**:
  1. `invalidateWorkoutExport()` (`:355-360`) passes `exportType = null` with `EXPORT_STATUS = WAITING` for all `FileFormat`s, unconditionally overwriting disabled `UNWANTED` rows and `RAW_SENSOR` to `WAITING` (or inserting new `WAITING` rows).
  2. `ExportStatusDatabaseManager.healStaleProcessingRows()` (`:405`) invokes unbounded blocking `wm.getWorkInfosByTag(candidate.fileBaseName).get()` inside read methods (`getExportRows`, `getExportStatus`, `getExportAnswer`), risking thread starvation/ANRs, and matches workout-wide `fileBaseName` tag so an unrelated queued upload prevents healing a stranded `PROCESSING` format row.
  3. `ExportManager` table lacks indexes and `UNIQUE(FileBaseName, Type, Format)`; `updateExportStatus` does non-atomic update-then-insert outside a transaction; `newWorkout()` executes 32–47 separate SQLite write transactions; `recoverStuckGoogleDriveExports()` enqueues non-unique upload work without prerequisite file creation; `ExportManager.java:449` writes hardcoded German `"Interner Fehler bei Job-Erstellung"`; `ExportStatusChangedBroadcaster` lacks null guard for `@Nullable mContext`.
- **Remediation**: `ATT-10191` (`Bug`, `tier-a`, `5 SP`, Epic `ATT-235`).

#### `G-05` [Major] — `StravaUploadDbHelper` Broken v4→v5 Fallback Transaction Rollback & Missing Index/Null Guards
- **Files**: `exporter/db/StravaUploadDbHelper.java:48-54, :89-91, :108-129, :242-260, :290-305, :351-355`
- **Details**:
  1. In `onUpgrade` (`oldVersion == 4`, `:111-123`), the `catch (SQLException)` fallback drops & recreates the table without `db.setTransactionSuccessful()`, so `finally { db.endTransaction(); }` immediately rolls back the recreation and the subsequent `if (oldVersion < 6) migrateToMinimizedStravaActivity(db)` crashes on the missing `StravaActivity` column.
  2. `StravaUploads` lacks a `UNIQUE` index on `FileBaseName`; constructor (`:89`) is `public` bypassing `getInstance()`; `getActivityId()`/`getStravaActivityData()` run `SELECT *` and crash if `fileBaseName` is `null`.
- **Remediation**: `ATT-10191` (`Bug`, `tier-a`, `5 SP`, Epic `ATT-235`).

#### `G-06` [Major] — `GoogleDriveClient` Error-vs-NotFound Conflation (Duplicate Folders/Files), 401 `Response` Leak, Turkish `.FIT` Lowercase Bug & `GoogleDriveAuthManager` Unawaited `signOut`/`revokeAccess`
- **Files**: `cloud/googledrive/GoogleDriveClient.kt:114, :140-156, :182-193, :199-230, :277-308, :313-325, :327-347, :427, :479, :572-578, :592-602`, `cloud/googledrive/GoogleDriveAuthManager.kt:65-82, :75, :108, :146-167`, `exporter/uploader/GoogleDriveUploader.kt:77-87, :116-138, :159-169`
- **Details**:
  1. `findFolderIdByName()` and `findFileIdByName()` return `null` on HTTP 429/5xx/network errors — indistinguishable from "not found" — causing `ensureFolderHierarchy()` and `uploadOrOverwriteFile()` to create duplicate folders/files on Drive during transient hiccups; `ensureFolderHierarchy()` holds global `synchronized(hierarchyLock)` across blocking network I/O.
  2. `executeCallWithRetry()` (`:146-156`) leaks the HTTP 401 `Response` if `tokenRefresher.invoke()` throws; `createMultipartFile()` sends `MultipartBody.FORM` instead of Drive v3 `multipart/related`.
  3. `listFilesRecursivelyResult()` (`:427, :479`) uses default-locale `.lowercase()` — on Turkish (`tr`) devices, `".FIT".lowercase()` becomes `".fıt"`, silently skipping uppercase `.FIT` files during Drive restore!
  4. `GoogleDriveAuthManager.disconnect()` fires `client.signOut()` and `client.revokeAccess()` without awaiting their GMS `Task<Void>`s, never clears `globalFolderCache`, swallows `CancellationException` in `acquireBearerToken`/`disconnect`, and logs user email PII unconditionally (`:75, :108`).
  5. `GoogleDriveUploader` omits `isCancelled()` checks in multi-file loops, triggers global `ExportManager.recoverStuckGoogleDriveExports()` mid-upload while holding `CropCoordinator.mutex`, and duplicates `FileFormat.getMimeType()`.
- **Remediation**: `ATT-10195` (`Bug`, `tier-a`, `3 SP`, Epic `ATT-162`; cross-ref `ATT-10060`).

#### `G-07` [Major] — Health Connect `CancellationException` Swallowing (`9` Sites), Infinite Worker Retries, Binder IPC Batching, HRV `Infinity` Guard & `RecordMapper` DST/Streaming Issues
- **Files**: `cloud/healthconnect/HealthConnectManager.kt:134-175, :182-190, :261-263, :283-299, :337, :353-365`, `cloud/healthconnect/HealthConnectHrvImporter.kt:81-88, :133-169, :273`, `cloud/healthconnect/HealthConnectRecordMapper.kt:57, :62-74, :90-99, :110-115, :143-148, :293`, `cloud/healthconnect/HealthConnectWorkoutSyncWorker.kt:67-73, :95`
- **Details**:
  1. **9 `suspend` `catch (e: Exception)` blocks** across `HealthConnectManager` (6), `HealthConnectHrvImporter` (2), and `HealthConnectWorkoutSyncWorker` (1) swallow `CancellationException` (`syncWorkout` writes `FINISHED_FAILED` on cancel; worker returns `Result.retry()`).
  2. `HealthConnectWorkoutSyncWorker` (`:68, :72`) returns `Result.retry()` unconditionally on permanent errors (SDK unavailable, missing permission, sync disabled) with **zero `runAttemptCount` cap** (infinite retries!) and lacks `enqueueUniqueWork` deduplication.
  3. `HealthConnectManager.syncWorkoutAsync()` (`:187`) spawns an unstructured `CoroutineScope(Dispatchers.IO)` holding raw `context`; `insertOrUpdateRecords()` (`:353-365`) falls back to `updateRecords()` with empty `metadata.id` on ANY exception and sends all `allowedSeries` in one unbatched Binder IPC call (`TransactionTooLargeException` risk on long workouts).
  4. `HealthConnectHrvImporter.computeLogNormalRmssd()` (`:82`) admits `Double.POSITIVE_INFINITY` (missing `.isFinite()`), and pagination loops lack max-page guards; `HealthConnectRecordMapper` loads all samples into 7 simultaneous lists, uses `startTime` zone offset for `endZoneOffset` (DST mismatch), omits `Swimming` mapping, allows 7-day sample timestamps beyond `sessionRecord.endTime`, omits `.isFinite()` on `totalDistance`, and exposes public `runBlocking` overload.
- **Remediation**: `ATT-10196` (`Bug`, `tier-a`, `3 SP`, Epic `ATT-162`).

#### `G-08` [Major] — Strava OAuth Callback Login-DoS, Replay Race, Token Exposure, Year-2038 `Int` Expiry, Log Sanitization, `SecurityMigration` Empty-String Bug & `DataPurge` Gaps
- **Files**: `onlinecommunities/strava/StravaOAuthCallbackActivity.kt:51-67, :84`, `onlinecommunities/strava/StravaOAuthStateManager.kt:66, :90-110`, `onlinecommunities/strava/StravaAuthRepository.kt:40, :50-56, :91-104`, `onlinecommunities/strava/StravaHelper.kt:121-124, :216-220, :369-372`, `onlinecommunities/strava/StravaSecurityMigration.kt:37, :44-45`, `onlinecommunities/strava/StravaSyncScheduler.kt:53, :62`, `onlinecommunities/strava/StravaDataPurgeManager.kt:144-152, :160-180`
- **Details**:
  1. `StravaOAuthCallbackActivity` (`:51-58`) processes `?error=` and calls `clearState(this)` BEFORE validating `state`, allowing an unauthenticated local app to abort/DoS an in-flight OAuth session.
  2. `StravaOAuthStateManager.validateAndConsumeState()` (`:90-110`) is not `@Synchronized` (concurrent callback replay race) and does not reject negative clock skew (`now < timestamp`).
  3. `StravaAuthRepository` exposes raw `access_token` in `StravaAuthState.Success(token)` `data class`, swallows `CancellationException` (`:101`), and emits `Success` even if `StravaHelper.storeJSONData()` silently failed (`StravaHelper.kt:122`).
  4. `StravaHelper.kt:121` stores `EXPIRES_AT` via 32-bit `getInt()` (Year-2038 truncation), `sanitizeForLog()` (`:219`) misses JSON `"access_token":"..."` / `"refresh_token":"..."`, and lock-timeout `null` is misclassified as permanent auth failure.
  5. `StravaSecurityMigration` writes `""` instead of clearing tokens, breaking `getStravaAccessToken() != null` checks in `StravaSyncScheduler` & `StravaEquipmentSyncWorker`; `StravaSyncScheduler` lacks `coerceAtLeast(1L)` on `intervalDays`; `StravaDataPurgeManager` does not cancel queued `ExportWorker` Strava uploads or pending OAuth state and uses potentially expired cached token for remote revoke.
- **Remediation**: `ATT-10194` (`Bug`, `tier-a`, `3 SP`, Epic `ATT-597`; cross-ref `ATT-10059`).

#### `G-09` [Major] — `StravaEquipmentSynchronizeThread` & `StravaEquipmentSyncWorker` Missing HTTP Timeouts, Retired-Gear Reset, Fake Success Timestamp & Dispatcher/Retry Bugs
- **Files**: `onlinecommunities/strava/StravaEquipmentSynchronizeThread.java:84, :89-94, :123-157, :188-223, :225-248`, `onlinecommunities/strava/StravaEquipmentSyncWorker.kt:42, :50-73`
- **Details**:
  1. `getStravaFrameType()` (`:225-248`) uses raw `HttpURLConnection` with **zero connect/read timeouts** (infinite hang risk), skips HTTP status checks, and runs N+1 calls per bike.
  2. `fillDbFromJsonObject()` (`:188-216`) hardcodes `retired = false` (un-retiring retired Strava gear on every sync) and `catch (Exception e)` (`:218-220`) swallows parse/DB failures returning a fake success timestamp.
  3. Non-atomic `isSyncing()` check-then-set (`:89-94`), raw `mContext` held by `Thread` (`:84`), and 401/429 payloads without `"errors"` misreported as missing `profile:read_all`.
  4. `StravaEquipmentSyncWorker` runs blocking `StravaHelper.getRefreshedAccessToken()` (`:50`) BEFORE `withContext(Dispatchers.IO)` (`:56`), only retries on exact `"updating failed"`, has zero `runAttemptCount` cap, and swallows `CancellationException` (`:69`).
- **Remediation**: `ATT-10193` (`Bug`, `tier-a`, `5 SP`, Epic `ATT-597`).

#### `G-10` [Major] — Numerical (`NaN`/`Infinity`/FIT Range), Indoor GPS Privacy, Null-Island, Partial-File & 4× RAM Buffering Defects Across File Writers
- **Files**: `exporter/writer/FitFileWriter.kt:656-693, :755-760, :820-832, :907, :967-1066`, `exporter/writer/TCXFileWriter.kt:239-245, :271-280, :303, :315, :321, :352, :371-373`, `exporter/writer/GPXFileWriter.java:125-166`, `exporter/writer/GCFileWriter.java:128-146, :199-256`, `exporter/writer/CSVFileWriter.java:72-166`, `exporter/writer/BaseFileWriter.kt:181-188`, `exporter/SensorDiagnosticBundlePackager.kt:142, :166, :172-229`
- **Details**:
  1. `FitFileWriter` checks `!x.isNaN()` instead of `.isFinite()` (`+Infinity` crashes `.roundToInt()`), admits `hr in 1..299` exceeding FIT `UINT8_INVALID = 255`, omits cadence/power/temp clamps, and falls back to `sessionPedalAcc` on multi-lap empty laps (`:907` missing `laps.size == 1` guard).
  2. `TCXFileWriter` calls `.roundToInt()` on unguarded `cadence`/`power`, wraps deterministic `ParseException` as retryable `IOException`, and contains 4 `!!` unwraps.
  3. `GPXFileWriter` omits `!indoorTrainerSession` GPS suppression (leaking indoor GPS unlike GC/TCX/FIT), writes empty `<trkseg>` on GPS-less laps, and has unguarded `LAP_NR` lookup; `GPX`/`GC`/`TCX` omit `§5.9` Null-Island `(0.0, 0.0)` filtering; `CSV`/`GC`/`GPX` do not delete partial output files on non-cancel exceptions; `GCFileWriter` leaves `DEVICETYPE` JSON-unescaped, uses default-locale `String.format`, and `Math.round(NaN)` corrupts NaN to `0.0`; `BaseFileWriter` uses `indexOf(...) > 0` instead of `>= 0`.
  4. `SensorDiagnosticBundlePackager` buffers the entire 1-Hz samples CSV into 4× RAM (`StringBuilder` + `String` + `ByteArray`) instead of streaming into `ZipOutputStream`, swallows `CancellationException` (`:166`), omits `\r` in `escapeCsv`, and writes non-atomically.
- **Remediation**: `ATT-10192` (`Bug`, `tier-a`, `5 SP`, Epic `ATT-281`).

#### `G-11` [Major] — `DropboxUploader` Unpersisted Refreshed OAuth2 Credentials & Missing Cooperative Cancellation
- **Files**: `exporter/uploader/DropboxUploader.java:77-101`
- **Details**: `DbxClientV2` refreshes short-lived OAuth2 access tokens in-memory only and `DropboxUploader` never persists the refreshed `DbxCredential` back to `TrainingApplication` (causing redundant token refresh calls on every subsequent upload); multi-file `RAW_SENSOR` upload loop ignores `isCancelled()`.
- **Remediation**: `ATT-10195` (`Bug`, `tier-a`, `3 SP`, Epic `ATT-162`).

#### `G-12` [Major] — Layer Inversions (`§2.5`), Dead Island Classes (`§1.12`) & Monolith / PMD / Detekt Baseline Debt
- **Files**: `exporter/**`, `cloud/**`, `onlinecommunities/strava/StravaDeauthorizationThread.java` (62 LoC, deprecated `ProgressDialog`), `StravaAuthViewModel.kt` (40 LoC), `StreamType.java` (42 LoC), `app/detekt-baseline.xml` (285 entries), `app/pmd-baseline.xml` (12/62 = 19.4% of repo)
- **Details**:
  1. Upward layer inversions: `exporter/` & `cloud/` import `ui.aftermath.*` and `ui.components.export.*`; `ExportManager`, `CSVFileWriter`, `GCFileWriter`, `GPXFileWriter`, and `SensorDiagnosticBundlePackager` bypass repositories for raw SQLite cursors (`§2.5`, cross-ref `ATT-10139`).
  2. Three dead island classes with **0 production callers** (`§1.12`): `StravaDeauthorizationThread` (deprecated `ProgressDialog` window crash risk; only an unused import in `StravaSettingsDialog.kt`), `StravaAuthViewModel`, and `StreamType`.
  3. High static-analysis concentration: **285** Detekt baseline entries (`StravaUploader.kt` 76 / 1,029 LoC, `FitFileWriter.kt` 46 / 1,216 LoC, `GoogleDriveClient.kt` 29) and **12 / 62 (`19.4%`)** of repo-wide PMD baseline entries (including redundant `cursor.getCount()` in `CSVFileWriter.java:125` and dead `BaseExporter.getContentValues`/`getRelativePath`).
- **Remediation**: `ATT-10197` (`Verbesserung`, `tier-b`, `3 SP`, Epic `ATT-6033`; cross-ref `ATT-10139`).

#### `G-13` [Major] — Test Suite Validity, Low `@Tst` Traceability (`2/55`), `Thread.sleep` & Kover `critical_packages` Blindspot
- **Files**: `app/src/test/java/com/atrainingtracker/trainingtracker/{exporter,cloud,onlinecommunities}/**` (`55` test files, `17,388 LoC`), `onlinecommunities/strava/StravaHelperTest.kt`
- **Details**:
  - Only **2 / 55 (`3.6%`)** direct test files carry `@Tst(...)` method-level annotations; `StravaHelperTest.kt` contains `Thread.sleep`; 13 test files use private-field reflection (`getDeclaredField`); `exporter/`, `cloud/`, and `onlinecommunities/` are omitted from Kover `critical_packages` in `weekly_2026_KW49.json`; and key production failure modes (`G-01`..`G-10`) lack targeted regression coverage.
- **Remediation**: `ATT-10197` (`Verbesserung`, `tier-b`, `3 SP`, Epic `ATT-6033`).

### 3.2 Anthropic Claude Findings (`claude-opus-5-5-high`, `conv_id = 025bfdb5-c41f-4c82-8837-3f82740a61e7`)
- **Status**: **`PENDING / EXTERNAL HANDOFF REQUIRED`** (`claude-opus-5-5-high` conversation `025bfdb5-c41f-4c82-8837-3f82740a61e7` stalled at `step_index=0`, `1` line in `transcript.jsonl`, for `> 16 min` despite `100%` quota; `/tmp/att10185_claude_blind_review.md` absent). Per `Rule 3.5` / `ATT-8426`, zero Claude findings were simulated.

---

## 4. 100% Finding-to-Ticket Traceability Matrix (Zero Unmapped Findings)

All **13 / 13** findings (`3 Critical`, `10 Major`, `0 Minor`) are deduplicated against open Sprint/Backlog tickets and mapped **100%** to **7** Product Backlog tickets (`Rule 5.1`, Follow-up linked to `ATT-10185`, canonical Fibonacci SP `<= 5 SP`, explicit `customfield_10206` risk tiers, `add_to_sprint=False`):

| Finding ID | Severity | Vendor | Adjudication (`C49-10`) | Remediation Ticket | Type | Tier | SP | Epic | Cross-Refs |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :---: | :--- | :--- |
| **`G-01`** | Critical | Gemini | Gemini-only (Pass B pending) | **`ATT-10191`** | Bug | `tier-a` | 5 | `ATT-235` | — |
| **`G-02`** | Critical | Gemini | Gemini-only (Pass B pending) | **`ATT-10192`** | Bug | `tier-a` | 5 | `ATT-281` | — |
| **`G-03`** | Critical | Gemini | Gemini-only (Pass B pending) | **`ATT-10193`** | Bug | `tier-a` | 5 | `ATT-597` | — |
| **`G-04`** | Major | Gemini | Gemini-only (Pass B pending) | **`ATT-10191`** | Bug | `tier-a` | 5 | `ATT-235` | — |
| **`G-05`** | Major | Gemini | Gemini-only (Pass B pending) | **`ATT-10191`** | Bug | `tier-a` | 5 | `ATT-235` | — |
| **`G-06`** | Major | Gemini | Gemini-only (Pass B pending) | **`ATT-10195`** | Bug | `tier-a` | 3 | `ATT-162` | `ATT-10060` |
| **`G-07`** | Major | Gemini | Gemini-only (Pass B pending) | **`ATT-10196`** | Bug | `tier-a` | 3 | `ATT-162` | — |
| **`G-08`** | Major | Gemini | Gemini-only (Pass B pending) | **`ATT-10194`** | Bug | `tier-a` | 3 | `ATT-597` | `ATT-10059` |
| **`G-09`** | Major | Gemini | Gemini-only (Pass B pending) | **`ATT-10193`** | Bug | `tier-a` | 5 | `ATT-597` | — |
| **`G-10`** | Major | Gemini | Gemini-only (Pass B pending) | **`ATT-10192`** | Bug | `tier-a` | 5 | `ATT-281` | — |
| **`G-11`** | Major | Gemini | Gemini-only (Pass B pending) | **`ATT-10195`** | Bug | `tier-a` | 3 | `ATT-162` | — |
| **`G-12`** | Major | Gemini | Gemini-only (Pass B pending) | **`ATT-10197`** | Verbesserung | `tier-b` | 3 | `ATT-6033` | `ATT-10139` |
| **`G-13`** | Major | Gemini | Gemini-only (Pass B pending) | **`ATT-10197`** | Verbesserung | `tier-b` | 3 | `ATT-6033` | — |

**Unmapped Findings**: **0 / 13 (`100%` mapped)**.

---

## 5. Coverage Matrix Update
- Updated `exporter, cloud & onlinecommunities` in `docs/engineering/code_reviews/coverage_matrix.md` to `PENDING / EXTERNAL HANDOFF REQUIRED` (`2026-12-06`, SHA `3241b367`, `Gemini 4 Neon High`, `Claude Model: PENDING / EXTERNAL HANDOFF REQUIRED (claude-opus-5-5-high conv 025bfdb5 stalled at step_index=0 despite 100% quota)`), advancing `NEXT` to `segments & climbs`.

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.0` | 2026-12-06 | Lane 3 Author (`--as agent1`, Gemini 4 Neon High) | `ATT-10185` | Initial KW50 Code & Architecture Review for `exporter/`, `cloud/`, and `onlinecommunities/` (`49` production files / `11,161 LoC`, `55` test files / `17,388 LoC`), `13` Gemini findings mapped 100% to `ATT-10191`..`ATT-10197`, and truthful `PENDING / EXTERNAL HANDOFF REQUIRED` provenance for stalled Anthropic Claude Opus 5.5 High conversation `025bfdb5`. |
