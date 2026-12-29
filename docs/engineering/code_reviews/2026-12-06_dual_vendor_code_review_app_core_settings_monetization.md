# Weekly Dual-Vendor Code & Architecture Review: `app-core, settings & monetization` (`2026-KW50`)

**Document ID**: `DOC-REV-CODE-2026-12-06-ACSM`  
**Version**: `1.0.0`  
**Status**: Reviewed  
**Approver**: Pending PO Sign-Off  

- **Date**: `2026-12-06`
- **Governing Ticket**: [ATT-10179](https://rainerblind.atlassian.net/browse/ATT-10179) (*[Verbesserung] Dual-Vendor Gemini and Claude Code Review - app-core, settings & monetization (2026-KW50)*, Epic `ATT-232`, `tier-b`, `2 SP`)
- **Standard**: ASPICE 4.0 `SWE.2`, `SWE.3.BP4`, `SWE.4.BP2`, `SUP.1.BP1/BP3` | **Requirement**: `REQ-PRO-095`
- **Audited Subsystems**:
  - `app/src/main/java/com/atrainingtracker/database/` (**7 files, 633 LoC**) & `com/atrainingtracker/util/` (**3 files, 385 LoC**)
  - Root `com/atrainingtracker/trainingtracker/`: `MyHelper.java`, `MyPreferenceManager.kt`, `MyUnits.java`, `TrackingMode.kt`, `TrainingApplication.java` (**5 files, 2,956 LoC**)
  - `activities/` (**2 files, 1,515 LoC**), `settings/` (**12 files, 5,115 LoC**), `monetization/` (**7 files, 1,772 LoC**), `audio/` (**4 files, 2,034 LoC**), `batterysaver/` (**4 files, 501 LoC**), `notifications/` (**1 file, 117 LoC**), `security/` (**1 file, 429 LoC**), `helpers/` (**5 files, 1,283 LoC**), `trainingtracker/util/` (**6 files, 713 LoC**), `dialogs/` (**2 files, 399 LoC**), `fragments/` (**1 file, 35 LoC**), `views/` (**1 file, 84 LoC**)
  - **Total Production Audited**: **61 / 61 files (`17,971 LoC`)** + **91 / 91 direct unit test files (`18,619 LoC`)** + recent 20 commits (`80d9c316..91e85b63`)
- **Audited Commit SHA**: `cc44dc88` (`sprint/2026-12-06_03_Nacht`)
- **Gemini Model**: `Google Gemini 4 Neon (High)` (`gemini-4-neon-high`)
- **Claude Model**: `PENDING / EXTERNAL HANDOFF REQUIRED (Claude Opus 5.5 High probe 5ccb7bb6-680d-4482-8825-4b57fb832ccb stalled at step_index=0 despite 100% quota)`
- **Review Status**: **`PENDING / EXTERNAL HANDOFF REQUIRED`** (`Rule 3.5` / `ATT-8426` / `ATT-10095`)

---

## 1. Dual-Vendor Provenance & Claude Non-Simulation Protocol (`Rule 3.5` / `ATT-8426` / `ATT-10095`)

| Pass | Vendor | Model | Status | Verifiable Provenance |
| :--- | :--- | :--- | :--- | :--- |
| **Pass A (Blind Audit)** | Google | **Gemini 4 Neon High** (`gemini-4-neon-high`) | `COMPLETED` | Lane 2 Author (`--as agent1`), conversation `b1ff0b52-843a-4b79-a90e-c0e1a2cc4123`. Complete 100% file-by-file blind audit of all **61 / 61** production files (`17,971 LoC`) and automated + targeted inspection of all **91 / 91** direct unit test files (`18,619 LoC`), yielding **10** code-grounded findings (`G-01`..`G-10`: `4 Critical`, `6 Major`, `0 Minor`). |
| **Pass B (Independent Audit)** | Anthropic | **Claude Opus 5.5 High** (`claude-opus-5-5-high` / `MODEL_PLACEHOLDER_M402`) | **`PENDING / EXTERNAL HANDOFF REQUIRED`** | Coordinator spawned an independent blind Anthropic Claude Opus 5.5 High probe (`5ccb7bb6-680d-4482-8825-4b57fb832ccb`) at `2026-12-06T21:34:05Z` (`22:34 CET`) writing to `scratch/claude_review_ATT-10179.md`. Verified at `22:45 CET` (`>= 11 min` elapsed): transcript remained at `1` line (`step_index=0`, zero assistant steps, no output file created) despite `100%` weekly quota (sustained upstream Anthropic backend outage `RISK-011`). Per `Rule 3.5`, `ATT-8426`, and `ATT-10095`, **zero** Claude findings were simulated or fabricated, and status is truthfully recorded as **`PENDING / EXTERNAL HANDOFF REQUIRED`** (NOT `AUDITED_GEMINI_ONLY`, which is reserved strictly for verified `0%` Claude quota exhaustion). |

> **Severity Conflict Adjudication (`C49-10` / `ATT-10131`)**: Zero cross-vendor severity conflicts occurred because Pass B (Anthropic Claude) did not produce findings due to the sustained `RISK-011` upstream outage (`PENDING / EXTERNAL HANDOFF REQUIRED`). All 10 Gemini findings (`4 Critical`, `6 Major`, `0 Minor`) carry explicit impact/severity rationales below and will be cross-adjudicated once an external Claude pass is attached.

---

## 2. Audited Scope, Static Analysis Baselines & Test Evidence (`2026-KW50`)

### 2.1 Audited Production File Inventory (`61` Production Files, `17,971 LoC`)
- **`database/` (`7` files, `633 LoC`)**: `SqliteSchemaUtils.kt` (207), `TrackingSQLiteOpenHelper.kt` (161), `BaseDatabaseManager.kt` (131), `DatabaseExtensions.kt` (56), `SuppressCursorAudit.java` (34), `CursorProvider.java` (27), `DatabaseConstants.java` (17).
- **`util/` (`3` files, `385 LoC`)**: `CursorUtils.java` (151), `LifecycleUtils.kt` (139), `EnumUtils.kt` (95).
- **Root `trainingtracker/` (`5` files, `2,956 LoC`)**: `TrainingApplication.java` (2,006), `MyPreferenceManager.kt` (688), `MyHelper.java` (189), `MyUnits.java` (44), `TrackingMode.kt` (29).
- **`activities/` (`2` files, `1,515 LoC`)**: `MainActivityWithNavigation.kt` (1,307), `GpxImportActivity.kt` (208).
- **`settings/` (`12` files, `5,115 LoC`)**: `TuningPreferencesDataStore.kt` (2,191), `SettingsDataStore.kt` (1,496), `SettingsDataStoreJavaHelper.kt` (371), `TuningPreferencesDefaults.kt` (308), `TelemetryGraphColorPreferences.kt` (300), `SafeDataStoreResolver.kt` (107), `SensorSearchSettings.kt` (104), `ZoneProfileState.kt` (85), `RawSensorRetentionPolicy.kt` (40), `SleepInputMode.kt` (40), `ZoneDisplayOptions.kt` (40), `RadarTrafficOrientation.kt` (33).
- **`monetization/` (`7` files, `1,772 LoC`)**: `SupporterBillingClient.kt` (538), `GarageLeagueDetector.kt` (290), `SensorQuotaReconciliationManager.kt` (234), `SupporterPurchaseProcessor.kt` (220), `ProFeatureManager.kt` (199), `SupporterOfferSelector.kt` (188), `SupporterTier.kt` (103).
- **`audio/` (`4` files, `2,034 LoC`)**: `radar/RadarAlertManager.kt` (887), `BikeBellAudioSynthesizer.kt` (584), `radar/RadarAudioSynthesizer.kt` (444), `radar/RadarSpatialAudioMath.kt` (119).
- **`batterysaver/` (`4` files, `501 LoC`)**: `BatterySaverController.kt` (274), `BatterySaverStateMachine.kt` (111), `BatterySaverModel.kt` (80), `DisplayBrightnessMode.kt` (36).
- **`notifications/` (`1` file, `117 LoC`)**: `SensorBatteryNotificationManager.kt` (117).
- **`security/` (`1` file, `429 LoC`)**: `AuthCredentialsStore.kt` (429).
- **`helpers/` (`5` files, `1,283 LoC`)**: `PhotoTrackOverlayComposer.kt` (482), `ShareUtils.kt` (360), `ProcessExitReasonHelper.kt` (276), `WorkoutSnapshotLayoutCalculator.kt` (110), `StringUtils.kt` (55).
- **`trainingtracker/util/` (`6` files, `713 LoC`)**: `StreamSummaryCalculator.kt` (334), `SnapshotChunkedList.kt` (136), `EncodingUtils.kt` (108), `AppHttpClient.kt` (47), `LocaleNumberParser.kt` (45), `CoroutineSafety.kt` (43).
- **`dialogs/` (`2` files, `399 LoC`)**: `StartOrResumeDialog.kt` (282), `GPSDisabledAlertDialog.kt` (117).
- **`fragments/` (`1` file, `35 LoC`)**: `mapFragments/Roughness.java` (35).
- **`views/` (`1` file, `84 LoC`)**: `SensorArrayAdapter.java` (84).
- **Recent Delta Commits (`20` commits `80d9c316..91e85b63`)**: `ATT-10148` (`LocaleNumberParser`), `ATT-10154` (`CoroutineSafety`), `ATT-10013` (Running Dynamics colors), `ATT-6291` (`SupporterBillingClient` Play Billing flow), `ATT-10042` (HRV resting HR overlay), `ATT-9938` (launch/live low-battery warnings), `ATT-9911` (20m MMP parity), `ATT-9931` (Free Core 1-external-sensor quota), `ATT-9971` (`SleepInputMode`), `ATT-9895` (workout map pauses), `ATT-9893` (O(N) bike bell & async GMS), `ATT-9903` (Google Maps SDK async pre-warm).

### 2.2 Static Analysis Baselines, Safety Linters & KW49/KW50 Test Evidence
- **Automated Safety Linters (`tools/lint_*.py`, `check_secrets_hygiene.py`)**:
  - `lint_cursor_safety.py`: **PASS**
  - `lint_lifecycle_safety.py`: **PASS**
  - `lint_safe_enum.py`: **PASS**
  - `check_secrets_hygiene.py`: **PASS** (`13,112` tracked files clean)
- **Static Analysis Baselines (Exact Slice Counts — Lock-Considerate Baseline Audit)**:
  - **`app/detekt-baseline.xml`**: **504 / 8,168** entries (`6.2%`) across Kotlin files (`MaxLineLength`: 262, `MagicNumber`: 129, `TooGenericExceptionCaught`: 21, `ReturnCount`: 20, `CyclomaticComplexMethod`: 11, `LongMethod`: 10, `NestedBlockDepth`: 9, `SwallowedException`: 8, `UnusedParameter`: 8, `ProtectedMemberInFinalClass`: 6, `NewLineAtEndOfFile`: 5, `ComplexCondition`: 3, `MayBeConst`: 3, `DestructuringDeclarationWithTooManyEntries`: 2, `LargeClass`: 2). Top hotspots: `TuningPreferencesDataStore.kt` (207), `RadarAudioSynthesizer.kt` (39), `SettingsDataStore.kt` (38), `RadarAlertManager.kt` (33), `MainActivityWithNavigation.kt` (32), `PhotoTrackOverlayComposer.kt` (24), `ProcessExitReasonHelper.kt` (10), `ShareUtils.kt` (10), `SensorQuotaReconciliationManager.kt` (8), `GarageLeagueDetector.kt` (8), `MyPreferenceManager.kt` (8).
  - **`app/lint-baseline.xml`**: **0 / 128** entries in this slice.
  - **`app/pmd-baseline.xml`**: **3 / 62** entries in this slice (`TrainingApplication.java`: `EmptyCatchBlock#isAppInstalled`, `UnusedPrivateField#APPLICATION_NAME`; `SensorArrayAdapter.java`: `UnusedPrivateField#TAG`).
- **KW49 Global Test & Kover Baseline (`docs/engineering/test_evidence/weekly_2026_KW49.md` / `.json`, `2026-12-05`)**:
  - Global unit suite: **9,762 / 9,762 PASS** (`0` failures, `0` errors, `0` skipped); global Kover: **`89.34%` Line / `69.67%` Branch**.
  - **Kover Governance Blindspot (`G-10`)**: `security/`, `monetization/`, `settings/`, `audio/`, and `app-core` are omitted from `critical_packages` in `weekly_2026_KW49.json` (only `tracker`, `filters`, `devices`/`sensor` are gated).
- **Direct Slice Verification (`--verify-warm` Targeted Unit Tests on `sprint/2026-12-06_03_Nacht` at `cc44dc88`)**:
  - Targeted unit tests (`python3 tools/parallel_sprint_lock.py --verify-warm --ref sprint/2026-12-06_03_Nacht -- ./gradlew :app:testDebugUnitTest --rerun --tests ... --max-workers=2` across all 14 slice packages): **PASS — 90 suites, 592 / 592 tests passed** (`0` failures, `0` errors, `0` skipped; `BUILD SUCCESSFUL in 3m 8s`: `database` 3/15, `util` 3/33, root `trainingtracker` 5/39, `activities` 7/53, `settings` 33/176, `monetization` 7/62, `audio` 1/14, `audio.radar` 3/47, `batterysaver` 4/26, `notifications` 3/15, `security` 5/28, `helpers` 7/51, `trainingtracker.util` 7/25, `dialogs` 2/8).

---

## 3. Independent Vendor Findings Summary

### 3.1 Google Gemini Findings (`gemini-4-neon-high`) — **10 Findings (`4 Critical`, `6 Major`, `0 Minor`)**

#### `G-01` [Critical] — `SensorQuotaReconciliationManager` Cold-Start False-Positive Pro/Pioneer Sensor Unpairing & Main-Thread SQLite, plus `ProFeatureManager` / `GarageLeagueDetector` / `SupporterBillingClient` Concurrency & Pending-Tier Bugs
- **Files**: `monetization/SensorQuotaReconciliationManager.kt:52, :62, :75-91, :98-118`, `monetization/ProFeatureManager.kt:44-45, :57-76, :95-116`, `monetization/GarageLeagueDetector.kt:175-184, :208-266`, `monetization/SupporterBillingClient.kt:91, :378-391, :405, :440-471`, `monetization/SupporterPurchaseProcessor.kt:204-218`, `activities/MainActivityWithNavigation.kt:644-651`
- **Details**:
  1. `MainActivityWithNavigation.onResume()` (`:648`) calls `SensorQuotaReconciliationManager.checkDowngradeReconciliation()` synchronously on the Main thread before `ProFeatureManager.isProActive` (`initialValue = false`) hydrates from `SettingsDataStore`. Paying Pro/Pioneer athletes with `> 1` paired external BLE/ANT+ sensor receive a false-positive Free-tier downgrade prompt on cold start — and dismissing it (`dismissKeepExternalSensor()`) forcibly unpairs their extra sensors.
  2. `checkDowngradeReconciliation()` (`:79`) queries SQLite (`getPairedExternalDevices()`) synchronously on the Main thread; `confirmKeepExternalSensor()` (`:101`) and `dismissKeepExternalSensor()` (`:114`) invoke `reconcilePairedDevices(...)` on `Dispatchers.Main.immediate` (`:62`) with no `Dispatchers.IO` hop or `try/catch`; constructor (`:52`) performs an unsafe `context as Application` fallback cast.
  3. `ProFeatureManager.checkAndPersistPioneerEligibility()` (`:57-76`) executes SQLite queries on `Dispatchers.Default` and swallows `CancellationException` via `catch (e: Exception)`; `GarageLeagueDetector` (`:211, :249, :262`) swallows `CancellationException` & `Error` via `catch (_: Throwable)` and reads unhydrated `proFeatureManager.effectiveTier.value` (`:239`).
  4. `SupporterBillingClient` (`:91`) has no `CoroutineExceptionHandler` on `coroutineScope`; `readPersistedTierSafely`/`writePersistedTierSafely` (`:466-471`) use `runCatching` (swallowing `CancellationException`); `applyResolvedEntitlement` (`:405`) clears `pendingLaunchedBasePlanId` when `PENDING` is observed, causing settlement without `obfuscatedProfileId` to fall back to `SupporterTier.BRONZE` (`SupporterPurchaseProcessor.kt:217`).
- **Remediation**: `ATT-10212` (`Bug`, `tier-a`, `5 SP`, Epic `ATT-5910`; cross-ref `ATT-10139`).

#### `G-02` [Critical] — `AuthCredentialsStore` Unencrypted Plaintext OAuth Tokens, XML-Corrupting Line-Strip & `.xml.bak` Leak in `sanitizeStagedPreferencesDirectory()`, Non-Atomic Migration & `TrainingApplication` Plaintext Fallback
- **Files**: `security/AuthCredentialsStore.kt:84-86, :160-194, :201-237`, `TrainingApplication.java:809-826`
- **Details**:
  1. All OAuth credentials (`stravaToken`, `stravaRefreshToken`, `googleDriveAuthToken`, `sp_dropbox_credential`) are stored in plaintext XML (`auth_credentials_prefs.xml`) with zero Android Keystore / AES-GCM encryption.
  2. `sanitizeStagedPreferencesDirectory()` (`:160-194`) filters XML files line-by-line via `line.contains("name=\"$key\"")`. Multi-line credential elements leave orphaned closing XML tags, corrupting `shared_prefs/*.xml` so `SharedPreferencesImpl` fails parsing and wipes all user preferences on boot. Additionally, `f.extension == "xml"` (`:170`) skips `*.xml.bak` files, which Android auto-restores when `.xml` is missing/corrupt (leaking credentials back).
  3. `migrateLegacyCredentials()` (`:201-237`) calls `defaultPrefs.all` inside the per-key loop (`:218`) and uses async `.apply()` (`:231-232`) rather than ordered `.commit()` (risking token loss on mid-migration crash); `TrainingApplication.storeGoogleDriveCredential()` (`:819-825`) falls back to writing `SP_GOOGLE_DRIVE_AUTH_TOKEN` into default `SharedPreferences` when `cAppContext == null`.
- **Remediation**: `ATT-10213` (`Bug`, `tier-a`, `5 SP`, Epic `ATT-281`; cross-ref `ATT-10199`).

#### `G-03` [Critical] — `TrainingApplication` `isTracking()` True on `IDLE`, Unsynchronized `NotificationCompat.Builder.mActions` CME, Cold-Start Main-Thread I/O, Bare Uncaught Migration Thread & Missing Rule-75 Null Guards
- **Files**: `TrainingApplication.java:247, :325-336, :352-365, :418-439, :466-512, :573-640, :1001-1005, :1102-1104, :1129-1146, :1267-1285, :1432-1434, :1493-1575, :1596-1652, :1698-1710, :1764, :1945-1955`, `MyHelper.java:39-43`, `MyUnits.java:41-43`
- **Details**:
  1. `isTracking()` (`:1432`) returns `cTrackingMode != TrackingMode.READY`, erroneously returning **`true`** for `TrackingMode.IDLE` (`TrackingMode.kt:25`).
  2. `mTrackingAndSearchingNotificationBuilder` is mutated on the Main thread (`addActionsToNotificationBuilder` using `@SuppressLint("RestrictedApi")` `mActions.clear()` instead of public `clearActions()`) concurrently with `TrackerService` calling `updateTimeAndDistanceToNotification()` (`:1635-1652`), risking `ConcurrentModificationException` and unchecked API 33+ `SecurityException` on `notify()`.
  3. `onCreate()` (`:1493-1562`) runs synchronous `PreferenceManager.setDefaultValues` (x3), `AuthCredentialsStore.migrateLegacyCredentials`, `RestoreJournalManager.recoverInterruptedRestoreIfNecessary`, `StravaSecurityMigration`, and 4 `WorkManager.schedule` calls on the Main thread; `runWorkoutClusterMigration()` (`:1567`) spawns a bare `new Thread` with no `try/catch`; `trackLocation()` (`:426-439`) runs 4 synchronous SQLite queries.
  4. 20+ static getters/setters omit `cSharedPreferences != null` (`§5.5 Rule 75`) or `cAppContext != null` guards; `injectMockStravaAccount()` (`:1129`) lacks a `BuildConfig.DEBUG` guard; `onTerminate()` leaks `mPauseTrackingReceiver` & `mResumeFromPaused`; `mWorkoutID` is non-volatile and `trackingStopped()` emits `triggerEdit(mWorkoutID)` even when `-1`. `MyHelper.isOnline()` uses deprecated `NetworkInfo` without null checks; `MyUnits.toString()` dereferences static `cAppContext`.
- **Remediation**: `ATT-10214` (`Bug`, `tier-a`, `5 SP`, Epic `ATT-235`).

#### `G-04` [Critical] — `NumericalEncodingUtils` Truncated-Input `StringIndexOutOfBoundsException` & Signed-Shift Corruption, `StreamSummaryCalculator` Uncaught Polyline / Null-Island / `NaN` Bugs & `SqliteSchemaUtils` Unquoted `ALTER TABLE`
- **Files**: `trainingtracker/util/EncodingUtils.kt:39-62, :87-107`, `trainingtracker/util/StreamSummaryCalculator.kt:71-94, :141-174, :220-294`, `database/SqliteSchemaUtils.kt:124-154`, `database/TrackingSQLiteOpenHelper.kt:125-146`
- **Details**:
  1. `NumericalEncodingUtils.decodeDoubles()` (`:96-100`) lacks an `index < encoded.length` bounds check inside its `do/while` loop (throwing `StringIndexOutOfBoundsException` on any truncated stream) and lacks `shift >= 64` / `b < 0` validation. `encodeSingle()` (`:55-62`) uses signed `shr 5` instead of `ushr 5` (silently corrupting deltas whose zigzag bit-63 is set), and `encodeDoubles()` omits `.isFinite()` guards (`Infinity` permanently corrupts `lastValue`).
  2. `StreamSummaryCalculator.computeBoundsFromPolyline()` (`:93`) calls `PolyUtil.decode` without `try/catch`; `computeBounds()` (`:71-84`) omits `§5.9` Null-Island `(0.0, 0.0)` and finite guards; `computeAscentDescentMovingAverage()` (`:141-174`) lets a single `NaN`/`Infinity` sample permanently poison `windowSum`; `subsampleWithAltitudeInterpolation()` (`:233, :242, :249, :259`) checks `!isNaN()` instead of `isFinite()`.
  3. `SqliteSchemaUtils.addColumnIfNotExists()` (`:136`) interpolates raw unquoted `tableName` into `ALTER TABLE` instead of `formatTableIdentifierForPragma(tableName)` (crashing on hyphenated/digit-prefixed sample tables); `TrackingSQLiteOpenHelper` writes `cachedDb` outside `@Synchronized`, racing with `close()`.
- **Remediation**: `ATT-10215` (`Bug`, `tier-a`, `3 SP`, Epic `ATT-235`; cross-ref `ATT-10134`, `ATT-10136`).

#### `G-05` [Major] — `MainActivityWithNavigation` `ServiceConnection` & Listener Leaks, Swallowed `CancellationException` & Browser Crash, plus `GpxImportActivity` Config-Change Import Wipe & Compose-Body `Error` Side-Effect
- **Files**: `activities/MainActivityWithNavigation.kt:215, :401, :544, :620-622, :649, :668-677, :683-724, :787, :895-898, :1183-1204, :1280-1305`, `activities/GpxImportActivity.kt:57-80, :194-198`, `notifications/SensorBatteryNotificationManager.kt:62-70, :115`
- **Details**:
  1. `GpxImportActivity.onCreate()` (`:61-80`) re-dispatches `viewModel.handleIntent`/`startIndividualImport`/`promptSportType` unconditionally even when `savedInstanceState != null` (destroying edits/batch progress on rotation); `ImportState.Error` (`:194-198`) calls `Toast.makeText` + `finish()` directly inside composition instead of `LaunchedEffect`; lacks `enableEdgeToEdge()` and uses deprecated `getParcelableExtra`.
  2. `MainActivityWithNavigation` leaks `mBanalConnection` when destroyed before `onServiceConnected` (`mBanalServiceComm == null` skips `unbindService` at `:1197`); leaks `mConnectionStatusListeners` (no `unregister`, no `onDestroy()` `clear()`, non-snapshot iteration); swallows `CancellationException` at `:544, :649, :713`; runs unguarded `WorkoutRepository` SQLite coroutines (`:668, :1280, :1296`); crashes on `startActivity` privacy URL if no browser is installed (`:897`); runs synchronous Main-thread GMS/prefs calls in `onResume`/`onActivityResult`; uses raw `SelectedFragment.valueOf` (`:401`). `SensorBatteryNotificationManager` suppresses `MissingPermission` without catching `SecurityException` on `notify()`.
- **Remediation**: `ATT-10216` (`Bug`, `tier-a`, `5 SP`, Epic `ATT-235`).

#### `G-06` [Major] — `SettingsDataStore` Cold-Start Lazy Snapshot Race & `NaN` Writes, `TuningPreferencesDataStore` Missing `ALL_KEYS` Entry / `BoundedPref` `NaN` / Stale Direct `edit`s & Uncaught DataStore `IOException` Across All 3 Preference Stores
- **Files**: `settings/SettingsDataStore.kt:370-864, :461-469, :615-623, :698, :717, :1005-1011, :1357-1408`, `settings/TuningPreferencesDataStore.kt:310, :553-667, :989-1006, :1041, :1109-1117, :1261-2040`, `settings/SettingsDataStoreJavaHelper.kt:54-72, :293-335`, `settings/SafeDataStoreResolver.kt:99-107`, `MyPreferenceManager.kt:234-687`
- **Details**:
  1. `SettingsDataStore.snapshotStateFlow` (`:1005`) is `by lazy`, so DataStore is unsubscribed until the first sync call — causing first-frame cold-start reads (`getFtpSync`, `getZoneMaxSync`, `getAthleteWeightKgSync`) to return factory defaults.
  2. `TuningPreferencesDataStore.ALL_KEYS` (`:553-667`) omits `KEY_HRV_ARTIFACT_GATE_THRESHOLD_PERCENT` (`resetToDefaults()` never resets it), while including one-time onboarding/coachmark flags (`:605-607`); 20+ `update*` methods bypass `editAndSync` leaving `getTuningConfig()` stale; `editAndSync` `NonCancellable` finally reads raw `dataStore.data.first()`; `radarClosePassThresholdM`, `climbMinLengthMeters`, `climbMinGradientPercent` lack clamping.
  3. `BoundedPref.clamp`, `setAthleteWeightKg`, and `setWPrimeKj` allow `Float.NaN` to bypass `coerceIn` and persist `NaN`; 60+ public Flows across all 3 DataStore classes omit `.safeData(...)` (crashing collectors on `IOException`); `MyPreferenceManager.clear*FilterCriteria()` runs unguarded `appScope.launch`; `FallbackInMemoryPreferencesDataStore.updateData` is unsynchronized; `SettingsDataStoreJavaHelper` runs synchronous SQLite queries (`AthleteMetricsDatabaseManager`, violating `§2.5` & its non-blocking KDoc); raw `valueOf` at `SettingsDataStore:698/:717` and `TuningPreferencesDataStore:1113`.
- **Remediation**: `ATT-10217` (`Bug`, `tier-a`, `5 SP`, Epic `ATT-235`).

#### `G-07` [Major] — `RadarAlertManager` 350ms `restoreRunnable` Wiping `laneTrackStates`, `maxVol == 0` Crash, `previewSynthesizer` Activity Leak & `CancellationException` Swallowing, plus `AudioTrack` `STATE_UNINITIALIZED` Leaks & `NaN` Spatial Audio Crash
- **Files**: `audio/radar/RadarAlertManager.kt:163-165, :218-228, :275-281, :438-580, :795`, `audio/radar/RadarAudioSynthesizer.kt:261-267, :278-298, :347-367`, `audio/radar/RadarSpatialAudioMath.kt:69-101`, `audio/BikeBellAudioSynthesizer.kt:45, :456-477`
- **Details**:
  1. `RadarAlertManager.restoreRunnable` (`:279`) calls `laneTrackStates.clear()` 350ms after EVERY chime, wiping `hasTriggeredTick` / `lastTickTimestampMs` (defeating `LANE_CHANGE_COOLDOWN_MS = 3000ms`) and erasing active target lateral tracking.
  2. `boostSpeakerVolumeLocked()` (`:795`) calls `.coerceIn(1, maxVol)` (throws `IllegalArgumentException` if `maxVol == 0`); `playAudioPreview()` (`:164`) passes raw `context` (potentially an `Activity`) into static `previewSynthesizer` and skips audio focus/speaker boost when `activeInstance == null`; `init` config collector (`:224`) swallows `CancellationException`; `evaluateThreatAndLightLocked` holds `lock` across `AudioManager`/`Vibrator` IPC while Main-thread `restoreRunnable` contends for `lock`.
  3. Both `RadarAudioSynthesizer` (`:285-293`) and `BikeBellAudioSynthesizer` (`:464-472`) omit `AudioTrack.STATE_INITIALIZED` checks (leaking native handles & crashing on `play()`/`setLoopPoints()`); `RadarAudioSynthesizer` synthesizes 5 buffers + 5 tracks synchronously on the caller thread; `RadarSpatialAudioMath` omits `.isFinite()` guards (`NaN` crashes `PlaybackParams.pitch` / `setStereoVolume`).
- **Remediation**: `ATT-10218` (`Bug`, `tier-a`, `3 SP`, Epic `ATT-1286`).

#### `G-08` [Major] — `BatterySaverController` Stale `raw` Level Capture in `hysteresisJob` & `NaN` Slope Fallthrough, plus `ProcessExitReasonHelper` Main-Thread Composition IPC & Crash/ANR Misdiagnosis as `BATTERY_KILL`
- **Files**: `batterysaver/BatterySaverController.kt:126-157, :165-179, :235-257`, `batterysaver/BatterySaverStateMachine.kt:37-73`, `helpers/ProcessExitReasonHelper.kt:45, :68-162, :261-275`, `ui/tracking/trackingtabs/TrackingTabsScreen.kt:1197`, `ui/navigation/ATrainingTrackerApp.kt:1058`
- **Details**:
  1. `BatterySaverController.updateTelemetry()` (`:144-152`) captures the initial `raw` dimming level in `hysteresisJob` and ignores subsequent level changes while active (dimming to `FULL_DIM` even after entering Zone 3 `MEDIUM_DIM`); state fields lack thread safety; `BatterySaverStateMachine.evaluateRawLevel` omits `slope.isFinite()` (`NaN` falls through to `MEDIUM_DIM`).
  2. `ProcessExitReasonHelper.resolveKillReason()` is invoked synchronously inside Compose `remember { ... }` on the Main thread (`TrackingTabsScreen.kt:1197`, `ATrainingTrackerApp.kt:1058`), executing `ActivityManager`/`PowerManager` Binder IPC and `SharedPreferences` writes during composition; `queryHistoricalProcessExitReason()` maps `REASON_CRASH`/`REASON_ANR`/`REASON_FREEZER` to `GENERIC_UNFINISHED`, which `:115` overwrites to `BATTERY_KILL` whenever `!isIgnoringBattery` (blaming battery optimization after real app crashes); `sessionEvaluated` (`:45`) is non-volatile.
- **Remediation**: `ATT-10219` (`Bug`, `tier-b`, `3 SP`, Epic `ATT-235`).

#### `G-09` [Major] — `PhotoTrackOverlayComposer` Missing EXIF Orientation, Unrecycled Bitmaps, Unclipped Text & Hardcoded `"W"` Unit (`§1.1`), plus `ShareUtils` Hardcoded English `"Share with"`, Missing Intent Guard & Unbounded Cache Growth
- **Files**: `helpers/PhotoTrackOverlayComposer.kt:125-152, :298-306, :402-456, :472-481`, `helpers/ShareUtils.kt:92-112, :136-197, :201-205, :281-286, :335-360`
- **Details**:
  1. `PhotoTrackOverlayComposer.decodeSampledBitmap()` ignores `ExifInterface.TAG_ORIENTATION`, rotating portrait camera photos sideways when sharing.
  2. `ensureSoftwareBitmap()` copies, `fallbackLogo`/`scaledLogo`, and final composed bitmaps (~15–30 MB each) are never recycled after drawing/compression.
  3. `ShareUtils.saveAndShare()` (`:358`) hardcodes English `"Share with"` (violating 9-language localization parity), omits `FLAG_ACTIVITY_NEW_TASK` for non-Activity contexts and `try/catch (ActivityNotFoundException)`, and never cleans up stale `cacheDir/images/workout_photo_*.png` files.
  4. `PhotoTrackOverlayComposer.kt:440` formats power inline as `"${...} W"` (`§1.1`) and `drawText` (`:403, :413, :454-455`) never clips/ellipsizes long titles or German column headers.
- **Remediation**: `ATT-10220` (`Bug`, `tier-b`, `3 SP`, Epic `ATT-68`).

#### `G-10` [Major] — Monolith Complexity (`4` Files > 1.3k LoC), Dead Island Classes (`§1.12`), Upward Layer Inversions, Detekt/PMD Baseline Debt (`504` Detekt, `3` PMD) & Low `@Tst` / Kover Coverage Governance (`5/91` `@Tst`)
- **Files**: `TrainingApplication.java` (2,006 LoC), `settings/TuningPreferencesDataStore.kt` (2,191 LoC, 207 Detekt), `settings/SettingsDataStore.kt` (1,496 LoC, 38 Detekt), `activities/MainActivityWithNavigation.kt` (1,307 LoC, 32 Detekt, dead `mTrainingApplication` & `PreferenceFragmentCompat.OnPreferenceStartScreenCallback`), `MyPreferenceManager.kt` (14 `ui.*` imports), `views/SensorArrayAdapter.java` (dead island, 0 callers), `fragments/mapFragments/Roughness.java` (dead island, 0 callers), `helpers/PhotoTrackOverlayComposer.kt`, `helpers/ShareUtils.kt`, `MyHelper.java`, `audio/BikeBellAudioSynthesizer.kt`, `audio/radar/RadarAudioSynthesizer.kt`, `app/detekt-baseline.xml` (504/8,168), `app/pmd-baseline.xml` (3/62), `app/src/test/...` (`91` files)
- **Details**:
  1. 4 monoliths exceed 1,300 LoC and concentrate **504 / 8,168 (`6.2%`)** of repo-wide Detekt baseline debt and **3 / 62** PMD entries.
  2. Dead islands (`§1.12`): `SensorArrayAdapter.java` (0 callers), `Roughness.java` (0 callers), `MainActivityWithNavigation.mTrainingApplication` (unused), and `MainActivityWithNavigation.onPreferenceStartScreen` (0 `PreferenceFragmentCompat` subclasses in `app/src/main/`).
  3. Upward layer inversions (`MyPreferenceManager`, `TuningPreferencesDataStore`, `PhotoTrackOverlayComposer`, `ShareUtils` importing `ui.*`), `MyHelper.string2Double` duplicating `LocaleNumberParser`, and duplicate `EXTERNAL_DEVICE_TYPES` across both audio synthesizers.
  4. Test suite traceability & governance: only **5 / 91 (`5.5%`)** direct test files carry `@Tst(...)` method-level annotations; `BaseDatabaseManagerTest.kt` uses `Thread.sleep`; 11 test files use private reflection; and `security/`, `monetization/`, `settings/`, `audio/`, and `app-core` are omitted from KW49 Kover `critical_packages`.
- **Remediation**: `ATT-10221` (`Verbesserung`, `tier-b`, `5 SP`, Epic `ATT-6033`; cross-ref `ATT-10139`, `ATT-10140`).

### 3.2 Anthropic Claude Findings
- **Status**: **`PENDING / EXTERNAL HANDOFF REQUIRED`** — Independent Anthropic Claude Opus 5.5 High probe (`5ccb7bb6-680d-4482-8825-4b57fb832ccb`, `MODEL_PLACEHOLDER_M402`, launched `22:34 CET`) remained stalled at `step_index=0` after `>= 11 min` with zero assistant output despite `100%` weekly quota (`RISK-011`). Per `Rule 3.5` / `ATT-8426` / `ATT-10095`, zero Claude findings were simulated.

---

## 4. 100% Finding-to-Ticket Traceability Matrix (Zero Unmapped Findings)

All **10 / 10** findings (`4 Critical`, `6 Major`, `0 Minor`) are deduplicated against open Sprint/Backlog tickets and mapped **100%** to **10** Product Backlog tickets (`Rule 5.1`, `Relates`-linked to `ATT-10179`, canonical Fibonacci SP `<= 5 SP`, explicit `customfield_10206` risk tiers, `add_to_sprint=False`):

| Finding ID | Severity | Vendor | Adjudication (`C49-10`) | Remediation Ticket | Type | Tier | SP | Epic | Cross-Refs |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :---: | :--- | :--- |
| **`G-01`** | Critical | Gemini | Gemini-only (Pass B pending) | **`ATT-10212`** | Bug | `tier-a` | 5 | `ATT-5910` | `ATT-10139` |
| **`G-02`** | Critical | Gemini | Gemini-only (Pass B pending) | **`ATT-10213`** | Bug | `tier-a` | 5 | `ATT-281` | `ATT-10199` |
| **`G-03`** | Critical | Gemini | Gemini-only (Pass B pending) | **`ATT-10214`** | Bug | `tier-a` | 5 | `ATT-235` | — |
| **`G-04`** | Critical | Gemini | Gemini-only (Pass B pending) | **`ATT-10215`** | Bug | `tier-a` | 3 | `ATT-235` | `ATT-10134`, `ATT-10136` |
| **`G-05`** | Major | Gemini | Gemini-only (Pass B pending) | **`ATT-10216`** | Bug | `tier-a` | 5 | `ATT-235` | — |
| **`G-06`** | Major | Gemini | Gemini-only (Pass B pending) | **`ATT-10217`** | Bug | `tier-a` | 5 | `ATT-235` | — |
| **`G-07`** | Major | Gemini | Gemini-only (Pass B pending) | **`ATT-10218`** | Bug | `tier-a` | 3 | `ATT-1286` | — |
| **`G-08`** | Major | Gemini | Gemini-only (Pass B pending) | **`ATT-10219`** | Bug | `tier-b` | 3 | `ATT-235` | — |
| **`G-09`** | Major | Gemini | Gemini-only (Pass B pending) | **`ATT-10220`** | Bug | `tier-b` | 3 | `ATT-68` | — |
| **`G-10`** | Major | Gemini | Gemini-only (Pass B pending) | **`ATT-10221`** | Verbesserung | `tier-b` | 5 | `ATT-6033` | `ATT-10139`, `ATT-10140` |

**Unmapped Findings**: **0 / 10 (`100%` mapped)**.

---

## 5. Coverage Matrix Update
- Updated `app-core, settings & monetization` in `docs/engineering/code_reviews/coverage_matrix.md` (`v1.0.2` -> `v1.0.3`, `Status: Reviewed`) to `PENDING / EXTERNAL HANDOFF REQUIRED` (`2026-12-06`, SHA `cc44dc88`, `Gemini 4 Neon High`, `Claude Model: PENDING / EXTERNAL HANDOFF REQUIRED (Claude Opus 5.5 High probe 5ccb7bb6-680d-4482-8825-4b57fb832ccb stalled at step_index=0 despite 100% quota)`).

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.0` | 2026-12-06 | Lane 2 Author (`--as agent1`, Gemini 4 Neon High) | `ATT-10179` | Initial KW50 Code & Architecture Review for `app-core, settings & monetization` (`61` production files / `17,971 LoC`, `91` direct test files / `18,619 LoC`), `10` Gemini findings (`4 Critical`, `6 Major`) mapped 100% to `ATT-10212`..`ATT-10221`, and truthful `PENDING / EXTERNAL HANDOFF REQUIRED` provenance for sustained `RISK-011` Anthropic Claude outage (`5ccb7bb6-680d-4482-8825-4b57fb832ccb` stalled at `step_index=0` despite `100%` quota). |
