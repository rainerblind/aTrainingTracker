# Non-Functional Requirements — Attested On-Device Manual Verification Protocol

**[ON-DEVICE BASELINE PARTIALLY EXECUTED — V5.0.0 BETA R8 ATTESTATION PENDING]**

**Ticket**: `ATT-8158` (`REQ-PRO-113.2`), Execution Tracking: `ATT-10434` | **Standard**: ASPICE 4.0 `SWE.2 BP3`, `SWE.6 BP3`  
**Scope**: Physical-Hardware, Battery, Render Timing, GNSS Field & Play Vitals NFRs (`Group B`: `REQ-NFR-004, 006, 012, 015, 016, 017, 018`)

> **Evidence Honesty Policy**: None of the 7 NFRs below can be measured authentically on a host JVM or Robolectric shadow environment. They MUST remain `[Implemented]` (requirements) / `[Planned]` (test specs) with `Verification Method: On-Device Manual` until a physical Pixel / Play Console run on the signed **V5.0.0 Release/Beta (R8)** build is executed and attested below with real measurements, device serial/model, Android build, date, and operator signature. Pre-release debug and legacy `4.9.41` baselines are recorded transparently as `BASELINE (PENDING V5.0.0 BETA)` and never claimed as V5.0.0 `PASS`.

---

## Attestation Metadata (Physical Hardware & Telemetry Run)

- **Execution Status**: `PARTIAL BASELINE EXECUTED ON-DEVICE (4/7 measured; V5.0.0 Beta R8 & outdoor battery/RTK pending)`
- **Reference Device Model**: `Google Pixel 10 (Serial: 66020DLCR002FL)`
- **Android OS / Build ID**: `Android 17 (API 37) / CP3A.261005.005`
- **App Version / Git Commit**: `com.atrainingtracker.debug 5.0.0-dev-2026-12-10_01_Frueh-1a3f1851 (vc 273)` & `com.atrainingtracker 4.9.41 (vc 272)`
- **Execution Date (UTC)**: `2026-12-10`
- **Operator**: `Rainer Blind (PO)`

---

## Group B Manual Protocol & Attestation Ledger

| REQ / TST ID | Budget Target | Verification Procedure & Exact Tooling | Device / Build | Date | Operator | Measured Value | Verdict |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `REQ-NFR-004` / `TST-NFR-004` | `< 5.0%` single-core CPU | 30-min screen-off active GNSS + 2 BLE sensors on Pixel; capture Android Studio CPU Profiler / `simpleperf` & `adb shell dumpsys cpuinfo` | `<TBD>` | `<TBD>` | `<TBD>` | `<NOT MEASURED>` | `PENDING MANUAL` |
| `REQ-NFR-006` / `TST-NFR-006` | `<= 5.0%/h` bg / `<= 12.0%/h` fg | Unplugged >= 90% SoC; `adb shell dumpsys batterystats --reset`; 60-min bg screen-off + 60-min fg cockpit map (50% brightness); Battery Historian | `<TBD>` | `<TBD>` | `<TBD>` | `<NOT MEASURED>` | `PENDING MANUAL` |
| `REQ-NFR-012` / `TST-NFR-012` | `< 16.6 ms` p95 (60 FPS) | 60-sec live `SensorGridScreen` 1-Hz streaming; `adb shell dumpsys gfxinfo com.atrainingtracker.debug framestats` or Macrobenchmark `FrameTimingMetric` | `Pixel 10 (66020DLCR002FL) / Android 17 CP3A.261005.005 / .debug 5.0.0-dev-1a3f1851` | `2026-12-10` | `Rainer Blind (PO)` | `6,086 frames; jank 4.04% (246); p50=7ms, p90=15ms, p95=22ms, p99=61ms; GPU p99=2ms (un-minified debug Compose; re-run on V5.0.0 R8 Beta)` | `BASELINE (PENDING V5.0.0 BETA)` |
| `REQ-NFR-015` / `TST-NFR-015` | TTID `<= 1200 ms`, TTFD `<= 1500 ms` | Force-stop app; >= 5 cold launches via `adb shell am start -W` / Macrobenchmark `StartupMode.COLD`; record median/p95 | `Pixel 10 (66020DLCR002FL) / Android 17 CP3A.261005.005 / .debug 1a3f1851 & Rel 4.9.41` | `2026-12-10` | `Rainer Blind (PO)` | `.debug 5.0.0-dev: median 1,704 ms, p95 1,749 ms (5 runs); Rel 4.9.41 (R8): median 397 ms, p95 453 ms (5 runs); re-run on V5.0.0 R8 Beta` | `BASELINE (PENDING V5.0.0 BETA)` |
| `REQ-NFR-016` / `TST-NFR-016` | p95 `<= 5.0 m`, RMSE `<= 3.0 m` | Open-sky field track on Pixel vs surveyed RTK ground-truth polyline; orthogonal cross-track projection on exported GPX | `<TBD>` | `<TBD>` | `<TBD>` | `<NOT MEASURED>` | `PENDING MANUAL` |
| `REQ-NFR-017` / `TST-NFR-017` | Crash-free `>= 99.5%` (staging `>= 99.0%`) | Export rolling 30-day session crash-free percentage from Google Play Console Android Vitals / Crashlytics | `Firebase Crashlytics 30d (2026-11-11..12-10) / Legacy Prod 4.9.41 (vc 272)` | `2026-12-10` | `Rainer Blind (PO)` | `94.56% crash-free sessions (88.82% users; 39 crashes / 19 users on legacy 4.9.x; all app-code causes fixed in V5.0.0; small-cohort sensitivity; ATT-10434 sha256:8e4a320a...)` | `BASELINE (PENDING V5.0.0 BETA)` |
| `REQ-NFR-018` / `TST-NFR-018` | ANR `<= 0.05%` (main-thread `< 100 ms`) | Export rolling 30-day user-perceived ANR rate from Play Console Android Vitals + on-device StrictMode/Perfetto check | `Firebase Crashlytics 30d (2026-11-11..12-10) / Legacy Prod 4.9.41 (vc 272)` | `2026-12-10` | `Rainer Blind (PO)` | `1 ANR / 1 user on legacy 4.9.41 (com.google.android.gms.policy_maps_core_dynamite, Nov 28; ATT-10434 sha256:8e4a320a...)` | `BASELINE (PENDING V5.0.0 BETA)` |
