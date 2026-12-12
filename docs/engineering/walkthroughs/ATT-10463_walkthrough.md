# Verification Walkthrough: ATT-10463

**Ticket**: `ATT-10463` (`tier-a`, `3 SP`, Bug, Epic `ATT-166`) | **Target Release**: `V5.0.0` (Fix Version remains `None` until Joint Review/release)  
**Branch**: `feature/ATT-10463` (rebased on `sprint/2026-12-12_01_Früh`, Stage 6 Bounce 1/5 healed @ `7f164e3b`) | **Gate 3**: `ATT-10465` (`PASS`)  
**Requirements / Tests**: `REQ-FIL-081` (`.1`–`.4`, `[Verified]`) / `TST-FIL-081` (`.1`–`.4`, `[Verified]`)  
**Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-10463/`](../test_evidence/tickets/ATT-10463/)

---

## 1. Root Cause & Implemented Changes
During indoor/urban GNSS outages (e.g., Tübinger Weihnachtsmarkt `2026-12-11_164256`: 3 outages totaling `2,066.9 m` of phantom `STATIONARY` distance), `AttFusedHorizontalController.processWorldYawStep()` continued 50-Hz EKF prediction & `KinematicDistanceIntegrator.onKinematicStep()` at the frozen pre-outage `ekf.speedMps` (`~1.33 m/s`) because `onDecayZeroSpeed()` did not ZUPT the EKF and `forceStationaryPinning` was bypassed whenever `ekf.speedMps > 0.25`.

- **[`KinematicDistanceIntegrator.kt`](../../../app/src/main/java/com/atrainingtracker/banalservice/odometry/KinematicDistanceIntegrator.kt)** (`223 / 235` LoC): Added pure-Kotlin `STATIONARY_OUTAGE_GNSS_TIMEOUT_MS = 4_000L`, `UNCORROBORATED_GNSS_STALENESS_TIMEOUT_MS = 10_000L`, `OUTAGE_LOCOMOTION_POLL_INTERVAL_MS = 250L`, `isGnssFresh()`, and both `Boolean` and `inline` lazy `() -> Boolean` short-circuiting `shouldForceOutageZupt()` overloads (evaluating `isAnyWheelFreshlyMoving`, `forceStationaryPinning`, and `isGnssFresh(..., 10_000L)` strictly before invoking locomotion corroboration).
- **[`AttFusedCarriageCoordinator.kt`](../../../app/src/main/java/com/atrainingtracker/banalservice/devices/AttFusedCarriageCoordinator.kt)** (`457 / 1,500` LoC): Added lock-free `hasActiveLocomotionCorroboration()` (fresh hardware step rate or `<= 4 Hz` / `250 ms` throttled accelerometer running footstrikes; explicitly excluding sticky `SmartphoneImuCadenceEstimator.latestCadence`) and `clearLocomotionCorroborationCache()` (called on `reset()` and `onPauseResumed()`).
- **[`AttFusedHorizontalController.kt`](../../../app/src/main/java/com/atrainingtracker/banalservice/devices/AttFusedHorizontalController.kt)** (`869 / 875` LoC): Added `@Volatile` `lastFreshMovingGnssTimestampMs`, `outageZuptApplied`, `outageZeroSpeedPublished`, lazy short-circuiting `shouldForceOutageZupt(...)` delegation to `carriageCoordinator`, latched `shouldFreezeEkf` (`isStationary = true` predict + outside-lock `didZupt` zero-speed re-publish), cold-start-safe `forceOutageStationary = shouldFreezeEkf`, and wheel+locomotion-guarded (`forceFresh = true`) `onDecayZeroSpeed()` ZUPT. `AttFusedDevice.kt` (`660 / 1,500`) untouched.
- **[`OfflineTelemetryReplayHarness.kt`](../../../app/src/test/java/com/atrainingtracker/banalservice/replay/OfflineTelemetryReplayHarness.kt)** (`1,367 / 1,375` LoC): Symmetric `lastFreshMovingGnssMs`, `outageZuptApplied` (cleared on moving GNSS & moving `WHEEL`), lazy short-circuiting `shouldForceOutageZupt()` with `<= 4 Hz` (`250 ms`) throttled `hasActiveLocomotion()` (excluding sticky `latestCadence`), and `shouldFreezeEkf` parity.
- **SWE.3 / Living Docs**: Synced [`fusion_ekf.md`](../../architecture/detailed_design/fusion_ekf.md) (`v1.0.33`), aligned `REQ-FIL-081` (`v1.0.224`) & `TST-FIL-081` (`v1.0.249`) with fresh step/footstrike corroboration, synced `sysreq_live_tracking.md` (`v2.0.22`), `system_software_traceability.md` (`v2.0.24`), and master indexes (`docs/requirements.md` `v1.0.387` / `1567`, `docs/tests.md` `v1.0.388` / `1580`; `verify_requirement_governance.py` exit `0`). Localization parity: `N/A - 0 string changes`.

---

## 2. Verification Matrix (Stage 6 Bounce 1/5 Healed — Tier-1 Targeted + Real Telemetry Replay)
Executed on `7f164e3b` via `parallel_sprint_lock.py --verify-warm`:

| Suite / Check | Scope | Result | Measured Time / Key Metrics |
| :--- | :--- | :---: | :--- |
| `KinematicDistanceIntegratorTest` | `TST-FIL-081.1` (incl. lazy short-circuit) + existing | `5 / 5` PASS | `0.024 s` — Full `shouldForceOutageZupt()` `Boolean` & `() -> Boolean` matrix |
| `AttFusedDeviceTest` | `TST-FIL-081.1`, `.2` + existing | `21 / 21` PASS | `47.046 s` — 21-min stationary outage ZUPT `<= 5 s`, `0.0 m`, coarse-fix re-ZUPT, wheel tunnel & `> 15 s` runner underpass preserved, post-decay freeze |
| `OfflineTelemetryReplayHarnessTest` | `tstFil081_3` (synthetic + real `2026-12-11_164256`, `#47`, `#31`) | `1 / 1` PASS | **`86.31 s`** (down from **`916.7 s`** — **10.6× speedup**, zero 50-Hz ACF storm) |
| Contract Suites (`Architecture`, `DetailedDesign`, `InterfaceSignature`) | `TST-FIL-081.4` | `21 / 21` PASS | `7.091 s` total (`15/15` `5.409 s` + `3/3` `0.263 s` + `3/3` `1.419 s`); LoC ceilings & ABIs intact |
| Static Analysis & Governance | `:app:detekt`, `verify_requirement_governance.py` | PASS | `:app:detekt` `0` issues; `verify_requirement_governance.py` exit `0` (`0` errors) |
| Live Emulator Smoke (`emulator-5554`) | `:app:installDebug` + cold launch | PASS | `APP_PID=7747`, `CRASHES=NONE`; screenshot visually verified (`Rule 8.5`) |

**Total Tier-1 Targeted & Contract Android Unit Tests**: **`48 / 48` PASS** (`0` failures, `0` errors, `0` skipped) in **`140.5 s`** combined JUnit test time.

### Real Telemetry Replay Metrics (`2026-12-11_164256`, `#47`, `#31`)
- **Tübinger Weihnachtsmarkt (`2026-12-11_164256.phone_raw.csv.gz`, workout window `0..16,040 s` matching `.csv`; `16,041..18,504 s` is post-workout 24.8 km car drive)**:
  - Combined 3 GNSS outages (`799..935 s`, `3,800..5,090 s`, `15,670..15,756 s`): **`6.2 m`** (down from **`2,066.9 m`** live — **99.7% reduction**, `< 50 m`): `o1 = 6.2 m` (was `188.1 m`), `o2 = 0.0 m` (`o2Stat = 0.0 m`, was `1,712.0 m`), `o3 = 0.0 m` (was `166.8 m`).
  - Workout total (`0..16,040 s`): **`4,316.3 m`** (down from `6,092.6 m` live; **`-6.4%`** vs `4,610.9 m` polyline, well within `<= +15%` / `5,302.5 m`). *(Outside outages, live `SpeedAndLocationDevice.mIsStationaryPinned` held non-outage stationary distance to `11.1 m`; replay harness omits `mIsStationaryPinned` and reports `125.4 m` urban-canyon live-GNSS Doppler jitter).*
- **AC #3 Corpus Regression Guards (`REQ-FIL-074.3`)**:
  - `#47` (`2026-12-02_190618` shadowed rear-hip run): `dist = 5,340.6 m` (`5,203..5,416 m`), `spdSum = 5,250.8 m`, `j45 = 0`.
  - `#31` (`2026-12-02_060348` wheel-active bike): `dist = 1,950.2 m`, `maxJ = 7.54 m` (`<= 8.5 m`).

---

## 3. On-Device Visual Verification (`Rule 8.5`)
![ATT-10463 Emulator Smoke Launch](img/ATT-10463_smoke.png)
- Installed `app-debug.apk` on `emulator-5554` (`Pixel_8_Android_15`) inside `agent_emulator.py exec --ensure`, launched `com.atrainingtracker.debug/...MainActivityWithNavigation` (`APP_PID=7747`, `CRASHES=NONE`), and verified clean rendering via `read_file`.
