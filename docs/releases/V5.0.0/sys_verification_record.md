# System Verification Sign-Off Record: Release V5.0.0 (ASPICE SYS.5)

**Version**: 1.0.1  
**Status**: Reviewed  
**Release Tag**: `V5.0.0` (versionCode `273`)  
**Execution Date**: `2026-12-10 / 2026-12-17`  
**Test Lead / Quality Engineer**: `Rainer Blind (PO) & Quality Assurance Verification Team`  
**ASPICE Compliance**: Target: Level 2 (not attained; assessed CL 0)  
**Overall Verdict**: **OPEN**

---

## 1. Hardware & Environment Log
* **Primary Reference Phone (`SYS-HW-01`)**: Google Pixel 10 (Serial: `66020DLCR002FL`, Build: `CP3A.261005.005`) - Android 17 (SDK 37)
* **HRM Sensor (`SYS-HW-02` / `SYS-HW-03`)**: Polar H10 (Device ID: `250FA637`, FW: `5.0.0`, BLE) & Polar Verity Sense (`INW4J`, Device ID: `24825632`, FW: `0.1.6`, BLE)
* **Wheel Speed Sensors**: Dual BLE `BIKE_SPEED` (`endurance front` id `31` & `endurance rear` id `30`, calibrated `2.11–2.16 m`)
* **Power Meter (`SYS-HW-04`)**: `[PENDING EXTRACTION FROM PIXEL 10]` *(Simulated `ATT-Pwr` MAC `D0:C6:37:33:67:AA` via `tools/ble_power_simulator.py` used in `ATT-8428`/`ATT-8438`; physical power meter ride tracked in `ATT-8423`)*
* **Smart Trainer (`SYS-HW-05`)**: `[PENDING EXTRACTION FROM PIXEL 10]`
* **Radar Sensor (`SYS-HW-06`)**: Garmin Varia RearVue 820 (`RearVue8`, BLE V2, MAC `F6:15:E5:D2:64:21`, battery `67%`, recorded `2026-12-17` on `ATT-8432`)
* **Barometer & GNSS (`SYS-HW-07`)**: Google Pixel 10 Integrated MEMS Barometer, 6-Ch IMU & Multi-GNSS (`CP3A.261005.005`)
* **Environments Tested**: [x] E1 Urban/Village  [x] E2 Rural  [x] E3 Climb (>= 150 m)  [ ] E4 Indoor  [x] E5 Longevity

---

## 2. Verification Test Results Matrix

| Test ID | Title | Traced Requirements | Environment | Result | Notes / Artifacts |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `SYS-VRF-001` | Multi-Sensor Ingestion | `SYSREQ-TRK-001` | E2 / E4 | OPEN | Awaiting HRM + Power Meter + Radar cycling ride (`ATT-8423`) |
| `SYS-VRF-002` | RF Dropout Reconnection | `SYSREQ-TRK-002` | E1 | PASS | `ATT-8428` PO-attested `2026-12-17` on build `5.0.0-dev-2026-12-17_01_Frueh-f7e7b34b` (`vc=274`). Controlled `45.00 s` physical RF dropout (`ATT-Pwr` MAC `D0:C6:37:33:67:AA`, `bluetoothctl power off/on`): disconnect detected in `0.413 s` (`<= 3.5 s`, `ATT-8428_pwr_dropout_4s.png` `sha256:5db47e700be11a96101e0933c845bc227c2c8cf30037199df59334909038530e`), exponential backoff `1 s -> 2 s -> 4 s -> 8 s -> 16 s -> 32 s`, automatic reconnect `0.407 s` (`<= 10 s`, `ATT-8428_pwr_post_reconnect.png` `sha256:3a21e25707020799e3ba66b9f35fa14d45b30068b3628c067c8a2cba02d662b9`; pre-dropout `ATT-8428_pwr_pre_dropout.png` `sha256:c94ba06abfb96d237aff946dc78efff2523d060ef47d89fec56b4522bc49a50a`; `ATT-8428_rf_dropout_logcat.txt` `sha256:9b9e62f18633c2489d2033126a740c30e0dcb1366514d610c9b245f62b4f79ea`). Corroborated on Pixel 10 by Polar Verity Sense `24825632` (`ATT-9333` Test 1 `1s->2s->4s->8s`, field recoveries `27 s` `2026-12-16_182445`, `31 s` `2026-12-14_164520`, `225 s` `2026-12-12_135458`) and dual BLE Wheel Speed `46–52 s` recoveries (`2026-12-17`); zero crashes, `WorkoutSummaries.db` `PRAGMA integrity_check = ok`. *(See §3 protocol deviation note.)* |
| `SYS-VRF-003` | 1-Hz Sampling Loop | `SYSREQ-TRK-003` | Outdoor 60 min | PASS | `ATT-8429` PO-attested 2026-12-10. `2026-12-09_195501` (`d491f25b`): `3,618/3,618 s` (`0.00%` loss, `0` gaps, `0` out-of-order, FIT `sha256:46bd9f6c5a191570b49c5e9b489268f27abd49c65d825818ae9f819f2cc0498b`); `2026-12-07_173436` (`790dd4b6`): `3,661/3,661 s` (`0` gaps, FIT `sha256:f1907af948ca1453b6018f1995746d9d8c2513984079743950b2e63b2e0a06d3`). |
| `SYS-VRF-004` | GNSS & Barometer Fusion | `SYSREQ-TRK-004` | E1 / E3 | PASS | `ATT-8430` PO-attested 2026-12-10. `2026-12-07_173436` (`+159.5 m` vs `ATT_FUSED +154.1 m`, `0` Null-Island, `ATT-8430_pixel10_gnss_baro_fusion.png`); `2026-12-09_195501` (`28 s` lock, `+146.0 m`, max jump `3.1 m`); `2026-12-10_060738` (`b2aca9ee`, `2–4 s` lock, `0.000 m` standstill drift). |
| `SYS-VRF-005` | Foreground & Battery | `SYSREQ-TRK-005` | E5 | PASS | `ATT-8431` PO-attested `2026-12-17` on Pixel 10 (`66020DLCR002FL`). Primary E5 session `2026-12-11_164256` (WID `8482`, *Weihnachtsmarkt Tübingen*, `6.09 km` Walk): `4.46 h` (`16,040 s`, `>= 3.0 h`), `16,041/16,041` samples (`0.00%` loss, `0` gaps `> 1.5 s`), battery `75% -> 48%` (`27.0%` / `6.06%/h`, `18.2%` per `3 h`, `<= 8.0%/h`), FIT (`353673` B, `sha256:2d691831ad788a8b26d2f35293f69c61ce1c20efb06f1c9e559303aeaa88d488`). Corroborating 5-sensor sessions (Polar H10 BLE/ANT+, Verity Sense BLE/ANT+, Run Pod 1 ANT+): `2026-12-12_135458` (WID `8486`, `1.14 h`, `8.48 km`, `100% -> 93%`, `6.16%/h`, `0` gaps, FIT `sha256:4d8c3e10ce7c9126b14639398a81015bffd6d590b9c047b2d307d6c5bc2c8ee6`), `2026-12-14_164520` (WID `8490`, `1.17 h`, `8.99 km`, `64% -> 57%`, `6.01%/h`, `0` gaps, FIT `sha256:4839e9aa4877bb2762b3365df1c4a81ce19013027e2f34600d4b11a093666d1b`), `2026-12-16_182445` (WID `8494`, `1.17 h`, `8.77 km`, `73% -> 65%`, `6.84%/h`, `0` gaps, FIT `sha256:6c667122d191f2630457b1a26eafbad8aac2800d1a185131501048ac862cf281`). *(See §3 Q51-06 protocol deviations.)* |
| `SYS-VRF-006` | Radar & Cockpit Alerts | `SYSREQ-TRK-006` | E2 | PASS | `ATT-8432` PO-attested `2026-12-17` on Pixel 10 (`66020DLCR002FL`) + Garmin Varia RearVue 820 (`RearVue8`, BLE V2, MAC `F6:15:E5:D2:64:21`, battery `67%`). `2026-12-14_060603` (WID `8489`, *Zum Bäcker #38*, `1.95 km`, `42` vehicles, `108 s` threat samples, `3` passing distances, FIT `13047` B `sha256:aa9065c5e6c0f998e0d18484caef9919a094beb13aae0001f0c00650f357015c`); `2026-12-15_060541` (WID `8492`, *Zum Bäcker #39*, `1.95 km`, build `5.0.0-dev-2026-12-14_03_Nacht-330ecb67`, `26` vehicles, `1,062` `BLE_V2` target rows, max `19.5 m/s`, FIT `12683` B `sha256:90b68a859bf7eb8953914994115d63dba18df6a34c819c60bd6c83875d9b9f4e`, `radar_raw.csv.gz` `sha256:2edf4d1379ca27b7f40f6db95c2b7e4515c60937bcd852f34591ee82d8fc8f50`); `2026-12-16_060629` (WID `8493`, *Zum Bäcker #40*, `1.95 km`, build `5.0.0-dev-2026-12-15_03_Nacht-e9eb8444`, `47` vehicles, `1,271` `BLE_V2` rows, `4` passing distances, FIT `12939` B `sha256:ba200f6d6d87571157c3f4fb1156ea6964be6c9550539658009161f4b9a86ea9`, `radar_raw.csv.gz` `sha256:1e9879afe8d8fa773f3b83f63f5ef5f1b9f86c67377bc569ea1cd1e9aafa38b8`); `2026-12-17_060455` (WID `8495`, *Zum Bäcker #41*, `1.94 km`, build `5.0.0-dev-2026-12-16_03_Nacht-74be946d`, `1,010` `BLE_V2` rows, max `39.0 m/s`, FIT `12299` B `sha256:fa53e24923266172460187143c52c43058a1eb3460cd614b4aaac5259821667c`, `radar_raw.csv.gz` `sha256:55b653cab39e573707c025031ccf4a35e01942b415526513f5b836b18c0e5713`). *(See §3 protocol deviation note.)* |
| `SYS-VRF-007` | FIT/TCX Export & Deduplication | `SYSREQ-DEX-001`, `SYSREQ-DEX-002` | Storage | PASS | `ATT-8433` PO-attested 2026-12-10 on `1a3f1851`. `2026-12-09_195501` FIT CRC-16 valid (`sha256:46bd9f6c5a191570b49c5e9b489268f27abd49c65d825818ae9f819f2cc0498b`), TCX XML valid (`sha256:2d0c30d31331f422490f865ad7ccff84232f32a16ca537a4f5644c7d675ea335`), GPX XML valid (`sha256:44a156151c228540c064f70613b070cfafba87b7b0eb5481e5693fdd63d1f76d`), CSV (`sha256:2741e9cd4d0991eb158ffaf0349613d2b60e61537f931db9bb7b0d2690c54726`). Re-import dedup verified on Pixel 10 (`3,042 -> 3,042` rows, `ATT-8433_pixel10_fit_dedup.png`). |
| `SYS-VRF-008` | Cloud Sync & Restore | `SYSREQ-DEX-003..006` | Cloud | OPEN | Partial (`ATT-8434`): Strava PASS (`2026-12-09_195501` ActivityId `21299576681`, `2026-12-06_094746` ActivityId `21246222876`), Dropbox/Drive PASS, `.attbackup` (`sha256:9d62f5ac9afd45cd5e431e1e2e0ea087fb0db46212fc6ee0e6091ede683c4bfc`, 50 entries, `auth_credentials_prefs.xml` excluded, 0 Zip-Slip) PASS. Atomic restore deferred to V5.0.0 Beta per PO. |

---

## 3. Deviations, Observations & Additional PO-Attested Feature Systemtests (2026-12-10 & 2026-12-17)
* **ASPICE 4.0 Finding K1 Remediation (`ATT-8141`)**: Unsubstantiated synthetic device entries authored during sprint 2026-46.5 without real hardware testing were formally withdrawn. All entries above come strictly from authentic Google Pixel 10 (`66020DLCR002FL`) field sessions and live on-device tests attested by the Product Owner on `2026-12-10` and `2026-12-17`.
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
* **Additional Feature Systemtests PO-Attested on Pixel 10 (`2026-12-17`, closed `Erledigt`)**:
  * `ATT-8438` (Cycling Power Balance with `ATT-10433` BLE fix, simulated `ATT-Pwr`): **PASS** (`50|50%`, `46|54%`, `60|40%` cockpit & `2026-12-17_184108.fit` `1,170` B `sha256:daf6ad9b7bdcd2a0bb2dc2182ab259edc685997adb6b4ab1f81f0d26c2988b75` `LeftRightBalance`/`LeftRightBalance100` `0x92C0`).
  * `ATT-8443` (Polar H10 Offline-RR-Backfill with `ATT-10383` fix): **PASS** (WID `8498`, `2026-12-17_194207.fit` `18,088` B `sha256:2aaa244f63673720f0fc1ffce538f7008e64f53234e0873e879c4cacfc0224c7`, `1.138 s` PFTP backfill, `118` patched HR samples, `499` RR intervals, zero Error 303/106).
  * `ATT-8444` (Polar H10 Aftermath Retry Sync): **PASS** (WID `8499`, `2026-12-17_195108.fit` `5,419` B `sha256:5bb55bd0940a4cf5a97af55049f82d62ba8e04716bdb759146e781de462612cb`, `85` RR beats synced from sleeping strap, `ATT-8444_after_sync.png` `sha256:90c7a1909c8710c89b81006748e6af9967316844e352ac14d411936fa3a2906d`).
* **Protocol Deviations & Observations (`2026-KW51` QA Sample `Q51-06`, Pending PO Preference)**:
  * **`SYS-VRF-005` (`ATT-8431`)**: (1) Executed on Google Pixel 10 (`66020DLCR002FL`, Android 17 `CP3A.261005.005`) whereas `docs/system/sys_verification_protocol.md` designates `SYS-HW-01` as Pixel 8/9 (Android 14/15); (2) primary `4.46 h` session `2026-12-11_164256` (WID `8482`) started at `75%` battery rather than protocol pre-condition `100%`; (3) `2026-12-11_164256` was a `6.09 km` walk executed 6 days prior to attestation without explicitly logging screen-off/Doze duty cycle, periodic foreground-notification visibility checks, or Polar H10 + Favero Assioma sensor attachment (5-sensor multi-sensor drain corroboration `6.01–6.84%/h` was separately evidenced on `WID 8486`/`8490`/`8494`).
  * **`SYS-VRF-002` (`ATT-8428`)**: Controlled `45.00 s` RF isolation used simulated BLE Power Meter `ATT-Pwr` (`tools/ble_power_simulator.py`) rather than physical Favero Assioma Duo, corroborated by live Pixel 10 Polar Verity Sense & dual BLE wheel-speed dropouts.
  * **`SYS-VRF-006` (`ATT-8432`)**: Executed with Garmin Varia RearVue 820 (`BLE V2`) rather than Garmin Varia RTL515 specified in `sys_verification_protocol.md`.
* **Historical Blockers Resolved (`2026-12-17`)**:
  * `ATT-10433` (Major Bug, BLE scan-quota exhaustion + `addr_type=random` deadlock): **Fixed & `Erledigt`** -> unblocked `ATT-8438` (**PASS**).
  * `ATT-10383` (Polar H10 offline RR backfill timeout / Error 303): **Fixed & `Erledigt`** -> unblocked `ATT-8443` & `ATT-8444` (**PASS**).
* **Current Status**: `6/8` core `SYS-VRF` cases are **PASS** (`SYS-VRF-002`, `SYS-VRF-003`, `SYS-VRF-004`, `SYS-VRF-005`, `SYS-VRF-006`, `SYS-VRF-007`), and `2/8` remain **OPEN** (`SYS-VRF-001` [`ATT-8423`], `SYS-VRF-008` [`ATT-8434`, partial Strava/Dropbox/Drive/`.attbackup` PASS, atomic restore open]). Release qualification remains **BLOCKED** until `ATT-8423`, `ATT-8434`, and formal sign-off are complete.

---

## 4. Formal Sign-Off & Human PO Attestation

### 4.1 Product Owner Physical Field Attestation
* **Attesting Role**: Product Owner & Physical Field Verification Lead (Rainer Blind)  
* **Reference Hardware**: Google Pixel 10 (Serial: `66020DLCR002FL`, Android 17 `CP3A.261005.005`)  
* **Sprint / Build Commit SHA**: `d491f25b` / `790dd4b6` / `b2aca9ee` / `1a3f1851` / `330ecb67` / `e9eb8444` / `74be946d` / `f7e7b34b` *(incremental pre-release; final RC SHA `[PENDING RELEASE BUILD]`)*  
* **Attested Session IDs / FIT Hashes**: `2026-12-09_195501 (sha256:46bd9f6c5a191570b49c5e9b489268f27abd49c65d825818ae9f819f2cc0498b)`, `2026-12-07_173436 (sha256:f1907af948ca1453b6018f1995746d9d8c2513984079743950b2e63b2e0a06d3)`, `2026-12-10_060738 (sha256:eab2c3d59813ddcd2df64561528029bc79b9676ef22dff9257948ec7a606e77c)`, `2026-12-06_094746 (sha256:2b22bc243f8e96e57db7b5dd9713723715f64e772a79a95b86c6782ac5624cf6b)`, `ATT-8439_power_dynamics_ref (sha256:3c6c98eee2056ace6b9c4cbfee2971ead886faa30813b6761937c03965163018)`, `2026-12-10_192641 (WID 8477)`, `2026-12-10_193142 (WID 8478)`, `2026-12-11_164256 (WID 8482, sha256:2d691831ad788a8b26d2f35293f69c61ce1c20efb06f1c9e559303aeaa88d488)`, `2026-12-12_135458 (WID 8486, sha256:4d8c3e10ce7c9126b14639398a81015bffd6d590b9c047b2d307d6c5bc2c8ee6)`, `2026-12-14_164520 (WID 8490, sha256:4839e9aa4877bb2762b3365df1c4a81ce19013027e2f34600d4b11a093666d1b)`, `2026-12-16_182445 (WID 8494, sha256:6c667122d191f2630457b1a26eafbad8aac2800d1a185131501048ac862cf281)`, `2026-12-14_060603 (WID 8489, sha256:aa9065c5e6c0f998e0d18484caef9919a094beb13aae0001f0c00650f357015c)`, `2026-12-15_060541 (WID 8492, sha256:90b68a859bf7eb8953914994115d63dba18df6a34c819c60bd6c83875d9b9f4e)`, `2026-12-16_060629 (WID 8493, sha256:ba200f6d6d87571157c3f4fb1156ea6964be6c9550539658009161f4b9a86ea9)`, `2026-12-17_060455 (WID 8495, sha256:fa53e24923266172460187143c52c43058a1eb3460cd614b4aaac5259821667c)`, `2026-12-17_184108 (sha256:daf6ad9b7bdcd2a0bb2dc2182ab259edc685997adb6b4ab1f81f0d26c2988b75)`, `2026-12-17_194207 (WID 8498, sha256:2aaa244f63673720f0fc1ffce538f7008e64f53234e0873e879c4cacfc0224c7)`, `2026-12-17_195108 (WID 8499, sha256:5bb55bd0940a4cf5a97af55049f82d62ba8e04716bdb759146e781de462612cb)`  
* **PO Attestation Signature**: `[AWAITING PO SIGN-OFF]` *(partial attestation recorded 2026-12-10 & 2026-12-17; final sign-off upon 8/8 SYS-VRF completion)*  
* **Attestation Date**: `[AWAITING SIGN-OFF]`  

### 4.2 Quality Gate Sign-Off
* **System Verification Engineer**: `[AWAITING VERIFICATION]` Date: `[AWAITING SIGN-OFF]`  
* **Process Owner / Quality Gatekeeper**: `[AWAITING GATEKEEPER APPROVAL]` Date: `[AWAITING SIGN-OFF]`
