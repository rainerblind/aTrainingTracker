# Hoofdstuk 9: Gegevenssoevereiniteit, export & cloudsynchronisatie

[Deutsch](../de/09-export-cloud-sync.md) | [English](../en/09-export-cloud-sync.md) | [Español](../es/09-export-cloud-sync.md) | [Français](../fr/09-export-cloud-sync.md) | [Italiano](../it/09-export-cloud-sync.md) | [日本語](../ja/09-export-cloud-sync.md) | [Nederlands](../nl/09-export-cloud-sync.md) | [Polski](../pl/09-export-cloud-sync.md) | [Português](../pt/09-export-cloud-sync.md)

<a id="local-sqlite-data-ownership"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 9.1 100% lokale SQLite-opslag, Open Source & Free Core

**aTrainingTracker** draait om strikte privacy, open-source transparantie (GPLv3) en volledige digitale zelfbeschikking:

- **Geen accountverplichting**: Geen registratie, geen e-mailadres nodig en geen wachtwoord te onthouden.
- **Volledig lokale opslag**: Al je trainingen, trackpunten, sensorkalibraties en uitrustingsgegevens blijven veilig staan in een standaard SQLite-database op je eigen smartphone.
- **Transparant Free Core- & Supporter-model**: Opnemen van trainingen, kaarten, alle interne smartphonesensoren (GPS, ATT-Fused, barometer), 1 externe BLE-/ANT+-sensor en offline exports (GPX/TCX/FIT) zijn 100% gratis en reclamevrij. Optionele *Pay-What-You-Want* Supporter-plannen ontgrendelen onbeperkt veel externe sensoren en bekostigen de doorontwikkeling.
- **Bestaande trainingen importeren**: Via **Export, import & back-up** importeer je historische activiteiten (`.fit`, `.tcx`, `.gpx`, Strava bulk-archieven) en volledige `.attbackup`-archieven rechtstreeks in je lokale database.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/09_backup_sync_tab.png"><img src="../img/09_backup_sync_tab.png" width="240" alt="Overzicht Export, import & back-up" /></a>
  <br/><sub><em>Export, import & back-up in het menu</em></sub>
</td>
</tr>
</table>

---

<a id="file-formats-fit-tcx-gpx"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 9.2 Open bestandsformaten & ruwe Polar sensor-sidecars

Je gegevens blijven volledig draagbaar en zijn via het dialoogvenster **Export** flexibel uit te voeren:

- **`.fit` (Flexible and Interoperable Data Transfer)**: Binair Garmin/Dynastream-standaardformaat met alle sensorgegevens (vermogen, cadans, balans, hartslag, loopdynamiek).
- **`.tcx` (Training Center XML)**: XML-formaat met rondetijden en GPS-punten.
- **`.gpx` (GPS Exchange Format)**: Universele standaard voor kaartdiensten en fietscomputers.
- **`Golden Cheetah JSON`**: Directe ondersteuning voor het open-source analyseprogramma Golden Cheetah.
- **`.csv`**: Ruwe tabelvorm voor eigen analyses in spreadsheets of Python.
- **Ruwe sensor-sidecar export (`.polar_raw.csv.gz` & `.phone_raw.csv.gz`)**: Hoogfrequente Polar PMD-ruwe data (bijv. 200 Hz IMU, ECG/RR) en optionele ruwe smartphonesensoren (IMU, barometer, GNSS) worden gecomprimeerd opgeslagen in aparte sidecar-bestanden zonder de SQLite-database te verzwaren. Onder *Expertinstellingen* kies je de bewaartermijn (*Uit*, *7 dagen*, *30 dagen*, *Alles bewaren*) en exporteer je `.polar_raw.csv.gz`-bestanden desgewenst direct naar Downloads.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/09_fit_export.png"><img src="../img/09_fit_export.png" width="240" alt="Exportformaat-instellingen" /></a>
  <br/><sub><em>Selectie van actieve exportformaten in het Export-venster</em></sub>
</td>
</tr>
</table>

---

<a id="cloud-backup-and-strava-sync"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 9.3 Automatische back-ups (Dropbox / Google Drive), Health Connect & Strava

Bescherm je trainingshistorie tegen toestelverlies en koppel externe diensten alleen op jouw voorwaarden:

- **Geautomatiseerde cloud-back-ups**: Plan regelmatige back-ups (bijv. dagelijks) rechtstreeks naar je eigen **Dropbox** of **Google Drive**.
- **Databescherming via wifi**: Beperk uploads eventueel tot actieve wifi-verbindingen.
- **Android Health Connect (optioneel & lokaal)**: Exporteer voltooide trainingen en telemetrie optioneel naar Health Connect of importeer nachtelijke rust-HRV, rusthartslag en slaap lokaal voor je gereedheidstrends – zonder dat gegevens je toestel verlaten.
- **Strava-synchronisatie**: Verbind je Strava-account om trainingen na het opslaan automatisch te uploaden (desgewenst met een compact radar-verkeersoverzicht in de activiteitsbeschrijving).

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/09_dropbox_backup.png"><img src="../img/09_dropbox_backup.png" width="240" alt="Dropbox back-upconfiguratie" /></a>
  <br/><sub><em>Automatische databaseback-up naar Dropbox</em></sub>
</td>
</tr>
</table>

---

[Vorig hoofdstuk: Workout-nabewerking & Perioden](08-workout-aftermath-periods.md) | [Terug naar het overzicht](index.md)
