# Stage 1: Problem Domain & Root Cause Analysis - ATT-10046: Offline .hgt DEM Packs

**Ticket**: `ATT-10046` (`5 SP`, `Feature`, `tier-a`) | **Parent Epic**: `ATT-8171` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-04_02_Spät` | **Branch**: `feature/ATT-10046` (base `4fb5efd9`) | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-04

---

## 1. Problem Domain, Gap Analysis & Codebase Audit
Endurance athletes riding in alpine dead zones or using a SIM-less handlebar smartphone currently have no unvisited-area offline elevation model:
* **`AttFusedDemResolver.kt` (`217` LoC)**: Resolves DEM reference anchors strictly from `ElevationCache.db` (`ElevationCacheDatabaseManager.kt`, seeded from previously visited routes/segments) and online Open-Meteo HTTP calls (`ElevationService.kt`, `250` LoC). Unvisited offline coordinates yield `null` (`ElevationResult.NetworkError`), depriving `AttFusedVerticalController` / `KinematicAltitudeSlopeEkf` of barometric drift anchoring.
* **`GpxRouteImporter.kt` (`249` LoC) & `TcxCourseParser.kt` (`245` LoC)**: Enriches altitude-deficient 2D GPX tracks strictly via chunked online Open-Meteo batches (`MAX_BATCH_SIZE = 100`). When offline, 2D routes import flat at `0.0 m` (`elevationGain = 0.0`). Moreover, `GpxRouteImporter.kt:83-87,151-156` returns `TcxCourseParser.parse(...)` directly without invoking `enrichElevations(...)` for 2D TCX courses.
* **Offline Maps Storage & UI (`OfflineMapStorage.kt` `228` LoC, `OfflineMapsViewModel.kt` `622` LoC, `OfflineMapsScreen.kt` `1,081` LoC)**: Manages scoped Mapsforge `.map` files in `getExternalFilesDir("maps")` with zero runtime permissions, but has no `.hgt` DEM storage, reader, or UI management section.

---

## 2. Independent Peer Review & Verification (4-Augen-Prinzip — Rules 69 & 70)
1. **Binary `.hgt` Format & Coordinate Edge Cases**:
   * Standard 1°×1° `.hgt` files use **south-west corner floor semantics**: `latFloor = floor(lat).toInt().coerceIn(-90, 89)`, `lonFloor = floor(lon).toInt().coerceIn(-180, 179)` — critically, `-0.5°` maps to `S01` / `W001`, **NOT** `S00` / `W000`, and boundary poles/antimeridian (`90.0°` / `180.0°`) clamp cleanly into `N89` row `0` / `E179` col `N-1`.
   * Exact grid sizes: **SRTM3** (`1201×1201 × 2 = 2,884,802` B) and **SRTM1/Sonny** (`3601×3601 × 2 = 25,934,402` B), big-endian signed `Int16`, row-major north-to-south (`row 0 = latFloor + 1`, `row N-1 = latFloor`). Using `RandomAccessFile(file, "r").use { ... }` to read strictly the 2 adjacent rows (`<= 8` bytes total) guarantees `O(1)` latency, zero 25 MB heap allocation on the 1-Hz loop, and zero persistent FD leaks.
   * Void sentinel `-32768` (`Short.MIN_VALUE`): exclude void corners and renormalize bilinear weights across remaining valid corners (falling back to arithmetic mean of valid corners if an exact grid node is void, and returning `null` if all 4 corners are void so callers fall back to `ElevationCache.db` / Open-Meteo). Valid negative elevations (e.g. `-430 m` Dead Sea / Netherlands `-5 m`) MUST be preserved (`0xFFFF = -1`).
2. **1-Hz Syscall Avoidance & Downstream `ATT-10047` Compatibility**:
   * Inspecting `mapsforge-map-0.25.0-sources.jar` (`DemFolderFS.java`, `HgtCache.java`) confirms Mapsforge expects flat `*.hgt` files matching `([ns])(\d{1,2})([ew])(\d{1,3})\.hgt`. Storing canonical uppercase tiles (`N48E009.hgt`) directly in flat `getExternalFilesDir("dem")` (fallback `filesDir/dem`) makes `OfflineDemStorage.getDemDirectory(context)` 100% ready for `ATT-10047` (`HillsRenderConfig` + `DemFolderFS`), while an immutable `@Volatile` directory index + `revisionFlow` eliminates repeated `File.exists()` syscalls on 1-Hz misses.
3. **Optional Regional DEM Download Catalog Audit**:
   * Unlike Mapsforge v5 (`download.mapsforge.org/maps/v5/`), no open HTTPS mirror serves worldwide `.hgt` tiles without auth/interstitials (Sonny 1" uses Google Drive interstitials; NASA SRTM requires Earthdata OAuth; ViewfinderPanoramas is cleartext HTTP violating `ManifestSecurityContractTest`; Copernicus S3 distributes GeoTIFF). Therefore, SAF multi-file `.hgt` & `.hgt.zip`/`.zip` import with Zip-Slip, zip-bomb (`<= 25,934,402` B/entry, `<= 256` entries, `<= 1 GiB`/archive), exact-size, free-space (`50 MiB` margin), and `.tmp -> rename` atomicity is the authentic, zero-server-cost, security-compliant path.
4. **TCX 2D Enrichment & `ATT-10048` UI Boundary**:
   * Wiring `GpxRouteImporter` to enrich both 2D GPX and 2D TCX courses via `.hgt` first (with Open-Meteo batch fallback strictly for uncovered points) closes the TCX gap while preserving embedded elevations (`REQ-MAP-025`).
   * `ATT-10048` (`REQ-MAP-072.3`) retired manual `.map` and `.zip/.xml` theme import controls (`offline_maps_import_button`, etc.). Keeping DEM import/storage in a dedicated `OfflineDemSection.kt` (`offline_dem_*` tags) preserves the decluttered Storage & Base Map card and keeps `OfflineMapsScreen.kt` well below `1,500` LoC.
5. **Deprecated Legacy Devices Audit (`Rule 68`)**: `AltitudeFromPositionDevice` and `AltitudeFromPressureDevice` were retired from `DeviceManager` in `ATT-9957` (`REQ-FIL-072`); `AttFusedDevice` -> `AttFusedDemResolver` is the sole active live DEM anchor path.

---

## 3. Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Net-new `REQ-MAP-080` (`REQ-MAP-080.1`–`.5`) complementing `REQ-MAP-025` (GPX DEM enrichment), `REQ-FIL-064.3` (`AttFusedDemResolver`), and `REQ-MAP-072` (`OfflineMapsScreen`). No existing requirement is weakened or relaxed.
2. **Historical Origin & Commit Trace**: `ATT-1502` (`REQ-MAP-025`), `ATT-9859` / `ATT-9957` (`AttFusedDemResolver`), `ATT-8174` / `ATT-10048` (`OfflineMapsScreen`).
3. **Root Reason for Existing Formulation**: Previous implementations relied exclusively on online Open-Meteo lookups and SQLite `ElevationCache.db` because no local `.hgt` storage or reader existed.
4. **Preservation of Core Invariants**: When no `.hgt` tile covers `(lat, lon)` (or all 4 corners are void), `AttFusedDemResolver` (`ElevationCache.db` -> Open-Meteo, Null-Island/corrupt-zero guards, `@Volatile isShutDown`, `SDK_INT == 0` isolation) and `GpxRouteImporter` (embedded altitude preservation, `MAX_BATCH_SIZE = 100`, circuit-breaker/offline resilience) behave 100% identically; `ATT-10048` retired `.map`/theme import controls stay absent.

---

## 4. Scope Bounding & Complexity Assessment (`ATT-1250`, `REQ-PRO-029`)
* **In Scope (`5 SP`, `tier-a` — cohesive local DEM subsystem, no split needed)**: `HgtDemReader.kt`, `OfflineDemStorage.kt`, `AttFusedDemResolver.kt` first-priority `.hgt` integration, `GpxRouteImporter.kt` GPX/TCX hybrid `.hgt` + Open-Meteo enrichment, `OfflineDemSection.kt` + `OfflineMapsViewModel.kt`/`OfflineMapsScreen.kt` SAF import/list/delete UI, 9-locale strings, SWE.2/SWE.3 docs, and unit/Compose/emulator verification.
* **Out of Scope**: Mapsforge `HillsRenderConfig` 3D hillshading (`ATT-10047`), external `.hgt` mirror downloads, deprecated `AltitudeFromPositionDevice`/`AltitudeFromPressureDevice`, SQLite schema migrations.

---

## Change-Request Impact Analysis
* **Affected Requirements**: Adds `REQ-MAP-080` (`.1`–`.5`) and `TST-MAP-080` (`.1`–`.5`) in `req_maps_navigation.md` / `tst_maps_navigation.md` tracing to `SYSREQ-TRK-004` & `SYSREQ-DEX-008`. **SYS.2/SYS.3 Impact (`REQ-PRO-131.4`)**: Zero new external sensors, RF protocols, FGS types, runtime permissions, or cloud REST APIs; strictly local app-scoped file I/O + SAF `OpenMultipleDocuments`.
* **Affected Architecture Elements**: New `HgtDemReader.kt` & `OfflineDemStorage.kt` (`trainingtracker/elevation/`), new `OfflineDemSection.kt` (`ui/map/offline/`), edits to `AttFusedDemResolver.kt`, `GpxRouteImporter.kt`, `OfflineMapsViewModel.kt`, `OfflineMapsScreen.kt`, `values*/strings_offline_maps.xml`, plus SWE.2 `docs/architecture.md` and SWE.3 `docs/architecture/detailed_design/fusion_ekf.md` (`REQ-PRO-114`) in Stage 4.
* **Verification Impact & Test Surface**: New pure-JVM `HgtDemReaderTest` & `OfflineDemStorageTest`, extended `AttFusedDemResolverTest`, `GpxRouteImporterElevationTest`, `OfflineMapsScreenUiTest`, `TranslationParityTest`, `ThemeColorCentralizationAuditTest`, `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`, plus live `emulator-5554` Light/Dark/`de` verification (`Rule 8.5`).
* **Risk Assessment & Invariants**: **HIGH (`tier-a`)** — untrusted ZIP/SAF binary parsing (Zip-Slip / zip bomb) and 1-Hz live `AttFusedDemResolver` hot path. Mitigated by streaming byte-cap enforcement, canonical path containment, atomic `.tmp -> rename`, lock-free `@Volatile` tile index, `RandomAccessFile.use {}` (`<= 8` B/lookup), `SDK_INT == 0` guards, and Gate 3 plan review prior to coding.
