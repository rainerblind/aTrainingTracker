# Stage 5 Verification Walkthrough: `ATT-10212`

**Ticket**: `ATT-10212` (`5 SP`, `tier-a`, `severity-critical`, Bug) | **Target Release**: `V5.0.0` | **Gate 3**: `ATT-10456` (`PASS`)  
**Requirements**: `REQ-SET-150` (`.1`–`.4`, `[Verified]`) | **Tests**: `TST-SET-150` (`.1`–`.4`, `[Verified]`) | **Branch**: `feature/ATT-10212`

## 1. Summary of Implemented Fixes
1. **Atomic Hydration-Gated Cold-Start Reconciliation (`ProFeatureManager.kt`, `SensorQuotaReconciliationManager.kt`, 4 Live Callers — `REQ-SET-150.1`)**:
   - Folded `_pioneerCheckState: MutableStateFlow<Boolean?>` (`null` pending/cancelled, `true`/`false` checked) into a single atomic `hydratedEffectiveTier: StateFlow<SupporterTier?>` (`initialValue = null`, ORing `isPioneer || checkedPioneer`), derived `effectiveTier`/`isProActive` from it, and exposed `awaitHydratedEffectiveTier()`/`awaitHydratedIsProActive()` joining `initialPioneerCheckJob` on `ioDispatcher`.
   - Added `checkDowngradeReconciliationSuspended()` and `triggerDowngradeReconciliationCheck()` on `ioDispatcher`, gated sync `checkDowngradeReconciliation()` atomically on `hydratedEffectiveTier.value` (`null` -> schedule async & return `false`; `.isPro` -> clear event & return `false`), and wired `MainActivityWithNavigation.onResume()`, `ATrainingTrackerApp` (`LaunchedEffect(hydratedEffectiveTier)`), `TrackingTabsScreen`, and `DeviceListViewModel`.
2. **Off-Main Reconciliation, `reconciliationMutex`, Safe Context & Pro-Safe Confirm/Dismiss (`SensorQuotaReconciliationManager.kt` — `REQ-SET-150.2`)**:
   - Removed unsafe `context as Application` cast (passing `context.applicationContext ?: context` directly to `DeviceDataRepository.getInstance(Context)`), added `SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler` default scope + injectable `ioDispatcher`, and serialized check/confirm/dismiss under `reconciliationMutex` with in-lock dismiss read, symmetric `!awaitHydratedIsProActive()` guard, `rethrowIfCancellation()`, and `finally { _keepExternalSensorDialogEvent.value = null }`.
3. **`ProFeatureManager` & `GarageLeagueDetector` Off-Main SQLite, Cancellation & Hydration Hygiene (`REQ-SET-150.3`)**:
   - Moved `ProFeatureManager.checkAndPersistPioneerEligibility()` onto injectable `ioDispatcher` with `CoroutineExceptionHandler` and `CancellationException` rethrow (leaving `_pioneerCheckState == null`).
   - Replaced all 3 `catch (Throwable)` blocks in `GarageLeagueDetector` with `catch (e: Exception) { e.rethrowIfCancellation(); ... }`, switched `evaluateNudge()` to `awaitHydratedEffectiveTier()`, and wrapped `markNudgeShown()`'s `finishedWorkoutCount` SQLite query in `withContext(ioDispatcher)` (cross-referencing `ATT-10139` for `*DatabaseManager` encapsulation).
4. **`SupporterBillingClient` Exception Safety, Cancellation Hygiene & `PENDING` Plan Retention (`REQ-SET-150.4`)**:
   - Added `CoroutineExceptionHandler` on default `coroutineScope`, switched `readPersistedTierSafely()`/`writePersistedTierSafely()` and cache reads in `processPurchaseRecords()` to `runCatchingCancellable`, retained `pendingLaunchedBasePlanId` across `PENDING` purchase states so untagged settlement resolves the launched tier (`GOLD`/`DIAMOND`/`SILVER`, not `BRONZE`), and cleared `pendingLaunchedBasePlanId` in `applyEmptyAuthoritativeResult()`.

## 2. LoC Budget Compliance (`REQ-PRO-129.2`)
| File (`app/src/main/java/...`) | Plan Cap | Verified LoC | Status |
| :--- | :---: | :---: | :---: |
| `.../monetization/ProFeatureManager.kt` | `<= 255 / 1,500` | `218` | PASS |
| `.../monetization/SensorQuotaReconciliationManager.kt` | `<= 300 / 1,500` | `295` | PASS |
| `.../monetization/GarageLeagueDetector.kt` | `<= 315 / 1,500` | `312` | PASS |
| `.../monetization/SupporterBillingClient.kt` | `<= 560 / 1,500` | `547` | PASS |
| `.../activities/MainActivityWithNavigation.kt` | `<= 1,340 / 1,500` | `1,334` | PASS |
| `.../ui/navigation/ATrainingTrackerApp.kt` | `<= 1,215 / 1,500` | `1,210` | PASS |
| `.../ui/tracking/trackingtabs/TrackingTabsScreen.kt` | `<= 1,488 / 1,500` | `1,486` | PASS |
| `.../banalservice/ui/devices/devicelist/DeviceListViewModel.kt` | `<= 292 / 1,500` | `288` | PASS |

## 3. Verification Evidence (`Tier-1 Targeted + Emulator Live Smoke + Auto-Gate SHA-256 Bundle`)
- **Tier-1 Targeted & Contract Suites (`--rerun`, no `--rerun-tasks`)**: **112 / 112 PASS across 11 suites (`0` failures, `0` errors, `0` skipped)**:
  - Core `@Tst("TST-SET-150.1"`..`.4`) suites: `ProFeatureManagerTest` (`11/11`), `SensorQuotaReconciliationManagerTest` (`14/14`), `GarageLeagueDetectorTest` (`18/18`), `SupporterBillingClientTest` (`16/16`).
  - Adjacent monetization & quota suites: `DeviceListViewModelQuotaTest` (`11/11`), `ControlTrackingViewModelQuotaTest` (`4/4`), `SupporterOfferSelectorTest` (`6/6`), `SupporterPurchaseProcessorTest` (`7/7`), `GarageUpgradeNudgeStringsAuditTest` (`2/2`).
  - Hygiene & architecture contracts: `ExceptionHandlingHygieneTest` (`8/8`), `ArchitectureConformanceContractTest` (`15/15`).
  - Localization: `N/A - 0 string changes`.
- **Live Emulator Verification (`emulator-5554`, `Pixel_8_Android_15`, via `agent_emulator.py exec --ensure`)**:
  - Installed `:app:installDebug`, cold-launched `com.atrainingtracker.debug/...MainActivityWithNavigation`, exercised background-to-foreground `onResume()` cycle, and navigated via deterministic `uiautomator dump` tap (`+ Pair Sensor`) to *All Sensors* (`DeviceListViewModel`).
  - `adb -s emulator-5554 logcat -b crash -d`: empty (`0` crashes); filtered `logcat`: `0` `FATAL EXCEPTION`, `0` `StrictMode`, `0` `ClassCastException`, `0` `ForgottenCoroutineScopeException`.
  - Visually inspected via `read_file` (`Rule 8.5`, distinct MD5 hashes): [ATT-10212_cold_start_cockpit.png](img/ATT-10212_cold_start_cockpit.png) (hydrated Pioneer badge visible, zero false-positive downgrade sheet) and [ATT-10212_device_list.png](img/ATT-10212_device_list.png) (*All Sensors* rendered cleanly, zero clipping/wrapping defects).
- **Governance & Machine-Generated Evidence Bundle**:
  - `python3 tools/verify_requirement_governance.py --sync-indexes && python3 tools/verify_requirement_governance.py`: **PASS** (`exit 0`, `0` errors).
  - Evidence bundle: `docs/engineering/test_evidence/tickets/ATT-10212/` (`manifest.json`, `evidence_summary.json`, `junit_summary.json`, screenshots generated by `tools/auto_gate.py --ticket ATT-10212 --tier tier-a --base-ref sprint/2026-12-11_03_Nacht --write-bundle --advance-jira`).
