# Stage 5 Verification Walkthrough: `ATT-10225`

**Ticket**: `ATT-10225` (`5 SP`, `tier-a`, `severity-critical`, Bug) | **Target Release**: `V5.0.0` | **Gate 3**: `ATT-10611` (`PASS`)
**Requirements**: `REQ-MAP-086` (`.1`–`.4` `[Verified]`) | **Tests**: `TST-MAP-086` (`.1`–`.4` `[Verified]`) | **Branch**: `feature/ATT-10225`
**Evidence Bundle**: `docs/engineering/test_evidence/tickets/ATT-10225/` (`manifest.json`, `junit_summary.json`, `evidence_summary.json`)

## 1. Implementation Summary & LoC Budget Compliance
All 4 critical defect clusters from KW50 Code Review `ATT-10180` (`G-04`) plus all 6 Gate 3 hardening notes were resolved within declared Stage 3 LoC ceilings (`BANALServiceRepository.kt` untouched at `1,498 / 1,500` LoC; zero Compose UI layout changes):

| File | Changes Delivered | Actual vs. Stage 3 Budget |
| :--- | :--- | :---: |
| `routes/ReturnNavigationRepository.kt` | Offloaded `HomeLocationResolver` SQLite queries to `ioDispatcher` outside `stateLock` and corridor snapping/ETA to `computationDispatcher`; short-circuited inactive mode before any lazy DB lookup; synchronized state with monotonic `stateGeneration` fence preserving concurrent `stopTakeMeHome()`/`dismissHud()`; added `CoroutineExceptionHandler`; wired live finite `banalRepository.currentAltitude.value` and `context` (`§5.3`). | `296 <= 310 LoC` |
| `routes/ReturnCorridorSnapper.kt` | Replaced all 5 `Location.distanceBetween` calls with `AndroidGeoDistance.ellipsoidalDistanceMeters`; made `currentAltitude: Double? = null` (null/non-finite -> `0.0` climb); sanitized negative/`NaN` `totalDist` and geodesic `dist`; localized `" (Start)"` via `nav_route_start_destination` forwarding `context` through `findBestCandidateRouteToHome`. | `272 <= 320 LoC` |
| `routes/ReturnNavigationState.kt` | Hoisted stateless `DistanceFormatter` and `AltitudeFormatter` to `companion object`, eliminating per-read getter allocations while preserving dynamic Metric/Imperial switching. | `56 <= 60 LoC` |
| `routes/ForkNavigationRepository.kt` | Replaced permanent `isDismissed` boolean latch with per-fork `dismissedForkCoordinate`/`dismissedForkRouteIds` reset on leaving fork, approaching distinct fork, route lock/`< 2` selected routes, `currentTrack` session transitions (`true->false` full `resetSession()`, `false->true` dismissal-only reset guarding first-fix race), or explicit `resetSession()`; added `stateLock` (calling `setActiveNavigatedRoute` off-lock) + `CoroutineExceptionHandler`; wired trailing `~350 m` `recentHistory` & `bSportType`; prevented `getInstance(routesRepository)` from poisoning `getInstance(context)`; switched clock to `ClockDevice::getMonotonicTimeMs` with backward-jump guard. | `336 <= 340 LoC` |
| `routes/ElevationAwareEtaCalculator.kt` | Guarded `startIndex < 0` and `endIndex >= path.size` (preserving valid `endIndex == path.size - 1`); sanitized `NaN`/`±Infinity` inputs and clamped duration millis before `Instant.ofEpochMilli`; migrated forward/reverse climb to `GeoMath.calculateElevationGain` (`2.0 m` hysteresis); replaced per-tick `SimpleDateFormat` with cached immutable `DateTimeFormatter` honoring 12h/24h `DateFormat.is24HourFormat`; localized durations via `nav_eta_*`. | `307 <= 310 LoC` |
| `res/values*/strings_return_nav.xml` (9 locales) | Added 5 XML-escaped (`&lt;`) keys (`nav_route_start_destination`, `nav_eta_less_than_min`, `nav_eta_minutes`, `nav_eta_hours`, `nav_eta_hours_minutes`) across EN, DE, ES, FR, IT, JA, NL, PL, PT (`Rule 9.4`). | `9 × 8 <= 15 LoC` |

## 2. Verification Results (Tier-1 Targeted Unit & Contract Scope)
Executed incrementally (`--rerun`, no `--rerun-tasks`) in persistent warm verify worktree on `feature/ATT-10225`:

| Test Suite | `@Tst` Coverage | Result | Key Assertions Verified |
| :--- | :---: | :---: | :--- |
| `ReturnNavigationRepositoryTest` | `TST-MAP-086.1` | **10 / 10 PASS** | Inactive-mode zero-SQLite short-circuit, `ioDispatcher` offload, downhill/null/uphill live altitude (`0.0 m` vs `+100 m`), `stopTakeMeHome()`/`dismissHud()` concurrency races, resolver exception containment. |
| `ReturnCorridorSnapperTest` | `TST-MAP-086.2` | **9 / 9 PASS** | Plain-JVM `AndroidGeoDistance` fallback without `Location` mocks, null/`NaN` altitude `0.0 m` climb, negative/`NaN` `totalDist` guard, localized reverse start & blank-mock fallback. |
| `ForkNavigationRepositoryTest` | `TST-MAP-086.3` | **16 / 16 PASS** | Per-fork dismissal suppression & reset on leaving/distinct Fork 2/`currentTrack` session reset, live `bSportType` & `~350 m` `recentHistory` mid-ride join, monotonic backward-jump resilience, unpoisoned `getInstance(context)`. |
| `ElevationAwareEtaCalculatorTest` | `TST-MAP-086.4` | **10 / 10 PASS** | OOB index guards + terminal `path.size - 1` reverse climb, `2.0 m` hysteresis suppressing `±1.2 m` GPS jitter, `NaN`/`±Infinity`/overflow safety, 12h vs 24h clock & localized German duration strings. |
| `ReturnNavigationHudContractTest` | `TST-MAP-086.2` | **9 / 9 PASS** | Shared companion formatter Metric/Imperial dynamic switching & HUD contract invariants. |
| `MetricFormatterContractTest` | `REQ-UI-364` | **6 / 6 PASS** | Canonical formatter parity and zero raw metric template regressions. |
| `GeoMathTest` | `REQ-GEO-003` | **6 / 6 PASS** | `ReturnCorridorSnapper` projection parity with `GeoMath`. |
| `ExceptionHandlingHygieneTest` | `REQ-ARC-002` | **8 / 8 PASS** | Static audit on `ForkNavigationRepository.kt` (`0` `printStackTrace`, `0` `catch Throwable`, `0` empty catch blocks). |
| `TranslationParityTest` | `REQ-LOC-001` | **12 / 12 PASS** | 9/9 locale parity & positional format specifier check across `strings_return_nav.xml`. |
| **Total (Tier-1 Targeted)** | **`TST-MAP-086.1..4`** | **86 / 86 PASS** | `0` failures, `0` errors, `0` skipped. Non-UI backend/resource fix (`emulator-5554` deployment skipped per `stage5-verification/SKILL.md` §2; resource compilation & 9-locale parity verified). |

## 3. Governance & Handoff Status
- `python3 tools/verify_requirement_governance.py --sync-indexes` & `--base-ref sprint/2026-12-16_01_Früh`: **PASS** (`100%` REQ/TST & SYS/SWE parity, `REQ-PRO-161` Q1–Q5 clean).
- Automated quality gate & machine evidence bundle (`tools/auto_gate.py --ticket ATT-10225 --tier tier-a --base-ref sprint/2026-12-16_01_Früh --write-bundle --advance-jira --as agent1`): **PASS**; parent ticket advanced to `Final Review (Agent)` with `feature/ATT-10225` preserved intact for Stage 6 Cold Review.
