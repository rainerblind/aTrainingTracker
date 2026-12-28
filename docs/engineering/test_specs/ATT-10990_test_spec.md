# Stage 2: Requirement & Test Specification - ATT-10990: Android `libcore` Safe `isXIncludeAware` Guarding

**Ticket**: [ATT-10990](https://atrainingtracker.atlassian.net/browse/ATT-10990) | **Parent Epic**: [ATT-281](https://atrainingtracker.atlassian.net/browse/ATT-281) (*Import, Export & Backup*)  
**Target Release**: `V5.0.0` (`V5.0.x` via `develop`; `release/V5.0.0__276` backport via cherry-pick)  
**Active Sprint**: `2026-12-28_01_Früh` (Sprint 611) | **Branch**: `feature/ATT-10990` | **Risk Tier**: `tier-a`  
**Requirement Mapping**: `REQ-MIG-066` (`REQ-MIG-066.6`), `REQ-MAP-073` (`REQ-MAP-073.6`)  
**Test Spec ID**: `TST-MIG-066` (`TST-MIG-066.7`), `TST-MAP-076` (`TST-MAP-076.6`)  
**System Requirement(s)**: `SYSREQ-DEX-005`, `SYSREQ-DEX-006`, `SYSREQ-TRK-009` | **Author**: AI Agent 1 (`--as agent1`) | **Date**: 2026-12-28

---

## 1. Requirement Specification (`REQ-MIG-066.6`, `REQ-MAP-073.6`)

### 1.1 Attributes
* **Priority**: `Critical` (`REQ-MIG-066.6`) / `High` (`REQ-MAP-073.6`) | **Type**: `Functional` | **Verification Method**: `Unit`, `Integration` (instrumented `androidTest` on `emulator-5554`) | **Localization Parity**: `N/A - 0 string changes`.

### 1.2 Normative Clauses (`REQ-PRO-161` Q1–Q5 Compliant)
1. **`REQ-MIG-066.6`** (*Android `libcore`-Compatible XXE-Hardened XML Sanitization*): `AuthCredentialsStore.sanitizeStagedPreferencesDirectory()` SHALL tolerate XML parsers that throw `UnsupportedOperationException` when disabling XInclude awareness on Android `libcore` while continuing to disable XInclude on supporting parsers and rejecting `<!DOCTYPE` / `<!ENTITY` payloads with `SecurityException`.
2. **`REQ-MAP-073.6`** (*Android `libcore`-Compatible Theme XML Validation*): `OfflineMapThemeManager.validateThemeXml()` SHALL tolerate XML parsers that throw `UnsupportedOperationException` when disabling XInclude awareness on Android `libcore` so all bundled Mapsforge render theme XML assets validate as `true` on real Android runtimes while continuing to disable XInclude on supporting parsers and rejecting `<!DOCTYPE` / `<!ENTITY` payloads as `false`.

### 1.3 Acceptance Criteria (Given-When-Then)
* **AC-1 (`AuthCredentialsStore` simulated `libcore` + XXE)**: *Given* a `DocumentBuilderFactory` whose `setXIncludeAware(false)` throws `UnsupportedOperationException`, *When* `AuthCredentialsStore.sanitizeStagedPreferencesDirectory()` processes staged XML containing credentials + regular settings, *Then* it succeeds without throwing, strips credential keys, preserves regular keys, invokes all 4 XXE `setFeature(...)` flags, and still throws `SecurityException` on `<!DOCTYPE`/`<!ENTITY` payloads.
* **AC-2 (`OfflineMapThemeManager` simulated `libcore` + XXE)**: *Given* a `DocumentBuilderFactory` whose `setXIncludeAware(false)` throws `UnsupportedOperationException`, *When* `OfflineMapThemeManager.validateThemeXml()` parses a valid `<rendertheme>` XML vs. a `<!DOCTYPE`/`<!ENTITY` XML, *Then* it returns `true` for valid theme XML, `false` for XXE XML, and still invokes `setXIncludeAware(false)` on supporting parsers.
* **AC-3 (Real Android `libcore` Instrumented Verification — `docs/coding_standards.md` §5.1a)**: *Given* `com.atrainingtracker.debug` executing on real Android ART (`emulator-5554`), *When* `XmlParserLibcoreCompatAndroidTest` runs `AuthCredentialsStore.sanitizeStagedPreferencesDirectory()` (parse + strip + `serializeXmlDocument` + XXE rejection) and `OfflineMapThemeManager.validateThemeXml()` across bundled theme assets + XXE payloads, *Then* every assertion passes with zero `UnsupportedOperationException` crashes.
* **AC-4 (Physical Pixel 10 Field Verification — `Rule 7.6`)**: Real Pixel 10 Google Drive `.attbackup` restore remains PO field verification tracked in `ATT-8434` (`SYS-VRF-008`).

### 1.4 System Invariants
* `<!DOCTYPE`/`<!ENTITY` fail-closed rejection preserved (`SecurityException` / `false`); parsers supporting `setXIncludeAware` still receive `isXIncludeAware = false`; zero post-swap `SharedPreferences` writes; zero UI, DB schema, or `strings*.xml` modifications.

### Requirement Archaeology & Chesterton's Fence Audit
* **Original Requirement ID & Target**: `REQ-MIG-066` (`REQ-MIG-066.1`) and `REQ-MAP-073` (`AuthCredentialsStore.kt:517`, `OfflineMapThemeManager.kt:287`).
* **Historical Origin & Commit Trace**: `5e66b2fa` (`ATT-10199`) and `4fb5efd9` (`ATT-10048`).
* **Root Reason for Existing Formulation**: Disabled XInclude alongside DTD/external-entity features to prevent XXE/XInclude injection in XML parsing.
* **Preservation of Core Invariants**: Guarding `isXIncludeAware = false` preserves XInclude disabling on supporting parsers and keeps all 4 XXE `setFeature(...)` flags, `FORBIDDEN_XML_CONSTRUCTS` regex, empty `EntityResolver`, and `doc.doctype != null` checks intact while unblocking Android `libcore`.

---

## 2. Test Specification (`TST-MIG-066.7`, `TST-MAP-076.6`)

| Test ID | Target File & Method | Scope | Assertion Summary |
| :--- | :--- | :--- | :--- |
| `TST-MIG-066.7` | `MigrationEnginePostRestorePrefsPreservationTest.kt`: `sanitizeStagedPreferencesDirectory_toleratesLibcoreUnsupportedXInclude_andPreservesXxeProtection` | Unit (JVM/Robolectric) | Delegating `DocumentBuilderFactory` throws `UnsupportedOperationException` on `setXIncludeAware(false)`: sanitization succeeds, strips `stravaToken`, resets cloud flags, preserves regular keys, verifies all 4 XXE `setFeature` calls executed, rejects `<!DOCTYPE` (`SecurityException`), and verifies `setXIncludeAware(false)` is called when supported. |
| `TST-MAP-076.6` | `OfflineMapThemeManagerTest.kt`: `validateThemeXml_toleratesLibcoreUnsupportedXInclude_andPreservesXxeProtection` | Unit (JVM/Robolectric) | Delegating `DocumentBuilderFactory` throws `UnsupportedOperationException` on `setXIncludeAware(false)`: valid `<rendertheme>` returns `true`, `<!DOCTYPE`/`<!ENTITY` returns `false`, all 4 XXE `setFeature` calls execute, and supporting factory receives `setXIncludeAware(false)`. |
| `TST-MIG-066.7`, `TST-MAP-076.6` | `app/src/androidTest/.../security/XmlParserLibcoreCompatAndroidTest.kt`: `authCredentialsStore_sanitizesAndSerializesStagedXmlOnRealAndroidLibcore`, `offlineMapThemeManager_validatesBundledThemesOnRealAndroidLibcore` | Instrumented (`emulator-5554` ART) | Exercises real Android `libcore` `DocumentBuilderFactory` & `TransformerFactory` (confirming raw `DocumentBuilderFactory.newInstance().setXIncludeAware(false)` throws `UnsupportedOperationException` on ART, proving non-vacuous test!): verifies `AuthCredentialsStore.sanitizeStagedPreferencesDirectory` strips credentials/resets flags/rejects XXE and `OfflineMapThemeManager.validateThemeXml` returns `true` for all 8 bundled theme assets and `false` for XXE XML. |

* **Localization Parity**: `N/A - 0 strings*.xml changes`.
* **Tier 1 Targeted Regression Command**: `./gradlew :app:testPlayDebugUnitTest --rerun --tests "com.atrainingtracker.trainingtracker.migration.MigrationEnginePostRestorePrefsPreservationTest" --tests "com.atrainingtracker.trainingtracker.migration.MigrationEngineCredentialSanitizationTest" --tests "com.atrainingtracker.trainingtracker.security.AuthCredentialsStoreTest" --tests "com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapThemeManagerTest" --tests "com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapPeriodMutedThemeTest"` + `:app:connectedPlayDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.atrainingtracker.trainingtracker.security.XmlParserLibcoreCompatAndroidTest` on `emulator-5554`.

---

## 3. Traceability Matrix

| Test Case | Scope | Method Under Test | Requirement | System Req | Status |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `TST-MIG-066.7` | Unit + AndroidTest | `AuthCredentialsStore.sanitizeStagedPreferencesDirectory` (`parsePreferenceXmlHardened`) | `REQ-MIG-066.6` | `SYSREQ-DEX-005`, `SYSREQ-DEX-006` | Planned |
| `TST-MAP-076.6` | Unit + AndroidTest | `OfflineMapThemeManager.validateThemeXml` | `REQ-MAP-073.6` | `SYSREQ-TRK-009` | Planned |
