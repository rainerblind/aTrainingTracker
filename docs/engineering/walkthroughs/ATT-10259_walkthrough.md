# Stage 5 Walkthrough & Verification Evidence — ATT-10259: Launcher Icon Safety, App Shell Hardening & Off-Main UI I/O

**Ticket**: [ATT-10259](https://atrainingtracker.atlassian.net/browse/ATT-10259) (`3 SP`, `Bug`, `severity-critical`, `tier-a`) | **Epic**: `ATT-8119` | **Target Release**: `V5.0.0`  
**Gate 3 Subtask**: `ATT-10945` (`Erledigt` / `GATE_PASSED`) | **Branch**: `feature/ATT-10259` | **Date**: 2026-12-25  
**Living Docs**: `REQ-STB-056` (`.1`–`.5`, `req_process_stability_part3.md` `v1.0.127`) & `TST-STB-056` (`.1`–`.5`, `tst_process_stability_part2.md` `v1.0.251`) `[Verified]`  
**Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-10259/manifest.json`](../test_evidence/tickets/ATT-10259/manifest.json)

---

## 1. Summary of Implemented Changes (incl. Gate 3 `ATT-10945` Hardening Notes 1–6)
* **`G-04` (`LauncherIconManager.kt`, `271 <= 276` LoC)**: Preserved `ATT-10635` `componentMutationLock` + enable-before-disable ordering; narrowed all `catch (Throwable)` blocks (and replaced `runCatching` in `isProcessCurrentlyStarted()`) to `catch (e: Exception)` while re-throwing `CancellationException` in `applyLauncherIconLocked()`.
* **`G-05` (`ATrainingTrackerApp.kt` `1,276 <= 1,280`, `NavRoutes.kt` `279 <= 292`, `FirstJubileeCelebrationDialog.kt` `306 <= 312`, `PlayInAppReviewLauncher.kt` `81 <= 82`)**:
  * Replaced child `jubileeScope` and shadowed `proFeatureManager` with parent-scoped `persistFirstJubileeDismissal(scope, settingsDataStore)` using `withContext(NonCancellable)` + non-cancellation `Exception` guard (`Log.w`) across all 4 actions.
  * Extracted `launchPlayStorePackageSafely(context, packageName)` guarding both `market://` and fallback `https://` `startActivity` calls in `AntAlertDialogsOverlay`.
  * Added JVM-safe UTF-8 RFC 3986 `encodeQueryParam` (`URLEncoder.encode(...).replace("+", "%20")`) for `planId`, `promptReason`, and `tab`; mapped `SPORTING_JOURNEY -> R.id.drawer_periods` and `HRV_TEST -> R.id.drawer_training_zones` in `toDrawerItemId()`.
  * Guarded `isFinishing || isDestroyed` in `FirstJubileeActionHelper.launchInAppReviewOrStore` (prior to `BuildConfig.DEBUG`) and synchronously + asynchronously in `PlayInAppReviewLauncher.launch` (narrowing `catch (Throwable)` -> `Exception`).
* **`G-06` (`SensorDiagnosticShareSheet.kt` `261 <= 265`, `WorkoutHeader.kt` `1,116 <= 1,120`, `SportTypesComposeHelpers.kt` `67 <= 68`, `ManualClusterScreen.kt` `467 <= 472`, `WorkoutClusterHeatmapHeaderAndDashboard.kt` `776 <= 786`, 9× `strings_export.xml`)**:
  * Launched packaging with `CoroutineStart.UNDISPATCHED` + `executeDiagnosticBundleShare` `try/catch/finally` (`CancellationException` propagated), guarded `FileProvider.getUriForFile` & `startActivity(chooser)` in `shareDiagnosticBundle`, kept sheet open on failure, and added 3 localized error keys (`diagnostic_bundle_create_failed`, `diagnostic_bundle_create_failed_generic`, `diagnostic_bundle_share_failed`) across all 9 locales.
  * Offloaded `WorkoutHeader` sidecar checks (short-circuiting blank `fileBaseName`) and `rememberSportTypesList` (`merge(flowOf(Unit), sportTypesChanged).conflate()`) onto `Dispatchers.IO` via `produceState`, and hydrated `selectedSportName` via `LaunchedEffect(sportTypesList)` in `ManualClusterScreen` and `EditWorkoutClusterIdentityDialog`.

---

## 2. Verification Scope & Results (`Tier 1 Targeted — 75/75 PASS`)
Executed `:app:compileOpensourceDebugKotlin`, `:app:assemblePlayDebug`, and incremental `:app:testPlayDebugUnitTest --rerun` across 10 targeted suites (`0` failures, `0` errors, `0` skipped):

| Test Suite | Type | Tests | Linked `@Tst` | Result |
| :--- | :--- | ---: | :--- | :--- |
| `LauncherIconManagerTest` | Robolectric Unit | 15 | `TST-STB-056.1`, `TST-STB-055.*` | PASS |
| `AppShellAndNavRoutesHardeningTest` | Robolectric Unit | 4 | `TST-STB-056.2`, `TST-STB-056.3` | PASS |
| `NavRoutesZoneTest` | Plain JVM Unit | 5 | `TST-UI-337.3`, `TST-STB-056.3` | PASS |
| `PlayInAppReviewLauncherTest` | Play Unit | 5 | `TST-BLD-004.3`, `TST-STB-056.3` | PASS |
| `FirstJubileeCelebrationDialogTest` | JVM Contract/Unit | 10 | `TST-REV-003`, `TST-UI-2811.2` | PASS |
| `SensorDiagnosticShareSheetHardeningTest` | Robolectric Compose UI | 3 | `TST-STB-056.4` | PASS |
| `WorkoutHeaderSidecarOffMainTest` | Robolectric Compose UI | 2 | `TST-STB-056.5` | PASS |
| `SportTypesComposeHelpersTest` | Robolectric Compose UI | 3 | `TST-SET-134.3`, `TST-STB-056.5` | PASS |
| `TranslationParityTest` | 9-Locale Contract | 12 | `TST-STB-056.4` | PASS |
| `ArchitectureConformanceContractTest` | Architecture/LoC Contract | 16 | `TST-PRO-129.2` | PASS |

---

## 3. Live `emulator-5554` Smoke & `Rule 8.5` Visual Inspection
* Installed `app-play-debug.apk` on `emulator-5554` inside `tools/agent_emulator.py exec --ensure`, launched `MainActivityWithNavigation` (`LaunchState: COLD`, `Status: ok`), opened `ModalNavigationDrawer`, and verified `logcat -b crash -d` empty (`0` crashes/ANRs).
* Visually inspected both optimized screenshots (`<= 720px`, `<= 250 KB`, distinct MD5s) via `read_file` against the 4-point checklist (Orientation/Geometry, M3 Color/Surfaces, Typography/Zero Wrapping, Touch Ergonomics — all PASS):
  * ![App Shell Start Screen](img/ATT-10259_emulator_shell.png) (`720x1600`, `121.7 KB`, MD5 `087b29aad07514503d4bc151389cf731`)
  * ![Navigation Drawer Open](img/ATT-10259_emulator_drawer.png) (`720x1600`, `229.1 KB`, MD5 `fbf288b5272b8186aa8bc630203eca24`)
