# Kapitel 9: Datensouveränität, Export & Cloud-Synchronisation

[Deutsch](../de/09-export-cloud-sync.md) | [English](../en/09-export-cloud-sync.md) | [Español](../es/09-export-cloud-sync.md) | [Français](../fr/09-export-cloud-sync.md) | [Italiano](../it/09-export-cloud-sync.md) | [日本語](../ja/09-export-cloud-sync.md) | [Nederlands](../nl/09-export-cloud-sync.md) | [Polski](../pl/09-export-cloud-sync.md) | [Português](../pt/09-export-cloud-sync.md)

<a id="local-sqlite-data-ownership"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 9.1 100% Lokale SQLite-Datenhoheit, Open Source & Free Core

**aTrainingTracker** basiert auf dem Grundsatz absoluter Privatsphäre, Open-Source-Transparenz (GPLv3) und voller digitaler Selbstbestimmung:

- **Kein Account-Zwang**: Du musst kein Benutzerkonto registrieren, keine E-Mail-Adresse angeben und kein Passwort merken.
- **Vollständige lokale Speicherung**: Sämtliche Trainingseinheiten, Trackpunkte, Sensorkalibrierungen und Ausrüstungsdaten verbleiben in einer standardkonformen SQLite-Datenbank auf deinem Smartphone.
- **Transparentes Free-Core- & Supporter-Modell**: Trainingsaufzeichnung, Karten, alle internen Smartphone-Sensoren (GPS, ATT-Fused, Barometer), 1 externer BLE-/ANT+-Sensor sowie Offline-Exporte (GPX/TCX/FIT) sind 100 % kostenlos und werbefrei. Optionale *Pay-What-You-Want*-Supporter-Tarife schalten unbegrenzt viele externe Sensoren frei und finanzieren die Weiterentwicklung.
- **Import bestehender Trainings**: Über **Import & Backup** importierst du historische Aktivitäten (`.fit`, `.tcx`, `.gpx`, Strava-Bulk-Archive) sowie vollständige `.attbackup`-Sicherungen direkt in deine lokale Datenbank.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/de/09_backup_sync_tab.png"><img src="../img/de/09_backup_sync_tab.png" width="240" alt="Import & Backup Übersicht" /></a>
  <br/><sub><em>Import & Backup im Menü</em></sub>
</td>
</tr>
</table>

---

<a id="file-formats-fit-tcx-gpx"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 9.2 Offene Dateiformate & Raw Polar Sensor Sidecar-Export

Deine Daten bleiben uneingeschränkt portabel und lassen sich über den **Export**-Dialog flexibel ausgeben:

- **`.fit` (Flexible and Interoperable Data Transfer)**: Binäres Garmin/Dynastream-Standardformat mit vollständigen Sensordaten (Watt, Trittfrequenz, Balance, Herzfrequenz, Running Dynamics).
- **`.tcx` (Training Center XML)**: XML-Format mit Runden-Splits und GPS-Trackpunkten.
- **`.gpx` (GPS Exchange Format)**: Universeller Standard für Kartendienste und Navigationsgeräte.
- **`Golden Cheetah JSON`**: Direkte Kompatibilität mit der Open-Source-Analyse-Software Golden Cheetah.
- **`.csv`**: Tabellarischer Rohdatenexport für eigene Auswertungen in Excel oder Python.
- **Raw Sensor Sidecar-Export (`.polar_raw.csv.gz` & `.phone_raw.csv.gz`)**: Hochfrequente Polar-PMD-Live-/Offline-Rohdaten (z. B. 200-Hz-IMU, EKG/RR) sowie optional aufgezeichnete Smartphone-Rohsensoren (IMU, Barometer, GNSS) werden komprimiert in separaten Sidecar-Dateien abgelegt, ohne die Workout-Datenbank aufzublähen. Unter *Experteneinstellungen* wählst du die Aufbewahrungsdauer (*Aus*, *7 Tage*, *30 Tage*, *Alle*) und exportierst die `.polar_raw.csv.gz`-Dateien bei Bedarf direkt in den Downloads-Ordner.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/de/09_fit_export.png"><img src="../img/de/09_fit_export.png" width="240" alt="Export-Format-Einstellungen" /></a>
  <br/><sub><em>Auswahl der aktiven Exportformate im Export-Dialog</em></sub>
</td>
</tr>
</table>

---

<a id="cloud-backup-and-strava-sync"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 9.3 Automatische Backups (Dropbox / Google Drive), Health Connect & Strava

Um deine Trainingshistorie vor Geräteverlust oder Neuinstallationen abzusichern und optional mit anderen Plattformen auszutauschen:

- **Automatisierte Cloud-Backups**: Konfiguriere regelmäßige Backups (z. B. täglich) direkt in deinen persönlichen **Dropbox**- oder **Google Drive**-Speicher.
- **WLAN-Schutz**: Schone dein mobiles Datenvolumen durch Upload nur bei aktiver WLAN-Verbindung.
- **Android Health Connect (optional & lokal)**: Exportiere abgeschlossene Trainings und Telemetrie optional zu Health Connect oder importiere nächtliche Ruhe-HRV-, Ruhepuls- und Schlafdaten lokal für deine Bereitschaftstrends – deine Daten verlassen das Gerät dabei nicht.
- **Strava-Synchronisation**: Verbinde deinen Strava-Account, um absolvierte Einheiten nach dem Speichern automatisch hochzuladen (auf Wunsch inklusive kompakter Radar-Verkehrsübersicht in der Aktivitätsbeschreibung).

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/de/09_dropbox_backup.png"><img src="../img/de/09_dropbox_backup.png" width="240" alt="Dropbox-Backup Konfiguration" /></a>
  <br/><sub><em>Automatisierte Datensicherung zu Dropbox</em></sub>
</td>
</tr>
</table>

---

[Vorheriges Kapitel: Workout-Auswertung & Perioden](08-workout-aftermath-periods.md) | [Zurück zur Übersicht](index.md)
