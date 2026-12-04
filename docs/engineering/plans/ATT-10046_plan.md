# Stage 3: Implementation Plan - ATT-10046: Offline .hgt DEM Packs

**Ticket**: `ATT-10046` (`5 SP`, `Feature`, `tier-a`) | **Parent Epic**: `ATT-8171` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-04_02_Spät` | **Branch**: `feature/ATT-10046` (base `4fb5efd9`) | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-04  
**Requirement Mapping**: `REQ-MAP-080` (`REQ-MAP-080.1`–`.5`) | **Test Mapping**: `TST-MAP-080` (`TST-MAP-080.1`–`.5`)

---

## 1. Architecture, Binary Design & Machine-Checkable LoC Budgets (`SWE.2` / `SWE.3`)
* **Acyclic Layering (`ArchitectureConformanceContractTest`)**: Place `HgtDemReader.kt` and `OfflineDemStorage.kt` in `com.atrainingtracker.trainingtracker.elevation` (pure storage/binary layer with zero UI/DB imports). `banalservice.devices.AttFusedDemResolver`, `trainingtracker.routes.GpxRouteImporter`, and `trainingtracker.ui.map.offline.*` (plus downstream `ATT-10047` `MapsforgeOfflineTileProvider`) depend strictly downward on `trainingtracker.elevation.*`.
* **1-Hz Concurrency, FD & Security Invariants**:
  * `OfflineDemStorage`: `@Volatile` immutable `DemDirectoryIndex(dirPath, revision, tilesByName, dirLastModifiedMs)` + `MutableStateFlow<Long>` `revisionFlow` -> lock-free `O(1)` miss lookup on 1-Hz `AttFusedDemResolver` executor with zero `File.exists()` thrashing; flat canonical `dem/N48E009.hgt` layout directly compatible with Mapsforge 0.25.0 `DemFolderFS` (`ATT-10047`).
  * `HgtDemReader`: `RandomAccessFile(file, "r").use { ... }` reads strictly 2 adjacent rows (`<= 8` bytes total) -> `O(1)` time, `0` persistent FDs, `0` 25 MB heap allocation; `readElevationsBatch` groups indices by tile name (`1` open/close per covered tile).
  * SAF import: Zip-Slip basename + canonical path check, streaming byte cap `<= 25,934,402` B/entry (`SRTM1_FILE_SIZE_BYTES`), `<= 256` entries / `<= 1 GiB` per archive, exact byte-length validation (`2,884,802` or `25,934,402` B), `50 MiB` free-space margin, atomic `.tmp` + `fd.sync()` + rename.
* **SWE.2 & SWE.3 Living Docs (`REQ-PRO-114`)**: Update `docs/architecture.md` (register new elevation/UI classes) and `docs/architecture/detailed_design/fusion_ekf.md` (`AttFusedDemResolver` `.hgt`-first priority + LoC ceiling) in Stage 4 alongside code creation (`Rule 8.7`).

| Target Production File (`app/src/main/java/...`) | Current LoC | Target LoC Cap | Change Summary |
| :--- | :---: | :---: | :--- |
| `.../trainingtracker/elevation/HgtDemReader.kt` | NEW | <= 260 | SRTM3/SRTM1 tile naming (`floor` semantics), `O(1)` 4-corner `RandomAccessFile` bilinear reader, void `-32768` renormalization, tile-grouped batch lookup |
| `.../trainingtracker/elevation/OfflineDemStorage.kt` | NEW | <= 380 | Scoped `dem/` dir, `@Volatile` index + `revisionFlow`, hardened SAF `.hgt`/`.zip` atomic importer, `InstalledDemTile` metadata, safe single/all delete |
| `.../banalservice/devices/AttFusedDemResolver.kt` | 217 | <= 260 | Injectable `localHgtLookup` (`SDK_INT != 0` default), first-priority offline `.hgt` check in `resolveOnWorker()` with seamless DB/HTTP fallback |
| `.../trainingtracker/routes/GpxRouteImporter.kt` | 249 | <= 320 | Injectable `localHgtBatchLookup`, hybrid `.hgt`-first + missing-only Open-Meteo enrichment for both 2D GPX and 2D TCX routes |
| `.../trainingtracker/ui/map/offline/OfflineDemSection.kt` | NEW | <= 320 | M3 DEM `OutlinedCard` (`Icons.Default.Terrain`), SAF import CTA, tile rows, red `DestructiveConfirmButton` dialogs, Light/Dark/AMOLED `@Preview`s |
| `.../trainingtracker/ui/map/offline/OfflineMapsViewModel.kt` | 622 | <= 740 | `installedDemTiles`/`totalDemBytes`/`isImportingDem`/delete state, `importDemUris`, `requestDeleteDemTile`/`confirmDeleteDem`, DEM feedback events |
| `.../trainingtracker/ui/map/offline/OfflineMapsScreen.kt` | 1081 | <= 1160 | Mount `offlineDemSection(...)` in `LazyColumn` + `OpenMultipleDocuments` SAF launcher + DEM snackbar/dialog wiring (keeping `StorageAndControlsCard` clean) |

---

## 2. UI Consistency (`docs/design_guidelines.md`) & Upgrade-Path Behaviour (§5.6)
* **UI Consistency**: Uses `OutlinedCard` (`RoundedCornerShape(12.dp)`), `4/8/12/16.dp` spacing, `MaterialTheme.colorScheme.*` (zero inline `Color(0x...)`), `Icons.Default.Terrain`/`Icons.Default.UploadFile`/`Icons.Default.DeleteOutline`, single-line action buttons (`maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis`), `AppDialogActions.DestructiveConfirmButton` (`REQ-UI-2807`), and Light/Dark/AMOLED `@Preview`s. Zero `.map`/theme import buttons re-introduced (`ATT-10048`).
* **Upgrade-Path Behaviour**: Zero DB schema or preference migrations. Existing users start with `0` `.hgt` tiles and experience 100% identical `ElevationCache.db` / Open-Meteo behavior until they optionally import `.hgt`/`.zip` files via `Offline Maps`.

---

## 3. System Invariants & Preserved Contracts
1. Zero new runtime storage permissions (`getExternalFilesDir("dem")` / `filesDir/dem` + Android SAF only).
2. Uncovered coordinates and all-void cells fall back cleanly to `ElevationCache.db` -> Open-Meteo (`REQ-FIL-064.3`, `REQ-MAP-025`).
3. Embedded GPX/TCX altitudes remain untouched (`REQ-MAP-025`); `@JvmOverloads` preserved on `AttFusedDemResolver`, `GpxRouteImporter`, and `OfflineMapsViewModel` (`§3.5`); `SDK_INT == 0` plain-JVM isolation preserved (`§5.5`).
4. **Strict Code Lock (`Rule 4.1`)**: Zero `app/src/` edits in Stages 1–3; Stage 4 begins strictly after `check-gate <Gate3-Subtask>` exits `0`.

---

## 4. Atomic Stage 4 Implementation Sequence
* **Step 0 — Gate 3 Code Lock Verification (`Rule 4.1`)**: Run `python3 /home/rainer/AndroidStudioProjects/aTrainingTracker/tools/jira_util.py check-gate <IMPL_PLAN_SUBTASK_KEY>` and confirm `GATE_PASSED` (`exit 0`).
* **Step 1 — Implement `HgtDemReader.kt` & `OfflineDemStorage.kt` (`REQ-MAP-080.1`, `REQ-MAP-080.2`)**:
  * Build `HgtDemReader`: coordinate validation, `tileNameFor(lat, lon)` (`floor` semantics + `[-90,89]`/`[-180,179]` edge clamp), `HgtResolution` (`SRTM3 = 1201`, `SRTM1 = 3601`), `readElevation(file, lat, lon)` via `RandomAccessFile.use {}`, void `-32768` weight renormalization, and tile-grouped `readElevationsBatch`.
  * Build `OfflineDemStorage`: flat `dem/` directory resolver, strict filename/range validator, `@Volatile` directory index + `revisionFlow`, hardened `.hgt` & `.zip` streaming SAF importer (Zip-Slip, `<= 25,934,402` B/entry, `<= 256` entries, `<= 1 GiB` total, `50 MiB` headroom, atomic `.tmp` + `fd.sync()` + rename), `listInstalledTiles`, and containment-checked `deleteTile` / `deleteAllTiles`.
* **Step 2 — Integrate `AttFusedDemResolver.kt` & `GpxRouteImporter.kt` (`REQ-MAP-080.3`, `REQ-MAP-080.4`)**:
  * Wire `localHgtLookup` into `AttFusedDemResolver.resolveOnWorker()` as Priority 1 before `ElevationCache.db` / `ElevationService` (gating context default on `Build.VERSION.SDK_INT != 0`).
  * Wire `localHgtBatchLookup` into `GpxRouteImporter` for both 2D GPX and 2D TCX routes (`enrichParsedResultIfMissingElevation`), calling Open-Meteo strictly for missing indices and recomputing `elevationGain`.
* **Step 3 — Build `OfflineDemSection.kt`, Wire `OfflineMapsViewModel`/`OfflineMapsScreen` & 9-Locale Strings (`REQ-MAP-080.5`, `Rule 81`)**:
  * Create `OfflineDemSection.kt` (empty/populated/importing states, SAF import button, tile list, red `DestructiveConfirmButton` dialogs, Light/Dark/AMOLED `@Preview`s).
  * Wire `OfflineMapsViewModel` state/actions (`importDemUris`, delete single/all, `refresh()` loading `InstalledDemTile`s) and mount `offlineDemSection(...)` + `rememberLauncherForActivityResult(OpenMultipleDocuments())` in `OfflineMapsScreen.kt`.
  * Add all 18 `offline_dem_*` string keys across all 9 `values*/strings_offline_maps.xml` files.
* **Step 4 — Update SWE.2 & SWE.3 Living Docs (`REQ-PRO-114`, `Rule 8.7`)**: Register `HgtDemReader`, `OfflineDemStorage`, and `OfflineDemSection` in `docs/architecture.md`; update `AttFusedDemResolver` priority & LoC in `docs/architecture/detailed_design/fusion_ekf.md`.
* **Step 5 — Targeted Unit, Compose & Contract Tests (`TST-MAP-080.1`–`.5`, `Rule 7.5`)**:
  * Add `HgtDemReaderTest`, `OfflineDemStorageTest`, and extend `AttFusedDemResolverTest`, `GpxRouteImporterElevationTest`, `OfflineMapsScreenUiTest`, `OfflineMapRepositoryAndWorkerTest` with `@Tst("TST-MAP-080.1..5")`.
  * Run incremental Gradle (`--rerun`, never `--rerun-tasks`):
    `./gradlew :app:testDebugUnitTest --rerun --tests "com.atrainingtracker.trainingtracker.elevation.*" --tests "com.atrainingtracker.banalservice.devices.AttFusedDemResolverTest" --tests "com.atrainingtracker.trainingtracker.routes.GpxRouteImporter*" --tests "com.atrainingtracker.trainingtracker.ui.map.offline.*" --tests "*TranslationParityTest" --tests "*ThemeColorCentralizationAuditTest" --tests "*ArchitectureConformanceContractTest" --tests "*DetailedDesignParityContractTest" --tests "*AndroidViewModelReflectionContractTest" :app:detekt :app:assembleDebug`
* **Step 6 — Live `emulator-5554` Visual Verification (`Rule 7.6`, `Rule 8.5`) & Stage 5 Evidence**:
  * Deploy debug APK on `emulator-5554`, push a real synthetic `N48E009.hgt` into app-scoped `dem/`, open `Offline Maps` in `en` Light and `de` Dark, inspect screenshots via `read_file` (`CRASH_COUNT=0`), run `tools/auto_gate.py --ticket ATT-10046 --tier tier-a --write-bundle --advance-jira`, promote `REQ-MAP-080`/`TST-MAP-080` to `[Verified]`, and author `ATT-10046_walkthrough.md`.

---

## 5. Requirement-to-Step & Test Traceability Matrix
| Requirement | Plan Step(s) | Target File(s) | Test Case | Test Suite(s) |
| :--- | :---: | :--- | :---: | :--- |
| `REQ-MAP-080.1` | Steps 1, 5 | `HgtDemReader.kt` | `TST-MAP-080.1` | `HgtDemReaderTest` |
| `REQ-MAP-080.2` | Steps 1, 5 | `OfflineDemStorage.kt` | `TST-MAP-080.2` | `OfflineDemStorageTest` |
| `REQ-MAP-080.3` | Steps 2, 4, 5 | `AttFusedDemResolver.kt`, `fusion_ekf.md` | `TST-MAP-080.3` | `AttFusedDemResolverTest`, `DetailedDesignParityContractTest` |
| `REQ-MAP-080.4` | Steps 2, 5 | `GpxRouteImporter.kt` | `TST-MAP-080.4` | `GpxRouteImporterElevationTest` |
| `REQ-MAP-080.5` | Steps 3, 4, 5, 6 | `OfflineDemSection.kt`, `OfflineMapsScreen.kt`, `OfflineMapsViewModel.kt`, `strings_offline_maps.xml`, `architecture.md` | `TST-MAP-080.5` | `OfflineMapsScreenUiTest`, `OfflineMapRepositoryAndWorkerTest`, `TranslationParityTest`, `ThemeColorCentralizationAuditTest`, `ArchitectureConformanceContractTest`, Emulator |
