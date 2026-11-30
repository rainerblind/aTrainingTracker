# Stage 5 Walkthrough: ATT-9893 - Non-Blocking Android 16 Cold Start, O(N) Bike Bell Synthesis & Sweep Timeout Detection

**Ticket**: [ATT-9893](https://atrainingtracker.atlassian.net/browse/ATT-9893) | **Parent Epic**: [ATT-235](https://atrainingtracker.atlassian.net/browse/ATT-235) (*No Crashes & App Stability*) | **Risk Tier**: `tier-a` (`3 SP`)  
**Target Release**: `V5.0.0` | **Active Sprint**: `2026-11-29_03_Nacht` | **Branch**: `feature/ATT-9893` | **Date**: 2026-11-30  
**Requirements & Tests**: `REQ-STB-033` (`.1`–`.4`) $\leftrightarrow$ `TST-STB-033` (`.1`–`.4`) (`[Verified]`)  
**Machine Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-9893/`](../test_evidence/tickets/ATT-9893/)

---

## 1. Implementation Summary & LoC Budget Compliance
| File | Final LoC | Budget | Summary of Changes |
| :--- | :---: | :---: | :--- |
| `audio/BikeBellAudioSynthesizer.kt` | `584` | `<= 590` | Added 7-param `addFiveModeStrikeToBuffer(..., taus: DoubleArray)` damped complex-phasor recurrence + 2-template wavetable superposition (`ROLL_TAIL_CUTOFF_SEC = 1.5`, `INTEGER_STRIDE_EPSILON = 1e-9`) & non-integer-stride fallback; preserved `calculateStrikeSample` / `calculateRollStrikeSample` (`1e-12` parity). |
| `ui/tracking/trackingtabs/TrackingTabsViewModel.kt` | `740` | `<= 740` | Replaced eager `<init>` bell construction with non-blocking `@Volatile` + `bellSynthesizerLock` lazy holder (construct & close late/duplicate instances outside lock, atomic `onCleared()` detach, `CoroutineStart.LAZY` error-contained async pre-warm on `showBikeBell == true`). |
| `activities/MainActivityWithNavigation.kt` | `1,244` | `<= 1,245` | Extracted `scheduleAsyncPlayServicesCheck()` into its own isolated `lifecycleScope.launch(ioDispatcher)` coroutine (`runCatching`, `Dispatchers.Main.immediate` + `!isFinishing && !isDestroyed` guard). |
| `TrainingApplication.java` | `1,987` | `<= 1,995` | Removed premature duplicate `SecureZipExtractor.purgeStaleStagingDirs(this)` before `RestoreJournalManager.recoverInterruptedRestoreIfNecessary(this)` (preserves `backup_rollback` & removes redundant startup syscalls). |
| `tools/run_multi_os_emulator_sweep.py` | `1,175` | `<= 1,195` | Added `resolve_post_boot_settle_seconds(sdk_int)` (`30.0s` API 36+ / `15.0s` `<36`) wired into `run_sweep()` and `"Status: timeout"` fail-fast in `run_ui_probe()`. |

---

## 2. Verification Results (Tier-1 Targeted Gradle, Python, Static & Live Emulator)
- **Tier-1 Targeted Unit / Robolectric / Compose / Contract Suites (`138/138 PASS`, `0` failed, `0` skipped)**:
  - `BikeBellAudioSynthesizerTest` (`14/14` — `TST-STB-033.1` 1-LSB fidelity at `48 kHz` & `44.1 kHz`, `< 0.01 LSB` 1.5s tail residual, `< 500 ms` JVM speed, `TST-PRO-137.3` `1e-12` parity)
  - `TrackingTabsViewModelTest` (`19/19` — `TST-STB-033.2` zero Frame-1 work, async pre-warm, on-demand ring, `onCleared()` race close, concurrent duplicate-close race, pre-warm failure containment)
  - `TrackingTabsViewModelLocationTest` (`14/14`), `TrackingTabsViewModelInteropTest` (`5/5`), `StopTrackingCoachmarkTest` (`9/9`)
  - `MainActivityLifecycleTest` (`19/19` — `TST-STB-033.3` isolated IO GMS check surviving DB backfill error, `SUCCESS` skip, non-`SUCCESS` dialog on main, destroyed skip)
  - `MainActivityIntentLifecycleTest` (`10/10`), `MainActivityGoogleDriveStartupRecoveryTest` (`3/3`), `PeriodsNavigationFilterTest` (`1/1`), `LegacyUiDecommissioningComposeTest` (`4/4`), `AntMissingAdapterDialogComposeTest` (`4/4`)
  - `BackupImportSecurityTest` (`15/15`), `FullRestoreValidationSecurityTest` (`8/8`), `ArchitectureConformanceContractTest` (`13/13`)
- **Python Unit Tests**: `python3 -m unittest tools/test_run_multi_os_emulator_sweep.py` $\rightarrow$ **`9/9 OK`** (`0.106 s`, covering `TST-STB-033.4` SDK-aware settle & `Status: timeout` fail-fast).
- **Static & Governance Gates**:
  - `./gradlew :app:pmdMain` $\rightarrow$ `BUILD SUCCESSFUL` (`0` new issues on `TrainingApplication.java`).
  - Diff-scoped Detekt audit (`BikeBellAudioSynthesizer.kt`, `TrackingTabsViewModel.kt`, `MainActivityWithNavigation.kt`) $\rightarrow$ `0` `LongParameterList`, `0` `MagicNumber`, `0` `LongMethod`, `0` `ReturnCount`, `0` new `MaxLineLength` findings.
  - `python3 tools/verify_requirement_governance.py` $\rightarrow$ `exit 0` (`1450` REQs / `1458` TSTs, 100% parity).
- **Live `emulator-5554` (`Pixel_8_Android_15`, API 35) Verification (`agent_emulator.py exec --ensure`)**:
  - Installed `feature/ATT-9893` debug APK (`./gradlew installDebug`), cleared stale cross-lane DB v17 state on `emulator-5554`, executed cold `am start -W`:
    - First post-clear cold start: `Status: ok`, `LaunchState: COLD`, `TotalTime: 7864 ms`, `WaitTime: 7870 ms` (`PerformTraversalsStart -> DrawStart = 2.62 s`, down from `22.62 s`).
    - Steady-state cold start: `Status: ok`, `LaunchState: COLD`, `TotalTime: 6731 ms`, `WaitTime: 6735 ms`, `0` `Davey!`, `0` ANRs, `0` crashes (`logcat -b crash -d` empty), foreground UI package strictly `com.atrainingtracker.debug`.
  - **Visual Screenshot Audit (`Rule 8.5`)**: Captured and inspected [`ATT-9893_cold_start.png`](img/ATT-9893_cold_start.png) via `read_file` — full Control tab rendered cleanly (`Start`/`default`/`Map`/`Laps`, `+ Pair Sensor`, `Start Tracking`, `run`/`bike`/`other`, `Select Route`) with zero clipping, zero mid-word wrapping, and zero splash-screen stall.

---

## 3. Handoff & Stage 6 Readiness
- `feature/ATT-9893` remains intact (NOT merged into `sprint/2026-11-29_03_Nacht`) for independent Stage 6 Cold Review (`Anthropic Claude Sonnet 5.5 High`).
- Evidence bundle archived under [`docs/engineering/test_evidence/tickets/ATT-9893/`](../test_evidence/tickets/ATT-9893/) via `tools/auto_gate.py --ticket ATT-9893 --tier tier-a --write-bundle --advance-jira`.
