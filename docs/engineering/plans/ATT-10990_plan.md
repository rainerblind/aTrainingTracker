# Stage 3: Implementation Plan - ATT-10990: Guard `isXIncludeAware=false` for Android `libcore`

**Ticket**: [ATT-10990](https://atrainingtracker.atlassian.net/browse/ATT-10990) | **Parent Epic**: [ATT-281](https://atrainingtracker.atlassian.net/browse/ATT-281) (*Import, Export & Backup*)  
**Target Release**: `V5.0.0` (`V5.0.x` via `develop`; `release/V5.0.0__276` backport via release cherry-pick)  
**Active Sprint**: `2026-12-28_01_Früh` (Sprint 611) | **Branch**: `feature/ATT-10990` | **Risk Tier**: `tier-a` (`1 SP`)  
**Requirement Mapping**: `REQ-MIG-066` (`REQ-MIG-066.6`), `REQ-MAP-073` (`REQ-MAP-073.6`) | **Test Mapping**: `TST-MIG-066` (`TST-MIG-066.7`), `TST-MAP-076` (`TST-MAP-076.6`)  
**Author**: AI Agent 1 (`--as agent1`) | **Date**: 2026-12-28

---

## 1. Problem Description & Traceability
Wrap unguarded `isXIncludeAware = false` calls in `AuthCredentialsStore.kt:517` (`StagedPrefsXmlSanitizer.parsePreferenceXmlHardened`) and `OfflineMapThemeManager.kt:287` (`validateThemeXml`) inside `runCatching { isXIncludeAware = false }` so Android `libcore` (`DocumentBuilderFactoryImpl`) no longer throws `UnsupportedOperationException` and aborts every `.attbackup` / Google Drive restore (`REQ-MIG-066.6` $\leftrightarrow$ `TST-MIG-066.7`, `SYSREQ-DEX-005`/`SYSREQ-DEX-006`) or silently fails theme XML validation (`REQ-MAP-073.6` $\leftrightarrow$ `TST-MAP-076.6`, `SYSREQ-TRK-009`).

## 2. Architecture, Concurrency, Invariants & LoC Budgets
* **Living Detailed Design Impact (`docs/architecture/detailed_design/`)**: `None` (`MigrationEngine` / `BackupManager` / DB managers are untouched; no SWE.2/SWE.3 structural change). **UI Consistency**: `No UI changes.` (`0` `strings*.xml` edits; `0` DB schema changes).
* **Concurrency & Dispatcher Ownership**:
  * `AuthCredentialsStore.sanitizeStagedPreferencesDirectory()` executes synchronously on `MigrationEngine.performFullRestore()`'s `Dispatchers.IO` caller under `BackupManager` + `DatabaseConnectionManager` write locks, allocating a per-call `DocumentBuilderFactory`.
  * `OfflineMapThemeManager.validateThemeXml()` is stateless and thread-safe, allocating a per-call `DocumentBuilderFactory`.
  * Both test-injection hooks use `@Volatile @VisibleForTesting internal var documentBuilderFactoryProvider: () -> DocumentBuilderFactory = { DocumentBuilderFactory.newInstance() }` for cross-thread visibility and zero static-mocking fragility; tests unconditionally restore defaults in `try/finally` + `@After`.
* **Invariants & Caller Reachability (`Rule 81`)**:
  * Live production caller verified at `MigrationEngine.kt:385` (`AuthCredentialsStore.sanitizeStagedPreferencesDirectory(...)`); `OfflineMapThemeManager.validateThemeXml` remains public `@JvmStatic` utility. Zero island components; zero `*DatabaseManager`/`Cursor` getters.
  * XXE fail-closed behavior preserved: `FORBIDDEN_XML_CONSTRUCTS` regex, `isExpandEntityReferences = false`, `runCatching { isXIncludeAware = false }`, all 4 `runCatching { setFeature(...) }` calls, empty `EntityResolver` (in `AuthCredentialsStore`), and `doc.doctype != null` rejection (`SecurityException` / `false`).
  * Supporting parsers (JVM Xerces) still receive `isXIncludeAware = false`.

| File | Current LoC | Target Cap | Action |
| :--- | :---: | :---: | :--- |
| `app/src/main/java/com/atrainingtracker/trainingtracker/security/AuthCredentialsStore.kt` | `580` | `<= 600` | Update (`runCatching { isXIncludeAware = false }` + `@Volatile @VisibleForTesting` provider) |
| `app/src/main/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapThemeManager.kt` | `314` | `<= 340` | Update (`runCatching { isXIncludeAware = false }` + `@Volatile @VisibleForTesting` provider) |
| `app/src/test/java/com/atrainingtracker/trainingtracker/migration/MigrationEnginePostRestorePrefsPreservationTest.kt` | `402` | `<= 520` | Update (`@Tst("TST-MIG-066.7")` simulated `libcore` + XXE unit test) |
| `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapThemeManagerTest.kt` | `1,111` | `<= 1,220` | Update (`@Tst("TST-MAP-076.6")` simulated `libcore` + XXE unit test) |
| `app/src/androidTest/java/com/atrainingtracker/trainingtracker/security/XmlParserLibcoreCompatAndroidTest.kt` | `0` | `<= 220` | Create (`@Tst("TST-MIG-066.7")` & `@Tst("TST-MAP-076.6")` real ART `libcore` tests) |

## 3. Atomic Step-by-Step Construction Sequence (Strictly Post-Gate-3 `PASS`)
1. **Step 1 — Guard `AuthCredentialsStore.kt` (`REQ-MIG-066.6`)**:
   * Add `@Volatile @VisibleForTesting internal var documentBuilderFactoryProvider: () -> DocumentBuilderFactory = { DocumentBuilderFactory.newInstance() }` on `AuthCredentialsStore`, pass/read it in `StagedPrefsXmlSanitizer.parsePreferenceXmlHardened`, and wrap line `517` in `runCatching { isXIncludeAware = false }`.
2. **Step 2 — Guard `OfflineMapThemeManager.kt` (`REQ-MAP-073.6`)**:
   * Add `@Volatile @VisibleForTesting internal var documentBuilderFactoryProvider: () -> DocumentBuilderFactory = { DocumentBuilderFactory.newInstance() }` on `OfflineMapThemeManager`, use `documentBuilderFactoryProvider()` in `validateThemeXml`, and wrap line `287` in `runCatching { isXIncludeAware = false }`.
3. **Step 3 — JVM Unit Tests (`TST-MIG-066.7`, `TST-MAP-076.6`)**:
   * In `MigrationEnginePostRestorePrefsPreservationTest.kt`, add `@Tst("TST-MIG-066.7")` `sanitizeStagedPreferencesDirectory_toleratesLibcoreUnsupportedXInclude_andPreservesXxeProtection`: injects a delegating `DocumentBuilderFactory` throwing `UnsupportedOperationException` on `setXIncludeAware(false)`, asserts sanitization succeeds (strips credentials, resets cloud flags, preserves settings), asserts all 4 XXE `setFeature` calls executed, asserts `<!DOCTYPE` throws `SecurityException`, and asserts a supporting factory receives `setXIncludeAware(false)`.
   * In `OfflineMapThemeManagerTest.kt`, add `@Tst("TST-MAP-076.6")` `validateThemeXml_toleratesLibcoreUnsupportedXInclude_andPreservesXxeProtection`: same simulated `libcore` factory asserts valid `<rendertheme>` returns `true`, `<!DOCTYPE`/`<!ENTITY` returns `false`, all 4 XXE `setFeature` calls execute, and supporting factory receives `setXIncludeAware(false)`.
4. **Step 4 — Real Android `libcore` Instrumented Verification (`TST-MIG-066.7`, `TST-MAP-076.6`, `docs/coding_standards.md` §5.1a)**:
   * Create `XmlParserLibcoreCompatAndroidTest.kt` (`@RunWith(AndroidJUnit4::class)`) asserting: (a) raw `DocumentBuilderFactory.newInstance().isXIncludeAware = false` throws `UnsupportedOperationException` on ART (non-vacuous proof); (b) `@Tst("TST-MIG-066.7")` `AuthCredentialsStore.sanitizeStagedPreferencesDirectory` parses, strips credentials, resets cloud flags, serializes via real Android `TransformerFactory`, preserves regular keys, and rejects `<!DOCTYPE` with `SecurityException`; (c) `@Tst("TST-MAP-076.6")` `OfflineMapThemeManager.validateThemeXml` returns `true` for all 8 bundled theme XML assets and `false` for `<!DOCTYPE`/`<!ENTITY` payloads.
5. **Step 5 — Tier 1 Verification, Evidence Bundle & Living-Doc Promotion**:
   * Run targeted `:app:testPlayDebugUnitTest --rerun --tests ...`, `:app:compileOpensourceDebugKotlin`, `:app:compilePlayDebugAndroidTestKotlin`, and `python3 tools/agent_emulator.py exec --ensure -- ./gradlew :app:connectedPlayDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.atrainingtracker.trainingtracker.security.XmlParserLibcoreCompatAndroidTest`, plus `python3 tools/auto_gate.py --ticket ATT-10990 --tier tier-a --write-bundle`.

## 4. Failure, Rollback & Release Cherry-Pick Notes
* **Failure Handling**: Only `isXIncludeAware = false` is wrapped in `runCatching`; malformed XML (`IOException`), XXE (`SecurityException` / `false`), and `MigrationEngine` pre-swap rollback (`swapStarted == false`) remain strictly fail-closed.
* **Rollback & Backport**: Changes stay isolated on `feature/ATT-10990` until Stage 6 `PASS`. After squash-merge to `sprint/2026-12-28_01_Früh` $\rightarrow$ `develop`, the 2 minimal production hunks (`AuthCredentialsStore.kt` & `OfflineMapThemeManager.kt`) cherry-pick cleanly onto `release/V5.0.0__276` (`V5.0.0`); physical Pixel 10 end-to-end Google Drive restore is verified by PO in `ATT-8434` (`Rule 7.6`).
