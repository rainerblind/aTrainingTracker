# Stage 2 Requirement & Test Specification: ATT-10548 — Continuous Radar Lateral Stabilization & Smooth Overlay Animation

**Ticket**: [ATT-10548](https://atrainingtracker.atlassian.net/browse/ATT-10548) | **Parent Epic**: [ATT-1286](https://atrainingtracker.atlassian.net/browse/ATT-1286) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Reserved IDs**: `REQ-TRK-105` (`.1`–`.4`), `TST-TRK-105` (`.1`–`.4`) | **Localization Parity**: `N/A — 0 string changes`  
**Author**: AI Agent 1 (Lane 3 Author) | **Date**: 2026-12-15

---

## 1. Formal Requirement Specification (`REQ-TRK-105`)
- **Title**: Continuous Radar Lateral Stabilization via Breadcrumb-Trail Projection, Adaptive Filtering & Smooth Overlay Animation (`ATT-10548`) `[Planned]`
- **System Requirement(s)**: `SYSREQ-TRK-006`, `SYSREQ-TRK-010`
- **Priority**: High | **Type**: Functional | **Verification Method**: Unit, Integration, On-Device Manual
- **Living Shards**: `docs/requirements/req_tracking_cockpit_part4.md`, `docs/tests/tst_tracking_cockpit_part3.md`

### Normative Clauses (`REQ-PRO-161` `Q1`–`Q5` Compliant)
1. **Breadcrumb-Trail Road-Frame Projection & Gated Degradation (`REQ-TRK-105.1`)**: The radar stabilization pipeline SHALL project each 2D radar target into local ENU world coordinates using the rider pose interpolated at `t_now - tau` (configurable $\tau \in [0, 500]\text{ ms}$, default `150 ms`) and compute signed road cross-track distance against a bounded arc-length segment window (avoiding opposite-branch hairpin matches) whenever handlebar-mounted fused odometry is active (`speed >= 1.5 m/s`, `BIKE_HANDLEBAR`, fresh pose `<= 1.5 s`, trail span `>= target distance` up to `>= 180 m` at `~2 m` spacing), safely bypassing projection with zero crashes/`NaN` whenever speed `< 1.5 m/s`, carriage mode is non-handlebar, fused pose is absent/stale, trail `< target distance`, or inputs are non-finite.
2. **Per-Target Range- & Yaw-Adaptive Filtering & Lane Hysteresis (`REQ-TRK-105.2`)**: For each active 2D `targetId` (with stale-track pruning, range-jump ID-reuse reset, and zero reliance on `speedX` sentinel `0x80`), the system SHALL apply a 1D lateral filter with $R(d, \omega) = \sigma_0^2 + (d\sigma_\theta)^2 + c_\omega(\omega d)^2$ ($\omega = 0$ when non-handlebar or `< 1.5 m/s`) paired with symmetric Schmitt lane hysteresis (`0.80/1.20 m` and `2.00/2.40 m`) so vehicles at `20–100 m` through curves ($R \ge 40\text{ m}$) or mild weaves stay within rider-lane bounds without lane-state or spatial audio ping-pong while genuine `>= 1.5 m` pull-outs at `15–30 m` converge smoothly within `~0.3–0.5 s`.
3. **Unbiased Close-Pass Clearance & Raw Telemetry Preservation (`REQ-TRK-105.3`)**: Stabilization SHALL preserve raw decoded targets for `RadarWindowAggregator` (`RADAR_PASSING_DISTANCE_m` latched at `rangeMeters <= 3.0 m`), raw `parseV2ThreatPacket()`, and `.radar_raw.csv.gz` recording, while delivering stabilized offsets and hysteresis-guarded `LaneState` to `RadarStateRepository`, `RadarEdgeOverlay`, and `RadarAlertManager` / `RadarSpatialAudioMath` with zero Main-thread I/O or lock inversions.
4. **Smooth Continuous Horizontal Animation (`REQ-TRK-105.4`)**: `RadarTopDownVehicleMarker`, `RadarFullScreenVehicleMarker`, and `RadarVerticalRailTargetDot` SHALL animate horizontal `X` position continuously via `animateFloatAsState` with finite/bounds clamping (zero discrete lane snapping), preserving 1D V1/ANT+ edge alignment and 100% touch pass-through.

### Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Net-new `REQ-TRK-105` refining live 2D radar lateral positioning, lane hysteresis, and horizontal overlay motion across `REQ-CON-030`, `REQ-TRK-062`, `REQ-TRK-065`, `REQ-TRK-089`, and `REQ-TRK-098`.
2. **Historical Origin & Commit Trace**: `0d7d1106` (`ATT-6706`), `1ad742ba` (`ATT-6709`), `5e26c348` (`ATT-8958`), `1b62150e` (`ATT-8959`), `b25da008` (`ATT-9815`), `d0fd40bd` (`ATT-10147`), `81c26510` (`ATT-10547`).
3. **Root Reason for Existing Formulation**: Early BLE V2 decoding forwarded raw tangent-frame offsets and hard cutoffs directly to validate packet parsing and low-lag close-pass latching, while Smart Overlay only animated `Y`.
4. **Preservation of Core Invariants**: Keeps raw `parseV2ThreatPacket()`, raw `.radar_raw.csv.gz`, unbiased raw `<= 3.0 m` `RADAR_PASSING_DISTANCE_m`, pure `RadarOverlayMath` fraction/dp formulas, 1D V1/ANT+ edge alignment, continuous (non-snapping) X movement, zero SQLite schema changes, and zero new strings.

---

## 2. 9-Language Localization Parity Audit
`N/A — 0 string changes` (no new user-facing UI controls, settings toggles, or strings across any of the 9 canonical locales; `TranslationParityTest` unchanged).

---

## 3. Acceptance Criteria (Given-When-Then) & Test Traceability Matrix (`TST-TRK-105`)
| Test ID | Target Suite (`app/src/test/...`) | Given-When-Then Verification Scope (`@Tst("TST-TRK-105.*")`) | Maps To |
| :--- | :--- | :--- | :--- |
| `TST-TRK-105.1` | `RadarPoseTrailBufferTest.kt` *(new)* | **AC-1 (Curves/Weaves) & AC-3 (Graceful Bypass)**: Gentle curve ($R = 40, 50\text{ m}$), S-bend, and `4–5°` weave at `20–100 m` -> projected `|x_road| < 0.3 m` despite `4 m` chord error; $\tau \in [0, 500]\text{ ms}$ interpolation across `±π`; `R = 10 m` `180°` hairpin opposite-branch rejection; interleaved `50 Hz` gyro ahead of `1 Hz` GNSS by `150–400 ms` (`<= 2 s` skew dropped without trail wipe) vs `> 2 s` rewind auto-clear; safe `null` bypass (zero crash/`NaN`) on `< 1.5 m/s`, pocket/handheld/stationary/unknown, stale `> 1.5 s`, short trail `< d`, reset, and non-finite inputs. | `REQ-TRK-105.1` |
| `TST-TRK-105.2` | `RadarLateralStabilizerTest.kt` *(new)* | **AC-1 (Stability), AC-2 (Close-Range Overtake) & AC-3 (Fallback)**: $R(d, \omega)$ suppresses curve/far jitter while converging a `1.5–2.0 m` pull-out at `15–30 m` within `0.3–0.5 s` (`6 Hz`, `speedX = null` sentinel); symmetric `LaneState` hysteresis (`0.80/1.20 m`, `2.00/2.40 m`, incl. direct `IN_RIDER_LANE <-> PASSING_LANE` multi-band jumps) prevents ping-pong; stale pruning (`> 2 s`), range-jump (`> 25 m`) ID reuse reset, and Layer-1-bypassed temporal filtering. | `REQ-TRK-105.2` |
| `TST-TRK-105.3` | `BTLERadarDeviceTest.kt`, `AttFusedDeviceTest.kt`, `RadarSpatialAudioMathTest.kt`, `RadarAlertManagerTest.kt` | **AC-4 (Unbiased Close-Pass & Audio Stability)**: `BTLERadarDevice` publishes stabilized targets to `RadarStateRepository` while feeding raw targets to `RadarWindowAggregator` (`<= 3.0 m` `RADAR_PASSING_DISTANCE_m`) and `RadarRawTelemetryRecorder`, resetting stabilizer on `fallbackToV1()`/disconnect/watchdog/accumulator reset; `AttFusedDevice` preserves trail across interleaved `50 Hz` gyro + `150–400 ms`-lagged `1 Hz` GNSS, skips `preResolvedFallback`, and clears trail strictly post-`ekf.reset()`/pause-resume/reanchor/disable/shutdown; `RadarSpatialAudioMath` & `RadarAlertManager` pass `laneState` at all 3 `computeStereoGains()` sites, fire `REQ-TRK-065.3` tick once across smooth 6-Hz Kalman pull-outs (`wasInRiderLane` latch), gate `hasTriggeredTick` re-arming on hysteresis, and preserve `UNKNOWN` callers. | `REQ-TRK-105.3` |
| `TST-TRK-105.4` | `RadarEdgeOverlayTest.kt`, `RadarTopDownVehicleMarkerTest.kt`, `ArchitectureConformanceContractTest.kt`, `DetailedDesignParityContractTest.kt` | **AC-1/2/3 Smooth X Animation & Visual (`Rule 8.5`)**: Robolectric/Compose mid-tween checks prove continuous smooth `X` glide (zero teleport, zero discrete snapping, finite/NaN-safe, 1D V1/ANT+ preserved) in `RadarTopDownVehicleMarker`, `RadarFullScreenVehicleMarker`, and `RadarVerticalRailTargetDot`; capture & inspect Light/Dark Smart Overlay PNGs via `read_file`; enforce LoC ceilings (`<= 1,500`) & SWE.3 parity. | `REQ-TRK-105.4` |
