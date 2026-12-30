# System Integration Verification Specification & Developer Sensor Simulators (ASPICE SYS.4)

**Document ID**: `DOC-SYS-INT`  
**Version**: 3.0.3  
**ASPICE Process Areas**: SYS.4 (System Integration and Integration Verification, BP1–BP5) & SWE.5 Interface Baseline  
**Parent Epic**: [ATT-8138](https://rainerblind.atlassian.net/browse/ATT-8138) / [ATT-9494](https://rainerblind.atlassian.net/browse/ATT-9494) (*ASPICE 4.0 Audit Remediation*)  
**Requirement Reference**: `REQ-PRO-068` (`REQ-PRO-068.1`–`REQ-PRO-068.4`), `REQ-PRO-112`, `REQ-PRO-140` (`REQ-PRO-140.1`–`REQ-PRO-140.4`)  
**Test Reference**: `TST-PRO-068` (`TST-PRO-068.1`–`TST-PRO-068.4`), `TST-PRO-112`, `TST-PRO-140` (`TST-PRO-140.1`–`TST-PRO-140.4`)  
**Status**: Approved  
**Approver**: Rainer Blind (PO)  
**Last-Approved-Baseline**: 2026-KW52 @ 5c891d1c  
**Working-Tip-State**: Reviewed (delta since 5c891d1c)  

---

> [!IMPORTANT]
> **Unified Verification Boundaries & Honesty Policy (`REQ-PRO-112`, `REQ-PRO-140` / `ATT-8157`, `ATT-9520`)**:
> 1. **ASPICE SYS.4 Real APK Integration Verification (`SYS-INT-001`..`SYS-INT-006`)**: Executed directly against the real debug Android APK (`com.atrainingtracker.debug`) on `emulator-5554` via `SystemInterfaceIntegrationAndroidTest.kt` and `device_testing/run_sys4_apk_integration.py`, covering every system interface (`SYS-IF-01`..`SYS-IF-06`) 1:1 with objective pass/fail criteria and commit-SHA-bound JSON evidence (`docs/engineering/test_evidence/sys4_integration_results.json`, `"executes_android_app": true`).
> 2. **Developer Simulator Self-Tests Only (`SIM-HR-001`, `SIM-PWR-001`, `SIM-RDR-001`, `SIM-GPS-001`, `SIM-RPL-001`)**: `device_testing/run_simulator_self_tests.py` (`device_testing/test_simulator_self_tests.py`) tests the pure-Python simulator modules (`device_testing/ble_hr_simulator.py`, `device_testing/ble_power_simulator.py`, `device_testing/ble_radar_simulator.py`, `device_testing/fake_gps.py`, `device_testing/replay_workout.py`) ONLY (`"executes_android_app": false`). It does **NOT** execute the Android APK, ADB, or emulator and is **NOT** a blocking release gate.
> 3. **Automated Android Software Integration (`SWE.5`)**: Real app component boundaries are tested by Robolectric Level 1 suites (`INT-SWE-01..08` in `app/src/test/.../integration/`, tagged with `SYS-IF-*` and `SYSREQ-*`) and connected CI smoke tests (`AppSmokeAndroidTest.kt`).
> 4. **Physical Hardware System Verification (`SYS.5`)**: End-to-end RF/BLE/ANT+/GNSS physical sensor integration on target reference phones remains human-signed hardware-in-the-loop verification under `docs/system/sys_verification_protocol.md` (`SYS-VRF-001`..`SYS-VRF-010`).

## 1. Executive Summary & Unified ID Scheme

This specification establishes the unified ASPICE **SYS.4** integration verification baseline for **aTrainingTracker**:
1. **Canonical SYS.4 APK Integration Measures (`SYS-INT-001` through `SYS-INT-006`)**: Strictly 1:1 with the six system interfaces (`SYS-IF-01` through `SYS-IF-06`) in `docs/system/system_architecture.md`, executing inside `com.atrainingtracker.debug` on Android 15 ART (`emulator-5554`) and traced to all 21 `SYSREQ-TRK-*` / `SYSREQ-DEX-*` requirements.
2. **Non-Gating Developer Simulator Self-Tests (`SIM-HR-001`, `SIM-PWR-001`, `SIM-RDR-001`, `SIM-GPS-001`, `SIM-RPL-001`)**: Distinct `SIM-*` IDs exclusively for pure-Python host simulator modules (`device_testing/run_simulator_self_tests.py`), eliminating historical `SYS-INT-*` vs. `SIM-*` ID conflicts (`ATT-9520` / `REQ-PRO-140.4`).
3. **Interactive Hardware-in-the-Loop Device Harness (`SYS.5`)**: Manual developer/PO desk and field verification against physical Pixel hardware (`docs/system/sys_verification_protocol.md`).

---

## 2. Verification Architecture & Environments

```mermaid
graph TD
    subgraph Env0 ["Environment 0: Real APK SYS.4 Instrumented Verification (emulator-5554, executes_android_app=true)"]
        Sys4Runner["device_testing/run_sys4_apk_integration.py"]
        ApkTest["SystemInterfaceIntegrationAndroidTest.kt (com.atrainingtracker.debug)"]
        SysInt1["SYS-INT-001 -> SYS-IF-01 (BLE GATT)"]
        SysInt2["SYS-INT-002 -> SYS-IF-02 (ANT+ IPC)"]
        SysInt3["SYS-INT-003 -> SYS-IF-03 (GNSS / Location)"]
        SysInt4["SYS-INT-004 -> SYS-IF-04 (FGS / Baro / Audio)"]
        SysInt5["SYS-INT-005 -> SYS-IF-05 (Mocked Cloud REST / DEM)"]
        SysInt6["SYS-INT-006 -> SYS-IF-06 (SQLite / Export / Backup)"]

        Sys4Runner --> ApkTest
        ApkTest --> SysInt1
        ApkTest --> SysInt2
        ApkTest --> SysInt3
        ApkTest --> SysInt4
        ApkTest --> SysInt5
        ApkTest --> SysInt6
    end

    subgraph Env1 ["Environment A: Pure-Python Simulator Self-Tests (Non-Gating Developer Tools)"]
        CiRunner["device_testing/run_simulator_self_tests.py"]
        SimHr["ble_hr_simulator.py (SIM-HR-001)"]
        SimPwr["ble_power_simulator.py (SIM-PWR-001)"]
        SimRdr["ble_radar_simulator.py (SIM-RDR-001)"]
        SimGps["fake_gps.py (SIM-GPS-001)"]
        SimRpl["replay_workout.py (SIM-RPL-001)"]

        CiRunner --> SimHr
        CiRunner --> SimPwr
        CiRunner --> SimRdr
        CiRunner --> SimGps
        CiRunner --> SimRpl
    end

    subgraph Env2 ["Environment B: Hardware-in-the-Loop / Device Harness (Manual SYS.5)"]
        DevHost["Developer Host Workstation (Linux / macOS)"]
        BluezDbus["BlueZ D-Bus GATT Daemon (hci0)"]
        AdbBridge["ADB Bridge (adb -s emulator-5554 / Pixel)"]
        AndroidTarget["Android Device (com.atrainingtracker.debug)"]

        DevHost -->|"GATT Advertising"| BluezDbus
        DevHost -->|"cmd location inject"| AdbBridge
        BluezDbus -->|"BLE RF / HCI"| AndroidTarget
        AdbBridge -->|"Mock Location Provider"| AndroidTarget
    end
```

### 2.1 Test Environments Specification
1. **Real APK SYS.4 Instrumented Environment (`Environment 0`, `emulator-5554`)**:
   - Executes `SystemInterfaceIntegrationAndroidTest.kt` (`SYS-INT-001`..`SYS-INT-006`) inside the real debug Android APK (`com.atrainingtracker.debug`) via `python3 device_testing/agent_emulator.py exec --ensure -- python3 device_testing/run_sys4_apk_integration.py`.
   - Verifies clean emulator `logcat` (zero crashes/ANRs/`ForegroundServiceDidNotStartInTimeException`) and archives structured commit-SHA & UTC-timestamp-bound evidence JSON (`docs/engineering/test_evidence/sys4_integration_results.json`, `"executes_android_app": true`).
2. **Pure-Python Simulator Self-Tests (`Environment A`, Non-Gating)**:
   - Runs headless via `python3 device_testing/run_simulator_self_tests.py` and `python3 -m unittest device_testing/test_simulator_self_tests.py`.
   - Validates payload builders, kinematics engines, and route geometry inside the Python developer tools ONLY (no Android code under test; `"executes_android_app": false`).
3. **Hardware-in-the-Loop Device Harness (`Environment B`, Manual SYS.5)**:
   - Used interactively by developers/PO against connected physical devices (`Pixel 10`) with physical sensors or desktop simulators (`device_testing/replay_workout.py`, `device_testing/ble_radar_simulator.py`, `device_testing/fake_gps.py`).

---

## 3. ASPICE SYS.4 Real APK Integration Verification Measures (`SYS-INT-001`..`SYS-INT-006`)

### `SYS-INT-001`: BLE GATT Telemetry, Radar Threat Stream & Watchdog Integration (`SYS-IF-01`)
* **Target Interface**: `SYS-IF-01` (BLE GATT Interface: HR `0x180D`/`0x2A37`, Power `0x1818`/`0x2A63`, Varia Radar `6a4e3200`/`6a4e3204`, Light Control `6a4e3202`, Polar PFTP/PMD)
* **Interfacing Elements**: `SYS-EL-01` (App Core) $\longleftrightarrow$ `SYS-EL-02` (BLE Peripherals)
* **Traced System Requirements**: `SYSREQ-TRK-001`, `SYSREQ-TRK-002`, `SYSREQ-TRK-007`, `SYSREQ-TRK-011`, `SYSREQ-TRK-012`, `SYSREQ-DEX-007`
* **APK Instrumented Test**: `SystemInterfaceIntegrationAndroidTest#sysInt001_bleGattTelemetryAndRadarWatchdog` (complemented by `INT-SWE-04` `HardwareHalIngestionIntegrationTest.kt` & simulator wire-parity `SIM-HR-001`/`SIM-PWR-001`/`SIM-RDR-001`)
* **Pass/Fail Criteria**: Simulator-aligned HR (`0x2A37`, 140 BPM + RR), Cycling Power (`0x2A63`, 200 W $\rightarrow$ 275 W, 50% balance, 90 RPM), and Varia Radar V2 (`6a4e3204`, 11-byte threat + `[0x02, 0x00]` all-clear) payloads decode on Android ART into `MySensorManager` and `RadarStateRepository`; `3,500 ms` watchdog transitions radar state to `DISCONNECTED_ERROR`.

### `SYS-INT-002`: ANT+ Wireless IPC Radar Decoding & Bike Light Control Integration (`SYS-IF-02`)
* **Target Interface**: `SYS-IF-02` (ANT+ IPC via `com.dsi.ant.plugins.antplus`, Radar `0x28`, Bike Lights `0x23`)
* **Interfacing Elements**: `SYS-EL-01` (App Core) $\longleftrightarrow$ `SYS-EL-03` (ANT+ Radio IPC Subsystem)
* **Traced System Requirements**: `SYSREQ-TRK-001`, `SYSREQ-TRK-007`
* **APK Instrumented Test**: `SystemInterfaceIntegrationAndroidTest#sysInt002_antPlusRadarIpcAndLightControl` (complemented by `INT-SWE-03..04` & manual RF HIL `SYS.5`)
* **Pass/Fail Criteria**: Real `ANTBikeRadarDevice` (`BIKE_RADAR_DEVICE_TYPE == 0x28`) decodes 8-byte Page `0x30` target frames into `RadarStateRepository` (`RadarSource.ANT_PLUS`) and enters `DISCONNECTED_ERROR` on watchdog timeout; real `ANTBikeLightDevice` (`BIKE_LIGHT_DEVICE_TYPE == 0x23`) parses Page `0x01` Main Light State (`DAY_FLASH`), registers light control support, and honors device filtering.

### `SYS-INT-003`: GNSS Location Provider Acquisition & Null-Island Rejection Integration (`SYS-IF-03`)
* **Target Interface**: `SYS-IF-03` (Android `LocationManager.GPS_PROVIDER` / Fused Location Interface)
* **Interfacing Elements**: `SYS-EL-01` (App Core) $\longleftrightarrow$ `SYS-EL-04` (Android OS Platform Services)
* **Traced System Requirements**: `SYSREQ-TRK-003`, `SYSREQ-TRK-004`, `SYSREQ-TRK-008`, `SYSREQ-TRK-009`
* **APK Instrumented Test**: `SystemInterfaceIntegrationAndroidTest#sysInt003_gnssLocationProviderAndNullIslandRejection` (complemented by `INT-SWE-04` & `SIM-GPS-001`)
* **Pass/Fail Criteria**: `GeoUtils.isValidGpsCoordinate(0.0, 0.0)` rejects null-island coordinates while accepting Munich fixes; real `SpeedAndLocationDevice_GPS` binds `LocationManager.GPS_PROVIDER` on `emulator-5554` (`isLocationUpdatesRegistered() == true`) and propagates consecutive Munich route fixes into `MySensorManager` (`LATITUDE`, `LONGITUDE`, `SPEED_mps > 0`, `DISTANCE_m > 50.0`).

### `SYS-INT-004`: Platform Lifecycle, Foreground Service, Barometer & Safety Audio Integration (`SYS-IF-04`)
* **Target Interface**: `SYS-IF-04` (Android Foreground Service, PowerManager, Barometer `Sensor.TYPE_PRESSURE`, IMU, Audio `USAGE_MEDIA`/`USAGE_ALARM`)
* **Interfacing Elements**: `SYS-EL-01` (App Core) $\longleftrightarrow$ `SYS-EL-04` (Android OS Platform Services)
* **Traced System Requirements**: `SYSREQ-TRK-005`, `SYSREQ-TRK-006`, `SYSREQ-TRK-007`, `SYSREQ-TRK-008`, `SYSREQ-TRK-009`, `SYSREQ-TRK-010`, `SYSREQ-TRK-012`, `SYSREQ-TRK-013`
* **APK Instrumented Test**: `SystemInterfaceIntegrationAndroidTest#sysInt004_platformFgsBarometerAndAudioLifecycle` & `AppSmokeAndroidTest.kt` (complemented by `INT-SWE-01..03`, `INT-SWE-05`)
* **Pass/Fail Criteria**: Real `MainActivityWithNavigation` launches cleanly, `REQUEST_START_TRACKING` starts `TrackerService` Foreground Service with an active OS notification (`NotificationManager.activeNotifications`), `AttFusedDevice` registers `SensorType.ALTITUDE` cleanly, `RadarAudioSynthesizer` enforces `AudioAttributes.USAGE_MEDIA` and synthesizes valid PCM, and `REQUEST_STOP_TRACKING` cleanly stops tracking and removes the synthetic session.

### `SYS-INT-005`: Cloud REST (Strava Upload/Rate-Limit & Open-Meteo DEM) Mocked Endpoint Integration (`SYS-IF-05`)
* **Target Interface**: `SYS-IF-05` (Cloud REST APIs: Strava `/api/v3/uploads`, Dropbox, Google Drive, Open-Meteo `/v1/elevation`, Health Connect)
* **Interfacing Elements**: `SYS-EL-01` (App Core) $\longleftrightarrow$ `SYS-EL-05` (External Cloud Platforms)
* **Traced System Requirements**: `SYSREQ-DEX-003`, `SYSREQ-DEX-004`, `SYSREQ-DEX-006`, `SYSREQ-DEX-008`
* **APK Instrumented Test**: `SystemInterfaceIntegrationAndroidTest#sysInt005_cloudRestStravaAndDemMockEndpoint` (complemented by `INT-SWE-08` `CloudHealthConnectIntegrationTest.kt`)
* **Pass/Fail Criteria**: Real `StravaUploader` executes multipart `.fit` upload (`POST /api/v3/uploads` $\rightarrow$ HTTP 201), polls status (`GET /api/v3/uploads/{id}` $\rightarrow$ ready), persists `strava_activity_id` in real APK SQLite (`ExportStatusRepository`), and classifies HTTP `429/503` rate-limit/service-unavailable responses as retryable (`shallRetry == true`); real `ElevationService` parses mocked Open-Meteo DEM JSON and caches elevation in `ElevationCacheDatabaseManager`.

### `SYS-INT-006`: Persistent Storage, SQLite VFS, Multi-Format Export & Backup Security Integration (`SYS-IF-06`)
* **Target Interface**: `SYS-IF-06` (Android SQLite VFS, Scoped Storage File I/O, FIT/TCX/GPX/CSV Writers, `.attbackup`, `SecureZipExtractor`)
* **Interfacing Elements**: `SYS-EL-01` (App Core) $\longleftrightarrow$ `SYS-EL-04` (Android OS Linux VFS & SQLite)
* **Traced System Requirements**: `SYSREQ-TRK-003`, `SYSREQ-TRK-008`, `SYSREQ-TRK-010`, `SYSREQ-TRK-011`, `SYSREQ-TRK-012`, `SYSREQ-TRK-013`, `SYSREQ-DEX-001`, `SYSREQ-DEX-002`, `SYSREQ-DEX-005`, `SYSREQ-DEX-006`, `SYSREQ-DEX-007`, `SYSREQ-DEX-008`
* **APK Instrumented Test**: `SystemInterfaceIntegrationAndroidTest#sysInt006_sqlitePersistenceExportAndBackupSecurity` (complemented by `INT-SWE-06` `PersistenceSqliteIntegrationTest.kt` & `INT-SWE-07` `FileExportersIntegrationTest.kt`)
* **Pass/Fail Criteria**: Seeded workout in real Android SQLite exports Garmin-SDK-decodable `.fit` (`5` `RecordMesg`, valid CRC), well-formed `.gpx` (`5` `<trkpt>`), well-formed `.tcx` (`5` `<Trackpoint>`), and non-empty `.csv`; `BackupManager.createBackup()` produces `.attbackup` containing `databases/WorkoutSummaries.db` while strictly excluding `auth_credentials_prefs.xml`; `SecureZipExtractor.extractBackupArchive()` rejects `../` Zip Slip traversal with `SecurityException`.

---

## 4. Developer Simulator Self-Tests (`SIM-*`, Pure Python, Non-Gating)

The pure-Python host simulators verify wire-format generation and kinematic math independently of Android execution (`"executes_android_app": false`, `"release_gate": false`):
* **`SIM-HR-001`** (`device_testing/ble_hr_simulator.py`, `SYS-IF-01`): `build_hr_payload()` (`0x00`/`0x10`, uint16 LE RR in `1/1024s`) and `RrSynthesizer.tick_1hz(1000.0)` phase drift $\le 5.0\text{ ms}$.
* **`SIM-PWR-001`** (`device_testing/ble_power_simulator.py`, `SYS-IF-01`): Feature bitmask `0x09`, 9-byte measurement frames (`50%`/`54%`/`40%` pedal balance, cumulative crank revs), and `handle_cli_command("w275", ...)`.
* **`SIM-RDR-001`** (`device_testing/ble_radar_simulator.py`, `SYS-IF-01`): All-clear `[0x02, 0x00]`, 11-byte V2 threat packing/unpacking, `compute_advertising_pdu_size()`, `RadarKinematicsEngine`, `RadarLightMode` opcodes, and `trigger_watchdog_starvation(4.5)`.
* **`SIM-GPS-001`** (`device_testing/fake_gps.py`, `SYS-IF-03`): `get_sample_route("munich")`, `haversine_distance()`, `calculate_bearing()`, `heading_to_cardinal()`, and `compute_off_route_point(..., offset_meters=75.0)`.
* **`SIM-RPL-001`** (`device_testing/replay_workout.py`, `SYS-IF-01` & `SYS-IF-03`): `build_power_payload()`, `build_hr_payload()`, `build_battery_payload()`, `compute_auto_hrv_params()`, and `haversine_distance()`.

---

## 5. Execution Procedures

### 5.1 ASPICE SYS.4 Real APK Integration Verification (`emulator-5554`)
```bash
python3 device_testing/agent_emulator.py exec --ensure -- \
  python3 device_testing/run_sys4_apk_integration.py \
  --output docs/engineering/test_evidence/sys4_integration_results.json
```

### 5.2 Developer Simulator Self-Tests (Pure Python, Non-Gating)
```bash
python3 device_testing/run_simulator_self_tests.py --headless --output build/reports/simulator_self_tests.json
python3 -m unittest device_testing/test_simulator_self_tests.py device_testing/test_sys4_apk_integration.py
```

### 5.3 Interactive Simulator Execution (Manual Desk Testing)
```bash
python3 device_testing/ble_hr_simulator.py --bpm 140 --rmssd 35.0
python3 device_testing/ble_power_simulator.py
python3 device_testing/ble_radar_simulator.py --preset car_passing
python3 device_testing/fake_gps.py --sample munich --speed 25
```

---

## 6. Complete External System Interface Traceability Matrix (`SYS-IF-01`..`SYS-IF-06`)

| Interface | SYS.4 Measure (Real APK) | Interfacing Elements | Traced System Requirements | SWE.5 App Integration | Simulator Self-Test (Non-Gating) |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `SYS-IF-01` (BLE GATT) | `SYS-INT-001` | `SYS-EL-01` $\longleftrightarrow$ `SYS-EL-02` | `SYSREQ-TRK-001`, `SYSREQ-TRK-002`, `SYSREQ-TRK-007`, `SYSREQ-TRK-011`, `SYSREQ-TRK-012`, `SYSREQ-DEX-007` | `INT-SWE-03..04` | `SIM-HR-001`, `SIM-PWR-001`, `SIM-RDR-001`, `SIM-RPL-001` |
| `SYS-IF-02` (ANT+ IPC) | `SYS-INT-002` | `SYS-EL-01` $\longleftrightarrow$ `SYS-EL-03` | `SYSREQ-TRK-001`, `SYSREQ-TRK-007` | `INT-SWE-03..04` | Manual RF HIL (`SYS.5`) |
| `SYS-IF-03` (GNSS / Loc) | `SYS-INT-003` | `SYS-EL-01` $\longleftrightarrow$ `SYS-EL-04` | `SYSREQ-TRK-003`, `SYSREQ-TRK-004`, `SYSREQ-TRK-008`, `SYSREQ-TRK-009` | `INT-SWE-04..05`, `TrackerServiceIntegrationTest` | `SIM-GPS-001`, `SIM-RPL-001` |
| `SYS-IF-04` (Platform / FGS / Baro / Audio) | `SYS-INT-004` | `SYS-EL-01` $\longleftrightarrow$ `SYS-EL-04` | `SYSREQ-TRK-005`, `SYSREQ-TRK-006`, `SYSREQ-TRK-007`, `SYSREQ-TRK-008`, `SYSREQ-TRK-009`, `SYSREQ-TRK-010`, `SYSREQ-TRK-012`, `SYSREQ-TRK-013` | `INT-SWE-01..03`, `INT-SWE-05`, `AppSmokeAndroidTest.kt` | N/A (Live Emulator OS HAL) |
| `SYS-IF-05` (Cloud REST / DEM) | `SYS-INT-005` | `SYS-EL-01` $\longleftrightarrow$ `SYS-EL-05` | `SYSREQ-DEX-003`, `SYSREQ-DEX-004`, `SYSREQ-DEX-006`, `SYSREQ-DEX-008` | `INT-SWE-08` | N/A (Mocked OkHttp Endpoint in APK) |
| `SYS-IF-06` (SQLite / Export / Backup VFS) | `SYS-INT-006` | `SYS-EL-01` $\longleftrightarrow$ `SYS-EL-04` | `SYSREQ-TRK-003`, `SYSREQ-TRK-008`, `SYSREQ-TRK-010`, `SYSREQ-TRK-011`, `SYSREQ-TRK-012`, `SYSREQ-TRK-013`, `SYSREQ-DEX-001`, `SYSREQ-DEX-002`, `SYSREQ-DEX-005`, `SYSREQ-DEX-006`, `SYSREQ-DEX-007`, `SYSREQ-DEX-008` | `INT-SWE-02`, `INT-SWE-06..07` | N/A (Real Emulator VFS & SQLite) |

---

## 7. Release Gate Policy (`REQ-PRO-072`, `REQ-PRO-112`, `REQ-PRO-140`)
* **Real APK SYS.4 Evidence (`SYS-INT-001`..`SYS-INT-006`)**: Executed on `emulator-5554` via `device_testing/run_sys4_apk_integration.py` and archived with commit SHA and UTC timestamp in `docs/engineering/test_evidence/sys4_integration_results.json` (`"executes_android_app": true`).
* **Pure-Python Developer Simulator Self-Tests (`SIM-*`)**: `device_testing/run_simulator_self_tests.py` exits `0` when all 5 Python simulator self-tests pass, and is **never** a blocking release gate or substitute for Android execution.
* **Beta & Production Release Gating**: `docs/releases/<tag>/verification_summary.md` + `docs/releases/<tag>/sys_verification_record.md` require Gradle unit/integration suites (`INT-SWE-01..08`), real APK instrumented tests (`SystemInterfaceIntegrationAndroidTest.kt`, `AppSmokeAndroidTest.kt`), and human-signed physical hardware-in-the-loop `SYS.5` verification.

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `2.0.0` | 2026-11-16 | AI Agent | `ATT-6142` | Prior system specification baseline. |
| `2.1.0` | 2026-11-17 | AI Agent (`ATT-8164`) | `ATT-8164` | Standardized `DOC-SYS-INT` header, bumped version, reset status to `Reviewed` (`Pending PO Sign-Off`). |
| `3.0.0` | 2026-11-27 | Lane 2 Author (`ATT-9520`, `--as agent1`) | `ATT-9520` | Specified unified real-APK ASPICE SYS.4 integration measures (`SYS-INT-001`..`SYS-INT-006` mapped 1:1 to `SYS-IF-01`..`SYS-IF-06`, closing `SYS-IF-04` and `SYS-IF-06` gaps) executed via `SystemInterfaceIntegrationAndroidTest.kt` and `device_testing/run_sys4_apk_integration.py` (`executes_android_app: true`), cleanly separated from non-gating `SIM-*` pure-Python simulator self-tests (`REQ-PRO-140`). |
| `3.0.2` | 2026-12-11 | Sprint Coordinator (`ATT-10452`) | `ATT-10116` | Updated `SYS-INT-004` pass/fail criteria from deleted legacy `AltitudeFromPressureDevice` to `AttFusedDevice` matching `SystemInterfaceIntegrationAndroidTest.kt`, and reset status to `Reviewed` per `REQ-PRO-120.2`. |
| `3.0.3` | 2026-12-30 | Lane 3 Author (`ATT-10407`, `--as agent1`) | `ATT-10407` | Updated all simulator, `agent_emulator.py`, and SYS.4/simulator runner paths from `tools/` to `device_testing/` (`REQ-PRO-192`). |
