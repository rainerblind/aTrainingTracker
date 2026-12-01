# Stage 3: Implementation Plan — ATT-8191: Running Dynamics Domain, SQLite Persistence & FIT Round-Trip (Rev 2)

**Ticket**: [ATT-8191](https://rainerblind.atlassian.net/browse/ATT-8191) (`3 SP`, `tier-a`) | **Epic**: `ATT-8190` | **Sprint**: `2026-12-01_01_Früh`  
**Target Release**: `V5.0.0` | **Req**: `REQ-EXP-054` | **Test**: `TST-EXP-054` | **Branch**: `feature/ATT-8191` | **Author**: `agent1` (`Lane 1 Author`, Gate 3 `ATT-9985` Rev 2)

## 1. Architectural Design & SWE.2/SWE.3 Maintenance
- **Domain & Formatters (`banalservice/sensor/`)**: Add `SensorSubCategory.RUNNING_DYNAMICS`; append `GROUND_CONTACT_BALANCE`, `STEP_LENGTH`, `VERTICAL_RATIO` to `SensorType.java` (ordinals `0..67` immutable, `getIconResId()` -> `R.drawable.ic_cadence`); add `RunningDynamicsMath.kt` (`deriveVerticalRatioPct`) + 4 formatters (`GroundContactBalanceFormatter` strictly enforces `0.0..100.0`, `formatDominant(leftPct)` uses Garmin FIT left-foot `%`: `>=50 -> L`, `<50 -> 100-x R`); wire `MyHelper`, `ActivityType.RUN_SPEED_AND_CADENCE` (`Rule 81`), and `DeviceType.RUN_SPEED`.
- **Persistence (`database/`, `ui/aftermath/`, `migration/`)**:
  - `WorkoutSamples.db` (`+0` LoC) & `WorkoutSummaries.db` (`+0` LoC): dynamic 1-Hz columns via `SensorType.values()` and normalized `TABLE_EXTREMA_VALUES` (`TrackerService.IMPORTANT_SENSOR_TYPES`, `WorkoutRepository.streamSamples()`/`calculateAndSaveExtrema()`, `WorkoutSampleRecord`, `WorkoutDataMapper` with `"--"`/`"~~"` guard, `WorkoutCropExtremaRecomputer`, `WorkoutSensorMerge*`).
  - `Laps.db` (`LapsDatabaseManager.java`, `DB_VERSION 3 -> 4`): add 5 nullable `REAL` RD columns symmetrically (`onCreate`/`onUpgrade` `Rule 64`, `DatabaseSchemaRegistry == 4` `Rule 62`, `ImportEngine` `.attbackup` allowlist). Introduce compact `database.LapRunningDynamics` value object (preserving zero upward `.ui.*` imports in `LapsDatabaseManager.java` per `ArchitectureConformanceContractTest`), keep FQN for `ui.aftermath.LapData` (`@JvmOverloads` preserving `cropWorkout` & callers), map single/batch/save/crop symmetrically (`Rule 20`), and add a separate thin `WorkoutRepository.saveLap(..., runningDynamics: LapRunningDynamics?)` overload keeping the 8-arg `saveLap` intact (`Rule 75` MockK arity + `WorkoutRepository.kt <= 5,110 / 5,117`).
- **FIT Codec & Multi-Lap Index Parity (`exporter/writer/`, `migration/parsers/`)**: Extract `FitRunningDynamicsCodec.kt` (`Rule 36` DRY). Preserve `rawLap >= 0` in `WorkoutRepository.streamSamples()` (defaulting to `1` only when missing/`null`/`< 0`) and align `FitFileWriter.kt` lap lookup (`lapRdAccMap[lap.lapNr.toInt()]` -> persisted `LapData` RD -> `sessionRdAcc`) so 0-based imported FIT laps (`0, 1, ...`) and 1-based recorded laps (`1, 2, ...`) never collide. Wire `FitWorkoutParser.kt` & `LegacyImportEngine.kt` across `RecordMesg`, `LapMesg`, and `SessionMesg`.
- **Threading & SWE.2/SWE.3 Docs**: All DB/FIT I/O stays on `mDbExecutor`/`Dispatchers.IO`. Sync `docs/architecture.md`, `sensor_units.md`, `persistence_managers.md`, `workout_repository.md`, and `tracker_service.md` (`REQ-PRO-114`).

## 2. Target LoC Budgets (`REQ-PRO-129.2`, verified by `tools/auto_gate.py`)
| Target File | Current LoC | Budget | Notes |
| :--- | :---: | :---: | :--- |
| `SensorType.java` | 633 | <= 720 | Append 3 RD constants, `Internal unit:` Javadocs, `getIconResId()` |
| `SensorSubCategory.java` | 65 | <= 80 | Add `RUNNING_DYNAMICS` |
| `SensorCategory.java` | 93 | <= 100 | Update Javadoc count (`68 -> 71`) |
| `ActivityType.java` | 250 | <= 270 | Add 3 RD sensors to `RUN_SPEED_AND_CADENCE` |
| `DeviceType.java` | 304 | <= 320 | Map `STEP_LENGTH` -> `RUN_SPEED` |
| `MyHelper.java` | 177 | <= 215 | `VO` (`cm`/`in`) & `STEP_LENGTH` (`m`/`ft`) unit resolvers |
| `RunningDynamicsMath.kt` *(new)* | 0 | <= 120 | Pure-JVM bounds, conversions & `deriveVerticalRatioPct` |
| `VerticalOscillationFormatter.kt` *(new)* | 0 | <= 80 | Metric `cm` / Imperial `in` (1dp) |
| `GroundContactBalanceFormatter.kt` *(new)* | 0 | <= 100 | `0.0..100.0` bounds, localized `% L / % R` + `formatDominant()` |
| `StepLengthFormatter.kt` *(new)* | 0 | <= 80 | Metric `m` / Imperial `ft` (2dp) |
| `VerticalRatioFormatter.kt` *(new)* | 0 | <= 80 | `%` (1dp) |
| `LapRunningDynamics.kt` *(new, `database/`)* | 0 | <= 60 | Compact immutable 5-field lap RD VO (zero `.ui.*` coupling) |
| `LapsDatabaseManager.java` | 597 | <= 760 | `DB_VERSION 3 -> 4`, 5 nullable `REAL` cols, `Rule 20`/`64`, `0` `.ui.*` imports |
| `LapData.kt` | 59 | <= 95 | `@JvmOverloads` + 5 nullable RD fields (default `null`) |
| `ImportEngine.kt` | 897 | <= 920 | Add 5 `Laps` RD cols to `.attbackup` merge allowlist |
| `WorkoutExportHeader.kt` | 129 | <= 150 | Add 3 RD fields to `WorkoutSampleRecord` |
| `WorkoutRepository.kt` *(monolith)* | 5,094 | <= 5,110 | `<= 12` net LoC: `streamSamples` (`rawLap >= 0`), extrema, thin `saveLap` overload |
| `WorkoutDataMapper.kt` | 1,098 | <= 1,140 | Add 3 RD sensors to `sensorsToCheck` & `createExtremaRow` (`"--"`/`"~~"`) |
| `WorkoutCropExtremaRecomputer.kt` | 278 | <= 295 | Add 3 RD sensors to `POSITIVE_ONLY_SENSORS` |
| `WorkoutSensorMergeEngine.kt` | 855 | <= 875 | Add 3 RD sensors to mergeable sensor list |
| `WorkoutSensorMergeRepository.kt` | 1,005 | <= 1,025 | Add 3 RD sensors to extrema recomputation list |
| `TrackerService.java` *(monolith)* | 3,080 | <= 3,120 | `IMPORTANT_SENSOR_TYPES` + live auto-VR fallback |
| `FitRunningDynamicsCodec.kt` *(new)* | 0 | <= 260 | DRY FIT `Record`/`Lap`/`Session` RD codec + accumulator |
| `FitFileWriter.kt` | 1,272 | <= 1,300 | Delegate RD export to codec + 0/1-based `lapNr` + `LapData` fallback |
| `FitWorkoutParser.kt` | 648 | <= 720 | Delegate RD decode (`Record`/`Lap`/`Session`) to codec |
| `ParsedWorkoutData.kt` | 80 | <= 105 | Add 5 nullable session RD fallback fields |
| `LegacyImportEngine.kt` | 1,269 | <= 1,330 | Persist lap RD (`LapRunningDynamics`) & session RD fallback extrema |
| `WorkoutSummariesDatabaseManager.java` | 3,143 | <= 3,148 | `+0` LoC untouched (`TABLE_EXTREMA_VALUES` normalized) |
| `WorkoutSamplesDatabaseManager.java` | 1,478 | <= 1,500 | `+0` LoC untouched (`makeColumns` dynamic) |

## 3. Atomic Construction Sequence (Stage 4 — STRICTLY AFTER GATE 3 PASS)
1. **Step 1 (Domain, Formatters, Reachability & 9-Locale Strings — `REQ-EXP-054.1`/`.2`)**: Add `RunningDynamicsMath.kt`, 4 formatters, `SensorSubCategory.RUNNING_DYNAMICS`, append 3 `SensorType`s (`Internal unit:` Javadocs + `getIconResId()` -> `ic_cadence`), wire `MyHelper`, `ActivityType.RUN_SPEED_AND_CADENCE`, `DeviceType.RUN_SPEED`, and 9-locale `strings_cockpit.xml`/`strings_devices.xml`. Update `SensorCategoryAndSelectorContractTest` & `ActivityTypeTest`; add `RunningDynamicsFormattersTest` & `RunningDynamicsMathTest` (`// TST-EXP-054.1`, `// TST-EXP-054.2`).
2. **Step 2 (SQLite `Laps.db` v3->v4, Persistence & `.attbackup` Symmetry — `REQ-EXP-054.3`)**: Add `database.LapRunningDynamics`, bump `LapsDbHelper` `3 -> 4` (symmetric `onCreate`/`onUpgrade`, zero `.ui.*` imports), extend `LapData` (`@JvmOverloads`) & `LapsDatabaseManager` single/batch/save/crop (`Rule 20`), update `ImportEngine.kt` allowlist, wire all 5 RD sensors into `WorkoutExportHeader`, `WorkoutRepository` (`rawLap >= 0`, thin `saveLap` overload keeping 8-arg untouched), `WorkoutDataMapper` (`"--"`/`"~~"` guard), `WorkoutCropExtremaRecomputer`, `WorkoutSensorMerge*`, and `TrackerService`. Update `DatabaseMigrationIndexTest` (v4) & `LapsDatabaseManagerTest` (v4 + stubbed `AVG_*` cursor cols); add `LapsDatabaseMigrationV4Test` & extend `WorkoutRepositoryProjectionTest` (`// TST-EXP-054.3`).
3. **Step 3 (Lossless FIT Codec, Export & Multi-Lap Import Round-Trip — `REQ-EXP-054.4`)**: Add `FitRunningDynamicsCodec.kt`; refactor `FitFileWriter.kt` for all 5 RD metrics + 0/1-based `lapNr` & `LapData` RD fallback before `sessionRdAcc`; wire `FitWorkoutParser.kt`, `ParsedWorkoutData.kt`, `ParsedLap`, and `LegacyImportEngine.kt`. Add `FitRunningDynamicsRoundTripTest` (incl. distinct 0-based multi-lap `lap 0` vs `lap 1` & summary-only lap fallback) and extend `FitFileWriterTest`/`FitWorkoutParserTest` (`// TST-EXP-054.4`).
4. **Step 4 (SWE.2/SWE.3 Living Docs & Governance — `REQ-EXP-054.5`)**: Sync `docs/architecture/sensor_units.md` (`71` constants), `docs/architecture.md`, `persistence_managers.md`, `workout_repository.md`, and `tracker_service.md`; run `verify_requirement_governance.py` and architecture contracts (`// TST-EXP-054.5`).

## 4. Upgrade-Path Behaviour (`§5.6`), Invariants & Verification
- **Existing Users After Update**: Existing `Laps.db` v3 rows upgrade cleanly to v4 with `NULL` RD cols (zero data loss); legacy `WorkoutSamples.db` tables read `NULL`; `VO`/`GCT` move into `Running Dynamics` sub-category preserving saved Cockpit layouts (ordinals `0..67` immutable). Zero new Compose layouts (`EditSensorFieldDialog` renders `SensorSubCategory` automatically).
- **Invariants & Rollback**: Ordinals `0..67` immutable; `onCreate == onUpgrade` v4 DDL parity; `DatabaseSchemaRegistry == 4`; zero `.ui.*` imports in `LapsDatabaseManager.java`; 8-arg `WorkoutRepository.saveLap` untouched (`Rule 75`); `ANT-Android-SDKs` untouched; isolated on `feature/ATT-8191`.
- **Tier-1 Verification Command**: `./gradlew :app:testDebugUnitTest --rerun --tests "*RunningDynamics*" --tests "*LapsDatabaseMigrationV4Test" --tests "*LapsDatabaseManagerTest" --tests "*DatabaseMigrationIndexTest" --tests "*SqliteSchemaParityContractTest" --tests "*SensorCategoryAndSelectorContractTest" --tests "*SensorTypeUnitsContractTest" --tests "*ActivityTypeTest" --tests "*FitFileWriterTest" --tests "*FitWorkoutParserTest" --tests "*FitLosslessRoundTripTest" --tests "*WorkoutRepositoryProjectionTest" --tests "*TrackerServiceLapTest" --tests "*TrackerServiceMainThreadSqlOffloadTest" --tests "*DatabaseSchemaRegistryParityContractTest" --tests "*BackupMigrationCycleTest" --tests "*TranslationParityTest" --tests "*ArchitectureConformanceContractTest" --tests "*DetailedDesignParityContractTest" --tests "*TryWithResourcesCursorAuditTest"` + `python3 tools/verify_requirement_governance.py`.
