# Stage 5 Verification Walkthrough: `ATT-10677` — Separated Multi-GB `.attbackup` Extraction Ceilings & Dynamic Storage Headroom in `SecureZipExtractor`

**Ticket**: [ATT-10677](https://atrainingtracker.atlassian.net/browse/ATT-10677) (`2 SP`, `tier-a`, `severity-major`, Bug) | **Epic**: `ATT-281` | **Target Release**: `V5.0.0`  
**Requirements**: `REQ-MIG-072` (`.1`–`.3`, `[Verified]`) | **Tests**: `TST-MIG-072` (`.1`–`.3`, `[Verified]`) | **Branch**: `feature/ATT-10677` | **Gate 3**: `ATT-10872` (`PASS`)

---

## 1. Summary of Implemented Changes
1. **Separated `.attbackup` vs Workout `.zip` Ceilings (`SecureZipExtractor.kt`, `487 / 490` LoC — `REQ-MIG-072.1`)**:
   - Retained `MAX_SINGLE_FILE_BYTES = 512 MiB` and `MAX_TOTAL_UNCOMPRESSED_BYTES = 1 GiB` strictly for `extractWorkoutArchive()` (`CloudWorkoutSourceScanner`), while introducing `MAX_BACKUP_SINGLE_FILE_BYTES = 4 GiB` (`4,294,967,296` B) and `MAX_BACKUP_TOTAL_UNCOMPRESSED_BYTES = 8 GiB` (`8,589,934,592` B) for `extractBackupArchive()` (unblocking both `MigrationEngine.performFullRestore()` and `ImportEngine.unzipBackup()`).
   - Appended `maxEntryCount`, `maxSingleFileBytes`, and `maxTotalUncompressedBytes` strictly as trailing `@JvmOverloads` default parameters after `minBytesForRatioCheck`, preserving 100% binary/source compatibility for all 2..5-arg callers and `BackupStagingReuseTest` MockK verification.
2. **Dynamic Destination Usable-Space Headroom Bounding (`SecureZipExtractor.kt` — `REQ-MIG-072.2`)**:
   - Added `STORAGE_SAFETY_HEADROOM_BYTES = 64 MiB`, `@VisibleForTesting @Volatile internal var usableSpaceProvider: (File) -> Long = { it.usableSpace }`, `computeEffectiveTotalLimit()`, and `resolveBackupLimits()`.
   - Executed limit resolution inside `extractArchiveInternal`'s `try/catch` block **after** `Files.createDirectories(destPath)` + `toRealPath()` so `usableSpaceProvider` always queries an existing canonical directory and any provider exception still purges `destDir` / `realDestPath` recursively.
   - Tracked `singleFileStorageBounded` and `totalStorageBounded` independently in `ExtractionLimits` so `" [bounded by available storage]"` is appended strictly when the specific violated limit was clamped below its static ceiling (Gate 3 Reviewer Notes 1 & 2).
3. **Preserved Security Invariants, Fast Memory-Safe Tests & SWE.3 Doc Sync (`REQ-MIG-072.3`)**:
   - Shared streaming validation (`validateStreamingLimits`) preserves Zip-Slip, top-level directory whitelist (`databases`, `shared_prefs`, `datastore`), symlink, duplicate regular-file, `10,000`-entry, and `100.0:1` ratio (`>= 10 MiB` floor) defenses with recursive staging purge.
   - Added pure-JVM `SecureZipExtractorBackupLimitsTest.kt` (`@Tst("TST-MIG-072.1")`..`.3`, `3/3` PASS) verifying exact Pixel 10 dimensions (`1,258,962,944` B / `1,314,237,286` B @ `318,923,449` B compressed), real `~12 MiB` `~4:1` extraction past the `10 MiB` floor, dynamic storage headroom + provider failure purge, and Zip-Bomb/raised-limit/entry-count rejections; extended `BackupImportSecurityTest.kt` (`15/15` PASS); updated `docs/architecture/detailed_design/persistence_managers.md` (`v1.0.27`, `REQ-PRO-114`).

## 2. Verification Scope & Machine Evidence (`docs/engineering/test_evidence/tickets/ATT-10677/`)
- **Evidence Bundle**: `docs/engineering/test_evidence/tickets/ATT-10677/manifest.json` (`junit_summary.json`, `evidence_summary.json`, SHA-256 verified via `tools/auto_gate.py --ticket ATT-10677 --tier tier-a --base-ref sprint/2026-12-23_01_Früh --write-bundle --advance-jira`).
- **Tier-1 Targeted & Contract Suites (`174/174` `:app:testPlayDebugUnitTest --rerun` PASS across `32` suites, `0` fail, `0` err, `0` skip, `0` compiler warnings on modified files)**:
  - `SecureZipExtractorBackupLimitsTest` (`3/3`), `BackupImportSecurityTest` (`15/15`), `RestoreJournalAndSecurityHardeningTest` (`4/4`), `BackupStagingReuseTest` (`4/4`), `BackupAndRestoreSdkDbFilteringTest` (`4/4`), `FullRestoreValidationSecurityTest` (`8/8`), `MigrationEngineLockSpaceRollbackTest` (`5/5`), `MigrationEngineClimbsRestoreTest` (`2/2`), `MigrationEngineCredentialSanitizationTest` (`2/2`), `MigrationEnginePostRestorePrefsPreservationTest` (`4/4`), `BackupRestoreSecurityAndResilienceTest` (`5/5`), `BackupMigrationCycleTest` (`8/8`), `AutoImport*Test` (`6` suites, `32/32`), `LegacyImportEngine*Test` (`12` suites, `59/59`), `ArchitectureConformanceContractTest` (`16/16`), `DetailedDesignParityContractTest` (`3/3`).
- **On-Device / Emulator Check**: `python3 tools/agent_emulator.py check-install-required --base sprint/2026-12-23_01_Früh --head HEAD` -> `INSTALL_REQUIRED=false` (`0` UI/Compose/Activity/Service/resource/string changes; APK deployment skipped cleanly per `stage5-verification/SKILL.md`).

## 3. Acceptance Criteria Matrix
| AC | Requirement / Test | Result | Evidence |
| :--- | :--- | :---: | :--- |
| AC-1: Valid `.attbackup` with `> 512 MiB` `WorkoutSamples.db` (`1.26 GB`) & `> 1 GiB` total (`< 100:1`) succeeds | `REQ-MIG-072.1` / `TST-MIG-072.1` | **PASS** | `SecureZipExtractorBackupLimitsTest` (`@Tst("TST-MIG-072.1")`), `BackupImportSecurityTest` |
| AC-2: Zip-Bomb (`> 100:1`), `> 4 GiB`/`8 GiB`, storage headroom, `> 10,000` entries, Zip-Slip/symlink/duplicate/non-whitelisted rejected & staging purged | `REQ-MIG-072.2`, `.3` / `TST-MIG-072.2`, `.3` | **PASS** | `SecureZipExtractorBackupLimitsTest` (`@Tst("TST-MIG-072.2")`, `.3`), `BackupImportSecurityTest`, `RestoreJournalAndSecurityHardeningTest`, `BackupStagingReuseTest`, `MigrationEngineLockSpaceRollbackTest` |
| AC-3: Workout `.zip` limits stay tight (`512 MiB` / `1 GiB`) and Pixel 10 `~304 MiB` / `~1.26 GB` archive parameters extract cleanly | `REQ-MIG-072.1` / `TST-MIG-072.1` | **PASS** | `SecureZipExtractorBackupLimitsTest` (exact Pixel 10 byte dimensions accepted for backup, rejected for workout `.zip`) |
