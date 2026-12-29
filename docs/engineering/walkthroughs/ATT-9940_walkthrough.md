# Stage 5 Walkthrough: ATT-9940 - Harden TrackerService & WorkoutPostProcessingService FGS Promotion, START_NOT_STICKY Failure Handling, and Receiver/WakeLock Lifecycle

**Ticket**: [ATT-9940](https://atrainingtracker.atlassian.net/browse/ATT-9940) | **Parent Epic**: [ATT-235](https://atrainingtracker.atlassian.net/browse/ATT-235) (*Crash-Free Resilience*) | **Risk Tier**: `tier-a` (`3 SP`, `Bug`, `severity-major`)  
**Target Release**: `V5.0.0` | **Active Sprint**: `2026-11-30_03_Nacht` (Sprint 497) | **Branch**: `feature/ATT-9940` | **Author**: Lane 1 Author (`--as agent1`) | **Date**: 2026-12-01  
**Requirements & Tests**: `REQ-STB-036` (`.1`–`.4`, `[Verified]`) $\leftrightarrow$ `TST-STB-036` (`.1`–`.4`, `[Verified]`) | **Gate 3**: `ATT-9974` (`PASS`)  
**Machine Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-9940/`](../test_evidence/tickets/ATT-9940/manifest.json)

---

## 1. Summary of Changes
1. **New Helper `TrackerServiceLifecycleHelper.kt` (`118 / 120` LoC, `REQ-STB-036.1`, `REQ-STB-036.4`)**:
   - `buildFallbackTrackingNotification(context)`: builds a minimal ongoing fallback notification on `NOTIFICATION_CHANNEL__TRACKING_2` (safe `app_name` lookup fallback `"aTrainingTracker"`).
   - `resolveForegroundNotification(app, fallbackSupplier, tag)`: catches `RuntimeException` from `getSearchingAndTrackingNotification()` and falls back cleanly so `startForeground()` is always invoked.
   - `registerReceiversAtomically(context, receivers, filters, tag)` & `unregisterReceiversSafely(...)`: validates array sizes, rolls back partial registrations in reverse order via `LifecycleUtils.safeUnregisterReceiver(...)`, and keeps `TrackerService.java` strictly within monolith ceiling.
   - `acquireOrRefreshWakeLock(context, currentWakeLock, tag)`: configures `setReferenceCounted(false)` and bounded 24h `WAKE_LOCK_TIMEOUT_MS = 86_400_000L`.
2. **`TrackerService.java` (`3,202 / 3,220` LoC, `-15` LoC net, `REQ-STB-036.1`, `REQ-STB-036.4`)**:
   - `promoteForegroundForStart()` delegates to `resolveForegroundNotification()` + overridable `createFallbackForegroundNotification()` seam and handles `RuntimeException` (including `SecurityException`/`IllegalStateException`) with full abort cleanup; `onStartCommand()` returns `Service.START_NOT_STICKY` on both fatal startup-abort paths while retaining `Service.START_STICKY` on healthy starts.
   - `registerTransientReceivers()` / `unregisterTransientReceivers()` delegate to atomic rollback/safe helpers; `acquireWakeLock()` is `synchronized` (symmetric with `releaseWakeLock()`) with bounded 24h timeout; `mBanalConnection.onServiceConnected()` guards `mTrainingApplication != null` and `onCreate()` guards `getApplication() instanceof TrainingApplication`.
3. **`WorkoutPostProcessingService.kt` (`385 / 395` LoC, `REQ-STB-036.2`) & `WorkoutPostProcessingNotificationManager.kt` (`165 / 165` LoC, `REQ-STB-036.3`)**:
   - Moved `createNotificationManager()` and `buildProgressNotification(...)` inside `tryPromoteForeground()`'s `try/catch`; serialized `stopIfRunning()` `stopper` (`stopService`) strictly inside `synchronized(lifecycleLock)` (acyclic DAG `hostLock -> lifecycleLock -> stateLock`); added `onCreate()`/`handledStartCommand`/`ownedGeneration` generation-fenced `onDestroy()` cleanup + `PENDING_FGS_TTL_MS = 15_000L` monotonic clock TTL (`NANOS_PER_MILLISECOND`, zero `> 0L` gating bug).
   - Disambiguated `WorkoutPostProcessingNotificationManager(context)` secondary constructor with `context.applicationContext ?: context` fallback (`resolved = true` private constructor).
4. **SWE.3 Living Detailed Design (`REQ-PRO-114`)**: Updated `docs/architecture/detailed_design/tracker_service.md` (`v1.0.21`) documenting `TrackerServiceLifecycleHelper`, FGS fallback, `START_NOT_STICKY` abort contract, `hostLock -> lifecycleLock -> stateLock` DAG, and `3,202 / 3,220` LoC budget.

---

## 2. Verification Evidence (Tier-1 Targeted Scope + Live Emulator Smoke)
- **Tier-1 Targeted Suites (`14` suites, `146/146 PASS` at code SHA `2bbf0ee0`)**:
  - `TrackerServiceResilienceTest` (`10/10 PASS` incl. `TST-STB-036.1` & `TST-STB-036.4`), `WorkoutPostProcessingServiceTest` (`11/11 PASS` incl. `TST-STB-036.2`), `WorkoutPostProcessingNotificationManagerTest` (`4/4 PASS` incl. `TST-STB-036.3`), `WorkoutPostProcessingCoordinatorTest`, `TrackerServiceFGSTypeTest`, `TrackerServiceFinalizationTest`, `TrackerServiceResumeTest`, `TrackerServiceAsyncInitTest`, `TrackerServiceCrashRecoveryCharacterisationTest`, `TrackerServiceStateMachineCharacterisationTest`, `MeasuredNfrBenchmarkTest` (`TST-NFR-009` WakeLock), `InterfaceSignatureDriftContractTest`, `ArchitectureConformanceContractTest` (monolith ratchet), `DetailedDesignParityContractTest`.
- **Static Analysis & Governance**: `:app:pmdMain` (`0` issues), `:app:detekt` (`0` unbaselined issues; `app/detekt-baseline.xml` & `app/pmd-baseline.xml` untouched), `python3 tools/verify_requirement_governance.py` (`PASS`), `0` UI string changes (`Localization Parity: N/A`).
- **Live Emulator Verification (`Pixel_8_Android_15` / `emulator-5554`, `INSTALL_REQUIRED=true`)**:
  - Installed `feature/ATT-9940` (`2bbf0ee0`) via `:app:installDebug`; cold `am start -W` succeeded (`Status: ok`, `TotalTime: 6120 ms`); tapped `Start new` -> `Start Tracking`; `dumpsys activity services` confirmed `TrackerService` active FGS (`isForeground=true foregroundId=1 types=0x00000008 NOTIFICATION_CHANNEL__TRACKING_2`); `logcat -b crash -d` and `AndroidRuntime:E` / `TrackerService:E` / `WorkoutPostProcService:E` had `0` crashes/errors.
  - Inspected [`ATT-9940_emulator_smoke.png`](img/ATT-9940_emulator_smoke.png) via `read_file` (`Rule 8.5`): live active cockpit (`0:00:03`, `520 m`, FGS status-bar notification icon visible, clean rendering).

---

## 3. Acceptance Criteria Sign-Off Matrix
| AC / Spec | Verification Evidence | Verdict |
| :--- | :--- | :---: |
| `REQ-STB-036.1` / `TST-STB-036.1` | `TrackerServiceResilienceTest` (`testPromoteForeground_nullOrThrowingPrimaryUsesFallbackAndReturnsSticky_tstStb036_1`, `testRecreationWithoutBackgroundLocationStopsSelfAndReturnsNotSticky`, `testSecurityExceptionDuringStartForegroundCaughtGracefully`, `testIllegalStateExceptionDuringStartForegroundCaughtGracefully`) + `TrackerServiceAsyncInitTest` / `TrackerServiceCrashRecoveryCharacterisationTest` healthy `START_STICKY` | **MET** |
| `REQ-STB-036.2` / `TST-STB-036.2` | `WorkoutPostProcessingServiceTest` (`testTryPromoteForeground_throwingBuildNotificationCleansUpAndUnblocksNextStart_tstStb036_2`, `testStopIfRunning_serializesStopperUnderLifecycleLockAgainstConcurrentStart_tstStb036_2`, `testOnDestroy_clearsStrandedUnpromotedPendingWithoutClobberingNewerGeneration_tstStb036_2`, `testPendingFgsTtlExpiry_selfHealsDroppedStartIncludingZeroAndNegativeClock_tstStb036_2`) | **MET** |
| `REQ-STB-036.3` / `TST-STB-036.3` | `WorkoutPostProcessingNotificationManagerTest` (`testSecondaryConstructor_nullApplicationContextFallsBackToProvidedContext_tstStb036_3`) | **MET** |
| `REQ-STB-036.4` / `TST-STB-036.4` | `TrackerServiceResilienceTest` (`testRegisterTransientReceivers_partialFailureRollsBackInReverseOrderAndRetriesCleanly_tstStb036_4`, `testAcquireWakeLock_isSynchronizedUsesBoundedTimeoutAndNullAppAutoPauseSafe_tstStb036_4`) + `MeasuredNfrBenchmarkTest`, `InterfaceSignatureDriftContractTest`, `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`, `:app:pmdMain`, `:app:detekt` | **MET** |
