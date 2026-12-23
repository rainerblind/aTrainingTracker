# Stage 2 Requirements & Test Spec: ATT-10859 — Truly Incremental, Newest-First & Foreground-Triggered Cloud Auto-Import (Live Sync)

**Ticket**: [ATT-10859](https://rainerblind.atlassian.net/browse/ATT-10859) | **Parent Epic**: [ATT-281](https://rainerblind.atlassian.net/browse/ATT-281) | **Risk Tier**: `tier-a` (`5 SP`, `Verbesserung`)  
**Target Release**: `V5.0.0` | **Active Sprint**: `2026-12-22_02_Spät` | **Branch**: `feature/ATT-10859` | **Author**: Lane 3 Author (`--as agent1`) | **Date**: 2026-12-22

---

## 1. Formal Requirements (`REQ-MIG-070` — `[Planned]`)
Added to `docs/requirements/req_data_migration_export_part2.md` (`v1.0.119`, `REQ-PRO-161` Q1–Q5 compliant; linked to `SYSREQ-DEX-004` in `docs/system/sysreq_data_exchange.md` `v2.0.23` & `docs/system/system_software_traceability.md` `v2.0.93`):
- **Attributes**: `Priority: High` | `Type: Functional` | `Verification Method: Unit, Integration` | `Target Release: V5.0.0` | `Localization Parity: N/A - 0 string changes`.
- **`REQ-MIG-070.1` (Incremental Google Drive Watermark Listing)**: During steady-state cloud Auto-Import, the Google Drive listing query SHALL filter non-folder children by `modifiedTime` greater than the persisted server-clock watermark minus a `10 min` safety overlap while preserving subfolder traversal and ordering by `modifiedTime` descending, falling back to a full listing only when no watermark exists or after invalidation and advancing the watermark solely after a complete zero-failure source scan.
- **`REQ-MIG-070.2` (Incremental Dropbox Cursor Listing & Reset Recovery)**: During steady-state cloud Auto-Import, Dropbox discovery SHALL persist per-path folder cursors, query deltas via `listFolderContinue` ignoring non-file entries such as folders and deletions, commit updated cursors solely after a complete zero-failure source scan, and reset the path cursor to fall back to a full `listFolder` listing upon a Dropbox cursor-reset error.
- **`REQ-MIG-070.3` (Persisted Processed Remote-File Ledger & Cache Invalidation)**: Cloud Auto-Import SHALL persist a bounded device-local processed ledger keyed by `(source, remoteFileId)` with remote `modifiedTime` or `rev` version metadata, skipping unchanged previously evaluated files (including cross-format `TRACKED` vs `.fit`/`.tcx`/`.gpx` and `.zip` archives) prior to download, re-evaluating entries whose remote version changes, omitting transiently failed entries, and clearing the corresponding source ledger and sync watermark or cursor upon cloud account disconnect, account switch, or Auto-Import format change.
- **`REQ-MIG-070.4` (Newest-First Live Sync Ordering & Bulk Import Preservation)**: Cloud Auto-Import SHALL process candidate remote entries newest-first ordered by remote modification timestamp descending with case-insensitive filename descending tie-breaking while preserving oldest-first ascending ordering and cross-format sensor merging for full Bulk Import.
- **`REQ-MIG-070.5` (Foreground-Resume Auto-Import Trigger & Cooldown Throttling)**: When Auto-Import is enabled with at least one connected cloud source, transitioning the application to the foreground SHALL invoke `AutoImportManager.triggerSyncIfNeeded` honoring the `15 min` cooldown interval and single-flight synchronization guard without scheduling periodic background timers.

## 2. Acceptance Criteria (`Given-When-Then`) & System Invariants
- **AC-1 (Zero Re-Download of Cross-Format & `.zip` Files)**: *Given* locally `TRACKED` workouts whose `.fit`/`.tcx`/`.gpx` or `.zip` counterparts on Drive/Dropbox were evaluated in a prior Auto-Import sync, *When* Auto-Import runs again, *Then* `0` unchanged files are re-downloaded.
- **AC-2 (Newest-First Live Sync vs Oldest-First Bulk Import)**: *Given* older unseen files and a newer exported workout on Drive/Dropbox, *When* Auto-Import runs, *Then* the newest file (`modifiedTime` desc, tie-break filename desc) is downloaded and imported first, while `LegacyImportEngine` Bulk Import retains oldest-first ascending order.
- **AC-3 (Incremental Watermark/Cursor & Safe Reset Fallback)**: *Given* a completed sync with persisted Drive `modifiedTime` watermark / Dropbox cursors, *When* a new workout is uploaded and Auto-Import runs, *Then* only delta entries since watermark (`- 10 min` overlap) / cursor are queried; on Dropbox `reset` error, format change, or disconnect/reconnect, state resets cleanly and falls back to full scan without crashing.
- **AC-4 (Remote Modification Re-Evaluation)**: *Given* a ledgered remote file, *When* its Drive `modifiedTime` or Dropbox `rev` changes, *Then* Auto-Import detects the updated version and re-evaluates it.
- **AC-5 (Foreground-Resume Trigger & Cooldown)**: *Given* Auto-Import is enabled/connected and `> 15 min` elapsed since last sync while the app is open, *When* the app returns to foreground, *Then* `AutoImportManager.triggerSyncIfNeeded` fires once and suppresses repeats within `COOLDOWN_MILLIS`.
- **Invariants**: `LegacyImportEngine` Bulk Import and `ExistingWorkoutsSnapshot.canFastSkip()` stay unchanged (`REQ-MIG-063`); Zip-Slip/traversal checks stay intact (`REQ-MIG-061.3`); sync state stays excluded from `.attbackup` & Android Auto Backup; zero `strings*.xml` edits.

## 3. Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
- **Original Requirement ID & Target**: Extends `[Verified]` `REQ-MIG-052`, `REQ-DAT-030`, `REQ-MIG-061`, and `REQ-MIG-063` across `AutoImportManager.kt`, `CloudWorkoutSourceScanner.kt`, `GoogleDriveClient.kt`, and `GoogleDriveQueryBuilder.kt`.
- **Historical Origin & Commit Trace**: `ATT-7748` (`REQ-MIG-052`), `ATT-8135` (`43b95a58`), `ATT-9778` (`REQ-MIG-063.1`), `ATT-10445` (`8e7c5866`).
- **Root Reason for Existing Formulation**: Same-source `canFastSkip()` enabled Bulk Import cross-format sensor merges over `TRACKED`/`TCX`/`GPX`, and ascending sort preserved chronological training-load order during full migrations.
- **Preservation of Core Invariants**: Bulk Import retains ascending sort and cross-format `canFastSkip()` untouched; Auto-Import evaluates unseen/modified cross-format files once and skips unchanged entries in $O(1)$ via its persisted ledger.

## 4. Test Specification (`TST-MIG-070` — `[Planned]`) & Traceability Matrix
Added to `docs/tests/tst_data_migration_export.md` (`v1.0.125`). **9-Language Localization Audit**: `N/A — 0 string changes` (`values*/strings*.xml` untouched).

| Requirement ID | Test Spec ID | Target Test Class | Method / `@Tst` Target |
| :--- | :--- | :--- | :--- |
| `REQ-MIG-070.1` | `TST-MIG-070.1` | `GoogleDriveClientRecursiveListingTest`, `AutoImportIncrementalSyncTest` | `@Tst("TST-MIG-070.1")` (folder-preserving `modifiedTime > cutoff`, `orderBy=modifiedTime desc`, `10 min` overlap, incomplete/failed non-advance) |
| `REQ-MIG-070.2` | `TST-MIG-070.2` | `AutoImportIncrementalSyncTest` | `@Tst("TST-MIG-070.2")` (per-path `listFolderContinue`, `DeletedMetadata`/`FolderMetadata` ignore, `reset` full-scan fallback, failure non-commit) |
| `REQ-MIG-070.3` | `TST-MIG-070.3` | `AutoImportSyncStateStoreTest`, `AutoImportIncrementalSyncTest` | `@Tst("TST-MIG-070.3")` (cross-format `TRACKED`/`.fit` + `.zip` 0-download skip, version-change re-eval, failed non-record, `5,000` cap, disconnect/format clear) |
| `REQ-MIG-070.4` | `TST-MIG-070.4` | `AutoImportIncrementalSyncTest`, `LegacyImportEngineCloudRecoveryTest` | `@Tst("TST-MIG-070.4")` (Live Sync newest-first `modifiedTime`+name desc vs Bulk Import oldest-first ascending preservation) |
| `REQ-MIG-070.5` | `TST-MIG-070.5` | `AutoImportForegroundObserverTest`, `AutoImportManagerTest` | `@Tst("TST-MIG-070.5")` (`ON_START` foreground trigger, `15 min` cooldown suppression, `SDK_INT == 0` guard, `syncMutex` overlap serialization) |
