# Stage 5 Walkthrough: ATT-11014 - Cross-Variant Default `SharedPreferences` Remapping on `.attbackup` Restore

**Ticket**: [ATT-11014](https://atrainingtracker.atlassian.net/browse/ATT-11014) | **Gate 3**: [ATT-11020](https://atrainingtracker.atlassian.net/browse/ATT-11020) (`Erledigt` / `GATE_PASSED`)  
**Parent Epic**: [ATT-281](https://atrainingtracker.atlassian.net/browse/ATT-281) | **Target Release**: `V5.0.0` (`develop`; direct cherry-pick backport to `release/V5.0.0__276`)  
**Active Sprint**: `2026-12-28_03_Nacht` (Sprint 613) | **Branch**: `feature/ATT-11014` | **Risk Tier**: `tier-a` (`2 SP`)  
**Requirements**: `REQ-DAT-056` (`REQ-DAT-056.1`–`REQ-DAT-056.3`) `[Verified]`  
**Tests**: `TST-DAT-056` (`TST-DAT-056.1`–`TST-DAT-056.3`) `[Verified]`  
**Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-11014/`](../test_evidence/tickets/ATT-11014/evidence_summary.json) | **Date**: 2026-12-29

---

## 1. Implementation Summary & LoC Compliance
1. **`MigrationEngine.kt` (`599 / 600` LoC, `1` production file)**: Added `CANONICAL_VARIANT_PACKAGES` (`com.atrainingtracker`, `com.atrainingtracker.debug`, `com.atrainingtracker.opensource`, `com.atrainingtracker.opensource.debug`) and `@VisibleForTesting internal fun remapCrossVariantDefaultPreferences(stagingPrefsDir: File, targetPackageName: String?)`, invoked at `MigrationEngine.kt:445` strictly inside `backupLock.use` and strictly **before** `AuthCredentialsStore.sanitizeStagedPreferencesDirectory(...)`, `databaseLock.writeLock()`, and `swapStarted = true`.
   * Guards null/blank/traversal/ASCII-control (`<= 0x1F`, `0x7F`) `targetPackageName`, checks `Files.isRegularFile(..., LinkOption.NOFOLLOW_LINKS)` / `!Files.isSymbolicLink(...)`, and asserts parent containment (`targetXml.toPath().toAbsolutePath().normalize().parent == stagingPath`).
   * Preserves existing non-empty target `.xml` or `.xml.bak` intact; otherwise atomically moves (`ATOMIC_MOVE` with `REPLACE_EXISTING` fallback) the highest-priority non-empty canonical other-variant `.xml` (or `.xml.bak` fallback) to `${safePackage}_preferences.xml`.
   * Fail-closed deletes all remaining other-variant canonical `.xml` and `.xml.bak` files (`IOException` on failure) so `StagedPrefsXmlSanitizer.promoteOrDeleteBackupFiles()` cannot resurrect stale files, while leaving non-canonical `shared_prefs/*.xml` untouched.
2. **Test Suites (`317 / 320` LoC + `256 / 260` LoC) & SWE.3 Doc**: Added `MigrationEngineCrossVariantPrefsRemapTest.kt` (`4` Robolectric tests covering all 4 variants, priority determinism, orphan `.xml.bak`, 0-byte target overwrite, unsafe package guard, same-variant no-op, stale cleanup, post-remap credential/XXE sanitization, and fail-closed I/O/symlink defense), added `G52-04` real-ART test in `XmlParserLibcoreCompatAndroidTest.kt`, and updated `docs/architecture/detailed_design/persistence_managers.md` (`v1.0.33`).

## 2. Verification Evidence (Tier 1 JVM + `G52-04` Real Android ART `libcore` on `emulator-5554`)

| Verification Layer | Scope / Command | Result |
| :--- | :--- | :---: |
| **Tier 1 Targeted JVM & Contract Tests** | `:app:testDebugUnitTest --rerun` across `MigrationEngineCrossVariantPrefsRemapTest` (`4`), `MigrationEnginePostRestorePrefsPreservationTest` (`5`), `MigrationEngineCredentialSanitizationTest` (`2`), `MigrationEngineLockSpaceRollbackTest` (`5`), `BackupMigrationCycleTest` (`8`), `DetailedDesignParityContractTest` (`3`) | **27/27 PASS** (`0` fail/err/skip) |
| **`G52-04` Real Android ART (`emulator-5554`)** | `agent_emulator.py exec --ensure -- ./gradlew :app:connectedPlayDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.atrainingtracker.trainingtracker.security.XmlParserLibcoreCompatAndroidTest` (`Pixel_8_Android_15(AVD) - 15`): confirms non-vacuous `libcore` `UnsupportedOperationException`, full cross-variant `MigrationEngine.performFullRestore()` (`com.atrainingtracker` $\rightarrow$ `com.atrainingtracker.debug`), preserved `migration_workout_clusters_v2`, stripped `stravaToken`, reset cloud flags, and stale `.xml`/`.xml.bak` removal | **3/3 PASS** (`0` fail/err/skip, `0` crash logcat) |
| **Build & Flavor Compilation** | `:app:compilePlayDebugKotlin`, `:app:compilePlayDebugAndroidTestKotlin`, `:app:compileOpensourceDebugKotlin` | **PASS** (`0` warnings on touched files) |
| **Automated Gate & SHA-256 Bundle** | `tools/auto_gate.py --ticket ATT-11014 --tier tier-a --base-ref sprint/2026-12-28_03_Nacht --write-bundle --advance-jira` + `tools/verify_requirement_governance.py --sync-indexes` | **PASS** (exit `0`) |

* **Method-Level `@Tst` Traceability**:
  * `TST-DAT-056.1`: `MigrationEngineCrossVariantPrefsRemapTest.performFullRestore_remapsCrossVariantMatrix_preservingSettingsAndMigrationFlags`, `remapCrossVariantDefaultPreferences_enforcesDeterministicPriority_promotesOrphanBak_overwritesEmptyTarget_andGuardsUnsafePkg`.
  * `TST-DAT-056.2`: `MigrationEngineCrossVariantPrefsRemapTest.performFullRestore_sameVariantNoOp_preservesTargetAndNonCanonical_andDeletesStaleOtherVariants`.
  * `TST-DAT-056.3`: `MigrationEngineCrossVariantPrefsRemapTest.performFullRestore_sanitizesRemappedXml_andFailsClosedPreSwapOnXxeMalformedAndUnremovableStale` & `XmlParserLibcoreCompatAndroidTest.migrationEngine_remapsCrossVariantDefaultPrefsAndSanitizesOnRealAndroidLibcore`.
* **UI / Localization**: `No UI changes; 0 strings*.xml edits; 0 SQLite schema changes.`

## 3. Requirement Archaeology (`REQ-PRO-022`) & V5.0.0 Backport Notes
* **Chesterton's Fence**: Refines `REQ-MIG-066.1` (`5e66b2fa`, `ATT-10199`) and `REQ-DAT-032.3` while preserving zero post-swap `SharedPreferences` writes, disk-only XXE-hardened DOM sanitization, credential stripping, and atomic pre-swap abort (`swapStarted == false`).
* **Cross-Lane ID Hygiene**: Re-reserved `REQ-DAT-056` / `TST-DAT-056` (releasing `055` owned by Lane 3 `ATT-10139`).
* **`release/V5.0.0__276` Backport**: Surgical 1-file production diff in `MigrationEngine.kt` (`0`-line baseline delta vs. `release/V5.0.0__276`) cherry-picks cleanly onto `release/V5.0.0__276` post-Stage-6 merge; physical Pixel 10 verification tracked in `ATT-8434` (`Rule 7.6`).
