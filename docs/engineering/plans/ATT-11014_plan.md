# Stage 3: Implementation Plan - ATT-11014: Cross-Variant Default `SharedPreferences` Remapping

**Ticket**: [ATT-11014](https://atrainingtracker.atlassian.net/browse/ATT-11014) | **Parent Epic**: [ATT-281](https://atrainingtracker.atlassian.net/browse/ATT-281) (*Import, Export & Backup*)  
**Target Release**: `V5.0.0` (`develop`; direct cherry-pick backport to `release/V5.0.0__276`)  
**Active Sprint**: `2026-12-28_03_Nacht` (Sprint 613) | **Branch**: `feature/ATT-11014` | **Risk Tier**: `tier-a` (`2 SP`)  
**Requirement Mapping**: `REQ-DAT-056` (`REQ-DAT-056.1`–`REQ-DAT-056.3`) | **Test Mapping**: `TST-DAT-056` (`TST-DAT-056.1`–`TST-DAT-056.3`)  
**Author**: AI Agent 1 (`--as agent1`) | **Date**: 2026-12-29

---

## 1. Problem Description & Traceability
During `.attbackup` full restore in `MigrationEngine.performFullRestore()` (`MigrationEngine.kt:377-390`), staged `shared_prefs/` files are sanitized and swapped verbatim without remapping another build variant's `${sourcePkg}_preferences.xml` to `${context.packageName}_preferences.xml`. Adding deterministic pre-sanitization remapping and stale-variant cleanup in `MigrationEngine.kt` satisfies `REQ-DAT-056.1`–`REQ-DAT-056.3` $\leftrightarrow$ `TST-DAT-056.1`–`TST-DAT-056.3` (`SYSREQ-DEX-005`, `SYSREQ-DEX-006`) while keeping a minimal 1-file production diff directly cherry-pickable onto `release/V5.0.0__276`.

## 2. Architecture, Concurrency, Invariants & LoC Budgets
* **Living Detailed Design (`REQ-PRO-114`) & UI Consistency**: Update `MigrationEngine` section & Change History in `docs/architecture/detailed_design/persistence_managers.md` (verified by `DetailedDesignParityContractTest`). **UI Consistency**: `No UI changes` (`0` `strings*.xml`, `0` SQLite schema changes).
* **Concurrency & Dispatcher Ownership**: `remapCrossVariantDefaultPreferences()` executes synchronously inside `MigrationEngine.performFullRestore()` on the caller's `Dispatchers.IO` thread, strictly **inside** `BackupManager.acquireLock(context)` (`backupLock`) and strictly **before** `DatabaseConnectionManager.databaseLock.writeLock()` and `swapStarted = true`. It operates solely on private staging directory `tempDir/shared_prefs` with zero shared mutable state, zero Main-thread work, and zero `SharedPreferences` IPC.
* **Invariants & Caller Reachability (`Rule 81`)**:
  * **Exact 4-Variant Canonical List**: `CANONICAL_VARIANT_PACKAGES = listOf("com.atrainingtracker", "com.atrainingtracker.debug", "com.atrainingtracker.opensource", "com.atrainingtracker.opensource.debug")` (fixed deterministic priority independent of `File.listFiles()` inode order; zero wildcards so non-canonical `shared_prefs/*.xml` files are never altered).
  * **Strict Ordering**: `remapCrossVariantDefaultPreferences(restoredPrefs, context.packageName)` runs immediately **before** `AuthCredentialsStore.sanitizeStagedPreferencesDirectory(...)` so credential stripping, cloud-flag reset, `climbs_workout_backfill_v1` removal, and XXE fail-closed DOM checks execute on the remapped `${context.packageName}_preferences.xml` and zero stale `.xml.bak` files are resurrected by `promoteOrDeleteBackupFiles()`.
  * **Reachability**: Live production caller at `MigrationEngine.kt:378`; zero island components; zero `*DatabaseManager`/`Cursor` getters; zero post-swap `SharedPreferences` writes.

| File | Current LoC | Target Cap | Action |
| :--- | :---: | :---: | :--- |
| `app/src/main/java/com/atrainingtracker/trainingtracker/migration/MigrationEngine.kt` | `531` | `<= 600` | Update (add `CANONICAL_VARIANT_PACKAGES`, `remapCrossVariantDefaultPreferences`, wire at L378) |
| `app/src/test/java/com/atrainingtracker/trainingtracker/migration/MigrationEngineCrossVariantPrefsRemapTest.kt` | `0` | `<= 320` | Create (`@Tst("TST-DAT-056.1".."TST-DAT-056.3")` Robolectric unit & full-restore suite) |
| `app/src/androidTest/java/com/atrainingtracker/trainingtracker/security/XmlParserLibcoreCompatAndroidTest.kt` | `160` | `<= 260` | Update (add `G52-04` `@Tst("TST-DAT-056.3")` real-emulator ART cross-variant restore test) |
| `docs/architecture/detailed_design/persistence_managers.md` | `155` | `<= 180` | Update (document cross-variant prefs remap & `REQ-DAT-056` parity) |

## 3. Atomic Step-by-Step Construction Sequence (Strictly Post-Gate-3 `PASS`)
1. **Step 1 — Pre-Sanitization Cross-Variant Remapping in `MigrationEngine.kt` (`REQ-DAT-056.1`–`.3`)**:
   * Define `private val CANONICAL_VARIANT_PACKAGES = listOf("com.atrainingtracker", "com.atrainingtracker.debug", "com.atrainingtracker.opensource", "com.atrainingtracker.opensource.debug")`.
   * Add `@VisibleForTesting internal fun remapCrossVariantDefaultPreferences(stagingPrefsDir: File, targetPackageName: String)`:
     1. Return early if `!stagingPrefsDir.isDirectory`, `targetPackageName.isBlank()`, or `targetPackageName` contains `/`, `\`, or `..`.
     2. Check target presence: `hasTarget = (targetXml.isFile && targetXml.length() > 0L) || (targetBak.isFile && targetBak.length() > 0L)`.
     3. Compute `otherPackages = CANONICAL_VARIANT_PACKAGES.filter { it != targetPackageName }`.
     4. When `!hasTarget`, pick the first non-empty `${pkg}_preferences.xml` across `otherPackages`, else first non-empty `${pkg}_preferences.xml.bak` across `otherPackages`, and move it to `targetXml` via `Files.move(src.toPath(), targetXml.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)` with `REPLACE_EXISTING` fallback (fail-closed `IOException` on error), logging `Log.i(TAG, ...)`.
     5. Delete every remaining other-variant canonical `${pkg}_preferences.xml` and `${pkg}_preferences.xml.bak` in `stagingPrefsDir`, throwing `IOException` if any file still exists after `delete()` (blocking stale `.xml.bak` resurrection in `AuthCredentialsStore`).
   * Call `remapCrossVariantDefaultPreferences(restoredPrefs, context.packageName)` inside `if (restoredPrefs.exists())` at `MigrationEngine.kt:378` strictly before `AuthCredentialsStore.sanitizeStagedPreferencesDirectory(...)`.
2. **Step 2 — Targeted Robolectric Unit & Full-Restore Tests (`TST-DAT-056.1`–`.3`)**:
   * Create `MigrationEngineCrossVariantPrefsRemapTest.kt` with method-level `@Tst` tags:
     * `@Tst("TST-DAT-056.1")`: `.debug -> play`, `play -> opensource`, `opensource -> play`, `opensource.debug -> play` (both direct helper & end-to-end `performFullRestore()` with target-package `ContextWrapper`), multi-variant deterministic priority, orphan `.xml.bak` & 0-byte `.xml` + `.xml.bak` promotion, `migration_workout_clusters_v2=true` preservation.
     * `@Tst("TST-DAT-056.2")`: same-variant no-op preservation (`.xml` and `.xml.bak`), stale other-variant `.xml`/`.xml.bak` deletion (zero resurrection post-sanitization), non-canonical `shared_prefs/*.xml` protection.
     * `@Tst("TST-DAT-056.3")`: post-remap credential stripping (`stravaToken`, `auth_credentials_prefs*`), cloud-flag resets, `climbs_workout_backfill_v1` removal, XXE `<!DOCTYPE` & malformed XML fail-closed pre-swap abort leaving live `shared_prefs/` untouched, and un-deletable stale-file fail-closed `IOException`.
3. **Step 3 — Real-Emulator ART Verification (`G52-04` / `Rule 3.3`, `TST-DAT-056.3`)**:
   * Add `@Tst("TST-DAT-056.3")` `migrationEngine_remapsCrossVariantDefaultPrefsAndSanitizesOnRealAndroidLibcore()` in `XmlParserLibcoreCompatAndroidTest.kt`: builds a real `.attbackup` containing `WorkoutSummaries.db` + `shared_prefs/com.atrainingtracker_preferences.xml` (Play Release source with `migration_workout_clusters_v2=true`, user pref, `stravaToken`, `uploadToDropbox=true`) + stale `.xml.bak`, executes `MigrationEngine.performFullRestore()` against a temp-isolated `ContextWrapper` targeting `com.atrainingtracker.debug` with `appRestarter` intercepted, and verifies remapped `com.atrainingtracker.debug_preferences.xml` content, real Android `libcore` XML sanitization, and stale-file removal on `emulator-5554`.
4. **Step 4 — SWE.3 Sync, Verification & Evidence Bundle**:
   * Update `docs/architecture/detailed_design/persistence_managers.md`; run `:app:testPlayDebugUnitTest --rerun --tests ...`, `:app:compileOpensourceDebugKotlin`, `:app:detekt`, and `python3 tools/agent_emulator.py exec --ensure -- ./gradlew :app:connectedPlayDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.atrainingtracker.trainingtracker.security.XmlParserLibcoreCompatAndroidTest`; promote `REQ-DAT-056`/`TST-DAT-056` to `[Verified]`; run `python3 tools/auto_gate.py --ticket ATT-11014 --tier tier-a --write-bundle`.

## 4. Failure, Rollback & Release Cherry-Pick Notes
* **Failure & Rollback**: Any `IOException` (move/delete failure or malformed XML) or `SecurityException` (XXE) occurs strictly before `swapStarted = true`, aborting `performFullRestore()`, purging `tempDir`, and leaving live `databases/`, `shared_prefs/`, and `datastore/` untouched.
* **V5.0.0 Backport**: `MigrationEngine.kt` has `0`-line delta between `release/V5.0.0__276` and `HEAD`; the surgical 1-file production change cherry-picks cleanly onto `release/V5.0.0__276` after Stage 6 `PASS` and sprint merge.
