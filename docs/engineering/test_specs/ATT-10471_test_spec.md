# Stage 2 Requirement & Test Specification: ATT-10471 — Cross-Session Sport-Lock & HRM State Leak Prevention

**Ticket**: [ATT-10471](https://atrainingtracker.atlassian.net/browse/ATT-10471) | **Parent Epic**: [ATT-5910](https://atrainingtracker.atlassian.net/browse/ATT-5910) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Reserved IDs**: `REQ-SEN-043` (`.1`–`.5`), `TST-SEN-043` (`.1`–`.5`) | **Localization Parity**: `1` new accessibility string across `9` locales (`values*/strings_cockpit.xml`)  
**Author**: AI Agent 1 (Lane 3 Author) | **Date**: 2026-12-12

---

## 1. Formal Requirement Specification (`REQ-SEN-043`)
- **Title**: Cross-Session Sport-Lock Reset, Explicit Auto Unlock & Observed-Only Session `GCData` Hygiene (`ATT-10471`) `[Planned]`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-003`, `SYSREQ-TRK-006`
- **Priority**: High | **Type**: Functional | **Verification Method**: Unit, Integration
- **Implementation**: `BANALService.java`, `MySensorManager.java`, `TrackerService.java`, `TrainingApplication.java`, `BANALServiceRepository.kt`, `ControlTrackingViewModel.kt`, `ControlTrackingScreen.kt`, `SportTypeSelector.kt`, `TrackingTabsScreen.kt`, `MorningHrvCheckViewModel.kt`, `values*/strings_cockpit.xml`

### Normative Clauses (Q1–Q5 `REQ-PRO-161` Compliant)
1. **Workout-Boundary & Abort Sport-Lock Reset (`REQ-SEN-043.1`)**: On workout completion or tracking abort, the sensor service SHALL clear any active manual sport lock (returning sport resolution to automatic mode, clearing stale peak activity-type state, refreshing indoor mode for the auto-resolved sport, and cancelling any pending asynchronous sport-metadata lookup) while leaving intentional pre-start or in-workout manual sport selections active for the current workout.
2. **Morning HRV Check Exit Sport-Lock Release (`REQ-SEN-043.2`)**: When a Morning HRV Check screen exits while no workout is active or paused (`TrackingMode.READY`), the system SHALL release any active manual sport lock so a pre-HRV sport selection cannot filter out sensors or misclassify a subsequent workout.
3. **Explicit User Reset to Automatic Sport Detection & Lock Indicator (`REQ-SEN-043.3`)**: The system SHALL allow an athlete to explicitly unlock manual sport selection back to automatic detection (`UNKNOWN`/auto) without restarting the application—via direct service/repository unlock APIs (including non-positive sport type IDs or null sport type) and by re-tapping the currently locked sport icon on the tracking control screen, which displays a visual lock indicator while a manual sport lock is active—while preserving explicit manual `OTHER` selection as a locked Tier-1 sport choice.
4. **Session-Bounded Accumulated Sensor Metadata Reset (`REQ-SEN-043.4`)**: Upon accumulator reset between sessions, the sensor manager SHALL reset its session-accumulated sensor set and accumulated `GCData` mask strictly to currently bound live sensors (dispatching sensor updates outside its monitor lock) so previously disconnected sensors from earlier workouts or HRV checks cannot bleed into a new session.
5. **Observed-Sample `GCData` Finalization Parity (`REQ-SEN-043.5`)**: When finalizing a live workout session, the tracker SHALL derive the persisted `WorkoutSummaries.GC_DATA` 11-character mask strictly from sensor types that recorded at least one valid non-null telemetry sample during that workout (falling back to the finalization snapshot or service mask only when no live session is present), guaranteeing zero stale `'H'` or other phantom sensor flags for sensors with zero recorded samples.

### Chesterton's Fence (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Net-new `REQ-SEN-043` complementing `REQ-FIL-030`, `REQ-FIL-046`, `REQ-TRK-030.2`, `REQ-TRK-035.3`, and `REQ-TRK-084.1`.
2. **Historical Origin & Commit Trace**: `ATT-3986` (`0bf6fb05`), `ATT-4099` (`aa0e9097`), `ATT-8578` (`REQ-TRK-084`), `ATT-8891` (`REQ-FIL-030`), `ATT-9695` (`REQ-FIL-046`).
3. **Root Reason for Existing Formulation**: Bare `RESET_ACCUMULATORS_INTENT` runs at `startTracking()` and must preserve pre-start manual/route selection; locked `BSportType.UNKNOWN` distinguishes explicit `OTHER` (`SportContextHint.OTHER`); `liveSession == null` snapshot fallback supports legacy finalization tests.
4. **Preservation of Core Invariants**: Preserves pre-start/in-workout selection, explicit Tier-1 `OTHER` lock, outside-lock `MySensorManager` dispatch (`REQ-SEN-021.3`), `FINISHED = 1` first-commit (`REQ-TRK-030.1`), `getAccumulatedSensorTypeSet()` registration visibility (`REQ-TRK-030.2`), and `liveSession == null` snapshot fallback (`REQ-TRK-035.3`).

---

## 2. 9-Language Localization Parity (`values*/strings_cockpit.xml`)
| Key | `en` (`values`) | `de` | `es` | `fr` | `it` | `ja` | `nl` | `pl` | `pt` |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `sport_type_lock_tap_to_auto_cd` | Manual sport lock active. Tap again for automatic detection. | Manuelle Sportauswahl aktiv. Erneut tippen für automatische Erkennung. | Bloqueo manual de deporte activo. Toca de nuevo para detección automática. | Verrouillage manuel du sport actif. Appuyez de nouveau pour la détection automatique. | Blocco manuale sport attivo. Tocca di nuovo per il rilevamento automatico. | 手動スポーツ固定が有効です。もう一度タップすると自動検出に戻ります。 | Handmatige sportvergrendeling actief. Tik opnieuw voor automatische detectie. | Ręczna blokada sportu aktywna. Dotknij ponownie, aby włączyć automatyczne wykrywanie. | Bloqueio manual de desporto ativo. Toque novamente para deteção automática. |

---

## 3. Acceptance Criteria (Given-When-Then)
- **AC-1 (`REQ-SEN-043.1`)**: *Given* manual sport lock `RUN` active during workout #1, *When* workout #1 finishes (`trackingStopped()` / `EXTRA_CLEAR_USER_SPORT_SELECTION=true`) or aborts, *Then* `isUserSportLocked()` becomes `false`, `getUserSelectedBSportType()` becomes `null`, and subsequent bike sensor discovery is unfiltered; *Whereas* when `RUN` is selected pre-start and `startTracking()` broadcasts bare `RESET_ACCUMULATORS_INTENT`, `RUN` remains locked for the current workout.
- **AC-2 (`REQ-SEN-043.2`)**: *Given* manual sport lock `RUN` set before opening Morning HRV Check in `TrackingMode.READY`, *When* `MorningHrvCheckViewModel.onCleared()` runs on exit, *Then* the sport lock is cleared back to Auto (and remains untouched if a workout is `TRACKING`/`PAUSED`).
- **AC-3 (`REQ-SEN-043.3`)**: *Given* manual sport lock `RUN` (or `OTHER`) active in `ControlTracking`, *When* the user re-taps the locked sport icon or invokes `clearUserSelectedSportType()` / `setUserSelectedSportTypeId(-1L)`, *Then* `isUserSportLocked` becomes `false` and the lock indicator disappears without restarting the app process, while tapping `Other` from Auto still locks Tier-1 `OTHER`.
- **AC-4 (`REQ-SEN-043.4`, `REQ-SEN-043.5`)**: *Given* Polar Verity Sense connected during an earlier HRV check and then disconnected before a cycling workout that records `0` HR samples, *When* `RESET_ACCUMULATORS_INTENT` executes and `TrackerService.endWorkout()` finalizes, *Then* `MySensorManager` erases stale `'H'` from `mAccumulatedGCData`/`mAccumulatedSensorTypeSet` and `WorkoutSummaries.GC_DATA` contains `'-'` at index `4` (`0` stale `'H'`).

---

## 4. Test Specification & Traceability Matrix (`TST-SEN-043`)
| Test ID | Target Suite (`app/src/test/...`) | Verification Scope (`5` `@Tst` Methods) | Maps To |
| :--- | :--- | :--- | :--- |
| `TST-SEN-043.1` | `BANALServiceSportInferenceTest.kt`, `TrainingApplicationTrackingTest.kt` | `TrainingApplication` broadcasts `RESET_ACCUMULATORS_INTENT` with `EXTRA_CLEAR_USER_SPORT_SELECTION=true` on abort/`trackingStopped()`/idle `stopTracking()` and omits it on `startTracking()`; `BANALService` clears `mHaveUserSelectedSportType`, `mUserSportSelection`, `mActivityTypeMax` & cancels stale async DB task while bare reset preserves pre-start lock; `BANALServiceComm.clearUserSelectedSportType()` / `setUserSelectedSportTypeId(<=0)` / `setUserSelectedBSportType(null)` unlock while `setUserSelectedSportTypeId(1L)` preserves Tier-1 `OTHER`. | `REQ-SEN-043.1`, `REQ-SEN-043.3` |
| `TST-SEN-043.2` | `MorningHrvCheckViewModelTest.kt` | `MorningHrvCheckViewModel.onCleared()` releases user sport lock when `TrackingMode.READY` and leaves it untouched when `TrackingMode.TRACKING` or `PAUSED`. | `REQ-SEN-043.2` |
| `TST-SEN-043.3` | `ControlTrackingViewModelTest.kt`, `SportTypeSelectorUiTest.kt` (Compose UI) | Re-tapping locked sport toggles back to Auto (`clearUserSelectedSportType()`); tapping different sport switches lock; tapping `Other` from Auto locks `OTHER`; Compose UI renders lock indicator & `stateDescription` strictly when `isUserSportLocked == true` (Light/Dark + `de` `Rule 8.5` PNG) and dispatches real `SportItem` clicks without violating `ControlTrackingRouteBoundsUiTest`. | `REQ-SEN-043.3` |
| `TST-SEN-043.4` | `MySensorManagerGcDataResetTest.kt` | Disconnected HRM `'H'` is cleared from `mAccumulatedGCData`, `mAccumulatedSensorTypeSet`, and `mAccumulatedSensorsSensor` on `onAccumulatorsReset()` while currently bound live sensors remain; `buildGCDataString()` maps all 9 `GCData` slots accurately; listener callback runs outside `MySensorManager` monitor lock (`REQ-SEN-021.3`). | `REQ-SEN-043.4` |
| `TST-SEN-043.5` | `TrackerServiceFinalizationTest.kt` | `endWorkout()` with active `liveSession` derives `GC_DATA` strictly from `observedSensorTypes` (zero `'H'` when `0` HR samples recorded despite tainted snapshot); `liveSession == null` retains snapshot/BANAL fallback (`TST-TRK-027.3`), plus `TranslationParityTest`, `ArchitectureConformanceContractTest`, and `DetailedDesignParityContractTest`. | `REQ-SEN-043.5` |
