# Stage 1 Analysis: ATT-9770 - Resumable HTTP Range (206) & Foreground WorkManager Downloads

**Ticket**: [ATT-9770](https://rainerblind.atlassian.net/browse/ATT-9770) (`3 SP`, `tier-a`, `severity-major`)  
**Parent Epic**: [ATT-8171](https://rainerblind.atlassian.net/browse/ATT-8171) (*Offline OpenStreetMap / Mapsforge Support*)  
**Target Release**: `V5.0.0` | **Active Sprint**: `2026-11-27_01_Früh` (Sprint 486)  
**Branch**: `feature/ATT-9770` (off `sprint/2026-11-27_01_Früh` @ `82e7c9a0`) | **Author**: AI Agent 1 | **Date**: 2026-11-27

---

## 1. Problem Statement & Motivation
During Pixel 10 (`66020DLCR002FL`) live testing of `de_baden_wuerttemberg` (`425 MB`), downloads reached 44% (~187 MB) and repeatedly reset to 0–2% whenever a transient Wi-Fi constraint blip (`WM-GreedyScheduler: Constraints not met`), socket timeout, or ~10-minute Android background `WorkManager` quota kill interrupted execution. On ~400 KB/s mirrors, 400 MB–1.5 GB regional packs cannot reliably finish without (a) preserving `.part` files across transient interruptions, (b) resuming via HTTP `Range` (`206 Partial Content`), and (c) foreground `WorkManager` promotion (`setForeground`).

## 2. Root Cause Analysis & Independent Peer Review
* **Verified Code Defects** (`OfflineMapDownloadWorker.kt`):
  1. Line 668–670 unconditionally deletes `partFile` on every `executeDownloadCore()` start.
  2. Line 128 conflates `isStopped` and `cancelledWorkIds` (`isCancelledCheck = { isStopped || cancelledWorkIds.contains(workIdStr) }`), and lines 701–704, 716–719, 751–763 delete `partFile` on *any* `isStopped` constraint stop or transient `IOException`.
  3. `openHttpsStream()` (lines 238–272) sends no `Range` / `If-Range` headers and parses no `206` / `Content-Range` / `416` responses; no `.part.meta` sidecar tracks `url`, strong `ETag`, `Last-Modified`, or `totalBytes`, and line 721 compares cumulative bytes against `contentLengthBytes` (which on `206` is the remaining delta).
  4. `doWork()` returns `Result.failure(ERR_IO_ERROR)` on the first transient `IOException` and never calls `setForeground(...)` (`AndroidManifest.xml` lacks `FOREGROUND_SERVICE_DATA_SYNC` and `SystemForegroundService` `dataSync` merge).
* **Independent Peer Review & Live Verification**:
  1. *Parallel Download Contention (`2026-11-26` Jira comment)*: Independently verified **already resolved** on `sprint/2026-11-27_01_Früh` by `ATT-9773` (`OfflineMapDownloadQueue`, `downloadExecutionMutex`, `isStopped` active-slot preservation). `ATT-9770` preserves `OfflineMapDownloadQueue` intact, adding only backward-compatible `displayName` persistence and dead-active orphan `.part` cleanup on reconciliation.
  2. *Live Mapsforge v5 Range Probe*: Verified `GET https://download.mapsforge.org/maps/v5/europe/monaco.map` with `Range: bytes=0-63` returns `HTTP 206 Partial Content`, `Accept-Ranges: bytes`, `Content-Range: bytes 0-63/354495`, strong `ETag: "568bf-65b29b1aa3210"`, and `Last-Modified: Thu, 10 Sep 2026 23:54:52 GMT`.
  3. *Blind Spots Identified*: (a) Explicit cancel while `ENQUEUED` (including dynamic `ATT-9771` regions) or queue reconciliation after process death must delete orphaned `.part` + `.part.meta`; (b) storage headroom checks must validate *remaining* bytes (`total - existingPart + 50 MiB`), and `206` must enforce full `Content-Range`/validator/delta+cumulative parity to prevent byte splicing; (c) `trySetForeground()` must rethrow `CancellationException` while catching `ForegroundServiceStartNotAllowedException`/`SecurityException`/`IllegalStateException` non-fatally; (d) `ATT-9773` tests (`downloadWorker_concurrentDoWorkExecutesStrictlySequentiallyAndPromotesAfterFailure`, `downloadWorker_constraintLossStopPreservesActiveQueueSlotWithoutPromotingNext`) must be aligned with bounded `Result.retry()` semantics.

## 3. User Scope Grounding
* **In-Scope**: `.part` + `.part.meta` preservation on transient stops/I/O errors; strict RFC 9110 HTTP `Range` + `If-Range` (`206` append, `200` truncate, `416` validate/restart); bounded WorkManager `Result.retry()` with backoff; orphan cleanup on cancel/retry-exhaustion/reconciliation; `setForeground()` + `getForegroundInfo()` with `FOREGROUND_SERVICE_TYPE_DATA_SYNC`, dedicated low-importance notification channel, `ATT-9771` dynamic `displayName` parity, and 9-locale strings; unit/Robolectric/manifest/emulator verification.
* **Out-of-Scope**: Re-implementing `OfflineMapDownloadQueue` (`ATT-9773`), multi-connection segmented downloads, `OfflineMapsScreen` layout redesign, or edits to `TrainingApplication.java` / `SettingsDataStore.kt`.

## 4. Requirement Archaeology & Chesterton's Fence Audit
### Requirement Archaeology & Chesterton's Fence Audit
* **Original Requirement ID & Target**: `REQ-MAP-072` (`REQ-MAP-072.2`, `docs/requirements/req_maps_navigation.md`).
* **Historical Origin & Commit Trace**: `ATT-8174` (`aa5cae30`) introduced atomic `.part -> .map` downloads; `ATT-9773` (`f9a99d17`) serialized downloads via `OfflineMapDownloadQueue` and preserved active queue slots on `isStopped`; `ATT-9771` added dynamic worldwide browsing.
* **Root Reason for Existing Formulation**: Deleting `.part` on every failure guaranteed zero corrupt partial files were ever exposed as `.map` files.
* **Preservation of Core Invariants**: `OfflineMapStorage.listInstalledMapFiles` strictly filters `*.map` (ignoring `.part` and `.part.meta`). Adding URL + strong-ETag/`Last-Modified` sidecar validation, full `Content-Range` + validator + delta/cumulative byte verification, `OfflineMapHeaderParser` gating prior to atomic `renameTo`, and guaranteed cleanup on explicit cancel, terminal failure, retry exhaustion, and stale reconciliation preserves zero-corruption guarantees while eliminating wasted bandwidth.

## 5. Change-Request Impact Analysis (SUP.10)
* **Affected Requirements**: Refines `REQ-MAP-072` by adding `REQ-MAP-072.5` (`[Planned]`) in `docs/requirements/req_maps_navigation.md`; zero changes to `SYSREQ-*`.
* **Affected Architecture Elements**: New `OfflineMapPartialDownloadStore.kt` (pure-JVM `.part.meta` & `Content-Range` parser); `OfflineMapDownloadWorker.kt`; `OfflineMapDownloadQueue.kt` (backward-compatible `displayName` + healed-item callback); `OfflineMapStorage.kt` (`PART_META_FILE_EXTENSION`); `AndroidManifest.xml` (`FOREGROUND_SERVICE_DATA_SYNC` + `SystemForegroundService` `dataSync`); `values*/strings_offline_maps.xml` (9 locales); Stage 4 sync of `docs/architecture.md` & `docs/system/system_architecture.md` (`SYS-IF-04`).
* **Verification Impact**: `TST-MAP-075` (`TST-MAP-075.5`) in `OfflineMapRepositoryAndWorkerTest.kt`, `MergedManifestFgsAuditTest.kt`, `ManifestAndBuildConfigContractTest.kt`, `TranslationParityTest.kt`, `ArchitectureConformanceContractTest.kt`, and live `emulator-5554` verification.
* **Risk Assessment & Invariants**: `HIGH` (`tier-a`) due to Android 14/15 `dataSync` FGS manifest/runtime restrictions, partial-file byte-splicing corruption risk, and `OfflineMapDownloadQueue` retry/slot interaction. Mitigated by strict `If-Range` + `Content-Range` + validator matching, `OfflineMapHeaderParser` gating, `CancellationException`-safe `trySetForeground`, and keeping `TrackerService`/`BANALService`/`TrainingApplication.java` untouched.

## 6. Architectural Strategy
Introduce `OfflineMapPartialDownloadStore` for `.part.meta` JSON persistence and RFC 9110 `Content-Range` / strong-ETag `If-Range` parsing. Split explicit cancel vs transient `isStopped` in `OfflineMapDownloadWorker`, add strict `206`/`200`/`416` resume with bounded exponential `Result.retry()`, clean `.part`/`.part.meta` on explicit cancel/terminal failure/retry exhaustion/stale reconciliation, and promote active downloads via `ForegroundInfo(..., FOREGROUND_SERVICE_TYPE_DATA_SYNC)` (`offline_map_downloads`, ID `8049`) with `fgsPromoted`-gated `NotificationManagerCompat.notify` progress updates.

## 7. System Invariants & Risk Rating
1. Strict HTTPS-only mirror allowlist & `.followSslRedirects(false)` across all range/redirect hops.
2. Zero edits to `TrainingApplication.java`, `SettingsDataStore.kt`, `TrackerService.java`, `BANALService.java`, or `docs/system/system_context.md`; zero `FOREGROUND_SERVICE_CONNECTED_DEVICE`.
3. Every Kotlin file `<= 1,500` LoC; 100% 9-language parity; strict `SDK_INT == 0` plain-JVM guard.
* **Risk Rating**: **HIGH (`tier-a`)** — OS FGS manifest/runtime lifecycle + resumable binary file integrity.
