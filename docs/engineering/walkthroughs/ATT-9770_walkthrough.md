# Stage 5 Walkthrough: ATT-9770 - Resumable HTTP Range (206) & Foreground WorkManager Downloads

**Ticket**: [ATT-9770](https://rainerblind.atlassian.net/browse/ATT-9770) (`3 SP`, `tier-a`, `severity-major`) | **Parent Epic**: [ATT-8171](https://rainerblind.atlassian.net/browse/ATT-8171)  
**Target Release**: `V5.0.0` | **Active Sprint**: `2026-11-27_01_Früh` (Sprint 486)  
**Branch**: `feature/ATT-9770` | **Gate 3**: `ATT-9801` (`PASS`) | **Author**: AI Agent 1 | **Date**: 2026-11-27

---

## 1. Summary of Implemented Changes
1. **Pure-JVM Partial Download Store (`OfflineMapPartialDownloadStore.kt`, `OfflineMapStorage.kt`)**:
   - Added `PART_META_FILE_EXTENSION = ".part.meta"` alongside `.part` files and pure-JVM JSON persistence for `OfflineMapPartialMeta(url, etag, lastModified, totalBytes)`.
   - Implemented strict RFC 9110 `parseContentRange()`, `parseUnsatisfiableTotal()`, weak-ETag (`W/`/`w/`) rejection in `selectIfRangeValidator()`, `isMatchingValidator()`, and path-safe `deletePartialArtifacts()`.
2. **Resumable HTTP Range (`206`/`200`/`416`) & Transient Retry (`OfflineMapDownloadWorker.kt`, `OfflineMapDownloadQueue.kt`)**:
   - Split explicit cancellation (`cancelledWorkIds`) from transient `isStopped`, flushing `output.fd.sync()` and preserving `.part`/`.part.meta` across transient `isStopped`, `IOException`, and HTTP `408`/`429`/`5xx` while keeping the active FIFO queue slot and scheduling bounded exponential retries (`MAX_TRANSIENT_RETRY_ATTEMPTS = 5`, `30 s` backoff).
   - Enforced full `206` byte-splicing guards (`Content-Range` start/end/total/length, response validator matching, delta `bytesReadThisAttempt == contentLengthBytes` AND cumulative `bytesDownloaded == totalBytes`, delta storage check `remaining + 50 MiB`), clean `200 OK` truncation, and `416` exact-size header-valid activation or single clean restart from byte 0.
   - Guaranteed `.part`/`.part.meta` cleanup on explicit `cancelDownload()` (active, `ENQUEUED`, and dynamic `ATT-9771` `NotInQueue`), terminal failures, exhausted retries, and `reconcileQueueWithWorkInfos()` dead-active healing.
   - Added backward-compatible `displayName` to `QueuedOfflineMapDownload` + `KEY_REGION_NAME` in `inputData` for dynamic `ATT-9771` packs across process restarts.
3. **Android 14/15/16 `dataSync` Foreground Service & 9-Locale Strings (`AndroidManifest.xml`, `values*/strings_offline_maps.xml`)**:
   - Declared `android.permission.FOREGROUND_SERVICE_DATA_SYNC` and `<service android:name="androidx.work.impl.foreground.SystemForegroundService" android:foregroundServiceType="dataSync" tools:node="merge" />` without touching `TrackerService`, `BANALService`, `TrainingApplication.java`, or adding `FOREGROUND_SERVICE_CONNECTED_DEVICE`.
   - Implemented `getForegroundInfo()`, `createForegroundInfo(..., sdkInt)` (`ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC` on API 29+/34+, `0` on API 28, channel `offline_map_downloads`, ID `8049`), `CancellationException`-safe `trySetForeground()` with non-fatal FGS-start catch, `fgsPromoted`-gated `NotificationManagerCompat.notify` progress updates, and 3 localized notification strings across all 9 locales.
4. **Living Documentation & Architecture Sync**:
   - Promoted `REQ-MAP-072.5` (`req_maps_navigation.md` v1.0.25) and `TST-MAP-075.5` (`tst_maps_navigation.md` v1.0.24) to `[Verified]`; synced `docs/architecture.md` (v1.0.56) and `docs/system/system_architecture.md` (v1.2.9).

---

## 2. Verification Results (`96/96 PASS` across 10 Suites + Live Android 15 Emulator)
- **Batch 1 (`61/61 PASS`)**: `OfflineMapPartialDownloadStoreTest` (`4/4`), `OfflineMapRepositoryAndWorkerTest` (`25/25`, incl. Stage 6 Bounce 1/5 HTTP `200 OK` stale-`.part` reclaim-before-`StatFs` regression), `OfflineMapDirectoryBrowserTest` (`6/6`), `MergedManifestFgsAuditTest` (`7/7`), `ManifestAndBuildConfigContractTest` (`7/7`), `TranslationParityTest` (`12/12`).
- **Batch 2 (`35/35 PASS`)**: `OfflineMapsScreenUiTest` (`9/9`), `ArchitectureConformanceContractTest` (`11/11`), `SystemContextContractTest` (`6/6`), `SystemArchitectureDesignContractTest` (`9/9`).
- **Live Android 15 (`emulator-5554`, `targetSdkVersion: 37`) Verification**:
  - Installed `app-debug.apk`, navigated via Global Map -> `Layers` -> `Download Offline Maps` -> `OfflineMapsScreen`, triggered live download of `Monaco` (`354,495` bytes) from `https://download.mapsforge.org/maps/v5/europe/monaco.map`.
  - Logcat confirmed `WM-SystemFgDispatcher: Started foreground service ... SystemForegroundService`, `Notifying with (id:8049, ..., notificationType :1)` (`FOREGROUND_SERVICE_TYPE_DATA_SYNC`), `OfflineMapDownloadWorker: Downloaded offline map monaco.map (354495 bytes)`, clean FGS teardown, zero `.part`/`.part.meta` leftovers, and zero `ForegroundServiceStartNotAllowedException` / crashes / ANRs.
  - Visually inspected `docs/engineering/test_evidence/tickets/ATT-9770/screenshots/att9770_offline_maps_verify.png` via `read_file` confirming `Monaco` installed (`346 KB · Updated Sep 11, 2026`, `Installed` badge, clean layout).
- **Evidence Bundle**: [docs/engineering/test_evidence/tickets/ATT-9770/](../test_evidence/tickets/ATT-9770/)
