# Stage 1 Analysis: ATT-10990 - Guard `isXIncludeAware=false` for Android `libcore` XML Parsers

**Ticket**: [ATT-10990](https://atrainingtracker.atlassian.net/browse/ATT-10990) | **Parent Epic**: [ATT-281](https://atrainingtracker.atlassian.net/browse/ATT-281) (*Import, Export & Backup*)  
**Target Release**: `V5.0.0` (`V5.0.x` via `develop`; `release/V5.0.0__276` backport via release cherry-pick)  
**Active Sprint**: `2026-12-28_01_Früh` (Sprint 611) | **Branch**: `feature/ATT-10990` | **Risk Tier**: `tier-a` (`1 SP`)  
**Author**: AI Agent 1 (`--as agent1`) | **Date**: 2026-12-28

---

## 1. Problem Statement & Motivation
During `V5.0.0` `SYS-VRF-008` (`ATT-8434`) disaster-recovery testing on Pixel 10 (`Android 17`, `5.0.0-beta.2026-12-25` / `vc=276`), **every `.attbackup` and Google Drive restore aborted within 75 ms** with `UnsupportedOperationException: This parser does not support specification "Unknown" version "0.0"` inside `DocumentBuilderFactory.setXIncludeAware(false)` (`AuthCredentialsStore.kt:517`), reverting the restore. An identical unguarded `isXIncludeAware = false` exists in `OfflineMapThemeManager.validateThemeXml` (`OfflineMapThemeManager.kt:287`), silently forcing `validateThemeXml()` to return `false` on real Android `libcore`.

## 2. Root Cause Analysis & Independent Hypothesis Verification
* **Failure Mechanism (JVM Xerces vs. Android `libcore`)**: JVM/Robolectric unit tests execute Apache Xerces, which overrides `DocumentBuilderFactory.setXIncludeAware(boolean)`. Real Android ART (`libcore` `org.apache.harmony.xml.parsers.DocumentBuilderFactoryImpl`) does **not** override `setXIncludeAware`, falling through to the base `javax.xml.parsers.DocumentBuilderFactory.setXIncludeAware()` stub that unconditionally throws `UnsupportedOperationException`.
* **Independent Peer Review & Verification (`ATT-3534`)**: Audited live `sprint/2026-12-28_01_Früh` (`b4fef0d3`) across all of `app/src/main/` via full grep (`DocumentBuilderFactory|SAXParserFactory|XMLInputFactory|TransformerFactory|SchemaFactory|XmlPullParserFactory|isXIncludeAware|setXIncludeAware|setFeature|setAttribute`):
  1. `AuthCredentialsStore.kt:513-522` (`StagedPrefsXmlSanitizer.parsePreferenceXmlHardened`, called from `MigrationEngine.kt:385`): `isXIncludeAware = false` at line `517` is **unguarded**, unlike the 4 `runCatching { setFeature(...) }` calls at lines `518-521`. `serializeXmlDocument` (`TransformerFactory`, lines `545-549`) already wraps all 3 `setFeature`/`setAttribute` calls in `runCatching`.
  2. `OfflineMapThemeManager.kt:280-301` (`validateThemeXml`): `isXIncludeAware = false` at line `287` is **unguarded** inside outer `runCatching { ... }.getOrDefault(false)`, silently returning `false` on real Android `libcore` for every valid Mapsforge XML.
  3. `GpxTrackpointParser.kt:147` & `TcxParser.kt:292`: use `XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }` only — no `setXIncludeAware`/`setFeature`/`setAttribute` traps. **Zero** other `javax.xml.*` factory usages exist in `app/src/main/`.

## 3. User Scope Grounding (`ATT-1250`)
* **In-Scope Goals**:
  1. Guard `isXIncludeAware = false` with `runCatching { isXIncludeAware = false }` in `AuthCredentialsStore.kt:517` and `OfflineMapThemeManager.kt:287` without weakening XXE defenses.
  2. Add unit tests simulating Android `libcore` `setXIncludeAware(false)` throwing `UnsupportedOperationException` while preserving XXE rejection and XInclude disabling when supported.
  3. Add real Android `libcore` instrumented emulator tests (`androidTest` on `emulator-5554`, `docs/coding_standards.md` §5.1a) exercising both `AuthCredentialsStore.sanitizeStagedPreferencesDirectory` (parse + serialize + XXE rejection) and `OfflineMapThemeManager.validateThemeXml` (bundled themes + XXE rejection).
* **Out-of-Scope Non-Goals**:
  * No physical Pixel 10 deployment or simulated physical Google Drive restore in Phase 2 (`Rule 7.6`; real Pixel 10 end-to-end Google Drive restore is PO field verification in `ATT-8434`).
  * No direct commit to `release/V5.0.0__276` from this lane (`release/V5.0.0__276` backport occurs via controlled release cherry-pick post-Stage-6 merge).
  * No XML parser rewrite or refactor of unrelated `MigrationEngine` / `OfflineMapThemeManager` flows (`1 SP` confirmed; `tier-a` confirmed).

## 4. Requirement Archaeology (`REQ-PRO-022`)
### Requirement Archaeology & Chesterton's Fence Audit
* **Original Requirement ID & Target**: `REQ-MIG-066` (`REQ-MIG-066.1`, `docs/requirements/req_data_migration_export_part2.md`) and `REQ-MAP-073` (`docs/requirements/req_maps_navigation.md`).
* **Historical Origin & Commit Trace**: `5e66b2fa` (`ATT-10199`, `AuthCredentialsStore.kt:517`) introduced `StagedPrefsXmlSanitizer` for clobber-free disk-only restore sanitization; `4fb5efd9` (`ATT-10048`, `OfflineMapThemeManager.kt:287`) retained `validateThemeXml` for bundled Mapsforge theme validation.
* **Root Reason for Existing Formulation**: Both parsers explicitly disabled XInclude (`isXIncludeAware = false`) alongside DTD/external-entity `setFeature(...)` flags to block XXE/XInclude injection in XML inputs.
* **Preservation of Core Invariants**: Wrapping `isXIncludeAware = false` in `runCatching` preserves XInclude disabling on every parser that supports it (JVM/Xerces) while allowing Android `libcore` (which lacks XInclude support altogether) to proceed to the 4 `runCatching { setFeature(...) }` calls, `FORBIDDEN_XML_CONSTRUCTS` regex check, `EntityResolver` empty-source guard, and `doc.doctype != null` fail-closed check.

## 5. Change-Request Impact Analysis (`SUP.10` / `REQ-PRO-064`)
* **Affected Requirements**: Amend `REQ-MIG-066` (add `REQ-MIG-066.6` & `TST-MIG-066.7`) and `REQ-MAP-073` (add `REQ-MAP-073.6` & `TST-MAP-076.6`) per `REQ-PRO-161` (§5.14 feature-structured bug-fix rule). `SYS.2`/`SYS.3` impact: **None** — existing `SYSREQ-DEX-005`, `SYSREQ-DEX-006`, and `SYSREQ-TRK-009` allocations hold without interface/schema changes.
* **Affected Architecture Elements**: `AuthCredentialsStore.kt` (`StagedPrefsXmlSanitizer.parsePreferenceXmlHardened`), `OfflineMapThemeManager.kt` (`validateThemeXml`). No DB schema, UI, or `strings*.xml` changes.
* **Verification Impact & Test Surface**: Unit tests in `MigrationEnginePostRestorePrefsPreservationTest.kt` & `OfflineMapThemeManagerTest.kt` (simulated `libcore` `UnsupportedOperationException` + XXE defense) + new real-ART `androidTest` `XmlParserLibcoreCompatAndroidTest.kt` executed on `emulator-5554`.
* **Risk Assessment & Invariants**: High severity (`tier-a` crash on every real Android backup restore), minimal localized blast radius (`2` production files). Preserves XXE fail-closed behavior, zero post-swap `SharedPreferences` writes, and clean `release/V5.0.0__276` cherry-pickability.

## 6. Architectural Strategy & High-Level Solution
Wrap `isXIncludeAware = false` in `runCatching { isXIncludeAware = false }` in both `StagedPrefsXmlSanitizer.parsePreferenceXmlHardened` and `OfflineMapThemeManager.validateThemeXml`, and expose a `@Volatile @VisibleForTesting internal var documentBuilderFactoryProvider: () -> DocumentBuilderFactory = { DocumentBuilderFactory.newInstance() }` hook on both singletons so unit tests deterministically inject a delegating `DocumentBuilderFactory` that throws `UnsupportedOperationException` from `setXIncludeAware` without fragile static mocking. Verify live Android `libcore` parsing/serialization via `XmlParserLibcoreCompatAndroidTest` on `emulator-5554`.

## 7. System Invariants & Risk Assessment
* **Core Invariants**: (1) `<!DOCTYPE` / `<!ENTITY` payloads remain strictly rejected (`SecurityException` in `AuthCredentialsStore`, `false` in `OfflineMapThemeManager`); (2) Parsers supporting `setXIncludeAware` still receive `isXIncludeAware = false`; (3) Zero `SharedPreferences` post-swap clobbering, zero DB/UI/localization regressions; (4) Human Decision Gate (`Final Review (Human)`) preserved.
* **Risk Rating**: **HIGH (`tier-a`)** — Uncaught `UnsupportedOperationException` completely breaks `.attbackup` and Google Drive disaster recovery on all physical Android devices (`V5.0.0` release blocker).
