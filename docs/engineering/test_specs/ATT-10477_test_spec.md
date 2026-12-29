# Stage 2 Requirement & Test Specification: ATT-10477 — Foot Pod Auto-Calibration, Per-Shoe Factor & History Chart

**Ticket**: [ATT-10477](https://atrainingtracker.atlassian.net/browse/ATT-10477) | **Parent Epic**: [ATT-5910](https://atrainingtracker.atlassian.net/browse/ATT-5910) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Reserved IDs**: `REQ-SEN-044` (`.1`–`.5`), `TST-SEN-044` (`.1`–`.5`) | **Localization Parity**: `14` new strings across `9` locales (`values*/strings_footpod.xml`)  
**Author**: AI Agent 1 (Lane 1 Author) | **Date**: 2026-12-13

---

## 1. Formal Requirement Specification (`REQ-SEN-044`)
- **Title**: Foot Pod Auto-Calibration (Online & Post-Workout ERTS), Per-Shoe Factor with Sensor Fallback & History Chart (`ATT-10477`) `[Planned]`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-004`, `SYSREQ-TRK-010`
- **Priority**: High | **Type**: Functional | **Verification Method**: Unit, Integration
- **Implementation**: `FootPodCalibrator.kt`, `RawFootPodDistanceProvider.kt`, `ANTRunSpeedDevice.java`, `BTLERunSpeedDevice.java`, `FootPodCalibrationSessionCoordinator.kt`, `FootPodPostWorkoutCalibrator.kt`, `FootPodCalibrationRecord.kt`, `FootPodCalibrationStore.kt`, `ItpmsLocationBridge.kt`, `PostWorkoutFinalizer.kt`, `ErtsPostWorkoutRecomputer.kt`, `DevicesDatabaseManager.java`, `EquipmentDbHelper.java`, `EquipmentRepository.kt`, `EquipmentReconciliationHelper.kt`, `DeviceData.kt`, `RawDeviceDataProvider.kt`, `DeviceDataRepository.kt`, `EditDeviceViewModel.kt`, `EditDeviceDialog.kt`, `FootPodCalibrationSection.kt`, `FootPodCalibrationHistoryChart.kt`, `EquipmentViewModel.kt`, `EquipmentTabsScreen.kt`, `EditEquipmentDialog.kt`, `Color.kt`, `values*/strings_footpod.xml`

### Normative Clauses
1. **Gated Scalar Kalman Calibrator & Glitch-Free Raw Distance (`REQ-SEN-044.1`)**: `FootPodCalibrator` SHALL estimate dimensionless scale factor `k` clamped to `[0.75, 1.30]` (`default 1.0`) from `z = Δs_3D / Δd_pod_raw`, gating out walking (`cadence < 65 spm` or `speed < 1.5 m/s`), steep slopes (`|slope| > 3.5%`), turns (`|yawRate| >= 4.0 deg/s` or bearing rate `>= 4.0 deg/s`), short intervals (`< 45.0 m`), poor GNSS (`> 15.0 m` online), and outlier ratios (`z !in [0.65, 1.45]`), scaling variance `R` by GNSS accuracy. `ANTRunSpeedDevice` and `BTLERunSpeedDevice` SHALL integrate incremental raw distance separately from `mCalibrationFactor` so calibration never chases its own updates and mid-run broadcasts never inject distance jumps/drops.
2. **Online & Post-Workout ERTS Calibration (`REQ-SEN-044.2`)**: During outdoor running tracking (`TrackingMode.TRACKING`, non-indoor) with Auto-Calibrate `ON`, `FootPodCalibrationSessionCoordinator` SHALL run `FootPodCalibrator` on pre-EKF GNSS fixes, emit `BANALService.CALIBRATION_FACTOR_CHANGED` on convergence, and persist with `ONLINE_GNSS`. After `ErtsPostWorkoutRecomputer` completes 3D smoothing, `FootPodPostWorkoutCalibrator` SHALL reconstruct raw pod intervals from the timestamped calibration timeline, evaluate identical gates against the ERTS-smoothed 3D track, and persist with `POST_WORKOUT_ERTS`.
3. **Per-Shoe Persistence, Sensor Fallback, Auto-Calibrate Guard & Reconciliation (`REQ-SEN-044.3`)**: `Devices.db` v19 SHALL add `footPodAutoCalibrate int DEFAULT 1` (`onCreate`/`onUpgrade` parity); when `OFF`, neither online nor post-workout pass SHALL modify `calibrationFactor` or append auto history. `Equipment.db` v7 SHALL symmetrically create `FootPodCalibrationFactors` & `FootPodCalibrationHistory`. Linked running shoes (`SportType = RUN`) SHALL scope load/persist to `(deviceId, equipmentId)` and sync `CALIBRATION_FACTOR_CHANGED` on shoe switch/run start; unlinked pods SHALL fall back to `Devices.db` `calibrationFactor` with `equipment_id = NULL` in history. `EquipmentReconciliationHelper` SHALL atomically migrate history and merge factors (newest `updated_at_ms`) in Phase 2 `Equipment.db` tx.
4. **Foot Pod Settings Controls (`REQ-SEN-044.4`)**: `FootPodCalibrationSection` in `EditDeviceDialog` (`DeviceType.RUN_SPEED`) SHALL expose Auto-Calibrate toggle (`default ON`), active shoe/sensor scope subtitle, locale-aware manual factor editor + calculator, and Reset (`1.000`), staged in `EditDeviceViewModel` draft and persisted strictly on Save (`MANUAL_OVERRIDE` / `MANUAL_RESET` + broadcast; zero writes on Cancel).
5. **History Chart & 9-Locale Parity (`REQ-SEN-044.5`)**: `FootPodCalibrationHistoryChart` SHALL plot chronological calibration factor with `%.3f` Y-axis ticks, dashed `1.000` baseline reference, current value + `%` delta vs `1.000`, localized non-overlapping X-axis dates, and `TTColor`-tokenized source markers/legend in Light, Dark, and AMOLED themes, mounted in BOTH `EditEquipmentDialog` (running shoes with history) and `EditDeviceDialog` (`RUN_SPEED`), with 9-locale `strings_footpod.xml` parity.

### Chesterton's Fence (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Net-new `REQ-SEN-044` extending `REQ-FIL-010`, `REQ-SEN-030`/`033`/`038`/`040`, `REQ-STB-048.3`, `REQ-UI-2799.2` to `DeviceType.RUN_SPEED`.
2. **Historical Origin & Commit Trace**: `ATT-131`, `ATT-7753`, `ATT-8422`, `ATT-9951`, `ATT-10034`, `ATT-10036`, `ATT-10135`, `ATT-8125`.
3. **Root Reason for Existing Formulation**: Service-level pre-EKF GNSS survives unbound `MainActivity`; Phase 2 single-tx `Equipment.db` reconciliation prevents cross-DB lock chains; draft-only `EditDeviceDialog` prevents partial saves.
4. **Preservation of Core Invariants**: Bike wheel calibration/iTPMS untouched; `ErtsPostWorkoutRecomputer` hardware columns immutable; `DatabaseSchemaRegistry` direct `DB_VERSION` parity; `de_DE` decimal input & Cancel zero-write preserved; all monolith LoC caps respected.

---

## 2. 9-Language Localization Parity (`values*/strings_footpod.xml` — `14` Keys)
| Key | `en` (`values`) | `de` | `es` / `fr` / `it` / `ja` / `nl` / `pl` / `pt` |
| :--- | :--- | :--- | :--- |
| `footpod_auto_calibrate_title` | Auto-Calibrate | Automatisch kalibrieren | Full 9-locale parity (Stage 4, `TranslationParityTest`) |
| `footpod_auto_calibrate_hint` | Calibrates live via GPS and refines post-workout with ERTS on flat running segments. | Kalibriert live per GPS und verfeinert nach dem Training mit ERTS auf flachen Laufabschnitten. | 9 locales |
| `footpod_scope_shoe_format` | Active shoe: %1$s | Aktiver Schuh: %1$s | 9 locales (positional `%1$s`) |
| `footpod_scope_sensor_fallback` | Sensor fallback (no shoe linked) | Sensor-Standard (kein Schuh verknüpft) | 9 locales |
| `footpod_reset_factor_button` | Reset (1.000) | Zurücksetzen (1,000) | 9 locales (compact single-line) |
| `footpod_history_title` | Foot Pod Calibration History | Laufsensor-Kalibrierungsverlauf | 9 locales |
| `footpod_history_empty` | No calibration history yet. Complete an outdoor run to calibrate automatically. | Noch kein Kalibrierungsverlauf. Absolviere einen Outdoor-Lauf zur automatischen Kalibrierung. | 9 locales |
| `footpod_current_factor_format` | Current: %1$s (%2$s) | Aktuell: %1$s (%2$s) | 9 locales (positional `%1$s`, `%2$s`) |
| `footpod_baseline_reference` | 1.000 baseline | 1,000 Referenz | 9 locales |
| `footpod_legend_online` | Live GPS | Live-GPS | 9 locales |
| `footpod_legend_erts` | Post-Workout ERTS | Nachbearbeitung ERTS | 9 locales |
| `footpod_legend_manual` | Manual | Manuell | 9 locales |
| `footpod_auto_disabled_hint` | Auto-calibration is disabled. Manual factor will not be overwritten. | Automatische Kalibrierung ist aus. Manueller Faktor wird nicht überschrieben. | 9 locales |
| `footpod_history_chart_cd` | Foot pod calibration factor history chart | Diagramm zum Laufsensor-Kalibrierungsfaktor-Verlauf | 9 locales (`0` inline emojis) |

---

## 3. Acceptance Criteria Mapping (AC 1–6) & Traceability Matrix (`TST-SEN-044`)
| Test ID | Target Suite (`app/src/test/...`) | Verification Scope (`@Tst` Methods & ACs) | Maps To |
| :--- | :--- | :--- | :--- |
| `TST-SEN-044.1` | `FootPodCalibratorTest.kt`, `BTLERunSpeedDeviceTest.kt` | Online Kalman convergence (`< 0.5%`), `[0.75, 1.30]` clamp, GNSS accuracy variance scaling, multipath outlier rejection, strict walking (`cadence < 65` / `speed < 1.5 m/s`), slope (`|slope| > 3.5%`), and turn (`|yawRate| >= 4 deg/s`) gating (**AC-1, AC-6**); glitch-free mid-run `CALIBRATION_FACTOR_CHANGED`, null-packet no-op, wrap/re-anchor & raw distance exposure on `ANTRunSpeedDevice` & `BTLERunSpeedDevice`. | `REQ-SEN-044.1` |
| `TST-SEN-044.2` | `FootPodCalibrationSessionCoordinatorTest.kt`, `FootPodPostWorkoutCalibratorTest.kt` | Online pre-EKF convergence -> `ONLINE_GNSS` persistence & broadcast (**AC-1**); post-workout ERTS refinement with mid-run factor timeline reconstruction, idempotency & staleness guards -> `POST_WORKOUT_ERTS` (**AC-2**); `Auto-Calibrate OFF` hard guard across both passes (**AC-4**); gating against hills/walking/turns (**AC-6**). | `REQ-SEN-044.2` |
| `TST-SEN-044.3` | `FootPodCalibrationDbAndMigrationTest.kt`, `SqliteSchemaParityContractTest.kt`, `EquipmentDeduplicationMigrationTest.kt`, `DevicesDatabaseManagerMigrationV14..V18Test.kt`, `ItpmsCalibrationCarryOverStoreTest.kt` | `Devices.db` v18->v19 & `Equipment.db` v6->v7 `onCreate`==`onUpgrade` schema parity (`Rule 64`) + `DatabaseSchemaRegistry`; `(deviceId, shoeId)` precedence (incl. multi-shoe fallback) vs `Devices.db` fallback & `equipment_id = NULL` history (**AC-3**); shoe-switch/pod-connect broadcast sync; PK-safe `EquipmentReconciliationHelper` duplicate-shoe merge & cascade delete. | `REQ-SEN-044.3` |
| `TST-SEN-044.4` | `FootPodCalibrationUiTest.kt` | `EditDeviceViewModel` + `FootPodCalibrationSection`: Auto-Calibrate toggle (default `ON`), `de_DE` comma/dot input, Reset `1.000`, Cancel zero-write vs Save `MANUAL_OVERRIDE`/`MANUAL_RESET` + broadcast (**AC-4, AC-5**). | `REQ-SEN-044.4` |
| `TST-SEN-044.5` | `FootPodCalibrationHistoryChartTest.kt`, `FootPodCalibrationUiTest.kt`, `TranslationParityTest.kt`, `ArchitectureConformanceContractTest.kt`, `DetailedDesignParityContractTest.kt` | Chart Y-axis `%.3f` + `1.000` baseline, X-axis localized non-overlapping ticks, dual mounting in `EditEquipmentDialog` (running shoe) AND `EditDeviceDialog` (`RUN_SPEED`) (**AC-5**); Light/Dark/AMOLED & `de` `360 dp` `1.3x` `Rule 8.5` PNGs; 9-locale parity, LoC ceilings, SWE.3 parity. | `REQ-SEN-044.5` |
