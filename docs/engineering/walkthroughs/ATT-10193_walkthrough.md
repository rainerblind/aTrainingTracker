# Stage 5: Verification & Walkthrough - ATT-10193: StravaUploader & StravaEquipmentSync Hardening

**Ticket**: `ATT-10193` (`5 SP`, `Bug`, `tier-a`, `severity-critical`) | **Parent Epic**: `ATT-597` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-11_02_Spät` | **Branch**: `feature/ATT-10193` | **Gate 3**: `ATT-10453` (`GATE_PASSED`) | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-11

---

## 1. Summary of Implemented Changes (`REQ-EXP-055.1`–`.5`)
1. **`StravaUploader.kt` (`947` LoC, shrunk from `1,028`) & `StravaApiHttpSupport.kt` (`419` LoC) — `G-03`**:
   * Extracted sealed `StravaApiResult<T>` (`Success`, `NotFound` strictly HTTP `404`, `TransientError` for `429` w/ `X-RateLimit-*` logging, `500..599`, and `IOException`, `AuthError` for blank token/`401`, `ClientError` for other 4xx/malformed JSON, `Cancelled`), `UpdateOutcome(exportResult, isConfirmedNotFound)`, unified `executeJsonRequest()`, form-body/precondition builders, and pure Strava parsers/matchers into `StravaApiHttpSupport.kt` (keeping `StravaUploader` cleanly under Detekt's `800`-SLOC `LargeClass` threshold and leaving `ui/aftermath/RadarTrafficSummaryFormatter.kt` untouched).
   * Hardened `doExport()` (`isNullOrBlank()` token check, `deleteStravaWorkout()` + upload fall-through strictly on `isConfirmedNotFound == true`; transient/auth/client failures preserve local `StravaUpload.db` records).
   * Classified initial `!isDuplicate` sport-type PUT (short-circuiting immediately on failure), full `getStravaUploadStatusResult(uploadId)` error matrix (`Cancelled`/`AuthError`/`NotFound`/`ClientError` abort `shallRetry = false`; `TransientError` resilient continue), and mid-poll `AuthError`/`NotFound`/`Cancelled` aborts in sport-type polling.
   * Added `isExportCancelledOrInterrupted()` checks before & after every `sleepStrategy()` wait in both polling loops (preserving `sleepStrategy()`'s non-throwing interrupt-flag restoration contract) and non-null `activityJSON` / `updateStravaActivityData()` guards.
   * Minimized duplicate discovery JSON to `REQ-EXP-013` v2 (`StravaActivityParser.minimize(...)` pre-upload, `StravaActivity(id = activityId).toJson(2)` in `checkAndUpdateDuplicate()`), replaced hardcoded `"📡 Radar:"` with 9-locale `StravaApiHttpSupport.containsRadarSummary()`, and guarded `TRAINER`/`COMMUTE` with `if (!isDuplicate)`.
2. **`StravaEquipmentSynchronizeThread.java` (`381` LoC), `EquipmentRepository.kt` (`416` LoC), `StravaEquipmentSyncWorker.kt` (`144` LoC) & `app/pmd-baseline.xml` (`60` entries) — `G-09`**:
   * Added `syncStateLock` + `AtomicBoolean` `syncingGuard` in `EquipmentRepository` (`tryAcquireSync()` / `releaseSync()` clearing `_isSyncing.value = false` strictly before `syncingGuard.set(false)`).
   * Migrated `StravaEquipmentSynchronizeThread` from raw `HttpURLConnection` to `AppHttpClient.newBuilder()` (`15s` connect/read, `20s` call; shared pool/dispatcher, injectable for tests), retaining `applicationContext`, validating HTTP status (`401`/`429`/`5xx` never enter `fillDbFromJsonObject()` or misreport `profile:read_all`), preserving `retired` for bikes & shoes, caching local `frameType` + inline `frame_type` (with `429`/`401` short-circuit), preserving 1-arg `fillDbFromJsonObject` + `!isNull` guards, setting `mLastOutcome = RETRYABLE_FAILURE` on parse/DB errors and `Throwable`, persisting timestamps strictly on `SUCCESS`, and pruning the 2 eliminated PMD entries from `app/pmd-baseline.xml` (`62 -> 60`).
   * Hardened `StravaEquipmentSyncWorker` with `!isNullOrBlank()` token guard, `StravaHelper.getRefreshedAccessToken()` inside `withContext(ioDispatcher)` (default `Dispatchers.IO`, preserving 2-arg reflective constructor), `SyncOutcome`-based retries capped at `MAX_RETRY_ATTEMPTS = 3`, and `CancellationException` rethrow.

---

## 2. Verification Scope, Test Results & Static Analysis
* **Tier 1 Targeted Unit & Contract Scope (`132/132` PASS, `0` fail/err/skip — Code SHA `a29824d3`, `--verify-warm`, `--rerun`)**:

| Test Suite | Passed | `@Tst` Coverage |
| :--- | :---: | :--- |
| `StravaUploaderTest` | `15/15` | `TST-EXP-055.1`, `TST-EXP-055.2`, `TST-EXP-018`, `TST-EXT-008.6` |
| `StravaUploaderNamingTest` | `33/33` | `TST-EXP-055.3`, `TST-EXP-005`, `TST-EXP-006` |
| `StravaUploaderRadarSummaryTest` | `7/7` | `TST-EXP-055.3`, `TST-RAD-007.2` |
| `StravaUploaderRaceWorkoutTypeTest` | `3/3` | `TST-UI-195.5` |
| `StravaPhotoDownloadTest` | `12/12` | `TST-EXP-050` |
| `StravaEquipmentSyncTest` | `6/6` | `TST-EXP-055.4`, `TST-EXT-003` |
| `StravaEquipmentSyncWorkerTest` | `16/16` | `TST-EXP-055.5`, `TST-EXP-016` |
| `EquipmentRepositorySyncTest` | `12/12` | `TST-EXP-055.4`, `TST-EXP-013`, `TST-EXP-014`, `TST-STB-043.4` |
| `AppHttpClientPoolSharingTest` | `2/2` | `TST-EXP-055.4`, `TST-UI-2793` |
| `ExceptionHandlingHygieneTest` | `8/8` | `TST-ARC-002` (`sleepStrategy` & zero `catch (Throwable)` in `StravaUploader`) |
| `InterfaceSignatureDriftContractTest` | `3/3` | `IF-SWE-08` signature parity |
| `ArchitectureConformanceContractTest` | `15/15` | LoC caps (`<= 1,500`), layering & monolith ratchets |

* **Automated Gate & Static Analysis (`[auto-gate:ATT-10193:a29824d3:PASS]`)**: `auto_gate.py` dependent regression gate **PASS** (`609` Android unit tests across `77` JUnit XML suites + `18` Python unit tests, `0` fail/err/skip); `:app:detekt` `0` diff violations across `12` modified `.kt` files; `:app:pmdMain` PASS; `check_static_analysis_baselines.py --require-pmd --base-ref sprint/2026-12-11_02_Spät` PASS (`app/pmd-baseline.xml` `62 -> 60`, `detekt` `8,168/8,168`, `lint` `128/128`); `verify_requirement_governance.py` exit `0` (`REQ-EXP-055` & `TST-EXP-055` `[Verified]`).
* **On-Device / Emulator Check**: N/A — strictly non-UI backend uploader/worker/repository ticket (`0` Compose/Activity/Fragment/Manifest/resource changes per `stage5-verification/SKILL.md` §2).
* **Machine Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-10193/`](../test_evidence/tickets/ATT-10193/) (generated via `tools/auto_gate.py --write-bundle --advance-jira`).

---

## 3. Feature Branch & Stage 6 Handoff
* All changes committed cleanly on `feature/ATT-10193` (NOT squashed onto `sprint/2026-12-11_02_Spät` until Stage 6 Cold Review `PASS` per `Rule 3.3` / `Rule 8.2`). Ready for Stage 6 (`Final Review (Agent)`).
