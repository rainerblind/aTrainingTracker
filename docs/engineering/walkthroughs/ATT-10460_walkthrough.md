# Walkthrough: ATT-10460 — Post-Workout Raw-Sidecar Pocket-PDR & Huber-IRLS RTS Trajectory Refinement

- **Jira**: `ATT-10460` (Epic `ATT-166: Filtering`, `tier-a`, Target Release `V5.0.0`, Gate 3 `ATT-10526` `PASS`)
- **Requirements / Tests**: `REQ-FIL-084` (`.1`–`.4`) / `TST-FIL-084` (`.1`–`.4`) — `[Verified]`
- **Localization Parity**: `N/A - 0 string changes` (zero UI, settings, or SQLite schema changes)
- **Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-10460/`](../test_evidence/tickets/ATT-10460/)

## 1. Delivered Architecture & File LoC Summary
1. **`PhoneRawTelemetryReader.kt`** (`205 / 230` LoC): Added `streamRowsWhile(..., onRow: (PhoneRawTelemetryRow) -> Boolean)` halting GZIP inflation immediately once `onRow` returns `false` (skipping trimmed post-workout drive tails in `O(1)` heap).
2. **`RawSensorSidecarFiles.kt`** (`162 / 185` LoC): Added `resolvePhoneRawSidecar(context, fileBaseName)` with `.tmp` crash salvage isolated from Polar sidecar recovery.
3. **`TridiagonalHuberRtsSolver.kt`** (`210 / 220` LoC): Pure-Kotlin $O(N)$ cancellation-free Schur-complement SPD Thomas Huber-IRLS solver (`n_irls = 6`, `huber_k = 2.0`, `w_odom = 1e4` hard ZUPT stability across 10,000+ epochs, `len == 1` & zero-GNSS block `solvedMask = false` fallback, `dt > 5 s` pause decoupling).
4. **`RawSidecarPdrRtsRefiner.kt`** (`646 / 650` LoC): Streams `.phone_raw.csv.gz` (`ACC`/`ROTVEC`/`GYRO`/`GNSS`/`WHEEL`) directly through `ImpactGatedAttitudeEstimator` + `PocketWalkingPdrEstimator` into `< 2 MB` 1-Hz arrays (`750 ms` non-causal centering, quaternion `body_Z` `atan2(r12, r02)` circular yaw, IMU-only clock anchoring & authentic `GNSS` `epochMs` outage isolation), fits straight-chord bounded walking speed + per-pause `wrapPi`-unwrapped `theta(t)` (`±180 s` rolling median), solves via `TridiagonalHuberRtsSolver`, composes/falls back seamlessly with `ExtendedRtsOdometrySmoother`, and provides mixed-mode `isRefinedDistanceSane()`.
5. **`ErtsPostWorkoutRecomputer.kt`** (`1,481 / 1,500` LoC, `+2` net lines): Delegates odometry refinement to `RawSidecarPdrRtsRefiner.smoothOrRefine()` and PDR distance validation to `isRefinedDistanceSane()`, preserving `REQ-FIL-017.3` raw-column immutability, `REQ-FIL-017.5` `false` opt-in default, `REQ-FIL-017.8` leading/trailing `NULL` integrity, and `ExtendedRtsAltitudeSlopeSmoother`.

## 2. Verification & Empirical Corpus Results
- **Targeted Unit & Architectural Contract Suites (`63 / 63 PASS`, `0` failed, `0` skipped)**:
  - `RawSidecarPdrRtsRefinerTest` (`3/3`, `TST-FIL-084.1/.2/.4`)
  - `PhoneRawTelemetryReaderTest` (`4/4`, `TST-FIL-084.2`)
  - `ErtsPostWorkoutRecomputerTest` (`31/31`, `TST-FIL-084.3`)
  - `PocketWalkingPdrEstimatorTest` (`3/3`), `ArchitectureConformanceContractTest` (`16/16`), `DetailedDesignParityContractTest` (`3/3`), `InterfaceSignatureDriftContractTest` (`3/3`)
- **Static Analysis**: `:app:detekt` (`0` findings), `:app:pmdMain` (`58` baseline, `0` new), `verify_requirement_governance.py` (`PASS`).
- **Tübinger Weihnachtsmarkt Real Corpus (`2026-12-11_164256.phone_raw.csv.gz`, `16,041` walk epochs)**:

| Metric | Live ATT Fused | Refined Pocket-PDR + Huber-IRLS RTS | AC #1 Target | Status |
| :--- | :---: | :---: | :---: | :---: |
| Total Distance | `7,660.0 m` | **`4,536.7 m`** (`imuWalk = 4,777.3 m`) | `4,228..4,673 m` (`4,450 ± 5%`) | **PASS** |
| Standstill Drift | `932.5 m` | **`2.58 m`** | `< 10.0 m` | **PASS** |
| Jumps `> 10 m/s` (max) | `18` (`178.5 m`) | **`0`** (`max 1.55 m`) | `0` | **PASS** |
| Clean-GPS (`acc <= 8 m`) Median Residual | — | **`1.98 m`** | `<= 2.5 m` | **PASS** |
| Outage 1 (`136 s` underpass) Median Err vs GF | Frozen jump | **`10.44 m`** | `< 15.0 m` | **PASS** |
| Outage 2 (`21.5 min` indoor) Endpoint Err vs GF | `+1,720 m` fake | **`7.74 m`** (`204.1 m` walked) | `< 15.0 m` | **PASS** |
| Outage 3 (`86 s` underpass) Median Err vs GF | Frozen jump | **`4.25 m`** | `< 15.0 m` | **PASS** |

- **Non-Target Isolation (`#31` cycling: `494` samples / `1,978.0 m`; `#47` running: `2,529` samples / `4,851.2 m`)**: Full real workouts AND streaming `BSportType.UNKNOWN` sidecar runs (`WHEEL` & waist-belt guards) yield `usedRawSidecarPdr == false` and bit-for-bit identical delegation to `ExtendedRtsOdometrySmoother`.

## 3. Living Documentation Sync
- Promoted `REQ-FIL-084` (`docs/requirements/req_tracking_cockpit_part4.md` v1.0.3) and `TST-FIL-084` (`docs/tests/tst_tracking_cockpit_part3.md` v1.0.3) to `[Verified]` and synced indexes (`docs/requirements.md`, `docs/tests.md`).
- Grounded `RawSidecarPdrRtsRefiner.kt` & `TridiagonalHuberRtsSolver.kt` in `docs/architecture/detailed_design/fusion_ekf.md` (v1.0.38), `docs/architecture.md` (v1.0.107), `docs/system/sysreq_live_tracking.md` (v2.0.32), and `docs/system/system_software_traceability.md` (v2.0.36).
