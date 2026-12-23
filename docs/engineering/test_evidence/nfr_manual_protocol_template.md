# Non-Functional Requirements — Attested On-Device Manual Verification Protocol

**[ATTESTED ON-DEVICE — ALL 7 GROUP B NFRs EXECUTED ON PIXEL 10 & CRASHLYTICS (V5.0.0 BETA R8 + PO WAIVERS)]**

**Ticket**: `ATT-8158` (`REQ-PRO-113.2`), Execution Tracking: `ATT-10434` | **Standard**: ASPICE 4.0 `SWE.2 BP3`, `SWE.6 BP3`  
**Scope**: Physical-Hardware, Battery, Render Timing, GNSS Field & Play Vitals NFRs (`Group B`: `REQ-NFR-004, 006, 012, 015, 016, 017, 018`)

> **Evidence Honesty Policy**: None of the 7 NFRs below can be measured authentically on a host JVM or Robolectric shadow environment. Every measurement below is backed by real physical Pixel 10 (`66020DLCR002FL`) dumps or Firebase Crashlytics exports attached to `ATT-10434` with SHA-256 hashes, device serial/model, Android build, date, and PO attestation. Where a test used a conservative `.debug` upper bound (`REQ-NFR-006` fg), RTK-free multi-day repeatability (`REQ-NFR-016`), pre-GA beta staging cohort (`REQ-NFR-017`/`018`), or accepted a tracked follow-up optimization (`REQ-NFR-004` -> `ATT-10829`), the PO waiver is recorded transparently.

---

## Attestation Metadata (Physical Hardware & Telemetry Run)

- **Execution Status**: `ATTESTED ON-DEVICE (7/7 executed on Pixel 10 & Crashlytics 2026-12-21..2026-12-23; V5.0.0 Beta R8 + PO waivers recorded)`
- **Reference Device Model**: `Google Pixel 10 (Serial: 66020DLCR002FL)`
- **Android OS / Build ID**: `Android 17 (API 37) / CP3A.261005.005 (Dec 21) & CP4A.261205.008.B3 (Dec 22–23)`
- **App Version / Git Commit**: `com.atrainingtracker 5.0.0-beta.2026-12-20 (vc 275, signed R8 Beta)` & `com.atrainingtracker.debug 5.0.0-dev-2026-12-22_03_Nacht-0b86dee1 (vc 275, fg battery upper bound)`
- **Execution Date (UTC)**: `2026-12-23`
- **Operator**: `Rainer Blind (PO)`

---

## Group B Manual Protocol & Attestation Ledger

| REQ / TST ID | Budget Target | Verification Procedure & Exact Tooling | Device / Build | Date | Operator | Measured Value | Verdict |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `REQ-NFR-004` / `TST-NFR-004` | `< 5.0%` single-core CPU | 30-min screen-off active GNSS + 2 BLE sensors on Pixel; capture Android Studio CPU Profiler / `simpleperf` & `adb shell dumpsys cpuinfo` | `Pixel 10 (66020DLCR002FL) / Android 17 CP4A.261205.008.B3 / R8 Beta 5.0.0-beta.2026-12-20 (vc 275)` | `2026-12-22` | `Rainer Blind (PO)` | `70-min screen-off run: persistent app threads 4.82% single-core (< 5.0%; Main 1.09%, DefaultDispatch 1.96%, Binder 1.14%), CPU rail 0.101 mAh (94.7% efficiency cores @ 849 MHz); total process CPU 18.82% from raw .csv.gz sidecars + export (13.99%); PO accepted deviation tracked in ATT-10829 (ATT-10434 sha256:3c40e5d7...)` | `PASS WITH PO WAIVER (ATT-10829)` |
| `REQ-NFR-006` / `TST-NFR-006` | `<= 5.0%/h` bg / `<= 12.0%/h` fg | Unplugged >= 90% SoC; `adb shell dumpsys batterystats --reset`; 60-min bg screen-off + 60-min fg cockpit map (50% brightness); Battery Historian | `Pixel 10 (66020DLCR002FL) / Android 17 CP4A.261205.008.B3 / R8 Beta vc 275 (bg) & .debug 0b86dee1 (fg)` | `2026-12-23` | `Rainer Blind (PO)` | `Screen-off bg (2026-12-22, R8 Beta, 70 min): 3.95%/h whole-device (0.98%/h app FGS; <= 5.0%/h PASS). Screen-on fg (2026-12-23, 2h 03m ride on .debug upper bound, adaptive dark): 6.94%/h whole-device / 6.12%/h SoC (1.40%/h app fg; <= 12.0%/h PASS; PO waiver accepting un-minified .debug upper bound; ATT-10434 sha256:c6c9dd7f...)` | `PASS (PO WAIVER ON FG .debug UPPER BOUND)` |
| `REQ-NFR-012` / `TST-NFR-012` | `< 16.6 ms` p95 (60 FPS) | 60-sec live `SensorGridScreen` 1-Hz streaming; `adb shell dumpsys gfxinfo com.atrainingtracker framestats` or Macrobenchmark `FrameTimingMetric` | `Pixel 10 (66020DLCR002FL) / Android 17 CP3A.261005.005 / R8 Beta 5.0.0-beta.2026-12-20 (vc 275)` | `2026-12-21` | `Rainer Blind (PO)` | `Post-ATT-10681: 62s steady 1-Hz SensorGridScreen p50=12ms, p90=15ms, p95=15ms (< 16.6ms), p99=17ms, jank 3.23% (2/62); 10s tab swipe p95=16ms (< 16.6ms), jank 2.78% (12/432); GPU p95=2ms (ATT-10434 sha256:90200247...)` | `PASS` |
| `REQ-NFR-015` / `TST-NFR-015` | TTID `<= 1200 ms`, TTFD `<= 1500 ms` | Force-stop app; >= 5 cold launches via `adb shell am start -W` / Macrobenchmark `StartupMode.COLD`; record median/p95 | `Pixel 10 (66020DLCR002FL) / Android 17 CP3A.261005.005 / R8 Beta 5.0.0-beta.2026-12-20 (vc 275)` | `2026-12-21` | `Rainer Blind (PO)` | `5x cold launches (am start -W): 218, 214, 172, 278, 191 ms -> Median 214 ms, Max/p95 278 ms (> 4.3x faster than 1,200 ms TTID / 1,500 ms TTFD budget)` | `PASS` |
| `REQ-NFR-016` / `TST-NFR-016` | p95 `<= 5.0 m`, RMSE `<= 3.0 m` | Open-sky field track on Pixel vs surveyed RTK ground-truth polyline; orthogonal cross-track projection on exported GPX | `Pixel 10 (66020DLCR002FL) / Android 17 CP3A.261005.005 / R8 Beta 5.0.0-beta.2026-12-20 (vc 275)` | `2026-12-21` | `Rainer Blind (PO)` | `Multi-day cross-track repeatability (÷ sqrt(2)): Zum Bäcker 3x 1.95 km road cycling ATT_FUSED p95=2.69–3.13 m, RMSE=1.35–1.42 m (GPS p95=2.39–2.84 m); Prinzessin Runde 8.7 km wooded run p95=4.28 m, RMSE=2.29 m; PO waiver accepting repeatability in lieu of RTK rover` | `PASS WITH PO WAIVER (REPEATABILITY)` |
| `REQ-NFR-017` / `TST-NFR-017` | Crash-free `>= 99.5%` (staging `>= 99.0%`) | Export rolling 30-day session crash-free percentage from Google Play Console Android Vitals / Crashlytics | `Firebase Crashlytics 7d (2026-12-15..12-21) / V5.0.0 Beta (vc 274/275)` | `2026-12-21` | `Rainer Blind (PO)` | `5.0.0-beta.* (vc 274/275): 0 crashes (100% crash-free on beta cohort; >= 99.0% staging met; all 9 open crashes in 7d window are legacy 4.9.40–4.9.41, fixed in V5.0.0); PO waiver for pre-GA cohort volume, 30d prod tracked post-GA (ATT-10434 sha256:44542eef...)` | `PASS (BETA STAGING; PO WAIVER PRE-GA)` |
| `REQ-NFR-018` / `TST-NFR-018` | ANR `<= 0.05%` (main-thread `< 100 ms`) | Export rolling 30-day user-perceived ANR rate from Play Console Android Vitals + on-device StrictMode/Perfetto check | `Firebase Crashlytics 7d (2026-12-15..12-21) / V5.0.0 Beta (vc 274/275)` | `2026-12-21` | `Rainer Blind (PO)` | `5.0.0-beta.* (vc 274/275): 0 ANRs (0.00% <= 0.05% budget; 0 ANRs across all versions in 7d window); PO waiver for pre-GA cohort volume, 30d prod tracked post-GA (ATT-10434 sha256:44542eef...)` | `PASS (BETA STAGING; PO WAIVER PRE-GA)` |
