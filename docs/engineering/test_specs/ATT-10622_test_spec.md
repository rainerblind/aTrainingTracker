# Stage 2 Requirement & Test Specification (Rev 1): ATT-10622 — BANALService Idle Background Teardown & Binding Hygiene

**Ticket**: [ATT-10622](https://atrainingtracker.atlassian.net/browse/ATT-10622) | **Parent Epic**: [ATT-235](https://atrainingtracker.atlassian.net/browse/ATT-235) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Reserved IDs**: `REQ-STB-054` (`.1`–`.4`), `TST-STB-054` (`.1`–`.4`) | **Localization Parity**: `N/A — 0 string changes`  
**Author**: AI Agent 1 (Lane 3 Author) | **Date**: 2026-12-17 | **Rev 1**: Addresses Gate 3 (`ATT-10667`) Findings 1–3 & Hardening Notes

---

## 1. Formal Requirement Specification (`REQ-STB-054`)
- **Title**: Idle Sensor Service Immediate Background Teardown, Balanced Binding Lifecycle & Non-Sticky Service Ownership (`ATT-10622`) `[Planned]`
- **System Requirement(s)**: Derived (SW-only) — refines `SYSREQ-TRK-005` power-management boundary
- **Priority**: Critical | **Type**: Functional | **Verification Method**: Unit, Integration, On-Device Manual
- **Living Shards**: `docs/requirements/req_process_stability_part3.md`, `docs/tests/tst_process_stability_part2.md`

### Normative Clauses (`REQ-PRO-161` `Q1`–`Q5` Compliant)
1. **Balanced Binding Reference Hygiene (`REQ-STB-054.1`)**: Every user-interface lifecycle host and sensor-consuming ViewModel SHALL pair each sensor-service bind acquisition with a matching release so repeated Activity resumes, HRV check visits, and HRV ramp test visits never accumulate leaked positive reference counts.
2. **Bound-Only Non-Sticky Sensor Service Ownership (`REQ-STB-054.2`)**: The sensor background service SHALL operate as a bound, non-sticky service without unconditional started-service pinning from UI or repository clients, so releasing all active bindings triggers service destruction immediately while keeping active foreground-service workout tracking and independent WorkManager exports unaffected.
3. **Immediate Background & Post-Tracking Idle Teardown (`REQ-STB-054.3`)**: Whenever workout tracking is inactive and the application moves to the background or transitions to a non-sensor destination (including background notification stop or post-workout navigation to the workout list), the application SHALL immediately unbind the sensor service with zero multi-minute delay, reset the binding reference count to zero, cancel the 1-Hz sensor observation loop, and clear active search status indicators.
4. **Foreground Live-Sensor & Configuration-Change Continuity (`REQ-STB-054.4`)**: While the application remains in the foreground on a live cockpit, sensor-pairing, HRV measurement, live map, or favorite-location screen—or across an Activity configuration change on those screens or during active workout tracking—the application SHALL retain or immediately restore its sensor-service binding and resume live sensor streaming.

### Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Refines `[Verified]` `REQ-TRK-049.2` (*Idle Service Unbind Hygiene*) and `REQ-STB-045.2` (*Serialized Binding/Unbinding*) via net-new `REQ-STB-054` (`.1`–`.4`), preserving `REQ-TRK-049.1/.3/.4/.5`, `REQ-STB-019`, `REQ-CON-076`, and `REQ-TRK-076`.
2. **Historical Origin & Commit Trace**: `0668dda6` (`ATT-657`), `cef6aefe` (`ATT-3563`), `080d68c3` (`ATT-4926`), `9c364163` (`ATT-10141`), `eb6ff034` (`ATT-10470`).
3. **Root Reason for Existing Formulation**: Legacy 5-minute `onPause()` delay and `startService(BANALService)` predated the application-scoped repository and `ProcessLifecycleOwner`; `forceUnbindFromBANALService()` later reset leaked counts only after the 5-minute delay elapsed.
4. **Preservation of Core Invariants**: Preserves `TrackerService` foreground-service recording & async finalization, WorkManager export workers, foreground cockpit/pairing/HRV/map previews, translucent permission-dialog survival (`onStop` vs `onPause`), screen-rotation continuity, `connectionLock` thread safety, and `0` UI string changes.

---

## 2. 9-Language Localization Parity Audit
`N/A — 0 string changes` (pure service/repository lifecycle fix; zero user-facing string additions or modifications across all 9 canonical locales; `TranslationParityTest` unchanged).

---

## 3. Acceptance Criteria (Given-When-Then) & Test Traceability Matrix (`TST-STB-054`)
| Test ID | Target Suite (`app/src/test/...`) | Given-When-Then Verification Scope (`@Tst("TST-STB-054.*")`) | Maps To |
| :--- | :--- | :--- | :--- |
| `TST-STB-054.1` | `MainActivityLifecycleTest.kt`, `MorningHrvCheckViewModelTest.kt`, `HrvRampTestViewModelTest.kt`, `BANALServiceRepositoryResilienceTest.kt` | **Leak Regression (`count=5`) & `foregroundHostLeaseActive` Invariants**: 5+ `onResume`/`onPause`/`onStop` cycles stay bounded (`<= 1` via `acquireForegroundHostBinding()`, rollback on failed bind, `0` when idle); `MorningHrvCheckViewModel` & `HrvRampTestViewModel` `onCleared()` unbind cleanly; **(2a)** background notification stop (`forceUnbindFromBANALService` resets `foregroundHostLeaseActive=false`) -> foreground `onResume()` rebinds cleanly; **(2b)** cross-epoch HRV `onCleared()` after background/foreground cycle clamps at `minCount=1` while `foregroundHostLeaseActive==true` without dropping live foreground sensors. | `REQ-STB-054.1` |
| `TST-STB-054.2` | `BANALServiceLifecycleTest.kt`, `BANALServiceRepositoryResilienceTest.kt` | **Non-Sticky Bound Service**: `BANALService.onStartCommand(...)` returns `START_NOT_STICKY`; `BANALServiceRepository.bindToBANALService()` uses `BIND_AUTO_CREATE` with zero `startService` calls; idle unbind stops `BANALService` strictly when `!isTracking()`. | `REQ-STB-054.2` |
| `TST-STB-054.3` | `BanalServiceLifecycleCoordinatorTest.kt` *(new)*, `MainActivityLifecycleTest.kt`, `BANALServiceRepositoryResilienceTest.kt` | **AC-1 & AC-3 Immediate Idle Teardown & Main-Thread Safety**: Zero 5-min runnable in `onPause()`; `onStop()` (`!isChangingConfigurations`) unconditionally unbinds `mBanalConnection` regardless of `isTracking()` (in-flight bind guarded via `mIsBanalServiceBoundByActivity \|\| mBanalServiceComm != null`; late `onServiceConnected()` rejected with immediate `unbindService`); off-Main `ProcessLifecycleOwner` add/remove dispatches to Main Looper re-checking `@Volatile detached`; `ProcessLifecycleOwner.onStop()`, background `TrackingMode.READY`, and normalized non-sensor routes (`WORKOUTS*`) immediately clear `bindReferenceCount == 0`, `_serviceBinder == null`, 1-Hz loop, and synchronously reset `_isSearchingForNewDevices`/`_searchingForDevice` inside `releaseServiceConnectionLocked`. | `REQ-STB-054.3` |
| `TST-STB-054.4` | `BanalServiceLifecycleCoordinatorTest.kt` *(new)*, `MainActivityLifecycleTest.kt`, `BANALServiceRepositoryTest.kt`, `ArchitectureConformanceContractTest.kt`, `DetailedDesignParityContractTest.kt` | **AC-2 Foreground Pairing, Rotation & Contracts**: Normalized live routes (`START_TRACKING`, `SENSORS`, `MORNING_HRV*`, `HRV_TEST`, `MAP*`, `START_LOCATIONS`, query/path variants) stay bound in foreground, survive `onPause()` (permission dialog) & `isChangingConfigurations == true`, and rebind on resume/route return; active `TRACKING`/`PAUSED` keeps repo bound across `onStop()` (Activity's `mBanalConnection` unbinds cleanly on `onStop()` & rebinds on `onResume()`); LoC caps (`BANALServiceRepository.kt <= 1,498`) & `banal_service.md` parity pass. | `REQ-STB-054.4` |
