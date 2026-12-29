# Stage 5 Walkthrough — ATT-10046: Offline `.hgt` DEM Packs

- **Ticket**: `ATT-10046` (`tier-a`, `5 SP`, Epic `ATT-8171`, Target Release: `V5.0.0`, Sprint: `2026-12-04_02_Spät`)
- **Requirements / Tests**: `REQ-MAP-080` (`.1`–`.5`) `[Verified]` ↔ `TST-MAP-080` (`.1`–`.5`) `[Verified]` (`SYSREQ-TRK-004`, `SYSREQ-DEX-008`)
- **Gate 3**: `ATT-10069` (`Erledigt` / `GATE_PASSED`; all 4 advisories incorporated)
- **Evidence Bundle**: `docs/engineering/test_evidence/tickets/ATT-10046/`

## 1. Delivered Components & LoC Governance (`<= 1,500` LoC Cap)
| File | LoC | Summary |
| :--- | ---: | :--- |
| `app/src/main/java/com/atrainingtracker/trainingtracker/elevation/HgtDemReader.kt` | 260 | SRTM3 (`2,884,802` B) & SRTM1/Sonny (`25,934,402` B) big-endian `Int16` `O(1)` 4-corner reader (`RandomAccessFile.use {}`), south-west floor naming (`-0.5 -> S01/W001`), IEEE-754 clamped indices, void `-32768` renormalization (`weightSum > 1e-9`), tile-grouped `readElevationsBatch`. |
| `app/src/main/java/com/atrainingtracker/trainingtracker/elevation/OfflineDemStorage.kt` | 350 | Flat `getExternalFilesDir("dem")` (fallback `filesDir/dem`, Mapsforge 0.25.0 `DemFolderFS`-ready for `ATT-10047`), canonical tile validation, `@Volatile` directory index + `revisionFlow`, case-variant-safe containment-checked single/all delete. |
| `app/src/main/java/com/atrainingtracker/trainingtracker/elevation/OfflineDemImporter.kt` | 377 | Hardened SAF `.hgt`/`.hgt.zip`/`.zip` streaming importer: Zip-Slip & `__MACOSX/` filtering, `<= 25,934,402` B/entry & `<= 256` total scanned entries / `<= 1 GiB` caps with immediate no-`closeEntry()` zip-bomb abort, `50 MiB` free-space guard, atomic `.tmp` + `fd.sync()` + rename. |
| `app/src/main/java/com/atrainingtracker/banalservice/devices/AttFusedDemResolver.kt` | 246 | Priority-1 local `.hgt` lookup on background worker (`0` DB/HTTP I/O on hit), seamless `ElevationCache.db` -> `ElevationService` fallback, `SDK_INT == 0` JVM isolation preserved. |
| `app/src/main/java/com/atrainingtracker/trainingtracker/routes/GpxRouteImporter.kt` | 311 | Priority-1 local `.hgt` batch enrichment for 2D GPX & 2D TCX routes, hybrid missing-only Open-Meteo fallback (`<= 100` chunks), embedded altitudes untouched (`REQ-MAP-025`). |
| `app/src/main/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineDemSection.kt` | 317 | Virtualized `LazyListScope.offlineDemSection` (collapses `> 5` tiles behind toggle), SAF `OpenMultipleDocuments` CTA, red `AppDialogActions.DestructiveConfirmButton` dialogs (`REQ-UI-2807`), `@Preview`. |
| `OfflineMapsViewModel.kt` / `OfflineMapsScreen.kt` | 729 / 1154 | DEM state, `try/finally` import spinner guard, `availableStorageBytes` refresh after DEM import/delete; `ATT-10048` absent `.map`/theme import controls preserved. |
| `values*/strings_offline_maps.xml` (9 locales) | +20 keys | Full 9/9 localization parity (`en`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`), positional specifiers, zero inline emojis. |
| `docs/architecture.md` (`v1.0.88`) & `docs/architecture/detailed_design/fusion_ekf.md` (`v1.0.17`) | Synced | Rebased cleanly onto `sprint/2026-12-04_02_Spät` (`v1.0.87` `ATT-6291` preserved) + SWE.2/SWE.3 registration. |

## 2. Verification Results (Tier 1 Targeted + Contracts + Detekt + Bounce 1/5 Heal)
- **Stage 6 Bounce 1/5 Healed**: (1) `OfflineDemImporter` skips `zis.closeEntry()` on `Oversized`/`InsufficientSpace`/entry-cap abort and caps total `scannedEntries <= 256`; (2) `OfflineDemStorage` deletes all case variants (`n48e009.hgt` & `N48E009.hgt`) on case-sensitive filesystems; (3) `OfflineMapsViewModel` refreshes `availableStorageBytes` after DEM import/delete and wraps `importDemUris` in `try/finally`; (4) rebased onto `sprint/2026-12-04_02_Spät` (`e7604e49`, `docs/architecture.md` `v1.0.88`).
- **Targeted Re-Verification**: `./gradlew :app:testDebugUnitTest --rerun` across `elevation.*` (`HgtDemReaderTest` `5/5`, `OfflineDemStorageTest` `7/7`, `ElevationServiceTest` `7/7`), `AttFusedDemResolverTest` (`11/11`), `GpxRouteImporterElevationTest` (`10/10`), `OfflineMapsScreenUiTest` (`18/18` real `createComposeRule()`), `TranslationParityTest` (`12/12`), `ArchitectureConformanceContractTest` (`14/14`), `DetailedDesignParityContractTest` (`3/3`), `AndroidViewModelReflectionContractTest` (`2/2`) + `:app:detekt` (`0` findings) + `auto_gate.py` (`PASS`).

## 3. Live `emulator-5554` Visual Verification (`Rule 7.6`, `Rule 8.5`)
- Installed freshly built debug APK (`com.atrainingtracker.debug`), pushed synthetic valid SRTM3 `N47E011.hgt` & `N48E009.hgt` (`2,884,802` B each) into app-scoped `files/dem/`, navigated via deterministic `uiautomator dump` coordinates (`Settings -> Offline Maps`), verified `logcat -b crash` clean (`0` crashes), and inspected both PNGs via `read_file`:
  - English Light: [ATT-10046_dem_en_light.png](img/ATT-10046_dem_en_light.png) (`md5: ae1d83bbf17d5a290e4cecbd56815718`) — `Elevation Data (.hgt DEM)` `2`, `2 tiles · 5.5 MB`, full-width `Import .hgt / .zip`, red `Delete all`, virtualized tile cards (`SRTM3 (3") · 2.8 MB`), zero clipping/wrapping.
  - German Dark (stress locale): [ATT-10046_dem_de_dark.png](img/ATT-10046_dem_de_dark.png) (`md5: edec3e00874a91c7ef68366e728fbf31`) — `Höhendaten (.hgt DEM)` `2`, `2 Kacheln · 5,5 MB`, `.hgt / .zip importieren`, `Alle löschen`, crisp Dark contrast, zero mid-word wrapping or orphan breaks, `ATT-10048` retired `.map`/theme import buttons remain absent.

## 4. Branch & Gate Readiness
- All changes remain cleanly on `feature/ATT-10046` (unmerged; `sprint/2026-12-04_02_Spät` untouched until Stage 6 Cold Review PASS per `REQ-PRO-125`).
