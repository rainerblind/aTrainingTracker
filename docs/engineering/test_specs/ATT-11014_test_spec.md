# Stage 2: Requirement & Test Specification - ATT-11014: Cross-Variant Default `SharedPreferences` Remapping

**Ticket**: [ATT-11014](https://atrainingtracker.atlassian.net/browse/ATT-11014) | **Parent Epic**: [ATT-281](https://atrainingtracker.atlassian.net/browse/ATT-281) (*Import, Export & Backup*)  
**Target Release**: `V5.0.0` (`develop`; clean cherry-pick backport to `release/V5.0.0__276`)  
**Active Sprint**: `2026-12-28_03_Nacht` (Sprint 613) | **Branch**: `feature/ATT-11014` | **Risk Tier**: `tier-a`  
**Requirement Mapping**: `REQ-DAT-056` (`REQ-DAT-056.1`–`REQ-DAT-056.3`)  
**Test Spec ID**: `TST-DAT-056` (`TST-DAT-056.1`–`TST-DAT-056.3`)  
**System Requirement(s)**: `SYSREQ-DEX-005`, `SYSREQ-DEX-006` | **Author**: AI Agent 1 (`--as agent1`) | **Date**: 2026-12-29

---

## 1. Requirement Specification (`REQ-DAT-056`)

### 1.1 Attributes
* **Priority**: `Critical` | **Type**: `Functional` | **Verification Method**: `Unit`, `Integration` (including `G52-04` real-emulator `androidTest` on `emulator-5554`) | **Localization Parity**: `N/A - 0 string changes`.

### 1.2 Normative Clauses (`REQ-PRO-161` Q1–Q5 Compliant — Max 1 `SHALL`/`MUST` per Sub-Requirement)
1. **`REQ-DAT-056.1`** (*Deterministic Cross-Variant Default Preferences Remapping*): When restoring a full backup whose staged `shared_prefs` directory lacks a non-empty default preferences file (`.xml` or `.xml.bak`) for the active application package, the restore pipeline SHALL deterministically promote the highest-priority non-empty canonical aTrainingTracker variant default preferences file (`com.atrainingtracker_preferences.xml`, `com.atrainingtracker.debug_preferences.xml`, `com.atrainingtracker.opensource_preferences.xml`, or `com.atrainingtracker.opensource.debug_preferences.xml`, falling back to its `.xml.bak` companion) to `${packageName}_preferences.xml` prior to preference sanitization and atomic swap.
2. **`REQ-DAT-056.2`** (*Same-Variant Preservation & Stale Other-Variant Removal*): During pre-swap staged preferences preparation, the restore pipeline SHALL preserve any existing non-empty target-package default preferences file intact while deleting all stale canonical other-variant default preferences `.xml` and `.xml.bak` files without modifying non-canonical preference files.
3. **`REQ-DAT-056.3`** (*Post-Remap Credential Sanitization & Pre-Swap Fail-Closed Protection*): Following cross-variant default preferences remapping and stale-variant removal, the restore pipeline SHALL execute disk-only credential stripping, cloud-flag reset, and XXE-hardened XML validation on the remapped target preferences file before live directory swap, aborting without modifying live storage if any remap, deletion, or validation operation fails.

### 1.3 Acceptance Criteria (Given-When-Then)
* **AC-1 (`.debug -> play` Cross-Variant Restore & Migration Flag Preservation)**: *Given* a `.attbackup` containing `shared_prefs/com.atrainingtracker.debug_preferences.xml` (with user settings, `migration_workout_clusters_v2=true`, `stravaToken`, `uploadToDropbox=true`, `uploadToGoogleDrive=true`), *When* `MigrationEngine.performFullRestore()` runs under package `com.atrainingtracker`, *Then* live `shared_prefs/com.atrainingtracker_preferences.xml` preserves user settings and `migration_workout_clusters_v2=true`, strips `stravaToken`, resets cloud upload flags to `false`, and leaves zero `com.atrainingtracker.debug_preferences.xml*` files.
* **AC-2 (All 4 Canonical Variants & `.xml.bak` Determinism)**: *Given* cross-variant archives (`play -> opensource`, `opensource -> play`, `opensource.debug -> play`), archives with multiple canonical variant files, or an archive containing only an orphan other-variant `.xml.bak` (or 0-byte `.xml` + non-empty `.xml.bak`), *When* remapping and sanitization execute, *Then* the target `${packageName}_preferences.xml` receives the deterministically chosen content and zero stale other-variant `.xml`/`.xml.bak` files survive.
* **AC-3 (Same-Variant No-Op & Non-Canonical Protection)**: *Given* a same-variant archive containing `${packageName}_preferences.xml` alongside a non-canonical file (`offline_map_prefs.xml`) and a stale other-variant file, *When* restore executes, *Then* target and non-canonical files remain preserved intact while only stale other-variant canonical files are removed.
* **AC-4 (Fail-Closed Pre-Swap Safety & `G52-04` Real-Emulator ART Check)**: *Given* a cross-variant archive with `<!DOCTYPE`/`<!ENTITY` or malformed XML, *When* restore executes, *Then* it fails closed pre-swap leaving live `shared_prefs/` untouched; *And Given* `emulator-5554` real Android ART (`G52-04`, `Rule 3.3`), *When* instrumented `androidTest` restores a cross-variant `.attbackup` (`com.atrainingtracker_preferences.xml` into `com.atrainingtracker.debug`), *Then* remapped default prefs + real `libcore` sanitization succeed with zero crashes.

### 1.4 System Invariants & Chesterton's Fence Audit (`REQ-PRO-022`)
* **Original Requirement ID & Target**: Refines `REQ-MIG-066.1` (`req_data_migration_export_part2.md:351`) and `REQ-DAT-032.3` (`MigrationEngine.kt:377-390`).
* **Historical Origin & Commit Trace**: `5e66b2fa` (`ATT-10199`) established pre-swap disk-only DOM sanitization; `ATT-10990` guarded `isXIncludeAware` for Android `libcore`.
* **Root Reason & Invariant Preservation**: Prevented in-memory `SharedPreferencesImpl` cache clobbering post-swap and enforced XXE-hardened credential stripping. Running variant remapping strictly on disk *before* `AuthCredentialsStore.sanitizeStagedPreferencesDirectory(...)` and *before* `swapStarted = true` preserves all security, clobber-free, and rollback invariants.

---

## 2. Test Specification (`TST-DAT-056`)

| Test ID | Target File & Scope | Verification Summary |
| :--- | :--- | :--- |
| `TST-DAT-056.1` | `MigrationEngineCrossVariantPrefsRemapTest.kt` (Unit / Robolectric) | Covers `.debug -> play`, `play -> opensource`, `opensource -> play`, `opensource.debug -> play`, deterministic priority with multi-variant archives, and orphan `.xml.bak` / 0-byte `.xml` promotion via both direct helper & `performFullRestore()`. |
| `TST-DAT-056.2` | `MigrationEngineCrossVariantPrefsRemapTest.kt` (Unit / Robolectric) | Covers same-variant no-op preservation (including same-variant `.xml.bak` promotion), stale other-variant `.xml`/`.xml.bak` deletion, and non-canonical file (`offline_map_prefs.xml`, `com.other.app_preferences.xml`) preservation. |
| `TST-DAT-056.3` | `MigrationEngineCrossVariantPrefsRemapTest.kt` (Unit) + `XmlParserLibcoreCompatAndroidTest.kt` (`emulator-5554` ART, `G52-04`) | Covers post-remap credential stripping, cloud-flag reset, `climbs_workout_backfill_v1` removal, XXE/malformed pre-swap fail-closed abort, AND real-emulator `androidTest` restoring cross-variant `.attbackup` (`com.atrainingtracker_preferences.xml` -> `com.atrainingtracker.debug`) through real Android `libcore` XML DOM & `MigrationEngine.performFullRestore()`. |

* **Localization Parity**: `N/A - 0 strings*.xml changes`.
* **Tier 1 + `G52-04` Verification Commands**: `./gradlew :app:testPlayDebugUnitTest --rerun --tests "com.atrainingtracker.trainingtracker.migration.MigrationEngineCrossVariantPrefsRemapTest" --tests "com.atrainingtracker.trainingtracker.migration.MigrationEnginePostRestorePrefsPreservationTest" --tests "com.atrainingtracker.trainingtracker.migration.MigrationEngineCredentialSanitizationTest" --tests "com.atrainingtracker.trainingtracker.migration.MigrationEngineLockSpaceRollbackTest" --tests "com.atrainingtracker.trainingtracker.migration.BackupMigrationCycleTest"` + `python3 tools/agent_emulator.py exec --ensure -- ./gradlew :app:connectedPlayDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.atrainingtracker.trainingtracker.security.XmlParserLibcoreCompatAndroidTest`.

---

## 3. Traceability Matrix

| Test Case | Scope | Method Under Test | Requirement | System Req | Status |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `TST-DAT-056.1` | Unit (Robolectric) | `MigrationEngine.remapCrossVariantDefaultPreferences`, `performFullRestore` | `REQ-DAT-056.1` | `SYSREQ-DEX-005` | Planned |
| `TST-DAT-056.2` | Unit (Robolectric) | `MigrationEngine.remapCrossVariantDefaultPreferences`, `performFullRestore` | `REQ-DAT-056.2` | `SYSREQ-DEX-005` | Planned |
| `TST-DAT-056.3` | Unit + Real-ART `androidTest` (`G52-04`) | `MigrationEngine.performFullRestore` $\rightarrow$ `AuthCredentialsStore.sanitizeStagedPreferencesDirectory` | `REQ-DAT-056.3` | `SYSREQ-DEX-005`, `SYSREQ-DEX-006` | Planned |
