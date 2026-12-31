# Kapitel 2: Sensoren, Geräte & Dual-Protokoll-Hardware (BLE & ANT+)

[Deutsch](../de/02-sensors-dual-protocol.md) | [English](../en/02-sensors-dual-protocol.md) | [Español](../es/02-sensors-dual-protocol.md) | [Français](../fr/02-sensors-dual-protocol.md) | [Italiano](../it/02-sensors-dual-protocol.md) | [日本語](../ja/02-sensors-dual-protocol.md) | [Nederlands](../nl/02-sensors-dual-protocol.md) | [Polski](../pl/02-sensors-dual-protocol.md) | [Português](../pt/02-sensors-dual-protocol.md)

<a id="sensor-pairing-bluetooth-ant"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 2.1 Kopplung von Bluetooth LE- und ANT+-Sensoren

**aTrainingTracker** verfügt über eine vielseitige Multi-Protokoll-Engine zur parallelen Verbindung von Bluetooth Low Energy (BLE) und nativen ANT+-Sensoren:

- **Unterstützte Profile**:
  - Herzfrequenzbrustgurte & optische Sensoren (BLE Heart Rate & ANT+ HRM, inkl. RR-Intervallen für HRV / DFA α1)
  - Rad-Leistungsmesser (BLE Cycling Power & ANT+ PWR, einschließlich L/R-Balance)
  - Trittfrequenz- & Geschwindigkeitssensoren (BLE CSC & ANT+ BSC)
  - Fahrrad-Radar & smarte Rücklichter (BLE V1/V2 & ANT+ `0x28`/`0x23`)
  - Running Dynamics & Laufsensoren (BLE RSC & ANT+ Stride), Temperatursensoren sowie BLE-iTPMS-Reifendrucksensoren
- **Suchlauf & Verwaltung**:
  Öffne im Menü **Alle Sensoren** (Reiter *Verbunden* / *Gekoppelt* / *Bekannt*). Die App sucht automatisch nach aktiven Sendern in Reichweite und versucht verlorene Sensoren bei Bedarf periodisch mit steigenden Intervallen erneut zu verbinden. Mit dem Schalter aktivierst oder trennst du einzelne Sensoren schnell und unkompliziert. Über das `+`-Symbol fügst du neue Sensoren hinzu.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/de/02_sensor_pairing.png"><img src="../img/de/02_sensor_pairing.png" width="240" alt="Sensor-Kopplung & Übersicht" /></a>
  <br/><sub><em>Übersicht aller bekannten & gekoppelten Sensoren</em></sub>
</td>
</tr>
</table>

---

<a id="barometric-altitude-calibration"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 2.2 Smartphone-Sensoren, Barometrische Kalibrierung & Open-Meteo DEM

Reine GPS-Höhenmessungen unterliegen atmosphärischen und geometrischen Schwankungen ($\pm 15\text{--}30\text{ m}$). Wenn dein Smartphone ein Barometer besitzt, nutzt **aTrainingTracker** diesen präzisen Drucksensor zusammen mit topografischen Geländedaten:

- **Lieblingsorte (Referenzpunkte)**: Hinterlege feste Referenzorte (z. B. dein Zuhause oder den Startpunkt deiner Hausrunde) mit bekannter Meereshöhe. In der Übersicht erscheinen Lieblingsorte mit vergrößerten **175×120-dp-Kartenvorschauen**. Sobald du dort ein Training beginnst, kalibriert die App den barometrischen Höhenmesser automatisch absolut und driftfrei.
- **Manuelle Kalibrierung**: Im Menü oder über das Höhen-Symbol rufst du jederzeit das Bottom-Sheet **Höhe kalibrieren** auf, gibst die aktuelle Referenzhöhe ein und speicherst den Standort optional direkt als Lieblingsort.
- **Open-Meteo DEM & Backup-Quellen**: Neben Barometer, GPS und Google Fused Location gleicht der Sensor *Topografische Höhe (DEM)* deine Position mit lokal aus Routen zwischengespeicherten oder online über **Open-Meteo** abgerufenen digitalen Geländemodellen ab.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/de/02_altitude_calibration.png"><img src="../img/de/02_altitude_calibration.png" width="240" alt="Barometrische Höhenkalibrierung" /></a>
  <br/><sub><em>Dialog zur manuellen & ortsbasierten Höhenkalibrierung</em></sub>
</td>
</tr>
</table>

---

<a id="priority-and-failover"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 2.3 Sensor-Priorität, Ausfallschutz & Batteriestatus

Wenn mehrere Sensoren für denselben Messwert verfügbar sind (z. B. Wattmessung via BLE und ANT+, oder Geschwindigkeit via Radsensor vs. GPS):

1. **Hardware-Sensor schlägt GPS**: Die exakte Raddrehung über einen Radsensor hat immer Vorrang vor GPS-Geschwindigkeit (Tunnel, dichte Wälder). Der Radumfang kalibriert sich während der Fahrt optional automatisch per GNSS.
2. **Unterbrechungsfreier Ausfallschutz (*Failover*)**: Reißt ein Signal kurzzeitig ab, übernimmt nahtlos das alternative Funkprotokoll, **ATT-Fused** oder GPS, ohne dass Lücken in deiner Aufzeichnung entstehen.
3. **Dual-Protokoll-Übersicht & Batteriestand**: In **Alle Sensoren** erkennst du auf einen Blick BLE-Sensoren (blaue Kacheln, z. B. *Assioma Duo*, *Garmin Varia RTL515*, *Polar H10*), ANT+-Sensoren (schwarze Kacheln, z. B. *Magene S3+*) sowie interne Smartphone- und Fusionssensoren (*ATT-Fused*) inklusive aktuellem Akkustand in Prozent und letztem Kontaktzeitpunkt.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/de/02_dual_protocol.png"><img src="../img/de/02_dual_protocol.png" width="240" alt="Dual-Protokoll-Sensorliste & Akku-Monitoring" /></a>
  <br/><sub><em>BLE- & ANT+-Sensoren, ATT-Fused, Radar & Batteriestatus</em></sub>
</td>
</tr>
</table>

---

<a id="cycling-radar-and-tail-light"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 2.4 Fahrrad-Radar & Smartes Rücklicht (BLE V1/V2 & ANT+)

Ab Version 5.0.0 integriert **aTrainingTracker** vollwertige Unterstützung für Fahrrad-Rückfahrradare und smarte Rücklichter (z. B. Garmin Varia, Magene, Bryton, Wahoo):

- **Dual-Protokoll-Kopplung**: Verbindet Radare sowohl über **Bluetooth LE** (V1- und 2D-**V2**-Telemetrie mit Fahrzeuggröße und seitlichem Überholabstand; bei Bedarf mit direktem Hinweis zur Android-Bluetooth-Kopplung für V2) als auch nativ über **ANT+** (Bike Radar Profil `0x28` sowie gekoppeltes Bike-Light-Profil `0x23`).
- **Visuelles Radar-Overlay (`RadarEdgeOverlay`)**:
  - **Kompakte Leiste**: Schmale Seitenleiste links oder rechts am Bildschirmrand mit farbcodierten Fahrzeugpunkten und Gefahrenstufen; blendet sich 3 Sekunden nach freier Straße automatisch aus und erscheint beim nächsten herannahenden Fahrzeug sofort wieder.
  - **Smart-Overlay**: Stellt Fahrzeuge bei 1D-Radaren am Rand und bei 2D-V2-Radaren spurgetreu über die Breite in der **Vogelperspektive** mit Fahrzeugklassen-Silhouetten (Leichtfahrzeug, PKW, LKW/Bus), Gefahrenfarbe und logarithmischer Distanzskalierung dar.
- **Audio-, Haptik-Warnungen & 1-Tap-Schlummern**:
  - Konfigurierbare Warnmodi (*Alle*, *Annäherung*, *Nur schnell ≥ 30 km/h*, *Stumm*), optionales **3D-Stereo-Audiopanning** im Kopfhörer (Rechts-/Linksverkehr, Spurwechsel-Klicken, geschwindigkeitsadaptive Tonhöhe), Lautsprecher-Verstärkung und haptische Vibration.
  - **Audio-Schlummern (*1-Tap Snooze*)**: Über das Schnellmenü schaltest du Warntöne mit einem Tipp für *15 Min.*, *30 Min.*, auf *Nur hohe Warnstufe* oder für den *Rest der Fahrt* stumm. Zusätzlich dämpfen **Peloton-Modus Audio-Sync** und der **Intelligente Stadtverkehrsfilter** wiederholte Annäherungstöne im Kolonnenverkehr.
- **Rücklicht- & Bremslicht-Steuerung**:
  - Über das Bottom-Sheet **Radar-Rücklicht** wechselst du zwischen *Manuell*, *Fester Modus* (automatisch ein/aus bei Trainingsstart/-ende) und *Automatik* (passt sich Umgebungslicht, Tunneln, Dämmerung und herannahendem Verkehr an) sowie den Lichtmodi *Aus (Nur Radar)*, *Dauerlicht*, *Peloton*, *Tag-Blinken* und *Nacht-Blinken*.
  - **StVZO-Modus**: Bei StVZO-konformen Rücklichtern werden unzulässige Blinkmodi automatisch ausgeblendet.
  - **Verzögerungs-Bremslicht**: Hellt das Rücklicht bei starker Verzögerung über Smartphone-IMU/GPS für 2,0 s auf (bei Radaren mit eigenem Bremslichtsensor wie RearVue 820 automatisch umgangen).

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/de/02_radar_light_sheet.png"><img src="../img/de/02_radar_light_sheet.png" width="240" alt="Radar Smart-Overlay & Rücklicht-Steuerung" /></a>
  <br/><sub><em>2D-Radar-Smart-Overlay mit Rücklicht- & Audio-Schlummern-Sheet</em></sub>
</td>
</tr>
</table>

---

<a id="polar-h10-verity-ecosystem"></a>

## 2.5 Polar H10 & Verity Sense Ökosystem

Für **Polar H10** (EKG-Brustgurt) und **Polar Verity Sense** (optischer Oberarm-/Schwimmsensor) bietet **aTrainingTracker** tiefe native Integration (ab Android 13 für Offline-Speicher und Live-IMU):

- **Offline-Flash-Backup & Stop-Time-/Aftermath-Backfill**: Aktiviere in den Sensoreinstellungen die **Backup-Aufzeichnung** direkt im internen Flash-Speicher des Sensors (HF + RR-Intervalle beim Polar H10; optische 1-Hz-HF beim Polar Verity Sense). Bei Funkabbrüchen oder beim Schwimmen ohne Smartphone am Beckenrand füllt die App fehlende Zeitabschnitte beim Trainingsende automatisch auf – schlägt der Sofort-Abgleich fehl, erscheint in der Workout-Nachbereitung ein Banner (**Jetzt synchronisieren**) zum späteren Nachladen.
- **200-Hz-Live-IMU Running Dynamics & Schrittfrequenz**: Über eine einzige Polar-Verbindung streamt der **Polar H10** hochfrequente **200-Hz-Beschleunigungsdaten** vom Brustkorb und schätzt ohne separaten Laufsensor Live-Laufkadenz sowie **Laufeffizienz-Metriken** (*Vertikale Oszillation*, *Bodenkontaktzeit*, *Bodenkontakt-Balance L/R*, *Schrittlänge* und *Vertikales Verhältnis*). Der **Polar Verity Sense** liefert im blauen Sensormodus über Live-IMU (ACC/GYRO) am Arm die Live-Schrittfrequenz.
- **Polar Verity Sense Schwimm-Modus**: Zeichne im Schwimm-Modus des Verity Sense Becken-Workouts direkt im Sensor auf. Nach dem Schwimmen verlässt du per Tastendruck am Sensor den Schwimm-Modus (zurück zur blauen LED) und synchronisierst Herzfrequenz sowie Wenden-Zeitstempel direkt in dein Schwimm-Workout (siehe auch Kapitel 8.2).

---

<a id="att-fused-odometry-ekf"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 2.6 ATT-Fused 3D-Odometrie & Barometrischer EKF

Der virtuelle 3D-Sensor **ATT-Fused** vereint horizontale Odometrie und vertikale Höhen-/Steigungsfusion in einer einzigen, flexibel konfigurierbaren Sensorquelle:

- **Position & Geschwindigkeit (5-Zustands-EKF)**: Kombiniert **GNSS-Positionen**, gekoppelte **Radsensoren** (inkl. kontinuierlicher **Rad-Autokalibrierung** über GNSS) und das **3D-Gyroskop** deines Smartphones. In Tunneln, Häuserschluchten und dichtem Wald läuft die Aufzeichnung ohne Sprünge und Lücken weiter.
- **Höhe & Steigung (Vertikaler Kalman-Filter)**: Fusioniert **Höhe aus Luftdruck (Barometer)**, **Topografische Höhe (DEM)** (lokaler Routen-Cache & Open-Meteo), **GPS-Höhe** zur Langzeit-Driftkorrektur sowie **Geschwindigkeits-Kopplung** (Stillstands-Fix und $\mathrm{d}h = g \cdot \mathrm{d}s$), wodurch Schein-Höhenmeter im Stand vermieden werden und die Steigungsanzeige reaktionsschnell bleibt.
- **Feinsteuerung**: Tippe in **Alle Sensoren** auf **ATT-Fused**, um die Bereiche *Position & Geschwindigkeit* sowie *Höhe & Steigung* und jede einzelne Eingangsgröße separat ein- oder auszuschalten.

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/de/02_att_fused_config.png"><img src="../img/de/02_att_fused_config.png" width="240" alt="ATT-Fused 3D-Konfiguration" /></a>
  <br/><sub><em>Konfiguration von ATT-Fused (Position, Tempo, Höhe & Steigung)</em></sub>
</td>
</tr>
</table>

---

[Vorheriges Kapitel: Schnellstart](01-quick-start.md) | [Nächstes Kapitel: Ausrüstung & Sensor-Matrix](03-equipment-sensor-matrix.md) | [Zurück zur Übersicht](index.md)
