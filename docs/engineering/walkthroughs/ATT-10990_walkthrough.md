# Stage 5 Walkthrough: ATT-10990 - Guard `isXIncludeAware=false` for Android `libcore` XML Parsers

**Ticket**: [ATT-10990](https://atrainingtracker.atlassian.net/browse/ATT-10990) | **Gate 3**: [ATT-11000](https://atrainingtracker.atlassian.net/browse/ATT-11000) (`Erledigt` / `GATE_PASSED`)  
**Parent Epic**: [ATT-281](https://atrainingtracker.atlassian.net/browse/ATT-281) | **Target Release**: `V5.0.0` (`V5.0.x` via `develop`; `release/V5.0.0__276` backport via release cherry-pick)  
**Active Sprint**: `2026-12-28_01_Früh` (Sprint 611) | **Branch**: `feature/ATT-10990` | **Risk Tier**: `tier-a` (`1 SP`)  
**Requirements**: `REQ-MIG-066` (`REQ-MIG-066.6`), `REQ-MAP-073` (`REQ-MAP-073.6`) `[Verified]`  
**Tests**: `TST-MIG-066` (`TST-MIG-066.7`), `TST-MAP-076` (`TST-MAP-076.6`) `[Verified]`  
**Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-10990/`](../test_evidence/tickets/ATT-10990/evidence_summary.json) | **Date**: 2026-12-28

---

## 1. Implementation Summary & LoC Compliance
1. **`AuthCredentialsStore.kt` (`587 / 600` LoC)**: Wrapped `isXIncludeAware = false` inside `runCatching { isXIncludeAware = false }` in `StagedPrefsXmlSanitizer.parsePreferenceXmlHardened` (`line 517`) and added `@Volatile @VisibleForTesting internal var documentBuilderFactoryProvider` (reset in `resetForTesting`). All 4 XXE `setFeature(...)` flags, `FORBIDDEN_XML_CONSTRUCTS`, empty `EntityResolver`, `doc.doctype != null` rejection, and `TransformerFactory` `runCatching` guards remain intact.
2. **`OfflineMapThemeManager.kt` (`321 / 340` LoC)**: Wrapped `isXIncludeAware = false` inside `runCatching { isXIncludeAware = false }` in `validateThemeXml` (`line 287`) and added `@Volatile @VisibleForTesting internal var documentBuilderFactoryProvider`. All 4 XXE `setFeature(...)` flags, `FORBIDDEN_XML_CONSTRUCTS`, and `doc.doctype == null` checks remain intact.
3. **Full `app/src/main/` XML Parser Audit**: Verified zero other unguarded `DocumentBuilderFactory`, `SAXParserFactory`, `XMLInputFactory`, `TransformerFactory`, `SchemaFactory`, `isXIncludeAware`, `setXIncludeAware`, `setFeature`, or `setAttribute` sites exist (`GpxTrackpointParser.kt:147` and `TcxParser.kt:292` only set `XmlPullParserFactory.isNamespaceAware = false`).

## 2. Verification Evidence (Tier 1 JVM + Real Android ART `libcore` on `emulator-5554`)

| Verification Layer | Scope / Command | Result |
| :--- | :--- | :---: |
| **Tier 1 Targeted JVM Unit Tests** | `:app:testDebugUnitTest --rerun` across `MigrationEnginePostRestorePrefsPreservationTest` (`5`), `MigrationEngineCredentialSanitizationTest` (`2`), `AuthCredentialsStoreTest` (`9`), `OfflineMapThemeManagerTest` (`10`), `OfflineMapPeriodMutedThemeTest` (`6`) | **32/32 PASS** (`0` fail/err/skip) |
| **Real Android ART `libcore` (`emulator-5554`)** | `:app:connectedPlayDebugAndroidTest` `XmlParserLibcoreCompatAndroidTest` (`Pixel_8_Android_15(AVD) - 15`): non-vacuously confirms raw `DocumentBuilderFactory.newInstance().isXIncludeAware = false` throws `UnsupportedOperationException` on ART, verifies `AuthCredentialsStore.sanitizeStagedPreferencesDirectory` (parse + strip + serialize + XXE rejection) and `OfflineMapThemeManager.validateThemeXml` (all 8 bundled themes `true`, XXE `false`) | **2/2 PASS** (`0` fail/err/skip, `0` crash logcat) |
| **Build & Flavor Compilation** | `:app:compilePlayDebugKotlin`, `:app:compileDebugAndroidTestKotlin`, `:app:compileOpensourceDebugKotlin` | **PASS** (`0` warnings on modified files) |
| **Automated Gate & SHA-256 Bundle** | `tools/auto_gate.py --ticket ATT-10990 --tier tier-a --base-ref sprint/2026-12-28_01_Früh --write-bundle --advance-jira` + `tools/verify_requirement_governance.py` | **PASS** (exit `0`) |

* **Method-Level `@Tst` Traceability**:
  * `TST-MIG-066.7`: `MigrationEnginePostRestorePrefsPreservationTest.sanitizeStagedPreferencesDirectory_toleratesLibcoreUnsupportedXInclude_andPreservesXxeProtection` & `XmlParserLibcoreCompatAndroidTest.authCredentialsStore_sanitizesAndSerializesStagedXmlOnRealAndroidLibcore`.
  * `TST-MAP-076.6`: `OfflineMapThemeManagerTest.validateThemeXml_toleratesLibcoreUnsupportedXInclude_andPreservesXxeProtection` & `XmlParserLibcoreCompatAndroidTest.offlineMapThemeManager_validatesBundledThemesOnRealAndroidLibcore`.
* **UI / Localization**: `No UI changes; 0 strings*.xml edits; 0 DB schema changes.`

## 3. Requirement Archaeology (`REQ-PRO-022`)
### Requirement Archaeology & Chesterton's Fence Audit
* **Original Requirement ID & Target**: `REQ-MIG-066` (`REQ-MIG-066.1`) and `REQ-MAP-073` (`AuthCredentialsStore.kt:517`, `OfflineMapThemeManager.kt:287`).
* **Historical Origin & Commit Trace**: `5e66b2fa` (`ATT-10199`) and `4fb5efd9` (`ATT-10048`).
* **Root Reason for Existing Formulation**: Disabled XInclude alongside DTD/external-entity features to block XXE/XInclude injection.
* **Preservation of Core Invariants**: Wrapping `isXIncludeAware = false` in `runCatching` preserves XInclude disabling on supporting parsers (verified in JVM unit tests) and keeps all 4 XXE `setFeature` flags + `<!DOCTYPE`/`<!ENTITY` fail-closed rejection intact while fixing real Android `libcore` execution (verified on `emulator-5554`).

## 4. Release Backport & Field Verification Notes (`Rule 7.6`)
* **`release/V5.0.0__276` Backport**: After Stage 6 Cold Review `PASS` and squash-merge into `sprint/2026-12-28_01_Früh` $\rightarrow$ `develop`, the 2 minimal production hunks (`AuthCredentialsStore.kt` and `OfflineMapThemeManager.kt`) cherry-pick cleanly onto `release/V5.0.0__276` (`V5.0.0`).
* **Physical Pixel 10 Verification**: Real Pixel 10 Google Drive `.attbackup` end-to-end restore remains PO field verification in `ATT-8434` (`SYS-VRF-008`, per `Rule 7.6`).
