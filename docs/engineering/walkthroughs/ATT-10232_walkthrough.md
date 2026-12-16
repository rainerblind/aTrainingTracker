# Stage 5 Verification Walkthrough: ATT-10232 — Offline Map Subsystem Reliability, Security & Concurrency Hardening

**Ticket**: [ATT-10232](https://atrainingtracker.atlassian.net/browse/ATT-10232) (`3 SP`, `Bug`, `tier-a`, `severity-critical`) | **Parent Epic**: [ATT-8171](https://atrainingtracker.atlassian.net/browse/ATT-8171) | **Target Release**: `V5.0.0`  
**Branch**: `feature/ATT-10232` (based on `sprint/2026-12-16_02_Spät` @ `19015509`) | **Gate 3**: `ATT-10615` (`PASS`)  
**Requirements / Tests**: `REQ-MAP-087` (`.1`–`.6`) `[Verified]` / `TST-MAP-087` (`.1`–`.6`) `[Verified]`  
**Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-10232/manifest.json`](../test_evidence/tickets/ATT-10232/manifest.json)  
**Author**: AI Agent 1 (Lane 3 Author) | **Date**: 2026-12-16

---

## 1. Summary of Verified Changes (`G-01`–`G-06` + All 6 Gate 3 Hardening Notes)
1. **`G-01` (`OfflineMapPreferences.kt`, `407` LoC)**: Added `ensureHydratedLocked(context)` inside `synchronized(this)` before mutating `setBaseSource()`, `setWifiOnlyDownloads()`, and `setHillshadingEnabled()`, preventing cold-start preference wipes across `renderTheme`, `bSportRenderThemes`, and `unavailableDemTiles`.
2. **`G-02` (`OfflineMapDownloadWorker.kt`, `1,459 / 1,500` LoC)**: Separated `authoritativeTotalBytes` (HTTP `206` `Content-Range` / positive HTTP `200` `Content-Length`, else `-1L`) from `progressTotalBytes` (fallback to catalog `expectedBytes`), persisting `-1L` in `.part.meta` for chunked HTTP `200`, skipping exact byte mismatch checks against approximate catalog sizes, and still rejecting `0`-byte chunked payloads and authoritative mismatches.
3. **`G-03` (`OfflineMapRepository.kt` `286`, `OfflineMapPartialDownloadStore.kt` `326`, `OfflineMapZipExtractor.kt` `644`, `OfflineMapDownloadQueue.kt` `492`)**:
   - Made `atomicReplaceFile` and `writeMeta` non-destructive via reversible `.bak` swap (clearing stale `.bak` only while target exists) and `.replacing` + `fd.sync()` staging with `finally` temp cleanup and same-file guard.
   - Preserved completed `.part`/`.part.meta` on transient `onAtomicInstall == false` (returning retriable `Interrupted`), stopped ZIP scanning immediately after extracting `.map` without calling `zis.closeEntry()` on trailing entries, and bounded pre-`.map` non-`.map` skipping (`MAX_SKIPPED_ENTRY_BYTES = 16 MiB`, header-size precheck + cancel/stop checks).
   - Refactored `OfflineMapDownloadQueue` to a two-phase claim/commit protocol with monotonic `claimGeneration`: zero `WorkManager` IPC or disk cleanup under `synchronized(this)`, zero disk persistence of transient blank `workId`, `try/catch` restoration to the front of `pending` on transient `null`/exception, `onCancelOrphan` callback wired in `OfflineMapDownloadWorker`, and idle-with-pending / stale blank-`workId` healing in `reconcileWithWorkInfos`.
4. **`G-04` (`OfflineMapCatalog.kt` `1,487 / 1,500`, `OfflineDemTilePlanner.kt` `340`, `OfflineMapDownloadWorker.kt`, `OfflineDemDownloadWorker.kt` `942`, `OfflineMapDirectoryBrowser.kt` `978`)**: Added canonical mirror & anchored Skadi S3 redirect host allowlists (`^elevation-tiles-prod\.s3(?:[.-][a-z]{2}-[a-z0-9-]+-\d+)?\.amazonaws\.com$`), attached network interceptors while keeping `followRedirects=true`/`followSslRedirects=false`, and enforced per-hop `isHttps && isTrustedHost` validation **before** HTTP status checks (`416`/`404`/`!= 200`) in all three callers.
5. **`G-05` (`OfflineMapDownloadWorker.kt`, `OfflineDemDownloadWorker.kt`, `OfflineMapsViewModel.kt` `941`)**: Rethrew `CancellationException` (after local cleanup and `finally` `loadingCountryKeys` reset) and replaced broad `Throwable`/`runCatching` handlers with `Exception` so JVM `Error` propagates across primary and sister call sites.
6. **`G-06` (`MapsforgeOfflineTileProvider.kt` `1,177`, `OfflineMapTileProviderManager.kt` `689`, `OfflineMapTileIndexReader.kt` `1,120`, `OfflineMapThemeResolver.kt` `328`)**: Guarded all post-`openMultiMapDataStore` initialization in `MapsforgeVectorTileEngine.open` with full `multiStore`/`themeFuture`/`hillsRenderConfig` cleanup; passed explicit slot `isDark` (`lastObservedMutedDarkMode`), `themeOrdinal`, and `themeKey` on muted load/reload (removing default `isDark` on `reloadSingleSlotLocked`); clamped all 3 `TileIndexReader` projection sites to exact `MercatorProjection.LATITUDE_MIN..LATITUDE_MAX` and `-180.0..180.0` with `isFinite()` guards; prevented `OfflineMapThemeResolver` from caching transient `SportTypesRepository` failures.

---

## 2. Verification Scope & Automated Test Results
- **Test Scope**: Tier-1 incremental targeted unit & contract suite (`12` suites, **161/161 PASS**, `0` failures, `0` errors, `0` skipped), `:app:detekt` (**0 issues**), and `tools/auto_gate.py --ticket ATT-10232 --tier tier-a --write-bundle`.
- **On-Device Emulator Check (`emulator-5554`)**: Installed `app-play-debug.apk`, navigated Drawer → Settings → **Offline Maps**, confirmed clean rendering of `OfflineMapsScreen` (`Storage & Base Map`, `Download on Wi-Fi only`, `Sport Map Styles` hierarchy) with `CRASH_COUNT=0` (visually inspected via `read_file`):

![Offline Maps Screen on emulator-5554](img/ATT-10232_offline_maps_screen.png)

| Suite (`app/src/test/...`) | Result | Verified `@Tst` Coverage |
| :--- | :---: | :--- |
| `OfflineMapPreferencesAndStorageTest` | `8/8 PASS` | `TST-MAP-087.1` (cold-start pre-read setters preserve sibling prefs) |
| `OfflineMapRepositoryAndWorkerTest` | `29/29 PASS` | `TST-MAP-087.2`–`.5` (chunked 200, non-destructive replace, lock-free/crash-safe queue, redirect, cancel/`Error`) |
| `OfflineMapPartialDownloadStoreTest` | `5/5 PASS` | `TST-MAP-087.3` (non-destructive `writeMeta` `.bak` swap & `.tmp` cleanup) |
| `OfflineMapZipExtractorTest` | `8/8 PASS` | `TST-MAP-087.3` (retriable install preserving `.part`, trailing ZIP stop, bounded pre-`.map` skip) |
| `OfflineDemDownloaderTest` | `16/16 PASS` | `TST-MAP-087.4`, `TST-MAP-087.5` (anchored Skadi S3 host allowlist, untrusted 404, cancel/`Error`) |
| `OfflineMapDirectoryBrowserTest` | `9/9 PASS` | `TST-MAP-087.4` (mirror host redirect chain & interceptor verification) |
| `OfflineMapsScreenUiTest` | `22/22 PASS` | `TST-MAP-087.5` (`OfflineMapsViewModel` `CancellationException` propagation) |
| `MapsforgeOfflineTileProviderTest` | `19/19 PASS` | `TST-MAP-087.6` (`MultiMapDataStore` & `RenderThemeFuture` cleanup on init throw) |
| `OfflineMapPeriodMutedThemeTest` | `6/6 PASS` | `TST-MAP-087.6` (`lastObservedMutedDarkMode` preserved across `reload` & `runWithClosedHandles`) |
| `OfflineMapTileIndexReaderTest` | `17/17 PASS` | `TST-MAP-087.6` (exact `LATITUDE_MIN..LATITUDE_MAX` polar clamp & `NaN` across all 3 sites) |
| `OfflineMapSportThemeResolutionTest` | `6/6 PASS` | `TST-MAP-087.6` (transient `SportTypesRepository` failure uncached + recovery + cancel propagation) |
| `ArchitectureConformanceContractTest` | `16/16 PASS` | `REQ-PRO-129.2` LoC ceilings (`<= 1,500`), zero monolith regressions, repo encapsulation |

---

## 3. Governance & Handoff Status
- `python3 tools/verify_requirement_governance.py --sync-indexes` & `--check-req-quality` -> **PASS**.
- `feature/ATT-10232` preserved intact (not merged onto `sprint/2026-12-16_02_Spät`); ready for Stage 6 Cold Final Review (`Final Review (Agent)`).
