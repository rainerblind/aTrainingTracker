# Stage 5 Verification Walkthrough: `ATT-11072`

**Ticket**: `ATT-11072` (`3 SP`, `Verbesserung`, `tier-a`) | **Epic**: `ATT-5910` | **Gate 3**: `ATT-11091` (`PASS`) | **Target Release**: `V5.0.1`
**Requirements**: `REQ-CON-052` (`.2.4`), `REQ-CON-076` (`.4`) `[Verified]` | **Tests**: `TST-CON-052` (`.5`), `TST-CON-077` (`.3`, `.4`) `[Verified]` | **Branch**: `feature/ATT-11072` | **Date**: 2026-12-31

---

## 1. Summary of Implemented Changes & LoC Budgets
| File | Summary of Change | Actual / Budget LoC |
| :--- | :--- | :---: |
| `TrainingApplication.java` | Surgical edit inside `resumeFromPaused(boolean isAutoResume)` (`wasAuto = isAutoResume \|\| mIsAutoPaused.get()`, `if (!wasAuto && startSearchWhenResumeFromPaused())`) suppressing unscoped search on auto-pause finish while preserving manual-pause search; rebased cleanly onto `sprint/2026-12-31_03_Nacht` (`378a7914`). | `1,455 / <= 2,070` (`+0` delta) |
| `BANALService.java` | Untouched (`mStartSearchForPairedDevices` and `TRACKING_STATE_CHANGED` routing preserved). | `1,498 / 1,498` (`0` edits) |
| `DeviceManager.java` | Removed unscoped active-search early return (`:991`) and pre-creation snapshot (`:993`); wired null-safe `EXTRA_WAS_AUTO_PAUSED` in `mTrackingStateChangedReceiver` -> `recoverSessionLostMiaDevices()` with zero-SQLite `hasSessionLostMiaDevice()` fast-path; unified `executeSearchPlanOnDbThread(filter, miaOnly)` delegating `cancelPendingForSearch()` & outside-lock `applyPostPlanCleanup()` (`0` semicolon-packed lines). | `1,696 / <= 1,700` (`-4` net) |
| `PairedDeviceSearchQueuePlanner.kt` | Added `deviceIdsToCancelRetry` to `PlanResult`; routed `filter == null && activeFilter == null` to `planActiveWidening()` inspecting both `existing` and `remoteDevices.values`; added `hasSessionLostMiaDevice()` & `planMiaRecovery()` enforcing `hasConnectedInSession()`, `!isReceivingData`, `antAdapterAbsent`, `sportOk`, TOCTOU `nextActiveFilter` preservation, and full retry-budget seeding across all eligible MIA targets. | `214 / <= 215` |
| `DeviceSearchPeriodicRetryCoordinator.kt` | Extended `@JvmOverloads onTrackingModeChanged(newMode, remoteDevices, wasAutoPaused = false): Boolean` returning `true` once on non-`TRACKING -> TRACKING` auto-pause finish (fail-closed after `shutDown()`); added `cancelPendingForSearch()`, `cancelDevices()`, and `applyPostPlanCleanup()`. | `393 / <= 405` |
| `docs/architecture/detailed_design/banal_service.md` | Synced SWE.3 living design (`v1.0.63`), `§3` transition rows, `§4.4` LoC ceilings, and Change History (`DetailedDesignParityContractTest` PASS). | Living Doc |

---

## 2. Verification Scope & Results (Tier 1 Targeted + Contract Suites + `auto_gate.py`)
* **Test Scope**: Tier 1 incremental targeted Gradle verification (`:app:testPlayDebugUnitTest --rerun` across `12` suites: **`113/113 PASS`**) + rebased `auto_gate.py --ticket ATT-11072 --tier tier-a --base-ref sprint/2026-12-31_03_Nacht --reuse-junit-xmls --write-bundle --screenshot docs/engineering/walkthroughs/img/ATT-11072_emulator_smoke.png --advance-jira` (**PASS**: `80` Android suites / **`957/957 PASS`**, `19/19` Python tests PASS, `:app:detekt` `0` findings across `6` modified `.kt` files, static-analysis baselines PASS) (targeted per-ticket scope; full weekly suite runs at weekly cadence).
* **Machine-Generated Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-11072/evidence_summary.json`](../test_evidence/tickets/ATT-11072/evidence_summary.json) & [`manifest.json`](../test_evidence/tickets/ATT-11072/manifest.json).
* **Localization Parity**: `N/A - 0 UI/string changes` across all 9 locales (`0` `res/values*/strings*.xml` edits).

| Suite (`:app:testPlayDebugUnitTest`) | Tests | Status | Verified Coverage |
| :--- | :---: | :---: | :--- |
| `TrainingApplicationTrackingTest` | `25/25` | PASS | Auto-resume (`resumeFromPaused(true)` and `isAutoPaused == true`) suppresses unscoped `REQUEST_START_SEARCH_FOR_PAIRED_DEVICES` while manual-pause resume preserves `startSearchWhenResumeFromPaused()` (`TST-CON-052.5`). |
| `PairedDeviceSearchQueuePlannerTest` | `3/3` | PASS | `planMiaRecovery()` idle shop-stop, zero-churn traffic light (TOCTOU `nextActiveFilter` preserved), absent ANT+ & sport filter exclusions, active-search MIA merge with tries seeded across all eligible MIA targets, and unscoped-on-unscoped `planActiveWidening()` merging unqueued + newly re-instantiated devices (`TST-CON-052.5`, `TST-CON-077.4`). |
| `DeviceSearchPeriodicRetryCoordinatorTest` | `10/10` | PASS | Edge-triggered `onTrackingModeChanged(..., wasAutoPaused)` (suppressing duplicates, manual resume, and post-shutdown), `cancelDevices()`, and `cancelPendingForSearch()` (`TST-CON-052.5`). |
| `DeviceManagerSearchQueueTest` | `15/15` | PASS | End-to-end auto-pause `TRACKING_STATE_CHANGED` shop-stop MIA recovery (`120 s` timer cancelled, backoff cleared, tries seeded, MIA searched, home sensor skipped), traffic-light zero churn (`0` DB, `0` BLE, `0` broadcasts), active-search MIA merge, null-intent safety, and unscoped active-search merge of unqueued + newly re-instantiated sensors (`TST-CON-052.5`, `TST-CON-077.4`). |
| `DeviceManagerQuotaClampingTest`, `BANALServiceLifecycleTest`, `BanalServiceOffMainDbTest`, `AntAdapterAvailabilityTrackerTest` | `29/29` | PASS | Free-tier clamping (`5/5`), `BANALService` extra parsing & lifecycle (`9/9`), off-Main DB dispatch (`12/12`), and absent-ANT+ suppression (`3/3`). |
| Contract Suites (`ArchitectureConformance`, `DetailedDesignParity`, `InterfaceSignatureDrift`, `SystemLiveTrackingRequirements`) | `31/31` | PASS | Monolith LoC ceilings & `0` semicolon-packed lines (`20/20`), SWE.3 `banal_service.md` parity (`3/3`), ABI stability (`3/3`), and `SYSREQ-TRK-001/002/012` invariants (`5/5`). |
| **Total Tier-1 Targeted** | **`113/113`** | **PASS** | **`0` fail, `0` err, `0` skip**. |

---

## 3. Emulator-5554 Runtime Smoke Verification & Visual Inspection (`Rule 7.6`, `Rule 8.5`)
* **Deployment & Cold Launch**: Installed `:app:installPlayDebug` on `emulator-5554` (`Pixel_8_Android_15`) inside `device_testing/agent_emulator.py exec --ensure` (outer `/tmp/att_emulator.lock`, inner `parallel_sprint_lock.py`); cold-launched `com.atrainingtracker.debug/com.atrainingtracker.trainingtracker.activities.MainActivityWithNavigation` (`Status: ok`, `APP_PID=5523`, `CRASH_LINES=0`).
* **Screenshot Inspected via `read_file`**: [`ATT-11072_emulator_smoke.png`](img/ATT-11072_emulator_smoke.png) (`324x720`, `39.7 KB`, `<= 720 px` / `<= 250 KB`) — confirmed authentic `aTrainingTracker` main tracking cockpit rendered cleanly with zero crash dialogs or layout issues.
