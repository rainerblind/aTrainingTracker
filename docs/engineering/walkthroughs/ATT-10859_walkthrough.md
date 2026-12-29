# Stage 5 Walkthrough: ATT-10859 — Truly Incremental, Newest-First & Foreground-Triggered Cloud Auto-Import (Live Sync)

**Ticket**: [ATT-10859](https://rainerblind.atlassian.net/browse/ATT-10859) (`5 SP`, `Verbesserung`, `tier-a`) | **Epic**: [ATT-281](https://rainerblind.atlassian.net/browse/ATT-281) | **Target Release**: `V5.0.0`  
**Requirement**: `REQ-MIG-070` (`.1`–`.5`, `[Verified]`) | **Test Spec**: `TST-MIG-070` (`.1`–`.5`, `[Verified]`) | **Gate 3**: `ATT-10864` (`Erledigt` / PASS)  
**Branch**: `feature/ATT-10859` (rebased onto `sprint/2026-12-22_03_Nacht`) | **Date**: 2026-12-23 | **Localization Parity**: `N/A - 0 string changes`

---

## 1. Summary of Changes
1. **Device-Local Sync State Store (`AutoImportSyncStateStore.kt`, `340` LoC — `REQ-MIG-070.1`–`.3`)**:
   - Atomic JSON persistence (`auto_import_sync_state.json`) under `noBackupFilesDir` (fallback `filesDir`, never `cacheDir`; excluded from `.attbackup` & Android Auto Backup) storing per-source bounded `(source, remoteFileId) -> versionToken` processed ledger (`5,000`-entry oldest eviction), Google Drive `modifiedTime` server-clock watermark, Dropbox per-path cursors, and format/account keys.
   - Classifies remote entries via `matchProcessed()` (`UNSEEN`, `UNCHANGED`, `VERSION_CHANGED`), recovers cleanly from corrupt JSON, and clears affected state on disconnect, account switch, or Auto-Import format change.
2. **Incremental Google Drive & Dropbox Discovery (`GoogleDriveQueryBuilder.kt` `70`, `GoogleDriveClient.kt` `705`, `CloudWorkoutSourceScanner.kt` `609` — `REQ-MIG-070.1`, `.2`, `.4`)**:
   - Extended `GoogleDriveQueryBuilder.buildChildrenQuery()` with folder-preserving `(mimeType = 'application/vnd.google-apps.folder' or modifiedTime > '<iso>')` and `GoogleDriveClient.listFilesRecursivelyResult()` with `modifiedTime` field parsing, `orderBy=modifiedTime desc`, and `hadLastCallFailure()` HTTP/network detection.
   - Added `listGoogleDriveEntriesIncremental()` (`10 min` safety overlap) and `listDropboxEntriesIncremental()` (per-path `listFolderContinue`, strict `FileMetadata` filtering ignoring `DeletedMetadata`/`FolderMetadata`, `ListFolderContinueErrorException.isReset` full-scan fallback, benign `path/not_found` handling).
   - Added `deduplicateAndSortNewestFirst()` (`modifiedTimeMillis` desc, filename desc tie-break) for Live Sync while keeping `deduplicateAndSort()` ascending and `LegacyImportEngine` / `ExistingWorkoutsSnapshot` untouched for Bulk Import.
3. **Incremental Auto-Import Orchestration & Foreground Trigger (`AutoImportManager.kt` `567`, `AutoImportForegroundObserver.kt` `108`, `TrainingApplication.java` `2,041 / 2,042` — `REQ-MIG-070.1`–`.5`)**:
   - Serialized foreground & manual syncs under `syncMutex`, skipped `UNCHANGED` cross-format `TRACKED`/`.fit` & `.zip` entries in $O(1)$ before download, forced re-evaluation on `VERSION_CHANGED` even for same-source DB matches (AC-4), skipped non-workout `.zip` archives cleanly without stalling watermarks, and committed Drive watermarks / Dropbox cursors strictly on `batch.isComplete && sourceFailed == 0`.
   - Wired `AutoImportForegroundObserver.attachGlobal(this)` (`ProcessLifecycleOwner` `ON_START`, `15 min` `COOLDOWN_MILLIS`, `SDK_INT == 0` guard, zero `WorkManager` timers) plus disconnect/format invalidation hooks in `TrainingApplication.java` (`deleteDropboxCredential`, `deleteGoogleDriveCredential`, `setUploadToDropbox(false)`, `setUploadToGoogleDrive(false)`, `setAutoImportFormat`).
   - Grounded `docs/architecture.md` §2 (`v1.0.129`), `docs/system/{sysreq_data_exchange,system_software_traceability}.md`, and promoted `REQ-MIG-070`/`TST-MIG-070` to `[Verified]`.

---

## 2. Verification, Stage 6 Bounce 1/5 Heals & Acceptance Criteria Matrix
- **Stage 6 Bounce 1/5 Heals**:
  1. Handled `ListFolderContinueError.PATH(LookupError.NOT_FOUND)` in `CloudWorkoutSourceScanner.openDropboxPathStream()` (clears deleted watched folder cursor & returns `NOT_FOUND` without blocking sibling cursor commits).
  2. Propagated `bypassFastSkip = (match == LedgerMatch.VERSION_CHANGED)` through `AutoImportManager.downloadAndIngestEntry()` -> `ingestExtractedFiles()` so updated-in-place `.zip` archives re-evaluate inner same-source workouts (AC-4).
  3. Keyed ledger retention recency on `entry.modifiedTimeMillis` (fallback `clockProvider()`) so `> 5,000`-file newest-first bootstraps evict oldest files instead of the watermark frontier, and made `AutoImportSyncStateStore.writeAtomically()` return `Boolean` so `flush()` only advances `lastPersistedRevision` on successful write.
  4. Hardened `CloudWorkoutSourceScanner.toDropboxRemoteEntry()` against runtime `null` Java getters via `runCatching` with zero Kotlin warnings.
- **Tier 1 Targeted Unit & Contract Suite (`:app:testPlayDebugUnitTest --rerun`, `99/99` PASS across `15` suites, `0` fail/err/skip)**:
  - `AutoImportIncrementalSyncTest` (`11/11`), `AutoImportSyncStateStoreTest` (`5/5`), `AutoImportForegroundObserverTest` (`3/3`), `GoogleDriveClientRecursiveListingTest` (`7/7`), `GoogleDriveClientTest` (`17/17`), `AutoImportManagerTest` (`8/8`), `AutoImportContractTest` (`3/3`), `AutoImportLocalizationTest` (`2/2`), `ExistingWorkoutsSnapshotTest` (`6/6`), `LegacyImportEngineCloudRecoveryTest` (`5/5`), `LegacyImportEngineGoogleDriveFolderResolutionTest` (`5/5`), `DropboxBackupDefaultsTest` (`2/2`), `DropboxBulkRecoveryFitContractTest` (`4/4`), `DropboxCredentialSafetyTest` (`5/5`), `ArchitectureConformanceContractTest` (`16/16`).
- **Build & Static Analysis**: `:app:compileOpensourceDebugKotlin` **PASS** (`0` new Kotlin warnings in modified files); `check_static_analysis_baselines.py --require-pmd --base-ref sprint/2026-12-22_03_Nacht` **PASS** (`detekt=8168`, `lint=128`, `pmd=60`); `verify_requirement_governance.py` **PASS**.

| AC | Requirement / Test | Verification Evidence | Verdict |
| :--- | :--- | :--- | :---: |
| AC-1 | `REQ-MIG-070.3` / `TST-MIG-070.3` | `AutoImportIncrementalSyncTest` (`0` re-downloads for cross-format `TRACKED`/`.fit` & `.zip`) | **PASS** |
| AC-2 | `REQ-MIG-070.4` / `TST-MIG-070.4` | `AutoImportIncrementalSyncTest` (Live Sync newest-first vs Bulk Import oldest-first preserved) | **PASS** |
| AC-3 | `REQ-MIG-070.1`–`.2` / `TST-MIG-070.1`–`.2` | `GoogleDriveClientRecursiveListingTest`, `AutoImportIncrementalSyncTest`, `AutoImportSyncStateStoreTest` (watermark + `10 min` overlap, folder-preserving query, Dropbox `listFolderContinue` + `reset` fallback, disconnect/format clear) | **PASS** |
| AC-4 | `REQ-MIG-070.3` / `TST-MIG-070.3` | `AutoImportIncrementalSyncTest` (cross-format & same-source `VERSION_CHANGED` re-evaluation) | **PASS** |
| AC-5 | `REQ-MIG-070.5` / `TST-MIG-070.5` | `AutoImportForegroundObserverTest` (`ON_START` trigger + `15 min` cooldown + `SDK_INT == 0`), `syncMutex` test | **PASS** |

---

## 3. Live `emulator-5554` Verification & Evidence Bundle
- `agent_emulator.py check-install-required` reported `INSTALL_REQUIRED=true` (`TrainingApplication.java`, `cloud/googledrive/*`): deployed `:app:installPlayDebug` on `Pixel_8_Android_15(AVD) - 15`, executed cold launch + `KEYCODE_HOME` + hot foreground-resume (`MainActivityWithNavigation`, `APP_PID=9448`) exercising `AutoImportForegroundObserver.attachGlobal(this)`, and confirmed `CRASH_LOGCAT_CLEAN` (`0` crashes/ANRs).
- **Evidence Bundle**: `docs/engineering/test_evidence/tickets/ATT-10859/` (SHA-256 `manifest.json`, `junit_summary.json`, `evidence_summary.json` generated via `tools/auto_gate.py --ticket ATT-10859 --tier tier-a --write-bundle --advance-jira`).
