# Privacy Policy

**Effective Date**: V5.0.0  
Rainer Blind develops and maintains **aTrainingTracker** as a local-first endurance training application. Core workout tracking and local data ownership are free to use, with optional paid **Supporter** tiers and subscriptions offered through **Google Play Billing** to support ongoing development.

This Privacy Policy informs you about how **aTrainingTracker** collects, uses, stores, and optionally shares information. By using the app, you agree to the practices described below. **aTrainingTracker** does not sell your personal data and does not run advertising or behavioral marketing trackers.

---

## Information Collection and Local-First Storage

All workout recordings, sensor streams, routes, segments, equipment profiles, and readiness history are stored locally in private databases and app-private storage on your device. **I do not operate external backend servers for your personal workout data and do not have access to your local workouts.**

### Location Data
**aTrainingTracker** collects precise and, when you grant permission, background location data (`ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`, `ACCESS_BACKGROUND_LOCATION`) to record outdoor routes, calculate real-time speed, distance, altitude, and live segment/climb progress, and keep recording reliably while the screen is off or the app is in the background. Location data is recorded only during active workout sessions and is stored locally on your device.

### Sensor and Biometric Data
The app connects to smartphone sensors (GPS, barometer, inertial sensors) and paired external ANT+ or Bluetooth LE sensors to record:
* Heart Rate and Heart Rate Variability (RR / PPI intervals)
* Cycling Power, Pedal Balance, and Cadence
* Running Speed, Stride, and Cadence
* Cycling Radar alerts, Ambient Temperature, and Barometric Altitude

### Local Workout Photos
You may optionally attach photos to workouts using Android's zero-permission System Photo Picker (`PickVisualMedia` / `PickMultipleVisualMedia`). Selected images are copied into app-private storage on your device (`filesDir/workout_photos/`) without requesting broad gallery or media-library permissions.

---

## Android Health Connect

If you explicitly enable Android Health Connect integration and grant runtime permissions, **aTrainingTracker** exchanges data exclusively with the on-device **Android Health Connect** platform for the purposes listed below.

### Data Written to Health Connect (Optional Workout & Morning Check Export)
When you enable workout export, trigger a manual sync, or enable Morning Check export, **aTrainingTracker** may write completed workouts, recorded telemetry series, and Morning Check recovery measurements using the following 12 write permissions:
* `android.permission.health.WRITE_EXERCISE` — Exercise sessions (sport type, start/end time, title) and cycling pedaling cadence series (`CyclingPedalingCadenceRecord`)
* `android.permission.health.WRITE_EXERCISE_ROUTE` — GPS route coordinates and elevation track points (only when route permission is granted)
* `android.permission.health.WRITE_HEART_RATE` — Heart rate time-series samples
* `android.permission.health.WRITE_POWER` — Cycling/running power time-series samples
* `android.permission.health.WRITE_SPEED` — Speed time-series samples
* `android.permission.health.WRITE_DISTANCE` — Distance progression records
* `android.permission.health.WRITE_ELEVATION_GAINED` — Total elevation gain records
* `android.permission.health.WRITE_TOTAL_CALORIES_BURNED` — Total energy expenditure records
* `android.permission.health.WRITE_STEPS` — Running step cadence series (`StepsCadenceRecord`)
* `android.permission.health.WRITE_HEART_RATE_VARIABILITY` — Morning Check HRV (RMSSD) measurements (only when Morning Check export is enabled)
* `android.permission.health.WRITE_RESTING_HEART_RATE` — Morning Check resting heart rate measurements (only when Morning Check export is enabled)
* `android.permission.health.WRITE_SLEEP` — Morning Check sleep duration and bedtime/wake sessions (only when Morning Check export is enabled)

### Data Read from Health Connect (Optional Recovery & Readiness Import)
When you explicitly enable overnight recovery import, **aTrainingTracker** reads the following 3 data types solely to calculate local recovery, readiness, and training-load insights on your device:
* `android.permission.health.READ_HEART_RATE_VARIABILITY` — Nocturnal/resting HRV (RMSSD)
* `android.permission.health.READ_RESTING_HEART_RATE` — Resting heart rate
* `android.permission.health.READ_SLEEP` — Overnight sleep session duration, bedtime, and wake time

All data read from Health Connect is stored strictly locally on your device in private app storage and is never transmitted to external servers, sold, or used for advertising.

### Health Connect Permissions Policy & Limited Use Compliance
The use of information received from Health Connect will adhere to the Health Connect Permissions policy, including the Limited Use requirements.

---

## Optional Third-Party Integrations & Network Services

Your workout data leaves your device only when you explicitly enable an integration, trigger a download/lookup, or manually export/share files (FIT, TCX, GPX, CSV, `.attbackup`):

* **[Strava](https://www.strava.com/legal/privacy)**: Optional OAuth2 integration to upload completed workouts and synchronize starred segments, routes, gear, and activity photos.
* **[Dropbox](https://www.dropbox.com/privacy)**: Optional cloud sync for exported workout files and `.attbackup` backups.
* **[Google Drive](https://policies.google.com/privacy)**: Optional cloud sync for exported workout files and `.attbackup` backups using the least-privilege `https://www.googleapis.com/auth/drive.file` scope (access is strictly restricted to files created or explicitly opened by **aTrainingTracker**).
* **[Google Play Services](https://policies.google.com/privacy)**: Used for optional Google Maps rendering, Fused Location services, Google Sign-In for Google Drive, and optional Google Play In-App Review prompts.
* **[Google Play Billing](https://policies.google.com/privacy)**: Processes optional Supporter subscriptions and in-app purchases directly through Google Play. **aTrainingTracker** receives only purchase entitlement tokens/states and never accesses your payment card or billing details.
* **[Firebase Crashlytics](https://firebase.google.com/support/privacy)** *(Standalone)*: Collects anonymized crash stack traces and basic device/OS diagnostics solely to fix crashes and improve stability. **aTrainingTracker** does **not** include `firebase-analytics`, removes the Android Advertising ID permission (`AD_ID`), and performs **zero** behavioral/marketing analytics or AdServices tracking.
* **[Open-Meteo Elevation API](https://open-meteo.com/en/terms) & [AWS Terrain Tiles (`skadi`)](https://registry.opendata.aws/terrain-tiles/)**: Optional terrain elevation lookups (`api.open-meteo.com/v1/elevation`) and offline SRTM1 `.hgt` DEM tile downloads (`elevation-tiles-prod.s3.amazonaws.com/skadi/`) transmit only queried geographic coordinates or tile identifiers—never your identity or account details.
* **[Mapsforge](https://www.mapsforge.org/) & [Freizeitkarte](https://www.freizeitkarte-osm.de/)**: Optional user-initiated downloads of offline OpenStreetMap vector map files (`download.mapsforge.org/maps/v5/` and `download.freizeitkarte-osm.de/android/latest/`) stored locally for offline navigation.

---

## Log Data & Cookies

When an unexpected error occurs, standalone Firebase Crashlytics may collect anonymized diagnostic log data (such as device model, Android OS version, app version, and stack trace). **aTrainingTracker** does not set tracking cookies; third-party web pages or OAuth sign-in flows opened in your browser follow their own respective privacy policies.

## Data Retention and Deletion

**aTrainingTracker** does not create developer-managed user accounts and does not store your workouts, location tracks, photos, or Health Connect data on developer-operated servers. Because all personal training data remains on your device, you have direct control over its retention and deletion:

* **Local App Data (Workouts, Routes, Photos, Sensors, Settings, Readiness History)**: Stored locally on your device for as long as you keep it. You can delete individual workouts, photos, equipment profiles, or sensor configurations directly inside **aTrainingTracker**, or delete all local app data permanently at any time via Android **Settings → Apps → aTrainingTracker → Storage & cache → Clear storage**, or by uninstalling the app.
* **Exported & Backed-Up Files**: Any FIT, TCX, GPX, CSV, or `.attbackup` files you manually exported to shared device storage or synced to third-party cloud storage remain under your control and can be deleted directly using your device's file manager or the respective cloud service.
* **Android Health Connect Data**: You can revoke **aTrainingTracker**'s read/write permissions or delete workouts previously written to Health Connect at any time via **Android Settings → Security & privacy → Privacy controls → Health Connect**.
* **Optional Third-Party Integrations (Strava, Dropbox, Google Drive)**: You can disconnect an integration in **aTrainingTracker** Settings (which deletes locally stored OAuth tokens) and revoke app access or delete uploaded activities/files directly in your Strava, Dropbox, or Google Drive account settings.
* **Firebase Crashlytics Diagnostics**: Standalone Crashlytics collects anonymized crash stack traces and basic device diagnostics that are not linked to user accounts or personal identities. These crash reports are automatically deleted according to Google Firebase's standard retention period (typically 90 days). Because crash logs cannot be linked to an individual user, there is no manual user-specific deletion process for anonymized crash diagnostics.
* **Google Play Billing**: Optional Supporter subscription and purchase records are retained and managed directly by Google Play under Google's Privacy Policy.

### How to Submit a Data Deletion Request
Because **aTrainingTracker** does not operate external user accounts or store your personal training data on developer servers, there is no server-side user account or workout database for the developer to delete. However, if you have previously contacted the developer via email (for example, for support or bug reports) and would like your correspondence or any personal information contained in it deleted—or if you need assistance deleting your data—please send a deletion request to **rainer.blind@gmail.com** with the subject **"Data Deletion Request – aTrainingTracker"**. Verified requests are processed within **30 days**.

## Security

I strive to protect your local data and OAuth tokens using Android app-private storage, encrypted/excluded credential storage, and HTTPS/TLS transport for optional integrations. However, no method of electronic storage or internet transmission is 100% secure.

## Children's Privacy

**aTrainingTracker** is intended for a general audience and is not directed at children under 13. Because workout data is stored locally on your device without developer-operated user accounts, I do not knowingly collect personal data from children.

## Changes to This Privacy Policy

This Privacy Policy may be updated as features evolve. Changes take effect immediately upon publication on this page.

## Contact Us

If you have any questions or suggestions regarding this Privacy Policy, please contact Rainer Blind at **rainer.blind@gmail.com**.
