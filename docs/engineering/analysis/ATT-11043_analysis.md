# Stage 1 Analysis: ATT-11043 - SportTypeDbHelper Locale-Preserving Context Normalization

**Ticket**: [ATT-11043](https://atrainingtracker.atlassian.net/browse/ATT-11043) | **Parent Epic**: [ATT-235](https://atrainingtracker.atlassian.net/browse/ATT-235) (*No Crashes & App Stability*) | **Target Release**: `V5.0.0` | **Sprint**: `2026-12-30_02_Spät` | **Branch**: `feature/ATT-11043` | **Author**: AI Agent 1 (`--as agent1`) | **Date**: 2026-12-30

---

## 1. Problem Statement & Motivation
Process-escape regression introduced on `develop` by `ATT-10978` (`c243ad8b`) and caught during `ATT-10997` `auto_gate.py` fan-out. `SportTypeRealSqliteMigrationTest#testUpgradeV3ToV4_deduplicatesUnicodeAndStravaAndIgnoresPlaceholdersAndInvertedPrefs_TST_SET_142_2` fails deterministically (`expected:<7> but was:<8>`) because `SportTypeDbHelper` strips `Locale.FRENCH` from `context.createConfigurationContext(frConfig)`, causing `resolveLocalizedUiName()` to return English `"Hike"` instead of French `"Randonnée"` and fail Unicode deduplication against existing `"RANDONNÉE"`.

## 2. Root Cause Analysis & Independent Hypothesis Verification
* **Confirmed Mechanism**: `c243ad8b` changed `SportTypeDbHelper(Context context)` (`SportTypeDatabaseManager.java:1051-1052`) from `super(context, ...); mContext = context;` to calling `SqliteConnectionConfig.normalizeApplicationContext(context)` (`TrackingSQLiteOpenHelper.kt:151-158`), which unconditionally returns `context.applicationContext ?: context`. Calling `.applicationContext` on a `ContextImpl` created via `createConfigurationContext(cfg)` returns the process-wide `Application` whose `Resources.configuration` carries the default host locale, discarding caller locale overrides.
* **Independent Peer Review & Verification (`ATT-3534`)**: Verified against live `sprint/2026-12-30_02_Spät` (`SportTypeDatabaseManager.java`, `TrackingSQLiteOpenHelper.kt`, `SportTypeRealSqliteMigrationTest.kt`):
  1. **Additional Unreached / Masked Failures**: Line `461` (`pl` / `"WĘDRÓWKA"`) is identically broken (unreached because line `452` fails first); lines `595` & `789` (`de`/`ja` v4$\rightarrow$v5 OSM theme & v5$\rightarrow$v6 `gcSubSport` backfills) also resolved English strings, masked only because fixtures populated `rowId`/`stravaName`/`gcName` fallbacks.
  2. **Sibling Manager Site**: `SportTypeDatabaseManager(Context)` (`SportTypeDatabaseManager.java:71-74`) also passes `normalizeApplicationContext(context)` to `SportTypeDbHelper` and `this.mContext` (used in `ensureSwimSportTypeExists()` at line `843`).
  3. **Naive Revert Risk**: Reverting to raw `mContext = context` would reintroduce `Activity`/`Service` leaks (`REQ-STB-061.1.1`) whenever a caller constructs `SportTypeDbHelper(activity)` directly.
  4. **LoC Budget Constraint**: `SportTypeDatabaseManager.java` is `1,489 / 1,500` LoC (`ArchitectureConformanceContractTest`), so placing the shared helper in `SqliteConnectionConfig` (`TrackingSQLiteOpenHelper.kt`, `241` LoC) adds `0` net lines to `SportTypeDatabaseManager.java`.
  5. **Out-of-Scope Adjacent Callers**: `DevicesDbHelper.mContext` (`DevicesDatabaseManager.java:1338`) and `WorkoutSamplesDatabaseManager.mContext` (`WorkoutSamplesDatabaseManager.java:882`) have no failing tests or ticket scope; keep `normalizeApplicationContext` semantics unchanged for all other callers.

## 3. User Scope Grounding (`ATT-1250`) & Complexity Audit
* **In-Scope**: Add a leak-free, locale-preserving application-context normalization helper in `SqliteConnectionConfig`, wire it into `SportTypeDbHelper.mContext` and `SportTypeDatabaseManager` (preserving `normalizeApplicationContext` for `SQLiteOpenHelper` `super(...)`), update `persistence_managers.md`, and verify `SportTypeRealSqliteMigrationTest` + new Activity-leak & locale-preservation regression tests.
* **Out-of-Scope**: Refactoring unrelated `SQLiteOpenHelper` subclasses (`DevicesDbHelper`, `WorkoutSamplesDatabaseManager`), bumping `SportTypeDbHelper.DB_VERSION`, or altering UI/strings.
* **Complexity & Risk Tier**: `1 SP` (within `0–5 SP`, no split needed); remains `tier-a` (`banalservice/database/` + `TrackingSQLiteOpenHelper.kt`).

## 4. Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
* **Original Requirement ID & Target**: Net-new `REQ-STB-065`, reconciling `REQ-STB-061.1.1` (`ATT-10978`, `docs/requirements/req_process_stability_part3.md`) with `REQ-SET-142.7` (`ATT-10052`, `docs/requirements/req_settings_profiles_part1.md`) without weakening either contract.
* **Historical Origin & Commit Trace**: `ATT-10052` established Unicode locale-aware v3$\rightarrow$v4 deduplication (`TST-SET-142.2`); `ATT-10978` (`c243ad8b`) added `SqliteConnectionConfig.normalizeApplicationContext()` to prevent `Activity`/`Service` leaks across all `database/` helpers.
* **Root Reason for Existing Formulation**: Retaining a raw `Activity` or `Service` `Context` inside `SQLiteOpenHelper`/`DatabaseManager` leaks UI/service graphs for the lifetime of the helper/singleton; conversely, `SportTypeDbHelper` must honor locale-overridden `Context`s for localized seeding and migration deduplication.
* **Preservation of Core Invariants**: Re-anchoring a caller's differing `LocaleList` onto `appContext.createConfigurationContext(overrideConfig)` guarantees zero `Activity`/`Service` references (anchored strictly to `appContext`) while preserving caller locale resolution (`minSdk = 26 >= 24`).

## 5. Change-Request Impact Analysis (`SUP.10`, `REQ-PRO-064`)
* **Affected Requirements**: Net-new `REQ-STB-065` (`.1`–`.2`); preserves `[Verified]` `REQ-STB-061.1.1` & `REQ-SET-142.7`. **`SYS.2`/`SYS.3` Impact**: None (SW-only under `SYSREQ-TRK-005`/`SYSREQ-TRK-013`; zero external sensor, RF, HAL, permission, FGS, or cloud API changes).
* **Affected Architecture Elements**: `TrackingSQLiteOpenHelper.kt` (`SqliteConnectionConfig`), `SportTypeDatabaseManager.java` (`SportTypeDbHelper`, `SportTypeDatabaseManager`), `docs/architecture/detailed_design/persistence_managers.md`.
* **Verification Impact & Test Surface**: `TST-STB-065` (`DatabaseContextExceptionAndHygieneHardeningTest`, `SportTypeRealSqliteMigrationTest`), existing `TST-SET-142.2`, `TST-STB-061.1`, `SportTypeDatabaseUpgradeTest`, `SportTypeSwimTemplateTest`, `SqliteSchemaParityContractTest`, `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`.
* **Risk Assessment & Invariants**: **LOW** risk — localized strictly to context normalization; `0` DB schema bumps (`DB_VERSION = 6`), `0` UI/string edits, `0` Activity/Service leaks, plain-JVM MockK safety preserved (`catch RuntimeException`).

## 6. Architectural Strategy & High-Level Solution
Add `@JvmStatic fun normalizeLocalizedApplicationContext(context: Context?): Context?` to `SqliteConnectionConfig` (`TrackingSQLiteOpenHelper.kt`):
1. Resolve `val appContext = normalizeApplicationContext(context) ?: return context`; fast-return `appContext` if `appContext === context`.
2. Inside `try { ... } catch (_: RuntimeException) { appContext }`, read `callerLocales = context.resources?.configuration?.locales` and `appConfig = appContext.resources?.configuration`.
3. If `callerLocales != null && !callerLocales.isEmpty && callerLocales != appConfig?.locales`, construct `Configuration(appConfig).apply { setLocales(callerLocales) }` and return `appContext.createConfigurationContext(overrideConfig) ?: appContext`; otherwise return `appContext`.
4. In `SportTypeDbHelper(Context)`: keep `super(SqliteConnectionConfig.normalizeApplicationContext(context), DB_NAME, null, DB_VERSION)` and set `mContext = SqliteConnectionConfig.normalizeLocalizedApplicationContext(context)`. In `SportTypeDatabaseManager(Context)`: normalize via `normalizeLocalizedApplicationContext(context)` for `SportTypeDbHelper` and `this.mContext`.

## 7. System Invariants & Risk Assessment
* **Core Invariants**: (1) Never retain an `Activity`/`Service` `Context` or wrapper in `SportTypeDbHelper.mContext` or `SportTypeDatabaseManager.mContext`; (2) `normalizeApplicationContext()` behavior unchanged for all other callers; (3) `SportTypeDatabaseManager.java <= 1,489` LoC (`<= 1,500` cap); (4) `0` `DB_VERSION` bumps, `0` `strings*.xml` edits; (5) Human Gate preserved.
* **Risk Rating**: **LOW** — Self-contained helper using standard Android API 24+ `LocaleList` + `createConfigurationContext` (`minSdk = 26`) with safe JVM fallback.
