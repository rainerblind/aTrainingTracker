# Walkthrough: ATT-10200 — BackupRestoreViewModel SAF Path Traversal, Concurrency, Locale, Threading & Cloud Gating Hardening

- **Ticket**: `ATT-10200` (`Bug`, `5 SP`, `tier-a`, `severity-critical`, Epic `ATT-281`, Origin `ATT-10181` Finding `G-03`)
- **Target Release**: `V5.0.0`
- **Requirements / Tests**: `REQ-MIG-067` (`.1`–`.5`) / `TST-MIG-067` (`.1`–`.5`) `[Verified]`
- **Gate 3 Subtask**: `ATT-10468` (`PASSED` on Rev 1 `528da797`)
- **Evidence Bundle**: `docs/engineering/test_evidence/tickets/ATT-10200/`

## 1. Summary of Changes
1. **SAF Path-Traversal Hardening & Temp Cleanup (`REQ-MIG-067.1`)**:
   - Hardened `SecureZipExtractor.sanitizeDriveFileName()` to reject ASCII control characters (`0x00..0x1F`, `0x7F`), Windows drive-letter prefixes (`^[A-Za-z]:`, preserving ISO timestamps such as `2026-12-12T10:30:00.fit`), existing/dangling symlinks (`Files.isSymbolicLink`), path separators, and canonical-path escapes.
   - Staged SAF imports inside per-import `cacheDir/import_temp/saf_*` subdirectories in `BackupRestoreViewModel.importWorkoutFilesInternal()` with `currentCoroutineContext().ensureActive()`, try-scoped sanitization (`stageSafImportFile`), extension derivation from `tempFile.name`, and unconditional `importTempDir.deleteRecursively()` in `finally`.
   - Added unique `.attbackup` temp files with `finally` deletion in `restoreFromDropbox`, `restoreFromGoogleDrive`, and `performFullRestore`.
2. **Cancellation-Safe Concurrency & Error Containment (`REQ-MIG-067.2`)**:
   - Replaced manual semaphore release with `interactionSemaphore.withPermit { ... try { ... } finally { _interactionQueue.update { ... } } }` in `onNewClusterCandidate` and atomic `_interactionQueue.getAndUpdate { ... }.firstOrNull()` in `provideClusterDecision`.
   - Wrapped `createBackup`, `restoreFromDropbox`, and `restoreFromGoogleDrive` with `try / catch (CancellationException) { throw ce } / catch (Exception)` into localized `UiState.Error`, preserving `Unit` return types.
3. **`Locale.ROOT` `.FIT` Parity & `CancellationException` Propagation (`REQ-MIG-067.3`)**:
   - Standardized all `.lowercase`/`.uppercase` extension and format checks to `Locale.ROOT` across `BackupRestoreViewModel`, `SafDirectoryScanner`, `ImportBackupTabsScreen`, `AutoImportTabContent`, and `BackupTabContent`.
   - Added `currentCoroutineContext().ensureActive()` + `cancelSignal` early return and `CancellationException` rethrows in `SafDirectoryScanner` and all `BackupRestoreViewModel` catch blocks.
4. **Decoupled Cloud Tab Gating, Main-Thread `onBackupReady`, Progress & Timestamp Guards (`REQ-MIG-067.4`)**:
   - Decoupled account-connection flags (`isDropboxConnected`, `isGoogleDriveConnected`) for Import, Auto-Import, and Restore from backup-upload flags (`isDropboxBackupEnabled`, `isGoogleDriveBackupEnabled`) used by Backup.
   - Ran `BackupManager.createBackup` on `ioDispatcher`, reset `UiState.Idle`, and invoked `onBackupReady(uri)` on `Dispatchers.Main`.
   - Guarded `LinearProgressIndicator` with `if (state.total <= 0) 0f else (state.current.toFloat() / state.total.toFloat()).coerceIn(0f, 1f)` and `BackupTabContent` with `info.timestamp > 0L` (no `1970` epoch).
5. **Off-Main Compose/SAF I/O, Extracted `ImportMappingDialog` & 9-Locale Strings (`REQ-MIG-067.5`)**:
   - Extracted `ImportMappingDialog.kt` with nullable `Rule 82` `produceState` off-Main hydration, `analysis`-keyed state & edit preservation, and disabled `OK` until lists and auto-mappings are ready.
   - Moved SAF display-name resolution (capturing `targetFormat` pre-dispatch), `automaticBackupTimestamp` refresh, and `ClusterNamingDialog` scoring off-Main; replaced deprecated `.menuAnchor()` with `ExposedDropdownMenuAnchorType.PrimaryNotEditable`.
   - Localized all `33` migration/status keys across all `9` locales in `app/src/main/res/values*/strings_migration.xml` (`0` emojis, indexed specifiers).

## 2. LoC Budget & Static Analysis Verification
| File | Final LoC | Plan Ceiling | Status |
| :--- | ---: | ---: | :--- |
| `SecureZipExtractor.kt` | 429 | 435 | PASS |
| `SafDirectoryScanner.kt` | 146 | 150 | PASS |
| `BackupRestoreViewModel.kt` | 1,284 | 1,290 | PASS |
| `ImportMappingDialog.kt` | 184 | 185 | PASS |
| `ImportBackupTabsScreen.kt` | 1,305 | 1,310 | PASS |
| `AutoImportTabContent.kt` | 476 | 480 | PASS |
| `BackupTabContent.kt` | 395 | 395 | PASS |

- `:app:detekt`: **0 findings**; `:app:compileDebugKotlin`: **0 warnings**.

## 3. Automated & Live Emulator Verification
- **Targeted Tier-1 Suites**: `BackupRestoreSecurityAndResilienceTest`, `ImportBackupTabsCloudGatingAndUiTest`, `BackupRestoreInteractionQueueTest`, `SafDirectoryScannerTest`, `BackupImportSecurityTest`, `BackupStagingReuseTest`, `BackupCloudProviderUnificationTest`, `BackupRestoreViewModel*`, `ImportBackupTabs*`, `AutoImportLocalizationTest`, `HardcodedStringsAndUnitsContractTest`, `TranslationParityTest` (`9/9` locales), `AndroidViewModelReflectionContractTest`, `ArchitectureConformanceContractTest` — **100% PASS** (`0` fail/err/skip), plus full `auto_gate.py` Tier-A fan-out verification.
- **Live `emulator-5554` Visual Verification (`Rule 8.5` / `Rule 9.3`)**: Installed debug APK via `agent_emulator.py exec --ensure`, navigated drawer `Synchronization -> Export, Import & Backup`, verified all 4 tabs with **0 crashes/ANRs** (`logcat -b crash -d` clean), and inspected all 4 screenshots via `read_file` (crisp card spacing, clean typography, proper cloud gating, live off-Main automatic backup timestamp, zero `1970` epoch):
  - `docs/engineering/walkthroughs/img/ATT-10200_import_backup_tabs.png`
  - `docs/engineering/walkthroughs/img/ATT-10200_auto_import_tab.png`
  - `docs/engineering/walkthroughs/img/ATT-10200_backup_tab.png`
  - `docs/engineering/walkthroughs/img/ATT-10200_restore_tab.png`
