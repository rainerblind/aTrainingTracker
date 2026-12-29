# Stage 5 Verification Walkthrough: ATT-10635 — Task-Safe Launcher Alias Switching & Fresh-Install Permission Hardening

**Ticket**: [ATT-10635](https://atrainingtracker.atlassian.net/browse/ATT-10635) (`3 SP`, `Bug`, `severity-critical`, `tier-a`) | **Epic**: `ATT-235` | **Target Release**: `V5.0.0`  
**Gate 3 Plan**: `ATT-10809` (`Erledigt` / `GATE_PASSED`) | **Branch**: `feature/ATT-10635` | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-21  
**Requirements / Tests**: `REQ-STB-055` (`.1`, `.2`, `.3`, `.4.1`, `.4.2`) / `TST-STB-055` (`.1`–`.4`) `[Verified]` | **Localization**: `N/A — 0 string changes`

---

## 1. Summary of Changes (All 5 Defense-in-Depth Safeguards)
1. **Layer 1 & Layer 3 — `LauncherIconManager.kt` (`266 / 270` LoC)**:
   - Main-thread `onStop()` runs strictly lock-free in-memory guards (`AtomicBoolean` + 3-state `AtomicReference<ExternalNavState>`: `IDLE`, `ARMED_IN_FOREGROUND`, `PENDING_STOP`), zero Main-thread Binder IPC.
   - Off-main `ioDispatcher` `applyDesiredLauncherIconForBackgroundStop()` inside non-suspending `synchronized(componentMutationLock)` re-checks `!isAppInForeground`, `!isProcessCurrentlyStarted()`, `!isTracking`, `ExternalNavState.IDLE`, and `ActivityManager.appTasks` (`numActivities > 1` or foreign `topActivity.packageName`, fail-closed on real AM error, strict-MockK safe).
   - Evaluates `COMPONENT_ENABLED_STATE_DEFAULT` against flavor manifest defaults (`STANDARD` on Play, `OPEN_SOURCE` on Open Source) for `0` redundant IPC calls and strictly **enables target alias BEFORE disabling other enabled aliases** with `DONT_KILL_APP`.
2. **Layer 2 — External-Launch Suppression (`MainActivityWithNavigation.kt` `1,443/1,450`, `PermissionOnboardingSheet.kt` `391/398`, `DevicesTabbedScreen.kt` `855/862`, `ProcessExitReasonHelper.kt` `279/288`, `ControlTrackingScreen.kt` `751/778`, `BackgroundReliabilityPromptCard.kt` `585/585`)**:
   - Intercepts external `startActivity`/`startActivityForResult`/`startIntentSenderForResult` via `runGuardedExternalLaunch` (`try/finally` rollback on thrown launch); wires `notifyHostActivityPaused()` in `onPause()` and `notifyHostActivityResumed()` in `onResume()` strictly before `checkPreferences()` so chained `deliverResults()`/`onActivityResult()` launches preserve suppression across `onResume()`.
   - Explicit zero-context `notifyExternalNavigationLaunched()` hooks cover all `final Activity.requestPermissions` callers and 3-tier battery helpers (clearing suppression strictly when all 3 tiers fail).
3. **Layer 4 — Device-Local Permission State (`DeviceLocalPermissionPrefs.kt` `60/60`, `data_extraction_rules.xml` `35/36`, `full_backup_content.xml` `26/27`, `BackupManager.kt` `465/470`)**:
   - Moved `pref_has_requested_foreground_perms` into `device_local_permission_state.xml`, excluded from `<cloud-backup>`, `<device-transfer>`, `<full-backup-content>`, and `.attbackup` staging (`BackupManager`), shared across `ControlTrackingScreen` and `PostWorkoutReliabilityBannerHost`.
4. **Layer 5 — Safe Permission Detour UX (`ControlTrackingScreen.kt`, `BackgroundReliabilityPromptCard.kt`)**:
   - Delegated `ControlTrackingScreen` Settings launch to exception-guarded `openAppPermissionSettings(context)`.
   - Updated `PostWorkoutReliabilityBannerHost` to unwrap `ContextWrapper` via canonical `context.findActivity()` and invoke native runtime `ACCESS_FINE_LOCATION` first via `resolveReliabilityLocationAction(...)` before cascading to `ACCESS_BACKGROUND_LOCATION` or Settings fallback.

---

## 2. Acceptance Criteria & Verification Matrix
| AC | Requirement / Test | Verification Scope & Observed Result |
| :--- | :--- | :--- |
| **AC 1** | `REQ-STB-055.1` / `TST-STB-055.1` | `LauncherIconManagerTest` (`13/13`), `MainActivityLifecycleTest` (`25/25`): `0` PM calls when `appTasks` has `numActivities > 1` or foreign `topActivity`, zero Main-thread Binder IPC, chained `onActivityResult -> onResume -> onStop` suppression preserved, queued IO abort on foreground/`STARTED`/tracking. |
| **AC 2** | `REQ-STB-055.2` / `TST-STB-055.2` | `LauncherIconManagerTest`: `verifyOrder` proves `MainActivityPioneer` `ENABLED` strictly before `MainActivityStandard` `DISABLED` (`DONT_KILL_APP`); `0` IPC calls for Play & Open Source `COMPONENT_ENABLED_STATE_DEFAULT` matches; target-enable failure never disables active alias. |
| **AC 3** | `REQ-STB-055.3`, `.4.1`, `.4.2` / `TST-STB-055.3`, `.4` | `BackupRulesXmlValidationTest` (`5/5`), `BackupManagerCredentialExclusionTest` (`2/2`), `BackgroundReliabilityPromptTest` (`15/15` behavioral Compose UI), `ControlTrackingPermissionTest` (`14/14`): XML DOM & `.attbackup` exclude `device_local_permission_state.xml`; restored default pref ignored on Start; `PostWorkoutReliabilityBannerHost` requests runtime fine location first (`0` premature Settings launches), unwraps `ContextWrapper`, catches `ActivityNotFoundException`, and rolls back battery suppression only when all 3 tiers fail. |
| **AC 4** | `TST-STB-055.1`–`.4` | Tier-1 targeted run on rebased `feature/ATT-10635` (`499a8285`): **`103/103 PASS`** (`0` fail/err/skip) across 10 suites (`LauncherIconManagerTest` `13`, `MainActivityLifecycleTest` `25`, `BackupRulesXmlValidationTest` `5`, `BackupManagerCredentialExclusionTest` `2`, `BackgroundReliabilityPromptTest` `15`, `ControlTrackingPermissionTest` `14`, `ControlTrackingScreenBatteryTest` `5`, `PermissionOnboardingSheetContractTest` `4`, `DevicesTabbedPermissionContractTest` `4`, `ArchitectureConformanceContractTest` `16`). |

---

## 3. Emulator Smoke Verification, Evidence Links & Invariants
* **Live Emulator Verification (`emulator-5554`, `Pixel_8_Android_15`)**: Installed `:app:installPlayDebug`, executed fresh-install `pm clear com.atrainingtracker.debug`, launched `MainActivityWithNavigation` (`PID=7102`, `Task #1968`), detoured into `Settings.ACTION_APPLICATION_DETAILS_SETTINGS` (`com.android.settings/.spa.SpaActivity`) past the `onStop()` window, pressed Back cleanly back into `Task #1968` (`PID=7102` unchanged), tapped `Start Tracking` (`540, 1356`) to open `Permissions for Seamless Tracking` sheet cleanly, and verified `logcat -b crash` clean (`0` crashes). Inspected screenshots via `read_file`: `docs/engineering/walkthroughs/img/ATT-10635_emulator_permission_dialog.png` (`153 KB`) & `docs/engineering/walkthroughs/img/ATT-10635_emulator_after_detour.png` (`106 KB`).
* **Machine-Generated Evidence Bundle**: `docs/engineering/test_evidence/tickets/ATT-10635/manifest.json` (`junit_summary.json`: `523/523 PASS` across `80` dependent Android suites, `0` Detekt findings across `15` modified `.kt` files, `evidence_summary.json`, `2` optimized emulator screenshots, `4` SHA-256 hashed files via `tools/auto_gate.py --ticket ATT-10635 --tier tier-a --write-bundle --advance-jira` at commit `499a8285`).
* **Governance, LoC Budgets & Static Analysis**: `verify_requirement_governance.py` (`PASS`, `0` Q1–Q5 violations); `check_static_analysis_baselines.py --require-pmd --base-ref sprint/2026-12-21_01_Früh` (`PASS`: detekt `8168`, lint `128`, recycle `0`, pmd `60`); all `11/11` modified/new files strictly within Gate 3 ceilings (`MainActivityWithNavigation.kt` `1,443/1,450`, `LauncherIconManager.kt` `266/270`, `BackgroundReliabilityPromptCard.kt` `585/585`); `9` manifest `<activity-alias>` entries unchanged; `0` SQLite or UI string changes.
* **Branch Hygiene**: `feature/ATT-10635` preserved intact for independent Stage 6 Cold Review (`Final Review (Agent)`) prior to atomic `--merge-ticket`.
