# Weekly Read-Only Reddit Community & Product-Idea Scan: 2026-KW51

**Document ID**: `DOC-COMM-REDDIT-2026-KW51`  
**Version**: 1.0.0  
**Status**: Reviewed  
**Approver**: Pending PO Sign-Off  

**Ticket**: [ATT-10702](https://rainerblind.atlassian.net/browse/ATT-10702) (*[Verbesserung] Weekly Read-Only Reddit Community & Product-Idea Scan (2026-KW51)*)  
**Requirement**: `REQ-PRO-145` (`ATT-10061`, `ATT-10109`)  

| Field | Value |
| :--- | :--- |
| **Date** | 2026-12-21 |
| **ISO Week** | 2026-KW51 |
| **Parent Epic** | `ATT-2273` (*User Documentation, Feature Showcase and Video Guides*) |
| **Risk Tier** | `tier-c` (`2 SP`) |
| **Scan Mode** | 100% Credential-Free Read-Only (No Login, No OAuth, No Posting/Voting, No Auto-Ticket Creation) |
| **Prior Reports** | [`weekly_reddit_2026-KW49.md`](weekly_reddit_2026-KW49.md), [`weekly_reddit_2026-KW50.md`](weekly_reddit_2026-KW50.md) (all KW49 & KW50 URLs deduplicated) |

---

## 1. Methodology, Boundaries & Subreddit Coverage

* **Strict Read-Only Boundary**: Zero Reddit logins, OAuth credentials, comments, votes, or CAPTCHA interactions were performed. Direct public requests to `www.reddit.com/*.json` returned HTTP `403` and `*.rss` returned HTTP `404`, so discovery ran cleanly via `search_web` (`domain: reddit.com`) with explicit HTTP `Location` redirect resolution (`HEAD` requests) to verify every canonical `https://www.reddit.com/...` permalink, exact title, and publication window.
* **Target Subreddits Covered**: `r/cycling`, `r/bicycling`, `r/velo`, `r/running`, `r/triathlon`, `r/strava`, `r/garmin`, `r/Polarfitness`, `r/polar`, `r/AndroidApps`, `r/fossdroid` (plus adjacent high-signal threads surfaced in `r/trailrunning`, `r/Garmininstinct`, `r/the5krunner`, and `r/laufen`).
  * High-signal fresh threads (`< 7 days` for Section A; `<= 14 days` for Section B) were captured across `r/Garmin`, `r/Polarfitness`, `r/Strava`, `r/fossdroid`, `r/trailrunning`, `r/the5krunner`, and `r/laufen`.
  * Targeted Dec 14–21 (`2026-KW51`) queries for `r/cycling`, `r/bicycling`, `r/Velo`, `r/running` (only recurring daily `Official Q&A` / `Achievements` / `Social Saturday` moderation threads indexed), `r/triathlon` (`1yoil2v` *Next race* and `1ym48wp` *Wednesday self-promotion*), `r/polar`, and `r/AndroidApps` yielded no additional distinct non-KW49/KW50 sensor or app threads inside the scan window.
* **Codebase-First Gap Check (`app/src/main/`)**: Verified every capability against `app/build.gradle`, `.github/workflows/android-release.yml`, and `app/src/main/` BEFORE finalizing Sections A & B:
  * *Live Climbs & Offline Maps*: `ClimbDetector.kt`, `LiveClimbsRepository.kt`, `LiveClimbSheet.kt`, `ClimbDetailSheet.kt`, `ClimbOnMapScreen.kt`, `ElevationProfile.kt`, `TrackingElevationProfileSection.kt`, `MapsforgeOfflineTileProvider.kt`, `HgtDemReader.kt`, `GoogleMapsAvailabilityGuard.kt`.
  * *Annual / Career Recap & Import/Export*: `SportingJourneyScreen.kt`, `SportingJourneyViewModel.kt`, `SportingJourneyModels.kt` (`SportingHorizon.AllTime` & `SportingHorizon.Year`), `SportingJourneyShareSheet.kt`, `SportingJourneyCardRenderer.kt`, `PeriodsTabsScreen.kt`, `PeriodsRepository.kt`, `StravaBulkExportImporter.kt`, `LegacyImportEngine.kt`, `FileFormat.java`, `BackupManager.kt`.
  * *Polar, Sensors, Health Connect & FOSS Flavor*: `PolarOnlineStreamingBridge.kt`, `PolarPmdStreamCoordinator.kt` (`StreamSlot.HR`, `ACC`, `GYRO`, `PPI`), `PolarRawTelemetryRecorder.kt`, `PolarH10OfflineController.kt`, `PolarVeritySenseOfflineController.kt`, `RrArtifactFilter.kt`, `HrvSignalQualityAnalyzer.kt`, `DfaCalculator.kt`, `ANTHeartRateDevice`, `BTLEHeartRateDevice`, `SensorQuotaReconciliationManager.kt`, `HealthConnectManager.kt`, `BSportType.java`, and `app/build.gradle` (`opensource` flavor, `BuildConfig.IS_OPEN_SOURCE_BUILD`).
  * **Codebase-First Promotion Moves**: Two themes that might otherwise appear in Section B—(1) *ClimbPro-style offline climb profiles* (`LiveClimbsRepository` + `LiveClimbSheet`) and (2) *shareable local-first annual Year-in-Sport PNG cards* (`SportingJourneyScreen` + `SportingHorizon.Year` + `SportingJourneyShareSheet`)—were verified as **already implemented** and moved to **Section A** (`A1` and `A2`).

---

## 2. Section A — Helpful-Reply / Promotion Opportunities (6 Threads)

> **PO Posting Rule**: All replies below are drafts for **manual PO review and posting**. They disclose maintainer affiliation transparently, avoid hype/spam, and note Android-only scope and Free-tier limits (`1` paired external BLE/ANT+ sensor on Free tier via `SensorQuotaReconciliationManager.MAX_FREE_EXTERNAL_PAIRED_DEVICES = 1`; internal phone GNSS/barometer/pedometer excluded; unlimited external sensors on Supporter/Pioneer/Open-Source builds) where relevant.

### A1. `r/Garmin` — *[New App] - I made a ClimbPro alternative for Garmin watches that don't have it*
* **Subreddit + Title + Date + Direct URL**: `r/Garmin` — *[New App] - I made a ClimbPro alternative for Garmin watches that don't have it* (`2026-12-16`, 5 days old) — https://www.reddit.com/r/Garmin/comments/1ylskoy/new_app_i_made_a_climbpro_alternative_for_garmin/ *(Also cross-posted in `r/trailrunning` on `2026-12-19`, 2 days old: https://www.reddit.com/r/trailrunning/comments/1yoqias/i_made_a_climbpro_alternative_for_garmin_watches/ and `r/Garmininstinct`: https://www.reddit.com/r/Garmininstinct/comments/1ylolf0/i_made_a_climbpro_alternative_for_garmin_watches/)*
* **Reddit Discussion / Topic**: Developer `u/Asparagus00` (OpenMaps) released *OpenMaps Climb*, a Connect IQ data field bringing offline ClimbPro-style remaining elevation gain, slope profiles, and climb/descent auto-switching to Garmin watches that lack native ClimbPro (e.g., Instinct 3 Solar). Commenters appreciate avoiding a pricey watch upgrade purely for live climb pacing.
* **App Solution / Highlight**: Verified in `app/src/main/`: `aTrainingTracker` already implements an offline ClimbPro-style live climb cockpit via `ClimbDetector.kt`, `LiveClimbsRepository.kt`, `LiveClimbSheet.kt`, `ClimbDetailSheet.kt`, `ClimbOnMapScreen.kt`, and `ElevationProfile.kt`—rendering categorized climbs (`Cat. 4`–`HC`), gradient-colored elevation profiles, live rider pin, remaining distance/elevation gain, and instantaneous slope completely offline over `MapsforgeOfflineTileProvider` + `HgtDemReader`.
* **Draft Reply**:
  > Really cool work bringing offline climb pacing to Instinct and non-ClimbPro watches—remaining ascent and gradient context makes a huge difference on long climbs. For anyone here who rides or trail-runs with an Android phone (on the bars or as a spare offline unit) rather than upgrading hardware just for ClimbPro, **aTrainingTracker** (an open-source Android app I maintain) also has offline ClimbPro-style live climb detection (`Cat. 4`–`HC`), slope-colored elevation profiles, remaining distance/ascent, and offline Mapsforge + `.hgt` elevation maps built in with no subscription.

### A2. `r/Garmin` — *Garmin Wrapped 2026* (+ `r/laufen` *Strava-Jahresrückblick*)
* **Subreddit + Title + Date + Direct URL**: `r/Garmin` — *Garmin Wrapped 2026* (`2026-12-14`, 7 days old) — https://www.reddit.com/r/Garmin/comments/1yk0x8l/garmin_wrapped_2026/ *(Related `<= 14d` thread in `r/laufen`, `2026-12-11`, 10 days old: https://www.reddit.com/r/laufen/comments/1yhhf26/stravajahresr%C3%BCckblick_nur_noch_im_abo_ich_hab_eine/)*
* **Reddit Discussion / Topic**: Users frustrated by Garmin Connect+ and Strava subscription paywalls on annual year-in-review cards share third-party recap web tools (`wrapped.randshift.com`, browser tools). Privacy-conscious commenters warn against handing Garmin/Strava login credentials to third-party web servers and insist on local-only `.zip`/`.fit` processing.
* **App Solution / Highlight**: Verified in `app/src/main/`: `SportingJourneyScreen.kt`, `SportingJourneyViewModel.kt`, `SportingJourneyModels.kt` (`SportingHorizon.Year(year)` and `SportingHorizon.AllTime`), `SportingJourneyShareSheet.kt`, and `SportingJourneyCardRenderer.kt` already generate shareable Light/Dark **Athlete Passport** PNG recap cards 100% locally on-device (total distance, equator %, Everest multiplier, mechanical kWh, heartbeats, climbs conquered, archetype badges), paired with `StravaBulkExportImporter.kt` and `LegacyImportEngine.kt` (`.FIT`/`.TCX`/`.GPX` import).
* **Draft Reply**:
  > Good callout in the comments about not handing Garmin/Strava credentials to third-party web servers—using your official local export archive is way safer. If you're on Android and want an offline, zero-subscription annual recap card you keep on your phone, **aTrainingTracker** (open-source GPLv3 app I maintain) imports Strava bulk `.zip` archives or local `.FIT`/`.GPX` files into an on-device SQLite database and renders a shareable per-year (`2026`) or all-time **Sporting Journey** PNG recap card locally with no cloud account.

### A3. `r/Polarfitness` — *Built a live ECG dashboard with Polar H10 raw data*
* **Subreddit + Title + Date + Direct URL**: `r/Polarfitness` — *Built a live ECG dashboard with Polar H10 raw data* (`2026-12-14`, 7 days old) — https://www.reddit.com/r/Polarfitness/comments/1ykhmtl/built_a_live_ecg_dashboard_with_polar_h10_raw_data/
* **Reddit Discussion / Topic**: User `u/kr4ckhe4d` shared an open-source dashboard (`kr4ckhe4d/polar-ble-dashboard`) built with the Polar API to inspect unsmoothed live H10 telemetry directly rather than relying on Polar's consumer app summaries.
* **App Solution / Highlight**: Verified in `app/src/main/`: `PolarOnlineStreamingBridge.kt`, `PolarPmdStreamCoordinator.kt` (`StreamSlot.HR`, `ACC` at `100/200 Hz`, `GYRO`, `PPI`), `PolarRawTelemetryRecorder.kt`, `RrArtifactFilter.kt`, `HrvSignalQualityAnalyzer.kt`, `DfaCalculator.kt`, and `PolarH10OfflineController.kt` capture unsmoothed beat-to-beat **RR intervals (`HrModality.ECG`) + `100/200 Hz ACC`**, compute local HRV/DFA-a1, sync H10 internal memory, and export `.CSV`/`.FIT`/`.polar_raw.csv.gz` (`FileFormat.RAW_SENSOR`) locally. *(Honest limitation: raw `130 Hz` `PmdMeasurementType.ECG` waveform streaming is not yet exposed—tracked in Section B3.)*
* **Draft Reply**:
  > Nice project—great to see more open-source tooling exposing raw Polar H10 streams instead of hiding everything behind black-box smoothing. If you or anyone in the thread also needs portable Android field logging alongside a desktop dashboard, **aTrainingTracker** (GPLv3 app I maintain) uses the Polar BLE SDK to log unsmoothed beat-to-beat RR intervals + 100/200 Hz accelerometer telemetry and sync H10 internal recordings directly to local `.CSV`/`.FIT`/`.csv.gz` files with no cloud login (Free tier supports 1 external sensor).

### A4. `r/Polarfitness` / `r/Garmin` — *Polar Verity Sense, Garmin Edge 530 and Zwift*
* **Subreddit + Title + Date + Direct URL**: `r/Polarfitness` — *Polar Verity Sense, Garmin Edge 530 and Zwift* (`2026-12-17`, 4 days old) — https://www.reddit.com/r/Polarfitness/comments/1ymvxq7/polar_verity_sense_garmin_edge_530_and_zwift/ *(Cross-posted on `r/Garmin`, `2026-12-17`: https://www.reddit.com/r/Garmin/comments/1yn6pvf/polar_verity_sense_garmin_edge_530_and_zwift/)*
* **Reddit Discussion / Topic**: Rider sees Zwift pick up HR from their Polar Verity Sense while their Garmin Edge 530 fails to receive it. Troubleshooting replies stress enabling ANT+ / HR visibility in Polar sensor settings and booting the Verity Sense + Edge (on ANT+) before launching Zwift (on BLE) so BLE channels do not collide.
* **App Solution / Highlight**: Verified in `app/src/main/`: `ANTHeartRateDevice.java`, `BTLEHeartRateDevice.java`, `PolarOnlineStreamingBridge.kt`, and `PolarVeritySenseOfflineController.kt` support both ANT+ and BLE HR channels plus direct Verity Sense internal memory backfill—helpful for diagnosing whether ANT+ vs. BLE broadcasting is active or recording a clean local backup on Android (`1` external sensor free via `SensorQuotaReconciliationManager`).
* **Draft Reply**:
  > That boot order is the key: enable **ANT+ / HR visibility** in Polar Flow for the Verity Sense, power on the Verity Sense, let the **Edge 530 lock on via ANT+** first, and only then open **Zwift over BLE** so Zwift doesn't grab the BLE slot mid-handshake. Also, if you ever run an indoor session where you just want to record directly to the Verity Sense's internal memory and pull it locally later (or check which radio channel is broadcasting on Android), **aTrainingTracker** (open-source, which I maintain) supports both ANT+ and BLE HR plus Verity Sense offline sync (`1` external sensor on Free tier).

### A5. `r/Garmin` — *Garmin Connect App Crashing* (+ `r/Polarfitness` Sleep / API Outages)
* **Subreddit + Title + Date + Direct URL**: `r/Garmin` — *Garmin Connect App Crashing* (`2026-12-17`, 4 days old) — https://www.reddit.com/r/Garmin/comments/1ympvh4/garmin_connect_app_crashing/ *(Paired with `r/Garmin` `1ypmpl1` `2026-12-20` background refresh complaint: https://www.reddit.com/r/Garmin/comments/1ypmpl1/friendly_reminder_garmin_still_hasnt_fixed_the/ and `r/Polarfitness` `1yn33oa` `2026-12-17` sleep/ANS wipe bug: https://www.reddit.com/r/Polarfitness/comments/1yn33oa/sleep_editingtrimming_broken_since_dec_15/)*
* **Reddit Discussion / Topic**: Android Garmin Connect users experienced immediate startup crashes (only bypassing crashes by toggling off Wi-Fi/mobile data), while Polar Flow users lost sleep/ANS data on Dec 15 due to a server-side bug—highlighting the fragility of cloud-tethered companion apps.
* **App Solution / Highlight**: Verified in `app/src/main/`: `aTrainingTracker` stores all workouts, telemetry, and routes in local SQLite (`BackupManager.kt`), imports `.FIT`/`.TCX`/`.GPX` directly from device storage (`LegacyImportEngine.kt`), syncs Polar H10 & Verity Sense internal recordings over BLE without Polar cloud (`PolarH10OfflineController`, `PolarVeritySenseOfflineController`), and relays workouts directly to on-device Android **Health Connect** (`HealthConnectManager.kt`) with zero server dependency.
* **Draft Reply**:
  > The fact that toggling airplane mode stopped the crash shows how brittle cloud-coupled companion apps can be when a backend config breaks. If you ever want a local-first backup alongside Garmin Connect (or don't want an API outage to interrupt logging), you can pull `.fit` files over USB or on Android use an offline-first tracker like **aTrainingTracker** (GPLv3, which I maintain)—it works completely without a cloud account, imports `.FIT`/`.GPX` locally, syncs to Android Health Connect on-device, and exports `.FIT`/`.TCX`/`.GPX` directly.

### A6. `r/fossdroid` — *What's the best app that you've discovered in 2026?*
* **Subreddit + Title + Date + Direct URL**: `r/fossdroid` — *What's the best app that you've discovered in 2026?* (`2026-12-15`, 6 days old) — https://www.reddit.com/r/fossdroid/comments/1ylamfq/whats_the_best_app_that_youve_discovered_in_2026/
* **Reddit Discussion / Topic**: Active year-end community thread highlighting standout FOSS Android apps across utilities, productivity, and health—strongly favoring local-first storage, zero telemetry/ads, and clean GitHub/Obtainium/F-Droid packaging.
* **App Solution / Highlight**: Verified in `app/build.gradle` & `app/src/main/`: `aTrainingTracker` (GPLv3) now builds a dedicated **`opensource` flavor** (`com.atrainingtracker.opensource`, `BuildConfig.IS_OPEN_SOURCE_BUILD = true`, `ProFeatureManager` resolving `SupporterTier.OPEN_SOURCE`, Play Billing/Crashlytics disabled, `SupporterScreen` showing the Open-Source Edition card) with offline Mapsforge vector maps (`GoogleMapsAvailabilityGuard` graceful fallback without Play Services), local SQLite, ANT+/BLE/Polar sensors, Varia radar, and Health Connect.
* **Draft Reply**:
  > Not a user discovery—full disclosure, I maintain it—but for anyone looking for a local-first FOSS fitness & cycling computer on Android: **aTrainingTracker** (GPLv3) stores everything in local SQLite with no mandatory accounts or ads, supports offline Mapsforge OSM vector maps, ANT+/BLE sensors (HR/power/cadence/Garmin Varia radar), Polar H10/Verity Sense offline memory sync, Health Connect, and `.FIT`/`.GPX`/`.TCX` export. We also recently added a dedicated `opensource` flavor (`com.atrainingtracker.opensource`) with Play Billing and Crashlytics stripped out.

---

## 3. Section B — Feature / UX Ideas & Competitor Gaps (6 Themes / 9 Verified Threads, `<= 14 days`)

> **Proposal Notice**: All hypotheses below are **proposals strictly for PO review**. Zero backlog Jira tickets were created automatically. Every entry passed a **Codebase-First Gap Check** against `app/src/main/` and `.github/workflows/`.

### B1. Opt-In "LLM-Ready Training Digest" Export (Zero-Cloud Alternative to In-App AI)
* **Source(s)**:
  * `r/Strava` — *Strava expands beyond activity tracking to turn itself into an AI-powered platform* (`2026-12-17`, 4 days old): https://www.reddit.com/r/Strava/comments/1ymn9x3/strava_expands_beyond_activity_tracking_to_turn/
  * `r/the5krunner` — *Strava to replace Athlete Intelligence* (`2026-12-17`, 4 days old): https://www.reddit.com/r/the5krunner/comments/1ymz5eq/strava_to_replace_athlete_intelligence/
* **Pain Points / Competitor Gaps**: Strava's Dec 16 rollout of its "Ask Strava" AI chat beta (replacing Athlete Intelligence) drew sharp backlash from subscribers who dislike inaccurate canned AI commentary and prefer exporting their own clean history into external LLMs (Claude, Gemini, or local models).
* **Codebase-First Gap Check (`app/src/main/`)**:
  * *What Already Exists*: `FileFormat.java` exports single workouts (`CSV`, `GC`, `TCX`, `GPX`, `FIT`, `RAW_SENSOR`); `PeriodsRepository.kt` and `SportingJourneyRepository.kt` aggregate multi-week/annual volume, ascent, climbs, and HRV metrics locally.
  * *What's Missing*: No **multi-workout "Training Digest" exporter** that packages the last 30/90 days of sessions, HR/power zone distributions, morning HRV/DFA-a1 trends, and workout notes into a compact, LLM-friendly Markdown/JSON summary for clipboard/file sharing—while keeping `aTrainingTracker` 100% free of embedded AI SDKs or cloud prompts.
* **Feature / UX Hypothesis (for PO review)**: Add a local **"Copy / Export Training Digest (30d / 90d Markdown)"** action in `PeriodsTabsScreen` so athletes who want AI coaching can feed structured, privacy-controlled context to any LLM of their choice with zero bloat inside `aTrainingTracker`.

### B2. Garmin Connect GDPR `.zip` Bulk Archive Importer
* **Source(s)**:
  * `r/Garmin` — *Garmin Wrapped 2026* (`2026-12-14`, 7 days old): https://www.reddit.com/r/Garmin/comments/1yk0x8l/garmin_wrapped_2026/
  * `r/Garmin` — *Garmin Connect App Crashing* (`2026-12-17`, 4 days old): https://www.reddit.com/r/Garmin/comments/1ympvh4/garmin_connect_app_crashing/
  * `r/Garmin` — *Friendly Reminder Garmin STILL Hasn't Fixed The Background Refresh Issue* (`2026-12-20`, 1 day old): https://www.reddit.com/r/Garmin/comments/1ypmpl1/friendly_reminder_garmin_still_hasnt_fixed_the/
* **Pain Points / Competitor Gaps**: Frustration with Connect+ paywalls, app crashes, and background sync issues is driving Garmin users to download their official Garmin GDPR bulk data export archives—but importing nested Garmin export `.zip` folders into local tools requires manual extraction today.
* **Codebase-First Gap Check (`app/src/main/`)**:
  * *What Already Exists*: `StravaBulkExportImporter.kt` + `BackupRestoreViewModel.importStravaArchive` stream-import Strava's official bulk `.zip` export; `LegacyImportEngine.kt` already parses Garmin binary `.FIT` files and handles batch deduplication via `BulkImportBatchContext`.
  * *What's Missing*: No **Garmin GDPR Export `.zip` Importer** (`DI_CONNECT/DI-Connect-Uploaded-Files/*.zip` + `summarizedActivities.json` metadata mapping) in `BackupRestoreViewModel.kt`.
* **Feature / UX Hypothesis (for PO review)**: Add a `GarminBulkExportImporter` alongside `StravaBulkExportImporter` reusing `LegacyImportEngine` `.FIT` parsing + `BulkImportBatchContext`, giving Garmin users a one-tap migration path into local SQLite and `SportingJourneyScreen`.

### B3. Optional Raw 130 Hz Polar H10 ECG Waveform Stream & Preflight Check (`PmdMeasurementType.ECG`)
* **Source(s)**:
  * `r/Polarfitness` — *Built a live ECG dashboard with Polar H10 raw data* (`2026-12-14`, 7 days old): https://www.reddit.com/r/Polarfitness/comments/1ykhmtl/built_a_live_ecg_dashboard_with_polar_h10_raw_data/
  * `r/Polarfitness` — *INW6M 2026-12-07 Electrical Heart Rate Sensor* (`2026-12-08`, 13 days old): https://www.reddit.com/r/Polarfitness/comments/1yg6e0l/inw6m_20261207_electrical_heart_rate_sensor/
* **Pain Points / Competitor Gaps**: Polar H10 researchers, HRV enthusiasts, and incoming H12 (`INW6M`) watchers value direct access to raw `130 Hz` ECG waveforms (`µV` samples) to visually inspect strap skin-contact quality or ectopic beats without relying on desktop scripts.
* **Codebase-First Gap Check (`app/src/main/`)**:
  * *What Already Exists*: `PolarOnlineStreamingBridge.kt`, `PolarPmdStreamCoordinator.kt` (`StreamSlot.HR`, `ACC`, `GYRO`, `PPI`), `PolarRawTelemetryRecorder.kt`, and `HrvSignalQualityAnalyzer.kt` capture beat-to-beat RR intervals and `100/200 Hz ACC` into `.polar_raw.csv.gz`.
  * *What's Missing*: `PolarPmdStreamCoordinator.StreamSlot` does **not** subscribe to `PmdMeasurementType.ECG`, so raw `130 Hz` ECG waveform traces are neither visualized during morning HRV preflight nor saved in `RAW_SENSOR` sidecars.
* **Feature / UX Hypothesis (for PO review)**: Evaluate an opt-in **"Raw ECG Preflight / Research Trace"** mode (resting HRV check or gated sensor diagnostic) using `PmdMeasurementType.ECG` to visualize live R-peaks/artifacts and export raw `.csv.gz` ECG samples.

### B4. Local Sleep-Window Override for Morning HRV & Optional Passphrase-Encrypted `.attbackup`
* **Source(s)**:
  * `r/Polarfitness` — *Sleep editing/trimming broken since Dec 15* (`2026-12-17`, 4 days old): https://www.reddit.com/r/Polarfitness/comments/1yn33oa/sleep_editingtrimming_broken_since_dec_15/
  * `r/Polarfitness` — *Polar Flow login security with 2FA* (`2026-12-16`, 5 days old): https://www.reddit.com/r/Polarfitness/comments/1ym4jef/polar_flow_login_security_with_2fa/
  * `r/Polarfitness` — *Planned maintenance break in Polar AccessLink API* (`2026-12-14`, 7 days old): https://www.reddit.com/r/Polarfitness/comments/1ykile5/planned_maintenance_break_in_polar_accesslink_api/
* **Pain Points / Competitor Gaps**: Polar users saw a Dec 15 backend bug wipe out entire nights of sleep/ANS data when trimming wake/bed times, and separately raised concerns that Polar Flow lacks 2FA to protect stored health archives.
* **Codebase-First Gap Check (`app/src/main/`)**:
  * *What Already Exists*: `HealthConnectManager.getLastNightSleepSession` imports `SleepSessionRecord` (`durationMinutes`, `bedtimeMin`, `wakeTimeMin`) locally for morning HRV context; `BackupManager.kt` produces atomic `.attbackup` ZIP bundles (with optional Dropbox/Drive sync).
  * *What's Missing*: (1) No local **manual sleep-duration / bedtime trim override** if Health Connect sleep records are absent or mis-bounded; (2) `BackupManager.kt` writes unencrypted `ZipOutputStream` archives with no optional **passphrase encryption** when athletes store `.attbackup` in shared folders or cloud drives.
* **Feature / UX Hypothesis (for PO review)**: Add (1) a quick local sleep-window adjustment in morning HRV check-ins and (2) optional passphrase-encrypted `.attbackup` export/restore in `BackupManager` so sensitive telemetry stays protected at rest everywhere.

### B5. GitHub Release CI Attachment of `opensource` APK & Pure-FOSS GMS Dependency Scoping
* **Source(s)**:
  * `r/fossdroid` — *What's the best app that you've discovered in 2026?* (`2026-12-15`, 6 days old): https://www.reddit.com/r/fossdroid/comments/1ylamfq/whats_the_best_app_that_youve_discovered_in_2026/
* **Pain Points / Competitor Gaps**: `r/fossdroid` users actively discover and update apps via **Obtainium** (watching GitHub Releases APKs) and **F-Droid**, and check whether open-source flavors genuinely omit Google Play Services libraries rather than merely hiding Play UI.
* **Codebase-First Gap Check (`app/build.gradle` & `.github/workflows/android-release.yml`)**:
  * *What Already Exists*: `app/build.gradle` (`ATT-10384`) defines the `opensource` product flavor (`com.atrainingtracker.opensource`, `BuildConfig.IS_OPEN_SOURCE_BUILD = true`, `SupporterTier.OPEN_SOURCE`), disables `Opensource` `*GoogleServices*`/`*Crashlytics*` tasks, guards Google Maps via `GoogleMapsAvailabilityGuard`, and `tools/baseline_manager.py stage-release-artifacts` locally stages `aTrainingTracker-v<VERSION>-opensource.apk`.
  * *What's Missing*: (1) `.github/workflows/android-release.yml` (lines 208, 215, 224) still invokes `:app:assembleRelease :app:bundleRelease` and globs `app/build/outputs/apk/release/*.apk` rather than explicitly attaching `app-opensource-release.apk` (`app/build/outputs/apk/opensource/release/*.apk`) on GitHub Releases for Obtainium tracking; (2) `app/build.gradle` (lines 472–475) uses `implementation 'com.google.android.gms:play-services-*'` unconditionally rather than `playImplementation`, leaving proprietary GMS client jars inside the `opensource` APK (blocking pure F-Droid inclusion).
* **Feature / UX Hypothesis (for PO review)**: Fix `.github/workflows/android-release.yml` to build and attach `app-opensource-release.apk` on GitHub Releases (unlocking Obtainium auto-updates), and evaluate scoping `gms:play-services-*` strictly to `playImplementation` with a thin Mapsforge-only adapter for `opensource`.

### B6. Live Climb HUD: Target Waypoint/Finish Remaining Ascent & Post-Summit Descent Preview
* **Source(s)**:
  * `r/Garmin` — *[New App] - I made a ClimbPro alternative for Garmin watches that don't have it* (`2026-12-16`, 5 days old): https://www.reddit.com/r/Garmin/comments/1ylskoy/new_app_i_made_a_climbpro_alternative_for_garmin/
  * `r/trailrunning` — *I made a ClimbPro alternative for Garmin watches* (`2026-12-19`, 2 days old): https://www.reddit.com/r/trailrunning/comments/1yoqias/i_made_a_climbpro_alternative_for_garmin_watches/
* **Pain Points / Competitor Gaps**: Endurance cyclists and trail runners praised *OpenMaps Climb* specifically for showing (1) cumulative remaining ascent to a target waypoint/summit across rolling terrain and (2) an optional **climb + following descent** preview so riders know the descent gradient right over the top.
* **Codebase-First Gap Check (`app/src/main/`)**:
  * *What Already Exists*: `LiveClimbsRepository.kt`, `ClimbDetector.kt`, `LiveClimbSheet.kt`, and `TrackingElevationProfileSection.kt` deliver categorized live climbs (`Cat. 4`–`HC`), slope-colored elevation profiles, remaining climb distance/ascent, and full-route elevation scrubbing.
  * *What's Missing*: `LiveClimbSheet.kt` scopes its curve strictly to the current climb (`climb.distanceMeters`) without a brief **post-summit descent tail**, and `TrackingElevationProfileSection.kt` does not highlight **remaining route ascent to finish** alongside the active climb.
* **Feature / UX Hypothesis (for PO review)**: Explore adding a compact **"Remaining Route Ascent"** pill in `TrackingElevationProfileSection` when following a route, plus an optional short post-summit descent slope preview in `LiveClimbSheet` to aid pacing and cornering preparation.
