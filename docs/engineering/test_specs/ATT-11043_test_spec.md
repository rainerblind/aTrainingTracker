# Stage 2: Requirement & Test Specification - ATT-11043

**Ticket**: [ATT-11043](https://atrainingtracker.atlassian.net/browse/ATT-11043) | **Parent Epic**: [ATT-235](https://atrainingtracker.atlassian.net/browse/ATT-235) (*No Crashes & App Stability*) | **Target Release**: `V5.0.0` | **Sprint**: `2026-12-30_02_Spät` | **Requirement Mapping**: `REQ-STB-065` (reconciling `REQ-STB-061.1.1` & `REQ-SET-142.7`) | **Test Spec ID**: `TST-STB-065` (plus `TST-SET-142.2`, `TST-STB-061.1`) | **Branch**: `feature/ATT-11043` | **Author**: AI Agent 1 | **Date**: 2026-12-30

---

## 1. Requirement Specification (`REQ-STB-065` [Planned])

### 1.1 Attributes
* **Priority**: High | **Type**: Non-Functional | **Verification Method**: Unit / Integration / Review
* **System Requirement(s)**: Derived (SW-only: `SYSREQ-TRK-005`, `SYSREQ-TRK-013`) — zero external sensor, RF, HAL, permission, FGS, or cloud API changes.
* **Living Docs Updated**: `docs/requirements/req_process_stability_part3.md` (`v1.0.167`), `docs/tests/tst_process_stability_part2.md` (`v1.0.293`).

### 1.2 Normative Clauses
1. **`REQ-STB-065.1` (`TrackingSQLiteOpenHelper.kt`)**: `SqliteConnectionConfig.normalizeLocalizedApplicationContext(context)` SHALL return an application-anchored `Context` (never retaining an `Activity`/`Service` reference, returning `appContext` directly when locales match or on plain-JVM `RuntimeException` fallback, and returning `context` when `applicationContext` is `null`) that re-anchors any non-empty caller `LocaleList` differing from `appContext.resources.configuration.locales` via `appContext.createConfigurationContext(overrideConfig)`.
2. **`REQ-STB-065.2` (`SportTypeDatabaseManager.java`)**: `SportTypeDbHelper` (passing `SqliteConnectionConfig.normalizeApplicationContext(context)` to `SQLiteOpenHelper` `super(...)`) and `SportTypeDatabaseManager` SHALL normalize their retained `mContext` via `SqliteConnectionConfig.normalizeLocalizedApplicationContext(context)` so localized `onCreate`, v3$\rightarrow$v4 Unicode deduplication (`REQ-SET-142.7`), v4$\rightarrow$v5 / v5$\rightarrow$v6 backfills, and `ensureSwimSportTypeExists()` honor caller locale overrides (`Locale.FRENCH`, `pl`, `de`, `ja`) without leaking `Activity`/`Service` references.

### 1.3 Acceptance Criteria (Given-When-Then)
* **Criterion 1 (`REQ-STB-065.1`)**: *Given* `null`, `appContext`, matching-locale `ActivityLikeContextWrapper(appContext)`, locale-overridden `ActivityLikeContextWrapper(frConfigContext)`, or `NullAppContextWrapper`, *When* `normalizeLocalizedApplicationContext(context)` is called, *Then* `null` returns `null`, matching-locale wrappers return `appContext` directly, locale-overridden wrappers return a distinct app-anchored `Context` resolving `R.string.sport_type_hike == "Randonnée"` (`!== wrapper`), and `NullAppContextWrapper` returns itself without NPE.
* **Criterion 2 (`REQ-STB-065.2`)**: *Given* `createConfigurationContext(Locale.FRENCH / pl / de / ja)` or a locale-overridden `ActivityLikeContextWrapper` passed to `SportTypeDbHelper` / `SportTypeDatabaseManager`, *When* `onUpgrade(db, 3, 4)` (and v4$\rightarrow$v5 / v5$\rightarrow$v6) runs, *Then* `resolveLocalizedUiName()` resolves the caller's locale (`"Randonnée"`, `"Wędrówka"`, `"Wandern"`, `"ハイキング"`), deduplicates `"RANDONNÉE"` and `"WĘDRÓWKA"` (`expected == 7`), and retains zero `Activity`/wrapper references.

### 1.4 System Invariants
* `0` `DB_VERSION` bumps (`SportTypeDbHelper.DB_VERSION == 6`); `SportTypeDatabaseManager.java <= 1,489` LoC (`<= 1,500` cap); `TrackingSQLiteOpenHelper.kt <= 300` LoC; `SqliteConnectionConfig.normalizeApplicationContext()` unchanged for all other callers; `0` `strings*.xml` edits (9-language localization parity: `N/A - 0 UI string changes`); `app/detekt-baseline.xml` untouched.

---

## 2. Test Specification (`TST-STB-065` [Planned])

### Test Case 1: `normalizeLocalizedApplicationContext` Contract (`TST-STB-065.1`)
* **Target**: `app/src/test/java/com/atrainingtracker/trainingtracker/database/DatabaseContextExceptionAndHygieneHardeningTest.kt` (`@Tst("TST-STB-065.1")`)
* **Checks**: `null -> null`; `appContext -> === appContext`; `ActivityLikeContextWrapper(appContext) -> === appContext`; `NullAppContextWrapper -> === nullAppWrapper`; `ActivityLikeContextWrapper(frConfigContext) -> !== wrapper`, `result.applicationContext === appContext`, `result.getString(R.string.sport_type_hike) == "Randonnée"`; `normalizeApplicationContext(frActivityWrapper) === appContext` unchanged.

### Test Case 2: `SportTypeDbHelper` Localized Migration & Leak-Safety (`TST-STB-065.2`)
* **Targets**: `app/src/test/java/com/atrainingtracker/banalservice/database/SportTypeRealSqliteMigrationTest.kt` (existing `@Tst("TST-SET-142.2")` + new `@Tst("TST-STB-065.2")` verifying French/German UI-name-only backfill without Strava/GC fallback) and `DatabaseContextExceptionAndHygieneHardeningTest.kt` (`@Tst("TST-STB-065.2")` verifying `SportTypeDbHelper(frActivityWrapper)` retains `!== frActivityWrapper` while resolving `"Randonnée"`).

### Test Case 3: Tier 1 Targeted Regression & Governance (`REQ-PRO-001`)
* **Commands**:
  * `./gradlew :app:testDebugUnitTest --rerun --tests "com.atrainingtracker.banalservice.database.SportTypeRealSqliteMigrationTest" --tests "com.atrainingtracker.banalservice.database.SportTypeDatabaseUpgradeTest" --tests "com.atrainingtracker.banalservice.database.SportTypeDatabasePlaceholderAndNullTest" --tests "com.atrainingtracker.banalservice.database.SportTypeSwimTemplateTest" --tests "com.atrainingtracker.trainingtracker.database.DatabaseContextExceptionAndHygieneHardeningTest" --tests "com.atrainingtracker.trainingtracker.database.SqliteSchemaParityContractTest" --tests "com.atrainingtracker.trainingtracker.build.ArchitectureConformanceContractTest" --tests "com.atrainingtracker.trainingtracker.build.DetailedDesignParityContractTest"`
  * `python3 tools/verify_requirement_governance.py`

---

## 3. Traceability Matrix

| Test Case | Scope | Method / Class Under Test | Requirement | Status |
| :--- | :--- | :--- | :--- | :--- |
| `TST-STB-065.1` | Robolectric Unit | `SqliteConnectionConfig.normalizeLocalizedApplicationContext` | `REQ-STB-065.1`, `REQ-STB-061.1.1` | Planned |
| `TST-STB-065.2` | Real SQLite / Unit | `SportTypeDbHelper`, `SportTypeDatabaseManager` | `REQ-STB-065.2`, `REQ-SET-142.7` | Planned |
| `TST-SET-142.2` | Real SQLite | `SportTypeRealSqliteMigrationTest` (`fr`/`pl` dedup) | `REQ-SET-142.7`, `REQ-STB-065.2` | Existing (Regression) |
| `TST-STB-061.1` | Robolectric Unit | `DatabaseContextExceptionAndHygieneHardeningTest` | `REQ-STB-061.1.1`, `REQ-STB-065.1` | Existing (Regression) |
