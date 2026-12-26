# Stage 5: Verification Walkthrough - ATT-10269: SportingJourney Bitmap Lifecycle, Atomic Export, Localized Share Text & Cancellable SQLite Loading

**Ticket**: [ATT-10269](https://rainerblind.atlassian.net/browse/ATT-10269) (`3 SP`, `Bug`, `severity-critical`, `tier-a`) | **Parent Epic**: [ATT-8119](https://rainerblind.atlassian.net/browse/ATT-8119) | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-26_01_Früh` (ID `605`) | **Gate 3**: `ATT-10958` (`Erledigt` / `PASS`)  
**Requirements**: `REQ-SPT-010` (`.1`–`.3`, `[Verified]`) | **Tests**: `TST-SPT-014` (`.1`–`.3`, `[Verified]`)  
**Branch**: `feature/ATT-10269` | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-26

---

## 1. Delivered Changes (`ATT-10176` `G-03`..`G-05`)
* **Safe Bitmap Lifecycle, Bounded Ref-Counted Thumbnail Cache & Render Error Recovery (`REQ-SPT-010.1`)**:
  * `SportingJourneyShareSheet.kt` (`524` LoC `<= 540`): Added synchronized `PreviewBitmapHandle` (`tryPinForExport` / `releaseExportPin` / `dispose`) and `PreviewRenderState` (`Loading`, `Ready`, `Error`) with `DisposableEffect(activeHandle)` disposal, remembered `asImageBitmap()`, disabled theme switching during export, localized preview-error + Retry placeholder (`sporting_journey_card_preview_error`, `sporting_journey_card_preview_retry`) keeping *"Share as Text"* enabled, and `isImperial`/`locale` forwarding.
  * `SportingJourneyCardRenderer.kt` (`1,010` LoC `<= 1,035`): Assigned `.mutate()` before `setBounds(...)` in `drawTierEmblem`, recycled bitmap on draw failure or `!isActive` inside `withContext(Dispatchers.Default)`, delegated tier labels to `SportingJourneyShareHelper.resolveLocalizedTierLabel`, and removed all `catch (_: Throwable)`.
  * `SportingJourneyPhotoStrip.kt` (`378` LoC `<= 380`) & `SportingJourneyScreen.kt` (`798` LoC `<= 805`): Implemented 8 MiB reference-counted `SportingJourneyPhotoThumbnailCache` (`LruCache`, recycling strictly when `!inCache && activePins <= 0 && !isRecycled`), `ThumbnailPinHolder` + `DisposableEffect` unpinning, remembered `asImageBitmap()`, `CancellationException` propagation/orphan recycle in `decodeThumbnailCancellably`, and `clear()` on screen exit.
* **Atomic PNG Cache Export, Unit/Locale Forwarding & 9-Locale Share Text (`REQ-SPT-010.2`)**:
  * `SportingJourneyShareHelper.kt` (`367` LoC `<= 380`), `SportingJourneyModels.kt` (`223` LoC), `SportingJourneyHeroSection.kt` (`532` LoC), `DistanceFormatter.kt` (`204` LoC), `AltitudeFormatter.kt` (`117` LoC), and all 9 `values*/strings_sporting_journey.xml`: Switched `writePassportPngToCache` to same-directory temp file + atomic `Files.move(REPLACE_EXISTING, ATOMIC_MOVE)` with temp cleanup in `finally`; removed hardcoded English `SportingHorizon.label`; localized tier/horizon strings across all 9 locales (reusing `sporting_journey_tier_*` & `sporting_journey_horizon_all_time`, `" h"` active-time unit with zero `"h h"` fallback duplication); formatted distance/elevation via canonical `DistanceFormatter.formatWithPrecision` & `AltitudeFormatter.formatWholeWithUnits`.
* **ViewModel Loading-Trap Immunity & Cancellable Consolidated SQLite (`REQ-SPT-010.3`)**:
  * `SportingJourneyViewModel.kt` (`125` LoC `<= 130`): Snapshotted `(horizon, sportFilter)` pre-launch with monotonic `loadGeneration`, `CancellationException` rethrow, and `try/finally` clearing `isLoading` only for the active generation.
  * `SportingJourneyRepository.kt` (`1,196` LoC `<= 1,210`) & `SportingJourney{Badge,Chart,Insight,Spatial,Telemetry}Queries.kt`, `SportingJourneyBadgeCatalog.kt`: Replaced all `75` `catch (_: Throwable)` blocks (`0` remaining in `ui/sportingjourney/`) with `runRecoverableSql` / narrow catches rethrowing `CancellationException` & `Error`; added `ensureActive()` checkpoints; replaced `ActiveDevices` full-table scan with chunked (`<= 500`) SQL `WHERE workoutID IN (...)`; consolidated Hidden Gems (`Cadence+HR+Power`), `Chronotype` (`EarlyMorning+Winter`), `Temp Min+Max` (`w.timeStart DESC` tie-breaker), `Channel+Radar` (`veh_count/max_approach_mps` gated), `EF+Cardio` (`LEFT JOIN`, `ORDER BY w.timeStart ASC`), and shared `DISTINCT date(...)` across Streaks & Weekly Badge streaks.

---

## 2. Automated Verification & Static Gates
* **Targeted Unit, Robolectric Canvas/SQLite, Compose UI & Contract Tests**: **`190/190` PASS (`0` failed, `0` skipped across `25` suites)**:
  * All `com.atrainingtracker.trainingtracker.ui.sportingjourney.*` suites (incl. new `SportingJourneyPhotoStripTest` `1/1`, expanded `SportingJourneyShareSheetUiTest` `5/5`, `SportingJourneyCardRendererTest` `5/5`, `SportingJourneyShareDispatchTest` `5/5`, `SportingJourneyShareHelperTest` `5/5`, `SportingJourneyViewModelTest` `5/5`, `SportingJourneyRepositoryTest` `15/15`, `SportingJourneyTelemetryRepositoryTest`, `SportingJourneyInsightsRepositoryTest`, `SportingJourneyBrandIdentityTest`, `SportingJourneyLocalizationContractTest`) + `TranslationParityTest` (`12/12`, 9/9 locales) + `ArchitectureConformanceContractTest` (`17/17`).
  * *(Note: `ThemeColorCentralizationAuditTest` was also executed; all theme rules pass except unrelated pre-existing `verifyClimbSheetsDelegateToSharedHelper` in untouched `ClimbDetailSheet.kt`.)*
* **Static Analysis, Compiler Hygiene & LoC Budgets**:
  * `:app:detekt`: **PASS (`0` issues)**; Kotlin compiler warnings on modified production & test files: **`0`**.
  * `check_static_analysis_baselines.py --require-pmd --base-ref sprint/2026-12-26_01_Früh`: **PASS** (`detekt=7387`, `lint=128`, `Recycle=0`, `pmd=58`).
  * `check_loc_budgets("ATT-10269", "tier-a")`: **PASS (`26/26` file & Stage 3 plan budgets)**; `grep -rn "catch (_: Throwable)" app/src/main/java/.../ui/sportingjourney/`: **`0` hits**.
  * Evidence Bundle: `docs/engineering/test_evidence/tickets/ATT-10269/` (generated via `auto_gate.py --write-bundle`).

---

## 3. Visual Audit (`Rule 8.5`) & Live `emulator-5554` Verification
All `7` PNGs (`<= 720px` width, `<= 204 KB`) under `docs/engineering/test_evidence/tickets/ATT-10269/screenshots/` were inspected via `read_file`:
* **Compose UI Share Sheet (`01`–`05`)**: `01_share_sheet_light_ready.png` (`162 KB`), `02_share_sheet_dark_ready.png` (`176 KB`), `03_share_sheet_amoled_error.png` (`69 KB`, true black AMOLED + M3 `error` icon + centered Retry + disabled *Share Image* / enabled *Share as Text*), `04_share_sheet_de_130pct_error.png` (`89 KB`, *"Vorschau nicht verfügbar"* + single-line *"Erneut versuchen"* at `360.dp @ 130%`, zero overflow), `05_share_sheet_pl_130pct_error.png` (`114 KB`, *"Podgląd niedostępny"* + single-line *"Ponów"* at `360.dp @ 130%`, zero overflow).
* **Live `emulator-5554` (`Pixel_8_Android_15`, `06`–`07`)**: Installed `playDebug` APK, launched *My Sporting Journey* over **`3,106` real workouts (`46,171.5 km`, `566,882 m`, `130` route clusters)** (`06_live_emulator_sporting_journey.png`, `204 KB`), rapid-toggled `Cycling -> All` filters, opened *Share Athlete Passport* (`07_live_emulator_share_sheet.png`, `191 KB`, `13 / 14 Trophies`), toggled `Light -> Dark` card preview live, and verified `adb -s emulator-5554 logcat -b crash -d` = **`0` crashes/exceptions/ANRs**.
* **Stage 6 Bounce 1/5 Healing (`8bc912a2`)**:
  * Injected `ioDispatcher: CoroutineDispatcher = Dispatchers.IO` into `SampledPhotoThumbnail`, `acquireOrDecodeThumbnail`, and `decodeThumbnailCancellably` (`SportingJourneyPhotoStrip.kt`, `375 <= 380` LoC) and updated `SportingJourneyPhotoStripTest` to use `Dispatchers.Unconfined` + `AtomicInteger`/`AtomicReference` for 100% deterministic Compose lifecycle verification.
  * Extracted `launchPinnedPassportExport` (`SportingJourneyShareSheet.kt`, `528 <= 540` LoC) using `CoroutineStart.UNDISPATCHED` with `if (!isActive) return@launch` + `handle.tryPinForExport()` strictly inside the coroutine right before `try { ... } finally { handle.releaseExportPin() ... }`, eliminating any pre-dispatch or mid-export pin-leak window (verified via pre-cancelled and mid-export cancellation regressions in `SportingJourneyShareSheetUiTest`).
