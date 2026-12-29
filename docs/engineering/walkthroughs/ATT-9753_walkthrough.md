# Stage 5 Walkthrough & Verification: ATT-9753 - Proximity-Gated KnownLocation Barometric Altimeter Calibration

**Ticket**: [ATT-9753](https://rainerblind.atlassian.net/browse/ATT-9753) | **Gate 3**: [ATT-9766](https://rainerblind.atlassian.net/browse/ATT-9766) (`Erledigt`) | **Parent Epic**: [ATT-166](https://rainerblind.atlassian.net/browse/ATT-166) (*Sensor Filtering & Fusion*)  
**Target Release**: `V5.0.0` | **Active Sprint**: `2026-11-26_02_Spät` | **Branch**: `feature/ATT-9753` | **Date**: 2026-11-26  
**Requirements & Tests**: `REQ-FIL-051` (`req_tracking_cockpit_part3.md` `v1.0.73`) $\leftrightarrow$ `TST-FIL-051` (`tst_tracking_cockpit_part2.md` `v1.0.80`) -> **`[Verified]`**  
**Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-9753/`](../test_evidence/tickets/ATT-9753/)

---

## 1. Implementation Summary
1. **`KnownLocationCalibrationPolicy.kt` *(new, `222 / 1,500` LoC, pure JVM)***:
   - Encapsulated shared automatic KnownLocation barometric calibration eligibility (`@JvmStatic @JvmOverloads evaluate`, `isTrustedGnssAccuracy`, `haversineDistanceMeters`, `maxMidWorkoutAutoDeltaMeters`): tight proximity `<= min(geofenceRadiusMeters, 30.0 m)`, trusted GNSS horizontal accuracy `(0.0, 15.0] m`, physical altitude bounds `(-500, 9000) m`, unlocked-location DEM consistency `<= 15.0 m` (preserving locked / `MANUAL_USER` authority per `REQ-DAT-007`), and mid-workout drift-envelope guard `min(30.0, 10.0 + 15.0 * elapsedHours)` (bypassed on uncalibrated startup, `READY`, and manual user calibration).
2. **`BANALServiceRepository.kt` (`1,495 -> 1,498 / 1,500` LoC, `0` ABI drift)**:
   - Exposed `val currentLocationAccuracy: StateFlow<Double?>`, hoisting the existing 1-Hz `SensorType.ACCURACY` poll read (`:705` -> `:630`) and reusing it in the iTPMS pipeline.
3. **`TrackingTabsViewModel.kt` (`634 -> 677 / 1,500` LoC)**:
   - Subscribed `currentLocationAccuracy` in `locationCalibrationStatus` `combine(...)` (`Rule 39`), unified distance calculation on `KnownLocationCalibrationPolicy.haversineDistanceMeters(...)`, gated `calibrateAltimeter` on `KnownLocationCalibrationPolicy.evaluate(...)`, added nullable `lastAutoCalibrationTimestampMs: Long?` rising-edge seed / `!isCalibrated` clear and `if (dispatched || !isCalibrated)` latch guard (mirrored in manual `calibrateAltitude`), and scoped `LocationCalibrationStatus.isCalibrated = isCalibrated && (lastCalibratedLocationId == closestItem.id)` so rim passes truthfully show `"erkannt"` standby.
4. **`AltitudeFromPressureDevice.java` (`444 -> 543 / 1,500` LoC)**:
   - Made `initPressureSensor()` `synchronized` with RAM-first `isTrustedGnssAccuracy(accuracyMeters)` pre-gate before SQLite `getMyLocation()` and before latching `mPressureSensorInitialized = true` (`0` SQLite queries at `12.6 Hz` while untrusted; single-shot init on first `<= 15 m` outdoor fix).
   - Guarded `myLocation.latLng != null` / `source`, evaluated `KnownLocationCalibrationPolicy.evaluate(...)` with `SDK_INT != 0`-guarded optional cached DEM, routed rim rejections strictly to read-only `fetchDemBaselineOnlyAsync` (zero `upsertLocationByGeofence` DB overwrites), and routed both async DEM paths through `synchronized applyAsyncDemBaselineIfUncalibrated(demAlt)` (`if (mIsCalibrated) return;`).

---

## 2. Tier-1 Targeted Verification Matrix (`74/74` PASS, `0` failed, `0` skipped)
*Scope: Tier-1 incremental `--rerun` across 7 targeted & contract suites (`-Pkotlin.daemon.jvmargs=-Xmx3072m`, `0` new Kotlin/Java compiler warnings; freshly-run JUnit XMLs & SHA-256 manifest archived in `docs/engineering/test_evidence/tickets/ATT-9753/`).*

| Test Suite (`app/src/test/...`) | Count | Result | Verified `TST-FIL-051` Scope |
| :--- | :---: | :---: | :--- |
| `KnownLocationCalibrationPolicyTest` | `7/7` | **PASS** | `TST-FIL-051.1`/`.3` (proximity/accuracy/altitude/DEM/drift-envelope boundaries, Haversine math, 3-session Pixel 10 replay) |
| `TrackingTabsViewModelLocationTest` | `14/14` | **PASS** | `TST-FIL-051.2`/`.3` (rim standby `0` calibrations, stationary `25 m -> 6 m` reactive lock, failed binder retry, DEM rising-edge seed & drift envelope, manual override, 3-session Pixel 10 replay) |
| `AltitudeFromPressureDeviceTest` | `18/18` | **PASS** | `TST-FIL-051.2`/`.3` (cold/indoor untrusted deferral `0` SQLite calls, rim read-only DEM fallback `0` DB overwrites, stale async DEM race immunity, unlocked DEM mismatch vs locked `MANUAL_USER`, null field guard, 3-session Pixel 10 rim replay + `'Zu Hause'` `2.8 m` center start) |
| `TrackingTabsViewModelTest` | `13/13` | **PASS** | `TST-FIL-051.4` (`TrackingTabsViewModel` regression parity) |
| `KnownLocationsDatabaseManagerTest` | `18/18` | **PASS** | `TST-FIL-051.4` (`200–300 m` `getMyLocation` geofence naming & DB invariance) |
| `ArchitectureConformanceContractTest` *(UI DB boundary)* | `1/1` | **PASS** | `TST-FIL-051.4` (`0` unallowlisted `ui -> *DatabaseManager` refs; all 4 `ATT-9753` files `<= 1,500` LoC; note: pre-existing baseline `MorningHrvCheckScreen.kt` `1,519 > 1,500` from `ATT-9741` is untouched & outside `ATT-9753` scope) |
| `InterfaceSignatureDriftContractTest` | `3/3` | **PASS** | `TST-FIL-051.4` (`0` public signature drift on `BANALServiceRepository` & pinned interfaces) |

---

## 3. Emulator Smoke Verification (`emulator-5554`, `Pixel_8_Android_15`) & Invariants
- **Runtime Smoke**: Installed `:app:installDebug` (`BUILD SUCCESSFUL`) on `emulator-5554`, launched `com.atrainingtracker.debug/MainActivityWithNavigation` (`LaunchState: COLD`, `Status: ok`), verified `adb logcat -b crash -d` clean (`0` crashes / `0` FATAL exceptions), and visually inspected [`ATT-9753_emulator_smoke.png`](../test_evidence/tickets/ATT-9753/screenshots/ATT-9753_emulator_smoke.png) via `read_file` (cockpit Start screen & sensor status bar rendered cleanly).
- **UI Consistency**: `No UI changes.` | **Localization Parity**: `N/A - 0 string changes`.
- **Invariants**: `KnownLocationsDatabaseManager.java`, `TrackerService.java`, `BANALService.java`, `DeviceManager.java`, `WorkoutSamplesDatabaseManager.java`, and `res/values*/strings*.xml` untouched; `feature/ATT-9753` preserved intact for Stage 6 Cold Review (`Final Review (Agent)`).
