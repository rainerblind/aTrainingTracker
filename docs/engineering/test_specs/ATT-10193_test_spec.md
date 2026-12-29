# Stage 2: Requirement & Test Specification - ATT-10193: StravaUploader & StravaEquipmentSync Hardening

**Ticket**: `ATT-10193` (`5 SP`, `Bug`, `tier-a`, `severity-critical`) | **Parent Epic**: `ATT-597` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-11_02_Spät` | **Branch**: `feature/ATT-10193` | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-11 (Rev 1 post-Gate 3 `ATT-10453`)

---

## 1. Formal Requirement Specification (`REQ-EXP-055`, `[Planned]`)
Added to `docs/requirements/req_data_migration_export_part2.md` (`v1.0.89`, `DOC-REQ-MIG-P2`), synchronized to `docs/system/sysreq_data_exchange.md` (`v2.0.4`), `docs/system/system_software_traceability.md` (`v2.0.17`), and master indexes via `verify_requirement_governance.py --sync-indexes`. **Attributes (`REQ-PRO-077`)**: `System Requirement(s): SYSREQ-DEX-003`, `Priority: Critical`, `Type: Non-Functional`, `Verification Method: Unit`, `Target Release: V5.0.0`, `Localization Parity: N/A - 0 string changes`.
* **`REQ-EXP-055.1` (Structured HTTP Classification & Non-Destructive `doExport()`)**: `StravaUploader` SHALL classify Strava activity GET/PUT and upload-status responses into success, confirmed HTTP `404` not-found, retryable transient (`429` logging `X-RateLimit-*`, `500..599`, network I/O), auth (`401`/missing token), client error, and cancelled outcomes, returning `shallRetry = true` strictly on transient errors while deleting the local `StravaUpload.db` record and falling through strictly on confirmed HTTP `404`.
* **`REQ-EXP-055.2` (Cooperative Polling Cancellation, Burst Guard & Non-Null JSON Guard)**: `StravaUploader` SHALL check cancellation and thread interruption immediately before and after every backoff wait in both polling loops, aborting immediately as non-retryable cancellation without zero-backoff bursts while preserving non-throwing interrupt-flag restoration (`ExceptionHandlingHygieneTest`) and never overwriting persisted Strava JSON with `null`/blank data.
* **`REQ-EXP-055.3` (Minimized Duplicate Persistence, Locale-Agnostic Radar Dedup & Duplicate Cloud Flags)**: `StravaUploader` SHALL persist strictly `REQ-EXP-013` v2 minimized JSON across all duplicate discovery paths, deduplicate radar summaries across all 9 locales (incl. FR `"📡 Radar :"` and JA `"📡 レーダー:"`) via `StravaApiHttpSupport`, and omit `trainer`/`commute` on duplicate updates while keeping both on fresh uploads.
* **`REQ-EXP-055.4` (`StravaEquipmentSynchronizeThread` & `EquipmentRepository` Hardening)**: `StravaEquipmentSynchronizeThread` SHALL route all HTTP requests through the shared application HTTP pool with bounded `15s`/`15s`/`20s` timeouts, validate HTTP status prior to JSON parsing (`401`/`429`/`5xx` never misreport `profile:read_all`), preserve `retired` for bikes and shoes, avoid redundant per-bike `/gear/{id}` calls when inline or cached `frame_type` exists (halting on `429`/`401` and reusing the single token), propagate parse/DB errors without fake timestamps or overwriting prior timestamps, retain application context, enforce atomic single-winner sync exclusion with guaranteed release, and expose structured `SyncOutcome`.
* **`REQ-EXP-055.5` (`StravaEquipmentSyncWorker` Background I/O, Bounded Retries & `CancellationException`)**: `StravaEquipmentSyncWorker` SHALL guard against null/blank Strava tokens, run token refresh and equipment sync exclusively on a background I/O worker pool, cap retries at `runAttemptCount < 3` (`Result.failure()` at cap or on permanent failure), and propagate `CancellationException`.

---

## 2. Acceptance Criteria (`Given-When-Then`) & Chesterton's Fence
* **AC-1 (`REQ-EXP-055.1`)**: *Given* a locally tracked Strava workout and Strava returning HTTP `429`, `503`, `401`, or `IOException` during `doUpdate()` (including initial `!isDuplicate` sport-type PUT), *When* `doExport()` runs, *Then* `deleteStravaWorkout()` and `uploadToStrava()` are NOT invoked (and initial PUT failures short-circuit without polling), `shallRetry` is `true` for `429`/`503`/`IOException` (`false` for `401`), and blank tokens fail fast; *Given* HTTP `404`, *Then* `deleteStravaWorkout()` executes and `doExport()` falls through cleanly.
* **AC-2 (`REQ-EXP-055.2`)**: *Given* `isCancelled() == true`, thread interruption, or non-retryable poll errors (`AuthError`/`NotFound`/`ClientError`) during upload-status or sport-type polling, *When* polling runs, *Then* `StravaUploader` exits immediately (`0` zero-backoff bursts, `shallRetry = false`), resiliently continues upload polling on `TransientError`, keeps `sleepStrategy()` non-throwing interrupt restoration, and never writes `null` to `updateStravaActivityData()`.
* **AC-3 (`REQ-EXP-055.3`)**: *Given* pre-upload or upload-error duplicate detection, *When* persisted to `StravaUpload.db`, *Then* only v2 minimized JSON (`"v":2`, zero kudos/athlete/error fields) is stored; FR `"📡 Radar :"` and JA `"📡 レーダー:"` descriptions are not duplicated; `isDuplicate = true` omits `trainer` and `commute` while `isDuplicate = false` includes both.
* **AC-4 (`REQ-EXP-055.4`)**: *Given* `StravaEquipmentSynchronizeThread` executing against `OkHttpClient`, *When* Strava returns retired gear, `401`/`429`/`503` without `"errors"`, parse/DB failure, uncaught `Throwable`, concurrent runs, 1-arg `fillDbFromJsonObject(JSONObject)` calls, or cached bikes, *Then* `AppHttpClient` bounded timeouts apply, `retired = true` persists, errors & `Throwable` set `RETRYABLE_FAILURE` without fake timestamps or misreporting `profile:read_all`, cached/inline `frame_type` avoids N+1 `/gear/{id}` calls, concurrent acquire/release never clobbers an active winner's `isSyncing == true`, and `applicationContext` receives the completion broadcast.
* **AC-5 (`REQ-EXP-055.5`)**: *Given* `StravaEquipmentSyncWorker.doWork()`, *When* token refresh runs, retryable failure (including `Throwable` in sync thread) hits `runAttemptCount == 2` vs `3`, permanent failure occurs, or coroutine is cancelled, *Then* token refresh runs on `ioDispatcher`, retries stop at cap (`Result.failure()`, never stale-timestamp `Result.success()`), permanent failures return `Result.failure()`, and `CancellationException` propagates.
* **Chesterton's Fence Audit (`REQ-EXP-008` Duplicate `trainer`/`commute`)**:
  1. *Original Requirement ID & Target*: `REQ-EXP-008` §4 (`docs/requirements/req_data_migration_export_part1.md:122`, `StravaUploader.kt:615-616`).
  2. *Historical Origin & Commit Trace*: `ATT-902`/`ATT-1105` originally sent `TYPE`/`GEAR_ID`/`TRAINER`/`COMMUTE` on both paths; `ATT-1114` (`REQ-EXP-009`) excluded `TYPE`/`SPORT_TYPE`/`GEAR_ID` on duplicates, leaving `TRAINER`/`COMMUTE` unconditionally sent.
  3. *Root Reason for Existing Formulation*: Predated `REQ-EXP-009`'s Strava cloud-authority model on duplicates.
  4. *Preservation of Core Invariants*: Fresh uploads (`isDuplicate = false`) still send `TRAINER` and `COMMUTE`; duplicates continue enriching local DB and appending opted-in radar summary without overwriting Strava cloud flags.

---

## 3. Bidirectional Traceability Matrix (`REQ-EXP-055` <-> `TST-EXP-055`) & Localization
| Requirement | Test Spec | Primary Automated Test Suites & `@Tst` Targets |
| :--- | :--- | :--- |
| `REQ-EXP-055.1` | `TST-EXP-055.1` | `StravaUploaderTest`, `StravaUploaderNamingTest` (`@Tst("TST-EXP-055.1")`) |
| `REQ-EXP-055.2` | `TST-EXP-055.2` | `StravaUploaderTest`, `ExceptionHandlingHygieneTest` (`@Tst("TST-EXP-055.2")`) |
| `REQ-EXP-055.3` | `TST-EXP-055.3` | `StravaUploaderNamingTest`, `StravaUploaderRadarSummaryTest`, `StravaUploaderRaceWorkoutTypeTest` (`@Tst("TST-EXP-055.3")`) |
| `REQ-EXP-055.4` | `TST-EXP-055.4` | `StravaEquipmentSyncTest`, `EquipmentRepositorySyncTest`, `AppHttpClientPoolSharingTest` (`@Tst("TST-EXP-055.4")`) |
| `REQ-EXP-055.5` | `TST-EXP-055.5` | `StravaEquipmentSyncWorkerTest`, `InterfaceSignatureDriftContractTest`, `ArchitectureConformanceContractTest` (`@Tst("TST-EXP-055.5")`) |

* **9-Language Localization Parity**: `N/A - 0 string changes` (`0` edits to `app/src/main/res/values*/strings*.xml`).
