# Stage 5 Verification Walkthrough: `ATT-10199`

**Ticket**: `ATT-10199` (`5 SP`, `tier-a`, `severity-critical`, Bug) | **Target Release**: `V5.0.0` | **Gate 3**: `ATT-10455` (`PASS`)
**Requirements**: `REQ-MIG-066` (`.1`–`.6`, `[Verified]`) | **Tests**: `TST-MIG-066` (`.1`–`.6`, `[Verified]`) | **Branch**: `feature/ATT-10199`

## 1. Summary of Implemented Fixes
1. **Clobber-Free Pre-Swap XML Sanitization & Disk-Only Obsolete DB Purge (`AuthCredentialsStore.kt`, `PeriodsRepository.kt`, `MigrationEngine.kt` — `REQ-MIG-066.1`)**:
   - Eliminated all post-swap in-process `SharedPreferences` reads/writes in `MigrationEngine.performFullRestore()`.
   - Evaluated `GoogleSignIn` and sanitized staged `shared_prefs/` pre-lock via Android Harmony-safe XXE-hardened DOM (`AuthCredentialsStore.sanitizeStagedPreferencesDirectory`): deletes `auth_credentials_prefs*`, promotes orphan or 0-byte-truncated `*.xml.bak` before deleting all remaining `*.xml.bak`, purges 0-byte transient `.xml` files cleanly, rejects `<!DOCTYPE`/`<!ENTITY` (`SecurityException`) and non-empty malformed XML (`IOException`), strips `ALL_CREDENTIAL_KEYS_TO_SANITIZE` + `additionalKeysToRemove`, resets cloud upload flags, and rewrites via co-located temp + `fd.sync()` + atomic `Files.move` strictly when `modified == true`.
   - Extracted disk-only `PeriodsRepository.cleanupObsoletePeriodDatabasesInDirectory(File)` (reused by `cleanupObsoletePeriodDatabases`) and purged `PeriodSummaries*` on staged `restoredDatabases` pre-swap.
2. **Durable Climbs Backfill Marker & Failure-Safe Consumption (`DatabaseBackfillManager.kt`, `WorkoutRepository.kt`, `WorkoutClimbIngestionCoordinator.kt`, `workout_repository.md` — `REQ-MIG-066.2`)**:
   - Added `fsync`-backed `climbs_backfill_after_restore.flag` helpers in `DatabaseBackfillManager` (created when restored archive omits `Climbs.db`, cleared when `Climbs.db` is present; staged XML also strips `PREF_CLIMBS_WORKOUT_BACKFILL_V1`).
   - Updated `WorkoutRepository.triggerHistoricalClimbBackfillIfPending()` and `backfillHistoricalClimbs()` (passing `rethrowErrors = true` to `WorkoutClimbIngestionCoordinator.extractAndPersistClimbs`) to honor the durable marker even when `PREF_CLIMBS_WORKOUT_BACKFILL_V1 == true` and delete the marker strictly when `!hadFailure`.
3. **Synchronized Restore Swap, Space Guards & Non-Destructive Rollback (`MigrationEngine.kt`, `RestoreJournalManager.kt` — `REQ-MIG-066.3`..`.5`)**:
   - Serialized `performFullRestore()` under outer `BackupManager.acquireLock(context)` (matching `ATT-10198` `Mutex` + `FileLock` contract) and inner `DatabaseConnectionManager.databaseLock.writeLock()`, releasing both locks strictly before invoking `appRestarter(context)`.
   - Added pre-extract (`>= backupFile.length()`) and pre-rollback (`>= 1.5x liveBytes`) usable-space checks, `copyDirectoryVerified()` boolean checks across rollback & swap fallbacks, and a strict `swapStarted` gate so pre-swap failures leave live data untouched.
   - Hardened `executeEmergencyRollback()` to select non-empty `primaryRollbackDir/databases` before `cacheRollbackDir`, acquire `databaseLock.writeLock()`, close active DB handles via `closeOpenDatabaseConnections()` before wiping `databasesDir`, and retain both `rollbackDir` and active journal on copy failure (`purgeStaleStagingDirs(..., preserveRollback = true)`).
   - Upgraded `RestoreJournalManager` to atomic temp + `fd.sync()` + `Files.move` (`recordPhaseOrThrow()`), removing stale `legacyCacheFile` on primary write and purging both primary & legacy files on `clearJournal()` / `IDLE`.
4. **Fail-Closed Schema Registry & ZIP Hardening (`DatabaseSchemaRegistry.kt`, `SecureZipExtractor.kt` — `REQ-MIG-066.6`)**:
   - Failed closed in `DatabaseSchemaRegistry.isVersionSupported()` on negative or unregistered `.db` files while explicitly allowlisting retired `PeriodSummaries.db`, `PeriodSummaries_v*.db`, and `PebbleView.db` via `isRetiredLegacyDatabase()` outside `getSupportedDatabases()`/`getMaxSupportedVersion()`.
   - Rejected multi-row `PRAGMA integrity_check` cursors in `MigrationEngine.validateBackupArchive()`.
   - Hardened `SecureZipExtractor` to reject duplicate normalized regular-file entries (allowing repeated directory entries) and enforce `MAX_COMPRESSION_RATIO = 100.0` once decompressed bytes reach `MIN_BYTES_FOR_RATIO_CHECK = 10 MB` via `ZipInputStream(CountingInputStream(BufferedInputStream(...)))` (`512L` streaming tolerance + post-`closeEntry()` exact check), purging `destDir` on `SecurityException`.

## 2. LoC Budget Compliance (`REQ-PRO-129.2`)
| File (`app/src/main/java/com/atrainingtracker/trainingtracker/`) | Plan Target | Verified Final LoC | Status |
| :--- | :---: | :---: | :---: |
| `migration/MigrationEngine.kt` | `<= 540 / 1,500` | `501` | PASS |
| `migration/RestoreJournalManager.kt` | `<= 180 / 1,500` | `176` | PASS |
| `migration/DatabaseSchemaRegistry.kt` | `<= 115 / 1,500` | `106` | PASS |
| `migration/SecureZipExtractor.kt` | `<= 435 / 1,500` | `408` | PASS |
| `security/AuthCredentialsStore.kt` | `<= 590 / 1,500` | `584` | PASS |
| `database/DatabaseBackfillManager.kt` | `<= 795 / 1,500` | `791` | PASS |
| `ui/aftermath/periodlist/PeriodsRepository.kt` | `<= 665 / 1,500` | `660` | PASS |
| `ui/aftermath/WorkoutRepository.kt` | `<= 5,090 / 5,117` | `5,081` | PASS |
| `climbs/WorkoutClimbIngestionCoordinator.kt` | `<= 1,500` | `220` | PASS |

## 3. Verification Evidence (`Tier-1 Targeted + Emulator Boot Smoke + Auto-Gate SHA-256 Bundle`)
- **Tier-1 Targeted & Contract Suites (`--verify-warm`, `--rerun`)**: **134 / 134 PASS across 25 suites (`0` failures, `0` errors, `0` skipped)**:
  - New regression suites (`@Tst("TST-MIG-066.1")`..`.6`): `MigrationEnginePostRestorePrefsPreservationTest` (`4/4`), `MigrationEngineLockSpaceRollbackTest` (`5/5`), `RestoreJournalAndSecurityHardeningTest` (`4/4`).
  - Updated & adjacent migration/backfill/security suites: `MigrationEngineCredentialSanitizationTest` (`2/2`), `MigrationEngineClimbsRestoreTest` (`2/2`), `FullRestoreValidationSecurityTest` (`8/8`), `BackupImportSecurityTest` (`15/15`), `BackupMigrationCycleTest` (`8/8`), `DatabaseSchemaRegistryParityContractTest` (`2/2`), `PeriodReactiveProjectionTest` (`7/7`), `AuthCredentialsStoreTest` (`9/9`), `AthleteThresholdsBackupRoundTripTest` (`1/1`), `WorkoutHistoricalClimbBackfillTest` (`6/6`), `WorkoutClimbIngestionTest` (`4/4`), `CoroutineSafetyAndCancellationTest` (`4/4`), `BackupOrchestratorLockHandoffTest` (`3/3`), `BackupManagerTest` (`7/7`), `BackupManagerWalAndIntegrityTest` (`4/4`), `BackupManagerConcurrencyTest` (`1/1`), `GoogleDriveBackupManagerTest` (`4/4`).
  - Hygiene & architecture contracts: `ArchitectureConformanceContractTest` (`15/15`), `DetailedDesignParityContractTest` (`3/3`), `InterfaceSignatureDriftContractTest` (`3/3`), `TryWithResourcesCursorAuditTest` (`5/5`), `ExceptionHandlingHygieneTest` (`8/8`).
- **Live Emulator Verification (`emulator-5554`, `INSTALL_REQUIRED=true`)**: Deployed debug APK via `agent_emulator.py exec --ensure -- ... ./gradlew :app:installDebug` (`Pixel_8_Android_15`, `BUILD SUCCESSFUL`), cold-launched `com.atrainingtracker.debug/...MainActivityWithNavigation` (`Status: ok`), verified `logcat -b crash -d` & migration logs `100%` clean (`0` crashes/errors), and inspected live screenshot `docs/engineering/walkthroughs/img/ATT-10199_emulator_smoke.png` via `read_file`.
- **Governance & Machine-Generated Evidence Bundle**: `verify_requirement_governance.py` (`exit 0`, `0` errors); `tools/auto_gate.py --ticket ATT-10199 --tier tier-a --base-ref sprint/2026-12-11_03_Nacht --screenshot docs/engineering/walkthroughs/img/ATT-10199_emulator_smoke.png --write-bundle --advance-jira` **PASS (10/10)**: `423/423` dependent Android unit tests across `80` suites + `25/25` Python tests across `2` suites, `:app:detekt` `0` diff findings, static baselines/LoC budgets/linters PASS, SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10199/`.
