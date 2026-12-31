# Stage 1: Problem Domain & Root Cause Analysis — ATT-11052

**Ticket**: `ATT-11052` (`2 SP`, `Verbesserung`, `tier-a`) | **Epic**: `ATT-5910` | **Target Release**: `V5.1`
**Sprint**: `2026-12-31_01_Früh` | **Branch**: `feature/ATT-11052` (base `fbabec12`) | **Author**: Lane 3 Author (`--as agent1`) | **Date**: 2026-12-31

---

## 1. Forensic Root Cause Analysis (Verified @ `fbabec12`)

| Defect / Gap | Verified `fbabec12` Location | Forensic Root Cause & Impact |
| :--- | :--- | :--- |
| **Unfiltered Pioneer Cutoff Query** | `WorkoutSummariesDatabaseManager.java:1063-1078` (`hasWorkoutBefore`, called by `hasPioneerEarlyAdopterWorkout` `:1083-1085`) | Executes `SELECT COUNT(*) FROM WorkoutSummaries WHERE TRIM(timeStart) != '' AND timeStart <= ?` with zero predicate on `WorkoutSummaries.SOURCE` (`"source"`, `:1822`). Any post-`2027-01-31` fresh install importing a single historical `.FIT`/`.TCX`/`.GPX`/Strava workout dated `<= 2027-01-31 23:59:59` irrevocably receives permanent lifetime `Pioneer` Pro status (`ProFeatureManager.kt:88-90`). |
| **Unfiltered Earliest Year Query** | `WorkoutSummariesDatabaseManager.java:1093-1114` (`getEarliestWorkoutYear`, sole prod caller `ProFeatureManager.kt:94`) | Executes `SELECT MIN(timeStart) FROM WorkoutSummaries WHERE TRIM(timeStart) != ''` without filtering on `SOURCE`. An imported pre-app historical archive (e.g., 2015 Garmin `.FIT`) poisons `pioneerSinceYear` for genuine Pioneers (e.g., native 2022 tracker) and yields a non-null year on import-only databases. |
| **Import Path Triggers Pioneer Recheck** | `WorkoutRepository.kt:592-600` $\rightarrow$ `WorkoutLiveIngestionService.kt:395-444` (`insertImportedWorkout` `:443` $\rightarrow$ `insertWorkoutSummary` `:398`) | `insertImportedWorkout` delegates to `insertWorkoutSummary(summaryValues)`, unconditionally calling `ProFeatureManager.notifyWorkoutPersisted(application)` (`:398`) on every external import (`LegacyImportEngine.kt:555`, `StravaBulkExportImporter.kt:244`, `AutoImportManager.kt`). |
| **Incremental `.attbackup` Merge Gap** | `ImportEngine.kt:465-502` (vs. full restore `MigrationEngine.kt:390-598`) | Full `.attbackup` restore swaps `databases/`+`datastore/` and restarts the app (`MigrationEngine.kt:594`), running `ProFeatureManager.init` (`:72`). Incremental `.attbackup` merge (`ImportEngine.performIncrementalImport`) inserts backed-up rows directly (`:672`, preserving `SOURCE`) without restarting and never triggers `ProFeatureManager.notifyWorkoutPersisted(context)` when `importedCount > 0`. |

---

## 2. Independent Peer Review & Verification (4-Augen-Prinzip)
1. **Collaborator Indirection Verified**: `WorkoutRepository.insertImportedWorkout` (`WorkoutRepository.kt:592-600`) is a thin facade; the actual `ProFeatureManager.notifyWorkoutPersisted(application)` call lives in `WorkoutLiveIngestionService.insertWorkoutSummary` (`:395-401`), shared by both `createNewTrackedWorkout` (`:92-111`, sets `SOURCE = 'TRACKED'` at `:106`) and `insertImportedWorkout` (`:404-444`, sets `SOURCE = source` at `:440`). Routing `insertImportedWorkout` directly to `summariesDao.insertWorkoutSummary(summaryValues)` AND guarding `insertWorkoutSummary(values)` on native/blank `SOURCE` prevents bypass via either API while keeping `createNewTrackedWorkout` and `markWorkoutFinishedBlocking` (`:158-166`, called by `TrackerService.java:1448,2644`) intact.
2. **Legacy Pre-v24 & `.attbackup` Schema Verified**: `WorkoutSummaries.SOURCE` (`"source"`, `:1822`) was introduced in DB v24 (`ATT-2186`) with `text DEFAULT 'TRACKED'` in both `CREATE_TABLE` (`:1963`) and `WorkoutSummariesMigrationHelper.kt:218`. Filtering via `COALESCE(NULLIF(TRIM(source), ''), 'TRACKED') = 'TRACKED'` honors `'TRACKED'`, `NULL`, `""`, and whitespace legacy rows while rejecting `'FIT'`, `'TCX'`, `'GPX'`, `'IMPORT'`, `'STRAVA'`, etc., with `0` `DB_VERSION` bumps.
3. **Complete Importer & Health Connect Audit**: All external workout importers (`LegacyImportEngine.kt:555` using `FitWorkoutParser`/`TcxWorkoutParser`/`GpxWorkoutParser` $\rightarrow$ `WorkoutSource.FIT`/`TCX`/`GPX`, `StravaBulkExportImporter.kt:244`, `AutoImportManager.kt`) converge on `WorkoutRepository.insertImportedWorkout`. `HealthConnectHrvImporter` writes solely to `HrvReadinessRepository` (never `WorkoutSummaries`). `ProFeatureManager.kt:87` short-circuits `alreadyPioneer || ...`, preserving already-persisted `isPioneerEarlyAdopter = true` flags irrevocably (`REQ-SET-085.3`).
4. **Existing Test Coupled to Old Loophole**: `WorkoutSummariesDatabaseManagerPioneerTest.kt:136-189` (`workoutRepository_firstPreCutoffWorkoutPersistsPermanentPioneerAndYear_TST_SET_085_7`) currently calls `repo.insertImportedWorkout(..., source = "IMPORT", ...)` and expects `isPioneerFlow.value == true`; Stage 4 must update it to verify native `TRACKED` persistence and assert non-`TRACKED` imports do not unlock Pioneer.

---

### Requirement Archaeology & Chesterton's Fence Audit
- **Original Requirement ID & Target**: Amends `REQ-SET-085.2`, `REQ-SET-085.3`, `REQ-SET-085.5`, `REQ-SET-085.10` and adds `REQ-SET-085.14` (`docs/requirements/req_settings_profiles_part2.md:1145-1187`) and `TST-SET-085` (`docs/tests/tst_settings_profiles.md:967-979`), targeting `WorkoutSummariesDatabaseManager.java`, `WorkoutLiveIngestionService.kt`, `ProFeatureManager.kt`, and `ImportEngine.kt`.
- **Historical Origin & Commit Trace**: `de0e1d55` (`ATT-51`, initial Pioneer cutoff), `e7604e49` (`ATT-6291`, `2027-01-31 23:59:59` cutoff + `TRIM(TIME_START) != ''` SQL guard), `5eeef6cf` (`ATT-10826`, pre-cutoff temporary window + immediate `notifyWorkoutPersisted` on `insertWorkoutSummary`/`insertImportedWorkout`/`markWorkoutFinishedBlocking`), `d494aa01` (`ATT-10841`, `hydratedIsPermanentPioneer` + `pioneer_pre_cutoff_body`).
- **Root Reason for Existing Formulation**: When `ATT-51`/`ATT-10826` were authored, all historical DB rows were assumed to be native `aTrainingTracker` workouts; pre-cutoff import CTA flows (`ATT-10922`) and post-`2027-01-31` Strava/FIT archive switchers were not yet gated on `SOURCE`.
- **Preservation of Core Invariants**: Exact cutoff `"2027-01-31 23:59:59"`, irrevocable already-persisted `isPioneerEarlyAdopter == true` (`REQ-SET-085.3`), temporary pre-cutoff `isPioneerActive == true` with `hydratedIsPermanentPioneer == false` (`REQ-SET-085.9`/`.12`), `BRONZE..DIAMOND > PIONEER > FREE` precedence, `OPEN_SOURCE` flavor, `FORCE_FREE`/`FORCE_PIONEER` debug overrides, `0` `DB_VERSION` bumps, and `0` UI/localization string edits remain 100% preserved.

---

## 4. Scope Bounding & Complexity Assessment (`ATT-1250`, `REQ-PRO-029`)
- **In Scope (`2 SP`, `tier-a` — cohesive entitlement & persistence boundary, no split needed)**: `TRACKED`-only SQL filter on `hasWorkoutBefore` & `getEarliestWorkoutYear`; decoupling `insertImportedWorkout` (and guarding non-`TRACKED` `insertWorkoutSummary`) from `ProFeatureManager.notifyWorkoutPersisted`; in-session `.attbackup` incremental merge Pioneer reconciliation in `ImportEngine.kt`; KDoc + SWE.3 living doc updates; Robolectric SQLite, JVM, and `G52-04` emulator `androidTest` verification.
- **Out of Scope**: Revoking already-persisted `isPioneerEarlyAdopter = true` flags; schema migrations (`DB_VERSION` stays `39`); `SupporterScreen` UI or 9-locale `strings*.xml` edits; `ATT-10922` Strava first-run CTA.

---

## Change-Request Impact Analysis
- **Affected Requirements**: Refines `REQ-SET-085` (`.2`, `.3`, `.5`, `.10`) & `TST-SET-085` (adds `TST-SET-085.9`) in `docs/requirements/req_settings_profiles_part2.md` and `docs/tests/tst_settings_profiles.md`. **SYS.2/SYS.3 Impact (`REQ-PRO-131.4`)**: `SWE-Derived` (`docs/system/system_software_traceability.md:78`, `SET`/`MON`); zero external sensor, RF, HAL/FGS, permission, or cloud API changes.
- **Affected Architecture Elements**: `WorkoutSummariesDatabaseManager.java`, `WorkoutLiveIngestionService.kt`, `ProFeatureManager.kt` (KDoc only), `ImportEngine.kt`; SWE.3 living docs `docs/architecture/detailed_design/persistence_managers.md` & `workout_repository.md`.
- **Verification Impact & Test Surface**: `WorkoutSummariesDatabaseManagerPioneerTest.kt` (real Robolectric SQLite + `WorkoutRepository`), `ProFeatureManagerTest.kt` (pure JVM), `ImportEngine` incremental `.attbackup` test, plus `G52-04` `emulator-5554` `androidTest` verifying real Android SQLite + `.attbackup` restore/merge Pioneer eligibility (`Rule 3.3`), and contract suites (`ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`, `TryWithResourcesCursorAuditTest`).
- **Risk Assessment & Invariants**: **HIGH (`tier-a`)** — directly governs lifetime Pro monetization entitlement and `.attbackup` / legacy pre-v24 user grandfathering. Mitigated by Gate 3 architectural sign-off before coding, `COALESCE(NULLIF(TRIM(source), ''), 'TRACKED') = 'TRACKED'` legacy NULL/blank tolerance, zero revocation of persisted flags, and real-SQLite + emulator verification.
