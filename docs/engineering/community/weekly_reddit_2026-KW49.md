# Weekly Read-Only Reddit Community & Product-Idea Scan: 2026-KW49

**Document ID**: `DOC-COMM-REDDIT-2026-KW49`  
**Version**: 1.0.0  
**Status**: Reviewed  
**Approver**: Pending PO Sign-Off  

**Ticket**: [ATT-10065](https://rainerblind.atlassian.net/browse/ATT-10065) (*[Verbesserung] Weekly Read-Only Reddit Community & Product-Idea Scan (2026-KW49)*)  
**Requirement**: `REQ-PRO-145` (`ATT-10061`)  

| Field | Value |
| :--- | :--- |
| **Date** | 2026-12-05 |
| **ISO Week** | 2026-KW49 |
| **Parent Epic** | `ATT-2273` (*User Documentation, Feature Showcase and Video Guides*) |
| **Risk Tier** | `tier-c` (`2 SP`) |
| **Scan Mode** | 100% Credential-Free Read-Only (No Login, No OAuth, No Posting/Voting, No Auto-Ticket Creation) |
| **Prior Reports** | None (Inaugural weekly scan under `REQ-PRO-145`) |

---

## 1. Methodology, Boundaries & Subreddit Coverage

* **Strict Read-Only Boundary**: Zero Reddit logins, OAuth credentials, comments, votes, or CAPTCHA interactions were performed. Automated requests to `www.reddit.com/*.json` and `*.rss` with `User-Agent: aTrainingTracker-CommunityScan/1.0 (read-only research)` returned HTTP `403` / `429`, so discovery cleanly fell back to `search_web` (`domain: reddit.com`) with explicit HTTP redirect resolution (`Location` header inspection) to verify every canonical `https://www.reddit.com/...` permalink.
* **Target Subreddits Covered**: `r/cycling`, `r/bicycling`, `r/velo`, `r/running`, `r/triathlon`, `r/strava`, `r/garmin`, `r/Polarfitness`, `r/polar`, `r/AndroidApps`, `r/fossdroid`.
  * High-signal fresh threads (`< 7 days` / `<= 14 days`) were captured across `r/cycling`, `r/bicycling`, `r/Velo`, `r/Garmin`, `r/triathlon`, `r/Strava`, `r/Polarfitness`, and `r/fossdroid`.
  * Targeted late-Nov / early-Dec 2026 queries for `r/running`, `r/polar`, and `r/AndroidApps` returned no fresh matching threads inside the strict 7–14 day window (older 2024–early 2026 threads were excluded to preserve recency).
* **Codebase Grounding**: All `aTrainingTracker` capabilities cited in Section A draft replies were verified against `README.md` and `app/src/main/` (`BatterySaverController.kt`, `MapsforgeOfflineTileProvider.kt`, `HgtDemReader.kt`, `ANTBikePowerDevice.java`, `BTLEBikePowerDevice.java`, `SensorDiagnosticBundlePackager.kt`, `PolarH10OfflineController.kt`, `PolarVeritySenseOfflineController.kt`, `BleHrmSilentConnectionWatchdog.kt`, `DfaCalculator.kt`, `RrArtifactFilter.kt`, `HrvSignalQualityAnalyzer.kt`, `ANTBikeRadarDevice.kt`, `BTLERadarDevice.java`, `SmartRadarLightEngine.kt`, `FileFormat.java`, `SensorQuotaReconciliationManager.kt`, `EquipmentRepository.kt`).

---

## 2. Section A — Helpful-Reply / Promotion Opportunities (6 Threads)

> **PO Posting Rule**: All replies below are drafts for **manual PO review and posting**. They disclose maintainer affiliation transparently, avoid hype/spam, and note Android-only scope and Free-tier limits (`1` external BLE/ANT+ sensor on Free tier; unlimited on Pioneer/Supporter) where relevant.

### A1. `r/bicycling` — Phone Battery Depletion on Handlebar-Mounted Climbs
* **URL**: https://www.reddit.com/r/bicycling/comments/1ybv8xg/learned_my_lesson_the_hard_waynow_my_power_bank/
* **Posted**: `2026-12-03` (2 days old) | **Engagement**: `0` score (~10 downvotes), `~6` comments
* **User Problem & Comments**: OP's handlebar-mounted phone died halfway up a mountain climb while running continuous navigation and ride tracking, forcing them to adopt a power bank. Commenters either recommend dedicated Garmin/Wahoo head units or small handlebar bags with short power-bank cables for older phones.
* **Why `aTrainingTracker` Fits**: Built-in `BatterySaverController` + `BatterySaverStateMachine` actively dim/manage screen brightness with proximity-sensor wakeup (`DisplayBrightnessMode`), while `MapsforgeOfflineTileProvider` + `HgtDemReader` render offline OSM vector maps and SRTM elevation without burning cellular radio power.
* **Draft Reply (for PO review)**:
  > Carrying a small power bank is definitely smart insurance on long climbs, especially if you're using a dedicated spare phone. If you're on Android, a few software tweaks also cut drain dramatically: downloading offline vector maps (so the cell modem isn't constantly pulling tiles) and using automatic screen dimming between turns/alerts. I maintain an open-source Android tracking app called **aTrainingTracker** that includes offline Mapsforge maps plus a proximity-aware battery saver mode that dims the display and wakes it briefly when you wave over the sensor or hit an alert. Might help stretch battery life alongside your power bank!

### A2. `r/cycling` — Google Maps Alternatives for Long Cycling Journeys
* **URL**: https://www.reddit.com/r/cycling/comments/1yakddm/google_maps_alternatives_for_long_journeys/
* **Posted**: `2026-12-02` (3 days old) | **Engagement**: Active discussion (`cycle.travel`, RideWithGPS, Komoot, Strava Heatmaps)
* **User Problem & Comments**: OP notes Google Maps fails on long-distance cycling routes and seeks reliable cycling alternatives. Top comments praise `cycle.travel` (free OSM long-distance planner), RideWithGPS, and Komoot.
* **Why `aTrainingTracker` Fits**: Transparently complements route planners like `cycle.travel`: once the rider exports a `.gpx` route, `aTrainingTracker` lets them follow and record it 100% offline on Android using `MapsforgeOfflineTileProvider`, `outdoor_cycling_topo.xml` / `outdoor_hiking_trail.xml` themes, and local `.hgt` DEM elevation (`OfflineDemImporter`) without recurring subscription fees.
* **Draft Reply (for PO review)**:
  > Seconding **cycle.travel** for actually planning long-distance routes—its quiet-road selection on OSM is hard to beat. Once you export a `.gpx` file from cycle.travel (or RideWithGPS/BRouter), if you want an Android tracker to follow and record the ride completely offline without another subscription, I maintain **aTrainingTracker** (open-source on GitHub / on Google Play). It supports offline Mapsforge OSM vector maps with cycling/topo themes, offline `.hgt` elevation tiles, and local `.FIT`/`.GPX`/`.TCX` recording.

### A3. `r/Velo` — ANT+ Power Meter Data Drops on Climbs
* **URL**: https://www.reddit.com/r/Velo/comments/1y9fq4m/ant_data_drops_from_pm/
* **Posted**: `2026-11-30` (5 days old) | **Engagement**: `3` upvotes, `8` comments
* **User Problem & Comments**: OP sees their Quarq spider power meter drop to zero / report erratic low values over ANT+ on outdoor climbs and wonders if the hardware is failing. Commenters note ANT+ and BLE usually share one radio chip, so checking CR2032 battery contact/voltage and testing BLE vs. ANT+ side-by-side helps isolate radio interference vs. hardware failure.
* **Why `aTrainingTracker` Fits**: Supports both ANT+ (`ANTBikePowerDevice`) and BLE (`BTLEBikePowerDevice`) power meters with `SensorReconnectBackoffPolicy` and diagnostic bundle export (`SensorDiagnosticBundlePackager` / `RAW_SENSOR`), allowing an Android phone (on ANT+-capable hardware or BLE) to double-check whether drops are head-unit/ANT+-specific or present on BLE too.
* **Draft Reply (for PO review)**:
  > Good tip in the comments about checking the CR2032 battery tabs first—spider PMs also sometimes suffer from slight battery-door compression drops on rough tarmac. If you want to isolate whether it's an ANT+ link issue with your head unit or the PM itself, try logging a climb over **BLE** on a phone in your pocket at the same time. If you use Android, **aTrainingTracker** (which I maintain) talks to both BLE and ANT+ power meters and saves raw `.FIT`/`.CSV` sensor logs locally, so you can compare the power stream against your head unit's file afterward (Free tier pairs 1 external sensor at a time, which is enough for a PM check).

### A4. `r/Garmin` — Heart Rate Monitor with Switch-Off Button vs. Strap Auto-Sleep
* **URL**: https://www.reddit.com/r/Garmin/comments/1yb6ppc/heart_rate_monitor_with_switchoff_button/
* **Posted**: `2026-12-02` (3 days old) | **Engagement**: `1` upvote, `~10` comments
* **User Problem & Comments**: OP asks for a washable HRM (Garmin or Polar) with a physical off switch for battery longevity and reliability. Commenters clarify chest-strap pods have no power button because snapping off one side of the strap breaks the skin circuit, whereas optical armbands (like Polar Verity Sense) include a physical button.
* **Why `aTrainingTracker` Fits**: Helpful technical clarification, plus natural mention that if OP also uses an Android phone for indoor/strength/backup logging, `aTrainingTracker` supports BLE & ANT+ HRMs (1 external sensor on Free tier) with `BleHrmSilentConnectionWatchdog` and Polar H10 / Verity Sense offline recording sync (`PolarH10OfflineController`, `PolarVeritySenseOfflineController`).
* **Draft Reply (for PO review)**:
  > As others noted, chest straps (Garmin HRM Dual/Pro, Polar H10) don't have a power button because your skin closes the circuit—unsnapping **one side** of the pod from the strap after rinsing is the cleanest way to prevent phantom wake-ups from a damp strap and double your CR2025/CR2032 life. If you specifically want a physical power button and washable band, the **Polar Verity Sense** optical armband has a tactile button and internal memory (and works over BLE/ANT+ with Garmin watches as well as Android apps like Polar Flow or my open-source tracker **aTrainingTracker**, which also supports pulling Polar offline recordings).

### A5. `r/Garmin` — Wrist Optical HR Missing Sudden 160 BPM Spikes
* **URL**: https://www.reddit.com/r/Garmin/comments/1y8n7kw/heartrate_sensor_sometimes_inaccurate/
* **Posted**: `2026-11-29` (6 days old) | **Engagement**: Active troubleshooting thread
* **User Problem & Comments**: OP's optical watch (Vivoactive 5) stayed flat near ~100 BPM during an asthma attack when HR spiked to 160 BPM. Top comments explain optical wrist PPG smoothing filters assume steady-state motion and lag sharp transients, recommending an ECG chest strap when accurate spike/HRV capture matters.
* **Why `aTrainingTracker` Fits**: If OP pairs an ECG chest strap (like Polar H10) to an Android phone for unsmoothed beat-to-beat verification or workouts, `aTrainingTracker` records raw RR intervals (`RrBeatEvent`, `RrArtifactFilter`, `HrvSignalQualityAnalyzer`, `DfaCalculator`) and exports `.FIT`/`.CSV` locally without cloud lock-in.
* **Draft Reply (for PO review)**:
  > Optical wrist sensors apply heavy motion-rejection and smoothing filters, so sudden stationary HR spikes (or interval transitions) often get flattened out until movement patterns match. An ECG chest strap like a Polar H10 or Garmin HRM doesn't guess from blood-flow pulses—it measures electrical R-peaks directly. If you ever want to record raw beat-to-beat RR intervals on Android from a BLE chest strap without proprietary smoothing, **aTrainingTracker** (open-source, Free tier supports 1 external sensor) logs raw RR/HR data locally and exports straight to `.FIT` or `.CSV`.

### A6. `r/triathlon` — Multisport Tracking Without 3rd-Party Cloud Uploads
* **URL**: https://www.reddit.com/r/triathlon/comments/1y4dukn/tri_tracking_watch_that_does_not_upload_data_to/
* **Posted**: `2026-11-24` (11 days old) | **Engagement**: `0` score, multiple detailed comments
* **User Problem & Comments**: Triathlete wants a training/race tracking setup that never uploads workout telemetry to third-party cloud servers, preferring direct local export (GoldenCheetah / spreadsheets / local files). Comments suggest offline Garmin USB sync to GoldenCheetah or encrypted local Apple Watch backups.
* **Why `aTrainingTracker` Fits**: `aTrainingTracker` was built around local SQLite sovereignty (`README.md`) with zero mandatory account or cloud backend, and explicitly exports GoldenCheetah JSON (`FileFormat.GC`), `.FIT`, `.TCX`, `.GPX`, and `.CSV` (`FileFormat.java`), plus Polar Verity Sense / H10 offline memory sync (`PolarH10OfflineController`, `PolarVeritySenseOfflineController`)—great for bike, run, brick sessions, and offline-sensor swim sync without touching vendor clouds.
* **Draft Reply (for PO review)**:
  > If you go the Garmin route without installing Garmin Connect, USB mass-storage export of `.fit` files directly into **GoldenCheetah** (or Intervals.icu if you ever want selective uploads) is a rock-solid offline watch workflow. For the bike/run legs—or if you want an Android companion that pulls offline sessions from a **Polar Verity Sense / H10** (handy for swim HR memory without Polar Flow cloud)—you might also look at **aTrainingTracker** (open-source Android app I maintain). Everything stays in a local SQLite database with zero mandatory accounts or cloud uploads, and it exports natively to `.FIT`, `.TCX`, `.GPX`, `.CSV`, and GoldenCheetah JSON.

---

## 3. Section B — Feature / UX Ideas & Competitor Gaps (6 Themes / 8 Verified Threads)

> **Proposal Notice**: All hypotheses below are **proposals strictly for PO review**. Zero backlog tickets were created automatically.

### B1. Bike Computer UI Clutter, Sunlight Contrast & Wet-Glove Physical Controls
* **Threads**:
  * `r/cycling` — *What do you think is missing from current bike computers?* (`2026-12-01`, 4 days old): https://www.reddit.com/r/cycling/comments/1yadf2l/what_do_you_think_is_missing_from_current_bike/
  * `r/bicycling` — *What do you think is missing from current bike computers?* (`2026-12-01`, 4 days old): https://www.reddit.com/r/bicycling/comments/1yadgo7/what_do_you_think_is_missing_from_current_bike/
* **Pain Points / Competitor Gaps**: Cyclists strongly reject flashy "modern" UIs if they bury metrics in nested menus, wash out in direct sunlight compared to transflective LCDs, or fail on rain/sweat-covered touchscreens without physical buttons or Di2/AXS hood-button switching.
* **Product / UX Hypothesis (for PO review)**:
  1. Add a **High-Contrast Daylight Cockpit Theme** (stark black-on-white typography + thicker map/chart strokes) alongside AMOLED dark themes for midday handlebar visibility.
  2. Support **hardware volume-key / external Bluetooth media-button actions** (configurable page swipe or lap mark) so riders in rain or winter gloves do not need touchscreen taps.

### B2. Phone-as-Bike-Computer Battery Anxiety, Heat & OIS Camera Fear
* **Threads**:
  * `r/cycling` — *iPhone as biking computer* (`2026-12-03`, 2 days old): https://www.reddit.com/r/cycling/comments/1yc2767/iphone_as_biking_computer/
  * `r/bicycling` — *Learned my lesson the hard way, now my power bank comes on every ride* (`2026-12-03`, 2 days old): https://www.reddit.com/r/bicycling/comments/1ybv8xg/learned_my_lesson_the_hard_waynow_my_power_bank/
* **Pain Points / Competitor Gaps**: Every phone-mount thread triggers two dominant objections: mid-ride battery death on long climbs and handlebar vibration ruining primary-phone OIS cameras—while many riders already own an old spare Android phone sitting in a drawer.
* **Product / UX Hypothesis (for PO review)**:
  1. Surface a **Live Battery-Budget / Endurance Indicator** in the cockpit (estimated remaining recording hours based on observed %/hr drain + one-tap toggle for `BatterySaverController` proximity dimming & offline-only maps).
  2. Position **"Repurpose Your Spare Android Phone"** explicitly in the Epic `ATT-2273` User Guide & Play Store listing (highlighting offline Mapsforge maps, `.attbackup` sync, and zero cellular SIM requirement so primary phones stay safely in a jersey pocket).

### B3. Service-Hour Equipment Maintenance Tracking (Suspension, Chains, Wax)
* **Thread**: `r/cycling` — *Sorry, I made another cycling app, but you may find this useful to track your suspension wear* (`2026-12-01`, 4 days old): https://www.reddit.com/r/cycling/comments/1y9w0od/sorry_i_made_another_cycling_app_but_you_may_find/
* **Pain Points / Competitor Gaps**: Strava and most trackers only sum distance per whole bike; gravel/MTB riders struggle to track **moving hours** on suspension forks/shocks (50h/200h service intervals) or sub-components (chain wax cycles, brake pads, tires) separately from bike odometer totals.
* **Product / UX Hypothesis (for PO review)**: Extend `EquipmentRepository` / `EquipmentTabsScreen` with optional **sub-component maintenance trackers** supporting both **distance (km/mi)** and **moving-time (hours)** service intervals, plus subtle post-ride aftermath alerts when a threshold is reached.

### B4. Swipeable Visual Activity Calendar Grid for Longitudinal History
* **Thread**: `r/Strava` — *Is there anyway to access other months?* (`2026-11-28`, 7 days old): https://www.reddit.com/r/Strava/comments/1y7sml2/is_there_anyway_to_access_other_months/
* **Pain Points / Competitor Gaps**: Users love Strava's front-page monthly streak calendar showing activity types per day, and complain that historical month views look unappealing and hide sport-type breakdown.
* **Product / UX Hypothesis (for PO review)**: Complement `aTrainingTracker`'s `Periods 2.0` and yearly contribution heatmap with a **swipeable Month-by-Month Calendar Grid** showing sport-type icons/color dots per day and instant tap-to-filter workout lists.

### B5. Local-First Kotlin/Compose FOSS Expectations & Obtainium / GitHub Releases
* **Threads**:
  * `r/fossdroid` — *GymApp – Free, open-source offline workout tracker for Android (MIT)* (`2026-12-04`, 1 day old): https://www.reddit.com/r/fossdroid/comments/1yd3555/gymapp_free_opensource_offline_workout_tracker/
  * `r/fossdroid` — *GitHub - Yannam-Builds/Ironlog: Local-first Android strength training...* (`2026-12-02`, 3 days old): https://www.reddit.com/r/fossdroid/comments/1yatxql/github_yannambuildsironlog_localfirst_android/
* **Pain Points / Competitor Gaps**: `r/fossdroid` users actively reward modern Jetpack Compose local-first apps packaged cleanly for **GitHub Releases / Obtainium** (without requiring Google Play Services), and praised IronLog's persistent "Workout Island" live status/timer bar.
* **Product / UX Hypothesis (for PO review)**:
  1. Evaluate publishing signed **FOSS / GitHub Releases APKs** (Obtainium-compatible release tags, keeping Mapsforge offline maps usable even without Google Maps availability via `GoogleMapsAvailabilityGuard`).
  2. Consider a compact persistent **live-recording status pill** when browsing Map/Charts/Settings mid-workout so elapsed time/HR/pause remains one tap away.

### B6. Visual-First Varia Radar Accessibility & Sensor Signal-Quality Transparency
* **Threads**:
  * `r/Garmin` — *Heartrate sensor sometimes inaccurate* (`2026-11-29`, 6 days old): https://www.reddit.com/r/Garmin/comments/1y8n7kw/heartrate_sensor_sometimes_inaccurate/
  * `r/Garmin` — *Varia RTL515 + Forerunner 165 + Engo 3: radar alerts in my glasses* (`2026-11-19`, 16 days old — included as accessibility signal): https://www.reddit.com/r/Garmin/comments/1y0e93e/varia_rtl515_forerunner_165_engo_3_radar_alerts/
  * `r/Polarfitness` — *Update on CES announcement* (`2026-11-26`, 9 days old): https://www.reddit.com/r/Polarfitness/comments/1y5x2mo/update_on_ces_announcement/
* **Pain Points / Competitor Gaps**: Deaf/hard-of-hearing cyclists rely entirely on unmistakable *visual* radar threat indicators (not audio beeps), while athletes frustrated by optical wrist HR lag (`1y8n7kw`) lose trust when apps conceal signal quality or smoothing.
* **Product / UX Hypothesis (for PO review)**:
  1. Add an optional **"Visual-First / High-Contrast Radar Alert"** mode (brief high-contrast edge/header pulse on `RadarThreatState` escalation for riders without audio or with hearing impairment).
  2. Surface `HrvSignalQualityAnalyzer` / sensor-source indicators cleanly in live & aftermath views so athletes always know when readings come from unsmoothed ECG RR vs. smoothed optical/fallback HR.
