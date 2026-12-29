# Stage 5 Walkthrough & Verification: ATT-9748 - Sport-Aware Legacy Carriage Fallback in `ErtsPostWorkoutRecomputer`

**Ticket**: [ATT-9748](https://rainerblind.atlassian.net/browse/ATT-9748) | **Gate 3**: [ATT-9782](https://rainerblind.atlassian.net/browse/ATT-9782) (`Erledigt`) | **Parent Epic**: [ATT-166](https://rainerblind.atlassian.net/browse/ATT-166) (*Sensor Filtering & Fusion*)  
**Target Release**: `V5.0.0` | **Active Sprint**: `2026-11-26_03_Nacht` | **Branch**: `feature/ATT-9748` | **Date**: 2026-11-27  
**Requirements & Tests**: `REQ-FIL-055` (`req_tracking_cockpit_part3.md` `v1.0.83`) $\leftrightarrow$ `TST-FIL-055` (`tst_tracking_cockpit_part2.md` `v1.0.90`) -> **`[Verified]`**  
**Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-9748/`](../test_evidence/tickets/ATT-9748/)

---

## 1. Implementation Summary
1. **`ErtsPostWorkoutRecomputer.kt` (`1,252 -> 1,372 / 1,500` LoC; `0` new compiler warnings; `0` public ABI drift)**:
   - Added `parseBSportType()` reusing `EnumUtils.safeValueOfOrNull` (Gate 3 Note 1, DRY §1.1) and `resolveWorkoutBSportType()` reading `WorkoutSummaries.B_SPORT` (fast path for `RUN`/`BIKE`) with `runCatching` fallback to `SportTypeDatabaseManager.getInstance(context).getBSportType(SPORT_ID)` whenever `B_SPORT` is `null`, blank, invalid, `UNKNOWN`, or `CONFLICT`.
   - Wired `sportType` from `recomputeWorkout()` -> `readWorkoutSamples()` -> `resolveCarriageModesAndFilterBaro(rows, sportType = BSportType.UNKNOWN)` -> `inferLegacyCarriageModeAt(rows, idx, sportType = BSportType.UNKNOWN, hasPersistedModes = true)`.
   - Added `isBorrowableCarriageMode()` and `findNearestPersistedCarriageMode()` (`MAX_CARRIAGE_BORROW_WINDOW_MS = 60_000L`, stopping at `isPauseBoundary()`, inspecting strictly persisted `recordedCarriageMode != UNKNOWN`, short-circuited in O(1) when zero rows have persisted modes).
   - Enforced `BSportType.RUN` cycling prohibition: `inferLegacyCarriageModeAt()` preserves `STATIONARY`/`WALKING_TRANSITION` and verbatim persisted rows, borrows nearest same-segment `isRunningMode() || WALKING_TRANSITION` when `speed > 2.05` (falling back to `RUN_WAIST_HIP`), and makes the `BIKE_*` branch unreachable for `RUN`. Preserved legacy `BIKE`/`UNKNOWN` fallback unchanged when no persisted modes exist.
2. **`ErtsPostWorkoutRecomputerTest.kt` (`+3` test methods, `25/25` PASS)**:
   - Added `SportTypeDatabaseManager.resetForTesting(null)` in `@Before`/`@After` (Gate 3 Note 2).
   - Added `TST-FIL-055.1` (`B_SPORT`/`SPORT_ID`/`OTHER`/`SWIM`/`CONFLICT`/`null`/invalid matrix), `TST-FIL-055.2` (Pixel 10 `2026-11-26_162202` `3.74 m/s` startup spike SQLite replay, legacy `RUN` fallback + rogue wheel + `NaN`/OOB guards, pause-boundary & `> 60 s` cutoff, `UNKNOWN`-with-`RUN` borrow, and Gate 3 Note 3 corrupt/multisport `BIKE_*` neighbor ignore + verbatim preservation), and `TST-FIL-055.3` (legacy `BIKE`/`UNKNOWN` preservation).

---

## 2. Tier-1 Targeted Verification Matrix (`41/41` PASS, `0` failed, `0` skipped)
*Scope: Tier-1 incremental `--rerun` on warm verify worktree (`feature/ATT-9748` @ `08a82b87`, `JAVA_TOOL_OPTIONS="-XX:ReservedCodeCacheSize=256m"`, `-Pkotlin.daemon.jvmargs=-Xmx3072m`, `0` new compiler warnings; JUnit XMLs & SHA-256 manifest archived in `docs/engineering/test_evidence/tickets/ATT-9748/`).*

| Test Suite (`app/src/test/...`) | Count | Result | Verified `TST-FIL-055` Scope |
| :--- | :---: | :---: | :--- |
| `ErtsPostWorkoutRecomputerTest` | `25/25` | **PASS** | `TST-FIL-055.1`/`.2`/`.3` + all legacy `TST-FIL-017.3`..`045.1` ERTS regression tests |
| `TrackerServiceErtsFinalizationTest` | `2/2` | **PASS** | `TST-FIL-055.3` (post-workout ERTS finalization caller parity) |
| `InterfaceSignatureDriftContractTest` | `3/3` | **PASS** | `TST-FIL-055.3` (`0` public ABI signature drift) |
| `ArchitectureConformanceContractTest` | `11/11` | **PASS** | `TST-FIL-055.3` (`ErtsPostWorkoutRecomputer.kt` `1,372 <= 1,500` LoC, layer boundaries) |

---

## 3. Non-UI Scope & Governance Invariants
- **Emulator / UI Scope**: Pure post-workout DB/ERTS backend change (`0` UI/Compose/Activity/Fragment/Manifest/resource/Service changes; `UI Consistency: No UI changes`; `Localization Parity: N/A - 0 string changes`).
- **Governance & Branch Hygiene**: `python3 tools/verify_requirement_governance.py --sync-indexes` exit `0`; `auto_gate.py --ticket ATT-9748 --tier tier-a --base-ref sprint/2026-11-26_03_Nacht --write-bundle --advance-jira` `PASS`; `feature/ATT-9748` preserved intact for Stage 6 Cold Review (`Final Review (Agent)`).
