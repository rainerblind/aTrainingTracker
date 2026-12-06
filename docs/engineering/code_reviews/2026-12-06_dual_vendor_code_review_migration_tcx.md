# Weekly Dual-Vendor Code & Architecture Review: `migration & tcx` (`2026-KW50`)

**Document ID**: `DOC-REV-CODE-2026-12-06-MT`  
**Version**: `1.0.0`  
**Status**: Reviewed  
**Approver**: Pending PO Sign-Off  

- **Date**: `2026-12-06`
- **Governing Ticket**: [ATT-10181](https://rainerblind.atlassian.net/browse/ATT-10181) (*[Verbesserung] Dual-Vendor Gemini and Claude Code Review - migration & tcx (2026-KW50)*, Epic `ATT-232`, `tier-b`, `2 SP`)
- **Standard**: ASPICE 4.0 `SWE.2`, `SWE.3.BP4`, `SWE.4.BP2`, `SUP.1.BP1/BP3` | **Requirement**: `REQ-PRO-095`
- **Audited Subsystems**:
  - `app/src/main/java/com/atrainingtracker/trainingtracker/migration/` (**37 production files, 13,745 LoC**; root: 30 files / 11,661 LoC, `parsers/`: 7 files / 2,084 LoC)
  - `app/src/main/java/com/atrainingtracker/trainingtracker/tcx/` (**3 production files, 1,369 LoC**; `model/`, `parser/`, `serializer/`)
  - **Total Production Audited**: **40 / 40 files (`15,114 LoC`)** + **84 / 84 direct unit test files (`24,279 LoC`)** + recent 15 commits (`d2fb2400..6c859c1b`)
- **Audited Commit SHA**: `9cccc9e3` (`sprint/2026-12-06_02_Spät`)
- **Gemini Model**: `Google Gemini 4 Neon (High)` (`gemini-4-neon-high`)
- **Claude Model**: `PENDING / EXTERNAL HANDOFF REQUIRED (Schicht-wide Anthropic backend outage: M405 7b948c13, M402 9d965cab, M402 025bfdb5 stalled at step_index=0 despite 100% quota)`
- **Review Status**: **`PENDING / EXTERNAL HANDOFF REQUIRED`** (`Rule 3.5` / `ATT-8426` / `ATT-10095`)

---

## 1. Dual-Vendor Provenance & Claude Non-Simulation Protocol (`Rule 3.5` / `ATT-8426` / `ATT-10095`)

| Pass | Vendor | Model | Status | Verifiable Provenance |
| :--- | :--- | :--- | :--- | :--- |
| **Pass A (Blind Audit)** | Google | **Gemini 4 Neon High** (`gemini-4-neon-high`) | `COMPLETED` | Lane 3 Author (`--as agent1`), conversation `85fbd349-d158-4d1a-90fa-e276387f54fe`. Complete 100% file-by-file blind audit of all **40 / 40** production files (`15,114 LoC`) and automated + targeted inspection of all **84 / 84** direct unit test files (`24,279 LoC`), yielding **11** code-grounded findings (`G-01`..`G-11`: `4 Critical`, `7 Major`, `0 Minor`). |
| **Pass B (Independent Audit)** | Anthropic | **Claude Opus 5.5 High / Sonnet 5.5 High** | **`PENDING / EXTERNAL HANDOFF REQUIRED`** | Across the entire `2026-12-06_02_Spät` Schicht (`16:52–21:20 CET`), all three independent Anthropic Claude probes — `claude-sonnet-5-5-high` (`7b948c13`, M405), `claude-opus-5-5-high` (`9d965cab`, M402), and `claude-opus-5-5-high` (`025bfdb5`, M402) — remained stalled at `step_index=0` despite `100%` weekly quota (`RISK-011` sustained upstream Anthropic backend outage). Per `Rule 3.5`, `ATT-8426`, and `ATT-10095`, **zero** Claude findings were simulated or fabricated, and status is truthfully recorded as **`PENDING / EXTERNAL HANDOFF REQUIRED`** (NOT `AUDITED_GEMINI_ONLY`, which is reserved strictly for verified `0%` Claude quota exhaustion). |

> **Severity Conflict Adjudication (`C49-10` / `ATT-10131`)**: Zero cross-vendor severity conflicts occurred because Pass B (Anthropic Claude) did not produce findings due to the sustained `RISK-011` upstream outage (`PENDING / EXTERNAL HANDOFF REQUIRED`). All 11 Gemini findings (`4 Critical`, `7 Major`, `0 Minor`) carry explicit impact/severity rationales below and will be cross-adjudicated once an external Claude pass is attached.

---

## 2. Audited Scope, Static Analysis Baselines & Test Evidence (`2026-KW50`)

### 2.1 Audited Production File Inventory (`40` Production Files, `15,114 LoC`)
- **`migration/` root** (**30 files, 11,661 LoC**): `ImportBackupTabsScreen.kt` (1,386), `LegacyImportEngine.kt` (1,328), `BackupRestoreViewModel.kt` (1,163), `ImportEngine.kt` (878), `WorkoutSensorMergeEngine.kt` (859), `StravaBulkExportImporter.kt` (493), `AutoImportTabContent.kt` (475), `StravaCsvParser.kt` (428), `AutoImportManager.kt` (427), `BackupTabContent.kt` (388), `BackupManager.kt` (357), `MigrationEngine.kt` (354), `CloudWorkoutSourceScanner.kt` (346), `SecureZipExtractor.kt` (303), `ExportTabContent.kt` (294), `StandaloneRaceImportHelper.kt` (269), `OrphanDataDiagnosticHelper.kt` (244), `ExistingWorkoutsSnapshot.kt` (225), `RestoreTabContent.kt` (215), `BackupOrchestrator.kt` (191), `GoogleDriveBackupManager.kt` (163), `SafDirectoryScanner.kt` (134), `BackupWorker.kt` (133), `DatabaseConnectionManager.kt` (112), `DropboxBackupManager.kt` (103), `RestoreJournalManager.kt` (97), `BulkImportBatchContext.kt` (91), `DatabaseSchemaRegistry.kt` (86), `ImportFileValidator.kt` (63), `FitSportMapper.kt` (56).
- **`migration/parsers/`** (**7 files, 2,084 LoC**): `FitWorkoutParser.kt` (656), `WorkoutTimestampSanitizer.kt` (442), `GpxWorkoutParser.kt` (394), `TcxWorkoutParser.kt` (337), `WorkoutTimestampParser.kt` (108), `ParsedWorkoutData.kt` (82), `WorkoutParser.kt` (65).
- **`tcx/`** (**3 files, 1,369 LoC**): `tcx/parser/TcxParser.kt` (760), `tcx/serializer/TcxSerializer.kt` (436), `tcx/model/TcxModels.kt` (173).
- **Recent Delta Commits (`15` commits `d2fb2400..6c859c1b`)**: `ATT-10032` (Triathlon race splits), `ATT-9911` (20m MMP parity), `ATT-9866` (manual race entry & standalone race import), `ATT-8191` (Running Dynamics FIT round-trip), `ATT-9944` (tracker decoupling), `ATT-9895` (workout pauses backup/merge), `ATT-9891` (Detekt ratchet), `ATT-9820` (`WorkoutTimestampSanitizer`), `ATT-9790`/`ATT-9791` (cluster scoring), `ATT-9799` (red destructive dialogs), `ATT-9778` (`WorkoutSensorMergeEngine`), `ATT-9745` (nav bar insets), `ATT-9720` (power peak backfill), `ATT-9025` (RaceResults).

### 2.2 Static Analysis Baselines, Safety Linters & KW49/KW50 Test Evidence
- **Automated Safety Linters (`tools/lint_*.py`, `check_secrets_hygiene.py`)**:
  - `lint_cursor_safety.py`: **PASS**
  - `lint_lifecycle_safety.py`: **PASS**
  - `lint_safe_enum.py`: **PASS**
  - `check_secrets_hygiene.py`: **PASS** (`13,067` tracked files clean)
- **Static Analysis Baselines (Exact Slice Counts — Lock-Considerate Baseline Audit)**:
  - **`app/detekt-baseline.xml`**: **475 / 8,168** entries (`5.8%`) across Kotlin files (`MaxLineLength`: 195, `MagicNumber`: 58, `LongMethod`: 39, `CyclomaticComplexMethod`: 35, `NestedBlockDepth`: 34, `ReturnCount`: 34, `TooGenericExceptionCaught`: 31, `WildcardImport`: 13, `LoopWithTooManyJumpStatements`: 8, `ComplexCondition`: 5, `LongParameterList`: 5, `SwallowedException`: 5, `UnusedParameter`: 5, `ThrowsCount`: 3, `LargeClass`: 2, `InstanceOfCheckForException`: 1, `TooManyFunctions`: 1, `UnusedPrivateMember`: 1). Top hotspots: `LegacyImportEngine.kt` (58), `ImportEngine.kt` (50), `WorkoutSensorMergeEngine.kt` (38), `FitWorkoutParser.kt` (34), `ImportBackupTabsScreen.kt` (30), `MigrationEngine.kt` (25), `BackupRestoreViewModel.kt` (24), `BackupManager.kt` (22), `StravaCsvParser.kt` (22), `TcxParser.kt` (18), `StravaBulkExportImporter.kt` (17), `SecureZipExtractor.kt` (16), `AutoImportManager.kt` (15), `BackupTabContent.kt` (14), `CloudWorkoutSourceScanner.kt` (14).
  - **`app/lint-baseline.xml`**: **0 / 128** entries in this slice.
  - **`app/pmd-baseline.xml`**: **0 / 62** entries in this slice (all 40 production files are Kotlin).
- **KW49 Global Test & Kover Baseline (`docs/engineering/test_evidence/weekly_2026_KW49.md` / `.json`, `2026-12-05`)**:
  - Global unit suite: **9,762 / 9,762 PASS** (`0` failures, `0` errors, `0` skipped); global Kover: **`89.34%` Line / `69.67%` Branch**.
  - **Kover Governance Blindspot (`G-11`)**: `migration/` and `tcx/` are omitted from `critical_packages` in `weekly_2026_KW49.json` (only `tracker`, `filters`, `devices`/`sensor` are gated).
- **Direct Slice Verification (`--verify-warm` Targeted Unit Tests on `sprint/2026-12-06_02_Spät`)**:
  - Targeted unit tests (`./gradlew :app:testDebugUnitTest --rerun --tests "com.atrainingtracker.trainingtracker.migration.*" --tests "com.atrainingtracker.trainingtracker.tcx.*" --max-workers=2` via `--verify-warm` at `91e85b63`): **PASS — 84 suites, 404 / 404 tests passed** (`0` failures, `0` errors, `0` skipped; `migration`: 81 suites / 393 tests, `tcx`: 3 suites / 11 tests; `BUILD SUCCESSFUL in 4m 36s`).

---

## 3. Independent Vendor Findings Summary

### 3.1 Google Gemini Findings (`gemini-4-neon-high`) — **11 Findings (`4 Critical`, `7 Major`, `0 Minor`)**

#### `G-01` [Critical] — `BackupOrchestrator` Holding `ReentrantLock` (`BackupManager.jvmLock`) Across `suspend` Cloud Uploads (Permanent Process-Lifetime Lock Leak), Backup WAL/Integrity Gaps & Cloud `CancellationException` Swallowing
- **Files**: `migration/BackupOrchestrator.kt:91-98, :150, :157`, `migration/BackupManager.kt:33-55, :118-123, :174-177, :246-267, :302-327`, `migration/BackupWorker.kt:52-58, :102`, `migration/DropboxBackupManager.kt:48-101`, `migration/GoogleDriveBackupManager.kt:121-161`
- **Details**:
  1. `BackupOrchestrator.executeBackupAndUpload()` acquires thread-affine `BackupManager.jvmLock` (`ReentrantLock`), then suspends inside `lock.use` across `DropboxBackupManager.uploadBackup()` and `GoogleDriveBackupManager.uploadBackup()` (`withContext(Dispatchers.IO)`). Resuming on another IO thread causes `BackupLock.close()` (`if (jvmLock.isHeldByCurrentThread) jvmLock.unlock()`) to skip unlock, **permanently deadlocking all subsequent backups (`LOCK_CONTENTION`) for the entire process lifetime**.
  2. `BackupManager.snapshotDatabasesViaVacuum()` fallback (`:246-253`) and unmanaged `.db` copy (`:257-267`) omit `-wal` files even if `checkpointWithRetry()` returns `false`; `verifySnapshotIntegrity()` (`:312`) returns `true` on empty cursor; live `shared_prefs/` and `datastore/` are zipped without snapshotting.
  3. All 5 `suspend` functions in `DropboxBackupManager` and `GoogleDriveBackupManager` swallow `CancellationException`; `DropboxBackupManager.downloadBackup` writes directly without atomic temp rename and never persists refreshed `DbxCredential`; `GoogleDriveBackupManager.downloadBackup` calls `ensureFolderHierarchy()` (creating Drive folders on read-only restore); `BackupWorker` retries infinitely with no `runAttemptCount` cap and parses `backup_interval_days` without `.toLongOrNull()?.coerceAtLeast(1L)`.
- **Remediation**: `ATT-10198` (`Bug`, `tier-a`, `5 SP`, Epic `ATT-235`).

#### `G-02` [Critical] — `MigrationEngine` Post-Restore `SharedPreferencesImpl` Cache Clobber, Unsynchronized Restore Swap, Destructive Emergency Rollback & Non-Atomic `RestoreJournalManager`
- **Files**: `migration/MigrationEngine.kt:134-169, :182-267, :291-313, :337-352`, `migration/RestoreJournalManager.kt:42-81`, `migration/DatabaseSchemaRegistry.kt:79-82`, `migration/SecureZipExtractor.kt:164-172, :195-260`
- **Details**:
  1. Immediately after swapping `shared_prefs/` on disk (`:273`) and before process restart (`:344`), `MigrationEngine` calls `AuthCredentialsStore.sanitizeAfterRestore(context)` (`:291`) and `PreferenceManager.getDefaultSharedPreferences(context).edit().remove(PREF_CLIMBS_WORKOUT_BACKFILL_V1).commit()` (`:299-303`). Android's in-process `SharedPreferencesImpl` cache flushes the **pre-restore preferences map back onto disk**, overwriting the restored `shared_prefs/*.xml`!
  2. `performFullRestore()` neither acquires `BackupManager.acquireLock` nor `DatabaseConnectionManager.databaseLock.writeLock()`, racing with `BackupWorker` / active DB writers, and copies live DBs to `rollbackDir` with zero disk-space pre-check.
  3. `executeEmergencyRollback()` (`:134-169`) does not close open DB handles before wiping `databasesDir`, ignores `copyRecursively` boolean returns, and runs `finally { rollbackDir.deleteRecursively() }` (`:167`) even when copy fails mid-way (e.g. `ENOSPC`), permanently destroying the rollback snapshot.
  4. `RestoreJournalManager.recordPhase` (`:56`) uses non-atomic `file.writeText()` without `fsync` (crash mid-write leaves empty file mapped to `IDLE`, skipping startup rollback); `clearJournal` misses `legacyCacheFile`; `DatabaseSchemaRegistry.isVersionSupported` fails open (`?: return true`) for unknown/future DBs; `SecureZipExtractor` returns duplicate `File` references for duplicate ZIP entries and lacks compression-ratio bomb checks.
- **Remediation**: `ATT-10199` (`Bug`, `tier-a`, `5 SP`, Epic `ATT-281`).

#### `G-03` [Critical] — Untrusted SAF `DISPLAY_NAME` Path Traversal, `interactionSemaphore` Permit Leak on Cancellation, IO-Thread `startActivity`, Turkish `.FIT` Failure, Progress `NaN` Crash & Wrong Cloud Tab Gating
- **Files**: `migration/BackupRestoreViewModel.kt:168-175, :304, :360-376, :456-472, :530-573, :597, :851, :877, :904-918, :947, :970, :1134-1151`, `migration/ImportBackupTabsScreen.kt:225-230, :273-325, :470-477, :488-490, :813-825, :884-887, :1010-1028, :1151`, `migration/SafDirectoryScanner.kt:33, :52, :92, :127-128`, `migration/AutoImportTabContent.kt:201, :239, :278`, `migration/BackupTabContent.kt:223-228`
- **Details**:
  1. `BackupRestoreViewModel.kt:904-905, :951` builds `File(context.cacheDir, fileName)` directly from unsanitized SAF `OpenableColumns.DISPLAY_NAME` — a ContentProvider returning `../databases/WorkoutSummaries.db` overwrites and then deletes (`finally { tempFile.delete() }`) arbitrary app-private files.
  2. `interactionSemaphore.release()` (`:1149`) is not inside `try/finally` around `deferred.await()`, leaking permits and stranding dead `ClusterInteraction` entries on cancellation; `provideClusterDecision` (`:168-175`) performs a non-atomic read-modify-write on `_interactionQueue.value`.
  3. Default-locale `.lowercase()`/`.uppercase()` (`BackupRestoreViewModel.kt:851, :877, :911, :970`, `SafDirectoryScanner.kt:52, :127-128`, `AutoImportTabContent.kt:278`, `ImportBackupTabsScreen.kt:279`) breaks uppercase `.FIT` imports (`"FIT".lowercase()` -> `"fıt"`) on Turkish devices; `SafDirectoryScanner` also swallows `CancellationException`.
  4. `ImportBackupTabsScreen.kt:225-230` gates `isDropboxConnected`/`isGoogleDriveConnected` on `uploadBackupToDropbox()`/`uploadBackupToGoogleDrive()`, disabling **Cloud Restore** (e.g., on fresh devices), **Dropbox Legacy Import**, and **Auto-Import** whenever backup uploads are off.
  5. `createBackup` invokes `onBackupReady` (`context.startActivity`) on `Dispatchers.IO` (`:370`, `ImportBackupTabsScreen.kt:476`); `LinearProgressIndicator` (`:1151`) divides by `state.total` without `coerceAtLeast(1)` (`0/0 = NaN`); `restoreFromDropbox`/`restoreFromGoogleDrive`/`performFullRestore` leak `.attbackup` temp files in `cacheDir`; 4 `catch (e: Exception)` blocks swallow `CancellationException`; Main-thread disk/SQLite/ContentResolver I/O inside Compose `remember` & SAF callbacks; unkeyed `remember` in `ImportMappingDialog`; ~40 hardcoded English UI strings in `BackupRestoreViewModel` + hardcoded `"Connected"` in `AutoImportTabContent.kt:201, :239` + `1970` epoch formatting in `BackupTabContent.kt:223`.
- **Remediation**: `ATT-10200` (`Bug`, `tier-a`, `5 SP`, Epic `ATT-281`).

#### `G-04` [Critical] — `TcxParser` Chunked `TEXT` Entity Truncation, Ambiguous `<Value>` HR Misclassification & `NaN` `roundToInt()` Crash, plus `TcxSerializer` Non-Finite / XML 1.0 Control-Char Corruption
- **Files**: `tcx/parser/TcxParser.kt:377, :448-451, :473-582, :675-725`, `tcx/serializer/TcxSerializer.kt:47, :58-65, :138-143, :327-364, :383-391`
- **Details**:
  1. `TcxParser.kt:473-582` overwrites fields (`= text`) on every `XmlPullParser.TEXT` event instead of accumulating per-element text in a `StringBuilder`. Because `XmlPullParser` splits text across entities (`&amp;`, `&lt;`, `&quot;`) and buffer boundaries, names/notes like `"Swim & Run"` are **silently truncated to `"Run"`**.
  2. `TcxParser.kt:483, :516-524` ignores `<AverageHeartRateBpm>`/`<MaximumHeartRateBpm>` container state, assigning the 1st `<Value>` to Avg HR and 2nd to Max HR — misclassifying Max HR as Avg HR when Avg HR is absent, and allowing extension `<Value>` tags to overwrite HR.
  3. Unchecked `text.toDoubleOrNull()?.roundToInt()` (`:484-486, :526`) throws `IllegalArgumentException` on `NaN`/`Infinity`; `<Creator>`/`<Author>` fields are not reset on `START_TAG`, leaking state across elements; `setInput(safeStream, "UTF-8")` ignores XML encoding declarations.
  4. `TcxSerializer` interpolates raw unvalidated `Double`s (emitting invalid `<Speed>NaN</Speed>`/`<DistanceMeters>Infinity</DistanceMeters>`), `escapeXml()` omits stripping illegal XML 1.0 control chars (`0x00..0x08, 0x0B, 0x0C, 0x0E..0x1F`) breaking round-trip parsing (`REQ-DAT-040`), and `TCX_SCHEMA_HEADER` omits `encoding="UTF-8"`.
- **Remediation**: `ATT-10201` (`Bug`, `tier-a`, `3 SP`, Epic `ATT-281`).

#### `G-05` [Major] — `ImportEngine` Swallowed `InterruptedException`/`SecurityException`, Cross-Device `CLUSTER_ID` Corruption, Missing `WorkoutSummaries` Whitelist & RR/Photo/CardioPower Tables, and `OrphanDataDiagnosticHelper` Turkish Drop / SQL Risks
- **Files**: `migration/ImportEngine.kt:276-278, :319-321, :358-462, :510-585, :608-651, :781-788`, `migration/StandaloneRaceImportHelper.kt:52, :181`, `migration/OrphanDataDiagnosticHelper.kt:61, :77, :179-243`
- **Details**:
  1. `ImportEngine.performIncrementalImport*` (`:276-278, :319-321`) catches `Exception` and returns `0`, swallowing `InterruptedException`, `SecurityException`, and `SQLiteException` despite KDoc contracts and `:431` rethrow.
  2. `insertSummaryWithResolution()` (`:608-651`) copies all columns without an `ALLOWED_SUMMARIES_COLUMNS` whitelist (failing on forward-schema backups) and copies raw foreign `CLUSTER_ID` (corrupting cluster links and preventing `WorkoutClusterEngine.migrateHistory` at `:467` from re-clustering); `StandaloneRaceImportHelper.kt:181` falls back to unmapped `srcSportId`.
  3. Incremental `.attbackup` merge omits `WorkoutRr.db`, `WorkoutPhotos`, and `CardioPowerDynamics`; opens a second `SQLiteDatabase` (`dedicatedDb`) while singleton managers remain open; interpolates `$tableName` into `sqlite_master` queries (`:544, :582`).
  4. `OrphanDataDiagnosticHelper` uses default-locale `.lowercase()` (`:61, :77` — **drops live workout sample tables containing `'I'` on Turkish locale!**), leaves internal `"` unescaped in `DROP TABLE` (`:187`), builds unbounded `NOT IN (...)` SQL (`:208, :226`), and holds zero concurrency lock against active recording/imports.
- **Remediation**: `ATT-10202` (`Bug`, `tier-a`, `5 SP`, Epic `ATT-281`).

#### `G-06` [Major] — `LegacyImportEngine` Multi-Lap Zero-Distance Corruption, Missing Engine-Level Batch Reconciliation, Incomplete Compensatory Cleanup/Rollback, `CancellationException` Swallowing & Local-TZ FTP Drift
- **Files**: `migration/LegacyImportEngine.kt:225-313, :509-680, :812, :860, :966, :1031, :1208, :1217`, `migration/WorkoutSensorMergeEngine.kt:490-591, :601, :614, :672, :782, :855`, `migration/BulkImportBatchContext.kt:88`
- **Details**:
  1. `LegacyImportEngine.kt:812` replaces `0.0` distance on any lap with the entire workout's `totalDistance` (`if (lap.distanceMeters > 0) lap.distanceMeters else totalDistance`), corrupting every stationary/rest lap in multi-lap interval workouts.
  2. `LegacyImportEngine.executeBulkCloudRecovery()` (`:225-313`) enters `withBulkImportBatch { ... }` without calling `reconcileBulkImportBatch(...)` when it owns the batch context — direct callers outside `BackupRestoreViewModel` leave repositories permanently stale.
  3. `importMutex` releases at `:618` before `recalculateStats`/RR persistence; `executeCompensatoryImportCleanup` only deletes summary + sample table (leaking `Laps`, `WorkoutRr`, `StravaUploads`, `Climbs`); `WorkoutSensorMergeEngine` (`:581`) lacks compensatory rollback of merged samples/RR if `recomputeMergedSummaries()` throws.
  4. `BulkImportBatchContext.kt:88`, `WorkoutSensorMergeEngine.kt:601, :614, :672, :782, :855`, and `LegacyImportEngine.kt:666, :860, :1031, :1208, :1217` swallow `CancellationException` (and `Error` via `Throwable`); `LegacyImportEngine.kt:966` parses UTC `firstTime` with device-local `SimpleDateFormat` instead of `WorkoutTimestampParser.parseIsoToEpochMillis`.
- **Remediation**: `ATT-10203` (`Bug`, `tier-a`, `5 SP`, Epic `ATT-281`).

#### `G-07` [Major] — FIT/GPX/TCX Parsers Null-Island `(0.0, 0.0)`, `NaN`/`Infinity` & Turkish Locale Sport Bugs, Dropped TCX `maxHeartRate`, Unbounded FIT `readBytes` OOM & Sanitizer Point Desync
- **Files**: `migration/parsers/FitWorkoutParser.kt:68-94, :209-211, :249-315, :417-432, :459-460`, `migration/parsers/GpxWorkoutParser.kt:138-165, :231-246, :332`, `migration/parsers/TcxWorkoutParser.kt:131-189, :225-237, :251-255, :298`, `migration/parsers/WorkoutTimestampSanitizer.kt:150-179`
- **Details**:
  1. All three parsers (`FitWorkoutParser.kt:249`, `GpxWorkoutParser.kt:138-160`, `TcxWorkoutParser.kt:131-139`) omit `§5.9` Null-Island `(0.0, 0.0)` and coordinate bounds/finite guards (inflating `cumDist` by thousands of km and breaking map bounds).
  2. Missing `.isFinite()` and physiological range guards across FIT lap durations (`NaN` crashes `LegacyImportEngine.kt:768/:809` `.roundToInt()`), FIT distance/cadence/power/temp, GPX alt/HR/cadence/temp/power, and TCX speed/alt/dist/HR/cadence/watts.
  3. `GpxWorkoutParser.kt:332` and `TcxWorkoutParser.kt:298` use default-locale `.lowercase()`, failing `"Biking"`/`"Running"`/`"Walking"`/`"Hiking"` on Turkish devices.
  4. `TcxWorkoutParser.kt:225-237` drops `maximumHeartRateBpm` when building `ParsedLap` and `:251-255` drops standard `<Notes>` when `extensions != null` with null `customDescription`; `GpxWorkoutParser.kt:138-149` does not reset `prevLat`/`prevLng` on `onLapStart` (`<trkseg>` jump inflates `cumDist`); `WorkoutTimestampSanitizer.applyToParsedWorkout` trims cold-start outliers from `bufferedSamples` without trimming `points`/`altitudes`/`distances`; `FitWorkoutParser.kt:417` skips cold-start sanitization when `totalTimerTime > 0` and `:459` ignores multi-session FIT sessions beyond index 0.
  5. `FitWorkoutParser.kt:70, :83` calls unbounded `file.readBytes()` / `stream.readBytes()` (OOM risk on large/gzip-bomb streams).
- **Remediation**: `ATT-10204` (`Bug`, `tier-a`, `5 SP`, Epic `ATT-281`).

#### `G-08` [Major] — `AutoImportManager` Concurrent `auto_import_temp` Clobber & Per-File `OkHttpClient` Allocation, plus `CloudWorkoutSourceScanner` `/TCX`+`/GPX` Shadowing `.fit` Files & Partial Dropbox Downloads
- **Files**: `migration/AutoImportManager.kt:124-173, :222, :246, :384-406`, `migration/CloudWorkoutSourceScanner.kt:86, :131-137, :171-212, :257-286`
- **Details**:
  1. `AutoImportManager.triggerSyncIfNeeded()` uses an unstructured `CoroutineScope(Dispatchers.IO)` guarded by `isSyncingState`, whereas `syncIncremental()` (called directly by `BackupRestoreViewModel.triggerAutoImportSync`) never checks/acquires `isSyncingState` — concurrent syncs wipe each other's shared `cacheDir/auto_import_temp` (`deleteRecursively()`).
  2. `downloadDropboxFile` and `downloadGoogleDriveFile` allocate a fresh `DbxClientV2` / `GoogleDriveClient` (`OkHttpClient` pool) per file; `setAutoImportLastSyncTime` (`:222`) advances cooldown even when 0 files succeeded and N failed.
  3. `CloudWorkoutSourceScanner.dropboxPathsFor("all")` (`:86`) scans `/TCX` and `/GPX` **before** `/FIT`, and `deduplicateAndSort()` (`:132`) deduplicates strictly by base filename — **silently dropping higher-fidelity `.fit` files** whenever a `.tcx`/`.gpx` with the same base name exists and blocking `WorkoutSensorMergeEngine` merges.
  4. `listDropboxEntries` lacks a max-page cap and silently truncates on error; `downloadDropboxWithRetry` leaves partial corrupt files on disk on `IOException` and `createDropboxClient()` never persists refreshed `DbxCredential` (cross-ref `ATT-10195`).
- **Remediation**: `ATT-10205` (`Bug`, `tier-a`, `3 SP`, Epic `ATT-162`; cross-ref `ATT-10195`).

#### `G-09` [Major] — `StravaBulkExportImporter` Missing Gzip/Photo Size Caps, `GZIPInputStream` Leak, $O(N^2)$ Basename Collision & Batch Reconciliation, plus `StravaCsvParser` Unquoted-Quote Corruption
- **Files**: `migration/StravaBulkExportImporter.kt:73-86, :143-147, :156-293, :187-196, :400-423, :443-485`, `migration/StravaCsvParser.kt:68-125, :79-91, :153`
- **Details**:
  1. `validateZipEntry` misses `\u0000` and Windows drive prefixes; `importActivityPhotos` validates `rawPath` but not matched `entry.name`, silently overwrites distinct photos sharing the same basename (`File(targetDir, entryFile.name)`), and streams `.fit.gz` and `media/*` with zero decompressed byte cap.
  2. `rawStream` leaks if `GZIPInputStream(rawStream)` throws on corrupt `.gz`; `importArchive(Uri)` stages multi-GB ZIPs without disk-space pre-check or cancellation; `findZipEntryIgnoreCase` falls back to $O(N)$ full ZIP scan matching any directory's basename ($O(N^2)$ + wrong-file match risk); photo fallback GPS (`:478-482`) omits `§5.9` Null-Island guard; `withBulkImportBatch` omits `reconcileBulkImportBatch` for direct callers; `activityId` sorting misorders backfilled activities.
  3. `StravaCsvParser.parseCsv` flips `inQuotes = true` on mid-field `"` inside unquoted text (e.g., `29" MTB`), corrupting all subsequent rows; materializes the entire 100-column CSV into `List<List<String>>` in heap; Italian header alias typo `"tipo di活性"` at `:153`.
- **Remediation**: `ATT-10206` (`Bug`, `tier-a`, `3 SP`, Epic `ATT-597`).

#### `G-10` [Major] — Upward Layer Inversions (`§2.5`), Dead ViewModel/UI Island APIs (`§1.12`) & Monolith / Detekt Baseline Debt (`475` Entries)
- **Files**: `migration/BulkImportBatchContext.kt:25`, `migration/LegacyImportEngine.kt:35-36`, `migration/WorkoutSensorMergeEngine.kt:46`, `migration/MigrationEngine.kt:294, :302`, `migration/ImportEngine.kt:473, :510-547, :781-788`, `migration/parsers/ParsedWorkoutData.kt:26`, `migration/BackupRestoreViewModel.kt:378, :475, :1020`, `migration/ImportBackupTabsScreen.kt:737`, `app/detekt-baseline.xml` (475/8,168 = 5.8%)
- **Details**:
  1. 6 domain/engine files import `ui.aftermath.*` / `ui.components.export.*`; `ImportEngine` (33 refs), `OrphanDataDiagnosticHelper` (15), `StravaBulkExportImporter` (9), `ExistingWorkoutsSnapshot` (8) access `*DatabaseManager`/`SQLiteDatabase` directly (`§2.5`, cross-ref `ATT-10139`).
  2. Dead island APIs (`§1.12`): `BackupRestoreViewModel.uploadToDropbox(Context)`, `uploadToGoogleDrive(Context)`, `bulkRecoverGoogleDriveData(...)`, and `PreImportTuningDialog(...)` have `0` production callers; `ImportEngine.disambiguateBaseName`, `isBaseNameTaken`, and 4-arg `copySamplesTable` are dead private methods.
  3. 3 monolith files exceed 1,100 LoC (`ImportBackupTabsScreen.kt` 1,386, `LegacyImportEngine.kt` 1,328, `BackupRestoreViewModel.kt` 1,163) and concentrate **475 / 8,168 (`5.8%`)** of repo-wide Detekt baseline debt.
- **Remediation**: `ATT-10207` (`Verbesserung`, `tier-b`, `3 SP`, Epic `ATT-6033`; cross-ref `ATT-10139`, `ATT-10197`).

#### `G-11` [Major] — Test Suite Validity, Low `@Tst` Traceability (`2/84`), `Thread.sleep` Flake Smells & Kover `critical_packages` Blindspot
- **Files**: `app/src/test/java/com/atrainingtracker/trainingtracker/{migration,tcx}/**` (`84` test files, `24,279 LoC`), `migration/BackupManagerConcurrencyTest.kt:84, :90`, `migration/LegacyImportEngineDeduplicationTest.kt:300`
- **Details**:
  - Only **2 / 84 (`2.4%`)** direct test files carry `@Tst(...)` method-level annotations (`FitLosslessRoundTripTest.kt`, `BackupMigrationCycleTest.kt`); `BackupManagerConcurrencyTest.kt` and `LegacyImportEngineDeduplicationTest.kt` contain `Thread.sleep`; 16 test files use private reflection (`getDeclaredField`/`getDeclaredMethod`); `migration/` and `tcx/` are omitted from Kover `critical_packages` in `weekly_2026_KW49.json`; and key production failure modes (`G-01`..`G-09`) lack targeted regression tests.
- **Remediation**: `ATT-10207` (`Verbesserung`, `tier-b`, `3 SP`, Epic `ATT-6033`).

### 3.2 Anthropic Claude Findings
- **Status**: **`PENDING / EXTERNAL HANDOFF REQUIRED`** — Across the entire `2026-12-06_02_Spät` Schicht (`16:52–21:20 CET`), all three Anthropic Claude probes (`claude-sonnet-5-5-high` `7b948c13` M405, `claude-opus-5-5-high` `9d965cab` M402, `claude-opus-5-5-high` `025bfdb5` M402) stalled at `step_index=0` despite `100%` quota (`RISK-011`). Per `Rule 3.5` / `ATT-8426` / `ATT-10095`, zero Claude findings were simulated.

---

## 4. 100% Finding-to-Ticket Traceability Matrix (Zero Unmapped Findings)

All **11 / 11** findings (`4 Critical`, `7 Major`, `0 Minor`) are deduplicated against open Sprint/Backlog tickets and mapped **100%** to **10** Product Backlog tickets (`Rule 5.1`, `Relates`-linked to `ATT-10181`, canonical Fibonacci SP `<= 5 SP`, explicit `customfield_10206` risk tiers, `add_to_sprint=False`):

| Finding ID | Severity | Vendor | Adjudication (`C49-10`) | Remediation Ticket | Type | Tier | SP | Epic | Cross-Refs |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :---: | :--- | :--- |
| **`G-01`** | Critical | Gemini | Gemini-only (Pass B pending) | **`ATT-10198`** | Bug | `tier-a` | 5 | `ATT-235` | — |
| **`G-02`** | Critical | Gemini | Gemini-only (Pass B pending) | **`ATT-10199`** | Bug | `tier-a` | 5 | `ATT-281` | — |
| **`G-03`** | Critical | Gemini | Gemini-only (Pass B pending) | **`ATT-10200`** | Bug | `tier-a` | 5 | `ATT-281` | — |
| **`G-04`** | Critical | Gemini | Gemini-only (Pass B pending) | **`ATT-10201`** | Bug | `tier-a` | 3 | `ATT-281` | — |
| **`G-05`** | Major | Gemini | Gemini-only (Pass B pending) | **`ATT-10202`** | Bug | `tier-a` | 5 | `ATT-281` | — |
| **`G-06`** | Major | Gemini | Gemini-only (Pass B pending) | **`ATT-10203`** | Bug | `tier-a` | 5 | `ATT-281` | — |
| **`G-07`** | Major | Gemini | Gemini-only (Pass B pending) | **`ATT-10204`** | Bug | `tier-a` | 5 | `ATT-281` | — |
| **`G-08`** | Major | Gemini | Gemini-only (Pass B pending) | **`ATT-10205`** | Bug | `tier-a` | 3 | `ATT-162` | `ATT-10195` |
| **`G-09`** | Major | Gemini | Gemini-only (Pass B pending) | **`ATT-10206`** | Bug | `tier-a` | 3 | `ATT-597` | — |
| **`G-10`** | Major | Gemini | Gemini-only (Pass B pending) | **`ATT-10207`** | Verbesserung | `tier-b` | 3 | `ATT-6033` | `ATT-10139`, `ATT-10197` |
| **`G-11`** | Major | Gemini | Gemini-only (Pass B pending) | **`ATT-10207`** | Verbesserung | `tier-b` | 3 | `ATT-6033` | — |

**Unmapped Findings**: **0 / 11 (`100%` mapped)**.

---

## 5. Coverage Matrix Update
- Updated `migration & tcx` in `docs/engineering/code_reviews/coverage_matrix.md` (`v1.0.1` -> `v1.0.2`, `Status: Reviewed`) to `PENDING / EXTERNAL HANDOFF REQUIRED` (`2026-12-06`, SHA `9cccc9e3`, `Gemini 4 Neon High`, `Claude Model: PENDING / EXTERNAL HANDOFF REQUIRED (M405 7b948c13, M402 9d965cab, M402 025bfdb5 stalled at step_index=0 despite 100% quota)`).

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.0` | 2026-12-06 | Lane 3 Author (`--as agent1`, Gemini 4 Neon High) | `ATT-10181` | Initial KW50 Code & Architecture Review for `migration/` and `tcx/` (`40` production files / `15,114 LoC`, `84` test files / `24,279 LoC`), `11` Gemini findings (`4 Critical`, `7 Major`) mapped 100% to `ATT-10198`..`ATT-10207`, and truthful `PENDING / EXTERNAL HANDOFF REQUIRED` provenance for sustained `RISK-011` Anthropic Claude outage (`M405 7b948c13`, `M402 9d965cab`, `M402 025bfdb5`). |
