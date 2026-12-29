# Stage 5 Verification Walkthrough: ATT-10471 — Cross-Session Sport-Lock & HRM State Leak Prevention

**Ticket**: [ATT-10471](https://atrainingtracker.atlassian.net/browse/ATT-10471) | **Parent Epic**: [ATT-5910](https://atrainingtracker.atlassian.net/browse/ATT-5910) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Gate 3 Subtask**: `ATT-10489` (`Erledigt` / `GATE_PASSED`) | **Branch**: `feature/ATT-10471`  
**Requirements / Tests**: `REQ-SEN-043` (`.1`–`.5`) / `TST-SEN-043` (`.1`–`.5`) `[Verified]` | **Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-10471/`](../test_evidence/tickets/ATT-10471/)  
**Author**: AI Agent 1 (Lane 3 Author) | **Date**: 2026-12-12

---

## 1. Summary of Implemented Changes (All 3 Gate 3 Watchpoints Applied)
1. **Session-Boundary Sport-Lock Reset (`REQ-SEN-043.1`, `.2`)**:
   - `BANALService.java` (`1,372 / 1,500` LoC): Added `EXTRA_CLEAR_USER_SPORT_SELECTION`, private `clearUserSelectedSportType(boolean)`, and `BANALServiceComm.{clearUserSelectedSportType,isUserSportLocked}()`. `mResetAccumulatorsReceiver` clears `mHaveUserSelectedSportType`, `mUserSportSelection`, and `mActivityTypeMax` (incrementing `mSportSelectionGeneration` to cancel queued `BANAL-DB-IO` lookups, refreshing indoor mode, and broadcasting `SPORT_TYPE_CHANGED_BY_USER_INTENT`) strictly when `EXTRA_CLEAR_USER_SPORT_SELECTION == true` (sent via `createResetAccumulatorsIntent(..., true)` on `trackingStopped()`, abort, and idle `stopTracking()` in `TrainingApplication.java` `2,019 / 2,050` LoC), while preserving intentional pre-start/route locks across bare `RESET_ACCUMULATORS_INTENT` (`startTracking()`).
   - `MorningHrvCheckViewModel.kt` (`1,145 / 1,500` LoC): Releases any active sport lock in `onCleared()` strictly when `TrainingApplication.getTrackingMode() == TrackingMode.READY` (unaffected by rotation; never disturbs active/paused workouts).
2. **Explicit Auto Unlock & Visual Lock Indicator (`REQ-SEN-043.3`)**:
   - `BANALService.java`: Routes `setUserSelectedSportTypeId(<= 0L)` and `setUserSelectedBSportType(null)` to unlock while preserving explicit Tier-1 `OTHER` (`sportId=1`, `REQ-FIL-046.3`).
   - `BANALServiceRepository.kt` (`1,488 / 1,500` LoC): Exposes `isUserSportLocked: StateFlow<Boolean>`, `getUserSelectedBSportType()` (optimistic lock fallback during async DB window — Gate 3 Watchpoint 1), and `clearUserSelectedSportType()`.
   - `ControlTrackingViewModel.kt` (`586`), `ControlTrackingScreen.kt` (`737`), `TrackingTabsScreen.kt` (`1,488 / 1,500`), `SportTypeSelector.kt` (`191`), `values*/strings_cockpit.xml` (9 locales, `sport_type_lock_tap_to_auto_cd`): Re-tapping the locked sport toggles back to Auto via `setSport()`; compact `12.dp` inline `Icons.Default.Lock` renders strictly when `isSelected && isUserSportLocked`.
3. **Dual-Layer `GCData` & Accumulated Sensor Hygiene (`REQ-SEN-043.4`, `.5`)**:
   - `MySensorManager.java` (`852 / 1,500` LoC): Overrode `onAccumulatorsReset()` -> `resetAccumulatedSensors()` (re-seeding strictly from currently bound live sensors and dispatching `mAccumulatedSensorsSensor.newValue(...)` outside `synchronized (this)` per `REQ-SEN-021.3`) plus null-safe static `buildGCDataString()` (Gate 3 Watchpoint 3).
   - `TrackerService.java` (`3,182 / 3,220` LoC): Derived `WorkoutSummaries.GC_DATA` in `endWorkout()` strictly from `liveSession.getObservedSensorTypes()` when `liveSession != null` (preserving `liveSession == null` snapshot fallback per `REQ-TRK-035.3`).
4. **SWE.3 Living Detailed Design Sync (`REQ-PRO-114`)**: Updated `docs/architecture/detailed_design/banal_service.md` (`v1.0.37`) and `tracker_service.md` (`v1.0.29`).

---

## 2. Verification Results (Tier 1 Targeted Suite)
* **Scope**: `./gradlew :app:testDebugUnitTest --rerun` across `36` targeted suites (`TrainingApplicationTrackingTest`, `BANALServiceSportInferenceTest`, `BANALServiceLifecycleTest`, `BanalServiceOffMainDbTest`, `MySensorManagerGcDataResetTest`, `TrackerServiceFinalizationTest`, `MorningHrvCheckViewModelTest`, `ui.tracking.controltracking.*` incl. behavioral `createComposeRule()` `SportTypeSelectorUiTest`, `TranslationParityTest`, `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`).
* **Result**: **`297/297` PASS** (`0` failures, `0` errors, `0` skipped) post-Bounce 1/5 heal on `feature/ATT-10471`.

| Test ID | Suite | Verified Assertions | Status |
| :--- | :--- | :--- | :---: |
| `TST-SEN-043.1` | `BANALServiceSportInferenceTest` (`5/5`), `TrainingApplicationTrackingTest` (`24/24`) | Real captured `RESET_ACCUMULATORS_INTENT` carries `EXTRA_CLEAR_USER_SPORT_SELECTION=true` on `onTrackingAborted()`, `resetTrackingStateOnAbort()`, `trackingStopped()`, and idle `stopTracking()`, and omits it on `startTracking()`; `BANALService` clears lock/`mActivityTypeMax`/async DB task on extra=true, preserves bare reset, unlocks via `BANALServiceComm.clearUserSelectedSportType()`/`<=0`/`null`, and preserves Tier-1 `OTHER`. | PASS |
| `TST-SEN-043.2` | `MorningHrvCheckViewModelTest` (`32/32`) | `onCleared()` clears lock on real `BANALServiceRepository` when `READY`, preserves lock when `TRACKING`/`PAUSED`. | PASS |
| `TST-SEN-043.3` | `ControlTrackingViewModelTest` (`28/28`), `SportTypeSelectorUiTest` (`2/2`), `ControlTrackingRouteBoundsUiTest` (`3/3`) | Re-tap locked sport (incl. rapid optimistic double-tap) toggles Auto via `setSport()`; Compose UI renders lock badge & localized `stateDescription` strictly when locked and dispatches real `SportItem` click callbacks without layout-bound regression. | PASS |
| `TST-SEN-043.4` | `MySensorManagerGcDataResetTest` (`2/2`) | Disconnected HRM `'H'` erased on `onAccumulatorsReset()` while live sensors remain; callback runs outside monitor lock; `buildGCDataString()` maps all 9 slots & guards nulls. | PASS |
| `TST-SEN-043.5` | `TrackerServiceFinalizationTest` (`43/43`), `TranslationParityTest` (`12/12`), `ArchitectureConformanceContractTest` (`15/15`), `DetailedDesignParityContractTest` (`3/3`) | `endWorkout()` strips stale `'H'` (`TDS-HC-AG--` -> `TDS--C-AG--`) when `0` HR samples recorded; `liveSession==null` snapshot fallback preserved; 9-locale parity, LoC ceilings & SWE.3 parity PASS. | PASS |

---

## 3. Visual Self-Inspection (`Rule 8.5` — Inspected via `read_file`)
* **Assets**: [`ATT-10471_sport_lock_selector.png`](img/ATT-10471_sport_lock_selector.png) (`en` Light, `md5: d21dd603...`) & [`ATT-10471_sport_lock_selector_de_dark.png`](img/ATT-10471_sport_lock_selector_de_dark.png) (`de-rDE` Dark `360dp`, `md5: d79a77b1...`).
* **4-Point Checklist**: (1) *Orientation & Geometry*: `[run, bike, other]` / `[Laufen, Radeln, Andere]` centered, lock icon strictly on locked row, zero extra height. (2) *Color Mapping*: M3 `primary` tint matches active vector contrast in Light & Dark. (3) *Typography & Wrapping*: Single-line labels with zero clipping/orphan breaks in `en` and `de`. (4) *Touch Ergonomics*: Full `48dp` icon + label hit target preserved for 1-tap Auto toggle.
