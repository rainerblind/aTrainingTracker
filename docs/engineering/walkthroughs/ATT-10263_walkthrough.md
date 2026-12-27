# Walkthrough: ATT-10263 — `HrvRampTestViewModel` & `HrvRampTestScreen` Concurrency, Physics, Leaks & UI Hardening

**Ticket**: `ATT-10263` (`tier-a`, `3 SP`, Bug, `severity-critical`, Epic `ATT-8119`, Target Release `V5.0.0`, Gate 3 `ATT-10986` PASSED)  
**Requirements / Tests**: `REQ-STB-059` (`.1`–`.4`) `[Verified]`, `REQ-TRK-072` (`.1`, `.4`) `[Verified]` / `TST-STB-059` (`.1`–`.4`) `[Verified]`, `TST-TRK-072` `[Verified]`  
**Branch**: `feature/ATT-10263` (rebased onto `sprint/2026-12-27_01_Früh` @ `5e0251b9`) | **Date**: 2026-12-27 | **Author**: Lane 2 Author (`agent1`)

---

## 1. Summary of Changes (`ATT-10177` Findings `G-01`–`G-03` + Stage 6 Bounce 1/5 Heals)
1. **Off-Main SQLite Tagging, Pure CAS Tick State Machine & Running Ramp Physics (`REQ-STB-059.1`)**:
   - Injected trailing `ioDispatcher: CoroutineDispatcher = Dispatchers.IO` into `HrvRampTestViewModel @JvmOverloads constructor(...)` (`§3.5`), serialized workout tagging via `taggingMutex` + monotonic `tagEpoch` + non-blocking periodic dedup + `viewModelScope.launch(ioDispatcher + NonCancellable)` terminal stop so tagging precedes `REQUEST_STOP_TRACKING` even on immediate `onCleared()`.
   - Extracted pure-JVM `HrvRampTestStateMachine.kt` (`0` Android imports, IEC 62304 Class B DSP segregation), refactored `processTick()` to an explicit pure `compareAndSet(prev, next)` loop, and added `rampSlopeKmhPerMin = 0.25` / `effectiveRampSlopePerMin()` (`+0.25 km/h/min` Running vs `+15.0 W/min` Cycling).
2. **Lifecycle Cleanup, Authentic `isSmoothed` Gating, Clean `cancelTest()`, Thread-Safe RR Buffer & Disconnect Clearing (`REQ-STB-059.2`, `.3`)**:
   - Cancelled `tuningJob` & non-terminal `periodicTaggingJob` in `onCleared()` (retaining `unbindFromBANALService()`, `TST-STB-054.1`); wired `detectSmoothedStream(...)` (`resolveHrvDeviceStatus(null)` + `HrvSignalQualityAnalyzer`, `>= 30` beats); replaced `CopyOnWriteArrayList` with `beatsLock`-synchronized bounded `ArrayDeque` (`<= 180`); hardened `cancelTest()` (stops tracking, bumps `tagEpoch`, clears buffer/tags, preserves `canStartTest` for `TST-CON-070.2`); cleared telemetry on disconnect; replaced raw `* 3.6` with canonical `MyHelper.mps2userUnit(it, MyUnits.METRIC)` + `currentSpeedMps`.
3. **Compose UI Consistency, Back Confirmation, Dedicated Finished Copy & Stage 6 Bounce 1/5 Heals (`REQ-STB-059.4`)**:
   - Extracted stateless `HrvRampTestContent`, `HrvRampTestActiveCard.kt`, and Light/Dark/AMOLED `HrvRampTestPreviews.kt`; added `BackHandler` + TopAppBar confirmation `AlertDialog` (`AppDialogActions.DestructiveConfirmButton`, `REQ-UI-2807`), dedicated `ProtocolFinishedCard` localized title/Done CTA (`+7` keys across all 9 `values*/strings_hrv.xml` files, zero CE/EU MDR/FDA/"medical-grade"/diagnostic wording), `>= 48.dp` buttons, and memoized `remember { SpeedFormatter() }`.
   - **Bounce 1/5 Heals (`4fd2b0f1`)**: (1) Replaced `Locale.getDefault()` in `ActivePacingGuidanceCard` with `LocalConfiguration.current.safePrimaryLocale()` (`0` `NonObservableLocale` lint findings; removed default `Locale.getDefault()` from `formatTimer`); (2) added sport-aware `hrv_test_con_ramp_running` across all 9 locales (zero `-11 W` on Running ramp); (3) added `de`/`pl` `StressLocaleComposeTestHelper` + `HrvRampTestScreenScreenshotTest`, fixing `360.dp` `SegmentedButton` ellipsis (`TextAutoSize.StepBased`), `ProtocolInfoCard` title/badge mid-word wrap (`Column`), `PacingActionButtons` ellipsis (full-width `Column`), Dark green-button contrast (`contentColor = Color.White`), and caller-scoped `AlertDialog` string resolution.

---

## 2. File LoC Budgets & Governance Hygiene (`REQ-PRO-129.2`)
| File (`ui/hrv/`) | Final LoC | Plan Cap | Notes |
| :--- | ---: | :--- | :--- |
| `HrvRampTestConfig.kt` | `120` | `<= 125 / 1,500` | `rampSlopeKmhPerMin`, `effectiveRampSlopePerMin()`, `currentSpeedMps` |
| `HrvRampTestStateMachine.kt` | `147` | `<= 1,500` | Pure-JVM (`0` `android.*` imports) tick/artifact/smoothed helpers |
| `HrvRampTestViewModel.kt` | `684` | `<= 690 / 1,500` | Off-Main `Mutex`/`tagEpoch`/`NonCancellable`, pure CAS, leaks, `isSmoothed`, `ArrayDeque` |
| `HrvRampTestScreen.kt` | `836` | `<= 1,180 / 1,500` | Stateless `HrvRampTestContent`, Back dialog, Finished card, `TextAutoSize` `SegmentedButton`s |
| `HrvRampTestActiveCard.kt` | `451` | `<= 1,500` | Active pacing card, `safePrimaryLocale()`, memoized `SpeedFormatter`, full-width `>= 48.dp` buttons |
| `HrvRampTestPreviews.kt` | `105` | `<= 1,500` | Light (`CONFIG`), Dark (Running Ramp), AMOLED (`FINISHED`) `@Preview`s |

Zero semicolon-packed Kotlin lines (`ATT-10656`); zero new compiler warnings; zero SQLite schema changes; `ANT-Android-SDKs` untouched (`160000` gitlink).

---

## 3. Tier-1 Verification Scope & Results
- **Tier-1 Targeted Unit, Compose UI, Stress-Locale, Screenshot, Localization & Contract Suites (`--rerun`, `72/72` PASS, `0` fail, `0` skip)**:
  - `HrvRampTestViewModelTest` (**`23/23` PASS**, `@Tst("TST-STB-059.1"`–`.3")`, `TST-TRK-072.*`, `TST-CON-070.2`, `TST-STB-054.1`)
  - `HrvRampTestScreenTest` (**`6/6` PASS**, string keys incl. `hrv_test_con_ramp_running` & config invariants)
  - `HrvRampTestScreenComposeTest` (**`7/7` PASS**, `createComposeRule()`, `@Tst("TST-STB-059.4")`: Back confirm Stay/Abort, CONFIG/FINISHED direct Back, Finished copy, `>= 48.dp` buttons, Imperial `mph` + fallback, sport-aware Running Con text & observable `LocalConfiguration` `de-DE` comma recomposition, `de`/`pl` `360.dp` `StressLocaleComposeTestHelper` zero-overflow across all 6 `SegmentedButton`s, active buttons, exit dialog, and Finished card)
  - `HrvRampTestScreenScreenshotTest` (**`4/4` PASS**, `@GraphicsMode(NATIVE)`, `GoldenScreenshotOutput`, `@Tst("TST-STB-059.4")`)
  - `TranslationParityTest` (**`12/12` PASS**, 9/9 locales), `ArchitectureConformanceContractTest` (**`18/18` PASS**), `GoldenScreenshotOutputContractTest` (**`2/2` PASS**)
- **Static Analysis & Governance**: `:app:detekt` **PASS (`0` issues)**; `0` `Locale.getDefault()` calls in `ui/hrv/HrvRampTest*.kt` (`LocalConfiguration.current.safePrimaryLocale()` + behavioral `de-DE` recomposition verified; full `:app:lintDebug` deferred to Tier-2 per `Rule 7.5`); `verify_requirement_governance.py` **PASS (`exit 0`)**.

---

## 4. Live `emulator-5554` Smoke, `Rule 8.5` Visual Inspection & Evidence Bundle
- **Live `emulator-5554` (`Pixel_8_Android_15`, `agent_emulator.py exec --ensure`)**: Installed patched `playDebug` APK, navigated live to Guided Threshold Test, verified Cycling Step & Running Ramp (sport-aware Con text without `-11 W`, below-the-fold `Sensor & Signal Status` + `Start Test`), clean exit (**`CRASH_LOG_LEN=0`**).
- **4-Point `Rule 8.5` Visual Inspection (`read_file`, all `<= 720px`, `<= 250 KB`, 6 distinct MD5s)**:
  - `docs/engineering/walkthroughs/img/ATT-10263_hrv_ramp_config.png` (`217 KB`, live emulator EN): Cycling 4-min Step `CONFIG` — crisp single-line `SegmentedButton`s, zero clipping.
  - `docs/engineering/walkthroughs/img/ATT-10263_hrv_ramp_running.png` (live emulator EN): Running + Continuous Ramp scrolled bottom — `+0.25 km/h per min`, sport-aware running Con text (zero `-11 W`), below-the-fold `Sensor & Signal Status` + `Start Test`.
  - `docs/engineering/walkthroughs/img/ATT-10263_active_running_en_de.png` (`190 KB`, Compose EN Light Imperial `mph` + DE Dark Metric `km/h`): Live speed (`6.5/7.1 mph`, `10,5/11,5 km/h`), observable DE decimal commas (`0,43`, `0,8%`), white-on-green `Thresholds Captured!`/`Schwellen erfasst!` banner, full-width `>= 48.dp` buttons with zero ellipsizing.
  - `docs/engineering/walkthroughs/img/ATT-10263_exit_dialog_de.png` (`45 KB`, Compose DE `360.dp`): `Aktiven Test abbrechen?`, `Fortsetzen`, red `AppDialogActions.DestructiveConfirmButton` `Test abbrechen` — zero wrapping.
  - `docs/engineering/walkthroughs/img/ATT-10263_finished_en_de.png` (`58 KB`, Compose EN Light + DE AMOLED `#000000`): Dedicated `Test Completed`/`Done` & `Test abgeschlossen`/`Fertig` (`>= 48.dp`).
  - `docs/engineering/walkthroughs/img/ATT-10263_config_running_de.png` (`171 KB`, Compose DE `360.dp`): Single-line `TextAutoSize` `SegmentedButton`s (`Kontinuierlicher Rampentest`), full-width `ProtocolInfoCard` title (zero mid-word break), sport-aware DE Running Con text, `Test starten`.
- **SHA-256 Evidence Bundle**: `docs/engineering/test_evidence/tickets/ATT-10263/manifest.json`.
