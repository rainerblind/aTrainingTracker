# Stage 5 Walkthrough: ATT-10149 - `ui/tracking/` ViewModel Leaks, Off-Screen 1-Hz Processing, Main-Thread SQLite & Force Unwraps

**Ticket**: [ATT-10149](https://atrainingtracker.atlassian.net/browse/ATT-10149) | **Parent Epic**: [ATT-235](https://atrainingtracker.atlassian.net/browse/ATT-235) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a` (`5 SP`)  
**Requirements**: `REQ-STB-040` (`.1`–`.4`) `[Verified]` | **Tests**: `TST-STB-040` (`.1`–`.4`) `[Verified]` | **Localization Parity**: `N/A - 0 string changes`  
**Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-10149/`](../test_evidence/tickets/ATT-10149/) (`evidence_summary.json` + SHA-256 `manifest.json`)  
**Author**: AI Agent 1 (Lane 3 Author) | **Date**: 2026-12-07

---

## 1. Implementation Summary & Gate 3 LoC Compliance (`REQ-STB-040`)
| File (`app/src/main/java/com/atrainingtracker/trainingtracker/...`) | Final LoC | Plan Budget | Implemented Responsibility |
| :--- | ---: | :--- | :--- |
| `repositories/BANALServiceRepository.kt` | `1,428` | `<= 1,430` | Added `checkOrInitializeLocationDevices()` & `resolveHrvDeviceStatus(deviceName)` (clean `ATT-10141` boundary) |
| `ui/tracking/SensorFieldState.kt` | `231` | `<= 235` | Optional default `filterType` / `filterConstant` for collision-free structural key matching |
| `ui/tracking/tracking/TrackingViewModel.kt` | `1,490` | `<= 1,495` | 0-Hz sparkline ownership + removal/`onCleared()` unregistration; `_isUiActive` `flatMapLatest` gating on all 4 1-Hz flows + `wPrimeStaleJob` cancel; reactive `activityType`; `.flowOn(defaultDispatcher)`; atomic `_uiState.update`; O(1) structural key index; `BEST_SENSOR_DEVICE_KEY` `ConcurrentHashMap`; serialized `ioDispatcher` benchmarks; 5× `rethrowIfCancellation()`; single HRV lookup/tick; dropped unused `sharedPreferences` |
| `ui/tracking/tracking/TrackingTabGridContent.kt` | `261` | `<= 265` | Dialog-scoped `ViewModelStore` + `DisposableEffect.onDispose { store.clear() }` for edit/add dialogs; replaced `editingFieldId!!` with `?.let` |
| `ui/tracking/editsensorfield/EditSensorFieldViewModel.kt` | `934` | `<= 940` | `WhileSubscribed(5_000L)`; `UNDISPATCHED` + `NonCancellable` save survival vs. immediate `store.clear()`; full draft reset in `discardChanges()`/`discardZoneDisplayChanges()`; nullable `@Volatile initialConfig` |
| `ui/tracking/editsensorfield/EditSensorFieldDialog.kt` | `1,317` | `<= 1,320` | Wired `discardChanges()` on cancel/dismiss; replaced `it.subCategory!!` with `mapNotNull`/`groupBy` |
| `ui/tracking/trackingtabs/TrackingTabsViewModel.kt` | `781` | `<= 790` | Pure 6-flow `combine` -> sequential `.map` (lock-free `calibrateAltimeter()`, fresh post-calibration `isCalibrated`); `isFinite()` + `ioDispatcher` + `rethrowIfCancellation()` in `calibrateAltitude()`; off-Main cold bell on `bellPrewarmDispatcher` + `@Volatile isBellRollRequested` |
| `ui/tracking/controltracking/ControlTrackingViewModel.kt` | `504` | `<= 520` | Unified injected `ioDispatcher`; async `_pairedSensorSeed` with `emptyList()`-safe fallback; off-Main `hasUnfinishedWorkout()` + `AtomicBoolean` double-tap guard; `runCatchingCancellable`; `checkOrInitializeLocationDevices()`; deleted dead `vehicleDrivingAlertState` + 3 methods |
| `ui/tracking/controltracking/ControlTrackingScreen.kt` | `735` | `<= 735` | `androidx.preference.PreferenceManager`; `context.findActivity()`; `onLocationPermissionGranted` callback |
| `ui/tracking/trackingtabs/TrackingTabsScreen.kt` | `1,488` | `<= 1,490` | Wired `onLocationPermissionGranted = { controlViewModel.checkOrInitializeLocationDevices() }` (`Rule 81`) |
| `ui/tracking/tracking/SensorGridScreen.kt` | `1,913` | `<= 1,913` | Replaced 4 `!!` unwraps with `?.let`; replaced public `dummyLocationFlow`/`dummySegmentsFlow` with `private fun` helpers |

## 2. Verification Matrix (Tier 1 Targeted Scope)
* **Explicit Scope**: Tier 1 targeted Gradle unit, Robolectric Compose UI (`createComposeRule()`), and architecture contract suites (`com.atrainingtracker.trainingtracker.ui.tracking.*`, `com.atrainingtracker.banalservice.filters.ProxySensorAndFilterManagerIdKeyTest`, `com.atrainingtracker.trainingtracker.ui.RepositoryUiCleanlinessContractTest` via `--rerun --max-workers=2`): **`117` suites, `787/787 PASS`**, `0` failures/errors/skipped, `0` new compiler warnings on touched files.

| Suite (`com.atrainingtracker...`) | Result | Coverage (`TST-STB-040`) |
| :--- | :---: | :--- |
| `ui.tracking.tracking.TrackingViewModelLifecycleAndConcurrencyTest` | `7/7 PASS` | `TST-STB-040.1`: sparkline unregistration on disable/remove/`onCleared()`, `_isUiActive` 0-tick gating + 0-Hz registration preservation, reactive `activityType`, structural key collision immunity, `null` `deviceName` HRV gating (0 NPE, 1 lookup/tick), serialized `ioDispatcher` benchmarks, `CancellationException` rethrow |
| `ui.tracking.tracking.TrackingViewModel{Sparkline,Mmp,Hrv}Test` | `18/18 PASS` | `TST-STB-040.1`: sparkline, MMP & pinned HRV regressions |
| `ui.tracking.tracking.TrackingTabGridContentLifecycleTest` | `4/4 PASS` | `TST-STB-040.2` (Compose UI): dialog-scoped `ViewModelStore` clear + collector teardown, Save + immediate `store.clear()` delayed SQLite/DataStore persistence, cancel+reopen full draft reset, pre-load `onFilterConfigDismissed()` zero crash |
| `ui.tracking.editsensorfield.EditSensorField{ViewModel,ZoneDisplay}Test` | `36/36 PASS` | `TST-STB-040.2`: sentinel normalization, filter defaults, zone display cancel/reopen |
| `ui.tracking.trackingtabs.TrackingTabsViewModel{Location,Test}` | `36/36 PASS` | `TST-STB-040.3`: pure 6-flow `combine` -> `.map` fresh `isCalibrated`, `NaN`/`Infinity` `calibrateAltitude()` guard + `ioDispatcher`, off-Main cold bell + quick-release cancel |
| `ui.tracking.controltracking.ControlTracking{ViewModel,Permission,DeadPairingRemoval}Test` | `42/42 PASS` | `TST-STB-040.4`: 0 Main-thread SQLite, cold-start `emptyList()` non-clobbering, double-tap guard, `CancellationException` propagation, dead-code removal |
| `ui.tracking.UiTrackingSafetyContractTest` & `ui.RepositoryUiCleanlinessContractTest` | `13/13 PASS` | `TST-STB-040.4` (Compose UI + Contract): dead members/public globals absent (`4/4`), repository cleanliness intact (`9/9`) |
| `banalservice.filters.ProxySensorAndFilterManagerIdKeyTest` (`5/5`) + remaining `ui.tracking.*` (`626/626`) | `631/631 PASS` | Full `ui.tracking.*` & `ProxySensor` regression coverage |

## 3. Live Emulator Verification & Rule 8.5 Visual Audit (`emulator-5554`, `Pixel_8_Android_15`)
* Executed atomically via `python3 tools/agent_emulator.py exec --ensure`: `:app:installDebug` (`BUILD SUCCESSFUL`), cold-launched `com.atrainingtracker.debug/...MainActivityWithNavigation`, verified Control Tracking (`Start`), swiped to `default` cockpit tab, long-pressed `active` tile to open `Edit Field` (`EditSensorFieldDialog`), tapped `Cancel`, and reopened `Edit Field` cleanly (`adb logcat -b crash -d` + filtered `FATAL/ANR/NPE/StrictMode`: **`0` crashes / `0` ANRs**).
* **4-Point Rule 8.5 Visual Self-Inspection (`read_file`)**: All 3 screenshots verified clean for (1) Orientation & Geometry, (2) Color Mapping & M3 surfaces, (3) Typography (zero mid-word wraps/clipping), and (4) Touch Ergonomics / system nav-bar clearance:
  * ![Control Tracking](img/ATT-10149_control_tracking.png)
  * ![Tracking Cockpit](img/ATT-10149_tracking_cockpit.png)
  * ![Edit Sensor Field Dialog](img/ATT-10149_edit_sensor_dialog.png)

## 4. Governance & Evidence Bundle
* `python3 tools/verify_requirement_governance.py --sync-indexes` & `verify_requirement_governance.py`: `0` errors; `9` unrelated legacy Robolectric PNGs restored cleanly prior to commit.
* `python3 tools/auto_gate.py --ticket ATT-10149 --tier tier-a --base-ref sprint/2026-12-07_01_Früh --write-bundle --advance-jira`: `PASS`, evidence bundle archived under `docs/engineering/test_evidence/tickets/ATT-10149/`, and `ATT-10149` advanced to `Final Review (Agent)` on preserved `feature/ATT-10149`.
