# Stage 2: Requirement & Test Specification — ATT-8191: Running Dynamics Domain, SQLite Persistence & FIT Round-Trip (Rev 2)

**Ticket**: [ATT-8191](https://rainerblind.atlassian.net/browse/ATT-8191) (`3 SP`, `tier-a`) | **Epic**: `ATT-8190` | **Target Release**: `V5.0.0` | **Sprint**: `2026-12-01_01_Früh`  
**Requirement ID**: `REQ-EXP-054` *(reserved atomically)* | **Test Spec ID**: `TST-EXP-054` | **Author**: `agent1` (`Lane 1 Author`, Gate 3 `ATT-9985` Rev 2)

---

## 1. Requirement Specification (`REQ-EXP-054`)
- **Attributes**: Priority `High` | Type `Functional` | Verification Method `Unit, Integration` | Status `Planned` | System Requirement(s): `SYSREQ-DEX-001`, `SYSREQ-DEX-002`, `SYSREQ-DEX-005`, `SYSREQ-TRK-004`
- **REQ-EXP-054.1 (Unified 5-Metric Running Dynamics Taxonomy, Unit Formatters & 9-Locale Parity)**:
  - `SensorSubCategory` SHALL add `RUNNING_DYNAMICS` (`R.string.sensor_sub_category_running_dynamics`) under `SensorCategory.SPEED_PACE_AND_DISTANCE` grouping all 5 metrics (`VERTICAL_OSCILLATION`, `GROUND_CONTACT_TIME`, `GROUND_CONTACT_BALANCE`, `STEP_LENGTH`, `VERTICAL_RATIO`).
  - `SensorType.java` SHALL preserve existing ordinals `0..67`, append `GROUND_CONTACT_BALANCE` (`DOUBLE`, internal `%` left-foot share, `unitId = units_none`), `STEP_LENGTH` (`DOUBLE`, internal `m`, `unitId = units_distance_basic`), and `VERTICAL_RATIO` (`DOUBLE`, internal `%`, `unitId = units_percent`) with `Internal unit:` Javadocs (`REQ-TRK-083.2`) synced to `docs/architecture/sensor_units.md` (`71` constants), and map all 5 RD metrics in `getIconResId()` to `R.drawable.ic_cadence`.
  - Formatters SHALL render: `VerticalOscillationFormatter` (`cm` 1dp / `in` via `/ 2.54` 1dp), `IntegerFormatter` (`ms`), `GroundContactBalanceFormatter` (`49.8% L / 50.2% R` with 9-locale L/R strictly accepting `0.0..100.0` — rejecting `< 0.0` or `> 100.0` as `"--"` — plus `formatDominant(leftPct)` returning `leftPct% L` when `>= 50.0` and `(100.0 - leftPct)% R` when `< 50.0`), `StepLengthFormatter` (`m` 2dp / `ft` via `/ 0.3048` 2dp), and `VerticalRatioFormatter` (`%` 1dp); invalid/`null`/`NaN`/negative inputs MUST yield `"--"`. `MyHelper.getUnitsId()`/`getShortUnitsId()` SHALL resolve `VO` (`cm`/`in`) and `STEP_LENGTH` (`m`/`ft`).
  - `ActivityType.getSensorTypeArray()` SHALL expose all 5 metrics strictly in `RUN_SPEED_AND_CADENCE` (`BSportType.RUN` only, `Rule 81`); `DeviceType.getDeviceTypeList()` SHALL map `STEP_LENGTH` -> `DeviceType.RUN_SPEED` without altering `DeviceType.HRM` H10 gating; all new keys SHALL achieve `9/9` locale parity (`EN, DE, ES, FR, IT, JA, NL, PL, PT`).
- **REQ-EXP-054.2 (Automatic `VERTICAL_RATIO` Derivation)**:
  - `RunningDynamicsMath.deriveVerticalRatioPct(voCm, stepLengthM)` SHALL compute `voCm / stepLengthM` (`%`, valid when `voCm in 1.0..25.0`, `stepLengthM in 0.2..3.0`, result `in 0.5..30.0`, else `null`), wired automatically whenever VO and Step Length are present without explicit VR across `FitWorkoutParser`, `FitFileWriter`, `TrackerService` (1-Hz capture & `LiveWorkoutSession`), and `LegacyImportEngine`.
- **REQ-EXP-054.3 (SQLite Persistence, `Laps.db` v3->v4 Migration & `.attbackup` Symmetry)**:
  - `WorkoutSamples.db` SHALL dynamically persist 1-Hz nullable `REAL` columns for all 5 RD `SensorType`s (legacy tables returning `null` safely). Workout `MIN`/`MAX`/`AVG` extrema for all 5 RD sensors SHALL persist in `WorkoutSummaries.db` `TABLE_EXTREMA_VALUES` via `TrackerService.IMPORTANT_SENSOR_TYPES`, `WorkoutRepository.streamSamples()`/`calculateAndSaveExtrema()`, `WorkoutSampleRecord`, `WorkoutDataMapper` (`iconResId`, `boldAvg`, `isMinRelevant` guarding `"--"` and `"~~"`), `WorkoutCropExtremaRecomputer`, and `WorkoutSensorMergeEngine`/`Repository` (`+0` LoC on `WorkoutSummariesDatabaseManager` & `WorkoutSamplesDatabaseManager`).
  - `LapsDbHelper` SHALL bump `DB_VERSION` `3 -> 4`, adding 5 nullable `REAL` columns (`avgVerticalOscillation_cm`, `avgGroundContactTime_ms`, `avgGroundContactBalance_pct`, `avgStepLength_m`, `avgVerticalRatio_pct`) symmetrically in `onCreate` and `onUpgrade(oldVersion < 4)` (`Rule 64`, `DatabaseSchemaRegistry == 4` `Rule 62`), encapsulated via `database.LapRunningDynamics` (zero upward `.ui.*` imports in `LapsDatabaseManager.java`), mapped symmetrically across `LapData` (`@JvmOverloads`), `LapsDatabaseManager.getLaps()`/`getLapsForWorkouts()`/`saveLap()`/`replaceCroppedLaps()` (`Rule 20`), a thin `WorkoutRepository.saveLap(..., runningDynamics: LapRunningDynamics?)` overload keeping the 8-arg `saveLap` untouched (`Rule 75`), and `ImportEngine.kt` `.attbackup` allowlist.
- **REQ-EXP-054.4 (Lossless Garmin FIT SDK Export & Import Round-Trip + Multi-Lap Index Integrity)**:
  - Shared `FitRunningDynamicsCodec.kt` SHALL encode/decode all 5 metrics across `RecordMesg`, `LapMesg`, and `SessionMesg` using FIT SDK `21.141.0` units (`VO` `cm <-> mm`, `GCT` `ms`, `GCTB` `%`, `SL` `m <-> mm`, `VR` `%` + VR derivation).
  - `WorkoutRepository.streamSamples()` SHALL preserve non-negative `rawLap >= 0` (defaulting to `1` only when missing/`null`/`< 0`) and `FitFileWriter.kt` SHALL match both `0`-based imported laps (`0, 1, ...`) and `1`-based recorded laps (`1, 2, ...`) without colliding Lap 0 into Lap 1, resolving per-lap RD via `lapRdAcc -> persisted LapData RD -> sessionRdAcc` and session RD via `sessionRdAcc -> TABLE_EXTREMA_VALUES AVG`.
  - `FitWorkoutParser.kt` & `LegacyImportEngine.kt` SHALL parse and persist all 5 metrics across 1-Hz samples, `Laps.db` v4 lap averages, and `TABLE_EXTREMA_VALUES` session fallback within FIT quantization tolerances (`<= 0.02 cm`, `<= 0.2 ms`, `<= 0.02 %`, `<= 0.002 m`).
- **REQ-EXP-054.5 (LoC Ceilings & SWE.2/SWE.3 Governance Sync)**:
  - Preserve monolith/standard ceilings (`WorkoutSummariesDatabaseManager <= 3,148`, `WorkoutSamplesDatabaseManager <= 1,500`, `WorkoutRepository <= 5,110` [< `5,117`], `TrackerService <= 3,220`, `FitFileWriter <= 1,500`) and sync `docs/architecture.md`, `sensor_units.md`, `persistence_managers.md`, `workout_repository.md`, and `tracker_service.md`.

### Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: `REQ-TRK-070` (`SensorSubCategory`), `REQ-SET-116.3`/`.4` (`SensorType.VERTICAL_OSCILLATION`, `GROUND_CONTACT_TIME`, `FitFileWriter.kt`).
2. **Historical Origin & Commit Trace**: `ATT-6726` (`SensorSubCategory`); `6be4eb31` (`ATT-8018` Polar H10 VO/GCT).
3. **Root Reason for Existing Formulation**: `ATT-8018` shipped only 2 RD metrics before `ATT-8190` introduced the full 5-metric taxonomy and imperial formatting.
4. **Preservation of Core Invariants**: Ordinals `0..67`, internal units (`cm`, `ms`), metric 1dp VO output, `HrmSensorCapabilityHelper` H10 gating, and FIT `cm * 10 -> mm` scaling remain strictly preserved.

### 9-Locale String Matrix (`values`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`)
| Key | File | `en` Value | Notes |
| :--- | :--- | :--- | :--- |
| `sensor_sub_category_running_dynamics` | `strings_cockpit.xml` | `Running Dynamics` | 9 locales |
| `units_inch` | `strings_devices.xml` | `in` | `translatable="false"` |
| `ground_contact_balance` / `_short` | `strings_devices.xml` | `Ground Contact Balance` / `GCT Bal.` | 9 locales |
| `step_length` / `_short` | `strings_devices.xml` | `Step Length` / `Step Len.` | 9 locales |
| `vertical_ratio` / `_short` | `strings_devices.xml` | `Vertical Ratio` / `Vert. Ratio` | 9 locales |
| `gct_balance_left_short` / `_right_short` | `strings_devices.xml` | `L` / `R` | Localized (`L`/`R`, `G`/`D`, `I`/`D`, `S`/`D`, `左`/`右`, `L`/`P`, `E`/`D`) |

---

## 2. Test Specification (`TST-EXP-054`) & Traceability Matrix
| Req ID | Test ID | Planned Verification Suites & Assertions | Method |
| :--- | :--- | :--- | :--- |
| `REQ-EXP-054.1` | `TST-EXP-054.1` | `RunningDynamicsFormattersTest` (new: metric/imperial `VO`, `GCT`, `GCTB` `0.0..100.0` bounds rejecting `> 100.0` & `< 0.0` + `formatDominant` `>=50% L` / `<50% R`, `SL`, `VR`, `MyHelper`), `SensorCategoryAndSelectorContractTest` (`10` subcats, `71` sensors, `getIconResId() == ic_cadence`), `SensorTypeUnitsContractTest`, `ActivityTypeTest` (`RUN`-only), `TranslationParityTest` (`9/9`). | Unit / Contract |
| `REQ-EXP-054.2` | `TST-EXP-054.2` | `RunningDynamicsMathTest` (new: exact `VO/SL` derivation `8.5 cm / 1.00 m = 8.5%`, bounds/zero/NaN guards, explicit-VR precedence in parser, writer, & live capture). | Unit |
| `REQ-EXP-054.3` | `TST-EXP-054.3` | `LapsDatabaseMigrationV4Test` (new Robolectric v3->v4 `ALTER TABLE`, `onCreate == onUpgrade`, `getLaps == getLapsForWorkouts`, `replaceCroppedLaps`), `DatabaseMigrationIndexTest` (v4), `LapsDatabaseManagerTest` (v4 + stubbed `AVG_*` cols), `SqliteSchemaParityContractTest`, `DatabaseSchemaRegistryParityContractTest`, `BackupMigrationCycleTest`, `WorkoutRepositoryProjectionTest`, `TrackerServiceLapTest`, `TrackerServiceMainThreadSqlOffloadTest`. | Integration / Contract |
| `REQ-EXP-054.4` | `TST-EXP-054.4` | `FitRunningDynamicsRoundTripTest` (new) + `FitFileWriterTest` + `FitWorkoutParserTest` + `FitLosslessRoundTripTest`: 1-Hz + **distinct multi-lap 0-based (`lap 0` vs `lap 1`) & 1-based** + session 5-metric RD -> FIT binary decode (`mm`/`ms`/`%`) -> re-import -> assert zero Lap 0/1 collision, `Laps.db` v4 averages, `TABLE_EXTREMA_VALUES` session fallback, derived VR, and summary-only lap fallback within FIT tolerances. | Unit / Integration |
| `REQ-EXP-054.5` | `TST-EXP-054.5` | `ArchitectureConformanceContractTest` (incl. `LapsDatabaseManager` zero `.ui.*` import & `WorkoutRepository <= 5,117`), `DetailedDesignParityContractTest`, `TryWithResourcesCursorAuditTest`, `verify_requirement_governance.py`. | Contract |
