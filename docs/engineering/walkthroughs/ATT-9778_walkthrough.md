# Stage 5 Walkthrough & Verification: ATT-9778 - Merge Missing Sensor Streams & RR Intervals on Duplicate Workout Import (Stage 6 Bounce 1/5 Healed)

**Ticket**: [ATT-9778](https://rainerblind.atlassian.net/browse/ATT-9778) | **Gate 3**: [ATT-9781](https://rainerblind.atlassian.net/browse/ATT-9781) (`Erledigt`) | **Parent Epic**: [ATT-281](https://rainerblind.atlassian.net/browse/ATT-281) (*Import, Export & Backup*)  
**Target Release**: `V5.0.0` | **Active Sprint**: `2026-11-27_01_Früh` | **Branch**: `feature/ATT-9778` | **Date**: 2026-11-27  
**Requirements & Tests**: `REQ-MIG-063` (`req_data_migration_export_part2.md` `v1.0.75`) $\leftrightarrow$ `TST-MIG-063` (`tst_data_migration_export.md` `v1.0.75`) -> **`[Verified]`**  
**Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-9778/`](../test_evidence/tickets/ATT-9778/)

---

## 1. Implementation Summary (`+0 LoC` on All 4 Monoliths)
1. **UTC FIT Parity & Format-Aware Fast-Skip (`REQ-MIG-063.1`)**:
   - `FitWorkoutParser.kt` (`605/1,500` LoC): Explicit UTC (`TimeZone.getTimeZone("UTC")`) for deterministic non-UTC (`Europe/Berlin`) cross-format alignment.
   - `ExistingWorkoutsSnapshot.kt` (`225/1,500` LoC) & `LegacyImportEngine.kt` (`1,229/1,500` LoC): Source-aware `canFastSkip()` skips O(1) only on identical `WorkoutSource` (preserving legacy constructor), lets cross-format duplicates & explicit single-file imports proceed to merge, and resolves `FINISHED = 1` targets (`REQ-STB-020.4`) inside `importMutex.withLock`.
2. **All-or-Nothing Sensor & RR/HRV Merge Engine (`REQ-MIG-063.2`–`.4`, `.6`)**:
   - `WorkoutSensorMergeEngine.kt` (`844/1,500` LoC) & `WorkoutSensorMergeRepository.kt` (`1,005/1,500` LoC): Detects 100%-absent eligible streams, coalesces duplicate-timestamp incoming records (preserving atomic `(LATITUDE, LONGITUDE)` pair & Null-Island rejection), aligns per eligible missing sensor strictly against timestamps carrying that sensor within `±2,000 ms`, executes atomic `ALTER TABLE` + row `UPDATE` + `HRV_*` column auto-provisioning + `WorkoutRr.db` insertion + `HrvPostWorkoutRecomputer` (with compensatory `NULL` rollback on RR failure).
   - Preserves all user metadata, `STRAVA`/`UNWANTED` export rows, and `RAW_SENSOR` sidecars while invalidating derived `ExportType.FILE` caches; recalculates extrema (incl. cycling dynamics), power/HR physiology, `GC_DATA`, `AccumulatedSensors`, persisted-row GPS `MAP_POLYLINE`/bounds/`KnownLocations`/climbs/metadata-preserving clusters, and reactive `WorkoutMutationEvent.Finalized` / `BulkImportBatchContext` resync.
3. **`ImportStatus.MERGED`, 9-Locale Summaries & Stage 6 Bounce 1/5 Fixes (`REQ-MIG-063.5`)**:
   - Wired `mergedCount` across `LegacyImportEngine`, `BackupRestoreViewModel.kt`, `StravaBulkExportImporter.kt`, and `AutoImportManager.kt` (no Health Connect re-enqueue on `MERGED`) with 8 symmetric keys across all 9 locales and `docs/architecture.md` `v1.0.54` SWE.2 sync.
   - **Bounce 1/5 Heal (3/3 resolved)**: (1) Coalesced duplicate-timestamp records and switched `alignIncomingSamples` to per-sensor alignment (GPS atomic) so sparse missing streams are never shadowed by denser existing sensors (`+2` unit tests); (2) Removed unconditional `HRV_RMSSD`/`HRV_DFA_A1` insertion in `AccumulatedSensors` so only `RR_INTERVAL` is added and `HrvPostWorkoutRecomputer` conditionally upserts computed HRV metrics (`REQ-TRK-084.4`, `+1` integration test for `< 32` beats); (3) Derived geodesic cumulative distances via `Location.distanceBetween` on GPS-only merges onto `0 m` workouts so `DISTANCE_TOTAL_m`, `SPEED_AVERAGE_mps`, `DISTANCE_STREAM`, `GC_DATA`, and cluster matching receive true track distance (`+1` integration test).

---

## 2. Acceptance Criteria & Verification Matrix (`77/77` Core + `20/20` Contracts; `auto_gate.py` `296/296` PASS)
*Scope: Tier-1 incremental `--rerun` (`0` failed, `0` skipped) + `auto_gate.py` **`296/296` PASS across `57` dependent suites** (`57` JUnit XMLs, `1` screenshot, `59` SHA-256 hashed files archived in `docs/engineering/test_evidence/tickets/ATT-9778/`).*

| Test Suite (`app/src/test/...`) | Count | Result | Verified Scope / ACs |
| :--- | :---: | :---: | :--- |
| `WorkoutSensorMergeEngineTest` | `8/8` | **PASS** | `TST-MIG-063.2` — `±2,000 ms` per-sensor alignment, sparse non-shadowing, duplicate-ts coalescing, atomic GPS, Null-Island (AC-1, AC-4, AC-5) |
| `WorkoutSensorMergeIntegrationTest` | `7/7` | **PASS** | `TST-MIG-063.3`/`.4` — Real SQLite `ALTER TABLE`, `Europe/Berlin` UTC FIT, RR/HRV + `< 32`-beat gating + rollback, GPS-only geodesic distance & cluster matching, metadata/export immutability (AC-1–AC-5) |
| `BackupRestoreViewModelMergeTest` / `FitTest` | `4/4` + `6/6` | **PASS** | `TST-MIG-063.1`/`.5` — Single/multi-file/Strava `MERGED` summaries, batch fast-skip, batch reconciliation (AC-6) |
| `ExistingWorkoutsSnapshotTest` | `6/6` | **PASS** | `TST-MIG-063.1` — Format-aware `canFastSkip`, `< 50 ms` same-format fast-skip, cross-format pass-through (AC-6) |
| `LegacyImportEngineFitTest` / `DeduplicationTest` / `CloudRecoveryTest` | `4/4` + `9/9` + `5/5` | **PASS** | `TST-MIG-063.1`/`.5` — UTC FIT parsing, dedup mutex, cloud recovery `mergedCount` & fast-skip (AC-1, AC-6) |
| `StravaBulkExportImporterTest` / `AutoImportManagerTest` | `6/6` + `8/8` | **PASS** | `TST-MIG-063.1`/`.5` — Strava ZIP `mergedCount`, AutoImport localized summary & Health Connect guard (AC-6) |
| `AutoImportLocalizationTest` / `TranslationParityTest` | `2/2` + `12/12` | **PASS** | `TST-MIG-063.5` — 9-locale parity & format specifier audit for all 8 new string keys (AC-6) |
| `ArchitectureConformanceContractTest` / `RepositoryEngineCleanlinessContractTest` | `11/11` + `9/9` | **PASS** | `TST-MIG-063.6` — LoC ceilings (`+0` monoliths), zero public DB/Cursor getters, zero DB imports in engines |

---

## 3. Emulator Verification, Safety Linters & Governance
- **Emulator Smoke (`INSTALL_REQUIRED=true`)**: Installed Debug APK on `emulator-5554` inside `agent_emulator.py exec --ensure`, launched `com.atrainingtracker.debug/...MainActivityWithNavigation`, verified **`CRASH_LOGCAT_CLEAN`**, and visually inspected [`ATT-9778_emulator_boot.png`](img/ATT-9778_emulator_boot.png) via `read_file` (`Rule 8.5`; zero UI layout/Compose changes).
- **Static Safety Linters**: `lint_cursor_safety.py`, `lint_lifecycle_safety.py`, `lint_safe_enum.py` — **3/3 PASS**.
- **Governance & Branch Hygiene**: `verify_requirement_governance.py` **PASS**; `auto_gate.py --ticket ATT-9778 --tier tier-a --base-ref sprint/2026-11-27_01_Früh --write-bundle --advance-jira` **PASS**; `feature/ATT-9778` preserved intact for Stage 6 Cold Review (`Final Review (Agent)`).
