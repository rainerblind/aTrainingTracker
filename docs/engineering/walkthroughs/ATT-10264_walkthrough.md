# Stage 5 Walkthrough — ATT-10264: Morning HRV Concurrency, Wellness Merge, Backfill & Injured Chart Fixes

**Ticket**: [ATT-10264](https://atrainingtracker.atlassian.net/browse/ATT-10264) (`3 SP`, `Bug`, `severity-critical`, `tier-a`) | **Parent Epic**: [ATT-8119](https://atrainingtracker.atlassian.net/browse/ATT-8119) | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-27_02_Spät` (ID `609`) | **Branch**: `feature/ATT-10264` | **Gate 3**: `ATT-10987` (`PASS`)  
**Requirements**: `REQ-HRV-060` (`.1`–`.4`, `[Verified]`) | **Tests**: `TST-HRV-060` (`.1`–`.4`, `[Verified]`) | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-27

---

## 1. Summary of Implemented Changes & LoC Compliance (`REQ-PRO-129.2`)
* **G-04 Coroutine Cancellation & Retryable Carry-Over (`REQ-HRV-060.1`)**: Propagated `CancellationException` before broad `catch (e: Exception)` in `MorningHrvCheckViewModel.kt` (`1,245 / 1,275` LoC, `launchHealthConnectHrvImport`; preserved verified `onCleared()` `unbindFromBANALService()`) and `MorningHrvSleepCoordinator.kt` (`261 / 275` LoC, `launchInitialLoads` & `persistLastSleepTimesIfApplicable`). Moved `priorCarryOverLoading = false` into `finally` and latched `priorCarryOverLoaded = true` strictly on non-null success in `MorningHrvContextTagCoordinator.kt` (`380 / 395` LoC).
* **G-05 Lossless Merge, Physiological RR Bounds, Pure-JVM `O(1)` Causal Tracker & Resource-Only Errors (`REQ-HRV-060.2`)**:
  * `RrArtifactFilter.kt` (`620 / 620` LoC, `0` `android.*` imports): Pure-JVM frozen-prefix + bounded unsettled-tail `LiveCausalTracker` (`O(1)`/beat, bit-exact with `filterLiveCausal()`) + `MAX_GAP_EXPANSION_BEATS = 120` non-finite/huge RR guard.
  * `MorningHrvExtensionCoordinator.kt` (`298 / 335` LoC): Privately encapsulated `beatsLock`, `ArrayList<RrBeatEvent>`, `hasOpticalBeat`, and `LiveCausalTracker` with phase-guarded `uiState.update` and `errorMessage = null`.
  * `MorningHrvWellnessPersistenceHelper.kt` (`329 / 330` LoC): Preserved disabled `target.*` columns on in-place merges while keeping `REQ-HRV-055.2` `DURATION_SLIDER` bedtime/wake nulling when sleep is enabled; physiological RR/SDNN guards and `computeRestingHrBpm()` falling back strictly to physiological raw `beats`.
* **G-06 Non-Fabricating History Edit & First-Class Wellness `Injured` Tag (`REQ-HRV-060.3`, `.4`)**:
  * `MorningHrvHistoryEditDialog.kt` (`863 / 895` LoC): Per-dimension dirty flags, explicit untouched `resolveUpdatedSleepTimes`/`contextTags` guards, `remember(entry.id)` draft stability, verbatim non-canonical tag round-trip, and `LocalConfiguration.current.safePrimaryLocale()`. **Intentional UX Note (HRV-Only Picker Defaults)**: For HRV-only entries (`null` wellness columns), the edit sheet intentionally pre-populates Bedtime `23:00` / Wake `06:30`, Sleep Quality `3/5`, and Muscle Feel `5/5` as convenient picker starting positions for retroactive backfill; dirty-field tracking guarantees untouched dimensions stay `null` in SQLite on Save unless explicitly modified by the user.
  * `Color.kt` (`1,270 / 1,280`), `MorningWellnessTrendModel.kt` (`366 / 380`), `MorningWellnessTrendChart.kt` (`844 / 855`), `MorningWellnessTrendCard.kt` (`750 / 760`): `WellnessTagInjuredLight`/`Dark` tokens, `hasInjured` projection, distinct diagonal-bandage glyph + bounded 2×2 compact dots, and localized `morning_hrv_tag_injured` legend item (`0` new string keys; `9/9` locales reused).

---

## 2. Automated Verification (`128/128` Bounce 1/5 Targeted Re-Run + `164/164` Full Tier-1 & Contracts PASS, `:app:detekt` `0` Issues)
*Command*: `python3 tools/parallel_sprint_lock.py -- ./gradlew :app:detekt :app:testPlayDebugUnitTest --rerun --tests ...` (`0` failed, `0` skipped, **`0` `w:` Kotlin compiler warnings** across all modified main & test files).

| Suite | Result | Verified Scope (`TST-HRV-060.1`–`.4` & Contracts) |
| :--- | :---: | :--- |
| `RrArtifactFilterTest` | **11/11 PASS** | Pure-JVM `LiveCausalTracker` bit-exact parity (`1..180` beats, counterexample, `NaN`/`Infinity`/`1e12`, `reset()`) |
| `MorningHrvCheckViewModelTest` | **37/37 PASS** | `CancellationException` rethrow, `onCleared()` unbind, physiological RR/BPM/SDNN guards, resource-only errors (`errorMessage == null`) |
| `MorningHrvSleepViewModelTest` / `StructuredTags` | **20/20 PASS** | Sleep coordinator cancellation (`15/15`) & retryable carry-over latch (`5/5`) |
| `MorningHrvAutoSaveAndWellnessDecouplingTest` / `AdaptiveExtension` | **32/32 PASS** | Lossless disabled-column merge (`19/19`), encapsulated beat buffer & phase-guarded updates (`13/13`) |
| `MorningHrvHistoryEditDialogTest` (`createComposeRule`) | **13/13 PASS** | Non-fabricating HRV-only save, explicit backfill, `remember(entry.id)`, verbatim unknown tags, `safePrimaryLocale()`, EN + DE `360dp @ 130%` `Injured details` panel |
| `MorningWellnessTrendProjectorTest` / `UiTest` (`createComposeRule`) | **15/15 PASS** | `hasInjured` projection (`8/8`), `Injured` glyph/2×2 dots/legend across Light/AMOLED & `en`/`de`/`pl`/`es`/`fr` `360.dp @ 1.3x` (`7/7`) |
| `TranslationParity` / `ThemeColorCentralization` / `ArchitectureConformance` | **37/37 PASS** | 9/9 localization (`12/12`), centralized `TTColor` (`7/7`), architecture/LoC contracts (`18/18`) |
| `:app:detekt` & `verify_requirement_governance.py` | **PASS** | `0` Detekt findings; `100%` REQ/TST/SYSREQ parity |

---

## 3. Live `emulator-5554` & `Rule 8.5` Visual Inspection Evidence (5 PNGs)
* **Live Emulator (`emulator-5554`, `Pixel_8_Android_15`, `agent_emulator.py exec --ensure`)**: Installed `app-play-debug.apk`, cold-launched `com.atrainingtracker.debug/com.atrainingtracker.trainingtracker.activities.MainActivityWithNavigation` (`APP_PID=18473`), dismissed ANT+ dependency modal via `uiautomator dump`, navigated `Drawer` → `Fitness & Physiology` → `HRV & Readiness` → `Measure Morning HRV` → `Back` (`PID_FINAL=18473`, `CRASH_COUNT=0`, `ERR_COUNT=0`).
* **`Rule 8.5` 4-Point Visual Self-Inspection (`read_file`, all 5 PNGs verified `720px <= 720px` and `182–203 KB <= 250 KB`, distinct `md5sum`)**:
  * **History Edit Dialog (`en` Light + `de` `360dp @ 130%` Light)**: Scrolled cleanly so the entire `Injury details` / `Verletzungsdetails` panel (`Severity`/`Schweregrad`, all 10 `Body regions`/`Körperregionen` chips, and `Note (optional)`/`Notiz (optional)`) renders completely visible above the sticky `Cancel`/`Save` (`Abbrechen`/`Speichern`) footer with zero clipping, zero overlap, and zero mid-word wrapping (`Ruhetag`, `Fuß / Knöchel`, `Hüfte / Gesäß` intact).
  * **Morning Wellness Trend (`en` 7d Light, `de` 7d AMOLED, `pl` 28d Light)**: Distinct burnt-orange (`#C2410C` Light) / warm-peach (`#FDBA74` AMOLED) diagonal-bandage `Injured` glyph in 7d and bounded 2×2 compact dot grid in 28d; localized decimals (`7.5h`/`7,5h`) and legend items (`Injured`/`Verletzt`/`Kontuzja`) with zero overflow.

![Edit Morning Check — Injury Details Scrolled (EN Light)](img/ATT-10264_history_edit_dialog_en_light.png)
![Edit Morning Check — Verletzungsdetails Scrolled (DE 360dp @ 130% Light)](img/ATT-10264_history_edit_dialog_de_light.png)
![Morning Wellness 7d Injured (EN Light)](img/ATT-10264_wellness_injured_7d_light_en.png)
![Morning Wellness 7d Injured (DE AMOLED)](img/ATT-10264_wellness_injured_7d_amoled_de.png)
![Morning Wellness 28d Compact Injured (PL Light)](img/ATT-10264_wellness_injured_28d_light_pl.png)

---

## 4. Stage 6 Bounce 1/5 Healing Summary, Evidence Bundle & Handoff
* **Bounce 1/5 Findings Healed**: (1) Replaced `savedTagOnly.contextTags!!` in `MorningHrvHistoryEditDialogTest.kt:822-823` with `val tags = requireNotNull(savedTagOnly.contextTags)` — verified **0 `w:` Kotlin compiler warnings** across all modified files. (2) Re-captured scrolled `ATT-10264_history_edit_dialog_en_light.png` + added stress-locale `ATT-10264_history_edit_dialog_de_light.png` (`de`, `360dp @ 130%`), both showing the complete `Injury details`/`Verletzungsdetails` panel unclipped and verified via `read_file`. (3) Documented the intentional non-destructive default-picker UX for HRV-only entries in §1.
* **Living Docs & Evidence Bundle**: `REQ-HRV-060` (`DOC-REQ-PERIODS` `v1.0.146`) & `TST-HRV-060` (`DOC-TST-PERIODS` `v1.0.156`) `[Verified]`; SHA-256 bundle [`docs/engineering/test_evidence/tickets/ATT-10264/manifest.json`](../test_evidence/tickets/ATT-10264/manifest.json); `feature/ATT-10264` preserved intact for Stage 6 Pass 2 (`Final Review (Agent)`).
