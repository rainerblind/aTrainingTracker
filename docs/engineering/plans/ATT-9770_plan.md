# Stage 3: Implementation Plan - ATT-9770: Resumable HTTP Range (206) & Foreground WorkManager Downloads

**Ticket**: [ATT-9770](https://rainerblind.atlassian.net/browse/ATT-9770) (`3 SP`, `tier-a`) | **Parent Epic**: [ATT-8171](https://rainerblind.atlassian.net/browse/ATT-8171)  
**Target Release**: `V5.0.0` | **Active Sprint**: `2026-11-27_01_Früh` (Sprint 486)  
**Requirement Mapping**: `REQ-MAP-072` (`REQ-MAP-072.5`) | **Test Mapping**: `TST-MAP-075` (`TST-MAP-075.5`)  
**Branch**: `feature/ATT-9770` | **Author**: AI Agent 1 | **Date**: 2026-11-27  
**Code Lock**: Zero `app/src/` modifications prior to Gate 3 PASS (`Rule 4.1`).

---

## 1. Problem Description & Traceability
Resolve Pixel 10 download resets on 400 MB–1.5 GB Mapsforge `.map` downloads by adding `.part` + `.part.meta` persistence across transient interruptions, strict RFC 9110 HTTP `Range` (`206`) / `If-Range` / `200` / `416` resume, bounded exponential retries preserving `OfflineMapDownloadQueue` FIFO slots, orphan cleanup on cancel/retry-exhaustion/reconciliation, and `dataSync` foreground `WorkManager` promotion (`REQ-MAP-072.5` <-> `TST-MAP-075.5`).

## 2. System Invariants & Preserved Behavior
1. **Strict HTTPS & Path Safety**: `OfflineMapCatalog.isTrustedMapsforgeUrl`, `.followSslRedirects(false)`, all-hops HTTPS check, and canonical `mapsDir` containment unchanged.
2. **FIFO Serialization (`ATT-9773`)**: `OfflineMapDownloadQueue` remains the single 1-at-a-time coordinator; transient stops/retries keep the active slot while explicit cancel, terminal failure, retry exhaustion, and reconciliation promote the next queued item and clean up `.part`/`.part.meta`.
3. **Manifest & Legacy Service Invariance**: Zero edits to `TrackerService.java`, `BANALService.java`, `TrainingApplication.java`, `SettingsDataStore.kt`, or `docs/system/system_context.md`; zero `FOREGROUND_SERVICE_CONNECTED_DEVICE`.
4. **Build & File Hygiene**: Every Kotlin file `<= 1,500` LoC, `SDK_INT == 0` plain-JVM guards, 9-locale parity.

## 3. Proposed Architectural Changes
* **Component 1 — `OfflineMapPartialDownloadStore.kt` (new, pure JVM) & `OfflineMapStorage.kt`**:
  - Add `PART_META_FILE_EXTENSION = ".part.meta"` in `OfflineMapStorage`.
  - Implement `OfflineMapPartialMeta(url, etag, lastModified, totalBytes)`, `ParsedContentRange(start, end, total)`, `readMeta`/`writeMeta`/`deletePartialArtifacts(mapsDir, safeFileName)` / `deletePartialArtifacts(partFile, metaFile)`.
  - Implement `selectIfRangeValidator(meta)`: prefer strong `ETag` (explicitly rejecting weak `W/"..."` / `w/"..."` prefixes, case-insensitive), falling back to non-blank `Last-Modified`; return `null` if neither is usable.
  - Implement `parseContentRange(header)` (`bytes <start>-<end>/<total>` with `start >= 0`, `end >= start`, `total > end`) and `parseUnsatisfiableTotal(header)` (`bytes */<total>` -> `Long`, or `-1L` if absent/unparseable) plus `isMatchingValidator(meta, responseEtag, responseLastModified)`.
* **Component 2 — `OfflineMapDownloadQueue.kt` (minimal backward-compatible extension)**:
  - Add optional `displayName: String = ""` to `QueuedOfflineMapDownload` (backward-compatible JSON `optString("displayName", "")`) so dynamic `ATT-9771` region names survive process restarts.
  - Add optional callback `onHealedActive: (QueuedOfflineMapDownload) -> Unit = {}` to `reconcileWithWorkInfos(...)` so `OfflineMapDownloadWorker.reconcileQueueWithWorkInfos()` deletes `.part`/`.part.meta` for dead/finished/pruned-past-grace active items.
* **Component 3 — `OfflineMapDownloadWorker.kt`**:
  - Add `KEY_REGION_NAME = "region_name"` to `OneTimeWorkRequest` `inputData` (falling back to `OfflineMapDirectoryBrowser.findKnownRegionById(regionId)?.displayName ?: OfflineMapRepository.humanizeFileName(rawFileName)`).
  - Add `OfflineMapDownloadRequest(url, rangeStartBytes, ifRangeValidator)`, backward-compatible fields on `OfflineMapDownloadStream` (`statusCode`, `contentRangeStart`, `contentRangeEnd`, `totalLengthBytes`, `etag`, `lastModified`), and `OfflineMapDownloadOutcome.Interrupted(errorCode, detail, retriable)`.
  - **Pre-flight & `206` / `200` / `416` Byte-Splicing Guards (`executeDownloadCore`)**:
    - Split callbacks into `isExplicitlyCancelled: () -> Boolean` (`cancelledWorkIds.contains(workIdStr)` -> delete `.part`/`.part.meta`, return `Cancelled`) and `isStopped: () -> Boolean` (`isStopped && !cancelledWorkIds.contains(workIdStr)` -> `output.fd.sync()`, preserve `.part`/`.part.meta`, return `Interrupted`).
    - Pre-flight: if `partFile.length() > 0L`, read `meta`; if `meta == null || meta.url != url || (meta.totalBytes > 0L && existingLength > meta.totalBytes) || selectIfRangeValidator(meta) == null`, delete `.part`/`.part.meta` and start cleanly from byte 0. If `meta.totalBytes > 0L && existingLength == meta.totalBytes` and `OfflineMapHeaderParser.parse(partFile) != null`, activate atomically immediately.
    - On `206`: require `contentRangeStart == existingLength`, `contentRangeEnd >= contentRangeStart`, `totalLengthBytes > contentRangeEnd`, `(contentLengthBytes < 0 || contentRangeEnd - contentRangeStart + 1 == contentLengthBytes)`, `(meta.totalBytes <= 0 || totalLengthBytes == meta.totalBytes)`, and matching response `ETag` (or `Last-Modified` if ETag absent) against `meta`; on any mismatch or missing `Content-Range`, close stream, delete `.part`/`.part.meta`, and perform **at most 1** clean restart from byte 0. On valid `206`, check delta storage (`remainingBytes + 50 MiB`), append to `.part`, track both `bytesReadThisAttempt` and cumulative `bytesDownloaded`, emit continuous progress, and verify `bytesReadThisAttempt == contentLengthBytes` (when `> 0`) AND `bytesDownloaded == totalBytes` (when `> 0`).
    - On `200`: truncate `.part` cleanly from byte 0, write fresh `.part.meta`, check full storage (`totalBytes + 50 MiB`).
    - On `416`: activate `.part` ONLY when `(unsatisfiableTotal == existingLength || (unsatisfiableTotal < 0L && meta.totalBytes == existingLength))` AND `OfflineMapHeaderParser.parse(partFile) != null`; otherwise delete `.part`/`.part.meta` and perform **at most 1** clean restart from byte 0.
  - **Retry, Exhaustion & Cancel Cleanup**:
    - Pre-start `isStopped && !cancelledWorkIds` returns `Result.retry()` (preserving active FIFO slot and `.part`/`.part.meta`).
    - Configure `setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)` on `OneTimeWorkRequestBuilder`. In `doWork()`, on `Outcome.Interrupted`: if `isStopped || runAttemptCount < MAX_TRANSIENT_RETRY_ATTEMPTS`, return `Result.retry()` and keep active FIFO slot in `finally`; when `runAttemptCount >= MAX_TRANSIENT_RETRY_ATTEMPTS`, explicitly delete `.part`/`.part.meta`, return `Result.failure(ERR_IO_ERROR)`, and promote next FIFO item.
    - In `cancelDownload(context, regionId)`: extract `fileName` from `CancelOutcome` (`CancelledActive.cancelled.fileName` / `RemovedPending.removed.fileName`), and on `NotInQueue` resolve via `OfflineMapDirectoryBrowser.findKnownRegionById(regionId)?.fileName ?: OfflineMapCatalog.findById(regionId)?.fileName`, deleting `.part`/`.part.meta` via `OfflineMapPartialDownloadStore`.
  - **Foreground Promotion & Throttled Notification Updates**:
    - Implement `getForegroundInfo()`, `createForegroundInfo(regionName, percent, sdkInt = Build.VERSION.SDK_INT)` (`ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC` when `sdkInt >= Build.VERSION_CODES.Q`, else `0`; channel `offline_map_downloads`, ID `8049`), and `trySetForeground(...)` which explicitly rethrows `CancellationException` before non-fatally catching `ForegroundServiceStartNotAllowedException`/`SecurityException`/`IllegalStateException` and returning `fgsPromoted: Boolean`.
    - Update progress notifications inside `onProgress` (throttled `>= 1000 ms` / `>= 2%`) via `NotificationManagerCompat.notify(NOTIFICATION_ID_OFFLINE_MAP_DOWNLOAD, notification)` strictly when `fgsPromoted == true` and permitted (`POST_NOTIFICATIONS` on API 33+, `SDK_INT != 0`).
* **Component 4 — `AndroidManifest.xml`, 9-Locale Strings & Architecture Sync**:
  - Add `<uses-permission android:name="android.permission.FOREGROUND_SERVICE_DATA_SYNC" />` and `<service android:name="androidx.work.impl.foreground.SystemForegroundService" android:foregroundServiceType="dataSync" tools:node="merge" />`.
  - Add 3 notification strings across all 9 `values*/strings_offline_maps.xml` files; sync `docs/architecture.md` & `docs/system/system_architecture.md` (`SYS-IF-04`) in Stage 4.
* **UI Consistency (Rule 23)**: No Compose screen layout changes; standard silent `NotificationCompat` progress notification (`R.drawable.ic_stat_notify_logo`, `CATEGORY_PROGRESS`, `PRIORITY_LOW`) matching `WorkoutPostProcessingNotificationManager`.

## 4. Step-by-Step Implementation Sequence (Stage 4 Construction)
1. **Step 1 (`OfflineMapStorage.kt` + `OfflineMapPartialDownloadStore.kt` + `OfflineMapDownloadQueue.kt`)**: Add `PART_META_FILE_EXTENSION`, implement pure-JVM `.part.meta`/RFC 9110 `Content-Range`/strong-ETag helpers, and add backward-compatible `displayName` + `onHealedActive` callback to `OfflineMapDownloadQueue`.
2. **Step 2 (`AndroidManifest.xml` + 9 `values*/strings_offline_maps.xml`)**: Declare `FOREGROUND_SERVICE_DATA_SYNC` + `SystemForegroundService` (`dataSync`) and add the 3 localized notification strings across all 9 locales.
3. **Step 3 (`OfflineMapDownloadWorker.kt`)**: Implement split `isExplicitlyCancelled` vs `isStopped`, strict `206`/`200`/`416` resume & delta/cumulative validation, retry-exhaustion/cancel/reconciliation `.part` cleanup, and `CancellationException`-safe `dataSync` `ForegroundInfo` + `fgsPromoted`-gated `NotificationManagerCompat.notify` updates.
4. **Step 4 (Tests & Docs)**: Expand `OfflineMapRepositoryAndWorkerTest.kt` and `MergedManifestFgsAuditTest.kt` for `TST-MAP-075.5a`..`e` (aligning `ATT-9773` `isStopped` & `IOException` tests to `Result.Retry` + retry-exhaustion/terminal promotion), sync `docs/architecture.md` & `docs/system/system_architecture.md`, and run targeted suites:
   `./gradlew testDebugUnitTest --tests "com.atrainingtracker.trainingtracker.ui.map.offline.*" --tests "com.atrainingtracker.trainingtracker.tracker.MergedManifestFgsAuditTest" --tests "com.atrainingtracker.trainingtracker.build.*" --tests "com.atrainingtracker.trainingtracker.localization.TranslationParityTest"`

## 5. Verification & Rollback Plan
* **Verification**: Targeted JVM/Robolectric/contract/localization suites in Stage 4, plus clean-room verification + live `emulator-5554` download/notification/logcat verification + `auto_gate.py --tier tier-a` evidence bundle in Stage 5.
* **Rollback**: Isolated to `feature/ATT-9770`; full revert has zero impact on `sprint/2026-11-27_01_Früh`.
