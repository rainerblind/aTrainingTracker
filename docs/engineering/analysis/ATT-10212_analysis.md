# Stage 1: Problem Domain & Root Cause Analysis - ATT-10212: Monetization Hydration, Off-Main SQLite & Billing Concurrency Hardening

**Ticket**: `ATT-10212` (`5 SP`, `Bug`, `tier-a`, `severity-critical`) | **Parent Epic**: `ATT-5910` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-11_02_Spät` | **Branch**: `feature/ATT-10212` (base `sprint/2026-12-11_02_Spät`) | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-11

---

## 1. Problem Domain, Root Cause Analysis & Codebase Audit
Origin: KW50 Dual-Vendor Code & Architecture Review of `app-core, settings & monetization` (`ATT-10179`, Finding `G-01` [Critical]). Live audit on `sprint/2026-12-11_02_Spät` confirmed all 4 defect clusters remain active:
1. **Cold-Start False-Positive Downgrade Prompt & Unpairing of Paying Pro/Pioneer Users**:
   * `ProFeatureManager` (`:95-116`) initializes `effectiveTier` (`initialValue = SupporterTier.FREE`) and `isProActive` (`initialValue = false`) eagerly before `SettingsDataStore` emits persisted preferences from disk and before `checkAndPersistPioneerEligibility()` finishes querying `WorkoutSummaries.db`.
   * `MainActivityWithNavigation.onResume()` (`:656-657`) invokes `SensorQuotaReconciliationManager.checkDowngradeReconciliation()` synchronously on the Main thread against unhydrated `isProActive.value == false`. Paying Pro/Pioneer athletes with `> 1` paired external BLE/ANT+ sensor receive `KeepExternalSensorBottomSheet` on cold start; dismissing it (`dismissKeepExternalSensor()`) forcibly unpairs their extra external sensors.
2. **Main-Thread Dispatcher, Missing Error Handling & Unsafe Cast in `SensorQuotaReconciliationManager`**:
   * Constructor (`:51-53`) falls back to an unsafe `context as Application` cast even though `DeviceDataRepository.getInstance(context: Context)` (`:140`) already accepts any `Context`.
   * `coroutineScope` (`:62`) uses `Dispatchers.Main.immediate` with no `CoroutineExceptionHandler`. `confirmKeepExternalSensor()` (`:98-104`) and `dismissKeepExternalSensor()` (`:110-118`) launch `reconcilePairedDevices(...)` on `Main.immediate` without `withContext(ioDispatcher)` or cancellation-safe `try/catch` (leaving `_keepExternalSensorDialogEvent` stuck or crashing on failure). `checkDowngradeReconciliation()` (`:75-91`) executes synchronously on the caller's Main thread without awaiting hydration on `Dispatchers.IO`.
3. **`ProFeatureManager` & `GarageLeagueDetector` Dispatcher, Cancellation & Hydration Bugs**:
   * `ProFeatureManager.checkAndPersistPioneerEligibility()` (`:45, :57-76`) launches blocking SQLite queries (`hasPioneerEarlyAdopterWorkout()`, `getEarliestWorkoutYear()`) on `Dispatchers.Default` (CPU pool) instead of `Dispatchers.IO`, lacks a `CoroutineExceptionHandler`, and catches `Exception` (`:73`) without rethrowing `CancellationException`.
   * `GarageLeagueDetector` catches `Throwable` at `:211`, `:249`, and `:262` (swallowing `CancellationException` and JVM `Error`), reads unhydrated `proFeatureManager.effectiveTier.value` at `:239` (risking false Gold/Diamond nudges to paying users on cold start), and queries `resolvedWorkoutSummariesDbManager.finishedWorkoutCount` at `:261` inside `markNudgeShown()` without `withContext(ioDispatcher)`.
4. **`SupporterBillingClient` Uncaught Exceptions, Cancellation Swallowing & `PENDING` Tier Fallback**:
   * `coroutineScope` (`:91`) has no `CoroutineExceptionHandler`.
   * `readPersistedTierSafely()` and `writePersistedTierSafely()` (`:466-471`) wrap suspending DataStore calls in `runCatching`, swallowing `CancellationException`.
   * `applyResolvedEntitlement()` (`:404-407`) clears `pendingLaunchedBasePlanId = null` upon observing `Purchase.PurchaseState.PENDING`. When a slow-payment Gold/Diamond purchase later settles to `PURCHASED` without `obfuscatedProfileId`, `SupporterPurchaseProcessor.resolveTierAndBasePlan()` (`:204-218`) falls through to `SupporterTier.BRONZE` (`:217`).
5. **Cross-Reference `ATT-10139` (`§2.5` Repository Encapsulation)**: `ProFeatureManager` directly references `WorkoutSummariesDatabaseManager` and `GarageLeagueDetector` directly references `EquipmentDbHelper`, `DevicesDatabaseManager`, and `WorkoutSummariesDatabaseManager`; full repository migration is tracked under `ATT-10139` and explicitly excluded from `ATT-10212` scope.

---

## 2. Independent Peer Review & Verification (4-Augen-Prinzip)
* **Additional Unhydrated Cold-Start Callers Found**: Beyond `MainActivityWithNavigation.onResume()` (`:656`), `ATrainingTrackerApp.kt:237, 1035-1039` fires `LaunchedEffect(isProActive)` on Frame 0 (`initialValue = false` — `coding_standards.md §5.10`), `TrackingTabsScreen.kt:313-319` calls `checkDowngradeReconciliation()` in `LaunchedEffect(Unit)` with `catch (e: Throwable)`, `DeviceListViewModel.kt:100-102, 236-239` triggers on `init`, and `ControlTrackingViewModel.kt:478, 485` branches synchronously on its `Boolean` return. All callers must be hydration-gated.
* **Pioneer First-Boot Race**: On V5.0.0 upgrade, `SettingsDataStore.isPioneerEarlyAdopter` starts `false` until `ProFeatureManager.init`'s `checkAndPersistPioneerEligibility()` finishes its SQLite query and writes `true`. Awaiting hydration MUST join `initialPioneerCheckJob` before reading DataStore so first-boot Pioneers never receive false downgrade prompts.
* **Accurate `DeviceDataRepository.getPairedExternalDevices()` Audit**: Live code (`DeviceDataRepository.kt:596-598`) filters in-memory `_allDevices.value` rather than issuing raw SQLite, so synchronous `checkDowngradeReconciliation()` in `ControlTrackingViewModel` stays zero-SQLite on Main once gated on `proFeatureManager.isHydrated.value`; async cold-start checks (`checkDowngradeReconciliationSuspended()` / `triggerDowngradeReconciliationCheck()`) run strictly on `Dispatchers.IO`.
* **Belt-and-Suspenders & Stale Pending Cleanup**: (a) `dismissKeepExternalSensor()` should verify `!proFeatureManager.awaitHydratedIsProActive()` before unpairing; (b) `SupporterBillingClient.applyEmptyAuthoritativeResult()` (`:431`) must also clear `pendingLaunchedBasePlanId = null` so an expired/cancelled `PENDING` purchase never leaks onto a later unrelated untagged purchase; (c) reuse existing `util/CoroutineSafety.kt` (`rethrowIfCancellation()`, `runCatchingCancellable()`) per `coding_standards.md §1.1`.

---

## 3. Scope Grounding, Non-Goals & Complexity Audit
* **In-Scope**: Hydration-gated quota reconciliation & off-Main dispatch (`SensorQuotaReconciliationManager`, `ProFeatureManager`, `MainActivityWithNavigation`, `ATrainingTrackerApp`, `TrackingTabsScreen`, `DeviceListViewModel`); `ProFeatureManager` `ioDispatcher` + cancellation safety + hydration APIs; `GarageLeagueDetector` cancellation-safe catches + hydrated tier + off-Main `markNudgeShown`; `SupporterBillingClient` `CoroutineExceptionHandler` + `runCatchingCancellable` + preserving `pendingLaunchedBasePlanId` across `PENDING` until terminal settlement. **Story Points**: `5 SP` (`<= 5 SP` ceiling); **Risk Tier**: `tier-a` (Code Lock until Gate 3 PASS).
* **Out-of-Scope / Non-Goals**: `ATT-10139` repository extraction for `*DatabaseManager` in `ProFeatureManager`/`GarageLeagueDetector`; `ATT-10216` other `MainActivityWithNavigation` fixes; `ATT-10217` `SettingsDataStore` internal snapshot/Flow hardening; `DeviceManager.java` (`1,682` LoC) changes; `SupporterBillingCache` schema/interface changes; any UI string or layout edits (`N/A - 0 string changes`).

---

## 4. Chesterton's Fence & Preserved System Invariants
* **Requirement Archaeology**: Net-new `REQ-SET-*` / `TST-SET-*` will be reserved in `req_settings_profiles.md` / `tst_settings_profiles.md` (zero existing requirements weakened or relaxed; Chesterton's Fence exempt per `stage2-req-test-spec`).
* **Preserved Invariants**: `REQ-SET-083` (`MAX_FREE_EXTERNAL_PAIRED_DEVICES = 1`, internal `Protocol.SMARTPHONE` sensors permanently free); `REQ-SET-084.5` (non-destructive unpairing, active-tracking `!isTracking()` suppression, `ControlTrackingViewModel` sync boolean interception once hydrated); `REQ-SET-085` (Pioneer cutoff `2027-01-31 23:59:59`); `REQ-SET-086.9` (`SupporterBillingOfferProvider`/`SupporterBillingCache` signatures, empty user-initiated callback clearing `pendingLaunchedBasePlanId`, single-flight ack deduplication); `DeviceManager.java` binary compatibility with `ProFeatureManager.isProActive`; `0` `strings*.xml` edits.

---

## 5. Change-Request Impact Analysis (`REQ-PRO-064` / ASPICE `SUP.10`)
* **Affected Requirements & `SYS.2`/`SYS.3` Impact**: New `REQ-SET-*` / `TST-SET-*` in `docs/requirements/req_settings_profiles.md` and `docs/tests/tst_settings_profiles.md` (refining `REQ-SET-084.5`, `REQ-SET-085`, `REQ-SET-086.9`, `REQ-SET-088`, `REQ-SET-115`, `REQ-ARC-002`, `REQ-STB-038.4`). **`SYS.2`/`SYS.3` Impact**: None — SW-only internal concurrency/hydration/state fix; Play Billing product ID (`att_suppoerter_sub`) and PBL `9.1.0` boundary in `system_context.md` §3.4 remain unchanged.
* **Affected Architecture Elements**: `SensorQuotaReconciliationManager.kt`, `ProFeatureManager.kt`, `GarageLeagueDetector.kt`, `SupporterBillingClient.kt`, `MainActivityWithNavigation.kt`, `ATrainingTrackerApp.kt`, `TrackingTabsScreen.kt`, `DeviceListViewModel.kt` (no `docs/architecture/detailed_design/` core components modified).
* **Verification Impact & Test Surface**: Targeted JVM/Robolectric unit tests across `SensorQuotaReconciliationManagerTest`, `ProFeatureManagerTest`, `GarageLeagueDetectorTest`, `SupporterBillingClientTest`, `DeviceListViewModelQuotaTest`, `ControlTrackingViewModelQuotaTest`, `SupporterPurchaseProcessorTest`, `ExceptionHandlingHygieneTest`, and `ArchitectureConformanceContractTest`.
* **Risk Assessment & Invariants**: **HIGH (`tier-a`, `severity-critical`)** — paying-user sensor unpairing, Main-thread ANR/SQLite, coroutine cancellation/exception loss, and paid-tier downgrade to Bronze on slow settlement. Mitigated via hydration-first suspend contracts, explicit `ioDispatcher` injection, `rethrowIfCancellation()`/`runCatchingCancellable`, and Gate 3 pre-implementation audit.
