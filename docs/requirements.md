# aTrainingTracker: Living Requirements Specification (Master Index)

**Document ID**: `DOC-REQ-INDEX`  
**Version**: 1.0.239  
**Status**: Reviewed  
**Approver**: Pending PO Sign-Off  

This master index links to the 18 domain-sharded requirement files under `docs/requirements/`.
Living requirements use multi-line Markdown headings (`### REQ-XXX: Title [Status]`) to eliminate single-line table bloat (ATT-4594, `REQ-PRO-028`) and adhere to the `<= 4,000`-line shard cap (`REQ-PRO-093.3`, `REQ-PRO-127.3`).

## Domain Requirement Shards

| Domain Shard | Scope & Functional Areas | Prefixes | Total | Verified | Implemented | Planned / Open |
| :--- | :--- | :--- | :---: | :---: | :---: | :---: |
| [Tracking & Live Sensor Cockpit (Part 1)](requirements/req_tracking_cockpit_part1.md) | Live sensor telemetry, Bluetooth/ANT+ connectivity, filtering, GPS/tracking lifecycle. | `CON`, `FIL`, `SEN`, `TRK`, `WEA` | 111 | 100 | 11 | 0 |
| [Tracking & Live Sensor Cockpit (Part 2)](requirements/req_tracking_cockpit_part2.md) | Live sensor telemetry, Bluetooth/ANT+ connectivity, filtering, GPS/tracking lifecycle. | `CON`, `FIL`, `SEN`, `TRK` | 49 | 49 | 0 | 0 |
| [Tracking & Live Sensor Cockpit (Part 3)](requirements/req_tracking_cockpit_part3.md) | Live sensor telemetry, Bluetooth/ANT+ connectivity, filtering, GPS/tracking lifecycle. | `CON`, `FIL`, `SEN`, `TRK` | 75 | 75 | 0 | 0 |
| [Post-Workout Analytics & Periods](requirements/req_aftermath_periods.md) | Post-workout analytics, period statistics, zone distributions, HRV/workout dynamics, radar analytics. | `HRV`, `PER`, `RAD`, `SPT`, `WKO` | 78 | 64 | 14 | 0 |
| [Maps, Polylines & Navigation](requirements/req_maps_navigation.md) | Map rendering, polylines, climbs, navigation overlays, GPX track follow-me, radar map overlays. | `CLM`, `GEO`, `MAP`, `NAV`, `RAD` | 83 | 71 | 12 | 0 |
| [Persistence, Migration & Cloud Export (Part 1)](requirements/req_data_migration_export_part1.md) | Database schema, backup/restore, migration pipelines, Strava/cloud upload, FIT/GPX/radar export. | `DAT`, `EXP`, `EXT`, `MIG`, `RAD` | 114 | 99 | 15 | 0 |
| [Persistence, Migration & Cloud Export (Part 2)](requirements/req_data_migration_export_part2.md) | Database schema, backup/restore, migration pipelines, Strava/cloud upload, FIT/GPX export. | `DAT`, `EXP` | 49 | 49 | 0 | 0 |
| [Settings, Profiles & Localization](requirements/req_settings_profiles.md) | Athlete settings, bike/sensor profiles, privacy zones, data stores, monetization, and 9-locale parity. | `LOC`, `PRI`, `SET` | 139 | 124 | 15 | 0 |
| [UI Components & Design System (Part 1)](requirements/req_ui_design_system_part1.md) | Jetpack Compose design system, UI components, typography, dialogs, gestures, and layout contracts. | `UI` | 148 | 119 | 29 | 0 |
| [UI Components & Design System (Part 2)](requirements/req_ui_design_system_part2.md) | Jetpack Compose design system, UI components, typography, dialogs, gestures, and layout contracts. | `UI` | 79 | 78 | 1 | 0 |
| [UI Components & Design System (Part 3)](requirements/req_ui_design_system_part3.md) | Jetpack Compose design system, UI components, typography, dialogs, gestures, and layout contracts. | `UI` | 75 | 74 | 1 | 0 |
| [UI Components & Design System (Part 4)](requirements/req_ui_design_system_part4.md) | Jetpack Compose design system, UI components, typography, dialogs, gestures, and layout contracts. | `UI` | 78 | 78 | 0 | 0 |
| [UI Components & Design System (Part 5)](requirements/req_ui_design_system_part5.md) | Jetpack Compose design system, UI components, typography, dialogs, gestures, and layout contracts. | `UI` | 56 | 56 | 0 | 0 |
| [UI Components & Design System (Part 6)](requirements/req_ui_design_system_part6.md) | Jetpack Compose design system, UI components, typography, dialogs, gestures, and layout contracts. | `UI` | 51 | 51 | 0 | 0 |
| [Engineering Process, Stability & Architecture (Part 1)](requirements/req_process_stability_part1.md) | ASPICE governance, infinite context, crash stability, build architecture, security, and developer tools. | `ARC`, `BLD`, `LIV`, `NFR`, `PRO`, `SEC`, `STB`, `TOOL`, `TST` | 110 | 84 | 26 | 0 |
| [Engineering Process, Stability & Architecture (Part 2)](requirements/req_process_stability_part2.md) | ASPICE governance, infinite context, crash stability, build architecture, security, and developer tools. | `PRO` | 108 | 106 | 1 | 1 |
| [Jubilee Milestones & App Reviews](requirements/req_aftermath_reviews.md) | Milestone workout auto-naming, jubilee achievements, Google Play in-app reviews, athlete feedback, and supporter tier promotions. | `REV` | 23 | 23 | 0 | 0 |
| [Store Presence](requirements/req_store_presence.md) | Store presence, Google Play listings, screenshots, store metadata contract testing, and release governance. | `STP` | 11 | 11 | 0 | 0 |

**Total Living Requirements**: 1437 across 18 domain shards.

---

## Developer & AI Agent Guidelines
* **Reading Living Requirements**: View the relevant domain shard directly (`view_file` on `docs/requirements/req_<domain>.md`), keeping each file small (~100–350 KB) and well within tool output limits.
* **Adding / Modifying Requirements**: Append or amend requirements using the standard multi-line section format:
  ```markdown
  ### REQ-DOM-NNN: Formal Title [Status]
  - **Tests**: `TST-DOM-NNN` | **Tickets**: `ATT-XXXX`
  - **Priority**: Critical / High / Medium / Low
  - **Type**: Functional / Non-Functional
  - **Verification Method**: Unit / Integration / On-Device Manual / Review / Formal Analysis
  - **Implementation**: `TargetComponent.kt`
  - **Rationale**: Architectural justification...
  - **Description**: Normative contract specification...
  ```
* **Chesterton's Fence Archaeology**: When modifying an existing requirement, ensure the corresponding Stage 2 specification contains all 4 mandatory archaeology fields (`verify_requirement_governance.py`).

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.0` | 2026-11-17 | AI Agent (`ATT-8164`) | `ATT-8164` | Added standardized `DOC-REQ-INDEX` work-product control header and Change History. |
| `1.0.6` | 2026-11-17 | AI Agent (`ATT-8168`) | `ATT-8168` | Promoted `REQ-PRO-122` to `[Verified]` and synced shard counts. |
| `1.0.20` | 2026-11-18 | AI Agent (`ATT-8206`) | `ATT-8206` | Reconciled master requirements index across `27` <=4000-line split shards (`1239` REQs / `1246` TSTs) post `ATT-8717`/`ATT-8712` integration. |
| `1.0.21` | 2026-11-18 | AI Agent (`ATT-8710`) | `ATT-8710` | Added `REQ-HRV-044` / `TST-HRV-044` [Verified] for DFA alpha 1 3-zone graph and scatter coloring. |
| `1.0.23` | 2026-11-18 | AI Agent (`ATT-8749`) | `ATT-8749` | Added `REQ-UI-2785` [Verified] (175x120 dp Lieblingsorte map preview) post-`ATT-8714` (`1.0.22`) sync. |
| `1.0.24` | 2026-11-18 | AI Agent (`ATT-8205`) | `ATT-8205` | Added `REQ-PRO-128` [Verified] (hardened `sprint_metrics`, `jira_util`, and Höchstmaß gate/verdict/ADF/risk parity). |
| `1.0.25` | 2026-11-18 | AI Agent (`ATT-8204`) | `ATT-8204` | Refined `REQ-PRO-062` (`[Planned]`) in `req_process_stability_part2.md` (`record_review()` human vs AI classification & `sprint_2026-46.4.md`/`sprint_2026-47.1.md` correction). |
| `1.0.26` | 2026-11-18 | AI Agent (`ATT-8204`) | `ATT-8204` | Promoted `REQ-PRO-062` to `[Implemented]` in Stage 4 (`tools/jira_util.py`, `tools/hoechstmass/tools/jira_util.py`, `sprint_2026-46.4.md`, `sprint_2026-47.1.md`). |
| `1.0.27` | 2026-11-18 | AI Agent (`ATT-8204`) | `ATT-8204` | Promoted `REQ-PRO-062` to `[Verified]` after Stage 5 verification (`4/4` ATT-8204 tests PASS, `--check-reviews` `13/13`, governance `exit 0`). |
| `1.0.28` | 2026-11-18 | AI Agent (`ATT-8679`) | `ATT-8679` | Updated `REQ-TRK-062` & `REQ-TRK-064` [Verified] (remove green `RadarStatusBadgePill` clear-state circle permanently). |
| `1.0.29` | 2026-11-18 | AI Agent (`ATT-8748`) | `ATT-8748` | Refined `REQ-UI-493` [Verified] (`175x120 dp` Lieblingsstrecken thumbnail + `360.dp` guard + bounds seeding). |
| `1.0.31` | 2026-11-18 | AI Agent (`ATT-8203`) | `ATT-8203` | Added `REQ-PRO-129` [Verified] (ADR-001 reconciliation, 16-file God-class ratchet, `workout_repository.md`, layout guard, `tst_process_stability_part{1,2}.md`). |
| `1.0.32` | 2026-11-18 | AI Agent (`ATT-8678`) | `ATT-8678` | Updated `REQ-CON-047` & `REQ-CON-048` [Verified] (shared `RadarLightModeGrid` extracted across `RadarLightQuickSwitchSheet` & `EditDeviceDialog`). |
| `1.0.33` | 2026-11-18 | AI Agent (`ATT-8097`) | `ATT-8097` | Added `REQ-UI-2786` [Verified] (uniform `32.dp` primary header actions, `[Tune]` pill + divider, universal `⇄` cluster switcher, 9-locale tooltips). |
| `1.0.34` | 2026-11-18 | AI Agent (`ATT-8676`) | `ATT-8676` | Added `REQ-TRK-088` [Verified] (`MyHelper.getUnitsId`/`getShortUnitsId` `RADAR_APPROACH_SPEED_mps` unit mapping, `SensorType.java` & `sensor_units.md` sync). |
| `1.0.35` | 2026-11-18 | AI Agent (`ATT-8202`) | `ATT-8202` | Added `REQ-PRO-130` [Verified] (SWE.2 heap/cache/map budgets, `LruCache(64)` `recentHrvThresholdsCache`, `ClusterWorkoutDataPort` `IF-SWE-05` decoupling, `10`-file upward-import ratchet). |
| `1.0.36` | 2026-11-18 | AI Agent (`ATT-8881`) | `ATT-8881` | Added `REQ-FIL-026` [Verified] (1-Hz barometric ingestion rate-matching & adaptive cyclic pocket-jitter `varBaro` scaling in `AltitudeAndSlopeDevice_ATTFused` & `KinematicAltitudeSlopeEkf`). |
| `1.0.37` | 2026-11-18 | AI Agent (`ATT-8733`) | `ATT-8733` | Added `REQ-TRK-089` [Verified] (`RadarFullScreenThreatOverlay` non-clipping V2 markers, touch-transparent `Box`, `.layout` clamping, `Color.kt` map-backdrop tokens, `Rule 8.5` PNG). |
| `1.0.38` | 2026-11-18 | AI Agent (`ATT-8201`) | `ATT-8201` | Added `REQ-PRO-131` [Verified] (`21/21` `SYSREQ-*` covering Polar `8.6.0`/DEM/Maps/IMU/Radar/Swim/HRV/Recovery, `SYS.3` v1.2.1 sync, `GRANDFATHERED_SYSREQS` removed, Stage 1/2 `SYS.2/SYS.3` impact gate). |
| `1.0.39` | 2026-11-18 | AI Agent (`ATT-8200`) | `ATT-8200` | Refined `REQ-PRO-074` (`[Planned]`, `req_process_stability_part2.md`) for `ERROR:`/`FAIL:` threshold gating, `category_3_code_tags_without_spec`/`category_4_tsts_not_cited_back` keys, subprocess JSON parsing, and `V<ver>__<code>` dossier normalization. |
| `1.0.40` | 2026-11-18 | AI Agent (`ATT-8200`) | `ATT-8200` | Promoted `REQ-PRO-074` to `[Implemented]` in Stage 4 (`tools/generate_release_verification_summary.py`, `docs/releases/README.md`, `tools/test_generate_release_verification_summary.py`). |
| `1.0.41` | 2026-11-18 | AI Agent (`ATT-8200`) | `ATT-8200` | Promoted `REQ-PRO-074` to `[Verified]` after Stage 5 verification (`tools.test_generate_release_verification_summary` `22/22` OK, `ReleaseManagerSystemEvidenceContractTest` `4/4` PASS, governance `exit 0`). |
| `1.0.44` | 2026-11-18 | AI Agent (`ATT-8875`) | `ATT-8875` | Promoted `REQ-PRO-100` to `[Verified]` after Stage 5 verification (`tools.test_jira_accounts` `102/102` OK, `tools/hoechstmass/tools` `62/62` OK, `tools.test_generate_test_evidence` `8/8` OK, `HoechstmassToolingContractTest` `4/4` PASS, governance `exit 0`). |
| `1.0.45` | 2026-11-18 | AI Agent (`ATT-8880`) | `ATT-8880` | Added `REQ-FIL-027` [Verified] (monotonic `TIME_TOTAL` timestamp reconstruction, rolling 1.0-s gyro averaging, stationary ZUPT/RTS decoupling, `DISTANCE_m_LAP` & stream subsampling parity, 9-locale `filterSlewOnly()` + `2.0 m` hysteresis). |
| `1.0.46` | 2026-11-18 | AI Agent (`ATT-8880`) | `ATT-8880` | Stage 4 Bounce 1/3 heal: wheel-speed column match hardening, `.isFinite()` sanitization, `baseEpochMs`/`wallJumpPastTimeTotal` re-anchoring (`REQ-FIL-027` -> `[Implemented]`). |
| `1.0.47` | 2026-11-18 | AI Agent (`ATT-8880`) | `ATT-8880` | Promoted `REQ-FIL-027` to `[Verified]` in Stage 5 (Bounce 1/3) on `8a976a35` (`58/58` + `62/62` Tier 1 PASS, governance `exit 0`). |
| `1.0.48` | 2026-11-19 | AI Agent (`ATT-8998`) | `ATT-8998` | Added `REQ-CON-051` [Implemented] (non-blocking BLE search-queue timeout handoff & decoupled mid-session background reconnect, `DeviceManager.java` `1,707` LoC). |
| `1.0.49` | 2026-11-19 | AI Agent (`ATT-8998`) | `ATT-8998` | Promoted `REQ-CON-051` to `[Verified]` in Stage 5 following targeted unit/contract verification, static baselines, and emulator check. |
| `1.0.50` | 2026-11-19 | AI Agent (`ATT-8998`) | `ATT-8998` | Stage 6 Bounce 1/3 heal: guarded `mSearchTimeoutRunnable` on `CONNECTED_TO_GATT`/`CONNECTED_WITH_SERVICE` (`REQ-CON-051` -> `[Implemented]`). |
| `1.0.51` | 2026-11-19 | AI Agent (`ATT-8998`) | `ATT-8998` | Promoted `REQ-CON-051` to `[Verified]` in Stage 5 (Bounce 1/3) (`125/125` `--rerun-tasks` PASS, governance `exit 0`). |
| `1.0.64` | 2026-11-19 | AI Agent (`ATT-8891`, `--as agent1`) | `ATT-8891` | Added & verified `REQ-FIL-030` (`[Verified]`, `Total=1265`, `Verified=1023`) for kinematic `BSportType` inference & moving-speed sport identity. |
| `1.0.67` | 2026-11-19 | AI Agent (`ATT-8917`, `--as agent1`) | `ATT-8917` | Added & verified `REQ-FIL-031` (`[Verified]`, `Total=1266`, `Verified=1036`, Bounce 1 healed atop `73ff0cdd`) for triathlon/duathlon/brick multisport transition detection, retroactive anchoring & automatic named laps. |
| `1.0.112` | 2026-11-21 | Lane 1 Author (`ATT-9345`, `--as agent1`) | `ATT-9345` | Synchronized master index for `REQ-SET-126` (`[Planned]`, `Total=1317`, `Verified=1190`, `Implemented=125`, `Planned=2`). |
| `1.0.113` | 2026-11-21 | Lane 1 Author (`ATT-9345`, `--as agent1`) | `ATT-9345` | Synchronized master index for `REQ-SET-126` (`[Implemented]`, `Total=1317`, `Verified=1190`, `Implemented=126`, `Planned=1`). |
| `1.0.114` | 2026-11-21 | Lane 1 Author (`ATT-9345`, `--as agent1`) | `ATT-9345` | Synchronized master index for `REQ-SET-126` (`[Verified]`, `Total=1317`, `Verified=1191`, `Implemented=125`, `Planned=1`). |
| `1.0.115` | 2026-11-21 | Lane 1 Author (`ATT-9345`, `--as agent1`) | `ATT-9345` | Synchronized master index for `REQ-SET-126` Bounce 1 heal (`[Implemented]`, `Total=1317`, `Verified=1190`, `Implemented=126`, `Planned=1`). |
| `1.0.116` | 2026-11-21 | Lane 1 Author (`ATT-9345`, `--as agent1`) | `ATT-9345` | Synchronized master index for `REQ-SET-126` Bounce 1 (`[Verified]`, `Total=1317`, `Verified=1191`, `Implemented=125`, `Planned=1`). |
| `1.0.117` | 2026-11-22 | Lane 2 Author (`ATT-9567`, `--as agent1`) | `ATT-9567` | Synchronized master index for `REQ-PRO-136` (`[Verified]`, `Total=1319`, `Verified=1193`, `Implemented=125`, `Planned=1`). |
| `1.0.118` | 2026-11-22 | Lane 2 Author (`ATT-9553`, `--as agent1`) | `ATT-9553` | Synchronized master index for `REQ-UI-2794` (`[Verified]`, `Total=1321`, `Verified=1195`, `Implemented=125`, `Planned=1`). |
| `1.0.120` | 2026-11-22 | Lane 1 Author (`ATT-6036`, `--as agent1`) | `ATT-6036` | Synchronized master index for `REQ-DAT-047` Bounce 1 (`[Verified]`, `Total=1323`, `Verified=1197`, `Implemented=125`, `Planned=1`). |
| `1.0.121` | 2026-11-22 | Lane 2 Author (`ATT-9508`, `--as agent1`) | `ATT-9508` | Synchronized master index for `REQ-UI-2795` (`[Verified]`, `Total=1324`, `Verified=1198`, `Implemented=125`, `Planned=1`). |
| `1.0.123` | 2026-11-22 | Lane 3 Author (`ATT-8122`, `--as agent1`) | `ATT-8122` | Synchronized master index for `[Planned]` `REQ-MIG-057` (`DatabaseSchemaRegistry` authoritative constants & non-eager `DatabaseConnectionManager` quiescence). |
| `1.0.124` | 2026-11-22 | Lane 3 Author (`ATT-8122`, `--as agent1`) | `ATT-8122` | Synchronized master index for `[Verified]` `REQ-MIG-057` (`94/94` PASS across 19 suites + live `emulator-5554` boot smoke `0` crashes). |
| `1.0.125` | 2026-11-22 | Lane 3 Author (`ATT-8123`, `--as agent1`) | `ATT-8123` | Synchronized master index for `[Planned]` `REQ-CON-055` (`RadarLightQuickSwitchSheet` required callbacks & StVZO-safe deferred BLE GATT registration). |
| `1.0.126` | 2026-11-22 | Lane 3 Author (`ATT-8123`, `--as agent1`) | `ATT-8123` | Synchronized master index for `[Verified]` `REQ-CON-055` (`140/140` PASS across 8 suites + Compose & live `emulator-5554` verification). |
| `1.0.127` | 2026-11-22 | Lane 3 Author (`ATT-8123`, `--as agent1`) | `ATT-8123` | Bounce 1 sync with `sprint/2026-11-22_01_Früh` (`ATT-6178`, `ATT-9172`) and concurrency hardening for `REQ-CON-055`. |
| `1.0.129` | 2026-11-22 | Lane 2 Author (`ATT-9164`, `--as agent1`) | `ATT-9164` | Synchronized master index for `[Verified]` `REQ-UI-2798` (zone-colored `HEART_RATE` & `POWER` curves, zone-orthogonal multi-source overlays, zone-boundary Y-axis labels & unzoned round-tick fallback; `66/66` PASS across 8 suites + Light/Dark AMOLED `Rule 8.5` PNG). |
| `1.0.128` | 2026-11-22 | Lane 3 Author (`ATT-8125`, `--as agent1`) | `ATT-8125` | Synchronized master index for `[Verified]` `REQ-UI-2799` (`Total=1330`, `Verified=1204`, `Implemented=125`, `Planned=1`; `PeriodsScreen` pure Compose day routing, `EditDeviceDialog` rotation/locale/Cancel safety, single bottom-sheet insets & `FilterBottomSheetScaffold` `imePadding()`). |
| `1.0.129` | 2026-11-22 | Lane 1 Author (`ATT-8124`, `--as agent1`) | `ATT-8124` | Added `req_tracking_cockpit_part3.md` (`REQ-TRK-093` `[Verified]`), synced with `sprint/2026-11-22_01_Früh` (`1c3fbfd8`, `ATT-8123`/`ATT-9170`), and hardened `MyBTLEDevice` pause concurrency (Bounce 1). |
| `1.0.132` | 2026-11-22 | Lane 2 Author (`ATT-9069`, `--as agent1`) | `ATT-9069` | Synchronized master index for `[Verified]` `REQ-PER-047` (Bounce 1 heal: strict `extractSensorSample` suffix allowlist, unit-reactive `LiveExtremaLabels`, `LiveWorkoutBroadcastTrackerTest` cleanup, sprint merge; `44/44` PASS across 8 suites + Light/Dark AMOLED `Rule 8.5` PNG). |
| `1.0.133` | 2026-11-22 | Lane 3 Author (`ATT-8126`, `--as agent1`) | `ATT-8126` | Promoted `REQ-UI-2800` to `[Verified]` (`req_ui_design_system_part5.md` v1.0.36; Bounce 1 healed: `136/136` PASS across 21 targeted suites, `0` compiler warnings, live `emulator-5554` PNGs & `0` crashes). |
| `1.0.135` | 2026-11-22 | Lane 1 Author (`ATT-6034`, `--as agent1`) | `ATT-6034` | Added and verified `REQ-TRK-094` `[Verified]` in `req_tracking_cockpit_part3.md` (`TrackerService.java` `3,180/3,220` LoC, `TrainingApplication.java` `2,038/2,050` LoC) and synchronized master index (`Total=1334`, `Verified=1208`, `Implemented=125`, `Planned=1`). |
| `1.0.139` | 2026-11-22 | Lane 1 Author (`ATT-8129`, `--as agent1`) | `ATT-8129` | Added and verified `REQ-UI-2801` `[Verified]` in `req_ui_design_system_part6.md` (`v1.0.29`) and synchronized master index grand totals (`Total=1344`, `Verified=1218`, `Implemented=125`, `Planned=1`). |
| `1.0.140` | 2026-11-22 | Lane 1 Author (`ATT-8130`, `--as agent1`) | `ATT-8130` | Added and verified `REQ-UI-2802` `[Verified]` in `req_ui_design_system_part6.md` (`v1.0.30`) and synchronized master index grand totals (`Total=1345`, `Verified=1219`, `Implemented=125`, `Planned=1`). |
| `1.0.142` | 2026-11-23 | Lane 2 Author (`ATT-9602`, `--as agent1`) | `ATT-9602` | Synchronized master index for `[Planned]` `REQ-FIL-040` in `req_tracking_cockpit_part3.md` (`v1.0.8`). |
| `1.0.143` | 2026-11-23 | Lane 2 Author (`ATT-9602`, `--as agent1`) | `ATT-9602` | Promoted `REQ-FIL-040` to `[Verified]` in `req_tracking_cockpit_part3.md` (`v1.0.10`) and synchronized master index (`Total=1348`). |
| `1.0.144` | 2026-11-23 | Lane 1 Author (`ATT-8131`, `--as agent1`) | `ATT-8131` | Added and verified `REQ-PER-056` (`[Verified]`, `.1`–`.4`) in `req_aftermath_periods.md` (`v1.0.40`) for replacing `PeriodSummaries.db` with stateless reactive in-memory `PeriodsRepository` projection and synchronized master index (`Total=1349`). |
| `1.0.145` | 2026-11-23 | Lane 2 Author (`ATT-9601`, `--as agent1`) | `ATT-9601` | Synchronized master index for `[Planned]` `REQ-FIL-041` in `req_tracking_cockpit_part3.md` (`v1.0.11`). |
| `1.0.146` | 2026-11-23 | Lane 2 Author (`ATT-9601`, `--as agent1`) | `ATT-9601` | Promoted `REQ-FIL-041` to `[Verified]` in `req_tracking_cockpit_part3.md` (`v1.0.12`) and synchronized master index (`Total=1350`). |
| `1.0.147` | 2026-11-23 | Lane 2 Author (`ATT-9600`, `--as agent1`) | `ATT-9600` | Synchronized master index for `[Planned]` `REQ-FIL-042` in `req_tracking_cockpit_part3.md` (`v1.0.13`). |
| `1.0.148` | 2026-11-23 | Lane 2 Author (`ATT-9600`, `--as agent1`) | `ATT-9600` | Promoted `REQ-FIL-042` to `[Verified]` in `req_tracking_cockpit_part3.md` (`v1.0.14`) and synchronized master index (`Total=1351`). |
| `1.0.149` | 2026-11-23 | Lane 1 Author (`ATT-8132`, `--as agent1`) | `ATT-8132` | Added and verified `REQ-CON-056` (`[Verified]`, `.1`–`.4`) in `req_tracking_cockpit_part3.md` (`v1.0.17`) and synchronized master index (`Total=1352`). |
| `1.0.154` | 2026-11-23 | Lane 1 Author (`ATT-8134`, `--as agent1`) | `ATT-8134` | Added and verified `REQ-UI-2803` (`[Verified]`, `.1`–`.3`) in `req_ui_design_system_part6.md` (`v1.0.31`) and synchronized master index (`Total=1357`, `Verified=1231`). |
| `1.0.158` | 2026-11-23 | Lane 2 Author (`ATT-9611`, `--as agent1`) | `ATT-9611` | Synchronized master index for `[Verified]` `REQ-SET-130` (`req_settings_profiles.md`, `Total=1361`, `Verified=1235`). |
| `1.0.159` | 2026-11-23 | Lane 2 Author (`ATT-9610`, `--as agent1`) | `ATT-9610` | Synchronized master index for `[Verified]` `REQ-UI-2804` (`req_ui_design_system_part6.md`, `Total=1362`, `Verified=1236`) and `REQ-UI-268.5` note (`req_ui_design_system_part2.md`). |
| `1.0.161` | 2026-11-23 | Lane 2 Author (`ATT-8991`, `--as agent1`) | `ATT-8991` | Synchronized master index for `[Planned]` `REQ-CON-057` (`req_tracking_cockpit_part3.md` `v1.0.18`, `Total=1363`, `Planned=2`). |
| `1.0.162` | 2026-11-23 | Lane 2 Author (`ATT-8991`, `--as agent1`) | `ATT-8991` | Synchronized master index for `[Verified]` `REQ-CON-057` (`req_tracking_cockpit_part3.md` `v1.0.19`, `Total=1363`, `Verified=1237`). |
| `1.0.179` | 2026-11-24 | Lane 1 Author (`ATT-8959`, `--as agent1`) | `ATT-8959` | Added and verified `REQ-TRK-098` (`[Verified]`, `.1`–`.3`) in `req_tracking_cockpit_part3.md` (`v1.0.40`) and synchronized master index (`Total=1380`). |
| `1.0.184` | 2026-11-24 | Lane 2 Author (`ATT-8723`, `--as agent1`) | `ATT-8723` | Synchronized master index for `REQ-CON-062` (`[Verified]`, `Total=1384`, `Verified=1258`, `Implemented=125`, `Planned=1`; Stage 6 Bounce 1/5 heal). |
| `1.0.185` | 2026-11-25 | Lane 2 Author (`ATT-8722`, `--as agent1`) | `ATT-8722` | Added and verified `REQ-CON-063` (`[Verified]`, `.1`–`.3`) in `req_tracking_cockpit_part3.md` (`v1.0.56`) and synchronized master index (`Total=1385`, `Verified=1259`). |
| `1.0.186` | 2026-11-25 | Lane 2 Author (`ATT-8446`, `--as agent1`) | `ATT-8446` | Added and verified `REQ-CON-064` (`[Verified]`, `.1`–`.3`) in `req_tracking_cockpit_part3.md` (`v1.0.58`) for Polar Live-IMU opt-in, pairing, and Android 13+ gating in `HrmSensorCapabilityHelper`, `SensorSourceDialog`, and `DevicesDatabaseManager`, and synchronized master index. |
| `1.0.188` | 2026-11-25 | Lane 3 Author (`ATT-9695`, `--as agent1`) | `ATT-9695` | Added and verified `REQ-FIL-046` (`[Verified]`, `.1`–`.3`) in `req_tracking_cockpit_part3.md` (`v1.0.61`) for Tier-4 `mResolvedBSportType` propagation (`TrackerService` -> `BANALService.getEffectiveBSportType()`), `KinematicSportTypeDiscriminator` `1.8 m/s` cycling carriage-vote floor, `25.0 s` sustained unclassified walking dwell in `SmartphoneImuCadenceEstimator`, and `SpeedAndLocationDevice_ATTFused` 1-Hz effective-sport sync (`Total=1387`, `Verified=1261`). |
| `1.0.195` | 2026-11-25 | Lane 3 Author (`ATT-8175`, `--as agent1`) | `ATT-8175` | Added & verified (`[Verified]`) `REQ-MAP-071` in `req_maps_navigation.md` (`v1.0.14`) and synchronized master index (`Total=1395`, `Verified=1269`). |
| `1.0.197` | 2026-11-25 | Lane 3 Author (`ATT-8174`, `--as agent1`) | `ATT-8174` | Added & verified (`[Verified]`) `REQ-MAP-072` in `req_maps_navigation.md` (`v1.0.16`) for Offline Maps Manager (`OfflineMapHeaderParser`, `OfflineMapCatalog`, `OfflineMapRepository`, `OfflineMapDownloadWorker`, `OfflineMapsScreen`, SAF import, scoped `maps/` storage) and synchronized master index (`Total=1397`, `Verified=1271`). |
| `1.0.201` | 2026-11-25 | Lane 3 Author (`ATT-9025`, `--as agent1`) | `ATT-9025` | Added & verified (`[Verified]`) `REQ-DAT-051` (`RaceResults` SQLite v33 companion table, repository CRUD, cascade delete & backup/FIT persistence) in `req_data_migration_export_part2.md` (`v1.0.63`) and synchronized master index (`Total=1401`). |
| `1.0.203` | 2026-11-25 | Lane 1 Author (`ATT-9027`, `--as agent1`) | `ATT-9027` | Added & verified (`[Verified]`) `REQ-REV-020` (Race History Evaluation view with official time/pace/speed & Overall/Age-Group placement/Top-% trends) in `req_aftermath_reviews.md` (`v1.0.14`) and synchronized master index. |
| `1.0.204` | 2026-11-25 | Lane 3 Author (`ATT-9026`, `--as agent1`) | `ATT-9026` | Added & verified (`[Verified]`) `REQ-WKO-040` (expandable Official Race Result form in Edit Workout, non-destructive untoggle & Workout Detail summary card) in `req_aftermath_periods.md` (`v1.0.46`) and synchronized master index. |
| `1.0.205` | 2026-11-25 | Lane 1 Author (`ATT-9712`, `--as agent1`) | `ATT-9712` | Added `[Planned]` `REQ-FIL-049` (`.1`–`.3`) in `req_tracking_cockpit_part3.md` (`v1.0.66`) for `KinematicSportTypeDiscriminator` stationary & coarse-GNSS (`acc > 20 m`) immunity and synchronized master index (`Total=1406`). |
| `1.0.206` | 2026-11-25 | Lane 1 Author (`ATT-9712`, `--as agent1`) | `ATT-9712` | Promoted `REQ-FIL-049` (`.1`–`.3`) to `[Verified]` in `req_tracking_cockpit_part3.md` (`v1.0.67`, `127/127` PASS across `10` targeted suites, `SpeedAndLocationDevice_ATTFused.kt = 1,495/1,500` LoC) and synchronized master index. |
| `1.0.207` | 2026-11-26 | Lane 1 Author (`ATT-9711`, `--as agent1`) | `ATT-9711` | Added `[Planned]` `REQ-EXP-052` (`.1`–`.3`) in `req_data_migration_export_part2.md` (`v1.0.64`) for `:app:replayRawTelemetry` `bundleDebugClassesToRuntimeJar` dependency and live-EKF barometer bucketing / `2.0 m` ascent hysteresis parity in `OfflineTelemetryReplayHarness` and synchronized master index (`Total=1407`). |
| `1.0.208` | 2026-11-26 | Lane 1 Author (`ATT-9711`, `--as agent1`) | `ATT-9711` | Promoted `REQ-EXP-052` (`.1`–`.3`) to `[Verified]` in `req_data_migration_export_part2.md` (`v1.0.65`, `91/91` PASS across `7` targeted suites + live `:app:replayRawTelemetry` PASS on all 4 Pixel 10 sessions, `0` `app/src/main/` edits) and synchronized master index. |
| `1.0.209` | 2026-11-26 | Lane 1 Author (`ATT-9710`, `--as agent1`) | `ATT-9710` | Added `[Planned]` `REQ-FIL-050` (`.1`–`.3`) in `req_tracking_cockpit_part3.md` (`v1.0.69`) for asymmetric handling-gated carriage transition priors & direction-agnostic relocation detection in `PhoneCarriageClassifier.kt` and synchronized master index (`Total=1409`). |
| `1.0.210` | 2026-11-26 | Lane 1 Author (`ATT-9710`, `--as agent1`) | `ATT-9710` | Promoted `REQ-FIL-050` (`.1`–`.3`) to `[Verified]` in `req_tracking_cockpit_part3.md` (`v1.0.70`, `111/111` PASS across `6` targeted/contract suites, `PhoneCarriageClassifier.kt = 1,476/1,500` LoC, `2026-11-22_081402` `BIKE_JERSEY_BACK = 0.0%` / `BIKE_FRONT_POCKET = 55.0%`) and synchronized master index. |
| `1.0.212` | 2026-11-26 | Lane 1 Author (`ATT-9722`, `--as agent1`) | `ATT-9722` | Added and verified `REQ-REV-023` (`.1`–`.4`) in `req_aftermath_reviews.md` (`v1.0.16`) for Workout Details Per-Workout MMP Curve Card and synchronized master index (`Total=1411`, `Verified=22` in `req_aftermath_reviews.md`). |
| `1.0.214` | 2026-11-26 | Lane 3 Author (`ATT-9739`, `--as agent1`) | `ATT-9739` | Added `[Planned]` `REQ-HRV-053` (`.1`–`.3`) in `req_aftermath_periods.md` (`v1.0.48`) for delayed resting Verity Sense optical PPI recovery after `recoverHrStream()` and synchronized master index (`Total=1413`, `Planned=2`). |
| `1.0.215` | 2026-11-26 | Lane 3 Author (`ATT-9739`, `--as agent1`) | `ATT-9739` | Promoted `REQ-HRV-053` (`.1`–`.3`) to `[Verified]` in `req_aftermath_periods.md` (`v1.0.49`, `102/102` PASS across 6 suites, `PolarOnlineStreamingBridge.kt = 1,483/1,500` LoC, clean `emulator-5554` smoke) and synchronized master index (`Total=1413`, `Verified=1287`, `Planned=1`). |
| `1.0.218` | 2026-11-26 | Lane 2 Author (`ATT-9742`, `--as agent1`) | `ATT-9742` | Added and verified `REQ-LOC-004` (`.1`–`.2`) in `req_settings_profiles.md` (`v1.0.63`) for chip-row `FlowRow` wrapping audit & `StressLocaleComposeTestHelper` and synchronized master index (`Total=1416`, `Verified=1290`, `Planned=1`). |
| `1.0.227` | 2026-11-27 | Lane 1 Author (`ATT-9799`, `--as agent1`) | `ATT-9799` | Added and verified `REQ-UI-2807` (`.1`–`.3`) in `req_ui_design_system_part6.md` (`v1.0.42`) for unified canonical red destructive confirmation dialog buttons (`AppDialogActions.DestructiveConfirmButton`) and synchronized master index (`Total=1425`, `Verified=1299`, `Planned=1`). |
| `1.0.236` | 2026-11-28 | Lane 1 Author (`ATT-9820`, `--as agent1`) | `ATT-9820` | Added and verified `REQ-MIG-064` (`.1`–`.3`) in `req_data_migration_export_part2.md` (`v1.0.76`) for cold-start timestamp outlier sanitization and gap-bounded `timeActive_s` and synchronized master index (`Total=1434`). |
| `1.0.239` | 2026-11-28 | Lane 3 Author (`ATT-9827`, `--as agent1`) | `ATT-9827` | Added `[Planned]` `REQ-STB-028` (`.1`–`.5`) in `req_process_stability_part2.md` (`v1.0.77`) for `CleanupMapView` pre-destroy teardown, viewport overlay/arrow culling, bounded climb overview & lazy hydration, inactive-tab map gating, and static cluster regex (`Total=1437`). |
