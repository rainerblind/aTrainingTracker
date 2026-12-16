# Chapter 9: Data Sovereignty, Export & Cloud Sync

[Deutsch](../de/09-export-cloud-sync.md) | [English](../en/09-export-cloud-sync.md) | [Español](../es/09-export-cloud-sync.md) | [Français](../fr/09-export-cloud-sync.md) | [Italiano](../it/09-export-cloud-sync.md) | [日本語](../ja/09-export-cloud-sync.md) | [Nederlands](../nl/09-export-cloud-sync.md) | [Polski](../pl/09-export-cloud-sync.md) | [Português](../pt/09-export-cloud-sync.md)

<a id="local-sqlite-data-ownership"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 9.1 100% Local SQLite Data Sovereignty, Open Source & Free Core

**aTrainingTracker** is built upon strict privacy, open-source transparency (GPLv3), and total digital sovereignty:

- **Zero Mandatory Accounts**: No registration, no email address submission, and no cloud account requirement.
- **Local Database Architecture**: Every workout point, sensor calibration parameter, and gear item is stored inside a standard SQLite database directly on your smartphone.
- **Transparent Free Core & Supporter Model**: Workout recording, maps, all smartphone sensors (GPS, ATT-Fused, barometer), 1 external BLE/ANT+ sensor, and offline GPX/TCX/FIT exports are 100% free and ad-free. Optional Pay-What-You-Want Supporter plans unlock unlimited external sensors and directly fund ongoing development.
- **Historic Workout Import**: Easily import existing `.fit`, `.tcx`, `.gpx`, Strava bulk archives, and full `.attbackup` archives via **Import & Backup** to build your comprehensive local history.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/09_backup_sync_tab.png"><img src="../img/09_backup_sync_tab.png" width="240" alt="Import & Backup Settings" /></a>
  <br/><sub><em>Import & Backup screen in settings drawer</em></sub>
</td>
</tr>
</table>

---

<a id="file-formats-fit-tcx-gpx"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 9.2 Standard Interchange Formats & Raw Polar Sensor Sidecars

Your athletic history remains completely portable across analytical suites and cycling head units via the **Export** dialog:

- **`.fit` (Flexible and Interoperable Data Transfer)**: Industry-standard binary format storing full sensor telemetry (power, cadence, heart rate, pedal balance, running dynamics).
- **`.tcx` (Training Center XML)**: XML schema preserving interval splits and GPS trackpoints.
- **`.gpx` (GPS Exchange Format)**: Universal spatial exchange standard for route planning tools and mapping platforms.
- **`Golden Cheetah JSON`**: Native JSON formatting for desktop analysis in Golden Cheetah.
- **`.csv`**: Raw tabular export for custom data analysis in spreadsheets or Python.
- **Raw Sensor Sidecar Export (`.polar_raw.csv.gz` & `.phone_raw.csv.gz`)**: High-frequency Polar PMD live/offline telemetry (e.g. 200 Hz IMU, ECG/RR) as well as optional smartphone raw sensors (IMU, barometer, GNSS) are compressed into dedicated sidecar files without bloating the workout SQLite database. Configure retention (*Off*, *7 days*, *30 days*, *Keep all*) under *Expert Settings* and export `.polar_raw.csv.gz` files straight to Downloads whenever needed.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/09_fit_export.png"><img src="../img/09_fit_export.png" width="240" alt="Export Format Configuration" /></a>
  <br/><sub><em>Configuring active output formats in the Export dialog</em></sub>
</td>
</tr>
</table>

---

<a id="cloud-backup-and-strava-sync"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 9.3 Automated Backups (Dropbox / Google Drive), Health Connect & Strava

Protect your lifetime training achievements against device loss or system resets and connect optional integrations on your own terms:

- **Automated Cloud Backups**: Configure scheduled daily backups directly into your personal **Dropbox** or **Google Drive** storage.
- **Wi-Fi Protection**: Conserve cellular data caps by restricting cloud uploads to active Wi-Fi connections.
- **Android Health Connect (Optional & On-Device)**: Optionally export completed workouts and telemetry to Health Connect or import nocturnal resting HRV, resting heart rate, and sleep sessions locally for readiness trends—data stays strictly on your device.
- **Strava Synchronization**: Connect your Strava account for automatic uploads after finishing your workout (optionally appending a concise radar traffic summary to the activity description).

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/09_dropbox_backup.png"><img src="../img/09_dropbox_backup.png" width="240" alt="Dropbox Cloud Backup" /></a>
  <br/><sub><em>Automated database backup configuration to Dropbox</em></sub>
</td>
</tr>
</table>

---

[Previous Chapter: Workout Aftermath & Periods](08-workout-aftermath-periods.md) | [Back to Table of Contents](index.md)
