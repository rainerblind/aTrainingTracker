# Stage 2: Requirement & Test Specification - ATT-10046: Offline .hgt DEM Packs

**Ticket**: `ATT-10046` (`5 SP`, `Feature`, `tier-a`) | **Parent Epic**: `ATT-8171` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-04_02_Spät` | **Branch**: `feature/ATT-10046` (base `4fb5efd9`)  
**Requirement Mapping**: `REQ-MAP-080` (`REQ-MAP-080.1`–`.5`) | **Test Spec ID**: `TST-MAP-080` (`TST-MAP-080.1`–`.5`)  
**Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-04

---

## 1. Requirement Specification (`REQ-MAP-080`)

### 1.1 Attributes
* **Priority**: High | **Type**: Functional | **Verification Method**: Unit, Integration, On-Device Manual
* **System Requirement(s)**: `SYSREQ-TRK-004`, `SYSREQ-DEX-008`
* **Implementation**: `HgtDemReader.kt`, `OfflineDemStorage.kt`, `AttFusedDemResolver.kt`, `GpxRouteImporter.kt`, `OfflineDemSection.kt`, `OfflineMapsViewModel.kt`, `OfflineMapsScreen.kt`, `strings_offline_maps.xml`
* **Localization Parity**: All 9 locales (`values*/strings_offline_maps.xml`: `en`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`)

### 1.2 Normative Clauses
1. **Local SRTM3 / SRTM1 `.hgt` Binary Reader & `O(1)` Bilinear Interpolation (`REQ-MAP-080.1`)**:
   * `HgtDemReader` **SHALL** resolve 1°×1° tile filenames using south/west floor semantics (`latFloor = floor(lat).toInt().coerceIn(-90, 89)`, `lonFloor = floor(lon).toInt().coerceIn(-180, 179)` -> `N48E009.hgt`, `S01W001.hgt`, `S34W071.hgt`), rejecting non-finite or out-of-range coordinates (`lat !in -90.0..90.0 || lon !in -180.0..180.0`) with `null`.
   * `HgtDemReader` **SHALL** support exact **SRTM3** (`1201×1201 × 2 = 2,884,802` B) and **SRTM1/Sonny** (`3601×3601 × 2 = 25,934,402` B) big-endian signed `Int16` row-major north-to-south files (`row 0 = latFloor + 1`, `row N-1 = latFloor`), rejecting any other file length with `null`.
   * Single-point reads **MUST** use `RandomAccessFile(file, "r").use { ... }` reading at most 4 corners (`<= 8` bytes, zero full-tile heap buffer, zero persistent FDs). Void sentinel `-32768` (`Short.MIN_VALUE`) corners **SHALL** be excluded with remaining corner weights renormalized (arithmetic mean of valid corners if an exact grid node is void, `null` when all 4 corners are void); valid negative elevations (`-430 m`, `-1 m`) **MUST** be preserved.
   * Batch reads (`readElevationsBatch`) **SHALL** group point indices by tile name so each covered `.hgt` file is opened strictly once per batch and closed immediately.
2. **Scoped `dem/` Storage, Bounded Index Cache & Hardened SAF Import (`REQ-MAP-080.2`)**:
   * `OfflineDemStorage` **SHALL** store canonical uppercase `^[NS]\d{2}[EW]\d{3}\.hgt$` files (valid ranges `N00..N89`/`S01..S90`, `E000..E179`/`W001..W180`) in a flat Play-Store-compliant directory `getExternalFilesDir("dem")` (fallback `filesDir/dem`, zero runtime permissions, Mapsforge `DemFolderFS`-ready for `ATT-10047`), returning `null` safely on unmocked JVM test contexts (`Coding Standards §5.5`).
   * `OfflineDemStorage` **SHALL** maintain a thread-safe `@Volatile` directory index + `revisionFlow` so 1-Hz lookup misses execute in `O(1)` memory without repeated `File.exists()` syscalls, invalidating deterministically on import/delete.
   * SAF import (`.hgt` and `.hgt.zip`/`.zip`) **MUST** enforce Zip-Slip canonical containment (rejecting `..`, leading `/`/`\`, NUL), streaming per-entry byte cap `<= 25,934,402` B (aborting zip bombs immediately before EOF), archive caps (`<= 256` tiles, `<= 1 GiB` total), exact final size validation (`2,884,802` or `25,934,402` B), free-space margin (`50 MiB`), and atomic `.tmp` + `fd.sync()` + rename (deleting `.tmp` on failure), ignoring non-`.hgt` metadata entries (e.g., `readme.txt`, `__MACOSX/*`). Safe single/all deletion **MUST** verify canonical containment inside `dem/`.
3. **First-Priority Offline `.hgt` Anchoring in `AttFusedDemResolver` (`REQ-MAP-080.3`)**:
   * `AttFusedDemResolver` **SHALL** query local `.hgt` DEM first on its background single-thread executor (`0` disk/SQLite/network I/O on 50-Hz IMU or Main threads). On a finite `.hgt` hit, it **SHALL** emit immediately via `emitIfActive()` and return without querying `ElevationCache.db` or `ElevationService` (and without bloating `ElevationCache.db`).
   * On a miss, void tile, or I/O exception, `AttFusedDemResolver` **SHALL** fall back seamlessly to `ElevationCache.db` -> `ElevationService`, preserving `@Volatile isShutDown`, Null-Island/corrupt-zero guards, E5 dedup, and `Build.VERSION.SDK_INT == 0` plain-JVM isolation.
4. **Offline `.hgt` Batch Enrichment for 2D GPX & TCX Routes (`REQ-MAP-080.4`)**:
   * `GpxRouteImporter` **SHALL** enrich altitude-deficient 2D GPX and TCX routes using `HgtDemReader.readElevationsBatch` first, calling `ElevationService.getBatchElevationsAsync` (chunked `<= 100`) strictly for uncovered/void point indices and recalculating `RouteSummary.elevationGain`. Fully covered routes **SHALL** incur zero HTTP calls; routes with embedded non-zero altitudes **MUST** remain untouched (`REQ-MAP-025`).
5. **Material 3 DEM Management UI in `OfflineMapsScreen` & 9-Language Parity (`REQ-MAP-080.5`)**:
   * `OfflineDemSection.kt` mounted inside `OfflineMapsScreen` **SHALL** display installed `.hgt` tile count, total size, per-tile resolution (`SRTM1 (1″)` / `SRTM3 (3″)`) and delete action, a SAF `OpenMultipleDocuments` import CTA (`offline_dem_import_button`), importing indicator, `Delete all` action (`> 1` tile), and Material 3 destructive confirmation dialogs using `AppDialogActions.DestructiveConfirmButton` (`REQ-UI-2807`).
   * All 18 new `offline_dem_*` strings **SHALL** achieve 100% 9-locale parity in `values*/strings_offline_maps.xml` with indexed positional specifiers, zero inline emojis (`ATT-5400`), zero mid-word wrap at `360.dp @ 1.3x` (`de`/`pl`), and zero re-introduction of `ATT-10048` retired `.map`/theme import buttons.

---

## 2. Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Net-new `REQ-MAP-080`, complementing `REQ-MAP-025` (`GpxRouteImporter.kt`), `REQ-FIL-064.3` (`AttFusedDemResolver.kt`), and `REQ-MAP-072` (`OfflineMapsScreen.kt`).
2. **Historical Origin & Commit Trace**: `ATT-1502`, `ATT-9859`, `ATT-9957`, `ATT-8174`, `ATT-10048`.
3. **Root Reason for Existing Formulation**: Prior online DEM/cache paths lacked any local `.hgt` reader/storage; `ATT-10048` retired `.map`/theme manual import only.
4. **Preservation of Core Invariants**: Uncovered coordinates preserve 100% existing `ElevationCache.db` -> Open-Meteo behavior, `REQ-MAP-025` embedded-elevation preservation & `100`-point chunking, `ATT-10048` absent `.map`/theme import buttons, zero runtime storage permissions, and zero DB schema changes.

---

## 3. Acceptance Criteria (Given-When-Then)
* **AC-1 (Binary `.hgt` Precision & Edge Cases)**: *Given* synthetic SRTM3 (`2,884,802` B) and SRTM1 (`25,934,402` B) tiles across `N/S/E/W` quadrants (including `S01W001.hgt` for `(-0.5, -0.5)` and negative `-430 m` samples), *When* queried via `HgtDemReader`, *Then* bilinear interpolation matches exact analytical elevation (`<= 1e-6 m`), partial voids renormalize valid corners, all-void/non-finite/out-of-range/corrupt-size inputs return `null`, and batch lookup opens each tile once.
* **AC-2 (Hardened SAF Import & Storage)**: *Given* `.hgt` and `.hgt.zip`/`.zip` inputs containing valid tiles, `readme.txt`, `../evil.hgt` Zip-Slip, oversized zip-bomb streams, and wrong-size files, *When* imported via `OfflineDemStorage`, *Then* only valid tiles install atomically into `dem/`, malicious/invalid entries are rejected with zero leftover `.tmp` files, and `revisionFlow` increments.
* **AC-3 (`ATT Fused` Offline Priority & Fallback)**: *Given* `AttFusedDemResolver` with local `.hgt` coverage, *When* `resolveLocation(lat, lon)` executes, *Then* `.hgt` elevation emits immediately with `0` `ElevationCache.db` / `ElevationService` calls; when uncovered or void, fallback to `ElevationCache.db` -> `ElevationService` works unchanged and `shutDown()` suppresses callbacks.
* **AC-4 (GPX & TCX Route Enrichment)**: *Given* 2D GPX and 2D TCX routes, *When* imported via `GpxRouteImporter`, *Then* 100% `.hgt`-covered routes compute accurate `elevationGain` with `0` HTTP calls, partially covered routes query Open-Meteo strictly for missing indices, and routes with embedded altitude remain untouched.
* **AC-5 (Offline Maps UI & 9-Locale Parity)**: *Given* `OfflineMapsScreen`, *When* viewing empty/populated DEM states, importing via SAF, or deleting tiles, *Then* `OfflineDemSection` renders cleanly across Light/Dark/AMOLED and `de`/`pl` `360.dp @ 1.3x` with red `AppDialogActions.DestructiveConfirmButton` confirmation, `ATT-10048` `.map`/theme import buttons stay absent, and `TranslationParityTest` passes 9/9 locales.

---

## 4. Localization Inventory (`values*/strings_offline_maps.xml` — 18 New Keys, 9 Locales)
`offline_dem_section_title`, `offline_dem_empty_hint`, `offline_dem_summary_format` (`%1$d`, `%2$s`), `offline_dem_summary_single_format` (`%1$s`), `offline_dem_tile_meta_format` (`%1$s`, `%2$s`), `offline_dem_action_import`, `offline_dem_importing_status`, `offline_dem_action_delete_all`, `offline_dem_delete_dialog_title`, `offline_dem_delete_dialog_message` (`%1$s`, `%2$s`), `offline_dem_delete_all_dialog_title`, `offline_dem_delete_all_dialog_message` (`%1$d`, `%2$s`), `offline_dem_feedback_import_success_single`, `offline_dem_feedback_import_success_plural` (`%1$d`), `offline_dem_feedback_import_partial` (`%1$d`, `%2$d`), `offline_dem_feedback_import_invalid`, `offline_dem_feedback_import_no_space`, `offline_dem_feedback_delete_all_success` (`%1$d`) *(reusing existing `offline_maps_feedback_delete_success`, `offline_maps_action_delete`, `offline_maps_action_cancel`)*.

---

## 5. Test Specification & Traceability Matrix (`TST-MAP-080`)
| Test Case | Scope & Concrete Assertions | Target Test Suite(s) | Requirement | Status |
| :--- | :--- | :--- | :---: | :---: |
| `TST-MAP-080.1` | SRTM3/SRTM1 big-endian decoding, `N/S/E/W` floor (`-0.5 -> S01/W001`), `±90°/±180°` bounds, exact bilinear math, negative altitudes (`-430 m`), partial/all-void `-32768`, corrupt size, non-finite guards, single-open tile-grouped batch | `HgtDemReaderTest` | `REQ-MAP-080.1` | Planned |
| `TST-MAP-080.2` | Flat `dem/` scoped dir, regex & range validation (`S00`/`N90`/`W000`/`E180` rejected), `.hgt` + `.zip` multi-tile atomic import, Zip-Slip & zip-bomb abort (`>25,934,402` B / `>256` entries), free-space guard, `@Volatile` index & `revisionFlow`, safe single/all delete | `OfflineDemStorageTest` | `REQ-MAP-080.2` | Planned |
| `TST-MAP-080.3` | `AttFusedDemResolver`: `.hgt` hit emits directly (`0` DB/HTTP calls), miss/void/exception falls back to `ElevationCache.db` -> Open-Meteo, `shutDown()` suppression, `SDK_INT == 0` isolation | `AttFusedDemResolverTest` | `REQ-MAP-080.3` | Planned |
| `TST-MAP-080.4` | `GpxRouteImporter`: 2D GPX & 2D TCX full `.hgt` offline enrichment (`0` HTTP), partial `.hgt` + Open-Meteo missing-only chunking, embedded elevation preservation, offline 2D fallback | `GpxRouteImporterElevationTest` | `REQ-MAP-080.4` | Planned |
| `TST-MAP-080.5` | `OfflineDemSection` + `OfflineMapsScreenContent` Compose UI (empty, populated, importing, single/all delete confirmation with `DestructiveConfirmButton`, `de`/`pl` `360.dp @ 1.3x`, `ATT-10048` absence), `TranslationParityTest`, `ThemeColorCentralizationAuditTest`, `ArchitectureConformanceContractTest`, live `emulator-5554` Light/Dark/`de` screenshots | `OfflineMapsScreenUiTest`, `OfflineMapRepositoryAndWorkerTest`, `TranslationParityTest`, Governance Contracts | `REQ-MAP-080.5` | Planned |
