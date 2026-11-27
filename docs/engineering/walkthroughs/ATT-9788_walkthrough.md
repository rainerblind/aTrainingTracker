# Stage 5 Walkthrough: ATT-9788 - Eliminate 1-Hz ClockDevice & TrackerService Phase Beating

**Ticket**: [ATT-9788](https://rainerblind.atlassian.net/browse/ATT-9788) | **Parent Epic**: [ATT-235](https://rainerblind.atlassian.net/browse/ATT-235) (*Crash-Free Resilience*) | **Risk Tier**: `tier-a` (`2 SP`)  
**Target Release**: `V5.0.0` | **Active Sprint**: `2026-11-27_02_Spät` | **Branch**: `feature/ATT-9788` | **Gate 3**: `ATT-9803` (`PASS`)  
**Requirements & Tests**: `REQ-TRK-099` (`.1`–`.4`, `[Verified]`) $\leftrightarrow$ `TST-TRK-099` (`.1`–`.4`, `[Verified]`)  
**Machine Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-9788/`](../test_evidence/tickets/ATT-9788/) (`commit 23c11b97`)

---

## 1. Summary of Changes
1. **Single-Authority Monotonic `ClockDevice` & Deep-Sleep-Aware UTC Quantization (`REQ-TRK-099.1`)**:
   - Replaced wall-clock `java.util.Timer` in `ClockDevice.java` with a single-thread monotonic daemon `ScheduledExecutorService` (`"ClockDeviceTimer"`, `scheduleAtFixedRate(..., 0L, 1000L, MILLISECONDS)`), authentically fulfilling `REQ-TRK-039.4`.
   - Added pure leaf lock `mTickStateLock` tracking `CLOCK_BOOTTIME` (`getMonotonicTimeMs()`) vs. `CLOCK_MONOTONIC` (`getMonotonicNanoMs()`): normal jitter & awake GC catch-up bursts (`suspendGapMs < 2000 ms`) step strictly `+1 s` (zero `.000 s` boundary beating, zero overshoot, zero mid-workout NTP sensitivity), while real deep sleep (`suspendGapMs >= 2000 ms`) advances UTC by `1 + Math.round(suspendGapMs / 1000.0)`; fresh re-anchor on `onAccumulatorsReset()` and idle (`!isTracking && !isPaused`) `> 2 s` drift.
   - Evaluated `activeAtTick` once per tick and incremented `TIME_ACTIVE` & `TIME_LAP` atomically via `MyAccumulatorSensor.increment(1, false)`; reordered `ClockDevice.shutDown()` to call `stopTimer()` + clear `mClockTickListeners` before `super.shutDown()` with null-safe sensor unboxing.
2. **Non-Blocking `ClockTickSnapshot` Bridge & `SampleClockSynchronizer` (`REQ-TRK-099.2`, `.3`)**:
   - Introduced `ClockTickSnapshot.kt` (`ClockTickSnapshot`, `ClockTickListener`, thread-safe zero-allocation `SampleUtcTimestampFormatter`) and bridged `addClockTickListener` / `removeClockTickListener` through `DeviceManager.java` and `BANALService.BANALServiceComm`.
   - Removed `TrackerService`'s independent `mScheduler.scheduleAtFixedRate(tracker, 0, 1, TimeUnit.SECONDS)` loop (`:1370`) and delegated `isSamplingActive`, idempotent fault-isolated attach/detach (`isSamplingActive && !mIsStopping` guard in `onServiceConnected()`), non-blocking `mScheduler.execute` dispatch, atomic snapshot application + capture-time UTC `WorkoutSamplesDbHelper.TIME` stamping (`LAP_NR` untouched for `REQ-TRK-096`), and end-to-end `pendingInitLock`-serialized strict FIFO startup queuing (`enqueueAfterInit` / `drainPendingInitQueue` closing Window A & B races) to `SampleClockSynchronizer.kt`.
   - Updated `mTimeTotal_s` / `mTimeActive_s` from `clockSnapshot` prior to the paused branch in `TrackerService.sampleAndWriteToDb()`, routed paused startup ticks through `enqueueAfterInit(...)` with lazy inside-lambda `mWorkoutID` resolution (Bounce 1/5 heal), and wrapped `ClockDevice.java:178` to `<= 120` chars.

## 2. Files Touched & LoC Conformance (`Rule 8.7`)
| File | LoC / Ceiling | Purpose |
| :--- | :---: | :--- |
| `app/src/main/java/com/atrainingtracker/banalservice/devices/ClockTickSnapshot.kt` | `80 / 1,500` (NEW) | Immutable `ClockTickSnapshot`, `ClockTickListener`, UTC `SampleUtcTimestampFormatter` |
| `app/src/main/java/com/atrainingtracker/trainingtracker/tracker/SampleClockSynchronizer.kt` | `240 / 1,500` (NEW) | Lifecycle latch, non-blocking dispatch, end-to-end `pendingInitLock` FIFO `enqueueAfterInit`, atomic sync |
| `app/src/main/java/com/atrainingtracker/banalservice/devices/ClockDevice.java` | `378 / 1,500` | Monotonic `ScheduledExecutorService`, dual-clock suspend quantization, safe `shutDown()` |
| `app/src/main/java/com/atrainingtracker/banalservice/sensor/MyAccumulatorSensor.java` | `235 / 1,500` | `increment(N, boolean respectPause)` overload for atomic active-tick increments |
| `app/src/main/java/com/atrainingtracker/banalservice/devices/DeviceManager.java` | `1,695 / 1,708` | `addClockTickListener` / `removeClockTickListener` delegation to `mClockDevice` |
| `app/src/main/java/com/atrainingtracker/banalservice/BANALService.java` | `1,135 / 1,500` | `BANALServiceComm.addClockTickListener` / `removeClockTickListener` |
| `app/src/main/java/com/atrainingtracker/trainingtracker/tracker/TrackerService.java` | `3,213 / 3,220` | Single-authority `SampleClockSynchronizer` wiring, pre-pause sync, active & paused FIFO startup barrier |
| `app/src/test/java/com/atrainingtracker/banalservice/devices/ClockDeviceResilienceTest.kt` | `442` | Extended (`TST-TRK-099.1`: 320-tick jitter/NTP, awake GC burst, 60 s deep-sleep, teardown) |
| `app/src/test/java/com/atrainingtracker/trainingtracker/tracker/ClockTrackerSynchronizationTest.kt` | `754` (NEW) | Robolectric SQLite (`TST-TRK-099.2`/`.3`: 350-tick pause/resume, Window A/B FIFO concurrency, paused startup late-ID) |
| `app/src/test/java/com/atrainingtracker/trainingtracker/tracker/TrackerServiceDeviceNameQuotingTest.kt` | `536` | Added base column `WorkoutSamplesDbHelper.TIME` (`"time"`) to `StrictSqliteSamplesSimulator` |
| `app/src/test/java/com/atrainingtracker/banalservice/ui/devices/devicedata/DeviceDataRepositoryEquipmentSyncTest.kt` | `542` | Pre-existing `ATT-8113` `TuningPreferencesDataStore` singleton test-isolation guard in `@Before`/`@After` |
| `app/src/test/java/com/atrainingtracker/banalservice/devices/radar/RadarBrakeLightConcurrencyStressTest.kt` | `600` | Pre-existing `DataStore` singleton test-isolation (`Coding Standards §5.5`: inject `mockTuningStore` before `RadarAlertManager`) |
| `app/src/test/java/com/atrainingtracker/banalservice/devices/bluetooth_le/polar/PolarH10OfflineControllerTest.kt` | `983` | Pre-existing `DataStore` singleton test-isolation guard in `@Before`/`@After` (`Coding Standards §5.5`) |
| `app/src/test/java/com/atrainingtracker/banalservice/devices/DeviceManagerDiscoveryTest.kt` | `325` | Pre-existing `DataStore` singleton test-isolation guard in `@Before`/`@After` (`Coding Standards §5.5`) |
| `docs/architecture/detailed_design/{tracker_service,banal_service}.md` | `v1.0.15` / `v1.0.13` | `SWE.3` living detailed-design synchronization (`REQ-PRO-114`) |
| `docs/requirements/req_tracking_cockpit_part3.md`, `docs/tests/tst_tracking_cockpit_part2.md` | `v1.0.87` / `v1.0.94` | `REQ-TRK-099` / `TST-TRK-099` `[Verified]` (`9` verified test methods; `0` string edits, `0` schema bumps; indexes `v1.0.230`) |

## 3. Verification Evidence (`Tier 1 Dependent Suite` + Live `emulator-5554`)
- **Automated Quality Gate (`tools/auto_gate.py --ticket ATT-9788 --tier tier-a --base-ref sprint/2026-11-27_02_Spät --write-bundle --advance-jira` on commit `23c11b97`, Run UTC `2026-11-27T16:37:40Z`)**:
  - **`dependent_unit_tests` PASS**: **`874 / 874` Android unit tests PASS across `104` JUnit XML suites** (`0` failures, `0` errors; includes `ClockDeviceResilienceTest`, `ClockTrackerSynchronizationTest` (`6/6` incl. Window A/B FIFO concurrency + paused-startup late-`mWorkoutID`), `TrackerServiceDeviceNameQuotingTest`, `TrackerServiceWorkoutStartTest`, `TrackerServiceIntegrationTest`, `TrackerServiceAsyncInitTest`, `TrackerServiceStateMachineCharacterisationTest`, `TrackerServiceCrashRecoveryCharacterisationTest`, `TrackerServiceResilienceTest`, `TrackerServiceFinalizationTest`, `TrackerServiceResumeTest`, `TrackerServiceMultisportMonotonicLapTest`, `MyAccumulatorSensorTest`, `TrackingRobustnessTest`, `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`, `InterfaceSignatureDriftContractTest`, `DeviceDataRepositoryEquipmentSyncTest`, `RadarBrakeLightConcurrencyStressTest`, `RadarSnoozeControllerTest`, `PolarH10OfflineControllerTest`, `DeviceManagerDiscoveryTest`).
  - **`static_safety_linters` PASS** (`lint_cursor_safety.py`, `lint_lifecycle_safety.py`, `lint_safe_enum.py`), **`deliverable_lint` PASS**, **`conflict_markers` PASS** (`14,919` files scanned).
- **Live `emulator-5554` (`Pixel_8_Android_15`) End-to-End Verification (`Rule 7.6`, `Rule 9.3`)**:
  - Installed debug APK via `:app:installDebug`, executed live UI Start -> 12 s active -> Pause (8 s) -> Resume -> 9 s active -> Pause -> Stop/Save (`com.atrainingtracker.debug`).
  - Pulled authentic `WorkoutSamples.db` table `2026-11-27_141223` (`36` rows, `1` pause gap `TT 20->29`, `UTC 13:12:42->13:12:51`, `TA 20->21`, `TL 20->21`): **`dt0_tt = 0`, `dt2_tt = 0`, `dt0_ta = 0`, `dt2_ta = 0`, `dt0_utc = 0`** across all 36 rows (including startup rows 1..6), **0 crashes/ANRs/errors** in `logcat`.
  - Visually inspected live smoke screenshot [`ATT-9788_emulator_smoke.png`](img/ATT-9788_emulator_smoke.png) via `read_file` (`Rule 8.5`: active cockpit `0:00:12 s`, `2:12:34 PM`, `0.0 km/h`, zero clipping/wrapping defects).
- **Governance & Machine Evidence Bundle**: `verify_requirement_governance.py` 100% PASS (exit `0`); SHA-256 `manifest.json` (`106` hashed files: `104` JUnit XML + `1` screenshot + `evidence_summary.json`) archived in [`docs/engineering/test_evidence/tickets/ATT-9788/`](../test_evidence/tickets/ATT-9788/).
