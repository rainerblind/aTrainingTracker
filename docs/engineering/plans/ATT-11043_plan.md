# Stage 3: Implementation Plan - ATT-11043: Locale-Preserving Context Normalization for `SportTypeDbHelper`

**Ticket**: [ATT-11043](https://atrainingtracker.atlassian.net/browse/ATT-11043) | **Parent Epic**: [ATT-235](https://atrainingtracker.atlassian.net/browse/ATT-235) (*No Crashes & App Stability*) | **Target Release**: `V5.0.0` | **Sprint**: `2026-12-30_02_Spät` | **Requirement**: `REQ-STB-065` (`.1`–`.2`) | **Test Mapping**: `TST-STB-065` (`.1`–`.2`), `TST-SET-142.2`, `TST-STB-061.1` | **Branch**: `feature/ATT-11043` | **Author**: AI Agent 1 | **Date**: 2026-12-30

---

## 1. Problem & Traceability Summary
* **Root Cause**: `ATT-10978` (`c243ad8b`) routed `SportTypeDbHelper.mContext` through `SqliteConnectionConfig.normalizeApplicationContext(context)`, which calls `context.applicationContext` and strips `Locale.FRENCH`/`pl`/`de`/`ja` from `createConfigurationContext(cfg)`, breaking v3$\rightarrow$v4 Unicode deduplication (`SportTypeRealSqliteMigrationTest` `TST-SET-142.2`, `expected:<7> but was:<8>`).
* **Requirements & Tests**: `REQ-STB-065.1` $\leftrightarrow$ `TST-STB-065.1` (`SqliteConnectionConfig.normalizeLocalizedApplicationContext`); `REQ-STB-065.2` $\leftrightarrow$ `TST-STB-065.2` + `TST-SET-142.2` (`SportTypeDbHelper` & `SportTypeDatabaseManager`).

## 2. Architecture, Concurrency, Failure/Rollback & LoC Budgets
* **Living Detailed Design (`REQ-PRO-114`)**: Update `docs/architecture/detailed_design/persistence_managers.md` §4.3 & Change History (`v1.0.36 -> v1.0.37`); verify via `DetailedDesignParityContractTest`.
* **Concurrency & Dispatcher Ownership**: `SqliteConnectionConfig.normalizeLocalizedApplicationContext(context)` is stateless, lock-free, and thread-safe (`@JvmStatic`), safe across `Dispatchers.IO`, `TrackerService.mDbExecutor`, and `SportTypeDatabaseManager.getInstance()` `@Volatile` DCL `synchronized` init. `SportTypeDbHelper.onUpgrade()` stays inside its single atomic SQLite transaction; `ensureSwimSportTypeExists()` stays `synchronized`.
* **Failure & Rollback Behavior**: `null -> null`; `normalizeApplicationContext(context) == null -> context`; any `RuntimeException` reading `resources?.configuration?.locales` or calling `appContext.createConfigurationContext(overrideConfig)` (e.g., plain-JVM MockK tests) degrades deterministically to `appContext`; `createConfigurationContext(...) ?: appContext` guards null returns. Zero schema/DB version changes; `git revert` cleanly rolls back the branch.
* **Invariants & `Rule 81`**: Zero `Activity`/`Service` wrapper retention (`mContext !== wrapper`, `mContext.applicationContext === appContext`); `normalizeApplicationContext()` unchanged for all other callers; live production reachability via `SportTypesRepository` / `TrainingApplication` (zero island components, zero new public `*DatabaseManager`/`Cursor` getters); `0` `DB_VERSION` bumps (`DB_VERSION == 6`); `0` `strings*.xml` edits; `app/detekt-baseline.xml` untouched.
* **UI Consistency (`docs/design_guidelines.md`)**: No UI changes.

| File | Current LoC | Budget / Cap | Action |
| :--- | :---: | :---: | :--- |
| `app/src/main/java/com/atrainingtracker/database/TrackingSQLiteOpenHelper.kt` | `241` | `<= 285` (`<= 1,500`) | Add `normalizeLocalizedApplicationContext(Context?)` |
| `app/src/main/java/com/atrainingtracker/banalservice/database/SportTypeDatabaseManager.java` | `1,489` | `<= 1,489` (`<= 1,500`) | Wire `mContext` (`+0` net LoC) |
| `app/src/test/java/com/atrainingtracker/trainingtracker/database/DatabaseContextExceptionAndHygieneHardeningTest.kt` | `612` | `<= 680` | Add `@Tst("TST-STB-065.1")` & `@Tst("TST-STB-065.2")` |
| `app/src/test/java/com/atrainingtracker/banalservice/database/SportTypeRealSqliteMigrationTest.kt` | `862` | `<= 920` | Add `@Tst("TST-STB-065.2")` localized-name-only test |
| `docs/architecture/detailed_design/persistence_managers.md` | `159` | `<= 175` | Document helper in §4.3 & Change History (`v1.0.37`) |

## 3. Atomic Stage 4 Implementation Steps
1. **Step 1 — Add `SqliteConnectionConfig.normalizeLocalizedApplicationContext(context)` (`REQ-STB-065.1`)**:
   * File: `app/src/main/java/com/atrainingtracker/database/TrackingSQLiteOpenHelper.kt` (import `android.content.res.Configuration`).
   * Resolve `val appContext = normalizeApplicationContext(context) ?: return context`; if `appContext === context` return `appContext`. Inside `try { ... } catch (_: RuntimeException) { appContext }`, compare `callerLocales = context.resources?.configuration?.locales` against `appConfig = appContext.resources?.configuration`; if `callerLocales != null && !callerLocales.isEmpty && appConfig != null && callerLocales != appConfig.locales`, return `appContext.createConfigurationContext(Configuration(appConfig).apply { setLocales(callerLocales) }) ?: appContext`, else `appContext`.
2. **Step 2 — Wire `SportTypeDbHelper` & `SportTypeDatabaseManager` (`REQ-STB-065.2`)**:
   * File: `app/src/main/java/com/atrainingtracker/banalservice/database/SportTypeDatabaseManager.java` (`+0` net LoC).
   * In `SportTypeDbHelper(Context)` (`L1051-1052`): keep `super(SqliteConnectionConfig.normalizeApplicationContext(context), DB_NAME, null, DB_VERSION);` and update `mContext = SqliteConnectionConfig.normalizeLocalizedApplicationContext(context);`.
   * In `SportTypeDatabaseManager(Context)` (`L72-73`): pass `SqliteConnectionConfig.normalizeLocalizedApplicationContext(context)` to `new SportTypeDbHelper(...)` and `this.mContext`.
3. **Step 3 — Sync SWE.3 Detailed Design (`REQ-PRO-114`)**:
   * File: `docs/architecture/detailed_design/persistence_managers.md`: document `normalizeLocalizedApplicationContext(context)` for `SportTypeDbHelper` / `SportTypeDatabaseManager` in §4.3 and append `v1.0.37` row.
4. **Step 4 — Add Targeted Unit & Real-SQLite Regression Tests (`TST-STB-065.1`, `TST-STB-065.2`)**:
   * `DatabaseContextExceptionAndHygieneHardeningTest.kt`: add `@Tst("TST-STB-065.1")` testing `null`, `appContext`, matching-locale `ActivityLikeContextWrapper`, `NullAppContextWrapper`, and `ActivityLikeContextWrapper(frConfigContext)` (asserting `!== wrapper`, `applicationContext === appContext`, `getString(R.string.sport_type_hike) == "Randonnée"`, and unchanged `normalizeApplicationContext`); add `@Tst("TST-STB-065.2")` verifying `SportTypeDbHelper` & `SportTypeDatabaseManager` retain zero Activity wrapper references while preserving `Locale.FRENCH`.
   * `SportTypeRealSqliteMigrationTest.kt`: verify existing `@Tst("TST-SET-142.2")` passes (`fr` `"RANDONNÉE"` + `pl` `"WĘDRÓWKA"`) and add `@Tst("TST-STB-065.2")` proving localized German/French UI-name-only v4$\rightarrow$v5 / v5$\rightarrow$v6 backfill succeeds without Strava/GC fallback columns.

## 4. Verification Plan (Stages 4–5)
* **Tier 1 Targeted & Contract Suites**:
  `./gradlew :app:testDebugUnitTest --rerun --tests "com.atrainingtracker.banalservice.database.SportTypeRealSqliteMigrationTest" --tests "com.atrainingtracker.banalservice.database.SportTypeDatabaseUpgradeTest" --tests "com.atrainingtracker.banalservice.database.SportTypeDatabasePlaceholderAndNullTest" --tests "com.atrainingtracker.banalservice.database.SportTypeSwimTemplateTest" --tests "com.atrainingtracker.trainingtracker.database.DatabaseContextExceptionAndHygieneHardeningTest" --tests "com.atrainingtracker.trainingtracker.database.SqliteSchemaParityContractTest" --tests "com.atrainingtracker.trainingtracker.build.ArchitectureConformanceContractTest" --tests "com.atrainingtracker.trainingtracker.build.DetailedDesignParityContractTest"`
* **Static Analysis, Governance & Emulator Evidence (Stage 5)**: `:app:detekt`, `check_static_analysis_baselines.py --require-pmd`, `verify_requirement_governance.py`, `emulator-5554` smoke / SQLite migration verification (`Rule 3.3` `G52-04`), and `tools/auto_gate.py --write-bundle`.
