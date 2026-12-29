# Stage 5 Walkthrough: ATT-10052 - Built-in Gravel & Hike Default Sport Types

**Ticket**: [ATT-10052](https://atrainingtracker.atlassian.net/browse/ATT-10052) | **Parent Epic**: [ATT-5910](https://atrainingtracker.atlassian.net/browse/ATT-5910) | **Target Release**: `V5.0.0` | **Sprint**: `2026-12-04_01_Früh` (507) | **Requirement**: `REQ-SET-142` (`[Verified]`) | **Test Spec**: `TST-SET-142` (`[Verified]`) | **Branch**: `feature/ATT-10052` | **Date**: 2026-12-04

## 1. Implementation Summary
* **`SportTypeDatabaseManager.java` (`1,118 / 1,150` LoC, `0` PMD findings)**:
  - Added `TTSportType.GRAVEL` (`BSportType.BIKE`, `R.string.sport_type_gravel`, `gc="gravel"`, `strava="GravelRide"`, `tcx="Biking"`, `rk="Cycling"`, `tp="Bike"`) and `TTSportType.HIKE` (`BSportType.RUN`, `R.string.sport_type_hike`, `gc="hike"`, `strava="Hike"`, `tcx="Walking"`, `rk="Hiking"`, `tp="Walk"`) placed before `OTHER`, and added `ttType.getStravaName() != null` guard in `getBSportTypeFromStravaName()`.
  - Incremented `SportTypeDbHelper.DB_VERSION` `3 -> 4` (auto-reflected in `DatabaseSchemaRegistry.kt:47-48`).
  - Unified `onCreate()` (7 built-in defaults, `SWIM` unseeded) and atomic non-destructive `onUpgrade(db, oldVersion, newVersion)` (`oldVersion < 4 && newVersion >= 4`) on shared `buildDefaultSportContentValues()`, null-safe `TrainingApplication` lookups, unified `resolveSpeedBand()` (`[4.75, 8.75]` Gravel / `[0.1, 2.0]` Hike fallback on non-finite/negative/inverted bounds), and Unicode-safe `hasActiveSportType()` (`COALESCE(is_placeholder, 0) = 0` + Java `equalsIgnoreCase` over non-blank trimmed localized/English/Strava names, inserting absent rows via `AUTOINCREMENT` without clobbering existing custom IDs `6..7`).
  - Preserved `SYSTEM_SPORT_ID_THRESHOLD = 5L`, `canDelete(id) = id < 0 || id > 3`, and strict `onDowngrade` `SQLiteException`.
* **9-Language Localization (`app/src/main/res/values*/strings.xml`)**: Added `sport_type_gravel` and `sport_type_hike` across all 9 locales (`en`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`) with zero emojis and distinct names from `sport_type_walk`.

## 2. Automated Verification Evidence (Tier 1 Targeted + Static Analysis)
* **Evidence Bundle**: `docs/engineering/test_evidence/tickets/ATT-10052/`
* **Tier 1 Targeted Scope**: `88/88 PASS` (`0` failures, `0` skipped) across `16` suites + `:app:detekt` PASS + `:app:pmdMain` (`0` violations in `SportTypeDatabaseManager.java`) + `0` new compiler warnings on modified files:

| Suite | Result | Verified Scope (`TST-SET-142`) |
| :--- | :---: | :--- |
| `SportTypeRealSqliteMigrationTest` | `6/6` | Fresh v4 seeding (7 defaults), `onCreate`/`onUpgrade` column parity, IDs `6..7` preservation, Unicode (`RANDONNÉE`/`WĘDRÓWKA`) & Strava dedup, `is_placeholder = 1` non-interference, `IS NULL`, inverted prefs, idempotency, `v4->v3` downgrade throw |
| `SqliteSchemaParityContractTest` | `6/6` | `Rule 64` `onCreate` vs `onUpgrade(1 -> 4)` schema parity (`testSportTypeDbHelper_onCreateAndOnUpgradeParity_TST_DAT_032`) |
| `SportTypeDatabaseUpgradeTest` | `11/11` | `DB_VERSION == 4`, `v1 -> v3` isolation, `resolveSpeedBand()` inverted/negative/NaN/Inf guards, orphan reconciliation |
| `SportTypeDatabaseManagerStravaTest` | `5/5` | Null-safe enum fallback (`"GravelRide"` -> `BIKE`, `"Hike"` -> `RUN`, unknown -> `UNKNOWN` zero NPE) |
| `SportTypeSwimTemplateTest` | `7/7` | 7 fresh defaults (Swim absent), Swim activation -> 8 rows (`> 5`), seeded `"GravelRide"` (`_id = 6`) + custom `"TrailRun"` round-trip |
| `SportTypeViewModelRefreshTest` + `SportTypesTabsScreenComposeTest` + Contracts | `12/12` | Behavioral `createComposeRule()` UI verification of Gravel (Bike tab), Hike (Run tab), and live Swimming activation |
| `SportSpeedPriorsLoaderTest` + `DatabaseSchemaRegistryParityContractTest` + `BackupMigrationCycleTest` | `10/10` | Speed priors unchanged, `DatabaseSchemaRegistry` max v4 parity, `.attbackup` backup/restore cycle |
| `TranslationParityTest` + `TryWithResourcesCursorAuditTest` + `ArchitectureConformanceContractTest` | `31/31` | 9/9 locale parity, zero cursor leaks, LoC/architecture conformance |

## 3. Live Emulator Verification (`emulator-5554`, `Rule 8.5`)
* Deployed `com.atrainingtracker.debug` onto `emulator-5554` over an existing v3 `SportType.db` (11 historical workouts preserved). Verified live `onUpgrade(3 -> 4)` via `run-as` SQLite dump: `PRAGMA user_version = 4`, all 7 rows intact (`_id=6 Gravel BIKE GravelRide gravel Biking 4.75..8.75`, `_id=7 Hike RUN Hike hike Walking 0.1..2.0`), `CRASH_LOGCAT_CLEAN`.
* Visually inspected all 3 distinct screenshots via `read_file` (zero clipping, zero wrapping, crisp layout):
  - `docs/engineering/walkthroughs/img/ATT-10052_sport_types_all.png` (`All Sport Types` showing preserved workouts + `Hike`)
  - `docs/engineering/walkthroughs/img/ATT-10052_sport_types_bike.png` (`Ride Types` showing `MTB`, `Gravel` `17.1..31.5 km/h`, locked `bike` with 3 preserved workouts)
  - `docs/engineering/walkthroughs/img/ATT-10052_sport_types_run.png` (`Run Types` showing `walk`, `Hike` `0.4..7.2 km/h`, locked `run`)

## 4. Acceptance Criteria Verification
* **AC 1 (Fresh Install Seeding)**: MET — `SportTypeRealSqliteMigrationTest` & `SportTypeSwimTemplateTest` confirm 7 defaults (`Gravel` `BIKE`, `Hike` `RUN`, `Swimming` absent, `DB_VERSION = 4`).
* **AC 2 (Non-Destructive Upgrade & ID Preservation)**: MET — `SportTypeRealSqliteMigrationTest` & live `emulator-5554` v3->v4 upgrade confirm existing custom IDs `6..7`, Unicode/English/Strava deduplication, and `is_placeholder = 1` non-interference.
* **AC 3 (9-Language Localization Parity)**: MET — `TranslationParityTest` (`12/12 PASS`) confirms 9/9 locales with zero missing keys or emojis.
* **Stage 6 Bounce 1/5 Heal (Test-Only)**: Replaced deprecated `Locale("pl")` with `Locale.forLanguageTag("pl")` (zero compiler warnings on modified files) and added explicit Gravel inverted-prefs fallback assertions (`MIN_AVG_SPEED == 4.75`, `MAX_AVG_SPEED == 8.75`) in `SportTypeRealSqliteMigrationTest.kt` (`0` production edits).
