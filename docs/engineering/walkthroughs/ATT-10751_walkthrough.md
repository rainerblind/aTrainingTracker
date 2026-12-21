# Stage 5: Verification & Walkthrough — ATT-10751: ERTS Offline DEM/KnownLocation Anchoring, Pocket Wave Rejection & Auto-Pause Continuity

**Ticket**: `ATT-10751` (`3 SP`, `Bug`, `severity-major`, `tier-a`) | **Epic**: `ATT-166` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-21_01_Früh` | **Requirement**: `REQ-FIL-096` (`[Verified]`) | **Test Spec**: `TST-FIL-096` (`[Verified]`)  
**Branch**: `feature/ATT-10751` | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-21 | **Gate 3**: `ATT-10814` (`PASS`)  
**Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-10751/manifest.json`](../test_evidence/tickets/ATT-10751/manifest.json)

---

## 1. Summary of Implemented Changes
1. **2-Step SQL-Filtered `ElevationCache` Lookup (`REQ-FIL-096.1`)**: Added `@Synchronized fun getNearestDemCacheItem(latE5, lonE5, toleranceE5 = 20)` in `ElevationCacheDatabaseManager.kt` (`668 / 1,500` LoC, `0` schema changes) querying `source = SOURCE_DEM_CACHE AND abs(altitude) >= 1e-4` (exact `0` -> widened `20`, `toleranceE5 <= 0` guard, `cursor.use {}`) so closer `ROUTE_SEED`/`SEGMENT_SEED`/corrupt `0.0 m` rows never shadow valid DEM cells.
2. **Unconditional Pass 3 Fail-Closed `KnownLocations` Anchoring (`REQ-FIL-096.1`)**: Added `resolveOfflineDemAndKnownLocationReferences()` in `ErtsDemReferenceResolver.kt` (`247 / 1,500` LoC, preserving existing 3-arg/5-arg `resolveOfflineDemElevations()` ABI) wired post-cursor-close in `ErtsPostWorkoutRecomputer.kt` (`1,489 / 1,492` LoC). Pass 3 runs across all valid GNSS rows (even on 100% `.hgt`, passing `localDem`) via fail-closed `KnownLocationCalibrationPolicy.evaluate()` with deterministic multi-match tie-break (distance -> authoritative -> `hitCount` -> null-safe `name.orEmpty()` -> `id`).
3. **`BIKE_FRONT_POCKET` Pocket-Wave Rejection & Plateau/Bridge Protection (`REQ-FIL-096.2`)**: Raised `PhoneCarriageMode.BIKE_FRONT_POCKET.profile.ertsBaroVarianceM2` to `4.5 m²` (`262 / 1,500` LoC, preserving `rBaroM2 = 2.0` and `hb < jb < fp`). In `ExtendedRtsAltitudeSlopeSmoother.kt` (`1,485 / 1,500` LoC), added $O(N \cdot W)$ DEM-cliff & reset-partitioned baro/DEM anomaly detection (`computePocketWaveExtraVarM2()` requiring both `|diff - ±90s median| > 1.5 m` and same-sign timestamp-anchored `baroChord(±[20,60]s)` excursion, inflating `effectiveVarBaro` up to `400 m²` and scaling `q_g * 0.15x`), a 60 s `DemCliffLatch` for urban DEM plateaus, and smooth-bridge DEM artifact scaling when `|diffAnom| > 3.0 m` over flat baro.
4. **Non-Suppressed Init, Transitive Anchoring & Exact Auto-Pause Continuity (`REQ-FIL-096.1`, `REQ-FIL-096.3`)**: Added `KNOWN_LOCATION_ANCHOR_VAR_M2 = 1.0 m²`, non-suppressed tick-0 `effectiveReferenceAltitude()` init, transitive `hasNonGpsAnchor` GPS suppression across same-location pause chains (retaining carried covariance), non-GPS boundary reference preference + mixed DEM/GPS `25.0 m` pause tolerance (retaining strict `10.0 m` for DEM-to-DEM or `pauseDispM == null`), exact `p[0][0] = max(1e-4, prevEndAltVarM2)` (`min(0.25, ...)` when equilibrating), and `curr.hasBaroResetStep`-decoupled elevation RTS (retaining `!next.hasBaroResetStep`).

---

## 2. Verification & Static Analysis Results
* **Tier-1 Targeted Unit, Replay & Contract Suites (`157/157 PASS`, `0` failures, `0` skipped — `--rerun` under `parallel_sprint_lock.py`)**:
  * `ElevationCacheDatabaseManagerTest`: **`15/15 PASS`** (`TST-FIL-096.1` 2-step widened SQL filter, `toleranceE5 <= 0`, seed/corrupt-zero immunity).
  * `ErtsDemReferenceResolverTest`: **`2/2 PASS`** (`TST-FIL-096.1` unconditional Pass 3, fail-closed policy, tie-break incl. nullable `name`, `SDK_INT == 0`; `TST-FIL-094.3` non-regression).
  * `ExtendedRtsAltitudeSlopeSmootherTest`: **`34/34 PASS`** (`TST-FIL-096.2` `+5.7 m` pocket wave within `±1.5 m` & `< 4%` slope, `40 s` `+12 m` urban DEM plateau & `-15 m` smooth bridge `< 2.0 m` span / `< 5%` slope, `+20.2 m` reset isolation, `+8%` climb `>= 90%`; `TST-FIL-096.3` tick-0 suppressed GPS, baker pause `<= 0.5 m`, mixed `12 m` GPS resume, 3-segment transitive chain, ski-lift `+100 m` relocation; `TST-FIL-060`/`076`/`093` non-regression).
  * `ErtsPostWorkoutRecomputerTest`: **`39/39 PASS`** (`TST-FIL-096.4` modeled `2026-12-19_085437` & `2026-12-20_095929` meeting every AC-1/AC-2 threshold + `REQ-FIL-017.3` raw-column byte-immutability + `try/finally` DB cleanup; `TST-FIL-094.3` & `TST-FIL-095.*` non-regression).
  * `PhoneCarriageClassifierTest`: **`42/42 PASS`** | `OfflineTelemetryReplayHarnessTest`: **`3/3 PASS`** (`TST-FIL-085.4`, `TST-FIL-093.4`, `TST-FIL-094.4`).
  * `ArchitectureConformanceContractTest`: **`16/16 PASS`** | `DetailedDesignParityContractTest`: **`3/3 PASS`** | `InterfaceSignatureDriftContractTest`: **`3/3 PASS`**.
* **Static Analysis & Governance**:
  * `:app:detekt`: **`PASS` (`0` issues)**.
  * `check_static_analysis_baselines.py --require-pmd --base-ref sprint/2026-12-21_01_Früh`: **`PASS`** (`detekt=8168`, `lint=128`, `0 Recycle`, `pmd=60 <= 62`).
  * `verify_requirement_governance.py`: **`PASS` (`0` errors)**; SWE.3 `fusion_ekf.md` (`v1.0.63`) & `persistence_managers.md` (`v1.0.23`) synced; Localization: `N/A - 0 string changes`; UI/Emulator: `N/A - non-UI backend ERTS/DB ticket`.

---

## 3. Handoff for Stage 6 Cold Review
`feature/ATT-10751` is preserved intact (not merged to `sprint/2026-12-21_01_Früh`) with SHA-256 evidence bundle written via `tools/auto_gate.py --ticket ATT-10751 --tier tier-a --write-bundle --advance-jira` for independent Stage 6 Second-Vendor Anthropic Claude Cold Review.
