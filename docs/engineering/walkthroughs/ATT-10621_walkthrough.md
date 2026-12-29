# Stage 5 Walkthrough: ATT-10621 — Off-Center Front Waist-Belt `GROUND_CONTACT_BALANCE_att_fused` (`Mode B-Comp`)

- **Ticket**: `ATT-10621` (`tier-a`, `severity-major`, `3 SP`, Epic `ATT-166`, Target Release `V5.0.0`, Gate 3 `ATT-10723` PASSED)
- **Requirements / Tests**: `REQ-FIL-089` (`v1.0.41`, `[Verified]`) / `TST-FIL-089` (`v1.0.49`, `[Verified]`)
- **Localization Parity**: `N/A - 0 string changes`

## 1. Root Cause & Implemented Solution
- **Root Cause**: On real Pixel 10 front waist-belt session `2026-12-16_182445`, `RUN_WAIST_HIP` (`94.9%`, `3,997 s`) and pelvic yaw `omega_Up` (`96.4%`, `wR1 = -0.923`, `wAlt = 1.000`) were clean, but a ~7–11 cm lateral offset from the midline coupled antisymmetric pelvic-roll angular acceleration (`d(omega_horiz)/dt`, `r = -0.793`) into vertical acceleration via Euler's rigid-body law `a_phone,z = a_COM,z + k · alpha_horiz`, inflating raw asymmetry (`apkAsym = 0.443`, `ampAsym = 0.348`, `offCpl = 0.183`), rejecting `99.85%` of strides (`6 s`), and biasing uncompensated `midFlankGctMs` by `-4.05%`.
- **Implemented Components** (100% magnetometer-free, zero-allocation 100 Hz hotpath, all Gate 3 guardrails enforced):
  1. `WaistBeltLeverArmCompensator.kt` (`250 / 250` LoC): `3` `8.0 Hz` gyro LPFs with `hasPrevGyro` + `8`-sample settle guard, `100 Hz` horizontal angular acceleration rings `alpha_horiz = alpha - (alpha · u) * u`, leaky opposite-foot ridge RLS (`decay = 0.98`, `ridge = 1500.0`, `det <= 1e-9` & per-pair finite pre-checks), explicit `k ⊥ e_Up` projection before `|k| <= 0.14 m` clamp, and reconstructed `a_COM,z` with verified both-flank `<= 0.0` sub-sample `compZeroCrossMs`.
  2. `SmartphoneGroundContactBalanceEstimator.kt` (`519 / 520` LoC): secondary `Mode B-Comp` (`MODE_B_COMP = 4`, strictly when `!modeALatched && !modeBSymLatched`), causal 1-step-delayed opposite-foot `dtAfterMs` (`[240, 900] ms`) strictly attributed to `prevCompIsLeft` across both 20-step rings and 8-step output rings, growing-to-`167` `|crossBiasEma| <= 1.15/1.35%` cross-modal gate, `|k| >= 0.02 m`, `0.5 * (bal(compZeroCrossMs) + bal(dtAfterMs))`, bounded `MB_COMP_MAX_CONSECUTIVE_MISSES = 8` invalid-pair staleness unlatch guard (`compPairMissCount` + `clearCompPairRings()`, clearing side windows to `null` and requiring fresh `>= 16` valid pairs to re-latch; Stage 6 Bounce 1/5 heal), 4-ring side clear on mode switch, and full compensator/ring reset on invalidation/gap. Mode A, Mode B-Sym, and Mode B-WorldLat preserved intact.
  3. `SmartphoneRunningDynamicsEstimator.kt` (`549 / 560` LoC): passes `historyStanceMps2` & `totalPushed` to `balanceEstimator.onCompletedStance(...)` and exposes `isBalanceModeBCompLatchedForTest()`.
  4. **SWE.2 / SWE.3 / Traceability**: Registered `WaistBeltLeverArmCompensator` in `docs/architecture.md` (`v1.0.118`), `docs/architecture/detailed_design/fusion_ekf.md` (`v1.0.55`), and `docs/system/system_software_traceability.md` (`v2.0.69`).

## 2. Verification Summary (`119/119 PASS`, `:app:detekt` `0`)
| Suite / Check | Result | Key Evidence |
| :--- | :---: | :--- |
| `SmartphoneRunningDynamicsEstimatorTest` | `16/16 PASS` | `TST-FIL-089.1/.2` Mode B-Sym, Mode B-Comp (`52%`/`48%` within `±0.8%`), mode-switch clear, non-rigid bias & zero-gyro rejection, invalidation + `> 500 ms` gap reset, and mid-run single-foot reconstruction-loss `8`-stance staleness unlatch & `48%` re-latch |
| `OfflineTelemetryReplayHarnessTest` (`TST-FIL-089.3`, `TST-FIL-080.3`, `TST-FIL-067.4`) | `3/3 PASS` | Always-on centered + roll-coupled synthetic replays + 8 real Pixel 10 captures below |
| `AttFusedRunningDynamicsTest`, `PolarH10RunningDynamicsEstimatorTest`, `ErtsRunningDynamicsRecomputerTest` + 15 adjacent RD suites | `78/78 PASS` | Zero regressions in VO, GCT, Polar H10, ERTS, FIT, UI, settings, priority |
| `ArchitectureConformanceContractTest` (`16/16`), `DetailedDesignParityContractTest` (`3/3`), `InterfaceSignatureDriftContractTest` (`3/3`) | `22/22 PASS` | LoC ceilings, SWE.2/SWE.3 parity, zero ABI drift |
| `:app:detekt` | `0 issues` | Clean static analysis across all new/modified Kotlin units |
| `:app:assemblePlayDebug` + `emulator-5554` smoke | `PASS` | Installed `app-play-debug.apk` (`com.atrainingtracker.debug`), launched cleanly (`APP_PID=24210`, `CRASH_LINES=0`) |

## 3. Real Pixel 10 Corpus Benchmark Results (`OfflineTelemetryReplayHarnessTest`)
| Session | Coverage | Phone vs Polar H10 | Bias | MAE | Leaks / Stop & Walk |
| :--- | :---: | :---: | :---: | :---: | :--- |
| **`2026-12-16_182445`** *(target, was `0.15%`)* | **`78.6%`** (`3091/3935`, `>= 70%`) | `50.79%` vs `51.00%` (`110` bins) | **`-0.22%`** | **`0.73%`** (`<= 1.5%`) | **`0` leaks; `0` stop (`18:43:52–18:44:05`), `0` walk (`18:51:49–18:53:53`)** |
| `2026-12-12_135458` | `87.0%` (`3261/3749`, `>= 70%`) | `51.02%` vs `50.88%` (`118` bins) | `+0.14%` | `0.93%` (`<= 1.2%`) | `0` leaks |
| `2026-12-14_164520` | `86.0%` (`3395/3948`, `>= 60%`) | `51.44%` vs `51.09%` (`125` bins) | `+0.35%` | `0.92%` | `0` leaks |
| `2026-12-09_195501` (`#9`) | `80.5%` (`2749/3417`, `>= 50%`) | `50.18%` vs `50.64%` (`102` bins) | `-0.47%` | `0.81%` | `0` leaks |
| `2026-12-07_173436` (`#8`, Mode A) | `95.1%` (`3297/3466`) | `50.14%` vs `50.80%` (`r = 0.635`) | `-0.66%` | `0.79%` | `0` leaks (Mode A intact) |
| `2026-12-02_190618` (`#47`, Mode A) | `2313` rows | `50.54%` | — | — | `0` leaks (Mode A intact) |
| `2026-11-26_162202` (`#55` off-center) | `4.58%` (`106/2312`, `< 5%`) | Suppressed | — | — | Off-center bias guard intact |
| `2026-11-30_180637` (`#46` handheld) | `0` rows | Suppressed | — | — | `0` emissions |

## 4. Evidence Bundle
- SHA-256 evidence bundle written to `docs/engineering/test_evidence/tickets/ATT-10621/` via `tools/auto_gate.py --ticket ATT-10621 --tier tier-a --base-ref sprint/2026-12-18_02_Spät --write-bundle --advance-jira`.
