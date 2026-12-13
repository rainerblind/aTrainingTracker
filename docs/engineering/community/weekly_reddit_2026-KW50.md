# Weekly Read-Only Reddit Community & Product-Idea Scan: 2026-KW50

**Document ID**: `DOC-COMM-REDDIT-2026-KW50`  
**Version**: 1.0.0  
**Status**: Reviewed  
**Approver**: Pending PO Sign-Off  

**Ticket**: [ATT-10400](https://rainerblind.atlassian.net/browse/ATT-10400) (*[Verbesserung] Weekly Read-Only Reddit Community & Product-Idea Scan (2026-KW50)*)  
**Requirement**: `REQ-PRO-145` (`ATT-10061`, `ATT-10109`)  

| Field | Value |
| :--- | :--- |
| **Date** | 2026-12-13 |
| **ISO Week** | 2026-KW50 |
| **Parent Epic** | `ATT-2273` (*User Documentation, Feature Showcase and Video Guides*) |
| **Risk Tier** | `tier-c` (`2 SP`) |
| **Scan Mode** | 100% Credential-Free Read-Only (No Login, No OAuth, No Posting/Voting, No Auto-Ticket Creation) |
| **Prior Reports** | [`weekly_reddit_2026-KW49.md`](weekly_reddit_2026-KW49.md) (all KW49 URLs deduplicated) |

---

## 1. Methodology, Boundaries & Subreddit Coverage

* **Strict Read-Only Boundary**: Zero Reddit logins, OAuth credentials, comments, votes, or CAPTCHA interactions were performed. Public endpoints on `www.reddit.com/*.json` / `*.rss` returned HTTP `403` / `404` and `old.reddit.com/*.rss` returned a login HTML gate, so discovery ran cleanly via `search_web` (`domain: reddit.com`) with explicit HTTP `Location` redirect resolution to verify every canonical `https://www.reddit.com/...` permalink, exact title, and publication date.
* **Target Subreddits Covered**: `r/cycling`, `r/bicycling`, `r/velo`, `r/running`, `r/triathlon`, `r/strava`, `r/garmin`, `r/Polarfitness`, `r/polar`, `r/AndroidApps`, `r/fossdroid` (plus adjacent high-signal threads surfaced in `r/garminforerunner`, `r/organicmaps`, and `r/the5krunner`).
  * High-signal fresh threads (`< 7 days` for Section A; `<= 14 days` for Section B) were captured across `r/cycling`, `r/bicycling`, `r/Strava`, `r/Polarfitness`, `r/garminforerunner`, `r/organicmaps`, and `r/the5krunner`.
  * Targeted KW50 (`2026-12-06`–`2026-12-13`) queries for `r/running` (only recurring `Super Moronic Monday`, `Social Saturday`, and `Official Q&A` threads surfaced), `r/Velo`, `r/triathlon`, `r/polar`, `r/AndroidApps`, and `r/fossdroid` yielded no new distinct non-KW49 product/sensor threads inside the window.
* **Codebase-First Gap Check (`app/src/main/`)**: Verified every capability against `README.md` and `app/src/main/java/`:
  * *Offline Maps & Battery*: `MapsforgeOfflineTileProvider`, `OfflineMapThemeManager`, `HgtDemReader`, `TurnByTurnNavigationEngine`, `ReturnNavigationRepository`, `BatterySaverController`.
  * *Sensors & Polar*: `BluetoothConstants.java`, `BTLEBikePowerDevice.java`, `BTLEHeartRateDevice.java`, `BTLEBikeCadenceDevice.java`, `BTLERunSpeedDevice.java`, `ANTRunSpeedDevice.java`, `ANTBikeRadarDevice.kt`, `BTLERadarDevice.java`, `SensorQuotaReconciliationManager.kt`, `PolarOnlineStreamingBridge.kt`, `PolarPmdStreamCoordinator.kt`, `PolarRawTelemetryRecorder.kt`, `PolarH10OfflineController.kt`, `PolarVeritySenseOfflineController.kt`, `RrArtifactFilter.kt`, `HrvSignalQualityAnalyzer.kt`, `DfaCalculator.kt`.
  * *Radar, Audio & History*: `RadarEdgeOverlay.kt`, `RadarSettingsSection.kt`, `RadarAlertManager.kt`, `RadarSpatialAudioMath.kt`, `SmartRadarLightEngine.kt`, `AutoPauseManager.kt`, `AutoPauseViewModel.kt`, `VehicleDrivingAlertManager.kt`, `PeriodsTabsScreen.kt`, `PeriodSummaryCard.kt`, `YearlyContributionGrid.kt`, `StravaBulkExportImporter.kt`, `FileFormat.java`.

---

## 2. Section A — Helpful-Reply / Promotion Opportunities (6 Threads, `< 7 days`)

> **PO Posting Rule**: All replies below are drafts for **manual PO review and posting**. They disclose maintainer affiliation transparently, avoid hype/spam, and note Android-only scope and Free-tier limits (`1` paired external BLE/ANT+ sensor on Free tier via `SensorQuotaReconciliationManager.MAX_FREE_EXTERNAL_PAIRED_DEVICES = 1`; internal phone GNSS/barometer/pedometer excluded; unlimited external sensors on Supporter/Pioneer) where relevant.

### A1. `r/cycling` — *Best budget GPS bike computer under £100?*
* **Subreddit + Title + Date + Direct URL**: `r/cycling` — *Best budget GPS bike computer under £100?* (`2026-12-07`, 6 days old) — https://www.reddit.com/r/cycling/comments/1yf364n/best_budget_gps_bike_computer_under_100/ *(Active multi-comment hardware thread)*
* **Reddit Discussion / Topic**: Rider asks for a sub-£100 GPS bike computer that handles navigation and sensors reliably. Commenters compare Magene C506 (~£70–$80), iGPSport BSC300 (full map routing), Coospo CS500, Beeline Velo 2 (relies on phone GPS and drains both devices), and used Garmin Edge 530 units.
* **App Solution / Highlight**: If OP already owns a spare Android phone (or prefers not buying £80–100 budget hardware with limited screens/rerouting), `aTrainingTracker` turns an Android phone into an offline bike computer via `MapsforgeOfflineTileProvider` + `OfflineMapThemeManager` (vector OSM maps), `HgtDemReader` (`.hgt` DEM elevation), `TurnByTurnNavigationEngine` (GPX routes & turn cues), `BatterySaverController` (proximity screen dimming), and BLE/ANT+ sensor support (`1` external sensor free; unlimited on Supporter).
* **Draft Reply**:
  > If you want dedicated hardware under £100, a used **Garmin Edge 530** or an **iGPSport BSC300** / **Magene C506** are solid picks—just watch out for breadcrumb-only units if you rely on real map rerouting. Another zero-hardware option if you happen to have a spare Android phone in a drawer: I maintain an open-source Android cycling/tracking app called **aTrainingTracker** that gives you offline Mapsforge OSM vector maps, offline `.hgt` elevation, GPX turn cues, a proximity-wake battery-saver dimmer, and ANT+/BLE sensor pairing (`1` external sensor on the Free tier, internal GPS/barometer unlimited) with local `.FIT`/`.GPX` export and no subscription.

### A2. `r/cycling` — *New to road biking, training on gym bikes – how do you track power + HR without a smart trainer?*
* **Subreddit + Title + Date + Direct URL**: `r/cycling` — *New to road biking, training on gym bikes – how do you track power + HR without a smart trainer?* (`2026-12-09`, 4 days old) — https://www.reddit.com/r/cycling/comments/1ygjypi/new_to_road_biking_training_on_gym_bikes_how_do/ *(Active advice thread with 4+ distinct replies)*
* **Reddit Discussion / Topic**: Beginner road cyclist wants to log power and heart rate on gym spin bikes without buying a smart trainer. Commenters explain checking whether the gym bike broadcasts standard Bluetooth (`FTMS` or Cycling Power), pairing a chest/armband HRM, disabling auto-pause for indoor workouts, and watching out for uncalibrated spin-bike watt estimates.
* **App Solution / Highlight**: `aTrainingTracker` pairs standard BLE Cycling Power (`0x1818` via `BTLEBikePowerDevice`), BLE/ANT+ HRMs (`BTLEHeartRateDevice`), and cadence (`BTLEBikeCadenceDevice`), and exposes per-sport Auto-Pause toggles (`AutoPauseViewModel.updateAutoPauseBikeEnabled`) so indoor sessions at `0 km/h` GPS speed do not auto-pause. *(Codebase check honesty: BLE FTMS `0x1826` is not yet implemented — flagged in Section B2 — and simultaneous multi-sensor pairing >1 external sensor requires Supporter tier, while 1 external HRM works on Free.)*
* **Draft Reply**:
  > Good advice in the thread already: spin-bike power numbers vary wildly between gym machines, so pairing your own **chest strap or armband HRM** is the most consistent baseline, and disabling **Auto-Pause** for indoor rides avoids having your timer freeze at `0 km/h` GPS speed. If the gym bike broadcasts standard BLE Cycling Power (`0x1818`) rather than FTMS-only, on Android you can pair it alongside a BLE HRM in apps like **aTrainingTracker** (which I maintain)—it also has a per-sport Auto-Pause toggle for indoor sessions and exports `.FIT` straight to Intervals.icu or Strava (Free tier pairs 1 external sensor such as an HRM; multiple simultaneous sensors require Supporter).

### A3. `r/cycling` — *Any one-eyed cyclists out there?*
* **Subreddit + Title + Date + Direct URL**: `r/cycling` — *Any one-eyed cyclists out there?* (`2026-12-12`, 1 day old) — https://www.reddit.com/r/cycling/comments/1yjbk2q/any_oneeyed_cyclists_out_there/ *(Supportive safety discussion, OP `u/WarthogTime2769`)*
* **Reddit Discussion / Topic**: Cyclist who recently lost sight in their right eye asks about continuing solo and club rides safely. Encouraging comments highlight handlebar mirrors and **Garmin Varia rear radar** for monitoring overtaking traffic.
* **App Solution / Highlight**: For riders who use an Android phone on the bars with a Garmin Varia (or Bryton/Magene ANT+/BLE radar), `aTrainingTracker` integrates `ANTBikeRadarDevice` + `BTLERadarDevice`, displays large high-contrast vehicle threat overlays (`RadarEdgeOverlay` supporting `RadarEdgeSide.FULL_SCREEN` and `RadarFullScreenMarkerStyle`), and fires distinct audio/haptic threat cues (`RadarAlertManager`, `RadarSpatialAudioMath`) plus `SmartRadarLightEngine` tail-light control.
* **Draft Reply**:
  > Wishing you a smooth recovery and lots of confident miles ahead. Seconding the recommendation for a handlebar mirror paired with a **rear-facing radar** like the Garmin Varia—getting distinct audio/visual alerts for approaching vehicles takes huge cognitive load off shoulder-checks on your blind side. If you ride with an Android phone on your handlebars instead of a dedicated head unit, **aTrainingTracker** (open-source app I maintain) pairs directly with ANT+/BLE radars (1 external sensor works on the Free tier), shows high-contrast edge or full-screen vehicle threat markers, and plays distinct audio/vibration alerts.

### A4. `r/bicycling` — *How to carry a smartphone on my bike?*
* **Subreddit + Title + Date + Direct URL**: `r/bicycling` — *How to carry a smartphone on my bike?* (`2026-12-12`, 1 day old) — https://www.reddit.com/r/bicycling/comments/1yixt1p/how_to_carry_a_smartphone_on_my_bike/ *(Active thread, OP `u/Ordinary-Rhubarb-460`, 6+ detailed comments)*
* **Reddit Discussion / Topic**: Rider refuses handlebar mounts and jersey back pockets after crashing onto their back and smashing a phone screen; asks for minimalist waterproof top-tube bags, feed/stem bags, cargo-bib thigh pockets, or saddle bags while using a Garmin head unit.
* **App Solution / Highlight**: If OP (or commenters) ever tracks rides or records backup sensors with the phone tucked safely inside a top-tube bag, thigh pocket, or saddle bag, `aTrainingTracker` supports continuous screen-off background BLE/ANT+ recording (`TrackerService`, `BleHrmSilentConnectionWatchdog`) with `AutoPauseManager` tone cues and `RadarAlertManager` audio alerts—no handlebar mount needed.
* **Draft Reply**:
  > Cargo-bib thigh pockets or a slim top-tube/feed bag (with clear frame tape under any Velcro straps) are both great ways to keep a phone off your spine and off the handlebars. And if you ever record a ride or backup sensor log with the phone zipped away in a bag/pocket rather than mounted on the bars, Android trackers that run full background recording with the screen off—like **aTrainingTracker**, which I maintain—let you keep the screen dark while still getting Auto-Pause tones or Varia radar audio alerts over earbuds.

### A5. `r/Polarfitness` — *Are affective features generally easy to pull out?*
* **Subreddit + Title + Date + Direct URL**: `r/Polarfitness` — *Are affective features generally easy to pull out?* (`2026-12-11`, 2 days old) — https://www.reddit.com/r/Polarfitness/comments/1yi9hff/are_affective_features_generally_easy_to_pull_out/ *(Niche physiological/research thread)*
* **Reddit Discussion / Topic**: User capturing physiological telemetry from a **Polar H10 + Polar Verity Sense** during emotional/drama stimuli notes high-arousal states (fear/anxiety) separate cleanly in HRV/motion signals while low-arousal positive states are much harder to isolate.
* **App Solution / Highlight**: `aTrainingTracker` integrates the Polar BLE SDK (`PolarOnlineStreamingBridge`, `PolarPmdStreamCoordinator`) to record synchronized raw RR intervals (`RrArtifactFilter`, `HrvSignalQualityAnalyzer`, `DfaCalculator`) plus `ACC`/`GYRO`/`PPI` streams (`PolarRawTelemetryRecorder`) and syncs Polar H10 / Verity Sense internal recordings (`PolarH10OfflineController`, `PolarVeritySenseOfflineController`), exporting clean local `.CSV`/`.FIT` bundles (`FileFormat.java`, `SensorDiagnosticBundlePackager`) without Polar cloud dependency.
* **Draft Reply**:
  > High-arousal sympathetic shifts (like fear/anxiety) show much stronger RMSSD/LF-HF and respiratory-motion contrast than low-arousal positive states, so that matches physiological literature closely. Make sure you're working from **unsmoothed beat-to-beat RR intervals** from the H10 (rather than optical PPI from the Verity Sense, which adds PPG smoothing/latency) and filtering ectopic/motion artifacts carefully. If you need an Android logger that captures raw H10 RR intervals alongside Polar `ACC`/`GYRO` streams (or pulls H10/Verity Sense offline memory locally to `.CSV`/`.FIT` without cloud sync), I maintain an open-source app called **aTrainingTracker** that exposes raw sensor logs directly.

### A6. `r/Strava` — *Year in Sport 2026*
* **Subreddit + Title + Date + Direct URL**: `r/Strava` — *Year in Sport 2026* (`2026-12-10`, 3 days old) — https://www.reddit.com/r/Strava/comments/1yh4rrg/year_in_sport_2026/ *(Community megathread for Strava's 2026 recap rollout)*
* **Reddit Discussion / Topic**: Athletes express frustration over Strava's staggered rollout, early mid-December cutoff while holiday workouts remain, and subscription paywalls—leading commenters to swap third-party local archive tools (`activeyear.app`, `runtile`, `Year Unpacked`).
* **App Solution / Highlight**: `aTrainingTracker` includes `StravaBulkExportImporter` (stream-imports Strava's official bulk `.zip` export directly on-device into local SQLite) and provides `PeriodsTabsScreen` + `PeriodSummaryCard` + `YearlyContributionGrid` for immediate multi-year summaries, distance/duration/ascent bars, and activity heatmaps with zero paywalls or rollout delays.
* **Draft Reply**:
  > If you want to explore your 2026 (and multi-year) numbers immediately without waiting on batch rollouts or paywalls—and keep a local backup of your Strava history at the same time—you can request your Strava bulk `.zip` export and drop it into a local-first tool. On Android, **aTrainingTracker** (open-source app I maintain) can import your full Strava `.zip` archive directly into an on-device SQLite database and show yearly summaries, distance/elevation charts, and an activity heatmap completely offline.

---

## 3. Section B — Feature / UX Ideas & Competitor Gaps (6 Themes / 10 Verified Threads, `<= 14 days`)

> **Proposal Notice**: All hypotheses below are **proposals strictly for PO review**. Zero backlog Jira tickets were created automatically. Every entry passed a **Codebase-First Gap Check** against `app/src/main/`.

### B1. Local-First Shareable "Year in Sport" Annual Recap Story Cards
* **Source(s)**:
  * `r/cycling` — *Get your 2026 riding recap in 30 seconds, no subscription needed* (`2026-12-13`, 0 days old): https://www.reddit.com/r/cycling/comments/1yjr5ai/get_your_2026_riding_recap_in_30_seconds_no/
  * `r/Strava` — *I built a free, open-source alternative to Strava's Year in Sport: runs 100% in your browser, nothing uploaded* (`2026-12-12`, 1 day old): https://www.reddit.com/r/Strava/comments/1yj9ze3/i_built_a_free_opensource_alternative_to_stravas/
  * `r/Strava` — *I built a free Strava recap for everyone without a subscription* (`2026-12-12`, 1 day old): https://www.reddit.com/r/Strava/comments/1yj0on3/i_built_a_free_strava_recap_for_everyone_without/
  * `r/garminforerunner` — *I built my own Garmin 2026 recap* (`2026-12-11`, 2 days old): https://www.reddit.com/r/garminforerunner/comments/1yiav8j/i_built_my_own_garmin_2026_recap/
  * `r/garminforerunner` — *Garmin put the year in review behind a paywall so I made my own* (`2026-12-01`, 12 days old): https://www.reddit.com/r/garminforerunner/comments/1yaejw9/garmin_put_the_year_in_review_behind_a_paywall_so/
  * `r/the5krunner` — *Indie App Spotlight: Yearbib, a free alternative to Strava's Year in Sport* (`2026-11-30`, 13 days old): https://www.reddit.com/r/the5krunner/comments/1y9b2fq/indie_app_spotlight_yearbib_a_free_alternative_to/
* **Pain Points / Competitor Gaps**: Both Strava (*Year in Sport*) and Garmin Connect+ (*Rundown*) triggered massive December backlash for paywalling annual summaries, creating an explosion of indie local-only recap tools (*Year Unpacked*, *Wrapped Miles*, *yearinmotion.cc*, *Yearbib*). Athletes love visual, shareable year-end recap cards—especially when computed 100% locally on-device with no subscription.
* **Codebase-First Gap Check (`app/src/main/`)**:
  * *What Already Exists*: `PeriodsTabsScreen.kt`, `PeriodSummaryCard.kt`, `PeriodBarGraph.kt`, and `YearlyContributionGrid.kt` compute multi-year/annual volume, ascent, longest workouts, and daily heatmaps locally; `WorkoutDetailTabbedContent.kt` / `WorkoutSummary.kt` support `onShareWorkout` for single-workout share cards; `StravaBulkExportImporter.kt` imports Strava archives.
  * *What's Missing*: No dedicated **"Annual Recap" shareable summary card / multi-slide generator** in `PeriodsTabsScreen` that packages a selected year's totals (distance, hours, elevation gain, active days, top *Lieblingsstrecke*, sport breakdown, and YoY delta) into a crisp shareable PNG.
* **Feature / UX Hypothesis (for PO review)**: Add a **"Share Year Recap"** action on yearly `PeriodSummaryCard` entries generating a clean on-device summary PNG (using existing Compose snapshot/share infrastructure), turning `aTrainingTracker` + `StravaBulkExportImporter` into an instant subscription-free Year-in-Sport solution.

### B2. BLE FTMS (`0x1826`) Support for Gym Spin Bikes & Smart Trainers
* **Source(s)**:
  * `r/cycling` — *New to road biking, training on gym bikes – how do you track power + HR without a smart trainer?* (`2026-12-09`, 4 days old): https://www.reddit.com/r/cycling/comments/1ygjypi/new_to_road_biking_training_on_gym_bikes_how_do/
* **Pain Points / Competitor Gaps**: Winter riders training on modern commercial gym bikes (Life Fitness, Keiser/Technogym bridges, Stages, Concept2 BikeErg) or budget smart trainers frequently discover those machines broadcast power, cadence, and speed over Bluetooth **FTMS (`Fitness Machine Service`, `0x1826`)** rather than legacy Cycling Power (`0x1818`), forcing riders into proprietary apps.
* **Codebase-First Gap Check (`app/src/main/`)**:
  * *What Already Exists*: `BluetoothConstants.java` implements BLE Heart Rate (`0x180D`), Running Speed & Cadence (`0x1814`), Cycling Speed & Cadence (`0x1816`), and Cycling Power (`0x1818` via `BTLEBikePowerDevice.java`); `AutoPauseViewModel.kt` already supports disabling Auto-Pause per sport for indoor rides.
  * *What's Missing*: Zero BLE FTMS (`0x1826`) service or characteristic handling (`0x2AD2` Indoor Bike Data / `0x2ACD` Treadmill Data) exists anywhere in `app/src/main/java/com/atrainingtracker/banalservice/`.
* **Feature / UX Hypothesis (for PO review)**: Add read-only **BLE FTMS (`0x1826`)** sensor discovery and `Indoor Bike Data (0x2AD2)` / `Treadmill Data (0x2ACD)` decoding so `aTrainingTracker` can log power, cadence, speed, and distance from commercial gym cardio equipment and smart trainers alongside a chest-strap HRM.

### B3. Mid-Route GPX Join-Point Picker & Forward Route Direction Toggle
* **Source(s)**:
  * `r/organicmaps` — *December 2026 update – follow a saved track from any point, search faster, and avoid difficult trails* (`2026-12-09`, 4 days old): https://www.reddit.com/r/organicmaps/comments/1ygkgip/december_2026_update_follow_a_saved_track_from/
* **Pain Points / Competitor Gaps**: Riders and hikers frequently start a saved GPX loop from an alternate trailhead, parking spot, or mid-route shortcut, or decide to ride a loop in reverse—and want to tap on the map or elevation chart to choose where they join and see remaining elevation/distance from that point forward.
* **Codebase-First Gap Check (`app/src/main/`)**:
  * *What Already Exists*: `TurnByTurnNavigationEngine.kt` projects live GPS orthogonally onto the active route (`GeoMath.projectOntoPolyline`) and filters cues from `currentDist - 20.0`, so mid-route snapping works automatically once on-corridor; `ReturnNavigationRepository.kt` exposes `setReverseReturn(reverse: Boolean)` for Take-Me-Home return navigation.
  * *What's Missing*: `RouteDetailSheet` / `RouteOnMapScreen` / `TurnByTurnNavigationRepository` lack a **pre-ride "Reverse Direction" toggle** for standard GPX route following and lack an interactive **tap-map / tap-elevation-chart join-point preview** showing remaining distance/climb from a user-selected start point.
* **Feature / UX Hypothesis (for PO review)**: Expose a **Reverse Route** toggle in `RouteDetailSheet` (reversing polyline + regenerating `TurnCueDetector` cues) and let users scrub/tap the elevation profile to preview distance/ascent remaining from any join point.

### B4. Polar H12 (`6M`) SDK Readiness & Chest-Strap Respiratory / Multi-BLE Telemetry
* **Source(s)**:
  * `r/Polarfitness` — *Polar H12* (`2026-12-11`, 2 days old): https://www.reddit.com/r/Polarfitness/comments/1yihsez/polar_h12/
  * `r/Polarfitness` — *Polar H12 arrive* (`2026-12-09`, 4 days old): https://www.reddit.com/r/Polarfitness/comments/1ygjvwp/polar_h12_arrive/
* **Pain Points / Competitor Gaps**: Polar's FCC filing (`6M`, Dec 7–9, 2026) and Polar Flow code leaks point to a **Polar H12** reveal at CES 2027 (expected Jan 6, 2027), sparking strong community interest in upgraded multi-BLE connections, internal recording capacity, and higher-rate ECG/accelerometer respiratory metrics.
* **Codebase-First Gap Check (`app/src/main/`)**:
  * *What Already Exists*: `PolarH10OfflineController.kt`, `PolarVeritySenseOfflineController.kt`, `PolarPmdStreamCoordinator.kt` (`HR`, `ACC`, `GYRO`, `PPI`), `PolarH10RunningDynamicsEstimator.kt`, and `PolarSessionBatteryCache.kt` already provide deep Polar BLE SDK support.
  * *What's Missing*: No `H12` / `6M` model-number recognition or capability mapping exists yet, and `SensorType.java` has no respiratory-rate metric derived from chest-strap `ACC` / ECG RSA.
* **Feature / UX Hypothesis (for PO review)**: Schedule a lightweight SDK-watch/compatibility check in Jan 2027 once Polar publishes updated `PolarBleSdk` releases for H12 (`6M`), ensuring offline exercise recording discovery and PMD `ACC`/ECG capabilities map cleanly alongside H10 and Verity Sense.

### B5. Running Power Foot Pod Support & Hands-Free Voice Split/Zone Cues
* **Source(s)**:
  * `r/the5krunner` — *STRYD adds heart rate straps - and maybe more sensors* (`2026-12-10`, 3 days old): https://www.reddit.com/r/the5krunner/comments/1yh58pk/stryd_adds_heart_rate_straps_and_maybe_more/
* **Pain Points / Competitor Gaps**: Data-focused runners increasingly expect running power + instant foot-pod pace fused cleanly with external HRMs in a single app, while runners/cyclists keeping their phone in a bag or pocket (`1yixt1p`) rely on spoken audio split/HR/zone readouts rather than glancing at a screen.
* **Codebase-First Gap Check (`app/src/main/`)**:
  * *What Already Exists*: `BTLERunSpeedDevice.java` (`0x1814` RSC) and `ANTRunSpeedDevice.java` record cadence, speed, pace, distance, strides, and support manual calibration factors; `AttFusedRunningDynamicsController.kt` & `PolarH10RunningDynamicsEstimator.kt` estimate GCT/vertical oscillation/step length; `VehicleDrivingAlertManager.kt` uses Android `TextToSpeech` (strictly for driving alerts), and `AutoPauseManager.kt` / `RadarAlertManager.kt` emit tones.
  * *What's Missing*: Running power from Stryd / BLE/ANT+ foot pods is not ingested (`SensorType.POWER` is only populated by cycling power meters in `BTLEBikePowerDevice` / `ANTBikePowerDevice`), and there is no **configurable TextToSpeech Workout Audio Coach** (periodic lap/km distance, pace, HR zone, or power callouts).
* **Feature / UX Hypothesis (for PO review)**: Evaluate (1) ingesting BLE/ANT+ running power fields for foot pods in `BSportType.RUN` sessions, and (2) adding an optional lightweight **TTS Audio Split/Metric Announcer** (per-km/lap or interval cue) ideal for pocket/top-tube-bag riding and winter running.

### B6. Optional Group Ride Radar / Live Beacon & Protecting 1-Tap Period Filters
* **Source(s)**:
  * `r/bicycling` — *Sono : Ride* (`2026-12-13`, 0 days old): https://www.reddit.com/r/bicycling/comments/1yjk6va/sono_ride/
  * `r/Strava` — *Another useless update* (`2026-12-04`, 9 days old): https://www.reddit.com/r/Strava/comments/1ycz6mj/another_useless_update/
* **Pain Points / Competitor Gaps**: `Sono:RIDE` drew attention on `r/bicycling` as an indie iOS cycling app differentiating with live group tracking and **shared radar alerts** across group riders. Meanwhile, `r/Strava` users erupted over Strava replacing 1-tap weekly summary sport toggles with a multi-tap dropdown menu.
* **Codebase-First Gap Check (`app/src/main/`)**:
  * *What Already Exists*: `PeriodsTabsScreen.kt` (lines 259–278) already keeps **1-tap top-bar icon toggles** for `BIKE`, `RUN`, and `UNKNOWN` (avoiding Strava's dropdown mistake); `ANTBikeRadarDevice.kt`, `BTLERadarDevice.java`, `RadarEdgeOverlay.kt`, and `RadarAlertManager.kt` deliver comprehensive solo Varia radar support.
  * *What's Missing*: Zero **group-ride radar relay or local beacon sharing** exists—group riders without individual Varia units cannot receive radar threat alerts relayed from a teammate's rear bike.
* **Feature / UX Hypothesis (for PO review)**: Explicitly protect the 1-tap sport filter icons in `PeriodsTabsScreen.kt` as a UX invariant, and explore an optional, privacy-preserving **Nearby Peloton Radar Relay** (e.g., local Wi-Fi Aware / BLE advertisement or opt-in ephemeral group link) so a lead/tail rider's Varia can alert Android-equipped groupmates without mandatory cloud accounts.
