# System Verification Sign-Off Record: Release V5.0.0 (ASPICE SYS.5)

**Release Tag**: `V5.0.0` (versionCode `273`)  
**Execution Date**: `2026-12-10`  
**Test Lead / Quality Engineer**: `Rainer Blind (PO) & Quality Assurance Verification Team`  
**ASPICE Compliance**: Target: Level 2 (not attained; assessed CL 0)  
**Overall Verdict**: **OPEN**

---

## 1. Hardware & Environment Log
* **Primary Reference Phone (`SYS-HW-01`)**: Google Pixel 10 (Serial: `66020DLCR002FL`, Build: `CP3A.261005.005`) - Android 17 (SDK 37)
* **HRM Sensor (`SYS-HW-02` / `SYS-HW-03`)**: Polar H10 (Device ID: `250FA637`, FW: `5.0.0`, BLE) & Polar Verity Sense (`INW4J`, Device ID: `24825632`, FW: `0.1.6`, BLE)
* **Wheel Speed Sensors**: Dual BLE `BIKE_SPEED` (`endurance front` id `31` & `endurance rear` id `30`, calibrated `2.11–2.16 m`)
* **Power Meter (`SYS-HW-04`)**: `[PENDING EXTRACTION FROM PIXEL 10]`
* **Smart Trainer (`SYS-HW-05`)**: `[PENDING EXTRACTION FROM PIXEL 10]`
* **Radar Sensor (`SYS-HW-06`)**: `[PENDING EXTRACTION FROM PIXEL 10]`
* **Barometer & GNSS (`SYS-HW-07`)**: Google Pixel 10 Integrated MEMS Barometer, 6-Ch IMU & Multi-GNSS (`CP3A.261005.005`)
* **Environments Tested**: [x] E1 Urban/Village  [ ] E2 Rural  [x] E3 Climb (>= 150 m)  [ ] E4 Indoor  [ ] E5 Longevity

---

## 2. Verification Test Results Matrix

| Test ID | Title | Traced Requirements | Environment | Result | Notes / Artifacts |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `SYS-VRF-001` | Multi-Sensor Ingestion | `SYSREQ-TRK-001` | E2 / E4 | OPEN | Awaiting HRM + Power Meter + Radar cycling ride (`ATT-8423`) |
| `SYS-VRF-002` | RF Dropout Reconnection | `SYSREQ-TRK-002` | E1 | OPEN | Awaiting deliberate HRM + Power Meter 45 s RF isolation test (`ATT-8428`; Verity Sense `1s->2s->4s->8s` backoff observed in `ATT-9333` Test 1) |
| `SYS-VRF-003` | 1-Hz Sampling Loop | `SYSREQ-TRK-003` | Outdoor 60 min | PASS | `ATT-8429` PO-attested 2026-12-10. `2026-12-09_195501` (`d491f25b`): `3,618/3,618 s` (`0.00%` loss, `0` gaps, `0` out-of-order, FIT `sha256:46bd9f6c5a191570b49c5e9b489268f27abd49c65d825818ae9f819f2cc0498b`); `2026-12-07_173436` (`790dd4b6`): `3,661/3,661 s` (`0` gaps, FIT `sha256:f1907af948ca1453b6018f1995746d9d8c2513984079743950b2e63b2e0a06d3`). |
| `SYS-VRF-004` | GNSS & Barometer Fusion | `SYSREQ-TRK-004` | E1 / E3 | PASS | `ATT-8430` PO-attested 2026-12-10. `2026-12-07_173436` (`+159.5 m` vs `ATT_FUSED +154.1 m`, `0` Null-Island, `ATT-8430_pixel10_gnss_baro_fusion.png`); `2026-12-09_195501` (`28 s` lock, `+146.0 m`, max jump `3.1 m`); `2026-12-10_060738` (`b2aca9ee`, `2–4 s` lock, `0.000 m` standstill drift). |
| `SYS-VRF-005` | Foreground & Battery | `SYSREQ-TRK-005` | E5 | OPEN | Awaiting >= 3 h E5 session (`ATT-8431`; prior `2026-12-04_163522` ran `2h 46m` at `5.78%/h` without BLE sensors) |
| `SYS-VRF-006` | Radar & Cockpit Alerts | `SYSREQ-TRK-006` | E2 | OPEN | Awaiting outdoor traffic ride with Garmin Varia (`ATT-8432`) |
| `SYS-VRF-007` | FIT/TCX Export & Deduplication | `SYSREQ-DEX-001`, `SYSREQ-DEX-002` | Storage | PASS | `ATT-8433` PO-attested 2026-12-10 on `1a3f1851`. `2026-12-09_195501` FIT CRC-16 valid (`sha256:46bd9f6c5a191570b49c5e9b489268f27abd49c65d825818ae9f819f2cc0498b`), TCX XML valid (`sha256:2d0c30d31331f422490f865ad7ccff84232f32a16ca537a4f5644c7d675ea335`), GPX XML valid (`sha256:44a156151c228540c064f70613b070cfafba87b7b0eb5481e5693fdd63d1f76d`), CSV (`sha256:2741e9cd4d0991eb158ffaf0349613d2b60e61537f931db9bb7b0d2690c54726`). Re-import dedup verified on Pixel 10 (`3,042 -> 3,042` rows, `ATT-8433_pixel10_fit_dedup.png`). |
| `SYS-VRF-008` | Cloud Sync & Restore | `SYSREQ-DEX-003..006` | Cloud | OPEN | Partial (`ATT-8434`): Strava PASS (`2026-12-09_195501` ActivityId `21299576681`, `2026-12-06_094746` ActivityId `21246222876`), Dropbox/Drive PASS, `.attbackup` (`sha256:9d62f5ac9afd45cd5e431e1e2e0ea087fb0db46212fc6ee0e6091ede683c4bfc`, 50 entries, `auth_credentials_prefs.xml` excluded, 0 Zip-Slip) PASS. Atomic restore deferred to V5.0.0 Beta per PO. |

---

## 3. Deviations, Observations & Additional PO-Attested Feature Systemtests (2026-12-10)
* **ASPICE 4.0 Finding K1 Remediation (ATT-8141)**: Unsubstantiated synthetic device entries authored during sprint 2026-46.5 without real hardware testing were formally withdrawn. All entries above come strictly from authentic Google Pixel 10 (`66020DLCR002FL`) field sessions and live on-device tests attested by the Product Owner on `2026-12-10`.
* **Additional Feature Systemtests PO-Attested on Pixel 10 (`2026-12-10`, moved to `Final Review (Human)` with screenshots & SHA-256 provenance in Jira)**:
  * `ATT-8449` (Polar H10 200-Hz Running Dynamics VO/GCT/FIT): **PASS** (`VO avg 8.05 cm`, `GCT avg 253.3 ms`, Record/Lap/Session FIT verified).
  * `ATT-8447` (Polar H10 Live Running Cadence & Strides): **PASS** (`79.89 str/min`, `4,772` strides, 0.02% tri-sensor convergence).
  * `ATT-8448` (Polar Verity Sense Live Running Cadence & Strides): **PASS** (`79.93 str/min`, `4,771` strides).
  * `ATT-8472` (Multi-Sensor Chart Overlays & Ø Comparison): **PASS** (dual HR + tri-source Cadence + single-sensor zero clutter).
  * `ATT-8597` (Polar Raw Sidecars & 1-Tap Diagnostic Bundle): **PASS** (ZIP `sha256:fefbac08de8c6ff4864742f8639fc115e614b9fa5149983ea3e3d67f5ebcd504`, `includeGps=False` stripped all 8 lat/lon columns & `mapPolyline`).
  * `ATT-8473` (Elevation & Slope Methods — *Zum Bäcker*): **PASS with observation** (`0.000 m` standstill drift, MSL-aligned; follow-up `ATT-10432` filed to improve local `Steigung` accuracy).
  * `ATT-8474` (Position Odometry & ERTS Smoother): **PASS with observation** (delayed-GPS anchoring, ZUPT stops, dual wheel odometry verified; minor ~3–5 m inside rounding on sharp 90-degree corners noted).
  * `ATT-8439` (FIT Power Dynamics Round-Trip — Balance/TE/PS): **PASS** (Garmin FIT SDK `21.141.0` bit-exact round-trip `54% R`, `TE 78/84%`, `PS 23.5/27.0%`, `sha256:3c6c98eee2056ace6b9c4cbfee2971ead886faa30813b6761937c03965163018`; Aftermath UI cards scoped under `ATT-6080`).
  * `ATT-9177` (Polar Verity Sense Optical PPI Morning HRV Check): **PASS** (12 real `OPTICAL_PPI` morning checks `2026-11-28..2026-12-10`, `>5.0%` artifact gating verified, `HrvReadiness.db` preserved in `.attbackup`).
  * `ATT-9333` (Polar Verity Sense Offline-HR-Backfill & Aftermath Retry): **PASS** (Test 1 patched `80` out-of-range HR samples with export hold & `0` synthetic `WorkoutRr.db` rows; Test 2 verified `verity:` pending banner, sensor-OFF error, and post-power-on backfill of `47` HR samples).
* **Open Blockers Identified During Testing**:
  * `ATT-10433` (Major Bug): BLE scan-quota exhaustion across `PolarOnlineImuBridge` & `MyBTLEDevice` + `addr_type=random` deadlock blocked `ATT-8438`.
  * `ATT-10383` (in-flight Bug): Polar H10 offline RR backfill timeout / Error 303 gates `ATT-8443` & `ATT-8444`.
* **Current Status**: `3/8` core `SYS-VRF` cases are **PASS** (`SYS-VRF-003`, `SYS-VRF-004`, `SYS-VRF-007`), `1/8` is **PARTIAL** (`SYS-VRF-008`), and `4/8` remain **OPEN** (`SYS-VRF-001`, `SYS-VRF-002`, `SYS-VRF-005`, `SYS-VRF-006`). Release qualification remains BLOCKED until remaining cases and formal sign-off are complete.

---

## 4. Formal Sign-Off & Human PO Attestation

### 4.1 Product Owner Physical Field Attestation
* **Attesting Role**: Product Owner & Physical Field Verification Lead (Rainer Blind)  
* **Reference Hardware**: Google Pixel 10 (Serial: `66020DLCR002FL`, Android 17 `CP3A.261005.005`)  
* **Sprint / Build Commit SHA**: `d491f25b` / `790dd4b6` / `b2aca9ee` / `1a3f1851` *(incremental pre-release; final RC SHA `[PENDING RELEASE BUILD]`)*  
* **Attested Session IDs / FIT Hashes**: `2026-12-09_195501 (sha256:46bd9f6c5a191570b49c5e9b489268f27abd49c65d825818ae9f819f2cc0498b)`, `2026-12-07_173436 (sha256:f1907af948ca1453b6018f1995746d9d8c2513984079743950b2e63b2e0a06d3)`, `2026-12-10_060738 (sha256:eab2c3d59813ddcd2df64561528029bc79b9676ef22dff9257948ec7a606e77c)`, `2026-12-06_094746 (sha256:2b22bc243f8e96e57db7b5dd9713723715f64e772a79a95b86c782ac5624cf6b)`, `ATT-8439_power_dynamics_ref (sha256:3c6c98eee2056ace6b9c4cbfee2971ead886faa30813b6761937c03965163018)`, `2026-12-10_192641 (WID 8477)`, `2026-12-10_193142 (WID 8478)`  
* **PO Attestation Signature**: `[AWAITING PO SIGN-OFF]` *(partial attestation recorded 2026-12-10; final sign-off upon 8/8 SYS-VRF completion)*  
* **Attestation Date**: `[AWAITING SIGN-OFF]`  

### 4.2 Quality Gate Sign-Off
* **System Verification Engineer**: `[AWAITING VERIFICATION]` Date: `[AWAITING SIGN-OFF]`  
* **Process Owner / Quality Gatekeeper**: `[AWAITING GATEKEEPER APPROVAL]` Date: `[AWAITING SIGN-OFF]`
