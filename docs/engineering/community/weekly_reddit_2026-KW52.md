# Weekly Read-Only Reddit Community & Product-Idea Scan: 2026-KW52

**Document ID**: `DOC-COMM-REDDIT-2026-KW52`  
**Version**: 1.0.0  
**Status**: Reviewed  
**Approver**: Pending PO Sign-Off  

**Ticket**: [ATT-10955](https://rainerblind.atlassian.net/browse/ATT-10955) (*[Verbesserung] Weekly Read-Only Reddit Community & Product-Idea Scan (2026-KW52)*)  
**Requirement**: `REQ-PRO-145` (`ATT-10061`, `ATT-10109`)  

| Field | Value |
| :--- | :--- |
| **Date** | 2026-12-26 |
| **ISO Week** | 2026-KW52 |
| **Parent Epic** | `ATT-2273` (*User Documentation, Feature Showcase and Video Guides*) |
| **Risk Tier** | `tier-c` (`2 SP`) |
| **Scan Mode** | 100% Credential-Free Read-Only (No Login, No OAuth, No Posting/Voting, No Auto-Ticket Creation) |
| **Prior Reports** | [`weekly_reddit_2026-KW49.md`](weekly_reddit_2026-KW49.md), [`weekly_reddit_2026-KW50.md`](weekly_reddit_2026-KW50.md), [`weekly_reddit_2026-KW51.md`](weekly_reddit_2026-KW51.md) (all prior URLs & threads deduplicated) |

---

## 1. Methodology, Boundaries & Subreddit Coverage

* **Strict Read-Only Boundary**: Zero Reddit logins, OAuth credentials, comments, votes, or CAPTCHA interactions were performed. Direct requests to `www.reddit.com/*.json` returned HTTP `403`, `*.rss` returned HTTP `404`/`429`, and `old.reddit.com` redirected to login, so discovery ran via read-only `search_web` (`domain: reddit.com`) with descriptive-User-Agent HTTP `HEAD` redirect resolution (`Location` headers) to verify every canonical `https://www.reddit.com/...` permalink, title, and publication date.
* **Target Subreddits Covered**: `r/cycling`, `r/bicycling`, `r/Velo`, `r/running`, `r/triathlon`, `r/Strava`, `r/Garmin`, `r/Polarfitness`, `r/polar`, `r/AndroidApps`, `r/fossdroid` (plus adjacent high-signal threads in `r/Zwift`, `r/droidappshowcase`, and `r/IMadeThis`).
  * High-signal fresh threads (`< 7 days` for Section A; `<= 14 days` for Section B) were captured across `r/cycling`, `r/Garmin`, `r/Polarfitness`, `r/Strava`, `r/Zwift`, `r/droidappshowcase`, and `r/IMadeThis`.
  * Targeted Dec 20–26 (`2026-KW52`) queries across `r/bicycling`, `r/Velo`, `r/running` (only routine recurring `Official Q&A` / `Achievements` / `Weekend` threads `1yp7qnc`, `1ypzi0u`, `1ysei05`, `1yt49uq`, `1ytthiy`), `r/triathlon`, `r/polar`, `r/AndroidApps`, and `r/fossdroid` surfaced no additional distinct non-KW49/KW50/KW51 sensor or app threads within the holiday week.
* **Codebase-First Gap Check (`app/src/main/`)**: Verified every capability against `app/src/main/` and `app/build.gradle` BEFORE finalizing Sections A & B:
  * *Garmin Varia Radar & Audio*: `ANTBikeRadarDevice.kt`, `BTLERadarDevice.java`, `RadarLightDeviceClient.kt`, `RadarAlertManager.kt`, `RadarAudioSynthesizer.kt`, `RadarOverlaySessionState.kt`, `RadarTopDownVehicleMarker.kt`, `RadarStatusBadgePill.kt`, `RadarTrafficSummaryCalculator.kt`.
  * *Offline Mapsforge Maps & Route Following*: `MapsforgeOfflineTileProvider.kt`, `OfflineMapDownloadWorker.kt`, `OfflineDemDownloadWorker.kt`, `OfflineMapHeaderParser.kt`, `OfflineMapStorage.kt`, `OfflineMapsViewModel.kt`, `RouteOnMapScreen.kt`.
  * *Polar Sensors, Health Connect & Morning HRV/Wellness*: `ANTHeartRateDevice.java`, `BTLEHeartRateDevice.java`, `PolarOnlineStreamingBridge.kt`, `PolarPmdStreamCoordinator.kt`, `PolarVeritySenseOfflineController.kt`, `PolarH10OfflineController.kt`, `PolarH10RetrySyncBanner.kt`, `HealthConnectManager.kt`, `HealthConnectRecordMapper.kt`, `HealthConnectMorningCheckMapper.kt`, `MorningHrvCheckScreen.kt`, `MorningHrvUiState.kt`, `HrvReadinessTrendCard.kt`, `WorkoutRpeFeelSection.kt`.
  * *Analytics, Load, Equipment & FOSS Flavor*: `TrackingTabsScreen.kt`, `PeriodsTabsScreen.kt`, `PeriodSummaryCard.kt`, `YearlyContributionGrid.kt`, `LegacyImportEngine.kt`, `FitWorkoutParser.kt`, `PowerOutlierClassifier.kt`, `PowerOutlierBanner.kt`, `SpeedAndLocationDevice.java`, `ExtendedRtsOdometrySmoother.kt`, `PerformanceManagementChartCalculator.kt`, `TrainingLoadThresholdResolver.kt`, `EquipmentViewModel.kt`, `SportingJourneyBadgeCatalog.kt`, `SensorQuotaReconciliationManager.kt`, and `app/src/main/AndroidManifest.xml`.
  * **Codebase-First Promotion Moves**: Two themes evaluated as potential Section B items—(1) *Subjective Sleep Quality & Wellness alongside objective readiness* (`MorningHrvUiState` `sleepQuality1To5`/`morningEnergy1To5`/`muscleFeel1To5` + `WorkoutRpeFeelSection`) and (2) *Resilient in-app offline map downloads with binary header & free-space validation* (`OfflineMapDownloadWorker` + `OfflineMapHeaderParser` + `OfflineMapStorage`)—were verified as **already implemented** and handled in **Section A** (`A5` and `A2`), with only the remaining narrow delta (*perceived-vs-objective divergence prompt*) kept in **Section B** (`B1`).

---

## 2. Section A — Helpful-Reply / Promotion Opportunities (7 Threads)

> **PO Posting Rule**: All replies below are drafts for **manual PO review and posting**. They disclose maintainer affiliation transparently, avoid hype/spam, and note Android-only scope and Free-tier limits (`1` paired external BLE/ANT+ sensor on Free tier via `SensorQuotaReconciliationManager.MAX_FREE_EXTERNAL_PAIRED_DEVICES = 1`; internal phone GNSS/barometer/pedometer excluded; unlimited external sensors on Supporter/Pioneer/Open-Source builds) where relevant.

### A1. `r/cycling` — *What single upgrade had the most impact for you?*
* **Subreddit + Title + Date + Direct URL**: `r/cycling` — *What single upgrade had the most impact for you?* (`2026-12-26`, <1 day old) — https://www.reddit.com/r/cycling/comments/1yu0p9g/what_single_upgrade_had_the_most_impact_for_you/
* **Reddit Discussion / Topic**: Cyclists share their highest-impact upgrades; top comments overwhelmingly single out a rear-facing **Garmin Varia radar** taillight for detecting approaching cars before you can hear them, reducing neck strain, and turning green once traffic clears.
* **App Solution / Highlight**: Verified in `app/src/main/`: `aTrainingTracker` natively supports both ANT+ and BLE radar units (`ANTBikeRadarDevice.kt`, `BTLERadarDevice.java`, `RadarLightDeviceClient.kt`) with full Smart Overlay and Compact Strip cockpit views (`RadarOverlaySessionState.kt`, `RadarTopDownVehicleMarker.kt`, `RadarStatusBadgePill.kt`), threat-adaptive audio synthesis (`RadarAlertManager.kt`, `RadarAudioSynthesizer.kt`), and post-ride passing-vehicle telemetry (`RadarTrafficSummaryCalculator.kt`)—letting Android riders use a Varia directly on a phone mount without buying a dedicated head unit.
* **Draft Reply**:
  > Totally agree on rear radar—once you ride with one on open roads it's hard to go back. Worth noting for anyone who wants Varia alerts without buying a dedicated head unit: on Android, **aTrainingTracker** (an open-source GPLv3 app I maintain) pairs directly with Garmin Varia over both BLE and ANT+ and gives you a live radar overlay strip, vehicle distance/speed markers, green all-clear flash, and customizable audio cues (Free tier supports 1 external sensor).

### A2. `r/cycling` — *GPS bike computers*
* **Subreddit + Title + Date + Direct URL**: `r/cycling` — *GPS bike computers* (`2026-12-25`, 1 day old) — https://www.reddit.com/r/cycling/comments/1yt0bgw/gps_bike_computers/
* **Reddit Discussion / Topic**: Budget-conscious rider whose basic bike computer resets at 10,000 km asks whether to buy a secondhand Garmin/Wahoo or a cheap AliExpress/Temu GPS unit (iGPSPORT, Bryton) for **touring and map-following** outside their local area. Commenters point out that budget Bryton units only offer breadcrumb trails rather than full maps.
* **App Solution / Highlight**: Verified in `app/src/main/`: `aTrainingTracker` provides full offline Mapsforge vector maps (`MapsforgeOfflineTileProvider.kt`) with resilient background downloads, RFC 9110 `Range` resume, `StatFs` storage checks, and binary header validation (`OfflineMapDownloadWorker.kt`, `OfflineMapHeaderParser.kt`, `OfflineMapStorage.kt`), `.gpx` route-following with elevation profiles (`RouteOnMapScreen.kt`), unlimited lifetime mileage without a 10,000 km cap, and external BLE/ANT+ sensor support (`1` external sensor free via `SensorQuotaReconciliationManager.MAX_FREE_EXTERNAL_PAIRED_DEVICES = 1`).
* **Draft Reply**:
  > Good catch in the comments about cheap units only having breadcrumb trails—on unfamiliar touring roads having actual street/trail map context makes a big difference. If you already carry an Android phone (or have a spare old Android phone you don't mind mounting on the bars with a small power bank), **aTrainingTracker** (GPLv3 app I maintain) gives you free offline Mapsforge vector maps, `.GPX` route-following with elevation profiles, unlimited lifetime odometer stats, and BLE/ANT+ sensor pairing (`1` external sensor on the Free tier) before you spend money on hardware.

### A3. `r/Polarfitness` — *Polar Verity Sense 3.0.16 – Positive ANT+ connectivity update*
* **Subreddit + Title + Date + Direct URL**: `r/Polarfitness` — *Polar Verity Sense 3.0.16 – Positive ANT+ connectivity update* (`2026-12-25`, 1 day old) — https://www.reddit.com/r/Polarfitness/comments/1yt50lw/polar_verity_sense_3016_positive_ant_connectivity/ *(Related thread in `r/Zwift`, `2026-12-25`, 1 day old: https://www.reddit.com/r/Zwift/comments/1yt4z3v/polar_verity_sense_ant_connectivity_restored/)*
* **Reddit Discussion / Topic**: Rider confirms that Polar Verity Sense firmware `3.0.16` restored stable ANT+ HR broadcasting to a Garmin Edge 530 and Zwift after earlier dropouts and pairing quirks.
* **App Solution / Highlight**: Verified in `app/src/main/`: `aTrainingTracker` handles both ANT+ and BLE heart rate (`ANTHeartRateDevice.java`, `BTLEHeartRateDevice.java`), streams Polar SDK PPI/ACC metrics (`PolarOnlineStreamingBridge.kt`, `PolarPmdStreamCoordinator.kt`), and natively syncs Verity Sense internal recordings over BLE (`PolarVeritySenseOfflineController.kt`, `PolarH10RetrySyncBanner.kt`)—useful when logging locally on Android or backfilling phone-free/swim sessions without Polar cloud.
* **Draft Reply**:
  > Glad `3.0.16` cleared up the ANT+ dropouts with the Edge 530. If you ever run a session without a live head-unit link (or want to verify/backfill directly on Android), **aTrainingTracker** (open-source app I maintain) supports both ANT+ and BLE HR plus direct BLE sync of the Verity Sense's internal memory to local `.FIT`/`.GPX`/`.CSV` files with no Polar cloud required (`1` external sensor free).

### A4. `r/Polarfitness` — *Polar Flow syncing steps to the wrong day in Apple Health (next day)*
* **Subreddit + Title + Date + Direct URL**: `r/Polarfitness` — *Polar Flow syncing steps to the wrong day in Apple Health (next day)* (`2026-12-23`, 3 days old) — https://www.reddit.com/r/Polarfitness/comments/1ys5fu8/polar_flow_syncing_steps_to_the_wrong_day_in/
* **Reddit Discussion / Topic**: After a Polar Pacer battery died for three days, syncing pushed all accumulated steps into the next calendar day in Apple Health, and manual re-syncs duplicated/triplicated records. Commenters shared similar Polar Flow diary calendar-shift frustrations.
* **App Solution / Highlight**: Verified in `app/src/main/`: On Android, `aTrainingTracker` syncs workouts and morning HRV/sleep entries directly to local **Health Connect** (`HealthConnectManager.kt`, `HealthConnectRecordMapper.kt`, `HealthConnectMorningCheckMapper.kt`, `HealthConnectWorkoutSyncWorker.kt`) using deterministic `clientRecordId` keys (`"workout_${workoutData.fileBaseName ?: workoutData.id}"`) with update fallback so re-syncing is idempotent and preserves exact workout timestamps without a cloud diary middleman.
* **Draft Reply**:
  > Date-shift bugs plus duplicate entries on manual re-sync are brutal to clean up afterward. Not applicable if you're on iOS/Apple Health, of course, but for anyone here on Android who wants local workouts synced cleanly to **Health Connect** without cloud timestamp drift: **aTrainingTracker** (GPLv3 app I maintain) writes workouts directly on-device with deterministic `clientRecordId` deduplication so re-syncs update cleanly instead of duplicating or shifting days.

### A5. `r/Garmin` — *Sleep score vs perceived sleep*
* **Subreddit + Title + Date + Direct URL**: `r/Garmin` — *Sleep score vs perceived sleep* (`2026-12-25`, 1 day old) — https://www.reddit.com/r/Garmin/comments/1ytlyuy/sleep_score_vs_perceived_sleep/
* **Reddit Discussion / Topic**: User feels completely rested after 8.5–9 hours of uninterrupted sleep yet Garmin assigns a score in the 50s due to "restless moments", asking whether to trust their own body or the algorithm. Commenters advise checking individual score factors (stress/HRV) rather than blindly trusting a single opaque score, and also suggest ruling out sleep apnea if daytime fatigue occurs.
* **App Solution / Highlight**: Verified in `app/src/main/`: Rather than hiding recovery behind an opaque proprietary sleep number, `MorningHrvCheckScreen.kt` + `MorningHrvUiState.kt` record **explicit subjective ratings** (`sleepQuality1To5`, `morningEnergy1To5`, `muscleFeel1To5`, `sleepDurationMinutes`, and structured `selectedContextTags` like `Alcohol`, `Injured`, `Sick`) directly alongside raw beat-to-beat RMSSD/resting HR (`HrvReadinessTrendCard.kt`), and `WorkoutRpeFeelSection.kt` captures post-session Borg CR10 RPE + feel (`1–5`). *(The missing perceived-vs-objective divergence nudge is captured in Section B1.)*
* **Draft Reply**:
  > Good advice in the thread about inspecting the underlying factors (HRV/RHR/waking stress) rather than letting one composite number override how you actually feel—though if you do notice daytime sleepiness, checking for sleep-disordered breathing is smart too. If you ever track morning HRV on Android with a chest strap, **aTrainingTracker** (open-source app I maintain) logs your subjective sleep quality, morning energy, muscle soreness, and context tags right alongside raw beat-to-beat HRV and resting HR instead of burying them in a single black-box score.

### A6. `r/Garmin` — *Connect update 2027?*
* **Subreddit + Title + Date + Direct URL**: `r/Garmin` — *Connect update 2027?* (`2026-12-23`, 3 days old) — https://www.reddit.com/r/Garmin/comments/1yrvgf7/connect_update_2027/
* **Reddit Discussion / Topic**: Users critique Garmin Connect's oversized tile layout introduced in 2024 for wasting screen space and burying useful data in submenus, wishing for a compact, customizable list + graph view instead of waiting years for another vendor redesign.
* **App Solution / Highlight**: Verified in `app/src/main/`: `aTrainingTracker` provides user-configurable live cockpit tabs (`TrackingTabsScreen.kt`), compact period summary cards, multi-sport bar graphs, annual contribution heatmaps, and HRV trend plots (`PeriodsTabsScreen.kt`, `PeriodSummaryCard.kt`, `YearlyContributionGrid.kt`, `HrvReadinessTrendCard.kt`), plus local `.FIT` file import (`LegacyImportEngine.kt`) for inspecting Garmin watch files offline on Android. *(User-reorderable/collapsible period dashboard cards are tracked in Section B6.)*
* **Draft Reply**:
  > Garmin's UI refresh cadence is definitely measured in multi-year cycles. If you're on Android and ever want to inspect your `.FIT` workout files locally in compact weekly/monthly/annual summary cards, contribution grids, and HRV trend charts without waiting on Garmin Connect's tile layout, **aTrainingTracker** (open-source GPLv3 app I maintain) imports `.FIT`/`.GPX`/`.TCX` locally and keeps everything on-device.

### A7. `r/droidappshowcase` — *FITNS: free, open-source offline fitness tracker for Android*
* **Subreddit + Title + Date + Direct URL**: `r/droidappshowcase` — *FITNS: free, open-source offline fitness tracker for Android* (`2026-12-25`, 1 day old) — https://www.reddit.com/r/droidappshowcase/comments/1yt4uvd/fitns_free_opensource_offline_fitness_tracker_for/ *(Cross-posted in `r/IMadeThis`, `2026-12-25`, 1 day old: https://www.reddit.com/r/IMadeThis/comments/1yt4y6g/fitns_free_opensource_offline_fitness_tracker_for/)*
* **Reddit Discussion / Topic**: Community warmly welcomes *FITNS*, a local-first, ad-free, open-source Android app focused on strength training, food/macro logging, and basic bike routes without accounts or internet permission.
* **App Solution / Highlight**: Verified in `app/build.gradle` & `app/src/main/`: `aTrainingTracker` complements strength/nutrition FOSS apps by serving endurance athletes who need external hardware telemetry—building a dedicated `opensource` flavor (`com.atrainingtracker.opensource`, `BuildConfig.IS_OPEN_SOURCE_BUILD = true`, Play Billing/Crashlytics removed) with local SQLite, offline Mapsforge + `.hgt` DEM maps, ANT+/BLE/Polar H10 & Verity Sense/Varia radar sensors, Health Connect, and `.FIT`/`.TCX`/`.GPX` export.
* **Draft Reply**:
  > Nice release—love seeing more account-free, local-first FOSS fitness tools on Android, especially for strength and nutrition tracking. For anyone in the thread who also needs deep outdoor endurance telemetry (ANT+/BLE power meters, HR straps, Polar H10/Verity Sense offline sync, Garmin Varia radar, and offline Mapsforge OSM + DEM elevation maps), **aTrainingTracker** (GPLv3, which I maintain) pairs nicely alongside strength/macro trackers and recently added a dedicated `opensource` flavor with zero billing/telemetry SDKs.

---

## 3. Section B — Feature / UX Ideas & Competitor Gaps (6 Themes / 8 Verified Threads, `<= 14 days`)

> **Proposal Notice**: All hypotheses below are **proposals strictly for PO review**. Zero backlog Jira tickets were created automatically. Every entry passed a **Codebase-First Gap Check** against `app/src/main/` and only uses verified `<= 14 days` Reddit sources (`2026-12-12` to `2026-12-26`).

### B1. Subjective-vs-Objective Sleep & Readiness Divergence Prompt
* **Source(s)**:
  * `r/Garmin` — *Sleep score vs perceived sleep* (`2026-12-25`, 1 day old): https://www.reddit.com/r/Garmin/comments/1ytlyuy/sleep_score_vs_perceived_sleep/
* **Pain Points / Competitor Gaps**: Athletes get confused or anxious when an opaque sleep/readiness score conflicts sharply with how rested they feel, without explaining whether HRV/RHR or micro-awakenings drove the discrepancy.
* **Codebase-First Gap Check (`app/src/main/`)**:
  * *What Already Exists*: `MorningHrvUiState.kt` and `MorningHrvCheckScreen.kt` already capture `sleepQuality1To5`, `morningEnergy1To5`, `muscleFeel1To5`, `sleepDurationMinutes`, and `selectedContextTags`; `HrvReadinessTrendCard.kt` & `HrvReadinessTrendMath.kt` render HRV, RHR, sleep quality, and load trends.
  * *What's Missing*: No **Perceived-vs-Objective Divergence Indicator** or calm explanatory hint when subjective sleep/energy (`>= 4/5`) strongly diverges from objective resting HRV/RHR suppression (or vice versa) across consecutive days.
* **Feature / UX Hypothesis (for PO review)**: Add a lightweight, non-alarmist divergence note in `MorningHrvCheckScreen` / `HrvReadinessTrendCard` showing *which* physiological factor (e.g., elevated RHR, suppressed RMSSD, or short sleep duration) differs from the athlete's subjective rating.

### B2. Post-Hoc Speed/Pace & GPS-Teleport Outlier Classifier for PRs and Totals
* **Source(s)**:
  * `r/Strava` — *AI features and totally legit challenge times* (`2026-12-21`, 5 days old): https://www.reddit.com/r/Strava/comments/1yq46nf/ai_features_and_totally_legit_challenge_times/
* **Pain Points / Competitor Gaps**: Platforms push generative AI commentary while failing to catch basic impossible-speed or forgot-to-stop-in-car GPS anomalies that corrupt challenges and personal records.
* **Codebase-First Gap Check (`app/src/main/`)**:
  * *What Already Exists*: `PowerOutlierClassifier.kt`, `PowerOutlierBanner.kt`, and `WorkoutPowerOutlierQueries.kt` (`REQ-DAT-053.5/.6`) already flag Tier 1 hard physiological power violations and Tier 2 soft EF anomalies with non-destructive PR exclusion; `SpeedAndLocationDevice.java` (`teleportClamped` > `70.0 m/s`) and `ExtendedRtsOdometrySmoother.kt` (`REQ-FIL-036.3`) clamp live GNSS teleports.
  * *What's Missing*: No equivalent **post-hoc Speed/Pace/Distance Outlier Classifier** (`LegacyImportEngine.kt` / `WorkoutSummaries`) for imported `.FIT`/`.GPX` files or forgot-to-pause car-ride segments (e.g., running pace `< 2:00/km` or sustained > `30 km/h` on `BSportType.RUN`) to exclude tainted workouts from personal Best Times and `SportingJourney` badges.
* **Feature / UX Hypothesis (for PO review)**: Extend the `PowerOutlierClassifier` + `PowerOutlierBanner` pattern to speed/pace anomalies on `BSportType.RUN` / `BIKE` workouts so users can one-tap exclude tainted rides/runs from Best Times without deleting the file.

### B3. Indoor/Trainer vs. Outdoor Distance Split & Optional Year-End Milestone Badges
* **Source(s)**:
  * `r/Garmin` — *Holiday 2026 badges* (`2026-12-23`, 3 days old): https://www.reddit.com/r/Garmin/comments/1yrxe61/holiday_2026_badges/
  * `r/Strava` — *Year in Sports cycling kilometers do not match* (`2026-12-15`, 11 days old): https://www.reddit.com/r/Strava/comments/1ylb0pr/year_in_sports_cycling_kilometers_do_not_match/
  * `r/Strava` — *YIS 2026, Top 2%* (`2026-12-12`, 14 days old): https://www.reddit.com/r/Strava/comments/1yixl89/yis_2026_top_2/
* **Pain Points / Competitor Gaps**: Athletes are frustrated when year-end recaps silently omit virtual/indoor distances without showing the split, and enjoy simple seasonal milestones ("Finish Strong Dec 31 / Start Strong Jan 1") for motivation.
* **Codebase-First Gap Check (`app/src/main/`)**:
  * *What Already Exists*: `FitWorkoutParser.kt`, `LegacyImportEngine.kt`, and `SpeedAndLocationDevice.java` already distinguish indoor/trainer workouts (`isTrainer`, `mIsIndoorMode`); `SportingJourneyBadgeCatalog.kt` & `SportingJourneyModels.kt` compute `SportingHorizon.Year(year)` badges and totals.
  * *What's Missing*: `SportingJourneyScreen` / `SportingJourneyBadgeCatalog.kt` do not surface an **Indoor/Trainer vs. Outdoor distance breakdown** (making year-end totals 100% transparent) or optional **local year-end/new-year milestone badges**.
* **Feature / UX Hypothesis (for PO review)**: Add an optional `Indoor vs. Outdoor` split pill on `SportingJourneyScreen` / `SportingJourneyShareSheet` plus 1–2 purely local seasonal milestone badges (Finish Strong / Start Strong) in `SportingJourneyBadgeCatalog`.

### B4. Per-Sport Acute-to-Chronic Ramp Guardrail for Multi-Sport Athletes (Cyclists Adding Running)
* **Source(s)**:
  * `r/cycling` — *Advanced cyclist who run* (`2026-12-13`, 13 days old): https://www.reddit.com/r/cycling/comments/1yjx387/advanced_cyclist_who_run/
* **Pain Points / Competitor Gaps**: Well-trained cyclists starting to run have high aerobic fitness (`CTL`) and low cycling fatigue, so aggregate multi-sport load charts mask dangerous sudden increases in impact-heavy running load ("Ferrari engine in an unconditioned chassis").
* **Codebase-First Gap Check (`app/src/main/`)**:
  * *What Already Exists*: `PerformanceManagementChartCalculator.kt` and `TrainingLoadThresholdResolver.kt` compute unified `POWER -> HR -> RPE` training load; `PeriodsTabsScreen.kt` supports filtering by `BSportType.BIKE` and `BSportType.RUN`.
  * *What's Missing*: No **per-sport (`RUN`-isolated) acute-vs-chronic volume/load ramp check** warning when running distance or load spikes abruptly even though combined `BIKE + RUN` CTL looks stable.
* **Feature / UX Hypothesis (for PO review)**: Surface a compact **Run-Specific Ramp Caution** indicator when weekly `BSportType.RUN` volume/load jumps `> 20–30%` over its 4-week sport-specific baseline, independent of cycling `CTL`.

### B5. Bike Fit / Geometry & Component-Setup Change Log in Equipment Manager
* **Source(s)**:
  * `r/cycling` — *Looking to understand everyday problems we face* (`2026-12-13`, 13 days old): https://www.reddit.com/r/cycling/comments/1yjsyn1/looking_to_understand_everyday_problems_we_face/
* **Pain Points / Competitor Gaps**: Cyclists iteratively experiment with saddle height, stem length, crank length, and cleat positions at high cost without an easy way to remember exact measurements or correlate a setup tweak with comfort and efficiency over subsequent rides.
* **Codebase-First Gap Check (`app/src/main/`)**:
  * *What Already Exists*: `EquipmentViewModel.kt` and `EquipmentRepository.kt` manage Bikes & Shoes, linked sensors, `WheelCircumferenceRecord`, `FootPodCalibrationRecord`, and mileage/duration `StatsData`.
  * *What's Missing*: No **timestamped Bike Fit / Setup Change Log** (saddle height/setback, stem, crank, cleat notes) tied to an `EquipmentItem` and ride history.
* **Feature / UX Hypothesis (for PO review)**: Add an optional **"Fit & Setup Notes" timeline** per bike in `EquipmentViewModel` / Equipment detail view, letting riders tag a fit change date and compare subsequent `WorkoutRpeFeelSection` comfort ratings and HR/Power efficiency.

### B6. Reorderable / Collapsible `PeriodsTabsScreen` Analytics Cards & "Strict Offline Mode" Badge
* **Source(s)**:
  * `r/Garmin` — *Connect update 2027?* (`2026-12-23`, 3 days old): https://www.reddit.com/r/Garmin/comments/1yrvgf7/connect_update_2027/
  * `r/droidappshowcase` — *FITNS: free, open-source offline fitness tracker for Android* (`2026-12-25`, 1 day old): https://www.reddit.com/r/droidappshowcase/comments/1yt4uvd/fitns_free_opensource_offline_fitness_tracker_for/
* **Pain Points / Competitor Gaps**: Users resent rigid tile dashboards they cannot compact into preferred lists/graphs, and privacy-first FOSS Android users actively look for guarantees that no background network traffic occurs.
* **Codebase-First Gap Check (`app/src/main/`)**:
  * *What Already Exists*: `TrackingTabsScreen.kt` supports customizable live-tracking pages; `PeriodsTabsScreen.kt` displays `PeriodSummaryCard`, `HrvReadinessTrendCard`, and `YearlyContributionGrid` in a fixed order. `AndroidManifest.xml` declares `INTERNET` across flavors for optional Strava/cloud sync and on-demand map/DEM downloads.
  * *What's Missing*: (1) No **user-pinned / collapsible card ordering** inside `PeriodsTabsScreen`; (2) no explicit **"Strict Local-Only / Airplane-Safe Mode"** toggle blocking all optional network calls (elevation fallback, cloud sync, update checks) unless disabled by the user.
* **Feature / UX Hypothesis (for PO review)**: Evaluate (1) collapsible/pin-to-top card preferences on `PeriodsTabsScreen`, and (2) an optional **"Local-Only Network Lock"** preference in Settings so privacy-focused riders can verify zero outbound requests during daily use.
