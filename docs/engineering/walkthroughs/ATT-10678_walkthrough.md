# Stage 5 Verification Walkthrough: `ATT-10678` — App-Owned `.attbackup` Database Allowlist & Legacy Third-Party SDK Discard

**Ticket**: [ATT-10678](https://atrainingtracker.atlassian.net/browse/ATT-10678) (`3 SP`, `tier-a`, `severity-major`, Bug) | **Epic**: `ATT-281` | **Target Release**: `V5.0.0`  
**Requirements**: `REQ-MIG-069` (`.1`–`.3`, `[Verified]`) | **Tests**: `TST-MIG-069` (`.1`–`.3`, `[Verified]`) | **Branch**: `feature/ATT-10678` | **Gate 3**: `ATT-10822` (`PASS`)

---

## 1. Summary of Implemented Changes
1. **Centralized Backup Eligibility & Exact-Match SDK Artifact Registry (`DatabaseSchemaRegistry.kt`, `150 / 160` LoC — `REQ-MIG-069.1`–`.3`)**:
   - Added exact-match `IGNORABLE_THIRD_PARTY_SDK_DB_NAMES` (`google_app_measurement_local.db`, `google_app_measurement.db`, `ue3.db`, `gmm_myplaces.db`, `gmm_storage.db`, `gmm_offline.db`, `google_analytics_v4.db`, `androidx.work.workdb`, `com.google.android.datatransport.events`; zero wildcards) and `SQLITE_SIDECAR_SUFFIXES` (`-wal`, `-shm`, `-journal`).
   - Added `@JvmStatic` helpers `isBackupEligibleDatabase()`, `isBackupEligibleDatabaseWal()`, `isKnownThirdPartySdkDatabase()`, and `isKnownThirdPartySdkDatabaseArtifact()`, leaving `getSupportedDatabases()`, `getMaxSupportedVersion()`, `isRetiredLegacyDatabase()`, and fail-closed `isVersionSupported()` (`false` for SDK, unknown, negative-version, and forward-version DBs) unchanged.
2. **App-Owned `.attbackup` Creation & Sizing Filter (`BackupManager.kt`, `482 / 500` LoC — `REQ-MIG-069.1`)**:
   - Restricted `calculateTotalDatabaseSize()`, `snapshotDatabasesViaVacuum()`, `copyUnmanagedDatabases()`, and API 26–29 `snapshotDatabasesViaFallback()` strictly to registered app-owned databases and their non-empty companion `-wal` files, excluding all third-party SDK DBs, extensionless SDK `-wal` sidecars (`androidx.work.workdb-wal`, `com.google.android.datatransport.events-wal`), `-shm`, `-journal`, and unknown `.db` files.
3. **Backward-Compatible Legacy SDK Ignore & Pre-Swap Purge (`MigrationEngine.kt`, `530 / 540` LoC — `REQ-MIG-069.2`, `.3`)**:
   - Updated read-only `validateBackupArchive()` to skip exact-matched `isKnownThirdPartySdkDatabase()` entries (without mutating staging or relaxing `WorkoutSummaries.db` / unknown `.db` / forward-version rejection).
   - Added `purgeIgnoredThirdPartySdkDatabaseArtifacts()` invoked pre-lock in `performFullRestore()` Step 3 (throwing `IOException` on delete failure before `databaseLock` / `swapStarted = true`) so live `databases/` never receives legacy SDK DBs or `-wal`/`-shm`/`-journal` sidecars.
4. **Tests & SWE.3 Living Design Sync**:
   - Added Robolectric real-SQLite suite `BackupAndRestoreSdkDbFilteringTest.kt` (`@Tst("TST-MIG-069.1")`..`.3`, `4/4` PASS, including 0-byte/corrupt SDK DB + extensionless WorkManager/DataTransport + fail-closed `malicious.db`/SDK-only/forward-version checks).
   - Aligned `BackupManagerWalAndIntegrityTest.kt` synthetic fixtures (`fallback_wal.db`/`unmanaged_wal.db` $\rightarrow$ `Climbs.db`/`ElevationCache.db`), preserving `@Tst("TST-MIG-065.2")` WAL preservation coverage (`4/4` PASS).
   - Updated `docs/architecture/detailed_design/persistence_managers.md` (`v1.0.24`, `REQ-PRO-114`).

## 2. Verification Scope & Machine Evidence (`docs/engineering/test_evidence/tickets/ATT-10678/`)
- **Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-10678/manifest.json`](../test_evidence/tickets/ATT-10678/manifest.json) (`junit_summary.json`: `413/413` Android unit tests across `80` suites; `python_junit_summary.json`: `25/25` Python tests across `2` suites; `evidence_summary.json`; SHA-256 verified via `tools/auto_gate.py --ticket ATT-10678 --tier tier-a --write-bundle`, `[auto-gate:ATT-10678:5a4c67b3:PASS]`).
- **Tier-1 Targeted Gradle & Dependent Suites (`413/413` Android PASS across `80` suites + `25/25` Python PASS, `0` fail/err/skip, `0` compiler warnings on modified files)**:
  - Core targeted suites (`98/98` across `23` suites): `BackupAndRestoreSdkDbFilteringTest` (`4/4`), `BackupManagerWalAndIntegrityTest` (`4/4`), `BackupManagerTest` (`7/7`), `BackupManagerCredentialExclusionTest` (`2/2`), `DatabaseSchemaRegistryParityContractTest` (`2/2`), `DatabaseSchemaRegistryHrvTest` (`3/3`), `BackupMigrationCycleTest` (`8/8`), `FullRestoreValidationSecurityTest` (`8/8`), `RestoreJournalAndSecurityHardeningTest` (`4/4`), `MigrationEngineClimbsRestoreTest` (`2/2`), `MigrationEngineCredentialSanitizationTest` (`2/2`), `MigrationEngineLockSpaceRollbackTest` (`5/5`), `MigrationEnginePostRestorePrefsPreservationTest` (`4/4`), `PeriodReactiveProjectionTest` (`7/7`), `ExceptionHandlingHygieneTest` (`8/8`), `ArchitectureConformanceContractTest` (`16/16`), `DetailedDesignParityContractTest` (`3/3`), plus `63` additional dependent migration/DB/contract suites (`auto_gate.py`).
- **Static Analysis & Governance**: `:app:detekt` PASS (`0` findings across `5` modified `.kt` files); `check_static_analysis_baselines.py --require-pmd --base-ref sprint/2026-12-21_01_Früh` PASS (`detekt=8168`, `lint=128`, `pmd=60`); `verify_requirement_governance.py` PASS (`100%` REQ/TST/SYSREQ/Q1–Q5 parity); `INSTALL_REQUIRED=false` (`0` UI/Compose/string changes).

## 3. Acceptance Criteria Matrix
| AC | Requirement / Test | Verification Result | Evidence |
| :--- | :--- | :---: | :--- |
| AC-1: `.attbackup` excludes SDK DBs & sidecars | `REQ-MIG-069.1` / `TST-MIG-069.1` | **PASS** | `BackupAndRestoreSdkDbFilteringTest` (API 30+ & API 26–29 fallback + size), `BackupManagerWalAndIntegrityTest` |
| AC-2: Legacy archive with SDK DBs + sidecars restores cleanly & purges SDK files | `REQ-MIG-069.2` / `TST-MIG-069.2` | **PASS** | `BackupAndRestoreSdkDbFilteringTest` (valid & 0-byte/corrupt SDK DBs + `-wal`/`-shm`/`-journal` + extensionless DBs) |
| AC-3: Unknown (`malicious.db`), SDK-only, & forward-version DBs rejected fail-closed | `REQ-MIG-069.3` / `TST-MIG-069.3` | **PASS** | `BackupAndRestoreSdkDbFilteringTest`, `DatabaseSchemaRegistryParityContractTest`, `RestoreJournalAndSecurityHardeningTest`, `FullRestoreValidationSecurityTest` |
