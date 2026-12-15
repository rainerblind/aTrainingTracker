# Stage 1: Problem Domain & Root Cause Analysis — ATT-10480: Fix Smartphone Waist-Belt `GROUND_CONTACT_TIME` Uphill/Low-Amplitude Collapse & Inverted Speed/Slope Correlation

**Ticket**: `ATT-10480` (`3 SP`, `Bug`, `tier-a`) | **Epic**: `ATT-166` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-14_01_Früh` | **Branch**: `feature/ATT-10480` | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-14

---

## 1. Forensic Telemetry Evidence & Root Cause Analysis
Field trail run `2026-12-12_135458` (Workout `8486`, Pixel 10 front waist belt, `n = 3,754 s`) exposed a `−30.3 ms` mean GCT bias (`214.0` vs H10 `244.4 ms`), severe uphill collapse (`192–208 ms` vs H10 `246–261 ms`, `−50..−63 ms`), and inverted speed/slope correlations (`r(GCT, speed) = +0.459` vs H10 `−0.405`; `r(GCT, slope) = −0.574` vs H10 `+0.248`; `r(ATT, H10) = −0.138`) while `VERTICAL_OSCILLATION` tracked H10 closely (`r = +0.930`).

Independent forensic replay across all 3 archived paired Pixel 10 + Polar H10 hilly runs (`aTrainingTracker_raw_telemetry`) reproduced the exact same failure across **both** front and rear waist carriage:
* **`2026-12-09_195501` (`#9` front hip pocket, `n = 3,427 s`)**: `bias = −21.3 ms`, `MAE = 22.3 ms`, `upErr = −27.8 ms` vs `dnErr = −11.0 ms`, inverted `r(GCT, speed) = +0.299` (H10 `−0.065`) and `r(GCT, slope) = −0.522`. Uphill (`VO = 6.31 cm`): `aPeak = 11.8`, `fl8 = −6.99` (`flRaw = −7.21`) -> `thr = −4.73 m/s²` (`−0.48 g`); downhill (`VO = 8.48 cm`): `aPeak = 18.9`, `fl8 = −10.76` -> `thr = −7.20 m/s²` (`−0.73 g`).
* **`2026-11-26_162202` (`#55` Salomon front belt, `n = 2,296 s`)**: `bias = −9.9 ms`, `MAE = 15.4 ms`, `upErr = −17.4 ms` vs `dnErr = −5.9 ms`, inverted `r(GCT, speed) = +0.369` (H10 `−0.172`), `r(GCT, slope) = −0.188` (H10 `+0.065`), `r(ATT, H10) = +0.091`.
* **`2026-12-07_173436` (`#8` rear hip pocket, elastic whip `hi = 1.0`, `n = 3,482 s`)**: `bias = +0.0 ms`, `MAE = 8.0 ms`, yet still inverted `r(GCT, speed) = +0.192` (H10 `−0.158`), `r(GCT, slope) = −0.396` (H10 `−0.018`), `upErr = −5.4 ms` vs `dnErr = +4.5 ms` (`fl8 = −11.93` uphill vs `−16.33` downhill).
* **True Root Cause (`SmartphoneRunningDynamicsDsp.kt:285`)**: `threshold = floor + 0.12 * (aPeak - floor) = 0.88 * floor + 0.12 * aPeak` couples the crossing level linearly to both the shallow uphill flight trough (`floor > −g`) and sub-freefall downhill/elastic-whip overshoot (`floor < −g`) plus `aPeak`. Uphill minimal-flight running raises `floor` to `−6.0..−7.5 m/s²`, lifting `threshold` into the rounded propulsion shoulder (`+100..+140 ms`) and collapsing GCT; downhill high-bounce/whip deepens `floor` to `−10.8..−16.3 m/s²`, lowering `threshold` and widening GCT — reversing the physiological speed/slope sign.

---

## 2. Independent Peer Review & Verification (4-Augen-Prinzip — Rules 69 & 70)
Audited `SmartphoneRunningDynamicsDsp.kt` (`468` LoC, `11/30` non-private funcs), `SmartphoneRunningDynamicsEstimator.kt` (`524` LoC), `SmartphoneGroundContactBalanceEstimator.kt` (`314` LoC), `AttFusedRunningDynamicsController.kt` (`262` LoC), `PolarH10RunningDynamicsEstimator.kt` (`636` LoC), `ErtsRunningDynamicsRecomputer.kt` (`295` LoC), `SmartphoneRunningDynamicsEstimatorTest.kt` (`877` LoC), and `OfflineTelemetryReplayHarnessTest.kt`:
1. **Hypothesis Stress-Test — Why Higher Cutoff (`12–15 Hz`), Zero-Crossing & Jerk Failed**:
   * **Not `8.0 Hz` LPF smearing**: On `#9` uphill, raw 100-Hz `flRaw = −7.21 m/s²` nearly equals `8.0 Hz` `fl8 = −6.99 m/s²` (`fl12 = −7.19`, `fl15 = −7.22`). Raising `STANCE_LPF_HZ` to `12–15 Hz` or `3-tap` **worsened** `#9` uphill collapse (`−27.8 -> −33.6 ms`) and broke `#8` (`bias +8.0..+12.9 ms`, `MAE 11.5..14.9 ms`) because rear-hip stance contains a mid-stance dip (`+2.8 m/s²` at `8 Hz` vs `−1.0 m/s²` at `12–15 Hz`) that splits stance.
   * **Zero-crossing SM inversion & max-jerk failed**: Front-belt impact kurtosis narrowed `w0` (`−51..−70 ms` bias on `#9`/`#55`, `+38 ms` on `#8`); max-jerk collapsed `−96..−102 ms` (`n = 30` on `#8`).
2. **Verified Physics-Anchored Solution (Retaining `8.0 Hz` `stanceLpf` & `StanceDetectionResult`)**:
   * Decouple `threshold` from `aPeak` and anchor the reference floor to physical free-fall `−g` (`−9.80665 m/s²`) with `C^0`-continuous sub-freefall whip attenuation (`effectiveFloor = -g` if `floor >= -g`, else `-g + (1 - 0.62) * (floor + g)`), `target = 0.755 * effectiveFloor`, bounded strictly to `[floor + 0.060 * amplitude, aPeak - 0.5]`.
   * **Empirical Verification (3 Real Paired Runs + Synthetic)**: `#9`: `bias −21.3 -> +1.3 ms`, `MAE 22.3 -> 10.9 ms` (`−51%`), `rV +0.299 -> −0.247`, `rSlp −0.522 -> +0.055`, `rH10 = +0.364`; `#8`: `bias = −2.2 ms` (`<= 3.0 ms` `REQ-FIL-079.1`), `MAE 8.0 -> 6.5 ms`, `rH10 +0.207 -> +0.344`, `rV +0.192 -> −0.169` (matches H10 `−0.158`); `#55`: `bias = +13.5 ms` (`<= 15.0 ms` `REQ-FIL-067.4`, `mean = 266.4 ms` in `[235, 270]`), `MAE = 15.7 ms`, `rH10 +0.091 -> +0.117`, `rV +0.369 -> −0.077`, `rSlp −0.188 -> +0.118`; synthetic spring-mass `[290, 250, 200] ms`: `−14.2 / −7.6 / +0.4 ms` (`<= ±15 ms`); asymmetric GCTB: `51.47%` (`52.0 ± 0.8%`); synthetic hilly trail: `rTruth = +0.990`, `rSpd = −0.973`, `rSlp = +0.966`.
3. **Orientation Invariance & Caller Audit**: `quaternionWorldUpX/Y/Z` projects onto world `+Z` (invariant to 180° screen-in/out yaw); `detectStanceDuration` has exactly one production caller (`SmartphoneRunningDynamicsEstimator.kt:403`) and preserves `StanceDetectionResult` (`icIdx`/`peakIdx`/`toIdx`/`gctMs`). `VO`, `PolarH10RunningDynamicsEstimator`, and `PhoneCarriageClassifier` are untouched.

---

## 3. Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Net-new `REQ-FIL-087` (reserved in Stage 2) refining `REQ-FIL-067.1` (`ATT-9970`) and `REQ-FIL-079.1` (`ATT-10361`) stance boundary threshold in `SmartphoneRunningDynamicsDsp.detectStanceDuration()`.
2. **Historical Origin & Commit Trace**: `3551f839` (`ATT-9970`, initial `0.10` relative threshold on `#55`), `28d482eb` (`ATT-10361`, raised `0.10 -> 0.12` to match `#8` mean GCT), `00b46afc` (`ATT-10360`, added `StanceDetectionResult` `icIdx`/`peakIdx`/`toIdx` for GCTB).
3. **Root Reason for Existing Formulation**: `ATT-10361` tuned `0.12` on `#8` where rear-hip elastic whip (`floor = −14.8 m/s²`) accidentally placed `floor + 0.12 * amp` near `−9.1 m/s² ≈ −0.93 g`, masking the uphill collapse and speed/slope inversion that emerge on rigid front waist belts (`#9`, `#55`, `2026-12-12_135458`).
4. **Preservation of Core Invariants**: Retains `STANCE_LPF_HZ = 8.0 Hz` (`5.7 g` spike rejection & rear-hip mid-stance bridging), zero-alloc 100-Hz hotpath, `MIN_STANCE_AMPLITUDE_MPS2 = 6.0`, `MIN_VALID_GCT_MS..MAX_VALID_GCT_MS` (`140..400 ms`), `RUN_WAIST_HIP` + `>= 130 spm` double gate, `0` `nonWaistLeaks`, `VO` (`integrateVerticalOscillationCm` untouched), `GCTB` (`SmartphoneGroundContactBalanceEstimator` & `StanceDetectionResult` contract untouched), `PolarH10RunningDynamicsEstimator` untouched, and `0` UI/string/DB changes.

---

## 4. Scope Bounding & Complexity Assessment (`ATT-1250`, `REQ-PRO-029`)
* **In Scope (`3 SP`, `tier-a`, no split)**: Physics-anchored free-fall stance threshold (`computeStanceBoundaryThreshold` + `detectStanceDuration` finite guards) in `SmartphoneRunningDynamicsDsp.kt`, KDoc sync in `SmartphoneRunningDynamicsEstimator.kt`, SWE.3 `fusion_ekf.md` sync, and synthetic + real-corpus unit/replay regression tests.
* **Out of Scope**: `PolarH10RunningDynamicsEstimator`, `PhoneCarriageClassifier`, `SmartphoneGroundContactBalanceEstimator`, `AttFusedRunningDynamicsController`, `ErtsRunningDynamicsRecomputer`, `VO` DSP, UI/strings, DB schemas.

---

## Change-Request Impact Analysis
* **Affected Requirements**: Reserves `REQ-FIL-087` / `TST-FIL-087` (via `jira_util.py reserve-id`) in `docs/requirements/req_tracking_cockpit_part4.md` & `docs/tests/tst_tracking_cockpit_part3.md`, refining `REQ-FIL-067.1` & `REQ-FIL-079.1`. **SYS.2/SYS.3 Impact (`REQ-PRO-131.4`)**: Zero new Android permissions, hardware sensors, RF/BLE profiles, or external APIs; satisfied under existing `SYSREQ-TRK-001`, `SYSREQ-TRK-003`, `SYSREQ-TRK-006`, `SYSREQ-TRK-010`.
* **Affected Architecture Elements**: `SmartphoneRunningDynamicsDsp.kt` (`468 -> <= 495 / 1,500`, `12/30` Detekt funcs), `SmartphoneRunningDynamicsEstimator.kt` (`524 -> <= 526 / 1,500`, KDoc only); SWE.3 `docs/architecture/detailed_design/fusion_ekf.md`. All other running dynamics & Polar H10 files untouched.
* **Verification Impact & Test Surface**: Extended `SmartphoneRunningDynamicsEstimatorTest.kt` (unit tests for `computeStanceBoundaryThreshold` continuity/bounds/non-finite, uphill low-amplitude vs downhill high-amplitude speed/slope correlations, 180° inward/outward yaw invariance, existing VO/GCT/GCTB/walking/standstill) and `OfflineTelemetryReplayHarnessTest.kt` (paired `#9` `2026-12-09_195501` + `#8` `2026-12-07_173436` + `#55` `2026-11-26_162202` + conditional `2026-12-12_135458` + `#47`/`#46`), plus `AttFusedRunningDynamicsTest.kt`, `PolarH10RunningDynamicsEstimatorTest.kt`, and build governance contracts.
* **Risk Assessment & Invariants**: **HIGH (`tier-a`)** — alters live waist-belt GCT stance boundary computation. Mitigated by zero-alloc `C^0`-continuous physical threshold, empirical validation across 3 real paired Pixel 10 + Polar H10 hilly runs plus synthetic spring-mass/uphill/downhill/GCTB suites, untouched VO/H10/carriage paths, and Gate 3 independent review before any `app/src/` edits.
