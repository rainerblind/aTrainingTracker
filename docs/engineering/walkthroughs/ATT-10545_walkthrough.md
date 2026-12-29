# Stage 5 Walkthrough: ATT-10545 — Foot Pod Multi-Second Saturation Spike Gating & ERTS Raw GNSS Isolation

**Ticket**: [ATT-10545](https://atrainingtracker.atlassian.net/browse/ATT-10545) | **Parent Epic**: [ATT-166](https://atrainingtracker.atlassian.net/browse/ATT-166) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Requirements**: `REQ-FIL-088` (`.1`–`.4`, `[Verified]`) | **Tests**: `TST-FIL-088` (`.1`–`.4`, `[Verified]`) | **Gate 3**: `ATT-10571` (`PASS`)  
**Branch**: `feature/ATT-10545` *(intact, unmerged pending Stage 6 Cold Review)* | **Date**: 2026-12-15 | **Author**: AI Agent 1 (`--as agent1`)

---

## 1. Summary of Changes & LoC Budget Compliance
* **`FootPodSpeedFreshnessTracker.kt`** (`458 / 460` plan ceiling, cap `800`): Added `C^0`-continuous cadence-aware step-length plausibility (`2.20..2.55 m/step`, `>= 45 strides/min`, `> 140` steps/min auto-norm, IMU `fallbackCadenceSpm`), GNSS innovation gate (`max(2.2g, g+3.0)` for `g >= 0.5`), `2.5 s` post-burst tail recovery (`max(1.5*ref, ref+1.2)`), burst-idle `classifySlotLocked`, indoor `updateSlotDistanceLocked` burst suppression, and idempotent 4-pass `sanitizeErtsFootPodSeries()`.
* **`AttFusedFootPodCoordinator.kt`** (`145 / 165`, cap `800`) & **`AttFusedHorizontalController.kt`** (`1,019 / 1,025`, cap `1,500`, `28/30` non-private funcs, `0` new `@Suppress`, post-rebase on `ATT-10548`): Wired lock-free `currentFreshTrustedGnssSpeedMps(monoMs)` lambda and `host.currentImuCadenceStridesPerMin()` into `tracker.recordSpeed()`.
* **`ExtendedRtsOdometrySmoother.kt`** (`1,266 / 1,280`, cap `1,285`): Added trailing default `footPodCadenceSpm: Double? = null` on `RawOdometrySample` and forwarded `segPodCad` to `sanitizeErtsFootPodSeries()`.
* **`ErtsFootPodOdometryHelper.kt`** (`474 / 480`, cap `800`) & **`ErtsPostWorkoutRecomputer.kt`** (`1,453 / 1,475`, cap `1,500`): Added `RawGnssColumnsCapture` preferring immutable raw GNSS (`GPS -> Google Fused -> null` per row once raw columns active on `att_fused` or external-speed workouts), workout-level canonical fallback, and `hasCanonicalGnssFix` parity across `bindColumnValue()`, `updateWorkoutSummaries()`, and `updateExtrema()`.
* **Strict `0`-Diff Invariants**: `AttFusedDevice.kt` (`757`), `UnicycleOdometryEkf.kt` (`998`), `ItpmsLocationBridge.kt` (`266`), `DirectedGnssBaselineEstimator.kt` (`259`); `0` UI/string/DB schema changes (`N/A - 0 string changes`).
* **Living Docs & SWE.3 Sync**: Promoted `REQ-FIL-088` (`req_tracking_cockpit_part4.md` `v1.0.19`) & `TST-FIL-088` (`tst_tracking_cockpit_part3.md` `v1.0.21`) to `[Verified]`; synced `docs/architecture/detailed_design/fusion_ekf.md` (`v1.0.48`) and master indexes.

---

## 2. Gate 3 Mandatory Guardrails (`G1`–`G5`) Verification
* **`G1` (ERTS Raw GNSS Dropout Isolation & `updateExtrema` Parity)**: Once raw paired `(LAT, LON)` or `SPEED_mps` columns are active (`> 0` valid rows), `RawGnssColumnsCapture.applyToRows()` stops at `GPS -> Google Fused -> null` per row (canonical fallback is strictly workout/schema-level). `hasOutputGnssFix(row)` consistently checks `(hasRawFix || row.hasCanonicalGnssFix)` across `bindColumnValue()`, `updateWorkoutSummaries()` polyline, and `updateExtrema()` START/END. Verified in `ErtsFootPodOdometryHelperTest` & `ErtsPostWorkoutRecomputerTest` (row 36 dropout + row 0 `REQ-FIL-017.8` pre-fix `NULL`).
* **`G2` (`FootPodSpeedFreshnessTracker` Recovery & `> 12 m/s` Lifecycle)**: `acceptPosLocked()` and `handleZeroLocked()` clear `s.hardRejTs = Long.MIN_VALUE` for immediate `SLOT_MOVING` recovery on `2.20 m/s`; soft 1-tick `isSpikeLocked()` never sets `hardRejTs` (`TST-FIL-086.1` preserved); `speedMps > 12.0` calls `markHardRejectedLocked()` inside the lock; stale/non-finite/`<= 0` pod cadence falls back to `fallbackCadenceSpm`. Verified in `FootPodSpeedFreshnessTrackerTest`.
* **`G3` (Indoor Distance Spike Suppression)**: `updateSlotDistanceLocked()` advances `lastDistM` and `lastDistTs` while returning `0.0` during active hard-rejection or step-length violation, eliminating catch-up jumps and false flat-distance stalls. Verified in `FootPodSpeedFreshnessTrackerTest`.
* **`G4` (Lock-Free GNSS Lambda Overflow Guard)**: `AttFusedHorizontalController.currentFreshTrustedGnssSpeedMps()` explicitly guards `ts != Long.MIN_VALUE && spd.isFinite() && (monoMs - ts) in 0L..STALE_PACKET_TIMEOUT_MS`. Verified cold-start before first GNSS fix in `AttFusedDeviceTest`.
* **`G5` (Dual-Call Sanitizer Idempotence)**: `sanitizeErtsFootPodSeries()` tracks `newlyMasked` per invocation so Pass C & Pass D never erode valid anchors bordering pre-existing `NaN` gaps across double invocation (`ErtsFootPodOdometryHelper` + `ExtendedRtsOdometrySmoother`). Verified in `FootPodSpeedFreshnessTrackerTest`.

---

## 3. Verification Scope, Test Results & Evidence Bundle
* **Targeted Tier 1 Unit & Contract Verification (`./gradlew :app:testPlayDebugUnitTest --rerun --tests ...`, `123/123 PASS`, `0` fail, `0` skip, `0` new Kotlin compiler warnings)**:
  * `FootPodSpeedFreshnessTrackerTest` (`4/4` PASS — `TST-FIL-086.1`, `.4`, `TST-FIL-088.1`, `.2`)
  * `AttFusedDeviceTest` (`30/30` PASS — incl. `TST-FIL-088.4` `2026-12-14_164520` `idx 2658–2730` live replay: `MAX speed < 3.5 m/s`, `max GPS err < 10 m`, zero `35 m` snapback)
  * `ExtendedRtsOdometrySmootherTest` (`32/32` PASS — incl. `TST-FIL-088.2`)
  * `ErtsFootPodOdometryHelperTest` (`2/2` PASS — `TST-FIL-086.3`, `TST-FIL-088.3`)
  * `ErtsPostWorkoutRecomputerTest` (`33/33` PASS — incl. `TST-FIL-088.3`/`.4` full SQLite + ERTS + Running Dynamics + `ExtremumValues` replay: `MAX SPEED_mps < 3.5 m/s`, `MAX STEP_LENGTH < 1.35 m`, raw columns byte-identical, `TST-FIL-084.3`/`086.3` green)
  * `ArchitectureConformanceContractTest` (`16/16`), `DetailedDesignParityContractTest` (`3/3`), `InterfaceSignatureDriftContractTest` (`3/3`)
* **Static Analysis & Governance**: `:app:detekt` (`0` issues), `verify_requirement_governance.py` (`PASS`), `check_static_analysis_baselines.py --require-pmd` (`PASS`), and `auto_gate.py --ticket ATT-10545 --tier tier-a --write-bundle --advance-jira` evidence stored in `docs/engineering/test_evidence/tickets/ATT-10545/`.
* **Device Check**: `N/A — Pure-Kotlin EKF/ERTS math & database recomputer (0 UI/Compose/resource/manifest changes)`; verified deterministically on JVM/Robolectric against the real `2026-12-14_164520` (`idx 2658–2730`) burst profile.
