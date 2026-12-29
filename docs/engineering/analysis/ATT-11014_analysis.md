# Stage 1 Analysis: ATT-11014 - Cross-Variant Default `SharedPreferences` Remapping on `.attbackup` Restore

**Ticket**: [ATT-11014](https://atrainingtracker.atlassian.net/browse/ATT-11014) | **Parent Epic**: [ATT-281](https://atrainingtracker.atlassian.net/browse/ATT-281) (*Import, Export & Backup*)  
**Target Release**: `V5.0.0` (`develop`; clean cherry-pick backport to `release/V5.0.0__276`)  
**Active Sprint**: `2026-12-28_03_Nacht` (Sprint 613) | **Branch**: `feature/ATT-11014` | **Risk Tier**: `tier-a` (`2 SP`)  
**Author**: AI Agent 1 (`--as agent1`) | **Date**: 2026-12-29

---

## 1. Problem Statement & Motivation
During `ATT-8434` (`SYS-VRF-008`) `.attbackup` disaster-recovery testing on physical Pixel 10 (`66020DLCR002FL`, 2026-12-28), restoring a `1.2 GB` backup created by `com.atrainingtracker.debug` into Play Release `com.atrainingtracker` (`V5.0.0`, `vc=276`) completed without crashing (`ATT-10990` verified), but **all default `SharedPreferences` were silently orphaned**: user settings reset to defaults and completed one-shot migrations (e.g., `migration_workout_clusters_v2`) re-triggered on restart.

## 2. Root Cause Analysis & Independent Hypothesis Verification (`ATT-3534`)
* **Failure Mechanism**: Android's `PreferenceManager.getDefaultSharedPreferences(context)` reads `<dataDir>/shared_prefs/${context.packageName}_preferences.xml`. In `MigrationEngine.performFullRestore()` (`MigrationEngine.kt:377-390`), staged `shared_prefs/` is sanitized in place and swapped verbatim into live `shared_prefs/` without remapping another build variant's default preferences filename to `${context.packageName}_preferences.xml`.
* **Independent Peer Review & Verification (live `sprint/2026-12-28_03_Nacht` @ `eb1fe748`)**:
  1. **Exact Variant Matrix (`app/build.gradle:80-144`)**: `defaultConfig.applicationId = "com.atrainingtracker"`, `play` (`""`), `opensource` (`".opensource"`), `release` (`""`), `debug` (`".debug"`). Exact 4 canonical packages: `com.atrainingtracker`, `com.atrainingtracker.debug`, `com.atrainingtracker.opensource`, `com.atrainingtracker.opensource.debug`.
  2. **All Other Stores Verified Variant-Independent**: Full `grep` of `getSharedPreferences(` and `preferencesDataStore` across `app/src/main/` confirms all named `SharedPreferences` (`auth_credentials_prefs`, `device_local_permissions`, `offline_map_*`, `ble_address_type_*`, etc.) and `DataStore` files (`user_preferences`, `settings_datastore`) use fixed names; `ImportEngine.kt` never touches `shared_prefs/`.
  3. **Critical Blind Spot Found (`AuthCredentialsStore.kt:446-470` `.xml.bak` Interaction)**: `StagedPrefsXmlSanitizer.sanitizeDirectory()` runs `promoteOrDeleteBackupFiles()` on every `*.xml.bak`. If remapping renames `com.atrainingtracker.debug_preferences.xml` $\rightarrow$ `com.atrainingtracker_preferences.xml` without also removing `com.atrainingtracker.debug_preferences.xml.bak`, `promoteOrDeleteBackupFiles()` resurrects `com.atrainingtracker.debug_preferences.xml`. Conversely, an archive containing only an orphan other-variant `*.xml.bak` (or 0-byte `.xml` + non-empty `.xml.bak`) must promote from the `.bak` deterministically before cleanup.
  4. **Filesystem-Order Determinism & Cherry-Pick Parity**: Selecting among multiple canonical variant files must use a fixed priority list (not inode-dependent `listFiles()` order). `git diff release/V5.0.0__276..HEAD` on `MigrationEngine.kt` and `AuthCredentialsStore.kt` is empty (`0` lines), guaranteeing clean cherry-pick onto `release/V5.0.0__276`.

## 3. User Scope Grounding (`ATT-1250`)
* **In-Scope**:
  1. Pre-sanitization, pre-swap remapping of canonical cross-variant default `*_preferences.xml` (and companion `.xml.bak`) to `${context.packageName}_preferences.xml` inside `MigrationEngine.kt`, plus deletion of stale other-variant canonical files.
  2. Guaranteed execution of `AuthCredentialsStore.sanitizeStagedPreferencesDirectory(...)` on the remapped XML before the atomic directory swap.
  3. Unit tests (`.debug -> play`, `play -> opensource`, `opensource -> play`, `opensource.debug -> play`, same-variant no-op, stale cleanup, `.xml.bak` cases, credential sanitization parity) + real-emulator `androidTest` verification per `G52-04` (`Rule 3.3`, `ATT-10812`).
* **Out-of-Scope**: No changes to `BackupManager.createBackup()` archive layout (preserves full compatibility with existing `.attbackup` archives), no changes to `ImportEngine.kt`, no UI/`strings*.xml` edits, no direct commit to `release/V5.0.0__276`. Complexity `2 SP` and risk tier `tier-a` confirmed.

## 4. Requirement Archaeology (`REQ-PRO-022` — Chesterton's Fence Audit)
* **Original Requirement ID & Target**: Refines `REQ-MIG-066.1` (`req_data_migration_export_part2.md:351`) and `REQ-DAT-032.3` (`MigrationEngine.kt:377-390`).
* **Historical Origin & Commit Trace**: `5e66b2fa` (`ATT-10199`) moved preference sanitization to pre-swap disk-only DOM (`AuthCredentialsStore.sanitizeStagedPreferencesDirectory`); `ATT-10990` guarded `isXIncludeAware` for Android `libcore`.
* **Root Reason for Existing Formulation**: Avoid in-memory `SharedPreferencesImpl` cache clobbering post-swap and ensure credentials/cloud flags are stripped on disk before moving `restoredPrefs` into live `shared_prefs/`.
* **Preservation of Core Invariants**: Remapping runs strictly on disk inside `tempDir/shared_prefs` *before* `AuthCredentialsStore.sanitizeStagedPreferencesDirectory(...)` and *before* `swapStarted = true` — preserving zero post-swap `SharedPreferences` writes, XXE fail-closed behavior, credential stripping, and atomic rollback on any failure.

## 5. Change-Request Impact Analysis (`SUP.10` / `REQ-PRO-064`)
* **Affected Requirements**: New `REQ-DAT-056` (`REQ-DAT-056.1`–`REQ-DAT-056.3`) & `TST-DAT-056` (`TST-DAT-056.1`–`TST-DAT-056.3`) in `req_data_migration_export_part2.md` / `tst_data_migration_export.md`. **`SYS.2`/`SYS.3` Impact**: Existing `SYSREQ-DEX-005` & `SYSREQ-DEX-006` black-box behavior and `SYS-EL`/`SYS-IF` boundaries are unchanged; update §4 traceability matrix in `sysreq_data_exchange.md` & `system_software_traceability.md`.
* **Affected Architecture Elements**: `MigrationEngine.kt` only (`1` production file; `0` DB schema, `0` UI, `0` localization changes; `docs/architecture/detailed_design/` unaffected).
* **Verification Impact & Test Surface**: Targeted Robolectric unit suite for `MigrationEngine` + `AuthCredentialsStore`, plus real-emulator ART `androidTest` (`G52-04`) verifying end-to-end cross-variant restore, `PreferenceManager.getDefaultSharedPreferences` readability, and `libcore` XML sanitization on `emulator-5554`.
* **Risk Assessment & Invariants**: **HIGH (`tier-a`)** — V5.0.0 release blocker causing silent user-preference loss and migration re-runs on cross-variant restore. Minimal 1-file surgical diff preserves clean `release/V5.0.0__276` backportability.

## 6. Architectural Strategy & High-Level Solution
Add a pure disk-only helper `remapCrossVariantDefaultPreferences(stagingPrefsDir: File, targetPackageName: String)` (`@VisibleForTesting internal`) in `MigrationEngine.kt`, invoked at `MigrationEngine.kt:379` immediately before `AuthCredentialsStore.sanitizeStagedPreferencesDirectory(...)`. Using the fixed 4-variant list (`com.atrainingtracker`, `com.atrainingtracker.debug`, `com.atrainingtracker.opensource`, `com.atrainingtracker.opensource.debug`), if neither target `.xml` nor target `.xml.bak` is non-empty, atomically move (`Files.move` with `REPLACE_EXISTING` fallback) the first non-empty other-variant `.xml` (or `.xml.bak` fallback) to `${targetPackageName}_preferences.xml`, then delete all remaining stale other-variant canonical `.xml`/`.xml.bak` files (fail-closed `IOException` on move/delete failure). Non-canonical `shared_prefs/*.xml` files remain untouched.

## 7. System Invariants & Risk Assessment
* **Core Invariants**: (1) Only the 4 canonical aTrainingTracker variant filenames are eligible for remap/cleanup (never wildcard non-default prefs); (2) Same-variant target `.xml`/`.xml.bak` is never overwritten; (3) `AuthCredentialsStore.sanitizeStagedPreferencesDirectory(...)` always executes *after* remapping on the final target filename; (4) Zero post-swap `SharedPreferences` writes; (5) Any I/O or XXE error aborts pre-swap (`swapStarted == false`) leaving live storage untouched; (6) Human Decision Gate (`Final Review (Human)`) preserved.
* **Risk Rating**: **HIGH (`tier-a`)** — V5.0.0 Release Blocker.
