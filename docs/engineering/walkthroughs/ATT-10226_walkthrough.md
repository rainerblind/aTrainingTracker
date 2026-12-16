# Stage 5 Walkthrough: ATT-10226 — Fix `LapSplitAndMoveCalculator` Boundary-Interval Loss, Split Metadata Shift & `workoutId` Bug, plus `CropWorkoutMath` `NaN` & Null-Island Guards

**Ticket**: [ATT-10226](https://rainerblind.atlassian.net/browse/ATT-10226) (`3 SP`, `Bug`, `tier-a`, `severity-critical`) | **Epic**: `ATT-235` | **Target Release**: `V5.0.0`  
**Branch**: `feature/ATT-10226` (base `sprint/2026-12-16_01_Früh`) | **Gate 3**: `ATT-10612` (`GATE_PASSED`) | **Date**: 2026-12-16  
**Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-10226/manifest.json`](../test_evidence/tickets/ATT-10226/manifest.json)

---

## 1. Summary of Changes
1. **`LapSplitAndMoveCalculator.kt` (`499 / 520` LoC, `REQ-UI-449`, `REQ-UI-450`, `REQ-UI-454`)**:
   - Added `resolveWorkoutId()` eliminating the `samples.first().rowId` fallback in `validateSplit()` and `validateBoundaryMove()`, and wired optional `workoutId` through `recalculateLapsAfterBoundaryMove()` and `WorkoutRepository`.
   - Switched `validateSplit()`, `recalculateLapsAfterSplit()`, and `validateBoundaryMove()` to half-open telescoping boundary anchors (`samples[start] -> samples[split/boundary]` and `samples[split/boundary] -> samples[nextLapStart]` for non-final laps else `samples[end]`), preserving exact `duration1 + duration2 == originalDuration` & `distance1 + distance2 == originalDistance` and enabling valid splits at `startIndex + 1` and non-final `endIndex` while preserving zero-phantom rejection (`REQ-TRK-002`).
   - Added explicit `splitLapNr: Long? = null` to `recalculateLapsAfterSplit()` so laps `<= splitLapNr` retain their metadata, the newly created second half (`splitLapNr + 1`) starts clean (`null`/`null`), and shifted laps `> splitLapNr + 1` retain original lap `lapNr - 1` custom `name`/`description`.
   - Replaced `removedBoundaryLapNr >= existingLaps.size` in `recalculateLapsAfterMerge()` with adjacent-pair `(removedBoundaryLapNr, removedBoundaryLapNr + 1)` lookup (supporting non-contiguous laps such as `[2, 3]`) and wired `updatedSamples` boundary-interval recalculation with clean fallback.
2. **`WorkoutRepository.kt` (`5,026 / 5,030` target, `<= 5,117` ceiling) & SWE.3 (`workout_repository.md` `v1.0.24`)**:
   - Wired `splitLapNr = splitPoint.lapNr` and `workoutId = workoutId` in `splitLapAtSample()` and `moveLapBoundary()`.
   - Replaced `removedBoundaryLapNr >= existingLaps.size.toLong()` in `deleteLap()` with adjacent-pair existence verification.
   - Synchronized `docs/architecture/detailed_design/workout_repository.md` (`v1.0.24`, `REQ-PRO-114`).
3. **`CropWorkoutMath.kt` (`228 / 250` LoC, `REQ-UI-368.3`–`.5`)**:
   - Added `.isFinite()` sanitization for baselines, samples, and shifted deltas in `zeroAnchorAndShiftCumulative()`.
   - Delegated coordinate validation in `recalculateLineDistance()` and `haversineDistanceMeters()` to `GeoUtils.isValidGpsCoordinate()` (`§5.9` Null-Island `(0.0, 0.0)`, `.isFinite()`, WGS-84 bounds).
   - Clamped negative DB file sizes via `coerceAtLeast(0L)` and guarded 64-bit multiplication overflow in `calculateRequiredStorageBytes()`.

---

## 2. Verification & Traceability Evidence
- **Tier 1 Targeted Unit & Contract Suites (`--verify-warm`, `11` suites, `0` failures/errors/skipped, `0` compiler warnings on modified files)**:
  - `LapSplitAndMoveCalculatorTest` (`TST-UI-449.1`, `TST-UI-450.1`, `TST-UI-454.1`): PASS — split metadata preservation (`splitLapNr`), boundary-interval conservation (`startIndex + 1`, non-final `endIndex`, forward/backward/min/max boundary moves), non-`rowId` `workoutId`, non-contiguous `[2, 3]` / `[1, 3, 4]` merges, and `updatedSamples` recalculation.
  - `CropWorkoutMathTest` (`TST-UI-331.1`): PASS — `NaN`/`±Infinity`/overflow zero-anchoring sanitization, Null-Island `(0.0, 0.0)` / near-zero / `NaN` / `Infinity` line-distance rejection, and negative/`Long.MAX_VALUE` storage headroom clamping.
  - `WorkoutRepositoryLapSplitTest` (`TST-UI-449.2`), `WorkoutRepositoryBoundaryMoveTest` (`TST-UI-450.2`), `WorkoutRepositoryLapDeleteTest` (`TST-UI-454.2`): PASS — end-to-end repository split metadata preservation, conserved boundary moves, and non-contiguous `[2, 3]` `deleteLap`.
  - `CreateLapOnMapSheetTest` (`TST-UI-449.3`), `MoveLapBoundaryOnMapSheetTest` (`TST-UI-450.3`), `DeleteLapConfirmationDialogTest` (`TST-UI-454.3`), `CoroutineSafetyAndCancellationTest`, `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`: PASS.
- **Automated Gate & Evidence Bundle**: Executed `tools/auto_gate.py --ticket ATT-10226 --tier tier-a --base-ref sprint/2026-12-16_01_Früh --write-bundle --screenshot docs/engineering/walkthroughs/img/ATT-10226_aftermath_verify.png --advance-jira` (`491` Android unit tests across `78` JUnit XMLs + `15` Python tests, diff-scoped `:app:detekt` `0` violations, safety linters, LoC budgets, `REQ-PRO-161` quality check, and SHA-256 `manifest.json` archived under `docs/engineering/test_evidence/tickets/ATT-10226/`).
- **Device / Emulator Check (`agent_emulator.py check-install-required` + Live Smoke Install)**: `INSTALL_REQUIRED=true` (triggered by `WorkoutRepository.kt` in `ui/aftermath/`, `0` UI/layout/string changes). Installed `:app:installPlayDebug` on `emulator-5554` (`Pixel_8_Android_15`), cold-launched `com.atrainingtracker.debug` (`Status: ok`, `CRASH_LOG_LEN=0`), and visually inspected [`ATT-10226_aftermath_verify.png`](img/ATT-10226_aftermath_verify.png) via `read_file` (`Rule 8.5`).
- **Living Documentation**: Promoted `REQ-UI-368`, `REQ-UI-449`, `REQ-UI-450`, `REQ-UI-454` and `TST-UI-331`, `TST-UI-449`, `TST-UI-450`, `TST-UI-454` to `[Verified]` and synchronized `docs/requirements.md` & `docs/tests.md`.
- **9-Language Localization**: `N/A — 0 string changes`.
